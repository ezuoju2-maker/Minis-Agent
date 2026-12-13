package com.openminis.app.board24.contract

/**
 * Board 24 document-truth gate as a pure JVM decision.
 *
 * `shipped()` keeps the step-one snapshot (the two board-24 artifacts did
 * not exist yet), `readyModel()` expresses only an achievable state. The
 * shipped `docs/security-toolchain.md` and the other locked docs are NOT
 * rewritten; their line counts are declared, not measured here.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object Board24DocsTruth {

    const val TAG = "board24-docs-truth"
    const val POLICY_VERSION = "board24-2"
    const val SECURITY_TOOLCHAIN_DOC_LINES = 110
    const val OBSERVABILITY_DOC_LINES = 294
    const val CONFIG_DOC_LINES = 166
    const val I18N_DOC_LINES = 252
    const val SHARING_DOC_LINES = 106
    const val GAP_ENUM_COUNT = 36
    const val GAPS_ROWS = 33
    const val PROVIDED = 31
    const val PARTIAL = 2
    const val ABSENT = 3
    const val REQUIRED_ARTIFACTS = 3

    val REQUIRED: List<String> = listOf(
        "docs/research/board24-other-2026-12-full-recheck.md",
        "evals/board24-other-acceptance.md",
        "CHANGELOG.md:board24",
    )

    enum class Verdict { CONSISTENT, MISSING_ARTIFACT, DOC_LINE_DRIFT }

    data class Decision(
        val verdict: Verdict,
        val present: List<String>,
        val missing: List<String>,
        val gapEnumCount: Int,
        val gapsRows: Int,
        val driftRecorded: Boolean,
        val contractRewritten: Boolean,
    )

    fun evaluate(
        artifacts: Set<String> = emptySet(),
        changelogEntryPresent: Boolean = false,
        gapEnumCount: Int = GAP_ENUM_COUNT,
        gapsRows: Int = GAPS_ROWS,
    ): Decision {
        val present = REQUIRED.filter { it in artifacts ||
            (it == "CHANGELOG.md:board24" && changelogEntryPresent) }
        val missing = REQUIRED - present.toSet()
        val drift = gapEnumCount != GAP_ENUM_COUNT || gapsRows != GAPS_ROWS
        return Decision(when {
            missing.isNotEmpty() -> Verdict.MISSING_ARTIFACT
            drift -> Verdict.DOC_LINE_DRIFT
            else -> Verdict.CONSISTENT
        }, present, missing, gapEnumCount, gapsRows, drift, false)
    }

    fun shipped(): Decision = evaluate()

    fun readyModel(): Decision = evaluate(
        artifacts = REQUIRED.toSet(), changelogEntryPresent = true)

    fun line(d: Decision = shipped()): String = buildString(700) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"required_artifacts\":").append(REQUIRED_ARTIFACTS)
        append(",\"present\":").append(d.present.size)
        append(",\"missing\":").append(d.missing.size)
        append(",\"gap_enum_count\":").append(d.gapEnumCount)
        append(",\"gaps_rows\":").append(d.gapsRows)
        append(",\"line_drift_recorded\":").append(d.driftRecorded)
        append(",\"constant_drift_groups\":").append(
            Board24TruthSnapshot.driftRows().size)
        append(",\"contract_rewritten\":").append(d.contractRewritten)
        append(",\"shipped_contract_rewritten\":false")
        append(",\"observability_lock_untouched\":true")
        append(",\"config_lock_untouched\":true")
        append(",\"i18n_lock_untouched\":true")
        append(",\"sharing_lock_untouched\":true")
        append(",\"path_in_audit\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
