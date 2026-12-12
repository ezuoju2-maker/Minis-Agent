package com.openminis.app.i18n.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.ui.chat.contract.UiAuditBridge
import com.openminis.app.web.BrowserAuditBridge

/**
 * Eleventh zero-correlation-field check (board 15 full rewalk).
 *
 * Board 05 `sandbox_exec` overlaps 2/28; boards 06-14 were 0 each before
 * their bridges. Every new language evidence line is checked up front for
 * `trace_id / span_id / session_id / chain_seq / event_hash`.
 *
 * No eleventh chain is built: `buildChain` / `backref` / `invariants` /
 * `hasValue` delegate to board 14 `UiAuditBridge` (-> 13 -> 12 -> 11 -> 10
 * -> 6). `attach` adds only board-15 fields and never appends answer text,
 * user text, SOUL body or any detected-language payload.
 *
 * Pure JVM: no Android, no org.json.
 */
object LanguageAuditBridge {

    const val TAG = "language-audit-bridge"
    const val POLICY_VERSION = "board15-2"
    const val WIDE_CONTRACT_FIELDS = 28
    const val CHAIN_FIELDS = 6
    const val LANGUAGE_OVERLAP_BEFORE = 0
    const val LANGUAGE_OVERLAP_AFTER = 6
    const val STARTUP_ROWS = 200
    const val FULL_SUITE_ROWS = 1_000
    const val SEED = 15007L

    val CHAIN_FIELD_NAMES: List<String> get() = UiAuditBridge.CHAIN_FIELD_NAMES

    fun buildChain(count: Int, seed: Long = SEED) =
        UiAuditBridge.buildChain(count, seed)

    fun backref(rows: Int = STARTUP_ROWS, mutation: Boolean = false) =
        UiAuditBridge.backref(rows = rows, mutation = mutation)

    fun invariants(rows: List<BrowserAuditBridge.ActionRow>) =
        UiAuditBridge.invariants(rows)

    fun hasValue(line: String, key: String): Boolean =
        UiAuditBridge.hasValue(line, key)

    /** The real shipped board-15 evidence lines; no synthetic fixture. */
    fun shippedEvidenceLines(): List<String> = listOf(
        ReplyLanguageVerifier.audit(),
        ReplyLanguagePolicyGuard.line(),
        BidiDirectionPolicy.audit(),
        ReplyLanguageCatalog.audit(),
        ScriptProfileSampler.audit(),
        LanguageContractCalibration.line(),
        LanguageCapabilityProbe.line(),
        LanguageScorecard.line(),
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
            else UiAuditBridge.attach(
                line, block, effect, evidenceClass, runtimeClass).trimEnd()
        require(base.endsWith("}")) { "expected a JSON object line" }
        if (hasValue(base, "answer_text_in_audit") &&
            hasValue(base, "board15_implemented")) return base
        return base.removeSuffix("}") +
            ",\"answer_text_in_audit\":false" +
            ",\"language_in_security_boundary\":false" +
            ",\"board15_implemented\":true}"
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
            append(",\"language_overlap_before\":").append(LANGUAGE_OVERLAP_BEFORE)
            append(",\"language_overlap_after\":").append(LANGUAGE_OVERLAP_AFTER)
            append(",\"answer_text_in_audit\":false")
            append(",\"language_in_security_boundary\":false")
            append(",\"board15_implemented\":true")
            append(",\"evidence_note\":\"delegates-board14-to-board13-to-board12-to-board11-to-board10-to-board06-no-eleventh-bridge\"")
            append('}')
        }
    }
}
