package com.openminis.app.agent.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** The loop's own state lines must be replayable as evidence. */
class LoopReplayVerifierTest {

    private fun recording(seed: Long): String {
        val rnd = Random(seed)
        val lines = mutableListOf<String>()
        var state = LoopStateMachine.initial()
        val steps = 2 + rnd.nextInt(14)
        var turn = 0
        repeat(steps) {
            if (state.sealed) return@repeat
            val options = LoopStateMachine.ALLOWED.getValue(state.phase)
                .filter { lines.isNotEmpty() || it != LoopStateMachine.Phase.TERMINAL }
            val next = options[rnd.nextInt(options.size)]
            state = if (next == LoopStateMachine.Phase.TERMINAL) {
                LoopStateMachine.terminate(
                    state,
                    LoopStateMachine.StopPriority.MODEL_FINAL,
                    "sample-done",
                    rnd.nextBoolean(),
                )
            } else {
                if (rnd.nextBoolean()) turn++
                LoopStateMachine.advance(state, next, turn)
            }
            lines.add(LoopStateMachine.line(state))
        }
        if (!state.sealed) {
            state = LoopStateMachine.terminate(
                state,
                LoopStateMachine.StopPriority.MODEL_FINAL,
                "sample-done",
                false,
            )
            lines.add(LoopStateMachine.line(state))
        }
        return lines.joinToString("\n")
    }

    @Test
    fun `thirty seeded recordings replay as valid`() {
        repeat(30) { i ->
            val raw = recording(20261210L + i)
            val report = LoopReplayVerifier.verify(raw)
            assertTrue("sample $i: ${report.reasons}", report.valid)
            assertEquals("sample $i terminal count", 1, report.terminalEvents)
            assertEquals("sample $i illegal transitions", 0, report.illegalTransitions)
            assertEquals("sample $i seq errors", 0, report.seqErrors)
            assertEquals("sample $i after-terminal", 0, report.eventsAfterTerminal)
        }
    }

    @Test
    fun `a duplicated state line is detected`() {
        val lines = recording(1L).lines().toMutableList()
        lines.add(1, lines[1])
        val report = LoopReplayVerifier.verify(lines.joinToString("\n"))
        assertFalse(report.valid)
        assertTrue(report.seqErrors > 0)
        assertTrue(report.reasons.any { it.startsWith("seq-errors") })
    }

    @Test
    fun `a recording without a terminal is rejected`() {
        val lines = recording(2L).lines().dropLast(1)
        val report = LoopReplayVerifier.verify(lines.joinToString("\n"))
        assertFalse(report.valid)
        assertEquals(0, report.terminalEvents)
        assertTrue(report.reasons.contains("missing-terminal"))
    }

    @Test
    fun `an event after the sealed terminal is rejected`() {
        val lines = recording(3L).lines().toMutableList()
        val extra = LoopStateMachine.advance(
            LoopStateMachine.initial(),
            LoopStateMachine.Phase.MODEL_REQUEST,
            9,
        )
        lines.add(LoopStateMachine.line(extra))
        val report = LoopReplayVerifier.verify(lines.joinToString("\n"))
        assertFalse(report.valid)
        assertTrue(report.eventsAfterTerminal > 0)
        assertTrue(report.reasons.contains("event-after-terminal"))
    }

    @Test
    fun `an illegal phase transition is detected`() {
        val lines = recording(4L).lines().toMutableList()
        val phasePattern = Regex("\"phase\":\"([a-z_]+)\"")
        val previousWire = phasePattern.find(lines[0])?.groupValues?.get(1)
            ?: error("first state line has no phase")
        val previous = LoopStateMachine.Phase.entries.first { it.wire == previousWire }
        val forbidden = LoopStateMachine.Phase.entries.first {
            it != LoopStateMachine.Phase.TERMINAL &&
                it !in LoopStateMachine.ALLOWED.getValue(previous)
        }
        lines[1] = phasePattern.replace(lines[1], "\"phase\":\"${forbidden.wire}\"")
        val report = LoopReplayVerifier.verify(lines.joinToString("\n"))
        assertFalse(report.valid)
        assertTrue(report.illegalTransitions > 0)
        assertTrue(report.reasons.any { it.startsWith("illegal-transitions") })
    }

    @Test
    fun `empty input has an explicit reason`() {
        val report = LoopReplayVerifier.verify("")
        assertFalse(report.valid)
        assertTrue(report.reasons.contains("no-events"))
    }

    @Test
    fun `the report line is bounded NDJSON`() {
        val line = LoopReplayVerifier.line(LoopReplayVerifier.verify(recording(5L)))
        assertTrue(line.startsWith("{\"event\":\"loop-replay\""))
        assertTrue(line.contains("\"valid\":true"))
        assertTrue(line.contains("\"terminal_events\":1"))
        assertTrue(line.contains("\"reasons\":\"\""))
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `aborted runs map to the right stop priority`() {
        assertEquals(
            LoopStateMachine.StopPriority.CANCELLED,
            LoopStateMachine.stopPriorityFor("cancelled", false),
        )
        assertEquals(
            LoopStateMachine.StopPriority.FATAL,
            LoopStateMachine.stopPriorityFor("error", false),
        )
    }
}
