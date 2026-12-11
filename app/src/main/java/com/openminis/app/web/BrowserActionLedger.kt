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

    fun clear() = synchronized(lock) {
        ring.clear()
        nextSeq = 1L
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
        append(",\"replay_allowed\":").append(r.outcome != "unknown")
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
