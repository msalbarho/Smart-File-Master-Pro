package com.smartfilemaster.pro.viewmodel

import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.StorageRoot
import java.io.File

internal object ExplorerStateHelpers {

    fun canonicalOrNormalized(file: File): String {
        return runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
            .trimEnd(File.separatorChar)
            .ifEmpty { File.separator }
    }

    fun isSameOrDescendantPath(ancestor: File, candidate: File): Boolean {
        val aCanon = canonicalOrNormalized(ancestor)
        val cCanon = canonicalOrNormalized(candidate)
        if (aCanon == cCanon) return true
        val prefix = if (aCanon == File.separator) File.separator else "$aCanon${File.separator}"
        return cCanon.startsWith(prefix)
    }

    fun findMatchingRoot(path: String, roots: List<StorageRoot>): StorageRoot? {
        if (roots.isEmpty()) return null
        val targetFile = File(path)
        return roots
            .filter { root -> root.isAccessible && isSameOrDescendantPath(File(root.path), targetFile) }
            .maxByOrNull { canonicalOrNormalized(File(it.path)).length }
    }

    fun isPathWithinAccessibleRoots(path: String, roots: List<StorageRoot>): Boolean {
        if (path.isBlank()) return false
        if (roots.isEmpty()) return true
        return findMatchingRoot(path, roots) != null
    }

    /**
     * Validates a persisted directory path against known storage roots and readability.
     * Walks up parent directories within the matching root if a leaf folder was removed,
     * falling back to [fallbackRoot] if nothing remains accessible.
     */
    fun resolveAccessibleRestorePath(
        savedPath: String,
        roots: List<StorageRoot>,
        fallbackRoot: StorageRoot,
    ): Pair<String, StorageRoot> {
        if (savedPath.isBlank()) {
            return fallbackRoot.path to fallbackRoot
        }
        val matchedRoot = findMatchingRoot(savedPath, roots) ?: return fallbackRoot.path to fallbackRoot
        val rootCanon = canonicalOrNormalized(File(matchedRoot.path))
        var cursor: File? = File(canonicalOrNormalized(File(savedPath)))
        while (cursor != null) {
            val cursorCanon = canonicalOrNormalized(cursor)
            if (cursor.exists() && cursor.isDirectory && cursor.canRead()) {
                return cursor.absolutePath to matchedRoot
            }
            if (cursorCanon == rootCanon) break
            val parent = cursor.parentFile ?: break
            if (!isSameOrDescendantPath(File(matchedRoot.path), parent)) break
            cursor = parent
        }
        return if (File(matchedRoot.path).let { it.exists() && it.isDirectory && it.canRead() }) {
            matchedRoot.path to matchedRoot
        } else {
            fallbackRoot.path to fallbackRoot
        }
    }

    fun findNearestAccessibleDirectory(
        path: String,
        roots: List<StorageRoot>,
        fallbackRoot: StorageRoot?,
    ): Pair<String, StorageRoot?> {
        val matchedRoot = findMatchingRoot(path, roots) ?: fallbackRoot
        var cursor: File? = File(path)
        while (cursor != null) {
            if (cursor.exists() && cursor.isDirectory && cursor.canRead()) {
                return cursor.absolutePath to (findMatchingRoot(cursor.absolutePath, roots) ?: matchedRoot)
            }
            if (matchedRoot != null && canonicalOrNormalized(cursor) == canonicalOrNormalized(File(matchedRoot.path))) {
                break
            }
            cursor = cursor.parentFile
        }
        return (matchedRoot?.path ?: fallbackRoot?.path ?: "") to matchedRoot
    }

    fun computeSelectedBytes(selectedPaths: Set<String>, items: List<FileItem>): Long {
        if (selectedPaths.isEmpty()) return 0L
        var total = 0L
        for (item in items) {
            if (!item.isDirectory && item.path in selectedPaths) {
                total += item.sizeBytes
            }
        }
        return total
    }

    /**
     * Reconciles a pane's selected paths against refreshed directory entries using stable paths
     * rather than list indices, dropping stale paths that no longer exist.
     */
    fun reconcileSelection(
        selectedPaths: Set<String>,
        items: List<FileItem>,
    ): Pair<Set<String>, Long> {
        if (selectedPaths.isEmpty()) return emptySet<String>() to 0L
        val validMap = HashMap<String, FileItem>(items.size)
        for (item in items) {
            validMap[item.path] = item
        }
        val kept = LinkedHashSet<String>()
        var bytes = 0L
        for (path in selectedPaths) {
            val item = validMap[path]
            if (item != null) {
                kept.add(path)
                if (!item.isDirectory) {
                    bytes += item.sizeBytes
                }
            }
        }
        return kept to bytes
    }

    fun invertSelectionPaths(
        selectedPaths: Set<String>,
        items: List<FileItem>,
    ): Pair<Set<String>, Long> {
        val next = LinkedHashSet<String>()
        var bytes = 0L
        for (item in items) {
            if (item.path !in selectedPaths) {
                next.add(item.path)
                if (!item.isDirectory) {
                    bytes += item.sizeBytes
                }
            }
        }
        return next to bytes
    }

    /**
     * Determines whether a pane showing [paneCurrentPath] should be refreshed given a set of
     * modified files/directories (e.g., destination dir, source items, created/deleted paths).
     */
    fun isPaneAffectedByPaths(paneCurrentPath: String, affectedPaths: Collection<String>): Boolean {
        if (paneCurrentPath.isBlank() || affectedPaths.isEmpty()) return false
        val paneFile = File(paneCurrentPath)
        val paneCanon = canonicalOrNormalized(paneFile)
        for (raw in affectedPaths) {
            if (raw.isBlank()) continue
            val affectedFile = File(raw)
            val affectedCanon = canonicalOrNormalized(affectedFile)
            val parentCanon = affectedFile.parentFile?.let { canonicalOrNormalized(it) }
            if (paneCanon == affectedCanon || paneCanon == parentCanon) {
                return true
            }
            // Pane is currently inside a directory that was affected (deleted/moved/merged)
            if (isSameOrDescendantPath(affectedFile, paneFile)) {
                return true
            }
        }
        return false
    }
}
