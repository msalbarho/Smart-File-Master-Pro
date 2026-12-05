package com.smartfilemaster.pro.model

enum class StorageBucket(val labelAr: String, val labelEn: String) {
    IMAGES("الصور", "Images"),
    VIDEOS("الفيديو", "Videos"),
    AUDIO("الصوتيات", "Audio"),
    DOCUMENTS("المستندات", "Documents"),
    ARCHIVES("الأرشيفات", "Archives"),
    APK_APKS("حزم التطبيقات", "APK / APKS"),
    OTHER("ملفات أخرى", "Other Files");

    companion object {
        fun fromCategory(category: FileCategory): StorageBucket {
            return when (category) {
                FileCategory.IMAGE -> IMAGES
                FileCategory.VIDEO -> VIDEOS
                FileCategory.AUDIO -> AUDIO
                FileCategory.PDF,
                FileCategory.DOC,
                FileCategory.XLS,
                FileCategory.PPT,
                FileCategory.TEXT,
                FileCategory.EBOOK -> DOCUMENTS
                FileCategory.ZIP -> ARCHIVES
                FileCategory.APK -> APK_APKS
                else -> OTHER
            }
        }
    }
}

data class CategoryBreakdownItem(
    val bucket: StorageBucket,
    val totalBytes: Long,
    val fileCount: Int,
    val percentageOfUsed: Float,
    val percentageOfScanned: Float,
)

data class DirectorySizeEntry(
    val path: String,
    val name: String,
    val totalBytes: Long,
    val fileCount: Int,
    val folderCount: Int,
)

data class LargeFileEntry(
    val path: String,
    val name: String,
    val parentPath: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val extension: String,
    val category: FileCategory,
    val bucket: StorageBucket,
)

data class AppStorageSummary(
    val isReliable: Boolean,
    val totalAppBytes: Long,
    val appCount: Int,
    val note: String? = null,
)

data class InaccessibleLocation(
    val path: String,
    val reason: String,
)

data class StorageScanProgress(
    val scannedFiles: Int,
    val scannedDirectories: Int,
    val scannedBytes: Long,
    val currentPath: String,
)

enum class LargeFileSortField(val labelAr: String, val labelEn: String) {
    SIZE("الحجم", "Size"),
    NAME("الاسم", "Name"),
    DATE("التاريخ", "Date"),
}

data class StorageAnalysisResult(
    val volume: StorageRoot,
    val totalVolumeBytes: Long,
    val usedVolumeBytes: Long,
    val availableVolumeBytes: Long,
    val scannedFilesBytes: Long,
    val recycleBinBytes: Long,
    val recycleBinItemCount: Int,
    val totalScannedFiles: Int,
    val totalScannedDirectories: Int,
    val categoryBreakdowns: List<CategoryBreakdownItem>,
    val largestDirectories: List<DirectorySizeEntry>,
    val largestFiles: List<LargeFileEntry>,
    val allLargeCandidates: List<LargeFileEntry>,
    val appStorageSummary: AppStorageSummary?,
    val inaccessibleLocations: List<InaccessibleLocation>,
    val isIncomplete: Boolean,
    val wasCancelled: Boolean,
    val scanDurationMillis: Long,
    val timestampMillis: Long = System.currentTimeMillis(),
) {
    val usedFraction: Float
        get() = if (totalVolumeBytes > 0L) {
            (usedVolumeBytes.toFloat() / totalVolumeBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    val usedPercentInt: Int
        get() = (usedFraction * 100f).toInt().coerceIn(0, 100)
}
