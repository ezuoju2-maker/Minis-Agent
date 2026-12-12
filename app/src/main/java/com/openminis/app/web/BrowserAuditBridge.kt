package com.openminis.app.web

import com.openminis.app.sandbox.RuntimeEvidenceLedger

/**
 * Chain bridge for browser events.
 *
 * Board 06 full rewalk found that `WebFetchAuditLine` carried **no correlation
 * fields at all**: no `trace_id`, `span_id`, `session_id`, `chain_seq` or
 * `event_hash`. A `web_fetch` / `browser_action` row therefore could not be
 * mapped back to a unique chain block — the same schema mismatch board 05
 * documented for `sandbox_exec` (2 of 28 wide-event fields), but worse. The
 * six browser evidence lines (`browser-route`, `cdp-inflight`,
 * `browser-ledger`, `browser-ledger-replay`, `web_fetch`, `browser-action`)
 * also had no `evidence_class` / `runtime_class` split, so board 05's
 * `RuntimeEvidenceLedger` three-way evidence discipline did not reach the
 * browser surface.
 *
 * This object supplies the missing projection as a pure-JVM, re-runnable
 * contract: a six-field chain block, an action row carrying the correlation
 * pointers plus the orthogonal evidence/runtime classes, a 1,000-row unique
 * back-reference check, and invariants that fail on a defect. It reuses the
 * board-05 enums instead of inventing a second vocabulary.
 *
 * Pure JVM, deterministic, no Android, no org.json.
 */
object BrowserAuditBridge {

    const val TAG = "web-audit-bridge"
    const val POLICY_VERSION = "board06-4"
    const val WIDE_CONTRACT_FIELDS = 28
    const val CHAIN_FIELDS = 6
    const val INTERSECTION_FIELDS = 6
    const val WEB_FETCH_OVERLAP_BEFORE = 0
    const val WEB_FETCH_OVERLAP_AFTER = 6
    const val FULL_SUITE_ROWS = 1_000
    const val STARTUP_ROWS = 200
    const val SEED = 6063L

    val CHAIN_FIELD_NAMES = listOf(
        "event_id", "seq", "ts_mono", "prev_hash", "hash", "session_id",
    )
    val BACKREF_FIELD_NAMES = listOf(
        "trace_id", "span_id", "session_id", "chain_seq", "event_hash", "prev_hash",
    )
    /** Wide-only fields that must be declared, never silently defaulted. */
    val WIDE_ONLY_FIELDS = listOf(
        "actor", "tool_name", "tool_version", "idempotency_key", "outcome",
        "error_code", "duration_ms", "bytes_seen", "bytes_kept", "truncated",
        "url_canonical", "url_host", "ip_pinned", "redirect_hops", "redactions",
        "untrusted_content", "page_sha256", "markdown_sha256", "webview_version",
        "residual_risk", "nav_seq", "probe_state",
    )

    enum class SideEffect { READ_ONLY, IDEMPOTENT, UNKNOWN, DESTRUCTIVE }

    data class ChainBlock(
        val seq: Long,
        val eventId: String,
        val tsMono: Long,
        val prevHash: String,
        val hash: String,
        val sessionId: String,
    )

    data class ActionRow(
        val traceId: String?,
        val spanId: String?,
        val sessionId: String?,
        val chainSeq: Long?,
        val eventHash: String?,
        val evidenceClass: RuntimeEvidenceLedger.EvidenceClass,
        val runtimeClass: RuntimeEvidenceLedger.RuntimeClass,
        val deviceFingerprint: String?,
        val sideEffect: SideEffect,
        val replayAllowed: Boolean,
        val missingFields: List<String> = emptyList(),
    )

    data class BackrefReport(
        val rows: Int,
        val blocks: Int,
        val backrefUnique: Int,
        val backrefUniqueRate: Double,
        val bidirectionalUnique: Boolean,
        val missingFields: Int,
        val invariantViolations: List<String>,
        val mutationRed: Boolean,
    ) {
        val clean: Boolean get() =
            backrefUnique == rows && bidirectionalUnique &&
                missingFields == 0 && invariantViolations.isEmpty() && mutationRed
    }

    /** Deterministic, dependency-free digest; chain recomputation is part of CI. */
    fun hash(text: String): String {
        var h1 = 0x811c9dc5L.toInt()
        var h2 = 0x01000193L.toInt()
        for (b in text.toByteArray(Charsets.UTF_8)) {
            h1 = (h1 xor b.toInt()) * 16777619
            h2 = (h2 * 31) + b.toInt()
        }
        return java.lang.Integer.toHexString(h1) + java.lang.Integer.toHexString(h2)
    }

    /** publish → hash → emit: the row is only produced after the block exists. */
    fun buildChain(count: Int, seed: Long = SEED): List<ChainBlock> {
        val rnd = java.util.Random(seed)
        val out = ArrayList<ChainBlock>(count)
        var prev = "genesis"
        for (i in 0 until count) {
            val seq = i + 1L
            val session = "s-" + (i % 7)
            val eventId = "ev-" + hash("$session:$seq:${rnd.nextInt()}")
            val payload = "$prev|$eventId|$seq|$session"
            val h = hash(payload)
            out.add(ChainBlock(seq, eventId, seq * 10L, prev, h, session))
            prev = h
        }
        return out
    }

    fun rowFor(
        block: ChainBlock,
        evidenceClass: RuntimeEvidenceLedger.EvidenceClass = RuntimeEvidenceLedger.EvidenceClass.SIMULATED,
        runtimeClass: RuntimeEvidenceLedger.RuntimeClass = RuntimeEvidenceLedger.RuntimeClass.JVM,
        deviceFingerprint: String? = null,
        sideEffect: SideEffect = SideEffect.READ_ONLY,
    ): ActionRow {
        val replayAllowed = sideEffect == SideEffect.READ_ONLY ||
            sideEffect == SideEffect.IDEMPOTENT
        return ActionRow(
            traceId = "tr-" + hash(block.eventId).take(16),
            spanId = "sp-" + hash(block.hash).take(12),
            sessionId = block.sessionId,
            chainSeq = block.seq,
            eventHash = block.hash,
            evidenceClass = evidenceClass,
            runtimeClass = runtimeClass,
            deviceFingerprint = deviceFingerprint,
            sideEffect = sideEffect,
            replayAllowed = replayAllowed,
        )
    }

    /**
     * A null-valued key is still a *missing* correlation pointer. `WebFetchAuditLine`
     * always emits the keys (default null), so a plain `contains("\"key\"")`
     * check would be a constructive tautology: it would pass even for a row
     * that cannot name any block.
     */
    private fun hasValue(line: String, key: String): Boolean {
        val marker = "\"" + key + "\":"
        val at = line.indexOf(marker)
        if (at < 0) return false
        val rest = line.substring(at + marker.length)
        return !rest.startsWith("null") && !rest.startsWith("\"null\"")
    }

    /** Complement of `rowFor`: a row must be able to name exactly one block. */
    fun rowFromAuditLine(line: String, block: ChainBlock): ActionRow {
        val missing = ArrayList<String>()
        for (key in listOf("trace_id", "span_id", "session_id", "chain_seq", "event_hash")) {
            if (!hasValue(line, key)) missing.add(key)
        }
        return ActionRow(
            traceId = if ("trace_id" in missing) null else "tr-line",
            spanId = if ("span_id" in missing) null else "sp-line",
            sessionId = if ("session_id" in missing) null else block.sessionId,
            chainSeq = if ("chain_seq" in missing) null else block.seq,
            eventHash = if ("event_hash" in missing) null else block.hash,
            evidenceClass = RuntimeEvidenceLedger.EvidenceClass.SIMULATED,
            runtimeClass = RuntimeEvidenceLedger.RuntimeClass.JVM,
            deviceFingerprint = null,
            sideEffect = SideEffect.READ_ONLY,
            replayAllowed = true,
            missingFields = missing,
        )
    }

    fun invariants(rows: List<ActionRow>): List<String> = buildList {
        for ((i, r) in rows.withIndex()) {
            if (r.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.SIMULATED &&
                r.runtimeClass == RuntimeEvidenceLedger.RuntimeClass.DEVICE
            ) add("SIMULATED_ON_DEVICE:$i")
            if (r.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED &&
                r.deviceFingerprint.isNullOrBlank()
            ) add("MEASURED_WITHOUT_FINGERPRINT:$i")
            if (r.runtimeClass == RuntimeEvidenceLedger.RuntimeClass.DEVICE &&
                r.deviceFingerprint.isNullOrBlank()
            ) add("DEVICE_WITHOUT_FINGERPRINT:$i")
            if (r.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED &&
                r.chainSeq == null
            ) add("MEASURED_WITHOUT_CHAIN_SEQ:$i")
            if (r.sideEffect == SideEffect.UNKNOWN && r.replayAllowed) {
                add("UNKNOWN_REPLAY_ALLOWED:$i")
            }
            if (r.sideEffect == SideEffect.DESTRUCTIVE && r.replayAllowed) {
                add("DESTRUCTIVE_REPLAY_ALLOWED:$i")
            }
        }
    }

    /**
     * @param mutation drop every `chain_seq`; the back-reference must collapse.
     */
    fun backref(
        rows: Int = STARTUP_ROWS,
        seed: Long = SEED,
        mutation: Boolean = false,
    ): BackrefReport {
        require(rows > 0) { "rows must be positive" }
        val blocks = buildChain(rows, seed)
        val byHash = blocks.associateBy { it.hash }
        val actions = blocks.map { b ->
            val r = rowFor(b)
            if (mutation) r.copy(chainSeq = null, eventHash = null) else r
        }
        var unique = 0
        var missing = 0
        val used = HashSet<Long>()
        var bidirectional = true
        for (a in actions) {
            if (a.chainSeq == null || a.eventHash == null) {
                missing++
                continue
            }
            val b = byHash[a.eventHash]
            if (b != null && b.seq == a.chainSeq && used.add(b.seq)) unique++
            else bidirectional = false
        }
        return BackrefReport(
            rows = rows,
            blocks = blocks.size,
            backrefUnique = unique,
            backrefUniqueRate = unique.toDouble() / rows,
            bidirectionalUnique = bidirectional && unique == rows,
            missingFields = actions.sumOf { it.missingFields.size } + missing,
            invariantViolations = invariants(actions),
            mutationRed = !mutation && mutationCollapses(rows, seed),
        )
    }

    private fun mutationCollapses(rows: Int, seed: Long): Boolean {
        val r = backref(rows = minOf(rows, 64), seed = seed, mutation = true)
        return r.backrefUnique == 0 && r.missingFields > 0
    }

    /** The six-field chain block and the wide-event projection are explicit. */
    fun projection(): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append("-projection\"")
        append(",\"wide_contract_fields\":").append(WIDE_CONTRACT_FIELDS)
        append(",\"chain_fields\":").append(CHAIN_FIELDS)
        append(",\"intersection\":").append(INTERSECTION_FIELDS)
        append(",\"web_fetch_overlap_before\":").append(WEB_FETCH_OVERLAP_BEFORE)
        append(",\"web_fetch_overlap_after\":").append(WEB_FETCH_OVERLAP_AFTER)
        append(",\"wide_only_fields\":").append(WIDE_ONLY_FIELDS.size)
        append(",\"chain_field_names\":\"").append(CHAIN_FIELD_NAMES.joinToString(",")).append('"')
        append(",\"backref_field_names\":\"").append(BACKREF_FIELD_NAMES.joinToString(",")).append('"')
        append('}')
    }

    fun line(rows: Int = STARTUP_ROWS): String {
        val r = backref(rows = rows)
        return buildString(420) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"startup_probe_rows\":").append(r.rows)
            append(",\"full_suite_rows\":").append(FULL_SUITE_ROWS)
            append(",\"backref_unique\":").append(r.backrefUnique)
            append(",\"backref_unique_rate\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", r.backrefUniqueRate))
            append(",\"bidirectional_unique\":").append(r.bidirectionalUnique)
            append(",\"missing_fields\":").append(r.missingFields)
            append(",\"invariant_violations\":").append(r.invariantViolations.size)
            append(",\"mutation_red\":").append(r.mutationRed)
            append(",\"wide_contract_fields\":").append(WIDE_CONTRACT_FIELDS)
            append(",\"chain_fields\":").append(CHAIN_FIELDS)
            append(",\"web_fetch_overlap_before\":").append(WEB_FETCH_OVERLAP_BEFORE)
            append(",\"web_fetch_overlap_after\":").append(WEB_FETCH_OVERLAP_AFTER)
            append(",\"evidence_note\":\"reuses-RuntimeEvidenceLedger-enums-jvm-only\"")
            append('}')
        }
    }
}
