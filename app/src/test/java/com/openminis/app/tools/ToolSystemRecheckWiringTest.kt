package com.openminis.app.tools

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The recheck fixes must sit on the real tool-result path, not only in tests. */
class ToolSystemRecheckWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val tax: String by lazy { ProductionSources.read("tools/ToolErrorTaxonomy.kt") }
    private val lim: String by lazy { ProductionSources.read("tools/ToolResultLimits.kt") }

    @Test
    fun `the loop emits a budget rule for every tool result`() {
        assertTrue(vm.contains("ToolResultLimits.line(turn, name)"))
        assertTrue(vm.contains("ToolResultLimits.forTool(name)"))
        assertTrue(lim.contains("const val TAG = \"tool-limits\""))
    }

    @Test
    fun `the spill saves the raw output, not the model-facing text`() {
        assertTrue(vm.contains("context, activeSessionId, result.output, id, name,"))
        assertFalse(
            "offloadContent must not receive outputForLlmWithRecovery",
            vm.contains("activeSessionId, outputForLlmWithRecovery"),
        )
        assertTrue(vm.contains("result.output.length <= 8_000_000"))
        // The model-facing variable still exists and is still used for the message.
        assertTrue(vm.contains("outputForLlmWithRecovery"))
    }

    @Test
    fun `error classification scans a bounded tail window in production`() {
        assertTrue(tax.contains("HEAD_SCAN_CHARS = 4_000"))
        assertTrue(tax.contains("TAIL_SCAN_CHARS = 4_000"))
        assertTrue(tax.contains("val text = scanWindow(output)"))
        // Escape-safe: the production line is append(",\"tail_window\":"),
        // so match the bare field names rather than a quoted literal.
        assertTrue(tax.contains("scan_chars"))
        assertTrue(tax.contains("tail_window"))
    }

    @Test
    fun `both rechecked objects stay pure JVM`() {
        for (src in listOf(tax, lim)) {
            assertFalse("no Android import", src.contains("import android."))
            assertFalse("no org.json import", src.contains("import org.json"))
        }
        assertTrue(lim.contains("private val FAMILY"))
    }
}
