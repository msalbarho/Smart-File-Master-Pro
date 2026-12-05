package com.smartfilemaster.pro

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.smartfilemaster.pro.model.FileCategory
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.model.ThemeMode
import com.smartfilemaster.pro.ui.components.FileExtensionIcon
import com.smartfilemaster.pro.ui.components.FileIconCatalog
import com.smartfilemaster.pro.ui.components.FileIconGlyph
import com.smartfilemaster.pro.ui.components.FileIconShape
import com.smartfilemaster.pro.ui.components.FileTypeIcon
import com.smartfilemaster.pro.ui.components.FolderVisualKind
import com.smartfilemaster.pro.ui.components.GoldenFolderIcon
import com.smartfilemaster.pro.ui.components.SpecialSectionIcon
import com.smartfilemaster.pro.ui.components.SpecialSectionKind
import com.smartfilemaster.pro.ui.components.StorageRootBadgeIcon
import com.smartfilemaster.pro.ui.components.StorageRootVisualKind
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.SmartFileMasterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FileIconCatalogAndRendererTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `document extensions resolve to distinct accurate specs`() {
        val cases = listOf(
            "notes.txt" to "TXT",
            "report.doc" to "DOC",
            "report.docx" to "DOCX",
            "budget.xls" to "XLS",
            "budget.xlsx" to "XLSX",
            "macro.xlsm" to "XLSM",
            "deck.ppt" to "PPT",
            "deck.pptx" to "PPTX",
            "manual.pdf" to "PDF",
            "data.csv" to "CSV",
            "data.tsv" to "TSV",
            "letter.rtf" to "RTF",
            "doc.odt" to "ODT",
            "sheet.ods" to "ODS",
            "slides.odp" to "ODP",
            "book.epub" to "EPUB",
            "README.md" to "MD",
            "poster.psd" to "PSD",
            "logo.ai" to "AI",
        )
        cases.forEach { (name, expectedBadge) ->
            val spec = FileIconCatalog.resolveFileIconSpec(name)
            assertEquals("Expected badge for $name", expectedBadge, spec.badgeLabel)
            assertEquals("Expected FOLDED_PAGE for $name", FileIconShape.FOLDED_PAGE, spec.shape)
        }

        val docSpec = FileIconCatalog.resolveFileIconSpec("a.doc")
        val docxSpec = FileIconCatalog.resolveFileIconSpec("a.docx")
        val xlsSpec = FileIconCatalog.resolveFileIconSpec("a.xls")
        val xlsxSpec = FileIconCatalog.resolveFileIconSpec("a.xlsx")
        val pptSpec = FileIconCatalog.resolveFileIconSpec("a.ppt")
        val pptxSpec = FileIconCatalog.resolveFileIconSpec("a.pptx")
        assertNotEquals(docSpec.isLightSurface, docxSpec.isLightSurface)
        assertNotEquals(xlsSpec.isLightSurface, xlsxSpec.isLightSurface)
        assertNotEquals(pptSpec.isLightSurface, pptxSpec.isLightSurface)
    }

    @Test
    fun `archive extensions map to signature shapes and badges`() {
        val zip = FileIconCatalog.resolveFileIconSpec("bundle.zip")
        val rar = FileIconCatalog.resolveFileIconSpec("bundle.rar")
        val rar5 = FileIconCatalog.resolveFileIconSpec("bundle.rar5")
        val sevenZ = FileIconCatalog.resolveFileIconSpec("bundle.7z")
        val tar = FileIconCatalog.resolveFileIconSpec("bundle.tar")
        val gz = FileIconCatalog.resolveFileIconSpec("bundle.gz")
        val tarGz = FileIconCatalog.resolveFileIconSpec("archive.tar.gz")
        val tgz = FileIconCatalog.resolveFileIconSpec("archive.tgz")
        val bz2 = FileIconCatalog.resolveFileIconSpec("archive.tar.bz2")
        val xz = FileIconCatalog.resolveFileIconSpec("archive.tar.xz")

        assertEquals(FileIconShape.ARCHIVE_ZIP, zip.shape)
        assertEquals("ZIP", zip.badgeLabel)
        assertEquals(FileIconShape.ARCHIVE_RAR, rar.shape)
        assertEquals("RAR", rar.badgeLabel)
        assertEquals(FileIconShape.ARCHIVE_RAR, rar5.shape)
        assertEquals("RAR5", rar5.badgeLabel)
        assertEquals(FileIconShape.ARCHIVE_7Z, sevenZ.shape)
        assertEquals("7Z", sevenZ.badgeLabel)
        assertEquals(FileIconShape.ARCHIVE_BOX, tar.shape)
        assertEquals("TAR", tar.badgeLabel)
        assertEquals(FileIconShape.ARCHIVE_GZ, gz.shape)
        assertEquals("GZ", gz.badgeLabel)
        assertEquals("TGZ", tarGz.badgeLabel)
        assertEquals("TGZ", tgz.badgeLabel)
        assertEquals("BZ2", bz2.badgeLabel)
        assertEquals("XZ", xz.badgeLabel)
    }

    @Test
    fun `image audio video apk code and system extensions resolve accurately`() {
        val images = listOf("jpg", "png", "webp", "gif", "bmp", "svg", "tiff", "heic", "ico", "raw", "dng")
        images.forEach { ext ->
            val spec = FileIconCatalog.resolveFileIconSpec("photo.$ext")
            assertEquals(ext.uppercase(), spec.badgeLabel)
        }
        assertEquals(FileIconGlyph.SVG_BEZIER, FileIconCatalog.resolveFileIconSpec("vec.svg").glyph)

        val mp3 = FileIconCatalog.resolveFileIconSpec("song.mp3")
        val wav = FileIconCatalog.resolveFileIconSpec("song.wav")
        val flac = FileIconCatalog.resolveFileIconSpec("song.flac")
        val aac = FileIconCatalog.resolveFileIconSpec("song.aac")
        assertEquals("MP3", mp3.badgeLabel)
        assertEquals("WAV", wav.badgeLabel)
        assertEquals("FLAC", flac.badgeLabel)
        assertEquals("AAC", aac.badgeLabel)
        assertEquals(FileIconGlyph.AUDIO_WAVE, wav.glyph)
        assertEquals(FileIconGlyph.AUDIO_EQ, flac.glyph)
        assertNotEquals(mp3.topColor, wav.topColor)

        val mp4 = FileIconCatalog.resolveFileIconSpec("clip.mp4")
        val mkv = FileIconCatalog.resolveFileIconSpec("clip.mkv")
        val avi = FileIconCatalog.resolveFileIconSpec("clip.avi")
        val mov = FileIconCatalog.resolveFileIconSpec("clip.mov")
        assertEquals("MP4", mp4.badgeLabel)
        assertEquals(FileIconGlyph.VIDEO_CLAPPER, mkv.glyph)
        assertEquals("AVI", avi.badgeLabel)
        assertEquals("MOV", mov.badgeLabel)
        assertNotEquals(mp4.topColor, avi.topColor)

        val apk = FileIconCatalog.resolveFileIconSpec("app.apk")
        val apks = FileIconCatalog.resolveFileIconSpec("app.apks")
        val xapk = FileIconCatalog.resolveFileIconSpec("app.xapk")
        val aab = FileIconCatalog.resolveFileIconSpec("app.aab")
        assertEquals(FileIconShape.APK_BADGE, apk.shape)
        assertEquals("APK", apk.badgeLabel)
        assertEquals("APKS", apks.badgeLabel)
        assertEquals("XAPK", xapk.badgeLabel)
        assertEquals("AAB", aab.badgeLabel)

        val codeAndSystem = listOf(
            "index.html" to "HTML",
            "style.css" to "CSS",
            "app.js" to "JS",
            "types.ts" to "TS",
            "config.json" to "JSON",
            "manifest.xml" to "XML",
            "ci.yaml" to "YAML",
            "Main.java" to "JAVA",
            "Screen.kt" to "KT",
            "script.py" to "PY",
            "native.cpp" to "C++",
            "Program.cs" to "C#",
            "api.php" to "PHP",
            "schema.sql" to "SQL",
            "build.sh" to "SH",
            "run.bat" to "BAT",
            "deploy.ps1" to "PS1",
            "app.ini" to "INI",
            "daemon.conf" to "CONF",
            "crash.log" to "LOG",
            "setup.exe" to "EXE",
            "installer.msi" to "MSI",
            "core.dll" to "DLL",
            "libnative.so" to "SO",
            "firmware.bin" to "BIN",
            "payload.dat" to "DAT",
            "ubuntu.iso" to "ISO",
            "boot.img" to "IMG",
            "cache.db" to "DB",
            "app.sqlite" to "SQLITE",
            "Cairo.ttf" to "TTF",
            "Inter.otf" to "OTF",
            "web.woff2" to "WOFF2",
            "data.bak" to "BAK",
            "swap.tmp" to "TMP",
            "shortcut.lnk" to "LNK",
        )
        codeAndSystem.forEach { (name, badge) ->
            assertEquals("Badge mismatch for $name", badge, FileIconCatalog.resolveFileIconSpec(name).badgeLabel)
        }
    }

    @Test
    fun `uppercase compound unknown extensionless and mime fallback edge cases`() {
        assertEquals("DOCX", FileIconCatalog.resolveFileIconSpec("REPORT.DOCX").badgeLabel)
        assertEquals("TGZ", FileIconCatalog.resolveFileIconSpec("BACKUP.TAR.GZ").badgeLabel)

        val unknownWithExt = FileIconCatalog.resolveFileIconSpec("mystery.qxz")
        assertEquals("QXZ", unknownWithExt.badgeLabel)
        assertEquals(FileIconGlyph.QUESTION_MARK, unknownWithExt.glyph)

        val extensionless = FileIconCatalog.resolveFileIconSpec("README")
        assertEquals("", extensionless.badgeLabel)
        assertEquals(FileIconGlyph.QUESTION_MARK, extensionless.glyph)

        val hiddenConfig = FileIconCatalog.resolveFileIconSpec(".env")
        assertEquals("ENV", hiddenConfig.badgeLabel)

        val mimePdf = FileIconCatalog.resolveFileIconSpec("document_no_ext", mimeType = "application/pdf")
        assertEquals("PDF", mimePdf.badgeLabel)

        val item = FileItem(
            path = "/tmp/song.flac",
            name = "song.flac",
            isDirectory = false,
            sizeBytes = 1024L,
            lastModifiedMillis = 1L,
            extension = "flac",
            category = FileCategory.AUDIO,
        )
        assertEquals("FLAC", FileIconCatalog.resolveFileIconSpec(item).badgeLabel)
    }

    @Test
    fun `folder and storage root classification handles semantic types Arabic names and flags`() {
        assertEquals(FolderVisualKind.DOWNLOADS, FileIconCatalog.resolveFolderKind("Downloads"))
        assertEquals(FolderVisualKind.DOWNLOADS, FileIconCatalog.resolveFolderKind("التنزيلات"))
        assertEquals(FolderVisualKind.DOCUMENTS, FileIconCatalog.resolveFolderKind("Documents"))
        assertEquals(FolderVisualKind.DOCUMENTS, FileIconCatalog.resolveFolderKind("المستندات"))
        assertEquals(FolderVisualKind.PICTURES, FileIconCatalog.resolveFolderKind("Pictures"))
        assertEquals(FolderVisualKind.PICTURES, FileIconCatalog.resolveFolderKind("الصور"))
        assertEquals(FolderVisualKind.CAMERA, FileIconCatalog.resolveFolderKind("DCIM"))
        assertEquals(FolderVisualKind.MUSIC, FileIconCatalog.resolveFolderKind("الموسيقى"))
        assertEquals(FolderVisualKind.VIDEOS, FileIconCatalog.resolveFolderKind("Videos"))
        assertEquals(FolderVisualKind.ARCHIVES, FileIconCatalog.resolveFolderKind("Archives"))
        assertEquals(FolderVisualKind.ANDROID, FileIconCatalog.resolveFolderKind("Android"))
        assertEquals(FolderVisualKind.RECENT, FileIconCatalog.resolveFolderKind("Recent"))
        assertEquals(FolderVisualKind.PARENT, FileIconCatalog.resolveFolderKind(".."))
        assertEquals(FolderVisualKind.LOCKED, FileIconCatalog.resolveFolderKind("Work", isLocked = true))
        assertEquals(FolderVisualKind.FAVORITE, FileIconCatalog.resolveFolderKind("Work", isFavorite = true))
        assertEquals(FolderVisualKind.HIDDEN, FileIconCatalog.resolveFolderKind(".nomedia"))
        assertEquals(FolderVisualKind.OPEN, FileIconCatalog.resolveFolderKind("Work", isOpen = true))
        assertEquals(FolderVisualKind.EMPTY, FileIconCatalog.resolveFolderKind("Work", isEmpty = true))
        assertEquals(FolderVisualKind.STANDARD, FileIconCatalog.resolveFolderKind("Projects"))

        val internalRoot = StorageRoot("primary", "Internal", "/storage/emulated/0", totalBytes = 1024, availableBytes = 512, isRemovable = false, isAppPrivate = false)
        val sdRoot = StorageRoot("sdcard", "SD Card", "/storage/1234-5678", totalBytes = 1024, availableBytes = 512, isRemovable = true, isAppPrivate = false)
        val usbRoot = StorageRoot("usb", "USB OTG", "/mnt/media_rw/usb0", totalBytes = 1024, availableBytes = 512, isRemovable = true, isAppPrivate = false)
        val privateRoot = StorageRoot("app", "Private", "/data/user/0/com.smartfilemaster.pro/files", totalBytes = 1024, availableBytes = 512, isRemovable = false, isAppPrivate = true)

        assertEquals(StorageRootVisualKind.INTERNAL_STORAGE, FileIconCatalog.resolveStorageRootKind(internalRoot))
        assertEquals(StorageRootVisualKind.SD_CARD, FileIconCatalog.resolveStorageRootKind(sdRoot))
        assertEquals(StorageRootVisualKind.USB_STORAGE, FileIconCatalog.resolveStorageRootKind(usbRoot))
        assertEquals(StorageRootVisualKind.APP_PRIVATE, FileIconCatalog.resolveStorageRootKind(privateRoot))
    }

    @Test
    fun `vector icons render cleanly across light dark rtl compact and scrollable lists`() {
        val sampleItems = listOf(
            FileItem("/Downloads", "Downloads", isDirectory = true, sizeBytes = 0, lastModifiedMillis = 1, childCount = 4),
            FileItem("/Pictures", "Pictures", isDirectory = true, sizeBytes = 0, lastModifiedMillis = 1, childCount = 2),
            FileItem("/.secret", ".secret", isDirectory = true, sizeBytes = 0, lastModifiedMillis = 1, isHidden = true, childCount = 0),
            FileItem("/Locked", "Locked", isDirectory = true, sizeBytes = 0, lastModifiedMillis = 1, isReadable = false, isWritable = false),
            FileItem("/report.docx", "report.docx", false, 512, 1, extension = "docx", category = FileCategory.DOC),
            FileItem("/sheet.xlsx", "sheet.xlsx", false, 512, 1, extension = "xlsx", category = FileCategory.XLS),
            FileItem("/manual.pdf", "manual.pdf", false, 512, 1, extension = "pdf", category = FileCategory.PDF),
            FileItem("/pack.zip", "pack.zip", false, 512, 1, extension = "zip", category = FileCategory.ZIP),
            FileItem("/pack.rar", "pack.rar", false, 512, 1, extension = "rar", category = FileCategory.ZIP),
            FileItem("/pack.7z", "pack.7z", false, 512, 1, extension = "7z", category = FileCategory.ZIP),
            FileItem("/app.apk", "app.apk", false, 512, 1, extension = "apk", category = FileCategory.APK),
            FileItem("/track.mp3", "track.mp3", false, 512, 1, extension = "mp3", category = FileCategory.AUDIO),
            FileItem("/movie.mkv", "movie.mkv", false, 512, 1, extension = "mkv", category = FileCategory.VIDEO),
            FileItem("/Main.kt", "Main.kt", false, 512, 1, extension = "kt", category = FileCategory.CODE),
            FileItem("/unknown.xyz9", "unknown.xyz9", false, 512, 1, extension = "xyz9", category = FileCategory.UNKNOWN),
        )
        val internalRoot = StorageRoot("primary", "Internal", "/storage/emulated/0", totalBytes = 1024, availableBytes = 512, isRemovable = false)

        composeRule.setContent {
            Column(modifier = Modifier.fillMaxSize()) {
                SmartFileMasterTheme(themeMode = ThemeMode.LIGHT) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Surface(modifier = Modifier.weight(1f).testTag("icon_gallery_light")) {
                            val appColors = LocalAppColors.current
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                item {
                                    Row(
                                        modifier = Modifier.padding(4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        StorageRootBadgeIcon(internalRoot, size = 28.dp)
                                        SpecialSectionIcon(SpecialSectionKind.INSTALLED_APPS, size = 28.dp)
                                        SpecialSectionIcon(SpecialSectionKind.RECYCLE_BIN, size = 28.dp)
                                        GoldenFolderIcon("Favorite", appColors.folderGold, appColors.folderGoldDark, isFavorite = true)
                                    }
                                }
                                items(sampleItems, key = { it.path }) { item ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        FileTypeIcon(item = item, size = 24.dp, allowMediaThumbnail = false)
                                        Text(item.name)
                                    }
                                }
                            }
                        }
                    }
                }
                SmartFileMasterTheme(themeMode = ThemeMode.DARK) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Surface(modifier = Modifier.testTag("icon_gallery_dark_rtl")) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FileExtensionIcon("archive.tar.gz", size = 36.dp)
                                FileExtensionIcon("app.apks", size = 36.dp)
                                FileExtensionIcon("التنزيلات", isDirectory = true, size = 36.dp)
                                FileExtensionIcon("..", isDirectory = true, size = 36.dp)
                            }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("icon_gallery_light").assertIsDisplayed()
        composeRule.onNodeWithTag("icon_gallery_dark_rtl").assertIsDisplayed()
    }
}
