package com.openminis.app.agent.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopTraceTest {

    private fun record(
        outcome: String = "continue",
        finish: String? = "tool_use",
        tools: List<String> = listOf("shell_execute", "file_read"),
    ) = LoopTurnRecord(
        sequence = 3,
        turn = 3,
        maxTurns = 500,
        finishReason = finish,
        toolNames = tools,
        outcome = outcome,
        pressure = "NORMAL",
        elapsedMs = 12_345L,
        contextTokens = 8_192L,
    )

    @Test
    fun `a trace line carries every field a replay needs`() {
        val line = record().line()
        assertTrue(line.startsWith("{"))
        assertTrue(line.endsWith("}"))
        assertTrue(line.contains("\"seq\":3"))
        assertTrue(line.contains("\"turn\":3"))
        assertTrue(line.contains("\"max_turns\":500"))
        assertTrue(line.contains("\"finish\":\"tool_use\""))
        assertTrue(line.contains("\"tools\":\"shell_execute,file_read\""))
        assertTrue(line.contains("\"outcome\":\"continue\""))
        assertTrue(line.contains("\"pressure\":\"NORMAL\""))
        assertTrue(line.contains("\"elapsed_ms\":12345"))
        assertTrue(line.contains("\"ctx_tokens\":8192"))
        assertTrue(line.contains("\"phase\":\"unknown\""))
        assertTrue(line.contains("\"stop_reason\":\"none\""))
    }
    @Test
    fun `a turn records its phase and the sealed stop reason`() {
        val line = LoopTrace.line(
            sequence = 7,
            turn = 7,
            maxTurns = 500,
            finishReason = "end_turn",
            toolNames = emptyList(),
            outcome = "stop:model_final",
            pressure = "CRITICAL",
            elapsedMs = 100L,
            contextTokens = 2048L,
            phase = "finalizing",
            stopReason = "model_final:decision-no-tool-calls",
        )
        assertTrue(line.contains("\"phase\":\"finalizing\""))
        assertTrue(line.contains("\"stop_reason\":\"model_final:decision-no-tool-calls\""))
    }

    @Test
    fun `phase and stop reason are escaped like every other string field`() {
        val line = LoopTurnRecord(
            sequence = 1, turn = 1, maxTurns = 8, finishReason = null,
            toolNames = emptyList(), outcome = "stop", pressure = "NORMAL",
            elapsedMs = 0L, contextTokens = 0L,
            phase = "tool_result\nnext", stopReason = "fatal:bad\tline",
        ).line()
        assertFalse(line.contains("\n"))
        assertTrue(line.contains("tool_result\\nnext"))
        assertTrue(line.contains("bad\\tline"))
    }


    @Test
    fun `a missing finish reason is written as none, not null`() {
        val line = record(finish = null).line()
        assertTrue(line.contains("\"finish\":\"none\""))
    }

    @Test
    fun `quotes and newlines cannot break the line`() {
        val line = record(outcome = "stop:\"no\"\nway", tools = listOf("a\"b")).line()
        assertFalse(line.contains("\n"))
        assertTrue(line.contains("\\\"no\\\""))
        assertTrue(line.contains("\\n"))
        assertTrue(line.contains("a\\\"b"))
    }

    @Test
    fun `an unknown outcome still produces one parseable object`() {
        val line = LoopTrace.line(
            sequence = 0,
            turn = 0,
            maxTurns = 8,
            finishReason = "end_turn",
            toolNames = emptyList(),
            outcome = "stop",
            pressure = "CRITICAL",
            elapsedMs = 0L,
            contextTokens = 0L,
        )
        assertEquals(1, line.count { it == '{' })
        assertEquals(1, line.count { it == '}' })
        assertTrue(line.contains("\"tools\":\"\""))
    }
}
