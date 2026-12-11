# Browser board research (2026-12-11)

Scope: the three web surfaces in this app — `minis-web` static fetch,
`browser_headless` (Lightpanda 1.0.6 + CDP in PRoot), and `browser_use`
(on-device WebView driven through the accessibility tree). Facts and advice
are separated; every fact has a source. This is the research step for board 6,
not a claim that the board is finished.

## What the leading implementations actually do

| Implementation | Page representation | Anchor | Recovery rule |
|---|---|---|---|
| browser-use | merged DOM + AX interactive index | per-snapshot index | re-snapshot, never cache an index |
| Playwright / MCP | accessibility snapshot | role + name + ref | auto-wait on actionability, Trace Viewer |
| Stagehand v4 | `formattedTree` + `xpathMap` | XPath / selector | retry `observe()`, never retry `act()` [3] |
| Lightpanda | `LP.getSemanticTree` / `LP.dump` | `backendNodeId` | `LP.waitUntil` / `LP.waitForSelector` [1] |
| Android AX (DroidRun) | AXNodeInfo + screenshot SoM | bounds, snapshot-local | re-read tree, coordinate fallback [11][12] |
| Steel / Browserbase | CDP + recording + agent trace | CDP ids | session = one isolated VM, timeout reclaim [9] |

Two facts drive the design here.

1. **Lightpanda is a semantic engine, not a small Chrome.** It has no
   rendering pipeline: no `Page.captureScreenshot`, no `printToPDF`, no
   `Emulation`, no `getBoundingClientRect`, no IndexedDB or Service Worker.
   It answers with its own `LP` domain (semantic tree, Markdown dump,
   click/fill by `backendNodeId`, `waitUntil`) [1]. The pinned Linux aarch64
   binary needs a glibc loader that Android's Bionic does not provide [2].
   Screenshot, PDF, coordinate and layout tasks must be routed to the visible
   surface **before dispatch**, not after a runtime failure.
2. **Recovery must be decided outside the model.** Stagehand forbids retrying
   `act()` because the click or payment may already have happened [3];
   Playwright moves failure checks before the side effect [6]; CDP itself is
   unordered JSON-RPC, so a disconnect cannot distinguish "never sent" from
   "sent, reply lost" without an in-flight ledger.

## Capability routing, not a bigger tool list

A capability table is the missing layer in this repo. `BrowserSurfaceContract`
already declares which security gaps are open; `BrowserSurfaceRouter` (added in
this board) declares which of the three surfaces can actually do the work. A
capability with no live backend returns `UNSUPPORTED` with a reason; a
capability the requested backend lacks is rerouted and logged as
`browser-route`. A capable requested backend stays put; a reroute uses static
fetch, headless, then visible WebView in that order. Login-state and visibility
requirements force the visible surface or fail honestly.

## Failure modes worth writing tests for

- Coordinate drift: viewport / scrollY / DPR mismatch between screenshot and
  click; Playwright-style hit-test readback is the fix.
- AX tree gaps: Android AX covers mostly the visible region; virtual lists,
  Canvas and cross-origin iframes are missing.
- Acting before the DOM settles: SPA shells, repeated submits after a route
  change, infinite scroll without a page cap.
- Cross-session login leakage: visible WebView shares the app cookie jar;
  headless and visible surfaces do not share state at all.
- CDP disconnect: unacked commands become `UNKNOWN_OUTCOME`, never replayed;
  reconnect reconciles target and command ids.
- JS bridge forgery: page-controlled bytes must never be able to resolve a
  tool result; the existing nonce bridge covers this.
- Big downloads and `LP.dump` output without `maxBytes`.

## What this board added, and what it did not

Added: a capability matrix with reroute/unsupported decisions and NDJSON
evidence; a CDP in-flight ledger with disconnect and reconciliation semantics;
a bounded browser action ledger with offline replay verification; source-level
wiring tests pinning all three to production entry points; and a structured
reroute for the headless `screenshot` action, which the pinned Lightpanda build
cannot perform.

Not added (needs a device or a corpus, see `EXCEPTIONS.md`): real AX-tree
`@refs` and snapshot diffing, a four-level locator fallback, a unified
`WaitPlan` with fixture sites, cross-session cookie isolation, real-device ROM
degradation measurements, a labelled extraction set, and a browser-specific
injection corpus. These are not claimed as done.

## Scoring discipline

The 12-dimension rubric in `evals/browser-acceptance.md` caps any dimension
without reproducible automation at 7.0 (6.0 for security/injection). A board
with only tool schemas and a manual demo scores about 5.6 [3][4][9]. Scores
are computed from runnable tests, not from how complete the code looks.

## Sources

- [1] Lightpanda CDP / LP domain: https://lightpanda.io/docs/reference/cdp-lp-domain
- [2] Lightpanda aarch64 glibc requirement: https://blog.gitcode.com/6fa56dcbac7ab5af9beb1a610adde3bc.html
- [3] Stagehand v4 migration (observe vs act): https://docs.stagehand.dev/v4/migrations/v3
- [4] Playwright best practices / Trace Viewer: https://playwright.dev/docs/best-practices
- [5] browser-use interactive index pipeline: https://developer.aliyun.com/article/1778841
- [6] Playwright actionability: https://playwright.dev/
- [9] Steel session isolation: https://steel.dev/docs/get-started/about-steel
- [11] DroidRun AndroidWorld result: https://droidrun.ai/benchmark/
- [12] DroidRun shared agent state: https://zread.ai/droidrun/droidrun/agent/droid/docs/quickstart.mdx
- [13] Vendor ROM WebView AX node gaps: https://ask.csdn.net/questions/9900009
- [16] SSRF pitfalls (resolved IP, redirects, IPv6): https://www.bytecamel.com/courses/api-security-in-depth/ssrf
- Repo evidence: `docs/web-toolchain.md`, `web/BrowserSurfaceContract.kt`,
  `web/BrowserActionPolicy.kt`, `web/BrowserOriginSet.kt`.

Evidence limits: the Lightpanda compatibility matrix is upstream documentation,
not a measurement on this PRoot/Android combination; the DroidRun 91.4% and
Mobile-Agent numbers come from different environments and are not comparable;
all vendor-ROM, real-network and real-model behaviour needs on-device runs.
