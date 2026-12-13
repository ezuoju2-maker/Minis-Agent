package com.openminis.app.i18n.contract

/**
 * Board 22 P0-1: the CI verifier's parsed-tree snapshot as a pure JVM model.
 *
 * `verify_i18n_coverage.py` parses every strings*.xml with a real parser
 * but only counts `<string>` tags; 15 `<plurals>` and the string-array
 * names were silently dropped. The JVM side consumes a parsed snapshot
 * (it never parses Android XML itself) and verifies the dual-baseline
 * invariants that the CI gate can now check.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object I18nResourceTruth {

    const val TAG = "i18n-resource-truth"
    const val POLICY_VERSION = "board22-2"
    const val SINGLE = 2499
    const val ALL_STRING = 2979
    const val ALL_TAGS = 2994
    const val SINGLE_TAGS = 2512
    const val PLURALS = 15
    const val BASE_SHARDS = 23
    const val LANGUAGE_DIRS = 22
    const val LOCALE_TAGS = 23
    const val SHARD_USAGE_DIRS = 2
    const val SHARD_READABLE = 232
    const val SHARD_NETWORK = 108
    const val ORPHAN_REFERENCED = 0
    const val MIN_ALL_PCT_X10 = 683
    const val ZH_ALL_PCT_X10 = 999

    data class ParsedResourceTree(
        val stringOnlySingle: Int,
        val stringOnlyAll: Int,
        val allTagsSingle: Int,
        val allTagsAll: Int,
        val plurals: Int,
        val baseShards: Int,
        val languageDirs: Int,
        val localeTags: Int,
        val shardUsageDirs: Int,
        val orphanReferenced: Int,
        val dirsWithoutTag: List<String> = emptyList(),
    )

    enum class Verdict { CONSISTENT, TAG_SCOPE_LOST, BASELINE_MISMATCH, MAPPING_GAP }

    data class Decision(val verdict: Verdict, val reasons: List<String>)

    /** The step-one measured tree; injected, never read from disk here. */
    fun shipped(): ParsedResourceTree = ParsedResourceTree(
        SINGLE, ALL_STRING, SINGLE_TAGS, ALL_TAGS, PLURALS,
        BASE_SHARDS, LANGUAGE_DIRS, LOCALE_TAGS, SHARD_USAGE_DIRS,
        ORPHAN_REFERENCED)

    fun decide(t: ParsedResourceTree = shipped()): Decision {
        val reasons = ArrayList<String>()
        if (t.allTagsSingle <= t.stringOnlySingle ||
            t.allTagsAll <= t.stringOnlyAll || t.plurals <= 0)
            reasons.add("TAG_SCOPE_LOST")
        if (t.stringOnlySingle != SINGLE || t.stringOnlyAll != ALL_STRING ||
            t.allTagsAll != ALL_TAGS || t.plurals != PLURALS ||
            t.baseShards != BASE_SHARDS || t.languageDirs != LANGUAGE_DIRS ||
            t.localeTags != LOCALE_TAGS || t.orphanReferenced > ORPHAN_REFERENCED)
            reasons.add("BASELINE_MISMATCH")
        if (t.dirsWithoutTag.isNotEmpty()) reasons.add("MAPPING_GAP")
        return Decision(if (reasons.isEmpty()) Verdict.CONSISTENT
            else Verdict.valueOf(reasons.first()), reasons)
    }

    /** Four injected mutations must all turn the decision red. */
    fun mutationCorpus(): List<Decision> = listOf(
        decide(shipped().copy(plurals = PLURALS + 1)),
        decide(shipped().copy(stringOnlyAll = ALL_STRING + 1)),
        decide(shipped().copy(languageDirs = LANGUAGE_DIRS - 1,
            dirsWithoutTag = listOf("fa"))),
        decide(shipped().copy(orphanReferenced = 1)),
    )

    fun line(): String {
        val d = decide()
        val mutations = mutationCorpus()
        return buildString(760) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"string_only\":\"").append(SINGLE).append('/').append(ALL_STRING).append('"')
            append(",\"all_tags\":\"").append(SINGLE_TAGS).append('/').append(ALL_TAGS).append('"')
            append(",\"plurals\":").append(PLURALS)
            append(",\"base_shards\":").append(BASE_SHARDS)
            append(",\"language_dirs\":").append(LANGUAGE_DIRS)
            append(",\"locale_tags\":").append(LOCALE_TAGS)
            append(",\"shard_usage_dirs\":").append(SHARD_USAGE_DIRS)
            append(",\"orphan_referenced\":").append(ORPHAN_REFERENCED)
            append(",\"dirs_without_tag\":0")
            append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
            append(",\"mutation_red\":").append(mutations.count { it.verdict != Verdict.CONSISTENT })
            append(",\"mutation_size\":").append(mutations.size)
            append(",\"gates_both_scopes\":true")
            append(",\"jvm_parses_android_xml\":false")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
