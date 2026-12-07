package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCallPolicyTest {

    @Test
    fun `catalog and shell vocabularies reconcile to the same three tiers`() {
        assertEquals(ToolCallPolicy.Tier.AUTO, ToolCallPolicy.fromCatalogRisk(ToolCatalog.Risk.SAFE))
        assertEquals(ToolCallPolicy.Tier.ASK, ToolCallPolicy.fromCatalogRisk(ToolCatalog.Risk.WARN))
        assertEquals(ToolCallPolicy.Tier.REFUSE, ToolCallPolicy.fromCatalogRisk(ToolCatalog.Risk.BLOCK))
        assertEquals(ToolCallPolicy.Tier.AUTO, ToolCallPolicy.fromCommandLevel("SAFE"))
        assertEquals(ToolCallPolicy.Tier.ASK, ToolCallPolicy.fromCommandLevel("WARN"))
        assertEquals(ToolCallPolicy.Tier.REFUSE, ToolCallPolicy.fromCommandLevel("BLOCK"))
        assertEquals(ToolCallPolicy.Tier.ASK, ToolCallPolicy.fromCommandLevel("mystery"))
    }

    @Test
    fun `every shipped tool resolves to a tier`() {
        val audit = ToolCallPolicy.audit()
        assertEquals(ToolCatalog.BUILT_IN.size, audit.tools)
        assertTrue("unregistered: ${audit.unregistered}", audit.covered)
        assertEquals(audit.tools, audit.auto + audit.ask + audit.refuse)
        assertEquals(ToolCallPolicy.Tier.ASK, audit.mcpGatewayTier)
    }

    @Test
    fun `read and write tools get their registered tier`() {
        assertEquals(ToolCallPolicy.Tier.AUTO, ToolCallPolicy.resolve("file_read").tier)
        assertEquals(ToolCallPolicy.Tier.ASK, ToolCallPolicy.resolve("file_write").tier)
        assertEquals("catalog", ToolCallPolicy.resolve("file_read").source)
        assertTrue(ToolCallPolicy.resolve("browser_use").untrustedOutput)
    }

    @Test
    fun `an unknown tool is never auto-approved`() {
        val d = ToolCallPolicy.resolve("not_registered_anywhere")
        assertEquals(ToolCallPolicy.Tier.ASK, d.tier)
        assertEquals("unknown-tool", d.source)
    }

    @Test
    fun `undeclared MCP hints use the spec pessimistic defaults`() {
        val d = ToolCallPolicy.fromMcp("mcp__notes__delete", null)
        assertEquals(ToolCallPolicy.Tier.ASK, d.tier)
        assertEquals("mcp-pessimistic-default", d.source)
        assertTrue(d.untrustedOutput)
        assertFalse(d.idempotent)
        assertEquals(ToolCallPolicy.Tier.ASK, ToolCallPolicy.resolve("mcp_call").tier)
    }

    @Test
    fun `declared MCP hints can earn auto and a closed world`() {
        val d = ToolCallPolicy.fromMcp(
            "mcp__notes__list",
            ToolCallPolicy.McpHints(
                readOnly = true, destructive = false, idempotent = true, openWorld = false,
            ),
        )
        assertEquals(ToolCallPolicy.Tier.AUTO, d.tier)
        assertEquals("mcp-annotations", d.source)
        assertFalse(d.untrustedOutput)
        assertTrue(d.idempotent)
    }

    @Test
    fun `a destructive MCP tool still asks even when declared`() {
        val d = ToolCallPolicy.fromMcp(
            "mcp__notes__wipe",
            ToolCallPolicy.McpHints(readOnly = false, destructive = true, openWorld = false),
        )
        assertEquals(ToolCallPolicy.Tier.ASK, d.tier)
    }

    @Test
    fun `the audit line is one parseable object`() {
        val d = ToolCallPolicy.resolve("shell_execute")
        val line = ToolCallPolicy.line(7, d)
        assertTrue(line.startsWith("{"))
        assertTrue(line.endsWith("}"))
        assertTrue(line.contains("\"turn\":7"))
        assertTrue(line.contains("\"tool\":\"shell_execute\""))
        assertTrue(line.contains("\"tier\":\"ask\""))
        assertFalse(line.contains("\n"))
    }
}
