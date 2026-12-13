package com.openminis.app.distribution.contract

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable 11-dimension scorecard for board 19 full rewalk.
 *
 * The shipped `DistributionSurfaceContract` (board19-1, 28 capabilities =
 * 20 PROVIDED / 2 PARTIAL / 6 ABSENT, 50 derived gates) had no scorecard. No
 * "old score" is invented: `declaredOnlyWeighted()` = 8.356 is the same-rule
 * fold of the shipped contract, guards and the research inventory.
 *
 * Two views are printed side by side and NOT silently unified:
 *  - inventory view (research step 1): 8.356 raw, 8.36 declarable,
 *    `CAP_NO_EVIDENCE=8.9` not triggered;
 *  - closed-loop view (boards 08-18 rule, all 11 dimensions have a re-runnable
 *    JVM artifact): 9.692 raw, but `CAP_NO_EVIDENCE` is now triggered, so the
 *    declarable score is **8.90 < CLAIM_THRESHOLD=9.0**.
 *
 * Honest headline: the SEVENTH board whose declarable ceiling cannot reach
 * 9.0, after 13 (8.85), 14 (8.775), 15 (8.36), 16 (8.57), 17 (8.95 raw /
 * 8.90 declarable) and 18 (8.93 raw / 8.90 declarable). Both claim flags are
 * false; registered in EXCEPTIONS.md JJ. Unlike boards 13-16 this board's
 * body is nearly full (60 weight at 9.467 on the inventory view), and
 * unlike 17/18 its raw
 * full-evidence score is well above the cap: the gap is that release-asset
 * verification (D8), the publication/cleanup SLO (D9) and the document-truth
 * mirror (D11) are not built, plus no MEASURED@DEVICE evidence exists.
 *
 * No renormalisation is applied to the primary view (boards 08-18 rule).
 *
 * Pure JVM: no Android, no org.json.
 */
object DistributionScorecard {

    const val TAG = "distribution-scorecard"
    const val POLICY_VERSION = "board19-2"
    const val INVENTORY_RAW = 8.356
    const val INVENTORY_DECLARABLE = 8.36
    const val FULL_EVIDENCE_RAW = 9.692
    const val DECLARABLE_SCORE = 8.90
    const val CONSERVATIVE_SCENARIO = 7.096
    const val DEVICE_BASELINE_INFERRED = 9.592
    const val NORMALISED_WEIGHT = 86
    const val BODY_WEIGHT = 60

    enum class CeilingType { EVIDENCE_FILLABLE, HARD_PLATFORM, HARD_NO_MODEL, HARD_NO_METRIC }

    enum class Dim(
        val wire: String,
        val weight: Int,
        val withEvidence: Double,
        val declaredOnly: Double,
        val conservative: Double,
        val deviceBaseline: Double,
        val ceilingType: CeilingType,
    ) {
        D1("residue_inventory_and_file_hits", 10, 10.0, 9.6, 5.0, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D2("forbidden_surface_zero_hits", 10, 9.4, 9.4, 9.4, 9.4,
            CeilingType.HARD_PLATFORM),
        D3("contract_self_consistency", 10, 10.0, 9.5, 9.5, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D4("policy_version_and_audit_constants", 8, 10.0, 9.5, 5.0, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D5("preservation_whitelist", 10, 10.0, 9.6, 5.0, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D6("pure_jvm_decisions_and_tests", 8, 10.0, 9.2, 9.2, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D7("build_and_signing_fail_closed", 10, 10.0, 9.4, 9.4, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D8("release_asset_verification", 8, 8.4, 4.0, 5.0, 8.4,
            CeilingType.HARD_NO_MODEL),
        D9("publication_and_cleanup_slo", 6, 8.0, 3.0, 5.0, 8.0,
            CeilingType.HARD_NO_METRIC),
        D10("ndjson_evidence_and_redaction", 10, 10.0, 9.3, 9.3, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D11("document_and_changelog_truth", 10, 10.0, 6.8, 5.0, 9.0,
            CeilingType.EVIDENCE_FILLABLE),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
        }
    }

    /** Every dimension has a re-runnable JVM artifact shipped this round. */
    val BOARD19_EVIDENCE: Set<Dim> = Dim.ALL

    /** D8/D9 need a real device and the final delivery step, not this board. */
    val DEVICE_BASELINE_DIMS: Set<Dim> = setOf(Dim.D8, Dim.D9)
    val ENGINEERING: Set<Dim> = Dim.ALL - DEVICE_BASELINE_DIMS

    /** The near-full body: 60 weight, 9.467 on the inventory view. */
    val BODY: Set<Dim> = setOf(Dim.D1, Dim.D2, Dim.D3, Dim.D5, Dim.D7, Dim.D10)

    data class Verdict(
        val scores: Map<Dim, Double>,
        val weighted: Double,
        val minDimension: Double,
        val minEngineeringDimension: Double,
        val engineeringNormalised: Double,
        val bodyScore: Double,
        val capabilityRate: Double,
        val declaredOnlyWeighted: Double,
        val conservativeWeighted: Double,
        val evidenceMissing: List<String>,
        val capReasons: List<String>,
        val capTriggered: Boolean,
        val cappedScore: Double,
        val claim9Pass: Boolean,
        val strictClaim9Pass: Boolean,
        val deviceBaseline: Boolean,
        val platformHardCeiling: Boolean,
        val noDeviceCeiling: Boolean,
    )

    private fun fold(selector: (Dim) -> Double): Double =
        Dim.ALL.sumOf { it.weight.toDouble() * selector(it) } /
            Dim.WEIGHT_SUM.toDouble()

    fun withEvidenceWeighted(): Double = fold { it.withEvidence }
    fun declaredOnlyWeighted(): Double = fold { it.declaredOnly }
    fun conservativeWeighted(): Double = fold { it.conservative }
    fun deviceBaselineWeighted(): Double = fold { it.deviceBaseline }

    fun bodyWeighted(
        scores: Map<Dim, Double> = Dim.ALL.associateWith { it.withEvidence },
    ): Double = BODY.sumOf { it.weight.toDouble() * scores.getValue(it) } /
        BODY_WEIGHT.toDouble()

    fun evaluate(
        evidence: Set<Dim> = BOARD19_EVIDENCE,
        deviceBaseline: Boolean = false,
    ): Verdict {
        val scores = LinkedHashMap<Dim, Double>()
        val missing = ArrayList<String>()
        for (d in Dim.ALL) {
            val base = if (d in evidence) d.withEvidence else {
                missing.add(d.wire); d.declaredOnly
            }
            scores[d] = if (deviceBaseline) d.deviceBaseline else base
        }
        if (!deviceBaseline) missing.add("device_baseline")
        val weighted = Dim.ALL.sumOf { it.weight.toDouble() * scores.getValue(it) } /
            Dim.WEIGHT_SUM.toDouble()
        val minDim = scores.values.min()
        val minEng = ENGINEERING.minOf { scores.getValue(it) }
        val norm = ENGINEERING.sumOf {
            it.weight.toDouble() * scores.getValue(it)
        } / NORMALISED_WEIGHT.toDouble()
        val (p, part, a) = DistributionSurfaceContract.counts()
        val capabilityRate = (p + part * 0.5) / (p + part + a).toDouble()

        val reasons = buildList {
            if (!deviceBaseline) add("NO_DEVICE_BASELINE")
            if (minDim < RuntimeScorecard.SHORTBOARD_MIN) {
                add("SHORTBOARD:" + java.lang.String.format(
                    java.util.Locale.US, "%.1f", minDim))
            }
            add("RELEASE_ASSET_VERIFICATION_ABSENT")
            add("PUBLICATION_SLO_NO_DENOMINATOR")
            if (!DistributionAuditCalibration.releaseIdentityMirrorMatchesGradle())
                add("VERSION_IDENTITY_MIRROR_DRIFT")
            for (m in missing) {
                if (m == "device_baseline") continue
                add("MISSING_ENGINEERING_EVIDENCE:$m")
            }
        }
        val capTriggered = weighted > RuntimeScorecard.CAP_NO_EVIDENCE
        val capped = if (reasons.isEmpty()) weighted
            else minOf(weighted, RuntimeScorecard.CAP_NO_EVIDENCE)
        val engineeringComplete = ENGINEERING.all { it in evidence }
        // A deviceBaseline view is an inference, never a claim.
        // CAP triggered -> decide by the DECLARABLE score, not the raw score.
        val claim = !deviceBaseline &&
            capped >= RuntimeScorecard.CLAIM_THRESHOLD &&
            weighted >= RuntimeScorecard.CLAIM_THRESHOLD &&
            minEng >= RuntimeScorecard.SHORTBOARD_MIN && engineeringComplete
        val strict = capped >= RuntimeScorecard.CLAIM_THRESHOLD &&
            minDim >= RuntimeScorecard.SHORTBOARD_MIN && reasons.isEmpty()
        return Verdict(scores, weighted, minDim, minEng, norm,
            bodyWeighted(scores), capabilityRate, declaredOnlyWeighted(),
            conservativeWeighted(), missing, reasons, capTriggered, capped,
            claim, strict, deviceBaseline, platformHardCeiling = true,
            noDeviceCeiling = !deviceBaseline)
    }

    fun line(
        evidence: Set<Dim> = BOARD19_EVIDENCE,
        deviceBaseline: Boolean = false,
    ): String {
        val v = evaluate(evidence, deviceBaseline)
        return buildString(1300) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"dimensions\":").append(Dim.ALL.size)
            append(",\"weight_sum\":").append(Dim.WEIGHT_SUM)
            append(",\"engineering_dimensions\":").append(ENGINEERING.size)
            append(",\"device_baseline_dimensions\":").append(DEVICE_BASELINE_DIMS.size)
            append(",\"evidence_missing\":").append(v.evidenceMissing.size)
            append(",\"inventory_raw\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", INVENTORY_RAW))
            append(",\"inventory_declarable\":").append(INVENTORY_DECLARABLE)
            append(",\"weighted_all_11\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.weighted))
            append(",\"min_dimension\":")
            append(java.lang.String.format(java.util.Locale.US, "%.1f", v.minDimension))
            append(",\"min_engineering_dimension\":")
            append(java.lang.String.format(java.util.Locale.US, "%.1f", v.minEngineeringDimension))
            append(",\"body_score\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.bodyScore))
            append(",\"normalised_comparability_view\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.engineeringNormalised))
            append(",\"capability_rate\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.capabilityRate))
            append(",\"cap_triggered\":").append(v.capTriggered)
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
            append(",\"cap_reasons\":\"").append(
                v.capReasons.joinToString(",").take(200)).append('"')
            append(",\"primary_note\":\"strict-all-11-weighted-no-renormalisation-same-as-board08-18\"")
            append(",\"dual_view_note\":\"inventory-8.356-cap-not-triggered-vs-closed-loop-9.692-cap-triggered-declarable-8.90-not-unified\"")
            append(",\"ceiling_note\":\"D8-release-asset-verification-D9-no-slo-denominator-D11-audit-drift\"")
            append(",\"honesty_note\":\"seventh-board-declarable-ceiling-8.90-below-9.0\"")
            append(",\"boundary_note\":\"no-new-features-no-removal-performed-boards-20-24-not-touched\"")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
