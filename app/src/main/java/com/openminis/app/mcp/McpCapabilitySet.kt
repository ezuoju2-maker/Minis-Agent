package com.openminis.app.mcp

import org.json.JSONObject

/**
 * What one MCP server actually agreed to during initialization / discovery.
 *
 * `capability_allows` is the Kotlin mirror of the guest-side
 * `utils/protocol.py` gate. Unknown methods and unnegotiated sub-capabilities
 * are refused: the spec says only successfully negotiated capabilities may be
 * used, and an agent pointed at an arbitrary server must not guess.
 *
 * An older CLI payload that carries no `capabilities` field is treated as
 * `strict = false`: tools stay usable (otherwise every existing server would
 * break on upgrade), but every non-tool method is still refused and the
 * decision is auditable as `capabilities-not-reported`.
 */
class McpCapabilitySet private constructor(
    val era: McpProtocolEra,
    val protocolVersion: String?,
    private val serverCaps: JSONObject,
    private val clientCaps: JSONObject,
    val strict: Boolean,
) {

    fun has(key: String): Boolean = serverCaps.has(key)

    fun sub(key: String, name: String): Boolean =
        serverCaps.optJSONObject(key)?.optBoolean(name, false) == true

    fun hasTasks(): Boolean {
        if (serverCaps.has("tasks")) return true
        val ext = serverCaps.optJSONObject("extensions")
        return ext != null && ext.has(McpProtocolVersions.TASKS_EXTENSION)
    }

    /** `(allowed, reason)`. Fail-closed except for the documented legacy shim. */
    fun allows(method: String): Pair<Boolean, String> {
        if (method == "server/discover") return true to "discovery"
        // 2026-07-28 removed a specific set of lifecycle, subscription,
        // logging and task methods. The era comes from the negotiated
        // snapshot, not from a possibly-null version string.
        val wireVersion = if (era == McpProtocolEra.MODERN) {
            McpProtocolVersions.MODERN
        } else {
            protocolVersion
        }
        val removed = McpMethodPolicy.removedReason(wireVersion, method)
        if (removed != null) return false to removed
        if (method == "ping") return true to "lifecycle"
        if (method == "initialize" || method == "notifications/initialized") {
            return if (era == McpProtocolEra.MODERN) {
                false to "$method-is-legacy-only"
            } else {
                true to "lifecycle"
            }
        }
        if (method in CLIENT_METHODS) return clientAllows(method)
        if (method.startsWith("notifications/")) return notificationAllows(method)
        val entry = SERVER_METHODS[method] ?: return false to "capability-not-negotiated"
        val (key, subName) = entry
        if (key == "tasks") {
            return if (hasTasks()) true to "negotiated" else false to "tasks-not-negotiated"
        }
        if (!strict && key == "tools") return true to "capabilities-not-reported"
        if (!has(key)) return false to "capability-not-negotiated"
        if (subName != null && !sub(key, subName)) return false to "$subName-not-negotiated"
        return true to "negotiated"
    }

    private fun clientAllows(method: String): Pair<Boolean, String> = when (method) {
        "sampling/createMessage" -> (clientCaps.has("sampling")) to "client-sampling"
        "elicitation/create" -> (clientCaps.optJSONObject("elicitation") != null) to "client-elicitation"
        "roots/list" -> (clientCaps.has("roots")) to "client-roots"
        else -> false to "client-capability-not-negotiated"
    }

    private fun notificationAllows(method: String): Pair<Boolean, String> {
        val base = method.removePrefix("notifications/")
        val (key, subName) = when (base) {
            "tools/list_changed" -> "tools" to "listChanged"
            "resources/list_changed" -> "resources" to "listChanged"
            "resources/updated" -> "resources" to "subscribe"
            "prompts/list_changed" -> "prompts" to "listChanged"
            else -> return false to "capability-not-negotiated"
        }
        if (!has(key) || !sub(key, subName)) return false to "$subName-not-negotiated"
        return true to "negotiated"
    }

    fun toJson(): JSONObject = JSONObject()
        .put("era", era.wire)
        .put("protocolVersion", protocolVersion ?: JSONObject.NULL)
        .put("capabilities", serverCaps)
        .put("clientCapabilities", clientCaps)
        .put("strict", strict)

    companion object {

        private val SERVER_METHODS: Map<String, Pair<String, String?>> = mapOf(
            "tools/list" to ("tools" to null),
            "tools/call" to ("tools" to null),
            "resources/list" to ("resources" to null),
            "resources/templates/list" to ("resources" to null),
            "resources/read" to ("resources" to null),
            "resources/subscribe" to ("resources" to "subscribe"),
            "resources/unsubscribe" to ("resources" to "subscribe"),
            "subscriptions/listen" to ("resources" to "subscribe"),
            "prompts/list" to ("prompts" to null),
            "prompts/get" to ("prompts" to null),
            "completion/complete" to ("completions" to null),
            "logging/setLevel" to ("logging" to null),
            "tasks/get" to ("tasks" to null),
            "tasks/result" to ("tasks" to null),
            "tasks/list" to ("tasks" to null),
            "tasks/cancel" to ("tasks" to null),
            "tasks/update" to ("tasks" to null),
        )

        private val CLIENT_METHODS = setOf(
            "sampling/createMessage", "elicitation/create", "roots/list",
        )

        /** Everything refused. Use when a server has not been negotiated at all. */
        fun empty(): McpCapabilitySet = McpCapabilitySet(
            era = McpProtocolEra.LEGACY,
            protocolVersion = null,
            serverCaps = JSONObject(),
            clientCaps = JSONObject(),
            strict = true,
        )

        fun fromParts(
            era: McpProtocolEra,
            protocolVersion: String?,
            serverCaps: JSONObject,
            clientCaps: JSONObject = JSONObject(),
            strict: Boolean = true,
        ): McpCapabilitySet = McpCapabilitySet(era, protocolVersion, serverCaps, clientCaps, strict)

        /** Parse the `minis-mcp-cli tools` envelope the daemon now returns. */
        fun fromCli(json: String, fallbackEra: McpProtocolEra = McpProtocolEra.LEGACY): McpCapabilitySet {
            val root = runCatching { JSONObject(json.trim()) }.getOrNull() ?: return empty()
            val result = root.optJSONObject("result") ?: root
            val caps = result.optJSONObject("capabilities")
            if (caps == null) {
                return McpCapabilitySet(
                    era = fallbackEra,
                    protocolVersion = result.optString("protocolVersion", "").ifBlank { null },
                    serverCaps = JSONObject(),
                    clientCaps = JSONObject(),
                    strict = false,
                )
            }
            val version = result.optString("protocolVersion", "").ifBlank { null }
            val eraName = result.optString("era", "")
            val era = when (eraName) {
                McpProtocolEra.MODERN.wire -> McpProtocolEra.MODERN
                McpProtocolEra.LEGACY.wire -> McpProtocolEra.LEGACY
                else -> McpProtocolVersions.eraOf(version)
            }
            val client = result.optJSONObject("clientCapabilities") ?: JSONObject()
            return McpCapabilitySet(era, version, caps, client, strict = true)
        }
    }
}
