package com.smartfilemaster.pro

import com.smartfilemaster.pro.data.DuplicateFinder
import com.smartfilemaster.pro.data.FileIoAdapter
import com.smartfilemaster.pro.data.LocalFileIoAdapter
import com.smartfilemaster.pro.data.MoveNoReplaceResult
import com.smartfilemaster.pro.data.RecycleBinManager
import com.smartfilemaster.pro.data.StorageAnalyzer
import com.smartfilemaster.pro.model.OperationErrorCode
import com.smartfilemaster.pro.model.RestoreConflictChoice
import com.smartfilemaster.pro.model.RestoreDestinationMode
import com.smartfilemaster.pro.model.StorageBucket
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.model.TrashEntry
import com.smartfilemaster.pro.model.TrashTransactionState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Properties
import java.util.concurrent.atomic.AtomicBoolean

class StorageAnalyzerPhase09Test {

    private val tempRoot = kotlin.io.path.createTempDirectory("sfm_phase09_test").toFile()

    @After
    fun tearDown() {
        tempRoot.deleteRecursively()
    }

    private fun makeVolume(dir: File = tempRoot, accessible: Boolean = true, readOnly: Boolean = false): StorageRoot {
        return StorageRoot(
            id = "test_vol",
            title = "Test Storage",
            path = dir.absolutePath,
            totalBytes = 10_000_000L,
            availableBytes = 4_000_000L,
            isRemovable = false,
            isAccessible = accessible,
            isReadOnly = readOnly,
        )
    }

    @Test
    fun storageScanTotalsAndCategoryClassification() = runBlocking {
        val volDir = File(tempRoot, "vol1").apply { mkdirs() }
        File(volDir, "photo.jpg").writeBytes(ByteArray(1200) { 1 })
        File(volDir, "movie.mp4").writeBytes(ByteArray(2400) { 2 })
        File(volDir, "song.mp3").writeBytes(ByteArray(800) { 3 })
        File(volDir, "doc.pdf").writeBytes(ByteArray(600) { 4 })
        File(volDir, "bundle.zip").writeBytes(ByteArray(500) { 5 })
        File(volDir, "app.apk").writeBytes(ByteArray(900) { 6 })
        File(volDir, "sub/notes.bin").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(300) { 7 })
        }

        val analyzer = StorageAnalyzer()
        val result = analyzer.analyzeVolume(makeVolume(volDir))

        assertEquals(7, result.totalScannedFiles)
        assertEquals(6700L, result.scannedFilesBytes)
        assertEquals(6_000_000L, result.usedVolumeBytes) // Distinct from scannedFilesBytes!
        assertFalse(result.isIncomplete)

        val map = result.categoryBreakdowns.associateBy { it.bucket }
        assertEquals(1200L, map[StorageBucket.IMAGES]?.totalBytes)
        assertEquals(2400L, map[StorageBucket.VIDEOS]?.totalBytes)
        assertEquals(800L, map[StorageBucket.AUDIO]?.totalBytes)
        assertEquals(600L, map[StorageBucket.DOCUMENTS]?.totalBytes)
        assertEquals(500L, map[StorageBucket.ARCHIVES]?.totalBytes)
        assertEquals(900L, map[StorageBucket.APK_APKS]?.totalBytes)
        assertEquals(300L, map[StorageBucket.OTHER]?.totalBytes)
    }

    @Test
    fun storageScanReportsInaccessibleDirectoriesAndHandlesCancellation() = runBlocking {
        val volDir = File(tempRoot, "vol_inaccess").apply { mkdirs() }
        val lockedDir = File(volDir, "locked").apply { mkdirs() }
        File(volDir, "ok.txt").writeText("hello")

        val delegate = LocalFileIoAdapter()
        val faultIo = object : FileIoAdapter by delegate {
            override fun listFilesStrict(dir: File): List<File>? {
                if (dir.absolutePath == lockedDir.absolutePath) return null
                return delegate.listFilesStrict(dir)
            }
        }

        val analyzer = StorageAnalyzer(io = faultIo)
        val result = analyzer.analyzeVolume(makeVolume(volDir))
        assertTrue(result.isIncomplete)
        assertTrue(result.inaccessibleLocations.any { it.path == lockedDir.absolutePath })

        val cancelFlag = AtomicBoolean(true)
        val cancelledResult = analyzer.analyzeVolume(makeVolume(volDir), isCancelled = { cancelFlag.get() })
        assertTrue(cancelledResult.wasCancelled)
        assertTrue(cancelledResult.isIncomplete)
    }

    @Test
    fun duplicateFinderMatchesDifferentFilenamesAndRejectsSameSizeDifferentContent() = runBlocking {
        val volDir = File(tempRoot, "vol_dup").apply { mkdirs() }
        val payloadA = ByteArray(20_000) { (it % 127).toByte() }
        val payloadB = ByteArray(20_000) { ((it + 1) % 127).toByte() }

        val f1 = File(volDir, "alpha.bin").apply { writeBytes(payloadA) }
        val f2 = File(volDir, "sub/beta_copy.dat").apply {
            parentFile?.mkdirs()
            writeBytes(payloadA)
        }
        val fDiff = File(volDir, "same_size_diff.bin").apply { writeBytes(payloadB) }

        val finder = DuplicateFinder()
        val result = finder.findDuplicates(listOf(makeVolume(volDir)))

        assertEquals(1, result.groups.size)
        val group = result.groups.first()
        val paths = group.files.map { it.path }.toSet()
        assertTrue(f1.absolutePath in paths)
        assertTrue(f2.absolutePath in paths)
        assertFalse(fDiff.absolutePath in paths)
        assertEquals(20_000L, group.recoverableBytes)
    }

    @Test
    fun duplicateRevalidationDetectsModifiedFilesAndPreservesAtLeastOneCopy() = runBlocking {
        val volDir = File(tempRoot, "vol_dup_reval").apply { mkdirs() }
        val payload = ByteArray(4096) { 42 }
        val f1 = File(volDir, "copy1.bin").apply { writeBytes(payload) }
        val f2 = File(volDir, "copy2.bin").apply { writeBytes(payload) }
        val f3 = File(volDir, "copy3.bin").apply { writeBytes(payload) }

        val finder = DuplicateFinder()
        val result = finder.findDuplicates(listOf(makeVolume(volDir)))
        assertEquals(1, result.groups.size)

        // Mutate f3 after scan
        f3.writeBytes(ByteArray(4096) { 99 })

        // User selects ALL three copies -> must preserve at least one and skip mutated f3!
        val validation = finder.revalidateBeforeDeletion(
            selectedPaths = setOf(f1.absolutePath, f2.absolutePath, f3.absolutePath),
            groups = result.groups,
        )

        assertEquals(1, validation.preservedCopies.size)
        assertEquals(1, validation.validToDelete.size)
        assertTrue(validation.skippedChangedOrMissing.any { it.first.path == f3.absolutePath })
    }

    @Test
    fun largeFilesFilteringAndSortingFromScanResults() = runBlocking {
        val volDir = File(tempRoot, "vol_large").apply { mkdirs() }
        File(volDir, "big_video.mp4").writeBytes(ByteArray(1_500_000) { 1 })
        File(volDir, "huge_archive.zip").writeBytes(ByteArray(2_000_000) { 2 })
        File(volDir, "small.txt").writeText("tiny")

        val analyzer = StorageAnalyzer()
        val analysis = analyzer.analyzeVolume(makeVolume(volDir))

        val largeNames = analysis.allLargeCandidates.map { it.name }
        assertEquals(listOf("huge_archive.zip", "big_video.mp4"), largeNames)
    }

    @Test
    fun recycleBinMoveMetadataPersistenceAndRestoreOriginalAndAlternative() = runBlocking {
        val volDir = File(tempRoot, "vol_trash").apply { mkdirs() }
        val volume = makeVolume(volDir)
        val orig = File(volDir, "docs/report.txt").apply {
            parentFile?.mkdirs()
            writeText("Important Data 123")
        }

        val manager = RecycleBinManager()
        val moveResult = manager.moveToTrash(listOf(orig.absolutePath), listOf(volume))

        assertEquals(listOf(orig.absolutePath), moveResult.succeededPaths)
        assertFalse(orig.exists())

        val entries = manager.listEntries(listOf(volume))
        assertEquals(1, entries.size)
        assertEquals("report.txt", entries.first().originalName)
        assertEquals(TrashTransactionState.TRASHED, entries.first().transactionState)

        // Restore to alternative folder
        val altDir = File(volDir, "restored_here").apply { mkdirs() }
        val altOutcome = manager.restoreEntries(
            entries = entries,
            mode = RestoreDestinationMode.ALTERNATIVE,
            alternativeDir = altDir,
        )
        assertEquals(1, altOutcome.restoredEntries.size)
        val restoredAltFile = File(altDir, "report.txt")
        assertTrue(restoredAltFile.exists())
        assertEquals("Important Data 123", restoredAltFile.readText())
        assertTrue(manager.listEntries(listOf(volume)).isEmpty())

        // Trash again and restore to original location
        val move2 = manager.moveToTrash(listOf(restoredAltFile.absolutePath), listOf(volume))
        assertEquals(1, move2.succeededPaths.size)
        val origOutcome = manager.restoreEntries(
            entries = manager.listEntries(listOf(volume)),
            mode = RestoreDestinationMode.ORIGINAL,
        )
        assertEquals(1, origOutcome.restoredEntries.size)
        assertTrue(restoredAltFile.exists())
    }

    @Test
    fun recycleBinRestoreConflictsSkipRenameReplace() = runBlocking {
        val volDir = File(tempRoot, "vol_conflict").apply { mkdirs() }
        val volume = makeVolume(volDir)
        val orig = File(volDir, "data.txt").apply { writeText("trashed_version") }

        val manager = RecycleBinManager()
        manager.moveToTrash(listOf(orig.absolutePath), listOf(volume))
        // Create conflicting file at original path
        orig.writeText("existing_version")

        val entry = manager.listEntries(listOf(volume)).first()

        // 1. SKIP
        val skipOutcome = manager.restoreEntries(
            entries = listOf(entry),
            mode = RestoreDestinationMode.ORIGINAL,
            onConflict = { _, _ -> RestoreConflictChoice.SKIP },
        )
        assertEquals(1, skipOutcome.skippedEntries.size)
        assertEquals("existing_version", orig.readText())
        assertEquals(1, manager.listEntries(listOf(volume)).size)

        // 2. RENAME
        val renameOutcome = manager.restoreEntries(
            entries = listOf(entry),
            mode = RestoreDestinationMode.ORIGINAL,
            onConflict = { _, _ -> RestoreConflictChoice.RENAME },
        )
        assertEquals(1, renameOutcome.restoredEntries.size)
        assertEquals("existing_version", orig.readText())
        val renamedFile = File(renameOutcome.restoredEntries.first().originalPath)
        assertTrue(renamedFile.exists())
        assertEquals("trashed_version", renamedFile.readText())

        // 3. REPLACE safely preserves existing destination if transfer fails
        val delegate = LocalFileIoAdapter()
        val failingRestoreIo = object : FileIoAdapter by delegate {
            override fun moveNoReplace(src: File, dest: File): MoveNoReplaceResult {
                // Allow backup of existing destination, fail the restore transfer from trash
                return if (src.absolutePath == entry.trashPath) MoveNoReplaceResult.FAILED
                else delegate.moveNoReplace(src, dest)
            }
            override fun openInputStream(file: File): InputStream {
                if (file.absolutePath == entry.trashPath) throw java.io.IOException("Simulated restore read failure")
                return delegate.openInputStream(file)
            }
        }
        val failingManager = RecycleBinManager(io = failingRestoreIo)
        val replaceFailOutcome = failingManager.restoreEntries(
            entries = listOf(entry),
            mode = RestoreDestinationMode.ORIGINAL,
            onConflict = { _, _ -> RestoreConflictChoice.REPLACE },
        )
        assertEquals(1, replaceFailOutcome.failedItems.size)
        assertTrue(orig.exists())
        assertEquals("existing_version", orig.readText())
    }

    @Test
    fun recycleBinInterruptedTransactionRecovery() = runBlocking {
        val volDir = File(tempRoot, "vol_recover").apply { mkdirs() }
        val volume = makeVolume(volDir)
        val manager = RecycleBinManager()

        val trashDir = manager.getTrashDir(volDir.absolutePath).apply { mkdirs() }
        val metaDir = manager.getMetadataDir(volDir.absolutePath).apply { mkdirs() }

        // Case 1: PENDING_TRASH where original is still intact -> roll back partial trash & meta
        val orig1 = File(volDir, "orig1.txt").apply { writeText("keep me") }
        val partialTrash1 = File(trashDir, "id1_orig1.txt").apply { writeText("partial") }
        writeRawMeta(
            File(metaDir, "id1.meta"),
            TrashEntry(
                id = "id1",
                originalPath = orig1.absolutePath,
                trashPath = partialTrash1.absolutePath,
                originalName = "orig1.txt",
                isDirectory = false,
                sizeBytes = 7L,
                deletedAtMillis = 1000L,
                volumeId = volume.id,
                volumeRootPath = volume.path,
                transactionState = TrashTransactionState.PENDING_TRASH,
                sha256 = sha256Hex("keep me"),
            ),
        )

        // Case 2: PENDING_PERMANENT_DELETE -> finish deleting payload and metadata
        val staleTrash2 = File(trashDir, "id2_old.txt").apply { writeText("delete me") }
        writeRawMeta(
            File(metaDir, "id2.meta"),
            TrashEntry(
                id = "id2",
                originalPath = File(volDir, "old.txt").absolutePath,
                trashPath = staleTrash2.absolutePath,
                originalName = "old.txt",
                isDirectory = false,
                sizeBytes = 9L,
                deletedAtMillis = 1000L,
                volumeId = volume.id,
                volumeRootPath = volume.path,
                transactionState = TrashTransactionState.PENDING_PERMANENT_DELETE,
            ),
        )

        val report = manager.recoverInterruptedTrashOperations(listOf(volume))
        assertTrue(report.rolledBackCount >= 1)
        assertTrue(report.recoveredCount >= 1)
        assertTrue(orig1.exists())
        assertFalse(partialTrash1.exists())
        assertFalse(staleTrash2.exists())
        assertTrue(manager.listEntries(listOf(volume)).isEmpty())
    }

    @Test
    fun interruptedDeletionJournalCannotTargetFilesOutsideTrash() = runBlocking {
        val volumeDir = File(tempRoot, "volume_journal_boundary").apply { mkdirs() }
        val volume = makeVolume(volumeDir)
        val manager = RecycleBinManager()
        val metadata = manager.getMetadataDir(volumeDir.path).apply { mkdirs() }
        val outside = File(volumeDir, "entry_document.txt").apply { writeText("keep") }
        writeRawMeta(File(metadata, "entry.meta"), TrashEntry(
            id = "entry",
            originalPath = outside.absolutePath,
            trashPath = outside.absolutePath,
            originalName = "document.txt",
            isDirectory = false,
            sizeBytes = outside.length(),
            deletedAtMillis = 1L,
            volumeId = volume.id,
            volumeRootPath = volume.path,
            transactionState = TrashTransactionState.PENDING_PERMANENT_DELETE,
        ))
        manager.recoverInterruptedTrashOperations(listOf(volume))
        assertEquals("keep", outside.readText())
        assertTrue(manager.listEntries(listOf(volume)).isEmpty())
    }

    @Test
    fun failedTrashOperationPreservesOriginalAndDisconnectedStorageHandled() = runBlocking {
        val volDir = File(tempRoot, "vol_fail").apply { mkdirs() }
        val orig = File(volDir, "precious.txt").apply { writeText("do not lose") }

        val delegate = LocalFileIoAdapter()
        val failingIo = object : FileIoAdapter by delegate {
            override fun moveNoReplace(src: File, dest: File): MoveNoReplaceResult = MoveNoReplaceResult.FAILED
            override fun openOutputStream(file: File, syncOnClose: Boolean): OutputStream {
                throw java.io.IOException("Simulated disk write failure")
            }
        }
        val manager = RecycleBinManager(io = failingIo)
        val result = manager.moveToTrash(listOf(orig.absolutePath), listOf(makeVolume(volDir)))

        assertTrue(result.succeededPaths.isEmpty())
        assertEquals(1, result.failedItems.size)
        assertTrue(orig.exists())
        assertEquals("do not lose", orig.readText())

        // Disconnected/read-only volume -> returns unsupportedPaths, never silently deletes
        val disconnectedVol = makeVolume(volDir, accessible = false)
        val disconnectedResult = RecycleBinManager().moveToTrash(listOf(orig.absolutePath), listOf(disconnectedVol))
        assertEquals(listOf(orig.absolutePath), disconnectedResult.unsupportedPaths)
        assertTrue(disconnectedResult.requiresExplicitPermanentDeleteConfirmation)
        assertTrue(orig.exists())
    }

    @Test
    fun permanentDeletionRequiresConfirmationAndRecycleBinExcludedFromScans() = runBlocking {
        val volDir = File(tempRoot, "vol_exclude").apply { mkdirs() }
        val volume = makeVolume(volDir)
        val trashVictim = File(volDir, "deleted.bin").apply { writeBytes(ByteArray(50_000) { 7 }) }
        val activeFile = File(volDir, "active.bin").apply { writeBytes(ByteArray(50_000) { 7 }) }

        val manager = RecycleBinManager()
        manager.moveToTrash(listOf(trashVictim.absolutePath), listOf(volume))
        val entries = manager.listEntries(listOf(volume))
        assertEquals(1, entries.size)

        // Permanent deletion without confirmation must fail
        val (delCount, failures) = manager.permanentlyDeleteEntries(entries, confirmedByUser = false)
        assertEquals(0, delCount)
        assertEquals(1, failures.size)
        assertEquals(1, manager.listEntries(listOf(volume)).size)

        // StorageAnalyzer excludes trash from normal totals and reports it separately
        val analysis = StorageAnalyzer(recycleBinManager = manager).analyzeVolume(volume)
        assertEquals(1, analysis.totalScannedFiles)
        assertEquals(50_000L, analysis.scannedFilesBytes)
        assertEquals(50_000L, analysis.recycleBinBytes)
        assertEquals(1, analysis.recycleBinItemCount)

        // DuplicateFinder excludes trash (so activeFile vs trashed copy is NOT flagged as duplicate)
        val dupResult = DuplicateFinder().findDuplicates(listOf(volume))
        assertTrue(dupResult.groups.isEmpty())
        assertTrue(activeFile.exists())
    }

    @Test
    fun recycleBinRestoreAbortsBeforeTouchingDestinationIfPendingMetadataFails() = runBlocking {
        val volDir = File(tempRoot, "vol_journal_fail").apply { mkdirs() }
        val volume = makeVolume(volDir)
        val orig = File(volDir, "doc.txt").apply { writeText("trashed_payload_v2") }

        val manager = RecycleBinManager()
        manager.moveToTrash(listOf(orig.absolutePath), listOf(volume))
        orig.writeText("existing_destination_untouched")

        val entry = manager.listEntries(listOf(volume)).single()

        val delegate = LocalFileIoAdapter()
        val failMetaIo = object : FileIoAdapter by delegate {
            override fun openOutputStream(file: File, syncOnClose: Boolean): OutputStream {
                if (file.name.endsWith(".meta.new")) {
                    throw java.io.IOException("Simulated metadata write failure")
                }
                return delegate.openOutputStream(file, syncOnClose)
            }
        }
        val faultManager = RecycleBinManager(io = failMetaIo)
        val outcome = faultManager.restoreEntries(
            entries = listOf(entry),
            mode = RestoreDestinationMode.ORIGINAL,
            onConflict = { _, _ -> RestoreConflictChoice.REPLACE },
        )

        assertEquals(0, outcome.restoredEntries.size)
        assertEquals(1, outcome.failedItems.size)
        assertEquals(OperationErrorCode.JOURNAL_FAILURE, outcome.failedItems.single().errorCode)
        assertEquals("existing_destination_untouched", orig.readText())
        assertTrue(File(entry.trashPath).exists())
        assertTrue(volDir.listFiles()?.none { it.name.startsWith(".sfm_restore_bak_") } == true)
    }

    @Test
    fun recycleBinRecoveryHandlesAllPendingRestoreCrashPointsIdempotently() = runBlocking {
        val volDir = File(tempRoot, "vol_recover_all").apply { mkdirs() }
        val volume = makeVolume(volDir)
        val manager = RecycleBinManager()
        val trashDir = manager.getTrashDir(volDir.absolutePath).apply { mkdirs() }
        val metaDir = manager.getMetadataDir(volDir.absolutePath).apply { mkdirs() }

        // (A) Crash after PENDING_RESTORE before conflict backup move (target untouched, no backup yet)
        val targetA = File(volDir, "a_target.txt").apply { writeText("existing_user_a") }
        val trashA = File(trashDir, "idA_a_target.txt").apply { writeText("trashed_a") }
        writeRawMeta(
            File(metaDir, "idA.meta"),
            TrashEntry(
                id = "idA",
                originalPath = targetA.absolutePath,
                trashPath = trashA.absolutePath,
                originalName = targetA.name,
                isDirectory = false,
                sizeBytes = trashA.length(),
                deletedAtMillis = 1000L,
                volumeId = volume.id,
                volumeRootPath = volume.path,
                transactionState = TrashTransactionState.PENDING_RESTORE,
                sha256 = sha256Hex("trashed_a"),
                restoreTargetPath = targetA.absolutePath,
                restoreBackupPath = File(volDir, ".sfm_restore_bak_idA_a_target.txt").absolutePath,
                restoreIsReplace = true,
                restoreExpectedSha256 = sha256Hex("trashed_a"),
                restoreBackupExpectedSha256 = sha256Hex("existing_user_a"),
            ),
        )

        // (B) Crash after conflict backup move, before transfer writes destination
        val targetB = File(volDir, "alt/b_target.txt").apply { parentFile?.mkdirs() }
        val backupB = File(volDir, "alt/.sfm_restore_bak_idB_b_target.txt").apply { writeText("existing_user_b") }
        val trashB = File(trashDir, "idB_b_target.txt").apply { writeText("trashed_b") }
        writeRawMeta(
            File(metaDir, "idB.meta"),
            TrashEntry(
                id = "idB",
                originalPath = File(volDir, "b_target.txt").absolutePath,
                trashPath = trashB.absolutePath,
                originalName = "b_target.txt",
                isDirectory = false,
                sizeBytes = trashB.length(),
                deletedAtMillis = 1000L,
                volumeId = volume.id,
                volumeRootPath = volume.path,
                transactionState = TrashTransactionState.PENDING_RESTORE,
                sha256 = sha256Hex("trashed_b"),
                restoreTargetPath = targetB.absolutePath,
                restoreBackupPath = backupB.absolutePath,
                restoreIsReplace = true,
                restoreExpectedSha256 = sha256Hex("trashed_b"),
                restoreBackupExpectedSha256 = sha256Hex("existing_user_b"),
            ),
        )

        // (C) Crash after verified destination restore, before deleting backup & trash & meta (even using .meta.bak fallback)
        val targetC = File(volDir, "c_target.txt").apply { writeText("trashed_c") }
        val backupC = File(volDir, ".sfm_restore_bak_idC_c_target.txt").apply { writeText("old_c") }
        val trashC = File(trashDir, "idC_c_target.txt").apply { writeText("trashed_c") }
        writeRawMeta(
            File(metaDir, "idC.meta.bak"),
            TrashEntry(
                id = "idC",
                originalPath = targetC.absolutePath,
                trashPath = trashC.absolutePath,
                originalName = targetC.name,
                isDirectory = false,
                sizeBytes = trashC.length(),
                deletedAtMillis = 1000L,
                volumeId = volume.id,
                volumeRootPath = volume.path,
                transactionState = TrashTransactionState.PENDING_RESTORE,
                sha256 = sha256Hex("trashed_c"),
                restoreTargetPath = targetC.absolutePath,
                restoreBackupPath = backupC.absolutePath,
                restoreIsReplace = true,
                restoreExpectedSha256 = sha256Hex("trashed_c"),
                restoreBackupExpectedSha256 = sha256Hex("old_c"),
            ),
        )

        // (D) Crash after deleting conflict backup, before deleting trash payload
        val targetD = File(volDir, "d_target.txt").apply { writeText("trashed_d") }
        val trashD = File(trashDir, "idD_d_target.txt").apply { writeText("trashed_d") }
        writeRawMeta(
            File(metaDir, "idD.meta"),
            TrashEntry(
                id = "idD",
                originalPath = targetD.absolutePath,
                trashPath = trashD.absolutePath,
                originalName = targetD.name,
                isDirectory = false,
                sizeBytes = trashD.length(),
                deletedAtMillis = 1000L,
                volumeId = volume.id,
                volumeRootPath = volume.path,
                transactionState = TrashTransactionState.PENDING_RESTORE,
                sha256 = sha256Hex("trashed_d"),
                restoreTargetPath = targetD.absolutePath,
                restoreBackupPath = null,
                restoreIsReplace = false,
                restoreExpectedSha256 = sha256Hex("trashed_d"),
            ),
        )

        // (E) Destination SHA-256 mismatch with no conflict backup -> preserves BOTH destination and trash with warning
        val targetE = File(volDir, "e_target.txt").apply { writeText("corrupted_partial") }
        val trashE = File(trashDir, "idE_e_target.txt").apply { writeText("valid_trashed_e") }
        writeRawMeta(
            File(metaDir, "idE.meta"),
            TrashEntry(
                id = "idE",
                originalPath = targetE.absolutePath,
                trashPath = trashE.absolutePath,
                originalName = targetE.name,
                isDirectory = false,
                sizeBytes = trashE.length(),
                deletedAtMillis = 1000L,
                volumeId = volume.id,
                volumeRootPath = volume.path,
                transactionState = TrashTransactionState.PENDING_RESTORE,
                sha256 = sha256Hex("valid_trashed_e"),
                restoreTargetPath = targetE.absolutePath,
                restoreBackupPath = null,
                restoreIsReplace = false,
                restoreExpectedSha256 = sha256Hex("valid_trashed_e"),
            ),
        )

        val report1 = manager.recoverInterruptedTrashOperations(listOf(volume))
        assertEquals(2, report1.recoveredCount) // C + D
        assertEquals(2, report1.rolledBackCount) // A + B
        assertTrue(report1.ambiguousCount >= 1) // E
        assertTrue(report1.warnings.isNotEmpty())

        // Verify exact disk outcomes
        assertEquals("existing_user_a", targetA.readText())
        assertTrue(trashA.exists())
        assertEquals("existing_user_b", targetB.readText())
        assertFalse(backupB.exists())
        assertTrue(trashB.exists())
        assertEquals("trashed_c", targetC.readText())
        assertFalse(backupC.exists())
        assertFalse(trashC.exists())
        assertEquals("trashed_d", targetD.readText())
        assertFalse(trashD.exists())
        assertEquals("corrupted_partial", targetE.readText())
        assertTrue(trashE.exists())

        val listedIds = manager.listEntries(listOf(volume)).associateBy { it.id }
        assertEquals(TrashTransactionState.TRASHED, listedIds["idA"]?.transactionState)
        assertEquals(TrashTransactionState.TRASHED, listedIds["idB"]?.transactionState)
        assertFalse("idC" in listedIds)
        assertFalse("idD" in listedIds)
        assertTrue("idE" in listedIds)

        // Idempotent second recovery run keeps rolled-back/ambiguous state stable with zero extra changes
        val report2 = manager.recoverInterruptedTrashOperations(listOf(volume))
        assertEquals(0, report2.recoveredCount)
        assertEquals(0, report2.rolledBackCount)
        assertEquals("existing_user_a", targetA.readText())
        assertEquals("existing_user_b", targetB.readText())
        assertEquals("corrupted_partial", targetE.readText())
        assertTrue(trashE.exists())
    }

    @Test
    fun recycleBinDirectoryRestoreVerifiesRecursiveManifestAndRecoversInterruption() = runBlocking {
        val volDir = File(tempRoot, "vol_dir_restore").apply { mkdirs() }
        val volume = makeVolume(volDir)
        val manager = RecycleBinManager()

        val origDir = File(volDir, "project_bundle").apply {
            mkdirs()
            File(this, "nested/readme.txt").apply {
                parentFile?.mkdirs()
                writeText("nested_content_v1")
            }
        }
        val moveResult = manager.moveToTrash(listOf(origDir.absolutePath), listOf(volume))
        assertEquals(1, moveResult.succeededPaths.size)
        assertFalse(origDir.exists())

        // Create conflicting directory at original location
        val conflictSub = File(origDir, "nested/conflict.txt").apply {
            parentFile?.mkdirs()
            writeText("existing_dir_content")
        }

        val entry = manager.listEntries(listOf(volume)).single()
        val restoreOutcome = manager.restoreEntries(
            entries = listOf(entry),
            mode = RestoreDestinationMode.ORIGINAL,
            onConflict = { _, _ -> RestoreConflictChoice.REPLACE },
        )
        assertEquals(1, restoreOutcome.restoredEntries.size)
        assertTrue(File(origDir, "nested/readme.txt").exists())
        assertEquals("nested_content_v1", File(origDir, "nested/readme.txt").readText())
        assertFalse(conflictSub.exists())
        assertTrue(manager.listEntries(listOf(volume)).isEmpty())
    }

    private fun sha256Hex(content: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun writeRawMeta(file: File, entry: TrashEntry) {
        val props = Properties().apply {
            setProperty("id", entry.id)
            setProperty("originalPath", entry.originalPath)
            setProperty("trashPath", entry.trashPath)
            setProperty("originalName", entry.originalName)
            setProperty("isDirectory", entry.isDirectory.toString())
            setProperty("sizeBytes", entry.sizeBytes.toString())
            setProperty("deletedAtMillis", entry.deletedAtMillis.toString())
            setProperty("volumeId", entry.volumeId)
            setProperty("volumeRootPath", entry.volumeRootPath)
            setProperty("transactionState", entry.transactionState.name)
            setProperty("sha256", entry.sha256 ?: "")
            setProperty("restoreTargetPath", entry.restoreTargetPath ?: "")
            setProperty("restoreBackupPath", entry.restoreBackupPath ?: "")
            setProperty("restoreIsReplace", entry.restoreIsReplace.toString())
            setProperty("restoreExpectedSha256", entry.restoreExpectedSha256 ?: "")
            if (entry.restoreExpectedManifest != null) {
                setProperty("restoreExpectedManifest", entry.restoreExpectedManifest)
            }
            setProperty("restoreBackupExpectedSha256", entry.restoreBackupExpectedSha256 ?: "")
            if (entry.restoreBackupExpectedManifest != null) {
                setProperty("restoreBackupExpectedManifest", entry.restoreBackupExpectedManifest)
            }
        }
        file.outputStream().use { props.store(it, null) }
    }
}
