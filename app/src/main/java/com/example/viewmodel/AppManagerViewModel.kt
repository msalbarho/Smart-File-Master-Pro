package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppManagerRepository
import com.example.data.FileRepository
import com.example.model.ApkExportProgress
import com.example.model.ApkExportResult
import com.example.model.FileItem
import com.example.model.InstalledAppInfo
import com.example.model.OperationStatus
import com.example.model.SavedApkItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

enum class AppSortOption(val labelAr: String) {
    NAME("الاسم"),
    SIZE("الحجم"),
    INSTALLED("تاريخ التثبيت"),
    UPDATED("آخر تحديث"),
}

enum class AppFilterTab(val index: Int) {
    USER(0),
    SYSTEM(1),
    ALL(2),
    SAVED_APKS(3),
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

    private val _selectedTab = MutableStateFlow(AppFilterTab.USER.index)
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _sortOption = MutableStateFlow(AppSortOption.NAME)
    val sortOption: StateFlow<AppSortOption> = _sortOption.asStateFlow()

    private val _selectedPackages = MutableStateFlow<Set<String>>(emptySet())
    val selectedPackages: StateFlow<Set<String>> = _selectedPackages.asStateFlow()

    private val _exportDirectoryPath = MutableStateFlow(appRepository.getDefaultExportDir().absolutePath)
    val exportDirectoryPath: StateFlow<String> = _exportDirectoryPath.asStateFlow()

    private val _exportProgress = MutableStateFlow<ApkExportProgress?>(null)
    val exportProgress: StateFlow<ApkExportProgress?> = _exportProgress.asStateFlow()

    private val _lastExportResult = MutableStateFlow<ApkExportResult?>(null)
    val lastExportResult: StateFlow<ApkExportResult?> = _lastExportResult.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var exportJob: Job? = null
    @Volatile
    private var exportCancelRequested = false

    init {
        loadAppsAndApks()
    }

    fun loadAppsAndApks() {
        viewModelScope.launch {
            _isLoading.value = true
            val (users, system) = appRepository.loadInstalledApps()
            val extraDir = File(_exportDirectoryPath.value)
            val apks = appRepository.scanSavedApks(listOf(extraDir))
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

    fun setExportDirectory(path: String): Boolean {
        val dir = File(path)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        if (!dir.exists() || !dir.isDirectory || !dir.canWrite()) {
            _messages.tryEmit("المجلد المحدد غير قابل للكتابة؛ تم الإبقاء على المسار الحالي")
            return false
        }
        _exportDirectoryPath.value = dir.absolutePath
        _messages.tryEmit("تم تعيين مجلد التصدير: ${dir.name}")
        viewModelScope.launch {
            _savedApks.value = appRepository.scanSavedApks(listOf(dir))
        }
        return true
    }

    fun resetDefaultExportDirectory() {
        val def = appRepository.getDefaultExportDir()
        _exportDirectoryPath.value = def.absolutePath
        viewModelScope.launch {
            _savedApks.value = appRepository.scanSavedApks(listOf(def))
        }
    }

    fun togglePackageSelection(pkg: String) {
        val current = _selectedPackages.value.toMutableSet()
        if (!current.add(pkg)) current.remove(pkg)
        _selectedPackages.value = current
    }

    fun clearSelection() {
        _selectedPackages.value = emptySet()
    }

    fun dismissExportResult() {
        _lastExportResult.value = null
    }

    fun cancelExport() {
        exportCancelRequested = true
        exportJob?.cancel()
    }

    fun exportApk(app: InstalledAppInfo, onExported: (String) -> Unit = {}) {
        exportAppsInternal(listOf(app)) { paths ->
            paths.firstOrNull()?.let(onExported)
        }
    }

    fun exportSelectedApks(onExportedPaths: (List<String>) -> Unit = {}) {
        val selected = _selectedPackages.value
        if (selected.isEmpty()) return
        val allApps = (_userApps.value + _systemApps.value).distinctBy { it.packageName }
        val targets = allApps.filter { selected.contains(it.packageName) }
        if (targets.isEmpty()) return
        _selectedPackages.value = emptySet()
        exportAppsInternal(targets, onExportedPaths)
    }

    private fun exportAppsInternal(
        targets: List<InstalledAppInfo>,
        onExportedPaths: (List<String>) -> Unit,
    ) {
        if (exportJob?.isActive == true) {
            _messages.tryEmit("توجد عملية تصدير جارية بالفعل")
            return
        }
        val destDir = File(_exportDirectoryPath.value)
        exportCancelRequested = false

        exportJob = viewModelScope.launch {
            val exportedItems = mutableListOf<FileItem>()
            val failedNames = mutableListOf<String>()
            var lastError: String? = null
            var cancelled = false

            try {
                targets.forEachIndexed { idx, app ->
                    if (exportCancelRequested) throw CancellationException("تم إلغاء التصدير")
                    _exportProgress.value = ApkExportProgress(
                        currentAppName = app.appName,
                        currentIndex = idx + 1,
                        totalApps = targets.size,
                        bytesCopied = 0L,
                        totalBytes = app.sizeBytes.coerceAtLeast(1L),
                        isSplitArchive = app.isSplitApp,
                        destinationDir = destDir.absolutePath,
                    )

                    val result = appRepository.exportApk(
                        app = app,
                        targetDir = destDir,
                        isCancelled = { exportCancelRequested },
                        onProgress = { copied, total ->
                            _exportProgress.value = ApkExportProgress(
                                currentAppName = app.appName,
                                currentIndex = idx + 1,
                                totalApps = targets.size,
                                bytesCopied = copied,
                                totalBytes = total,
                                isSplitArchive = app.isSplitApp,
                                destinationDir = destDir.absolutePath,
                            )
                        },
                    )
                    result.onSuccess { exportedFile ->
                        exportedItems.add(fileRepository.buildFileItem(exportedFile))
                    }.onFailure { err ->
                        failedNames.add(app.appName)
                        lastError = err.message
                    }
                }
            } catch (_: CancellationException) {
                cancelled = true
            } finally {
                _exportProgress.value = null
                exportCancelRequested = false
            }

            if (exportedItems.isNotEmpty()) {
                onExportedPaths(exportedItems.map { it.path })
                _savedApks.value = appRepository.scanSavedApks(listOf(destDir))
            }

            when {
                cancelled -> {
                    _messages.tryEmit("تم إلغاء عملية التصدير")
                    if (exportedItems.isNotEmpty()) {
                        _lastExportResult.value = ApkExportResult(
                            exportedFiles = exportedItems,
                            destinationDir = destDir.absolutePath,
                            failedApps = failedNames,
                            wasCancelled = true,
                        )
                    }
                }
                exportedItems.isNotEmpty() -> {
                    _lastExportResult.value = ApkExportResult(
                        exportedFiles = exportedItems,
                        destinationDir = destDir.absolutePath,
                        failedApps = failedNames,
                        wasCancelled = false,
                    )
                }
                else -> {
                    _messages.tryEmit(lastError ?: "فشل تصدير حزمة التطبيق")
                }
            }
        }
    }

    fun deleteSavedApk(path: String, onDeleted: (String) -> Unit = {}) {
        viewModelScope.launch {
            val result = fileRepository.deleteItems(listOf(path))
            if (result.status == OperationStatus.SUCCESS) {
                _messages.tryEmit("تم حذف الملف")
                onDeleted(path)
                _savedApks.value = appRepository.scanSavedApks(listOf(File(_exportDirectoryPath.value)))
            } else {
                _messages.tryEmit(result.summaryMessage.ifBlank { "تعذر حذف الملف" })
            }
        }
    }

    companion object {
        fun filterAndSortApps(
            userApps: List<InstalledAppInfo>,
            systemApps: List<InstalledAppInfo>,
            selectedTab: Int,
            searchQuery: String,
            sortOption: AppSortOption,
        ): List<InstalledAppInfo> {
            val base = when (selectedTab) {
                AppFilterTab.USER.index -> userApps
                AppFilterTab.SYSTEM.index -> systemApps
                AppFilterTab.ALL.index -> (userApps + systemApps).distinctBy { it.packageName }
                else -> emptyList()
            }
            val q = searchQuery.trim().lowercase(Locale.ROOT)
            val filtered = if (q.isEmpty()) base else {
                base.filter {
                    it.appName.lowercase(Locale.ROOT).contains(q) ||
                        it.packageName.lowercase(Locale.ROOT).contains(q)
                }
            }
            return when (sortOption) {
                AppSortOption.NAME -> filtered.sortedWith(
                    compareBy<InstalledAppInfo> { it.appName.lowercase(Locale.ROOT) }
                        .thenBy { it.packageName }
                )
                AppSortOption.SIZE -> filtered.sortedWith(
                    compareByDescending<InstalledAppInfo> { it.sizeBytes }
                        .thenBy { it.appName.lowercase(Locale.ROOT) }
                )
                AppSortOption.INSTALLED -> filtered.sortedWith(
                    compareByDescending<InstalledAppInfo> { it.firstInstallTime }
                        .thenBy { it.appName.lowercase(Locale.ROOT) }
                )
                AppSortOption.UPDATED -> filtered.sortedWith(
                    compareByDescending<InstalledAppInfo> { it.lastUpdateTime }
                        .thenBy { it.appName.lowercase(Locale.ROOT) }
                )
            }
        }
    }
}
