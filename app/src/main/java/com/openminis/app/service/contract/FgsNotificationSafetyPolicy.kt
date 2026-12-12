package com.openminis.app.service.contract

/**
 * Board 17 P0-2: one decision layer for notification privacy / hygiene.
 *
 * The shipped `NotificationCapabilityGuard.inspect()` already computes
 * `Risk{READY,DEGRADED,BLOCKED,UNKNOWN}` and `postable`, but the eight
 * notifiers each apply their own `areNotificationsEnabled()` branch. This
 * object gathers the rules into a testable truth table; it is NOT installed
 * into any notifier (`installed_in_notifiers=false`).
 *
 * No task label, prompt, token, session id or content text enters a line.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object FgsNotificationSafetyPolicy {

    const val TAG = "fgs-notification-safety-policy"
    const val POLICY_VERSION = "board17-2"
    const val NOTIFIER_COUNT = 8
    const val TABLE_SIZE = 32
    const val TRUTH_CASES = 4

    /** Channel ids registered in the app (see NotificationChannelRegistry). */
    val CHANNEL_IDS: Set<String> = setOf(
        "agent_session", "agent_session_progress", "data_sync",
        "scheduled_task", "user_ask", "diagnostics", "download", "general",
    )

    enum class Action { POST, POST_PRIVATE_ONLY, SKIP_DEGRADED, SKIP_BLOCKED }

    data class Decision(
        val risk: NotificationCapabilityGuard.Risk,
        val action: Action,
        val channelId: String,
        val visibility: String,
        val ongoing: Boolean,
        val containsUserContentInLine: Boolean,
        val reason: String,
    ) {
        val post: Boolean get() = action == Action.POST || action == Action.POST_PRIVATE_ONLY
    }

    data class TableReport(
        val notifiers: Int,
        val riskStates: Int,
        val cases: Int,
        val leaks: Int,
        val unknownChannels: Int,
    ) {
        val clean: Boolean get() = cases == notifiers * riskStates && leaks == 0
    }

    fun postDecision(
        capability: NotificationCapabilityGuard.Risk,
        channelId: String,
        containsUserContent: Boolean,
        isFgs: Boolean,
    ): Decision {
        val known = channelId in CHANNEL_IDS
        val action = when {
            capability == NotificationCapabilityGuard.Risk.BLOCKED -> Action.SKIP_BLOCKED
            !known -> Action.SKIP_DEGRADED
            capability == NotificationCapabilityGuard.Risk.DEGRADED && containsUserContent ->
                Action.POST_PRIVATE_ONLY
            capability == NotificationCapabilityGuard.Risk.UNKNOWN -> Action.SKIP_DEGRADED
            else -> Action.POST
        }
        val visibility = if (action == Action.POST_PRIVATE_ONLY || containsUserContent)
            "private" else "public"
        val reason = when (action) {
            Action.POST -> "permissions-and-channel-allow-posting"
            Action.POST_PRIVATE_ONLY -> "degraded-post-placeholder-only"
            Action.SKIP_DEGRADED -> if (!known) "unknown-channel" else "insufficient-signals"
            Action.SKIP_BLOCKED -> "post-blocked-by-permission-or-channel"
        }
        return Decision(capability, action, if (known) channelId else "unknown",
            visibility, isFgs && action != Action.SKIP_BLOCKED,
            false, reason)
    }

    /** 8 notifiers x 4 risk states, with user content in the input only. */
    fun truthTable(): TableReport {
        var cases = 0; var leaks = 0; var unknown = 0
        val risks = NotificationCapabilityGuard.Risk.values()
        repeat(NOTIFIER_COUNT) { i ->
            val channel = CHANNEL_IDS.elementAt(i % CHANNEL_IDS.size)
            for (r in risks) {
                val d = postDecision(r, channel, containsUserContent = true, isFgs = i % 2 == 0)
                cases++
                if (d.containsUserContentInLine) leaks++
                if (d.channelId == "unknown") unknown++
                if (line(d).contains("sessionId") || line(d).contains("prompt")) leaks++
            }
        }
        return TableReport(NOTIFIER_COUNT, risks.size, cases, leaks, unknown)
    }

    fun line(d: Decision): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"risk\":\"").append(d.risk.name.lowercase()).append('"')
        append(",\"action\":\"").append(d.action.name.lowercase()).append('"')
        append(",\"channel_id\":\"").append(d.channelId.take(40)).append('"')
        append(",\"visibility\":\"").append(d.visibility).append('"')
        append(",\"ongoing\":").append(d.ongoing)
        append(",\"content_in_audit\":false")
        append(",\"reason\":\"").append(d.reason).append('"')
        append(",\"installed_in_notifiers\":false")
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(t: TableReport = truthTable()): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"notifiers\":").append(t.notifiers)
        append(",\"risk_states\":").append(t.riskStates)
        append(",\"cases\":").append(t.cases)
        append(",\"leaks\":").append(t.leaks)
        append(",\"unknown_channels\":").append(t.unknownChannels)
        append(",\"clean\":").append(t.clean)
        append(",\"channels\":").append(CHANNEL_IDS.size)
        append(",\"installed_in_notifiers\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
