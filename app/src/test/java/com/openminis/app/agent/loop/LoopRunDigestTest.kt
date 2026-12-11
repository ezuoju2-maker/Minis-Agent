package com.openminis.app.agent.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopRunDigestTest {

    private fun replay(vararg reasons: String) = LoopReplayVerifier.Report(
        lines = 1,
        events = 1,
        terminalEvents = 1,
        sealedEvents = 1,
        seqErrors = 0,
        illegalTransitions = 0,
        reportedIllegalTransitions = 0,
        eventsAfterTerminal = 0,
        malformedEvents = 0,
        reasons = reasons.toList(),
    )

    private fun sealed(resumable: Boolean): String = LoopStateMachine.line(
        LoopStateMachine.terminate(
            LoopStateMachine.initial(),
            LoopStateMachine.StopPriority.MODEL_FINAL,
            "decision-final",
            resumable,
        ),
    )

    private fun open(): String = LoopStateMachine.line(LoopStateMachine.initial())

    private fun effect(id: String, state: LoopEffectLog.EffectState) =
        LoopEffectLog.Effect(id, "file_read", true, state)

    private fun build(
        lines: List<String> = listOf(sealed(false)),
        rep: LoopReplayVerifier.Report = replay(),
        effects: List<LoopEffectLog.Effect> = listOf(
            effect("a", LoopEffectLog.EffectState.SEALED),
            effect("b", LoopEffectLog.EffectState.SEALED),
        ),
        stages: Int = 3,
        done: Int = 2,
        urgency: String = "NORMAL",
    ) = LoopRunDigest.build(
        stateLines = lines,
        replay = rep,
        effects = effects,
        checkpointStages = stages,
        checkpointDone = done,
        deadlineUrgency = urgency,
    )

    @Test
    fun `a healthy run folds into one consistent digest`() {
        val r = build()
        assertTrue(r.consistent)
        assertTrue(r.replayValid)
        assertEquals(1, r.sealedTerminals)
        assertEquals(1, r.stateEvents)
        assertEquals(2, r.effectTotal)
        assertEquals(0, r.residualTools)
        assertEquals(3, r.checkpointStages)
        assertEquals(2, r.checkpointDone)
        assertEquals("NORMAL", r.deadlineUrgency)
        assertFalse(r.resumable)
        assertTrue(r.problems.isEmpty())
    }

    @Test
    fun `a resumable terminal is carried into the digest`() {
        val r = build(lines = listOf(sealed(true)))
        assertTrue(r.resumable)
        assertTrue(r.consistent)
    }

    @Test
    fun `a run without a sealed terminal is flagged`() {
        val r = build(lines = listOf(open()))
        assertFalse(r.consistent)
        assertEquals(0, r.sealedTerminals)
        assertTrue(r.problems.contains("sealed-terminals:0"))
    }

    @Test
    fun `a duplicate terminal is flagged`() {
        val r = build(lines = listOf(sealed(false), sealed(false)))
        assertFalse(r.consistent)
        assertEquals(2, r.sealedTerminals)
        assertTrue(r.problems.contains("sealed-terminals:2"))
    }

    @Test
    fun `unsealed effects are reported as residual`() {
        val r = build(
            effects = listOf(
                effect("a", LoopEffectLog.EffectState.PLANNED),
                effect("b", LoopEffectLog.EffectState.RUNNING),
            ),
        )
        assertFalse(r.consistent)
        assertEquals(2, r.residualTools)
        assertTrue(r.problems.contains("residual-tools:2"))
    }

    @Test
    fun `unknown effects are counted without failing the digest`() {
        val r = build(
            effects = listOf(effect("a", LoopEffectLog.EffectState.UNKNOWN)),
        )
        assertTrue(r.consistent)
        assertEquals(1, r.effectUnknown)
        assertEquals(0, r.residualTools)
    }

    @Test
    fun `an invalid replay contributes its reasons`() {
        val r = build(rep = replay("missing-terminal", "seq-errors:1"))
        assertFalse(r.consistent)
        assertFalse(r.replayValid)
        assertTrue(r.problems.any { it.startsWith("replay-invalid:missing-terminal") })
    }

    @Test
    fun `missing checkpoints are flagged`() {
        val r = build(stages = 0, done = 0)
        assertFalse(r.consistent)
        assertTrue(r.problems.contains("no-checkpoints"))
    }

    @Test
    fun `an unknown deadline urgency is flagged`() {
        val r = build(urgency = "UNKNOWN")
        assertFalse(r.consistent)
        assertTrue(r.problems.contains("bad-urgency:UNKNOWN"))
    }

    @Test
    fun `all problems are listed in order`() {
        val r = build(
            lines = listOf(open()),
            rep = replay("missing-terminal"),
            effects = listOf(effect("a", LoopEffectLog.EffectState.RUNNING)),
            stages = 0,
            urgency = "BOGUS",
        )
        assertFalse(r.consistent)
        assertEquals(5, r.problems.size)
        assertTrue(r.problems[0].startsWith("replay-invalid:"))
        assertEquals("sealed-terminals:0", r.problems[1])
        assertEquals("residual-tools:1", r.problems[2])
        assertEquals("no-checkpoints", r.problems[3])
        assertEquals("bad-urgency:BOGUS", r.problems[4])
    }

    @Test
    fun `the digest line is one bounded JSON line`() {
        val line = LoopRunDigest.line(build())
        assertTrue(line.startsWith("{"))
        assertTrue(line.endsWith("}"))
        assertFalse(line.contains("\n"))
        assertTrue(line.contains("\"consistent\":true"))
        assertTrue(line.contains("\"policy_version\":\"board01-3\""))
        assertTrue(line.contains("\"sealed_terminals\":1"))
    }

    @Test
    fun `problem text with quotes stays inside one line`() {
        val r = build(rep = replay("bad \"phase\"\nline"))
        val line = LoopRunDigest.line(r)
        assertFalse(line.contains("\n"))
        assertTrue(line.contains("\\\"phase\\\""))
        assertTrue(line.contains("\"consistent\":false"))
    }
}
