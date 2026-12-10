package com.openminis.app.security.tools

import com.openminis.app.ProductionSources
import com.openminis.app.security.tools.SecurityToolEngine.Grade
import com.openminis.app.security.tools.SecurityToolEngine.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityToolEngineTest {

    private val E = SecurityToolEngine

    // ---- constants ----------------------------------------------------------

    @Test fun `engine matrix`() {
        assertEquals(10, E.IOC_FAMILIES)
        assertEquals(7, E.HEADER_CHECKS)
        assertEquals(6, E.CSP_CHECKS)
        assertEquals(5, E.SECRET_FAMILIES)
        assertEquals(6, E.TLS_GRADES)
        assertEquals(6, E.HASH_TYPES)
        assertEquals(200_000, E.MAX_INPUT_CHARS)
        assertEquals(200, E.MAX_IOC_RESULTS)
    }

    @Test fun `ten IOC and five secret rule families compile`() {
        assertEquals(10, E.iocRules().size)
        assertEquals(5, E.secretRules().size)
        for ((_, r) in E.iocRules() + E.secretRules()) r.toPattern()
    }

    @Test fun `four verdicts and five grades`() {
        assertEquals(4, Verdict.values().size)
        assertEquals(5, Grade.values().size)
    }

    // ---- CVSS v3.1 ----------------------------------------------------------

    @Test fun `cvss31 critical vector is 9p8`() {
        val r = E.cvss31("CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H")
        assertEquals(98, r.score)
        assertTrue(r.families.contains("critical"))
        assertTrue(r.families.contains("scope_unchanged"))
        assertEquals("cvss-v3.1-base-9.8", r.detail)
    }

    @Test fun `cvss31 none vector is zero`() {
        val r = E.cvss31("CVSS:3.1/AV:P/AC:H/PR:H/UI:R/S:U/C:N/I:N/A:N")
        assertEquals(0, r.score)
        assertTrue(r.families.contains("none"))
    }

    @Test fun `cvss31 scope changed has a different band`() {
        val r = E.cvss31("CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:C/C:H/I:H/A:H")
        assertTrue(r.score > 0)
        assertTrue(r.families.contains("scope_changed"))
    }

    @Test fun `cvss31 incomplete vector is suspicious`() {
        assertEquals(Verdict.SUSPICIOUS, E.cvss31("CVSS:3.1/AV:N").verdict)
    }

    // ---- entropy ------------------------------------------------------------

    @Test fun `password entropy is real`() {
        val r = E.passwordEntropy("CorrectHorseBatteryStaple9!")
        assertEquals(176, r.score)
        assertTrue(r.families.contains("strong"))
    }

    @Test fun `common password is critical and zero bits`() {
        val r = E.passwordEntropy("password")
        assertEquals(Verdict.CRITICAL, r.verdict)
        assertEquals(0, r.score)
        assertTrue(r.families.contains("common_password"))
    }

    @Test fun `short weak password is flagged`() {
        val r = E.passwordEntropy("abc123")
        // "abc123" is in the common-password list: that exact-match signal is
        // stronger than the length / entropy heuristics.
        assertTrue(r.families.contains("common_password"))
        assertEquals(Verdict.CRITICAL, r.verdict)
    }

    // ---- IOC ----------------------------------------------------------------

    @Test fun `ioc extract finds five families in the sample`() {
        val s = ("Host 192.168.1.10 resolves to evil.example.com and "
            + "https://bad.example.org/pay ; CVE-2024-12345 ; admin@example.com")
        val r = E.iocExtract(s)
        assertEquals(5, r.families.size)
        assertTrue(r.families.contains("ipv4"))
        assertTrue(r.families.contains("domain"))
        assertTrue(r.families.contains("url"))
        assertTrue(r.families.contains("cve"))
        assertTrue(r.families.contains("email"))
    }

    @Test fun `ioc extract caps at 200 per family`() {
        val s = (1..300).joinToString(" ") { "10.0.0.$it" }
        val r = E.iocExtract(s)
        assertEquals(1, r.families.size)
        assertEquals(200, r.score)
    }

    @Test fun `oversize input is bounded`() {
        val r = E.iocExtract("x".repeat(E.MAX_INPUT_CHARS + 1))
        assertEquals(Verdict.SUSPICIOUS, r.verdict)
        assertTrue(r.families.contains("input_exceeds_window"))
    }

    // ---- headers / CSP ------------------------------------------------------

    @Test fun `all seven headers present is grade A`() {
        val h = E.headerChecks().associateWith { "1" }
        val r = E.securityHeaders(h)
        assertEquals(7, r.score)
        assertTrue(r.families.contains("grade_a"))
    }

    @Test fun `five headers is grade B`() {
        val h = E.headerChecks().take(5).associateWith { "1" }
        assertEquals(5, E.securityHeaders(h).score)
        assertTrue(E.securityHeaders(h).families.contains("grade_b"))
    }

    @Test fun `no headers is grade F`() {
        val r = E.securityHeaders(emptyMap())
        assertEquals(0, r.score)
        assertTrue(r.families.contains("grade_f"))
    }

    @Test fun `missing headers are named`() {
        val r = E.securityHeaders(emptyMap())
        assertTrue(r.families.contains("missing_strict-transport-security"))
        assertTrue(r.families.contains("missing_content-security-policy"))
    }

    @Test fun `csp flags unsafe-inline and wildcard`() {
        val r = E.cspAnalyse("default-src 'self' 'unsafe-inline'; script-src *")
        assertEquals(Verdict.SUSPICIOUS, r.verdict)
        assertTrue(r.families.contains("unsafe_inline"))
        assertTrue(r.families.contains("wildcard_source"))
    }

    @Test fun `clean csp is info`() {
        val r = E.cspAnalyse("default-src 'self'; object-src 'none'; base-uri 'self'")
        assertEquals(Verdict.INFO, r.verdict)
        assertTrue(r.families.isEmpty())
    }

    // ---- JWT ----------------------------------------------------------------

    @Test fun `jwt alg none is critical`() {
        val t = "eyJhbGciOiJub25lIn0.eyJzdWIiOiIxIn0."
        val r = E.jwtInspect(t)
        assertEquals(Verdict.CRITICAL, r.verdict)
        assertTrue(r.families.contains("alg_none"))
        assertTrue(r.families.contains("empty_signature"))
    }

    @Test fun `malformed jwt is suspicious`() {
        assertEquals(Verdict.SUSPICIOUS, E.jwtInspect("not-a-jwt").verdict)
    }

    @Test fun `expired jwt is critical`() {
        val payload = "eyJleHAiOjEwMDAwMDAwMDB9" // exp=1000000000
        val r = E.jwtInspect("eyJhbGciOiJSUzI1NiJ9.$payload.sig", 2_000_000_000L)
        assertTrue(r.families.contains("expired"))
        assertEquals(Verdict.CRITICAL, r.verdict)
    }

    // ---- secrets / redaction -------------------------------------------------

    @Test fun `secret scan finds api key`() {
        val r = E.secretScan("api_key=sk-ant-abcdefghijklmnop0123456789")
        assertEquals(Verdict.CRITICAL, r.verdict)
        assertTrue(r.families.isNotEmpty())
    }

    @Test fun `secret scan clean text stays clean`() {
        assertEquals(Verdict.CLEAN, E.secretScan("ordinary meeting notes").verdict)
    }

    @Test fun `redact replaces but never returns the value`() {
        val s = "token=ghp_abcdefghijklmnopqrstuvwxyz0123456789"
        val r = E.redact(s)
        assertFalse(r.contains("ghp_"))
        assertTrue(r.contains("redacted"))
    }

    // ---- hashes / TLS / cert -------------------------------------------------

    @Test fun `hash identification`() {
        assertEquals("sha256", E.hashIdentify("a".repeat(64)).families.single())
        assertEquals("md5_or_ntlm", E.hashIdentify("a".repeat(32)).families.single())
        assertEquals("sha1", E.hashIdentify("a".repeat(40)).families.single())
        assertEquals("sha512", E.hashIdentify("a".repeat(128)).families.single())
        assertEquals("unknown", E.hashIdentify("hello").families.single())
    }

    @Test fun `rc4 cipher is grade F`() {
        val r = E.tlsCipherGrade("TLS_RSA_WITH_RC4_128_MD5")
        assertEquals(Verdict.CRITICAL, r.verdict)
        assertTrue(r.families.contains("grade_f"))
    }

    @Test fun `chacha20 cipher is grade A`() {
        assertTrue(E.tlsCipherGrade("TLS_CHACHA20_POLY1305_SHA256")
            .families.contains("grade_a"))
    }

    @Test fun `expired weak cert is critical`() {
        val r = E.certificateAudit(100L, 200L, "SHA1withRSA", 1024, false, false)
        assertEquals(Verdict.CRITICAL, r.verdict)
        assertTrue(r.families.contains("expired"))
        assertTrue(r.families.contains("weak_signature"))
        assertTrue(r.families.contains("weak_key"))
        assertTrue(r.families.contains("no_backup_pin"))
    }

    // ---- structure parsers ---------------------------------------------------

    @Test fun `cve parse`() {
        assertEquals(Verdict.INFO, E.cveParse("CVE-2024-12345").verdict)
        assertEquals(Verdict.SUSPICIOUS, E.cveParse("nope").verdict)
    }

    @Test fun `cpe 2p3 parse`() {
        val r = E.cpeParse("cpe:2.3:a:vendor:product:1.0:*:*:*:*:*:*:*")
        assertEquals(Verdict.INFO, r.verdict)
        assertTrue(r.families.contains("cpe23"))
    }

    @Test fun `stix parse`() {
        assertEquals(Verdict.INFO, E.stixParse("indicator").verdict)
        assertEquals(Verdict.SUSPICIOUS, E.stixParse("nonsense").verdict)
    }

    // ---- phishing / ports / rules -------------------------------------------

    @Test fun `phishing score rises with risk markers`() {
        val low = E.phishingScore("https://example.com/page")
        val high = E.phishingScore("http://user@192.168.1.1/login/verify/secure/account/update")
        assertTrue(high.score > low.score)
        assertTrue(high.families.contains("ip_literal_host"))
    }

    @Test fun `twenty one common ports mapped`() {
        assertEquals(22, E.commonPortCount())
        assertTrue(E.portServiceMap(443).families.contains("https"))
        assertTrue(E.portServiceMap(9999).families.contains("unassigned"))
    }

    @Test fun `sigma conjunction and yara literal`() {
        val s = E.sigmaLikeMatch(listOf("powershell", "encodedcommand"),
            "powershell.exe -EncodedCommand AAA")
        assertEquals(2, s.score)
        assertEquals(Verdict.SUSPICIOUS, s.verdict)
        val y = E.yaraLikeMatch(listOf("MZ", "This program"), "MZ...This program")
        assertEquals(2, y.score)
    }

    @Test fun `sbom match`() {
        val r = E.sbomMatch(listOf("openssl", "zlib"),
            listOf("CVE-2024-1 openssl", "CVE-2024-2 zlib"))
        assertEquals(2, r.score)
        assertEquals(Verdict.CRITICAL, r.verdict)
    }

    // ---- mobile / compliance / forensics ------------------------------------

    @Test fun `permission audit flags dangerous`() {
        val r = E.permissionAudit(listOf("INTERNET", "READ_SMS", "CAMERA"))
        assertEquals(2, r.score)
        assertEquals(Verdict.SUSPICIOUS, r.verdict)
    }

    @Test fun `deeplink audit flags missing autoVerify`() {
        val r = E.deepLinkAudit(listOf("https", "minis"), true, false)
        assertTrue(r.families.contains("exported_without_autoverify"))
    }

    @Test fun `compliance map covers eight frameworks`() {
        assertEquals(8, E.frameworkCount())
        assertEquals(2, E.complianceMap(listOf("OWASP_MASVS", "GDPR")).score)
    }

    @Test fun `timeline audit detects disorder`() {
        val r = E.timelineAudit(listOf(30L, 10L, 20L))
        assertTrue(r.families.contains("out_of_order"))
    }

    @Test fun `transport audit flags cleartext`() {
        val r = E.transportAudit(true, false, true, false)
        assertEquals(Verdict.CRITICAL, r.verdict)
        assertTrue(r.families.contains("cleartext_permitted"))
        assertTrue(r.families.contains("no_certificate_pinning"))
    }

    @Test fun `codec identify`() {
        val r = E.codecIdentify("deadbeef")
        assertTrue(r.families.contains("hex"))
    }

    // ---- NDJSON --------------------------------------------------------------

    @Test fun `result line is parseable NDJSON`() {
        val j = org.json.JSONObject(E.cvss31(
            "CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H").line)
        assertEquals("security-engine", j.getString("event"))
        assertEquals("board24-1", j.getString("policy_version"))
        assertEquals("cvss31", j.getString("tool"))
        assertEquals(98, j.getInt("score"))
        assertFalse(j.getBoolean("value_logged"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `no line carries the input value`() {
        val secret = "sk-ant-abcdefghijklmnop0123456789"
        for (r in listOf(E.secretScan(secret), E.iocExtract(secret),
            E.jwtInspect(secret), E.passwordEntropy(secret))) {
            assertFalse(r.line.contains(secret))
            assertFalse(r.line.contains("\n"))
        }
    }

    @Test fun `audit pins the matrix`() {
        val j = org.json.JSONObject(E.audit())
        assertEquals(10, j.getInt("ioc_families"))
        assertEquals(7, j.getInt("header_checks"))
        assertEquals(6, j.getInt("csp_checks"))
        assertEquals(5, j.getInt("secret_families"))
        assertEquals(22, j.getInt("common_ports"))
        assertEquals(8, j.getInt("frameworks"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `engine is pure JVM`() {
        val s = ProductionSources.read("security/tools/SecurityToolEngine.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("fun cvss31("))
        assertTrue(s.contains("board24-1"))
    }
}
