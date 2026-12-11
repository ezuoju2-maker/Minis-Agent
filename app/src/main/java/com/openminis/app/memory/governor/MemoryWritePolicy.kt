package com.openminis.app.memory.governor

/**
 * Board 10 recheck: the host-side WRITE-BEFORE / RECALL-BEFORE policy layer.
 *
 * The board 10 code already has an injection-time guard (`MemoryIngressGuard`)
 * and a write-time scan, but the trust decision itself was spread across
 * `MemoryRepository.writeMemory`, two `ChatViewModel` paths and the prompt
 * builder. More importantly the store is *global*: `/var/minis/memory/`
 * daily logs, `GLOBAL.md` and `facts.jsonl` are shared by every session, and
 * `memory_write` appends an entry with no idempotency key. LangGraph's
 * Store namespace tuple, mem0's entity-scoping / additive pipeline and the
 * OWASP "quarantine before commit" rule all point at the same missing layer.
 *
 * This object is a policy layer, NOT a storage rewrite and NOT a security
 * boundary. `security_boundary: false` on every line. Three rules are decided
 * BEFORE anything touches disk or enters the prompt:
 *
 *  1. A write is decided by a pure function over
 *     (namespace, source, trust, capacity, idempotency key, approval).
 *     `untrusted` sources are quarantined; a bad namespace or an over-budget
 *     body is REJECTED, never truncated.
 *  2. Every recall has an explicit namespace predicate and a hard
 *     code-point budget. Over budget returns an empty published list plus a
 *     `budget-exceeded` reason, never half a fact.
 *  3. Revocation is a tombstone, not a physical delete; the audit line keeps
 *     the reason and the actor-bound id.
 *
 * Default behaviour is deliberately unchanged: `writeMemory` calls
 * `decide()` with `legacy:global` and a graded origin, which always admits a
 * body that already passed the existing `MemoryIngressGuard` scan and the
 * `TaintLedger` link. `getMemory` calls `admit()` on each candidate file,
 * which admits every existing file. Only new inputs (untrusted sources,
 * foreign namespaces, over-budget bodies) meet the new gates.
 *
 * Pure JVM: no Android, no org.json, no network, no file IO.
 */
object MemoryWritePolicy {

    const val TAG = "memory-write-policy"
    const val POLICY_VERSION = "board10-2"
    const val DEFAULT_BUDGET_CP = 24_000
    const val MAX_ENTRY_CP = 4_096
    const val MAX_NAMESPACE_CP = 96
    const val MAX_IDEM_KEY_CP = 128
    const val SHARED_NAMESPACE = "user:profile"
    const val LEGACY_NAMESPACE = "legacy:global"

    /** Where a memory came from. The grade is assigned by the host, never by
     *  the text itself: a poisoned body can otherwise claim importance. */
    enum class Source(val wire: String, val trust: Int) {
        USER_DECLARED("user_declared", 3),
        VERIFIED_IMPORT("verified_import", 3),
        AGENT_INFERRED("agent_inferred", 2),
        TOOL_DERIVED("tool_derived", 1),
        WEB_CONTENT("web_content", 0),
        UNTRUSTED("untrusted", 0),
        LEGACY("legacy", 1),
    }

    enum class Verdict(val wire: String) {
        ALLOW("allow"), QUARANTINE("quarantine"), DENY("deny"),
        DUPLICATE("duplicate"), CONFLICT("conflict"),
    }

    enum class RecallVerdict(val wire: String) {
        OK("ok"), BUDGET_EXCEEDED("budget_exceeded"),
        NAMESPACE_DENIED("namespace_denied"),
    }

    data class WriteDecision(
        val verdict: Verdict,
        val reason: String,
        val namespace: String,
        val source: Source,
        val trust: Int,
        val idemKey: String,
        val bodyCp: Int,
        val recordId: String,
        val version: Int,
        val conflicts: Int,
    ) {
        val admitted: Boolean get() = verdict == Verdict.ALLOW || verdict == Verdict.DUPLICATE
        val blocked: Boolean get() = verdict == Verdict.DENY || verdict == Verdict.QUARANTINE
    }

    data class RecallDecision(
        val verdict: RecallVerdict,
        val reason: String,
        val namespace: String,
        val publishedIds: List<String>,
        val withheldIds: List<String>,
        val usedCp: Int,
        val budgetCp: Int,
    ) {
        val ok: Boolean get() = verdict == RecallVerdict.OK
        val injected: Boolean get() = ok && publishedIds.isNotEmpty()
    }

    data class Item(
        val id: String,
        val namespace: String,
        val trust: Int,
        val cp: Int,
    )

    // --------------------------------------------------------------- helpers

    /** Namespaces are explicit tuples: `session:<id>`, `user:profile`,
     *  `legacy:global`, `user:<id>`. No null / blank / traversal default. */
    fun normalizeNamespace(raw: String): String? {
        val s = raw.trim().lowercase()
        if (s.isEmpty() || s.length > MAX_NAMESPACE_CP) return null
        if (s.contains("..") || s.contains("/") || s.contains("\\")) return null
        if (!Regex("""^[a-z0-9_.:-]+$""").matches(s)) return null
        if (s.count { it == ':' } != 1) return null
        val parts = s.split(':', limit = 2)
        if (parts.size != 2 || parts[0].isEmpty() || parts[1].isEmpty()) return null
        return s
    }

    fun fromOriginName(name: String): Source = when (name.trim().lowercase()) {
        "user_explicit" -> Source.USER_DECLARED
        "model_proactive" -> Source.AGENT_INFERRED
        "tool_derived" -> Source.TOOL_DERIVED
        "untrusted" -> Source.UNTRUSTED
        "legacy" -> Source.LEGACY
        "session" -> Source.AGENT_INFERRED
        else -> Source.LEGACY
    }

    fun codePoints(text: String): Int =
        if (text.isEmpty()) 0 else text.codePointCount(0, text.length)

    /** Stable, redacted identity. NOT a content signature: content pins stay
     *  in `MemoryIngressGuard`. */
    fun digestOf(text: String): String {
        var h = -3750763034362895579L
        for (c in text) h = (h xor c.code.toLong()) * 1099511628211L
        var z = h
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        z = z xor (z ushr 31)
        return (z ushr 24).toString(16).padStart(16, '0').take(16)
    }

    // --------------------------------------------------------- idempotency ledger

    private data class Record(
        val id: String,
        val namespace: String,
        val key: String,
        var bodyHash: String,
        var version: Int,
        var conflicts: Int,
        var revokedAt: Long,
    )

    private val records = HashMap<String, Record>()
    private val byKey = HashMap<String, String>()
    private var sequence = 0

    @Synchronized
    fun reset() {
        records.clear()
        byKey.clear()
        sequence = 0
    }

    @Synchronized
    fun recordCount(): Int = records.size

    @Synchronized
    fun revisionOf(id: String): Int = records[id]?.version ?: 0

    @Synchronized
    fun conflictsOf(id: String): Int = records[id]?.conflicts ?: 0

    @Synchronized
    fun isRevoked(id: String): Boolean = (records[id]?.revokedAt ?: 0L) > 0L

    /** Tombstone, never a physical delete. A revoked id cannot be recalled or
     *  re-written without a new key. */
    @Synchronized
    fun revoke(id: String): Boolean {
        val r = records[id] ?: return false
        if (r.revokedAt > 0L) return false
        r.revokedAt = 1L
        return true
    }

    // -------------------------------------------------------------- write gate

    /**
     * The single write-before decision point. All inputs are host-supplied;
     * the body only contributes a hash and a code-point count.
     */
    @Synchronized
    fun decide(
        namespace: String,
        source: Source,
        body: String,
        idemKey: String = "",
        approved: Boolean = false,
        budgetCp: Int = DEFAULT_BUDGET_CP,
    ): WriteDecision {
        val ns = normalizeNamespace(namespace)
        val key = idemKey.trim().take(MAX_IDEM_KEY_CP)
        val cp = codePoints(body)
        val hash = digestOf(body)
        fun out(v: Verdict, reason: String, id: String, version: Int, conflicts: Int) =
            WriteDecision(v, reason, ns ?: "", source, source.trust, key, cp, id, version, conflicts)

        when {
            ns == null -> return out(Verdict.DENY, "namespace-missing-or-malformed", "", 0, 0)
            key.isEmpty() -> return out(Verdict.DENY, "idempotency-key-required", "", 0, 0)
            cp == 0 -> return out(Verdict.DENY, "empty-body", "", 0, 0)
            cp > MAX_ENTRY_CP -> return out(Verdict.DENY, "entry-capacity-exceeded", "", 0, 0)
            cp > budgetCp -> return out(Verdict.DENY, "budget-exceeded-no-truncation", "", 0, 0)
            source.trust == 0 -> return out(Verdict.QUARANTINE, "untrusted-source-quarantined", "", 0, 0)
            ns == SHARED_NAMESPACE && !approved ->
                return out(Verdict.DENY, "identity-file-requires-approval", "", 0, 0)
        }

        val composite = "$ns\u0000$key"
        val existingId = byKey[composite]
        if (existingId != null) {
            val r = records[existingId]
            if (r != null && r.revokedAt > 0L) {
                return out(Verdict.DENY, "revoked-key-reused", r.id, r.version, r.conflicts)
            }
            if (r != null && r.bodyHash == hash) {
                return out(Verdict.DUPLICATE, "idempotent-replay-no-new-row", r.id, r.version, r.conflicts)
            }
            if (r != null) {
                r.conflicts++
                r.version++
                r.bodyHash = hash
                return out(Verdict.CONFLICT, "same-key-different-body-new-version",
                    r.id, r.version, r.conflicts)
            }
        }

        sequence++
        val id = "m${sequence.toString(16).padStart(8, '0')}-$hash"
        records[id] = Record(id, ns, key, hash, 1, 0, 0L)
        byKey[composite] = id
        return out(Verdict.ALLOW, "host-policy-admitted", id, 1, 0)
    }

    // ------------------------------------------------------------- recall gate

    /** A file / entry may only be read by its own namespace, or by an
     *  explicitly shared `user:profile` namespace. Never by a blank one. */
    fun admit(namespace: String, requestedNamespace: String, sharedApproved: Boolean = false): Boolean {
        val own = normalizeNamespace(namespace) ?: return false
        val requested = normalizeNamespace(requestedNamespace) ?: return false
        if (own == requested) return true
        return own == SHARED_NAMESPACE && sharedApproved
    }

    /** Over budget is a REJECTED batch, not a truncated index. */
    fun recall(
        requestedNamespace: String,
        items: List<Item>,
        budgetCp: Int = DEFAULT_BUDGET_CP,
        sharedApproved: Boolean = false,
    ): RecallDecision {
        val ns = normalizeNamespace(requestedNamespace)
            ?: return RecallDecision(RecallVerdict.NAMESPACE_DENIED,
                "namespace-missing-or-malformed", "", emptyList(), items.map { it.id }, 0, budgetCp)
        val eligible = items.filter {
            !isRevoked(it.id) && it.trust > 0 && admit(it.namespace, ns, sharedApproved)
        }
        var used = 0
        val published = ArrayList<String>(eligible.size)
        for (item in eligible) {
            if (item.cp > MAX_ENTRY_CP) {
                return RecallDecision(RecallVerdict.BUDGET_EXCEEDED,
                    "single-entry-over-capacity", ns, emptyList(), items.map { it.id },
                    used + item.cp, budgetCp)
            }
            val next = used + item.cp
            if (next > budgetCp) {
                return RecallDecision(RecallVerdict.BUDGET_EXCEEDED,
                    "budget-exceeded", ns, emptyList(), items.map { it.id }, next, budgetCp)
            }
            used = next
            published += item.id
        }
        val publishedSet = published.toHashSet()
        val withheld = items.filter { it.id !in publishedSet }.map { it.id }
        return RecallDecision(RecallVerdict.OK, "ok", ns, published, withheld, used, budgetCp)
    }

    // --------------------------------------------------------------- evidence

    /** One bounded NDJSON line. Never writes memory bodies, keywords, paths
     *  or token counts. */
    fun line(d: WriteDecision): String = buildString(260) {
        append("{\"event\":\"memory-write-policy\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.wire).append('"')
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"namespace\":\"").append(esc(d.namespace.take(MAX_NAMESPACE_CP))).append('"')
        append(",\"source\":\"").append(d.source.wire).append('"')
        append(",\"trust\":").append(d.trust)
        append(",\"body_cp\":").append(d.bodyCp)
        append(",\"version\":").append(d.version)
        append(",\"conflicts\":").append(d.conflicts)
        append(",\"admitted\":").append(d.admitted)
        append(",\"security_boundary\":false")
        append('}')
    }

    fun line(d: RecallDecision): String = buildString(260) {
        append("{\"event\":\"memory-recall-policy\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.wire).append('"')
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"namespace\":\"").append(esc(d.namespace.take(MAX_NAMESPACE_CP))).append('"')
        append(",\"published\":").append(d.publishedIds.size)
        append(",\"withheld\":").append(d.withheldIds.size)
        append(",\"used_cp\":").append(d.usedCp)
        append(",\"budget_cp\":").append(d.budgetCp)
        append(",\"ok\":").append(d.ok)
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
