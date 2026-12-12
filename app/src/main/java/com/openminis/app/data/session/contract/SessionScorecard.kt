package com.openminis.app.data.session.contract

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable nine-dimension scorecard for board 13.
 *
 * This board had NO prior scorecard and NO acceptance document. The shipped
 * `SessionSurfaceContract` (board13-1, 22 gaps) was never closed out, so no
 * "old 8.xx" is invented here. Weights and hit ratios come from the board-13
 * research CSV; multiply by 10 to reuse the board-05..12 0-10 scale.
 *
 * Honest headline: even with EVERY engineering gap closed and every device
 * trace supplied, the strict all-nine weighted ceiling is 8.85, below the
 * 9.0 claim threshold. Three dimensions sit under the 8.5 short-board floor
 * for structural reasons: D5 (0.75, fingerprint-only privacy trade-off),
 * D6 (0.75, 0.25 of it needs a real power-cut fixture) and D8 (0.25,
 * permanent hard ceiling: no sync plane, no replica delivery path). This is
 * the FIRST of the 24 boards whose full-evidence ceiling cannot reach 9.0,
 * so `claim_9_pass` and `strict_claim_9_pass` are both false and the board
 * is registered in EXCEPTIONS.md instead of being rounded up.
 *
 * Two extra views are printed but explicitly NOT claimed:
 *  - `engineering_normalised`: boards-06/07 legacy /82 view (drops the whole
 *    device dim and the whole hard-ceiling dim), listed for comparability
 *    only, `renormalised_not_claimed=true`;
 *  - `capability_rate`: the 22-row contract health rate (15.0 / 22).
 *
 * Ceiling classification: D1/D2 HARD (already full), D8 HARD (permanent),
 * D6 MIXED, everything else SOFT. `platform_hard_ceiling=true` unlike boards
 * 08-12, and unlike board 07 this is not about OEM fragmentation but about
 * the absence of a sync plane.
 *
 * Pure JVM: no Android, no org.json.
 */
object SessionScorecard {

    const val TAG = "session-scorecard"
    const val POLICY_VERSION = "board13-2"
    const val DEVICE_DIM = 6
    const val HARD_CEILING_DIM = 8
    const val DEVICE_DIM_NO_TRACE_CAP = 7.0
    const val FULL_EVIDENCE_SCENARIO = 8.85
    const val DECLARED_ONLY_SCENARIO = 4.35
    const val CONSERVATIVE_SCENARIO = 2.175

    enum class CeilingType { HARD_FULL, HARD_CEILING, MIXED, SOFT }

    enum class Dim(
        val wire: String,
        val weight: Int,
        val withEvidence: Double,
        val declaredOnly: Double,
        val ceilingType: CeilingType,
    ) {
        D1("single_ledger_and_migration_safety", 15, 10.0, 10.0, CeilingType.HARD_FULL),
        D2("incremental_append_and_crash_recovery", 15, 10.0, 10.0, CeilingType.HARD_FULL),
        D3("canonical_order_and_idempotency", 12, 10.0, 5.0, CeilingType.SOFT),
        D4("stable_pagination", 10, 10.0, 0.0, CeilingType.SOFT),
        D5("lineage_and_reconstruction_invariant", 12, 7.5, 2.5, CeilingType.SOFT),
        D6("wal_fsync_and_durability", 10, 7.5, 2.5, CeilingType.MIXED),
        D7("prefix_fork_lineage", 8, 10.0, 2.5, CeilingType.SOFT),
        D8("multi_device_convergence_and_forward_compat", 8, 2.5, 0.0, CeilingType.HARD_CEILING),
        D9("retention_archive_and_reclaim", 10, 10.0, 0.0, CeilingType.SOFT),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
        }
    }

    /** Dimensions backed by a re-runnable JVM artifact shipped this round. */
    val BOARD13_EVIDENCE: Set<Dim> = setOf(
        Dim.D1, Dim.D2, Dim.D3, Dim.D4, Dim.D5, Dim.D6, Dim.D7, Dim.D8, Dim.D9)

    val ENGINEERING: Set<Dim> = Dim.ALL - setOf(Dim.D6, Dim.D8)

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
        evidence: Set<Dim> = BOARD13_EVIDENCE,
        realDeviceEvidence: Boolean = false,
    ): Verdict {
        val scores = LinkedHashMap<Dim, Double>()
        val missing = ArrayList<String>()
        for (d in Dim.ALL) {
            val base = if (d in evidence) d.withEvidence else {
                missing.add(d.wire); d.declaredOnly
            }
            scores[d] = if (d.ordinal + 1 == DEVICE_DIM && !realDeviceEvidence)
                minOf(base, DEVICE_DIM_NO_TRACE_CAP) else base
        }
        if (!realDeviceEvidence) missing.add("real_device_trace")
        val weighted = Dim.ALL.sumOf { it.weight.toDouble() * scores.getValue(it) } /
            Dim.WEIGHT_SUM.toDouble()
        val minDim = scores.values.min()
        val minEng = ENGINEERING.minOf { scores.getValue(it) }
        // Boards-06/07 legacy view, for comparability only.
        val normDims = Dim.ALL - setOf(Dim.D6, Dim.D8)
        val normWeight = normDims.sumOf { it.weight }
        val norm = normDims.sumOf { it.weight.toDouble() * scores.getValue(it) } /
            normWeight.toDouble()
        val (p, part, a) = SessionSurfaceContract.counts()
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
        evidence: Set<Dim> = BOARD13_EVIDENCE,
        realDeviceEvidence: Boolean = false,
    ): String {
        val v = evaluate(evidence, realDeviceEvidence)
        return buildString(1120) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"dimensions\":").append(Dim.ALL.size)
            append(",\"weight_sum\":").append(Dim.WEIGHT_SUM)
            append(",\"engineering_dimensions\":").append(ENGINEERING.size)
            append(",\"evidence_missing\":").append(v.evidenceMissing.size)
            append(",\"weighted_all_9\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.weighted))
            append(",\"min_dimension\":")
            append(java.lang.String.format(java.util.Locale.US, "%.1f", v.minDimension))
            append(",\"min_engineering_dimension\":")
            append(java.lang.String.format(java.util.Locale.US, "%.1f", v.minEngineeringDimension))
            append(",\"engineering_normalised\":")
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
            append(",\"primary_note\":\"strict-all-9-weighted-no-renormalisation-same-as-board08-12\"")
            append(",\"ceiling_note\":\"D8-HARD-sync-plane-D5-privacy-tradeoff-D6-power-cut-fixture\"")
            append(",\"honesty_note\":\"first-board-full-evidence-ceiling-8.85-below-9.0-no-9-plus-claim\"")
            append(",\"boundary_note\":\"board13-v15-migration-and-DAO-rewire-not-claimed-boards-14-24-not-touched\"")
            append('}')
        }
    }
}
