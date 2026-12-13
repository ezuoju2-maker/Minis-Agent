package com.openminis.app.share.contract

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable 11-dimension scorecard for board 23 full rewalk.
 *
 * The step-one research CSV put 6.0 into D1's ceiling column while the
 * report's own table 7 gave D1 10.0; that single cell made the "full
 * evidence" raw score 9.310 instead of 9.630. Table 8's normalised view
 * (8.514 / 88) independently confirms 9.630, so step two calibrates D1
 * and recomputes every figure. The conservative and device columns in the
 * draft CSV were also filled with ceiling values rather than their stated
 * meanings; both are recomputed here.
 *
 * Two views are printed side by side and NOT silently unified: inventory
 * (step-one truth, no cap) and closed loop (boards 08-22 rule, all 11
 * dimensions have a re-runnable JVM artifact) whose raw 9.630 is capped
 * by CAP_NO_EVIDENCE=8.9 to a declarable 8.90 < 9.0.
 *
 * Honest headline: the ELEVENTH board whose declarable ceiling cannot
 * reach 9.0, after 13-22. Both claim flags are false; registered in
 * EXCEPTIONS.md NN. No renormalisation is applied to the primary view.
 *
 * Pure JVM: no Android, no org.json.
 */
object ShareScorecard {

    const val TAG = "share-scorecard"
    const val POLICY_VERSION = "board23-2"
    const val INVENTORY_RAW = 8.532
    const val INVENTORY_DECLARABLE = 8.53
    const val FULL_EVIDENCE_RAW = 9.630
    const val DRAFT_RAW_MISCALCULATED = 9.310
    const val DECLARABLE_SCORE = 8.90
    const val CONSERVATIVE_SCENARIO = 9.081
    const val DEVICE_BASELINE_INFERRED = 9.654
    const val NORMALISED_VIEW = 9.675
    const val NORMALISED_WEIGHT = 88
    const val BODY_WEIGHT = 42
    const val CAPABILITIES = 32
    const val PROVIDED = 25
    const val PARTIAL = 1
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
        D1("full_surface_inventory_and_multi_split", 8, 10.0, 9.6, 9.8, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D2("inbound_send_send_multiple_view_staging", 10, 9.6, 9.4, 9.5, 9.6,
            CeilingType.HARD_PLATFORM),
        D3("ingress_verdict_injection_and_credentials", 12, 9.8, 8.8, 9.3, 9.8,
            CeilingType.EVIDENCE_FILLABLE),
        D4("clipdata_precision_and_sensitive_flag", 10, 9.8, 9.3, 9.55, 9.8,
            CeilingType.EVIDENCE_FILLABLE),
        D5("fileprovider_content_uri_provider_path", 12, 9.6, 8.6, 9.1, 9.6,
            CeilingType.EVIDENCE_FILLABLE),
        D6("outbound_chooser_grant_and_hijack", 10, 9.7, 9.5, 9.6, 9.7,
            CeilingType.EVIDENCE_FILLABLE),
        D7("export_formats_and_content_redaction", 10, 9.4, 7.8, 8.6, 9.4,
            CeilingType.EVIDENCE_FILLABLE),
        D8("large_file_binder_io_and_fallback", 8, 9.2, 8.4, 8.8, 9.5,
            CeilingType.HARD_NO_DEVICE),
        D9("share_log_redaction_and_audit_bridge", 8, 9.6, 7.5, 8.55, 9.6,
            CeilingType.EVIDENCE_FILLABLE),
        D10("contract_truth_gate_and_mutation_selftest", 8, 9.6, 6.8, 8.2, 9.6,
            CeilingType.EVIDENCE_FILLABLE),
        D11("share_docs_truth_and_device_evidence", 4, 9.5, 6.5, 8.0, 9.5,
            CeilingType.HARD_NO_DEVICE),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
        }
    }

    val BOARD23_EVIDENCE: Set<Dim> = Dim.ALL
    val DEVICE_BASELINE_DIMS: Set<Dim> = setOf(Dim.D8, Dim.D11)
    val ENGINEERING: Set<Dim> = Dim.ALL - DEVICE_BASELINE_DIMS
    val NORMALISED_DIMS: Set<Dim> = ENGINEERING
    val BODY: Set<Dim> = setOf(Dim.D2, Dim.D5, Dim.D6, Dim.D7)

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
        evidence: Set<Dim> = BOARD23_EVIDENCE,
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
        val (p, part, a) = ShareSurfaceContract.counts()
        val capabilityRate = (p + part * 0.5) / (p + part + a).toDouble()

        val reasons = buildList {
            if (!deviceBaseline) add("NO_DEVICE_BASELINE")
            if (minDim < RuntimeScorecard.SHORTBOARD_MIN) {
                add("SHORTBOARD:" + java.lang.String.format(
                    java.util.Locale.US, "%.1f", minDim))
            }
            add("INGRESS_VERDICT_NOT_ON_HOT_PATH")
            add("CLIPBOARD_OVERSIZE_FAIL_OPEN")
            add("CLIPDATA_WINDOW_BLINDSpot_BEFORE_FIX")
            add("NO_AUDIT_BRIDGE_BEFORE_FIX")
            add("GATE_NOT_MUTATION_SELFTEST")
            add("SHARE_SHEET_NO_DEVICE_BASELINE")
            if (ShareDocsTruth.shipped().missing.isNotEmpty())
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
        evidence: Set<Dim> = BOARD23_EVIDENCE,
        deviceBaseline: Boolean = false,
    ): String {
        val v = evaluate(evidence, deviceBaseline)
        return buildString(1700) {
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
            append(",\"primary_note\":\"strict-all-11-weighted-no-renormalisation-same-as-board08-22\"")
            append(",\"calibration_note\":\"draft-csv-D1-ceiling-6.0-made-raw-9.310-real-9.630-confirmed-by-normalised-8.514-over-88\"")
            append(",\"dual_view_note\":\"inventory-8.532-above-shortboard-cap-not-triggered-vs-closed-loop-9.630-cap-triggered-declarable-8.90-not-unified\"")
            append(",\"honesty_note\":\"eleventh-board-declarable-ceiling-8.90-below-9.0-only-D8-D11-device-limited\"")
            append(",\"boundary_note\":\"no-receiver-no-uploader-no-cloud-share-sdk-no-new-dependency-board24-not-touched\"")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
