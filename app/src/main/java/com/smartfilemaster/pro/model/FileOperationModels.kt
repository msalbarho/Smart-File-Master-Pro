package com.smartfilemaster.pro.model

enum class OperationType(val labelAr: String) {
    COPY("نسخ"),
    MOVE("نقل"),
    DELETE("حذف"),
    RENAME("إعادة تسمية"),
    CREATE_FOLDER("إنشاء مجلد"),
    CREATE_FILE("إنشاء ملف"),
    COMPRESS("ضغط ZIP"),
    EXTRACT("فك الضغط"),
}

enum class OperationStatus {
    SUCCESS,
    PARTIAL,
    SKIPPED,
    CANCELLED,
    FAILED,
}

enum class OperationErrorCode {
    NONE,
    PERMISSION_DENIED,
    FILE_NOT_FOUND,
    SOURCE_UNAVAILABLE,
    DEST_UNAVAILABLE,
    INSUFFICIENT_STORAGE,
    DUPLICATE_NAME,
    INVALID_NAME,
    READ_FAILURE,
    WRITE_FAILURE,
    SYNC_FAILURE,
    VERIFICATION_FAILED,
    DELETE_FAILED,
    CANCELLED,
    PARTIAL_FAILURE,
    SELF_OR_DESCENDANT,
    SAME_FILE,
    PROTECTED_ROOT,
    BUSY_OPERATION,
    SYMLINK_UNSUPPORTED,
    SOURCE_CHANGED,
    DEST_CHANGED,
    DIR_NOT_EMPTY,
    CANONICAL_FAILED,
    BACKUP_RESTORE_FAILED,
    JOURNAL_FAILURE,
    TYPE_MISMATCH,
    UNKNOWN,
}

enum class ConflictType {
    FILE_EXISTS,
    DIRECTORY_EXISTS,
    TYPE_MISMATCH,
}

enum class ConflictResolution {
    REPLACE,
    SKIP,
    KEEP_BOTH,
    CANCEL,
}

data class ConflictDecision(
    val resolution: ConflictResolution,
    val applyToAll: Boolean = false,
)

data class ConflictPromptState(
    val sourcePath: String,
    val sourceName: String,
    val sourceSizeBytes: Long,
    val sourceLastModified: Long,
    val sourceIsDirectory: Boolean,
    val destinationPath: String,
    val destinationName: String,
    val destinationSizeBytes: Long,
    val destinationLastModified: Long,
    val destinationIsDirectory: Boolean,
    val conflictType: ConflictType,
)

data class OperationProgress(
    val operationType: OperationType,
    val currentItemName: String,
    val processedFiles: Int,
    val totalFiles: Int,
    val bytesProcessed: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long = 0L,
    val estimatedRemainingSeconds: Long? = null,
    val isIndeterminate: Boolean = false,
    val isCancelling: Boolean = false,
) {
    val fraction: Float
        get() = when {
            isIndeterminate -> 0f
            totalBytes > 0L -> (bytesProcessed.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            totalFiles > 0 -> (processedFiles.toFloat() / totalFiles.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }

    val percentInt: Int
        get() = (fraction * 100f).toInt().coerceIn(0, 100)
}

data class ItemFailure(
    val path: String,
    val name: String,
    val reason: String,
    val errorCode: OperationErrorCode = OperationErrorCode.UNKNOWN,
)

data class PartialMoveItem(
    val sourcePath: String,
    val destinationPath: String,
    val reason: String,
    val errorCode: OperationErrorCode = OperationErrorCode.PARTIAL_FAILURE,
)

data class BatchOperationResult(
    val operationType: OperationType,
    val status: OperationStatus,
    val totalRequested: Int,
    val succeededPaths: List<String> = emptyList(),
    val skippedPaths: List<String> = emptyList(),
    val failedItems: List<ItemFailure> = emptyList(),
    val cancelledPaths: List<String> = emptyList(),
    val partialMoveItems: List<PartialMoveItem> = emptyList(),
    val summaryMessage: String = "",
    val primaryErrorCode: OperationErrorCode = OperationErrorCode.NONE,
)

sealed class RenameValidationResult {
    data object Valid : RenameValidationResult()
    data object Unchanged : RenameValidationResult()
    data class ExtensionChangedWarning(val oldExt: String, val newExt: String) : RenameValidationResult()
    data class Invalid(
        val reason: String,
        val errorCode: OperationErrorCode = OperationErrorCode.INVALID_NAME,
    ) : RenameValidationResult()
}

// Phase 01.1: Verified Transfer Manifest & Crash-Recovery Transaction Journal
enum class ManifestEntryStatus {
    COPIED_AND_VERIFIED,
    SKIPPED,
    FAILED,
    UNSUPPORTED_SYMLINK,
}

data class ManifestEntry(
    val sourcePath: String,
    val destinationPath: String,
    val isDirectory: Boolean,
    val expectedSizeBytes: Long,
    val sourceLastModified: Long,
    val verifiedSha256: String?,
    val status: ManifestEntryStatus,
)

enum class JournalStage {
    PREPARED,
    BACKUP_CREATED,
    NEW_PUBLISHED,
}

enum class TransactionKind {
    COPY_REPLACE,
    NATIVE_MOVE_REPLACE,
}

data class ReplacementTransaction(
    val txId: String,
    val kind: TransactionKind = TransactionKind.COPY_REPLACE,
    val sourcePath: String = "",
    val destinationPath: String,
    val stagingPath: String,
    val backupPath: String,
    val expectedSizeBytes: Long,
    val expectedSha256: String?,
    val backupExpectedSizeBytes: Long = -1L,
    val backupExpectedSha256: String? = null,
    val stage: JournalStage,
    val createdAtMillis: Long,
)

data class CorruptedJournalRecord(
    val filePath: String,
    val reason: String,
)

data class JournalLoadResult(
    val transactions: List<ReplacementTransaction> = emptyList(),
    val corruptedRecords: List<CorruptedJournalRecord> = emptyList(),
)

data class RecoveryReport(
    val restoredCount: Int = 0,
    val finalizedCount: Int = 0,
    val cleanedStagingCount: Int = 0,
    val ambiguousBackupPaths: List<String> = emptyList(),
    val corruptedJournalPaths: List<String> = emptyList(),
    val pendingUnresolvedCount: Int = 0,
    val errorReasons: List<String> = emptyList(),
)
