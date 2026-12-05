package com.smartfilemaster.pro.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.system.Os
import android.system.OsConstants
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.smartfilemaster.pro.data.RecycleBinManager
import java.io.File
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

object FileFormatters {

    private val dateFormatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
        val value = bytes / 1024.0.pow(digitGroups.toDouble())
        return if (digitGroups == 0) {
            String.format(Locale.US, "%d B", bytes)
        } else {
            String.format(Locale.US, "%.1f %s", value, units[digitGroups])
        }
    }

    fun formatDate(millis: Long): String {
        if (millis <= 0L) return "—"
        return synchronized(dateFormatter) {
            dateFormatter.format(Date(millis))
        }
    }

    fun formatItemCount(count: Int): String {
        return when {
            count == 0 -> "فارغ"
            count == 1 -> "عنصر واحد"
            count == 2 -> "عنصران"
            count in 3..10 -> "$count عناصر"
            else -> "$count عنصراً"
        }
    }

    fun formatDuration(millis: Long): String {
        val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun getMimeType(file: File): String {
        if (file.isDirectory) return "resource/folder"
        val ext = com.smartfilemaster.pro.model.FileCategory.extractCompoundExtension(file.name)
        if (ext.isEmpty()) return "*/*"
        return when (ext) {
            "apk" -> "application/vnd.android.package-archive"
            "apks", "xapk", "apkm", "aab", "zip" -> "application/zip"
            "rar" -> "application/vnd.rar"
            "7z" -> "application/x-7z-compressed"
            "tar" -> "application/x-tar"
            "gz", "tar.gz", "tgz" -> "application/gzip"
            "bz2", "tar.bz2", "tbz2" -> "application/x-bzip2"
            "xz", "tar.xz", "txz" -> "application/x-xz"
            "pdf" -> "application/pdf"
            "epub" -> "application/epub+zip"
            "csv" -> "text/csv"
            "tsv" -> "text/tab-separated-values"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "txt", "md", "markdown", "log", "ini", "cfg", "conf", "properties", "toml" -> "text/plain"
            "json", "jsonc" -> "application/json"
            "xml", "xhtml" -> "text/xml"
            "yaml", "yml" -> "text/yaml"
            "html", "htm" -> "text/html"
            "css", "scss", "sass", "less" -> "text/css"
            "js", "mjs", "cjs", "ts" -> "text/javascript"
            "kt", "kts", "java", "py", "c", "cpp", "h", "hpp", "cs", "go", "rs", "swift", "dart", "sh", "sql" -> "text/plain"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "heic" -> "image/heic"
            "heif" -> "image/heif"
            "svg" -> "image/svg+xml"
            "bmp" -> "image/bmp"
            "tiff", "tif" -> "image/tiff"
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "avi" -> "video/x-msvideo"
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "mpeg", "mpg" -> "video/mpeg"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "aac" -> "audio/aac"
            "flac" -> "audio/flac"
            "ogg", "oga" -> "audio/ogg"
            "m4a" -> "audio/mp4"
            "opus" -> "audio/opus"
            "wma" -> "audio/x-ms-wma"
            "ttf" -> "font/ttf"
            "otf" -> "font/otf"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            "iso" -> "application/x-iso9660-image"
            "db", "sqlite", "sqlite3" -> "application/x-sqlite3"
            else -> runCatching { MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) }.getOrNull() ?: "*/*"
        }
    }

    fun getShareUri(context: Context, file: File): android.net.Uri? {
        if (isSymbolicLink(file)) return null
        val canonical = runCatching { file.canonicalFile }.getOrNull() ?: return null
        if (isSymbolicLink(canonical)) return null
        if (!canonical.exists() || !canonical.isFile) return null
        if (!isPathShareSafe(context, file, canonical)) return null

        val authority = "${context.packageName}.fileprovider"
        return runCatching { FileProvider.getUriForFile(context, authority, canonical) }.getOrNull()
    }

    private fun isPathShareSafe(context: Context, rawFile: File, canonicalFile: File): Boolean {
        val rawPath = rawFile.absolutePath.replace('\\', '/')
        val canonPath = canonicalFile.absolutePath.replace('\\', '/')

        if (RecycleBinManager.isInsideTrash(rawPath) || RecycleBinManager.isInsideTrash(canonPath)) {
            return false
        }

        val fileName = canonicalFile.name
        if (fileName.startsWith(".sfm_") || fileName == ".metadata") {
            return false
        }

        val protectedRoots = buildList {
            add(File(context.filesDir, "sfm_journal"))
            add(File(context.filesDir, "sfm_doc_drafts"))
            add(File(context.filesDir, "datastore"))
            context.dataDir?.let { dataDir ->
                add(File(dataDir, "shared_prefs"))
                add(File(dataDir, "databases"))
                add(File(dataDir, "lib"))
            }
            add(context.codeCacheDir)
            add(context.noBackupFilesDir)
        }.mapNotNull { root ->
            runCatching { root.canonicalPath.replace('\\', '/').trimEnd('/') }.getOrNull()
        }

        val normCanon = canonPath.trimEnd('/')
        if (protectedRoots.any { normCanon == it || normCanon.startsWith("$it/") }) {
            return false
        }

        // Reject symlink directory escapes along the path inside app-private or external storage directories
        val safeBasePaths = listOfNotNull(
            context.filesDir,
            context.cacheDir,
            context.getExternalFilesDir(null),
            context.externalCacheDir,
            context.dataDir,
        ).flatMap { root ->
            listOfNotNull(
                runCatching { root.absolutePath.replace('\\', '/').trimEnd('/') }.getOrNull(),
                runCatching { root.canonicalPath.replace('\\', '/').trimEnd('/') }.getOrNull(),
            )
        }.toSet()

        var cursor: File? = rawFile.parentFile
        while (cursor != null) {
            val cursorNorm = cursor.absolutePath.replace('\\', '/').trimEnd('/')
            if (cursorNorm in safeBasePaths) break
            if (isSymbolicLink(cursor)) {
                // Allow OS legacy /sdcard -> /storage/emulated/0 root alias only when above actual file dir
                val cursorCanon = runCatching { cursor.canonicalPath.replace('\\', '/') }.getOrNull()
                if (cursorNorm != "/sdcard" && cursorCanon != "/storage/emulated/0") {
                    return false
                }
            }
            cursor = cursor.parentFile
        }

        return true
    }

    private fun isSymbolicLink(file: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O || Build.VERSION.SDK_INT == 0) {
            if (runCatching { Files.isSymbolicLink(file.toPath()) }.getOrDefault(false)) {
                return true
            }
        }
        return runCatching {
            val st = Os.lstat(file.path)
            (st.st_mode and OsConstants.S_IFMT) == OsConstants.S_IFLNK
        }.getOrDefault(false)
    }

    fun shareFiles(context: Context, files: List<File>): Boolean {
        val existingFiles = files.filter { it.exists() && it.isFile }
        if (existingFiles.isEmpty()) return false
        val shareable = existingFiles.mapNotNull { file ->
            getShareUri(context, file)?.let { uri -> file to uri }
        }
        if (shareable.isEmpty()) return false

        val intent = if (shareable.size == 1) {
            val (file, uri) = shareable.single()
            Intent(Intent.ACTION_SEND).apply {
                type = getMimeType(file)
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(shareable.map { it.second }))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        return runCatching {
            val chooser = Intent.createChooser(intent, AppLanguage.localizedContext(context).getString(com.smartfilemaster.pro.R.string.action_share))
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            true
        }.getOrElse { false }
    }

    const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    private val SYSTEM_INSTALLER_PACKAGES = listOf(
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.samsung.android.packageinstaller",
    )

    /** Plain .apk files go to the system installer; split archives (.apks/.xapk/.apkm) use [com.smartfilemaster.pro.install.SplitApkInstaller]. */
    fun isInstallableApk(file: File): Boolean = file.extension.equals("apk", ignoreCase = true)

    fun canInstallPackages(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun unknownSourcesSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    private fun buildInstallIntent(uri: Uri): Intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, APK_MIME_TYPE)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun resolveSystemInstaller(context: Context, intent: Intent): ResolveInfo? {
        val pm = context.packageManager
        val matches = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            }
        }.getOrDefault(emptyList())
        val systemMatches = matches.filter { info ->
            val appInfo = info.activityInfo?.applicationInfo ?: return@filter false
            info.activityInfo.packageName != context.packageName &&
                (appInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
        }
        return SYSTEM_INSTALLER_PACKAGES.firstNotNullOfOrNull { pkg ->
            systemMatches.firstOrNull { it.activityInfo.packageName == pkg }
        } ?: systemMatches.firstOrNull { it.activityInfo.packageName.contains("packageinstaller", ignoreCase = true) }
            ?: systemMatches.singleOrNull()
    }

    /**
     * Opens the Android system package installer for a plain .apk file, without a chooser.
     * Callers should check [canInstallPackages] first and send the user to
     * [unknownSourcesSettingsIntent] when installs from this app are not allowed yet.
     */
    fun installApk(context: Context, file: File): Boolean {
        if (!file.isFile) return false
        val uri = getShareUri(context, file) ?: return false
        val intent = buildInstallIntent(uri)
        resolveSystemInstaller(context, intent)?.activityInfo?.let { info ->
            intent.setClassName(info.packageName, info.name)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            runCatching { context.startActivity(buildInstallIntent(uri)); true }.getOrDefault(false)
        } catch (_: SecurityException) {
            runCatching { context.startActivity(buildInstallIntent(uri)); true }.getOrDefault(false)
        }
    }

    fun openFileExternally(context: Context, file: File): Boolean {
        if (com.smartfilemaster.pro.install.SplitApkInstaller.isSplitArchive(file)) {
            if (!canInstallPackages(context)) {
                return runCatching {
                    context.startActivity(unknownSourcesSettingsIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
            }
            com.smartfilemaster.pro.install.SplitApkInstaller.install(context, file)
            return true
        }
        if (isInstallableApk(file)) {
            if (!canInstallPackages(context)) {
                return runCatching {
                    context.startActivity(unknownSourcesSettingsIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
            }
            return installApk(context, file)
        }
        return try {
            val uri = getShareUri(context, file) ?: return false
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, getMimeType(file))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooserTitle = AppLanguage.localizedContext(context).getString(com.smartfilemaster.pro.R.string.action_open_with)
            context.startActivity(Intent.createChooser(intent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        } catch (_: Exception) {
            false
        }
    }
}
