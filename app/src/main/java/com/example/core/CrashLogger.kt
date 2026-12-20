package com.example.core

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Phase 10: Ultra-lightweight local crash logger for HY300A (zero external Crashlytics bloat).
 * Captures uncaught exceptions into `filesDir/last_crash.txt` so teachers can inspect or
 * send the report to their phone in 1 tap.
 */
object CrashLogger {

    private const val FILE_NAME = "last_crash.txt"

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appCtx = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { writeCrashReport(appCtx, thread, throwable) }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun writeCrashReport(context: Context, thread: Thread, throwable: Throwable) {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val runtime = Runtime.getRuntime()
        val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)
        val maxMb = runtime.maxMemory() / (1024L * 1024L)
        val report = buildString {
            appendLine("Elgazzar PDF v5.0 Crash Report")
            appendLine("Time: $ts")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (API ${Build.VERSION.SDK_INT})")
            appendLine("Heap: ${usedMb}MB / ${maxMb}MB")
            appendLine("Thread: ${thread.name}")
            appendLine("---")
            append(sw.toString().take(12_000))
        }
        File(context.filesDir, FILE_NAME).writeText(report, Charsets.UTF_8)
    }

    fun getCrashFile(context: Context): File = File(context.filesDir, FILE_NAME)

    fun hasCrashLog(context: Context): Boolean {
        val f = getCrashFile(context)
        return f.exists() && f.length() > 0L
    }

    fun readSummary(context: Context, maxChars: Int = 500): String? {
        val f = getCrashFile(context)
        if (!f.exists() || f.length() == 0L) return null
        return runCatching { f.readText(Charsets.UTF_8).take(maxChars) }.getOrNull()
    }

    fun clear(context: Context) {
        runCatching { getCrashFile(context).delete() }
    }

    fun buildShareIntent(context: Context): Intent? {
        val f = getCrashFile(context)
        if (!f.exists()) return null
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Elgazzar PDF Crash Log")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
