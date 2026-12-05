package com.smartfilemaster.pro.data

import androidx.annotation.StringRes
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.util.AppLanguage
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import com.smartfilemaster.pro.model.InstalledAppInfo
import com.smartfilemaster.pro.model.SavedApkItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

class AppManagerRepository(
    private val context: Context,
    private val fileRepository: FileRepository,
) {
    private fun message(@StringRes id: Int, vararg args: Any): String =
        AppLanguage.localizedContext(context).getString(id, *args)


    fun getDefaultExportDir(): File = fileRepository.getDefaultExportDir()

    suspend fun loadUserApps(): List<InstalledAppInfo> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }

            val userApps = mutableListOf<InstalledAppInfo>()

            for (appInfo in apps) {
                coroutineContext.ensureActive()
                if (appInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0) continue
                val rawSourceDir = appInfo.sourceDir ?: appInfo.publicSourceDir ?: continue
                val pkgInfo = getPackageInfoCompat(pm, appInfo.packageName) ?: continue
                val label = runCatching { appInfo.loadLabel(pm).toString() }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: appInfo.packageName
                val baseFile = File(rawSourceDir)
                val splits = (appInfo.splitSourceDirs ?: appInfo.splitPublicSourceDirs)
                    ?.filter { it.isNotBlank() }
                    .orEmpty()
                val totalSize = (if (baseFile.exists()) baseFile.length() else 0L) +
                    splits.sumOf { File(it).takeIf { f -> f.exists() }?.length() ?: 0L }

                val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkgInfo.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    pkgInfo.versionCode.toLong()
                }

                val launchable = runCatching {
                    pm.getLaunchIntentForPackage(appInfo.packageName) != null
                }.getOrDefault(false)

                val item = InstalledAppInfo(
                    packageName = appInfo.packageName,
                    appName = label,
                    versionName = pkgInfo.versionName ?: "1.0",
                    versionCode = vCode,
                    sourceDir = rawSourceDir,
                    splitSourceDirs = splits,
                    sizeBytes = totalSize,
                    isSystemApp = false,
                    lastUpdateTime = pkgInfo.lastUpdateTime,
                    firstInstallTime = pkgInfo.firstInstallTime,
                    isLaunchable = launchable,
                )
                userApps.add(item)
            }

            val comparator = compareBy<InstalledAppInfo> { it.appName.lowercase(Locale.ROOT) }
            userApps.sortedWith(comparator)
        }

    suspend fun scanSavedApks(extraDirs: List<File> = emptyList()): List<SavedApkItem> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val searchDirs = (
                extraDirs + listOfNotNull(
                    fileRepository.getDefaultExportDir(),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    Environment.getExternalStorageDirectory(),
                    context.getExternalFilesDir(null),
                )
                ).distinctBy { it.absolutePath }

            val seenPaths = mutableSetOf<String>()
            val results = mutableListOf<SavedApkItem>()

            for (dir in searchDirs) {
                if (!dir.exists() || !dir.isDirectory) continue
                collectApksShallowAndExported(dir, maxDepth = 2, currentDepth = 0, seenPaths, pm, results)
            }
            results.sortedByDescending { it.fileItem.lastModifiedMillis }
        }

    suspend fun exportApk(
        app: InstalledAppInfo,
        targetDir: File? = null,
        isCancelled: () -> Boolean = { false },
        requireExistingDestination: Boolean = false,
        onProgress: (bytesCopied: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Result<File> = withContext(Dispatchers.IO) {
        var tempFile: File? = null
        try {
            val destDir = targetDir ?: fileRepository.getDefaultExportDir()
            if (!destDir.exists() && (requireExistingDestination || !destDir.mkdirs())) {
                throw IllegalStateException(message(R.string.engine_export_dir_create, destDir.absolutePath))
            }
            if (!destDir.isDirectory || !destDir.canWrite()) {
                throw IllegalStateException(message(R.string.engine_export_dir_permission, destDir.name))
            }

            val safeName = sanitizeFileName(app.appName).ifBlank { sanitizeFileName(app.packageName) }
            val safeVersion = sanitizeFileName(app.versionName).ifBlank { app.versionCode.toString() }
            val baseSource = File(app.sourceDir)
            if (!baseSource.exists() || !baseSource.isFile || !baseSource.canRead()) {
                throw IllegalStateException(message(R.string.engine_export_base_read, app.appName))
            }

            val splitFiles = app.splitSourceDirs.map { File(it) }
            val allParts = if (splitFiles.isEmpty()) {
                listOf(baseSource)
            } else {
                // Verify ALL split APK components exist and are readable; never silently export a partial base APK.
                val missingOrUnreadable = (listOf(baseSource) + splitFiles).firstOrNull {
                    !it.exists() || !it.isFile || !it.canRead()
                }
                if (missingOrUnreadable != null) {
                    throw IllegalStateException(
                        message(R.string.engine_export_split_missing, app.appName, missingOrUnreadable.name)
                    )
                }
                listOf(baseSource) + splitFiles
            }

            val totalBytes = allParts.sumOf { it.length() }.coerceAtLeast(1L)
            val usableSpace = destDir.usableSpace
            if (usableSpace in 1 until totalBytes) {
                throw IllegalStateException(message(R.string.engine_export_space))
            }

            onProgress(0L, totalBytes)
            tempFile = File(destDir, ".export_${System.nanoTime()}.tmp")

            val finalFileName = if (splitFiles.isEmpty()) {
                "${safeName}_v${safeVersion}.apk"
            } else {
                "${safeName}_v${safeVersion}.apks"
            }

            var copiedBytes = 0L
            val buffer = ByteArray(16384)

            if (splitFiles.isEmpty()) {
                baseSource.inputStream().use { input ->
                    FileOutputStream(tempFile).use { fos ->
                        while (true) {
                            coroutineContext.ensureActive()
                            if (isCancelled()) throw CancellationException(message(R.string.engine_export_cancel))
                            val read = input.read(buffer)
                            if (read == -1) break
                            fos.write(buffer, 0, read)
                            copiedBytes += read
                            onProgress(copiedBytes, totalBytes)
                        }
                        fos.flush()
                        runCatching { fos.fd.sync() }
                    }
                }
            } else {
                val usedEntryNames = mutableSetOf<String>()
                FileOutputStream(tempFile).use { fos ->
                    ZipOutputStream(BufferedOutputStream(fos)).use { zos ->
                        allParts.forEachIndexed { idx, part ->
                            coroutineContext.ensureActive()
                            if (isCancelled()) throw CancellationException(message(R.string.engine_export_cancel))
                            val entryName = uniqueZipEntryName(part.name, idx, usedEntryNames)
                            zos.putNextEntry(ZipEntry(entryName))
                            part.inputStream().use { input ->
                                while (true) {
                                    coroutineContext.ensureActive()
                                    if (isCancelled()) throw CancellationException(message(R.string.engine_export_cancel))
                                    val read = input.read(buffer)
                                    if (read == -1) break
                                    zos.write(buffer, 0, read)
                                    copiedBytes += read
                                    onProgress(copiedBytes, totalBytes)
                                }
                            }
                            zos.closeEntry()
                        }
                        zos.flush()
                    }
                    runCatching { fos.fd.sync() }
                }
            }

            coroutineContext.ensureActive()
            if (isCancelled()) throw CancellationException(message(R.string.engine_export_cancel))

            val destFile = uniqueApkFile(destDir, finalFileName)
            if (!tempFile.renameTo(destFile)) {
                tempFile.inputStream().use { input ->
                    FileOutputStream(destFile).use { out ->
                        input.copyTo(out, bufferSize = 16384)
                        out.flush()
                        runCatching { out.fd.sync() }
                    }
                }
                tempFile.delete()
            }
            tempFile = null
            onProgress(totalBytes, totalBytes)
            Result.success(destFile)
        } catch (ce: CancellationException) {
            tempFile?.delete()
            throw ce
        } catch (e: Exception) {
            tempFile?.delete()
            Result.failure(e)
        }
    }

    private fun collectApksShallowAndExported(
        dir: File,
        maxDepth: Int,
        currentDepth: Int,
        seenPaths: MutableSet<String>,
        pm: PackageManager,
        out: MutableList<SavedApkItem>,
    ) {
        if (currentDepth > maxDepth) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                collectApksShallowAndExported(child, maxDepth, currentDepth + 1, seenPaths, pm, out)
            } else {
                val extLower = child.extension.lowercase(Locale.ROOT)
                if (extLower !in setOf("apk", "apks", "xapk")) continue
                if (!seenPaths.add(child.absolutePath)) continue

                if (extLower == "apk") {
                    val archiveInfo = getArchiveInfoCompat(pm, child.absolutePath)
                    val appLabel = archiveInfo?.applicationInfo?.apply {
                        sourceDir = child.absolutePath
                        publicSourceDir = child.absolutePath
                    }?.loadLabel(pm)?.toString() ?: child.nameWithoutExtension

                    out.add(
                        SavedApkItem(
                            fileItem = fileRepository.buildFileItem(child),
                            appName = appLabel,
                            packageName = archiveInfo?.packageName ?: child.nameWithoutExtension,
                            versionName = archiveInfo?.versionName ?: "—",
                            isSplitArchive = false,
                            splitPartCount = 1,
                        )
                    )
                } else {
                    val partCount = runCatching {
                        ZipFile(child).use { zip ->
                            zip.entries().asSequence().count { !it.isDirectory && it.name.lowercase(Locale.ROOT).endsWith(".apk") }
                        }
                    }.getOrDefault(0).coerceAtLeast(1)

                    out.add(
                        SavedApkItem(
                            fileItem = fileRepository.buildFileItem(child),
                            appName = child.nameWithoutExtension,
                            packageName = child.name,
                            versionName = message(R.string.engine_export_part_count, partCount),
                            isSplitArchive = true,
                            splitPartCount = partCount,
                        )
                    )
                }
            }
        }
    }

    private fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9\\u0600-\\u06FF._-]"), "_").trim('_')

    private fun uniqueZipEntryName(original: String, index: Int, used: MutableSet<String>): String {
        val baseName = original.ifBlank { "part_$index.apk" }
        if (used.add(baseName)) return baseName
        val candidate = "${index}_$baseName"
        used.add(candidate)
        return candidate
    }

    internal fun uniqueApkFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dotIdx = name.lastIndexOf('.')
        val base = if (dotIdx > 0) name.substring(0, dotIdx) else name
        val ext = if (dotIdx > 0) name.substring(dotIdx + 1) else ""
        var idx = 1
        while (candidate.exists()) {
            val nextName = if (ext.isNotEmpty()) "$base ($idx).$ext" else "$base ($idx)"
            candidate = File(dir, nextName)
            idx++
        }
        return candidate
    }

    private fun getPackageInfoCompat(pm: PackageManager, pkg: String): PackageInfo? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun getArchiveInfoCompat(pm: PackageManager, apkPath: String): PackageInfo? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkPath, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkPath, 0)
            }
        } catch (_: Exception) {
            null
        }
    }
}
