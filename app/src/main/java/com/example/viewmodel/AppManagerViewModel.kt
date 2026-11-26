package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppManagerRepository
import com.example.data.FileRepository
import com.example.model.InstalledAppInfo
import com.example.model.SavedApkItem
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class AppSortOption(val labelAr: String) {
    NAME("الاسم"),
    SIZE("الحجم"),
    UPDATED("آخر تحديث"),
}

class AppManagerViewModel(application: Application) : AndroidViewModel(application) {

    private val fileRepository = FileRepository(application)
    private val appRepository = AppManagerRepository(application, fileRepository)

    private val _userApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val userApps: StateFlow<List<InstalledAppInfo>> = _userApps.asStateFlow()

    private val _systemApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val systemApps: StateFlow<List<InstalledAppInfo>> = _systemApps.asStateFlow()

    private val _savedApks = MutableStateFlow<List<SavedApkItem>>(emptyList())
    val savedApks: StateFlow<List<SavedApkItem>> = _savedApks.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _selectedTab = MutableStateFlow(0)
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _sortOption = MutableStateFlow(AppSortOption.NAME)
    val sortOption: StateFlow<AppSortOption> = _sortOption.asStateFlow()

    private val _selectedPackages = MutableStateFlow<Set<String>>(emptySet())
    val selectedPackages: StateFlow<Set<String>> = _selectedPackages.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    init {
        loadAppsAndApks()
    }

    fun loadAppsAndApks() {
        viewModelScope.launch {
            _isLoading.value = true
            val (users, system) = appRepository.loadInstalledApps()
            val apks = appRepository.scanSavedApks()
            _userApps.value = users
            _systemApps.value = system
            _savedApks.value = apks
            _isLoading.value = false
        }
    }

    fun setTab(tab: Int) {
        _selectedTab.value = tab
        _selectedPackages.value = emptySet()
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setSortOption(option: AppSortOption) {
        _sortOption.value = option
    }

    fun togglePackageSelection(pkg: String) {
        val current = _selectedPackages.value.toMutableSet()
        if (!current.add(pkg)) current.remove(pkg)
        _selectedPackages.value = current
    }

    fun clearSelection() {
        _selectedPackages.value = emptySet()
    }

    fun exportApk(app: InstalledAppInfo, onExported: (String) -> Unit = {}) {
        viewModelScope.launch {
            appRepository.exportApk(app)
                .onSuccess { file ->
                    _messages.tryEmit("تم تصدير APK: ${file.name}")
                    onExported(file.absolutePath)
                    _savedApks.value = appRepository.scanSavedApks()
                }
                .onFailure {
                    _messages.tryEmit(it.message ?: "فشل تصدير ملف APK")
                }
        }
    }

    fun exportSelectedApks(onExportedPaths: (List<String>) -> Unit = {}) {
        val selected = _selectedPackages.value
        if (selected.isEmpty()) return
        val allApps = _userApps.value + _systemApps.value
        val targets = allApps.filter { selected.contains(it.packageName) }
        viewModelScope.launch {
            val exportedPaths = mutableListOf<String>()
            for (app in targets) {
                appRepository.exportApk(app).onSuccess { exportedFile ->
                    exportedPaths.add(exportedFile.absolutePath)
                }
            }
            _selectedPackages.value = emptySet()
            _messages.tryEmit("تم تصدير ${exportedPaths.size} ملف APK إلى مجلد ExportedAPKs")
            if (exportedPaths.isNotEmpty()) {
                onExportedPaths(exportedPaths)
            }
            _savedApks.value = appRepository.scanSavedApks()
        }
    }

    fun deleteSavedApk(path: String, onDeleted: (String) -> Unit = {}) {
        viewModelScope.launch {
            val result = fileRepository.deleteItems(listOf(path))
            if (result.status == com.example.model.OperationStatus.SUCCESS) {
                _messages.tryEmit("تم حذف ملف APK")
                onDeleted(path)
                _savedApks.value = appRepository.scanSavedApks()
            } else {
                _messages.tryEmit(result.summaryMessage.ifBlank { "تعذر حذف الملف" })
            }
        }
    }
}
