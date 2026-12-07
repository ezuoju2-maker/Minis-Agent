package com.openminis.app.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpResourceWatcherTest {

    @Test
    fun `subscribe is idempotent and bounded`() {
        val w = McpResourceWatcher(maxUris = 1)
        assertTrue(w.subscribe("file:///a"))
        assertFalse(w.subscribe("file:///a"))
        assertFalse(w.subscribe("file:///b"))
        assertEquals(1, w.size())
    }

    @Test
    fun `duplicate notifications are suppressed`() {
        val w = McpResourceWatcher()
        w.subscribe("file:///a")
        assertTrue(w.onUpdated("file:///a", "hash1"))
        assertFalse(w.onUpdated("file:///a", "hash1"))
        assertTrue(w.onUpdated("file:///a", "hash2"))
        assertFalse(w.onUpdated("file:///b", "hash1"))
    }

    @Test
    fun `listChanged invalidates fingerprints but keeps subscriptions`() {
        val w = McpResourceWatcher()
        w.subscribe("file:///a")
        w.onUpdated("file:///a", "hash1")
        assertEquals(listOf("file:///a"), w.listChanged())
        assertTrue(w.onUpdated("file:///a", "hash1"))
    }

    @Test
    fun `unsubscribe removes the fingerprint`() {
        val w = McpResourceWatcher()
        w.subscribe("file:///a")
        assertTrue(w.unsubscribe("file:///a"))
        assertFalse(w.unsubscribe("file:///a"))
        assertFalse(w.onUpdated("file:///a", "x"))
    }
}
