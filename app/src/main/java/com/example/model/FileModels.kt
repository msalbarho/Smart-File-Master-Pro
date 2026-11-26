package com.example.model

enum class ThemeMode(val labelAr: String) {
    SYSTEM("تلقائي (حسب النظام)"),
    LIGHT("الوضع الفاتح"),
    DARK("الوضع الداكن"),
}

enum class FileCategory {
    FOLDER,
    PDF,
    PSD,
    AI,
    DOC,
    XLS,
    PPT,
    ZIP,
    APK,
    IMAGE,
    VIDEO,
    AUDIO,
    TEXT,
    CODE,
    DATABASE,
    UNKNOWN;

    companion object {
        fun fromExtension(ext: String, isDirectory: Boolean): FileCategory {
            if (isDirectory) return FOLDER
            return when (ext.lowercase()) {
                "pdf" -> PDF
                "psd", "psb" -> PSD
                "ai", "eps" -> AI
                "doc", "docx", "odt", "rtf" -> DOC
                "xls", "xlsx", "csv", "ods" -> XLS
                "ppt", "pptx", "odp" -> PPT
                "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "apks" -> ZIP
                "apk" -> APK
                "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "svg" -> IMAGE
                "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "3gp", "m4v" -> VIDEO
                "mp3", "wav", "flac", "aac", "ogg", "m4a", "wma", "opus" -> AUDIO
                "txt", "md", "log", "ini", "cfg", "conf", "properties" -> TEXT
                "kt", "java", "xml", "json", "html", "htm", "css", "js", "ts",
                "py", "c", "cpp", "h", "sh", "gradle", "kts", "yaml", "yml", "sql" -> CODE
                "db", "sqlite", "sqlite3", "realm" -> DATABASE
                else -> UNKNOWN
            }
        }
    }
}

enum class SortField(val labelAr: String) {
    NAME("الاسم"),
    DATE("تاريخ التعديل"),
    SIZE("الحجم"),
    TYPE("النوع"),
}

enum class SortOrder(val labelAr: String) {
    ASC("تصاعدي"),
    DESC("تنازلي"),
}

enum class PaneId {
    A,
    B,
}

enum class ExplorerDisplayMode {
    SINGLE_PANE,
    DUAL_PANE,
}

enum class PaneOrder {
    A_FIRST,
    B_FIRST,
}

enum class PaneViewMode(val labelAr: String) {
    LIST("قائمة قياسية"),
    COMPACT("قائمة مدمجة"),
}

fun orderedPaneIds(order: PaneOrder): List<PaneId> {
    return if (order == PaneOrder.A_FIRST) listOf(PaneId.A, PaneId.B) else listOf(PaneId.B, PaneId.A)
}

fun oppositePane(paneId: PaneId): PaneId = if (paneId == PaneId.A) PaneId.B else PaneId.A

data class PaneScrollPosition(
    val firstVisibleItemIndex: Int = 0,
    val firstVisibleItemScrollOffset: Int = 0,
)

data class ClipboardState(
    val paths: List<String> = emptyList(),
    val isMove: Boolean = false,
    val sourcePaneId: PaneId? = null,
    val generationId: Long = 0L,
)

data class PendingTransferConfirmation(
    val isMove: Boolean,
    val sourcePaneId: PaneId,
    val targetPaneId: PaneId,
    val sourcePaths: List<String>,
    val destinationDirPath: String,
    val totalBytes: Long,
)

data class ExplorerPreferences(
    val paneAPath: String = "",
    val paneBPath: String = "",
    val activePaneId: PaneId = PaneId.A,
    val displayMode: ExplorerDisplayMode = ExplorerDisplayMode.SINGLE_PANE,
    val paneOrder: PaneOrder = PaneOrder.A_FIRST,
    val maximizedPaneId: PaneId? = null,
    val paneASortField: SortField = SortField.NAME,
    val paneASortOrder: SortOrder = SortOrder.ASC,
    val paneBSortField: SortField = SortField.NAME,
    val paneBSortOrder: SortOrder = SortOrder.ASC,
    val paneAViewMode: PaneViewMode = PaneViewMode.LIST,
    val paneBViewMode: PaneViewMode = PaneViewMode.COMPACT,
    val splitFraction: Float = 0.5f,
)

data class StorageRoot(
    val id: String,
    val title: String,
    val path: String,
    val totalBytes: Long,
    val availableBytes: Long,
    val isRemovable: Boolean,
    val isAppPrivate: Boolean = false,
)

data class FileItem(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val childCount: Int = 0,
    val extension: String = "",
    val category: FileCategory = FileCategory.UNKNOWN,
    val isHidden: Boolean = false,
    val isReadable: Boolean = true,
    val isWritable: Boolean = true,
)

data class FileDetails(
    val item: FileItem,
    val totalSizeBytes: Long,
    val folderCount: Int,
    val fileCount: Int,
    val mimeType: String,
)

data class PaneState(
    val id: PaneId,
    val currentPath: String = "",
    val rootTitle: String = "",
    val rootPath: String = "",
    val items: List<FileItem> = emptyList(),
    val selectedPaths: Set<String> = emptySet(),
    val selectedTotalBytes: Long = 0L,
    val isSelectionMode: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val backStack: List<String> = emptyList(),
    val forwardStack: List<String> = emptyList(),
    val sortField: SortField = SortField.NAME,
    val sortOrder: SortOrder = SortOrder.ASC,
    val viewMode: PaneViewMode = if (id == PaneId.A) PaneViewMode.LIST else PaneViewMode.COMPACT,
    val isSearchActive: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<FileItem>? = null,
    val isSearching: Boolean = false,
    val scrollPosition: PaneScrollPosition = PaneScrollPosition(),
)

data class TreeNodeItem(
    val fileItem: FileItem,
    val depth: Int,
    val isExpanded: Boolean = false,
    val isLoading: Boolean = false,
    val hasChildren: Boolean = true,
)

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val sourceDir: String,
    val splitSourceDirs: List<String>,
    val sizeBytes: Long,
    val isSystemApp: Boolean,
    val lastUpdateTime: Long,
)

data class SavedApkItem(
    val fileItem: FileItem,
    val appName: String,
    val packageName: String,
    val versionName: String,
)

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val showHiddenFiles: Boolean = false,
    val confirmBeforeDelete: Boolean = true,
    val startInDualPane: Boolean = false,
    val sortField: SortField = SortField.NAME,
    val sortOrder: SortOrder = SortOrder.ASC,
    val dynamicSkyEnabled: Boolean = true,
    val skyAnimationEnabled: Boolean = true,
    val skyIntensity: Float = DEFAULT_SKY_INTENSITY,
) {
    companion object {
        const val MIN_SKY_INTENSITY = 0.10f
        const val MAX_SKY_INTENSITY = 1.00f
        const val DEFAULT_SKY_INTENSITY = 0.38f

        fun clampSkyIntensity(value: Float): Float {
            return if (value.isNaN()) DEFAULT_SKY_INTENSITY else value.coerceIn(MIN_SKY_INTENSITY, MAX_SKY_INTENSITY)
        }
    }
}
