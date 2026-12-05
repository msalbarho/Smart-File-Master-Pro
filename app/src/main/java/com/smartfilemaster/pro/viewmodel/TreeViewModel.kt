package com.smartfilemaster.pro.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smartfilemaster.pro.data.FileRepository
import com.smartfilemaster.pro.data.SettingsRepository
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.model.TreeNodeItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class TreeViewModel(application: Application) : AndroidViewModel(application) {

    private val fileRepository = FileRepository(application)
    private val settingsRepository = SettingsRepository(application)

    private val _storageRoots = MutableStateFlow<List<StorageRoot>>(emptyList())
    val storageRoots: StateFlow<List<StorageRoot>> = _storageRoots.asStateFlow()

    private val _nodesByRoot = MutableStateFlow<Map<String, List<TreeNodeItem>>>(emptyMap())
    val nodesByRoot: StateFlow<Map<String, List<TreeNodeItem>>> = _nodesByRoot.asStateFlow()

    private val _expandedRoots = MutableStateFlow<Set<String>>(emptySet())
    val expandedRoots: StateFlow<Set<String>> = _expandedRoots.asStateFlow()

    private val childrenCache = mutableMapOf<String, List<FileItem>>()
    private val expandedDirs = mutableSetOf<String>()
    private val folderLoads = mutableMapOf<String, Job>()
    private var refreshJob: Job? = null
    private var visibleFolder: String? = null

    init {
        refreshTree()
    }

    fun refreshTree() {
        refreshJob?.cancel()
        folderLoads.values.forEach { it.cancel() }
        folderLoads.clear()
        refreshJob = viewModelScope.launch {
            val roots = fileRepository.getStorageRoots()
            _storageRoots.value = roots
            childrenCache.clear()
            _nodesByRoot.value = emptyMap()
            // Expanded nodes load on demand. Reopen the selected folder's ancestors on refresh.
            expandedDirs.clear()
            _expandedRoots.value = _expandedRoots.value.intersect(roots.map { it.path }.toSet())
            val hidden = settingsRepository.settingsFlow.first().showHiddenFiles
            for (root in roots.filter { it.isAccessible && it.path in _expandedRoots.value }) {
                childrenCache[root.path] = fileRepository.listDirectoryFoldersOnly(root.path, hidden)
                rebuildRoot(root.path)
            }
            revealFolder(visibleFolder)
        }
    }

    fun toggleRootExpand(rootPath: String) {
        if (rootPath in _expandedRoots.value) {
            _expandedRoots.value -= rootPath
            folderLoads.remove(rootPath)?.cancel()
        } else if (_storageRoots.value.any { it.path == rootPath && it.isAccessible }) {
            _expandedRoots.value += rootPath
            loadChildren(rootPath, rootPath)
        }
    }

    fun revealFolder(path: String?) {
        if (visibleFolder != path) folderLoads.remove("reveal")?.cancel()
        visibleFolder = path
        if (path.isNullOrBlank()) return
        val root = ExplorerStateHelpers.findMatchingRoot(path, _storageRoots.value.filter { it.isAccessible })
            ?: return
        val rootFile = java.io.File(root.path)
        val ancestors = if (path == root.path) emptyList() else
            generateSequence(java.io.File(path).parentFile) { it.parentFile }
                .takeWhile { it != rootFile && ExplorerStateHelpers.isSameOrDescendantPath(rootFile, it) }
                .map { it.absolutePath }.toList().asReversed()
        _expandedRoots.value += root.path
        folderLoads.remove("reveal")?.cancel()
        folderLoads["reveal"] = viewModelScope.launch {
            val hidden = settingsRepository.settingsFlow.first().showHiddenFiles
            for (parent in listOf(root.path) + ancestors) {
                if (parent !in childrenCache) {
                    childrenCache[parent] = fileRepository.listDirectoryFoldersOnly(parent, hidden)
                }
                if (parent != root.path) expandedDirs.add(parent)
            }
            rebuildRoot(root.path)
        }
    }

    fun toggleFolderExpand(rootPath: String, folderPath: String) {
        if (expandedDirs.remove(folderPath)) {
            folderLoads.remove(folderPath)?.cancel()
        } else {
            expandedDirs.add(folderPath)
            loadChildren(rootPath, folderPath)
        }
        rebuildRoot(rootPath)
    }

    private fun loadChildren(rootPath: String, path: String) {
        if (path in childrenCache) return
        folderLoads[path]?.cancel()
        folderLoads[path] = viewModelScope.launch {
            val hidden = settingsRepository.settingsFlow.first().showHiddenFiles
            childrenCache[path] = fileRepository.listDirectoryFoldersOnly(path, hidden)
            rebuildRoot(rootPath)
        }
    }

    private fun rebuildRoot(rootPath: String) {
        val map = _nodesByRoot.value.toMutableMap()
        map[rootPath] = buildVisibleList(rootPath, depth = 0)
        _nodesByRoot.value = map
    }

    private fun buildVisibleList(parentPath: String, depth: Int): List<TreeNodeItem> {
        val children = childrenCache[parentPath].orEmpty()
        val result = mutableListOf<TreeNodeItem>()
        for (child in children) {
            val isExp = expandedDirs.contains(child.path)
            val cachedSub = childrenCache[child.path]
            val hasSub = if (cachedSub != null) cachedSub.isNotEmpty() else child.isReadable
            result.add(
                TreeNodeItem(
                    fileItem = child,
                    depth = depth,
                    isExpanded = isExp,
                    hasChildren = hasSub,
                    isLoading = isExp && cachedSub == null,
                )
            )
            if (isExp) {
                result.addAll(buildVisibleList(child.path, depth + 1))
            }
        }
        return result
    }
}
