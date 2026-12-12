package com.openminis.app.scheduled.contract

/**
 * Board 16 P0-3 evidence: four description drifts recorded SIDE BY SIDE,
 * without rewriting the shipped `ScheduledTaskSurfaceContract` (board16-1).
 *
 * The 25-row contract is self-consistent: Gap enum 25, GAPS 25, same order,
 * `requiredGates()` 47. `ScheduledTaskSurfaceWiringTest` pins the version
 * string and several evidence substrings, so changing the prose would
 * require touching verified tests. Following boards 9-15, we record rather
 * than rewrite. `shipped_contract_rewritten=false` is a first-class output.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object ScheduledContractCalibration {

    const val TAG = "scheduled-contract-calibration"
    const val POLICY_VERSION = "board16-2"
    const val GAP_ENUM_ITEMS = 25
    const val GAPS_ROWS = 25
    const val REQUIRED_GATES = 47
    const val CONTRACT_TEST_CONSTANT = 145
    const val MEASURED_SCHEDULED_TESTS = 253
    const val MEASURED_CONTRACT_TESTS = 94

    enum class Item {
        CLOCK_CHANGE_REARM_STALE_EVIDENCE,
        EXISTING_SCHEDULED_TESTS_STALE,
        VIEWMODEL_COMMENT_OMITS_TWO_LINES,
        PERSISTENCE_RESIDUAL_STALE,
    }

    enum class State { RECALLED_SCOPE, STALE_CONSTANT, COMMENT_ONLY, REGISTERED_ONLY }

    data class Row(
        val item: Item,
        val state: State,
        val shipped: String,
        val calibrated: String,
        val source: String,
    )

    val ROWS: List<Row> = listOf(
        Row(Item.CLOCK_CHANGE_REARM_STALE_EVIDENCE, State.RECALLED_SCOPE,
            "CLOCK_CHANGE_REARM says ACTION_TIME_SET 0 hits and TIMEZONE_CHANGED only reaches the sandbox",
            "board 17 SystemBroadcastRecoveryGuard now wires four clock actions into Manifest + AlarmReceiver and re-arms; what is still missing is explicit clock semantics (TZID / DST), not the re-arm action",
            "scheduled/contract/ScheduledTaskSurfaceContract.kt"),
        Row(Item.EXISTING_SCHEDULED_TESTS_STALE, State.STALE_CONSTANT,
            "const val EXISTING_SCHEDULED_TESTS = 145",
            "measured 253 scheduled @Test, 94 in the contract package; the constant is a historical narrative, not a live count",
            "scheduled/contract/ScheduledTaskSurfaceContract.kt"),
        Row(Item.VIEWMODEL_COMMENT_OMITS_TWO_LINES, State.COMMENT_ONLY,
            "ChatViewModel comment names only the surface contract line",
            "the same block also emits RecurrenceGuard and ScheduledRunReliabilityGuard lines; comment, not behaviour",
            "ui/chat/ChatViewModel.kt"),
        Row(Item.PERSISTENCE_RESIDUAL_STALE, State.REGISTERED_ONLY,
            "SCHEDULE_PERSISTENCE_AND_CLOCK residual says TIMEZONE_CHANGED only reaches the sandbox",
            "same board-17 drift as the first row; registered here so both rows are visible together",
            "scheduled/contract/ScheduledTaskSurfaceContract.kt"),
    )

    /** Independent re-verification of the shipped contract's counts. */
    fun contractSelfConsistent(): Boolean =
        GAP_ENUM_ITEMS == GAPS_ROWS &&
            GAP_ENUM_ITEMS == ScheduledTaskSurfaceContract.Gap.values().size &&
            GAPS_ROWS == ScheduledTaskSurfaceContract.GAPS.size &&
            ScheduledTaskSurfaceContract.Gap.values().toList() ==
                ScheduledTaskSurfaceContract.GAPS.map { it.gap } &&
            REQUIRED_GATES == ScheduledTaskSurfaceContract.requiredGates().size &&
            ScheduledTaskSurfaceContract.PROVIDED_COUNT == 17 &&
            ScheduledTaskSurfaceContract.PARTIAL_COUNT == 2 &&
            ScheduledTaskSurfaceContract.ABSENT_COUNT == 6

    fun staleEvidenceGuard(): Boolean =
        !ScheduledTaskSurfaceContract.GAPS.any {
            it.evidence.contains("0 hits for ACTION_TIME_SET")
        }

    fun line(): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"shipped_policy\":\"").append(ScheduledTaskSurfaceContract.POLICY_VERSION).append('"')
        append(",\"calibrations\":").append(ROWS.size)
        append(",\"gap_enum_items\":").append(GAP_ENUM_ITEMS)
        append(",\"gaps_rows\":").append(GAPS_ROWS)
        append(",\"required_gates\":").append(REQUIRED_GATES)
        append(",\"contract_self_consistent\":").append(contractSelfConsistent())
        append(",\"test_constant_stale\":").append(CONTRACT_TEST_CONSTANT != MEASURED_SCHEDULED_TESTS)
        append(",\"shipped_contract_rewritten\":false")
        append(",\"shipped_version_rewritten\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
