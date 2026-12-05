package com.smartfilemaster.pro

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.smartfilemaster.pro.data.FileRepository
import com.smartfilemaster.pro.data.SettingsRepository
import com.smartfilemaster.pro.model.ConflictDecision
import com.smartfilemaster.pro.model.ConflictResolution
import com.smartfilemaster.pro.model.ExplorerDisplayMode
import com.smartfilemaster.pro.model.PaneId
import com.smartfilemaster.pro.model.PaneOrder
import com.smartfilemaster.pro.model.PaneViewMode
import com.smartfilemaster.pro.model.SortField
import com.smartfilemaster.pro.model.SortOrder
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.model.orderedPaneIds
import com.smartfilemaster.pro.viewmodel.ExplorerStateHelpers
import com.smartfilemaster.pro.viewmodel.ExplorerViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import kotlin.io.path.createTempDirectory

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExplorerViewModelPhase02Test {

    private lateinit var app: Application
    private lateinit var tempWorkspace: File
    private lateinit var rootADir: File
    private lateinit var rootBDir: File
    private lateinit var rootA: StorageRoot
    private lateinit var rootB: StorageRoot
    private lateinit var fileRepository: FileRepository
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var viewModelStore: ViewModelStore
    private var vmSequence: Int = 0

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        tempWorkspace = createTempDirectory("phase02_explorer_test").toFile()
        rootADir = File(tempWorkspace, "rootA").apply { mkdirs() }
        rootBDir = File(tempWorkspace, "rootB").apply { mkdirs() }

        rootA = StorageRoot(
            id = "internal",
            title = "التخزين الداخلي",
            path = rootADir.absolutePath,
            totalBytes = 1_000_000L,
            availableBytes = 800_000L,
            isRemovable = false,
        )
        rootB = StorageRoot(
            id = "sd",
            title = "بطاقة الذاكرة (SD)",
            path = rootBDir.absolutePath,
            totalBytes = 2_000_000L,
            availableBytes = 1_500_000L,
            isRemovable = true,
        )

        fileRepository = FileRepository(app)
        settingsRepository = SettingsRepository(app)
        viewModelStore = ViewModelStore()
        vmSequence = 0
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        shadowOf(app.mainLooper).idle()
        tempWorkspace.deleteRecursively()
    }

    private fun createManagedViewModel(): ExplorerViewModel {
        val key = "vm_${++vmSequence}"
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ExplorerViewModel(app, fileRepository, settingsRepository) as T
            }
        }
        return ViewModelProvider(viewModelStore, factory)[key, ExplorerViewModel::class.java]
    }

    private fun createInitializedViewModel(): ExplorerViewModel {
        val vm = createManagedViewModel()
        awaitCondition { vm.initJob.isCompleted }
        vm.overrideStorageRootsForTest(listOf(rootA, rootB))
        vm.switchStorageRoot(PaneId.B, rootB)
        vm.switchStorageRoot(PaneId.A, rootA)
        awaitCondition {
            vm.paneA.value.currentPath == rootA.path &&
                !vm.paneA.value.isLoading &&
                vm.paneB.value.currentPath == rootB.path &&
                !vm.paneB.value.isLoading
        }
        return vm
    }

    @Test
    fun installedApplicationsLocationPreservesBothFilesystemPanesAndBlocksFileDestinations() {
        val vm = createInitializedViewModel()
        val folder = File(rootBDir, "Downloads").apply { mkdir() }
        File(folder, "visible.txt").writeText("visible")
        File(folder, "subfolder").mkdir()
        vm.openDirectory(PaneId.B, folder.absolutePath)
        awaitCondition { vm.paneB.value.currentPath == folder.absolutePath && !vm.paneB.value.isLoading }
        vm.updateScrollPosition(PaneId.B, 1, 5)

        vm.openInstalledApplications(PaneId.A)
        assertEquals(setOf(PaneId.A), vm.installedApplicationPanes.value)
        assertNull(vm.filesystemPath(PaneId.A))
        assertEquals(folder.absolutePath, vm.filesystemPath(PaneId.B))
        assertEquals(setOf("visible.txt", "subfolder"), vm.paneB.value.items.map { it.name }.toSet())

        vm.createFolder(PaneId.A, "must-not-exist")
        assertNull(vm.copyToOppositePane(PaneId.B, listOf(File(folder, "visible.txt").absolutePath)))
        vm.openInstalledApplications(PaneId.B)
        assertEquals(setOf(PaneId.A, PaneId.B), vm.installedApplicationPanes.value)
        assertTrue(vm.navigateBack(PaneId.B))
        assertEquals(folder.absolutePath, vm.filesystemPath(PaneId.B))
        assertEquals(1, vm.paneB.value.scrollPosition.firstVisibleItemIndex)
        assertTrue(vm.isShowingInstalledApplications(PaneId.A))
        assertFalse(File(rootADir, "must-not-exist").exists())
    }

    @Test
    fun unavailableStorageRootCannotReplaceCurrentPane() {
        val vm = createInitializedViewModel()
        val unavailable = rootB.copy(isAccessible = false, isReadOnly = true)
        vm.overrideStorageRootsForTest(listOf(rootA, unavailable))
        vm.switchStorageRoot(PaneId.A, unavailable)
        assertEquals(rootA.path, vm.filesystemPath(PaneId.A))
        assertFalse(ExplorerStateHelpers.isPathWithinAccessibleRoots(rootB.path, listOf(rootA, unavailable)))
    }

    private fun awaitCondition(timeoutMs: Long = 8_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(app.mainLooper).idle()
            if (predicate()) return
            Thread.sleep(15L)
        }
        shadowOf(app.mainLooper).idle()
        assertTrue("Timed out waiting for async condition", predicate())
    }

    @Test
    fun `01 independent pane A and B directory navigation`() {
        val dirA1 = File(rootADir, "folderA1").apply { mkdirs() }
        val dirA2 = File(dirA1, "nestedA").apply { mkdirs() }
        File(dirA2, "insideA.txt").writeText("A")
        val dirB1 = File(rootBDir, "folderB1").apply { mkdirs() }
        File(dirB1, "insideB.txt").writeText("B")

        val vm = createInitializedViewModel()
        vm.openDirectory(PaneId.A, dirA1.absolutePath)
        awaitCondition { vm.paneA.value.currentPath == dirA1.absolutePath && !vm.paneA.value.isLoading }

        vm.openDirectory(PaneId.A, dirA2.absolutePath)
        awaitCondition { vm.paneA.value.currentPath == dirA2.absolutePath && !vm.paneA.value.isLoading }

        assertEquals(rootB.path, vm.paneB.value.currentPath)

        vm.openDirectory(PaneId.B, dirB1.absolutePath)
        awaitCondition { vm.paneB.value.currentPath == dirB1.absolutePath && !vm.paneB.value.isLoading }

        assertEquals(dirA2.absolutePath, vm.paneA.value.currentPath)
        assertEquals(listOf("insideA.txt"), vm.paneA.value.items.map { it.name })
        assertEquals(listOf("insideB.txt"), vm.paneB.value.items.map { it.name })
    }

    @Test
    fun `02 independent pane selections and selected byte totals`() {
        val fileA = File(rootADir, "docA.txt").apply { writeBytes(ByteArray(120)) }
        val fileB = File(rootBDir, "docB.txt").apply { writeBytes(ByteArray(340)) }

        val vm = createInitializedViewModel()
        vm.enterSelectionMode(PaneId.A, fileA.absolutePath)

        assertTrue(vm.paneA.value.isSelectionMode)
        assertEquals(setOf(fileA.absolutePath), vm.paneA.value.selectedPaths)
        assertEquals(120L, vm.paneA.value.selectedTotalBytes)
        assertFalse(vm.paneB.value.isSelectionMode)
        assertTrue(vm.paneB.value.selectedPaths.isEmpty())

        vm.enterSelectionMode(PaneId.B, fileB.absolutePath)
        assertEquals(setOf(fileA.absolutePath), vm.paneA.value.selectedPaths)
        assertEquals(setOf(fileB.absolutePath), vm.paneB.value.selectedPaths)
        assertEquals(340L, vm.paneB.value.selectedTotalBytes)

        vm.clearSelection(PaneId.A)
        assertFalse(vm.paneA.value.isSelectionMode)
        assertTrue(vm.paneB.value.isSelectionMode)
        assertEquals(setOf(fileB.absolutePath), vm.paneB.value.selectedPaths)
    }

    @Test
    fun `03 independent pane back and forward navigation stacks with scroll position`() {
        val a1 = File(rootADir, "step1").apply { mkdirs() }
        val a2 = File(a1, "step2").apply { mkdirs() }
        val b1 = File(rootBDir, "branchB").apply { mkdirs() }

        val vm = createInitializedViewModel()
        vm.updateScrollPosition(PaneId.A, 4, 28)

        vm.openDirectory(PaneId.A, a1.absolutePath)
        awaitCondition { vm.paneA.value.currentPath == a1.absolutePath && !vm.paneA.value.isLoading }
        vm.updateScrollPosition(PaneId.A, 7, 14)

        vm.openDirectory(PaneId.A, a2.absolutePath)
        awaitCondition { vm.paneA.value.currentPath == a2.absolutePath && !vm.paneA.value.isLoading }

        vm.openDirectory(PaneId.B, b1.absolutePath)
        awaitCondition { vm.paneB.value.currentPath == b1.absolutePath && !vm.paneB.value.isLoading }

        assertTrue(vm.navigateBack(PaneId.A))
        awaitCondition { vm.paneA.value.currentPath == a1.absolutePath && !vm.paneA.value.isLoading }
        assertEquals(7, vm.paneA.value.scrollPosition.firstVisibleItemIndex)
        assertEquals(14, vm.paneA.value.scrollPosition.firstVisibleItemScrollOffset)
        assertEquals(listOf(a2.absolutePath), vm.paneA.value.forwardStack)
        // Pane B history must remain untouched
        assertEquals(b1.absolutePath, vm.paneB.value.currentPath)
        assertTrue(vm.paneB.value.forwardStack.isEmpty())

        assertTrue(vm.navigateForward(PaneId.A))
        awaitCondition { vm.paneA.value.currentPath == a2.absolutePath && !vm.paneA.value.isLoading }
        assertTrue(vm.paneA.value.forwardStack.isEmpty())
    }

    @Test
    fun `04 independent pane search states`() {
        File(rootADir, "annual_report.pdf").writeText("r")
        File(rootADir, "other.txt").writeText("o")
        File(rootBDir, "vacation_photo.jpg").writeText("p")

        val vm = createInitializedViewModel()
        vm.toggleSearch(PaneId.A)
        vm.updateSearchQuery("annual_report", PaneId.A)
        awaitCondition { !vm.paneA.value.isSearching && vm.paneA.value.searchResults != null }

        vm.toggleSearch(PaneId.B)
        vm.updateSearchQuery("vacation_photo", PaneId.B)
        awaitCondition { !vm.paneB.value.isSearching && vm.paneB.value.searchResults != null }

        assertTrue(vm.paneA.value.isSearchActive)
        assertEquals("annual_report", vm.paneA.value.searchQuery)
        assertEquals(listOf("annual_report.pdf"), vm.paneA.value.searchResults?.map { it.name })

        assertTrue(vm.paneB.value.isSearchActive)
        assertEquals("vacation_photo", vm.paneB.value.searchQuery)
        assertEquals(listOf("vacation_photo.jpg"), vm.paneB.value.searchResults?.map { it.name })

        vm.clearSearch(PaneId.B)
        assertFalse(vm.paneB.value.isSearchActive)
        assertTrue(vm.paneA.value.isSearchActive)
        assertEquals("annual_report", vm.paneA.value.searchQuery)
    }

    @Test
    fun `05 independent pane sorting states`() {
        File(rootADir, "small.txt").writeBytes(ByteArray(10))
        File(rootADir, "large.txt").writeBytes(ByteArray(500))
        File(rootBDir, "zeta.txt").writeBytes(ByteArray(5))
        File(rootBDir, "alpha.txt").writeBytes(ByteArray(900))

        val vm = createInitializedViewModel()
        vm.updateSort(SortField.SIZE, SortOrder.DESC, PaneId.A, applyToBoth = false)
        awaitCondition {
            !vm.paneA.value.isLoading &&
                vm.paneA.value.items.firstOrNull()?.name == "large.txt"
        }

        vm.updateSort(SortField.NAME, SortOrder.ASC, PaneId.B, applyToBoth = false)
        awaitCondition {
            !vm.paneB.value.isLoading &&
                vm.paneB.value.items.firstOrNull()?.name == "alpha.txt"
        }

        assertEquals(SortField.SIZE, vm.paneA.value.sortField)
        assertEquals(SortOrder.DESC, vm.paneA.value.sortOrder)
        assertEquals(listOf("large.txt", "small.txt"), vm.paneA.value.items.map { it.name })

        assertEquals(SortField.NAME, vm.paneB.value.sortField)
        assertEquals(SortOrder.ASC, vm.paneB.value.sortOrder)
        assertEquals(listOf("alpha.txt", "zeta.txt"), vm.paneB.value.items.map { it.name })
    }

    @Test
    fun `06 switching active panes updates activePaneId and persists preference`() {
        val vm = createInitializedViewModel()
        assertEquals(PaneId.A, vm.activePaneId.value)

        vm.setActivePane(PaneId.B)
        assertEquals(PaneId.B, vm.activePaneId.value)
        awaitCondition {
            runBlocking(Dispatchers.IO) {
                settingsRepository.explorerPrefsFlow.first().activePaneId == PaneId.B
            }
        }

        vm.switchSinglePaneTo(PaneId.A)
        assertEquals(PaneId.A, vm.activePaneId.value)
        assertEquals(ExplorerDisplayMode.SINGLE_PANE, vm.displayMode.value)
    }

    @Test
    fun `07 swapping pane positions preserves logical identity and independent state`() {
        val aDir = File(rootADir, "alphaDir").apply { mkdirs() }
        val bDir = File(rootBDir, "betaDir").apply { mkdirs() }
        val aFile = File(aDir, "a.txt").apply { writeText("A") }
        File(bDir, "b.txt").writeText("B")

        val vm = createInitializedViewModel()
        vm.openDirectory(PaneId.A, aDir.absolutePath)
        vm.openDirectory(PaneId.B, bDir.absolutePath)
        awaitCondition {
            vm.paneA.value.currentPath == aDir.absolutePath &&
                vm.paneB.value.currentPath == bDir.absolutePath &&
                !vm.paneA.value.isLoading && !vm.paneB.value.isLoading
        }
        vm.enterSelectionMode(PaneId.A, aFile.absolutePath)
        vm.updateSort(SortField.DATE, SortOrder.DESC, PaneId.B)

        assertEquals(PaneOrder.A_FIRST, vm.paneOrder.value)
        assertEquals(listOf(PaneId.A, PaneId.B), orderedPaneIds(vm.paneOrder.value))

        vm.swapPanes()
        assertEquals(PaneOrder.B_FIRST, vm.paneOrder.value)
        assertEquals(listOf(PaneId.B, PaneId.A), orderedPaneIds(vm.paneOrder.value))

        // Logical PaneId.A and PaneId.B retain all their own paths, selections, and sort state
        assertEquals(aDir.absolutePath, vm.paneA.value.currentPath)
        assertEquals(setOf(aFile.absolutePath), vm.paneA.value.selectedPaths)
        assertEquals(bDir.absolutePath, vm.paneB.value.currentPath)
        assertEquals(SortField.DATE, vm.paneB.value.sortField)
        assertTrue(vm.paneB.value.selectedPaths.isEmpty())
    }

    @Test
    fun `08 maximizing and restoring a pane`() {
        val vm = createInitializedViewModel()
        vm.setDisplayMode(ExplorerDisplayMode.DUAL_PANE)
        assertNull(vm.maximizedPane.value)

        vm.toggleMaximizePane(PaneId.B)
        assertEquals(PaneId.B, vm.maximizedPane.value)
        assertEquals(PaneId.B, vm.activePaneId.value)

        vm.restoreDualPane()
        assertNull(vm.maximizedPane.value)
        assertEquals(ExplorerDisplayMode.DUAL_PANE, vm.displayMode.value)
    }

    @Test
    fun `09 restoring both pane directories and preferences across restart`() {
        val dirA = File(rootADir, "savedA").apply { mkdirs() }
        val dirB = File(rootBDir, "savedB").apply { mkdirs() }
        File(dirA, "fileA.txt").writeText("A")
        File(dirB, "fileB.txt").writeText("B")

        val vm1 = createInitializedViewModel()
        vm1.setDisplayMode(ExplorerDisplayMode.DUAL_PANE)
        vm1.openDirectory(PaneId.A, dirA.absolutePath)
        vm1.openDirectory(PaneId.B, dirB.absolutePath)
        awaitCondition {
            vm1.paneA.value.currentPath == dirA.absolutePath &&
                vm1.paneB.value.currentPath == dirB.absolutePath &&
                !vm1.paneA.value.isLoading && !vm1.paneB.value.isLoading
        }
        vm1.swapPanes()
        vm1.setActivePane(PaneId.B)
        vm1.setPaneViewMode(PaneId.A, PaneViewMode.COMPACT)
        vm1.updateSort(SortField.SIZE, SortOrder.DESC, PaneId.B)
        vm1.updateSplitFraction(0.38f, persist = true)
        vm1.enterSelectionMode(PaneId.A, File(dirA, "fileA.txt").absolutePath)

        awaitCondition {
            runBlocking(Dispatchers.IO) {
                val prefs = settingsRepository.explorerPrefsFlow.first()
                prefs.paneAPath == dirA.absolutePath &&
                    prefs.paneBPath == dirB.absolutePath &&
                    prefs.paneOrder == PaneOrder.B_FIRST &&
                    prefs.displayMode == ExplorerDisplayMode.DUAL_PANE &&
                    prefs.paneBSortField == SortField.SIZE &&
                    prefs.paneAViewMode == PaneViewMode.COMPACT &&
                    prefs.splitFraction == 0.38f
            }
        }

        // Recreate ViewModel simulating app restart
        val vm2 = createManagedViewModel()
        awaitCondition { vm2.initJob.isCompleted }
        var restoreDone = false
        val restoreThread = Thread {
            runBlocking(Dispatchers.IO) {
                vm2.restoreFromRoots(listOf(rootA, rootB))
                restoreDone = true
            }
        }
        restoreThread.start()
        awaitCondition { restoreDone && !vm2.paneA.value.isLoading && !vm2.paneB.value.isLoading }
        assertEquals(dirA.absolutePath, vm2.paneA.value.currentPath)
        assertEquals(dirB.absolutePath, vm2.paneB.value.currentPath)
        assertEquals(ExplorerDisplayMode.DUAL_PANE, vm2.displayMode.value)
        assertEquals(PaneOrder.B_FIRST, vm2.paneOrder.value)
        assertEquals(PaneId.B, vm2.activePaneId.value)
        assertEquals(PaneViewMode.COMPACT, vm2.paneA.value.viewMode)
        assertEquals(SortField.SIZE, vm2.paneB.value.sortField)
        assertEquals(0.38f, vm2.splitFraction.value, 0.001f)
        // Transient selection & cut clipboard must NOT be restored
        assertTrue(vm2.paneA.value.selectedPaths.isEmpty())
        assertFalse(vm2.paneA.value.isSelectionMode)
    }

    @Test
    fun `10 inaccessible or deleted saved directories fall back cleanly to nearest parent or root`() {
        val parentExisting = File(rootADir, "existingParent").apply { mkdirs() }
        val deletedLeaf = File(parentExisting, "deletedChild/deepLeaf")

        val resolvedParent = ExplorerStateHelpers.resolveAccessibleRestorePath(
            savedPath = deletedLeaf.absolutePath,
            roots = listOf(rootA, rootB),
            fallbackRoot = rootA,
        )
        assertEquals(parentExisting.absolutePath, resolvedParent.first)
        assertEquals(rootA.id, resolvedParent.second.id)

        val outsideRemovedRoot = File(tempWorkspace, "removed_sd_card/photos")
        val resolvedFallback = ExplorerStateHelpers.resolveAccessibleRestorePath(
            savedPath = outsideRemovedRoot.absolutePath,
            roots = listOf(rootA),
            fallbackRoot = rootA,
        )
        assertEquals(rootA.path, resolvedFallback.first)
        assertEquals(rootA.id, resolvedFallback.second.id)
    }

    @Test
    fun `11 copying from pane A to pane B`() {
        val srcFile = File(rootADir, "copy_from_a.txt").apply { writeText("Hello from A") }
        val destDir = File(rootBDir, "destB").apply { mkdirs() }

        val vm = createInitializedViewModel()
        vm.openDirectory(PaneId.B, destDir.absolutePath)
        awaitCondition { vm.paneB.value.currentPath == destDir.absolutePath && !vm.paneB.value.isLoading }

        vm.enterSelectionMode(PaneId.A, srcFile.absolutePath)
        val job = vm.copyToOppositePane(PaneId.A)
        assertNotNull(job)
        awaitCondition {
            job!!.isCompleted &&
                vm.isPaneLoadIdle(PaneId.A) &&
                vm.isPaneLoadIdle(PaneId.B) &&
                !vm.paneB.value.isLoading
        }

        val copiedFile = File(destDir, "copy_from_a.txt")
        assertTrue(srcFile.exists())
        assertTrue(copiedFile.exists())
        assertEquals("Hello from A", copiedFile.readText())
        assertTrue(vm.paneB.value.items.any { it.path == copiedFile.absolutePath })
        assertFalse(vm.paneA.value.isSelectionMode)
    }

    @Test
    fun `12 copying from pane B to pane A`() {
        val srcFile = File(rootBDir, "copy_from_b.txt").apply { writeText("Hello from B") }
        val destDir = File(rootADir, "destA").apply { mkdirs() }

        val vm = createInitializedViewModel()
        vm.openDirectory(PaneId.A, destDir.absolutePath)
        awaitCondition { vm.paneA.value.currentPath == destDir.absolutePath && !vm.paneA.value.isLoading }

        vm.enterSelectionMode(PaneId.B, srcFile.absolutePath)
        val job = vm.copyToOppositePane(PaneId.B)
        assertNotNull(job)
        awaitCondition {
            job!!.isCompleted &&
                vm.isPaneLoadIdle(PaneId.A) &&
                vm.isPaneLoadIdle(PaneId.B) &&
                !vm.paneA.value.isLoading
        }

        val copiedFile = File(destDir, "copy_from_b.txt")
        assertTrue(srcFile.exists())
        assertTrue(copiedFile.exists())
        assertEquals("Hello from B", copiedFile.readText())
        assertTrue(vm.paneA.value.items.any { it.path == copiedFile.absolutePath })
    }

    @Test
    fun `13 moving from pane A to pane B via confirmation removes source and refreshes both`() {
        val srcFile = File(rootADir, "move_from_a.txt").apply { writeText("Move A->B") }
        val destDir = File(rootBDir, "targetB").apply { mkdirs() }

        val vm = createInitializedViewModel()
        vm.openDirectory(PaneId.B, destDir.absolutePath)
        awaitCondition { vm.paneB.value.currentPath == destDir.absolutePath && !vm.paneB.value.isLoading }

        vm.enterSelectionMode(PaneId.A, srcFile.absolutePath)
        vm.requestMoveToOppositePane(PaneId.A)
        val pending = vm.pendingTransferConfirmation.value
        assertNotNull(pending)
        assertEquals(PaneId.A, pending!!.sourcePaneId)
        assertEquals(PaneId.B, pending.targetPaneId)
        assertEquals(destDir.absolutePath, pending.destinationDirPath)

        vm.confirmPendingTransfer()
        assertNull(vm.pendingTransferConfirmation.value)

        val movedDest = File(destDir, "move_from_a.txt")
        awaitCondition {
            movedDest.exists() &&
                !srcFile.exists() &&
                vm.isPaneLoadIdle(PaneId.A) &&
                vm.isPaneLoadIdle(PaneId.B) &&
                !vm.paneA.value.isLoading &&
                !vm.paneB.value.isLoading
        }

        assertEquals("Move A->B", movedDest.readText())
        assertFalse(vm.paneA.value.items.any { it.name == "move_from_a.txt" })
        assertTrue(vm.paneB.value.items.any { it.path == movedDest.absolutePath })
    }

    @Test
    fun `14 moving from pane B to pane A`() {
        val srcFile = File(rootBDir, "move_from_b.txt").apply { writeText("Move B->A") }
        val destDir = File(rootADir, "targetA").apply { mkdirs() }

        val vm = createInitializedViewModel()
        vm.openDirectory(PaneId.A, destDir.absolutePath)
        awaitCondition { vm.paneA.value.currentPath == destDir.absolutePath && !vm.paneA.value.isLoading }

        vm.enterSelectionMode(PaneId.B, srcFile.absolutePath)
        vm.requestMoveToOppositePane(PaneId.B)
        val pending = vm.pendingTransferConfirmation.value
        assertNotNull(pending)
        assertEquals(PaneId.B, pending!!.sourcePaneId)
        assertEquals(PaneId.A, pending.targetPaneId)
        assertEquals(destDir.absolutePath, pending.destinationDirPath)

        vm.confirmPendingTransfer()

        val movedDest = File(destDir, "move_from_b.txt")
        awaitCondition {
            movedDest.exists() &&
                !srcFile.exists() &&
                vm.isPaneLoadIdle(PaneId.A) &&
                vm.isPaneLoadIdle(PaneId.B) &&
                !vm.paneA.value.isLoading &&
                !vm.paneB.value.isLoading
        }

        assertEquals("Move B->A", movedDest.readText())
        assertTrue(vm.paneA.value.items.any { it.path == movedDest.absolutePath })
        assertFalse(vm.paneB.value.items.any { it.name == "move_from_b.txt" })
    }

    @Test
    fun `15 preserves operation destination after switching active panes mid-operation`() {
        val payload = ByteArray(128 * 1024) { (it % 127).toByte() }
        val srcFile = File(rootADir, "large_payload.bin").apply { writeBytes(payload) }
        val capturedDestB = File(rootBDir, "capturedB").apply { mkdirs() }
        val decoyB = File(rootBDir, "decoyB").apply { mkdirs() }

        val vm = createInitializedViewModel()
        vm.openDirectory(PaneId.B, capturedDestB.absolutePath)
        awaitCondition { vm.paneB.value.currentPath == capturedDestB.absolutePath && !vm.paneB.value.isLoading }

        vm.enterSelectionMode(PaneId.A, srcFile.absolutePath)
        val job = vm.copyToOppositePane(PaneId.A)
        assertNotNull(job)

        // Immediately switch active pane and navigate B elsewhere mid-operation
        vm.setActivePane(PaneId.B)
        vm.openDirectory(PaneId.B, decoyB.absolutePath)

        awaitCondition { job!!.isCompleted && !vm.paneB.value.isLoading }

        assertTrue(File(capturedDestB, "large_payload.bin").exists())
        assertFalse(File(decoyB, "large_payload.bin").exists())
    }

    @Test
    fun `16 preserves operation destination after swapping panes mid-operation`() {
        val payload = ByteArray(128 * 1024) { (it % 127).toByte() }
        val srcFile = File(rootADir, "swap_mid_op.bin").apply { writeBytes(payload) }
        val destB = File(rootBDir, "intendedDestB").apply { mkdirs() }

        val vm = createInitializedViewModel()
        vm.openDirectory(PaneId.B, destB.absolutePath)
        awaitCondition { vm.paneB.value.currentPath == destB.absolutePath && !vm.paneB.value.isLoading }

        vm.enterSelectionMode(PaneId.A, srcFile.absolutePath)
        val job = vm.copyToOppositePane(PaneId.A)
        assertNotNull(job)

        // Immediately swap visual panes while copy is running
        vm.swapPanes()
        awaitCondition { job!!.isCompleted }

        assertTrue(File(destB, "swap_mid_op.bin").exists())
        assertEquals(PaneOrder.B_FIRST, vm.paneOrder.value)
    }

    @Test
    fun `17 refreshing both panes when displaying the same directory and on external APK path update`() {
        val sharedDir = File(rootADir, "sharedFolder").apply { mkdirs() }
        val vm = createInitializedViewModel()

        vm.openDirectory(PaneId.A, sharedDir.absolutePath)
        vm.openDirectory(PaneId.B, sharedDir.absolutePath)
        awaitCondition {
            vm.paneA.value.currentPath == sharedDir.absolutePath &&
                vm.paneB.value.currentPath == sharedDir.absolutePath &&
                !vm.paneA.value.isLoading && !vm.paneB.value.isLoading
        }

        vm.createFile(PaneId.A, "shared_new.txt")
        awaitCondition {
            !vm.paneA.value.isLoading && !vm.paneB.value.isLoading &&
                vm.paneA.value.items.any { it.name == "shared_new.txt" } &&
                vm.paneB.value.items.any { it.name == "shared_new.txt" }
        }

        // Simulate external APK export / deletion calling refreshAffectedPanes
        val externalCreated = File(sharedDir, "Exported_v1.apk").apply { writeText("apk") }
        vm.refreshAffectedPanes(externalCreated.absolutePath)
        awaitCondition {
            !vm.paneA.value.isLoading && !vm.paneB.value.isLoading &&
                vm.paneA.value.items.any { it.name == "Exported_v1.apk" } &&
                vm.paneB.value.items.any { it.name == "Exported_v1.apk" }
        }
    }

    @Test
    fun `18 preserves failed or skipped cut items in clipboard after partial moves`() {
        val okFile = File(rootADir, "ok_cut.txt").apply { writeText("ok") }
        val skippedFile = File(rootADir, "conflict_cut.txt").apply { writeText("source_conflict") }
        val destDir = File(rootBDir, "cutDest").apply { mkdirs() }
        File(destDir, "conflict_cut.txt").writeText("existing_dest")

        val vm = createInitializedViewModel()
        vm.openDirectory(PaneId.B, destDir.absolutePath)
        awaitCondition { vm.paneB.value.currentPath == destDir.absolutePath && !vm.paneB.value.isLoading }

        vm.setClipboard(
            paths = listOf(okFile.absolutePath, skippedFile.absolutePath),
            isMove = true,
            paneId = PaneId.A,
        )
        assertEquals(2, vm.clipboardState.value.paths.size)
        assertTrue(vm.clipboardState.value.isMove)

        val job = vm.pasteClipboard(PaneId.B)
        assertNotNull(job)

        // Resolve conflict for conflict_cut.txt by skipping it
        awaitCondition { vm.conflictPrompt.value != null }
        vm.resolveConflict(ConflictDecision(ConflictResolution.SKIP, applyToAll = false))

        awaitCondition { job!!.isCompleted }

        assertTrue(File(destDir, "ok_cut.txt").exists())
        assertFalse(okFile.exists())
        assertTrue(skippedFile.exists())

        // Succeeded cut item removed; skipped cut item retained in cut clipboard!
        assertEquals(listOf(skippedFile.absolutePath), vm.clipboardState.value.paths)
        assertTrue(vm.clipboardState.value.isMove)
    }

    @Test
    fun `19 prevents stale directory loading results from overwriting newer navigation`() {
        val slowDir = File(rootADir, "slowDir").apply { mkdirs() }
        File(slowDir, "stale_entry.txt").writeText("stale")
        val fastDir = File(rootADir, "fastDir").apply { mkdirs() }
        File(fastDir, "fresh_entry.txt").writeText("fresh")

        val vm = createInitializedViewModel()
        val slowEntered = CompletableDeferred<Unit>()
        val releaseSlow = CompletableDeferred<Unit>()

        vm.beforeApplyDirectoryLoadHook = { paneId, path ->
            if (paneId == PaneId.A && path == slowDir.absolutePath) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    slowEntered.complete(Unit)
                    releaseSlow.await()
                }
            }
        }

        vm.openDirectory(PaneId.A, slowDir.absolutePath)
        awaitCondition { slowEntered.isCompleted }

        // Start a newer navigation while slowDir load is stalled
        vm.openDirectory(PaneId.A, fastDir.absolutePath)
        awaitCondition { vm.paneA.value.currentPath == fastDir.absolutePath && !vm.paneA.value.isLoading }

        // Release stale slowDir load and confirm paneLoadSeq discards it cleanly
        releaseSlow.complete(Unit)
        awaitCondition {
            Thread.sleep(60L)
            shadowOf(app.mainLooper).idle()
            true
        }

        assertEquals(fastDir.absolutePath, vm.paneA.value.currentPath)
        assertEquals(listOf("fresh_entry.txt"), vm.paneA.value.items.map { it.name })
    }

    @Test
    fun `20 reconciles selection after directory refresh plus invert and deselect all`() {
        val keepFile = File(rootADir, "keep.txt").apply { writeBytes(ByteArray(100)) }
        val vanishFile = File(rootADir, "vanish.txt").apply { writeBytes(ByteArray(200)) }
        val extraFile = File(rootADir, "extra.txt").apply { writeBytes(ByteArray(50)) }

        val vm = createInitializedViewModel()
        vm.toggleSelection(PaneId.A, keepFile.absolutePath)
        vm.toggleSelection(PaneId.A, vanishFile.absolutePath)
        assertEquals(300L, vm.paneA.value.selectedTotalBytes)

        // Delete vanishFile externally and refresh pane A
        assertTrue(vanishFile.delete())
        vm.reloadPane(PaneId.A)
        awaitCondition { vm.isPaneLoadIdle(PaneId.A) && !vm.paneA.value.isLoading && vm.paneA.value.items.size == 2 }

        assertEquals(setOf(keepFile.absolutePath), vm.paneA.value.selectedPaths)
        assertEquals(100L, vm.paneA.value.selectedTotalBytes)
        assertTrue(vm.paneA.value.isSelectionMode)

        vm.invertSelection(PaneId.A)
        assertEquals(setOf(extraFile.absolutePath), vm.paneA.value.selectedPaths)
        assertEquals(50L, vm.paneA.value.selectedTotalBytes)

        vm.deselectAll(PaneId.A)
        assertTrue(vm.paneA.value.selectedPaths.isEmpty())
        assertEquals(0L, vm.paneA.value.selectedTotalBytes)
    }
}
