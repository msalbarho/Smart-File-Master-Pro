package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.FileRepository
import com.example.data.SettingsRepository
import com.example.model.FileItem
import com.example.model.StorageRoot
import com.example.model.TreeNodeItem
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

    private val _selectedPath = MutableStateFlow<String?>(null)
    val selectedPath: StateFlow<String?> = _selectedPath.asStateFlow()

    private val childrenCache = mutableMapOf<String, List<FileItem>>()
    private val expandedDirs = mutableSetOf<String>()

    init {
        refreshTree()
    }

    fun refreshTree() {
        viewModelScope.launch {
            val roots = fileRepository.getStorageRoots()
            _storageRoots.value = roots
            val showHidden = settingsRepository.settingsFlow.first().showHiddenFiles
            childrenCache.clear()

            if (_expandedRoots.value.isEmpty() && roots.isNotEmpty()) {
                _expandedRoots.value = roots.map { it.path }.toSet()
            }

            val updatedMap = mutableMapOf<String, List<TreeNodeItem>>()
            for (root in roots) {
                val topChildren = fileRepository.listDirectoryFoldersOnly(root.path, showHidden)
                childrenCache[root.path] = topChildren
                updatedMap[root.path] = buildVisibleList(root.path, depth = 0)
            }
            _nodesByRoot.value = updatedMap
        }
    }

    fun toggleRootExpand(rootPath: String) {
        val current = _expandedRoots.value.toMutableSet()
        if (!current.add(rootPath)) current.remove(rootPath)
        _expandedRoots.value = current
    }

    fun selectFolder(path: String) {
        _selectedPath.value = path
    }

    fun toggleFolderExpand(rootPath: String, folderPath: String) {
        _selectedPath.value = folderPath
        if (expandedDirs.contains(folderPath)) {
            expandedDirs.remove(folderPath)
            rebuildRoot(rootPath)
            return
        }
        viewModelScope.launch {
            val showHidden = settingsRepository.settingsFlow.first().showHiddenFiles
            if (!childrenCache.containsKey(folderPath)) {
                childrenCache[folderPath] = fileRepository.listDirectoryFoldersOnly(folderPath, showHidden)
            }
            expandedDirs.add(folderPath)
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
            val hasSub = if (cachedSub != null) cachedSub.isNotEmpty() else child.childCount > 0
            result.add(
                TreeNodeItem(
                    fileItem = child,
                    depth = depth,
                    isExpanded = isExp,
                    hasChildren = hasSub,
                )
            )
            if (isExp) {
                result.addAll(buildVisibleList(child.path, depth + 1))
            }
        }
        return result
    }
}
