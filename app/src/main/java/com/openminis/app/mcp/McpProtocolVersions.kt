package com.openminis.app.mcp

/** The two MCP wire eras. Decided once per server, never changed afterwards. */
enum class McpProtocolEra(val wire: String) {
    LEGACY("legacy"),
    MODERN("modern"),
}

object McpProtocolVersions {

    const val MODERN = "2026-07-28"
    const val LATEST_LEGACY = "2025-11-25"
    const val TASKS_EXTENSION = "io.modelcontextprotocol/tasks"

    /** Every final legacy revision, newest first. 2025-03-26 introduced
     *  Streamable HTTP and tool annotations; it must not be skipped. */
    val LEGACY: List<String> = listOf(
        "2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05"
    )
    val SUPPORTED: List<String> = listOf(MODERN) + LEGACY

    const val META_VERSION = "io.modelcontextprotocol/protocolVersion"
    const val META_CAPABILITIES = "io.modelcontextprotocol/clientCapabilities"
    const val META_CLIENT_INFO = "io.modelcontextprotocol/clientInfo"

    fun eraOf(version: String?): McpProtocolEra =
        if (version == MODERN) McpProtocolEra.MODERN else McpProtocolEra.LEGACY

    fun isSupported(version: String?): Boolean = version != null && version in SUPPORTED
}
