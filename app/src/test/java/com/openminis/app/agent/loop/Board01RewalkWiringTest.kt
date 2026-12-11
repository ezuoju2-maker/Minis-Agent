package com.openminis.app.agent.loop

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rewalk additions must be called by the loop body, not only by tests. */
class Board01RewalkWiringTest {

    private val loop: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val digest: String by lazy { ProductionSources.read("agent/loop/LoopRunDigest.kt") }
    private val ledger: String by lazy { ProductionSources.read("agent/CheckpointLedger.kt") }
    private val deadline: String by lazy { ProductionSources.read("agent/DeadlineBudget.kt") }

    @Test
    fun `the checkpoint ledger is a real production dependency`() {
        assertTrue(loop.contains("CheckpointLedger()"))
        assertTrue(loop.contains("loopCheckpoints.record("))
        assertTrue(loop.contains("loopCheckpoints.all()"))
        assertTrue(loop.contains("loopCheckpoints.nextActionable()"))
        val recordBlock = loop.substringAfter("fun recordLoopState()")
            .substringBefore("fun recordLoopCheckpoint()")
        assertTrue("recordLoopState must write a checkpoint", recordBlock.contains("loopCheckpoints.record("))
        assertTrue(recordBlock.contains("loopState.terminal?.let"))
    }

    @Test
    fun `the deadline budget is a real production dependency`() {
        assertTrue(loop.contains("DeadlineBudget("))
        assertTrue(loop.contains("loopDeadline.urgency()"))
        assertTrue(loop.contains("loopDeadline.remaining()"))
        assertTrue(loop.contains("loopDeadline.hint()"))
        assertTrue("helper runs must use the same wall-clock allowance as TurnBudget",
            loop.contains("SUBAGENT_MAX_WALL_CLOCK_MS"))
        assertTrue(loop.contains("DEFAULT_MAX_WALL_CLOCK_MS"))
        assertTrue(loop.contains("System.nanoTime() / 1_000_000L"))
    }

    @Test
    fun `both the normal and the aborted exit emit the run digest`() {
        assertTrue(loop.contains("recordLoopArtifacts(report)"))
        assertTrue(loop.contains("recordLoopArtifacts(loopReplay)"))
        assertTrue(loop.contains("LoopRunDigest.build("))
        assertTrue(loop.contains("LoopRunDigest.line(digest)"))
        assertTrue(loop.contains("digest.consistent"))
        assertTrue(loop.contains("run evidence inconsistent"))
    }

    @Test
    fun `the two new evidence lines are emitted from the loop body`() {
        // The loop writes these as escaped Kotlin string literals; assert the
        // event names and the escaping, not a bare JSON fragment.
        assertTrue(loop.contains("loop-checkpoint"))
        assertTrue(loop.contains("loop-deadline"))
        assertTrue(loop.contains("LoopTrace.escape(next)"))
        assertTrue(loop.contains("LoopTrace.escape(hint)"))
        assertTrue(digest.contains("const val TAG = \"loop-digest\""))
    }

    @Test
    fun `the new loop component stays pure JVM`() {
        assertFalse("no Android import", digest.contains("import android."))
        assertFalse("no org.json import", digest.contains("import org.json"))
        assertTrue(digest.contains("object LoopRunDigest"))
    }

    @Test
    fun `the two ledgers are shipped production classes`() {
        assertTrue(ledger.contains("class CheckpointLedger"))
        assertTrue(deadline.contains("class DeadlineBudget"))
    }
}
