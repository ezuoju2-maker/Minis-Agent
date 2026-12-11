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

1. **Lightpanda is a semantic engine, not a small Chrome.** It has no pixel
   rendering pipeline, but since **1.0.6** it has a layout engine: CDP's
   `Page.captureScreenshot`, BiDi screenshots and `fetch --dump png` draw
   boxes at `getBoundingClientRect` positions, `Page.getLayoutMetrics` and
   `DOM.getBoxModel` return more realistic values. It still "never turns them
   into pixels" — no images, fonts or CSS colours — and `PDF is always reader`
   [1][17][18]. The pinned Linux aarch64 binary needs a glibc loader that
   Android's Bionic does not provide [2]. Vision assertions, occlusion /
   coordinate hit-testing, WebAuthn, the system clipboard, real permission
   prompts and print-fidelity PDF must be routed to the visible surface
   **before dispatch**; a structure overview can stay on the headless backend
   with an explicit `BOX_LAYOUT` label. See the 2026-12-11 recheck errata at
   the end of this file.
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
reroute for the headless `screenshot` action, split into a `mode=layout`
box-layout PNG path for structure checks and a pre-dispatch reroute for
visual / coordinate tasks (see the 2026-12-11 recheck).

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

## Errata (2026-12-11 recheck)

The paragraph above originally said "no `Page.captureScreenshot`, no
`printToPDF`, no `Emulation`, no `getBoundingClientRect`" as an absolute fact.
That is true for 1.0.5 and earlier, not for the pinned **1.0.6**. Official
1.0.6 release notes (2026-11-27) say "Screenshots now use the layout engine"
and "PDF is always reader"; the official layout blog FAQ says "Can Lightpanda
take screenshots? Yes ... draw each element as a box ... never turns them into
pixels" [17][18]. The Browser tools page calls the screenshot "Not a
pixel-accurate browser rendering (no images, fonts or CSS colours)" [19].

A compatibility table inside the upstream repository still lists screenshot
and PDF as Not Supported [20]. It carries no version marker and conflicts with
the official release notes, so it is marked **version unverified** and is not
used as a code fact. The 1.0.7 final release date, 1.0.8-rc status and the
post-1.0.7 Service Worker / IndexedDB / WebSocket matrix are all **pending
verification**; routing treats them as unsupported.

Stagehand v4's "NEVER retry act()" is a verbatim clause in the official
migration guide, not merely an inference [21]. CDP flat mode gives each
`sessionId` its own id space, so an in-flight audit identity must be
`(epoch, sessionId, id)`; `Target.closeTarget.success` is not proof that an
in-flight action terminated [22]. MCP 2026-07-28 further states a broken
response stream loses the in-flight request and must be re-issued with a NEW
request id [23].

Full recheck: `docs/research/browser-2026-12-recheck.md`; CI and score:
`DELIVERY.md` board 6 and `evals/browser-acceptance.md`.

### Additional sources

- [17] lightpanda-io/browser Releases (1.0.6, 2026-11-27): https://github.com/lightpanda-io/browser/releases
- [18] What does Lightpanda see? (layout FAQ): https://lightpanda.io/blog/posts/what-does-lightpanda-see
- [19] Browser tools (screenshot, `mode=reader|layout`): https://lightpanda.io/docs/reference/browser-tools
- [20] Upstream `compatibility.md` (version unmarked, conflicts with [17]): https://github.com/lightpanda-io/browser
- [21] Migrate Playwright to v4 ("NEVER retry act()"): https://docs.stagehand.dev/v4/migrations/playwright
- [22] Chrome DevTools Protocol · Target domain: https://chromedevtools.github.io/devtools-protocol/tot/Target/
- [23] MCP 2026-07-28 Key Changes: https://modelcontextprotocol.io/specification/2026-07-28/changelog

