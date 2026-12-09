package com.openminis.app.diagnostics.contract

/**
 * Redaction boundary for DIAGNOSTICS AND OBSERVABILITY (user-sequence
 * board 20 / board20-1).
 *
 * The repo has four independent redactors, each written for one evidence
 * exit and each with its own rule table:
 *
 *  - `auth/OAuthLogRedaction` — 13 OAuth/URL/JSON secret parameters,
 *    replaced with a length-and-prefix placeholder so a developer can still
 *    correlate two values;
 *  - `crash/CrashLogRedactor` — 11 regexes for provider keys, GitHub tokens,
 *    AWS/Google/Slack identifiers, private-key blocks, bearer headers,
 *    key=value pairs and shell exports, plus a 400-char line cap and a
 *    24 000-char total cap;
 *  - `data/EnvVarRedactor` — exact-value masking of configured environment
 *    variables (minimum match length 5) with an explicit privacy-mode
 *    reminder;
 *  - `observability/TraceRedaction` — 21 sensitive attribute keys dropped
 *    entirely, 27 low-cardinality safe keys kept verbatim, six free-text
 *    patterns, and 32/64/512 caps on the attribute map.
 *
 * Board 20's concrete finding: `crash/CrashFileWriter` ran its stack trace
 * through `CrashLogRedactor.redact()`, but `crash/ExitInfoCollector` wrote
 * `exitinfo-*.log` into the SAME `filesDir/logs/` directory with the platform
 * `description`, an abort message, a resource watermark and up to 256 kB of
 * raw tombstone — none of it redacted. One directory, two crash-evidence
 * writers, one covered and one not. A tombstone routinely carries argv,
 * paths and memory-map names, so a pasted credential could leave the device
 * through the log screen's share action.
 *
 * The fix is deliberately small and behaviour-preserving:
 *  - `CrashLogRedactor.redactUnbounded()` exposes the SAME 11 rules without
 *    the 24 kB truncation (that cap belongs to crash files, not to a report
 *    that already bounds its own tombstone at 256 kB);
 *  - `redact()` now delegates to it, so the two entry points cannot drift;
 *  - `ExitInfoCollector` writes `redactUnbounded(body)` instead of `body`.
 *
 * What is NOT fixed here (recorded as PARTIAL, not hidden): the four rule
 * tables are still independent. TraceRedaction has no rule for the OAuth
 * `code_verifier` / `device_code` / `user_code` family, CrashLogRedactor has
 * no email/phone pattern, and there is no CI gate that asserts every new
 * evidence writer passes through a redactor. Unifying them is a separate
 * increment that must not break the existing redaction tests.
 *
 * Pure JVM, state-free, ADVISORY. Every line is redacted NDJSON with
 * `security_boundary: false`; no secret, token, path or user value is
 * logged — only counts, class names and verdict names.
 */
object RedactionBoundaryGuard {

    const val TAG = "redaction-boundary"
    const val POLICY_VERSION = "board20-1"

    const val REDACTOR_COUNT = 4
    const val EVIDENCE_EXITS = 5
    const val CRASH_RULE_COUNT = 11
    const val TRACE_SENSITIVE_KEY_COUNT = 21
    const val TRACE_SAFE_KEY_COUNT = 27
    const val OAUTH_SECRET_PARAM_COUNT = 13
    const val TRACE_FREE_TEXT_PATTERN_COUNT = 6
    const val ENV_MIN_MATCH_LEN = 5
    const val CRASH_MAX_LINE_CHARS = 400
    const val CRASH_MAX_TOTAL_CHARS = 24_000
    const val MAX_ATTRIBUTES = 32
    const val MAX_KEY_LENGTH = 64
    const val MAX_VALUE_LENGTH = 512
    const val FIXED_LEAK_PATHS = 1

    enum class Redactor {
        OAUTH_LOG, CRASH_LOG, ENV_VAR, TRACE_EXPORT,
    }

    enum class Exit {
        APP_LOG_FILE, TRACE_EXPORT, CRASH_STACK_FILE, EXIT_INFO_REPORT, ENV_VAR_OUTPUT,
    }

    /** The one path board 20 actually closes. */
    enum class LeakPath { EXIT_INFO_UNREDACTED }

    enum class Verdict { BOUNDARY_CLOSED, BOUNDARY_PARTIAL, LEAK_PATH_DETECTED, UNKNOWN }
    enum class Risk { READY, DEGRADED, BLOCKED, UNKNOWN }

    data class Decision(
        val verdict: Verdict,
        val risk: Risk,
        val redactors: Int,
        val exits: Int,
        val crashRules: Int,
        val exitInfoRedacted: Boolean,
        val exitInfoUsesSharedRules: Boolean,
        val fixedLeakPaths: Int,
        val remainingDivergences: Int,
        val shippable: Boolean,
        val reason: String,
    )

    fun redactors(): List<Redactor> = Redactor.values().toList()
    fun exits(): List<Exit> = Exit.values().toList()

    /**
     * `exitInfoRedacted` models the board-20 fix. `false` reproduces the
     * shipped-before state: one crash-evidence writer in `filesDir/logs/`
     * bypassing the shared rules.
     */
    fun evaluate(
        exitInfoRedacted: Boolean = true,
        exitInfoUsesSharedRules: Boolean = true,
        remainingDivergences: Int = 3,
    ): Decision {
        val verdict = when {
            !exitInfoRedacted -> Verdict.LEAK_PATH_DETECTED
            !exitInfoUsesSharedRules -> Verdict.BOUNDARY_PARTIAL
            remainingDivergences > 0 -> Verdict.BOUNDARY_PARTIAL
            else -> Verdict.BOUNDARY_CLOSED
        }
        val risk = when (verdict) {
            Verdict.LEAK_PATH_DETECTED -> Risk.BLOCKED
            Verdict.BOUNDARY_PARTIAL -> Risk.DEGRADED
            Verdict.BOUNDARY_CLOSED -> Risk.READY
            Verdict.UNKNOWN -> Risk.UNKNOWN
        }
        val reason = when (verdict) {
            Verdict.LEAK_PATH_DETECTED ->
                "exit-info-report-bypassed-the-shared-crash-rules"
            Verdict.BOUNDARY_PARTIAL ->
                "leak-path-closed-but-four-rule-tables-remain-independent"
            Verdict.BOUNDARY_CLOSED -> "all-evidence-exits-share-one-rule-table"
            Verdict.UNKNOWN -> "no-boundary-requested"
        }
        return Decision(verdict, risk, REDACTOR_COUNT, EVIDENCE_EXITS,
            CRASH_RULE_COUNT, exitInfoRedacted, exitInfoUsesSharedRules,
            if (exitInfoRedacted) FIXED_LEAK_PATHS else 0,
            remainingDivergences, verdict != Verdict.LEAK_PATH_DETECTED, reason)
    }

    fun shipped(): Decision = evaluate()
    fun beforeFix(): Decision = evaluate(exitInfoRedacted = false)

    fun line(d: Decision): String = buildString(620) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"risk\":\"").append(d.risk.name.lowercase()).append('"')
        append(",\"redactors\":").append(d.redactors)
        append(",\"evidence_exits\":").append(d.exits)
        append(",\"crash_rules\":").append(d.crashRules)
        append(",\"exit_info_redacted\":").append(d.exitInfoRedacted)
        append(",\"exit_info_uses_shared_rules\":").append(d.exitInfoUsesSharedRules)
        append(",\"fixed_leak_paths\":").append(d.fixedLeakPaths)
        append(",\"remaining_divergences\":").append(d.remainingDivergences)
        append(",\"shippable\":").append(d.shippable)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(420) {
        append("{\"redactors\":").append(Redactor.values().size)
        append(",\"evidence_exits\":").append(Exit.values().size)
        append(",\"leak_paths\":").append(LeakPath.values().size)
        append(",\"crash_rules\":").append(CRASH_RULE_COUNT)
        append(",\"trace_sensitive_keys\":").append(TRACE_SENSITIVE_KEY_COUNT)
        append(",\"trace_safe_keys\":").append(TRACE_SAFE_KEY_COUNT)
        append(",\"oauth_secret_params\":").append(OAUTH_SECRET_PARAM_COUNT)
        append(",\"trace_free_text_patterns\":").append(TRACE_FREE_TEXT_PATTERN_COUNT)
        append(",\"env_min_match_len\":").append(ENV_MIN_MATCH_LEN)
        append(",\"crash_max_line_chars\":").append(CRASH_MAX_LINE_CHARS)
        append(",\"crash_max_total_chars\":").append(CRASH_MAX_TOTAL_CHARS)
        append(",\"max_attributes\":").append(MAX_ATTRIBUTES)
        append(",\"max_key_length\":").append(MAX_KEY_LENGTH)
        append(",\"max_value_length\":").append(MAX_VALUE_LENGTH)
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
