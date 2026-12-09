package com.openminis.app.config.contract

/**
 * Integrity boundary for the CONFIG AUDIT LOG (user-sequence board 21 /
 * board21-1).
 *
 * A config audit should answer "was this record edited afterwards?", not
 * only "who changed a setting". A mature audit is an immutable, versioned
 * history: every change is a new version, rollback itself is a new version,
 * snapshots are stored with credentials redacted, and a stale approval is
 * rejected rather than applied against a changed baseline [citation:4].
 *
 * What this repo ALREADY has: `config/audit/ConfigAuditLog` is a SQLite table
 * with 13 columns (id, at, actor, session_id, scope, key, old_value,
 * new_value, confirmed_at, status, revert_of, caption, readable), a 1 000-row
 * cap, three indexes, a `@Synchronized append()` inside
 * `beginTransactionNonExclusive()`, a `revision` StateFlow, an `onOpen()`
 * migration that adds the `readable` column, and four statuses
 * (APPLIED / REJECTED / TIMEOUT / REVERTED). `ConfigBridge.auditRevert()`
 * writes a compensating entry instead of deleting the original. All of that
 * is kept untouched.
 *
 * Six surfaces nevertheless make the log MUTABLE and therefore unverifiable:
 *
 *  1. `clearAll()` — `DELETE FROM config_audit` with no tombstone;
 *  2. `markReverted(id)` — an in-place `UPDATE ... SET status = 'REVERTED'`;
 *  3. `append()` — `insertWithOnConflict(..., CONFLICT_REPLACE)`, so a reused
 *     id silently overwrites a prior row;
 *  4. the rolling `DELETE ... NOT IN (... LIMIT 1000)` prunes old evidence;
 *  5. `onUpgrade()` is an empty body and `onDowngrade()` is a no-op;
 *  6. there is no hash chain, sequence continuity check or detached anchor.
 *
 * Board 04 already shipped `observability/AuditChain` — SHA-256 `prev_hash`
 * / `seq`, `resume()`, `heartbeat()`, `verify()` reporting hash-mismatch /
 * prev-hash-mismatch / seq-gap / missing-hash — but it is wired to
 * `installEventSink()` and `events.jsonl` ONLY. `docs/observability.md`
 * records "Config audit is not chained" as a Known gap, and board 20 kept it
 * as an ABSENT row. Board 21 makes the whole matrix machine-readable; it does
 * NOT retrofit a chain onto the SQLite table (that needs a schema migration
 * and a verifier that works from any copy, not a half-applied change).
 *
 * Pure JVM, state-free, ADVISORY. Every line is redacted NDJSON with
 * `security_boundary: false`.
 */
object ConfigIntegrityGuard {

    const val TAG = "config-audit-integrity"
    const val POLICY_VERSION = "board21-1"

    const val MUTABLE_SURFACES = 6
    const val AUDIT_COLUMNS = 13
    const val MAX_AUDIT_ROWS = 1000
    const val AUDIT_INDEXES = 3
    const val AUDIT_STATUSES = 4
    const val DB_VERSION = 1
    const val CHAINED_SINKS = 1
    const val CONFIG_CHAINED_SINKS = 0
    const val VERIFIER_CHECKS = 5

    enum class Surface {
        CLEAR_ALL, MARK_REVERTED, CONFLICT_REPLACE, ROLLING_PRUNE,
        EMPTY_ON_UPGRADE, NO_HASH_CHAIN,
    }

    enum class Verdict { CHAINED_AUDIT, MUTABLE_AUDIT, UNKNOWN }
    enum class Risk { READY, DEGRADED, UNKNOWN }

    data class Decision(
        val verdict: Verdict,
        val risk: Risk,
        val mutableSurfaces: Int,
        val auditColumns: Int,
        val maxRows: Int,
        val chainedSinks: Int,
        val configChainedSinks: Int,
        val verifierChecks: Int,
        val shippable: Boolean,
        val reason: String,
    )

    fun surfaces(): List<Surface> = Surface.values().toList()

    fun evaluate(configChained: Boolean = false): Decision {
        val verdict = if (configChained) Verdict.CHAINED_AUDIT else Verdict.MUTABLE_AUDIT
        val risk = if (configChained) Risk.READY else Risk.DEGRADED
        val reason = if (configChained)
            "config-audit-records-are-hash-chained-and-verifiable-from-any-copy"
        else
            "six-mutable-surfaces-and-the-board04-chain-is-wired-only-to-events-jsonl"
        return Decision(verdict, risk, if (configChained) 0 else MUTABLE_SURFACES,
            AUDIT_COLUMNS, MAX_AUDIT_ROWS, CHAINED_SINKS,
            if (configChained) 1 else 0, VERIFIER_CHECKS, true, reason)
    }

    fun shipped(): Decision = evaluate()
    fun withChain(): Decision = evaluate(configChained = true)

    fun line(d: Decision): String = buildString(600) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"risk\":\"").append(d.risk.name.lowercase()).append('"')
        append(",\"mutable_surfaces\":").append(d.mutableSurfaces)
        append(",\"audit_columns\":").append(d.auditColumns)
        append(",\"max_rows\":").append(d.maxRows)
        append(",\"board04_chained_sinks\":").append(d.chainedSinks)
        append(",\"config_chained_sinks\":").append(d.configChainedSinks)
        append(",\"verifier_checks\":").append(d.verifierChecks)
        append(",\"shippable\":").append(d.shippable)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(440) {
        append("{\"mutable_surfaces\":").append(Surface.values().size)
        append(",\"audit_columns\":").append(AUDIT_COLUMNS)
        append(",\"max_audit_rows\":").append(MAX_AUDIT_ROWS)
        append(",\"audit_indexes\":").append(AUDIT_INDEXES)
        append(",\"audit_statuses\":").append(AUDIT_STATUSES)
        append(",\"audit_db_version\":").append(DB_VERSION)
        append(",\"board04_chained_sinks\":").append(CHAINED_SINKS)
        append(",\"config_chained_sinks\":").append(CONFIG_CHAINED_SINKS)
        append(",\"verifier_checks\":").append(VERIFIER_CHECKS)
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
