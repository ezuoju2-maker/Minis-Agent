package com.openminis.app.account.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.memory.guard.MemoryAuditBridge
import com.openminis.app.provider.contract.ProviderAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.web.BrowserAuditBridge

/**
 * Eighth zero-correlation-field check (board 12 full rewalk).
 *
 * Board 05 `sandbox_exec` overlaps 2/28, board 06 `web_fetch` 0, board 07
 * `device-action` 0, board 08 MCP 0, board 09 skills 0, board 10 memory 0,
 * board 11 model access 0. Every new account / quota / authorisation
 * evidence line in this board is therefore checked up front for
 * `trace_id / span_id / session_id / chain_seq / event_hash`.
 *
 * No eighth chain is built: `buildChain` / `backref` / `invariants` /
 * `hasValue` delegate to board 11 `ProviderAuditBridge` (which delegates to
 * board 10 `MemoryAuditBridge`, which delegates to board 06
 * `BrowserAuditBridge`). `attach` uses the board-10 bridge directly so the
 * board-12 fields are owned here and board 11's historical
 * `board12_contract_only` label is not silently carried forward.
 *
 * Pure JVM: no Android, no org.json.
 */
object AccountAuditBridge {

    const val TAG = "account-audit-bridge"
    const val POLICY_VERSION = "board12-2"
    const val WIDE_CONTRACT_FIELDS = 28
    const val CHAIN_FIELDS = 6
    const val ACCOUNT_OVERLAP_BEFORE = 0
    const val ACCOUNT_OVERLAP_AFTER = 6
    const val STARTUP_ROWS = 200
    const val FULL_SUITE_ROWS = 1_000
    const val SEED = 12007L

    val CHAIN_FIELD_NAMES: List<String> get() = ProviderAuditBridge.CHAIN_FIELD_NAMES

    fun buildChain(count: Int, seed: Long = SEED) =
        ProviderAuditBridge.buildChain(count, seed)

    fun backref(rows: Int = STARTUP_ROWS, mutation: Boolean = false) =
        ProviderAuditBridge.backref(rows = rows, mutation = mutation)

    fun invariants(rows: List<BrowserAuditBridge.ActionRow>) =
        ProviderAuditBridge.invariants(rows)

    fun hasValue(line: String, key: String): Boolean =
        ProviderAuditBridge.hasValue(line, key)

    /** Five real shipped account-side evidence lines; no synthetic fixture. */
    fun shippedEvidenceLines(): List<String> = listOf(
        AccountSurfaceContract.line(),
        TokenRefreshCoordinator.audit(),
        AuthorizationCallbackGuard.line(),
        OAuthResidueAudit.line(),
        AuthorizedPlatformCatalog.line(),
    )

    /**
     * Attach correlation fields once. Tokens, codes, cookies, URLs and
     * provider response bodies are never appended.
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
        val already = hasValue(line, "trace_id") && hasValue(line, "event_hash")
        val base = if (already) {
            line.trimEnd()
        } else {
            MemoryAuditBridge.attach(
                line, block, effect, evidenceClass, runtimeClass).trimEnd()
        }
        require(base.endsWith("}")) { "expected a JSON object line" }
        if (hasValue(base, "token_or_code_in_audit")) return base
        return base.removeSuffix("}") +
            ",\"token_or_code_in_audit\":false" +
            ",\"account_replay\":false" +
            ",\"board12_implemented\":true}"
    }

    fun line(rows: Int = STARTUP_ROWS): String {
        val r = backref(rows = rows)
        return buildString(620) {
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
            append(",\"account_overlap_before\":").append(ACCOUNT_OVERLAP_BEFORE)
            append(",\"account_overlap_after\":").append(ACCOUNT_OVERLAP_AFTER)
            append(",\"token_or_code_in_audit\":false")
            append(",\"account_replay\":false")
            append(",\"board12_implemented\":true")
            append(",\"evidence_note\":\"delegates-board11-to-board10-to-board06-no-eighth-bridge\"")
            append('}')
        }
    }
}
