package com.smartfilemaster.pro

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.smartfilemaster.pro.data.FileRepository
import com.smartfilemaster.pro.data.SettingsRepository
import com.smartfilemaster.pro.model.AppSettings
import com.smartfilemaster.pro.model.ConflictDecision
import com.smartfilemaster.pro.model.ConflictResolution
import com.smartfilemaster.pro.model.ExplorerDisplayMode
import com.smartfilemaster.pro.model.PaneId
import com.smartfilemaster.pro.model.PaneOrder
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.model.orderedPaneIds
import com.smartfilemaster.pro.ui.components.sky.ProceduralCloudTextureCache
import com.smartfilemaster.pro.ui.components.sky.ProceduralSkyNoise
import com.smartfilemaster.pro.ui.components.sky.SkyBackendSelector
import com.smartfilemaster.pro.ui.components.sky.SkyClockController
import com.smartfilemaster.pro.ui.components.sky.SkyRenderingBackend
import com.smartfilemaster.pro.ui.components.sky.SkySceneConfig
import com.smartfilemaster.pro.ui.components.sky.resolveShouldAnimateSky
import com.smartfilemaster.pro.ui.components.sky.resolveSkyAtmosphere
import com.smartfilemaster.pro.ui.theme.DarkBackground
import com.smartfilemaster.pro.ui.theme.DarkDivider
import com.smartfilemaster.pro.ui.theme.DarkFolderGold
import com.smartfilemaster.pro.ui.theme.DarkFolderGoldDark
import com.smartfilemaster.pro.ui.theme.DarkListSurface
import com.smartfilemaster.pro.ui.theme.DarkSelection
import com.smartfilemaster.pro.ui.theme.DarkTextPrimary
import com.smartfilemaster.pro.ui.theme.DarkTextSecondary
import com.smartfilemaster.pro.ui.theme.DarkTopBar
import com.smartfilemaster.pro.ui.theme.LightActive
import com.smartfilemaster.pro.ui.theme.LightBackground
import com.smartfilemaster.pro.ui.theme.LightDivider
import com.smartfilemaster.pro.ui.theme.LightFolderGold
import com.smartfilemaster.pro.ui.theme.LightFolderGoldDark
import com.smartfilemaster.pro.ui.theme.LightListSurface
import com.smartfilemaster.pro.ui.theme.LightSelection
import com.smartfilemaster.pro.ui.theme.LightTextPrimary
import com.smartfilemaster.pro.ui.theme.LightTextSecondary
import com.smartfilemaster.pro.ui.theme.LightTopBar
import com.smartfilemaster.pro.ui.theme.resolveSkySurfaceStyle
import com.smartfilemaster.pro.viewmodel.ExplorerViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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
class SkyAndExplorerPhase022RegressionTest {

    private lateinit var app: Application
    private lateinit var tempWorkspace: File
    private lateinit var rootADir: File
    private lateinit var rootBDir: File
    private lateinit var rootA: StorageRoot
    private lateinit var rootB: StorageRoot
    private lateinit var settingsRepo: SettingsRepository
    private lateinit var fileRepo: FileRepository
    private lateinit var viewModelStore: ViewModelStore
    private var vmSequence = 0

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        tempWorkspace = createTempDirectory("phase022_test").toFile()
        rootADir = File(tempWorkspace, "rootA").apply { mkdirs() }
        rootBDir = File(tempWorkspace, "rootB").apply { mkdirs() }
        rootA = StorageRoot("internal", "التخزين الداخلي", rootADir.absolutePath, 1_000_000L, 800_000L, false)
        rootB = StorageRoot("sd", "بطاقة الذاكرة (SD)", rootBDir.absolutePath, 2_000_000L, 1_500_000L, true)
        settingsRepo = SettingsRepository(app)
        fileRepo = FileRepository(app)
        viewModelStore = ViewModelStore()
        vmSequence = 0
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        shadowOf(app.mainLooper).idle()
        tempWorkspace.deleteRecursively()
    }

    private fun createInitializedViewModel(): ExplorerViewModel {
        val key = "vm_${++vmSequence}"
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ExplorerViewModel(app, fileRepo, settingsRepo) as T
            }
        }
        val vm = ViewModelProvider(viewModelStore, factory)[key, ExplorerViewModel::class.java]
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
    fun `03 clipboard replacement during an active move never overwrites newer clipboard`() {
        val moveFileA = File(rootADir, "cut_conflict.txt").apply { writeText("new_content") }
        val otherFile = File(rootADir, "newer_clipboard.txt").apply { writeText("keep_me") }
        val destDir = File(rootBDir, "moveDest").apply { mkdirs() }
        File(destDir, "cut_conflict.txt").writeText("existing_dest")

        val vm = createInitializedViewModel()
        vm.openDirectory(PaneId.B, destDir.absolutePath)
        awaitCondition { vm.paneB.value.currentPath == destDir.absolutePath && !vm.paneB.value.isLoading }

        vm.setClipboard(listOf(moveFileA.absolutePath), isMove = true, paneId = PaneId.A)
        val gen1 = vm.clipboardState.value.generationId

        val moveJob = vm.pasteClipboard(PaneId.B)
        assertNotNull(moveJob)
        awaitCondition { vm.conflictPrompt.value != null }

        // While the move is mid-flight, replace the clipboard with a new cut/copy selection
        vm.setClipboard(listOf(otherFile.absolutePath), isMove = true, paneId = PaneId.A)
        val gen2 = vm.clipboardState.value.generationId
        assertTrue(gen2 > gen1)

        // Complete the active move
        vm.resolveConflict(ConflictDecision(ConflictResolution.REPLACE, applyToAll = false))
        awaitCondition { moveJob!!.isCompleted }

        // Original move succeeded, AND newer clipboard was NOT overwritten by reconcileCutClipboardAfterMove
        assertTrue(File(destDir, "cut_conflict.txt").exists())
        assertEquals(listOf(otherFile.absolutePath), vm.clipboardState.value.paths)
        assertEquals(gen2, vm.clipboardState.value.generationId)
        assertTrue(vm.clipboardState.value.isMove)
    }

    @Test
    fun `04 clipboard clearing during an active move stays cleared after move completes`() {
        val moveFile = File(rootADir, "cut_clear.txt").apply { writeText("new_content") }
        val skipFile = File(rootADir, "cut_skip.txt").apply { writeText("skip_content") }
        val destDir = File(rootBDir, "clearDest").apply { mkdirs() }
        File(destDir, "cut_clear.txt").writeText("existing_dest")

        val vm = createInitializedViewModel()
        vm.openDirectory(PaneId.B, destDir.absolutePath)
        awaitCondition { vm.paneB.value.currentPath == destDir.absolutePath && !vm.paneB.value.isLoading }

        vm.setClipboard(listOf(moveFile.absolutePath, skipFile.absolutePath), isMove = true, paneId = PaneId.A)
        val gen1 = vm.clipboardState.value.generationId

        val moveJob = vm.pasteClipboard(PaneId.B)
        assertNotNull(moveJob)
        awaitCondition { vm.conflictPrompt.value != null }

        // Clear clipboard mid-operation
        vm.clearClipboard()
        assertTrue(vm.clipboardState.value.paths.isEmpty())
        val genCleared = vm.clipboardState.value.generationId
        assertTrue(genCleared > gen1)

        // Resolve conflict by skipping so remaining items would normally stay in clipboard
        vm.resolveConflict(ConflictDecision(ConflictResolution.SKIP, applyToAll = false))
        awaitCondition { moveJob!!.isCompleted }

        // Clipboard must stay cleared instead of resurrecting skipped items
        assertTrue(vm.clipboardState.value.paths.isEmpty())
        assertFalse(vm.clipboardState.value.isMove)
        assertEquals(genCleared, vm.clipboardState.value.generationId)
    }

    @Test
    fun `05 dynamic background preference persistence`() = runBlocking {
        settingsRepo.setDynamicSkyEnabled(false)
        assertFalse(settingsRepo.settingsFlow.first().dynamicSkyEnabled)

        settingsRepo.setDynamicSkyEnabled(true)
        assertTrue(settingsRepo.settingsFlow.first().dynamicSkyEnabled)
    }

    @Test
    fun `06 cloud animation preference persistence`() = runBlocking {
        settingsRepo.setSkyAnimationEnabled(false)
        assertFalse(settingsRepo.settingsFlow.first().skyAnimationEnabled)

        settingsRepo.setSkyAnimationEnabled(true)
        assertTrue(settingsRepo.settingsFlow.first().skyAnimationEnabled)
    }

    @Test
    fun `07 background intensity validation and clamping`() = runBlocking {
        assertEquals(AppSettings.MIN_SKY_INTENSITY, AppSettings.clampSkyIntensity(-0.5f), 0.001f)
        assertEquals(AppSettings.MAX_SKY_INTENSITY, AppSettings.clampSkyIntensity(3.0f), 0.001f)

        settingsRepo.setSkyIntensity(0.25f)
        assertEquals(0.25f, settingsRepo.settingsFlow.first().skyIntensity, 0.005f)

        settingsRepo.setSkyIntensity(1.8f)
        assertEquals(AppSettings.MAX_SKY_INTENSITY, settingsRepo.settingsFlow.first().skyIntensity, 0.005f)

        settingsRepo.setSkyIntensity(0.01f)
        assertEquals(AppSettings.MIN_SKY_INTENSITY, settingsRepo.settingsFlow.first().skyIntensity, 0.005f)
    }

    @Test
    fun `08 light and dark atmosphere parameter resolution and surface translucency contrast`() {
        val day = resolveSkyAtmosphere(nightProgress = 0f, intensity = 0.6f)
        val night = resolveSkyAtmosphere(nightProgress = 1f, intensity = 0.6f)

        assertNotEquals(day.skyZenith, night.skyZenith)
        assertTrue(day.skyZenith.blue > night.skyZenith.blue)
        assertTrue(night.starVisibility > 0.4f)
        assertEquals(0f, day.starVisibility, 0.001f)
        assertTrue(night.moonVisibility > 0.4f)
        assertEquals(0f, day.moonVisibility, 0.001f)

        // Verify translucent surfaces expose sky while staying readable (>= 0.66 alpha)
        val lightSurface = resolveSkySurfaceStyle(
            appColors = com.smartfilemaster.pro.ui.theme.AppColors(
                background = LightBackground, topBar = LightTopBar, onTopBar = androidx.compose.ui.graphics.Color.White,
                activeAccent = LightActive, selectionBg = LightSelection, folderGold = LightFolderGold,
                folderGoldDark = LightFolderGoldDark, listSurface = LightListSurface, textPrimary = LightTextPrimary,
                textSecondary = LightTextSecondary, divider = LightDivider, bottomBarBg = androidx.compose.ui.graphics.Color.White,
                contextualBarBg = LightTopBar, isDark = false,
            ),
            dynamicSkyEnabled = true,
            skyIntensity = AppSettings.MAX_SKY_INTENSITY,
        )
        assertTrue(lightSurface.listSurface.alpha in 0.66f..0.90f)
        assertEquals(0f, lightSurface.screenBackdrop.alpha, 0.001f)

        val darkSurface = resolveSkySurfaceStyle(
            appColors = com.smartfilemaster.pro.ui.theme.AppColors(
                background = DarkBackground, topBar = DarkTopBar, onTopBar = androidx.compose.ui.graphics.Color.White,
                activeAccent = LightActive, selectionBg = DarkSelection, folderGold = DarkFolderGold,
                folderGoldDark = DarkFolderGoldDark, listSurface = DarkListSurface, textPrimary = DarkTextPrimary,
                textSecondary = DarkTextSecondary, divider = DarkDivider, bottomBarBg = DarkTopBar,
                contextualBarBg = DarkTopBar, isDark = true,
            ),
            dynamicSkyEnabled = true,
            skyIntensity = AppSettings.DEFAULT_SKY_INTENSITY,
        )
        assertTrue(darkSurface.listSurface.alpha in 0.66f..0.90f)
    }

    @Test
    fun `09 stable procedural scene seed produces identical deterministic clouds and stars`() = runBlocking {
        val seed = SkySceneConfig.STABLE_SCENE_SEED
        val starsA = ProceduralSkyNoise.generateStars(seed = seed)
        val starsB = ProceduralSkyNoise.generateStars(seed = seed)
        assertEquals(starsA, starsB)

        val cloudA = ProceduralSkyNoise.sampleVolumetricCloud(0.35f, 0.45f, seed, isNearLayer = true)
        val cloudB = ProceduralSkyNoise.sampleVolumetricCloud(0.35f, 0.45f, seed, isNearLayer = true)
        assertEquals(cloudA, cloudB)

        // Horizontal periodicity check across u=0 and u=1 boundary
        val edge0 = ProceduralSkyNoise.periodicFbm(0.0f, 0.5f, 4, 3, 4, seed)
        val edge1 = ProceduralSkyNoise.periodicFbm(1.0f, 0.5f, 4, 3, 4, seed)
        assertEquals(edge0, edge1, 0.0001f)

        val tex1 = ProceduralCloudTextureCache.getOrCreate(seed = seed, lightweight = true)
        val tex2 = ProceduralCloudTextureCache.getOrCreate(seed = seed, lightweight = true)
        assertTrue("Expected cached texture instance reuse", tex1 === tex2)
        assertTrue(tex1.farLayer.width > 0 && tex1.nearLayer.height > 0)
    }

    @Test
    fun `10 theme interpolation transitions smoothly without sudden jumps`() {
        val light = resolveSkyAtmosphere(nightProgress = 0f, intensity = 0.8f)
        val mid = resolveSkyAtmosphere(nightProgress = 0.5f, intensity = 0.8f)
        val dark = resolveSkyAtmosphere(nightProgress = 1f, intensity = 0.8f)

        assertTrue(light.skyMid.blue > mid.skyMid.blue)
        assertTrue(mid.skyMid.blue > dark.skyMid.blue)
        assertTrue(mid.starVisibility >= light.starVisibility)
        assertTrue(dark.starVisibility > mid.starVisibility)
    }

    @Test
    fun `11 rendering backend selection chooses AGSL on API 33+ and procedural Canvas fallback otherwise`() {
        assertEquals(
            SkyRenderingBackend.AGSL_SHADER,
            SkyBackendSelector.selectBackend(sdkInt = 33, runtimeShaderAvailable = true, forceLightweightFallback = false),
        )
        assertEquals(
            SkyRenderingBackend.PROCEDURAL_CANVAS,
            SkyBackendSelector.selectBackend(sdkInt = 32, runtimeShaderAvailable = true, forceLightweightFallback = false),
        )
        assertEquals(
            SkyRenderingBackend.PROCEDURAL_CANVAS,
            SkyBackendSelector.selectBackend(sdkInt = 35, runtimeShaderAvailable = false, forceLightweightFallback = false),
        )
        assertEquals(
            SkyRenderingBackend.PROCEDURAL_CANVAS,
            SkyBackendSelector.selectBackend(sdkInt = 35, runtimeShaderAvailable = true, forceLightweightFallback = true),
        )
    }

    @Test
    fun `12 animation pause and resume preserves cloud world time without jump`() {
        val clock = SkyClockController(initialTimeSeconds = 10f)
        assertFalse(clock.onFrame(1_000_000_000L)) // baseline frame
        assertTrue(clock.onFrame(1_040_000_000L)) // +40ms
        val timeBeforePause = clock.worldTimeSeconds
        assertTrue(timeBeforePause > 10f)

        clock.setPaused(true)
        assertFalse(clock.onFrame(5_000_000_000L)) // ignored while paused
        assertEquals(timeBeforePause, clock.worldTimeSeconds, 0.0001f)

        clock.setPaused(false)
        assertFalse(clock.onFrame(10_000_000_000L)) // re-baselines after pause, zero jump!
        assertEquals(timeBeforePause, clock.worldTimeSeconds, 0.0001f)

        assertTrue(clock.onFrame(10_040_000_000L)) // +40ms smoothly resumes
        assertTrue(clock.worldTimeSeconds - timeBeforePause < 0.08f)

        // Reduced motion / background lifecycle gating
        assertTrue(resolveShouldAnimateSky(true, true, true, 1f))
        assertFalse(resolveShouldAnimateSky(true, true, false, 1f))
        assertFalse(resolveShouldAnimateSky(true, true, true, 0f))
        assertFalse(resolveShouldAnimateSky(false, true, true, 1f))
        assertFalse(resolveShouldAnimateSky(true, false, true, 1f))
    }

    @Test
    fun `14 orderedPaneIds maintains consistent A and B pane identity order`() {
        assertEquals(listOf(PaneId.A, PaneId.B), orderedPaneIds(PaneOrder.A_FIRST))
        assertEquals(listOf(PaneId.B, PaneId.A), orderedPaneIds(PaneOrder.B_FIRST))
        assertEquals(ExplorerDisplayMode.SINGLE_PANE, ExplorerDisplayMode.valueOf("SINGLE_PANE"))
    }
}
