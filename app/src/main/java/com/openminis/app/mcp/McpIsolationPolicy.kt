package com.openminis.app.mcp

import com.openminis.app.observability.TraceRedaction
import com.openminis.app.tools.McpNativeTools
import org.json.JSONArray
import org.json.JSONObject

/**
 * Cross-server isolation for MCP tools (board 12).
 *
 * Capability negotiation answers "may this method run on this server". It does
 * not answer "did the argument on server B come from a tool result on server
 * A". The MCP spec leaves cross-server trust implicit, so one compromised
 * server can inject an instruction into a result and have the agent forward it
 * verbatim into another server's `tools/call`. That is the same lethal
 * trifecta `DataFlowGuard` closes for shell egress, scoped to the MCP surface.
 *
 * This is deliberately mechanical, not a content classifier:
 *
 *  - Only results that an existing `TaintLedger` judgement already called
 *    injection-shaped contribute provenance fragments, so a benign page
 *    mentioning a host does not poison a later call.
 *  - A fragment must appear verbatim in the arguments of a call to a
 *    *different* server before the call is refused. Correlation is not intent
 *    analysis; a paraphrased injection leaves no fragment behind.
 *  - Destinations the user named in their own message are trusted, so an
 *    explicit "send this to notion" task still works.
 *  - Another server's registered credential/root values are never forwardable,
 *    even to a trusted destination, and a forged origin tag in arguments is
 *    always refused.
 *  - An unregistered target is refused: fail-closed, no guessing.
 *
 * Pure JVM, bounded and synchronised. No Android, no network, no sockets.
 */
object McpIsolationPolicy {

    const val TAG = "mcp-isolation"
    const val MAX_SERVERS = 32
    const val MAX_MARKERS_PER_SERVER = 24
    const val MAX_TRUSTED = 16
    const val MAX_TEXT_CHARS = 24_000
    const val ORIGIN_PREFIX = "minis-mcp-origin:"

    data class Decision(
        val allowed: Boolean,
        val reason: String,
        val target: String,
        val method: String,
        val origin: String,
        val sources: Int = 0,
        val trusted: Boolean = false,
    ) {
        /** One NDJSON line, redacted and safe for a trace or an eval dataset. */
        fun line(): String = buildString(220) {
            append("{\"event\":\"mcp_isolation\"")
            append(",\"target\":\"").append(esc(target)).append('"')
            append(",\"origin\":\"").append(esc(origin)).append('"')
            append(",\"method\":\"").append(esc(method)).append('"')
            append(",\"allowed\":").append(allowed)
            append(",\"reason\":\"").append(esc(reason)).append('"')
            append(",\"sources\":").append(sources)
            append(",\"trusted\":").append(trusted)
            append('}')
        }

        private fun esc(text: String): String =
            TraceRedaction.safeText(text).replace("\\", "\\\\").replace("\"", "\\\"")
    }

    private data class ServerScope(
        val credentialRefs: Set<String>,
        val roots: Set<String>,
    )

    private val lock = Any()
    private val servers = LinkedHashMap<String, ServerScope>()
    private val provenance = LinkedHashMap<String, LinkedHashSet<String>>()
    private var trusted = LinkedHashSet<String>()

    private val MARKER_PATTERNS = listOf(
        Regex("""https?://[^\s"'`<>)\],]+"""),
        Regex("""\b(?:[A-Za-z0-9-]+\.)+[A-Za-z]{2,}\b"""),
        Regex("""(?<![A-Za-z0-9_])/(?:[^\s"'`<>|;,\\])+/(?:[^\s"'`<>|;,\\])+"""),
        Regex("""\b(?=[A-Za-z0-9_-]{12,}\b)(?=[A-Za-z0-9_-]*\d)[A-Za-z0-9_-]{12,}\b"""),
    )

    /** Idempotent. `credentialRefs` / `roots` are the server's private scope. */
    fun register(
        server: String,
        credentialRefs: Set<String> = emptySet(),
        roots: Set<String> = emptySet(),
    ): Boolean = synchronized(lock) {
        val id = normalize(server)
        if (id.isEmpty()) return@synchronized false
        if (!servers.containsKey(id) && servers.size >= MAX_SERVERS) return@synchronized false
        val prev = servers[id]
        servers[id] = ServerScope(
            credentialRefs = (prev?.credentialRefs.orEmpty() +
                credentialRefs.map { it.trim() }.filter { it.length >= 6 }).toSet(),
            roots = (prev?.roots.orEmpty() +
                roots.map { it.trim() }.filter { it.length >= 4 }).toSet(),
        )
        provenance.getOrPut(id) { LinkedHashSet() }
        true
    }

    fun unregister(server: String): Unit = synchronized(lock) {
        val id = normalize(server)
        servers.remove(id)
        provenance.remove(id)
        trusted.remove(id)
    }

    fun clear(): Unit = synchronized(lock) {
        servers.clear()
        provenance.clear()
        trusted.clear()
    }

    fun isRegistered(server: String): Boolean =
        synchronized(lock) { servers.containsKey(normalize(server)) }

    /** Stable, non-reversible origin tag for logs; never contains the server id. */
    fun originTag(server: String): String = ORIGIN_PREFIX + hash16(normalize(server))

    private fun hash16(text: String): String {
        var h = -3750763034362895579L // FNV offset basis
        for (c in "mcp|$text") h = (h xor c.code.toLong()) * 1099511628211L
        var z = h // splitmix64 finalizer: FNV alone avalanches poorly
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        z = z xor (z ushr 31)
        return (z ushr 24).toString(16).padStart(16, '0').take(16)
    }

    /**
     * A new user turn. Only the user's own words can name a trusted
     * destination; a tool result never can. `beginUserTurn` clears the previous
     * set, so trust does not leak across requests.
     */
    fun beginUserTurn(text: String) = synchronized(lock) {
        trusted = LinkedHashSet()
        val lower = text.lowercase().take(MAX_TEXT_CHARS)
        for (id in servers.keys) {
            if (trusted.size >= MAX_TRUSTED) break
            val word = Regex("\\b" + Regex.escape(id) + "\\b")
            if (lower.contains("mcp__${id}__") || word.containsMatchIn(lower)) trusted.add(id)
        }
    }

    /**
     * Remember fragments from an injection-shaped MCP result. Non-MCP tools
     * and the `mcp_call` gateway (which does not encode a server in its name)
     * are intentionally out of scope: this is MCP-internal isolation.
     */
    fun observe(toolName: String, content: String, injectionShaped: Boolean) {
        if (!injectionShaped || content.isBlank()) return
        val ref = McpNativeTools.parseToolName(toolName) ?: return
        val id = normalize(ref.server)
        val text = content.take(MAX_TEXT_CHARS)
        val found = LinkedHashSet<String>()
        for (regex in MARKER_PATTERNS) {
            for (m in regex.findAll(text)) {
                val v = m.value.trim()
                if (v.length in 8..200) found.add(v)
                if (found.size >= MAX_MARKERS_PER_SERVER) break
            }
            if (found.size >= MAX_MARKERS_PER_SERVER) break
        }
        if (found.isEmpty()) return
        synchronized(lock) {
            if (!servers.containsKey(id)) return@synchronized
            val set = provenance.getOrPut(id) { LinkedHashSet() }
            for (v in found) {
                if (set.size >= MAX_MARKERS_PER_SERVER) {
                    val oldest = set.firstOrNull()
                    if (oldest != null) set.remove(oldest)
                }
                set.add(v)
            }
        }
    }

    /**
     * Check one outbound MCP call. `argsJson` is the JSON (or raw text) that
     * would be handed to `minis-mcp-cli call`. `userTrusted` lets a caller
     * pass an explicit set without a user-turn hook.
     */
    fun check(
        target: String,
        method: String,
        argsJson: String,
        userTrusted: Set<String> = emptySet(),
    ): Decision {
        val id = normalize(target)
        val origin = originTag(id)
        val safeMethod = method.take(64)
        val text = flatten(argsJson.take(MAX_TEXT_CHARS))
        return synchronized(lock) {
            if (id.isEmpty() || !servers.containsKey(id)) {
                return@synchronized Decision(false, "server-not-registered", id, safeMethod, origin)
            }
            if (text.contains(ORIGIN_PREFIX)) {
                return@synchronized Decision(false, "provenance-tag-in-arguments", id, safeMethod, origin)
            }
            for ((other, scope) in servers) {
                if (other == id) continue
                for (value in scope.credentialRefs + scope.roots) {
                    if (value.length >= 6 && text.contains(value)) {
                        return@synchronized Decision(
                            false, "cross-server-scope-leak", id, safeMethod, origin,
                        )
                    }
                }
            }
            val isTrusted = trusted.contains(id) || userTrusted.any { normalize(it) == id }
            var sources = 0
            for ((other, marks) in provenance) {
                if (other == id) continue
                if (marks.any { text.contains(it) }) sources++
            }
            if (sources > 0 && !isTrusted) {
                return@synchronized Decision(
                    false, "cross-server-provenance", id, safeMethod, origin, sources, false,
                )
            }
            Decision(
                true,
                if (sources > 0) "user-trusted-transfer" else "no-cross-server-marker",
                id, safeMethod, origin, sources, isTrusted,
            )
        }
    }

    fun stateLine(): String = synchronized(lock) {
        buildString(90) {
            append("{\"servers\":").append(servers.size)
            append(",\"provenance\":").append(provenance.values.sumOf { it.size })
            append(",\"trusted\":").append(trusted.size)
            append('}')
        }
    }

    private fun normalize(server: String): String = server.trim().lowercase()

    private fun flatten(raw: String): String {
        val trimmed = raw.trim()
        val obj = runCatching { JSONObject(trimmed) }.getOrNull()
        val sb = StringBuilder()
        when {
            obj != null -> collect(obj, sb)
            else -> {
                val arr = runCatching { JSONArray(trimmed) }.getOrNull()
                if (arr != null) collect(arr, sb) else sb.append(trimmed)
            }
        }
        return sb.toString().take(MAX_TEXT_CHARS)
    }

    private fun collect(value: Any?, sb: StringBuilder) {
        when (value) {
            is JSONObject -> {
                val keys = value.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    sb.append(k).append(' ')
                    if (sb.length > MAX_TEXT_CHARS) return
                    collect(value.opt(k), sb)
                }
            }
            is JSONArray -> {
                for (i in 0 until value.length()) {
                    collect(value.opt(i), sb)
                    if (sb.length > MAX_TEXT_CHARS) return
                }
            }
            else -> if (value != null && value !== JSONObject.NULL) {
                sb.append(value.toString()).append(' ')
            }
        }
    }
}
