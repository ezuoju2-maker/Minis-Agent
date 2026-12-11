package com.openminis.app.mcp

import org.json.JSONObject

/**
 * Client side of the 2026-07-28 Multi Round-Trip Request (MRTR) pattern.
 *
 * A modern server can no longer push `sampling/createMessage`, `roots/list` or
 * `elicitation/create` at us mid-call. Instead it returns
 * `resultType: "input_required"` with `inputRequests` and an opaque
 * `requestState`; the client retries the ORIGINAL request with
 * `inputResponses` and a NEW request id. Servers from every earlier era omit
 * `resultType`, which MUST be treated as `complete`.
 *
 * This object is a parser plus a policy gate, not a transport:
 *  - unknown `resultType` is fail-closed, not "best effort ignored";
 *  - a bounded number of rounds prevents an infinite interactive loop;
 *  - form-mode elicitation asking for credentials is refused (URL mode shows
 *    its host instead), reusing [McpElicitation];
 *  - `requestState` and the user's answers never appear in the audit line;
 *  - a retry is never an automatic replay of a non-idempotent `tools/call`.
 *
 * Pure JVM: no Android, no network, no persistent state.
 */
object McpRoundTrip {

    const val TAG = "mcp-roundtrip"
    const val MAX_ROUNDS = 3
    const val STATE_META = "io.modelcontextprotocol/requestState"

    val REQUEST_KINDS: Set<String> = setOf(
        "elicitation/create", "sampling/createMessage", "roots/list"
    )

    enum class Kind(val wire: String) {
        COMPLETE("complete"),
        INPUT_REQUIRED("input_required"),
        TASK("task"),
        UNKNOWN("unknown")
    }

    data class InputRequest(val id: String, val kind: String, val params: JSONObject)

    data class Verdict(
        val kind: Kind,
        val requests: List<InputRequest>,
        val requestState: String?,
        val reason: String
    )

    data class Decision(val allowed: Boolean, val reason: String, val host: String? = null)

    /** Parse one JSON-RPC result. Missing `resultType` is an earlier-era server. */
    fun parse(result: JSONObject?): Verdict {
        if (result == null) return Verdict(Kind.UNKNOWN, emptyList(), null, "missing-result")
        val type = result.optString("resultType", "")
        if (type.isEmpty()) {
            return Verdict(Kind.COMPLETE, emptyList(), null, "legacy-omitted-result-type")
        }
        return when (type) {
            "complete" -> Verdict(Kind.COMPLETE, emptyList(), null, "complete")
            "task" -> Verdict(
                Kind.TASK, emptyList(),
                result.optString("requestState", "").ifBlank { null },
                "task-handle-poll-tasks-get"
            )
            "input_required" -> {
                val state = result.optString("requestState", "").ifBlank { null }
                val arr = result.optJSONArray("inputRequests")
                val out = ArrayList<InputRequest>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val kind = item.optString("kind", "").ifBlank {
                            item.optString("method", "")
                        }
                        val id = item.optString("id", "r$i")
                        val params = item.optJSONObject("params") ?: JSONObject()
                        out.add(InputRequest(id, kind, params))
                    }
                }
                Verdict(Kind.INPUT_REQUIRED, out, state, "input-required")
            }
            else -> Verdict(Kind.UNKNOWN, emptyList(), null, "unknown-result-type")
        }
    }

    /**
     * Whether we may issue the retry. `round` is how many retries already
     * happened for this call. A human decision is mandatory: MRTR is exactly
     * the channel a malicious server would use to ask for secrets.
     */
    fun decide(
        verdict: Verdict,
        round: Int,
        humanApproved: Boolean,
        headless: Boolean
    ): Decision {
        when (verdict.kind) {
            Kind.UNKNOWN -> return Decision(false, "unknown-result-type-fail-closed")
            Kind.COMPLETE -> return Decision(true, "complete")
            Kind.TASK -> return Decision(true, "task-handle-poll-tasks-get")
            Kind.INPUT_REQUIRED -> Unit
        }
        if (round >= MAX_ROUNDS) return Decision(false, "round-limit-exceeded")
        if (verdict.requests.isEmpty()) return Decision(false, "input-required-without-requests")
        var urlHost: String? = null
        for (request in verdict.requests) {
            if (request.kind !in REQUEST_KINDS) {
                return Decision(false, "unsupported-input-request-kind")
            }
            if (request.kind == "elicitation/create") {
                val mode = request.params.optString("mode", "form")
                if (mode == "url") {
                    val url = request.params.optString("url", "")
                    val urlDecision = McpElicitation.validateUrl(url)
                    if (!urlDecision.allowed) return Decision(false, urlDecision.reason)
                    urlHost = urlDecision.host
                    continue
                }
                val formDecision = McpElicitation.validateForm(
                    request.params.optJSONObject("requestedSchema"),
                    request.params.optString("message", "")
                )
                if (!formDecision.allowed) return Decision(false, formDecision.reason)
            }
        }
        // URL mode is not an exemption from the human step: showing the host
        // is an additional requirement, not a substitute for approval.
        if (headless || !humanApproved) {
            return Decision(false, "mrtr-requires-human-approval")
        }
        return if (urlHost != null) {
            Decision(true, "url-mode-host-must-be-shown", urlHost)
        } else {
            Decision(true, "mrtr-approved-new-request-id-required")
        }
    }

    /**
     * Build the retry params: the original call, plus `inputResponses` and the
     * opaque `requestState` in `_meta`. The caller MUST assign a fresh JSON-RPC
     * id; reusing the old id would look like a duplicate response.
     */
    fun retryParams(
        original: JSONObject,
        responses: Map<String, Any>,
        requestState: String?
    ): JSONObject {
        val out = JSONObject(original.toString())
        val meta = out.optJSONObject("_meta") ?: JSONObject()
        if (requestState != null) meta.put(STATE_META, requestState)
        out.put("_meta", meta)
        val answers = JSONObject()
        for ((key, value) in responses) answers.put(key, value)
        out.put("inputResponses", answers)
        return out
    }

    /** One bounded NDJSON line. Never writes requestState, answers or text. */
    fun line(method: String, round: Int, verdict: Verdict, decision: Decision): String =
        buildString(240) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"method\":\"").append(esc(method.take(64))).append('"')
            append(",\"round\":").append(round)
            append(",\"result_type\":\"").append(verdict.kind.wire).append('"')
            append(",\"input_requests\":").append(verdict.requests.size)
            append(",\"has_opaque_state\":").append(verdict.requestState != null)
            append(",\"allowed\":").append(decision.allowed)
            append(",\"reason\":\"").append(esc(decision.reason)).append('"')
            append(",\"new_request_id_required\":true")
            append(",\"security_boundary\":false")
            append('}')
        }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
