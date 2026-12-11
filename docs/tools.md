# Tools

The model picks a tool by name; the app executes it on the device. Tools come in
three shapes:

- Built-in tools, defined in `tools/AgentTools.kt` and dispatched from
  `ChatViewModel.executeTool`.
- Sandbox commands, preinstalled in the Ubuntu 24.04 PRoot image and reached
  through `shell_execute` (python3 with pandas / pypdf / beautifulsoup4, pandoc,
  poppler, tesseract, ffmpeg, imagemagick, node, gcc, ripgrep, jq, sqlite3 and
  the `minis-*` helpers).
- MCP tools, added at runtime under the `mcp__` prefix through the `mcp_call`
  gateway.

## Registry

`tools/ToolCatalog.kt` holds one row per capability: domain, approval tier,
offline availability, one-line description and search tags. A new tool is not
finished until it has a row. `ToolCatalogTest` builds the tool list under every
flag combination and fails if any shipped name is missing.

Tool definitions always travel in the request, so the catalogue does not.
`tool_search` is the deferred entry point: the model describes what it wants to
do, gets the exact tool names and arguments back, then calls one directly. That
keeps a large inventory from inflating the cached prefix. Queries are matched
against name / tags / summary / domain with filler words removed and a stable
relevance score, so "how do i extract pdf" resolves instead of failing on an
AND match. Each hit also carries the normalised approval tier.

Runtime MCP definitions pass through `ToolDefinitionGuard` before publication.
The registry truncates a description to 180 characters for the prompt; the
guard hashes the **full** source text, the parameter names, the annotations,
the required list and every parameter description. A changed pin is a rug pull
and is reported as `definition-changed`; instruction-shaped metadata, boundary
forgeries, hidden Unicode and cross-server references are `poisoned` and the
published description is replaced with a neutral one. One `tool-definition`
line per definition lands in `McpToolRegistry.definitionAudit` (turn 0 =
registration time). This is the definition channel; the result channel is
already covered by `UntrustedContent.wrap` and `TaintLedger`.

Definitions are still sent in full every turn. MCP recommends switching to
threshold-based deferred loading once tool schemas reach 1–5% of the window
(`auto:5`). `DeferredToolBudget` now measures that share on every turn and emits
one `tool-defer` line with the resident set, the cold tail and the tokens a
switch would free. The switch itself is deliberately not applied: 32 golden
session wire hashes pin the exact request, so changing which definitions are
sent belongs behind a CI green light. This is measurement and policy, not a
claim that deferral is live.

## Health

`tools/ToolHealth.kt` rolls up calls, failures, cache hits and durations per
tool, including p95. `TraceLog` keeps the individual events; the rollup answers
which tool is called most and which fails often. High-use, low-success tools are
the ones whose description or behaviour needs fixing first. `worst()` returns
them in that order. The rollup is now fed from `executeToolCached` (fresh calls,
cache hits) and from the preflight rejection branch; before that it was only
exercised by its own unit test.

## Errors

`tools/ToolErrorTaxonomy.kt` turns a failed result into one of eight classes —
argument contract, business rejection, permission denial, transient, rate
limit, timeout, format, unknown — with a retryable flag, a recovery action and
one short hint appended to the result the model sees. A timeout on a write is
marked `unknown_execution`: the tool may already have changed state. Each
failure writes one `tool-error` NDJSON line, giving the trace an `error_type`
instead of a bare failure counter.

`tools/ToolExecutionContract.kt` crosses that error classification with the
tool's side effect. `retryable` alone is not a retry permission: a `file_write`
that returns "connection reset" must not be re-issued, because the write may
already have landed. Reads get at most two attempts with backoff; writes,
external sends and irreversible actions get zero, plus a state-check, an
idempotency-key and a confirmation requirement. The corrected hint — the
taxonomy hint verbatim plus the side-effect addendum — is what the model sees
in `[recovery: …]`, and one `tool-contract` line records the decision.

## Approval

Risk is declared at registration, not inside the tool. `CommandRiskPolicy`
assesses shell *command text* and the approval coordinator holds the user's
decision for those commands; `ToolCatalog.Risk` was previously only metadata.
`tools/ToolCallPolicy.kt` now reconciles the two vocabularies into one tier
(`AUTO` / `ASK` / `REFUSE`), applies the MCP spec's pessimistic defaults to
undeclared annotations, and writes one `tool-policy` line per call so the
applied policy is auditable. `audit()` proves every shipped tool resolves to a
tier. Generalising the shell approval boundary to every built-in tool is still
open; the tier is observable today, not yet a second gate.


## Web toolchain

`minis-web` is the cheap static path; `browser_headless` (LightPanda + CDP) and
`browser_use` (on-device WebView) are the two rendering paths. All three are
described in [`web-toolchain.md`](web-toolchain.md). The agent-controlled
network egress is now gated by a four-layer policy — URL pre-validation, DNS
resolution check, connect-time IP pinning against DNS rebinding, and per-hop
redirect re-validation — with bounded reads, RFC 9309 robots handling,
per-host pacing and one redacted audit line per attempt. Nothing here claims
JS rendering for `minis-web` or a numbered accessibility-tree snapshot for the
headless tool; both are listed as gaps in that document.

## Definition integrity

OWASP's MCP cheat sheet asks for a hash of the complete tool definition and a
re-review on any change. A 2026 cross-framework study (9,720 tests, 12
frameworks, 18 models) found no intentional defence anywhere, 22.9% attack
success, and a regex description scanner catching only 20 of 45 scenarios —
so scanning is a layer, not the control. Tool poisoning hides instructions in
descriptions, parameter schemas or return values; a rug pull silently changes
an already-approved definition; tool shadowing makes one server's description
reference another server's tools.

`ToolDefinitionGuard` implements the control. `fingerprint()` covers the
untruncated source description, sorted parameter names, annotation booleans,
required list, property ordering and every parameter description. `scan()`
checks instruction-shaped English and Chinese patterns, `[INST]` / `<|im_start|>`
role markers, `<external_content` forgeries, zero-width and bidi Unicode, and
cross-server `mcp__…__` references. Severity is explicit: a benign
`IMPORTANT:` is recorded as medium and does not block a whole server, while a
high-risk finding replaces the published description with a neutral one.
`inspect()` keeps a pin per qualified name and reports `first-seen`,
`unchanged`, `definition-changed` or `poisoned`. `McpToolRegistry.clear()`
resets the pins with the roster, so a re-ingest cannot masquerade as unchanged.

Wiring is behavioural: `McpToolRegistry.definitions()` calls `inspect()` on
every published definition and returns the sanitised one. Definition count,
names, required lists and parameter shapes are untouched, so the existing
registry contract tests still hold. The audit lines are pure strings — no
Android logging inside the pure-JVM object, so unit tests run without a mocked
`Log`.

## Deferred loading

Anthropic's Tool Search Tool excludes deferred definitions from the initial
prompt entirely: 50+ MCP tools fell from ~72K to ~3K tokens (85% reduction),
Opus 4 tool-selection accuracy rose 49% → 74%, and the system prompt plus core
tool block stay cacheable. MCP's own `auto:5` recommendation defers the cold
tail once schemas reach 1–5% of the window.

`DeferredToolBudget.plan()` estimates each definition's wire size, computes the
share of the window, and — when the share exceeds the threshold — builds a
resident set of `tool_search` + `mcp_call` + AUTO-tier tools within the
`window × threshold` budget, deferring the rest in stable name order. It never
loses a definition: `visible ∪ deferred` is exactly the input set. One
`tool-defer` line per turn carries `schema_tokens`, `ratio`, `triggered`,
`visible`, `deferred` and `saved_tokens`.

Wiring is diagnostic in this round, exactly like the board-02 adaptive
compaction threshold. The 32 `ctx-golden/android/C01..C32.json` sessions hash
the outbound wire; removing definitions changes that hash. The line makes the
cost of the current layout visible before any behaviour is switched.

## Execution contract

Production guidance separates reads from writes: reads may retry with backoff
and jitter, writes need an idempotency key and a confirmation step, a timeout
on a write is `unknown_execution`, and a tool that fails twice with the same
error must stop. The registry is supposed to carry `read/write/irreversible`
metadata so the executor enforces this rather than trusting the model.

`ToolExecutionContract.effectOf()` derives the effect from `ToolCatalog.Risk`,
category and name (unknown tools fail closed to a write). `decide()` crosses it
with `ToolErrorTaxonomy.Verdict`: a `retryable` transient error on a write
becomes `allow_retry=false`, `reason=write-side-effect-overrides-retryable`,
plus `state_check`, `idempotency_key` and (for external sends) `confirmation`.
The `addendum` is appended verbatim after the taxonomy hint, so the model's
`[recovery: …]` channel now says "do NOT retry" where it previously said "a
short backoff retry may work". One `tool-contract` line records the decision.

Wiring is behavioural: `ChatViewModel` still emits the taxonomy hint verbatim
(the existing `ToolSystemWiringTest` asserts `it.modelHint`), then appends the
contract addendum. Control flow is unchanged — this changes what the model is
told, not what the executor does.

## Tests

| Concern | Test | Cases |
|---|---|---|
| Definition hashing, poisoning, rug pull, pin lifecycle | `tools/ToolDefinitionGuardTest` | 14 |
| Schema share, resident set, determinism, NDJSON | `tools/DeferredToolBudgetTest` | 12 |
| Effect classification, retry overrides, state check, NDJSON | `tools/ToolExecutionContractTest` | 13 |

All three objects are pure JVM with no Android import; their behaviour is
asserted without a ViewModel, a device or a mocked logger.


## Network-security toolchain (board24-1)

Board 24 adds a fifteenth category, `SECURITY`, and **18** first-class tool
definitions (39 -> 57 registry rows). It is the first board to govern the
security tool surface: the PRoot catalogue had declared two `offsec` groups
(12 apt packages + 3 pip libraries) all along, and the standard bootstrap
deliberately excluded them, but no security tool was ever registered as an
agent-callable name.

- **16 domain tools** (`sec_recon` ... `sec_offensive`) run a real, offline,
  pure-JVM engine: IOC extraction, CVSS v3.1, JWT / CSP / header audits,
  secret scanning, Sigma / YARA-style matching, SBOM, STIX, MASVS checks and
  more. All are `Risk.SAFE` / `AUTO` / offline.
- **`sec_offensive_run`** is the single `ASK`-tier entry for 23 SANDBOX and
  EXTERNAL engines. 13 active-scanning engines are `authorizedOnly`: a token,
  an explicit target allowlist and a written scope are all required, and the
  default is DENY.
- **`sec_catalog`** is the deferred-discovery entry. It returns the full
  48-tool / 16-domain / 3-backend inventory on demand, so 48 schemas never
  enter the cached prefix — the same trick `tool_search` uses.

`ToolCatalog.BUILT_IN`, `AgentTools.buildTools()`, `ToolCallPolicy.resolve()`
and `ChatViewModel.executeTool` were all extended; the dispatch lands in
`SecurityToolGateway`. Full inventory, authorisation model and the honest
limits (15 sandbox packages were never installed here; 8 external engines
fail closed with `NEEDS_BACKEND`) are in `docs/security-toolchain.md`.

Gate: `python3 scripts/verify_security_toolchain.py --strict`.

## Preinstalled tool directory (board03-2)

`CliAssetManifest` is the shipping inventory (69 rows, 16 domains), but it used
to be invisible to the model: `tool_search` only searched the 57 built-in
registry entries, and the router's second level was an 18-line hand-written
command table. A large tool list therefore existed on disk while the agent
still had to guess a shell command.

`PreinstalledToolDirectory` fixes that. It merges the shipping inventory with a
63-row security-tool matrix (58 researched entries expanded across 13
subdomains) and publishes the result through `tool_search`:

- every row carries an **upstream supply fact** ("official linux_arm64
  release", "x86_64 only", "arm64 asset unverified"), a **PRoot verdict**
  (runnable / degraded / unavailable / unverified), the **kernel capability**
  it needs, the exact local command, and a fallback;
- tools the phone cannot run are marked `REMOTE-ONLY` instead of being left in
  the list as if they worked. That covers AF_PACKET / raw-socket scanners,
  ptrace debuggers, GPU hash cracking, eBPF sensors and x86_64-only GUI apps;
- `tool_search` appends a bounded, stable directory section on both its hit and
  miss paths. Lines do not start with `- ` so the built-in bullet count keeps
  its meaning. `ToolRoutePlanner.recommendation()` points to a specific engine
  query.

Declared readiness and device verification are separate numbers. `line()`
emits `declared_ready_rate` alongside `verified_rate`, `verified_on_device` and
`verification_status=unverified`. Counting names is not evidence that a tool
works: nothing in the matrix has been smoke-tested on a real Android 13
device, so `verified_rate` is 0.000 until a device matrix exists. `audit()`
rejects an unverified tool labelled as verified, an unavailable tool with no
route, and any raw-socket tool claimed runnable.

The runtime `CapabilityProbe` (14 checks: ELF machine, raw sockets, ptrace,
`/dev` nodes, pip wheels, binary smoke tests, process-group kill, disk/memory
waterline, Doze/FGS) is **not** implemented; see `EXCEPTIONS.md`. The directory
is a declaration and a routing aid, not a claim that the binaries are present.

Research: `docs/research/tool-system-2026-12-full-recheck.md`.

