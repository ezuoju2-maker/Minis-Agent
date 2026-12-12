package com.openminis.app.service.contract

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable 11-dimension scorecard for board 17 full rewalk.
 *
 * The shipped `ForegroundServiceSurfaceContract` (board17-1, 26 capabilities
 * = 18 PROVIDED / 2 PARTIAL / 6 ABSENT, 48 gates) had no scorecard. No "old
 * score" is invented: `declaredOnlyWeighted()` = 8.12 is a same-rule fold of
 * the shipped contract, guards and source facts, explicitly labelled as
 * declared-only.
 *
 * Honest headline: the strict all-11 weighted score is 8.95, but
 * `CAP_NO_EVIDENCE=8.9` is triggered (MEASURED@DEVICE = 0), so the
 * declarable score is **8.90 < CLAIM_THRESHOLD=9.0**. This is the FIFTH board
 * whose evidence ceiling cannot reach 9.0, after 13 (8.85), 14 (8.775),
 * 15 (8.36) and 16 (8.57). Both claim flags are false; registered in
 * EXCEPTIONS.md HH.
 *
 * D8 (WorkManager / durable execution body, 0 implementation) and D9 (no SLO
 * denominator) are the two unbuilt blocks; the FGS / notification body itself
 * (D1-D7, 78 weight) is largely source-complete. The /94 comparability view
 * (9.27) is printed but `renormalised_not_claimed=true`; the device-baseline
 * inference (9.39) is NOT measured and NOT claimed.
 *
 * No renormalisation is applied to the primary view (boards 08-16 rule).
 *
 * Pure JVM: no Android, no org.json.
 */
object ServiceScorecard {

    const val TAG = "service-scorecard"
    const val POLICY_VERSION = "board17-2"
    const val FULL_EVIDENCE_RAW = 8.95
    const val DECLARABLE_SCORE = 8.90
    const val DECLARED_ONLY_SCENARIO = 8.12
    const val CONSERVATIVE_SCENARIO = 3.67
    const val DEVICE_BASELINE_INFERRED = 9.39
    const val NORMALISED_WEIGHT = 94
    const val NORMALISED_VIEW = 9.27

    enum class CeilingType { HARD_FULL, HARD_NO_MODEL, MIXED, SOFT }

    enum class Dim(
        val wire: String,
        val weight: Int,
        val withEvidence: Double,
        val declaredOnly: Double,
        val conservative: Double,
        val ceilingType: CeilingType,
    ) {
        D1("fgs_type_permissions_typed_start", 12, 10.0, 10.0, 8.0, CeilingType.HARD_FULL),
        D2("background_start_restriction_exemptions", 14, 9.5, 9.5, 4.0, CeilingType.SOFT),
        D3("refusal_timeout_death_recovery", 12, 9.5, 9.0, 3.0, CeilingType.SOFT),
        D4("channel_permission_hygiene_lockscreen", 12, 9.0, 8.5, 3.5, CeilingType.SOFT),
        D5("pending_intent_safety_back_stack", 8, 9.5, 9.5, 3.0, CeilingType.HARD_FULL),
        D6("stop_notification_residue_wakelock", 10, 9.5, 9.0, 3.0, CeilingType.SOFT),
        D7("clock_broadcast_rearm_ownership", 10, 9.0, 8.5, 4.0, CeilingType.SOFT),
        D8("workmanager_expedited_durable_body", 6, 4.0, 1.0, 1.0, CeilingType.HARD_NO_MODEL),
        D9("fgs_notification_runtime_slo", 6, 8.0, 3.0, 1.5, CeilingType.SOFT),
        D10("service_notification_test_coverage", 6, 8.5, 8.0, 3.0, CeilingType.SOFT),
        D11("contract_audit_line_and_docs", 4, 9.0, 6.5, 2.5, CeilingType.SOFT),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
        }
    }

    /** Every dimension has a re-runnable JVM artifact shipped this round. */
    val BOARD17_EVIDENCE: Set<Dim> = Dim.ALL

    /** Only D8 is a structural no-model ceiling; it is excluded from /94. */
    val DEVICE_BASELINE_DIMS: Set<Dim> = setOf(Dim.D8)
    const val D8_DEVICE_BASELINE = 8.5

    fun deviceBaselineScore(d: Dim): Double = when (d) {
        Dim.D4, Dim.D6, Dim.D7 -> 9.5
        Dim.D8 -> D8_DEVICE_BASELINE
        Dim.D9 -> 8.5
        Dim.D10, Dim.D11 -> 9.0
        else -> d.withEvidence
    }

    val ENGINEERING: Set<Dim> = Dim.ALL - DEVICE_BASELINE_DIMS

    data class Verdict(
        val scores: Map<Dim, Double>,
        val weighted: Double,
        val minDimension: Double,
        val declaredOnlyMin: Double,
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
        evidence: Set<Dim> = BOARD17_EVIDENCE,
        deviceBaseline: Boolean = false,
    ): Verdict {
        val scores = LinkedHashMap<Dim, Double>()
        val missing = ArrayList<String>()
        for (d in Dim.ALL) {
            val base = if (d in evidence) d.withEvidence else {
                missing.add(d.wire); d.declaredOnly
            }
            scores[d] = if (deviceBaseline) deviceBaselineScore(d) else base
        }
        if (!deviceBaseline) missing.add("device_baseline")
        val weighted = Dim.ALL.sumOf { it.weight.toDouble() * scores.getValue(it) } /
            Dim.WEIGHT_SUM.toDouble()
        val minDim = scores.values.min()
        val declaredMin = Dim.ALL.minOf { it.declaredOnly }
        val minEng = ENGINEERING.minOf { scores.getValue(it) }
        val norm = ENGINEERING.sumOf {
            it.weight.toDouble() * scores.getValue(it)
        } / NORMALISED_WEIGHT.toDouble()
        val (p, part, a) = ForegroundServiceSurfaceContract.counts()
        val capabilityRate = (p + part * 0.5) / (p + part + a).toDouble()

        val reasons = buildList {
            if (!deviceBaseline) add("NO_DEVICE_BASELINE")
            if (minDim < RuntimeScorecard.SHORTBOARD_MIN) {
                add("SHORTBOARD:" + java.lang.String.format(java.util.Locale.US, "%.1f", minDim))
            }
            add("DURABLE_EXECUTION_BODY_MISSING")
            add("EVIDENCE_FORM_CEILING_D8_D9")
            for (m in missing) {
                if (m == "device_baseline") continue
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
        return Verdict(scores, weighted, minDim, declaredMin, minEng, norm, capabilityRate,
            declaredOnlyWeighted(), conservativeWeighted(), missing, reasons,
            capped, claim, strict, deviceBaseline,
            platformHardCeiling = true, noDeviceCeiling = !deviceBaseline)
    }

    fun line(
        evidence: Set<Dim> = BOARD17_EVIDENCE,
        deviceBaseline: Boolean = false,
    ): String {
        val v = evaluate(evidence, deviceBaseline)
        return buildString(1220) {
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
            append(",\"declared_only_min\":")
            append(java.lang.String.format(java.util.Locale.US, "%.1f", v.declaredOnlyMin))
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
            append(",\"primary_note\":\"strict-all-11-weighted-no-renormalisation-same-as-board08-16\"")
            append(",\"ceiling_note\":\"D8-durable-body-missing-D9-slo-denominator-missing\"")
            append(",\"honesty_note\":\"fifth-board-full-evidence-raw-8.95-capped-8.90-below-9.0\"")
            append(",\"boundary_note\":\"board17-no-production-install-boards-18-24-not-touched\"")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
