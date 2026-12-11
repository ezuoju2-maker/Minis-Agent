package com.openminis.app.mcp

/**
 * Per-version MCP method availability (board 08 follow-up).
 *
 * The 2026-07-28 revision made the protocol core stateless and removed a
 * specific set of lifecycle, subscription, logging and task methods. An
 * era-agnostic capability gate would still let a modern server receive
 * `ping`, `logging/setLevel`, `resources/subscribe` or `tasks/result`, none of
 * which the current specification defines any more. This object is a pure
 * table: it never sends anything, it only answers whether a method exists in
 * a given protocol version, and which of our supported versions to use when
 * a server counters with `-32022 UnsupportedProtocolVersionError`.
 *
 * Pure JVM: no Android, no network, no mutable state.
 */
object McpMethodPolicy {

    const val TAG = "mcp-method"
    const val POLICY_VERSION = "board08-2"

    /** Every final MCP revision, oldest first. 2025-03-26 was missing before. */
    val FINAL_VERSIONS: List<String> = listOf(
        "2024-11-05", "2025-03-26", "2025-06-18", "2025-11-25", "2026-07-28"
    )

    /** Removed by the 2026-07-28 stateless core (SEP-2575 / SEP-2663). */
    val MODERN_REMOVED: Set<String> = setOf(
        "ping",
        "logging/setLevel",
        "roots/list",
        "notifications/roots/list_changed",
        "resources/subscribe",
        "resources/unsubscribe",
        "tasks/list",
        "tasks/result"
    )

    /** Introduced by the 2026-07-28 stateless core. */
    val MODERN_INTRODUCED: Set<String> = setOf(
        "server/discover",
        "subscriptions/listen",
        "tasks/update"
    )

    /** Why a method must not be sent to a modern server, or null when it may. */
    fun removedReason(version: String?, method: String): String? {
        if (McpProtocolVersions.eraOf(version) != McpProtocolEra.MODERN) return null
        if (method !in MODERN_REMOVED) return null
        return when (method) {
            "ping" -> "ping-removed-in-2026-07-28"
            "logging/setLevel" -> "logging-setLevel-removed-use-meta-logLevel"
            "roots/list" -> "roots-removed-use-mrtr"
            "notifications/roots/list_changed" -> "roots-list-changed-removed"
            "resources/subscribe", "resources/unsubscribe" ->
                "resource-subscription-removed-use-subscriptions-listen"
            "tasks/list" -> "tasks-list-removed-from-tasks-extension"
            "tasks/result" -> "tasks-result-removed-poll-tasks-get"
            else -> "method-removed-in-2026-07-28"
        }
    }

    /**
     * Pick the highest version both sides support after an unsupported-version
     * error. `supported` comes from the server's `data.supported` list; our
     * own list is ordered newest first. Never invent a version.
     */
    fun chooseVersion(supported: List<String>, preferred: String = "2026-07-28"): String? {
        val ours = McpProtocolVersions.SUPPORTED
        if (preferred in supported && preferred in ours) return preferred
        for (v in ours) {
            if (v in supported) return v
        }
        return null
    }

    /** One bounded NDJSON line, safe for a trace or an eval dataset. */
    fun audit(): String = buildString(240) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"final_versions\":").append(FINAL_VERSIONS.size)
        append(",\"modern_removed\":").append(MODERN_REMOVED.size)
        append(",\"modern_introduced\":").append(MODERN_INTRODUCED.size)
        append(",\"security_boundary\":false")
        append('}')
    }
}
