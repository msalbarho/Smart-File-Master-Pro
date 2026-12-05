package com.smartfilemaster.pro.viewmodel

import androidx.annotation.StringRes
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.util.AppLanguage

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smartfilemaster.pro.data.DuplicateFinder
import com.smartfilemaster.pro.data.FileRepository
import com.smartfilemaster.pro.data.RecycleBinManager
import com.smartfilemaster.pro.data.StorageAnalyzer
import com.smartfilemaster.pro.model.DuplicateGroup
import com.smartfilemaster.pro.model.DuplicateScanProgress
import com.smartfilemaster.pro.model.DuplicateScanResult
import com.smartfilemaster.pro.model.LargeFileEntry
import com.smartfilemaster.pro.model.LargeFileSortField
import com.smartfilemaster.pro.model.RestoreConflictChoice
import com.smartfilemaster.pro.model.RestoreDestinationMode
import com.smartfilemaster.pro.model.SortOrder
import com.smartfilemaster.pro.model.StorageAnalysisResult
import com.smartfilemaster.pro.model.StorageBucket
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.model.StorageScanProgress
import com.smartfilemaster.pro.model.TrashEntry
import com.smartfilemaster.pro.model.TrashSortField
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

enum class AnalyzerSubScreen {
    OVERVIEW,
    DUPLICATES,
    LARGE_FILES,
    RECYCLE_BIN,
}

data class RestoreConflictPrompt(
    val entry: TrashEntry,
    val existingTargetPath: String,
    val deferred: CompletableDeferred<RestoreConflictChoice>,
)

class StorageAnalyzerViewModel @JvmOverloads constructor(
    application: Application,
    private val fileRepository: FileRepository = FileRepository(application),
    private val storageAnalyzer: StorageAnalyzer = StorageAnalyzer(recycleBinManager = fileRepository.recycleBinManager),
    private val duplicateFinder: DuplicateFinder = DuplicateFinder(messageContext = application),
    private val recycleBinManager: RecycleBinManager = fileRepository.recycleBinManager,
) : AndroidViewModel(application) {
    private fun appString(@StringRes id: Int, vararg args: Any): String =
        AppLanguage.localizedContext(getApplication()).getString(id, *args)


    private val _currentSubScreen = MutableStateFlow(AnalyzerSubScreen.OVERVIEW)
    val currentSubScreen: StateFlow<AnalyzerSubScreen> = _currentSubScreen.asStateFlow()

    private val _volumes = MutableStateFlow<List<StorageRoot>>(emptyList())
    val volumes: StateFlow<List<StorageRoot>> = _volumes.asStateFlow()

    private val _selectedVolume = MutableStateFlow<StorageRoot?>(null)
    val selectedVolume: StateFlow<StorageRoot?> = _selectedVolume.asStateFlow()

    private val _isAnalyzing = MutableStateFlow(false)
    val isAnalyzing: StateFlow<Boolean> = _isAnalyzing.asStateFlow()

    private val _scanProgress = MutableStateFlow<StorageScanProgress?>(null)
    val scanProgress: StateFlow<StorageScanProgress?> = _scanProgress.asStateFlow()

    private val _analysisResult = MutableStateFlow<StorageAnalysisResult?>(null)
    val analysisResult: StateFlow<StorageAnalysisResult?> = _analysisResult.asStateFlow()

    // Duplicate Finder
    private val _isScanningDuplicates = MutableStateFlow(false)
    val isScanningDuplicates: StateFlow<Boolean> = _isScanningDuplicates.asStateFlow()

    private val _duplicateProgress = MutableStateFlow<DuplicateScanProgress?>(null)
    val duplicateProgress: StateFlow<DuplicateScanProgress?> = _duplicateProgress.asStateFlow()

    private val _duplicateResult = MutableStateFlow<DuplicateScanResult?>(null)
    val duplicateResult: StateFlow<DuplicateScanResult?> = _duplicateResult.asStateFlow()

    private val _selectedDuplicatePaths = MutableStateFlow<Set<String>>(emptySet())
    val selectedDuplicatePaths: StateFlow<Set<String>> = _selectedDuplicatePaths.asStateFlow()

    // Large Files
    private val _largeFilesMinMb = MutableStateFlow(10)
    val largeFilesMinMb: StateFlow<Int> = _largeFilesMinMb.asStateFlow()

    private val _largeFilesSortField = MutableStateFlow(LargeFileSortField.SIZE)
    val largeFilesSortField: StateFlow<LargeFileSortField> = _largeFilesSortField.asStateFlow()

    private val _largeFilesSortOrder = MutableStateFlow(SortOrder.DESC)
    val largeFilesSortOrder: StateFlow<SortOrder> = _largeFilesSortOrder.asStateFlow()

    private val _largeFilesBucketFilter = MutableStateFlow<StorageBucket?>(null)
    val largeFilesBucketFilter: StateFlow<StorageBucket?> = _largeFilesBucketFilter.asStateFlow()

    private val _selectedLargeFilePaths = MutableStateFlow<Set<String>>(emptySet())
    val selectedLargeFilePaths: StateFlow<Set<String>> = _selectedLargeFilePaths.asStateFlow()

    // Recycle Bin
    private val _trashEntries = MutableStateFlow<List<TrashEntry>>(emptyList())
    val trashEntries: StateFlow<List<TrashEntry>> = _trashEntries.asStateFlow()

    private val _trashSearchQuery = MutableStateFlow("")
    val trashSearchQuery: StateFlow<String> = _trashSearchQuery.asStateFlow()

    private val _trashSortField = MutableStateFlow(TrashSortField.DELETED_DATE)
    val trashSortField: StateFlow<TrashSortField> = _trashSortField.asStateFlow()

    private val _trashSortOrder = MutableStateFlow(SortOrder.DESC)
    val trashSortOrder: StateFlow<SortOrder> = _trashSortOrder.asStateFlow()

    private val _selectedTrashIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedTrashIds: StateFlow<Set<String>> = _selectedTrashIds.asStateFlow()

    private val _restoreConflictPrompt = MutableStateFlow<RestoreConflictPrompt?>(null)
    val restoreConflictPrompt: StateFlow<RestoreConflictPrompt?> = _restoreConflictPrompt.asStateFlow()

    private val _pendingUnsupportedPermanentPaths = MutableStateFlow<List<String>>(emptyList())
    val pendingUnsupportedPermanentPaths: StateFlow<List<String>> = _pendingUnsupportedPermanentPaths.asStateFlow()

    private val _statusMessages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val statusMessages: SharedFlow<String> = _statusMessages.asSharedFlow()

    private var storageScanJob: Job? = null
    private val storageCancelled = AtomicBoolean(false)

    private var duplicateScanJob: Job? = null
    private val duplicateCancelled = AtomicBoolean(false)

    init {
        loadVolumesAndAnalyze()
    }

    fun navigateToSubScreen(screen: AnalyzerSubScreen) {
        _currentSubScreen.value = screen
        if (screen == AnalyzerSubScreen.RECYCLE_BIN) {
            refreshTrashEntries()
        }
    }

    fun loadVolumesAndAnalyze() {
        viewModelScope.launch {
            val allRoots = fileRepository.getStorageRoots().filter { !it.isAppPrivate }
            _volumes.value = allRoots
            recycleBinManager.recoverInterruptedTrashOperations(allRoots)
            refreshTrashEntries()
            val target = _selectedVolume.value?.let { prev ->
                allRoots.firstOrNull { it.path == prev.path }
            } ?: allRoots.firstOrNull { it.isAccessible } ?: allRoots.firstOrNull()
            if (target != null) {
                _selectedVolume.value = target
                startStorageAnalysis(target)
            }
        }
    }

    fun selectVolume(volume: StorageRoot) {
        _selectedVolume.value = volume
        startStorageAnalysis(volume)
    }

    fun startStorageAnalysis(volume: StorageRoot? = _selectedVolume.value) {
        val target = volume ?: return
        storageScanJob?.cancel()
        storageCancelled.set(false)
        _isAnalyzing.value = true
        _scanProgress.value = StorageScanProgress(0, 0, 0L, target.path)

        storageScanJob = viewModelScope.launch {
            try {
                val result = storageAnalyzer.analyzeVolume(
                    volume = target,
                    context = getApplication(),
                    isCancelled = { storageCancelled.get() },
                    onProgress = { _scanProgress.value = it },
                )
                _analysisResult.value = result
            } finally {
                _isAnalyzing.value = false
                _scanProgress.value = null
            }
        }
    }

    fun cancelStorageAnalysis() {
        storageCancelled.set(true)
    }

    // Duplicate Finder
    fun startDuplicateScan() {
        val targetVolumes = _volumes.value.filter { it.isAccessible }
        if (targetVolumes.isEmpty()) {
            _statusMessages.tryEmit(appString(R.string.ui_no_scan_storage))
            return
        }
        duplicateScanJob?.cancel()
        duplicateCancelled.set(false)
        _selectedDuplicatePaths.value = emptySet() // Never auto-select files on results!
        _isScanningDuplicates.value = true

        duplicateScanJob = viewModelScope.launch {
            try {
                val result = duplicateFinder.findDuplicates(
                    roots = targetVolumes,
                    minSizeBytes = 1L,
                    isCancelled = { duplicateCancelled.get() },
                    onProgress = { _duplicateProgress.value = it },
                )
                _duplicateResult.value = result
            } finally {
                _isScanningDuplicates.value = false
                _duplicateProgress.value = null
            }
        }
    }

    fun cancelDuplicateScan() {
        duplicateCancelled.set(true)
    }

    fun toggleDuplicateSelection(path: String) {
        val current = _selectedDuplicatePaths.value.toMutableSet()
        if (!current.add(path)) current.remove(path)
        _selectedDuplicatePaths.value = current
    }

    fun clearDuplicateSelection() {
        _selectedDuplicatePaths.value = emptySet()
    }

    /**
     * Optional selection suggestion: selects all duplicates except the first/oldest verified copy in each group.
     */
    fun suggestDuplicateSelectionPreservingOne() {
        val groups = _duplicateResult.value?.groups.orEmpty()
        val suggested = mutableSetOf<String>()
        for (group in groups) {
            if (group.files.size > 1) {
                group.files.drop(1).forEach { suggested.add(it.path) }
            }
        }
        _selectedDuplicatePaths.value = suggested
    }

    fun deleteSelectedDuplicatesThroughTrash() {
        val selected = _selectedDuplicatePaths.value
        val groups = _duplicateResult.value?.groups.orEmpty()
        if (selected.isEmpty() || groups.isEmpty()) return

        viewModelScope.launch {
            val validation = duplicateFinder.revalidateBeforeDeletion(selected, groups)
            if (validation.skippedChangedOrMissing.isNotEmpty()) {
                _statusMessages.tryEmit(
                    appString(R.string.ui_duplicate_skip, validation.skippedChangedOrMissing.size)
                )
            }
            val pathsToTrash = validation.validToDelete.map { it.path }
            if (pathsToTrash.isEmpty()) {
                _selectedDuplicatePaths.value = emptySet()
                return@launch
            }
            val moveResult = recycleBinManager.moveToTrash(pathsToTrash, _volumes.value)
            if (moveResult.succeededPaths.isNotEmpty()) {
                _statusMessages.tryEmit(appString(R.string.ui_trash_duplicate_count, moveResult.succeededPaths.size))
                _selectedDuplicatePaths.value = emptySet()
                refreshTrashEntries()
                startDuplicateScan()
                startStorageAnalysis()
            }
            if (moveResult.unsupportedPaths.isNotEmpty()) {
                _pendingUnsupportedPermanentPaths.value = moveResult.unsupportedPaths
            }
        }
    }

    // Large Files
    fun setLargeFilesMinMb(mb: Int) {
        _largeFilesMinMb.value = mb.coerceAtLeast(1)
    }

    fun setLargeFilesSort(field: LargeFileSortField) {
        if (_largeFilesSortField.value == field) {
            _largeFilesSortOrder.value = if (_largeFilesSortOrder.value == SortOrder.DESC) SortOrder.ASC else SortOrder.DESC
        } else {
            _largeFilesSortField.value = field
            _largeFilesSortOrder.value = if (field == LargeFileSortField.NAME) SortOrder.ASC else SortOrder.DESC
        }
    }

    fun setLargeFilesBucketFilter(bucket: StorageBucket?) {
        _largeFilesBucketFilter.value = bucket
    }

    fun toggleLargeFileSelection(path: String) {
        val current = _selectedLargeFilePaths.value.toMutableSet()
        if (!current.add(path)) current.remove(path)
        _selectedLargeFilePaths.value = current
    }

    fun clearLargeFileSelection() {
        _selectedLargeFilePaths.value = emptySet()
    }

    fun filteredLargeFiles(): List<LargeFileEntry> {
        val minBytes = _largeFilesMinMb.value.toLong() * 1024L * 1024L
        val filterBucket = _largeFilesBucketFilter.value
        val candidates = _analysisResult.value?.allLargeCandidates.orEmpty()
            .filter { it.sizeBytes >= minBytes && (filterBucket == null || it.bucket == filterBucket) }
        val comparator = when (_largeFilesSortField.value) {
            LargeFileSortField.SIZE -> compareBy<LargeFileEntry> { it.sizeBytes }
            LargeFileSortField.NAME -> compareBy<LargeFileEntry> { it.name.lowercase() }
            LargeFileSortField.DATE -> compareBy<LargeFileEntry> { it.lastModifiedMillis }
        }
        return if (_largeFilesSortOrder.value == SortOrder.DESC) {
            candidates.sortedWith(comparator.reversed())
        } else {
            candidates.sortedWith(comparator)
        }
    }

    fun deleteSelectedLargeFilesThroughTrash() {
        val selected = _selectedLargeFilePaths.value.toList()
        if (selected.isEmpty()) return
        viewModelScope.launch {
            val moveResult = recycleBinManager.moveToTrash(selected, _volumes.value)
            if (moveResult.succeededPaths.isNotEmpty()) {
                _statusMessages.tryEmit(appString(R.string.ui_trash_large_count, moveResult.succeededPaths.size))
                _selectedLargeFilePaths.value = emptySet()
                refreshTrashEntries()
                startStorageAnalysis()
            }
            if (moveResult.unsupportedPaths.isNotEmpty()) {
                _pendingUnsupportedPermanentPaths.value = moveResult.unsupportedPaths
            }
        }
    }

    // Recycle Bin
    fun refreshTrashEntries() {
        viewModelScope.launch {
            val roots = _volumes.value.ifEmpty { fileRepository.getStorageRoots().filter { !it.isAppPrivate } }
            _trashEntries.value = recycleBinManager.listEntries(roots)
        }
    }

    fun setTrashSearchQuery(query: String) {
        _trashSearchQuery.value = query
    }

    fun setTrashSort(field: TrashSortField) {
        if (_trashSortField.value == field) {
            _trashSortOrder.value = if (_trashSortOrder.value == SortOrder.DESC) SortOrder.ASC else SortOrder.DESC
        } else {
            _trashSortField.value = field
            _trashSortOrder.value = if (field == TrashSortField.NAME || field == TrashSortField.ORIGINAL_PATH) {
                SortOrder.ASC
            } else {
                SortOrder.DESC
            }
        }
    }

    fun toggleTrashSelection(id: String) {
        val current = _selectedTrashIds.value.toMutableSet()
        if (!current.add(id)) current.remove(id)
        _selectedTrashIds.value = current
    }

    fun selectAllTrash(entries: List<TrashEntry>) {
        _selectedTrashIds.value = entries.map { it.id }.toSet()
    }

    fun clearTrashSelection() {
        _selectedTrashIds.value = emptySet()
    }

    fun filteredTrashEntries(): List<TrashEntry> {
        val q = _trashSearchQuery.value.trim().lowercase()
        val filtered = if (q.isEmpty()) {
            _trashEntries.value
        } else {
            _trashEntries.value.filter {
                it.originalName.lowercase().contains(q) || it.originalPath.lowercase().contains(q)
            }
        }
        val comparator = when (_trashSortField.value) {
            TrashSortField.DELETED_DATE -> compareBy<TrashEntry> { it.deletedAtMillis }
            TrashSortField.NAME -> compareBy<TrashEntry> { it.originalName.lowercase() }
            TrashSortField.SIZE -> compareBy<TrashEntry> { it.sizeBytes }
            TrashSortField.ORIGINAL_PATH -> compareBy<TrashEntry> { it.originalPath.lowercase() }
        }
        return if (_trashSortOrder.value == SortOrder.DESC) {
            filtered.sortedWith(comparator.reversed())
        } else {
            filtered.sortedWith(comparator)
        }
    }

    fun restoreSelectedTrashEntries(mode: RestoreDestinationMode, alternativeDir: File? = null) {
        val selectedIds = _selectedTrashIds.value
        val targets = _trashEntries.value.filter { it.id in selectedIds }
        if (targets.isEmpty()) return
        restoreEntriesInternal(targets, mode, alternativeDir)
    }

    fun restoreSingleTrashEntry(entry: TrashEntry, mode: RestoreDestinationMode, alternativeDir: File? = null) {
        restoreEntriesInternal(listOf(entry), mode, alternativeDir)
    }

    private fun restoreEntriesInternal(
        targets: List<TrashEntry>,
        mode: RestoreDestinationMode,
        alternativeDir: File?,
    ) {
        viewModelScope.launch {
            val outcome = recycleBinManager.restoreEntries(
                entries = targets,
                mode = mode,
                alternativeDir = alternativeDir,
                onConflict = { entry, targetFile ->
                    val deferred = CompletableDeferred<RestoreConflictChoice>()
                    _restoreConflictPrompt.value = RestoreConflictPrompt(
                        entry = entry,
                        existingTargetPath = targetFile.absolutePath,
                        deferred = deferred,
                    )
                    try {
                        deferred.await()
                    } finally {
                        _restoreConflictPrompt.value = null
                    }
                },
            )
            if (outcome.restoredEntries.isNotEmpty()) {
                _statusMessages.tryEmit(appString(R.string.ui_restored_item_count, outcome.restoredEntries.size))
            }
            if (outcome.skippedEntries.isNotEmpty()) {
                _statusMessages.tryEmit(appString(R.string.ui_skipped_conflicts, outcome.skippedEntries.size))
            }
            if (outcome.failedItems.isNotEmpty()) {
                _statusMessages.tryEmit(outcome.failedItems.first().reason)
            }
            _selectedTrashIds.value = emptySet()
            refreshTrashEntries()
            startStorageAnalysis()
        }
    }

    fun resolveRestoreConflict(choice: RestoreConflictChoice) {
        _restoreConflictPrompt.value?.deferred?.complete(choice)
    }

    fun permanentlyDeleteSelectedTrash(confirmedByUser: Boolean) {
        if (!confirmedByUser) return
        val selectedIds = _selectedTrashIds.value
        val targets = _trashEntries.value.filter { it.id in selectedIds }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            val (count, failures) = recycleBinManager.permanentlyDeleteEntries(targets, confirmedByUser = true)
            if (count > 0) {
                _statusMessages.tryEmit(appString(R.string.ui_permanently_deleted_count, count))
            }
            if (failures.isNotEmpty()) {
                _statusMessages.tryEmit(failures.first().reason)
            }
            _selectedTrashIds.value = emptySet()
            refreshTrashEntries()
            startStorageAnalysis()
        }
    }

    fun emptyRecycleBin(confirmedByUser: Boolean) {
        if (!confirmedByUser) return
        viewModelScope.launch {
            val (count, failures) = recycleBinManager.emptyTrash(_volumes.value, confirmedByUser = true)
            if (count > 0) {
                _statusMessages.tryEmit(appString(R.string.ui_trash_emptied, count))
            } else if (failures.isEmpty()) {
                _statusMessages.tryEmit(appString(R.string.ui_trash_already_empty))
            }
            if (failures.isNotEmpty()) {
                _statusMessages.tryEmit(failures.first().reason)
            }
            _selectedTrashIds.value = emptySet()
            refreshTrashEntries()
            startStorageAnalysis()
        }
    }

    fun dismissPendingUnsupportedPermanent() {
        _pendingUnsupportedPermanentPaths.value = emptyList()
    }

    fun confirmPermanentDeleteUnsupported() {
        val paths = _pendingUnsupportedPermanentPaths.value
        _pendingUnsupportedPermanentPaths.value = emptyList()
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val protectedRoots = _volumes.value.map { it.path }.toSet()
            val result = fileRepository.deleteItems(paths, protectedRoots)
            if (result.succeededPaths.isNotEmpty()) {
                _statusMessages.tryEmit(appString(R.string.ui_permanently_deleted_count, result.succeededPaths.size))
                startStorageAnalysis()
            }
        }
    }
}
