package com.openminis.app.agent

import org.json.JSONArray
import org.json.JSONObject

class CheckpointLedger(private val maxStages: Int = 512) {

    data class Stage(
        val key: String,
        val title: String,
        val status: String = "pending",
        val note: String = "",
        val updatedAt: Long = 0L,
    )

    private val stages = LinkedHashMap<String, Stage>()

    init {
        require(maxStages > 0) { "maxStages must be positive" }
    }

    fun record(key: String, title: String, status: String, note: String = "", now: Long = 0L): Boolean {
        val k = key.trim()
        require(k.isNotEmpty()) { "stage key required" }
        val normalized = normalizeStatus(status)
        val old = stages[k]
        stages[k] = Stage(
            key = k,
            title = title.ifEmpty { old?.title ?: k },
            status = normalized,
            note = note.ifEmpty { old?.note ?: "" },
            updatedAt = if (now > 0L) now else (old?.updatedAt ?: 0L),
        )
        if (stages.size > maxStages) {
            val dropCount = stages.size - maxStages
            val iterator = stages.iterator()
            repeat(dropCount) { if (iterator.hasNext()) { iterator.next(); iterator.remove() } }
        }
        return old == null
    }

    fun get(key: String): Stage? = stages[key]

    fun all(): List<Stage> = stages.values.toList()

    fun nextPending(): Stage? = stages.values.firstOrNull { it.status != "done" }

    val isComplete: Boolean get() = stages.isNotEmpty() && stages.values.all { it.status == "done" }
    val blocked: List<Stage> get() = stages.values.filter { it.status == "blocked" }

    fun nextActionable(): Stage? =
        stages.values.firstOrNull { it.status == "pending" || it.status == "in_progress" }

    fun resumeSummary(): String {
        if (stages.isEmpty()) return "(no checkpoints recorded)"
        val done = stages.values.filter { it.status == "done" }
        val blockedList = blocked
        val next = nextActionable()
        val sb = StringBuilder()
        sb.append("Checkpoints: ${done.size}/${stages.size} done\n")
        if (done.isNotEmpty()) {
            sb.append("Completed:\n")
            done.forEach { s ->
                val suffix = if (s.note.isEmpty()) "" else " — ${s.note}"
                sb.append("- ${s.title}$suffix\n")
            }
        }
        if (blockedList.isNotEmpty()) {
            sb.append("Blocked (needs user action):\n")
            blockedList.forEach { sb.append("- ${it.title}: ${it.note}\n") }
        }
        if (next != null) {
            sb.append("Next: ${next.title}\n")
        } else if (blockedList.isNotEmpty()) {
            sb.append("Next: none — all remaining stages are blocked; ask the user.\n")
        } else {
            sb.append("Next: none — all stages done\n")
        }
        return sb.toString().trimEnd()
    }

    fun toJson(): String {
        val arr = JSONArray()
        stages.values.forEach { s -> arr.put(stageJson(s)) }
        return JSONObject()
            .put("schema_version", SCHEMA_VERSION)
            .put("max_stages", maxStages)
            .put("stages", arr)
            .toString()
    }

    fun load(json: String): Boolean {
        val parsed = LinkedHashMap<String, Stage>()
        try {
            val root = JSONObject(json)
            val version = root.optInt("schema_version", SCHEMA_VERSION)
            if (version < 1 || version > SCHEMA_VERSION) return false
            val arr = root.optJSONArray("stages") ?: return false
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val stage = stageFrom(o) ?: continue
                parsed[stage.key] = stage
            }
        } catch (_: Exception) {
            return false
        }
        install(parsed)
        return true
    }

    /** Replay a NDJSON export produced by toJsonl(); returns the number of stages installed. */
    fun loadJsonl(raw: String): Int {
        val parsed = LinkedHashMap<String, Stage>()
        for (line in raw.lineSequence()) {
            val text = line.trim()
            if (text.isEmpty()) continue
            val stage = try {
                stageFrom(JSONObject(text))
            } catch (_: Exception) {
                null
            } ?: continue
            parsed[stage.key] = stage
        }
        if (parsed.isEmpty()) return 0
        install(parsed)
        return stages.size
    }

    fun toJsonl(): String = buildString {
        stages.values.forEach { s -> append(stageJson(s).toString()).append('\n') }
    }

    private fun install(parsed: LinkedHashMap<String, Stage>) {
        val capped = LinkedHashMap<String, Stage>()
        if (parsed.size > maxStages) {
            val skip = parsed.size - maxStages
            var seen = 0
            for ((k, v) in parsed) {
                if (seen++ >= skip) capped[k] = v
            }
        } else {
            capped.putAll(parsed)
        }
        stages.clear()
        stages.putAll(capped)
    }

    private fun stageFrom(o: JSONObject): Stage? {
        val key = o.optString("key", "")
        if (key.isEmpty()) return null
        return Stage(
            key = key,
            title = o.optString("title", key),
            status = normalizeStatus(o.optString("status", "pending")),
            note = o.optString("note", ""),
            updatedAt = o.optLong("updatedAt", 0L),
        )
    }

    private fun stageJson(s: Stage): JSONObject = JSONObject()
        .put("key", s.key).put("title", s.title).put("status", s.status)
        .put("note", s.note).put("updatedAt", s.updatedAt)

    companion object {
        const val SCHEMA_VERSION = 1

        fun normalizeStatus(raw: String): String = when (raw.trim().lowercase()) {
            "done", "completed", "complete", "finished" -> "done"
            "in_progress", "in-progress", "running", "active" -> "in_progress"
            "blocked", "stuck", "failed" -> "blocked"
            else -> "pending"
        }
    }
}
