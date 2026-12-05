package com.smartfilemaster.pro.install

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Environment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

/** State of the current split-APK (.apks / .xapk / .apkm) installation, observed by the UI. */
sealed class SplitInstallState {
    data object Idle : SplitInstallState()
    data class Preparing(val fileName: String) : SplitInstallState()
    data class Writing(val fileName: String, val bytesWritten: Long, val totalBytes: Long, val apkCount: Int) : SplitInstallState() {
        val fraction: Float get() = if (totalBytes > 0) (bytesWritten.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    }
    data class WaitingForUser(val fileName: String) : SplitInstallState()
    data class Success(val fileName: String, val obbNote: ObbNote = ObbNote.NONE) : SplitInstallState()
    data class Failure(val fileName: String, val reason: FailureReason, val detail: String? = null) : SplitInstallState()
}

enum class ObbNote { NONE, COPIED, SKIPPED }

enum class FailureReason {
    NOT_AN_ARCHIVE,
    NO_APKS_FOUND,
    NO_COMPATIBLE_ABI,
    WRITE_FAILED,
    INSTALL_FAILED,
    INCOMPATIBLE,
    STORAGE,
    CONFLICT,
    BLOCKED,
    ABORTED,
    CANCELLED,
}

/** A single APK inside a split archive. */
internal data class SplitEntry(val entryName: String, val size: Long)

object SplitApkInstaller {
    const val ACTION_INSTALL_STATUS = "com.smartfilemaster.pro.install.SPLIT_INSTALL_STATUS"
    private const val EXTRA_FILE_NAME = "sfm_file_name"
    private const val EXTRA_OBB_NOTE = "sfm_obb_note"

    private val SPLIT_EXTENSIONS = setOf("apks", "xapk", "apkm")
    private val ABI_TOKENS = listOf("arm64_v8a", "armeabi_v7a", "x86_64", "mips64", "armeabi", "x86", "mips")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<SplitInstallState>(SplitInstallState.Idle)
    val state: StateFlow<SplitInstallState> = _state.asStateFlow()

    @Volatile
    private var job: Job? = null

    @Volatile
    private var activeSessionId: Int = -1

    fun isSplitArchive(file: File): Boolean = file.extension.lowercase(Locale.ROOT) in SPLIT_EXTENSIONS

    fun dismiss() {
        val current = _state.value
        if (current is SplitInstallState.Success || current is SplitInstallState.Failure || current is SplitInstallState.WaitingForUser) {
            _state.value = SplitInstallState.Idle
        }
    }

    fun cancel(context: Context) {
        job?.cancel()
        val sessionId = activeSessionId
        if (sessionId >= 0) {
            runCatching { context.packageManager.packageInstaller.abandonSession(sessionId) }
            activeSessionId = -1
        }
        val name = (_state.value as? SplitInstallState.Writing)?.fileName
            ?: (_state.value as? SplitInstallState.Preparing)?.fileName ?: ""
        _state.value = SplitInstallState.Failure(name, FailureReason.CANCELLED)
    }

    fun install(context: Context, file: File) {
        val appContext = context.applicationContext
        if (job?.isActive == true) return
        _state.value = SplitInstallState.Preparing(file.name)
        job = scope.launch {
            try {
                runInstall(appContext, file)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                abandonActive(appContext)
                _state.value = SplitInstallState.Failure(file.name, FailureReason.WRITE_FAILED, e.message)
            }
        }
    }

    private fun abandonActive(context: Context) {
        val sessionId = activeSessionId
        if (sessionId >= 0) {
            runCatching { context.packageManager.packageInstaller.abandonSession(sessionId) }
            activeSessionId = -1
        }
    }

    /** Picks the APK entries to install from a split archive, filtering foreign-ABI splits. */
    internal fun selectApkEntries(entries: List<SplitEntry>, supportedAbis: List<String>): List<SplitEntry> {
        val apks = entries.filter { it.entryName.lowercase(Locale.ROOT).endsWith(".apk") && !it.entryName.endsWith("/") }
        if (apks.isEmpty()) return emptyList()
        // bundletool .apks: prefer splits/ over standalones/ and universal.apk
        val splits = apks.filter { it.entryName.startsWith("splits/") }
        val candidates = when {
            splits.isNotEmpty() -> splits
            else -> {
                val nonStandalone = apks.filterNot { it.entryName.startsWith("standalones/") }
                val universal = nonStandalone.filter { it.entryName.substringAfterLast('/').equals("universal.apk", true) }
                if (universal.isNotEmpty() && nonStandalone.size > 1) nonStandalone - universal.toSet() else nonStandalone.ifEmpty { apks }
            }
        }
        val normalizedSupported = supportedAbis.map { it.lowercase(Locale.ROOT).replace('-', '_') }
        val withAbi = candidates.associateWith { abiOf(it.entryName) }
        val abisPresent = withAbi.values.filterNotNull().toSet()
        if (abisPresent.isEmpty()) return candidates
        val chosenAbi = normalizedSupported.firstOrNull { it in abisPresent } ?: return emptyList()
        return candidates.filter { val abi = withAbi[it]; abi == null || abi == chosenAbi }
    }

    internal fun abiOf(entryName: String): String? {
        val base = entryName.substringAfterLast('/').lowercase(Locale.ROOT).removeSuffix(".apk").replace('-', '_')
        return ABI_TOKENS.firstOrNull { token -> Regex("(^|[._])" + Regex.escape(token) + "$").containsMatchIn(base) }
    }

    private suspend fun runInstall(context: Context, file: File) {
        val name = file.name
        val zip = try {
            ZipFile(file)
        } catch (e: Exception) {
            _state.value = SplitInstallState.Failure(name, FailureReason.NOT_AN_ARCHIVE, e.message)
            return
        }
        zip.use { archive ->
            val all = archive.entries().toList().filter { !it.isDirectory }.map { SplitEntry(it.name, it.size) }
            val apkEntriesAll = all.filter { it.entryName.lowercase(Locale.ROOT).endsWith(".apk") }
            if (apkEntriesAll.isEmpty()) {
                _state.value = SplitInstallState.Failure(name, FailureReason.NO_APKS_FOUND)
                return
            }
            val selected = selectApkEntries(all, Build.SUPPORTED_ABIS.toList())
            if (selected.isEmpty()) {
                _state.value = SplitInstallState.Failure(name, FailureReason.NO_COMPATIBLE_ABI, Build.SUPPORTED_ABIS.joinToString())
                return
            }

            val obbNote = copyXapkObbIfPresent(archive)

            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            val total = selected.sumOf { if (it.size > 0) it.size else 0L }
            if (total > 0) params.setSize(total)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            }
            val sessionId = installer.createSession(params)
            activeSessionId = sessionId
            var written = 0L
            installer.openSession(sessionId).use { session ->
                selected.forEachIndexed { index, entry ->
                    val zipEntry: ZipEntry = archive.getEntry(entry.entryName)
                    val splitName = "${index}_" + entry.entryName.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
                    archive.getInputStream(zipEntry).use { input ->
                        session.openWrite(splitName, 0, if (entry.size > 0) entry.size else -1).use { output ->
                            val buffer = ByteArray(256 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                written += read
                                _state.value = SplitInstallState.Writing(name, written, total, selected.size)
                                if (total > 0) session.setStagingProgress((written.toFloat() / total).coerceIn(0f, 1f))
                            }
                            session.fsync(output)
                        }
                    }
                }
                val callback = Intent(ACTION_INSTALL_STATUS).setPackage(context.packageName)
                    .setClass(context, SplitInstallStatusReceiver::class.java)
                    .putExtra(EXTRA_FILE_NAME, name)
                    .putExtra(EXTRA_OBB_NOTE, obbNote.name)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                val pending = PendingIntent.getBroadcast(context, sessionId, callback, flags)
                _state.value = SplitInstallState.WaitingForUser(name)
                session.commit(pending.intentSender)
            }
            activeSessionId = -1
        }
    }

    /** XAPK expansion files: copy to Android/obb when the system allows it; otherwise report it was skipped. */
    private fun copyXapkObbIfPresent(archive: ZipFile): ObbNote {
        val manifestEntry = archive.getEntry("manifest.json") ?: return ObbNote.NONE
        return try {
            val json = JSONObject(archive.getInputStream(manifestEntry).bufferedReader().readText())
            val expansions = json.optJSONArray("expansions") ?: return ObbNote.NONE
            if (expansions.length() == 0) return ObbNote.NONE
            val storage = Environment.getExternalStorageDirectory()
            for (i in 0 until expansions.length()) {
                val exp = expansions.getJSONObject(i)
                val entryName = exp.optString("file")
                val installPath = exp.optString("install_path")
                if (entryName.isBlank() || installPath.isBlank() || installPath.contains("..")) return ObbNote.SKIPPED
                val entry = archive.getEntry(entryName) ?: return ObbNote.SKIPPED
                val target = File(storage, installPath)
                if (!target.canonicalPath.startsWith(File(storage, "Android/obb").canonicalPath + File.separator)) return ObbNote.SKIPPED
                target.parentFile?.mkdirs()
                archive.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it, 256 * 1024) } }
            }
            ObbNote.COPIED
        } catch (_: Exception) {
            ObbNote.SKIPPED
        }
    }

    internal fun onStatus(context: Context, intent: Intent) {
        val name = intent.getStringExtra(EXTRA_FILE_NAME) ?: ""
        val obbNote = runCatching { ObbNote.valueOf(intent.getStringExtra(EXTRA_OBB_NOTE) ?: "NONE") }.getOrDefault(ObbNote.NONE)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm != null) {
                    _state.value = SplitInstallState.WaitingForUser(name)
                    runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { _state.value = SplitInstallState.Failure(name, FailureReason.INSTALL_FAILED, it.message) }
                } else {
                    _state.value = SplitInstallState.Failure(name, FailureReason.INSTALL_FAILED, message)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> _state.value = SplitInstallState.Success(name, obbNote)
            else -> {
                val reason = when (status) {
                    PackageInstaller.STATUS_FAILURE_ABORTED -> FailureReason.ABORTED
                    PackageInstaller.STATUS_FAILURE_BLOCKED -> FailureReason.BLOCKED
                    PackageInstaller.STATUS_FAILURE_CONFLICT -> FailureReason.CONFLICT
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> FailureReason.INCOMPATIBLE
                    PackageInstaller.STATUS_FAILURE_STORAGE -> FailureReason.STORAGE
                    else -> FailureReason.INSTALL_FAILED
                }
                _state.value = SplitInstallState.Failure(name, reason, message)
            }
        }
    }
}

class SplitInstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == SplitApkInstaller.ACTION_INSTALL_STATUS) {
            SplitApkInstaller.onStatus(context, intent)
        }
    }
}
