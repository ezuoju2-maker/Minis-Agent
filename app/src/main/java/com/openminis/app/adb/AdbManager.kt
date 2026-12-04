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
 * The app's own ADB channel: the adb client ships in the APK, runs inside the
 * on-device sandbox and talks to this phone's Wireless debugging over loopback.
 * One code is all the user has to type - ports come from DNS-SD.
 */
object AdbManager {

    private const val TAG = "AdbManager"
    private const val PREFS = "adb_bridge"
    private const val KEY_PORT = "connect_port"
    private const val KEY_PAIR_PORT = "pair_port"
    private const val KEY_TARGET = "fixed_target"
    private const val KEY_SERIAL = "serial"
    private const val KEY_VERSION = "adb_version"
    private const val KEY_PAIRED = "paired_once"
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
        val paired: Boolean = false,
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
    @Volatile private var lastProbe: String = ""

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
        runCatching { ShizukuShell.observe { publish() } }
        publish()
    }

    /** Shizuku grants the same uid-2000 shell as adb, with nothing to pair. */
    fun shizukuActive(): Boolean = ShizukuShell.available()

    fun publishNow() = publish()

    fun snapshot(): Snapshot {
        if (ShizukuShell.available()) {
            val v = ShizukuShell.version()
            return Snapshot(
                State.CONNECTED,
                "shizuku · uid 2000",
                if (v > 0) "Shizuku $v" else "Shizuku",
                "Shizuku channel, no pairing needed",
                true,
            )
        }
        val serial = serial()
        val paired = hasPaired()
        return when {
            serial.isNotEmpty() && connected ->
                Snapshot(State.CONNECTED, serial, version, lastDetail, paired)
            version.isEmpty() -> Snapshot(State.NO_BINARY, serial, version, lastDetail, paired)
            else -> Snapshot(State.NEEDS_PAIR, serial, version, lastDetail, paired)
        }
    }

    /** Pairing survives a restart; the live socket does not, so we reconnect on demand. */
    fun hasPaired(): Boolean = prefs?.getBoolean(KEY_PAIRED, false) ?: false

    private fun markPaired() {
        prefs?.edit()?.putBoolean(KEY_PAIRED, true)?.apply()
    }

    fun serial(): String = prefs?.getString(KEY_SERIAL, "") ?: ""

    fun savedPort(): Int = prefs?.getInt(KEY_PORT, 0) ?: 0

    fun savedPairPort(): Int = prefs?.getInt(KEY_PAIR_PORT, 0) ?: 0

    fun fixedTarget(): String = prefs?.getString(KEY_TARGET, "") ?: ""

    fun isConnected(): Boolean =
        ShizukuShell.available() || (connected && serial().isNotEmpty())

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

    fun saveFixedTarget(target: String) {
        val clean = target.trim()
        prefs?.edit()?.putString(KEY_TARGET, clean)?.apply()
        if (clean.isNotEmpty()) {
            val port = clean.substringAfterLast(':').toIntOrNull() ?: 0
            if (port in 1..65535) prefs?.edit()?.putInt(KEY_PORT, port)?.apply()
        }
        publish()
    }

    fun clearSerial() {
        prefs?.edit()?.remove(KEY_SERIAL)?.apply()
        connected = false
        publish()
    }

    /** adb is a native binary: it needs a writable TMPDIR and HOME, not the app's cache path. */
    private fun adb(args: String): String = "TMPDIR=/tmp HOME=$adbHome $ADB_PATH $args"

    @Volatile private var envReady = false
    @Volatile private var adbHome = "/root"

    /**
     * The app's own cache dir does not exist inside PRoot, so adb must be told
     * where to write: TMPDIR for its server log, HOME for the key pair. Fall
     * back to /tmp when the image's /root is not writable.
     */
    private suspend fun prepareEnv() {
        if (envReady) return
        val r = exec(
            "mkdir -p /tmp 2>/dev/null; " +
                "if mkdir -p /root/.android 2>/dev/null && [ -w /root/.android ]; then echo home=/root; " +
                "else mkdir -p /tmp/.adbhome 2>/dev/null && echo home=/tmp/.adbhome; fi",
            15_000,
        )
        val picked = r.stdout.lineSequence()
            .firstOrNull { it.startsWith("home=") }
            ?.removePrefix("home=")
        if (!picked.isNullOrBlank()) {
            adbHome = picked
            envReady = true
        }
    }

    // ---- client binary ----

    suspend fun ensureBinary(): ProcessResult = mutex.withLock {
        prepareEnv()
        probe()?.let { return@withLock ProcessResult(0, it) }
        val installed = installBundled()
        if (!installed.succeeded) return@withLock installed
        probe()?.let { ProcessResult(0, it) } ?: ProcessResult(127, "", "adb unpacked but will not start")
    }

    /** Fast path: an already unpacked client only needs the env, not another extract. */
    private suspend fun ensureInstalled() {
        prepareEnv()
        if (!isInstalled()) ensureBinary()
    }

    private suspend fun probe(): String? {
        val r = exec(adb("version 2>&1 | head -n 1"), 30_000)
        val line = r.stdout.lineSequence().firstOrNull { it.contains("Android Debug Bridge", true) }
        if (r.exitCode == 0 && line != null) {
            rememberVersion(line.trim())
            return version
        }
        return null
    }

    /** Payload ships in assets - adb plus every .so it links against, so it works offline. */
    suspend fun installBundled(): ProcessResult {
        val context = appContext ?: return ProcessResult(1, "", "context not ready")
        val rootfs = RootfsManager.getInstance(context)
        return try {
            if (!rootfs.isInstalled) rootfs.installIfNeeded()
            val payload = BUNDLED_TOOLS.firstOrNull { rootfs.hasAsset(it) }
                ?: return ProcessResult(127, "", "bundled adb payload is missing from the APK")
            val files = rootfs.installBundledTools(payload)
            if (files <= 0) return ProcessResult(127, "", "bundled adb payload extracted nothing")
            envReady = false
            prepareEnv()
            val r = exec(adb("version 2>&1 | head -n 1"), 60_000)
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

    suspend fun installBinary(): ProcessResult = mutex.withLock {
        probe()?.let { return@withLock ProcessResult(0, it) }
        val bundled = installBundled()
        if (bundled.succeeded) return@withLock bundled
        var last = ProcessResult(1, "", "no package manager available")
        for (cmd in listOf(
            "DEBIAN_FRONTEND=noninteractive apt-get install -y -qq adb",
            "DEBIAN_FRONTEND=noninteractive apt-get install -y -qq android-tools-adb",
        )) {
            last = exec(
                "$cmd >/dev/null 2>&1; TMPDIR=/tmp HOME=/root $ADB_PATH version 2>&1 | head -n 1",
                300_000,
            )
            if (last.stdout.contains("Android Debug Bridge", true)) {
                rememberVersion(last.stdout.trim())
                return@withLock ProcessResult(0, version)
            }
        }
        ProcessResult(127, last.combined, "adb could not be installed")
    }

    /**
     * A previous crash can leave a half-dead server or a stale socket holding
     * 5037 - "ADB server didn't ACK" is exactly that symptom, so clear and retry.
     */
    private suspend fun startServer() {
        prepareEnv()
        val first = exec(adb("start-server 2>&1"), 40_000)
        val text = first.combined
        val healthy = text.contains("* daemon started", true) ||
            text.contains("daemon not running", true) ||
            text.contains("already running", true) ||
            text.contains("daemon started successfully", true)
        if (healthy) return
        exec("rm -f /tmp/adb.*.log /tmp/adb.*.pid /root/.android/adbkey.lock 2>/dev/null", 10_000)
        exec(adb("kill-server 2>&1"), 15_000)
        exec(adb("start-server 2>&1"), 40_000)
    }

    // ---- discovery ----

    data class Ports(val pairPort: Int? = null, val connectPort: Int? = null)

    /**
     * adbd advertises both services over DNS-SD. Ask the platform resolver
     * first; the daemon query inside PRoot is the fallback.
     */
    suspend fun discoverPorts(): Ports {
        val context = appContext
        var pair: Int? = null
        var connect: Int? = null
        if (context != null) {
            pair = AdbNsdDiscovery.portOf(context, AdbNsdDiscovery.PAIRING, 4_000)
            connect = AdbNsdDiscovery.portOf(context, AdbNsdDiscovery.CONNECT, 4_000)
        }
        if (pair == null || connect == null) {
            startServer()
            val r = exec(adb("mdns services 2>&1"), 15_000)
            for (line in r.stdout.lineSequence()) {
                if (!line.contains("_adb-tls-")) continue
                val hostPort = line.split('\t', ' ')
                    .lastOrNull { it.contains(':') && it.last().isDigit() }
                    ?: continue
                val port = hostPort.substringAfterLast(':').toIntOrNull() ?: continue
                when {
                    line.contains("_adb-tls-pairing") && pair == null -> pair = port
                    line.contains("_adb-tls-connect") && connect == null -> connect = port
                }
            }
        }
        if (pair != null) savePairPort(pair)
        if (connect != null) prefs?.edit()?.putInt(KEY_PORT, connect)?.apply()
        return Ports(pair, connect)
    }

    // ---- pairing ----

    /** Whole flow from one input: find the pairing port, pair, then connect. */
    suspend fun pairWithCode(code: String): ProcessResult {
        val digits = code.filter(Char::isDigit)
        if (digits.length < 6) return ProcessResult(2, "", "pairing code needs 6 digits")
        ensureInstalled()
        val port = appContext
            ?.let { AdbNsdDiscovery.portOf(it, AdbNsdDiscovery.PAIRING, 4_000) }
            ?: savedPairPort().takeIf { it > 0 }
            ?: discoverPorts().pairPort
        if (port == null) {
            return ProcessResult(
                3,
                "",
                "pairing service not found - open \"Pair device with pairing code\" and retry",
            )
        }
        return pair(port, digits)
    }

    suspend fun pair(pairPort: Int, code: String, host: String = DEFAULT_HOST): ProcessResult {
        if (pairPort !in 1..65535) return ProcessResult(2, "", "invalid pairing port")
        val clean = code.filter(Char::isDigit)
        if (clean.length < 6) return ProcessResult(2, "", "pairing code needs 6 digits")
        ensureInstalled()
        startServer()
        savePairPort(pairPort)

        var r = exec(adb("pair $host:$pairPort $clean 2>&1"), 60_000)
        if (!r.combined.contains("Successfully paired", true)) {
            val lan = lanAddress()
            if (lan != null) {
                val alt = exec(adb("pair $lan:$pairPort $clean 2>&1"), 60_000)
                if (alt.combined.contains("Successfully paired", true)) r = alt
            }
        }
        lastDetail = r.combined.take(400)
        publish()
        if (!r.succeeded || !r.combined.contains("Successfully paired", true)) {
            return ProcessResult(1, r.combined, "pairing rejected")
        }
        exec(adb("kill-server 2>&1"), 10_000)
        markPaired()
        val ports = LinkedHashSet<Int>()
        appContext?.let {
            AdbNsdDiscovery.portOf(it, AdbNsdDiscovery.CONNECT, 4_000)
        }?.let { ports.add(it) }
        savedPort().takeIf { it > 0 }?.let { ports.add(it) }
        var link = ProcessResult(1, "no connect port yet")
        for (p in ports) {
            link = connect(p)
            if (link.succeeded) break
        }
        return ProcessResult(
            0,
            buildString {
                append(r.combined.trim())
                append("\nconnect: ")
                append(link.combined.trim())
            },
        )
    }

    /**
     * adbd advertises the port on the Wi-Fi address and refuses loopback on many
     * builds, so try every plausible address and only trust `adb devices`.
     */
    suspend fun connect(port: Int, host: String = ""): ProcessResult {
        if (port !in 1..65535) return ProcessResult(2, "", "invalid connect port")
        ensureInstalled()
        startServer()
        val logs = StringBuilder()
        val hosts = if (host.isNotEmpty()) listOf(host) else hostCandidates()
        for (h in hosts) {
            val serial = "$h:$port"
            repeat(2) { attempt ->
                val r = exec(adb("connect $serial 2>&1"), 25_000)
                val line = r.combined.lineSequence().firstOrNull { it.isNotBlank() }
                if (!line.isNullOrBlank()) logs.append(line.trim()).append('\n')
                val opened = r.combined.contains("connected to", true) ||
                    r.combined.contains("already connected", true)
                if (opened && awaitDevice(serial)) {
                    connected = true
                    saveSerial(serial, port)
                    markPaired()
                    lastDetail = "shell: $serial"
                    publish()
                    return ProcessResult(0, "$serial connected")
                }
                if (attempt == 0) kotlinx.coroutines.delay(700)
            }
        }
        connected = false
        val tail = if (lastProbe.isNotEmpty()) "\n$lastProbe" else ""
        lastDetail = (logs.toString().trim() + tail).trim().take(600)
        publish()
        return ProcessResult(1, lastDetail, "connect failed")
    }

    /**
     * "connected to" from the client only means the socket opened; the device
     * can still be offline for a moment while TLS settles. Only a shell that
     * answers proves the channel is usable.
     */
    private suspend fun awaitDevice(serial: String, timeoutMs: Long = 6_000): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val probe = exec(adb("-s $serial shell id 2>&1"), 8_000)
            if (probe.stdout.contains("uid=")) return true
            lastProbe = probe.combined.trim().take(200)
            kotlinx.coroutines.delay(600)
        }
        return false
    }

    private fun hostCandidates(): List<String> = runCatching {
        val out = LinkedHashSet<String>()
        out.add(DEFAULT_HOST)
        val pairs = java.net.NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { ni -> ni.inetAddresses.toList().map { ni.name to it } }
            .filter { (_, addr) -> addr is java.net.Inet4Address && addr.isSiteLocalAddress }
        // Wi-Fi first; mobile data (rmnet) never accepts the debugging port.
        pairs.sortedBy { (name, _) -> if (name.startsWith("wlan")) 0 else 1 }
            .forEach { (_, addr) -> addr.hostAddress?.let { out.add(it) } }
        out.toList()
    }.getOrDefault(listOf(DEFAULT_HOST))

    /** Pinned host:port, for a device whose wireless port never changes. */
    suspend fun connectFixed(target: String = fixedTarget()): ProcessResult {
        val hostPort = target.trim()
        val host = hostPort.substringBeforeLast(':', "")
        val port = hostPort.substringAfterLast(':').toIntOrNull()
        if (host.isEmpty() || port == null) return ProcessResult(2, "", "expected host:port")
        val r = connect(port, host)
        if (r.succeeded) saveFixedTarget(hostPort)
        return r
    }

    suspend fun disconnect() {
        exec(adb("disconnect 2>&1"), 10_000)
        connected = false
        lastDetail = "disconnected"
        publish()
    }

    /**
     * Cheap self-heal after a process restart: the key survives, only the live
     * connection does not, so reconnect before declaring failure.
     */
    suspend fun ensureReady(): Boolean {
        if (ShizukuShell.available()) return true
        if (isConnected()) return true
        if (version.isEmpty()) return false
        if (refresh()) return true
        if (!hasPaired() && serial().isEmpty() && fixedTarget().isEmpty()) return false
        fixedTarget().takeIf { it.isNotEmpty() }?.let { if (connectFixed(it).succeeded) return true }
        val ports = LinkedHashSet<Int>()
        savedPort().takeIf { it > 0 }?.let { ports.add(it) }
        discoverPorts().connectPort?.let { ports.add(it) }
        for (p in ports) {
            if (connect(p).succeeded) return true
        }
        return false
    }

    suspend fun refresh(): Boolean {
        val serial = serial()
        if (serial.isEmpty()) {
            connected = false
            publish()
            return false
        }
        val r = exec(adb("-s $serial shell id 2>&1"), 20_000)
        connected = r.stdout.contains("uid=")
        publish()
        return connected
    }

    // ---- command transport ----

    private suspend fun runProcessSuspend(argv: Array<String>, timeoutMs: Long = 10_000): ProcessResult {
        if (argv.isEmpty()) return ProcessResult(2, "", "empty command")
        ShizukuShell.exec(argv.joinToString(" ") { quote(it) }, timeoutMs)?.let { return it }
        val serial = serial()
        if (serial.isEmpty()) return ProcessResult(126, "", "adb is not paired yet; open Settings - Permissions - ADB")
        val remote = argv.joinToString(" ") { quote(it) }
        return exec(adb("-s $serial shell $remote"), timeoutMs)
    }

    suspend fun rawShell(command: String, timeoutMs: Long = 10_000): ProcessResult {
        ShizukuShell.exec(command, timeoutMs)?.let { return it }
        val serial = serial()
        if (serial.isEmpty()) return ProcessResult(126, "", "adb is not paired yet")
        return exec(adb("-s $serial shell $command"), timeoutMs)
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

    private fun lanAddress(): String? = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .asSequence()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList().asSequence() }
            .filterIsInstance<java.net.Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }
            ?.hostAddress
    }.getOrNull()

    // ---- permission ceiling ----

    /** Runtime permissions, appops, accessibility, notification access, debug flag. */
    suspend fun grantAll(pkg: String = DEFAULT_SELF): List<String> {
        val script = grantScript(pkg)
        ShizukuShell.execScript(script)?.let { out ->
            if (out.stdout.contains("PERM ")) {
                publish()
                return summarize(out)
            }
        }
        if (!ensureReady()) {
            return listOf(
                "no privileged channel yet - start Shizuku (no pairing at all), " +
                    "or pair the built-in ADB once",
            )
        }
        val out = runScript(script)
        publish()
        return summarize(out)
    }

    private fun summarize(out: ProcessResult): List<String> {
        val lines = out.stdout.lineSequence()
            .map(String::trim)
            .filter { it.isNotEmpty() }
            .toList()
        val readable = lines.filter {
            it.startsWith("PERM") || it.startsWith("APPOPS") || it.startsWith("EXTRA")
        }
        if (readable.isEmpty()) {
            val raw = out.combined.trim().take(300)
            return listOf(if (raw.isEmpty()) "no output from the device shell" else raw)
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

    /**
     * One device-side script instead of ~70 adb round trips: each extra client
     * run is a process spawn and a queueing point, and shell spam gets throttled.
     */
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

    private suspend fun runScript(script: String): ProcessResult {
        val serial = serial()
        if (serial.isEmpty()) return ProcessResult(126, "", "adb is not paired yet")
        val b64 = android.util.Base64.encodeToString(
            script.toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP,
        )
        val piped = exec(adb("""-s $serial shell "echo $b64 | base64 -d | sh" 2>&1"""), 180_000)
        if (piped.stdout.contains("PERM ")) return piped
        // base64 is missing on a few old images: stage the script and feed it to sh.
        exec("cat > /tmp/minis_grant.sh <<'MINIS_GRANT_EOF'\n$script\nMINIS_GRANT_EOF", 20_000)
        val staged = exec(adb("-s $serial shell sh < /tmp/minis_grant.sh 2>&1"), 180_000)
        return if (staged.stdout.contains("PERM ")) staged else piped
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
