package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolExecutionContractTest {

    private fun transient() = ToolErrorTaxonomy.classify("file_read", false, "connection reset by peer")
    private fun timeout(name: String) = ToolErrorTaxonomy.classify(name, true, "")
    private fun denied(name: String) = ToolErrorTaxonomy.classify(name, false, "permission denied by policy")

    @Test
    fun `safe read tools are reads`() {
        assertEquals(ToolExecutionContract.Effect.READ, ToolExecutionContract.effectOf("file_read"))
        assertEquals(ToolExecutionContract.Effect.READ, ToolExecutionContract.effectOf("repo_map"))
        assertEquals(ToolExecutionContract.Effect.READ, ToolExecutionContract.effectOf("memory_get"))
    }

    @Test
    fun `write tools are reversible writes`() {
        assertEquals(ToolExecutionContract.Effect.REVERSIBLE_WRITE, ToolExecutionContract.effectOf("file_write"))
        assertEquals(ToolExecutionContract.Effect.REVERSIBLE_WRITE, ToolExecutionContract.effectOf("file_edit"))
        assertEquals(ToolExecutionContract.Effect.REVERSIBLE_WRITE, ToolExecutionContract.effectOf("apply_patch"))
    }

    @Test
    fun `mcp and browser tools are external sends`() {
        assertEquals(ToolExecutionContract.Effect.EXTERNAL_SEND, ToolExecutionContract.effectOf("mcp__notion__x"))
        assertEquals(ToolExecutionContract.Effect.EXTERNAL_SEND, ToolExecutionContract.effectOf("mcp_call"))
        assertEquals(ToolExecutionContract.Effect.EXTERNAL_SEND, ToolExecutionContract.effectOf("browser_use"))
    }

    @Test
    fun `irreversible names are classified as such`() {
        assertEquals(ToolExecutionContract.Effect.IRREVERSIBLE_WRITE, ToolExecutionContract.effectOf("checkpoint_restore"))
    }

    @Test
    fun `an unknown tool fails closed to a write`() {
        assertEquals(ToolExecutionContract.Effect.REVERSIBLE_WRITE, ToolExecutionContract.effectOf("totally_unknown_tool"))
    }

    @Test
    fun `a transient read may retry with a bounded budget`() {
        val d = ToolExecutionContract.decide("file_read", transient())
        assertTrue(d.allowRetry)
        assertEquals(ToolExecutionContract.MAX_READ_ATTEMPTS, d.maxAttempts)
        assertEquals("read-with-bounded-retry", d.reason)
        assertTrue(d.hint.contains("At most 2 attempts"))
        assertFalse(d.requiresIdempotencyKey)
    }

    @Test
    fun `a transient write must not retry even though the error is retryable`() {
        val verdict = transient().copy(reason = "transient")
        val d = ToolExecutionContract.decide("file_write", verdict)
        assertFalse(d.allowRetry)
        assertEquals(0, d.maxAttempts)
        assertEquals("write-side-effect-overrides-retryable", d.reason)
        assertTrue(d.hint.contains("do NOT retry"))
        assertTrue(d.requiresIdempotencyKey)
    }

    @Test
    fun `a write timeout requires a state check`() {
        val d = ToolExecutionContract.decide("file_write", timeout("file_write"))
        assertFalse(d.allowRetry)
        assertTrue(d.requiresStateCheck)
        assertEquals("write-timeout-unknown-execution", d.reason)
        assertTrue(d.hint.contains("inspect the target"))
    }

    @Test
    fun `an external send always requires confirmation and an idempotency key`() {
        val d = ToolExecutionContract.decide("mcp_call", transient())
        assertFalse(d.allowRetry)
        assertTrue(d.requiresConfirmation)
        assertTrue(d.requiresIdempotencyKey)
        assertTrue(d.hint.contains("explicit user confirmation"))
    }

    @Test
    fun `a permission denial never retries`() {
        val d = ToolExecutionContract.decide("file_read", denied("file_read"))
        assertFalse(d.allowRetry)
        assertEquals(0, d.maxAttempts)
        assertEquals("read-no-retry-for-this-error", d.reason)
        assertFalse(d.requiresStateCheck)
    }

    @Test
    fun `the corrected hint keeps the original taxonomy hint`() {
        val verdict = transient()
        val d = ToolExecutionContract.decide("file_read", verdict)
        assertTrue(d.hint.contains(verdict.modelHint))
        assertTrue(d.hint.contains("transient"))
    }

    @Test
    fun `a rate limited read is allowed the same bounded retry`() {
        val verdict = ToolErrorTaxonomy.classify("file_read", false, "429 rate limit exceeded")
        val d = ToolExecutionContract.decide("file_read", verdict)
        assertTrue(d.allowRetry)
        assertEquals(2, d.maxAttempts)
    }

    @Test
    fun `line is one parseable NDJSON object`() {
        val d = ToolExecutionContract.decide("file_write", transient())
        val line = ToolExecutionContract.line(9, d)
        assertTrue(line.startsWith("{") && line.endsWith("}"))
        assertFalse(line.contains("\n"))
        val json = org.json.JSONObject(line)
        assertEquals(9, json.getInt("turn"))
        assertEquals("reversible_write", json.getString("effect"))
        assertEquals(false, json.getBoolean("allow_retry"))
        assertEquals(true, json.getBoolean("idempotency_key"))
    }
}
