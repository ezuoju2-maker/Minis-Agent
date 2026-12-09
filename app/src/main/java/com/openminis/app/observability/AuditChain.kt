package com.openminis.app.observability

import java.security.MessageDigest

/**
 * Tamper-evident audit chain for agent events.
 *
 * `TraceLog` / `events.jsonl` answer "what happened". They cannot answer "was
 * this record changed afterwards?". A 2,000-event ring with `clear()`, a 2 MB
 * rotation, and a SQLite audit table with `clearAll()` / `markReverted()` are
 * all editable by the operator. An audit log the operator can edit is not an
 * audit log. The three controls that make a log credible are hash chaining
 * (each entry commits to the previous one), sequence-number continuity
 * (gaps are visible), and a verifier that works from any copy without trusting
 * the infrastructure that produced it.
 *
 * This object is the credential, not a second copy of the operational log:
 *  - one chained record per event, written append-only to `audit-chain.jsonl`;
 *  - the payload is a *wide event*: trace id, tool, `args_hash` (never the
 *    arguments), irreversibility, decision inputs, guardrail policy/verdict,
 *    coverage, outcome and `result_hash` — the fields an auditor needs to
 *    reconstruct who authorised what and whether a control actually ran;
 *  - `hash = sha256(canonical(payload))`, `prev_hash` links to the prior
 *    entry; the NDJSON line IS the canonical payload plus the hash field, so
 *    verification needs no JSON parser and any byte change breaks the chain;
 *  - `verify(lines)` detects tampering, insertion, deletion, reordering and
 *    sequence gaps, returning the first broken index;
 *  - `resume(lastLine)` restores `prev_hash` / `seq` after a process restart,
 *    so a cold start does not silently start a new chain;
 *  - `heartbeat()` gives quiet periods a monotonic entry, `noteFailureToLog()`
 *    counts the "could not record" condition that must page someone.
 *
 * Pure JVM: no Android, no org.json, deterministic, synchronised.
 */
object AuditChain {

    const val TAG = "audit-chain"
    const val GENESIS = "genesis"
    const val FILE_NAME = "audit-chain.jsonl"

    private val HEX = "0123456789abcdef"
    private val HASH_RE = Regex("\"hash\":\"([0-9a-f]{64})\"")
    private val PREV_RE = Regex("\"prev_hash\":\"([^\"]*)\"")
    private val SEQ_RE = Regex("\"seq\":(\\d+)")
    private val HASH_MARKER = ",\"hash\":\""

    /** The wide event. Free text is never stored here — hashes and ids only. */
    data class Record(
        val seq: Long,
        val ts: Long,
        val traceId: String,
        val kind: String,
        val tool: String,
        val argsHash: String,
        val irreversible: Boolean,
        val decisionInputs: String,
        val guardrailPolicy: String,
        val guardrailVerdict: String,
        val coverage: String,
        val outcome: String,
        val resultHash: String,
        val prevHash: String,
    )

    data class Line(
        val seq: Long,
        val payload: String,
        val hash: String,
        val line: String,
    )

    data class VerifyReport(
        val ok: Boolean,
        val verifiedCount: Int,
        val firstBrokenIndex: Int,
        val reason: String,
        val lastHash: String,
    ) {
        companion object {
            fun clean(count: Int, last: String) =
                VerifyReport(true, count, -1, "chain-intact", last)
            fun broken(count: Int, index: Int, reason: String, last: String) =
                VerifyReport(false, count, index, reason, last)
        }
    }

    data class Stats(
        val nextSeq: Long,
        val lastHash: String,
        val failuresToLog: Int,
        val needsResume: Boolean,
        val heartbeats: Int,
    )

    private var prevHash: String = GENESIS
    private var nextSeq: Long = 1L
    private var failuresToLog = 0
    private var heartbeats = 0
    private var needsResume = true

    /** SHA-256 over UTF-8, fixed-width lowercase hex. Public so other pure objects can hash args. */
    fun hash(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(64)
        for (b in bytes) {
            val v = b.toInt() and 0xff
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0f])
        }
        return sb.toString()
    }

    /** Fixed field order: the wire bytes are the hash input, so order is a contract. */
    fun canonical(r: Record): String = buildString(360) {
        append("{\"seq\":").append(r.seq)
        append(",\"ts\":").append(r.ts)
        append(",\"trace_id\":\"").append(esc(r.traceId)).append('"')
        append(",\"kind\":\"").append(esc(r.kind)).append('"')
        append(",\"tool\":\"").append(esc(r.tool)).append('"')
        append(",\"args_hash\":\"").append(esc(r.argsHash)).append('"')
        append(",\"irreversible\":").append(r.irreversible)
        append(",\"decision_inputs\":\"").append(esc(r.decisionInputs)).append('"')
        append(",\"guardrail_policy\":\"").append(esc(r.guardrailPolicy)).append('"')
        append(",\"guardrail_verdict\":\"").append(esc(r.guardrailVerdict)).append('"')
        append(",\"coverage\":\"").append(esc(r.coverage)).append('"')
        append(",\"outcome\":\"").append(esc(r.outcome)).append('"')
        append(",\"result_hash\":\"").append(esc(r.resultHash)).append('"')
        append(",\"prev_hash\":\"").append(esc(r.prevHash)).append('"')
        append('}')
    }

    @Synchronized
    fun append(
        traceId: String,
        kind: String,
        tool: String,
        argsHash: String = "",
        irreversible: Boolean = false,
        decisionInputs: String = "",
        guardrailPolicy: String = "",
        guardrailVerdict: String = "",
        coverage: String = "",
        outcome: String = "",
        resultHash: String = "",
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Line {
        val record = Record(
            seq = nextSeq++,
            ts = nowEpochMs,
            traceId = traceId.take(64),
            kind = kind.take(32),
            tool = tool.take(64),
            argsHash = argsHash.take(64),
            irreversible = irreversible,
            decisionInputs = decisionInputs.take(128),
            guardrailPolicy = guardrailPolicy.take(64),
            guardrailVerdict = guardrailVerdict.take(32),
            coverage = coverage.take(160),
            outcome = outcome.take(32),
            resultHash = resultHash.take(64),
            prevHash = prevHash,
        )
        val payload = canonical(record)
        val h = hash(payload)
        prevHash = h
        val line = payload.dropLast(1) + HASH_MARKER + h + "\"}"
        return Line(record.seq, payload, h, line)
    }

    @Synchronized
    fun heartbeat(nowEpochMs: Long = System.currentTimeMillis()): Line {
        heartbeats++
        return append(
            traceId = "", kind = "heartbeat", tool = "", outcome = "heartbeat",
            nowEpochMs = nowEpochMs,
        )
    }

    /**
     * Restore the chain from the last persisted line. Called once, lazily,
     * before the first write of a process — by then the session directory is
     * known. A missing/unparseable tail is a recorded failure, not a silent
     * fresh genesis.
     */
    @Synchronized
    fun resume(lastLine: String?): Boolean {
        needsResume = false
        if (lastLine.isNullOrBlank()) {
            reset()
            needsResume = false
            return true
        }
        val h = HASH_RE.find(lastLine)?.groupValues?.get(1)
        val s = SEQ_RE.find(lastLine)?.groupValues?.get(1)?.toLongOrNull()
        if (h == null || s == null) {
            // Do not call reset(): it would erase the failure we are recording.
            failuresToLog++
            prevHash = GENESIS
            nextSeq = 1L
            heartbeats = 0
            needsResume = false
            return false
        }
        prevHash = h
        nextSeq = s + 1
        return true
    }

    fun needsResume(): Boolean = needsResume

    @Synchronized
    fun noteFailureToLog() {
        failuresToLog++
    }

    @Synchronized
    fun stats(): Stats = Stats(nextSeq, prevHash, failuresToLog, needsResume, heartbeats)

    @Synchronized
    fun reset() {
        prevHash = GENESIS
        nextSeq = 1L
        failuresToLog = 0
        heartbeats = 0
        needsResume = true
    }

    /**
     * Verify a chain from any copy. No parser is needed: the line is the
     * canonical payload plus a trailing hash field, so removing that field
     * reproduces the exact bytes that were hashed.
     *
     * Sequence continuity is relative to the first line (a file resumed from
     * a previous process may legitimately start above 1); every subsequent
     * seq must be exactly previous + 1.
     */
    fun verify(lines: List<String>): VerifyReport {
        if (lines.isEmpty()) return VerifyReport.clean(0, GENESIS)
        var expectedPrev = GENESIS
        var expectedSeq: Long? = null
        var lastHash = GENESIS
        var verified = 0
        var isFirst = true
        for ((i, raw) in lines.withIndex()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            verified++
            val idx = line.lastIndexOf(HASH_MARKER)
            if (idx < 0 || !line.endsWith("\"}")) {
                return VerifyReport.broken(verified - 1, i, "missing-hash", lastHash)
            }
            val payload = line.substring(0, idx) + "}"
            val h = line.substring(idx + HASH_MARKER.length).removeSuffix("\"}")
            if (h.length != 64 || h.any { it !in '0'..'9' && it !in 'a'..'f' }) {
                return VerifyReport.broken(verified - 1, i, "malformed-hash", lastHash)
            }
            if (hash(payload) != h) {
                return VerifyReport.broken(verified - 1, i, "hash-mismatch", lastHash)
            }
            val prev = PREV_RE.find(payload)?.groupValues?.get(1)
                ?: return VerifyReport.broken(verified - 1, i, "missing-prev-hash", lastHash)
            // A file resumed after a process restart legitimately starts with
            // a prev_hash pointing at the previous file's tail. That first
            // value is an external anchor: accept it, then require every
            // subsequent entry to link to its actual predecessor.
            if (!isFirst && prev != expectedPrev) {
                return VerifyReport.broken(verified - 1, i, "prev-hash-mismatch", lastHash)
            }
            isFirst = false
            val seq = SEQ_RE.find(payload)?.groupValues?.get(1)?.toLongOrNull()
                ?: return VerifyReport.broken(verified - 1, i, "missing-seq", lastHash)
            if (expectedSeq != null && seq != expectedSeq) {
                return VerifyReport.broken(verified - 1, i, "seq-gap", lastHash)
            }
            expectedSeq = seq + 1
            expectedPrev = h
            lastHash = h
        }
        return VerifyReport.clean(verified, lastHash)
    }

    /**
     * External head anchor for a persisted chain segment. `docs/observability.md`
     * records "No external anchoring" as a known gap of this file; this is the
     * pure-JVM primitive, not the file-writing wiring (that is a separate step).
     */
    fun headAnchor(
        lines: List<String>,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): AuditIntegrity.HeadAnchor? = AuditIntegrity.commit(lines, nowEpochMs)

    /** Chain + pinned head verification, including the tail-truncation case. */
    fun verifyAnchored(
        lines: List<String>,
        anchor: AuditIntegrity.HeadAnchor,
    ): AuditIntegrity.VarianceReport = AuditIntegrity.verify(lines, anchor)

    /** One redacted NDJSON summary line for the trace. */
    @Synchronized
    fun line(): String = buildString(180) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"next_seq\":").append(nextSeq)
        append(",\"last_hash\":\"").append(prevHash.take(16)).append('"')
        append(",\"failures_to_log\":").append(failuresToLog)
        append(",\"needs_resume\":").append(needsResume)
        append(",\"heartbeats\":").append(heartbeats)
        append('}')
    }

    private fun esc(text: String): String {
        val sb = StringBuilder(text.length + 8)
        for (c in text) when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (c < ' ') sb.append(' ') else sb.append(c)
        }
        return sb.toString()
    }
}
