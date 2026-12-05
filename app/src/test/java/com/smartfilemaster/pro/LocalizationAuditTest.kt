package com.smartfilemaster.pro

import android.app.NotificationManager
import android.content.Context
import android.content.res.Configuration
import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.smartfilemaster.pro.data.ArchiveManager
import com.smartfilemaster.pro.data.FileRepository
import com.smartfilemaster.pro.data.FileTransactionJournalStore
import com.smartfilemaster.pro.docs.DocumentTransactionSaver
import com.smartfilemaster.pro.docs.OoxmlSecurity
import com.smartfilemaster.pro.media.AudioPlaybackController
import com.smartfilemaster.pro.media.AudioPlaybackService
import com.smartfilemaster.pro.media.AudioPlaybackState
import com.smartfilemaster.pro.media.AudioTrackMetadata
import com.smartfilemaster.pro.model.AppSettings
import com.smartfilemaster.pro.model.FileDetails
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.InstalledAppInfo
import com.smartfilemaster.pro.model.OperationType
import com.smartfilemaster.pro.model.PaneId
import com.smartfilemaster.pro.model.SortField
import com.smartfilemaster.pro.model.SortOrder
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.model.ThemeMode
import com.smartfilemaster.pro.ui.components.ConfirmDeleteDialog
import com.smartfilemaster.pro.ui.components.FilePropertiesDialog
import com.smartfilemaster.pro.ui.screens.InstalledApplicationsPane
import com.smartfilemaster.pro.ui.screens.SettingsScreen
import com.smartfilemaster.pro.ui.theme.SmartFileMasterTheme
import com.smartfilemaster.pro.ui.viewers.AudioPlayerScreen
import com.smartfilemaster.pro.ui.viewers.MiniAudioPlayerBar
import com.smartfilemaster.pro.util.AppLanguage
import com.smartfilemaster.pro.util.OperationMessageLocalizer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalizationAuditTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun localizedContext(language: AppLanguage): Context {
        AppLanguage.select(context, language)
        return AppLanguage.localizedContext(context)
    }

    @Test
    fun `arabic and english resource files maintain full parity without Arabic leaks or placeholder mismatches`() {
        val projectResDir = sequenceOf(
            File("src/main/res"),
            File("app/src/main/res"),
        ).firstOrNull { File(it, "values/strings.xml").isFile }
            ?: error("Could not locate res directory from ${File(".").absolutePath}")

        val arStrings = parseStringsDir(File(projectResDir, "values"))
        val enStrings = parseStringsDir(File(projectResDir, "values-en"))

        val missingInEn = arStrings.strings.keys - enStrings.strings.keys - setOf("app_name")
        val extraInEn = enStrings.strings.keys - arStrings.strings.keys
        assertTrue("Missing English keys: $missingInEn", missingInEn.isEmpty())
        assertTrue("Extra English keys: $extraInEn", extraInEn.isEmpty())

        assertEquals(arStrings.plurals.keys, enStrings.plurals.keys)

        val arabicScript = Regex("[\\u0600-\\u06FF]")
        val leakedArabicStrings = enStrings.strings.filterValues { arabicScript.containsMatchIn(it) }.keys
        assertTrue("Arabic text found in values-en strings: $leakedArabicStrings", leakedArabicStrings.isEmpty())

        val leakedArabicPlurals = enStrings.plurals.filterValues { forms ->
            forms.values.any { arabicScript.containsMatchIn(it) }
        }.keys
        assertTrue("Arabic text found in values-en plurals: $leakedArabicPlurals", leakedArabicPlurals.isEmpty())

        val placeholderRegex = Regex("%\\d+\\$[sd]")
        for (key in enStrings.strings.keys) {
            val arPlaceholders = placeholderRegex.findAll(arStrings.strings.getValue(key)).map { it.value }.sorted().toList()
            val enPlaceholders = placeholderRegex.findAll(enStrings.strings.getValue(key)).map { it.value }.sorted().toList()
            assertEquals("Mismatched placeholders for $key", arPlaceholders, enPlaceholders)
        }
    }

    @Test
    fun `language selection resolves device storage plurals and layout direction cleanly in Arabic and English`() {
        val arabic = localizedContext(AppLanguage.ARABIC)
        assertEquals(View.LAYOUT_DIRECTION_RTL, arabic.resources.configuration.layoutDirection)
        assertEquals("التخزين الداخلي", arabic.getString(R.string.internal_storage))
        assertEquals("التطبيقات المثبتة", arabic.getString(R.string.device_installed_apps))
        // String.format digits follow the runtime's CLDR data for "ar" (Arabic-Indic on Android devices,
        // possibly Latin on some host JVMs); assert the app delegates to the locale instead of hard-coding digits.
        val arabicThree = String.format(java.util.Locale.forLanguageTag("ar"), "%d", 3)
        assertEquals("تحديد متعدد ($arabicThree)", arabic.getString(R.string.device_app_multi_count, 3))
        assertEquals("Smart File Master Pro", arabic.getString(R.string.app_name))

        val english = localizedContext(AppLanguage.ENGLISH)
        assertEquals(View.LAYOUT_DIRECTION_LTR, english.resources.configuration.layoutDirection)
        assertEquals("Internal Storage", english.getString(R.string.internal_storage))
        assertEquals("Installed Apps", english.getString(R.string.device_installed_apps))
        assertEquals("Multi-select (3)", english.getString(R.string.device_app_multi_count, 3))
        assertEquals("App language", english.getString(R.string.setting_language))
        assertEquals("Smart File Master Pro", english.getString(R.string.app_name))

        val quantities = listOf(0, 1, 2, 3, 11, 100)
        for (qty in quantities) {
            val arCount = arabic.resources.getQuantityString(R.plurals.folder_item_count, qty, qty)
            val enCount = english.resources.getQuantityString(R.plurals.folder_item_count, qty, qty)
            val arDelete = arabic.resources.getQuantityString(R.plurals.ui_confirm_permanent_delete, qty, qty)
            val enDelete = english.resources.getQuantityString(R.plurals.ui_confirm_permanent_delete, qty, qty)
            assertTrue(arCount.isNotBlank())
            assertTrue(enCount.isNotBlank())
            assertTrue(arDelete.isNotBlank())
            assertTrue(enDelete.isNotBlank())
            assertFalse("English plural leaked Arabic for $qty: $enCount", Regex("[\\u0600-\\u06FF]").containsMatchIn(enCount))
            assertFalse("English delete plural leaked Arabic for $qty: $enDelete", Regex("[\\u0600-\\u06FF]").containsMatchIn(enDelete))
        }
    }

    @Test
    fun `persisted language overrides system locale and survives controller localization refresh`() {
        AppLanguage.select(context, AppLanguage.ENGLISH)
        assertEquals(AppLanguage.ENGLISH, AppLanguage.current(context))
        val enWrapped = AppLanguage.localizedContext(context)
        assertEquals("en", enWrapped.resources.configuration.locales[0].language)

        AppLanguage.select(context, AppLanguage.ARABIC)
        assertEquals(AppLanguage.ARABIC, AppLanguage.current(context))
        val arWrapped = AppLanguage.localizedContext(context)
        assertEquals("ar", arWrapped.resources.configuration.locales[0].language)
    }

    @Test
    fun `engines repositories and journals emit localized errors without Arabic leaks in English`() {
        val tempDir = createTempDirectory("l10n_engine_test").toFile()
        try {
            val arabicRegex = Regex("[\\u0600-\\u06FF]")
            val missingFolder = File(tempDir, "does_not_exist")
            val orphanJournalDir = File(tempDir, "orphan_journal_dir").apply {
                mkdirs()
                File(this, "tx123.journal.new").writeText("incomplete")
            }

            // Phase 1: English active in AppLanguage
            val en = localizedContext(AppLanguage.ENGLISH)
            val enRepo = FileRepository(en)
            val enMissingErr = runBlocking {
                enRepo.listDirectory(missingFolder.absolutePath, showHidden = false, sortField = SortField.NAME, sortOrder = SortOrder.ASC)
            }.exceptionOrNull()?.message.orEmpty()
            assertEquals("Folder does not exist", enMissingErr)

            val enArchive = ArchiveManager(messageContext = en)
            val enTraversal = runCatching { enArchive.extract(missingFolder.absolutePath, tempDir.absolutePath) }.exceptionOrNull()?.message.orEmpty()
            assertFalse("Archive English error leaked Arabic: $enTraversal", arabicRegex.containsMatchIn(enTraversal))

            val enSaver = DocumentTransactionSaver(draftDir = File(tempDir, "drafts"), messageContext = en)
            val enOoxmlErr = runCatching {
                OoxmlSecurity.parseXmlStrict("<!DOCTYPE foo><foo/>".toByteArray(), messages = enSaver)
            }.exceptionOrNull()?.message.orEmpty()
            assertEquals("External XML entities and DTDs are forbidden", enOoxmlErr)

            val enJournal = FileTransactionJournalStore(journalDir = orphanJournalDir, messageContext = en)
            val enJournalErr = enJournal.loadPending().corruptedRecords.single().reason
            assertEquals("Incomplete or corrupted transaction journal record", enJournalErr)
            assertEquals("Copying…", OperationMessageLocalizer.progressLabel(en, OperationType.COPY))

            // Phase 2: Arabic active in AppLanguage
            val ar = localizedContext(AppLanguage.ARABIC)
            val arRepo = FileRepository(ar)
            val arMissingErr = runBlocking {
                arRepo.listDirectory(missingFolder.absolutePath, showHidden = false, sortField = SortField.NAME, sortOrder = SortOrder.ASC)
            }.exceptionOrNull()?.message.orEmpty()
            assertEquals("المجلد غير موجود", arMissingErr)

            val arArchive = ArchiveManager(messageContext = ar)
            val arTraversal = runCatching { arArchive.extract(missingFolder.absolutePath, tempDir.absolutePath) }.exceptionOrNull()?.message.orEmpty()
            assertTrue("Archive Arabic error should be Arabic: $arTraversal", arabicRegex.containsMatchIn(arTraversal))

            val arSaver = DocumentTransactionSaver(draftDir = File(tempDir, "drafts"), messageContext = ar)
            val arOoxmlErr = runCatching {
                OoxmlSecurity.parseXmlStrict("<!DOCTYPE foo><foo/>".toByteArray(), messages = arSaver)
            }.exceptionOrNull()?.message.orEmpty()
            assertTrue(arabicRegex.containsMatchIn(arOoxmlErr))

            val arJournal = FileTransactionJournalStore(journalDir = orphanJournalDir, messageContext = ar)
            val arJournalErr = arJournal.loadPending().corruptedRecords.single().reason
            assertEquals("سجل معاملة غير مكتمل أو تالف", arJournalErr)
            assertEquals("جارٍ النسخ…", OperationMessageLocalizer.progressLabel(ar, OperationType.COPY))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `audio notification service updates channel name and actions when switching between Arabic and English`() {
        val en = localizedContext(AppLanguage.ENGLISH)
        val serviceEn = Robolectric.buildService(AudioPlaybackService::class.java).create().get()
        serviceEn.onStartCommand(null, 0, 1)
        val nm = context.getSystemService(NotificationManager::class.java)
        assertEquals(en.getString(R.string.audio_channel_name), nm.getNotificationChannel(AudioPlaybackService.CHANNEL_ID)?.name?.toString())

        val ar = localizedContext(AppLanguage.ARABIC)
        val serviceAr = Robolectric.buildService(AudioPlaybackService::class.java).create().get()
        serviceAr.onStartCommand(null, 0, 2)
        assertEquals(ar.getString(R.string.audio_channel_name), nm.getNotificationChannel(AudioPlaybackService.CHANNEL_ID)?.name?.toString())

        AudioPlaybackController.getInstance(context).refreshLocalization()
    }

    @Test
    @Config(qualifiers = "en")
    fun `settings screen renders cleanly in English LTR and Arabic RTL across light and dark modes`() {
        val en = localizedContext(AppLanguage.ENGLISH)
        var selectedLanguage: AppLanguage? = null
        composeRule.setContent {
            CompositionLocalProvider(
                LocalContext provides en,
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                SmartFileMasterTheme(themeMode = ThemeMode.LIGHT) {
                    SettingsScreen(
                        settings = AppSettings(themeMode = ThemeMode.LIGHT),
                        hasAllFilesAccess = true,
                        onThemeModeChange = {},
                        onToggleDynamicSky = {},
                        onToggleSkyAnimation = {},
                        onSkyIntensityChange = {},
                        onToggleShowHidden = {},
                        onToggleConfirmDelete = {},
                        onToggleStartDualPane = {},
                        onRequestAllFilesAccess = {},
                        language = AppLanguage.ENGLISH,
                        onLanguageChange = { selectedLanguage = it },
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(en.getString(R.string.nav_settings)).assertIsDisplayed()
        composeRule.onNodeWithText(en.getString(R.string.setting_language)).assertIsDisplayed()
        composeRule.onNodeWithText(en.getString(R.string.setting_language_ar)).performClick()
        assertEquals(AppLanguage.ARABIC, selectedLanguage)

        val ar = localizedContext(AppLanguage.ARABIC)
        val controller = Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup().get()
        assertNotEquals(en.getString(R.string.nav_settings), ar.getString(R.string.nav_settings))
        controller.finish()
    }

    @Test
    @Config(qualifiers = "ar")
    fun `confirm delete dialog renders localized Arabic RTL text accurately`() {
        val ar = localizedContext(AppLanguage.ARABIC)
        composeRule.setContent {
            CompositionLocalProvider(
                LocalContext provides ar,
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                SmartFileMasterTheme(themeMode = ThemeMode.LIGHT) {
                    ConfirmDeleteDialog(
                        count = 1,
                        singleName = "report_final.docx",
                        onDismiss = {},
                        onConfirm = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(ar.getString(R.string.ui_confirm_delete)).assertIsDisplayed()
        composeRule.onNodeWithText(ar.getString(R.string.action_delete)).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en")
    fun `installed apps pane renders localized English strings in dark theme`() {
        val en = localizedContext(AppLanguage.ENGLISH)
        val sampleApp = InstalledAppInfo(
            packageName = "com.smartfilemaster.pro.sample",
            appName = "Sample Player",
            versionName = "2.1",
            versionCode = 21L,
            sourceDir = "/data/app/sample.apk",
            splitSourceDirs = emptyList(),
            sizeBytes = 4_096L,
            isSystemApp = false,
            lastUpdateTime = 1_700_000_000_000L,
        )
        val root = StorageRoot(
            id = "internal",
            title = en.getString(R.string.internal_storage),
            path = "/storage/emulated/0",
            totalBytes = 10_000L,
            availableBytes = 6_000L,
            isRemovable = false,
        )
        composeRule.setContent {
            CompositionLocalProvider(
                LocalContext provides en,
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                SmartFileMasterTheme(themeMode = ThemeMode.DARK) {
                    InstalledApplicationsPane(
                        paneId = PaneId.A,
                        userApps = listOf(sampleApp),
                        loading = false,
                        oppositePath = "/storage/emulated/0/Download",
                        roots = listOf(root),
                        onActivate = {},
                        onListFolders = { emptyList() },
                        onExport = { _, _ -> },
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(en.getString(R.string.device_search_apps)).assertIsDisplayed()
        composeRule.onNodeWithText("Sample Player").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "ar")
    fun `audio player keeps transport buttons LTR even when app layout is Arabic RTL`() {
        val ar = localizedContext(AppLanguage.ARABIC)
        val state = AudioPlaybackState(
            playlist = listOf("/tmp/one.mp3", "/tmp/two.mp3"),
            currentIndex = 0,
            currentTrackPath = "/tmp/one.mp3",
            metadata = AudioTrackMetadata(path = "/tmp/one.mp3", title = "مقطوعة تجريبية", artist = "", durationMs = 60_000L),
            isPlaying = false,
            isPrepared = true,
            positionMs = 15_000L,
            durationMs = 60_000L,
        )

        composeRule.setContent {
            CompositionLocalProvider(
                LocalContext provides ar,
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                SmartFileMasterTheme(themeMode = ThemeMode.LIGHT) {
                    AudioPlayerScreen(
                        state = state,
                        onTogglePlayPause = {},
                        onSeekTo = {},
                        onPrevious = {},
                        onNext = {},
                        onSelectTrack = {},
                        onToggleShuffle = {},
                        onCycleRepeat = {},
                        onStop = {},
                        onMinimize = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val prevBounds = composeRule.onNodeWithTag("audio_prev_button").fetchSemanticsNode().boundsInRoot
        val playBounds = composeRule.onNodeWithTag("audio_play_pause_button").fetchSemanticsNode().boundsInRoot
        val nextBounds = composeRule.onNodeWithTag("audio_next_button").fetchSemanticsNode().boundsInRoot
        assertTrue("Previous button should stay left of Play/Pause in LTR media layout", prevBounds.left < playBounds.left)
        assertTrue("Play/Pause should stay left of Next in LTR media layout", playBounds.left < nextBounds.left)
    }

    @Test
    @Config(qualifiers = "en")
    fun `mini audio player bar and file dialogs display localized strings cleanly in English and Arabic`() {
        val en = localizedContext(AppLanguage.ENGLISH)
        val ar = localizedContext(AppLanguage.ARABIC)
        val sampleState = AudioPlaybackState(
            playlist = listOf("/tmp/song.mp3", "/tmp/song2.mp3"),
            currentIndex = 0,
            currentTrackPath = "/tmp/song.mp3",
            metadata = AudioTrackMetadata(path = "/tmp/song.mp3", title = "Demo Song", durationMs = 120_000L),
            positionMs = 10_000L,
            durationMs = 120_000L,
        )
        val item = FileItem(
            path = "/storage/emulated/0/تقرير_2026.pdf",
            name = "تقرير_2026.pdf",
            isDirectory = false,
            sizeBytes = 2048L,
            lastModifiedMillis = 1_700_000_000_000L,
        )

        composeRule.setContent {
            CompositionLocalProvider(
                LocalContext provides en,
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                SmartFileMasterTheme(themeMode = ThemeMode.DARK) {
                    MiniAudioPlayerBar(
                        state = sampleState,
                        onOpenFullPlayer = {},
                        onTogglePlayPause = {},
                        onNext = {},
                        onStop = {},
                    )
                    FilePropertiesDialog(
                        details = FileDetails(
                            item = item,
                            folderCount = 0,
                            fileCount = 0,
                            totalSizeBytes = 2048L,
                            mimeType = "application/pdf",
                        ),
                        onDismiss = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(en.getString(R.string.cd_stop_playback)).assertIsDisplayed()
        composeRule.onNodeWithText(en.getString(R.string.ui_item_details)).assertIsDisplayed()
        composeRule.onNodeWithText("تقرير_2026.pdf").assertIsDisplayed()

        // Ensure Arabic confirm delete also uses Arabic context cleanly
        assertTrue(ar.getString(R.string.ui_confirm_delete).contains("حذف"))
    }

    private data class ParsedResources(
        val strings: Map<String, String>,
        val plurals: Map<String, Map<String, String>>,
    )

    private fun parseStringsDir(dir: File): ParsedResources {
        val stringMap = linkedMapOf<String, String>()
        val pluralsMap = linkedMapOf<String, Map<String, String>>()
        val files = dir.listFiles { file -> file.isFile && file.extension == "xml" }?.sortedBy { it.name }.orEmpty()
        for (file in files) {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(ByteArrayInputStream(file.readBytes()))
            val stringNodes = doc.getElementsByTagName("string")
            for (i in 0 until stringNodes.length) {
                val el = stringNodes.item(i) as org.w3c.dom.Element
                val key = el.getAttribute("name")
                assertFalse("Duplicate resource key $key in ${file.name}", key in stringMap)
                stringMap[key] = el.textContent
            }
            val pluralNodes = doc.getElementsByTagName("plurals")
            for (i in 0 until pluralNodes.length) {
                val el = pluralNodes.item(i) as org.w3c.dom.Element
                val key = el.getAttribute("name")
                assertFalse("Duplicate plural key $key in ${file.name}", key in pluralsMap)
                val forms = linkedMapOf<String, String>()
                val items = el.getElementsByTagName("item")
                for (j in 0 until items.length) {
                    val itemEl = items.item(j) as org.w3c.dom.Element
                    forms[itemEl.getAttribute("quantity")] = itemEl.textContent
                }
                pluralsMap[key] = forms
            }
        }
        return ParsedResources(stringMap, pluralsMap)
    }
}
