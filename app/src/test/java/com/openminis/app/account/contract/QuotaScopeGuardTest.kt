package com.openminis.app.account.contract

import com.openminis.app.ProductionSources
import com.openminis.app.account.contract.QuotaScopeGuard.Action
import com.openminis.app.account.contract.QuotaScopeGuard.Admission
import com.openminis.app.account.contract.QuotaScopeGuard.Family
import com.openminis.app.account.contract.QuotaScopeGuard.Scope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuotaScopeGuardTest {

    private val G = QuotaScopeGuard
    private val NOW = 1_700_000_000_000L

    private fun classify(body: String?, headers: Map<String, String>? = null, status: Int = 429) =
        G.classify429(status, headers, body, NOW)

    // ---- five 429 families ---------------------------------------------------

    @Test fun `a non 429 response is not classified`() {
        assertNull(classify("rate_limit_error", status = 500))
        assertNull(classify(null, status = 401))
    }

    @Test fun `credit balance exhausted is a terminal spend cap`() {
        val v = classify("""{"error":{"code":"credit_balance_exhausted"}}""")!!
        assertEquals(Family.SPEND_CAP, v.family)
        assertEquals(Action.USER_ACTION, v.action)
        assertTrue(v.needsUserAction)
        assertFalse(v.retryable)
        assertEquals("spend-cap-terminal", v.rule)
        assertEquals(0L, v.cooldownMs)
    }

    @Test fun `organization spend limit is a spend cap`() {
        assertEquals(Family.SPEND_CAP,
            classify("organization_spend_limit_exceeded")!!.family)
        assertEquals(Family.SPEND_CAP,
            classify("project_spend_limit_exceeded")!!.family)
        assertEquals(Family.SPEND_CAP, classify("insufficient_quota")!!.family)
        assertEquals(Family.SPEND_CAP, classify("余额不足")!!.family)
    }

    @Test fun `token quota exceeded is a token rate limit`() {
        val v = classify("TOKEN_QUOTA_EXCEEDED")!!
        assertEquals(Family.TOKEN_RATE, v.family)
        assertEquals("token-rate-tpm", v.rule)
        assertTrue(v.retryable)
    }

    @Test fun `tokens per minute maps to token rate`() {
        assertEquals(Family.TOKEN_RATE,
            classify("Rate limit reached for tokens per minute")!!.family)
    }

    @Test fun `rate limit exceeded is a request rate limit`() {
        val v = classify("RATE_LIMIT_EXCEEDED")!!
        assertEquals(Family.REQUEST_RATE, v.family)
        assertEquals("request-rate-rpm", v.rule)
        assertTrue(v.retryable)
    }

    @Test fun `anthropic rate_limit_error maps to request rate`() {
        assertEquals(Family.REQUEST_RATE, classify("rate_limit_error")!!.family)
        assertEquals(Family.REQUEST_RATE, classify("too_many_requests")!!.family)
    }

    @Test fun `free tier daily cap waits for a reset`() {
        val v = classify("free model daily limit reached")!!
        assertEquals(Family.FREE_DAILY, v.family)
        assertEquals(Action.WAIT_RESET, v.action)
        assertFalse(v.retryable)
        assertEquals("free-daily-cap", v.rule)
    }

    @Test fun `upstream capacity prefers a model fallback`() {
        val v = classify("no_available_providers")!!
        assertEquals(Family.UPSTREAM_CAPACITY, v.family)
        assertEquals(Action.FALLBACK_MODEL, v.action)
        assertEquals("upstream-capacity", v.rule)
    }

    @Test fun `RESOURCE_EXHAUSTED is upstream capacity`() {
        assertEquals(Family.UPSTREAM_CAPACITY,
            classify("RESOURCE_EXHAUSTED")!!.family)
        assertEquals(Family.UPSTREAM_CAPACITY,
            classify("overloaded_error")!!.family)
    }

    @Test fun `an empty 429 body falls back to the generic rule`() {
        val v = classify(null)!!
        assertEquals(Family.GENERIC, v.family)
        assertEquals("generic-429", v.rule)
        assertTrue(v.retryable)
    }

    @Test fun `there are six rate patterns covering five real families`() {
        assertEquals(6, G.patternCount())
        // six enum values, one of them GENERIC (the catch-all, not a cause)
        assertEquals(5, Family.values().size - 1)
        assertEquals(5, AccountSurfaceContract.RATE_FAMILIES)
    }

    // ---- scope, hint and reset ----------------------------------------------

    @Test fun `scopeOf maps the three documented scopes`() {
        assertEquals(Scope.API_KEY, G.scopeOf("api_key"))
        assertEquals(Scope.SUBJECT, G.scopeOf("subject"))
        assertEquals(Scope.SUBJECT_MODEL, G.scopeOf("subject_model"))
        assertEquals(Scope.UNKNOWN, G.scopeOf(null))
        assertEquals(Scope.UNKNOWN, G.scopeOf("something_else"))
    }

    @Test fun `an api_key scope rotates the key`() {
        val v = classify("RATE_LIMIT_EXCEEDED",
            mapOf("X-RateLimit-Scope" to "api_key"))!!
        assertEquals(Scope.API_KEY, v.scope)
        assertEquals(Action.ROTATE_KEY, v.action)
    }

    @Test fun `a subject scope switches account`() {
        val v = classify("RATE_LIMIT_EXCEEDED",
            mapOf("x-ratelimit-scope" to "subject"))!!
        assertEquals(Scope.SUBJECT, v.scope)
        assertEquals(Action.SWITCH_ACCOUNT, v.action)
        assertTrue(v.needsDifferentAccount)
    }

    @Test fun `a subject_model scope switches account`() {
        val v = classify("RATE_LIMIT_EXCEEDED",
            mapOf("X-RateLimit-Scope" to "subject_model"))!!
        assertEquals(Scope.SUBJECT_MODEL, v.scope)
        assertEquals(Action.SWITCH_ACCOUNT, v.action)
        assertTrue(v.needsDifferentAccount)
    }

    @Test fun `a spend cap stays USER_ACTION even with a key scope`() {
        val v = classify("credit_balance_exhausted",
            mapOf("X-RateLimit-Scope" to "api_key"))!!
        assertEquals(Action.USER_ACTION, v.action)
        assertTrue(v.needsUserAction)
    }

    @Test fun `Retry After seconds becomes the cooldown`() {
        val v = classify("RATE_LIMIT_EXCEEDED", mapOf("Retry-After" to "3"))!!
        assertEquals(3_000L, v.cooldownMs)
        assertEquals(3_000L, G.retryAfterMs(mapOf("Retry-After" to "3"), null))
    }

    @Test fun `retry after ms wins over seconds`() {
        assertEquals(250L,
            G.retryAfterMs(mapOf("Retry-After" to "3", "retry-after-ms" to "250"), null)!!)
    }

    @Test fun `a huge Retry After is clamped`() {
        assertEquals(G.RETRY_AFTER_CAP_MS,
            G.retryAfterMs(mapOf("Retry-After" to "99999"), null)!!)
    }

    @Test fun `gRPC retryDelay in the body is understood`() {
        assertEquals(12_500L, G.retryAfterMs(null,
            """{"error":{"retryDelay":"12.5s"}}""")!!)
    }

    @Test fun `a delta reset header becomes resetMs`() {
        val v = classify("RATE_LIMIT_EXCEEDED",
            mapOf("X-RateLimit-Reset" to "60"))!!
        assertEquals(60_000L, v.resetMs)
    }

    @Test fun `an epoch seconds reset header becomes a delta`() {
        val v = classify("RATE_LIMIT_EXCEEDED",
            mapOf("X-RateLimit-Reset" to "1700000060"))!!
        assertEquals(60_000L, v.resetMs)
    }

    @Test fun `remaining and limit are recorded`() {
        val v = classify("RATE_LIMIT_EXCEEDED", mapOf(
            "X-RateLimit-Limit" to "60", "X-RateLimit-Remaining" to "0"))!!
        assertEquals(0L, v.remaining)
        assertEquals(60L, v.limit)
    }

    // ---- request-level preflight ---------------------------------------------

    @Test fun `an exhausted pool BLOCKs`() {
        val a = G.preflight("m", "exhausted")
        assertEquals(Admission.BLOCK, a.status)
        assertFalse(a.admitted)
        assertEquals("pool-exhausted", a.reason)
        assertTrue(a.suggestion.contains("switch account"))
    }

    @Test fun `a rate limited pool ROUTEs`() {
        val a = G.preflight("m", "rateLimited")
        assertEquals(Admission.ROUTE, a.status)
        assertTrue(a.shouldRoute)
        assertEquals("pool-rate-limited", a.reason)
    }

    @Test fun `utilization at the route threshold pre emptively routes`() {
        val a = G.preflight("m", "low", utilizedPercent = 92)
        assertEquals(Admission.ROUTE, a.status)
        assertEquals("preemptive-route", a.reason)
        assertEquals(92, a.routePercent)
    }

    @Test fun `utilization at 100 percent BLOCKs`() {
        assertEquals(Admission.BLOCK,
            G.preflight("m", "available", utilizedPercent = 100).status)
    }

    @Test fun `a low pool WARNS`() {
        val a = G.preflight("m", "low")
        assertEquals(Admission.WARN, a.status)
        assertTrue(a.shouldWarn)
        assertEquals("quota-low", a.reason)
    }

    @Test fun `utilization at the low threshold WARNS`() {
        assertEquals(Admission.WARN,
            G.preflight("m", "available", utilizedPercent = 80).status)
    }

    @Test fun `a stale snapshot only WARNS`() {
        val a = G.preflight("m", "available", isStale = true)
        assertEquals(Admission.WARN, a.status)
        assertEquals("quota-snapshot-stale", a.reason)
        assertTrue(a.suggestion.contains("advisory"))
    }

    @Test fun `unknown quota is UNKNOWN and never assumed unlimited`() {
        val a = G.preflight("m", "unknown")
        assertEquals(Admission.UNKNOWN, a.status)
        assertTrue(a.admitted)
        assertTrue(a.shouldWarn)
        assertTrue(a.suggestion.contains("do not assume unlimited"))
    }

    @Test fun `a blank status is UNKNOWN`() {
        assertEquals(Admission.UNKNOWN, G.preflight("m", null).status)
    }

    @Test fun `an available pool is ALLOW`() {
        val a = G.preflight("m", "available", utilizedPercent = 12, estimatedTokens = 4200)
        assertEquals(Admission.ALLOW, a.status)
        assertTrue(a.admitted)
        assertEquals(4200, a.estimatedTokens)
        assertTrue(a.reasonsEmpty())
    }

    @Test fun `thresholds are configurable`() {
        assertEquals(Admission.ROUTE,
            G.preflight("m", "available", utilizedPercent = 50,
                lowPercent = 40, routePercent = 50).status)
    }

    private fun QuotaScopeGuard.QuotaAdmission.reasonsEmpty(): Boolean =
        status == Admission.ALLOW

    // ---- audit ---------------------------------------------------------------

    @Test fun `limit line is parseable NDJSON with no secrets`() {
        val v = classify("credit_balance_exhausted")!!
        val line = G.line(v)
        val j = org.json.JSONObject(line)
        assertEquals("quota-scope-guard", j.getString("event"))
        assertEquals("board12-1", j.getString("policy_version"))
        assertEquals("spend_cap", j.getString("family"))
        assertEquals("user_action", j.getString("action"))
        assertEquals("spend-cap-terminal", j.getString("rule"))
        assertFalse(j.getBoolean("retryable"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(line.contains("sk-"))
        assertFalse(line.contains("\n"))
    }

    @Test fun `admission line is parseable NDJSON`() {
        val a = G.preflight("gpt-5.5", "available", utilizedPercent = 92,
            isStale = true, estimatedTokens = 9000)
        val j = org.json.JSONObject(G.admissionLine(a))
        assertEquals("quota-scope-guard-preflight", j.getString("event"))
        assertEquals("gpt-5.5", j.getString("model"))
        assertEquals("route", j.getString("status"))
        assertEquals(92, j.getInt("utilized_percent"))
        assertEquals(9000, j.getInt("estimated_tokens"))
        assertTrue(j.getBoolean("stale"))
        assertEquals(80, j.getInt("low_percent"))
        assertEquals(92, j.getInt("route_percent"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `audit reports the vocabulary sizes`() {
        val j = org.json.JSONObject(G.audit())
        assertEquals(6, j.getInt("rate_rules"))
        assertEquals(6, j.getInt("families"))
        assertEquals(4, j.getInt("scopes"))
        assertEquals(7, j.getInt("actions"))
        assertEquals(5, j.getInt("admissions"))
        assertEquals("board12-1", j.getString("policy_version"))
    }

    // ---- source / wiring -----------------------------------------------------

    @Test fun `the guard stays pure JVM`() {
        val s = ProductionSources.read("account/contract/QuotaScopeGuard.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("fun classify429("))
        assertTrue(s.contains("fun preflight("))
        assertTrue(s.contains("fun scopeOf("))
        assertTrue(s.contains("fun retryAfterMs("))
        assertTrue(s.contains("security_boundary"))
        assertTrue(s.contains("X-RateLimit-Scope"))
        assertTrue(s.contains("does not mean that quota"))
    }

    @Test fun `the send path consumes the quota verdict`() {
        val s = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(s.contains("QuotaStore.state.value.modelView("))
        assertTrue(s.contains("if (!quotaAdmission.admitted) continue"))
        assertTrue(s.contains("accountGuard.classify429("))
        assertTrue(s.contains("accountGuard.admissionLine(primaryQuota)"))
        assertTrue(s.contains("Family.SPEND_CAP"))
        assertTrue(s.contains("Action.FALLBACK_MODEL"))
    }
}
