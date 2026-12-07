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

## Verification

- `.github/workflows/mcp-protocol.yml` compiles every shipped guest Python
  module and runs `tests/mcp_protocol_test.py` (46 stdlib-only cases) on every
  push to main.
- JVM contract tests under `app/src/test/java/com/openminis/app/mcp/` cover the
  Kotlin mirror and the `refresh` wiring.

## Known gaps

- **No UI yet for mid-call elicitation or sampling approval.** The guards are
  wired into the protocol layer and the capability declaration, but the dialogs
  that show the form, the URL host, or the sampling prompt are not built. Until
  they are, sampling stays denied and elicitation requests are not answered by
  the app. This is deliberate: declaring a capability without a human step is
  worse than not declaring it.
- **No live `tasks/*` or `subscriptions/listen` calls.** The state machine and
  watcher exist and are tested, but the CLI does not issue those RPCs yet.
- **Isolation is verbatim-correlation only.** Board 12 refuses a fragment that
  appears word-for-word in another server's arguments; a paraphrase, an
  encoding change or a base64-wrapped payload leaves no marker. The agent can
  still be socially engineered into retyping the destination. A real
  cross-server trust boundary needs the server-side `roots` / audience
  enforcement from the spec, not just a client guard.
- **No real-device validation** of the modern HTTP path (`_meta` on every
  request, no `Mcp-Session-Id`) against a 2026-07-28 server.
