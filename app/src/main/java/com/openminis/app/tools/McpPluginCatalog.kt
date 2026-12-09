package com.openminis.app.tools

import org.json.JSONArray
import org.json.JSONObject

object McpPluginCatalog {

    data class Plugin(
        val id: String,
        val name: String,
        val description: String,
        val category: String,
        val config: JSONObject,
        val requiredEnv: List<String> = emptyList(),
        val setupNote: String = "",
    ) {
        val needsConfig: Boolean get() = requiredEnv.isNotEmpty()
    }

    fun all(): List<Plugin> = buildList {
        add(Plugin(
            id = "time",
            name = "Time & Timezone",
            description = "Current time and timezone conversion for any location.",
            category = "Productivity",
            config = JSONObject()
                .put("command", "python3")
                .put("args", JSONArray().put("-m").put("mcp_server_time")),
            setupNote = "Needs the mcp-server-time python package (pip install mcp-server-time).",
        ))
        add(Plugin(
            id = "filesystem",
            name = "Filesystem",
            description = "Read, write and search files in allowed directories.",
            category = "Developer",
            config = JSONObject()
                .put("command", "npx")
                .put("args", JSONArray().put("-y").put("@modelcontextprotocol/server-filesystem").put("/var/minis/workspace")),
            setupNote = "Scoped to /var/minis/workspace (the session sandbox) by default.",
        ))
        add(Plugin(
            id = "fetch",
            name = "Web Fetch",
            description = "Fetch a URL and return its content as markdown.",
            category = "Web",
            config = JSONObject()
                .put("command", "uvx")
                .put("args", JSONArray().put("mcp-server-fetch")),
            setupNote = "Needs uv (uvx) or adapt to pipx.",
        ))
        add(Plugin(
            id = "memory",
            name = "Knowledge Graph Memory",
            description = "Persistent knowledge graph: entities, relations and observations.",
            category = "Productivity",
            config = JSONObject()
                .put("command", "npx")
                .put("args", JSONArray().put("-y").put("@modelcontextprotocol/server-memory")),
        ))

        add(Plugin(
            id = "github",
            name = "GitHub",
            description = "Repos, issues, pull requests, code search and file operations.",
            category = "Developer",
            config = JSONObject()
                .put("command", "npx")
                .put("args", JSONArray().put("-y").put("@modelcontextprotocol/server-github"))
                .put("env", JSONObject().put("GITHUB_PERSONAL_ACCESS_TOKEN", "\$\$GITHUB_TOKEN")),
            requiredEnv = listOf("GITHUB_TOKEN"),
            setupNote = "Create a GitHub fine-grained token, store it as App env var GITHUB_TOKEN.",
        ))
        add(Plugin(
            id = "sqlite",
            name = "SQLite",
            description = "Query and manage a local SQLite database.",
            category = "Data",
            config = JSONObject()
                .put("command", "python3")
                .put("args", JSONArray().put("-m").put("mcp_server_sqlite").put("/var/minis/workspace/data.db")),
            setupNote = "Point at a database path inside the session workspace.",
        ))
    }

    fun categories(): List<String> = all().map { it.category }.distinct().sorted()

    fun byId(id: String): Plugin? = all().firstOrNull { it.id.equals(id, true) }

    fun importJson(plugin: Plugin): String =
        JSONObject().put("mcpServers", JSONObject().put(plugin.id, plugin.config)).toString()

    fun importJson(plugins: List<Plugin>): String {
        val servers = JSONObject()
        plugins.forEach { servers.put(it.id, it.config) }
        return JSONObject().put("mcpServers", servers).toString()
    }

    // ---- board 08: version pinning audit -----------------------------------

    /**
     * A pin is an explicit, reviewable package version inside the launch args:
     * `pkg@1.4.2` (npm) or `pkg==1.4.2` (uv/pip). A scoped npm name such as
     * `@modelcontextprotocol/server-filesystem` starts with `@` followed by a
     * letter, so it is NOT a pin — only `@` followed by a digit counts.
     *
     * This is deliberately an AUDIT, not a silent rewrite. Board 08 does not
     * invent package versions: a made-up `@x.y.z` would produce an install that
     * fails, and a `@latest` is no pin at all. The 457-package MCP registry
     * study found 284 of 296 READMEs (96%) shipped at least one unpinned or
     * `@latest` command; all six recipes here are in that class. Making the fact
     * machine-readable lets CI assert it instead of letting it drift quietly.
     * `McpSurfaceContract` records it as ABSENT, not as fixed.
     */
    private val PINNED_VERSION = Regex("""(?:@|==)\d[\w.\-]*""")

    enum class PinKind { PINNED, UNPINNED_NPX, UNPINNED_UVX, UNPINNED_PYTHON_MODULE, UNPINNED_OTHER }

    data class PinStatus(
        val id: String,
        val kind: PinKind,
        val command: String,
        val pinned: Boolean,
        val reason: String,
    )

    fun versionPinning(plugins: List<Plugin> = all()): List<PinStatus> = plugins.map { p ->
        val command = p.config.optString("command", "")
        val argsArr = p.config.optJSONArray("args")
        val args = (0 until (argsArr?.length() ?: 0)).mapNotNull { argsArr?.optString(it) }
        val pinned = args.any { PINNED_VERSION.containsMatchIn(it) }
        val kind = when {
            pinned -> PinKind.PINNED
            command == "npx" -> PinKind.UNPINNED_NPX
            command == "uvx" -> PinKind.UNPINNED_UVX
            command == "python3" || command == "python" -> PinKind.UNPINNED_PYTHON_MODULE
            else -> PinKind.UNPINNED_OTHER
        }
        PinStatus(
            id = p.id,
            kind = kind,
            command = command,
            pinned = pinned,
            reason = when (kind) {
                PinKind.PINNED -> "launch args carry an explicit version"
                PinKind.UNPINNED_NPX -> "npx -y without @version resolves to the registry's latest"
                PinKind.UNPINNED_UVX -> "uvx without ==version resolves to the registry's latest"
                PinKind.UNPINNED_PYTHON_MODULE -> "python3 -m has no version argument; pinned only by the guest image"
                PinKind.UNPINNED_OTHER -> "no recognisable version pin in the launch args"
            },
        )
    }

    fun pinnedCount(plugins: List<Plugin> = all()): Int = versionPinning(plugins).count { it.pinned }

    /** One NDJSON line. No credential, no URL, no package token beyond the id. */
    fun auditLine(plugins: List<Plugin> = all()): String {
        val s = versionPinning(plugins)
        return buildString(180) {
            append("{\"event\":\"mcp-plugin-pin\"")
            append(",\"plugins\":").append(s.size)
            append(",\"pinned\":").append(s.count { it.pinned })
            append(",\"unpinned\":").append(s.count { !it.pinned })
            append(",\"kinds\":\"").append(s.joinToString(",") { it.kind.name.lowercase() }).append('"')
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
