package com.openminis.app.i18n.contract

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable 11-dimension scorecard for board 22 full rewalk.
 *
 * The shipped `I18nSurfaceContract` (board22-1, 31 capabilities = 23
 * PROVIDED / 2 PARTIAL / 6 ABSENT, 53 derived gates) had no scorecard
 * of its own; `LanguageScorecard` belongs to board 15 (language behaviour),
 * which is a different scope line.
 *
 * The step-one research CSV listed 11 weights that summed to 98 while the
 * table claimed 100, and computed the normalised view from a 98-weight
 * numerator over an 82-weight denominator. Step two calibrated D10 from
 * 5 to 7 (contract truth / gate-not-tautological is the real short board)
 * and recomputed every figure: inventory 6.218, closed loop 9.472,
 * conservative 5.898, device inference 9.580, normalised view 9.707.
 *
 * Two views are printed side by side and NOT silently unified: inventory
 * (step-one truth, no cap) and closed loop (boards 08-21 rule, all 11
 * dimensions have a re-runnable JVM artifact) whose raw 9.472 is capped
 * by `CAP_NO_EVIDENCE=8.9` to a declarable **8.90 < 9.0**.
 *
 * Honest headline: the TENTH board whose declarable ceiling cannot reach
 * 9.0, after 13-21. Both claim flags are false; registered in
 * EXCEPTIONS.md MM. No renormalisation is applied to the primary view.
 *
 * Pure JVM: no Android, no org.json.
 */
object I18nContractScorecard {

    const val TAG = "i18n-contract-scorecard"
    const val POLICY_VERSION = "board22-2"
    const val INVENTORY_RAW = 6.218
    const val INVENTORY_DECLARABLE = 6.22
    const val FULL_EVIDENCE_RAW = 9.472
    const val DECLARABLE_SCORE = 8.90
    const val CONSERVATIVE_SCENARIO = 5.898
    const val DEVICE_BASELINE_INFERRED = 9.580
    const val NORMALISED_WEIGHT = 82
    const val BODY_WEIGHT = 40
    const val CAPABILITIES = 31
    const val PROVIDED = 23
    const val PARTIAL = 2
    const val ABSENT = 6

    enum class CeilingType { EVIDENCE_FILLABLE, HARD_PLATFORM, HARD_NO_DEVICE }

    enum class Dim(
        val wire: String,
        val weight: Int,
        val withEvidence: Double,
        val declaredOnly: Double,
        val conservative: Double,
        val deviceBaseline: Double,
        val ceilingType: CeilingType,
    ) {
        D1("resource_tree_and_qualifier_fallback", 10, 10.0, 9.2, 6.0, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D2("localeconfig_and_api33_language_picker", 12, 9.5, 9.5, 9.5, 9.5,
            CeilingType.HARD_PLATFORM),
        D3("full_resource_parse_and_dual_baseline", 12, 9.8, 6.0, 6.0, 9.8,
            CeilingType.EVIDENCE_FILLABLE),
        D4("hardcoded_literal_split_and_scan", 10, 9.6, 6.5, 6.5, 9.6,
            CeilingType.EVIDENCE_FILLABLE),
        D5("plural_placeholder_and_format_safety", 10, 9.6, 7.5, 7.5, 9.6,
            CeilingType.EVIDENCE_FILLABLE),
        D6("rtl_and_bidirectional_text", 10, 8.4, 2.0, 2.0, 9.0,
            CeilingType.HARD_NO_DEVICE),
        D7("pseudolocale_and_long_text_qa", 8, 8.4, 1.5, 1.5, 9.0,
            CeilingType.HARD_NO_DEVICE),
        D8("dynamic_switch_and_config_change_consistency", 10, 9.4, 6.0, 6.0, 9.4,
            CeilingType.EVIDENCE_FILLABLE),
        D9("untranslated_key_and_fallback_evidence", 8, 9.8, 8.6, 8.6, 9.8,
            CeilingType.EVIDENCE_FILLABLE),
        D10("contract_truth_and_gate_not_tautological", 7, 10.0, 4.0, 4.0, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D11("i18n_docs_truth_and_acceptance_evidence", 3, 10.0, 5.0, 5.0, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
        }
    }

    /** Every dimension has a re-runnable JVM artifact shipped this round. */
    val BOARD22_EVIDENCE: Set<Dim> = Dim.ALL

    /** D6/D7 need device pixels and pseudolocale screenshot baselines. */
    val DEVICE_BASELINE_DIMS: Set<Dim> = setOf(Dim.D6, Dim.D7)
    val ENGINEERING: Set<Dim> = Dim.ALL - DEVICE_BASELINE_DIMS

    /** Report's comparability view drops D6+D7 (18 weight). */
    val NORMALISED_DIMS: Set<Dim> = Dim.ALL - DEVICE_BASELINE_DIMS

    /** The near-full body: D1/D2/D5/D9, 40 weight. */
    val BODY: Set<Dim> = setOf(Dim.D1, Dim.D2, Dim.D5, Dim.D9)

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
        evidence: Set<Dim> = BOARD22_EVIDENCE,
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
        val (p, part, a) = I18nSurfaceContract.counts()
        val capabilityRate = (p + part * 0.5) / (p + part + a).toDouble()

        val reasons = buildList {
            if (!deviceBaseline) add("NO_DEVICE_BASELINE")
            if (minDim < RuntimeScorecard.SHORTBOARD_MIN) {
                add("SHORTBOARD:" + java.lang.String.format(
                    java.util.Locale.US, "%.1f", minDim))
            }
            add("PLURALS_DROPPED_BY_STRING_ONLY_GATE")
            add("RESOURCE_DRIFT_GATE_TAUTOLOGICAL")
            add("RTL_FORCED_LTR")
            add("PSEUDOLOCALE_NO_DEVICE_BASELINE")
            if (I18nDocsTruth.shipped().missing.isNotEmpty())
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
        evidence: Set<Dim> = BOARD22_EVIDENCE,
        deviceBaseline: Boolean = false,
    ): String {
        val v = evaluate(evidence, deviceBaseline)
        return buildString(1600) {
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
                v.capReasons.joinToString(",").take(240)).append('"')
            append(",\"primary_note\":\"strict-all-11-weighted-no-renormalisation-same-as-board08-21\"")
            append(",\"dual_view_note\":\"inventory-6.218-far-below-shortboard-cap-not-triggered-vs-closed-loop-9.472-cap-triggered-declarable-8.90-not-unified\"")
            append(",\"calibration_note\":\"research-csv-weight-sum-98-calibrated-D10-5-to-7-weight-sum-100-all-scores-recomputed\"")
            append(",\"honesty_note\":\"tenth-board-declarable-ceiling-8.90-below-9.0-only-D6-D7-device-limited\"")
            append(",\"boundary_note\":\"no-receiver-no-uploader-no-cloud-translation-sdk-no-new-dependency-boards-23-24-not-touched\"")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
