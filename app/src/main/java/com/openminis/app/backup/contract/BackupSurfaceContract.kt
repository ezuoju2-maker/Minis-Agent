package com.openminis.app.backup.contract

/**
 * Machine-readable capability contract for BACKUP AND MIGRATION
 * (user-sequence board 18 / board18-1).
 *
 * Boards 08..17 declared 17 / 18 / 19 / 20 / 21 / 22 / 23 / 24 / 25 / 26
 * capabilities (9..18 PROVIDED, 2 PARTIAL, 6 ABSENT). Board 18 declares
 * **27 (19/2/6)** — one more PROVIDED row. `requiredGates()` grows from 48
 * to **49**.
 *
 * SCOPE LINE: board 13 owns session persistence (Room schema, SessionTree,
 * the DB); board 17 owns the foreground-service lifecycle and notification
 * surface; board 18 owns the portable `.minisbak` package, the platform
 * Auto Backup / D2D extraction rules, restore consistency, and the format /
 * schema / credential boundary that makes a package importable on another
 * device. Board 18 touches two `res/xml` rule files, `BackupViewModel` and
 * `ChatViewModel`; it does NOT redefine `BackupExporter`, `BackupImporter`,
 * `BackupCrypto`, `AppDatabase` or any board-16 run-history semantics.
 *
 * Numbering note: `docs/` has no `board 18` label at all (0 hits), so this
 * board adds no new collision — same as boards 14..17. The historical ones
 * remain and are NOT renamed: `docs/roadmap.md` + `docs/sandbox-execution.md`
 * use `board 13` for sandbox runtime audit, `docs/mcp.md` +
 * `docs/security.md` use `board 12` for MCP isolation, `docs/security.md`
 * has four `(board 04)` sections, `docs/i18n.md` uses board 15 for language
 * behaviour, `docs/agent-loop.md` uses board 16 for scheduled tasks,
 * `docs/permissions.md` uses `board17-1` for FGS/notification, and the
 * remote `main` commit message itself says `(board 13)`.
 *
 * The 2 PARTIAL rows are exactly the two directions board 18 improves:
 *  - **Platform extraction-rule coverage** gains a real behaviour change:
 *    both rule files now exclude the three live WAL database files,
 *    `cloud-backup` requires end-to-end encryption, and four broken
 *    indentation lines are fixed. Still absent: an `<include>` whitelist,
 *    `requireFlags`, the file/external/root domains, a BackupAgent and any
 *    device-side `bmgr` / D2D test.
 *  - **Post-restore device-bound state** gains a real behaviour change:
 *    `BackupViewModel.startRestore()` re-arms every scheduled alarm after a
 *    successful in-app restore. Still absent: device/push token
 *    regeneration, on-device restore validation, a restore SLO.
 *
 * The 6 ABSENT rows are repo-wide zero hits verified with `git grep`
 * against HEAD (kt / xml / gradle, comments and string literals excluded).
 *
 * Every line carries `security_boundary: false`. Pure JVM: no Android, no
 * Compose, no org.json, no network.
 */
object BackupSurfaceContract {

    const val TAG = "backup-migration-surface"
    const val POLICY_VERSION = "board18-1"
    const val BACKUP_PRODUCTION_FILES = 48
    const val EXISTING_BACKUP_TESTS = 544
    const val EXISTING_BACKUP_TEST_FILES = 70
    const val RULE_FILES = 2
    const val PROVIDED_COUNT = 19
    const val PARTIAL_COUNT = 2
    const val ABSENT_COUNT = 6

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        VERSIONED_PACKAGE_FORMAT,
        END_TO_END_ENCRYPTION,
        CATEGORY_JSONL_EXPORT,
        FILE_TREE_EXPORT_WITH_CONTAINMENT,
        CONSUMER_SIDE_INTEGRITY_VERIFY,
        CATEGORY_TRANSACTION_ATOMICITY,
        CANCELLATION_ROLLBACK,
        WAL_CHECKPOINT_AFTER_CHATS,
        CREDENTIAL_SLOT_POLICY,
        KEYSTORE_RESTORE_FAILURE_HANDLING,
        EIGHTEEN_SHAREDPREF_EXCLUSIONS,
        DUAL_RULE_MANIFEST_MOUNT,
        ALLOW_BACKUP_FALSE_DECISION,
        ROOM_V14_MIGRATION_CHAIN,
        NEWER_DATABASE_GUIDANCE,
        SAF_EXPORT_AND_OPEN_OUTPUT_STREAM,
        RCLONE_AND_LOCAL_FOLDER_DELIVERY,
        BACKUP_HISTORY_AND_RESULT_STATE,
        ACCUMULATED_BOARD17_CONTRACT,
        PLATFORM_EXTRACTION_RULE_COVERAGE,
        POST_RESTORE_DEVICE_BOUND_STATE,
        INCLUDE_WHITELIST_AND_REQUIRE_FLAGS,
        BACKUP_AGENT_AND_KV_BACKUP,
        BMGR_AND_D2D_DEVICE_TEST,
        PRODUCER_REOPEN_VERIFICATION,
        ACTION_OPEN_DOCUMENT_IMPORT,
        BACKUP_QUOTA_AND_SLO,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.VERSIONED_PACKAGE_FORMAT, Status.PROVIDED,
            "backup/BackupFormat.kt declares CURRENT = \"minisbak/1\", FILE_EXTENSION = \"minisbak\", MIME_TYPE = \"application/x-minisbak\" and MAX_SHARD_BYTES = 64 MiB; BackupManifest carries an optional manifest_mac. A versioned portable format is the precondition for any migration story"),
        GapFact(Gap.END_TO_END_ENCRYPTION, Status.PROVIDED,
            "backup/BackupCrypto.kt: SCHEME = \"minisbak-enc/1\", PBKDF2-HMAC-SHA256 with 600_000 iterations and a 16-byte salt, HKDF deriving data/secrets/mac/verifier keys, 4 MiB segmented AES-256-GCM with AAD bound to path#segment, verifierMatches() and verifyManifestMac(); WrongPassphraseException / ManifestTamperedException / CorruptMemberException / UnsupportedKDFException are distinct typed failures"),
        GapFact(Gap.CATEGORY_JSONL_EXPORT, Status.PROVIDED,
            "backup/BackupJsonlWriter.kt + backup/BackupExporter.kt serialize Room content into versioned JSONL shards instead of copying the live SQLite file. That structurally avoids the torn-WAL-archive failure mode [citation:6][citation:16]"),
        GapFact(Gap.FILE_TREE_EXPORT_WITH_CONTAINMENT, Status.PROVIDED,
            "backup/BackupFileTreeExporter.kt + BackupRestoreFiles.restore() use a containmentRoot and a path mapper, so a crafted archive path cannot escape the app's files dir; BackupFileTreeExporterTest and BackupRestoreFilesTest pin it"),
        GapFact(Gap.CONSUMER_SIDE_INTEGRITY_VERIFY, Status.PROVIDED,
            "BackupImporter.import() calls BackupPackageReader.verifyIntegrity(manifest) BEFORE any write, records integrityChecked / integrityFailed in the report and surfaces them through RestoreReportIssues. Consumer-side verification is the compensating control for the missing producer-side reopen [citation:6]"),
        GapFact(Gap.CATEGORY_TRANSACTION_ATOMICITY, Status.PROVIDED,
            "four db.withTransaction { } blocks in BackupImporter (chats / providers / env vars / MCP) make each restored category atomic; Room's transaction is the correctness floor [citation:6]"),
        GapFact(Gap.CANCELLATION_ROLLBACK, Status.PROVIDED,
            "on CancellationException the importer deletes newly inserted sessions left without messages under NonCancellable, so a cancelled restore leaves no ghost chats; RestoreCancelEmptySessionsTest and RestoreCancellationPropagationTest pin it"),
        GapFact(Gap.WAL_CHECKPOINT_AFTER_CHATS, Status.PROVIDED,
            "after the chats category the importer runs PRAGMA wal_checkpoint(TRUNCATE) inside runCatching and logs a failure without failing the restore — the WAL is quiesced once the rebuilt rows are committed [citation:6][citation:16]"),
        GapFact(Gap.CREDENTIAL_SLOT_POLICY, Status.PROVIDED,
            "backup/BackupCredentialRestore.kt defines 5 slots (API_KEY / MANUAL_OAUTH_TOKEN / OAUTH_TOKEN / OAUTH_EMAIL / OAUTH_GCP_PROJECT), a Store contract with oauthNeedsReauth(), and shouldWrite() that never overwrites an existing OAuth login unless re-auth is required; BackupCredentialRestoreTest pins it"),
        GapFact(Gap.KEYSTORE_RESTORE_FAILURE_HANDLING, Status.PROVIDED,
            "util/EncryptedPrefsFactory.kt already handles the classic device-transfer crash: a MasterKey round-trip probe, retry create, discard ONLY the broken store, an in-memory fallback and an explicit refusal to silently downgrade credentials to a plaintext XML. Restoring an EncryptedSharedPreferences keyset wrapped by a device-local Keystore key onto a new device otherwise raises AEADBadTagException / KeyStoreException [citation:8][citation:18][citation:27]"),
        GapFact(Gap.EIGHTEEN_SHAREDPREF_EXCLUSIONS, Status.PROVIDED,
            "res/xml/backup_rules.xml (API <= 30 full-backup-content) and res/xml/data_extraction_rules.xml (API 31+ cloud-backup and device-transfer) each exclude the same 18 sharedpref files: provider secrets, env var values, oauth prefs, MCP oauth secrets, device identity, rclone secrets, network secrets and GitHub accounts, each with its _plain_fallback twin"),
        GapFact(Gap.DUAL_RULE_MANIFEST_MOUNT, Status.PROVIDED,
            "AndroidManifest.xml declares android:fullBackupContent=\"@xml/backup_rules\" AND android:dataExtractionRules=\"@xml/data_extraction_rules\". Android 12+ ignores fullBackupContent when dataExtractionRules is present, but the older file is still required for Android 11 and below [citation:2][citation:11][citation:20]"),
        GapFact(Gap.ALLOW_BACKUP_FALSE_DECISION, Status.PROVIDED,
            "AndroidManifest.xml explicitly sets android:allowBackup=\"false\" (the default is true). This deliberately disables platform Auto Backup and D2D transfer so device-bound credentials and Keystore-wrapped keysets can never be copied to a new device; the app's own encrypted minisbak package is the single migration path [citation:1][citation:20][citation:29]"),
        GapFact(Gap.ROOM_V14_MIGRATION_CHAIN, Status.PROVIDED,
            "data/db/AppDatabase.kt: @Database(version = 14, exportSchema = true) with an explicit MIGRATION_1_2 .. MIGRATION_13_14 chain; MigrationChainTest asserts the chain is complete. No fallbackToDestructiveMigration"),
        GapFact(Gap.NEWER_DATABASE_GUIDANCE, Status.PROVIDED,
            "data/db/DatabaseVersionGuard.kt reads the on-disk SQLite version, detects a DB from a NEWER build, handles two known downgrades and otherwise returns SHOW_NEWER_DB_GUIDANCE; ui/NewerDatabaseGuidanceScreen.kt shows the user guidance instead of destructively opening it [citation:21]"),
        GapFact(Gap.SAF_EXPORT_AND_OPEN_OUTPUT_STREAM, Status.PROVIDED,
            "MainActivity uses ACTION_CREATE_DOCUMENT + contentResolver.openOutputStream(targetUri) to save a crash zip, and BackupRunController.saveAs() uses contentResolver.openOutputStream(target, \"w\") for a user-chosen backup destination. SAF needs no storage permission and the file survives uninstall [citation:7][citation:17]"),
        GapFact(Gap.RCLONE_AND_LOCAL_FOLDER_DELIVERY, Status.PROVIDED,
            "backup/remote/** ships RcloneBridge / RcloneRemoteStore / RcloneChunkedUpload / RcloneBrowser / RcloneBackendCatalog / LocalFolderDelivery plus 10 rclone JVM tests; BackupRunController.RunResult tracks allDelivered / localOnly / settled and BackupHistory records destination outcomes"),
        GapFact(Gap.BACKUP_HISTORY_AND_RESULT_STATE, Status.PROVIDED,
            "backup/BackupHistory.kt, BackupRunController.SaveState (Saving / Saved / Failed), lastResult, saveState, historyVersion and BackupForegroundService.outcomeOf() form a complete result state machine; 544 existing backup/db/share @Test methods exercise it"),
        GapFact(Gap.ACCUMULATED_BOARD17_CONTRACT, Status.PROVIDED,
            "service/contract/ForegroundServiceSurfaceContract.kt still declares 26 capabilities (18 PROVIDED / 2 PARTIAL / 6 ABSENT) with 48 requiredGates(); boards 08-16 contracts keep their 17..25 counts and policy_version strings; ChatViewModel still emits all ten accumulated contract lines"),

        GapFact(Gap.PLATFORM_EXTRACTION_RULE_COVERAGE, Status.PARTIAL,
            "board 18 REALLY hardens both rule files: three database-domain excludes (minis.db / minis.db-wal / minis.db-shm) are added so a live WAL-mode DB is never part of an Auto Backup set [citation:6][citation:16], <cloud-backup> now carries disableIfNoEncryptionCapabilities=\"true\" so the cloud channel requires end-to-end encryption [citation:10][citation:11][citation:20], and four column-0 <exclude> lines in data_extraction_rules.xml are re-indented. The 18 sharedpref exclusions and the allowBackup=false decision are preserved verbatim",
            residual = "with allowBackup=\"false\" the rules are defence-in-depth, NOT live configuration — the platform never evaluates them [citation:1][citation:20]. There is still no <include> whitelist, no requireFlags=\"clientSideEncryption\" / deviceToDeviceTransfer, and the file / external / root domains are entirely uncovered; a future flip to allowBackup=true would need on-device validation before it is safe",
            mitigation = "BackupExtractionPolicy.evaluate() models both channels, all 5 domains, 9 exclusion classes, the 25 MB Auto Backup quota and the 2 MB / 2 GB test limits [citation:4][citation:10][citation:14]; shipped() and hypotheticalFlip() make the decision and its preconditions assertable"),
        GapFact(Gap.POST_RESTORE_DEVICE_BOUND_STATE, Status.PARTIAL,
            "board 18 REALLY wires BackupViewModel.startRestore(): after a successful in-app restore it emits a BackupRestoreConsistencyGuard verdict and calls ScheduledTaskManager.rescheduleAll() inside runCatching, because alarms are not in the package and must be re-armed from the restored store [citation:9][citation:19][citation:28]. Boards 16/17 already re-arm on cold start, BOOT_COMPLETED, MY_PACKAGE_REPLACED and the four clock / locale broadcasts, but NOT after a restore",
            residual = "device/push registration tokens are not regenerated (the app does not use FCM, but the decision is recorded rather than assumed); there is no adb backup / D2D on-device restore test, no restore SLO and no run-level monitoring of restore failures",
            mitigation = "BackupRestoreConsistencyGuard.shipped() returns CONSISTENT_WITH_GAPS with alarmsRearmed=true and deviceTokensRegenerated=false; refused() models a restore that must be aborted when verifyIntegrity reports failures"),

        GapFact(Gap.INCLUDE_WHITELIST_AND_REQUIRE_FLAGS, Status.ABSENT,
            "0 hits for <include, disableIfNoEncryptionCapabilities (before board 18), requireFlags, clientSideEncryption and deviceToDeviceTransfer in the two rule files at HEAD",
            residual = "the official Android 12 data-extraction format supports an <include> whitelist (once any <include> exists, the system backs up ONLY those files), requireFlags=\"clientSideEncryption\" / \"deviceToDeviceTransfer\" on Android 11 and below, and disableIfNoEncryptionCapabilities on cloud-backup [citation:2][citation:10][citation:11][citation:20]. Board 18 adds the encryption flag but deliberately does NOT introduce an include whitelist: with allowBackup=false an unverified whitelist would be dead config that could silently drop user data if the flag is ever flipped",
            mitigation = "BackupExtractionPolicy.exclusionClasses() enumerates all 9 classes and evaluate() carries include_whitelist_absent / requireFlags_clientSideEncryption_absent as explicit gaps"),
        GapFact(Gap.BACKUP_AGENT_AND_KV_BACKUP, Status.ABSENT,
            "0 hits for BackupAgent / BackupAgentHelper / onBackup / onRestore / fullBackupOnly / FLAG_CLIENT_SIDE_ENCRYPTION_ENABLED in kt + xml",
            residual = "key/value backup with a custom BackupAgent is the only way to inspect transport flags at runtime and conditionally include data (5 MB per-user limit for Android Backup Service) [citation:3][citation:12][citation:31]. The repo chose the opposite design: disable platform backup and own the whole format. That is a legitimate choice, but no record of it existed before board 18",
            mitigation = "BackupExtractionPolicy.shipped().migrationPath = \"app-minisbak-package\" names the decision; the absence is recorded as a gap rather than silently treated as a missing feature"),
        GapFact(Gap.BMGR_AND_D2D_DEVICE_TEST, Status.ABSENT,
            "0 hits for bmgr / adb backup / adb restore / BackupManager in kt + xml; docs/distribution.md release checklist lists only unit tests and APK signing",
            residual = "Google requires testing BOTH cloud backup/restore and D2D transfer for every major release; the two channels differ materially on Android 12+ (2 MB cloud vs 2 GB D2D in the test tooling, 25 MB Auto Backup quota) [citation:4][citation:10][citation:14]. With allowBackup=false both channels are inactive, so this is a preventive gap — but there is no test that PROVES they stay inactive across manifest merges",
            mitigation = "BackupExtractionPolicy.audit() pins all three size constants and the wiring test asserts allowBackup=false is still present in the manifest"),
        GapFact(Gap.PRODUCER_REOPEN_VERIFICATION, Status.ABSENT,
            "0 hits for VACUUM INTO / PRAGMA integrity_check / sqlite3_backup / verifyByReopen; the only checkpoint is BackupImporter's PRAGMA wal_checkpoint(TRUNCATE)",
            residual = "the strongest form of the rule is that a backup which was not re-opened did not succeed, including silent automatic ones; VACUUM INTO gives a consistent single-file snapshot and a reopened probe runs integrity_check plus row-count/hash comparison [citation:6][citation:25]. Because this app serializes Room rows to JSONL rather than copying minis.db, the torn-WAL risk is structurally absent, and consumer-side verifyIntegrity() is a real compensating control — but the producer still never proves its own archive",
            mitigation = "BackupRestoreConsistencyGuard.shipped() returns CONSISTENT_WITH_GAPS with producerReopened=false and lists 4 producer-side gaps"),
        GapFact(Gap.ACTION_OPEN_DOCUMENT_IMPORT, Status.ABSENT,
            "0 hits for ACTION_OPEN_DOCUMENT (without the _TREE suffix); ACTION_OPEN_DOCUMENT_TREE appears only in MountedFoldersStore for sandbox mount folders, ACTION_CREATE_DOCUMENT only for crash-zip / backup save-as",
            residual = "SAF's ACTION_OPEN_DOCUMENT is the standard 'choose a backup file to import' entry point and requires no storage permission [citation:7][citation:17]. The repo's RestoreBrowseScreen / RcloneDestinationsScreen browse local folders and rclone remotes instead — a legitimate path, but a user holding a single .minisbak file in Downloads has no direct system-picker import",
            mitigation = "recorded as an ABSENT row; board 18 does NOT add a second import UI without a product decision"),
        GapFact(Gap.BACKUP_QUOTA_AND_SLO, Status.ABSENT,
            "0 hits for the platform 25 MB Auto Backup quota / 2 MB cloud / 2 GB D2D limits in backup code; MAX_SHARD_BYTES = 64 MiB and maxFileBytes exist as silent local caps; no backup success-rate or restore-failure monitoring",
            residual = "large or easily re-downloadable files should be excluded so the app does not exceed the 25 MB Auto Backup quota [citation:10]; there is no run-level SLO for backup delivery success, restore failure, credential re-auth rate or archive size distribution",
            mitigation = "BackupExtractionPolicy pins AUTO_BACKUP_QUOTA_MB / TEST_CLOUD_BACKUP_LIMIT_MB / TEST_D2D_LIMIT_GB and BackupMigrationBoundaryGuard pins MAX_SHARD_BYTES so the boundaries are at least machine-readable"),
    )

    val BY_GAP: Map<Gap, GapFact> = GAPS.associateBy { it.gap }

    fun status(g: Gap): Status = BY_GAP.getValue(g).status

    fun absent(): List<Gap> = GAPS.filter { it.status == Status.ABSENT }.map { it.gap }

    fun counts(): Triple<Int, Int, Int> = Triple(
        GAPS.count { it.status == Status.PROVIDED },
        GAPS.count { it.status == Status.PARTIAL },
        GAPS.count { it.status == Status.ABSENT },
    )

    /** Compensating controls derived from what is NOT fully provided. */
    fun requiredGates(): List<String> {
        val gates = LinkedHashSet<String>()
        gates += listOf(
            "versioned_package_format", "end_to_end_encryption",
            "category_jsonl_export", "file_tree_export_with_containment",
            "consumer_side_integrity_verify", "category_transaction_atomicity",
            "cancellation_rollback", "wal_checkpoint_after_chats",
            "credential_slot_policy", "keystore_restore_failure_handling",
            "eighteen_sharedpref_exclusions", "dual_rule_manifest_mount",
            "allow_backup_false_decision", "room_v14_migration_chain",
            "newer_database_guidance", "saf_export_and_open_output_stream",
            "rclone_and_local_folder_delivery", "backup_history_and_result_state",
            "accumulated_board17_contract",
        )
        if (status(Gap.PLATFORM_EXTRACTION_RULE_COVERAGE) != Status.PROVIDED) {
            gates += listOf("database_domain_excludes", "cloud_encryption_required_flag",
                "sharedpref_exclusions_preserved", "allow_backup_stays_false",
                "defence_in_depth_not_live_config", "five_domains_modelled",
                "two_channels_modelled", "nine_exclusion_classes_modelled")
        }
        if (status(Gap.POST_RESTORE_DEVICE_BOUND_STATE) != Status.PROVIDED) {
            gates += listOf("post_restore_reschedule_all", "restore_consistency_verdict",
                "consumer_verify_before_write", "four_category_transactions",
                "cancel_deletes_empty_sessions", "wal_quiesced_after_chats",
                "device_token_regeneration_gap", "restore_slo_gap")
        }
        gates += listOf(
            "include_whitelist_gap", "require_flags_gap",
            "file_domain_gap", "external_domain_gap", "root_domain_gap",
            "backup_agent_gap", "bmgr_test_gap",
            "d2d_device_test_gap", "producer_reopen_gap",
            "vacuum_into_gap", "integrity_check_pragma_gap",
            "open_document_import_gap", "backup_quota_gap",
            "backup_migration_surface_audit_line",
        )
        return gates.toList()
    }

    /** One bounded NDJSON line per request. No label, passphrase or content. */
    fun line(modelId: String = ""): String = buildString(900) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        if (modelId.isNotEmpty()) {
            append(",\"model\":\"").append(esc(modelId.take(96))).append('"')
        }
        append(",\"backup_production_files\":").append(BACKUP_PRODUCTION_FILES)
        append(",\"existing_backup_tests\":").append(EXISTING_BACKUP_TESTS)
        append(",\"existing_backup_test_files\":").append(EXISTING_BACKUP_TEST_FILES)
        append(",\"rule_files\":").append(RULE_FILES)
        append(",\"capabilities\":").append(GAPS.size)
        append(",\"provided\":").append(provided)
        append(",\"partial\":").append(partial)
        append(",\"absent\":").append(absent)
        append(",\"absent_names\":\"")
            .append(esc(absent().joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"required_gates\":").append(gates.size)
        append(",\"gates\":\"").append(esc(gates.joinToString(","))).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
