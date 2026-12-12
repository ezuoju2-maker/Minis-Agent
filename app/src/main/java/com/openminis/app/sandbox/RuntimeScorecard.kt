package com.openminis.app.sandbox

/**
 * Machine-checkable 11-dimension scorecard for the sandbox runtime.
 *
 * The old board-05 verdict used 14 equally weighted dimensions and concluded
 * "PRoot architecture caps the board at 6.93, `can_claim_9=false`". The 2026-12
 * full rewalk re-audited that: equal weighting dilutes load-bearing dimensions
 * (isolation, governance, audit chain) with low-risk ones (documentation), and
 * three of the four "structural gaps" were scoring choices, not physics —
 * syscall allowlisting in the PRoot translation layer, JVM-side resource
 * limits, and VpnService egress are all implementable. The only real hard
 * ceiling is D2: PRoot is a ptrace path-translation layer, not an isolation
 * boundary; the real boundary is Android UID + SELinux + zygote seccomp.
 *
 * This object encodes the reaudited 11 weighted dimensions, the short-board
 * rule and the evidence discipline as plain Kotlin so the number can be
 * recomputed by a test instead of being a self-assessment adjective. It does
 * NOT claim the board currently scores 9.16: that is the ceiling **if** every
 * dimension has a re-runnable evidence artifact. This build has no device
 * fingerprint and only three dimensions backed by re-runnable JVM evidence, so
 * `line()` honestly reports `claim_9_pass=false` and `cap=8.9`.
 *
 * Pure JVM, deterministic, no Android and no org.json.
 */
object RuntimeScorecard {

    const val TAG = "runtime-scorecard"
    const val POLICY_VERSION = "board05-5"

    const val CLAIM_THRESHOLD = 9.0
    const val SHORTBOARD_MIN = 8.5
    const val CAP_NO_EVIDENCE = 8.9
    const val D2_CEILING = 8.5
    const val D8_NO_DEVICE_CEILING = 8.4
    const val ENGINEERING_CEILING_WITH_FULL_EVIDENCE = 9.16

    enum class Dim(
        val wire: String,
        val weight: Int,
        val withEvidence: Double,
        val componentsOnly: Double,
        val hardCeiling: Double? = null,
    ) {
        D1("runtime_reality", 10, 9.2, 4.0),
        D2("isolation_boundary", 15, 8.5, 4.0, D2_CEILING),
        D3("path_namespace", 10, 9.5, 3.0),
        D4("process_resource_timeout", 12, 9.3, 4.0),
        D5("toolchain_16k_elf", 8, 9.0, 3.0),
        D6("audit_chain_bridge", 12, 9.4, 4.0),
        D7("capability_probe", 8, 9.5, 3.0),
        D8("device_authenticity", 8, 9.0, 2.0),
        D9("injection_escape_coverage", 7, 9.1, 3.0),
        D10("tests_and_corpus", 6, 9.3, 3.0),
        D11("docs_discoverability", 4, 9.4, 5.0),
        ;

        companion object {
            val ALL: Set<Dim> = Dim.values().toSet()
            /** Weight sum is deliberately 100; tests assert it. */
            val WEIGHT_SUM: Int get() = ALL.sumOf { it.weight }
        }
    }

    /**
     * Dimensions this build can actually point at with a re-runnable JVM
     * artifact: the three-way evidence ledger (D7), the 100k-case output
     * truncation suite + mutation control (D10), and the machine-readable
     * scorecard + runbook (D11). Everything else is explicitly missing.
     */
    val BOARD05_EVIDENCE: Set<Dim> = setOf(Dim.D7, Dim.D10, Dim.D11)

    data class Verdict(
        val scores: Map<Dim, Double>,
        val weighted: Double,
        val minDimension: Double,
        val evidencePresent: Int,
        val evidenceMissing: List<String>,
        val capReasons: List<String>,
        val cappedScore: Double,
        val claim9Pass: Boolean,
        val deviceFingerprintPresent: Boolean,
    ) {
        val evidenceComplete: Boolean get() = evidenceMissing.isEmpty()
    }

    /**
     * @param evidence dimensions backed by a re-runnable evidence artifact
     * @param deviceFingerprint real device fingerprint; null means no device run
     */
    fun evaluate(
        evidence: Set<Dim> = BOARD05_EVIDENCE,
        deviceFingerprint: String? = null,
    ): Verdict {
        val scores = LinkedHashMap<Dim, Double>()
        val missing = ArrayList<String>()
        for (d in Dim.ALL) {
            val base = if (d in evidence) {
                minOf(d.withEvidence, d.hardCeiling ?: 10.0)
            } else {
                missing.add(d.wire)
                d.componentsOnly
            }
            // No device fingerprint: D8 drops to 8.4 regardless of declaration.
            val score = if (d == Dim.D8 && deviceFingerprint.isNullOrBlank()) {
                minOf(base, D8_NO_DEVICE_CEILING)
            } else {
                base
            }
            scores[d] = score
        }
        val weighted = Dim.ALL.sumOf { it.weight.toDouble() * scores.getValue(it) } /
            Dim.WEIGHT_SUM.toDouble()
        val minDim = scores.values.min()

        val reasons = buildList {
            if (missing.isNotEmpty()) add("MISSING_EVIDENCE:${missing.size}")
            if (deviceFingerprint.isNullOrBlank()) add("NO_DEVICE_FINGERPRINT")
            if (minDim < SHORTBOARD_MIN) {
                add("SHORTBOARD:" + java.lang.String.format(java.util.Locale.US, "%.1f", minDim))
            }
            if (scores.getValue(Dim.D2) > D2_CEILING) add("D2_ABOVE_HARD_CEILING")
        }
        val cap = if (reasons.isEmpty()) Double.POSITIVE_INFINITY else CAP_NO_EVIDENCE
        val finalScore = minOf(weighted, cap)
        val claim = finalScore >= CLAIM_THRESHOLD &&
            minDim >= SHORTBOARD_MIN && reasons.isEmpty()
        return Verdict(
            scores = scores,
            weighted = weighted,
            minDimension = minDim,
            evidencePresent = Dim.ALL.size - missing.size,
            evidenceMissing = missing,
            capReasons = reasons,
            cappedScore = finalScore,
            claim9Pass = claim,
            deviceFingerprintPresent = !deviceFingerprint.isNullOrBlank(),
        )
    }

    /** Startup line: current honest state, plus the clearly labelled ceiling. */
    fun line(
        evidence: Set<Dim> = BOARD05_EVIDENCE,
        deviceFingerprint: String? = null,
    ): String {
        val v = evaluate(evidence, deviceFingerprint)
        return buildString(420) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"dimensions\":").append(Dim.ALL.size)
            append(",\"weight_sum\":").append(Dim.WEIGHT_SUM)
            append(",\"evidence_present\":").append(v.evidencePresent)
            append(",\"evidence_missing\":").append(v.evidenceMissing.size)
            append(",\"weighted\":")
            append(String.format(java.util.Locale.US, "%.3f", v.weighted))
            append(",\"min_dimension\":")
            append(String.format(java.util.Locale.US, "%.1f", v.minDimension))
            append(",\"d2_hard_ceiling\":").append(D2_CEILING)
            append(",\"cap_reasons\":\"")
            append(v.capReasons.joinToString(",").take(160))
            append('"')
            append(",\"capped_score\":")
            append(String.format(java.util.Locale.US, "%.3f", v.cappedScore))
            append(",\"claim_9_pass\":").append(v.claim9Pass)
            append(",\"device_fingerprint_present\":").append(v.deviceFingerprintPresent)
            append(",\"engineering_ceiling_with_full_evidence\":")
            append(ENGINEERING_CEILING_WITH_FULL_EVIDENCE)
            append(",\"ceiling_note\":\"engineering-ceiling-not-measured\"")
            append(",\"isolation_note\":\"PRoot-is-compatibility-layer-android-sandbox-is-boundary\"")
            append('}')
        }
    }
}
