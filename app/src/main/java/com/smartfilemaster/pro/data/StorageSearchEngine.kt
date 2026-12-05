package com.smartfilemaster.pro.data

import android.content.Context
import android.provider.MediaStore
import com.smartfilemaster.pro.model.FileCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.util.Locale

enum class SearchType { ALL, FOLDERS, IMAGES, VIDEO, AUDIO, DOCUMENTS, ARCHIVES, APK }

enum class SearchSize(val minBytes: Long) { ANY(0L), OVER_1MB(1L shl 20), OVER_10MB(10L shl 20), OVER_100MB(100L shl 20), OVER_1GB(1L shl 30) }

enum class SearchDate(val maxAgeMillis: Long) {
    ANY(0L),
    DAY(24L * 3600_000L),
    WEEK(7L * 24 * 3600_000L),
    MONTH(30L * 24 * 3600_000L),
    YEAR(365L * 24 * 3600_000L),
}

data class SearchFilters(
    val type: SearchType = SearchType.ALL,
    val size: SearchSize = SearchSize.ANY,
    val date: SearchDate = SearchDate.ANY,
    val includeHidden: Boolean = false,
)

data class SearchHit(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val modified: Long,
)

sealed class SearchEvent {
    data class Hits(val hits: List<SearchHit>) : SearchEvent()
    data class Progress(val scannedFolders: Int, val phase: Phase) : SearchEvent()
    data class Done(val scannedFolders: Int, val limitReached: Boolean) : SearchEvent()

    enum class Phase { INDEX, WALK }
}

/**
 * Storage-wide name search. Phase 1 asks the MediaStore index (near-instant); phase 2 walks the
 * shared-storage tree to find files the index does not cover (e.g. folders with .nomedia).
 * Results are streamed in small batches and the flow stops as soon as the collector is cancelled.
 */
class StorageSearchEngine(private val context: Context) {

    companion object {
        const val MAX_RESULTS = 5000
        private val SKIPPED_DIRS = setOf("android/data", "android/obb")

        internal fun buildMatcher(query: String): (String) -> Boolean {
            val q = query.trim().lowercase(Locale.ROOT)
            if (q.isEmpty()) return { true }
            if (q.contains('*') || q.contains('?')) {
                val regex = Regex(
                    q.split('*').joinToString(".*") { part -> part.split('?').joinToString(".") { Regex.escape(it) } },
                    RegexOption.IGNORE_CASE,
                )
                return { name -> regex.matches(name) }
            }
            val terms = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
            return { name -> val lower = name.lowercase(Locale.ROOT); terms.all { lower.contains(it) } }
        }

        internal fun matchesFilters(hit: SearchHit, filters: SearchFilters, now: Long): Boolean {
            if (filters.size != SearchSize.ANY && (hit.isDirectory || hit.size < filters.size.minBytes)) return false
            if (filters.date != SearchDate.ANY && hit.modified < now - filters.date.maxAgeMillis) return false
            if (filters.type == SearchType.ALL) return true
            if (filters.type == SearchType.FOLDERS) return hit.isDirectory
            if (hit.isDirectory) return false
            val category = FileCategory.fromExtension(FileCategory.extractCompoundExtension(hit.name), false)
            return when (filters.type) {
                SearchType.IMAGES -> category == FileCategory.IMAGE
                SearchType.VIDEO -> category == FileCategory.VIDEO
                SearchType.AUDIO -> category == FileCategory.AUDIO
                SearchType.DOCUMENTS -> category in setOf(
                    FileCategory.PDF, FileCategory.DOC, FileCategory.XLS, FileCategory.PPT, FileCategory.TEXT, FileCategory.EBOOK,
                )
                SearchType.ARCHIVES -> category == FileCategory.ZIP
                SearchType.APK -> category == FileCategory.APK
                else -> true
            }
        }
    }

    fun search(roots: List<File>, query: String, filters: SearchFilters): Flow<SearchEvent> = flow {
        val matcher = buildMatcher(query)
        val now = System.currentTimeMillis()
        val seen = HashSet<String>()
        val batch = ArrayList<SearchHit>()
        var lastEmit = System.currentTimeMillis()
        var total = 0
        var scanned = 0
        val rootPaths = roots.map { it.absolutePath.trimEnd('/') }

        suspend fun offer(hit: SearchHit): Boolean {
            if (total >= MAX_RESULTS) return false
            if (!seen.add(hit.path)) return true
            if (!filters.includeHidden && isHiddenPath(hit.path, rootPaths)) return true
            if (!matchesFilters(hit, filters, now)) return true
            batch.add(hit)
            total++
            val t = System.currentTimeMillis()
            if (batch.size >= 40 || t - lastEmit > 150) {
                emit(SearchEvent.Hits(ArrayList(batch)))
                batch.clear()
                lastEmit = t
            }
            return total < MAX_RESULTS
        }

        // Phase 1: MediaStore index
        emit(SearchEvent.Progress(0, SearchEvent.Phase.INDEX))
        if (query.isNotBlank()) {
            runCatching { queryIndex(query) }.getOrDefault(emptyList()).forEach { hit ->
                currentCoroutineContext().ensureActive()
                if (rootPaths.any { hit.path.startsWith("$it/") } && matcher(hit.name)) {
                    if (File(hit.path).exists()) offer(hit)
                }
            }
        }
        if (batch.isNotEmpty()) { emit(SearchEvent.Hits(ArrayList(batch))); batch.clear() }

        // Phase 2: filesystem walk
        val queue = ArrayDeque<File>()
        roots.forEach { queue.add(it) }
        var limitReached = total >= MAX_RESULTS
        while (queue.isNotEmpty() && !limitReached) {
            currentCoroutineContext().ensureActive()
            val dir = queue.removeFirst()
            val children = dir.listFiles() ?: continue
            scanned++
            if (scanned % 50 == 0) emit(SearchEvent.Progress(scanned, SearchEvent.Phase.WALK))
            for (child in children) {
                val name = child.name
                val isDir = child.isDirectory
                if (isDir) {
                    if (!filters.includeHidden && name.startsWith(".")) continue
                    if (isSkippedDir(child, rootPaths)) continue
                    queue.add(child)
                }
                if (matcher(name)) {
                    val hit = SearchHit(child.absolutePath, name, isDir, if (isDir) 0L else child.length(), child.lastModified())
                    if (!offer(hit)) { limitReached = true; break }
                }
            }
        }
        if (batch.isNotEmpty()) emit(SearchEvent.Hits(ArrayList(batch)))
        emit(SearchEvent.Done(scanned, limitReached))
    }.flowOn(Dispatchers.IO)

    private fun isSkippedDir(dir: File, rootPaths: List<String>): Boolean {
        val path = dir.absolutePath
        val root = rootPaths.firstOrNull { path.startsWith("$it/") } ?: return false
        return path.substring(root.length + 1).lowercase(Locale.ROOT) in SKIPPED_DIRS
    }

    private fun isHiddenPath(path: String, rootPaths: List<String>): Boolean {
        val root = rootPaths.firstOrNull { path.startsWith("$it/") } ?: return false
        return path.substring(root.length + 1).split('/').any { it.startsWith(".") }
    }

    private fun queryIndex(query: String): List<SearchHit> {
        val terms = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val first = terms.maxByOrNull { it.length }?.replace("*", "")?.replace("?", "")?.takeIf { it.isNotEmpty() }
        val uri = MediaStore.Files.getContentUri("external")
        @Suppress("DEPRECATION")
        val projection = arrayOf(
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MIME_TYPE,
        )
        val selection = if (first != null) "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\'" else null
        val args = first?.let { arrayOf("%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%") }
        val hits = ArrayList<SearchHit>()
        context.contentResolver.query(uri, projection, selection, args, null)?.use { c ->
            val iData = c.getColumnIndexOrThrow(projection[0])
            val iName = c.getColumnIndexOrThrow(projection[1])
            val iSize = c.getColumnIndexOrThrow(projection[2])
            val iDate = c.getColumnIndexOrThrow(projection[3])
            val iMime = c.getColumnIndexOrThrow(projection[4])
            while (c.moveToNext() && hits.size < MAX_RESULTS * 2) {
                val path = c.getString(iData) ?: continue
                val name = c.getString(iName) ?: path.substringAfterLast('/')
                val file = File(path)
                val isDir = c.isNull(iMime) && file.isDirectory
                hits.add(SearchHit(path, name, isDir, if (c.isNull(iSize)) 0L else c.getLong(iSize), c.getLong(iDate) * 1000L))
            }
        }
        return hits
    }
}
