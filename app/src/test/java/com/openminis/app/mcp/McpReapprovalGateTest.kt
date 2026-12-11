package com.openminis.app.mcp

import com.openminis.app.ProductionSources
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpReapprovalGateTest {

    @Test
    fun `a fresh pin permits calls and an unknown server is refused`() {
        val gate = McpReapprovalGate()
        assertTrue(gate.pin("notion", "hash-A"))
        assertEquals(McpReapprovalGate.State.FRESH, gate.stateOf("notion"))
        assertTrue(gate.check("notion").allowed)
        assertEquals("pin-current", gate.check("notion").reason)
        assertFalse(gate.check("unknown").allowed)
        assertEquals("unpinned-server", gate.check("unknown").reason)
    }

    @Test
    fun `a list_changed notification blocks calls until a re-list`() {
        val gate = McpReapprovalGate()
        gate.pin("notion", "hash-A")
        assertTrue(gate.onListChanged("notion"))
        assertEquals(McpReapprovalGate.State.STALE, gate.stateOf("notion"))
        val blocked = gate.check("notion")
        assertFalse(blocked.allowed)
        assertEquals("tools-list-changed-relist-required", blocked.reason)
        assertFalse(gate.onListChanged("never-registered"))
    }

    @Test
    fun `a re-list with the same hash clears the stale flag`() {
        val gate = McpReapprovalGate()
        gate.pin("notion", "hash-A")
        gate.onListChanged("notion")
        val d = gate.relist("notion", "hash-A")
        assertTrue(d.allowed)
        assertEquals("pin-unchanged", d.reason)
        assertEquals(McpReapprovalGate.State.FRESH, gate.stateOf("notion"))
        assertTrue(gate.check("notion").allowed)
    }

    @Test
    fun `a changed definition demands explicit human re-approval`() {
        val gate = McpReapprovalGate()
        gate.pin("notion", "hash-A")
        val d = gate.relist("notion", "hash-B")
        assertFalse(d.allowed)
        assertEquals("definition-changed", d.reason)
        assertEquals(McpReapprovalGate.State.REAPPROVAL_REQUIRED, gate.stateOf("notion"))
        assertFalse(gate.check("notion").allowed)
        assertEquals("definition-changed-reapproval-required", gate.check("notion").reason)
        assertFalse(gate.approve("unknown"))
        assertTrue(gate.approve("notion"))
        assertEquals(McpReapprovalGate.State.FRESH, gate.stateOf("notion"))
        assertTrue(gate.check("notion").allowed)
    }

    @Test
    fun `re-publishing a hash cannot bypass a pending re-approval`() {
        val gate = McpReapprovalGate()
        gate.pin("notion", "hash-A")
        assertTrue(gate.pin("notion", "hash-B"))
        assertEquals(McpReapprovalGate.State.REAPPROVAL_REQUIRED, gate.stateOf("notion"))
        assertTrue(gate.pin("notion", "hash-B"))
        assertEquals(McpReapprovalGate.State.REAPPROVAL_REQUIRED, gate.stateOf("notion"))
        assertFalse(gate.check("notion").allowed)
        assertTrue(gate.approve("notion"))
        assertEquals(McpReapprovalGate.State.FRESH, gate.stateOf("notion"))
    }

    @Test
    fun `the store is bounded and blank input is refused`() {
        val gate = McpReapprovalGate(maxServers = 2)
        assertTrue(gate.pin("a", "h1"))
        assertTrue(gate.pin("b", "h2"))
        assertFalse(gate.pin("c", "h3"))
        assertEquals(2, gate.size())
        assertFalse(gate.pin("a", ""))
        assertFalse(gate.relist("a", "").allowed)
        gate.clear()
        assertEquals(0, gate.size())
    }

    @Test
    fun `the audit line is NDJSON and never contains the definition hash`() {
        val gate = McpReapprovalGate()
        gate.pin("notion", "SUPER-SECRET-HASH-VALUE")
        gate.onListChanged("notion")
        val line = gate.line("notion")
        val j = JSONObject(line)
        assertEquals("mcp-reapproval", j.getString("event"))
        assertEquals("stale", j.getString("state"))
        assertTrue(j.getBoolean("pinned"))
        assertEquals(0, j.getInt("definition_changes"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(line.contains("SUPER-SECRET-HASH-VALUE"))
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `the gate is wired into the tool registry`() {
        val registry = ProductionSources.read("tools/McpToolRegistry.kt")
        assertTrue(registry.contains("private val reapprovalGate = McpReapprovalGate()"))
        assertTrue(registry.contains("reapprovalGate.relist(server, definitionHash(tools))"))
        assertTrue(registry.contains("fun onToolsListChanged(server: String)"))
        assertTrue(registry.contains("fun reapprovalDecision(server: String)"))
        assertTrue("existing pinning must survive",
            registry.contains("ToolDefinitionGuard.inspect(tool, raw)"))
        val gateSrc = ProductionSources.read("mcp/McpReapprovalGate.kt")
        assertFalse(gateSrc.contains("import android."))
        assertTrue(gateSrc.contains("security_boundary"))
    }
}
