package com.openminis.app.skills.manifest

/**
 * Board 9 recheck: host-side skill catalog, permission intersection and index
 * budget. This is the structural layer that was missing between "a SKILL.md on
 * disk" and "a line in the system prompt".
 *
 * Three rules are enforced here, all decided BEFORE dispatch:
 *
 *  1. A SKILL.md can never grant itself tools. Agent Skills' `allowed-tools`
 *     is a *pre-approval* field, not a whitelist; unlisted tools remain
 *     callable. So the effective set is HOST POLICY ∩ DECLARATION, the host is
 *     the ceiling, and any declaration outside it is an escalation attempt.
 *  2. `disable-model-invocation` and `deprecated` are real catalog statuses:
 *     a manual-only skill never competes for the 20-slot `<available_skills>`
 *     budget, and a deprecated skill must name a resolvable replacement.
 *  3. The index has a hard code-point budget. Over budget is a REJECTED
 *     publication, never a truncated one: half a schema is worse than none.
 *
 * This is a policy layer, not a security boundary: pins, signatures and
 * semantic intent analysis still live in SkillDefinitionGuard / the audit
 * chain, and neither is provided here. `security_boundary: false` on every
 * line. The object does NOT parse the skill for the repository (that stays in
 * SkillRepository.parseSkillMd, untouched); it only reads the extra
 * frontmatter keys it owns, from the same raw document.
 *
 * Pure JVM: no Android, no org.json, no network, no mutable global state.
 */
object SkillManifest {

    const val TAG = "skill-manifest"
    const val POLICY_VERSION = "board09-2"
    const val MAX_CATALOG_SLOTS = 20
    const val DEFAULT_INDEX_BUDGET_CP = 8_000
    const val MAX_DECLARED_TOOLS = 32
    const val MAX_FRONT_MATTER_LINES = 128

    /** The host is the ceiling. A skill may only narrow this set. */
    val HOST_ALLOWED_TOOLS: Set<String> = setOf(
        "file_read", "file_write", "apply_patch", "repo_map", "read_image",
        "browser_use", "browser_headless", "skill_load", "find_skills",
        "tool_search", "memory_read", "memory_write", "skill_save",
    )

    /** Never pre-approved by a skill declaration: a bare `shell` grant is a
     *  full shell, and an MCP passthrough is an unbounded external surface. */
    val HOST_DENIED_TOOLS: Set<String> = setOf(
        "shell_execute", "mcp_call", "raw_network", "keychain_read",
        "credential_read", "system_settings",
    )

    enum class Origin(val wire: String) {
        BUNDLED("bundled"), SESSION("session"), FILE("file"),
        URL("url"), UNKNOWN("unknown"),
    }

    enum class Status(val wire: String) {
        ACTIVE("active"), MANUAL("manual"), DEPRECATED("deprecated"),
        QUARANTINED("quarantined"), STALE("stale"),
    }

    /** Extra frontmatter keys this layer owns. It is deliberately NOT a copy
     *  of SkillRepository.ParsedSkill: the repository parser keeps its exact
     *  LF/CRLF/BOM/block-scalar contract and is not modified. */
    data class Declaration(
        val allowedTools: Set<String> = emptySet(),
        val disableModelInvocation: Boolean = false,
        val deprecated: Boolean = false,
        val replacement: String? = null,
        val version: String = "1.0.0",
        val generation: Int? = null,
    )

    data class Entry(
        val id: String,
        val name: String,
        val version: String,
        val origin: Origin,
        val digest: String,
        val generation: Int,
        val status: Status,
        val declaredTools: Set<String>,
        val effectiveTools: Set<String>,
        val replacement: String?,
        val indexCp: Int,
    )

    data class Registration(
        val accepted: List<Entry>,
        val rejected: List<String>,
        val generation: Int,
        val conflicts: Int,
    ) {
        val ok: Boolean get() = rejected.isEmpty()
    }

    data class Publication(
        val generation: Int,
        val publishedIds: List<String>,
        val withheldIds: List<String>,
        val usedCp: Int,
        val budgetCp: Int,
        val reason: String,
    ) {
        val ok: Boolean get() = reason == "ok"
        val dispatched: Boolean get() = ok && publishedIds.isNotEmpty()
    }

    enum class LoadVerdict(val wire: String) { ALLOW("allow"), DENY("deny") }

    data class LoadDecision(
        val verdict: LoadVerdict,
        val reason: String,
        val escalations: List<String>,
        val declaredCount: Int,
    ) {
        val allowed: Boolean get() = verdict == LoadVerdict.ALLOW
    }

    // ---------------------------------------------------------------- parsing

    /** Reads only the keys this layer owns. Unknown keys are ignored on
     *  purpose: a third-party frontmatter must not be able to widen policy. */
    fun parseDeclaration(rawMd: String): Declaration {
        val text = rawMd.removePrefix("\uFEFF")
        val lines = text.lines()
        if (lines.isEmpty() || lines[0].trim() != "---") return Declaration()
        var end = -1
        for (i in 1 until minOf(lines.size, MAX_FRONT_MATTER_LINES)) {
            if (lines[i].trim() == "---") { end = i; break }
        }
        if (end < 0) return Declaration()

        var tools = emptySet<String>()
        var manual = false
        var deprecated = false
        var replacement: String? = null
        var version = "1.0.0"
        var generation: Int? = null

        for (i in 1 until end) {
            val line = lines[i]
            val colon = line.indexOf(':')
            if (colon < 0) continue
            val key = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()
                .removeSurrounding("\"").removeSurrounding("'").trim()
            when (key) {
                "allowed-tools", "allowed_tools" ->
                    tools = value.split(Regex("[\\s,]+"))
                        .map { it.trim() }.filter { it.isNotEmpty() }
                        .take(MAX_DECLARED_TOOLS).toSet()
                "disable-model-invocation", "disable_model_invocation" ->
                    manual = truthy(value)
                "deprecated" -> deprecated = truthy(value)
                "replaced-by", "replaces", "replacement" ->
                    replacement = value.ifBlank { null }
                "version" -> version = value.ifBlank { "1.0.0" }
                "generation" -> generation = value.toIntOrNull()
            }
        }
        return Declaration(tools, manual, deprecated, replacement, version, generation)
    }

    private fun truthy(v: String): Boolean =
        v.equals("true", true) || v == "1" || v.equals("yes", true)

    // ------------------------------------------------------- policy intersection

    /** Tools a skill declaration tries to take that the host does not grant. */
    fun escalations(
        declared: Set<String>,
        hostAllowed: Set<String> = HOST_ALLOWED_TOOLS,
        hostDenied: Set<String> = HOST_DENIED_TOOLS,
    ): List<String> = declared.filter { it in hostDenied || it !in hostAllowed }.sorted()

    fun effectiveTools(
        declared: Set<String>,
        hostAllowed: Set<String> = HOST_ALLOWED_TOOLS,
        hostDenied: Set<String> = HOST_DENIED_TOOLS,
    ): Set<String> = if (declared.isEmpty()) {
        hostAllowed - hostDenied
    } else {
        declared.filter { it in hostAllowed && it !in hostDenied }.toSet()
    }

    /** Stable, redacted identity for one catalog generation. Not a content
     *  signature: content pins remain SkillDefinitionGuard's job. */
    fun generationOf(keys: List<String>): Int {
        var h = -3750763034362895579L
        for (k in keys.sorted()) {
            for (c in k) h = (h xor c.code.toLong()) * 1099511628211L
            h = h xor 0x9e3779b9L
        }
        return ((h xor (h ushr 32)).toInt()) and 0x7fffffff
    }

    fun digestOf(id: String, version: String): String {
        var h = -3750763034362895579L
        for (c in "$id@$version") h = (h xor c.code.toLong()) * 1099511628211L
        var z = h
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        z = z xor (z ushr 31)
        return (z ushr 24).toString(16).padStart(16, '0').take(16)
    }

    fun codePoints(text: String): Int =
        if (text.isEmpty()) 0 else text.codePointCount(0, text.length)

    // -------------------------------------------------------------- registration

    /** Registration is fail-fast per entry and must not silently skip a bad
     *  row: "registration failed, drop this skill" is exactly the failure mode
     *  that produces a silently different catalog. */
    fun register(entries: List<Entry>, generation: Int): Registration {
        val accepted = ArrayList<Entry>(entries.size)
        val rejected = ArrayList<String>(2)
        val ids = HashSet<String>(entries.size)
        val names = HashMap<String, String>(entries.size)
        val allIds = entries.map { it.id }.toSet()
        var conflicts = 0

        for (e in entries) {
            val replacement = e.replacement
            when {
                e.id.isBlank() -> rejected += "blank-id:missing-id"
                e.name.isBlank() -> rejected += "${e.id}:missing-name"
                !ids.add(e.id) -> { conflicts++; rejected += "${e.id}:duplicate-id" }
                names.putIfAbsent(e.name.lowercase(), e.id) != null -> {
                    conflicts++
                    rejected += "${e.id}:alias-conflict:${e.name.lowercase()}"
                }
                e.generation != generation -> rejected += "${e.id}:stale-generation"
                e.declaredTools.size > MAX_DECLARED_TOOLS ->
                    rejected += "${e.id}:too-many-declared-tools"
                e.status == Status.DEPRECATED && replacement.isNullOrBlank() ->
                    rejected += "${e.id}:deprecated-without-replacement"
                e.status == Status.DEPRECATED &&
                    (replacement == null || replacement !in allIds) ->
                    rejected += "${e.id}:replacement-unresolvable"
                e.status == Status.DEPRECATED &&
                    entries.firstOrNull { it.id == replacement }?.status == Status.DEPRECATED ->
                    rejected += "${e.id}:replacement-is-deprecated"
                else -> accepted += e
            }
        }
        return Registration(accepted, rejected, generation, conflicts)
    }

    // ---------------------------------------------------------------- publication

    /** Over budget is a REJECTED publication, never a truncated index. */
    fun publish(
        entries: List<Entry>,
        generation: Int,
        budgetCp: Int = DEFAULT_INDEX_BUDGET_CP,
        maxSlots: Int = MAX_CATALOG_SLOTS,
    ): Publication {
        val eligible = entries.filter {
            it.status == Status.ACTIVE && it.generation == generation
        }
        if (eligible.size > maxSlots) {
            return Publication(generation, emptyList(), entries.map { it.id },
                0, budgetCp, "slot-limit-exceeded")
        }
        var used = 0
        val published = ArrayList<String>(eligible.size)
        for (e in eligible) {
            val next = used + e.indexCp
            if (next > budgetCp) {
                return Publication(generation, emptyList(), entries.map { it.id },
                    next, budgetCp, "budget-exceeded")
            }
            used = next
            published += e.id
        }
        val publishedSet = published.toHashSet()
        val withheld = entries.filter { it.id !in publishedSet }.map { it.id }
        return Publication(generation, published, withheld, used, budgetCp, "ok")
    }

    // ------------------------------------------------------------------ loading

    /** A declaration that tries to widen the host policy is refused at LOAD
     *  time, before the SKILL.md body reaches the model. An empty declaration
     *  is not "isolated": the host defaults still apply and the decision says
     *  so explicitly. */
    fun decideDeclaration(
        declaration: Declaration,
        hostAllowed: Set<String> = HOST_ALLOWED_TOOLS,
        hostDenied: Set<String> = HOST_DENIED_TOOLS,
    ): LoadDecision {
        val escalations = escalations(declaration.allowedTools, hostAllowed, hostDenied)
        return when {
            escalations.isNotEmpty() -> LoadDecision(
                LoadVerdict.DENY, "skill-declared-tools-exceed-host-policy",
                escalations, declaration.allowedTools.size,
            )
            declaration.deprecated -> LoadDecision(
                LoadVerdict.DENY, "deprecated-skill-needs-replacement",
                emptyList(), declaration.allowedTools.size,
            )
            declaration.allowedTools.isEmpty() -> LoadDecision(
                LoadVerdict.ALLOW, "no-declaration-host-defaults-apply",
                emptyList(), 0,
            )
            else -> LoadDecision(
                LoadVerdict.ALLOW, "host-intersection-applied",
                emptyList(), declaration.allowedTools.size,
            )
        }
    }

    // ------------------------------------------------------------------ evidence

    /** One bounded NDJSON line. Never writes skill bodies, tool names from the
     *  declaration, paths, tokens or replacement prose. */
    fun line(r: Registration): String = buildString(220) {
        append("{\"event\":\"skill-manifest-register\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"generation\":").append(r.generation)
        append(",\"entries\":").append(r.accepted.size + r.rejected.size)
        append(",\"accepted\":").append(r.accepted.size)
        append(",\"rejected\":").append(r.rejected.size)
        append(",\"conflicts\":").append(r.conflicts)
        append(",\"ok\":").append(r.ok)
        append(",\"security_boundary\":false")
        append('}')
    }

    fun line(p: Publication): String = buildString(220) {
        append("{\"event\":\"skill-manifest-publish\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"generation\":").append(p.generation)
        append(",\"published\":").append(p.publishedIds.size)
        append(",\"withheld\":").append(p.withheldIds.size)
        append(",\"used_cp\":").append(p.usedCp)
        append(",\"budget_cp\":").append(p.budgetCp)
        append(",\"reason\":\"").append(esc(p.reason)).append('"')
        append(",\"ok\":").append(p.ok)
        append(",\"security_boundary\":false")
        append('}')
    }

    fun line(d: LoadDecision, skillId: String): String = buildString(220) {
        append("{\"event\":\"skill-manifest-load\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"skill\":\"").append(esc(skillId.take(64))).append('"')
        append(",\"verdict\":\"").append(d.verdict.wire).append('"')
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"declared_tools\":").append(d.declaredCount)
        append(",\"escalations\":").append(d.escalations.size)
        append(",\"security_boundary\":false")
        append('}')
    }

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
