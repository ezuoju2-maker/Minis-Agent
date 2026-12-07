package com.openminis.app.mcp

import com.openminis.app.observability.TraceRedaction

/**
 * One decision record per MCP method. The gate never throws into the agent
 * loop: a refusal is a structured result the caller can show or log.
 */
object McpFeatureGate {

    data class Decision(
        val allowed: Boolean,
        val reason: String,
        val server: String,
        val method: String,
        val era: McpProtocolEra,
    ) {
        /** One NDJSON line, safe to put in a trace or an eval dataset. */
        fun line(): String = buildString(200) {
            append("{\"event\":\"mcp_capability\"")
            append(",\"server\":\"").append(esc(server)).append('"')
            append(",\"method\":\"").append(esc(method)).append('"')
            append(",\"era\":\"").append(era.wire).append('"')
            append(",\"allowed\":").append(allowed)
            append(",\"reason\":\"").append(esc(reason)).append('"')
            append('}')
        }

        private fun esc(text: String): String =
            TraceRedaction.safeText(text).replace("\\", "\\\\").replace("\"", "\\\"")
    }

    fun check(caps: McpCapabilitySet, server: String, method: String): Decision {
        val (allowed, reason) = caps.allows(method)
        return Decision(allowed, reason, server, method, caps.era)
    }
}
