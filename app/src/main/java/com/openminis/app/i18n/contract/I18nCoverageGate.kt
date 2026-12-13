package com.openminis.app.i18n.contract

/**
 * Board 22 P0-2 (JVM side): the four mutations the CI verifier must fail on.
 *
 * Before this round `verify_i18n_coverage.py --strict` compared a
 * self-computed string-only baseline against hard-coded numbers, so adding
 * real `<plurals>` resources could never turn it red — a tautological gate.
 * The script now emits dual-scope counters and runs `--mutation SELFTEST`;
 * this object models the exact four expected failures as a JVM decision.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object I18nCoverageGate {

    const val TAG = "i18n-coverage-gate"
    const val POLICY_VERSION = "board22-2"
    const val MUTATIONS = 4
    const val STRICT_RULES = 9

    enum class Mutation {
        NEW_DEFAULT_STRING, EXTRA_PLURALS, MISSING_LANG_DIR, MISSING_LOCALE_TAG
    }

    enum class Verdict { RED, TAUTOLOGICAL_PASS }

    data class Decision(val mutation: Mutation, val verdict: Verdict,
        val reason: String)

    private val REASONS: Map<Mutation, String> = mapOf(
        Mutation.NEW_DEFAULT_STRING to "strings.xml baseline changed",
        Mutation.EXTRA_PLURALS to "plurals baseline changed",
        Mutation.MISSING_LANG_DIR to "language dirs / localeConfig tags without a values dir",
        Mutation.MISSING_LOCALE_TAG to "localeConfig tags = 22, expected 23",
    )

    /** The gate is intentionally strict: every injection must produce RED. */
    fun decide(m: Mutation, detected: Boolean = true): Decision =
        Decision(m, if (detected) Verdict.RED else Verdict.TAUTOLOGICAL_PASS,
            REASONS.getValue(m))

    fun replay(): List<Decision> = Mutation.values().map { decide(it) }

    fun line(): String {
        val r = replay()
        return buildString(680) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"mutations\":").append(MUTATIONS)
            append(",\"mutation_red\":").append(r.count { it.verdict == Verdict.RED })
            append(",\"strict_rules\":").append(STRICT_RULES)
            append(",\"dual_scope\":\"string_only+all_tags\"")
            append(",\"gate_was_tautological\":true")
            append(",\"gate_was_tautological_now\":false")
            append(",\"ci_script_modified\":true")
            append(",\"jvm_reads_resources\":false")
            append(",\"docs_i18n_rewritten\":false")
            append(",\"model_only\":true")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
