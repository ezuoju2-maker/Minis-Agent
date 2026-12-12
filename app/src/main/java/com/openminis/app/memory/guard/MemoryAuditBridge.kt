package com.openminis.app.memory.guard

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.mcp.McpAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.web.BrowserAuditBridge

/**
 * Chain bridge for memory events (board 10 full rewalk).
 *
 * Board 05 found `sandbox_exec` overlaps 2 of the 28 wide-event fields; board
 * 06 `web_fetch` 0; board 07 `device-action` 0; board 08 MCP 0; board 09
 * skills 0. Board 10 is the **sixth** instance checked up front: the shipped
 * `MemoryWritePolicy.line()`, `MemoryIngressGuard.line()` /
 * `MemoryIngressGuard.audit()` and `MemorySurfaceContract.line()` carry no
 * `trace_id / span_id / session_id / chain_seq / event_hash`, and none split
 * `evidence_class` from `runtime_class`. `EXCEPTIONS.md` section P admits
 * memory provenance still lives in the same JSONL that can be poisoned and
 * never reaches `AuditChain`.
 *
 * Reuses board-06 `BrowserAuditBridge` chain blocks and the 1,000-row
 * bidirectional unique back-reference, board-05 `RuntimeEvidenceLedger`
 * enums, board-07 `DeviceOutcomePolicy.SideEffect`, and board-08
 * `McpAuditBridge.hasValue` (a null-valued key counts as MISSING). `attach()`
 * adds the correlation fields to an already-serialised line exactly once.
 *
 * This is a bridge contract, not a collapse of the four legacy memory log
 * lines into one production entry point; that collapse remains an open item
 * in `EXCEPTIONS.md`.
 *
 * Pure JVM, no Android, no org.json.
 */
object MemoryAuditBridge {

    const val TAG = "memory-audit-bridge"
    const val POLICY_VERSION = "board10-3"
    const val WIDE_CONTRACT_FIELDS = 28
    const val CHAIN_FIELDS = 6
    const val MEMORY_OVERLAP_BEFORE = 0
    const val MEMORY_OVERLAP_AFTER = 6
    const val STARTUP_ROWS = 200
    const val FULL_SUITE_ROWS = 1_000
    const val SEED = 10097L

    val CHAIN_FIELD_NAMES: List<String> get() = BrowserAuditBridge.CHAIN_FIELD_NAMES

    fun buildChain(count: Int, seed: Long = SEED) =
        BrowserAuditBridge.buildChain(count, seed)

    fun backref(rows: Int = STARTUP_ROWS, mutation: Boolean = false) =
        BrowserAuditBridge.backref(rows = rows, seed = SEED, mutation = mutation)

    fun invariants(rows: List<BrowserAuditBridge.ActionRow>) =
        BrowserAuditBridge.invariants(rows)

    /** Reuse the board-08 local implementation; board-06's own is private. */
    fun hasValue(line: String, key: String): Boolean = McpAuditBridge.hasValue(line, key)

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

    /**
     * Attach correlation fields to an existing NDJSON line. Memory bodies
     * and secrets are never appended — only ids, hashes and class tags.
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
        require(line.trimEnd().endsWith("}")) { "expected a JSON object line" }
        val base = line.trimEnd().removeSuffix("}")
        val row = rowFor(block, effect, evidenceClass, runtimeClass)
        return buildString(base.length + 340) {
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
            append(",\"body_or_secret_in_audit\":false")
            append('}')
        }
    }

    fun line(rows: Int = STARTUP_ROWS): String {
        val r = backref(rows = rows)
        return buildString(500) {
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
            append(",\"memory_overlap_before\":").append(MEMORY_OVERLAP_BEFORE)
            append(",\"memory_overlap_after\":").append(MEMORY_OVERLAP_AFTER)
            append(",\"body_or_secret_in_audit\":false")
            append(",\"evidence_note\":\"reuses-BrowserAuditBridge-chain-and-McpAuditBridge-hasValue-jvm-only\"")
            append('}')
        }
    }
}
