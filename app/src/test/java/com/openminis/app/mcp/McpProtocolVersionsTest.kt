package com.openminis.app.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpProtocolVersionsTest {

    @Test
    fun `the two eras are derived from the version`() {
        assertEquals(McpProtocolEra.MODERN, McpProtocolVersions.eraOf("2026-07-28"))
        for (v in McpProtocolVersions.LEGACY) {
            assertEquals(McpProtocolEra.LEGACY, McpProtocolVersions.eraOf(v))
        }
        assertEquals(McpProtocolEra.LEGACY, McpProtocolVersions.eraOf(null))
        assertEquals(McpProtocolEra.LEGACY, McpProtocolVersions.eraOf("1999-01-01"))
    }

    @Test
    fun `supported versions are exactly the five final revisions we speak`() {
        assertEquals(listOf("2026-07-28", "2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05"),
            McpProtocolVersions.SUPPORTED)
        assertTrue(McpProtocolVersions.isSupported("2026-07-28"))
        assertTrue(McpProtocolVersions.isSupported("2025-06-18"))
        assertTrue(McpProtocolVersions.isSupported("2025-03-26"))
        assertFalse(McpProtocolVersions.isSupported(null))
        assertFalse(McpProtocolVersions.isSupported("1999-01-01"))
    }

    @Test
    fun `the modern era uses an extension for tasks`() {
        assertEquals("io.modelcontextprotocol/tasks", McpProtocolVersions.TASKS_EXTENSION)
        assertEquals("2025-11-25", McpProtocolVersions.LATEST_LEGACY)
        assertEquals("io.modelcontextprotocol/protocolVersion", McpProtocolVersions.META_VERSION)
    }
}
