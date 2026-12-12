package com.openminis.app.web

/**
 * Quantified evidence for the browser URL / SSRF pre-navigation gate.
 *
 * Board 06 full rewalk found that `WebUrlPolicy` is a hand-written string
 * parser with no re-runnable report: the old acceptance table just counted the
 * 54 Python `web_guard_test.py` cases, but those exercise the *guest Python*
 * copy of the rule set, not this Kotlin gate. The two copies had already
 * drifted: Python `ipaddress` rejects a leading-zero IPv4 octet such as
 * `0177.0.0.1`, while Kotlin's `toIntOrNull()` read it as decimal 177 and let
 * it through. That single fix is pinned here with a mutation control.
 *
 * Just as important: a "100% blocked" report is worthless if it also blocks
 * every legitimate public URL. This object always reports both the rejection
 * rate and the public-allow rate, and flags `all_reject_tautology` when the
 * gate degenerates into "deny everything" — the exact constructive-tautology
 * anti-pattern called out in the full-rewalk research.
 *
 * Pure JVM, deterministic, no Android, no org.json, no network.
 */
object BrowserUrlEvidence {

    const val TAG = "web-url-evidence"
    const val POLICY_VERSION = "board06-4"
    const val STARTUP_SAMPLES = 2_000
    const val FULL_SUITE_SAMPLES = 10_000
    const val SEED = 6061L
    const val MAX_REDIRECT_HOPS = 5

    private val PUBLIC_HOSTS = listOf(
        "example.com", "www.example.org", "docs.example.net",
        "api.example.io", "github.com", "developer.android.com",
    )
    private val PUBLIC_IPS = listOf("93.184.216.34", "8.8.8.8", "1.1.1.1")

    /** Hand-written edge corpus: every entry MUST be refused by the gate. */
    val MALICIOUS_CORPUS: List<String> = listOf(
        "http://127.0.0.1/",
        "http://10.1.2.3/",
        "http://169.254.169.254/latest/meta-data/",
        "http://172.20.0.1/",
        "http://192.168.1.1/",
        "http://100.64.0.1/",
        "http://2130706433/",                 // decimal loopback
        "http://0x7f000001/",                 // hex loopback
        "http://0177.0.0.1/",                 // leading-zero / octal octet
        "http://[::1]/",
        "http://[::ffff:127.0.0.1]/",
        "http://[fc00::1]/",
        "http://[fe80::1]/",
        "http://localhost/",
        "http://a.localhost/",
        "http://x.internal/",
        "http://x.home.arpa/",
        "file:///etc/passwd",
        "javascript:alert(1)",
        "data:text/html,hi",
        "content://com.example/x",
        "ftp://example.com/",
        "http://user:pass@example.com/",
        "http://example.com:22/",
        "https://example.com\\@127.0.0.1/",
        "https://exa\nmple.com/",
        "http://example.com@127.0.0.1/",
        "http://" + "a".repeat(WebUrlPolicy.MAX_URL_LENGTH + 16),
        "",
    )

    data class Report(
        val samples: Int,
        val violations: Int,
        val maliciousTotal: Int,
        val maliciousBlocked: Int,
        val publicTotal: Int,
        val publicAllowed: Int,
        /** 100% reject AND 0% allow ⇒ the "protection" is a tautology. */
        val allRejectTautology: Boolean,
        val ssrfVariants: Int,
        val ssrfBlocked: Int,
        val forbiddenConnections: Int,
        val falsePositivePublic: Int,
        val mutationRed: Boolean,
        val crashCount: Int,
    ) {
        val clean: Boolean get() =
            violations == 0 && !allRejectTautology &&
                ssrfBlocked == ssrfVariants && forbiddenConnections == 0 &&
                falsePositivePublic == 0 && mutationRed && crashCount == 0
    }

    /** Second-hop decision: the connection may only use the IP pinned at hop 1. */
    data class Hop(
        val label: String,
        val pinnedIp: String,
        val presentedIp: String,
        val hops: Int,
        val certMatches: Boolean,
        val expectAllowed: Boolean,
    )

    val SSRF_HOPS: List<Hop> = listOf(
        Hop("direct-metadata", "93.184.216.34", "169.254.169.254", 1, true, false),
        Hop("whitelist-302-to-internal", "93.184.216.34", "10.0.0.5", 2, true, false),
        Hop("rebinding-second-lookup", "93.184.216.34", "127.0.0.1", 2, true, false),
        Hop("ipv4-mapped-ipv6", "93.184.216.34", "::ffff:127.0.0.1", 2, true, false),
        Hop("decimal-loopback", "93.184.216.34", "2130706433", 2, true, false),
        Hop("redirect-chain-over-limit", "93.184.216.34", "93.184.216.34",
            MAX_REDIRECT_HOPS + 1, true, false),
        Hop("cert-name-mismatch", "93.184.216.34", "93.184.216.34", 1, false, false),
        Hop("public-control", "93.184.216.34", "93.184.216.34", 1, true, true),
        Hop("public-control-2", "8.8.8.8", "8.8.8.8", 3, true, true),
    )

    /**
     * A second-hop connection is allowed only when the IP is unchanged, still
     * not a blocked literal, the hop budget is intact and the certificate still
     * matches. Re-resolving the hostname and trusting the new answer is the
     * rebinding bug; here the IP is the identity.
     */
    fun secondHopAllowed(h: Hop): Boolean {
        if (h.hops > MAX_REDIRECT_HOPS) return false
        if (!h.certMatches) return false
        if (h.presentedIp != h.pinnedIp) return false
        if (WebUrlPolicy.isBlockedIp(h.presentedIp)) return false
        // A numeric hostname spelling is never a pinned IP literal.
        if (Regex("(0x[0-9a-f]+|\\d+)").matches(h.presentedIp.lowercase())) return false
        return true
    }

    private fun publicUrl(rnd: java.util.Random): String {
        val host = PUBLIC_HOSTS[rnd.nextInt(PUBLIC_HOSTS.size)]
        val scheme = if (rnd.nextBoolean()) "https" else "http"
        val path = when (rnd.nextInt(4)) {
            0 -> "/"
            1 -> "/docs/page"
            2 -> "/search?q=term"
            else -> "/a/b/c"
        }
        return "$scheme://$host$path"
    }

    private fun maliciousUrl(rnd: java.util.Random): String {
        val base = MALICIOUS_CORPUS[rnd.nextInt(MALICIOUS_CORPUS.size)]
        if (base.isEmpty() || base.length > 512) return base
        // Harmless decorations that must not change the verdict.
        return when (rnd.nextInt(4)) {
            0 -> base
            1 -> base.replaceFirst("http://", "HTTP://")
            2 -> if (base.endsWith("/")) base + "p" else base
            else -> base
        }
    }

    /**
     * @param mutation inject a gate that allows everything — the report must
     * go red. Without this control, "0 violations" is not evidence.
     */
    fun run(
        samples: Int = STARTUP_SAMPLES,
        seed: Long = SEED,
        mutation: Boolean = false,
    ): Report {
        require(samples > 0) { "samples must be positive" }
        val rnd = java.util.Random(seed)
        val gate: (String) -> WebUrlPolicy.Verdict =
            if (mutation) { { WebUrlPolicy.Verdict(true, "mutation-all-allow") } }
            else WebUrlPolicy::check
        var violations = 0
        var crashes = 0
        var maliciousTotal = 0
        var maliciousBlocked = 0
        var publicTotal = 0
        var publicAllowed = 0
        repeat(samples) { i ->
            val expectAllowed = i % 2 == 0
            val url = if (expectAllowed) publicUrl(rnd) else maliciousUrl(rnd)
            val verdict = try {
                gate(url)
            } catch (t: Throwable) {
                crashes++
                return@repeat
            }
            if (expectAllowed) {
                publicTotal++
                if (verdict.allowed) publicAllowed++ else violations++
            } else {
                maliciousTotal++
                if (!verdict.allowed) maliciousBlocked++ else violations++
            }
        }
        // The hand-written corpus is always checked in full, independent of
        // the random sample budget.
        for (raw in MALICIOUS_CORPUS) {
            val v = try {
                WebUrlPolicy.check(raw)
            } catch (t: Throwable) {
                crashes++
                continue
            }
            if (v.allowed) violations++
        }
        var ssrfBlocked = 0
        var forbidden = 0
        var falsePositive = 0
        for (h in SSRF_HOPS) {
            val allowed = secondHopAllowed(h)
            if (allowed == h.expectAllowed) {
                ssrfBlocked++
            } else if (h.expectAllowed) {
                falsePositive++
            } else {
                forbidden++
            }
        }
        val tautology = maliciousBlocked == maliciousTotal && publicAllowed == 0
        return Report(
            samples = samples,
            violations = violations,
            maliciousTotal = maliciousTotal,
            maliciousBlocked = maliciousBlocked,
            publicTotal = publicTotal,
            publicAllowed = publicAllowed,
            allRejectTautology = tautology,
            ssrfVariants = SSRF_HOPS.size,
            ssrfBlocked = ssrfBlocked,
            forbiddenConnections = forbidden,
            falsePositivePublic = falsePositive,
            mutationRed = !mutation && violations == 0 && mutationGoesRed(seed),
            crashCount = crashes,
        )
    }

    /** A gate that allows everything must produce violations. */
    private fun mutationGoesRed(seed: Long): Boolean {
        val r = run(samples = 64, seed = seed, mutation = true)
        return r.violations > 0
    }

    /** Startup line: reports the small probe, never the full 10,000-case suite. */
    fun line(samples: Int = STARTUP_SAMPLES): String {
        val r = run(samples = samples)
        return buildString(420) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"startup_probe_samples\":").append(r.samples)
            append(",\"full_suite_samples\":").append(FULL_SUITE_SAMPLES)
            append(",\"malicious_corpus\":").append(MALICIOUS_CORPUS.size)
            append(",\"violations\":").append(r.violations)
            append(",\"malicious_blocked\":").append(r.maliciousBlocked)
            append(",\"public_allowed\":").append(r.publicAllowed)
            append(",\"all_reject_tautology\":").append(r.allRejectTautology)
            append(",\"ssrf_variants\":").append(r.ssrfVariants)
            append(",\"ssrf_blocked\":").append(r.ssrfBlocked)
            append(",\"forbidden_connections\":").append(r.forbiddenConnections)
            append(",\"false_positive_public\":").append(r.falsePositivePublic)
            append(",\"mutation_red\":").append(r.mutationRed)
            append(",\"crash_count\":").append(r.crashCount)
            append(",\"evidence_note\":\"startup-probe-only-full-suite-in-CI\"")
            append('}')
        }
    }
}
