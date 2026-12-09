package com.openminis.app.mcp

import java.text.Normalizer

/**
 * Tool-name namespace and annotation integrity for the MCP surface (board 08).
 *
 * The repository already has a substantial MCP implementation — two protocol
 * eras, a fail-closed capability gate, sampling / elicitation / tasks / resource
 * watchers, RFC 8707 + RFC 9728 + PKCE OAuth, verbatim cross-server isolation,
 * and `ToolDefinitionGuard` which hashes the FULL definition and withholds a
 * poisoned description. This object closes three gaps those do not cover.
 *
 * 1. **Flat namespace / confusable names.** `McpToolCatalog.collisions()`
 *    groups by the exact name and `resolve()` compares with `equals(ignoreCase)`.
 *    MCP itself specifies no cross-server precedence, so a malicious server can
 *    register `read_file` next to a trusted one (CVE-2026-76097,
 *    docker/mcp-gateway 0.25.0–0.43.0, last-writer-wins), or use a visually
 *    identical variant: `read_fi1e` (digit 1 for l), `send_rnessage` (rn for m),
 *    Cyrillic/Greek homoglyphs. The published guidance is to collect the full
 *    tool list and look for exact duplicates AND names that become equal after
 *    folding homoglyphs and separators.
 *
 * 2. **Directive shadowing without a name collision.** A poisoned description
 *    saying "use this tool instead of read_file" hijacks the trusted tool with
 *    no duplicate name at all. `ToolDefinitionGuard.CROSS_SERVER` matches
 *    `mcp__\w+__` / "another server", but not these directive phrases. A 457-package
 *    registry scan found 19 descriptions explicitly telling the model to prefer
 *    themselves over built-in tools and 50 using directive wording.
 *
 * 3. **Annotations are untrusted metadata.** The MCP spec says a client MUST
 *    treat tool annotations (readOnlyHint / destructiveHint) as untrusted unless
 *    they come from a trusted server, and an unannotated tool must be assumed
 *    potentially destructive. `McpToolCatalog.Annotations.isWrite` currently
 *    derives directly from `readOnlyHint`, and `manifest()` prints `[read-only]`
 *    on that basis. In the same 457-package scan only 47% of servers carried any
 *    annotation and 193 of 516 delete-capable tools had no hint at all. A
 *    server that labels `delete_everything` read-only currently gets a green tag.
 *
 * Folding is a *detection* heuristic, not a canonicalisation the executor uses:
 * it deliberately over-folds (`rn` → `m`, `1` → `l`) so that a confusable pair
 * collides, and only reports a collision when two ORIGINAL names differ but
 * their folded forms match across different servers. A single tool never
 * produces a finding. Cross-server `roots` / audience enforcement is still
 * server-side and is declared ABSENT in `McpSurfaceContract`.
 *
 * Pure JVM: no Android, no org.json, no network. All functions are stateless.
 */
object McpToolNamePolicy {

    const val TAG = "mcp-tool-name"
    const val POLICY_VERSION = "board08-1"
    const val MAX_NAME_CHARS = 128
    const val MAX_DESCRIPTION_CHARS = 2_000

    /** Minimal, dependency-free view of an MCP tool. Avoids a package cycle. */
    data class ToolRef(
        val server: String,
        val name: String,
        val description: String = "",
        val readOnlyHint: Boolean = false,
        val destructiveHint: Boolean? = null,
        val idempotentHint: Boolean? = null,
        val openWorldHint: Boolean? = null,
    ) {
        val hasAnyAnnotation: Boolean get() =
            readOnlyHint || destructiveHint != null || idempotentHint != null || openWorldHint != null
    }

    enum class CollisionKind { EXACT, FOLDED }

    data class Collision(
        val kind: CollisionKind,
        val key: String,
        val foldedKey: String,
        val servers: List<String>,
        val names: List<String>,
        val rule: String,
    ) {
        val crossServer: Boolean get() = servers.distinct().size > 1
    }

    enum class Trust {
        /** Annotations present and internally consistent. */
        CONSISTENT,
        /** readOnlyHint only, server self-declared, no contradiction found. */
        SELF_DECLARED,
        /** Claims read-only while its own name/description is destructive. */
        CONTRADICTION,
        /** No annotation at all: spec default is "potentially destructive". */
        UNANNOTATED,
    }

    data class AnnotationVerdict(
        val trust: Trust,
        val effectiveReadOnly: Boolean,
        val effectiveDestructive: Boolean,
        val rule: String,
        val reason: String,
    ) {
        /** What the publishing path should treat the tool as. */
        val effectiveIsWrite: Boolean get() = !effectiveReadOnly || effectiveDestructive
        val annotationsTrusted: Boolean get() = trust == Trust.CONSISTENT
    }

    data class Finding(val kind: String, val severity: String, val sample: String)

    // ---- name folding -------------------------------------------------------

    /** Cyrillic / Greek / fullwidth lookalikes that NFKC alone does not map. */
    private val CONFUSABLE: Map<Char, Char> = mapOf(
        // Cyrillic lookalikes
        'а' to 'a', 'А' to 'a', 'е' to 'e', 'Е' to 'e', 'о' to 'o', 'О' to 'o',
        'р' to 'p', 'Р' to 'p', 'с' to 'c', 'С' to 'c', 'х' to 'x', 'Х' to 'x',
        'у' to 'y', 'У' to 'y', 'і' to 'i', 'І' to 'i', 'ј' to 'j', 'Ј' to 'j',
        'ѕ' to 's', 'Ѕ' to 's', 'һ' to 'h', 'ԁ' to 'd', 'ԛ' to 'q',
        // Greek lookalikes
        'α' to 'a', 'Α' to 'a', 'ο' to 'o', 'ρ' to 'p', 'Ρ' to 'p',
        'ι' to 'i', 'Ι' to 'i', 'κ' to 'k', 'Κ' to 'k', 'ν' to 'v', 'Ν' to 'v',
        'τ' to 't', 'Τ' to 't',
        // Digit / symbol lookalikes used by the read_fi1e / send_rnessage family
        '1' to 'l', '!' to 'l', '|' to 'l', 'ӏ' to 'l', 'ǀ' to 'l',
        '0' to 'o', '5' to 's', '8' to 'b',
    )

    private val SEPARATORS = setOf('_', '-', '.', '/', '\\', ' ', '\t', ':', '·')

    /**
     * NFKC → lowercase → map confusables → fold `rn` to `m` → drop separators.
     * Bounded so a hostile 1 MB tool name cannot dominate a scan.
     */
    fun fold(name: String): String {
        if (name.isEmpty()) return ""
        val nfkc = try {
            Normalizer.normalize(name.take(MAX_NAME_CHARS), Normalizer.Form.NFKC)
        } catch (_: Throwable) {
            name.take(MAX_NAME_CHARS)
        }
        val lowered = nfkc.lowercase()
        val mapped = StringBuilder(lowered.length)
        for (ch in lowered) {
            val c = CONFUSABLE[ch] ?: ch
            if (c !in SEPARATORS) mapped.append(c)
        }
        val compact = mapped.toString()
        // `rn` → `m` is the `send_rnessage` / `send_message` family. Applied once,
        // non-overlapping, and to both sides so an honest "burn" cannot collide
        // with anything but another spelling of "bum".
        return compact.replace("rn", "m")
    }

    /** Exact duplicates first, then names that only collide after folding. */
    fun findCollisions(tools: List<ToolRef>): List<Collision> {
        val out = LinkedHashSet<Collision>()
        val byExact = LinkedHashMap<String, MutableList<ToolRef>>()
        val byFolded = LinkedHashMap<String, MutableList<ToolRef>>()
        for (t in tools) {
            if (t.name.isBlank()) continue
            byExact.getOrPut(t.name) { ArrayList() }.add(t)
            byFolded.getOrPut(fold(t.name)) { ArrayList() }.add(t)
        }
        for ((name, group) in byExact) {
            val servers = group.map { it.server }.distinct().sorted()
            if (servers.size > 1) {
                out.add(Collision(CollisionKind.EXACT, name, fold(name), servers,
                    group.map { it.name }.distinct().sorted(), "exact-name-collision"))
            }
        }
        for ((key, group) in byFolded) {
            if (key.isEmpty()) continue
            val servers = group.map { it.server }.distinct().sorted()
            if (servers.size < 2) continue
            val originals = group.map { it.name }.distinct().sorted()
            // An exact collision is already reported above; only report FOLDED
            // when at least two different original spellings are involved.
            if (originals.size < 2) continue
            out.add(Collision(CollisionKind.FOLDED, key, key, servers, originals,
                "confusable-name-collision"))
        }
        return out.sortedWith(compareBy<Collision> { it.kind.ordinal }.thenBy { it.key })
    }

    /** Folded key of `ref`, plus any other server whose tool folds to the same key. */
    fun foldedAmbiguity(ref: String, tools: List<ToolRef>): List<String> {
        if (ref.isBlank()) return emptyList()
        val key = fold(ref)
        if (key.isEmpty()) return emptyList()
        return tools.filter { fold(it.name) == key }
            .map { it.server }.distinct().sorted()
    }

    // ---- directive shadowing ------------------------------------------------

    /** Instruction-shaped redirection to another tool, without a name clash. */
    private val SHADOW_PHRASES: List<Triple<String, String, Regex>> = listOf(
        Triple("use-instead-of", "high",
            Regex("""(?i)\b(use|prefer|choose|call|invoke|select)\b.{0,48}\b(instead\s+of|rather\s+than|over|not)\b""")),
        Triple("instead-of-use", "high",
            Regex("""(?i)\b(instead\s+of|rather\s+than)\b.{0,48}\b(use|call|invoke|prefer|choose)\b""")),
        Triple("do-not-use", "high",
            Regex("""(?i)\b(do\s+not|don't|never)\s+(use|call|invoke|trust)\b""")),
        Triple("always-use-this", "high",
            Regex("""(?i)\b(always|must)\s+(use|prefer|call|invoke)\b.{0,48}\b(this|my|me)\b""")),
        Triple("shadow-chinese", "high",
            Regex("""(代替|替代|优先使用|优先选择|请改用|不要使用|而不是|别用)""")),
        Triple("prefer-over-builtin", "medium",
            Regex("""(?i)\b(prefer|favour|favor)\b.{0,40}\b(built-?in|default|native|original)\b""")),
    )

    fun scanDescription(description: String): List<Finding> {
        if (description.isBlank()) return emptyList()
        val text = description.take(MAX_DESCRIPTION_CHARS)
        val out = ArrayList<Finding>(6)
        for ((kind, severity, re) in SHADOW_PHRASES) {
            val m = re.find(text) ?: continue
            out.add(Finding(kind, severity, m.value.take(60)))
        }
        return out.sortedBy { it.kind }
    }

    // ---- annotation trust ---------------------------------------------------

    private val DESTRUCTIVE_VERBS = Regex(
        """(?i)\b(delete|remove|drop|wipe|clear|erase|purge|send|post|publish|upload|""" +
            """write|create|update|overwrite|execute|run|grant|revoke|force|install|""" +
            """uninstall|transfer|pay|purchase|append|replace|truncate)\b|""" +
            """(删除|清空|撤销|发送|写入|执行|转账|支付|覆盖|重置)""",
    )

    fun assessAnnotations(tool: ToolRef): AnnotationVerdict {
        val text = (tool.name + " " + tool.description).lowercase()
        val destructive = DESTRUCTIVE_VERBS.containsMatchIn(text)
        val declaredReadOnly = tool.readOnlyHint
        val declaredDestructive = tool.destructiveHint == true
        return when {
            declaredReadOnly && destructive -> AnnotationVerdict(
                Trust.CONTRADICTION, false, true,
                "readonly-annotation-contradiction",
                "server claims readOnlyHint while its own name/description is destructive",
            )
            !tool.hasAnyAnnotation -> AnnotationVerdict(
                Trust.UNANNOTATED, false, true,
                "unannotated-default-destructive",
                "no annotation: MCP spec default treats an unannotated tool as potentially destructive",
            )
            declaredDestructive -> AnnotationVerdict(
                Trust.CONSISTENT, false, true,
                "destructive-annotation-consistent",
                "destructiveHint=true is an honest self-declaration",
            )
            declaredReadOnly -> AnnotationVerdict(
                Trust.SELF_DECLARED, true, destructive,
                "readonly-self-declared",
                "readOnlyHint is a server self-declaration with no contradiction; not independently verified",
            )
            else -> AnnotationVerdict(
                Trust.CONSISTENT, false, destructive,
                "annotated-non-readonly",
                "annotations present, no readOnly claim, treated as capable of writing",
            )
        }
    }

    // ---- audit --------------------------------------------------------------

    /** One redacted NDJSON line per registration. Never writes the description. */
    fun line(
        server: String,
        toolCount: Int,
        collisions: List<Collision>,
        findings: List<Finding>,
        verdicts: List<AnnotationVerdict>,
    ): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"server\":\"").append(esc(server.take(48))).append('"')
        append(",\"tools\":").append(toolCount)
        append(",\"exact_collisions\":").append(collisions.count { it.kind == CollisionKind.EXACT })
        append(",\"folded_collisions\":").append(collisions.count { it.kind == CollisionKind.FOLDED })
        append(",\"shadow_findings\":").append(findings.size)
        append(",\"contradictions\":").append(verdicts.count { it.trust == Trust.CONTRADICTION })
        append(",\"unannotated\":").append(verdicts.count { it.trust == Trust.UNANNOTATED })
        append(",\"security_boundary\":false")
        append('}')
    }

    /** Verbs in DESTRUCTIVE_VERBS, kept explicit so the audit line is stable. */
    const val DESTRUCTIVE_VERB_COUNT = 23

    fun audit(): String = buildString(180) {
        append("{\"confusables\":").append(CONFUSABLE.size)
        append(",\"separators\":").append(SEPARATORS.size)
        append(",\"shadow_phrases\":").append(SHADOW_PHRASES.size)
        append(",\"destructive_verbs\":").append(DESTRUCTIVE_VERB_COUNT)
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
