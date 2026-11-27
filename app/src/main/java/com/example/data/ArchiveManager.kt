package com.example.data

import com.example.model.OperationProgress
import com.example.model.OperationType
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.FileHeader
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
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
) {
    fun listEntries(archivePath: String, password: String? = null): List<ArchiveEntry> {
        val archive = requireArchiveFile(archivePath)
        val result = when (formatOf(archive.name)) {
            Format.ZIP -> listZip(archive, password)
            Format.TAR -> listTar(archive)
            Format.TAR_GZIP -> listTar(archive, Compression.GZIP)
            Format.TAR_BZIP2 -> listTar(archive, Compression.BZIP2)
            Format.TAR_XZ -> listTar(archive, Compression.XZ)
            Format.SEVEN_Z -> listSevenZ(archive)
            Format.RAR -> throw UnsupportedOperationException("RAR/RAR5 extraction is not available in this build")
            Format.UNSUPPORTED -> throw UnsupportedOperationException("Unsupported archive format")
        }
        validateEntrySet(result, archive.length(), formatOf(archive.name) in setOf(Format.TAR_GZIP, Format.TAR_BZIP2, Format.TAR_XZ))
        return result
    }

    fun createZip(
        sourcePaths: List<String>,
        destinationPath: String,
        isCancelled: () -> Boolean = { false },
        onProgress: (OperationProgress) -> Unit = {},
    ): File {
        require(sourcePaths.isNotEmpty()) { "Select at least one file or folder" }
        val destination = File(destinationPath).absoluteFile
        val parent = destination.parentFile ?: throw IllegalArgumentException("ZIP destination has no parent folder")
        require(parent.isDirectory && parent.canWrite()) { "ZIP destination folder is unavailable" }
        val sources = sourcePaths.distinct().map { File(it).absoluteFile }
        sources.forEach { require(it.exists()) { "Source file no longer exists: ${it.name}" } }
        val allFiles = sources.flatMap(::collectRegularFiles)
        val totalBytes = allFiles.sumOf { it.length() }
        val temp = File(parent, ".sfm_archive_${UUID.randomUUID()}.tmp")
        if (!temp.createNewFile()) throw IllegalStateException("Could not create temporary ZIP file")
        var bytesDone = 0L
        var filesDone = 0
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(temp))).use { zip ->
                sources.forEach { source ->
                    checkCancelled(isCancelled)
                    addZipRecursively(source, source.name, zip, allFiles.size, totalBytes,
                        isCancelled, onProgress, { filesDone }, { bytesDone },
                        { count -> filesDone = count }, { count -> bytesDone = count })
                }
            }
            checkCancelled(isCancelled)
            val published = synchronized(PUBLISH_LOCK) {
                publishNewFile(temp, destination)
            }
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
    ): File {
        val archive = requireArchiveFile(archivePath)
        val destination = File(destinationDirectory).canonicalFile
        require(destination.isDirectory && destination.canWrite()) { "Extraction destination folder is unavailable" }
        val entries = listEntries(archive.absolutePath, password)
        val normalizedSelection = selectedEntries?.mapTo(LinkedHashSet()) { normalizeEntryName(it) }
        if (normalizedSelection != null && normalizedSelection.isEmpty()) throw IllegalArgumentException("Select at least one archive entry")
        if (normalizedSelection != null) {
            val knownNames = entries.mapTo(HashSet()) { it.name }
            val missing = normalizedSelection - knownNames
            if (missing.isNotEmpty()) throw IllegalArgumentException("Selected archive entry is missing")
        }
        val chosen = entries.filter { entry -> isSelected(entry, normalizedSelection, entries) }
        if (chosen.isEmpty()) throw IllegalArgumentException("No archive entries selected")

        val stage = File(destination, ".sfm_extract_${UUID.randomUUID()}")
        if (!stage.mkdir()) throw IllegalStateException("Could not create safe extraction staging folder")
        try {
            when (formatOf(archive.name)) {
                Format.ZIP -> extractZip(archive, stage, entries, normalizedSelection, password, isCancelled, onProgress)
                Format.TAR -> extractTar(archive, stage, entries, normalizedSelection, null, isCancelled, onProgress)
                Format.TAR_GZIP -> extractTar(archive, stage, entries, normalizedSelection, Compression.GZIP, isCancelled, onProgress)
                Format.TAR_BZIP2 -> extractTar(archive, stage, entries, normalizedSelection, Compression.BZIP2, isCancelled, onProgress)
                Format.TAR_XZ -> extractTar(archive, stage, entries, normalizedSelection, Compression.XZ, isCancelled, onProgress)
                Format.SEVEN_Z -> extractSevenZ(archive, stage, entries, normalizedSelection, isCancelled, onProgress)
                Format.RAR -> throw UnsupportedOperationException("RAR/RAR5 extraction is not available in this build")
                Format.UNSUPPORTED -> throw UnsupportedOperationException("Unsupported archive format")
            }
            checkCancelled(isCancelled)
            val finalFolder = synchronized(PUBLISH_LOCK) {
                var index = 0
                var reserved: File? = null
                while (reserved == null) {
                    val suffix = if (index == 0) "" else " ($index)"
                    val candidate = File(destination, "${archiveBaseName(archive.name)}$suffix")
                    if (candidate.mkdir()) reserved = candidate
                    else if (!candidate.exists()) throw IllegalStateException("Could not reserve extraction destination")
                    else index++
                }
                reserved!!
            }
            val stageChildren = stage.listFiles() ?: emptyArray()
            for (child in stageChildren) {
                val finalChild = File(finalFolder, child.name)
                if (finalChild.exists() || !child.renameTo(finalChild)) {
                    finalFolder.deleteRecursively()
                    throw IllegalStateException("Could not safely publish extracted files")
                }
            }
            stage.delete()
            onProgress(OperationProgress(OperationType.EXTRACT, archive.name, chosen.size, chosen.size,
                chosen.sumOf { it.sizeBytes.coerceAtLeast(0L) }, chosen.sumOf { it.sizeBytes.coerceAtLeast(0L) }))
            return finalFolder
        } catch (error: Throwable) {
            stage.deleteRecursively()
            throw error
        }
    }

    private fun listZip(archive: File, password: String?): List<ArchiveEntry> {
        val zip = ZipFile(archive)
        if (!password.isNullOrEmpty()) zip.setPassword(password.toCharArray())
        val headers = zip.fileHeaders
        if (headers.size > limits.maxEntries) throw SecurityException("Archive contains too many entries")
        return headers.map { header ->
            if (isZipLink(header)) throw SecurityException("Symbolic links are not allowed in archives")
            ArchiveEntry(
                name = normalizeEntryName(header.fileName),
                sizeBytes = header.uncompressedSize,
                compressedSizeBytes = header.compressedSize,
                isDirectory = header.isDirectory,
                isEncrypted = header.isEncrypted,
            )
        }
    }

    private fun listTar(archive: File, compression: Compression? = null): List<ArchiveEntry> {
        val entries = mutableListOf<ArchiveEntry>()
        var totalTarBytes = 0L
        openTarStream(archive, compression).use { tar ->
            var entry = tar.nextTarEntry
            while (entry != null) {
                if (entry.isSymbolicLink || entry.isLink || entry.isCharacterDevice || entry.isBlockDevice || entry.isFIFO) {
                    throw SecurityException("Links and special files are not allowed in archives")
                }
                if (entry.size < 0L || entry.size > limits.maxEntryBytes) throw SecurityException("Archive entry exceeds the allowed size")
                entries += ArchiveEntry(normalizeEntryName(entry.name), entry.size, -1L, entry.isDirectory)
                if (entries.size > limits.maxEntries) throw SecurityException("Archive contains too many entries")
                totalTarBytes = checkedAdd(totalTarBytes, entry.size, limits.maxTotalBytes)
                entry = tar.nextTarEntry
            }
        }
        return entries
    }

    private fun listSevenZ(archive: File): List<ArchiveEntry> {
        val entries = mutableListOf<ArchiveEntry>()
        var totalSevenZBytes = 0L
        SevenZFile(archive).use { sevenZ ->
            var entry: SevenZArchiveEntry? = sevenZ.nextEntry
            while (entry != null) {
                if (isSevenZLink(entry)) throw SecurityException("Symbolic links are not allowed in archives")
                if (entry.isAntiItem) throw SecurityException("7z anti-items are not supported")
                entries += ArchiveEntry(normalizeEntryName(entry.name), entry.size, -1L, entry.isDirectory)
                if (entries.size > limits.maxEntries) throw SecurityException("Archive contains too many entries")
                if (entry.size < 0L || entry.size > limits.maxEntryBytes) throw SecurityException("Archive entry exceeds the allowed size")
                totalSevenZBytes = checkedAdd(totalSevenZBytes, entry.size, limits.maxTotalBytes)
                entry = sevenZ.nextEntry
            }
        }
        return entries
    }

    private fun extractZip(
        archive: File,
        stage: File,
        entries: List<ArchiveEntry>,
        selected: Set<String>?,
        password: String?,
        cancelled: () -> Boolean,
        progress: (OperationProgress) -> Unit,
    ) {
        val zip = ZipFile(archive)
        if (!password.isNullOrEmpty()) zip.setPassword(password.toCharArray())
        val headers = zip.fileHeaders.associateBy { normalizeEntryName(it.fileName) }
        val chosen = entries.filter { isSelected(it, selected, entries) }
        val totalBytes = chosen.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        var bytesDone = 0L
        var filesDone = 0
        val buffer = ByteArray(BUFFER_SIZE)
        for (entry in chosen) {
            checkCancelled(cancelled)
            val header = headers[entry.name] ?: throw IllegalStateException("Archive changed during extraction")
            val out = safeStageFile(stage, entry.name, entry.isDirectory)
            if (!entry.isDirectory) {
                zip.getInputStream(header).use { input ->
                    FileOutputStream(out, false).use { output ->
                        while (true) {
                            checkCancelled(cancelled)
                            val count = input.read(buffer)
                            if (count < 0) break
                            bytesDone = checkedAdd(bytesDone, count.toLong(), limits.maxTotalBytes)
                            if (bytesDone > totalBytes || bytesDone > limits.maxTotalBytes) throw SecurityException("Archive expanded beyond its declared size limit")
                            output.write(buffer, 0, count)
                            progress(OperationProgress(OperationType.EXTRACT, entry.name, filesDone, chosen.size, bytesDone, totalBytes))
                        }
                    }
                }
            }
            filesDone++
            progress(OperationProgress(OperationType.EXTRACT, entry.name, filesDone, chosen.size, bytesDone, totalBytes))
        }
    }

    private fun extractTar(
        archive: File,
        stage: File,
        entries: List<ArchiveEntry>,
        selected: Set<String>?,
        compression: Compression?,
        cancelled: () -> Boolean,
        progress: (OperationProgress) -> Unit,
    ) {
        val chosen = entries.filter { isSelected(it, selected, entries) }
        val totalBytes = chosen.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val totalExpanded = entries.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        checkCompressedTarRatio(archive, totalExpanded, compression)
        var bytesDone = 0L
        var filesDone = 0
        val buffer = ByteArray(BUFFER_SIZE)
        openTarStream(archive, compression).use { tar ->
            var entry = tar.nextTarEntry
            while (entry != null) {
                checkCancelled(cancelled)
                val name = normalizeEntryName(entry.name)
                val metadata = entries.firstOrNull { it.name == name } ?: throw SecurityException("Archive changed during extraction")
                val include = isSelected(metadata, selected, entries)
                val out = if (include) safeStageFile(stage, name, metadata.isDirectory) else null
                if (!metadata.isDirectory) {
                    val output = out?.let { FileOutputStream(it, false) }
                    try {
                        while (true) {
                            checkCancelled(cancelled)
                            val count = tar.read(buffer)
                            if (count < 0) break
                            if (include) {
                                bytesDone = checkedAdd(bytesDone, count.toLong(), limits.maxTotalBytes)
                                if (bytesDone > totalBytes) throw SecurityException("Archive expanded beyond its declared size limit")
                                output?.write(buffer, 0, count)
                                progress(OperationProgress(OperationType.EXTRACT, name, filesDone, chosen.size, bytesDone, totalBytes))
                            }
                        }
                    } finally {
                        output?.close()
                    }
                }
                if (include) {
                    filesDone++
                    progress(OperationProgress(OperationType.EXTRACT, name, filesDone, chosen.size, bytesDone, totalBytes))
                }
                entry = tar.nextTarEntry
            }
        }
    }

    private fun extractSevenZ(
        archive: File,
        stage: File,
        entries: List<ArchiveEntry>,
        selected: Set<String>?,
        cancelled: () -> Boolean,
        progress: (OperationProgress) -> Unit,
    ) {
        val chosen = entries.filter { isSelected(it, selected, entries) }
        val totalBytes = chosen.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        var bytesDone = 0L
        var filesDone = 0
        val buffer = ByteArray(BUFFER_SIZE)
        SevenZFile(archive).use { sevenZ ->
            var entry: SevenZArchiveEntry? = sevenZ.nextEntry
            while (entry != null) {
                checkCancelled(cancelled)
                val name = normalizeEntryName(entry.name)
                val metadata = entries.firstOrNull { it.name == name } ?: throw SecurityException("Archive changed during extraction")
                val include = isSelected(metadata, selected, entries)
                val out = if (include) safeStageFile(stage, name, entry.isDirectory) else null
                if (!entry.isDirectory) {
                    val output = out?.let { FileOutputStream(it, false) }
                    try {
                        while (true) {
                            checkCancelled(cancelled)
                            val count = sevenZ.read(buffer)
                            if (count <= 0) break
                            if (include) {
                                bytesDone = checkedAdd(bytesDone, count.toLong(), limits.maxTotalBytes)
                                if (bytesDone > totalBytes) throw SecurityException("Archive expanded beyond its declared size limit")
                                output?.write(buffer, 0, count)
                                progress(OperationProgress(OperationType.EXTRACT, name, filesDone, chosen.size, bytesDone, totalBytes))
                            }
                        }
                    } finally {
                        output?.close()
                    }
                }
                if (include) {
                    filesDone++
                    progress(OperationProgress(OperationType.EXTRACT, name, filesDone, chosen.size, bytesDone, totalBytes))
                }
                entry = sevenZ.nextEntry
            }
        }
    }

    private fun addZipRecursively(
        file: File,
        entryName: String,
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
        if (!file.exists() || file.canonicalPath != file.absoluteFile.absolutePath) {
            throw SecurityException("Missing files and symbolic links cannot be added to an archive")
        }
        if (file.isDirectory) {
            val name = normalizeEntryName(entryName)
            zip.putNextEntry(ZipEntry("$name/"))
            zip.closeEntry()
            val children = file.listFiles() ?: throw IllegalStateException("Could not read folder ${file.name}")
            children.forEach { child ->
                addZipRecursively(child, "$entryName/${child.name}", zip, totalFiles, totalBytes,
                    cancelled, progress, getFilesDone, getBytesDone, setFilesDone, setBytesDone)
            }
        } else {
            val name = normalizeEntryName(entryName)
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

    private fun collectRegularFiles(root: File): List<File> {
        if (root.canonicalPath != root.absoluteFile.absolutePath) throw SecurityException("Symbolic links cannot be archived")
        if (root.isFile) return listOf(root)
        if (!root.isDirectory) throw IllegalArgumentException("Unsupported source file: ${root.name}")
        return (root.listFiles() ?: throw IllegalStateException("Could not read folder ${root.name}")).flatMap(::collectRegularFiles)
    }

    private fun validateEntrySet(entries: List<ArchiveEntry>, archiveBytes: Long, compressedTar: Boolean) {
        if (entries.size > limits.maxEntries) throw SecurityException("Archive contains too many entries")
        var total = 0L
        val names = HashSet<String>(entries.size)
        for (entry in entries) {
            if (!names.add(entry.name)) throw SecurityException("Archive contains duplicate entry names")
            if (entry.sizeBytes < 0L || entry.sizeBytes > limits.maxEntryBytes) throw SecurityException("Archive entry exceeds the allowed size")
            total = checkedAdd(total, entry.sizeBytes, limits.maxTotalBytes)
            if (entry.compressedSizeBytes >= 0L && entry.sizeBytes > 0L) {
                val ratio = if (entry.compressedSizeBytes == 0L) Double.POSITIVE_INFINITY
                else entry.sizeBytes.toDouble() / entry.compressedSizeBytes.toDouble()
                if (ratio > limits.maxCompressionRatio.toDouble()) throw SecurityException("Archive compression ratio exceeds the safety limit")
            }
        }
        if (compressedTar && total > 0L &&
            (archiveBytes == 0L || total.toDouble() / archiveBytes.toDouble() > limits.maxCompressionRatio.toDouble())
        ) {
            throw SecurityException("Archive compression ratio exceeds the safety limit")
        }
    }

    private fun checkCompressedTarRatio(archive: File, expanded: Long, compression: Compression?) {
        if (compression != null && expanded > 0L &&
            (archive.length() == 0L || expanded.toDouble() / archive.length().toDouble() > limits.maxCompressionRatio.toDouble())
        ) throw SecurityException("Archive compression ratio exceeds the safety limit")
    }

    private fun safeStageFile(stage: File, relativeName: String, isDirectory: Boolean): File {
        val normalized = normalizeEntryName(relativeName)
        val output = File(stage, normalized)
        val rootCanonical = stage.canonicalPath + File.separator
        val outputCanonical = output.canonicalPath
        if (!outputCanonical.startsWith(rootCanonical)) throw SecurityException("Archive entry escapes extraction folder")
        if (isDirectory) {
            if (output.exists() && !output.isDirectory) throw SecurityException("Archive entry conflicts with another entry")
            if (!output.exists() && !output.mkdirs()) throw IllegalStateException("Could not create extracted folder")
        } else {
            val parent = output.parentFile ?: throw SecurityException("Invalid archive entry path")
            if (!parent.exists() && !parent.mkdirs()) throw IllegalStateException("Could not create extracted folder")
            if (output.exists()) throw SecurityException("Duplicate or conflicting archive entry")
            if (!output.createNewFile()) throw IllegalStateException("Could not safely create extracted file")
        }
        return output
    }

    private fun openTarStream(file: File, compression: Compression?): TarArchiveInputStream {
        val raw: InputStream = BufferedInputStream(FileInputStream(file))
        val decoded = when (compression) {
            Compression.GZIP -> GzipCompressorInputStream(raw, true)
            Compression.BZIP2 -> BZip2CompressorInputStream(raw, true)
            Compression.XZ -> XZCompressorInputStream(raw, true)
            null -> raw
        }
        return TarArchiveInputStream(decoded)
    }

    private fun isSelected(entry: ArchiveEntry, selected: Set<String>?, entries: List<ArchiveEntry>): Boolean {
        if (selected == null) return true
        if (entry.name in selected) return true
        val selectedDirectories = entries.asSequence().filter { it.isDirectory && it.name in selected }.map { "${it.name}/" }
        return selectedDirectories.any { entry.name.startsWith(it) }
    }

    private fun isZipLink(header: FileHeader): Boolean {
        val explicit = invokeNoArg(header, "isSymbolicLink")
        if (explicit == true) return true
        val attrs = invokeNoArg(header, "getExternalFileAttributes") as? ByteArray ?: return false
        if (attrs.size < 4) return false
        val mode = ((attrs[3].toInt() and 0xff) shl 8) or (attrs[2].toInt() and 0xff)
        return (mode and 0xF000) == 0xA000
    }

    private fun isSevenZLink(entry: SevenZArchiveEntry): Boolean {
        if (invokeNoArg(entry, "isSymbolicLink") == true || invokeNoArg(entry, "isLink") == true) return true
        val mode = (invokeNoArg(entry, "getUnixMode") as? Number)?.toInt() ?: return false
        return (mode and 0xF000) == 0xA000
    }

    private fun invokeNoArg(target: Any, methodName: String): Any? = runCatching {
        target.javaClass.methods.firstOrNull { it.name == methodName && it.parameterCount == 0 }?.invoke(target)
    }.getOrNull()

    private fun requireArchiveFile(path: String): File {
        val file = File(path).canonicalFile
        require(file.isFile && file.canRead()) { "Archive file is unavailable" }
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
            lower.endsWith(".rar") -> Format.RAR
            else -> Format.UNSUPPORTED
        }
    }

    private fun archiveBaseName(name: String): String {
        val lower = name.lowercase(java.util.Locale.ROOT)
        val suffix = listOf(".tar.gz", ".tar.bz2", ".tar.xz", ".tgz", ".tbz2", ".txz", ".zip", ".7z", ".tar", ".rar")
            .firstOrNull { lower.endsWith(it) }
        return (if (suffix == null) name.substringBeforeLast('.', name) else name.dropLast(suffix.length)).ifBlank { "Archive" }
    }

    companion object {
        private const val BUFFER_SIZE = 16 * 1024
        private val PUBLISH_LOCK = Any()

        /** Normalize a ZIP/TAR/7z member name and reject absolute, traversal and platform-specific paths. */
        fun normalizeEntryName(rawName: String): String {
            if (rawName.isBlank() || rawName.indexOf('\u0000') >= 0) throw SecurityException("Invalid archive entry name")
            val name = rawName.replace('\\', '/')
            if (name.startsWith('/') || name.startsWith("//") || Regex("^[A-Za-z]:").containsMatchIn(name)) {
                throw SecurityException("Absolute archive paths are not allowed")
            }
            val trimmed = name.trimEnd('/')
            if (trimmed.isBlank()) throw SecurityException("Invalid archive entry name")
            val segments = trimmed.split('/')
            if (segments.any { it.isBlank() || it == "." || it == ".." || it.contains(':') }) {
                throw SecurityException("Unsafe archive entry path")
            }
            return segments.joinToString("/")
        }

        fun isArchiveFileName(name: String): Boolean = when (formatExtension(name)) {
            "zip", "7z", "rar", "tar", "tar.gz", "tgz", "tar.bz2", "tbz2", "tar.xz", "txz" -> true
            else -> false
        }

        private fun formatExtension(name: String): String {
            val lower = name.lowercase(java.util.Locale.ROOT)
            return listOf(".tar.gz", ".tar.bz2", ".tar.xz", ".tgz", ".tbz2", ".txz", ".zip", ".7z", ".rar", ".tar")
                .firstOrNull { lower.endsWith(it) }?.removePrefix(".") ?: ""
        }

        private fun checkedAdd(current: Long, increment: Long, limit: Long): Long {
            if (increment < 0 || current > limit - increment) throw SecurityException("Archive expanded-size limit exceeded")
            return current + increment
        }

        private fun publishNewFile(temp: File, requested: File): File {
            val extensionStart = requested.name.lastIndexOf('.').takeIf { it > 0 } ?: requested.name.length
            val base = requested.name.substring(0, extensionStart)
            val extension = requested.name.substring(extensionStart)
            var index = 0
            while (true) {
                val name = if (index == 0) requested.name else "$base ($index)$extension"
                val candidate = File(requested.parentFile, name)
                if (candidate.createNewFile()) {
                    try {
                        temp.inputStream().use { input ->
                            FileOutputStream(candidate, false).use { output -> input.copyTo(output) }
                        }
                        temp.delete()
                        return candidate
                    } catch (error: Throwable) {
                        candidate.delete()
                        throw error
                    }
                }
                index++
            }
        }

        private fun checkCancelled(cancelled: () -> Boolean) {
            if (cancelled() || Thread.currentThread().isInterrupted) throw ArchiveCancelledException()
        }
    }

    private enum class Format { ZIP, TAR, TAR_GZIP, TAR_BZIP2, TAR_XZ, SEVEN_Z, RAR, UNSUPPORTED }
    private enum class Compression { GZIP, BZIP2, XZ }
}
