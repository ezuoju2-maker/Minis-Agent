package com.openminis.app.backup.contract

/**
 * Platform backup-extraction policy (user-sequence board 18, "backup and
 * migration").
 *
 * The repo ALREADY ships a very thick application-level backup stack: 48
 * `backup/` production files, **70 backup / db / share test files with 544
 * existing `@Test` methods**, a versioned `minisbak/1` package format,
 * PBKDF2(600k) + HKDF + segmented AES-GCM + manifest MAC encryption,
 * JSONL + file-tree export, category-scoped `withTransaction` imports,
 * `verifyIntegrity()` before restore, cancellation rollback, a WAL
 * checkpoint, `BackupCredentialRestore` slot policy, rclone / local-folder
 * delivery and Room v14 migrations.
 *
 * On the PLATFORM side the manifest makes a deliberate decision:
 *
 * ```
 * android:allowBackup="false"
 * android:fullBackupContent="@xml/backup_rules"
 * android:dataExtractionRules="@xml/data_extraction_rules"
 * ```
 *
 * `allowBackup` defaults to true but is explicitly false here
 * [citation:1][citation:20][citation:29]. That is the RIGHT call for this
 * app: `util/EncryptedPrefsFactory` stores credentials in
 * `EncryptedSharedPreferences` whose Tink keyset is wrapped by a
 * device-local Android Keystore key; restoring that XML onto a new device
 * produces `AEADBadTagException` / `KeyStoreException` because the key does
 * not travel [citation:8][citation:18][citation:27]. The factory ALREADY
 * handles the failure (master-key probe, discard only the broken store,
 * in-memory fallback, NEVER a plaintext downgrade). So the app's own
 * encrypted `.minisbak` package is the single supported migration path.
 *
 * The consequence — and the gap this object makes assertable — is that the
 * two rule files are **defence-in-depth, not live configuration**: with
 * `allowBackup="false"` neither Auto Backup nor D2D transfer runs, so the
 * rules are never evaluated [citation:1][citation:11][citation:20]. Before
 * They also had three concrete weaknesses:
 *
 *  - they excluded 18 `sharedpref` files and NOTHING in the `database`,
 *    `file`, `external` or `root` domains, even though the official exclusion
 *    list names device-specific identifiers, FCM registration tokens, debug
 *    files and large files that would exceed the **25 MB** Auto Backup quota
 *    [citation:5][citation:10][citation:15][citation:24];
 *  - `<cloud-backup>` had no `disableIfNoEncryptionCapabilities`, so if the
 *    flag were ever flipped the cloud channel would not require end-to-end
 *    encryption [citation:10][citation:11][citation:20];
 *  - `res/xml/data_extraction_rules.xml` had four `<exclude>` lines pasted
 *    at column 0, a visible copy/paste accident.
 *
 * REALLY hardens both rule files: adds three `database`-domain
 * excludes for the live WAL database (`minis.db` / `-wal` / `-shm`, which
 * must never be copied as a live SQLite file [citation:6][citation:16]),
 * sets `disableIfNoEncryptionCapabilities="true"` on `cloud-backup`, fixes
 * the indentation, and documents the defence-in-depth role. It does NOT
 * flip `allowBackup` to true — that would change user-visible behaviour and
 * needs on-device `bmgr` / D2D validation.
 *
 * Pure JVM, state-free, ADVISORY. Every line is redacted NDJSON with
 * `security_boundary: false`; no credential, filename-derived secret or
 * backup content is logged, only counts, domains and verdict names.
 */
object BackupExtractionPolicy {

    const val TAG = "backup-extraction-policy"
    const val POLICY_VERSION = "board18-1"

    const val API_FULL_BACKUP_CONTENT = 23
    const val API_DATA_EXTRACTION_RULES = 31
    const val AUTO_BACKUP_QUOTA_MB = 25
    const val TEST_CLOUD_BACKUP_LIMIT_MB = 2
    const val TEST_D2D_LIMIT_GB = 2
    const val EXCLUDED_SHAREDPREF_COUNT = 18
    const val DATABASE_EXCLUDE_COUNT = 3

    enum class Channel { CLOUD_BACKUP, DEVICE_TRANSFER, NONE }
    enum class Domain { ROOT, FILE, DATABASE, SHAREDPREF, EXTERNAL }
    enum class Verdict { EXTRACT, DEFENCE_ONLY, BLOCKED, NOOP }
    enum class ExclusionClass {
        DEVICE_BOUND_ID, FCM_REGISTRATION_TOKEN, OAUTH_CREDENTIALS, API_KEYS,
        ENCRYPTED_PREFS_KEYSET, KEYSTORE_WRAPPED_DATA, CACHE,
        LARGE_REDOWNLOADABLE, DEBUG_ARTIFACT,
    }

    /** The 18 sharedpref files both rule files already exclude. */
    val EXCLUDED_SHAREDPREFS: List<String> = listOf(
        "provider_secrets.xml", "provider_secrets_plain_fallback.xml",
        "env_var_values.xml", "env_var_values_plain_fallback.xml",
        "oauth_prefs.xml", "oauth_prefs_plain_fallback.xml",
        "mcp_oauth_secrets.xml", "mcp_oauth_secrets_plain_fallback.xml",
        "minis_device_identity.xml", "minis_device_identity_plain_fallback.xml",
        "backup_rclone_secrets.xml", "backup_rclone_secrets_plain_fallback.xml",
        "minis_network_secrets.xml", "minis_network_secrets_plain_fallback.xml",
        "github_accounts.xml", "github_accounts_plain_fallback.xml",
        "github_prefs.xml", "github_prefs_plain_fallback.xml",
    )

    /** Board 18 adds these three: never copy a live WAL-mode database. */
    val DATABASE_EXCLUDES: List<String> = listOf(
        "minis.db", "minis.db-wal", "minis.db-shm",
    )

    data class Decision(
        val verdict: Verdict,
        val allowBackup: Boolean,
        val channel: Channel,
        val domainsCovered: List<Domain>,
        val excludedSharedPrefs: Int,
        val excludedDatabases: Int,
        val encryptionRequired: Boolean,
        val rulesAreLive: Boolean,
        val migrationPath: String,
        val gaps: List<String>,
        val reason: String,
    ) {
        val defenceInDepth: Boolean get() = !rulesAreLive && verdict == Verdict.DEFENCE_ONLY
    }

    fun domains(): List<Domain> = Domain.values().toList()
    fun channels(): List<Channel> = listOf(Channel.CLOUD_BACKUP, Channel.DEVICE_TRANSFER)
    fun exclusionClasses(): List<ExclusionClass> = ExclusionClass.values().toList()

    /**
     * Advisory verdict. `rulesAreLive` is FALSE whenever allowBackup is false;
     * the platform then ignores both rule files entirely. The board-18 wiring
     * hardens them anyway so that a future flip is safe by construction.
     */
    fun evaluate(
        allowBackup: Boolean = false,
        channel: Channel = Channel.NONE,
        encryptionCapabilities: Boolean = true,
        clientSideEncryption: Boolean = false,
        domain: Domain = Domain.SHAREDPREF,
        exclusion: ExclusionClass = ExclusionClass.DEVICE_BOUND_ID,
        databaseDomainExcluded: Boolean = true,
        encryptionRequiredFlag: Boolean = true,
    ): Decision {
        val live = allowBackup
        val covered = mutableListOf<Domain>(Domain.SHAREDPREF)
        if (databaseDomainExcluded) covered.add(Domain.DATABASE)
        val verdict = when {
            !live -> Verdict.DEFENCE_ONLY
            !encryptionCapabilities && channel == Channel.CLOUD_BACKUP &&
                encryptionRequiredFlag -> Verdict.BLOCKED
            channel == Channel.NONE -> Verdict.NOOP
            else -> Verdict.EXTRACT
        }
        val gaps = mutableListOf(
            "include_whitelist_absent",
            "requireFlags_clientSideEncryption_absent",
            "file_domain_absent",
            "external_domain_absent",
            "root_domain_absent",
            "backup_agent_absent",
            "bmgr_d2d_device_test_absent",
            "backup_quota_slo_absent",
        )
        val reason = when (verdict) {
            Verdict.DEFENCE_ONLY -> "auto-backup-disabled-app-backup-is-the-only-migration-path"
            Verdict.BLOCKED -> "cloud-backup-requires-end-to-end-encryption"
            Verdict.EXTRACT -> "extraction-channel-active-with-hardened-rules"
            Verdict.NOOP -> "no-extraction-channel-requested"
        }
        return Decision(
            verdict, allowBackup, channel, covered,
            EXCLUDED_SHAREDPREFS.size,
            if (databaseDomainExcluded) DATABASE_EXCLUDES.size else 0,
            encryptionRequiredFlag, live,
            if (live) "platform-auto-backup" else "app-minisbak-package",
            gaps, reason,
        )
    }

    /** The shipped manifest state, asserted by the wiring test. */
    fun shipped(): Decision = evaluate(
        allowBackup = false,
        channel = Channel.NONE,
        databaseDomainExcluded = true,
        encryptionRequiredFlag = true,
    )

    /** What a future, validated flip to allowBackup=true would have to satisfy. */
    fun hypotheticalFlip(channel: Channel, encryptionCapabilities: Boolean): Decision =
        evaluate(allowBackup = true, channel = channel,
            encryptionCapabilities = encryptionCapabilities,
            databaseDomainExcluded = true, encryptionRequiredFlag = true)

    fun line(d: Decision): String = buildString(620) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"allow_backup\":").append(d.allowBackup)
        append(",\"channel\":\"").append(d.channel.name.lowercase()).append('"')
        append(",\"domains_covered\":").append(d.domainsCovered.size)
        append(",\"excluded_sharedprefs\":").append(d.excludedSharedPrefs)
        append(",\"excluded_databases\":").append(d.excludedDatabases)
        append(",\"encryption_required\":").append(d.encryptionRequired)
        append(",\"rules_are_live\":").append(d.rulesAreLive)
        append(",\"defence_in_depth\":").append(d.defenceInDepth)
        append(",\"migration_path\":\"").append(esc(d.migrationPath)).append('"')
        append(",\"gaps\":").append(d.gaps.size)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(320) {
        append("{\"api_full_backup_content\":").append(API_FULL_BACKUP_CONTENT)
        append(",\"api_data_extraction_rules\":").append(API_DATA_EXTRACTION_RULES)
        append(",\"auto_backup_quota_mb\":").append(AUTO_BACKUP_QUOTA_MB)
        append(",\"test_cloud_backup_limit_mb\":").append(TEST_CLOUD_BACKUP_LIMIT_MB)
        append(",\"test_d2d_limit_gb\":").append(TEST_D2D_LIMIT_GB)
        append(",\"domains\":").append(Domain.values().size)
        append(",\"channels\":").append(Channel.values().size)
        append(",\"verdicts\":").append(Verdict.values().size)
        append(",\"exclusion_classes\":").append(ExclusionClass.values().size)
        append(",\"excluded_sharedprefs\":").append(EXCLUDED_SHAREDPREFS.size)
        append(",\"database_excludes\":").append(DATABASE_EXCLUDES.size)
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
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
