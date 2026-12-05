package com.smartfilemaster.pro

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.smartfilemaster.pro.data.AppManagerRepository
import com.smartfilemaster.pro.data.FileRepository
import com.smartfilemaster.pro.model.InstalledAppInfo
import com.smartfilemaster.pro.model.ClipboardState
import com.smartfilemaster.pro.model.ExplorerDisplayMode
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.PaneOrder
import com.smartfilemaster.pro.model.PaneState
import com.smartfilemaster.pro.model.PaneId
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.ui.screens.DeviceStorageMenuContent
import com.smartfilemaster.pro.ui.screens.ExplorerScreen
import com.smartfilemaster.pro.ui.screens.InstalledAppsNavigation
import com.smartfilemaster.pro.ui.screens.LocalInstalledAppsNavigation
import com.smartfilemaster.pro.ui.screens.InstalledApplicationsPane
import com.smartfilemaster.pro.ui.theme.SmartFileMasterTheme
import com.smartfilemaster.pro.viewmodel.AppManagerViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-w411dp-h800dp")
class InstalledApplicationsPhase0708Test {
    @get:Rule val compose = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val viewModelStore = ViewModelStore()
    private val workspace = createTempDirectory("phase0708").toFile()

    @After fun cleanUp() {
        viewModelStore.clear()
        workspace.deleteRecursively()
    }

    private fun installedApp(name: String, packageName: String, split: Boolean = false): InstalledAppInfo {
        val base = File(workspace, "$name.apk").apply { writeText("$name base") }
        val splits = if (split) listOf(File(workspace, "$name-split.apk").apply { writeText("$name split") }.path)
            else emptyList()
        return InstalledAppInfo(packageName, name, "1", 1, base.path, splits, base.length(), false, 0)
    }

    @Test
    fun deviceMenuShowsUnavailableRemovableStorageAndOpensApps() {
        val removable = StorageRoot("sd", "SD Card", File(workspace, "missing").path, 0, 0, true,
            isAccessible = false)
        var openCount = 0
        compose.setContent {
            SmartFileMasterTheme {
                DeviceStorageMenuContent(listOf(removable), { error("Unavailable root opened") }, { openCount++ })
            }
        }
        compose.onNodeWithText("SD Card").assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.device_installed_apps)).performClick()
        assertEquals(1, openCount)
    }

    @Test
    fun singleTapLaunchesAndLongPressExportsTheSelectedBatchToOppositePane() {
        val ownApp = installedApp("Launchable", context.packageName)
        val second = installedApp("Second App", "com.smartfilemaster.pro.unlaunchable", split = true)
        val destination = File(workspace, "Downloads").apply { mkdir() }
        val path = mutableStateOf<String?>(null)
        var request: Pair<List<InstalledAppInfo>, String>? = null
        val exported = java.util.concurrent.atomic.AtomicReference(emptyList<String>())
        val model = ViewModelProvider(
            viewModelStore, ViewModelProvider.AndroidViewModelFactory(context),
        )[AppManagerViewModel::class.java]

        compose.setContent {
            SmartFileMasterTheme {
                Box(Modifier.fillMaxSize()) {
                    InstalledApplicationsPane(
                        PaneId.A, listOf(ownApp, second), false,
                        path.value, emptyList(), {}, { emptyList() },
                    ) { apps, target ->
                        request = apps to target
                        model.exportLocally(apps, target, exported::set)
                    }
                }
            }
        }
        val row = compose.onNodeWithText("Launchable")
        row.performClick()
        assertEquals(context.packageName,
            shadowOf(context).nextStartedActivity?.component?.packageName)

        row.performTouchInput { longClick() }
        val copyOpposite = context.getString(R.string.device_app_opposite)
        compose.onNodeWithText(copyOpposite).assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.device_app_multi)).performClick()
        compose.onNodeWithText("Second App").performClick()
        compose.runOnIdle { path.value = destination.path }
        row.performTouchInput { longClick() }
        compose.waitUntil(5_000) {
            runCatching { compose.onNodeWithText(copyOpposite).assertIsEnabled() }.isSuccess
        }
        compose.onNodeWithText(copyOpposite).performClick()
        assertEquals(listOf(ownApp.packageName, second.packageName), request?.first?.map { it.packageName })
        assertEquals(destination.path, request?.second)
        compose.waitUntil(8_000) {
            shadowOf(context.mainLooper).idle()
            exported.get().size == 2
        }
        val paths = exported.get().map(::File)
        assertEquals(setOf("apk", "apks"), paths.map { it.extension }.toSet())
        assertTrue(paths.all { it.parentFile == destination })
        assertNull("The local copy action must never start a share activity", shadowOf(context).nextStartedActivity)
    }

    @Test
    fun installedPaneShowsUserAppsWithNoFiltersBeforeAndAfterStateRestoration() {
        val user = installedApp("My application", "com.smartfilemaster.pro.mine")
        val system = installedApp("Preinstalled service", "com.smartfilemaster.pro.service").copy(isSystemApp = true)
        val stateRestoration = StateRestorationTester(compose)
        stateRestoration.setContent {
            SmartFileMasterTheme {
                InstalledApplicationsPane(
                    PaneId.B, listOf(user, system), false, null, emptyList(), {}, { emptyList() },
                ) { _, _ -> error("No export was requested") }
            }
        }
        fun assertUserOnly() {
            compose.onNodeWithText("My application").assertIsDisplayed()
            compose.onNodeWithText("Preinstalled service").assertDoesNotExist()
            for (label in listOf("User", "System", "All")) {
                compose.onNodeWithText(label).assertDoesNotExist()
            }
        }
        assertUserOnly()
        stateRestoration.emulateSavedInstanceStateRestore()
        assertUserOnly()
    }

    @Test
    fun virtualAndFilesystemPanesStayVisibleAndMirrorInPortrait() = verifyDualPaneDirections()

    @Test
    @Config(sdk = [36], qualifiers = "en-w800dp-h600dp")
    fun virtualAndFilesystemPanesStayVisibleAndMirrorInLandscape() = verifyDualPaneDirections()

    private fun verifyDualPaneDirections() {
        val direction = mutableStateOf(LayoutDirection.Rtl)
        val root = workspace.absolutePath
        val file = File(workspace, "document.txt")
        compose.setContent {
            SmartFileMasterTheme {
                CompositionLocalProvider(
                    LocalLayoutDirection provides direction.value,
                    LocalInstalledAppsNavigation provides InstalledAppsNavigation(setOf(PaneId.A), {}) {
                        Text("Virtual applications")
                    },
                ) {
                    ExplorerScreen(
                        displayMode = ExplorerDisplayMode.DUAL_PANE,
                        activePaneId = PaneId.A,
                        maximizedPane = null,
                        paneOrder = PaneOrder.A_FIRST,
                        splitFraction = 0.5f,
                        paneA = PaneState(PaneId.A),
                        paneB = PaneState(PaneId.B, currentPath = root, rootTitle = "Downloads", rootPath = root,
                            items = listOf(FileItem(file.path, file.name, false, 0, 0))),
                        storageRoots = emptyList(),
                        hasAllFilesAccess = true,
                        clipboardState = ClipboardState(),
                        hasBlockingOverlay = false,
                        onRequestAllFilesAccess = {},
                        onActivatePane = {},
                        onSwitchSinglePane = {},
                        onRestoreDualPane = {},
                        onSwapPanes = {},
                        onToggleMaximize = {},
                        onSplitFractionChange = { _, _ -> },
                        onSwitchRoot = { _, _ -> },
                        onNavigateBreadcrumb = { _, _ -> },
                        onNavigateBack = { false },
                        onNavigateForward = { false },
                        onScrollPositionChanged = { _, _, _ -> },
                        onTogglePaneViewMode = {},
                        onOpenPaneSort = {},
                        onItemClick = { _, _ -> },
                        onItemLongClick = { _, _ -> },
                        onItemMoreClick = { _, _ -> },
                        onPasteClipboard = {},
                        onClearClipboard = {},
                        onDualCopy = {},
                        onDualMove = {},
                        onDualDelete = {},
                        onDualRename = {},
                        onDualToggleSelect = {},
                        onDualMore = {},
                        onSingleSelectionDelete = {},
                        onSingleSelectionCopy = {},
                        onSingleSelectionMove = {},
                        onSingleSelectionShare = {},
                        onSingleSelectionMore = {},
                    )
                }
            }
        }
        fun left(pane: PaneId) = compose.onNodeWithTag("pane_column_${pane.name}").fetchSemanticsNode().boundsInRoot.left
        compose.onNodeWithText("Virtual applications").assertIsDisplayed()
        compose.onNodeWithText(file.name).assertIsDisplayed()
        assertTrue(left(PaneId.A) > left(PaneId.B))
        compose.runOnIdle { direction.value = LayoutDirection.Ltr }
        assertTrue(left(PaneId.A) < left(PaneId.B))
        compose.onNodeWithText("Virtual applications").assertIsDisplayed()
        compose.onNodeWithText(file.name).assertIsDisplayed()
    }

    @Test
    fun localDestinationExportsCompletePackagesAndRejectsMissingDirectory() = runBlocking {
        val repository = AppManagerRepository(context, FileRepository(context))
        val single = installedApp("Single", "com.smartfilemaster.pro.single")
        val split = installedApp("Split", "com.smartfilemaster.pro.split", split = true)
        val missing = File(workspace, "disconnected")
        assertTrue(repository.exportApk(single, missing, requireExistingDestination = true).isFailure)
        assertFalse(missing.exists())

        val destination = File(workspace, "Downloads").apply { mkdir() }
        val first = repository.exportApk(single, destination, requireExistingDestination = true).getOrThrow()
        val second = repository.exportApk(split, destination, requireExistingDestination = true).getOrThrow()
        assertEquals(File(single.sourceDir).readText(), first.readText())
        ZipFile(second).use { zip ->
            assertEquals(2, zip.size())
            for (source in listOf(split.sourceDir) + split.splitSourceDirs) {
                val file = File(source)
                val entry = checkNotNull(zip.getEntry(file.name))
                assertArrayEquals(file.readBytes(), zip.getInputStream(entry).use { it.readBytes() })
            }
        }
        assertNull(shadowOf(context).nextStartedActivity)
    }
}
