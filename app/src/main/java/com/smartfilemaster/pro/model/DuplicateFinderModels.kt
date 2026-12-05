package com.smartfilemaster.pro.model

data class DuplicateFileEntry(
    val path: String,
    val name: String,
    val parentPath: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val canonicalPath: String,
    val sha256: String,
    val physicalIdentity: String = canonicalPath,
)

data class DuplicateGroup(
    val groupId: String,
    val sizeBytes: Long,
    val sha256: String,
    val files: List<DuplicateFileEntry>,
    val recoverableBytes: Long,
)

enum class DuplicateScanPhase(val labelAr: String, val labelEn: String) {
    COLLECTING_FILES("جمع الملفات...", "Collecting files..."),
    GROUPING_BY_SIZE("تجميع حسب الحجم...", "Grouping by size..."),
    PARTIAL_HASHING("فحص البصمة الجزئية...", "Checking partial fingerprints..."),
    FULL_HASHING("حساب بصمة SHA-256 الكاملة...", "Computing full SHA-256 hashes..."),
    COMPLETED("اكتمل الفحص", "Scan complete"),
    CANCELLED("تم الإلغاء", "Cancelled"),
}

data class DuplicateScanProgress(
    val phase: DuplicateScanPhase,
    val processedFiles: Int,
    val totalCandidateFiles: Int,
    val currentPath: String,
    val groupsFound: Int,
)

data class DuplicateScanResult(
    val groups: List<DuplicateGroup>,
    val totalDuplicateFiles: Int,
    val totalRecoverableBytes: Long,
    val inaccessibleLocations: List<InaccessibleLocation>,
    val isIncomplete: Boolean,
    val wasCancelled: Boolean,
    val scanDurationMillis: Long,
)

data class DuplicateDeletionValidation(
    val validToDelete: List<DuplicateFileEntry>,
    val skippedChangedOrMissing: List<Pair<DuplicateFileEntry, String>>,
    val preservedCopies: List<DuplicateFileEntry>,
)
