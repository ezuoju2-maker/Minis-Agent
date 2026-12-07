# Context engineering

The model sees one request per turn. Its cost is driven by the prefix it can
reuse, not only by the number of tokens in the box.

## Layers

| Layer | Where | What it does |
|---|---|---|
| Meter | `data/ContextPolicy.kt`, `ContextSizeMeter` | estimates tokens, calibrates the estimate against reported usage |
| Ledger | `data/context/ContextLedger.kt` | splits the window into fixed / prompt / reply / reasoning / args / results / images |
| Trim | `tools/ToolResultTrim.kt` | keeps head, tail and error lines; folds repeated lines; marks structured payloads |
| Offload | `data/ContextOffload.kt` | writes oversized results to `/var/minis/offloads`, leaves a path in the conversation |
| Result cache | `tools/ToolResultCache.kt` | answers repeated read-only calls with a short pointer; writes invalidate |
| Compaction guard | `data/context/CompactionGuard.kt` | refuses a summary that does not actually shrink the history |
| Prefix stability | `data/context/PrefixStability.kt` | orders tools deterministically, fingerprints the request prefix, logs drift |
| Pressure-aware trim | `data/context/ContextPressure.kt` | tightens the per-tool cap as the window fills; never tightens error results |
| Cache hit ledger | `data/context/CacheHitLedger.kt` | per-turn hit rate, rolling average and a prefix diagnosis |

Pressure is applied in that order. A large result is trimmed, then offloaded;
repeated reads are stubbed; compaction is last. Compaction rewrites the prefix,
so it is deliberately the most expensive option.

The trim cap is not fixed. At 55% / 70% / 85% fill it goes to 75% / 55% /
40% of the per-tool limit, with a floor of 24 lines and 3,000 characters. An
error result keeps its full cap: a stack trace is the one output a long run
cannot afford to lose. Scaling happens before the result enters the history,
so no cached prefix is rewritten.

## Prefix stability

Prompt caches match the longest common prefix of consecutive requests. A tool
list whose order follows registration order, or a system prompt with a timestamp
near the front, moves the first differing byte and discards the cached state from
that point on. The measured effect in long agent runs is a full re-prefill of
10K–40K tokens.

Two rules hold here:

- Tool definitions are serialised in name order before the request is built.
  Dispatch is by name, so the order carries no behaviour.
- Stable text stays at the front of the system prompt. Per-query retrieval,
  memory fragments, skills, MCP descriptions, the todo list, the thread goal and
  runtime context are appended after it.

Each turn writes one `ctx-prefix` line and one `ctx-cache` line:

```json
{"seq":12,"turn":12,"prefix":"9e3c...","tools":42,"volatile":0,"stable":true,"first_diff_at":-1}
{"seq":12,"turn":12,"input":2100,"cache_read":17400,"cache_write":0,"hit_rate":0.892,"rolling_hit_rate":0.861,"low_streak":0,"diagnosis":"healthy"}
```

`volatile` counts timestamp, clock, UUID and long-id fragments found in the
system prompt. `stable:false` with a low `first_diff_at` means the prefix was
split early; that is the signal to check what moved into the front of the
prompt or changed in the tool set. The tool list passed to the provider is the
name-sorted list from `PrefixStability.stableOrder`, so registration order
cannot silently break the cache.

`hit_rate` is `cache_read / (input + cache_read + cache_write)`, the common
shape behind Anthropic, OpenAI and DeepSeek usage fields. Three consecutive
turns below 0.50 produce `sustained-low-hit-check-prefix`; a provider that
reports no cache at all produces `cache-not-reported`, so a missing metric is
never mistaken for a broken prefix.

## Memory retrieval

Recall is a separate layer from the context window: the window is *what the
model is holding now*, memory is *what it can go and find*. Three paths used to
disagree about what "relevant" means:

| Path | Before | Now |
| --- | --- | --- |
| `memory_get` (daily logs) | strict AND of keywords inside a ±2-line window, files visited in reverse-name order, no ranking | `MemoryRetrieval.rank()` over timestamped entries |
| `memory_fact` (facts.jsonl) | own confidence / occurrence / half-life decay | shares the recency half-life and importance vocabulary |
| `HybridMemoryIndex` (fact prompt injection) | BM25-ish sum that dropped every lexically-zero document; `rrfFuse` was dead code | two independent rankings fused by RRF |

`memory/retrieval/MemoryRetrieval.kt` implements the Generative Agents scoring
model — **recency × relevance × importance** — in one pure-JVM object:

- relevance is 85% IDF-weighted coverage over tokens and CJK bigrams
  (`MemoryTokens`) plus a 15% exact-phrase bonus — the bonus has its own slice
  so a saturated coverage cannot swallow it;
- recency is exponential decay with a 30-day half-life, matching the fact store;
- importance is supplied per document (`GLOBAL.md` 0.9, daily entries 0.5);
- ordering is stable (score desc, id asc), and each returned hit prints its
  three components so a bad recall can be diagnosed from the transcript.

A daily log is split into `<!-- timestamp -->` entries before ranking. A whole
file is too coarse: one old entry used to push a newer, more relevant one out
of the budget. The blank-query path is now a ranked dump instead of an
arbitrary first-500-lines slice, and the 30KB / 60-line caps spend themselves
on the best entries.

`HybridMemoryIndex` now builds lexical and vector rankings independently and
fuses them with reciprocal-rank fusion (RRF, `k=60`) before scoring, so the
vector leg can actually contribute. `MemoryFactRepository.recallForPrompt`
deliberately requires `lexical > 0` on top of that: facts are injected into the
prompt every turn, so a hash-collision false positive costs more than a missed
fact. **The vector is a signed FNV hashing
signature over the same tokens, not a semantic embedding.** It recovers shared
n-gram shape, never a synonym. That is a deliberate on-device trade-off, not an
oversight: no embedding model or cross-encoder reranker is bundled.

`MemoryRetrieval.evaluate()` runs a golden set and returns recall@k and MRR.
`EvalGoldenBehaviorTest` pins top-1 on a fixed corpus; `MemoryRetrievalTest`
pins the scorer and the evaluator. A retrieval change that drops recall is a
test failure, not a matter of opinion.

## What is deliberately not done

Deleting middle turns to save tokens changes the prefix at the deletion point.
On a long run that re-prefills everything kept after it, which costs more than
the tokens removed. Old tool results are cleared by offloading them to a path,
not by rewriting the history in place. Summaries are only used when the guard
proves they free space.

Semantic caching of model answers is not used: near-similar questions with an
opposite meaning would share a cached answer, and a wrong cached answer would be
treated as a fact on the next turn.

Semantic (embedding) recall is not used: a lexical miss cannot be rescued by a
synonym, and no cross-encoder reranker reorders the top candidates. There is no
sleep-phase consolidation either: daily logs accumulate, conflicting facts are
only partly reconciled by `MemoryFactRepository.upsert` (which currently breaks
ties with value length), and there is no provenance-aware contradiction
resolution or citation back to the originating session. Adding an on-device
embedding model would change the whole cost/latency envelope; until then the
missing semantic leg is a documented limit, not a claim.
