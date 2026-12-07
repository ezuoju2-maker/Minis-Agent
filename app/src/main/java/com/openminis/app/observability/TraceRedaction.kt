package com.openminis.app.observability

/**
 * One place that decides what may leave the device in a trace.
 *
 * GenAI spans are allowed to carry input/output messages, but those are the
 * most likely place for PII and secrets to leak into an eval dataset or a
 * local collector. The rule here: structured metadata is kept, free text is
 * redacted and bounded, and sensitive attribute keys never carry a value.
 */
object TraceRedaction {

    const val MAX_ATTRIBUTES = 32
    const val MAX_KEY_LENGTH = 64
    const val MAX_VALUE_LENGTH = 512

    /** Keys whose value is always dropped, whatever it contains. */
    val SENSITIVE_KEYS = setOf(
        "api_key", "apikey", "authorization", "password", "passwd", "pwd",
        "secret", "token", "access_token", "refresh_token", "private_key",
        "cookie", "set-cookie", "session_key", "credential", "credentials",
        "input.messages", "output.messages", "system_instructions",
        "gen_ai.input.messages", "gen_ai.output.messages",
    )

    /** Low-cardinality, non-sensitive metadata we deliberately keep. */
    val SAFE_KEYS = setOf(
        "trace_id", "span_id", "parent_span_id", "turn", "seq", "retry_count",
        "tool_name", "model", "provider", "status", "error_type", "http_status",
        "duration_ms", "start_epoch_ms", "end_epoch_ms", "input_tokens",
        "output_tokens", "cache_read_tokens", "cache_write_tokens",
        "reasoning_tokens", "finish_reason", "stop_reason", "wire",
        "operation_name", "kind", "sampled", "session_id",
    )

    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val PHONE = Regex("(?<!\\d)(?:\\+?\\d{1,3}[ -]?)?1[3-9]\\d{9}(?!\\d)|(?<!\\d)\\+?\\d{10,15}(?!\\d)")
    private val BEARER = Regex("(?i)bearer\\s+\\S+")
    private val SECRET_TOKEN = Regex("(?i)\\b(?:sk-[A-Za-z0-9_\\-]{8,}|gh[pousr]_[A-Za-z0-9]{12,}|github_pat_[A-Za-z0-9_]{20,}|AKIA[0-9A-Z]{12,})\\b")
    private val KEY_VALUE = Regex("(?i)\\b(api[_-]?key|token|secret|password|authorization|passwd)\\b\\s*[=:]\\s*[^\\s,;\"']+")
    private val LONG_BLOB = Regex("\\S{96,}")

    fun redact(text: String): String {
        var s = BEARER.replace(text, "Bearer <redacted>")
        s = SECRET_TOKEN.replace(s, "<secret>")
        s = KEY_VALUE.replace(s) { m -> "${m.groupValues[1]}=<redacted>" }
        s = EMAIL.replace(s, "<email>")
        s = PHONE.replace(s, "<phone>")
        s = LONG_BLOB.replace(s, "<blob>")
        return s.take(MAX_VALUE_LENGTH)
    }

    fun isSensitiveKey(key: String): Boolean {
        val k = key.trim().lowercase()
        return k in SENSITIVE_KEYS || SENSITIVE_KEYS.any { k.endsWith(".$it") } ||
            k.contains("password") || k.contains("secret") || k.contains("credential")
    }

    /**
     * Bounded, ordered attribute map: sensitive keys are dropped (not masked —
     * a masked value still teaches an attacker the key exists), free text is
     * redacted, and the whole map is capped so a runaway tool cannot grow a
     * span without limit.
     */
    fun attributes(pairs: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>(minOf(pairs.size, MAX_ATTRIBUTES))
        for ((k, v) in pairs) {
            if (out.size >= MAX_ATTRIBUTES) break
            val key = k.take(MAX_KEY_LENGTH).lowercase()
            if (key.isEmpty() || isSensitiveKey(key)) continue
            val value = if (key in SAFE_KEYS) v.take(MAX_VALUE_LENGTH) else redact(v)
            out[key] = value
        }
        return out
    }

    /** Single NDJSON-safe value, for fields that are not attributes. */
    fun safeText(text: String): String = redact(text)
        .replace('\n', ' ').replace('\r', ' ').replace('\t', ' ')
}
