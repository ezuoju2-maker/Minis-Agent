package com.openminis.app.backup.contract

/**
 * Board 18 P0/P3 evidence: description drifts recorded SIDE BY SIDE.
 *
 * The shipped 27-row `BackupSurfaceContract` (board18-1) is self-consistent,
 * and `BackupSurfaceWiringTest` pins its version string and several evidence
 * substrings. Following boards 9-17 we record rather than rewrite:
 * `shipped_contract_rewritten=false`.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object BackupContractCalibration {

    const val TAG = "backup-contract-calibration"
    const val POLICY_VERSION = "board18-2"
    const val GAP_ENUM_ITEMS = 27
    const val GAPS_ROWS = 27
    const val REQUIRED_GATES = 49
    const val SHIPPED_PRODUCTION_FILES = 48
    const val MEASURED_PRODUCTION_FILES = 30
    const val SHIPPED_TESTS = 544
    const val MEASURED_BACKUP_PACKAGE_TESTS = 559
    const val MEASURED_BACKUP_PACKAGE_FILES = 60
    const val SHIPPED_TEST_FILES = 70
    const val ROOM_MIGRATIONS = 16
    const val ROOM_DOWNGRADE_MIGRATIONS = 3
    const val RULE_EXCLUDES = 21
    const val DRIFT_DELTA = SHIPPED_PRODUCTION_FILES - MEASURED_PRODUCTION_FILES

    enum class Item {
        PRODUCTION_FILE_COUNT_DRIFT,
        TEST_COUNT_AND_FILE_COUNT_DRIFT,
        ROOM_MIGRATION_CHAIN_DESCRIPTION,
        PRODUCER_REOPEN_GAP_STILL_OPEN,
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
        Row(Item.PRODUCTION_FILE_COUNT_DRIFT, State.STALE_CONSTANT,
            "const val BACKUP_PRODUCTION_FILES = 48",
            "measured 30 backup production kt files (wide scope 45); delta 18; pinned by BackupSurfaceWiringTest",
            "backup/contract/BackupSurfaceContract.kt"),
        Row(Item.TEST_COUNT_AND_FILE_COUNT_DRIFT, State.REPEATED_STALE_CONSTANT,
            "EXISTING_BACKUP_TESTS = 544 / EXISTING_BACKUP_TEST_FILES = 70",
            "measured backup package 559 @Test in 60 files; +db 566@62; +share 728@78; neither 544 nor 70 reproducible",
            "backup/contract/BackupSurfaceContract.kt"),
        Row(Item.ROOM_MIGRATION_CHAIN_DESCRIPTION, State.DOC_DRIFT,
            "evidence describes MIGRATION_1_2..MIGRATION_13_14",
            "AppDatabase actually has 16 migrations including 3 downgrades; the description omits them",
            "data/session/AppDatabase.kt, backup/contract/BackupSurfaceContract.kt"),
        Row(Item.PRODUCER_REOPEN_GAP_STILL_OPEN, State.RESIDUAL_OMISSION,
            "BackupRestoreConsistencyGuard.MISSING_PRODUCER_VERIFY = \"verify-by-reopen\"",
            "no producer reopen implementation in app/src/main; only consumer verifyIntegrity(manifest) compensates; Gap.PRODUCER_REOPEN_VERIFY stays open",
            "backup/contract/BackupRestoreConsistencyGuard.kt"),
    )

    /** Independent re-verification of the shipped contract's counts. */
    fun contractSelfConsistent(): Boolean =
        GAP_ENUM_ITEMS == GAPS_ROWS &&
            GAP_ENUM_ITEMS == BackupSurfaceContract.Gap.values().size &&
            GAPS_ROWS == BackupSurfaceContract.GAPS.size &&
            BackupSurfaceContract.Gap.values().toList() ==
                BackupSurfaceContract.GAPS.map { it.gap } &&
            REQUIRED_GATES == BackupSurfaceContract.requiredGates().size &&
            BackupSurfaceContract.PROVIDED_COUNT == 19 &&
            BackupSurfaceContract.PARTIAL_COUNT == 2 &&
            BackupSurfaceContract.ABSENT_COUNT == 6 &&
            BackupSurfaceContract.counts() == Triple(19, 2, 6)

    /** allowBackup must stay explicitly false with both rule files mounted. */
    fun allowBackupRegressionVerdict(
        declaredAllowBackup: Boolean?,
        fullBackupContentMounted: Boolean,
        dataExtractionRulesMounted: Boolean,
        cloudExcludes: Int,
        deviceTransferExcludes: Int,
    ): Boolean = declaredAllowBackup == false && fullBackupContentMounted &&
        dataExtractionRulesMounted &&
        cloudExcludes == RULE_EXCLUDES && deviceTransferExcludes == RULE_EXCLUDES &&
        cloudExcludes == deviceTransferExcludes

    /** False until the prose and the constants are actually fixed. */
    fun staleConstantGuard(): Boolean =
        BackupSurfaceContract.BACKUP_PRODUCTION_FILES == MEASURED_PRODUCTION_FILES &&
            BackupSurfaceContract.EXISTING_BACKUP_TESTS == MEASURED_BACKUP_PACKAGE_TESTS

    fun line(): String = buildString(620) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"shipped_policy\":\"").append(
            BackupSurfaceContract.POLICY_VERSION).append('"')
        append(",\"calibrations\":").append(ROWS.size)
        append(",\"gap_enum_items\":").append(GAP_ENUM_ITEMS)
        append(",\"gaps_rows\":").append(GAPS_ROWS)
        append(",\"required_gates\":").append(REQUIRED_GATES)
        append(",\"contract_self_consistent\":").append(contractSelfConsistent())
        append(",\"production_file_drift\":").append(DRIFT_DELTA)
        append(",\"test_count_drift\":").append(
            MEASURED_BACKUP_PACKAGE_TESTS - SHIPPED_TESTS)
        append(",\"room_migrations_measured\":").append(ROOM_MIGRATIONS)
        append(",\"rule_excludes\":").append(RULE_EXCLUDES)
        append(",\"allowbackup_regression_guard\":").append(
            allowBackupRegressionVerdict(false, true, true, RULE_EXCLUDES, RULE_EXCLUDES))
        append(",\"stale_constant_guard\":").append(staleConstantGuard())
        append(",\"shipped_contract_rewritten\":false")
        append(",\"shipped_version_rewritten\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
