package com.openminis.app.sandbox.offload

import android.content.Context
import com.openminis.app.logging.AppLogger
import com.openminis.app.adb.AdbManager
import com.openminis.app.sandbox.NativeOffloadHandler
import com.openminis.app.sandbox.NativeOffloadRequest
import com.openminis.app.sandbox.NativeOffloadResult
import org.json.JSONArray
import org.json.JSONObject

class AdbOffloadHandler(private val context: Context) : NativeOffloadHandler {

    override fun handle(request: NativeOffloadRequest): NativeOffloadResult {
        val argv = request.argv.drop(1)
        if (argv.isEmpty() || argv[0] == "--help" || argv[0] == "-h" || argv[0] == "help") {
            return ok(HELP)
        }
        if (argv[0] == "--version") return ok("android-adb-cli 2.0 (own adb)")

        val group = argv[0]
        val rest = argv.drop(1)
        val args = OffloadArgs(rest)

        if (group == "service") return handleService(rest, args)
        if (group == "link") return handleLink(rest, args)

        if (!OffloadGate.allow("adb_cli", "android-adb-cli", request)) {
            return errEnvelope(
                "PERMISSION_DENIED",
                "Agent is not allowed to use android-adb-cli. Open Settings → Permissions → Integrations to change.",
                args,
            )
        }

        val ready = kotlinx.coroutines.runBlocking { AdbManager.ensureReady() }
        if (!ready) {
            val snap = AdbManager.snapshot()
            return when {
                snap.state == AdbManager.State.NO_BINARY -> errEnvelope(
                    "ADB_NOT_INSTALLED",
                    "The bundled adb client has not unpacked yet. Open Settings → Permissions → ADB once and it extracts itself; no download is involved.",
                    args,
                )
                snap.state == AdbManager.State.ERROR -> errEnvelope(
                    "ADB_ERROR",
                    snap.detail.ifEmpty { "adb channel is in an error state" },
                    args,
                )
                else -> errEnvelope(
                    "ADB_NOT_PAIRED",
                    "ADB channel is not live. Open Settings → Permissions → ADB: turn on Wireless debugging and pair once with the 6-digit code (the shade notification works too), or run `android-adb-cli link connect <port>`.",
                    args,
                )
            }
        }

        return try {
            when (group) {
                "package" -> handlePackage(rest, args)
                "permission" -> handlePermission(rest, args)
                "activity" -> handleActivity(rest, args)
                "display" -> handleDisplay(rest, args)
                "settings" -> handleSettings(rest, args)
                "user" -> handleUser(rest, args)
                "network" -> handleNetwork(rest, args)
                "input" -> handleInput(rest, args)
                "notification" -> handleNotification(rest, args)
                "file" -> handleFile(rest, args)
                "device" -> handleDevice(rest, args)
                "exec" -> handleExec(rest, args)
                else -> NativeOffloadResult(
                    2,
                    "android-adb-cli: unknown subcommand '$group'.\n" +
                        "  - Try `android-adb-cli exec $group ${rest.joinToString(" ")}`".trimEnd() + " to run as a raw shell command.\n" +
                        "  - Run `android-adb-cli` with no args to see available subcommands.\n",
                )
            }
        } catch (t: Throwable) {
            AppLogger.warning(TAG, "group=$group failed: ${t.message}")
            errEnvelope("OPERATION_FAILED", t.message ?: "unknown", args)
        }
    }

    /**
     * link — 配对与授权入口。配对只需一次：用户在系统「无线调试」里拿到端口和六位码，
     * 之后 adb 用沙箱里的密钥自动认证。
     */
    private fun handleLink(rest: List<String>, args: OffloadArgs): NativeOffloadResult {
        val sub = rest.firstOrNull() ?: "status"
        return when (sub) {
            "pair" -> {
                // <code> alone, or <pair-port> <code> when discovery is unavailable.
                val code: String
                val port: Int?
                if (rest.size >= 3) {
                    port = rest[1].toIntOrNull()
                    code = rest[2]
                } else {
                    port = null
                    code = rest.getOrNull(1) ?: args.get("code")
                        ?: return NativeOffloadResult(2, "link pair: missing <code>\n$LINK_HELP")
                }
                val r = kotlinx.coroutines.runBlocking {
                    if (port != null) AdbManager.pair(port, code) else AdbManager.pairWithCode(code)
                }
                if (r.succeeded) ok("paired: ${r.combined}\n")
                else NativeOffloadResult(1, "FAIL ${r.combined}\n")
            }
            "connect" -> {
                val typed = rest.getOrNull(1)
                val r = kotlinx.coroutines.runBlocking {
                    when {
                        typed == null -> {
                            val port = AdbManager.savedPort()
                            if (port <= 0) AdbManager.ProcessResult(2, "", "link connect: missing <port>")
                            else AdbManager.connect(port)
                        }
                        typed.contains(':') -> AdbManager.connectFixed(typed)
                        else -> {
                            val port = typed.toIntOrNull()
                            if (port == null) AdbManager.ProcessResult(2, "", "link connect: bad <port>")
                            else AdbManager.connect(port)
                        }
                    }
                }
                if (r.succeeded) ok("connected: ${r.combined}\n") else NativeOffloadResult(1, "FAIL ${r.combined}\n")
            }
            "fixed" -> {
                val target = rest.getOrNull(1) ?: AdbManager.fixedTarget()
                if (target.isBlank()) return NativeOffloadResult(2, "link fixed: missing <host:port>\n$LINK_HELP")
                val r = kotlinx.coroutines.runBlocking { AdbManager.connectFixed(target) }
                if (r.succeeded) ok("fixed: ${r.combined}\n") else NativeOffloadResult(1, "FAIL ${r.combined}\n")
            }
            "grant-all" -> {
                val pkg = rest.getOrNull(1) ?: AdbManager.DEFAULT_SELF
                val log = kotlinx.coroutines.runBlocking { AdbManager.grantAll(pkg) }
                ok(log.joinToString("\n") + "\n")
            }
            "discover" -> {
                val ports = kotlinx.coroutines.runBlocking { AdbManager.discoverPorts() }
                okEnvelope(JSONObject()
                    .put("pairing_port", ports.pairPort ?: JSONObject.NULL)
                    .put("connect_port", ports.connectPort ?: JSONObject.NULL), args)
            }
            "status" -> {
                val snap = AdbManager.snapshot()
                okEnvelope(JSONObject()
                    .put("state", snap.state.name)
                    .put("serial", snap.serial)
                    .put("adb_version", snap.version)
                    .put("detail", snap.detail), args)
            }
            "help", "--help", "-h" -> ok(LINK_HELP)
            else -> NativeOffloadResult(2, "link: unknown subcommand '$sub'\n$LINK_HELP")
        }
    }

    private fun handleService(rest: List<String>, args: OffloadArgs): NativeOffloadResult {
        val sub = rest.firstOrNull() ?: "status"
        val snap = AdbManager.snapshot()
        return when (sub) {
            "status" -> {
                val data = JSONObject()
                    .put("state", snap.state.name)
                    .put("running", snap.state == AdbManager.State.CONNECTED)
                    .put("authorized", snap.state == AdbManager.State.CONNECTED)
                    .put("version", snap.version)
                    .put("serial", snap.serial)
                    .put("uid", if (snap.state == AdbManager.State.CONNECTED) 2000 else -1)
                    .put("startup_type", "adb-wireless")
                    .put("detail", snap.detail)
                okEnvelope(data, args)
            }
            "ping" -> {
                if (snap.state == AdbManager.State.CONNECTED) {
                    ok("OK adb shell is live (serial=${snap.serial}, adb=${snap.version})\n")
                } else {
                    NativeOffloadResult(1, "FAIL adb channel is not connected (state=${snap.state})\n")
                }
            }
            "connect" -> {
                val port = rest.getOrNull(1)?.toIntOrNull() ?: AdbManager.savedPort()
                if (port <= 0) return NativeOffloadResult(2, "service connect: missing <port>\n")
                val r = kotlinx.coroutines.runBlocking { AdbManager.connect(port) }
                if (r.succeeded) ok("connected: ${r.combined}\n") else NativeOffloadResult(1, "FAIL ${r.combined}\n")
            }
            "disconnect" -> {
                kotlinx.coroutines.runBlocking { AdbManager.disconnect() }
                ok("disconnected\n")
            }
            "help", "--help", "-h" -> ok(SERVICE_HELP)
            else -> NativeOffloadResult(2, "service: unknown subcommand '$sub'\n$SERVICE_HELP")
        }
    }

    private fun handlePackage(rest: List<String>, args: OffloadArgs): NativeOffloadResult {
        val sub = rest.firstOrNull() ?: return ok(PACKAGE_HELP)
        return when (sub) {
            "list" -> packageList(args)
            "info" -> packageInfo(args.positional.getOrNull(1), args)
            "install" -> packageInstall(args.positional.getOrNull(1), args)
            "uninstall" -> packageUninstall(args.positional.getOrNull(1), args)
            "enable" -> packageEnableDisable(args.positional.getOrNull(1), args, enable = true)
            "disable" -> packageEnableDisable(args.positional.getOrNull(1), args, enable = false)
            "clear" -> packageClear(args.positional.getOrNull(1), args)
            "path" -> packagePath(args.positional.getOrNull(1), args)
            "help", "--help", "-h" -> ok(PACKAGE_HELP)
            else -> NativeOffloadResult(2, "package: unknown subcommand '$sub'\n$PACKAGE_HELP")
        }
    }

    private fun packageList(args: OffloadArgs): NativeOffloadResult {
        val cmd = mutableListOf("pm", "list", "packages")
        if (args.hasFlag("system")) cmd.add("-s")
        if (args.hasFlag("third-party", "3")) cmd.add("-3")
        if (args.hasFlag("disabled")) cmd.add("-d")
        args.get("user")?.let { cmd.addAll(listOf("--user", it)) }
        args.get("filter")?.let { cmd.add(it) }
        val r = AdbManager.runProcess(cmd.toTypedArray())
        if (r.exitCode != 0) return errEnvelope("OPERATION_FAILED", failMessage(r), args)
        val pkgs = r.stdout.lineSequence()
            .map { it.removePrefix("package:") }
            .filter { it.isNotBlank() }
            .toList()
        if (args.get("format") == "json") {
            val arr = JSONArray()
            for (p in pkgs) arr.put(JSONObject().put("packageName", p))
            return okEnvelope(arr, args)
        }
        if (args.get("format") == "csv") {
            val csv = "packageName\n" + pkgs.joinToString("\n")
            return ok(csv + "\n")
        }
        return ok(pkgs.joinToString("\n") + if (pkgs.isEmpty()) "" else "\n")
    }

    private fun packageInfo(pkg: String?, args: OffloadArgs): NativeOffloadResult {
        if (pkg.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "package info <packageName>", args)
        val cmd = mutableListOf("dumpsys", "package", pkg)
        val r = AdbManager.runProcess(cmd.toTypedArray(), timeoutMs = 10_000)
        if (r.exitCode != 0) return errEnvelope("PACKAGE_NOT_FOUND", r.combined, args)
        val d = parseDumpsysPackage(r.stdout, pkg)
        return okEnvelope(d, args)
    }

    private fun packageInstall(apk: String?, args: OffloadArgs): NativeOffloadResult {
        if (apk.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "package install <apkPath>", args)
        val cmd = mutableListOf("pm", "install")
        if (args.hasFlag("replace", "r")) cmd.add("-r") else cmd.add("-r")
        if (args.hasFlag("downgrade")) cmd.add("-d")
        if (args.hasFlag("grant-permissions")) cmd.add("-g")
        args.get("user")?.let { cmd.addAll(listOf("--user", it)) }
        cmd.add(apk)
        val r = AdbManager.runProcess(cmd.toTypedArray(), timeoutMs = 60_000)
        return if (r.exitCode == 0 && r.stdout.contains("Success")) {
            okEnvelope(JSONObject().put("installed", apk), args)
        } else {
            errEnvelope("OPERATION_FAILED", r.combined.ifBlank { "install failed" }, args)
        }
    }

    private fun packageUninstall(pkg: String?, args: OffloadArgs): NativeOffloadResult {
        if (pkg.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "package uninstall <packageName>", args)
        val cmd = mutableListOf("pm", "uninstall")
        if (args.hasFlag("keep-data", "k")) cmd.add("-k")
        args.get("user")?.let { cmd.addAll(listOf("--user", it)) }
        cmd.add(pkg)
        val r = AdbManager.runProcess(cmd.toTypedArray(), timeoutMs = 30_000)
        return if (r.exitCode == 0 && r.stdout.contains("Success")) {
            okEnvelope(JSONObject().put("uninstalled", pkg), args)
        } else {
            errEnvelope("OPERATION_FAILED", r.combined.ifBlank { "uninstall failed" }, args)
        }
    }

    private fun packageEnableDisable(pkg: String?, args: OffloadArgs, enable: Boolean): NativeOffloadResult {
        if (pkg.isNullOrBlank()) {
            return errEnvelope("INVALID_ARGS", "package ${if (enable) "enable" else "disable"} <packageName>", args)
        }
        val verb = if (enable) "enable" else "disable-user"
        val cmd = mutableListOf("pm", verb)
        args.get("user")?.let { cmd.addAll(listOf("--user", it)) }
        cmd.add(pkg)
        val r = AdbManager.runProcess(cmd.toTypedArray())
        return if (r.exitCode == 0) {
            okEnvelope(JSONObject().put("package", pkg).put("state", if (enable) "enabled" else "disabled"), args)
        } else {
            errEnvelope("OPERATION_FAILED", failMessage(r), args)
        }
    }

    private fun packageClear(pkg: String?, args: OffloadArgs): NativeOffloadResult {
        if (pkg.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "package clear <packageName>", args)
        val cmd: MutableList<String> = if (args.hasFlag("cache-only")) {
            mutableListOf("pm", "trim-caches", "1G")
        } else {
            mutableListOf("pm", "clear").apply {
                args.get("user")?.let { addAll(listOf("--user", it)) }
                add(pkg)
            }
        }
        val r = AdbManager.runProcess(cmd.toTypedArray(), timeoutMs = 15_000)
        return if (r.exitCode == 0) okEnvelope(JSONObject().put("cleared", pkg), args)
        else errEnvelope("OPERATION_FAILED", failMessage(r), args)
    }

    private fun packagePath(pkg: String?, args: OffloadArgs): NativeOffloadResult {
        if (pkg.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "package path <packageName>", args)
        val r = AdbManager.runProcess(arrayOf("pm", "path", pkg))
        if (r.exitCode != 0) return errEnvelope("PACKAGE_NOT_FOUND", r.combined, args)
        val paths = r.stdout.lineSequence()
            .map { it.removePrefix("package:") }
            .filter { it.isNotBlank() }
            .toList()
        return if (args.get("format") == "json") okEnvelope(JSONArray(paths), args)
        else ok(paths.joinToString("\n") + "\n")
    }

    private fun handlePermission(rest: List<String>, args: OffloadArgs): NativeOffloadResult {
        val sub = rest.firstOrNull() ?: return ok(PERMISSION_HELP)
        return when (sub) {
            "list" -> permissionList(args.positional.getOrNull(1), args)
            "grant" -> permissionGrantRevoke(args.positional.getOrNull(1), args.positional.getOrNull(2), args, grant = true)
            "revoke" -> permissionGrantRevoke(args.positional.getOrNull(1), args.positional.getOrNull(2), args, grant = false)
            "appops" -> permissionAppops(args.positional.drop(1), args)
            "help", "--help", "-h" -> ok(PERMISSION_HELP)
            else -> NativeOffloadResult(2, "permission: unknown subcommand '$sub'\n$PERMISSION_HELP")
        }
    }

    private fun permissionList(pkg: String?, args: OffloadArgs): NativeOffloadResult {
        if (pkg.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "permission list <packageName>", args)
        val cmd = mutableListOf("dumpsys", "package", pkg)
        val r = AdbManager.runProcess(cmd.toTypedArray(), timeoutMs = 10_000)
        if (r.exitCode != 0) return errEnvelope("PACKAGE_NOT_FOUND", r.combined, args)
        val perms = parseDumpsysPermissions(r.stdout)
        val onlyGranted = args.hasFlag("granted")
        val onlyDenied = args.hasFlag("denied")
        val onlyDangerous = args.hasFlag("dangerous")
        val filtered = perms.filter { p ->
            (!onlyGranted || p.granted) &&
                (!onlyDenied || !p.granted) &&
                (!onlyDangerous || p.dangerous)
        }
        if (args.get("format") == "json") {
            val arr = JSONArray()
            for (p in filtered) {
                arr.put(JSONObject()
                    .put("name", p.name)
                    .put("granted", p.granted)
                    .put("dangerous", p.dangerous))
            }
            return okEnvelope(arr, args)
        }
        val text = filtered.joinToString("\n") { "${if (it.granted) "✓" else "✗"} ${it.name}" }
        return ok(text + if (text.isNotEmpty()) "\n" else "")
    }

    private fun permissionGrantRevoke(pkg: String?, perm: String?, args: OffloadArgs, grant: Boolean): NativeOffloadResult {
        if (pkg.isNullOrBlank() || perm.isNullOrBlank()) {
            return errEnvelope("INVALID_ARGS", "permission ${if (grant) "grant" else "revoke"} <pkg> <permission>", args)
        }
        val cmd = mutableListOf("pm", if (grant) "grant" else "revoke")
        args.get("user")?.let { cmd.addAll(listOf("--user", it)) }
        cmd.add(pkg); cmd.add(perm)
        val r = AdbManager.runProcess(cmd.toTypedArray())
        return if (r.exitCode == 0) {
            okEnvelope(JSONObject().put("package", pkg).put("permission", perm).put("granted", grant), args)
        } else {
            errEnvelope("OPERATION_FAILED", failMessage(r), args)
        }
    }

    private fun permissionAppops(pos: List<String>, args: OffloadArgs): NativeOffloadResult {
        if (pos.size < 3) return errEnvelope("INVALID_ARGS", "permission appops <pkg> <op> <mode>", args)
        val (pkg, op, mode) = Triple(pos[0], pos[1], pos[2])
        val r = AdbManager.runProcess(arrayOf("appops", "set", pkg, op, mode))
        return if (r.exitCode == 0) {
            okEnvelope(JSONObject().put("package", pkg).put("op", op).put("mode", mode), args)
        } else {
            errEnvelope("OPERATION_FAILED", failMessage(r), args)
        }
    }

    private fun handleActivity(rest: List<String>, args: OffloadArgs): NativeOffloadResult {
        val sub = rest.firstOrNull() ?: return ok(ACTIVITY_HELP)
        return when (sub) {
            "start" -> activityStart(args)
            "force-stop" -> activityForceStop(args.positional.getOrNull(1), args)
            "kill" -> activityKill(args.positional.getOrNull(1), args)
            "broadcast" -> activityBroadcast(args.positional.getOrNull(1), args)
            "top" -> activityTop(args)
            "help", "--help", "-h" -> ok(ACTIVITY_HELP)
            else -> NativeOffloadResult(2, "activity: unknown subcommand '$sub'\n$ACTIVITY_HELP")
        }
    }

    private fun activityStart(args: OffloadArgs): NativeOffloadResult {
        val cmd = mutableListOf("am", "start", "-W")
        args.get("action", "a")?.let { cmd.addAll(listOf("-a", it)) }
        args.get("data", "d")?.let { cmd.addAll(listOf("-d", it)) }
        args.get("package", "p")?.let { cmd.addAll(listOf("-p", it)) }
        args.get("component", "c")?.let { cmd.addAll(listOf("-n", it)) }
        args.get("user")?.let { cmd.addAll(listOf("--user", it)) }
        for ((k, v) in extras(args, "extra-string")) {
            cmd.addAll(listOf("--es", k, v))
        }
        for ((k, v) in extras(args, "extra-int")) {
            cmd.addAll(listOf("--ei", k, v))
        }
        for ((k, v) in extras(args, "extra-bool")) {
            cmd.addAll(listOf("--ez", k, v))
        }
        val r = AdbManager.runProcess(cmd.toTypedArray(), timeoutMs = 15_000)
        return if (r.exitCode == 0) okEnvelope(JSONObject().put("status", "started").put("output", r.stdout), args)
        else errEnvelope("OPERATION_FAILED", failMessage(r), args)
    }

    private fun activityForceStop(pkg: String?, args: OffloadArgs): NativeOffloadResult {
        if (pkg.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "activity force-stop <pkg>", args)
        val cmd = mutableListOf("am", "force-stop")
        args.get("user")?.let { cmd.addAll(listOf("--user", it)) }
        cmd.add(pkg)
        val r = AdbManager.runProcess(cmd.toTypedArray())
        return if (r.exitCode == 0) okEnvelope(JSONObject().put("stopped", pkg), args)
        else errEnvelope("OPERATION_FAILED", failMessage(r), args)
    }

    private fun activityKill(pkg: String?, args: OffloadArgs): NativeOffloadResult {
        if (pkg.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "activity kill <pkg>", args)
        val r = AdbManager.runProcess(arrayOf("am", "kill", pkg))
        return if (r.exitCode == 0) okEnvelope(JSONObject().put("killed", pkg), args)
        else errEnvelope("OPERATION_FAILED", failMessage(r), args)
    }

    private fun activityBroadcast(action: String?, args: OffloadArgs): NativeOffloadResult {
        if (action.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "activity broadcast <action>", args)
        val cmd = mutableListOf("am", "broadcast", "-a", action)
        args.get("package")?.let { cmd.addAll(listOf("-p", it)) }
        args.get("component")?.let { cmd.addAll(listOf("-n", it)) }
        args.get("user")?.let { cmd.addAll(listOf("--user", it)) }
        for ((k, v) in extras(args, "extra-string")) cmd.addAll(listOf("--es", k, v))
        for ((k, v) in extras(args, "extra-int")) cmd.addAll(listOf("--ei", k, v))
        val r = AdbManager.runProcess(cmd.toTypedArray())
        return if (r.exitCode == 0) okEnvelope(JSONObject().put("broadcast", action).put("output", r.stdout), args)
        else errEnvelope("OPERATION_FAILED", failMessage(r), args)
    }

    private fun activityTop(args: OffloadArgs): NativeOffloadResult {
        val r = AdbManager.runProcess(arrayOf("dumpsys", "activity", "activities"), timeoutMs = 6_000)
        if (r.exitCode != 0) return errEnvelope("OPERATION_FAILED", failMessage(r), args)
        val regex = Regex("""topResumedActivity=ActivityRecord\{[^ ]+ \d+ ([^/]+)/([^ ]+)""")
        val m = regex.find(r.stdout)
        val obj = if (m != null) {
            JSONObject().put("packageName", m.groupValues[1]).put("activityName", m.groupValues[2])
        } else {
            JSONObject().put("packageName", "unknown").put("activityName", "unknown")
        }
        return okEnvelope(obj, args)
    }

    private fun handleDisplay(rest: List<String>, args: OffloadArgs): NativeOffloadResult {
        val sub = rest.firstOrNull() ?: return ok(DISPLAY_HELP)
        return when (sub) {
            "list" -> displayList(args)
            "set" -> displaySet(args)
            "reset" -> displayReset(args)
            "help", "--help", "-h" -> ok(DISPLAY_HELP)
            else -> NativeOffloadResult(2, "display: unknown subcommand '$sub'\n$DISPLAY_HELP")
        }
    }

    private fun displayList(args: OffloadArgs): NativeOffloadResult {
        val r = AdbManager.runProcess(arrayOf("dumpsys", "display"), timeoutMs = 6_000)
        if (r.exitCode != 0) return errEnvelope("OPERATION_FAILED", failMessage(r), args)
        val displays = JSONArray()
        val blockRegex = Regex("""DisplayDeviceInfo\{"[^"]*"[^}]*\}""")
        for (block in blockRegex.findAll(r.stdout)) {
            val text = block.value
            val w = Regex("""(\d+) x (\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
            val h = Regex("""(\d+) x (\d+)""").find(text)?.groupValues?.get(2)?.toIntOrNull()
            val dpi = Regex("""density (\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
            val rate = Regex("""(\d+(?:\.\d+)?) fps""").find(text)?.groupValues?.get(1)?.toDoubleOrNull()
            val rotation = Regex("""rotation (\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
            displays.put(JSONObject()
                .put("width", w ?: -1)
                .put("height", h ?: -1)
                .put("density", dpi ?: -1)
                .put("refreshRate", rate ?: -1.0)
                .put("rotation", rotation ?: 0))
        }
        return okEnvelope(displays, args)
    }

    private fun displaySet(args: OffloadArgs): NativeOffloadResult {
        var ok = true
        val results = JSONObject()
        args.getInt("density")?.let {
            val r = AdbManager.runProcess(arrayOf("wm", "density", it.toString()))
            results.put("density", r.exitCode == 0)
            ok = ok && r.exitCode == 0
        }
        val w = args.getInt("width"); val h = args.getInt("height")
        if (w != null && h != null) {
            val r = AdbManager.runProcess(arrayOf("wm", "size", "${w}x${h}"))
            results.put("size", r.exitCode == 0)
            ok = ok && r.exitCode == 0
        }
        return if (ok) okEnvelope(results, args)
        else errEnvelope("OPERATION_FAILED", "one or more `wm` calls failed: $results", args)
    }

    private fun displayReset(args: OffloadArgs): NativeOffloadResult {
        val r1 = AdbManager.runProcess(arrayOf("wm", "size", "reset"))
        val r2 = AdbManager.runProcess(arrayOf("wm", "density", "reset"))
        return if (r1.exitCode == 0 && r2.exitCode == 0) okEnvelope(JSONObject().put("reset", true), args)
        else errEnvelope("OPERATION_FAILED", "size:${r1.combined} density:${r2.combined}", args)
    }

    private fun handleSettings(rest: List<String>, args: OffloadArgs): NativeOffloadResult {
        val sub = rest.firstOrNull() ?: return ok(SETTINGS_HELP)
        val ns = args.positional.getOrNull(1)
        return when (sub) {
            "get" -> settingsGet(ns, args.positional.getOrNull(2), args)
            "set" -> settingsSet(ns, args.positional.getOrNull(2), args.positional.getOrNull(3), args)
            "delete" -> settingsDelete(ns, args.positional.getOrNull(2), args)
            "list" -> settingsList(ns, args)
            "help", "--help", "-h" -> ok(SETTINGS_HELP)
            else -> NativeOffloadResult(2, "settings: unknown subcommand '$sub'\n$SETTINGS_HELP")
        }
    }

    private fun validNs(ns: String?): Boolean = ns in listOf("global", "secure", "system")

    private fun settingsGet(ns: String?, key: String?, args: OffloadArgs): NativeOffloadResult {
        if (!validNs(ns) || key.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "settings get <global|secure|system> <key>", args)
        val r = AdbManager.runProcess(arrayOf("settings", "get", ns!!, key))
        if (r.exitCode == 0) return okEnvelope(JSONObject().put("key", key).put("value", r.stdout.trim()), args)
        val hint = r.combined.ifBlank {
            when (r.exitCode) {
                1 -> "settings $ns key='$key' does not exist or is not readable (exitCode=1). " +
                    "Try `android-adb-cli settings list $ns` to see available keys."
                124 -> "settings get $ns $key timed out (exitCode=124); raise --timeout-ms or check the adb channel with `service ping`."
                143 -> "settings get $ns $key was killed mid-flight (SIGTERM/exitCode=143); " +
                    "the privileged process was destroyed before it could finish."
                else -> "settings get $ns $key failed (exitCode=${r.exitCode})"
            }
        }
        return errEnvelope("OPERATION_FAILED", hint, args)
    }

    private fun settingsSet(ns: String?, key: String?, value: String?, args: OffloadArgs): NativeOffloadResult {
        if (!validNs(ns) || key.isNullOrBlank() || value == null) {
            return errEnvelope("INVALID_ARGS", "settings set <ns> <key> <value>", args)
        }
        val r = AdbManager.runProcess(arrayOf("settings", "put", ns!!, key, value))
        return if (r.exitCode == 0) okEnvelope(JSONObject().put("key", key).put("value", value), args)
        else errEnvelope(
            "OPERATION_FAILED",
            r.combined.ifBlank { "settings put $ns $key failed (exitCode=${r.exitCode})" },
            args,
        )
    }

    private fun settingsDelete(ns: String?, key: String?, args: OffloadArgs): NativeOffloadResult {
        if (!validNs(ns) || key.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "settings delete <ns> <key>", args)
        val r = AdbManager.runProcess(arrayOf("settings", "delete", ns!!, key))
        return if (r.exitCode == 0) okEnvelope(JSONObject().put("deleted", key), args)
        else errEnvelope("OPERATION_FAILED", failMessage(r, "settings delete $ns $key"), args)
    }

    private fun settingsList(ns: String?, args: OffloadArgs): NativeOffloadResult {
        if (!validNs(ns)) return errEnvelope("INVALID_ARGS", "settings list <global|secure|system>", args)
        val r = AdbManager.runProcess(arrayOf("settings", "list", ns!!), timeoutMs = 8_000)
        if (r.exitCode != 0) return errEnvelope("OPERATION_FAILED", failMessage(r, "settings list $ns"), args)
        val filter = args.get("filter")
        val obj = JSONObject()
        for (line in r.stdout.lineSequence()) {
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val k = line.substring(0, eq); val v = line.substring(eq + 1)
            if (filter != null && !k.contains(filter)) continue
            obj.put(k, v)
        }
        return okEnvelope(obj, args)
    }

    private fun handleUser(rest: List<String>, args: OffloadArgs): NativeOffloadResult {
        val sub = rest.firstOrNull() ?: return ok(USER_HELP)
        return when (sub) {
            "list" -> userList(args)
            "create" -> userCreate(args.positional.getOrNull(1), args)
            "remove" -> userRemove(args.positional.getOrNull(1), args)
            "switch" -> userSwitch(args.positional.getOrNull(1), args)
            "start" -> userStartStop(args.positional.getOrNull(1), args, start = true)
            "stop" -> userStartStop(args.positional.getOrNull(1), args, start = false)
            "help", "--help", "-h" -> ok(USER_HELP)
            else -> NativeOffloadResult(2, "user: unknown subcommand '$sub'\n$USER_HELP")
        }
    }

    private fun userList(args: OffloadArgs): NativeOffloadResult {
        val r = AdbManager.runProcess(arrayOf("pm", "list", "users"))
        if (r.exitCode != 0) return errEnvelope("OPERATION_FAILED", failMessage(r), args)
        val users = JSONArray()
        val regex = Regex("""UserInfo\{(\d+):([^:}]*):([\da-fA-Fx]+)\}\s*(running)?""")
        for (m in regex.findAll(r.stdout)) {
            users.put(JSONObject()
                .put("userId", m.groupValues[1].toIntOrNull() ?: -1)
                .put("name", m.groupValues[2])
                .put("flags", m.groupValues[3])
                .put("isRunning", m.groupValues[4] == "running"))
        }
        return okEnvelope(users, args)
    }

    private fun userCreate(name: String?, args: OffloadArgs): NativeOffloadResult {
        if (name.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "user create <name>", args)
        val cmd = mutableListOf("pm", "create-user")
        if (args.hasFlag("managed-profile")) cmd.add("--profileOf")
        if (args.hasFlag("guest")) cmd.add("--guest")
        cmd.add(name)
        val r = AdbManager.runProcess(cmd.toTypedArray())
        return if (r.exitCode == 0) okEnvelope(JSONObject().put("created", r.stdout.trim()), args)
        else errEnvelope("OPERATION_FAILED", failMessage(r), args)
    }

    private fun userRemove(id: String?, args: OffloadArgs): NativeOffloadResult {
        if (id.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "user remove <userId>", args)
        val r = AdbManager.runProcess(arrayOf("pm", "remove-user", id))
        return if (r.exitCode == 0) okEnvelope(JSONObject().put("removed", id), args)
        else errEnvelope("OPERATION_FAILED", failMessage(r), args)
    }

    private fun userSwitch(id: String?, args: OffloadArgs): NativeOffloadResult {
        if (id.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "user switch <userId>", args)
        val r = AdbManager.runProcess(arrayOf("am", "switch-user", id))
        return if (r.exitCode == 0) okEnvelope(JSONObject().put("switched", id), args)
        else errEnvelope("OPERATION_FAILED", failMessage(r), args)
    }

    private fun userStartStop(id: String?, args: OffloadArgs, start: Boolean): NativeOffloadResult {
        if (id.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "user ${if (start) "start" else "stop"} <userId>", args)
        val r = AdbManager.runProcess(arrayOf("am", if (start) "start-user" else "stop-user", id))
        return if (r.exitCode == 0) okEnvelope(JSONObject().put(if (start) "started" else "stopped", id), args)
        else errEnvelope("OPERATION_FAILED", failMessage(r), args)
    }

    private fun handleNetwork(rest: List<String>, args: OffloadArgs): NativeOffloadResult {
        val sub = rest.firstOrNull() ?: return ok(NETWORK_HELP)
        return when (sub) {
            "restrict" -> networkRestrict(args.positional.getOrNull(1), args, restrict = true)
            "allow" -> networkRestrict(args.positional.getOrNull(1), args, restrict = false)
            "stats" -> networkStats(args.positional.getOrNull(1), args)
            "help", "--help", "-h" -> ok(NETWORK_HELP)
            else -> NativeOffloadResult(2, "network: unknown subcommand '$sub'\n$NETWORK_HELP")
        }
    }

    private fun networkRestrict(pkg: String?, args: OffloadArgs, restrict: Boolean): NativeOffloadResult {
        if (pkg.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "network ${if (restrict) "restrict" else "allow"} <pkg>", args)
        val results = JSONObject()
        val all = args.hasFlag("all")
        if (args.hasFlag("background") || all) {
            val mode = if (restrict) "ignore" else "allow"
            val r = AdbManager.runProcess(arrayOf("appops", "set", pkg, "RUN_ANY_IN_BACKGROUND", mode))
            results.put("background", r.exitCode == 0)
        }
        if (args.hasFlag("wifi") || all) {
            val r = AdbManager.runProcess(arrayOf("cmd", "netpolicy",
                if (restrict) "add" else "remove", "restrict-background-whitelist", pkgUid(pkg)))
            results.put("wifi", r.exitCode == 0)
        }
        if (args.hasFlag("data") || all) {
            val r = AdbManager.runProcess(arrayOf("cmd", "netpolicy",
                if (restrict) "add" else "remove", "restrict-background-blacklist", pkgUid(pkg)))
            results.put("data", r.exitCode == 0)
        }
        return okEnvelope(results, args)
    }

    private fun networkStats(pkg: String?, args: OffloadArgs): NativeOffloadResult {
        if (pkg.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "network stats <pkg>", args)
        val r = AdbManager.runProcess(arrayOf("dumpsys", "netstats", "detail"), timeoutMs = 10_000)
        if (r.exitCode != 0) return errEnvelope("OPERATION_FAILED", failMessage(r), args)
        val uid = pkgUid(pkg).toIntOrNull() ?: -1
        val (rx, tx) = parseNetstats(r.stdout, uid)
        val obj = JSONObject().put("package", pkg).put("uid", uid).put("rx_bytes", rx).put("tx_bytes", tx)
        return okEnvelope(obj, args)
    }

    private fun pkgUid(pkg: String): String {
        val r = AdbManager.runProcess(arrayOf("dumpsys", "package", pkg), timeoutMs = 6_000)
        val m = Regex("""userId=(\d+)""").find(r.stdout)
        return m?.groupValues?.get(1) ?: "0"
    }

    private fun handleInput(rest: List<String>, args: OffloadArgs): NativeOffloadResult {
        val sub = rest.firstOrNull() ?: return ok(INPUT_HELP)
        return when (sub) {
            "tap" -> inputTap(args.positional.getOrNull(1), args.positional.getOrNull(2), args)
            "swipe" -> inputSwipe(args.positional.drop(1), args)
            "key" -> inputKey(args.positional.getOrNull(1), args)
            "text" -> inputText(args.positional.drop(1).joinToString(" "), args)
            "help", "--help", "-h" -> ok(INPUT_HELP)
            else -> NativeOffloadResult(2, "input: unknown subcommand '$sub'\n$INPUT_HELP")
        }
    }

    private fun inputTap(x: String?, y: String?, args: OffloadArgs): NativeOffloadResult {
        if (x.isNullOrBlank() || y.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "input tap <x> <y>", args)
        val r = AdbManager.runProcess(arrayOf("input", "tap", x, y))
        return if (r.exitCode == 0) okEnvelope(JSONObject().put("tap", "$x,$y"), args)
        else errEnvelope("OPERATION_FAILED", failMessage(r), args)
    }

    private fun inputSwipe(coords: List<String>, args: OffloadArgs): NativeOffloadResult {
        if (coords.size < 4) return errEnvelope("INVALID_ARGS", "input swipe <x1> <y1> <x2> <y2>", args)
        val cmd = mutableListOf("input", "swipe", coords[0], coords[1], coords[2], coords[3])
        args.get("duration")?.let { cmd.add(it) }
        val r = AdbManager.runProcess(cmd.toTypedArray())
        return if (r.exitCode == 0) okEnvelope(JSONObject().put("swipe", coords.take(4)), args)
        else errEnvelope("OPERATION_FAILED", failMessage(r), args)
    }

    private fun inputKey(key: String?, args: OffloadArgs): NativeOffloadResult {
        if (key.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "input key <keycode>", args)
        val cmd = mutableListOf("input", "keyevent")
        if (args.hasFlag("long-press")) cmd.add("--longpress")
        cmd.add(key)
        val r = AdbManager.runProcess(cmd.toTypedArray())
        return if (r.exitCode == 0) okEnvelope(JSONObject().put("key", key), args)
        else errEnvelope("OPERATION_FAILED", failMessage(r), args)
    }

    private fun inputText(text: String, args: OffloadArgs): NativeOffloadResult {
        if (text.isBlank()) return errEnvelope("INVALID_ARGS", "input text <text>", args)
        val safe = text.replace(' ', '%').replace("'", "")
        val r = AdbManager.runProcess(arrayOf("input", "text", safe))
        return if (r.exitCode == 0) okEnvelope(JSONObject().put("text", text), args)
        else errEnvelope("OPERATION_FAILED", failMessage(r), args)
    }

    private fun handleNotification(rest: List<String>, args: OffloadArgs): NativeOffloadResult {
        val sub = rest.firstOrNull() ?: return ok(NOTIFICATION_HELP)
        return when (sub) {
            "list" -> notificationList(args)
            "dismiss" -> notificationDismiss(args)
            "channel" -> notificationChannel(rest.drop(1), args)
            "help", "--help", "-h" -> ok(NOTIFICATION_HELP)
            else -> NativeOffloadResult(2, "notification: unknown subcommand '$sub'\n$NOTIFICATION_HELP")
        }
    }

    private fun notificationList(args: OffloadArgs): NativeOffloadResult {
        val r = AdbManager.runProcess(arrayOf("dumpsys", "notification", "--noredact"), timeoutMs = 8_000)
        if (r.exitCode != 0) return errEnvelope("OPERATION_FAILED", failMessage(r), args)
        val arr = JSONArray()
        val pkgFilter = args.get("package")
        val regex = Regex("""NotificationRecord\(.*?pkg=([^\s]+).*?id=(\d+).*?tag=([^\s]+)?""")
        for (m in regex.findAll(r.stdout)) {
            val pkg = m.groupValues[1]
            if (pkgFilter != null && pkg != pkgFilter) continue
            arr.put(JSONObject()
                .put("packageName", pkg)
                .put("id", m.groupValues[2].toIntOrNull() ?: -1)
                .put("tag", m.groupValues[3].ifBlank { null }))
        }
        return okEnvelope(arr, args)
    }

    private fun notificationDismiss(args: OffloadArgs): NativeOffloadResult {
        if (args.hasFlag("all")) {
            val r = AdbManager.runProcess(arrayOf("cmd", "notification", "cancel_all"))
            return if (r.exitCode == 0) okEnvelope(JSONObject().put("cancelled", "all"), args)
            else errEnvelope("OPERATION_FAILED", failMessage(r), args)
        }
        val pkg = args.get("package")
        val id = args.get("id")
        return when {
            pkg != null -> {
                val r = AdbManager.runProcess(arrayOf("cmd", "notification", "cancel", pkg))
                if (r.exitCode == 0) okEnvelope(JSONObject().put("cancelled", pkg), args)
                else errEnvelope("OPERATION_FAILED", failMessage(r), args)
            }
            id != null -> {
                val r = AdbManager.runProcess(arrayOf("cmd", "notification", "cancel", id))
                if (r.exitCode == 0) okEnvelope(JSONObject().put("cancelled_id", id), args)
                else errEnvelope("OPERATION_FAILED", failMessage(r), args)
            }
            else -> errEnvelope("INVALID_ARGS", "notification dismiss --all | --package <pkg> | --id <id>", args)
        }
    }

    private fun notificationChannel(rest: List<String>, args: OffloadArgs): NativeOffloadResult {
        val sub = rest.firstOrNull() ?: return errEnvelope("INVALID_ARGS", "notification channel list <pkg> | set <pkg> <channelId> [--block|--unblock|--importance N]", args)
        return when (sub) {
            "list" -> {
                val pkg = rest.getOrNull(1) ?: return errEnvelope("INVALID_ARGS", "notification channel list <pkg>", args)
                val r = AdbManager.runProcess(arrayOf("dumpsys", "notification"), timeoutMs = 8_000)
                if (r.exitCode != 0) return errEnvelope("OPERATION_FAILED", failMessage(r), args)
                val arr = JSONArray()
                val regex = Regex("""NotificationChannel\{.*?id=([^,]+).*?name=([^,]+).*?importance=(\d+)""")
                for (m in regex.findAll(r.stdout)) {
                    arr.put(JSONObject()
                        .put("id", m.groupValues[1])
                        .put("name", m.groupValues[2])
                        .put("importance", m.groupValues[3].toIntOrNull() ?: -1))
                }
                okEnvelope(arr, args)
            }
            "set" -> {
                val pkg = rest.getOrNull(1)
                val ch = rest.getOrNull(2)
                if (pkg == null || ch == null) return errEnvelope("INVALID_ARGS", "notification channel set <pkg> <channelId>", args)
                val cmd = mutableListOf("cmd", "notification")
                when {
                    args.hasFlag("block") -> { cmd.addAll(listOf("set_bubbles", pkg, "0")) }
                    args.hasFlag("unblock") -> { cmd.addAll(listOf("set_bubbles", pkg, "1")) }
                    else -> {
                        val imp = args.get("importance") ?: return errEnvelope("INVALID_ARGS", "channel set requires --block/--unblock/--importance", args)
                        cmd.addAll(listOf("set_channel_importance", pkg, ch, imp))
                    }
                }
                val r = AdbManager.runProcess(cmd.toTypedArray())
                if (r.exitCode == 0) okEnvelope(JSONObject().put("channel", ch).put("package", pkg), args)
                else errEnvelope("OPERATION_FAILED", failMessage(r), args)
            }
            else -> errEnvelope("INVALID_ARGS", "notification channel list|set", args)
        }
    }

    private fun handleFile(rest: List<String>, args: OffloadArgs): NativeOffloadResult {
        val sub = rest.firstOrNull() ?: return ok(FILE_HELP)
        return when (sub) {
            "ls" -> fileLs(args.positional.getOrNull(1), args)
            "pull" -> filePullPush(args.positional.getOrNull(1), args.positional.getOrNull(2), args, pull = true)
            "push" -> filePullPush(args.positional.getOrNull(1), args.positional.getOrNull(2), args, pull = false)
            "rm" -> fileRm(args.positional.getOrNull(1), args)
            "help", "--help", "-h" -> ok(FILE_HELP)
            else -> NativeOffloadResult(2, "file: unknown subcommand '$sub'\n$FILE_HELP")
        }
    }

    private fun fileLs(path: String?, args: OffloadArgs): NativeOffloadResult {
        if (path.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "file ls <path>", args)
        val cmd = mutableListOf("ls")
        if (args.hasFlag("long", "l")) cmd.add("-la") else cmd.add("-1")
        if (args.hasFlag("recursive", "r")) cmd.add("-R")
        cmd.add(path)
        val r = AdbManager.runProcess(cmd.toTypedArray(), timeoutMs = 8_000)
        return if (r.exitCode == 0) ok(r.stdout + "\n")
        else errEnvelope("OPERATION_FAILED", failMessage(r), args)
    }

    private fun filePullPush(src: String?, dst: String?, args: OffloadArgs, pull: Boolean): NativeOffloadResult {
        if (src.isNullOrBlank() || dst.isNullOrBlank()) {
            return errEnvelope("INVALID_ARGS", "file ${if (pull) "pull" else "push"} <src> <dst>", args)
        }
        val r = AdbManager.runProcess(arrayOf("cp", "-r", src, dst), timeoutMs = 30_000)
        return if (r.exitCode == 0) okEnvelope(JSONObject().put("src", src).put("dst", dst), args)
        else errEnvelope("OPERATION_FAILED", failMessage(r), args)
    }

    private fun fileRm(path: String?, args: OffloadArgs): NativeOffloadResult {
        if (path.isNullOrBlank()) return errEnvelope("INVALID_ARGS", "file rm <path>", args)
        val cmd = mutableListOf("rm")
        if (args.hasFlag("recursive", "r")) cmd.add("-rf") else cmd.add("-f")
        cmd.add(path)
        val r = AdbManager.runProcess(cmd.toTypedArray())
        return if (r.exitCode == 0) okEnvelope(JSONObject().put("removed", path), args)
        else errEnvelope("OPERATION_FAILED", failMessage(r), args)
    }

    private fun handleDevice(rest: List<String>, args: OffloadArgs): NativeOffloadResult {
        val sub = rest.firstOrNull() ?: return ok(DEVICE_HELP)
        return when (sub) {
            "info" -> deviceInfo(args)
            "battery" -> deviceBattery(args)
            "usage" -> deviceUsage(args)
            "help", "--help", "-h" -> ok(DEVICE_HELP)
            else -> NativeOffloadResult(2, "device: unknown subcommand '$sub'\n$DEVICE_HELP")
        }
    }

    private fun deviceInfo(args: OffloadArgs): NativeOffloadResult {
        val obj = JSONObject()
            .put("brand", android.os.Build.BRAND)
            .put("model", android.os.Build.MODEL)
            .put("manufacturer", android.os.Build.MANUFACTURER)
            .put("androidVersion", android.os.Build.VERSION.RELEASE)
            .put("sdkInt", android.os.Build.VERSION.SDK_INT)
            .put("buildId", android.os.Build.ID)
        return okEnvelope(obj, args)
    }

    private fun deviceBattery(args: OffloadArgs): NativeOffloadResult {
        val r = AdbManager.runProcess(arrayOf("dumpsys", "battery"), timeoutMs = 5_000)
        if (r.exitCode != 0) return errEnvelope("OPERATION_FAILED", failMessage(r), args)
        val obj = JSONObject()
        for (line in r.stdout.lineSequence()) {
            val t = line.trim()
            val colon = t.indexOf(':')
            if (colon <= 0) continue
            val k = t.substring(0, colon).trim()
            val v = t.substring(colon + 1).trim()
            obj.put(k.replace(' ', '_').lowercase(), v)
        }
        return okEnvelope(obj, args)
    }

    private fun deviceUsage(args: OffloadArgs): NativeOffloadResult {
        val pkg = args.get("package")
        val cmd = mutableListOf("dumpsys", "usagestats")
        val r = AdbManager.runProcess(cmd.toTypedArray(), timeoutMs = 10_000)
        if (r.exitCode != 0) return errEnvelope("OPERATION_FAILED", failMessage(r), args)
        val filtered = if (pkg != null) {
            r.stdout.lineSequence().filter { it.contains(pkg) }.joinToString("\n")
        } else {
            r.stdout
        }
        val top = args.getInt("top")
        val limited = if (top != null) filtered.lineSequence().take(top).joinToString("\n") else filtered
        return ok(limited + "\n")
    }

    private fun handleExec(rest: List<String>, args: OffloadArgs): NativeOffloadResult {
        if (rest.isEmpty() || rest.firstOrNull() in listOf("help", "--help", "-h")) return ok(EXEC_HELP)
        val cmd = rest.joinToString(" ")
        val timeout = args.getInt("timeout-ms")?.toLong() ?: 30_000L
        val r = AdbManager.runProcess(arrayOf("sh", "-c", cmd), timeoutMs = timeout)
        val data = JSONObject()
            .put("command", cmd)
            .put("exitCode", r.exitCode)
            .put("stdout", r.stdout)
            .put("stderr", r.stderr)
            .put("combined", r.combined)
        return if (r.exitCode == 0) {
            okEnvelope(data, args)
        } else {
            val obj = JSONObject().put("ok", false)
                .put("error", JSONObject()
                    .put("code", "OPERATION_FAILED")
                    .put("message", failMessage(r, "exec `$cmd`")))
                .put("data", data)
            val body = OffloadOutput.formatBody(obj.toString(2), args)
            NativeOffloadResult(r.exitCode, body + "\n")
        }
    }


    private data class PermInfo(val name: String, val granted: Boolean, val dangerous: Boolean)

    private fun parseDumpsysPermissions(s: String): List<PermInfo> {
        val out = mutableListOf<PermInfo>()
        val lines = s.lineSequence()
        var inSection = false
        var dangerous = false
        for (raw in lines) {
            val line = raw.trim()
            if (line.startsWith("requested permissions:")) { inSection = true; dangerous = false; continue }
            if (line.startsWith("install permissions:")) { inSection = true; dangerous = false; continue }
            if (line.startsWith("runtime permissions:")) { inSection = true; dangerous = true; continue }
            if (line.isEmpty()) { inSection = false; continue }
            if (!inSection) continue
            val colon = line.indexOf(':')
            val name = if (colon > 0) line.substring(0, colon) else line
            val granted = line.contains("granted=true")
            if (line.contains("granted=") || dangerous) {
                out.add(PermInfo(name.trim(), granted, dangerous))
            }
        }
        return out.distinctBy { it.name }
    }

    private fun parseDumpsysPackage(s: String, pkg: String): JSONObject {
        val obj = JSONObject().put("packageName", pkg)
        val regexes = mapOf(
            "versionName" to Regex("""versionName=([^\s]+)"""),
            "versionCode" to Regex("""versionCode=(\d+)"""),
            "targetSdk" to Regex("""targetSdk=(\d+)"""),
            "minSdk" to Regex("""minSdk=(\d+)"""),
            "firstInstallTime" to Regex("""firstInstallTime=([^\n]+)"""),
            "lastUpdateTime" to Regex("""lastUpdateTime=([^\n]+)"""),
            "installerPackageName" to Regex("""installerPackageName=([^\s]+)"""),
            "dataDir" to Regex("""dataDir=([^\s]+)"""),
            "codePath" to Regex("""codePath=([^\s]+)"""),
        )
        for ((k, r) in regexes) {
            r.find(s)?.groupValues?.get(1)?.let { obj.put(k, it) }
        }
        return obj
    }

    private fun parseNetstats(dump: String, uid: Int): Pair<Long, Long> {
        if (uid < 0) return 0L to 0L
        var rx = 0L; var tx = 0L
        val regex = Regex("""uid=$uid\D[^\n]*rb=(\d+)[^\n]*tb=(\d+)""")
        for (m in regex.findAll(dump)) {
            rx += m.groupValues[1].toLongOrNull() ?: 0L
            tx += m.groupValues[2].toLongOrNull() ?: 0L
        }
        return rx to tx
    }

    private fun extras(@Suppress("UNUSED_PARAMETER") args: OffloadArgs, prefix: String): List<Pair<String, String>> {
        val raw = args.get(prefix) ?: return emptyList()
        return raw.split(';').mapNotNull {
            val eq = it.indexOf('='); if (eq <= 0) null else it.substring(0, eq) to it.substring(eq + 1)
        }
    }

    private fun ok(body: String) = NativeOffloadResult(0, body)

    private fun okEnvelope(payload: Any, args: OffloadArgs): NativeOffloadResult {
        val obj = JSONObject().put("ok", true).put("data", payload)
        val body = OffloadOutput.formatBody(obj.toString(2), args)
        return NativeOffloadResult(0, body + "\n")
    }

    private fun failMessage(r: AdbManager.ProcessResult, context: String): String =
        r.combined.ifBlank { "$context failed (exitCode=${r.exitCode})" }

    private fun failMessage(r: AdbManager.ProcessResult): String =
        r.combined.ifBlank {
            when (r.exitCode) {
                124 -> "command timed out (exitCode=124); raise --timeout-ms or check the adb channel with `service ping`."
                143 -> "command was killed (SIGTERM/exitCode=143); privileged process destroyed mid-flight."
                else -> "command failed (exitCode=${r.exitCode})"
            }
        }

    private fun errEnvelope(code: String, message: String, args: OffloadArgs): NativeOffloadResult {
        val obj = JSONObject().put("ok", false).put(
            "error",
            JSONObject().put("code", code).put("message", message),
        )
        val body = OffloadOutput.formatBody(obj.toString(2), args)
        AppLogger.warning(TAG, "$code: $message")
        return NativeOffloadResult(1, body + "\n")
    }

    companion object {
        private const val TAG = "AdbOffload"

        private const val HELP = """android-adb-cli — privileged Android system control over the app's own ADB channel.

Usage:
  android-adb-cli <group> <subcommand> [flags]
  android-adb-cli exec <any shell command>      ← fallback passthrough

Fallback:
  exec         Run an arbitrary shell command with shell (uid 2000) privilege.
               Use this when no curated subcommand fits — `exec` accepts
               any `adb shell`-style invocation (pm, am, cmd, dumpsys,
               settings, wm, ime, appops, input, …) and returns
               {stdout, stderr, exitCode}. Curated groups below are
               convenience wrappers around `exec` that return structured
               JSON for common operations.

Groups:
  package      list / info / install / uninstall / enable / disable / clear / path
  permission   list / grant / revoke / appops
  activity     start / force-stop / kill / broadcast / top
  display      list / set / reset
  settings     get / set / delete / list
  user         list / create / remove / switch / start / stop
  network      restrict / allow / stats
  input        tap / swipe / key / text
  notification list / dismiss / channel
  file         ls / pull / push / rm
  device       info / battery / usage
  service      status / ping / connect / disconnect
  link         pair <port> <code> | grant-all [pkg] | status

Common flags:
  --format json|text|csv     output format (default text)
  --compact                  single-line JSON
  -q, --quiet                strip envelope (data only on success, error on failure)
  --user <id>                target user ID
  --help                     group / subcommand help

Run `android-adb-cli <group> --help` for group-specific flags.
"""

        private const val EXEC_HELP = """exec — raw shell passthrough (T341).

Usage:
  android-adb-cli exec <shell command...>     [--timeout-ms N]

Runs the joined argv through `adb shell`, i.e. with the `shell` user's
privileges — the same level Shizuku gets from ADB, without Shizuku. Returns {ok, data:{command, exitCode, stdout,
stderr, combined}}. On non-zero exit the stdout/stderr are still
included in `data` so callers can diagnose without re-running.

Examples:
  android-adb-cli exec pm list packages -f
  android-adb-cli exec dumpsys battery
  android-adb-cli exec "settings get global airplane_mode_on"
  android-adb-cli exec "logcat -d -t 200 | grep MyTag"

Notes:
  - Caller owns quoting/escaping. Metacharacters (; | > backticks) work.
  - Default timeout 30s; override via --timeout-ms.
  - Prefer curated subcommands when they exist — they emit structured JSON.
"""

        private const val LINK_HELP = """link — pairing and one-shot permission grant.

Usage:
  android-adb-cli link pair <code>               Pair; ports are found over mDNS
  android-adb-cli link pair <pair-port> <code>   Pair when discovery cannot see it
  android-adb-cli link fixed <host:port>         Pin a fixed host and connect
  android-adb-cli link discover                  Read both ports over mDNS
  android-adb-cli link connect [port|host:port]  Connect to the debugging port
  android-adb-cli link grant-all [package]       Grant everything grantable
  android-adb-cli link status                    Channel state

The adb client is bundled in the app - nothing to install. Get the code from
Settings → Developer options → Wireless debugging → Pair device with pairing code.
The ports can also be read with `link discover` (mDNS, no typing).
"""

        private const val SERVICE_HELP = """service — ADB channel status.

Usage:
  android-adb-cli service status          State + adb version + serial
  android-adb-cli service ping            Quick connection check
  android-adb-cli service connect <port>  Connect to the wireless-debugging port
  android-adb-cli service disconnect      Drop the connection
"""

        private const val PACKAGE_HELP = """package — installed-app management.

Usage:
  android-adb-cli package list [--system|-3|--disabled] [--filter X]
  android-adb-cli package info <pkg>
  android-adb-cli package install <apkPath> [--grant-permissions] [--downgrade]
  android-adb-cli package uninstall <pkg> [--keep-data]
  android-adb-cli package enable <pkg>
  android-adb-cli package disable <pkg>
  android-adb-cli package clear <pkg> [--cache-only]
  android-adb-cli package path <pkg>
"""

        private const val PERMISSION_HELP = """permission — runtime + AppOps permissions.

Usage:
  android-adb-cli permission list <pkg> [--granted|--denied|--dangerous]
  android-adb-cli permission grant <pkg> <permission>
  android-adb-cli permission revoke <pkg> <permission>
  android-adb-cli permission appops <pkg> <op> <allow|deny|ignore|default>
"""

        private const val ACTIVITY_HELP = """activity — Activity / process management.

Usage:
  android-adb-cli activity start [-p pkg] [-c component] [-a action] [-d uri]
                               [--extra-string k=v;k=v] [--extra-int k=v]
  android-adb-cli activity force-stop <pkg>
  android-adb-cli activity kill <pkg>
  android-adb-cli activity broadcast <action> [--package pkg]
  android-adb-cli activity top
"""

        private const val DISPLAY_HELP = """display — display & resolution.

Usage:
  android-adb-cli display list
  android-adb-cli display set [--width N] [--height N] [--density DPI]
  android-adb-cli display reset
"""

        private const val SETTINGS_HELP = """settings — system Settings DB.

Usage:
  android-adb-cli settings get <global|secure|system> <key>
  android-adb-cli settings set <ns> <key> <value>
  android-adb-cli settings delete <ns> <key>
  android-adb-cli settings list <ns> [--filter X]
"""

        private const val USER_HELP = """user — multi-user management.

Usage:
  android-adb-cli user list
  android-adb-cli user create <name> [--managed-profile|--guest]
  android-adb-cli user remove <userId>
  android-adb-cli user switch <userId>
  android-adb-cli user start <userId>
  android-adb-cli user stop <userId>
"""

        private const val NETWORK_HELP = """network — net policy & stats.

Usage:
  android-adb-cli network restrict <pkg> [--background|--wifi|--data|--all]
  android-adb-cli network allow <pkg> [--background|--wifi|--data|--all]
  android-adb-cli network stats <pkg>
"""

        private const val INPUT_HELP = """input — input simulation.

Usage:
  android-adb-cli input tap <x> <y>
  android-adb-cli input swipe <x1> <y1> <x2> <y2> [--duration MS]
  android-adb-cli input key <KEYCODE> [--long-press]
  android-adb-cli input text <text>
"""

        private const val NOTIFICATION_HELP = """notification — system notifications.

Usage:
  android-adb-cli notification list [--package pkg]
  android-adb-cli notification dismiss [--all|--package pkg|--id N]
  android-adb-cli notification channel list <pkg>
  android-adb-cli notification channel set <pkg> <channelId>
                                         [--block|--unblock|--importance N]
"""

        private const val FILE_HELP = """file — privileged file access.

Usage:
  android-adb-cli file ls <path> [-l] [-r]
  android-adb-cli file pull <remote> <local>
  android-adb-cli file push <local> <remote>
  android-adb-cli file rm <path> [-r]
"""

        private const val DEVICE_HELP = """device — device state.

Usage:
  android-adb-cli device info
  android-adb-cli device battery
  android-adb-cli device usage [--package pkg] [--top N]
"""
    }
}
