package com.openminis.app.i18n.contract

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable 11-dimension scorecard for board 15 full rewalk.
 *
 * The shipped `LanguageSurfaceContract` (board15-1, 24 capabilities = 16
 * PROVIDED / 2 PARTIAL / 6 ABSENT, 46 gates) had no scorecard. No "old 8.xx"
 * is invented: `declaredOnlyWeighted()` = 6.44 is a same-rule conservative
 * fold of the shipped contract and guards, explicitly labelled as
 * declared-only.
 *
 * Honest headline: after this round's P0/P1 pure-JVM evidence is supplied,
 * the strict all-11 weighted score is 8.36, still below the 9.0 threshold.
 * D7 (RTL/bidi) and D8 (pseudolocale/screenshot QA) are the two hard
 * ceilings at 4.0 without a device baseline: 20 weight in total. This is the
 * THIRD board whose full-evidence (no-device) ceiling cannot reach 9.0, after
 * board 13 (8.85) and board 14 (8.775). Both claim flags are false and the
 * board is registered in EXCEPTIONS.md.
 *
 * Unlike boards 13/14, the ceiling here is about EVIDENCE FORM rather than
 * missing implementation: with a real device + screenshot baseline the
 * inferred upper bound is 9.36 (NOT measured, not claimed). P0-P2 alone only
 * reaches ~8.12. The /80 comparability view (9.45) is printed but
 * `renormalised_not_claimed=true`.
 *
 * No renormalisation is applied to the primary view (boards 08-14 rule).
 *
 * Pure JVM: no Android, no org.json.
 */
object LanguageScorecard {

    const val TAG = "language-scorecard"
    const val POLICY_VERSION = "board15-2"
    const val FULL_EVIDENCE_SCENARIO = 8.36
    const val DECLARED_ONLY_SCENARIO = 6.44
    const val CONSERVATIVE_SCENARIO = 2.895
    const val DEVICE_BASELINE_INFERRED = 9.36
    const val NORMALISED_WEIGHT = 80
    const val NORMALISED_VIEW = 9.45

    enum class CeilingType { HARD_FULL, HARD_CEILING_NO_DEVICE, MIXED, SOFT }

    enum class Dim(
        val wire: String,
        val weight: Int,
        val withEvidence: Double,
        val declaredOnly: Double,
        val conservative: Double,
        val ceilingType: CeilingType,
    ) {
        D1("locale_parse_and_persisted_key", 12, 10.0, 10.0, 4.0, CeilingType.HARD_FULL),
        D2("api33_per_app_language", 12, 10.0, 10.0, 4.0, CeilingType.HARD_FULL),
        D3("legacy_wrap_configuration_fidelity", 8, 10.0, 10.0, 3.0, CeilingType.HARD_FULL),
        D4("bcp47_script_tts_asr_routing", 12, 9.5, 9.5, 3.0, CeilingType.SOFT),
        D5("reply_directive_in_prompt", 14, 9.5, 9.5, 3.0, CeilingType.SOFT),
        D6("output_language_verification", 10, 8.5, 0.0, 2.0, CeilingType.SOFT),
        D7("rtl_layout_and_bidi_isolation", 12, 4.0, 0.0, 2.0, CeilingType.HARD_CEILING_NO_DEVICE),
        D8("pseudolocale_and_multilingual_qa", 8, 4.0, 0.0, 2.0, CeilingType.MIXED),
        D9("soul_lang_and_23_tag_coverage", 5, 7.5, 2.5, 1.5, CeilingType.SOFT),
        D10("language_tests_and_corpus", 4, 9.5, 9.0, 3.0, CeilingType.SOFT),
        D11("contract_audit_bridge_and_docs", 3, 9.5, 9.5, 4.0, CeilingType.HARD_FULL),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
        }
    }

    /** Every dimension has a re-runnable JVM artifact shipped this round. */
    val BOARD15_EVIDENCE: Set<Dim> = Dim.ALL

    /** Only a real device + screenshot baseline lifts these two from 4.0. */
    val DEVICE_BASELINE_DIMS: Set<Dim> = setOf(Dim.D7, Dim.D8)
    const val DEVICE_BASELINE_SCORE = 9.0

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
        Dim.ALL.sumOf { it.weight.toDouble() *
            (if (it in DEVICE_BASELINE_DIMS) DEVICE_BASELINE_SCORE else it.withEvidence)
        } / Dim.WEIGHT_SUM.toDouble()

    fun evaluate(
        evidence: Set<Dim> = BOARD15_EVIDENCE,
        deviceBaseline: Boolean = false,
    ): Verdict {
        val scores = LinkedHashMap<Dim, Double>()
        val missing = ArrayList<String>()
        for (d in Dim.ALL) {
            val base = if (d in evidence) d.withEvidence else {
                missing.add(d.wire); d.declaredOnly
            }
            scores[d] = if (d in DEVICE_BASELINE_DIMS && deviceBaseline)
                DEVICE_BASELINE_SCORE else base
        }
        if (!deviceBaseline) missing.add("device_screenshot_baseline")
        val weighted = Dim.ALL.sumOf { it.weight.toDouble() * scores.getValue(it) } /
            Dim.WEIGHT_SUM.toDouble()
        val minDim = scores.values.min()
        val minEng = ENGINEERING.minOf { scores.getValue(it) }
        val norm = ENGINEERING.sumOf {
            it.weight.toDouble() * scores.getValue(it)
        } / NORMALISED_WEIGHT.toDouble()
        val (p, part, a) = LanguageSurfaceContract.counts()
        val capabilityRate = (p + part * 0.5) / (p + part + a).toDouble()

        val reasons = buildList {
            if (!deviceBaseline) add("NO_DEVICE_SCREENSHOT_BASELINE")
            if (minDim < RuntimeScorecard.SHORTBOARD_MIN) {
                add("SHORTBOARD:" + java.lang.String.format(java.util.Locale.US, "%.1f", minDim))
            }
            add("EVIDENCE_FORM_CEILING_D7_D8")
            for (m in missing) {
                if (m == "device_screenshot_baseline") continue
                add("MISSING_ENGINEERING_EVIDENCE:$m")
            }
        }
        val capped = if (reasons.isEmpty()) weighted
            else minOf(weighted, RuntimeScorecard.CAP_NO_EVIDENCE)
        val engineeringComplete = ENGINEERING.all { it in evidence }
        val claim = weighted >= RuntimeScorecard.CLAIM_THRESHOLD &&
            minEng >= RuntimeScorecard.SHORTBOARD_MIN && engineeringComplete
        val strict = capped >= RuntimeScorecard.CLAIM_THRESHOLD &&
            minDim >= RuntimeScorecard.SHORTBOARD_MIN && reasons.isEmpty()
        return Verdict(scores, weighted, minDim, minEng, norm, capabilityRate,
            declaredOnlyWeighted(), conservativeWeighted(), missing, reasons,
            capped, claim, strict, deviceBaseline,
            platformHardCeiling = true, noDeviceCeiling = !deviceBaseline)
    }

    fun line(
        evidence: Set<Dim> = BOARD15_EVIDENCE,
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
            append(",\"primary_note\":\"strict-all-11-weighted-no-renormalisation-same-as-board08-14\"")
            append(",\"ceiling_note\":\"D7-D8-need-device-screenshot-baseline-20-weight-at-4.0\"")
            append(",\"honesty_note\":\"third-board-full-evidence-ceiling-8.36-below-9.0-after-board13-board14\"")
            append(",\"boundary_note\":\"board15-no-production-install-boards-16-24-not-touched\"")
            append('}')
        }
    }
}
