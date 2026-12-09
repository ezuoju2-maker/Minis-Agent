package com.openminis.app.backup.contract

/**
 * Restore-consistency policy (user-sequence board 18).
 *
 * The single most dangerous latent bug in this area is copying a live
 * WAL-mode SQLite database: the `-wal` / `-shm` sidecars may hold committed
 * rows that are not in the main file, so a three-file copy produces a torn,
 * unrestorable archive [citation:6][citation:16][citation:25]. This app
 * **structurally cannot hit that bug**: `BackupExporter` serializes Room
 * content into versioned JSONL plus a file tree, and `BackupImporter`
 * rebuilds rows through `ChatDao` inside `db.withTransaction { }`. It never
 * `File.copy`s `minis.db`. That is worth stating before listing gaps.
 *
 * What the repo ALREADY does, in order:
 *
 *  1. `BackupPackageReader.verifyIntegrity(manifest)` runs BEFORE any write,
 *     and its failures land in `CategoryReport.integrityFailed`
 *     [citation:6].
 *  2. Four category-scoped `db.withTransaction { }` blocks (chats,
 *     providers, env vars, MCP) make each category atomic.
 *  3. On `CancellationException` it deletes newly inserted sessions left
 *     without messages under `NonCancellable`, so a cancelled restore does
 *     not leave ghost chats.
 *  4. After chats, `PRAGMA wal_checkpoint(TRUNCATE)` quiesces the WAL and
 *     any failure is logged but does not fail the restore.
 *  5. `BackupCredentialRestore` decides per slot whether a backup value may
 *     overwrite a local one (API keys vs OAuth, `replaceLogin`,
 *     `oauthNeedsReauth()`).
 *
 * Two things are MISSING, and board 18 closes one of them for real:
 *
 *  - **No export-side verify-by-reopen.** The strongest form of the rule is
 *    "a backup that was not re-opened did not succeed" [citation:6]. Here
 *    `verifyIntegrity()` is performed by the CONSUMER at import time, which
 *    is a genuine compensating control but is not the same as the producer
 *    proving its own archive before reporting success. `VACUUM INTO`,
 *    `PRAGMA integrity_check` and a reopened-archive probe are **0 hits**.
 *  - **No post-restore rebuilding of device-bound state.** Alarms are not
 *    part of the backup package: `AlarmManager` registrations are wiped on
 *    reboot / update and must be re-armed from the restored store
 *    [citation:9][citation:19][citation:28]. Boards 16/17 already re-arm on
 *    cold start, BOOT_COMPLETED, MY_PACKAGE_REPLACED and the four clock /
 *    locale broadcasts — but NOT after an in-app restore, even though the
 *    restore rewrites the scheduled-task store. Board 18 REALLY wires
 *    `ScheduledTaskManager.rescheduleAll()` into `BackupViewModel`'s
 *    successful restore path and emits a verdict for it.
 *
 * Pure JVM, state-free. Every line is redacted NDJSON with
 * `security_boundary: false`; no backup label, prompt, credential or session
 * id is logged.
 */
object BackupRestoreConsistencyGuard {

    const val TAG = "backup-restore-consistency"
    const val POLICY_VERSION = "board18-1"

    const val WAL_CHECKPOINT = "PRAGMA wal_checkpoint(TRUNCATE)"
    const val CATEGORY_TRANSACTION_COUNT = 4
    const val CONSUMER_VERIFY = "BackupPackageReader.verifyIntegrity(manifest)"
    const val MISSING_PRODUCER_VERIFY = "verify-by-reopen"

    enum class Stage {
        MANIFEST_VERIFY, CATEGORY_TRANSACTION, CANCELLATION_ROLLBACK,
        WAL_CHECKPOINT, PRODUCER_REOPEN_VERIFY, POST_RESTORE_REARM,
    }

    enum class Risk { READY, DEGRADED, BLOCKED, UNKNOWN }
    enum class Verdict { CONSISTENT, CONSISTENT_WITH_GAPS, REFUSE, NOOP }
    enum class Gap {
        PRODUCER_REOPEN_VERIFY, VACUUM_INTO, INTEGRITY_CHECK_PRAGMA,
        SQLITE_BACKUP_API, FCM_TOKEN_REGENERATION, PUSH_TOKEN_REARM,
        ADB_BACKUP_TEST, D2D_DEVICE_TEST, RESTORE_SLO,
    }

    data class Decision(
        val verdict: Verdict,
        val risk: Risk,
        val stages: List<Stage>,
        val manifestVerified: Boolean,
        val transactional: Boolean,
        val cancellationRollback: Boolean,
        val walQuiesced: Boolean,
        val producerReopened: Boolean,
        val alarmsRearmed: Boolean,
        val deviceTokensRegenerated: Boolean,
        val gaps: List<Gap>,
        val reason: String,
    ) {
        val writable: Boolean get() = verdict != Verdict.REFUSE && risk != Risk.BLOCKED
    }

    fun stages(): List<Stage> = Stage.values().toList()
    fun gaps(): List<Gap> = Gap.values().toList()

    /**
     * `producerReopened = false` is the SHIPPED state; `alarmsRearmed = true`
     * is the board-18 wiring. `deviceTokensRegenerated` stays false: the app
     * does not use FCM, but the decision is recorded rather than assumed.
     */
    fun evaluate(
        manifestVerified: Boolean = true,
        transactional: Boolean = true,
        cancellationRollback: Boolean = true,
        walQuiesced: Boolean = true,
        producerReopened: Boolean = false,
        alarmsRearmed: Boolean = true,
        deviceTokensRegenerated: Boolean = false,
        integrityFailures: Int = 0,
    ): Decision {
        val active = mutableListOf<Stage>()
        if (manifestVerified) active += Stage.MANIFEST_VERIFY
        if (transactional) active += Stage.CATEGORY_TRANSACTION
        if (cancellationRollback) active += Stage.CANCELLATION_ROLLBACK
        if (walQuiesced) active += Stage.WAL_CHECKPOINT
        if (producerReopened) active += Stage.PRODUCER_REOPEN_VERIFY
        if (alarmsRearmed) active += Stage.POST_RESTORE_REARM

        val gaps = mutableListOf<Gap>()
        if (!producerReopened) gaps += listOf(
            Gap.PRODUCER_REOPEN_VERIFY, Gap.VACUUM_INTO,
            Gap.INTEGRITY_CHECK_PRAGMA, Gap.SQLITE_BACKUP_API)
        if (!deviceTokensRegenerated) gaps += listOf(
            Gap.FCM_TOKEN_REGENERATION, Gap.PUSH_TOKEN_REARM)
        gaps += listOf(Gap.ADB_BACKUP_TEST, Gap.D2D_DEVICE_TEST, Gap.RESTORE_SLO)

        val verdict = when {
            integrityFailures > 0 || !manifestVerified || !transactional ->
                Verdict.REFUSE
            !producerReopened -> Verdict.CONSISTENT_WITH_GAPS
            else -> Verdict.CONSISTENT
        }
        val risk = when (verdict) {
            Verdict.REFUSE -> Risk.BLOCKED
            Verdict.CONSISTENT_WITH_GAPS -> Risk.DEGRADED
            Verdict.CONSISTENT -> Risk.READY
            Verdict.NOOP -> Risk.UNKNOWN
        }
        val reason = when (verdict) {
            Verdict.REFUSE -> "manifest-or-transaction-integrity-failed"
            Verdict.CONSISTENT_WITH_GAPS ->
                "consumer-side-verify-integrity-compensates-missing-producer-reopen"
            Verdict.CONSISTENT -> "archive-reopened-and-all-stages-satisfied"
            Verdict.NOOP -> "no-restore-requested"
        }
        return Decision(verdict, risk, active, manifestVerified, transactional,
            cancellationRollback, walQuiesced, producerReopened, alarmsRearmed,
            deviceTokensRegenerated, gaps, reason)
    }

    /** The shipped state after board 18's restore-path wiring. */
    fun shipped(): Decision = evaluate()

    /** A refused restore: e.g. `verifyIntegrity` reported failures. */
    fun refused(failures: Int): Decision =
        evaluate(integrityFailures = failures.coerceAtLeast(1))

    fun line(d: Decision): String = buildString(620) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"risk\":\"").append(d.risk.name.lowercase()).append('"')
        append(",\"stages\":").append(d.stages.size)
        append(",\"stage_names\":\"").append(esc(
            d.stages.joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"manifest_verified\":").append(d.manifestVerified)
        append(",\"transactional\":").append(d.transactional)
        append(",\"cancellation_rollback\":").append(d.cancellationRollback)
        append(",\"wal_quiesced\":").append(d.walQuiesced)
        append(",\"producer_reopened\":").append(d.producerReopened)
        append(",\"alarms_rearmed\":").append(d.alarmsRearmed)
        append(",\"device_tokens_regenerated\":").append(d.deviceTokensRegenerated)
        append(",\"gaps\":").append(d.gaps.size)
        append(",\"gap_names\":\"").append(esc(
            d.gaps.joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"writable\":").append(d.writable)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(280) {
        append("{\"stages\":").append(Stage.values().size)
        append(",\"risks\":").append(Risk.values().size)
        append(",\"verdicts\":").append(Verdict.values().size)
        append(",\"gaps\":").append(Gap.values().size)
        append(",\"category_transactions\":").append(CATEGORY_TRANSACTION_COUNT)
        append(",\"wal_checkpoint\":\"").append(esc(WAL_CHECKPOINT)).append('"')
        append(",\"consumer_verify\":\"").append(esc(CONSUMER_VERIFY)).append('"')
        append(",\"missing_producer_verify\":\"")
            .append(MISSING_PRODUCER_VERIFY).append('"')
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
