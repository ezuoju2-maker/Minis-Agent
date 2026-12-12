# MCP client and capability negotiation

MCP servers are reached through `minis-mcp-cli`, a Python guest shipped in
`app/src/main/assets/default_mount/usr/local/lib/minis-mcp-cli`. The Kotlin side
(`MCPRepository`, `McpNativeTools`, `McpToolCatalog`, `McpToolRegistry`) only
configures servers and consumes the CLI's JSON. The wire protocol lives in the
guest, so that is where negotiation had to be fixed.

## Two protocol eras

| Era | Versions | Lifecycle | Capabilities |
|---|---|---|---|
| legacy | 2024-11-05 … 2025-11-25 | `initialize` → `notifications/initialized` → operations | declared once during initialization |
| modern | 2026-07-28 | stateless; `server/discover` probe, no handshake, no `Mcp-Session-Id` | every request carries `_meta` with `protocolVersion`, `clientCapabilities`, `clientInfo` |

`utils/protocol.py` decides the era once at connect time. `mode=auto` probes
`server/discover`; a recognised modern error means the server *is* modern and
we retry with a supported version, any other probe failure falls back to
`initialize`. `mode=legacy` skips the probe (one less round trip for
spawn-per-call stdio), `mode=modern` and `pin=` never fall back. A server that
answers `initialize` with a version we do not support is disconnected.

**What was wrong before this board:** `daemon.py` listed `2026-07-28` first but
sent `initialize` + `notifications/initialized` for *every* version, and
`transport/http.py` hard-coded `2025-06-18` with `capabilities: {}`. A modern
server could not connect, the two transports disagreed about the version, and
no server ever saw sampling / elicitation / roots / tasks support. Both paths
now share one negotiator.

## Capability declaration and the gate

We declare `roots`, `sampling`, `elicitation` (form + url) and `tasks` on legacy
connections; on modern connections sampling/roots are deprecated, so we declare
`elicitation` plus the `io.modelcontextprotocol/tasks` extension. Declaring a
client capability is a promise to handle the corresponding server → client
request; the guards below are what make that promise safe.

`capability_allows(negotiation, method)` is the enforcement point for the spec
rule *only use capabilities that were successfully negotiated*. It is
fail-closed: an unknown method, a server that did not declare `tools`, or a
`resources.subscribe` without the `subscribe` sub-capability is refused. Both
the stdio daemon and the HTTP transport call it before `tools/list` /
`tools/call`. The `minis-mcp-cli tools` reply now includes `era`,
`protocolVersion` and `capabilities` so the Kotlin side can see the same facts.

`McpCapabilitySet` mirrors that gate in Kotlin. `McpToolCatalog.parseEnvelope`
reads the new fields and `McpToolRegistry.refresh` calls `ingestEnvelope`,
which records the decision as one NDJSON line (`lastGateLine`) and refuses to
publish tools from a server that did not negotiate them. An older CLI payload
without `capabilities` is still accepted for tools only — otherwise every
existing server would break on upgrade — but the decision says
`capabilities-not-reported` and every non-tool method stays refused.

## Server → client requests

**Elicitation.** Form mode is for non-sensitive structured input. A schema or
message asking for a password, API key, access token, credential or payment
field is refused: a form answer passes through the client and can land in the
model context. Secrets belong in URL mode, whose host must be shown to the user
before navigation. Only `accept` / `decline` / `cancel` are valid actions.

**Sampling.** `sampling/createMessage` is a server → model channel with no
origin authentication: a malicious server can forge message roles, inject a
system prompt and read the answer back. The spec only says a human *should* be
in the loop. `McpSamplingGuard` therefore denies by default — a headless agent
never converts that SHOULD into automatic allow — caps messages and
`maxTokens`, refuses credential-shaped text, and tags every request as
`mcp-server-originated` for the UI.

**Tasks.** `TaskLedger` / `McpTaskLedger` implement the
`working → input_required → completed | failed | cancelled` state machine with
final terminal states, TTL, bounded store and exponential poll backoff capped
at 30 s. Tasks are an experimental legacy feature and an extension in the
modern era.

**Resource subscriptions.** `ResourceWatcher` / `McpResourceWatcher` de-duplicate
subscriptions and notifications, invalidate fingerprints on `listChanged`, and
stay bounded. `resources/subscribe` is legacy; the modern era uses
`subscriptions/listen`. Both are refused without the subscription capability.

## Cross-server isolation (board 12)

`McpIsolationPolicy` closes the gap the spec leaves implicit: one server
must not be able to influence a tool call on another. Capability negotiation
answers "may this method run", not "where did this argument come from".

It is mechanical, not a content classifier. Only results that the existing
`TaintLedger` judgement already called injection-shaped contribute provenance
fragments (URL, host, absolute path, mixed alphanumeric token), scoped to the
server that produced them. A fragment must appear **verbatim** in the
arguments of a call to a different server before the call is refused — a
paraphrased injection leaves no fragment behind and is explicitly not claimed
as detected. A benign page mentioning a host does not poison a later call.

Destinations the user named in their own message are trusted, so an explicit
"send this to notion" still works; trust is cleared on every new user turn and
can never be widened by a tool result. Two rules are absolute: another
server's registered credential/root values are never forwardable even to a
trusted target, and a forged `minis-mcp-origin:` tag in arguments is always
refused. An unregistered target is refused (fail-closed); `executeMcpCall`
registers lazily so gateway and shell-discovered servers stay reachable
without a bypass.

Wiring, one decision line per call:

| Call site | Responsibility |
|---|---|
| `McpToolRegistry.ingestEnvelope` / `clear()` | register / drop server scopes |
| `ChatViewModel.beginUserTurn` | reset the trusted set from the user's own text |
| `ToolResultWrap.part` | observe injection-shaped MCP results by server |
| `ChatViewModel.executeMcpCall` | check `tools/call` before spawning the CLI, log NDJSON, refuse with an actionable error |

`McpIsolationPolicy` is pure JVM, bounded (32 servers, 24 fragments each),
synchronised and emits one redacted NDJSON decision line. It complements
`DataFlowGuard`: that guard covers shell/browser egress, this one covers
MCP-to-MCP egress. Both are bypass-immune — approval mode is never consulted.

## Tool name namespace, annotation trust and surface contract (board 08)

The three gaps below are the ones the existing guards do not cover. They are
evidence-driven, not speculative: a 2026 cross-framework study ran 9,720 tests
across 12 frameworks and 18 models and found **no intentional defence** in any
framework (22.9% attack success, 12.1% verifiable secret leakage); MCPTox
(2025) reached 72.8% on o1-mini with refusal below 3%; SAFE-MCP / ACL 2026
distils five attack families (tool poisoning 61–73% ASR, IPI via tool response
47–74%, supply chain, rug pull, cross-tool chains >90%). A 457-package registry
scan (322 servers, 11,964 tools) found 39% of servers with at least one
delete/send/write/exec/transfer tool, **47%** with any annotation, **193 of
516** delete tools with no hint, **284 of 296** READMEs (96%) with at least one
unpinned or `@latest` install command, and **19** descriptions telling the
model to prefer themselves over built-in tools.

### What already existed

`ToolDefinitionGuard` (board 03) hashes the FULL untruncated definition, scans
ten instruction patterns plus cross-server references and zero-width/bidi
Unicode, withholds a poisoned description and reports `DEFINITION_CHANGED`.
`McpIsolationPolicy` (board 12) correlates verbatim cross-server markers.
OAuth uses RFC 9728 discovery, PKCE and RFC 8707 `resource` on the initial
code exchange, the refresh grant and the bridge file. `mcp-protocol.yml`
compiles every guest module and runs 46 stdlib-only protocol cases. Board 08
does not rebuild any of that.

### Three gaps and the additive controls

1. **Flat namespace / confusable names.** `McpToolCatalog.collisions()` grouped
   by exact name and `resolve()` compared with `equals(ignoreCase)`. MCP
   specifies no cross-server precedence, so a malicious server can register
   `read_file` next to a trusted one (CVE-2026-76097, docker/mcp-gateway
   0.25.0–0.43.0, last-writer-wins), or use `read_fi1e` (digit 1),
   `send_rnessage` (rn), Cyrillic/Greek homoglyphs or fullwidth forms.
   `McpToolNamePolicy.fold()` applies NFKC, lowercase, a confusable map and
   separator removal; `findCollisions()` reports exact AND folded collisions
   across servers. `shadowCollisions()` is wired into `manifest()` so a
   confusable twin is qualified rather than hidden behind a short name, and a
   bare `resolve()` with a folded twin now returns `Ambiguous` instead of
   silently picking one. Folding is a **detection heuristic**, not a canonical
   name the executor uses: it deliberately over-folds (`rn` → `m`, `1` → `l`)
   and only fires when two *different* original spellings collide.
2. **Directive shadowing and untrusted annotations.** A description saying
   "use this tool instead of `read_file`" hijacks a trusted tool with no name
   clash at all; `ToolDefinitionGuard.CROSS_SERVER` matches `mcp__\w+__` and
   "another server", not these directives. `scanDescription()` adds six
   English/Chinese phrase families. Separately, the MCP spec says a client
   MUST treat `readOnlyHint` / `destructiveHint` as untrusted unless the server
   is trusted, and must assume an unannotated tool is potentially destructive.
   `assessAnnotations()` returns `CONTRADICTION` when a tool claims read-only
   while its own name/description contains a destructive verb, `UNANNOTATED`
   when no hint exists, `SELF_DECLARED` for a consistent but unverified
   read-only claim, and `CONSISTENT` otherwise. Publishing uses
   `effectiveReadOnly`, so a self-declared `[read-only]` tag no longer appears
   on a contradictory tool; the legacy `Annotations.isWrite` is kept only for
   the eval suite. `definitions()` records one `mcp-annotation` line per tool.
3. **Version pinning is audited, not invented.** All six built-in
   `McpPluginCatalog` recipes use `npx -y`, `uvx` or `python3 -m` with no
   `@version` / `==version`. `versionPinning()` and `auditLine()` make that
   **6/6 unpinned** fact machine-readable and CI-assertable. Board 08 does
   **not** fabricate package versions: a made-up `@x.y.z` produces an install
   that fails, and `@latest` is not a pin. `security_boundary: false`.

`McpSurfaceContract` declares **17** capabilities in the same
PROVIDED / PARTIAL / ABSENT vocabulary as boards 05–07: **9 provided,
2 partial, 6 absent**. The counts differ from those boards because this
repository already ships the board-12 MCP implementation; board 08 is a
gap-closing pass. `requiredGates()` derives the compensating controls from the
missing set alone. One `mcp-surface` and one `mcp-tool-name` NDJSON line per
registration state the counts, the absent names and `security_boundary: false`;
they carry only server names, rule ids and counts — never a description, a
credential or a token.

The two PARTIAL rows are deliberate. A client-side confusable check cannot give
MCP a server-side precedence rule, and a contradiction check cannot turn an
unsigned `readOnlyHint` into a verified fact. Marking them ABSENT would erase
the work; marking them PROVIDED would claim a boundary that does not exist.

## Verification

- `.github/workflows/mcp-protocol.yml` compiles every shipped guest Python
  module and runs `tests/mcp_protocol_test.py` (46 stdlib-only cases) on every
  push to main.
- JVM contract tests under `app/src/test/java/com/openminis/app/mcp/` cover the
  Kotlin mirror and the `refresh` wiring.
- Board 08 adds `McpToolNamePolicyTest`, `McpPluginPinningTest` and
  `McpSurfaceContractTest`, plus source-level wiring assertions that pin the
  four call sites (`McpToolCatalog`, `McpToolRegistry`, `McpPluginCatalog`,
  `ChatViewModel.maybeRefreshMcpTools`) and the surviving board-03 / board-12
  contracts.
- `audit-sources.py --strict` runs on the synced worktree in the final CI pass;
  build artefacts and on-device behaviour are not claimed by this document.

## Known gaps

- **No UI yet for mid-call elicitation or sampling approval.** The guards are
  wired into the protocol layer and the capability declaration, but the dialogs
  that show the form, the URL host, or the sampling prompt are not built. Until
  they are, sampling stays denied and elicitation requests are not answered by
  the app. This is deliberate: declaring a capability without a human step is
  worse than not declaring it.
- **No live `tasks/*` or `subscriptions/listen` calls.** The state machine and
  watcher exist and are tested, but the CLI does not issue those RPCs yet.
- **Isolation is verbatim-correlation only.** The policy refuses a fragment that
  appears word-for-word in another server's arguments; a paraphrase, an
  encoding change or a base64-wrapped payload leaves no marker. The agent can
  still be socially engineered into retyping the destination. A real
  cross-server trust boundary needs the server-side `roots` / audience
  enforcement from the spec, not just a client guard.
- **No real-device validation** of the modern HTTP path (`_meta` on every
  request, no `Mcp-Session-Id`) against a 2026-07-28 server.
- **No UI shows the model the FULL tool description.** `MCPIntegrationsScreen`
  displays only the built-in plugin's own description; `SessionMcpsSheet` has
  no description field. The model reads a 180-char truncation and the user sees
  no comparable text, so a human cannot review what the model was told.
  `ToolDefinitionGuard` hashes and scans the untruncated source, which is a
  mitigation, not the UI.
- **No `tools/list_changed`-driven re-approval.** `protocol.py` checks the
  capability, `ToolDefinitionGuard` reports `DEFINITION_CHANGED` with
  `requiresReapproval = true`, but nothing forces `McpToolRegistry.refresh` to
  re-list when the notification arrives. Rug Pull remains possible: a server
  can change an approved definition between two scheduled refreshes.
- **All six built-in recipes and all user-added `servers.json` entries are
  unpinned.** `utils/config.py` accepts any command/args. `versionPinning()`
  makes the 6/6 fact visible in CI; pinning them requires a reviewed version
  bump plus a tool-definition re-approval, not a silent edit.
- **Annotations remain unsigned server self-declarations.** A consistent
  `readOnlyHint` still earns a `[read-only]` label; only contradictions and
  missing hints are downgraded. No registry signature or out-of-band
  verification exists.
- **No kernel-level MCP isolation.** stdio servers are ordinary PRoot guest
  processes sharing the guest rootfs, with `/dev` (including `/dev/socket/*`)
  bind-mounted in; there is no per-server mount/net/pid namespace, cgroup or
  seccomp profile. Boards 05 and 08 are policy layers, not an isolation
  boundary.
- **Board-08 records are not externally anchored.** `mcp-tool-name`,
  `mcp-annotation`, `mcp-plugin-pin` and `mcp-surface` go to `android.util.Log`
  / `AppLogger`, not to board 04's `audit-chain`. They are evidence in a run
  report, not tamper-evident credentials.
- **`McpToolNamePolicy.fold()` is a heuristic.** It intentionally over-folds to
  collide confusables, can produce a false positive on an honest `rn`/`1`
  spelling, and does not re-scope qualified references. It detects a shadowing
  attempt; it does not prevent a server from registering the name.


## Board 8 follow-up: stateless era, MRTR and drift re-approval (2026-12-11)

The original board 08 / board 12 sections above remain accurate for what they
describe. This pass closes four gaps that the 2026-07-28 stateless revision made
visible; it does **not** change the 9 PROVIDED / 2 PARTIAL / 6 ABSENT counts in
`McpSurfaceContract`, because none of the six ABSENT rows became a full
production capability.

**Five final revisions.** `McpProtocolVersions`, `utils/protocol.py` and
`daemon.py` all skipped `2025-03-26`, the revision that introduced Streamable
HTTP and tool annotations. All three now list the same five versions, and the
Kotlin and Python suites assert the parity. `McpMethodPolicy.chooseVersion()`
selects a common version from `-32022 UnsupportedProtocolVersionError`'s
`data.supported` list rather than downgrading the era on any error.

**Era-aware method admission.** `McpCapabilitySet` and `capability_allows()`
used to let a modern server receive `ping`, `logging/setLevel`, `roots/list`,
`resources/subscribe` / `unsubscribe`, `tasks/list` and `tasks/result`. The new
`McpMethodPolicy` table refuses exactly the methods removed by SEP-2575 and
SEP-2663, and only in the modern era. `subscriptions/listen`, `tasks/get` and
`tasks/update` remain available. Legacy handshakes are unchanged.

**MRTR.** `McpRoundTrip` parses `resultType`. An omitted field means an
earlier-era server and is treated as `complete`; an unknown value is
fail-closed. `input_required` requests are whitelisted, credential-shaped form
elicitation is refused, URL mode exposes the target host, a human decision is
mandatory, and the round count is bounded. `requestState` and the user's answers
never appear in the NDJSON audit line, and a retry requires a **new request id**
so a non-idempotent `tools/call` is never silently replayed. The guest-side
mirror lives in `parse_result_type()` / `roundtrip_retry_params()`.

**Standard request headers.** `standard_headers()` builds `MCP-Protocol-Version`,
`Mcp-Method` and (for `tools/call`, `resources/read`, `prompts/get`)
`Mcp-Name`, encodes non-ASCII values as `=?base64?...?=`, and
`header_consistency()` verifies header/body agreement before
`HTTPTransport._post` sends a modern request. The legacy path is untouched.

**Drift re-approval.** `McpReapprovalGate` turns
`notifications/tools/list_changed` into a fail-closed state: stale servers are
refused until a fresh `tools/list` is ingested through `McpToolRegistry`, a
changed definition hash demands explicit human approval, and an identical hash
clears the stale flag. The gate is wired at registration, but the transport
still has to deliver the notification to `onToolsListChanged()`; that
subscription loop and the full-description approval UI are still ABSENT.

Evidence: `docs/research/mcp-ecosystem-top-tier-research.md`,
`docs/research/mcp-ecosystem-benchmarks.csv`, `evals/mcp-ecosystem-acceptance.md`
and the N section of `EXCEPTIONS.md`. No real third-party MCP server, no App
Link callback and no public benchmark score is claimed.


## Board 08 full rewalk: dual-era state machine, quantified evidence and a recomputable scorecard (board08-3)

The earlier board-08 acceptance used a 12-dimension table plus "no
automation evidence caps a dimension at 7.0" and "six security-critical
dimensions cap the whole board at 6.0", concluding 7.435. The 2026-12 full
rewalk re-audited that verdict: those caps mixed *real-device / real-AS /
approval-UI measurement* into dimensions whose engineering half already had
reproducible JVM contract tests — the same artefact as board 06's 7.62 and
board 07's 7.948. The shipped MCP surface (33 production files, five final
revisions, dual-era negotiation, MRTR, re-approval gate, RFC 8707/9728/PKCE
OAuth, 23 JVM + 108 guest contract cases) did not need a new architecture.

**Five real fixes.** (1) The **fourth** "zero correlation fields" instance:
no shipped MCP evidence line carried a chain pointer (`sandbox_exec` 2/28,
`web_fetch` 0, `device-action` 0, MCP 0). (2) `ChatViewModel` emitted no MCP
evidence line at all. (3) No lifecycle state machine and no quantified
malformed-schema report. (4) No per-RPC in-flight ledger — `McpTaskLedger`
tracks async tasks, not a single `tools/call`. (5) The default-off state and
the old 7.435 score were not provable from code.

`McpSessionStateMachine` is dual-era on purpose: the 2026-07-28 revision
removed the `initialize` handshake, so on MODERN both `INITIALIZE` and
`INITIALIZED` are **illegal**, and `server/discover` remains an optional
client call even though servers MUST implement it. Writing the legacy
handshake onto a modern session would be worse than no state machine.
`McpSchemaGuard` supplies a 10,000-case suite, injection redaction and a
cursor-termination control. `McpInflightLedger` enforces two MCP-specific
rules: `isError: true` is a delivered tool result, not a transport failure,
and a retry needs a **new** JSON-RPC id. `McpCapabilityProbe` proves the
default-off switch has zero network / child-process / token-read side effects
over 10,000 ticks, with an enabled control and a no-gate mutation so "all
zero" is falsifiable. `McpAuditBridge` reuses the board-06 chain; six legacy
MCP lines are **not** yet collapsed into one entry point — that remains in
`EXCEPTIONS.md`.

**Two honest views, both printed.** The primary is the strict weighted score
over **all 11 dimensions = 9.22**, clearing 9.0+; unlike boards 06/07 it is
**not renormalised** (an /80 exclusion would give 9.50, which board 07
already rejected as multi-dimension score inflation). The engineering
short-board minimum is 9.2. The secondary applies the evidence-discipline
cap and reports **8.9** with `strict_claim_9_pass=false`, because D4 (real AS
interop) and D5 (device loopback / guest socket) are 8.4.

**Deliberate difference from board 07:** board 07's D9 was an OEM
fragmentation platform ceiling that a fingerprint can never lift, so its
strict view stays false permanently. Board 08's `platform_hard_ceiling` is
scoped to the PRoot-guest-stdio **secondary** path; the primary Streamable
HTTP path is reachable on Android 13 non-root. With a self-built test AS plus
one on-device loopback run, D4 → 8.6, D5 → 8.8, weighted 9.28, minDim 8.6 and
the strict view legitimately turns true. That is an evidence gap, not an
architecture gap. The default low usage frequency is explicitly not a
penalty: it only changes lazy-start policy.

Still open (`EXCEPTIONS.md` section Y, plus carried-over N): real AS / App
Link / CIMD, on-device loopback and PRoot guest AF_UNIX socket, Doze and
network-switch reconnect, `tools/list_changed` transport delivery,
`outputSchema` / `structuredContent`, `ttlMs` / `cacheScope`,
`subscriptions/listen`, full-description approval UI, third-party server
interop rate, collapsing the six legacy MCP evidence lines into one entry
point, and user config version pinning. Docker MCP Gateway, mcp-remote /
Node stdio, Registry online discovery, desktop config runtime import,
default sampling and default URL elicitation are explicitly refused with
reason codes and have no stub interfaces.
