package com.smartfilemaster.pro

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.smartfilemaster.pro.data.SearchDate
import com.smartfilemaster.pro.data.SearchFilters
import com.smartfilemaster.pro.data.SearchHit
import com.smartfilemaster.pro.data.SearchSize
import com.smartfilemaster.pro.data.SearchType
import com.smartfilemaster.pro.data.StorageSearchEngine
import com.smartfilemaster.pro.data.SearchEvent
import com.smartfilemaster.pro.install.SplitApkInstaller
import com.smartfilemaster.pro.install.SplitEntry
import com.smartfilemaster.pro.network.RemotePaths
import com.smartfilemaster.pro.util.CloudTransfer
import com.smartfilemaster.pro.util.CrashReporter
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Release102FeaturesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    // ---- Split APK selection ----------------------------------------------

    @Test
    fun `split selection keeps base, language, density and only the preferred abi`() {
        val entries = listOf(
            SplitEntry("base.apk", 10), SplitEntry("config.arm64_v8a.apk", 5), SplitEntry("config.armeabi_v7a.apk", 5),
            SplitEntry("config.x86_64.apk", 5), SplitEntry("config.xxhdpi.apk", 1), SplitEntry("config.ar.apk", 1),
            SplitEntry("icon.png", 1), SplitEntry("manifest.json", 1),
        )
        val picked = SplitApkInstaller.selectApkEntries(entries, listOf("arm64-v8a", "armeabi-v7a", "armeabi")).map { it.entryName }
        assertEquals(listOf("base.apk", "config.arm64_v8a.apk", "config.xxhdpi.apk", "config.ar.apk"), picked)
    }

    @Test
    fun `bundletool apks prefers splits folder and ignores standalones`() {
        val entries = listOf(
            SplitEntry("toc.pb", 1), SplitEntry("splits/base-master.apk", 10), SplitEntry("splits/base-x86.apk", 3),
            SplitEntry("splits/base-armeabi_v7a.apk", 3), SplitEntry("standalones/standalone-x86.apk", 30),
        )
        val picked = SplitApkInstaller.selectApkEntries(entries, listOf("armeabi-v7a")).map { it.entryName }
        assertEquals(listOf("splits/base-master.apk", "splits/base-armeabi_v7a.apk"), picked)
    }

    @Test
    fun `app manager exported apks without abi splits installs everything`() {
        val entries = listOf(SplitEntry("base.apk", 10), SplitEntry("split_config.xhdpi.apk", 2))
        assertEquals(2, SplitApkInstaller.selectApkEntries(entries, listOf("x86_64")).size)
        assertEquals("arm64_v8a", SplitApkInstaller.abiOf("split_config.arm64_v8a.apk"))
        assertEquals("x86_64", SplitApkInstaller.abiOf("splits/base-x86_64.apk"))
        assertEquals("x86", SplitApkInstaller.abiOf("config.x86.apk"))
        assertNull(SplitApkInstaller.abiOf("config.xxhdpi.apk"))
    }

    @Test
    fun `no compatible abi yields empty selection`() {
        val entries = listOf(SplitEntry("base.apk", 10), SplitEntry("config.x86.apk", 5))
        assertTrue(SplitApkInstaller.selectApkEntries(entries, listOf("arm64-v8a")).isEmpty())
        assertTrue(SplitApkInstaller.isSplitArchive(File("a.XAPK")))
        assertFalse(SplitApkInstaller.isSplitArchive(File("a.apk")))
    }

    // ---- Remote paths -------------------------------------------------------

    @Test
    fun `remote paths normalize and block traversal names`() {
        assertEquals("/a/c", RemotePaths.normalize("a\\b\\..\\c/"))
        assertEquals("/", RemotePaths.normalize("../.."))
        assertEquals("/docs/x.txt", RemotePaths.child("/docs", "x.txt"))
        assertEquals("/docs", RemotePaths.parent("/docs/x.txt"))
        assertNull(RemotePaths.parent("/"))
        assertFalse(RemotePaths.isValidName(".."))
        assertFalse(RemotePaths.isValidName("a/b"))
        assertTrue(RemotePaths.isValidName("تقرير.pdf"))
    }

    // ---- Storage search -----------------------------------------------------

    @Test
    fun `search matcher supports terms and wildcards`() {
        val terms = StorageSearchEngine.buildMatcher("Report 2026")
        assertTrue(terms("Annual-REPORT-2026.pdf"))
        assertFalse(terms("report-2025.pdf"))
        val glob = StorageSearchEngine.buildMatcher("*.apk")
        assertTrue(glob("demo.APK"))
        assertFalse(glob("demo.apks"))
    }

    @Test
    fun `search filters by type size and date`() {
        val now = 10_000_000_000L
        val big = SearchHit("/s/v.mp4", "v.mp4", false, 200L shl 20, now)
        val old = SearchHit("/s/a.pdf", "a.pdf", false, 10, now - 40L * 24 * 3600_000L)
        assertTrue(StorageSearchEngine.matchesFilters(big, SearchFilters(type = SearchType.VIDEO, size = SearchSize.OVER_100MB), now))
        assertFalse(StorageSearchEngine.matchesFilters(big, SearchFilters(type = SearchType.IMAGES), now))
        assertFalse(StorageSearchEngine.matchesFilters(old, SearchFilters(date = SearchDate.MONTH), now))
        assertTrue(StorageSearchEngine.matchesFilters(old, SearchFilters(type = SearchType.DOCUMENTS, date = SearchDate.YEAR), now))
    }

    @Test
    fun `storage walk streams matches and skips hidden folders`() = runTest {
        val root = temp.newFolder("storage")
        File(root, "Docs/sub").mkdirs()
        File(root, "Docs/sub/invoice-01.pdf").writeText("x")
        File(root, "Download").mkdirs()
        File(root, "Download/Invoice-02.PDF").writeText("x")
        File(root, ".hidden").mkdirs()
        File(root, ".hidden/invoice-03.pdf").writeText("x")
        val events = StorageSearchEngine(context).search(listOf(root), "invoice", SearchFilters()).toList()
        val names = events.filterIsInstance<SearchEvent.Hits>().flatMap { it.hits }.map { it.name }.sorted()
        assertEquals(listOf("Invoice-02.PDF", "invoice-01.pdf"), names)
        assertTrue(events.last() is SearchEvent.Done)
    }

    // ---- Cloud (SAF) helpers ------------------------------------------------

    @Test
    fun `cloud import names are sanitized and made unique`() {
        assertEquals("a_b_c.txt", CloudTransfer.sanitize("a/b\\c.txt"))
        assertEquals("document", CloudTransfer.sanitize("..."))
        val dir = temp.newFolder("dest")
        File(dir, "photo.jpg").writeText("1")
        assertEquals("photo (1).jpg", CloudTransfer.uniqueFile(dir, "photo.jpg").name)
    }

    // ---- Crash report -------------------------------------------------------

    @Test
    fun `crash report contains version and stack and email intent is opt-in sendto`() {
        val report = CrashReporter.buildReport(Thread.currentThread(), IllegalStateException("boom"))
        assertTrue(report.contains(BuildConfig.VERSION_NAME))
        assertTrue(report.contains("IllegalStateException: boom"))
        val intent = CrashReporter.buildEmailIntent(report, "subject")
        assertEquals(Intent.ACTION_SENDTO, intent.action)
        assertEquals("mailto:" + CrashReporter.REPORT_EMAIL, intent.dataString)
        assertEquals(report, intent.getStringExtra(Intent.EXTRA_TEXT))
        assertNull(CrashReporter.pendingReport(context))
    }
}
