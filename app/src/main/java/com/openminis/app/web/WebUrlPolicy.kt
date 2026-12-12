package com.openminis.app.web

/**
 * The Kotlin half of the outbound web-fetch policy.
 *
 * `minis/webguard.py` enforces the same four layers in the guest Python CLI
 * (`minis-web`), including DNS pinning and redirects. This object is the
 * pre-navigation gate for the two browser entry points the agent controls:
 * `browser_headless` (LightPanda + CDP) and `BrowserAction.NAVIGATE` on the
 * on-device WebView. Both used to accept any `http://…` string, which meant a
 * page could point the headless engine at the sandbox's own loopback CDP port
 * or at 169.254.169.254.
 *
 * Pure JVM: no Android, no DNS, no network. Hostnames still need resolution
 * before connecting; literal addresses are refused here. The rule set mirrors
 * `webguard.is_blocked_ip` so a URL rejected by one side is rejected by both.
 */
object WebUrlPolicy {

    const val MAX_URL_LENGTH = 2048

    val BLOCKED_HOST_SUFFIXES = listOf(".localhost", ".local", ".internal", ".home.arpa")
    private val ALLOWED_PORTS = setOf(80, 443)

    data class Verdict(
        val allowed: Boolean,
        val reason: String,
        val host: String? = null,
    )

    fun check(raw: String): Verdict {
        val url = raw.trim()
        if (url.isEmpty()) return Verdict(false, "empty-url")
        if (url.length > MAX_URL_LENGTH) return Verdict(false, "url-too-long")
        if (url.contains('\\') || url.any { it.code < 0x20 }) {
            return Verdict(false, "backslash-or-control-char")
        }
        if (!url.contains("://")) return Verdict(false, "bad-scheme")
        val scheme = url.substringBefore("://").lowercase()
        if (scheme != "http" && scheme != "https") {
            return Verdict(false, "bad-scheme:$scheme")
        }
        val authority = url.substringAfter("://")
            .substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.contains('@')) return Verdict(false, "credentials-in-url")

        val host: String
        val explicitPort: Int?
        if (authority.startsWith("[")) {
            val end = authority.indexOf(']')
            if (end <= 1) return Verdict(false, "bad-host")
            host = authority.substring(1, end)
            val rest = authority.substring(end + 1)
            if (rest.isNotEmpty() && !rest.startsWith(":")) return Verdict(false, "bad-port")
            explicitPort = rest.removePrefix(":").takeIf { it.isNotEmpty() }?.toIntOrNull()
            if (rest.startsWith(":") && explicitPort == null) return Verdict(false, "bad-port")
        } else {
            host = authority.substringBefore(':')
            val portText = authority.substringAfter(':', "")
            explicitPort = portText.takeIf { it.isNotEmpty() }?.toIntOrNull()
            if (portText.isNotEmpty() && explicitPort == null) return Verdict(false, "bad-port")
        }
        val cleanHost = host.removeSuffix(".").lowercase()
        if (cleanHost.isEmpty()) return Verdict(false, "bad-host")
        if (cleanHost == "localhost" || BLOCKED_HOST_SUFFIXES.any { cleanHost.endsWith(it) }) {
            return Verdict(false, "blocked-host", cleanHost)
        }
        // Decimal / hex spellings resolve to loopback on many stacks.
        if (Regex("(0x[0-9a-f]+|\\d+)").matches(cleanHost)) {
            return Verdict(false, "blocked-host", cleanHost)
        }
        if (cleanHost.contains(':') || Regex("[\\d.]+").matches(cleanHost)) {
            if (isBlockedIp(cleanHost)) return Verdict(false, "private-ip", cleanHost)
        }
        val port = explicitPort ?: (if (scheme == "https") 443 else 80)
        if (port !in ALLOWED_PORTS) return Verdict(false, "bad-port:$port", cleanHost)
        return Verdict(true, "allowed", cleanHost)
    }

    /**
     * Reserved / private / non-globally-routable address literal.
     * IPv4-mapped IPv6 is unpacked and the embedded v4 is re-checked.
     */
    fun isBlockedIp(raw: String): Boolean {
        val value = raw.substringBefore('%').lowercase()
        if (value.contains(':')) return ipv6Blocked(value)
        val parts = value.split('.')
        if (parts.size != 4) return true
        // Board 06 full rewalk: the guest Python gate uses `ipaddress`, which
        // rejects leading-zero octets outright. Kotlin's `toIntOrNull()` used
        // to read `0177.0.0.1` as decimal 177.0.0.1 and let it through, so the
        // two copies of "the same" rule set had drifted. Fail closed on any
        // leading-zero component; octal / hex spellings are handled above.
        if (parts.any { it.length > 1 && it.startsWith('0') }) return true
        val octets = parts.map { it.toIntOrNull() ?: return true }
        if (octets.any { it !in 0..255 }) return true
        val a = octets[0]
        val b = octets[1]
        val c = octets[2]
        return when {
            a == 0 || a == 10 || a == 127 -> true
            a == 100 && b in 64..127 -> true                  // CGNAT
            a == 169 && b == 254 -> true                      // link-local + metadata
            a == 172 && b in 16..31 -> true
            a == 192 && b == 168 -> true
            a == 192 && b == 0 && (c == 0 || c == 2) -> true // IETF / TEST-NET-1
            a == 198 && (b == 18 || b == 19 || b == 51) -> true
            a == 203 && b == 0 && c == 113 -> true           // TEST-NET-3
            a in 224..255 -> true                            // multicast + reserved
            else -> false
        }
    }

    private fun ipv6Blocked(h: String): Boolean {
        if (h == "::" || h == "::1") return true
        if (h.startsWith("::ffff:")) {
            val tail = h.removePrefix("::ffff:")
            if (tail.contains('.')) return isBlockedIp(tail)
            // Hex form (::ffff:7f00:1) is a mapped address too: never public.
            return true
        }
        val blockedPrefixes = listOf(
            "fc", "fd",                                  // fc00::/7
            "fe80:", "fe90:", "fea0:", "feb0:",        // fe80::/10
            "ff",                                      // ff00::/8
            "2001:db8:", "2001:0",                     // doc + Teredo / IETF
            "2002:",                                   // 6to4
            "64:ff9b:",                                // NAT64
            "100:",                                    // discard-only
        )
        return blockedPrefixes.any { h.startsWith(it) }
    }
}
