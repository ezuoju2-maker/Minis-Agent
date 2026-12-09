package com.openminis.app.config.contract

/**
 * Source-precedence and validation-strictness boundary for the CONFIG SYSTEM
 * (user-sequence board 21 / board21-1).
 *
 * Twelve-factor says config must be strictly separated from code and stored
 * in the environment [citation:7]. Mature CLIs publish an explicit precedence
 * chain (CLI flag > named file > env var > local file > global default) so an
 * override can never be ambiguous [citation:2]; strict loaders reject unknown
 * dotted keys instead of silently dropping a typo [citation:8].
 *
 * What this repo ALREADY has:
 *
 *  - `config/ConfigRegistry` resolves fields and collections by dotted path,
 *    `explainUnknownPath()` gives an actionable error and `ConfigError.UnknownPath`
 *    is a typed rejection — this IS strict unknown-key handling.
 *  - `ConfigSchema` is a sealed type system: Bool / Int(min,max) /
 *    Double(min,max) / Str(maxLength,regex) / StrEnum(cases) / Path /
 *    Optional / Array / Json, with nine `validate()` branches.
 *  - `ConfigBridge.performWriteBatch()` runs the three-step pipeline
 *    `normalize → valueSchema.validate → field.validate` before any write.
 *  - `ConfigAccess` is HIDDEN / READONLY / READWRITE, `ConfigRisk` is
 *    NORMAL / SENSITIVE / DESTRUCTIVE, and `autoApply` gates low-risk writes.
 *  - `ConfigBuiltins` registers 58 fields/collections; 17 `PrefsBoolField`s,
 *    7 collections, and `EnvVarRepository` with `$$name` references keep
 *    secret VALUES out of config documents (the value is a reference, not the
 *    credential) [citation:7].
 *
 * The two real gaps this board addresses:
 *
 *  - **Validation fail-open (FIXED).** `ConfigSchema.Str.validate()` compiled
 *    the schema regex inside `try { Regex(regex) } catch { null }` and then
 *    guarded with `if (re != null && !re.matches(s))`. An uncompilable regex
 *    therefore accepted EVERY string silently. Validation is a hard boundary,
 *    so board 21 makes it fail closed with a typed `ConfigError.InvalidValue`.
 *    (`PrefsStringField` exposes the `regex` parameter but no shipped field
 *    passes one, so this is a latent rather than an active leak — recorded
 *    honestly.)
 *  - **Precedence is implicit (NOT fixed).** Five sources exist
 *    (builtin default, SharedPreferences, Room, env-var reference, CLI write)
 *    but there is no machine-readable precedence table, no schema version or
 *    drift fingerprint [citation:5], and every write uses
 *    `SharedPreferences.edit().apply()` — an async in-memory-then-disk path
 *    with no temp+rename/fsync [citation:9]. A process killed between the
 *    StateFlow update and the disk flush can lose a permission change.
 *
 * Pure JVM, state-free, ADVISORY. Every line is redacted NDJSON with
 * `security_boundary: false`.
 */
object ConfigSourcePrecedenceGuard {

    const val TAG = "config-source-precedence"
    const val POLICY_VERSION = "board21-1"

    const val SOURCE_COUNT = 5
    const val SCHEMA_KIND_COUNT = 9
    const val ACCESS_LEVELS = 3
    const val RISK_LEVELS = 3
    const val REGISTERED_ITEMS = 58
    const val PREFS_BOOL_FIELDS = 17
    const val COLLECTION_COUNT = 7
    const val CONFIG_TEST_FILES = 14
    const val VALIDATION_STEPS = 3
    const val UNKNOWN_PATH_STRICT = true
    const val VALIDATION_FAIL_CLOSED = true
    const val ATOMIC_WRITES = 0

    enum class Source {
        BUILTIN_DEFAULT, SHARED_PREFS, ROOM_DB, ENV_VAR_REFERENCE, CLI_WRITE,
    }

    enum class Verdict { PRECEDENCE_EXPLICIT, PRECEDENCE_IMPLICIT, SOURCE_LOST, UNKNOWN }
    enum class Risk { READY, DEGRADED, BLOCKED, UNKNOWN }

    data class Decision(
        val verdict: Verdict,
        val risk: Risk,
        val sources: Int,
        val schemaKinds: Int,
        val registeredItems: Int,
        val unknownPathStrict: Boolean,
        val validationFailClosed: Boolean,
        val precedencePublished: Boolean,
        val atomicWrites: Int,
        val shippable: Boolean,
        val reason: String,
    )

    fun sources(): List<Source> = Source.values().toList()

    fun evaluate(
        unknownPathStrict: Boolean = true,
        validationFailClosed: Boolean = true,
        precedencePublished: Boolean = false,
    ): Decision {
        val verdict = when {
            !unknownPathStrict || !validationFailClosed -> Verdict.SOURCE_LOST
            !precedencePublished -> Verdict.PRECEDENCE_IMPLICIT
            else -> Verdict.PRECEDENCE_EXPLICIT
        }
        val risk = when (verdict) {
            Verdict.SOURCE_LOST -> Risk.BLOCKED
            Verdict.PRECEDENCE_IMPLICIT -> Risk.DEGRADED
            Verdict.PRECEDENCE_EXPLICIT -> Risk.READY
            Verdict.UNKNOWN -> Risk.UNKNOWN
        }
        val reason = when (verdict) {
            Verdict.SOURCE_LOST -> "a-validation-or-path-boundary-is-open"
            Verdict.PRECEDENCE_IMPLICIT ->
                "validation-is-fail-closed-but-five-sources-have-no-published-precedence"
            Verdict.PRECEDENCE_EXPLICIT -> "every-source-has-a-published-priority"
            Verdict.UNKNOWN -> "no-source-requested"
        }
        return Decision(verdict, risk, SOURCE_COUNT, SCHEMA_KIND_COUNT,
            REGISTERED_ITEMS, unknownPathStrict, validationFailClosed,
            precedencePublished, ATOMIC_WRITES,
            verdict != Verdict.SOURCE_LOST, reason)
    }

    fun shipped(): Decision = evaluate()
    fun beforeFix(): Decision = evaluate(validationFailClosed = false)
    fun withExplicitPrecedence(): Decision = evaluate(precedencePublished = true)
    fun sourceLost(): Decision = evaluate(unknownPathStrict = false)

    fun line(d: Decision): String = buildString(620) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"risk\":\"").append(d.risk.name.lowercase()).append('"')
        append(",\"sources\":").append(d.sources)
        append(",\"schema_kinds\":").append(d.schemaKinds)
        append(",\"registered_items\":").append(d.registeredItems)
        append(",\"unknown_path_strict\":").append(d.unknownPathStrict)
        append(",\"validation_fail_closed\":").append(d.validationFailClosed)
        append(",\"precedence_published\":").append(d.precedencePublished)
        append(",\"atomic_writes\":").append(d.atomicWrites)
        append(",\"shippable\":").append(d.shippable)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(460) {
        append("{\"sources\":").append(Source.values().size)
        append(",\"schema_kinds\":").append(SCHEMA_KIND_COUNT)
        append(",\"access_levels\":").append(ACCESS_LEVELS)
        append(",\"risk_levels\":").append(RISK_LEVELS)
        append(",\"registered_items\":").append(REGISTERED_ITEMS)
        append(",\"prefs_bool_fields\":").append(PREFS_BOOL_FIELDS)
        append(",\"collections\":").append(COLLECTION_COUNT)
        append(",\"config_test_files\":").append(CONFIG_TEST_FILES)
        append(",\"validation_steps\":").append(VALIDATION_STEPS)
        append(",\"unknown_path_strict\":").append(UNKNOWN_PATH_STRICT)
        append(",\"validation_fail_closed\":").append(VALIDATION_FAIL_CLOSED)
        append(",\"atomic_writes\":").append(ATOMIC_WRITES)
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
