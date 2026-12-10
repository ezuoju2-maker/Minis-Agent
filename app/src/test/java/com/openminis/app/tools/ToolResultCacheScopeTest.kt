package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test

/** A read from another session is not evidence about this session's files. */
class ToolResultCacheScopeTest {

    private val args = """{"path":"/tmp/shared.txt"}"""

    @Before
    fun reset() {
        // The cache is a process-wide singleton; leave no scope behind.
        ToolResultCache.setScope("")
    }

    @After
    fun restore() {
        // Other suites assert the legacy key shape ("file_read|...") and may
        // run after this class in the same JVM.
        ToolResultCache.setScope("")
    }

    @Test
    fun `an empty scope keeps the legacy key shape`() {
        val key = ToolResultCache.keyFor("file_read", args)
        assertNotNull(key)
        assertFalse(key!!.contains("session="))
        assertEquals("", ToolResultCache.currentScope())
    }

    @Test
    fun `setting a scope puts the session and schema version in the key`() {
        ToolResultCache.setScope("session-A")
        val key = ToolResultCache.keyFor("file_read", args)!!
        assertTrue(key.contains("session=session-A"))
        assertTrue(key.contains(ToolResultCache.TOOL_SCHEMA_VERSION))
        assertTrue(ToolResultCache.currentScope().contains("session=session-A"))
    }

    @Test
    fun `two sessions never share a cache key`() {
        ToolResultCache.setScope("A")
        val a = ToolResultCache.keyFor("file_read", args)!!
        ToolResultCache.setScope("B")
        val b = ToolResultCache.keyFor("file_read", args)!!
        assertNotEquals(a, b)
    }

    @Test
    fun `switching scope drops the previous session's entries`() {
        ToolResultCache.setScope("A")
        val keyA = ToolResultCache.keyFor("file_read", args)!!
        ToolResultCache.put(keyA, "content from session A")

        ToolResultCache.setScope("B")
        assertNull("session B must not see A's read", ToolResultCache.get(keyA))
        ToolResultCache.setScope("A")
        assertNull("switching back must not resurrect a stale read", ToolResultCache.get(keyA))
    }

    @Test
    fun `the same session still hits its own cache`() {
        ToolResultCache.setScope("A")
        val key = ToolResultCache.keyFor("file_read", args)!!
        ToolResultCache.put(key, "body")
        assertEquals("body", ToolResultCache.get(key))
        assertEquals(1, ToolResultCache.size())
    }

    @Test
    fun `identical params with different titles still share a scoped key`() {
        ToolResultCache.setScope("A")
        val withTitle = ToolResultCache.keyFor("file_read", """{"path":"/tmp/x","tool_title":"Read x"}""")
        val plain = ToolResultCache.keyFor("file_read", """{"path":"/tmp/x"}""")
        assertEquals(withTitle, plain)
    }

    @Test
    fun `a writer is never given a cache key`() {
        ToolResultCache.setScope("A")
        assertNull(ToolResultCache.keyFor("file_write", args))
        assertNull(ToolResultCache.keyFor("shell_execute", """{"command":"ls"}"""))
    }

    @Test
    fun `setting the same scope twice does not clear the cache`() {
        ToolResultCache.setScope("A")
        val key = ToolResultCache.keyFor("file_read", args)!!
        ToolResultCache.put(key, "body")
        ToolResultCache.setScope("A")
        assertEquals("body", ToolResultCache.get(key))
    }

    @Test
    fun `one thousand scope flips never leak a key across sessions`() {
        var leaks = 0
        for (i in 0 until 1_000) {
            ToolResultCache.setScope("S$i")
            val key = ToolResultCache.keyFor("file_read", args)!!
            ToolResultCache.put(key, "body-$i")
            if (ToolResultCache.get(key) != "body-$i") leaks++
            ToolResultCache.setScope("OTHER")
            if (ToolResultCache.get(key) != null) leaks++
        }
        assertEquals(0, leaks)
    }
}
