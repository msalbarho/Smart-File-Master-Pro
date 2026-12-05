package com.smartfilemaster.pro.data

import android.content.Context
import com.smartfilemaster.pro.util.AppLanguage
import com.smartfilemaster.pro.util.OperationMessageLocalizer

import com.smartfilemaster.pro.model.BatchOperationResult
import com.smartfilemaster.pro.model.ConflictDecision
import com.smartfilemaster.pro.model.ConflictPromptState
import com.smartfilemaster.pro.model.ConflictResolution
import com.smartfilemaster.pro.model.ConflictType
import com.smartfilemaster.pro.model.ItemFailure
import com.smartfilemaster.pro.model.JournalStage
import com.smartfilemaster.pro.model.ManifestEntry
import com.smartfilemaster.pro.model.ManifestEntryStatus
import com.smartfilemaster.pro.model.OperationErrorCode
import com.smartfilemaster.pro.model.OperationProgress
import com.smartfilemaster.pro.model.OperationStatus
import com.smartfilemaster.pro.model.OperationType
import com.smartfilemaster.pro.model.PartialMoveItem
import com.smartfilemaster.pro.model.RecoveryReport
import com.smartfilemaster.pro.model.RenameValidationResult
import com.smartfilemaster.pro.model.ReplacementTransaction
import com.smartfilemaster.pro.model.TransactionKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.SyncFailedException
import java.security.MessageDigest
import java.util.UUID

typealias ConflictResolver = suspend (ConflictPromptState) -> ConflictDecision

class FileOperationException(
    val errorCode: OperationErrorCode,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

class FileOperationsEngine(
    private val io: FileIoAdapter = LocalFileIoAdapter(),
    private val verifyChecksums: Boolean = true,
    private val journalStore: TransactionJournalStore? = null,
    private val onTransactionStage: ((JournalStage, ReplacementTransaction) -> Unit)? = null,
    private val messageContext: Context? = null,
) {
    private val operationMutex = Mutex()
    private val activePathsLock = Any()
    private val activePaths = mutableSetOf<String>()

    fun validateEntryName(rawName: String): String? {
        return validateEntryNameCode(rawName)?.let { defaultFallbackText(it) }
    }

    fun validateEntryNameCode(rawName: String): OperationErrorCode? {
        val name = rawName.trim()
        if (name.isEmpty() || name == "." || name == "..") return OperationErrorCode.INVALID_NAME
        if (name.contains('/') || name.contains('\\') || name.contains('\u0000')) {
            return OperationErrorCode.INVALID_NAME
        }
        if (name.any { it.code < 0x20 }) return OperationErrorCode.INVALID_NAME
        if (name.toByteArray(Charsets.UTF_8).size > 255) return OperationErrorCode.INVALID_NAME
        return null
    }

    fun validateRename(sourceFile: File, newNameRaw: String): RenameValidationResult {
        val name = newNameRaw.trim()
        val errorCode = validateEntryNameCode(name)
        if (errorCode != null) {
            return RenameValidationResult.Invalid(defaultFallbackText(errorCode), errorCode)
        }
        if (name == sourceFile.name) return RenameValidationResult.Unchanged

        val parent = sourceFile.parentFile
            ?: return RenameValidationResult.Invalid(defaultFallbackText(OperationErrorCode.DEST_UNAVAILABLE), OperationErrorCode.DEST_UNAVAILABLE)
        val target = File(parent, name)
        val srcCanon = io.canonicalPathStrict(sourceFile)
        val targetCanon = io.canonicalPathStrict(target)
        val isCaseOnlySameFile = srcCanon != null && targetCanon != null &&
            sourceFile.name.equals(name, ignoreCase = true) && targetCanon == srcCanon

        if (!isCaseOnlySameFile && (io.exists(target) || io.isSymbolicLink(target))) {
            return RenameValidationResult.Invalid(defaultFallbackText(OperationErrorCode.DUPLICATE_NAME), OperationErrorCode.DUPLICATE_NAME)
        }

        if (!io.isDirectory(sourceFile)) {
            val oldExt = sourceFile.extension
            val newExt = target.extension
            if (!oldExt.equals(newExt, ignoreCase = true)) {
                return RenameValidationResult.ExtensionChangedWarning(oldExt, newExt)
            }
        }
        return RenameValidationResult.Valid
    }

    fun isSamePath(a: File, b: File): Boolean {
        val aCanon = io.canonicalPathStrict(a) ?: return false
        val bCanon = io.canonicalPathStrict(b) ?: return false
        return aCanon == bCanon
    }

    fun isSameOrDescendant(potentialAncestor: File, candidate: File): Boolean {
        val ancestorCanon = io.canonicalPathStrict(potentialAncestor)?.trimEnd(File.separatorChar) ?: return true
        val candidateCanon = io.canonicalPathStrict(candidate)?.trimEnd(File.separatorChar) ?: return true
        if (ancestorCanon == candidateCanon) return true
        val prefix = if (ancestorCanon == File.separator) File.separator else "$ancestorCanon${File.separator}"
        return candidateCanon.startsWith(prefix)
    }

    fun deduplicateNestedSources(paths: List<String>): List<String> {
        val canonicalPairs = paths.distinct().map { it to File(it) }
            .sortedBy { (io.canonicalPathStrict(it.second) ?: it.first).length }
        val keptFiles = mutableListOf<File>()
        val keptPaths = mutableListOf<String>()
        for ((rawPath, file) in canonicalPairs) {
            val coveredByParent = keptFiles.any { parent ->
                io.isDirectory(parent) && isSameOrDescendant(parent, file)
            }
            if (!coveredByParent) {
                keptFiles.add(file)
                keptPaths.add(rawPath)
            }
        }
        return keptPaths
    }

    fun isProtectedRoot(path: String, protectedRoots: Set<String>): Boolean {
        val canonRaw = io.canonicalPathStrict(File(path)) ?: return true
        val canon = canonRaw.trimEnd(File.separatorChar).ifEmpty { File.separator }
        val systemProtected = setOf(
            File.separator,
            "/storage",
            "/storage/emulated",
            "/storage/emulated/0",
            "/sdcard",
            "/data",
            "/system",
        )
        if (canon in systemProtected) return true
        return protectedRoots.any { root ->
            val rootCanon = io.canonicalPathStrict(File(root))?.trimEnd(File.separatorChar) ?: return@any true
            canon == rootCanon
        }
    }

    /**
     * Crash recovery for interrupted replacement transactions recorded in TransactionJournalStore.
     * Evaluates actual filesystem state across PREPARED, BACKUP_CREATED, and NEW_PUBLISHED rather than
     * relying solely on the persisted stage, verifies content identity, and never deletes an ambiguous
     * backup or unresolved journal record.
     */
    suspend fun recoverInterruptedTransactions(): RecoveryReport = withContext(Dispatchers.IO) {
        val localized = messageContext?.let { AppLanguage.localizedContext(it) }
        fun recoveryMessage(code: OperationErrorCode, detail: String = ""): String =
            localized?.let { OperationMessageLocalizer.errorMessage(it, code, detail) }
                ?: defaultFallbackText(code, detail)
        val store = journalStore ?: return@withContext RecoveryReport()
        val loadResult = store.loadPending()
        val corruptedPaths = loadResult.corruptedRecords.map { it.filePath }
        val errors = loadResult.corruptedRecords
            .map { recoveryMessage(OperationErrorCode.JOURNAL_FAILURE, it.reason) }
            .toMutableList()

        if (loadResult.transactions.isEmpty() && corruptedPaths.isEmpty()) {
            return@withContext RecoveryReport()
        }

        var restored = 0
        var finalized = 0
        var cleanedStaging = 0
        var pendingUnresolved = 0
        val ambiguousBackups = mutableListOf<String>()

        for (tx in loadResult.transactions) {
            val txPaths = listOfNotNull(
                tx.sourcePath.takeIf { it.isNotEmpty() },
                tx.destinationPath.takeIf { it.isNotEmpty() },
                tx.backupPath.takeIf { it.isNotEmpty() },
                tx.stagingPath.takeIf { it.isNotEmpty() },
            )
            val lockedKeys = acquirePathLockStrict(txPaths)
            if (lockedKeys == null) {
                pendingUnresolved++
                errors.add(recoveryMessage(OperationErrorCode.BUSY_OPERATION))
                continue
            }
            try {
                operationMutex.withLock {
                    val destFile = File(tx.destinationPath)
                    val backupFile = File(tx.backupPath)
                    val stagingFile = tx.stagingPath.takeIf { it.isNotEmpty() }?.let { File(it) }
                    val sourceFile = tx.sourcePath.takeIf { it.isNotEmpty() }?.let { File(it) }

                    val destExists = io.exists(destFile) || io.isSymbolicLink(destFile)
                    val backupExists = io.exists(backupFile) || io.isSymbolicLink(backupFile)
                    val stagingExists = stagingFile != null && (io.exists(stagingFile) || io.isSymbolicLink(stagingFile))
                    val backupIsRegular = backupExists && !io.isSymbolicLink(backupFile) && io.isFile(backupFile)

                    val backupMatchesOriginal = backupIsRegular && (
                        tx.backupExpectedSizeBytes < 0L ||
                            verifyFileMatchesSpec(backupFile, tx.backupExpectedSizeBytes, tx.backupExpectedSha256)
                        )
                    val destMatchesNew = destExists &&
                        tx.expectedSha256 != null &&
                        verifyFileMatchesSpec(destFile, tx.expectedSizeBytes, tx.expectedSha256)
                    val destMatchesOriginal = destExists &&
                        tx.backupExpectedSizeBytes >= 0L &&
                        tx.backupExpectedSha256 != null &&
                        verifyFileMatchesSpec(destFile, tx.backupExpectedSizeBytes, tx.backupExpectedSha256)

                    when {
                        // State 1: Destination missing while backup exists (handles crash after backup move
                        // even if journal persisted stage is still PREPARED, BACKUP_CREATED, or NEW_PUBLISHED)
                        !destExists && backupExists -> {
                            if (backupMatchesOriginal) {
                                val moveRes = io.moveNoReplace(backupFile, destFile)
                                val restoredVerified = moveRes == MoveNoReplaceResult.SUCCESS &&
                                    io.exists(destFile) &&
                                    !io.exists(backupFile) &&
                                    (tx.backupExpectedSizeBytes < 0L ||
                                        verifyFileMatchesSpec(destFile, tx.backupExpectedSizeBytes, tx.backupExpectedSha256))
                                if (restoredVerified) {
                                    if (stagingFile != null && stagingExists && !isSamePath(stagingFile, destFile)) {
                                        if (io.delete(stagingFile)) cleanedStaging++
                                    }
                                    if (store.remove(tx.txId)) {
                                        restored++
                                    } else {
                                        pendingUnresolved++
                                        errors.add(recoveryMessage(OperationErrorCode.JOURNAL_FAILURE))
                                    }
                                } else {
                                    ambiguousBackups.add(tx.backupPath)
                                    pendingUnresolved++
                                    errors.add(recoveryMessage(OperationErrorCode.BACKUP_RESTORE_FAILED))
                                }
                            } else {
                                ambiguousBackups.add(tx.backupPath)
                                pendingUnresolved++
                                errors.add(recoveryMessage(OperationErrorCode.BACKUP_RESTORE_FAILED))
                            }
                        }

                        // State 2: Both destination and backup exist (e.g., crash after publishing new dest
                        // while journal still says BACKUP_CREATED or NEW_PUBLISHED)
                        destExists && backupExists -> {
                            val sourceClearedIfMove = tx.kind != TransactionKind.NATIVE_MOVE_REPLACE ||
                                sourceFile == null ||
                                (!io.exists(sourceFile) && !io.isSymbolicLink(sourceFile))
                            if (destMatchesNew && backupMatchesOriginal && sourceClearedIfMove) {
                                if (io.delete(backupFile) && !io.exists(backupFile)) {
                                    if (stagingFile != null && stagingExists && !isSamePath(stagingFile, destFile)) {
                                        if (io.delete(stagingFile)) cleanedStaging++
                                    }
                                    if (store.remove(tx.txId)) {
                                        finalized++
                                    } else {
                                        pendingUnresolved++
                                        errors.add(recoveryMessage(OperationErrorCode.JOURNAL_FAILURE))
                                    }
                                } else {
                                    ambiguousBackups.add(tx.backupPath)
                                    pendingUnresolved++
                                    errors.add(recoveryMessage(OperationErrorCode.DELETE_FAILED))
                                }
                            } else {
                                // Content mismatch (e.g. same-size different bytes), missing SHA, or ambiguous state:
                                // preserve BOTH destination and backup and keep journal for retry/inspection!
                                ambiguousBackups.add(tx.backupPath)
                                pendingUnresolved++
                                errors.add(recoveryMessage(OperationErrorCode.VERIFICATION_FAILED))
                            }
                        }

                        // State 3: Destination exists and no backup exists
                        destExists && !backupExists -> {
                            when {
                                tx.stage == JournalStage.PREPARED && (tx.backupExpectedSizeBytes < 0L || destMatchesOriginal) -> {
                                    if (stagingFile != null && stagingExists && !isSamePath(stagingFile, destFile)) {
                                        if (io.delete(stagingFile)) cleanedStaging++
                                    }
                                    if (!store.remove(tx.txId)) {
                                        pendingUnresolved++
                                        errors.add(recoveryMessage(OperationErrorCode.JOURNAL_FAILURE))
                                    }
                                }
                                destMatchesNew -> {
                                    if (stagingFile != null && stagingExists && !isSamePath(stagingFile, destFile)) {
                                        if (io.delete(stagingFile)) cleanedStaging++
                                    }
                                    if (store.remove(tx.txId)) {
                                        finalized++
                                    } else {
                                        pendingUnresolved++
                                        errors.add(recoveryMessage(OperationErrorCode.JOURNAL_FAILURE))
                                    }
                                }
                                destMatchesOriginal -> {
                                    if (stagingFile != null && stagingExists && !isSamePath(stagingFile, destFile)) {
                                        if (io.delete(stagingFile)) cleanedStaging++
                                    }
                                    if (store.remove(tx.txId)) {
                                        restored++
                                    } else {
                                        pendingUnresolved++
                                        errors.add(recoveryMessage(OperationErrorCode.JOURNAL_FAILURE))
                                    }
                                }
                                else -> {
                                    pendingUnresolved++
                                    errors.add(recoveryMessage(OperationErrorCode.VERIFICATION_FAILED))
                                }
                            }
                        }

                        // State 4: Neither destination nor backup exists -> preserve unresolved record!
                        else -> {
                            pendingUnresolved++
                            errors.add(recoveryMessage(OperationErrorCode.FILE_NOT_FOUND))
                        }
                    }
                }
            } finally {
                releasePathLockKeys(lockedKeys)
            }
        }

        RecoveryReport(
            restoredCount = restored,
            finalizedCount = finalized,
            cleanedStagingCount = cleanedStaging,
            ambiguousBackupPaths = ambiguousBackups,
            corruptedJournalPaths = corruptedPaths,
            pendingUnresolvedCount = pendingUnresolved,
            errorReasons = errors,
        )
    }

    suspend fun createFolder(parentPath: String, name: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanName = name.trim()
            val errCode = validateEntryNameCode(cleanName)
            if (errCode != null) throw FileOperationException(errCode, defaultFallbackText(errCode))

            val parent = File(parentPath)
            val target = File(parent, cleanName)
            val lockedKeys = acquirePathLockStrict(listOf(parent.absolutePath, target.absolutePath))
                ?: throw FileOperationException(OperationErrorCode.BUSY_OPERATION, defaultFallbackText(OperationErrorCode.BUSY_OPERATION))

            try {
                operationMutex.withLock {
                    if (!io.exists(parent) || !io.isDirectory(parent)) {
                        throw FileOperationException(OperationErrorCode.DEST_UNAVAILABLE, defaultFallbackText(OperationErrorCode.DEST_UNAVAILABLE))
                    }
                    if (!io.canWrite(parent)) {
                        throw FileOperationException(OperationErrorCode.PERMISSION_DENIED, defaultFallbackText(OperationErrorCode.PERMISSION_DENIED))
                    }
                    if (io.exists(target) || io.isSymbolicLink(target)) {
                        throw FileOperationException(OperationErrorCode.DUPLICATE_NAME, defaultFallbackText(OperationErrorCode.DUPLICATE_NAME))
                    }
                    if (!io.mkdirs(target) || !io.exists(target) || !io.isDirectory(target)) {
                        throw FileOperationException(OperationErrorCode.WRITE_FAILURE, defaultFallbackText(OperationErrorCode.WRITE_FAILURE))
                    }
                    target
                }
            } finally {
                releasePathLockKeys(lockedKeys)
            }
        }
    }

    suspend fun createFile(parentPath: String, name: String, content: String = ""): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanName = name.trim()
                val errCode = validateEntryNameCode(cleanName)
                if (errCode != null) throw FileOperationException(errCode, defaultFallbackText(errCode))

                val parent = File(parentPath)
                val target = File(parent, cleanName)
                val lockedKeys = acquirePathLockStrict(listOf(parent.absolutePath, target.absolutePath))
                    ?: throw FileOperationException(OperationErrorCode.BUSY_OPERATION, defaultFallbackText(OperationErrorCode.BUSY_OPERATION))

                try {
                    operationMutex.withLock {
                        if (!io.exists(parent) || !io.isDirectory(parent)) {
                            throw FileOperationException(OperationErrorCode.DEST_UNAVAILABLE, defaultFallbackText(OperationErrorCode.DEST_UNAVAILABLE))
                        }
                        if (!io.canWrite(parent)) {
                            throw FileOperationException(OperationErrorCode.PERMISSION_DENIED, defaultFallbackText(OperationErrorCode.PERMISSION_DENIED))
                        }
                        if (io.exists(target) || io.isSymbolicLink(target)) {
                            throw FileOperationException(OperationErrorCode.DUPLICATE_NAME, defaultFallbackText(OperationErrorCode.DUPLICATE_NAME))
                        }

                        val bytes = content.toByteArray(Charsets.UTF_8)
                        val usable = io.usableSpaceBytes(parent)
                        if (usable != null && bytes.isNotEmpty() && usable < bytes.size) {
                            throw FileOperationException(OperationErrorCode.INSUFFICIENT_STORAGE, defaultFallbackText(OperationErrorCode.INSUFFICIENT_STORAGE))
                        }

                        if (bytes.isEmpty()) {
                            if (!io.createNewFileExclusive(target) || !io.exists(target)) {
                                throw FileOperationException(OperationErrorCode.WRITE_FAILURE, defaultFallbackText(OperationErrorCode.WRITE_FAILURE))
                            }
                        } else {
                            val tempFile = allocateExclusiveStagingFile(parent)
                                ?: throw FileOperationException(OperationErrorCode.WRITE_FAILURE, defaultFallbackText(OperationErrorCode.WRITE_FAILURE))
                            try {
                                io.openOutputStream(tempFile, syncOnClose = true).use { out ->
                                    out.write(bytes)
                                }
                                if (io.length(tempFile) != bytes.size.toLong()) {
                                    throw FileOperationException(OperationErrorCode.VERIFICATION_FAILED, defaultFallbackText(OperationErrorCode.VERIFICATION_FAILED))
                                }
                                when (io.moveNoReplace(tempFile, target)) {
                                    MoveNoReplaceResult.SUCCESS -> Unit
                                    MoveNoReplaceResult.ALREADY_EXISTS -> throw FileOperationException(
                                        OperationErrorCode.DUPLICATE_NAME,
                                        defaultFallbackText(OperationErrorCode.DUPLICATE_NAME),
                                    )
                                    MoveNoReplaceResult.FAILED -> throw FileOperationException(
                                        OperationErrorCode.WRITE_FAILURE,
                                        defaultFallbackText(OperationErrorCode.WRITE_FAILURE),
                                    )
                                }
                                if (!io.exists(target)) {
                                    throw FileOperationException(OperationErrorCode.VERIFICATION_FAILED, defaultFallbackText(OperationErrorCode.VERIFICATION_FAILED))
                                }
                            } catch (e: Throwable) {
                                safeDeleteFile(tempFile)
                                throw e
                            }
                        }
                        target
                    }
                } finally {
                    releasePathLockKeys(lockedKeys)
                }
            }
        }

    suspend fun renameItem(path: String, newNameRaw: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val source = File(path)
            val parent = source.parentFile
                ?: throw FileOperationException(OperationErrorCode.DEST_UNAVAILABLE, defaultFallbackText(OperationErrorCode.DEST_UNAVAILABLE))
            val cleanName = newNameRaw.trim()
            val errCode = validateEntryNameCode(cleanName)
            if (errCode != null) throw FileOperationException(errCode, defaultFallbackText(errCode))

            val target = File(parent, cleanName)
            val lockedKeys = acquirePathLockStrict(listOf(source.absolutePath, target.absolutePath))
                ?: throw FileOperationException(OperationErrorCode.BUSY_OPERATION, defaultFallbackText(OperationErrorCode.BUSY_OPERATION))

            try {
                operationMutex.withLock {
                    if (!io.exists(source) && !io.isSymbolicLink(source)) {
                        throw FileOperationException(OperationErrorCode.FILE_NOT_FOUND, defaultFallbackText(OperationErrorCode.FILE_NOT_FOUND))
                    }
                    if (!io.canWrite(parent)) {
                        throw FileOperationException(OperationErrorCode.PERMISSION_DENIED, defaultFallbackText(OperationErrorCode.PERMISSION_DENIED))
                    }
                    if (cleanName == source.name) return@withLock source

                    val srcCanon = io.canonicalPathStrict(source)
                        ?: throw FileOperationException(OperationErrorCode.CANONICAL_FAILED, defaultFallbackText(OperationErrorCode.CANONICAL_FAILED))
                    val targetCanon = io.canonicalPathStrict(target)
                        ?: throw FileOperationException(OperationErrorCode.CANONICAL_FAILED, defaultFallbackText(OperationErrorCode.CANONICAL_FAILED))

                    val isCaseOnlySameFile = source.name.equals(cleanName, ignoreCase = true) && targetCanon == srcCanon
                    if (!isCaseOnlySameFile && (io.exists(target) || io.isSymbolicLink(target))) {
                        throw FileOperationException(OperationErrorCode.DUPLICATE_NAME, defaultFallbackText(OperationErrorCode.DUPLICATE_NAME))
                    }

                    if (isCaseOnlySameFile) {
                        if (!io.renameTo(source, target)) {
                            val tempPivot = allocateUniqueShortPath(parent, ".sfm_r_")
                            if (!io.renameTo(source, tempPivot)) {
                                throw FileOperationException(OperationErrorCode.WRITE_FAILURE, defaultFallbackText(OperationErrorCode.WRITE_FAILURE))
                            }
                            if (io.moveNoReplace(tempPivot, target) != MoveNoReplaceResult.SUCCESS) {
                                io.renameTo(tempPivot, source)
                                throw FileOperationException(OperationErrorCode.WRITE_FAILURE, defaultFallbackText(OperationErrorCode.WRITE_FAILURE))
                            }
                        }
                    } else {
                        when (io.moveNoReplace(source, target)) {
                            MoveNoReplaceResult.SUCCESS -> Unit
                            MoveNoReplaceResult.ALREADY_EXISTS -> throw FileOperationException(
                                OperationErrorCode.DUPLICATE_NAME,
                                defaultFallbackText(OperationErrorCode.DUPLICATE_NAME),
                            )
                            MoveNoReplaceResult.FAILED -> throw FileOperationException(
                                OperationErrorCode.WRITE_FAILURE,
                                defaultFallbackText(OperationErrorCode.WRITE_FAILURE),
                            )
                        }
                    }

                    if (!io.exists(target) && !io.isSymbolicLink(target)) {
                        throw FileOperationException(OperationErrorCode.VERIFICATION_FAILED, defaultFallbackText(OperationErrorCode.VERIFICATION_FAILED))
                    }
                    target
                }
            } finally {
                releasePathLockKeys(lockedKeys)
            }
        }
    }

    suspend fun deleteBatch(
        rawPaths: List<String>,
        protectedRoots: Set<String> = emptySet(),
        isCancelled: () -> Boolean = { false },
        onProgress: (OperationProgress) -> Unit = {},
    ): BatchOperationResult = withContext(Dispatchers.IO) {
        val deduplicated = deduplicateNestedSources(rawPaths)
        val lockedKeys = acquirePathLockStrict(deduplicated)
            ?: return@withContext BatchOperationResult(
                operationType = OperationType.DELETE,
                status = OperationStatus.FAILED,
                totalRequested = deduplicated.size,
                failedItems = deduplicated.map {
                    ItemFailure(it, File(it).name, defaultFallbackText(OperationErrorCode.BUSY_OPERATION), OperationErrorCode.BUSY_OPERATION)
                },
                summaryMessage = defaultFallbackText(OperationErrorCode.BUSY_OPERATION),
                primaryErrorCode = OperationErrorCode.BUSY_OPERATION,
            )

        try {
            operationMutex.withLock {
                val succeeded = mutableListOf<String>()
                val failed = mutableListOf<ItemFailure>()
                val cancelled = mutableListOf<String>()

                deduplicated.forEachIndexed { index, path ->
                    val target = File(path)
                    if (isCancelled()) {
                        cancelled.add(path)
                        return@forEachIndexed
                    }

                    onProgress(
                        OperationProgress(
                            operationType = OperationType.DELETE,
                            currentItemName = target.name,
                            processedFiles = index,
                            totalFiles = deduplicated.size,
                            bytesProcessed = index.toLong(),
                            totalBytes = deduplicated.size.toLong(),
                            isIndeterminate = true,
                        )
                    )

                    if (isProtectedRoot(path, protectedRoots)) {
                        failed.add(ItemFailure(path, target.name, defaultFallbackText(OperationErrorCode.PROTECTED_ROOT), OperationErrorCode.PROTECTED_ROOT))
                        return@forEachIndexed
                    }
                    if (!io.exists(target) && !io.isSymbolicLink(target)) {
                        failed.add(ItemFailure(path, target.name, defaultFallbackText(OperationErrorCode.FILE_NOT_FOUND), OperationErrorCode.FILE_NOT_FOUND))
                        return@forEachIndexed
                    }

                    val deleteError = deleteRecursivelyVerified(target, mutableSetOf(), isCancelled)
                    if (deleteError == null && !io.exists(target) && !io.isSymbolicLink(target)) {
                        succeeded.add(path)
                    } else if (isCancelled()) {
                        cancelled.add(path)
                    } else {
                        val code = deleteError ?: OperationErrorCode.DELETE_FAILED
                        failed.add(ItemFailure(path, target.name, defaultFallbackText(code), code))
                    }
                }

                onProgress(
                    OperationProgress(
                        operationType = OperationType.DELETE,
                        currentItemName = "",
                        processedFiles = deduplicated.size,
                        totalFiles = deduplicated.size,
                        bytesProcessed = deduplicated.size.toLong(),
                        totalBytes = deduplicated.size.toLong(),
                        isIndeterminate = false,
                    )
                )

                buildBatchResult(
                    type = OperationType.DELETE,
                    totalRequested = deduplicated.size,
                    succeeded = succeeded,
                    skipped = emptyList(),
                    failed = failed,
                    cancelled = cancelled,
                    partialMoves = emptyList(),
                )
            }
        } finally {
            releasePathLockKeys(lockedKeys)
        }
    }

    suspend fun copyBatch(
        rawSourcePaths: List<String>,
        targetDirPath: String,
        isCancelled: () -> Boolean = { false },
        conflictResolver: ConflictResolver = { ConflictDecision(ConflictResolution.KEEP_BOTH) },
        onProgress: (OperationProgress) -> Unit = {},
    ): BatchOperationResult = executeCopyOrMoveBatch(
        isMove = false,
        rawSourcePaths = rawSourcePaths,
        targetDirPath = targetDirPath,
        isCancelled = isCancelled,
        conflictResolver = conflictResolver,
        onProgress = onProgress,
    )

    suspend fun moveBatch(
        rawSourcePaths: List<String>,
        targetDirPath: String,
        isCancelled: () -> Boolean = { false },
        conflictResolver: ConflictResolver = { ConflictDecision(ConflictResolution.KEEP_BOTH) },
        onProgress: (OperationProgress) -> Unit = {},
    ): BatchOperationResult = executeCopyOrMoveBatch(
        isMove = true,
        rawSourcePaths = rawSourcePaths,
        targetDirPath = targetDirPath,
        isCancelled = isCancelled,
        conflictResolver = conflictResolver,
        onProgress = onProgress,
    )

    private suspend fun executeCopyOrMoveBatch(
        isMove: Boolean,
        rawSourcePaths: List<String>,
        targetDirPath: String,
        isCancelled: () -> Boolean,
        conflictResolver: ConflictResolver,
        onProgress: (OperationProgress) -> Unit,
    ): BatchOperationResult = withContext(Dispatchers.IO) {
        val opType = if (isMove) OperationType.MOVE else OperationType.COPY
        val sources = deduplicateNestedSources(rawSourcePaths)
        val lockPaths = sources + targetDirPath

        val lockedKeys = acquirePathLockStrict(lockPaths)
            ?: return@withContext BatchOperationResult(
                operationType = opType,
                status = OperationStatus.FAILED,
                totalRequested = sources.size,
                failedItems = sources.map {
                    ItemFailure(it, File(it).name, defaultFallbackText(OperationErrorCode.BUSY_OPERATION), OperationErrorCode.BUSY_OPERATION)
                },
                summaryMessage = defaultFallbackText(OperationErrorCode.BUSY_OPERATION),
                primaryErrorCode = OperationErrorCode.BUSY_OPERATION,
            )

        try {
            operationMutex.withLock {
                val targetDir = File(targetDirPath)
                if (!io.exists(targetDir) || !io.isDirectory(targetDir)) {
                    return@withLock singleBatchFailure(opType, sources, OperationErrorCode.DEST_UNAVAILABLE)
                }
                if (!io.canWrite(targetDir)) {
                    return@withLock singleBatchFailure(opType, sources, OperationErrorCode.PERMISSION_DENIED)
                }

                val scanResult = preScanSources(sources, isMove, targetDir, isCancelled)
                if (isCancelled()) {
                    return@withLock BatchOperationResult(
                        operationType = opType,
                        status = OperationStatus.CANCELLED,
                        totalRequested = sources.size,
                        cancelledPaths = sources,
                        summaryMessage = defaultFallbackText(OperationErrorCode.CANCELLED),
                        primaryErrorCode = OperationErrorCode.CANCELLED,
                    )
                }

                val usable = io.usableSpaceBytes(targetDir)
                if (usable != null && scanResult.totalBytes > 0L && scanResult.needsDestinationSpaceCheck && usable < scanResult.totalBytes) {
                    return@withLock singleBatchFailure(opType, sources, OperationErrorCode.INSUFFICIENT_STORAGE)
                }

                val progressTracker = ProgressTracker(
                    opType = opType,
                    totalFiles = scanResult.totalFiles.coerceAtLeast(sources.size),
                    totalBytes = scanResult.totalBytes,
                    indeterminate = scanResult.hasUnknownTotals,
                    onProgress = onProgress,
                )

                val succeeded = mutableListOf<String>()
                val skipped = mutableListOf<String>()
                val failed = mutableListOf<ItemFailure>()
                val cancelled = mutableListOf<String>()
                val partialMoves = mutableListOf<PartialMoveItem>()

                var stickyFileDecision: ConflictResolution? = null
                var stickyDirDecision: ConflictResolution? = null
                var globalCancelled = false

                suspend fun resolveConflict(src: File, dest: File): ConflictResolution {
                    val srcIsDir = io.isDirectory(src)
                    val destIsDir = io.isDirectory(dest)
                    val conflictType = when {
                        srcIsDir && destIsDir -> ConflictType.DIRECTORY_EXISTS
                        !srcIsDir && !destIsDir -> ConflictType.FILE_EXISTS
                        else -> ConflictType.TYPE_MISMATCH
                    }
                    val sticky = when (conflictType) {
                        ConflictType.FILE_EXISTS -> stickyFileDecision
                        ConflictType.DIRECTORY_EXISTS -> stickyDirDecision
                        ConflictType.TYPE_MISMATCH -> null
                    }
                    if (sticky != null) return sticky

                    val decision = conflictResolver(
                        ConflictPromptState(
                            sourcePath = src.absolutePath,
                            sourceName = src.name,
                            sourceSizeBytes = if (srcIsDir) 0L else io.length(src),
                            sourceLastModified = io.lastModified(src),
                            sourceIsDirectory = srcIsDir,
                            destinationPath = dest.absolutePath,
                            destinationName = dest.name,
                            destinationSizeBytes = if (destIsDir) 0L else io.length(dest),
                            destinationLastModified = io.lastModified(dest),
                            destinationIsDirectory = destIsDir,
                            conflictType = conflictType,
                        )
                    )
                    if (decision.applyToAll && decision.resolution != ConflictResolution.CANCEL) {
                        when (conflictType) {
                            ConflictType.FILE_EXISTS -> stickyFileDecision = decision.resolution
                            ConflictType.DIRECTORY_EXISTS -> stickyDirDecision = decision.resolution
                            ConflictType.TYPE_MISMATCH -> Unit
                        }
                    }
                    return decision.resolution
                }

                for (srcPath in sources) {
                    if (globalCancelled || isCancelled()) {
                        globalCancelled = true
                        cancelled.add(srcPath)
                        continue
                    }

                    val src = File(srcPath)
                    if (io.isSymbolicLink(src)) {
                        failed.add(ItemFailure(srcPath, src.name, defaultFallbackText(OperationErrorCode.SYMLINK_UNSUPPORTED), OperationErrorCode.SYMLINK_UNSUPPORTED))
                        continue
                    }
                    if (!io.exists(src)) {
                        failed.add(ItemFailure(srcPath, src.name, defaultFallbackText(OperationErrorCode.FILE_NOT_FOUND), OperationErrorCode.FILE_NOT_FOUND))
                        continue
                    }
                    if (!io.canRead(src)) {
                        failed.add(ItemFailure(srcPath, src.name, defaultFallbackText(OperationErrorCode.SOURCE_UNAVAILABLE), OperationErrorCode.SOURCE_UNAVAILABLE))
                        continue
                    }

                    val rawDest = File(targetDir, src.name)
                    if (io.isDirectory(src) && isSameOrDescendant(src, targetDir)) {
                        failed.add(ItemFailure(srcPath, src.name, defaultFallbackText(OperationErrorCode.SELF_OR_DESCENDANT), OperationErrorCode.SELF_OR_DESCENDANT))
                        continue
                    }

                    if (io.isDirectory(src)) {
                        val dirCheckCode = validateDirectoryTreeStrict(src, mutableSetOf())
                        if (dirCheckCode != null) {
                            failed.add(ItemFailure(srcPath, src.name, defaultFallbackText(dirCheckCode), dirCheckCode))
                            continue
                        }
                    }

                    val outcome = if (isMove) {
                        executeSingleMove(
                            src = src,
                            targetDir = targetDir,
                            isCancelled = { globalCancelled || isCancelled() },
                            resolveConflict = ::resolveConflict,
                            progressTracker = progressTracker,
                        )
                    } else {
                        executeSingleCopy(
                            src = src,
                            targetDir = targetDir,
                            isCancelled = { globalCancelled || isCancelled() },
                            resolveConflict = ::resolveConflict,
                            progressTracker = progressTracker,
                        )
                    }

                    when (outcome) {
                        is SingleEntryOutcome.Success -> succeeded.add(srcPath)
                        is SingleEntryOutcome.Skipped -> skipped.add(srcPath)
                        is SingleEntryOutcome.Cancelled -> {
                            globalCancelled = true
                            cancelled.add(srcPath)
                        }
                        is SingleEntryOutcome.Failed -> failed.add(
                            ItemFailure(srcPath, src.name, defaultFallbackText(outcome.code, outcome.detail), outcome.code)
                        )
                        is SingleEntryOutcome.PartialMove -> {
                            partialMoves.addAll(outcome.items)
                        }
                    }
                }

                buildBatchResult(
                    type = opType,
                    totalRequested = sources.size,
                    succeeded = succeeded,
                    skipped = skipped,
                    failed = failed,
                    cancelled = cancelled,
                    partialMoves = partialMoves,
                )
            }
        } finally {
            releasePathLockKeys(lockedKeys)
        }
    }

    private sealed class SingleEntryOutcome {
        data class Success(val finalDest: File) : SingleEntryOutcome()
        data object Skipped : SingleEntryOutcome()
        data object Cancelled : SingleEntryOutcome()
        data class Failed(val code: OperationErrorCode, val detail: String = "") : SingleEntryOutcome()
        data class PartialMove(val items: List<PartialMoveItem>) : SingleEntryOutcome()
    }

    private data class CopyTreeOutcome(
        val outcome: SingleEntryOutcome,
        val manifest: List<ManifestEntry>,
        val hasIncompleteEntries: Boolean,
        val errorItems: List<PartialMoveItem>,
    )

    private suspend fun executeSingleMove(
        src: File,
        targetDir: File,
        isCancelled: () -> Boolean,
        resolveConflict: suspend (File, File) -> ConflictResolution,
        progressTracker: ProgressTracker,
    ): SingleEntryOutcome {
        if (isCancelled()) return SingleEntryOutcome.Cancelled

        var dest = File(targetDir, src.name)
        if (isSamePath(src, dest)) {
            return SingleEntryOutcome.Skipped
        }

        var replaceExistingFile = false
        var needMergeDirectory = false

        if (io.exists(dest) || io.isSymbolicLink(dest)) {
            when (resolveConflict(src, dest)) {
                ConflictResolution.CANCEL -> return SingleEntryOutcome.Cancelled
                ConflictResolution.SKIP -> return SingleEntryOutcome.Skipped
                ConflictResolution.KEEP_BOTH -> {
                    dest = generateUniqueDestination(targetDir, src.name, io.isDirectory(src))
                }
                ConflictResolution.REPLACE -> {
                    if (io.isDirectory(src) && io.isDirectory(dest)) {
                        needMergeDirectory = true
                    } else if (!io.isDirectory(src) && io.isFile(dest) && !io.isSymbolicLink(dest)) {
                        replaceExistingFile = true
                    } else {
                        return SingleEntryOutcome.Failed(OperationErrorCode.TYPE_MISMATCH)
                    }
                }
            }
        }

        if (isCancelled()) return SingleEntryOutcome.Cancelled

        // Native move path ONLY when same-filesystem semantics are confirmed
        val sameFilesystem = src.parentFile?.let { io.isSameFilesystem(it, targetDir) } ?: false
        if (sameFilesystem && !needMergeDirectory && !io.isSymbolicLink(src) &&
            (!io.isDirectory(src) || canRenameDirectoryWithoutLinks(src, isCancelled))
        ) {
            if (replaceExistingFile) {
                val nativeOutcome = tryNativeReplaceMoveWithJournal(src, dest, isCancelled)
                if (nativeOutcome != null) {
                    if (nativeOutcome is SingleEntryOutcome.Success) {
                        progressTracker.onItemCompleted(if (io.isDirectory(dest)) 0L else io.length(dest))
                    }
                    return nativeOutcome
                }
            } else {
                when (io.moveNoReplace(src, dest)) {
                    MoveNoReplaceResult.SUCCESS -> {
                        if (io.exists(dest) && !io.exists(src)) {
                            progressTracker.onItemCompleted(if (io.isDirectory(dest)) 0L else io.length(dest))
                            return SingleEntryOutcome.Success(dest)
                        }
                    }
                    MoveNoReplaceResult.ALREADY_EXISTS -> {
                        return SingleEntryOutcome.Failed(OperationErrorCode.DEST_CHANGED)
                    }
                    MoveNoReplaceResult.FAILED -> Unit // Fall through to verified copy + manifest deletion
                }
            }
        }

        // Use verified copying for directory merges and whenever native rename is unsafe.
        // Step 1: Copy safely and build Verified Transfer Manifest
        val copyResult = if (needMergeDirectory) {
            copyDirectoryIntoExisting(src, dest, isCancelled, resolveConflict, progressTracker)
        } else if (io.isDirectory(src)) {
            copyDirectoryNew(src, dest, isCancelled, progressTracker)
        } else {
            val manifest = mutableListOf<ManifestEntry>()
            val single = copyFileSafeToTarget(
                src = src,
                dest = dest,
                replaceExisting = replaceExistingFile,
                isCancelled = isCancelled,
                progressTracker = progressTracker,
                manifestOut = manifest,
            )
            CopyTreeOutcome(single, manifest, single !is SingleEntryOutcome.Success, emptyList())
        }

        when (copyResult.outcome) {
            is SingleEntryOutcome.Cancelled -> return SingleEntryOutcome.Cancelled
            is SingleEntryOutcome.Failed -> return copyResult.outcome
            is SingleEntryOutcome.Skipped -> {
                // Directory merge skipped some entries or entire item was skipped:
                // Never delete the source directory, and if any partial entries were copied, report partial!
                val copiedCount = copyResult.manifest.count { it.status == ManifestEntryStatus.COPIED_AND_VERIFIED }
                return if (copiedCount > 0 || copyResult.errorItems.isNotEmpty()) {
                    val partials = copyResult.errorItems + PartialMoveItem(
                        src.absolutePath,
                        dest.absolutePath,
                        defaultFallbackText(OperationErrorCode.PARTIAL_FAILURE),
                        OperationErrorCode.PARTIAL_FAILURE,
                    )
                    SingleEntryOutcome.PartialMove(partials.distinctBy { it.sourcePath })
                } else {
                    SingleEntryOutcome.Skipped
                }
            }
            is SingleEntryOutcome.PartialMove -> return copyResult.outcome
            is SingleEntryOutcome.Success -> {
                if (copyResult.hasIncompleteEntries || copyResult.errorItems.isNotEmpty()) {
                    return SingleEntryOutcome.PartialMove(
                        copyResult.errorItems.ifEmpty {
                            listOf(
                                PartialMoveItem(
                                    src.absolutePath,
                                    dest.absolutePath,
                                    defaultFallbackText(OperationErrorCode.PARTIAL_FAILURE),
                                    OperationErrorCode.PARTIAL_FAILURE,
                                )
                            )
                        }
                    )
                }

                // Step 2: Re-check cancellation immediately before entering source-deletion phase
                if (isCancelled()) return SingleEntryOutcome.Cancelled

                // Step 3: Delete ONLY verified manifest entries, re-checking cancellation & dest validity
                val deletionResult = deleteVerifiedManifestSources(copyResult.manifest, isCancelled)
                return when {
                    deletionResult.wasCancelled && !deletionResult.deletedAnySource &&
                        deletionResult.issues.all { it.errorCode == OperationErrorCode.CANCELLED } -> {
                        SingleEntryOutcome.Cancelled
                    }
                    deletionResult.issues.isEmpty() -> SingleEntryOutcome.Success(dest)
                    else -> SingleEntryOutcome.PartialMove(deletionResult.issues)
                }
            }
        }
    }

    private fun canRenameDirectoryWithoutLinks(root: File, isCancelled: () -> Boolean): Boolean {
        val pending = ArrayDeque<File>()
        pending.addLast(root)
        while (pending.isNotEmpty()) {
            if (isCancelled()) return false
            val children = io.listFilesStrict(pending.removeLast()) ?: return false
            for (child in children) {
                if (io.isSymbolicLink(child)) return false
                if (io.isDirectory(child)) pending.addLast(child)
            }
        }
        return !isCancelled()
    }

    /**
     * Attempts a same-filesystem native rename replacement protected by TransactionJournal.
     * Computes cryptographic SHA-256 identity for both source and original destination backup so
     * crash recovery never relies solely on file size.
     * Returns null if native move is unsupported across filesystems (so caller uses copy+delete).
     */
    private fun tryNativeReplaceMoveWithJournal(
        src: File,
        dest: File,
        isCancelled: () -> Boolean,
    ): SingleEntryOutcome? {
        if (isCancelled()) return SingleEntryOutcome.Cancelled
        val srcParent = src.parentFile ?: return null
        val destParent = dest.parentFile ?: return SingleEntryOutcome.Failed(OperationErrorCode.DEST_UNAVAILABLE)
        if (!io.isSameFilesystem(srcParent, destParent)) return null

        val srcIsDir = io.isDirectory(src)
        val destIsDir = io.isDirectory(dest)
        if (srcIsDir || destIsDir) return null

        val expectedSize = io.length(src)
        val srcSha256 = io.computeSha256(src, isCancelled) ?: return SingleEntryOutcome.Cancelled
        if (isCancelled()) return SingleEntryOutcome.Cancelled

        val backupExpectedSize = io.length(dest)
        val backupExpectedSha256 = io.computeSha256(dest, isCancelled) ?: return SingleEntryOutcome.Cancelled
        if (isCancelled()) return SingleEntryOutcome.Cancelled

        val backupFile = allocateUniqueShortPath(destParent, ".sfm_b_")
        val txId = UUID.randomUUID().toString()
        val tx = ReplacementTransaction(
            txId = txId,
            kind = TransactionKind.NATIVE_MOVE_REPLACE,
            sourcePath = src.absolutePath,
            destinationPath = dest.absolutePath,
            stagingPath = "",
            backupPath = backupFile.absolutePath,
            expectedSizeBytes = expectedSize,
            expectedSha256 = srcSha256,
            backupExpectedSizeBytes = backupExpectedSize,
            backupExpectedSha256 = backupExpectedSha256,
            stage = JournalStage.PREPARED,
            createdAtMillis = System.currentTimeMillis(),
        )

        var journalStageError = false
        try {
            try {
                journalStore?.writeOrUpdate(tx)
            } catch (je: Throwable) {
                journalStageError = true
                return SingleEntryOutcome.Failed(OperationErrorCode.JOURNAL_FAILURE, je.message.orEmpty())
            }
            onTransactionStage?.invoke(JournalStage.PREPARED, tx)

            if (isCancelled()) {
                journalStore?.remove(txId)
                return SingleEntryOutcome.Cancelled
            }

            if (io.moveNoReplace(dest, backupFile) != MoveNoReplaceResult.SUCCESS) {
                journalStore?.remove(txId)
                return SingleEntryOutcome.Failed(OperationErrorCode.WRITE_FAILURE)
            }

            val txBackedUp = tx.copy(stage = JournalStage.BACKUP_CREATED)
            try {
                journalStore?.writeOrUpdate(txBackedUp)
            } catch (je: Throwable) {
                journalStageError = true
                val restored = io.moveNoReplace(backupFile, dest) == MoveNoReplaceResult.SUCCESS &&
                    io.exists(dest) && !io.exists(backupFile)
                return if (restored && (journalStore?.remove(txId) != false)) {
                    SingleEntryOutcome.Failed(OperationErrorCode.JOURNAL_FAILURE, je.message.orEmpty())
                } else {
                    SingleEntryOutcome.Failed(OperationErrorCode.BACKUP_RESTORE_FAILED, je.message.orEmpty())
                }
            }
            onTransactionStage?.invoke(JournalStage.BACKUP_CREATED, txBackedUp)

            if (isCancelled()) {
                val restored = io.moveNoReplace(backupFile, dest) == MoveNoReplaceResult.SUCCESS &&
                    io.exists(dest) && !io.exists(backupFile)
                if (restored) {
                    journalStore?.remove(txId)
                    return SingleEntryOutcome.Cancelled
                }
                return SingleEntryOutcome.Failed(OperationErrorCode.BACKUP_RESTORE_FAILED)
            }

            // Critical commit boundary: finish moving src -> dest (or restore backup if native move unsupported!)
            val moveResult = io.moveNoReplace(src, dest)
            if (moveResult != MoveNoReplaceResult.SUCCESS || !io.exists(dest)) {
                val restored = io.moveNoReplace(backupFile, dest) == MoveNoReplaceResult.SUCCESS &&
                    io.exists(dest) && !io.exists(backupFile)
                if (restored) {
                    journalStore?.remove(txId)
                    // Cross-filesystem or unsupported native move -> return null to fall back cleanly
                    if (moveResult == MoveNoReplaceResult.FAILED) return null
                    return SingleEntryOutcome.Failed(OperationErrorCode.DEST_CHANGED)
                } else {
                    return SingleEntryOutcome.Failed(OperationErrorCode.BACKUP_RESTORE_FAILED)
                }
            }

            val txPublished = txBackedUp.copy(stage = JournalStage.NEW_PUBLISHED)
            try {
                journalStore?.writeOrUpdate(txPublished)
            } catch (je: Throwable) {
                journalStageError = true
                // Destination already replaced; preserve backup & BACKUP_CREATED journal so recovery verifies & cleans up!
                return SingleEntryOutcome.Failed(OperationErrorCode.JOURNAL_FAILURE, je.message.orEmpty())
            }
            onTransactionStage?.invoke(JournalStage.NEW_PUBLISHED, txPublished)

            if (io.delete(backupFile) && !io.exists(backupFile)) {
                journalStore?.remove(txId)
            }
            return SingleEntryOutcome.Success(dest)
        } catch (t: Throwable) {
            if (!journalStageError && !io.exists(backupFile)) {
                journalStore?.remove(txId)
            }
            return SingleEntryOutcome.Failed(OperationErrorCode.WRITE_FAILURE, t.message.orEmpty())
        }
    }

    private suspend fun executeSingleCopy(
        src: File,
        targetDir: File,
        isCancelled: () -> Boolean,
        resolveConflict: suspend (File, File) -> ConflictResolution,
        progressTracker: ProgressTracker,
    ): SingleEntryOutcome {
        val result = executeSingleCopyWithManifest(src, targetDir, isCancelled, resolveConflict, progressTracker)
        return when {
            result.outcome is SingleEntryOutcome.Cancelled -> SingleEntryOutcome.Cancelled
            result.outcome is SingleEntryOutcome.Failed -> result.outcome
            result.errorItems.isNotEmpty() -> {
                // Report partially copied / unsupported symlink directory accurately instead of full success!
                SingleEntryOutcome.PartialMove(result.errorItems)
            }
            else -> result.outcome
        }
    }

    private suspend fun executeSingleCopyWithManifest(
        src: File,
        targetDir: File,
        isCancelled: () -> Boolean,
        resolveConflict: suspend (File, File) -> ConflictResolution,
        progressTracker: ProgressTracker,
    ): CopyTreeOutcome {
        if (isCancelled()) return CopyTreeOutcome(SingleEntryOutcome.Cancelled, emptyList(), true, emptyList())

        var dest = File(targetDir, src.name)
        var replaceExisting = false
        var mergeDirectory = false

        if (isSamePath(src, dest)) {
            when (resolveConflict(src, dest)) {
                ConflictResolution.CANCEL -> return CopyTreeOutcome(SingleEntryOutcome.Cancelled, emptyList(), true, emptyList())
                ConflictResolution.SKIP -> return CopyTreeOutcome(SingleEntryOutcome.Skipped, emptyList(), true, emptyList())
                ConflictResolution.REPLACE -> return CopyTreeOutcome(
                    SingleEntryOutcome.Failed(OperationErrorCode.SAME_FILE),
                    emptyList(),
                    true,
                    emptyList(),
                )
                ConflictResolution.KEEP_BOTH -> {
                    dest = generateUniqueDestination(targetDir, src.name, io.isDirectory(src))
                }
            }
        } else if (io.exists(dest) || io.isSymbolicLink(dest)) {
            when (resolveConflict(src, dest)) {
                ConflictResolution.CANCEL -> return CopyTreeOutcome(SingleEntryOutcome.Cancelled, emptyList(), true, emptyList())
                ConflictResolution.SKIP -> return CopyTreeOutcome(SingleEntryOutcome.Skipped, emptyList(), true, emptyList())
                ConflictResolution.KEEP_BOTH -> {
                    dest = generateUniqueDestination(targetDir, src.name, io.isDirectory(src))
                }
                ConflictResolution.REPLACE -> {
                    if (io.isDirectory(src) && io.isDirectory(dest)) {
                        mergeDirectory = true
                    } else if (!io.isDirectory(src) && io.isFile(dest) && !io.isSymbolicLink(dest)) {
                        replaceExisting = true
                    } else {
                        return CopyTreeOutcome(
                            SingleEntryOutcome.Failed(OperationErrorCode.TYPE_MISMATCH),
                            emptyList(),
                            true,
                            emptyList(),
                        )
                    }
                }
            }
        }

        return when {
            mergeDirectory -> copyDirectoryIntoExisting(src, dest, isCancelled, resolveConflict, progressTracker)
            io.isDirectory(src) -> copyDirectoryNew(src, dest, isCancelled, progressTracker)
            else -> {
                val manifest = mutableListOf<ManifestEntry>()
                val single = copyFileSafeToTarget(src, dest, replaceExisting, isCancelled, progressTracker, manifest)
                CopyTreeOutcome(single, manifest, single !is SingleEntryOutcome.Success, emptyList())
            }
        }
    }

    private suspend fun copyDirectoryNew(
        srcDir: File,
        destDir: File,
        isCancelled: () -> Boolean,
        progressTracker: ProgressTracker,
        visited: MutableSet<String> = mutableSetOf(),
    ): CopyTreeOutcome {
        if (isCancelled()) return CopyTreeOutcome(SingleEntryOutcome.Cancelled, emptyList(), true, emptyList())
        val children = io.listFilesStrict(srcDir)
            ?: return CopyTreeOutcome(
                SingleEntryOutcome.Failed(OperationErrorCode.READ_FAILURE),
                emptyList(),
                true,
                emptyList(),
            )

        if (!io.exists(destDir) && !io.mkdirs(destDir)) {
            return CopyTreeOutcome(
                SingleEntryOutcome.Failed(OperationErrorCode.WRITE_FAILURE),
                emptyList(),
                true,
                emptyList(),
            )
        }

        val manifest = mutableListOf<ManifestEntry>()
        val errorItems = mutableListOf<PartialMoveItem>()
        var hasIncomplete = false
        val srcDirCanon = io.canonicalPathStrict(srcDir)
            ?: return CopyTreeOutcome(SingleEntryOutcome.Failed(OperationErrorCode.CANONICAL_FAILED), emptyList(), true, emptyList())
        visited.add(srcDirCanon)

        for (child in children) {
            if (isCancelled()) return CopyTreeOutcome(SingleEntryOutcome.Cancelled, manifest, true, errorItems)
            if (io.isSymbolicLink(child)) {
                hasIncomplete = true
                manifest.add(
                    ManifestEntry(
                        sourcePath = child.absolutePath,
                        destinationPath = File(destDir, child.name).absolutePath,
                        isDirectory = false,
                        expectedSizeBytes = 0L,
                        sourceLastModified = 0L,
                        verifiedSha256 = null,
                        status = ManifestEntryStatus.UNSUPPORTED_SYMLINK,
                    )
                )
                errorItems.add(
                    PartialMoveItem(
                        sourcePath = child.absolutePath,
                        destinationPath = destDir.absolutePath,
                        reason = defaultFallbackText(OperationErrorCode.SYMLINK_UNSUPPORTED),
                        errorCode = OperationErrorCode.SYMLINK_UNSUPPORTED,
                    )
                )
                continue
            }

            val childCanon = io.canonicalPathStrict(child)
            if (childCanon == null || !visited.add(childCanon)) {
                hasIncomplete = true
                continue
            }

            val childDest = File(destDir, child.name)
            if (io.isDirectory(child)) {
                val sub = copyDirectoryNew(child, childDest, isCancelled, progressTracker, visited)
                manifest.addAll(sub.manifest)
                errorItems.addAll(sub.errorItems)
                if (sub.hasIncompleteEntries || sub.outcome !is SingleEntryOutcome.Success) {
                    hasIncomplete = true
                    if (sub.outcome is SingleEntryOutcome.Cancelled) {
                        return CopyTreeOutcome(SingleEntryOutcome.Cancelled, manifest, true, errorItems)
                    }
                    if (sub.outcome is SingleEntryOutcome.Failed) {
                        errorItems.add(
                            PartialMoveItem(
                                child.absolutePath,
                                childDest.absolutePath,
                                defaultFallbackText(sub.outcome.code, sub.outcome.detail),
                                sub.outcome.code,
                            )
                        )
                    }
                }
            } else {
                val outcome = copyFileSafeToTarget(child, childDest, replaceExisting = false, isCancelled, progressTracker, manifest)
                when (outcome) {
                    is SingleEntryOutcome.Success -> Unit
                    is SingleEntryOutcome.Cancelled -> return CopyTreeOutcome(SingleEntryOutcome.Cancelled, manifest, true, errorItems)
                    is SingleEntryOutcome.Skipped -> hasIncomplete = true
                    is SingleEntryOutcome.Failed -> {
                        hasIncomplete = true
                        errorItems.add(
                            PartialMoveItem(
                                child.absolutePath,
                                childDest.absolutePath,
                                defaultFallbackText(outcome.code, outcome.detail),
                                outcome.code,
                            )
                        )
                    }
                    is SingleEntryOutcome.PartialMove -> {
                        hasIncomplete = true
                        errorItems.addAll(outcome.items)
                    }
                }
            }
        }

        io.setLastModified(destDir, io.lastModified(srcDir))
        if (!io.exists(destDir) || !io.isDirectory(destDir)) {
            return CopyTreeOutcome(
                SingleEntryOutcome.Failed(OperationErrorCode.VERIFICATION_FAILED),
                manifest,
                true,
                errorItems,
            )
        }

        if (!hasIncomplete) {
            manifest.add(
                ManifestEntry(
                    sourcePath = srcDir.absolutePath,
                    destinationPath = destDir.absolutePath,
                    isDirectory = true,
                    expectedSizeBytes = 0L,
                    sourceLastModified = io.lastModified(srcDir),
                    verifiedSha256 = null,
                    status = ManifestEntryStatus.COPIED_AND_VERIFIED,
                )
            )
        }

        val finalOutcome = if (errorItems.isNotEmpty() && manifest.none { it.status == ManifestEntryStatus.COPIED_AND_VERIFIED }) {
            val firstErr = errorItems.first()
            SingleEntryOutcome.Failed(firstErr.errorCode, firstErr.reason)
        } else {
            SingleEntryOutcome.Success(destDir)
        }

        return CopyTreeOutcome(finalOutcome, manifest, hasIncomplete, errorItems)
    }

    private suspend fun copyDirectoryIntoExisting(
        srcDir: File,
        destDir: File,
        isCancelled: () -> Boolean,
        resolveConflict: suspend (File, File) -> ConflictResolution,
        progressTracker: ProgressTracker,
    ): CopyTreeOutcome {
        if (isCancelled()) return CopyTreeOutcome(SingleEntryOutcome.Cancelled, emptyList(), true, emptyList())
        val children = io.listFilesStrict(srcDir)
            ?: return CopyTreeOutcome(SingleEntryOutcome.Failed(OperationErrorCode.READ_FAILURE), emptyList(), true, emptyList())

        val manifest = mutableListOf<ManifestEntry>()
        val errorItems = mutableListOf<PartialMoveItem>()
        var hasSkippedOrIncomplete = false

        for (child in children) {
            if (isCancelled()) return CopyTreeOutcome(SingleEntryOutcome.Cancelled, manifest, true, errorItems)
            if (io.isSymbolicLink(child)) {
                hasSkippedOrIncomplete = true
                manifest.add(
                    ManifestEntry(
                        sourcePath = child.absolutePath,
                        destinationPath = File(destDir, child.name).absolutePath,
                        isDirectory = false,
                        expectedSizeBytes = 0L,
                        sourceLastModified = 0L,
                        verifiedSha256 = null,
                        status = ManifestEntryStatus.UNSUPPORTED_SYMLINK,
                    )
                )
                errorItems.add(
                    PartialMoveItem(
                        child.absolutePath,
                        destDir.absolutePath,
                        defaultFallbackText(OperationErrorCode.SYMLINK_UNSUPPORTED),
                        OperationErrorCode.SYMLINK_UNSUPPORTED,
                    )
                )
                continue
            }

            val sub = executeSingleCopyWithManifest(child, destDir, isCancelled, resolveConflict, progressTracker)
            manifest.addAll(sub.manifest)
            errorItems.addAll(sub.errorItems)
            when (val o = sub.outcome) {
                is SingleEntryOutcome.Success -> if (sub.hasIncompleteEntries) hasSkippedOrIncomplete = true
                is SingleEntryOutcome.Skipped -> hasSkippedOrIncomplete = true
                is SingleEntryOutcome.Cancelled -> return CopyTreeOutcome(SingleEntryOutcome.Cancelled, manifest, true, errorItems)
                is SingleEntryOutcome.Failed -> {
                    hasSkippedOrIncomplete = true
                    errorItems.add(
                        PartialMoveItem(
                            child.absolutePath,
                            File(destDir, child.name).absolutePath,
                            defaultFallbackText(o.code, o.detail),
                            o.code,
                        )
                    )
                }
                is SingleEntryOutcome.PartialMove -> {
                    hasSkippedOrIncomplete = true
                    errorItems.addAll(o.items)
                }
            }
        }

        if (!hasSkippedOrIncomplete && errorItems.isEmpty()) {
            manifest.add(
                ManifestEntry(
                    sourcePath = srcDir.absolutePath,
                    destinationPath = destDir.absolutePath,
                    isDirectory = true,
                    expectedSizeBytes = 0L,
                    sourceLastModified = io.lastModified(srcDir),
                    verifiedSha256 = null,
                    status = ManifestEntryStatus.COPIED_AND_VERIFIED,
                )
            )
            return CopyTreeOutcome(SingleEntryOutcome.Success(destDir), manifest, false, emptyList())
        }

        val resultOutcome = if (errorItems.isNotEmpty()) {
            SingleEntryOutcome.PartialMove(errorItems)
        } else {
            SingleEntryOutcome.Skipped
        }
        return CopyTreeOutcome(resultOutcome, manifest, true, errorItems)
    }

    private suspend fun copyFileSafeToTarget(
        src: File,
        dest: File,
        replaceExisting: Boolean,
        isCancelled: () -> Boolean,
        progressTracker: ProgressTracker,
        manifestOut: MutableList<ManifestEntry>,
    ): SingleEntryOutcome {
        currentCoroutineContext().ensureActive()
        if (isCancelled()) return SingleEntryOutcome.Cancelled
        if (io.isSymbolicLink(src)) {
            return SingleEntryOutcome.Failed(OperationErrorCode.SYMLINK_UNSUPPORTED)
        }
        if (!io.exists(src) || !io.isFile(src)) {
            return SingleEntryOutcome.Failed(OperationErrorCode.FILE_NOT_FOUND)
        }
        if (!io.canRead(src)) {
            return SingleEntryOutcome.Failed(OperationErrorCode.SOURCE_UNAVAILABLE)
        }
        val destParent = dest.parentFile ?: return SingleEntryOutcome.Failed(OperationErrorCode.DEST_UNAVAILABLE)
        if (!io.exists(destParent) && !io.mkdirs(destParent)) {
            return SingleEntryOutcome.Failed(OperationErrorCode.WRITE_FAILURE)
        }
        if (!io.canWrite(destParent)) {
            return SingleEntryOutcome.Failed(OperationErrorCode.PERMISSION_DENIED)
        }

        val expectedSize = io.length(src)
        val srcModified = io.lastModified(src)
        val usable = io.usableSpaceBytes(destParent)
        if (usable != null && expectedSize > 0L && usable < expectedSize) {
            return SingleEntryOutcome.Failed(OperationErrorCode.INSUFFICIENT_STORAGE)
        }

        // Short, collision-resistant, exclusive staging file independent of original filename length!
        val tempFile = allocateExclusiveStagingFile(destParent)
            ?: return SingleEntryOutcome.Failed(OperationErrorCode.WRITE_FAILURE)
        val digest = if (verifyChecksums) MessageDigest.getInstance("SHA-256") else null
        var copiedBytes = 0L
        var cancelledDuringTransfer = false

        try {
            progressTracker.onFileStarted(src.name)
            io.openInputStream(src).use { input ->
                io.openOutputStream(tempFile, syncOnClose = true).use { output ->
                    val buffer = ByteArray(LocalFileIoAdapter.BUFFER_SIZE)
                    while (true) {
                        if (isCancelled()) {
                            cancelledDuringTransfer = true
                            break
                        }
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        digest?.update(buffer, 0, read)
                        copiedBytes += read
                        progressTracker.onBytesTransferred(read.toLong(), src.name)
                    }
                    if (!cancelledDuringTransfer) {
                        output.flush()
                    }
                }
            }

            if (cancelledDuringTransfer || isCancelled()) {
                safeDeleteFile(tempFile)
                return SingleEntryOutcome.Cancelled
            }

            // Verification 1 & 2: Byte count and staging file length
            if (copiedBytes != expectedSize || io.length(tempFile) != expectedSize) {
                safeDeleteFile(tempFile)
                return SingleEntryOutcome.Failed(OperationErrorCode.VERIFICATION_FAILED)
            }

            // Verification 3: Cancellable cryptographic SHA-256 checksum comparison
            val expectedSha = digest?.digest()?.joinToString("") { "%02x".format(it) }
            if (expectedSha != null) {
                val actualSha = io.computeSha256(tempFile, isCancelled)
                if (actualSha == null || isCancelled()) {
                    safeDeleteFile(tempFile)
                    return SingleEntryOutcome.Cancelled
                }
                if (expectedSha != actualSha) {
                    safeDeleteFile(tempFile)
                    return SingleEntryOutcome.Failed(OperationErrorCode.VERIFICATION_FAILED)
                }
            }

            // Publish staging file safely
            if (replaceExisting && (io.exists(dest) || io.isSymbolicLink(dest))) {
                val publishOutcome = publishReplacementWithJournal(
                    dest = dest,
                    stagingTemp = tempFile,
                    expectedSize = expectedSize,
                    expectedSha = expectedSha,
                    srcModified = srcModified,
                    isCancelled = isCancelled,
                )
                if (publishOutcome !is SingleEntryOutcome.Success) {
                    return publishOutcome
                }
            } else {
                // Non-replace publish: strictly fail if destination unexpectedly appeared!
                when (io.moveNoReplace(tempFile, dest)) {
                    MoveNoReplaceResult.SUCCESS -> Unit
                    MoveNoReplaceResult.ALREADY_EXISTS -> {
                        safeDeleteFile(tempFile)
                        return SingleEntryOutcome.Failed(OperationErrorCode.DEST_CHANGED)
                    }
                    MoveNoReplaceResult.FAILED -> {
                        safeDeleteFile(tempFile)
                        return SingleEntryOutcome.Failed(OperationErrorCode.WRITE_FAILURE)
                    }
                }
                if (!io.exists(dest)) {
                    return SingleEntryOutcome.Failed(OperationErrorCode.VERIFICATION_FAILED)
                }
                io.setLastModified(dest, srcModified)
            }

            progressTracker.onFileFinished()
            manifestOut.add(
                ManifestEntry(
                    sourcePath = src.absolutePath,
                    destinationPath = dest.absolutePath,
                    isDirectory = false,
                    expectedSizeBytes = expectedSize,
                    sourceLastModified = srcModified,
                    verifiedSha256 = expectedSha,
                    status = ManifestEntryStatus.COPIED_AND_VERIFIED,
                )
            )
            return SingleEntryOutcome.Success(dest)
        } catch (ce: CancellationException) {
            safeDeleteFile(tempFile)
            throw ce
        } catch (se: SyncFailedException) {
            safeDeleteFile(tempFile)
            return SingleEntryOutcome.Failed(OperationErrorCode.SYNC_FAILURE, se.message.orEmpty())
        } catch (e: IOException) {
            safeDeleteFile(tempFile)
            val msg = e.message.orEmpty()
            val code = if (msg.contains("sync", ignoreCase = true)) {
                OperationErrorCode.SYNC_FAILURE
            } else {
                OperationErrorCode.WRITE_FAILURE
            }
            return SingleEntryOutcome.Failed(code, msg)
        } catch (e: Exception) {
            safeDeleteFile(tempFile)
            return SingleEntryOutcome.Failed(OperationErrorCode.WRITE_FAILURE, e.message.orEmpty())
        }
    }

    private fun publishReplacementWithJournal(
        dest: File,
        stagingTemp: File,
        expectedSize: Long,
        expectedSha: String?,
        srcModified: Long,
        isCancelled: () -> Boolean,
    ): SingleEntryOutcome {
        if (isCancelled()) {
            safeDeleteFile(stagingTemp)
            return SingleEntryOutcome.Cancelled
        }
        val destParent = dest.parentFile ?: return SingleEntryOutcome.Failed(OperationErrorCode.DEST_UNAVAILABLE)
        val backupExpectedSize = if (io.isFile(dest) && !io.isSymbolicLink(dest)) io.length(dest) else -1L
        val backupExpectedSha256 = if (backupExpectedSize >= 0L) {
            io.computeSha256(dest, isCancelled) ?: run {
                safeDeleteFile(stagingTemp)
                return SingleEntryOutcome.Cancelled
            }
        } else {
            null
        }
        if (isCancelled()) {
            safeDeleteFile(stagingTemp)
            return SingleEntryOutcome.Cancelled
        }

        val backupFile = allocateUniqueShortPath(destParent, ".sfm_b_")
        val txId = UUID.randomUUID().toString()
        val tx = ReplacementTransaction(
            txId = txId,
            kind = TransactionKind.COPY_REPLACE,
            sourcePath = "",
            destinationPath = dest.absolutePath,
            stagingPath = stagingTemp.absolutePath,
            backupPath = backupFile.absolutePath,
            expectedSizeBytes = expectedSize,
            expectedSha256 = expectedSha,
            backupExpectedSizeBytes = backupExpectedSize,
            backupExpectedSha256 = backupExpectedSha256,
            stage = JournalStage.PREPARED,
            createdAtMillis = System.currentTimeMillis(),
        )

        var journalStageError = false
        try {
            try {
                journalStore?.writeOrUpdate(tx)
            } catch (je: Throwable) {
                journalStageError = true
                safeDeleteFile(stagingTemp)
                return SingleEntryOutcome.Failed(OperationErrorCode.JOURNAL_FAILURE, je.message.orEmpty())
            }
            onTransactionStage?.invoke(JournalStage.PREPARED, tx)

            if (isCancelled()) {
                safeDeleteFile(stagingTemp)
                journalStore?.remove(txId)
                return SingleEntryOutcome.Cancelled
            }

            // Step 1 (Commit unit 1): Move existing destination -> unique backup
            if (io.moveNoReplace(dest, backupFile) != MoveNoReplaceResult.SUCCESS) {
                safeDeleteFile(stagingTemp)
                journalStore?.remove(txId)
                return SingleEntryOutcome.Failed(OperationErrorCode.WRITE_FAILURE)
            }
            val txBackedUp = tx.copy(stage = JournalStage.BACKUP_CREATED)
            try {
                journalStore?.writeOrUpdate(txBackedUp)
            } catch (je: Throwable) {
                journalStageError = true
                val restored = io.moveNoReplace(backupFile, dest) == MoveNoReplaceResult.SUCCESS &&
                    io.exists(dest) && !io.exists(backupFile)
                return if (restored && (journalStore?.remove(txId) != false)) {
                    safeDeleteFile(stagingTemp)
                    SingleEntryOutcome.Failed(OperationErrorCode.JOURNAL_FAILURE, je.message.orEmpty())
                } else {
                    SingleEntryOutcome.Failed(OperationErrorCode.BACKUP_RESTORE_FAILED, je.message.orEmpty())
                }
            }
            onTransactionStage?.invoke(JournalStage.BACKUP_CREATED, txBackedUp)

            if (isCancelled()) {
                val restored = io.moveNoReplace(backupFile, dest) == MoveNoReplaceResult.SUCCESS &&
                    io.exists(dest) && !io.exists(backupFile)
                safeDeleteFile(stagingTemp)
                return if (restored) {
                    journalStore?.remove(txId)
                    SingleEntryOutcome.Cancelled
                } else {
                    SingleEntryOutcome.Failed(OperationErrorCode.BACKUP_RESTORE_FAILED)
                }
            }

            // Step 2 (Commit unit 2): Move verified staging -> destination
            if (io.moveNoReplace(stagingTemp, dest) != MoveNoReplaceResult.SUCCESS || !io.exists(dest)) {
                val restored = io.moveNoReplace(backupFile, dest) == MoveNoReplaceResult.SUCCESS &&
                    io.exists(dest) && !io.exists(backupFile)
                safeDeleteFile(stagingTemp)
                return if (restored) {
                    journalStore?.remove(txId)
                    SingleEntryOutcome.Failed(OperationErrorCode.WRITE_FAILURE)
                } else {
                    // Leave journal & backup intact so recovery can rescue user data!
                    SingleEntryOutcome.Failed(OperationErrorCode.BACKUP_RESTORE_FAILED)
                }
            }

            val txPublished = txBackedUp.copy(stage = JournalStage.NEW_PUBLISHED)
            try {
                journalStore?.writeOrUpdate(txPublished)
            } catch (je: Throwable) {
                journalStageError = true
                // Keep backup & BACKUP_CREATED journal so startup recovery verifies dest and cleans up safely
                return SingleEntryOutcome.Failed(OperationErrorCode.JOURNAL_FAILURE, je.message.orEmpty())
            }
            onTransactionStage?.invoke(JournalStage.NEW_PUBLISHED, txPublished)

            io.setLastModified(dest, srcModified)
            if (io.delete(backupFile) && !io.exists(backupFile)) {
                journalStore?.remove(txId)
            }
            return SingleEntryOutcome.Success(dest)
        } catch (t: Throwable) {
            // Preserve backup and journal if backup already exists!
            if (!journalStageError && !io.exists(backupFile)) {
                safeDeleteFile(stagingTemp)
                journalStore?.remove(txId)
            }
            return SingleEntryOutcome.Failed(OperationErrorCode.WRITE_FAILURE, t.message.orEmpty())
        }
    }

    private data class ManifestDeletionResult(
        val issues: List<PartialMoveItem>,
        val deletedAnySource: Boolean,
        val wasCancelled: Boolean,
    )

    /**
     * Deletes ONLY verified source entries recorded in the transfer manifest.
     * Enforces cancellation boundaries before each destructive commit unit, stops further
     * source deletions upon cancellation, and verifies destination directory validity
     * prior to empty source directory cleanup.
     */
    private fun deleteVerifiedManifestSources(
        manifest: List<ManifestEntry>,
        isCancelled: () -> Boolean,
    ): ManifestDeletionResult {
        val issues = mutableListOf<PartialMoveItem>()
        var deletedAny = false
        var cancelledFlag = false

        // Pass 1: Regular verified files
        val fileEntries = manifest.filter { !it.isDirectory && it.status == ManifestEntryStatus.COPIED_AND_VERIFIED }
        for ((index, entry) in fileEntries.withIndex()) {
            if (isCancelled()) {
                cancelledFlag = true
                fileEntries.drop(index).forEach { rem ->
                    issues.add(
                        PartialMoveItem(
                            rem.sourcePath,
                            rem.destinationPath,
                            defaultFallbackText(OperationErrorCode.CANCELLED),
                            OperationErrorCode.CANCELLED,
                        )
                    )
                }
                break
            }

            val srcFile = File(entry.sourcePath)
            val destFile = File(entry.destinationPath)

            if (io.isSymbolicLink(srcFile) || !io.exists(srcFile)) {
                issues.add(
                    PartialMoveItem(
                        entry.sourcePath,
                        entry.destinationPath,
                        defaultFallbackText(OperationErrorCode.SOURCE_CHANGED),
                        OperationErrorCode.SOURCE_CHANGED,
                    )
                )
                continue
            }

            // Re-verify destination still matches what was verified (cancellable SHA-256)
            val destValid = verifyFileMatchesSpec(destFile, entry.expectedSizeBytes, entry.verifiedSha256, isCancelled)
            if (isCancelled()) {
                cancelledFlag = true
                fileEntries.drop(index).forEach { rem ->
                    issues.add(
                        PartialMoveItem(
                            rem.sourcePath,
                            rem.destinationPath,
                            defaultFallbackText(OperationErrorCode.CANCELLED),
                            OperationErrorCode.CANCELLED,
                        )
                    )
                }
                break
            }
            if (!destValid) {
                issues.add(
                    PartialMoveItem(
                        entry.sourcePath,
                        entry.destinationPath,
                        defaultFallbackText(OperationErrorCode.DEST_CHANGED),
                        OperationErrorCode.DEST_CHANGED,
                    )
                )
                continue
            }

            // Re-verify source has not changed since copying & verification
            val sizeAndTimeMatch = io.length(srcFile) == entry.expectedSizeBytes &&
                io.lastModified(srcFile) == entry.sourceLastModified
            val shaMatches = if (!sizeAndTimeMatch) {
                false
            } else if (entry.verifiedSha256 == null) {
                true
            } else {
                val actualSrcSha = io.computeSha256(srcFile, isCancelled)
                if (actualSrcSha == null || isCancelled()) {
                    cancelledFlag = true
                    fileEntries.drop(index).forEach { rem ->
                        issues.add(
                            PartialMoveItem(
                                rem.sourcePath,
                                rem.destinationPath,
                                defaultFallbackText(OperationErrorCode.CANCELLED),
                                OperationErrorCode.CANCELLED,
                            )
                        )
                    }
                    break
                }
                actualSrcSha == entry.verifiedSha256
            }

            if (!shaMatches) {
                issues.add(
                    PartialMoveItem(
                        entry.sourcePath,
                        entry.destinationPath,
                        defaultFallbackText(OperationErrorCode.SOURCE_CHANGED),
                        OperationErrorCode.SOURCE_CHANGED,
                    )
                )
                continue
            }

            // COMMIT BOUNDARY: Final cancellation check immediately prior to destructive source unlink
            if (isCancelled()) {
                cancelledFlag = true
                fileEntries.drop(index).forEach { rem ->
                    issues.add(
                        PartialMoveItem(
                            rem.sourcePath,
                            rem.destinationPath,
                            defaultFallbackText(OperationErrorCode.CANCELLED),
                            OperationErrorCode.CANCELLED,
                        )
                    )
                }
                break
            }

            if (!io.delete(srcFile) || io.exists(srcFile)) {
                issues.add(
                    PartialMoveItem(
                        entry.sourcePath,
                        entry.destinationPath,
                        defaultFallbackText(OperationErrorCode.DELETE_FAILED),
                        OperationErrorCode.DELETE_FAILED,
                    )
                )
            } else {
                deletedAny = true
            }
        }

        // Pass 2: Verified directories deepest-first, ONLY if not cancelled and dest dir remains valid
        val dirEntries = manifest
            .filter { it.isDirectory && it.status == ManifestEntryStatus.COPIED_AND_VERIFIED }
            .sortedByDescending { it.sourcePath.length }

        if (cancelledFlag || isCancelled()) {
            cancelledFlag = true
            dirEntries.forEach { dirEntry ->
                if (io.exists(File(dirEntry.sourcePath))) {
                    issues.add(
                        PartialMoveItem(
                            dirEntry.sourcePath,
                            dirEntry.destinationPath,
                            defaultFallbackText(OperationErrorCode.CANCELLED),
                            OperationErrorCode.CANCELLED,
                        )
                    )
                }
            }
            return ManifestDeletionResult(issues, deletedAny, true)
        }

        for ((index, dirEntry) in dirEntries.withIndex()) {
            if (isCancelled()) {
                cancelledFlag = true
                dirEntries.drop(index).forEach { rem ->
                    if (io.exists(File(rem.sourcePath))) {
                        issues.add(
                            PartialMoveItem(
                                rem.sourcePath,
                                rem.destinationPath,
                                defaultFallbackText(OperationErrorCode.CANCELLED),
                                OperationErrorCode.CANCELLED,
                            )
                        )
                    }
                }
                break
            }

            val srcDir = File(dirEntry.sourcePath)
            val destDir = File(dirEntry.destinationPath)
            if (!io.exists(srcDir) || io.isSymbolicLink(srcDir)) continue

            // Verify corresponding destination directory remains valid before removing empty source directory
            if (!io.exists(destDir) || !io.isDirectory(destDir) || io.isSymbolicLink(destDir)) {
                issues.add(
                    PartialMoveItem(
                        dirEntry.sourcePath,
                        dirEntry.destinationPath,
                        defaultFallbackText(OperationErrorCode.DEST_CHANGED),
                        OperationErrorCode.DEST_CHANGED,
                    )
                )
                continue
            }

            val remaining = io.listFilesStrict(srcDir)
            if (remaining == null || remaining.isNotEmpty()) {
                issues.add(
                    PartialMoveItem(
                        dirEntry.sourcePath,
                        dirEntry.destinationPath,
                        defaultFallbackText(OperationErrorCode.DIR_NOT_EMPTY),
                        OperationErrorCode.DIR_NOT_EMPTY,
                    )
                )
                continue
            }

            // COMMIT BOUNDARY: Final cancellation check immediately before empty directory deletion
            if (isCancelled()) {
                cancelledFlag = true
                dirEntries.drop(index).forEach { rem ->
                    if (io.exists(File(rem.sourcePath))) {
                        issues.add(
                            PartialMoveItem(
                                rem.sourcePath,
                                rem.destinationPath,
                                defaultFallbackText(OperationErrorCode.CANCELLED),
                                OperationErrorCode.CANCELLED,
                            )
                        )
                    }
                }
                break
            }

            if (!io.delete(srcDir) || io.exists(srcDir)) {
                issues.add(
                    PartialMoveItem(
                        dirEntry.sourcePath,
                        dirEntry.destinationPath,
                        defaultFallbackText(OperationErrorCode.DELETE_FAILED),
                        OperationErrorCode.DELETE_FAILED,
                    )
                )
            } else {
                deletedAny = true
            }
        }

        return ManifestDeletionResult(issues, deletedAny, cancelledFlag)
    }

    private fun verifyFileMatchesSpec(
        file: File,
        expectedSize: Long,
        expectedSha: String?,
        isCancelled: () -> Boolean = { false },
    ): Boolean {
        if (!io.exists(file) || !io.isFile(file) || io.isSymbolicLink(file)) return false
        if (io.length(file) != expectedSize) return false
        if (expectedSha != null) {
            val actual = io.computeSha256(file, isCancelled) ?: return false
            if (actual != expectedSha) return false
        }
        return true
    }

    private fun deleteRecursivelyVerified(
        target: File,
        visitedCanonicals: MutableSet<String>,
        isCancelled: () -> Boolean,
    ): OperationErrorCode? {
        if (isCancelled()) return OperationErrorCode.CANCELLED
        if (!io.exists(target) && !io.isSymbolicLink(target)) return null

        if (io.isSymbolicLink(target)) {
            return if (io.delete(target) && !io.isSymbolicLink(target)) null else OperationErrorCode.DELETE_FAILED
        }

        val canon = io.canonicalPathStrict(target) ?: return OperationErrorCode.CANONICAL_FAILED
        if (!visitedCanonicals.add(canon)) {
            return OperationErrorCode.SYMLINK_UNSUPPORTED
        }

        if (io.isDirectory(target)) {
            val children = io.listFilesStrict(target) ?: return OperationErrorCode.READ_FAILURE
            for (child in children) {
                val childErr = deleteRecursivelyVerified(child, visitedCanonicals, isCancelled)
                if (childErr != null) return childErr
            }
        }

        return if (io.delete(target) && !io.exists(target)) null else OperationErrorCode.DELETE_FAILED
    }

    private fun validateDirectoryTreeStrict(dir: File, visited: MutableSet<String>): OperationErrorCode? {
        val canon = io.canonicalPathStrict(dir) ?: return OperationErrorCode.CANONICAL_FAILED
        if (!visited.add(canon)) return null
        val children = io.listFilesStrict(dir) ?: return OperationErrorCode.READ_FAILURE
        for (child in children) {
            if (!io.isSymbolicLink(child) && io.isDirectory(child)) {
                val subErr = validateDirectoryTreeStrict(child, visited)
                if (subErr != null) return subErr
            }
        }
        return null
    }

    private data class PreScanSummary(
        val totalFiles: Int,
        val totalBytes: Long,
        val hasUnknownTotals: Boolean,
        val needsDestinationSpaceCheck: Boolean,
    )

    private fun preScanSources(
        sources: List<String>,
        isMove: Boolean,
        targetDir: File,
        isCancelled: () -> Boolean,
    ): PreScanSummary {
        var files = 0
        var bytes = 0L
        var unknown = false
        val visited = mutableSetOf<String>()

        fun walk(file: File) {
            if (isCancelled()) return
            if (io.isSymbolicLink(file) || !io.exists(file)) return
            if (io.isDirectory(file)) {
                val canon = io.canonicalPathStrict(file) ?: run {
                    unknown = true
                    return
                }
                if (!visited.add(canon)) return
                val children = io.listFilesStrict(file)
                if (children == null) {
                    unknown = true
                    return
                }
                children.forEach { walk(it) }
            } else {
                files++
                bytes += io.length(file)
            }
        }

        sources.forEach { walk(File(it)) }
        val sameVolumeLikely = sources.firstOrNull()?.let { src ->
            val sCanon = io.canonicalPathStrict(File(src)) ?: return@let false
            val dCanon = io.canonicalPathStrict(targetDir) ?: return@let false
            sCanon.startsWith("/storage/emulated/0") && dCanon.startsWith("/storage/emulated/0")
        } ?: false

        return PreScanSummary(
            totalFiles = files,
            totalBytes = bytes,
            hasUnknownTotals = unknown,
            needsDestinationSpaceCheck = !isMove || !sameVolumeLikely,
        )
    }

    private fun generateUniqueDestination(targetDir: File, originalName: String, isDir: Boolean): File {
        val base: String
        val ext: String
        if (isDir) {
            base = originalName
            ext = ""
        } else {
            val dotIndex = originalName.lastIndexOf('.')
            if (dotIndex > 0) {
                base = originalName.substring(0, dotIndex)
                ext = originalName.substring(dotIndex)
            } else {
                base = originalName
                ext = ""
            }
        }
        var index = 1
        var candidate = File(targetDir, "$base ($index)$ext")
        while (io.exists(candidate) || io.isSymbolicLink(candidate)) {
            index++
            candidate = File(targetDir, "$base ($index)$ext")
        }
        return candidate
    }

    private fun allocateExclusiveStagingFile(parent: File): File? {
        repeat(16) {
            val shortName = ".sfm_t_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            val candidate = File(parent, shortName)
            if (!io.exists(candidate) && !io.isSymbolicLink(candidate) && io.createNewFileExclusive(candidate)) {
                return candidate
            }
        }
        return null
    }

    private fun allocateUniqueShortPath(parent: File, prefix: String): File {
        repeat(16) {
            val shortName = "$prefix${UUID.randomUUID().toString().replace("-", "").take(12)}"
            val candidate = File(parent, shortName)
            if (!io.exists(candidate) && !io.isSymbolicLink(candidate)) {
                return candidate
            }
        }
        return File(parent, "$prefix${System.nanoTime()}")
    }

    private fun safeDeleteFile(file: File?) {
        if (file != null && (io.exists(file) || io.isSymbolicLink(file))) {
            io.delete(file)
        }
    }

    private fun acquirePathLockStrict(paths: List<String>): Set<String>? {
        val canonTargets = mutableListOf<String>()
        for (p in paths) {
            val canon = io.canonicalPathStrict(File(p)) ?: return null
            canonTargets.add(canon)
        }
        val keySet = canonTargets.toSet()
        synchronized(activePathsLock) {
            val conflict = keySet.any { t ->
                activePaths.any { active ->
                    t == active || t.startsWith("$active${File.separator}") || active.startsWith("$t${File.separator}")
                }
            }
            if (conflict) return null
            activePaths.addAll(keySet)
            return keySet
        }
    }

    private fun releasePathLockKeys(lockedKeys: Set<String>) {
        synchronized(activePathsLock) {
            activePaths.removeAll(lockedKeys)
        }
    }

    private fun singleBatchFailure(
        type: OperationType,
        sources: List<String>,
        code: OperationErrorCode,
    ): BatchOperationResult {
        val msg = defaultFallbackText(code)
        return BatchOperationResult(
            operationType = type,
            status = OperationStatus.FAILED,
            totalRequested = sources.size,
            failedItems = sources.map { ItemFailure(it, File(it).name, msg, code) },
            summaryMessage = msg,
            primaryErrorCode = code,
        )
    }

    private fun buildBatchResult(
        type: OperationType,
        totalRequested: Int,
        succeeded: List<String>,
        skipped: List<String>,
        failed: List<ItemFailure>,
        cancelled: List<String>,
        partialMoves: List<PartialMoveItem>,
    ): BatchOperationResult {
        val status = when {
            partialMoves.isNotEmpty() -> OperationStatus.PARTIAL
            cancelled.isNotEmpty() && succeeded.isEmpty() && failed.isEmpty() -> OperationStatus.CANCELLED
            cancelled.isNotEmpty() -> OperationStatus.PARTIAL
            failed.isNotEmpty() && succeeded.isEmpty() -> OperationStatus.FAILED
            failed.isNotEmpty() -> OperationStatus.PARTIAL
            skipped.size == totalRequested && totalRequested > 0 -> OperationStatus.SKIPPED
            skipped.isNotEmpty() && succeeded.isNotEmpty() -> OperationStatus.PARTIAL
            else -> OperationStatus.SUCCESS
        }

        val primaryCode = when (status) {
            OperationStatus.SUCCESS -> OperationErrorCode.NONE
            OperationStatus.CANCELLED -> OperationErrorCode.CANCELLED
            OperationStatus.FAILED -> failed.firstOrNull()?.errorCode ?: OperationErrorCode.UNKNOWN
            OperationStatus.PARTIAL -> partialMoves.firstOrNull()?.errorCode
                ?: failed.firstOrNull()?.errorCode
                ?: OperationErrorCode.PARTIAL_FAILURE
            OperationStatus.SKIPPED -> OperationErrorCode.NONE
        }

        val summary = when (status) {
            OperationStatus.SUCCESS -> "تم ${type.labelAr} ${succeeded.size} عنصر بنجاح"
            OperationStatus.SKIPPED -> "تم تخطي ${skipped.size} عنصر"
            OperationStatus.CANCELLED -> defaultFallbackText(OperationErrorCode.CANCELLED)
            OperationStatus.FAILED -> failed.firstOrNull()?.reason ?: defaultFallbackText(primaryCode)
            OperationStatus.PARTIAL -> buildString {
                append("اكتملت عملية ${type.labelAr} جزئياً: ")
                append("نجح ${succeeded.size}")
                if (skipped.isNotEmpty()) append(" • تخطي ${skipped.size}")
                if (partialMoves.isNotEmpty()) append(" • محفوظ بالمصدر ${partialMoves.size}")
                if (failed.isNotEmpty()) append(" • فشل ${failed.size}")
                if (cancelled.isNotEmpty()) append(" • ملغى ${cancelled.size}")
            }
        }

        return BatchOperationResult(
            operationType = type,
            status = status,
            totalRequested = totalRequested,
            succeededPaths = succeeded,
            skippedPaths = skipped,
            failedItems = failed,
            cancelledPaths = cancelled,
            partialMoveItems = partialMoves,
            summaryMessage = summary,
            primaryErrorCode = primaryCode,
        )
    }

    private fun defaultFallbackText(code: OperationErrorCode, detail: String = ""): String {
        val base = when (code) {
            OperationErrorCode.NONE -> ""
            OperationErrorCode.PERMISSION_DENIED -> "تم رفض الإذن: لا توجد صلاحية كافية"
            OperationErrorCode.FILE_NOT_FOUND -> "الملف أو المجلد غير موجود"
            OperationErrorCode.SOURCE_UNAVAILABLE -> "المصدر غير متاح أو تعذرت قراءته"
            OperationErrorCode.DEST_UNAVAILABLE -> "الوجهة غير متاحة أو للقراءة فقط"
            OperationErrorCode.INSUFFICIENT_STORAGE -> "لا توجد مساحة تخزين كافية في الوجهة"
            OperationErrorCode.DUPLICATE_NAME -> "يوجد عنصر بنفس الاسم بالفعل"
            OperationErrorCode.INVALID_NAME -> "الاسم المدخل غير صالح"
            OperationErrorCode.READ_FAILURE -> "فشلت قراءة الملف أو المجلد المصدر"
            OperationErrorCode.WRITE_FAILURE -> "فشلت الكتابة إلى الوجهة"
            OperationErrorCode.SYNC_FAILURE -> "فشلت مزامنة البيانات مع وحدة التخزين"
            OperationErrorCode.VERIFICATION_FAILED -> "فشل التحقق من سلامة النسخ"
            OperationErrorCode.DELETE_FAILED -> "تعذر حذف المصدر"
            OperationErrorCode.CANCELLED -> "تم إلغاء العملية قبل الاكتمال"
            OperationErrorCode.PARTIAL_FAILURE -> "اكتملت العملية جزئياً مع بقاء عناصر دون حذف"
            OperationErrorCode.SELF_OR_DESCENDANT -> "لا يمكن نسخ أو نقل المجلد إلى نفسه أو إلى مجلد فرعي داخله"
            OperationErrorCode.SAME_FILE -> "المصدر والوجهة يمثلان نفس الملف"
            OperationErrorCode.PROTECTED_ROOT -> "لا يمكن حذف جذر التخزين أو المجلد المحمي"
            OperationErrorCode.BUSY_OPERATION -> "توجد عملية أخرى قيد التنفيذ على نفس المسار"
            OperationErrorCode.SYMLINK_UNSUPPORTED -> "رابط رمزي غير مدعوم تم تخطيه والحفاظ عليه في المصدر"
            OperationErrorCode.SOURCE_CHANGED -> "تغير الملف المصدر أثناء العملية وتم الحفاظ عليه دون حذف"
            OperationErrorCode.DEST_CHANGED -> "تغيرت الوجهة أو ظهر ملف غير متوقع أثناء العملية"
            OperationErrorCode.DIR_NOT_EMPTY -> "المجلد المصدر لم يعد فارغاً بعد النسخ وتم الحفاظ عليه"
            OperationErrorCode.CANONICAL_FAILED -> "تعذر التحقق من المسار الحقيقي بأمان"
            OperationErrorCode.BACKUP_RESTORE_FAILED -> "فشلت استعادة النسخة الاحتياطية وتم الإبقاء عليها"
            OperationErrorCode.JOURNAL_FAILURE -> "تعذر حفظ سجل المعاملة الآمن؛ تم إيقاف التعديل حفاظاً على البيانات"
            OperationErrorCode.TYPE_MISMATCH -> "تعارض بين ملف ومجلد بنفس الاسم"
            OperationErrorCode.UNKNOWN -> "فشلت العملية"
        }
        return if (detail.isBlank() || detail == base) base else "$base ($detail)"
    }

    private class ProgressTracker(
        private val opType: OperationType,
        private val totalFiles: Int,
        private val totalBytes: Long,
        private val indeterminate: Boolean,
        private val onProgress: (OperationProgress) -> Unit,
    ) {
        private var processedFiles = 0
        private var bytesProcessed = 0L
        private val startMillis = System.currentTimeMillis()
        private var lastEmitMillis = 0L
        private var currentName = ""

        fun onFileStarted(name: String) {
            currentName = name
            emit(force = true)
        }

        fun onBytesTransferred(delta: Long, name: String) {
            currentName = name
            bytesProcessed += delta
            val now = System.currentTimeMillis()
            if (now - lastEmitMillis >= 100L) {
                emit(force = false, now = now)
            }
        }

        fun onFileFinished() {
            processedFiles++
            emit(force = true)
        }

        fun onItemCompleted(bytes: Long) {
            processedFiles++
            bytesProcessed += bytes
            emit(force = true)
        }

        private fun emit(force: Boolean, now: Long = System.currentTimeMillis()) {
            if (!force && now - lastEmitMillis < 100L) return
            lastEmitMillis = now
            val elapsedMs = (now - startMillis).coerceAtLeast(1L)
            val speed = (bytesProcessed * 1000L) / elapsedMs
            val remainingSec = if (!indeterminate && totalBytes > bytesProcessed && speed > 0L) {
                (totalBytes - bytesProcessed) / speed
            } else {
                null
            }
            onProgress(
                OperationProgress(
                    operationType = opType,
                    currentItemName = currentName,
                    processedFiles = processedFiles,
                    totalFiles = totalFiles,
                    bytesProcessed = bytesProcessed,
                    totalBytes = totalBytes,
                    speedBytesPerSec = speed,
                    estimatedRemainingSeconds = remainingSec,
                    isIndeterminate = indeterminate,
                )
            )
        }
    }
}
