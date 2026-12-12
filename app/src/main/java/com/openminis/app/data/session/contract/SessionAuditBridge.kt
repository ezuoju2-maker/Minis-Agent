package com.openminis.app.data.session.contract

import com.openminis.app.account.contract.AccountAuditBridge
import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.web.BrowserAuditBridge

/**
 * Ninth zero-correlation-field check (board 13 full rewalk).
 *
 * Board 05 `sandbox_exec` overlaps 2/28; boards 06-12 were 0, 0, 0, 0, 0,
 * 0, 0 respectively. Every new session-persistence evidence line is checked
 * up front for `trace_id / span_id / session_id / chain_seq / event_hash`.
 *
 * No ninth chain is built: `buildChain` / `backref` / `invariants` /
 * `hasValue` delegate to board 12 `AccountAuditBridge`, which delegates to
 * boards 11 -> 10 -> 06. `attach` adds only board-13 fields and never
 * appends message text, parts_json or fingerprint payloads.
 *
 * Pure JVM: no Android, no org.json.
 */
object SessionAuditBridge {

    const val TAG = "session-audit-bridge"
    const val POLICY_VERSION = "board13-2"
    const val WIDE_CONTRACT_FIELDS = 28
    const val CHAIN_FIELDS = 6
    const val SESSION_OVERLAP_BEFORE = 0
    const val SESSION_OVERLAP_AFTER = 6
    const val STARTUP_ROWS = 200
    const val FULL_SUITE_ROWS = 1_000
    const val SEED = 13007L

    val CHAIN_FIELD_NAMES: List<String> get() = AccountAuditBridge.CHAIN_FIELD_NAMES

    fun buildChain(count: Int, seed: Long = SEED) =
        AccountAuditBridge.buildChain(count, seed)

    fun backref(rows: Int = STARTUP_ROWS, mutation: Boolean = false) =
        AccountAuditBridge.backref(rows = rows, mutation = mutation)

    fun invariants(rows: List<BrowserAuditBridge.ActionRow>) =
        AccountAuditBridge.invariants(rows)

    fun hasValue(line: String, key: String): Boolean =
        AccountAuditBridge.hasValue(line, key)

    /** The real shipped board-13 evidence lines; no synthetic fixture. */
    fun shippedEvidenceLines(): List<String> = listOf(
        SessionWriteGate.audit(),
        SessionRequestReconstructionGate.audit(),
        SessionDurabilityPlan.line(),
        SessionForkLineage.audit(),
        SessionRetentionPolicy.audit(),
        SessionReplicaCarrier.line(),
        SessionContractCalibration.line(),
        SessionCapabilityProbe.line(),
        SessionScorecard.line(),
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
            else AccountAuditBridge.attach(
                line, block, effect, evidenceClass, runtimeClass).trimEnd()
        require(base.endsWith("}")) { "expected a JSON object line" }
        if (hasValue(base, "message_text_in_audit")) return base
        return base.removeSuffix("}") +
            ",\"message_text_in_audit\":false" +
            ",\"session_sql_executed\":false" +
            ",\"board13_implemented\":true}"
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
            append(",\"session_overlap_before\":").append(SESSION_OVERLAP_BEFORE)
            append(",\"session_overlap_after\":").append(SESSION_OVERLAP_AFTER)
            append(",\"message_text_in_audit\":false")
            append(",\"session_sql_executed\":false")
            append(",\"board13_implemented\":true")
            append(",\"evidence_note\":\"delegates-board12-to-board11-to-board10-to-board06-no-ninth-bridge\"")
            append('}')
        }
    }
}
