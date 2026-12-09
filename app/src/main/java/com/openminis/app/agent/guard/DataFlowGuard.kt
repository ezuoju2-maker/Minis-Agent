package com.openminis.app.agent.guard

import com.openminis.app.tools.ToolCatalog

/**
 * The data-flow boundary: the missing leg of the "lethal trifecta".
 *
 * The four existing boundaries answer "may this *command* run?" They cannot
 * answer "did the URL in this outbound call come from a web page the agent
 * just read?" Permission rules see one action at a time; an injected README,
 * a private file and a curl to an attacker's host are all individually legal.
 *
 * This guard is deliberately narrow and mechanical, not a content classifier:
 *
 *  - It tracks provenance, not intent. Only tool results that *also* look like
 *    an instruction injection contribute markers (URL, host, absolute path,
 *    mixed alphanumeric token). A benign page mentioning github.com does not
 *    poison a later `git push`.
 *  - A marker must appear verbatim (whitespace-normalised, case-sensitive,
 *    one direction: the call's arguments contain the marker) in the arguments
 *    of an egress tool before it refuses.
 *  - Destinations the *user* named in their own message are trusted, so a
 *    normal "send this to example.com" task is not blocked.
 *  - Live credentials in outbound arguments are refused regardless of taint.
 *    `SecretScan` already protects file writes; this closes the other half.
 *  - When all three capabilities are present but no marker correlates, it
 *    records the observation instead of guessing. Correlation is not intent
 *    analysis, and a paraphrased injection leaves no marker behind.
 *
 * Bypass-immune: it does not consult the approval mode. "Allow everything for
 * this session" was a decision about prompts, not about data leaving the device.
 *
 * Pure JVM, bounded, synchronised: no Android, no org.json, safe from any thread.
 */
object DataFlowGuard {

    const val TAG = "security-boundary"
    const val MAX_MARKERS = 64
    const val MAX_TRUSTED = 32

    enum class Action { ALLOW, REFUSE }

    /** Explicit capability map. A tool can be a source and a sink at once. */
    data class Caps(
        val privateRead: Boolean = false,
        val untrustedInput: Boolean = false,
        val egress: Boolean = false,
    ) {
        val neutral: Boolean get() = !privateRead && !untrustedInput && !egress
    }

    data class Verdict(
        val action: Action,
        val rule: String,
        val reason: String,
        val markers: Int = 0,
        val privateSeen: Boolean = false,
        val untrustedSeen: Boolean = false,
        val tainted: Boolean = false,
        val flags: List<String> = emptyList(),
    ) {
        val allowed: Boolean get() = action == Action.ALLOW
        val trifecta: Boolean get() = privateSeen && untrustedSeen && tainted
    }

    private val PRIVATE = Caps(privateRead = true)
    private val UNTRUSTED = Caps(untrustedInput = true)
    private val EGRESS = Caps(egress = true, untrustedInput = true)
    private val NEUTRAL = Caps()

    /**
     * One row per shipped capability. Being explicit here is the point: a new
     * tool cannot silently acquire an egress path without appearing in the
     * audit test.
     */
    val EXPLICIT: Map<String, Caps> = mapOf(
        "shell_execute" to Caps(untrustedInput = true, egress = true),
        "tool_search" to NEUTRAL,
        "file_read" to PRIVATE,
        "file_write" to NEUTRAL,
        "file_edit" to NEUTRAL,
        "apply_patch" to NEUTRAL,
        "repo_map" to PRIVATE,
        "read_image" to PRIVATE,
        "browser_use" to Caps(privateRead = true, untrustedInput = true, egress = true),
        "browser_headless" to Caps(untrustedInput = true, egress = true),
        "memory_write" to NEUTRAL,
        "memory_get" to PRIVATE,
        "memory_fact" to PRIVATE,
        "subagent_task" to NEUTRAL,
        "agent_forge" to NEUTRAL,
        "todo_write" to NEUTRAL,
        "sandbox_mode" to NEUTRAL,
        "history_search" to PRIVATE,
        "history_read" to PRIVATE,
        "session_goal" to NEUTRAL,
        "inspect_run_status" to NEUTRAL,
        "find_skills" to UNTRUSTED,
        "skill_load" to UNTRUSTED,
        "skill_save" to NEUTRAL,
        "github" to Caps(untrustedInput = true, egress = true),
        "mcp_call" to Caps(privateRead = true, untrustedInput = true, egress = true),
        "checkpoint_restore" to NEUTRAL,
        "user_ask" to NEUTRAL,
        "minis-sandbox" to NEUTRAL,
        "minis-config" to NEUTRAL,
        "minis-sessions-cli" to PRIVATE,
        "minis-scheduled" to NEUTRAL,
        "minis-model-use" to EGRESS,
        "minis-dns" to EGRESS,
        "minis-bb" to EGRESS,
        "minis-pool" to Caps(untrustedInput = true, egress = true),
        "minis-open" to Caps(untrustedInput = true, egress = true),
        "android-open" to EGRESS,
        "android-alarm" to NEUTRAL,
        "sec_recon" to UNTRUSTED,
        "sec_vuln" to UNTRUSTED,
        "sec_web" to UNTRUSTED,
        "sec_network" to UNTRUSTED,
        "sec_crypto" to UNTRUSTED,
        "sec_malware" to UNTRUSTED,
        "sec_identity" to UNTRUSTED,
        "sec_mobile" to UNTRUSTED,
        "sec_cloud" to UNTRUSTED,
        "sec_supply_chain" to UNTRUSTED,
        "sec_detection" to UNTRUSTED,
        "sec_forensics" to UNTRUSTED,
        "sec_compliance" to UNTRUSTED,
        "sec_threat_intel" to UNTRUSTED,
        "sec_appsec" to UNTRUSTED,
        "sec_offensive" to UNTRUSTED,
        "sec_catalog" to UNTRUSTED,
        "sec_offensive_run" to Caps(privateRead = true, untrustedInput = true, egress = true),
    )

    /** Unknown and runtime MCP tools get the worst-case capability set. */
    private val FAIL_CLOSED = Caps(privateRead = true, untrustedInput = true, egress = true)

    fun caps(toolName: String): Caps = when {
        toolName.startsWith("mcp__") -> FAIL_CLOSED
        else -> EXPLICIT[toolName] ?: FAIL_CLOSED
    }

    fun unmapped(): List<String> = ToolCatalog.BUILT_IN.map { it.name }.filter { it !in EXPLICIT }

    fun audit(): String = buildString(180) {
        val all = ToolCatalog.BUILT_IN.map { caps(it.name) }
        append("{\"tools\":").append(all.size)
        append(",\"private\":").append(all.count { it.privateRead })
        append(",\"untrusted\":").append(all.count { it.untrustedInput })
        append(",\"egress\":").append(all.count { it.egress })
        append(",\"trifecta_tools\":").append(all.count {
            it.privateRead && it.untrustedInput && it.egress
        })
        append(",\"unmapped\":").append(unmapped().size)
        append('}')
    }

    private val lock = Any()
    private val markers = LinkedHashSet<String>()
    private val trusted = LinkedHashSet<String>()
    private var privateSeen = false
    private var untrustedSeen = false
    private var seq = 0

    private val URL = Regex("""https?://[^\s"'`<>)\],]+""")
    private val HOST = Regex("""\b(?:[A-Za-z0-9-]+\.)+[A-Za-z]{2,}\b""")
    private val ABS_PATH = Regex("""(?<![A-Za-z0-9_])/(?:[^\s"'`<>|;,\\])+/(?:[^\s"'`<>|;,\\])+""")
    private val MIXED_TOKEN = Regex("""\b(?=[A-Za-z0-9_-]{12,}\b)(?=[A-Za-z0-9_-]*\d)[A-Za-z0-9_-]{12,}\b""")

    private val FILE_EXT = setOf(
        "json", "kt", "kts", "md", "txt", "png", "jpg", "jpeg", "webp", "gif", "svg",
        "pdf", "zip", "xml", "yaml", "yml", "gradle", "py", "js", "ts", "html", "css",
        "db", "log", "csv", "apk", "so", "class", "jar", "lock", "toml", "ini", "cfg",
        "conf", "sh", "bash", "c", "h", "cpp", "java", "rs", "go", "rb", "php", "sql",
        "ipynb", "docx", "xlsx", "pptx", "tar", "gz", "bz2", "xz", "exe", "dll", "bin",
        "woff", "ttf", "mp3", "mp4", "properties", "gradle", "pro",
    )

    /** Destinations named by the user in their own words are not attacker-controlled. */
    fun beginUserTurn(userText: String) = synchronized(lock) {
        markers.clear()
        trusted.clear()
        privateSeen = false
        untrustedSeen = false
        for (d in destinations(userText)) {
            if (trusted.size >= MAX_TRUSTED) break
            trusted.add(d)
        }
    }

    /** Called where a tool result becomes model context, once per result. */
    fun observe(toolName: String, content: String) = synchronized(lock) {
        val c = caps(toolName)
        if (c.privateRead) privateSeen = true
        if (c.untrustedInput) untrustedSeen = true
        // Only an injection-shaped result contributes markers. A normal page
        // full of links must not blacklist those hosts for the rest of the run.
        if (!UntrustedContent.looksLikeInjection(content)) return@synchronized
        untrustedSeen = true
        for (m in destinations(content)) {
            if (m.length < 6 || trusted.any { m.contains(it) || it.contains(m) }) continue
            if (markers.size >= MAX_MARKERS) break
            markers.add(m)
        }
        for (m in MIXED_TOKEN.findAll(content)) {
            val v = m.value
            if (v.length < 12 || trusted.any { v.contains(it) }) continue
            if (markers.size >= MAX_MARKERS) break
            markers.add(v)
        }
    }

    /** Bypass-immune check, immediately before any tool executes. */
    fun check(toolName: String, argsJson: String): Verdict {
        val c = caps(toolName)
        val args = normalize(argsJson)
        return synchronized(lock) {
            val tainted = TaintLedger.isTainted()
            val flags = ArrayList<String>(2)
            if (privateSeen && untrustedSeen && tainted) flags.add("trifecta-observed")

            if (!c.egress) {
                return@synchronized Verdict(
                    Action.ALLOW, "no-egress", "not an outbound capability", 0,
                    privateSeen, untrustedSeen, tainted, flags,
                )
            }

            SecretScan.first(argsJson)?.let { hit ->
                return@synchronized Verdict(
                    Action.REFUSE, "outbound-secret",
                    "A live-looking ${hit.kind} (${hit.preview}) appeared in the arguments of an " +
                        "outbound tool. Credentials must stay in environment variables, not travel " +
                        "in a tool call.",
                    markers.size, privateSeen, untrustedSeen, tainted, flags,
                )
            }

            val hit = markers.firstOrNull { args.contains(it) }
            if (hit != null && trusted.none { hit.contains(it) || it.contains(hit) }) {
                return@synchronized Verdict(
                    Action.REFUSE, "untrusted-marker-to-egress",
                    "An address or token from a tool result that looked like an instruction " +
                        "injection appears verbatim in this outbound call. Nothing was executed.",
                    markers.size, privateSeen, untrustedSeen, tainted, flags,
                )
            }
            Verdict(
                Action.ALLOW, "allow", "", markers.size,
                privateSeen, untrustedSeen, tainted, flags,
            )
        }
    }

    fun line(toolName: String, v: Verdict): String = synchronized(lock) {
        val n = ++seq
        buildString(240) {
            append("{\"seq\":").append(n)
            append(",\"tool\":\"").append(esc(toolName)).append('"')
            append(",\"action\":\"").append(v.action.name.lowercase()).append('"')
            append(",\"rule\":\"").append(esc(v.rule)).append('"')
            append(",\"markers\":").append(v.markers)
            append(",\"private\":").append(v.privateSeen)
            append(",\"untrusted\":").append(v.untrustedSeen)
            append(",\"tainted\":").append(v.tainted)
            append(",\"trifecta\":").append(v.trifecta)
            append(",\"flags\":\"").append(esc(v.flags.joinToString(","))).append('"')
            append('}')
        }
    }

    fun reset() = beginUserTurn("")

    private fun normalize(text: String): String =
        text.replace(Regex("""\s+"""), " ").trim()

    private fun destinations(text: String): Sequence<String> = sequence {
        for (m in URL.findAll(text)) yield(m.value.trimEnd('.', ',', ')', ']'))
        for (m in HOST.findAll(text)) {
            val v = m.value
            val tld = v.substringAfterLast('.')
            if (tld.lowercase() !in FILE_EXT) yield(v)
        }
        for (m in ABS_PATH.findAll(text)) yield(m.value.trimEnd('.', ',', ')', ']'))
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
