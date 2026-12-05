package com.smartfilemaster.pro

import android.app.Application
import android.media.AudioManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.smartfilemaster.pro.media.AudioEngineAdapter
import com.smartfilemaster.pro.media.AudioPlaybackController
import com.smartfilemaster.pro.media.AudioPlaybackState
import com.smartfilemaster.pro.media.AudioRepeatMode
import com.smartfilemaster.pro.media.AudioTrackMetadata
import com.smartfilemaster.pro.model.FileCategory
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.ui.theme.SmartFileMasterTheme
import com.smartfilemaster.pro.ui.viewers.AudioPlayerScreen
import com.smartfilemaster.pro.ui.viewers.ImageViewerScreen
import com.smartfilemaster.pro.ui.viewers.MiniAudioPlayerBar
import com.smartfilemaster.pro.ui.viewers.PdfViewerScreen
import com.smartfilemaster.pro.ui.viewers.TextEncodingChoice
import com.smartfilemaster.pro.ui.viewers.TextViewerScreen
import com.smartfilemaster.pro.ui.viewers.TextViewerUtils
import com.smartfilemaster.pro.ui.viewers.VideoPlayerScreen
import com.smartfilemaster.pro.util.FileOpenTarget
import com.smartfilemaster.pro.util.PlaybackResumeStore
import com.smartfilemaster.pro.util.ViewerRouting
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h800dp")
class ViewersAndMediaPhase05Test {

    @get:Rule
    val composeRule = createComposeRule()

    private val appContext: Application = ApplicationProvider.getApplicationContext()
    private val tempDir: File = createTempDirectory("phase05_test").toFile()

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `viewer routing maps internal formats and delegates unsupported formats externally`() {
        fun fakeItem(cat: FileCategory, isDir: Boolean = false) = FileItem(
            name = "test",
            path = "/tmp/test",
            isDirectory = isDir,
            sizeBytes = 100L,
            lastModifiedMillis = 100L,
            extension = "",
            category = cat,
        )

        assertEquals(FileOpenTarget.DIRECTORY, ViewerRouting.resolveFileOpenTarget(fakeItem(FileCategory.FOLDER, true)))
        assertEquals(FileOpenTarget.IMAGE, ViewerRouting.resolveFileOpenTarget(fakeItem(FileCategory.IMAGE)))
        assertEquals(FileOpenTarget.VIDEO, ViewerRouting.resolveFileOpenTarget(fakeItem(FileCategory.VIDEO)))
        assertEquals(FileOpenTarget.AUDIO, ViewerRouting.resolveFileOpenTarget(fakeItem(FileCategory.AUDIO)))
        assertEquals(FileOpenTarget.PDF, ViewerRouting.resolveFileOpenTarget(fakeItem(FileCategory.PDF)))
        assertEquals(FileOpenTarget.TEXT, ViewerRouting.resolveFileOpenTarget(fakeItem(FileCategory.TEXT)))
        assertEquals(FileOpenTarget.TEXT, ViewerRouting.resolveFileOpenTarget(fakeItem(FileCategory.CODE)))

        val externalCategories = listOf(
            FileCategory.DOC, FileCategory.XLS, FileCategory.PPT, FileCategory.EBOOK,
            FileCategory.ZIP, FileCategory.APK, FileCategory.FONT, FileCategory.DISK_IMAGE,
            FileCategory.DATABASE, FileCategory.EXECUTABLE, FileCategory.SHORTCUT,
            FileCategory.PSD, FileCategory.AI, FileCategory.UNKNOWN,
        )
        externalCategories.forEach { cat ->
            assertEquals("Expected EXTERNAL for $cat", FileOpenTarget.EXTERNAL, ViewerRouting.resolveFileOpenTarget(fakeItem(cat)))
        }
    }

    @Test
    fun `text encoding detects utf8 utf16 bom and enforces bounded large file safeguard`() {
        // UTF-8 BOM
        val utf8BomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "مرحبا Kotlin".toByteArray(Charsets.UTF_8)
        val utf8Doc = TextViewerUtils.decodeBytes(utf8BomBytes)
        assertTrue(utf8Doc.hadBom)
        assertEquals("UTF-8", utf8Doc.detectedCharset)
        assertEquals(listOf("مرحبا Kotlin"), utf8Doc.lines)

        // UTF-16LE BOM
        val utf16LeBytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "Line1\nLine2".toByteArray(Charsets.UTF_16LE)
        val utf16LeDoc = TextViewerUtils.decodeBytes(utf16LeBytes)
        assertTrue(utf16LeDoc.hadBom)
        assertEquals("UTF-16LE", utf16LeDoc.detectedCharset)
        assertEquals(listOf("Line1", "Line2"), utf16LeDoc.lines)

        // UTF-16BE BOM
        val utf16BeBytes = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + "Hello".toByteArray(Charsets.UTF_16BE)
        val utf16BeDoc = TextViewerUtils.decodeBytes(utf16BeBytes)
        assertTrue(utf16BeDoc.hadBom)
        assertEquals("UTF-16BE", utf16BeDoc.detectedCharset)
        assertEquals(listOf("Hello"), utf16BeDoc.lines)

        // Large file truncation safeguard
        val hugeFile = File(tempDir, "huge_log.log")
        hugeFile.writeText("0123456789ABCDEF\n".repeat(40_000)) // ~680 KB
        val originalLen = hugeFile.length()
        val boundedDoc = TextViewerUtils.loadTextBounded(
            file = hugeFile,
            encodingChoice = TextEncodingChoice.AUTO,
            maxBytes = 16_384,
        )
        assertTrue(boundedDoc.isTruncated)
        assertEquals(16_384, boundedDoc.loadedBytes)
        assertEquals(originalLen, boundedDoc.totalBytes)

        // Search & static syntax highlighting (no script execution)
        val scriptLines = listOf("<html>", "<script>alert('xss')</script>", "</html>")
        assertEquals(listOf(1), TextViewerUtils.findMatchLines(scriptLines, "alert"))
        val highlighted = TextViewerUtils.highlightCodeLine(scriptLines[1], "html", "alert", isDark = false)
        assertEquals("<script>alert('xss')</script>", highlighted.text)
    }

    @Test
    fun `text viewer renders read only with truncation banner and search controls`() {
        val logFile = File(tempDir, "sample.json").apply {
            writeText("{\"status\":\"ok\"}\n" + "0123456789ABCDEF\n".repeat(25_000))
        }

        composeRule.setContent {
            SmartFileMasterTheme {
                TextViewerScreen(filePath = logFile.absolutePath, onBack = {})
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("text_truncated_banner").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("text_back_button").assertIsDisplayed()
        composeRule.onNodeWithTag("text_search_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("text_copy_all_button").assertIsDisplayed()
        composeRule.onNodeWithTag("text_truncated_banner").assertIsDisplayed()
    }

    @Test
    fun `unsupported or corrupted image shows safe fallback UI`() {
        val rawImg = File(tempDir, "sample.raw").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        composeRule.setContent {
            SmartFileMasterTheme {
                ImageViewerScreen(
                    imagePaths = listOf(rawImg.absolutePath),
                    initialPath = rawImg.absolutePath,
                    onDeleteFile = {},
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_error_state").assertIsDisplayed()
        composeRule.onNodeWithTag("image_open_with_fallback").assertIsDisplayed()
    }

    @Test
    fun `corrupted pdf shows safe fallback UI`() {
        val corruptPdf = File(tempDir, "broken.pdf").apply { writeText("not a pdf") }

        composeRule.setContent {
            SmartFileMasterTheme {
                PdfViewerScreen(filePath = corruptPdf.absolutePath, onBack = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pdf_error_state").assertIsDisplayed()
        composeRule.onNodeWithTag("pdf_open_with_fallback").assertIsDisplayed()
    }

    @Test
    fun `empty or corrupted video shows safe fallback UI`() {
        val emptyVideo = File(tempDir, "empty.mp4").apply { writeBytes(byteArrayOf()) }

        composeRule.setContent {
            SmartFileMasterTheme {
                VideoPlayerScreen(
                    videoPaths = listOf(emptyVideo.absolutePath),
                    initialPath = emptyVideo.absolutePath,
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("video_error_state").assertIsDisplayed()
        composeRule.onNodeWithTag("video_open_with_fallback").assertIsDisplayed()
    }

    @Test
    fun `audio playback controller handles playlist shuffle repeat focus noisy and resource release`() {
        val track1 = File(tempDir, "01_intro.mp3").apply { writeBytes(ByteArray(256) { 1 }) }
        val track2 = File(tempDir, "02_verse.mp3").apply { writeBytes(ByteArray(256) { 2 }) }
        val track3 = File(tempDir, "03_outro.mp3").apply { writeBytes(ByteArray(256) { 3 }) }

        val engines = mutableListOf<FakeAudioEngine>()
        val controller = AudioPlaybackController.createForTest(
            context = appContext,
            engineFactory = { FakeAudioEngine().also { engines.add(it) } },
        )

        val playlist = listOf(track1.absolutePath, track2.absolutePath, track3.absolutePath)
        controller.playPlaylist(playlist, track1.absolutePath)

        assertEquals(0, controller.state.value.currentIndex)
        assertTrue(controller.state.value.isPrepared)
        assertTrue(controller.state.value.isPlaying)
        assertEquals(180_000L, controller.state.value.durationMs)

        // Seek & pause/resume
        controller.seekTo(45_000L)
        assertEquals(45_000L, controller.state.value.positionMs)

        // Headphone disconnection pauses playback
        controller.onBecomingNoisyForTest()
        assertFalse(controller.state.value.isPlaying)

        // Transient audio focus loss -> resumes cleanly on regain
        controller.resume()
        assertTrue(controller.state.value.isPlaying)
        controller.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertFalse(controller.state.value.isPlaying)
        controller.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertTrue(controller.state.value.isPlaying)

        // Ducking reduces volume to 0.25f and gain restores to 1.0f
        controller.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(0.25f, engines.last().lastVolume, 0.01f)
        controller.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(1.0f, engines.last().lastVolume, 0.01f)

        // Next & Previous track
        controller.skipToNext()
        assertEquals(1, controller.state.value.currentIndex)
        assertTrue(engines[0].isReleased)

        controller.skipToPrevious()
        assertEquals(0, controller.state.value.currentIndex)

        // Shuffle & Repeat cycling
        controller.toggleShuffle()
        assertTrue(controller.state.value.isShuffleEnabled)
        controller.skipToNext()
        assertNotEquals(0, controller.state.value.currentIndex)

        controller.cycleRepeatMode()
        assertEquals(AudioRepeatMode.ALL, controller.state.value.repeatMode)
        controller.cycleRepeatMode()
        assertEquals(AudioRepeatMode.ONE, controller.state.value.repeatMode)

        // Stop releases resources completely
        controller.stopAndRelease()
        assertNull(controller.state.value.currentTrackPath)
        assertFalse(controller.state.value.isPlaying)
        assertTrue(controller.isEngineReleasedForTest())
        assertTrue(engines.all { it.isReleased })
    }

    @Test
    fun `audio player screen exposes metadata controls and stop action`() {
        var minimized = false
        var stopped = false
        val state = AudioPlaybackState(
            playlist = listOf("/tmp/a.mp3", "/tmp/b.mp3"),
            currentIndex = 0,
            currentTrackPath = "/tmp/a.mp3",
            metadata = AudioTrackMetadata(
                path = "/tmp/a.mp3",
                title = "Desert Dawn",
                artist = "Studio Ensemble",
                album = "Offline Collection",
                durationMs = 125_000L,
            ),
            isPlaying = true,
            isPrepared = true,
            positionMs = 30_000L,
            durationMs = 125_000L,
        )

        composeRule.setContent {
            SmartFileMasterTheme {
                AudioPlayerScreen(
                    state = state,
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onPrevious = {},
                    onNext = {},
                    onSelectTrack = {},
                    onToggleShuffle = {},
                    onCycleRepeat = {},
                    onStop = { stopped = true },
                    onMinimize = { minimized = true },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Desert Dawn").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("Studio Ensemble").assertIsDisplayed()
        composeRule.onNodeWithTag("audio_minimize_button").performClick()
        assertTrue(minimized)
        composeRule.onNodeWithTag("audio_stop_button").performClick()
        assertTrue(stopped)
    }

    @Test
    fun `mini audio player bar renders metadata and controls`() {
        var opened = false
        var stopped = false
        val state = AudioPlaybackState(
            playlist = listOf("/tmp/a.mp3", "/tmp/b.mp3"),
            currentIndex = 0,
            currentTrackPath = "/tmp/a.mp3",
            metadata = AudioTrackMetadata(
                path = "/tmp/a.mp3",
                title = "Desert Dawn",
                artist = "Studio Ensemble",
                album = "Offline Collection",
                durationMs = 125_000L,
            ),
            isPlaying = true,
            isPrepared = true,
            positionMs = 30_000L,
            durationMs = 125_000L,
        )

        composeRule.setContent {
            SmartFileMasterTheme {
                MiniAudioPlayerBar(
                    state = state,
                    onOpenFullPlayer = { opened = true },
                    onTogglePlayPause = {},
                    onNext = {},
                    onStop = { stopped = true },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mini_audio_player_bar").assertIsDisplayed()
        composeRule.onNodeWithText("Desert Dawn").assertIsDisplayed()
        composeRule.onNodeWithTag("mini_audio_player_bar").performClick()
        assertTrue(opened)
        composeRule.onNodeWithTag("mini_audio_stop").performClick()
        assertTrue(stopped)
    }

    @Test
    fun `playback resume store persists and invalidates video and pdf positions`() {
        val store = PlaybackResumeStore(appContext)
        val videoFile = File(tempDir, "movie.mp4").apply { writeText("video") }
        val pdfFile = File(tempDir, "book.pdf").apply { writeText("pdf") }

        store.saveVideoPositionMs(videoFile, positionMs = 45_000, durationMs = 120_000)
        assertEquals(45_000, store.getVideoPositionMs(videoFile))

        // Near-end clears resume position
        store.saveVideoPositionMs(videoFile, positionMs = 118_000, durationMs = 120_000)
        assertEquals(0, store.getVideoPositionMs(videoFile))

        store.savePdfPage(pdfFile, pageIndex = 14)
        assertEquals(14, store.getPdfPage(pdfFile))
    }

    private class FakeAudioEngine : AudioEngineAdapter {
        override var isReleased: Boolean = false
        var lastVolume: Float = 1.0f
        private var posMs: Int = 0
        private var playing: Boolean = false

        override fun prepare(
            path: String,
            onPrepared: (durationMs: Int) -> Unit,
            onCompletion: () -> Unit,
            onError: (what: Int, extra: Int) -> Unit,
        ) {
            isReleased = false
            posMs = 0
            onPrepared(180_000)
        }

        override fun start() { playing = true }
        override fun pause() { playing = false }
        override fun stop() { playing = false }
        override fun release() { playing = false; isReleased = true }
        override fun seekTo(positionMs: Int) { posMs = positionMs }
        override fun setVolume(volume: Float) { lastVolume = volume }
        override fun getCurrentPosition(): Int = posMs
        override fun isPlayingNow(): Boolean = playing
    }
}
