package com.smartfilemaster.pro.data

import androidx.annotation.StringRes
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.util.AppLanguage
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.storage.StorageManager
import com.smartfilemaster.pro.model.AppStorageSummary
import com.smartfilemaster.pro.model.CategoryBreakdownItem
import com.smartfilemaster.pro.model.DirectorySizeEntry
import com.smartfilemaster.pro.model.FileCategory
import com.smartfilemaster.pro.model.InaccessibleLocation
import com.smartfilemaster.pro.model.LargeFileEntry
import com.smartfilemaster.pro.model.StorageAnalysisResult
import com.smartfilemaster.pro.model.StorageBucket
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.model.StorageScanProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.PriorityQueue

class StorageAnalyzer(
    private val io: FileIoAdapter = LocalFileIoAdapter(),
    private val recycleBinManager: RecycleBinManager = RecycleBinManager(io),
) {
    private fun message(context: Context?, @StringRes id: Int, fallback: String): String =
        context?.let { AppLanguage.localizedContext(it).getString(id) } ?: fallback

    companion object {
        private const val MAX_LARGEST_DIRS = 50
        private const val MAX_LARGEST_FILES = 100
        private const val MAX_LARGE_CANDIDATES = 1500
        private const val LARGE_CANDIDATE_FLOOR_BYTES = 1L * 1024L * 1024L // 1 MB
        private val VIRTUAL_ROOT_PREFIXES = listOf("/proc", "/sys", "/dev", "/acct")
    }

    suspend fun analyzeVolume(
        volume: StorageRoot,
        context: Context? = null,
        isCancelled: () -> Boolean = { false },
        onProgress: (StorageScanProgress) -> Unit = {},
    ): StorageAnalysisResult = withContext(Dispatchers.IO) {
        val startMillis = System.currentTimeMillis()
        val rootDir = File(volume.path)
        val usedVolumeBytes = (volume.totalBytes - volume.availableBytes).coerceAtLeast(0L)

        val bucketBytes = LongArray(StorageBucket.entries.size)
        val bucketCounts = IntArray(StorageBucket.entries.size)
        val inaccessible = mutableListOf<InaccessibleLocation>()

        val topDirs = PriorityQueue<DirectorySizeEntry>(compareBy { it.totalBytes })
        val topFiles = PriorityQueue<LargeFileEntry>(compareBy { it.sizeBytes })
        val largeCandidates = PriorityQueue<LargeFileEntry>(compareBy { it.sizeBytes })

        var scannedFiles = 0
        var scannedDirs = 0
        var scannedBytes = 0L
        var cancelled = false

        val (recycleBinBytes, recycleBinCount) = recycleBinManager.getTrashStats(listOf(volume))

        if (!volume.isAccessible || !io.exists(rootDir) || !io.isDirectory(rootDir) || !io.canRead(rootDir)) {
            inaccessible.add(InaccessibleLocation(volume.path, message(context, R.string.engine_scan_dir_unavailable, "المجلد غير قابل للقراءة أو غير متاح")))
            return@withContext StorageAnalysisResult(
                volume = volume,
                totalVolumeBytes = volume.totalBytes,
                usedVolumeBytes = usedVolumeBytes,
                availableVolumeBytes = volume.availableBytes,
                scannedFilesBytes = 0L,
                recycleBinBytes = recycleBinBytes,
                recycleBinItemCount = recycleBinCount,
                totalScannedFiles = 0,
                totalScannedDirectories = 0,
                categoryBreakdowns = StorageBucket.entries.map {
                    CategoryBreakdownItem(it, 0L, 0, 0f, 0f)
                },
                largestDirectories = emptyList(),
                largestFiles = emptyList(),
                allLargeCandidates = emptyList(),
                appStorageSummary = readReliableAppStorage(context, volume),
                inaccessibleLocations = inaccessible,
                isIncomplete = true,
                wasCancelled = false,
                scanDurationMillis = System.currentTimeMillis() - startMillis,
            )
        }

        // Iterative DFS post-order aggregation using explicit frames for bounded stack & memory
        class DirFrame(
            val dir: File,
            var children: List<File>? = null,
            var childIndex: Int = 0,
            var totalBytes: Long = 0L,
            var fileCount: Int = 0,
            var folderCount: Int = 0,
        )

        val stack = ArrayDeque<DirFrame>()
        stack.addLast(DirFrame(rootDir))

        while (stack.isNotEmpty()) {
            if (isCancelled()) {
                cancelled = true
                break
            }

            val frame = stack.last()
            if (frame.children == null) {
                val pathStr = frame.dir.absolutePath
                if (isVirtualPath(pathStr) || io.isSymbolicLink(frame.dir) || RecycleBinManager.isInsideTrash(pathStr)) {
                    stack.removeLast()
                    continue
                }
                val listed = io.listFilesStrict(frame.dir)
                if (listed == null) {
                    inaccessible.add(InaccessibleLocation(pathStr, message(context, R.string.engine_scan_dir_contents, "تعذر قراءة محتويات المجلد")))
                    stack.removeLast()
                    continue
                }
                scannedDirs++
                frame.children = listed
            }

            val children = frame.children!!
            if (frame.childIndex < children.size) {
                val child = children[frame.childIndex++]
                val childPath = child.absolutePath
                if (io.isSymbolicLink(child) || isVirtualPath(childPath) || RecycleBinManager.isInsideTrash(childPath)) {
                    continue
                }
                if (io.isDirectory(child)) {
                    frame.folderCount++
                    stack.addLast(DirFrame(child))
                } else if (io.isFile(child)) {
                    val size = io.length(child).coerceAtLeast(0L)
                    val category = FileCategory.fromNameAndMime(child.name, isDirectory = false)
                    val bucket = StorageBucket.fromCategory(category)
                    bucketBytes[bucket.ordinal] += size
                    bucketCounts[bucket.ordinal]++

                    scannedFiles++
                    scannedBytes += size
                    frame.totalBytes += size
                    frame.fileCount++

                    if (size >= LARGE_CANDIDATE_FLOOR_BYTES || topFiles.size < MAX_LARGEST_FILES || size > (topFiles.peek()?.sizeBytes ?: 0L)) {
                        val ext = FileCategory.extractCompoundExtension(child.name)
                        val entry = LargeFileEntry(
                            path = childPath,
                            name = child.name,
                            parentPath = child.parentFile?.absolutePath ?: "",
                            sizeBytes = size,
                            lastModifiedMillis = io.lastModified(child),
                            extension = ext,
                            category = category,
                            bucket = bucket,
                        )
                        offerBounded(topFiles, entry, MAX_LARGEST_FILES) { it.sizeBytes }
                        if (size >= LARGE_CANDIDATE_FLOOR_BYTES) {
                            offerBounded(largeCandidates, entry, MAX_LARGE_CANDIDATES) { it.sizeBytes }
                        }
                    }

                    if (scannedFiles % 200 == 0) {
                        onProgress(
                            StorageScanProgress(
                                scannedFiles = scannedFiles,
                                scannedDirectories = scannedDirs,
                                scannedBytes = scannedBytes,
                                currentPath = childPath,
                            )
                        )
                    }
                }
            } else {
                // Finished directory: propagate size up to parent (without double-counting in category totals)
                stack.removeLast()
                if (stack.isNotEmpty()) {
                    val parent = stack.last()
                    parent.totalBytes += frame.totalBytes
                    parent.fileCount += frame.fileCount
                    parent.folderCount += frame.folderCount
                }
                if (frame.dir != rootDir && frame.totalBytes > 0L) {
                    val dirEntry = DirectorySizeEntry(
                        path = frame.dir.absolutePath,
                        name = frame.dir.name,
                        totalBytes = frame.totalBytes,
                        fileCount = frame.fileCount,
                        folderCount = frame.folderCount,
                    )
                    offerBounded(topDirs, dirEntry, MAX_LARGEST_DIRS) { it.totalBytes }
                }
            }
        }

        val breakdowns = StorageBucket.entries.map { bucket ->
            val bytes = bucketBytes[bucket.ordinal]
            val count = bucketCounts[bucket.ordinal]
            val pctUsed = if (usedVolumeBytes > 0L) (bytes.toFloat() / usedVolumeBytes.toFloat() * 100f).coerceIn(0f, 100f) else 0f
            val pctScanned = if (scannedBytes > 0L) (bytes.toFloat() / scannedBytes.toFloat() * 100f).coerceIn(0f, 100f) else 0f
            CategoryBreakdownItem(
                bucket = bucket,
                totalBytes = bytes,
                fileCount = count,
                percentageOfUsed = pctUsed,
                percentageOfScanned = pctScanned,
            )
        }.sortedByDescending { it.totalBytes }

        StorageAnalysisResult(
            volume = volume,
            totalVolumeBytes = volume.totalBytes,
            usedVolumeBytes = usedVolumeBytes,
            availableVolumeBytes = volume.availableBytes,
            scannedFilesBytes = scannedBytes,
            recycleBinBytes = recycleBinBytes,
            recycleBinItemCount = recycleBinCount,
            totalScannedFiles = scannedFiles,
            totalScannedDirectories = scannedDirs,
            categoryBreakdowns = breakdowns,
            largestDirectories = topDirs.toList().sortedByDescending { it.totalBytes },
            largestFiles = topFiles.toList().sortedByDescending { it.sizeBytes },
            allLargeCandidates = largeCandidates.toList().sortedByDescending { it.sizeBytes },
            appStorageSummary = readReliableAppStorage(context, volume),
            inaccessibleLocations = inaccessible,
            isIncomplete = inaccessible.isNotEmpty() || cancelled,
            wasCancelled = cancelled,
            scanDurationMillis = System.currentTimeMillis() - startMillis,
        )
    }

    private fun readReliableAppStorage(context: Context?, volume: StorageRoot): AppStorageSummary? {
        if (context == null || volume.isRemovable || volume.isAppPrivate) return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return AppStorageSummary(
                isReliable = false,
                totalAppBytes = 0L,
                appCount = 0,
                note = message(context, R.string.engine_scan_stats_api, "إحصائيات تخزين التطبيقات الدقيقة تتطلب Android 8.0 أو أحدث"),
            )
        }
        return runCatching {
            val statsManager = context.getSystemService(Context.STORAGE_STATS_SERVICE) as? StorageStatsManager
                ?: return@runCatching null
            val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
                ?: return@runCatching null
            val uuid = StorageManager.UUID_DEFAULT
            val pm = context.packageManager
            val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }
            var totalAppBytes = 0L
            var counted = 0
            val userHandle = android.os.Process.myUserHandle()
            for (app in packages) {
                val stats = runCatching { statsManager.queryStatsForPackage(uuid, app.packageName, userHandle) }.getOrNull()
                if (stats != null) {
                    totalAppBytes += stats.appBytes + stats.dataBytes
                    counted++
                }
            }
            if (counted == 0) {
                AppStorageSummary(
                    isReliable = false,
                    totalAppBytes = 0L,
                    appCount = 0,
                    note = message(context, R.string.engine_scan_stats_perm, "إحصائيات التطبيقات غير متاحة بدون إذن استخدام التطبيقات"),
                )
            } else {
                AppStorageSummary(
                    isReliable = true,
                    totalAppBytes = totalAppBytes,
                    appCount = counted,
                    note = null,
                )
            }
        }.getOrElse {
            AppStorageSummary(
                isReliable = false,
                totalAppBytes = 0L,
                appCount = 0,
                note = message(context, R.string.engine_scan_stats_failed, "تعذر قراءة إحصائيات تخزين التطبيقات من النظام"),
            )
        }
    }

    private inline fun <T> offerBounded(
        pq: PriorityQueue<T>,
        item: T,
        maxSize: Int,
        crossinline keySelector: (T) -> Long,
    ) {
        if (pq.size < maxSize) {
            pq.offer(item)
        } else {
            val min = pq.peek()
            if (min != null && keySelector(item) > keySelector(min)) {
                pq.poll()
                pq.offer(item)
            }
        }
    }

    private fun isVirtualPath(path: String): Boolean {
        val norm = path.replace('\\', '/')
        return VIRTUAL_ROOT_PREFIXES.any { norm == it || norm.startsWith("$it/") }
    }
}
