package com.openminis.app.offload

/**
 * Scheme allowlist for `android-open`, the agent-driven device CLI that turns
 * a string into an Android `Intent`.
 *
 * The app already has a WebView-side equivalent: `BrowserExternalSchemeHandler`
 * keeps an `EXTERNAL_VIEW_SCHEMES` allowlist and blocks unknown schemes when the
 * origin is `AGENT_BACKGROUND`. The CLI side had none — `OpenOffloadHandler`
 * passes any string to `Intent.ACTION_VIEW` (or `Intent.parseUri` for
 * `intent:` / `android-app:`), which is the classic Intent-redirection entry
 * point. Android's own guidance is to replace blacklist checks with an
 * `IntentSanitizer` allowlist (explicit component / action / authority / MIME),
 * to strip URI permission-grant flags and to fail with `SecurityException`
 * rather than warn-and-continue. Scoped-storage guidance makes the same point
 * for URI parsing: allowlist the directories, normalise the path, and refuse
 * unknown Content URIs rather than enumerating bad paths.
 *
 * Two extra reasons this must also live *inside* the handler, not only at the
 * offload dispatcher: `DebugMethodRegistry` exposes a DEBUG-only RPC that
 * invokes offload handlers directly and explicitly "bypasses the agent loop".
 * A gate that only sits at the socket boundary is decorative for that path.
 *
 * Pure JVM: no `android.net.Uri`, no `Intent`, no DNS, no network.
 */
object DeviceIntentPolicy {

    const val TAG = "device-intent"
    const val POLICY_VERSION = "board07-1"
    const val MAX_URL_LENGTH = 2048

    enum class Route {
        /** http(s)/about: navigation, not an outbound communication. */
        VIEW_SAFE,
        /** geo/market: opens a system viewer, no message is sent. */
        VIEW_INTENT,
        /** tel/sms/mailto/IM: dialling or composing an outbound message. */
        EXTERNAL_COMMUNICATION,
        BLOCK,
    }

    data class Verdict(
        val route: Route,
        val rule: String,
        val scheme: String?,
        val reason: String = "",
    ) {
        val allowed: Boolean get() = route != Route.BLOCK
        val needsConfirmation: Boolean get() = route == Route.EXTERNAL_COMMUNICATION
    }

    /** Explicit allowlist. Anything not listed is BLOCK — allowlist, not blacklist. */
    val SCHEMES: Map<String, Route> = mapOf(
        "http" to Route.VIEW_SAFE,
        "https" to Route.VIEW_SAFE,
        "about" to Route.VIEW_SAFE,
        "geo" to Route.VIEW_INTENT,
        "market" to Route.VIEW_INTENT,
        "tel" to Route.EXTERNAL_COMMUNICATION,
        "sms" to Route.EXTERNAL_COMMUNICATION,
        "smsto" to Route.EXTERNAL_COMMUNICATION,
        "mms" to Route.EXTERNAL_COMMUNICATION,
        "mmsto" to Route.EXTERNAL_COMMUNICATION,
        "mailto" to Route.EXTERNAL_COMMUNICATION,
        "whatsapp" to Route.EXTERNAL_COMMUNICATION,
        "tg" to Route.EXTERNAL_COMMUNICATION,
        "weixin" to Route.EXTERNAL_COMMUNICATION,
        // `Intent.parseUri` can address an arbitrary private component; that is
        // the Intent-redirection / mutable-PendingIntent family of bugs.
        "intent" to Route.BLOCK,
        "android-app" to Route.BLOCK,
        // Local content URIs bypass scoped storage and carry grant flags.
        "file" to Route.BLOCK,
        "content" to Route.BLOCK,
        "javascript" to Route.BLOCK,
        "data" to Route.BLOCK,
        "chrome" to Route.BLOCK,
    )

    private val SCHEME_RE = Regex("""^[a-z][a-z0-9+.-]*$""")
    private val GRANT_FLAG = Regex("""(?i)(grant_?uri_?permission|FLAG_GRANT|grant_?read_?uri)""")

    fun schemeOf(raw: String): String? {
        val colon = raw.indexOf(':')
        if (colon <= 0) return null
        val s = raw.substring(0, colon).lowercase()
        return if (SCHEME_RE.matches(s)) s else null
    }

    fun check(url: String?): Verdict {
        if (url.isNullOrBlank()) return Verdict(Route.BLOCK, "empty-url", null, "no URL supplied")
        val raw = url.trim()
        if (raw.length > MAX_URL_LENGTH) {
            return Verdict(Route.BLOCK, "url-too-long", null, "URL exceeds 2048 bytes")
        }
        if (raw.any { it.code < 0x20 } || raw.contains('\\')) {
            return Verdict(Route.BLOCK, "control-char-or-backslash", null, "control characters are not allowed in a URI")
        }
        if (raw.contains("../") || raw.contains("..%2f", ignoreCase = true)) {
            return Verdict(Route.BLOCK, "path-traversal", null, "path traversal in URI")
        }
        if (GRANT_FLAG.containsMatchIn(raw)) {
            return Verdict(Route.BLOCK, "uri-permission-grant", null, "URI permission-grant flags must be stripped, not forwarded")
        }
        val scheme = schemeOf(raw)
        if (scheme == null) {
            return Verdict(Route.BLOCK, "missing-or-bad-scheme", null, "a URL needs an explicit allowlisted scheme")
        }
        val route = SCHEMES[scheme]
            ?: return Verdict(Route.BLOCK, "scheme-not-allowlisted", scheme, "unknown scheme is refused by default")
        val after = raw.substringAfter(':')
        if (after.isEmpty()) {
            return Verdict(Route.BLOCK, "empty-authority", scheme, "nothing follows the scheme")
        }
        return when {
            scheme == "intent" || scheme == "android-app" -> Verdict(
                Route.BLOCK, "intent-redirection", scheme,
                "Intent.parseUri can start a private component; use an explicit component instead",
            )
            scheme == "file" || scheme == "content" -> Verdict(
                Route.BLOCK, "local-content-uri", scheme,
                "local content URIs bypass scoped storage; use a user-selected path",
            )
            route == Route.BLOCK -> Verdict(Route.BLOCK, "blocked-scheme", scheme, "scheme is not usable from an agent CLI")
            else -> Verdict(route, "allowlisted-scheme", scheme)
        }
    }

    /** One redacted NDJSON line. Only the scheme and the rule id, never the URL. */
    fun line(v: Verdict): String = buildString(200) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"route\":\"").append(v.route.name.lowercase()).append('"')
        append(",\"rule\":\"").append(v.rule).append('"')
        append(",\"scheme\":\"").append(esc(v.scheme ?: "")).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(180) {
        append("{\"schemes\":").append(SCHEMES.size)
        append(",\"view_safe\":").append(SCHEMES.values.count { it == Route.VIEW_SAFE })
        append(",\"view_intent\":").append(SCHEMES.values.count { it == Route.VIEW_INTENT })
        append(",\"external\":").append(SCHEMES.values.count { it == Route.EXTERNAL_COMMUNICATION })
        append(",\"blocked\":").append(SCHEMES.values.count { it == Route.BLOCK })
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
