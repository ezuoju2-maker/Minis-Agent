# Provider and wire adapters

The model sees one `LLMProvider` interface. Under it sit four *wire dialects*
that are not interchangeable — "OpenAI-compatible" alone covers two. This file
is the map of what differs, what is normalised, and what is deliberately left
alone.

`LLMProvider` (`provider/LLMProvider.kt`) is the contract: `sendMessage` and
`streamMessage`, both routed through `sendMessageClamped` /
`streamMessageClamped` so `clampThinkingLevel`, `effectiveMaxOutputTokens` and
`streamTextIsMonolithic` apply once. `ProviderFactory` chooses the adapter;
`ChatViewModel` only wires it.

## The four dialects

| | Chat Completions | Responses | Anthropic Messages | Gemini generateContent |
|---|---|---|---|---|
| Adapter | `OpenAIProvider` | `OpenAIProvider(useResponsesAPI)` | `AnthropicProvider` | `GeminiProvider` |
| Auth | `Authorization: Bearer` | `Authorization: Bearer` | `x-api-key` + `anthropic-version` | `x-goog-api-key` / OAuth |
| Input field | `messages[]` | `input[]` items | `messages[]` | `contents[].parts[]` |
| System | `role: system` message | `instructions` | top-level `system` | `systemInstruction` |
| Tool declaration | `tools[].function` | `tools[]` flat | `tools[]` + `input_schema` | `tools[].functionDeclarations[]` |
| Tool call id | `tool_calls[].id` | `call_id` (+ item `id`) | `tool_use.id` | `functionCall.id` (3.x) |
| Tool result | `role: tool` message | `function_call_output` item | `tool_result` block in a user message | `functionResponse` part |
| End condition | `finish_reason` | `status` + `output` | `stop_reason` | `finishReason` / `functionCall` |
| Max output | `max_tokens` | `max_output_tokens` | `max_tokens` | `generationConfig.maxOutputTokens` |

Two OpenAI-side pairings exist because a Responses `function_call` item carries
both an item `id` and a `call_id`, while Chat Completions has a single
`tool_calls[].id`: `provider/openai/ResponsesToolPairing.kt` and
`ChatCompletionsToolPairing.kt`. `provider/ToolPairing.kt`, `ToolJsonRepair.kt`
and `WireSanitize.kt` are the shared wire hygiene layer; `DsmlLeak.kt` stops
model markup leaking into user-visible text.

## Thinking / reasoning passback

This is the part that cannot be copied between adapters:

- **Anthropic** emits a `thinking` block plus an opaque `signature`. The
  signature must be passed back verbatim on later turns; a missing or edited
  one is rejected.
- **Gemini** marks a part with `thought: true` and attaches `thoughtSignature`.
  Documentation from Google is explicit: signatures are variable-length opaque
  payloads with no TTL, must never be truncated, split or merged, and are only
  valid for the model family/tier that produced them. Sending an incompatible
  one still returns 200 but the service drops the thinking context.
- **OpenAI-family** relays use the non-standard `reasoning_content` field;
  Responses API reasoning items carry their own ids and are replayed only to
  the API that produced them. `provider/openai/ReasoningDetails.kt` holds the
  shape.
- **Effort conversion** is not portable: OpenAI uses `low/medium/high`,
  Anthropic a token budget, Gemini `thinkingConfig`.
  `provider/thinking/ThinkingRuleResolver.kt` and `ThinkingWireFormat.kt` own
  the per-family rules; `ThinkingLevelCatalog` caps the level per model.

`ThinkingWireGoldenSnapshotTest`, `ThinkingPassbackMatrixTest` and
`GeminiParallelThoughtSignatureTest` pin these on the wire rather than by
prose.

## Prompt caching and usage

| | Cache breakpoints | Usage field names |
|---|---|---|
| Anthropic | `cache_control` on content blocks (or automatic top-level) | `input_tokens`, `output_tokens`, `cache_creation_input_tokens`, `cache_read_input_tokens` |
| Chat Completions | provider-specific `cache_control` passthrough | `prompt_tokens`, `completion_tokens`, `prompt_tokens_details.cached_tokens` |
| Responses | — | `input_tokens`, `output_tokens`, `input_tokens_details.cached_tokens`, `output_tokens_details.reasoning_tokens` |
| Gemini | `cachedContent` | `promptTokenCount`, `candidatesTokenCount`, `thoughtsTokenCount`, `cachedContentTokenCount` |

`usage/ProviderUsage.kt` is the single normaliser: `anthropic`, `openAIChat`,
`openAIResponses` and `gemini` all produce one `UsageChunk` → `LLMUsage`.
`UsageChunkMerger` handles the fact that a stream reports usage in more than
one chunk. Cache hit rate and prefix drift are tracked by
`data/context/CacheHitLedger.kt` and `PrefixStability.kt`.

Streaming does **not** return usage by default on OpenAI-compatible wires:
`OpenAIProvider` explicitly sends `stream_options.include_usage`. A stream that
ends without `[DONE]` or `finish_reason` is a retryable transient failure —
`failOnSilentEmptyCompletion` and `withIdleTimeout` in `LLMProvider.kt` own
that decision, and `StreamDropNoFinishTest` pins it.

## HTTP error taxonomy

Three adapters used to carry three copies of `mapHttpError`, each with its own
`transientCodes = setOf(500, 502, 503, 504, 529)`. `provider/RetryPolicy.kt`
held a fourth table (`408 / 409 / 425 / 429 / 5xx except 501`) used by the
loop. The same 522 therefore arrived as a `ProviderError` from the adapter
while the loop still considered its status retryable.

`provider/HttpErrorClassifier.kt` is now the single taxonomy. Each adapter
keeps only its wire's error *message* shape and delegates the decision:

1. `401 / 403` → `InvalidApiKey`
2. `429` → `RateLimited`, with the server's `Retry-After` / gRPC `retryDelay`
3. OpenAI `503` containing `no_available_providers` or `model_not_found` →
   `ProviderError` (no capacity for that model; retrying the same model cannot
   help, the group must switch)
4. any `5xx` except `501` → `TransientError`, using the **same**
   `RetryPolicy.isRetryableStatus` the loop uses for its back-off
5. everything else → `ProviderError` carrying its `httpStatus`

Two channels are deliberate, not an oversight: `408 / 409 / 425` stay
`ProviderError` with `httpStatus`, so `RetryPolicy.retryDelayFor` retries them
via `isRetryableStatus(statusCode)` **and** `isFallbackable` still switches
model once retries are exhausted. Reclassifying them as `TransientError` would
silently drop that fallback. `LLMError.isRetryable` is a type-level helper used
by `CorrectionFallback.routeClass`; the loop's decision is the policy in
`RetryPolicy`, not that flag.

`HttpErrorClassifier.line()` emits a single NDJSON line (`wire`, `status`,
`category`, `class`, `http_status`, `retry_after_ms`, `server_error`) so a bad
classification is diagnosable after the fact.

**Qoder is deliberately not routed through the classifier.** Its failures are
business codes (`105` = expired login, `10605` = queued, `402` = quota…), and
an HTTP `403` there means "queued, wait with the server's delay", not "invalid
key" — `auth/QoderApi.kt` parses the queue delay from it. Forcing that into a
status table would break `QoderQueueTest`.

## Model access contract (board 11)

Three pure-JVM objects live in `provider/contract/`. Policy version:
`board11-1`. None of them replaces the adapters, `RetryPolicy`,
`HttpErrorClassifier` or `ProviderUsageParser`; they close gaps those layers do
not own. Every audit line is redacted NDJSON with
`security_boundary: false` — no key, no URL, no prompt body.

**`ProviderWireContract`** — request preflight and response postflight.

- A nine-capability `CapabilityMatrix` with a three-state `Certainty`
  (`DECLARED_TRUE` / `DECLARED_FALSE` / **UNKNOWN**) and a `DeclaredSource`
  trust ladder (`USER_OVERRIDE` → `ENDPOINT_REPORTED` → `CATALOG` →
  `PROVIDER_DEFAULT` → `HEURISTIC` → `ABSENT`). A provider-wide modality
  default — exactly what `LLMModel.effectiveInputModalities` returns — is a
  **guess**, so it stays UNKNOWN. Only an endpoint-reported modality list can
  produce DECLARED_TRUE / DECLARED_FALSE. UNKNOWN is never coerced to TRUE.
- `preflight()` returns `ALLOW / ALLOW_WITH_WARNING / BLOCK`. A required
  capability that is DECLARED_FALSE blocks; one that is UNKNOWN warns with a
  concrete mitigation. A context window that came from `HEURISTIC` / `ABSENT`
  (the hard-coded 128,000 fallback in both `LLMModel` and
  `ModelContextWindowHeuristic`) is called out when the estimate is within
  10% of it. `buildFallbackProviders()` is the runtime enforcement point: a
  candidate that cannot serve the request shape is skipped instead of being
  tried and failing upstream.
- `postflight()` maps the four wires' finish reasons into one `FinishReason`
  enum **and retains `providerReason`, `providerPath` and a content-free
  `rawRef`**. `StopReasons.isMaxTokens()` folds `length` / `max_tokens` /
  `max_output_tokens` into a boolean; the envelope keeps the vendor value so
  an empty result or a tool call parsed as text remains diagnosable. It also
  records the `UsageDialect`: Anthropic's `input_tokens` excludes cache
  reads/writes while OpenAI / Gemini include them, and `ProviderUsageParser`
  subtracts them. A caller that forgot the subtraction is flagged
  `double_count_risk` — the documented up-to-2x billing bug.
- `classifyStreamError()` gives Anthropic SSE `error` events, Responses
  `response.failed` events and Gemini `RESOURCE_EXHAUSTED` a unified family
  (`RATE_LIMIT / CAPACITY / QUOTA / AUTH / OVERFLOW / TRANSIENT / PERMANENT`)
  with an HTTP-equivalent status plus `retryable` / `fallbackable` flags.
  It is a classifier, **not** a rewiring of the SSE parsers — see Known gaps.

**`ProviderResilience`** — per-provider `CLOSED / OPEN / HALF_OPEN` breaker.
`RetryPolicy` already does jitter + Retry-After and `buildFallbackProviders()`
already builds a chain, but nothing remembered that a provider was unhealthy
across attempts: `CircuitBreaker`, `KeyRotator`, `cooldownMs` and `halfOpen`
are zero hits on the provider path. A correlated 429 / 5xx streak (3) opens
the breaker; `FAIL_FAST` hands over to the existing chain instead of sending
three more retries into a saturated queue. Cooldown honours the server's
`Retry-After` (clamped 1s–3min, base 30s, max 5min), and exactly one
HALF_OPEN probe is allowed after it expires. Success or `reapprove()` closes.
State is in memory only.

**`ApiKeyPool`** — one `ProviderInstance` can hold several credentials,
separated by newline, comma, semicolon or whitespace. Selection is smooth
weighted round-robin (3:2:1 yields exactly 30/20/10 in 60 picks), so a primary
key can take most traffic without starving the backup. Failures cool a key
instead of the whole instance: `AUTH` disables it until the pool is
re-registered, `QUOTA` cools 6 h, `SERVER` 30 s, `RATE_LIMIT` honours
`Retry-After` or 60 s (capped 10 min), `NETWORK` blames the network rather than
the key. When every key is cooling, `allowCoolingFallback` picks the soonest to
recover; a disabled key is never retried. Logs carry a 12-hex `ref`
(SHA-256 prefix), never the key.

**`ProviderDegradationPlan`** — five dimensions: `MODEL / VENDOR / REGION /
PROTOCOL / BUSINESS`. It reuses `ProviderResilience` and namespaces each
non-model dimension with a `dim:` prefix; the model dimension keeps the loop's
`provider/model` key so the two breakers cannot drift. `plan()` drops OPEN
candidates, moves other vendors ahead when the primary vendor is OPEN, and
`allowOneProbe()` keeps one candidate when everything is blocked instead of
returning an empty chain.

**`ProviderSloMonitor`** — per provider/model, 96-sample window: p50/p95 TTFT,
p95 total, success rate, cache-hit rate, error diversity and tokens per
successful request. Alerts fire at p95 > 12 s, success < 80 %, ≥ 3 error
classes, or a ≥ 25-point cache-hit drop between halves. TTFT is the first
content chunk, not the first byte. Wired into `LLMProvider.streamMessage`, so
all four adapters are covered.

**`ModelAccessSurfaceContract`** — **20 capabilities: 15 PROVIDED / 4 PARTIAL
/ 1 ABSENT**, continuing the 17 (9/2/6) → 18 (10/2/6) → 19 (11/2/6) sequence
of boards 08–10. The three new PROVIDED rows are the key pool, the five-
dimension degradation plan and stream-event/HTTP error parity. The 4 PARTIAL
rows are capability negotiation (declarative, no probing), resilience (no
detached health anchor), key-pool governance (no weight UI, OAuth tokens are
not pooled) and the golden corpus (normalisation only, not full request
replay). `requiredGates()` derives 35 compensating controls from the missing
set alone. `line()` emits `wire_dialects:4 / usage_dialects:4 / max_retries:3 /
context_window_fallback:128000` with the ABSENT name.

## Known gaps

- **Anthropic SSE `error` events** (`overloaded_error`, `api_error`,
  `rate_limit_error`, …) have their own mapping inside the stream parser and do
  not pass a `Retry-After` hint, unlike the HTTP path. The family mapping now
  matches HTTP, but the retry hint is still dropped.
- **No cross-provider capability negotiation.** `supportsReasoning`,
  `catalogMaxThinkingLevel` and modality flags are resolved per model by
  `LLMModel`, `ModelsDevApi`, `ThinkingRuleResolver` and `ProviderRepository`.
  There is no single matrix that says "this model supports tools + vision +
  reasoning + caching"; adding a provider still means touching several files.
- **The golden corpus covers normalisation, not request building.** The four
  files under `app/src/test/resources/provider-corpus/` pin usage and finish
  for Chat Completions, Responses, Anthropic and Gemini; request construction
  and SSE parsing still rely on per-adapter snapshot tests.
- **Qoder's `HTTP 5…` text matching** classifies `501` as transient, unlike the
  shared table. It is a text heuristic on an exception message, not an HTTP
  response, and is listed here so the divergence is visible.
- **Capability declarations are still declarative (board 11).** The matrix
  never probes a model. UNKNOWN produces a warning and an explicit
  `model_overrides` suggestion, not a refusal; `LLMModel.contextWindowTokens`
  and `ModelContextWindowHeuristic` still carry the parallel 128,000 fallback.
  `preflight()` sees only the `RequestShape` the caller supplies — the default
  shape asserts tools alone, so a screenshot-bearing turn is not yet blocked
  at the primary-provider call site. The enforcement point is the fallback
  candidate list.
- **Key-pool governance is partial (board 11).** The pool supports weights, but
  the UI only offers equal weight; there is no per-key "primary 3 / backup 1"
  editor. OAuth credentials are not pooled — only API keys. A `NETWORK` failure
  cools nothing, by design, so a truly dead endpoint is the breaker's job.
- **Region and business dimensions are coarse (board 11).** `REGION` keys on
  the configured base URL host, not a geographic routing table; `BUSINESS` is a
  per-scenario namespace. There is no cross-region failover or provider SLA
  registry.
- **Breaker state is in memory (board 11).** Restarting the app clears every
  provider health record and every key cooldown; a `reapprove()` is an
  in-process call, not a governance record. There is no detached, versioned
  health or pricing ledger.
- **SLO alerts are log-only (board 11).** `ProviderSloMonitor` derives p95,
  success, cache-hit and diversity signals, but an alert is an NDJSON line, not
  a UI banner or an automatic routing change. `CostAttribution` still ships no
  price table: "a stale dollar figure is worse than no figure".
- **No real-provider or real-device validation (board 11).** No live 429/5xx/
  `response.failed` replay against the four vendors and no Android 13 device
  run; evidence is the pure-JVM suite plus CI's assemble/unit-test/evals. Real
  wire behaviour and vendor ROM timing are in `EXCEPTIONS.md`.


## Board 11 full rewalk: quantified evidence and a recomputable scorecard (board11-3)

The earlier board-11 acceptance was a 12-dimension **equal-weight 8.68**;
the same table also printed "11 dimensions average 9.04 after dropping
dimension 12" and then declined to claim 9.0+. The arithmetic is consistent
(12 x 8.68 - 11 x 9.04 = 4.72), but the verdict never said whether the
block was a short-board failure or an evidence-grade failure, and it mixed
DECLARED tokens (class names, file counts, 15 "defined" contract items) into
measured-looking dimensions. Recomputing the old per-dimension assumptions
under this round's 11 weights gives only **7.445**; declared-only is **3.24**.
The shipped model-access surface (four adapters, a 2,704-line
`ProviderRepository`, a 20-gap contract at 15/4/1, `ApiKeyPool`,
`ProviderDegradationPlan`, `ProviderSloMonitor`, `StreamErrorMapper` and 46
prior JVM cases) did not need a new architecture.

**Five real fixes.** (1) The **seventh** "zero correlation fields" instance:
no shipped model-access evidence line carried a chain pointer (`sandbox_exec`
2/28, `web_fetch` 0, `device-action` 0, MCP 0, skills 0, memory 0, model
access 0). (2) `ChatViewModel` emitted no model-access evidence line at
all. (3) No quantified wire / stream / concurrency report — the shipped
`provider-corpus/*.json` were fixed snapshots and `ApiKeyPoolTest`'s exact
3:2:1 was proven only in a single-threaded 60-pick window. (4) The
default-off state and the old 8.68 score were not provable from code:
capability negotiation is a DECLARED matrix, which is exactly why old
dimension 7 was 8.0. (5) A structural double entry point between the
2,704-line `ProviderRepository` and `ChatViewModel`.

`ProviderWireCorpus` supplies a 1,000-case five-family / four-dialect corpus
whose gold label is generated independently of the normaliser, with
different key names, key orders and vendor error codes per dialect, a
cached-token double-count guard, 16 malformed shapes and four mutation
controls. `ProviderStreamParity` uses an **independent** nine-fault HTTP
decision table (a table that re-read the stream classifier would be a
tautology), 1,000 malformed-SSE cases including a pre-stream JSON body and a
DONE-before-data frame, and three mutations. `ProviderKeyPoolEvidence` drives
the real `@Synchronized` `ApiKeyPool` from eight threads and proves the exact
240/160/80 ratio, 429 cooldown skips, 401 permanent disable, NETWORK no-op
and all-cooling fallback that never retries a disabled key.
`ProviderCapabilityProbe` proves the default-off switches have zero network /
child-process / token-read side effects over 10,000 ticks and records the
board-12 credential contract as a string table only. `ProviderAuditBridge`
**delegates** to board-10 `MemoryAuditBridge` (itself delegating to board-06
`BrowserAuditBridge`) — no seventh chain — with an idempotent `attach()` and
a 1,000-row bidirectional unique back-reference.

**Two honest views, both printed.** The primary is the strict weighted score
over **all 11 dimensions = 9.269**, clearing 9.0+; like boards 08/09/10 it
is **not renormalised**, and `claim_9_pass` uses the ten non-device
dimensions' short-board minimum (9.2 >= 8.5). The secondary applies the
evidence-discipline cap and reports **8.9** with
`strict_claim_9_pass=false`, because D9 (on-device fit) is 8.4 without an
Android 13 device trace. With one device trace D9 -> 9.00, weighted 9.317,
minDim 9.0 and the strict view legitimately turns true. **Unlike board 07**,
`platform_hard_ceiling=false`: D9 is a `NO_DEVICE_EVIDENCE` gap, not an OEM
fragmentation ceiling; `no_device_ceiling=true` is printed separately so
"has a ceiling" is not confused with "permanent ceiling" or "no ceiling".

**Two corrections to the research draft, recorded rather than absorbed.**
The draft said `claim_9_pass=false` because it put the device dimension
inside the engineering short-board set, which contradicts the shipped
boards-08/09/10 rule; under that rule it is true. Its table also printed
9.269 for both the current and the full-evidence scenario, but with D9 at
8.4 vs 9.00 and weight 8 the full-evidence score is **9.317**. Both the
conflict and the correction are emitted in `ModelAccessScorecard.line()` and
written up in `evals/model-access-acceptance.md` section 2.5.

**Structural judgement.** `thinking` / `voice` are cross-cutting and
`openai` / `anthropic` are vertical protocol slices — their intersection is
design intent, **not** duplicate layering (the same kind of mis-read board
09 had to correct for radar/scout and board 10 for guard/governor/retrieval).
This round therefore **does not rewrite** the shipped layering or the two
entry points. The thin `ModelGateway` facade, `openrouter` / `xai` inheriting
a compat adapter and a shared integrity component are registered in
`EXCEPTIONS.md` section BB with the reason: they touch verified disk /
registration paths and cross-board anchors, three earlier CI rounds were
needed to converge the policy layer, and there is no device data proving a
rewrite is better.

**Board-12 boundary.** WorkBuddy / Qoder / MiniMax Code browser OAuth, the
Qoder model-unavailable diagnosis, GitHub / Cloudflare connector checks,
the nine historical OAuth residues and adding similar OAuth providers are
**board 12** work. This board implements none of them, claims none of them
and scores none of them. Only four wiring requirements are written down:
`CredentialProvider.provide(providerId): Flow<Credential>` (board 12 owns
refresh), `CredentialInvalidated(ref)` on 401 while board 11 only cools the
ref, a SHA-256 first-8-byte `credentialRef` shared by API keys and OAuth
tokens, and `CapabilityState.UNSUPPORTED + reason` routing to VENDOR-
dimension fallback.

Still open (`EXCEPTIONS.md` section BB, plus carried-over Q): an Android 13
device trace (Doze SSE reconnect, weak-network stream resume, Chinese UTF-8
frame split, Keystore restart clearing the in-memory pool), four vendor keys
with a 429 / 5xx / SSE `response.failed` replay proxy, a geographic routing
table, a versioned price ledger with dollar costs, a per-key weight UI, a
request->response full-chain corpus, a thin `ModelGateway` facade, and a
shared integrity / revocation component. Real vendor key replay, a Redis
multi-process health table, a desktop LLM gateway, a cloud model catalog
service, an OAuth token pool (board 12), a PRoot guest proxy, a resident
Node/Python provider server and default-on active capability probing are
explicitly refused with reason codes and have no stub interfaces.
