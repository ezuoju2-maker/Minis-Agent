package com.openminis.app.sandbox

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract for the "device control tools are unavailable" regression.
 *
 * Every android-* CLI is proxied by proot only when the shell gate sees a listening offload
 * socket; otherwise the rootfs stub answers "unavailable - DeepSeek could not start its native
 * offload service". These assertions pin the three properties whose loss produced that symptom
 * for a whole session: the gate must not give up on a fixed wall-clock window, the gate must be
 * able to restart a bind that never happened, and a reply must never be dropped silently.
 */
class NativeOffloadAvailabilityTest {

    private val source: String by lazy { ProductionSources.read("sandbox/NativeOffload.kt") }

    private fun functionBody(signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("missing function: $signature", start >= 0)
        val open = source.indexOf('{', start)
        var depth = 0
        var i = open
        while (i < source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(open, i + 1)
                }
            }
            i++
        }
        error("unterminated function: $signature")
    }

    @Test
    fun gateDoesNotBailOutOnMainThread() {
        val body = functionBody("fun awaitListening(")
        assertFalse("awaitListening must not refuse to wait just because it runs on the main thread",
            body.contains("isCurrentThread"))
    }

    @Test
    fun gateHasNoFixedAvailabilityWindow() {
        val body = functionBody("fun awaitListening(")
        assertFalse("awaitListening must not treat a stale degraded window as permanent failure",
            body.contains("AWAIT_WINDOW_MS"))
        assertFalse("AWAIT_WINDOW_MS must be gone from the server entirely",
            source.contains("AWAIT_WINDOW_MS"))
        assertTrue("awaitListening must wait for the whole timeout budget", body.contains("deadline"))
    }

    @Test
    fun gateCanRestartAnIdleBind() {
        assertTrue("awaitReady must exist so a shell can restart a bind that never happened",
            source.contains("fun awaitReady("))
        assertTrue("awaitReady must remember the rootfs to restart from",
            source.contains("rootfsDirRef"))
    }

    @Test
    fun everyShellGateUsesTheSelfHealingEntryPoint() {
        val shells = listOf(
            "sandbox/FreshProcessShell.kt",
            "sandbox/PRootKernel.kt",
            "sandbox/PersistentShell.kt",
            "sandbox/TerminalSession.kt",
        )
        for (shell in shells) {
            val text = ProductionSources.read(shell)
            assertTrue("$shell must gate on awaitReady()", text.contains("NativeOffloadServer.awaitReady()"))
            assertFalse("$shell must not gate on the bare awaitListening()", text.contains("NativeOffloadServer.awaitListening()"))
        }
    }

    @Test
    fun heldPrimarySocketNameFallsBackToGenerations() {
        val primary = NativeOffloadServer.socketNameFor(10_123, 4_567)
        assertEqualsName("native-offload-10123-4567", primary)
        val retry = NativeOffloadServer.retrySocketNameFor(primary, 3)
        assertNotEquals(primary, retry)
        assertEqualsName("native-offload-10123-4567-r3", retry)
        assertTrue("every shell must read the name that actually bound, not a frozen one",
            source.contains("val socketName: String get() = activeSocketName"))
    }

    @Test
    fun replyIsAlwaysAnsweredAndDirectoryIsVerified() {
        val writeReply = functionBody("private fun writeReply(")
        assertTrue("reply dir must be verified, not assumed", writeReply.contains("isDirectory"))
        assertTrue("missing reply dir must be created", writeReply.contains("mkdirs()"))
        assertFalse("reply dir must not be a hard precondition that kills the reply",
            writeReply.contains("throw IllegalStateException(\"server not started\")"))
        assertTrue("a reply failure must still answer the client",
            source.contains("Never drop the connection without an answer"))
    }

    private fun assertEqualsName(expected: String, actual: String) {
        org.junit.Assert.assertEquals(expected, actual)
    }
}
