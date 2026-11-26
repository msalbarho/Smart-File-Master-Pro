package com.example.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import com.example.model.InstalledAppInfo
import com.example.model.SavedApkItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class AppManagerRepository(
    private val context: Context,
    private val fileRepository: FileRepository,
) {

    suspend fun loadInstalledApps(): Pair<List<InstalledAppInfo>, List<InstalledAppInfo>> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }

            val userApps = mutableListOf<InstalledAppInfo>()
            val systemApps = mutableListOf<InstalledAppInfo>()

            for (appInfo in apps) {
                val pkgInfo = getPackageInfoCompat(pm, appInfo.packageName) ?: continue
                val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val label = appInfo.loadLabel(pm).toString().ifBlank { appInfo.packageName }
                val baseFile = File(appInfo.sourceDir)
                val splits = appInfo.splitSourceDirs?.toList().orEmpty()
                val totalSize = (if (baseFile.exists()) baseFile.length() else 0L) +
                    splits.sumOf { File(it).takeIf { f -> f.exists() }?.length() ?: 0L }

                val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkgInfo.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    pkgInfo.versionCode.toLong()
                }

                val item = InstalledAppInfo(
                    packageName = appInfo.packageName,
                    appName = label,
                    versionName = pkgInfo.versionName ?: "1.0",
                    versionCode = vCode,
                    sourceDir = appInfo.sourceDir,
                    splitSourceDirs = splits,
                    sizeBytes = totalSize,
                    isSystemApp = isSystem,
                    lastUpdateTime = pkgInfo.lastUpdateTime,
                )
                if (isSystem) systemApps.add(item) else userApps.add(item)
            }

            val comparator = compareBy<InstalledAppInfo> { it.appName.lowercase(Locale.ROOT) }
            userApps.sortedWith(comparator) to systemApps.sortedWith(comparator)
        }

    suspend fun scanSavedApks(): List<SavedApkItem> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val searchDirs = listOfNotNull(
            fileRepository.getDefaultExportDir(),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            Environment.getExternalStorageDirectory(),
            context.getExternalFilesDir(null),
        ).distinctBy { it.absolutePath }

        val seenPaths = mutableSetOf<String>()
        val results = mutableListOf<SavedApkItem>()

        for (dir in searchDirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            collectApksShallowAndExported(dir, maxDepth = 2, currentDepth = 0, seenPaths, pm, results)
        }
        results.sortedByDescending { it.fileItem.lastModifiedMillis }
    }

    suspend fun exportApk(app: InstalledAppInfo): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val destDir = fileRepository.getDefaultExportDir()
            val safeName = app.appName.replace(Regex("[^a-zA-Z0-9\\u0600-\\u06FF._-]"), "_")
            val baseSource = File(app.sourceDir)
            if (!baseSource.exists()) throw IllegalStateException("تعذر قراءة ملف APK المصدر")

            if (app.splitSourceDirs.isEmpty()) {
                val destFile = uniqueApkFile(destDir, "${safeName}_v${app.versionName}.apk")
                baseSource.inputStream().use { input ->
                    destFile.outputStream().use { output ->
                        input.copyTo(output, bufferSize = 16384)
                    }
                }
                destFile
            } else {
                // Export base + split APKs bundled cleanly as .apks archive
                val destFile = uniqueApkFile(destDir, "${safeName}_v${app.versionName}.apks")
                ZipOutputStream(BufferedOutputStream(FileOutputStream(destFile))).use { zos ->
                    val allFiles = listOf(baseSource) + app.splitSourceDirs.map { File(it) }
                    allFiles.filter { it.exists() }.forEach { part ->
                        zos.putNextEntry(ZipEntry(part.name))
                        part.inputStream().use { it.copyTo(zos, bufferSize = 16384) }
                        zos.closeEntry()
                    }
                }
                destFile
            }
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
            } else if (child.extension.equals("apk", ignoreCase = true) && seenPaths.add(child.absolutePath)) {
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
                    )
                )
            }
        }
    }

    private fun uniqueApkFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val base = candidate.nameWithoutExtension
        val ext = candidate.extension
        var idx = 1
        while (candidate.exists()) {
            candidate = File(dir, "$base ($idx).$ext")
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
