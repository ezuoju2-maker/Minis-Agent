package com.openminis.app.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeOutcomePolicyTest {

    @Test
    fun `a timeout is unknown and never replayable`() {
        val v = RuntimeOutcomePolicy.fromExit(124, timedOut = true)
        assertEquals(RuntimeOutcomePolicy.Outcome.UNKNOWN, v.outcome)
        assertFalse(v.replayAllowed)
        assertEquals("timeout", v.reasonCode)
        assertTrue(v.guidance.contains("Do NOT replay"))
    }

    @Test
    fun `a cancellation after start is not the same as never started`() {
        val after = RuntimeOutcomePolicy.fromExit(130, cancelled = true)
        assertEquals(RuntimeOutcomePolicy.Outcome.UNKNOWN, after.outcome)
        assertFalse(after.replayAllowed)
        val before = RuntimeOutcomePolicy.fromExit(130, cancelled = true, notStarted = true)
        assertEquals(RuntimeOutcomePolicy.Outcome.NOT_RUN, before.outcome)
        assertTrue(before.replayAllowed)
    }

    @Test
    fun `missing tools degrade instead of being reported as command failures`() {
        for (code in listOf(126, 127, 132, 135, 139, 159)) {
            val v = RuntimeOutcomePolicy.fromExit(code)
            assertEquals("exit $code", RuntimeOutcomePolicy.Outcome.CAPABILITY_UNAVAILABLE, v.outcome)
            assertTrue(v.degradation)
            assertFalse(v.replayAllowed)
            assertTrue(v.guidance.contains("capability"))
        }
    }

    @Test
    fun `normal success and ordinary failures stay executed`() {
        assertEquals(RuntimeOutcomePolicy.Outcome.EXECUTED, RuntimeOutcomePolicy.fromExit(0).outcome)
        assertEquals(RuntimeOutcomePolicy.Outcome.EXECUTED, RuntimeOutcomePolicy.fromExit(2).outcome)
        assertTrue(RuntimeOutcomePolicy.fromExit(0).replayAllowed)
        assertEquals("", RuntimeOutcomePolicy.fromExit(1).guidance)
    }

    @Test
    fun `an unobservable exit is unknown`() {
        assertEquals(RuntimeOutcomePolicy.Outcome.UNKNOWN, RuntimeOutcomePolicy.fromExit(null).outcome)
        assertEquals(RuntimeOutcomePolicy.Outcome.UNKNOWN, RuntimeOutcomePolicy.fromExit(-1).outcome)
    }

    @Test
    fun `render is a no op for a clean run`() {
        val base = "hello\n"
        assertEquals(base, RuntimeOutcomePolicy.render(base, RuntimeOutcomePolicy.fromExit(0), 0L))
    }

    @Test
    fun `render adds an exact drop mark and the unknown guidance`() {
        val v = RuntimeOutcomePolicy.fromExit(124, timedOut = true)
        val out = RuntimeOutcomePolicy.render("partial output", v, 12345L)
        assertTrue(out.startsWith("partial output"))
        assertTrue(out.contains("dropped_bytes=12345"))
        assertTrue(out.contains("retained=tail_window"))
        assertTrue(out.contains("[outcome=unknown]"))
    }

    @Test
    fun `the ndjson line is single line and never echoes output`() {
        val v = RuntimeOutcomePolicy.fromExit(127)
        val line = RuntimeOutcomePolicy.line(v, 999L, 127)
        assertTrue(line.startsWith("{") && line.endsWith("}"))
        assertFalse(line.contains("\n"))
        assertFalse(line.contains("partial output"))
        assertTrue(line.contains("\"outcome\":\"capability_unavailable\""))
        assertTrue(line.contains("\"dropped_bytes\":999"))
        assertTrue(line.contains("\"policy_version\":\"board05-3\""))
        val json = org.json.JSONObject(line)
        assertEquals("capability_unavailable", json.getString("outcome"))
        assertFalse(json.getBoolean("replay_allowed"))
        assertTrue(json.getBoolean("degradation"))
    }

    @Test
    fun `the decision is a pure function over one thousand replays`() {
        val first = RuntimeOutcomePolicy.fromExit(124, timedOut = true)
        for (i in 1..1000) assertEquals(first, RuntimeOutcomePolicy.fromExit(124, timedOut = true))
    }

    private fun cleanRecord(id: String) = RuntimeOutcomePolicy.Record(
        callId = id, terminal = true, auditPresent = true,
        verdict = RuntimeOutcomePolicy.fromExit(0),
        droppedBytes = 0L, dropMarkPresent = false,
    )

    @Test
    fun `a clean run satisfies every invariant`() {
        assertTrue(RuntimeOutcomePolicy.invariants((1..20).map { cleanRecord("c$it") }).isEmpty())
    }

    @Test
    fun `each of the six faults is detected by the invariant check`() {
        val missingTerminal = cleanRecord("a").copy(terminal = false)
        val missingAudit = cleanRecord("b").copy(auditPresent = false)
        val replayableUnknown = cleanRecord("c").copy(
            verdict = RuntimeOutcomePolicy.Verdict(
                RuntimeOutcomePolicy.Outcome.UNKNOWN, true, "timeout", "", false))
        val capabilityNoDegrade = cleanRecord("d").copy(
            verdict = RuntimeOutcomePolicy.Verdict(
                RuntimeOutcomePolicy.Outcome.CAPABILITY_UNAVAILABLE, false, "x", "", false))
        val noDropMark = cleanRecord("e").copy(droppedBytes = 512L, dropMarkPresent = false)
        val faults = RuntimeOutcomePolicy.invariants(
            listOf(missingTerminal, missingAudit, replayableUnknown, capabilityNoDegrade, noDropMark))
        assertEquals(5, faults.size)
        assertTrue(faults.any { it.startsWith("missing_terminal") })
        assertTrue(faults.any { it.startsWith("missing_audit") })
        assertTrue(faults.any { it.startsWith("unknown_replayable") })
        assertTrue(faults.any { it.startsWith("capability_without_degradation") })
        assertTrue(faults.any { it.startsWith("missing_drop_mark") })
    }
}
