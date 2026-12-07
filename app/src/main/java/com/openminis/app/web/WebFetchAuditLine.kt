package com.openminis.app.web

import com.openminis.app.observability.TraceRedaction

/**
 * One structured, single-line record per web fetch / navigation decision.
 *
 * Deliberately carries no URL, query string, header value or page body: those
 * are exactly the fields that would leak a token into a trace or an eval
 * dataset. Free-text fields are additionally scrubbed of URL fragments and
 * HTML tags. Only the host and bounded numeric/structural metadata are kept —
 * the same contract `SandboxAuditLine` established on board 8.
 */
object WebFetchAuditLine {

    const val EVENT = "web_fetch"

    fun build(
        host: String? = null,
        status: Int? = null,
        blocked: String? = null,
        bytes: Long = 0L,
        truncated: Boolean = false,
        redirects: Int = 0,
        durationMs: Long = 0L,
        robots: String? = null,
        tool: String = "browser",
    ): String = buildString(240) {
        append("{\"event\":\"").append(EVENT).append('"')
        append(",\"tool\":\"").append(esc(tool.take(32))).append('"')
        append(",\"host\":").append(nullable(host?.take(96)))
        append(",\"status\":").append(status?.toString() ?: "null")
        append(",\"blocked\":").append(nullable(blocked?.take(64)))
        append(",\"bytes\":").append(bytes.coerceAtLeast(0L))
        append(",\"truncated\":").append(truncated)
        append(",\"redirects\":").append(redirects.coerceAtLeast(0))
        append(",\"duration_ms\":").append(durationMs.coerceAtLeast(0L))
        append(",\"robots\":").append(nullable(robots?.take(64)))
        append('}')
    }

    // `blocked` is normally a stable code, but a caller can pass free text by
    // mistake. Never let a URL/query fragment or an HTML tag from a page body
    // reach the trace, even after the general secret redaction.
    private val URLISH = Regex("(?i)https?://\\S+")
    private val HTML_TAG = Regex("<[^>]*>")

    private fun nullable(value: String?): String {
        if (value == null) return "null"
        var safe = TraceRedaction.safeText(value)
        safe = URLISH.replace(safe, "<url>")
        safe = HTML_TAG.replace(safe, "<tag>")
        return "\"" + esc(safe) + "\""
    }

    private fun esc(text: String): String {
        val sb = StringBuilder(text.length + 8)
        for (c in text) {
            when {
                c == '"' -> sb.append("\\\"")
                c == '\\' -> sb.append("\\\\")
                c == '\n' -> sb.append("\\n")
                c == '\r' -> sb.append("\\r")
                c == '\t' -> sb.append("\\t")
                c < ' ' -> sb.append("\\u").append(String.format("%04x", c.code))
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }
}
