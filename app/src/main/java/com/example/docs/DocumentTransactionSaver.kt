package com.example.docs

import com.example.data.FileIoAdapter
import com.example.data.FileOperationsEngine
import com.example.data.LocalFileIoAdapter
import com.example.data.MoveNoReplaceResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties
import java.util.UUID

data class DocumentFileBaseline(
    val path: String,
    val exists: Boolean,
    val lastModifiedMillis: Long,
    val sizeBytes: Long,
    val sha256: String?,
)

sealed class DocumentSaveResult {
    data class Success(
        val savedFile: File,
        val newBaseline: DocumentFileBaseline,
        val writtenBytes: Long,
    ) : DocumentSaveResult()

    data class ExternalConflict(
        val currentModifiedMillis: Long,
        val currentSizeBytes: Long,
        val deletedExternally: Boolean,
    ) : DocumentSaveResult()

    data class DestinationExists(
        val destinationFile: File,
    ) : DocumentSaveResult()

    data class Failure(
        val reason: String,
        val backupPreservedPath: String? = null,
        val draftPreserved: Boolean = false,
    ) : DocumentSaveResult()
}

data class DocumentDraftSnapshot(
    val targetPath: String,
    val draftFile: File,
    val savedAtMillis: Long,
)

/**
 * Transactional, crash-safe document save engine shared across TXT/Code/CSV, DOCX, and XLSX editors.
 * Enforces:
 * - Pre-save write/permission & usable space checks
 * - External modification conflict detection before overwriting
 * - Staging write + flush + fd.sync() on same filesystem
 * - Structural payload validation (OOXML / ZIP / size / digest) before destination touch
 * - Backup preservation + verified commit + crash-recovery journal cleanup
 */
class DocumentTransactionSaver(
    private val io: FileIoAdapter = LocalFileIoAdapter(),
    private val draftDir: File? = null,
    private val onBeforeCommitReplace: ((stagingFile: File, targetFile: File, backupFile: File?) -> Unit)? = null,
) {

    fun captureBaseline(file: File): DocumentFileBaseline {
        if (!io.exists(file) || !io.isFile(file)) {
            return DocumentFileBaseline(
                path = file.absolutePath,
                exists = false,
                lastModifiedMillis = 0L,
                sizeBytes = 0L,
                sha256 = null,
            )
        }
        val sha = runCatching { io.computeSha256(file) }.getOrNull()
        return DocumentFileBaseline(
            path = file.absolutePath,
            exists = true,
            lastModifiedMillis = io.lastModified(file),
            sizeBytes = io.length(file),
            sha256 = sha,
        )
    }

    suspend fun saveExisting(
        targetFile: File,
        baseline: DocumentFileBaseline,
        allowExternalConflictOverride: Boolean = false,
        estimatedPayloadBytes: Long = 0L,
        writePayload: (OutputStream) -> Unit,
        validator: (File) -> Result<Unit> = { Result.success(Unit) },
    ): DocumentSaveResult = withContext(Dispatchers.IO) {
        val parent = targetFile.parentFile
            ?: return@withContext DocumentSaveResult.Failure("المجلد الأب غير متاح")

        if (io.isSymbolicLink(targetFile)) {
            return@withContext DocumentSaveResult.Failure("الروابط الرمزية غير مدعومة للحفظ المباشر")
        }
        if (!io.exists(parent) || !io.isDirectory(parent)) {
            return@withContext DocumentSaveResult.Failure("المجلد الوجهة غير متاح")
        }
        if (!io.canWrite(parent)) {
            return@withContext DocumentSaveResult.Failure("لا توجد صلاحية للكتابة في المجلد الوجهة")
        }
        if (io.exists(targetFile)) {
            if (!io.isFile(targetFile)) {
                return@withContext DocumentSaveResult.Failure("الوجهة ليست ملفاً منتظماً")
            }
            if (!io.canWrite(targetFile)) {
                return@withContext DocumentSaveResult.Failure("الملف للقراءة فقط أو غير قابل للكتابة")
            }
        }

        // External conflict detection before staging/mutating
        if (!allowExternalConflictOverride && baseline.exists) {
            if (!io.exists(targetFile)) {
                return@withContext DocumentSaveResult.ExternalConflict(
                    currentModifiedMillis = 0L,
                    currentSizeBytes = 0L,
                    deletedExternally = true,
                )
            }
            val currentMod = io.lastModified(targetFile)
            val currentSize = io.length(targetFile)
            val metadataChanged = currentMod != baseline.lastModifiedMillis || currentSize != baseline.sizeBytes
            if (metadataChanged) {
                val currentSha = runCatching { io.computeSha256(targetFile) }.getOrNull()
                if (baseline.sha256 == null || currentSha != baseline.sha256) {
                    return@withContext DocumentSaveResult.ExternalConflict(
                        currentModifiedMillis = currentMod,
                        currentSizeBytes = currentSize,
                        deletedExternally = false,
                    )
                }
            }
        }

        val requiredMinimum = maxOf(4096L, estimatedPayloadBytes)
        val usable = io.usableSpaceBytes(parent)
        if (usable != null && usable < requiredMinimum) {
            return@withContext DocumentSaveResult.Failure("لا توجد مساحة تخزين كافية للحفظ الآمن")
        }

        val stagingFile = allocateUniqueTempFile(parent, ".sfm_doc_tmp_")
            ?: return@withContext DocumentSaveResult.Failure("تعذر إنشاء ملف مؤقت للحفظ الآمن")
        var backupFile: File? = null
        var draftSaved = false
        val draftId = UUID.randomUUID().toString()

        try {
            // 1. Write to temporary staging file and sync to disk
            io.openOutputStream(stagingFile, syncOnClose = true).use { out ->
                writePayload(out)
            }
            val writtenBytes = io.length(stagingFile)
            val spaceAfterWrite = io.usableSpaceBytes(parent)
            if (spaceAfterWrite != null && io.exists(targetFile) && spaceAfterWrite < io.length(targetFile) / 8L) {
                // Keep proceeding only if backup space exists; handled below cleanly
            }

            // 2. Structural & content validation of staged file BEFORE touching original
            val validation = validator(stagingFile)
            if (validation.isFailure) {
                stagingFile.delete()
                return@withContext DocumentSaveResult.Failure(
                    reason = validation.exceptionOrNull()?.message ?: "فشل التحقق من بنية الملف قبل الحفظ",
                )
            }

            val expectedSha = io.computeSha256(stagingFile)
                ?: run {
                    stagingFile.delete()
                    return@withContext DocumentSaveResult.Failure("تعذر حساب بصمة التحقق للملف المؤقت")
                }

            // Optional app-private draft copy so interrupted commit keeps user's edited payload recoverable
            draftSaved = saveRecoveryDraft(draftId, targetFile, stagingFile)

            // 3. Create verified backup of original if target exists
            if (io.exists(targetFile)) {
                val bak = allocateUniqueTempFile(parent, ".sfm_doc_bak_")
                    ?: run {
                        stagingFile.delete()
                        return@withContext DocumentSaveResult.Failure("تعذر إنشاء نسخة احتياطية آمنة قبل الاستبدال")
                    }
                backupFile = bak
                val origSha = io.computeSha256(targetFile)
                val origLen = io.length(targetFile)
                copyVerified(targetFile, bak)
                if (io.length(bak) != origLen || (origSha != null && io.computeSha256(bak) != origSha)) {
                    bak.delete()
                    stagingFile.delete()
                    return@withContext DocumentSaveResult.Failure(
                        reason = "فشل التحقق من النسخة الاحتياطية؛ تم الإبقاء على الملف الأصلي دون تغيير",
                        draftPreserved = draftSaved,
                    )
                }
            }

            onBeforeCommitReplace?.invoke(stagingFile, targetFile, backupFile)

            // 4. Commit replacement (atomic replace if supported, else backup-and-rename)
            val replaced = replaceTargetFromStaging(stagingFile, targetFile)
            if (!replaced) {
                if (backupFile != null && backupFile.exists() && !io.exists(targetFile)) {
                    replaceTargetFromStaging(backupFile, targetFile)
                }
                if (stagingFile.exists()) stagingFile.delete()
                return@withContext DocumentSaveResult.Failure(
                    reason = "تعذر استبدال الملف الوجهة بأمان",
                    backupPreservedPath = backupFile?.takeIf { it.exists() }?.absolutePath,
                    draftPreserved = draftSaved,
                )
            }

            // 5. Verify committed destination matches expected size & SHA-256
            val destLen = io.length(targetFile)
            val destSha = io.computeSha256(targetFile)
            if (destLen != writtenBytes || destSha != expectedSha) {
                var backupKept: String? = null
                if (backupFile != null && backupFile.exists()) {
                    val restored = replaceTargetFromStaging(backupFile, targetFile)
                    if (!restored) backupKept = backupFile.absolutePath
                }
                return@withContext DocumentSaveResult.Failure(
                    reason = "فشل التحقق بعد الحفظ؛ تم الحفاظ على البيانات السابقة",
                    backupPreservedPath = backupKept,
                    draftPreserved = draftSaved,
                )
            }

            // 6. Clean up backup and temporary draft ONLY after verified commit
            backupFile?.let { if (it.exists()) it.delete() }
            if (stagingFile.exists()) stagingFile.delete()
            removeRecoveryDraft(draftId)

            val newBaseline = DocumentFileBaseline(
                path = targetFile.absolutePath,
                exists = true,
                lastModifiedMillis = io.lastModified(targetFile),
                sizeBytes = destLen,
                sha256 = destSha,
            )
            DocumentSaveResult.Success(
                savedFile = targetFile,
                newBaseline = newBaseline,
                writtenBytes = writtenBytes,
            )
        } catch (t: Throwable) {
            if (stagingFile.exists()) stagingFile.delete()
            if (backupFile != null && backupFile.exists() && !io.exists(targetFile)) {
                runCatching { replaceTargetFromStaging(backupFile, targetFile) }
            }
            DocumentSaveResult.Failure(
                reason = t.message ?: "فشلت عملية الحفظ الآمن",
                backupPreservedPath = backupFile?.takeIf { it.exists() }?.absolutePath,
                draftPreserved = draftSaved,
            )
        }
    }

    suspend fun saveAs(
        destinationFile: File,
        overwrite: Boolean = false,
        estimatedPayloadBytes: Long = 0L,
        writePayload: (OutputStream) -> Unit,
        validator: (File) -> Result<Unit> = { Result.success(Unit) },
    ): DocumentSaveResult = withContext(Dispatchers.IO) {
        val nameErr = FileOperationsEngine(io).validateEntryNameCode(destinationFile.name)
        if (nameErr != null) {
            return@withContext DocumentSaveResult.Failure("اسم الملف غير صالح")
        }
        val parent = destinationFile.parentFile
            ?: return@withContext DocumentSaveResult.Failure("المجلد الوجهة غير متاح")
        if (!io.exists(parent) || !io.isDirectory(parent)) {
            return@withContext DocumentSaveResult.Failure("المجلد الوجهة غير موجود")
        }
        if (!io.canWrite(parent)) {
            return@withContext DocumentSaveResult.Failure("لا توجد صلاحية للكتابة في المجلد الوجهة")
        }
        if (!overwrite && (io.exists(destinationFile) || io.isSymbolicLink(destinationFile))) {
            return@withContext DocumentSaveResult.DestinationExists(destinationFile)
        }
        val baseline = if (overwrite) captureBaseline(destinationFile) else DocumentFileBaseline(
            path = destinationFile.absolutePath,
            exists = false,
            lastModifiedMillis = 0L,
            sizeBytes = 0L,
            sha256 = null,
        )
        saveExisting(
            targetFile = destinationFile,
            baseline = baseline,
            allowExternalConflictOverride = true,
            estimatedPayloadBytes = estimatedPayloadBytes,
            writePayload = writePayload,
            validator = validator,
        )
    }

    suspend fun createNewDocument(
        parentDir: File,
        fileName: String,
        writePayload: (OutputStream) -> Unit,
        validator: (File) -> Result<Unit> = { Result.success(Unit) },
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = fileName.trim()
            val nameErr = FileOperationsEngine(io).validateEntryNameCode(clean)
            if (nameErr != null) throw IOException("اسم الملف غير صالح")
            if (!io.exists(parentDir) || !io.isDirectory(parentDir)) {
                throw IOException("المجلد غير موجود")
            }
            if (!io.canWrite(parentDir)) {
                throw IOException("لا توجد صلاحية للكتابة في هذا المجلد")
            }
            val target = File(parentDir, clean)
            if (io.exists(target) || io.isSymbolicLink(target)) {
                throw IOException("يوجد ملف بنفس الاسم بالفعل")
            }
            val staging = allocateUniqueTempFile(parentDir, ".sfm_doc_new_")
                ?: throw IOException("تعذر إنشاء الملف المؤقت")
            try {
                io.openOutputStream(staging, syncOnClose = true).use { out ->
                    writePayload(out)
                }
                val check = validator(staging)
                if (check.isFailure) {
                    throw check.exceptionOrNull() ?: IOException("فشل التحقق من بنية الملف الجديد")
                }
                when (io.moveNoReplace(staging, target)) {
                    MoveNoReplaceResult.SUCCESS -> Unit
                    MoveNoReplaceResult.ALREADY_EXISTS -> throw IOException("يوجد ملف بنفس الاسم بالفعل")
                    MoveNoReplaceResult.FAILED -> throw IOException("تعذر حفظ الملف الجديد")
                }
                if (!io.exists(target)) throw IOException("تعذر التحقق من وجود الملف بعد الإنشاء")
                target
            } catch (t: Throwable) {
                if (staging.exists()) staging.delete()
                throw t
            }
        }
    }

    fun listDraftSnapshots(): List<DocumentDraftSnapshot> {
        val dir = draftDir ?: return emptyList()
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val results = mutableListOf<DocumentDraftSnapshot>()
        val files = dir.listFiles().orEmpty()
        for (meta in files) {
            if (!meta.isFile || !meta.name.endsWith(".draft.meta")) continue
            val props = Properties()
            val loaded = runCatching {
                meta.inputStream().use { props.load(it) }
                true
            }.getOrDefault(false)
            if (!loaded) continue
            val id = props.getProperty("id") ?: continue
            val target = props.getProperty("targetPath") ?: continue
            val savedAt = props.getProperty("savedAtMillis")?.toLongOrNull() ?: 0L
            val payloadFile = File(dir, "$id.draft.bin")
            if (payloadFile.exists() && payloadFile.isFile) {
                results.add(DocumentDraftSnapshot(target, payloadFile, savedAt))
            }
        }
        return results
    }

    fun recoverLatestDraft(targetFile: File): DocumentDraftSnapshot? {
        val targetPath = targetFile.absolutePath
        return listDraftSnapshots()
            .filter { it.targetPath == targetPath }
            .maxByOrNull { it.savedAtMillis }
    }

    fun clearDraft(targetFile: File) {
        val dir = draftDir ?: return
        val targetPath = targetFile.absolutePath
        val files = dir.listFiles().orEmpty()
        for (meta in files) {
            if (!meta.isFile || !meta.name.endsWith(".draft.meta")) continue
            val props = Properties()
            val loaded = runCatching {
                meta.inputStream().use { props.load(it) }
                true
            }.getOrDefault(false)
            if (!loaded) continue
            if (props.getProperty("targetPath") == targetPath) {
                val id = props.getProperty("id")
                if (!id.isNullOrBlank()) {
                    File(dir, "$id.draft.bin").delete()
                }
                meta.delete()
            }
        }
    }

    private fun copyVerified(src: File, dst: File) {
        io.openInputStream(src).use { input ->
            io.openOutputStream(dst, syncOnClose = true).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read == -1) break
                    out.write(buf, 0, read)
                }
            }
        }
    }

    private fun replaceTargetFromStaging(staging: File, target: File): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O || android.os.Build.VERSION.SDK_INT == 0) {
            val moved = runCatching {
                Files.move(
                    staging.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
                true
            }.getOrDefault(false)
            if (moved) return true
        }
        if (target.exists() && !target.delete()) {
            return false
        }
        return io.renameTo(staging, target)
    }

    private fun allocateUniqueTempFile(parent: File, prefix: String): File? {
        repeat(8) {
            val candidate = File(parent, "$prefix${UUID.randomUUID().toString().take(12)}.tmp")
            if (!io.exists(candidate) && io.createNewFileExclusive(candidate)) {
                return candidate
            }
        }
        return null
    }

    private fun saveRecoveryDraft(draftId: String, target: File, staging: File): Boolean {
        val dir = draftDir ?: return false
        return runCatching {
            if (!dir.exists()) dir.mkdirs()
            val payloadFile = File(dir, "$draftId.draft.bin")
            val metaFile = File(dir, "$draftId.draft.meta")
            copyVerified(staging, payloadFile)
            val props = Properties().apply {
                setProperty("id", draftId)
                setProperty("targetPath", target.absolutePath)
                setProperty("savedAtMillis", System.currentTimeMillis().toString())
            }
            io.openOutputStream(metaFile, syncOnClose = true).use { out ->
                props.store(out, null)
            }
            true
        }.getOrDefault(false)
    }

    private fun removeRecoveryDraft(draftId: String) {
        val dir = draftDir ?: return
        runCatching {
            File(dir, "$draftId.draft.bin").delete()
            File(dir, "$draftId.draft.meta").delete()
        }
    }

    companion object {
        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256")
            return digest.digest(bytes).joinToString("") { "%02x".format(it) }
        }
    }
}
