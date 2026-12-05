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
import com.smartfilemaster.pro.model.FileCategory
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.PaneId
import com.smartfilemaster.pro.model.PaneOrder
import com.smartfilemaster.pro.model.PaneState
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.ui.screens.ExplorerScreen
import com.smartfilemaster.pro.ui.theme.SmartFileMasterTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w800dp-h600dp")
class ExplorerScreenPhase02ComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var tempWorkspace: File
    private lateinit var rootADir: File
    private lateinit var rootBDir: File
    private lateinit var rootA: StorageRoot
    private lateinit var rootB: StorageRoot

    @Before
    fun setUp() {
        tempWorkspace = createTempDirectory("phase02_compose_test").toFile()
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
    }

    @After
    fun tearDown() {
        tempWorkspace.deleteRecursively()
    }

    @Test
    fun `21 RTL places pane A on right and B on left and LTR flips them and swap reverses both`() {
        val samplePaneA = PaneState(
            id = PaneId.A,
            currentPath = rootADir.absolutePath,
            rootPath = rootADir.absolutePath,
            rootTitle = rootA.title,
            items = listOf(FileItem(File(rootADir, "a.txt").absolutePath, "a.txt", false, 10L, 1000L, category = FileCategory.TEXT)),
        )
        val samplePaneB = PaneState(
            id = PaneId.B,
            currentPath = rootBDir.absolutePath,
            rootPath = rootBDir.absolutePath,
            rootTitle = rootB.title,
            items = listOf(FileItem(File(rootBDir, "b.txt").absolutePath, "b.txt", false, 10L, 1000L, category = FileCategory.TEXT)),
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                SmartFileMasterTheme {
                    Box(modifier = Modifier.width(700.dp).height(500.dp)) {
                        ExplorerScreen(
                            displayMode = ExplorerDisplayMode.DUAL_PANE,
                            activePaneId = PaneId.A,
                            maximizedPane = null,
                            paneOrder = PaneOrder.A_FIRST,
                            splitFraction = 0.5f,
                            paneA = samplePaneA,
                            paneB = samplePaneB,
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
        }
        composeRule.waitForIdle()
        val rtlBoundsA = composeRule.onNodeWithTag("pane_column_A").fetchSemanticsNode().boundsInRoot
        val rtlBoundsB = composeRule.onNodeWithTag("pane_column_B").fetchSemanticsNode().boundsInRoot
        assertTrue("Expected Pane A on right of Pane B in RTL, got A=$rtlBoundsA B=$rtlBoundsB", rtlBoundsA.left >= rtlBoundsB.right - 1f)
    }

    @Test
    fun `21b LTR places pane A on left and B on right`() {
        val samplePaneA = PaneState(id = PaneId.A, currentPath = rootADir.absolutePath, rootPath = rootADir.absolutePath, rootTitle = "Internal")
        val samplePaneB = PaneState(id = PaneId.B, currentPath = rootBDir.absolutePath, rootPath = rootBDir.absolutePath, rootTitle = "SD")

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                SmartFileMasterTheme {
                    Box(modifier = Modifier.width(700.dp).height(500.dp)) {
                        ExplorerScreen(
                            displayMode = ExplorerDisplayMode.DUAL_PANE,
                            activePaneId = PaneId.A,
                            maximizedPane = null,
                            paneOrder = PaneOrder.A_FIRST,
                            splitFraction = 0.5f,
                            paneA = samplePaneA,
                            paneB = samplePaneB,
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
        }
        composeRule.waitForIdle()
        val ltrBoundsA = composeRule.onNodeWithTag("pane_column_A").fetchSemanticsNode().boundsInRoot
        val ltrBoundsB = composeRule.onNodeWithTag("pane_column_B").fetchSemanticsNode().boundsInRoot
        assertTrue("Expected Pane A on left of Pane B in LTR, got A=$ltrBoundsA B=$ltrBoundsB", ltrBoundsB.left >= ltrBoundsA.right - 1f)
    }

    @Test
    fun `21c RTL after swap puts pane B on right and A on left`() {
        val samplePaneA = PaneState(id = PaneId.A, currentPath = rootADir.absolutePath, rootPath = rootADir.absolutePath, rootTitle = "A")
        val samplePaneB = PaneState(id = PaneId.B, currentPath = rootBDir.absolutePath, rootPath = rootBDir.absolutePath, rootTitle = "B")

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                SmartFileMasterTheme {
                    Box(modifier = Modifier.width(700.dp).height(500.dp)) {
                        ExplorerScreen(
                            displayMode = ExplorerDisplayMode.DUAL_PANE,
                            activePaneId = PaneId.A,
                            maximizedPane = null,
                            paneOrder = PaneOrder.B_FIRST,
                            splitFraction = 0.5f,
                            paneA = samplePaneA,
                            paneB = samplePaneB,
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
        }
        composeRule.waitForIdle()
        val boundsA = composeRule.onNodeWithTag("pane_column_A").fetchSemanticsNode().boundsInRoot
        val boundsB = composeRule.onNodeWithTag("pane_column_B").fetchSemanticsNode().boundsInRoot
        assertTrue("Expected Pane B on right of Pane A in swapped RTL, got A=$boundsA B=$boundsB", boundsB.left >= boundsA.right - 1f)
    }

    @Test
    fun `22 simultaneous dual-pane display on narrow 320dp and optional single pane mode`() {
        val samplePaneA = PaneState(id = PaneId.A, currentPath = rootADir.absolutePath, rootPath = rootADir.absolutePath, rootTitle = "A")
        val samplePaneB = PaneState(id = PaneId.B, currentPath = rootBDir.absolutePath, rootPath = rootBDir.absolutePath, rootTitle = "B")
        var mode by mutableStateOf(ExplorerDisplayMode.DUAL_PANE)

        composeRule.setContent {
            SmartFileMasterTheme {
                Box(modifier = Modifier.width(320.dp).height(520.dp)) {
                    ExplorerScreen(
                        displayMode = mode,
                        activePaneId = PaneId.A,
                        maximizedPane = null,
                        paneOrder = PaneOrder.A_FIRST,
                        splitFraction = 0.5f,
                        paneA = samplePaneA,
                        paneB = samplePaneB,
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
        composeRule.onNodeWithTag("pane_column_A").assertIsDisplayed()
        composeRule.onNodeWithTag("pane_column_B").assertIsDisplayed()

        mode = ExplorerDisplayMode.SINGLE_PANE
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("single_pane_pager").assertIsDisplayed()
    }

    @Test
    fun `22b wide screen renders adjustable dual-pane divider and directional toolbar`() {
        val samplePaneA = PaneState(id = PaneId.A, currentPath = rootADir.absolutePath, rootPath = rootADir.absolutePath, rootTitle = "A")
        val samplePaneB = PaneState(id = PaneId.B, currentPath = rootBDir.absolutePath, rootPath = rootBDir.absolutePath, rootTitle = "B")

        composeRule.setContent {
            SmartFileMasterTheme {
                Box(modifier = Modifier.width(680.dp).height(520.dp)) {
                    ExplorerScreen(
                        displayMode = ExplorerDisplayMode.DUAL_PANE,
                        activePaneId = PaneId.A,
                        maximizedPane = null,
                        paneOrder = PaneOrder.A_FIRST,
                        splitFraction = 0.4f,
                        paneA = samplePaneA,
                        paneB = samplePaneB,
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
        composeRule.onNodeWithTag("dual_pane_divider").assertIsDisplayed()
        composeRule.onNodeWithTag("pane_column_A").assertIsDisplayed()
        composeRule.onNodeWithTag("pane_column_B").assertIsDisplayed()
        composeRule.onNodeWithTag("dual_copy_button").assertIsDisplayed()
        composeRule.onNodeWithTag("dual_move_button").assertIsDisplayed()
    }
}
