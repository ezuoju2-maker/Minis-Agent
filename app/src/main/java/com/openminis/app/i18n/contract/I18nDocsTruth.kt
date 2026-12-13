package com.openminis.app.i18n.contract

/**
 * Board 22 P2-2 shape: document-truth gate as a pure JVM decision.
 *
 * `docs/i18n.md` is 252 lines today while the shipped contract records
 * 200 as a historical snapshot; `evals/` had no i18n acceptance document
 * and CHANGELOG had no board-22 full-rewalk entry. Like
 * `DiagnosticsDocsTruth` / `ConfigDocsTruth`, `shipped()` keeps the
 * step-one snapshot and `readyModel()` expresses only an achievable state.
 * The shipped document is NOT rewritten by this object.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object I18nDocsTruth {

    const val TAG = "i18n-docs-truth"
    const val POLICY_VERSION = "board22-2"
    const val DOC_LINES_SHIPPED = 252
    const val DOC_LINES_AT_HEAD = 51
    const val DOC_LINES_BEFORE_BOARD22 = 96
    const val DOC_LINES_CONTRACT_SNAPSHOT = 200
    const val CAPABILITIES = 31
    const val PROVIDED = 23
    const val PARTIAL = 2
    const val ABSENT = 6
    const val REQUIRED_ARTIFACTS = 3
    const val DRIFT_ROWS = 7

    val REQUIRED: List<String> = listOf(
        "docs/research/i18n-2026-12-full-recheck.md",
        "evals/i18n-acceptance.md",
        "CHANGELOG.md:board22",
    )

    enum class Verdict { CONSISTENT, MISSING_ARTIFACT, DOC_LINE_DRIFT }

    data class Decision(
        val verdict: Verdict,
        val present: List<String>,
        val missing: List<String>,
        val docLines: Int,
        val capabilities: Int,
        val provided: Int,
        val driftRecorded: Boolean,
        val contractRewritten: Boolean,
    )

    fun evaluate(
        artifacts: Set<String> = emptySet(),
        docLines: Int = DOC_LINES_SHIPPED,
        changelogEntryPresent: Boolean = false,
        capabilities: Int = CAPABILITIES,
        provided: Int = PROVIDED,
    ): Decision {
        val present = REQUIRED.filter { it in artifacts ||
            (it == "CHANGELOG.md:board22" && changelogEntryPresent) }
        val missing = REQUIRED - present.toSet()
        val drift = capabilities != CAPABILITIES || provided != PROVIDED ||
            docLines != DOC_LINES_SHIPPED
        val verdict = when {
            missing.isNotEmpty() -> Verdict.MISSING_ARTIFACT
            drift -> Verdict.DOC_LINE_DRIFT
            else -> Verdict.CONSISTENT
        }
        return Decision(verdict, present, missing, docLines, capabilities,
            provided, drift || docLines != DOC_LINES_CONTRACT_SNAPSHOT, false)
    }

    /** Step-one truth: three artifacts absent, 252 doc lines measured. */
    fun shipped(): Decision = evaluate()

    fun readyModel(): Decision = evaluate(
        artifacts = REQUIRED.toSet(), changelogEntryPresent = true)

    fun line(d: Decision = shipped()): String = buildString(660) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"required_artifacts\":").append(REQUIRED_ARTIFACTS)
        append(",\"present\":").append(d.present.size)
        append(",\"missing\":").append(d.missing.size)
        append(",\"docs_truth_shipped_lines\":").append(d.docLines)
        append(",\"contract_line_snapshot\":").append(DOC_LINES_CONTRACT_SNAPSHOT)
        append(",\"capabilities\":").append(d.capabilities)
        append(",\"provided\":").append(d.provided)
        append(",\"line_drift_recorded\":").append(d.driftRecorded)
        append(",\"audit_drift_rows\":").append(DRIFT_ROWS)
        append(",\"contract_rewritten\":").append(d.contractRewritten)
        append(",\"shipped_contract_rewritten\":false")
        append(",\"observability_lock_untouched\":true")
        append(",\"config_lock_untouched\":true")
        append(",\"path_in_audit\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
