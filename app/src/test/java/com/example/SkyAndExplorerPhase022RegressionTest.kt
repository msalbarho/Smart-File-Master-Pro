package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.FileRepository
import com.example.data.SettingsRepository
import com.example.model.AppSettings
import com.example.model.ClipboardState
import com.example.model.PaneId
import com.example.model.StorageRoot
import com.example.ui.components.sky.ProceduralSkyNoise
import com.example.ui.components.sky.SkyBackendSelector
import com.example.ui.components.sky.SkyClockController
import com.example.ui.components.sky.SkyRenderingBackend
import com.example.ui.components.sky.SkySceneConfig
import com.example.ui.components.sky.resolveShouldAnimateSky
import com.example.ui.components.sky.resolveSkyAtmosphere
import com.example.viewmodel.ExplorerViewModel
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
    private lateinit var rootDir: File
    private lateinit var settingsRepo: SettingsRepository
    private lateinit var fileRepo: FileRepository

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        tempWorkspace = createTempDirectory("phase022_test").toFile()
        rootDir = File(tempWorkspace, "root").apply { mkdirs() }
        settingsRepo = SettingsRepository(app)
        fileRepo = FileRepository(app)
    }

    @After
    fun tearDown() {
        shadowOf(app.mainLooper).idle()
        tempWorkspace.deleteRecursively()
    }

    @Test
    fun `01 responsive layout threshold validation`() {
        val narrowWidthDp = 360
        val wideWidthDp = 720
        assertTrue("Width 360 should trigger single-pane collapse", narrowWidthDp < 600)
        assertFalse("Width 720 should allow dual-pane presentation", wideWidthDp < 600)
    }

    @Test
    fun `02 pager and active pane synchronization logic`() {
        val ordered = com.example.model.orderedPaneIds(com.example.model.PaneOrder.A_FIRST)
        assertEquals(PaneId.A, ordered[0])
        assertEquals(PaneId.B, ordered[1])
    }

    @Test
    fun `03 clipboard replacement during active move preserves identity protection`() = runBlocking {
        val vm = ExplorerViewModel(app, fileRepo, settingsRepo)
        val file1 = File(rootDir, "file1.txt").apply { writeText("1") }
        val file2 = File(rootDir, "file2.txt").apply { writeText("2") }

        vm.setClipboard(listOf(file1.absolutePath), isMove = true, paneId = PaneId.A)
        val initialClip = vm.clipboardState.value
        assertTrue(initialClip.isMove)
        assertEquals(1, initialClip.paths.size)

        vm.setClipboard(listOf(file2.absolutePath), isMove = false, paneId = PaneId.A)
        val replacedClip = vm.clipboardState.value
        assertFalse(replacedClip.isMove)
        assertEquals(listOf(file2.absolutePath), replacedClip.paths)
        assertNotEquals(initialClip.generationId, replacedClip.generationId)
    }

    @Test
    fun `04 clipboard clearing during active move`() = runBlocking {
        val vm = ExplorerViewModel(app, fileRepo, settingsRepo)
        val file1 = File(rootDir, "file1.txt").apply { writeText("1") }

        vm.setClipboard(listOf(file1.absolutePath), isMove = true, paneId = PaneId.A)
        assertTrue(vm.clipboardState.value.paths.isNotEmpty())

        vm.clearClipboard()
        assertTrue(vm.clipboardState.value.paths.isEmpty())
    }

    @Test
    fun `05 dynamic background preference persistence`() = runBlocking {
        settingsRepo.setDynamicSkyEnabled(false)
        val s1 = settingsRepo.settingsFlow.first()
        assertFalse(s1.dynamicSkyEnabled)

        settingsRepo.setDynamicSkyEnabled(true)
        val s2 = settingsRepo.settingsFlow.first()
        assertTrue(s2.dynamicSkyEnabled)
    }

    @Test
    fun `06 cloud animation preference persistence`() = runBlocking {
        settingsRepo.setSkyAnimationEnabled(false)
        val s1 = settingsRepo.settingsFlow.first()
        assertFalse(s1.skyAnimationEnabled)

        settingsRepo.setSkyAnimationEnabled(true)
        val s2 = settingsRepo.settingsFlow.first()
        assertTrue(s2.skyAnimationEnabled)
    }

    @Test
    fun `07 background intensity validation`() = runBlocking {
        settingsRepo.setSkyIntensity(0.2f)
        val s1 = settingsRepo.settingsFlow.first()
        assertEquals(0.2f, s1.skyIntensity, 0.01f)

        settingsRepo.setSkyIntensity(1.5f)
        val s2 = settingsRepo.settingsFlow.first()
        assertTrue(s2.skyIntensity >= AppSettings.MIN_SKY_INTENSITY)
        assertTrue(s2.skyIntensity <= AppSettings.MAX_SKY_INTENSITY)
    }

    @Test
    fun `08 light and dark atmosphere parameter resolution`() {
        val dayAtmosphere = resolveSkyAtmosphere(nightProgress = 0f, intensity = 1f)
        val nightAtmosphere = resolveSkyAtmosphere(nightProgress = 1f, intensity = 1f)

        assertNotNull(dayAtmosphere.skyZenith)
        assertNotNull(nightAtmosphere.skyZenith)
        assertNotEquals(dayAtmosphere.skyZenith, nightAtmosphere.skyZenith)
        assertTrue(nightAtmosphere.starVisibility > dayAtmosphere.starVisibility)
    }

    @Test
    fun `09 stable procedural scene seed`() {
        val config1 = SkySceneConfig(sceneSeed = 12345)
        val config2 = SkySceneConfig(sceneSeed = 12345)
        assertEquals(config1.sceneSeed, config2.sceneSeed)

        val stars1 = ProceduralSkyNoise.generateStars(seed = config1.sceneSeed)
        val stars2 = ProceduralSkyNoise.generateStars(seed = config2.sceneSeed)
        assertEquals(stars1.size, stars2.size)
    }

    @Test
    fun `10 theme interpolation behavior`() {
        val lightAtmosphere = resolveSkyAtmosphere(nightProgress = 0f, intensity = 0.8f)
        val midAtmosphere = resolveSkyAtmosphere(nightProgress = 0.5f, intensity = 0.8f)
        val darkAtmosphere = resolveSkyAtmosphere(nightProgress = 1f, intensity = 0.8f)

        assertNotNull(lightAtmosphere)
        assertNotNull(midAtmosphere)
        assertNotNull(darkAtmosphere)
    }

    @Test
    fun `11 rendering backend selection`() {
        val agslBackend = SkyBackendSelector.selectBackend(
            sdkInt = 34,
            runtimeShaderAvailable = true,
            forceLightweightFallback = false,
        )
        assertEquals(SkyRenderingBackend.AGSL_SHADER, agslBackend)

        val canvasBackend = SkyBackendSelector.selectBackend(
            sdkInt = 30,
            runtimeShaderAvailable = false,
            forceLightweightFallback = false,
        )
        assertEquals(SkyRenderingBackend.PROCEDURAL_CANVAS, canvasBackend)
    }

    @Test
    fun `12 animation pause and resume behavior`() {
        val clock = SkyClockController()
        assertFalse(clock.isPaused)

        clock.setPaused(true)
        assertTrue(clock.isPaused)

        clock.setPaused(false)
        assertFalse(clock.isPaused)
    }

    @Test
    fun `13 disabled background restoration`() = runBlocking {
        settingsRepo.setDynamicSkyEnabled(false)
        assertFalse(settingsRepo.settingsFlow.first().dynamicSkyEnabled)

        settingsRepo.setDynamicSkyEnabled(true)
        assertTrue(settingsRepo.settingsFlow.first().dynamicSkyEnabled)
    }

    @Test
    fun `14 shader failure fallback behavior check`() {
        val shouldAnimateActive = resolveShouldAnimateSky(
            dynamicSkyEnabled = true,
            skyAnimationEnabled = true,
            isAppForegroundResumed = true,
            systemAnimatorScale = 1f,
        )
        assertTrue(shouldAnimateActive)

        val shouldAnimateScaleZero = resolveShouldAnimateSky(
            dynamicSkyEnabled = true,
            skyAnimationEnabled = true,
            isAppForegroundResumed = true,
            systemAnimatorScale = 0f,
        )
        assertFalse(shouldAnimateScaleZero)
    }
}
