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
keeps a large inventory from inflating the cached prefix.

## Health

`tools/ToolHealth.kt` rolls up calls, failures, cache hits and durations per
tool, including p95. `TraceLog` keeps the individual events; the rollup answers
which tool is called most and which fails often. High-use, low-success tools are
the ones whose description or behaviour needs fixing first. `worst()` returns
them in that order.

## Approval

Risk is declared at registration, not inside the tool. `CommandRiskPolicy` and
the approval coordinator read the tier to decide whether a call runs, shows a
card, or is refused. MCP tools pass through the same boundary as built-in ones.
