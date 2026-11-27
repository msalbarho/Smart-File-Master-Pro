package com.example

import com.example.data.ArchiveCancelledException
import com.example.data.ArchiveLimits
import com.example.data.ArchiveManager
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveManagerTest {
    private val tempRoot = kotlin.io.path.createTempDirectory("sfm_archive_test").toFile()

    @After
    fun tearDown() {
        tempRoot.deleteRecursively()
    }

    @Test
    fun zipCreateBrowseAndExtractPreservesArabicFileName() {
        val source = File(tempRoot, "مجلد/تقرير عربي.txt").apply {
            parentFile?.mkdirs()
            writeText("محتوى عربي")
        }
        val zip = File(tempRoot, "مجموعة.zip")
        val manager = ArchiveManager()

        manager.createZip(listOf(source.parentFile!!.absolutePath), zip.absolutePath)
        val entries = manager.listEntries(zip.absolutePath)
        assertTrue(entries.any { it.name == "مجلد/تقرير عربي.txt" })
        val extracted = manager.extract(zip.absolutePath, tempRoot.absolutePath)
        assertEquals("محتوى عربي", File(extracted, "مجلد/تقرير عربي.txt").readText())
    }

    @Test
    fun selectedZipEntryExtractsOnlyTheRequestedFile() {
        val zip = File(tempRoot, "selection.zip")
        writeZip(zip, "one.txt" to "one", "two.txt" to "two")
        val output = ArchiveManager().extract(zip.absolutePath, tempRoot.absolutePath, setOf("two.txt"))
        assertFalse(File(output, "one.txt").exists())
        assertEquals("two", File(output, "two.txt").readText())
    }

    @Test
    fun zipTraversalIsRejectedBeforeAnyFilesArePublished() {
        val zip = File(tempRoot, "traversal.zip")
        writeZip(zip, "../../escaped.txt" to "unsafe")
        val manager = ArchiveManager()

        val error = runCatching { manager.extract(zip.absolutePath, tempRoot.absolutePath) }.exceptionOrNull()
        assertTrue(error is SecurityException)
        assertFalse(File(tempRoot.parentFile, "escaped.txt").exists())
        assertTrue(tempRoot.listFiles().orEmpty().none { it.name.startsWith(".sfm_extract_") })
    }

    @Test
    fun declaredEntryLimitRejectsOversizedArchiveMember() {
        val zip = File(tempRoot, "large-entry.zip")
        writeZip(zip, "large.bin" to "12345")
        val manager = ArchiveManager(ArchiveLimits(maxEntryBytes = 4, maxTotalBytes = 16))
        assertTrue(runCatching { manager.listEntries(zip.absolutePath) }.exceptionOrNull() is SecurityException)
    }

    @Test
    fun extractionNeverOverwritesExistingDestinationFolder() {
        val zip = File(tempRoot, "report.zip")
        writeZip(zip, "report.txt" to "new")
        val existing = File(tempRoot, "report").apply { mkdirs() }
        File(existing, "keep.txt").writeText("keep")

        val extracted = ArchiveManager().extract(zip.absolutePath, tempRoot.absolutePath)
        assertEquals("keep", File(existing, "keep.txt").readText())
        assertEquals("new", File(extracted, "report.txt").readText())
        assertTrue(extracted.name.startsWith("report ("))
    }

    @Test
    fun tarBrowseAndExtractSupportsNestedMembers() {
        val tar = File(tempRoot, "bundle.tar")
        val payload = "tar payload".toByteArray()
        TarArchiveOutputStream(FileOutputStream(tar)).use { output ->
            val entry = TarArchiveEntry("folder/note.txt").apply { size = payload.size.toLong() }
            output.putArchiveEntry(entry)
            output.write(payload)
            output.closeArchiveEntry()
        }
        val manager = ArchiveManager()
        assertTrue(manager.listEntries(tar.absolutePath).any { it.name == "folder/note.txt" })
        val extracted = manager.extract(tar.absolutePath, tempRoot.absolutePath)
        assertEquals("tar payload", File(extracted, "folder/note.txt").readText())
    }

    @Test
    fun tarSymbolicLinksAreRejected() {
        val tar = File(tempRoot, "link.tar")
        TarArchiveOutputStream(FileOutputStream(tar)).use { output ->
            val link = TarArchiveEntry("unsafe-link", TarConstants.LF_SYMLINK).apply { linkName = "../../outside" }
            output.putArchiveEntry(link)
            output.closeArchiveEntry()
        }
        assertTrue(runCatching { ArchiveManager().listEntries(tar.absolutePath) }.exceptionOrNull() is SecurityException)
    }

    @Test
    fun sevenZipBrowseAndExtractSupportsTextEntries() {
        val input = File(tempRoot, "source.txt").apply { writeText("7z content") }
        val archive = File(tempRoot, "bundle.7z")
        SevenZOutputFile(archive).use { output ->
            val entry = output.createArchiveEntry(input, "nested/source.txt")
            output.putArchiveEntry(entry)
            input.inputStream().use { stream ->
                val buffer = ByteArray(1024)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                }
            }
            output.closeArchiveEntry()
        }
        val manager = ArchiveManager()
        assertTrue(manager.listEntries(archive.absolutePath).any { it.name == "nested/source.txt" })
        val extracted = manager.extract(archive.absolutePath, tempRoot.absolutePath)
        assertEquals("7z content", File(extracted, "nested/source.txt").readText())
    }

    @Test
    fun cancellationCleansStagingAndDoesNotPublishPartialResults() {
        val zip = File(tempRoot, "cancel.zip")
        writeZip(zip, "large.bin" to "some payload")
        val error = runCatching {
            ArchiveManager().extract(zip.absolutePath, tempRoot.absolutePath, isCancelled = { true })
        }.exceptionOrNull()
        assertTrue(error is ArchiveCancelledException)
        assertTrue(tempRoot.listFiles().orEmpty().none { it.name.startsWith(".sfm_extract_") || it.name == "cancel" })
    }

    private fun writeZip(file: File, vararg members: Pair<String, String>) {
        ZipOutputStream(FileOutputStream(file)).use { output ->
            members.forEach { (name, text) ->
                output.putNextEntry(ZipEntry(name))
                output.write(text.toByteArray(Charsets.UTF_8))
                output.closeEntry()
            }
        }
    }
}
