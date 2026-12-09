package com.openminis.app.config.contract

/**
 * Redaction boundary for the CONFIG AUDIT LOG (user-sequence board 21 /
 * board21-1). This is the exact same shape as the board-20 finding: one
 * durable evidence store, several writers, and only one of them guarded.
 *
 * `config/ConfigBridge.performWriteBatch()` writes `ConfigAuditEntry` rows in
 * four places — TIMEOUT, batch REJECTED, per-row REJECTED and APPLIED. Before
 * Only the APPLIED row preferred `r.auditNewValue` (a masked scalar)
 * or `redactingSecrets()` (a masked object payload). The other three wrote
 * `r.oldValue.jsonString()` / `r.newValue.jsonString()` verbatim. The APPLIED
 * REMOVE branch additionally wrote `snapshotCollectionChild()` verbatim: that
 * snapshot reads every field of the child, including `apiKey` and `password`.
 *
 * All of it is rendered by `ui/settings/ConfigAuditScreen.kt` via
 * `displayJSON(entry.oldValueJSON)` and `displayJSON(entry.newValueJSON)`.
 * So a key the user CANCELLED, a confirmation that TIMED OUT, the PREVIOUS
 * key of a field being changed, or the credentials of a provider being
 * REMOVED all landed in cleartext on the very screen that reviews changes.
 * A cancelled write is still a durable secret.
 *
 * The fix is deliberately small and behaviour-preserving for non-secret
 * values: three pure helpers (`auditSafe`, `auditNewOf`, `auditOldOf`) are
 * now the single boundary for every value written into `config_audit` or
 * returned in the `applied` response. `auditSafe` delegates to the existing
 * `ConfigValue.redactingSecrets()`; scalar secret fields reuse the existing
 * `maskScalarSecret()`. No new rule table is introduced, so the two existing
 * redactors cannot drift from this boundary.
 *
 * What is NOT fixed (recorded as PARTIAL, not hidden): `SECRET_KEYS` is a
 * case-sensitive allow-list of five leaf names. A future field called
 * `token`, `secret`, `client_secret`, `access_token` or `authorization`
 * would still pass through unmasked, and no CI gate asserts that a newly
 * registered SENSITIVE field has a matching key.
 *
 * Pure JVM, state-free, ADVISORY. Every line is redacted NDJSON with
 * `security_boundary: false`; no key, value, path or user data is logged —
 * only counts, writer names and verdict names.
 */
object ConfigAuditRedactionGuard {

    const val TAG = "config-audit-redaction"
    const val POLICY_VERSION = "board21-1"

    const val AUDIT_WRITERS = 4
    const val SECRET_KEY_COUNT = 5
    const val LEAK_SURFACES = 3
    const val MASKED_WRITERS_BEFORE_FIX = 1
    const val SCREEN_RENDERERS = 2
    const val MAX_AUDIT_ROWS = 1000
    const val CONFIG_AUDIT_DB_VERSION = 1
    const val FIXED_WRITERS = 3
    const val FIXED_SURFACES = 3

    enum class Writer { TIMEOUT, BATCH_REJECTED, ROW_REJECTED, APPLIED }
    enum class Leak { NEW_VALUE_CLEARTEXT, OLD_VALUE_CLEARTEXT, REMOVE_SNAPSHOT_CLEARTEXT }
    enum class Verdict { ALL_PATHS_REDACTED, BOUNDARY_PARTIAL, LEAK_PATH_DETECTED, UNKNOWN }
    enum class Risk { READY, DEGRADED, BLOCKED, UNKNOWN }

    data class Decision(
        val verdict: Verdict,
        val risk: Risk,
        val writers: Int,
        val secretKeys: Int,
        val leakSurfaces: Int,
        val maskedWriters: Int,
        val fixedSurfaces: Int,
        val secretKeyAllowListComplete: Boolean,
        val shippable: Boolean,
        val reason: String,
    )

    fun writers(): List<Writer> = Writer.values().toList()
    fun leaks(): List<Leak> = Leak.values().toList()

    fun evaluate(
        allWritersRedacted: Boolean = true,
        secretKeyAllowListComplete: Boolean = false,
    ): Decision {
        val verdict = when {
            !allWritersRedacted -> Verdict.LEAK_PATH_DETECTED
            !secretKeyAllowListComplete -> Verdict.BOUNDARY_PARTIAL
            else -> Verdict.ALL_PATHS_REDACTED
        }
        val risk = when (verdict) {
            Verdict.LEAK_PATH_DETECTED -> Risk.BLOCKED
            Verdict.BOUNDARY_PARTIAL -> Risk.DEGRADED
            Verdict.ALL_PATHS_REDACTED -> Risk.READY
            Verdict.UNKNOWN -> Risk.UNKNOWN
        }
        val reason = when (verdict) {
            Verdict.LEAK_PATH_DETECTED ->
                "three-of-four-audit-writers-persisted-cleartext-secrets"
            Verdict.BOUNDARY_PARTIAL ->
                "all-writers-share-one-redaction-but-the-five-key-allow-list-is-incomplete"
            Verdict.ALL_PATHS_REDACTED -> "every-audit-writer-and-every-key-is-masked"
            Verdict.UNKNOWN -> "no-boundary-requested"
        }
        return Decision(verdict, risk, AUDIT_WRITERS, SECRET_KEY_COUNT,
            LEAK_SURFACES, if (allWritersRedacted) AUDIT_WRITERS else MASKED_WRITERS_BEFORE_FIX,
            if (allWritersRedacted) FIXED_SURFACES else 0,
            secretKeyAllowListComplete, verdict != Verdict.LEAK_PATH_DETECTED, reason)
    }

    fun shipped(): Decision = evaluate()
    fun beforeFix(): Decision = evaluate(allWritersRedacted = false)
    fun withCompleteKeyList(): Decision = evaluate(secretKeyAllowListComplete = true)

    fun line(d: Decision): String = buildString(620) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"risk\":\"").append(d.risk.name.lowercase()).append('"')
        append(",\"audit_writers\":").append(d.writers)
        append(",\"secret_keys\":").append(d.secretKeys)
        append(",\"leak_surfaces\":").append(d.leakSurfaces)
        append(",\"masked_writers\":").append(d.maskedWriters)
        append(",\"fixed_surfaces\":").append(d.fixedSurfaces)
        append(",\"key_allow_list_complete\":").append(d.secretKeyAllowListComplete)
        append(",\"shippable\":").append(d.shippable)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(440) {
        append("{\"audit_writers\":").append(Writer.values().size)
        append(",\"leak_surfaces\":").append(Leak.values().size)
        append(",\"secret_keys\":").append(SECRET_KEY_COUNT)
        append(",\"masked_writers_before_fix\":").append(MASKED_WRITERS_BEFORE_FIX)
        append(",\"screen_renderers\":").append(SCREEN_RENDERERS)
        append(",\"max_audit_rows\":").append(MAX_AUDIT_ROWS)
        append(",\"audit_db_version\":").append(CONFIG_AUDIT_DB_VERSION)
        append(",\"fixed_writers\":").append(FIXED_WRITERS)
        append(",\"fixed_surfaces\":").append(FIXED_SURFACES)
        append(",\"verdicts\":").append(Verdict.values().size)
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
