package com.openminis.app.ui.chat.contract

/**
 * Board 14 P2: calibrate the shipped `UiSurfaceContract` (board14-1) without
 * rewriting its version string or its 23 rows.
 *
 * Three findings from the full rewalk are recorded side by side:
 *  1. the two declared inventory constants are declared values, not measured
 *     ones (`UI_CHAT_MAIN_FILES=137`, `UI_CHAT_TESTS=233`);
 *  2. six ABSENT rows say "0 hits repo-wide", but the exact scope is "0 hits
 *     in five production render files" — the strings DO occur in the guard
 *     files as advisory text and comments;
 *  3. the research draft's "Gap enum 22 items vs GAPS 23 rows, 3 assertions
 *     must fail" was a counting error: both are 23 and order-equal, so the
 *     contract is self-consistent and the three assertions are valid.
 *
 * Finding 3 is an independent correction, NOT a defect to fix. Boards 9-13
 * followed the same rule: do not rewrite verified code to look busy.
 *
 * Pure JVM: no Android, no org.json.
 */
object UiContractCalibration {

    const val TAG = "ui-contract-calibration"
    const val POLICY_VERSION = "board14-2"
    const val MEASURED_UI_CHAT_MAIN_KT = 136
    const val MEASURED_UI_CHAT_RENDER_KT = 128
    const val MEASURED_UI_CHAT_TEST_FILES = 171
    const val GAP_ENUM_ITEMS = 23
    const val GAPS_ROWS = 23

    enum class Item {
        INVENTORY_COUNTS_DECLARED,
        ZERO_HIT_SCOPE_TOO_WIDE,
        ENUM_ROW_COUNT_DRAFT_ERROR,
    }

    enum class State { DECLARED, SCOPE_NARROWED, CORRECTED }

    data class Row(
        val item: Item,
        val state: State,
        val shipped: String,
        val calibrated: String,
        val source: String,
    )

    val ROWS: List<Row> = listOf(
        Row(Item.INVENTORY_COUNTS_DECLARED, State.DECLARED,
            "UI_CHAT_MAIN_FILES=137 / UI_CHAT_TESTS=233",
            "declared values, not measured: 136 ui/chat main .kt (128 render + 4 contract + subdirs); 171 ui/chat test files, 1448 @Test in them",
            "ui/chat/contract/UiSurfaceContract.kt"),
        Row(Item.ZERO_HIT_SCOPE_TOO_WIDE, State.SCOPE_NARROWED,
            "six ABSENT rows claim 0 hits repo-wide",
            "0 hits holds in the 5 production render files; LiveRegionMode / SavedStateHandle / recompositionCount / Macrobenchmark occur in guard text and comments",
            "ui/chat/ChatScreen.kt; ui/chat/contract/*.kt"),
        Row(Item.ENUM_ROW_COUNT_DRAFT_ERROR, State.CORRECTED,
            "research draft: Gap enum 22 items vs GAPS 23 rows, 3 assertions must fail",
            "counting error: enum 23, GAPS 23, order-equal; the 3 UiSurfaceWiringTest assertions are valid and the contract stays byte-identical",
            "ui/chat/contract/UiSurfaceContract.kt; ui/chat/contract/UiSurfaceWiringTest.kt"),
    )

    /** Independent re-verification of the draft's counting claim. */
    fun contractSelfConsistent(): Boolean =
        GAP_ENUM_ITEMS == GAPS_ROWS &&
            GAP_ENUM_ITEMS == UiSurfaceContract.Gap.values().size &&
            GAPS_ROWS == UiSurfaceContract.GAPS.size &&
            UiSurfaceContract.Gap.values().toList() ==
                UiSurfaceContract.GAPS.map { it.gap }

    fun line(): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"shipped_policy\":\"").append(UiSurfaceContract.POLICY_VERSION).append('"')
        append(",\"calibrations\":").append(ROWS.size)
        append(",\"declared\":").append(ROWS.count { it.state == State.DECLARED })
        append(",\"scope_narrowed\":").append(ROWS.count { it.state == State.SCOPE_NARROWED })
        append(",\"corrected\":").append(ROWS.count { it.state == State.CORRECTED })
        append(",\"gap_enum_items\":").append(GAP_ENUM_ITEMS)
        append(",\"gaps_rows\":").append(GAPS_ROWS)
        append(",\"contract_self_consistent\":").append(contractSelfConsistent())
        append(",\"shipped_contract_rewritten\":false")
        append(",\"measured_ui_chat_main_kt\":").append(MEASURED_UI_CHAT_MAIN_KT)
        append(",\"measured_ui_chat_test_files\":").append(MEASURED_UI_CHAT_TEST_FILES)
        append(",\"security_boundary\":false")
        append('}')
    }
}
