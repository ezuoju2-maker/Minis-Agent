package com.openminis.app.ui.chat.contract

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable 11-dimension scorecard for board 14 full rewalk.
 *
 * The shipped `UiSurfaceContract` (board14-1, 23 capabilities = 15 PROVIDED /
 * 2 PARTIAL / 6 ABSENT, 45 gates) had no scorecard. No "old 8.xx" is
 * invented: `declaredOnlyWeighted()` is a same-rule conservative fold of the
 * shipped contract items (6.105), explicitly labelled as declared-only.
 *
 * Honest headline: even with EVERY engineering gap closed and every device
 * trace supplied, the strict all-11 weighted ceiling is 8.775, below the 9.0
 * claim threshold. D8 (saved state / process death recovery) is a permanent
 * hard ceiling at 4.0: no SavedStateHandle wiring, an in-memory
 * ViewModelStore cleared on process death, and user-initiated teardown is
 * inherently not restorable. This is the SECOND board (after board 13's
 * 8.85) whose full-evidence ceiling cannot reach 9.0, so both claim flags
 * are false and the board is registered in EXCEPTIONS.md.
 *
 * No renormalisation is applied to the primary view (boards 08-13 rule).
 * The /70 comparability view that drops device-dependent and hard-ceiling
 * dimensions is printed but `renormalised_not_claimed=true`.
 *
 * Pure JVM: no Android, no org.json.
 */
object UiScorecard {

    const val TAG = "ui-scorecard"
    const val POLICY_VERSION = "board14-2"
    const val FULL_EVIDENCE_SCENARIO = 8.775
    const val DECLARED_ONLY_SCENARIO = 6.105
    const val CONSERVATIVE_SCENARIO = 6.4775
    const val NO_DEVICE_DIM_CAP = 7.0
    const val NORMALISED_WEIGHT = 70

    enum class CeilingType { HARD_FULL, HARD_CEILING, MIXED, SOFT }

    enum class Dim(
        val wire: String,
        val weight: Int,
        val withEvidence: Double,
        val declaredOnly: Double,
        val ceilingType: CeilingType,
    ) {
        D1("stable_row_keys_content_types", 15, 10.0, 10.0, CeilingType.HARD_FULL),
        D2("lazy_list_state_and_snapshot_filter", 12, 10.0, 10.0, CeilingType.HARD_FULL),
        D3("flow_backpressure_and_pacing", 12, 9.0, 4.0, CeilingType.SOFT),
        D4("incremental_markdown_and_code_fence", 10, 10.0, 10.0, CeilingType.HARD_FULL),
        D5("stream_reveal_thinking_scroll_follow", 10, 7.5, 2.5, CeilingType.MIXED),
        D6("streaming_telemetry_and_jank", 8, 7.5, 2.5, CeilingType.MIXED),
        D7("viewmodel_store_and_large_content", 10, 10.0, 5.0, CeilingType.SOFT),
        D8("saved_state_and_fatal_error_recovery", 8, 4.0, 0.0, CeilingType.HARD_CEILING),
        D9("tool_card_composer_search_selection", 8, 10.0, 10.0, CeilingType.HARD_FULL),
        D10("live_region_and_a11y_announcement", 4, 7.5, 2.5, CeilingType.SOFT),
        D11("observability_and_audit_bridge", 3, 7.5, 2.5, CeilingType.SOFT),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
        }
    }

    /** Every dimension has a re-runnable JVM artifact shipped this round. */
    val BOARD14_EVIDENCE: Set<Dim> = Dim.ALL

    /** These three need a device trace to lift the last 0.5 point each. */
    val DEVICE_DEPENDENT: Set<Dim> = setOf(Dim.D5, Dim.D6, Dim.D10)

    /** Dimensions dropped by the comparability-only /70 view. */
    val NORMALISED_EXCLUDED: Set<Dim> = DEVICE_DEPENDENT + setOf(Dim.D8)

    val ENGINEERING: Set<Dim> = Dim.ALL - setOf(Dim.D8)

    data class Verdict(
        val scores: Map<Dim, Double>,
        val weighted: Double,
        val minDimension: Double,
        val minEngineeringDimension: Double,
        val engineeringNormalised: Double,
        val capabilityRate: Double,
        val evidenceMissing: List<String>,
        val capReasons: List<String>,
        val cappedScore: Double,
        val claim9Pass: Boolean,
        val strictClaim9Pass: Boolean,
        val realDeviceEvidence: Boolean,
        val platformHardCeiling: Boolean,
        val noDeviceCeiling: Boolean,
    )

    fun declaredOnlyWeighted(): Double =
        Dim.ALL.sumOf { it.weight.toDouble() * it.declaredOnly } /
            Dim.WEIGHT_SUM.toDouble()

    fun withEvidenceWeighted(): Double =
        Dim.ALL.sumOf { it.weight.toDouble() * it.withEvidence } /
            Dim.WEIGHT_SUM.toDouble()

    fun evaluate(
        evidence: Set<Dim> = BOARD14_EVIDENCE,
        realDeviceEvidence: Boolean = false,
    ): Verdict {
        val scores = LinkedHashMap<Dim, Double>()
        val missing = ArrayList<String>()
        for (d in Dim.ALL) {
            val base = if (d in evidence) d.withEvidence else {
                missing.add(d.wire); d.declaredOnly
            }
            scores[d] = if (d in DEVICE_DEPENDENT && !realDeviceEvidence)
                minOf(base, NO_DEVICE_DIM_CAP) else base
        }
        if (!realDeviceEvidence) missing.add("real_device_trace")
        val weighted = Dim.ALL.sumOf { it.weight.toDouble() * scores.getValue(it) } /
            Dim.WEIGHT_SUM.toDouble()
        val minDim = scores.values.min()
        val minEng = ENGINEERING.minOf { scores.getValue(it) }
        val norm = (Dim.ALL - NORMALISED_EXCLUDED).sumOf {
            it.weight.toDouble() * scores.getValue(it)
        } / NORMALISED_WEIGHT.toDouble()
        val (p, part, a) = UiSurfaceContract.counts()
        val capabilityRate = (p + part * 0.5) / (p + part + a).toDouble()

        val reasons = buildList {
            if (!realDeviceEvidence) add("NO_DEVICE_TRACE")
            if (minDim < RuntimeScorecard.SHORTBOARD_MIN) {
                add("SHORTBOARD:" + java.lang.String.format(java.util.Locale.US, "%.1f", minDim))
            }
            add("PERMANENT_HARD_CEILING_D8")
            for (m in missing) {
                if (m == "real_device_trace") continue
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
            missing, reasons, capped, claim, strict, realDeviceEvidence,
            platformHardCeiling = true, noDeviceCeiling = !realDeviceEvidence)
    }

    fun line(
        evidence: Set<Dim> = BOARD14_EVIDENCE,
        realDeviceEvidence: Boolean = false,
    ): String {
        val v = evaluate(evidence, realDeviceEvidence)
        return buildString(1180) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"dimensions\":").append(Dim.ALL.size)
            append(",\"weight_sum\":").append(Dim.WEIGHT_SUM)
            append(",\"engineering_dimensions\":").append(ENGINEERING.size)
            append(",\"device_dependent_dimensions\":").append(DEVICE_DEPENDENT.size)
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
            append(",\"real_device_evidence\":").append(v.realDeviceEvidence)
            append(",\"platform_hard_ceiling\":").append(v.platformHardCeiling)
            append(",\"no_device_ceiling\":").append(v.noDeviceCeiling)
            append(",\"declared_only_weighted\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", declaredOnlyWeighted()))
            append(",\"full_evidence_scenario\":").append(FULL_EVIDENCE_SCENARIO)
            append(",\"conservative_scenario\":").append(CONSERVATIVE_SCENARIO)
            append(",\"renormalised_not_claimed\":true")
            append(",\"cap_reasons\":\"").append(v.capReasons.joinToString(",").take(200)).append('"')
            append(",\"primary_note\":\"strict-all-11-weighted-no-renormalisation-same-as-board08-13\"")
            append(",\"ceiling_note\":\"D8-savedstatehandle-permanent-D5-D6-D10-need-device-trace\"")
            append(",\"honesty_note\":\"second-board-full-evidence-ceiling-8.775-below-9.0-no-9-plus-claim-after-board13\"")
            append(",\"boundary_note\":\"board14-render-path-not-rewired-boards-15-24-not-touched\"")
            append('}')
        }
    }
}
