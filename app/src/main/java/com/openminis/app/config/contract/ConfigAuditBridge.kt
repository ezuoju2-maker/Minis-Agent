package com.openminis.app.config.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.diagnostics.contract.DiagnosticsAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.web.BrowserAuditBridge

/**
 * Seventeenth zero-correlation-field check (board 21 full rewalk).
 *
 * Board 05 `sandbox_exec` overlaps 2/28; boards 06-20 were 0 each before
 * their bridges. Every new configuration evidence line is checked up front
 * for `trace_id / span_id / session_id / chain_seq / event_hash`.
 *
 * No parallel seventeenth chain is built: everything delegates to board 20
 * `DiagnosticsAuditBridge` (-> 19 -> 18 -> 17 -> 16 -> 15 -> 14 -> 13
 * -> 12 -> 11 -> 10 -> 6). `attach` only appends board-21 fields and never
 * emits a path, a credential, a sample or a hash.
 *
 * Pure JVM: no Android, no org.json.
 */
object ConfigAuditBridge {

    const val TAG = "config-audit-bridge"
    const val POLICY_VERSION = "board21-2"
    const val WIDE_CONTRACT_FIELDS = 30
    const val CHAIN_FIELDS = 6
    const val CONFIG_OVERLAP_BEFORE = 0
    const val CONFIG_OVERLAP_AFTER = 6
    const val STARTUP_ROWS = 200
    const val FULL_SUITE_ROWS = 1_000
    const val SEED = 21015L

    val CHAIN_FIELD_NAMES: List<String> get() =
        DiagnosticsAuditBridge.CHAIN_FIELD_NAMES

    fun buildChain(count: Int, seed: Long = SEED) =
        DiagnosticsAuditBridge.buildChain(count, seed)

    fun backref(rows: Int = STARTUP_ROWS, mutation: Boolean = false) =
        DiagnosticsAuditBridge.backref(rows = rows, mutation = mutation)

    fun invariants(rows: List<BrowserAuditBridge.ActionRow>) =
        DiagnosticsAuditBridge.invariants(rows)

    fun hasValue(line: String, key: String): Boolean =
        DiagnosticsAuditBridge.hasValue(line, key)

    /** The real board-21 evidence lines; no synthetic fixture. */
    fun shippedEvidenceLines(): List<String> = listOf(
        ConfigContractScorecard.line(),
        TaskBudgetPolicy.line(),
        ConfigSourcePrecedenceTable.line(),
        ConfigEpochStore.line(),
        ConfigDriftVerifier.line(),
        SecretKeyClassifier.line(),
        ConfigIntegrityVerifier.line(),
        ConfigWriteDurabilityPolicy.line(),
        ConfigDocsTruth.line(),
        ConfigCapabilityProbe.line(),
    )

    /** Attach correlation fields once, idempotently, via board 20. */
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
            else DiagnosticsAuditBridge.attach(
                line, block, effect, evidenceClass, runtimeClass).trimEnd()
        require(base.endsWith("}")) { "expected a JSON object line" }
        if (hasValue(base, "board21_implemented")) return base
        return base.removeSuffix("}") +
            ",\"config_path_in_audit\":false" +
            ",\"config_epoch_in_audit\":false" +
            ",\"board21_implemented\":true}"
    }

    fun line(rows: Int = STARTUP_ROWS): String {
        val r = backref(rows = rows)
        return buildString(760) {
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
            append(",\"config_overlap_before\":").append(CONFIG_OVERLAP_BEFORE)
            append(",\"config_overlap_after\":").append(CONFIG_OVERLAP_AFTER)
            append(",\"config_path_in_audit\":false")
            append(",\"config_epoch_in_audit\":false")
            append(",\"board21_implemented\":true")
            append(",\"zero_correlation_fields_added\":3")
            append(",\"parallel_bridge_created\":false")
            append(",\"bridge_depth\":17")
            append(",\"evidence_note\":\"delegates-board20-to-board19-to-board18-to-board17-to-board16-to-board15-to-board14-to-board13-to-board12-to-board11-to-board10-to-board06-no-parallel-bridge\"")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
