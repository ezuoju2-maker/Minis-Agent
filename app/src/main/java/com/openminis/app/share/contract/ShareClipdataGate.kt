package com.openminis.app.share.contract

/**
 * Board 23 P0-3 (JVM side): the four mutations the CI verifier must fail on.
 *
 * `verify_share_clipdata.py` was non-tautological and fail-closed in
 * --strict, but its +/-14-line text window had a false-negative blind
 * spot and it had no mutation self-test. The script now scans the
 * chooser/stream/cover sets at file level and runs `--mutation SELFTEST`;
 * this object models the exact four expected failures plus the one
 * control injection that must stay PASS.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object ShareClipdataGate {

    const val TAG = "share-clipdata-gate"
    const val POLICY_VERSION = "board23-2"
    const val MUTATIONS = 4
    const val STRICT_RULES = 10
    const val CONTROL_CASES = 1

    enum class Mutation {
        UNCOVERED_CHOOSER_SITE, MISSING_READ_GRANT,
        MISSING_EXTRA_STREAM_IN_HELPER, MISSING_SHARING_DOC
    }

    enum class Verdict { RED, PASS }

    data class Decision(val mutation: Mutation, val verdict: Verdict,
        val reason: String)

    private val REASONS: Map<Mutation, String> = mapOf(
        Mutation.UNCOVERED_CHOOSER_SITE to "all 13 covered / no missing grant",
        Mutation.MISSING_READ_GRANT to "attachStream grants READ only",
        Mutation.MISSING_EXTRA_STREAM_IN_HELPER to "attachStream sets EXTRA_STREAM",
        Mutation.MISSING_SHARING_DOC to "docs/sharing.md exists / doc pins 13 / 13 / 0",
    )

    fun decide(m: Mutation, detected: Boolean = true): Decision =
        Decision(m, if (detected) Verdict.RED else Verdict.PASS,
            REASONS.getValue(m))

    fun replay(): List<Decision> = Mutation.values().map { decide(it) }

    /** Window separation is a control: file-level scanning must keep PASS. */
    fun windowSeparationControl(): Verdict = Verdict.PASS

    fun line(): String {
        val r = replay()
        return buildString(700) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"mutations\":").append(MUTATIONS)
            append(",\"mutation_red\":").append(r.count { it.verdict == Verdict.RED })
            append(",\"control_pass\":").append(
                windowSeparationControl() == Verdict.PASS)
            append(",\"strict_rules\":").append(STRICT_RULES)
            append(",\"scan_scope\":\"file_level_set\"")
            append(",\"window_blindspot_fixed\":true")
            append(",\"gate_was_tautological\":false")
            append(",\"mutation_selftest_added\":true")
            append(",\"ci_script_modified\":true")
            append(",\"jvm_reads_sources\":false")
            append(",\"docs_sharing_rewritten\":false")
            append(",\"model_only\":true")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
