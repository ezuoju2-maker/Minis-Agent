package com.openminis.app.web

/**
 * Bounded, replayable record of browser actions and their gate decisions.
 *
 * The gate decision is written before dispatch; the execution outcome is
 * written by the caller when it is known. A side effect whose outcome is
 * still UNKNOWN must never be replayed. The ring keeps the last 200 steps so
 * a long run cannot grow the log without bound.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object BrowserActionLedger {

    const val TAG = "browser-ledger"
    const val CAPACITY = 200

    private val ALLOWED_OUTCOMES = setOf("gate", "ok", "error", "blocked", "unknown")

    data class Record(
        val seq: Long,
        val surface: String,
        val action: String,
        val decision: String,
        val outcome: String,
        val sideEffect: Boolean,
        val atMs: Long,
    )

    data class Verification(
        val records: Int,
        val violations: List<String>,
        val unknownOutcomes: Int,
        val sideEffects: Int,
    ) {
        val ok: Boolean get() = violations.isEmpty()
    }

    private val lock = Any()
    private val ring = ArrayDeque<Record>()
    private var nextSeq = 1L
    private var doubleSettle = 0

    fun record(
        action: String,
        decision: String,
        outcome: String,
        sideEffect: Boolean,
        surface: String = BrowserSurfaceContract.Surface.ON_DEVICE.wire,
        atMs: Long = System.currentTimeMillis(),
    ): Record = synchronized(lock) {
        val r = Record(nextSeq++, surface.take(32), action.take(48), decision.take(48),
            outcome.take(24), sideEffect, atMs)
        ring.addLast(r)
        while (ring.size > CAPACITY) ring.removeFirst()
        r
    }

    fun snapshot(): List<Record> = synchronized(lock) { ring.toList() }

    /** Single, replayable send permission for one recorded action. A side
     *  effect is never replayable, even when its outcome is a confirmed "ok":
     *  replaying it would click/pay/navigate a second time. Board 06 recheck
     *  fixes the old `outcome != "unknown"` rule, which returned true for a
     *  completed side effect and for a not-yet-settled "gate" record. */
    fun replayAllowed(r: Record): Boolean =
        !r.sideEffect && r.outcome in setOf("ok", "error", "blocked")

    /**
     * Write the terminal outcome exactly once, in place, for a gate record.
     * The production action path used to write only the pre-dispatch "gate"
     * line and never settled it, so offline replay had no terminal state to
     * verify. Returns false when the record was already terminal (a double
     * settle is recorded as a defect, not silently accepted).
     */
    fun settle(seq: Long, outcome: String): Boolean = synchronized(lock) {
        val idx = ring.indexOfFirst { it.seq == seq }
        if (idx < 0) return false
        val r = ring[idx]
        if (r.outcome != "gate") {
            doubleSettle++
            return false
        }
        if (outcome !in ALLOWED_OUTCOMES || outcome == "gate") return false
        ring[idx] = r.copy(outcome = outcome)
        true
    }

    fun clear() = synchronized(lock) {
        ring.clear()
        nextSeq = 1L
        doubleSettle = 0
    }

    data class TerminalVerification(
        val records: Int,
        val unsettledGates: Int,
        val replayableSideEffects: Int,
        val doubleSettles: Int,
        val violations: List<String>,
    ) {
        val ok: Boolean get() = violations.isEmpty()
    }

    /**
     * Offline terminal-state check, separate from [verify] so the existing
     * field/order contract stays authoritative. Every check here is fail-able:
     * an unsettled gate, a replayable side effect (i.e. `replayAllowed` was
     * weakened back to the old rule) or a double settle all produce a
     * violation.
     */
    fun verifyTerminals(records: List<Record> = snapshot()): TerminalVerification {
        val violations = mutableListOf<String>()
        var gates = 0
        var replayable = 0
        for (r in records) {
            if (r.outcome == "gate") {
                gates++
                violations += "unsettled-gate:${r.seq}"
            }
            if (r.sideEffect && r.outcome in setOf("ok", "error", "blocked") &&
                replayAllowed(r)) {
                replayable++
                violations += "replayable-side-effect:${r.seq}"
            }
        }
        val doubles = synchronized(lock) { doubleSettle }
        if (doubles > 0) violations += "double-settle:$doubles"
        return TerminalVerification(records.size, gates, replayable, doubles, violations)
    }

    /** Offline replay check: order, completeness and no ambiguous side effect. */
    fun verify(records: List<Record> = snapshot()): Verification {
        val violations = mutableListOf<String>()
        var previous = 0L
        var unknown = 0
        var sideEffects = 0
        for (r in records) {
            if (r.seq <= previous) violations += "seq-not-monotonic:${r.seq}"
            previous = r.seq
            if (r.action.isBlank() || r.decision.isBlank()) violations += "missing-fields:${r.seq}"
            if (r.outcome !in ALLOWED_OUTCOMES) violations += "bad-outcome:${r.seq}:${r.outcome}"
            if (r.outcome == "unknown") unknown++
            if (r.sideEffect) sideEffects++
        }
        return Verification(records.size, violations, unknown, sideEffects)
    }

    /** One redacted NDJSON line per recorded action. */
    fun line(r: Record): String = buildString(200) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"seq\":").append(r.seq)
        append(",\"surface\":\"").append(esc(r.surface)).append('"')
        append(",\"action\":\"").append(esc(r.action)).append('"')
        append(",\"decision\":\"").append(esc(r.decision)).append('"')
        append(",\"outcome\":\"").append(esc(r.outcome)).append('"')
        append(",\"side_effect\":").append(r.sideEffect)
        append(",\"replay_allowed\":").append(replayAllowed(r))
        append('}')
    }

    /** One redacted NDJSON line for the replay verdict. */
    fun line(v: Verification): String = buildString(180) {
        append("{\"event\":\"browser-ledger-replay\"")
        append(",\"records\":").append(v.records)
        append(",\"violations\":").append(v.violations.size)
        append(",\"unknown_outcome\":").append(v.unknownOutcomes)
        append(",\"side_effects\":").append(v.sideEffects)
        append(",\"ok\":").append(v.ok)
        append('}')
    }

    /** One redacted NDJSON line for the terminal-state replay verdict. */
    fun line(t: TerminalVerification): String = buildString(200) {
        append("{\"event\":\"browser-ledger-terminal\"")
        append(",\"records\":").append(t.records)
        append(",\"unsettled_gates\":").append(t.unsettledGates)
        append(",\"replayable_side_effects\":").append(t.replayableSideEffects)
        append(",\"double_settles\":").append(t.doubleSettles)
        append(",\"violations\":").append(t.violations.size)
        append(",\"ok\":").append(t.ok)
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
