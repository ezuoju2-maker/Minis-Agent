# Web toolchain

Three different things in this repo can look at a web page. They are not
interchangeable, and only two of them are agent-controlled network egress.

| Surface | Entry point | Renders JS | Shares the user's logins | Where it runs |
|---|---|---|---|---|
| static fetch | `minis-web` (`webmd.py` → `webguard.py`) | no | no | guest PRoot / iSH |
| headless browser | `browser_headless` (LightPanda + CDP) | yes | no (isolated profile) | guest sandbox |
| on-device browser | `browser_use` → `BrowserUseManager` / WebView | yes | yes, the app's WebView | Android UI |

Rule of thumb from the browser-automation literature: **try HTTP first**. A
static fetch is tens of times cheaper and far more stable than driving a
browser; `browser_headless` is for JS-rendered pages, `browser_use` is for
pages the user should see and interact with. The app keeps these separate —
the headless engine never shares cookies with the on-device WebView.

## What was wrong before this board

`minis-web` called `urllib.request.urlopen(url)` on whatever string the model
supplied. That meant: any scheme (`file://`, `gopher://`), any port, automatic
redirects with no re-validation (a public URL could 30x into
`169.254.169.254`), `r.read()` with no size cap, and a User-Agent that
pretended to be a person's Chrome on Android. The headless tool only checked
that the URL *started with* `http://` or `https://` before `client.navigate()`,
so an injected page could aim it at the sandbox's own loopback CDP port.
`BrowserAction.NAVIGATE` on the on-device WebView had the same shape. There was
no `robots` or `Crawl-delay` handling anywhere in the repo.

## Four-layer outbound policy

`app/src/main/assets/default_mount/usr/local/lib/minis/webguard.py` is the
single guest-side implementation (pure standard library, shared by iOS iSH and
Android PRoot). `app/src/main/java/com/openminis/app/web/WebUrlPolicy.kt` is
the pure-JVM mirror used before a browser navigates.

1. **URL pre-validation** — only `http`/`https`, ports 80/443, no userinfo, no
   backslashes or control characters, ≤ 2048 chars, no `localhost` / `.local` /
   `.internal` / `.home.arpa`, and every literal IP checked against reserved
   ranges (RFC 1918, CGNAT, loopback, link-local incl. cloud metadata,
   TEST-NET, multicast, IPv6 ULA/link-local, IPv4-mapped, 6to4, Teredo,
   NAT64 — embedded IPv4 is unpacked and re-checked).
2. **DNS resolution check** — every address returned by `getaddrinfo` must be
   globally routable; one private answer refuses the whole request.
3. **Connect-time IP pinning** — the socket connects to the *validated* IP via
   `http.client` subclasses. The hostname is never resolved again, which closes
   the DNS **rebinding** TOCTOU hole. The Host header, TLS SNI and certificate
   verification still use the original hostname.
4. **Redirect validation** — redirects are followed manually, at most 5 hops.
   Every hop re-runs 1–3; `Cookie` / `Authorization` / `Proxy-Authorization`
   are dropped when the origin changes.

On top: one monotone deadline for the whole chain, chunked reads capped at
5 MiB (`MINIS_WEB_MAX_BYTES`, max 20 MiB), decompression capped *after*
inflation so a small gzip body cannot become a heap-sized string, unsupported
`Content-Encoding` refused, and a Content-Type allowlist (HTML/XHTML/plain/
JSON/XML/RSS/Atom).

## Politeness: robots and pacing

`RobotsPolicy` implements RFC 9309: most-specific `User-agent` group, longest
matching path rule wins (`Allow` on a tie), `*` and `$` patterns,
`Crawl-delay`, a 512 KiB parse limit (the RFC requires at least 500 KiB), a
24-hour cache, and at most 5 redirects for `/robots.txt`. A 4xx means no rules
(allow); a 5xx, timeout or network error means permissions are **undefined,
not open** — the fetch is refused. `HostPacer` enforces a 1 s per-host minimum,
honours `Crawl-delay`, and applies jittered exponential backoff on 429/5xx with
`Retry-After`, capped at 60 s. The UA is honest and documented:
`MinisWebFetch/1.0 (+…; docs/web-toolchain.md)`.

## Untrusted content and audit

Everything a page says is data. `ToolResultWrap.part()` already wraps every
tool result in `<external_content>` once, at the point where it becomes model
context; `WebContentBoundary` fixes the `web_fetch` tool name and
`webguard.wrap_external()` offers the same boundary (with tag-variant escaping)
for consumers that read CLI stdout directly. The guest does **not** wrap by
default, to avoid a redundant double boundary.

`WebFetchAuditLine` / `webguard.audit_line()` emit one redacted NDJSON line per
attempt: host, status, blocked code, bytes, truncated, redirects, duration,
robots verdict. No URL, query string, header value or page body — free-text
fields are scrubbed of URL fragments and HTML tags before the line is written,
the same rule `SandboxAuditLine` established on board 8. Audit goes to stderr
so `extract`'s stdout stays valid JSON.

## Wiring

- `webmd.fetch()` now delegates to `webguard.safe_fetch()` and keeps its old
  `(final_url, text, content_type)` return shape, so `to-md` / `text` /
  `extract` / `batch` are unchanged. `main_region()` still picks `article` >
  `main` > full document and warns on SPA-looking short bodies.
- `LightPandaTool.open` and `BrowserUseManager.navigate` call
  `WebUrlPolicy.check()` before navigating. UI taps use `loadURL`, which is
  intentionally **not** gated: a user may legitimately open a local dev server.
- `shell_execute` + `curl` / `wget` are **not** covered by this policy. Loopback
  is a legitimate target inside the sandbox (MCP daemon, CDP, local servers),
  and a lexical shell command cannot reliably classify its URL arguments. This
  is a documented gap, not a silent hole.

## Verification

- `.github/workflows/web-toolchain.yml` compiles every
  `/usr/local/lib/minis` module and runs `tests/web_guard_test.py` (53
  stdlib-only cases: URL/IP vectors, DNS rebinding, redirect chains, bounded
  reads, gzip bombs, robots, pacing, audit, wiring contracts).
- JVM tests under `app/src/test/java/com/openminis/app/web/` cover the mirrored
  policy, the audit line, the content boundary and the source-level wiring.

## Known gaps

The known gaps below are deliberately not claimed as done:

- **No JS rendering in `minis-web`.** It is a static fetcher; SPA shells produce
  a short body and a warning. Use `browser_headless` for those.
- **No accessibility-tree snapshot / @refs.** `browser_use` uses the Android
  accessibility tree; the headless tool returns readable text and links, not a
  compact numbered AX tree. That is the cheaper, more stable agent perception
  path used by tools like agent-browser, and is not implemented yet.
- **No third-party main-content extractor.** `main_region()` is a regex over
  `article`/`main`; Trafilatura-class extraction (0.84–0.96 F1 on independent
  sets) would be a clear quality upgrade.
- **No cross-surface isolation policy.** A compromised page can still influence
  a later tool call on another surface; `DataFlowGuard` correlates markers but
  is not a full information-flow control boundary.
- **No real-device validation** of the pinned TLS connection (SNI + certificate
  verification with a pinned IP) or of `robots.txt` behaviour on live hosts.
- **Saved `.md` headers still contain the full final URL**, including any query
  string, for citation purposes. The audit line is redacted; the user-visible
  file is not.
- **Shell `curl` / `wget` are outside the policy** (see Wiring).
- **CDP still listens on loopback.** The URL policy stops agent-driven
  navigation there, but the sandbox boundary — not this module — is what
  protects the port from other in-sandbox processes.
