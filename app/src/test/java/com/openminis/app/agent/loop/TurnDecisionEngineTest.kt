package com.openminis.app.agent.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnDecisionEngineTest {

    private fun signals(
        dsmlLeak: Boolean = false,
        dsmlRetriesLeft: Boolean = true,
        streamDropped: Boolean = false,
        refusal: Boolean = false,
        maxTokens: Boolean = false,
        closing: Boolean = false,
        empty: Boolean = false,
        scheduled: Boolean = false,
        steer: Boolean = false,
        verification: Boolean = false,
        planUnfinished: Boolean = false,
        goalActive: Boolean = false,
        goalSatisfied: Boolean = false,
        sent: Boolean = false,
    ) = TurnSignals(
        dsmlLeak = dsmlLeak,
        dsmlRetriesLeft = dsmlRetriesLeft,
        streamDroppedWithText = streamDropped,
        refusal = refusal,
        maxTokens = maxTokens,
        closingRequestDue = closing,
        emptyTurn = empty,
        scheduledResumeNudgeOwed = scheduled,
        steerPending = steer,
        verificationNeeded = verification,
        planUnfinished = planUnfinished,
        goalActive = goalActive,
        goalSatisfied = goalSatisfied,
        verificationSent = sent,
    )

    @Test
    fun `precedence is exactly the documented ladder`() {
        assertEquals(
            listOf(
                "dsml-leak-retry", "dsml-retry-exhausted", "stream-dropped-partial",
                "refusal", "max-tokens", "empty-turn", "subagent-closing",
                "scheduled-resume", "steer", "completion-verification",
                "verification-unresolved", "no-tool-calls",
            ),
            TurnDecisionEngine.PRECEDENCE,
        )
    }

    @Test
    fun `every branch wins over the branches below it`() {
        assertEquals(
            "dsml-leak-retry",
            TurnDecisionEngine.evaluate(signals(dsmlLeak = true, streamDropped = true, refusal = true, maxTokens = true, empty = true, closing = true, scheduled = true, steer = true, verification = true, goalActive = true)).reason,
        )
        assertEquals(
            "dsml-retry-exhausted",
            TurnDecisionEngine.evaluate(signals(dsmlLeak = true, dsmlRetriesLeft = false, streamDropped = true, refusal = true, maxTokens = true, empty = true, closing = true, scheduled = true, steer = true, verification = true, goalActive = true)).reason,
        )
        assertEquals(
            "stream-dropped-partial",
            TurnDecisionEngine.evaluate(signals(streamDropped = true, refusal = true, maxTokens = true, empty = true, closing = true, scheduled = true, steer = true, verification = true, goalActive = true)).reason,
        )
        assertEquals(
            "refusal",
            TurnDecisionEngine.evaluate(signals(refusal = true, maxTokens = true, empty = true, closing = true, scheduled = true, steer = true, verification = true, goalActive = true)).reason,
        )
        assertEquals(
            "max-tokens",
            TurnDecisionEngine.evaluate(signals(maxTokens = true, empty = true, scheduled = true, steer = true, verification = true, goalActive = true)).reason,
        )
        assertEquals(
            "empty-turn",
            TurnDecisionEngine.evaluate(signals(empty = true, closing = true, scheduled = true, steer = true, verification = true, goalActive = true)).reason,
        )
        assertEquals(
            "subagent-closing",
            TurnDecisionEngine.evaluate(signals(closing = true, scheduled = true, steer = true, verification = true, goalActive = true)).reason,
        )
        assertEquals(
            "scheduled-resume",
            TurnDecisionEngine.evaluate(signals(scheduled = true, steer = true, verification = true, goalActive = true)).reason,
        )
        assertEquals(
            "steer",
            TurnDecisionEngine.evaluate(signals(steer = true, verification = true, goalActive = true)).reason,
        )
        assertEquals(
            "completion-verification",
            TurnDecisionEngine.evaluate(signals(verification = true, goalActive = true)).reason,
        )
        assertEquals("no-tool-calls", TurnDecisionEngine.evaluate(signals()).reason)
    }

    @Test
    fun `dsml exhaustion is resumable and a retry keeps running`() {
        val retry = TurnDecisionEngine.evaluate(signals(dsmlLeak = true))
        assertEquals(TurnOutcome.RETRY_SAME_REQUEST, retry.outcome)
        assertFalse(retry.canResume)
        assertEquals("continue:retry", retry.traceOutcome)

        val exhausted = TurnDecisionEngine.evaluate(signals(dsmlLeak = true, dsmlRetriesLeft = false))
        assertEquals("dsml-retry-exhausted", exhausted.reason)
        assertEquals(TurnOutcome.STOP_RESUMABLE, exhausted.outcome)
        assertTrue(exhausted.canResume)
        assertEquals("stop:dsml-retry-exhausted", exhausted.traceOutcome)
    }

    @Test
    fun `resumable stops all carry the resume flag`() {
        for (s in listOf(
            signals(streamDropped = true),
            signals(maxTokens = true),
            signals(empty = true),
            signals(dsmlLeak = true, dsmlRetriesLeft = false),
        )) {
            val d = TurnDecisionEngine.evaluate(s)
            assertEquals("${d.reason} should be resumable", TurnOutcome.STOP_RESUMABLE, d.outcome)
            assertTrue("${d.reason} should offer resume", d.canResume)
        }
    }

    @Test
    fun `a refusal is a clean stop with no nudge`() {
        val d = TurnDecisionEngine.evaluate(signals(refusal = true, verification = true, goalActive = true))
        assertEquals(TurnOutcome.STOP, d.outcome)
        assertEquals("refusal", d.reason)
        assertFalse(d.canResume)
        assertNull(d.note)
        assertEquals("stop:refusal", d.traceOutcome)
    }

    @Test
    fun `an empty turn stops resumably even when a closing request is due`() {
        val d = TurnDecisionEngine.evaluate(signals(empty = true, closing = true))
        assertEquals("empty-turn", d.reason)
        assertEquals(TurnOutcome.STOP_RESUMABLE, d.outcome)
        assertTrue(d.canResume)
        assertEquals("stop:empty-turn", d.traceOutcome)
    }

    @Test
    fun `a closing request outranks max tokens`() {
        val d = TurnDecisionEngine.evaluate(signals(maxTokens = true, closing = true))
        assertEquals("subagent-closing", d.reason)
        assertEquals(TurnOutcome.CONTINUE, d.outcome)
    }

    @Test
    fun `continuations keep the run open`() {
        for (s in listOf(
            signals(closing = true),
            signals(scheduled = true),
            signals(steer = true),
            signals(verification = true),
            signals(goalActive = true),
        )) {
            val d = TurnDecisionEngine.evaluate(s)
            assertEquals(d.reason, TurnOutcome.CONTINUE, d.outcome)
            assertFalse(d.reason, d.canResume)
            assertEquals("continue", d.traceOutcome)
        }
    }

    @Test
    fun `verification fires at most once per run`() {
        assertEquals("completion-verification", TurnDecisionEngine.evaluate(signals(verification = true)).reason)
        assertEquals("no-tool-calls", TurnDecisionEngine.evaluate(signals(verification = true, sent = true)).reason)
    }

    @Test
    fun `an active goal keeps the run open until it is satisfied`() {
        assertEquals("completion-verification", TurnDecisionEngine.evaluate(signals(goalActive = true, goalSatisfied = false)).reason)
        assertEquals("no-tool-calls", TurnDecisionEngine.evaluate(signals(goalActive = true, goalSatisfied = true)).reason)
    }

    @Test
    fun `an unresolved goal after the verification turn ends resumably`() {
        val d = TurnDecisionEngine.evaluate(signals(goalActive = true, sent = true))
        assertEquals("verification-unresolved", d.reason)
        assertEquals(TurnOutcome.STOP_RESUMABLE, d.outcome)
        assertTrue(d.canResume)
        assertEquals("stop:verification-unresolved", d.traceOutcome)
    }

    @Test
    fun `a satisfied goal after the verification turn completes normally`() {
        assertEquals(
            "no-tool-calls",
            TurnDecisionEngine.evaluate(signals(goalActive = true, goalSatisfied = true, sent = true)).reason,
        )
    }

    @Test
    fun `an unfinished plan earns one verification turn`() {
        assertEquals(
            "completion-verification",
            TurnDecisionEngine.evaluate(signals(planUnfinished = true)).reason,
        )
        assertEquals(
            "no-tool-calls",
            TurnDecisionEngine.evaluate(signals(planUnfinished = true, sent = true)).reason,
        )
    }

    @Test
    fun `trace outcomes keep the existing NDJSON shape`() {
        assertEquals("stop:no-tool-calls", TurnDecisionEngine.evaluate(signals()).traceOutcome)
        assertEquals("stop:empty-turn", TurnDecisionEngine.evaluate(signals(empty = true)).traceOutcome)
        assertEquals("continue", TurnDecisionEngine.evaluate(signals(steer = true)).traceOutcome)
        assertEquals("continue:retry", TurnDecisionEngine.evaluate(signals(dsmlLeak = true)).traceOutcome)
    }
}
