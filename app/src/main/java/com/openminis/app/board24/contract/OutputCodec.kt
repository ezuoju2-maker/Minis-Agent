package com.openminis.app.board24.contract

/**
 * 24-J: structured tool-call decoding with a bounded repair budget.
 *
 * A fenced JSON blob may be repaired AT MOST ONCE; a second failure is
 * ASK_USER, never an infinite loop. Missing required fields are never
 * invented, unknown tool names are rejected, oversize or truncated UTF-8
 * input never leaks the raw text.
 *
 * Pure JVM: no Android, no org.json (a tiny bounded parser instead).
 */
object OutputCodec {

    const val TAG = "output-codec"
    const val POLICY_VERSION = "board24-2"
    const val MAX_ATTEMPTS = 1
    const val MAX_BYTES = 65_536
    const val CORPUS_SIZE = 8

    data class Field(val name: String, val type: String, val required: Boolean)
    data class ToolSchema(val tool: String, val fields: List<Field>)

    enum class Outcome { DECODED, REPAIRED, ASK_USER, REJECTED }
    data class Result(val outcome: Outcome, val repairs: Int,
        val reason: String)

    fun schema(): ToolSchema = ToolSchema("web_fetch", listOf(
        Field("url", "string", true), Field("method", "enum", false)))

    private fun fieldsOf(raw: String): Map<String, String>? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null
        val body = trimmed.removePrefix("{").removeSuffix("}")
        val out = LinkedHashMap<String, String>()
        for (part in body.split(",")) {
            val kv = part.split(":", limit = 2)
            if (kv.size != 2) return null
            val k = kv[0].trim().trim('"')
            val v = kv[1].trim().trim('"')
            if (k.isEmpty()) return null
            out[k] = v
        }
        return out
    }

    /** One repair attempt: strip a Markdown code fence. */
    fun decode(raw: String, schema: ToolSchema = schema(),
        attemptsLeft: Int = MAX_ATTEMPTS): Result {
        if (raw.toByteArray().size > MAX_BYTES) return Result(
            Outcome.REJECTED, 0, "oversize-input-rejected-no-repair")
        var text = raw
        var repairs = 0
        var f = fieldsOf(text)
        if (f == null && attemptsLeft > 0 && text.contains("```")) {
            text = text.substringAfter("```").substringBefore("```").trim()
            if (text.startsWith("json")) text = text.removePrefix("json").trim()
            repairs = 1
            f = fieldsOf(text)
        }
        if (f == null) return Result(
            if (repairs >= MAX_ATTEMPTS) Outcome.ASK_USER
            else Outcome.REJECTED, repairs,
            "second-failure-asks-user-no-loop")
        for (field in schema.fields) {
            if (field.required && !f.containsKey(field.name)) return Result(
                Outcome.REJECTED, repairs,
                "missing-required-field-never-invented")
        }
        if (f.containsKey("tool") && f["tool"] != schema.tool) return Result(
            Outcome.REJECTED, repairs, "unknown-tool-name-rejected")
        for ((k, v) in f) if (schema.fields.none { it.name == k } &&
            k != "tool") return Result(Outcome.REJECTED, repairs,
            "unknown-field-not-silently-ignored")
        return Result(if (repairs > 0) Outcome.REPAIRED else Outcome.DECODED,
            repairs, "schema-valid")
    }

    fun corpus(): List<Result> = listOf(
        decode("{\"url\":\"https://a.example\"}"),
        decode("```json\n{\"url\":\"https://a.example\"}\n```"),
        decode("{\"method\":\"GET\"}"),
        decode("```not-json-at-all```"),
        decode("x".repeat(MAX_BYTES + 1)),
        decode("{\"url\":\"https://a.example\",\"tool\":\"file_read\"}"),
        decode("{\"url\":\"https://a.example\",\"extra\":\"1\"}"),
        decode("{\"url\":\"https://a.example\"}".substring(0, 12)),
    )

    fun invariants(c: List<Result> = corpus()): List<String> = buildList {
        if (c.size != CORPUS_SIZE) add("CORPUS_SIZE:" + c.size)
        if (c[0].outcome != Outcome.DECODED || c[0].repairs != 0)
            add("LEGAL_JSON_NOT_PASSED")
        if (c[1].outcome != Outcome.REPAIRED || c[1].repairs != 1)
            add("FENCE_NOT_REPAIRED_ONCE")
        if (c[2].outcome != Outcome.REJECTED) add("MISSING_FIELD_INVENTED")
        if (c[3].outcome != Outcome.ASK_USER) add("SECOND_FAILURE_NOT_ASK_USER")
        if (c[4].outcome != Outcome.REJECTED) add("OVERSIZE_NOT_REJECTED")
        if (c[5].outcome != Outcome.REJECTED) add("UNKNOWN_TOOL_ALLOWED")
        if (c[6].outcome != Outcome.REJECTED) add("UNKNOWN_FIELD_IGNORED")
        if (c[7].outcome == Outcome.DECODED) add("TRUNCATED_INPUT_DECODED")
        if (c.any { it.repairs > MAX_ATTEMPTS }) add("REPAIR_BUDGET_EXCEEDED")
    }

    fun line(): String {
        val c = corpus()
        return buildString(760) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"max_repair_attempts\":").append(MAX_ATTEMPTS)
            append(",\"decode_total\":").append(c.size)
            append(",\"decoded\":").append(
                c.count { it.outcome == Outcome.DECODED })
            append(",\"repaired\":").append(
                c.count { it.outcome == Outcome.REPAIRED })
            append(",\"rejected\":").append(
                c.count { it.outcome == Outcome.REJECTED })
            append(",\"ask_user\":").append(
                c.count { it.outcome == Outcome.ASK_USER })
            append(",\"raw_echoed\":false")
            append(",\"invariant_violations\":").append(invariants().size)
            append(",\"llm_repair_call\":false")
            append(",\"model_only\":true")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
