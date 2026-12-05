package com.smartfilemaster.pro

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.smartfilemaster.pro.data.AppManagerRepository
import com.smartfilemaster.pro.data.FileRepository
import com.smartfilemaster.pro.model.FileCategory
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.InstalledAppInfo
import com.smartfilemaster.pro.model.SortField
import com.smartfilemaster.pro.model.SortOrder
import com.smartfilemaster.pro.ui.components.FileTypeIcon
import com.smartfilemaster.pro.ui.components.VideoThumbnailCache
import com.smartfilemaster.pro.ui.components.videoFrameExtractorOverrideForTest
import com.smartfilemaster.pro.ui.screens.AppManagerScreen
import com.smartfilemaster.pro.ui.theme.SmartFileMasterTheme
import com.smartfilemaster.pro.util.FileFormatters
import com.smartfilemaster.pro.viewmodel.SAVED_APKS_TAB
import androidx.compose.runtime.mutableIntStateOf
import com.smartfilemaster.pro.viewmodel.AppManagerViewModel
import com.smartfilemaster.pro.viewmodel.AppSortOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipFile
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h800dp")
class AppManagerAndFileTypesPhase0304Test {

    @get:Rule
    val composeRule = createComposeRule()

    private val appContext: Application = ApplicationProvider.getApplicationContext()
    private val tempWorkspace: File = createTempDirectory("phase0304_test").toFile()

    @org.junit.Before
    fun clearFileProviderCacheBefore() {
        clearFileProviderCache()
    }

    @After
    fun tearDown() {
        clearFileProviderCache()
        videoFrameExtractorOverrideForTest = null
        VideoThumbnailCache.clearForTest()
        tempWorkspace.deleteRecursively()
    }

    private fun clearFileProviderCache() {
        runCatching {
            val field = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache")
            field.isAccessible = true
            val cache = field.get(null) as? MutableMap<*, *>
            cache?.clear()
        }
    }

    // ---------------------------------------------------------
    // Phase 03: App Filtering, Sorting, Export, Split APKs, FileProvider
    // ---------------------------------------------------------

    @Test
    fun `app manager excludes system packages and sorts user apps by name size install update`() {
        val u1 = InstalledAppInfo(
            packageName = "com.alpha.notes",
            appName = "Zeta Notes",
            versionName = "1.2",
            versionCode = 12L,
            sourceDir = "/fake/z.apk",
            splitSourceDirs = emptyList(),
            sizeBytes = 5_000L,
            isSystemApp = false,
            lastUpdateTime = 200L,
            firstInstallTime = 100L,
        )
        val u2 = InstalledAppInfo(
            packageName = "com.beta.camera",
            appName = "Alpha Camera",
            versionName = "3.0",
            versionCode = 30L,
            sourceDir = "/fake/a.apk",
            splitSourceDirs = listOf("/fake/a_arm64.apk"),
            sizeBytes = 25_000L,
            isSystemApp = false,
            lastUpdateTime = 150L,
            firstInstallTime = 300L,
        )
        val s1 = InstalledAppInfo(
            packageName = "com.android.settings",
            appName = "System Settings",
            versionName = "14",
            versionCode = 34L,
            sourceDir = "/fake/s.apk",
            splitSourceDirs = emptyList(),
            sizeBytes = 12_000L,
            isSystemApp = true,
            lastUpdateTime = 500L,
            firstInstallTime = 50L,
        )

        val userList = AppManagerViewModel.filterAndSortApps(
            listOf(u1, u2, s1), "", AppSortOption.NAME
        )
        assertEquals(listOf("Alpha Camera", "Zeta Notes"), userList.map { it.appName })

        val sysList = AppManagerViewModel.filterAndSortApps(
            listOf(u1, u2, s1), "com.android", AppSortOption.NAME
        )
        assertTrue(sysList.isEmpty())

        val bySize = AppManagerViewModel.filterAndSortApps(
            listOf(u1, u2, s1), "", AppSortOption.SIZE
        )
        assertEquals(listOf("Alpha Camera", "Zeta Notes"), bySize.map { it.appName })

        val byInstalled = AppManagerViewModel.filterAndSortApps(
            listOf(u1, u2, s1), "", AppSortOption.INSTALLED
        )
        assertEquals(listOf("Alpha Camera", "Zeta Notes"), byInstalled.map { it.appName })

        val byUpdated = AppManagerViewModel.filterAndSortApps(
            listOf(u1, u2, s1), "", AppSortOption.UPDATED
        )
        assertEquals(listOf("Zeta Notes", "Alpha Camera"), byUpdated.map { it.appName })

        val searchByPkg = AppManagerViewModel.filterAndSortApps(
            listOf(u1, u2, s1), "camera", AppSortOption.NAME
        )
        assertEquals(listOf("com.beta.camera"), searchByPkg.map { it.packageName })
    }

    @Test
    fun `single and split apk export respects user target dir prevents overwrite and fails on missing split`() = runBlocking {
        val fileRepo = FileRepository(appContext)
        val appRepo = AppManagerRepository(appContext, fileRepo)

        val srcDir = File(tempWorkspace, "src_apks").apply { mkdirs() }
        val baseApk = File(srcDir, "base.apk").apply { writeBytes("BASE_APK_DATA".repeat(200).toByteArray()) }
        val splitAbi = File(srcDir, "split_config.arm64_v8a.apk").apply { writeBytes("SPLIT_ABI_DATA".repeat(120).toByteArray()) }
        val splitLang = File(srcDir, "split_config.ar.apk").apply { writeBytes("SPLIT_AR_DATA".repeat(80).toByteArray()) }

        val customExportDir = File(tempWorkspace, "MyCustomExports").apply { mkdirs() }

        val singleApp = InstalledAppInfo(
            packageName = "com.demo.single",
            appName = "SingleTool",
            versionName = "1.0",
            versionCode = 1L,
            sourceDir = baseApk.absolutePath,
            splitSourceDirs = emptyList(),
            sizeBytes = baseApk.length(),
            isSystemApp = false,
            lastUpdateTime = 1000L,
        )

        val splitApp = InstalledAppInfo(
            packageName = "com.demo.split",
            appName = "SplitSuite",
            versionName = "2.5",
            versionCode = 25L,
            sourceDir = baseApk.absolutePath,
            splitSourceDirs = listOf(splitAbi.absolutePath, splitLang.absolutePath),
            sizeBytes = baseApk.length() + splitAbi.length() + splitLang.length(),
            isSystemApp = false,
            lastUpdateTime = 2000L,
        )

        // Export single APK twice -> no overwrite, unique suffix
        val progressEvents = mutableListOf<Pair<Long, Long>>()
        val firstSingle = appRepo.exportApk(singleApp, targetDir = customExportDir) { c, t ->
            progressEvents.add(c to t)
        }.getOrThrow()
        val secondSingle = appRepo.exportApk(singleApp, targetDir = customExportDir).getOrThrow()

        assertEquals("SingleTool_v1.0.apk", firstSingle.name)
        assertEquals("SingleTool_v1.0 (1).apk", secondSingle.name)
        assertEquals(baseApk.readBytes().toList(), firstSingle.readBytes().toList())
        assertTrue(progressEvents.isNotEmpty())
        assertEquals(progressEvents.last().first, progressEvents.last().second)

        // Export split APK -> exports .apks archive containing ALL 3 APK files
        val firstSplit = appRepo.exportApk(splitApp, targetDir = customExportDir).getOrThrow()
        val secondSplit = appRepo.exportApk(splitApp, targetDir = customExportDir).getOrThrow()
        assertEquals("SplitSuite_v2.5.apks", firstSplit.name)
        assertEquals("SplitSuite_v2.5 (1).apks", secondSplit.name)

        ZipFile(firstSplit).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toSet()
            assertEquals(setOf("base.apk", "split_config.arm64_v8a.apk", "split_config.ar.apk"), names)
        }

        // scanSavedApks finds both .apk and .apks archives with accurate part count
        val saved = appRepo.scanSavedApks(extraDirs = listOf(customExportDir))
        val scannedSplit = saved.firstOrNull { it.fileItem.path == firstSplit.absolutePath }
        assertNotNull(scannedSplit)
        assertTrue(scannedSplit!!.isSplitArchive)
        assertEquals(3, scannedSplit.splitPartCount)

        // Missing split part -> must FAIL cleanly and never export an incomplete base APK
        val brokenSplitApp = splitApp.copy(
            appName = "BrokenSplit",
            splitSourceDirs = listOf(splitAbi.absolutePath, File(srcDir, "missing_split.apk").absolutePath),
        )
        val brokenResult = appRepo.exportApk(brokenSplitApp, targetDir = customExportDir)
        assertTrue(brokenResult.isFailure)
        assertFalse(File(customExportDir, "BrokenSplit_v2.5.apk").exists())
        assertFalse(File(customExportDir, "BrokenSplit_v2.5.apks").exists())
    }

    @Test
    fun `apk export cancellation deletes staging temp file cleanly`() = runBlocking {
        val fileRepo = FileRepository(appContext)
        val appRepo = AppManagerRepository(appContext, fileRepo)
        val srcDir = File(tempWorkspace, "cancel_src").apply { mkdirs() }
        val bigApk = File(srcDir, "base.apk").apply { writeBytes(ByteArray(64 * 1024) { 42 }) }
        val exportDir = File(tempWorkspace, "cancel_out").apply { mkdirs() }

        val app = InstalledAppInfo(
            packageName = "com.demo.cancel",
            appName = "CancelApp",
            versionName = "1.0",
            versionCode = 1L,
            sourceDir = bigApk.absolutePath,
            splitSourceDirs = emptyList(),
            sizeBytes = bigApk.length(),
            isSystemApp = false,
            lastUpdateTime = 1000L,
        )

        var thrown = false
        try {
            appRepo.exportApk(
                app = app,
                targetDir = exportDir,
                isCancelled = { true },
            )
        } catch (_: CancellationException) {
            thrown = true
        }

        assertTrue(thrown)
        assertEquals(emptyList<File>(), exportDir.listFiles()?.toList().orEmpty())
    }

    @Test
    fun `fileprovider share uri succeeds for exported apk and apks`() {
        // androidx FileProvider matches roots with '/' separators, which never match Windows host paths under Robolectric.
        Assume.assumeFalse("FileProvider root matching needs POSIX paths", File.separatorChar == '\\')
        val providerDir = File(appContext.filesDir, "share_phase03_test").apply { mkdirs() }
        try {
            val apk = File(providerDir, "demo.apk").apply { writeText("apk") }
            val apks = File(providerDir, "bundle.apks").apply { writeText("apks") }

            val apkUri = FileFormatters.getShareUri(appContext, apk)
            val apksUri = FileFormatters.getShareUri(appContext, apks)

            val authority = "${appContext.packageName}.fileprovider"
            assertNotNull(runCatching {
                androidx.core.content.FileProvider.getUriForFile(appContext, authority, apk.canonicalFile)
            }.exceptionOrNull()?.message, apkUri)
            assertNotNull(runCatching {
                androidx.core.content.FileProvider.getUriForFile(appContext, authority, apks.canonicalFile)
            }.exceptionOrNull()?.message, apksUri)
            assertEquals("content", apkUri!!.scheme)
            assertEquals("com.smartfilemaster.pro.fileprovider", apkUri.authority)
            assertEquals("application/vnd.android.package-archive", FileFormatters.getMimeType(apk))
            assertEquals("application/zip", FileFormatters.getMimeType(apks))
        } finally {
            providerDir.deleteRecursively()
        }
    }

    @Test
    fun `fileprovider share uri rejects symlinks directories trash internal private paths and unconfigured roots`() {
        // androidx FileProvider matches roots with '/' separators, which never match Windows host paths under Robolectric.
        Assume.assumeFalse("FileProvider root matching needs POSIX paths", File.separatorChar == '\\')
        val providerDir = File(appContext.filesDir, "share_sec_test").apply { mkdirs() }
        val journalDir = File(appContext.filesDir, "sfm_journal").apply { mkdirs() }
        val datastoreDir = File(appContext.filesDir, "datastore").apply { mkdirs() }
        val trashDir = File(appContext.filesDir, ".sfm_trash").apply { mkdirs() }
        try {
            val normalFile = File(providerDir, "report.txt").apply { writeText("ok") }
            val journalFile = File(journalDir, "op.journal").apply { writeText("secret_journal") }
            val datastoreFile = File(datastoreDir, "prefs.preferences_pb").apply { writeText("secret_prefs") }
            val trashFile = File(trashDir, "trashed.txt").apply { writeText("trashed") }
            val symlinkFile = File(providerDir, "sym_report.txt")
            val symlinkDir = File(providerDir, "sym_dir")
            val unconfiguredFile = File(tempWorkspace, "outside_root.txt").apply { writeText("outside") }

            try {
                Files.createSymbolicLink(symlinkFile.toPath(), normalFile.toPath())
                Files.createSymbolicLink(symlinkDir.toPath(), providerDir.toPath())
            } catch (e: java.nio.file.FileSystemException) {
                Assume.assumeNoException("Symbolic links are not available in this environment", e)
            }
            val viaSymlinkDir = File(symlinkDir, "report.txt")

            val uriOrNull = FileFormatters.getShareUri(appContext, normalFile)
            assertNotNull(
                "Expected non-null share URI for ${normalFile.absolutePath} (canon=${normalFile.canonicalPath}, filesDir=${appContext.filesDir.absolutePath}, dataDir=${appContext.dataDir?.absolutePath}, direct=${runCatching { androidx.core.content.FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", normalFile.canonicalFile) }.exceptionOrNull()})",
                uriOrNull,
            )
            assertNull(FileFormatters.getShareUri(appContext, providerDir))
            assertNull(FileFormatters.getShareUri(appContext, symlinkFile))
            assertNull(FileFormatters.getShareUri(appContext, viaSymlinkDir))
            assertNull(FileFormatters.getShareUri(appContext, journalFile))
            assertNull(FileFormatters.getShareUri(appContext, datastoreFile))
            assertNull(FileFormatters.getShareUri(appContext, trashFile))
            assertNull(FileFormatters.getShareUri(appContext, unconfiguredFile))
            assertNull(FileFormatters.getShareUri(appContext, File(providerDir, "missing.txt")))
        } finally {
            providerDir.deleteRecursively()
            journalDir.deleteRecursively()
            datastoreDir.deleteRecursively()
            trashDir.deleteRecursively()
        }
    }

    @Test
    fun `app manager shows user apps and the split badge for legacy system and all selections`() {
        val userApp = InstalledAppInfo(
            packageName = "com.user.split",
            appName = "UserSplitApp",
            versionName = "2.1",
            versionCode = 21L,
            sourceDir = "/fake/base.apk",
            splitSourceDirs = listOf("/fake/s1.apk", "/fake/s2.apk"),
            sizeBytes = 4_200_000L,
            isSystemApp = false,
            lastUpdateTime = 2000L,
            firstInstallTime = 1000L,
        )
        val systemApp = InstalledAppInfo(
            packageName = "com.sys.core",
            appName = "SystemCoreApp",
            versionName = "1.0",
            versionCode = 1L,
            sourceDir = "/fake/sys.apk",
            splitSourceDirs = emptyList(),
            sizeBytes = 1_100_000L,
            isSystemApp = true,
            lastUpdateTime = 1500L,
            firstInstallTime = 500L,
        )
        val selectedTab = mutableIntStateOf(2) // Former All filter value.

        composeRule.setContent {
            SmartFileMasterTheme {
                AppManagerScreen(
                    userApps = listOf(userApp, systemApp),
                    savedApks = emptyList(),
                    isLoading = false,
                    selectedTab = selectedTab.intValue,
                    searchQuery = "",
                    sortOption = AppSortOption.NAME,
                    selectedPackages = emptySet(),
                    exportDirectoryPath = tempWorkspace.absolutePath,
                    onTabChange = { selectedTab.intValue = it },
                    onSearchChange = {},
                    onSortChange = {},
                    onTogglePackageSelection = {},
                    onClearSelection = {},
                    onExportApk = {},
                    onExportSelectedApks = {},
                    onDeleteSavedApk = {},
                    onRefresh = {},
                )
            }
        }

        composeRule.onNodeWithTag("app_tab_user").assertDoesNotExist()
        composeRule.onNodeWithTag("app_tab_system").assertDoesNotExist()
        composeRule.onNodeWithTag("app_tab_all").assertDoesNotExist()
        composeRule.onNodeWithTag("app_tab_saved").assertIsDisplayed()
        composeRule.onNodeWithTag("export_dir_strip").assertIsDisplayed()
        composeRule.onNodeWithText("UserSplitApp").assertIsDisplayed()
        composeRule.onNodeWithText("SystemCoreApp").assertDoesNotExist()
        composeRule.onNodeWithText("Split APK (3)").assertIsDisplayed()

        composeRule.runOnIdle { selectedTab.intValue = 1 } // Former System filter value.
        composeRule.onNodeWithText("UserSplitApp").assertIsDisplayed()
        composeRule.onNodeWithText("SystemCoreApp").assertDoesNotExist()

        composeRule.onNodeWithTag("app_tab_saved").performClick()
        assertEquals(SAVED_APKS_TAB, selectedTab.intValue)
        composeRule.onNodeWithText("UserSplitApp").assertDoesNotExist()
        composeRule.onNodeWithTag("app_tab_saved").performClick()
        composeRule.onNodeWithText("UserSplitApp").assertIsDisplayed()
    }

    // ---------------------------------------------------------
    // Phase 04: Complete File Types, Compound Ext, Never Hide Unknown, Thumbnails
    // ---------------------------------------------------------

    @Test
    fun `file category covers all requested types compound extensions case insensitivity and mime fallback`() {
        val cases = listOf(
            "IMG_001.JPG" to FileCategory.IMAGE,
            "photo.heic" to FileCategory.IMAGE,
            "vector.svg" to FileCategory.IMAGE,
            "shot.dng" to FileCategory.IMAGE,
            "camera.RAW" to FileCategory.IMAGE,
            "scan.tiff" to FileCategory.IMAGE,
            "movie.MKV" to FileCategory.VIDEO,
            "clip.webm" to FileCategory.VIDEO,
            "track.mp3" to FileCategory.AUDIO,
            "voice.opus" to FileCategory.AUDIO,
            "master.flac" to FileCategory.AUDIO,
            "report.pdf" to FileCategory.PDF,
            "contract.DOCX" to FileCategory.DOC,
            "book.epub" to FileCategory.EBOOK,
            "budget.xlsx" to FileCategory.XLS,
            "data.csv" to FileCategory.XLS,
            "deck.pptx" to FileCategory.PPT,
            "archive.zip" to FileCategory.ZIP,
            "backup.RAR" to FileCategory.ZIP,
            "pack.7z" to FileCategory.ZIP,
            "sources.tar.gz" to FileCategory.ZIP,
            "dist.TAR.BZ2" to FileCategory.ZIP,
            "kernel.tar.xz" to FileCategory.ZIP,
            "installer.apk" to FileCategory.APK,
            "bundle.apks" to FileCategory.APK,
            "split.XAPK" to FileCategory.APK,
            "release.aab" to FileCategory.APK,
            "MainActivity.kt" to FileCategory.CODE,
            "config.yaml" to FileCategory.CODE,
            "schema.json" to FileCategory.CODE,
            "style.css" to FileCategory.CODE,
            "font.ttf" to FileCategory.FONT,
            "ui.woff2" to FileCategory.FONT,
            "ubuntu.iso" to FileCategory.DISK_IMAGE,
            "cache.sqlite3" to FileCategory.DATABASE,
            "tool.exe" to FileCategory.EXECUTABLE,
            "link.lnk" to FileCategory.SHORTCUT,
            "notes.unknownext99" to FileCategory.UNKNOWN,
            "README" to FileCategory.UNKNOWN,
            ".hiddenfile" to FileCategory.UNKNOWN,
        )

        for ((name, expected) in cases) {
            val ext = FileCategory.extractCompoundExtension(name)
            val actual = FileCategory.fromExtension(ext, isDirectory = false)
            assertEquals("Mismatch for $name (ext=$ext)", expected, actual)
        }

        assertEquals("tar.gz", FileCategory.extractCompoundExtension("sources.tar.gz"))
        assertEquals("tar.bz2", FileCategory.extractCompoundExtension("dist.TAR.BZ2"))
        assertEquals("tar.xz", FileCategory.extractCompoundExtension("kernel.tar.xz"))
        assertEquals("", FileCategory.extractCompoundExtension(".hiddenfile"))

        // MIME fallback on extensionless/unknown names
        assertEquals(FileCategory.IMAGE, FileCategory.fromNameAndMime("blob_data", false, "image/png"))
        assertEquals(FileCategory.PDF, FileCategory.fromNameAndMime("document_stream", false, "application/pdf"))
        assertEquals(FileCategory.CODE, FileCategory.fromNameAndMime("payload", false, "application/json"))
    }

    @Test
    fun `directory listing preserves unknown extensions and extensionless files`() = runBlocking {
        val repo = FileRepository(appContext)
        val dir = File(tempWorkspace, "listing_unknowns").apply { mkdirs() }
        File(dir, "README").writeText("hello")
        File(dir, "Makefile").writeText("all:")
        File(dir, "mystery.xyz123").writeBytes(byteArrayOf(1, 2, 3))
        File(dir, "archive.tar.gz").writeBytes(byteArrayOf(4, 5, 6))
        File(dir, "bundle.apks").writeBytes(byteArrayOf(7, 8, 9))

        val items = repo.listDirectory(dir.absolutePath, showHidden = false, SortField.NAME, SortOrder.ASC).getOrThrow()
        val byName = items.associateBy { it.name }

        assertEquals(5, items.size)
        assertEquals(FileCategory.UNKNOWN, byName["README"]?.category)
        assertEquals("", byName["README"]?.extension)
        assertEquals(FileCategory.UNKNOWN, byName["mystery.xyz123"]?.category)
        assertEquals(FileCategory.ZIP, byName["archive.tar.gz"]?.category)
        assertEquals("tar.gz", byName["archive.tar.gz"]?.extension)
        assertEquals(FileCategory.APK, byName["bundle.apks"]?.category)
        assertEquals("apks", byName["bundle.apks"]?.extension)
    }

    @Test
    fun `video thumbnail extractor uses lru and negative caches and composes fallback safely`() {
        val videoFile = File(tempWorkspace, "sample.mp4").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val corruptVideo = File(tempWorkspace, "broken.mkv").apply { writeBytes(byteArrayOf(5, 6, 7)) }
        val corruptImage = File(tempWorkspace, "broken.png").apply { writeBytes(byteArrayOf()) }
        val rawImage = File(tempWorkspace, "photo.dng").apply { writeBytes(byteArrayOf(9, 8, 7)) }

        val extractCalls = AtomicInteger()
        val fakeFrame = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        videoFrameExtractorOverrideForTest = { path ->
            extractCalls.incrementAndGet()
            if (path == videoFile.absolutePath) fakeFrame else null
        }

        val itemOk = FileItem(
            name = videoFile.name,
            path = videoFile.absolutePath,
            isDirectory = false,
            sizeBytes = videoFile.length(),
            lastModifiedMillis = 1000L,
            extension = "mp4",
            category = FileCategory.VIDEO,
        )
        val itemBrokenVideo = FileItem(
            name = corruptVideo.name,
            path = corruptVideo.absolutePath,
            isDirectory = false,
            sizeBytes = corruptVideo.length(),
            lastModifiedMillis = 2000L,
            extension = "mkv",
            category = FileCategory.VIDEO,
        )
        val itemBrokenImg = FileItem(
            name = corruptImage.name,
            path = corruptImage.absolutePath,
            isDirectory = false,
            sizeBytes = 0L,
            lastModifiedMillis = 3000L,
            extension = "png",
            category = FileCategory.IMAGE,
        )
        val itemRawImg = FileItem(
            name = rawImage.name,
            path = rawImage.absolutePath,
            isDirectory = false,
            sizeBytes = rawImage.length(),
            lastModifiedMillis = 4000L,
            extension = "dng",
            category = FileCategory.IMAGE,
        )

        composeRule.setContent {
            SmartFileMasterTheme {
                Row {
                    FileTypeIcon(item = itemOk, size = 28.dp)
                    FileTypeIcon(item = itemBrokenVideo, size = 28.dp)
                    FileTypeIcon(item = itemBrokenImg, size = 28.dp)
                    FileTypeIcon(item = itemRawImg, size = 28.dp)
                }
            }
        }

        val failedKey = "${corruptVideo.absolutePath}:2000:${corruptVideo.length()}"
        val loadedKey = "${videoFile.absolutePath}:1000:${videoFile.length()}"
        composeRule.waitUntil(timeoutMillis = 5_000) {
            VideoThumbnailCache.isFailed(failedKey) &&
                VideoThumbnailCache.get(loadedKey) != null &&
                composeRule.onAllNodesWithTag("thumb_video_loaded").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(2, extractCalls.get())
        composeRule.onNodeWithTag("thumb_video_loaded").assertIsDisplayed()
        composeRule.onNodeWithTag("thumb_video_fallback").assertIsDisplayed()
        // Both corrupt image and RAW non-bitmap image safely show fallback without throwing
        assertTrue(VideoThumbnailCache.isFailed(failedKey))
        assertNotNull(VideoThumbnailCache.get(loadedKey))
    }
}
