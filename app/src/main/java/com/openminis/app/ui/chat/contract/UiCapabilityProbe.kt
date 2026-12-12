package com.openminis.app.ui.chat.contract

import com.openminis.app.sandbox.RuntimeEvidenceLedger

/**
 * Three-state probe and default-off evidence (board 14 full rewalk).
 *
 * Reuses the board-07..13 probe shape and board-05 enums. Platform facts are
 * the board-14 research conclusions, not measurements: no vendor benchmark
 * and no device trace enters any field.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object UiCapabilityProbe {

    const val TAG = "ui-capability-probe"
    const val POLICY_VERSION = "board14-2"
    const val NO_DEVICE = RuntimeEvidenceLedger.NO_DEVICE
    const val DISABLED_TICKS = 10_000
    const val SEED = 14009L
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
        "stable_keys_content_types" to "12-id-keyed-pairs-never-an-index",
        "derived_state_snapshot_flow" to "high-frequency-to-low-frequency-filter",
        "conflate_sample_backpressure" to "sample-120L-scroll-sample-80L-flatten",
        "incremental_markdown_prefix" to "sealed-code-fence-boundary-with-equivalence-test",
        "frame_budget_16_6ms" to "JANK_MS-16.6-SEVERE-100-MIN_SAMPLE-16-MAX_SAMPLE-500",
        "saved_state_ids_only" to "bundle-is-not-a-data-store-complex-objects-in-room",
    )

    /** Six gaps the shipped UiSurfaceContract still marks ABSENT. */
    val ABSENT_CAPABILITIES = listOf(
        "live_region_semantics_wiring" to "needs-semantics-liveRegion-Polite-after-first-frame",
        "saved_state_handle_recovery" to "needs-SavedStateHandle-with-8-field-whitelist",
        "recomposition_skip_telemetry" to "needs-Compose-composition-and-skip-counters",
        "compose_compiler_stability_report" to "needs-composables-txt-classes-txt-and-CI-parse",
        "adaptive_frame_paced_commit" to "needs-withFrameNanos-token-commit-and-forced-flush",
        "macrobenchmark_screenshot_regression" to "needs-real-device-frame-time-and-golden-set",
    )

    val NOT_SUITABLE: List<Pair<String, String>> = listOf(
        "bundle_as_message_store" to "TransactionTooLarge-risk-keep-ids-only",
        "assertive_live_region_for_transcript" to "streaming-transcript-must-be-polite",
        "manual_announce_with_visible_heading" to "TalkBack-reads-title-twice",
        "index_keyed_lazy_rows" to "breaks-identity-on-insert",
        "per_token_full_recomposition" to "compose-restart-storm",
        "wall_clock_sample_as_frame_pacing" to "no-link-to-16.6ms-budget",
        "in_memory_viewmodel_store_as_recovery" to "cleared-on-process-death",
        "compiler_report_as_runtime_telemetry" to "build-time-vs-runtime-are-different",
    ).map { it.first to "explicitly-refused-no-stub-interface" }

    private val NO_DEVICE_KEYS = listOf(
        "android13_120hz_frame_time_trace",
        "talkback_polite_announcement_timing",
        "adb_process_death_saved_state_replay",
        "macrobenchmark_jank_and_screenshot_golden",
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

    fun invariants(facts: List<Fact> = UiCapabilityProbe.facts): List<String> = buildList {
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

    fun counts(facts: List<Fact> = UiCapabilityProbe.facts): Triple<Int, Int, Int> = Triple(
        facts.count { it.state == State.AVAILABLE },
        facts.count { it.state == State.DEGRADED },
        facts.count { it.state == State.ABSENT },
    )

    data class DisabledReport(
        val ticks: Int,
        val netCount: Int,
        val procCount: Int,
        val tokenReadCount: Int,
        val composeCommitCount: Int,
        val enabledControlNet: Int,
        val mutationTokenReads: Int,
    ) {
        val zeroSideEffects: Boolean get() =
            netCount == 0 && procCount == 0 && tokenReadCount == 0 && composeCommitCount == 0
        val clean: Boolean get() =
            zeroSideEffects && enabledControlNet > 0 && mutationTokenReads > 0
    }

    fun gate(enabled: Boolean, intent: Boolean): Boolean = enabled && intent

    fun disabledState(ticks: Int = DISABLED_TICKS, seed: Long = SEED): DisabledReport {
        val rnd = java.util.Random(seed)
        var net = 0; var proc = 0; var token = 0; var commit = 0
        var enabledNet = 0; var mutationToken = 0
        repeat(ticks) {
            val wantsNet = rnd.nextInt(3) == 0
            val wantsProc = rnd.nextInt(5) == 0
            val wantsToken = rnd.nextInt(7) == 0
            val wantsCommit = rnd.nextInt(11) == 0
            if (gate(false, wantsNet)) net++
            if (gate(false, wantsProc)) proc++
            if (gate(false, wantsToken)) token++
            if (gate(false, wantsCommit)) commit++
            if (gate(true, wantsNet)) enabledNet++
            if (wantsToken) mutationToken++
        }
        return DisabledReport(ticks, net, proc, token, commit, enabledNet, mutationToken)
    }

    fun line(): String {
        val f = facts
        val (available, degraded, absent) = counts(f)
        val v = invariants(f)
        val d = disabledState()
        val (provided, partial, absentGaps) = UiSurfaceContract.counts()
        return buildString(780) {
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
            append(",\"board14_implemented\":true")
            append(",\"calibrations\":").append(UiContractCalibration.ROWS.size)
            append(",\"measured\":").append(
                f.count { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
            append(",\"invariant_violations\":").append(v.size)
            append(",\"disabled_ticks\":").append(d.ticks)
            append(",\"disabled_zero_side_effects\":").append(d.zeroSideEffects)
            append(",\"enabled_control_net\":").append(d.enabledControlNet)
            append(",\"mutation_token_reads\":").append(d.mutationTokenReads)
            append(",\"simulated_evidence\":true")
            append(",\"security_boundary\":false")
            append(",\"evidence_note\":\"declared-static-matrix-jvm-gate-model-no-device-trace-no-render-rewire\"")
            append('}')
        }
    }
}
