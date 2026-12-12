package com.openminis.app.scheduled.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.i18n.contract.LanguageAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.web.BrowserAuditBridge

/**
 * Twelfth zero-correlation-field check (board 16 full rewalk).
 *
 * Board 05 `sandbox_exec` overlaps 2/28; boards 06-15 were 0 each before
 * their bridges. Every new scheduled-task evidence line is checked up front
 * for `trace_id / span_id / session_id / chain_seq / event_hash`.
 *
 * No twelfth chain is built: `buildChain` / `backref` / `invariants` /
 * `hasValue` delegate to board 15 `LanguageAuditBridge` (-> 14 -> 13 -> 12
 * -> 11 -> 10 -> 6). `attach` adds only board-16 fields and never appends
 * task labels, prompts, previews or session ids.
 *
 * Pure JVM: no Android, no org.json.
 */
object ScheduledAuditBridge {

    const val TAG = "scheduled-audit-bridge"
    const val POLICY_VERSION = "board16-2"
    const val WIDE_CONTRACT_FIELDS = 28
    const val CHAIN_FIELDS = 6
    const val SCHEDULED_OVERLAP_BEFORE = 0
    const val SCHEDULED_OVERLAP_AFTER = 6
    const val STARTUP_ROWS = 200
    const val FULL_SUITE_ROWS = 1_000
    const val SEED = 16007L

    val CHAIN_FIELD_NAMES: List<String> get() = LanguageAuditBridge.CHAIN_FIELD_NAMES

    fun buildChain(count: Int, seed: Long = SEED) =
        LanguageAuditBridge.buildChain(count, seed)

    fun backref(rows: Int = STARTUP_ROWS, mutation: Boolean = false) =
        LanguageAuditBridge.backref(rows = rows, mutation = mutation)

    fun invariants(rows: List<BrowserAuditBridge.ActionRow>) =
        LanguageAuditBridge.invariants(rows)

    fun hasValue(line: String, key: String): Boolean =
        LanguageAuditBridge.hasValue(line, key)

    /** The real shipped board-16 evidence lines; no synthetic fixture. */
    fun shippedEvidenceLines(): List<String> = listOf(
        ScheduledRunOutcomePolicy.audit(),
        MisfireLedger.audit(),
        ScheduledZonePolicy.audit(),
        RRuleLiteExpander.audit(),
        ScheduleSloProbe.line(),
        ScheduledContractCalibration.line(),
        ScheduledCapabilityProbe.line(),
        ScheduledScorecard.line(),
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
            else LanguageAuditBridge.attach(
                line, block, effect, evidenceClass, runtimeClass).trimEnd()
        require(base.endsWith("}")) { "expected a JSON object line" }
        if (hasValue(base, "board16_implemented")) return base
        return base.removeSuffix("}") +
            ",\"task_label_in_audit\":false" +
            ",\"board16_implemented\":true}"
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
            append(",\"scheduled_overlap_before\":").append(SCHEDULED_OVERLAP_BEFORE)
            append(",\"scheduled_overlap_after\":").append(SCHEDULED_OVERLAP_AFTER)
            append(",\"task_label_in_audit\":false")
            append(",\"board16_implemented\":true")
            append(",\"evidence_note\":\"delegates-board15-to-board14-to-board13-to-board12-to-board11-to-board10-to-board06-no-twelfth-bridge\"")
            append('}')
        }
    }
}
