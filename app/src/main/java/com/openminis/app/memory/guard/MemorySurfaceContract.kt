package com.openminis.app.memory.guard

/**
 * Machine-readable capability contract for the memory surface (board 10).
 *
 * Boards 05–09 used the same PROVIDED / PARTIAL / ABSENT vocabulary. Board 09
 * declared 18 (10/2/6); board 10 declares **20 (11/3/6)** after the
 * 2026-12-11 recheck, which adds `NAMESPACE_ISOLATION_AND_IDEMPOTENT_WRITE` as
 * a PARTIAL row. It is not PROVIDED: the store is still a single global
 * `/var/minis/memory/` directory and a global `facts.jsonl`; the predicate,
 * idempotency key and budget live in a host-side policy layer, not in a
 * physically partitioned store. The original 19th row is the PROVIDED
 * recall-evaluation layer that the MCP and skill surfaces do not have: `MemoryRetrieval.evaluate()` computes
 * recall@k and MRR over a golden set, and `EvalGoldenBehaviorTest` pins top-1
 * on a fixed corpus. Declaring it ABSENT would erase existing work.
 *
 * The 2 PARTIAL rows are the ones board 10 improves but cannot finish:
 *  - **Memory poisoning defence** gains injection-time scanning, provenance
 *    grading, a MINJA-shaped pattern set, hidden-Unicode detection and a
 *    FNV/SHA-256 pin — but it is a heuristic. A paraphrased directive or a
 *    semantic multi-step chain leaves no marker; there is no LLM intent
 *    vetting. MINJA (arXiv 2601.05504) shows the attack needs only benign
 *    queries, so a regex is a speed bump, not a boundary.
 *  - **Knowledge-update resolution** gains explicit `supersede`, a revision
 *    counter and a retained `priorValues` history — but the *decision* is
 *    still made by hand-written rules, not by semantic contradiction
 *    detection. `docs/context-engineering.md` already admits the old
 *    `upsert` "breaks ties with value length" and that there is "no
 *    provenance-aware contradiction resolution".
 *
 * The 6 ABSENT rows are the structural gaps. LongMemEval (ICLR 2025) defines
 * five core long-term-memory abilities — information extraction, multi-session
 * reasoning, knowledge updates, temporal reasoning and **abstention**; this
 * repo covers the first three partially and has zero occurrences of
 * `abstention` / temporal arithmetic on the memory path. The 2026 agent-memory
 * survey收敛 on Working / Episodic / Semantic / Procedural four tiers but
 * notes that most systems still treat a chat log as episodic memory without a
 * real event-time-context structure, and that sleep-phase consolidation,
 * graph/entity memory and zero-trust governance are the open frontiers
 * (MemTrust, MemGen, HippoRAG, Mem0g). Neither an embedding model nor a
 * cross-encoder reranker is bundled — a deliberate on-device trade-off already
 * documented, not an oversight.
 *
 * Every line carries `security_boundary: false`. Pure JVM: no Android, no
 * org.json, no network.
 */
object MemorySurfaceContract {

    const val TAG = "memory-surface"
    const val POLICY_VERSION = "board10-1"
    const val FACT_CAPACITY = 2_000
    const val HALF_LIFE_DAYS = 30
    const val INJECT_LINE_CAP = 200
    const val LOOKBACK_DAYS = 30
    const val RECENT_FILES = 3

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        FOUR_TIER_MEMORY,
        AUTO_INJECTION,
        GLOBAL_MEMORY,
        STRUCTURED_FACTS,
        SALIENCE_SCORING,
        TRACE_DECAY,
        HYBRID_RETRIEVAL,
        GOLDEN_EVAL,
        REVOCATION,
        SESSION_SCOPING,
        CONTEXT_COMPACTION,
        MEMORY_POISONING_DEFENSE,
        KNOWLEDGE_UPDATE_RESOLUTION,
        NAMESPACE_ISOLATION_AND_IDEMPOTENT_WRITE,
        SEMANTIC_EMBEDDING_RECALL,
        TEMPORAL_REASONING,
        ABSTENTION,
        CONSOLIDATION_ADAPTIVE_FORGETTING,
        GRAPH_ENTITY_MEMORY,
        MEMORY_GOVERNANCE_AUDIT_CHAIN,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.FOUR_TIER_MEMORY, Status.PROVIDED,
            "working = the context window and ContextLedger; episodic = timestamped YYYY-MM-DD.md daily logs; semantic = facts.jsonl (subject/predicate/value); procedural = the SKILL.md system closed out by board 09"),
        GapFact(Gap.AUTO_INJECTION, Status.PROVIDED,
            "MemoryRepository.loadRecentDailyMemoryFragment() injects up to 3 recent files over a 30-day lookback, 200 lines each, with a 'N more lines, use memory_get' hint"),
        GapFact(Gap.GLOBAL_MEMORY, Status.PROVIDED,
            "GLOBAL.md is user-curated and writable; loadGlobalMemoryFragment() carries the 'background context, not standing instructions' prose boundary; GlobalMemoryWritableWordingTest pins the wording"),
        GapFact(Gap.STRUCTURED_FACTS, Status.PROVIDED,
            "MemoryFactRepository stores facts in facts.jsonl with confidence, occurrences, createdAt / updatedAt and sourceSessionId; CAPACITY 2,000"),
        GapFact(Gap.SALIENCE_SCORING, Status.PROVIDED,
            "MemoryRetrieval.rank() implements the Generative Agents recency / relevance / importance model: IDF-weighted lexical coverage over tokens + CJK bigrams, a 15% exact-phrase slice, stable score-desc/id-asc ordering, and per-hit component printout"),
        GapFact(Gap.TRACE_DECAY, Status.PROVIDED,
            "exponential 0.5^(days/30) half-life in both MemoryRetrieval.recency() and MemoryFactRepository.decayFactor(); future/clock-skewed timestamps are treated as fresh"),
        GapFact(Gap.HYBRID_RETRIEVAL, Status.PROVIDED,
            "HybridMemoryIndex builds independent BM25-ish lexical and signed-FNV hashing-vector rankings, fuses them with RRF (k=60), exposes fusionTrace(); recallForPrompt requires lexical > 0 to keep hash collisions out of the prompt"),
        GapFact(Gap.GOLDEN_EVAL, Status.PROVIDED,
            "MemoryRetrieval.evaluate() returns recall@k and MRR over a golden set; EvalGoldenBehaviorTest pins top-1 and MemoryRetrievalTest pins the scorer, so a retrieval regression is a test failure"),
        GapFact(Gap.REVOCATION, Status.PROVIDED,
            "MemoryRepository.revokeEntry() / replaceEntryBody() plus ChatViewModel.revokeMemoryWritesInDeletedMessages() cascade — deleting a message revokes the memory_write it produced"),
        GapFact(Gap.SESSION_SCOPING, Status.PROVIDED,
            "per-session /memory on-off switch gates both tools and injection; 30KB / 60-line / 500-line / 2,000-char output budgets; PrefixStability keeps per-query recall out of the cached prefix"),
        GapFact(Gap.CONTEXT_COMPACTION, Status.PROVIDED,
            "board 02 delivers ObservationMasker, AdaptiveCompactionThreshold, CompactionGuard, ContextOffload and the compact-marker divider; a compaction summary explicitly preserves unfinished multi-step goals"),

        GapFact(Gap.MEMORY_POISONING_DEFENSE, Status.PARTIAL,
            "board 10 adds MemoryIngressGuard: 16 pattern families including persistence-hijack / identity-redirect / cross-session-directive (MINJA-shaped), Unicode Tag U+E0000–U+E007F / zero-width / bidi detection, a 5-level Origin grade, an injection-time body gate and a FNV-1a 64 + SHA-256 pin re-verified at injection",
            residual = "regex + Unicode scanning is a heuristic: a paraphrased directive, a multi-step semantic chain or an LLM-native payload leaves no marker; no model-based intent vetting exists; GLOBAL.md is edited via file_read/file_edit and bypasses memory_write entirely, so injection time is the only choke point; pins live in memory and reset on restart",
            mitigation = "loadGlobalMemoryFragment() / loadRecentDailyMemoryFragment() neutralise a POISONED or CONTENT_CHANGED body and append BOUNDARY_NOTICE; memory_write records an origin grade linked to TaintLedger; every line carries security_boundary=false"),
        GapFact(Gap.KNOWLEDGE_UPDATE_RESOLUTION, Status.PARTIAL,
            "board 10 adds explicit supersede, a revision counter and retained priorValues history to MemoryFactRepository.upsert(), so a high-confidence old fact is no longer immortal and the old value is not silently erased",
            residual = "the decision is still rule-based (explicit flag + confidence + time), not semantic contradiction detection; no LLM judges whether 'I got a new hybrid bike' supersedes an earlier count; LongMemEval knowledge-update and temporal-reasoning cases remain unmeasured",
            mitigation = "priorValues plus sourceSessionId give a citation back to the originating session, which docs/context-engineering.md had explicitly listed as missing"),

        GapFact(Gap.NAMESPACE_ISOLATION_AND_IDEMPOTENT_WRITE, Status.PARTIAL,
            "board 10 recheck adds MemoryWritePolicy: explicit namespace tuples, a host-assigned Source/trust grade, a (namespace, idem-key) ledger with DUPLICATE / CONFLICT / tombstone revocation, a hard code-point budget that REJECTS an over-budget batch, and write-before / recall-before gates wired into MemoryRepository",
            residual = "the store itself is not partitioned: GLOBAL.md, the daily logs and facts.jsonl are still shared by every session, sourceSessionId is in-band provenance only, and the recall path still uses the existing truncation notes rather than returning a handle",
            mitigation = "MemoryWritePolicy.decide() is the write-before enforcement point and MemoryWritePolicy.admit()/recall() the recall-before predicate; three redacted NDJSON lines record verdicts, never memory bodies; security_boundary: false"),

        GapFact(Gap.SEMANTIC_EMBEDDING_RECALL, Status.ABSENT,
            "0 embedding models and 0 cross-encoder rerankers; HybridMemoryIndex's vector leg is a signed FNV hashing signature over the same tokens, explicitly NOT a semantic embedding",
            residual = "'remote work' will never match 'distributed workforce'; a lexical miss cannot be rescued by a synonym; docs/context-engineering.md already records this as a deliberate on-device cost/latency trade-off",
            mitigation = "IDF lexical coverage + CJK bigrams + exact-phrase bonus + RRF fusion over a hashing vector; the golden-set evaluator quantifies the resulting recall"),
        GapFact(Gap.TEMPORAL_REASONING, Status.ABSENT,
            "0 occurrences of temporal arithmetic on the memory path; timestamps drive only exponential recency decay and file naming",
            residual = "LongMemEval's temporal-reasoning cases ('how many months since my last museum visit') cannot be answered from stored timestamps; a 30-day half-life is a ranking signal, not a clock",
            mitigation = "each daily entry carries a `<!-- yyyy-MM-dd HH:mm:ss -->` marker and GLOBAL.md / facts carry updatedAt, so the raw evidence exists for a future temporal layer"),
        GapFact(Gap.ABSTENTION, Status.ABSENT,
            "0 occurrences of abstention / 'I don't know' gating on the recall path; memory_get returns 'No matches found for keywords' but nothing tells the model when a retrieved fragment is insufficient to answer",
            residual = "LongMemEval lists abstention as one of five core abilities; without it an agent confabulates an answer from a weak lexical hit instead of saying the memory does not contain the fact",
            mitigation = "ranked hits print relevance / recency / importance components and recallForPrompt requires a real lexical hit, so a false positive is visible but not suppressed"),
        GapFact(Gap.CONSOLIDATION_ADAPTIVE_FORGETTING, Status.ABSENT,
            "no sleep-phase consolidation; daily logs accumulate forever, facts are trimmed only by CAPACITY 2,000 sorted by updatedAt, and decay affects ranking but never deletes",
            residual = "docs/context-engineering.md: 'There is no sleep-phase consolidation either: daily logs accumulate'; arXiv 2605.08538 models consolidation, interference-based forgetting and reconsolidation as essential maintenance that improves retrieval accuracy",
            mitigation = "30-day half-life downgrades stale items in ranking; revocation cascades remove memories tied to deleted messages; 30KB / 200-line injection budgets bound what enters context"),
        GapFact(Gap.GRAPH_ENTITY_MEMORY, Status.ABSENT,
            "no entity/relationship graph, no typed edges, no multi-hop traversal; facts are flat (subject, predicate, value) triples in a JSONL file",
            residual = "Mem0g / HippoRAG / GAAMA show graph memory preserves how facts connect across sessions and tracks preference changes; a flat triple store cannot answer 'what changed between these two sessions' structurally",
            mitigation = "the (subject, predicate) key gives a stable entity-attribute identity and the new priorValues history records value changes over time"),
        GapFact(Gap.MEMORY_GOVERNANCE_AUDIT_CHAIN, Status.ABSENT,
            "0 occurrences of AuditChain.append on the memory path; board 10's memory-ingress lines go to android.util.Log, not to board 04's tamper-evident chain; no detached signature, no approval / revocation record anchored outside the process",
            residual = "a persistent memory outlives every session, yet rewriting the log and recomputing pins yields a self-consistent history; 2026's MemTrust frames zero-trust / hardware-grade governance as the open frontier",
            mitigation = "one redacted NDJSON line per write / injection records id, origin, fingerprint, status and rule names; sourceSessionId and priorValues provide in-band provenance"),
    )

    val BY_GAP: Map<Gap, GapFact> = GAPS.associateBy { it.gap }

    fun status(g: Gap): Status = BY_GAP.getValue(g).status

    fun absent(): List<Gap> = GAPS.filter { it.status == Status.ABSENT }.map { it.gap }

    fun partial(): List<Gap> = GAPS.filter { it.status == Status.PARTIAL }.map { it.gap }

    fun counts(): Triple<Int, Int, Int> = Triple(
        GAPS.count { it.status == Status.PROVIDED },
        GAPS.count { it.status == Status.PARTIAL },
        GAPS.count { it.status == Status.ABSENT },
    )

    /** Compensating controls derived from what is NOT fully provided. */
    fun requiredGates(): List<String> {
        val gates = LinkedHashSet<String>()
        gates += listOf(
            "four_tier_memory", "auto_injection", "global_memory", "structured_facts",
            "salience_scoring", "trace_decay", "hybrid_retrieval", "golden_eval",
            "revocation", "session_scoping", "context_compaction",
        )
        if (status(Gap.MEMORY_POISONING_DEFENSE) != Status.PROVIDED) {
            gates += listOf("memory_ingress_guard", "write_time_scan", "injection_time_reverify",
                "provenance_grade", "taint_ledger_link", "minja_patterns", "hidden_unicode_scan",
                "boundary_notice", "body_withhold", "reapproval_on_tamper")
        }
        if (status(Gap.KNOWLEDGE_UPDATE_RESOLUTION) != Status.PROVIDED) {
            gates += listOf("explicit_supersede", "revision_counter", "prior_values_history",
                "conflict_resolution_rules", "session_citation")
        }
        if (status(Gap.NAMESPACE_ISOLATION_AND_IDEMPOTENT_WRITE) != Status.PROVIDED) {
            gates += listOf("namespace_predicate", "idempotency_key",
                "write_policy_decision", "recall_budget_gate", "tombstone_revocation")
        }
        if (status(Gap.SEMANTIC_EMBEDDING_RECALL) == Status.ABSENT) {
            gates += listOf("semantic_gap", "lexical_fallback", "rrf_fusion", "golden_regression")
        }
        if (status(Gap.TEMPORAL_REASONING) == Status.ABSENT) gates += "temporal_reasoning_gap"
        if (status(Gap.ABSTENTION) == Status.ABSENT) gates += listOf("abstention_gap", "confabulation_gap")
        if (status(Gap.CONSOLIDATION_ADAPTIVE_FORGETTING) == Status.ABSENT) {
            gates += listOf("consolidation_gap", "adaptive_forgetting_gap", "injection_budget")
        }
        if (status(Gap.GRAPH_ENTITY_MEMORY) == Status.ABSENT) gates += "graph_memory_gap"
        if (status(Gap.MEMORY_GOVERNANCE_AUDIT_CHAIN) == Status.ABSENT) {
            gates += listOf("audit_chain_gap", "governance_anchor_gap", "detached_signature_gap")
        }
        return gates.toList()
    }

    /** One bounded NDJSON line per write / prompt build. No memory content, no token. */
    fun line(memory: String = ""): String = buildString(680) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        if (memory.isNotEmpty()) append(",\"memory\":\"").append(esc(memory.take(MAX_NAME_CHARS))).append('"')
        append(",\"fact_capacity\":").append(FACT_CAPACITY)
        append(",\"half_life_days\":").append(HALF_LIFE_DAYS)
        append(",\"inject_line_cap\":").append(INJECT_LINE_CAP)
        append(",\"lookback_days\":").append(LOOKBACK_DAYS)
        append(",\"recent_files\":").append(RECENT_FILES)
        append(",\"capabilities\":").append(GAPS.size)
        append(",\"provided\":").append(provided)
        append(",\"partial\":").append(partial)
        append(",\"absent\":").append(absent)
        append(",\"absent_names\":\"")
            .append(esc(absent().joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"partial_names\":\"")
            .append(esc(partial().joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"required_gates\":").append(gates.size)
        append(",\"gates\":\"").append(esc(gates.joinToString(","))).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    private const val MAX_NAME_CHARS = 96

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
