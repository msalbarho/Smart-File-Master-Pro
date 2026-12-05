package com.smartfilemaster.pro.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.smartfilemaster.pro.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Local-only crash log. When the app crashes, the stack trace is written to app-private storage.
 * On the next launch the user may choose to email it; nothing is ever sent automatically.
 */
object CrashReporter {
    const val REPORT_EMAIL = "m.s.albarho@gmail.com"
    private const val DIR = "crash_logs"
    private const val FILE = "last_crash.txt"
    private const val MAX_CHARS = 60_000

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { writeCrash(appContext, thread, throwable) }
            if (previous != null) {
                previous.uncaughtException(thread, throwable)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    private fun crashFile(context: Context): File = File(File(context.filesDir, DIR), FILE)

    internal fun buildReport(thread: Thread, throwable: Throwable, now: Date = Date()): String {
        val stack = StringWriter().also { throwable.printStackTrace(PrintWriter(it)) }.toString()
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(now)
        return buildString {
            appendLine("Smart File Master Pro crash report")
            appendLine("Time: $time")
            appendLine("App: ${BuildConfig.APPLICATION_ID} ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ${BuildConfig.BUILD_TYPE}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Thread: ${thread.name}")
            appendLine()
            append(stack)
        }.take(MAX_CHARS)
    }

    private fun writeCrash(context: Context, thread: Thread, throwable: Throwable) {
        val file = crashFile(context)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "$FILE.tmp")
        tmp.writeText(buildReport(thread, throwable))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    /** Returns the saved crash log from the previous run, if any. */
    fun pendingReport(context: Context): String? {
        val file = crashFile(context)
        return if (file.isFile) runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() } else null
    }

    fun clear(context: Context) {
        runCatching { crashFile(context).delete() }
    }

    fun buildEmailIntent(report: String, subject: String): Intent =
        Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$REPORT_EMAIL")).apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf(REPORT_EMAIL))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, report)
        }

    /** Opens the user's email app with the report pre-filled. Returns false when no email app exists. */
    fun openEmailApp(context: Context, report: String, subject: String): Boolean {
        val intent = buildEmailIntent(report, subject).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}
