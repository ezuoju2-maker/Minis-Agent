package com.openminis.app.provider.contract

import com.openminis.app.sandbox.RuntimeEvidenceLedger

/**
 * Three-state capability probe and disabled-state evidence (board 11).
 *
 * `ModelAccessSurfaceContract` declares 20 gaps as PROVIDED / PARTIAL /
 * ABSENT and `ProviderWireContract` holds a nine-capability declared matrix,
 * but both are DECLARED strings: no `EvidenceClass x RuntimeClass` split, no
 * `null + NO_DEVICE`, and no proof that the default-off switches (active
 * capability probing, a resident proxy, a cloud catalog service) are
 * actually side-effect free. Capability negotiation was the old dimension-7
 * score of 8.0 exactly because "declared" was being read as "measured".
 *
 * Reuses the board-07/08/09/10 probe shape and board-05 enums. Platform
 * facts were re-verified this round against first-party docs: OpenRouter's
 * Responses-compatible streaming events, LiteLLM `allowed_fails` with
 * per-deployment cooldowns, OpenRouter's two independent failover levels, and
 * the OWASP LLM 2025 ten entries. Vendor benchmark numbers are NOT asserted
 * here and do not enter any score.
 *
 * The board-12 credential contract is a **string table only**: OAuth token
 * pooling, browser authorisation, Qoder / WorkBuddy / MiniMax Code fixes and
 * connector cleanup belong to board 12 and are deliberately not implemented
 * in this board.
 *
 * Pure JVM, no Android, no org.json, no network.
 */
object ProviderCapabilityProbe {

    const val TAG = "provider-capability-probe"
    const val POLICY_VERSION = "board11-3"
    const val NO_DEVICE = RuntimeEvidenceLedger.NO_DEVICE
    const val DISABLED_TICKS = 10_000
    const val SEED = 11007L
    const val OWASP_LLM_YEAR = 2025
    const val BOARD12_CONTRACT_ITEMS = 4

    enum class State { AVAILABLE, DEGRADED, ABSENT }

    data class Fact(
        val key: String,
        val state: State,
        val evidenceClass: RuntimeEvidenceLedger.EvidenceClass,
        val runtimeClass: RuntimeEvidenceLedger.RuntimeClass?,
        val value: String?,
        val reason: String?,
        val defaultEnabled: Boolean,
    ) {
        val missing: Boolean get() = value == null
    }

    /** Independently re-verified platform facts (A-level first-party docs). */
    val PLATFORM_FACTS: List<Pair<String, String>> = listOf(
        "openrouter_responses_stream_events" to
            "response.failed/response.incomplete/incomplete_details/output_text.delta/DONE",
        "litellm_allowed_fails" to "per-error-type-threshold-and-per-deployment-cooldown",
        "openrouter_two_level_failover" to "provider-level-allow_fallbacks-plus-model-level-sort.partition",
        "owasp_llm_${OWASP_LLM_YEAR}" to "ten-entries-no-vendor-benchmark-figures",
    )

    /** The nine declared capabilities, kept DEGRADED until actively probed. */
    val CAPABILITY_FACTS: List<Pair<String, String>> =
        ProviderWireContract.Capability.values().map {
            it.name.lowercase() to "declared-capability-matrix-no-active-probe"
        }

    val NOT_SUITABLE: List<Pair<String, String>> = listOf(
        "real_vendor_key_replay" to "needs four paid keys and a replay proxy; evidence slot only",
        "redis_cross_process_health" to "single app process; an extra hop adds a failure domain",
        "desktop_llm_gateway" to "breaks the no-resident-desktop-process constraint",
        "cloud_model_catalog_service" to "models.dev seed plus Room offline cache is enough",
        "oauth_token_pool" to "belongs to board 12 (account authorisation and quota)",
        "proot_guest_proxy" to "same UID as host, secondary key exposure, no isolation gain",
        "resident_node_provider_server" to "Doze-unreliable and battery-hostile on Android 13",
        "active_capability_probe_default_on" to "consumes real quota and needs a live vendor key",
    )

    /** Board-12 wiring contract: written down, NOT implemented in board 11. */
    val BOARD12_CONTRACT: List<String> = listOf(
        "CredentialProvider.provide(providerId): Flow<Credential> (board 12 owns refresh)",
        "CredentialInvalidated(ref) on 401; board 11 only cools the ref, never refreshes",
        "credentialRef = first 8 bytes of SHA-256 for both API key and OAuth token",
        "CapabilityState.UNSUPPORTED + reason routes to VENDOR-dimension fallback",
    )

    private val NO_DEVICE_KEYS = listOf(
        "doze_sse_reconnect_timing",
        "weak_network_stream_resume",
        "chinese_utf8_frame_split",
        "keystore_restart_clears_in_memory_pool",
    )

    val facts: List<Fact> by lazy {
        val out = ArrayList<Fact>()
        for ((key, value) in PLATFORM_FACTS) {
            out.add(Fact(key, State.AVAILABLE,
                RuntimeEvidenceLedger.EvidenceClass.DECLARED,
                RuntimeEvidenceLedger.RuntimeClass.JVM, value, null, true))
        }
        for ((key, reason) in CAPABILITY_FACTS) {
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

    fun invariants(facts: List<Fact> = ProviderCapabilityProbe.facts): List<String> = buildList {
        val allowedReasons: Set<String> =
            (NOT_SUITABLE.map { it.second } + CAPABILITY_FACTS.map { it.second } + NO_DEVICE).toSet()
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

    fun counts(facts: List<Fact> = ProviderCapabilityProbe.facts): Triple<Int, Int, Int> = Triple(
        facts.count { it.state == State.AVAILABLE },
        facts.count { it.state == State.DEGRADED },
        facts.count { it.state == State.ABSENT },
    )

    data class DisabledReport(
        val ticks: Int,
        val netCount: Int,
        val procCount: Int,
        val keystoreReadCount: Int,
        val enabledControlNet: Int,
        val mutationNet: Int,
    ) {
        val zeroSideEffects: Boolean get() =
            netCount == 0 && procCount == 0 && keystoreReadCount == 0
        val clean: Boolean get() =
            zeroSideEffects && enabledControlNet > 0 && mutationNet > 0
    }

    /** The real gate: replacing its body with `return true` turns the
     * disabled counters non-zero and makes `clean` false. */
    fun gate(enabled: Boolean, intent: Boolean): Boolean = enabled && intent

    fun disabledState(ticks: Int = DISABLED_TICKS, seed: Long = SEED): DisabledReport {
        val rnd = java.util.Random(seed)
        var net = 0
        var proc = 0
        var keystore = 0
        var enabledControlNet = 0
        var mutationNet = 0
        repeat(ticks) {
            val wantsNet = rnd.nextInt(3) == 0
            val wantsProc = rnd.nextInt(5) == 0
            val wantsKeystore = rnd.nextInt(7) == 0
            if (gate(false, wantsNet)) net++
            if (gate(false, wantsProc)) proc++
            if (gate(false, wantsKeystore)) keystore++
            if (gate(true, wantsNet)) enabledControlNet++
            if (wantsNet) mutationNet++
        }
        return DisabledReport(
            ticks = ticks, netCount = net, procCount = proc,
            keystoreReadCount = keystore, enabledControlNet = enabledControlNet,
            mutationNet = mutationNet,
        )
    }

    fun line(): String {
        val f = facts
        val (available, degraded, absent) = counts(f)
        val v = invariants(f)
        val d = disabledState()
        val (provided, partial, absentGaps) = ModelAccessSurfaceContract.counts()
        return buildString(720) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"facts\":").append(f.size)
            append(",\"available\":").append(available)
            append(",\"degraded\":").append(degraded)
            append(",\"absent\":").append(absent)
            append(",\"platform_facts\":").append(PLATFORM_FACTS.size)
            append(",\"declared_capabilities\":").append(CAPABILITY_FACTS.size)
            append(",\"not_suitable\":").append(NOT_SUITABLE.size)
            append(",\"null_no_device\":").append(
                f.count { it.reason == NO_DEVICE && it.value == null })
            append(",\"surface_contract\":\"").append(provided).append('/')
                .append(partial).append('/').append(absentGaps).append('"')
            append(",\"board12_contract_items\":").append(BOARD12_CONTRACT_ITEMS)
            append(",\"board12_implemented\":false")
            append(",\"measured\":").append(
                f.count { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
            append(",\"invariant_violations\":").append(v.size)
            append(",\"disabled_ticks\":").append(d.ticks)
            append(",\"disabled_zero_side_effects\":").append(d.zeroSideEffects)
            append(",\"enabled_control_net\":").append(d.enabledControlNet)
            append(",\"mutation_net\":").append(d.mutationNet)
            append(",\"simulated_evidence\":true")
            append(",\"evidence_note\":\"declared-static-matrix-jvm-gate-model-no-real-vendor-key-no-device-trace\"")
            append('}')
        }
    }
}
