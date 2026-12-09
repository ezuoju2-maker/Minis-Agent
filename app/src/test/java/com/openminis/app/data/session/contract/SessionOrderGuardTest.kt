package com.openminis.app.data.session.contract

import com.openminis.app.ProductionSources
import com.openminis.app.data.session.contract.SessionOrderGuard.Allocate
import com.openminis.app.data.session.contract.SessionOrderGuard.CursorPage
import com.openminis.app.data.session.contract.SessionOrderGuard.MessageKey
import com.openminis.app.data.session.contract.SessionOrderGuard.Ordering
import com.openminis.app.data.session.contract.SessionOrderGuard.Upsert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionOrderGuardTest {

    private val G = SessionOrderGuard
    private val T0 = 1_700_000_000_000L

    private fun k(id: String, so: Int, at: Long = T0) = MessageKey(id, so, at)

    // ---- canonical total order ----------------------------------------------

    @Test fun `sort order dominates`() {
        val rows = listOf(k("b", 2), k("a", 1))
        assertEquals(listOf("a", "b"), G.canonicalSorted(rows).map { it.id })
    }

    @Test fun `createdAt breaks a sort order tie`() {
        val rows = listOf(k("b", 1, T0 + 20), k("a", 1, T0 + 10))
        assertEquals(listOf("a", "b"), G.canonicalSorted(rows).map { it.id })
    }

    @Test fun `id breaks a same clock tick tie`() {
        val rows = listOf(k("z", 1, T0), k("a", 1, T0), k("m", 1, T0))
        assertEquals(listOf("a", "m", "z"), G.canonicalSorted(rows).map { it.id })
    }

    @Test fun `canonical order is stable across repeated sorts`() {
        val rows = listOf(k("b", 1, T0), k("a", 1, T0))
        assertEquals(G.canonicalSorted(rows), G.canonicalSorted(rows.reversed()))
    }

    @Test fun `an empty list sorts to empty`() {
        assertTrue(G.canonicalSorted(emptyList()).isEmpty())
    }

    // ---- collision-aware allocation -----------------------------------------

    @Test fun `a clean append is allowed`() {
        val v = G.allocate("s", "m1", 4, emptyList())
        assertEquals(Allocate.INSERT, v.decision)
        assertEquals(4, v.effectiveSortOrder)
        assertEquals("clean-append", v.reason)
        assertTrue(v.mayInsert)
        assertFalse(v.mustRetryWithNewSort)
    }

    @Test fun `the same id reuses its original position`() {
        val v = G.allocate("s", "m1", 9, listOf(k("m1", 3, T0 - 10)))
        assertEquals(Allocate.REUSE, v.decision)
        assertEquals(3, v.effectiveSortOrder)
        assertEquals("same-id-reuse-original-position", v.reason)
        assertFalse(v.mayInsert)
    }

    @Test fun `a different id in the claimed slot is a collision`() {
        val v = G.allocate("s", "m2", 5, listOf(k("m1", 5, T0)))
        assertEquals(Allocate.COLLISION, v.decision)
        assertEquals(1, v.collisions)
        assertEquals(6, v.effectiveSortOrder)
        assertTrue(v.mustRetryWithNewSort)
    }

    @Test fun `reallocation uses max plus one not the claimed slot`() {
        val v = G.allocate("s", "m3", 7, listOf(k("m1", 7, T0), k("m0", 11, T0)))
        assertEquals(Allocate.COLLISION, v.decision)
        assertEquals(12, v.effectiveSortOrder)
    }

    @Test fun `a lower occupied slot does not block a higher claim`() {
        val v = G.allocate("s", "m2", 5, listOf(k("m1", 4, T0)))
        assertEquals(Allocate.INSERT, v.decision)
    }

    @Test fun `multiple occupants are all counted`() {
        val v = G.allocate("s", "m3", 5, listOf(k("m1", 5, T0), k("m2", 5, T0 + 1)))
        assertEquals(2, v.collisions)
    }

    @Test fun `provider keys are case insensitive in the audit line`() {
        val j = org.json.JSONObject(G.line(G.allocate("  Session-A ", "m1", 1, emptyList())))
        assertEquals("session-a", j.getString("session"))
    }

    // ---- idempotent upsert ---------------------------------------------------

    @Test fun `a new row is inserted`() {
        val v = G.upsert("s", null, k("m1", 3, T0))
        assertEquals(Upsert.INSERT, v.decision)
        assertNull(v.preservedCreatedAt)
        assertTrue(v.writesRow)
    }

    @Test fun `a retry keeps the stored sort order and timestamp`() {
        val stored = k("m1", 3, T0 - 5_000)
        val v = G.upsert("s", stored, k("m1", 9, T0))
        assertEquals(Upsert.UPDATE_IN_PLACE, v.decision)
        assertEquals(3, v.preservedSortOrder)
        assertEquals(T0 - 5_000, v.preservedCreatedAt)
        assertTrue(v.preservesPosition)
        assertEquals("in-place-update-preserves-timestamp-and-sort-order", v.reason)
    }

    @Test fun `an unchanged payload is a no op`() {
        val stored = k("m1", 3, T0 - 5_000)
        val v = G.upsert("s", stored, k("m1", 9, T0), payloadChanged = false)
        assertEquals(Upsert.NO_CHANGE, v.decision)
        assertFalse(v.writesRow)
        assertEquals(3, v.preservedSortOrder)
    }

    @Test fun `a clock rollback row is rejected as stale`() {
        val stored = k("m1", 3, T0)
        val v = G.upsert("s", stored, k("m1", 3, T0 - 1))
        assertEquals(Upsert.REJECT_STALE, v.decision)
        assertFalse(v.writesRow)
        assertEquals("clock-rollback-rejected", v.reason)
    }

    @Test fun `an equal timestamp is not stale`() {
        val stored = k("m1", 3, T0)
        assertEquals(Upsert.UPDATE_IN_PLACE, G.upsert("s", stored, k("m1", 3, T0)).decision)
    }

    @Test fun `an upsert line is parseable NDJSON`() {
        val v = G.upsert("s", k("m", 2, T0 - 1), k("m", 2, T0))
        val j = org.json.JSONObject(G.upsertLine(v))
        assertEquals("session-order-guard-upsert", j.getString("event"))
        assertEquals("board13-1", j.getString("policy_version"))
        assertEquals("update_in_place", j.getString("decision"))
        assertEquals(2, j.getInt("preserved_sort"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    // ---- keyset cursor paging ------------------------------------------------

    private fun rows(n: Int, base: Long = T0): List<MessageKey> =
        (0 until n).map { k("m%03d".format(it), it, base + it) }

    @Test fun `first page has the default size and hasMore`() {
        val p = G.cursorPage(rows(250))
        assertEquals(G.DEFAULT_PAGE_SIZE, p.size)
        assertTrue(p.hasMore)
        assertNotNull(p.nextCursor)
        assertEquals("first-page", p.reason)
    }

    @Test fun `a small list has no more pages`() {
        val p = G.cursorPage(rows(5))
        assertEquals(5, p.size)
        assertFalse(p.hasMore)
        assertNull(p.nextCursor)
    }

    @Test fun `second page continues after the cursor without overlap`() {
        val all = rows(250)
        val first = G.cursorPage(all)
        val second = G.cursorPage(all, first.nextCursor)
        assertEquals(50, second.size)
        assertTrue(second.items.none { it.id in first.items.map { f -> f.id } })
        assertEquals("keyset-continuation", second.reason)
    }

    @Test fun `walking all pages covers every row exactly once`() {
        val all = rows(450)
        val seen = LinkedHashSet<String>()
        var cursor: String? = null
        var pages = 0
        do {
            val p = G.cursorPage(all, cursor)
            p.items.forEach { seen.add(it.id) }
            cursor = p.nextCursor
            pages++
        } while (cursor != null)
        assertEquals(450, seen.size)
        assertEquals(3, pages)
    }

    @Test fun `duplicate ids are dropped and counted`() {
        val all = rows(3) + listOf(k("m000", 0, T0))
        val p = G.cursorPage(all)
        assertEquals(3, p.size)
        assertEquals(1, p.droppedDuplicates)
    }

    @Test fun `an unsorted input is canonically ordered in the page`() {
        val all = listOf(k("c", 2, T0), k("a", 0, T0), k("b", 1, T0))
        assertEquals(listOf("a", "b", "c"), G.cursorPage(all).items.map { it.id })
    }

    @Test fun `a cursor round trips`() {
        val key = k("m007", 7, T0 + 7)
        val c = G.encodeCursor(key)
        val back = G.decodeCursor(c)
        assertEquals(key, back)
    }

    @Test fun `a null or blank cursor means start from the beginning`() {
        assertNull(G.decodeCursor(null))
        assertNull(G.decodeCursor(""))
        assertNull(G.decodeCursor("  "))
    }

    @Test fun `a malformed cursor is rejected`() {
        assertNull(G.decodeCursor("abc"))
        assertNull(G.decodeCursor("1|2"))
        assertNull(G.decodeCursor("x|2|m"))
        assertNull(G.decodeCursor("1|2|"))
    }

    @Test fun `a huge limit is clamped`() {
        val p = G.cursorPage(rows(3000), limit = 99_999)
        assertEquals(G.MAX_PAGE_SIZE, p.size)
    }

    @Test fun `a zero limit is raised to one`() {
        assertEquals(1, G.cursorPage(rows(10), limit = 0).size)
    }

    @Test fun `a cursor past the end yields an empty final page`() {
        val all = rows(3)
        val p = G.cursorPage(all, G.encodeCursor(k("zzz", 999, T0 + 999)))
        assertEquals(0, p.size)
        assertFalse(p.hasMore)
    }

    @Test fun `same tick ties keep a stable cursor order`() {
        val all = (0 until 5).map { k("m%02d".format(it), 1, T0) }
        val first = G.cursorPage(all, limit = 2)
        val second = G.cursorPage(all, first.nextCursor, limit = 2)
        val third = G.cursorPage(all, second.nextCursor, limit = 2)
        assertEquals(listOf("m00", "m01", "m02", "m03", "m04"),
            (first.items + second.items + third.items).map { it.id })
    }

    @Test fun `a page line is parseable NDJSON`() {
        val j = org.json.JSONObject(G.pageLine(G.cursorPage(rows(250))))
        assertEquals("session-order-guard-page", j.getString("event"))
        assertEquals(250, j.getInt("total"))
        assertTrue(j.getBoolean("has_more"))
        assertTrue(j.getBoolean("next_cursor"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    // ---- ordering diagnosis --------------------------------------------------

    @Test fun `identical order by strings are consistent`() {
        val (o, r) = G.orderingDiagnosis("ORDER BY sort_order ASC", "order by sort_order asc")
        assertEquals(Ordering.CONSISTENT, o)
        assertEquals("shared-total-order", r)
    }

    @Test fun `the two real DAO order by strings are inconsistent`() {
        val (o, r) = G.orderingDiagnosis(
            "ORDER BY sort_order ASC",
            "ORDER BY sort_order ASC, created_at ASC",
        )
        assertEquals(Ordering.INCONSISTENT, o)
        assertEquals("two-ordering-contracts-tie-unspecified", r)
    }

    @Test fun `an ordering line is parseable NDJSON`() {
        val (o, r) = G.orderingDiagnosis("ORDER BY sort_order ASC",
            "ORDER BY sort_order ASC, created_at ASC")
        val j = org.json.JSONObject(G.orderingLine(o, r))
        assertEquals("session-order-guard-ordering", j.getString("event"))
        assertEquals("inconsistent", j.getString("ordering"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    // ---- audit / source ------------------------------------------------------

    @Test fun `allocate line is parseable NDJSON and has no message text`() {
        val line = G.line(G.allocate("s", "m1", 1, emptyList()))
        val j = org.json.JSONObject(line)
        assertEquals("session-order-guard-allocate", j.getString("event"))
        assertEquals("board13-1", j.getString("policy_version"))
        assertEquals("insert", j.getString("decision"))
        assertEquals(1, j.getInt("claimed_sort"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(line.contains("parts_json"))
        assertFalse(line.contains("\n"))
    }

    @Test fun `audit reports the state machine sizes`() {
        val j = org.json.JSONObject(G.audit())
        assertEquals(3, j.getInt("allocate_states"))
        assertEquals(4, j.getInt("upsert_states"))
        assertEquals(2, j.getInt("ordering_states"))
        assertEquals(200, j.getInt("default_page_size"))
        assertEquals(1000, j.getInt("max_page_size"))
        assertEquals("board13-1", j.getString("policy_version"))
    }

    @Test fun `the guard stays pure JVM`() {
        val s = ProductionSources.read("data/session/contract/SessionOrderGuard.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("val CANONICAL"))
        assertTrue(s.contains("fun allocate("))
        assertTrue(s.contains("fun upsert("))
        assertTrue(s.contains("fun cursorPage("))
        assertTrue(s.contains("fun orderingDiagnosis("))
        assertTrue(s.contains("security_boundary"))
    }

    @Test fun `ChatRepository consumes the guard`() {
        val s = ProductionSources.read("data/repository/ChatRepository.kt")
        assertTrue(s.contains("SessionOrderGuard"))
        assertTrue(s.contains("orderGuard.allocate("))
        assertTrue(s.contains("orderGuard.upsert("))
        assertTrue(s.contains("orderGuard.cursorPage("))
        assertTrue(s.contains("orderGuard.orderingDiagnosis("))
        assertTrue(s.contains("sortOrderOccupants("))
        assertTrue(s.contains("fun fingerprintOf("))
    }

    @Test fun `ChatDao gained the lightweight slot query`() {
        val s = ProductionSources.read("data/db/ChatDao.kt")
        assertTrue(s.contains("data class MessageSlotRow"))
        assertTrue(s.contains("fun sortOrderOccupants("))
        assertTrue(s.contains("ORDER BY sort_order ASC, created_at ASC, id ASC"))
    }
}
