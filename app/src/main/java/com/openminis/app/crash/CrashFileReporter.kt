package com.openminis.app.crash

import android.content.Context
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Writes Java/Kotlin crashes to `filesDir/logs/crash-<stamp>.log`, then hands the
 * throwable to whichever handler was installed before us so ACRA and the platform
 * reporter keep working.
 *
 * ACRA is initialised with a builder that carries no sender factory, so its reports
 * are collected and dropped; this handler is the path that actually leaves a file.
 */
object CrashFileWriter {

    private const val TAG = "CrashFileWriter"
    private val STAMP_FMT = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US)

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { write(app, thread, throwable) }
                .onFailure { Log.w(TAG, "could not persist crash: ${it.message}") }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun write(context: Context, thread: Thread, throwable: Throwable) {
        val dir = File(context.filesDir, "logs").also { it.mkdirs() }
        val stamp = STAMP_FMT.format(Date())
        val stack = StringWriter().also { throwable.printStackTrace(PrintWriter(it)) }.toString()
        File(dir, "crash-$stamp.log").writeText(
            buildString {
                appendLine("=== Minis Java/Kotlin Crash ===")
                appendLine("Time: $stamp")
                appendLine("Thread: ${thread.name}")
                appendLine("Android: ${android.os.Build.VERSION.SDK_INT} (${android.os.Build.MODEL})")
                // Without this line a report cannot be tied to a build, and "still
                // crashes" is indistinguishable from "still running the old APK".
                appendLine("App: " + runCatching {
                    val info = context.packageManager.getPackageInfo(context.packageName, 0)
                    val code = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode
                    else @Suppress("DEPRECATION") info.versionCode.toLong()
                    "${info.versionName} ($code) commit=${com.openminis.app.AppBuildInfo.commit(context)}"
                }.getOrDefault("unknown"))

                appendLine()
                // The stack is capped at 400 chars per line, and a verifier message puts
                // its reason after a 300-char signature, so the reason always fell outside
                // the cap. The message gets its own bounded, otherwise unfiltered line.
                throwable.message?.takeIf { it.isNotBlank() }?.let {
                    appendLine("Message: " + CrashLogRedactor.redactUnbounded(it).take(4_000))
                }
                appendLine("--- Stack Trace ---")
                appendLine(CrashLogRedactor.redact(stack))
            },
        )
    }
}
