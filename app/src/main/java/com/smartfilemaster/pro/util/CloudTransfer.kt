package com.smartfilemaster.pro.util

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * "Open from cloud" / "Save to cloud" through the Storage Access Framework. Any installed
 * DocumentsProvider (Google Drive, OneDrive, Dropbox, SD card, ...) can be used; the app needs no
 * accounts, tokens, or extra permissions — the system picker grants access to the chosen documents only.
 */
object CloudTransfer {
    data class ImportResult(val copied: List<File>, val failed: Int)

    suspend fun importDocuments(context: Context, uris: List<Uri>, targetDir: File): ImportResult = withContext(Dispatchers.IO) {
        val copied = ArrayList<File>()
        var failed = 0
        for (uri in uris) {
            val ok = runCatching {
                val name = sanitize(displayName(context, uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "document")
                val target = uniqueFile(targetDir, name)
                val partial = File(targetDir, target.name + ".sfmpart")
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        partial.outputStream().use { input.copyTo(it, 256 * 1024) }
                    } ?: error("no stream")
                    if (!partial.renameTo(target)) error("rename failed")
                } finally {
                    if (partial.exists()) partial.delete()
                }
                copied.add(target)
            }.isSuccess
            if (!ok) failed++
        }
        ImportResult(copied, failed)
    }

    suspend fun exportFile(context: Context, source: File, target: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(target, "w")?.use { out ->
                source.inputStream().use { it.copyTo(out, 256 * 1024) }
            } ?: error("no stream")
        }.isSuccess
    }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    internal fun sanitize(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim().trimStart('.')
        return cleaned.ifBlank { "document" }.take(200)
    }

    internal fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "").let { if (it.isNotEmpty() && it != name) ".$it" else "" }
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "$base ($i)$ext"); i++
        }
        return candidate
    }
}
