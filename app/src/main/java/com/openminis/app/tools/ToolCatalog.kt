package com.openminis.app.tools

/**
 * One row per capability. The tool list the model sees is assembled in
 * `AgentTools`; this is the governance side: what a tool is for, which domain it
 * belongs to, whether it can be used offline, and what approval tier it sits in.
 *
 * New tools must be registered here. `ToolCatalogTest` compares this table with
 * the actual `AgentTools.makeAgentTools()` output so a tool cannot ship without
 * a category, a risk tier and a one-line description.
 */
object ToolCatalog {

    enum class Category {
        FILE, SHELL, WEB, BROWSER, DEVICE, MEMORY, SKILL, MCP,
        AGENT, TASK, DIAG, CONFIG, VISION, META,
    }

    enum class Risk { SAFE, WARN, BLOCK }

    data class Entry(
        val name: String,
        val category: Category,
        val risk: Risk,
        val offline: Boolean,
        val summary: String,
        val tags: String,
    ) {
        fun oneLiner(): String = "$name [${category.name} ${risk.name}" +
            (if (offline) " offline]" else " online]") + " $summary"
    }

    val BUILT_IN: List<Entry> = listOf(
        Entry("shell_execute", Category.SHELL, Risk.WARN, false,
            "Run a command in the Ubuntu 24.04 PRoot sandbox; preinstalled toolchain covers files, data, PDF, OCR, media, compilers", "bash python pdf ocr convert build grep extract text"),
        Entry("tool_search", Category.META, Risk.SAFE, true,
            "Find a built-in or sandbox capability by what you want to do", "discover find capability how do i"),
        Entry("file_read", Category.FILE, Risk.SAFE, true,
            "Read a file, with line ranges and large-output offload", "open cat read lines"),
        Entry("file_write", Category.FILE, Risk.WARN, true,
            "Write or overwrite a file, with a rollback checkpoint", "create save write"),
        Entry("file_edit", Category.FILE, Risk.WARN, true,
            "Replace an exact string in a file, with a rollback checkpoint", "edit replace patch"),
        Entry("apply_patch", Category.FILE, Risk.WARN, true,
            "Apply a multi-file patch with per-hunk preview", "patch diff multi-file"),
        Entry("repo_map", Category.FILE, Risk.SAFE, true,
            "Outline a repository without dumping every file", "structure outline tree"),
        Entry("read_image", Category.VISION, Risk.SAFE, true,
            "Read an image into the conversation", "image screenshot photo vision"),
        Entry("browser_use", Category.BROWSER, Risk.WARN, false,
            "Drive the visible browser: navigate, click, type, extract, cookies, tabs", "web page click dom form"),
        Entry("browser_headless", Category.BROWSER, Risk.WARN, false,
            "Headless Lightpanda browser over CDP: navigate, text, JS, screenshot", "web scrape cdp headless"),
        Entry("memory_write", Category.MEMORY, Risk.WARN, true,
            "Store a durable memory", "remember store note"),
        Entry("memory_get", Category.MEMORY, Risk.SAFE, true,
            "Retrieve stored memories", "recall memory search"),
        Entry("memory_fact", Category.MEMORY, Risk.WARN, true,
            "Store or recall a learned fact", "fact remember"),
        Entry("subagent_task", Category.AGENT, Risk.WARN, true,
            "Delegate a self-contained task to a sub agent", "delegate parallel worker child"),
        Entry("agent_forge", Category.AGENT, Risk.WARN, true,
            "Create or edit a sub agent definition", "create agent role"),
        Entry("todo_write", Category.TASK, Risk.WARN, true,
            "Keep a task checklist for a long run", "plan checklist todo"),
        Entry("sandbox_mode", Category.DIAG, Risk.WARN, true,
            "Read or change the write boundary", "permission guard mode"),
        Entry("history_search", Category.DIAG, Risk.SAFE, true,
            "Search this chat's own history", "find earlier message"),
        Entry("history_read", Category.DIAG, Risk.SAFE, true,
            "Read a slice of this chat's history", "transcript earlier"),
        Entry("session_goal", Category.TASK, Risk.WARN, true,
            "Set or clear the completion condition for this thread", "goal done condition"),
        Entry("inspect_run_status", Category.DIAG, Risk.SAFE, true,
            "Inspect the current run's state", "status progress"),
        Entry("find_skills", Category.SKILL, Risk.SAFE, false,
            "Search the public skill ecosystem for a capability", "install skill plugin"),
        Entry("skill_load", Category.SKILL, Risk.SAFE, true,
            "Load an installed skill's instructions", "use skill"),
        Entry("skill_save", Category.SKILL, Risk.WARN, true,
            "Save a new skill", "create skill"),
        Entry("github", Category.CONFIG, Risk.WARN, false,
            "GitHub repos, issues, PRs, releases and actions", "git remote issue pr"),
        Entry("mcp_call", Category.MCP, Risk.WARN, false,
            "Call a tool on a connected MCP server", "mcp external server"),
        Entry("checkpoint_restore", Category.FILE, Risk.WARN, true,
            "Roll back a file or a whole turn", "undo rollback restore"),
        Entry("user_ask", Category.META, Risk.WARN, true,
            "Ask the user a question and wait for the answer", "ask clarify confirm human"),
        Entry("minis-sandbox", Category.SHELL, Risk.WARN, true,
            "Inspect and extend the preinstalled sandbox toolchain", "install package version toolchain pdf ocr extract"),
        Entry("minis-web", Category.WEB, Risk.WARN, false,
            "Fetch a URL as readable text through the outbound fetch policy", "http fetch scrape url page read"),
        Entry("minis-find", Category.FILE, Risk.SAFE, true,
            "Three-level search: content grep, symbol map, then file name", "grep search symbol filename locate"),
        Entry("minis-map", Category.FILE, Risk.SAFE, true,
            "Build once and query a repository symbol map instead of grepping", "symbol outline index structure"),
        Entry("minis-check", Category.SHELL, Risk.WARN, true,
            "Run the project's lint, test and build, returning only failures", "verify test build lint ci"),
        Entry("minis-backup", Category.FILE, Risk.WARN, true,
            "Snapshot a file or directory before editing it, restore by id", "backup undo restore rollback"),
        Entry("minis-ckpt", Category.FILE, Risk.WARN, true,
            "Shadow-git checkpoint of the workspace, jump back to any step", "checkpoint restore git history"),
        Entry("minis-goal", Category.TASK, Risk.WARN, true,
            "Turn an acceptance criterion into a command that has to pass", "goal acceptance verify done"),
        Entry("minis-jobs", Category.SHELL, Risk.SAFE, true,
            "List, tail and stop background runs started with minis-run", "background job log tail stop"),
        Entry("minis-review", Category.META, Risk.WARN, true,
            "Review a diff or patch for defects before it is applied", "review diff defect quality"),
        Entry("minis-mcp-cli", Category.MCP, Risk.WARN, false,
            "Speak MCP to a server from the shell without the app bridge", "mcp stdio client server"),
        Entry("minis-config", Category.CONFIG, Risk.WARN, true,
            "Read or change app configuration programmatically", "settings config"),
        Entry("minis-sessions-cli", Category.DIAG, Risk.SAFE, true,
            "Search and read chat history across sessions", "history transcript search"),
        Entry("minis-scheduled", Category.TASK, Risk.WARN, true,
            "Create and manage scheduled tasks", "reminder cron alarm"),
        Entry("minis-model-use", Category.AGENT, Risk.WARN, false,
            "Invoke another configured model, including image and audio models", "model image tts second opinion"),
        Entry("minis-dns", Category.CONFIG, Risk.WARN, false,
            "Set or test the container DNS resolver", "network dns resolve"),
        Entry("minis-bb", Category.CONFIG, Risk.WARN, false,
            "Check the network proxy pool", "network proxy egress"),
        Entry("minis-pool", Category.CONFIG, Risk.WARN, false,
            "Run a command through the best pooled network exit", "network proxy egress"),
        Entry("minis-open", Category.DEVICE, Risk.SAFE, true,
            "Open a URL or session file inside the app", "preview open file"),
        Entry("android-open", Category.DEVICE, Risk.WARN, true,
            "Open a system handler for tel, mailto, geo or intent", "phone dial map email"),
        Entry("android-alarm", Category.DEVICE, Risk.WARN, true,
            "Set a system clock alarm", "alarm reminder clock"),
    )

    private val byName: Map<String, Entry> = BUILT_IN.associateBy { it.name }

    fun entry(name: String): Entry? = byName[name]

    /** MCP servers add tools at runtime; their `mcp__` prefix is covered by the gateway row. */
    fun findUnregistered(actual: Collection<String>): List<String> = actual
        .filter { it !in byName && !it.startsWith("mcp__") }
        .distinct()
        .sorted()

    fun coverage(): Map<Category, Int> = BUILT_IN.groupingBy { it.category }.eachCount()

    fun categoriesCovered(): Set<Category> = BUILT_IN.map { it.category }.toSet()

    data class Scored(val entry: Entry, val score: Int)

    /**
     * Filler words in a natural-language request ("how do i extract pdf") used to
     * make the all-terms search fail on a capability that clearly matched. They are
     * filtered before matching; a single-character term is still ignored so "a"
     * cannot match half the catalogue.
     */
    private val STOP_WORDS = setOf(
        "a", "an", "the", "of", "to", "for", "in", "on", "with", "and", "or",
        "is", "are", "be", "do", "does", "how", "can", "i", "me", "my",
        "please", "use", "using", "from", "by", "it", "this", "that",
        "into", "about", "not", "get", "give", "show", "want",
    )

    fun terms(query: String): List<String> = query.lowercase()
        .split(Regex("\\s+"))
        .map { it.trim(',', '.', ':', ';', '?', '!', '(', ')', '"') }
        .filter { it.length >= 2 && it !in STOP_WORDS }

    /** All terms must match; the score says which match is the better answer. */
    private fun score(e: Entry, ts: List<String>): Int {
        val name = e.name.lowercase()
        val tags = e.tags.lowercase()
        val summary = e.summary.lowercase()
        val category = e.category.name.lowercase()
        var total = 0
        for (t in ts) {
            var s = 0
            if (name.contains(t)) s += 8
            if (tags.contains(t)) s += 4
            if (summary.contains(t)) s += 2
            if (category.contains(t)) s += 1
            if (s == 0) return -1
            total += s
        }
        return total
    }

    /**
     * Progressive-discovery catalog layer. Registration order is not relevance:
     * a tool whose *name* matches is a better answer than one that happens to
     * mention the word in a long tag list. Stable sort keeps the output identical
     * between turns, which also keeps it out of the way of prefix caching.
     */
    fun searchRanked(query: String, limit: Int = 8): List<Scored> {
        val ts = terms(query)
        if (ts.isEmpty()) return emptyList()
        return BUILT_IN.mapNotNull { e ->
            val s = score(e, ts)
            if (s < 0) null else Scored(e, s)
        }
            .sortedWith(compareByDescending<Scored> { it.score }.thenBy { it.entry.name })
            .take(limit.coerceIn(1, 20))
    }

    /** Keyword search over name, category, summary and tags. All terms must match. */
    fun search(query: String, limit: Int = 8): List<Entry> =
        searchRanked(query, limit).map { it.entry }

    /** Compact index for a prompt or a settings screen. Stable text, no runtime values. */
    fun promptIndex(): String = buildString(600) {
        append("Capability index (call tool_search with a phrase to get the exact tool and its arguments):\n")
        for (cat in Category.values()) {
            val rows = BUILT_IN.filter { it.category == cat }
            if (rows.isEmpty()) continue
            append(cat.name.lowercase()).append(": ")
            append(rows.joinToString(", ") { it.name })
            append('\n')
        }
    }

    fun ndjson(): String = buildString(400) {
        append("{\"tools\":").append(BUILT_IN.size)
        append(",\"categories\":").append(categoriesCovered().size)
        append(",\"offline\":").append(BUILT_IN.count { it.offline })
        append('}')
    }
}
