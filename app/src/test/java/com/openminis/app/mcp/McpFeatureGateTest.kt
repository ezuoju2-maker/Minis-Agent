package com.openminis.app.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpFeatureGateTest {

    @Test
    fun `a refusal is a structured decision not an exception`() {
        val d = McpFeatureGate.check(McpCapabilitySet.empty(), "notion", "tools/call")
        assertFalse(d.allowed)
        assertEquals("capability-not-negotiated", d.reason)
        assertEquals("notion", d.server)
        assertEquals("tools/call", d.method)
    }

    @Test
    fun `the decision line is single line NDJSON`() {
        val line = McpFeatureGate.check(McpCapabilitySet.empty(), "a", "tools/call").line()
        assertFalse(line.contains("\n"))
        assertTrue(line.startsWith("{") && line.endsWith("}"))
        assertTrue(line.contains("\"event\":\"mcp_capability\""))
        assertTrue(line.contains("\"allowed\":false"))
        assertTrue(line.contains("\"method\":\"tools/call\""))
    }

    @Test
    fun `free text in the server name cannot break the line`() {
        val line = McpFeatureGate.check(
            McpCapabilitySet.empty(), "s\"erver\nwith secret sk-abcdefghijklmnopqrstuvwxyz", "tools/call",
        ).line()
        assertFalse(line.contains("\n"))
        assertFalse(line.contains("sk-abcdefghijklmnopqrstuvwxyz"))
        org.json.JSONObject(line)
    }
}
