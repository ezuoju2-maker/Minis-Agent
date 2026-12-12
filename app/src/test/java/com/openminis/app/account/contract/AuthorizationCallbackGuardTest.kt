package com.openminis.app.account.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthorizationCallbackGuardTest {

    @Test
    fun `startup property suite is clean`() {
        val r = AuthorizationCallbackGuard.evaluate()
        assertEquals(AuthorizationCallbackGuard.STARTUP_CASES, r.cases)
        assertTrue(r.accepted > 0)
        assertTrue(r.rejected > 0)
        assertEquals(0, r.labelMismatches)
        assertTrue(r.mutationRed.values.all { it })
        assertTrue("report: $r", r.clean)
    }

    @Test
    fun `full 1000 case suite keeps gold labels independent`() {
        val r = AuthorizationCallbackGuard.evaluate(
            cases = AuthorizationCallbackGuard.FULL_SUITE_CASES)
        assertEquals(1_000, r.cases)
        assertEquals(0, r.labelMismatches)
        assertTrue(r.clean)
    }

    @Test
    fun `S256 challenge matches the RFC 7636 formula`() {
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            AuthorizationCallbackGuard.challengeOf(verifier))
        assertFalse(AuthorizationCallbackGuard.challengeOf(verifier) == verifier)
    }

    @Test
    fun `plain PKCE is refused even when verifier matches`() {
        val verifier = "a".repeat(43)
        val req = AuthorizationCallbackGuard.Request(
            verifier, AuthorizationCallbackGuard.challengeOf(verifier),
            AuthorizationCallbackGuard.Method.S256,
            "state-1", "com.openminis.app:/oauth2callback",
            "https://issuer.example.com", 10_000L)
        val cb = AuthorizationCallbackGuard.Callback(
            "code", "state-1", "https://issuer.example.com",
            "com.openminis.app:/oauth2callback", atMs = 1L)
        assertEquals(AuthorizationCallbackGuard.Outcome.ACCEPTED,
            AuthorizationCallbackGuard.verify(req, cb).outcome)
        assertEquals(AuthorizationCallbackGuard.Reason.PLAIN_METHOD,
            AuthorizationCallbackGuard.verify(req, cb,
                mutation = AuthorizationCallbackGuard.Mutation.PLAIN_PKCE).reason)
    }

    @Test
    fun `RFC 9207 missing or wrong issuer is refused`() {
        val verifier = "b".repeat(50)
        val req = AuthorizationCallbackGuard.Request(
            verifier, AuthorizationCallbackGuard.challengeOf(verifier),
            AuthorizationCallbackGuard.Method.S256,
            "state-2", "com.openminis.app:/oauth2callback",
            "https://issuer.example.com", 10_000L)
        val good = AuthorizationCallbackGuard.Callback(
            "code", "state-2", "https://issuer.example.com",
            "com.openminis.app:/oauth2callback", atMs = 1L)
        assertEquals(AuthorizationCallbackGuard.Reason.MISSING_ISS,
            AuthorizationCallbackGuard.verify(req, good.copy(iss = null)).reason)
        assertEquals(AuthorizationCallbackGuard.Reason.ISS_MISMATCH,
            AuthorizationCallbackGuard.verify(req,
                good.copy(iss = "https://evil.example.com")).reason)
        // The mutation that skips iss must be killed by the suite.
        assertTrue(AuthorizationCallbackGuard.evaluate().mutationRed[
            AuthorizationCallbackGuard.Mutation.IGNORE_ISS] == true)
    }

    @Test
    fun `state is one time and exactly compared`() {
        val verifier = "c".repeat(60)
        val req = AuthorizationCallbackGuard.Request(
            verifier, AuthorizationCallbackGuard.challengeOf(verifier),
            AuthorizationCallbackGuard.Method.S256,
            "State-AbC", "com.openminis.app:/oauth2callback",
            "https://issuer.example.com", 10_000L)
        val cb = AuthorizationCallbackGuard.Callback(
            "code", "State-AbC", "https://issuer.example.com",
            "com.openminis.app:/oauth2callback", atMs = 1L)
        assertEquals(AuthorizationCallbackGuard.Reason.STATE_REUSED,
            AuthorizationCallbackGuard.verify(req, cb, usedStates = setOf("State-AbC")).reason)
        assertEquals(AuthorizationCallbackGuard.Reason.STATE_MISMATCH,
            AuthorizationCallbackGuard.verify(req, cb.copy(state = "state-abc")).reason)
        assertEquals(AuthorizationCallbackGuard.Reason.MISSING_STATE,
            AuthorizationCallbackGuard.verify(req, cb.copy(state = null)).reason)
    }

    @Test
    fun `RFC 8252 redirect match is exact but loopback port may vary`() {
        assertTrue(AuthorizationCallbackGuard.redirectMatches(
            "com.openminis.app:/oauth2callback", "com.openminis.app:/oauth2callback"))
        assertFalse(AuthorizationCallbackGuard.redirectMatches(
            "com.openminis.app:/oauth2callback", "com.openminis.app:/oauth2callback/extra"))
        assertTrue(AuthorizationCallbackGuard.redirectMatches(
            "http://127.0.0.1:41000/oauth2callback",
            "http://127.0.0.1:51234/oauth2callback"))
        assertFalse(AuthorizationCallbackGuard.redirectMatches(
            "http://127.0.0.1:41000/oauth2callback",
            "http://127.0.0.1:51234/other"))
        assertFalse(AuthorizationCallbackGuard.redirectMatches(
            "http://127.0.0.1:41000/oauth2callback", null))
    }

    @Test
    fun `expired denied and control-char callbacks are refused`() {
        val verifier = "d".repeat(64)
        val req = AuthorizationCallbackGuard.Request(
            verifier, AuthorizationCallbackGuard.challengeOf(verifier),
            AuthorizationCallbackGuard.Method.S256,
            "state-3", "com.openminis.app:/oauth2callback",
            "https://issuer.example.com", 10_000L)
        val cb = AuthorizationCallbackGuard.Callback(
            "code", "state-3", "https://issuer.example.com",
            "com.openminis.app:/oauth2callback", atMs = 1L)
        assertEquals(AuthorizationCallbackGuard.Reason.EXPIRED,
            AuthorizationCallbackGuard.verify(req, cb.copy(atMs = 10_001L)).reason)
        assertEquals(AuthorizationCallbackGuard.Reason.USER_DENIED,
            AuthorizationCallbackGuard.verify(req,
                cb.copy(code = null, error = "access_denied")).reason)
        assertEquals(AuthorizationCallbackGuard.Reason.CONTROL_CHAR,
            AuthorizationCallbackGuard.verify(req, cb.copy(code = "co\u0000de")).reason)
        assertEquals(AuthorizationCallbackGuard.Reason.MISSING_CODE,
            AuthorizationCallbackGuard.verify(req, cb.copy(code = null)).reason)
    }

    @Test
    fun `startup line reports quantified dual rates and four red mutations`() {
        val line = AuthorizationCallbackGuard.line()
        assertTrue(line.startsWith("{\"event\":\"authorization-callback-guard\""))
        assertTrue(line.contains("\"startup_probe_cases\":200"))
        assertTrue(line.contains("\"full_suite_cases\":1000"))
        assertTrue(line.contains("\"label_mismatches\":0"))
        assertTrue(line.contains("\"pkce_plain_red\":true"))
        assertTrue(line.contains("\"prefix_redirect_red\":true"))
        assertTrue(line.contains("\"ignore_iss_red\":true"))
        assertTrue(line.contains("\"unknown_as_success_red\":true"))
        assertTrue(line.contains("\"rfc9207_iss_bound\":true"))
        assertTrue(line.contains("\"rfc8252_loopback_host\":\"127.0.0.1\""))
        assertTrue(line.contains("jvm-gold-label-independent-of-verifier-no-real-account"))
        assertTrue(line.length < 1050)
    }
}
