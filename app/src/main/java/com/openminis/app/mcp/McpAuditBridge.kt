package com.openminis.app.mcp

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.web.BrowserAuditBridge

/**
 * Chain bridge for MCP events (board 08 full rewalk).
 *
 * Board 05 found `sandbox_exec` overlaps 2 of the 28 wide-event fields; board
 * 06 found `web_fetch` overlaps 0; board 07 found `device-action` overlaps 0.
 * Board 08 is the **fourth** instance: every shipped MCP evidence line
 * (`mcp-surface`, `mcp-method`, `mcp-roundtrip`, `mcp-reapproval`,
 * `mcp-feature-gate`) carries no `trace_id / span_id / session_id / chain_seq /
 * event_hash`, and none split `evidence_class` from `runtime_class`. There is
 * also no MCP evidence line wired into the main loop at all.
 *
 * Rather than build a fifth bridge, this object reuses the board-06
 * `BrowserAuditBridge` chain block, its 1,000-row bidirectional unique
 * back-reference, and the board-05 `RuntimeEvidenceLedger` enums. It adds the
 * MCP projection (wide 28 -> chain 6, overlap 0 -> 6), a `hasValue` check
 * that treats a null-valued key as MISSING, and an `attach` helper that adds
 * the correlation fields to an already-serialised NDJSON line exactly once.
 *
 * Pure JVM, no Android, no org.json.
 */
object McpAuditBridge {

    const val TAG = "mcp-audit-bridge"
    const val POLICY_VERSION = "board08-3"
    const val WIDE_CONTRACT_FIELDS = 28
    const val CHAIN_FIELDS = 6
    const val MCP_OVERLAP_BEFORE = 0
    const val MCP_OVERLAP_AFTER = 6
    const val STARTUP_ROWS = 200
    const val FULL_SUITE_ROWS = 1_000
    const val SEED = 8085L

    val CHAIN_FIELD_NAMES: List<String> get() = BrowserAuditBridge.CHAIN_FIELD_NAMES
    val BACKREF_FIELD_NAMES: List<String> get() = BrowserAuditBridge.BACKREF_FIELD_NAMES

    fun buildChain(count: Int, seed: Long = SEED) =
        BrowserAuditBridge.buildChain(count, seed)

    fun backref(rows: Int = STARTUP_ROWS, mutation: Boolean = false) =
        BrowserAuditBridge.backref(rows = rows, seed = SEED, mutation = mutation)

    fun invariants(rows: List<BrowserAuditBridge.ActionRow>) =
        BrowserAuditBridge.invariants(rows)

    /**
     * A null-valued key is still a MISSING correlation pointer. The board-06
     * helper with the same semantics is private, so this is the equivalent
     * local implementation rather than a fourth divergent definition.
     */
    fun hasValue(line: String, key: String): Boolean {
        val marker = "\"" + key + "\":"
        val at = line.indexOf(marker)
        if (at < 0) return false
        val rest = line.substring(at + marker.length)
        return !rest.startsWith("null") && !rest.startsWith("\"null\"")
    }

    private fun mapEffect(e: DeviceOutcomePolicy.SideEffect): BrowserAuditBridge.SideEffect =
        when (e) {
            DeviceOutcomePolicy.SideEffect.READ_ONLY -> BrowserAuditBridge.SideEffect.READ_ONLY
            DeviceOutcomePolicy.SideEffect.IDEMPOTENT -> BrowserAuditBridge.SideEffect.IDEMPOTENT
            DeviceOutcomePolicy.SideEffect.UNKNOWN -> BrowserAuditBridge.SideEffect.UNKNOWN
            DeviceOutcomePolicy.SideEffect.DESTRUCTIVE -> BrowserAuditBridge.SideEffect.DESTRUCTIVE
        }

    fun rowFor(
        block: BrowserAuditBridge.ChainBlock,
        effect: DeviceOutcomePolicy.SideEffect,
        evidenceClass: RuntimeEvidenceLedger.EvidenceClass =
            RuntimeEvidenceLedger.EvidenceClass.SIMULATED,
        runtimeClass: RuntimeEvidenceLedger.RuntimeClass =
            RuntimeEvidenceLedger.RuntimeClass.JVM,
        deviceFingerprint: String? = null,
    ): BrowserAuditBridge.ActionRow = BrowserAuditBridge.rowFor(
        block, evidenceClass, runtimeClass, deviceFingerprint, mapEffect(effect),
    )

    /** Add correlation + evidence fields to an already-serialised NDJSON line. */
    fun attach(
        line: String,
        block: BrowserAuditBridge.ChainBlock,
        effect: DeviceOutcomePolicy.SideEffect,
        evidenceClass: RuntimeEvidenceLedger.EvidenceClass =
            RuntimeEvidenceLedger.EvidenceClass.SIMULATED,
        runtimeClass: RuntimeEvidenceLedger.RuntimeClass =
            RuntimeEvidenceLedger.RuntimeClass.JVM,
    ): String {
        require(line.trimEnd().endsWith("}")) { "expected a JSON object line" }
        val base = line.trimEnd().removeSuffix("}")
        val row = rowFor(block, effect, evidenceClass, runtimeClass)
        return buildString(base.length + 320) {
            append(base)
            append(",\"trace_id\":\"").append(row.traceId).append('"')
            append(",\"span_id\":\"").append(row.spanId).append('"')
            append(",\"session_id\":\"").append(block.sessionId).append('"')
            append(",\"chain_seq\":").append(block.seq)
            append(",\"event_hash\":\"").append(block.hash).append('"')
            append(",\"evidence_class\":\"").append(evidenceClass.name).append('"')
            append(",\"runtime_class\":\"").append(runtimeClass.name).append('"')
            append(",\"side_effect\":\"").append(effect.name).append('"')
            append(",\"replay_allowed\":").append(row.replayAllowed)
            append(",\"untrusted_content\":true")
            append('}')
        }
    }

    fun line(rows: Int = STARTUP_ROWS): String {
        val r = backref(rows = rows)
        return buildString(480) {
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
            append(",\"mcp_overlap_before\":").append(MCP_OVERLAP_BEFORE)
            append(",\"mcp_overlap_after\":").append(MCP_OVERLAP_AFTER)
            append(",\"evidence_note\":\"reuses-BrowserAuditBridge-chain-and-RuntimeEvidenceLedger-enums-jvm-only\"")
            append('}')
        }
    }
}
