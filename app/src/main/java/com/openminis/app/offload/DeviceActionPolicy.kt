package com.openminis.app.offload

/**
 * Deterministic, action-level gate for the 21 device offload commands.
 *
 * What existed before this board: `OffloadPermissionManager` grants a *tool*
 * a level (BYPASS / ASK_ONCE / NOT_ALLOWED), and `OffloadGate` is called inside
 * 7 of the 21 handlers. That leaves 14 commands with no gate at all, and the
 * 7 that do have one treat `android-calendar list` and
 * `android-calendar delete` as the same decision. `getLevel()` also returns
 * BYPASS for an unregistered tool name. So the unit of authorisation was the
 * CLI binary, not the action.
 *
 * That granularity is exactly what the device-agent literature says is unsafe.
 * An AccessibilityService is a system-wide capability: once enabled it can read
 * any app's screen (including OTP fields), observe text changes, and inject
 * clicks; a 2025 phone assistant with `INJECT_EVENTS` read a bank balance
 * without any user intervention and withdrew financial-app operation five
 * days after launch. Industry guidance therefore puts the gate in the
 * **executor**, not in the model's token stream: a model that says "I'll pause
 * and check first" cannot be trusted to stop, and if the real click / Intent /
 * write is reachable from a retry, a fallback or a DEBUG RPC, a gate at any
 * other layer is decorative. Cambridge/ETH's CaMeLs planner-executor split
 * makes the same point structurally: a privileged planner must never consume
 * untrusted environmental content, and the quarantined perception module
 * cannot issue privileged actions.
 *
 * This object is the additive executor-side check:
 *  - an explicit table classifies every registered command and its subcommand
 *    as READ / PRIVATE_READ / SIDE_EFFECT / IRREVERSIBLE / EXTERNAL /
 *    PRIVILEGED. An unregistered command is DENY, not BYPASS.
 *  - a tainted run may not read private data (clipboard, notifications,
 *    contacts, location, photos, sessions), may not reach a privileged A11y /
 *    Shizuku action, and may not dial, send or delete. That is the "OTP can be
 *    captured before the user sees it" scenario turned into a rule.
 *  - irreversible writes and outbound communications always require an
 *    explicit human confirmation, clean run or not — the one-minute-undo test.
 *  - three consecutive refusals hand control back to the user.
 *
 * It is deliberately ADDITIVE: a verdict of ALLOW only permits the call to
 * continue to the handler, where the existing `OffloadGate` still applies its
 * own NOT_ALLOWED / ASK_ONCE decision. This object can only make the system
 * stricter, never wider; it does not replace or weaken user-level permission
 * settings. `BrowserUseOffloadHandler` is classified READ because board 06
 * already gates that surface in `BrowserTabPool.execute`.
 *
 * Pure JVM: no Android, no org.json, no network. All state is synchronised and
 * bounded. Every audit line carries only the command name, class and rule id —
 * never the argv values (a phone number, contact name, clipboard text or URL).
 */
object DeviceActionPolicy {

    const val TAG = "device-action"
    const val POLICY_VERSION = "board07-1"
    const val HANDOFF_AFTER_REFUSALS = 3

    enum class Class {
        READ,
        /** Reads personal data: clipboard, notifications, contacts, location, photos, sessions. */
        PRIVATE_READ,
        SIDE_EFFECT,
        IRREVERSIBLE,
        EXTERNAL,
        PRIVILEGED,
        UNREGISTERED,
    }

    enum class Action { ALLOW, CONFIRM, DENY }

    data class Verdict(
        val action: Action,
        val rule: String,
        val cls: Class,
        val command: String,
        val subcommand: String?,
        val tainted: Boolean,
        val handoffRequired: Boolean,
        val userConfirmed: Boolean,
        val reason: String = "",
    ) {
        val allowed: Boolean get() = action == Action.ALLOW
        val refused: Boolean get() = action != Action.ALLOW
    }

    data class DeviceCommand(
        val name: String,
        val risk: Class,
        val readSubcommands: Set<String> = emptySet(),
        val irreversibleSubcommands: Set<String> = emptySet(),
        /** Whether the handler already calls OffloadGate.enforce/allow. */
        val gatePresent: Boolean,
        val permission: String,
        val note: String,
    )

    /** Exact mirror of `NativeOffloadServer.register(...)` calls in MinisApp. */
    val REGISTERED_NAMES: Set<String> = setOf(
        "android-alarm", "android-calendar", "android-clipboard", "android-contacts",
        "android-device", "android-location", "android-notification", "android-open",
        "android-photos", "android-player", "android-speak", "android-speech",
        "android-weather", "android-a11y-cli", "minis-model-use", "minis-config",
        "minis-browser-use", "minis-sessions-cli", "minis-scheduled",
        "android-shizuku-cli", "minis-debug",
    )

    /** Fail-closed verbs: any subcommand matching is irreversible, even if new. */
    val IRREVERSIBLE_VERBS: Set<String> = setOf(
        "delete", "clear", "rm", "remove", "disable", "force-stop", "wipe",
        "uninstall", "revoke", "truncate", "reset",
    )

    val COMMANDS: Map<String, DeviceCommand> = listOf(
        DeviceCommand("android-alarm", Class.SIDE_EFFECT,
            readSubcommands = setOf("open", "list"), gatePresent = false,
            permission = "SET_ALARM", note = "creates alarms/timers in the Clock app"),
        DeviceCommand("android-calendar", Class.PRIVATE_READ,
            readSubcommands = setOf("list", "calendars", "freebusy"),
            irreversibleSubcommands = setOf("delete"), gatePresent = true,
            permission = "READ_CALENDAR, WRITE_CALENDAR", note = "read/write device calendars"),
        DeviceCommand("android-clipboard", Class.PRIVATE_READ,
            readSubcommands = setOf("get", "status"),
            irreversibleSubcommands = setOf("clear"), gatePresent = true,
            permission = "(ClipboardManager)", note = "reads/writes the system clipboard; 2FA exposure"),
        DeviceCommand("android-contacts", Class.PRIVATE_READ,
            readSubcommands = setOf("list", "search", "get"),
            irreversibleSubcommands = setOf("delete"), gatePresent = true,
            permission = "READ_CONTACTS, WRITE_CONTACTS", note = "read/delete contacts"),
        DeviceCommand("android-device", Class.PRIVATE_READ,
            readSubcommands = setOf("info", "battery", "storage", "all"), gatePresent = false,
            permission = "(none)", note = "device identity and storage stats"),
        DeviceCommand("android-location", Class.PRIVATE_READ,
            readSubcommands = setOf("current", "forward", "geocode"), gatePresent = true,
            permission = "ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION", note = "device location"),
        DeviceCommand("android-notification", Class.PRIVATE_READ,
            readSubcommands = setOf("list", "pending", "settings"),
            irreversibleSubcommands = setOf("clear"), gatePresent = false,
            permission = "POST_NOTIFICATIONS", note = "posts and lists notifications (OTP surface)"),
        DeviceCommand("android-open", Class.EXTERNAL, gatePresent = false,
            permission = "(Intent)", note = "starts an Activity from an arbitrary URI"),
        DeviceCommand("android-photos", Class.PRIVATE_READ,
            readSubcommands = setOf("list", "albums", "album", "stats", "near", "favorite",
                "gif", "heic", "jpeg", "png", "webp", "mov", "mp4", "m4v", "mkv", "webm"),
            irreversibleSubcommands = setOf("delete"), gatePresent = true,
            permission = "READ_MEDIA_IMAGES", note = "media library read/write"),
        DeviceCommand("android-player", Class.SIDE_EFFECT,
            readSubcommands = setOf("status", "list"), gatePresent = false,
            permission = "(none)", note = "media playback control"),
        DeviceCommand("android-speak", Class.SIDE_EFFECT,
            readSubcommands = setOf("voices"), gatePresent = false,
            permission = "(none)", note = "text-to-speech"),
        DeviceCommand("android-speech", Class.PRIVATE_READ,
            readSubcommands = setOf("listen", "languages", "status"), gatePresent = false,
            permission = "RECORD_AUDIO", note = "microphone transcription"),
        DeviceCommand("android-weather", Class.READ,
            readSubcommands = setOf("current", "daily", "hourly", "alerts", "report"),
            gatePresent = false, permission = "INTERNET", note = "network weather lookup"),
        DeviceCommand("android-a11y-cli", Class.PRIVILEGED, gatePresent = true,
            permission = "BIND_ACCESSIBILITY_SERVICE",
            note = "reads any screen and injects clicks; default NOT_ALLOWED"),
        DeviceCommand("minis-model-use", Class.READ,
            readSubcommands = setOf("list", "run", "chat", "search"), gatePresent = false,
            permission = "(none)", note = "model subcall; egress governed by boards 04/05"),
        DeviceCommand("minis-config", Class.SIDE_EFFECT,
            readSubcommands = setOf("get", "list-topics", "audit-get", "audit-list", "topic-help"),
            gatePresent = false, permission = "(none)", note = "app configuration read/write"),
        DeviceCommand("minis-browser-use", Class.READ, gatePresent = false,
            permission = "(none)", note = "board 06 gates this in BrowserTabPool.execute"),
        DeviceCommand("minis-sessions-cli", Class.PRIVATE_READ,
            readSubcommands = setOf("list", "groups", "messages", "search", "status"),
            gatePresent = false, permission = "(none)", note = "reads chat history"),
        DeviceCommand("minis-scheduled", Class.SIDE_EFFECT,
            readSubcommands = setOf("list", "follow"),
            irreversibleSubcommands = setOf("rm", "disable"), gatePresent = false,
            permission = "SCHEDULE_EXACT_ALARM", note = "creates/removes scheduled runs"),
        DeviceCommand("android-shizuku-cli", Class.PRIVILEGED, gatePresent = true,
            permission = "moe.shizuku.manager.permission.API_V23",
            note = "privileged shell/appops; default NOT_ALLOWED"),
        DeviceCommand("minis-debug", Class.PRIVILEGED, gatePresent = false,
            permission = "(DEV only)", note = "BuildConfig.DEV_TOOLS debug RPC"),
    ).associateBy { it.name }

    fun unmapped(): List<String> = (REGISTERED_NAMES - COMMANDS.keys).toList() +
        (COMMANDS.keys - REGISTERED_NAMES).toList()

    fun classOf(name: String): Class = COMMANDS[name]?.risk ?: Class.UNREGISTERED

    fun classify(command: String, subcommand: String?): Class {
        val spec = COMMANDS[command] ?: return Class.UNREGISTERED
        if (command == "android-open") return Class.EXTERNAL
        // Already gates this surface at BrowserTabPool.execute; the
        // device gate must not double-refuse it with an unknown-subcommand class.
        if (command == "minis-browser-use") return Class.READ
        val sub = subcommand?.trim()?.lowercase().orEmpty()
        if (spec.risk == Class.PRIVILEGED) return Class.PRIVILEGED
        if (sub.isNotEmpty() && (sub in spec.irreversibleSubcommands || sub in IRREVERSIBLE_VERBS)) {
            return Class.IRREVERSIBLE
        }
        if (sub.isNotEmpty() && sub in spec.readSubcommands) {
            return if (spec.risk == Class.PRIVATE_READ) Class.PRIVATE_READ else Class.READ
        }
        if (sub.isEmpty() || sub.startsWith("-")) return spec.risk
        // Unknown subcommand: a new verb must not inherit a read-only class.
        return when (spec.risk) {
            Class.READ, Class.PRIVATE_READ -> Class.SIDE_EFFECT
            else -> spec.risk
        }
    }

    /**
     * The single pre-execution decision. `intent` is supplied for `android-open`
     * so the two policies compose without either one importing Android classes.
     * `tainted` comes from the run's taint ledger; `handoffRequired` from this
     * object's own refusal counter; `userConfirmed` from an explicit human
     * confirmation, never from page content.
     */
    fun decide(
        command: String,
        subcommand: String? = null,
        intent: DeviceIntentPolicy.Verdict? = null,
        tainted: Boolean = false,
        handoffRequired: Boolean = false,
        userConfirmed: Boolean = false,
    ): Verdict {
        val cls = classify(command, subcommand)
        fun v(action: Action, rule: String, reason: String = "", clsOverride: Class = cls) = Verdict(
            action, rule, clsOverride, command, subcommand, tainted, handoffRequired, userConfirmed, reason,
        )
        if (cls == Class.UNREGISTERED) {
            return v(Action.DENY, "unregistered-command",
                "the command is not in the explicit device capability table")
        }
        if (handoffRequired && cls != Class.READ) {
            return v(Action.DENY, "handoff-active",
                "control has been handed back to the user after repeated refusals")
        }
        if (command == "android-open") {
            // No intent verdict means the caller did not evaluate the URI: fail closed.
            val route = intent?.route ?: DeviceIntentPolicy.Route.BLOCK
            return when {
                tainted -> v(Action.DENY, "tainted-external-navigation",
                    "page content cannot direct the device to dial, send or open an external scheme",
                    Class.EXTERNAL)
                route == DeviceIntentPolicy.Route.BLOCK -> v(Action.DENY, "intent-scheme-blocked",
                    intent?.reason ?: "URI scheme refused", Class.EXTERNAL)
                route == DeviceIntentPolicy.Route.EXTERNAL_COMMUNICATION && !userConfirmed ->
                    v(Action.CONFIRM, "external-communication",
                        "dialling, SMS, email or IM needs an explicit human confirmation", Class.EXTERNAL)
                route == DeviceIntentPolicy.Route.EXTERNAL_COMMUNICATION && userConfirmed ->
                    v(Action.ALLOW, "user-confirmed-external", clsOverride = Class.EXTERNAL)
                else -> v(Action.ALLOW, "intent-allowlisted", clsOverride = Class.EXTERNAL)
            }
        }
        if (cls == Class.PRIVILEGED && tainted) {
            return v(Action.DENY, "tainted-privileged-action",
                "page content cannot authorise an AccessibilityService or Shizuku action")
        }
        if (cls == Class.PRIVATE_READ && tainted) {
            return v(Action.DENY, "tainted-private-read",
                "page content cannot make the agent read clipboard, notifications, contacts, location, photos or sessions")
        }
        if (cls == Class.IRREVERSIBLE && tainted) {
            return v(Action.DENY, "tainted-irreversible-write",
                "page content cannot authorise a delete, clear or disable")
        }
        if (cls == Class.IRREVERSIBLE && !userConfirmed) {
            return v(Action.CONFIRM, "irreversible-write",
                "a delete / clear / disable cannot be undone in one minute")
        }
        if (cls == Class.SIDE_EFFECT && tainted && !userConfirmed) {
            return v(Action.CONFIRM, "tainted-side-effect",
                "page content cannot authorise a device write without a human confirmation")
        }
        if (userConfirmed) {
            return v(Action.ALLOW, "user-confirmed-action")
        }
        return v(Action.ALLOW, "allow")
    }

    // ---- run-scoped handoff state -------------------------------------------

    private val lock = Any()
    private var refusals = 0
    private var handoff = false
    private var seq = 0L

    /**
     * A new user request starts a fresh handoff window. The device authorisation
     * comes from the fact that the user spoke, not from parsing destinations out
     * of their text (that is `BrowserOriginSet` / `DataFlowGuard`'s job).
     */
    @Suppress("UNUSED_PARAMETER")
    fun beginUserTurn(userText: String = "") = synchronized(lock) {
        refusals = 0
        handoff = false
    }

    fun noteRefusal(): Boolean = synchronized(lock) {
        refusals += 1
        if (refusals >= HANDOFF_AFTER_REFUSALS) handoff = true
        handoff
    }

    fun noteAllow() = synchronized(lock) { refusals = 0 }

    fun handoffRequired(): Boolean = synchronized(lock) { handoff }

    fun snapshot(): String = synchronized(lock) {
        "{\"refusals\":$refusals,\"handoff\":$handoff,\"registered\":${REGISTERED_NAMES.size}}"
    }

    fun reset() = beginUserTurn("")

    /** One redacted NDJSON line. Never writes the argv values. */
    fun line(v: Verdict): String = synchronized(lock) {
        buildString(280) {
            append("{\"seq\":").append(++seq)
            append(",\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"command\":\"").append(esc(v.command.take(48))).append('"')
            append(",\"class\":\"").append(v.cls.name.lowercase()).append('"')
            append(",\"decision\":\"").append(v.action.name.lowercase()).append('"')
            append(",\"rule\":\"").append(esc(v.rule)).append('"')
            append(",\"tainted\":").append(v.tainted)
            append(",\"handoff\":").append(v.handoffRequired)
            append(",\"user_confirmed\":").append(v.userConfirmed)
            append(",\"security_boundary\":false")
            append('}')
        }
    }

    fun audit(): String = buildString(220) {
        append("{\"commands\":").append(REGISTERED_NAMES.size)
        append(",\"classified\":").append(COMMANDS.size)
        append(",\"unmapped\":").append(unmapped().size)
        append(",\"gated_handlers\":").append(COMMANDS.values.count { it.gatePresent })
        append(",\"ungated_handlers\":").append(COMMANDS.values.count { !it.gatePresent })
        append(",\"irreversible_verbs\":").append(IRREVERSIBLE_VERBS.size)
        for (c in DeviceActionPolicy.Class.values()) {
            append(",\"").append(c.name.lowercase()).append("\":")
            append(COMMANDS.values.count { it.risk == c })
        }
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
