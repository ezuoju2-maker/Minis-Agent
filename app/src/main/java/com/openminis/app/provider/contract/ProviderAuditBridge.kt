package com.openminis.app.provider.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.memory.guard.MemoryAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.web.BrowserAuditBridge

/**
 * Chain bridge for model-access evidence (board 11 full rewalk).
 *
 * Board 05 found `sandbox_exec` overlaps 2 of the 28 wide-event fields; board
 * 06 `web_fetch` 0; board 07 `device-action` 0; board 08 MCP 0; board 09
 * skills 0; board 10 memory 0. Board 11 is the **seventh** instance checked
 * up front: the shipped `provider-slo`, `api-key-pool`,
 * `provider-degradation`, `provider-wire-contract`, `model-access-surface`
 * and `provider-resilience` lines carry no `trace_id / span_id / session_id /
 * chain_seq / event_hash`, and none split `evidence_class` from
 * `runtime_class`.
 *
 * Deliberately does NOT build a seventh bridge: it delegates to board 10's
 * `MemoryAuditBridge`, which itself delegates to board 06's
 * `BrowserAuditBridge`. The only new fields are the two model-specific
 * assertions (`prompt_or_key_in_audit`, `vendor_replay`) plus the explicit
 * board-12 boundary marker.
 *
 * Pure JVM, no Android, no org.json.
 */
object ProviderAuditBridge {

    const val TAG = "provider-audit-bridge"
    const val POLICY_VERSION = "board11-3"
    const val WIDE_CONTRACT_FIELDS = 28
    const val CHAIN_FIELDS = 6
    const val PROVIDER_OVERLAP_BEFORE = 0
    const val PROVIDER_OVERLAP_AFTER = 6
    const val STARTUP_ROWS = 200
    const val FULL_SUITE_ROWS = 1_000
    const val SEED = 11009L

    val CHAIN_FIELD_NAMES: List<String> get() = MemoryAuditBridge.CHAIN_FIELD_NAMES

    fun buildChain(count: Int, seed: Long = SEED) =
        MemoryAuditBridge.buildChain(count, seed)

    fun backref(rows: Int = STARTUP_ROWS, mutation: Boolean = false) =
        MemoryAuditBridge.backref(rows = rows, mutation = mutation)

    fun invariants(rows: List<BrowserAuditBridge.ActionRow>) =
        MemoryAuditBridge.invariants(rows)

    fun hasValue(line: String, key: String): Boolean =
        MemoryAuditBridge.hasValue(line, key)

    fun rowFor(
        block: BrowserAuditBridge.ChainBlock,
        effect: DeviceOutcomePolicy.SideEffect,
        evidenceClass: RuntimeEvidenceLedger.EvidenceClass =
            RuntimeEvidenceLedger.EvidenceClass.SIMULATED,
        runtimeClass: RuntimeEvidenceLedger.RuntimeClass =
            RuntimeEvidenceLedger.RuntimeClass.JVM,
    ): BrowserAuditBridge.ActionRow =
        MemoryAuditBridge.rowFor(block, effect, evidenceClass, runtimeClass)

    /** Five real shipped provider evidence lines; no synthetic fixture line. */
    fun shippedEvidenceLines(): List<String> = listOf(
        ModelAccessSurfaceContract.line(),
        ProviderWireContract.audit(),
        ProviderResilience.audit(),
        ProviderSloMonitor.line(ProviderSloMonitor.snapshot("board11-probe")),
        ApiKeyPool.line(ApiKeyPool.snapshot("board11-probe")),
    )

    /**
     * Attach correlation fields to an existing NDJSON line. Prompt bodies,
     * API keys, URLs and vendor response text are never appended.
     */
    fun attach(
        line: String,
        block: BrowserAuditBridge.ChainBlock,
        effect: DeviceOutcomePolicy.SideEffect,
        evidenceClass: RuntimeEvidenceLedger.EvidenceClass =
            RuntimeEvidenceLedger.EvidenceClass.SIMULATED,
        runtimeClass: RuntimeEvidenceLedger.RuntimeClass =
            RuntimeEvidenceLedger.RuntimeClass.JVM,
    ): String {
        // Idempotent: attaching an already-correlated line must not add a
        // second set of chain fields (the same failure mode as a duplicate
        // event_hash in boards 06-10).
        val already = hasValue(line, "trace_id") && hasValue(line, "event_hash")
        val base = if (already) {
            line.trimEnd()
        } else {
            MemoryAuditBridge.attach(
                line, block, effect, evidenceClass, runtimeClass).trimEnd()
        }
        require(base.endsWith("}")) { "expected a JSON object line" }
        if (hasValue(base, "prompt_or_key_in_audit")) return base
        return base.removeSuffix("}") +
            ",\"prompt_or_key_in_audit\":false" +
            ",\"vendor_replay\":false" +
            ",\"board12_contract_only\":true}"
    }

    fun line(rows: Int = STARTUP_ROWS): String {
        val r = MemoryAuditBridge.backref(rows = rows)
        return buildString(560) {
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
            append(",\"provider_overlap_before\":").append(PROVIDER_OVERLAP_BEFORE)
            append(",\"provider_overlap_after\":").append(PROVIDER_OVERLAP_AFTER)
            append(",\"prompt_or_key_in_audit\":false")
            append(",\"vendor_replay\":false")
            append(",\"board12_contract_only\":true")
            append(",\"evidence_note\":\"delegates-board10-MemoryAuditBridge-to-board06-chain-no-seventh-bridge\"")
            append('}')
        }
    }
}
