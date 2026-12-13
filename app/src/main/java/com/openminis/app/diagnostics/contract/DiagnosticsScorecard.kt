package com.openminis.app.diagnostics.contract

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable 11-dimension scorecard for board 20 full rewalk.
 *
 * The shipped `DiagnosticsSurfaceContract` (board20-1, 29 capabilities =
 * 21 PROVIDED / 2 PARTIAL / 6 ABSENT, 51 derived gates) had no scorecard.
 * No "old score" is invented: `declaredOnlyWeighted()` = 8.580 is the
 * same-rule fold of the shipped contract, guards and research inventory.
 *
 * Two views are printed side by side and NOT silently unified:
 *  - inventory view (research step 1): 8.580 raw, 8.58 declarable,
 *    `CAP_NO_EVIDENCE=8.9` not triggered, just 0.08 above SHORTBOARD_MIN;
 *  - closed-loop view (boards 08-19 rule, all 11 dimensions have a
 *    re-runnable JVM artifact): 9.702 raw, cap triggered, declarable
 *    **8.90 < CLAIM_THRESHOLD=9.0**.
 *
 * Honest headline: the EIGHTH board whose declarable ceiling cannot reach
 * 9.0, after 13-19. Both claim flags are false; registered in
 * EXCEPTIONS.md KK. Unlike board 19 (inventory 8.356,短板在清理面与文档),
 * board 20's inventory already sits at 8.58 and its短板 is D11 document
 * truth (5.6) plus D9 no denominator (3.2). No renormalisation is applied
 * to the primary view (boards 08-19 rule).
 *
 * Pure JVM: no Android, no org.json.
 */
object DiagnosticsScorecard {

    const val TAG = "diagnostics-scorecard"
    const val POLICY_VERSION = "board20-2"
    const val INVENTORY_RAW = 8.580
    const val INVENTORY_DECLARABLE = 8.58
    const val FULL_EVIDENCE_RAW = 9.702
    const val DECLARABLE_SCORE = 8.90
    const val CONSERVATIVE_SCENARIO = 7.032
    const val DEVICE_BASELINE_INFERRED = 9.622
    const val NORMALISED_WEIGHT = 94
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
        D1("whole_repo_diagnostics_inventory", 10, 10.0, 9.6, 5.0, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D2("platform_diagnostic_hard_boundary", 10, 9.5, 9.5, 9.5, 9.5,
            CeilingType.HARD_PLATFORM),
        D3("contract_self_consistency", 10, 10.0, 9.8, 9.8, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D4("policy_version_and_audit_constants", 8, 10.0, 8.4, 5.0, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D5("redaction_shared_rules_and_mutation", 12, 10.0, 9.4, 5.0, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D6("pure_jvm_decisions_and_tests", 8, 10.0, 9.4, 9.4, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D7("retention_triple_bound", 10, 10.0, 9.5, 9.5, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D8("trace_span_correlation_and_reverse_lookup", 8, 8.4, 7.6, 5.0, 8.4,
            CeilingType.HARD_NO_MODEL),
        D9("slo_sli_and_denominator", 6, 8.0, 3.2, 4.0, 8.0,
            CeilingType.HARD_NO_METRIC),
        D10("ndjson_evidence_and_default_off", 10, 10.0, 9.4, 9.4, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D11("docs_evals_changelog_truth", 8, 10.0, 5.6, 4.0, 9.0,
            CeilingType.EVIDENCE_FILLABLE),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
        }
    }

    /** Every dimension has a re-runnable JVM artifact shipped this round. */
    val BOARD20_EVIDENCE: Set<Dim> = Dim.ALL

    /** D8/D9 need a real device and a real event window, not this board. */
    val DEVICE_BASELINE_DIMS: Set<Dim> = setOf(Dim.D8, Dim.D9)
    val ENGINEERING: Set<Dim> = Dim.ALL - DEVICE_BASELINE_DIMS

    /** Report's comparability view drops only D9 (6 weight), not D8+D9. */
    val NORMALISED_DIMS: Set<Dim> = Dim.ALL - setOf(Dim.D9)

    /** The near-full body: D2/D3/D5/D6/D7/D10, 60 weight. */
    val BODY: Set<Dim> = setOf(Dim.D2, Dim.D3, Dim.D5, Dim.D6, Dim.D7, Dim.D10)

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
        evidence: Set<Dim> = BOARD20_EVIDENCE,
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
        val (p, part, a) = DiagnosticsSurfaceContract.counts()
        val capabilityRate = (p + part * 0.5) / (p + part + a).toDouble()

        val reasons = buildList {
            if (!deviceBaseline) add("NO_DEVICE_BASELINE")
            if (minDim < RuntimeScorecard.SHORTBOARD_MIN) {
                add("SHORTBOARD:" + java.lang.String.format(
                    java.util.Locale.US, "%.1f", minDim))
            }
            add("TRACE_CROSS_PROCESS_ABSENT")
            add("SLO_NO_DENOMINATOR")
            if (DiagnosticsDocsTruth.shipped().missing.isNotEmpty())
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
        evidence: Set<Dim> = BOARD20_EVIDENCE,
        deviceBaseline: Boolean = false,
    ): String {
        val v = evaluate(evidence, deviceBaseline)
        return buildString(1400) {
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
                v.capReasons.joinToString(",").take(220)).append('"')
            append(",\"primary_note\":\"strict-all-11-weighted-no-renormalisation-same-as-board08-19\"")
            append(",\"dual_view_note\":\"inventory-8.580-cap-not-triggered-just-above-shortboard-vs-closed-loop-9.702-cap-triggered-declarable-8.90-not-unified\"")
            append(",\"ceiling_note\":\"D8-trace-cross-process-D9-no-slo-denominator-D11-doc-truth-D2-platform-hard-ceiling\"")
            append(",\"honesty_note\":\"eighth-board-declarable-ceiling-8.90-below-9.0\"")
            append(",\"boundary_note\":\"no-receiver-no-uploader-no-cloud-apm-no-new-dependency-boards-21-24-not-touched\"")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
