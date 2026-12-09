package com.openminis.app.data.context

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ObservationMaskerTest {

    private fun result(name: String, content: String, isError: Boolean = false) =
        AgentContentPart.ToolResult(id = "id-$name-$content", name = name, content = content, isError = isError)

    private fun message(vararg parts: AgentContentPart) = LLMMessage(
        role = LLMMessage.Role.USER,
        content = "",
        contentParts = parts.toList(),
    )

    /** ~2_400 chars for every tag: two masked results clear the 4_000-char ROI gate. */
    private fun big(tag: String) = "$tag " + "x".repeat(2400)

    @Test
    fun `fewer results than keepLast are left alone`() {
        val messages = listOf(message(result("shell_execute", big("a")), result("shell_execute", big("b"))))
        val r = ObservationMasker.mask(messages)
        assertEquals(0, r.maskedCount)
        assertFalse(r.applied)
        assertEquals("nothing-eligible", r.skippedReason)
        assertEquals(messages, r.messages)
    }

    @Test
    fun `old results are masked and the most recent ones stay verbatim`() {
        val messages = listOf(
            message(result("file_read", big("one"))),
            message(result("file_read", big("two"))),
            message(result("file_read", big("three"))),
            message(result("file_read", big("four"))),
        )
        val r = ObservationMasker.mask(messages)
        assertEquals(2, r.maskedCount)
        assertTrue(r.applied)
        assertNull(r.skippedReason)
        assertEquals(4, r.messages.size)
        assertTrue(ObservationMasker.isPlaceholder((r.messages[0].contentParts[0] as AgentContentPart.ToolResult).content))
        assertTrue(ObservationMasker.isPlaceholder((r.messages[1].contentParts[0] as AgentContentPart.ToolResult).content))
        assertEquals(big("three"), (r.messages[2].contentParts[0] as AgentContentPart.ToolResult).content)
        assertEquals(big("four"), (r.messages[3].contentParts[0] as AgentContentPart.ToolResult).content)
    }

    @Test
    fun `masking never removes messages or tool use ids`() {
        val use = AgentContentPart.ToolUse(id = "call-1", name = "file_read", input = org.json.JSONObject())
        val messages = listOf(
            LLMMessage(role = LLMMessage.Role.ASSISTANT, content = "", contentParts = listOf(use)),
            message(
                result("file_read", big("one")),
                result("file_read", big("two")),
                result("file_read", big("three")),
                result("file_read", big("four")),
            ),
        )
        val r = ObservationMasker.mask(messages)
        assertEquals(2, r.messages.size)
        assertEquals("call-1", (r.messages[0].contentParts[0] as AgentContentPart.ToolUse).id)
        assertEquals(4, r.messages[1].contentParts.size)
        assertEquals("id-file_read-${big("four")}", (r.messages[1].contentParts[3] as AgentContentPart.ToolResult).id)
    }

    @Test
    fun `error results are never masked`() {
        val messages = listOf(
            message(result("shell_execute", big("err1"), isError = true)),
            message(result("shell_execute", big("err2"), isError = true)),
            message(result("shell_execute", big("err3"), isError = true)),
        )
        val r = ObservationMasker.mask(messages)
        assertEquals(0, r.maskedCount)
        assertEquals("no-tool-results", r.skippedReason)
    }

    @Test
    fun `stateful tools are never masked`() {
        val names = listOf("memory_fact", "session_goal", "checkpoint", "auth", "config_read")
        val messages = names.map { n ->
            message(result(n, big("a")), result(n, big("b")), result(n, big("c")))
        }
        val r = ObservationMasker.mask(messages)
        assertEquals(0, r.maskedCount)
        assertEquals("nothing-eligible", r.skippedReason)
    }

    @Test
    fun `a rewrite that frees too little is refused`() {
        val messages = listOf(
            message(result("web_fetch", big("one"))),
            message(result("web_fetch", big("two"))),
            message(result("web_fetch", big("three"))),
            message(result("web_fetch", big("four"))),
        )
        val r = ObservationMasker.mask(messages, ObservationMasker.Config(minSavedChars = 1_000_000))
        assertEquals(0, r.maskedCount)
        assertTrue(r.skippedReason?.startsWith("roi-below-threshold:") == true)
        assertEquals(messages, r.messages)
    }

    @Test
    fun `image results keep their text and are left alone`() {
        val image = AgentContentPart.ToolResult(
            id = "img", name = "screenshot", content = big("screen"),
            imageData = ByteArray(8),
        )
        val messages = listOf(message(image, image, image))
        val r = ObservationMasker.mask(messages)
        assertEquals(0, r.maskedCount)
        assertEquals("no-tool-results", r.skippedReason)
    }

    @Test
    fun `masking is idempotent`() {
        val messages = listOf(
            message(result("file_read", big("one"))),
            message(result("file_read", big("two"))),
            message(result("file_read", big("three"))),
            message(result("file_read", big("four"))),
        )
        val first = ObservationMasker.mask(messages)
        val second = ObservationMasker.mask(first.messages)
        assertEquals(2, first.maskedCount)
        assertEquals(0, second.maskedCount)
        assertEquals(first.messages, second.messages)
    }

    @Test
    fun `placeholder names the tool and the retained count`() {
        val messages = listOf(
            message(result("web_search", big("one"))),
            message(result("web_search", big("two"))),
            message(result("web_search", big("three"))),
            message(result("web_search", big("four"))),
        )
        val stub = (ObservationMasker.mask(messages).messages[0].contentParts[0] as AgentContentPart.ToolResult).content
        assertTrue(stub.contains("web_search"))
        assertTrue(stub.contains("kept last 2"))
        assertTrue(stub.contains("Re-run the tool"))
    }

    @Test
    fun `evidence digest keeps exact errors paths versions and exit codes`() {
        val content = listOf(
            "compiling module a",
            "compiling module b",
            "ERROR: cannot open /data/workspace/app/src/Main.kt",
            "dependency conflict: com.example:lib 2.4.1 vs 3.0.0",
            "exit code: 127",
            "build finished",
        ).joinToString("\n")
        val digest = ObservationMasker.evidenceDigest(content)
        assertTrue(digest.contains("ERROR: cannot open /data/workspace/app/src/Main.kt"))
        assertTrue(digest.contains("dependency conflict"))
        assertTrue(digest.contains("exit code: 127"))
        assertFalse(digest.contains("compiling module a"))
        assertTrue(digest.length < 800)
    }

    @Test
    fun `evidence digest recognises chinese failure lines`() {
        val digest = ObservationMasker.evidenceDigest("构建开始\n错误：找不到 /data/app/build.gradle.kts\n构建结束")
        assertTrue(digest.contains("错误：找不到"))
    }

    @Test
    fun `the input list is not mutated`() {
        val original = big("untouched")
        val messages = mutableListOf(
            message(result("file_read", big("one"))),
            message(result("file_read", big("two"))),
            message(result("file_read", big("three"))),
            message(result("file_read", original)),
        )
        val before = messages.map { it.contentParts.toList() }
        val r = ObservationMasker.mask(messages)
        assertTrue(r.applied)
        assertEquals(before, messages.map { it.contentParts.toList() })
        assertEquals(original, (messages[3].contentParts[0] as AgentContentPart.ToolResult).content)
    }

    @Test
    fun `line is one parseable NDJSON object`() {
        val r = ObservationMasker.mask(
            listOf(
                message(result("file_read", big("one"))),
                message(result("file_read", big("two"))),
                message(result("file_read", big("three"))),
                message(result("file_read", big("four"))),
            ),
        )
        val line = ObservationMasker.line(7, r)
        assertTrue(line.startsWith("{"))
        assertTrue(line.endsWith("}"))
        assertTrue(line.contains("\"masked\":2"))
        assertTrue(line.contains("\"turn\":7"))
        assertFalse(line.contains("\n"))
        val json = org.json.JSONObject(line)
        assertEquals(2, json.getInt("masked"))
        assertEquals(true, json.getBoolean("applied"))
    }

    @Test
    fun `invalid configuration is rejected`() {
        try {
            ObservationMasker.Config(keepLast = 0)
            org.junit.Assert.fail("keepLast = 0 must be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message?.isNotBlank() == true)
        }
    }
}
