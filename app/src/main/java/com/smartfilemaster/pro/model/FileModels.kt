package com.smartfilemaster.pro.model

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
    EBOOK,
    XLS,
    PPT,
    ZIP,
    APK,
    IMAGE,
    VIDEO,
    AUDIO,
    TEXT,
    CODE,
    FONT,
    DISK_IMAGE,
    DATABASE,
    EXECUTABLE,
    SHORTCUT,
    UNKNOWN;

    companion object {
        private val COMPOUND_ARCHIVE_EXTENSIONS = listOf(
            "tar.gz",
            "tar.bz2",
            "tar.xz",
            "tar.zst",
            "tar.lz4",
            "tar.lz",
            "tar.Z",
        )

        fun extractCompoundExtension(fileName: String): String {
            val trimmed = fileName.trim()
            if (trimmed.isEmpty()) return ""
            val lower = trimmed.lowercase(java.util.Locale.ROOT)
            for (compound in COMPOUND_ARCHIVE_EXTENSIONS) {
                val lowerCompound = compound.lowercase(java.util.Locale.ROOT)
                if (lower.endsWith(".$lowerCompound") && lower.length > lowerCompound.length + 1) {
                    return lowerCompound
                }
            }
            val lastDot = trimmed.lastIndexOf('.')
            // Leading dot only (e.g. ".hidden") is an extensionless hidden file
            if (lastDot <= 0 || lastDot == trimmed.length - 1) return ""
            return lower.substring(lastDot + 1)
        }

        fun fromExtension(ext: String, isDirectory: Boolean): FileCategory {
            if (isDirectory) return FOLDER
            val normalized = ext.trim().trimStart('.').lowercase(java.util.Locale.ROOT)
            if (normalized.isEmpty()) return UNKNOWN
            return when (normalized) {
                "pdf" -> PDF
                "psd", "psb" -> PSD
                "ai", "eps" -> AI
                "doc", "docx", "odt", "rtf", "dot", "dotx", "pages", "wpd" -> DOC
                "epub", "mobi", "azw", "azw3", "fb2" -> EBOOK
                "xls", "xlsx", "xlsm", "xlsb", "csv", "tsv", "ods", "numbers" -> XLS
                "ppt", "pptx", "odp", "pps", "ppsx", "key" -> PPT
                "zip", "rar", "rar5", "7z", "tar", "gz", "tgz", "bz2", "tbz2", "xz", "txz",
                "zst", "tzst", "lz4", "cab", "ace", "arj", "lzh",
                "tar.gz", "tar.bz2", "tar.xz", "tar.zst", "tar.lz4", "tar.lz", "tar.z" -> ZIP
                "apk", "apks", "xapk", "aab", "apkm" -> APK
                "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "svg",
                "tiff", "tif", "raw", "dng", "cr2", "cr3", "nef", "arw", "orf", "rw2", "raf", "avif", "ico" -> IMAGE
                "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "mpeg", "mpg",
                "3gp", "m4v", "ts", "mts", "m2ts", "vob", "ogv", "rmvb", "asf", "f4v" -> VIDEO
                "mp3", "wav", "flac", "aac", "ogg", "oga", "m4a", "m4b", "m4p",
                "wma", "opus", "amr", "mid", "midi", "aiff", "aif", "alac", "mka" -> AUDIO
                "txt", "md", "markdown", "log", "ini", "cfg", "conf", "properties", "env", "gitignore", "toml" -> TEXT
                "kt", "kts", "java", "xml", "json", "jsonc", "html", "htm", "xhtml",
                "css", "scss", "sass", "less", "js", "mjs", "cjs", "jsx", "ts", "tsx",
                "py", "pyw", "c", "cpp", "cc", "h", "hpp", "cs", "go", "rs", "swift",
                "dart", "php", "rb", "sh", "bash", "zsh", "ps1", "gradle", "yaml", "yml",
                "sql", "vue", "svelte", "cmake", "pro" -> CODE
                "ttf", "otf", "woff", "woff2", "eot", "fon" -> FONT
                "iso", "img", "dmg", "vhd", "vhdx", "vmdk", "cue", "nrg" -> DISK_IMAGE
                "db", "sqlite", "sqlite3", "realm", "mdb", "accdb", "dbf", "ldb" -> DATABASE
                "exe", "msi", "deb", "rpm", "appimage", "dll", "so", "elf", "jar", "dex", "bat", "cmd" -> EXECUTABLE
                "lnk", "url", "desktop", "webloc" -> SHORTCUT
                else -> UNKNOWN
            }
        }

        fun fromMimeType(mimeType: String?): FileCategory {
            val mime = mimeType?.trim()?.lowercase(java.util.Locale.ROOT)?.substringBefore(';')?.trim() ?: return UNKNOWN
            if (mime.isEmpty() || mime == "*/*" || mime == "application/octet-stream") return UNKNOWN
            return when {
                mime == "resource/folder" || mime == "vnd.android.document/directory" -> FOLDER
                mime == "application/pdf" -> PDF
                mime == "application/epub+zip" -> EBOOK
                mime == "application/vnd.android.package-archive" -> APK
                mime == "application/msword" ||
                    mime == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" ||
                    mime == "application/vnd.oasis.opendocument.text" ||
                    mime == "application/rtf" ||
                    mime == "text/rtf" -> DOC
                mime == "application/vnd.ms-excel" ||
                    mime == "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" ||
                    mime == "application/vnd.oasis.opendocument.spreadsheet" ||
                    mime == "text/csv" -> XLS
                mime == "application/vnd.ms-powerpoint" ||
                    mime == "application/vnd.openxmlformats-officedocument.presentationml.presentation" ||
                    mime == "application/vnd.oasis.opendocument.presentation" -> PPT
                mime in setOf(
                    "application/zip",
                    "application/x-zip-compressed",
                    "application/x-7z-compressed",
                    "application/x-rar-compressed",
                    "application/vnd.rar",
                    "application/x-tar",
                    "application/gzip",
                    "application/x-gzip",
                    "application/x-bzip2",
                    "application/x-xz",
                ) -> ZIP
                mime.startsWith("image/") -> IMAGE
                mime.startsWith("video/") -> VIDEO
                mime.startsWith("audio/") -> AUDIO
                mime.startsWith("font/") || mime.contains("font") -> FONT
                mime == "application/x-iso9660-image" -> DISK_IMAGE
                mime == "application/x-sqlite3" || mime == "application/vnd.sqlite3" -> DATABASE
                mime in setOf(
                    "application/json",
                    "text/html",
                    "text/css",
                    "text/xml",
                    "application/xml",
                    "application/javascript",
                    "text/javascript",
                    "text/x-python",
                    "text/x-java-source",
                    "application/x-sh",
                ) -> CODE
                mime.startsWith("text/") -> TEXT
                else -> UNKNOWN
            }
        }

        fun fromNameAndMime(
            fileName: String,
            isDirectory: Boolean,
            mimeType: String? = null,
        ): FileCategory {
            if (isDirectory) return FOLDER
            val ext = extractCompoundExtension(fileName)
            val byExt = fromExtension(ext, isDirectory = false)
            if (byExt != UNKNOWN) return byExt
            return fromMimeType(mimeType)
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
    val displayMode: ExplorerDisplayMode = ExplorerDisplayMode.DUAL_PANE,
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
    val isAccessible: Boolean = true,
    val isReadOnly: Boolean = false,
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
    val firstInstallTime: Long = 0L,
    val isLaunchable: Boolean = true,
) {
    val isSplitApp: Boolean get() = splitSourceDirs.isNotEmpty()
    val apkComponentCount: Int get() = 1 + splitSourceDirs.size
}

data class SavedApkItem(
    val fileItem: FileItem,
    val appName: String,
    val packageName: String,
    val versionName: String,
    val isSplitArchive: Boolean = false,
    val splitPartCount: Int = 1,
)

data class ApkExportProgress(
    val currentAppName: String,
    val currentIndex: Int,
    val totalApps: Int,
    val bytesCopied: Long,
    val totalBytes: Long,
    val isSplitArchive: Boolean,
    val destinationDir: String,
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesCopied.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class ApkExportResult(
    val exportedFiles: List<FileItem>,
    val destinationDir: String,
    val failedApps: List<String> = emptyList(),
    val wasCancelled: Boolean = false,
) {
    val hasSplitArchives: Boolean get() = exportedFiles.any {
        it.extension.lowercase() in setOf("apks", "xapk", "apkm")
    }
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val showHiddenFiles: Boolean = false,
    val confirmBeforeDelete: Boolean = true,
    val startInDualPane: Boolean = true,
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
