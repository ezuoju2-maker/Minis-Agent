package com.openminis.app.config.contract

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable 11-dimension scorecard for board 21 full rewalk.
 *
 * The shipped `ConfigurationSurfaceContract` (board21-1, 30 capabilities =
 * 22 PROVIDED / 2 PARTIAL / 6 ABSENT, 52 derived gates) had no scorecard.
 * `declaredOnlyWeighted()` = 5.822 is the same-rule fold of the shipped
 * contract, guards and research inventory; no "old 8.xx score" is invented.
 *
 * Two views are printed side by side and NOT silently unified:
 *  - inventory view (research step 1): 5.822 raw, 5.82 declarable,
 *    `CAP_NO_EVIDENCE=8.9` not triggered, 2.678 BELOW SHORTBOARD_MIN;
 *  - closed-loop view (boards 08-20 rule, all 11 dimensions have a
 *    re-runnable JVM artifact): 9.366 raw, cap triggered, declarable
 *    **8.90 < CLAIM_THRESHOLD=9.0**.
 *
 * Honest headline: the NINTH board whose declarable ceiling cannot reach
 * 9.0, after 13-20. Both claim flags are false; registered in
 * EXCEPTIONS.md LL. Unlike boards 19-20 (inventory near 8.5), board 21's
 * inventory is far below the shortboard line because the user's main line
 * (large/XLARGE task budgets, hot-swap consistency, atomic writes) is
 * registered ABSENT/PARTIAL in the shipped contract. No renormalisation is
 * applied to the primary view (boards 08-20 rule).
 *
 * Pure JVM: no Android, no org.json.
 */
object ConfigContractScorecard {

    const val TAG = "config-contract-scorecard"
    const val POLICY_VERSION = "board21-2"
    const val INVENTORY_RAW = 5.822
    const val INVENTORY_DECLARABLE = 5.82
    const val FULL_EVIDENCE_RAW = 9.366
    const val DECLARABLE_SCORE = 8.90
    const val CONSERVATIVE_SCENARIO = 5.382
    const val DEVICE_BASELINE_INFERRED = 9.366
    const val NORMALISED_WEIGHT = 82
    const val BODY_WEIGHT = 42

    enum class CeilingType { EVIDENCE_FILLABLE, HARD_PLATFORM, HARD_NO_DEVICE, HARD_NO_MODEL }

    enum class Dim(
        val wire: String,
        val weight: Int,
        val withEvidence: Double,
        val declaredOnly: Double,
        val conservative: Double,
        val deviceBaseline: Double,
        val ceilingType: CeilingType,
    ) {
        D1("whole_repo_config_inventory", 10, 10.0, 9.4, 5.0, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D2("platform_storage_and_backup_hard_boundary", 10, 9.3, 9.3, 9.3, 9.3,
            CeilingType.HARD_PLATFORM),
        D3("config_schema_and_type_constraints", 10, 10.0, 9.6, 9.6, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D4("precedence_chain_and_source_evidence", 12, 9.6, 5.0, 5.0, 9.6,
            CeilingType.EVIDENCE_FILLABLE),
        D5("atomic_write_and_process_survival", 10, 8.4, 2.0, 2.0, 8.4,
            CeilingType.HARD_NO_DEVICE),
        D6("audit_redaction_and_secret_coverage", 12, 9.8, 8.6, 8.6, 9.8,
            CeilingType.EVIDENCE_FILLABLE),
        D7("integrity_and_rollback_verifiable", 10, 9.4, 3.0, 3.0, 9.4,
            CeilingType.EVIDENCE_FILLABLE),
        D8("large_task_tiered_budget_configurable", 10, 8.4, 3.5, 3.5, 8.4,
            CeilingType.HARD_NO_MODEL),
        D9("hot_swap_consistency_and_drift_detection", 8, 8.6, 1.5, 1.5, 8.6,
            CeilingType.EVIDENCE_FILLABLE),
        D10("contract_truth_and_gate_not_tautological", 5, 10.0, 4.2, 4.2, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        D11("config_docs_truth_and_acceptance_evidence", 3, 10.0, 6.0, 6.0, 10.0,
            CeilingType.EVIDENCE_FILLABLE),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
        }
    }

    /** Every dimension has a re-runnable JVM artifact shipped this round. */
    val BOARD21_EVIDENCE: Set<Dim> = Dim.ALL

    /** D5/D8 need a real device and hour-scale task data, not this board. */
    val DEVICE_BASELINE_DIMS: Set<Dim> = setOf(Dim.D5, Dim.D8)
    val ENGINEERING: Set<Dim> = Dim.ALL - DEVICE_BASELINE_DIMS

    /** Report's comparability view drops D5+D9 (18 weight), not just one dim. */
    val NORMALISED_DIMS: Set<Dim> = Dim.ALL - setOf(Dim.D5, Dim.D9)

    /** The near-full body: D1/D2/D3/D6, 42 weight. */
    val BODY: Set<Dim> = setOf(Dim.D1, Dim.D2, Dim.D3, Dim.D6)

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
        evidence: Set<Dim> = BOARD21_EVIDENCE,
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
        val (p, part, a) = ConfigurationSurfaceContract.counts()
        val capabilityRate = (p + part * 0.5) / (p + part + a).toDouble()

        val reasons = buildList {
            if (!deviceBaseline) add("NO_DEVICE_BASELINE")
            if (minDim < RuntimeScorecard.SHORTBOARD_MIN) {
                add("SHORTBOARD:" + java.lang.String.format(
                    java.util.Locale.US, "%.1f", minDim))
            }
            add("PRECEDENCE_IMPLICIT")
            add("APPLY_ASYNC_NO_FSYNC")
            add("BUDGET_NOT_CONFIGURABLE")
            add("HOT_SWAP_NO_EPOCH_PIN")
            if (ConfigDocsTruth.shipped().missing.isNotEmpty())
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
        evidence: Set<Dim> = BOARD21_EVIDENCE,
        deviceBaseline: Boolean = false,
    ): String {
        val v = evaluate(evidence, deviceBaseline)
        return buildString(1500) {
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
            append(",\"primary_note\":\"strict-all-11-weighted-no-renormalisation-same-as-board08-20\"")
            append(",\"dual_view_note\":\"inventory-5.822-far-below-shortboard-cap-not-triggered-vs-closed-loop-9.366-cap-triggered-declarable-8.90-not-unified\"")
            append(",\"ceiling_note\":\"D5-apply-async-no-fsync-D8-budget-not-configurable-D4-precedence-implicit-D2-platform-hard-ceiling\"")
            append(",\"honesty_note\":\"ninth-board-declarable-ceiling-8.90-below-9.0-only-inventory-below-6\"")
            append(",\"boundary_note\":\"no-receiver-no-uploader-no-cloud-config-sdk-no-new-dependency-boards-22-24-not-touched\"")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
