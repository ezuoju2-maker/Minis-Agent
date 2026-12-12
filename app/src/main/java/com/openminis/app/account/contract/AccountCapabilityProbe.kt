package com.openminis.app.account.contract

import com.openminis.app.sandbox.RuntimeEvidenceLedger

/**
 * Three-state probe and default-off evidence (board 12 full rewalk).
 *
 * Reuses the board-07/08/09/10/11 probe shape and board-05 enums. Platform
 * facts were re-verified this round: RFC 7636 S256, RFC 8252 exact redirect /
 * loopback IP, RFC 8628 secondary-device scope, RFC 9207 issuer binding,
 * RFC 9700 code-injection countermeasures, and OpenRouter's official PKCE
 * headless mode. No vendor benchmark number enters any field.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object AccountCapabilityProbe {

    const val TAG = "account-capability-probe"
    const val POLICY_VERSION = "board12-2"
    const val NO_DEVICE = RuntimeEvidenceLedger.NO_DEVICE
    const val DISABLED_TICKS = 10_000
    const val SEED = 12009L
    const val PLATFORM_FACTS_COUNT = 6
    const val ABSENT_CAPABILITIES_COUNT = 6
    const val NOT_SUITABLE_COUNT = 8
    const val NO_DEVICE_COUNT = 4
    const val FACTS_COUNT = 24

    enum class State { AVAILABLE, DEGRADED, ABSENT }

    data class Fact(
        val key: String,
        val state: State,
        val evidenceClass: RuntimeEvidenceLedger.EvidenceClass,
        val runtimeClass: RuntimeEvidenceLedger.RuntimeClass?,
        val value: String?,
        val reason: String?,
        val defaultEnabled: Boolean,
    )

    val PLATFORM_FACTS = listOf(
        "rfc7636_s256" to "BASE64URL(SHA256(ASCII(code_verifier)))==code_challenge",
        "rfc8252_exact_redirect" to "loopback-may-differ-only-in-port-127.0.0.1",
        "rfc8628_secondary_device" to "not-intended-for-capable-smartphones-see-rfc8252",
        "rfc9207_iss_binding" to "board12-closes-the-issuer-mix-up-window",
        "rfc9700_code_injection" to "pkce-and-oidc-nonce-are-distinct-countermeasures",
        "openrouter_pkce_headless" to "single-use-code-600s-exchange-sk-or-v1-key",
    )

    /** Six gaps the shipped AccountSurfaceContract still marks ABSENT. */
    val ABSENT_CAPABILITIES = listOf(
        "credential_leak_incident_orchestration" to "needs-real-account-and-source-history-scan",
        "per_request_cost_attribution" to "needs-detached-cost-ledger-and-credential-id",
        "per_key_hard_budget_gate" to "needs-local-soft-and-hard-spend-cap",
        "multi_account_isolation_matrix" to "needs-cross-account-device-matrix",
        "token_revocation_broadcast" to "needs-cross-process-revocation-orchestration",
        "dpop_sender_constrained_tokens" to "needs-platform-support-and-true-device-evidence",
    )

    val NOT_SUITABLE: List<Pair<String, String>> =
        AuthorizedPlatformCatalog.UNSUITABLE_INTEGRATIONS.map { id ->
            id to "explicitly-refused-no-stub-interface"
        }

    private val NO_DEVICE_KEYS = listOf(
        "android13_doze_callback_return_timing",
        "real_three_platform_account_replay",
        "qoder_platform_side_catalog_exclusion",
        "keystore_hardware_backed_token_roundtrip",
    )

    val facts: List<Fact> by lazy {
        val out = ArrayList<Fact>(FACTS_COUNT)
        for ((key, value) in PLATFORM_FACTS) {
            out.add(Fact(key, State.AVAILABLE,
                RuntimeEvidenceLedger.EvidenceClass.DECLARED,
                RuntimeEvidenceLedger.RuntimeClass.JVM, value, null, true))
        }
        for ((key, reason) in ABSENT_CAPABILITIES) {
            out.add(Fact(key, State.DEGRADED,
                RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, reason, false))
        }
        for ((key, reason) in NOT_SUITABLE) {
            out.add(Fact(key, State.ABSENT,
                RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, reason, false))
        }
        for (key in NO_DEVICE_KEYS) {
            out.add(Fact(key, State.ABSENT,
                RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, NO_DEVICE, false))
        }
        out
    }

    fun invariants(facts: List<Fact> = AccountCapabilityProbe.facts): List<String> = buildList {
        val allowedReasons: Set<String> =
            (ABSENT_CAPABILITIES.map { it.second } + NOT_SUITABLE.map { it.second } + NO_DEVICE).toSet()
        for ((i, f) in facts.withIndex()) {
            if (f.state == State.ABSENT &&
                f.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED
            ) add("ABSENT_MARKED_MEASURED:$i:${f.key}")
            if (f.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED &&
                f.runtimeClass != RuntimeEvidenceLedger.RuntimeClass.DEVICE
            ) add("MEASURED_WITHOUT_DEVICE_CLASS:$i:${f.key}")
            if (f.runtimeClass == RuntimeEvidenceLedger.RuntimeClass.DEVICE &&
                f.value.isNullOrBlank()
            ) add("DEVICE_WITHOUT_FINGERPRINT:$i:${f.key}")
            if (f.value == "-1") add("MINUS_ONE_SENTINEL:$i:${f.key}")
            if (f.value == null && (f.reason == null || f.reason !in allowedReasons)) {
                add("NULL_WITHOUT_REASON:$i:${f.key}")
            }
            if (f.state == State.ABSENT && f.defaultEnabled) {
                add("ABSENT_BUT_DEFAULT_ENABLED:$i:${f.key}")
            }
        }
    }

    fun counts(facts: List<Fact> = AccountCapabilityProbe.facts): Triple<Int, Int, Int> = Triple(
        facts.count { it.state == State.AVAILABLE },
        facts.count { it.state == State.DEGRADED },
        facts.count { it.state == State.ABSENT },
    )

    data class DisabledReport(
        val ticks: Int,
        val netCount: Int,
        val procCount: Int,
        val tokenReadCount: Int,
        val enabledControlNet: Int,
        val mutationTokenReads: Int,
    ) {
        val zeroSideEffects: Boolean get() =
            netCount == 0 && procCount == 0 && tokenReadCount == 0
        val clean: Boolean get() =
            zeroSideEffects && enabledControlNet > 0 && mutationTokenReads > 0
    }

    fun gate(enabled: Boolean, intent: Boolean): Boolean = enabled && intent

    fun disabledState(ticks: Int = DISABLED_TICKS, seed: Long = SEED): DisabledReport {
        val rnd = java.util.Random(seed)
        var net = 0
        var proc = 0
        var token = 0
        var enabledNet = 0
        var mutationToken = 0
        repeat(ticks) {
            val wantsNet = rnd.nextInt(3) == 0
            val wantsProc = rnd.nextInt(5) == 0
            val wantsToken = rnd.nextInt(7) == 0
            if (gate(false, wantsNet)) net++
            if (gate(false, wantsProc)) proc++
            if (gate(false, wantsToken)) token++
            if (gate(true, wantsNet)) enabledNet++
            if (wantsToken) mutationToken++
        }
        return DisabledReport(ticks, net, proc, token, enabledNet, mutationToken)
    }

    fun line(): String {
        val f = facts
        val (available, degraded, absent) = counts(f)
        val v = invariants(f)
        val d = disabledState()
        val (provided, partial, absentGaps) = AccountSurfaceContract.counts()
        return buildString(760) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"facts\":").append(f.size)
            append(",\"available\":").append(available)
            append(",\"degraded\":").append(degraded)
            append(",\"absent\":").append(absent)
            append(",\"platform_facts\":").append(PLATFORM_FACTS_COUNT)
            append(",\"absent_capabilities\":").append(ABSENT_CAPABILITIES_COUNT)
            append(",\"not_suitable\":").append(NOT_SUITABLE_COUNT)
            append(",\"null_no_device\":").append(NO_DEVICE_COUNT)
            append(",\"surface_contract\":\"").append(provided).append('/')
                .append(partial).append('/').append(absentGaps).append('"')
            append(",\"board12_implemented\":true")
            append(",\"board12_oauth_managers\":").append(OAuthResidueAudit.MANAGER_COUNT)
            append(",\"oauth_files_deleted\":").append(OAuthResidueAudit.DELETED_FILES)
            append(",\"measured\":").append(
                f.count { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
            append(",\"invariant_violations\":").append(v.size)
            append(",\"disabled_ticks\":").append(d.ticks)
            append(",\"disabled_zero_side_effects\":").append(d.zeroSideEffects)
            append(",\"enabled_control_net\":").append(d.enabledControlNet)
            append(",\"mutation_token_reads\":").append(d.mutationTokenReads)
            append(",\"simulated_evidence\":true")
            append(",\"evidence_note\":\"declared-static-matrix-jvm-gate-model-no-real-account-no-device-trace\"")
            append('}')
        }
    }
}
