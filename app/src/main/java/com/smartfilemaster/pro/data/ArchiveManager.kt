package com.smartfilemaster.pro.data

import android.content.Context
import androidx.annotation.StringRes
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.util.AppLanguage
import com.smartfilemaster.pro.model.OperationProgress
import com.github.junrar.Archive
import com.github.junrar.ArchiveOptions
import com.github.junrar.exception.RarException
import com.github.junrar.rarfile.FileHeader as RarHeader
import com.github.junrar.rarfile.HostSystem
import com.github.junrar.rarfile.rar5.Rar5HostOS
import com.github.junrar.volume.FileVolume
import com.smartfilemaster.pro.model.OperationType
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.FileHeader
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Metadata exposed to the archive browser. Entry names remain archive-relative and Unicode-safe. */
data class ArchiveEntry(
    val name: String,
    val sizeBytes: Long,
    val compressedSizeBytes: Long,
    val isDirectory: Boolean,
    val isEncrypted: Boolean = false,
)

data class ArchiveLimits(
    val maxEntries: Int = 20_000,
    val maxEntryBytes: Long = 512L * 1024 * 1024,
    val maxTotalBytes: Long = 1024L * 1024 * 1024,
    val maxCompressionRatio: Long = 200L,
)

class ArchiveCancelledException : Exception("Archive operation cancelled")

/**
 * Archive operations intentionally create files only beneath a private staging directory, reject
 * links and unsafe names, and publish to a fresh destination folder only after extraction succeeds.
 */
class ArchiveManager(
    private val limits: ArchiveLimits = ArchiveLimits(),
    private val io: FileIoAdapter = LocalFileIoAdapter(),
    private val messageContext: Context? = null,
) {
    private fun message(@StringRes id: Int, source: String, vararg args: Any): String =
        messageContext?.let { AppLanguage.localizedContext(it).getString(id, *args) } ?: source

    private fun normalizeName(rawName: String): String = normalizeEntryName(rawName, messageContext)

    private fun addChecked(current: Long, increment: Long, limit: Long): Long =
        checkedAdd(current, increment, limit, messageContext)

    fun listEntries(
        archivePath: String,
        password: String? = null,
        isCancelled: () -> Boolean = { false },
    ): List<ArchiveEntry> {
        checkCancelled(isCancelled)
        val archive = requireArchiveFile(archivePath)
        val result = when (formatOf(archive.name)) {
            Format.ZIP -> listZip(archive, isCancelled)
            Format.TAR -> listTar(archive, null, isCancelled)
            Format.TAR_GZIP -> listTar(archive, Compression.GZIP, isCancelled)
            Format.TAR_BZIP2 -> listTar(archive, Compression.BZIP2, isCancelled)
            Format.TAR_XZ -> listTar(archive, Compression.XZ, isCancelled)
            Format.SEVEN_Z -> listSevenZ(archive, password, isCancelled)
            Format.RAR -> openRar(archive, password).use { rar -> rarEntries(rar, isCancelled).map { it.second } }
            Format.UNSUPPORTED -> throw UnsupportedOperationException(message(R.string.archive_engine_unsupported_archive_format, "Unsupported archive format"))
        }
        validateEntrySet(result, archive.length(), formatOf(archive.name) in setOf(Format.TAR_GZIP, Format.TAR_BZIP2, Format.TAR_XZ, Format.SEVEN_Z))
        return result
    }

    fun createZip(
        sourcePaths: List<String>,
        destinationPath: String,
        isCancelled: () -> Boolean = { false },
        onProgress: (OperationProgress) -> Unit = {},
    ): File {
        require(sourcePaths.isNotEmpty()) { message(R.string.archive_engine_select_at_least_one_file_or_folder, "Select at least one file or folder") }
        val destination = File(destinationPath).canonicalFile
        val parent = destination.parentFile ?: throw IllegalArgumentException(message(R.string.archive_engine_zip_destination_has_no_parent_folder, "ZIP destination has no parent folder"))
        require(parent.isDirectory && parent.canWrite()) { message(R.string.archive_engine_zip_destination_folder_is_unavailable, "ZIP destination folder is unavailable") }
        onProgress(OperationProgress(OperationType.COMPRESS, destination.name, 0, 0, 0, 0, isIndeterminate = true))
        val sources = sourcePaths.distinct().map { File(it).absoluteFile }
        sources.forEach {
            require(it.exists()) {
                message(R.string.archive_engine_source_missing, "Source file no longer exists: ${it.name}", it.name)
            }
        }
        val allFiles = sources.flatMap { collectRegularFiles(it, isCancelled) }
        val totalBytes = allFiles.sumOf { it.length() }
        val temp = File(parent, ".sfm_archive_${UUID.randomUUID()}.tmp")
        if (!temp.createNewFile()) throw IllegalStateException(message(R.string.archive_engine_could_not_create_temporary_zip_file, "Could not create temporary ZIP file"))
        var bytesDone = 0L
        var filesDone = 0
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(temp))).use { zip ->
                sources.forEach { source ->
                    checkCancelled(isCancelled)
                    addZipRecursively(source, source.name, temp, zip, allFiles.size, totalBytes,
                        isCancelled, onProgress, { filesDone }, { bytesDone },
                        { count -> filesDone = count }, { count -> bytesDone = count })
                }
            }
            checkCancelled(isCancelled)
            val extensionStart = destination.name.lastIndexOf('.').takeIf { it > 0 } ?: destination.name.length
            val published = publishStaged(temp, parent, destination.name.substring(0, extensionStart),
                destination.name.substring(extensionStart), isCancelled)
            onProgress(OperationProgress(OperationType.COMPRESS, published.name, allFiles.size, allFiles.size, totalBytes, totalBytes))
            return published
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
    }

    fun extract(
        archivePath: String,
        destinationDirectory: String,
        selectedEntries: Set<String>? = null,
        password: String? = null,
        isCancelled: () -> Boolean = { false },
        onProgress: (OperationProgress) -> Unit = {},
        maxSelectedBytes: Long? = null,
    ): File {
        val archive = requireArchiveFile(archivePath)
        val destination = File(destinationDirectory).canonicalFile
        require(destination.isDirectory && destination.canWrite()) { message(R.string.archive_engine_extraction_destination_folder_is_unavailable, "Extraction destination folder is unavailable") }
        onProgress(OperationProgress(OperationType.EXTRACT, archive.name, 0, 0, 0, 0, isIndeterminate = true))
        checkCancelled(isCancelled)
        val entries = listEntries(archive.absolutePath, password, isCancelled)
        val normalizedSelection = selectedEntries?.mapTo(LinkedHashSet()) { normalizeName(it) }
        if (normalizedSelection != null && normalizedSelection.isEmpty()) throw IllegalArgumentException(message(R.string.archive_engine_select_at_least_one_archive_entry, "Select at least one archive entry"))
        if (normalizedSelection != null) {
            val knownNames = entries.mapTo(HashSet()) { it.name }
            val missing = normalizedSelection - knownNames
            if (missing.isNotEmpty()) throw IllegalArgumentException(message(R.string.archive_engine_selected_archive_entry_is_missing, "Selected archive entry is missing"))
        }
        val selectedDirectories = entries.filter { it.isDirectory && it.name in normalizedSelection.orEmpty() }
            .mapTo(HashSet()) { it.name }
        val chosen = entries.filter { entry ->
            normalizedSelection == null || entry.name in normalizedSelection ||
                generateSequence(entry.name.substringBeforeLast('/', "")) {
                    it.substringBeforeLast('/', "").takeIf(String::isNotEmpty)
                }.any { it in selectedDirectories }
        }
        if (chosen.isEmpty()) throw IllegalArgumentException(message(R.string.archive_engine_no_archive_entries_selected, "No archive entries selected"))
        if (maxSelectedBytes != null) {
            require(chosen.size == 1 && !chosen.single().isDirectory && chosen.single().sizeBytes in 0..maxSelectedBytes) {
                message(R.string.archive_engine_preview_unsupported, "The selected entry cannot be previewed")
            }
        }

        val availableBytes = destination.usableSpace
        if (availableBytes > 0L && chosen.sumOf { it.sizeBytes } > availableBytes) {
            throw IOException(message(R.string.archive_engine_insufficient_space_for_archive_extraction, "Insufficient space for archive extraction"))
        }
        val stage = File(destination, ".sfm_extract_${UUID.randomUUID()}")
        if (!stage.mkdir()) throw IllegalStateException(message(R.string.archive_engine_could_not_create_safe_extraction_staging_folder, "Could not create safe extraction staging folder"))
        try {
            when (formatOf(archive.name)) {
                Format.ZIP -> extractZip(archive, stage, chosen, password, isCancelled, onProgress)
                Format.TAR -> extractTar(archive, stage, chosen, null, isCancelled, onProgress)
                Format.TAR_GZIP -> extractTar(archive, stage, chosen, Compression.GZIP, isCancelled, onProgress)
                Format.TAR_BZIP2 -> extractTar(archive, stage, chosen, Compression.BZIP2, isCancelled, onProgress)
                Format.TAR_XZ -> extractTar(archive, stage, chosen, Compression.XZ, isCancelled, onProgress)
                Format.SEVEN_Z -> extractSevenZ(archive, stage, chosen, password, isCancelled, onProgress)
                Format.RAR -> extractRar(archive, stage, chosen, password, isCancelled, onProgress)
                Format.UNSUPPORTED -> throw UnsupportedOperationException(message(R.string.archive_engine_unsupported_archive_format, "Unsupported archive format"))
            }
            checkCancelled(isCancelled)
            // Preview callers own a private, disposable destination and can read the
            // verified stage directly. Regular extraction still publishes as before.
            val finalFolder = if (maxSelectedBytes == null) {
                publishStaged(stage, destination, archiveBaseName(archive.name), "", isCancelled)
            } else stage
            onProgress(OperationProgress(OperationType.EXTRACT, archive.name, chosen.size, chosen.size,
                chosen.sumOf { it.sizeBytes.coerceAtLeast(0L) }, chosen.sumOf { it.sizeBytes.coerceAtLeast(0L) }))
            return finalFolder
        } catch (error: Throwable) {
            stage.deleteRecursively()
            throw error
        }
    }

    private fun listZip(archive: File, cancelled: () -> Boolean): List<ArchiveEntry> =
        ZipFile(archive).use { zip ->
            val headers = zip.fileHeaders
            if (!zip.isValidZipFile || zip.isSplitArchive) throw IOException(message(R.string.archive_engine_invalid_or_split_zip_archive, "Invalid or split ZIP archive"))
            if (headers.size > limits.maxEntries) throw SecurityException(message(R.string.archive_engine_archive_contains_too_many_entries, "Archive contains too many entries"))
            headers.map { header ->
                checkCancelled(cancelled)
                zipEntry(header)
            }
        }

    private fun listTar(archive: File, compression: Compression?, cancelled: () -> Boolean): List<ArchiveEntry> {
        val entries = mutableListOf<ArchiveEntry>()
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L
        openTarStream(archive, compression, cancelled) { tar, decoded ->
            while (true) {
                val entry = tar.nextEntry ?: break
                if (entries.size >= limits.maxEntries) throw SecurityException(message(R.string.archive_engine_archive_contains_too_many_entries, "Archive contains too many entries"))
                val metadata = tarEntry(entry)
                total = addChecked(total, metadata.sizeBytes, limits.maxTotalBytes)
                entries += metadata
                copyMember(metadata.sizeBytes, tar::read, buffer, cancelled) {}
            }
            // Read through the compressed trailer to validate its checksum.
            if (compression != null) drain(decoded, buffer)
        }
        return entries
    }

    private fun listSevenZ(archive: File, password: String?, cancelled: () -> Boolean): List<ArchiveEntry> =
        openSevenZ(archive, password).use { sevenZ ->
            val entries = mutableListOf<ArchiveEntry>()
            for (entry in sevenZ.entries) {
                checkCancelled(cancelled)
                if (entries.size >= limits.maxEntries) throw SecurityException(message(R.string.archive_engine_archive_contains_too_many_entries, "Archive contains too many entries"))
                entries += sevenZEntry(entry)
            }
            entries
        }

    private fun zipEntry(header: FileHeader): ArchiveEntry {
        val attrs = header.externalFileAttributes
        val mode = if (attrs != null && attrs.size >= 4) (attrs[3].toInt() and 0xf0) shl 8 else 0
        checkFileType(mode, header.isDirectory)
        if (attrs != null && attrs.size >= 2 && (attrs[1].toInt() and 4) != 0) {
            throw SecurityException(message(R.string.archive_engine_archive_reparse_points_are_not_allowed, "Archive reparse points are not allowed"))
        }
        return ArchiveEntry(normalizeName(header.fileName), header.uncompressedSize,
            header.compressedSize, header.isDirectory, header.isEncrypted)
    }

    private fun tarEntry(entry: TarArchiveEntry): ArchiveEntry {
        if (!entry.isCheckSumOK) throw IOException(message(R.string.archive_engine_invalid_tar_header_checksum, "Invalid TAR header checksum"))
        if (entry.linkFlag !in setOf(TarConstants.LF_OLDNORM, TarConstants.LF_NORMAL, TarConstants.LF_DIR) ||
            entry.isSparse || entry.isLink || entry.isSymbolicLink
        ) throw SecurityException(message(R.string.archive_engine_links_and_special_files_are_not_allowed_in_archives, "Links and special files are not allowed in archives"))
        return ArchiveEntry(normalizeName(entry.name), entry.size, -1L, entry.isDirectory)
    }

    private fun sevenZEntry(entry: SevenZArchiveEntry): ArchiveEntry {
        if (entry.isAntiItem) throw SecurityException(message(R.string.archive_engine_7z_anti_items_are_not_supported, "7z anti-items are not supported"))
        if (entry.hasWindowsAttributes) {
            val attrs = entry.windowsAttributes
            if (attrs and 0x440 != 0) throw SecurityException(message(R.string.archive_engine_7z_links_and_devices_are_not_allowed, "7z links and devices are not allowed"))
            if (attrs and 0x8000 != 0) checkFileType((attrs ushr 16) and 0xf000, entry.isDirectory)
        }
        return ArchiveEntry(normalizeName(entry.name), entry.size, -1L, entry.isDirectory)
    }

    private fun checkFileType(mode: Int, directory: Boolean) {
        if (mode != 0 && mode != (if (directory) 0x4000 else 0x8000)) {
            throw SecurityException(message(R.string.archive_engine_links_and_special_files_are_not_allowed_in_archives, "Links and special files are not allowed in archives"))
        }
    }

    private fun extractZip(
        archive: File,
        stage: File,
        chosen: List<ArchiveEntry>,
        password: String?,
        cancelled: () -> Boolean,
        progress: (OperationProgress) -> Unit,
    ) = ZipFile(archive).use { zip ->
        val secret = password?.toCharArray()
        try {
            if (secret != null) zip.setPassword(secret)
            val headers = zip.fileHeaders.associateBy { zipEntry(it).name }
            val writer = ExtractionWriter(stage, chosen, cancelled, progress)
            for (entry in chosen) {
                val header = headers[entry.name] ?: throw IOException(message(R.string.archive_engine_archive_changed_during_extraction, "Archive changed during extraction"))
                if (zipEntry(header) != entry) throw IOException(message(R.string.archive_engine_archive_changed_during_extraction, "Archive changed during extraction"))
                if (entry.isDirectory) writer.write(entry) { _, _, _ -> -1 }
                else zip.getInputStream(header).use { writer.write(entry, it::read) }
            }
        } finally {
            secret?.fill('\u0000')
        }
    }

    private fun extractTar(
        archive: File,
        stage: File,
        chosen: List<ArchiveEntry>,
        compression: Compression?,
        cancelled: () -> Boolean,
        progress: (OperationProgress) -> Unit,
    ) {
        val writer = ExtractionWriter(stage, chosen, cancelled, progress)
        val pending = chosen.associateBy { it.name }.toMutableMap()
        val buffer = ByteArray(BUFFER_SIZE)
        openTarStream(archive, compression, cancelled) { tar, decoded ->
            var total = 0L
            var count = 0
            while (true) {
                val entry = tar.nextEntry ?: break
                if (++count > limits.maxEntries) throw SecurityException(message(R.string.archive_engine_archive_contains_too_many_entries, "Archive contains too many entries"))
                val metadata = tarEntry(entry)
                total = addChecked(total, metadata.sizeBytes, limits.maxTotalBytes)
                val expected = pending.remove(metadata.name)
                if (expected == null) copyMember(metadata.sizeBytes, tar::read, buffer, cancelled) {}
                else {
                    if (metadata != expected) throw IOException(message(R.string.archive_engine_archive_changed_during_extraction, "Archive changed during extraction"))
                    writer.write(metadata, tar::read)
                }
            }
            if (compression != null) drain(decoded, buffer)
        }
        if (pending.isNotEmpty()) throw IOException(message(R.string.archive_engine_archive_changed_during_extraction, "Archive changed during extraction"))
    }

    private fun extractSevenZ(
        archive: File,
        stage: File,
        chosen: List<ArchiveEntry>,
        password: String?,
        cancelled: () -> Boolean,
        progress: (OperationProgress) -> Unit,
    ) = openSevenZ(archive, password).use { sevenZ ->
        val writer = ExtractionWriter(stage, chosen, cancelled, progress)
        val pending = chosen.associateBy { it.name }.toMutableMap()
        val buffer = ByteArray(BUFFER_SIZE)
        var count = 0
        var total = 0L
        while (pending.isNotEmpty()) {
            checkCancelled(cancelled)
            val entry = sevenZ.nextEntry ?: throw IOException(message(R.string.archive_engine_archive_changed_during_extraction, "Archive changed during extraction"))
            if (++count > limits.maxEntries) throw SecurityException(message(R.string.archive_engine_archive_contains_too_many_entries, "Archive contains too many entries"))
            val metadata = sevenZEntry(entry)
            total = addChecked(total, metadata.sizeBytes, limits.maxTotalBytes)
            val expected = pending.remove(metadata.name)
            if (expected == null) copyMember(metadata.sizeBytes, sevenZ::read, buffer, cancelled) {}
            else {
                if (metadata != expected) throw IOException(message(R.string.archive_engine_archive_changed_during_extraction, "Archive changed during extraction"))
                writer.write(metadata, sevenZ::read)
            }
        }
    }

    // Junrar is used for reading archives under the bundled UnRAR license.
    private fun openRar(file: File, password: String?): Archive {
        val secret = password?.toCharArray()
        try {
            val options = ArchiveOptions.builder().password(secret)
                .maxDictionarySize(DECODER_MEMORY_KIB * 1024L).build()
            return Archive({ rar, previous -> if (previous == null) FileVolume(rar, file) else null }, options)
        } finally {
            secret?.fill('\u0000')
        }
    }

    private fun rarEntries(rar: Archive, cancelled: () -> Boolean): List<Pair<RarHeader, ArchiveEntry>> {
        if (rar.hasBrokenHeaders()) throw IOException(message(R.string.archive_engine_invalid_rar_header, "Invalid RAR header"))
        val headers = rar.fileHeaders
        if (headers.size > limits.maxEntries) throw SecurityException(message(R.string.archive_engine_archive_contains_too_many_entries, "Archive contains too many entries"))
        return headers.map { header ->
            checkCancelled(cancelled)
            if (header.isSplitBefore || header.isSplitAfter) throw IOException(message(R.string.archive_engine_split_rar_archives_are_not_supported, "Split RAR archives are not supported"))
            if (header.isUnpSizeUnknown) throw SecurityException(message(R.string.archive_engine_rar_entry_has_no_declared_size, "RAR entry has no declared size"))
            if (header.redirection != null) throw SecurityException(message(R.string.archive_engine_rar_links_are_not_allowed, "RAR links are not allowed"))
            val unix = if (header.isRar5Container) header.rar5HostOS == Rar5HostOS.UNIX
                else header.hostOS == HostSystem.unix || header.hostOS == HostSystem.macos
            if (unix) checkFileType(header.fileAttr and 0xf000, header.isDirectory)
            else if (header.fileAttr and 0x440 != 0) throw SecurityException(message(R.string.archive_engine_rar_links_and_devices_are_not_allowed, "RAR links and devices are not allowed"))
            if (header.fullPackSize < 0) throw SecurityException(message(R.string.archive_engine_invalid_rar_entry_size, "Invalid RAR entry size"))
            header to ArchiveEntry(normalizeName(header.fileName), header.fullUnpackSize,
                header.fullPackSize, header.isDirectory, header.isEncrypted || rar.isEncrypted)
        }
    }

    private fun extractRar(
        file: File,
        stage: File,
        chosen: List<ArchiveEntry>,
        password: String?,
        cancelled: () -> Boolean,
        progress: (OperationProgress) -> Unit,
    ) = openRar(file, password).use { rar ->
        val members = rarEntries(rar, cancelled)
        validateEntrySet(members.map { it.second }, file.length(), false)
        val solid = rar.mainHeader?.isSolid == true || members.any { it.first.isSolid }
        val pending = chosen.associateBy { it.name }.toMutableMap()
        val writer = ExtractionWriter(stage, chosen, cancelled, progress)
        for ((header, metadata) in members) {
            if (pending.isEmpty()) break
            checkCancelled(cancelled)
            val expected = pending.remove(metadata.name)
            if (expected != null && expected != metadata) throw IOException(message(R.string.archive_engine_archive_changed_during_extraction, "Archive changed during extraction"))
            if (expected != null || (solid && !metadata.isDirectory)) {
                writer.writeRar(metadata, expected != null) { output ->
                    try {
                        rar.extractFile(header, output)
                    } catch (error: RarException) {
                        when (val cause = error.cause) {
                            is ArchiveCancelledException -> throw cause
                            is IOException -> throw cause
                            is SecurityException -> throw cause
                            else -> throw error
                        }
                    }
                }
            }
        }
        if (pending.isNotEmpty()) throw IOException(message(R.string.archive_engine_archive_changed_during_extraction, "Archive changed during extraction"))
    }

    private inner class ExtractionWriter(
        private val stage: File,
        entries: List<ArchiveEntry>,
        private val cancelled: () -> Boolean,
        private val progress: (OperationProgress) -> Unit,
    ) {
        private val buffer = ByteArray(BUFFER_SIZE)
        private val totalBytes = entries.sumOf { it.sizeBytes }
        private val totalFiles = entries.size
        private var bytesDone = 0L
        private var filesDone = 0

        fun write(entry: ArchiveEntry, read: (ByteArray, Int, Int) -> Int) {
            checkCancelled(cancelled)
            val file = safeStageFile(stage, entry.name, entry.isDirectory)
            if (!entry.isDirectory) {
                file.outputStream().use { output ->
                    copyMember(entry.sizeBytes, read, buffer, cancelled) { count ->
                        output.write(buffer, 0, count)
                        bytesDone += count
                        report(entry)
                    }
                }
            }
            filesDone++
            report(entry)
        }

        fun writeRar(entry: ArchiveEntry, include: Boolean, extract: (OutputStream) -> Unit) {
            val file = if (include) safeStageFile(stage, entry.name, entry.isDirectory) else null
            if (!entry.isDirectory) {
                file?.outputStream().use { output ->
                    var copied = 0L
                    extract(object : OutputStream() {
                        override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)

                        override fun write(bytes: ByteArray, offset: Int, count: Int) {
                            checkCancelled(cancelled)
                            copied = addChecked(copied, count.toLong(), entry.sizeBytes)
                            if (output != null) {
                                output.write(bytes, offset, count)
                                bytesDone += count
                                report(entry)
                            }
                        }
                    })
                    if (copied != entry.sizeBytes) throw IOException(message(R.string.archive_engine_archive_entry_ended_before_its_declared_size, "Archive entry ended before its declared size"))
                }
            }
            if (include) {
                filesDone++
                report(entry)
            }
        }

        private fun report(entry: ArchiveEntry) {
            progress(OperationProgress(OperationType.EXTRACT, entry.name, filesDone, totalFiles, bytesDone, totalBytes))
        }
    }

    private fun copyMember(
        expected: Long,
        read: (ByteArray, Int, Int) -> Int,
        buffer: ByteArray,
        cancelled: () -> Boolean,
        write: (Int) -> Unit,
    ) {
        if (expected !in 0..limits.maxEntryBytes) throw SecurityException(message(R.string.archive_engine_archive_entry_exceeds_the_allowed_size, "Archive entry exceeds the allowed size"))
        var copied = 0L
        while (true) {
            checkCancelled(cancelled)
            val count = read(buffer, 0, buffer.size)
            if (count <= 0) break
            copied = addChecked(copied, count.toLong(), expected)
            write(count)
        }
        if (copied != expected) throw IOException(message(R.string.archive_engine_archive_entry_ended_before_its_declared_size, "Archive entry ended before its declared size"))
    }

    private fun addZipRecursively(
        file: File,
        entryName: String,
        temporaryZip: File,
        zip: ZipOutputStream,
        totalFiles: Int,
        totalBytes: Long,
        cancelled: () -> Boolean,
        progress: (OperationProgress) -> Unit,
        getFilesDone: () -> Int,
        getBytesDone: () -> Long,
        setFilesDone: (Int) -> Unit,
        setBytesDone: (Long) -> Unit,
    ) {
        checkCancelled(cancelled)
        if (!file.exists() || io.isSymbolicLink(file) || file.canonicalPath != file.absolutePath) {
            throw SecurityException(message(R.string.archive_engine_missing_files_and_symbolic_links_cannot_be_added_to_an_archive, "Missing files and symbolic links cannot be added to an archive"))
        }
        if (file.isDirectory) {
            val name = normalizeName(entryName)
            zip.putNextEntry(ZipEntry("$name/"))
            zip.closeEntry()
            val children = file.listFiles() ?: throw IllegalStateException(
                message(R.string.archive_engine_folder_read_failed, "Could not read folder ${file.name}", file.name),
            )
            children.filterNot { it == temporaryZip }.forEach { child ->
                addZipRecursively(child, "$entryName/${child.name}", temporaryZip, zip, totalFiles, totalBytes,
                    cancelled, progress, getFilesDone, getBytesDone, setFilesDone, setBytesDone)
            }
        } else {
            val name = normalizeName(entryName)
            zip.putNextEntry(ZipEntry(name))
            val buffer = ByteArray(BUFFER_SIZE)
            BufferedInputStream(FileInputStream(file)).use { input ->
                while (true) {
                    checkCancelled(cancelled)
                    val count = input.read(buffer)
                    if (count < 0) break
                    zip.write(buffer, 0, count)
                    setBytesDone(getBytesDone() + count)
                    progress(OperationProgress(OperationType.COMPRESS, file.name, getFilesDone(), totalFiles, getBytesDone(), totalBytes))
                }
            }
            zip.closeEntry()
            setFilesDone(getFilesDone() + 1)
            progress(OperationProgress(OperationType.COMPRESS, file.name, getFilesDone(), totalFiles, getBytesDone(), totalBytes))
        }
    }

    private fun collectRegularFiles(root: File, cancelled: () -> Boolean, depth: Int = 1): List<File> {
        checkCancelled(cancelled)
        if (depth > MAX_PATH_DEPTH) throw SecurityException(message(R.string.archive_engine_archive_path_exceeds_the_maximum_depth, "Archive path exceeds the maximum depth"))
        if (io.isSymbolicLink(root) || root.canonicalPath != root.absolutePath) {
            throw SecurityException(message(R.string.archive_engine_symbolic_links_cannot_be_archived, "Symbolic links cannot be archived"))
        }
        if (root.isFile) return listOf(root)
        if (!root.isDirectory) throw IllegalArgumentException(
            message(R.string.archive_engine_unsupported_source, "Unsupported source file: ${root.name}", root.name),
        )
        return (root.listFiles() ?: throw IllegalStateException(
            message(R.string.archive_engine_folder_read_failed, "Could not read folder ${root.name}", root.name),
        )).flatMap { collectRegularFiles(it, cancelled, depth + 1) }
    }

    private fun validateEntrySet(entries: List<ArchiveEntry>, archiveBytes: Long, checkAggregateRatio: Boolean) {
        if (entries.size > limits.maxEntries) throw SecurityException(message(R.string.archive_engine_archive_contains_too_many_entries, "Archive contains too many entries"))
        var total = 0L
        val names = HashSet<String>(entries.size)
        for (entry in entries) {
            if (!names.add(entry.name)) throw SecurityException(message(R.string.archive_engine_archive_contains_duplicate_entry_names, "Archive contains duplicate entry names"))
            if (entry.sizeBytes < 0L || entry.sizeBytes > limits.maxEntryBytes) throw SecurityException(message(R.string.archive_engine_archive_entry_exceeds_the_allowed_size, "Archive entry exceeds the allowed size"))
            total = addChecked(total, entry.sizeBytes, limits.maxTotalBytes)
            if (entry.compressedSizeBytes >= 0L && entry.sizeBytes > 0L) {
                val ratio = if (entry.compressedSizeBytes == 0L) Double.POSITIVE_INFINITY
                else entry.sizeBytes.toDouble() / entry.compressedSizeBytes.toDouble()
                if (ratio > limits.maxCompressionRatio.toDouble()) throw SecurityException(message(R.string.archive_engine_archive_compression_ratio_exceeds_the_safety_limit, "Archive compression ratio exceeds the safety limit"))
            }
        }
        if (checkAggregateRatio && total > 0L &&
            (archiveBytes == 0L || total.toDouble() / archiveBytes.toDouble() > limits.maxCompressionRatio.toDouble())
        ) {
            throw SecurityException(message(R.string.archive_engine_archive_compression_ratio_exceeds_the_safety_limit, "Archive compression ratio exceeds the safety limit"))
        }
    }

    private fun safeStageFile(stage: File, relativeName: String, isDirectory: Boolean): File {
        val normalized = normalizeName(relativeName)
        val output = File(stage, normalized)
        val rootCanonical = stage.canonicalPath + File.separator
        val outputCanonical = output.canonicalPath
        if (!outputCanonical.startsWith(rootCanonical)) throw SecurityException(message(R.string.archive_engine_archive_entry_escapes_extraction_folder, "Archive entry escapes extraction folder"))
        if (isDirectory) {
            if (output.exists() && !output.isDirectory) throw SecurityException(message(R.string.archive_engine_archive_entry_conflicts_with_another_entry, "Archive entry conflicts with another entry"))
            if (!output.exists() && !output.mkdirs()) throw IllegalStateException(message(R.string.archive_engine_could_not_create_extracted_folder, "Could not create extracted folder"))
        } else {
            val parent = output.parentFile ?: throw SecurityException(message(R.string.archive_engine_invalid_archive_entry_path, "Invalid archive entry path"))
            if (!parent.exists() && !parent.mkdirs()) throw IllegalStateException(message(R.string.archive_engine_could_not_create_extracted_folder, "Could not create extracted folder"))
            if (output.exists()) throw SecurityException(message(R.string.archive_engine_duplicate_or_conflicting_archive_entry, "Duplicate or conflicting archive entry"))
            if (!output.createNewFile()) throw IllegalStateException(message(R.string.archive_engine_could_not_safely_create_extracted_file, "Could not safely create extracted file"))
        }
        return output
    }

    private fun drain(input: InputStream, buffer: ByteArray) {
        while (input.read(buffer) != -1) {
            // The bounded stream checks cancellation and decoded size on every read.
        }
    }

    private fun openTarStream(
        file: File,
        compression: Compression?,
        cancelled: () -> Boolean,
        action: (TarArchiveInputStream, InputStream) -> Unit,
    ) {
        BufferedInputStream(FileInputStream(file)).use { raw ->
            val decoded = when (compression) {
                Compression.GZIP -> GzipCompressorInputStream(raw, true)
                Compression.BZIP2 -> BZip2CompressorInputStream(raw, true)
                Compression.XZ -> XZCompressorInputStream(raw, true, DECODER_MEMORY_KIB)
                null -> raw
            }
            val overhead = 32L * 1024 * 1024
            val maxStreamBytes = limits.maxTotalBytes.coerceAtMost(Long.MAX_VALUE - overhead) + overhead
            val maxRatioBytes = if (compression == null) maxStreamBytes else
                file.length().coerceAtMost((Long.MAX_VALUE - overhead) / limits.maxCompressionRatio) *
                    limits.maxCompressionRatio + overhead
            val bounded = object : FilterInputStream(decoded) {
                private var bytes = 0L
                private val skipBuffer = ByteArray(BUFFER_SIZE)

                override fun read(): Int {
                    checkCancelled(cancelled)
                    val value = super.read()
                    if (value >= 0) bytes = addChecked(bytes, 1, minOf(maxStreamBytes, maxRatioBytes))
                    return value
                }

                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    checkCancelled(cancelled)
                    val count = super.read(buffer, offset, length)
                    if (count > 0) bytes = addChecked(bytes, count.toLong(), minOf(maxStreamBytes, maxRatioBytes))
                    return count
                }

                override fun skip(count: Long): Long {
                    var skipped = 0L
                    while (skipped < count) {
                        val read = read(skipBuffer, 0, minOf(count - skipped, skipBuffer.size.toLong()).toInt())
                        if (read < 0) break
                        skipped += read
                    }
                    return skipped
                }
            }
            TarArchiveInputStream(bounded, Charsets.UTF_8.name()).use { tar -> action(tar, bounded) }
        }
    }

    private fun openSevenZ(archive: File, password: String?): SevenZFile {
        val channel = RandomAccessFile(archive, "r").channel
        val secret = password?.toCharArray()
        try {
            val builder = SevenZFile.builder().setSeekableByteChannel(channel).setMaxMemoryLimitKiB(DECODER_MEMORY_KIB)
            if (secret != null) builder.setPassword(secret)
            return builder.get()
        } catch (error: Throwable) {
            channel.close()
            throw error
        } finally {
            secret?.fill('\u0000')
        }
    }

    private fun publishStaged(
        stage: File,
        parent: File,
        base: String,
        extension: String,
        cancelled: () -> Boolean,
    ): File = synchronized(PUBLISH_LOCK) {
        for (index in 0..Int.MAX_VALUE) {
            checkCancelled(cancelled)
            val suffix = if (index == 0) "" else " ($index)"
            val candidate = File(parent, "$base$suffix$extension")
            when (io.moveNoReplace(stage, candidate)) {
                MoveNoReplaceResult.SUCCESS -> return@synchronized candidate
                MoveNoReplaceResult.ALREADY_EXISTS -> continue
                MoveNoReplaceResult.FAILED -> throw IOException(message(R.string.archive_engine_could_not_safely_publish_archive_output, "Could not safely publish archive output"))
            }
        }
        throw IOException(message(R.string.archive_engine_no_available_archive_output_name, "No available archive output name"))
    }

    private fun requireArchiveFile(path: String): File {
        val file = File(path).canonicalFile
        require(file.isFile && file.canRead()) { message(R.string.archive_engine_archive_file_is_unavailable, "Archive file is unavailable") }
        return file
    }

    private fun formatOf(name: String): Format {
        val lower = name.lowercase(java.util.Locale.ROOT)
        return when {
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> Format.TAR_GZIP
            lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") -> Format.TAR_BZIP2
            lower.endsWith(".tar.xz") || lower.endsWith(".txz") -> Format.TAR_XZ
            lower.endsWith(".tar") -> Format.TAR
            lower.endsWith(".zip") -> Format.ZIP
            lower.endsWith(".7z") -> Format.SEVEN_Z
            lower.endsWith(".rar") || lower.endsWith(".rar5") -> Format.RAR
            else -> Format.UNSUPPORTED
        }
    }

    private fun archiveBaseName(name: String): String {
        val lower = name.lowercase(java.util.Locale.ROOT)
        val suffix = listOf(".tar.gz", ".tar.bz2", ".tar.xz", ".tgz", ".tbz2", ".txz", ".zip", ".7z", ".tar", ".rar", ".rar5")
            .firstOrNull { lower.endsWith(it) }
        return (if (suffix == null) name.substringBeforeLast('.', name) else name.dropLast(suffix.length)).let { if (it.isBlank() || it == "." || it == "..") "Archive" else it }
    }

    companion object {
        private const val BUFFER_SIZE = 16 * 1024
        private const val DECODER_MEMORY_KIB = 64 * 1024
        private const val MAX_PATH_DEPTH = 64
        private val PUBLISH_LOCK = Any()

        /** Normalize a ZIP/TAR/7z member name and reject absolute, traversal and platform-specific paths. */
        fun normalizeEntryName(rawName: String, messageContext: Context? = null): String {
            fun msg(@StringRes id: Int, fallback: String): String =
                messageContext?.let { AppLanguage.localizedContext(it).getString(id) } ?: fallback
            if (rawName.isBlank() || rawName.indexOf('\u0000') >= 0) {
                throw SecurityException(msg(R.string.archive_engine_invalid_entry_name, "Invalid archive entry name"))
            }
            val name = rawName.replace('\\', '/')
            if (name.startsWith('/') || name.startsWith("//") || Regex("^[A-Za-z]:").containsMatchIn(name)) {
                throw SecurityException(msg(R.string.archive_engine_absolute_path, "Absolute archive paths are not allowed"))
            }
            val trimmed = name.trimEnd('/')
            if (trimmed.isBlank()) {
                throw SecurityException(msg(R.string.archive_engine_invalid_entry_name, "Invalid archive entry name"))
            }
            val segments = trimmed.split('/')
            if (segments.size > MAX_PATH_DEPTH || segments.any { it.isBlank() || it == "." || it == ".." || it.contains(':') }) {
                throw SecurityException(msg(R.string.archive_engine_unsafe_entry_path, "Unsafe archive entry path"))
            }
            return segments.joinToString("/")
        }

        fun isArchiveFileName(name: String): Boolean = when (formatExtension(name)) {
            "zip", "7z", "rar", "rar5", "tar", "tar.gz", "tgz", "tar.bz2", "tbz2", "tar.xz", "txz" -> true
            else -> false
        }

        private fun formatExtension(name: String): String {
            val lower = name.lowercase(java.util.Locale.ROOT)
            return listOf(".tar.gz", ".tar.bz2", ".tar.xz", ".tgz", ".tbz2", ".txz", ".zip", ".7z", ".rar", ".rar5", ".tar")
                .firstOrNull { lower.endsWith(it) }?.removePrefix(".") ?: ""
        }

        private fun checkedAdd(current: Long, increment: Long, limit: Long, messageContext: Context? = null): Long {
            if (increment < 0 || current > limit - increment) {
                val msg = messageContext?.let {
                    AppLanguage.localizedContext(it).getString(R.string.archive_engine_expanded_limit_exceeded)
                } ?: "Archive expanded-size limit exceeded"
                throw SecurityException(msg)
            }
            return current + increment
        }

        private fun checkCancelled(cancelled: () -> Boolean) {
            if (cancelled() || Thread.currentThread().isInterrupted) throw ArchiveCancelledException()
        }
    }

    private enum class Format { ZIP, TAR, TAR_GZIP, TAR_BZIP2, TAR_XZ, SEVEN_Z, RAR, UNSUPPORTED }
    private enum class Compression { GZIP, BZIP2, XZ }
}
