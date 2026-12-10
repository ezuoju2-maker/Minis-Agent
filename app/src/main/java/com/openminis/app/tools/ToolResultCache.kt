package com.openminis.app.tools

import org.json.JSONObject

object ToolResultCache {

    /**
     * Bump this when a read-only tool's schema or output format changes. It is
     * a version tag, not a hash of the live schema: the key can never claim to
     * be derived from bytes it did not read.
     */
    const val TOOL_SCHEMA_VERSION = "board03-2"

    /** Set once per run from the active session id; isolates the global cache. */
    @Volatile
    private var scope: String = ""

    val READ_ONLY: Set<String> = setOf(
        FileReadTool.NAME,
        RepoMapTool.NAME,
        SkillLoadTool.NAME,
    )

    val WRITERS: Set<String> = setOf(
        "shell_execute",
        FileWriteTool.NAME,
        FileEditTool.NAME,
        ApplyPatchTool.NAME,
        SkillSaveTool.NAME,
    )

    const val HIT_NOTE: String = "\n[unchanged: this read repeats an earlier identical call and nothing has been" +
        " written since. The content above comes from that earlier read; call again only if you suspect an" +
        " edit made outside this session.]"

    /** Above this size a repeat read is answered with a pointer instead of the payload again. */
    const val STUB_MIN_CHARS = 4_000

    fun stub(hit: String, spillPath: String, toolName: String): String {
        val where = if (spillPath.isNotEmpty()) {
            "Full copy: " + spillPath + " (read it with file_read, or slice it with sed -n)."
        } else {
            "Re-run the same call if you need the body again."
        }
        return "[cache hit: " + toolName + " already returned these exact " + hit.length +
            " chars earlier in this conversation and nothing has been written since. " +
            "The body is NOT repeated here to save context. " + where + "]"
    }

    private const val DEFAULT_TTL_MS = 300_000L
    private const val MAX_ENTRIES = 16
    private const val MAX_BYTES = 2_000_000
    private const val MAX_SINGLE_CHARS = 200_000

    private class Entry(val output: String, val atMs: Long, val chars: Int)

    private val entries = LinkedHashMap<String, Entry>(16, 0.75f, true)
    private var totalChars = 0

    fun isReadOnly(name: String): Boolean = name in READ_ONLY

    fun isWriter(name: String): Boolean = name in WRITERS

    /**
     * A read in another session must never be served from this one: the same
     * path can point at a different sandbox working tree after a session
     * switch. Changing the scope drops all entries of the previous scope.
     */
    @Synchronized
    fun setScope(sessionId: String) {
        val next = if (sessionId.isEmpty()) "" else "session=$sessionId|schema=$TOOL_SCHEMA_VERSION"
        if (next != scope) {
            scope = next
            invalidateAll()
        }
    }

    fun currentScope(): String = scope

    fun keyFor(name: String, argsJson: String): String? {
        if (name !in READ_ONLY) return null
        val canonical = try {
            val obj = JSONObject(argsJson)
            obj.remove("tool_title")
            obj.remove("description")
            val keys = obj.keys().asSequence().toList().sorted()
            keys.joinToString("&") { k -> k + "=" + obj.opt(k).toString() }
        } catch (_: Exception) {
            argsJson.trim()
        }
        val prefix = if (scope.isEmpty()) "" else "$scope|"
        return prefix + name + "|" + canonical
    }

    @Synchronized
    fun get(key: String, now: Long = System.currentTimeMillis(), ttlMs: Long = DEFAULT_TTL_MS): String? {
        val entry = entries[key] ?: return null
        if (now - entry.atMs > ttlMs) {
            entries.remove(key)
            totalChars -= entry.chars
            return null
        }
        return entry.output
    }

    @Synchronized
    fun put(key: String, output: String, now: Long = System.currentTimeMillis()) {
        if (output.length > MAX_SINGLE_CHARS) return
        val old = entries.put(key, Entry(output, now, output.length))
        if (old != null) totalChars -= old.chars
        totalChars += output.length
        trim()
    }

    private fun trim() {
        val iterator = entries.entries.iterator()
        while ((entries.size > MAX_ENTRIES || totalChars > MAX_BYTES) && iterator.hasNext()) {
            val e = iterator.next()
            totalChars -= e.value.chars
            iterator.remove()
        }
    }

    @Synchronized
    fun invalidateAll() {
        entries.clear()
        totalChars = 0
    }

    @Synchronized
    fun size(): Int = entries.size
}
