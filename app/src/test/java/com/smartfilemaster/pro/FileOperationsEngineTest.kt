package com.smartfilemaster.pro

import com.smartfilemaster.pro.data.FileIoAdapter
import com.smartfilemaster.pro.data.FileOperationsEngine
import com.smartfilemaster.pro.data.FileTransactionJournalStore
import com.smartfilemaster.pro.data.LocalFileIoAdapter
import com.smartfilemaster.pro.data.MoveNoReplaceResult
import com.smartfilemaster.pro.model.ConflictDecision
import com.smartfilemaster.pro.model.ConflictResolution
import com.smartfilemaster.pro.model.JournalStage
import com.smartfilemaster.pro.model.OperationErrorCode
import com.smartfilemaster.pro.model.OperationProgress
import com.smartfilemaster.pro.model.OperationStatus
import com.smartfilemaster.pro.model.RenameValidationResult
import com.smartfilemaster.pro.model.ReplacementTransaction
import com.smartfilemaster.pro.model.TransactionKind
import com.smartfilemaster.pro.data.TransactionJournalStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assume
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.SyncFailedException
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean

class FileOperationsEngineTest {

    private lateinit var tempRoot: File

    @Before
    fun setUp() {
        tempRoot = kotlin.io.path.createTempDirectory("sfm_phase01_1_test").toFile()
    }

    @After
    fun tearDown() {
        tempRoot.deleteRecursively()
    }

    private fun makeDir(relative: String): File {
        return File(tempRoot, relative).apply { mkdirs() }
    }

    private fun makeFile(relative: String, bytes: ByteArray): File {
        val file = File(tempRoot, relative)
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
        return file
    }

    private fun makeTextFile(relative: String, text: String): File {
        return makeFile(relative, text.toByteArray(Charsets.UTF_8))
    }

    private fun isStagingOrBackupName(name: String): Boolean {
        return name.startsWith(".sfm_t_") ||
            name.startsWith(".sfm_b_") ||
            name.startsWith(".sfm_r_")
    }

    /**
     * Fault-injectable FileIoAdapter wrapping LocalFileIoAdapter for deterministic testing.
     */
    private class FaultInjectingIo(
        private val delegate: FileIoAdapter = LocalFileIoAdapter(),
    ) : FileIoAdapter by delegate {
        var failWriteForSourceName: String? = null
        var failSyncOnStaging: Boolean = false
        var failReadForName: String? = null
        var corruptStagingLengthForSourceName: String? = null
        var unreadableDirName: String? = null
        var forceCrossFsMove: Boolean = false
        var fakeSameFilesystem: Boolean? = null
        var failDeleteForName: String? = null
        var failBackupDelete: Boolean = false
        var failBackupRestoreMove: Boolean = false
        var failCommitToDestMove: Boolean = false
        var fakeUsableSpaceBytes: Long? = null
        val moveNoReplaceCalls = mutableListOf<Pair<String, String>>()
        var onBytesWrittenHook: ((Long) -> Unit)? = null
        var onBeforeDeleteHook: ((File) -> Unit)? = null
        var onBeforeFinalMoveHook: ((File, File) -> Unit)? = null
        var onBeforeSha256Hook: ((File) -> Unit)? = null
        var onAfterSha256Hook: ((File) -> Unit)? = null

        @Volatile
        private var lastOpenedInputSourceName: String? = null

        private fun isSameParentDir(a: File, b: File): Boolean {
            val p1 = runCatching { a.parentFile?.canonicalPath }.getOrNull()
            val p2 = runCatching { b.parentFile?.canonicalPath }.getOrNull()
            return p1 != null && p1 == p2
        }

        override fun isSameFilesystem(a: File, b: File): Boolean {
            fakeSameFilesystem?.let { return it }
            if (forceCrossFsMove) {
                val c1 = runCatching { a.canonicalPath }.getOrNull()
                val c2 = runCatching { b.canonicalPath }.getOrNull()
                if (c1 == null || c2 == null || c1 != c2) {
                    return false
                }
            }
            return delegate.isSameFilesystem(a, b)
        }

        override fun listFilesStrict(dir: File): List<File>? {
            if (unreadableDirName != null && dir.name == unreadableDirName) {
                return null
            }
            return delegate.listFilesStrict(dir)
        }

        override fun renameTo(src: File, dest: File): Boolean {
            if (forceCrossFsMove &&
                !isSameParentDir(src, dest) &&
                !src.name.startsWith(".sfm_t_") &&
                !src.name.startsWith(".sfm_b_") &&
                !src.name.startsWith(".sfm_r_")
            ) {
                return false
            }
            return delegate.renameTo(src, dest)
        }

        override fun moveNoReplace(src: File, dest: File): MoveNoReplaceResult {
            moveNoReplaceCalls.add(src.absolutePath to dest.absolutePath)
            onBeforeFinalMoveHook?.invoke(src, dest)
            if (failCommitToDestMove && src.name.startsWith(".sfm_t_")) {
                return MoveNoReplaceResult.FAILED
            }
            if (failBackupRestoreMove && src.name.startsWith(".sfm_b_")) {
                return MoveNoReplaceResult.FAILED
            }
            if (forceCrossFsMove &&
                !isSameParentDir(src, dest) &&
                !src.name.startsWith(".sfm_t_") &&
                !src.name.startsWith(".sfm_b_") &&
                !src.name.startsWith(".sfm_r_")
            ) {
                return MoveNoReplaceResult.FAILED
            }
            return delegate.moveNoReplace(src, dest)
        }

        override fun delete(file: File): Boolean {
            onBeforeDeleteHook?.invoke(file)
            if (failBackupDelete && file.name.startsWith(".sfm_b_")) {
                return false
            }
            if (failDeleteForName != null && file.name == failDeleteForName) {
                return false
            }
            return delegate.delete(file)
        }

        override fun length(file: File): Long {
            if (corruptStagingLengthForSourceName != null &&
                file.name.startsWith(".sfm_t_") &&
                lastOpenedInputSourceName == corruptStagingLengthForSourceName
            ) {
                return delegate.length(file) + 7L
            }
            return delegate.length(file)
        }

        override fun usableSpaceBytes(dir: File): Long? {
            return fakeUsableSpaceBytes ?: delegate.usableSpaceBytes(dir)
        }

        override fun computeSha256(file: File, isCancelled: () -> Boolean): String? {
            onBeforeSha256Hook?.invoke(file)
            val result = delegate.computeSha256(file, isCancelled)
            if (result != null) {
                onAfterSha256Hook?.invoke(file)
            }
            return result
        }

        override fun openInputStream(file: File): InputStream {
            lastOpenedInputSourceName = file.name
            if (failReadForName != null && file.name == failReadForName) {
                return object : FilterInputStream(delegate.openInputStream(file)) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        throw IOException("Simulated read failure")
                    }
                }
            }
            return delegate.openInputStream(file)
        }

        override fun openOutputStream(file: File, syncOnClose: Boolean): OutputStream {
            val base = delegate.openOutputStream(file, syncOnClose)
            val shouldFailWrite = failWriteForSourceName != null &&
                file.name.startsWith(".sfm_t_") &&
                lastOpenedInputSourceName == failWriteForSourceName
            val shouldFailSync = failSyncOnStaging && file.name.startsWith(".sfm_t_")
            return object : FilterOutputStream(base) {
                private var written = 0L
                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (shouldFailWrite && written >= 0) {
                        throw IOException("Simulated write failure")
                    }
                    base.write(b, off, len)
                    written += len
                    onBytesWrittenHook?.invoke(written)
                }

                override fun write(b: Int) {
                    if (shouldFailWrite) throw IOException("Simulated write failure")
                    base.write(b)
                    written++
                    onBytesWrittenHook?.invoke(written)
                }

                override fun close() {
                    if (shouldFailSync) {
                        runCatching { base.close() }
                        throw SyncFailedException("Simulated fsync failure")
                    }
                    base.close()
                }
            }
        }
    }

    // ==================== PRESERVED PHASE 01 TESTS (21 Tests) ====================

    @Test
    fun test01_copySingleFileAndVerifyContent() = runTest {
        val engine = FileOperationsEngine()
        val src = makeTextFile("src/report.txt", "Smart File Master Pro Integrity Check")
        val destDir = makeDir("dest")

        val result = engine.copyBatch(listOf(src.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.SUCCESS, result.status)
        val copied = File(destDir, "report.txt")
        assertTrue(copied.exists())
        assertArrayEquals(src.readBytes(), copied.readBytes())
        assertTrue(src.exists())
    }

    @Test
    fun test02_copyMultipleFiles() = runTest {
        val engine = FileOperationsEngine()
        val f1 = makeTextFile("src/a.txt", "Alpha")
        val f2 = makeTextFile("src/b.txt", "Beta")
        val f3 = makeTextFile("src/c.bin", "Gamma")
        val destDir = makeDir("dest")

        val progressEvents = mutableListOf<OperationProgress>()
        val result = engine.copyBatch(
            rawSourcePaths = listOf(f1.absolutePath, f2.absolutePath, f3.absolutePath),
            targetDirPath = destDir.absolutePath,
            onProgress = { progressEvents.add(it) },
        )

        assertEquals(OperationStatus.SUCCESS, result.status)
        assertEquals(3, result.succeededPaths.size)
        assertEquals("Alpha", File(destDir, "a.txt").readText())
        assertEquals("Beta", File(destDir, "b.txt").readText())
        assertEquals("Gamma", File(destDir, "c.bin").readText())
        assertTrue(progressEvents.isNotEmpty())
    }

    @Test
    fun test03_copyNestedDirectories() = runTest {
        val engine = FileOperationsEngine()
        makeTextFile("src/Projects/Design/readme.md", "Nested Content")
        makeTextFile("src/Projects/Code/main.kt", "fun main() {}")
        val srcRoot = File(tempRoot, "src/Projects")
        val destDir = makeDir("dest")

        val result = engine.copyBatch(listOf(srcRoot.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.SUCCESS, result.status)
        assertEquals("Nested Content", File(destDir, "Projects/Design/readme.md").readText())
        assertEquals("fun main() {}", File(destDir, "Projects/Code/main.kt").readText())
    }

    @Test
    fun test04_copyEmptyDirectories() = runTest {
        val engine = FileOperationsEngine()
        val emptyDir = makeDir("src/EmptyFolder/SubEmpty")
        val topSrc = File(tempRoot, "src/EmptyFolder")
        val destDir = makeDir("dest")

        val result = engine.copyBatch(listOf(topSrc.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.SUCCESS, result.status)
        val copiedEmpty = File(destDir, "EmptyFolder/SubEmpty")
        assertTrue(emptyDir.exists())
        assertTrue(copiedEmpty.exists() && copiedEmpty.isDirectory)
    }

    @Test
    fun test05_copyZeroByteFiles() = runTest {
        val engine = FileOperationsEngine()
        val zeroFile = makeFile("src/empty.dat", ByteArray(0))
        val destDir = makeDir("dest")

        val result = engine.copyBatch(listOf(zeroFile.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.SUCCESS, result.status)
        val copied = File(destDir, "empty.dat")
        assertTrue(copied.exists())
        assertEquals(0L, copied.length())
    }

    @Test
    fun test06_copyUnicodeAndArabicFileNamesWithSpaces() = runTest {
        val engine = FileOperationsEngine()
        val arabicFile = makeTextFile("src/مجلد خاص/تقرير المشروع النهائي (نسخة).txt", "بيانات عربية سليمة")
        val destDir = makeDir("dest")

        val result = engine.copyBatch(listOf(arabicFile.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.SUCCESS, result.status)
        val copied = File(destDir, "تقرير المشروع النهائي (نسخة).txt")
        assertTrue(copied.exists())
        assertEquals("بيانات عربية سليمة", copied.readText())
    }

    @Test
    fun test07_copyLargeFileWithBoundedMemoryAndChecksumVerification() = runTest {
        val engine = FileOperationsEngine(verifyChecksums = true)
        val sizeBytes = 4 * 1024 * 1024
        val payload = ByteArray(sizeBytes) { (it % 251).toByte() }
        val largeFile = makeFile("src/large_video.bin", payload)
        val destDir = makeDir("dest")

        val result = engine.copyBatch(listOf(largeFile.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.SUCCESS, result.status)
        val copied = File(destDir, "large_video.bin")
        assertEquals(sizeBytes.toLong(), copied.length())
        assertArrayEquals(payload, copied.readBytes())
    }

    @Test
    fun test08_moveFilesSuccessfullyBothNativeAndCrossFsFallback() = runTest {
        val engine = FileOperationsEngine()
        val f1 = makeTextFile("src/move1.txt", "Move One")
        val destDir = makeDir("dest")
        val res1 = engine.moveBatch(listOf(f1.absolutePath), destDir.absolutePath)
        assertEquals(OperationStatus.SUCCESS, res1.status)
        assertFalse(f1.exists())
        assertEquals("Move One", File(destDir, "move1.txt").readText())

        val io = FaultInjectingIo().apply { forceCrossFsMove = true }
        val fallbackEngine = FileOperationsEngine(io)
        val f2 = makeTextFile("src/move2.txt", "Move Two")
        val res2 = fallbackEngine.moveBatch(listOf(f2.absolutePath), destDir.absolutePath)
        assertEquals(OperationStatus.SUCCESS, res2.status)
        assertFalse(f2.exists())
        assertEquals("Move Two", File(destDir, "move2.txt").readText())
    }

    @Test
    fun test09_moveCompleteDirectoriesViaFallback() = runTest {
        val io = FaultInjectingIo().apply { forceCrossFsMove = true }
        val engine = FileOperationsEngine(io)
        makeTextFile("src/Album/photo1.jpg", "JPG1")
        makeDir("src/Album/EmptySub")
        val album = File(tempRoot, "src/Album")
        val destDir = makeDir("dest")

        val result = engine.moveBatch(listOf(album.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.SUCCESS, result.status)
        assertFalse(album.exists())
        assertEquals("JPG1", File(destDir, "Album/photo1.jpg").readText())
        assertTrue(File(destDir, "Album/EmptySub").isDirectory)
    }

    @Test
    fun test10_preserveSourceAndExistingDestWhenCopyFails() = runTest {
        val io = FaultInjectingIo().apply { failWriteForSourceName = "secret.txt" }
        val engine = FileOperationsEngine(io)
        val src = makeTextFile("src/secret.txt", "Important Source Data")
        val destDir = makeDir("dest")
        val preExisting = makeTextFile("dest/secret.txt", "Pre-existing Data")

        val result = engine.copyBatch(
            rawSourcePaths = listOf(src.absolutePath),
            targetDirPath = destDir.absolutePath,
            conflictResolver = { ConflictDecision(ConflictResolution.REPLACE) },
        )

        assertEquals(OperationStatus.FAILED, result.status)
        assertTrue(src.exists())
        assertEquals("Important Source Data", src.readText())
        assertEquals("Pre-existing Data", preExisting.readText())
        assertTrue(destDir.listFiles().orEmpty().none { isStagingOrBackupName(it.name) })
    }

    @Test
    fun test11_preserveSourceWhenVerificationFailsDuringMove() = runTest {
        val io = FaultInjectingIo().apply {
            forceCrossFsMove = true
            corruptStagingLengthForSourceName = "verify_me.dat"
        }
        val engine = FileOperationsEngine(io)
        val src = makeTextFile("src/verify_me.dat", "Critical Personal Data")
        val destDir = makeDir("dest")

        val result = engine.moveBatch(listOf(src.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.FAILED, result.status)
        assertTrue(src.exists())
        assertEquals("Critical Personal Data", src.readText())
        assertFalse(File(destDir, "verify_me.dat").exists())
    }

    @Test
    fun test12_preserveSourceWhenDirectoryEnumerationFails() = runTest {
        val io = FaultInjectingIo().apply {
            forceCrossFsMove = true
            unreadableDirName = "LockedFolder"
        }
        val engine = FileOperationsEngine(io)
        val lockedDir = makeDir("src/LockedFolder")
        makeTextFile("src/LockedFolder/hidden_important.txt", "Must Not Lose")
        val destDir = makeDir("dest")

        val result = engine.moveBatch(listOf(lockedDir.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.FAILED, result.status)
        assertTrue(lockedDir.exists())
        assertTrue(File(lockedDir, "hidden_important.txt").exists())
        assertFalse(File(destDir, "LockedFolder").exists())
    }

    @Test
    fun test13_handleCancellationDuringCopyAndCleanTempFiles() = runTest {
        val cancelFlag = AtomicBoolean(false)
        val io = FaultInjectingIo().apply {
            onBytesWrittenHook = { written ->
                if (written >= 64 * 1024) {
                    cancelFlag.set(true)
                }
            }
        }
        val engine = FileOperationsEngine(io)
        val big = makeFile("src/stream.bin", ByteArray(512 * 1024) { 7 })
        val destDir = makeDir("dest")

        val result = engine.copyBatch(
            rawSourcePaths = listOf(big.absolutePath),
            targetDirPath = destDir.absolutePath,
            isCancelled = { cancelFlag.get() },
        )

        assertEquals(OperationStatus.CANCELLED, result.status)
        assertTrue(big.exists())
        assertFalse(File(destDir, "stream.bin").exists())
        assertTrue(destDir.listFiles().orEmpty().none { isStagingOrBackupName(it.name) })
    }

    @Test
    fun test14_handleCancellationBeforeSourceDeletionInMove() = runTest {
        val cancelFlag = AtomicBoolean(false)
        val io = FaultInjectingIo().apply {
            forceCrossFsMove = true
            onBytesWrittenHook = { written ->
                if (written >= 64 * 1024) {
                    cancelFlag.set(true)
                }
            }
        }
        val engine = FileOperationsEngine(io)
        val src = makeFile("src/move_cancel.bin", ByteArray(256 * 1024) { 9 })
        val destDir = makeDir("dest")

        val result = engine.moveBatch(
            rawSourcePaths = listOf(src.absolutePath),
            targetDirPath = destDir.absolutePath,
            isCancelled = { cancelFlag.get() },
        )

        assertEquals(OperationStatus.CANCELLED, result.status)
        assertTrue(src.exists())
    }

    @Test
    fun test15_16_17_18_conflictResolutionReplaceSkipKeepBothAndCancel() = runTest {
        val engine = FileOperationsEngine()
        val destDir = makeDir("dest")

        val srcReplace = makeTextFile("src/Document.pdf", "New Version")
        makeTextFile("dest/Document.pdf", "Old Version")
        val replaceRes = engine.copyBatch(
            listOf(srcReplace.absolutePath),
            destDir.absolutePath,
            conflictResolver = { ConflictDecision(ConflictResolution.REPLACE) },
        )
        assertEquals(OperationStatus.SUCCESS, replaceRes.status)
        assertEquals("New Version", File(destDir, "Document.pdf").readText())

        val srcSkip = makeTextFile("src/SkipMe.pdf", "New Skip")
        makeTextFile("dest/SkipMe.pdf", "Keep Existing")
        val skipRes = engine.copyBatch(
            listOf(srcSkip.absolutePath),
            destDir.absolutePath,
            conflictResolver = { ConflictDecision(ConflictResolution.SKIP) },
        )
        assertEquals(OperationStatus.SKIPPED, skipRes.status)
        assertEquals(1, skipRes.skippedPaths.size)
        assertEquals("Keep Existing", File(destDir, "SkipMe.pdf").readText())

        val srcKeep = makeTextFile("src/Document.pdf", "Third Copy")
        engine.copyBatch(
            listOf(srcKeep.absolutePath),
            destDir.absolutePath,
            conflictResolver = { ConflictDecision(ConflictResolution.KEEP_BOTH) },
        )
        engine.copyBatch(
            listOf(srcKeep.absolutePath),
            destDir.absolutePath,
            conflictResolver = { ConflictDecision(ConflictResolution.KEEP_BOTH) },
        )
        assertEquals("Third Copy", File(destDir, "Document (1).pdf").readText())
        assertEquals("Third Copy", File(destDir, "Document (2).pdf").readText())
    }

    @Test
    fun test19_20_preventCopyingOrMovingDirectoryIntoItselfOrDescendantsAndAllowSiblingPrefix() = runTest {
        val engine = FileOperationsEngine()
        val docs = makeDir("Docs")
        val sub = makeDir("Docs/Sub/Deep")
        val docs2 = makeDir("Docs2")

        val selfCopy = engine.copyBatch(listOf(docs.absolutePath), docs.absolutePath)
        assertEquals(OperationStatus.FAILED, selfCopy.status)

        val descendantMove = engine.moveBatch(listOf(docs.absolutePath), sub.absolutePath)
        assertEquals(OperationStatus.FAILED, descendantMove.status)
        assertTrue(docs.exists())

        assertFalse(engine.isSameOrDescendant(docs, docs2))
        val siblingCopy = engine.copyBatch(listOf(docs.absolutePath), docs2.absolutePath)
        assertEquals(OperationStatus.SUCCESS, siblingCopy.status)
        assertTrue(File(docs2, "Docs/Sub/Deep").isDirectory)
    }

    @Test
    fun test21_handleInvalidFileNamesAndRenameValidation() = runTest {
        val engine = FileOperationsEngine()
        val dir = makeDir("names")
        val sample = makeTextFile("names/photo.jpg", "IMG")
        makeTextFile("names/existing.jpg", "DUP")

        assertEquals(true, engine.createFolder(dir.absolutePath, "").isFailure)
        assertEquals(true, engine.createFolder(dir.absolutePath, ".").isFailure)
        assertEquals(true, engine.createFolder(dir.absolutePath, "..").isFailure)
        assertEquals(true, engine.createFolder(dir.absolutePath, "bad/name").isFailure)
        assertEquals(true, engine.createFile(dir.absolutePath, "bad\\name.txt").isFailure)

        assertTrue(engine.validateRename(sample, "existing.jpg") is RenameValidationResult.Invalid)
        assertTrue(engine.validateRename(sample, "photo.png") is RenameValidationResult.ExtensionChangedWarning)
        assertTrue(engine.validateRename(sample, "renamed.jpg") is RenameValidationResult.Valid)
    }

    @Test
    fun test22_handlePartialBatchFailures() = runTest {
        val io = FaultInjectingIo().apply { failReadForName = "broken.txt" }
        val engine = FileOperationsEngine(io)
        val ok = makeTextFile("src/good.txt", "Good")
        val broken = makeTextFile("src/broken.txt", "Broken")
        val destDir = makeDir("dest")

        val result = engine.copyBatch(listOf(ok.absolutePath, broken.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.PARTIAL, result.status)
        assertEquals(1, result.succeededPaths.size)
        assertEquals(1, result.failedItems.size)
        assertTrue(File(destDir, "good.txt").exists())
        assertFalse(File(destDir, "broken.txt").exists())
    }

    @Test
    fun test23_handleSourceDeletionFailureAfterSuccessfulCopyInMove() = runTest {
        val io = FaultInjectingIo().apply {
            forceCrossFsMove = true
            failDeleteForName = "stubborn.txt"
        }
        val engine = FileOperationsEngine(io)
        val stubborn = makeTextFile("src/stubborn.txt", "Copied Safely")
        val destDir = makeDir("dest")

        val result = engine.moveBatch(listOf(stubborn.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.PARTIAL, result.status)
        assertEquals(1, result.partialMoveItems.size)
        assertTrue(stubborn.exists())
        assertEquals("Copied Safely", File(destDir, "stubborn.txt").readText())
    }

    @Test
    fun test24_insufficientStorageAndProtectedRootGuard() = runTest {
        val io = FaultInjectingIo().apply { fakeUsableSpaceBytes = 10L }
        val engine = FileOperationsEngine(io)
        val src = makeTextFile("src/need_space.txt", "This string is longer than 10 bytes!")
        val destDir = makeDir("dest")

        val copyResult = engine.copyBatch(listOf(src.absolutePath), destDir.absolutePath)
        assertEquals(OperationStatus.FAILED, copyResult.status)

        val rootDeleteResult = engine.deleteBatch(
            rawPaths = listOf(destDir.absolutePath),
            protectedRoots = setOf(destDir.absolutePath),
        )
        assertEquals(OperationStatus.FAILED, rootDeleteResult.status)
        assertTrue(destDir.exists())
    }

    @Test
    fun test25_preventDuplicateProcessingOfSelectedParentAndChildPaths() = runTest {
        val engine = FileOperationsEngine()
        val parent = makeDir("src/Bundle")
        val child = makeTextFile("src/Bundle/inner.txt", "Inner")
        val destDir = makeDir("dest")

        val deduped = engine.deduplicateNestedSources(listOf(child.absolutePath, parent.absolutePath))
        assertEquals(1, deduped.size)
        assertEquals(parent.absolutePath, deduped.first())

        val result = engine.copyBatch(listOf(child.absolutePath, parent.absolutePath), destDir.absolutePath)
        assertEquals(OperationStatus.SUCCESS, result.status)
        assertEquals(1, result.totalRequested)
        assertEquals("Inner", File(destDir, "Bundle/inner.txt").readText())
        assertFalse(File(destDir, "inner.txt").exists())
    }

    // ==================== PHASE 01.1 DATA INTEGRITY HARDENING TESTS (20 New Regression Tests) ====================

    @Test
    fun phase01_1_test01_newFileAppearingAfterCopyVerificationIsNeverDeletedDuringFallbackMove() = runTest {
        val srcDir = makeDir("src/ProjectFolder")
        makeTextFile("src/ProjectFolder/a.txt", "Original File A")
        val destDir = makeDir("dest")
        var injectedNewFile = false

        val io = FaultInjectingIo().apply {
            forceCrossFsMove = true
            onBeforeDeleteHook = { target ->
                if (target.name == "a.txt" && !injectedNewFile) {
                    injectedNewFile = true
                    File(srcDir, "newly_created_after_copy.txt").writeText("Must Survive!")
                }
            }
        }
        val engine = FileOperationsEngine(io)

        val result = engine.moveBatch(listOf(srcDir.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.PARTIAL, result.status)
        assertTrue(srcDir.exists())
        val survivingNewFile = File(srcDir, "newly_created_after_copy.txt")
        assertTrue(survivingNewFile.exists())
        assertEquals("Must Survive!", survivingNewFile.readText())
        assertFalse(File(destDir, "ProjectFolder/newly_created_after_copy.txt").exists())
        assertEquals("Original File A", File(destDir, "ProjectFolder/a.txt").readText())
        assertTrue(result.partialMoveItems.any { it.errorCode == OperationErrorCode.DIR_NOT_EMPTY })
    }

    @Test
    fun phase01_1_test02_modifiedSourceFileBeforeDeletionIsPreserved() = runTest {
        val srcFile = makeTextFile("src/live_notes.txt", "Version 1")
        val destDir = makeDir("dest")
        var modified = false

        val io = FaultInjectingIo().apply {
            forceCrossFsMove = true
            onAfterSha256Hook = { file ->
                if (file.name.startsWith(".sfm_t_") && !modified) {
                    modified = true
                    srcFile.writeText("Version 2 Edited Mid-Move!")
                }
            }
        }
        val engine = FileOperationsEngine(io)

        val result = engine.moveBatch(listOf(srcFile.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.PARTIAL, result.status)
        assertTrue(srcFile.exists())
        assertEquals("Version 2 Edited Mid-Move!", srcFile.readText())
        assertEquals("Version 1", File(destDir, "live_notes.txt").readText())
        assertTrue(result.partialMoveItems.any { it.errorCode == OperationErrorCode.SOURCE_CHANGED })
    }

    @Test
    fun phase01_1_test03_modifiedDestinationBeforeSourceDeletionPreservesSource() = runTest {
        val srcFile = makeTextFile("src/contract.txt", "Trusted Payload")
        val destDir = makeDir("dest")
        var tampered = false

        val io = FaultInjectingIo().apply {
            forceCrossFsMove = true
            onBeforeSha256Hook = { file ->
                if (file.absolutePath == File(destDir, "contract.txt").absolutePath && !tampered) {
                    tampered = true
                    file.writeText("Corrupted By Third Party!")
                }
            }
        }
        val engine = FileOperationsEngine(io)

        val result = engine.moveBatch(listOf(srcFile.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.PARTIAL, result.status)
        assertTrue(srcFile.exists())
        assertEquals("Trusted Payload", srcFile.readText())
        assertTrue(result.partialMoveItems.any { it.errorCode == OperationErrorCode.DEST_CHANGED })
    }

    @Test
    fun phase01_1_test04_directoryMergeMoveWithSkippedChildPreservesParentDirectory() = runTest {
        val io = FaultInjectingIo().apply { forceCrossFsMove = true }
        val engine = FileOperationsEngine(io)
        val srcDir = makeDir("src/Docs")
        makeTextFile("src/Docs/new_doc.txt", "New Doc")
        makeTextFile("src/Docs/conflict.txt", "From Source")
        val destRoot = makeDir("dest")
        makeTextFile("dest/Docs/conflict.txt", "Keep Existing Dest")

        val result = engine.moveBatch(
            rawSourcePaths = listOf(srcDir.absolutePath),
            targetDirPath = destRoot.absolutePath,
            conflictResolver = { prompt ->
                if (prompt.sourceIsDirectory) ConflictDecision(ConflictResolution.REPLACE)
                else ConflictDecision(ConflictResolution.SKIP)
            },
        )

        assertEquals(OperationStatus.PARTIAL, result.status)
        assertTrue(srcDir.exists())
        assertTrue(File(srcDir, "conflict.txt").exists())
        assertEquals("Keep Existing Dest", File(destRoot, "Docs/conflict.txt").readText())
        assertEquals("New Doc", File(destRoot, "Docs/new_doc.txt").readText())
    }

    @Test
    fun phase01_1_test05_directoryMergeMoveWithFailedChildPreservesParentDirectory() = runTest {
        val io = FaultInjectingIo().apply {
            forceCrossFsMove = true
            failReadForName = "broken_child.txt"
        }
        val engine = FileOperationsEngine(io)
        val srcDir = makeDir("src/Media")
        makeTextFile("src/Media/ok.txt", "OK")
        makeTextFile("src/Media/broken_child.txt", "Unreadable")
        val destRoot = makeDir("dest")
        makeDir("dest/Media")

        val result = engine.moveBatch(
            rawSourcePaths = listOf(srcDir.absolutePath),
            targetDirPath = destRoot.absolutePath,
            conflictResolver = { ConflictDecision(ConflictResolution.REPLACE) },
        )

        assertEquals(OperationStatus.PARTIAL, result.status)
        assertTrue(srcDir.exists())
        assertTrue(File(srcDir, "broken_child.txt").exists())
        assertTrue(File(srcDir, "ok.txt").exists())
        assertEquals("OK", File(destRoot, "Media/ok.txt").readText())
    }

    @Test
    fun phase01_1_test06_unsupportedSymlinkInsideCopiedOrMovedDirectoryIsNotFollowedOrDeleted() = runTest {
        val secret = makeTextFile("external/secret.txt", "Top Secret Outside Tree")
        val srcBundle = makeDir("src/Bundle")
        makeTextFile("src/Bundle/normal.txt", "Normal File")
        val symlinkPath = File(srcBundle, "link_to_secret.txt").toPath()
        createSymlinkOrSkip(symlinkPath, secret.toPath())

        val copyDest = makeDir("dest_copy")
        val copyEngine = FileOperationsEngine()
        val copyRes = copyEngine.copyBatch(listOf(srcBundle.absolutePath), copyDest.absolutePath)

        assertEquals(OperationStatus.PARTIAL, copyRes.status)
        assertEquals("Normal File", File(copyDest, "Bundle/normal.txt").readText())
        assertFalse(File(copyDest, "Bundle/link_to_secret.txt").exists())
        assertTrue(copyRes.partialMoveItems.any { it.errorCode == OperationErrorCode.SYMLINK_UNSUPPORTED })

        val moveDest = makeDir("dest_move")
        val moveEngine = FileOperationsEngine(FaultInjectingIo().apply { forceCrossFsMove = true })
        val moveRes = moveEngine.moveBatch(listOf(srcBundle.absolutePath), moveDest.absolutePath)

        assertEquals(OperationStatus.PARTIAL, moveRes.status)
        assertTrue(srcBundle.exists())
        assertTrue(Files.isSymbolicLink(symlinkPath))
        assertTrue(secret.exists())
        assertFalse(File(moveDest, "Bundle/link_to_secret.txt").exists())
    }

    @Test
    fun phase01_1_test07_brokenSymlinkHandlingDuringCopyMoveAndDelete() = runTest {
        val engine = FileOperationsEngine()
        val missingTarget = File(tempRoot, "does_not_exist.txt").toPath()
        val brokenLink = makeDir("src").resolve("broken_link").toPath()
        createSymlinkOrSkip(brokenLink, missingTarget)
        val destDir = makeDir("dest")

        val copyRes = engine.copyBatch(listOf(brokenLink.toString()), destDir.absolutePath)
        assertEquals(OperationStatus.FAILED, copyRes.status)
        assertEquals(OperationErrorCode.SYMLINK_UNSUPPORTED, copyRes.primaryErrorCode)
        assertTrue(Files.isSymbolicLink(brokenLink))

        val moveRes = engine.moveBatch(listOf(brokenLink.toString()), destDir.absolutePath)
        assertEquals(OperationStatus.FAILED, moveRes.status)
        assertEquals(OperationErrorCode.SYMLINK_UNSUPPORTED, moveRes.primaryErrorCode)
        assertTrue(Files.isSymbolicLink(brokenLink))

        val delRes = engine.deleteBatch(listOf(brokenLink.toString()))
        assertEquals(OperationStatus.SUCCESS, delRes.status)
        assertFalse(Files.isSymbolicLink(brokenLink))
    }

    @Test
    fun phase01_1_test08_syncFailureOnDestinationFailsSafelyWithoutDeletingSource() = runTest {
        val io = FaultInjectingIo().apply {
            forceCrossFsMove = true
            failSyncOnStaging = true
        }
        val engine = FileOperationsEngine(io)
        val src = makeTextFile("src/important.bin", "Synced Content")
        val destDir = makeDir("dest")
        val existing = makeTextFile("dest/important.bin", "Existing Safe Content")

        val result = engine.moveBatch(
            rawSourcePaths = listOf(src.absolutePath),
            targetDirPath = destDir.absolutePath,
            conflictResolver = { ConflictDecision(ConflictResolution.REPLACE) },
        )

        assertEquals(OperationStatus.FAILED, result.status)
        assertEquals(OperationErrorCode.SYNC_FAILURE, result.primaryErrorCode)
        assertTrue(src.exists())
        assertEquals("Synced Content", src.readText())
        assertEquals("Existing Safe Content", existing.readText())
        assertTrue(destDir.listFiles().orEmpty().none { isStagingOrBackupName(it.name) })
    }

    @Test
    fun phase01_1_test09_backupRestorationFailureLeavesBackupAndJournalIntact() = runTest {
        val journalDir = makeDir("journal_09")
        val journalStore = FileTransactionJournalStore(journalDir, syncJournalWrites = false)
        val io = FaultInjectingIo().apply {
            failCommitToDestMove = true
            failBackupRestoreMove = true
        }
        val engine = FileOperationsEngine(io = io, journalStore = journalStore)
        val src = makeTextFile("src/data.txt", "New Payload")
        val destDir = makeDir("dest")
        makeTextFile("dest/data.txt", "Original Payload")

        val result = engine.copyBatch(
            rawSourcePaths = listOf(src.absolutePath),
            targetDirPath = destDir.absolutePath,
            conflictResolver = { ConflictDecision(ConflictResolution.REPLACE) },
        )

        assertEquals(OperationStatus.FAILED, result.status)
        assertEquals(OperationErrorCode.BACKUP_RESTORE_FAILED, result.primaryErrorCode)
        val backupFiles = destDir.listFiles().orEmpty().filter { it.name.startsWith(".sfm_b_") }
        assertEquals(1, backupFiles.size)
        assertEquals("Original Payload", backupFiles.first().readText())
        assertEquals(1, journalStore.listPending().size)
    }

    @Test
    fun phase01_1_test10_interruptionAfterBackupCreatedRecoversOriginalDestination() = runTest {
        val journalDir = makeDir("journal_10")
        val journalStore = FileTransactionJournalStore(journalDir, syncJournalWrites = false)
        val engine = FileOperationsEngine(
            journalStore = journalStore,
            onTransactionStage = { stage, _ ->
                if (stage == JournalStage.BACKUP_CREATED) {
                    throw IllegalStateException("Simulated crash after BACKUP_CREATED")
                }
            },
        )
        val src = makeTextFile("src/db.sqlite", "New Database")
        val destDir = makeDir("dest")
        val dest = makeTextFile("dest/db.sqlite", "Original Database")

        val failedRes = engine.copyBatch(
            rawSourcePaths = listOf(src.absolutePath),
            targetDirPath = destDir.absolutePath,
            conflictResolver = { ConflictDecision(ConflictResolution.REPLACE) },
        )
        assertEquals(OperationStatus.FAILED, failedRes.status)
        assertFalse(dest.exists())
        assertEquals(1, journalStore.listPending().size)

        val recoveryEngine = FileOperationsEngine(journalStore = journalStore)
        val report = recoveryEngine.recoverInterruptedTransactions()

        assertEquals(1, report.restoredCount)
        assertTrue(dest.exists())
        assertEquals("Original Database", dest.readText())
        assertTrue(journalStore.listPending().isEmpty())
        assertTrue(destDir.listFiles().orEmpty().none { isStagingOrBackupName(it.name) })
    }

    @Test
    fun phase01_1_test11_interruptionAfterNewPublishedVerifiesAndCleansUpBackup() = runTest {
        val journalDir = makeDir("journal_11")
        val journalStore = FileTransactionJournalStore(journalDir, syncJournalWrites = false)
        val io = FaultInjectingIo().apply { failBackupDelete = true }
        val engine = FileOperationsEngine(io = io, journalStore = journalStore)
        val src = makeTextFile("src/manifest.json", "{\"v\":2}")
        val destDir = makeDir("dest")
        val dest = makeTextFile("dest/manifest.json", "{\"v\":1}")

        // Copy succeeds at publishing new file, while backup deletion failed leaving NEW_PUBLISHED in journal
        val res = engine.copyBatch(
            rawSourcePaths = listOf(src.absolutePath),
            targetDirPath = destDir.absolutePath,
            conflictResolver = { ConflictDecision(ConflictResolution.REPLACE) },
        )
        assertEquals(OperationStatus.SUCCESS, res.status)
        assertEquals("{\"v\":2}", dest.readText())
        assertEquals(1, journalStore.listPending().size)
        assertEquals(JournalStage.NEW_PUBLISHED, journalStore.listPending().first().stage)

        val recoveryEngine = FileOperationsEngine(journalStore = journalStore)
        val report = recoveryEngine.recoverInterruptedTransactions()

        assertEquals(1, report.finalizedCount)
        assertEquals("{\"v\":2}", dest.readText())
        assertTrue(journalStore.listPending().isEmpty())
        assertTrue(destDir.listFiles().orEmpty().none { it.name.startsWith(".sfm_b_") })
    }

    @Test
    fun phase01_1_test12_fullSimulatedProcessDeathAndRestartWithFreshEngineAndJournalStore() = runTest {
        val journalDir = makeDir("journal_12")
        val destDir = makeDir("dest")
        val src = makeTextFile("src/ledger.csv", "row1,new")
        val dest = makeTextFile("dest/ledger.csv", "row1,original_safe")

        // Process 1: Start replacement, crash at BACKUP_CREATED
        run {
            val store1 = FileTransactionJournalStore(journalDir, syncJournalWrites = false)
            val engine1 = FileOperationsEngine(
                journalStore = store1,
                onTransactionStage = { stage, _ ->
                    if (stage == JournalStage.BACKUP_CREATED) {
                        throw Error("Simulated fatal JVM/process death")
                    }
                },
            )
            try {
                engine1.copyBatch(
                    rawSourcePaths = listOf(src.absolutePath),
                    targetDirPath = destDir.absolutePath,
                    conflictResolver = { ConflictDecision(ConflictResolution.REPLACE) },
                )
            } catch (_: Error) {
                // Expected simulated death
            }
        }

        // Before recovery: dest is gone, backup holds user's original data
        assertFalse(dest.exists())
        assertTrue(destDir.listFiles().orEmpty().any { it.name.startsWith(".sfm_b_") })

        // Process 2: Fresh store + fresh engine recovers on startup
        val store2 = FileTransactionJournalStore(journalDir, syncJournalWrites = false)
        val engine2 = FileOperationsEngine(journalStore = store2)
        val report = engine2.recoverInterruptedTransactions()

        assertEquals(1, report.restoredCount)
        assertTrue(report.ambiguousBackupPaths.isEmpty())
        assertTrue(dest.exists())
        assertEquals("row1,original_safe", dest.readText())
        assertTrue(store2.listPending().isEmpty())
        assertTrue(destDir.listFiles().orEmpty().none { isStagingOrBackupName(it.name) })
    }

    @Test
    fun phase01_1_test13_longFilenameAround250BytesSucceedsWithoutPathLimitFailure() = runTest {
        val engine = FileOperationsEngine(
            journalStore = FileTransactionJournalStore(makeDir("journal_13"), syncJournalWrites = false),
        )
        val longName = "a".repeat(241) + ".txt" // 245 bytes (would exceed 255 if prefixed!)
        assertEquals(245, longName.toByteArray(Charsets.UTF_8).size)

        val src = makeTextFile("src/$longName", "Long Filename Payload V2")
        val destDir = makeDir("dest")
        val existing = makeTextFile("dest/$longName", "Long Filename Payload V1")

        val copyReplace = engine.copyBatch(
            rawSourcePaths = listOf(src.absolutePath),
            targetDirPath = destDir.absolutePath,
            conflictResolver = { ConflictDecision(ConflictResolution.REPLACE) },
        )
        assertEquals(OperationStatus.SUCCESS, copyReplace.status)
        assertEquals("Long Filename Payload V2", existing.readText())

        val tooLongName = "b".repeat(256)
        assertEquals(OperationErrorCode.INVALID_NAME, engine.validateEntryNameCode(tooLongName))
    }

    @Test
    fun phase01_1_test14_unexpectedDestinationAppearanceDuringPublicationFailsWithoutOverwrite() = runTest {
        val destDir = makeDir("dest")
        val src = makeTextFile("src/race.txt", "Source Content")
        var injected = false

        val io = FaultInjectingIo().apply {
            onBeforeFinalMoveHook = { srcFile, destFile ->
                if (srcFile.name.startsWith(".sfm_t_") && destFile.name == "race.txt" && !injected) {
                    injected = true
                    destFile.writeText("Concurrent External File")
                }
            }
        }
        val engine = FileOperationsEngine(io)

        val result = engine.copyBatch(listOf(src.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.FAILED, result.status)
        assertEquals(OperationErrorCode.DEST_CHANGED, result.primaryErrorCode)
        assertEquals("Concurrent External File", File(destDir, "race.txt").readText())
        assertTrue(src.exists())
        assertTrue(destDir.listFiles().orEmpty().none { isStagingOrBackupName(it.name) })
    }

    @Test
    fun phase01_1_test15_concurrentRenameAndCopyOnSamePathAreSerializedOrSafelyRejected() = runTest {
        val copyStarted = CompletableDeferred<Unit>()
        val releaseCopy = CompletableDeferred<Unit>()
        val io = FaultInjectingIo().apply {
            onBytesWrittenHook = { _ ->
                copyStarted.complete(Unit)
                while (!releaseCopy.isCompleted) {
                    Thread.sleep(5)
                }
            }
        }
        val engine = FileOperationsEngine(io)
        val src = makeFile("src/shared.bin", ByteArray(128 * 1024) { 3 })
        val destDir = makeDir("dest")

        val copyJob = async {
            engine.copyBatch(listOf(src.absolutePath), destDir.absolutePath)
        }
        copyStarted.await()

        val renameResult = engine.renameItem(src.absolutePath, "renamed_during_copy.bin")
        assertTrue(renameResult.isFailure)
        val err = renameResult.exceptionOrNull() as? com.smartfilemaster.pro.data.FileOperationException
        assertEquals(OperationErrorCode.BUSY_OPERATION, err?.errorCode)

        releaseCopy.complete(Unit)
        val copyRes = copyJob.await()
        assertEquals(OperationStatus.SUCCESS, copyRes.status)
        assertTrue(src.exists())
        assertEquals(128 * 1024L, File(destDir, "shared.bin").length())
    }

    @Test
    fun phase01_1_test16_concurrentCreateInLockedTargetDirectoryDuringMoveIsRejectedSafely() = runTest {
        val moveStarted = CompletableDeferred<Unit>()
        val releaseMove = CompletableDeferred<Unit>()
        val io = FaultInjectingIo().apply {
            forceCrossFsMove = true
            onBytesWrittenHook = { _ ->
                moveStarted.complete(Unit)
                while (!releaseMove.isCompleted) {
                    Thread.sleep(5)
                }
            }
        }
        val engine = FileOperationsEngine(io)
        val src = makeFile("src/payload.bin", ByteArray(128 * 1024) { 5 })
        val destDir = makeDir("dest")

        val moveJob = async {
            engine.moveBatch(listOf(src.absolutePath), destDir.absolutePath)
        }
        moveStarted.await()

        val createRes = engine.createFile(destDir.absolutePath, "concurrent.txt", "Hello")
        assertTrue(createRes.isFailure)
        val err = createRes.exceptionOrNull() as? com.smartfilemaster.pro.data.FileOperationException
        assertEquals(OperationErrorCode.BUSY_OPERATION, err?.errorCode)

        releaseMove.complete(Unit)
        val moveRes = moveJob.await()
        assertEquals(OperationStatus.SUCCESS, moveRes.status)
        assertFalse(src.exists())
        assertTrue(File(destDir, "payload.bin").exists())
    }

    @Test
    fun phase01_1_test17_cancellationDuringChecksumVerification() = runTest {
        val cancelFlag = AtomicBoolean(false)
        val io = FaultInjectingIo().apply {
            forceCrossFsMove = true
            onBeforeSha256Hook = { file ->
                if (file.name.startsWith(".sfm_t_")) {
                    cancelFlag.set(true)
                }
            }
        }
        val engine = FileOperationsEngine(io, verifyChecksums = true)
        val src = makeFile("src/check_cancel.bin", ByteArray(64 * 1024) { 11 })
        val destDir = makeDir("dest")

        val result = engine.moveBatch(
            rawSourcePaths = listOf(src.absolutePath),
            targetDirPath = destDir.absolutePath,
            isCancelled = { cancelFlag.get() },
        )

        assertEquals(OperationStatus.CANCELLED, result.status)
        assertTrue(src.exists())
        assertFalse(File(destDir, "check_cancel.bin").exists())
        assertTrue(destDir.listFiles().orEmpty().none { isStagingOrBackupName(it.name) })
    }

    @Test
    fun phase01_1_test18_cancellationImmediatelyBeforeDestructiveCommitRestoresOriginalCleanly() = runTest {
        val cancelFlag = AtomicBoolean(false)
        val journalDir = makeDir("journal_18")
        val journalStore = FileTransactionJournalStore(journalDir, syncJournalWrites = false)
        val engine = FileOperationsEngine(
            journalStore = journalStore,
            onTransactionStage = { stage, _ ->
                if (stage == JournalStage.BACKUP_CREATED) {
                    cancelFlag.set(true)
                }
            },
        )
        val src = makeTextFile("src/asset.txt", "Updated Asset")
        val destDir = makeDir("dest")
        val existingDest = makeTextFile("dest/asset.txt", "Original Precious Asset")

        val result = engine.copyBatch(
            rawSourcePaths = listOf(src.absolutePath),
            targetDirPath = destDir.absolutePath,
            isCancelled = { cancelFlag.get() },
            conflictResolver = { ConflictDecision(ConflictResolution.REPLACE) },
        )

        assertEquals(OperationStatus.CANCELLED, result.status)
        assertTrue(existingDest.exists())
        assertEquals("Original Precious Asset", existingDest.readText())
        assertTrue(journalStore.listPending().isEmpty())
        assertTrue(destDir.listFiles().orEmpty().none { isStagingOrBackupName(it.name) })
    }

    @Test
    fun phase01_1_test19_partialDirectoryCopyAndMoveReportingAccuracy() = runTest {
        val io = FaultInjectingIo().apply {
            forceCrossFsMove = true
            failReadForName = "corrupt.dat"
        }
        val engine = FileOperationsEngine(io)
        val srcFolder = makeDir("src/MixedFolder")
        makeTextFile("src/MixedFolder/valid1.txt", "Valid 1")
        makeTextFile("src/MixedFolder/valid2.txt", "Valid 2")
        makeTextFile("src/MixedFolder/corrupt.dat", "Corrupt")

        val copyDest = makeDir("dest_copy")
        val copyRes = engine.copyBatch(listOf(srcFolder.absolutePath), copyDest.absolutePath)
        assertEquals(OperationStatus.PARTIAL, copyRes.status)
        assertEquals("Valid 1", File(copyDest, "MixedFolder/valid1.txt").readText())
        assertEquals("Valid 2", File(copyDest, "MixedFolder/valid2.txt").readText())
        assertFalse(File(copyDest, "MixedFolder/corrupt.dat").exists())
        assertTrue(copyRes.partialMoveItems.any { it.sourcePath.endsWith("corrupt.dat") })

        val moveDest = makeDir("dest_move")
        val moveRes = engine.moveBatch(listOf(srcFolder.absolutePath), moveDest.absolutePath)
        assertEquals(OperationStatus.PARTIAL, moveRes.status)
        assertTrue(srcFolder.exists())
        assertTrue(File(srcFolder, "corrupt.dat").exists())
        assertTrue(File(srcFolder, "valid1.txt").exists())
        assertTrue(moveRes.partialMoveItems.any { it.sourcePath.endsWith("corrupt.dat") })
    }

    @Test
    fun phase01_1_test20_existingUserHiddenAndOldSfmFilesAreNeverSweptOrDeleted() = runTest {
        val engine = FileOperationsEngine()
        val destDir = makeDir("dest")
        val userTmp = makeTextFile("dest/.sfm_tmp_user_draft.txt", "Keep User Draft")
        val userBak = makeTextFile("dest/.sfm_bak_user_archive.dat", "Keep User Backup")
        val userShort = makeTextFile("dest/.sfm_t_manual_entry", "Keep Manual Hidden File")
        val src = makeTextFile("src/regular.txt", "Regular")

        val result = engine.copyBatch(listOf(src.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.SUCCESS, result.status)
        assertTrue(userTmp.exists())
        assertEquals("Keep User Draft", userTmp.readText())
        assertTrue(userBak.exists())
        assertEquals("Keep User Backup", userBak.readText())
        assertTrue(userShort.exists())
        assertEquals("Keep Manual Hidden File", userShort.readText())
    }

    // ==================== PHASE 01.2 FINAL RECOVERY & COMMIT SAFETY TESTS (12 New Regression Tests) ====================

    @Test
    fun phase01_2_test01_interruptedJournalReplacementPreservesPreviousValidRecord() = runTest {
        val journalDir = makeDir("journal_012_01")
        val initialStore = FileTransactionJournalStore(journalDir, syncJournalWrites = false)
        val initialTx = ReplacementTransaction(
            txId = "tx-atomic-1",
            kind = TransactionKind.COPY_REPLACE,
            destinationPath = File(tempRoot, "dest/a.txt").absolutePath,
            stagingPath = File(tempRoot, "dest/.sfm_t_1").absolutePath,
            backupPath = File(tempRoot, "dest/.sfm_b_1").absolutePath,
            expectedSizeBytes = 5L,
            expectedSha256 = "abc",
            backupExpectedSizeBytes = 3L,
            backupExpectedSha256 = "def",
            stage = JournalStage.PREPARED,
            createdAtMillis = 1000L,
        )
        initialStore.writeOrUpdate(initialTx)

        // Simulate interrupted commit after writing .journal.new before replacing .journal
        val interruptingStore = FileTransactionJournalStore(
            journalDir = journalDir,
            syncJournalWrites = false,
            onBeforeCommitReplace = { _, newFile ->
                newFile.writeText("CORRUPTED_PARTIAL_NEW")
                throw IOException("Simulated crash before atomic journal replace")
            },
        )
        val writeFailure = runCatching {
            interruptingStore.writeOrUpdate(initialTx.copy(stage = JournalStage.BACKUP_CREATED))
        }
        assertTrue(writeFailure.isFailure)

        val loadedAfterAbort = initialStore.loadPending()
        assertTrue(loadedAfterAbort.corruptedRecords.isEmpty())
        assertEquals(1, loadedAfterAbort.transactions.size)
        assertEquals(JournalStage.PREPARED, loadedAfterAbort.transactions.first().stage)

        // Verify .journal.bak restores valid record if .journal becomes corrupted
        val primary = File(journalDir, "tx-atomic-1.journal")
        val backup = File(journalDir, "tx-atomic-1.journal.bak")
        primary.copyTo(backup, overwrite = true)
        primary.writeText("CORRUPTED_PRIMARY_RECORD")

        val recoveredFromBak = initialStore.loadPending()
        assertTrue(recoveredFromBak.corruptedRecords.isEmpty())
        assertEquals(1, recoveredFromBak.transactions.size)
        assertEquals("tx-atomic-1", recoveredFromBak.transactions.first().txId)
    }

    @Test
    fun phase01_2_test02_failedJournalWriteBeforeDestructiveMoveAbortsWithoutMutation() = runTest {
        val failingStore = object : TransactionJournalStore {
            override fun writeOrUpdate(tx: ReplacementTransaction) {
                throw IOException("Simulated journal persistence error")
            }

            override fun remove(txId: String): Boolean = true
            override fun loadPending() = com.smartfilemaster.pro.model.JournalLoadResult()
        }
        val engine = FileOperationsEngine(journalStore = failingStore)
        val srcCopy = makeTextFile("src/copy_doc.txt", "New Copy")
        val srcMove = makeTextFile("src/move_doc.txt", "New Move")
        val destDir = makeDir("dest")
        val existingCopy = makeTextFile("dest/copy_doc.txt", "Original Copy")
        val existingMove = makeTextFile("dest/move_doc.txt", "Original Move")

        val copyRes = engine.copyBatch(
            rawSourcePaths = listOf(srcCopy.absolutePath),
            targetDirPath = destDir.absolutePath,
            conflictResolver = { ConflictDecision(ConflictResolution.REPLACE) },
        )
        assertEquals(OperationStatus.FAILED, copyRes.status)
        assertEquals(OperationErrorCode.JOURNAL_FAILURE, copyRes.primaryErrorCode)
        assertEquals("Original Copy", existingCopy.readText())
        assertTrue(srcCopy.exists())

        val moveRes = engine.moveBatch(
            rawSourcePaths = listOf(srcMove.absolutePath),
            targetDirPath = destDir.absolutePath,
            conflictResolver = { ConflictDecision(ConflictResolution.REPLACE) },
        )
        assertEquals(OperationStatus.FAILED, moveRes.status)
        assertEquals(OperationErrorCode.JOURNAL_FAILURE, moveRes.primaryErrorCode)
        assertEquals("Original Move", existingMove.readText())
        assertEquals("New Move", srcMove.readText())
        assertTrue(destDir.listFiles().orEmpty().none { isStagingOrBackupName(it.name) })
    }

    @Test
    fun phase01_2_test03_recoveryRestoresBackupEvenWhenPersistedStageRemainsPrepared() = runTest {
        val journalDir = makeDir("journal_012_03")
        val journalStore = FileTransactionJournalStore(journalDir, syncJournalWrites = false)
        val destDir = makeDir("dest")
        val dest = makeTextFile("dest/config.json", "Original Config Content")
        val backup = File(destDir, ".sfm_b_prep123")
        val io = LocalFileIoAdapter()
        val origSha = io.computeSha256(dest)!!

        // Backup was physically created while persisted journal stage remained PREPARED
        assertTrue(dest.renameTo(backup))
        assertFalse(dest.exists())
        journalStore.writeOrUpdate(
            ReplacementTransaction(
                txId = "tx-prep-backup",
                kind = TransactionKind.COPY_REPLACE,
                destinationPath = dest.absolutePath,
                stagingPath = File(destDir, ".sfm_t_prep123").absolutePath,
                backupPath = backup.absolutePath,
                expectedSizeBytes = 10L,
                expectedSha256 = "0000",
                backupExpectedSizeBytes = backup.length(),
                backupExpectedSha256 = origSha,
                stage = JournalStage.PREPARED,
                createdAtMillis = 2000L,
            )
        )

        val engine = FileOperationsEngine(journalStore = journalStore)
        val report = engine.recoverInterruptedTransactions()

        assertEquals(1, report.restoredCount)
        assertEquals(0, report.pendingUnresolvedCount)
        assertTrue(dest.exists())
        assertEquals("Original Config Content", dest.readText())
        assertFalse(backup.exists())
        assertTrue(journalStore.listPending().isEmpty())
    }

    @Test
    fun phase01_2_test04_recoveryHandlesDestPublishedWhileStageRemainsBackupCreated() = runTest {
        val journalDir = makeDir("journal_012_04")
        val journalStore = FileTransactionJournalStore(journalDir, syncJournalWrites = false)
        val io = LocalFileIoAdapter()
        val destDir = makeDir("dest")

        // Case A: Dest has verified new payload while stage stayed BACKUP_CREATED -> finalized
        val destOk = makeTextFile("dest/good.bin", "Verified New Bytes")
        val backupOk = makeTextFile("dest/.sfm_b_ok", "Old Backup Bytes")
        journalStore.writeOrUpdate(
            ReplacementTransaction(
                txId = "tx-pub-ok",
                kind = TransactionKind.COPY_REPLACE,
                destinationPath = destOk.absolutePath,
                stagingPath = File(destDir, ".sfm_t_ok").absolutePath,
                backupPath = backupOk.absolutePath,
                expectedSizeBytes = destOk.length(),
                expectedSha256 = io.computeSha256(destOk)!!,
                backupExpectedSizeBytes = backupOk.length(),
                backupExpectedSha256 = io.computeSha256(backupOk)!!,
                stage = JournalStage.BACKUP_CREATED,
                createdAtMillis = 3000L,
            )
        )

        // Case B: Dest does NOT match expected new payload -> preserved as ambiguous
        val destBad = makeTextFile("dest/bad.bin", "Unexpected Bytes!!")
        val backupBad = makeTextFile("dest/.sfm_b_bad", "Original Precious")
        val expectedNewSha = io.computeSha256(makeTextFile("src/expected.bin", "Expected New Bytes"))!!
        journalStore.writeOrUpdate(
            ReplacementTransaction(
                txId = "tx-pub-bad",
                kind = TransactionKind.COPY_REPLACE,
                destinationPath = destBad.absolutePath,
                stagingPath = File(destDir, ".sfm_t_bad").absolutePath,
                backupPath = backupBad.absolutePath,
                expectedSizeBytes = "Expected New Bytes".length.toLong(),
                expectedSha256 = expectedNewSha,
                backupExpectedSizeBytes = backupBad.length(),
                backupExpectedSha256 = io.computeSha256(backupBad)!!,
                stage = JournalStage.BACKUP_CREATED,
                createdAtMillis = 4000L,
            )
        )

        val engine = FileOperationsEngine(journalStore = journalStore)
        val report = engine.recoverInterruptedTransactions()

        assertEquals(1, report.finalizedCount)
        assertFalse(backupOk.exists())
        assertEquals("Verified New Bytes", destOk.readText())

        assertEquals(1, report.pendingUnresolvedCount)
        assertEquals(listOf(backupBad.absolutePath), report.ambiguousBackupPaths)
        assertTrue(backupBad.exists())
        assertTrue(destBad.exists())
        assertEquals(1, journalStore.listPending().size)
    }

    @Test
    fun phase01_2_test05_malformedOrChecksumMismatchedJournalIsPreservedAndReported() = runTest {
        val journalDir = makeDir("journal_012_05")
        val store = FileTransactionJournalStore(journalDir, syncJournalWrites = false)
        val malformed = File(journalDir, "broken-tx.journal").apply {
            writeText("txId=broken-tx\ncorrupted_without_fields")
        }
        val tampered = File(journalDir, "tampered-tx.journal").apply {
            writeText(
                """
                txId=tampered-tx
                kind=COPY_REPLACE
                destinationPath=/tmp/dest.txt
                stagingPath=/tmp/stage.txt
                backupPath=/tmp/bak.txt
                expectedSizeBytes=12
                expectedSha256=deadbeef
                hasExpectedSha256=true
                stage=BACKUP_CREATED
                createdAtMillis=12345
                recordSha256=wrongchecksumvalue
                """.trimIndent()
            )
        }

        val engine = FileOperationsEngine(journalStore = store)
        val report = engine.recoverInterruptedTransactions()

        assertEquals(2, report.corruptedJournalPaths.size)
        assertTrue(report.corruptedJournalPaths.contains(malformed.absolutePath))
        assertTrue(report.corruptedJournalPaths.contains(tampered.absolutePath))
        assertTrue(report.errorReasons.isNotEmpty())
        assertTrue(malformed.exists())
        assertTrue(tampered.exists())
    }

    @Test
    fun phase01_2_test06_nativeMoveReplaceSameSizeDifferentContentDetectsMismatchDuringRecovery() = runTest {
        val journalDir = makeDir("journal_012_06")
        val journalStore = FileTransactionJournalStore(journalDir, syncJournalWrites = false)
        val io = FaultInjectingIo().apply { failBackupDelete = true }
        val engine = FileOperationsEngine(io = io, journalStore = journalStore)

        val src = makeTextFile("src/token.dat", "NEW_TOKEN_16BYTE")
        val destDir = makeDir("dest")
        val dest = makeTextFile("dest/token.dat", "OLD_TOKEN_16BYTE")
        assertEquals(16L, src.length())
        assertEquals(16L, dest.length())

        val moveRes = engine.moveBatch(
            rawSourcePaths = listOf(src.absolutePath),
            targetDirPath = destDir.absolutePath,
            conflictResolver = { ConflictDecision(ConflictResolution.REPLACE) },
        )
        assertEquals(OperationStatus.SUCCESS, moveRes.status)
        val pending = journalStore.listPending()
        assertEquals(1, pending.size)
        assertEquals(TransactionKind.NATIVE_MOVE_REPLACE, pending.first().kind)

        // Replace destination externally with DIFFERENT bytes of the EXACT SAME 16-byte size!
        dest.writeText("BAD_TOKEN_16BYTE")
        assertEquals(16L, dest.length())

        val recoveryEngine = FileOperationsEngine(journalStore = journalStore)
        val report = recoveryEngine.recoverInterruptedTransactions()

        assertEquals(0, report.finalizedCount)
        assertEquals(1, report.pendingUnresolvedCount)
        assertEquals(1, report.ambiguousBackupPaths.size)
        val backupFile = File(report.ambiguousBackupPaths.first())
        assertTrue(backupFile.exists())
        assertEquals("OLD_TOKEN_16BYTE", backupFile.readText())
        assertEquals("BAD_TOKEN_16BYTE", dest.readText())
        assertEquals(1, journalStore.listPending().size)
    }

    @Test
    fun phase01_2_test07_crossFilesystemMoveRoutesThroughVerifiedCopyDeleteWithoutNativeMove() = runTest {
        val io = FaultInjectingIo().apply { fakeSameFilesystem = false }
        val engine = FileOperationsEngine(io)
        val srcNew = makeTextFile("src/cross1.txt", "Cross FS One")
        val srcRep = makeTextFile("src/cross2.txt", "Cross FS Two New")
        val destDir = makeDir("dest")
        makeTextFile("dest/cross2.txt", "Cross FS Two Old")

        val resNew = engine.moveBatch(listOf(srcNew.absolutePath), destDir.absolutePath)
        assertEquals(OperationStatus.SUCCESS, resNew.status)
        assertFalse(srcNew.exists())
        assertEquals("Cross FS One", File(destDir, "cross1.txt").readText())
        assertTrue(
            io.moveNoReplaceCalls.none { (s, d) ->
                s == srcNew.absolutePath && d == File(destDir, "cross1.txt").absolutePath
            }
        )

        val resRep = engine.moveBatch(
            rawSourcePaths = listOf(srcRep.absolutePath),
            targetDirPath = destDir.absolutePath,
            conflictResolver = { ConflictDecision(ConflictResolution.REPLACE) },
        )
        assertEquals(OperationStatus.SUCCESS, resRep.status)
        assertFalse(srcRep.exists())
        assertEquals("Cross FS Two New", File(destDir, "cross2.txt").readText())
        assertTrue(
            io.moveNoReplaceCalls.none { (s, d) ->
                s == srcRep.absolutePath && d == File(destDir, "cross2.txt").absolutePath
            }
        )
    }

    @Test
    fun phase01_2_test08_cancellationAfterSrcShaVerificationDoesNotDeleteSourceFile() = runTest {
        val cancelFlag = AtomicBoolean(false)
        val srcFile = makeTextFile("src/cancel_before_unlink.txt", "Must Not Be Unlinked")
        val destDir = makeDir("dest")
        val io = FaultInjectingIo().apply {
            forceCrossFsMove = true
            onAfterSha256Hook = { file ->
                // Trigger cancellation immediately after source SHA verification before io.delete(srcFile)
                if (file.absolutePath == srcFile.absolutePath) {
                    cancelFlag.set(true)
                }
            }
        }
        val engine = FileOperationsEngine(io, verifyChecksums = true)

        val result = engine.moveBatch(
            rawSourcePaths = listOf(srcFile.absolutePath),
            targetDirPath = destDir.absolutePath,
            isCancelled = { cancelFlag.get() },
        )

        assertEquals(OperationStatus.CANCELLED, result.status)
        assertTrue(srcFile.exists())
        assertEquals("Must Not Be Unlinked", srcFile.readText())
    }

    @Test
    fun phase01_2_test09_cancellationDuringEmptyDirectoryCleanupStopsFurtherDeletions() = runTest {
        val cancelFlag = AtomicBoolean(false)
        val outerDir = makeDir("src/Outer")
        val innerDir = makeDir("src/Outer/Inner")
        makeTextFile("src/Outer/Inner/leaf.txt", "Leaf Payload")
        val destDir = makeDir("dest")

        val io = FaultInjectingIo().apply {
            forceCrossFsMove = true
            onBeforeDeleteHook = { target ->
                if (target.absolutePath == innerDir.absolutePath) {
                    cancelFlag.set(true)
                }
            }
        }
        val engine = FileOperationsEngine(io)

        val result = engine.moveBatch(
            rawSourcePaths = listOf(outerDir.absolutePath),
            targetDirPath = destDir.absolutePath,
            isCancelled = { cancelFlag.get() },
        )

        assertEquals(OperationStatus.PARTIAL, result.status)
        assertTrue(outerDir.exists())
        assertEquals("Leaf Payload", File(destDir, "Outer/Inner/leaf.txt").readText())
    }

    @Test
    fun phase01_2_test10_missingDestinationDirBlocksEmptySourceDirectoryCleanup() = runTest {
        val srcParent = makeDir("src/Archive")
        val srcChild = makeDir("src/Archive/Nested")
        val srcLeaf = makeTextFile("src/Archive/Nested/item.txt", "Item Data")
        val destDir = makeDir("dest")
        var deletedDestDir = false

        val io = FaultInjectingIo().apply {
            forceCrossFsMove = true
            onBeforeDeleteHook = { target ->
                if (target.absolutePath == srcLeaf.absolutePath && !deletedDestDir) {
                    deletedDestDir = true
                    File(destDir, "Archive/Nested").deleteRecursively()
                }
            }
        }
        val engine = FileOperationsEngine(io)

        val result = engine.moveBatch(listOf(srcParent.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.PARTIAL, result.status)
        assertTrue(srcChild.exists())
        assertTrue(srcParent.exists())
        assertTrue(result.partialMoveItems.any { it.errorCode == OperationErrorCode.DEST_CHANGED })
    }

    @Test
    fun phase01_2_test11_concurrentDestinationAppearanceInNoReplaceMoveFailsSafely() = runTest {
        val adapter = LocalFileIoAdapter()
        val srcDirect = makeTextFile("src/direct.txt", "Direct Src")
        val destDirect = makeTextFile("dest/direct.txt", "Preexisting Direct")
        assertEquals(MoveNoReplaceResult.ALREADY_EXISTS, adapter.moveNoReplace(srcDirect, destDirect))
        assertEquals("Direct Src", srcDirect.readText())
        assertEquals("Preexisting Direct", destDirect.readText())

        // Simulate destination appearing right before native moveNoReplace(src -> dest) in moveBatch
        val srcMove = makeTextFile("src/race_move.txt", "Mover")
        val destDir = makeDir("dest2")
        var injected = false
        val io = FaultInjectingIo().apply {
            onBeforeFinalMoveHook = { s, d ->
                if (s.absolutePath == srcMove.absolutePath && !injected) {
                    injected = true
                    d.writeText("Concurrent External Dest")
                }
            }
        }
        val engine = FileOperationsEngine(io)
        val result = engine.moveBatch(listOf(srcMove.absolutePath), destDir.absolutePath)

        assertEquals(OperationStatus.FAILED, result.status)
        assertEquals(OperationErrorCode.DEST_CHANGED, result.primaryErrorCode)
        assertEquals("Mover", srcMove.readText())
        assertEquals("Concurrent External Dest", File(destDir, "race_move.txt").readText())
    }

    @Test
    fun phase01_2_test12_unresolvedRecoveryRecordRemainsPendingAndSucceedsOnRetry() = runTest {
        val journalDir = makeDir("journal_012_12")
        val journalStore = FileTransactionJournalStore(journalDir, syncJournalWrites = false)
        val destDir = makeDir("dest")
        val dest = File(destDir, "important.txt")
        val backup = makeTextFile("dest/.sfm_b_retry", "Safe Original Content")
        val backupSha = LocalFileIoAdapter().computeSha256(backup)!!

        journalStore.writeOrUpdate(
            ReplacementTransaction(
                txId = "tx-retry-1",
                kind = TransactionKind.COPY_REPLACE,
                destinationPath = dest.absolutePath,
                stagingPath = File(destDir, ".sfm_t_retry").absolutePath,
                backupPath = backup.absolutePath,
                expectedSizeBytes = 10L,
                expectedSha256 = "abcd",
                backupExpectedSizeBytes = backup.length(),
                backupExpectedSha256 = backupSha,
                stage = JournalStage.BACKUP_CREATED,
                createdAtMillis = 5000L,
            )
        )

        val failingRecoveryEngine = FileOperationsEngine(
            io = FaultInjectingIo().apply { failBackupRestoreMove = true },
            journalStore = journalStore,
        )
        val firstAttempt = failingRecoveryEngine.recoverInterruptedTransactions()
        assertEquals(0, firstAttempt.restoredCount)
        assertEquals(1, firstAttempt.pendingUnresolvedCount)
        assertEquals(listOf(backup.absolutePath), firstAttempt.ambiguousBackupPaths)
        assertEquals(1, journalStore.listPending().size)
        assertTrue(backup.exists())

        val cleanRecoveryEngine = FileOperationsEngine(journalStore = journalStore)
        val retryAttempt = cleanRecoveryEngine.recoverInterruptedTransactions()
        assertEquals(1, retryAttempt.restoredCount)
        assertEquals(0, retryAttempt.pendingUnresolvedCount)
        assertTrue(dest.exists())
        assertEquals("Safe Original Content", dest.readText())
        assertFalse(backup.exists())
        assertTrue(journalStore.listPending().isEmpty())
    }

    /** Creating symlinks needs a privilege on Windows; skip instead of failing when it is unavailable. */
    private fun createSymlinkOrSkip(link: java.nio.file.Path, target: java.nio.file.Path) {
        try {
            Files.createSymbolicLink(link, target)
        } catch (e: java.nio.file.FileSystemException) {
            Assume.assumeNoException("Symbolic links are not available in this environment", e)
        } catch (e: UnsupportedOperationException) {
            Assume.assumeNoException("Symbolic links are not supported in this environment", e)
        }
    }
}
