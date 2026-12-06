package com.openminis.app.agent.approval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandApprovalPolicyTest {

    private val now = 1_000_000L

    @Test
    fun `safe commands never ask`() {
        val p = CommandApprovalPolicy()
        assertTrue(p.decide("ls -la /var/minis/workspace", CommandRisk.SAFE, now) is ApprovalDecision.Execute)
    }

    @Test
    fun `blocked commands refuse even after an always allow`() {
        val p = CommandApprovalPolicy()
        p.remember("rm -rf /", ApprovalMode.ALLOW_ALWAYS, now)
        val d = p.decide("rm -rf /", CommandRisk.BLOCK, now)
        assertTrue(d is ApprovalDecision.Refuse)
    }

    @Test
    fun `warn without memory asks`() {
        val p = CommandApprovalPolicy()
        assertTrue(p.decide("rm -rf build", CommandRisk.WARN, now) is ApprovalDecision.Ask)
    }

    @Test
    fun `session allow executes until expiry then asks again`() {
        val p = CommandApprovalPolicy(sessionTtlMs = 60_000)
        p.remember("rm -rf build", ApprovalMode.ALLOW_SESSION, now)
        assertTrue(p.decide("rm -rf build", CommandRisk.WARN, now + 10_000) is ApprovalDecision.Execute)
        assertTrue(p.decide("rm -rf build", CommandRisk.WARN, now + 200_000) is ApprovalDecision.Ask)
    }

    @Test
    fun `always allow does not expire`() {
        val p = CommandApprovalPolicy(sessionTtlMs = 60_000)
        p.remember("chmod -R 777 /data", ApprovalMode.ALLOW_ALWAYS, now)
        assertTrue(p.decide("chmod -R 777 /data", CommandRisk.WARN, now + 10_000_000) is ApprovalDecision.Execute)
    }

    @Test
    fun `deny refuses`() {
        val p = CommandApprovalPolicy()
        p.remember("rm -rf build", ApprovalMode.DENY, now)
        assertTrue(p.decide("rm -rf build", CommandRisk.WARN, now) is ApprovalDecision.Refuse)
    }

    @Test
    fun `fingerprint ignores quote style but keeps the numbers`() {
        val p = CommandApprovalPolicy()
        val a = p.fingerprint("rm -rf \"build\"")
        val b = p.fingerprint("rm -rf build")
        assertEquals(a, b)
        // Approving `sleep 1` must not approve `sleep 999`.
        val c = p.fingerprint("kill -9 12345")
        val d = p.fingerprint("kill -9 98765")
        assertFalse(c == d)
        assertFalse(a == c)
    }

    @Test
    fun `a session approval never leaks into another session`() {
        val p = CommandApprovalPolicy()
        p.remember("rm -rf build", ApprovalMode.ALLOW_SESSION, now, scope = "session-A")
        assertTrue(p.decide("rm -rf build", CommandRisk.WARN, now, scope = "session-A") is ApprovalDecision.Execute)
        assertTrue(p.decide("rm -rf build", CommandRisk.WARN, now, scope = "session-B") is ApprovalDecision.Ask)
    }

    @Test
    fun `always allow is the only mode that crosses sessions`() {
        val p = CommandApprovalPolicy()
        p.remember("chmod -R 777 /data", ApprovalMode.ALLOW_ALWAYS, now, scope = "session-A")
        assertTrue(p.decide("chmod -R 777 /data", CommandRisk.WARN, now, scope = "session-Z") is ApprovalDecision.Execute)
    }

    @Test
    fun `memory survives a different path argument of the same shape`() {
        val p = CommandApprovalPolicy()
        p.remember("rm -rf build/cache", ApprovalMode.ALLOW_SESSION, now)
        assertTrue(p.decide("rm -rf build/cache", CommandRisk.WARN, now) is ApprovalDecision.Execute)
    }

    @Test
    fun `revoke and scope clearing drop memory`() {
        val p = CommandApprovalPolicy()
        p.remember("rm -rf build", ApprovalMode.ALLOW_SESSION, now, scope = "s1")
        p.remember("rm -rf dist", ApprovalMode.ALLOW_SESSION, now, scope = "s2")
        assertEquals(2, p.size)
        assertTrue(p.revoke("rm -rf build"))
        assertEquals(1, p.size)
        p.clearScope("s2")
        assertEquals(0, p.size)
        assertEquals(ApprovalMode.ASK, p.modeOf("rm -rf dist", now))
    }

    @Test
    fun `ask mode keeps asking`() {
        val p = CommandApprovalPolicy()
        p.remember("rm -rf build", ApprovalMode.ASK, now)
        assertTrue(p.decide("rm -rf build", CommandRisk.WARN, now) is ApprovalDecision.Ask)
    }

    @Test
    fun `session wide allow runs every warn command but never a blocked one`() {
        val p = CommandApprovalPolicy()
        p.rememberScopeWide("session", now)
        assertTrue(p.scopeWideAllowed(now))
        assertTrue(p.decide("rm -rf build", CommandRisk.WARN, now) is ApprovalDecision.Execute)
        assertTrue(p.decide("chmod 777 /tmp/x", CommandRisk.WARN, now) is ApprovalDecision.Execute)
        assertTrue("BLOCK outranks a blanket approval", p.decide("rm -rf /", CommandRisk.BLOCK, now) is ApprovalDecision.Refuse)
    }

    @Test
    fun `session wide allow expires with the session ttl`() {
        val p = CommandApprovalPolicy(sessionTtlMs = 60_000)
        p.rememberScopeWide("session", now)
        assertTrue(p.decide("rm -rf build", CommandRisk.WARN, now + 10_000) is ApprovalDecision.Execute)
        assertTrue(p.decide("rm -rf build", CommandRisk.WARN, now + 200_000) is ApprovalDecision.Ask)
    }

    @Test
    fun `session wide allow does not leak across scopes`() {
        val p = CommandApprovalPolicy()
        p.rememberScopeWide("s1", now)
        assertTrue(p.decide("git reset --hard", CommandRisk.WARN, now, scope = "s1") is ApprovalDecision.Execute)
        assertTrue(p.decide("git reset --hard", CommandRisk.WARN, now, scope = "s2") is ApprovalDecision.Ask)
    }

    @Test
    fun `a tainted run suspends the session-wide blanket approval`() {
        val p = CommandApprovalPolicy()
        p.rememberScopeWide("session", now)
        assertTrue(
            "没有污点时批量放行照常生效",
            p.decide("rm -rf build", CommandRisk.WARN, now) is ApprovalDecision.Execute,
        )
        assertTrue(
            "读到疑似注入后必须回到逐条确认",
            p.decide("rm -rf build", CommandRisk.WARN, now, tainted = true) is ApprovalDecision.Ask,
        )
    }

    @Test
    fun `a tainted run does not revoke per-command approvals`() {
        val p = CommandApprovalPolicy()
        p.remember("rm -rf build", ApprovalMode.ALLOW_SESSION, now)
        assertTrue(
            p.decide("rm -rf build", CommandRisk.WARN, now, tainted = true) is ApprovalDecision.Execute,
        )
    }

    @Test
    fun `blocked commands stay blocked no matter the taint`() {
        val p = CommandApprovalPolicy()
        p.remember("rm -rf /", ApprovalMode.ALLOW_ALWAYS, now)
        assertTrue(p.decide("rm -rf /", CommandRisk.BLOCK, now, tainted = true) is ApprovalDecision.Refuse)
    }

    @Test
    fun `a tainted deny still refuses`() {
        val p = CommandApprovalPolicy()
        p.remember("rm -rf build", ApprovalMode.DENY, now)
        assertTrue(p.decide("rm -rf build", CommandRisk.WARN, now, tainted = true) is ApprovalDecision.Refuse)
    }
}
