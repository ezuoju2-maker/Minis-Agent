package com.openminis.app.web

import com.openminis.app.agent.guard.UntrustedContent

/**
 * Web pages are untrusted *data*, not instructions. The app already wraps
 * every tool result once, at `ToolResultWrap.part()` — this object fixes the
 * tool name for web-originated content so the boundary and the taint check
 * agree about where the text came from, without wrapping a second time.
 */
object WebContentBoundary {

    const val TOOL = "web_fetch"

    fun wrap(content: String): String = UntrustedContent.wrap(TOOL, content)

    fun looksLikeInjection(content: String): Boolean =
        UntrustedContent.looksLikeInjection(content)

    fun refuseLine(reason: String, host: String?): String =
        WebFetchAuditLine.build(host = host, blocked = reason, tool = TOOL)
}
