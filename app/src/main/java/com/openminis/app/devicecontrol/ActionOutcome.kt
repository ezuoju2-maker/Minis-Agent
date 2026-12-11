package com.openminis.app.devicecontrol

/** The single vocabulary for how a UI action ended. */
enum class ActionCode {
    OK,
    NODE_STALE,
    NOT_ACTIONABLE,
    OCCLUDED,
    GESTURE_CANCELLED,
    TIMEOUT_UNSTABLE,
    A11Y_DISCONNECTED,
    SECURE_SURFACE,
    DENIED_BY_POLICY,
    UNKNOWN;

    val wire: String get() = name.lowercase()
    val terminalFailure: Boolean get() = this != OK && this != TIMEOUT_UNSTABLE
}

data class ActionOutcome(
    val code: ActionCode,
    val action: String,
    val beforeFingerprint: String = "",
    val afterFingerprint: String = "",
    val uiChanged: Boolean = false,
    val elapsedMs: Long = 0L,
    val risk: String = "safe",
    val idempotencyKey: String = "",
    val visualFallback: Boolean = false,
) {
    val ok: Boolean get() = code == ActionCode.OK

    fun line(): String = buildString(320) {
        append("{\"event\":\"device-action-outcome\"")
        append(",\"action\":\"").append(esc(action)).append('"')
        append(",\"code\":\"").append(code.wire).append('"')
        append(",\"ui_changed\":").append(uiChanged)
        append(",\"visual_fallback\":").append(visualFallback)
        append(",\"before\":\"").append(esc(beforeFingerprint)).append('"')
        append(",\"after\":\"").append(esc(afterFingerprint)).append('"')
        append(",\"risk\":\"").append(esc(risk)).append('"')
        append(",\"elapsed_ms\":").append(elapsedMs)
        append(",\"idempotency_key\":\"").append(esc(idempotencyKey)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    companion object {
        fun settled(
            action: String,
            before: String,
            after: String,
            elapsedMs: Long,
            risk: String = "safe",
        ): ActionOutcome = ActionOutcome(
            code = ActionCode.OK,
            action = action,
            beforeFingerprint = before,
            afterFingerprint = after,
            uiChanged = TreeFingerprint.changed(before, after),
            elapsedMs = elapsedMs,
            risk = risk,
        )

        fun failed(
            code: ActionCode,
            action: String,
            before: String = "",
            elapsedMs: Long = 0L,
        ): ActionOutcome = ActionOutcome(
            code = code,
            action = action,
            beforeFingerprint = before,
            afterFingerprint = before,
            elapsedMs = elapsedMs,
        )

        fun esc(raw: String): String {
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
}
