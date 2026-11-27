package com.example.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import androidx.core.content.ContextCompat
import com.example.model.FileCategory
import com.example.model.FileDetails
import com.example.model.FileItem
import com.example.model.RecoveryReport
import com.example.model.SortField
import com.example.model.SortOrder
import com.example.model.StorageRoot
import com.example.util.FileFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class FileRepository(
    private val context: Context,
    val engine: FileOperationsEngine = FileOperationsEngine(
        journalStore = FileTransactionJournalStore(File(context.filesDir, "sfm_journal")),
    ),
) {

    suspend fun recoverInterruptedTransactions(): RecoveryReport =
        engine.recoverInterruptedTransactions()

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { Environment.isExternalStorageManager() }.getOrElse { false }
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    suspend fun getStorageRoots(): List<StorageRoot> = withContext(Dispatchers.IO) {
        val roots = mutableListOf<StorageRoot>()
        val seenPaths = mutableSetOf<String>()

        val primary = Environment.getExternalStorageDirectory()
        if (primary != null && primary.exists()) {
            val (total, avail) = readStatFs(primary.absolutePath)
            roots.add(
                StorageRoot(
                    id = "internal",
                    title = "التخزين الداخلي",
                    path = primary.absolutePath,
                    totalBytes = total,
                    availableBytes = avail,
                    isRemovable = false,
                )
            )
            seenPaths.add(primary.absolutePath)
        }

        // Detect removable SD Card / USB volumes via StorageManager (API 30+) or external dirs
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            sm?.storageVolumes?.forEach { vol ->
                val dir = vol.directory
                if (dir != null && dir.exists() && seenPaths.add(dir.absolutePath)) {
                    val (total, avail) = readStatFs(dir.absolutePath)
                    val label = if (vol.isRemovable) {
                        "بطاقة الذاكرة (SD)"
                    } else {
                        vol.getDescription(context) ?: "وحدة تخزين"
                    }
                    roots.add(
                        StorageRoot(
                            id = "vol_${dir.name}",
                            title = label,
                            path = dir.absolutePath,
                            totalBytes = total,
                            availableBytes = avail,
                            isRemovable = vol.isRemovable,
                        )
                    )
                }
            }
        } else {
            context.getExternalFilesDirs(null).drop(1).forEachIndexed { idx, appExtDir ->
                if (appExtDir != null) {
                    val volumeRoot = appExtDir.parentFile?.parentFile?.parentFile?.parentFile
                    if (volumeRoot != null && volumeRoot.exists() && seenPaths.add(volumeRoot.absolutePath)) {
                        val (total, avail) = readStatFs(volumeRoot.absolutePath)
                        roots.add(
                            StorageRoot(
                                id = "sd_$idx",
                                title = "بطاقة الذاكرة (SD)",
                                path = volumeRoot.absolutePath,
                                totalBytes = total,
                                availableBytes = avail,
                                isRemovable = true,
                            )
                        )
                    }
                }
            }
        }

        // Always provide App Local Workspace so local file management works even prior to system permission
        val appWorkspace = context.getExternalFilesDir(null) ?: context.filesDir
        if (appWorkspace.exists() && seenPaths.add(appWorkspace.absolutePath)) {
            val (total, avail) = readStatFs(appWorkspace.absolutePath)
            roots.add(
                StorageRoot(
                    id = "app_workspace",
                    title = "مساحة التطبيق",
                    path = appWorkspace.absolutePath,
                    totalBytes = total,
                    availableBytes = avail,
                    isRemovable = false,
                    isAppPrivate = true,
                )
            )
        }

        roots
    }

    fun getDefaultExportDir(): File {
        val downloadExport = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "ExportedAPKs"
        )
        return if (hasAllFilesAccess() && (downloadExport.exists() || downloadExport.mkdirs())) {
            downloadExport
        } else {
            val fallback = File(context.getExternalFilesDir(null) ?: context.filesDir, "ExportedAPKs")
            if (!fallback.exists()) fallback.mkdirs()
            fallback
        }
    }

    suspend fun listDirectory(
        path: String,
        showHidden: Boolean,
        sortField: SortField,
        sortOrder: SortOrder,
    ): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(path)
            if (!dir.exists() || !dir.isDirectory) {
                throw IllegalStateException("المجلد غير موجود")
            }
            val children = dir.listFiles()
                ?: throw IllegalStateException("تعذرت قراءة محتويات المجلد — تحقق من صلاحيات التخزين")
            val mapped = children
                .asSequence()
                .filter { showHidden || !it.isHidden }
                .map { it.toFileItem(showHidden) }
                .toList()

            sortItems(mapped, sortField, sortOrder)
        }
    }

    suspend fun listDirectoryFoldersOnly(
        path: String,
        showHidden: Boolean,
    ): List<FileItem> = withContext(Dispatchers.IO) {
        val dir = File(path)
        val children = dir.listFiles() ?: return@withContext emptyList()
        children
            .asSequence()
            .filter { it.isDirectory && (showHidden || !it.isHidden) }
            .map { it.toFileItem(showHidden) }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
            .toList()
    }

    suspend fun searchFiles(
        rootPath: String,
        query: String,
        showHidden: Boolean,
        maxResults: Int = 200,
    ): List<FileItem> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val root = File(rootPath)
        if (!root.exists() || !root.isDirectory) return@withContext emptyList()
        val q = query.trim().lowercase(Locale.ROOT)
        val results = mutableListOf<FileItem>()
        val queue = ArrayDeque<File>()
        queue.add(root)

        while (queue.isNotEmpty() && results.size < maxResults) {
            val current = queue.removeFirst()
            val children = current.listFiles() ?: continue
            for (child in children) {
                if (!showHidden && child.isHidden) continue
                if (child.name.lowercase(Locale.ROOT).contains(q)) {
                    results.add(child.toFileItem(showHidden))
                    if (results.size >= maxResults) break
                }
                if (child.isDirectory && child.canRead()) {
                    queue.add(child)
                }
            }
        }
        results.sortedWith(compareBy<FileItem> { !it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) })
    }

    suspend fun createFolder(parentPath: String, name: String): Result<File> =
        engine.createFolder(parentPath, name)

    suspend fun createFile(parentPath: String, name: String, content: String = ""): Result<File> =
        engine.createFile(parentPath, name, content)

    suspend fun renameItem(path: String, newName: String): Result<File> =
        engine.renameItem(path, newName)

    suspend fun copyItems(
        sourcePaths: List<String>,
        targetDirPath: String,
        isCancelled: () -> Boolean = { false },
        conflictResolver: ConflictResolver = { com.example.model.ConflictDecision(com.example.model.ConflictResolution.KEEP_BOTH) },
        onProgress: (com.example.model.OperationProgress) -> Unit = {},
    ): com.example.model.BatchOperationResult =
        engine.copyBatch(sourcePaths, targetDirPath, isCancelled, conflictResolver, onProgress)

    suspend fun moveItems(
        sourcePaths: List<String>,
        targetDirPath: String,
        isCancelled: () -> Boolean = { false },
        conflictResolver: ConflictResolver = { com.example.model.ConflictDecision(com.example.model.ConflictResolution.KEEP_BOTH) },
        onProgress: (com.example.model.OperationProgress) -> Unit = {},
    ): com.example.model.BatchOperationResult =
        engine.moveBatch(sourcePaths, targetDirPath, isCancelled, conflictResolver, onProgress)

    suspend fun deleteItems(
        paths: List<String>,
        protectedRoots: Set<String> = emptySet(),
        isCancelled: () -> Boolean = { false },
        onProgress: (com.example.model.OperationProgress) -> Unit = {},
    ): com.example.model.BatchOperationResult =
        engine.deleteBatch(paths, protectedRoots, isCancelled, onProgress)

    suspend fun compressToZip(sourcePaths: List<String>, destZipPath: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val destFile = resolveUniqueDestination(
                    File(destZipPath).parentFile!!,
                    File(destZipPath).name,
                )
                ZipOutputStream(BufferedOutputStream(FileOutputStream(destFile))).use { zos ->
                    for (path in sourcePaths) {
                        val file = File(path)
                        if (file.exists()) {
                            zipEntryRecursive(file, file.name, zos)
                        }
                    }
                }
                destFile
            }
        }

    suspend fun extractZip(zipPath: String, destDirPath: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val zipFile = File(zipPath)
                val baseDir = File(destDirPath)
                val targetFolder = resolveUniqueDestination(baseDir, zipFile.nameWithoutExtension)
                if (!targetFolder.mkdirs()) throw IllegalStateException("تعذر إنشاء مجلد الاستخراج")
                val targetCanonical = targetFolder.canonicalPath

                ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                    var entry = zis.nextEntry
                    val buffer = ByteArray(8192)
                    while (entry != null) {
                        val outFile = File(targetFolder, entry.name)
                        // Guard against Zip Slip path traversal
                        if (!outFile.canonicalPath.startsWith(targetCanonical + File.separator) &&
                            outFile.canonicalPath != targetCanonical
                        ) {
                            throw SecurityException("مسار غير آمن داخل الأرشيف")
                        }
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos ->
                                var len: Int
                                while (zis.read(buffer).also { len = it } > 0) {
                                    fos.write(buffer, 0, len)
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
                targetFolder
            }
        }

    suspend fun getFileDetails(path: String): Result<FileDetails> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(path)
            if (!file.exists()) throw IllegalStateException("الملف غير موجود")
            val item = file.toFileItem(showHidden = true)
            var totalSize = 0L
            var folders = 0
            var files = 0
            if (file.isDirectory) {
                file.walkTopDown().forEach { entry ->
                    if (entry != file) {
                        if (entry.isDirectory) folders++ else {
                            files++
                            totalSize += entry.length()
                        }
                    }
                }
            } else {
                totalSize = file.length()
                files = 1
            }
            FileDetails(
                item = item,
                totalSizeBytes = totalSize,
                folderCount = folders,
                fileCount = files,
                mimeType = FileFormatters.getMimeType(file),
            )
        }
    }

    fun buildFileItem(file: File, showHidden: Boolean = false): FileItem = file.toFileItem(showHidden)

    private fun File.toFileItem(showHidden: Boolean): FileItem {
        val isDir = isDirectory
        val ext = if (isDir) "" else FileCategory.extractCompoundExtension(name)
        val count = if (isDir) {
            listFiles()?.count { showHidden || !it.isHidden } ?: 0
        } else {
            0
        }
        val mimeHint = if (!isDir && (ext.isEmpty() || FileCategory.fromExtension(ext, false) == FileCategory.UNKNOWN)) {
            runCatching { java.net.URLConnection.guessContentTypeFromName(name) }.getOrNull()
        } else {
            null
        }
        return FileItem(
            path = absolutePath,
            name = name,
            isDirectory = isDir,
            sizeBytes = if (isDir) 0L else length(),
            lastModifiedMillis = lastModified(),
            childCount = count,
            extension = ext,
            category = FileCategory.fromNameAndMime(name, isDir, mimeHint),
            isHidden = isHidden || name.startsWith("."),
            isReadable = canRead(),
            isWritable = canWrite(),
        )
    }

    private fun sortItems(
        items: List<FileItem>,
        field: SortField,
        order: SortOrder,
    ): List<FileItem> {
        val baseComparator: Comparator<FileItem> = when (field) {
            SortField.NAME -> compareBy { it.name.lowercase(Locale.ROOT) }
            SortField.DATE -> compareBy { it.lastModifiedMillis }
            SortField.SIZE -> compareBy { it.sizeBytes }
            SortField.TYPE -> compareBy<FileItem> { it.extension.lowercase(Locale.ROOT) }
                .thenBy { it.name.lowercase(Locale.ROOT) }
        }
        val directionalComparator = if (order == SortOrder.ASC) baseComparator else baseComparator.reversed()
        return items.sortedWith(compareBy<FileItem> { !it.isDirectory }.then(directionalComparator))
    }

    private fun resolveUniqueDestination(targetDir: File, originalName: String): File {
        var candidate = File(targetDir, originalName)
        if (!candidate.exists()) return candidate
        val dotIndex = originalName.lastIndexOf('.')
        val base = if (dotIndex > 0) originalName.substring(0, dotIndex) else originalName
        val ext = if (dotIndex > 0) originalName.substring(dotIndex) else ""
        var index = 1
        while (candidate.exists()) {
            candidate = File(targetDir, "$base ($index)$ext")
            index++
        }
        return candidate
    }

    private fun copyRecursivelySafe(src: File, dest: File) {
        if (src.isDirectory) {
            if (!dest.exists()) dest.mkdirs()
            src.listFiles()?.forEach { child ->
                copyRecursivelySafe(child, File(dest, child.name))
            }
        } else {
            dest.parentFile?.mkdirs()
            src.inputStream().use { input ->
                dest.outputStream().use { output ->
                    input.copyTo(output, bufferSize = 16384)
                }
            }
        }
    }

    private fun zipEntryRecursive(file: File, entryName: String, zos: ZipOutputStream) {
        if (file.isDirectory) {
            val dirEntry = if (entryName.endsWith("/")) entryName else "$entryName/"
            zos.putNextEntry(ZipEntry(dirEntry))
            zos.closeEntry()
            file.listFiles()?.forEach { child ->
                zipEntryRecursive(child, "$entryName/${child.name}", zos)
            }
        } else {
            zos.putNextEntry(ZipEntry(entryName))
            BufferedInputStream(FileInputStream(file)).use { bis ->
                bis.copyTo(zos, bufferSize = 16384)
            }
            zos.closeEntry()
        }
    }

    private fun readStatFs(path: String): Pair<Long, Long> {
        return try {
            val stat = StatFs(path)
            stat.totalBytes to stat.availableBytes
        } catch (_: Exception) {
            0L to 0L
        }
    }
}
