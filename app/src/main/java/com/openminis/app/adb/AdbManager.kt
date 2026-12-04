package com.openminis.app.adb

import android.content.Context
import android.content.SharedPreferences
import com.openminis.app.logging.AppLogger
import com.openminis.app.sandbox.ExecutionCoordinator
import com.openminis.app.sandbox.RootfsManager
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The app's own ADB channel. The adb client shipped inside the APK runs in the
 * on-device Linux sandbox, which shares the app's network namespace, so
 * 127.0.0.1 is this phone. Pairing once against Wireless debugging yields a
 * shell (uid 2000) - the same level Shizuku hands out, with nothing installed.
 */
object AdbManager {

    private const val TAG = "AdbManager"
    private const val PREFS = "adb_bridge"
    private const val KEY_PORT = "connect_port"
    private const val KEY_PAIR_PORT = "pair_port"
    private const val KEY_SERIAL = "serial"
    private const val KEY_VERSION = "adb_version"
    private const val SESSION = "adb-cli"
    private val BUNDLED_TOOLS = listOf("adb-tools-aarch64.tar.gz", "adb-tools-aarch64.tar")
    private const val ADB_PATH = "/usr/bin/adb"

    const val DEFAULT_HOST = "127.0.0.1"
    const val DEFAULT_SELF = "com.openminis.app"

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
        val app = context.applicationContext
        appContext = app
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        version = prefs?.getString(KEY_VERSION, "") ?: ""
        publish()
    }

    fun snapshot(): Snapshot {
        val serial = serial()
        return when {
            serial.isNotEmpty() && connected -> Snapshot(State.CONNECTED, serial, version, lastDetail)
            version.isEmpty() -> Snapshot(State.NO_BINARY, serial, version, lastDetail)
            else -> Snapshot(State.NEEDS_PAIR, serial, version, lastDetail)
        }
    }

    fun serial(): String = prefs?.getString(KEY_SERIAL, "") ?: ""

    fun savedPort(): Int = prefs?.getInt(KEY_PORT, 0) ?: 0

    fun savedPairPort(): Int = prefs?.getInt(KEY_PAIR_PORT, 0) ?: 0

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

    fun savePairPort(port: Int) {
        if (port <= 0) return
        prefs?.edit()?.putInt(KEY_PAIR_PORT, port)?.apply()
    }

    fun clearSerial() {
        prefs?.edit()?.remove(KEY_SERIAL)?.apply()
        connected = false
        publish()
    }

    // ---- client binary ----

    /** Probes, and on a cold start unpacks the bundled client instead of fetching one. */
    suspend fun ensureBinary(): ProcessResult = mutex.withLock {
        probe()?.let { return@withLock ProcessResult(0, it) }
        val installed = installBundled()
        if (!installed.succeeded) return@withLock installed
        probe()?.let { ProcessResult(0, it) } ?: ProcessResult(127, "", "adb unpacked but will not start")
    }

    private suspend fun probe(): String? {
        val r = exec("$ADB_PATH version 2>/dev/null | head -n 1", 30_000)
        val line = r.stdout.lineSequence().firstOrNull { it.contains("Android Debug Bridge", true) }
        if (r.exitCode == 0 && line != null) {
            rememberVersion(line.trim())
            return version
        }
        return null
    }

    /** The payload ships in assets: adb plus every .so it needs, so it works offline. */
    suspend fun installBundled(): ProcessResult {
        val context = appContext ?: return ProcessResult(1, "", "context not ready")
        val rootfs = RootfsManager.getInstance(context)
        return try {
            if (!rootfs.isInstalled) rootfs.installIfNeeded()
            val payload = BUNDLED_TOOLS.firstOrNull { rootfs.hasAsset(it) }
                ?: return ProcessResult(127, "", "bundled adb payload is missing from the APK")
            val files = rootfs.installBundledTools(payload)
            if (files <= 0) return ProcessResult(127, "", "bundled adb payload extracted nothing")
            exec("mkdir -p \${HOME:-/root}/.android 2>/dev/null", 15_000)
            val r = exec("chmod 755 $ADB_PATH 2>/dev/null; $ADB_PATH version 2>/dev/null | head -n 1", 60_000)
            if (r.stdout.contains("Android Debug Bridge", true)) {
                rememberVersion(r.stdout.trim())
                ProcessResult(0, version)
            } else {
                ProcessResult(127, r.combined, "bundled adb did not start")
            }
        } catch (t: Throwable) {
            AppLogger.warning(TAG, "bundled install failed: ${t.javaClass.simpleName}: ${t.message}")
            ProcessResult(1, "", t.message ?: t.javaClass.simpleName)
        }
    }

    /** Last resort for a rootfs that predates the bundled payload: a package mirror. */
    suspend fun installBinary(): ProcessResult = mutex.withLock {
        probe()?.let { return@withLock ProcessResult(0, it) }
        val bundled = installBundled()
        if (bundled.succeeded) return@withLock bundled
        var last = ProcessResult(1, "", "no package manager available")
        for (cmd in listOf(
            "DEBIAN_FRONTEND=noninteractive apt-get install -y -qq adb",
            "DEBIAN_FRONTEND=noninteractive apt-get install -y -qq android-tools-adb",
        )) {
            last = exec("$cmd >/dev/null 2>&1; $ADB_PATH version 2>/dev/null | head -n 1", 300_000)
            if (last.stdout.contains("Android Debug Bridge", true)) {
                rememberVersion(last.stdout.trim())
                return@withLock ProcessResult(0, version)
            }
        }
        ProcessResult(127, last.combined, "adb could not be installed")
    }

    // ---- pairing ----

    suspend fun pair(pairPort: Int, code: String, host: String = DEFAULT_HOST): ProcessResult {
        if (pairPort !in 1..65535) return ProcessResult(2, "", "invalid pairing port")
        val clean = code.filter(Char::isDigit)
        if (clean.length < 6) return ProcessResult(2, "", "pairing code needs 6 digits")
        ensureBinary()
        savePairPort(pairPort)
        val r = exec("$ADB_PATH pair $host:$pairPort $clean", 90_000)
        lastDetail = r.combined.take(400)
        publish()
        if (!r.succeeded || !r.combined.contains("Successfully paired", true)) return r
        exec("$ADB_PATH kill-server >/dev/null 2>&1", 10_000)
        val port = savedPort().takeIf { it > 0 } ?: discoverPorts().connectPort ?: 0
        if (port > 0) connect(port)
        return r
    }

    suspend fun connect(port: Int, host: String = DEFAULT_HOST): ProcessResult {
        if (port !in 1..65535) return ProcessResult(2, "", "invalid connect port")
        ensureBinary()
        exec("$ADB_PATH disconnect >/dev/null 2>&1", 10_000)
        val r = exec("$ADB_PATH connect $host:$port", 45_000)
        val serial = "$host:$port"
        val probe = exec("$ADB_PATH -s $serial shell id", 45_000)
        connected = probe.exitCode == 0 && probe.stdout.contains("uid=")
        if (connected) {
            saveSerial(serial, port)
            lastDetail = "shell: ${probe.stdout.trim()}"
        } else {
            lastDetail = (r.combined + "\n" + probe.combined).trim().take(600)
        }
        publish()
        return if (connected) ProcessResult(0, lastDetail) else ProcessResult(1, lastDetail)
    }

    data class Ports(val pairPort: Int? = null, val connectPort: Int? = null)

    /**
     * Wireless debugging advertises both services over mDNS on the loopback
     * interface, so the ports can be read instead of retyped.
     */
    suspend fun discoverPorts(): Ports {
        val r = exec("$ADB_PATH mdns services 2>/dev/null", 20_000)
        var pair: Int? = null
        var connect: Int? = null
        for (line in r.stdout.lineSequence()) {
            if (!line.contains("_adb-tls-")) continue
            val hostPort = line.split('\t', ' ').lastOrNull { it.contains(':') && it.last().isDigit() }
                ?: continue
            val port = hostPort.substringAfterLast(':').toIntOrNull() ?: continue
            when {
                line.contains("_adb-tls-pairing") && pair == null -> pair = port
                line.contains("_adb-tls-connect") && connect == null -> connect = port
            }
        }
        if (pair != null) savePairPort(pair)
        if (connect != null) prefs?.edit()?.putInt(KEY_PORT, connect)?.apply()
        return Ports(pair, connect)
    }

    suspend fun disconnect() {
        exec("$ADB_PATH disconnect >/dev/null 2>&1", 10_000)
        connected = false
        lastDetail = "disconnected"
        publish()
    }

    /**
     * Cheap self-heal for a process restart: the serial and key survive, only
     * the live connection does not, so reconnect before declaring failure.
     */
    suspend fun ensureReady(): Boolean {
        if (isConnected()) return true
        if (serial().isEmpty()) return false
        if (refresh()) return true
        val port = savedPort()
        if (port > 0) return connect(port).succeeded
        val discovered = discoverPorts().connectPort ?: return false
        return connect(discovered).succeeded
    }

    suspend fun refresh(): Boolean {
        val serial = serial()
        if (serial.isEmpty()) {
            connected = false
            publish()
            return false
        }
        val r = exec("$ADB_PATH -s $serial shell id", 30_000)
        connected = r.exitCode == 0 && r.stdout.contains("uid=")
        publish()
        return connected
    }

    // ---- command transport ----

    private suspend fun runProcessSuspend(argv: Array<String>, timeoutMs: Long = 10_000): ProcessResult {
        if (argv.isEmpty()) return ProcessResult(2, "", "empty command")
        val serial = serial()
        if (serial.isEmpty()) return ProcessResult(126, "", "adb is not paired yet; open Settings - Permissions - ADB")
        val remote = argv.joinToString(" ") { quote(it) }
        return exec("$ADB_PATH -s $serial shell $remote", timeoutMs)
    }

    suspend fun rawShell(command: String, timeoutMs: Long = 10_000): ProcessResult {
        val serial = serial()
        if (serial.isEmpty()) return ProcessResult(126, "", "adb is not paired yet")
        return exec("$ADB_PATH -s $serial shell $command", timeoutMs)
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

    fun runProcess(argv: Array<String>, timeoutMs: Long = 10_000): ProcessResult =
        runBlocking { runProcessSuspend(argv, timeoutMs) }

    // ---- permission ceiling ----

    /** Runtime permissions, appops, accessibility, notification access, debug flag. */
    suspend fun grantAll(pkg: String = DEFAULT_SELF): List<String> {
        val log = ArrayList<String>()
        if (serial().isEmpty()) return listOf("adb is not paired")

        val requested = declaredPermissions(pkg)
        var granted = 0
        for (perm in requested) {
            if (rawShell("pm grant $pkg $perm 2>/dev/null", 15_000).succeeded) granted++
        }
        log.add("permissions $granted/${requested.size}")

        var opsOk = 0
        for (op in APPOPS) {
            if (rawShell("appops set $pkg $op allow 2>/dev/null", 8_000).succeeded) opsOk++
        }
        log.add("appops $opsOk/${APPOPS.size}")

        if (pkg == DEFAULT_SELF) {
            val service = "$DEFAULT_SELF/com.openminis.app.accessibility.MinisAccessibilityService"
            val known = rawShell("settings get secure enabled_accessibility_services", 10_000)
                .stdout.trim()
            val enabled = known.split(':')
                .map(String::trim)
                .filter { it.isNotEmpty() && it != "null" }
            val merged = (enabled + service).distinct().joinToString(":")
            rawShell("settings put secure enabled_accessibility_services '$merged'", 10_000)
            rawShell("settings put secure accessibility_enabled 1", 10_000)
            rawShell(
                "cmd notification allow_listener " +
                    "$DEFAULT_SELF/com.openminis.app.offload.MinisNotificationListenerService",
                10_000,
            )
            rawShell("pm set-app-links --package $pkg 2>/dev/null", 10_000)
            rawShell("am set-debug-app --persistent $pkg 2>/dev/null", 10_000)
            log.add("accessibility + notification access + debug flag")
        }
        publish()
        return log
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

    private suspend fun declaredPermissions(pkg: String): List<String> {
        val r = rawShell("dumpsys package $pkg", 30_000)
        if (r.exitCode != 0 || r.stdout.isBlank()) return emptyList()
        val out = LinkedHashSet<String>()
        var inBlock = false
        for (raw in r.stdout.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("requested permissions:")) {
                inBlock = true
                continue
            }
            if (!inBlock) continue
            if (line.isEmpty() || !line.contains('.')) break
            out.add(line.substringBefore(':').trim())
        }
        return out.filter { it.contains('.') }
    }
}
