package com.openminis.app.share.contract

/**
 * Board 23 P1-3: every audited constant carries scope, collector and a
 * step-one snapshot next to the step-two measured value.
 *
 * The shipped `ShareSurfaceContract` (board23-1), `ShareClipboardPolicy`,
 * `SharePathPolicy` and `ShareIngressPolicy` keep their numbers untouched
 * (boards 17-22 convention: record side by side, do not rewrite shipped
 * contracts). Six groups of constants drift because their scope was never
 * declared or because the tree grew.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object ShareTruthSnapshot {

    const val TAG = "share-truth-snapshot"
    const val POLICY_VERSION = "board23-2"
    const val METRICS = 13
    const val CAPTURED_AT = "2026-12-13"

    enum class Scope { CONTRACT, SOURCE_HITS, FILES, LINES, SITES, TESTS }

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
        Metric("clipdata_newplaintext_hits", 20, 21, Scope.SOURCE_HITS,
            "grep ClipData.newPlainText over main kt"),
        Metric("clipdata_newplaintext_files", 16, 17, Scope.FILES,
            "count distinct main kt files containing ClipData.newPlainText"),
        Metric("share_main_files", 8, 8, Scope.FILES,
            "count app/src/main/java/.../share/*.kt excluding contract"),
        Metric("contract_files", 4, 4, Scope.FILES,
            "count share/contract/*.kt"),
        Metric("chat_share_ui_files", 11, 10, Scope.FILES,
            "count ui/chat/share/*.kt"),
        Metric("share_module_files", 19, 22, Scope.FILES,
            "share/*.kt + share/contract/*.kt + ui/chat/share/*.kt"),
        Metric("sharing_doc_lines", 106, 106, Scope.LINES,
            "wc -l docs/sharing.md"),
        Metric("chooser_stream_sites", 13, 13, Scope.SITES,
            "verify_share_clipdata.py file-level chooser set"),
        Metric("logmanagement_clipdata_line", 502, 504, Scope.LINES,
            "grep -n clipData in LogManagementScreen.kt"),
        Metric("gap_enum_count", 32, 32, Scope.CONTRACT,
            "enum body split on comma + GapFact( split + global regex"),
        Metric("gaps_rows", 32, 32, Scope.CONTRACT,
            "GapFact( split of val GAPS body"),
        Metric("required_gates", 54, 54, Scope.CONTRACT,
            "quoted literals in requiredGates()"),
        Metric("test_source_count", 0, 141, Scope.TESTS,
            "count @Test in share/contract test files"),
    )

    fun calibrated(): List<Metric> = SHIPPED

    fun driftRows(): List<Metric> = SHIPPED.filter { it.drift }

    fun invariants(m: List<Metric> = SHIPPED): List<String> = buildList {
        if (m.size != METRICS) add("METRIC_COUNT:" + m.size)
        for (x in m) {
            if (x.collector.isBlank()) add("NO_COLLECTOR:" + x.name)
            if (x.calibrated < 0) add("NEGATIVE_VALUE:" + x.name)
            if (x.name.isBlank()) add("NO_NAME")
        }
        if (m.map { it.name }.toSet().size != m.size) add("DUPLICATE_METRIC_NAME")
    }

    fun line(): String = buildString(820) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"metrics\":").append(METRICS)
        append(",\"captured_at\":\"").append(CAPTURED_AT).append('"')
        append(",\"drift_rows\":").append(driftRows().size)
        append(",\"clipdata_hits\":\"20/21\"")
        append(",\"clipdata_files\":\"16/17\"")
        append(",\"module_files\":\"19/22\"")
        append(",\"ui_share_files\":\"11/10\"")
        append(",\"sharing_doc_lines\":106")
        append(",\"chooser_sites\":13")
        append(",\"contract\":\"32/32/54\"")
        append(",\"shipped_contract_rewritten\":false")
        append(",\"invariant_violations\":").append(invariants().size)
        append(",\"scope_bound\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
