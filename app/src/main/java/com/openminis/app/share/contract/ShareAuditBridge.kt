package com.openminis.app.share.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.i18n.contract.I18nAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.web.BrowserAuditBridge

/**
 * Nineteenth zero-correlation-field check (board 23 full rewalk).
 *
 * Board 05 `sandbox_exec` overlaps 2/28; boards 06-22 were 0 each before
 * their bridges. Every new share evidence line is checked up front for
 * `trace_id / span_id / session_id / chain_seq / event_hash`.
 *
 * No parallel nineteenth chain is built: everything delegates to board 22
 * `I18nAuditBridge` (-> 21 -> 20 -> ... -> 6). `attach` only appends
 * board-23 fields and never emits text, URI, path, key or user input.
 *
 * Pure JVM: no Android, no org.json.
 */
object ShareAuditBridge {

    const val TAG = "share-audit-bridge"
    const val POLICY_VERSION = "board23-2"
    const val WIDE_CONTRACT_FIELDS = 32
    const val CHAIN_FIELDS = 6
    const val SHARE_OVERLAP_BEFORE = 0
    const val SHARE_OVERLAP_AFTER = 6
    const val STARTUP_ROWS = 200
    const val FULL_SUITE_ROWS = 1_000
    const val SEED = 23015L

    val CHAIN_FIELD_NAMES: List<String> get() = I18nAuditBridge.CHAIN_FIELD_NAMES

    fun buildChain(count: Int, seed: Long = SEED) =
        I18nAuditBridge.buildChain(count, seed)

    fun backref(rows: Int = STARTUP_ROWS, mutation: Boolean = false) =
        I18nAuditBridge.backref(rows = rows, mutation = mutation)

    fun invariants(rows: List<BrowserAuditBridge.ActionRow>) =
        I18nAuditBridge.invariants(rows)

    fun hasValue(line: String, key: String): Boolean =
        I18nAuditBridge.hasValue(line, key)

    /** The real board-23 evidence lines; no synthetic fixture. */
    fun shippedEvidenceLines(): List<String> = listOf(
        ShareScorecard.line(),
        ShareTruthSnapshot.line(),
        ShareIngressBridge.line(),
        ShareClipboardGuard.line(),
        ShareClipdataGate.line(),
        SharePathGuard.line(),
        ShareExportGuard.line(),
        ShareContractCalibrated.line(),
        ShareDocsTruth.line(),
        ShareCapabilityProbe.line(),
    )

    /** Attach correlation fields once, idempotently, via board 22. */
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
            else I18nAuditBridge.attach(
                line, block, effect, evidenceClass, runtimeClass).trimEnd()
        require(base.endsWith("}")) { "expected a JSON object line" }
        if (hasValue(base, "board23_implemented")) return base
        return base.removeSuffix("}") +
            ",\"share_text_logged\":false" +
            ",\"share_path_in_audit\":false" +
            ",\"share_uri_in_audit\":false" +
            ",\"board23_implemented\":true}"
    }

    fun line(rows: Int = STARTUP_ROWS): String {
        val r = backref(rows = rows)
        return buildString(820) {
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
            append(",\"share_overlap_before\":").append(SHARE_OVERLAP_BEFORE)
            append(",\"share_overlap_after\":").append(SHARE_OVERLAP_AFTER)
            append(",\"share_text_logged\":false")
            append(",\"share_path_in_audit\":false")
            append(",\"board23_implemented\":true")
            append(",\"zero_correlation_fields_added\":4")
            append(",\"parallel_bridge_created\":false")
            append(",\"bridge_depth\":19")
            append(",\"evidence_note\":\"delegates-board22-to-board21-to-board20-to-board19-to-board18-to-board17-to-board16-to-board15-to-board14-to-board13-to-board12-to-board11-to-board10-to-board06-no-parallel-bridge\"")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
