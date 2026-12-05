package com.smartfilemaster.pro.model

enum class TrashTransactionState {
    PENDING_TRASH,
    TRASHED,
    PENDING_RESTORE,
    PENDING_PERMANENT_DELETE,
}

data class TrashEntry(
    val id: String,
    val originalPath: String,
    val trashPath: String,
    val originalName: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val deletedAtMillis: Long,
    val volumeId: String,
    val volumeRootPath: String,
    val transactionState: TrashTransactionState,
    val sha256: String? = null,
    val restoreTargetPath: String? = null,
    val restoreBackupPath: String? = null,
    val restoreIsReplace: Boolean = false,
    val restoreExpectedSha256: String? = null,
    val restoreExpectedManifest: String? = null,
    val restoreBackupExpectedSha256: String? = null,
    val restoreBackupExpectedManifest: String? = null,
)

enum class TrashSortField(val labelAr: String, val labelEn: String) {
    DELETED_DATE("تاريخ الحذف", "Deleted date"),
    NAME("الاسم", "Name"),
    SIZE("الحجم", "Size"),
    ORIGINAL_PATH("المسار الأصلي", "Original path"),
}

enum class TrashMoveItemOutcome {
    MOVED_TO_TRASH,
    UNSUPPORTED_VOLUME,
    REJECTED_TRASH_DIR,
    REJECTED_SYMLINK,
    FAILED,
}

data class TrashMoveResult(
    val succeededPaths: List<String>,
    val unsupportedPaths: List<String>,
    val failedItems: List<ItemFailure>,
    val trashedEntries: List<TrashEntry>,
    val wasCancelled: Boolean = false,
) {
    val requiresExplicitPermanentDeleteConfirmation: Boolean
        get() = unsupportedPaths.isNotEmpty()
}

enum class RestoreDestinationMode {
    ORIGINAL,
    ALTERNATIVE,
}

enum class RestoreConflictChoice {
    RENAME,
    SKIP,
    REPLACE,
}

data class RestoreOutcome(
    val restoredEntries: List<TrashEntry>,
    val skippedEntries: List<TrashEntry>,
    val conflictedEntries: List<TrashEntry>,
    val failedItems: List<ItemFailure>,
    val wasCancelled: Boolean = false,
)

data class TrashRecoveryReport(
    val recoveredCount: Int = 0,
    val rolledBackCount: Int = 0,
    val cleanedOrphansCount: Int = 0,
    val ambiguousCount: Int = 0,
    val warnings: List<String> = emptyList(),
)
