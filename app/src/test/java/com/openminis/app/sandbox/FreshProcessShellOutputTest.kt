package com.openminis.app.sandbox

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Closing the stdout pipe too early truncated short commands (`echo hello` came back empty and
 * the next call showed the leftover). The status file only means the wrapper finished writing
 * its exit code; PRoot may still be flushing, so a live process needs a longer idle window.
 */
class FreshProcessShellOutputTest {

    @Test
    fun `dead process closes after the quiet window`() {
        val now = 10_000L
        assertFalse(FreshProcessShell.canCloseOutput(false, now, statusSeenAt = now - 100, lastReadAt = now - 100))
        assertTrue(FreshProcessShell.canCloseOutput(false, now, statusSeenAt = now - 200, lastReadAt = now - 200))
    }

    @Test
    fun `live process waits for a longer idle period`() {
        val now = 10_000L
        assertFalse(FreshProcessShell.canCloseOutput(true, now, statusSeenAt = now - 300, lastReadAt = now - 300))
        assertTrue(FreshProcessShell.canCloseOutput(true, now, statusSeenAt = now - 900, lastReadAt = now - 900))
    }

    @Test
    fun `drain cap always closes eventually`() {
        val now = 10_000L
        assertTrue(FreshProcessShell.canCloseOutput(true, now, statusSeenAt = now - 3_000, lastReadAt = now))
    }

    @Test
    fun `continuous output keeps the pipe open until the cap`() {
        val now = 10_000L
        assertFalse(FreshProcessShell.canCloseOutput(true, now, statusSeenAt = now - 1_500, lastReadAt = now))
    }
}
