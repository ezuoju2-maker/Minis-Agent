package com.openminis.app.board24.contract

import com.openminis.app.sandbox.RuntimeEvidenceLedger

/**
 * Three-state probe and default-off evidence (board 24 final rewalk).
 *
 * Reuses the board-07..23 probe shape and board-05 enums. Platform facts
 * are the board-24 research conclusions, not measurements: no real ASR,
 * wakelock, Doze, ANR or Keystore trace enters any field.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object Board24CapabilityProbe {

    const val TAG = "board24-capability-probe"
    const val POLICY_VERSION = "board24-2"
    const val NO_DEVICE = RuntimeEvidenceLedger.NO_DEVICE
    const val DISABLED_TICKS = 10_000
    const val SEED = 24019L
    const val PLATFORM_FACTS_COUNT = 6
    const val DECISION_LAYERS_COUNT = 16
    const val NOT_SUITABLE_COUNT = 6
    const val NO_DEVICE_COUNT = 4
    const val FACTS_COUNT = 32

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

    val PLATFORM_FACTS: List<Pair<String, String>> = listOf(
        "shipped_security_contract" to "board24-1-33-gaps-25-2-6-55-gates",
        "shipped_security_tools" to "48-tools-16-domains-13-authorized-only",
        "package_inventory" to "47-units-34-covered-7-added-0-orphans",
        "board24_loop_segment" to "9-info-lines-between-5352-and-5377",
        "twentieth_bridge" to "delegates-board23-no-parallel-bridge",
        "board24_gap_contract" to "36-enum-33-rows-31-2-3",
    )

    val DECISION_LAYERS: List<Pair<String, String>> = listOf(
        "board24_surface_contract" to "pure-jvm-gap-facts-no-shipped-rewrite",
        "board24_scorecard" to "pure-jvm-eleven-dimension-calibrated-view",
        "board24_truth_snapshot" to "shipped-and-measured-constants-with-scope",
        "board24_docs_truth" to "shipped-contract-rewritten-false",
        "board24_audit_bridge" to "delegates-board23-bridge-depth-20",
        "speech_capability_negotiator" to "model-only-no-live-speech-probe",
        "data_asset_retention_policy" to "model-only-no-disk-write",
        "offload_degrade_policy" to "model-only-no-shizuku-dependency",
        "debug_surface_gate" to "model-only-release-denies-debug-rpc",
        "trust_origin_policy" to "model-only-no-webview-instance",
        "url_marker_policy" to "model-only-scheme-allowlist",
        "cleanup_candidate_ledger" to "read-only-ledger-wrapup-not-executed",
        "replay_verifier" to "model-only-fixture-not-live-mode",
        "cache_governance_gate" to "model-only-no-new-sql-table",
        "output_codec" to "model-only-no-llm-repair-call",
        "resource_budget_ledger" to "model-only-no-wakelock-held",
    )

    val NOT_SUITABLE: List<Pair<String, String>> = listOf(
        "on_device_rag_embedding" to "explicitly-refused-model-size-and-memory-need-device",
        "ui_automation_regression" to "explicitly-refused-needs-stable-test-id-and-device",
        "hardware_key_attestation" to "explicitly-refused-needs-cloud-signing",
        "online_llm_judge" to "explicitly-refused-cloud-dependency",
        "root_or_shizuku_new_usage" to "explicitly-refused-no-root-boundary",
        "market_distribution_logic" to "explicitly-refused-board19-deleted-upstream",
    )

    private val NO_DEVICE_KEYS = listOf(
        "asr_accuracy_replay",
        "wakelock_battery_historian",
        "doze_resume_replay",
        "exitinfo_anr_trace",
    )

    val facts: List<Fact> by lazy {
        val out = ArrayList<Fact>(FACTS_COUNT)
        for ((key, value) in PLATFORM_FACTS) out.add(Fact(key, State.AVAILABLE,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED,
            RuntimeEvidenceLedger.RuntimeClass.JVM, value, null, true))
        for ((key, reason) in DECISION_LAYERS) out.add(Fact(key, State.DEGRADED,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, reason, false))
        for ((key, reason) in NOT_SUITABLE) out.add(Fact(key, State.ABSENT,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, reason, false))
        for (key in NO_DEVICE_KEYS) out.add(Fact(key, State.ABSENT,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, NO_DEVICE, false))
        out
    }

    fun invariants(f: List<Fact> = facts): List<String> = buildList {
        val allowed = (DECISION_LAYERS.map { it.second } +
            NOT_SUITABLE.map { it.second } + NO_DEVICE).toSet()
        for ((i, x) in f.withIndex()) {
            if (x.state == State.ABSENT &&
                x.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED)
                add("ABSENT_MARKED_MEASURED:" + i + ":" + x.key)
            if (x.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED &&
                x.runtimeClass != RuntimeEvidenceLedger.RuntimeClass.DEVICE)
                add("MEASURED_WITHOUT_DEVICE_CLASS:" + i + ":" + x.key)
            if (x.runtimeClass == RuntimeEvidenceLedger.RuntimeClass.DEVICE &&
                x.value.isNullOrBlank())
                add("DEVICE_WITHOUT_FINGERPRINT:" + i + ":" + x.key)
            if (x.value == "-1") add("MINUS_ONE_SENTINEL:" + i + ":" + x.key)
            if (x.value == null && (x.reason == null || x.reason !in allowed))
                add("NULL_WITHOUT_REASON:" + i + ":" + x.key)
            if (x.state == State.ABSENT && x.defaultEnabled)
                add("ABSENT_BUT_DEFAULT_ENABLED:" + i + ":" + x.key)
        }
    }

    fun counts(f: List<Fact> = facts): Triple<Int, Int, Int> = Triple(
        f.count { it.state == State.AVAILABLE },
        f.count { it.state == State.DEGRADED },
        f.count { it.state == State.ABSENT },
    )

    data class DisabledReport(
        val ticks: Int,
        val netCount: Int,
        val procCount: Int,
        val tokenReadCount: Int,
        val exportCount: Int,
        val enabledControlNet: Int,
        val mutationExports: Int,
    ) {
        val zeroSideEffects: Boolean get() =
            netCount == 0 && procCount == 0 && tokenReadCount == 0 &&
                exportCount == 0
        val clean: Boolean get() =
            zeroSideEffects && enabledControlNet > 0 && mutationExports > 0
    }

    fun gate(enabled: Boolean, intent: Boolean): Boolean = enabled && intent

    fun disabledState(ticks: Int = DISABLED_TICKS, seed: Long = SEED): DisabledReport {
        val rnd = java.util.Random(seed)
        var net = 0; var proc = 0; var token = 0; var export = 0
        var enabledNet = 0; var mutationExport = 0
        repeat(ticks) {
            val wantsNet = rnd.nextInt(3) == 0
            val wantsProc = rnd.nextInt(5) == 0
            val wantsToken = rnd.nextInt(7) == 0
            val wantsExport = rnd.nextInt(11) == 0
            if (gate(false, wantsNet)) net++
            if (gate(false, wantsProc)) proc++
            if (gate(false, wantsToken)) token++
            if (gate(false, wantsExport)) export++
            if (gate(true, wantsNet)) enabledNet++
            if (wantsExport) mutationExport++
        }
        return DisabledReport(ticks, net, proc, token, export,
            enabledNet, mutationExport)
    }

    fun line(): String {
        val f = facts
        val (available, degraded, absent) = counts(f)
        val v = invariants(f)
        val d = disabledState()
        val (provided, partial, absentGaps) = Board24SurfaceContract.counts()
        return buildString(950) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"facts\":").append(f.size)
            append(",\"available\":").append(available)
            append(",\"degraded\":").append(degraded)
            append(",\"absent\":").append(absent)
            append(",\"platform_facts\":").append(PLATFORM_FACTS_COUNT)
            append(",\"decision_layers\":").append(DECISION_LAYERS_COUNT)
            append(",\"not_suitable\":").append(NOT_SUITABLE_COUNT)
            append(",\"null_no_device\":").append(NO_DEVICE_COUNT)
            append(",\"surface_contract\":\"").append(provided).append('/')
                .append(partial).append('/').append(absentGaps).append('"')
            append(",\"board24_implemented\":true")
            append(",\"drift_rows\":").append(
                Board24TruthSnapshot.driftRows().size)
            append(",\"measured\":").append(
                f.count { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
            append(",\"invariant_violations\":").append(v.size)
            append(",\"disabled_ticks\":").append(d.ticks)
            append(",\"disabled_zero_side_effects\":").append(d.zeroSideEffects)
            append(",\"enabled_control_net\":").append(d.enabledControlNet)
            append(",\"mutation_exports\":").append(d.mutationExports)
            append(",\"simulated_evidence\":true")
            append(",\"security_boundary\":false")
            append(",\"evidence_note\":\"declared-static-matrix-jvm-gate-model-no-device-trace-no-root-no-cloud-no-wrapup-execution\"")
            append('}')
        }
    }
}
