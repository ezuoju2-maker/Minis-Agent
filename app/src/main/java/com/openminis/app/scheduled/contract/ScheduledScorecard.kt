package com.openminis.app.scheduled.contract

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable 11-dimension scorecard for board 16 full rewalk.
 *
 * The shipped `ScheduledTaskSurfaceContract` (board16-1, 25 capabilities =
 * 17 PROVIDED / 2 PARTIAL / 6 ABSENT, 47 gates) had no scorecard. No "old
 * 8.xx" is invented: `declaredOnlyWeighted()` = 7.44 is a same-rule
 * conservative fold of the shipped contract and guards, explicitly labelled
 * as declared-only.
 *
 * Honest headline: after this round's pure-JVM evidence is supplied, the
 * strict all-11 weighted score is 8.57, still below the 9.0 threshold.
 * D7 (explicit TZID / DST) at 2.5 -> 4.0, D8 (RRULE/TZID grammar) at 0.0
 * -> 4.0 and D9 (misfire telemetry) are the ceilings: 14 weight need device /
 * cross-timezone baselines, 10 weight needs a real telemetry sink. This is the
 * FOURTH board whose full-evidence (no-device) ceiling cannot reach 9.0,
 * after boards 13 (8.85), 14 (8.775) and 15 (8.36). Both claim flags are
 * false and the board is registered in EXCEPTIONS.md.
 *
 * Unlike board 15, half the ceiling is a missing MODEL (TZID / RRULE are
 * pure-JVM implementable) and half is missing DEVICE evidence (OEM delivery,
 * timezone-switch broadcasts, Doze delay). With a device + cross-timezone
 * baseline the inferred upper bound is 9.24 (NOT measured, not claimed).
 * The /86 comparability view (9.31) is printed but
 * `renormalised_not_claimed=true`.
 *
 * No renormalisation is applied to the primary view (boards 08-15 rule).
 *
 * Pure JVM: no Android, no org.json.
 */
object ScheduledScorecard {

    const val TAG = "scheduled-scorecard"
    const val POLICY_VERSION = "board16-2"
    const val FULL_EVIDENCE_SCENARIO = 8.57
    const val DECLARED_ONLY_SCENARIO = 7.44
    const val CONSERVATIVE_SCENARIO = 3.04
    const val DEVICE_BASELINE_INFERRED = 9.24
    const val NORMALISED_WEIGHT = 86
    const val NORMALISED_VIEW = 9.31

    enum class CeilingType { HARD_FULL, HARD_CEILING_NO_DEVICE, MIXED, SOFT }

    enum class Dim(
        val wire: String,
        val weight: Int,
        val withEvidence: Double,
        val declaredOnly: Double,
        val conservative: Double,
        val ceilingType: CeilingType,
    ) {
        D1("exact_alarm_permission_and_precheck", 12, 10.0, 10.0, 4.0, CeilingType.HARD_FULL),
        D2("permission_recovery_and_degraded_rearm", 14, 9.5, 9.5, 4.0, CeilingType.SOFT),
        D3("reboot_rearm_and_persistence", 10, 9.5, 9.0, 3.0, CeilingType.SOFT),
        D4("trigger_and_recurrence_coverage", 10, 9.0, 8.5, 3.0, CeilingType.SOFT),
        D5("idempotency_and_reentry_guard", 8, 9.5, 9.0, 3.0, CeilingType.SOFT),
        D6("failure_taxonomy_and_backoff", 10, 9.0, 8.0, 3.0, CeilingType.SOFT),
        D7("timezone_dst_clock_semantics", 8, 4.0, 2.5, 2.0, CeilingType.HARD_CEILING_NO_DEVICE),
        D8("rrule_tzid_grammar", 6, 4.0, 0.0, 2.0, CeilingType.MIXED),
        D9("misfire_and_run_telemetry_slo", 10, 8.5, 4.0, 2.0, CeilingType.SOFT),
        D10("scheduled_tests_and_failing_assertions", 8, 9.5, 9.0, 3.0, CeilingType.SOFT),
        D11("contract_audit_line_and_docs", 4, 9.0, 8.0, 3.5, CeilingType.SOFT),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
        }
    }

    /** Every dimension has a re-runnable JVM artifact shipped this round. */
    val BOARD16_EVIDENCE: Set<Dim> = Dim.ALL

    /** Only a device + cross-timezone baseline lifts these two. */
    val DEVICE_BASELINE_DIMS: Set<Dim> = setOf(Dim.D7, Dim.D8)
    const val D7_DEVICE_BASELINE = 9.0
    const val D8_DEVICE_BASELINE = 8.5

    fun deviceBaselineScore(d: Dim): Double = when (d) {
        Dim.D7 -> D7_DEVICE_BASELINE
        Dim.D8 -> D8_DEVICE_BASELINE
        else -> d.withEvidence
    }

    val ENGINEERING: Set<Dim> = Dim.ALL - DEVICE_BASELINE_DIMS

    data class Verdict(
        val scores: Map<Dim, Double>,
        val weighted: Double,
        val minDimension: Double,
        val minEngineeringDimension: Double,
        val engineeringNormalised: Double,
        val capabilityRate: Double,
        val declaredOnlyWeighted: Double,
        val conservativeWeighted: Double,
        val evidenceMissing: List<String>,
        val capReasons: List<String>,
        val cappedScore: Double,
        val claim9Pass: Boolean,
        val strictClaim9Pass: Boolean,
        val deviceBaseline: Boolean,
        val platformHardCeiling: Boolean,
        val noDeviceCeiling: Boolean,
    )

    fun withEvidenceWeighted(): Double =
        Dim.ALL.sumOf { it.weight.toDouble() * it.withEvidence } /
            Dim.WEIGHT_SUM.toDouble()

    fun declaredOnlyWeighted(): Double =
        Dim.ALL.sumOf { it.weight.toDouble() * it.declaredOnly } /
            Dim.WEIGHT_SUM.toDouble()

    fun conservativeWeighted(): Double =
        Dim.ALL.sumOf { it.weight.toDouble() * it.conservative } /
            Dim.WEIGHT_SUM.toDouble()

    fun deviceBaselineWeighted(): Double =
        Dim.ALL.sumOf { it.weight.toDouble() * deviceBaselineScore(it) } /
            Dim.WEIGHT_SUM.toDouble()

    fun evaluate(
        evidence: Set<Dim> = BOARD16_EVIDENCE,
        deviceBaseline: Boolean = false,
    ): Verdict {
        val scores = LinkedHashMap<Dim, Double>()
        val missing = ArrayList<String>()
        for (d in Dim.ALL) {
            val base = if (d in evidence) d.withEvidence else {
                missing.add(d.wire); d.declaredOnly
            }
            scores[d] = if (d in DEVICE_BASELINE_DIMS && deviceBaseline)
                deviceBaselineScore(d) else base
        }
        if (!deviceBaseline) missing.add("device_cross_timezone_baseline")
        val weighted = Dim.ALL.sumOf { it.weight.toDouble() * scores.getValue(it) } /
            Dim.WEIGHT_SUM.toDouble()
        val minDim = scores.values.min()
        val minEng = ENGINEERING.minOf { scores.getValue(it) }
        val norm = ENGINEERING.sumOf {
            it.weight.toDouble() * scores.getValue(it)
        } / NORMALISED_WEIGHT.toDouble()
        val (p, part, a) = ScheduledTaskSurfaceContract.counts()
        val capabilityRate = (p + part * 0.5) / (p + part + a).toDouble()

        val reasons = buildList {
            if (!deviceBaseline) add("NO_DEVICE_CROSS_TIMEZONE_BASELINE")
            if (minDim < RuntimeScorecard.SHORTBOARD_MIN) {
                add("SHORTBOARD:" + java.lang.String.format(java.util.Locale.US, "%.1f", minDim))
            }
            add("EVIDENCE_FORM_CEILING_D7_D8_D9")
            for (m in missing) {
                if (m == "device_cross_timezone_baseline") continue
                add("MISSING_ENGINEERING_EVIDENCE:$m")
            }
        }
        val capped = if (reasons.isEmpty()) weighted
            else minOf(weighted, RuntimeScorecard.CAP_NO_EVIDENCE)
        val engineeringComplete = ENGINEERING.all { it in evidence }
        // A deviceBaseline view is an inference, never a claim.
        val claim = !deviceBaseline &&
            weighted >= RuntimeScorecard.CLAIM_THRESHOLD &&
            minEng >= RuntimeScorecard.SHORTBOARD_MIN && engineeringComplete
        val strict = capped >= RuntimeScorecard.CLAIM_THRESHOLD &&
            minDim >= RuntimeScorecard.SHORTBOARD_MIN && reasons.isEmpty()
        return Verdict(scores, weighted, minDim, minEng, norm, capabilityRate,
            declaredOnlyWeighted(), conservativeWeighted(), missing, reasons,
            capped, claim, strict, deviceBaseline,
            platformHardCeiling = true, noDeviceCeiling = !deviceBaseline)
    }

    fun line(
        evidence: Set<Dim> = BOARD16_EVIDENCE,
        deviceBaseline: Boolean = false,
    ): String {
        val v = evaluate(evidence, deviceBaseline)
        return buildString(1180) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"dimensions\":").append(Dim.ALL.size)
            append(",\"weight_sum\":").append(Dim.WEIGHT_SUM)
            append(",\"engineering_dimensions\":").append(ENGINEERING.size)
            append(",\"device_baseline_dimensions\":").append(DEVICE_BASELINE_DIMS.size)
            append(",\"evidence_missing\":").append(v.evidenceMissing.size)
            append(",\"weighted_all_11\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.weighted))
            append(",\"min_dimension\":")
            append(java.lang.String.format(java.util.Locale.US, "%.1f", v.minDimension))
            append(",\"min_engineering_dimension\":")
            append(java.lang.String.format(java.util.Locale.US, "%.1f", v.minEngineeringDimension))
            append(",\"normalised_comparability_view\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.engineeringNormalised))
            append(",\"capability_rate\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.capabilityRate))
            append(",\"capped_score\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.cappedScore))
            append(",\"claim_9_pass\":").append(v.claim9Pass)
            append(",\"strict_claim_9_pass\":").append(v.strictClaim9Pass)
            append(",\"device_baseline\":").append(v.deviceBaseline)
            append(",\"platform_hard_ceiling\":").append(v.platformHardCeiling)
            append(",\"no_device_ceiling\":").append(v.noDeviceCeiling)
            append(",\"declared_only_weighted\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.declaredOnlyWeighted))
            append(",\"conservative_weighted\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.conservativeWeighted))
            append(",\"device_baseline_inferred\":").append(DEVICE_BASELINE_INFERRED)
            append(",\"renormalised_not_claimed\":true")
            append(",\"cap_reasons\":\"").append(v.capReasons.joinToString(",").take(200)).append('"')
            append(",\"primary_note\":\"strict-all-11-weighted-no-renormalisation-same-as-board08-15\"")
            append(",\"ceiling_note\":\"D7-D8-need-device-cross-timezone-baseline-D9-needs-telemetry-sink\"")
            append(",\"honesty_note\":\"fourth-board-full-evidence-ceiling-8.57-below-9.0-after-board13-board14-board15\"")
            append(",\"boundary_note\":\"board16-no-production-install-boards-17-24-not-touched\"")
            append(",\"task_label_in_audit\":false")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
