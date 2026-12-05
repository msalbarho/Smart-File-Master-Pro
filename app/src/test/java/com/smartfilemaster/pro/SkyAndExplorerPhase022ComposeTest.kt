package com.smartfilemaster.pro

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.smartfilemaster.pro.model.AppSettings
import com.smartfilemaster.pro.model.ClipboardState
import com.smartfilemaster.pro.model.ExplorerDisplayMode
import com.smartfilemaster.pro.model.PaneId
import com.smartfilemaster.pro.model.PaneOrder
import com.smartfilemaster.pro.model.PaneState
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.model.ThemeMode
import com.smartfilemaster.pro.ui.components.sky.DynamicSkyBackground
import com.smartfilemaster.pro.ui.screens.ExplorerScreen
import com.smartfilemaster.pro.ui.screens.SettingsScreen
import com.smartfilemaster.pro.ui.theme.SmartFileMasterTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w800dp-h600dp")
class SkyAndExplorerPhase022ComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val tempWorkspace: File = createTempDirectory("phase022_compose_test").toFile()
    private val rootADir = File(tempWorkspace, "rootA").apply { mkdirs() }
    private val rootBDir = File(tempWorkspace, "rootB").apply { mkdirs() }
    private val rootA = StorageRoot("internal", "Internal", rootADir.absolutePath, 1_000_000L, 800_000L, false)
    private val rootB = StorageRoot("sd", "SD", rootBDir.absolutePath, 2_000_000L, 1_500_000L, true)

    @After
    fun tearDown() {
        tempWorkspace.deleteRecursively()
    }

    @Test
    fun `01 simultaneous dual pane on narrow portrait 411dp and optional single pane mode`() {
        val paneA = PaneState(id = PaneId.A, currentPath = rootADir.absolutePath, rootPath = rootADir.absolutePath, rootTitle = "A")
        val paneB = PaneState(id = PaneId.B, currentPath = rootBDir.absolutePath, rootPath = rootBDir.absolutePath, rootTitle = "B")
        var widthDp by mutableStateOf(411.dp)
        var mode by mutableStateOf(ExplorerDisplayMode.DUAL_PANE)

        composeRule.setContent {
            SmartFileMasterTheme(dynamicSkyEnabled = true) {
                Box(modifier = Modifier.width(widthDp).height(640.dp)) {
                    ExplorerScreen(
                        displayMode = mode,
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

        // At 411dp with DUAL_PANE, simultaneous side-by-side dual panes are shown
        composeRule.onNodeWithTag("pane_column_A").assertIsDisplayed()
        composeRule.onNodeWithTag("pane_column_B").assertIsDisplayed()

        // Switching manually to SINGLE_PANE respects user choice
        mode = ExplorerDisplayMode.SINGLE_PANE
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("single_pane_pager").assertIsDisplayed()
    }

    @Test
    fun `02 pager and active pane synchronization handles tab clicks and horizontal swipes without feedback loop`() {
        val paneA = PaneState(id = PaneId.A, currentPath = rootADir.absolutePath, rootPath = rootADir.absolutePath, rootTitle = "A")
        val paneB = PaneState(id = PaneId.B, currentPath = rootBDir.absolutePath, rootPath = rootBDir.absolutePath, rootTitle = "B")
        var activePane by mutableStateOf(PaneId.A)
        var activateCallbacks by mutableIntStateOf(0)

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                SmartFileMasterTheme {
                    Box(modifier = Modifier.width(380.dp).height(640.dp)) {
                        ExplorerScreen(
                            displayMode = ExplorerDisplayMode.SINGLE_PANE,
                            activePaneId = activePane,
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
                            onActivatePane = {
                                activateCallbacks++
                                activePane = it
                            },
                            onSwitchSinglePane = { activePane = it },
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
        assertEquals(0, activateCallbacks)

        // Tap tab B -> switches without triggering feedback loops on settledPage collector
        composeRule.onNodeWithTag("single_pane_tab_B").performClick()
        composeRule.waitForIdle()
        assertEquals(PaneId.B, activePane)
        assertEquals(0, activateCallbacks)

        // Tap tab A -> switches back cleanly
        composeRule.onNodeWithTag("single_pane_tab_A").performClick()
        composeRule.waitForIdle()
        assertEquals(PaneId.A, activePane)

        // Horizontal swipe left (in LTR, moves from page 0 -> page 1) activates pane B once
        composeRule.onNodeWithTag("single_pane_pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals(PaneId.B, activePane)
        assertEquals(1, activateCallbacks)
    }

    @Test
    fun `13 disabled background restores solid surface and re-enabling restores dynamic sky`() {
        var enabled by mutableStateOf(true)
        var isDark by mutableStateOf(false)

        composeRule.setContent {
            SmartFileMasterTheme(
                themeMode = if (isDark) ThemeMode.DARK else ThemeMode.LIGHT,
                dynamicSkyEnabled = enabled,
            ) {
                DynamicSkyBackground(
                    isDarkTheme = isDark,
                    enabled = enabled,
                    animateClouds = false,
                    intensity = AppSettings.DEFAULT_SKY_INTENSITY,
                ) {}
            }
        }

        composeRule.onNodeWithTag("dynamic_sky_background").assertIsDisplayed()
        composeRule.onNodeWithTag("solid_default_background").assertDoesNotExist()

        enabled = false
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("solid_default_background").assertIsDisplayed()
        composeRule.onNodeWithTag("dynamic_sky_background").assertDoesNotExist()

        enabled = true
        isDark = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dynamic_sky_background").assertIsDisplayed()
    }

    @Test
    fun `14 shader creation failure falls back cleanly to canvas cloud renderer and Settings uses lightweight preview`() {
        com.smartfilemaster.pro.ui.components.sky.SkyAgslShader.shaderFactoryOverrideForTest = { null }
        try {
            composeRule.setContent {
                SmartFileMasterTheme(dynamicSkyEnabled = true) {
                    DynamicSkyBackground(
                        isDarkTheme = false,
                        enabled = true,
                        animateClouds = false,
                        intensity = 0.65f,
                    ) {
                        SettingsScreen(
                            settings = AppSettings(dynamicSkyEnabled = true, skyAnimationEnabled = true, skyIntensity = 0.65f),
                            hasAllFilesAccess = true,
                            onThemeModeChange = {},
                            onToggleDynamicSky = {},
                            onToggleSkyAnimation = {},
                            onSkyIntensityChange = {},
                            onToggleShowHidden = {},
                            onToggleConfirmDelete = {},
                            onToggleStartDualPane = {},
                            onRequestAllFilesAccess = {},
                        )
                    }
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("sky_backend_canvas").assertIsDisplayed()
            composeRule.onNodeWithTag("dynamic_sky_preview").performScrollTo().assertIsDisplayed()
        } finally {
            com.smartfilemaster.pro.ui.components.sky.SkyAgslShader.shaderFactoryOverrideForTest = null
        }
    }

    @Test
    fun `14b shader draw failure switches to canvas fallback and avoids repeated per-frame failures`() {
        var drawAttempts = 0
        var intensity by mutableStateOf(0.50f)
        var hostView: android.view.View? = null
        com.smartfilemaster.pro.ui.components.sky.SkyAgslShader.brushFactoryOverrideForTest = {
            drawAttempts++
            error("Simulated AGSL draw failure")
        }
        try {
            composeRule.setContent {
                hostView = androidx.compose.ui.platform.LocalView.current
                SmartFileMasterTheme(dynamicSkyEnabled = true, skyIntensity = intensity) {
                    DynamicSkyBackground(
                        isDarkTheme = false,
                        enabled = true,
                        animateClouds = false,
                        intensity = intensity,
                    ) {}
                }
            }
            composeRule.waitForIdle()
            val view = requireNotNull(hostView)
            val bitmap = android.graphics.Bitmap.createBitmap(
                view.width.coerceAtLeast(800),
                view.height.coerceAtLeast(600),
                android.graphics.Bitmap.Config.ARGB_8888,
            )
            try {
                val canvas = android.graphics.Canvas(bitmap)
                // Execute real draw pass so Canvas.onDraw hits the AGSL shader draw failure
                view.draw(canvas)
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.waitForIdle()

                composeRule.onNodeWithTag("sky_backend_canvas").assertIsDisplayed()
                assertEquals(1, drawAttempts)

                // Trigger subsequent recompositions and draw passes; shader must not be retried
                intensity = 0.75f
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.waitForIdle()
                view.draw(canvas)
                composeRule.waitForIdle()

                composeRule.onNodeWithTag("sky_backend_canvas").assertIsDisplayed()
                assertEquals(1, drawAttempts)
            } finally {
                bitmap.recycle()
            }
        } finally {
            com.smartfilemaster.pro.ui.components.sky.SkyAgslShader.brushFactoryOverrideForTest = null
        }
    }
}
