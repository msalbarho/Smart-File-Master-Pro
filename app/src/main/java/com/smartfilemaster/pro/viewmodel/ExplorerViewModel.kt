package com.smartfilemaster.pro.viewmodel

import androidx.annotation.StringRes
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.util.AppLanguage

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smartfilemaster.pro.data.FileOperationException
import com.smartfilemaster.pro.data.FileRepository
import com.smartfilemaster.pro.data.SettingsRepository
import com.smartfilemaster.pro.model.AppSettings
import com.smartfilemaster.pro.model.BatchOperationResult
import com.smartfilemaster.pro.model.ClipboardState
import com.smartfilemaster.pro.model.ConflictDecision
import com.smartfilemaster.pro.model.ConflictPromptState
import com.smartfilemaster.pro.model.ConflictResolution
import com.smartfilemaster.pro.model.ExplorerDisplayMode
import com.smartfilemaster.pro.model.FileDetails
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.OperationProgress
import com.smartfilemaster.pro.model.OperationStatus
import com.smartfilemaster.pro.model.PaneId
import com.smartfilemaster.pro.model.PaneOrder
import com.smartfilemaster.pro.model.PaneScrollPosition
import com.smartfilemaster.pro.model.PaneState
import com.smartfilemaster.pro.model.PaneViewMode
import com.smartfilemaster.pro.model.PendingTransferConfirmation
import com.smartfilemaster.pro.model.RecoveryReport
import com.smartfilemaster.pro.model.RenameValidationResult
import com.smartfilemaster.pro.model.SortField
import com.smartfilemaster.pro.model.SortOrder
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.model.oppositePane
import com.smartfilemaster.pro.util.OperationMessageLocalizer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.EnumMap
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

enum class NewDocumentKind(val extension: String, val defaultBaseName: String) {
    TXT("txt", "document"),
    DOCX("docx", "document"),
    CSV("csv", "table"),
    XLSX("xlsx", "workbook"),
}

class ExplorerViewModel @JvmOverloads constructor(
    application: Application,
    val fileRepository: FileRepository = FileRepository(application),
    val settingsRepository: SettingsRepository = SettingsRepository(application),
) : AndroidViewModel(application) {
    private fun appString(@StringRes id: Int, vararg args: Any): String =
        AppLanguage.localizedContext(getApplication()).getString(id, *args)


    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val favorites: StateFlow<Set<String>> = settingsRepository.favoritesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    private val _storageRoots = MutableStateFlow<List<StorageRoot>>(emptyList())
    val storageRoots: StateFlow<List<StorageRoot>> = _storageRoots.asStateFlow()

    private val _hasAllFilesAccess = MutableStateFlow(fileRepository.hasAllFilesAccess())
    val hasAllFilesAccess: StateFlow<Boolean> = _hasAllFilesAccess.asStateFlow()

    private val _displayMode = MutableStateFlow(ExplorerDisplayMode.DUAL_PANE)
    val displayMode: StateFlow<ExplorerDisplayMode> = _displayMode.asStateFlow()

    val isDualPane: StateFlow<Boolean> = _displayMode
        .map { it == ExplorerDisplayMode.DUAL_PANE }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val _paneOrder = MutableStateFlow(PaneOrder.A_FIRST)
    val paneOrder: StateFlow<PaneOrder> = _paneOrder.asStateFlow()

    private val _activePaneId = MutableStateFlow(PaneId.A)
    val activePaneId: StateFlow<PaneId> = _activePaneId.asStateFlow()

    private val _maximizedPane = MutableStateFlow<PaneId?>(null)
    val maximizedPane: StateFlow<PaneId?> = _maximizedPane.asStateFlow()

    private val _splitFraction = MutableStateFlow(0.5f)
    val splitFraction: StateFlow<Float> = _splitFraction.asStateFlow()

    private val _paneA = MutableStateFlow(PaneState(id = PaneId.A))
    val paneA: StateFlow<PaneState> = _paneA.asStateFlow()

    private val _paneB = MutableStateFlow(PaneState(id = PaneId.B))
    val paneB: StateFlow<PaneState> = _paneB.asStateFlow()

    private val _clipboardState = MutableStateFlow(ClipboardState())
    val clipboardState: StateFlow<ClipboardState> = _clipboardState.asStateFlow()

    val clipboardPaths: StateFlow<List<String>> = _clipboardState
        .map { it.paths }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val clipboardIsMove: StateFlow<Boolean> = _clipboardState
        .map { it.isMove }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _pendingTransferConfirmation = MutableStateFlow<PendingTransferConfirmation?>(null)
    val pendingTransferConfirmation: StateFlow<PendingTransferConfirmation?> =
        _pendingTransferConfirmation.asStateFlow()

    private val _operationProgress = MutableStateFlow<OperationProgress?>(null)
    val operationProgress: StateFlow<OperationProgress?> = _operationProgress.asStateFlow()

    private val _conflictPrompt = MutableStateFlow<ConflictPromptState?>(null)
    val conflictPrompt: StateFlow<ConflictPromptState?> = _conflictPrompt.asStateFlow()

    private val _batchResult = MutableStateFlow<BatchOperationResult?>(null)
    val batchResult: StateFlow<BatchOperationResult?> = _batchResult.asStateFlow()

    private val _recoveryReport = MutableStateFlow<RecoveryReport?>(null)
    val recoveryReport: StateFlow<RecoveryReport?> = _recoveryReport.asStateFlow()

    private val _pendingPermanentDeleteUnsupported = MutableStateFlow<Pair<PaneId, List<String>>?>(null)
    val pendingPermanentDeleteUnsupported: StateFlow<Pair<PaneId, List<String>>?> =
        _pendingPermanentDeleteUnsupported.asStateFlow()

    private val _statusMessages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val statusMessages: SharedFlow<String> = _statusMessages.asSharedFlow()

    private val paneLoadJobs = EnumMap<PaneId, Job>(PaneId::class.java)
    private val paneLoadSeq = EnumMap<PaneId, Long>(PaneId::class.java).apply {
        put(PaneId.A, 0L)
        put(PaneId.B, 0L)
    }
    private val paneSearchJobs = EnumMap<PaneId, Job>(PaneId::class.java)
    private val paneSearchSeq = EnumMap<PaneId, Long>(PaneId::class.java).apply {
        put(PaneId.A, 0L)
        put(PaneId.B, 0L)
    }
    private val scrollPositionsByPaneAndPath = EnumMap<PaneId, MutableMap<String, PaneScrollPosition>>(PaneId::class.java).apply {
        put(PaneId.A, mutableMapOf())
        put(PaneId.B, mutableMapOf())
    }

    private var activeOperationJob: Job? = null
    private val operationCancelledFlag = AtomicBoolean(false)
    private var pendingConflictDeferred: CompletableDeferred<ConflictDecision>? = null

    internal val recoveryJob: Job
    internal val initJob: Job
    internal var beforeApplyDirectoryLoadHook: (suspend (PaneId, String) -> Unit)? = null

    init {
        recoveryJob = viewModelScope.launch {
            val documentDrafts = com.smartfilemaster.pro.docs.DocumentTransactionSaver(
                draftDir = File(getApplication<Application>().filesDir, "sfm_doc_drafts"),
                messageContext = getApplication(),
            ).recoverCompletedSaves()
            val fileReport = fileRepository.recoverInterruptedTransactions()
            val report = fileReport.copy(
                pendingUnresolvedCount = fileReport.pendingUnresolvedCount + documentDrafts.size,
                errorReasons = fileReport.errorReasons + documentDrafts.map {
                    appString(R.string.ui_draft_recovered, it.targetPath)
                },
            )
            if (report.restoredCount > 0 ||
                report.finalizedCount > 0 ||
                report.ambiguousBackupPaths.isNotEmpty() ||
                report.corruptedJournalPaths.isNotEmpty() ||
                report.pendingUnresolvedCount > 0 ||
                report.errorReasons.isNotEmpty()
            ) {
                _recoveryReport.value = report
            }
        }
        initJob = viewModelScope.launch {
            recoveryJob.join()
            val roots = fileRepository.getStorageRoots()
            runCatching {
                fileRepository.recoverInterruptedTrashOperations(roots.filter { !it.isAppPrivate })
            }
            restoreFromRoots(roots)
        }
    }

    internal suspend fun restoreFromRoots(roots: List<StorageRoot>) {
        _hasAllFilesAccess.value = fileRepository.hasAllFilesAccess()
        _storageRoots.value = roots
        val saved = settingsRepository.explorerPrefsFlow.first()

        _activePaneId.value = saved.activePaneId
        _displayMode.value = saved.displayMode
        _paneOrder.value = saved.paneOrder
        _maximizedPane.value = if (saved.displayMode == ExplorerDisplayMode.DUAL_PANE) saved.maximizedPaneId else null
        _splitFraction.value = saved.splitFraction

        updatePane(PaneId.A) {
            it.copy(
                sortField = saved.paneASortField,
                sortOrder = saved.paneASortOrder,
                viewMode = saved.paneAViewMode,
            )
        }
        updatePane(PaneId.B) {
            it.copy(
                sortField = saved.paneBSortField,
                sortOrder = saved.paneBSortOrder,
                viewMode = saved.paneBViewMode,
            )
        }

        val primaryRoot = roots.firstOrNull { it.isAccessible } ?: return
        val secondaryRoot = roots.firstOrNull { it.isRemovable && it.isAccessible } ?: roots.lastOrNull { it.isAccessible } ?: primaryRoot

        val matchedRootA = ExplorerStateHelpers.findMatchingRoot(saved.paneAPath, roots)
        val matchedRootB = ExplorerStateHelpers.findMatchingRoot(saved.paneBPath, roots)

        val (pathA, rootA) = ExplorerStateHelpers.resolveAccessibleRestorePath(
            savedPath = saved.paneAPath,
            roots = roots,
            fallbackRoot = primaryRoot,
        )
        val (pathB, rootB) = ExplorerStateHelpers.resolveAccessibleRestorePath(
            savedPath = saved.paneBPath,
            roots = roots,
            fallbackRoot = secondaryRoot,
        )

        loadDirectorySync(
            paneId = PaneId.A,
            path = pathA,
            root = rootA,
            pushHistory = false,
            persistPath = matchedRootA != null && pathA != saved.paneAPath,
        )
        loadDirectorySync(
            paneId = PaneId.B,
            path = pathB,
            root = rootB,
            pushHistory = false,
            persistPath = matchedRootB != null && pathB != saved.paneBPath,
        )
    }

    internal fun overrideStorageRootsForTest(roots: List<StorageRoot>) {
        _storageRoots.value = roots
    }

    internal fun isPaneLoadIdle(paneId: PaneId): Boolean {
        return paneLoadJobs[paneId]?.isActive != true
    }

    fun refreshPermissionAndReload() {
        _hasAllFilesAccess.value = fileRepository.hasAllFilesAccess()
        viewModelScope.launch {
            recoveryJob.join()
            val roots = fileRepository.getStorageRoots()
            _storageRoots.value = roots
            for (paneId in PaneId.entries) {
                val path = getPane(paneId).currentPath
                val fallback = roots.firstOrNull { it.isAccessible }
                if (fallback != null && findMatchingRoot(path) == null) {
                    launchDirectoryLoad(paneId, fallback.path, fallback, pushHistory = false,
                        overrideBackStack = emptyList(), overrideForwardStack = emptyList())
                } else {
                    reloadPane(paneId)
                }
            }
        }
    }

    fun setActivePane(paneId: PaneId) {
        if (_activePaneId.value == paneId) return
        _activePaneId.value = paneId
        viewModelScope.launch { settingsRepository.setActivePaneId(paneId) }
    }

    fun setDisplayMode(mode: ExplorerDisplayMode) {
        if (_displayMode.value == mode) return
        _displayMode.value = mode
        if (mode == ExplorerDisplayMode.SINGLE_PANE) {
            _maximizedPane.value = null
        }
        viewModelScope.launch {
            settingsRepository.setExplorerDisplayMode(mode)
            if (mode == ExplorerDisplayMode.SINGLE_PANE) {
                settingsRepository.setMaximizedPaneId(null)
            }
        }
        val bPane = _paneB.value
        if (mode == ExplorerDisplayMode.DUAL_PANE && bPane.currentPath.isEmpty()) {
            val root = _storageRoots.value.lastOrNull { it.isAccessible }
            if (root != null) {
                launchDirectoryLoad(PaneId.B, root.path, root, pushHistory = false)
            }
        }
    }

    fun switchSinglePaneTo(paneId: PaneId) {
        _activePaneId.value = paneId
        _displayMode.value = ExplorerDisplayMode.SINGLE_PANE
        _maximizedPane.value = null
        viewModelScope.launch {
            settingsRepository.setActivePaneId(paneId)
            settingsRepository.setExplorerDisplayMode(ExplorerDisplayMode.SINGLE_PANE)
            settingsRepository.setMaximizedPaneId(null)
        }
    }

    fun toggleDualPane() {
        val next = if (_displayMode.value == ExplorerDisplayMode.DUAL_PANE) {
            ExplorerDisplayMode.SINGLE_PANE
        } else {
            ExplorerDisplayMode.DUAL_PANE
        }
        setDisplayMode(next)
    }

    fun toggleMaximizePane(paneId: PaneId) {
        val nextMax = if (_maximizedPane.value == paneId) null else paneId
        _maximizedPane.value = nextMax
        _activePaneId.value = paneId
        viewModelScope.launch {
            settingsRepository.setActivePaneId(paneId)
            settingsRepository.setMaximizedPaneId(nextMax)
        }
    }

    fun restoreDualPane() {
        _maximizedPane.value = null
        _displayMode.value = ExplorerDisplayMode.DUAL_PANE
        viewModelScope.launch {
            settingsRepository.setMaximizedPaneId(null)
            settingsRepository.setExplorerDisplayMode(ExplorerDisplayMode.DUAL_PANE)
        }
    }

    /**
     * Swaps visual pane placement order while preserving logical PaneId.A and PaneId.B
     * and all their independent directory, selection, history, search, and sort state.
     */
    fun swapPanes() {
        val next = if (_paneOrder.value == PaneOrder.A_FIRST) PaneOrder.B_FIRST else PaneOrder.A_FIRST
        _paneOrder.value = next
        viewModelScope.launch { settingsRepository.setPaneOrder(next) }
    }

    fun updateSplitFraction(fraction: Float, persist: Boolean = true) {
        val clamped = fraction.coerceIn(0.28f, 0.72f)
        _splitFraction.value = clamped
        if (persist) {
            viewModelScope.launch { settingsRepository.setSplitFraction(clamped) }
        }
    }

    fun updateScrollPosition(paneId: PaneId, index: Int, offset: Int) {
        val pane = getPane(paneId)
        val pos = PaneScrollPosition(index, offset)
        if (pane.currentPath.isNotEmpty()) {
            scrollPositionsByPaneAndPath[paneId]?.put(pane.currentPath, pos)
        }
        if (pane.scrollPosition != pos) {
            updatePane(paneId) { it.copy(scrollPosition = pos) }
        }
    }

    private val _installedApplicationPanes = MutableStateFlow<Set<PaneId>>(emptySet())
    val installedApplicationPanes = _installedApplicationPanes.asStateFlow()

    fun openInstalledApplications(paneId: PaneId) {
        setActivePane(paneId)
        _installedApplicationPanes.value += paneId
    }

    fun isShowingInstalledApplications(paneId: PaneId): Boolean =
        paneId in _installedApplicationPanes.value

    fun filesystemPath(paneId: PaneId): String? =
        getPane(paneId).currentPath.takeIf { it.isNotBlank() && !isShowingInstalledApplications(paneId) }

    fun openDirectory(paneId: PaneId, path: String) {
        val roots = _storageRoots.value
        if (roots.isNotEmpty() && !ExplorerStateHelpers.isPathWithinAccessibleRoots(path, roots)) {
            _statusMessages.tryEmit(appString(R.string.ui_outside_storage))
            return
        }
        _installedApplicationPanes.value -= paneId
        _activePaneId.value = paneId
        viewModelScope.launch { settingsRepository.setActivePaneId(paneId) }
        clearSearch(paneId)
        val matchingRoot = findMatchingRoot(path) ?: findNearestRootOrFallback(paneId)
        launchDirectoryLoad(paneId, path, matchingRoot, pushHistory = true)
    }

    fun navigateToBreadcrumb(paneId: PaneId, path: String) {
        val roots = _storageRoots.value
        if (roots.isNotEmpty() && !ExplorerStateHelpers.isPathWithinAccessibleRoots(path, roots)) {
            _statusMessages.tryEmit(appString(R.string.ui_outside_storage))
            return
        }
        _installedApplicationPanes.value -= paneId
        _activePaneId.value = paneId
        viewModelScope.launch { settingsRepository.setActivePaneId(paneId) }
        clearSearch(paneId)
        val matchingRoot = findMatchingRoot(path) ?: findNearestRootOrFallback(paneId)
        launchDirectoryLoad(paneId, path, matchingRoot, pushHistory = true)
    }

    fun switchStorageRoot(paneId: PaneId, root: StorageRoot) {
        if (!root.isAccessible) {
            _statusMessages.tryEmit(appString(R.string.device_storage_unavailable))
            return
        }
        _installedApplicationPanes.value -= paneId
        _activePaneId.value = paneId
        viewModelScope.launch { settingsRepository.setActivePaneId(paneId) }
        clearSearch(paneId)
        launchDirectoryLoad(
            paneId = paneId,
            path = root.path,
            root = root,
            pushHistory = getPane(paneId).currentPath.isNotEmpty() && getPane(paneId).currentPath != root.path,
        )
    }

    fun navigateBack(paneId: PaneId): Boolean {
        if (isShowingInstalledApplications(paneId)) {
            _installedApplicationPanes.value -= paneId
            return true
        }
        val pane = getPane(paneId)
        if (pane.isSelectionMode) {
            clearSelection(paneId)
            return true
        }
        if (pane.isSearchActive) {
            clearSearch(paneId)
            return true
        }
        val stack = pane.backStack
        if (stack.isNotEmpty()) {
            val prevPath = stack.last()
            val updatedBack = stack.dropLast(1)
            val updatedForward = (listOf(pane.currentPath) + pane.forwardStack).take(32)
            val matchingRoot = findMatchingRoot(prevPath)
            val restoredScroll = scrollPositionsByPaneAndPath[paneId]?.get(prevPath) ?: PaneScrollPosition()
            launchDirectoryLoad(
                paneId = paneId,
                path = prevPath,
                root = matchingRoot,
                pushHistory = false,
                overrideBackStack = updatedBack,
                overrideForwardStack = updatedForward,
                targetScrollPosition = restoredScroll,
            )
            return true
        }
        if (pane.currentPath != pane.rootPath && pane.rootPath.isNotEmpty()) {
            val parent = File(pane.currentPath).parentFile
            if (parent != null && ExplorerStateHelpers.isSameOrDescendantPath(File(pane.rootPath), parent)) {
                val updatedForward = (listOf(pane.currentPath) + pane.forwardStack).take(32)
                val matchingRoot = findMatchingRoot(parent.absolutePath)
                val restoredScroll = scrollPositionsByPaneAndPath[paneId]?.get(parent.absolutePath) ?: PaneScrollPosition()
                launchDirectoryLoad(
                    paneId = paneId,
                    path = parent.absolutePath,
                    root = matchingRoot,
                    pushHistory = false,
                    overrideBackStack = emptyList(),
                    overrideForwardStack = updatedForward,
                    targetScrollPosition = restoredScroll,
                )
                return true
            }
        }
        return false
    }

    fun navigateForward(paneId: PaneId): Boolean {
        val pane = getPane(paneId)
        val forward = pane.forwardStack
        if (forward.isEmpty()) return false
        val nextPath = forward.first()
        val updatedForward = forward.drop(1)
        val updatedBack = if (pane.currentPath.isNotEmpty()) {
            (pane.backStack + pane.currentPath).takeLast(32)
        } else {
            pane.backStack
        }
        val matchingRoot = findMatchingRoot(nextPath)
        val restoredScroll = scrollPositionsByPaneAndPath[paneId]?.get(nextPath) ?: PaneScrollPosition()
        launchDirectoryLoad(
            paneId = paneId,
            path = nextPath,
            root = matchingRoot,
            pushHistory = false,
            overrideBackStack = updatedBack,
            overrideForwardStack = updatedForward,
            targetScrollPosition = restoredScroll,
        )
        return true
    }

    fun reloadPane(paneId: PaneId) {
        val pane = getPane(paneId)
        if (pane.currentPath.isBlank()) return
        val matchingRoot = findMatchingRoot(pane.currentPath)
        launchDirectoryLoad(
            paneId = paneId,
            path = pane.currentPath,
            root = matchingRoot,
            pushHistory = false,
            overrideBackStack = pane.backStack,
            overrideForwardStack = pane.forwardStack,
            targetScrollPosition = pane.scrollPosition,
            preserveItemsDuringLoad = true,
        )
    }

    fun toggleSearch(paneId: PaneId = _activePaneId.value) {
        val pane = getPane(paneId)
        val next = !pane.isSearchActive
        if (!next) {
            clearSearch(paneId)
        } else {
            updatePane(paneId) {
                it.copy(
                    isSearchActive = true,
                    searchQuery = "",
                    searchResults = null,
                    isSearching = false,
                )
            }
        }
    }

    fun clearSearch(paneId: PaneId = _activePaneId.value) {
        paneSearchJobs[paneId]?.cancel()
        paneSearchSeq[paneId] = (paneSearchSeq[paneId] ?: 0L) + 1L
        updatePane(paneId) {
            it.copy(
                isSearchActive = false,
                searchQuery = "",
                searchResults = null,
                isSearching = false,
            )
        }
    }

    fun updateSearchQuery(query: String, paneId: PaneId = _activePaneId.value) {
        paneSearchJobs[paneId]?.cancel()
        val nextSeq = (paneSearchSeq[paneId] ?: 0L) + 1L
        paneSearchSeq[paneId] = nextSeq

        if (query.isBlank()) {
            updatePane(paneId) {
                it.copy(
                    searchQuery = query,
                    searchResults = null,
                    isSearching = false,
                )
            }
            return
        }

        val rootPath = getPane(paneId).currentPath
        updatePane(paneId) { it.copy(searchQuery = query, isSearching = true) }
        paneSearchJobs[paneId] = viewModelScope.launch {
            val found = fileRepository.searchFiles(
                rootPath = rootPath,
                query = query,
                showHidden = settings.value.showHiddenFiles,
            )
            if (paneSearchSeq[paneId] != nextSeq) return@launch
            if (getPane(paneId).currentPath != rootPath || !getPane(paneId).isSearchActive) return@launch
            updatePane(paneId) {
                it.copy(
                    searchResults = found,
                    isSearching = false,
                )
            }
        }
    }

    fun toggleSelection(paneId: PaneId, path: String) {
        _activePaneId.value = paneId
        updatePane(paneId) { state ->
            val updated = state.selectedPaths.toMutableSet()
            if (!updated.add(path)) updated.remove(path)
            state.copy(
                selectedPaths = updated,
                selectedTotalBytes = ExplorerStateHelpers.computeSelectedBytes(updated, state.items),
                isSelectionMode = updated.isNotEmpty(),
            )
        }
    }

    fun enterSelectionMode(paneId: PaneId, initialPath: String? = null) {
        _activePaneId.value = paneId
        updatePane(paneId) { state ->
            val updated = if (initialPath != null) setOf(initialPath) else state.selectedPaths
            state.copy(
                selectedPaths = updated,
                selectedTotalBytes = ExplorerStateHelpers.computeSelectedBytes(updated, state.items),
                isSelectionMode = true,
            )
        }
    }

    fun selectAll(paneId: PaneId) {
        _activePaneId.value = paneId
        updatePane(paneId) { state ->
            val all = state.items.mapTo(LinkedHashSet()) { it.path }
            state.copy(
                selectedPaths = all,
                selectedTotalBytes = ExplorerStateHelpers.computeSelectedBytes(all, state.items),
                isSelectionMode = all.isNotEmpty(),
            )
        }
    }

    fun deselectAll(paneId: PaneId) {
        updatePane(paneId) { state ->
            state.copy(
                selectedPaths = emptySet(),
                selectedTotalBytes = 0L,
            )
        }
    }

    fun invertSelection(paneId: PaneId) {
        _activePaneId.value = paneId
        updatePane(paneId) { state ->
            val (inverted, bytes) = ExplorerStateHelpers.invertSelectionPaths(state.selectedPaths, state.items)
            state.copy(
                selectedPaths = inverted,
                selectedTotalBytes = bytes,
                isSelectionMode = inverted.isNotEmpty(),
            )
        }
    }

    fun clearSelection(paneId: PaneId) {
        updatePane(paneId) { state ->
            state.copy(
                selectedPaths = emptySet(),
                selectedTotalBytes = 0L,
                isSelectionMode = false,
            )
        }
    }

    fun validateNewEntryName(name: String): String? {
        val code = fileRepository.engine.validateEntryNameCode(name) ?: return null
        return OperationMessageLocalizer.errorMessage(AppLanguage.localizedContext(getApplication()), code)
    }

    fun validateRename(item: FileItem, newName: String): RenameValidationResult {
        return when (val res = fileRepository.engine.validateRename(File(item.path), newName)) {
            is RenameValidationResult.Invalid -> res.copy(
                reason = OperationMessageLocalizer.errorMessage(AppLanguage.localizedContext(getApplication()), res.errorCode, res.reason)
            )
            else -> res
        }
    }

    fun createFolder(paneId: PaneId, name: String) {
        if (isShowingInstalledApplications(paneId)) return
        val currentPath = getPane(paneId).currentPath
        viewModelScope.launch {
            recoveryJob.join()
            fileRepository.createFolder(currentPath, name)
                .onSuccess {
                    _statusMessages.tryEmit(appString(R.string.ui_folder_created, it.name))
                    refreshAffectedPanes(currentPath, it.absolutePath)
                }
                .onFailure { err ->
                    val msg = if (err is FileOperationException) {
                        OperationMessageLocalizer.errorMessage(AppLanguage.localizedContext(getApplication()), err.errorCode, err.message.orEmpty())
                    } else {
                        err.message ?: appString(R.string.ui_folder_create_error)
                    }
                    _statusMessages.tryEmit(msg)
                }
        }
    }

    fun createFile(paneId: PaneId, name: String) {
        if (isShowingInstalledApplications(paneId)) return
        val currentPath = getPane(paneId).currentPath
        viewModelScope.launch {
            recoveryJob.join()
            fileRepository.createFile(currentPath, name)
                .onSuccess {
                    _statusMessages.tryEmit(appString(R.string.ui_file_created, it.name))
                    refreshAffectedPanes(currentPath, it.absolutePath)
                }
                .onFailure { err ->
                    val msg = if (err is FileOperationException) {
                        OperationMessageLocalizer.errorMessage(AppLanguage.localizedContext(getApplication()), err.errorCode, err.message.orEmpty())
                    } else {
                        err.message ?: appString(R.string.ui_file_create_error)
                    }
                    _statusMessages.tryEmit(msg)
                }
        }
    }

    fun normalizeDocumentFileName(rawName: String, kind: NewDocumentKind): String {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty()) return ""
        val suffix = ".${kind.extension}"
        return if (trimmed.lowercase(Locale.ROOT).endsWith(suffix)) {
            trimmed
        } else {
            "$trimmed$suffix"
        }
    }

    fun createDocument(
        paneId: PaneId,
        kind: NewDocumentKind,
        rawName: String,
        onCreated: (File) -> Unit = {},
    ) {
        if (isShowingInstalledApplications(paneId)) return
        val currentPath = getPane(paneId).currentPath
        if (currentPath.isBlank()) {
            _statusMessages.tryEmit(appString(R.string.ui_current_folder_unavailable))
            return
        }
        val finalName = normalizeDocumentFileName(rawName, kind)
        val validationError = validateNewEntryName(finalName)
        if (validationError != null) {
            _statusMessages.tryEmit(validationError)
            return
        }
        viewModelScope.launch {
            recoveryJob.join()
            val parentDir = File(currentPath)
            val saver = com.smartfilemaster.pro.docs.DocumentTransactionSaver(
                draftDir = File(getApplication<Application>().filesDir, "sfm_doc_drafts"),
                messageContext = getApplication(),
            )
            val result = when (kind) {
                NewDocumentKind.TXT -> saver.createNewDocument(
                    parentDir = parentDir,
                    fileName = finalName,
                    writePayload = { /* Empty UTF-8 text file */ },
                )
                NewDocumentKind.CSV -> saver.createNewDocument(
                    parentDir = parentDir,
                    fileName = finalName,
                    writePayload = { /* Empty UTF-8 CSV file */ },
                )
                NewDocumentKind.DOCX -> com.smartfilemaster.pro.docs.DocxDocumentEngine.createEmptyDocx(
                    parentDir = parentDir,
                    fileName = finalName,
                    initialText = "",
                    saver = saver,
                )
                NewDocumentKind.XLSX -> com.smartfilemaster.pro.docs.XlsxDocumentEngine.createEmptyXlsx(
                    parentDir = parentDir,
                    fileName = finalName,
                    sheetName = "Sheet1",
                    saver = saver,
                )
            }
            result
                .onSuccess { created ->
                    _statusMessages.tryEmit(appString(R.string.ui_document_created, created.name))
                    refreshAffectedPanes(currentPath, created.absolutePath)
                    onCreated(created)
                }
                .onFailure { err ->
                    val msg = if (err is FileOperationException) {
                        OperationMessageLocalizer.errorMessage(AppLanguage.localizedContext(getApplication()), err.errorCode, err.message.orEmpty())
                    } else {
                        err.message ?: appString(R.string.ui_document_create_error)
                    }
                    _statusMessages.tryEmit(msg)
                }
        }
    }

    fun renameItem(paneId: PaneId, path: String, newName: String) {
        if (isShowingInstalledApplications(paneId)) return
        val currentPath = getPane(paneId).currentPath
        viewModelScope.launch {
            recoveryJob.join()
            fileRepository.renameItem(path, newName)
                .onSuccess { renamed ->
                    clearSelection(paneId)
                    _statusMessages.tryEmit(appString(R.string.ui_renamed_to, renamed.name))
                    refreshAffectedPanes(currentPath, path, renamed.absolutePath)
                }
                .onFailure { err ->
                    val msg = if (err is FileOperationException) {
                        OperationMessageLocalizer.errorMessage(AppLanguage.localizedContext(getApplication()), err.errorCode, err.message.orEmpty())
                    } else {
                        err.message ?: appString(R.string.ui_rename_error)
                    }
                    _statusMessages.tryEmit(msg)
                }
        }
    }

    fun deletePaths(paneId: PaneId, paths: List<String>) {
        if (isShowingInstalledApplications(paneId)) return
        if (paths.isEmpty()) return
        if (activeOperationJob?.isActive == true) {
            _statusMessages.tryEmit(appString(R.string.ui_operation_busy))
            return
        }

        val capturedPaths = paths.toList()
        val protectedRoots = _storageRoots.value.map { it.path }.toSet()
        operationCancelledFlag.set(false)

        activeOperationJob = viewModelScope.launch {
            try {
                recoveryJob.join()
                val trashResult = fileRepository.moveToTrash(
                    paths = capturedPaths,
                    storageRoots = _storageRoots.value,
                    protectedRoots = protectedRoots,
                    isCancelled = { operationCancelledFlag.get() },
                )
                if (trashResult.succeededPaths.isNotEmpty()) {
                    clearSelection(paneId)
                    reloadPane(paneId)
                    val opposite = oppositePane(paneId)
                    if (!isShowingInstalledApplications(opposite)) {
                        reloadPane(opposite)
                    }
                    _statusMessages.tryEmit(appString(R.string.ui_moved_to_trash, trashResult.succeededPaths.size))
                }
                if (trashResult.unsupportedPaths.isNotEmpty()) {
                    // Never silently fall back to permanent deletion; require separate explicit confirmation
                    _pendingPermanentDeleteUnsupported.value = paneId to trashResult.unsupportedPaths
                } else if (trashResult.failedItems.isNotEmpty()) {
                    _batchResult.value = BatchOperationResult(
                        operationType = com.smartfilemaster.pro.model.OperationType.DELETE,
                        status = if (trashResult.succeededPaths.isEmpty()) OperationStatus.FAILED else OperationStatus.PARTIAL,
                        totalRequested = capturedPaths.size,
                        succeededPaths = trashResult.succeededPaths,
                        failedItems = trashResult.failedItems,
                        summaryMessage = trashResult.failedItems.first().reason,
                    )
                }
            } finally {
                _operationProgress.value = null
            }
        }
    }

    fun dismissPendingPermanentDeleteUnsupported() {
        _pendingPermanentDeleteUnsupported.value = null
    }

    fun confirmPermanentDeleteUnsupported() {
        val pending = _pendingPermanentDeleteUnsupported.value ?: return
        _pendingPermanentDeleteUnsupported.value = null
        val (paneId, unsupportedPaths) = pending
        if (unsupportedPaths.isEmpty()) return

        val protectedRoots = _storageRoots.value.map { it.path }.toSet()
        operationCancelledFlag.set(false)
        activeOperationJob = viewModelScope.launch {
            try {
                recoveryJob.join()
                val result = fileRepository.deleteItems(
                    paths = unsupportedPaths,
                    protectedRoots = protectedRoots,
                    isCancelled = { operationCancelledFlag.get() },
                    onProgress = { _operationProgress.value = it },
                )
                handleBatchResult(
                    result = result,
                    sourcePaneToUpdate = paneId,
                    capturedSources = unsupportedPaths,
                    targetDirPath = null,
                    fromCutClipboard = false,
                )
            } finally {
                _operationProgress.value = null
            }
        }
    }

    fun requestMoveToOppositePane(sourcePaneId: PaneId, explicitPaths: List<String>? = null) {
        if (isShowingInstalledApplications(sourcePaneId)) return
        val sourcePane = getPane(sourcePaneId)
        val targetPaneId = oppositePane(sourcePaneId)
        val capturedSources = (explicitPaths ?: sourcePane.selectedPaths.toList()).distinct()
        if (capturedSources.isEmpty()) {
            _statusMessages.tryEmit(appString(R.string.ui_select_items_first))
            return
        }
        val targetDir = filesystemPath(targetPaneId).orEmpty()
        if (targetDir.isBlank()) {
            _statusMessages.tryEmit(appString(R.string.ui_opposite_pane_unavailable))
            return
        }
        val bytes = ExplorerStateHelpers.computeSelectedBytes(
            capturedSources.toSet(),
            (sourcePane.items + sourcePane.searchResults.orEmpty()).distinctBy { it.path },
        )
        _pendingTransferConfirmation.value = PendingTransferConfirmation(
            isMove = true,
            sourcePaneId = sourcePaneId,
            targetPaneId = targetPaneId,
            sourcePaths = capturedSources,
            destinationDirPath = targetDir,
            totalBytes = bytes,
        )
    }

    fun confirmPendingTransfer() {
        val pending = _pendingTransferConfirmation.value ?: return
        _pendingTransferConfirmation.value = null
        launchTransferOperation(
            isMove = pending.isMove,
            sourcePaneId = pending.sourcePaneId,
            sourcePaths = pending.sourcePaths,
            targetDirPath = pending.destinationDirPath,
            fromCutClipboard = false,
        )
    }

    fun dismissPendingTransfer() {
        _pendingTransferConfirmation.value = null
    }

    fun copyToOppositePane(sourcePaneId: PaneId, explicitPaths: List<String>? = null): Job? {
        if (isShowingInstalledApplications(sourcePaneId)) return null
        val sourcePane = getPane(sourcePaneId)
        val capturedSources = (explicitPaths ?: sourcePane.selectedPaths.toList()).distinct()
        val capturedTargetDir = filesystemPath(oppositePane(sourcePaneId)).orEmpty()

        if (capturedSources.isEmpty()) {
            _statusMessages.tryEmit(appString(R.string.ui_select_items_first))
            return null
        }
        if (capturedTargetDir.isBlank()) {
            _statusMessages.tryEmit(appString(R.string.ui_opposite_pane_unavailable))
            return null
        }
        return launchTransferOperation(
            isMove = false,
            sourcePaneId = sourcePaneId,
            sourcePaths = capturedSources,
            targetDirPath = capturedTargetDir,
            fromCutClipboard = false,
        )
    }

    fun moveToOppositePane(sourcePaneId: PaneId, explicitPaths: List<String>? = null): Job? {
        if (isShowingInstalledApplications(sourcePaneId)) return null
        val sourcePane = getPane(sourcePaneId)
        val capturedSources = (explicitPaths ?: sourcePane.selectedPaths.toList()).distinct()
        val capturedTargetDir = filesystemPath(oppositePane(sourcePaneId)).orEmpty()

        if (capturedSources.isEmpty()) {
            _statusMessages.tryEmit(appString(R.string.ui_select_items_first))
            return null
        }
        if (capturedTargetDir.isBlank()) {
            _statusMessages.tryEmit(appString(R.string.ui_opposite_pane_unavailable))
            return null
        }
        return launchTransferOperation(
            isMove = true,
            sourcePaneId = sourcePaneId,
            sourcePaths = capturedSources,
            targetDirPath = capturedTargetDir,
            fromCutClipboard = false,
        )
    }

    private var clipboardGenCounter = 0L

    fun setClipboard(paths: List<String>, isMove: Boolean, paneId: PaneId) {
        val captured = paths.distinct()
        _clipboardState.value = ClipboardState(
            paths = captured,
            isMove = isMove,
            sourcePaneId = paneId,
            generationId = ++clipboardGenCounter,
        )
        clearSelection(paneId)
        _statusMessages.tryEmit(
            if (isMove) appString(R.string.ui_clipboard_cut, captured.size)
            else appString(R.string.ui_clipboard_copy, captured.size)
        )
    }

    fun pasteClipboard(targetPaneId: PaneId): Job? {
        val clip = _clipboardState.value
        val capturedSources = clip.paths.toList()
        if (capturedSources.isEmpty()) return null
        val capturedTargetDir = filesystemPath(targetPaneId).orEmpty()
        if (capturedTargetDir.isBlank()) return null

        return launchTransferOperation(
            isMove = clip.isMove,
            sourcePaneId = clip.sourcePaneId ?: targetPaneId,
            sourcePaths = capturedSources,
            targetDirPath = capturedTargetDir,
            fromCutClipboard = clip.isMove,
        )
    }

    fun clearClipboard() {
        _clipboardState.value = ClipboardState(generationId = ++clipboardGenCounter)
    }

    fun resolveConflict(decision: ConflictDecision) {
        _conflictPrompt.value = null
        pendingConflictDeferred?.complete(decision)
        pendingConflictDeferred = null
    }

    fun cancelActiveOperation() {
        operationCancelledFlag.set(true)
        _operationProgress.value = _operationProgress.value?.copy(isCancelling = true)
        pendingConflictDeferred?.let { deferred ->
            _conflictPrompt.value = null
            deferred.complete(ConflictDecision(ConflictResolution.CANCEL))
            pendingConflictDeferred = null
        }
    }

    fun dismissBatchResult() {
        _batchResult.value = null
    }

    fun dismissRecoveryReport() {
        _recoveryReport.value = null
    }

    private fun launchTransferOperation(
        isMove: Boolean,
        sourcePaneId: PaneId,
        sourcePaths: List<String>,
        targetDirPath: String,
        fromCutClipboard: Boolean,
    ): Job? {
        if (activeOperationJob?.isActive == true) {
            _statusMessages.tryEmit(appString(R.string.ui_operation_busy))
            return null
        }
        val immutableSources = sourcePaths.toList()
        val immutableTargetDir = targetDirPath
        val capturedGenerationId = _clipboardState.value.generationId
        operationCancelledFlag.set(false)

        val job = viewModelScope.launch {
            try {
                recoveryJob.join()
                val resolver: suspend (ConflictPromptState) -> ConflictDecision = { prompt ->
                    val deferred = CompletableDeferred<ConflictDecision>()
                    pendingConflictDeferred = deferred
                    _conflictPrompt.value = prompt
                    deferred.await()
                }

                val result = if (isMove) {
                    fileRepository.moveItems(
                        sourcePaths = immutableSources,
                        targetDirPath = immutableTargetDir,
                        isCancelled = { operationCancelledFlag.get() },
                        conflictResolver = resolver,
                        onProgress = { _operationProgress.value = it },
                    )
                } else {
                    fileRepository.copyItems(
                        sourcePaths = immutableSources,
                        targetDirPath = immutableTargetDir,
                        isCancelled = { operationCancelledFlag.get() },
                        conflictResolver = resolver,
                        onProgress = { _operationProgress.value = it },
                    )
                }

                if (fromCutClipboard) {
                    reconcileCutClipboardAfterMove(immutableSources, result, capturedGenerationId)
                }

                handleBatchResult(
                    result = result,
                    sourcePaneToUpdate = sourcePaneId,
                    capturedSources = immutableSources,
                    targetDirPath = immutableTargetDir,
                    fromCutClipboard = fromCutClipboard,
                )
            } finally {
                _operationProgress.value = null
                _conflictPrompt.value = null
                pendingConflictDeferred = null
            }
        }
        activeOperationJob = job
        return job
    }

    private fun reconcileCutClipboardAfterMove(
        capturedSources: List<String>,
        result: BatchOperationResult,
        capturedGenerationId: Long,
    ) {
        val currentClip = _clipboardState.value
        if (!currentClip.isMove) return
        if (currentClip.generationId != capturedGenerationId) return // Clipboard identity protection: never overwrite newer clipboard
        val succeededSet = result.succeededPaths.toSet()
        // Keep failed, skipped, cancelled, and partial-move sources in cut clipboard
        val remaining = capturedSources.filter { it !in succeededSet }
        _clipboardState.value = if (remaining.isEmpty()) {
            ClipboardState(generationId = currentClip.generationId)
        } else {
            currentClip.copy(paths = remaining, isMove = true)
        }
    }

    private fun handleBatchResult(
        result: BatchOperationResult,
        sourcePaneToUpdate: PaneId,
        capturedSources: List<String>,
        targetDirPath: String?,
        fromCutClipboard: Boolean,
    ) {
        val affected = buildList {
            addAll(capturedSources)
            if (!targetDirPath.isNullOrBlank()) add(targetDirPath)
        }
        refreshAffectedPanes(*affected.toTypedArray())

        val localized = OperationMessageLocalizer.localizeResult(AppLanguage.localizedContext(getApplication()), result)
        if (!fromCutClipboard) {
            if (localized.status == OperationStatus.SUCCESS) {
                clearSelection(sourcePaneToUpdate)
            } else {
                // Keep only unfinished/failed/skipped/cancelled/partial items selected for inspection or retry
                val unfinished = buildSet {
                    addAll(localized.failedItems.map { it.path })
                    addAll(localized.skippedPaths)
                    addAll(localized.cancelledPaths)
                    addAll(localized.partialMoveItems.map { it.sourcePath })
                }
                updatePane(sourcePaneToUpdate) { state ->
                    val kept = state.selectedPaths.filterTo(LinkedHashSet()) { it in unfinished }
                    state.copy(
                        selectedPaths = kept,
                        selectedTotalBytes = ExplorerStateHelpers.computeSelectedBytes(kept, state.items),
                        isSelectionMode = kept.isNotEmpty(),
                    )
                }
            }
        }

        if (localized.status == OperationStatus.SUCCESS) {
            _statusMessages.tryEmit(localized.summaryMessage)
        } else {
            _batchResult.value = localized
        }
    }

    fun refreshAffectedPanes(vararg affectedPaths: String) {
        val affectedList = affectedPaths.filter { it.isNotBlank() }
        if (affectedList.isEmpty()) return

        for (paneId in listOf(PaneId.A, PaneId.B)) {
            val pane = getPane(paneId)
            val current = pane.currentPath
            if (current.isBlank()) continue
            if (ExplorerStateHelpers.isPaneAffectedByPaths(current, affectedList)) {
                val dirFile = File(current)
                if (!dirFile.exists() || !dirFile.isDirectory || !dirFile.canRead()) {
                    val (fallbackPath, fallbackRoot) = ExplorerStateHelpers.findNearestAccessibleDirectory(
                        path = current,
                        roots = _storageRoots.value,
                        fallbackRoot = _storageRoots.value.firstOrNull { it.isAccessible },
                    )
                    if (fallbackPath.isNotBlank()) {
                        launchDirectoryLoad(
                            paneId = paneId,
                            path = fallbackPath,
                            root = fallbackRoot,
                            pushHistory = false,
                        )
                    }
                } else {
                    reloadPane(paneId)
                }
            }
        }
    }

    fun compressPaths(paneId: PaneId, paths: List<String>, archiveName: String) {
        if (isShowingInstalledApplications(paneId)) return
        if (paths.isEmpty()) return
        if (activeOperationJob?.isActive == true) {
            _statusMessages.tryEmit(appString(R.string.ui_operation_busy))
            return
        }
        val currentDir = getPane(paneId).currentPath
        val cleanZipName = if (archiveName.endsWith(".zip", ignoreCase = true)) {
            archiveName
        } else {
            "$archiveName.zip"
        }
        val destZip = File(currentDir, cleanZipName).absolutePath
        operationCancelledFlag.set(false)
        activeOperationJob = viewModelScope.launch {
            try {
                recoveryJob.join()
                fileRepository.compressToZip(
                    sourcePaths = paths,
                    destZipPath = destZip,
                    isCancelled = { operationCancelledFlag.get() },
                    onProgress = { _operationProgress.value = it },
                ).onSuccess { file ->
                    clearSelection(paneId)
                    _statusMessages.tryEmit(appString(R.string.ui_archive_created, file.name))
                    refreshAffectedPanes(currentDir, file.absolutePath)
                }.onFailure {
                    _statusMessages.tryEmit(if (it is com.smartfilemaster.pro.data.ArchiveCancelledException) appString(R.string.ui_archive_creation_cancelled) else it.message ?: appString(R.string.ui_archive_creation_failed))
                }
            } finally {
                _operationProgress.value = null
                activeOperationJob = null
            }
        }
    }

    suspend fun listArchiveEntries(archivePath: String, password: String? = null): Result<List<com.smartfilemaster.pro.data.ArchiveEntry>> =
        fileRepository.listArchiveEntries(archivePath, password)

    suspend fun previewArchiveEntry(
        archivePath: String,
        entry: com.smartfilemaster.pro.data.ArchiveEntry,
        cacheDirectory: File,
        password: String?,
    ): Result<com.smartfilemaster.pro.model.FileItem> = withContext(Dispatchers.IO) {
        fileRepository.extractArchive(
            archivePath, cacheDirectory.absolutePath, setOf(entry.name), password,
            maxSelectedBytes = 32L * 1024 * 1024,
        ).mapCatching { output ->
            val root = output.canonicalFile
            val preview = File(root, entry.name).canonicalFile
            check(preview.path.startsWith(root.path + File.separator) && preview.isFile && preview.setReadOnly())
            fileRepository.buildFileItem(preview)
        }
    }

    fun extractArchive(
        paneId: PaneId,
        archivePath: String,
        destinationDirectory: String = getPane(paneId).currentPath,
        selectedEntries: Set<String>? = null,
        password: String? = null,
    ) {
        if (isShowingInstalledApplications(paneId)) return
        if (activeOperationJob?.isActive == true) {
            _statusMessages.tryEmit(appString(R.string.ui_operation_busy))
            return
        }
        operationCancelledFlag.set(false)
        activeOperationJob = viewModelScope.launch {
            try {
                recoveryJob.join()
                fileRepository.extractArchive(
                    archivePath = archivePath,
                    destDirPath = destinationDirectory,
                    selectedEntries = selectedEntries,
                    password = password,
                    isCancelled = { operationCancelledFlag.get() },
                    onProgress = { _operationProgress.value = it },
                ).onSuccess { folder ->
                    _statusMessages.tryEmit(appString(R.string.ui_archive_extracted, folder.name))
                    refreshAffectedPanes(destinationDirectory, folder.absolutePath)
                }.onFailure {
                    _statusMessages.tryEmit(if (it is com.smartfilemaster.pro.data.ArchiveCancelledException) appString(R.string.ui_archive_extraction_cancelled) else it.message ?: appString(R.string.ui_archive_extraction_failed))
                }
            } finally {
                _operationProgress.value = null
                activeOperationJob = null
            }
        }
    }

    fun extractZip(paneId: PaneId, zipPath: String) = extractArchive(paneId, zipPath)

    suspend fun loadDetails(path: String): FileDetails? {
        return fileRepository.getFileDetails(path).getOrNull()
    }

    fun toggleFavorite(path: String) {
        viewModelScope.launch {
            val wasFav = favorites.value.contains(path)
            settingsRepository.toggleFavorite(path)
            _statusMessages.tryEmit(if (wasFav) appString(R.string.ui_removed_favorite) else appString(R.string.ui_added_favorite))
        }
    }

    fun updateSort(
        field: SortField,
        order: SortOrder,
        paneId: PaneId = _activePaneId.value,
        applyToBoth: Boolean = false,
    ) {
        val targetPanes = if (applyToBoth) listOf(PaneId.A, PaneId.B) else listOf(paneId)
        for (target in targetPanes) {
            updatePane(target) { it.copy(sortField = field, sortOrder = order) }
        }
        viewModelScope.launch {
            if (applyToBoth) {
                settingsRepository.setSort(field, order)
            } else {
                settingsRepository.setPaneSort(paneId, field, order)
            }
        }
        for (target in targetPanes) {
            reloadPane(target)
        }
    }

    fun togglePaneViewMode(paneId: PaneId) {
        val current = getPane(paneId).viewMode
        val next = if (current == PaneViewMode.LIST) PaneViewMode.COMPACT else PaneViewMode.LIST
        setPaneViewMode(paneId, next)
    }

    fun setPaneViewMode(paneId: PaneId, viewMode: PaneViewMode) {
        updatePane(paneId) { it.copy(viewMode = viewMode) }
        viewModelScope.launch { settingsRepository.setPaneViewMode(paneId, viewMode) }
    }

    fun toggleHiddenFiles(show: Boolean) {
        viewModelScope.launch {
            settingsRepository.setShowHiddenFiles(show)
            reloadPane(PaneId.A)
            reloadPane(PaneId.B)
        }
    }

    fun getPane(paneId: PaneId): PaneState = if (paneId == PaneId.A) _paneA.value else _paneB.value

    private fun updatePane(paneId: PaneId, transform: (PaneState) -> PaneState) {
        if (paneId == PaneId.A) {
            _paneA.value = transform(_paneA.value)
        } else {
            _paneB.value = transform(_paneB.value)
        }
    }

    private fun launchDirectoryLoad(
        paneId: PaneId,
        path: String,
        root: StorageRoot?,
        pushHistory: Boolean,
        overrideBackStack: List<String>? = null,
        overrideForwardStack: List<String>? = null,
        targetScrollPosition: PaneScrollPosition? = null,
        preserveItemsDuringLoad: Boolean = false,
    ): Job {
        paneLoadJobs[paneId]?.cancel()
        val job = viewModelScope.launch {
            loadDirectorySync(
                paneId = paneId,
                path = path,
                root = root,
                pushHistory = pushHistory,
                overrideBackStack = overrideBackStack,
                overrideForwardStack = overrideForwardStack,
                targetScrollPosition = targetScrollPosition,
                preserveItemsDuringLoad = preserveItemsDuringLoad,
                persistPath = true,
            )
        }
        paneLoadJobs[paneId] = job
        return job
    }

    internal suspend fun loadDirectorySync(
        paneId: PaneId,
        path: String,
        root: StorageRoot?,
        pushHistory: Boolean,
        overrideBackStack: List<String>? = null,
        overrideForwardStack: List<String>? = null,
        targetScrollPosition: PaneScrollPosition? = null,
        preserveItemsDuringLoad: Boolean = false,
        persistPath: Boolean = true,
    ) {
        val requestSeq = (paneLoadSeq[paneId] ?: 0L) + 1L
        paneLoadSeq[paneId] = requestSeq

        val currentPane = getPane(paneId)
        val sameDirectoryRefresh = currentPane.currentPath == path
        if (currentPane.currentPath.isNotEmpty() && !sameDirectoryRefresh) {
            scrollPositionsByPaneAndPath[paneId]?.put(currentPane.currentPath, currentPane.scrollPosition)
        }

        val newBackStack = when {
            overrideBackStack != null -> overrideBackStack
            pushHistory && currentPane.currentPath.isNotEmpty() && currentPane.currentPath != path ->
                (currentPane.backStack + currentPane.currentPath).takeLast(32)
            else -> currentPane.backStack
        }
        val newForwardStack = when {
            overrideForwardStack != null -> overrideForwardStack
            pushHistory && currentPane.currentPath.isNotEmpty() && currentPane.currentPath != path -> emptyList()
            else -> currentPane.forwardStack
        }
        val desiredScroll = targetScrollPosition
            ?: if (sameDirectoryRefresh) currentPane.scrollPosition
            else scrollPositionsByPaneAndPath[paneId]?.get(path) ?: PaneScrollPosition()

        if (!preserveItemsDuringLoad) {
            updatePane(paneId) {
                it.copy(
                    isLoading = true,
                    errorMessage = null,
                )
            }
        }

        val showHidden = settings.value.showHiddenFiles
        val sortField = currentPane.sortField
        val sortOrder = currentPane.sortOrder

        val result = fileRepository.listDirectory(
            path = path,
            showHidden = showHidden,
            sortField = sortField,
            sortOrder = sortOrder,
        )

        beforeApplyDirectoryLoadHook?.invoke(paneId, path)

        // Discard stale asynchronous load if a newer request for this pane was launched!
        if (paneLoadSeq[paneId] != requestSeq) {
            return
        }

        result.onSuccess { items ->
            val (reconciledSelection, selectedBytes) = if (sameDirectoryRefresh) {
                ExplorerStateHelpers.reconcileSelection(getPane(paneId).selectedPaths, items)
            } else {
                emptySet<String>() to 0L
            }
            updatePane(paneId) {
                it.copy(
                    currentPath = path,
                    rootTitle = root?.title ?: it.rootTitle.ifEmpty { appString(R.string.ui_storage_label) },
                    rootPath = root?.path ?: it.rootPath.ifEmpty { path },
                    items = items,
                    selectedPaths = reconciledSelection,
                    selectedTotalBytes = selectedBytes,
                    isSelectionMode = reconciledSelection.isNotEmpty(),
                    isLoading = false,
                    errorMessage = null,
                    backStack = newBackStack,
                    forwardStack = newForwardStack,
                    scrollPosition = desiredScroll,
                )
            }
            if (persistPath) {
                settingsRepository.setPanePath(paneId, path)
            }
        }.onFailure { err ->
            updatePane(paneId) {
                it.copy(
                    isLoading = false,
                    errorMessage = err.message ?: appString(R.string.ui_folder_open_error),
                )
            }
        }
    }

    private fun findMatchingRoot(path: String): StorageRoot? {
        return ExplorerStateHelpers.findMatchingRoot(path, _storageRoots.value)
    }

    private fun findNearestRootOrFallback(paneId: PaneId): StorageRoot? {
        val currentRootPath = getPane(paneId).rootPath
        return _storageRoots.value.firstOrNull { it.isAccessible && it.path == currentRootPath }
            ?: _storageRoots.value.firstOrNull { it.isAccessible }
    }
}
