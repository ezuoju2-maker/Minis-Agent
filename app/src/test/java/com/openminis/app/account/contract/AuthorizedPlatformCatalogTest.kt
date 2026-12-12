package com.openminis.app.account.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthorizedPlatformCatalogTest {

    @Test
    fun `exactly one new A grade ready candidate`() {
        val ready = AuthorizedPlatformCatalog.FACTS.filter {
            it.suitability == AuthorizedPlatformCatalog.Suitability.READY_CANDIDATE &&
                it.id !in setOf("workbuddy", "qoder", "minimax_code")
        }
        assertEquals(1, ready.size)
        assertEquals("openrouter", ready.single().id)
        assertEquals(AuthorizedPlatformCatalog.Grade.A, ready.single().grade)
        assertTrue(ready.single().noComputerRequired)
        assertTrue(ready.single().credentialCallsInference)
    }

    @Test
    fun `the OpenRouter fact carries the official PKCE details`() {
        val f = AuthorizedPlatformCatalog.FACTS.first { it.id == "openrouter" }
        assertTrue(f.callbackForm.contains("headless"))
        // authPath describes the grant shape; the first-party URL lives in
        // its own constant so a string echo cannot pass the assertion.
        assertTrue(f.authPath.contains("PKCE S256"))
        assertEquals("https://openrouter.ai/auth",
            AuthorizedPlatformCatalog.OPENROUTER_AUTH_PATH)
        assertTrue(f.reason.contains("/api/v1/auth/keys"))
        assertEquals(600L, AuthorizedPlatformCatalog.OPENROUTER_CODE_TTL_SECONDS)
        assertEquals("/api/v1/chat/completions",
            AuthorizedPlatformCatalog.OPENROUTER_INFERENCE_PATH)
        assertEquals("sk-or-v1-", AuthorizedPlatformCatalog.OPENROUTER_KEY_PREFIX)
    }

    @Test
    fun `five named platforms are explicitly not suitable`() {
        val not = AuthorizedPlatformCatalog.FACTS.filter {
            it.suitability == AuthorizedPlatformCatalog.Suitability.NOT_SUITABLE }
        assertEquals(5, not.size)
        assertTrue(not.any { it.id == "github_copilot" && !it.noComputerRequired })
        assertTrue(not.any { it.id == "claude_code" && !it.credentialCallsInference })
        assertTrue(not.any { it.id == "cloudflare_wrangler" })
    }

    @Test
    fun `twelve console only vendors stay unverified and are never promoted`() {
        assertEquals(12, AuthorizedPlatformCatalog.UNVERIFIED_CONSOLE_ONLY.size)
        assertTrue(AuthorizedPlatformCatalog.UNVERIFIED_CONSOLE_ONLY.contains("deepseek"))
        assertFalse(AuthorizedPlatformCatalog.FACTS.any {
            it.suitability == AuthorizedPlatformCatalog.Suitability.READY_CANDIDATE &&
                it.grade == AuthorizedPlatformCatalog.Grade.C })
    }

    @Test
    fun `unsuitable integrations have reasons and no stub interfaces`() {
        assertEquals(8, AuthorizedPlatformCatalog.UNSUITABLE_INTEGRATIONS.size)
        assertEquals(6, AuthorizedPlatformCatalog.NOT_SUITABLE_REASONS.size)
        assertTrue(AuthorizedPlatformCatalog.UNSUITABLE_INTEGRATIONS.contains(
            "device_flow_only_requires_secondary_device") == false)
        assertTrue(AuthorizedPlatformCatalog.NOT_SUITABLE_REASONS.contains(
            "device_flow_only_requires_secondary_device"))
    }

    @Test
    fun `invariants catch a C grade marked ready and a ready row without all criteria`() {
        val bad = AuthorizedPlatformCatalog.FACTS.first { it.id == "openrouter" }.copy(
            grade = AuthorizedPlatformCatalog.Grade.C)
        assertTrue(AuthorizedPlatformCatalog.invariants(
            AuthorizedPlatformCatalog.FACTS - AuthorizedPlatformCatalog.FACTS.first { it.id == "openrouter" } + bad)
            .any { it.startsWith("C_GRADE_MARKED_READY") })
        val broken = AuthorizedPlatformCatalog.FACTS.first { it.id == "openrouter" }.copy(
            credentialCallsInference = false)
        assertTrue(AuthorizedPlatformCatalog.invariants(
            AuthorizedPlatformCatalog.FACTS - AuthorizedPlatformCatalog.FACTS.first { it.id == "openrouter" } + broken)
            .any { it.startsWith("READY_WITHOUT_THREE_CRITERIA") })
        assertTrue(AuthorizedPlatformCatalog.invariants().isEmpty())
    }

    @Test
    fun `startup line reports no real account replay`() {
        val line = AuthorizedPlatformCatalog.line()
        assertTrue(line.startsWith("{\"event\":\"authorized-platform-catalog\""))
        assertTrue(line.contains("\"facts\":9"))
        assertTrue(line.contains("\"new_ready_candidates\":1"))
        assertTrue(line.contains("\"new_ready_candidate_id\":\"openrouter\""))
        assertTrue(line.contains("\"not_suitable\":5"))
        assertTrue(line.contains("\"unverified_console_only\":12"))
        assertTrue(line.contains("\"pkce_code_challenge_method\":\"S256\""))
        assertTrue(line.contains("\"headless_code_ttl_seconds\":600"))
        assertTrue(line.contains("\"invariant_violations\":0"))
        assertTrue(line.contains("\"real_account_replay\":false"))
        assertTrue(line.contains("a-level-first-party-docs-only-c-grade-is-unverified-no-stub-interfaces"))
        assertTrue(line.length < 1050)
    }
}
