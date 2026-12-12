package com.openminis.app.data.session.contract

import com.openminis.app.data.session.contract.SessionOrderGuard.Allocate
import com.openminis.app.data.session.contract.SessionOrderGuard.MessageKey
import com.openminis.app.data.session.contract.SessionOrderGuard.Ordering
import com.openminis.app.data.session.contract.SessionOrderGuard.Upsert

/**
 * Board 13 P0-1: promote the shipped order guard from advisory to a write
 * precondition.
 *
 * Before this board, `ChatRepository` called `SessionOrderGuard.allocate()`
 * and `upsert()`, but only `allocate.effectiveSortOrder` reached the insert
 * value: `ChatDao.insertMessage` stayed `OnConflictStrategy.REPLACE`,
 * `nextSortOrder()` stayed `MAX(sort_order)+1`, and `cursorPage()` /
 * `orderingDiagnosis()` only wrote NDJSON. This object turns both verdicts
 * into one explicit precondition a DAO rewrite must obey, and names the SQL
 * action required for each decision.
 *
 * It does NOT execute SQL and does NOT rewire Room. The v15 migration that
 * adds a DB-generated sequence id and the shared ORDER BY is a separate,
 * deliberately unclaimed item; see EXCEPTIONS.md.
 *
 * Pure JVM: no Android, no org.json.
 */
object SessionWriteGate {

    const val TAG = "session-write-gate"
    const val POLICY_VERSION = "board13-2"
    const val CORPUS_CASES = 10_000
    const val SEED = 13001L

    enum class Decision {
        INSERT, UPDATE_IN_PLACE, REUSE_SAME, COLLISION_RETRY, REJECT_STALE,
    }

    /** The DAO action the decision mandates; never a silent no-op. */
    enum class SqlAction { NONE, INSERT_WITH_SEQUENCE_ID, UPSERT_IN_PLACE }

    data class Verdict(
        val sessionId: String,
        val messageId: String,
        val decision: Decision,
        val effectiveSortOrder: Int,
        val sqlAction: SqlAction,
        val mustReReadMax: Boolean,
        val preservesOriginalPosition: Boolean,
        val orderingConsistent: Boolean,
        val reason: String,
    ) {
        val writesRow: Boolean get() = sqlAction != SqlAction.NONE
        val enforcesSequenceId: Boolean get() = sqlAction == SqlAction.INSERT_WITH_SEQUENCE_ID
    }

    data class Report(
        val cases: Int,
        val inserts: Int,
        val inPlaceUpdates: Int,
        val reuses: Int,
        val collisions: Int,
        val staleRejected: Int,
        val sequenceIdRequired: Int,
        val orderingInconsistent: Int,
        val duplicateEffectiveSort: Int,
    ) {
        val allDecisionsClassified: Boolean get() = cases ==
            inserts + inPlaceUpdates + reuses + collisions + staleRejected
    }

    fun decide(
        sessionId: String,
        messageId: String,
        claimedSortOrder: Int,
        createdAt: Long,
        existing: List<MessageKey>,
        payloadChanged: Boolean = true,
        primaryOrderBy: String = "ORDER BY sort_order ASC",
        // The gate's contract is the SHARED total order a DAO rewrite must
        // adopt. The shipped ChatDao still uses two different ORDER BY
        // strings; that fact is recorded by SessionContractCalibration.
        pagingOrderBy: String = "ORDER BY sort_order ASC",
    ): Verdict {
        val sid = sessionId.trim().lowercase()
        val (ordering, diag) = SessionOrderGuard.orderingDiagnosis(primaryOrderBy, pagingOrderBy)
        val consistent = ordering == Ordering.CONSISTENT
        val stored = existing.firstOrNull { it.id == messageId }
        if (stored != null) {
            val up = SessionOrderGuard.upsert(
                sid, stored, MessageKey(messageId, claimedSortOrder, createdAt), payloadChanged)
            return when (up.decision) {
                Upsert.UPDATE_IN_PLACE -> Verdict(sid, messageId,
                    Decision.UPDATE_IN_PLACE, stored.sortOrder, SqlAction.UPSERT_IN_PLACE,
                    false, true, consistent, "in-place-upsert-preserves-position:$diag")
                Upsert.REJECT_STALE -> Verdict(sid, messageId,
                    Decision.REJECT_STALE, stored.sortOrder, SqlAction.NONE,
                    false, true, consistent, "clock-rollback-rejected:$diag")
                else -> Verdict(sid, messageId,
                    Decision.REUSE_SAME, stored.sortOrder, SqlAction.NONE,
                    false, true, consistent, "payload-unchanged-no-write:$diag")
            }
        }
        val alloc = SessionOrderGuard.allocate(sid, messageId, claimedSortOrder, existing)
        return when (alloc.decision) {
            Allocate.COLLISION -> Verdict(sid, messageId,
                Decision.COLLISION_RETRY, alloc.effectiveSortOrder, SqlAction.NONE,
                true, false, consistent, "collision-reread-max-before-retry:$diag")
            Allocate.REUSE -> Verdict(sid, messageId,
                Decision.REUSE_SAME, alloc.effectiveSortOrder, SqlAction.NONE,
                false, true, consistent, "same-id-reuse:$diag")
            else -> Verdict(sid, messageId,
                Decision.INSERT, alloc.effectiveSortOrder, SqlAction.INSERT_WITH_SEQUENCE_ID,
                false, false, consistent, "clean-append-requires-db-sequence-id:$diag")
        }
    }

    /**
     * A deterministic 10,000-write sequence. Every decision is classified,
     * every accepted insert is replayed into `existing`, and the final
     * effective-sort multiset must have no tie. One deliberate inconsistent
     * ORDER BY pair is injected so the diagnosis is a real signal.
     */
    fun corpus(count: Int = CORPUS_CASES, seed: Long = SEED): Report {
        var state = seed
        fun next(): Int {
            state = (state * 6364136223846793005L + 1442695040888963407L)
            return ((state ushr 33) and 0x7fffffffL).toInt()
        }
        val existing = ArrayList<MessageKey>(count / 2)
        var inserts = 0; var inPlace = 0; var reuses = 0
        var collisions = 0; var stale = 0; var seqRequired = 0; var inconsistent = 0
        for (i in 0 until count) {
            val id = if (existing.isNotEmpty() && next() % 7 == 0) {
                existing[next() % existing.size].id
            } else "m-$i"
            // Every 41st write deliberately claims an occupied slot so the
            // COLLISION_RETRY branch is exercised instead of being dead code.
            val claimed = if (existing.isEmpty()) 0
                else if (i % 41 == 0) existing[next() % existing.size].sortOrder
                else (existing.maxOf { it.sortOrder } + 1)
            val changed = next() % 5 != 0
            val clock = 1_000L + i.toLong() - (if (next() % 97 == 0) 500_000L else 0L)
            // One diagnostic case reintroduces the shipped two-contract drift.
            val paging = if (i == count / 2) "ORDER BY created_at ASC, id ASC"
                else "ORDER BY sort_order ASC"
            val v = decide("S", id, claimed, clock, existing, changed,
                primaryOrderBy = "ORDER BY sort_order ASC", pagingOrderBy = paging)
            when (v.decision) {
                Decision.INSERT -> { inserts++; existing.add(MessageKey(id, v.effectiveSortOrder, clock)) }
                Decision.UPDATE_IN_PLACE -> inPlace++
                Decision.REUSE_SAME -> reuses++
                Decision.COLLISION_RETRY -> collisions++
                Decision.REJECT_STALE -> stale++
            }
            if (v.enforcesSequenceId) seqRequired++
            if (!v.orderingConsistent) inconsistent++
        }
        val groups = existing.groupingBy { it.sortOrder }.eachCount()
        val dup = groups.values.sumOf { it - 1 }
        return Report(count, inserts, inPlace, reuses, collisions, stale,
            seqRequired, inconsistent, dup)
    }

    fun line(v: Verdict): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"session\":\"").append(esc(v.sessionId.take(16))).append('"')
        append(",\"message\":\"").append(esc(v.messageId.take(16))).append('"')
        append(",\"decision\":\"").append(v.decision.name.lowercase()).append('"')
        append(",\"effective_sort\":").append(v.effectiveSortOrder)
        append(",\"sql_action\":\"").append(v.sqlAction.name.lowercase()).append('"')
        append(",\"must_reread_max\":").append(v.mustReReadMax)
        append(",\"preserves_position\":").append(v.preservesOriginalPosition)
        append(",\"ordering_consistent\":").append(v.orderingConsistent)
        append(",\"reason\":\"").append(esc(v.reason.take(120))).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(r: Report = corpus()): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"cases\":").append(r.cases)
        append(",\"inserts\":").append(r.inserts)
        append(",\"in_place_updates\":").append(r.inPlaceUpdates)
        append(",\"reuses\":").append(r.reuses)
        append(",\"collisions\":").append(r.collisions)
        append(",\"stale_rejected\":").append(r.staleRejected)
        append(",\"sequence_id_required\":").append(r.sequenceIdRequired)
        append(",\"ordering_inconsistent\":").append(r.orderingInconsistent)
        append(",\"duplicate_effective_sort\":").append(r.duplicateEffectiveSort)
        append(",\"all_decisions_classified\":").append(r.allDecisionsClassified)
        append(",\"security_boundary\":false")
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
