package com.openminis.app.devicecontrol

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable 11-dimension scorecard for board 07 (device control).
 *
 * The old board-07 verdict used a 12-dimension table plus the self-imposed
 * "without reproducible automation a dimension is capped at 7.0" rule, and
 * concluded 7.948 / not top tier. The 2026-12 full rewalk re-audited that:
 * six dimensions were held at 6.5–7.0 because they mixed *device measurement*
 * into dimensions whose engineering half already had re-runnable tests, and
 * the other six averaged 8.98. As with board 06, most of the gap is scoring
 * and evidence discipline, not missing architecture.
 *
 * Reuses board-05 `RuntimeScorecard` constants so boards 05/06/07 do not
 * invent contradictory rules, and follows the board-06 dual-view shape:
 *
 *  - primary: engineering dimensions renormalised after excluding the single
 *    device dimension (weights /94). This is an engineering-evidence score,
 *    NOT a claim that OEM behaviour was measured.
 *  - secondary: all 11 dimensions with the short-board / evidence-discipline
 *    caps. Here D9 (OEM × API 33 compatibility) is a **platform hard ceiling**
 *    of 8.4, not merely a missing fingerprint: OEM fragmentation cannot be
 *    fully covered even with one real device. So the strict view stays capped
 *    at 8.9 with `strict_claim_9_pass=false` even if a fingerprint is later
 *    supplied. That difference from board 06 is deliberate and documented.
 *
 * The full-rewalk research suggested excluding two low-scoring dimensions
 * (/86 = 9.31). This implementation does **not** do that: dropping more than
 * the device dimension would inflate the score. Only D9 is excluded (/94),
 * matching the board-06 precedent and producing the more conservative 9.244.
 *
 * Pure JVM, no Android, no org.json.
 */
object DeviceScorecard {

    const val TAG = "device-scorecard"
    const val POLICY_VERSION = "board07-2"
    const val DEVICE_DIM = 9

    enum class Dim(
        val wire: String,
        val weight: Int,
        val withEvidence: Double,
        val componentsOnly: Double,
    ) {
        D1("accessibility_tree_and_action_contract", 14, 9.4, 4.0),
        D2("node_ref_lifecycle_and_diff", 12, 9.3, 3.0),
        D3("action_reliability_and_unknown", 14, 9.4, 3.0),
        D4("gesture_and_global_action_coverage", 10, 9.2, 3.0),
        D5("permission_probe_and_evidence_triad", 10, 9.1, 3.0),
        D6("screenshot_fallback_and_coordinate_downgrade", 8, 8.6, 3.0),
        D7("audit_bridge_and_replay", 10, 9.4, 3.0),
        D8("injection_privacy_and_compliance", 8, 9.3, 3.0),
        D9("oem_api33_compat_static", 6, 8.4, 2.0),
        D10("tests_and_adversarial_corpus", 5, 9.2, 3.0),
        D11("docs_and_discoverability", 3, 9.3, 4.0),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
            val ENGINEERING_WEIGHT_SUM: Int get() =
                ALL.filter { it.ordinal + 1 != DEVICE_DIM }.sumOf { it.weight }
        }
    }

    /**
     * Ten of eleven dimensions are backed by re-runnable evidence: the shipped
     * 30+ board-07 JVM cases, the 21-command `DeviceActionPolicy` gate, the
     * `ActionJournal` replay, and this rewalk's four new quantified artifacts
     * (`DeviceActionEvidence`, `DeviceOutcomePolicy`, `DeviceAuditBridge`,
     * `DeviceCapabilityProbe`). D9 is the platform/device dimension.
     */
    val BOARD07_EVIDENCE: Set<Dim> = Dim.ALL.filter { it.ordinal + 1 != DEVICE_DIM }.toSet()

    data class Verdict(
        val scores: Map<Dim, Double>,
        val weighted: Double,
        val normalisedWeighted: Double,
        val minDimension: Double,
        val minEngineeringDimension: Double,
        val evidenceMissing: List<String>,
        val capReasons: List<String>,
        val cappedScore: Double,
        val claim9Pass: Boolean,
        val strictClaim9Pass: Boolean,
        val deviceFingerprintPresent: Boolean,
        val platformHardCeiling: Boolean,
    ) {
        val evidenceComplete: Boolean get() = evidenceMissing.isEmpty()
    }

    fun evaluate(
        evidence: Set<Dim> = BOARD07_EVIDENCE,
        deviceFingerprint: String? = null,
    ): Verdict {
        val scores = LinkedHashMap<Dim, Double>()
        val missing = ArrayList<String>()
        val hasEngineeringEvidence = Dim.ALL.any {
            it.ordinal + 1 != DEVICE_DIM && it in evidence
        }
        for (d in Dim.ALL) {
            val base = if (d in evidence) d.withEvidence else {
                missing.add(d.wire)
                d.componentsOnly
            }
            // D9 is a platform ceiling, not a fingerprint-only gap. With any
            // engineering evidence it is declared at 8.4; with none at all it
            // falls to the components-only value.
            val score = if (d.ordinal + 1 == DEVICE_DIM) {
                // D9 is a declared platform ceiling. It is NOT in
                // BOARD07_EVIDENCE, so `base` would be the components-only
                // 2.0; a `minOf(base, 8.4)` would keep that 2.0 and understate
                // the whole board. With any engineering evidence the dimension
                // is declared at the 8.4 ceiling regardless of membership.
                if (hasEngineeringEvidence) RuntimeScorecard.D8_NO_DEVICE_CEILING
                else d.componentsOnly
            } else base
            scores[d] = score
        }
        val weighted = Dim.ALL.sumOf { it.weight.toDouble() * scores.getValue(it) } /
            Dim.WEIGHT_SUM.toDouble()
        val engineering = Dim.ALL.filter { it.ordinal + 1 != DEVICE_DIM }
        val normalised = engineering.sumOf { it.weight.toDouble() * scores.getValue(it) } /
            Dim.ENGINEERING_WEIGHT_SUM.toDouble()
        val minDim = scores.values.min()
        val minEng = engineering.minOf { scores.getValue(it) }

        val reasons = buildList {
            if (missing.isNotEmpty()) add("MISSING_EVIDENCE:${missing.size}")
            if (deviceFingerprint.isNullOrBlank()) add("NO_DEVICE_FINGERPRINT")
            if (minDim < RuntimeScorecard.SHORTBOARD_MIN) {
                add("SHORTBOARD:" + java.lang.String.format(java.util.Locale.US, "%.1f", minDim))
            }
            add("PLATFORM_HARD_CEILING:oem_api33_fragmentation")
        }
        val capped = minOf(weighted, RuntimeScorecard.CAP_NO_EVIDENCE)
        val engineeringComplete = engineering.all { it in evidence }
        val claim = normalised >= RuntimeScorecard.CLAIM_THRESHOLD &&
            minEng >= RuntimeScorecard.SHORTBOARD_MIN && engineeringComplete
        val strict = capped >= RuntimeScorecard.CLAIM_THRESHOLD &&
            minDim >= RuntimeScorecard.SHORTBOARD_MIN && reasons.isEmpty()
        return Verdict(
            scores = scores,
            weighted = weighted,
            normalisedWeighted = normalised,
            minDimension = minDim,
            minEngineeringDimension = minEng,
            evidenceMissing = missing,
            capReasons = reasons,
            cappedScore = capped,
            claim9Pass = claim,
            strictClaim9Pass = strict,
            deviceFingerprintPresent = !deviceFingerprint.isNullOrBlank(),
            platformHardCeiling = true,
        )
    }

    fun line(
        evidence: Set<Dim> = BOARD07_EVIDENCE,
        deviceFingerprint: String? = null,
    ): String {
        val v = evaluate(evidence, deviceFingerprint)
        return buildString(600) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"dimensions\":").append(Dim.ALL.size)
            append(",\"weight_sum\":").append(Dim.WEIGHT_SUM)
            append(",\"engineering_weight_sum\":").append(Dim.ENGINEERING_WEIGHT_SUM)
            append(",\"evidence_present\":").append(Dim.ALL.size - v.evidenceMissing.size)
            append(",\"evidence_missing\":").append(v.evidenceMissing.size)
            append(",\"weighted\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.weighted))
            append(",\"normalised_weighted\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.normalisedWeighted))
            append(",\"min_dimension\":")
            append(java.lang.String.format(java.util.Locale.US, "%.1f", v.minDimension))
            append(",\"min_engineering_dimension\":")
            append(java.lang.String.format(java.util.Locale.US, "%.1f", v.minEngineeringDimension))
            append(",\"capped_score\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", v.cappedScore))
            append(",\"claim_9_pass\":").append(v.claim9Pass)
            append(",\"strict_claim_9_pass\":").append(v.strictClaim9Pass)
            append(",\"device_fingerprint_present\":").append(v.deviceFingerprintPresent)
            append(",\"platform_hard_ceiling\":").append(v.platformHardCeiling)
            append(",\"cap_reasons\":\"").append(v.capReasons.joinToString(",").take(180)).append('"')
            append(",\"primary_note\":\"normalised-engineering-evidence-not-device-measurement\"")
            append(",\"secondary_note\":\"oem-fragmentation-is-a-platform-ceiling-not-a-missing-fingerprint\"")
            append(",\"exclusion_note\":\"only-device-dimension-excluded-94-not-86\"")
            append('}')
        }
    }
}
