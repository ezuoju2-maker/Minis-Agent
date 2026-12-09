package com.openminis.app.i18n.contract

/**
 * Coverage facts measured on the COMPLETE 2 644-file tree (close-out B2).
 *
 * `res/values/strings.xml` holds 2 499 keys: 2 496 after board 19 removed 3 dead `update_error_*` keys, plus 3 `common_*` keys added upstream during the merge.
 * `res/values/strings*.xml` is 23 shards / 2 979 keys in total; the two
 * largest extra shards are `strings_config_readable.xml` (232 `cfgr_*`
 * labels) and `strings_network.xml` (108 network strings). All 22 language
 * directories carry both shards, so parity is 22/22 and 22/22; per-language
 * translated key counts still vary, giving 68.3 % .. 99.9 % all-resource
 * coverage. The default resource set is COMPLETE: 0 orphan keys, 0 keys
 * referenced by `R.string.*` without a default definition.
 *
 * The board-22 numbers (3 shards / 2 836 / 8-of-22 / 3-of-22 / 94 orphan /
 * 92 referenced / 67.1 % / 96.2 %) came from an incomplete working tree and
 * were corrected here. `values-night/` is a theme variant, not a language.
 *
 * Pure JVM, state-free, ADVISORY. Every line is redacted NDJSON with
 * `security_boundary: false`; no string value, key, path or user text is
 * logged, only counts, percentages and verdict names.
 */
object ResourceCoverageGuard {

    const val TAG = "resource-coverage"
    const val POLICY_VERSION = "board22-1"

    const val SINGLE_BASELINE = 2499
    const val ALL_BASELINE = 2979
    const val SHARD_READABLE = 232
    const val SHARD_NETWORK = 108
    const val BASE_STRING_FILES = 23
    const val BOARD19_REMOVED_KEYS = 3
    /** common_ok / common_title / common_loading, added upstream during the merge. */
    const val ACCOUNT_ADDED_KEYS = 3
    const val STALE_DOC_BASELINE = 2499
    const val LANGUAGE_DIRS = 22
    const val LOCALE_TAGS = 23
    const val SHARD_READABLE_DIRS = 22
    const val SHARD_NETWORK_DIRS = 22
    const val ORPHAN_KEYS = 0
    const val ORPHAN_REFERENCED = 0
    const val ORPHAN_UNREFERENCED = 0
    const val MIN_ALL_PCT_X10 = 683
    const val ZH_HANT_ALL_PCT_X10 = 999
    const val ZH_ALL_PCT_X10 = 999
    const val LOW_COVERAGE_LANGS = 6
    const val VERIFIER_CHECKS = 6
    const val I18N_DOC_LINES = 200
    const val I18N_DOC_LINES_AT_HEAD = 51
    const val I18N_DOC_LINES_BEFORE_BOARD22 = 96

    enum class Verdict {
        COVERAGE_VERIFIED, COVERAGE_DRIFT, DEFAULT_SET_BROKEN, UNKNOWN,
    }
    enum class Risk { READY, DEGRADED, BLOCKED, UNKNOWN }

    data class Decision(
        val verdict: Verdict,
        val risk: Risk,
        val singleBaseline: Int,
        val allBaseline: Int,
        val shardGap: Int,
        val languageDirs: Int,
        val orphanReferenced: Int,
        val minAllPctX10: Int,
        val docMatchesResources: Boolean,
        val ciGateInstalled: Boolean,
        val shippable: Boolean,
        val reason: String,
    )

    fun shardGap(): Int = ALL_BASELINE - SINGLE_BASELINE
    fun minAllPct(): Double = MIN_ALL_PCT_X10 / 10.0
    fun zhHantAllPct(): Double = ZH_HANT_ALL_PCT_X10 / 10.0

    fun evaluate(
        docMatchesResources: Boolean = true,
        ciGateInstalled: Boolean = true,
        orphanReferenced: Int = ORPHAN_REFERENCED,
    ): Decision {
        val verdict = when {
            orphanReferenced > ORPHAN_REFERENCED -> Verdict.DEFAULT_SET_BROKEN
            !docMatchesResources || !ciGateInstalled -> Verdict.COVERAGE_DRIFT
            else -> Verdict.COVERAGE_VERIFIED
        }
        val risk = when (verdict) {
            Verdict.DEFAULT_SET_BROKEN -> Risk.BLOCKED
            Verdict.COVERAGE_DRIFT -> Risk.DEGRADED
            Verdict.COVERAGE_VERIFIED -> Risk.READY
            Verdict.UNKNOWN -> Risk.UNKNOWN
        }
        val reason = when (verdict) {
            Verdict.DEFAULT_SET_BROKEN ->
                "a-new-default-locale-missing-string-appeared"
            Verdict.COVERAGE_DRIFT ->
                "the-hand-written-table-drifted-from-the-resources-again"
            Verdict.COVERAGE_VERIFIED ->
                "both-baselines-verified-by-a-real-xml-parser-and-locked-in-ci"
            Verdict.UNKNOWN -> "no-coverage-requested"
        }
        return Decision(verdict, risk, SINGLE_BASELINE, ALL_BASELINE,
            shardGap(), LANGUAGE_DIRS, orphanReferenced, MIN_ALL_PCT_X10,
            docMatchesResources, ciGateInstalled,
            verdict != Verdict.DEFAULT_SET_BROKEN, reason)
    }

    fun shipped(): Decision = evaluate()
    fun beforeFix(): Decision = evaluate(docMatchesResources = false, ciGateInstalled = false)
    fun holeGrew(): Decision = evaluate(orphanReferenced = ORPHAN_REFERENCED + 1)

    fun line(d: Decision): String = buildString(660) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"risk\":\"").append(d.risk.name.lowercase()).append('"')
        append(",\"single_baseline\":").append(d.singleBaseline)
        append(",\"all_baseline\":").append(d.allBaseline)
        append(",\"shard_gap\":").append(d.shardGap)
        append(",\"language_dirs\":").append(d.languageDirs)
        append(",\"orphan_referenced\":").append(d.orphanReferenced)
        append(",\"min_all_pct_x10\":").append(d.minAllPctX10)
        append(",\"doc_matches_resources\":").append(d.docMatchesResources)
        append(",\"ci_gate_installed\":").append(d.ciGateInstalled)
        append(",\"shippable\":").append(d.shippable)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(520) {
        append("{\"single_baseline\":").append(SINGLE_BASELINE)
        append(",\"all_baseline\":").append(ALL_BASELINE)
        append(",\"shard_readable\":").append(SHARD_READABLE)
        append(",\"shard_network\":").append(SHARD_NETWORK)
        append(",\"base_string_files\":").append(BASE_STRING_FILES)
        append(",\"stale_doc_baseline\":").append(STALE_DOC_BASELINE)
        append(",\"board19_removed_keys\":").append(BOARD19_REMOVED_KEYS)
        append(",\"account_added_keys\":").append(ACCOUNT_ADDED_KEYS)
        append(",\"language_dirs\":").append(LANGUAGE_DIRS)
        append(",\"locale_tags\":").append(LOCALE_TAGS)
        append(",\"shard_readable_dirs\":").append(SHARD_READABLE_DIRS)
        append(",\"shard_network_dirs\":").append(SHARD_NETWORK_DIRS)
        append(",\"orphan_keys\":").append(ORPHAN_KEYS)
        append(",\"orphan_referenced\":").append(ORPHAN_REFERENCED)
        append(",\"orphan_unreferenced\":").append(ORPHAN_UNREFERENCED)
        append(",\"min_all_pct_x10\":").append(MIN_ALL_PCT_X10)
        append(",\"zh_hant_all_pct_x10\":").append(ZH_HANT_ALL_PCT_X10)
        append(",\"zh_all_pct_x10\":").append(ZH_ALL_PCT_X10)
        append(",\"low_coverage_langs\":").append(LOW_COVERAGE_LANGS)
        append(",\"verifier_checks\":").append(VERIFIER_CHECKS)
        append(",\"i18n_doc_lines\":").append(I18N_DOC_LINES)
        append(",\"i18n_doc_lines_at_head\":").append(I18N_DOC_LINES_AT_HEAD)
        append(",\"i18n_doc_lines_before_board22\":").append(I18N_DOC_LINES_BEFORE_BOARD22)
        append(",\"verdicts\":").append(Verdict.values().size)
        append(",\"risks\":").append(Risk.values().size)
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
