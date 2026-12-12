package com.openminis.app.service.contract

/**
 * Board 17 P0-3 evidence: description drifts recorded SIDE BY SIDE.
 *
 * The shipped 26-row `ForegroundServiceSurfaceContract` (board17-1) is
 * self-consistent, and `ForegroundServiceSurfaceWiringTest` pins its version
 * string and several evidence substrings. Following boards 9-16 we record
 * rather than rewrite: `shipped_contract_rewritten=false`.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object ServiceContractCalibration {

    const val TAG = "service-contract-calibration"
    const val POLICY_VERSION = "board17-2"
    const val GAP_ENUM_ITEMS = 26
    const val GAPS_ROWS = 26
    const val REQUIRED_GATES = 48
    const val SHIPPED_CONSTANT = 342
    const val ADOPTED_SCOPE_TESTS = 308
    const val SERVICE_ONLY_TESTS = 290
    const val DRIFT_DELTA = SHIPPED_CONSTANT - ADOPTED_SCOPE_TESTS

    enum class Item {
        EXISTING_SERVICE_TESTS_STALE,
        NOTIFICATION_STATE_EVIDENCE_REPEATS_342,
        DOCS_TEST_FILE_COUNT_STALE,
        FGS_LIFECYCLE_STOP_OMITS_DURABLE_GAP,
    }

    enum class State { STALE_CONSTANT, REPEATED_STALE_CONSTANT, DOC_DRIFT, RESIDUAL_OMISSION }

    data class Row(
        val item: Item,
        val state: State,
        val shipped: String,
        val calibrated: String,
        val source: String,
    )

    val ROWS: List<Row> = listOf(
        Row(Item.EXISTING_SERVICE_TESTS_STALE, State.STALE_CONSTANT,
            "const val EXISTING_SERVICE_TESTS = 342",
            "measured 290 @Test in the service package (26 files), 308 for service+notification (29 files), 337 including userask+config; the adopted scope is 308, delta 34",
            "service/contract/ForegroundServiceSurfaceContract.kt"),
        Row(Item.NOTIFICATION_STATE_EVIDENCE_REPEATS_342, State.REPEATED_STALE_CONSTANT,
            "NOTIFICATION_CAPABILITY_STATE evidence says '8 notifiers, 342 existing @Test methods'",
            "the same 342 literal is repeated inside the GAPS prose; the calibration row makes both occurrences visible",
            "service/contract/ForegroundServiceSurfaceContract.kt"),
        Row(Item.DOCS_TEST_FILE_COUNT_STALE, State.DOC_DRIFT,
            "docs/architecture.md and docs/permissions.md describe '342 existing @Test / 37 test files'",
            "the offline inventory reproduces 29 files for service+notification; the 37-file number has no reproducible scope",
            "docs/architecture.md, docs/permissions.md"),
        Row(Item.FGS_LIFECYCLE_STOP_OMITS_DURABLE_GAP, State.RESIDUAL_OMISSION,
            "FGS_LIFECYCLE_STOP evidence lists STOP_FOREGROUND_REMOVE and stopSelfResult",
            "it omits that the 8s handoff has no durable execution body (androidx.work / Expedited / setForeground are 0 hits in app/src/main); the ABSENT WORKMANAGER_EXPEDITED_ALTERNATIVE row already carries the gap",
            "service/contract/ForegroundServiceSurfaceContract.kt"),
    )

    /** Independent re-verification of the shipped contract's counts. */
    fun contractSelfConsistent(): Boolean =
        GAP_ENUM_ITEMS == GAPS_ROWS &&
            GAP_ENUM_ITEMS == ForegroundServiceSurfaceContract.Gap.values().size &&
            GAPS_ROWS == ForegroundServiceSurfaceContract.GAPS.size &&
            ForegroundServiceSurfaceContract.Gap.values().toList() ==
                ForegroundServiceSurfaceContract.GAPS.map { it.gap } &&
            REQUIRED_GATES == ForegroundServiceSurfaceContract.requiredGates().size &&
            ForegroundServiceSurfaceContract.PROVIDED_COUNT == 18 &&
            ForegroundServiceSurfaceContract.PARTIAL_COUNT == 2 &&
            ForegroundServiceSurfaceContract.ABSENT_COUNT == 6 &&
            ForegroundServiceSurfaceContract.counts() == Triple(18, 2, 6)

    /** False until the prose and the constant are actually fixed. */
    fun staleConstantGuard(): Boolean =
        !ForegroundServiceSurfaceContract.GAPS.any {
            it.evidence.contains("342 existing @Test")
        } && ForegroundServiceSurfaceContract.EXISTING_SERVICE_TESTS == ADOPTED_SCOPE_TESTS

    fun line(): String = buildString(460) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"shipped_policy\":\"").append(
            ForegroundServiceSurfaceContract.POLICY_VERSION).append('"')
        append(",\"calibrations\":").append(ROWS.size)
        append(",\"gap_enum_items\":").append(GAP_ENUM_ITEMS)
        append(",\"gaps_rows\":").append(GAPS_ROWS)
        append(",\"required_gates\":").append(REQUIRED_GATES)
        append(",\"contract_self_consistent\":").append(contractSelfConsistent())
        append(",\"test_constant_stale\":").append(
            ForegroundServiceSurfaceContract.EXISTING_SERVICE_TESTS != ADOPTED_SCOPE_TESTS)
        append(",\"drift_delta\":").append(DRIFT_DELTA)
        append(",\"stale_constant_guard\":").append(staleConstantGuard())
        append(",\"shipped_contract_rewritten\":false")
        append(",\"shipped_version_rewritten\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
