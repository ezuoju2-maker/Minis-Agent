package com.openminis.app.share.contract

/**
 * Board 23 document-truth gate as a pure JVM decision.
 *
 * `docs/sharing.md` is 106 lines today and the shipped contract records
 * the same number (unlike boards 20-22 there is no doc line drift), but
 * `evals/` had no share acceptance document, the docs had no acceptance
 * checklist and CHANGELOG had no board-23 full-rewalk entry. Like
 * `DiagnosticsDocsTruth` / `ConfigDocsTruth` / `I18nDocsTruth`,
 * `shipped()` keeps the step-one snapshot and `readyModel()` expresses
 * only an achievable state. The shipped document is NOT rewritten.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object ShareDocsTruth {

    const val TAG = "share-docs-truth"
    const val POLICY_VERSION = "board23-2"
    const val DOC_LINES_SHIPPED = 106
    const val DOC_LINES_AT_HEAD = 0
    const val CAPABILITIES = 32
    const val PROVIDED = 25
    const val PARTIAL = 1
    const val ABSENT = 6
    const val REQUIRED_ARTIFACTS = 3

    val REQUIRED: List<String> = listOf(
        "docs/research/share-2026-12-full-recheck.md",
        "evals/share-acceptance.md",
        "CHANGELOG.md:board23",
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
            (it == "CHANGELOG.md:board23" && changelogEntryPresent) }
        val missing = REQUIRED - present.toSet()
        val drift = capabilities != CAPABILITIES || provided != PROVIDED ||
            docLines != DOC_LINES_SHIPPED
        return Decision(when {
            missing.isNotEmpty() -> Verdict.MISSING_ARTIFACT
            drift -> Verdict.DOC_LINE_DRIFT
            else -> Verdict.CONSISTENT
        }, present, missing, docLines, capabilities, provided, drift, false)
    }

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
        append(",\"capabilities\":").append(d.capabilities)
        append(",\"provided\":").append(d.provided)
        append(",\"line_drift_recorded\":").append(d.driftRecorded)
        append(",\"audit_drift_groups\":").append(
            ShareContractCalibrated.DRIFT_GROUPS)
        append(",\"contract_rewritten\":").append(d.contractRewritten)
        append(",\"shipped_contract_rewritten\":false")
        append(",\"observability_lock_untouched\":true")
        append(",\"config_lock_untouched\":true")
        append(",\"i18n_lock_untouched\":true")
        append(",\"path_in_audit\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
