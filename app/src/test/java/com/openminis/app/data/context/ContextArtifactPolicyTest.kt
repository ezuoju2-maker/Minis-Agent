package com.openminis.app.data.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextArtifactPolicyTest {

    private fun decision(
        content: String,
        toolName: String = "file_read",
        toolId: String = "call-123456789",
        ext: String = "txt",
        argsHash: String = "",
        exitCode: Int? = null,
    ) = ContextArtifactPolicy.decide(
        toolName = toolName,
        toolId = toolId,
        bytes = content.toByteArray(Charsets.UTF_8),
        ext = ext,
        nowMs = 1_700_000_000_000L,
        argsHash = argsHash,
        exitCode = exitCode,
    )

    @Test
    fun `digest is a stable 64 hex string`() {
        val a = ContextArtifactPolicy.digest("hello")
        val b = ContextArtifactPolicy.digest("hello")
        assertEquals(a, b)
        assertTrue(Regex("[0-9a-f]{64}").matches(a))
        assertNotEquals(a, ContextArtifactPolicy.digest("hello "))
    }

    @Test
    fun `digest text and digest bytes agree`() {
        val text = "中文😀"
        assertEquals(
            ContextArtifactPolicy.digest(text.toByteArray(Charsets.UTF_8)),
            ContextArtifactPolicy.digest(text),
        )
    }

    @Test
    fun `tool names cannot become paths`() {
        assertEquals("tool", ContextArtifactPolicy.safeToolName(""))
        assertEquals("tool", ContextArtifactPolicy.safeToolName("..."))
        for (hostile in listOf("../../etc/passwd", "a/b", "a\\b", "..", "  ")) {
            val safe = ContextArtifactPolicy.safeToolName(hostile)
            assertFalse("$hostile -> $safe contains slash", safe.contains("/"))
            assertFalse("$hostile -> $safe contains backslash", safe.contains("\\"))
            assertFalse("$hostile -> $safe contains dot-dot", safe.contains(".."))
            assertFalse("$hostile -> $safe starts with a dot", safe.startsWith("."))
        }
    }

    @Test
    fun `file name carries the digest and a safe extension`() {
        val d = ContextArtifactPolicy.digest("x")
        val name = ContextArtifactPolicy.fileName("git/cmd", d, "JSON")
        assertTrue(name.startsWith("git_cmd_"))
        assertTrue(name.contains(d.take(ContextArtifactPolicy.HASH_CHARS)))
        assertTrue(name.endsWith(".json"))
        assertFalse(name.contains("/"))
        assertEquals("txt", ContextArtifactPolicy.safeExt("../etc"))
    }

    @Test
    fun `same content resolves to one file and different content to another`() {
        val a = decision("identical output")
        val b = decision("identical output")
        val c = decision("identical output ")
        assertEquals(a.fileName, b.fileName)
        assertEquals(a.digest, b.digest)
        assertNotEquals(a.fileName, c.fileName)
    }

    @Test
    fun `sidecar records hash bytes tool args and exit code`() {
        val d = decision("payload", argsHash = "args-abc", exitCode = 7)
        assertTrue(d.sidecarJson.contains("\"sha256\":\"${d.digest}\""))
        assertTrue(d.sidecarJson.contains("\"bytes\":${d.bytes}"))
        assertTrue(d.sidecarJson.contains("\"tool\":\"file_read\""))
        assertTrue(d.sidecarJson.contains("\"args_hash\":\"args-abc\""))
        assertTrue(d.sidecarJson.contains("\"exit_code\":7"))
        assertTrue(d.sidecarName.endsWith(".meta.json"))
    }

    @Test
    fun `a missing exit code is explicit null`() {
        val d = decision("payload")
        assertTrue(d.sidecarJson.contains("\"exit_code\":null"))
    }

    @Test
    fun `sidecar escapes hostile tool names into one line`() {
        val d = decision("payload", toolName = "a\"b\nc")
        assertFalse(d.sidecarJson.contains("\n"))
        assertTrue(d.sidecarJson.contains("\\\""))
        assertTrue(d.sidecarJson.contains("\\n"))
    }

    @Test
    fun `large content is not truncated`() {
        val bytes = ByteArray(1024 * 1024) { (it % 251).toByte() }
        val d = ContextArtifactPolicy.decide(
            toolName = "shell_execute",
            toolId = "call-big",
            bytes = bytes,
            ext = "txt",
            nowMs = 1L,
        )
        assertEquals(1024 * 1024, d.bytes)
        assertEquals(64, d.digest.length)
    }

    @Test
    fun `bytes and digest agree for multibyte text`() {
        val text = "中文😀".repeat(1000)
        val bytes = text.toByteArray(Charsets.UTF_8)
        val d = ContextArtifactPolicy.decide(
            toolName = "tool",
            toolId = "id",
            bytes = bytes,
            ext = "txt",
            nowMs = 0L,
        )
        assertEquals(bytes.size, d.bytes)
        assertEquals(ContextArtifactPolicy.digest(bytes), d.digest)
    }

    @Test
    fun `diagnostic line records a dedup hit`() {
        val d = decision("payload")
        val hit = ContextArtifactPolicy.line(d, true)
        val miss = ContextArtifactPolicy.line(d, false)
        assertTrue(hit.contains("\"dedup_hit\":true"))
        assertTrue(miss.contains("\"dedup_hit\":false"))
        assertTrue(hit.contains("\"event\":\"ctx-artifact\""))
        assertFalse(hit.contains("\n"))
        assertFalse(hit.contains("\"file\":\"\""))
    }

    @Test
    fun `verify rejects same-length bytes that are not the recorded content`() {
        // A size check alone would treat this as a reuse hit and hand back a
        // corrupted artifact under the original content-addressed name.
        val original = "the real tool output".toByteArray(Charsets.UTF_8)
        val corrupted = ByteArray(original.size) { if (it == 0) 'X'.code.toByte() else original[it] }
        assertEquals(original.size, corrupted.size)
        val digest = ContextArtifactPolicy.digest(original)
        assertTrue(ContextArtifactPolicy.verify(original, digest))
        assertFalse(ContextArtifactPolicy.verify(corrupted, digest))
    }

    @Test
    fun `the diagnostic line states whether a reuse was verified`() {
        val d = decision("payload")
        assertTrue(ContextArtifactPolicy.line(d, true, true).contains("\"reuse_verified\":true"))
        val bad = ContextArtifactPolicy.line(d, false, false)
        assertTrue(bad.contains("\"reuse_verified\":false"))
        assertTrue(bad.contains("\"dedup_hit\":false"))
        assertFalse(bad.contains("\n"))
    }
}
