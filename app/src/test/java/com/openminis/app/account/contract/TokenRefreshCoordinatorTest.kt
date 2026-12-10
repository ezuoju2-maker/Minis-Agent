package com.openminis.app.account.contract

import com.openminis.app.ProductionSources
import com.openminis.app.account.contract.TokenRefreshCoordinator.Decision
import com.openminis.app.account.contract.TokenRefreshCoordinator.Expiry
import com.openminis.app.account.contract.TokenRefreshCoordinator.FailureKind
import com.openminis.app.account.contract.TokenRefreshCoordinator.Outcome
import com.openminis.app.account.contract.TokenRefreshCoordinator.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TokenRefreshCoordinatorTest {

    private val C = TokenRefreshCoordinator
    private val T0 = 1_700_000_000_000L

    @Before fun reset() = C.reset()

    private fun lead(k: String = "openai/inst-1", v: String = "v0", now: Long = T0) =
        C.begin(k, now, v, expiresAtMs = now + 60_000L)

    // ---- expiry classification ---------------------------------------------

    @Test fun `no expiry timestamp is treated as fresh`() {
        assertEquals(Expiry.FRESH, C.expiry(0L, T0))
        assertEquals(Expiry.FRESH, C.expiry(-1L, T0))
    }

    @Test fun `far future expiry is fresh`() {
        assertEquals(Expiry.FRESH,
            C.expiry(T0 + C.DEFAULT_REFRESH_SKEW_MS + 1_000L, T0))
    }

    @Test fun `expiry inside the refresh window triggers a refresh`() {
        assertEquals(Expiry.REFRESH_NOW,
            C.expiry(T0 + C.DEFAULT_REFRESH_SKEW_MS - 1_000L, T0))
        assertEquals(Expiry.REFRESH_NOW, C.expiry(T0 + 1_000L, T0))
    }

    @Test fun `a slightly expired token survives a fast device clock`() {
        assertEquals(Expiry.EXPIRED_WITHIN_SKEW, C.expiry(T0 - 1_000L, T0))
        assertEquals(Expiry.EXPIRED_WITHIN_SKEW,
            C.expiry(T0 - C.CLOCK_SKEW_TOLERANCE_MS + 1L, T0))
    }

    @Test fun `a genuinely expired token is expired`() {
        assertEquals(Expiry.EXPIRED,
            C.expiry(T0 - C.CLOCK_SKEW_TOLERANCE_MS - 1L, T0))
    }

    @Test fun `custom skew and clock tolerance are honoured`() {
        assertEquals(Expiry.REFRESH_NOW, C.expiry(T0 + 5_000L, T0, skewMs = 10_000L))
        assertEquals(Expiry.EXPIRED, C.expiry(T0 - 2_000L, T0, clockSkewMs = 1_000L))
    }

    // ---- single flight -------------------------------------------------------

    @Test fun `a fresh provider gets one LEAD at generation one`() {
        val v = lead()
        assertEquals(Decision.LEAD, v.decision)
        assertEquals(State.REFRESHING, v.state)
        assertEquals(1L, v.generation)
        assertTrue(v.isLead)
        assertTrue(v.mayProceed)
        assertEquals("lead", v.reason)
    }

    @Test fun `a concurrent caller WAITs and is merged into the LEAD`() {
        lead()
        val v = C.begin("openai/inst-1", T0 + 10, "v0")
        assertEquals(Decision.WAIT, v.decision)
        assertEquals(State.REFRESHING, v.state)
        assertEquals(1L, v.generation)
        assertEquals("single-flight-merge", v.reason)
        assertTrue(v.mustWait)
        assertFalse(v.mayProceed)
        assertEquals(1, C.snapshot("openai/inst-1").totalMergedWaits)
        assertEquals(1, C.snapshot("openai/inst-1").totalLeadRefreshes)
    }

    @Test fun `different providers have independent state`() {
        lead("a/x")
        assertEquals(Decision.LEAD, lead("b/y").decision)
        assertEquals(2, C.size())
    }

    @Test fun `provider keys are trimmed and case insensitive`() {
        lead("  OpenAI/Inst-1 ")
        assertEquals(State.REFRESHING, C.snapshot("openai/inst-1").state)
        assertEquals(1, C.size())
    }

    @Test fun `a changed token version is reported as an external rotation`() {
        lead("p", "v0")
        C.recordSuccess("p", T0 + 1, 1L, "v0")
        val v = lead("p", "v1", T0 + 2)
        assertEquals(Decision.LEAD, v.decision)
        assertEquals("external-rotation", v.reason)
    }

    // ---- generation protection ----------------------------------------------

    @Test fun `a current generation success is accepted and resets the streak`() {
        lead("p", "v0")
        val r = C.recordSuccess("p", T0 + 1, 1L, "v1", T0 + 3_600_000L)
        assertEquals(Outcome.ACCEPTED, r.outcome)
        assertEquals(State.IDLE, r.state)
        assertTrue(r.accepted)
        assertEquals(0, r.consecutiveFailures)
        assertEquals("v1", C.snapshot("p").tokenVersion)
    }

    @Test fun `a successful refresh legitimately rotates the token`() {
        lead("p", "v0")
        val r = C.recordSuccess("p", T0 + 1, 1L, "brand-new-version")
        assertEquals(Outcome.ACCEPTED, r.outcome)
        assertEquals("brand-new-version", C.snapshot("p").tokenVersion)
    }

    @Test fun `a stale generation success never writes back`() {
        lead("p", "v0")
        C.recordSuccess("p", T0 + 1, 1L, "v1")
        lead("p", "v1", T0 + 2) // generation 2
        val stale = C.recordSuccess("p", T0 + 3, 1L, "v0-old")
        assertEquals(Outcome.STALE_GENERATION, stale.outcome)
        assertFalse(stale.accepted)
        assertEquals("v1", C.snapshot("p").tokenVersion)
        assertTrue(C.snapshot("p").totalStaleRejections >= 1)
    }

    @Test fun `a stale generation failure never changes terminal state`() {
        lead("p", "v0")
        val r = C.recordFailure("p", T0 + 1, 99L, FailureKind.INVALID_GRANT)
        assertEquals(Outcome.STALE_GENERATION, r.outcome)
        assertEquals(State.REFRESHING, r.state)
        assertFalse(C.snapshot("p").state == State.REAUTH_REQUIRED)
    }

    @Test fun `recording without an in flight refresh is stale`() {
        assertEquals(Outcome.STALE_GENERATION,
            C.recordSuccess("p", T0, 1L, "v1").outcome)
        assertEquals(Outcome.STALE_GENERATION,
            C.recordFailure("p", T0, 1L, FailureKind.SERVER).outcome)
    }

    // ---- rotation conflict vs dead account ----------------------------------

    @Test fun `a changed refresh token on failure is a rotation conflict not reauth`() {
        lead("p", "v0")
        val r = C.recordFailure("p", T0 + 1, 1L, FailureKind.INVALID_GRANT,
            observedTokenVersion = "v1")
        assertEquals(Outcome.ROTATION_CONFLICT, r.outcome)
        assertEquals(State.IDLE, r.state)
        assertFalse(r.needsReauth)
        assertEquals(0, r.consecutiveFailures)
    }

    @Test fun `an explicit ROTATION_CONFLICT kind is never marked reauth`() {
        lead("p", "v0")
        val r = C.recordFailure("p", T0 + 1, 1L, FailureKind.ROTATION_CONFLICT)
        assertEquals(Outcome.ROTATION_CONFLICT, r.outcome)
        assertFalse(r.needsReauth)
    }

    @Test fun `an unchanged token with invalid_grant does require reauth`() {
        lead("p", "v0")
        val r = C.recordFailure("p", T0 + 1, 1L, FailureKind.INVALID_GRANT,
            observedTokenVersion = "v0")
        assertEquals(Outcome.REAUTH_REQUIRED, r.outcome)
        assertEquals(State.REAUTH_REQUIRED, r.state)
        assertTrue(r.needsReauth)
    }

    @Test fun `a REAUTH_REQUIRED provider refuses further leads`() {
        lead("p", "v0")
        C.recordFailure("p", T0 + 1, 1L, FailureKind.INVALID_GRANT,
            observedTokenVersion = "v0")
        val v = lead("p", "v0", T0 + 2)
        assertEquals(Decision.REAUTH_REQUIRED, v.decision)
        assertEquals("reauth-required", v.reason)
        assertFalse(v.mayProceed)
    }

    @Test fun `reapprove clears the reauth state and the streak`() {
        lead("p", "v0")
        C.recordFailure("p", T0 + 1, 1L, FailureKind.INVALID_GRANT,
            observedTokenVersion = "v0")
        val h = C.reapprove("p")
        assertEquals(State.IDLE, h.state)
        assertEquals(0, h.consecutiveFailures)
        assertEquals("reapproved", h.lastReason)
        assertEquals(Decision.LEAD, lead("p", "v0", T0 + 3).decision)
    }

    // ---- recursion cap / cooldown -------------------------------------------

    @Test fun `the third consecutive failure opens a cooldown`() {
        var gen = 0L
        for (i in 1..3) {
            gen = lead("p", "v0", T0 + i).generation
            C.recordFailure("p", T0 + i, gen, FailureKind.SERVER)
        }
        val v = lead("p", "v0", T0 + 10)
        assertEquals(Decision.COOLDOWN, v.decision)
        assertEquals(State.COOLDOWN, v.state)
        assertEquals("refresh-cooldown", v.reason)
        assertTrue(v.waitMs > 0)
        assertEquals(3, v.consecutiveFailures)
    }

    @Test fun `a cooldown expires and allows a new lead`() {
        var gen = 0L
        for (i in 1..3) {
            gen = lead("p", "v0", T0 + i).generation
            C.recordFailure("p", T0 + i, gen, FailureKind.SERVER)
        }
        val h = C.snapshot("p")
        assertEquals(Decision.LEAD, lead("p", "v0", h.cooldownUntilMs + 1).decision)
    }

    @Test fun `a success clears the failure streak before the cap`() {
        lead("p", "v0")
        C.recordFailure("p", T0 + 1, 1L, FailureKind.SERVER)
        // A failure closes the in-flight attempt; begin a fresh refresh so the
        // success is not rejected as a stale-generation write-back.
        val next = C.begin("p", T0 + 2, "v0")
        C.recordSuccess("p", T0 + 2, next.generation, "v1")
        assertEquals(0, C.snapshot("p").consecutiveFailures)
        assertEquals(State.IDLE, C.snapshot("p").state)
    }

    @Test fun `Retry After hint wins and is clamped to three minutes`() {
        lead("p", "v0")
        val r = C.recordFailure("p", T0, 1L, FailureKind.SERVER,
            retryAfterMs = 60 * 60 * 1000L)
        assertEquals(C.RETRY_AFTER_CAP_MS, r.cooldownMs)
    }

    @Test fun `a tiny Retry After is clamped to one second`() {
        lead("p", "v0")
        val r = C.recordFailure("p", T0, 1L, FailureKind.SERVER, retryAfterMs = 5L)
        assertEquals(1_000L, r.cooldownMs)
    }

    @Test fun `local cooldown escalates with the failure streak`() {
        lead("p", "v0")
        val a = C.recordFailure("p", T0, 1L, FailureKind.SERVER)
        lead("p", "v0", T0 + a.cooldownMs + 1)
        val b = C.recordFailure("p", T0 + a.cooldownMs + 1, 2L, FailureKind.SERVER)
        assertTrue("cooldown must escalate", b.cooldownMs > a.cooldownMs)
    }

    @Test fun `reset clears every health record`() {
        lead("p")
        assertEquals(1, C.size())
        C.reset()
        assertEquals(0, C.size())
        assertEquals(State.IDLE, C.snapshot("p").state)
    }

    // ---- audit ---------------------------------------------------------------

    @Test fun `begin line is parseable NDJSON and never contains a token`() {
        val v = lead("openai/inst-1", "version-fingerprint")
        val line = C.line(v)
        val j = org.json.JSONObject(line)
        assertEquals("auth-refresh-coordinator", j.getString("event"))
        assertEquals("board12-1", j.getString("policy_version"))
        assertEquals("openai/inst-1", j.getString("provider"))
        assertEquals("lead", j.getString("decision"))
        assertEquals("refreshing", j.getString("state"))
        assertEquals(1, j.getInt("generation"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(line.contains("refresh_token"))
        assertFalse(line.contains("Bearer"))
        assertFalse(line.contains("\n"))
    }

    @Test fun `result line is parseable NDJSON`() {
        lead("p", "v0")
        val r = C.recordSuccess("p", T0 + 1, 1L, "v1")
        val j = org.json.JSONObject(C.resultLine(r))
        assertEquals("auth-refresh-coordinator-result", j.getString("event"))
        assertEquals("accepted", j.getString("outcome"))
        assertEquals("idle", j.getString("state"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `audit reports the state machine sizes`() {
        lead("p")
        val j = org.json.JSONObject(C.audit())
        assertEquals(1, j.getInt("providers"))
        assertEquals(4, j.getInt("states"))
        assertEquals(4, j.getInt("decisions"))
        assertEquals(6, j.getInt("failure_kinds"))
        assertEquals(4, j.getInt("expiry_states"))
        assertEquals(3, j.getInt("recursion_cap"))
        assertEquals("board12-1", j.getString("policy_version"))
        assertTrue(j.getBoolean("pins_in_memory"))
    }

    // ---- source / wiring -----------------------------------------------------

    @Test fun `the coordinator stays pure JVM`() {
        val s = ProductionSources.read("account/contract/TokenRefreshCoordinator.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("fun begin("))
        assertTrue(s.contains("fun recordSuccess("))
        assertTrue(s.contains("fun recordFailure("))
        assertTrue(s.contains("fun expiry("))
        assertTrue(s.contains("fun reapprove("))
        assertTrue(s.contains("security_boundary"))
    }

    @Test fun `OAuthManager base refresh is wired to the coordinator`() {
        val s = ProductionSources.read("auth/OAuthManager.kt")
        assertTrue(s.contains("TokenRefreshCoordinator"))
        assertTrue(s.contains("coordinator.begin("))
        assertTrue(s.contains("coordinator.recordSuccess("))
        assertTrue(s.contains("coordinator.recordFailure("))
        assertTrue(s.contains("fun tokenVersionOf("))
        assertTrue(s.contains("beginVerdict.mayProceed"))
        assertTrue(s.contains("ROTATION_CONFLICT"))
    }

    @Test fun `ChatViewModel carries the account surface line`() {
        val s = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(s.contains("AccountSurfaceContract.line("))
        assertTrue(s.contains("accountGuard.preflight("))
        assertTrue(s.contains("accountGuard.classify429("))
        assertTrue(s.contains("if (!quotaAdmission.admitted) continue"))
    }

    @Test fun `docs gained the board 12 account section`() {
        val doc = listOf(java.io.File("../docs/security.md"),
            java.io.File("docs/security.md")).firstOrNull { it.isFile } ?: return
        val s = doc.readText()
        assertTrue(s.contains("## 十二、账号授权与配额（用户序列板块 12 / board12-1）"))
        assertTrue(s.contains("21 项能力：13 PROVIDED / 2 PARTIAL / 6 ABSENT"))
        assertTrue(s.contains("4 个 manager 没有并发保护"))
    }
}
