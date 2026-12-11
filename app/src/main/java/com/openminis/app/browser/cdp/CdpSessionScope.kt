package com.openminis.app.browser.cdp

/**
 * Board 6 recheck: in-flight scope and send-permission policy for CDP.
 *
 * Two problems were still open after the first recheck:
 *
 *  1. `CdpInflightLedger` keys entries by the integer JSON-RPC id alone. In
 *     CDP flat mode (`Target.attachToTarget` with `flatten = true`) every
 *     attached session has its OWN id space, so id 7 on session A and id 7 on
 *     session B are different commands. Reconnecting also creates a new epoch
 *     in which ids may be reused. The ledger's numeric key is kept for its
 *     existing contract; [InflightKey] is the audit-safe composite identity.
 *  2. `mayResend(id, effectful)` was a boolean with no notion of *why* a
 *     command may or may not be sent again. A timeout/disconnect makes the
 *     outcome UNKNOWN; `Target.closeTarget.success == true` only means the
 *     close request was accepted, NOT that an in-flight action terminated.
 *     CDP has no transaction, idempotency key or replay primitive.
 *
 * Pure JVM: no Android, no org.json, no network, no mutable state.
 */
object CdpSessionScope {

    const val TAG = "cdp-scope"
    const val POLICY_VERSION = "board06-3"

    data class InflightKey(
        val epoch: Int,
        val sessionId: String?,
        val id: Int,
    ) {
        /** Stable, redacted identity. The session id never appears verbatim. */
        fun wire(): String = "e$epoch:s${sessionTag()}:i$id"

        private fun sessionTag(): String =
            if (sessionId.isNullOrEmpty()) "root" else hash16(sessionId)
    }

    fun key(epoch: Int, sessionId: String?, id: Int): InflightKey =
        InflightKey(epoch, sessionId, id)

    private fun hash16(text: String): String {
        var h = -3750763034362895579L // FNV-1a offset basis
        for (c in "cdp|$text") h = (h xor c.code.toLong()) * 1099511628211L
        var z = h // splitmix64 finalizer
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        z = z xor (z ushr 31)
        return (z ushr 24).toString(16).padStart(16, '0').take(16)
    }
}

/** Retry classes are ordered from safest to most dangerous. */
object CdpRetryPolicy {

    const val TAG = "cdp-retry"

    enum class Effect(val wire: String) {
        READ_ONLY("read_only"),
        IDEMPOTENT("idempotent"),
        DESTRUCTIVE("destructive"),
    }

    data class Decision(
        val allowed: Boolean,
        val reason: String,
        val effect: Effect,
        val closeTargetNote: String? = null,
    )

    /**
     * A single send permission. [ledgerAllows] comes from
     * `CdpInflightLedger.mayResend`; [unknownOutcome] comes from the ledger's
     * state check. [closeTargetSuccess] is deliberately NOT an unlock: CDP
     * returns `success: true` for a close request that was accepted, not for
     * an action that was proven to have stopped.
     */
    fun decide(
        effect: Effect,
        ledgerAllows: Boolean,
        unknownOutcome: Boolean,
        closeTargetSuccess: Boolean = false,
        idempotencyKey: String? = null,
    ): Decision {
        val note = if (closeTargetSuccess) {
            "closeTarget-success-is-not-action-termination"
        } else {
            null
        }
        if (unknownOutcome) {
            return Decision(false, "unknown-outcome-never-replayed", effect, note)
        }
        if (effect == Effect.DESTRUCTIVE) {
            return Decision(false, "destructive-never-replayed", effect, note)
        }
        if (!ledgerAllows) {
            return Decision(false, "ledger-refused", effect, note)
        }
        if (effect == Effect.IDEMPOTENT && idempotencyKey.isNullOrBlank()) {
            return Decision(false, "idempotent-needs-business-key", effect, note)
        }
        return Decision(true, when (effect) {
            Effect.READ_ONLY -> "read-only-resend-allowed"
            Effect.IDEMPOTENT -> "idempotent-with-business-key"
            Effect.DESTRUCTIVE -> "unreachable"
        }, effect, note)
    }

    /** One bounded NDJSON line. Never writes the session id or business key. */
    fun line(d: Decision, scope: CdpSessionScope.InflightKey? = null): String =
        buildString(220) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(CdpSessionScope.POLICY_VERSION).append('"')
            append(",\"effect\":\"").append(d.effect.wire).append('"')
            append(",\"allowed\":").append(d.allowed)
            append(",\"reason\":\"").append(esc(d.reason)).append('"')
            if (d.closeTargetNote != null) {
                append(",\"close_target_note\":\"").append(esc(d.closeTargetNote)).append('"')
            }
            if (scope != null) {
                append(",\"inflight_key\":\"").append(esc(scope.wire())).append('"')
            }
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
