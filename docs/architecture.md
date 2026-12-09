# Architecture notes

## Layers

```
ui/            Compose screens + ChatViewModel (orchestration, UI state)
agent/         loop limits, approvals, loop detector, guards, sub-agent jobs
agent/loop/    per-run budget, exit ladder, completion contract + one-line turn trace
data/context/  context ledger, compaction guard, deterministic tool ordering + prefix trace
provider/      one adapter per wire protocol (Anthropic, OpenAI-compatible, Gemini, Qoder)
               + HttpErrorClassifier (shared HTTP taxonomy) and RetryPolicy
observability/ TraceLog (flat event ring + observer chain), RunTrace (span tree),
               live RunTraceCollector, SamplingPolicy, CostAttribution,
               TraceContext (W3C propagation), TraceRedaction, OtlpTrace exporter
mcp/          protocol eras, capability set + gate, elicitation/sampling guards,
              cross-server isolation policy,
              task ledger, resource watcher (mirrors the guest Python layer)
web/          outbound URL policy, redacted fetch audit line, content boundary
              (mirrors the guest webguard.py layer)
tools/         tool implementations, registry, deferred search, health rollup + MCP bridge
sandbox/       PRoot kernel, rootfs, mounts, checkpoints, execution budget
               (ExecutionBudget), bounded stdout/stderr capture,
               ShellTermination, live SandboxRunAudit + SandboxBudgetClock
data/          repositories, models, ContextPolicy (token estimation & compaction)
memory/        retrieval: three-way recall scoring, hybrid index, golden-set eval
docs/context-engineering.md describes the pressure ladder, cache-prefix rules and memory recall
docs/providers.md describes the four wire dialects, usage normalisation and the error taxonomy
docs/observability.md describes the run span tree, live instrumentation,
              redaction boundary and OTLP export
docs/sandbox-execution.md describes the execution budget, termination taxonomy,
               bounded capture, live audit emission, the runtime clock
               and PRoot limits
docs/mcp.md describes the two MCP eras, capability negotiation, the feature
              gates and cross-server isolation
docs/web-toolchain.md describes the three web surfaces, the four-layer SSRF
              policy, robots/pacing and the remaining gaps
docs/tools.md describes the registry, deferred search and per-tool health rollup
```

The rule that keeps this maintainable: **policy lives in small objects, the
ViewModel only wires them together**. `RetryPolicy`, `UntrustedContent`,
`CommandRiskPolicy`, `PathAccessPolicy`, `ToolLoopDetector`, `ContextPolicy`,
`McpToolCatalog`, `MemoryRetrieval`, `HybridMemoryIndex`,
`HttpErrorClassifier`, `RunTrace`, `TraceContext`, `TraceRedaction`,
`ExecutionBudget`, `SandboxBudgetClock`, `SandboxRunAudit`,
              `BoundedOutputAccumulator`, `ShellTermination` and
`SandboxAuditLine`, `SamplingPolicy`, `CostAttribution`, `RunTraceCollector`,
`McpCapabilitySet`, `McpFeatureGate`, `McpIsolationPolicy`, `McpElicitation`,
`McpSamplingGuard`, `McpTaskLedger` and `McpResourceWatcher`, `WebUrlPolicy`,
`WebFetchAuditLine` and `WebContentBoundary` are all pure enough to unit-test
without Android.

## Known debt: `ChatViewModel`

`ui/chat/ChatViewModel.kt` is ~13k lines and `runAgentLoopBody` is a single
~3k-line function. It works, and it is the highest-risk file in the repo. The
extraction plan, in order of value per unit of risk:

1. **Retry decisions** — done: `provider/RetryPolicy` owns classification, hints and
   back-off; the ViewModel only renders the countdown.
2. **Loop engine** — partly done: `agent/loop/TurnDecision` owns the exit ladder and
   `CompletionContract` owns the completion gate, both behavioural-tested and wired into
   the no-tool-call exit. Still to do: move the turn loop itself into
   `agent/loop/TurnRunner` with an explicit `TurnState` (history, pending tool calls,
   accumulated text, budget). The loop stays a bare `while` — no framework — but becomes
   testable without a ViewModel.
3. **Tool dispatch** — `executeTool`'s `when(name)` becomes a registry of
   `ToolHandler`s; each handler gets its own file and its own test.
4. **Persistence glue** — `persistAssistantTurn` / `persistToolResultMessage` move to a
   `ChatTranscriber` that owns parts JSON.

Until then: new logic goes into `agent/`, `provider/`, `tools/`, or `data/` — not into
another `private fun` on the ViewModel. `CONTRIBUTING.md` makes this a review rule.

## Request path, once

```
user message
  → ContextPolicy (estimate tokens, compact if needed, spill large parts)
  → provider.buildRequest (prompt caching, tool schemas, external_content wrapper)
  → streaming response
  → tool calls → approval → sandbox/browser/MCP → trimmed result
  → ToolResultWrap.part (wraps untrusted content) → next turn
```

Failure handling at each hop: providers call `HttpErrorClassifier` (the single
HTTP taxonomy) to map status into `LLMError`, the loop asks `RetryPolicy`
whether to wait (and how long), then falls back to the next model in the group
if the failure is terminal for that model. Qoder is the one exception — see
`docs/providers.md`. Every decision is a candidate span; see
`docs/observability.md` for the run trace contract, the live collector
and the wiring matrix.
Shell execution adds one structured audit line per command; see
`docs/sandbox-execution.md`.

## Session persistence (user-sequence board 13 / board13-1)

**Numbering note.** The repo's internal `board` labels are a different
coordinate system. `docs/roadmap.md` already has `## Sandbox execution
(boards 8 and 13)` and `## Sandbox runtime audit (board 13)`,
`docs/mcp.md` has `## Cross-server isolation (board 12)` and
`docs/security.md` has a section with that same label. This section uses the
user's 24-board sequence (board 13 = session persistence) and the policy
version `board13-1`. No historical label is renamed. `docs/architecture.md`
is the right home because its "Known debt: ChatViewModel" item 4 already names
`persistAssistantTurn` / `persistToolResultMessage` as "persistence glue".

This surface is one of the thickest in the repo. **14 capabilities already
exist** and are declared PROVIDED in `SessionSurfaceContract`: a single Room
`minis.db` at v14 with 16 migrations (three explicit downgrades) and
`DatabaseVersionGuard` refusing a newer on-disk schema; incremental
`appendMessage()` (no full-history rewrite); `loadMessages()` paging with a
`SQLiteBlobTooBigException` / CursorWindow row-by-row fallback;
`interruptedSessionIds()` crash recovery; `persistTurnError()` with an error
carrier; `CompactMarkerEntity` with `firstKeptSortOrder` / `firstKeptMessageId`;
a cycle-safe `SessionTree`; recursive subtree deletion that cancels running
`AgentJobRegistry` jobs; session-file GC with no-follow symlink protection;
`duplicateSession()` with full compact-marker id remapping; sharded JSONL
`SessionV2` / `MessageV2` / `CompactMarkerV2` export/import; temp+rename
atomic writes in six places; and a bounded `SessionCheckpoint`. Declaring any
of that ABSENT would erase existing work.

Three real gaps are provable from source:

1. **Ordering is held by an application-computed integer.**
   `ChatDao.nextSortOrder()` is `COALESCE(MAX(sort_order), -1) + 1` — a
   read-then-write, so two concurrent writers on one session can both read N
   and both insert at N. `sequence_id` / `AUTOINCREMENT` / `clientId` /
   `OnConflictStrategy.IGNORE` / `INSERT OR IGNORE` are **0 hits** in the data
   layer. `MessageEntity` has a `(session_id, sort_order)` index and a CASCADE
   foreign key but no DB-generated sequence. `insertMessage` uses
   `OnConflictStrategy.REPLACE` (DELETE+INSERT), so an idempotent retry
   rebuilds the row and loses the original `createdAt` / `sortOrder`.
   AgentScope issue #4389 fixed exactly this with a DB-generated
   `sequence_id`, one shared `(created_at, sequence_id)` ordering for list and
   cursor pages, and an upsert that retains the original timestamp and
   sequence. Here `observeMessages()` / `loadMessages()` order by
   `sort_order ASC` alone while `loadMessagesPage()` uses
   `sort_order ASC, created_at ASC` — two ordering contracts for the same
   history; `ProviderConfigDao` already uses the two-column form, so the
   inconsistency is visible inside the same package.
2. **No append-only log, replay invariant, or fork lineage.**
   `deriveMessages` / `SessionEvent` / `event_log` / `projection` /
   `last_event_sequence` / `log-reconstruction desync` / `seedLength` /
   `INVALID_BOUNDARY` / `OPEN_TURN` are **0 hits** in the pre-existing repo.
   `duplicateSession()` is a full copy of every row, not a prefix of a source
   log plus `(parentSession, seedLength)` metadata; `parentSessionId` exists
   on `ChatSessionEntity` but is used for `AgentJobRegistry.ChildOfCurrent`
   sub-agent jobs, not for forks. The request is assembled from an in-memory
   history array with no check against what the store derives.
3. **No explicit durability knobs and no convergence story.**
   `journal_mode` / `synchronous` / `setJournalMode` / `FileDescriptor.sync`
   / `force(true)` / `AtomicFile` are **0 hits** on the main session DB
   (only `VoiceCorrectionDb` declares WAL, and `BackupImporter` runs
   `PRAGMA wal_checkpoint(TRUNCATE)` after a restore, so WAL is implicit in
   Room, never declared for `minis.db`). Six call sites do temp+rename but
   none fsync, and `BackupJsonlWriter.close()` only `flush()+close()` while
   `rollover()` opens a shard with a plain `outputStream()` that overwrites
   in place. `CRDT` / `vectorClock` / `versionVector` /
   `ignoreUnknownProperties` are **0 hits** — no multi-device convergence,
   no durable-vs-ephemeral split, no unknown-field forward-compat rule.

### Three new pure-JVM objects (`data/session/contract/`)

**`SessionOrderGuard.kt`** — one `CANONICAL` comparator `(sortOrder,
createdAt, id)`; `allocate()` detects a claimed `sort_order` already occupied
by a different id and forces re-allocation; `upsert()` keeps the stored
`createdAt` / `sortOrder` and rejects a clock-rollback row instead of
REPLACE-rebuilding it; `cursorPage()` is a keyset page with a stable opaque
cursor, `hasMore` and duplicate dropping; `orderingDiagnosis()` turns the two
observed ORDER BY strings into an assertable verdict.

**`SessionLineageLedger.kt`** — an append-only per-session log with a
monotonic `seq`; `replay()` rebuilds a message projection and reports gaps /
duplicates / out-of-order events; `deriveMessages()` excludes log-only
`TITLE` / `CHECKPOINT` / `TURN` events so a late title cannot change model
history or the cache prefix; `reconstructionCheck()` is the request-rebuild
invariant; `fork()` validates a boundary ending outside an open turn
(`INVALID_BOUNDARY` / `OPEN_TURN` / `EMPTY_SOURCE`) before emitting
`Lineage(parentSessionId, childSessionId, boundarySeq, seedLength)`.

**`SessionSurfaceContract.kt`** — **22 capabilities: 14 PROVIDED / 2 PARTIAL
/ 6 ABSENT**, continuing boards 08–12 (17/18/19/20/21). `requiredGates()`
grows from 43 to **44**. The 2 PARTIAL rows are exactly the two directions
improved above; the 6 ABSENT rows are explicit WAL/fsync, cursor pagination,
a runtime request-rebuild invariant, prefix-fork lineage metadata,
multi-device CRDT sync, and a session retention / archive policy.

### Wiring (additive, on existing source)

- `ChatDao` gains one lightweight `sortOrderOccupants(sessionId,
  fromSortOrder)` slot query so the guard can see a concurrent occupant.
  The existing `REPLACE`, `MAX+1` and the two ORDER BY contracts are **not**
  changed — they stay as the PARTIAL residual.
- `ChatRepository.appendMessage()` consumes `allocate()` (effective sort
  order), `upsert()` (position-preserving verdict) and `ledger.append()`;
  `loadMessages()` consumes `canonicalSorted()` / `cursorPage()` /
  `orderingDiagnosis()` and runs `reconstructionCheck()` only when the
  in-memory ledger and the DB describe the same number of messages (a cold
  ledger after restart is a documented limitation, not a claimed MATCH).
- `SessionForkManager.duplicateSession()` records a typed `fork()` verdict
  with lineage metadata before the unchanged full-copy path.
- `ChatViewModel` emits `SessionSurfaceContract.line()` next to the board 11
  and board 12 contract lines at request start.

Every audit line is redacted NDJSON with `security_boundary: false`; no
message text, no `parts_json`, no session id beyond a 16-char prefix.

### Known gaps added by this board

- The DAO is not rewired: `insertMessage` still uses `REPLACE`,
  `nextSortOrder()` is still a non-atomic read-then-write, no DB-generated
  `sequence_id`, and the list path and paging path still use two different
  ORDER BY contracts. `sortOrderOccupants()` narrows the race but cannot
  close it without a DB-side sequence.
- `SessionLineageLedger` is **in memory and advisory**. Room is still the
  durable source of truth; after a restart the ledger is empty and the
  reconstruction invariant is skipped. There is no `last_event_sequence`
  on the projection and no check at `provider.buildRequest`.
- `duplicateSession()` still copies every row; the fork verdict is an audit
  record, not a replacement of the copy semantics. `parentSessionId` is not
  written for forks.
- No explicit WAL / `synchronous` / fsync for `minis.db`; six temp+rename
  sites have no fsync step; `BackupJsonlWriter` can leave a half-written
  shard if an export is interrupted. Room/SQLite transactions still give
  the main DB atomic commit semantics.
- Paging is still `LIMIT/OFFSET` in the DAO; `cursorPage()` is advisory.
  No `after_seq`, `has_more` or `last_read_message_id` in the schema.
- No multi-device CRDT convergence, no unknown-field forward-compat rule,
  no durable-vs-ephemeral sync plane.
- No retention / archive / KEEP+TRIM policy for old sessions or WAL;
  `orphanChildSessionIds()` and `OrphanedSessionFiles` only reclaim rows and
  files whose parent is gone.
- **No real Kotlin build locally**: only JRE 11 is available (no kotlinc /
  gradle / Android SDK). The three new objects were checked for lexical
  delimiter balance, pure-JVM imports and manual semantics; the three
  independent state machines were cross-checked with a Python replica.
  Kotlin compilation, JVM tests and on-device behaviour are deferred to the
  account-side Actions run after the final atomic commit.

## UI and streaming rendering (user-sequence board 14 / board14-1)

**Numbering note.** Unlike boards 12 and 13, `docs/` has no `board 14` label
at all (0 hits), so this board adds no new collision. The historical
ones remain and are not renamed: `docs/roadmap.md` and
`docs/sandbox-execution.md` use `board 13` for sandbox runtime audit,
`docs/mcp.md` and `docs/security.md` use `board 12` for MCP isolation,
`docs/security.md` has four `(board 04)` sections, and the remote `main`
commit message itself says `(board 13)`. This section uses the user's
24-board sequence and the policy version `board14-1`.

This is the thickest UI layer in the repo: **137 `ui/chat` main Kotlin
files, 233 UI/chat tests**. **15 capabilities already exist** and are
declared PROVIDED in `UiSurfaceContract`: 12 stable `FlatChatItem`
`key`/`contentType` pairs; `rememberLazyListState` / `LazyListState` with
traced scroll settles; `derivedStateOf` / `snapshotFlow` / `collectLatest` /
`withFrameNanos`; **two real backpressure pipelines** (`ChatScreen.kt:1209`
`.conflate().sample(120L)` for scroll-follow, `:2141`
`combine(...).conflate().sample(80L)` for the frozen/live row split, plus
`BufferOverflow.DROP_OLDEST` in `TerminalSession` / `TailscaleLoginFlow`);
a sealed-prefix incremental Markdown parser (`stableParsePrefixEnd` /
`isSealedBoundary` / `IncrementalParseState` with prefix-fingerprint
invalidation and full-parse equivalence regressions); `StreamingFade` with
five timing regressions; grapheme-safe `ThinkingChunking` (BreakIterator,
ZWJ / variation-selector / emoji-modifier protection, 500 ms frame
backoff); a user-scroll-aware follow state machine
(`ChatNestedScrollFollow` HOLD_MS=300, `StreamFollowDeadband` 24 px / 250 ms,
`ReadingAnchor`, `ToggleAnchor`, `SettleAfterInteractionGate`); tool-card
states and fold planning; `LargeContentGuard`; document-order selection and
clipboard; KaTeX / table / inline-HTML rendering; `StreamPerfMonitor` +
`StreamJitterProbe` + `JankDiagStats` (fps / janky / over100ms / GC);
`ChatViewModelStore` NORMAL(8)/CHILD(6) pools with eviction and trim-memory;
and the composer / transcript-search UI. Declaring any of that ABSENT would
erase existing work.

Three real gaps are provable with `git grep` against HEAD:

1. **Live-region accessibility is entirely absent.**
   `LiveRegionMode` / `liveRegion =` / `Role.Log` / `aria-relevant` /
   `announceForAccessibility` are **0 hits** in the whole `main` source set.
   Static icons have `contentDescription`, and `LazyReadAloudPlayer` exists,
   but the in-flight transcript has no `role="log"` +
   `aria-relevant="additions"` equivalent. The Android guidance is a
   `semantics { heading(); contentDescription = ...; liveRegion =
   LiveRegionMode.Polite }` region, fired only after the first committed
   frame (`LaunchedEffect(Unit)`), with `Assertive` reserved for urgent
   interruptions and **no** simultaneous manual
   `announceForAccessibility()` or the title is read twice
   [citation:8][citation:13][citation:18]. There is also no throttle, so a
   74 tok/s stream would otherwise hammer TalkBack once per token.
2. **No `SavedStateHandle`, so process death loses the UI shell.**
   `SavedStateHandle` / `getStateFlow(` are **0 hits** in `main`.
   `ChatScreen.kt` has eight `rememberSaveable` slots but all are local
   composable state (`pendingCameraUri`, `pendingCameraFilePath`,
   `placeholderIndex`, `composerHasFocusedBefore`, `LargeContentGuard.expanded`,
   `SubAgentRunDetail.expanded` / `draft`, `UserAskCard.expanded`).
   `ChatViewModelStore` is an in-memory `ViewModelStore` cache — it survives
   a configuration change but not a system-initiated process death.
   `activeSessionId`, scroll index/offset and the interrupted-stream state
   have no saved-state contract. The official shape is: keep only small
   simple state or unique IDs in saved state, persist complex objects
   locally, and regenerate screen state from the data layer after recreation
   [citation:6][citation:16][citation:26]. Board 13's Room store is exactly
   the durable side that contract would re-derive from.
3. **No Compose recomposition observability, and pacing is two magic
   numbers.** `recompositionCount` / `skippedCount` / `compositionCount` /
   `Macrobenchmark` / `composables.txt` / `classes.txt` are **0 hits** in
   `main`. Layout Inspector exposes per-node composition and skip counters,
   and the Compose compiler report emits `-composables.txt` /
   `-classes.txt` for skippability and stability inference
   [citation:9][citation:19]. `StreamPerfMonitor` measures OUR flatten
   nanos / frozen hits / GC — it cannot detect a Composable restarting
   because a parameter is unstable. Meanwhile `120L` and `80L` are bare
   literals with no relation to the 16.6 ms frame budget, no adaptive
   backoff on a slow frame, no upper bound, and no count of what
   `conflate()` dropped. `conflate()` is `buffer(capacity = 0,
   DROP_OLDEST)`: the emitter never suspends but intermediate values are
   silently lost [citation:4][citation:14]. Streaming guidance buffers very
   small tokens and commits at frame cadence, then force-flushes at stream
   end so no final text is lost [citation:12][citation:24]. `withFrameNanos`
   is already used, but for scroll-by and a no-op await — not token commit.

### Four new pure-JVM objects (`ui/chat/contract/`)

**`StreamFrameBudget.kt`** — `FRAME_BUDGET_MS = 16.6`, `JANK_MS = 16.6`,
`SEVERE_JANK_MS = 100`, `SCROLL_SAMPLE_MS = 120`, `FLATTEN_SAMPLE_MS = 80`;
`frameVerdict()` → SMOOTH / JANKY / SEVERE; `observe()` backs the sample
period off on a slow frame and returns PACED / DEGRADED / BURST / IDLE;
`coalesceBudget()` computes the per-frame token allowance;
`droppedByConflation()` counts the `DROP_OLDEST` loss explicitly; `flush()`
never drops the final chunk.

**`StreamA11yGuard.kt`** — `LiveRegion.NONE / POLITE / ASSERTIVE`;
`regionFor()` refuses Assertive except for an urgent user interruption and
suppresses the region when the reader scrolled away; `onChunk()` applies a
700 ms throttle, a 240-char cap, a first-frame guard, duplicate suppression
and `DOUBLE_RISK` detection when a visible heading AND a manual announce are
both installed; `onStreamEnd()` force-flushes once.

**`UiStateRecoveryGuard.kt`** — an 8-field `SAVED` whitelist
(`activeSessionId`, `draftSessionId`, `scrollIndex`, `scrollOffset`,
`draftText`, `composerFocus`, `inputMode`, `selectedFolderId`), a 12-field
`FORBIDDEN` blacklist (`messages`, `partsJson`, `streamBuffer`,
`markdownCache`, `flatItems`, `providerConfig`, …), an 8 KiB bundle cap and a
4096-char text cap; unknown fields are `DERIVE_FROM_STORE`;
`recover()` distinguishes `IN_MEMORY_HIT` / `CONFIG_CHANGE` /
`PROCESS_DEATH` / `COLD_START` and picks `NONE` / `RESUME_FROM_DB` /
`START_FRESH` / `SHOW_INTERRUPTED`.

**`UiSurfaceContract.kt`** — **23 capabilities: 15 PROVIDED / 2 PARTIAL /
6 ABSENT**, continuing boards 08–13 (17/18/19/20/21/22).
`requiredGates()` grows from 44 to **45**. The 2 PARTIAL rows are exactly
the two directions improved above; the 6 ABSENT rows are the unwired live
region, `SavedStateHandle` recovery, recomposition/skip telemetry, the
compiler stability report, adaptive frame-paced commit, and Macrobenchmark /
screenshot regression.

### Wiring (additive, on existing source)

- `ChatScreen.kt` — at the real flatten tick (next to
  `StreamPerfMonitor.tick`) it now emits `StreamFrameBudget.observe()` with
  the measured `flattenNs / 1_000_000.0`, an `StreamA11yGuard.regionFor()`
  verdict using the existing `userScrolledAway`, and an `onChunk()` /
  `onStreamEnd()` announcement verdict. The `.conflate().sample(80L)`
  pipeline and the render tree are **unchanged**.
- `ChatViewModel.kt` — emits `UiSurfaceContract.line()` at request start,
  next to the board 11 / 12 / 13 contract lines.
- `ChatViewModelStore.kt` — `existing()` emits a `UiStateRecoveryGuard`
  verdict and an `activeSessionId` slot verdict. Because no
  `SavedStateHandle` exists, a cache miss is honestly classified
  `COLD_START`, never a recoverable `PROCESS_DEATH`.

Every audit line is redacted NDJSON with `security_boundary: false`; no
message text, no chunk content, no session id beyond a short prefix.

### Known gaps added by this board

- No `semantics { liveRegion = ... }` modifier is installed and no
  `SavedStateHandle` is created. Both guards are **advisory, log-only**
  policies; TalkBack still gets no live-region announcement and a killed
  process still has no saved UI shell.
- `ChatScreen.kt:1210` / `:2142` keep the bare `.sample(120L)` /
  `.sample(80L)` literals. `StreamFrameBudget` does not change the
  collector's sample period, and `conflate()` still drops intermediate
  values — it is now counted, not prevented.
- No Compose recomposition or skip counter, no compiler stability report
  (`-composables.txt` / `-classes.txt`), no `@Stable` / `@Immutable`
  assertion, no Macrobenchmark or screenshot golden set. `StreamPerfMonitor`
  remains a self-built hot-path metric.
- The a11y throttle uses a synthetic `"streaming"` marker rather than the
  real chunk text — deliberate, so no model output ever enters an audit
  line. A real implementation must feed the actual settled text boundary
  from `stableParsePrefixEnd()`.
- **No real Kotlin build locally**: only JRE 11 is available (no kotlinc /
  gradle / Android SDK). The four new objects were checked for lexical
  delimiter balance, pure-JVM imports and manual semantics; the three
  independent state machines were cross-checked with a Python replica and
  the frame-budget arithmetic with a real JVM compile. Kotlin compilation,
  JVM tests, Compose rendering and on-device behaviour are deferred to the
  account-side Actions run after the final atomic commit.
- The pre-existing board 8–11 test files still use the
  `private val S = SomeObject.Status` pattern that assigns a nested enum
  **type name** to a value; boards 12–14 use direct imports. This is a known
  risk, not a verified pass — see the board 13 brief, exception 121.

---

## Backup and migration (user-sequence board 18 / board18-1)

**Numbering note.** Like boards 14, 15, 16 and 17, `docs/` has no `board 18` label (0 hits), so this round adds no new collision. The historical ones remain and are NOT renamed: `docs/roadmap.md` + `docs/sandbox-execution.md` use `board 13` for sandbox runtime audit, `docs/mcp.md` + `docs/security.md` use `board 12` for MCP isolation, `docs/security.md` has four `(board 04)` sections, `docs/i18n.md` uses board 15 for language behaviour, `docs/agent-loop.md` uses board 16 for scheduled tasks, `docs/permissions.md` uses `board17-1` for FGS/notification, and the remote `main` commit message itself says `(board 13)`. This section uses `board18-1`.

**Document-baseline note (the seventh direction, a COMBINATION).** Boards 11/13/15 hit HEAD-only docs (export then edit); boards 12/14/16/17 hit locally accumulated docs (append only). Board 18 hits BOTH at once: `docs/architecture.md` is already a **404-line locally accumulated** file (boards 13 and 14, HEAD is 94 lines) and is appended in place, while `app/src/main/res/xml/backup_rules.xml` and `app/src/main/res/xml/data_extraction_rules.xml` are **MISSING from the sparse checkout** (HEAD has 20 and 42 lines) and must be exported from HEAD before editing. HEAD is never used to overwrite the accumulated doc; the verification script asserts the first 20 HEAD lines of `architecture.md` survive, both board-13 and board-14 sections survive, and the board-17 delivery package stays byte-identical.

**Scope line.** Board 13 is "session persistence" and owns the Room schema, the SessionTree and the DB itself. Board 17 owns the foreground-service lifecycle and notification surface. Board 18 owns the portable `.minisbak` package, the platform Auto Backup / D2D extraction rules, restore consistency, and the format / schema / credential boundary that makes a package importable on another device. Board 18 touches two `res/xml` rule files, `BackupViewModel` and `ChatViewModel`; it does NOT redefine `BackupExporter`, `BackupImporter`, `BackupCrypto`, `BackupFormat`, `AppDatabase` or any board-16 run-history semantics.

### 19 capabilities already shipped (acknowledge first)

This is the thickest surface audited so far — thicker even than board 17's 342 tests: **48 `backup/**` production files, 70 backup / db / share test files and 544 existing `@Test` methods**.

`backup/BackupFormat.kt` declares `CURRENT = "minisbak/1"`, extension `minisbak`, MIME `application/x-minisbak` and `MAX_SHARD_BYTES = 64 MiB`, with a `BackupManifest` carrying an optional `manifest_mac`. `backup/BackupCrypto.kt` ships `minisbak-enc/1`: PBKDF2-HMAC-SHA256 with **600 000** iterations and a 16-byte salt, HKDF deriving four keys (data / secrets / mac / verifier), 4 MiB segmented AES-256-GCM with AAD bound to `path#segment`, `verifierMatches()`, `verifyManifestMac()`, and distinct typed exceptions for a wrong passphrase, a tampered manifest, a corrupt member and an unsupported KDF.

The single most dangerous latent bug in this area — copying a live WAL-mode SQLite database whose `-wal` / `-shm` sidecars hold committed rows — is **structurally impossible here**: `BackupExporter` + `BackupJsonlWriter` serialize Room rows into versioned JSONL shards plus a file tree, and `BackupImporter` rebuilds rows through `ChatDao` inside four `db.withTransaction { }` blocks. It never `File.copy`s `minis.db` [citation:6][citation:16]. `BackupPackageReader.verifyIntegrity(manifest)` runs BEFORE any write and its failures land in `CategoryReport.integrityFailed`; on cancellation the importer deletes newly inserted sessions left without messages under `NonCancellable`; after chats it runs `PRAGMA wal_checkpoint(TRUNCATE)` [citation:6]. `BackupFileTreeExporter` + `BackupRestoreFiles` use a `containmentRoot` and a path mapper so a crafted archive path cannot escape the app's files dir.

`backup/BackupCredentialRestore.kt` defines five slots, a `Store` contract with `oauthNeedsReauth()`, and a `shouldWrite()` policy that never overwrites an existing OAuth login unless re-auth is required. `util/EncryptedPrefsFactory.kt` **already handles** the classic device-transfer crash: a `MasterKey` round-trip probe, retry create, discarding ONLY the broken store, an in-memory fallback, and an explicit refusal to silently downgrade credentials to a plaintext XML. Restoring an `EncryptedSharedPreferences` keyset wrapped by a device-local Android Keystore key onto a new device otherwise raises `AEADBadTagException` / `KeyStoreException` [citation:8][citation:18][citation:27].

`AndroidManifest.xml` explicitly sets `android:allowBackup="false"` (the default is true) while still mounting BOTH `android:fullBackupContent="@xml/backup_rules"` and `android:dataExtractionRules="@xml/data_extraction_rules"` [citation:1][citation:2][citation:11][citation:20]. That is the RIGHT call for this app: it disables platform Auto Backup and D2D entirely, so device-bound credentials can never be copied to a new device, and the app's own encrypted `.minisbak` package is the single supported migration path. Both rule files already exclude the same **18 sharedpref** files — provider secrets, env var values, oauth prefs, MCP oauth secrets, device identity, rclone secrets, network secrets and GitHub accounts, each with its `_plain_fallback` twin [citation:5][citation:10][citation:15][citation:24].

`data/db/AppDatabase.kt` is `@Database(version = 14, exportSchema = true)` with an explicit `MIGRATION_1_2 .. MIGRATION_13_14` chain pinned by `MigrationChainTest` and no destructive fallback; `DatabaseVersionGuard` detects a DB from a NEWER build and shows `NewerDatabaseGuidanceScreen` instead of opening it [citation:21]. Delivery is covered by `ACTION_CREATE_DOCUMENT` + `contentResolver.openOutputStream(...)` (SAF needs no storage permission and the file survives uninstall [citation:7][citation:17]), `BackupRunController.saveAs()`, ten rclone JVM tests, `LocalFolderDelivery`, `BackupHistory`, `SaveState` (Saving / Saved / Failed) and `BackupForegroundService.outcomeOf()`. Board 17's 26-capability (18/2/6) contract with 48 gates is untouched.

### Three real gaps (all reproducible zero hits or a config contradiction, none denies the above)

1. **The platform's extraction rules were only half-written, and are dead config.** With `allowBackup="false"` the system never evaluates either rule file [citation:1][citation:20][citation:29] — a deliberate decision, but nowhere asserted. Worse, the rules excluded 18 `sharedpref` files and **nothing in the `database`, `file`, `external` or `root` domains**, even though the official exclusion list names device-specific identifiers, FCM registration tokens, debug files and large files that would exceed the **25 MB** Auto Backup quota [citation:5][citation:10][citation:15][citation:24]. `<cloud-backup>` had no `disableIfNoEncryptionCapabilities`, so a future flip would not require end-to-end encryption [citation:10][citation:11][citation:20]. `res/xml/data_extraction_rules.xml` also had four `<exclude>` lines pasted at column 0 — a visible copy/paste accident. None of this is a live crash today; it is the classic "the guard exists but nobody proved what it guards" problem.
2. **No post-restore rebuilding of device-bound state.** Alarms are not part of the `.minisbak` package: `AlarmManager` registrations are wiped on reboot / update and must be re-armed from the restored store [citation:9][citation:19][citation:28]. Boards 16/17 already re-arm on cold start, `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED` and the four clock / locale broadcasts — but NOT after an in-app restore, even though the restore rewrites the scheduled-task store. `bmgr` / `adb backup` / `BackupManager`, `BackupAgent` / `BackupAgentHelper`, `ACTION_OPEN_DOCUMENT`, `VACUUM INTO` / `PRAGMA integrity_check` and any producer-side verify-by-reopen are all **0 hits** [citation:3][citation:4][citation:6][citation:7][citation:14][citation:31].
3. **No machine-readable boundary between format, schema, credentials and origin.** `BackupFormatToleranceTest`, `BackupProviderDecodeToleranceTest`, `CrossPlatformSessionShapeTest`, `BackupIosWireShapeTest` and `CrossPlatformBackupRestoreUnitTest` pin individual cases, but there was no single decision table saying which `minisbak` versions are accepted, what a newer on-disk Room schema does, whether the package is encrypted, and what happens to an existing OAuth login on a cross-device import. `data_extraction_rules` supports cross-platform transfer from Android 16 QPR2+ [citation:11], but the app has no record of that boundary.

A fourth, preventive gap: the platform size limits (25 MB Auto Backup quota, 2 MB cloud / 2 GB D2D in the test tooling) are **0 hits** in backup code [citation:4][citation:10][citation:14]; `MAX_SHARD_BYTES` and `maxFileBytes` are silent local caps with no run-level SLO.

### Four new pure-JVM objects (`backup/contract/`)

Zero `android.*`, zero `androidx.*`, zero `org.json` imports.

- **`BackupExtractionPolicy.kt`** — models both channels (`cloud-backup` / `device-transfer`), all **5** domains, **9** exclusion classes, the 18 sharedpref + 3 database excludes, `EXTRACT` / `DEFENCE_ONLY` / `BLOCKED` / `NOOP` verdicts, the three size constants and the `allowBackup=false` decision. `shipped()` names `app-minisbak-package` as the migration path; `hypotheticalFlip()` states what a future validated flip would require.
- **`BackupRestoreConsistencyGuard.kt`** — the 6-stage ladder (manifest verify → category transaction → cancellation rollback → WAL checkpoint → producer reopen → post-restore re-arm), `CONSISTENT` / `CONSISTENT_WITH_GAPS` / `REFUSE` / `NOOP`, and 9 explicit gaps. `shipped()` returns `CONSISTENT_WITH_GAPS` with `alarmsRearmed=true` and `deviceTokensRegenerated=false`; `refused()` models an aborted restore.
- **`BackupMigrationBoundaryGuard.kt`** — pins `minisbak/1`, `minisbak-enc/1`, 64 MiB shards, 600 000 PBKDF2 iterations, 16-byte salt and Room/DB version 14; `formatDecision()` / `schemaDecision()` / `credentialDecision()` / `evaluate()` cover forward tolerance, a newer on-disk schema and the four credential policies.
- **`BackupSurfaceContract.kt`** — **27 capabilities: 19 PROVIDED / 2 PARTIAL / 6 ABSENT**, continuing boards 8–17's 17→18→…→26; `requiredGates()` grows from 48 to **49**; `line()` carries `backup_production_files:48` / `existing_backup_tests:544` / `existing_backup_test_files:70` / `rule_files:2`.

### Wiring (2 real behaviour changes + 6 verdict lines)

- **`app/src/main/res/xml/backup_rules.xml` + `data_extraction_rules.xml` (real change #1).** Both files gain three `database`-domain excludes (`minis.db`, `minis.db-wal`, `minis.db-shm`) so a live WAL-mode DB is never part of an Auto Backup set [citation:6][citation:16] and `minis.db` cannot blow the 25 MB quota. `<cloud-backup>` gains `disableIfNoEncryptionCapabilities="true"`; `device-transfer` keeps the identical exclusion set with a comment explaining that D2D never uploads to a server so the flag does not apply [citation:10][citation:12]. The four column-0 `<exclude>` lines are re-indented, both files gain a header comment stating that `allowBackup="false"` makes them defence-in-depth, and **all 18 original sharedpref exclusions plus the `allowBackup=false` decision are preserved verbatim**. Both files parse as valid XML: 21 excludes in `backup_rules.xml`, 42 (2 × 21) in `data_extraction_rules.xml`.
- **`ui/settings/backup/BackupViewModel.kt` (real change #2, a cross-board closure).** After a successful `BackupImporter.import()` the restore path emits a `BackupRestoreConsistencyGuard` verdict and calls `ScheduledTaskManager.rescheduleAll()` inside `runCatching`, so alarms are re-armed from the restored store exactly as boards 16/17 do after a reboot or clock change. A failure is logged and never fails the restore. The 544 existing backup JVM tests keep their exact `withContext(Dispatchers.IO)` shape.
- **`ui/chat/ChatViewModel.kt`** — the send path appends `BackupSurfaceContract.line()`, a `BackupExtractionPolicy` verdict + audit, a `BackupMigrationBoundaryGuard` verdict + audit, and the `BackupRestoreConsistencyGuard` audit. All ten earlier accumulated contract lines remain.
- **`BackupExporter.kt`, `BackupImporter.kt`, `BackupCrypto.kt`, `BackupFormat.kt`, `BackupCredentialRestore.kt`, `EncryptedPrefsFactory.kt`, `AppDatabase.kt`, `DatabaseVersionGuard.kt`, `MainActivity.kt` and `AndroidManifest.xml` stay byte-identical to HEAD.** They are the direct targets of 544 JVM tests; verdict lines live in the Android layer instead — the same boundary boards 15, 16 and 17 established.

Every audit line is redacted NDJSON with `security_boundary: false`; no passphrase, credential, backup label, prompt, preview or session id is logged, only counts, domains, versions and verdict names.

### Known gaps after this round

- With `allowBackup="false"` the hardened rules are still **defence-in-depth, not live configuration**. There is no `<include>` whitelist, no `requireFlags="clientSideEncryption"` / `deviceToDeviceTransfer`, no coverage of the `file` / `external` / `root` domains, and no `BackupAgent` / key-value backup. Board 18 deliberately does NOT add an unverified include whitelist: dead config that could silently drop user data on a future flip is worse than a documented gap.
- No `bmgr` / `adb backup` / `adb restore` test and no on-device D2D transfer test proving both channels stay inactive across manifest merges [citation:4][citation:14]. No device/push token regeneration, no `ACTION_OPEN_DOCUMENT` import picker, no producer-side verify-by-reopen / `VACUUM INTO` / `PRAGMA integrity_check`, no backup or restore SLO.
- The post-restore `rescheduleAll()` is advisory: a failure is logged, not retried, and there is no run-level monitoring of restore-then-alarm consistency.
- **No real Kotlin build locally.** Only JRE 11 is available — no kotlinc, gradle or Android SDK. The four new objects get lexical delimiter balance, a pure-JVM dependency scan and manual semantic review; the extraction matrix, restore ladder, migration boundary and 27/49 arithmetic are **really compiled and run on a JVM** and checked line-by-line against an independent Python replica. The two rule files are additionally parsed as real XML. Kotlin compilation, the JVM unit-test suite, manifest merge and on-device backup/restore behaviour are left to the account-side Actions run after the final atomic commit. These claims must not be conflated.
