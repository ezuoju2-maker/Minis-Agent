package com.openminis.app.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellTerminationTest {

    @Test
    fun `the exit code table has one meaning per value`() {
        val cases = listOf(
            Triple(0, TerminationReason.SUCCESS, false),
            Triple(1, TerminationReason.EXIT_NONZERO, false),
            Triple(126, TerminationReason.EXIT_NONZERO, false),
            Triple(127, TerminationReason.EXIT_NONZERO, false),
            Triple(124, TerminationReason.TIMEOUT, true),
            Triple(125, TerminationReason.OUTPUT_LIMIT, true),
            Triple(130, TerminationReason.SIGNAL, false),
            Triple(137, TerminationReason.SIGNAL, false),
            Triple(143, TerminationReason.SIGNAL, false),
            Triple(132, TerminationReason.SECCOMP_CRASH, false),
            Triple(135, TerminationReason.SECCOMP_CRASH, false),
            Triple(139, TerminationReason.SECCOMP_CRASH, false),
            Triple(159, TerminationReason.SECCOMP_CRASH, false),
            Triple(-1, TerminationReason.UNKNOWN, false),
        )
        for ((code, reason, supervisor) in cases) {
            val t = ShellTermination.classify(code)
            assertEquals("exit $code", reason, t.reason)
            assertEquals("exit $code supervisor", supervisor, t.supervisorInitiated)
            assertEquals(code, t.exitCode!!)
        }
    }

    @Test
    fun `explicit supervisor flags win over the numeric code`() {
        assertEquals(TerminationReason.TIMEOUT, ShellTermination.classify(0, timedOut = true).reason)
        assertEquals(TerminationReason.CANCELLED, ShellTermination.classify(0, cancelled = true).reason)
        assertEquals(TerminationReason.START_REJECTED, ShellTermination.classify(0, startRejected = true).reason)
        assertEquals(TerminationReason.OUTPUT_LIMIT, ShellTermination.classify(0, outputLimitHit = true).reason)
        assertTrue(ShellTermination.classify(0, timedOut = true).supervisorInitiated)
    }

    @Test
    fun `an unobservable exit is unknown and never successful`() {
        val t = ShellTermination.classify(null)
        assertEquals(TerminationReason.UNKNOWN, t.reason)
        assertNull(t.exitCode)
        assertFalse(t.supervisorInitiated)
    }

    @Test
    fun `generic signal names cover our own kills and common signals`() {
        assertEquals("SIGINT", ShellTermination.genericSignalName(130))
        assertEquals("SIGKILL", ShellTermination.genericSignalName(137))
        assertEquals("SIGTERM", ShellTermination.genericSignalName(143))
        assertEquals("SIGABRT", ShellTermination.genericSignalName(134))
        assertEquals("SIGBUS", ShellTermination.genericSignalName(135))
        assertEquals("SIG42", ShellTermination.genericSignalName(170))
        assertNull(ShellTermination.genericSignalName(124))
        assertNull(ShellTermination.genericSignalName(null))
    }

    @Test
    fun `seccomp names are restricted to the four retryable crashes`() {
        assertEquals("SIGILL", ShellTermination.seccompSignalName(132))
        assertEquals("SIGBUS", ShellTermination.seccompSignalName(135))
        assertEquals("SIGSEGV", ShellTermination.seccompSignalName(139))
        assertEquals("SIGSYS", ShellTermination.seccompSignalName(159))
        assertNull(ShellTermination.seccompSignalName(137))
        assertNull(ShellTermination.seccompSignalName(0))
        assertNull(ShellTermination.seccompSignalName(null))
    }

    @Test
    fun `the fallback policy derives its table from the shared taxonomy`() {
        assertEquals(ShellTermination.SECCOMP_FATAL_SIGNALS.keys, SeccompFallbackPolicy.RETRYABLE_EXIT_CODES)
        assertEquals(setOf(132, 135, 139, 159), SeccompFallbackPolicy.RETRYABLE_EXIT_CODES)
        for (code in SeccompFallbackPolicy.RETRYABLE_EXIT_CODES) {
            assertEquals(ShellTermination.seccompSignalName(code), SeccompFallbackPolicy.signalName(code))
        }
        assertNull(SeccompFallbackPolicy.signalName(137))
    }

    @Test
    fun `classifying a seccomp crash still allows the fallback decision`() {
        val t = ShellTermination.classify(139)
        assertEquals(TerminationReason.SECCOMP_CRASH, t.reason)
        assertEquals("SIGSEGV", t.signalName)
        assertTrue(SeccompFallbackPolicy.shouldRetryWithoutSeccomp(139, 40, false, false))
    }

    @Test
    fun `supervisor constants match the executors`() {
        assertEquals(124, ShellTermination.TIMEOUT_EXIT)
        assertEquals(125, ShellTermination.OUTPUT_LIMIT_EXIT)
        assertEquals(128, ShellTermination.SIGNAL_BASE)
        assertEquals(130, ShellTermination.CANCELLED_EXIT)
    }
}
