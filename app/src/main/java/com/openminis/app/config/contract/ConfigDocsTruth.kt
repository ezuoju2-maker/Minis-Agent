package com.openminis.app.config.contract

/**
 * Board 21 P3: document-truth gate as a pure JVM decision.
 *
 * `docs/config.md` is 166 lines and locked by
 * `ConfigurationSurfaceWiringTest`; `evals/` had no config acceptance and
 * CHANGELOG had no board-21 entry. This models the gate over INJECTED facts;
 * the shipped snapshot stays as the research-step truth and the ready model
 * expresses the achievable state, exactly like `DiagnosticsDocsTruth`.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object ConfigDocsTruth {

    const val TAG = "config-docs-truth"
    const val POLICY_VERSION = "board21-2"
    const val DOC_LINES_SHIPPED = 166
    const val CAPABILITIES = 30
    const val PROVIDED = 22
    const val PARTIAL = 2
    const val ABSENT = 6
    const val REQUIRED_ARTIFACTS = 3
    const val DRIFT_ROWS = 1

    val REQUIRED: List<String> = listOf(
        "docs/research/config-system-2026-12-full-recheck.md",
        "evals/config-acceptance.md",
        "CHANGELOG.md:board21",
    )

    enum class Verdict { CONSISTENT, MISSING_ARTIFACT, DOC_LINE_DRIFT, UNKNOWN }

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
            (it == "CHANGELOG.md:board21" && changelogEntryPresent) }
        val missing = REQUIRED - present.toSet()
        val drift = capabilities != CAPABILITIES || provided != PROVIDED
        val verdict = when {
            missing.isNotEmpty() -> Verdict.MISSING_ARTIFACT
            drift -> Verdict.DOC_LINE_DRIFT
            docLines != DOC_LINES_SHIPPED -> Verdict.DOC_LINE_DRIFT
            else -> Verdict.CONSISTENT
        }
        return Decision(verdict, present, missing, docLines, capabilities,
            provided, drift || docLines != DOC_LINES_SHIPPED, false)
    }

    /** Step-one truth: three artifacts absent, doc lines consistent. */
    fun shipped(): Decision = evaluate()

    fun readyModel(): Decision = evaluate(
        artifacts = REQUIRED.toSet(), changelogEntryPresent = true)

    fun line(d: Decision = shipped()): String = buildString(640) {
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
        append(",\"audit_drift_rows\":").append(DRIFT_ROWS)
        append(",\"contract_rewritten\":").append(d.contractRewritten)
        append(",\"shipped_contract_rewritten\":false")
        append(",\"observability_lock_untouched\":true")
        append(",\"path_in_audit\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
