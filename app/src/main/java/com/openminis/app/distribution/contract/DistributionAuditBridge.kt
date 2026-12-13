package com.openminis.app.distribution.contract

import com.openminis.app.backup.contract.BackupAuditBridge
import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.web.BrowserAuditBridge

/**
 * Fifteenth zero-correlation-field check (board 19 full rewalk).
 *
 * Board 05 `sandbox_exec` overlaps 2/28; boards 06-18 were 0 each before
 * their bridges. Every new update/distribution evidence line is checked up
 * front for `trace_id / span_id / session_id / chain_seq / event_hash`.
 *
 * No fifteenth chain is built: `buildChain` / `backref` / `invariants` /
 * `hasValue` delegate to board 18 `BackupAuditBridge` (-> 17 -> 16 -> 15
 * -> 14 -> 13 -> 12 -> 11 -> 10 -> 6). `attach` adds only board-19 fields
 * and never appends a path, a keystore value, a URL or an asset name.
 *
 * Pure JVM: no Android, no org.json.
 */
object DistributionAuditBridge {

    const val TAG = "distribution-audit-bridge"
    const val POLICY_VERSION = "board19-2"
    const val WIDE_CONTRACT_FIELDS = 28
    const val CHAIN_FIELDS = 6
    const val DISTRIBUTION_OVERLAP_BEFORE = 0
    const val DISTRIBUTION_OVERLAP_AFTER = 6
    const val STARTUP_ROWS = 200
    const val FULL_SUITE_ROWS = 1_000
    const val SEED = 19007L

    val CHAIN_FIELD_NAMES: List<String> get() = BackupAuditBridge.CHAIN_FIELD_NAMES

    fun buildChain(count: Int, seed: Long = SEED) =
        BackupAuditBridge.buildChain(count, seed)

    fun backref(rows: Int = STARTUP_ROWS, mutation: Boolean = false) =
        BackupAuditBridge.backref(rows = rows, mutation = mutation)

    fun invariants(rows: List<BrowserAuditBridge.ActionRow>) =
        BackupAuditBridge.invariants(rows)

    fun hasValue(line: String, key: String): Boolean =
        BackupAuditBridge.hasValue(line, key)

    /** The real board-19 evidence lines; no synthetic fixture. */
    fun shippedEvidenceLines(): List<String> = listOf(
        DistributionResidueScan.line(),
        DistributionAuditCalibration.line(),
        ResidueReferenceCounter.line(),
        InstallSurfaceMutationHarness.line(),
        ReleaseAssetChecklist.audit(),
        VersionIdentitySourceOfTruth.line(),
        DistributionCapabilityProbe.line(),
        DistributionScorecard.line(),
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
            else BackupAuditBridge.attach(
                line, block, effect, evidenceClass, runtimeClass).trimEnd()
        require(base.endsWith("}")) { "expected a JSON object line" }
        if (hasValue(base, "board19_implemented")) return base
        return base.removeSuffix("}") +
            ",\"distribution_path_in_audit\":false" +
            ",\"board19_implemented\":true}"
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
            append(",\"distribution_overlap_before\":").append(DISTRIBUTION_OVERLAP_BEFORE)
            append(",\"distribution_overlap_after\":").append(DISTRIBUTION_OVERLAP_AFTER)
            append(",\"distribution_path_in_audit\":false")
            append(",\"board19_implemented\":true")
            append(",\"evidence_note\":\"delegates-board18-to-board17-to-board16-to-board15-to-board14-to-board13-to-board12-to-board11-to-board10-to-board06-no-fifteenth-bridge\"")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
