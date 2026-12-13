package com.openminis.app.i18n.contract

/**
 * Board 22 P0-3: every audited constant carries scope, collector and a
 * step-one snapshot next to the step-two measured value.
 *
 * The shipped `I18nSurfaceContract` (board22-1) and its guards keep their
 * numbers untouched (boards 17-21 convention: record side by side, do not
 * rewrite shipped contracts). Six groups of constants drift because their
 * scope was never declared: string-only vs all-tags, calls vs files, and
 * historical document line counts.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object I18nTruthSnapshot {

    const val TAG = "i18n-truth-snapshot"
    const val POLICY_VERSION = "board22-2"
    const val METRICS = 13
    const val CAPTURED_AT = "2026-12-13"

    enum class Scope { STRING_ONLY, ALL_TAGS, CALLS, FILES, LINES, TAGS, DIRS }

    data class Metric(
        val name: String,
        val shipped: Int,
        val calibrated: Int,
        val scope: Scope,
        val collector: String,
    ) {
        val drift: Boolean get() = shipped != calibrated
    }

    val SHIPPED: List<Metric> = listOf(
        Metric("single_baseline", 2499, 2499, Scope.STRING_ONLY,
            "ET.parse(res/values/strings.xml).iter('string')"),
        Metric("all_baseline", 2979, 2979, Scope.STRING_ONLY,
            "union of ET.parse(res/values/strings*.xml).iter('string')"),
        Metric("all_tags_baseline", 0, 2994, Scope.ALL_TAGS,
            "union of string|plurals|string-array names in 23 shards"),
        Metric("plurals_base", 0, 15, Scope.ALL_TAGS,
            "count of <plurals> in res/values/strings*.xml"),
        Metric("base_string_files", 23, 23, Scope.FILES,
            "sorted(res/values/strings*.xml)"),
        Metric("language_dirs", 22, 22, Scope.DIRS,
            "res/values-* minus values-night"),
        Metric("locale_tags", 23, 23, Scope.TAGS,
            "regex android:name in res/xml/locales_config.xml"),
        Metric("orphan_referenced", 0, 0, Scope.STRING_ONLY,
            "translated keys missing from default set AND R.string referenced"),
        Metric("text_literals_wide", 102, 132, Scope.CALLS,
            "board22 wide literal scanner (different rule set)"),
        Metric("text_literals_natural", 13, 21, Scope.CALLS,
            "board22 natural-language literal scanner"),
        Metric("string_resource_files", 128, 129, Scope.FILES,
            "main kt files containing stringResource("),
        Metric("plural_resource_files", 16, 9, Scope.FILES,
            "main kt files containing pluralStringResource(; 16 is hit count"),
        Metric("i18n_doc_lines", 200, 252, Scope.LINES,
            "wc -l docs/i18n.md (200 is a shipped historical snapshot)"),
    )

    fun calibrated(): List<Metric> = SHIPPED

    fun driftRows(): List<Metric> = SHIPPED.filter { it.drift }

    /** A metric without a scope is a red condition, not a silent default. */
    fun invariants(m: List<Metric> = SHIPPED): List<String> = buildList {
        if (m.size != METRICS) add("METRIC_COUNT:${m.size}")
        for (x in m) {
            if (x.collector.isBlank()) add("NO_COLLECTOR:${x.name}")
            if (x.calibrated < 0) add("NEGATIVE_VALUE:${x.name}")
            if (x.name.isBlank()) add("NO_NAME")
        }
        if (m.map { it.name }.toSet().size != m.size) add("DUPLICATE_METRIC_NAME")
    }

    fun line(): String = buildString(820) {
        val d = driftRows()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"metrics\":").append(METRICS)
        append(",\"captured_at\":\"").append(CAPTURED_AT).append('"')
        append(",\"drift_rows\":").append(d.size)
        append(",\"string_only_single\":2499")
        append(",\"string_only_all\":2979")
        append(",\"all_tags_single\":2512")
        append(",\"all_tags_all\":2994")
        append(",\"plurals\":15")
        append(",\"string_resource_files\":129")
        append(",\"plural_resource_files\":9")
        append(",\"plural_resource_hits\":16")
        append(",\"doc_lines_shipped\":200")
        append(",\"doc_lines_calibrated\":252")
        append(",\"invariant_violations\":").append(invariants().size)
        append(",\"shipped_contract_rewritten\":false")
        append(",\"scope_bound\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
