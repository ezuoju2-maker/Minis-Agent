package com.openminis.app.diagnostics.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.distribution.contract.DistributionAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.web.BrowserAuditBridge

/**
 * Sixteenth zero-correlation-field check (board 20 full rewalk).
 *
 * Board 05 `sandbox_exec` overlaps 2/28; boards 06-19 were 0 each before
 * their bridges. Every new diagnostics evidence line is checked up front for
 * `trace_id / span_id / session_id / chain_seq / event_hash`.
 *
 * No parallel sixteenth chain is built: everything delegates to board 19
 * `DistributionAuditBridge` (-> 18 -> 17 -> 16 -> 15 -> 14 -> 13 -> 12
 * -> 11 -> 10 -> 6). `attach` only appends board-20 fields and never emits
 * a path, a credential, a sample or a hash.
 *
 * Pure JVM: no Android, no org.json.
 */
object DiagnosticsAuditBridge {

    const val TAG = "diagnostics-audit-bridge"
    const val POLICY_VERSION = "board20-2"
    const val WIDE_CONTRACT_FIELDS = 29
    const val CHAIN_FIELDS = 6
    const val DIAGNOSTICS_OVERLAP_BEFORE = 0
    const val DIAGNOSTICS_OVERLAP_AFTER = 6
    const val STARTUP_ROWS = 200
    const val FULL_SUITE_ROWS = 1_000
    const val SEED = 20013L

    val CHAIN_FIELD_NAMES: List<String> get() =
        DistributionAuditBridge.CHAIN_FIELD_NAMES

    fun buildChain(count: Int, seed: Long = SEED) =
        DistributionAuditBridge.buildChain(count, seed)

    fun backref(rows: Int = STARTUP_ROWS, mutation: Boolean = false) =
        DistributionAuditBridge.backref(rows = rows, mutation = mutation)

    fun invariants(rows: List<BrowserAuditBridge.ActionRow>) =
        DistributionAuditBridge.invariants(rows)

    fun hasValue(line: String, key: String): Boolean =
        DistributionAuditBridge.hasValue(line, key)

    /** The real board-20 evidence lines; no synthetic fixture. */
    fun shippedEvidenceLines(): List<String> = listOf(
        EvidenceFieldGate.line(),
        RedactionMutationCorpus.line(),
        TraceReverseIndex.line(),
        AuditRotationLinker.line(),
        DiagnosticsDocsTruth.line(),
        MetricRegistryLite.line(),
        SloDenominatorModel.line(),
        DiagnosticsCapabilityProbe.line(),
        DiagnosticsScorecard.line(),
    )

    /** Attach correlation fields once, idempotently, via board 19. */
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
            else DistributionAuditBridge.attach(
                line, block, effect, evidenceClass, runtimeClass).trimEnd()
        require(base.endsWith("}")) { "expected a JSON object line" }
        if (hasValue(base, "board20_implemented")) return base
        return base.removeSuffix("}") +
            ",\"diagnostics_path_in_audit\":false" +
            ",\"board20_implemented\":true}"
    }

    fun line(rows: Int = STARTUP_ROWS): String {
        val r = backref(rows = rows)
        return buildString(700) {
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
            append(",\"diagnostics_overlap_before\":").append(DIAGNOSTICS_OVERLAP_BEFORE)
            append(",\"diagnostics_overlap_after\":").append(DIAGNOSTICS_OVERLAP_AFTER)
            append(",\"diagnostics_path_in_audit\":false")
            append(",\"board20_implemented\":true")
            append(",\"evidence_note\":\"delegates-board19-to-board18-to-board17-to-board16-to-board15-to-board14-to-board13-to-board12-to-board11-to-board10-to-board06-no-parallel-bridge\"")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
