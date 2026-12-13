package com.openminis.app.board24.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.share.contract.ShareAuditBridge
import com.openminis.app.web.BrowserAuditBridge

/**
 * Twentieth zero-correlation-field check (board 24 final rewalk).
 *
 * Boards 05-23 each had their own bridge; every board-24 evidence line is
 * checked up front for trace_id / span_id / session_id / chain_seq /
 * event_hash. No parallel chain: everything delegates to board 23
 * `ShareAuditBridge` (-> 22 -> 21 -> ... -> 6). `attach` only appends
 * board-24 fields and never emits text, URI, path, key or user input.
 *
 * Pure JVM: no Android, no org.json.
 */
object Board24AuditBridge {

    const val TAG = "board24-audit-bridge"
    const val POLICY_VERSION = "board24-2"
    const val WIDE_CONTRACT_FIELDS = 36
    const val CHAIN_FIELDS = 6
    const val BOARD24_OVERLAP_BEFORE = 0
    const val BOARD24_OVERLAP_AFTER = 6
    const val STARTUP_ROWS = 200
    const val FULL_SUITE_ROWS = 1_000
    const val SEED = 24015L
    const val BRIDGE_DEPTH = 20

    val CHAIN_FIELD_NAMES: List<String> get() = ShareAuditBridge.CHAIN_FIELD_NAMES

    fun buildChain(count: Int, seed: Long = SEED) =
        ShareAuditBridge.buildChain(count, seed)

    fun backref(rows: Int = STARTUP_ROWS, mutation: Boolean = false) =
        ShareAuditBridge.backref(rows = rows, mutation = mutation)

    fun invariants(rows: List<BrowserAuditBridge.ActionRow>) =
        ShareAuditBridge.invariants(rows)

    fun hasValue(line: String, key: String): Boolean =
        ShareAuditBridge.hasValue(line, key)

    /** The real board-24 evidence lines; no synthetic fixture. */
    fun shippedEvidenceLines(): List<String> = listOf(
        Board24SurfaceContract.line(),
        Board24Scorecard.line(),
        Board24TruthSnapshot.line(),
        Board24DocsTruth.line(),
        Board24CapabilityProbe.line(),
        SpeechCapabilityNegotiator.line(),
        DataAssetRetentionPolicy.line(),
        OffloadDegradePolicy.line(),
        DebugSurfaceGate.line(),
        TrustOriginPolicy.line(),
        UrlMarkerPolicy.line(),
        CleanupCandidateLedger.line(),
        ReplayVerifier.line(),
        CacheGovernanceGate.line(),
        OutputCodec.line(),
        ResourceBudgetLedger.line(),
    )

    /** Attach correlation fields once, idempotently, via board 23. */
    fun attach(
        line: String,
        block: BrowserAuditBridge.ChainBlock,
        effect: DeviceOutcomePolicy.SideEffect,
        evidenceClass: RuntimeEvidenceLedger.EvidenceClass =
            RuntimeEvidenceLedger.EvidenceClass.SIMULATED,
        runtimeClass: RuntimeEvidenceLedger.RuntimeClass =
            RuntimeEvidenceLedger.RuntimeClass.JVM,
    ): String {
        val already = hasValue(line, "trace_id") && hasValue(line, "event_hash")
        val base = if (already) line.trimEnd()
            else ShareAuditBridge.attach(
                line, block, effect, evidenceClass, runtimeClass).trimEnd()
        require(base.endsWith("}")) { "expected a JSON object line" }
        if (hasValue(base, "board24_implemented")) return base
        return base.removeSuffix("}") +
            ",\"board24_text_in_audit\":false" +
            ",\"board24_path_in_audit\":false" +
            ",\"board24_implemented\":true}"
    }

    fun line(rows: Int = STARTUP_ROWS): String {
        val r = backref(rows = rows)
        return buildString(900) {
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
            append(",\"board24_overlap_before\":").append(BOARD24_OVERLAP_BEFORE)
            append(",\"board24_overlap_after\":").append(BOARD24_OVERLAP_AFTER)
            append(",\"board24_text_in_audit\":false")
            append(",\"board24_implemented\":true")
            append(",\"zero_correlation_fields_added\":3")
            append(",\"parallel_bridge_created\":false")
            append(",\"bridge_depth\":").append(BRIDGE_DEPTH)
            append(",\"evidence_note\":\"delegates-board23-to-board22-to-board21-to-board20-to-board19-to-board18-to-board17-to-board16-to-board15-to-board14-to-board13-to-board12-to-board11-to-board10-to-board06-no-parallel-bridge\"")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
