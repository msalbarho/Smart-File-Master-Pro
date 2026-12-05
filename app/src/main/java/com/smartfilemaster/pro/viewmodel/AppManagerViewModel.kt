package com.smartfilemaster.pro.viewmodel

import androidx.annotation.StringRes
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.util.AppLanguage

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smartfilemaster.pro.data.AppManagerRepository
import com.smartfilemaster.pro.data.FileRepository
import com.smartfilemaster.pro.model.ApkExportProgress
import com.smartfilemaster.pro.model.ApkExportResult
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.InstalledAppInfo
import com.smartfilemaster.pro.model.OperationStatus
import com.smartfilemaster.pro.model.SavedApkItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

internal const val SAVED_APKS_TAB = 3

class AppManagerViewModel(application: Application) : AndroidViewModel(application) {
    private fun appString(@StringRes id: Int, vararg args: Any): String =
        AppLanguage.localizedContext(getApplication()).getString(id, *args)


    private val fileRepository = FileRepository(application)
    private val appRepository = AppManagerRepository(application, fileRepository)

    private val _userApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val userApps: StateFlow<List<InstalledAppInfo>> = _userApps.asStateFlow()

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

    private val _exportDirectoryPath = MutableStateFlow(appRepository.getDefaultExportDir().absolutePath)
    val exportDirectoryPath: StateFlow<String> = _exportDirectoryPath.asStateFlow()

    private val _exportProgress = MutableStateFlow<ApkExportProgress?>(null)
    val exportProgress: StateFlow<ApkExportProgress?> = _exportProgress.asStateFlow()

    private val _lastExportResult = MutableStateFlow<ApkExportResult?>(null)
    val lastExportResult: StateFlow<ApkExportResult?> = _lastExportResult.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var loadJob: Job? = null
    private var exportJob: Job? = null
    @Volatile
    private var exportCancelRequested = false

    init {
        loadAppsAndApks()
    }

    fun loadAppsAndApks() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _isLoading.value = true
            val users = appRepository.loadUserApps()
            val extraDir = File(_exportDirectoryPath.value)
            val apks = appRepository.scanSavedApks(listOf(extraDir))
            _userApps.value = users
            _savedApks.value = apks
            _isLoading.value = false
        }
    }

    fun setTab(tab: Int) {
        _selectedTab.value = if (tab == SAVED_APKS_TAB) tab else 0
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
            _messages.tryEmit(appString(R.string.ui_export_folder_unwritable))
            return false
        }
        _exportDirectoryPath.value = dir.absolutePath
        _messages.tryEmit(appString(R.string.ui_export_folder_set, dir.name))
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

    }

    fun exportApk(app: InstalledAppInfo, onExported: (String) -> Unit = {}) {
        exportAppsInternal(listOf(app), _exportDirectoryPath.value, false) { paths ->
            paths.firstOrNull()?.let(onExported)
        }
    }

    fun exportSelectedApks(onExportedPaths: (List<String>) -> Unit = {}) {
        val selected = _selectedPackages.value
        if (selected.isEmpty()) return
        val targets = _userApps.value.filter { selected.contains(it.packageName) }
        if (targets.isEmpty()) return
        _selectedPackages.value = emptySet()
        exportAppsInternal(targets, _exportDirectoryPath.value, false, onExportedPaths)
    }

    fun exportLocally(
        targets: List<InstalledAppInfo>,
        destination: String,
        onExportedPaths: (List<String>) -> Unit,
    ) {
        exportAppsInternal(targets, destination, true, onExportedPaths)
    }

    private fun exportAppsInternal(
        targets: List<InstalledAppInfo>,
        destination: String,
        requireExistingDestination: Boolean,
        onExportedPaths: (List<String>) -> Unit,
    ) {
        if (targets.isEmpty()) return
        if (exportJob?.isActive == true) {
            _messages.tryEmit(appString(R.string.ui_export_busy))
            return
        }
        val destDir = File(destination)
        exportCancelRequested = false

        exportJob = viewModelScope.launch {
            if (requireExistingDestination && !withContext(Dispatchers.IO) {
                    destDir.isAbsolute && destDir.isDirectory && destDir.canWrite()
                }
            ) {
                _messages.tryEmit(appString(R.string.device_destination_unavailable))
                return@launch
            }
            val exportedItems = mutableListOf<FileItem>()
            val failedNames = mutableListOf<String>()
            var lastError: String? = null
            var cancelled = false

            try {
                targets.forEachIndexed { idx, app ->
                    if (exportCancelRequested) throw CancellationException(appString(R.string.engine_export_cancel))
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
                        requireExistingDestination = requireExistingDestination,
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
            }

            cancelled = cancelled || exportCancelRequested
            exportCancelRequested = false
            if (exportedItems.isNotEmpty()) {
                onExportedPaths(exportedItems.map { it.path })
                _savedApks.value = appRepository.scanSavedApks(listOf(destDir))
            }

            when {
                cancelled -> {
                    _messages.tryEmit(appString(R.string.ui_export_cancelled))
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
                    _messages.tryEmit(lastError ?: appString(R.string.ui_export_error))
                }
            }
        }
    }

    fun deleteSavedApk(path: String, onDeleted: (String) -> Unit = {}) {
        viewModelScope.launch {
            val result = fileRepository.deleteItems(listOf(path))
            if (result.status == OperationStatus.SUCCESS) {
                _messages.tryEmit(appString(R.string.ui_file_deleted))
                onDeleted(path)
                _savedApks.value = appRepository.scanSavedApks(listOf(File(_exportDirectoryPath.value)))
            } else {
                _messages.tryEmit(result.summaryMessage.ifBlank { appString(R.string.ui_file_delete_error) })
            }
        }
    }

    companion object {
        fun filterAndSortApps(
            userApps: List<InstalledAppInfo>,
            searchQuery: String,
            sortOption: AppSortOption,
        ): List<InstalledAppInfo> {
            val base = userApps.filterNot { it.isSystemApp }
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
