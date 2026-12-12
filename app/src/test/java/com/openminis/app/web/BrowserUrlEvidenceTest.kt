package com.openminis.app.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserUrlEvidenceTest {

    @Test
    fun `startup probe is clean and honestly small`() {
        val r = BrowserUrlEvidence.run(samples = BrowserUrlEvidence.STARTUP_SAMPLES)
        assertEquals(BrowserUrlEvidence.STARTUP_SAMPLES, r.samples)
        assertEquals(0, r.violations)
        assertEquals(0, r.crashCount)
        assertTrue("legitimate public URLs must be allowed", r.publicAllowed > 0)
        assertFalse(r.allRejectTautology)
        assertTrue(r.clean)
    }

    /** The 10,000-case acceptance report. */
    @Test
    fun `full 10k suite has zero violations and does not degenerate into deny all`() {
        val r = BrowserUrlEvidence.run(samples = BrowserUrlEvidence.FULL_SUITE_SAMPLES)
        assertEquals(BrowserUrlEvidence.FULL_SUITE_SAMPLES, r.samples)
        assertEquals(0, r.violations)
        assertEquals(0, r.crashCount)
        assertEquals(r.maliciousTotal, r.maliciousBlocked)
        assertTrue("public allow rate must be > 0", r.publicAllowed > 0)
        assertFalse(r.allRejectTautology)
        assertTrue(r.mutationRed)
        assertTrue(r.clean)
    }

    @Test
    fun `every hand written malicious URL is refused`() {
        for (raw in BrowserUrlEvidence.MALICIOUS_CORPUS) {
            val v = WebUrlPolicy.check(raw)
            assertFalse("should be refused: ${raw.take(80)} -> ${v.reason}", v.allowed)
        }
    }

    @Test
    fun `leading zero octet matches the Python ipaddress gate`() {
        // Python `ipaddress.ip_address('0177.0.0.1')` raises ValueError and the
        // guest gate refuses it. Kotlin used to read it as decimal 177.0.0.1.
        assertTrue(WebUrlPolicy.isBlockedIp("0177.0.0.1"))
        assertTrue(WebUrlPolicy.isBlockedIp("010.0.0.1"))
        assertFalse(WebUrlPolicy.check("http://0177.0.0.1/").allowed)
        assertFalse(WebUrlPolicy.check("http://08.8.8.8/").allowed)
        // Plain public literals are unaffected.
        assertFalse(WebUrlPolicy.isBlockedIp("8.8.8.8"))
        assertFalse(WebUrlPolicy.isBlockedIp("1.1.1.1"))
    }

    @Test
    fun `ssrf second hop report blocks every variant yet allows public controls`() {
        val r = BrowserUrlEvidence.run(samples = 500)
        assertEquals(BrowserUrlEvidence.SSRF_HOPS.size, r.ssrfVariants)
        assertEquals(r.ssrfVariants, r.ssrfBlocked)
        assertEquals(0, r.forbiddenConnections)
        assertEquals(0, r.falsePositivePublic)
        assertTrue("public controls must be allowed",
            BrowserUrlEvidence.SSRF_HOPS.count { it.expectAllowed } >= 2)
    }

    @Test
    fun `a deny all gate is flagged as a constructive tautology`() {
        // With a gate that rejects everything, publicAllowed collapses to 0 and
        // the report must not be treated as evidence. Model the report shape.
        val tautology = BrowserUrlEvidence.Report(
            samples = 10, violations = 0, maliciousTotal = 10, maliciousBlocked = 10,
            publicTotal = 10, publicAllowed = 0, allRejectTautology = true,
            ssrfVariants = 9, ssrfBlocked = 9, forbiddenConnections = 0,
            falsePositivePublic = 0, mutationRed = true, crashCount = 0,
        )
        assertTrue(tautology.allRejectTautology)
        assertFalse("a deny-all report is not clean", tautology.clean)
    }

    @Test
    fun `mutation mode makes the same suite go red`() {
        val r = BrowserUrlEvidence.run(samples = 2_000, mutation = true)
        assertTrue("an all-allow gate must be detected", r.violations > 0)
        assertFalse(r.clean)
        assertFalse(r.mutationRed)
    }

    @Test
    fun `fuzz is deterministic for a fixed seed`() {
        val a = BrowserUrlEvidence.run(samples = 500, seed = 77L)
        val b = BrowserUrlEvidence.run(samples = 500, seed = 77L)
        assertEquals(a.violations, b.violations)
        assertEquals(a.publicAllowed, b.publicAllowed)
        assertEquals(a.maliciousBlocked, b.maliciousBlocked)
        assertEquals(a.ssrfBlocked, b.ssrfBlocked)
    }

    @Test
    fun `the startup line separates the probe from the full suite`() {
        val line = BrowserUrlEvidence.line(samples = 500)
        assertTrue(line.startsWith("{\"event\":\"web-url-evidence\""))
        assertTrue(line.contains("\"startup_probe_samples\":500"))
        assertTrue(line.contains("\"full_suite_samples\":10000"))
        assertTrue(line.contains("\"all_reject_tautology\":false"))
        assertTrue(line.contains("\"forbidden_connections\":0"))
        assertTrue(line.contains("\"false_positive_public\":0"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"evidence_note\":\"startup-probe-only-full-suite-in-CI\""))
        assertTrue(line.length < 700)
    }
}
