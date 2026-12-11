package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A long result must be classified by its decisive tail line, not its boring head. */
class ToolErrorTaxonomyTailWindowTest {

    private fun v(output: String, timedOut: Boolean = false) =
        ToolErrorTaxonomy.classify("shell_execute", timedOut, output)

    private fun longWithTail(tail: String): String =
        "build step " + "ok ".repeat(4_000) + "\n" + tail

    @Test
    fun `a head-only scan really would miss a tail error`() {
        val output = longWithTail("Invalid JSON: unexpected token at line 3")
        assertEquals(
            ToolErrorTaxonomy.Kind.UNKNOWN,
            ToolErrorTaxonomy.classify("shell_execute", false, output.take(4_000)).kind,
        )
        assertEquals(ToolErrorTaxonomy.Kind.FORMAT, v(output).kind)
    }

    @Test
    fun `a format error at the tail is actionable instead of unclassified`() {
        val x = v(longWithTail("Invalid JSON: unexpected token at line 3"))
        assertEquals(ToolErrorTaxonomy.Kind.FORMAT, x.kind)
        assertEquals(ToolErrorTaxonomy.Recovery.SELF_CORRECT, x.recovery)
        assertFalse(x.retryable)
        assertTrue(x.tailWindowUsed)
    }

    @Test
    fun `a permission denial at the tail is never retried`() {
        val x = v(longWithTail("permission denied by SELinux"))
        assertEquals(ToolErrorTaxonomy.Kind.PERMISSION_DENIED, x.kind)
        assertEquals(ToolErrorTaxonomy.Recovery.NO_RETRY, x.recovery)
        assertFalse(x.retryable)
    }

    @Test
    fun `a transient failure at the tail stays retryable`() {
        val x = v(longWithTail("connection reset by peer"))
        assertEquals(ToolErrorTaxonomy.Kind.TRANSIENT, x.kind)
        assertEquals(ToolErrorTaxonomy.Recovery.BACKOFF_RETRY, x.recovery)
        assertTrue(x.retryable)
    }

    @Test
    fun `an error already visible in the head keeps its priority`() {
        val output = "connection reset " + "x".repeat(9_000) + "\nNo such file or directory"
        assertEquals(ToolErrorTaxonomy.Kind.TRANSIENT, v(output).kind)
    }

    @Test
    fun `the scan window is bounded and disjoint`() {
        val output = "h".repeat(60_000) + "t".repeat(60_000)
        val scan = ToolErrorTaxonomy.scanWindow(output)
        assertEquals(
            ToolErrorTaxonomy.HEAD_SCAN_CHARS + 1 + ToolErrorTaxonomy.TAIL_SCAN_CHARS,
            scan.length,
        )
        assertEquals(ToolErrorTaxonomy.Kind.UNKNOWN, v(output).kind)
        assertEquals(v(output), v(output))
    }

    @Test
    fun `timeouts and preflight errors bypass the text scan`() {
        val timedOut = v("x".repeat(20_000), timedOut = true)
        assertEquals(ToolErrorTaxonomy.Kind.TIMEOUT, timedOut.kind)
        assertFalse(timedOut.tailWindowUsed)
        val preflight = ToolErrorTaxonomy.classify(
            "file_edit", false, "x".repeat(20_000), preflightError = "missing new_string",
        )
        assertEquals(ToolErrorTaxonomy.Kind.ARGUMENT_CONTRACT, preflight.kind)
        assertFalse(preflight.tailWindowUsed)
    }

    @Test
    fun `the trace line reports the bounded scan and the tail window`() {
        val x = v(longWithTail("permission denied"))
        val line = ToolErrorTaxonomy.line(3, "file_write", x, 20_000)
        assertTrue(line.contains("\"scan_chars\":"))
        assertTrue(line.contains("\"tail_window\":true"))
        assertTrue(line.contains("\"error_type\":\"permission_denied\""))
        assertFalse(line.contains("\n"))
    }
}
