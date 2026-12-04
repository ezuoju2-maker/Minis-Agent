package com.openminis.app.adb

import android.content.Context
import android.content.SharedPreferences
import com.openminis.app.logging.AppLogger
import com.openminis.app.sandbox.ExecutionCoordinator
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 自建 ADB 通道：不依赖 Shizuku / root / 任何第三方 App。
 *
 * 做法是把 adb 客户端装在设备内的 Linux 沙箱里，让它连本机的「无线调试」端口：
 * 沙箱与 App 共享同一个网络命名空间，所以 127.0.0.1 就是本机回环。
 * 用户只需在系统「无线调试」里点一次「使用配对码配对设备」，把端口和六位码填进来，
 * 之后 adb 用沙箱里持久化的密钥自动认证，拿到 shell（uid 2000）权限。
 */
object AdbManager {

    private const val TAG = "AdbManager"
    private const val PREFS = "adb_bridge"
    private const val KEY_PORT = "connect_port"
    private const val KEY_SERIAL = "serial"
    private const val KEY_VERSION = "adb_version"
    private const val SESSION = "adb-cli"

    const val DEFAULT_HOST = "127.0.0.1"

    enum class State { NO_BINARY, NEEDS_PAIR, CONNECTED, ERROR }

    data class Snapshot(
        val state: State,
        val serial: String = "",
        val version: String = "",
        val detail: String = "",
    )

    data class ProcessResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String = "",
    ) {
        val combined: String get() = if (stderr.isEmpty()) stdout else "$stdout\n$stderr".trim()

        val succeeded: Boolean get() = exitCode == 0
    }

    @Volatile private var appContext: Context? = null
    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var version: String = ""
    @Volatile private var lastDetail: String = ""
    @Volatile private var connected: Boolean = false

    private val mutex = Mutex()

    private val _state = kotlinx.coroutines.flow.MutableStateFlow(Snapshot(State.NO_BINARY))
    val state: kotlinx.coroutines.flow.StateFlow<Snapshot> = _state

    private fun publish() {
        _state.value = snapshot()
    }

    fun init(context: Context) {
        if (prefs != null) return
        appContext = context.applicationContext
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        version = prefs?.getString(KEY_VERSION, "") ?: ""
        publish()
    }

    fun snapshot(): Snapshot {
        val serial = serial()
        return when {
            version.isEmpty() && serial.isEmpty() -> Snapshot(State.NO_BINARY, detail = lastDetail)
            connected && serial.isNotEmpty() -> Snapshot(State.CONNECTED, serial, version, lastDetail)
            else -> Snapshot(State.NEEDS_PAIR, serial, version, lastDetail)
        }
    }

    fun serial(): String = prefs?.getString(KEY_SERIAL, "") ?: ""

    fun savedPort(): Int = prefs?.getInt(KEY_PORT, 0) ?: 0

    fun isConnected(): Boolean = connected && serial().isNotEmpty()

    fun isInstalled(): Boolean = version.isNotEmpty()

    fun adbVersion(): String = version

    fun saveSerial(serial: String, port: Int = 0) {
        val editor = prefs?.edit() ?: return
        editor.putString(KEY_SERIAL, serial)
        if (port > 0) editor.putInt(KEY_PORT, port)
        editor.apply()
        publish()
    }

    fun clearSerial() {
        prefs?.edit()?.remove(KEY_SERIAL)?.apply()
        connected = false
        publish()
    }

    // ---- 二进制 ----

    suspend fun ensureBinary(): ProcessResult = mutex.withLock {
        val probe = exec("command -v adb >/dev/null 2>&1 && adb version 2>/dev/null | head -n 1", 30_000)
        if (probe.exitCode == 0 && probe.stdout.contains("Android Debug Bridge", ignoreCase = true)) {
            rememberVersion(probe.stdout.lineSequence().firstOrNull { it.isNotBlank() } ?: probe.stdout.trim())
            return@withLock ProcessResult(0, version)
        }
        ProcessResult(127, "", "adb is not installed inside the sandbox yet")
    }

    /** apt 里装 adb；只走沙箱自己的包管理，不下载任何第三方 APK。 */
    suspend fun installBinary(): ProcessResult = mutex.withLock {
        val steps = listOf(
            "apt-get update -qq",
            "DEBIAN_FRONTEND=noninteractive apt-get install -y -qq adb",
            "DEBIAN_FRONTEND=noninteractive apt-get install -y -qq android-tools-adb",
        )
        var last: ProcessResult = ProcessResult(1, "", "no package manager available")
        for (cmd in steps) {
            last = exec("$cmd >/dev/null 2>&1; command -v adb >/dev/null 2>&1 && adb version 2>/dev/null | head -n 1", 600_000)
            if (last.exitCode == 0 && last.stdout.contains("Android Debug Bridge", ignoreCase = true)) {
                rememberVersion(last.stdout.trim())
                return@withLock ProcessResult(0, version)
            }
        }
        ProcessResult(127, last.stdout, "could not install adb automatically; run `apt-get install adb` in the terminal")
    }

    // ---- 配对与连接 ----

    suspend fun pair(pairPort: Int, code: String, host: String = DEFAULT_HOST): ProcessResult {
        if (pairPort !in 1..65535) return ProcessResult(2, "", "invalid pairing port")
        val clean = code.trim()
        if (clean.length < 4) return ProcessResult(2, "", "pairing code looks too short")
        val r = exec("adb pair $host:$pairPort $clean", 90_000)
        lastDetail = r.combined.take(400)
        return r
    }

    suspend fun connect(port: Int, host: String = DEFAULT_HOST): ProcessResult {
        if (port !in 1..65535) return ProcessResult(2, "", "invalid connect port")
        exec("adb disconnect >/dev/null 2>&1", 10_000)
        val r = exec("adb connect $host:$port", 45_000)
        val serial = "$host:$port"
        val probe = exec("adb -s $serial shell id", 45_000)
        connected = probe.exitCode == 0 && probe.stdout.contains("uid=")
        publish()
        if (connected) {
            saveSerial(serial, port)
            lastDetail = "connected as ${probe.stdout.trim()}"
            return ProcessResult(0, lastDetail)
        }
        lastDetail = (r.combined + "\n" + probe.combined).trim().take(600)
        return ProcessResult(1, lastDetail, "")
    }

    suspend fun disconnect() {
        exec("adb disconnect >/dev/null 2>&1", 10_000)
        connected = false
        lastDetail = "disconnected"
        publish()
    }

    suspend fun refresh(): Boolean {
        val serial = serial()
        if (serial.isEmpty()) { connected = false; return false }
        val r = exec("adb -s $serial shell id", 30_000)
        connected = r.exitCode == 0 && r.stdout.contains("uid=")
        publish()
        return connected
    }

    // ---- 执行 ----

    /**
     * 在设备上以 shell 身份跑一条命令。argv 会整体交给远端 shell，
     * 所以带空格的参数不会被拆开。
     */
    private suspend fun runProcessSuspend(argv: Array<String>, timeoutMs: Long = 10_000): ProcessResult {
        if (argv.isEmpty()) return ProcessResult(2, "", "empty command")
        val serial = serial()
        if (serial.isEmpty()) return ProcessResult(126, "", "adb is not paired yet; open Settings → Permissions → ADB")
        val remote = argv.joinToString(" ") { quote(it) }
        return exec("adb -s $serial shell $remote", timeoutMs)
    }

    suspend fun rawShell(command: String, timeoutMs: Long = 10_000): ProcessResult {
        val serial = serial()
        if (serial.isEmpty()) return ProcessResult(126, "", "adb is not paired yet")
        return exec("adb -s $serial shell $command", timeoutMs)
    }

    private suspend fun exec(command: String, timeoutMs: Long): ProcessResult {
        val result = try {
            ExecutionCoordinator.execute(SESSION, command, timeoutMs)
        } catch (t: Throwable) {
            AppLogger.warning(TAG, "exec failed: ${t.javaClass.simpleName}: ${t.message}")
            return ProcessResult(1, "", "${t.javaClass.simpleName}: ${t.message ?: ""}")
        }
        val text = result.output
        if (result.exitCode != 0 && text.isBlank()) {
            return ProcessResult(result.exitCode, "", "command exited with ${result.exitCode}")
        }
        return ProcessResult(result.exitCode, text)
    }

    private fun rememberVersion(v: String) {
        version = v
        prefs?.edit()?.putString(KEY_VERSION, v)?.apply()
        publish()
    }

    private fun quote(s: String): String =
        if (s.isNotEmpty() && s.all { it.isLetterOrDigit() || it in "._-/:@%+=,~" }) s
        else "'" + s.replace("'", "'\\''") + "'"

    // ---- 同步包装：offload handler 是同步接口 ----

    fun runProcess(argv: Array<String>, timeoutMs: Long = 10_000): ProcessResult =
        runBlocking { runProcessSuspend(argv, timeoutMs) }

    // ---- 一键授权：把能给的权限全给到 ----

    /**
     * 对目标包做「尽可能全」的授权：运行时权限逐个 grant，特殊权限走 appops，
     * 通知监听与无障碍服务直接写回我们自己的组件名。每一步都独立成败，不中断。
     */
    suspend fun grantAll(pkg: String = DEFAULT_SELF): List<String> {
        val log = ArrayList<String>()
        if (serial().isEmpty()) { log.add("adb is not paired"); return log }

        val requested = declaredPermissions(pkg)
        log.add("declared permissions: ${requested.size}")
        var granted = 0
        for (perm in requested) {
            val r = rawShell("pm grant $pkg $perm 2>/dev/null", 15_000)
            if (r.exitCode == 0 && r.stdout.isBlank()) granted++
        }
        log.add("pm grant ok: $granted")

        val ops = listOf(
            "SYSTEM_ALERT_WINDOW", "WRITE_SETTINGS", "GET_USAGE_STATS", "PACKAGE_USAGE_STATS",
            "MANAGE_EXTERNAL_STORAGE", "REQUEST_INSTALL_PACKAGES", "READ_LOGS", "PROJECT_MEDIA",
            "ACCESS_NOTIFICATIONS", "BIND_ACCESSIBILITY_SERVICE", "TAKE_SCREENSHOTS",
            "android:coarse_location", "android:fine_location", "CAMERA", "RECORD_AUDIO",
            "READ_CONTACTS", "WRITE_CONTACTS", "READ_SMS", "SEND_SMS", "CALL_PHONE",
            "READ_CALL_LOG", "WRITE_CALL_LOG", "READ_CALENDAR", "WRITE_CALENDAR",
            "BODY_SENSORS", "ACTIVITY_RECOGNITION", "READ_PHONE_STATE", "READ_PHONE_NUMBERS",
            "ANSWER_PHONE_CALLS", "POST_NOTIFICATION", "SCHEDULE_EXACT_ALARM",
            "MANAGE_OWN_CALLS", "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "NEARBY_WIFI_DEVICES",
            "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO", "ACCESS_MEDIA_LOCATION",
            "QUERY_ALL_PACKAGES", "WRITE_SECURE_SETTINGS", "DUMP", "PACKAGE_MANAGER",
        )
        var opsOk = 0
        for (op in ops) {
            val r = rawShell("appops set $pkg $op allow 2>/dev/null", 8_000)
            if (r.exitCode == 0) opsOk++
        }
        log.add("appops allowed: $opsOk/${ops.size}")

        if (pkg == DEFAULT_SELF) {
            val a11y = "$DEFAULT_SELF/com.openminis.app.accessibility.MinisAccessibilityService"
            rawShell(
                "settings put secure enabled_accessibility_services $a11y 2>/dev/null; " +
                    "settings put secure accessibility_enabled 1 2>/dev/null",
                10_000,
            )
            val listener = "$DEFAULT_SELF/com.openminis.app.offload.MinisNotificationListenerService"
            rawShell(
                "cmd notification allow_listener $listener 2>/dev/null",
                10_000,
            )
            rawShell("pm set-app-links --package $pkg 2>/dev/null", 10_000)
            rawShell("am set-debug-app --persistent $pkg 2>/dev/null", 10_000)
            log.add("accessibility + notification listener wired")
        }
        return log
    }

    private suspend fun declaredPermissions(pkg: String): List<String> {
        val r = rawShell("dumpsys package $pkg", 30_000)
        if (r.exitCode != 0 || r.stdout.isBlank()) return emptyList()
        val out = LinkedHashSet<String>()
        var inBlock = false
        for (raw in r.stdout.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("requested permissions:")) { inBlock = true; continue }
            if (inBlock) {
                if (line.isEmpty() || !line.contains('.')) { inBlock = false; continue }
                out.add(line.substringBefore(':').trim())
            }
        }
        return out.filter { it.contains('.') }.toList()
    }

    const val DEFAULT_SELF = "com.openminis.app"
}
