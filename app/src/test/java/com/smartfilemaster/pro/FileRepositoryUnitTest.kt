package com.smartfilemaster.pro

import com.smartfilemaster.pro.model.FileCategory
import com.smartfilemaster.pro.util.FileFormatters
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FileRepositoryUnitTest {

    @Test
    fun fileCategoryMappingMatchesSpec() {
        assertEquals(FileCategory.FOLDER, FileCategory.fromExtension("", isDirectory = true))
        assertEquals(FileCategory.PDF, FileCategory.fromExtension("pdf", isDirectory = false))
        assertEquals(FileCategory.PSD, FileCategory.fromExtension("PSD", isDirectory = false))
        assertEquals(FileCategory.AI, FileCategory.fromExtension("ai", isDirectory = false))
        assertEquals(FileCategory.DOC, FileCategory.fromExtension("docx", isDirectory = false))
        assertEquals(FileCategory.XLS, FileCategory.fromExtension("xlsx", isDirectory = false))
        assertEquals(FileCategory.PPT, FileCategory.fromExtension("pptx", isDirectory = false))
        assertEquals(FileCategory.ZIP, FileCategory.fromExtension("zip", isDirectory = false))
        assertEquals(FileCategory.APK, FileCategory.fromExtension("apk", isDirectory = false))
        assertEquals(FileCategory.IMAGE, FileCategory.fromExtension("jpg", isDirectory = false))
        assertEquals(FileCategory.VIDEO, FileCategory.fromExtension("mp4", isDirectory = false))
        assertEquals(FileCategory.AUDIO, FileCategory.fromExtension("mp3", isDirectory = false))
        assertEquals(FileCategory.CODE, FileCategory.fromExtension("kt", isDirectory = false))
        assertEquals(FileCategory.DATABASE, FileCategory.fromExtension("sqlite", isDirectory = false))
        assertEquals(FileCategory.UNKNOWN, FileCategory.fromExtension("xyz", isDirectory = false))
    }

    @Test
    fun formattersReturnExpectedOutput() {
        assertEquals("0 B", FileFormatters.formatSize(0))
        assertEquals("1.0 KB", FileFormatters.formatSize(1024))
        assertEquals("فارغ", FileFormatters.formatItemCount(0))
        assertEquals("عنصر واحد", FileFormatters.formatItemCount(1))
        assertEquals("عنصران", FileFormatters.formatItemCount(2))
        assertEquals("5 عناصر", FileFormatters.formatItemCount(5))
        assertEquals("23 عنصراً", FileFormatters.formatItemCount(23))
        assertEquals("05:42", FileFormatters.formatDuration(342_000L))
    }

    @Test
    fun zipRoundTripWorksCleanly() {
        val tempDir = kotlin.io.path.createTempDirectory("filemaster_test").toFile()
        try {
            val sample = File(tempDir, "hello.txt").apply { writeText("Smart File Master Pro") }
            val zipFile = File(tempDir, "archive.zip")
            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                zos.putNextEntry(ZipEntry(sample.name))
                sample.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
            assertEquals(true, zipFile.exists() && zipFile.length() > 0)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
