package com.openminis.app.devicecontrol

import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.web.BrowserAuditBridge

/**
 * Chain bridge for device events.
 *
 * Board 05 found that `sandbox_exec` rows overlap only 2 of the 28 wide-event
 * fields; board 06 found that `web_fetch` rows overlap **zero**. Board 07 is
 * the third instance: `ActionJournal.line()` and `ActionOutcome.line()` carry
 * no `trace_id / span_id / session_id / chain_seq / event_hash`, and none of
 * the device evidence lines split `evidence_class` from `runtime_class`.
 *
 * Rather than build a fourth bridge, this object reuses the board-06
 * `BrowserAuditBridge` chain block, its 1,000-row bidirectional unique
 * back-reference and the board-05 `RuntimeEvidenceLedger` enums. It adds the
 * device-specific projection (wide 28 → chain 6, overlap 0 → 6), a
 * `hasValue` check that treats a null-valued key as MISSING (a bare key
 * `"chain_seq":null` must not pass), and an `attach` helper that adds the
 * correlation fields to an already-serialised NDJSON line.
 *
 * Pure JVM, no Android, no org.json.
 */
object DeviceAuditBridge {

    const val TAG = "device-audit-bridge"
    const val POLICY_VERSION = "board07-2"
    const val WIDE_CONTRACT_FIELDS = 28
    const val CHAIN_FIELDS = 6
    const val DEVICE_ACTION_OVERLAP_BEFORE = 0
    const val DEVICE_ACTION_OVERLAP_AFTER = 6
    const val STARTUP_ROWS = 200
    const val FULL_SUITE_ROWS = 1_000
    const val SEED = 7073L

    val CHAIN_FIELD_NAMES: List<String> get() = BrowserAuditBridge.CHAIN_FIELD_NAMES
    val BACKREF_FIELD_NAMES: List<String> get() = BrowserAuditBridge.BACKREF_FIELD_NAMES

    fun buildChain(count: Int, seed: Long = SEED) =
        BrowserAuditBridge.buildChain(count, seed)

    fun rowFor(
        block: BrowserAuditBridge.ChainBlock,
        effect: DeviceOutcomePolicy.SideEffect,
        evidenceClass: RuntimeEvidenceLedger.EvidenceClass =
            RuntimeEvidenceLedger.EvidenceClass.SIMULATED,
        runtimeClass: RuntimeEvidenceLedger.RuntimeClass =
            RuntimeEvidenceLedger.RuntimeClass.JVM,
        deviceFingerprint: String? = null,
    ): BrowserAuditBridge.ActionRow {
        val mapped = when (effect) {
            DeviceOutcomePolicy.SideEffect.READ_ONLY -> BrowserAuditBridge.SideEffect.READ_ONLY
            DeviceOutcomePolicy.SideEffect.IDEMPOTENT -> BrowserAuditBridge.SideEffect.IDEMPOTENT
            DeviceOutcomePolicy.SideEffect.UNKNOWN -> BrowserAuditBridge.SideEffect.UNKNOWN
            DeviceOutcomePolicy.SideEffect.DESTRUCTIVE -> BrowserAuditBridge.SideEffect.DESTRUCTIVE
        }
        return BrowserAuditBridge.rowFor(
            block, evidenceClass, runtimeClass, deviceFingerprint, mapped,
        )
    }

    fun backref(rows: Int = STARTUP_ROWS, mutation: Boolean = false) =
        BrowserAuditBridge.backref(rows = rows, seed = SEED, mutation = mutation)

    fun invariants(rows: List<BrowserAuditBridge.ActionRow>) =
        BrowserAuditBridge.invariants(rows)

    /**
     * A null-valued key is still a MISSING correlation pointer. Both
     * `ActionJournal` and `ActionOutcome` used to emit no keys at all; the
     * bridged form emits them with real values.
     */
    fun hasValue(line: String, key: String): Boolean {
        val marker = "\"" + key + "\":"
        val at = line.indexOf(marker)
        if (at < 0) return false
        val rest = line.substring(at + marker.length)
        return !rest.startsWith("null") && !rest.startsWith("\"null\"")
    }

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
        val effectWire = when (effect) {
            DeviceOutcomePolicy.SideEffect.READ_ONLY -> "READ_ONLY"
            DeviceOutcomePolicy.SideEffect.IDEMPOTENT -> "IDEMPOTENT"
            DeviceOutcomePolicy.SideEffect.UNKNOWN -> "UNKNOWN"
            DeviceOutcomePolicy.SideEffect.DESTRUCTIVE -> "DESTRUCTIVE"
        }
        return buildString(base.length + 320) {
            append(base)
            append(",\"trace_id\":\"").append(row.traceId).append('"')
            append(",\"span_id\":\"").append(row.spanId).append('"')
            append(",\"session_id\":\"").append(block.sessionId).append('"')
            append(",\"chain_seq\":").append(block.seq)
            append(",\"event_hash\":\"").append(block.hash).append('"')
            append(",\"evidence_class\":\"").append(evidenceClass.name).append('"')
            append(",\"runtime_class\":\"").append(runtimeClass.name).append('"')
            append(",\"side_effect\":\"").append(effectWire).append('"')
            append(",\"replay_allowed\":").append(
                DeviceOutcomePolicy.replayAllowed(effect, ActionCode.OK, ""),
            )
            append('}')
        }
    }

    fun line(rows: Int = STARTUP_ROWS): String {
        val r = backref(rows = rows)
        return buildString(440) {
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
            append(",\"device_action_overlap_before\":").append(DEVICE_ACTION_OVERLAP_BEFORE)
            append(",\"device_action_overlap_after\":").append(DEVICE_ACTION_OVERLAP_AFTER)
            append(",\"evidence_note\":\"reuses-BrowserAuditBridge-chain-and-RuntimeEvidenceLedger-enums\"")
            append('}')
        }
    }
}
