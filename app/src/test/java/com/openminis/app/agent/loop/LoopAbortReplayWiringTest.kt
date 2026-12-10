package com.openminis.app.agent.loop

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Aborted runs must emit the same evidence as normal ones. */
class LoopAbortReplayWiringTest {

    private val loop: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val replay: String by lazy { ProductionSources.read("agent/loop/LoopReplayVerifier.kt") }

    @Test
    fun `cancellation drains effects and seals a terminal`() {
        assertTrue(loop.contains("emitAbortedArtifacts(\"cancelled\", false)"))
        assertTrue(loop.contains("withContext(kotlinx.coroutines.NonCancellable)"))
        assertTrue(loop.contains("throw ce"))
    }

    @Test
    fun `unexpected failures also drain effects and seal a terminal`() {
        assertTrue(loop.contains("emitAbortedArtifacts(\"error\", false)"))
        assertTrue(loop.contains("catch (t: Throwable)"))
        assertTrue(loop.contains("throw t"))
    }

    @Test
    fun `the aborted path keeps the effect drain and replay check`() {
        val block = loop.substringAfter("fun emitAbortedArtifacts")
            .substringBefore("var helperWrapUpInjected")
        assertTrue(block.contains("loopEffects.cancel("))
        assertTrue(block.contains("LoopReplayVerifier.verify("))
        assertTrue(block.contains("LoopStateMachine.terminate("))
    }

    @Test
    fun `every state line goes through one recorder`() {
        assertTrue(loop.contains("fun recordLoopState()"))
        assertTrue(loop.contains("LoopStateMachine.line(loopState)"))
        assertTrue(loop.contains("loopStateLines.add(line)"))
        assertTrue(loop.contains("LoopReplayVerifier.verify("))
    }

    @Test
    fun `the replay verifier stays pure JVM`() {
        assertFalse("no Android import", replay.contains("import android."))
        assertFalse("no org.json import", replay.contains("import org.json"))
        assertTrue(replay.contains("object LoopReplayVerifier"))
    }
}
