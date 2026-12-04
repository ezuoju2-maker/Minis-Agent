package com.openminis.app.privilege

import android.content.Context
import android.content.pm.PackageManager
import com.openminis.app.logging.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * The one privileged channel: Shizuku's shell service (uid 2000).
 *
 * Official API only - ping the binder, ask the user once, then every command
 * goes through `Shizuku.newProcess`. Nothing else to pair, no port to keep
 * alive, and no adb binary of our own to maintain.
 */
object PrivilegedShell {

    private const val TAG = "PrivilegedShell"
    const val REQUEST_CODE = 4312
    const val SHIZUKU_PKG = "moe.shizuku.privileged.api"

    enum class State { NO_SHIZUKU, NEEDS_START, NEEDS_GRANT, CONNECTED, ERROR }

    data class Snapshot(
        val state: State,
        val detail: String = "",
        val version: String = "",
    )

    data class ProcessResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String = "",
    ) {
        val combined: String get() = if (stderr.isEmpty()) stdout else "$stdout\n$stderr".trim()

        val succeeded: Boolean get() = exitCode == 0
    }

    private const val UID_SHELL = 2000

    @Volatile private var appContext: Context? = null
    @Volatile private var lastDetail: String = ""
    @Volatile private var listenersBound = false

    private val _state = MutableStateFlow(Snapshot(State.NO_SHIZUKU))
    val state: StateFlow<Snapshot> = _state

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        bind()
        publish()
    }

    private fun bind() {
        if (listenersBound) return
        listenersBound = runCatching {
            Shizuku.addBinderReceivedListenerSticky { publish() }
            Shizuku.addBinderDeadListener { publish() }
            Shizuku.addRequestPermissionResultListener { _, _ -> publish() }
            true
        }.onFailure {
            AppLogger.warning(TAG, "listener bind failed: ${it.javaClass.simpleName}: ${it.message}")
        }.getOrDefault(false)
    }

    // ---- status ----

    fun installed(): Boolean = runCatching {
        appContext?.packageManager?.getPackageInfo(SHIZUKU_PKG, 0)
        true
    }.getOrDefault(false)

    fun running(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun authorized(): Boolean = runCatching {
        !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** Package version rather than a service API: no client/server version coupling. */
    fun versionName(): String = runCatching {
        appContext?.packageManager?.getPackageInfo(SHIZUKU_PKG, 0)?.versionName.orEmpty()
    }.getOrDefault("")

    fun isConnected(): Boolean = isUidShell()

    private fun isUidShell(): Boolean = running() && authorized()

    fun serial(): String = if (isUidShell()) "shizuku · uid $UID_SHELL" else ""

    fun snapshot(): Snapshot = when {
        isUidShell() -> Snapshot(State.CONNECTED, lastDetail, versionName())
        running() -> Snapshot(State.NEEDS_GRANT, lastDetail, versionName())
        installed() -> Snapshot(State.NEEDS_START, lastDetail, versionName())
        else -> Snapshot(State.NO_SHIZUKU, lastDetail, "")
    }

    fun publish() {
        _state.value = snapshot()
    }

    fun publishNow() = publish()

    /** Shizuku shows its own dialog; there is no Activity result to wire up. */
    fun request() {
        bind()
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
            .onFailure {
                lastDetail = it.message ?: it.javaClass.simpleName
                AppLogger.warning(TAG, "requestPermission failed: ${it.message}")
                publish()
            }
    }

    suspend fun ensureReady(): Boolean {
        if (isUidShell()) return true
        publish()
        return false
    }

    // ---- transport ----

    suspend fun exec(command: String, timeoutMs: Long = 15_000): ProcessResult {
        if (!isUidShell()) {
            return ProcessResult(126, "", "Shizuku is not authorised yet - open Settings → Permissions → Privileged")
        }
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
                ProcessResult(
                    code,
                    out.toString("UTF-8").trimEnd(),
                    err.toString("UTF-8").trimEnd(),
                )
            } catch (t: Throwable) {
                lastDetail = "${t.javaClass.simpleName}: ${t.message ?: ""}"
                AppLogger.warning(TAG, "exec failed: $lastDetail")
                ProcessResult(1, "", lastDetail)
            }
        }
    }

    /** A whole multi-line script in one round trip, base64-wrapped to dodge quoting. */
    suspend fun execScript(script: String, timeoutMs: Long = 180_000): ProcessResult {
        val b64 = android.util.Base64.encodeToString(
            script.toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP,
        )
        val piped = exec("echo $b64 | base64 -d | sh", timeoutMs)
        if (piped.stdout.contains("PERM ")) return piped
        val staged = exec(
            "cat > /data/local/tmp/minis_grant.sh <<'MINIS_GRANT_EOF'\n$script\nMINIS_GRANT_EOF\n" +
                "sh /data/local/tmp/minis_grant.sh",
            timeoutMs,
        )
        return if (staged.stdout.contains("PERM ")) staged else piped
    }

    suspend fun rawShell(command: String, timeoutMs: Long = 10_000): ProcessResult =
        exec(command, timeoutMs)

    suspend fun runProcessSuspend(
        argv: Array<String>,
        timeoutMs: Long = 10_000,
    ): ProcessResult {
        if (argv.isEmpty()) return ProcessResult(2, "", "empty command")
        return exec(argv.joinToString(" ") { quote(it) }, timeoutMs)
    }

    fun runProcess(argv: Array<String>, timeoutMs: Long = 10_000): ProcessResult =
        runBlocking { runProcessSuspend(argv, timeoutMs) }

    // ---- permission ceiling ----

    /** Runtime permissions, appops, accessibility, notification access, debug flag. */
    suspend fun grantAll(pkg: String = ownPackage()): List<String> {
        if (!isUidShell()) {
            return listOf("Shizuku is not authorised yet - tap the channel card and allow it once")
        }
        val out = execScript(grantScript(pkg))
        publish()
        return summarize(out)
    }

    private fun ownPackage(): String = appContext?.packageName ?: "com.openminis.app"

    private fun summarize(out: ProcessResult): List<String> {
        val lines = out.stdout.lineSequence().map(String::trim).filter { it.isNotEmpty() }.toList()
        val readable = lines.filter {
            it.startsWith("PERM") || it.startsWith("APPOPS") || it.startsWith("EXTRA")
        }
        if (readable.isEmpty()) {
            val raw = out.combined.trim().take(300)
            return listOf(if (raw.isEmpty()) "no output from the shell" else raw)
        }
        val errors = lines.filter { it.contains("_ERR") }
        return readable.map { line ->
            when {
                line.startsWith("PERM") -> "permissions " + line.removePrefix("PERM").trim()
                line.startsWith("APPOPS") -> "appops " + line.removePrefix("APPOPS").trim()
                else -> "accessibility + notification access + debug flag"
            }
        } + errors
    }

    private fun grantScript(pkg: String): String {
        val ops = APPOPS.joinToString(" ")
        val a11y = "$pkg/com.openminis.app.accessibility.MinisAccessibilityService"
        val listener = "$pkg/com.openminis.app.offload.MinisNotificationListenerService"
        return buildString {
            appendLine("P=$pkg")
            appendLine("ok=0; n=0; err=\"\"")
            appendLine("for p in \$(dumpsys package \$P 2>/dev/null | awk '/requested permissions:/{f=1;next} f&&NF==0{exit} f&&/^[ ]*[a-zA-Z][a-zA-Z0-9_.]*:?\$/{print \$1}'); do")
            appendLine("  p=\${p%:}; n=\$((n+1))")
            appendLine("  pm grant \$P \$p >/dev/null 2>&1 && ok=\$((ok+1)) || { [ -z \"\$err\" ] && err=\"\$(pm grant \$P \$p 2>&1 | head -n 1)\"; }")
            appendLine("done")
            appendLine("echo \"PERM \$ok/\$n\"")
            appendLine("[ -n \"\$err\" ] && echo \"PERM_ERR \$err\"")
            appendLine("ok=0; n=0; err=\"\"")
            appendLine("for op in $ops; do")
            appendLine("  n=\$((n+1))")
            appendLine("  appops set \$P \$op allow >/dev/null 2>&1 && ok=\$((ok+1)) || { [ -z \"\$err\" ] && err=\"\$(appops set \$P \$op allow 2>&1 | head -n 1)\"; }")
            appendLine("done")
            appendLine("echo \"APPOPS \$ok/\$n\"")
            appendLine("[ -n \"\$err\" ] && echo \"APPOPS_ERR \$err\"")
            appendLine("S=$a11y")
            appendLine("cur=\$(settings get secure enabled_accessibility_services 2>/dev/null)")
            appendLine("[ \"\$cur\" = \"null\" ] && cur=\"\"")
            appendLine("case \":\$cur:\" in")
            appendLine("  *\":\$S:\"*) ;;")
            appendLine("  *) if [ -n \"\$cur\" ]; then cur=\"\$cur:\$S\"; else cur=\"\$S\"; fi ;;")
            appendLine("esac")
            appendLine("settings put secure enabled_accessibility_services \"\$cur\" >/dev/null 2>&1")
            appendLine("settings put secure accessibility_enabled 1 >/dev/null 2>&1")
            appendLine("cmd notification allow_listener $listener >/dev/null 2>&1")
            appendLine("am set-debug-app --persistent \$P >/dev/null 2>&1")
            appendLine("echo \"EXTRA done\"")
        }
    }

    private fun quote(s: String): String =
        if (s.isNotEmpty() && s.all { it.isLetterOrDigit() || it in "._-/:@%+=,~" }) s
        else "'" + s.replace("'", "'\\''") + "'"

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

    private val APPOPS = listOf(
        "SYSTEM_ALERT_WINDOW", "WRITE_SETTINGS", "GET_USAGE_STATS", "PACKAGE_USAGE_STATS",
        "MANAGE_EXTERNAL_STORAGE", "REQUEST_INSTALL_PACKAGES", "READ_LOGS", "PROJECT_MEDIA",
        "ACCESS_NOTIFICATIONS", "BIND_ACCESSIBILITY_SERVICE", "TAKE_SCREENSHOTS", "INSTALL_PACKAGES",
        "DELETE_PACKAGES", "RUN_IN_BACKGROUND", "RUN_ANY_IN_BACKGROUND", "START_FOREGROUND",
        "WAKE_LOCK", "VIBRATE", "AUDIO_MEDIA_VOLUME", "CAMERA", "RECORD_AUDIO", "PLAY_AUDIO",
        "MOCK_LOCATION", "COARSE_LOCATION", "FINE_LOCATION", "GPS", "READ_CONTACTS",
        "WRITE_CONTACTS", "READ_SMS", "SEND_SMS", "RECEIVE_SMS", "CALL_PHONE", "READ_CALL_LOG",
        "WRITE_CALL_LOG", "PROCESS_OUTGOING_CALLS", "ANSWER_PHONE_CALLS", "READ_CALENDAR",
        "WRITE_CALENDAR", "BODY_SENSORS", "ACTIVITY_RECOGNITION", "READ_PHONE_STATE",
        "READ_PHONE_NUMBERS", "POST_NOTIFICATION", "SCHEDULE_EXACT_ALARM", "USE_EXACT_ALARM",
        "MANAGE_OWN_CALLS", "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "NEARBY_WIFI_DEVICES",
        "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO", "ACCESS_MEDIA_LOCATION",
        "QUERY_ALL_PACKAGES", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE",
        "WRITE_SECURE_SETTINGS", "DUMP", "PACKAGE_MANAGER", "GET_APP_OPS_STATS",
        "MONITOR_HIGH_POWER_LOCATION", "BOOT_COMPLETED", "MANAGE_DEVICE_ADMINS",
        "CHANGE_CONFIGURATION", "REBOOT",
    )
}
