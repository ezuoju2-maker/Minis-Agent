package com.openminis.app.observability

/**
 * A real span tree for one agent run.
 *
 * `TraceLog` is a flat ring of events; that is fine for "what happened", but it
 * cannot answer "which model call did this retry belong to" or "how many times
 * did this tool get retried before we fell back". The GenAI span model keeps
 * the parent explicit and hangs retries *under the span that was retried*,
 * with the parent carrying `retry_count` — retries become a query, not a
 * string search through a log.
 *
 * Everything here is pure JVM and bounded: attributes are redacted/capped by
 * [TraceRedaction], and the number of spans is capped by `maxSpans`.
 */
enum class SpanKind(val wire: String) {
    TURN("turn"),
    MODEL("model"),
    TOOL("tool"),
    RETRIEVAL("retrieval"),
    SANDBOX("sandbox"),
    RETRY("retry"),
    FALLBACK("fallback"),
    GUARD("guard"),
    APPROVAL("approval"),
    COMPACTION("compaction"),
    OTHER("other"),
}

enum class SpanStatus { UNSET, OK, ERROR }

data class SpanNote(
    val name: String,
    val atEpochMs: Long,
    val attributes: Map<String, String>,
)

data class RunSpan(
    val traceId: String,
    val spanId: String,
    val parentSpanId: String?,
    val name: String,
    val kind: SpanKind,
    val startEpochMs: Long,
    val endEpochMs: Long?,
    val status: SpanStatus,
    val errorType: String?,
    val attributes: Map<String, String>,
    val events: List<SpanNote>,
    val retryCount: Int,
    val seq: Long,
) {
    val durationMs: Long get() = (endEpochMs ?: startEpochMs) - startEpochMs
    val isRoot: Boolean get() = parentSpanId == null
}

class RunTrace(
    val traceId: String = TraceIds.newTraceId(),
    val sessionId: String = "",
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val maxSpans: Int = 4096,
) {
    private val lock = Any()
    private val spans = ArrayList<RunSpan>()
    private var nextSeq = 1L
    private var dropped = 0

    val size: Int get() = synchronized(lock) { spans.size }
    val droppedSpans: Int get() = synchronized(lock) { dropped }
    val lastSeq: Long get() = synchronized(lock) { nextSeq - 1 }

    fun context(): TraceContext = synchronized(lock) {
        TraceContext(traceId, spans.firstOrNull()?.spanId ?: TraceIds.newSpanId())
    }

    fun startSpan(
        name: String,
        kind: SpanKind,
        parent: SpanHandle? = null,
        attributes: Map<String, String> = emptyMap(),
        atEpochMs: Long = clock(),
    ): SpanHandle = synchronized(lock) {
        val seq = nextSeq++
        if (spans.size >= maxSpans) {
            dropped++
            return@synchronized SpanHandle(-1)
        }
        val span = RunSpan(
            traceId = traceId,
            spanId = TraceIds.newSpanId(),
            parentSpanId = parent?.spanId?.takeIf { it.isNotEmpty() },
            name = TraceRedaction.safeText(name).take(120),
            kind = kind,
            startEpochMs = atEpochMs,
            endEpochMs = null,
            status = SpanStatus.UNSET,
            errorType = null,
            attributes = TraceRedaction.attributes(attributes + mapOf("kind" to kind.wire)),
            events = emptyList(),
            retryCount = 0,
            seq = seq,
        )
        spans.add(span)
        SpanHandle(spans.size - 1)
    }

    /** Depth-first snapshot, still carrying explicit parent ids. */
    fun snapshot(): List<RunSpan> = synchronized(lock) { spans.toList() }

    fun roots(): List<RunSpan> = snapshot().filter { it.isRoot }

    fun childrenOf(spanId: String): List<RunSpan> = snapshot().filter { it.parentSpanId == spanId }

    fun toNdjson(): String = synchronized(lock) {
        val sb = StringBuilder()
        for (s in spans) {
            sb.append("{\"trace_id\":\"").append(esc(s.traceId)).append('"')
                .append(",\"span_id\":\"").append(esc(s.spanId)).append('"')
                .append(",\"parent_span_id\":")
                .append(if (s.parentSpanId == null) "null" else "\"" + esc(s.parentSpanId!!) + "\"")
                .append(",\"name\":\"").append(esc(s.name)).append('"')
                .append(",\"kind\":\"").append(s.kind.wire).append('"')
                .append(",\"start_epoch_ms\":").append(s.startEpochMs)
                .append(",\"end_epoch_ms\":").append(s.endEpochMs ?: "null")
                .append(",\"status\":\"").append(s.status.name).append('"')
                .append(",\"error_type\":")
                .append(if (s.errorType == null) "null" else "\"" + esc(s.errorType!!) + "\"")
                .append(",\"retry_count\":").append(s.retryCount)
                .append(",\"seq\":").append(s.seq)
                .append(",\"attributes\":{")
            var first = true
            for ((k, v) in s.attributes) {
                if (!first) sb.append(',')
                first = false
                sb.append('"').append(esc(k)).append("\":\"").append(esc(v)).append('"')
            }
            sb.append("}}\n")
        }
        sb.toString()
    }

    private fun mutate(index: Int, block: (RunSpan) -> RunSpan) {
        if (index < 0) {
            synchronized(lock) { dropped++ }
            return
        }
        synchronized(lock) {
            if (index < spans.size) spans[index] = block(spans[index])
        }
    }

    /** A handle whose methods are no-ops if the span budget was exhausted. */
    inner class SpanHandle internal constructor(private val index: Int) {
        val spanId: String = if (index >= 0) synchronized(lock) { spans[index].spanId } else ""

        fun succeed(
            attributes: Map<String, String> = emptyMap(),
            atEpochMs: Long = clock(),
        ): SpanHandle {
            mutate(index) { s ->
                s.copy(
                    endEpochMs = if (s.status == SpanStatus.ERROR) s.endEpochMs else maxOf(atEpochMs, s.startEpochMs),
                    status = if (s.status == SpanStatus.ERROR) SpanStatus.ERROR else SpanStatus.OK,
                    attributes = TraceRedaction.attributes(s.attributes + attributes),
                )
            }
            return this
        }

        fun fail(
            errorType: String,
            message: String = "",
            attributes: Map<String, String> = emptyMap(),
            atEpochMs: Long = clock(),
        ): SpanHandle {
            val type = TraceRedaction.safeText(errorType).take(64)
            mutate(index) { s ->
                s.copy(
                    endEpochMs = maxOf(atEpochMs, s.startEpochMs),
                    status = SpanStatus.ERROR,
                    errorType = type,
                    attributes = TraceRedaction.attributes(
                        s.attributes + attributes + mapOf("error_type" to type, "status" to "error"),
                    ),
                    events = s.events + SpanNote(
                        name = "exception",
                        atEpochMs = atEpochMs,
                        attributes = TraceRedaction.attributes(mapOf("exception.message" to message)),
                    ),
                )
            }
            return this
        }

        fun note(
            name: String,
            attributes: Map<String, String> = emptyMap(),
            atEpochMs: Long = clock(),
        ): SpanHandle {
            mutate(index) { s ->
                s.copy(
                    events = s.events + SpanNote(
                        name = TraceRedaction.safeText(name).take(64),
                        atEpochMs = atEpochMs,
                        attributes = TraceRedaction.attributes(attributes),
                    ),
                )
            }
            return this
        }

        fun child(
            name: String,
            kind: SpanKind,
            attributes: Map<String, String> = emptyMap(),
            atEpochMs: Long = clock(),
        ): SpanHandle = startSpan(name, kind, this, attributes, atEpochMs)

        /**
         * A retry is a child of the span that failed, never a sibling. The
         * parent's `retry_count` is the authoritative answer to "how many".
         */
        fun retry(reason: String = "", atEpochMs: Long = clock()): SpanHandle {
            val count = if (index >= 0) synchronized(lock) { spans[index].retryCount + 1 } else 0
            val h = startSpan(
                name = "retry $count",
                kind = SpanKind.RETRY,
                parent = this,
                attributes = mapOf("retry_count" to count.toString(), "error_type" to reason),
                atEpochMs = atEpochMs,
            )
            mutate(index) { it.copy(retryCount = count) }
            return h
        }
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
