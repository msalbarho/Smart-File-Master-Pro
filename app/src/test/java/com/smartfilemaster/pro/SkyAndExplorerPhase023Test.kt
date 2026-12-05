package com.smartfilemaster.pro

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.smartfilemaster.pro.model.ClipboardState
import com.smartfilemaster.pro.model.ExplorerDisplayMode
import com.smartfilemaster.pro.model.PaneId
import com.smartfilemaster.pro.model.PaneOrder
import com.smartfilemaster.pro.model.PaneState
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.ui.screens.ExplorerScreen
import com.smartfilemaster.pro.ui.theme.SmartFileMasterTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h800dp")
class SkyAndExplorerPhase023Test {

    @get:Rule
    val composeRule = createComposeRule()

    private val tempWorkspace: File = createTempDirectory("phase023_test").toFile()
    private val rootADir = File(tempWorkspace, "rootA").apply { mkdirs() }
    private val rootBDir = File(tempWorkspace, "rootB").apply { mkdirs() }
    private val rootA = StorageRoot("internal", "Internal", rootADir.absolutePath, 1_000_000L, 800_000L, false)
    private val rootB = StorageRoot("sd", "SD", rootBDir.absolutePath, 2_000_000L, 1_500_000L, true)

    @After
    fun tearDown() {
        tempWorkspace.deleteRecursively()
    }

    @Test
    fun `simultaneous dual pane display on narrow portrait 411dp`() {
        val paneA = PaneState(id = PaneId.A, currentPath = rootADir.absolutePath, rootPath = rootADir.absolutePath, rootTitle = "A")
        val paneB = PaneState(id = PaneId.B, currentPath = rootBDir.absolutePath, rootPath = rootBDir.absolutePath, rootTitle = "B")

        composeRule.setContent {
            SmartFileMasterTheme(dynamicSkyEnabled = true) {
                Box(modifier = Modifier.width(411.dp).height(800.dp)) {
                    ExplorerScreen(
                        displayMode = ExplorerDisplayMode.DUAL_PANE,
                        activePaneId = PaneId.A,
                        maximizedPane = null,
                        paneOrder = PaneOrder.A_FIRST,
                        splitFraction = 0.5f,
                        paneA = paneA,
                        paneB = paneB,
                        storageRoots = listOf(rootA, rootB),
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

        composeRule.waitForIdle()
        // Both panes are displayed simultaneously side by side even on narrow 411dp portrait
        composeRule.onNodeWithTag("pane_column_A").assertIsDisplayed()
        composeRule.onNodeWithTag("pane_column_B").assertIsDisplayed()
    }

    @Test
    fun `optional single pane mode displays pager`() {
        val paneA = PaneState(id = PaneId.A, currentPath = rootADir.absolutePath, rootPath = rootADir.absolutePath, rootTitle = "A")
        val paneB = PaneState(id = PaneId.B, currentPath = rootBDir.absolutePath, rootPath = rootBDir.absolutePath, rootTitle = "B")

        composeRule.setContent {
            SmartFileMasterTheme(dynamicSkyEnabled = true) {
                Box(modifier = Modifier.width(411.dp).height(800.dp)) {
                    ExplorerScreen(
                        displayMode = ExplorerDisplayMode.SINGLE_PANE,
                        activePaneId = PaneId.A,
                        maximizedPane = null,
                        paneOrder = PaneOrder.A_FIRST,
                        splitFraction = 0.5f,
                        paneA = paneA,
                        paneB = paneB,
                        storageRoots = listOf(rootA, rootB),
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

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("single_pane_pager").assertIsDisplayed()
    }
}
