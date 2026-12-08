package com.openminis.app.data.context

import com.openminis.app.data.ContextSizeMeter
import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextLedgerTest {

    private fun user(text: String) = LLMMessage(
        role = LLMMessage.Role.USER,
        content = text,
        contentParts = listOf(AgentContentPart.Text(text)),
    )

    private fun assistant(vararg parts: AgentContentPart) = LLMMessage(
        role = LLMMessage.Role.ASSISTANT,
        content = "",
        contentParts = parts.toList(),
    )

    @Test
    fun `tool results own the largest share of a shell-heavy history`() {
        val messages = listOf(
            user("look at the repo"),
            assistant(AgentContentPart.ToolUse("t1", "shell_execute", JSONObject("""{"command":"ls"}"""))),
            LLMMessage(
                role = LLMMessage.Role.USER,
                content = "",
                contentParts = listOf(
                    AgentContentPart.ToolResult("t1", "shell_execute", "x".repeat(20_000)),
                ),
            ),
        )
        val report = ContextLedger.of(messages, fixedTokens = 1_000, window = 100_000)
        assertEquals("results", report.largest?.name)
        assertTrue("total must include the fixed prompt", report.total > 1_000)
        assertEquals(8, report.segments.size)
        assertTrue(report.line().contains("largest=results"))
        assertTrue(report.line().contains("results="))
    }

    @Test
    fun `every segment is present even when empty`() {
        val report = ContextLedger.of(listOf(user("hi")), fixedTokens = 500, window = 0)
        assertEquals(8, report.segments.size)
        assertEquals(0.0, report.fillRatio, 0.0001)
        assertTrue(report.line().contains("fixed=500"))
    }

    @Test
    fun `image bytes are counted once and as images`() {
        val png = ByteArray(4096) { 1 }
        val messages = listOf(
            LLMMessage(
                role = LLMMessage.Role.USER,
                content = "",
                contentParts = listOf(
                    AgentContentPart.ToolResult("t1", "file_read", "ok", imageData = png, imageMimeType = "image/png"),
                ),
            ),
        )
        val report = ContextLedger.of(messages, fixedTokens = 0, window = 200_000)
        val images = report.segments.first { it.name == "images" }.tokens
        assertTrue("image must be counted", images > 0)
        assertEquals("images", report.largest?.name)
    }

    @Test
    fun `audio is billed by duration, not by base64 length`() {
        // 400_000 base64 chars decode to 300_000 bytes. At 16 kHz mono 16-bit PCM
        // that is 9.375 s, billed at 32 tokens/s plus a fixed per-attachment overhead.
        val wav = LLMMessage.AudioPart(format = "wav", base64Data = "A".repeat(400_000))
        assertEquals(316, ContextSizeMeter.audioTokens(wav))
        assertEquals(0, ContextSizeMeter.audioTokens(LLMMessage.AudioPart("wav", "")))

        val report = ContextLedger.of(
            listOf(LLMMessage(role = LLMMessage.Role.USER, content = "", audioParts = listOf(wav))),
            fixedTokens = 0,
            window = 100_000,
        )
        assertEquals(316, report.segments.first { it.name == "audio" }.tokens)
        assertTrue(report.line().contains("audio="))
    }

    @Test
    fun `assistant text and reasoning are separate segments`() {
        val messages = listOf(
            LLMMessage(
                role = LLMMessage.Role.ASSISTANT,
                content = "answer",
                contentParts = listOf(AgentContentPart.Text("answer")),
                reasoningContent = "thinking about it",
            ),
        )
        val report = ContextLedger.of(messages, fixedTokens = 0, window = 10_000)
        assertTrue(report.segments.first { it.name == "reply" }.tokens > 0)
        assertTrue(report.segments.first { it.name == "reasoning" }.tokens > 0)
    }
}
