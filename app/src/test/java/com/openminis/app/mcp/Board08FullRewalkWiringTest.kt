package com.openminis.app.mcp

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board08FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val surface: String by lazy { ProductionSources.read("mcp/McpSurfaceContract.kt") }

    @Test
    fun `the loop emits all six new board08 evidence lines`() {
        for (name in listOf(
            "McpSessionStateMachine", "McpSchemaGuard", "McpInflightLedger",
            "McpCapabilityProbe", "McpAuditBridge", "McpScorecard",
        )) {
            assertTrue(
                "$name not wired into ChatViewModel",
                vm.contains("com.openminis.app.mcp.$name.line()"),
            )
        }
        val after = vm.indexOf("com.openminis.app.devicecontrol.DeviceScorecard.line()")
        assertTrue(vm.indexOf("McpSessionStateMachine.line()") > after)
        assertTrue(vm.indexOf("McpScorecard.line()") > after)
        // Boards 06 and 07 lines are untouched.
        assertTrue(vm.contains("com.openminis.app.web.BrowserScorecard.line()"))
        assertTrue(vm.contains("com.openminis.app.devicecontrol.DeviceScorecard.line()"))
    }

    @Test
    fun `the six new objects are pure JVM`() {
        for (name in listOf(
            "McpSessionStateMachine", "McpSchemaGuard", "McpInflightLedger",
            "McpCapabilityProbe", "McpAuditBridge", "McpScorecard",
        )) {
            val src = ProductionSources.read("mcp/$name.kt")
            assertFalse("$name has an Android import", src.contains("import android."))
            assertFalse("$name has an org.json import", src.contains("import org.json"))
        }
    }

    @Test
    fun `the new objects reuse prior boards instead of building a fifth bridge`() {
        assertTrue(ProductionSources.read("mcp/McpAuditBridge.kt")
            .contains("BrowserAuditBridge.buildChain"))
        assertTrue(ProductionSources.read("mcp/McpAuditBridge.kt")
            .contains("RuntimeEvidenceLedger"))
        assertTrue(ProductionSources.read("mcp/McpInflightLedger.kt")
            .contains("DeviceOutcomePolicy.SideEffect"))
        assertTrue(ProductionSources.read("mcp/McpCapabilityProbe.kt")
            .contains("RuntimeEvidenceLedger"))
        assertTrue(ProductionSources.read("mcp/McpScorecard.kt")
            .contains("RuntimeScorecard.CLAIM_THRESHOLD"))
        assertTrue(ProductionSources.read("mcp/McpSessionStateMachine.kt")
            .contains("McpMethodPolicy.chooseVersion"))
    }

    @Test
    fun `the shipped surface contract is preserved as historical evidence`() {
        assertTrue(surface.contains("object McpSurfaceContract"))
        assertTrue(surface.contains("enum class Status"))
    }

    @Test
    fun `quantified contracts are pinned in source`() {
        assertTrue(ProductionSources.read("mcp/McpSchemaGuard.kt")
            .contains("FULL_SUITE_SAMPLES = 10_000"))
        assertTrue(ProductionSources.read("mcp/McpSessionStateMachine.kt")
            .contains("ILLEGAL_CASES = 100"))
        assertTrue(ProductionSources.read("mcp/McpCapabilityProbe.kt")
            .contains("DISABLED_TICKS = 10_000"))
        assertTrue(ProductionSources.read("mcp/McpAuditBridge.kt")
            .contains("FULL_SUITE_ROWS = 1_000"))
        assertTrue(ProductionSources.read("mcp/McpAuditBridge.kt")
            .contains("MCP_OVERLAP_BEFORE = 0"))
        assertTrue(ProductionSources.read("mcp/McpSessionStateMachine.kt")
            .contains("modern-has-no-initialize-handshake"))
    }

    @Test
    fun `end to end both scorecard views are reported honestly`() {
        val state = McpSessionStateMachine.illegalTransitions()
        val schema = McpSchemaGuard.propertySuite(samples = 500)
        val bridge = McpAuditBridge.backref(rows = 200)
        val probe = McpCapabilityProbe.line()
        val score = McpScorecard.line()
        assertTrue(state.clean)
        assertTrue(schema.clean)
        assertTrue(bridge.clean)
        assertTrue(probe.contains("\"invariant_violations\":0"))
        assertTrue(probe.contains("\"disabled_zero_side_effects\":true"))
        assertTrue(score.contains("\"claim_9_pass\":true"))
        assertFalse(score.contains("\"strict_claim_9_pass\":true"))
        assertTrue(score.contains("\"platform_hard_ceiling\":true"))
    }

    @Test
    fun `the six startup lines are bounded single line NDJSON`() {
        val lines = listOf(
            McpSessionStateMachine.line(),
            McpSchemaGuard.line(),
            McpInflightLedger.line(),
            McpCapabilityProbe.line(),
            McpAuditBridge.line(rows = 50),
            McpScorecard.line(),
        )
        for (l in lines) {
            assertFalse(l.contains("\n"))
            assertTrue(l.startsWith("{") && l.endsWith("}"))
            assertTrue(l.length < 1300)
        }
        assertEquals(6, lines.size)
    }
}
