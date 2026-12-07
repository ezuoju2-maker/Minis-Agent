package com.openminis.app.observability.otlp

import com.openminis.app.observability.RunSpan
import com.openminis.app.observability.SpanKind
import com.openminis.app.observability.SpanStatus
import com.openminis.app.observability.TraceEvent
import org.json.JSONArray
import org.json.JSONObject

object OtlpTrace {

    private const val SERVICE_NAME = "minis-agent"
    private const val SCOPE_NAME = "com.openminis.app"
    private const val SPAN_KIND_INTERNAL = 1
    private const val STATUS_ERROR = 2

    fun toOtlpJson(
        events: List<TraceEvent>,
        sessionId: String,
        baseEpochMs: Long,
        serviceName: String = SERVICE_NAME,
    ): String {
        val traceId = hex(64, "trace:$sessionId")
        val root = JSONObject()
        val resourceSpans = JSONArray()
        val resource = JSONObject().put("attributes", JSONArray().put(attr("service.name", serviceName)))
        val scopeSpans = JSONArray()
        val spans = JSONArray()
        var cursorNs = baseEpochMs.coerceAtLeast(0L) * 1_000_000L
        for (e in events) {
            val durationNs = e.durationMs.coerceAtLeast(0L) * 1_000_000L
            val startNs = cursorNs
            val endNs = startNs + durationNs
            cursorNs = endNs
            val span = JSONObject()
                .put("traceId", traceId)
                .put("spanId", hex(16, "span:${e.seq}"))
                .put("parentSpanId", hex(16, "turn:${e.turn}"))
                .put("name", spanName(e))
                .put("kind", SPAN_KIND_INTERNAL)
                .put("startTimeUnixNano", startNs.toString())
                .put("endTimeUnixNano", endNs.toString())
                .put("attributes", attributes(e))
            if (!e.ok) span.put("status", JSONObject().put("code", STATUS_ERROR)) else span.put(
                "status", JSONObject().put("code", 1),
            )
            spans.put(span)
        }
        val scope = JSONObject().put("name", SCOPE_NAME).put("version", "2.0")
        scopeSpans.put(JSONObject().put("scope", scope).put("spans", spans))
        resourceSpans.put(JSONObject().put("resource", resource).put("scopeSpans", scopeSpans))
        root.put("resourceSpans", resourceSpans)
        return root.toString()
    }


    /**
     * Export a real span tree. Unlike the legacy flat exporter, `parentSpanId`
     * is the actual parent (root spans omit it), timestamps are the recorded
     * start/end instead of a synthetic cursor, and errors carry `error.type`.
     *
     * The legacy [toOtlpJson] signature is kept so existing callers and tests
     * stay valid; see docs/observability.md for the migration.
     */
    fun toOtlpJson(spans: List<RunSpan>, serviceName: String = SERVICE_NAME): String {
        val root = JSONObject()
        val resourceSpans = JSONArray()
        val resource = JSONObject().put("attributes", JSONArray().put(attr("service.name", serviceName)))
        val jsonSpans = JSONArray()
        for (s in spans) {
            val startNs = s.startEpochMs.coerceAtLeast(0L) * 1_000_000L
            val endNs = (s.endEpochMs ?: s.startEpochMs).coerceAtLeast(s.startEpochMs) * 1_000_000L
            val span = JSONObject()
                .put("traceId", s.traceId)
                .put("spanId", s.spanId)
                .put("name", s.name)
                .put("kind", SPAN_KIND_INTERNAL)
                .put("startTimeUnixNano", startNs.toString())
                .put("endTimeUnixNano", endNs.toString())
                .put("attributes", spanAttributes(s))
            s.parentSpanId?.let { span.put("parentSpanId", it) }
            val status = JSONObject()
            when (s.status) {
                SpanStatus.ERROR -> {
                    status.put("code", STATUS_ERROR)
                    s.errorType?.let { status.put("message", it) }
                }
                SpanStatus.OK -> status.put("code", 1)
                SpanStatus.UNSET -> status.put("code", 0)
            }
            span.put("status", status)
            jsonSpans.put(span)
        }
        val scope = JSONObject().put("name", SCOPE_NAME).put("version", "2.1")
        val scopeSpans = JSONArray().put(
            JSONObject().put("scope", scope).put("spans", jsonSpans),
        )
        resourceSpans.put(JSONObject().put("resource", resource).put("scopeSpans", scopeSpans))
        root.put("resourceSpans", resourceSpans)
        return root.toString()
    }

    private fun spanAttributes(s: RunSpan): JSONArray = JSONArray().apply {
        put(attr("gen_ai.operation.name", operationOfSpan(s.kind)))
        if (s.kind == SpanKind.TOOL) {
            put(attr("gen_ai.tool.name", s.attributes["tool_name"] ?: s.name))
        }
        s.attributes["provider"]?.let { put(attr("gen_ai.provider.name", it)) }
        s.attributes["model"]?.let { put(attr("gen_ai.request.model", it)) }
        s.errorType?.let { put(attr("error.type", it)) }
        put(attr("minis.span.kind", s.kind.wire))
        put(attr("minis.retry_count", s.retryCount.toString()))
        put(attr("minis.seq", s.seq.toString()))
        for ((k, v) in s.attributes) {
            if (k in listOf("kind", "tool_name", "provider", "model", "error_type", "status")) continue
            put(attr("minis.$k", v.take(240)))
        }
        for (e in s.events) {
            put(attr("minis.event.${e.name}", e.attributes.toString().take(240)))
        }
    }

    private fun operationOfSpan(kind: SpanKind): String = when (kind) {
        SpanKind.MODEL -> "chat"
        SpanKind.TOOL -> "execute_tool"
        SpanKind.RETRIEVAL -> "retrieve"
        SpanKind.SANDBOX -> "execute_tool"
        SpanKind.RETRY -> "retry"
        SpanKind.FALLBACK -> "fallback"
        SpanKind.GUARD -> "guard_check"
        SpanKind.APPROVAL -> "approval"
        SpanKind.COMPACTION -> "compact_context"
        SpanKind.TURN -> "agent_turn"
        SpanKind.OTHER -> "unknown"
    }

    /** Accept a legacy flat TraceLog as a proper turn -> event span tree. */
    fun fromLegacyEvents(
        events: List<TraceEvent>,
        sessionId: String,
        baseEpochMs: Long,
    ): List<RunSpan> =
        com.openminis.app.observability.TraceLog.buildLegacySpans(events, sessionId, baseEpochMs)


    fun spanName(e: TraceEvent): String = when (e.kind) {
        "tool" -> "execute_tool ${e.name}"
        "guard" -> "guard ${e.name}"
        "forge" -> "forge ${e.name}"
        "approval" -> "approval ${e.name}"
        else -> "${e.kind} ${e.name}"
    }

    private fun attributes(e: TraceEvent): JSONArray = JSONArray().apply {
        put(attr("gen_ai.operation.name", operationOf(e.kind)))
        if (e.kind == "tool") put(attr("gen_ai.tool.name", e.name))
        put(attr("minis.trace.kind", e.kind))
        put(attr("minis.trace.name", e.name))
        put(attr("minis.turn", e.turn.toString()))
        put(attr("minis.seq", e.seq.toString()))
        if (e.summary.isNotBlank()) put(attr("minis.summary", e.summary.take(240)))
    }

    private fun operationOf(kind: String): String = when (kind) {
        "tool" -> "execute_tool"
        "guard" -> "guard_check"
        "forge" -> "agent_forge"
        else -> kind
    }

    private fun attr(key: String, value: String): JSONObject =
        JSONObject().put("key", key).put("value", JSONObject().put("stringValue", value))

    fun hex(len: Int, seed: String): String {
        var h = -0x340d631b7bdddcdbL
        for (c in seed) {
            h = h xor c.code.toLong()
            h *= 0x100000001b3L
        }
        val one = java.lang.Long.toHexString(h).padStart(16, '0')
        val two = java.lang.Long.toHexString(h * 0x9e3779b97f4a7c15UL.toLong()).padStart(16, '0')
        return (one + two).takeLast(len)
    }
}
