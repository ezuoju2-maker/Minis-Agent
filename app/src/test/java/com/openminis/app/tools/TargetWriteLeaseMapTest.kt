package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** The batch map must be exactly equivalent to the per-slot hook, cheaply. */
class TargetWriteLeaseMapTest {

    private fun call(i: Int, target: String, write: Boolean) =
        TargetWriteLease.Call("id-$i", if (write) "file_write" else "file_read", target, write)

    @Test
    fun `a same-target write chain is serialised`() {
        val calls = listOf(call(0, "/a", true), call(1, "/a", true), call(2, "/a", false))
        val map = TargetWriteLease.predecessorMap(calls)
        assertEquals(emptyList<Int>(), map[0])
        assertEquals(listOf(0), map[1])
        // All earlier conflicting writers are predecessors, not just the latest
        // one: waiting for the whole chain is stricter and byte-compatible with
        // the original per-slot hook.
        assertEquals(listOf(0, 1), map[2])
        assertEquals(0, TargetWriteLease.plan(calls).interleavings)
    }

    @Test
    fun `unrelated targets and read-read pairs stay parallel`() {
        val calls = listOf(
            call(0, "/a", true), call(1, "/b", true),
            call(2, "/a", false), call(3, "/b", false),
        )
        val map = TargetWriteLease.predecessorMap(calls)
        assertEquals(emptyList<Int>(), map[1])
        assertEquals(listOf(0), map[2])
        assertEquals(listOf(1), map[3])
        assertEquals(2, TargetWriteLease.plan(calls).waves.size)
        assertEquals(0, TargetWriteLease.plan(calls).interleavings)
    }

    @Test
    fun `a blank target never creates a conflict`() {
        val calls = listOf(call(0, "", true), call(1, "", true), call(2, "", false))
        assertTrue(TargetWriteLease.predecessorMap(calls).values.all { it.isEmpty() })
        assertEquals(1, TargetWriteLease.plan(calls).waves.size)
    }

    @Test
    fun `an empty batch and an out-of-range index are safe`() {
        assertTrue(TargetWriteLease.predecessorMap(emptyList()).isEmpty())
        val calls = listOf(call(0, "/a", true))
        assertEquals(emptyList<Int>(), TargetWriteLease.predecessors(calls, 99))
        assertEquals(emptyList<Int>(), TargetWriteLease.predecessors(calls, -1))
    }

    @Test
    fun `the map is identical to the per-slot hook on one thousand random batches`() {
        val rnd = Random(20261210L)
        val targets = arrayOf("/a", "/b", "/c", "", "/a/sub")
        var checked = 0
        repeat(1_000) {
            val n = 1 + rnd.nextInt(9)
            val calls = (0 until n).map { i ->
                call(i, targets[rnd.nextInt(targets.size)], rnd.nextBoolean())
            }
            val map = TargetWriteLease.predecessorMap(calls)
            for (i in 0 until n) {
                assertEquals(
                    "batch $it slot $i",
                    TargetWriteLease.predecessors(calls, i),
                    map[i].orEmpty(),
                )
                checked++
            }
            assertEquals(0, TargetWriteLease.plan(calls).interleavings)
        }
        assertTrue("expected thousands of slot comparisons, got $checked", checked > 4_000)
    }

    @Test
    fun `the plan line stays bounded NDJSON`() {
        val line = TargetWriteLease.line(TargetWriteLease.plan(listOf(call(0, "/a", true))))
        assertTrue(line.startsWith("{\"event\":\"tool-lease\""))
        assertTrue(line.endsWith("}"))
        assertTrue(line.contains("\"clean\":true"))
        assertEquals(1, line.count { it == '{' })
    }
}
