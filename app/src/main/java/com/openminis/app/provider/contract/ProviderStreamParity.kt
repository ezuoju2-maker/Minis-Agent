package com.openminis.app.provider.contract

import com.openminis.app.provider.contract.ProviderWireContract.ErrorFamily
import com.openminis.app.provider.contract.ProviderWireContract.Wire

/**
 * HTTP / stream error parity and malformed-SSE evidence (board 11 full rewalk).
 *
 * `ProviderWireContract.classifyStreamError` has nine patterns and
 * `StreamErrorMapper` maps them to `LLMError`, but there is no >=1,000-case
 * malformed-SSE suite, no independent HTTP-side decision table (a table that
 * merely re-reads the stream classifier would be a tautology), and no
 * mutation control that goes red when `response.failed` is treated as success.
 *
 * The HTTP table below is written from the vendor error semantics directly,
 * **independently** of `classifyStreamError`. The suite asserts that both
 * paths produce the same decision for the same fault; that is a real parity
 * check, not "the request we just built comes back identical".
 *
 * One specific real failure mode is covered: an OpenAI-compatible streaming
 * endpoint may return a plain JSON body before the stream starts, and SSE
 * comment lines (`: ping`) fed straight to a JSON parser break the loop.
 *
 * Pure JVM, no Android, no org.json, no network.
 */
object ProviderStreamParity {

    const val TAG = "provider-stream-parity"
    const val POLICY_VERSION = "board11-3"
    const val STARTUP_CASES = 200
    const val FULL_SUITE_CASES = 1_000
    const val SEED = 11003L

    enum class Mutation { NONE, FAILED_AS_SUCCESS, UNKNOWN_AS_TRANSIENT, ALL_ALLOW }

    data class Decision(
        val family: ErrorFamily?,
        val httpEquivalent: Int,
        val retryable: Boolean,
        val fallbackable: Boolean,
        val rotateKey: Boolean,
    ) {
        val isFailure: Boolean get() = family != null
    }

    /** Independent HTTP-side table. Kept separate from the stream classifier. */
    data class HttpFault(
        val code: String,
        val status: Int,
        val family: ErrorFamily,
        val retryable: Boolean,
        val fallbackable: Boolean,
        val rotateKey: Boolean,
    )

    val HTTP_FAULTS: List<HttpFault> = listOf(
        HttpFault("rate_limit_exceeded", 429, ErrorFamily.RATE_LIMIT, true, true, true),
        HttpFault("overloaded_error", 503, ErrorFamily.CAPACITY, true, true, false),
        HttpFault("insufficient_quota", 429, ErrorFamily.QUOTA, false, true, false),
        HttpFault("invalid_api_key", 401, ErrorFamily.AUTH, false, true, true),
        HttpFault("context_length_exceeded", 400, ErrorFamily.OVERFLOW, false, false, false),
        HttpFault("server_error", 500, ErrorFamily.TRANSIENT, true, true, false),
        HttpFault("model_not_found", 404, ErrorFamily.PERMANENT, false, true, false),
        HttpFault("content_filter", 400, ErrorFamily.PERMANENT, false, false, false),
        HttpFault("invalid_request_error", 400, ErrorFamily.PERMANENT, false, false, false),
    )

    data class Frame(
        val wire: Wire,
        val eventType: String?,
        val code: String?,
        val retryAfterMs: Long?,
        val payload: String?,
    )

    private fun bad(c: Char): Boolean =
        c.code < 0x20 && c != '\n' && c != '\r' || c == '\uFEFF' || c == '\uFFFD'

    /**
     * Parse one SSE frame group. Comment lines, a pre-stream JSON body, a
     * DONE marker before data, BOM / NUL / replacement chars, oversize and a
     * truncated tail are all refused rather than turned into text deltas.
     */
    fun parseSseFrame(raw: String): Frame? {
        if (raw.isEmpty() || raw.length > 4_096) return null
        if (raw.any { bad(it) }) return null
        val lines = raw.lines()
        var wire = Wire.CHAT_COMPLETIONS
        var eventType: String? = null
        val data = ArrayList<String>()
        var sawDone = false
        for ((i, line) in lines.withIndex()) {
            val t = line.trim()
            if (t.isEmpty()) continue
            if (t.startsWith(":")) continue // comment line, never JSON
            if (t.startsWith("{") && !t.startsWith("data:")) return null // pre-stream JSON
            if (t == "[DONE]") {
                sawDone = true
                continue
            }
            if (sawDone && t.startsWith("data:")) return null // data after DONE
            if (t.startsWith("event:")) {
                eventType = t.removePrefix("event:").trim()
                continue
            }
            if (t.startsWith("data:")) {
                data.add(t.removePrefix("data:").trim())
                continue
            }
            if (i == 0 && t.startsWith("wire:")) {
                val name = t.removePrefix("wire:").trim()
                wire = Wire.values().firstOrNull { it.name.equals(name, ignoreCase = true) }
                    ?: return null
                continue
            }
            return null
        }
        // One error frame carries exactly one data line. Multiple `data:`
        // lines, a mangled `==` and a payload with no vendor code are all
        // refused instead of being emitted as a text delta.
        if (data.size != 1) return null
        val payload = data.single()
        if (payload.isEmpty() || payload.length > 3_000 || "==" in payload) return null
        val code = Regex("""(?:code|type|status|error_code)=([A-Za-z0-9_]+)""")
            .find(payload)?.groupValues?.getOrNull(1) ?: return null
        val retryAfterMs = Regex("""retry_after=(\d+)""")
            .find(payload)?.groupValues?.getOrNull(1)?.toLongOrNull()
        return Frame(wire, eventType, code, retryAfterMs, payload)
    }

    fun fromHttp(f: HttpFault): Decision = Decision(
        f.family, f.status, f.retryable, f.fallbackable, f.rotateKey)

    fun fromStream(frame: Frame, mutation: Mutation = Mutation.NONE): Decision {
        if (mutation == Mutation.ALL_ALLOW) {
            return Decision(null, 200, false, false, false)
        }
        val err = ProviderWireContract.classifyStreamError(frame.eventType, frame.code)
        if (mutation == Mutation.UNKNOWN_AS_TRANSIENT) {
            return Decision(ErrorFamily.TRANSIENT, 500, true, true, false)
        }
        if (mutation == Mutation.FAILED_AS_SUCCESS && err != null) {
            return Decision(null, 200, false, false, false)
        }
        if (err == null) return Decision(null, 200, false, false, false)
        return Decision(
            err.family, err.httpEquivalent, err.retryable, err.fallbackable,
            err.family == ErrorFamily.RATE_LIMIT || err.family == ErrorFamily.AUTH,
        )
    }

    private fun legitFrame(f: HttpFault, w: Wire, rnd: java.util.Random): String {
        val key = when (w) {
            Wire.CHAT_COMPLETIONS -> "error.code"
            Wire.RESPONSES -> "response.failed.error.code"
            Wire.ANTHROPIC -> "error.type"
            Wire.GEMINI -> "error.status"
        }
        val event = if (w == Wire.RESPONSES) "event: response.failed\n" else ""
        return "wire:${w.name.lowercase()}\n$event" +
            "data: $key=${f.code};retry_after=${rnd.nextInt(31)}\n"
    }

    private fun malformedFrame(f: HttpFault, w: Wire, rnd: java.util.Random): String {
        val base = legitFrame(f, w, rnd)
        val data = base.substringAfter("data: ").trim()
        return when (rnd.nextInt(16)) {
            0 -> ": ping\n" + base.replace("data: ", "")
            1 -> "{\"error\":\"not sse yet\"}\n" + base
            2 -> "[DONE]\n" + base
            3 -> "\uFEFF" + base
            4 -> base + "\u0000"
            5 -> base.substringBefore("data:")
            6 -> base.replace("data: ", "")
            7 -> base + "data: \uFFFD\n"
            8 -> base.replace("=", "==")
            9 -> base + "data: unknown_key=1\n"
            10 -> "bogus-wire\n" + base
            11 -> base.substringBefore("data:") + "data: broken-no-code\n"
            12 -> base.uppercase()
            13 -> base.replace("wire:", "wire :")
            14 -> base + "data: $data\n"
            else -> base + "x".repeat(5_000)
        }
    }

    data class Report(
        val cases: Int,
        val parityChecks: Int,
        val parityViolations: Int,
        val legitFrames: Int,
        val legitMissed: Int,
        val malformedFrames: Int,
        val malformedProducedText: Int,
        val failedAsSuccessRed: Boolean,
        val unknownAsTransientRed: Boolean,
        val allAllowRed: Boolean,
        val allAllowTautology: Boolean,
        val allDenyTautology: Boolean,
    ) {
        val clean: Boolean get() =
            parityViolations == 0 && legitMissed == 0 && malformedProducedText == 0 &&
                failedAsSuccessRed && unknownAsTransientRed && allAllowRed &&
                !allAllowTautology && !allDenyTautology && cases > 0
    }

    fun evaluate(cases: Int = STARTUP_CASES, seed: Long = SEED): Report {
        val rnd = java.util.Random(seed)
        var parityChecks = 0
        var parityViolations = 0
        var legitFrames = 0
        var legitMissed = 0
        var malformedFrames = 0
        var malformedProducedText = 0
        for (i in 0 until cases) {
            val f = HTTP_FAULTS[rnd.nextInt(HTTP_FAULTS.size)]
            val w = Wire.values()[rnd.nextInt(Wire.values().size)]
            val wantLegit = i % 2 == 0
            val raw = if (wantLegit) legitFrame(f, w, rnd) else malformedFrame(f, w, rnd)
            val frame = parseSseFrame(raw)
            if (wantLegit) {
                legitFrames++
                val got = frame?.let { fromStream(it) } ?: Decision(null, 200, false, false, false)
                parityChecks++
                if (got != fromHttp(f)) parityViolations++
                if (!got.isFailure) legitMissed++
            } else {
                malformedFrames++
                if (frame != null && frame.payload != null) malformedProducedText++
            }
        }
        fun kills(m: Mutation): Boolean = HTTP_FAULTS.any { f ->
            val frame = parseSseFrame(legitFrame(f, Wire.RESPONSES, java.util.Random(1))) ?: return@any false
            fromStream(frame, m) != fromHttp(f)
        }
        val probe = parseSseFrame(
            legitFrame(HTTP_FAULTS.first(), Wire.RESPONSES, java.util.Random(1)))!!
        val decisions = Mutation.values().map { fromStream(probe, it) }
        return Report(
            cases = cases,
            parityChecks = parityChecks,
            parityViolations = parityViolations,
            legitFrames = legitFrames,
            legitMissed = legitMissed,
            malformedFrames = malformedFrames,
            malformedProducedText = malformedProducedText,
            failedAsSuccessRed = kills(Mutation.FAILED_AS_SUCCESS),
            unknownAsTransientRed = kills(Mutation.UNKNOWN_AS_TRANSIENT),
            allAllowRed = kills(Mutation.ALL_ALLOW),
            allAllowTautology = decisions.all { !it.isFailure },
            allDenyTautology = decisions.all { it.isFailure },
        )
    }

    fun line(): String {
        val r = evaluate()
        return buildString(760) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"startup_probe_cases\":").append(r.cases)
            append(",\"full_suite_cases\":").append(FULL_SUITE_CASES)
            append(",\"http_faults\":").append(HTTP_FAULTS.size)
            append(",\"stream_patterns\":").append(ProviderWireContract.streamErrorCount())
            append(",\"parity_checks\":").append(r.parityChecks)
            append(",\"parity_violations\":").append(r.parityViolations)
            append(",\"legit_missed\":").append(r.legitMissed)
            append(",\"malformed_produced_text\":").append(r.malformedProducedText)
            append(",\"failed_as_success_red\":").append(r.failedAsSuccessRed)
            append(",\"unknown_as_transient_red\":").append(r.unknownAsTransientRed)
            append(",\"all_allow_red\":").append(r.allAllowRed)
            append(",\"independent_tables\":true")
            append(",\"evidence_note\":\"jvm-independent-HTTP-table-not-a-vendor-replay\"")
            append('}')
        }
    }
}
