package com.openminis.app.evals

import com.openminis.app.agent.InterruptedTailDetector
import com.openminis.app.agent.InterruptedTailShape
import com.openminis.app.agent.ToolLoopDetector
import com.openminis.app.agent.Level
import com.openminis.app.data.ContextPolicy
import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage
import com.openminis.app.tools.BatchToolOrder
import com.openminis.app.tools.ToolResultTrim
import com.openminis.app.ui.chat.EmptyTurnRecovery
import org.junit.Test

/**
 * Loop-invariant evals — the black-box contract of one agent turn.
 *
 * These are the decisions that decide what a user sees when the model stops
 * talking, when a tool output is huge, when the model spins on the same call,
 * and when a turn was cut off midway. They are pure functions, so they can be
 * pinned here without a network or an emulator; a regression in any of them is
 * a user-visible failure (silent empty reply, lost error line, runaway loop).
 */
class LoopInvariantEvalSuiteTest {

    @Test
    fun emptyTurnAndTruncationContract() {
        val card = EvalScorecard("loop-invariants")

        // --- empty turns must never end silently ---------------------------
        card.check("clean stop with nothing to show is an empty turn") {
            EmptyTurnRecovery.shouldClassifyAsEmptyTurn(hasText = false, hasToolCall = false, stopReason = "stop") &&
                EmptyTurnRecovery.shouldClassifyAsEmptyTurn(false, false, "end_turn") &&
                EmptyTurnRecovery.shouldClassifyAsEmptyTurn(false, false, null)
        }
        card.check("text or tool call means the turn is not empty") {
            !EmptyTurnRecovery.shouldClassifyAsEmptyTurn(true, false, "stop") &&
                !EmptyTurnRecovery.shouldClassifyAsEmptyTurn(false, true, "tool_use")
        }
        card.check("a truncated turn is never nudged as an empty turn") {
            // length / max_tokens have their own branch (truncation notice + Resume),
            // so the empty-turn recovery must not stack a second reminder on top.
            !EmptyTurnRecovery.shouldClassifyAsEmptyTurn(false, false, "length") &&
                !EmptyTurnRecovery.shouldClassifyAsEmptyTurn(false, false, "max_tokens") &&
                !EmptyTurnRecovery.shouldClassifyAsEmptyTurn(false, false, "max_output_tokens")
        }
        card.check("refusals are surfaced, never nudged") {
            !EmptyTurnRecovery.shouldClassifyAsEmptyTurn(false, false, "refusal") &&
                !EmptyTurnRecovery.shouldClassifyAsEmptyTurn(false, false, "content_filter")
        }
        card.check("a blank or upper-case stop reason is not guessed into a recovery") {
            !EmptyTurnRecovery.shouldClassifyAsEmptyTurn(false, false, "") &&
                !EmptyTurnRecovery.shouldClassifyAsEmptyTurn(false, false, "STOP")
        }
        card.check("empty-turn recovery stops after one reminder") {
            // plan() must give up instead of nudging forever
            val history = listOf(
                LLMMessage(
                    role = LLMMessage.Role.USER,
                    content = "do the thing",
                    contentParts = listOf(AgentContentPart.Text("do the thing")),
                ),
            )
            EmptyTurnRecovery.plan(history, alreadyFired = true) is EmptyTurnRecovery.Plan.GiveUp
        }

        // --- interrupted turns are recognisable ---------------------------
        card.check("assistant tail with an unanswered tool_use is an interrupted turn") {
            val tail = LLMMessage(
                role = LLMMessage.Role.ASSISTANT,
                content = "",
                contentParts = listOf(AgentContentPart.ToolUse("call_1", "shell_execute", org.json.JSONObject())),
            )
            InterruptedTailDetector.classify(tail) == InterruptedTailShape.ASSISTANT_TOOL_USE &&
                InterruptedTailDetector.isInterrupted(tail)
        }
        card.check("a plain assistant answer is not an interrupted turn") {
            val tail = LLMMessage(
                role = LLMMessage.Role.ASSISTANT,
                content = "done",
                contentParts = listOf(AgentContentPart.Text("done")),
            )
            !InterruptedTailDetector.isInterrupted(tail)
        }

        card.writeTo()
        card.assertAllPassed()
    }

    @Test
    fun toolResultBudgetContract() {
        val card = EvalScorecard("tool-output-budget")

        val bigLog = buildString {
            for (i in 1..1_200) {
                when (i) {
                    600 -> appendLine("FATAL: out of memory at worker 3")
                    else -> appendLine("line $i ok")
                }
            }
        }
        val trimmed = ToolResultTrim.trim(bigLog, maxLines = 100, maxChars = 8_000)

        card.check("huge output is trimmed") { trimmed.wasTrimmed && trimmed.keptLines < trimmed.originalLines }
        card.check("error lines survive the trim") {
            trimmed.text.contains("FATAL: out of memory")
        }
        card.check("the tail survives the trim") { trimmed.text.contains("line 1200 ok") }
        card.check("the head survives the trim") { trimmed.text.contains("line 2 ok") }
        card.check("the model is told what was dropped and how to get it back") {
            val notice = trimmed.noticeWithSpill("/tmp/full.log")
            notice.contains("truncated") && notice.contains("/tmp/full.log") && notice.contains("file_read")
        }
        card.check("small output passes through untouched") {
            val small = ToolResultTrim.trim("ok\nfine")
            !small.wasTrimmed && small.text == "ok\nfine"
        }

        card.writeTo()
        card.assertAllPassed()
    }

    @Test
    fun loopAndBatchOrderingContract() {
        val card = EvalScorecard("loop-control")

        // --- the same call with the same result must escalate -------------
        val detector = ToolLoopDetector()
        var sawWarning = false
        repeat(12) {
            detector.record("wait_for", mapOf("seconds" to 5), result = "still running")
            if (detector.check("wait_for", mapOf("seconds" to 5)).level != Level.NONE) sawWarning = true
        }
        card.check("repeating a no-progress poll raises a warning") { sawWarning }

        val different = ToolLoopDetector()
        var differentWarned = false
        repeat(6) { i ->
            different.record("wait_for", mapOf("seconds" to i), result = "still running")
            if (different.check("wait_for", mapOf("seconds" to i + 1)).level != Level.NONE) differentWarned = true
        }
        card.check("different arguments are not treated as a loop") { !differentWarned }

        // --- reads must never race ahead of the writes they depend on -----
        val batch = listOf("file_write", "file_read", "file_write", "file_read")
        card.check("a read waits for earlier writes") {
            BatchToolOrder.writersBefore(3, batch) == listOf(0, 2)
        }
        card.check("write-then-read is ordered, read-only batch is not") {
            BatchToolOrder.needsOrdering(batch) && !BatchToolOrder.needsOrdering(listOf("file_read", "grep"))
        }
        card.check("dependency waves keep order and stay parallel elsewhere") {
            // write0 / write2 have no dependencies, so they share wave 0;
            // each read waits for the writer before it, landing in wave 1.
            BatchToolOrder.waves(batch) == listOf(listOf(0, 2), listOf(1, 3))
        }

        card.writeTo()
        card.assertAllPassed()
    }

    @Test
    fun toolArgumentRepairContract() {
        val card = EvalScorecard("tool-argument-repair")
        val tool = com.openminis.app.data.model.AgentToolDefinition(
            name = "file_read",
            description = "read a file",
            parameters = mapOf(
                "path" to com.openminis.app.data.model.AgentToolParam("string", "file path"),
            ),
            required = listOf("path"),
        )

        card.check("a truncated argument tail is salvaged instead of dropped") {
            val args = org.json.JSONObject()
            com.openminis.app.provider.ToolJsonRepair.repair(
                "file_read", args, rawTail = """{"path":"/tmp/a.txt""", tools = listOf(tool),
            )
            args.optString("path") == "/tmp/a.txt"
        }
        card.check("a near-miss field name is mapped onto the schema") {
            val args = org.json.JSONObject().put("pth", "/tmp/b.txt")
            com.openminis.app.provider.ToolJsonRepair.repair("file_read", args, null, listOf(tool))
            args.optString("path") == "/tmp/b.txt" && !args.has("pth")
        }
        card.check("an unknown tool gets no speculative repair") {
            val args = org.json.JSONObject()
            com.openminis.app.provider.ToolJsonRepair.repair("nope", args, """{"a":1}""", listOf(tool)).isEmpty()
        }

        card.writeTo()
        card.assertAllPassed()
    }

    @Test
    fun toolCacheContract() {
        val card = EvalScorecard("tool-cache-safety")
        val read = com.openminis.app.tools.ToolResultCache

        card.check("only read-only tools are cacheable") {
            read.keyFor("file_read", """{"path":"/tmp/a"}""") != null &&
                read.keyFor("file_write", """{"path":"/tmp/a"}""") == null &&
                read.keyFor("shell_execute", """{"command":"ls"}""") == null
        }
        card.check("the cache key ignores presentation-only fields") {
            read.keyFor("file_read", """{"path":"/tmp/a","tool_title":"Read a"}""") ==
                read.keyFor("file_read", """{"path":"/tmp/a"}""")
        }
        card.check("any write invalidates every cached read") {
            read.invalidateAll()
            val key = read.keyFor("file_read", """{"path":"/tmp/b"}""")!!
            read.put(key, "contents")
            read.get(key) == "contents" && run { read.invalidateAll(); read.get(key) == null }
        }
        card.check("a stale read expires instead of being served") {
            read.invalidateAll()
            val key = read.keyFor("file_read", """{"path":"/tmp/c"}""")!!
            read.put(key, "contents", now = 0L)
            read.get(key, now = 1_000L, ttlMs = 300_000L) == "contents" &&
                read.get(key, now = 400_000L, ttlMs = 300_000L) == null
        }

        card.writeTo()
        card.assertAllPassed()
    }

    @Test
    fun contextPressureContract() {
        val card = EvalScorecard("context-pressure")

        val policy = ContextPolicy(
            offloadThreshold = 60_000,
            offloadTarget = 30_000,
            compactThreshold = 0,
            exhaustedOnly = false,
            manualCompactAllowed = true,
        )
        card.check("a small conversation is left alone") {
            policy.check(10_000, 200_000) == ContextPolicy.CheckResult.OK
        }
        card.check("offloading starts at the offload threshold") {
            !policy.shouldOffload(59_999) && policy.shouldOffload(60_000)
        }
        card.check("a full window asks to compact when compaction is allowed") {
            policy.check(200_000, 200_000) == ContextPolicy.CheckResult.NEEDS_COMPACT
        }
        card.check("with no compaction left the turn must stop") {
            val noCompact = policy.copy(manualCompactAllowed = false)
            noCompact.check(200_000, 200_000) == ContextPolicy.CheckResult.EXHAUSTED
        }
        card.check("an in-loop stop is silent-but-safe, not a retry") {
            ContextPolicy.inLoopStep(
                verdict = ContextPolicy.CheckResult.EXHAUSTED,
                measured = 200_000, rawTokens = 200_000, window = 200_000,
                canCompact = true, ratio = 1.0, uncalibratedSendUsed = false,
            ) == ContextPolicy.InLoopStep.STOP
        }

        card.writeTo()
        card.assertAllPassed()
    }
}
