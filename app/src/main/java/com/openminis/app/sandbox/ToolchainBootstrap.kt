package com.openminis.app.sandbox

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * First-boot toolchain bootstrap.
 *
 * A fresh rootfs ships almost nothing (no curl, no python3, no rg). Until v235 the user had to know
 * to run `minis-sandbox install …` by hand, and the audit of 2026-12-05 caught exactly that: 15
 * groups "not installed". This runs the standard set once, in the background, and only on an
 * unmetered network — the set is a few hundred megabytes and must not eat someone's mobile data.
 *
 * Versions are never pinned here: `minis-sandbox bootstrap` installs whatever the distro/mirror
 * currently provides, and the agent can move any single tool to another version later with
 * `minis-sandbox switch pkg=ver` / `add`.
 */
object ToolchainBootstrap {

    private const val TAG = "ToolchainBootstrap"
    private const val TIMEOUT_MS = 45 * 60 * 1000L
    private const val MARKER = "toolchain-bootstrap.done"

    /**
     * Must match `CONF_VERSION` in assets/default_mount/usr/local/bin/minis-sandbox.
     * A marker from an older catalogue used to mean the new groups were never installed on
     * an existing device — the toolchain stayed half-empty and every "install everything"
     * fix shipped in a release nobody could reach.
     */
    private const val CATALOGUE_VERSION = 3
    private const val LOG = "toolchain-bootstrap.log"

    fun maybeStart(context: Context) {
        val app = context.applicationContext
        val filesDir = app.filesDir
        val marker = File(filesDir, MARKER)
        if (marker.isFile && marker.readText().contains("catalogue=$CATALOGUE_VERSION")) return
        if (!isUnmetered(app)) {
            Log.i(TAG, "skipping bootstrap: active network is metered or absent")
            return
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val log = File(filesDir, LOG)
            runCatching {
                // Own process, not ShellExecutor: that one is shared with the user's commands and
                // a 45-minute install must never cancel or be cancelled by one.
                val started = System.currentTimeMillis()
                val exit = runBootstrap(app, log)
                val elapsed = (System.currentTimeMillis() - started) / 1000
                log.appendText("[bootstrap] exit=$exit in ${elapsed}s\n")
                if (exit == 0) {
                    marker.writeText("done ${System.currentTimeMillis()} catalogue=$CATALOGUE_VERSION\n")
                    Log.i(TAG, "toolchain bootstrap finished in ${elapsed}s")
                } else {
                    Log.w(TAG, "toolchain bootstrap exited $exit; see ${log.absolutePath}")
                }
            }.onFailure { t ->
                Log.w(TAG, "toolchain bootstrap failed: ${t.message}", t)
                runCatching { log.appendText("[bootstrap] failed: ${t.message}\n") }
            }
        }
    }

    private fun runBootstrap(context: Context, log: File): Int {
        val cmd = PRootKernel.buildProotCommand("/usr/local/bin/minis-sandbox bootstrap")
        val pb = ProcessBuilder(cmd)
        pb.redirectErrorStream(true)
        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(log))
        val env = pb.environment()
        env["PROOT_TMP_DIR"] = PRootKernel.getProotTmpDir(context).absolutePath
        if (PRootKernel.nativeLibDir.isNotEmpty()) env["LD_LIBRARY_PATH"] = PRootKernel.nativeLibDir
        if (PRootKernel.prootLoaderPath.isNotEmpty()) env["PROOT_LOADER"] = PRootKernel.prootLoaderPath
        if (PRootKernel.prootLoader32Path.isNotEmpty()) env["PROOT_LOADER_32"] = PRootKernel.prootLoader32Path
        env["TERM"] = "dumb"
        for ((k, v) in PRootKernel.customEnvironment) env[k] = v
        val process = SpawnSignalMask.start(pb)
        val finished = process.waitFor(TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
        if (!finished) {
            runCatching { process.destroy() }
            log.appendText("[bootstrap] timed out after ${TIMEOUT_MS / 1000}s\n")
            return 124
        }
        return process.exitValue()
    }

    private fun isUnmetered(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        val online = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        if (!online) return false
        return !cm.isActiveNetworkMetered
    }

    /** True when nothing from the core group is present — the signal a rootfs is still bare. */
    internal fun needsBootstrap(context: Context): Boolean {
        val marker = File(context.filesDir, MARKER)
        if (marker.isFile) return false
        return true
    }
}
