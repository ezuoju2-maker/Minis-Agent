package com.openminis.app.backup.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.service.contract.ServiceAuditBridge
import com.openminis.app.web.BrowserAuditBridge

/**
 * Fourteenth zero-correlation-field check (board 18 full rewalk).
 *
 * Board 05 `sandbox_exec` overlaps 2/28; boards 06-17 were 0 each before
 * their bridges. Every new backup/migration evidence line is checked up front
 * for `trace_id / span_id / session_id / chain_seq / event_hash`.
 *
 * No fourteenth chain is built: `buildChain` / `backref` / `invariants` /
 * `hasValue` delegate to board 17 `ServiceAuditBridge` (-> 16 -> 15 -> 14
 * -> 13 -> 12 -> 11 -> 10 -> 6). `attach` adds only board-18 fields and
 * never appends session content, prompts, paths, labels or credentials.
 *
 * Pure JVM: no Android, no org.json.
 */
object BackupAuditBridge {

    const val TAG = "backup-audit-bridge"
    const val POLICY_VERSION = "board18-2"
    const val WIDE_CONTRACT_FIELDS = 28
    const val CHAIN_FIELDS = 6
    const val BACKUP_OVERLAP_BEFORE = 0
    const val BACKUP_OVERLAP_AFTER = 6
    const val STARTUP_ROWS = 200
    const val FULL_SUITE_ROWS = 1_000
    const val SEED = 18007L

    val CHAIN_FIELD_NAMES: List<String> get() = ServiceAuditBridge.CHAIN_FIELD_NAMES

    fun buildChain(count: Int, seed: Long = SEED) =
        ServiceAuditBridge.buildChain(count, seed)

    fun backref(rows: Int = STARTUP_ROWS, mutation: Boolean = false) =
        ServiceAuditBridge.backref(rows = rows, mutation = mutation)

    fun invariants(rows: List<BrowserAuditBridge.ActionRow>) =
        ServiceAuditBridge.invariants(rows)

    fun hasValue(line: String, key: String): Boolean =
        ServiceAuditBridge.hasValue(line, key)

    /** The real board-18 evidence lines; no synthetic fixture. */
    fun shippedEvidenceLines(): List<String> = listOf(
        BackupProducerReopenVerifier.audit(),
        RestoreAtomicityPlan.audit(),
        BackupTelemetrySchema.line(),
        BackupContractCalibration.line(),
        BackupContentPolicy.audit(),
        ImportReplayGuard.audit(),
        SingleFileImportPolicy.audit(),
        BackupCapabilityProbe.line(),
        BackupScorecard.line(),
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
            else ServiceAuditBridge.attach(
                line, block, effect, evidenceClass, runtimeClass).trimEnd()
        require(base.endsWith("}")) { "expected a JSON object line" }
        if (hasValue(base, "board18_implemented")) return base
        return base.removeSuffix("}") +
            ",\"backup_content_in_audit\":false" +
            ",\"board18_implemented\":true}"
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
            append(",\"backup_overlap_before\":").append(BACKUP_OVERLAP_BEFORE)
            append(",\"backup_overlap_after\":").append(BACKUP_OVERLAP_AFTER)
            append(",\"backup_content_in_audit\":false")
            append(",\"board18_implemented\":true")
            append(",\"evidence_note\":\"delegates-board17-to-board16-to-board15-to-board14-to-board13-to-board12-to-board11-to-board10-to-board06-no-fourteenth-bridge\"")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
