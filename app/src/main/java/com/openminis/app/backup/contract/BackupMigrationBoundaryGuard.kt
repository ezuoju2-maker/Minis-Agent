package com.openminis.app.backup.contract

/**
 * Format / schema / credential migration boundary (user-sequence board 18).
 *
 * The repo's application-level package is already a well-defined portable
 * format:
 *
 *  - `backup/BackupFormat.kt`: `CURRENT = "minisbak/1"`, extension
 *    `minisbak`, MIME `application/x-minisbak`, `MAX_SHARD_BYTES = 64 MiB`,
 *    a `BackupManifest` with an optional `manifest_mac`.
 *  - `backup/BackupCrypto.kt`: `SCHEME = "minisbak-enc/1"`,
 *    PBKDF2-HMAC-SHA256 with **600 000** iterations, 16-byte salt, HKDF
 *    deriving four keys (data / secrets / mac / verifier), segmented
 *    AES-256-GCM with AAD bound to `path#segment`, a verifier and
 *    `verifyManifestMac()`; wrong passphrase and tampered manifest are
 *    distinct typed exceptions.
 *  - `data/db/AppDatabase.kt`: Room `version = 14`, `exportSchema = true`
 *    and an explicit `MIGRATION_1_2 .. MIGRATION_13_14` chain covered by
 *    `MigrationChainTest`; `DatabaseVersionGuard` refuses to open a DB from
 *    a NEWER build and shows `NewerDatabaseGuidanceScreen` instead of
 *    destructively migrating [citation:21].
 *  - `BackupCredentialRestore.kt`: a per-slot `Store` contract with
 *    `supports / read / write / oauthNeedsReauth()` and a `shouldWrite()`
 *    policy that never overwrites an existing OAuth login unless re-auth is
 *    required, while API keys are replaced.
 *  - `CrossPlatformSessionShapeTest`, `BackupIosWireShapeTest`,
 *    `CrossPlatformBackupRestoreUnitTest` pin the cross-platform wire shape;
 *    `BackupFormatToleranceTest` / `BackupProviderDecodeToleranceTest` pin
 *    forward tolerance. `data_extraction_rules` also supports cross-platform
 *    transfer on Android 16 QPR2+ [citation:11].
 *
 * What is NOT modelled anywhere is the BOUNDARY between these layers: there
 * is no single machine-readable statement of which format versions are
 * accepted, what a newer on-disk schema does, whether a package is
 * encrypted, and what happens to credentials on a cross-device import.
 * `BackupFormatToleranceTest` covers individual cases; this object makes
 * the decision table assertable and emits it as an audit line.
 *
 * Pure JVM, state-free. Every line is redacted NDJSON with
 * `security_boundary: false`; no passphrase, credential, session text or
 * backup label is logged.
 */
object BackupMigrationBoundaryGuard {

    const val TAG = "backup-migration-boundary"
    const val POLICY_VERSION = "board18-1"

    const val FORMAT = "minisbak/1"
    const val FORMAT_EXTENSION = "minisbak"
    const val FORMAT_MIME = "application/x-minisbak"
    const val ENCRYPTION_SCHEME = "minisbak-enc/1"
    const val MAX_SHARD_BYTES = 64L * 1024 * 1024
    const val PBKDF2_ITERATIONS = 600_000
    const val SALT_BYTES = 16
    const val ROOM_VERSION = 14
    const val CODE_DB_VERSION = 14

    enum class FormatVerdict { ACCEPT, ACCEPT_WITH_TOLERANCE, REJECT, NOOP }
    enum class SchemaVerdict { PROCEED, SHOW_NEWER_DB_GUIDANCE, REFUSE_DESTRUCTIVE }
    enum class CredentialPolicy {
        KEEP_LOCAL, REPLACE_API_KEY, REPLACE_WITH_REAUTH, REJECT_UNSUPPORTED_SLOT,
    }
    enum class Origin { SAME_DEVICE, SAME_PLATFORM_OTHER_DEVICE, CROSS_PLATFORM, UNKNOWN }
    enum class Risk { READY, DEGRADED, BLOCKED, UNKNOWN }

    data class Decision(
        val formatVerdict: FormatVerdict,
        val schemaVerdict: SchemaVerdict,
        val credentialPolicy: CredentialPolicy,
        val origin: Origin,
        val risk: Risk,
        val format: String,
        val encrypted: Boolean,
        val onDiskVersion: Int,
        val codeVersion: Int,
        val newerBuild: Boolean,
        val reason: String,
    ) {
        val importable: Boolean get() = formatVerdict != FormatVerdict.REJECT &&
            schemaVerdict != SchemaVerdict.REFUSE_DESTRUCTIVE &&
            risk != Risk.BLOCKED
    }

    fun supportedFormats(): List<String> = listOf(FORMAT)
    fun credentialPolicies(): List<CredentialPolicy> =
        CredentialPolicy.values().toList()

    fun credentialDecision(
        localPresent: Boolean,
        slotIsOAuth: Boolean,
        needsReauth: Boolean,
        slotSupported: Boolean,
    ): CredentialPolicy = when {
        !slotSupported -> CredentialPolicy.REJECT_UNSUPPORTED_SLOT
        !localPresent -> if (slotIsOAuth) CredentialPolicy.REPLACE_WITH_REAUTH
            else CredentialPolicy.REPLACE_API_KEY
        slotIsOAuth && needsReauth -> CredentialPolicy.REPLACE_WITH_REAUTH
        slotIsOAuth -> CredentialPolicy.KEEP_LOCAL
        else -> CredentialPolicy.REPLACE_API_KEY
    }

    fun schemaDecision(onDiskVersion: Int, codeVersion: Int = CODE_DB_VERSION): SchemaVerdict =
        when {
            onDiskVersion < codeVersion -> SchemaVerdict.PROCEED
            onDiskVersion == codeVersion -> SchemaVerdict.PROCEED
            else -> SchemaVerdict.SHOW_NEWER_DB_GUIDANCE
        }

    fun formatDecision(format: String, tolerant: Boolean = true): FormatVerdict =
        when {
            format == FORMAT -> FormatVerdict.ACCEPT
            tolerant && format.startsWith("minisbak/") ->
                FormatVerdict.ACCEPT_WITH_TOLERANCE
            else -> FormatVerdict.REJECT
        }

    fun evaluate(
        format: String = FORMAT,
        encrypted: Boolean = true,
        origin: Origin = Origin.SAME_PLATFORM_OTHER_DEVICE,
        onDiskVersion: Int = ROOM_VERSION,
        codeVersion: Int = CODE_DB_VERSION,
        tolerant: Boolean = true,
        slotSupported: Boolean = true,
        localCredentialPresent: Boolean = false,
        slotIsOAuth: Boolean = false,
        needsReauth: Boolean = false,
    ): Decision {
        val f = formatDecision(format, tolerant)
        val s = schemaDecision(onDiskVersion, codeVersion)
        val c = credentialDecision(localCredentialPresent, slotIsOAuth,
            needsReauth, slotSupported)
        val newer = onDiskVersion > codeVersion
        val risk = when {
            f == FormatVerdict.REJECT -> Risk.BLOCKED
            s == SchemaVerdict.SHOW_NEWER_DB_GUIDANCE -> Risk.BLOCKED
            c == CredentialPolicy.REJECT_UNSUPPORTED_SLOT -> Risk.BLOCKED
            f == FormatVerdict.ACCEPT_WITH_TOLERANCE || newer -> Risk.DEGRADED
            else -> Risk.READY
        }
        val reason = when {
            f == FormatVerdict.REJECT -> "unsupported-backup-format"
            newer -> "on-disk-schema-from-newer-build-show-guidance"
            c == CredentialPolicy.REJECT_UNSUPPORTED_SLOT ->
                "credential-slot-not-supported-by-local-store"
            f == FormatVerdict.ACCEPT_WITH_TOLERANCE ->
                "forward-tolerant-minisbak-family-format"
            else -> "format-schema-and-credential-boundaries-satisfied"
        }
        return Decision(f, s, c, origin, risk, format, encrypted,
            onDiskVersion, codeVersion, newer, reason)
    }

    fun line(d: Decision): String = buildString(560) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"format_verdict\":\"").append(d.formatVerdict.name.lowercase()).append('"')
        append(",\"schema_verdict\":\"").append(d.schemaVerdict.name.lowercase()).append('"')
        append(",\"credential_policy\":\"").append(d.credentialPolicy.name.lowercase()).append('"')
        append(",\"origin\":\"").append(d.origin.name.lowercase()).append('"')
        append(",\"risk\":\"").append(d.risk.name.lowercase()).append('"')
        append(",\"format\":\"").append(esc(d.format)).append('"')
        append(",\"encrypted\":").append(d.encrypted)
        append(",\"on_disk_version\":").append(d.onDiskVersion)
        append(",\"code_version\":").append(d.codeVersion)
        append(",\"newer_build\":").append(d.newerBuild)
        append(",\"importable\":").append(d.importable)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(340) {
        append("{\"format\":\"").append(FORMAT).append('"')
        append(",\"extension\":\"").append(FORMAT_EXTENSION).append('"')
        append(",\"mime\":\"").append(FORMAT_MIME).append('"')
        append(",\"encryption_scheme\":\"").append(ENCRYPTION_SCHEME).append('"')
        append(",\"max_shard_bytes\":").append(MAX_SHARD_BYTES)
        append(",\"pbkdf2_iterations\":").append(PBKDF2_ITERATIONS)
        append(",\"salt_bytes\":").append(SALT_BYTES)
        append(",\"room_version\":").append(ROOM_VERSION)
        append(",\"code_db_version\":").append(CODE_DB_VERSION)
        append(",\"supported_formats\":").append(supportedFormats().size)
        append(",\"credential_policies\":").append(credentialPolicies().size)
        append(",\"format_verdicts\":").append(FormatVerdict.values().size)
        append(",\"schema_verdicts\":").append(SchemaVerdict.values().size)
        append(",\"origins\":").append(Origin.values().size)
        append(",\"risks\":").append(Risk.values().size)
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
