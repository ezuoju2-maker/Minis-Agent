package com.openminis.app.ui.chat

import com.openminis.app.ProductionSources
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The exit branches of one agent loop, in the order they must be evaluated.
 *
 * This test exists because of a real mistake: while auditing, `length`/`max_tokens`
 * was read as "an empty turn that ends silently", and a fix was written for it.
 * It was wrong — the truncation branch sits *above* the empty-turn check and does
 * the right thing already. Eleven thousand lines of loop are easy to misread, so
 * the precedence is pinned here as a source contract: change the order and this
 * fails before a user ever sees the difference.
 */
class LoopExitBranchOrderTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    private fun at(needle: String, from: Int = 0): Int {
        val i = vm.indexOf(needle, from)
        assertTrue("missing loop marker: $needle", i > 0)
        return i
    }

    @Test
    fun `the no-tool exit evaluates its branches in exactly this order`() {
        val noToolExit = at("runAgentLoop turn=\$turn no tool calls → break")
        val dsml = at("DsmlLeak.marker(dsmlReasoning)", noToolExit)
        val refusal = at("StopReasons.isRefusal(turnFinishReason)) {", noToolExit)
        val maxTokens = at("StopReasons.isMaxTokens(turnFinishReason) && !closingRequestDue", noToolExit)
        val emptyTurn = at("val isEmptyTurn = EmptyTurnRecovery.shouldClassifyAsEmptyTurn(", noToolExit)
        val scheduledNudge = at("if (scheduledResumeNudgeOwed && !isEmptyTurn", noToolExit)
        val steer = at("HelperRunner.shouldContinueForSteer(", noToolExit)
        val finalBreak = at("stopDiagExit = when {", noToolExit)

        val order = listOf(
            "no-tool exit" to noToolExit,
            "dsml leak" to dsml,
            "refusal" to refusal,
            "max tokens" to maxTokens,
            "empty turn" to emptyTurn,
            "scheduled nudge" to scheduledNudge,
            "steer" to steer,
            "normal break" to finalBreak,
        )
        for (i in 1 until order.size) {
            assertTrue(
                "${order[i - 1].first} must come before ${order[i].first}",
                order[i - 1].second < order[i].second,
            )
        }
        assertTrue(
            "unresolved verification keeps its own exit reason",
            vm.substring(finalBreak, minOf(finalBreak + 260, vm.length))
                .contains("\"verification-unresolved\" -> \"verification-unresolved\""),
        )
    }

    @Test
    fun `truncation is reported and resumable, and does not fall through to recovery`() {
        val start = at("StopReasons.isMaxTokens(turnFinishReason) && !closingRequestDue")
        val end = at("val isEmptyTurn = EmptyTurnRecovery.shouldClassifyAsEmptyTurn(", start)
        val branch = vm.substring(start, end)
        assertTrue("shows the truncation notice", branch.contains("R.string.chat_error_max_tokens_truncated"))
        assertTrue("offers resume", branch.contains("_canResume.value = true"))
        assertTrue("ends the loop normally", branch.contains("loopExitedNormally = true"))
        assertTrue("breaks out", branch.contains("break"))
        assertTrue(
            "a sub-agent owed its closing request keeps that path",
            vm.indexOf("val closingRequestDue = com.openminis.app.agent.jobs.HelperRunner.shouldSendClosingRequest(") in 1 until start,
        )
    }

    @Test
    fun `an empty turn that gives up always tells the user and offers resume`() {
        val giveUp = at("[B13-diag] empty turn give-up")
        val next = at("if (closingRequestDue) {", giveUp)
        val block = vm.substring(giveUp, next)
        assertTrue("explains why", block.contains("setInlineError(hint)"))
        assertTrue("marks the interruption", block.contains("markLiveInterruption()"))
        assertTrue("offers resume", block.contains("_canResume.value = true"))
        assertTrue("does not claim a clean stop", !block.contains("loopExitedNormally = true"))
    }

    @Test
    fun `a leaked reasoning turn is removed from history, not answered`() {        val start = at("DsmlLeak.marker(dsmlReasoning)")
        val end = at("val deferredAskShown", start)
        val block = vm.substring(start, end)
        assertTrue(block.contains("agentHistory.removeAt(agentHistory.size - 1)"))
        assertTrue(block.contains("loopExitedNormally = true"))
        assertTrue("a leaked turn is a max-tokens stop", block.contains("stopDiagExit = \"max-tokens\""))
    }

    @Test
    fun `budget exhaustion keeps its own reason in the exit log`() {
        assertTrue(
            "预算耗尽的分支必须把原因写进 stopDiagExit",
            at("stopDiagExit = \"budget-\${budgetSnap.reason}\"") > 0,
        )
        val exitLog = at("[stop-diag] runAgentLoop EXIT reason=")
        val block = vm.substring(exitLog, minOf(exitLog + 240, vm.length))
        assertTrue(
            "退出日志不能把预算耗尽改写回 turn-cap：两个原因在日志里必须可区分",
            !block.contains("else \"turn-cap\""),
        )
    }
}
