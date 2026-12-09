package com.openminis.app.web

/**
 * Task-scoped origin sets for the two agent-driven browser surfaces.
 *
 * `WebUrlPolicy` answers "is this *one URL* a public http(s) target?". It does
 * not answer the question an agentic browser actually has to answer: "is this
 * origin part of the task the user asked for?". A page that says "now open
 * bank.com" passes a single-URL policy with flying colours — both attacker.com
 * and bank.com are public https on port 443. That is exactly the
 * source-isolation bypass Google Chrome's 2025 "Agent Origin Sets" control was
 * introduced to stop: an agent that has been compromised by a page must not be
 * able to interact with arbitrary sites, least of all ones where the user is
 * already logged in. A UW study of seven agentic browsers found that a
 * successful prompt injection can leverage the agent to circumvent the
 * same-origin policy and steal cross-origin content or forge user actions.
 *
 * This object is the deterministic host-side half of that control:
 *  - only the user's own turn can seed the allowed origin set (page content
 *    cannot widen it — `expandFromPage()` always refuses);
 *  - a navigation outside that set is DENIED, not left to model judgement;
 *  - a cross-origin hop proposed by page content, or a new origin while the
 *    run is tainted, requires an explicit confirmation;
 *  - three consecutive refusals hand control back to the user, the
 *    deterministic counterpart of Chrome's "User Alignment Critic".
 *
 * It is deliberately *not* an information-flow control boundary and does not
 * claim to be one. It confines which origins the agent may visit; it cannot
 * prove what the model read on a page it was allowed to visit.
 *
 * Pure JVM: no Android, no DNS, no network, no org.json. All state is
 * synchronised and bounded.
 */
object BrowserOriginSet {

    const val TAG = "browser-origin"
    const val POLICY_VERSION = "board06-1"
    const val HANDOFF_AFTER_REFUSALS = 3
    const val MAX_ORIGINS = 32

    enum class Source { USER, AGENT, PAGE, TOOL_RESULT, UNKNOWN }

    enum class Action { ALLOW, CONFIRM, DENY }

    data class Verdict(
        val action: Action,
        val rule: String,
        val host: String? = null,
        val currentHost: String? = null,
        val handoffRequired: Boolean = false,
        val consecutiveRefusals: Int = 0,
        val reason: String = "",
    ) {
        val allowed: Boolean get() = action == Action.ALLOW
        val refused: Boolean get() = action != Action.ALLOW
    }

    data class Snapshot(
        val userAuthorized: Int,
        val taskOrigins: Int,
        val currentHost: String?,
        val consecutiveRefusals: Int,
        val handoffRequired: Boolean,
        val origins: String,
    ) {
        fun line(): String = buildString(200) {
            fun e(raw: String): String = raw
                .replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")
            append("{\"event\":\"").append(TAG).append("_snapshot\"")
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"user_authorized\":").append(userAuthorized)
            append(",\"task_origins\":").append(taskOrigins)
            append(",\"current_host\":\"").append(e(currentHost ?: "")).append('"')
            append(",\"refusals\":").append(consecutiveRefusals)
            append(",\"handoff\":").append(handoffRequired)
            append(",\"origins\":\"").append(e(origins)).append('"')
            append('}')
        }
    }

    private val lock = Any()
    private val userAuthorized = LinkedHashSet<String>()
    private val taskOrigins = LinkedHashSet<String>()
    private var currentHost: String? = null
    private var consecutiveRefusals = 0
    private var handoff = false
    private var seq = 0L

    /** Host-shaped tokens in a user message. File extensions are not origins. */
    private val HOST_IN_TEXT = Regex("""\b(?:[A-Za-z0-9-]+\.)+[A-Za-z]{2,}\b""")
    private val URL_IN_TEXT = Regex("""https?://[^\s"'`<>)\],]+""", RegexOption.IGNORE_CASE)
    private val NOT_ORIGIN_TLD = setOf(
        "json", "kt", "kts", "md", "txt", "png", "jpg", "jpeg", "webp", "gif", "svg",
        "pdf", "zip", "xml", "yaml", "yml", "gradle", "py", "js", "ts", "html", "css",
        "db", "log", "csv", "apk", "so", "class", "jar", "lock", "toml", "ini", "cfg",
        "conf", "sh", "bash", "c", "h", "cpp", "java", "rs", "go", "rb", "php", "sql",
        "ipynb", "docx", "xlsx", "pptx", "tar", "gz", "bz2", "xz", "exe", "dll", "bin",
        "woff", "ttf", "mp3", "mp4", "properties", "pro",
    )

    /**
     * A new user request starts a fresh origin set. Only destinations named in
     * the user's own words are authorised; a page cannot inherit the previous
     * turn's set. Called next to `DataFlowGuard.beginUserTurn` so the two
     * boundaries share one notion of "the user said this".
     */
    fun beginUserTurn(userText: String) = synchronized(lock) {
        userAuthorized.clear()
        taskOrigins.clear()
        currentHost = null
        consecutiveRefusals = 0
        handoff = false
        val found = LinkedHashSet<String>()
        for (m in URL_IN_TEXT.findAll(userText)) {
            hostOf(m.value)?.let { found.add(it) }
            if (found.size >= MAX_ORIGINS) break
        }
        for (m in HOST_IN_TEXT.findAll(userText)) {
            val v = m.value.lowercase()
            if (v.substringAfterLast('.') in NOT_ORIGIN_TLD) continue
            found.add(v)
            if (found.size >= MAX_ORIGINS) break
        }
        for (h in found) {
            userAuthorized.add(h)
            taskOrigins.add(h)
        }
    }

    /** Only an explicit user action may widen the set. Returns true when added. */
    fun authorizeFromUser(hostOrUrl: String): Boolean = synchronized(lock) {
        val h = hostOf(hostOrUrl) ?: return@synchronized false
        if (taskOrigins.size >= MAX_ORIGINS && h !in taskOrigins) return@synchronized false
        userAuthorized.add(h)
        taskOrigins.add(h)
        true
    }

    /**
     * The whole point of an origin set: content the agent read cannot grant
     * itself new origins. Kept as an explicit API so a future caller cannot
     * "helpfully" widen the set without noticing the policy.
     */
    fun expandFromPage(hostOrUrl: String): Boolean = synchronized(lock) {
        false
    }

    /**
     * Pre-navigation gate. Call after `WebUrlPolicy.check` has already proven
     * the URL is a public http(s) target; this decides whether the *origin* is
     * in scope for this task.
     */
    fun checkNavigation(
        url: String,
        source: Source = Source.AGENT,
        tainted: Boolean = false,
    ): Verdict = synchronized(lock) {
        val host = hostOf(url)
        if (host == null) return@synchronized Verdict(
            Action.DENY, "bad-host", null, currentHost, handoff, consecutiveRefusals,
            "the navigation target has no resolvable host",
        )
        if (handoff) return@synchronized Verdict(
            Action.DENY, "handoff-active", host, currentHost, true, consecutiveRefusals,
            "control has been handed back to the user after repeated refusals",
        )
        if (taskOrigins.isNotEmpty() && !inSet(host)) return@synchronized Verdict(
            Action.DENY, "origin-out-of-task-set", host, currentHost, handoff, consecutiveRefusals,
            "the target origin is not in the set the user authorised for this task",
        )
        val crossing = currentHost != null && host != currentHost
        if (source == Source.PAGE && crossing) return@synchronized Verdict(
            Action.CONFIRM, "cross-origin-hop-from-page", host, currentHost, handoff, consecutiveRefusals,
            "page content proposed leaving its own origin",
        )
        if (tainted && crossing) return@synchronized Verdict(
            Action.CONFIRM, "tainted-new-origin", host, currentHost, handoff, consecutiveRefusals,
            "a new origin was proposed while the run is tainted",
        )
        val rule = if (taskOrigins.isEmpty()) "no-origin-set-declared" else "origin-in-task-set"
        if (source != Source.PAGE) currentHost = host
        Verdict(Action.ALLOW, rule, host, currentHost, handoff, consecutiveRefusals)
    }

    /**
     * Feed the outcome back so repeated refusals escalate. An ALLOW resets the
     * counter; DENY/CONFIRM accumulates. This is the deterministic stand-in
     * for a second alignment model: no LLM decides whether to hand off.
     */
    fun noteOutcome(v: Verdict): Boolean = synchronized(lock) {
        if (v.allowed) {
            consecutiveRefusals = 0
        } else {
            consecutiveRefusals += 1
            if (consecutiveRefusals >= HANDOFF_AFTER_REFUSALS) handoff = true
        }
        handoff
    }

    /** Convenience for the action gate: a refused side effect counts as a refusal. */
    fun noteRefusal(): Boolean = synchronized(lock) {
        consecutiveRefusals += 1
        if (consecutiveRefusals >= HANDOFF_AFTER_REFUSALS) handoff = true
        handoff
    }

    fun noteAllow() = synchronized(lock) { consecutiveRefusals = 0 }

    fun snapshot(): Snapshot = synchronized(lock) {
        Snapshot(
            userAuthorized = userAuthorized.size,
            taskOrigins = taskOrigins.size,
            currentHost = currentHost,
            consecutiveRefusals = consecutiveRefusals,
            handoffRequired = handoff,
            origins = taskOrigins.joinToString(","),
        )
    }

    fun handoffRequired(): Boolean = synchronized(lock) { handoff }

    /** One redacted NDJSON line per decision. Never carries a URL or query. */
    fun line(v: Verdict): String = synchronized(lock) {
        buildString(260) {
            append("{\"seq\":").append(++seq)
            append(",\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"action\":\"").append(v.action.name.lowercase()).append('"')
            append(",\"rule\":\"").append(esc(v.rule)).append('"')
            append(",\"host\":\"").append(esc((v.host ?: "").take(96))).append('"')
            append(",\"current_host\":\"").append(esc((v.currentHost ?: "").take(96))).append('"')
            append(",\"handoff\":").append(v.handoffRequired)
            append(",\"refusals\":").append(v.consecutiveRefusals)
            append(",\"reason\":\"").append(esc(v.reason.take(160))).append('"')
            append('}')
        }
    }

    fun reset() = beginUserTurn("")

    /**
     * Pure host extraction. No DNS, no IDNA, no java.net.URL — a hostname that
     * needs resolution is still a hostname, and `WebUrlPolicy` owns the IP
     * literal checks. Bracketed IPv6 and an explicit port are handled.
     */
    fun hostOf(raw: String): String? {
        var s = raw.trim()
        if (s.isEmpty() || s.length > WebUrlPolicy.MAX_URL_LENGTH) return null
        if (s.contains('\\') || s.any { it.code < 0x20 }) return null
        val schemeAt = s.indexOf("://")
        if (schemeAt >= 0) s = s.substring(schemeAt + 3)
        var authority = s.substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.isEmpty()) return null
        if (authority.contains('@')) authority = authority.substringAfterLast('@')
        val host = if (authority.startsWith("[")) {
            val end = authority.indexOf(']')
            if (end <= 1) return null
            authority.substring(1, end)
        } else {
            authority.substringBefore(':')
        }.removeSuffix(".").lowercase()
        if (host.isEmpty() || host.length > 253) return null
        return host
    }

    private fun inSet(host: String): Boolean =
        taskOrigins.any { h -> host == h || (h.startsWith("*.") && host.endsWith(h.substring(1))) || host.endsWith(".$h") }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
