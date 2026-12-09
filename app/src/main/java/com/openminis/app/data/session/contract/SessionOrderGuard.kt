package com.openminis.app.data.session.contract

/**
 * Message ordering, idempotent upsert and cursor paging (user-sequence board 13).
 *
 * The repo already has a solid Room store: `AppDatabase` v14 with 16 migrations
 * (three of them explicit downgrades), `DatabaseVersionGuard` that refuses a
 * newer on-disk schema, `MessageEntity` with a `(session_id, sort_order)`
 * index and a CASCADE foreign key, `ChatRepository.appendMessage()` that
 * appends only the new row instead of rewriting the whole history, a
 * `SQLiteBlobTooBigException` / CursorWindow row-by-row paging fallback,
 * `interruptedSessionIds()` for crash recovery, `persistTurnError()` with an
 * error carrier, and `CompactMarkerEntity` with `firstKeptSortOrder` /
 * `firstKeptMessageId`. None of that is missing.
 *
 * But ordering is held together by an application-computed integer:
 *
 *  - `ChatDao.nextSortOrder()` is `COALESCE(MAX(sort_order), -1) + 1` — a
 *    read-then-write. Two concurrent writers on the same session can both
 *    read N and both insert at N. The table has no DB-generated `sequence_id`
 *    / `AUTOINCREMENT` (0 hits in the whole data layer).
 *  - `insertMessage` uses `OnConflictStrategy.REPLACE`, i.e. DELETE+INSERT.
 *    A retry of the same id rebuilds the row and loses the original
 *    `createdAt` and `sortOrder`. `OnConflictStrategy.IGNORE` and
 *    `INSERT OR IGNORE` are 0 hits. AgentScope #4389 fixed exactly this with
 *    a DB-generated `sequence_id`, one shared `(created_at, sequence_id)`
 *    ordering for list and cursor pages, and an upsert that *retains* the
 *    original timestamp and sequence. [citation:5][citation:14]
 *  - `observeMessages()` / `loadMessages()` order by `sort_order ASC` alone,
 *    while `loadMessagesPage()` orders by `sort_order ASC, created_at ASC`.
 *    Two different ordering contracts for the same history; ties are
 *    unspecified on the main path. `ProviderConfigDao` already uses the
 *    two-column form, so the inconsistency is visible in the same package.
 *  - Paging is `LIMIT :limit OFFSET :offset`. No `after_seq`, no `has_more`,
 *    no `last_read_message_id`, no keyset cursor (all 0 hits on the session
 *    path). [citation:1][citation:14]
 *
 * This object closes the *decision* gap without touching the Room schema or
 * the DAO signatures: one canonical total order, a collision-aware allocator,
 * an in-place upsert verdict that preserves the original position, and a
 * cursor pager over a canonically sorted list. It is deliberately pure JVM and
 * in-memory; the DAO remains the durable store and is NOT replaced.
 *
 * Every audit line is redacted NDJSON with `security_boundary: false` — no
 * message text, no parts_json, no session id beyond a short prefix.
 */
object SessionOrderGuard {

    const val TAG = "session-order-guard"
    const val POLICY_VERSION = "board13-1"
    const val DEFAULT_PAGE_SIZE = 200
    const val MAX_PAGE_SIZE = 1_000

    enum class Allocate { INSERT, REUSE, COLLISION }
    enum class Upsert { INSERT, UPDATE_IN_PLACE, NO_CHANGE, REJECT_STALE }
    enum class Ordering { CONSISTENT, INCONSISTENT }

    /**
     * One canonical total order: (sortOrder, createdAt, id). The id tie-break
     * is what makes two rows written in the same clock tick deterministic.
     */
    val CANONICAL: Comparator<MessageKey> = Comparator { a, b ->
        when {
            a.sortOrder != b.sortOrder -> a.sortOrder.compareTo(b.sortOrder)
            a.createdAt != b.createdAt -> a.createdAt.compareTo(b.createdAt)
            else -> a.id.compareTo(b.id)
        }
    }

    data class MessageKey(
        val id: String,
        val sortOrder: Int,
        val createdAt: Long,
    )

    data class AllocateVerdict(
        val sessionId: String,
        val decision: Allocate,
        val messageId: String,
        val claimedSortOrder: Int,
        val effectiveSortOrder: Int,
        val reason: String,
        val collisions: Int,
    ) {
        val mayInsert: Boolean get() = decision != Allocate.REUSE
        val mustRetryWithNewSort: Boolean get() = decision == Allocate.COLLISION
    }

    data class UpsertVerdict(
        val sessionId: String,
        val decision: Upsert,
        val messageId: String,
        val preservedSortOrder: Int?,
        val preservedCreatedAt: Long?,
        val reason: String,
    ) {
        val writesRow: Boolean get() = decision == Upsert.INSERT || decision == Upsert.UPDATE_IN_PLACE
        val preservesPosition: Boolean get() = decision == Upsert.UPDATE_IN_PLACE
    }

    data class CursorPage(
        val items: List<MessageKey>,
        val nextCursor: String?,
        val hasMore: Boolean,
        val total: Int,
        val droppedDuplicates: Int,
        val reason: String,
    ) {
        val size: Int get() = items.size
    }

    /** Stable, opaque cursor. No message content ever enters it. */
    fun encodeCursor(k: MessageKey): String =
        "${k.sortOrder}|${k.createdAt}|${k.id.take(64)}"

    fun decodeCursor(raw: String?): MessageKey? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split("|", limit = 3)
        if (parts.size != 3) return null
        val so = parts[0].toIntOrNull() ?: return null
        val at = parts[1].toLongOrNull() ?: return null
        if (parts[2].isEmpty()) return null
        return MessageKey(parts[2], so, at)
    }

    /** A single comparator for both the live list and every page. */
    fun canonicalSorted(rows: Iterable<MessageKey>): List<MessageKey> =
        rows.sortedWith(CANONICAL)

    /**
     * `claimedSortOrder` is what `nextSortOrder()` returned. A different id
     * already occupying that slot means the read-then-write raced; the caller
     * must re-read MAX and retry, not silently insert a tie.
     */
    fun allocate(
        sessionId: String,
        messageId: String,
        claimedSortOrder: Int,
        existing: List<MessageKey>,
    ): AllocateVerdict {
        // Session ids are case-insensitive and whitespace-tolerant everywhere,
        // including the NDJSON audit line.
        val sid = sessionId.trim().lowercase()
        val sameId = existing.firstOrNull { it.id == messageId }
        if (sameId != null) {
            return AllocateVerdict(sid, Allocate.REUSE, messageId,
                claimedSortOrder, sameId.sortOrder,
                "same-id-reuse-original-position", 0)
        }
        val occupied = existing.filter { it.sortOrder == claimedSortOrder }
        if (occupied.isNotEmpty()) {
            val next = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
            return AllocateVerdict(sid, Allocate.COLLISION, messageId,
                claimedSortOrder, next,
                "sort-order-collision-reallocate", occupied.size)
        }
        return AllocateVerdict(sid, Allocate.INSERT, messageId,
            claimedSortOrder, claimedSortOrder, "clean-append", 0)
    }

    /**
     * REPLACE deletes the old row. An idempotent retry of the SAME message
     * must instead keep the original `createdAt` / `sortOrder` and update only
     * the payload in place. A row whose clock is behind the stored one is
     * stale (device clock rollback) and must not be accepted as a new position.
     */
    fun upsert(
        sessionId: String,
        stored: MessageKey?,
        incoming: MessageKey,
        payloadChanged: Boolean = true,
    ): UpsertVerdict {
        if (stored == null) {
            return UpsertVerdict(sessionId, Upsert.INSERT, incoming.id, null, null,
                "new-row-insert")
        }
        if (incoming.createdAt < stored.createdAt) {
            return UpsertVerdict(sessionId, Upsert.REJECT_STALE, incoming.id,
                stored.sortOrder, stored.createdAt, "clock-rollback-rejected")
        }
        if (!payloadChanged) {
            return UpsertVerdict(sessionId, Upsert.NO_CHANGE, incoming.id,
                stored.sortOrder, stored.createdAt, "payload-unchanged")
        }
        return UpsertVerdict(sessionId, Upsert.UPDATE_IN_PLACE, incoming.id,
            stored.sortOrder, stored.createdAt,
            "in-place-update-preserves-timestamp-and-sort-order")
    }

    /** Keyset pagination over a canonically sorted list; OFFSET is not used. */
    fun cursorPage(
        all: List<MessageKey>,
        afterCursor: String? = null,
        limit: Int = DEFAULT_PAGE_SIZE,
    ): CursorPage {
        val n = limit.coerceIn(1, MAX_PAGE_SIZE)
        val seen = HashSet<String>()
        val deduped = ArrayList<MessageKey>(all.size)
        var dropped = 0
        for (r in all) {
            if (!seen.add(r.id)) { dropped++; continue }
            deduped.add(r)
        }
        val sorted = deduped.sortedWith(CANONICAL)
        val after = decodeCursor(afterCursor)
        val start = if (after == null) 0 else {
            var i = 0
            while (i < sorted.size && CANONICAL.compare(sorted[i], after) <= 0) i++
            i
        }
        val end = minOf(start + n, sorted.size)
        val page = sorted.subList(start, end)
        val hasMore = end < sorted.size
        val next = if (hasMore && page.isNotEmpty()) encodeCursor(page.last()) else null
        return CursorPage(page.toList(), next, hasMore, sorted.size, dropped,
            if (after == null) "first-page" else "keyset-continuation")
    }

    /**
     * Turns the two observed ORDER BY strings into an assertable verdict. The
     * main path must use the same tie-break as the paging path.
     */
    fun orderingDiagnosis(primaryOrderBy: String, pagingOrderBy: String): Pair<Ordering, String> {
        fun norm(s: String): String = s.trim().lowercase()
            .replace(Regex("\\s+"), " ")
            .replace("asc", "")
            .replace(Regex("\\s+"), " ")
            .trim()
        val same = norm(primaryOrderBy) == norm(pagingOrderBy)
        return if (same) Ordering.CONSISTENT to "shared-total-order"
        else Ordering.INCONSISTENT to "two-ordering-contracts-tie-unspecified"
    }

    // ---- audit ---------------------------------------------------------------

    fun line(v: AllocateVerdict): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append("-allocate\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"session\":\"").append(esc(v.sessionId.take(16))).append('"')
        append(",\"decision\":\"").append(v.decision.name.lowercase()).append('"')
        append(",\"message\":\"").append(esc(v.messageId.take(16))).append('"')
        append(",\"claimed_sort\":").append(v.claimedSortOrder)
        append(",\"effective_sort\":").append(v.effectiveSortOrder)
        append(",\"collisions\":").append(v.collisions)
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun upsertLine(v: UpsertVerdict): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append("-upsert\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"session\":\"").append(esc(v.sessionId.take(16))).append('"')
        append(",\"decision\":\"").append(v.decision.name.lowercase()).append('"')
        append(",\"message\":\"").append(esc(v.messageId.take(16))).append('"')
        append(",\"preserved_sort\":").append(v.preservedSortOrder ?: -1)
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun pageLine(p: CursorPage): String = buildString(280) {
        append("{\"event\":\"").append(TAG).append("-page\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"size\":").append(p.size)
        append(",\"total\":").append(p.total)
        append(",\"has_more\":").append(p.hasMore)
        append(",\"next_cursor\":").append(if (p.nextCursor != null) "true" else "false")
        append(",\"dropped_duplicates\":").append(p.droppedDuplicates)
        append(",\"reason\":\"").append(esc(p.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun orderingLine(o: Ordering, reason: String): String = buildString(240) {
        append("{\"event\":\"").append(TAG).append("-ordering\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"ordering\":\"").append(o.name.lowercase()).append('"')
        append(",\"reason\":\"").append(esc(reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(200) {
        append("{\"allocate_states\":").append(Allocate.values().size)
        append(",\"upsert_states\":").append(Upsert.values().size)
        append(",\"ordering_states\":").append(Ordering.values().size)
        append(",\"default_page_size\":").append(DEFAULT_PAGE_SIZE)
        append(",\"max_page_size\":").append(MAX_PAGE_SIZE)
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
