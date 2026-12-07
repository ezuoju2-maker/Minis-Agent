package com.openminis.app.agent.guard

import com.openminis.app.tools.ToolCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DataFlowCapabilityAuditTest {

    @Test
    fun `every shipped tool has an explicit capability row`() {
        assertEquals(emptyList<String>(), DataFlowGuard.unmapped())
        assertEquals(ToolCatalog.BUILT_IN.size, DataFlowGuard.EXPLICIT.size)
    }

    @Test
    fun `online tools are never neutral`() {
        val neutralOnline = ToolCatalog.BUILT_IN
            .filter { !it.offline && DataFlowGuard.caps(it.name).neutral }
            .map { it.name }
        assertEquals("online tools without a data-flow classification: $neutralOnline", emptyList<String>(), neutralOnline)
    }

    @Test
    fun `the three canonical capabilities are classified as expected`() {
        assertTrue(DataFlowGuard.caps("file_read").privateRead)
        assertTrue(DataFlowGuard.caps("web_search").untrustedInput ||
            DataFlowGuard.caps("browser_headless").untrustedInput)
        assertTrue(DataFlowGuard.caps("mcp_call").egress)
        assertTrue(DataFlowGuard.caps("shell_execute").egress)
    }

    @Test
    fun `tools that combine all three are still covered by the check`() {
        val trifecta = ToolCatalog.BUILT_IN.map { it.name }.filter {
            val c = DataFlowGuard.caps(it)
            c.privateRead && c.untrustedInput && c.egress
        }
        assertTrue(trifecta.isNotEmpty())
        for (name in trifecta) {
            assertTrue("$name must be an egress path so check() sees it", DataFlowGuard.caps(name).egress)
        }
    }

    @Test
    fun `the audit line is machine readable`() {
        val line = DataFlowGuard.audit()
        assertTrue(line.startsWith("{"))
        assertTrue(line.contains("\"unmapped\":0"))
        assertTrue(line.contains("\"tools\":"))
        assertTrue(line.contains("\"trifecta_tools\":"))
    }
}
