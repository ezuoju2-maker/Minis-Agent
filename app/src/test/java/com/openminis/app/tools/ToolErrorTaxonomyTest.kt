package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolErrorTaxonomyTest {

    private fun v(output: String, timedOut: Boolean = false) =
        ToolErrorTaxonomy.classify("shell_execute", timedOut, output)

    @Test
    fun `a preflight rejection is a contract error, not a retry`() {
        val x = ToolErrorTaxonomy.classify(
            "file_edit", false, "whatever", preflightError = "missing new_string",
        )
        assertEquals(ToolErrorTaxonomy.Kind.ARGUMENT_CONTRACT, x.kind)
        assertFalse(x.retryable)
        assertEquals(ToolErrorTaxonomy.Recovery.SELF_CORRECT, x.recovery)
        assertTrue(x.modelHint.contains("corrected arguments"))
    }

    @Test
    fun `a timeout may have executed and must not be blindly retried`() {
        val x = v("", timedOut = true)
        assertEquals(ToolErrorTaxonomy.Kind.TIMEOUT, x.kind)
        assertFalse(x.retryable)
        assertEquals(ToolErrorTaxonomy.Recovery.UNKNOWN_EXECUTION, x.recovery)
        assertTrue(x.modelHint.contains("may or may not have executed"))
    }

    @Test
    fun `the eight classes are distinguished`() {
        assertEquals(ToolErrorTaxonomy.Kind.ARGUMENT_CONTRACT, v("Error: missing required field 'path'").kind)
        assertEquals(ToolErrorTaxonomy.Kind.RATE_LIMITED, v("429 Too Many Requests").kind)
        assertEquals(ToolErrorTaxonomy.Kind.PERMISSION_DENIED, v("permission denied by Shizuku").kind)
        assertEquals(ToolErrorTaxonomy.Kind.FORMAT, v("Invalid JSON: unexpected token at line 3").kind)
        assertEquals(ToolErrorTaxonomy.Kind.TRANSIENT, v("connection reset by peer").kind)
        assertEquals(ToolErrorTaxonomy.Kind.VALIDATION_BUSINESS, v("No such file or directory").kind)
        assertEquals(ToolErrorTaxonomy.Kind.UNKNOWN, v("exit code 7").kind)
    }

    @Test
    fun `a safety-policy block is never retried`() {
        val x = v("Error: command blocked by the safety policy — rm -rf")
        assertEquals(ToolErrorTaxonomy.Kind.PERMISSION_DENIED, x.kind)
        assertFalse(x.retryable)
        assertEquals(ToolErrorTaxonomy.Recovery.NO_RETRY, x.recovery)
    }

    @Test
    fun `a refused connection is transient, not a permission denial`() {
        val x = v("connect failed: connection refused")
        assertEquals(ToolErrorTaxonomy.Kind.TRANSIENT, x.kind)
        assertTrue(x.retryable)
        assertEquals(ToolErrorTaxonomy.Recovery.BACKOFF_RETRY, x.recovery)
    }

    @Test
    fun `only transient and rate-limit failures are retryable`() {
        val retryable = listOf(
            v("429 quota exhausted"), v("503 Service Unavailable"), v("connection refused"),
        )
        assertTrue(retryable.all { it.retryable })
        assertTrue(retryable.all { it.recovery == ToolErrorTaxonomy.Recovery.BACKOFF_RETRY })
        val notRetryable = listOf(
            v("permission denied"), v("No such file"), v("Invalid JSON"), v("exit code 1"),
        )
        assertTrue(notRetryable.all { !it.retryable })
    }

    @Test
    fun `classification is deterministic and bounded`() {
        val long = "connection reset " + "x".repeat(50_000)
        val a = v(long)
        val b = v(long)
        assertEquals(a, b)
        assertEquals(ToolErrorTaxonomy.Kind.TRANSIENT, a.kind)
    }

    @Test
    fun `the trace line carries an error type`() {
        val x = v("permission denied")
        val line = ToolErrorTaxonomy.line(3, "file_write", x, 42)
        assertTrue(line.startsWith("{"))
        assertTrue(line.endsWith("}"))
        assertTrue(line.contains("\"error_type\":\"permission_denied\""))
        assertTrue(line.contains("\"retryable\":false"))
        assertTrue(line.contains("\"recovery\":\"no_retry\""))
        assertTrue(line.contains("\"output_chars\":42"))
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `escaping keeps the line single-line`() {
        val x = v("oops")
        val line = ToolErrorTaxonomy.line(1, "weird\"tool\n", x, 4)
        assertFalse(line.contains("\n"))
        assertTrue(line.contains("weird\\\"tool"))
    }
}
