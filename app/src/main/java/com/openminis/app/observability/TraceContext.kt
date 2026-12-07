package com.openminis.app.observability

/**
 * W3C Trace Context, Level 1 (`00` format):
 * `00-<32 hex trace-id>-<16 hex parent-id>-<2 hex trace-flags>`.
 *
 * This is the identity that lets a turn, its model calls, tool calls, retries
 * and fallbacks be correlated by one id. `trace_id` is deliberately NOT an
 * account or session identity — it is a correlation pointer only (GenAI
 * semantic-convention guidance).
 */
data class TraceContext(
    val traceId: String,
    val spanId: String,
    val sampled: Boolean = true,
) {
    init {
        require(TraceIds.isTraceId(traceId)) { "invalid trace id: $traceId" }
        require(TraceIds.isSpanId(spanId)) { "invalid span id: $spanId" }
    }

    /** `00-...-01` when sampled, `00-...-00` otherwise. */
    fun toTraceparent(): String =
        "00-$traceId-$spanId-" + if (sampled) "01" else "00"

    /** A child keeps the trace identity and sampling decision, new span id. */
    fun child(): TraceContext = copy(spanId = TraceIds.newSpanId())

    fun withSampling(sampled: Boolean): TraceContext = copy(sampled = sampled)

    companion object {
        /** A fresh root context. */
        fun root(sampled: Boolean = true): TraceContext =
            TraceContext(TraceIds.newTraceId(), TraceIds.newSpanId(), sampled)

        /**
         * Strict parser. Accepts upper-case hex but normalises to lower case.
         * Rejects `ff`, all-zero ids, wrong widths and non-hex characters.
         */
        fun parseTraceparent(header: String?): TraceContext? {
            if (header == null) return null
            val parts = header.trim().split('-')
            if (parts.size != 4) return null
            val (version, trace, span, flags) = parts
            if (version != "00") return null // ff is explicitly invalid
            if (trace.length != 32 || span.length != 16 || flags.length != 2) return null
            val t = trace.lowercase()
            val s = span.lowercase()
            if (!TraceIds.isTraceId(t) || !TraceIds.isSpanId(s)) return null
            val f = flags.lowercase()
            if (!TraceIds.isHex(f, 2)) return null
            val value = f.toInt(16)
            return TraceContext(t, s, value and 0x01 == 0x01)
        }
    }
}
