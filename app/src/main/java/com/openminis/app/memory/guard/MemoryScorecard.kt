package com.openminis.app.memory.guard

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable 11-dimension scorecard for board 10 (memory).
 *
 * The old board-10 verdict was a 12-dimension **equal-weight 8.14** with no
 * 9.0+ claim, holding provenance audit, privacy lifecycle and real-device
 * semantics at 6.0–7.5. The 2026-12 full rewalk re-audited that: those
 * dimensions mixed *device / semantic-review / detached-provenance*
 * measurement into dimensions whose engineering half already had
 * reproducible JVM tests — the same artefact as boards 06 (7.62), 07
 * (7.948), 08 (7.435) and 09 (8.06). Under "has components != has evidence"
 * the old declared-only weighted score is 3.24, and the old per-dimension
 * assumptions recompute to only 7.24 (already below 8.14, so the old table
 * was internally inflated). The shipped memory surface is substantial:
 * `MemoryWritePolicy` (343 lines, 7 sources x 6 namespaces = 42 cells),
 * `MemoryIngressGuard` (16 finding families + SHA/FNV pin), `MemoryRetrieval`
 * (three-factor + IDF/CJK bigram + golden recall/MRR), `HybridMemoryIndex`
 * (RRF k=60), `MemoryFactRepository` (supersede / revision / priorValues),
 * a 20-gap surface contract and 12 test classes. Nothing needs a new
 * architecture.
 *
 * Reuses board-05 `RuntimeScorecard` constants so boards 05–10 do not invent
 * contradictory rules. Two views, both printed:
 *
 *  - primary: strict weighted score over **all 11 dimensions, no
 *    renormalisation** (board 08 established this as the conservative rule).
 *    `claim_9_pass` uses the engineering short-board floor (min of the ten
 *    non-device dimensions >= 8.5), exactly as boards 08/09 do.
 *  - secondary: evidence-discipline cap at 8.9 with
 *    `strict_claim_9_pass=false`, because D7 (on-device fit) is 8.4 < 8.5
 *    without an Android 13 device trace.
 *
 * Deliberate classification: D7 is a **NO_DEVICE_EVIDENCE** ceiling, not an
 * OEM fragmentation ceiling. `platform_hard_ceiling=false` — with one real
 * device trace (plus Room/FTS5/Chinese/Doze/low-storage measurements) it
 * lifts, weighted reaches 9.500, minDim 9.2 and the strict view legitimately
 * turns true. That is the board-08/09 evidence-gap pattern, NOT board 07's
 * permanent-false D9. The research draft's sentence "the strict view stays
 * false even after a device trace" contradicts its own full-evidence row
 * (9.50, shortboard_pass=true) and is corrected here.
 *
 * Pure JVM, no Android, no org.json.
 */
object MemoryScorecard {

    const val TAG = "memory-scorecard"
    const val POLICY_VERSION = "board10-3"
    const val ON_DEVICE_DIM = 7
    const val COMPONENTS_FLOOR = 4.0

    enum class Dim(
        val wire: String,
        val weight: Int,
        val withEvidence: Double,
        val declaredOnly: Double,
        val oldAssumed: Double,
    ) {
        D1("write_gate_untrusted", 14, 9.6, 3.0, 7.5),
        D2("retrieval_injection_metrics", 14, 9.5, 3.0, 7.5),
        D3("consolidation_forget_rollback", 8, 9.4, 3.0, 7.0),
        D4("supplychain_session_isolation", 10, 9.7, 4.0, 8.0),
        D5("audit_bridge_replay", 10, 9.5, 3.0, 6.0),
        D6("injection_privacy_pii", 10, 9.4, 3.0, 7.5),
        D7("ondevice_android_fit", 10, 9.65, 4.0, 7.0),
        D8("test_adversarial_corpus", 8, 9.5, 3.0, 7.0),
        D9("docs_discoverability", 5, 9.3, 4.0, 8.0),
        D10("structure_rationality", 5, 9.2, 4.0, 7.0),
        D11("boundary_with_blocks_2_9_13_18", 6, 9.4, 2.0, 7.0),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
            val ENGINEERING: Set<Dim> get() =
                ALL.filter { it.ordinal + 1 != ON_DEVICE_DIM }.toSet()
        }
    }

    /** Ten dimensions are backed by re-runnable JVM evidence. D7 needs a
     * real Android 13 trace; that is a device-evidence gap, not a missing
     * architecture and not an OEM permanent ceiling. */
    val BOARD10_EVIDENCE: Set<Dim> get() = Dim.ENGINEERING

    data class Verdict(
        val scores: Map<Dim, Double>,
        val weighted: Double,
        val minDimension: Double,
        val minEngineeringDimension: Double,
        val evidenceMissing: List<String>,
        val capReasons: List<String>,
        val cappedScore: Double,
        val claim9Pass: Boolean,
        val strictClaim9Pass: Boolean,
        val realDeviceEvidence: Boolean,
        val platformHardCeiling: Boolean,
        val noDeviceCeiling: Boolean,
    ) {
        val evidenceComplete: Boolean get() = evidenceMissing.isEmpty()
    }

    /** Recompute the old per-dimension assumptions: 7.24, not 8.14. */
    fun oldAssumedWeighted(): Double =
        Dim.ALL.sumOf { it.weight.toDouble() * it.oldAssumed } /
            Dim.WEIGHT_SUM.toDouble()

    fun evaluate(
        evidence: Set<Dim> = BOARD10_EVIDENCE,
        realDeviceEvidence: Boolean = false,
    ): Verdict {
        val scores = LinkedHashMap<Dim, Double>()
        val missing = ArrayList<String>()
        val hasEngineeringEvidence = Dim.ENGINEERING.any { it in evidence }
        for (d in Dim.ALL) {
            val idx = d.ordinal + 1
            val inEvidence = d in evidence
            val score = when {
                idx == ON_DEVICE_DIM -> when {
                    realDeviceEvidence -> d.withEvidence
                    hasEngineeringEvidence -> RuntimeScorecard.D8_NO_DEVICE_CEILING
                    else -> d.declaredOnly
                }
                inEvidence -> d.withEvidence
                else -> {
                    missing.add(d.wire)
                    d.declaredOnly
                }
            }
            scores[d] = score
        }
        if (!realDeviceEvidence && hasEngineeringEvidence) {
            missing.add("ondevice_real_device_trace")
        }
        val weighted = Dim.ALL.sumOf { it.weight.toDouble() * scores.getValue(it) } /
            Dim.WEIGHT_SUM.toDouble()
        val minDim = scores.values.min()
        val minEng = Dim.ENGINEERING.minOf { scores.getValue(it) }

        val reasons = buildList {
            if (!realDeviceEvidence) add("NO_DEVICE_TRACE")
            if (minDim < RuntimeScorecard.SHORTBOARD_MIN) {
                add("SHORTBOARD:" + java.lang.String.format(java.util.Locale.US, "%.1f", minDim))
            }
            for (m in missing) {
                if (m == "ondevice_real_device_trace") continue
                add("MISSING_ENGINEERING_EVIDENCE:$m")
            }
        }
        val capped = if (reasons.isEmpty()) weighted
        else minOf(weighted, RuntimeScorecard.CAP_NO_EVIDENCE)
        val engineeringComplete = Dim.ENGINEERING.all { it in evidence }
        val claim = weighted >= RuntimeScorecard.CLAIM_THRESHOLD &&
            minEng >= RuntimeScorecard.SHORTBOARD_MIN && engineeringComplete
        val strict = capped >= RuntimeScorecard.CLAIM_THRESHOLD &&
            minDim >= RuntimeScorecard.SHORTBOARD_MIN && reasons.isEmpty()
        return Verdict(
            scores = scores,
            weighted = weighted,
            minDimension = minDim,
            minEngineeringDimension = minEng,
            evidenceMissing = missing,
            capReasons = reasons,
            cappedScore = capped,
            claim9Pass = claim,
            strictClaim9Pass = strict,
            realDeviceEvidence = realDeviceEvidence,
            platformHardCeiling = false,
            noDeviceCeiling = !realDeviceEvidence,
        )
    }

    fun line(
        evidence: Set<Dim> = BOARD10_EVIDENCE,
        realDeviceEvidence: Boolean = false,
    ): String {
        val v = evaluate(evidence, realDeviceEvidence)
        return buildString(820) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"dimensions\":").append(Dim.ALL.size)
            append(",\"weight_sum\":").append(Dim.WEIGHT_SUM)
            append(",\"engineering_dimensions\":").append(Dim.ENGINEERING.size)
            append(",\"evidence_missing\":").append(v.evidenceMissing.size)
            append(",\"weighted_all_11\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.weighted))
            append(",\"min_dimension\":")
            append(java.lang.String.format(java.util.Locale.US, "%.1f", v.minDimension))
            append(",\"min_engineering_dimension\":")
            append(java.lang.String.format(java.util.Locale.US, "%.1f", v.minEngineeringDimension))
            append(",\"capped_score\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.cappedScore))
            append(",\"claim_9_pass\":").append(v.claim9Pass)
            append(",\"strict_claim_9_pass\":").append(v.strictClaim9Pass)
            append(",\"real_device_evidence\":").append(v.realDeviceEvidence)
            append(",\"platform_hard_ceiling\":").append(v.platformHardCeiling)
            append(",\"no_device_ceiling\":").append(v.noDeviceCeiling)
            append(",\"old_assumed_weighted\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", oldAssumedWeighted()))
            append(",\"cap_reasons\":\"").append(v.capReasons.joinToString(",").take(180)).append('"')
            append(",\"primary_note\":\"full-11-dimension-weighted-no-renormalisation-same-as-board08-09\"")
            append(",\"ceiling_note\":\"D7-is-NO_DEVICE_EVIDENCE-not-OEM-permanent-strict-view-can-turn-true\"")
            append(",\"correction_note\":\"research-draft-said-strict-stays-false-after-device-trace-contradicts-its-own-9.50-row\"")
            append('}')
        }
    }
}
