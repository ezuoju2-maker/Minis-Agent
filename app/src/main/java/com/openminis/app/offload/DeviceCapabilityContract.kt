package com.openminis.app.offload

/**
 * Machine-readable capability contract for the device-control surface.
 *
 * `docs/permissions.md` is a Manifest *budget*: every `uses-permission` needs a
 * row, and `PermissionSurfaceTest` fails the build when one is added without
 * justification. That is a good control over what the app can ask Android for,
 * but it says nothing about what an agent is allowed to *do* with those
 * permissions. Prose cannot be consumed by a gate, cannot be asserted in CI,
 * and rots quietly. Boards 05 and 06 established the three-state vocabulary
 * for the PRoot runtime and the browser; this object applies it to the device.
 *
 * The gaps below are not hypothetical. A repository-wide scan confirms the app
 * has **no** `filterTouchesWhenObscured` / `setHideOverlayWindows` /
 * `HIDE_OVERLAY_WINDOWS` (OWASP MASTG-TEST-0340 overlay / tapjacking checks),
 * **no** `ClipDescription.EXTRA_IS_SENSITIVE` / `IS_SENSITIVE` (the Android
 * Developers' flag that obscures clipboard previews for 2FA data), **no**
 * `IntentSanitizer` and **no** `FLAG_SECURE`. `OffloadGate` is called inside
 * only 7 of 21 registered handlers. `DebugMethodRegistry` exposes a DEBUG RPC
 * that invokes offload handlers directly, "bypassing the agent loop".
 *
 * The literature sharpens why those matter: an AccessibilityService is a
 * system-wide capability that dissolves the app sandbox, can read OTP fields
 * and inject clicks; a 2025 phone assistant with `INJECT_EVENTS` read a bank
 * balance without user intervention and withdrew financial-app operation five
 * days after launch. CSA's 2026 computer-use note recommends explicit trust
 * boundaries between privilege levels and behavioural instrumentation of the
 * action sequence, because CUA collapses the data/instruction boundary at the
 * visual layer and prompt engineering cannot fix that structurally.
 *
 * This object does not claim to have solved any of them. It declares them,
 * derives the compensating gates from the missing set alone, and emits one
 * bounded NDJSON line with `security_boundary: false`.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object DeviceCapabilityContract {

    const val TAG = "device-capability"
    const val POLICY_VERSION = "board07-1"

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        MANIFEST_PERMISSION_BUDGET,
        PER_TOOL_PERMISSION_LEVEL,
        UNIFIED_DISPATCH_GATE,
        ACTION_LEVEL_CLASSIFICATION,
        INTENT_SCHEME_ALLOWLIST,
        TAINT_AWARE_DEVICE_GATE,
        UNTRUSTED_CONTENT_BOUNDARY,
        OFFLOAD_GATE_COVERAGE,
        HITL_APPROVAL_CHANNEL,
        CLIPBOARD_SENSITIVE_FLAG,
        OVERLAY_TAPJACKING_PROTECTION,
        INTENT_EXPLICIT_COMPONENT,
        A11Y_KERNEL_ISOLATION,
        STRUCTURED_CONFIRMATION_PREVIEW,
        ACTION_LIMITS_AND_ROLLBACK,
        CROSS_SURFACE_IFC,
        DEVICE_RECEIPT_EXTERNAL_ANCHOR,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.MANIFEST_PERMISSION_BUDGET, Status.PROVIDED,
            "docs/permissions.md rows + PermissionSurfaceTest count cap (<= 29)"),
        GapFact(Gap.PER_TOOL_PERMISSION_LEVEL, Status.PROVIDED,
            "OffloadPermissionManager: BYPASS / ASK_ONCE / NOT_ALLOWED, per-session grants"),
        GapFact(Gap.UNIFIED_DISPATCH_GATE, Status.PROVIDED,
            "board 07: DeviceActionPolicy.decide at NativeOffloadServer.handleClient, the single dispatch point for all 21 commands"),
        GapFact(Gap.ACTION_LEVEL_CLASSIFICATION, Status.PROVIDED,
            "board 07: explicit 21-command table with subcommand overrides and fail-closed unregistered commands"),
        GapFact(Gap.INTENT_SCHEME_ALLOWLIST, Status.PROVIDED,
            "board 07: DeviceIntentPolicy on the CLI side; BrowserExternalSchemeHandler on the WebView side"),
        GapFact(Gap.TAINT_AWARE_DEVICE_GATE, Status.PROVIDED,
            "board 07: a tainted run cannot read private data, reach privileged actions, dial, send or delete"),
        GapFact(Gap.UNTRUSTED_CONTENT_BOUNDARY, Status.PROVIDED,
            "ToolResultWrap.part + UntrustedContent.wrap, one boundary where tool output becomes model context"),

        GapFact(Gap.OFFLOAD_GATE_COVERAGE, Status.PARTIAL,
            "OffloadGate.enforce/allow is called inside 7 of 21 registered handlers",
            residual = "14 commands (android-open, android-notification, android-alarm, minis-config, minis-scheduled, ...) have no handler-level gate",
            mitigation = "the unified dispatch gate covers all 21; handler-level gates remain additive defence in depth"),
        GapFact(Gap.HITL_APPROVAL_CHANNEL, Status.PARTIAL,
            "ApprovalCoordinator exists for shell commands (CommandRisk + ApprovalMode)",
            residual = "it is wired in ChatViewModel for shell_execute, not for offload device actions; the socket handler has no UI confirmation channel",
            mitigation = "CONFIRM verdicts are currently fail-closed DENY; a structured device confirmation UI is still needed"),

        GapFact(Gap.CLIPBOARD_SENSITIVE_FLAG, Status.ABSENT,
            "0 occurrences of EXTRA_IS_SENSITIVE / IS_SENSITIVE in app/src/main/java",
            residual = "clipboard content copied by android-clipboard set is shown in plaintext in the keyboard preview and is readable by background actors on old Android",
            mitigation = "board 07 taint gate + foreground check in ClipboardOffloadHandler; the flag itself is not set"),
        GapFact(Gap.OVERLAY_TAPJACKING_PROTECTION, Status.ABSENT,
            "0 occurrences of filterTouchesWhenObscured / setHideOverlayWindows / HIDE_OVERLAY_WINDOWS / FLAG_SECURE",
            residual = "the app itself draws a SYSTEM_ALERT_WINDOW overlay; no obscuration check on sensitive interactions, and no FLAG_SECURE on credential screens",
            mitigation = "AgentForegroundService / ToolOverlayController timeouts and linger guards; no tapjacking protection"),
        GapFact(Gap.INTENT_EXPLICIT_COMPONENT, Status.ABSENT,
            "0 occurrences of IntentSanitizer; OpenOffloadHandler uses implicit ACTION_VIEW; 34 FLAG_GRANT_READ_URI_PERMISSION sites elsewhere",
            residual = "an implicit Intent can be intercepted, and URI permission grants can be forwarded to an unintended recipient",
            mitigation = "board 07 blocks intent:/android-app:/file:/content: and unknown schemes before startActivity; no explicit component pinning yet"),
        GapFact(Gap.A11Y_KERNEL_ISOLATION, Status.ABSENT,
            "BIND_ACCESSIBILITY_SERVICE + MinisNotificationListenerService are process-wide capabilities",
            residual = "an enabled AccessibilityService reads any app's screen (including OTP fields) and injects clicks; NotificationListenerService can see verification codes; app sandbox isolation does not apply",
            mitigation = "a11y_cli / shizuku_cli default to NOT_ALLOWED; board 07 denies all privileged and private-read actions in a tainted run"),
        GapFact(Gap.STRUCTURED_CONFIRMATION_PREVIEW, Status.ABSENT,
            "no per-item preview, human restatement, 4-eyes or per-action approval for device writes",
            residual = "a CONFIRM verdict cannot be surfaced to a human with the exact recipient, amount or file; it is refused instead",
            mitigation = "fail-closed DENY + the shell-side ApprovalCoordinator as a design reference"),
        GapFact(Gap.ACTION_LIMITS_AND_ROLLBACK, Status.ABSENT,
            "no recipient allowlist, per-action quota, dry-run, soft-delete or delayed-send window for device actions",
            residual = "even a human approval could not be bounded by a hard limit",
            mitigation = "CommandRiskPolicy provides dry-run recognition for shell commands only"),
        GapFact(Gap.CROSS_SURFACE_IFC, Status.ABSENT,
            "no information-flow control between browser, shell and device surfaces",
            residual = "a compromised page can still influence a later tool call on another surface through content the model was legitimately allowed to read",
            mitigation = "DataFlowGuard marker correlation + BrowserOriginSet + DeviceActionPolicy; none is an IFC boundary"),
        GapFact(Gap.DEVICE_RECEIPT_EXTERNAL_ANCHOR, Status.ABSENT,
            "device-action / device-intent / device-capability lines go to android.util.Log / AppLogger",
            residual = "records are evidence in a run report, not tamper-evident credentials; no real-device validation of the gate has been performed",
            mitigation = "board 04 audit-chain exists but does not cover these records; on-device validation belongs to the final CI pass"),
    )

    val BY_GAP: Map<Gap, GapFact> = GAPS.associateBy { it.gap }

    fun status(g: Gap): Status = BY_GAP.getValue(g).status

    fun absent(): List<Gap> = GAPS.filter { it.status == Status.ABSENT }.map { it.gap }

    fun counts(): Triple<Int, Int, Int> = Triple(
        GAPS.count { it.status == Status.PROVIDED },
        GAPS.count { it.status == Status.PARTIAL },
        GAPS.count { it.status == Status.ABSENT },
    )

    /** Compensating controls derived from what is NOT fully provided. */
    fun requiredGates(): List<String> {
        val gates = LinkedHashSet<String>()
        gates += "manifest_permission_budget"
        gates += "offload_permission_manager"
        if (status(Gap.OFFLOAD_GATE_COVERAGE) != Status.PROVIDED) gates += "unified_dispatch_gate"
        if (status(Gap.CROSS_SURFACE_IFC) == Status.ABSENT) {
            gates += "data_flow_guard"
            gates += "external_content_boundary"
        }
        if (status(Gap.A11Y_KERNEL_ISOLATION) == Status.ABSENT ||
            status(Gap.CLIPBOARD_SENSITIVE_FLAG) == Status.ABSENT ||
            status(Gap.INTENT_EXPLICIT_COMPONENT) == Status.ABSENT) {
            gates += "device_action_gate"
            gates += "device_intent_policy"
            gates += "taint_ledger"
        }
        if (status(Gap.HITL_APPROVAL_CHANNEL) != Status.PROVIDED) gates += "fail_closed_confirm"
        if (status(Gap.STRUCTURED_CONFIRMATION_PREVIEW) == Status.ABSENT) gates += "confirmation_ui_gap"
        if (status(Gap.ACTION_LIMITS_AND_ROLLBACK) == Status.ABSENT) gates += "action_limits_gap"
        if (status(Gap.OVERLAY_TAPJACKING_PROTECTION) == Status.ABSENT) gates += "overlay_gap"
        if (status(Gap.DEVICE_RECEIPT_EXTERNAL_ANCHOR) == Status.ABSENT) {
            gates += "audit_chain_gap"
            gates += "real_device_validation_gap"
        }
        gates += "outbound_fetch_audit"
        return gates.toList()
    }

    /** One bounded NDJSON line per device task. No URL, argv value or page body. */
    fun line(): String = buildString(520) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        val commands = DeviceActionPolicy.COMMANDS.values
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"registered_commands\":").append(DeviceActionPolicy.REGISTERED_NAMES.size)
        append(",\"classified_commands\":").append(commands.size)
        append(",\"unmapped\":").append(DeviceActionPolicy.unmapped().size)
        append(",\"gated_handlers\":").append(commands.count { it.gatePresent })
        append(",\"ungated_handlers\":").append(commands.count { !it.gatePresent })
        append(",\"capabilities\":").append(GAPS.size)
        append(",\"provided\":").append(provided)
        append(",\"partial\":").append(partial)
        append(",\"absent\":").append(absent)
        append(",\"absent_names\":\"")
            .append(esc(absent().joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"required_gates\":").append(gates.size)
        append(",\"gates\":\"").append(esc(gates.joinToString(","))).append('"')
        append(",\"security_boundary\":false")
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
