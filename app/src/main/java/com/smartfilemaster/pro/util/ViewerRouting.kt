package com.smartfilemaster.pro.util

import android.content.Context
import com.smartfilemaster.pro.model.FileCategory
import com.smartfilemaster.pro.model.FileItem
import java.io.File

import java.util.Locale

enum class FileOpenTarget {
    DIRECTORY,
    ARCHIVE,
    IMAGE,
    VIDEO,
    AUDIO,
    PDF,
    TEXT,
    DOCX,
    XLSX,
    EXTERNAL,
}

object ViewerRouting {

    fun resolveFileOpenTarget(item: FileItem): FileOpenTarget {
        if (item.isDirectory || item.category == FileCategory.FOLDER) {
            return FileOpenTarget.DIRECTORY
        }
        val ext = item.extension
            .ifBlank { item.name.substringAfterLast('.', "") }
            .lowercase(Locale.ROOT)
        when (ext) {
            "docx" -> return FileOpenTarget.DOCX
            "xlsx", "xlsm" -> return FileOpenTarget.XLSX
            "csv", "tsv" -> return FileOpenTarget.TEXT
        }
        return when (item.category) {
            FileCategory.ZIP -> if (com.smartfilemaster.pro.data.ArchiveManager.isArchiveFileName(item.name)) {
                FileOpenTarget.ARCHIVE
            } else {
                FileOpenTarget.EXTERNAL
            }
            FileCategory.IMAGE -> FileOpenTarget.IMAGE
            FileCategory.VIDEO -> FileOpenTarget.VIDEO
            FileCategory.AUDIO -> FileOpenTarget.AUDIO
            FileCategory.PDF -> FileOpenTarget.PDF
            FileCategory.TEXT, FileCategory.CODE -> FileOpenTarget.TEXT
            FileCategory.DOC,
            FileCategory.XLS,
            FileCategory.PPT,
            FileCategory.EBOOK,
            FileCategory.PSD,
            FileCategory.AI,
            FileCategory.APK,
            FileCategory.FONT,
            FileCategory.DISK_IMAGE,
            FileCategory.DATABASE,
            FileCategory.EXECUTABLE,
            FileCategory.SHORTCUT,
            FileCategory.UNKNOWN -> FileOpenTarget.EXTERNAL
            FileCategory.FOLDER -> FileOpenTarget.DIRECTORY
        }
    }
}

class PlaybackResumeStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun fileSignatureKey(prefix: String, file: File): String =
        "$prefix:${file.absolutePath}:${file.lastModified()}:${file.length()}"

    fun getVideoPositionMs(file: File): Int {
        if (!file.exists()) return 0
        return prefs.getInt(fileSignatureKey("vid", file), 0).coerceAtLeast(0)
    }

    fun saveVideoPositionMs(file: File, positionMs: Int, durationMs: Int) {
        if (!file.exists() || durationMs <= 0) return
        val key = fileSignatureKey("vid", file)
        // Clear resume position if at start (<3s) or practically finished (within 5s of end)
        if (positionMs < 3_000 || (durationMs - positionMs) < 5_000) {
            prefs.edit().remove(key).apply()
        } else {
            prefs.edit().putInt(key, positionMs).apply()
        }
    }

    fun getPdfPage(file: File): Int {
        if (!file.exists()) return 0
        return prefs.getInt(fileSignatureKey("pdf", file), 0).coerceAtLeast(0)
    }

    fun savePdfPage(file: File, pageIndex: Int) {
        if (!file.exists() || pageIndex < 0) return
        prefs.edit().putInt(fileSignatureKey("pdf", file), pageIndex).apply()
    }

    companion object {
        private const val PREFS_NAME = "viewer_resume_store"
    }
}
