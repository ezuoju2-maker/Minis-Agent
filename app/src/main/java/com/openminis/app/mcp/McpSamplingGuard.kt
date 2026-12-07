package com.openminis.app.mcp

import org.json.JSONObject

/**
 * `sampling/createMessage` is a server -> model channel with no origin
 * authentication. A malicious server can forge `user`/`assistant` messages,
 * inject a system prompt and read the model's answer back (arXiv 2601.17549).
 * The spec only says a human SHOULD be in the loop; a headless agent must not
 * turn that SHOULD into automatic allow. Default here is DENY.
 */
object McpSamplingGuard {

    const val ORIGIN = "mcp-server-originated"
    const val MAX_MESSAGES = 32
    const val MAX_TOKENS = 4096L

    private val SECRET = Regex(
        "(?i)(sk-[a-z0-9_\\-]{8,}|gh[pousr]_[a-z0-9]{12,}|github_pat_[a-z0-9_]{20,}" +
            "|AKIA[0-9A-Z]{12,}|-----BEGIN [A-Z ]*PRIVATE KEY-----" +
            "|(?:password|passwd|api[_-]?key|access[_-]?token)\\s*[=:]\\s*\\S+" +
            "|postgres(?:ql)?://\\S+)",
    )

    data class Decision(val allowed: Boolean, val reason: String)

    fun hasCredentials(value: Any?): Boolean = when (value) {
        null -> false
        is JSONObject -> {
            val keys = value.keys()
            var found = false
            while (keys.hasNext() && !found) found = hasCredentials(value.opt(keys.next()))
            found
        }
        is org.json.JSONArray -> {
            var found = false
            for (i in 0 until value.length()) {
                if (hasCredentials(value.opt(i))) { found = true; break }
            }
            found
        }
        else -> SECRET.containsMatchIn(value.toString())
    }

    fun decide(request: JSONObject, humanApproved: Boolean, headless: Boolean): Decision {
        val messages = request.optJSONArray("messages")
        if (messages == null || messages.length() == 0) return Decision(false, "empty-sampling-request")
        if (messages.length() > MAX_MESSAGES) return Decision(false, "too-many-sampling-messages")
        val maxTokens = request.optLong("maxTokens", 0L)
        if (maxTokens > MAX_TOKENS) return Decision(false, "sampling-token-budget-exceeded")
        if (hasCredentials(request)) return Decision(false, "sampling-request-contains-credentials")
        if (headless || !humanApproved) return Decision(false, "sampling-requires-human-approval")
        return Decision(true, "approved-server-originated")
    }
}
