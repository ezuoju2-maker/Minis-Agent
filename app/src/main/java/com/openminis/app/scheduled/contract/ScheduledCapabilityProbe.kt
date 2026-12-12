package com.openminis.app.scheduled.contract

import com.openminis.app.sandbox.RuntimeEvidenceLedger

/**
 * Three-state probe and default-off evidence (board 16 full rewalk).
 *
 * Reuses the board-07..15 probe shape and board-05 enums. Platform facts are
 * the board-16 research conclusions, not measurements: no OEM benchmark, no
 * device fingerprint and no Doze trace enters any field.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object ScheduledCapabilityProbe {

    const val TAG = "scheduled-capability-probe"
    const val POLICY_VERSION = "board16-2"
    const val NO_DEVICE = RuntimeEvidenceLedger.NO_DEVICE
    const val DISABLED_TICKS = 10_000
    const val SEED = 16009L
    const val PLATFORM_FACTS_COUNT = 6
    const val INSTALLED_GAPS_COUNT = 5
    const val NOT_SUITABLE_COUNT = 8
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
        "exact_alarm_permission_gate" to "api31-canScheduleExactAlarms-then-setExactAndAllowWhileIdle",
        "inexact_security_exception_fallback" to "two-stage-degrade-to-setAndAllowWhileIdle",
        "stable_request_code_immutable_flag" to "FLAG_UPDATE_CURRENT-with-FLAG_IMMUTABLE",
        "boot_and_package_replaced_rearm" to "AlarmReceiver-plus-Manifest-three-recovery-actions",
        "goasync_timeout_handoff" to "8s-PendingResult-with-only-handoff-work",
        "misfire_coalesce_limit" to "nextTriggerMs-floor-merges-missed-occurrences-into-one",
    )

    /** The decision layers shipped this round, all explicitly NOT installed. */
    val INSTALLED_GAPS: List<Pair<String, String>> = listOf(
        "scheduled_run_outcome_policy" to "installed_in_production=false-classify-and-retry-decision-only",
        "misfire_ledger" to "installed_in_store=false-8-field-run-shape-not-persisted",
        "scheduled_zone_policy" to "installed_in_scheduler=false-no-explicit-tzid-in-ScheduledTask",
        "rrule_lite_expander" to "installed_in_scheduler=false-parse-error-is-a-value",
        "schedule_slo_probe" to "installed_in_log_sink=false-bounded-aggregator-only",
    )

    val NOT_SUITABLE: List<Pair<String, String>> = listOf(
        "handler_postdelayed_long_period" to "explicitly-refused-RTC_WAKEUP-alarm-instead",
        "execution_conclusion_in_security_boundary" to "explicitly-refused-all-NDJSON-security_boundary-false",
        "backlog_catch_up_by_default" to "explicitly-refused-coalesce-is-correct-behaviour",
        "rrule_parse_exception" to "explicitly-refused-ParseError-value-lets-UI-ask",
        "workmanager_dependency" to "explicitly-refused-board17-boundary",
        "foreground_service_from_receiver" to "explicitly-refused-board17-boundary",
        "notification_channel_creation" to "explicitly-refused-board17-boundary",
        "localised_reason_strings_in_contract" to "explicitly-refused-board15-string-table",
    )

    private val NO_DEVICE_KEYS = listOf(
        "oem_doze_deep_sleep_delay_distribution",
        "exact_alarm_revocation_state_changed_broadcast",
        "force_stop_then_cold_start_catch_up",
        "timezone_switch_rearm_trigger_displacement",
        "dst_cross_timezone_replay_pixels",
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

    fun invariants(facts: List<Fact> = ScheduledCapabilityProbe.facts): List<String> = buildList {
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

    fun counts(facts: List<Fact> = ScheduledCapabilityProbe.facts): Triple<Int, Int, Int> = Triple(
        facts.count { it.state == State.AVAILABLE },
        facts.count { it.state == State.DEGRADED },
        facts.count { it.state == State.ABSENT },
    )

    data class DisabledReport(
        val ticks: Int,
        val netCount: Int,
        val procCount: Int,
        val tokenReadCount: Int,
        val alarmArmCount: Int,
        val enabledControlNet: Int,
        val mutationAlarmArms: Int,
    ) {
        val zeroSideEffects: Boolean get() =
            netCount == 0 && procCount == 0 && tokenReadCount == 0 && alarmArmCount == 0
        val clean: Boolean get() =
            zeroSideEffects && enabledControlNet > 0 && mutationAlarmArms > 0
    }

    fun gate(enabled: Boolean, intent: Boolean): Boolean = enabled && intent

    fun disabledState(ticks: Int = DISABLED_TICKS, seed: Long = SEED): DisabledReport {
        val rnd = java.util.Random(seed)
        var net = 0; var proc = 0; var token = 0; var arm = 0
        var enabledNet = 0; var mutationArm = 0
        repeat(ticks) {
            val wantsNet = rnd.nextInt(3) == 0
            val wantsProc = rnd.nextInt(5) == 0
            val wantsToken = rnd.nextInt(7) == 0
            val wantsArm = rnd.nextInt(11) == 0
            if (gate(false, wantsNet)) net++
            if (gate(false, wantsProc)) proc++
            if (gate(false, wantsToken)) token++
            if (gate(false, wantsArm)) arm++
            if (gate(true, wantsNet)) enabledNet++
            if (wantsArm) mutationArm++
        }
        return DisabledReport(ticks, net, proc, token, arm, enabledNet, mutationArm)
    }

    fun line(): String {
        val f = facts
        val (available, degraded, absent) = counts(f)
        val v = invariants(f)
        val d = disabledState()
        val (provided, partial, absentGaps) = ScheduledTaskSurfaceContract.counts()
        return buildString(780) {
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
            append(",\"board16_implemented\":true")
            append(",\"calibrations\":").append(ScheduledContractCalibration.ROWS.size)
            append(",\"measured\":").append(
                f.count { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
            append(",\"invariant_violations\":").append(v.size)
            append(",\"disabled_ticks\":").append(d.ticks)
            append(",\"disabled_zero_side_effects\":").append(d.zeroSideEffects)
            append(",\"enabled_control_net\":").append(d.enabledControlNet)
            append(",\"mutation_alarm_arms\":").append(d.mutationAlarmArms)
            append(",\"simulated_evidence\":true")
            append(",\"security_boundary\":false")
            append(",\"evidence_note\":\"declared-static-matrix-jvm-gate-model-no-device-trace-no-production-install\"")
            append('}')
        }
    }
}
