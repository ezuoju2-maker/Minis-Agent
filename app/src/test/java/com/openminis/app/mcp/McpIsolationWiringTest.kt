package com.openminis.app.mcp

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class McpIsolationWiringTest {

    private fun doc(name: String): File? = listOf(
        File("../docs/$name"), File("docs/$name"),
    ).firstOrNull { it.isFile }

    @Test
    fun `the registry registers and clears the isolation scope`() {
        val s = ProductionSources.read("tools/McpToolRegistry.kt")
        assertTrue(s.contains("McpIsolationPolicy.register(server)"))
        assertTrue(s.contains("McpIsolationPolicy.clear()"))
    }

    @Test
    fun `ChatViewModel enforces the policy before spawning the CLI`() {
        val s = ProductionSources.read("ui/chat/ChatViewModel.kt")
        for (marker in listOf(
            "McpIsolationPolicy.check(", "McpIsolationPolicy.beginUserTurn(",
            "McpIsolationPolicy.observe(", "McpIsolationPolicy.register(ref.server)",
            "Refused by MCP isolation policy",
        )) {
            assertTrue("ChatViewModel missing $marker", s.contains(marker))
        }
        val arguments = s.indexOf("val arguments = com.openminis.app.tools.McpNativeTools.argumentsJson(obj)")
        val check = s.indexOf("McpIsolationPolicy.check(")
        val command = s.indexOf("val command = com.openminis.app.tools.McpNativeTools.shellCommand(")
        assertTrue(arguments >= 0 && check > arguments && command > check)
    }

    @Test
    fun `the policy is a pure JVM object`() {
        val s = ProductionSources.read("mcp/McpIsolationPolicy.kt")
        assertTrue(s.startsWith("package com.openminis.app.mcp"))
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("java.net."))
        assertTrue(s.contains("object McpIsolationPolicy"))
    }

    @Test
    fun `docs describe the policy and keep the known gaps`() {
        val f = doc("mcp.md") ?: return
        val s = f.readText()
        for (marker in listOf(
            "Cross-server isolation", "McpIsolationPolicy", "Known gaps",
            "2026-07-28", "server/discover", "mcp-protocol.yml",
        )) {
            assertTrue("docs/mcp.md missing $marker", s.contains(marker))
        }
        assertFalse(s.contains("No multi-server isolation policy."))
    }

    @Test
    fun `architecture and roadmap record the isolation policy`() {
        val a = doc("architecture.md")?.readText().orEmpty()
        if (a.isNotEmpty()) assertTrue(a.contains("McpIsolationPolicy"))
        val r = doc("roadmap.md")?.readText().orEmpty()
        if (r.isNotEmpty()) assertTrue(r.contains("McpIsolationPolicy"))
    }
}
