package com.openminis.app.agent.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class LoopTopTierAcceptanceTest {

    // ------------------------------------------------------------ state machine

    @Test
    fun `every phase has an explicit transition row`() {
        val phases = LoopStateMachine.Phase.values()
        assertEquals(10, phases.size)
        for (p in phases) {
            assertTrue("$p needs a row", LoopStateMachine.ALLOWED.containsKey(p))
        }
        assertTrue("TERMINAL must be absorbing",
            LoopStateMachine.ALLOWED.getValue(LoopStateMachine.Phase.TERMINAL).isEmpty())
    }

    @Test
    fun `legal transitions advance seq and preserve turn`() {
        var s = LoopStateMachine.initial()
        assertEquals(LoopStateMachine.Phase.IDLE, s.phase)
        s = LoopStateMachine.advance(s, LoopStateMachine.Phase.MODEL_REQUEST, 3)
        assertEquals(LoopStateMachine.Phase.MODEL_REQUEST, s.phase)
        assertEquals(3, s.turn)
        assertEquals(1L, s.seq)
        s = LoopStateMachine.advance(s, LoopStateMachine.Phase.STREAM, 3)
        assertEquals(2L, s.seq)
        s = LoopStateMachine.advance(s, LoopStateMachine.Phase.TOOL_DISPATCH, 3)
        s = LoopStateMachine.advance(s, LoopStateMachine.Phase.TOOL_RESULT, 3)
        s = LoopStateMachine.advance(s, LoopStateMachine.Phase.MODEL_REQUEST, 4)
        assertEquals(4, s.turn)
        assertEquals(0, s.illegalTransitions)
        assertFalse(s.sealed)
    }

    @Test
    fun `illegal transitions are counted and never applied`() {
        var s = LoopStateMachine.initial()
        s = LoopStateMachine.advance(s, LoopStateMachine.Phase.TOOL_RESULT)
        assertEquals(LoopStateMachine.Phase.IDLE, s.phase)
        assertEquals(1, s.illegalTransitions)
        assertEquals(0L, s.seq)
    }

    @Test
    fun `a sealed terminal decision cannot be rewritten`() {
        var s = LoopStateMachine.initial()
        s = LoopStateMachine.advance(s, LoopStateMachine.Phase.MODEL_REQUEST)
        s = LoopStateMachine.terminate(s, LoopStateMachine.StopPriority.CANCELLED, "user-stop", false)
        assertTrue(s.sealed)
        val first = s.terminal!!
        s = LoopStateMachine.terminate(s, LoopStateMachine.StopPriority.MODEL_FINAL, "late-tool-result", true)
        s = LoopStateMachine.advance(s, LoopStateMachine.Phase.MODEL_REQUEST)
        assertEquals(first, s.terminal)
        assertEquals(LoopStateMachine.StopPriority.CANCELLED, s.terminal!!.priority)
        assertFalse(s.terminal!!.resumable)
        assertEquals(2, s.illegalTransitions)
    }

    @Test
    fun `stop precedence is total and CONTINUE never wins`() {
        val p = LoopStateMachine.StopPriority.values()
        assertEquals(8, p.size)
        for (i in p.indices) {
            for (j in p.indices) {
                val expected = p[minOf(i, j)]
                assertEquals("arbitrate(${p[i]},${p[j]})", expected,
                    LoopStateMachine.arbitrate(p[i], p[j]))
            }
        }
        assertEquals(LoopStateMachine.StopPriority.CANCELLED,
            LoopStateMachine.arbitrate(LoopStateMachine.StopPriority.CONTINUE,
                LoopStateMachine.StopPriority.CANCELLED))
        assertEquals(LoopStateMachine.StopPriority.BUDGET,
            LoopStateMachine.arbitrate(LoopStateMachine.StopPriority.MODEL_FINAL,
                LoopStateMachine.StopPriority.BUDGET))
        assertEquals(LoopStateMachine.StopPriority.CONTINUE, LoopStateMachine.arbitrate(emptyList()))
    }

    @Test
    fun `10k random transitions never escape TERMINAL and stay counted`() {
        val rnd = Random(20261210L)
        val phases = LoopStateMachine.Phase.values()
        var s = LoopStateMachine.initial()
        var seals = 0
        var escapes = 0
        for (i in 0 until 10_000) {
            val seal = rnd.nextInt(50) == 0
            if (seal) {
                s = LoopStateMachine.terminate(s,
                    LoopStateMachine.StopPriority.values()[rnd.nextInt(8)], "inject-$i", i % 2 == 0)
                seals++
            } else {
                s = LoopStateMachine.advance(s, phases[rnd.nextInt(phases.size)], i / 100)
            }
            if (seals > 0 && !s.sealed) escapes++
        }
        assertEquals("a sealed state must stay sealed", 0, escapes)
        assertTrue(seals > 100)
        assertTrue(s.illegalTransitions > 0)
        assertTrue(s.sealed)
    }

    @Test
    fun `the state line is parseable NDJSON`() {
        var s = LoopStateMachine.initial()
        s = LoopStateMachine.advance(s, LoopStateMachine.Phase.MODEL_REQUEST, 7)
        s = LoopStateMachine.terminate(s, LoopStateMachine.StopPriority.BUDGET, "budget-token-cap", true)
        val o = org.json.JSONObject(LoopStateMachine.line(s))
        assertEquals("loop-state", o.getString("event"))
        assertEquals("board01-1", o.getString("policy_version"))
        assertEquals("terminal", o.getString("phase"))
        assertTrue(o.getBoolean("sealed"))
        assertEquals("budget", o.getString("stop_priority"))
        assertEquals("budget-token-cap", o.getString("stop_detail"))
        assertTrue(o.getBoolean("resumable"))
        assertEquals(0, o.getInt("illegal_transitions"))
    }

    // ------------------------------------------------------------ error policy

    @Test
    fun `the error matrix covers every signal family`() {
        val c = { s: LoopErrorPolicy.ErrorSignal -> LoopErrorPolicy.classify(s) }
        assertEquals(LoopErrorPolicy.ErrorClass.CANCELLED, c(LoopErrorPolicy.ErrorSignal(cancelled = true)))
        assertEquals(LoopErrorPolicy.ErrorClass.CANCELLED, c(LoopErrorPolicy.ErrorSignal(exitCode = 130)))
        assertEquals(LoopErrorPolicy.ErrorClass.FATAL, c(LoopErrorPolicy.ErrorSignal(securityDenied = true)))
        assertEquals(LoopErrorPolicy.ErrorClass.FATAL, c(LoopErrorPolicy.ErrorSignal(exitCode = 159)))
        assertEquals(LoopErrorPolicy.ErrorClass.USER_INPUT, c(LoopErrorPolicy.ErrorSignal(outputLimitHit = true)))
        assertEquals(LoopErrorPolicy.ErrorClass.USER_INPUT, c(LoopErrorPolicy.ErrorSignal(exitCode = 125)))
        assertEquals(LoopErrorPolicy.ErrorClass.UNKNOWN_OUTCOME, c(LoopErrorPolicy.ErrorSignal(timedOut = true)))
        assertEquals(LoopErrorPolicy.ErrorClass.UNKNOWN_OUTCOME, c(LoopErrorPolicy.ErrorSignal(exitCode = 124)))
        assertEquals(LoopErrorPolicy.ErrorClass.UNKNOWN_OUTCOME, c(LoopErrorPolicy.ErrorSignal(exitCode = 137)))
        assertEquals(LoopErrorPolicy.ErrorClass.UNKNOWN_OUTCOME, c(LoopErrorPolicy.ErrorSignal(exitCode = null)))
        for (code in listOf(408, 429, 500, 502, 503, 504)) {
            assertEquals("$code", LoopErrorPolicy.ErrorClass.TRANSIENT,
                c(LoopErrorPolicy.ErrorSignal(httpCode = code)))
        }
        for (code in listOf(401, 403)) {
            assertEquals("$code", LoopErrorPolicy.ErrorClass.PROVIDER,
                c(LoopErrorPolicy.ErrorSignal(httpCode = code)))
        }
        for (code in listOf(400, 404, 422)) {
            assertEquals("$code", LoopErrorPolicy.ErrorClass.USER_INPUT,
                c(LoopErrorPolicy.ErrorSignal(httpCode = code)))
        }
        assertEquals(LoopErrorPolicy.ErrorClass.TRANSIENT,
            c(LoopErrorPolicy.ErrorSignal(streamReason = "stream_dropped")))
        assertEquals(LoopErrorPolicy.ErrorClass.USER_INPUT,
            c(LoopErrorPolicy.ErrorSignal(streamReason = "refusal")))
    }

    @Test
    fun `backoff is 500 1000 2000 with bounded jitter`() {
        assertEquals(500L, LoopErrorPolicy.backoffMs(0))
        assertEquals(1000L, LoopErrorPolicy.backoffMs(1))
        assertEquals(2000L, LoopErrorPolicy.backoffMs(2))
        assertEquals(2000L, LoopErrorPolicy.backoffMs(9))
        assertEquals(750L, LoopErrorPolicy.backoffMs(0, 250L))
        assertEquals(750L, LoopErrorPolicy.backoffMs(0, 999L))
        assertEquals(3, LoopErrorPolicy.MAX_RETRIES_PER_CALL)
    }

    @Test
    fun `transient retries stop at three and never replay effects`() {
        val s = LoopErrorPolicy.ErrorSignal(httpCode = 503)
        for (attempt in 0 until 3) {
            val d = LoopErrorPolicy.decide(s, attempt)
            assertTrue(d.retry)
            assertFalse("a retry must not replay the old effect", d.replayAllowed)
            assertEquals(LoopErrorPolicy.backoffMs(attempt), d.backoffMs)
        }
        val d = LoopErrorPolicy.decide(s, 3)
        assertFalse(d.retry)
        assertTrue(d.fallback)
        assertFalse(d.replayAllowed)
        assertEquals(0L, d.backoffMs)
    }

    @Test
    fun `unknown outcomes are query only and provider errors fall back`() {
        val u = LoopErrorPolicy.decide(LoopErrorPolicy.ErrorSignal(timedOut = true), 0)
        assertFalse(u.retry)
        assertFalse(u.fallback)
        assertFalse(u.replayAllowed)
        assertEquals("unknown-outcome-query-only", u.reason)
        val p = LoopErrorPolicy.decide(LoopErrorPolicy.ErrorSignal(httpCode = 401), 0)
        assertFalse(p.retry)
        assertTrue(p.fallback)
        assertFalse(p.replayAllowed)
    }

    @Test
    fun `1000 random signals never allow a replay`() {
        val rnd = Random(1122L)
        val streamReasons = arrayOf<String?>(null, "refusal", "stream_dropped", "network_error")
        val exitCodes = arrayOf<Int?>(null, 0, 1, 124, 125, 130, 137, 159)
        for (i in 0 until 1_000) {
            val s = LoopErrorPolicy.ErrorSignal(
                httpCode = if (rnd.nextBoolean()) rnd.nextInt(600) else null,
                streamReason = streamReasons[rnd.nextInt(streamReasons.size)],
                timedOut = rnd.nextInt(8) == 0,
                cancelled = rnd.nextInt(20) == 0,
                exitCode = exitCodes[rnd.nextInt(exitCodes.size)],
                securityDenied = rnd.nextInt(30) == 0,
                outputLimitHit = rnd.nextInt(30) == 0,
            )
            val d = LoopErrorPolicy.decide(s, rnd.nextInt(5))
            assertFalse("replay must never be allowed (case $i)", d.replayAllowed)
            if (d.retry) assertEquals(LoopErrorPolicy.ErrorClass.TRANSIENT, d.errorClass)
        }
    }

    @Test
    fun `the error line is parseable NDJSON`() {
        val o = org.json.JSONObject(LoopErrorPolicy.line(LoopErrorPolicy.ErrorSignal(httpCode = 503), 1))
        assertEquals("loop-error-policy", o.getString("event"))
        assertEquals(1, o.getInt("attempt"))
        assertEquals("transient", o.getString("error_class"))
        assertTrue(o.getBoolean("retry"))
        assertFalse(o.getBoolean("replay_allowed"))
        assertEquals(1000L, o.getLong("backoff_ms"))
    }

    // ------------------------------------------------------------ effect log

    @Test
    fun `one execution id produces one effect`() {
        val l = LoopEffectLog()
        assertTrue(l.begin("c1", "shell_execute"))
        assertFalse(l.begin("c1", "shell_execute"))
        assertTrue(l.markRunning("c1"))
        assertFalse(l.markRunning("c1"))
        assertTrue(l.seal("c1", "sha256:abc"))
        assertFalse(l.seal("c1", "sha256:other"))
        assertEquals("sha256:abc", l.snapshot().single().resultDigest)
        assertEquals(0, l.residualTools())
    }

    @Test
    fun `cancel drains unsealed effects and leaves no residual tool`() {
        val l = LoopEffectLog()
        l.begin("a", "shell_execute"); l.markRunning("a"); l.seal("a", "d1")
        l.begin("b", "shell_execute"); l.markRunning("b")
        l.begin("c", "minis-find")
        assertEquals(2, l.residualTools())
        val report = l.cancel()
        assertEquals(2, report.drained.size)
        assertEquals(0, report.residual)
        assertFalse(report.replayAllowed)
        assertEquals(0, l.residualTools())
        assertEquals(LoopEffectLog.EffectState.SEALED, l.snapshot().first { it.id == "a" }.state)
        assertEquals(LoopEffectLog.EffectState.UNKNOWN, l.snapshot().first { it.id == "b" }.state)
        assertEquals(LoopEffectLog.EffectState.UNKNOWN, l.snapshot().first { it.id == "c" }.state)
    }

    @Test
    fun `resume reuses only sealed results`() {
        val l = LoopEffectLog()
        l.begin("a", "minis-find", idempotent = true); l.seal("a", "d1")
        l.begin("b", "shell_execute"); l.markUnknown("b")
        val plan = l.resume()
        assertEquals(listOf("a"), plan.reusable.map { it.id })
        assertEquals(listOf("b"), plan.unknown.map { it.id })
        assertFalse(plan.replayAllowed)
    }

    @Test
    fun `1000 random point kills never replay an unknown effect`() {
        val rnd = Random(7788L)
        var replays = 0
        var consistent = 0
        for (run in 0 until 1_000) {
            val l = LoopEffectLog()
            val count = 1 + rnd.nextInt(6)
            for (i in 0 until count) {
                val id = "run$run-call$i"
                l.begin(id, if (i % 2 == 0) "minis-find" else "shell_execute", i % 2 == 0)
                l.markRunning(id)
                when (rnd.nextInt(3)) {
                    0 -> l.seal(id, "digest-$i")
                    1 -> l.markUnknown(id)
                    else -> Unit // killed mid-flight
                }
            }
            val report = l.cancel()
            val plan = l.resume()
            if (plan.replayAllowed || report.replayAllowed) replays++
            val allAccounted = l.snapshot().size == count &&
                l.snapshot().none { it.state == LoopEffectLog.EffectState.RUNNING } &&
                plan.reusable.none { it.state == LoopEffectLog.EffectState.UNKNOWN }
            if (allAccounted && report.residual == 0) consistent++
        }
        assertEquals("UNKNOWN effects must never be replayed", 0, replays)
        assertEquals("every point kill must leave a consistent log", 1_000, consistent)
    }

    @Test
    fun `the effect line is parseable NDJSON`() {
        val l = LoopEffectLog()
        l.begin("a", "shell_execute"); l.markRunning("a"); l.seal("a", "d1")
        l.begin("b", "shell_execute"); l.markRunning("b")
        val report = l.cancel()
        val o = org.json.JSONObject(l.line(report))
        assertEquals("loop-effect", o.getString("event"))
        assertEquals(2, o.getInt("effects"))
        assertEquals(1, o.getInt("sealed"))
        assertEquals(1, o.getInt("unknown"))
        assertEquals(0, o.getInt("residual_tools"))
        assertTrue(o.getBoolean("cancelled"))
        assertEquals(1, o.getInt("drained"))
        assertFalse(o.getBoolean("replay_allowed"))
    }

    @Test
    fun `every loop exit reason maps to a stop priority`() {
        assertEquals(LoopStateMachine.StopPriority.BUDGET, LoopStateMachine.stopPriorityFor("budget-token-cap", true))
        assertEquals(LoopStateMachine.StopPriority.BUDGET, LoopStateMachine.stopPriorityFor("turn-cap", false))
        assertEquals(LoopStateMachine.StopPriority.CONTEXT_UNRECOVERABLE, LoopStateMachine.stopPriorityFor("context-full", true))
        assertEquals(LoopStateMachine.StopPriority.GUARDRAIL, LoopStateMachine.stopPriorityFor("guardrail", true))
        assertEquals(LoopStateMachine.StopPriority.PROVIDER_UNAVAILABLE, LoopStateMachine.stopPriorityFor("provider-unavailable", false))
        assertEquals(LoopStateMachine.StopPriority.CANCELLED, LoopStateMachine.stopPriorityFor("cancelled", false))
        assertEquals(LoopStateMachine.StopPriority.MODEL_FINAL, LoopStateMachine.stopPriorityFor("max-tokens", true))
        assertEquals(LoopStateMachine.StopPriority.MODEL_FINAL, LoopStateMachine.stopPriorityFor("refusal", true))
        assertEquals(LoopStateMachine.StopPriority.MODEL_FINAL, LoopStateMachine.stopPriorityFor("no-tool-calls", true))
        assertEquals(LoopStateMachine.StopPriority.BUDGET, LoopStateMachine.stopPriorityFor("tool-only-stop", false))
    }

    @Test
    fun `a late terminate cannot rewrite a sealed exit`() {
        var s = LoopStateMachine.initial()
        s = LoopStateMachine.advance(s, LoopStateMachine.Phase.MODEL_REQUEST, 7)
        s = LoopStateMachine.terminate(
            s,
            LoopStateMachine.stopPriorityFor("context-full", true),
            "context-full",
            false,
        )
        val first = s.terminal
        s = LoopStateMachine.terminate(s, LoopStateMachine.StopPriority.CONTINUE, "late-tool-result", true)
        assertEquals(first, s.terminal)
        assertEquals(1, s.illegalTransitions)
        assertTrue(s.sealed)
    }
}
