package com.openminis.app.board24.contract

/**
 * Board 24 constant truth: every audited number carries scope, collector,
 * the shipped/step-one value and the measured value.
 *
 * The shipped `SecuritySurfaceContract` (board24-1), `ShareAuditBridge`
 * and all docs-truth `shipped()` snapshots stay untouched (boards 17-23
 * convention: record side by side, do not rewrite shipped contracts).
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object Board24TruthSnapshot {

    const val TAG = "board24-truth-snapshot"
    const val POLICY_VERSION = "board24-2"
    const val METRICS = 14
    const val CAPTURED_AT = "2026-12-13"

    enum class Scope { CONTRACT, FILES, LINES, SITES, TESTS, GATES }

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
        Metric("main_kt_files", 1192, 1192, Scope.FILES,
            "count app/src/main/java/**/*.kt"),
        Metric("main_kt_lines", 291843, 291845, Scope.LINES,
            "sum splitlines over main kt; report used an off-by-two split"),
        Metric("top_level_packages", 44, 44, Scope.FILES,
            "count immediate directories under main java package"),
        Metric("package_units", 47, 47, Scope.FILES,
            "44 dirs + 3 root kt files"),
        Metric("covered_units", 34, 34, Scope.FILES,
            "contract triple + Board NN test + acceptance doc"),
        Metric("added_units", 7, 7, Scope.FILES,
            "24-A..24-G verdict"),
        Metric("new_proposals", 4, 4, Scope.FILES,
            "24-H..24-K proposal"),
        Metric("true_orphans", 0, 0, Scope.FILES,
            "zero references outside self and no manifest declaration"),
        Metric("security_gaps", 33, 33, Scope.CONTRACT,
            "enum body split + GapFact( split + global regex"),
        Metric("security_gates", 55, 55, Scope.GATES,
            "requiredGates() quoted tokens deduped"),
        Metric("security_tools", 48, 48, Scope.CONTRACT,
            "ON_DEVICE 25 + SANDBOX 15 + EXTERNAL 8"),
        Metric("security_domains", 16, 16, Scope.CONTRACT,
            "Domain enum values"),
        Metric("eval_acceptance_docs", 24, 24, Scope.FILES,
            "count evals/*-acceptance.md"),
        Metric("board24_loop_lines_shipped", 9, 9, Scope.SITES,
            "AppLogger.info in ChatViewModel board 24 segment"),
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
        append(",\"main_kt_files\":1192")
        append(",\"main_kt_lines\":\"291843/291845\"")
        append(",\"package_units\":47")
        append(",\"security_contract\":\"33/55/48/16\"")
        append(",\"true_orphans\":0")
        append(",\"shipped_contract_rewritten\":false")
        append(",\"invariant_violations\":").append(invariants().size)
        append(",\"scope_bound\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
