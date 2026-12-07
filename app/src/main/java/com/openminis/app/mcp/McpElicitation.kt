package com.openminis.app.mcp

import org.json.JSONObject
import java.net.URI

/**
 * Client-side rules for `elicitation/create`.
 *
 * The spec forbids form mode from asking for passwords, API keys, access
 * tokens or payment credentials — a form answer passes through the client and
 * can land in the model context. Those interactions must use URL mode, whose
 * target host has to be shown to the user before navigation.
 */
object McpElicitation {

    enum class Action(val wire: String) {
        ACCEPT("accept"), DECLINE("decline"), CANCEL("cancel")
    }

    val SENSITIVE_FIELDS = listOf(
        "password", "passwd", "pwd", "api_key", "apikey", "access_token",
        "refresh_token", "secret", "credential", "private_key", "token",
        "payment", "card_number", "cvv", "otp", "bearer",
    )

    data class Decision(val allowed: Boolean, val reason: String, val host: String? = null)

    fun validateForm(schema: JSONObject?, message: String): Decision {
        val text = buildString {
            append(message.lowercase()).append(' ')
            append(schema?.optString("title", "").orEmpty().lowercase()).append(' ')
            append(schema?.optString("description", "").orEmpty().lowercase()).append(' ')
            val props = schema?.optJSONObject("properties")
            if (props != null) {
                val keys = props.keys()
                while (keys.hasNext()) append(keys.next().lowercase()).append(' ')
            }
        }
        for (field in SENSITIVE_FIELDS) {
            if (Regex("(?<![a-z])${Regex.escape(field)}(?![a-z])").containsMatchIn(text)) {
                return Decision(false, "form-mode-must-not-request-credentials")
            }
        }
        return Decision(true, "form-ok")
    }

    fun validateUrl(url: String): Decision {
        val uri = runCatching { URI(url) }.getOrNull()
            ?: return Decision(false, "malformed-url")
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase()
        if (scheme != "http" && scheme != "https" || host.isNullOrBlank()) {
            return Decision(false, "url-mode-requires-http-or-https")
        }
        return Decision(true, "url-ok", host)
    }

    fun actionOf(value: String?): Action? =
        Action.entries.firstOrNull { it.wire == value?.lowercase() }
}
