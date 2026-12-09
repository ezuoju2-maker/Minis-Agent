package com.openminis.app.provider.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import com.openminis.app.provider.contract.ProviderResilience.Outcome as O
import com.openminis.app.provider.contract.ProviderResilience.Decision as D
import com.openminis.app.provider.contract.ProviderResilience.State as S

class ProviderResilienceTest {

    private val R = ProviderResilience
    private val T0 = 1_700_000_000_000L

    @Before fun reset() = R.reset()

    private fun openByCorrelatedStreak(id: String = "acme/model-x"): ProviderResilience.Verdict {
        R.observe(id, O.RATE_LIMITED, T0)
        R.observe(id, O.CAPACITY, T0 + 1)
        return R.observe(id, O.RATE_LIMITED, T0 + 2)
    }

    // ---- state machine ------------------------------------------------------

    @Test fun `a new provider is CLOSED with no history`() {
        val v = R.decide("acme/x", T0)
        assertEquals(D.RETRY_SAME, v.decision)
        assertEquals(S.CLOSED, v.state)
        assertEquals("no-history", v.reason)
        assertEquals(0, R.size())
    }

    @Test fun `one transient failure still allows a same endpoint retry`() {
        val v = R.observe("acme/x", O.TRANSIENT, T0)
        assertEquals(D.RETRY_SAME, v.decision)
        assertEquals(S.CLOSED, v.state)
        assertEquals(1, v.consecutiveFailures)
        assertFalse(v.mustFallback)
        assertTrue(v.retrySame)
        assertEquals(1, R.size())
    }

    @Test fun `two correlated failures still allow a retry`() {
        R.observe("acme/x", O.RATE_LIMITED, T0)
        val v = R.observe("acme/x", O.CAPACITY, T0 + 1)
        assertEquals(D.RETRY_SAME, v.decision)
        assertEquals(S.CLOSED, v.state)
        assertEquals(2, v.consecutiveFailures)
    }

    @Test fun `the third correlated failure opens the breaker and fails fast`() {
        val v = openByCorrelatedStreak()
        assertEquals(D.FAIL_FAST, v.decision)
        assertEquals(S.OPEN, v.state)
        assertEquals("correlated-capacity-event", v.reason)
        assertTrue(v.correlated)
        assertTrue(v.mustFallback)
        assertFalse(v.retrySame)
        assertEquals(S.OPEN, R.snapshot("acme/model-x").state)
    }

    @Test fun `an OPEN breaker refuses another same endpoint retry during cooldown`() {
        openByCorrelatedStreak()
        val v = R.decide("acme/model-x", T0 + 10)
        assertEquals(D.FAIL_FAST, v.decision)
        assertEquals(S.OPEN, v.state)
        assertEquals("open-cooldown", v.reason)
        assertTrue(v.waitMs > 0)
        assertTrue(v.mustFallback)
    }

    @Test fun `after cooldown exactly one HALF OPEN probe is allowed`() {
        openByCorrelatedStreak()
        val h = R.snapshot("acme/model-x")
        val at = h.openUntilMs + 1
        val probe = R.decide("acme/model-x", at)
        assertEquals(D.PROBE, probe.decision)
        assertEquals(S.HALF_OPEN, probe.state)
        assertEquals("half-open-probe", probe.reason)
        assertTrue(probe.retrySame)
        val second = R.decide("acme/model-x", at + 1)
        assertEquals(D.WAIT, second.decision)
        assertEquals("probe-in-flight", second.reason)
    }

    @Test fun `a successful probe closes the breaker and clears the streak`() {
        openByCorrelatedStreak()
        val h = R.snapshot("acme/model-x")
        R.decide("acme/model-x", h.openUntilMs + 1)
        val v = R.observe("acme/model-x", O.SUCCESS, h.openUntilMs + 2)
        assertEquals(S.CLOSED, v.state)
        assertEquals(D.RETRY_SAME, v.decision)
        assertEquals(0, v.consecutiveFailures)
        assertEquals(S.CLOSED, R.snapshot("acme/model-x").state)
        assertEquals(0, R.snapshot("acme/model-x").consecutiveFailures)
    }

    @Test fun `a failed probe reopens with a longer cooldown`() {
        openByCorrelatedStreak()
        val first = R.snapshot("acme/model-x")
        R.decide("acme/model-x", first.openUntilMs + 1)
        val v = R.observe("acme/model-x", O.CAPACITY, first.openUntilMs + 2)
        assertEquals(S.OPEN, v.state)
        assertEquals(D.FAIL_FAST, v.decision)
        assertTrue("cooldown must escalate", v.cooldownMs > first.cooldownMs)
    }

    @Test fun `a terminal auth failure opens immediately and falls back`() {
        val v = R.observe("acme/x", O.AUTH, T0)
        assertEquals(D.FALLBACK, v.decision)
        assertEquals(S.OPEN, v.state)
        assertEquals("terminal-auth", v.reason)
        assertTrue(v.mustFallback)
    }

    @Test fun `a terminal quota failure also opens immediately`() {
        val v = R.observe("acme/x", O.QUOTA, T0)
        assertEquals(D.FALLBACK, v.decision)
        assertEquals(S.OPEN, v.state)
    }

    @Test fun `success resets a CLOSED failure streak`() {
        R.observe("acme/x", O.TRANSIENT, T0)
        R.observe("acme/x", O.TRANSIENT, T0 + 1)
        assertEquals(2, R.snapshot("acme/x").consecutiveFailures)
        R.observe("acme/x", O.SUCCESS, T0 + 2)
        assertEquals(0, R.snapshot("acme/x").consecutiveFailures)
        assertEquals(1, R.snapshot("acme/x").totalSuccesses)
    }

    @Test fun `reapprove explicitly closes an OPEN breaker`() {
        openByCorrelatedStreak()
        val h = R.reapprove("acme/model-x")
        assertEquals(S.CLOSED, h.state)
        assertEquals(0, h.consecutiveFailures)
        assertEquals("reapproved", h.lastReason)
        assertEquals(D.RETRY_SAME, R.decide("acme/model-x", T0 + 3).decision)
    }

    @Test fun `provider ids are case insensitive and whitespace trimmed`() {
        R.observe("  ACME/Model-X ", O.AUTH, T0)
        assertEquals(S.OPEN, R.snapshot("acme/model-x").state)
        assertEquals(1, R.size())
    }

    @Test fun `different providers have independent health`() {
        openByCorrelatedStreak("a/x")
        assertEquals(D.RETRY_SAME, R.decide("b/y", T0 + 10).decision)
        // An unknown provider returns the no-history verdict without
        // allocating a health record; independence is the RETRY_SAME above.
        assertEquals(1, R.size())
    }

    @Test fun `reset clears every health record`() {
        openByCorrelatedStreak()
        assertEquals(1, R.size())
        R.reset()
        assertEquals(0, R.size())
        assertEquals(S.CLOSED, R.snapshot("acme/model-x").state)
    }

    // ---- Retry-After --------------------------------------------------------

    @Test fun `the server Retry After hint wins over local backoff`() {
        val v = R.observe("acme/x", O.RATE_LIMITED, T0, retryAfterMs = 12_000L)
        assertEquals(12_000L, v.cooldownMs)
        assertEquals(12_000L, R.snapshot("acme/x").cooldownMs)
        // A single rate limit is not yet a correlated capacity event.
        assertEquals(S.CLOSED, R.snapshot("acme/x").state)
        assertEquals(0L, R.snapshot("acme/x").openUntilMs)
    }

    @Test fun `a tiny Retry After is clamped to one second`() {
        val v = R.observe("acme/x", O.RATE_LIMITED, T0, retryAfterMs = 5L)
        assertEquals(1_000L, v.cooldownMs)
    }

    @Test fun `a huge Retry After is clamped to three minutes`() {
        val v = R.observe("acme/x", O.AUTH, T0, retryAfterMs = 60 * 60 * 1000L)
        assertEquals(R.RETRY_AFTER_CAP_MS, v.cooldownMs)
        assertTrue(v.cooldownMs <= R.MAX_COOLDOWN_MS)
    }

    @Test fun `openUntil uses the cooldown from the observe call`() {
        val v = R.observe("acme/x", O.AUTH, T0, retryAfterMs = 10_000L)
        assertEquals(T0 + 10_000L, R.snapshot("acme/x").openUntilMs)
        assertEquals(D.FAIL_FAST, R.decide("acme/x", T0 + 9_999L).decision)
        assertEquals(D.PROBE, R.decide("acme/x", T0 + 10_001L).decision)
    }

    // ---- audit --------------------------------------------------------------

    @Test fun `verdict line is parseable NDJSON and never writes a key`() {
        val v = openByCorrelatedStreak()
        val line = R.line(v)
        val j = org.json.JSONObject(line)
        assertEquals("provider-resilience", j.getString("event"))
        assertEquals("board11-1", j.getString("policy_version"))
        assertEquals("fail_fast", j.getString("decision"))
        assertEquals("open", j.getString("state"))
        assertTrue(j.getBoolean("correlated"))
        assertEquals(3, j.getInt("streak"))
        assertEquals(3, j.getInt("correlated_streak"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(line.contains("sk-"))
        assertFalse(line.contains("Bearer"))
        assertFalse(line.contains("\n"))
    }

    @Test fun `audit reports the state machine sizes`() {
        openByCorrelatedStreak("a/x")
        val j = org.json.JSONObject(R.audit())
        assertEquals(1, j.getInt("providers"))
        assertEquals(3, j.getInt("states"))
        assertEquals(7, j.getInt("outcomes"))
        assertEquals(5, j.getInt("decisions"))
        assertEquals("board11-1", j.getString("policy_version"))
        assertTrue(j.getBoolean("pins_in_memory"))
    }

    @Test fun `the resilience object stays pure JVM`() {
        val s = ProductionSources.read("provider/contract/ProviderResilience.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("enum class State"))
        assertTrue(s.contains("fun observe("))
        assertTrue(s.contains("fun decide("))
        assertTrue(s.contains("fun reapprove("))
        assertTrue(s.contains("security_boundary"))
    }

    @Test fun `the breaker is wired into the ChatViewModel fallback decision`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("ProviderResilience.observe("))
        assertTrue(vm.contains("resilience.decide(providerKey)"))
        assertTrue(vm.contains("breaker.mustFallback"))
        assertTrue(vm.contains("ProviderResilience.Outcome.SUCCESS"))
        assertTrue(vm.contains("val failureOutcome = when"))
    }
}
