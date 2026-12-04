package com.openminis.app.adb

import android.content.Context
import android.content.pm.PackageManager
import com.openminis.app.logging.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * Shizuku channel: when Shizuku is installed and this app is authorised, every
 * command runs through its shell service (uid 2000) with no port, no pairing
 * code and no wireless-debugging session to keep alive. It is the zero-config
 * path; the bundled ADB client stays as the fallback when Shizuku is absent.
 */
object ShizukuShell {

    private const val TAG = "ShizukuShell"
    const val REQUEST_CODE = 1584
    private const val PKG = "moe.shizuku.privileged.api"

    @Volatile private var listenersBound = false

    fun installed(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(PKG, 0)
        true
    }.getOrDefault(false)

    fun running(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun authorized(): Boolean = runCatching {
        !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** Running and authorised: commands can be sent right now. */
    fun available(): Boolean = running() && authorized()

    fun version(): Int = runCatching { Shizuku.getVersion() }.getOrDefault(0)

    /** Shizuku shows its own dialog, so no Activity result plumbing is needed. */
    fun request() {
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
            .onFailure { AppLogger.warning(TAG, "requestPermission failed: ${it.message}") }
    }

    /** Keep the UI honest when Shizuku starts, dies, or the grant lands. */
    fun observe(onChange: () -> Unit) {
        if (listenersBound) return
        listenersBound = runCatching {
            Shizuku.addBinderReceivedListenerSticky { onChange() }
            Shizuku.addBinderDeadListener { onChange() }
            Shizuku.addRequestPermissionResultListener { _, _ -> onChange() }
            true
        }.getOrDefault(false)
    }

    suspend fun exec(command: String, timeoutMs: Long = 15_000): AdbManager.ProcessResult? {
        if (!available()) return null
        return withContext(Dispatchers.IO) {
            try {
                val process = Shizuku.newProcess(arrayOf("sh", "-c", command), null, null)
                val out = ByteArrayOutputStream()
                val err = ByteArrayOutputStream()
                val outReader = Thread { drain(process.inputStream, out) }.apply {
                    isDaemon = true
                    start()
                }
                val errReader = Thread { drain(process.errorStream, err) }.apply {
                    isDaemon = true
                    start()
                }
                val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
                if (!finished) runCatching { process.destroy() }
                runCatching { outReader.join(1_500) }
                runCatching { errReader.join(800) }
                val code = runCatching { process.exitValue() }.getOrDefault(if (finished) 0 else 124)
                AdbManager.ProcessResult(
                    code,
                    out.toString("UTF-8").trimEnd(),
                    err.toString("UTF-8").trimEnd(),
                )
            } catch (t: Throwable) {
                AppLogger.warning(TAG, "exec failed: ${t.javaClass.simpleName}: ${t.message}")
                null
            }
        }
    }

    /** A whole multi-line script in one call, base64-wrapped so quoting cannot bite. */
    suspend fun execScript(script: String, timeoutMs: Long = 180_000): AdbManager.ProcessResult? {
        if (!available()) return null
        val b64 = android.util.Base64.encodeToString(
            script.toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP,
        )
        val piped = exec("echo $b64 | base64 -d | sh", timeoutMs)
        if (piped != null && piped.stdout.contains("PERM ")) return piped
        // Either base64 is missing or the pipe failed: stage the script instead.
        val staged = exec(
            "cat > /data/local/tmp/minis_grant.sh <<'MINIS_GRANT_EOF'\n$script\nMINIS_GRANT_EOF\n" +
                "sh /data/local/tmp/minis_grant.sh",
            timeoutMs,
        )
        return if (staged != null && staged.stdout.contains("PERM ")) staged else (piped ?: staged)
    }

    private fun drain(input: InputStream, sink: ByteArrayOutputStream) {
        runCatching {
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n <= 0) break
                sink.write(buffer, 0, n)
            }
        }
    }
}
