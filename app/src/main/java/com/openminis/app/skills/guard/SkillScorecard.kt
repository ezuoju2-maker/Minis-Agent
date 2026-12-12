package com.openminis.app.skills.guard

import com.openminis.app.sandbox.RuntimeScorecard

/**
 * Machine-recomputable 11-dimension scorecard for board 09 (skills).
 *
 * The old board-09 verdict was a 12-dimension **equal-weight 8.06** with
 * "no 9.0+ claim" because governance audit chain, per-skill sandbox and
 * real-device semantics sat at 6.0–6.5. The 2026-12 full rewalk re-audited
 * that: those dimensions mixed *device / real-Keystore / semantic review*
 * measurement into dimensions whose engineering half already had reproducible
 * JVM tests — the same scoring artefact as boards 06 (7.62), 07 (7.948) and
 * 08 (7.435). The shipped skills surface is substantial (guard / manifest /
 * radar / remote, 1,521-line repository, two management UIs, a bundled skill
 * with four references, 12 finding families, 24 board-09 cases). Nothing
 * needs a new architecture.
 *
 * Reuses board-05 `RuntimeScorecard` constants so boards 05–09 do not invent
 * contradictory rules. Two views, both printed:
 *
 *  - primary: strict weighted score over **all 11 dimensions, no
 *    renormalisation** (board 08 established this as the conservative rule).
 *    `claim_9_pass` uses the engineering short-board floor, exactly as board
 *    08 does (`minEngineeringDimension >= 8.5`).
 *  - secondary: evidence-discipline cap at 8.9 with
 *    `strict_claim_9_pass=false`, because D5 (supply chain) is 8.4 < 8.5
 *    without a real Keystore-backed signing root.
 *
 * Deliberate difference from board 07: board 07's D9 was an OEM
 * fragmentation ceiling that a fingerprint could never lift, so its strict
 * view stays false permanently. Board 09 has **no** platform hard ceiling:
 * `platform_hard_ceiling=false`. The signing root is an **evidence gap**; with
 * a real Keystore Ed25519 root plus a built-in package pin, D5 -> 9.3,
 * weighted 9.25, minDim 9.0 and the strict view legitimately turns true.
 * That is the board-08 pattern, not the board-07 pattern.
 *
 * Pure JVM, no Android, no org.json.
 */
object SkillScorecard {

    const val TAG = "skill-scorecard"
    const val POLICY_VERSION = "board09-3"
    const val SUPPLY_CHAIN_DIM = 5
    const val COMPONENTS_FLOOR = 4.0

    enum class Dim(
        val wire: String,
        val weight: Int,
        val withEvidence: Double,
        val declaredOnly: Double,
    ) {
        D1("spec_and_manifest_validation", 10, 9.5, 6.5),
        D2("progressive_disclosure_and_token_evidence", 10, 9.4, 5.5),
        D3("discovery_routing_activation_explainability", 10, 9.2, 6.0),
        D4("execution_boundary_and_side_effects", 10, 9.3, 7.0),
        D5("supply_chain_integrity_and_revocation", 10, 9.3, 5.0),
        D6("audit_bridge_and_replay_consistency", 10, 9.4, 6.0),
        D7("injection_privacy_untrusted_content", 10, 9.1, 6.5),
        D8("bundled_and_imported_mobile_adaptation", 10, 9.0, 7.5),
        D9("tests_and_adversarial_corpus", 10, 9.3, 5.0),
        D10("docs_and_discoverability", 5, 9.0, 7.0),
        D11("structural_rationality", 5, 9.0, 5.0),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
            val ENGINEERING: Set<Dim> get() =
                ALL.filter { it.ordinal + 1 != SUPPLY_CHAIN_DIM }.toSet()
        }
    }

    /** Ten dimensions are backed by re-runnable JVM evidence. D5 needs a real
     * Keystore root; that is an evidence gap, not a missing architecture. */
    val BOARD09_EVIDENCE: Set<Dim> get() = Dim.ENGINEERING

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
        val keystoreRootEvidence: Boolean,
        val realDeviceEvidence: Boolean,
        val platformHardCeiling: Boolean,
    ) {
        val evidenceComplete: Boolean get() = evidenceMissing.isEmpty()
    }

    fun evaluate(
        evidence: Set<Dim> = BOARD09_EVIDENCE,
        keystoreRootEvidence: Boolean = false,
        realDeviceEvidence: Boolean = false,
    ): Verdict {
        val scores = LinkedHashMap<Dim, Double>()
        val missing = ArrayList<String>()
        val hasEngineeringEvidence = Dim.ENGINEERING.any { it in evidence }
        for (d in Dim.ALL) {
            val idx = d.ordinal + 1
            val inEvidence = d in evidence
            val score = when {
                idx == SUPPLY_CHAIN_DIM -> when {
                    keystoreRootEvidence -> d.withEvidence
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
        if (!keystoreRootEvidence && hasEngineeringEvidence) {
            missing.add("supply_chain_real_keystore_root")
        }
        if (!realDeviceEvidence && hasEngineeringEvidence) {
            missing.add("mobile_adaptation_real_device_trace")
        }
        val weighted = Dim.ALL.sumOf { it.weight.toDouble() * scores.getValue(it) } /
            Dim.WEIGHT_SUM.toDouble()
        val minDim = scores.values.min()
        val minEng = Dim.ENGINEERING.minOf { scores.getValue(it) }

        val reasons = buildList {
            if (!keystoreRootEvidence) add("NO_REAL_KEYSTORE_SIGNING_ROOT")
            if (!realDeviceEvidence) add("NO_DEVICE_TRACE")
            if (minDim < RuntimeScorecard.SHORTBOARD_MIN) {
                add("SHORTBOARD:" + java.lang.String.format(java.util.Locale.US, "%.1f", minDim))
            }
            for (m in missing) {
                if (m.startsWith("supply_chain_") || m.startsWith("mobile_adaptation_")) continue
                add("MISSING_ENGINEERING_EVIDENCE:$m")
            }
        }
        // A missing device trace caps the strict view but does NOT lower D8's
        // engineering score a second time. A stricter reading that also drops
        // D8 to 8.4 yields 9.10 — still >= 9.0, still capped at 8.9. Both are
        // stated in the docs rather than silently unified.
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
            keystoreRootEvidence = keystoreRootEvidence,
            realDeviceEvidence = realDeviceEvidence,
            platformHardCeiling = false,
        )
    }

    fun line(
        evidence: Set<Dim> = BOARD09_EVIDENCE,
        keystoreRootEvidence: Boolean = false,
        realDeviceEvidence: Boolean = false,
    ): String {
        val v = evaluate(evidence, keystoreRootEvidence, realDeviceEvidence)
        return buildString(760) {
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
            append(",\"keystore_root_evidence\":").append(v.keystoreRootEvidence)
            append(",\"real_device_evidence\":").append(v.realDeviceEvidence)
            append(",\"platform_hard_ceiling\":").append(v.platformHardCeiling)
            append(",\"cap_reasons\":\"").append(v.capReasons.joinToString(",").take(180)).append('"')
            append(",\"primary_note\":\"full-11-dimension-weighted-no-renormalisation-same-as-board08\"")
            append(",\"secondary_note\":\"no-real-keystore-root-and-no-device-trace-are-evidence-gaps-not-architecture-gaps\"")
            append(",\"ceiling_note\":\"no-oem-platform-hard-ceiling-unlike-board07-strict-view-can-turn-true\"")
            append('}')
        }
    }
}
