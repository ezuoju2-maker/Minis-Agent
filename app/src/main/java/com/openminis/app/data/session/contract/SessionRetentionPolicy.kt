package com.openminis.app.data.session.contract

/**
 * Board 13 P2-5: a bounded retention / archive / reclaim policy.
 *
 * The repo reclaims orphan rows and files whose parent no longer exists
 * (`OrphanedSessionFiles`, `orphanChildSessionIds()`), and
 * `SessionCheckpoint` bounds its own snapshot to 200 files / 4 MiB. There is
 * no retention policy for old sessions, no WAL KEEP+TRIM style reclamation,
 * no archive-on-compaction child session, and no periodic VACUUM / COMPACT
 * for minis.db. `ChatDao.deleteMessagesAfter()` is an explicit user edit,
 * not retention.
 *
 * This object is a pure decision layer: it never deletes anything. In-use,
 * pinned and running sessions are always PROTECTED regardless of age or size.
 *
 * Pure JVM: no Android, no org.json.
 */
object SessionRetentionPolicy {

    const val TAG = "session-retention-policy"
    const val POLICY_VERSION = "board13-2"
    const val CORPUS_CASES = 1_000
    const val ARCHIVE_AFTER_DAYS = 90
    const val TRIM_AFTER_DAYS = 365
    const val ARCHIVE_MIN_MESSAGES = 40
    const val COMPACT_EVERY_WRITES = 500

    enum class Action { PROTECT, KEEP, ARCHIVE, TRIM, RECLAIM_WAL, VACUUM }

    enum class Protection { NONE, PINNED, RUNNING, ACTIVE_EDIT, IN_USE }

    data class State(
        val sessionId: String,
        val ageDays: Int,
        val messageCount: Int,
        val pinned: Boolean = false,
        val running: Boolean = false,
        val activeEdit: Boolean = false,
        val inUse: Boolean = false,
        val hasCompactMarker: Boolean = false,
        val writesSinceCompact: Int = 0,
    )

    data class Verdict(
        val sessionId: String,
        val action: Action,
        val protection: Protection,
        val archiveDays: Int,
        val reason: String,
    ) {
        val destructive: Boolean get() = action == Action.TRIM
        /** Execution belongs to a background service (board 17), not here. */
        val executesHere: Boolean get() = false
    }

    data class Report(
        val cases: Int,
        val protected: Int,
        val kept: Int,
        val archived: Int,
        val trimmed: Int,
        val walReclaims: Int,
        val vacuums: Int,
        val protectedDestructive: Int,
    ) {
        /** Decision verdicts and maintenance actions are two disjoint totals. */
        val allClassified: Boolean get() = cases == protected + kept + archived + trimmed
        val maintenanceClassified: Boolean get() = cases == walReclaims + vacuums
        val noProtectedDestruction: Boolean get() = protectedDestructive == 0
    }

    fun decide(s: State): Verdict {
        val protection = when {
            s.running -> Protection.RUNNING
            s.activeEdit -> Protection.ACTIVE_EDIT
            s.inUse -> Protection.IN_USE
            s.pinned -> Protection.PINNED
            else -> Protection.NONE
        }
        if (protection != Protection.NONE) {
            return Verdict(s.sessionId, Action.PROTECT, protection, ARCHIVE_AFTER_DAYS,
                "in-use-session-never-trimmed")
        }
        if (s.ageDays >= TRIM_AFTER_DAYS && s.messageCount >= ARCHIVE_MIN_MESSAGES &&
            s.hasCompactMarker) {
            return Verdict(s.sessionId, Action.TRIM, protection, ARCHIVE_AFTER_DAYS,
                "aged-compacted-session-candidate-for-trim")
        }
        if (s.ageDays >= ARCHIVE_AFTER_DAYS && s.messageCount >= ARCHIVE_MIN_MESSAGES) {
            return Verdict(s.sessionId, Action.ARCHIVE, protection, ARCHIVE_AFTER_DAYS,
                "archive-on-compaction-creates-child-session")
        }
        return Verdict(s.sessionId, Action.KEEP, protection, ARCHIVE_AFTER_DAYS,
            "below-retention-threshold")
    }

    fun maintenance(writesSinceCompact: Int): Action =
        if (writesSinceCompact >= COMPACT_EVERY_WRITES) Action.VACUUM
        else Action.RECLAIM_WAL

    /**
     * 1,000 sessions with a deterministic spread of ages, sizes and
     * protections. The invariant under test: no protected session ever gets
     * a destructive verdict, even when it is far past the trim threshold.
     */
    fun corpus(count: Int = CORPUS_CASES): Report {
        var protect = 0; var keep = 0; var archive = 0; var trim = 0
        var wal = 0; var vacuum = 0; var bad = 0
        for (i in 0 until count) {
            val s = State(
                sessionId = "s-$i",
                ageDays = i % 500,
                messageCount = (i * 7) % 200,
                pinned = i % 11 == 0,
                running = i % 13 == 0,
                activeEdit = i % 17 == 0,
                inUse = i % 19 == 0,
                hasCompactMarker = i % 3 == 0,
                writesSinceCompact = (i * 31) % 900,
            )
            val v = decide(s)
            when (v.action) {
                Action.PROTECT -> protect++
                Action.KEEP -> keep++
                Action.ARCHIVE -> archive++
                Action.TRIM -> trim++
                else -> Unit
            }
            if (v.protection != Protection.NONE && v.destructive) bad++
            when (maintenance(s.writesSinceCompact)) {
                Action.VACUUM -> vacuum++
                Action.RECLAIM_WAL -> wal++
                else -> Unit
            }
        }
        return Report(count, protect, keep, archive, trim, wal, vacuum, bad)
    }

    fun line(v: Verdict): String = buildString(300) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"session\":\"").append(v.sessionId.take(16)).append('"')
        append(",\"action\":\"").append(v.action.name.lowercase()).append('"')
        append(",\"protection\":\"").append(v.protection.name.lowercase()).append('"')
        append(",\"archive_after_days\":").append(v.archiveDays)
        append(",\"executes_here\":").append(v.executesHere)
        append(",\"reason\":\"").append(v.reason).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(r: Report = corpus()): String = buildString(300) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"cases\":").append(r.cases)
        append(",\"protected\":").append(r.protected)
        append(",\"kept\":").append(r.kept)
        append(",\"archived\":").append(r.archived)
        append(",\"trim_candidates\":").append(r.trimmed)
        append(",\"wal_reclaims\":").append(r.walReclaims)
        append(",\"vacuums\":").append(r.vacuums)
        append(",\"protected_destructive\":").append(r.protectedDestructive)
        append(",\"no_protected_destruction\":").append(r.noProtectedDestruction)
        append(",\"all_classified\":").append(r.allClassified)
        append(",\"security_boundary\":false")
        append('}')
    }
}
