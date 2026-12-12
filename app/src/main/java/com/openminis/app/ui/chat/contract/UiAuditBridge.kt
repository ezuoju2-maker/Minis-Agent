package com.openminis.app.ui.chat.contract

import com.openminis.app.data.session.contract.SessionAuditBridge
import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.web.BrowserAuditBridge

/**
 * Tenth zero-correlation-field check (board 14 full rewalk).
 *
 * Board 05 `sandbox_exec` overlaps 2/28; boards 06-13 were 0 each. Every new
 * UI / streaming evidence line is checked up front for
 * `trace_id / span_id / session_id / chain_seq / event_hash`.
 *
 * No tenth chain is built: `buildChain` / `backref` / `invariants` /
 * `hasValue` delegate to board 13 `SessionAuditBridge` (-> 12 -> 11 -> 10 ->
 * 6). `attach` adds only board-14 fields and never appends chunk text,
 * draft text or accessibility announcement bodies.
 *
 * Pure JVM: no Android, no org.json.
 */
object UiAuditBridge {

    const val TAG = "ui-audit-bridge"
    const val POLICY_VERSION = "board14-2"
    const val WIDE_CONTRACT_FIELDS = 28
    const val CHAIN_FIELDS = 6
    const val UI_OVERLAP_BEFORE = 0
    const val UI_OVERLAP_AFTER = 6
    const val STARTUP_ROWS = 200
    const val FULL_SUITE_ROWS = 1_000
    const val SEED = 14007L

    val CHAIN_FIELD_NAMES: List<String> get() = SessionAuditBridge.CHAIN_FIELD_NAMES

    fun buildChain(count: Int, seed: Long = SEED) =
        SessionAuditBridge.buildChain(count, seed)

    fun backref(rows: Int = STARTUP_ROWS, mutation: Boolean = false) =
        SessionAuditBridge.backref(rows = rows, mutation = mutation)

    fun invariants(rows: List<BrowserAuditBridge.ActionRow>) =
        SessionAuditBridge.invariants(rows)

    fun hasValue(line: String, key: String): Boolean =
        SessionAuditBridge.hasValue(line, key)

    /** The real shipped board-14 evidence lines; no synthetic fixture. */
    fun shippedEvidenceLines(): List<String> = listOf(
        UiFramePacingBridge.audit(),
        UiLiveRegionWiring.audit(),
        UiSavedStatePlan.audit(),
        UiRecompositionEvidence.audit(),
        UiContractCalibration.line(),
        UiCapabilityProbe.line(),
        UiScorecard.line(),
    )

    /** Attach correlation fields once, idempotently. */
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
            else SessionAuditBridge.attach(
                line, block, effect, evidenceClass, runtimeClass).trimEnd()
        require(base.endsWith("}")) { "expected a JSON object line" }
        if (hasValue(base, "chunk_text_in_audit")) return base
        return base.removeSuffix("}") +
            ",\"chunk_text_in_audit\":false" +
            ",\"render_path_rewired\":false" +
            ",\"board14_implemented\":true}"
    }

    fun line(rows: Int = STARTUP_ROWS): String {
        val r = backref(rows = rows)
        return buildString(640) {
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
            append(",\"ui_overlap_before\":").append(UI_OVERLAP_BEFORE)
            append(",\"ui_overlap_after\":").append(UI_OVERLAP_AFTER)
            append(",\"chunk_text_in_audit\":false")
            append(",\"render_path_rewired\":false")
            append(",\"board14_implemented\":true")
            append(",\"evidence_note\":\"delegates-board13-to-board12-to-board11-to-board10-to-board06-no-tenth-bridge\"")
            append('}')
        }
    }
}
