package com.example.util

import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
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
        val ext = com.example.model.FileCategory.extractCompoundExtension(file.name)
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
        if (!file.exists() || !file.isFile) return null
        val authority = "${context.packageName}.fileprovider"
        return runCatching { FileProvider.getUriForFile(context, authority, file) }.getOrNull()
    }

    fun shareFiles(context: Context, files: List<File>): Boolean {
        val existingFiles = files.filter { it.exists() && it.isFile }
        if (existingFiles.isEmpty()) return false
        val uris = ArrayList(existingFiles.mapNotNull { getShareUri(context, it) })
        if (uris.isEmpty()) return false

        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = getMimeType(existingFiles.first())
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        return runCatching {
            val chooser = Intent.createChooser(intent, "مشاركة")
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            true
        }.getOrElse { false }
    }

    fun openFileExternally(context: Context, file: File): Boolean {
        return try {
            val uri = getShareUri(context, file) ?: return false
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, getMimeType(file))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "فتح بواسطة").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        } catch (_: Exception) {
            false
        }
    }
}
