package com.smartfilemaster.pro.data

import android.content.Context
import androidx.annotation.StringRes
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.util.AppLanguage
import com.smartfilemaster.pro.model.DuplicateDeletionValidation
import com.smartfilemaster.pro.model.DuplicateFileEntry
import com.smartfilemaster.pro.model.DuplicateGroup
import com.smartfilemaster.pro.model.DuplicateScanPhase
import com.smartfilemaster.pro.model.DuplicateScanProgress
import com.smartfilemaster.pro.model.DuplicateScanResult
import com.smartfilemaster.pro.model.InaccessibleLocation
import com.smartfilemaster.pro.model.StorageRoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

class DuplicateFinder(
    private val io: FileIoAdapter = LocalFileIoAdapter(),
    private val messageContext: Context? = null,
) {
    private fun message(@StringRes id: Int, fallback: String): String =
        messageContext?.let { AppLanguage.localizedContext(it).getString(id) } ?: fallback

    companion object {
        private const val PARTIAL_CHUNK_BYTES = 8 * 1024 // 8 KB head + 8 KB tail
        private const val SMALL_FILE_THRESHOLD = PARTIAL_CHUNK_BYTES * 2L
        private val VIRTUAL_ROOT_PREFIXES = listOf("/proc", "/sys", "/dev", "/acct")
    }

    suspend fun findDuplicates(
        roots: List<StorageRoot>,
        minSizeBytes: Long = 1L,
        isCancelled: () -> Boolean = { false },
        onProgress: (DuplicateScanProgress) -> Unit = {},
    ): DuplicateScanResult = withContext(Dispatchers.IO) {
        val startMillis = System.currentTimeMillis()
        val inaccessible = mutableListOf<InaccessibleLocation>()
        val sizeBuckets = HashMap<Long, MutableList<File>>()
        val seenCanonicalPaths = HashSet<String>()
        var collectedCount = 0
        var cancelled = false

        onProgress(DuplicateScanProgress(DuplicateScanPhase.COLLECTING_FILES, 0, 0, "", 0))

        // Stage 1: Collect regular files and group by size
        for (root in roots) {
            if (isCancelled()) {
                cancelled = true
                break
            }
            val rootFile = File(root.path)
            if (!root.isAccessible || !io.exists(rootFile) || !io.isDirectory(rootFile) || !io.canRead(rootFile)) {
                inaccessible.add(InaccessibleLocation(root.path, message(R.string.engine_duplicate_root, "وحدة التخزين غير متاحة للقراءة")))
                continue
            }

            val stack = ArrayDeque<File>()
            stack.addLast(rootFile)
            while (stack.isNotEmpty()) {
                if (isCancelled()) {
                    cancelled = true
                    break
                }
                val dir = stack.removeLast()
                val dirPath = dir.absolutePath
                if (io.isSymbolicLink(dir) || isVirtualPath(dirPath) || RecycleBinManager.isInsideTrash(dirPath)) {
                    continue
                }
                val children = io.listFilesStrict(dir)
                if (children == null) {
                    inaccessible.add(InaccessibleLocation(dirPath, message(R.string.engine_scan_dir_contents, "تعذر قراءة محتويات المجلد")))
                    continue
                }
                for (child in children) {
                    if (isCancelled()) {
                        cancelled = true
                        break
                    }
                    val childPath = child.absolutePath
                    if (io.isSymbolicLink(child) || isVirtualPath(childPath) || RecycleBinManager.isInsideTrash(childPath)) {
                        continue
                    }
                    if (io.isDirectory(child)) {
                        stack.addLast(child)
                    } else if (io.isFile(child)) {
                        val size = io.length(child)
                        if (size >= minSizeBytes) {
                            val canon = io.canonicalPathStrict(child) ?: childPath
                            if (seenCanonicalPaths.add(canon)) {
                                sizeBuckets.getOrPut(size) { mutableListOf() }.add(child)
                                collectedCount++
                                if (collectedCount % 250 == 0) {
                                    onProgress(
                                        DuplicateScanProgress(
                                            phase = DuplicateScanPhase.GROUPING_BY_SIZE,
                                            processedFiles = collectedCount,
                                            totalCandidateFiles = collectedCount,
                                            currentPath = childPath,
                                            groupsFound = 0,
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (cancelled) {
            return@withContext DuplicateScanResult(
                groups = emptyList(),
                totalDuplicateFiles = 0,
                totalRecoverableBytes = 0L,
                inaccessibleLocations = inaccessible,
                isIncomplete = true,
                wasCancelled = true,
                scanDurationMillis = System.currentTimeMillis() - startMillis,
            )
        }

        // Filter to sizes with >= 2 candidates
        val sizeCandidates = sizeBuckets.filterValues { it.size >= 2 }
        val totalPartialCandidates = sizeCandidates.values.sumOf { it.size }
        var partialProcessed = 0

        // Stage 2: Partial fingerprint (head + tail) for large candidates
        val partialGroups = HashMap<String, MutableList<File>>()
        val directFullCandidates = mutableListOf<Pair<Long, List<File>>>()

        for ((size, files) in sizeCandidates) {
            if (isCancelled()) {
                cancelled = true
                break
            }
            if (size <= SMALL_FILE_THRESHOLD) {
                directFullCandidates.add(size to files)
                partialProcessed += files.size
                continue
            }
            for (file in files) {
                if (isCancelled()) {
                    cancelled = true
                    break
                }
                val partialHash = computePartialFingerprint(file, size)
                if (partialHash != null) {
                    partialGroups.getOrPut("$size:$partialHash") { mutableListOf() }.add(file)
                }
                partialProcessed++
                if (partialProcessed % 50 == 0) {
                    onProgress(
                        DuplicateScanProgress(
                            phase = DuplicateScanPhase.PARTIAL_HASHING,
                            processedFiles = partialProcessed,
                            totalCandidateFiles = totalPartialCandidates,
                            currentPath = file.absolutePath,
                            groupsFound = 0,
                        )
                    )
                }
            }
        }

        if (cancelled) {
            return@withContext DuplicateScanResult(
                groups = emptyList(),
                totalDuplicateFiles = 0,
                totalRecoverableBytes = 0L,
                inaccessibleLocations = inaccessible,
                isIncomplete = true,
                wasCancelled = true,
                scanDurationMillis = System.currentTimeMillis() - startMillis,
            )
        }

        // Stage 3: Full SHA-256 hash on remaining candidate groups
        val fullCandidateLists = mutableListOf<Pair<Long, List<File>>>()
        fullCandidateLists.addAll(directFullCandidates)
        for ((key, list) in partialGroups) {
            if (list.size >= 2) {
                val size = key.substringBefore(':').toLongOrNull() ?: 0L
                fullCandidateLists.add(size to list)
            }
        }

        val totalFullCandidates = fullCandidateLists.sumOf { it.second.size }
        var fullProcessed = 0
        val shaGroups = HashMap<String, MutableList<DuplicateFileEntry>>()

        for ((size, files) in fullCandidateLists) {
            if (isCancelled()) {
                cancelled = true
                break
            }
            for (file in files) {
                if (isCancelled()) {
                    cancelled = true
                    break
                }
                val sha = io.computeSha256(file, isCancelled)
                if (sha != null) {
                    val canon = io.canonicalPathStrict(file) ?: file.absolutePath
                    val physId = resolvePhysicalIdentity(file, canon)
                    val entry = DuplicateFileEntry(
                        path = file.absolutePath,
                        name = file.name,
                        parentPath = file.parentFile?.absolutePath ?: "",
                        sizeBytes = size,
                        lastModifiedMillis = io.lastModified(file),
                        canonicalPath = canon,
                        sha256 = sha,
                        physicalIdentity = physId,
                    )
                    shaGroups.getOrPut("$size:$sha") { mutableListOf() }.add(entry)
                }
                fullProcessed++
                onProgress(
                    DuplicateScanProgress(
                        phase = DuplicateScanPhase.FULL_HASHING,
                        processedFiles = fullProcessed,
                        totalCandidateFiles = totalFullCandidates,
                        currentPath = file.absolutePath,
                        groupsFound = shaGroups.count { it.value.size >= 2 },
                    )
                )
            }
        }

        val finalGroups = shaGroups.entries
            .mapNotNull { (key, entries) ->
                // Deduplicate same physical file references if any
                val distinctPhysical = entries.distinctBy { it.physicalIdentity }
                if (distinctPhysical.size < 2) return@mapNotNull null
                val size = distinctPhysical.first().sizeBytes
                val sha = distinctPhysical.first().sha256
                val recoverable = size * (distinctPhysical.size - 1).toLong()
                DuplicateGroup(
                    groupId = key,
                    sizeBytes = size,
                    sha256 = sha,
                    files = distinctPhysical.sortedBy { it.path },
                    recoverableBytes = recoverable,
                )
            }
            .sortedByDescending { it.recoverableBytes }

        DuplicateScanResult(
            groups = finalGroups,
            totalDuplicateFiles = finalGroups.sumOf { it.files.size },
            totalRecoverableBytes = finalGroups.sumOf { it.recoverableBytes },
            inaccessibleLocations = inaccessible,
            isIncomplete = inaccessible.isNotEmpty() || cancelled,
            wasCancelled = cancelled,
            scanDurationMillis = System.currentTimeMillis() - startMillis,
        )
    }

    /**
     * Revalidates selected entries before deletion:
     * 1. Always preserves at least one verified copy per duplicate group.
     * 2. Re-verifies file existence, size, modification timestamp, and SHA-256 content equality.
     */
    suspend fun revalidateBeforeDeletion(
        selectedPaths: Set<String>,
        groups: List<DuplicateGroup>,
        isCancelled: () -> Boolean = { false },
    ): DuplicateDeletionValidation = withContext(Dispatchers.IO) {
        val validToDelete = mutableListOf<DuplicateFileEntry>()
        val skippedChangedOrMissing = mutableListOf<Pair<DuplicateFileEntry, String>>()
        val preservedCopies = mutableListOf<DuplicateFileEntry>()

        for (group in groups) {
            if (isCancelled()) break
            val selectedInGroup = group.files.filter { it.path in selectedPaths }
            if (selectedInGroup.isEmpty()) continue

            val unselectedInGroup = group.files.filter { it.path !in selectedPaths }

            // Verify that at least one copy in the group remains valid & preserved
            var hasVerifiedPreserved = false
            for (candidateKeep in unselectedInGroup) {
                if (verifyEntryMatchesDisk(candidateKeep, isCancelled) == null) {
                    preservedCopies.add(candidateKeep)
                    hasVerifiedPreserved = true
                    break
                }
            }

            val candidatesToCheck = if (hasVerifiedPreserved) {
                selectedInGroup
            } else {
                // Must preserve at least one verified copy from selectedInGroup!
                var keptOne: DuplicateFileEntry? = null
                for (candidate in selectedInGroup) {
                    if (verifyEntryMatchesDisk(candidate, isCancelled) == null) {
                        keptOne = candidate
                        preservedCopies.add(candidate)
                        break
                    }
                }
                if (keptOne == null) {
                    // None of the files in this group are verifiable anymore; skip all
                    for (entry in selectedInGroup) {
                        skippedChangedOrMissing.add(entry to message(R.string.engine_duplicate_no_copy, "لا توجد نسخة سليمة مؤكدة للحفاظ عليها"))
                    }
                    emptyList()
                } else {
                    selectedInGroup.filter { it.path != keptOne.path }
                }
            }

            for (entry in candidatesToCheck) {
                if (isCancelled()) break
                val failureReason = verifyEntryMatchesDisk(entry, isCancelled)
                if (failureReason == null) {
                    validToDelete.add(entry)
                } else {
                    skippedChangedOrMissing.add(entry to failureReason)
                }
            }
        }

        DuplicateDeletionValidation(
            validToDelete = validToDelete,
            skippedChangedOrMissing = skippedChangedOrMissing,
            preservedCopies = preservedCopies,
        )
    }

    private fun verifyEntryMatchesDisk(entry: DuplicateFileEntry, isCancelled: () -> Boolean): String? {
        val file = File(entry.path)
        if (!io.exists(file) || !io.isFile(file)) {
            return message(R.string.engine_duplicate_gone, "تم حذف الملف أو نقله بعد الفحص")
        }
        val currentSize = io.length(file)
        if (currentSize != entry.sizeBytes) {
            return message(R.string.engine_duplicate_size, "تغيّر حجم الملف بعد الفحص")
        }
        val currentMod = io.lastModified(file)
        if (currentMod != entry.lastModifiedMillis) {
            // Re-hash even if timestamp changed, or reject if content differs
            val currentSha = io.computeSha256(file, isCancelled) ?: return message(R.string.engine_duplicate_hash, "تعذر التحقق من بصمة الملف")
            if (!currentSha.equals(entry.sha256, ignoreCase = true)) {
                return message(R.string.engine_duplicate_contents, "تغيّر محتوى الملف بعد الفحص")
            }
            return message(R.string.engine_duplicate_date, "تغيّر تاريخ تعديل الملف بعد الفحص")
        }
        val currentSha = io.computeSha256(file, isCancelled) ?: return message(R.string.engine_duplicate_hash, "تعذر التحقق من بصمة الملف")
        if (!currentSha.equals(entry.sha256, ignoreCase = true)) {
            return message(R.string.engine_duplicate_contents, "تغيّر محتوى الملف بعد الفحص")
        }
        return null
    }

    private fun computePartialFingerprint(file: File, size: Long): String? {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            RandomAccessFile(file, "r").use { raf ->
                val headBuf = ByteArray(PARTIAL_CHUNK_BYTES)
                val headRead = raf.read(headBuf)
                if (headRead > 0) digest.update(headBuf, 0, headRead)

                val tailStart = (size - PARTIAL_CHUNK_BYTES).coerceAtLeast(0L)
                if (tailStart > PARTIAL_CHUNK_BYTES) {
                    raf.seek(tailStart)
                    val tailBuf = ByteArray(PARTIAL_CHUNK_BYTES)
                    val tailRead = raf.read(tailBuf)
                    if (tailRead > 0) digest.update(tailBuf, 0, tailRead)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    private fun resolvePhysicalIdentity(file: File, canonicalPath: String): String {
        return runCatching {
            val stat = android.system.Os.stat(file.absolutePath)
            "${stat.st_dev}:${stat.st_ino}"
        }.getOrElse { canonicalPath }
    }

    private fun isVirtualPath(path: String): Boolean {
        val norm = path.replace('\\', '/')
        return VIRTUAL_ROOT_PREFIXES.any { norm == it || norm.startsWith("$it/") }
    }
}
