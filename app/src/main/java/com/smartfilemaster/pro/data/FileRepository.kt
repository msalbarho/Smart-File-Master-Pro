package com.smartfilemaster.pro.data

import com.smartfilemaster.pro.util.AppLanguage

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import androidx.core.content.ContextCompat
import com.smartfilemaster.pro.model.FileCategory
import com.smartfilemaster.pro.model.FileDetails
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.RecoveryReport
import com.smartfilemaster.pro.model.SortField
import com.smartfilemaster.pro.model.SortOrder
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.util.FileFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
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
        journalStore = FileTransactionJournalStore(
            journalDir = File(context.filesDir, "sfm_journal"),
            messageContext = context,
        ),
        messageContext = context,
    ),
    val recycleBinManager: RecycleBinManager = RecycleBinManager(messageContext = context),
) {
    private fun appString(@androidx.annotation.StringRes id: Int, vararg args: Any): String =
        AppLanguage.localizedContext(context).getString(id, *args)

    private val archiveManager = ArchiveManager(messageContext = context)

    suspend fun recoverInterruptedTransactions(): RecoveryReport =
        engine.recoverInterruptedTransactions()

    suspend fun recoverInterruptedTrashOperations(
        roots: List<StorageRoot>,
    ): com.smartfilemaster.pro.model.TrashRecoveryReport =
        recycleBinManager.recoverInterruptedTrashOperations(roots)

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
        val localized = AppLanguage.localizedContext(context)
        val roots = mutableListOf<StorageRoot>()
        val seenPaths = mutableSetOf<String>()

        val primary = Environment.getExternalStorageDirectory()
        if (primary != null) {
            val (total, avail) = readStatFs(primary.absolutePath)
            roots.add(
                StorageRoot(
                    id = "internal",
                    title = localized.getString(com.smartfilemaster.pro.R.string.internal_storage),
                    path = primary.absolutePath,
                    isAccessible = primary.isDirectory && primary.canRead(),
                    isReadOnly = !primary.canWrite(),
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
                if (dir != null && seenPaths.add(dir.absolutePath)) {
                    val mounted = vol.state == Environment.MEDIA_MOUNTED ||
                        vol.state == Environment.MEDIA_MOUNTED_READ_ONLY
                    val (total, avail) = if (mounted) readStatFs(dir.absolutePath) else 0L to 0L
                    // The system description is the only public label identifying the medium.
                    val label = vol.getDescription(localized)
                    roots.add(
                        StorageRoot(
                            id = "vol_${dir.name}",
                            title = label,
                            isAccessible = mounted && dir.isDirectory && dir.canRead(),
                            isReadOnly = vol.state == Environment.MEDIA_MOUNTED_READ_ONLY || !dir.canWrite(),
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
                                title = localized.getString(com.smartfilemaster.pro.R.string.device_storage_removable),
                                isAccessible = volumeRoot.canRead(),
                                isReadOnly = !volumeRoot.canWrite(),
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
                    title = localized.getString(com.smartfilemaster.pro.R.string.ui_app_workspace),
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
                throw IllegalStateException(appString(com.smartfilemaster.pro.R.string.file_repo_folder_missing))
            }
            val children = dir.listFiles()
                ?: throw IllegalStateException(appString(com.smartfilemaster.pro.R.string.file_repo_folder_unreadable))
            val mapped = children
                .asSequence()
                .filter { !RecycleBinManager.isInsideTrash(it.absolutePath) && (showHidden || !it.isHidden) }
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
        val io = LocalFileIoAdapter()
        children
            .asSequence()
            .filter {
                it.isDirectory &&
                    !io.isSymbolicLink(it) &&
                    !RecycleBinManager.isInsideTrash(it.absolutePath) &&
                    (showHidden || (!it.isHidden && !it.name.startsWith(".")))
            }
            .map { it.toFileItem(showHidden, countChildren = false) }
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
                if (RecycleBinManager.isInsideTrash(child.absolutePath)) continue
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
        conflictResolver: ConflictResolver = { com.smartfilemaster.pro.model.ConflictDecision(com.smartfilemaster.pro.model.ConflictResolution.KEEP_BOTH) },
        onProgress: (com.smartfilemaster.pro.model.OperationProgress) -> Unit = {},
    ): com.smartfilemaster.pro.model.BatchOperationResult =
        engine.copyBatch(sourcePaths, targetDirPath, isCancelled, conflictResolver, onProgress)

    suspend fun moveItems(
        sourcePaths: List<String>,
        targetDirPath: String,
        isCancelled: () -> Boolean = { false },
        conflictResolver: ConflictResolver = { com.smartfilemaster.pro.model.ConflictDecision(com.smartfilemaster.pro.model.ConflictResolution.KEEP_BOTH) },
        onProgress: (com.smartfilemaster.pro.model.OperationProgress) -> Unit = {},
    ): com.smartfilemaster.pro.model.BatchOperationResult =
        engine.moveBatch(sourcePaths, targetDirPath, isCancelled, conflictResolver, onProgress)

    suspend fun deleteItems(
        paths: List<String>,
        protectedRoots: Set<String> = emptySet(),
        isCancelled: () -> Boolean = { false },
        onProgress: (com.smartfilemaster.pro.model.OperationProgress) -> Unit = {},
    ): com.smartfilemaster.pro.model.BatchOperationResult =
        engine.deleteBatch(paths, protectedRoots, isCancelled, onProgress)

    suspend fun moveToTrash(
        paths: List<String>,
        storageRoots: List<StorageRoot>,
        protectedRoots: Set<String> = emptySet(),
        isCancelled: () -> Boolean = { false },
    ): com.smartfilemaster.pro.model.TrashMoveResult =
        recycleBinManager.moveToTrash(paths, storageRoots, protectedRoots, isCancelled)

    suspend fun compressToZip(
        sourcePaths: List<String>,
        destZipPath: String,
        isCancelled: () -> Boolean = { false },
        onProgress: (com.smartfilemaster.pro.model.OperationProgress) -> Unit = {},
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching { archiveManager.createZip(sourcePaths, destZipPath, { isCancelled() || !isActive }, onProgress) }
    }

    suspend fun listArchiveEntries(archivePath: String, password: String? = null): Result<List<ArchiveEntry>> =
        withContext(Dispatchers.IO) {
            runCatching { archiveManager.listEntries(archivePath, password) { !isActive } }
        }

    suspend fun extractArchive(
        archivePath: String,
        destDirPath: String,
        selectedEntries: Set<String>? = null,
        password: String? = null,
        isCancelled: () -> Boolean = { false },
        onProgress: (com.smartfilemaster.pro.model.OperationProgress) -> Unit = {},
        maxSelectedBytes: Long? = null,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            archiveManager.extract(archivePath, destDirPath, selectedEntries, password, { isCancelled() || !isActive }, onProgress, maxSelectedBytes)
        }
    }

    suspend fun extractZip(zipPath: String, destDirPath: String): Result<File> =
        extractArchive(zipPath, destDirPath)

    suspend fun getFileDetails(path: String): Result<FileDetails> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(path)
            if (!file.exists()) throw IllegalStateException(appString(com.smartfilemaster.pro.R.string.file_repo_file_missing))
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

    private fun File.toFileItem(showHidden: Boolean, countChildren: Boolean = true): FileItem {
        val isDir = isDirectory
        val ext = if (isDir) "" else FileCategory.extractCompoundExtension(name)
        val count = if (isDir && countChildren) {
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
