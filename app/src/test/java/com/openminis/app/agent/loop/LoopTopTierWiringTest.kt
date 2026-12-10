package com.openminis.app.agent.loop

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The new loop primitives must actually be called by the loop body. */
class LoopTopTierWiringTest {

    private val loop: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val state: String by lazy { ProductionSources.read("agent/loop/LoopStateMachine.kt") }
    private val errors: String by lazy { ProductionSources.read("agent/loop/LoopErrorPolicy.kt") }
    private val effects: String by lazy { ProductionSources.read("agent/loop/LoopEffectLog.kt") }

    @Test
    fun `the state machine owns an explicit phase table and arbitration`() {
        for (marker in listOf(
            "enum class Phase", "enum class StopPriority", "val ALLOWED",
            "fun arbitrate(", "fun terminate(", "fun advance(", "fun line(",
            "board01-1",
        )) {
            assertTrue("LoopStateMachine missing $marker", state.contains(marker))
        }
        assertTrue("CANCELLED must outrank BUDGET",
            state.indexOf("CANCELLED") < state.indexOf("BUDGET"))
    }

    @Test
    fun `the error policy maps the single termination vocabulary`() {
        for (marker in listOf(
            "import com.openminis.app.sandbox.ShellTermination",
            "enum class ErrorClass", "fun classify(", "fun backoffMs(", "fun decide(",
            "replayAllowed", "MAX_RETRIES_PER_CALL = 3",
        )) {
            assertTrue("LoopErrorPolicy missing $marker", errors.contains(marker))
        }
        assertTrue(errors.contains("ShellTermination.isSeccompFatalSignal"))
    }

    @Test
    fun `the effect log seals results and drains on cancel`() {
        for (marker in listOf(
            "enum class EffectState", "fun begin(", "fun seal(", "fun markUnknown(",
            "fun cancel(", "fun resume(", "fun residualTools(", "replayAllowed",
        )) {
            assertTrue("LoopEffectLog missing $marker", effects.contains(marker))
        }
    }

    @Test
    fun `the loop body creates and advances the state machine`() {
        assertTrue(loop.contains("LoopStateMachine.initial()"))
        val advances = loop.split("LoopStateMachine.advance(").size - 1
        assertTrue("loop must advance the state per turn, got $advances", advances >= 1)
        assertTrue(loop.contains("LoopStateMachine.line(loopState)"))
        assertTrue(loop.contains("LoopStateMachine.arbitrate("))
        assertTrue(loop.contains("LoopStateMachine.terminate("))
    }

    @Test
    fun `budget exhaustion is sealed by arbitration not a bare break`() {
        val block = loop.substringAfter("if (budgetSnap.exhausted) {").substringBefore("AppLogger.warning(")
        assertTrue(block.contains("LoopStateMachine.arbitrate("))
        assertTrue(block.contains("StopPriority.BUDGET"))
        assertTrue(block.contains("LoopStateMachine.terminate("))
    }

    @Test
    fun `the loop body records and seals tool effects`() {
        assertTrue(loop.contains("LoopEffectLog()"))
        assertTrue(loop.contains("loopEffects.begin("))
        assertTrue(loop.contains("loopEffects.seal(") || loop.contains("loopEffects.markUnknown("))
        assertTrue(loop.contains("loopEffects.cancel("))
        assertTrue(loop.contains("loopEffects.line("))
        assertTrue("error policy must be consulted on tool outcomes",
            loop.contains("LoopErrorPolicy.line("))
    }

    @Test
    fun `cancellation and all exits are wired into the loop body`() {
        assertTrue("cancellation must propagate out of the loop body",
            loop.contains("catch (ce: kotlinx.coroutines.CancellationException)"))
        assertTrue("an unexpected failure must not be swallowed",
            loop.contains("catch (t: Throwable)"))
        assertTrue("every exit must seal a terminal reason",
            loop.contains("if (!loopState.sealed)"))
        assertTrue("exit reasons must use one shared priority mapping",
            loop.contains("stopPriorityFor(stopDiagExit, loopExitedNormally)"))
    }

    @Test
    fun `the new objects stay pure JVM`() {
        for (src in listOf(state, errors, effects)) {
            assertFalse("no Android import", src.contains("import android."))
            assertFalse("no org.json import", src.contains("import org.json"))
        }
    }
}
