package com.openminis.app.i18n.contract

/**
 * Board 15 P3-1 evidence: four textual calibrations recorded SIDE BY SIDE,
 * without rewriting the shipped `LanguageSurfaceContract` (board15-1).
 *
 * The 24-row contract is self-consistent: Gap enum 24, GAPS 24, same order,
 * `requiredGates()` 46. Its `LanguageSurfaceWiringTest` pins `contains("0 hits")`
 * and the version string, so changing the prose would require touching a
 * verified test. Following boards 9-14, we record rather than rewrite.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object LanguageContractCalibration {

    const val TAG = "language-contract-calibration"
    const val POLICY_VERSION = "board15-2"
    const val GAP_ENUM_ITEMS = 24
    const val GAPS_ROWS = 24
    const val REQUIRED_GATES = 46
    const val MEASURED_TITLE_DIRECTIVE_LINE = 12847
    const val CONTRACT_CLAIMED_TITLE_LINE = 11345

    enum class Item {
        ZERO_HIT_SCOPE_TOO_WIDE,
        BIDI_VERDICT_COMMENT_AHEAD_OF_SOURCE,
        TITLE_DIRECTIVE_LINE_NUMBER_DRIFT,
        HISTORICAL_BOARD_COUNTS,
    }

    enum class State { SCOPE_NARROWED, DECLARED, SYMBOL_NOT_LINE, REGISTERED_ONLY }

    data class Row(
        val item: Item,
        val state: State,
        val shipped: String,
        val calibrated: String,
        val source: String,
    )

    val ROWS: List<Row> = listOf(
        Row(Item.ZERO_HIT_SCOPE_TOO_WIDE, State.SCOPE_NARROWED,
            "six ABSENT rows say 0 hits repo-wide",
            "accurate scope is 0 hits in non-contract production code (composable / span / speech / agent packages); the words occur in i18n/contract/*.kt and tests as explanatory text",
            "i18n/contract/LanguageSurfaceContract.kt"),
        Row(Item.BIDI_VERDICT_COMMENT_AHEAD_OF_SOURCE, State.DECLARED,
            "ChatViewModel comment: script / bidi verdicts come from TtsLocaleResolver and LocaleWrap on the render path",
            "TtsLocaleResolver holds via TextToSpeechManager on the speak path; the only line-wise bidi evidence is BidiLanguageGuard's pure-JVM verdict, not a render-time measurement",
            "ui/chat/ChatViewModel.kt; i18n/contract/BidiLanguageGuard.kt"),
        Row(Item.TITLE_DIRECTIVE_LINE_NUMBER_DRIFT, State.SYMBOL_NOT_LINE,
            "TITLE_LANGUAGE_DIRECTIVE row cites ChatViewModel.kt:11345",
            "append(titleLanguageDirective()) is at line 12847 (plus SessionTitleRegenerator.kt:51); prefer symbol names over line numbers",
            "i18n/contract/LanguageSurfaceContract.kt; ui/chat/ChatViewModel.kt"),
        Row(Item.HISTORICAL_BOARD_COUNTS, State.REGISTERED_ONLY,
            "header says boards 08..14 declared 17/18/19/20/21/22/23 capabilities",
            "board 13's measured auxiliary rate was 22 rows / 15 PROVIDED; historical narrative only, does not affect this board's counts",
            "i18n/contract/LanguageSurfaceContract.kt"),
    )

    /** Independent re-verification of the shipped contract's counts. */
    fun contractSelfConsistent(): Boolean =
        GAP_ENUM_ITEMS == GAPS_ROWS &&
            GAP_ENUM_ITEMS == LanguageSurfaceContract.Gap.values().size &&
            GAPS_ROWS == LanguageSurfaceContract.GAPS.size &&
            LanguageSurfaceContract.Gap.values().toList() ==
                LanguageSurfaceContract.GAPS.map { it.gap } &&
            REQUIRED_GATES == LanguageSurfaceContract.requiredGates().size

    fun line(): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"shipped_policy\":\"").append(LanguageSurfaceContract.POLICY_VERSION).append('"')
        append(",\"calibrations\":").append(ROWS.size)
        append(",\"gap_enum_items\":").append(GAP_ENUM_ITEMS)
        append(",\"gaps_rows\":").append(GAPS_ROWS)
        append(",\"required_gates\":").append(REQUIRED_GATES)
        append(",\"contract_self_consistent\":").append(contractSelfConsistent())
        append(",\"shipped_contract_rewritten\":false")
        append(",\"shipped_version_rewritten\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
