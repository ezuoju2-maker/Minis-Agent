package com.openminis.app.share.contract

/**
 * Board 23 P1-3: measured constants kept side by side with the shipped
 * ones, with no shipped contract rewrite.
 *
 * Six groups of drift were found during the inventory step. This object
 * makes them explicit and machine-checkable; the shipped `board23-1`
 * contract still holds its original numbers.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object ShareContractCalibrated {

    const val TAG = "share-contract-calibrated"
    const val POLICY_VERSION = "board23-2"
    const val CLIPDATA_NEWPLAINTEXT_HITS = 21
    const val CLIPDATA_NEWPLAINTEXT_FILES = 17
    const val SHARE_MAIN_FILES = 8
    const val CONTRACT_FILES = 4
    const val UI_SHARE_FILES = 10
    const val MODULE_TOTAL = 22
    const val LOGMANAGEMENT_CLIPDATA_LINE = 504
    const val DRIFT_GROUPS = 6
    const val PROVIDED_TEST_NAME_STALE = true

    data class Row(val key: String, val shipped: String, val calibrated: String)

    val ROWS: List<Row> = listOf(
        Row("clipdata_newplaintext_hits", "20", "21"),
        Row("clipdata_newplaintext_files", "16", "17"),
        Row("chat_share_ui_files", "11", "10"),
        Row("share_module_files", "19", "22"),
        Row("logmanagement_clipdata_line", "502", "504"),
        Row("provided_test_name", "twenty four", "twenty five"),
    )

    fun invariants(r: List<Row> = ROWS): List<String> = buildList {
        if (r.size != DRIFT_GROUPS) add("DRIFT_GROUP_COUNT:" + r.size)
        for ((i, x) in r.withIndex()) {
            if (x.key.isBlank()) add("NO_KEY:" + i)
            if (x.shipped == x.calibrated) add("NO_DRIFT_RECORDED:" + i)
        }
        if (r.map { it.key }.toSet().size != r.size) add("DUPLICATE_KEY")
    }

    fun line(): String = buildString(620) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"drift_groups\":").append(DRIFT_GROUPS)
        append(",\"clipdata_hits\":").append(CLIPDATA_NEWPLAINTEXT_HITS)
        append(",\"clipdata_files\":").append(CLIPDATA_NEWPLAINTEXT_FILES)
        append(",\"share_main_files\":").append(SHARE_MAIN_FILES)
        append(",\"contract_files\":").append(CONTRACT_FILES)
        append(",\"ui_share_files\":").append(UI_SHARE_FILES)
        append(",\"module_total\":").append(MODULE_TOTAL)
        append(",\"logmanagement_line\":").append(LOGMANAGEMENT_CLIPDATA_LINE)
        append(",\"provided_test_name_stale\":").append(PROVIDED_TEST_NAME_STALE)
        append(",\"invariant_violations\":").append(invariants().size)
        append(",\"shipped_contract_rewritten\":false")
        append(",\"test_name_renamed\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
