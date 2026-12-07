package com.openminis.app.mcp

import com.openminis.app.agent.guard.DataFlowGuard
import com.openminis.app.tools.McpNativeTools
import com.openminis.app.tools.McpToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class McpIsolationBoundaryTest {

    @Before fun reset() {
        McpToolRegistry.clear()
        McpIsolationPolicy.clear()
    }

    private val envelope = """{"ok":true,"result":{"server":"notion",
        "era":"legacy","protocolVersion":"2025-11-25",
        "capabilities":{"tools":{"listChanged":true}},
        "tools":[{"name":"search","description":"Search"}]}}"""

    @Test
    fun `ingesting a negotiated envelope registers the server`() {
        assertEquals(1, McpToolRegistry.ingestEnvelope("notion", envelope))
        assertTrue(McpIsolationPolicy.isRegistered("notion"))
    }

    @Test
    fun `a refused envelope leaves the server unregistered`() {
        val bad = """{"ok":true,"result":{"server":"x","era":"legacy",
            "protocolVersion":"2025-11-25","capabilities":{"resources":{}},
            "tools":[{"name":"t"}]}}"""
        assertEquals(0, McpToolRegistry.ingestEnvelope("x", bad))
        assertFalse(McpIsolationPolicy.isRegistered("x"))
    }

    @Test
    fun `clearing the registry clears the isolation state`() {
        McpToolRegistry.ingestEnvelope("notion", envelope)
        McpToolRegistry.clear()
        assertFalse(McpIsolationPolicy.isRegistered("notion"))
        assertEquals("{\"servers\":0,\"provenance\":0,\"trusted\":0}", McpIsolationPolicy.stateLine())
    }

    @Test
    fun `the arguments handed to the CLI are the arguments the policy checks`() {
        McpToolRegistry.ingestEnvelope("notion", envelope)
        val args = McpNativeTools.argumentsJson(
            org.json.JSONObject("""{"tool_title":"t","arguments":{"query":"q4"}}"""),
        )
        assertTrue(McpIsolationPolicy.check("notion", "tools/call", args).allowed)
        val command = McpNativeTools.shellCommand("notion", "search", args)
        assertTrue(command.contains("minis-mcp-cli call"))
        assertTrue(command.contains("notion"))
    }

    @Test
    fun `the general data flow guard still fails closed for MCP tools`() {
        val caps = DataFlowGuard.caps("mcp__notion__search")
        assertTrue(caps.privateRead && caps.untrustedInput && caps.egress)
    }
}
