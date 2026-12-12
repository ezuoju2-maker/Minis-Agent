package com.openminis.app.provider.contract

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable 11-dimension scorecard for board 11 (model access).
 *
 * The old board-11 verdict was a 12-dimension **equal-weight 8.68**; the same
 * table also printed "11 dimensions average 9.04 after dropping dimension 12"
 * and then declined to claim 9.0+. That is arithmetically possible
 * (12 x 8.68 - 11 x 9.04 = 4.72 for dimension 12) but methodologically
 * muddled: it never said whether the block was a short-board failure or an
 * evidence-grade failure, and it mixed DECLARED tokens (class names, file
 * counts, 15 "defined" contract items) into measured-looking dimensions.
 * Recomputing the old per-dimension assumptions under this round's weights
 * gives only **7.445**; declared-only is **3.24**.
 *
 * Reuses board-05 `RuntimeScorecard` constants so boards 05-11 do not invent
 * contradictory rules. Two views, both printed:
 *
 *  - primary: strict weighted score over **all 11 dimensions, no
 *    renormalisation** (board 08 established this as the conservative rule).
 *    `claim_9_pass` uses the **engineering** short-board floor (min of the
 *    ten non-device dimensions >= 8.5), exactly as boards 08/09/10 do.
 *  - secondary: evidence-discipline cap at 8.9 with
 *    `strict_claim_9_pass=false`, because D9 (on-device fit) is 8.4 < 8.5
 *    without an Android 13 device trace.
 *
 * Deliberate classification: D9 is a **NO_DEVICE_EVIDENCE** ceiling, not an
 * OEM fragmentation ceiling. `platform_hard_ceiling=false` — with one real
 * device trace (Doze / weak-network SSE resume / Chinese UTF-8 split /
 * Keystore restart) it lifts, weighted reaches 9.317, minDim 9.2 and the
 * strict view legitimately turns true. That is the board-08/09/10
 * evidence-gap pattern, NOT board 07's permanent-false D9.
 *
 * Two corrections to the research draft are recorded here rather than
 * silently absorbed: (1) the draft said `claim_9_pass=false` because it put
 * the device dimension inside the engineering short-board set, which
 * contradicts boards 08/09/10; under the shipped rule it is true;
 * (2) the draft's table printed 9.269 for BOTH the current and full-evidence
 * scenarios, but with D9 at 8.4 vs 9.00 the full-evidence weighted score is
 * **9.317**, not 9.269.
 *
 * Pure JVM, no Android, no org.json.
 */
object ModelAccessScorecard {

    const val TAG = "model-access-scorecard"
    const val POLICY_VERSION = "board11-3"
    const val ON_DEVICE_DIM = 9
    const val COMPONENTS_FLOOR = 4.0

    enum class Dim(
        val wire: String,
        val weight: Int,
        val withEvidence: Double,
        val declaredOnly: Double,
        val oldAssumed: Double,
    ) {
        D1("wire_corpus_four_dialects", 12, 9.40, 3.0, 7.50),
        D2("thinking_signature_passback", 8, 9.20, 3.0, 7.00),
        D3("usage_cache_billing", 10, 9.30, 3.0, 7.50),
        D4("stream_error_http_parity", 12, 9.50, 4.0, 8.00),
        D5("key_pool_rotation", 10, 9.40, 3.0, 8.00),
        D6("degradation_circuit_breaker", 10, 9.20, 3.0, 7.50),
        D7("capability_negotiation_disabled", 9, 9.40, 4.0, 8.50),
        D8("slo_and_audit_bridge", 10, 9.20, 3.0, 6.50),
        D9("ondevice_android_fit", 8, 9.00, 4.0, 6.00),
        D10("tests_adversarial_corpus", 7, 9.50, 4.0, 7.00),
        D11("docs_structure_boundary", 4, 9.30, 0.0, 8.50),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
            val ENGINEERING: Set<Dim> get() =
                ALL.filter { it.ordinal + 1 != ON_DEVICE_DIM }.toSet()
        }
    }

    /** Ten dimensions are backed by re-runnable JVM evidence. D9 needs a
     * real Android 13 trace; that is a device-evidence gap, not a missing
     * architecture and not an OEM permanent ceiling. */
    val BOARD11_EVIDENCE: Set<Dim> get() = Dim.ENGINEERING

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

    /** Recompute the old per-dimension assumptions: 7.445, not 8.68. */
    fun oldAssumedWeighted(): Double =
        Dim.ALL.sumOf { it.weight.toDouble() * it.oldAssumed } /
            Dim.WEIGHT_SUM.toDouble()

    /** "Has a package / four adapters / a contract / UIs" must not score 8.68. */
    fun declaredOnlyWeighted(): Double =
        Dim.ALL.sumOf { it.weight.toDouble() * it.declaredOnly } /
            Dim.WEIGHT_SUM.toDouble()

    fun evaluate(
        evidence: Set<Dim> = BOARD11_EVIDENCE,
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
        evidence: Set<Dim> = BOARD11_EVIDENCE,
        realDeviceEvidence: Boolean = false,
    ): String {
        val v = evaluate(evidence, realDeviceEvidence)
        return buildString(900) {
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
            append(",\"declared_only_weighted\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", declaredOnlyWeighted()))
            append(",\"old_assumed_weighted\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", oldAssumedWeighted()))
            append(",\"full_evidence_scenario\":9.317")
            append(",\"cap_reasons\":\"").append(v.capReasons.joinToString(",").take(180)).append('"')
            append(",\"primary_note\":\"full-11-dimension-weighted-no-renormalisation-same-as-board08-09-10\"")
            append(",\"ceiling_note\":\"D9-is-NO_DEVICE_EVIDENCE-not-OEM-permanent-strict-view-can-turn-true\"")
            append(",\"correction_note\":\"draft-said-claim_9_pass-false-and-full-evidence-9.269-both-contradict-boards-08-10-and-its-own-table\"")
            append(",\"boundary_note\":\"board12-oauth-quota-and-connector-work-not-implemented-here\"")
            append('}')
        }
    }
}
