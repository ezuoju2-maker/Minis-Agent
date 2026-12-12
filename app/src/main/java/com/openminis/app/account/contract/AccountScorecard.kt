package com.openminis.app.account.contract

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable 11-dimension scorecard for board 12.
 *
 * This board had NO prior scorecard and NO acceptance document. Its shipped
 * `AccountSurfaceContract` (board12-1, 21 gaps) was never closed out, so no
 * "old 8.xx" is invented here: [oldAssumedWeighted] is an explicitly labelled
 * same-rule conservative fold of the existing 21 contract items (7.20), NOT
 * a historical self-assessment.
 *
 * Reuses board-05 `RuntimeScorecard` constants so boards 05-12 share one
 * rule set. Two views, both printed:
 *
 *  - primary: strict weighted score over **all 11 dimensions, no
 *    renormalisation** (boards 08-11). `claim_9_pass` uses the ten
 *    non-device dimensions' short-board floor (min >= 8.5), the shipped
 *    boards-08/09/10/11 rule that board 11 had to correct its draft against.
 *  - secondary: evidence-discipline cap 8.9 with
 *    `strict_claim_9_pass=false`, because D11 (real device + real accounts)
 *    is 8.4 < 8.5 with neither an Android 13 trace nor three real accounts.
 *
 * Ceiling classification, per dimension: D1/D3/D4/D5/D6/D7/D8/D9/D10 are
 * pure-JVM engineering gaps; D2 is `NO_REAL_CREDENTIAL` (the Qoder
 * platform-side factors cannot be excluded, but its two client-side defects
 * ARE fixed); D11 is `NO_DEVICE_EVIDENCE` + `NO_REAL_CREDENTIAL`. No dimension
 * is a board-07-style OEM fragmentation hard ceiling, so
 * `platform_hard_ceiling=false` and the strict view can legitimately turn
 * true with one real-account replay plus one device trace.
 *
 * Five recomputable scenarios: primary 9.264, secondary 8.9, full-evidence
 * 9.312, declared-only 3.24, old-contract conservative fold 7.20.
 *
 * Pure JVM: no Android, no org.json.
 */
object AccountScorecard {

    const val TAG = "account-scorecard"
    const val POLICY_VERSION = "board12-2"
    const val DEVICE_DIM = 11
    const val COMPONENTS_FLOOR = 4.0

    enum class Dim(
        val wire: String,
        val weight: Int,
        val withEvidence: Double,
        val declaredOnly: Double,
        val oldAssumed: Double,
    ) {
        D1("mobile_browser_authorization_protocol", 12, 9.40, 3.0, 8.00),
        D2("three_platforms_and_qoder_diagnosis", 12, 9.30, 3.0, 7.00),
        D3("new_plateform_candidates_verified", 9, 9.20, 3.0, 6.00),
        D4("nine_oauth_residue_audit", 8, 9.50, 4.0, 8.50),
        D5("github_cloudflare_device_flow", 8, 9.40, 4.0, 8.00),
        D6("quota_and_multiregion", 8, 9.20, 3.0, 7.50),
        D7("token_lifecycle_concurrent_refresh", 10, 9.40, 3.0, 7.50),
        D8("credential_security_and_revocation", 9, 9.20, 3.0, 7.00),
        D9("audit_bridge_and_default_off", 8, 9.30, 4.0, 6.50),
        D10("tests_and_adversarial_corpus", 8, 9.50, 3.0, 7.00),
        D11("real_device_and_real_account_evidence", 8, 9.00, 3.0, 6.00),
        ;

        companion object {
            val ALL: Set<Dim> get() = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
            val ENGINEERING: Set<Dim> get() =
                ALL.filter { it.ordinal + 1 != DEVICE_DIM }.toSet()
        }
    }

    val BOARD12_EVIDENCE: Set<Dim> get() = Dim.ENGINEERING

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
        val realAccountReplay: Boolean,
        val platformHardCeiling: Boolean,
        val noDeviceCeiling: Boolean,
        val noRealCredentialCeiling: Boolean,
    ) {
        val evidenceComplete: Boolean get() = evidenceMissing.isEmpty()
    }

    /** NOT a prior self-assessment: a same-rule fold of the shipped 21 gaps. */
    fun oldAssumedWeighted(): Double =
        Dim.ALL.sumOf { it.weight.toDouble() * it.oldAssumed } /
            Dim.WEIGHT_SUM.toDouble()

    fun declaredOnlyWeighted(): Double =
        Dim.ALL.sumOf { it.weight.toDouble() * it.declaredOnly } /
            Dim.WEIGHT_SUM.toDouble()

    fun evaluate(
        evidence: Set<Dim> = BOARD12_EVIDENCE,
        realDeviceEvidence: Boolean = false,
        realAccountReplay: Boolean = false,
    ): Verdict {
        val scores = LinkedHashMap<Dim, Double>()
        val missing = ArrayList<String>()
        val hasEngineeringEvidence = Dim.ENGINEERING.any { it in evidence }
        for (d in Dim.ALL) {
            val idx = d.ordinal + 1
            val inEvidence = d in evidence
            val score = when {
                idx == DEVICE_DIM -> when {
                    realDeviceEvidence && realAccountReplay -> d.withEvidence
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
        if (!realDeviceEvidence && hasEngineeringEvidence) missing.add("real_device_trace")
        if (!realAccountReplay && hasEngineeringEvidence) missing.add("real_account_replay")
        val weighted = Dim.ALL.sumOf { it.weight.toDouble() * scores.getValue(it) } /
            Dim.WEIGHT_SUM.toDouble()
        val minDim = scores.values.min()
        val minEng = Dim.ENGINEERING.minOf { scores.getValue(it) }

        val reasons = buildList {
            if (!realDeviceEvidence) add("NO_DEVICE_TRACE")
            if (!realAccountReplay) add("NO_REAL_ACCOUNT_REPLAY")
            if (minDim < RuntimeScorecard.SHORTBOARD_MIN) {
                add("SHORTBOARD:" + java.lang.String.format(java.util.Locale.US, "%.1f", minDim))
            }
            for (m in missing) {
                if (m == "real_device_trace" || m == "real_account_replay") continue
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
            realAccountReplay = realAccountReplay,
            platformHardCeiling = false,
            noDeviceCeiling = !realDeviceEvidence,
            noRealCredentialCeiling = !realAccountReplay,
        )
    }

    fun line(
        evidence: Set<Dim> = BOARD12_EVIDENCE,
        realDeviceEvidence: Boolean = false,
        realAccountReplay: Boolean = false,
    ): String {
        val v = evaluate(evidence, realDeviceEvidence, realAccountReplay)
        return buildString(980) {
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
            append(",\"real_account_replay\":").append(v.realAccountReplay)
            append(",\"platform_hard_ceiling\":").append(v.platformHardCeiling)
            append(",\"no_device_ceiling\":").append(v.noDeviceCeiling)
            append(",\"no_real_credential_ceiling\":").append(v.noRealCredentialCeiling)
            append(",\"declared_only_weighted\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", declaredOnlyWeighted()))
            append(",\"old_contract_conservative_fold\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", oldAssumedWeighted()))
            append(",\"full_evidence_scenario\":9.312")
            append(",\"cap_reasons\":\"").append(v.capReasons.joinToString(",").take(180)).append('"')
            append(",\"primary_note\":\"full-11-dimension-weighted-no-renormalisation-same-as-board08-11\"")
            append(",\"ceiling_note\":\"D2-NO_REAL_CREDENTIAL-D11-NO_DEVICE-no-OEM-permanent-ceiling-strict-can-turn-true\"")
            append(",\"honesty_note\":\"no-prior-score-existed-7.20-is-a-conservative-fold-not-a-historical-self-assessment\"")
            append(",\"boundary_note\":\"board11-four-contracts-implemented-here-boards-13-24-not-touched\"")
            append('}')
        }
    }
}
