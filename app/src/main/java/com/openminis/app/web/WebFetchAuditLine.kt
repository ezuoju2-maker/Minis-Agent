package com.openminis.app.web

import com.openminis.app.observability.TraceRedaction

/**
 * One structured, single-line record per web fetch / navigation decision.
 *
 * Deliberately carries no URL, query string, header value or page body: those
 * are exactly the fields that would leak a token into a trace or an eval
 * dataset. Only the host and bounded numeric/structural metadata are kept —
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

    private fun nullable(value: String?): String =
        if (value == null) "null" else "\"" + esc(TraceRedaction.safeText(value)) + "\""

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
