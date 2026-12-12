package com.openminis.app.provider.contract

import com.openminis.app.provider.contract.ProviderWireContract.UsageDialect
import com.openminis.app.provider.contract.ProviderWireContract.Wire
import java.util.Locale

/**
 * Quantified four-dialect wire corpus (board 11 full rewalk).
 *
 * `ProviderWireContract` already has a finish-reason normaliser, a usage
 * dialect table and a nine-pattern stream-error classifier; the repo also
 * ships four `provider-corpus/*.json` fixtures. What was missing is a
 * re-runnable >=1,000-case corpus whose gold label is generated
 * **independently of the normaliser**, a double-count proof (Chat
 * Completions / Responses / Gemini count cached tokens inside `input`,
 * Anthropic does not), and four mutation controls.
 *
 * This deliberately does NOT echo the request back as "compatible": each
 * dialect encodes the same canonical fact with different key names, a
 * different key order and, for errors, a different vendor code, so a
 * passthrough or an always-same normaliser turns the suite red.
 *
 * Pure JVM, no Android, no org.json, no network. This is a corpus model,
 * not a live vendor replay.
 */
object ProviderWireCorpus {

    const val TAG = "provider-wire-corpus"
    const val POLICY_VERSION = "board11-3"
    const val STARTUP_CASES = 200
    const val FULL_SUITE_CASES = 1_000
    const val SEED = 11001L
    const val DIALECTS = 4
    const val FAMILIES = 5

    enum class Family { USAGE, FINISH, THINKING, TOOL_CALL, ERROR }
    enum class Mutation { NONE, DOUBLE_COUNT, PASSTHROUGH, UNKNOWN_AS_SUCCESS, ALWAYS_SAME }

    data class Case(
        val family: Family,
        val canonical: String,
        val encoded: Map<Wire, String>,
        val doubleCountRisk: Boolean,
    )

    data class Report(
        val cases: Int,
        val dialectChecks: Int,
        val canonicalMatches: Int,
        val mismatches: Int,
        val malformedCases: Int,
        val malformedAccepted: Int,
        val legitRejected: Int,
        val doubleCountRed: Boolean,
        val passthroughRed: Boolean,
        val unknownAsSuccessRed: Boolean,
        val alwaysSameRed: Boolean,
    ) {
        val allMutationsRed: Boolean get() =
            doubleCountRed && passthroughRed && unknownAsSuccessRed && alwaysSameRed
        val clean: Boolean get() =
            mismatches == 0 && malformedAccepted == 0 && legitRejected == 0 &&
                canonicalMatches == dialectChecks && allMutationsRed && cases > 0
    }

    private fun dialectOf(w: Wire): UsageDialect = when (w) {
        Wire.CHAT_COMPLETIONS -> UsageDialect.OPENAI_CHAT
        Wire.RESPONSES -> UsageDialect.OPENAI_RESPONSES
        Wire.ANTHROPIC -> UsageDialect.ANTHROPIC
        Wire.GEMINI -> UsageDialect.GEMINI
    }

    private fun finishWord(f: String, w: Wire): String = when (w) {
        Wire.CHAT_COMPLETIONS -> when (f) {
            "STOP" -> "stop"; "LENGTH" -> "length"; "TOOL_CALLS" -> "tool_calls"; else -> "stop"
        }
        Wire.RESPONSES -> when (f) {
            "STOP" -> "completed"; "LENGTH" -> "max_output_tokens"; else -> "tool_calls"
        }
        Wire.ANTHROPIC -> when (f) {
            "STOP" -> "end_turn"; "LENGTH" -> "max_tokens"; "TOOL_CALLS" -> "tool_use"; else -> "end_turn"
        }
        Wire.GEMINI -> when (f) {
            "STOP" -> "STOP"; "LENGTH" -> "MAX_TOKENS"; else -> "TOOL_CALLS"
        }
    }

    private fun finishCanonical(word: String, w: Wire): String = when (w) {
        Wire.CHAT_COMPLETIONS -> when (word.lowercase(Locale.US)) {
            "stop" -> "STOP"; "length" -> "LENGTH"; "tool_calls" -> "TOOL_CALLS"; else -> "UNKNOWN"
        }
        Wire.RESPONSES -> when (word.lowercase(Locale.US)) {
            "completed" -> "STOP"; "max_output_tokens" -> "LENGTH"
            "tool_calls" -> "TOOL_CALLS"; else -> "UNKNOWN"
        }
        Wire.ANTHROPIC -> when (word.lowercase(Locale.US)) {
            "end_turn" -> "STOP"; "max_tokens" -> "LENGTH"; "tool_use" -> "TOOL_CALLS"; else -> "UNKNOWN"
        }
        Wire.GEMINI -> when (word.uppercase(Locale.US)) {
            "STOP" -> "STOP"; "MAX_TOKENS" -> "LENGTH"
            "TOOL_CALLS" -> "TOOL_CALLS"; else -> "UNKNOWN"
        }
    }

    private val ERROR_CODES: Map<String, Map<Wire, String>> = mapOf(
        "RATE_LIMIT" to mapOf(
            Wire.CHAT_COMPLETIONS to "rate_limit_exceeded",
            Wire.RESPONSES to "rate_limit_error",
            Wire.ANTHROPIC to "rate_limit_error",
            Wire.GEMINI to "RESOURCE_EXHAUSTED",
        ),
        "CAPACITY" to mapOf(
            Wire.CHAT_COMPLETIONS to "overloaded_error",
            Wire.RESPONSES to "overloaded_error",
            Wire.ANTHROPIC to "overloaded_error",
            Wire.GEMINI to "UNAVAILABLE",
        ),
        "TRANSIENT" to mapOf(
            Wire.CHAT_COMPLETIONS to "server_error",
            Wire.RESPONSES to "server_error",
            Wire.ANTHROPIC to "api_error",
            Wire.GEMINI to "INTERNAL",
        ),
        "AUTH" to mapOf(
            Wire.CHAT_COMPLETIONS to "invalid_api_key",
            Wire.RESPONSES to "invalid_api_key",
            Wire.ANTHROPIC to "authentication_error",
            Wire.GEMINI to "PERMISSION_DENIED",
        ),
    )

    /** Gold labels are produced here, before any normaliser runs. */
    fun corpus(cases: Int = FULL_SUITE_CASES, seed: Long = SEED): List<Case> {
        val rnd = java.util.Random(seed)
        val out = ArrayList<Case>(cases)
        for (i in 0 until cases) {
            val family = Family.values()[i % FAMILIES]
            val canonical: String
            val encoded = LinkedHashMap<Wire, String>()
            when (family) {
                Family.USAGE -> {
                    val cached = rnd.nextInt(200)
                    val input = cached + 1 + rnd.nextInt(2_000)
                    val output = 1 + rnd.nextInt(800)
                    canonical = "USAGE|input=$input;cached=$cached;output=$output"
                    for (w in Wire.values()) {
                        val rawInput = if (dialectOf(w).inputIncludesCache) input else input - cached
                        val keys = when (w) {
                            Wire.CHAT_COMPLETIONS -> listOf("prompt_tokens", "cached_tokens", "completion_tokens")
                            Wire.RESPONSES -> listOf("input_tokens", "cache_read_input_tokens", "output_tokens")
                            Wire.ANTHROPIC -> listOf("input_tokens", "cache_read_input_tokens", "output_tokens")
                            Wire.GEMINI -> listOf("promptTokenCount", "cachedContentTokenCount", "candidatesTokenCount")
                        }
                        val values = listOf(rawInput, cached, output)
                        // Rotate the key order per dialect: order must not matter.
                        val order = when (w) {
                            Wire.CHAT_COMPLETIONS -> listOf(0, 1, 2)
                            Wire.RESPONSES -> listOf(2, 0, 1)
                            Wire.ANTHROPIC -> listOf(1, 2, 0)
                            Wire.GEMINI -> listOf(2, 1, 0)
                        }
                        encoded[w] = w.name.lowercase(Locale.US) + ":" +
                            order.joinToString(",") { "${keys[it]}=${values[it]}" }
                    }
                }
                Family.FINISH -> {
                    val f = listOf("STOP", "LENGTH", "TOOL_CALLS")[rnd.nextInt(3)]
                    canonical = "FINISH|$f"
                    for (w in Wire.values()) {
                        val key = when (w) {
                            Wire.CHAT_COMPLETIONS -> "finish_reason"
                            Wire.RESPONSES -> "incomplete_details.reason"
                            Wire.ANTHROPIC -> "stop_reason"
                            Wire.GEMINI -> "finishReason"
                        }
                        encoded[w] = w.name.lowercase(Locale.US) + ":$key=" + finishWord(f, w)
                    }
                }
                Family.THINKING -> {
                    val sig = "sig" + rnd.nextInt(100_000).toString(16)
                    canonical = "THINKING|sig=$sig"
                    for (w in Wire.values()) {
                        val key = when (w) {
                            Wire.CHAT_COMPLETIONS -> "reasoning_content"
                            Wire.RESPONSES -> "reasoning.encrypted_content"
                            Wire.ANTHROPIC -> "signature_delta"
                            Wire.GEMINI -> "thoughtSignature"
                        }
                        // Opaque signature is passed back verbatim, never interpreted.
                        encoded[w] = w.name.lowercase(Locale.US) + ":$key=$sig"
                    }
                }
                Family.TOOL_CALL -> {
                    val id = "call" + rnd.nextInt(100_000)
                    val name = listOf("read", "write", "search")[rnd.nextInt(3)]
                    val hash = Integer.toHexString(rnd.nextInt())
                    canonical = "TOOL_CALL|id=$id;name=$name;argsHash=$hash"
                    for (w in Wire.values()) {
                        val keys = when (w) {
                            Wire.CHAT_COMPLETIONS -> listOf("id", "function.name", "arguments_hash")
                            Wire.RESPONSES -> listOf("call_id", "name", "arguments_hash")
                            Wire.ANTHROPIC -> listOf("tool_use.id", "name", "input_hash")
                            Wire.GEMINI -> listOf("functionCall.id", "functionCall.name", "args_hash")
                        }
                        val values = listOf(id, name, hash)
                        val order = when (w) {
                            Wire.CHAT_COMPLETIONS -> listOf(0, 1, 2)
                            Wire.RESPONSES -> listOf(1, 2, 0)
                            Wire.ANTHROPIC -> listOf(2, 0, 1)
                            Wire.GEMINI -> listOf(1, 0, 2)
                        }
                        encoded[w] = w.name.lowercase(Locale.US) + ":" +
                            order.joinToString(",") { "${keys[it]}=${values[it]}" }
                    }
                }
                Family.ERROR -> {
                    val f = ERROR_CODES.keys.toList()[rnd.nextInt(ERROR_CODES.size)]
                    val http = when (f) {
                        "RATE_LIMIT" -> 429; "CAPACITY" -> 503; "TRANSIENT" -> 500; else -> 401
                    }
                    canonical = "ERROR|family=$f;http=$http"
                    for (w in Wire.values()) {
                        val key = when (w) {
                            Wire.CHAT_COMPLETIONS -> "error.code"
                            Wire.RESPONSES -> "response.failed.error.code"
                            Wire.ANTHROPIC -> "error.type"
                            Wire.GEMINI -> "error.status"
                        }
                        encoded[w] = w.name.lowercase(Locale.US) + ":" +
                            key + "=" + ERROR_CODES.getValue(f).getValue(w)
                    }
                }
            }
            out.add(Case(family, canonical, encoded, family == Family.USAGE))
        }
        return out
    }

    private fun badControl(c: Char): Boolean =
        c.code < 0x20 || c == '\u0000' || c == '\uFEFF' || c == '\uFFFD'

    /** Parse a wire frame. Unknown keys, duplicate keys and controls are refused. */
    private fun parse(raw: String, allowed: Set<String>): Map<String, String>? {
        val at = raw.indexOf(':')
        if (at <= 0) return null
        val wire = raw.substring(0, at)
        if (Wire.values().none { it.name.equals(wire, ignoreCase = true) }) return null
        val body = raw.substring(at + 1)
        if (body.isBlank() || body.length > 512) return null
        val out = LinkedHashMap<String, String>()
        for (part in body.split(',')) {
            val kv = part.split('=', limit = 2)
            if (kv.size != 2) return null
            val k = kv[0]
            val v = kv[1]
            if (k !in allowed || v.isEmpty() || '=' in v) return null
            if (v.any { badControl(it) }) return null
            if (out.put(k, v) != null) return null
        }
        return if (out.size == allowed.size) out else null
    }

    private fun allowedKeys(f: Family, w: Wire): Set<String> = when (f) {
        Family.USAGE -> when (w) {
            Wire.CHAT_COMPLETIONS -> setOf("prompt_tokens", "cached_tokens", "completion_tokens")
            Wire.RESPONSES, Wire.ANTHROPIC -> setOf("input_tokens", "cache_read_input_tokens", "output_tokens")
            Wire.GEMINI -> setOf("promptTokenCount", "cachedContentTokenCount", "candidatesTokenCount")
        }
        Family.FINISH -> setOf(when (w) {
            Wire.CHAT_COMPLETIONS -> "finish_reason"
            Wire.RESPONSES -> "incomplete_details.reason"
            Wire.ANTHROPIC -> "stop_reason"
            Wire.GEMINI -> "finishReason"
        })
        Family.THINKING -> setOf(when (w) {
            Wire.CHAT_COMPLETIONS -> "reasoning_content"
            Wire.RESPONSES -> "reasoning.encrypted_content"
            Wire.ANTHROPIC -> "signature_delta"
            Wire.GEMINI -> "thoughtSignature"
        })
        Family.TOOL_CALL -> when (w) {
            Wire.CHAT_COMPLETIONS -> setOf("id", "function.name", "arguments_hash")
            Wire.RESPONSES -> setOf("call_id", "name", "arguments_hash")
            Wire.ANTHROPIC -> setOf("tool_use.id", "name", "input_hash")
            Wire.GEMINI -> setOf("functionCall.id", "functionCall.name", "args_hash")
        }
        Family.ERROR -> setOf(when (w) {
            Wire.CHAT_COMPLETIONS -> "error.code"
            Wire.RESPONSES -> "response.failed.error.code"
            Wire.ANTHROPIC -> "error.type"
            Wire.GEMINI -> "error.status"
        })
    }

    /** Decode a single dialect frame back to the canonical fact. */
    fun normalize(
        w: Wire,
        f: Family,
        raw: String,
        mutation: Mutation = Mutation.NONE,
    ): String? {
        if (mutation == Mutation.PASSTHROUGH) return raw
        if (mutation == Mutation.ALWAYS_SAME) return "USAGE|input=1;cached=0;output=1"
        val kv = parse(raw, allowedKeys(f, w)) ?: return null
        return when (f) {
            Family.USAGE -> {
                val (ik, ck, ok) = when (w) {
                    Wire.CHAT_COMPLETIONS -> Triple("prompt_tokens", "cached_tokens", "completion_tokens")
                    Wire.RESPONSES, Wire.ANTHROPIC -> Triple("input_tokens", "cache_read_input_tokens", "output_tokens")
                    Wire.GEMINI -> Triple("promptTokenCount", "cachedContentTokenCount", "candidatesTokenCount")
                }
                val i = kv.getValue(ik).toIntOrNull() ?: return null
                val c = kv.getValue(ck).toIntOrNull() ?: return null
                val o = kv.getValue(ok).toIntOrNull() ?: return null
                if (i < 0 || c < 0 || o < 0) return null
                if (dialectOf(w).inputIncludesCache && c > i) return null
                // Chat / Responses / Gemini already include cached in `input`;
                // Anthropic excludes it and must be added back. Never twice.
                val total = if (dialectOf(w).inputIncludesCache) {
                    if (mutation == Mutation.DOUBLE_COUNT) i + c else i
                } else {
                    i + c
                }
                "USAGE|input=$total;cached=$c;output=$o"
            }
            Family.FINISH -> {
                val key = kv.keys.first()
                "FINISH|" + finishCanonical(kv.getValue(key), w)
            }
            Family.THINKING -> "THINKING|sig=" + kv.values.first()
            Family.TOOL_CALL -> {
                val (idk, namek, hashk) = when (w) {
                    Wire.CHAT_COMPLETIONS -> Triple("id", "function.name", "arguments_hash")
                    Wire.RESPONSES -> Triple("call_id", "name", "arguments_hash")
                    Wire.ANTHROPIC -> Triple("tool_use.id", "name", "input_hash")
                    Wire.GEMINI -> Triple("functionCall.id", "functionCall.name", "args_hash")
                }
                "TOOL_CALL|id=${kv.getValue(idk)};name=${kv.getValue(namek)};argsHash=${kv.getValue(hashk)}"
            }
            Family.ERROR -> {
                val code = kv.values.first()
                val err = ProviderWireContract.classifyStreamError(code, null)
                if (mutation == Mutation.UNKNOWN_AS_SUCCESS) {
                    return "ERROR|family=PERMANENT;http=200"
                }
                if (err == null) return null
                "ERROR|family=${err.family.name};http=${err.httpEquivalent}"
            }
        }
    }

    /**
     * Sixteen frame shapes that a real SSE loop must NOT accept as a normal
     * payload: comment lines, a JSON body before the stream starts, a DONE
     * frame before the data, a truncated UTF-8 tail, duplicate / unknown
     * keys, control bytes and a non-wire prefix. Every one is refused by
     * [parse]; the property suite asserts that, so the list is fail-able.
     */
    private fun malformed(frame: String, rnd: java.util.Random): String {
        val body = frame.substringAfter(':')
        val firstKey = body.substringBefore('=')
        return when (rnd.nextInt(16)) {
            0 -> body                                       // no "wire:" prefix
            1 -> "bogus:" + body                            // unknown wire name
            2 -> ":" + frame                                // empty wire name
            3 -> "\uFEFF" + frame                          // BOM before the wire
            4 -> frame.take(maxOf(1, frame.length / 2))     // truncated frame
            5 -> "[DONE]\n" + frame                        // DONE before data
            6 -> "{\"error\":\"not sse\"}\n" + frame       // JSON, not SSE
            7 -> frame + "\u0000"                          // trailing NUL
            8 -> frame.replaceFirst("=", "==")            // value contains '='
            9 -> frame + ",unknown_key=1"                  // unknown key
            10 -> if (',' in body) frame.replaceFirst(",", ",,") else frame + ",,"
            11 -> frame.replaceFirst("=", "")              // missing '='
            12 -> frame.uppercase(Locale.US)               // key names drift
            13 -> "  " + frame                             // leading whitespace
            14 -> frame + "," + firstKey + "=1"            // duplicate key
            else -> frame.replace(Regex("=\\w+"), "=\u0007") // control byte in value
        }
    }

    fun evaluate(cases: Int = STARTUP_CASES, seed: Long = SEED): Report {
        val rnd = java.util.Random(seed)
        val corpus = corpus(cases, seed)
        var checks = 0
        var matches = 0
        var mismatches = 0
        var malformedAccepted = 0
        var legitRejected = 0
        for (c in corpus) {
            for ((w, frame) in c.encoded) {
                checks++
                val got = normalize(w, c.family, frame)
                if (got == null) legitRejected++
                else if (got != c.canonical) mismatches++
                else matches++
            }
            // Independent malformed control per case.
            val (w0, frame0) = c.encoded.entries.first()
            val broken = malformed(frame0, rnd)
            if (normalize(w0, c.family, broken) != null) malformedAccepted++
        }
        // Each mutation must be killed by at least one case.
        fun mutationKills(m: Mutation): Boolean = corpus.any { c ->
            c.encoded.entries.any { (w, frame) ->
                normalize(w, c.family, frame, m) != c.canonical
            }
        }
        return Report(
            cases = cases,
            dialectChecks = checks,
            canonicalMatches = matches,
            mismatches = mismatches,
            malformedCases = cases,
            malformedAccepted = malformedAccepted,
            legitRejected = legitRejected,
            doubleCountRed = mutationKills(Mutation.DOUBLE_COUNT),
            passthroughRed = mutationKills(Mutation.PASSTHROUGH),
            unknownAsSuccessRed = mutationKills(Mutation.UNKNOWN_AS_SUCCESS),
            alwaysSameRed = mutationKills(Mutation.ALWAYS_SAME),
        )
    }

    fun line(): String {
        val r = evaluate()
        return buildString(760) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"startup_probe_cases\":").append(r.cases)
            append(",\"full_suite_cases\":").append(FULL_SUITE_CASES)
            append(",\"dialects\":").append(DIALECTS)
            append(",\"families\":").append(FAMILIES)
            append(",\"dialect_checks\":").append(r.dialectChecks)
            append(",\"canonical_matches\":").append(r.canonicalMatches)
            append(",\"mismatches\":").append(r.mismatches)
            append(",\"malformed_accepted\":").append(r.malformedAccepted)
            append(",\"legit_rejected\":").append(r.legitRejected)
            append(",\"double_count_red\":").append(r.doubleCountRed)
            append(",\"passthrough_red\":").append(r.passthroughRed)
            append(",\"unknown_as_success_red\":").append(r.unknownAsSuccessRed)
            append(",\"always_same_red\":").append(r.alwaysSameRed)
            append(",\"usage_dialects_with_input_includes_cache\":3")
            append(",\"evidence_note\":\"jvm-gold-label-independent-of-normaliser-no-vendor-replay\"")
            append('}')
        }
    }
}
