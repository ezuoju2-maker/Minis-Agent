package com.openminis.app.mcp

import com.openminis.app.tools.McpToolCatalog
import com.openminis.app.tools.McpToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class McpWiringContractTest {

    @Test
    fun `the cli envelope carries capabilities to the registry`() {
        val json = """{"ok":true,"result":{"server":"x","era":"legacy",
            "protocolVersion":"2025-11-25","capabilities":{"tools":{"listChanged":true}},
            "tools":[{"name":"t","description":"d"}]}}"""
        val env = McpToolCatalog.parseEnvelope(json, "x")
        assertEquals(1, env.tools.size)
        assertEquals(McpProtocolEra.LEGACY, env.era)
        assertEquals("2025-11-25", env.protocolVersion)
        assertTrue(env.capabilities.strict)
    }

    @Test
    fun `refresh refuses a server that did not negotiate tools`() {
        McpToolRegistry.clear()
        val json = """{"ok":true,"result":{"server":"x","era":"legacy",
            "protocolVersion":"2025-11-25","capabilities":{"resources":{}},
            "tools":[{"name":"t"}]}}"""
        assertEquals(0, McpToolRegistry.ingestEnvelope("x", json))
        assertTrue(McpToolRegistry.lastGateLine!!.contains("capability-not-negotiated"))
        assertTrue(McpToolRegistry.current().isEmpty())
    }

    @Test
    fun `an old cli payload without capabilities still ingests`() {
        McpToolRegistry.clear()
        val json = """{"ok":true,"result":{"server":"notion",
            "tools":[{"name":"search","description":"Search"}]}}"""
        assertEquals(1, McpToolRegistry.ingestEnvelope("notion", json))
        assertTrue(McpToolRegistry.lastGateLine!!.contains("capabilities-not-reported"))
    }

    @Test
    fun `the guest protocol layer owns the era and the capability gate`() {
        val p = File("../app/src/main/assets/default_mount/usr/local/lib/minis-mcp-cli/utils/protocol.py")
        if (!p.isFile) return
        val s = p.readText()
        for (marker in listOf(
            "def negotiate(", "server/discover", "def capability_allows(",
            "def with_meta(", "class TaskLedger", "class ResourceWatcher",
            "def sampling_decision(", "def validate_form_schema(",
        )) {
            assertTrue("protocol.py missing $marker", s.contains(marker))
        }
    }

    @Test
    fun `the daemon no longer sends initialize to modern servers`() {
        val p = listOf(
            File("../app/src/main/assets/default_mount/usr/local/lib/minis-mcp-cli/daemon.py"),
            File("app/src/main/assets/default_mount/usr/local/lib/minis-mcp-cli/daemon.py"),
        ).firstOrNull { it.isFile } ?: return
        val d = p.readText()
        assertTrue(d.contains("protocol.negotiate(rpc"))
        assertTrue(d.contains("protocol.with_meta(params, self.negotiated)"))
        assertTrue(d.contains("era"))
        assertTrue(d.contains("\"capabilities\": proto.get(\"capabilities\")"))
        assertFalse(d.contains("payload = {\"capabilities\": {}"))
    }

    @Test
    fun `the docs describe the two eras and the remaining gaps`() {
        val f = listOf(File("../docs/mcp.md"), File("docs/mcp.md")).firstOrNull { it.isFile } ?: return
        val s = f.readText()
        for (marker in listOf(
            "2026-07-28", "server/discover", "capability", "elicitation",
            "sampling", "tasks", "Known gaps", "mcp-protocol.yml",
        )) {
            assertTrue("docs/mcp.md missing $marker", s.contains(marker))
        }
    }
}
