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

Definitions are still sent in full every turn. MCP recommends switching to
threshold-based deferred loading once tool schemas reach 1–5% of the window
(`auto:5`); measuring that share and deferring the cold tail is the next step,
not something this file claims is done.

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
