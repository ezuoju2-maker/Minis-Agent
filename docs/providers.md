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

## Known gaps

- **Stream event errors are not fully aligned with HTTP errors.** A Responses
  `response.failed` event with `server_error` becomes a `TransientError` with
  no `httpStatus`, so `isHttpServerError` is false and group fallback does not
  engage; the same failure delivered as HTTP 500 does. `rate_limit_exceeded`
  becomes a `TransientError` rather than `RateLimited`. Both are pinned as
  current behaviour rather than silently changed; fixing them needs an
  `LLMError` shape that can carry a stream-event detail on `RateLimited`.
- **Anthropic SSE `error` events** (`overloaded_error`, `api_error`,
  `rate_limit_error`, …) use a separate mapping inside the stream parser and do
  not pass a `Retry-After` hint, unlike the HTTP path.
- **No cross-provider capability negotiation.** `supportsReasoning`,
  `catalogMaxThinkingLevel` and modality flags are resolved per model by
  `LLMModel`, `ModelsDevApi`, `ThinkingRuleResolver` and `ProviderRepository`.
  There is no single matrix that says "this model supports tools + vision +
  reasoning + caching"; adding a provider still means touching several files.
- **No wire-level golden corpus for non-OpenAI adapters.** The Responses /
  Chat Completions / Anthropic / Gemini snapshot tests cover individual shapes,
  but there is no single request/response corpus replayed against all four.
- **Qoder's `HTTP 5…` text matching** classifies `501` as transient, unlike the
  shared table. It is a text heuristic on an exception message, not an HTTP
  response, and is listed here so the divergence is visible.
