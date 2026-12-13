package com.openminis.app.diagnostics.contract

/**
 * Board 20 P0: document-truth gate as a pure JVM decision.
 *
 * The research step found three missing artifacts (research note, acceptance
 * doc, CHANGELOG board-20 entry) and a two-baseline line-count drift in
 * `docs/observability.md`. This object models the gate over INJECTED facts;
 * it does not read the filesystem or rewrite any shipped constant.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object DiagnosticsDocsTruth {

    const val TAG = "diagnostics-docs-truth"
    const val POLICY_VERSION = "board20-2"
    const val DOC_LINES_AT_HEAD = 181
    const val DOC_LINES_LOCAL = 229
    const val DRIFT_ROWS = 3
    const val REQUIRED_ARTIFACTS = 3

    val REQUIRED: List<String> = listOf(
        "docs/research/diagnostics-observability-2026-12-full-recheck.md",
        "evals/observability-acceptance.md",
        "CHANGELOG.md:board20",
    )

    enum class Verdict { CONSISTENT, MISSING_ARTIFACT, DOC_LINE_DRIFT, UNKNOWN }

    data class Decision(
        val verdict: Verdict,
        val present: List<String>,
        val missing: List<String>,
        val docLinesAtHead: Int,
        val docLinesLocal: Int,
        val driftRecorded: Boolean,
        val contractRewritten: Boolean,
    )

    fun evaluate(
        artifacts: Set<String> = emptySet(),
        docLinesAtHead: Int = DOC_LINES_AT_HEAD,
        docLinesLocal: Int = DOC_LINES_LOCAL,
        changelogEntryPresent: Boolean = false,
    ): Decision {
        val present = REQUIRED.filter { it in artifacts ||
            (it == "CHANGELOG.md:board20" && changelogEntryPresent) }
        val missing = REQUIRED - present.toSet()
        val drift = docLinesAtHead != docLinesLocal
        val verdict = when {
            missing.isNotEmpty() -> Verdict.MISSING_ARTIFACT
            drift -> Verdict.DOC_LINE_DRIFT
            else -> Verdict.CONSISTENT
        }
        return Decision(verdict, present, missing, docLinesAtHead,
            docLinesLocal, drift, false)
    }

    /** Step-one truth: three artifacts absent, two-baseline drift recorded. */
    fun shipped(): Decision = evaluate()

    fun readyModel(): Decision = evaluate(
        artifacts = REQUIRED.toSet(), changelogEntryPresent = true)

    fun line(d: Decision = shipped()): String = buildString(620) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"required_artifacts\":").append(REQUIRED_ARTIFACTS)
        append(",\"present\":").append(d.present.size)
        append(",\"missing\":").append(d.missing.size)
        append(",\"doc_lines_at_head\":").append(d.docLinesAtHead)
        append(",\"doc_lines_local\":").append(d.docLinesLocal)
        append(",\"line_drift_recorded\":").append(d.driftRecorded)
        append(",\"audit_drift_rows\":").append(DRIFT_ROWS)
        append(",\"contract_rewritten\":").append(d.contractRewritten)
        append(",\"shipped_contract_rewritten\":false")
        append(",\"path_in_audit\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
