package com.openminis.app.backup.contract

/**
 * Board 18 P2: export content classification (pure JVM decision only).
 *
 * The shipped exclusion rules already keep 18 credential sharedprefs and 3
 * database files out of any platform backup. This object adds a user-selectable
 * classification level for session content; the default FULL preserves the
 * current behaviour. `installed_in_exporter=false`.
 *
 * The credential denylist has ONE source of truth:
 * `BackupExtractionPolicy.EXCLUDED_SHAREDPREFS`. Nothing here duplicates it.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object BackupContentPolicy {

    const val TAG = "backup-content-policy"
    const val POLICY_VERSION = "board18-2"
    const val EXCLUDED_SHAREDPREF_COUNT = 18
    const val DATABASE_EXCLUDE_COUNT = 3
    const val SLOTS = 5

    enum class Level { FULL, REDACT_PROMPT, REDACT_BODY, METADATA_ONLY }
    enum class Category { SESSION_META, SESSION_BODY, PROMPT, CREDENTIAL, FILE_TREE }
    enum class Action { WRITE, WRITE_REDACTED, OMIT }

    data class Decision(
        val level: Level,
        val category: Category,
        val action: Action,
        val reason: String,
    ) {
        val writes: Boolean get() = action != Action.OMIT
    }

    /** Credential slots are never in a package, at any level. */
    fun credentialDecision(level: Level = Level.FULL): Decision = Decision(
        level, Category.CREDENTIAL, Action.OMIT,
        "credential-slot-never-exported-single-source-excluded-sharedprefs")

    fun evaluate(level: Level, category: Category): Decision = when {
        category == Category.CREDENTIAL -> credentialDecision(level)
        level == Level.FULL -> Decision(level, category, Action.WRITE,
            "default-full-keeps-current-behaviour")
        level == Level.METADATA_ONLY && category != Category.SESSION_META ->
            Decision(level, category, Action.OMIT, "metadata-only-omits-content")
        level == Level.REDACT_BODY && category == Category.SESSION_BODY ->
            Decision(level, category, Action.WRITE_REDACTED, "body-redacted")
        level == Level.REDACT_BODY && category == Category.PROMPT ->
            Decision(level, category, Action.WRITE_REDACTED, "prompt-redacted-with-body")
        level == Level.REDACT_PROMPT && category == Category.PROMPT ->
            Decision(level, category, Action.WRITE_REDACTED, "prompt-redacted")
        else -> Decision(level, category, Action.WRITE,
            "category-not-restricted-at-this-level")
    }

    /** 4 levels x 5 categories = 20 truth-table rows. */
    fun truthTable(): List<Decision> = Level.values().flatMap { l ->
        Category.values().map { c -> evaluate(l, c) }
    }

    fun denylistIsSingleSource(): Boolean =
        BackupExtractionPolicy.EXCLUDED_SHAREDPREFS.size == EXCLUDED_SHAREDPREF_COUNT &&
            BackupExtractionPolicy.DATABASE_EXCLUDES.size == DATABASE_EXCLUDE_COUNT &&
            BackupExtractionPolicy.EXCLUDED_SHAREDPREF_COUNT == EXCLUDED_SHAREDPREF_COUNT

    fun line(d: Decision = evaluate(Level.REDACT_PROMPT, Category.PROMPT)): String =
        buildString(360) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"level\":\"").append(d.level.name.lowercase()).append('"')
            append(",\"category\":\"").append(d.category.name.lowercase()).append('"')
            append(",\"action\":\"").append(d.action.name.lowercase()).append('"')
            append(",\"reason\":\"").append(d.reason).append('"')
            append(",\"content_in_audit\":false")
            append(",\"installed_in_exporter\":false")
            append(",\"security_boundary\":false")
            append('}')
        }

    fun audit(): String = buildString(420) {
        val t = truthTable()
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"levels\":").append(Level.values().size)
        append(",\"categories\":").append(Category.values().size)
        append(",\"truth_cases\":").append(t.size)
        append(",\"credential_omits\":").append(t.count {
            it.category == Category.CREDENTIAL && it.action == Action.OMIT })
        append(",\"excluded_sharedprefs\":").append(
            BackupExtractionPolicy.EXCLUDED_SHAREDPREFS.size)
        append(",\"database_excludes\":").append(
            BackupExtractionPolicy.DATABASE_EXCLUDES.size)
        append(",\"single_source\":").append(denylistIsSingleSource())
        append(",\"installed_in_exporter\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
