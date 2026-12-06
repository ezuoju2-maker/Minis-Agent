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
 *
 * Since 2.2.11 a partial install is no longer treated as "nothing happened": `minis-sandbox`
 * keeps going after a failing group and writes the names of the failed groups to
 * `/var/cache/minis/failed-groups`. The marker records them, and the next pass retries only
 * those groups instead of re-running a 45-minute full install (or, worse, retrying it on every
 * boot because the exit code never reached zero).
 */
object ToolchainBootstrap {

    private const val TAG = "ToolchainBootstrap"
    private const val TIMEOUT_MS = 45 * 60 * 1000L
    private const val MARKER = "toolchain-bootstrap.done"
    private const val MAX_PARTIAL_ATTEMPTS = 3

    /**
     * Must match `CONF_VERSION` in assets/default_mount/usr/local/bin/minis-sandbox.
     * A marker from an older catalogue used to mean the new groups were never installed on
     * an existing device — the toolchain stayed half-empty and every "install everything"
     * fix shipped in a release nobody could reach.
     */
    private const val CATALOGUE_VERSION = 3
    private const val LOG = "toolchain-bootstrap.log"

    @Volatile
    private var running = false

    fun maybeStart(context: Context) {
        if (running) return
        if (!PRootKernel.isBooted) {
            Log.i(TAG, "skipping bootstrap: sandbox not booted yet")
            return
        }
        val app = context.applicationContext
        val filesDir = app.filesDir
        val marker = File(filesDir, MARKER)
        val state = readMarker(marker)
        if (state.catalogue == CATALOGUE_VERSION && state.failed.isEmpty()) return
        if (state.catalogue == CATALOGUE_VERSION &&
            state.attempts >= MAX_PARTIAL_ATTEMPTS &&
            state.failed.isNotEmpty()
        ) {
            Log.i(TAG, "skipping bootstrap: ${state.failed.size} group(s) already failed ${state.attempts} times")
            return
        }
        if (!isUnmetered(app)) {
            Log.i(TAG, "skipping bootstrap: active network is metered or absent")
            return
        }
        running = true
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val log = File(filesDir, LOG)
            try {
                val started = System.currentTimeMillis()
                val retryOnly = state.catalogue == CATALOGUE_VERSION && state.failed.isNotEmpty()
                val failedNow = runBootstrap(app, log, retryOnly.takeIf { it }?.let { state.failed })
                val elapsed = (System.currentTimeMillis() - started) / 1000
                val attempts = if (retryOnly) state.attempts + 1 else 1
                log.appendText(
                    "[bootstrap] ${if (retryOnly) "retry ${state.failed.joinToString(",")}" else "full"} " +
                        "failed=${failedNow.joinToString(",").ifEmpty { "none" }} in ${elapsed}s\n",
                )
                marker.writeText(
                    "done ${System.currentTimeMillis()} catalogue=$CATALOGUE_VERSION " +
                        "attempts=$attempts failed=${failedNow.joinToString(",")}\n",
                )
                if (failedNow.isEmpty()) {
                    Log.i(TAG, "toolchain bootstrap finished in ${elapsed}s")
                } else {
                    Log.w(TAG, "toolchain incomplete (${failedNow.joinToString(",")}); see ${log.absolutePath}")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "toolchain bootstrap failed: ${t.message}", t)
                runCatching { log.appendText("[bootstrap] failed: ${t.message}\n") }
            } finally {
                running = false
            }
        }
    }

    private data class Marker(
        val catalogue: Int,
        val attempts: Int,
        val failed: List<String>,
    )

    private fun readMarker(file: File): Marker {
        if (!file.isFile) return Marker(0, 0, emptyList())
        val text = runCatching { file.readText() }.getOrDefault("")
        if (!text.contains("catalogue=$CATALOGUE_VERSION")) return Marker(0, 0, emptyList())
        val attempts = Regex("""attempts=(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val failed = Regex("""failed=([^\s]*)""").find(text)?.groupValues?.get(1)
            ?.split(',')?.filter { it.isNotBlank() } ?: emptyList()
        return Marker(CATALOGUE_VERSION, attempts, failed)
    }

    /** Installs the standard set (or retries only [groups]) and returns the groups that failed. */
    private fun runBootstrap(context: Context, log: File, groups: List<String>?): List<String> {
        val command = if (groups.isNullOrEmpty()) {
            "/usr/local/bin/minis-sandbox bootstrap"
        } else {
            "/usr/local/bin/minis-sandbox install " + groups.joinToString(" ")
        }
        val cmd = PRootKernel.buildProotCommand(command)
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
            return groups ?: listOf("timeout")
        }
        // The guest writes the authoritative list; the exit code alone cannot say *which* group
        // is missing.
        val failedFile = File(
            RootfsManager.getInstance(context).rootfsDir,
            "var/cache/minis/failed-groups",
        )
        val failed = runCatching {
            failedFile.readLines().map { it.trim() }.filter { it.isNotEmpty() }
        }.getOrDefault(emptyList())
        if (failed.isNotEmpty()) return failed
        return if (process.exitValue() == 0) emptyList() else (groups ?: listOf("unknown"))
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
        if (!marker.isFile) return true
        val state = readMarker(marker)
        return state.catalogue != CATALOGUE_VERSION || state.failed.isNotEmpty()
    }
}
