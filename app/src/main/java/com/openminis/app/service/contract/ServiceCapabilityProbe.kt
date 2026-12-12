package com.openminis.app.service.contract

import com.openminis.app.sandbox.RuntimeEvidenceLedger

/**
 * Three-state probe and default-off evidence (board 17 full rewalk).
 *
 * Reuses the board-07..16 probe shape and board-05 enums. Platform facts are
 * the board-17 research conclusions, not measurements: no OEM benchmark, no
 * device fingerprint and no Play review outcome enters any field.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object ServiceCapabilityProbe {

    const val TAG = "service-capability-probe"
    const val POLICY_VERSION = "board17-2"
    const val NO_DEVICE = RuntimeEvidenceLedger.NO_DEVICE
    const val DISABLED_TICKS = 10_000
    const val SEED = 17009L
    const val PLATFORM_FACTS_COUNT = 6
    const val INSTALLED_GAPS_COUNT = 6
    const val NOT_SUITABLE_COUNT = 7
    const val NO_DEVICE_COUNT = 5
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

    val PLATFORM_FACTS: List<Pair<String, String>> = listOf(
        "typed_start_foreground" to "api34-typed-start-with-three-declared-fgs-types",
        "background_start_refusal_catch" to "api31-refusal-caught-in-startService",
        "android15_on_timeout" to "onTimeout-int-int-with-six-hour-datasync-cap",
        "post_notifications_runtime_check" to "api33-areNotificationsEnabled-at-post-time",
        "channel_creation_with_importance" to "eight-notifiers-and-three-fgs-channels",
        "immutable_pending_intent" to "FLAG_IMMUTABLE-with-direct-activity-intent",
    )

    /** The decision layers shipped this round, all explicitly NOT installed. */
    val INSTALLED_GAPS: List<Pair<String, String>> = listOf(
        "service_test_inventory" to "installed_in_build=false-offline-manifest-and-drift-verdict-only",
        "fgs_notification_safety_policy" to "installed_in_notifiers=false-32-case-truth-table-only",
        "fgs_start_decision_ledger" to "installed_in_service=false-256-ring-and-window-stats-only",
        "clock_rearm_ledger" to "installed_in_receiver=false-verdict-vs-result-separation-only",
        "notification_channel_registry" to "installed_in_app=false-12-entry-plan-only",
        "handoff_execution_plan" to "installed_in_runtime=false-no-workmanager-dependency",
    )

    val NOT_SUITABLE: List<Pair<String, String>> = listOf(
        "workmanager_dependency" to "explicitly-refused-second-scheduler-without-migration-plan",
        "fsi_declaration" to "explicitly-refused-compliant-by-omission-for-non-calling-app",
        "block_state_listener" to "explicitly-refused-discovered-at-post-time-is-documented-gap",
        "channel_importance_downgrade" to "explicitly-refused-platform-forbids-code-downgrade",
        "periodic_work_under_15min" to "explicitly-refused-below-platform-minimum-interval",
        "fgs_as_long_period_timer" to "explicitly-refused-alarm-rearm-owns-scheduling",
        "localised_reason_strings_in_contract" to "explicitly-refused-board15-string-table",
    )

    private val NO_DEVICE_KEYS = listOf(
        "oem_autostart_whitelist_behavior",
        "datasync_six_hour_timeout_callback",
        "adb_stop_app_then_relaunch_behavior",
        "doze_fgs_network_suspend_distribution",
        "play_specialuse_subtype_review_outcome",
    )

    val facts: List<Fact> by lazy {
        val out = ArrayList<Fact>(FACTS_COUNT)
        for ((key, value) in PLATFORM_FACTS) out.add(Fact(key, State.AVAILABLE,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED,
            RuntimeEvidenceLedger.RuntimeClass.JVM, value, null, true))
        for ((key, reason) in INSTALLED_GAPS) out.add(Fact(key, State.DEGRADED,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, reason, false))
        for ((key, reason) in NOT_SUITABLE) out.add(Fact(key, State.ABSENT,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, reason, false))
        for (key in NO_DEVICE_KEYS) out.add(Fact(key, State.ABSENT,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, NO_DEVICE, false))
        out
    }

    fun invariants(facts: List<Fact> = ServiceCapabilityProbe.facts): List<String> = buildList {
        val allowedReasons = (INSTALLED_GAPS.map { it.second } +
            NOT_SUITABLE.map { it.second } + NO_DEVICE).toSet()
        for ((i, f) in facts.withIndex()) {
            if (f.state == State.ABSENT &&
                f.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED)
                add("ABSENT_MARKED_MEASURED:$i:${f.key}")
            if (f.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED &&
                f.runtimeClass != RuntimeEvidenceLedger.RuntimeClass.DEVICE)
                add("MEASURED_WITHOUT_DEVICE_CLASS:$i:${f.key}")
            if (f.runtimeClass == RuntimeEvidenceLedger.RuntimeClass.DEVICE &&
                f.value.isNullOrBlank()) add("DEVICE_WITHOUT_FINGERPRINT:$i:${f.key}")
            if (f.value == "-1") add("MINUS_ONE_SENTINEL:$i:${f.key}")
            if (f.value == null && (f.reason == null || f.reason !in allowedReasons))
                add("NULL_WITHOUT_REASON:$i:${f.key}")
            if (f.state == State.ABSENT && f.defaultEnabled)
                add("ABSENT_BUT_DEFAULT_ENABLED:$i:${f.key}")
        }
    }

    fun counts(facts: List<Fact> = ServiceCapabilityProbe.facts): Triple<Int, Int, Int> = Triple(
        facts.count { it.state == State.AVAILABLE },
        facts.count { it.state == State.DEGRADED },
        facts.count { it.state == State.ABSENT },
    )

    data class DisabledReport(
        val ticks: Int,
        val netCount: Int,
        val procCount: Int,
        val tokenReadCount: Int,
        val fgsStartCount: Int,
        val enabledControlNet: Int,
        val mutationFgsStarts: Int,
    ) {
        val zeroSideEffects: Boolean get() =
            netCount == 0 && procCount == 0 && tokenReadCount == 0 && fgsStartCount == 0
        val clean: Boolean get() =
            zeroSideEffects && enabledControlNet > 0 && mutationFgsStarts > 0
    }

    fun gate(enabled: Boolean, intent: Boolean): Boolean = enabled && intent

    fun disabledState(ticks: Int = DISABLED_TICKS, seed: Long = SEED): DisabledReport {
        val rnd = java.util.Random(seed)
        var net = 0; var proc = 0; var token = 0; var start = 0
        var enabledNet = 0; var mutationStart = 0
        repeat(ticks) {
            val wantsNet = rnd.nextInt(3) == 0
            val wantsProc = rnd.nextInt(5) == 0
            val wantsToken = rnd.nextInt(7) == 0
            val wantsStart = rnd.nextInt(11) == 0
            if (gate(false, wantsNet)) net++
            if (gate(false, wantsProc)) proc++
            if (gate(false, wantsToken)) token++
            if (gate(false, wantsStart)) start++
            if (gate(true, wantsNet)) enabledNet++
            if (wantsStart) mutationStart++
        }
        return DisabledReport(ticks, net, proc, token, start, enabledNet, mutationStart)
    }

    fun line(): String {
        val f = facts
        val (available, degraded, absent) = counts(f)
        val v = invariants(f)
        val d = disabledState()
        val (provided, partial, absentGaps) = ForegroundServiceSurfaceContract.counts()
        return buildString(800) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"facts\":").append(f.size)
            append(",\"available\":").append(available)
            append(",\"degraded\":").append(degraded)
            append(",\"absent\":").append(absent)
            append(",\"platform_facts\":").append(PLATFORM_FACTS_COUNT)
            append(",\"installed_gaps\":").append(INSTALLED_GAPS_COUNT)
            append(",\"not_suitable\":").append(NOT_SUITABLE_COUNT)
            append(",\"null_no_device\":").append(NO_DEVICE_COUNT)
            append(",\"surface_contract\":\"").append(provided).append('/')
                .append(partial).append('/').append(absentGaps).append('"')
            append(",\"board17_implemented\":true")
            append(",\"calibrations\":").append(ServiceContractCalibration.ROWS.size)
            append(",\"measured\":").append(
                f.count { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
            append(",\"invariant_violations\":").append(v.size)
            append(",\"disabled_ticks\":").append(d.ticks)
            append(",\"disabled_zero_side_effects\":").append(d.zeroSideEffects)
            append(",\"enabled_control_net\":").append(d.enabledControlNet)
            append(",\"mutation_fgs_starts\":").append(d.mutationFgsStarts)
            append(",\"simulated_evidence\":true")
            append(",\"security_boundary\":false")
            append(",\"evidence_note\":\"declared-static-matrix-jvm-gate-model-no-device-trace-no-production-install\"")
            append('}')
        }
    }
}
