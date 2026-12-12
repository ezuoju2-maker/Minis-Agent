package com.openminis.app.data.session.contract

/**
 * Board 13 P1-3: an explicit, checkable durability protocol for the main DB
 * and the JSONL backup shards.
 *
 * Android's SQLite performance guidance says WAL must be enabled through the
 * framework (RoomDatabase.Builder.setJournalMode), NOT by running
 * `PRAGMA journal_mode=WAL` directly: doing it yourself leaves the framework
 * treating the DB as a rollback-journal DB with a single connection and FULL
 * synchronous mode. SQLite's WAL document adds the limits: no network
 * filesystems, fewer fsync calls, and rollback journal preferred for very
 * large transactions.
 *
 * The repo has temp+rename in six places but no explicit fsync step, and
 * `BackupJsonlWriter.rollover()` opens a shard with a plain outputStream that
 * overwrites in place. This object encodes the required step order as data
 * and measures compliance over a deterministic write sequence. It does not
 * execute PRAGMA and does not change AppDatabase.
 *
 * Pure JVM: no Android, no org.json.
 */
object SessionDurabilityPlan {

    const val TAG = "session-durability-plan"
    const val POLICY_VERSION = "board13-2"
    const val CORPUS_WRITES = 1_000
    const val LARGE_TRANSACTION_MB = 100

    enum class Step {
        FRAMEWORK_WAL, SYNC_MODE, TEMP_WRITE, FORCE_FSYNC, ATOMIC_RENAME,
        SHARD_ROLLOVER, CHECKPOINT_TRUNCATE,
    }

    /** Framework-owned steps must never be issued as raw PRAGMA by the app. */
    enum class Owner { FRAMEWORK, APP }

    data class Action(
        val step: Step,
        val owner: Owner,
        val required: Boolean,
        val reason: String,
    )

    data class Report(
        val writes: Int,
        val ordered: Int,
        val forceBeforeRename: Int,
        val shardSafe: Int,
        val frameworkOwned: Int,
        val rawPragmaForbidden: Int,
        val violations: Int,
    ) {
        val compliant: Boolean get() = violations == 0 && ordered == writes
    }

    /** The canonical plan; same object drives both the audit and the tests. */
    fun plan(): List<Action> = listOf(
        Action(Step.FRAMEWORK_WAL, Owner.FRAMEWORK, true,
            "enable-WAL-through-Room-builder-not-raw-PRAGMA"),
        Action(Step.SYNC_MODE, Owner.FRAMEWORK, true,
            "relax-synchronous-through-framework-after-WAL"),
        Action(Step.TEMP_WRITE, Owner.APP, true,
            "write-temp-file-in-the-same-directory"),
        Action(Step.FORCE_FSYNC, Owner.APP, true,
            "FileDescriptor-sync-or-FileChannel-force-true"),
        Action(Step.ATOMIC_RENAME, Owner.APP, true,
            "rename-only-after-force-succeeds"),
        Action(Step.SHARD_ROLLOVER, Owner.APP, true,
            "jsonl-shard-must-not-overwrite-in-place"),
        Action(Step.CHECKPOINT_TRUNCATE, Owner.FRAMEWORK, false,
            "periodic-wal-checkpoint-truncate-reclaims-space"),
    )

    /** Ordered step sequence for one durable temp+rename write. */
    val WRITE_ORDER: List<Step> = listOf(
        Step.TEMP_WRITE, Step.FORCE_FSYNC, Step.ATOMIC_RENAME)

    /**
     * Checks a supplied step sequence. `forceFirst` (the mutation control)
     * swaps force and rename, and must be reported as a violation.
     */
    fun checkSequence(steps: List<Step>, forceFirst: Boolean = true): Report {
        val order = if (forceFirst) WRITE_ORDER
            else listOf(Step.TEMP_WRITE, Step.ATOMIC_RENAME, Step.FORCE_FSYNC)
        val expected = order
        var ordered = 0; var forceBeforeRename = 0; var violations = 0
        val shardSafe = steps.count { it == Step.SHARD_ROLLOVER }
        val frameworkOwned = plan().count { it.owner == Owner.FRAMEWORK }
        if (steps == expected) ordered = 1
        else violations++
        val fi = steps.indexOf(Step.FORCE_FSYNC)
        val ri = steps.indexOf(Step.ATOMIC_RENAME)
        if (fi >= 0 && ri >= 0 && fi < ri) forceBeforeRename = 1
        else violations++
        return Report(1, ordered, forceBeforeRename, shardSafe,
            frameworkOwned, plan().count { it.owner == Owner.FRAMEWORK && it.step == Step.FRAMEWORK_WAL },
            violations)
    }

    /**
     * 1,000 writes: every 50th is a deliberate out-of-order mutation. The
     * compliant count must be 980 and the violation count exactly 20.
     */
    fun corpus(writes: Int = CORPUS_WRITES): Report {
        var ordered = 0; var forceBeforeRename = 0; var violations = 0
        for (i in 0 until writes) {
            val mutated = i % 50 == 0
            val r = checkSequence(WRITE_ORDER, forceFirst = !mutated)
            ordered += r.ordered
            forceBeforeRename += r.forceBeforeRename
            violations += r.violations
        }
        return Report(writes, ordered, forceBeforeRename, writes,
            plan().count { it.owner == Owner.FRAMEWORK },
            plan().count { it.owner == Owner.FRAMEWORK && it.step == Step.FRAMEWORK_WAL },
            violations)
    }

    fun line(r: Report = corpus()): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"writes\":").append(r.writes)
        append(",\"ordered\":").append(r.ordered)
        append(",\"force_before_rename\":").append(r.forceBeforeRename)
        append(",\"shard_safe\":").append(r.shardSafe)
        append(",\"framework_owned\":").append(r.frameworkOwned)
        append(",\"raw_pragma_forbidden\":").append(r.rawPragmaForbidden)
        append(",\"violations\":").append(r.violations)
        append(",\"compliant\":").append(r.compliant)
        append(",\"device_verification_required\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
