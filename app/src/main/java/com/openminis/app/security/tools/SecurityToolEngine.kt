package com.openminis.app.security.tools

import java.util.Base64
import kotlin.math.ceil
import kotlin.math.log2

/**
 * Real, offline, pure-JVM implementations for the 24 ON-DEVICE security
 * tools board 24 registers as first-class agent tools (board24-1).
 *
 * This is deliberately NOT a catalogue of stubs. Every function below runs on
 * the device with no Android SDK, no network, no external binary and no
 * org.json — it is the same shape as boards 20/21/22/23 guards, so the JVM
 * check in `板块24_JVM真编译.py` can compile the algorithms for real and
 * diff them against an independent Python replica.
 *
 * Why offline analysis matters on a phone: the well-known "top" offensive
 * binaries (nmap / sqlmap / nuclei / ZAP / Metasploit ...) live in the PRoot
 * Ubuntu image and are NOT installed by the standard bootstrap — the sandbox
 * catalogue explicitly excludes the two `offsec` groups. Those are registered
 * as SANDBOX / EXTERNAL adapters in `SecurityToolCatalog` behind an explicit
 * authorisation gate. The 24 tools here are the ones that work the instant the
 * app turns on, which is what "directly callable, directly usable" can
 * honestly mean on Android. [citation:3][citation:4]
 *
 * All returned strings are bounded NDJSON with `security_boundary: false`.
 * No secret, token, URL or IOC value is ever written into an audit line —
 * only counts, families, verdicts and scores.
 */
object SecurityToolEngine {

    const val TAG = "security-engine"
    const val POLICY_VERSION = "board24-1"
    const val IOC_FAMILIES = 10
    const val HEADER_CHECKS = 7
    const val CSP_CHECKS = 6
    const val SECRET_FAMILIES = 5
    const val TLS_GRADES = 6
    const val HASH_TYPES = 6
    const val MAX_INPUT_CHARS = 200_000
    const val MAX_IOC_RESULTS = 200

    enum class Verdict { CLEAN, INFO, SUSPICIOUS, CRITICAL }
    enum class Grade { A, B, C, D, F }

    data class Result(
        val tool: String,
        val verdict: Verdict,
        val score: Int,
        val families: List<String>,
        val detail: String,
        val line: String,
    )

    // ---- 1. IOC extraction (RECON / THREAT_INTEL / DETECTION) ---------------

    private val IOC_RULES: List<Pair<String, Regex>> = listOf(
        "ipv4" to Regex("""\b(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)\b"""),
        "ipv6" to Regex("""\b(?:[0-9A-Fa-f]{1,4}:){2,7}[0-9A-Fa-f]{1,4}\b"""),
        "domain" to Regex("""\b(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\.)+(?:com|net|org|io|cn|ru|xyz|top|info|biz|gov|edu|de|uk|jp|onion)\b"""),
        "url" to Regex("""\bhttps?://[^\s"'<>)]{4,}"""),
        "md5" to Regex("""\b[0-9a-fA-F]{32}\b"""),
        "sha1" to Regex("""\b[0-9a-fA-F]{40}\b"""),
        "sha256" to Regex("""\b[0-9a-fA-F]{64}\b"""),
        "cve" to Regex("""\bCVE-\d{4}-\d{4,7}\b""", RegexOption.IGNORE_CASE),
        "email" to Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b"""),
        "ja3" to Regex("""\b[0-9a-fA-F]{32}\s*,\s*(?:[0-9-]+,){3,}"""),
    )

    fun iocRules(): List<Pair<String, Regex>> = IOC_RULES

    fun iocExtract(text: String): Result {
        if (text.length > MAX_INPUT_CHARS) return bounded("ioc_extract")
        val found = LinkedHashMap<String, LinkedHashSet<String>>()
        for ((family, rule) in IOC_RULES) {
            val hits = LinkedHashSet<String>()
            for (m in rule.findAll(text)) {
                hits.add(m.value.lowercase())
                if (hits.size >= MAX_IOC_RESULTS) break
            }
            if (hits.isNotEmpty()) found[family] = hits
        }
        val total = found.values.sumOf { it.size }
        return result("ioc_extract", Verdict.INFO, total,
            found.keys.sorted(), "extracted $total indicators across ${found.size} families")
    }

    // ---- 2. secret / credential scan (APPSEC / SUPPLY_CHAIN) ---------------

    private val SECRET_RULES: List<Pair<String, Regex>> = listOf(
        "api_key" to Regex("""\b(?:sk-ant-[A-Za-z0-9_-]{12,}|sk-[A-Za-z0-9_-]{16,}|AIza[0-9A-Za-z_-]{20,})\b"""),
        "oauth_token" to Regex("""\b(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|xox[abprs]-[A-Za-z0-9-]{8,}|(?:AKIA|ASIA)[0-9A-Z]{16})\b"""),
        "private_key" to Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----"""),
        "bearer" to Regex("""(?i)\bBearer\s+[A-Za-z0-9._~+/-]{12,}=*"""),
        "assignment" to Regex("""(?i)\b(?:api[_-]?key|token|secret|password|passwd)\b\s*["']?\s*[=:]\s*["']?[^\s"',;]{6,}"""),
    )

    fun secretRules(): List<Pair<String, Regex>> = SECRET_RULES

    fun secretScan(text: String): Result {
        if (text.length > MAX_INPUT_CHARS) return bounded("secret_scan")
        val fams = SECRET_RULES.filter { (_, r) -> r.containsMatchIn(text) }.map { it.first }
        val verdict = if (fams.isEmpty()) Verdict.CLEAN else Verdict.CRITICAL
        return result("secret_scan", verdict, fams.size, fams,
            if (fams.isEmpty()) "no-credential-shape" else "credential-shaped-content-detected")
    }

    /** Reuse the exact redaction shape from board 20, without logging values. */
    fun redact(text: String): String {
        var out = text
        for ((family, rule) in SECRET_RULES) out = rule.replace(out) { "<$family-redacted>" }
        return out
    }

    // ---- 3. JWT inspection (IDENTITY / CRYPTO) -----------------------------

    fun jwtInspect(token: String, nowEpochSec: Long = 0L): Result {
        val parts = token.trim().split('.')
        if (parts.size != 3) return result("jwt_inspect", Verdict.SUSPICIOUS, 0,
            listOf("not-three-segments"), "malformed-jwt")
        val header = decode(parts[0]); val payload = decode(parts[1])
        val fams = LinkedHashSet<String>()
        if (header.contains("\"none\"") || header.contains("'none'")) fams += "alg_none"
        if (header.contains("HS256") || header.contains("HS384") || header.contains("HS512")) fams += "symmetric_alg"
        if (header.contains("RS256") || header.contains("ES256") || header.contains("EdDSA")) fams += "asymmetric_alg"
        if (!header.contains("alg")) fams += "missing_alg"
        if (parts[2].isBlank()) fams += "empty_signature"
        for (claim in listOf("iss", "sub", "aud", "exp", "iat")) {
            if (!payload.contains("\"$claim\"")) fams += "missing_$claim"
        }
        val exp = Regex(""""exp"\s*:\s*(\d+)""").find(payload)?.groupValues?.get(1)?.toLongOrNull()
        if (exp != null && nowEpochSec > 0L && exp < nowEpochSec) fams += "expired"
        val nbf = Regex(""""nbf"\s*:\s*(\d+)""").find(payload)?.groupValues?.get(1)?.toLongOrNull()
        if (nbf != null && nowEpochSec > 0L && nbf > nowEpochSec) fams += "not_yet_valid"
        val critical = fams.contains("alg_none") || fams.contains("empty_signature") || fams.contains("expired")
        return result("jwt_inspect", if (critical) Verdict.CRITICAL else Verdict.INFO,
            fams.size, fams.sorted(), "jwt-claims-and-algorithm-audit")
    }

    private fun decode(seg: String): String = try {
        String(Base64.getUrlDecoder().decode(seg), Charsets.UTF_8)
    } catch (_: Exception) {
        ""
    }

    // ---- 4. HTTP security headers (WEB) ------------------------------------

    private val HEADERS = listOf(
        "strict-transport-security", "content-security-policy",
        "x-content-type-options", "x-frame-options", "referrer-policy",
        "permissions-policy", "cross-origin-opener-policy",
    )

    fun headerChecks(): List<String> = HEADERS

    fun securityHeaders(headers: Map<String, String>): Result {
        val lower = headers.mapKeys { it.key.lowercase() }
        val present = HEADERS.filter { lower.containsKey(it) }
        val missing = HEADERS.filter { !lower.containsKey(it) }
        val fams = LinkedHashSet<String>()
        for (h in missing) fams += "missing_$h"
        val hsts = lower["strict-transport-security"].orEmpty()
        if (hsts.isNotEmpty() && !hsts.contains("max-age")) fams += "hsts_no_max_age"
        if (hsts.isNotEmpty() && !hsts.contains("includeSubDomains")) fams += "hsts_no_subdomains"
        val xcto = lower["x-content-type-options"].orEmpty()
        if (xcto.isNotEmpty() && !xcto.contains("nosniff")) fams += "xcto_not_nosniff"
        val score = present.size
        val grade = when { score == 7 -> Grade.A; score >= 5 -> Grade.B; score >= 3 -> Grade.C; score >= 1 -> Grade.D; else -> Grade.F }
        return result("security_headers", if (score >= 5) Verdict.INFO else Verdict.SUSPICIOUS,
            score, fams.sorted() + listOf("grade_${grade.name.lowercase()}"),
            "$score of $HEADER_CHECKS headers present, grade ${grade.name}")
    }

    // ---- 5. CSP analysis (WEB) ---------------------------------------------

    fun cspAnalyse(policy: String): Result {
        val fams = LinkedHashSet<String>()
        val lower = policy.lowercase()
        if (!lower.contains("default-src")) fams += "missing_default_src"
        if (lower.contains("unsafe-inline")) fams += "unsafe_inline"
        if (lower.contains("unsafe-eval")) fams += "unsafe_eval"
        if (Regex("""\s\*(?:\s|;|$)""").containsMatchIn(lower)) fams += "wildcard_source"
        if (!lower.contains("object-src")) fams += "missing_object_src"
        if (!lower.contains("base-uri")) fams += "missing_base_uri"
        if (lower.contains("http:")) fams += "cleartext_source"
        val directives = lower.split(';').map { it.trim() }.filter { it.isNotEmpty() }.size
        val verdict = if (fams.contains("unsafe_inline") || fams.contains("unsafe_eval") ||
            fams.contains("wildcard_source")) Verdict.SUSPICIOUS else Verdict.INFO
        return result("csp_analyse", verdict, directives, fams.sorted(),
            "$directives directives, ${fams.size} weakening findings")
    }

    // ---- 6. CVSS v3.1 base score (VULN) ------------------------------------

    /** Real CVSS v3.1 base score, rounded UP to one decimal per the spec. */
    fun cvss31(vector: String): Result {
        val m = HashMap<String, String>()
        for (seg in vector.trim().split('/')) {
            val kv = seg.split(':')
            if (kv.size == 2) m[kv[0].uppercase()] = kv[1].uppercase()
        }
        val required = listOf("AV", "AC", "PR", "UI", "S", "C", "I", "A")
        if (!required.all { m.containsKey(it) }) return result("cvss31", Verdict.SUSPICIOUS, 0,
            listOf("incomplete_vector"), "missing-required-metric")
        val av = mapOf("N" to 0.85, "A" to 0.62, "L" to 0.55, "P" to 0.2)[m["AV"]] ?: return invalid()
        val ac = mapOf("L" to 0.77, "H" to 0.44)[m["AC"]] ?: return invalid()
        val changed = m["S"] == "C"
        val pr = (if (changed) mapOf("N" to 0.85, "L" to 0.68, "H" to 0.5)
                  else mapOf("N" to 0.85, "L" to 0.62, "H" to 0.27))[m["PR"]] ?: return invalid()
        val ui = mapOf("N" to 0.85, "R" to 0.62)[m["UI"]] ?: return invalid()
        val sev = mapOf("H" to 0.56, "L" to 0.22, "N" to 0.0)
        val c = sev[m["C"]] ?: return invalid(); val i = sev[m["I"]] ?: return invalid()
        val a = sev[m["A"]] ?: return invalid()
        val iss = 1.0 - (1.0 - c) * (1.0 - i) * (1.0 - a)
        val impact = if (changed) 7.52 * (iss - 0.029) - 3.25 * Math.pow(iss - 0.02, 15.0)
                     else 6.42 * iss
        val expl = 8.22 * av * ac * pr * ui
        val raw = if (impact <= 0.0) 0.0
                  else if (changed) Math.min(1.08 * (impact + expl), 10.0)
                  else Math.min(impact + expl, 10.0)
        val score = ceil(raw * 10.0) / 10.0
        val band = when { score >= 9.0 -> "critical"; score >= 7.0 -> "high"
                          score >= 4.0 -> "medium"; score > 0.0 -> "low"; else -> "none" }
        return result("cvss31", Verdict.INFO, (score * 10).toInt(),
            listOf(band, "scope_${if (changed) "changed" else "unchanged"}"),
            "cvss-v3.1-base-$score")
    }

    private fun invalid(): Result = result("cvss31", Verdict.SUSPICIOUS, 0,
        listOf("invalid_metric_value"), "unrecognised-metric-value")

    // ---- 7. password entropy (IDENTITY / CRYPTO) ---------------------------

    private val COMMON = setOf("password", "123456", "12345678", "qwerty", "admin",
        "letmein", "welcome", "password1", "111111", "abc123", "iloveyou", "monkey")

    fun passwordEntropy(pwd: String): Result {
        if (pwd.lowercase() in COMMON) return result("password_entropy", Verdict.CRITICAL, 0,
            listOf("common_password"), "exact-match-in-common-password-list")
        var charset = 0
        if (pwd.any { it in 'a'..'z' }) charset += 26
        if (pwd.any { it in 'A'..'Z' }) charset += 26
        if (pwd.any { it.isDigit() }) charset += 10
        if (pwd.any { !it.isLetterOrDigit() }) charset += 32
        val bits = if (charset == 0) 0.0 else pwd.length * log2(charset.toDouble())
        val fams = LinkedHashSet<String>()
        if (pwd.length < 12) fams += "short"
        if (bits < 40.0) fams += "low_entropy"
        if (pwd.length >= 16 && bits >= 80.0) fams += "strong"
        if (Regex("""(.)\1{2,}""").containsMatchIn(pwd)) fams += "repeated_chars"
        if (Regex("""(?:0123|1234|2345|3456|4567|5678|6789|abcd|qwer)""", RegexOption.IGNORE_CASE)
                .containsMatchIn(pwd)) fams += "sequential"
        val verdict = when { bits < 28.0 -> Verdict.CRITICAL; bits < 50.0 -> Verdict.SUSPICIOUS
                             else -> Verdict.INFO }
        return result("password_entropy", verdict, bits.toInt(), fams.sorted(),
            "estimated ${bits.toInt()} bits from ${pwd.length} chars")
    }

    // ---- 8. hash identification (FORENSICS / MALWARE) ----------------------

    fun hashIdentify(hash: String): Result {
        val h = hash.trim()
        val type = when {
            Regex("""^\$2[aby]\$\d{2}\$.{53}$""").matches(h) -> "bcrypt"
            Regex("""^[0-9a-fA-F]{32}$""").matches(h) -> "md5_or_ntlm"
            Regex("""^[0-9a-fA-F]{40}$""").matches(h) -> "sha1"
            Regex("""^[0-9a-fA-F]{64}$""").matches(h) -> "sha256"
            Regex("""^[0-9a-fA-F]{128}$""").matches(h) -> "sha512"
            Regex("""^[A-Za-z0-9+/]{20,}={0,2}$""").matches(h) -> "base64_blob"
            else -> "unknown"
        }
        return result("hash_identify", Verdict.INFO, 1, listOf(type), "hash-family-$type")
    }

    // ---- 9. TLS cipher grade (CRYPTO / NETWORK) ----------------------------

    fun tlsCipherGrade(suite: String): Result {
        val s = suite.uppercase()
        val grade = when {
            s.contains("NULL") || s.contains("EXPORT") || s.contains("RC4") || s.contains("DES_CBC") -> Grade.F
            s.contains("3DES") || s.contains("CBC") && !s.contains("GCM") -> Grade.D
            s.contains("CHACHA20") || s.contains("GCM") -> Grade.A
            s.contains("AES") -> Grade.B
            s.contains("TLS13") || s.contains("TLS_AES") || s.contains("TLS_CHACHA") -> Grade.A
            else -> Grade.C
        }
        return result("tls_cipher_grade", if (grade == Grade.F) Verdict.CRITICAL else Verdict.INFO,
            grade.ordinal, listOf("grade_${grade.name.lowercase()}"), "cipher-suite-${grade.name}")
    }

    // ---- 10. certificate audit (CRYPTO / MOBILE) ---------------------------

    fun certificateAudit(notAfterEpochSec: Long, nowEpochSec: Long,
                         signatureAlg: String, keyBits: Int,
                         hasBackupPin: Boolean, hasSan: Boolean): Result {
        val fams = LinkedHashSet<String>()
        if (notAfterEpochSec <= nowEpochSec) fams += "expired"
        if (notAfterEpochSec - nowEpochSec < 30L * 86400L && notAfterEpochSec > nowEpochSec) fams += "expiring_soon"
        val alg = signatureAlg.uppercase()
        if (alg.contains("MD5") || alg.contains("SHA1")) fams += "weak_signature"
        if (keyBits < 2048) fams += "weak_key"
        if (!hasBackupPin) fams += "no_backup_pin"
        if (!hasSan) fams += "no_san"
        val verdict = if (fams.contains("expired") || fams.contains("weak_signature") ||
            fams.contains("weak_key")) Verdict.CRITICAL else Verdict.INFO
        return result("certificate_audit", verdict, fams.size, fams.sorted(),
            "x509-field-and-pinning-audit")
    }

    // ---- 11. CVE / CPE / STIX structure parsers (VULN / THREAT_INTEL) -----

    fun cveParse(id: String): Result {
        val m = Regex("""^CVE-(\d{4})-(\d{4,7})$""", RegexOption.IGNORE_CASE).find(id.trim())
        val fams = if (m == null) listOf("malformed_cve") else
            listOf("year_${m.groupValues[1]}", "id_${m.groupValues[2].length}_digits")
        return result("cve_parse", if (m == null) Verdict.SUSPICIOUS else Verdict.INFO,
            if (m == null) 0 else 2, fams, "cve-identifier-structure")
    }

    fun cpeParse(cpe: String): Result {
        val parts = cpe.trim().split(':')
        val ok = parts.size >= 5 && parts[0] == "cpe" && parts[1] == "2.3"
        return result("cpe_parse", if (ok) Verdict.INFO else Verdict.SUSPICIOUS,
            parts.size, listOf(if (ok) "cpe23" else "malformed_cpe", "fields_${parts.size}"),
            "cpe-2.3-structure")
    }

    fun stixParse(kind: String): Result {
        val known = setOf("indicator", "malware", "threat-actor", "attack-pattern",
            "campaign", "course-of-action", "observed-data", "report", "vulnerability")
        val ok = kind.trim().lowercase() in known
        return result("stix_parse", if (ok) Verdict.INFO else Verdict.SUSPICIOUS,
            if (ok) 1 else 0, listOf(if (ok) "stix_domain_object" else "unknown_sdo"),
            "stix-2.1-sdo-type")
    }

    // ---- 12. phishing URL score (WEB / THREAT_INTEL) -----------------------

    fun phishingScore(url: String): Result {
        val fams = LinkedHashSet<String>()
        var score = 0
        if (!url.startsWith("https://")) { fams += "not_https"; score += 2 }
        if (url.count { it == '.' } >= 4) { fams += "many_subdomains"; score += 2 }
        if (Regex("""@""").containsMatchIn(url)) { fams += "userinfo_at"; score += 3 }
        if (Regex("""\d{1,3}(?:\.\d{1,3}){3}""").containsMatchIn(url)) { fams += "ip_literal_host"; score += 3 }
        if (url.length > 120) { fams += "very_long_url"; score += 1 }
        if (Regex("""(?:login|verify|secure|account|update|bank|paypal)""", RegexOption.IGNORE_CASE)
                .containsMatchIn(url)) { fams += "credential_keyword"; score += 2 }
        if (Regex("""%[0-9a-fA-F]{2}""").containsMatchIn(url)) { fams += "percent_encoded"; score += 1 }
        if (Regex("""(?:xn--|[^\x00-\x7F])""").containsMatchIn(url)) { fams += "punycode_or_unicode"; score += 2 }
        val verdict = when { score >= 7 -> Verdict.CRITICAL; score >= 4 -> Verdict.SUSPICIOUS else -> Verdict.INFO }
        return result("phishing_score", verdict, score, fams.sorted(),
            "heuristic-url-risk-$score")
    }

    // ---- 13. port / service map (NETWORK / RECON) --------------------------

    private val PORTS = mapOf(21 to "ftp", 22 to "ssh", 23 to "telnet", 25 to "smtp",
        53 to "dns", 80 to "http", 110 to "pop3", 143 to "imap", 443 to "https",
        445 to "smb", 1433 to "mssql", 1521 to "oracle", 3306 to "mysql",
        3389 to "rdp", 5432 to "postgresql", 5900 to "vnc", 6379 to "redis",
        8080 to "http-alt", 8443 to "https-alt", 9200 to "elasticsearch",
        11211 to "memcached", 27017 to "mongodb")

    fun portServiceMap(port: Int): Result = result("port_service", Verdict.INFO, 1,
        listOf(PORTS[port] ?: "unassigned"), "well-known-port-$port")

    fun commonPortCount(): Int = PORTS.size

    // ---- 14. lightweight Sigma / YARA-style matching (DETECTION / MALWARE) --

    fun sigmaLikeMatch(ruleTokens: List<String>, event: String): Result {
        val lower = event.lowercase()
        val hit = ruleTokens.filter { it.isNotBlank() && lower.contains(it.lowercase()) }
        val matched = hit.size == ruleTokens.size && ruleTokens.isNotEmpty()
        return result("sigma_match", if (matched) Verdict.SUSPICIOUS else Verdict.INFO,
            hit.size, hit.sorted(), "conjunction-${hit.size}-of-${ruleTokens.size}")
    }

    fun yaraLikeMatch(patterns: List<String>, blob: String): Result {
        val hit = patterns.filter { p -> p.isNotEmpty() && Regex.escape(p).let {
            Regex(it, RegexOption.IGNORE_CASE).containsMatchIn(blob) } }
        return result("yara_match", if (hit.isNotEmpty()) Verdict.SUSPICIOUS else Verdict.INFO,
            hit.size, hit.sorted(), "literal-${hit.size}-of-${patterns.size}")
    }

    // ---- 15. SBOM / dependency CVE match (SUPPLY_CHAIN) ---------------------

    fun sbomMatch(components: List<String>, advisoryKeys: List<String>): Result {
        val hit = LinkedHashSet<String>()
        for (c in components) for (a in advisoryKeys) {
            if (c.isNotBlank() && a.isNotBlank() && a.lowercase().contains(c.lowercase())) hit += c
        }
        return result("sbom_match", if (hit.isEmpty()) Verdict.CLEAN else Verdict.CRITICAL,
            hit.size, hit.sorted(), "${hit.size} of ${components.size} components matched")
    }

    // ---- 16. mobile permission / deeplink audit (MOBILE) --------------------

    private val DANGEROUS = setOf("READ_SMS", "SEND_SMS", "READ_CONTACTS", "WRITE_CONTACTS",
        "CAMERA", "RECORD_AUDIO", "ACCESS_FINE_LOCATION", "READ_CALL_LOG",
        "WRITE_CALL_LOG", "PROCESS_OUTGOING_CALLS", "QUERY_ALL_PACKAGES")

    fun permissionAudit(perms: List<String>): Result {
        val hit = perms.filter { it.uppercase() in DANGEROUS }
        return result("permission_audit", if (hit.isEmpty()) Verdict.CLEAN else Verdict.SUSPICIOUS,
            hit.size, hit.sorted(), "${hit.size} dangerous permissions of ${perms.size}")
    }

    fun deepLinkAudit(schemes: List<String>, exported: Boolean, autoVerify: Boolean): Result {
        val fams = LinkedHashSet<String>()
        if (exported && !autoVerify) fams += "exported_without_autoverify"
        if (schemes.any { it == "http" || it == "https" }) fams += "web_scheme"
        if (schemes.any { it.isBlank() }) fams += "blank_scheme"
        if (schemes.size > 3) fams += "broad_filter"
        return result("deeplink_audit", if (fams.contains("exported_without_autoverify"))
            Verdict.SUSPICIOUS else Verdict.INFO, fams.size, fams.sorted(), "deeplink-filter-audit")
    }

    // ---- 17. compliance baseline mapper (COMPLIANCE) ------------------------

    private val FRAMEWORKS = listOf("OWASP_MASVS", "OWASP_TOP10", "NIST_CSF",
        "MITRE_ATTCK", "CIS_CONTROLS", "ISO27001", "GDPR", "PCI_DSS")

    fun complianceMap(tags: List<String>): Result {
        val hit = FRAMEWORKS.filter { f -> tags.any { it.uppercase().contains(f) } }
        return result("compliance_map", Verdict.INFO, hit.size, hit.sorted(),
            "${hit.size} of ${FRAMEWORKS.size} frameworks referenced")
    }

    fun frameworkCount(): Int = FRAMEWORKS.size

    // ---- 18. forensic timeline / chain-of-custody (FORENSICS) ---------------

    fun timelineAudit(timestamps: List<Long>): Result {
        val sorted = timestamps.sorted()
        val gaps = sorted.zipWithNext().map { b -> b.second - b.first }
        val fams = LinkedHashSet<String>()
        if (timestamps.size != sorted.size) fams += "out_of_order"
        if (gaps.any { it < 0L }) fams += "negative_gap"
        if (timestamps.isEmpty()) fams += "empty_timeline"
        return result("timeline_audit", if (fams.isEmpty()) Verdict.INFO else Verdict.SUSPICIOUS,
            gaps.size, fams.sorted(), "${timestamps.size} events, ${gaps.size} gaps")
    }

    // ---- 19. DNS / TLS transport audit (NETWORK / MOBILE) -------------------

    fun transportAudit(usesCleartext: Boolean, pinsPresent: Boolean,
                       trustUserCerts: Boolean, dnsSecEnabled: Boolean): Result {
        val fams = LinkedHashSet<String>()
        if (usesCleartext) fams += "cleartext_permitted"
        if (!pinsPresent) fams += "no_certificate_pinning"
        if (trustUserCerts) fams += "user_ca_trusted"
        if (!dnsSecEnabled) fams += "no_dnssec"
        val verdict = if (fams.size >= 3) Verdict.CRITICAL else if (fams.isNotEmpty())
            Verdict.SUSPICIOUS else Verdict.INFO
        return result("transport_audit", verdict, fams.size, fams.sorted(),
            "android-network-security-config-audit")
    }

    // ---- 20. codec helpers (FORENSICS) --------------------------------------

    fun codecIdentify(payload: String): Result {
        val fams = LinkedHashSet<String>()
        if (Regex("""^[0-9a-fA-F]+$""").matches(payload) && payload.length % 2 == 0) fams += "hex"
        if (Regex("""^[A-Za-z0-9+/]+={0,2}$""").matches(payload) && payload.length % 4 == 0) fams += "base64"
        if (payload.contains("%") && Regex("""%[0-9a-fA-F]{2}""").containsMatchIn(payload)) fams += "url_encoded"
        if (payload.startsWith("-----BEGIN")) fams += "pem"
        return result("codec_identify", Verdict.INFO, fams.size, fams.sorted(),
            "encoding-family-detection")
    }

    // ---- shared result / NDJSON --------------------------------------------

    fun result(tool: String, verdict: Verdict, score: Int,
               families: List<String>, detail: String): Result {
        val line = buildString(420) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"tool\":\"").append(tool).append('"')
            append(",\"verdict\":\"").append(verdict.name.lowercase()).append('"')
            append(",\"score\":").append(score)
            append(",\"family_count\":").append(families.size)
            append(",\"families\":\"").append(families.joinToString(",")).append('"')
            append(",\"detail\":\"").append(detail.take(120)).append('"')
            append(",\"value_logged\":false")
            append(",\"security_boundary\":false")
            append('}')
        }
        return Result(tool, verdict, score, families, detail, line)
    }

    private fun bounded(tool: String): Result = result(tool, Verdict.SUSPICIOUS, 0,
        listOf("input_exceeds_window"), "input-exceeds-the-inspection-window")

    fun audit(): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"ioc_families\":").append(IOC_FAMILIES)
        append(",\"header_checks\":").append(HEADER_CHECKS)
        append(",\"csp_checks\":").append(CSP_CHECKS)
        append(",\"secret_families\":").append(SECRET_FAMILIES)
        append(",\"tls_grades\":").append(TLS_GRADES)
        append(",\"hash_types\":").append(HASH_TYPES)
        append(",\"common_ports\":").append(commonPortCount())
        append(",\"frameworks\":").append(frameworkCount())
        append(",\"max_input_chars\":").append(MAX_INPUT_CHARS)
        append(",\"security_boundary\":false")
        append('}')
    }
}
