package com.smartfilemaster.pro.docs

import android.content.Context
import androidx.annotation.StringRes
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.util.AppLanguage
import com.smartfilemaster.pro.data.FileIoAdapter
import com.smartfilemaster.pro.data.FileOperationsEngine
import com.smartfilemaster.pro.data.LocalFileIoAdapter
import com.smartfilemaster.pro.data.MoveNoReplaceResult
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
    private val messageContext: Context? = null,
) {
    internal fun message(@StringRes id: Int, fallback: String, vararg args: Any): String =
        messageContext?.let { AppLanguage.localizedContext(it).getString(id, *args) } ?: fallback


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
            ?: return@withContext DocumentSaveResult.Failure(message(R.string.doc_engine_parent_missing, "المجلد الأب غير متاح"))

        if (io.isSymbolicLink(targetFile)) {
            return@withContext DocumentSaveResult.Failure(message(R.string.doc_engine_symlink, "الروابط الرمزية غير مدعومة للحفظ المباشر"))
        }
        if (!io.exists(parent) || !io.isDirectory(parent)) {
            return@withContext DocumentSaveResult.Failure(message(R.string.doc_engine_destination_missing, "المجلد الوجهة غير متاح"))
        }
        if (!io.canWrite(parent)) {
            return@withContext DocumentSaveResult.Failure(message(R.string.doc_engine_destination_write, "لا توجد صلاحية للكتابة في المجلد الوجهة"))
        }
        if (io.exists(targetFile)) {
            if (!io.isFile(targetFile)) {
                return@withContext DocumentSaveResult.Failure(message(R.string.doc_engine_not_regular, "الوجهة ليست ملفاً منتظماً"))
            }
            if (!io.canWrite(targetFile)) {
                return@withContext DocumentSaveResult.Failure(message(R.string.doc_engine_read_only, "الملف للقراءة فقط أو غير قابل للكتابة"))
            }
        }

        if (baseline.path != targetFile.absolutePath) {
            return@withContext DocumentSaveResult.Failure(message(R.string.doc_engine_baseline_mismatch, "مسار الملف لا يطابق النسخة المفتوحة"))
        }
        val original = if (allowExternalConflictOverride && baseline.exists) captureBaseline(targetFile) else baseline
        detectConflict(targetFile, original)?.let { return@withContext it }

        val requiredMinimum = maxOf(4096L, estimatedPayloadBytes)
        val usable = io.usableSpaceBytes(parent)
        if (usable != null && usable < requiredMinimum) {
            return@withContext DocumentSaveResult.Failure(message(R.string.doc_engine_space, "لا توجد مساحة تخزين كافية للحفظ الآمن"))
        }

        val stagingFile = allocateUniqueTempFile(parent, ".sfm_doc_tmp_")
            ?: return@withContext DocumentSaveResult.Failure(message(R.string.doc_engine_stage_create, "تعذر إنشاء ملف مؤقت للحفظ الآمن"))
        var backupFile: File? = null
        var draftSaved = false
        val draftId = UUID.randomUUID().toString()

        try {
            // 1. Write to temporary staging file and sync to disk
            io.openOutputStream(stagingFile, syncOnClose = true).use { out ->
                writePayload(out)
            }
            val writtenBytes = io.length(stagingFile)

            // 2. Structural & content validation of staged file BEFORE touching original
            val validation = validator(stagingFile)
            if (validation.isFailure) {
                stagingFile.delete()
                return@withContext DocumentSaveResult.Failure(
                    reason = validation.exceptionOrNull()?.message ?: message(R.string.doc_engine_validation_before_save, "فشل التحقق من بنية الملف قبل الحفظ"),
                )
            }

            val expectedSha = io.computeSha256(stagingFile)
                ?: run {
                    stagingFile.delete()
                    return@withContext DocumentSaveResult.Failure(message(R.string.doc_engine_digest, "تعذر حساب بصمة التحقق للملف المؤقت"))
                }

            detectConflict(targetFile, original)?.let {
                stagingFile.delete()
                return@withContext it
            }

            // 3. Create verified backup of original if target exists
            if (original.exists) {
                val bak = allocateUniqueTempFile(parent, ".sfm_doc_bak_")
                    ?: run {
                        stagingFile.delete()
                        return@withContext DocumentSaveResult.Failure(message(R.string.doc_engine_backup_create, "تعذر إنشاء نسخة احتياطية آمنة قبل الاستبدال"))
                    }
                backupFile = bak
                copyVerified(targetFile, bak)
                if (io.length(bak) != original.sizeBytes || io.computeSha256(bak) != original.sha256) {
                    bak.delete()
                    stagingFile.delete()
                    return@withContext DocumentSaveResult.Failure(
                        reason = message(R.string.doc_engine_backup_verify, "فشل التحقق من النسخة الاحتياطية؛ تم الإبقاء على الملف الأصلي دون تغيير"),
                        draftPreserved = draftSaved,
                    )
                }
            }

            draftSaved = saveRecoveryDraft(draftId, targetFile, stagingFile, expectedSha, backupFile, original.sha256)
            if (draftDir != null && !draftSaved) {
                return@withContext DocumentSaveResult.Failure(
                    reason = message(R.string.doc_engine_journal, "تعذر حفظ سجل الاسترداد قبل نشر الملف"),
                    backupPreservedPath = backupFile?.absolutePath,
                )
            }

            onBeforeCommitReplace?.invoke(stagingFile, targetFile, backupFile)

            detectConflict(targetFile, original)?.let {
                stagingFile.delete()
                return@withContext it
            }
            // Publish without unlinking a destination. Keep rollback material if publication fails.
            val replaced = if (original.exists) {
                replaceTargetFromStaging(stagingFile, targetFile)
            } else {
                when (io.moveNoReplace(stagingFile, targetFile)) {
                    MoveNoReplaceResult.SUCCESS -> true
                    MoveNoReplaceResult.ALREADY_EXISTS -> {
                        stagingFile.delete()
                        return@withContext DocumentSaveResult.DestinationExists(targetFile)
                    }
                    MoveNoReplaceResult.FAILED -> false
                }
            }
            if (!replaced) {
                return@withContext DocumentSaveResult.Failure(
                    reason = message(R.string.doc_engine_replacement, "تعذر استبدال الملف الوجهة بأمان"),
                    backupPreservedPath = backupFile?.takeIf { it.exists() }?.absolutePath,
                    draftPreserved = draftSaved,
                )
            }

            // 5. Verify committed destination matches expected size & SHA-256
            val destLen = io.length(targetFile)
            val destSha = io.computeSha256(targetFile)
            if (destLen != writtenBytes || destSha != expectedSha) {
                return@withContext DocumentSaveResult.Failure(
                    reason = message(R.string.doc_engine_post_save_verify, "فشل التحقق بعد الحفظ؛ تم الحفاظ على البيانات السابقة"),
                    backupPreservedPath = backupFile?.absolutePath,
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
            DocumentSaveResult.Failure(
                reason = t.message ?: message(R.string.doc_engine_save_failed, "فشلت عملية الحفظ الآمن"),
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
            return@withContext DocumentSaveResult.Failure(message(R.string.doc_engine_invalid_name, "اسم الملف غير صالح"))
        }
        val parent = destinationFile.parentFile
            ?: return@withContext DocumentSaveResult.Failure(message(R.string.doc_engine_destination_missing, "المجلد الوجهة غير متاح"))
        if (!io.exists(parent) || !io.isDirectory(parent)) {
            return@withContext DocumentSaveResult.Failure(message(R.string.doc_engine_destination_absent, "المجلد الوجهة غير موجود"))
        }
        if (!io.canWrite(parent)) {
            return@withContext DocumentSaveResult.Failure(message(R.string.doc_engine_destination_write, "لا توجد صلاحية للكتابة في المجلد الوجهة"))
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
            if (nameErr != null) throw IOException(message(R.string.doc_engine_invalid_name, "اسم الملف غير صالح"))
            if (!io.exists(parentDir) || !io.isDirectory(parentDir)) {
                throw IOException(message(R.string.doc_engine_folder_absent, "المجلد غير موجود"))
            }
            if (!io.canWrite(parentDir)) {
                throw IOException(message(R.string.doc_engine_folder_unwritable, "لا توجد صلاحية للكتابة في هذا المجلد"))
            }
            val target = File(parentDir, clean)
            if (io.exists(target) || io.isSymbolicLink(target)) {
                throw IOException(message(R.string.doc_engine_name_exists, "يوجد ملف بنفس الاسم بالفعل"))
            }
            val staging = allocateUniqueTempFile(parentDir, ".sfm_doc_new_")
                ?: throw IOException(message(R.string.doc_engine_temporary_file, "تعذر إنشاء الملف المؤقت"))
            try {
                io.openOutputStream(staging, syncOnClose = true).use { out ->
                    writePayload(out)
                }
                val check = validator(staging)
                if (check.isFailure) {
                    throw check.exceptionOrNull() ?: IOException(message(R.string.doc_engine_new_validation, "فشل التحقق من بنية الملف الجديد"))
                }
                when (io.moveNoReplace(staging, target)) {
                    MoveNoReplaceResult.SUCCESS -> Unit
                    MoveNoReplaceResult.ALREADY_EXISTS -> throw IOException(message(R.string.doc_engine_name_exists, "يوجد ملف بنفس الاسم بالفعل"))
                    MoveNoReplaceResult.FAILED -> throw IOException(message(R.string.doc_engine_new_save, "تعذر حفظ الملف الجديد"))
                }
                if (!io.exists(target)) throw IOException(message(R.string.doc_engine_new_verify, "تعذر التحقق من وجود الملف بعد الإنشاء"))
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
            if (!isDraftId(id) || meta.name != "$id.draft.meta") continue
            val target = props.getProperty("targetPath") ?: continue
            val savedAt = props.getProperty("savedAtMillis")?.toLongOrNull() ?: 0L
            val payloadFile = File(dir, "$id.draft.bin")
            val expectedSha = props.getProperty("expectedSha256")
            if (payloadFile.isFile && !io.isSymbolicLink(payloadFile) &&
                (expectedSha == null || runCatching { io.computeSha256(payloadFile) }.getOrNull() == expectedSha)
            ) {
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

    suspend fun recoverCompletedSaves(): List<DocumentDraftSnapshot> = withContext(Dispatchers.IO) {
        val dir = draftDir ?: return@withContext emptyList()
        for (meta in dir.listFiles().orEmpty()) {
            if (!meta.isFile || !meta.name.endsWith(".draft.meta")) continue
            runCatching {
                val props = Properties().apply { meta.inputStream().use { load(it) } }
                val id = props.getProperty("id") ?: return@runCatching
                if (!isDraftId(id) || meta.name != "$id.draft.meta") return@runCatching
                val target = File(props.getProperty("targetPath") ?: return@runCatching)
                val expectedSha = props.getProperty("expectedSha256") ?: return@runCatching
                if (!io.isSymbolicLink(target) && io.isFile(target) && io.computeSha256(target) == expectedSha) {
                    val parent = target.parentFile ?: return@runCatching
                    val stagingCleaned = cleanVerifiedArtifact(parent, props.getProperty("stagingName"), ".sfm_doc_tmp_", expectedSha)
                    val backupCleaned = cleanVerifiedArtifact(parent, props.getProperty("backupName"), ".sfm_doc_bak_", props.getProperty("backupSha256"))
                    if (stagingCleaned && backupCleaned) removeRecoveryDraft(id)
                }
            }
        }
        listDraftSnapshots()
    }

    private fun isDraftId(id: String): Boolean = runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)

    private fun cleanVerifiedArtifact(parent: File, name: String?, prefix: String, digest: String?): Boolean {
        if (name == null) return true
        if (!name.startsWith(prefix) || File(name).name != name || digest == null) return false
        val file = File(parent, name)
        if (io.isSymbolicLink(file)) return false
        return !io.exists(file) || (io.isFile(file) && io.computeSha256(file) == digest && io.delete(file))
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
                if (id != null && isDraftId(id) && meta.name == "$id.draft.meta") {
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

    private fun detectConflict(target: File, expected: DocumentFileBaseline): DocumentSaveResult? {
        if (!expected.exists) {
            return if (io.exists(target) || io.isSymbolicLink(target)) {
                DocumentSaveResult.DestinationExists(target)
            } else null
        }
        val exists = io.exists(target)
        if (exists && !io.isSymbolicLink(target) && io.isFile(target) && expected.sha256 != null &&
            runCatching { io.computeSha256(target) }.getOrNull() == expected.sha256
        ) return null
        return DocumentSaveResult.ExternalConflict(
            currentModifiedMillis = if (exists) io.lastModified(target) else 0L,
            currentSizeBytes = if (exists) io.length(target) else 0L,
            deletedExternally = !exists,
        )
    }

    private fun replaceTargetFromStaging(staging: File, target: File): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O || android.os.Build.VERSION.SDK_INT == 0) {
            return runCatching {
                Files.move(
                    staging.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
                true
            }.getOrDefault(false)
        }
        return runCatching {
            android.system.Os.rename(staging.absolutePath, target.absolutePath)
            true
        }.getOrDefault(false)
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

    private fun saveRecoveryDraft(
        draftId: String,
        target: File,
        staging: File,
        expectedSha: String,
        backup: File?,
        backupSha: String?,
    ): Boolean {
        val dir = draftDir ?: return false
        return runCatching {
            if (!dir.exists()) dir.mkdirs()
            val payloadFile = File(dir, "$draftId.draft.bin")
            val metaFile = File(dir, "$draftId.draft.meta")
            copyVerified(staging, payloadFile)
            if (io.computeSha256(payloadFile) != expectedSha) return false
            val props = Properties().apply {
                setProperty("id", draftId)
                setProperty("targetPath", target.absolutePath)
                setProperty("savedAtMillis", System.currentTimeMillis().toString())
                setProperty("expectedSha256", expectedSha)
                setProperty("stagingName", staging.name)
                if (backup != null && backupSha != null) {
                    setProperty("backupName", backup.name)
                    setProperty("backupSha256", backupSha)
                }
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
