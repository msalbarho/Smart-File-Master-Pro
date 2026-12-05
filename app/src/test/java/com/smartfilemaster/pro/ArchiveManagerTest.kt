package com.smartfilemaster.pro

import com.smartfilemaster.pro.data.ArchiveCancelledException
import com.smartfilemaster.pro.data.ArchiveLimits
import com.smartfilemaster.pro.data.ArchiveManager
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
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
import java.io.OutputStream
import java.util.zip.GZIPOutputStream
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
    fun browsingLeavesDestinationEmptyAndPreviewExtractsOnlyOneBoundedMember() {
        val zip = File(tempRoot, "browse.zip")
        writeZip(zip, "folder/nested/preview.txt" to "hello", "folder/other.txt" to "other", "outside.txt" to "outside")
        val cache = File(tempRoot, "preview-cache").apply { mkdir() }
        val manager = ArchiveManager()

        val entries = manager.listEntries(zip.path)
        assertEquals(setOf("folder/nested/preview.txt", "folder/other.txt", "outside.txt"), entries.map { it.name }.toSet())
        assertTrue(cache.listFiles().orEmpty().isEmpty())

        val preview = "folder/nested/preview.txt"
        assertTrue(runCatching { manager.extract(zip.path, cache.path, setOf(preview), maxSelectedBytes = 4) }.isFailure)
        assertTrue(cache.listFiles().orEmpty().isEmpty())
        val output = manager.extract(zip.path, cache.path, setOf(preview), maxSelectedBytes = 5)
        assertEquals(listOf(preview), output.walkTopDown().filter { it.isFile }.map { it.relativeTo(output).invariantSeparatorsPath }.toList())
        assertEquals("hello", File(output, preview).readText())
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

    @Test
    fun encryptedZipRequiresCorrectPasswordAndPreservesExistingFiles() {
        val input = File(tempRoot, "وثيقة.txt").apply { writeText("private") }
        val archive = File(tempRoot, "encrypted.zip")
        ZipFile(archive, "correct".toCharArray()).use { zip ->
            zip.addFile(input, ZipParameters().apply {
                isEncryptFiles = true
                encryptionMethod = EncryptionMethod.AES
            })
        }
        val destination = File(tempRoot, "destination").apply { mkdir() }
        val existing = File(destination, "encrypted").apply { mkdir() }
        val original = File(existing, input.name).apply { writeText("keep") }
        val manager = ArchiveManager()
        assertTrue(manager.listEntries(archive.path).single().isEncrypted)
        for (password in listOf(null, "wrong")) {
            assertTrue(runCatching { manager.extract(archive.path, destination.path, password = password) }.isFailure)
            assertEquals(listOf(existing), destination.listFiles()?.toList())
            assertEquals("keep", original.readText())
        }
        val result = manager.extract(archive.path, destination.path, password = "correct")
        assertEquals("private", File(result, input.name).readText())
        assertEquals("keep", original.readText())
        assertEquals("private", input.readText())
    }

    @Test
    fun compressedTarVariantsExtractUnicodeNamesAndReportProgress() {
        val variants: Map<String, (OutputStream) -> OutputStream> = mapOf(
            "tar.gz" to { GZIPOutputStream(it) },
            "tgz" to { GZIPOutputStream(it) },
            "tar.bz2" to { BZip2CompressorOutputStream(it) },
            "tbz2" to { BZip2CompressorOutputStream(it) },
            "tar.xz" to { XZCompressorOutputStream(it) },
            "txz" to { XZCompressorOutputStream(it) },
        )
        val manager = ArchiveManager()
        val name = "مجلد/日本語.txt"
        val content = "mixed Unicode"
        for ((extension, compress) in variants) {
            val archive = File(tempRoot, "archive.$extension")
            TarArchiveOutputStream(compress(archive.outputStream())).use { tar ->
                tar.putArchiveEntry(TarArchiveEntry(name).apply { size = content.length.toLong() })
                tar.write(content.toByteArray())
                tar.closeArchiveEntry()
            }
            assertEquals(name, manager.listEntries(archive.path).single().name)
            val progress = mutableListOf<com.smartfilemaster.pro.model.OperationProgress>()
            val output = manager.extract(archive.path, tempRoot.path, setOf(name), onProgress = { progress += it })
            assertEquals(content, File(output, name).readText())
            assertTrue(progress.size >= 2)
        }
    }

    @Test
    fun corruptedCompressedTarDoesNotPublishAndCancellationDuringCopyCleansUp() {
        val archive = File(tempRoot, "broken.tgz")
        TarArchiveOutputStream(GZIPOutputStream(archive.outputStream())).use { tar ->
            tar.putArchiveEntry(TarArchiveEntry("note.txt").apply { size = 4 })
            tar.write("note".toByteArray())
            tar.closeArchiveEntry()
        }
        archive.writeBytes(archive.readBytes().dropLast(5).toByteArray())
        val manager = ArchiveManager()
        assertTrue(runCatching { manager.extract(archive.path, tempRoot.path) }.isFailure)
        assertFalse(File(tempRoot, "broken").exists())

        val zip = File(tempRoot, "interrupted.zip")
        writeZip(zip, "one.txt" to "one", "two.txt" to "two")
        var cancelled = false
        val failure = runCatching {
            manager.extract(zip.path, tempRoot.path, isCancelled = { cancelled }, onProgress = { if (it.bytesProcessed > 0L) cancelled = true })
        }.exceptionOrNull()
        assertTrue(failure is ArchiveCancelledException)
        assertEquals(setOf(archive.name, zip.name), tempRoot.list()?.toSet())
    }

    @Test
    fun sevenZipRejectsUnixSymlinksAndWindowsReparsePoints() {
        for (attributes in listOf(0xa0008000.toInt(), 0x400)) {
            val archive = File(tempRoot, "attributes-$attributes.7z")
            SevenZOutputFile(archive).use { output ->
                output.putArchiveEntry(SevenZArchiveEntry().apply {
                    name = "link"
                    hasWindowsAttributes = true
                    windowsAttributes = attributes
                })
                output.write("target".toByteArray())
                output.closeArchiveEntry()
            }
            assertTrue(runCatching { ArchiveManager().listEntries(archive.path) }.exceptionOrNull() is SecurityException)
        }
    }

    @Test
    fun zipCreationInsideSelectedFolderExcludesItsOwnStagingFile() {
        val source = File(tempRoot, "source").apply { mkdir() }
        File(source, "note.txt").writeText("keep")
        val manager = ArchiveManager()
        val result = manager.createZip(listOf(source.path), File(source, "result.zip").path)
        assertEquals(setOf("source", "source/note.txt"), manager.listEntries(result.path).map { it.name }.toSet())
    }

    @Test
    fun rarAndRar5BrowseAndExtractIncludingEncryptedHeaders() {
        val manager = ArchiveManager()
        for (fixture in listOf("rar4", "rar5", "rar4-encrypted-junrar", "rar5-encrypted-junrar")) {
            // Unmodified fixtures from Junrar v8.1.2, distributed under the bundled UnRAR license.
            val file = copyArchiveFixture("junrar/$fixture.rar")
            val password = if ("encrypted" in fixture) "junrar" else null
            if (password != null) {
                assertTrue(runCatching { manager.listEntries(file.path, "wrong") }.isFailure)
            }
            val entries = manager.listEntries(file.path, password)
            val selected = entries.first { !it.isDirectory }
            assertEquals(password != null, selected.isEncrypted)
            val result = manager.extract(file.path, tempRoot.path, setOf(selected.name), password)
            val extracted = File(result, selected.name)
            assertEquals(selected.sizeBytes, extracted.length())
            assertTrue(extracted.isFile)
        }
    }

    @Test
    fun encryptedSevenZipRequiresCorrectPasswordToBrowseAndExtract() {
        // Fixture from Apache Commons Compress 1.28.0 under the Apache License 2.0.
        val archive = copyArchiveFixture("commons-compress/bla.encrypted.7z")
        val manager = ArchiveManager()
        for (password in listOf(null, "wrong")) {
            assertTrue(runCatching { manager.listEntries(archive.path, password) }.isFailure)
            assertFalse(File(tempRoot, "bla.encrypted").exists())
        }
        val expected = manager.listEntries(archive.path, "foo").first { !it.isDirectory }
        val output = manager.extract(archive.path, tempRoot.path, setOf(expected.name), "foo")
        val member = File(output, expected.name)
        assertTrue(member.isFile)
        assertEquals(expected.sizeBytes, member.length())
    }

    private fun copyArchiveFixture(path: String): File {
        val archive = File(tempRoot, path.substringAfterLast('/'))
        checkNotNull(javaClass.getResourceAsStream("/archives/$path")).use { input ->
            archive.outputStream().use { input.copyTo(it) }
        }
        return archive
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
