package com.example.data

import android.os.Build
import com.example.model.ItemFailure
import com.example.model.OperationErrorCode
import com.example.model.RestoreConflictChoice
import com.example.model.RestoreDestinationMode
import com.example.model.RestoreOutcome
import com.example.model.StorageRoot
import com.example.model.TrashEntry
import com.example.model.TrashMoveResult
import com.example.model.TrashRecoveryReport
import com.example.model.TrashTransactionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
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
) {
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
            for (metaFile in files) {
                if (!metaFile.name.endsWith(META_EXT)) continue
                val entry = readMetadata(metaFile) ?: continue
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
                        reason = "لا يمكن نقل سلة المحذوفات أو محتوياتها إلى السلة",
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
                        reason = "لا يمكن حذف المجلد الجذري المحمي",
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
                        reason = "تم رفض العملية على الرابط الرمزي لأسباب أمنية",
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
                        reason = "العنصر غير موجود",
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
                        reason = "لا يمكن حذف وحدة التخزين نفسها",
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
                        reason = "تعذر حفظ بيانات السلة: ${e.message ?: "خطأ"}",
                        errorCode = OperationErrorCode.JOURNAL_FAILURE,
                    )
                )
                continue
            }

            val transferOk = transferToTarget(src, trashTarget, isDir, sourceSha256, isCancelled)
            if (!transferOk) {
                deleteRecursivelyBestEffort(trashTarget)
                removeMetadata(metaDir, id)
                if (isCancelled()) {
                    cancelled = true
                    break
                }
                failed.add(
                    ItemFailure(
                        path = rawPath,
                        name = src.name,
                        reason = "تعذر نقل العنصر إلى سلة المحذوفات وتم الحفاظ على الملف الأصلي",
                        errorCode = OperationErrorCode.WRITE_FAILURE,
                    )
                )
                continue
            }

            val committedEntry = pendingEntry.copy(transactionState = TrashTransactionState.TRASHED)
            try {
                writeMetadata(metaDir, committedEntry)
            } catch (e: Throwable) {
                // Keep trash payload if source already moved, or restore if possible
                if (!io.exists(src)) {
                    io.moveNoReplace(trashTarget, src)
                }
                deleteRecursivelyBestEffort(trashTarget)
                removeMetadata(metaDir, id)
                failed.add(
                    ItemFailure(
                        path = rawPath,
                        name = src.name,
                        reason = "تعذر تأكيد سجل سلة المحذوفات: ${e.message ?: "خطأ"}",
                        errorCode = OperationErrorCode.JOURNAL_FAILURE,
                    )
                )
                continue
            }

            // If copy-based fallback left source intact, delete source ONLY AFTER verified transfer & durable TRASHED metadata
            if (io.exists(src)) {
                if (!deleteRecursivelyBestEffort(src)) {
                    // Keep original if deletion failed? No, we already committed TRASHED; roll back trash to avoid duplicates
                    deleteRecursivelyBestEffort(trashTarget)
                    removeMetadata(metaDir, id)
                    failed.add(
                        ItemFailure(
                            path = rawPath,
                            name = src.name,
                            reason = "تعذر إزالة الملف الأصلي بعد النسخ الآمن",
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
            if (!io.exists(trashFile)) {
                failed.add(
                    ItemFailure(
                        path = entry.originalPath,
                        name = entry.originalName,
                        reason = "ملف السلة غير موجود أو تم فصله",
                        errorCode = OperationErrorCode.FILE_NOT_FOUND,
                    )
                )
                continue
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
                                reason = "لم يتم تحديد مجلد الاستعادة البديل",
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
                        reason = "لا يمكن الاستعادة إلى داخل سلة المحذوفات",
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
                        reason = "وجهة الاستعادة غير متاحة أو غير قابلة للكتابة",
                        errorCode = OperationErrorCode.DEST_UNAVAILABLE,
                    )
                )
                continue
            }

            var conflictBackupFile: File? = null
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
                        val backupCandidate = File(parentDir, ".sfm_restore_bak_${entry.id}_${sanitizeTrashFileName(entry.originalName)}")
                        if (io.moveNoReplace(targetFile, backupCandidate) == MoveNoReplaceResult.SUCCESS) {
                            conflictBackupFile = backupCandidate
                        } else {
                            failed.add(
                                ItemFailure(
                                    path = targetFile.absolutePath,
                                    name = entry.originalName,
                                    reason = "تعذر أخذ نسخة احتياطية آمنة قبل الاستبدال",
                                    errorCode = OperationErrorCode.BACKUP_RESTORE_FAILED,
                                )
                            )
                            continue
                        }
                    }
                }
            }

            val pendingRestore = entry.copy(transactionState = TrashTransactionState.PENDING_RESTORE)
            runCatching { writeMetadata(metaDir, pendingRestore) }

            val ok = transferToTarget(trashFile, targetFile, entry.isDirectory, entry.sha256, isCancelled)
            if (!ok) {
                if (conflictBackupFile != null && !io.exists(targetFile)) {
                    io.moveNoReplace(conflictBackupFile, targetFile)
                }
                runCatching { writeMetadata(metaDir, entry.copy(transactionState = TrashTransactionState.TRASHED)) }
                if (isCancelled()) {
                    cancelled = true
                    break
                }
                failed.add(
                    ItemFailure(
                        path = targetFile.absolutePath,
                        name = entry.originalName,
                        reason = "فشلت عملية الاستعادة مع الحفاظ على العنصر في السلة",
                        errorCode = OperationErrorCode.WRITE_FAILURE,
                    )
                )
                continue
            }

            if (conflictBackupFile != null && io.exists(conflictBackupFile)) {
                deleteRecursivelyBestEffort(conflictBackupFile)
            }

            if (io.exists(trashFile)) {
                deleteRecursivelyBestEffort(trashFile)
            }
            removeMetadata(metaDir, entry.id)
            restored.add(entry.copy(originalPath = targetFile.absolutePath))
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
                    reason = "يتطلب الحذف النهائي تأكيداً صريحاً من المستخدم",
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
                        reason = "تعذر حذف العنصر نهائياً من السلة",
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
                    reason = "يتطلب تفريغ سلة المحذوفات تأكيداً صريحاً من المستخدم",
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
            val warnings = mutableListOf<String>()

            for (root in storageRoots) {
                if (!root.isAccessible) continue
                val trashDir = getTrashDir(root.path)
                val metaDir = getMetadataDir(root.path)
                if (!io.exists(metaDir) || !io.isDirectory(metaDir)) continue

                val referencedTrashNames = mutableSetOf<String>()
                val metaFiles = io.listFilesStrict(metaDir).orEmpty()

                for (metaFile in metaFiles) {
                    if (!metaFile.name.endsWith(META_EXT)) continue
                    val entry = readMetadata(metaFile)
                    if (entry == null) {
                        metaFile.delete()
                        cleanedOrphans++
                        continue
                    }

                    val trashFile = File(entry.trashPath)
                    val origFile = File(entry.originalPath)

                    when (entry.transactionState) {
                        TrashTransactionState.PENDING_TRASH -> {
                            if (io.exists(origFile)) {
                                // Original is intact -> roll back incomplete trash
                                if (io.exists(trashFile)) deleteRecursivelyBestEffort(trashFile)
                                removeMetadata(metaDir, entry.id)
                                rolledBack++
                            } else if (io.exists(trashFile)) {
                                // Original moved to trash before crash -> promote to TRASHED
                                runCatching {
                                    writeMetadata(metaDir, entry.copy(transactionState = TrashTransactionState.TRASHED))
                                }
                                referencedTrashNames.add(trashFile.name)
                                recovered++
                            } else {
                                removeMetadata(metaDir, entry.id)
                                cleanedOrphans++
                            }
                        }
                        TrashTransactionState.PENDING_RESTORE -> {
                            if (io.exists(origFile)) {
                                // Restore finished at destination -> clean up trash & meta
                                if (io.exists(trashFile)) deleteRecursivelyBestEffort(trashFile)
                                removeMetadata(metaDir, entry.id)
                                recovered++
                            } else if (io.exists(trashFile)) {
                                // Restore did not complete -> revert to TRASHED
                                runCatching {
                                    writeMetadata(metaDir, entry.copy(transactionState = TrashTransactionState.TRASHED))
                                }
                                referencedTrashNames.add(trashFile.name)
                                rolledBack++
                            } else {
                                removeMetadata(metaDir, entry.id)
                                cleanedOrphans++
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
                            warnings.add("تعذر تنظيف ملف يتيم: ${child.name}")
                        }
                    }
                }
            }

            TrashRecoveryReport(
                recoveredCount = recovered,
                rolledBackCount = rolledBack,
                cleanedOrphansCount = cleanedOrphans,
                warnings = warnings,
            )
        }

    private fun transferToTarget(
        src: File,
        dest: File,
        isDir: Boolean,
        expectedSha256: String?,
        isCancelled: () -> Boolean,
    ): Boolean {
        if (io.isSymbolicLink(src)) return false
        val moveResult = io.moveNoReplace(src, dest)
        if (moveResult == MoveNoReplaceResult.SUCCESS) {
            return true
        }
        if (moveResult == MoveNoReplaceResult.ALREADY_EXISTS) {
            return false
        }
        // Fallback: verified copy (only for same/cross-FS when moveNoReplace unavailable)
        return if (isDir) {
            copyDirectoryVerified(src, dest, isCancelled)
        } else {
            copyFileVerified(src, dest, expectedSha256, isCancelled)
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

    private fun writeMetadata(metaDir: File, entry: TrashEntry) {
        if (!metaDir.exists() && !metaDir.mkdirs()) {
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
        }

        val primary = File(metaDir, "${entry.id}$META_EXT")
        val newFile = File(metaDir, "${entry.id}$META_NEW_EXT")
        val bakFile = File(metaDir, "${entry.id}$META_BAK_EXT")

        FileOutputStream(newFile).use { fos ->
            val writer = OutputStreamWriter(fos, Charsets.UTF_8)
            props.store(writer, null)
            writer.flush()
            fos.flush()
            if (syncMetadataWrites) {
                runCatching { fos.fd.sync() }
            }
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
            val props = Properties()
            FileInputStream(file).use { fis ->
                InputStreamReader(fis, Charsets.UTF_8).use { reader ->
                    props.load(reader)
                }
            }
            val id = props.getProperty("id")?.takeIf { it.isNotBlank() } ?: return@runCatching null
            val originalPath = props.getProperty("originalPath")?.takeIf { it.isNotBlank() } ?: return@runCatching null
            val trashPath = props.getProperty("trashPath")?.takeIf { it.isNotBlank() } ?: return@runCatching null
            val originalName = props.getProperty("originalName") ?: File(originalPath).name
            val isDirectory = props.getProperty("isDirectory")?.toBooleanStrictOrNull() ?: false
            val sizeBytes = props.getProperty("sizeBytes")?.toLongOrNull() ?: 0L
            val deletedAtMillis = props.getProperty("deletedAtMillis")?.toLongOrNull() ?: 0L
            val volumeId = props.getProperty("volumeId") ?: ""
            val volumeRootPath = props.getProperty("volumeRootPath") ?: ""
            val stateName = props.getProperty("transactionState") ?: TrashTransactionState.TRASHED.name
            val state = TrashTransactionState.valueOf(stateName)
            val sha = props.getProperty("sha256")?.takeIf { it.isNotBlank() }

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
