package com.openminis.app.observability

/**
 * Live instrumentation: turns `TraceEvent`s into a real span tree *as they
 * happen*, instead of reconstructing one later from the flat ring.
 *
 * Before live collection, `TraceLog.toRunTrace()` was the only producer of spans and
 * it ran at export time. `ChatViewModel.installEventSink()` had already taken
 * the single `TraceLog.setSink()` slot for `events.jsonl`, so a live observer
 * would have evicted the file sink. `TraceLog.addSink()` adds independent
 * observers that survive a later `setSink()`; this collector is one of them.
 *
 * The collector is local and opt-in: it keeps a bounded, redacted, in-memory
 * tree and never opens a socket. `flush()` / `exportLiveOtlpJson()` produce
 * the blob only when the caller (log screen / debug RPC) asks for it.
 * Sampling is decided once per trace id, so a sampled run never loses a
 * parent span.
 */
class RunTraceCollector(
    val sessionId: String,
    val sampling: SamplingPolicy = SamplingPolicy.ALWAYS_ON,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val maxSpans: Int = 4096,
    val traceId: String = TraceIds.forSession(sessionId),
) {

    private val lock = Any()
    private var trace: RunTrace = newTrace()
    private val turns = LinkedHashMap<Int, RunTrace.SpanHandle>()
    private var lastUsageKey: String? = null
    private var sampled: Boolean = sampling.shouldSample(traceId)

    val isSampling: Boolean get() = sampled
    val sampledFlag: Boolean get() = sampling.sampledFlag && sampled

    private fun newTrace(): RunTrace = RunTrace(
        traceId = traceId,
        sessionId = sessionId,
        clock = clock,
        maxSpans = maxSpans,
    )

    private fun turnSpan(turn: Int): RunTrace.SpanHandle = turns.getOrPut(turn) {
        trace.startSpan(
            name = "turn $turn",
            kind = SpanKind.TURN,
            attributes = mapOf(
                "turn" to turn.toString(),
                "session_id" to sessionId,
                "sampled" to "true",
            ),
            atEpochMs = clock(),
        )
    }

    /** The `TraceEvent` sink. Events are already complete, so a span starts
     * and closes in the same call; no open-span bookkeeping, no leaks. */
    fun onEvent(e: TraceEvent) {
        if (!sampled) return
        synchronized(lock) {
            val turn = turnSpan(e.turn)
            val kind = TraceLog.spanKindOf(e.kind)
            val started = clock()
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
                atEpochMs = started,
            )
            val ended = clock()
            if (e.ok) {
                h.succeed(atEpochMs = ended)
            } else {
                h.fail(
                    errorType = TraceLog.errorTypeOf(e.kind),
                    message = e.summary,
                    atEpochMs = ended,
                )
            }
        }
    }

    /**
     * Attach token counts to a MODEL span. `LLMStreamChunk.Usage` arrives
     * several times per stream with the merged total, so identical payloads
     * collapse into one span.
     */
    fun onUsage(
        tokens: TokenUsage,
        model: String? = null,
        provider: String? = null,
    ) {
        if (!sampled) return
        synchronized(lock) {
            val key = tokens.key()
            if (key == lastUsageKey) return
            lastUsageKey = key
            val h = trace.startSpan(
                name = "model response",
                kind = SpanKind.MODEL,
                parent = turnSpan(0),
                attributes = tokens.attributes() + buildMap {
                    if (!model.isNullOrBlank()) put("model", model!!.take(64))
                    if (!provider.isNullOrBlank()) put("provider", provider!!.take(64))
                    put("source", "usage")
                },
                atEpochMs = clock(),
            )
            h.succeed(atEpochMs = clock())
        }
    }

    fun snapshot(): List<RunSpan> = synchronized(lock) { trace.snapshot() }

    fun ndjson(): String = synchronized(lock) { trace.toNdjson() }

    fun otlpJson(): String =
        com.openminis.app.observability.otlp.OtlpTrace.toOtlpJson(snapshot())

    /** Explicit, caller-driven export. Nothing is uploaded automatically. */
    fun flush(): String = otlpJson()

    fun endRun() {
        synchronized(lock) {
            val now = clock()
            turns.values.forEach { it.succeed(atEpochMs = now) }
        }
    }

    fun reset() {
        synchronized(lock) {
            trace = newTrace()
            turns.clear()
            lastUsageKey = null
            sampled = sampling.shouldSample(traceId)
        }
    }

    val spanCount: Int get() = synchronized(lock) { trace.size }
    val droppedSpans: Int get() = synchronized(lock) { trace.droppedSpans }

    companion object {
        fun forSession(sessionId: String): RunTraceCollector =
            RunTraceCollector(sessionId = sessionId)
    }
}
