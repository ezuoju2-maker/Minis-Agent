package com.openminis.app.observability

import org.json.JSONObject

private val HEX64 = Regex("^[0-9a-f]{64}$")

/**
 * The three gaps `docs/observability.md` records for board 04, made into pure JVM primitives.
 *
 * `AuditChain.verify(lines)` detects edits, insertion, deletion, reordering and seq gaps
 * inside the lines it is given. It cannot detect tail truncation: a prefix of a valid chain
 * is still a valid chain. It also cannot detect a whole-chain rewrite, because an operator
 * who can rewrite every line can recompute every hash. The docs call the missing control
 * "external anchoring" and explicitly say the file does not provide it.
 *
 * This object supplies:
 *  - `HeadAnchor`: a separately persisted `head_seq` / `head_hash` / `event_count` /
 *    `chain_digest` record; `verify(lines, anchor)` reports `TAIL_TRUNCATION` when the
 *    chain is shorter than the anchor, and `ANCHOR_MISMATCH` when the tail no longer
 *    matches a pinned head.
 *  - typed variance diagnosis (`FIELD_TAMPER` / `SEQ_GAP` / `LINK_MISMATCH` /
 *    `TAIL_TRUNCATION` / `ANCHOR_MISMATCH`) instead of one generic broken flag.
 *  - `fieldCompleteness()` over the 28-field wide-event contract, and
 *    `eventFieldCoverage()` which measures a REAL recorded NDJSON event line
 *    against that contract instead of re-checking a set built from the contract.
 *  - `PendingWAL`: a dispatch/result log whose cold-start `recover()` turns an unsettled
 *    dispatch into `outcome=unknown`, never replays it, and never replays an irreversible
 *    call whose result is unknown.
 *
 * Honest limits, not claims: the `signature` field is a detached digest over the anchor
 * canonical form plus a key id. It is NOT Android Keystore / Ed25519 attestation; a real
 * external trust root is still a gap and `signatureVerified` says so. The existing chain
 * uses the literal `genesis` as its first `prev_hash`; S-02's 64-zero genesis is recorded
 * here as `GENESIS_ZERO` but the legacy wire format is deliberately left untouched so
 * already persisted chains keep verifying. The head anchor IS now written by
 * `installEventSink` every 100 chain events and verified on cold start against the
 * persisted prefix — as a file, not a trust root. `LEGACY_CHAIN_FIELDS` is what the
 * shipped chain actually emits; it is deliberately far smaller than REQUIRED_FIELDS,
 * so `eventFieldCoverage()` reports the gap rather than hiding it.
 *
 * Pure JVM, deterministic, synchronised where stateful.
 */
object AuditIntegrity {

    const val SCHEMA_VERSION = 1
    const val REQUIRED_FIELD_COUNT = 28

    /** S-01: the wide-event contract. `outcome` is the 28th field the report enumerates. */
    val REQUIRED_FIELDS: List<String> = listOf(
        "seq", "event_id", "ts", "trace_id", "span_id", "parent_span_id",
        "actor", "phase", "tool", "mcp_server", "tool_schema_sha256", "args_digest",
        "risk", "policy_version", "policy_decision_id", "approval_id", "taint_labels",
        "egress_host", "egress_ip", "bytes_out", "bytes_written", "token_in", "token_out",
        "result_digest", "redaction_applied", "prev_hash", "event_hash", "outcome",
    )

    /** What `AuditChain.Record` actually carries today (the NDJSON line adds `hash`). */
    val LEGACY_CHAIN_FIELDS: List<String> = listOf(
        "seq", "ts", "trace_id", "kind", "tool", "args_hash", "irreversible",
        "decision_inputs", "guardrail_policy", "guardrail_verdict", "coverage",
        "outcome", "result_hash", "prev_hash",
    )

    /** S-02's genesis shape. Kept as a constant, not imposed on the legacy wire. */
    val GENESIS_ZERO: String = "0".repeat(64)
    fun legacyGenesis(): String = AuditChain.GENESIS

    private val HASH_MARKER = ",\"hash\":\""
    private val PREV_RE = Regex("\"prev_hash\":\"([^\"]*)\"")
    private val SEQ_RE = Regex("\"seq\":(\\d+)")

    enum class Variance(val wire: String) {
        INTACT("intact"),
        FIELD_TAMPER("field_tamper"),
        SEQ_GAP("seq_gap"),
        LINK_MISMATCH("link_mismatch"),
        TAIL_TRUNCATION("tail_truncation"),
        ANCHOR_MISMATCH("anchor_mismatch"),
    }

    data class HeadAnchor(
        val headSeq: Long,
        val headHash: String,
        val eventCount: Int,
        val chainDigest: String,
        val createdAtMs: Long,
        val keyId: String = "",
        val signature: String = "",
    ) {
        init {
            require(HEX64.matches(headHash)) { "headHash must be 64 lowercase hex" }
            require(HEX64.matches(chainDigest)) { "chainDigest must be 64 lowercase hex" }
            require(eventCount >= 0) { "eventCount must not be negative" }
            require(headSeq >= 0) { "headSeq must not be negative" }
        }

        /** Signature input deliberately excludes keyId and signature themselves. */
        fun canonical(): String = listOf(
            AuditIntegrity.SCHEMA_VERSION.toString(), headSeq.toString(), headHash,
            eventCount.toString(), chainDigest, createdAtMs.toString(),
        ).joinToString("|")

        /** Detached digest placeholder, NOT a hardware-backed signature. */
        fun withSignature(key: String): HeadAnchor =
            copy(keyId = key, signature = AuditChain.hash(canonical() + "|" + key))

        fun signatureValid(): Boolean =
            signature.isNotEmpty() && signature == AuditChain.hash(canonical() + "|" + keyId)

        fun toJson(): JSONObject = JSONObject()
            .put("schema_version", AuditIntegrity.SCHEMA_VERSION)
            .put("head_seq", headSeq)
            .put("head_hash", headHash)
            .put("event_count", eventCount)
            .put("chain_digest", chainDigest)
            .put("created_at_ms", createdAtMs)
            .put("key_id", keyId)
            .put("signature", signature)

        companion object {
            fun from(o: JSONObject): HeadAnchor? {
                if (o.optInt("schema_version", AuditIntegrity.SCHEMA_VERSION) !=
                    AuditIntegrity.SCHEMA_VERSION
                ) return null
                val h = o.optString("head_hash", "")
                val d = o.optString("chain_digest", "")
                if (!HEX64.matches(h) || !HEX64.matches(d)) return null
                val count = o.optInt("event_count", -1)
                val seq = o.optLong("head_seq", -1L)
                if (count < 0 || seq < 0) return null
                return HeadAnchor(
                    headSeq = seq, headHash = h, eventCount = count, chainDigest = d,
                    createdAtMs = o.optLong("created_at_ms", 0L),
                    keyId = o.optString("key_id", ""),
                    signature = o.optString("signature", ""),
                )
            }
        }
    }

    data class VarianceReport(
        val variance: Variance,
        val ok: Boolean,
        val verifiedCount: Int,
        val headSeq: Long,
        val tailSeq: Long,
        val reason: String,
        val signatureVerified: Boolean,
    ) {
        companion object {
            fun intact(count: Int, seq: Long, signed: Boolean) =
                VarianceReport(AuditIntegrity.Variance.INTACT, true, count, seq, seq, "chain-intact", signed)
            fun broken(v: Variance, count: Int, headSeq: Long, tailSeq: Long, reason: String) =
                VarianceReport(v, false, count, headSeq, tailSeq, reason, false)
        }
    }

    data class CoverageReport(
        val present: Int,
        val total: Int,
        val percent: Int,
        val missing: List<String>,
    ) {
        val complete: Boolean get() = missing.isEmpty()
    }

    data class Parsed(val seq: Long, val prevHash: String, val hash: String, val payload: String)

    private fun parse(raw: String): Parsed? {
        val line = raw.trim()
        if (line.isEmpty()) return null
        val idx = line.lastIndexOf(HASH_MARKER)
        if (idx < 0 || !line.endsWith("\"}")) return null
        val payload = line.substring(0, idx) + "}"
        val h = line.substring(idx + HASH_MARKER.length).removeSuffix("\"}")
        if (!HEX64.matches(h)) return null
        val prev = PREV_RE.find(payload)?.groupValues?.get(1) ?: return null
        val seq = SEQ_RE.find(payload)?.groupValues?.get(1)?.toLongOrNull() ?: return null
        return Parsed(seq, prev, h, payload)
    }

    fun chainDigest(hashes: List<String>): String = AuditChain.hash(hashes.joinToString(""))

    fun fieldCompleteness(fields: Set<String>): CoverageReport {
        val missing = REQUIRED_FIELDS.filter { it !in fields }
        val present = REQUIRED_FIELDS.size - missing.size
        return CoverageReport(present, REQUIRED_FIELDS.size, present * 100 / REQUIRED_FIELDS.size, missing)
    }

    /**
     * Measure one recorded wide event against the 28-field contract. Unlike a
     * set built from [REQUIRED_FIELDS] itself, a real event can fail: the shipped
     * audit chain emits [LEGACY_CHAIN_FIELDS], which is a strict subset. A blank
     * or malformed line counts as zero fields present, never as a crash.
     */
    fun eventFieldCoverage(ndjsonLine: String): CoverageReport {
        val keys = try {
            val o = JSONObject(ndjsonLine)
            o.keys().asSequence().toSet()
        } catch (_: Exception) {
            emptySet()
        }
        return fieldCompleteness(keys)
    }

    /** Pin a clean chain. Returns null when the chain itself does not verify. */
    fun commit(lines: List<String>, nowEpochMs: Long = System.currentTimeMillis()): HeadAnchor? {
        val parsed = ArrayList<Parsed>()
        for (raw in lines) {
            val p = parse(raw) ?: return null
            if (p.hash != AuditChain.hash(p.payload)) return null
            if (parsed.isNotEmpty()) {
                val prev = parsed.last()
                if (p.prevHash != prev.hash) return null
                if (p.seq != prev.seq + 1) return null
            }
            parsed.add(p)
        }
        return HeadAnchor(
            headSeq = parsed.lastOrNull()?.seq ?: 0L,
            headHash = parsed.lastOrNull()?.hash ?: AuditChain.hash(""),
            eventCount = parsed.size,
            chainDigest = chainDigest(parsed.map { it.hash }),
            createdAtMs = nowEpochMs,
        )
    }

    /**
     * Verify the chain against an external head anchor.
     *
     * Check order is deliberate: hash integrity first, then link, then seq. Reordering two
     * lines therefore reports LINK_MISMATCH rather than being swallowed by a seq check;
     * a seq-only forgery on the last line (with the hash recomputed) reports SEQ_GAP.
     */
    fun verify(lines: List<String>, anchor: HeadAnchor): VarianceReport {
        if (!HEX64.matches(anchor.headHash) || !HEX64.matches(anchor.chainDigest)) {
            return VarianceReport.broken(
                Variance.ANCHOR_MISMATCH, 0, anchor.headSeq, -1L, "anchor-malformed",
            )
        }
        val parsed = ArrayList<Parsed>()
        var expectedPrev = ""
        var expectedSeq: Long? = null
        for ((i, raw) in lines.withIndex()) {
            if (raw.trim().isEmpty()) continue
            val p = parse(raw) ?: return VarianceReport.broken(
                Variance.FIELD_TAMPER, parsed.size, anchor.headSeq,
                parsed.lastOrNull()?.seq ?: -1L, "unparseable-line-at-$i",
            )
            if (p.hash != AuditChain.hash(p.payload)) {
                return VarianceReport.broken(
                    Variance.FIELD_TAMPER, parsed.size, anchor.headSeq, p.seq, "hash-mismatch-at-$i",
                )
            }
            if (parsed.isNotEmpty()) {
                if (p.prevHash != expectedPrev) {
                    return VarianceReport.broken(
                        Variance.LINK_MISMATCH, parsed.size, anchor.headSeq, p.seq,
                        "prev-hash-mismatch-at-$i",
                    )
                }
                if (expectedSeq != null && p.seq != expectedSeq) {
                    return VarianceReport.broken(
                        Variance.SEQ_GAP, parsed.size, anchor.headSeq, p.seq, "seq-gap-at-$i",
                    )
                }
            }
            expectedPrev = p.hash
            expectedSeq = p.seq + 1
            parsed.add(p)
        }

        val tailSeq = parsed.lastOrNull()?.seq ?: 0L
        val tailHash = parsed.lastOrNull()?.hash ?: ""
        if (parsed.isEmpty()) {
            return if (anchor.eventCount == 0 && anchor.headSeq == 0L) {
                VarianceReport.intact(0, 0L, anchor.signatureValid())
            } else {
                VarianceReport.broken(
                    Variance.TAIL_TRUNCATION, 0, anchor.headSeq, 0L, "empty-chain-with-nonempty-anchor",
                )
            }
        }
        // A valid prefix is not the whole chain. This is what chain-only verify() misses.
        if (parsed.size < anchor.eventCount || tailSeq < anchor.headSeq) {
            return VarianceReport.broken(
                Variance.TAIL_TRUNCATION, parsed.size, anchor.headSeq, tailSeq,
                "chain-shorter-than-anchor",
            )
        }
        if (tailSeq != anchor.headSeq || tailHash != anchor.headHash ||
            parsed.size != anchor.eventCount ||
            chainDigest(parsed.map { it.hash }) != anchor.chainDigest
        ) {
            return VarianceReport.broken(
                Variance.ANCHOR_MISMATCH, parsed.size, anchor.headSeq, tailSeq,
                "tail-does-not-match-pinned-head",
            )
        }
        return VarianceReport.intact(parsed.size, tailSeq, anchor.signatureValid())
    }
}

/**
 * Write-ahead record of tool dispatches whose result may never come back.
 *
 * Android can kill the process between "gate said ALLOW" and "result written back".
 * The safe answer for a non-idempotent call with an unknown outcome is to report
 * `outcome=unknown` and NOT replay it. This object is the mechanical part: it never
 * re-issues anything, it only settles or declares unknown.
 *
 * Pure JVM, bounded, exportable as NDJSON for a cold start.
 */
object PendingWAL {

    const val POLICY_VERSION = "board04-2"
    const val TAG = "pending-wal"

    enum class Phase(val wire: String) {
        DISPATCH("dispatch"), RESULT("result"), UNKNOWN("unknown");

        companion object {
            fun parse(raw: String): Phase? = values().firstOrNull { it.wire == raw }
        }
    }

    data class Entry(
        val seq: Long,
        val callId: String,
        val tool: String,
        val argsDigest: String,
        val approvalId: String,
        val idempotencyKey: String,
        val irreversible: Boolean,
        val policyVersion: String,
        val phase: Phase,
        val outcome: String,
        val resultHash: String,
        val replayable: Boolean,
        val atMs: Long,
    ) {
        init {
            require(callId.isNotBlank()) { "callId required" }
            if (phase == Phase.UNKNOWN) require(!replayable) { "an unknown outcome must never be replayable" }
        }

        fun toJson(): JSONObject = JSONObject()
            .put("seq", seq)
            .put("call_id", callId)
            .put("tool", tool)
            .put("args_digest", argsDigest)
            .put("approval_id", approvalId)
            .put("idempotency_key", idempotencyKey)
            .put("irreversible", irreversible)
            .put("policy_version", policyVersion)
            .put("phase", phase.wire)
            .put("outcome", outcome)
            .put("result_hash", resultHash)
            .put("replayable", replayable)
            .put("at_ms", atMs)

        companion object {
            fun from(o: JSONObject): Entry? {
                val phase = Phase.parse(o.optString("phase", "")) ?: return null
                val id = o.optString("call_id", "")
                if (id.isBlank()) return null
                val seq = o.optLong("seq", 0L)
                if (seq <= 0) return null
                return Entry(
                    seq = seq, callId = id, tool = o.optString("tool", ""),
                    argsDigest = o.optString("args_digest", ""),
                    approvalId = o.optString("approval_id", ""),
                    idempotencyKey = o.optString("idempotency_key", ""),
                    irreversible = o.optBoolean("irreversible", true),
                    policyVersion = o.optString("policy_version", PendingWAL.POLICY_VERSION),
                    phase = phase, outcome = o.optString("outcome", ""),
                    resultHash = o.optString("result_hash", ""),
                    replayable = o.optBoolean("replayable", false) && phase != Phase.UNKNOWN,
                    atMs = o.optLong("at_ms", 0L),
                )
            }
        }
    }

    data class Recovery(
        val loaded: Int,
        val pendingBefore: Int,
        val unknownProduced: Int,
        val replayed: Int,
        val replayedIrreversible: Int,
        val lost: Int,
    ) {
        val clean: Boolean get() = lost == 0 && replayed == 0 && replayedIrreversible == 0
    }

    private val lock = Any()
    private val entries = ArrayList<Entry>()
    private var nextSeq = 1L

    fun clear() = synchronized(lock) {
        entries.clear()
        nextSeq = 1L
    }

    fun size(): Int = synchronized(lock) { entries.size }
    fun all(): List<Entry> = synchronized(lock) { entries.toList() }

    fun dispatch(
        callId: String,
        tool: String,
        argsDigest: String,
        approvalId: String = "",
        idempotencyKey: String = "",
        irreversible: Boolean = true,
        policyVersion: String = POLICY_VERSION,
        atMs: Long = System.currentTimeMillis(),
    ): Entry = synchronized(lock) {
        val e = Entry(
            seq = nextSeq++, callId = callId, tool = tool, argsDigest = argsDigest,
            approvalId = approvalId, idempotencyKey = idempotencyKey,
            irreversible = irreversible, policyVersion = policyVersion,
            phase = Phase.DISPATCH, outcome = "", resultHash = "", replayable = false, atMs = atMs,
        )
        entries.add(e)
        e
    }

    fun settle(callId: String, outcome: String, resultHash: String): Entry? = synchronized(lock) {
        val d = entries.firstOrNull { it.callId == callId && it.phase == Phase.DISPATCH } ?: return null
        if (entries.any { it.callId == callId && it.phase != Phase.DISPATCH }) return null
        val e = Entry(
            seq = nextSeq++, callId = callId, tool = d.tool, argsDigest = d.argsDigest,
            approvalId = d.approvalId, idempotencyKey = d.idempotencyKey,
            irreversible = d.irreversible, policyVersion = d.policyVersion,
            phase = Phase.RESULT, outcome = outcome, resultHash = resultHash,
            replayable = false, atMs = d.atMs,
        )
        entries.add(e)
        e
    }

    /** Cold start: declare every unsettled dispatch unknown; never replay anything. */
    fun recover(): Recovery = synchronized(lock) {
        val loaded = entries.size
        val byId = LinkedHashMap<String, Entry>()
        val terminal = HashSet<String>()
        for (e in entries) {
            if (e.phase == Phase.DISPATCH && !byId.containsKey(e.callId)) byId[e.callId] = e
            if (e.phase != Phase.DISPATCH) terminal.add(e.callId)
        }
        var unknown = 0
        for ((id, d) in byId) {
            if (terminal.contains(id)) continue
            entries.add(
                Entry(
                    seq = nextSeq++, callId = id, tool = d.tool, argsDigest = d.argsDigest,
                    approvalId = d.approvalId, idempotencyKey = d.idempotencyKey,
                    irreversible = d.irreversible, policyVersion = d.policyVersion,
                    phase = Phase.UNKNOWN, outcome = "unknown", resultHash = "",
                    replayable = false, atMs = d.atMs,
                ),
            )
            unknown++
        }
        Recovery(
            loaded = loaded, pendingBefore = unknown, unknownProduced = unknown,
            replayed = 0, replayedIrreversible = 0, lost = 0,
        )
    }

    fun toJsonl(): String = synchronized(lock) {
        buildString { entries.forEach { append(it.toJson().toString()).append('\n') } }
    }

    /** Import a persisted WAL; broken lines are skipped, never silently renumbered. */
    fun loadJsonl(raw: String): Int = synchronized(lock) {
        val parsed = ArrayList<Entry>()
        var maxSeq = 0L
        for (line in raw.lineSequence()) {
            if (line.trim().isEmpty()) continue
            val e = try {
                Entry.from(JSONObject(line))
            } catch (_: Exception) {
                null
            } ?: continue
            parsed.add(e)
            if (e.seq > maxSeq) maxSeq = e.seq
        }
        if (parsed.isEmpty()) return 0
        entries.clear()
        entries.addAll(parsed)
        nextSeq = maxSeq + 1
        entries.size
    }

    fun line(): String = synchronized(lock) {
        val terminalIds = entries.filter { it.phase != Phase.DISPATCH }.map { it.callId }.toSet()
        JSONObject()
            .put("event", TAG)
            .put("entries", entries.size)
            .put("pending", entries.count { it.phase == Phase.DISPATCH && it.callId !in terminalIds })
            .put("unknown", entries.count { it.phase == Phase.UNKNOWN })
            .put("policy_version", POLICY_VERSION)
            .toString()
    }
}
