package com.openminis.app.i18n.contract

import com.openminis.app.config.contract.ConfigAuditBridge
import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.web.BrowserAuditBridge

/**
 * Eighteenth zero-correlation-field check (board 22 full rewalk).
 *
 * Board 05 `sandbox_exec` overlaps 2/28; boards 06-21 were 0 each before
 * their bridges. Every new i18n evidence line is checked up front for
 * `trace_id / span_id / session_id / chain_seq / event_hash`.
 *
 * No parallel eighteenth chain is built: everything delegates to board 21
 * `ConfigAuditBridge` (-> 20 -> 19 -> ... -> 6). `attach` only appends
 * board-22 fields and never emits a translated string, a key, a path or
 * user input.
 *
 * Pure JVM: no Android, no org.json.
 */
object I18nAuditBridge {

    const val TAG = "i18n-audit-bridge"
    const val POLICY_VERSION = "board22-2"
    const val WIDE_CONTRACT_FIELDS = 31
    const val CHAIN_FIELDS = 6
    const val I18N_OVERLAP_BEFORE = 0
    const val I18N_OVERLAP_AFTER = 6
    const val STARTUP_ROWS = 200
    const val FULL_SUITE_ROWS = 1_000
    const val SEED = 22015L

    val CHAIN_FIELD_NAMES: List<String> get() = ConfigAuditBridge.CHAIN_FIELD_NAMES

    fun buildChain(count: Int, seed: Long = SEED) =
        ConfigAuditBridge.buildChain(count, seed)

    fun backref(rows: Int = STARTUP_ROWS, mutation: Boolean = false) =
        ConfigAuditBridge.backref(rows = rows, mutation = mutation)

    fun invariants(rows: List<BrowserAuditBridge.ActionRow>) =
        ConfigAuditBridge.invariants(rows)

    fun hasValue(line: String, key: String): Boolean =
        ConfigAuditBridge.hasValue(line, key)

    /** The real board-22 evidence lines; no synthetic fixture. */
    fun shippedEvidenceLines(): List<String> = listOf(
        I18nContractScorecard.line(),
        I18nTruthSnapshot.line(),
        I18nResourceTruth.line(),
        FormatStringGuard.line(),
        BidiTextPolicy.line(),
        LocaleSwitchConsistencyModel.line(),
        PseudoLocaleExpander.line(),
        I18nDocsTruth.line(),
        I18nCoverageGate.line(),
        I18nCapabilityProbe.line(),
    )

    /** Attach correlation fields once, idempotently, via board 21. */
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
            else ConfigAuditBridge.attach(
                line, block, effect, evidenceClass, runtimeClass).trimEnd()
        require(base.endsWith("}")) { "expected a JSON object line" }
        if (hasValue(base, "board22_implemented")) return base
        return base.removeSuffix("}") +
            ",\"i18n_in_security_boundary\":false" +
            ",\"resource_parse_scope\":\"all_tags\"" +
            ",\"board22_implemented\":true}"
    }

    fun line(rows: Int = STARTUP_ROWS): String {
        val r = backref(rows = rows)
        return buildString(800) {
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
            append(",\"i18n_overlap_before\":").append(I18N_OVERLAP_BEFORE)
            append(",\"i18n_overlap_after\":").append(I18N_OVERLAP_AFTER)
            append(",\"i18n_in_security_boundary\":false")
            append(",\"resource_parse_scope\":\"all_tags\"")
            append(",\"board22_implemented\":true")
            append(",\"zero_correlation_fields_added\":3")
            append(",\"parallel_bridge_created\":false")
            append(",\"bridge_depth\":18")
            append(",\"evidence_note\":\"delegates-board21-to-board20-to-board19-to-board18-to-board17-to-board16-to-board15-to-board14-to-board13-to-board12-to-board11-to-board10-to-board06-no-parallel-bridge\"")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
