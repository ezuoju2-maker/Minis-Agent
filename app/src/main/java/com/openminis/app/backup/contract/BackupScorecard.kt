package com.openminis.app.backup.contract

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable 11-dimension scorecard for board 18 full rewalk.
 *
 * The shipped `BackupSurfaceContract` (board18-1, 27 capabilities =
 * 19 PROVIDED / 2 PARTIAL / 6 ABSENT, 49 gates) had no scorecard. No "old
 * score" is invented: `declaredOnlyWeighted()` = 8.35 is a same-rule fold of
 * the shipped contract, guards and source facts, explicitly labelled as
 * declared-only.
 *
 * Honest headline: the strict all-11 weighted score is 8.93, but
 * `CAP_NO_EVIDENCE=8.9` is triggered (MEASURED@DEVICE = 0), so the
 * declarable score is **8.90 < CLAIM_THRESHOLD=9.0**. This is the SIXTH board
 * whose evidence ceiling cannot reach 9.0, after 13 (8.85), 14 (8.775),
 * 15 (8.36), 16 (8.57) and 17 (8.95 raw / 8.90 declarable). Both claim flags
 * are false; registered in EXCEPTIONS.md II.
 *
 * D8 (producer-side verify-by-reopen, 0 implementation, 8 weight) is the one
 * structural hard ceiling; D10 (no SLO denominator) and D11 (three drifted
 * audit constants) are evidence gaps. The body D1-D7 (76 weight) scores
 * 723/76 = 9.51 — the most complete body among boards 13-18. The /92
 * comparability view (9.36) is printed but `renormalised_not_claimed=true`;
 * the device-baseline inference (9.42) is NOT measured and NOT claimed.
 *
 * No renormalisation is applied to the primary view (boards 08-17 rule).
 *
 * Pure JVM: no Android, no org.json.
 */
object BackupScorecard {

    const val TAG = "backup-scorecard"
    const val POLICY_VERSION = "board18-2"
    const val FULL_EVIDENCE_RAW = 8.93
    const val DECLARABLE_SCORE = 8.90
    const val DECLARED_ONLY_SCENARIO = 8.35
    const val CONSERVATIVE_SCENARIO = 3.69
    const val DEVICE_BASELINE_INFERRED = 9.42
    const val NORMALISED_WEIGHT = 92
    const val NORMALISED_VIEW = 9.36
    const val BODY_WEIGHT = 76
    const val BODY_SCORE = 9.51

    enum class CeilingType { HARD_FULL, HARD_NO_MODEL, MIXED, SOFT }

    enum class Dim(
        val wire: String,
        val weight: Int,
        val withEvidence: Double,
        val declaredOnly: Double,
        val conservative: Double,
        val ceilingType: CeilingType,
    ) {
        D1("platform_extraction_and_allowbackup", 12, 10.0, 10.0, 8.0, CeilingType.HARD_FULL),
        D2("custom_format_and_version_negotiation", 12, 9.5, 9.5, 4.0, CeilingType.HARD_FULL),
        D3("package_encryption_and_key_boundary", 12, 9.5, 9.5, 3.0, CeilingType.SOFT),
        D4("export_integrity_and_sensitive_exclusion", 10, 9.0, 9.0, 3.5, CeilingType.SOFT),
        D5("import_integrity_and_path_safety", 12, 9.5, 9.5, 4.0, CeilingType.SOFT),
        D6("restore_transaction_atomicity", 10, 9.5, 9.5, 3.0, CeilingType.SOFT),
        D7("room_schema_and_downgrade_guard", 8, 9.5, 9.5, 3.0, CeilingType.HARD_FULL),
        D8("producer_verify_by_reopen", 8, 4.0, 1.0, 1.0, CeilingType.HARD_NO_MODEL),
        D9("post_restore_device_state", 8, 9.0, 8.5, 4.0, CeilingType.SOFT),
        D10("backup_restore_telemetry_slo", 4, 7.5, 3.0, 1.0, CeilingType.SOFT),
        D11("test_coverage_and_contract_audit", 4, 9.0, 6.0, 2.0, CeilingType.SOFT),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
        }
    }

    /** Every dimension has a re-runnable JVM artifact shipped this round. */
    val BOARD18_EVIDENCE: Set<Dim> = Dim.ALL

    /** Only D8 is a structural no-model ceiling; it is excluded from /92. */
    val DEVICE_BASELINE_DIMS: Set<Dim> = setOf(Dim.D8)
    const val D8_DEVICE_BASELINE = 8.5

    fun deviceBaselineScore(d: Dim): Double = when (d) {
        Dim.D4 -> 9.5
        Dim.D8 -> D8_DEVICE_BASELINE
        Dim.D9 -> 9.5
        Dim.D10 -> 8.5
        Dim.D11 -> 9.0
        else -> d.withEvidence
    }

    val ENGINEERING: Set<Dim> = Dim.ALL - DEVICE_BASELINE_DIMS

    /** D1-D7 body: 723/76 = 9.51, the highest body among boards 13-18. */
    val BODY: Set<Dim> = setOf(Dim.D1, Dim.D2, Dim.D3, Dim.D4, Dim.D5, Dim.D6, Dim.D7)

    data class Verdict(
        val scores: Map<Dim, Double>,
        val weighted: Double,
        val minDimension: Double,
        val declaredOnlyMin: Double,
        val minEngineeringDimension: Double,
        val engineeringNormalised: Double,
        val bodyScore: Double,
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

    fun bodyWeighted(scores: Map<Dim, Double> = Dim.ALL.associateWith { it.withEvidence }): Double =
        BODY.sumOf { it.weight.toDouble() * scores.getValue(it) } /
            BODY_WEIGHT.toDouble()

    fun evaluate(
        evidence: Set<Dim> = BOARD18_EVIDENCE,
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
        val (p, part, a) = BackupSurfaceContract.counts()
        val capabilityRate = (p + part * 0.5) / (p + part + a).toDouble()

        val reasons = buildList {
            if (!deviceBaseline) add("NO_DEVICE_BASELINE")
            if (minDim < RuntimeScorecard.SHORTBOARD_MIN) {
                add("SHORTBOARD:" + java.lang.String.format(java.util.Locale.US, "%.1f", minDim))
            }
            add("PRODUCER_REOPEN_MISSING")
            add("EVIDENCE_FORM_CEILING_D8_D10_D11")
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
        return Verdict(scores, weighted, minDim, declaredMin, minEng, norm,
            bodyWeighted(scores), capabilityRate, declaredOnlyWeighted(),
            conservativeWeighted(), missing, reasons, capped, claim, strict,
            deviceBaseline, platformHardCeiling = true,
            noDeviceCeiling = !deviceBaseline)
    }

    fun line(
        evidence: Set<Dim> = BOARD18_EVIDENCE,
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
            append(",\"body_d1_d7_score\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.bodyScore))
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
            append(",\"primary_note\":\"strict-all-11-weighted-no-renormalisation-same-as-board08-17\"")
            append(",\"ceiling_note\":\"D8-producer-reopen-missing-D10-slo-denominator-D11-audit-constants-drift\"")
            append(",\"honesty_note\":\"sixth-board-full-evidence-raw-8.93-capped-8.90-below-9.0\"")
            append(",\"boundary_note\":\"board18-no-production-install-boards-19-24-not-touched\"")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
