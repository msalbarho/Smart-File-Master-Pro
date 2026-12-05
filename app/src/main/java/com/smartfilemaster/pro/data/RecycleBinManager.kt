package com.smartfilemaster.pro.data

import android.content.Context
import androidx.annotation.StringRes
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.util.AppLanguage
import android.os.Build
import com.smartfilemaster.pro.model.ItemFailure
import com.smartfilemaster.pro.model.OperationErrorCode
import com.smartfilemaster.pro.model.RestoreConflictChoice
import com.smartfilemaster.pro.model.RestoreDestinationMode
import com.smartfilemaster.pro.model.RestoreOutcome
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.model.TrashEntry
import com.smartfilemaster.pro.model.TrashMoveResult
import com.smartfilemaster.pro.model.TrashRecoveryReport
import com.smartfilemaster.pro.model.TrashTransactionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.UUID

class RecycleBinManager(
    private val io: FileIoAdapter = LocalFileIoAdapter(),
    private val syncMetadataWrites: Boolean = true,
    private val messageContext: Context? = null,
) {
    private fun message(@StringRes id: Int, fallback: String, vararg args: Any): String =
        messageContext?.let { AppLanguage.localizedContext(it).getString(id, *args) } ?: fallback

    companion object {
        const val TRASH_DIR_NAME = ".sfm_trash"
        private const val METADATA_DIR_NAME = ".metadata"
        private const val META_EXT = ".meta"
        private const val META_NEW_EXT = ".meta.new"
        private const val META_BAK_EXT = ".meta.bak"
        private const val COPY_BUFFER_SIZE = 64 * 1024

        fun isInsideTrash(path: String): Boolean {
            if (path.isBlank()) return false
            val normalized = path.replace('\\', '/')
            return normalized == TRASH_DIR_NAME ||
                normalized.endsWith("/$TRASH_DIR_NAME") ||
                normalized.contains("/$TRASH_DIR_NAME/") ||
                normalized.startsWith("$TRASH_DIR_NAME/")
        }
    }

    fun getTrashDir(volumeRootPath: String): File = File(volumeRootPath, TRASH_DIR_NAME)

    fun getMetadataDir(volumeRootPath: String): File = File(getTrashDir(volumeRootPath), METADATA_DIR_NAME)

    fun resolveVolumeForPath(path: String, storageRoots: List<StorageRoot>): StorageRoot? {
        val targetCanon = io.canonicalPathStrict(File(path)) ?: File(path).absolutePath
        val normalizedTarget = normalizePath(targetCanon)
        return storageRoots
            .filter { root ->
                val rootCanon = io.canonicalPathStrict(File(root.path)) ?: File(root.path).absolutePath
                val normalizedRoot = normalizePath(rootCanon)
                normalizedTarget == normalizedRoot || normalizedTarget.startsWith("$normalizedRoot/")
            }
            .maxByOrNull { it.path.length }
    }

    suspend fun getTrashStats(storageRoots: List<StorageRoot>): Pair<Long, Int> = withContext(Dispatchers.IO) {
        val entries = listEntries(storageRoots)
        val totalSize = entries.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        totalSize to entries.size
    }

    suspend fun listEntries(storageRoots: List<StorageRoot>): List<TrashEntry> = withContext(Dispatchers.IO) {
        val seenIds = mutableSetOf<String>()
        val seenTrashPaths = mutableSetOf<String>()
        val entries = mutableListOf<TrashEntry>()

        for (root in storageRoots) {
            if (!root.isAccessible) continue
            val metaDir = getMetadataDir(root.path)
            if (!io.exists(metaDir) || !io.isDirectory(metaDir)) continue
            val files = io.listFilesStrict(metaDir) ?: continue
            val candidateIds = files.mapNotNull { extractMetaEntryId(it.name) }.distinct()
            for (id in candidateIds) {
                val primaryMeta = File(metaDir, "$id$META_EXT")
                val backupMeta = File(metaDir, "$id$META_BAK_EXT")
                val entry = (if (io.exists(primaryMeta)) readMetadata(primaryMeta) else null)
                    ?: (if (io.exists(backupMeta)) readMetadata(backupMeta) else null)
                    ?: continue
                if (entry.transactionState != TrashTransactionState.TRASHED &&
                    entry.transactionState != TrashTransactionState.PENDING_RESTORE
                ) {
                    continue
                }
                val trashFile = File(entry.trashPath)
                if (!io.exists(trashFile)) continue
                val normTrash = normalizePath(io.canonicalPathStrict(trashFile) ?: trashFile.absolutePath)
                if (seenIds.add(entry.id) && seenTrashPaths.add(normTrash)) {
                    entries.add(entry)
                }
            }
        }
        entries.sortedByDescending { it.deletedAtMillis }
    }

    suspend fun moveToTrash(
        paths: List<String>,
        storageRoots: List<StorageRoot>,
        protectedRoots: Set<String> = emptySet(),
        isCancelled: () -> Boolean = { false },
    ): TrashMoveResult = withContext(Dispatchers.IO) {
        val succeeded = mutableListOf<String>()
        val unsupported = mutableListOf<String>()
        val failed = mutableListOf<ItemFailure>()
        val trashedEntries = mutableListOf<TrashEntry>()
        var cancelled = false

        val normalizedProtected = protectedRoots.map { normalizePath(it) }.toSet()

        for (rawPath in paths) {
            if (isCancelled()) {
                cancelled = true
                break
            }

            val src = File(rawPath)
            val normSrc = normalizePath(io.canonicalPathStrict(src) ?: src.absolutePath)

            if (isInsideTrash(rawPath) || isInsideTrash(normSrc)) {
                failed.add(
                    ItemFailure(
                        path = rawPath,
                        name = src.name,
                        reason = message(R.string.trash_engine_self, "لا يمكن نقل سلة المحذوفات أو محتوياتها إلى السلة"),
                        errorCode = OperationErrorCode.SELF_OR_DESCENDANT,
                    )
                )
                continue
            }

            if (normSrc in normalizedProtected) {
                failed.add(
                    ItemFailure(
                        path = rawPath,
                        name = src.name,
                        reason = message(R.string.trash_engine_protected_root, "لا يمكن حذف المجلد الجذري المحمي"),
                        errorCode = OperationErrorCode.PROTECTED_ROOT,
                    )
                )
                continue
            }

            if (io.isSymbolicLink(src)) {
                failed.add(
                    ItemFailure(
                        path = rawPath,
                        name = src.name,
                        reason = message(R.string.trash_engine_symlink, "تم رفض العملية على الرابط الرمزي لأسباب أمنية"),
                        errorCode = OperationErrorCode.SYMLINK_UNSUPPORTED,
                    )
                )
                continue
            }

            if (!io.exists(src)) {
                failed.add(
                    ItemFailure(
                        path = rawPath,
                        name = src.name,
                        reason = message(R.string.trash_engine_missing, "العنصر غير موجود"),
                        errorCode = OperationErrorCode.FILE_NOT_FOUND,
                    )
                )
                continue
            }

            val volume = resolveVolumeForPath(rawPath, storageRoots)
            if (volume == null || !volume.isAccessible || volume.isReadOnly) {
                unsupported.add(rawPath)
                continue
            }

            val trashDir = getTrashDir(volume.path)
            val metaDir = getMetadataDir(volume.path)
            if ((!io.exists(trashDir) && !io.mkdirs(trashDir)) ||
                (!io.exists(metaDir) && !io.mkdirs(metaDir)) ||
                io.isSymbolicLink(trashDir) || io.isSymbolicLink(metaDir) ||
                !io.canWrite(trashDir)
            ) {
                unsupported.add(rawPath)
                continue
            }

            // Ensure no path traversal outside volume root
            val volumeCanon = normalizePath(io.canonicalPathStrict(File(volume.path)) ?: volume.path)
            if (!normSrc.startsWith("$volumeCanon/") && normSrc != volumeCanon) {
                unsupported.add(rawPath)
                continue
            }
            if (normSrc == volumeCanon) {
                failed.add(
                    ItemFailure(
                        path = rawPath,
                        name = src.name,
                        reason = message(R.string.trash_engine_storage_volume, "لا يمكن حذف وحدة التخزين نفسها"),
                        errorCode = OperationErrorCode.PROTECTED_ROOT,
                    )
                )
                continue
            }

            val isDir = io.isDirectory(src)
            val entrySize = computeSizeBytes(src, isCancelled)
            if (isCancelled()) {
                cancelled = true
                break
            }

            val id = UUID.randomUUID().toString()
            val safeName = sanitizeTrashFileName(src.name.ifBlank { "item" })
            val trashTarget = File(trashDir, "${id}_$safeName")
            val sourceSha256 = if (!isDir) io.computeSha256(src, isCancelled) else null

            if (isCancelled()) {
                cancelled = true
                break
            }

            val pendingEntry = TrashEntry(
                id = id,
                originalPath = src.absolutePath,
                trashPath = trashTarget.absolutePath,
                originalName = src.name,
                isDirectory = isDir,
                sizeBytes = entrySize,
                deletedAtMillis = System.currentTimeMillis(),
                volumeId = volume.id,
                volumeRootPath = volume.path,
                transactionState = TrashTransactionState.PENDING_TRASH,
                sha256 = sourceSha256,
            )

            try {
                writeMetadata(metaDir, pendingEntry)
            } catch (e: Throwable) {
                failed.add(
                    ItemFailure(
                        path = rawPath,
                        name = src.name,
                        reason = message(R.string.trash_engine_metadata_write, "تعذر حفظ بيانات السلة: ${e.message ?: "خطأ"}"),
                        errorCode = OperationErrorCode.JOURNAL_FAILURE,
                    )
                )
                continue
            }

            val transfer = transferToTarget(src, trashTarget, isDir, sourceSha256, isCancelled)
            if (transfer == null) {
                if (!io.exists(trashTarget) && !io.isSymbolicLink(trashTarget)) removeMetadata(metaDir, id)
                if (isCancelled()) {
                    cancelled = true
                    break
                }
                failed.add(
                    ItemFailure(
                        path = rawPath,
                        name = src.name,
                        reason = message(R.string.trash_engine_move_preserved, "تعذر نقل العنصر إلى سلة المحذوفات وتم الحفاظ على الملف الأصلي"),
                        errorCode = OperationErrorCode.WRITE_FAILURE,
                    )
                )
                continue
            }

            val committedEntry = pendingEntry.copy(transactionState = TrashTransactionState.TRASHED)
            try {
                writeMetadata(metaDir, committedEntry)
            } catch (e: Throwable) {
                if (transfer == Transfer.MOVED && io.moveNoReplace(trashTarget, src) == MoveNoReplaceResult.SUCCESS) {
                    removeMetadata(metaDir, id)
                }
                failed.add(
                    ItemFailure(
                        path = rawPath,
                        name = src.name,
                        reason = message(R.string.trash_engine_metadata_confirm, "تعذر تأكيد سجل سلة المحذوفات: ${e.message ?: "خطأ"}"),
                        errorCode = OperationErrorCode.JOURNAL_FAILURE,
                    )
                )
                continue
            }

            // If copy-based fallback left source intact, delete source ONLY AFTER verified transfer & durable TRASHED metadata
            if (transfer == Transfer.COPIED && io.exists(src)) {
                val sourceVerified = if (isDir) {
                    val manifest = computeDirectoryManifest(trashTarget, isCancelled)
                    manifest != null && computeDirectoryManifest(src, isCancelled) == manifest
                } else {
                    val sha = io.computeSha256(trashTarget, isCancelled)
                    sha != null && sha == io.computeSha256(src, isCancelled)
                }
                if (!sourceVerified || !deleteRecursivelyBestEffort(src)) {
                    failed.add(
                        ItemFailure(
                            path = rawPath,
                            name = src.name,
                            reason = message(R.string.trash_engine_original_remove, "تعذر إزالة الملف الأصلي بعد النسخ الآمن"),
                            errorCode = OperationErrorCode.DELETE_FAILED,
                        )
                    )
                    continue
                }
            }

            succeeded.add(rawPath)
            trashedEntries.add(committedEntry)
        }

        TrashMoveResult(
            succeededPaths = succeeded,
            unsupportedPaths = unsupported,
            failedItems = failed,
            trashedEntries = trashedEntries,
            wasCancelled = cancelled,
        )
    }

    suspend fun restoreEntries(
        entries: List<TrashEntry>,
        mode: RestoreDestinationMode,
        alternativeDir: File? = null,
        onConflict: suspend (entry: TrashEntry, targetFile: File) -> RestoreConflictChoice = { _, _ -> RestoreConflictChoice.SKIP },
        isCancelled: () -> Boolean = { false },
    ): RestoreOutcome = withContext(Dispatchers.IO) {
        val restored = mutableListOf<TrashEntry>()
        val skipped = mutableListOf<TrashEntry>()
        val conflicted = mutableListOf<TrashEntry>()
        val failed = mutableListOf<ItemFailure>()
        var cancelled = false

        for (entry in entries) {
            if (isCancelled()) {
                cancelled = true
                break
            }

            val trashFile = File(entry.trashPath)
            if (!io.exists(trashFile) || io.isSymbolicLink(trashFile)) {
                failed.add(
                    ItemFailure(
                        path = entry.originalPath,
                        name = entry.originalName,
                        reason = message(R.string.trash_engine_payload_missing, "ملف السلة غير موجود أو تم فصله"),
                        errorCode = OperationErrorCode.FILE_NOT_FOUND,
                    )
                )
                continue
            }

            if (io.isDirectory(trashFile) != entry.isDirectory) {
                failed.add(
                    ItemFailure(
                        path = entry.originalPath,
                        name = entry.originalName,
                        reason = message(R.string.trash_engine_type_mismatch, "تعارض نوع العنصر داخل سلة المحذوفات"),
                        errorCode = OperationErrorCode.TYPE_MISMATCH,
                    )
                )
                continue
            }

            val expectedRestoreSha = if (!entry.isDirectory) {
                val computed = io.computeSha256(trashFile, isCancelled)
                if (computed == null) {
                    if (isCancelled()) {
                        cancelled = true
                        break
                    }
                    failed.add(
                        ItemFailure(
                            path = entry.originalPath,
                            name = entry.originalName,
                            reason = message(R.string.trash_engine_fingerprint_read, "تعذر قراءة أو التحقق من بصمة الملف داخل السلة"),
                            errorCode = OperationErrorCode.READ_FAILURE,
                        )
                    )
                    continue
                }
                if (entry.sha256 != null && !computed.equals(entry.sha256, ignoreCase = true)) {
                    failed.add(
                        ItemFailure(
                            path = entry.originalPath,
                            name = entry.originalName,
                            reason = message(R.string.trash_engine_fingerprint_mismatch, "فشل التحقق من سلامة الملف داخل سلة المحذوفات (عدم تطابق SHA-256)"),
                            errorCode = OperationErrorCode.VERIFICATION_FAILED,
                        )
                    )
                    continue
                }
                computed
            } else {
                null
            }

            val expectedRestoreManifest = if (entry.isDirectory) {
                val manifest = computeDirectoryManifest(trashFile, isCancelled)
                if (manifest == null) {
                    if (isCancelled()) {
                        cancelled = true
                        break
                    }
                    failed.add(
                        ItemFailure(
                            path = entry.originalPath,
                            name = entry.originalName,
                            reason = message(R.string.trash_engine_folder_unreadable, "تعذر قراءة محتويات المجلد أو يحتوي على رابط رمزي غير آمن داخل السلة"),
                            errorCode = OperationErrorCode.VERIFICATION_FAILED,
                        )
                    )
                    continue
                }
                manifest
            } else {
                null
            }

            val metaDir = getMetadataDir(entry.volumeRootPath)
            var targetFile = when (mode) {
                RestoreDestinationMode.ORIGINAL -> File(entry.originalPath)
                RestoreDestinationMode.ALTERNATIVE -> {
                    if (alternativeDir == null) {
                        failed.add(
                            ItemFailure(
                                path = entry.originalPath,
                                name = entry.originalName,
                                reason = message(R.string.trash_engine_alternative_missing, "لم يتم تحديد مجلد الاستعادة البديل"),
                                errorCode = OperationErrorCode.DEST_UNAVAILABLE,
                            )
                        )
                        continue
                    }
                    File(alternativeDir, entry.originalName)
                }
            }

            if (isInsideTrash(targetFile.absolutePath)) {
                failed.add(
                    ItemFailure(
                        path = targetFile.absolutePath,
                        name = entry.originalName,
                        reason = message(R.string.trash_engine_restore_to_bin, "لا يمكن الاستعادة إلى داخل سلة المحذوفات"),
                        errorCode = OperationErrorCode.SELF_OR_DESCENDANT,
                    )
                )
                continue
            }

            val parentDir = targetFile.parentFile
            if (parentDir == null || (!io.exists(parentDir) && !io.mkdirs(parentDir)) || !io.canWrite(parentDir)) {
                failed.add(
                    ItemFailure(
                        path = targetFile.absolutePath,
                        name = entry.originalName,
                        reason = message(R.string.trash_engine_restore_destination, "وجهة الاستعادة غير متاحة أو غير قابلة للكتابة"),
                        errorCode = OperationErrorCode.DEST_UNAVAILABLE,
                    )
                )
                continue
            }

            var isReplace = false
            var conflictBackupCandidate: File? = null
            var backupExpectedSha: String? = null
            var backupExpectedManifest: String? = null

            if (io.exists(targetFile) || io.isSymbolicLink(targetFile)) {
                when (onConflict(entry, targetFile)) {
                    RestoreConflictChoice.SKIP -> {
                        skipped.add(entry)
                        conflicted.add(entry)
                        continue
                    }
                    RestoreConflictChoice.RENAME -> {
                        targetFile = generateUniqueTarget(parentDir, entry.originalName)
                    }
                    RestoreConflictChoice.REPLACE -> {
                        isReplace = true
                        conflictBackupCandidate = generateConflictBackupFile(parentDir, entry.id, entry.originalName)
                        if (!io.isSymbolicLink(targetFile)) {
                            if (io.isDirectory(targetFile)) {
                                backupExpectedManifest = computeDirectoryManifest(targetFile, isCancelled)
                            } else if (io.isFile(targetFile)) {
                                backupExpectedSha = io.computeSha256(targetFile, isCancelled)
                            }
                        }
                        if (isCancelled()) {
                            cancelled = true
                            break
                        }
                    }
                }
            }

            val cleanBaseEntry = entry.copy(
                transactionState = TrashTransactionState.TRASHED,
                sha256 = entry.sha256 ?: expectedRestoreSha,
                restoreTargetPath = null,
                restoreBackupPath = null,
                restoreIsReplace = false,
                restoreExpectedSha256 = null,
                restoreExpectedManifest = null,
                restoreBackupExpectedSha256 = null,
                restoreBackupExpectedManifest = null,
            )

            // Persist durable PENDING_RESTORE metadata BEFORE touching existing destination or moving trash
            val pendingRestore = cleanBaseEntry.copy(
                transactionState = TrashTransactionState.PENDING_RESTORE,
                restoreTargetPath = targetFile.absolutePath,
                restoreBackupPath = conflictBackupCandidate?.absolutePath,
                restoreIsReplace = isReplace,
                restoreExpectedSha256 = expectedRestoreSha,
                restoreExpectedManifest = expectedRestoreManifest,
                restoreBackupExpectedSha256 = backupExpectedSha,
                restoreBackupExpectedManifest = backupExpectedManifest,
            )
            try {
                writeMetadata(metaDir, pendingRestore)
            } catch (e: Throwable) {
                failed.add(
                    ItemFailure(
                        path = targetFile.absolutePath,
                        name = entry.originalName,
                        reason = message(R.string.trash_engine_restore_journal, "تعذر حفظ سجل الاستعادة الآمن قبل تعديل الوجهة: ${e.message ?: "خطأ"}"),
                        errorCode = OperationErrorCode.JOURNAL_FAILURE,
                    )
                )
                continue
            }

            var conflictBackupFile: File? = null
            if (isReplace && conflictBackupCandidate != null) {
                if (io.moveNoReplace(targetFile, conflictBackupCandidate) == MoveNoReplaceResult.SUCCESS) {
                    conflictBackupFile = conflictBackupCandidate
                } else {
                    runCatching { writeMetadata(metaDir, cleanBaseEntry) }
                    failed.add(
                        ItemFailure(
                            path = targetFile.absolutePath,
                            name = entry.originalName,
                            reason = message(R.string.trash_engine_restore_backup, "تعذر أخذ نسخة احتياطية آمنة قبل الاستبدال"),
                            errorCode = OperationErrorCode.BACKUP_RESTORE_FAILED,
                        )
                    )
                    continue
                }
            }

            val transfer = transferToTarget(
                src = trashFile,
                dest = targetFile,
                isDir = entry.isDirectory,
                expectedSha256 = expectedRestoreSha,
                isCancelled = isCancelled,
            )
            val destinationVerified = transfer != null && verifyTargetIntegrity(
                target = targetFile,
                isDir = entry.isDirectory,
                expectedSha256 = expectedRestoreSha,
                expectedManifest = expectedRestoreManifest,
                isCancelled = isCancelled,
            )

            if (!destinationVerified) {
                if (!io.exists(trashFile) && io.exists(targetFile)) {
                    // Atomic rename moved trashFile -> targetFile before verification failure: preserve files and state for recovery
                    failed.add(
                        ItemFailure(
                            path = targetFile.absolutePath,
                            name = entry.originalName,
                            reason = message(R.string.trash_engine_restore_verify, "فشل التحقق من سلامة الملف المستعاد وتم الإبقاء على النسخ المتاحة"),
                            errorCode = OperationErrorCode.VERIFICATION_FAILED,
                        )
                    )
                    continue
                }
                // An unexpected destination may have been created by another process.
                // Preserve it and any backup until the conflict can be resolved explicitly.
                val backupRestored = if (conflictBackupFile != null && !io.exists(targetFile)) {
                    io.moveNoReplace(conflictBackupFile, targetFile) == MoveNoReplaceResult.SUCCESS
                } else {
                    conflictBackupFile == null && !io.exists(targetFile) && !io.isSymbolicLink(targetFile)
                }
                if (backupRestored) {
                    runCatching { writeMetadata(metaDir, cleanBaseEntry) }
                }
                if (isCancelled()) {
                    cancelled = true
                    break
                }
                failed.add(
                    ItemFailure(
                        path = targetFile.absolutePath,
                        name = entry.originalName,
                        reason = if (backupRestored) {
                            message(R.string.trash_engine_restore_rollback, "فشلت عملية الاستعادة مع الحفاظ على العنصر في السلة والوجهة")
                        } else {
                            message(R.string.trash_engine_restore_rollback_failed, "فشلت عملية الاستعادة وتعذر إرجاع النسخة الاحتياطية؛ تم الإبقاء على جميع الملفات")
                        },
                        errorCode = if (backupRestored) OperationErrorCode.WRITE_FAILURE else OperationErrorCode.BACKUP_RESTORE_FAILED,
                    )
                )
                continue
            }

            // Destination integrity verified! Only now remove conflict backup & trash payload & metadata
            val backupCleaned = if (conflictBackupFile != null && io.exists(conflictBackupFile)) {
                deleteRecursivelyBestEffort(conflictBackupFile)
            } else {
                true
            }

            val trashCleaned = if (io.exists(trashFile)) {
                deleteRecursivelyBestEffort(trashFile)
            } else {
                true
            }

            if (backupCleaned && trashCleaned) {
                removeMetadata(metaDir, entry.id)
            }
            restored.add(cleanBaseEntry.copy(originalPath = targetFile.absolutePath))
        }

        RestoreOutcome(
            restoredEntries = restored,
            skippedEntries = skipped,
            conflictedEntries = conflicted,
            failedItems = failed,
            wasCancelled = cancelled,
        )
    }

    suspend fun permanentlyDeleteEntries(
        entries: List<TrashEntry>,
        confirmedByUser: Boolean,
        isCancelled: () -> Boolean = { false },
    ): Pair<Int, List<ItemFailure>> = withContext(Dispatchers.IO) {
        if (!confirmedByUser) {
            return@withContext 0 to listOf(
                ItemFailure(
                    path = "",
                    name = "",
                    reason = message(R.string.trash_engine_confirm_delete, "يتطلب الحذف النهائي تأكيداً صريحاً من المستخدم"),
                    errorCode = OperationErrorCode.PERMISSION_DENIED,
                )
            )
        }

        var deletedCount = 0
        val failures = mutableListOf<ItemFailure>()

        for (entry in entries) {
            if (isCancelled()) break
            val metaDir = getMetadataDir(entry.volumeRootPath)
            runCatching {
                writeMetadata(metaDir, entry.copy(transactionState = TrashTransactionState.PENDING_PERMANENT_DELETE))
            }
            val trashFile = File(entry.trashPath)
            val payloadDeleted = if (io.exists(trashFile)) deleteRecursivelyBestEffort(trashFile) else true
            if (payloadDeleted) {
                removeMetadata(metaDir, entry.id)
                deletedCount++
            } else {
                failures.add(
                    ItemFailure(
                        path = entry.trashPath,
                        name = entry.originalName,
                        reason = message(R.string.trash_engine_delete_failed, "تعذر حذف العنصر نهائياً من السلة"),
                        errorCode = OperationErrorCode.DELETE_FAILED,
                    )
                )
            }
        }
        deletedCount to failures
    }

    suspend fun emptyTrash(
        storageRoots: List<StorageRoot>,
        confirmedByUser: Boolean,
        isCancelled: () -> Boolean = { false },
    ): Pair<Int, List<ItemFailure>> = withContext(Dispatchers.IO) {
        if (!confirmedByUser) {
            return@withContext 0 to listOf(
                ItemFailure(
                    path = "",
                    name = "",
                    reason = message(R.string.trash_engine_confirm_empty, "يتطلب تفريغ سلة المحذوفات تأكيداً صريحاً من المستخدم"),
                    errorCode = OperationErrorCode.PERMISSION_DENIED,
                )
            )
        }
        val entries = listEntries(storageRoots)
        permanentlyDeleteEntries(entries, confirmedByUser = true, isCancelled = isCancelled)
    }

    suspend fun recoverInterruptedTrashOperations(storageRoots: List<StorageRoot>): TrashRecoveryReport =
        withContext(Dispatchers.IO) {
            var recovered = 0
            var rolledBack = 0
            var cleanedOrphans = 0
            var ambiguous = 0
            val warnings = mutableListOf<String>()

            for (root in storageRoots) {
                if (!root.isAccessible) continue
                val trashDir = getTrashDir(root.path)
                val metaDir = getMetadataDir(root.path)
                if (!io.exists(metaDir) || !io.isDirectory(metaDir)) continue

                val referencedTrashNames = mutableSetOf<String>()
                val metaFiles = io.listFilesStrict(metaDir).orEmpty()
                val candidateIds = metaFiles.mapNotNull { extractMetaEntryId(it.name) }.distinct()

                for (id in candidateIds) {
                    val primaryMeta = File(metaDir, "$id$META_EXT")
                    val newMeta = File(metaDir, "$id$META_NEW_EXT")
                    val bakMeta = File(metaDir, "$id$META_BAK_EXT")

                    val primaryEntry = if (io.exists(primaryMeta)) readMetadata(primaryMeta) else null
                    val entry = if (primaryEntry != null) {
                        if (io.exists(newMeta)) newMeta.delete()
                        if (io.exists(bakMeta)) bakMeta.delete()
                        primaryEntry
                    } else {
                        val backupEntry = if (io.exists(bakMeta)) readMetadata(bakMeta) else null
                        if (backupEntry != null) {
                            runCatching { writeMetadata(metaDir, backupEntry) }
                            backupEntry
                        } else {
                            // Corrupted or unreadable metadata with no recoverable backup: preserve without deleting
                            warnings.add(message(R.string.trash_engine_corrupt_record, "تعذر قراءة سجل سلة المحذوفات التالف: $id", id))
                            ambiguous++
                            trashDir.listFiles()?.forEach { child ->
                                if (child.name.startsWith("${id}_")) referencedTrashNames.add(child.name)
                            }
                            continue
                        }
                    }

                    val trashFile = File(entry.trashPath)
                    val origFile = File(entry.originalPath)

                    when (entry.transactionState) {
                        TrashTransactionState.PENDING_TRASH -> {
                            if (io.exists(origFile)) {
                                val originalVerified = !entry.isDirectory && entry.sha256 != null &&
                                    !io.isSymbolicLink(origFile) && io.computeSha256(origFile) == entry.sha256
                                if (!io.exists(trashFile) || (originalVerified && deleteRecursivelyBestEffort(trashFile))) {
                                    removeMetadata(metaDir, entry.id)
                                    rolledBack++
                                } else {
                                    referencedTrashNames.add(trashFile.name)
                                    warnings.add(message(R.string.trash_engine_original_unverified, "تعذر التحقق من الملف الأصلي؛ تم الإبقاء على نسخة السلة: ${entry.originalName}", entry.originalName))
                                    ambiguous++
                                }
                            } else if (io.exists(trashFile)) {
                                runCatching {
                                    writeMetadata(metaDir, clearRestoreFields(entry, TrashTransactionState.TRASHED))
                                }
                                referencedTrashNames.add(trashFile.name)
                                recovered++
                            } else {
                                removeMetadata(metaDir, entry.id)
                                cleanedOrphans++
                            }
                        }
                        TrashTransactionState.PENDING_RESTORE -> {
                            val targetFile = File(entry.restoreTargetPath ?: entry.originalPath)
                            val backupFile = entry.restoreBackupPath?.let { File(it) }
                            val targetExists = io.exists(targetFile)
                            val trashExists = io.exists(trashFile)
                            val backupExists = backupFile != null && io.exists(backupFile)
                            val expectedSha = entry.restoreExpectedSha256 ?: entry.sha256
                            val hasIntegrityEvidence = if (entry.isDirectory) entry.restoreExpectedManifest != null else expectedSha != null
                            val targetVerified = targetExists && hasIntegrityEvidence && verifyTargetIntegrity(
                                target = targetFile,
                                isDir = entry.isDirectory,
                                expectedSha256 = expectedSha,
                                expectedManifest = entry.restoreExpectedManifest,
                            )

                            when {
                                !targetExists && backupExists -> {
                                    // Interrupted after moving conflict destination -> backupFile, before transfer completed
                                    val backupIsDir = entry.restoreBackupExpectedManifest != null || io.isDirectory(backupFile!!)
                                    val backupValid = verifyTargetIntegrity(
                                        target = backupFile!!,
                                        isDir = backupIsDir,
                                        expectedSha256 = entry.restoreBackupExpectedSha256,
                                        expectedManifest = entry.restoreBackupExpectedManifest,
                                    )
                                    if (backupValid && io.moveNoReplace(backupFile, targetFile) == MoveNoReplaceResult.SUCCESS) {
                                        runCatching {
                                            writeMetadata(metaDir, clearRestoreFields(entry, TrashTransactionState.TRASHED))
                                        }
                                        if (trashExists) referencedTrashNames.add(trashFile.name)
                                        rolledBack++
                                    } else {
                                        warnings.add(message(R.string.trash_engine_interrupted_restore, "تعذرت استعادة النسخة الاحتياطية عند مقاطعة الاسترجاع: ${entry.originalName}", entry.originalName))
                                        if (trashExists) referencedTrashNames.add(trashFile.name)
                                        ambiguous++
                                    }
                                }
                                targetVerified -> {
                                    // Destination integrity verified (SHA-256 / recursive directory manifest) before destructive cleanup
                                    val backupCleaned = if (backupExists) deleteRecursivelyBestEffort(backupFile!!) else true
                                    val trashCleaned = if (trashExists) deleteRecursivelyBestEffort(trashFile) else true
                                    if (backupCleaned && trashCleaned) {
                                        removeMetadata(metaDir, entry.id)
                                        recovered++
                                    } else {
                                        warnings.add(message(R.string.trash_engine_restore_cleanup, "تعذر إتمام تنظيف بقايا الاستعادة الآمنة: ${entry.originalName}", entry.originalName))
                                        if (io.exists(trashFile)) referencedTrashNames.add(trashFile.name)
                                        ambiguous++
                                    }
                                }
                                targetExists && !targetVerified -> {
                                    if (backupExists && trashExists) {
                                        warnings.add(message(R.string.trash_engine_backup_conflict, "تعارض أو عدم تطابق البصمة أثناء استعادة النسخة الاحتياطية: ${entry.originalName}", entry.originalName))
                                        referencedTrashNames.add(trashFile.name)
                                        ambiguous++
                                    } else if (!backupExists && entry.restoreIsReplace && trashExists) {
                                        // Interrupted right after writing PENDING_RESTORE, before backing up existing destination
                                        runCatching {
                                            writeMetadata(metaDir, clearRestoreFields(entry, TrashTransactionState.TRASHED))
                                        }
                                        referencedTrashNames.add(trashFile.name)
                                        rolledBack++
                                    } else {
                                        // Destination mismatch with no conflict backup: preserve both destination and trash payload
                                        warnings.add(message(R.string.trash_engine_restore_mismatch, "عدم تطابق SHA-256 أو المحتوى عند الاستعادة؛ تم الإبقاء على الوجهة ونسخة السلة: ${entry.originalName}", entry.originalName))
                                        if (trashExists) referencedTrashNames.add(trashFile.name)
                                        ambiguous++
                                    }
                                }
                                !targetExists && !backupExists && trashExists -> {
                                    // Interrupted before transfer began (or partial file cleaned): revert to TRASHED
                                    runCatching {
                                        writeMetadata(metaDir, clearRestoreFields(entry, TrashTransactionState.TRASHED))
                                    }
                                    referencedTrashNames.add(trashFile.name)
                                    rolledBack++
                                }
                                else -> {
                                    removeMetadata(metaDir, entry.id)
                                    cleanedOrphans++
                                }
                            }
                        }
                        TrashTransactionState.PENDING_PERMANENT_DELETE -> {
                            if (io.exists(trashFile)) deleteRecursivelyBestEffort(trashFile)
                            removeMetadata(metaDir, entry.id)
                            recovered++
                        }
                        TrashTransactionState.TRASHED -> {
                            if (!io.exists(trashFile)) {
                                removeMetadata(metaDir, entry.id)
                                cleanedOrphans++
                            } else {
                                referencedTrashNames.add(trashFile.name)
                            }
                        }
                    }
                }

                // Clean orphaned payloads inside .sfm_trash (excluding .metadata)
                io.listFilesStrict(trashDir).orEmpty().forEach { child ->
                    if (child.name != METADATA_DIR_NAME && child.name !in referencedTrashNames) {
                        if (deleteRecursivelyBestEffort(child)) {
                            cleanedOrphans++
                        } else {
                            warnings.add(message(R.string.trash_engine_orphan, "تعذر تنظيف ملف يتيم: ${child.name}", child.name))
                        }
                    }
                }
            }

            TrashRecoveryReport(
                recoveredCount = recovered,
                rolledBackCount = rolledBack,
                cleanedOrphansCount = cleanedOrphans,
                ambiguousCount = ambiguous,
                warnings = warnings,
            )
        }

    private enum class Transfer { MOVED, COPIED }

    private fun transferToTarget(
        src: File,
        dest: File,
        isDir: Boolean,
        expectedSha256: String?,
        isCancelled: () -> Boolean,
    ): Transfer? {
        if (io.isSymbolicLink(src)) return null
        val moveResult = io.moveNoReplace(src, dest)
        if (moveResult == MoveNoReplaceResult.SUCCESS) {
            return Transfer.MOVED
        }
        if (moveResult == MoveNoReplaceResult.ALREADY_EXISTS) {
            return null
        }
        // Copy across filesystems into a sibling owned by this operation. Publish only
        // after verification, so a collision cannot cause the copy to truncate a user file.
        val parent = dest.parentFile ?: return null
        val staging = File(parent, ".sfm_trash_stage_${UUID.randomUUID()}")
        val created = if (isDir) staging.mkdir() else io.createNewFileExclusive(staging)
        if (!created) return null
        return try {
            val copied = if (isDir) {
                val manifest = computeDirectoryManifest(src, isCancelled) ?: return null
                copyDirectoryVerified(src, staging, isCancelled) &&
                    computeDirectoryManifest(staging, isCancelled) == manifest
            } else {
                val sha = expectedSha256 ?: io.computeSha256(src, isCancelled) ?: return null
                copyFileVerified(src, staging, sha, isCancelled)
            }
            if (copied && !isCancelled() && io.moveNoReplace(staging, dest) == MoveNoReplaceResult.SUCCESS) {
                Transfer.COPIED
            } else null
        } finally {
            deleteRecursivelyBestEffort(staging)
        }
    }

    private fun copyFileVerified(
        src: File,
        dest: File,
        expectedSha256: String?,
        isCancelled: () -> Boolean,
    ): Boolean {
        val parent = dest.parentFile ?: return false
        if (!io.exists(parent) && !io.mkdirs(parent)) return false
        val expectedLen = io.length(src)
        val avail = io.usableSpaceBytes(parent)
        if (avail != null && avail < expectedLen) return false

        return try {
            io.openInputStream(src).use { input ->
                io.openOutputStream(dest, syncOnClose = true).use { output ->
                    val buf = ByteArray(COPY_BUFFER_SIZE)
                    while (true) {
                        if (isCancelled()) return false
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                    }
                    output.flush()
                }
            }
            if (io.length(dest) != expectedLen) return false
            if (expectedSha256 != null) {
                val actualSha = io.computeSha256(dest, isCancelled)
                if (actualSha == null || !actualSha.equals(expectedSha256, ignoreCase = true)) {
                    return false
                }
            }
            io.setLastModified(dest, io.lastModified(src))
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun copyDirectoryVerified(
        srcDir: File,
        destDir: File,
        isCancelled: () -> Boolean,
    ): Boolean {
        if (!io.exists(destDir) && !io.mkdirs(destDir)) return false
        val children = io.listFilesStrict(srcDir) ?: return false
        for (child in children) {
            if (isCancelled()) return false
            if (io.isSymbolicLink(child)) return false
            val targetChild = File(destDir, child.name)
            val ok = if (io.isDirectory(child)) {
                copyDirectoryVerified(child, targetChild, isCancelled)
            } else {
                val sha = io.computeSha256(child, isCancelled)
                copyFileVerified(child, targetChild, sha, isCancelled)
            }
            if (!ok) return false
        }
        io.setLastModified(destDir, io.lastModified(srcDir))
        return true
    }

    private fun deleteRecursivelyBestEffort(target: File): Boolean {
        if (!io.exists(target) && !io.isSymbolicLink(target)) return true
        if (io.isSymbolicLink(target)) return io.delete(target)
        if (io.isDirectory(target)) {
            val children = io.listFilesStrict(target) ?: return false
            for (child in children) {
                if (!deleteRecursivelyBestEffort(child)) return false
            }
        }
        return io.delete(target)
    }

    private fun computeSizeBytes(target: File, isCancelled: () -> Boolean): Long {
        if (!io.exists(target) || io.isSymbolicLink(target)) return 0L
        if (io.isFile(target)) return io.length(target)
        var total = 0L
        val stack = ArrayDeque<File>()
        stack.addLast(target)
        while (stack.isNotEmpty() && !isCancelled()) {
            val dir = stack.removeLast()
            val children = io.listFilesStrict(dir) ?: continue
            for (child in children) {
                if (io.isSymbolicLink(child)) continue
                if (io.isDirectory(child)) {
                    stack.addLast(child)
                } else {
                    total += io.length(child).coerceAtLeast(0L)
                }
            }
        }
        return total
    }

    private fun generateUniqueTarget(parentDir: File, originalName: String): File {
        val dotIdx = originalName.lastIndexOf('.')
        val (base, ext) = if (dotIdx > 0) {
            originalName.substring(0, dotIdx) to originalName.substring(dotIdx)
        } else {
            originalName to ""
        }
        var counter = 1
        while (counter < 10_000) {
            val candidate = File(parentDir, "${base}_restored_$counter$ext")
            if (!io.exists(candidate) && !io.isSymbolicLink(candidate)) {
                return candidate
            }
            counter++
        }
        return File(parentDir, "${base}_${UUID.randomUUID().toString().take(6)}$ext")
    }

    private fun generateConflictBackupFile(parentDir: File, entryId: String, originalName: String): File {
        val safeName = sanitizeTrashFileName(originalName)
        val direct = File(parentDir, ".sfm_restore_bak_${entryId}_$safeName")
        if (!io.exists(direct) && !io.isSymbolicLink(direct)) return direct
        return File(parentDir, ".sfm_restore_bak_${entryId}_${UUID.randomUUID().toString().take(6)}_$safeName")
    }

    private fun clearRestoreFields(entry: TrashEntry, state: TrashTransactionState): TrashEntry {
        return entry.copy(
            transactionState = state,
            restoreTargetPath = null,
            restoreBackupPath = null,
            restoreIsReplace = false,
            restoreExpectedSha256 = null,
            restoreExpectedManifest = null,
            restoreBackupExpectedSha256 = null,
            restoreBackupExpectedManifest = null,
        )
    }

    private fun computeDirectoryManifest(root: File, isCancelled: () -> Boolean = { false }): String? {
        if (!io.exists(root) || !io.isDirectory(root) || io.isSymbolicLink(root)) return null
        val entries = mutableListOf<String>()
        val stack = ArrayDeque<Pair<File, String>>()
        stack.addLast(root to "")
        while (stack.isNotEmpty()) {
            if (isCancelled()) return null
            val (dir, prefix) = stack.removeLast()
            val children = io.listFilesStrict(dir) ?: return null
            for (child in children) {
                if (isCancelled()) return null
                if (io.isSymbolicLink(child)) return null
                val relPath = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                if (io.isDirectory(child)) {
                    entries.add("D:$relPath")
                    stack.addLast(child to relPath)
                } else {
                    val sha = io.computeSha256(child, isCancelled) ?: return null
                    entries.add("F:$relPath:${io.length(child)}:$sha")
                }
            }
        }
        return entries.sorted().joinToString("\n")
    }

    private fun verifyTargetIntegrity(
        target: File,
        isDir: Boolean,
        expectedSha256: String?,
        expectedManifest: String?,
        isCancelled: () -> Boolean = { false },
    ): Boolean {
        if (!io.exists(target) || io.isSymbolicLink(target)) return false
        if (io.isDirectory(target) != isDir) return false
        return if (isDir) {
            if (expectedManifest == null) true
            else computeDirectoryManifest(target, isCancelled) == expectedManifest
        } else {
            if (expectedSha256 != null) {
                val actual = io.computeSha256(target, isCancelled)
                actual != null && actual.equals(expectedSha256, ignoreCase = true)
            } else {
                true
            }
        }
    }

    private fun extractMetaEntryId(fileName: String): String? {
        return when {
            fileName.endsWith(META_EXT) -> fileName.removeSuffix(META_EXT)
            fileName.endsWith(META_BAK_EXT) -> fileName.removeSuffix(META_BAK_EXT)
            fileName.endsWith(META_NEW_EXT) -> fileName.removeSuffix(META_NEW_EXT)
            else -> null
        }?.takeIf { it.isNotBlank() }
    }

    private fun writeMetadata(metaDir: File, entry: TrashEntry) {
        if (!io.exists(metaDir) && !io.mkdirs(metaDir)) {
            throw IOException("Cannot create trash metadata dir: ${metaDir.absolutePath}")
        }
        val props = Properties().apply {
            setProperty("id", entry.id)
            setProperty("originalPath", entry.originalPath)
            setProperty("trashPath", entry.trashPath)
            setProperty("originalName", entry.originalName)
            setProperty("isDirectory", entry.isDirectory.toString())
            setProperty("sizeBytes", entry.sizeBytes.toString())
            setProperty("deletedAtMillis", entry.deletedAtMillis.toString())
            setProperty("volumeId", entry.volumeId)
            setProperty("volumeRootPath", entry.volumeRootPath)
            setProperty("transactionState", entry.transactionState.name)
            setProperty("sha256", entry.sha256 ?: "")
            setProperty("restoreTargetPath", entry.restoreTargetPath ?: "")
            setProperty("restoreBackupPath", entry.restoreBackupPath ?: "")
            setProperty("restoreIsReplace", entry.restoreIsReplace.toString())
            setProperty("restoreExpectedSha256", entry.restoreExpectedSha256 ?: "")
            if (entry.restoreExpectedManifest != null) {
                setProperty("restoreExpectedManifest", entry.restoreExpectedManifest)
            }
            setProperty("restoreBackupExpectedSha256", entry.restoreBackupExpectedSha256 ?: "")
            if (entry.restoreBackupExpectedManifest != null) {
                setProperty("restoreBackupExpectedManifest", entry.restoreBackupExpectedManifest)
            }
        }

        val primary = File(metaDir, "${entry.id}$META_EXT")
        val newFile = File(metaDir, "${entry.id}$META_NEW_EXT")
        val bakFile = File(metaDir, "${entry.id}$META_BAK_EXT")

        try {
            io.openOutputStream(newFile, syncOnClose = syncMetadataWrites).use { out ->
                val writer = OutputStreamWriter(out, Charsets.UTF_8)
                props.store(writer, null)
                writer.flush()
            }
        } catch (t: Throwable) {
            newFile.delete()
            throw t
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O || Build.VERSION.SDK_INT == 0) {
            try {
                Files.move(newFile.toPath(), primary.toPath(), StandardCopyOption.REPLACE_EXISTING)
                if (bakFile.exists()) bakFile.delete()
                return
            } catch (_: Throwable) {
                // Fall back to backup-and-rename
            }
        }

        if (primary.exists()) {
            if (bakFile.exists()) bakFile.delete()
            primary.renameTo(bakFile)
        }
        if (!newFile.renameTo(primary)) {
            if (bakFile.exists() && !primary.exists()) bakFile.renameTo(primary)
            newFile.delete()
            throw IOException("Failed to commit trash metadata for ${entry.id}")
        }
        if (bakFile.exists()) bakFile.delete()
    }

    private fun readMetadata(file: File): TrashEntry? {
        return runCatching {
            val metaDir = file.parentFile ?: return@runCatching null
            val trashDir = metaDir.parentFile ?: return@runCatching null
            val root = trashDir.parentFile ?: return@runCatching null
            if (io.isSymbolicLink(file) || io.isSymbolicLink(metaDir) || io.isSymbolicLink(trashDir)) return@runCatching null
            val props = Properties()
            io.openInputStream(file).use { fis ->
                InputStreamReader(fis, Charsets.UTF_8).use { reader ->
                    props.load(reader)
                }
            }
            val id = props.getProperty("id")?.takeIf { it.isNotBlank() } ?: return@runCatching null
            if (id != extractMetaEntryId(file.name) || !id.matches(Regex("[A-Za-z0-9_-]+"))) return@runCatching null
            val originalPath = props.getProperty("originalPath")?.takeIf { it.isNotBlank() } ?: return@runCatching null
            val trashPath = props.getProperty("trashPath")?.takeIf { it.isNotBlank() } ?: return@runCatching null
            val payload = File(trashPath)
            if (!payload.name.startsWith("${id}_") || io.isSymbolicLink(payload) ||
                io.canonicalPathStrict(payload.parentFile ?: return@runCatching null) != io.canonicalPathStrict(trashDir)
            ) return@runCatching null
            val canonicalRoot = io.canonicalPathStrict(root) ?: return@runCatching null
            val canonicalOriginal = io.canonicalPathStrict(File(originalPath)) ?: return@runCatching null
            if (!canonicalOriginal.startsWith(canonicalRoot.trimEnd(File.separatorChar) + File.separator) ||
                isInsideTrash(canonicalOriginal)
            ) return@runCatching null
            val originalName = props.getProperty("originalName") ?: File(originalPath).name
            val isDirectory = props.getProperty("isDirectory")?.toBooleanStrictOrNull() ?: false
            val sizeBytes = props.getProperty("sizeBytes")?.toLongOrNull() ?: 0L
            val deletedAtMillis = props.getProperty("deletedAtMillis")?.toLongOrNull() ?: 0L
            val volumeId = props.getProperty("volumeId") ?: ""
            val volumeRootPath = root.absolutePath
            val stateName = props.getProperty("transactionState") ?: TrashTransactionState.TRASHED.name
            val state = TrashTransactionState.valueOf(stateName)
            val sha = props.getProperty("sha256")?.takeIf { it.isNotBlank() }
            val restoreTargetPath = props.getProperty("restoreTargetPath")?.takeIf { it.isNotBlank() }
            val restoreBackupPath = props.getProperty("restoreBackupPath")?.takeIf { it.isNotBlank() }
            if (restoreBackupPath != null) {
                val backup = File(restoreBackupPath)
                val targetParent = File(restoreTargetPath ?: originalPath).parentFile ?: return@runCatching null
                val parent = backup.parentFile ?: return@runCatching null
                val canonicalParent = io.canonicalPathStrict(parent) ?: return@runCatching null
                if (!backup.name.startsWith(".sfm_restore_bak_${id}_") || io.isSymbolicLink(backup) ||
                    canonicalParent != io.canonicalPathStrict(targetParent)
                ) return@runCatching null
            }
            val restoreIsReplace = props.getProperty("restoreIsReplace")?.toBooleanStrictOrNull() ?: false
            val restoreExpectedSha256 = props.getProperty("restoreExpectedSha256")?.takeIf { it.isNotBlank() }
            val restoreExpectedManifest = props.getProperty("restoreExpectedManifest")
            val restoreBackupExpectedSha256 = props.getProperty("restoreBackupExpectedSha256")?.takeIf { it.isNotBlank() }
            val restoreBackupExpectedManifest = props.getProperty("restoreBackupExpectedManifest")

            TrashEntry(
                id = id,
                originalPath = originalPath,
                trashPath = trashPath,
                originalName = originalName,
                isDirectory = isDirectory,
                sizeBytes = sizeBytes,
                deletedAtMillis = deletedAtMillis,
                volumeId = volumeId,
                volumeRootPath = volumeRootPath,
                transactionState = state,
                sha256 = sha,
                restoreTargetPath = restoreTargetPath,
                restoreBackupPath = restoreBackupPath,
                restoreIsReplace = restoreIsReplace,
                restoreExpectedSha256 = restoreExpectedSha256,
                restoreExpectedManifest = restoreExpectedManifest,
                restoreBackupExpectedSha256 = restoreBackupExpectedSha256,
                restoreBackupExpectedManifest = restoreBackupExpectedManifest,
            )
        }.getOrNull()
    }

    private fun removeMetadata(metaDir: File, id: String) {
        File(metaDir, "$id$META_EXT").delete()
        File(metaDir, "$id$META_NEW_EXT").delete()
        File(metaDir, "$id$META_BAK_EXT").delete()
    }

    private fun sanitizeTrashFileName(name: String): String {
        return name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(80)
    }

    private fun normalizePath(path: String): String {
        val unified = path.replace('\\', '/')
        return if (unified.length > 1) unified.trimEnd('/') else unified
    }
}
