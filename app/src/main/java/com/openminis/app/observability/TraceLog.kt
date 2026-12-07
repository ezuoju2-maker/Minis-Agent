package com.openminis.app.observability

data class TraceEvent(
    val seq: Long,
    val turn: Int,
    val kind: String,
    val name: String,
    val durationMs: Long,
    val ok: Boolean,
    val summary: String,
)

class TraceLog(
    private val maxEvents: Int = 2000,
    private val summaryLimit: Int = 240,
) {

    private val lock = Any()
    private val events = ArrayList<TraceEvent>()
    private var nextSeq = 1L

    /** 主落盘钩子：每条事件同步交给调用方（写 JSONL），异常不得影响主流程。 */
    @Volatile
    private var sink: ((TraceEvent) -> Unit)? = null

    /**
     * Independent observers. `setSink` is a single replaceable slot (the
     * events.jsonl writer owns it), but live instrumentation must not be
     * evicted when a second ViewModel reinstalls that slot. Board 11.
     */
    private var observers: List<(TraceEvent) -> Unit> = emptyList()

    fun setSink(f: ((TraceEvent) -> Unit)?) { sink = f }

    fun addSink(f: (TraceEvent) -> Unit) = synchronized(lock) {
        observers = observers + f
    }

    private fun dispatch(e: TraceEvent) {
        runCatching { sink?.invoke(e) }
        for (observer in observers) runCatching { observer(e) }
    }

    val size: Int get() = synchronized(lock) { events.size }
    val lastSeq: Long get() = synchronized(lock) { nextSeq - 1 }

    fun emit(
        turn: Int,
        kind: String,
        name: String,
        durationMs: Long,
        ok: Boolean,
        summary: String = "",
    ): TraceEvent = synchronized(lock) {
        val e = TraceEvent(
            nextSeq++,
            turn,
            sanitize(kind, 32),
            sanitize(name, 64),
            maxOf(0L, durationMs),
            ok,
            clip(summary),
        )
        events.add(e)
        while (events.size > maxEvents) events.removeAt(0)
        dispatch(e)
        e
    }

    fun since(seq: Long): List<TraceEvent> = synchronized(lock) { events.filter { it.seq > seq } }

    fun ofTurn(turn: Int): List<TraceEvent> = synchronized(lock) { events.filter { it.turn == turn } }

    fun failures(): List<TraceEvent> = synchronized(lock) { events.filter { !it.ok } }

    fun toNdjson(): String = synchronized(lock) {
        val sb = StringBuilder()
        for (e in events) {
            sb.append("{\"seq\":").append(e.seq)
                .append(",\"turn\":").append(e.turn)
                .append(",\"kind\":\"").append(escape(e.kind))
                .append("\",\"name\":\"").append(escape(e.name))
                .append("\",\"durationMs\":").append(e.durationMs)
                .append(",\"ok\":").append(e.ok)
                .append(",\"summary\":\"").append(escape(e.summary))
                .append("\"}\n")
        }
        sb.toString()
    }

    fun clear() = synchronized(lock) { events.clear() }

    private fun clip(text: String): String {
        val flat = text.replace('\n', ' ').replace('\r', ' ').replace(Regex("\\s+"), " ").trim()
        return if (flat.length <= summaryLimit) flat else flat.take(summaryLimit - 1) + "…"
    }

    private fun sanitize(text: String, limit: Int): String =
        text.replace('\n', ' ').replace('\r', ' ').trim().let { if (it.length <= limit) it else it.take(limit) }

    private fun escape(text: String): String {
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

    /**
     * Lift the flat event ring into a real span tree without changing a single
     * existing event: one TURN span per turn, each event as its child, with
     * the recorded duration turned into non-overlapping start/end timestamps.
     *
     * This is the migration bridge — the ViewModel can keep calling `record()`
     * while exporters move to `parentSpanId`-aware traces.
     */
    fun toRunTrace(
        sessionId: String,
        baseEpochMs: Long = System.currentTimeMillis(),
    ): RunTrace = synchronized(lock) {
        val snapshot = events.toList()
        val trace = RunTrace(
            traceId = TraceIds.forSession(sessionId),
            sessionId = sessionId,
            clock = { baseEpochMs },
        )
        val turns = LinkedHashMap<Int, RunTrace.SpanHandle>()
        var cursor = baseEpochMs
        for (e in snapshot) {
            val turn = turns.getOrPut(e.turn) {
                trace.startSpan(
                    name = "turn ${e.turn}",
                    kind = SpanKind.TURN,
                    attributes = mapOf("turn" to e.turn.toString(), "session_id" to sessionId),
                    atEpochMs = cursor,
                )
            }
            val kind = spanKindOf(e.kind)
            val h = trace.startSpan(
                name = "${e.kind} ${e.name}",
                kind = kind,
                parent = turn,
                attributes = buildMap {
                    put("seq", e.seq.toString())
                    put("turn", e.turn.toString())
                    put("duration_ms", e.durationMs.toString())
                    if (kind == SpanKind.TOOL) put("tool_name", e.name)
                    if (e.summary.isNotBlank()) put("minis.summary", e.summary)
                },
                atEpochMs = cursor,
            )
            cursor += e.durationMs
            if (e.ok) {
                h.succeed(atEpochMs = cursor)
            } else {
                h.fail(errorType = errorTypeOf(e.kind), message = e.summary, atEpochMs = cursor)
            }
        }
        val end = cursor
        turns.values.forEach { it.succeed(attributes = mapOf("end_epoch_ms" to end.toString()), atEpochMs = end) }
        trace
    }

    /** OTLP JSON with real parent/child spans, for the log export screen. */
    fun exportOtlpRunJson(
        sessionId: String,
        baseEpochMs: Long = System.currentTimeMillis(),
    ): String = com.openminis.app.observability.otlp.OtlpTrace.toOtlpJson(
        toRunTrace(sessionId, baseEpochMs).snapshot(),
    )

    companion object {
        /**
         * Shared builder for the legacy exporter. Kept in the companion so
         * `OtlpTrace.fromLegacyEvents` can reuse exactly the same turn logic.
         */
        fun buildLegacySpans(
            events: List<TraceEvent>,
            sessionId: String,
            baseEpochMs: Long,
        ): List<RunSpan> {
            return TraceLog(maxEvents = events.size.coerceAtLeast(1))
                .let { log ->
                    events.forEach { e ->
                        log.emit(e.turn, e.kind, e.name, e.durationMs, e.ok, e.summary)
                    }
                    log.toRunTrace(sessionId, baseEpochMs).snapshot()
                }
        }

        val shared = TraceLog()

        private val liveLock = Any()

        @Volatile
        private var liveCollector: RunTraceCollector? = null
        private var liveSinkInstalled = false

        /**
         * Install (or replace) the session's live collector. The observer is
         * added to `shared` exactly once, so reinstalling the JSONL sink with
         * `setSink()` cannot detach it.
         */
        fun installLiveCollector(collector: RunTraceCollector): RunTraceCollector =
            synchronized(liveLock) {
                liveCollector = collector
                if (!liveSinkInstalled) {
                    liveSinkInstalled = true
                    shared.addSink { e -> liveCollector?.onEvent(e) }
                }
                collector
            }

        fun liveCollector(): RunTraceCollector? = liveCollector

        fun noteLiveUsage(tokens: TokenUsage) {
            liveCollector?.onUsage(tokens)
        }

        /** Opt-in export of the live tree; null when no collector is installed. */
        fun exportLiveOtlpJson(): String? = liveCollector?.otlpJson()

        fun record(kind: String, name: String, durationMs: Long, ok: Boolean, summary: String = ""): TraceEvent =
            shared.emit(0, kind, name, durationMs, ok, summary)

        fun exportNdjson(): String = shared.toNdjson()

        fun exportOtlpJson(sessionId: String, baseEpochMs: Long = System.currentTimeMillis()): String =
            com.openminis.app.observability.otlp.OtlpTrace.toOtlpJson(shared.since(0), sessionId, baseEpochMs)
        fun spanKindOf(kind: String): SpanKind = when (kind.lowercase()) {
            "tool" -> SpanKind.TOOL
            "model", "llm", "provider", "forge" -> SpanKind.MODEL
            "guard" -> SpanKind.GUARD
            "approval" -> SpanKind.APPROVAL
            "retrieval", "memory", "recall" -> SpanKind.RETRIEVAL
            "sandbox", "shell", "exec" -> SpanKind.SANDBOX
            "retry" -> SpanKind.RETRY
            "fallback" -> SpanKind.FALLBACK
            "compaction", "compact", "context" -> SpanKind.COMPACTION
            "turn" -> SpanKind.TURN
            else -> SpanKind.OTHER
        }

        fun errorTypeOf(kind: String): String = when (kind.lowercase()) {
            "tool" -> "tool_error"
            "guard" -> "guard_denied"
            "approval" -> "approval_denied"
            "sandbox", "shell", "exec" -> "sandbox_error"
            else -> "${kind}_error"
        }

    }
}
