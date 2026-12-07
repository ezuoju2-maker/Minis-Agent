package com.openminis.app.observability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TraceRedactionTest {

    @Test
    fun `emails and phone numbers are redacted`() {
        val s = TraceRedaction.redact("mail me at alice@example.com or 13800138000")
        assertTrue(s.contains("<email>"))
        assertTrue(s.contains("<phone>"))
        assertFalse(s.contains("alice@example.com"))
        assertFalse(s.contains("13800138000"))
    }

    @Test
    fun `bearer tokens and provider keys are redacted`() {
        val s = TraceRedaction.redact(
            "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig and sk-abcdefghijklmnopqrstuvwxyz",
        )
        assertTrue(s.contains("Bearer <redacted>"))
        assertTrue(s.contains("<secret>"))
        assertFalse(s.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(s.contains("sk-abcdefghijklmnopqrstuvwxyz"))
    }

    @Test
    fun `key value secrets keep the key but drop the value`() {
        val s = TraceRedaction.redact("api_key=supersecret123 token: abc.def.ghi")
        assertTrue(s.contains("api_key=<redacted>"))
        assertTrue(s.contains("token=<redacted>"))
        assertFalse(s.contains("supersecret123"))
        assertFalse(s.contains("abc.def.ghi"))
    }

    @Test
    fun `long opaque blobs are replaced`() {
        val blob = "A".repeat(160)
        assertFalse(TraceRedaction.redact(blob).contains(blob))
        assertTrue(TraceRedaction.redact(blob).contains("<blob>"))
    }

    @Test
    fun `ordinary short text is untouched`() {
        assertEquals("read file /workspace/a.txt", TraceRedaction.redact("read file /workspace/a.txt"))
        assertEquals("HTTP 503 upstream failure", TraceRedaction.redact("HTTP 503 upstream failure"))
    }

    @Test
    fun `safe keys keep their value while sensitive keys are dropped`() {
        val out = TraceRedaction.attributes(
            linkedMapOf(
                "tool_name" to "file_read",
                "input_tokens" to "1200",
                "api_key" to "do-not-export",
                "authorization" to "Bearer xyz",
                "gen_ai.input.messages" to "full prompt with PII",
                "note" to "contact bob@example.com",
            ),
        )
        assertEquals("file_read", out["tool_name"])
        assertEquals("1200", out["input_tokens"])
        assertFalse(out.containsKey("api_key"))
        assertFalse(out.containsKey("authorization"))
        assertFalse(out.containsKey("gen_ai.input.messages"))
        assertTrue(out["note"]!!.contains("<email>"))
    }

    @Test
    fun `attribute maps are bounded in count and value length`() {
        val many = LinkedHashMap<String, String>()
        repeat(60) { many["k$it"] = "v$it" }
        val out = TraceRedaction.attributes(many)
        assertEquals(TraceRedaction.MAX_ATTRIBUTES, out.size)
        val long = TraceRedaction.attributes(mapOf("model" to "m".repeat(900)))
        assertTrue(long["model"]!!.length <= TraceRedaction.MAX_VALUE_LENGTH)
        val text = TraceRedaction.attributes(mapOf("note" to "x".repeat(900)))
        assertTrue(text["note"]!!.length <= TraceRedaction.MAX_VALUE_LENGTH)
    }

    @Test
    fun `key names are normalised to lower case and bounded`() {
        val out = TraceRedaction.attributes(mapOf("TOOL_NAME" to "shell", "K".repeat(90) to "v"))
        assertEquals("shell", out["tool_name"])
        assertTrue(out.keys.all { it.length <= TraceRedaction.MAX_KEY_LENGTH })
        assertTrue(out.keys.all { it == it.lowercase() })
    }

    @Test
    fun `safe text flattens newlines so NDJSON stays one line`() {
        val s = TraceRedaction.safeText("line1\nline2\ttab\r")
        assertFalse(s.contains("\n"))
        assertFalse(s.contains("\r"))
        assertFalse(s.contains("\t"))
    }

    @Test
    fun `secret-shaped keys are recognised by suffix`() {
        assertTrue(TraceRedaction.isSensitiveKey("provider.api_key"))
        assertTrue(TraceRedaction.isSensitiveKey("my_password_hint"))
        assertFalse(TraceRedaction.isSensitiveKey("tool_name"))
    }
}
