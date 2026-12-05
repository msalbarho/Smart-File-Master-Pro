package com.smartfilemaster.pro

import android.system.Os
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.smartfilemaster.pro.data.ArchiveManager
import com.smartfilemaster.pro.data.AppManagerRepository
import com.smartfilemaster.pro.data.DuplicateFinder
import com.smartfilemaster.pro.data.FileOperationsEngine
import com.smartfilemaster.pro.data.FileRepository
import com.smartfilemaster.pro.data.RecycleBinManager
import com.smartfilemaster.pro.data.StorageAnalyzer
import com.smartfilemaster.pro.docs.DocxDocumentEngine
import com.smartfilemaster.pro.docs.XlsxDocumentEngine
import com.smartfilemaster.pro.model.RestoreDestinationMode
import com.smartfilemaster.pro.model.OperationErrorCode
import com.smartfilemaster.pro.model.OperationStatus
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.util.FileFormatters
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class GalaxyDeviceRegressionTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun fileProviderSharesRegularPackagesAndRejectsUnsafePaths() = withFixture { workspace ->
        for (extension in listOf("apk", "apks")) {
            val file = File(workspace, "export.$extension").apply { writeText(extension) }
            val uri = FileFormatters.getShareUri(context, file)
            assertNotNull(uri)
            assertEquals("${context.packageName}.fileprovider", uri!!.authority)
            assertEquals(extension, context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() })
        }
        val file = File(workspace, "export.apk")
        val link = File(workspace, "link.apk")
        val directoryLink = File(workspace, "directory-link")
        Os.symlink(file.path, link.path)
        Os.symlink(workspace.path, directoryLink.path)
        try {
            val trash = File(workspace, ".sfm_trash").apply { mkdir() }
            val trashFile = File(trash, "trash.apk").apply { writeText("trash") }
            assertNull(FileFormatters.getShareUri(context, link))
            assertNull(FileFormatters.getShareUri(context, File(directoryLink, file.name)))
            assertNull(FileFormatters.getShareUri(context, workspace))
            assertNull(FileFormatters.getShareUri(context, trashFile))
            assertNull(FileFormatters.getShareUri(context, File(workspace, "missing.apk")))
            val privateFile = File.createTempFile("sfm-private-test-", ".apk", context.noBackupFilesDir)
            try {
                assertNull(FileFormatters.getShareUri(context, privateFile))
            } finally {
                privateFile.delete()
            }
        } finally {
            Files.deleteIfExists(directoryLink.toPath())
            Files.deleteIfExists(link.toPath())
        }
    }

    @Test
    fun fileEnginePreservesSymlinksAndTargetOnDevice() = withFixture { workspace ->
        val bundle = File(workspace, "bundle").apply { mkdir() }
        val destination = File(workspace, "destination").apply { mkdir() }
        val target = File(workspace, "original.txt").apply { writeText("original") }
        val symlink = File(bundle, "link.txt")
        val broken = File(bundle, "broken.txt")
        Os.symlink(target.path, symlink.path)
        Os.symlink(File(workspace, "missing.txt").path, broken.path)
        try {
            val engine = FileOperationsEngine()
            runBlocking {
                engine.copyBatch(listOf(bundle.path), destination.path)
                engine.moveBatch(listOf(bundle.path), destination.path)
            }
            assertTrue(Files.isSymbolicLink(symlink.toPath()))
            assertTrue(Files.isSymbolicLink(broken.toPath()))
            assertEquals("original", target.readText())
            assertFalse(destination.walkTopDown().any { it.name == symlink.name || it.name == broken.name })
            runBlocking {
                assertEquals(OperationErrorCode.SYMLINK_UNSUPPORTED, engine.copyBatch(listOf(broken.path), destination.path).primaryErrorCode)
                assertEquals(OperationErrorCode.SYMLINK_UNSUPPORTED, engine.moveBatch(listOf(broken.path), destination.path).primaryErrorCode)
                assertEquals(OperationStatus.SUCCESS, engine.deleteBatch(listOf(broken.path)).status)
            }
            assertFalse(Files.isSymbolicLink(broken.toPath()))
        } finally {
            Files.deleteIfExists(symlink.toPath())
            Files.deleteIfExists(broken.toPath())
        }
    }

    @Test
    fun copyMoveTrashRestoreAndArchiveWorkOnAndroidFilesystem() = withFixture { workspace ->
        runBlocking {
            val source = File(workspace, "source").apply { mkdir() }
            val destination = File(workspace, "destination").apply { mkdir() }
            val text = File(source, "سلام.txt").apply { writeText("Hello مرحبا") }
            val engine = FileOperationsEngine()
            assertEquals(1, engine.copyBatch(listOf(text.path), destination.path).succeededPaths.size)
            val copy = File(destination, text.name)
            assertEquals(text.readText(), copy.readText())
            val moved = File(destination, "move.txt")
            val moveSource = File(source, moved.name).apply { writeText("Move me") }
            assertEquals(1, engine.moveBatch(listOf(moveSource.path), destination.path).succeededPaths.size)
            assertFalse(moveSource.exists())
            assertEquals("Move me", moved.readText())

            val root = StorageRoot("qa", "QA", workspace.path, 1024L, 1024L, isRemovable = false)
            val recycleBin = RecycleBinManager(messageContext = context)
            val trashed = recycleBin.moveToTrash(listOf(moved.path), listOf(root))
            assertEquals(1, trashed.trashedEntries.size)
            assertFalse(moved.exists())
            assertEquals(1, recycleBin.restoreEntries(trashed.trashedEntries, RestoreDestinationMode.ORIGINAL).restoredEntries.size)
            assertEquals("Move me", moved.readText())

            val zip = File(source, "fixture.zip")
            ZipOutputStream(zip.outputStream()).use { output ->
                output.putNextEntry(ZipEntry("folder/entry.txt"))
                output.write("Archive content".toByteArray())
                output.closeEntry()
            }
            val archive = ArchiveManager()
            assertTrue(archive.listEntries(zip.path).any { it.name == "folder/entry.txt" })
            val extracted = archive.extract(zip.path, destination.path, setOf("folder/entry.txt"))
            assertEquals("Archive content", File(extracted, "folder/entry.txt").readText())
        }
    }

    @Test
    fun wordAndExcelCreateAndReopenOnDevice() = withFixture { workspace ->
        runBlocking {
            val docx = DocxDocumentEngine.createEmptyDocx(workspace, "sample.docx").getOrThrow()
            val xlsx = XlsxDocumentEngine.createEmptyXlsx(workspace, "sample.xlsx").getOrThrow()
            assertTrue(DocxDocumentEngine.load(docx).getOrThrow().isEditable)
            assertEquals("Sheet1", XlsxDocumentEngine.load(xlsx).getOrThrow().sheets.single().name)
        }
    }

    @Test
    fun storageAndDuplicateScansAreConfinedToDisposableDirectory() = withFixture { workspace ->
        runBlocking {
            File(workspace, "first.txt").writeText("Matching contents")
            File(workspace, "second.txt").writeText("Matching contents")
            File(workspace, "distinct.txt").writeText("Different contents")
            val root = StorageRoot("qa", "QA", workspace.path, 1024L, 1024L, isRemovable = false)
            val analysis = StorageAnalyzer().analyzeVolume(root)
            assertEquals(3, analysis.totalScannedFiles)
            val group = DuplicateFinder().findDuplicates(listOf(root)).groups.single()
            assertEquals(setOf("first.txt", "second.txt"), group.files.map { File(it.path).name }.toSet())
        }
    }

    @Test
    fun actualInstalledPackageExportsAndCanBeShared() = withFixture { workspace ->
        runBlocking {
            val repository = AppManagerRepository(context, FileRepository(context))
            val apps = repository.loadUserApps()
            val current = apps.first { it.packageName == context.packageName }
            val exported = repository.exportApk(current, workspace).getOrThrow()
            assertTrue(exported.length() > 0)
            assertNotNull(FileFormatters.getShareUri(context, exported))

            val split = apps.firstOrNull { it.splitSourceDirs.isNotEmpty() }
            if (split != null) {
                val bundle = repository.exportApk(split, workspace).getOrThrow()
                assertEquals("apks", bundle.extension)
                ZipFile(bundle).use { zip ->
                    assertEquals(split.splitSourceDirs.size + 1, zip.entries().asSequence().count { it.name.endsWith(".apk") })
                }
                assertNotNull(FileFormatters.getShareUri(context, bundle))
            }
        }
    }

    private fun withFixture(block: (File) -> Unit) {
        val workspace = Files.createTempDirectory(context.filesDir.toPath(), "sfm-device-test-").toFile()
        try {
            block(workspace)
        } finally {
            workspace.deleteRecursively()
        }
    }
}
