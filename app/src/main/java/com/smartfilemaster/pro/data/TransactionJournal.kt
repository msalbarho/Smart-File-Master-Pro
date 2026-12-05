package com.smartfilemaster.pro.data

import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.model.CorruptedJournalRecord
import com.smartfilemaster.pro.model.JournalLoadResult
import com.smartfilemaster.pro.model.JournalStage
import com.smartfilemaster.pro.model.ReplacementTransaction
import com.smartfilemaster.pro.model.TransactionKind
import com.smartfilemaster.pro.util.AppLanguage
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties

/**
 * Persistent local transaction journal for crash-safe destination replacement.
 * Uses staging + sync + atomic replace (preserving the previous valid record in .bak
 * whenever an in-place atomic rename is unavailable) and verifies record checksums.
 */
interface TransactionJournalStore {
    fun writeOrUpdate(tx: ReplacementTransaction)
    fun remove(txId: String): Boolean
    fun loadPending(): JournalLoadResult
    fun listPending(): List<ReplacementTransaction> = loadPending().transactions
}

class FileTransactionJournalStore(
    private val journalDir: File,
    private val syncJournalWrites: Boolean = true,
    private val onBeforeCommitReplace: ((primaryFile: File, newFile: File) -> Unit)? = null,
    private val messageContext: Context? = null,
) : TransactionJournalStore {
    private fun message(@StringRes id: Int, fallback: String): String =
        messageContext?.let { AppLanguage.localizedContext(it).getString(id) } ?: fallback

    override fun writeOrUpdate(tx: ReplacementTransaction) {
        if (!journalDir.exists() && !journalDir.mkdirs()) {
            throw IOException("Failed to create journal directory: ${journalDir.absolutePath}")
        }

        val payloadDigest = computeRecordChecksum(tx)
        val props = Properties().apply {
            setProperty("txId", tx.txId)
            setProperty("kind", tx.kind.name)
            setProperty("sourcePath", tx.sourcePath)
            setProperty("destinationPath", tx.destinationPath)
            setProperty("stagingPath", tx.stagingPath)
            setProperty("backupPath", tx.backupPath)
            setProperty("expectedSizeBytes", tx.expectedSizeBytes.toString())
            setProperty("expectedSha256", tx.expectedSha256 ?: "")
            setProperty("hasExpectedSha256", (tx.expectedSha256 != null).toString())
            setProperty("backupExpectedSizeBytes", tx.backupExpectedSizeBytes.toString())
            setProperty("backupExpectedSha256", tx.backupExpectedSha256 ?: "")
            setProperty("hasBackupExpectedSha256", (tx.backupExpectedSha256 != null).toString())
            setProperty("stage", tx.stage.name)
            setProperty("createdAtMillis", tx.createdAtMillis.toString())
            setProperty("recordSha256", payloadDigest)
        }

        val primaryFile = File(journalDir, "${tx.txId}$EXT_PRIMARY")
        val newFile = File(journalDir, "${tx.txId}$EXT_NEW")
        val backupFile = File(journalDir, "${tx.txId}$EXT_BACKUP")

        val fos = FileOutputStream(newFile)
        var writeErr: Throwable? = null
        try {
            val writer = OutputStreamWriter(fos, Charsets.UTF_8)
            props.store(writer, null)
            writer.flush()
            fos.flush()
            if (syncJournalWrites) {
                fos.fd.sync()
            }
        } catch (t: Throwable) {
            writeErr = t
        } finally {
            try {
                fos.close()
            } catch (closeErr: Throwable) {
                if (writeErr == null) writeErr = closeErr else writeErr.addSuppressed(closeErr)
            }
        }
        if (writeErr != null) {
            newFile.delete()
            throw writeErr
        }

        onBeforeCommitReplace?.invoke(primaryFile, newFile)

        // Never delete primaryFile prior to committing replacement.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O || Build.VERSION.SDK_INT == 0) {
            try {
                Files.move(
                    newFile.toPath(),
                    primaryFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
                if (backupFile.exists()) {
                    backupFile.delete()
                }
                return
            } catch (_: UnsupportedOperationException) {
                // Fall through to backup-and-rename below
            } catch (e: IOException) {
                if (!primaryFile.exists()) {
                    newFile.delete()
                    throw e
                }
                // Fall through to backup-and-rename if atomic replace unsupported on underlying FS
            }
        }

        // Fallback (API 24-25 or FS rejecting atomic replace): preserve primaryFile in backupFile
        if (primaryFile.exists()) {
            if (backupFile.exists()) {
                // Keep existing backup if primaryFile is corrupt; otherwise replace stale backup
                val existingPrimaryValid = readAndValidate(primaryFile).isSuccess
                if (existingPrimaryValid && !backupFile.delete()) {
                    newFile.delete()
                    throw IOException("Failed to rotate stale journal backup for ${tx.txId}")
                }
            }
            if (!backupFile.exists() && !primaryFile.renameTo(backupFile)) {
                newFile.delete()
                throw IOException("Failed to preserve previous journal record for ${tx.txId}")
            }
        }

        if (!newFile.renameTo(primaryFile)) {
            if (backupFile.exists() && !primaryFile.exists()) {
                backupFile.renameTo(primaryFile)
            }
            newFile.delete()
            throw IOException("Failed to commit transaction journal ${tx.txId}")
        }

        if (backupFile.exists() && readAndValidate(primaryFile).isSuccess) {
            backupFile.delete()
        }
    }

    override fun remove(txId: String): Boolean {
        val targets = listOf(
            File(journalDir, "$txId$EXT_PRIMARY"),
            File(journalDir, "$txId$EXT_BACKUP"),
            File(journalDir, "$txId$EXT_NEW"),
        )
        var allRemoved = true
        for (file in targets) {
            if (file.exists()) {
                if (!file.delete() || file.exists()) {
                    allRemoved = false
                }
            }
        }
        return allRemoved
    }

    override fun loadPending(): JournalLoadResult {
        if (!journalDir.exists() || !journalDir.isDirectory) return JournalLoadResult()
        val files = journalDir.listFiles() ?: return JournalLoadResult(
            corruptedRecords = listOf(
                CorruptedJournalRecord(
                    filePath = journalDir.absolutePath,
                    reason = message(R.string.journal_err_dir_unreadable, "تعذر قراءة مجلد سجلات المعاملات"),
                )
            )
        )

        val txIds = linkedSetOf<String>()
        for (file in files) {
            if (!file.isFile) continue
            val name = file.name
            when {
                name.endsWith(EXT_PRIMARY) -> txIds.add(name.removeSuffix(EXT_PRIMARY))
                name.endsWith(EXT_BACKUP) -> txIds.add(name.removeSuffix(EXT_BACKUP))
                name.endsWith(EXT_NEW) -> txIds.add(name.removeSuffix(EXT_NEW))
            }
        }

        val transactions = mutableListOf<ReplacementTransaction>()
        val corrupted = mutableListOf<CorruptedJournalRecord>()

        for (txId in txIds) {
            val primaryFile = File(journalDir, "$txId$EXT_PRIMARY")
            val backupFile = File(journalDir, "$txId$EXT_BACKUP")
            val newFile = File(journalDir, "$txId$EXT_NEW")

            val primaryResult = if (primaryFile.exists()) readAndValidate(primaryFile) else null
            if (primaryResult != null && primaryResult.isSuccess) {
                transactions.add(primaryResult.getOrThrow())
                if (backupFile.exists()) backupFile.delete()
                if (newFile.exists()) newFile.delete()
                continue
            }

            // Primary missing or corrupted — attempt recovery from .bak
            val backupResult = if (backupFile.exists()) readAndValidate(backupFile) else null
            if (backupResult != null && backupResult.isSuccess) {
                val recoveredTx = backupResult.getOrThrow()
                if (primaryFile.exists()) {
                    primaryFile.delete()
                }
                if (backupFile.renameTo(primaryFile) || primaryFile.exists()) {
                    if (newFile.exists()) newFile.delete()
                    transactions.add(recoveredTx)
                    continue
                } else {
                    // Couldn't rename .bak -> .journal, still surface the valid recovered transaction!
                    transactions.add(recoveredTx)
                    continue
                }
            }

            // Neither primary nor backup yielded a valid record — preserve files and report explicitly!
            val badFile = when {
                primaryFile.exists() -> primaryFile
                backupFile.exists() -> backupFile
                else -> newFile
            }
            val errMsg = primaryResult?.exceptionOrNull()?.message
                ?: backupResult?.exceptionOrNull()?.message
                ?: message(R.string.journal_err_corrupt_record, "سجل معاملة غير مكتمل أو تالف")
            corrupted.add(CorruptedJournalRecord(filePath = badFile.absolutePath, reason = errMsg))
        }

        return JournalLoadResult(
            transactions = transactions.sortedBy { it.createdAtMillis },
            corruptedRecords = corrupted,
        )
    }

    private fun readAndValidate(file: File): Result<ReplacementTransaction> = runCatching {
        val props = Properties()
        FileInputStream(file).use { fis ->
            InputStreamReader(fis, Charsets.UTF_8).use { reader ->
                props.load(reader)
            }
        }

        val txId = props.getProperty("txId")?.takeIf { it.isNotBlank() }
            ?: throw IOException("Missing txId in ${file.name}")
        val destinationPath = props.getProperty("destinationPath")?.takeIf { it.isNotBlank() }
            ?: throw IOException("Missing destinationPath in ${file.name}")
        val backupPath = props.getProperty("backupPath")?.takeIf { it.isNotBlank() }
            ?: throw IOException("Missing backupPath in ${file.name}")
        val stageName = props.getProperty("stage")
            ?: throw IOException("Missing stage in ${file.name}")
        val stage = JournalStage.valueOf(stageName)

        val kindName = props.getProperty("kind") ?: TransactionKind.COPY_REPLACE.name
        val kind = TransactionKind.valueOf(kindName)
        val sourcePath = props.getProperty("sourcePath") ?: ""
        val stagingPath = props.getProperty("stagingPath") ?: ""
        val expectedSize = props.getProperty("expectedSizeBytes")?.toLongOrNull()
            ?: throw IOException("Invalid expectedSizeBytes in ${file.name}")
        val hasSha = props.getProperty("hasExpectedSha256")?.toBooleanStrictOrNull() ?: false
        val expectedSha = props.getProperty("expectedSha256")?.takeIf { hasSha && it.isNotEmpty() }
        val backupExpectedSize = props.getProperty("backupExpectedSizeBytes")?.toLongOrNull() ?: -1L
        val hasBackupSha = props.getProperty("hasBackupExpectedSha256")?.toBooleanStrictOrNull() ?: false
        val backupExpectedSha = props.getProperty("backupExpectedSha256")?.takeIf { hasBackupSha && it.isNotEmpty() }
        val createdAtMillis = props.getProperty("createdAtMillis")?.toLongOrNull()
            ?: throw IOException("Invalid createdAtMillis in ${file.name}")

        val tx = ReplacementTransaction(
            txId = txId,
            kind = kind,
            sourcePath = sourcePath,
            destinationPath = destinationPath,
            stagingPath = stagingPath,
            backupPath = backupPath,
            expectedSizeBytes = expectedSize,
            expectedSha256 = expectedSha,
            backupExpectedSizeBytes = backupExpectedSize,
            backupExpectedSha256 = backupExpectedSha,
            stage = stage,
            createdAtMillis = createdAtMillis,
        )

        val storedChecksum = props.getProperty("recordSha256")?.takeIf { it.isNotBlank() }
            ?: throw IOException("Missing record checksum in ${file.name}")
        val actualChecksum = computeRecordChecksum(tx)
        if (storedChecksum != actualChecksum) {
            throw IOException("Checksum mismatch in journal record ${file.name}")
        }
        tx
    }

    private fun computeRecordChecksum(tx: ReplacementTransaction): String {
        val canonical = listOf(
            tx.txId,
            tx.kind.name,
            tx.sourcePath,
            tx.destinationPath,
            tx.stagingPath,
            tx.backupPath,
            tx.expectedSizeBytes.toString(),
            tx.expectedSha256.orEmpty(),
            tx.backupExpectedSizeBytes.toString(),
            tx.backupExpectedSha256.orEmpty(),
            tx.stage.name,
            tx.createdAtMillis.toString(),
        ).joinToString("\u0000")
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val EXT_PRIMARY = ".journal"
        private const val EXT_BACKUP = ".journal.bak"
        private const val EXT_NEW = ".journal.new"
    }
}
