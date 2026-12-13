package com.openminis.app.board24.contract

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable 11-dimension scorecard for board 24 full rewalk.
 *
 * Two views are printed side by side and NOT silently unified: inventory
 * (step-one truth, 7.594, cap not triggered) and closed loop (the boards
 * 08-23 rule, all 11 dimensions have a re-runnable JVM artifact) whose
 * raw 9.533 is capped by CAP_NO_EVIDENCE=8.9 to a declarable 8.90 < 9.0.
 *
 * Honest headline: the TWELFTH board whose declarable ceiling cannot
 * reach 9.0. Both claim flags are false; registered in EXCEPTIONS.md OO.
 * No renormalisation is applied to the primary view.
 *
 * Pure JVM: no Android, no org.json.
 */
object Board24Scorecard {

    const val TAG = "board24-scorecard"
    const val POLICY_VERSION = "board24-2"
    const val INVENTORY_RAW = 7.594
    const val INVENTORY_DECLARABLE = 7.59
    const val FULL_EVIDENCE_RAW = 9.533
    const val DECLARABLE_SCORE = 8.90
    const val CONSERVATIVE_SCENARIO = 8.563
    const val DEVICE_BASELINE_INFERRED = 9.577
    const val NORMALISED_VIEW = 9.587
    const val NORMALISED_WEIGHT = 88
    const val BODY_WEIGHT = 42
    const val CAPABILITIES = 36
    const val PROVIDED = 31
    const val PARTIAL = 2
    const val ABSENT = 3

    enum class CeilingType {
        EVIDENCE_FILLABLE, HARD_PLATFORM, HARD_NO_DEVICE,
        HARD_PLATFORM_AND_NO_DEVICE
    }

    enum class Dim(
        val wire: String,
        val weight: Int,
        val withEvidence: Double,
        val declaredOnly: Double,
        val conservative: Double,
        val deviceBaseline: Double,
        val ceilingType: CeilingType,
    ) {
        D1("gap_inventory_multisplit", 9, 9.9, 8.9, 9.40, 9.9,
            CeilingType.EVIDENCE_FILLABLE),
        D2("shipped_security_contract_freeze", 11, 9.8, 9.3, 9.55, 9.8,
            CeilingType.EVIDENCE_FILLABLE),
        D3("new_surface_selection_no_overlap", 11, 9.6, 8.2, 8.90, 9.6,
            CeilingType.EVIDENCE_FILLABLE),
        D4("replay_golden_trace_gate", 12, 9.6, 6.8, 8.20, 9.6,
            CeilingType.EVIDENCE_FILLABLE),
        D5("response_cache_governance", 10, 9.5, 6.5, 8.00, 9.5,
            CeilingType.EVIDENCE_FILLABLE),
        D6("structured_output_bounded_repair", 10, 9.5, 7.4, 8.45, 9.5,
            CeilingType.EVIDENCE_FILLABLE),
        D7("resource_budget_global_cancel", 10, 9.2, 7.2, 8.20, 9.4,
            CeilingType.HARD_NO_DEVICE),
        D8("capability_negotiation_degrade", 8, 9.0, 8.4, 8.70, 9.3,
            CeilingType.HARD_PLATFORM_AND_NO_DEVICE),
        D9("twentieth_audit_bridge", 8, 9.6, 6.9, 8.25, 9.6,
            CeilingType.EVIDENCE_FILLABLE),
        D10("contract_truth_and_ci_mutation", 7, 9.6, 6.6, 8.10, 9.6,
            CeilingType.EVIDENCE_FILLABLE),
        D11("docs_truth_and_device_evidence", 4, 9.4, 6.4, 7.90, 9.4,
            CeilingType.HARD_NO_DEVICE),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
        }
    }

    val BOARD24_EVIDENCE: Set<Dim> = Dim.ALL
    val DEVICE_BASELINE_DIMS: Set<Dim> = setOf(Dim.D7, Dim.D8, Dim.D11)
    val ENGINEERING: Set<Dim> = Dim.ALL - DEVICE_BASELINE_DIMS
    val NORMALISED_DIMS: Set<Dim> = Dim.ALL - setOf(Dim.D8, Dim.D11)
    val BODY: Set<Dim> = setOf(Dim.D4, Dim.D5, Dim.D6, Dim.D7)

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
        evidence: Set<Dim> = BOARD24_EVIDENCE,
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
        val norm = NORMALISED_DIMS.sumOf {
            it.weight.toDouble() * scores.getValue(it)
        } / NORMALISED_WEIGHT.toDouble()
        val (p, part, a) = Board24SurfaceContract.counts()
        val capabilityRate = (p + part * 0.5) / (p + part + a).toDouble()

        val reasons = buildList {
            if (!deviceBaseline) add("NO_DEVICE_BASELINE")
            if (minDim < RuntimeScorecard.SHORTBOARD_MIN) {
                add("SHORTBOARD:" + java.lang.String.format(
                    java.util.Locale.US, "%.1f", minDim))
            }
            add("NEW_SURFACES_REQUIRE_BUILD_NOT_EVIDENCE_ONLY")
            add("SHIPPED_CONTRACT_FREEZE_CONSTRAINT")
            add("NO_WORKFLOW_AUTO_MUTATION_STEP")
            add("NO_DEVICE_ASR_WAKELOCK_DOZE_ANR")
            add("HOT_PATH_INSTALLATION_ABSENT")
            if (Board24DocsTruth.shipped().missing.isNotEmpty())
                add("DOC_ARTIFACTS_MISSING")
            for (m in missing) {
                if (m == "device_baseline") continue
                add("MISSING_ENGINEERING_EVIDENCE:$m")
            }
        }
        val capTriggered = weighted > RuntimeScorecard.CAP_NO_EVIDENCE
        val capped = if (reasons.isEmpty()) weighted
            else minOf(weighted, RuntimeScorecard.CAP_NO_EVIDENCE)
        val engineeringComplete = ENGINEERING.all { it in evidence }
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
        evidence: Set<Dim> = BOARD24_EVIDENCE,
        deviceBaseline: Boolean = false,
    ): String {
        val v = evaluate(evidence, deviceBaseline)
        return buildString(1800) {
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
            append(",\"normalised_view\":").append(NORMALISED_VIEW)
            append(",\"renormalised_not_claimed\":true")
            append(",\"cap_reasons\":\"").append(
                v.capReasons.joinToString(",").take(260)).append('"')
            append(",\"primary_note\":\"strict-all-11-weighted-no-renormalisation-same-as-board08-23\"")
            append(",\"dual_view_note\":\"inventory-7.594-below-shortboard-cap-not-triggered-vs-closed-loop-9.533-cap-triggered-declarable-8.90-not-unified\"")
            append(",\"honesty_note\":\"twelfth-board-declarable-ceiling-8.90-below-9.0-seventh-cause-added-surfaces-not-built\"")
            append(",\"boundary_note\":\"no-root-no-market-distribution-no-cloud-dependency-wrapup-A-B-C-D-not-executed\"")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
