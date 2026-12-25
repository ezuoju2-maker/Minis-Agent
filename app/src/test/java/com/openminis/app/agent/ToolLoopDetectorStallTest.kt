package com.openminis.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Stalls the per-call counters cannot see:
 * a run of failures, an A/B/A/B alternation, and different commands that keep
 * returning the same bytes. All three are advisory (WARNING), never a hard block,
 * because the model is usually one concrete change away from getting unstuck.
 */
class ToolLoopDetectorStallTest {

    @Test
    fun `five consecutive failures tell the model to change approach`() {
        val detector = ToolLoopDetector()
        var last: LoopCheckResult? = null
        repeat(5) { i ->
            last = detector.record(
                toolName = "shell_execute",
                params = mapOf("command" to "ls /nope/$i"),
                result = null,
                errorMessage = "Error: exit status 2",
            )
        }
        assertEquals(Level.WARNING, last?.level)
        assertTrue("message should name the failure run", last?.message?.contains("failed") == true)
        assertEquals("a warning must not block the next call", Level.NONE,
            detector.check("shell_execute", mapOf("command" to "ls /tmp")).level)
    }

    @Test
    fun `a success breaks the failure run`() {
        val detector = ToolLoopDetector()
        repeat(4) { i ->
            detector.record("shell_execute", mapOf("command" to "ls /nope/$i"), null, "Error: exit 2")
        }
        val ok = detector.record("shell_execute", mapOf("command" to "echo ok"), "ok", null)
        assertEquals(Level.NONE, ok.level)
        val next = detector.record("shell_execute", mapOf("command" to "ls /nope/9"), null, "Error: exit 2")
        assertEquals("the streak restarts at one", Level.NONE, next.level)
    }

    @Test
    fun `alternating between two tools with unchanged output is named`() {
        val detector = ToolLoopDetector()
        var last: LoopCheckResult? = null
        repeat(2) {
            detector.record("file_read", mapOf("path" to "/a"), "same")
            last = detector.record("shell_execute", mapOf("command" to "cat /a"), "same")
        }
        assertEquals(Level.WARNING, last?.level)
        assertTrue("message should name the oscillation",
            last?.message?.contains("alternating") == true)
    }

    @Test
    fun `different commands with byte-identical output are one step`() {
        val detector = ToolLoopDetector()
        var last: LoopCheckResult? = null
        repeat(4) { i ->
            last = detector.record("shell_execute", mapOf("command" to "grep needle $i"), "no matches")
        }
        assertEquals(Level.WARNING, last?.level)
        assertTrue("message should point at the unchanged output",
            last?.message?.contains("identical output") == true)
    }

    @Test
    fun `real progress stays quiet`() {
        val detector = ToolLoopDetector()
        repeat(4) { i ->
            val result = detector.record("shell_execute", mapOf("command" to "step $i"), "out-$i")
            assertEquals("step $i made progress; no stall should be reported", Level.NONE, result.level)
        }
    }

    @Test
    fun `different calls that only revisit old material are named`() {
        val detector = ToolLoopDetector()
        detector.record("shell_execute", mapOf("command" to "a"), "A")
        detector.record("shell_execute", mapOf("command" to "b"), "B")
        detector.record("shell_execute", mapOf("command" to "c"), "C")
        var last: LoopCheckResult? = null
        listOf("d" to "A", "e" to "B", "f" to "C", "g" to "A", "h" to "B").forEach { (cmd, out) ->
            last = detector.record("shell_execute", mapOf("command" to cmd), out)
        }
        assertEquals(Level.WARNING, last?.level)
        assertTrue("message should name the closed world",
            last?.message?.contains("already seen") == true)
    }

    @Test
    fun `seven genuinely new results stay quiet`() {
        val detector = ToolLoopDetector()
        repeat(7) { i ->
            val result = detector.record("shell_execute", mapOf("command" to "step $i"), "fresh-$i")
            assertEquals("result $i is new information", Level.NONE, result.level)
        }
    }

    @Test
    fun `errors that differ are not collapsed into a failure run`() {
        val detector = ToolLoopDetector()
        val first = detector.record("shell_execute", mapOf("command" to "a"), null, "Error: not found")
        val second = detector.record("shell_execute", mapOf("command" to "b"), null, "Error: permission denied")
        assertEquals(Level.NONE, first.level)
        assertEquals(Level.NONE, second.level)
    }
}
