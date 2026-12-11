package com.openminis.app.agent.approval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch

/**
 * These tests are written to FAIL on the pre-rewalk coordinator: it approved
 * the caller-supplied Pending.command, bound nothing, and had no synchronisation.
 */
class ApprovalTokenBindingTest {

    private val now = 7_000_000L

    private fun pendingCommand(): Pair<ApprovalCoordinator, Pending> {
        val c = ApprovalCoordinator()
        val p = (c.submit("rm -rf build", CommandRisk.WARN, now) as Submission.NeedsUser).pending
        return c to p
    }

    @Test
    fun `a token carries a stable digest and a policy version`() {
        val (c, p) = pendingCommand()
        assertEquals(APPROVAL_TOKEN_POLICY_VERSION, p.tokenVersion)
        assertEquals(64, p.argsHash.length)
        assertTrue(p.argsHash.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(p.argsHash, c.argsHash("rm -rf build"))
        // Whitespace / quote normalisation must not create a different token binding.
        assertEquals(p.argsHash, c.argsHash("  rm   -rf 'build'  "))
    }

    @Test
    fun `a reconstructed Pending with the same id but a different command is refused`() {
        val (c, p) = pendingCommand()
        val forged = p.copy(command = "rm -rf /")
        val r = c.resolve(forged, ApprovalMode.ALLOW_SESSION, now + 10)
        assertTrue(r is Resolution.Denied)
        assertTrue((r as Resolution.Denied).reason.contains("mismatch"))
        assertEquals(1, c.claimConflicts())
        assertEquals(0, c.claimCount())
        // The forged command must not have been remembered as approved.
        assertFalse(c.submit("rm -rf /", CommandRisk.WARN, now + 20) is Submission.Run)
    }

    @Test
    fun `a token with a forged digest is refused`() {
        val (c, p) = pendingCommand()
        val r = c.resolve(p.copy(argsHash = "0".repeat(64)), ApprovalMode.ALLOW_SESSION, now + 10)
        assertTrue(r is Resolution.Denied)
        assertEquals(1, c.claimConflicts())
    }

    @Test
    fun `a token minted under an older policy version is refused`() {
        val (c, p) = pendingCommand()
        val r = c.resolve(p.copy(tokenVersion = "board03-1"), ApprovalMode.ALLOW_SESSION, now + 10)
        assertTrue(r is Resolution.Denied)
        assertEquals(1, c.claimConflicts())
    }

    @Test
    fun `a token with a different risk scope or asked time is refused`() {
        val (c, p) = pendingCommand()
        assertTrue(c.resolve(p.copy(risk = CommandRisk.BLOCK), ApprovalMode.DENY, now) is Resolution.Denied)
        assertEquals(1, c.claimConflicts())
        val (c2, p2) = pendingCommand()
        assertTrue(c2.resolve(p2.copy(scope = "other"), ApprovalMode.DENY, now) is Resolution.Denied)
        val (c3, p3) = pendingCommand()
        assertTrue(c3.resolve(p3.copy(askedAtMs = now + 1), ApprovalMode.DENY, now) is Resolution.Denied)
    }

    @Test
    fun `the registered command is the only command that can be approved`() {
        val (c, p) = pendingCommand()
        val r = c.resolve(p, ApprovalMode.ALLOW_ALWAYS, now + 10)
        assertTrue(r is Resolution.Approved)
        assertEquals("rm -rf build", (r as Resolution.Approved).command)
        assertEquals(1, c.claimCount())
        assertEquals(0, c.claimConflicts())
    }

    @Test
    fun `concurrent resolves on one token allow exactly one approval`() {
        val (c, p) = pendingCommand()
        val threads = 8
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val outcomes = Collections.synchronizedList(mutableListOf<Resolution>())
        repeat(threads) {
            Thread {
                start.await()
                outcomes.add(c.resolve(p, ApprovalMode.ALLOW_SESSION, now + 10))
                done.countDown()
            }.start()
        }
        start.countDown()
        done.await()
        assertEquals(threads, outcomes.size)
        assertEquals(1, outcomes.count { it is Resolution.Approved })
        assertEquals(threads - 1, outcomes.count { it is Resolution.Denied })
        assertEquals(0, c.openCount())
        assertEquals(0, c.claimConflicts())
    }

    @Test
    fun `concurrent submits allocate distinct token ids`() {
        val c = ApprovalCoordinator(timeoutMs = 600_000)
        val threads = 16
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val ids = Collections.synchronizedList(mutableListOf<Long>())
        repeat(threads) { i ->
            Thread {
                start.await()
                val s = c.submit("rm -rf build-$i", CommandRisk.WARN, now)
                if (s is Submission.NeedsUser) ids.add(s.pending.id)
                done.countDown()
            }.start()
        }
        start.countDown()
        done.await()
        assertEquals(threads, ids.size)
        assertEquals(threads, ids.distinct().size)
        assertEquals(threads, c.openCount())
    }

    @Test
    fun `the claim audit line reports binding without leaking the command`() {
        val (c, p) = pendingCommand()
        c.resolve(p, ApprovalMode.ALLOW_SESSION, now + 10)
        val line = c.line()
        assertTrue(line.contains("\"args_hash_bound\":true"))
        assertTrue(line.contains("\"atomic_claim\":true"))
        assertTrue(line.contains("\"claims\":1"))
        assertTrue(line.contains("\"conflicts\":0"))
        assertFalse(line.contains("rm -rf"))
    }
}
