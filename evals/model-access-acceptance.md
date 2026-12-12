# Board 11 · 模型接入验收（2026-12-11 复核）

评分口径沿用 `evals/memory-acceptance.md`：0–10 每维，**无自动化证据封顶 7.0**；9.0+ 需可重跑测试 + 定量结果 + 失败路径覆盖；总分 ≥9.0 且无维低于 8.0 才算「顶尖」。外部厂商自报数字只作方向依据，不进基线。

## 可重跑证据

| 测试 | 用例 | 证明 |
|---|---:|---|
| `ApiKeyPoolTest` | 13 | 分隔符解析、SHA-256 ref 不泄露原 key、3:2:1 权重在 60 次选择中精确 30/20/10、单 key 原样返回、429 冷却、AUTH 禁用、QUOTA 6h、NETWORK 不归咎、全冷却返回 null、冷却兜底不重试禁用 key、NDJSON 无 key |
| `ProviderDegradationPlanTest` | 6 | 健康计划不改序、厂商 OPEN 跳过并换厂商优先、模型维度复用 loop 键、region/protocol/business 三维各自阻断、allowOneProbe、NDJSON |
| `ProviderSloMonitorTest` | 10 | 空窗口、nearest-rank p50/p95、96 样本上限、p95/success/diversity/cache 四类告警、最小样本门槛、NDJSON 无 prompt/key、alert 行 |
| `ProviderStreamErrorParityTest` | 11 | `server_error` 与 HTTP 500 同形、`rate_limit_exceeded` → RateLimited、overloaded → 503、gRPC RESOURCE_EXHAUSTED → 429、quota 429、overflow 400、auth、未知码不造状态、Responses 接线、Anthropic 既有映射、mapper 纯 JVM |
| `ProviderWireGoldenCorpusTest` | 6 | 四方言同一组 usage 归一、同一套 finish 词表且保留 vendor 原值、方言级 double-count 风险、三 wire 错误分类一致、语料覆盖四方言、缓存不双计 |
| `ModelAccessWiringTest`（更新） | 17 | 20 项 15/4/1、PARTIAL 两项未变、五维/密钥池/流对齐的状态、gates 35、NDJSON 计数 |
| `HttpErrorClassifierTest` / `ProviderResilienceTest` / `ProviderWireContractTest`（既有） | 15 / 17 / 28 | 单一 HTTP 分类表、三态断路器、能力矩阵与 finish 归一 |

新增 JVM 用例 **46 条**（13 + 6 + 10 + 11 + 6），其中 29 条（密钥池 / 降级 / SLO）与 17 条（流错误 / 语料）已在本机用 Kotlin 2.1 + JUnit 4.13.2 编译运行通过；CI 结果见下节。

## CI

<!--CI-->

## 12 维评分

| # | 维度 | 分 | 依据与限定 |
|---:|---|---:|---|
| 1 | 四方言与统一接口 | 9.2 | Chat Completions / Responses / Anthropic / Gemini 各自成适配器，统一 `LLMProvider`；thinking 夹取、max-output、monolithic 流只做一次 |
| 2 | 思考/推理回传 | 9.0 | Anthropic thinking + signature、Gemini thoughtSignature、OpenAI reasoning_content/items；`ThinkingWireGoldenSnapshotTest` 等既有用例 |
| 3 | 用量归一与缓存计费 | 9.3 | 四方言 + 四用量方言，cache read/write 扣减；本轮四方言语料把同一组数字钉死 |
| 4 | 错误分类与重试 | 9.2 | 单一 `HttpErrorClassifier`；流事件改走 `StreamErrorMapper`，`server_error` 与 HTTP 500 同形，模型组回退可按同一条件触发 |
| 5 | 密钥池与凭据轮换 | 8.8 | 平滑加权轮询、`Retry-After` 冷却、配额 6h、AUTH 禁用、429 轮换；**无权重 UI**，OAuth 不池化 |
| 6 | 回退链与五维降级 | 9.0 | 模型组链 + 五维计划；主厂商 OPEN 时换厂商优先；全阻断时保留一次探测；**区域取 base URL host**，无地理路由表 |
| 7 | 能力协商与预检 | 8.0 | 三态 UNKNOWN、声明来源阶梯、BLOCK 与回退候选过滤；**仍是声明式，不探测模型**，128k 兜底仍在 |
| 8 | 断路器与恢复 | 8.8 | CLOSED/OPEN/HALF_OPEN、相关失败、半开单探测、FAIL_FAST；**内存态，重启清零** |
| 9 | SLO 与可观测 | 8.6 | p50/p95 TTFT、成功率、缓存命中、错误多样性、tokens/success；**成本按 token 不按货币**，告警只落日志 |
| 10 | 契约、文档与接线 | 9.2 | 契约 15/4/1、`board11-1` 锚点不变、新层 `board11-2`；调研/验收/简报/例外/CHANGELOG 齐全 |
| 11 | 测试与可复现 | 9.0 | 46 条新用例 + 既有分类/断路器/契约用例；本机 46 条通过，CI 见上节 |
| 12 | 真实供应商与真机 | 6.0 | 无真实 API key、无真机、无四家供应商的线上回放；仅靠纯 JVM 与源码级接线 |

合计 **104.1 / 12 = 8.68**。若剔除维度 12（本轮无真机/真实 key 条件），其余 11 维均分 **9.04**。按本仓口径**不宣称整体 9.0+**：维度 7、9、12 的限定是实质性的，不以「代码看起来完整」替代。

## 与领先实现的对照

- **LiteLLM Router**：`allowed_fails` 按错误类型分阈值、`cooldown_time`、跨模型组 fallback 已对齐；差距是没有 Redis/多进程共享的 deployment 健康表，本仓是单进程内存态 [3][6]。
- **OpenRouter**：provider 级 failover + model 级 fallback 两级都有；差距是没有价格/延迟加权的 provider 排序（本仓按用户模型组顺序 + 厂商多样性）[7][8]。
- **LLM Gateway / Hermes / Bifrost**：多 key、401 拉黑、402 长冷却、加权轮换已对齐；差距是没有 per-key 权重编辑 UI 与 OAuth token 池 [1][2][4]。
- **OpenAI 官方错误语义**：429 的 `slow_down` 与 503 的 `server_is_overloaded` 已按不同族处理，`Retry-After` 尊重；流事件与 HTTP 同形 [9][10][11]。

## 例外与未覆盖

1. **真实供应商回放**：没有四家厂商的有效 key，未做线上 429/5xx/SSE `response.failed` 的端到端注入；证据是纯 JVM 映射与语料。
2. **真机**：未在 Android 13 设备上验证 429 轮换、401 禁用、五维降级与 SLO 告警的实际时序。
3. **区域维度**：区域键是配置 base URL 的 host，不是地理路由；跨区域容灾未实现。
4. **价格台账**：契约仍 ABSENT；`tokensPerSuccess` 不是货币成本。
5. **权重 UI**：池支持权重，界面只提供等权；用户无法把主 key 设成 3、备份设成 1。
6. **适配器全量回放**：共享语料覆盖归一化层，请求构建与 SSE 解析仍各自快照测试，契约标 PARTIAL。

## 引用

[1] https://llmgateway.io/blog/how-we-handle-llm-provider-failover
[2] https://hermes-agent.nousresearch.com/docs/ko/user-guide/features/credential-pools
[3] https://docs.litellm.ai/docs/router/learn/reliability
[4] https://www.getmaxim.ai/articles/automatic-failover-and-load-balancing-for-llm-apps/
[5] https://docs.elftia.com/ko/docs/features/llm-providers/api-key-pools/
[6] https://docs.litellm.ai/docs/router/api_reference/configuration
[7] https://openrouter.ai/blog/insights/model-routing/
[8] https://openrouter.ai/docs/guides/routing/provider-selection
[9] https://platform.openai.com/docs/guides/rate-limits
[10] https://platform.openai.com/docs/guides/error-codes
[11] https://platform.openai.com/docs/api-reference/responses-streaming


---

## 2. Board 11 full rewalk (2026-12-12; this section supersedes section 1)

The user ordered all 24 boards re-walked from board 1. Board 10 closed at
`main` `026812ae1e90`. This section re-walks board 11 in the same six steps
and **does not reuse the 12-dimension equal-weight 8.68 / "11 dimensions
average 9.04" verdict above as fact**; section 1 stays as a historical
record and loses wherever it conflicts.

The user's board-11 entry is just "模型接入" with no "重点关注" bullet.
That is **not a scope cap**: unlisted parts must still go through the full
six-step loop at the same standard. The previous score was **8.68 < 9.0**,
so this round must close the gap or honestly register the ceiling.

### 2.1 Research (done before any code)

`docs/research/model-access-2026-12-full-recheck.md` (in repo) plus the full
5-chapter / graded-citation report `模型接入全量重走深度调研.md` and
`data_scorecard.csv` in this development workspace. Four independent
corrections were made to the research draft:

1. **Protocol evidence boundary.** OpenRouter's first-party Responses-
   compatible docs give `response.failed` / `response.incomplete` /
   `incomplete_details` / `response.output_text.delta` / `[DONE]`, and
   explicitly say the body **before** the stream starts is JSON (not SSE)
   and that feeding SSE comment lines to a JSON parser breaks the loop.
   Those two facts are the direct source of the 16 malformed SSE shapes.
   The OpenAI / Anthropic / Gemini reference pages were unreachable this
   round, so Responses event names take OpenRouter's official compatible
   layer as the A-level witness; Anthropic `signature_delta` / 529 and
   Gemini `thoughtSignature` / `thinkingBudget` are A- (official doc family
   plus authoritative SDK cross-check). `reasoning_content` /
   `reasoning_details` are marked **vendor extensions, not a cross-vendor
   standard**.
2. **Reliability semantics, not silver bullets.** LiteLLM `allowed_fails`,
   default `cooldown_time` 5s, `retry_after` and per-deployment cooldown
   isolation were verified; OpenRouter `allow_fallbacks` (provider-level)
   and `sort.partition` (model-level) are **two independent mechanisms**;
   OWASP's current list is the 2025 ten entries. All vendor self-reported
   benchmark / blog numbers stay out of the scoring baseline.
3. **Independent verdict on the old 8.68 / 9.04.** The arithmetic is
   consistent (12 x 8.68 - 11 x 9.04 = 4.72), but "11 dimensions already
   9.04 while still not claiming 9.0+" never said whether the block was a
   short-board failure or an evidence-grade failure, and the 11 dimensions
   mixed in many DECLARED tokens (class names, file counts, 15 "defined"
   contract items). Under this round's 11-dimension weights the old
   per-dimension assumptions recompute to **7.445** and declared-only to
   **3.24**. The shipped surface is substantial (four adapters, a 2,704-line
   `ProviderRepository`, a 20-gap contract at 15/4/1, `ApiKeyPool`,
   `ProviderDegradationPlan`, `ProviderSloMonitor`, `StreamErrorMapper` and
   46 prior JVM cases). Nothing needs a new architecture.
4. **Two contradictions inside the draft, corrected here.** (a) The draft
   said `claim_9_pass=false` because it put the device dimension inside the
   engineering short-board set; boards 08/09/10 use the **ten non-device
   dimensions** (min 9.2 >= 8.5), so `claim_9_pass` is **true** while
   `strict_claim_9_pass` stays false. (b) Its table printed 9.269 for BOTH
   current and full-evidence scenarios, but D9 rises 8.4 -> 9.00 at weight
   8, so the full-evidence score is **9.317**, not 9.269. Both corrections
   are emitted in `ModelAccessScorecard.line()`.

### 2.2 Current state (read from `main` source, not the old brief)

Five real breaks found this round:

1. **Seventh "zero correlation fields" instance.** No shipped model-access
   evidence line (`ModelAccessSurfaceContract.line`, `ProviderWireContract.audit`,
   `ProviderResilience.audit`, `ProviderSloMonitor.line`, `ApiKeyPool.line`,
   `ProviderDegradationPlan.line`) carries `trace_id / span_id / session_id /
   chain_seq / event_hash`, and none split `evidence_class` from
   `runtime_class`. Board 05 `sandbox_exec` overlaps 2/28; 06 `web_fetch` 0;
   07 `device-action` 0; 08 MCP 0; 09 skills 0; 10 memory 0; 11 still 0.
2. **No main-loop wiring.** Boards 1-10 all emit evidence lines from
   `ChatViewModel`; model access emits none.
3. **No quantified wire / stream / concurrency report.** The four
   `provider-corpus/*.json` fixtures are fixed snapshots,
   `ProviderStreamErrorParityTest` is 11 hand-filled mappings, and
   `ApiKeyPoolTest`'s exact 3:2:1 ratio is proven only in a **single-threaded
   60-pick** window. There is no >=1,000-case gold-label-independent corpus,
   no independent HTTP decision table with malformed-SSE dual rates, no
   8-thread report and no mutation control.
4. **The disabled state and the score are not provable.** The capability
   matrix is DECLARED strings (the real reason old dimension 7 was 8.0);
   the 20-gap contract is a static list; 8.68 was a prose table with the
   short-board and 8.9-cap rules absent from code.
5. **Structural double entry point, verified by reading source.** The draft
   suggested splitting the 2,704-line `ProviderRepository` into a thin
   `ModelGateway` facade. `thinking` / `voice` are **cross-cutting** and
   `openai` / `anthropic` are **vertical protocol slices** — their
   intersection is design intent, NOT duplicate layering (the same mis-read
   board 09 had to correct for radar/scout and board 10 for
   guard/governor/retrieval). The one real break is the Repository /
   `ChatViewModel` double entry point.

**Verified NOT a break / corrected:** all four adapters, thinking pass-back,
usage normalisation, `HttpErrorClassifier`, `RetryPolicy`, five-dimension
degradation, SLO window and `StreamErrorMapper` are correct and were **not**
rewritten. Collapsing the double entry point / inheriting `openrouter` and
`xai` from a compat adapter / sharing one integrity component is registered
as an open item rather than done for the appearance of change: it would
touch verified disk / registration paths and cross-board anchors, three
earlier CI rounds were needed to converge the policy layer, and there is no
device data proving a rewrite is better.

### 2.3 Real changes (commit `d517076aa87e`, in `main`)

| File | Change |
|---|---|
| `provider/contract/ProviderWireCorpus.kt` (new, pure JVM) | 1,000-case five-family / four-dialect corpus whose gold label is generated independently of the normaliser; different key names, key orders and vendor error codes per dialect; cached-token double-count guard; 16 malformed shapes; four mutation controls (double-count / passthrough / unknown-as-success / always-same) |
| `provider/contract/ProviderStreamParity.kt` (new, pure JVM) | 1,000 malformed-SSE property cases, an **independent** 9-fault HTTP decision table (not a re-read of the stream classifier), full retryable / fallbackable / rotateKey parity, 16 malformed shapes including pre-stream JSON and a DONE-before-data frame, three mutations, tautology checks computed rather than hard-coded |
| `provider/contract/ProviderKeyPoolEvidence.kt` (new, pure JVM) | Drives the real `@Synchronized` `ApiKeyPool` from 8 threads x 60 picks = 480; exact 240/160/80 ratio, 429 cooldown skips, 401 permanent disable, NETWORK never blamed, all-cooling fallback never retries a disabled key, always-first-key mutation drifts 100% |
| `provider/contract/ProviderCapabilityProbe.kt` (new, pure JVM) | 25 three-state facts (4 first-party platform + 9 DECLARED capabilities + 8 unsuitable + 4 `null + NO_DEVICE`), five fail-able invariants, 10,000-tick default-off gate with enabled control and no-gate mutation, and a **board-12 wiring contract string table explicitly not implemented** |
| `provider/contract/ProviderAuditBridge.kt` (new, pure JVM) | **Delegates** to board-10 `MemoryAuditBridge` (itself delegating to board-06 `BrowserAuditBridge`) — no seventh chain. Idempotent `attach()`, 1,000-row bidirectional unique back-reference, explicit `wide 28 -> chain 6` and provider overlap 0 -> 6, `prompt_or_key_in_audit=false`, `vendor_replay=false`, `board12_contract_only=true` |
| `provider/contract/ModelAccessScorecard.kt` (new, pure JVM) | 11 weighted dimensions (sum 100, 10 engineering), reuses board-05 `RuntimeScorecard` constants, dual views, no renormalisation, `platform_hard_ceiling=false`, `no_device_ceiling=true`, five recomputable scenarios plus both draft-correction notes |
| `ui/chat/ChatViewModel.kt` | Six new evidence lines after the board-10 lines; no existing line changed |
| 7 test files (new **62 cases**) | corpus 9, parity 9, key pool 8, probe 9, bridge 10, scorecard 9, source-level wiring 8 |

### 2.4 Verification

| Item | Result |
|---|---|
| `audit-sources.py --strict` | `strict rules failing: none` |
| `check-cli-assets.py` | `ok (23 python module(s), 39 wrapper(s))` |
| `verify_i18n_coverage.py --strict` | `RESULT PASS (strict, 0 error(s))` |
| `verify_security_toolchain.py --strict` | `RESULT PASS (strict, 0 error(s))` |
| Bracket lexical scan | 14 changed/new Kotlin files all 0 unbalanced |
| Commit `d517076aa87e` build | `48949942570` → **failure**: a KDoc line in `ProviderWireCorpus.kt` contained `provider-corpus/*.json`; Kotlin treats `/*` as a nested block-comment opener and reported `Unclosed comment`. `assemble` / `unit-tests` / `evals` failed, `audit` was success, `release` / `device-smoke` skipped; same-commit `secret-scan` / `web-toolchain` / `mcp-protocol` all success |
| Fix round 1 `cc7744925907` build | `48950456199` → **success** (`assemble` / full `unit-tests` / `evals` / `audit` / `device-smoke` all pass, `release` tag-only skipped); same-commit `secret-scan` / `web-toolchain` / `mcp-protocol` all success. Only the comment wording changed; production logic and all 62 new cases are unchanged |
| Documentation commit build | See the chat brief (a docs-only commit does not change the tested Kotlin sources) |

No Android toolchain locally; Gradle / full JVM suite / guest protocol
contracts / static gates / 16 KB ELF check / API 33 emulator smoke are
covered by Actions. A real Android 13 device trace, four paid vendor keys
with a replay proxy, a versioned price ledger, per-key weight UI, a thin
`ModelGateway` facade and the three production-path collapses were **not**
done and are not written as passed.

### 2.5 Top-tier acceptance and self-assessment (two views, both reported)

11 weighted dimensions, weights sum to 100 (`ModelAccessScorecard.Dim.WEIGHT_SUM`
pinned by a test). Ten dimensions have re-runnable evidence: the shipped 46
board-11 cases and this rewalk's six quantified artifacts. D9 (on-device
fit) needs an Android 13 device trace — a `NO_DEVICE_EVIDENCE` gap, not an
architecture gap and not an OEM permanent ceiling.

| View | Value | Meaning |
|---|---:|---|
| **Primary: strict weighted over all 11 dims** | **9.269** | Clears 9.0+. No renormalisation, same conservative rule as boards 08/09/10 |
| Engineering short-board minimum | 9.2 | >= 8.5 floor, same rule as boards 06-10 |
| All-dimension minimum | 8.4 | D9 device-trace ceiling |
| **Secondary: evidence-discipline capped score** | **8.9** | Short-board 8.4 < 8.5 + no device trace |
| Full-evidence scenario (not achieved here) | **9.317** | Requires one Android 13 trace incl. Doze / weak-network SSE / Chinese UTF-8 / Keystore restart |
| Declared-only weighted | 3.24 | "Has a package, four adapters, a contract, UIs" must not score like 8.68 |
| Old per-dimension assumptions | 7.445 | Recomputed from the old table; far below 8.68 |

**Verdict:** the primary view clears **9.0+ -> 9.269**; the secondary stays
**8.9 / `strict_claim_9_pass=false`**. `ModelAccessScorecard.line()` prints
`claim_9_pass=true`, `strict_claim_9_pass=false`,
`real_device_evidence=false`, `platform_hard_ceiling=false`,
`no_device_ceiling=true`, plus `primary_note` / `ceiling_note` /
`correction_note` / `boundary_note`.

**Deliberate classification, and two documented corrections:** board 07's
D9 was an OEM fragmentation ceiling that a fingerprint can never lift, so
its strict view stays false permanently. Board 11 has **no** platform hard
ceiling (`platform_hard_ceiling=false`); D9 is a device-evidence gap, so
with one real trace the strict view legitimately turns true — the
board-08/09/10 evidence-gap pattern. The draft's `claim_9_pass=false` and
its "full evidence = 9.269" both contradict boards 08-10 and its own
table; the conflict and the corrections are recorded above and in the
source comment. No unverified vendor success rate enters any score.

### 2.6 Board-12 boundary (written, not implemented)

WorkBuddy / Qoder / MiniMax Code browser OAuth, Qoder model-unavailable
diagnosis, GitHub / Cloudflare connector checks, the nine historical OAuth
residues and adding similar OAuth providers are **board 12** work. This
board implements none of them, claims none of them and scores none of them.
`ProviderCapabilityProbe.BOARD12_CONTRACT` lists only four wiring
requirements: `CredentialProvider.provide(providerId): Flow<Credential>`
(board 12 owns refresh), `CredentialInvalidated(ref)` on 401 while board 11
only cools the ref, a SHA-256 first-8-byte `credentialRef` shared by API
keys and OAuth tokens, and `CapabilityState.UNSUPPORTED + reason` routing
to VENDOR-dimension fallback.

### 2.7 Residual (not claimed as passed)

Registered in `EXCEPTIONS.md` section BB and carried over from Q: a real
Android 13 device trace (Doze / weak-network SSE resume / Chinese UTF-8
frame split / Keystore restart clearing the in-memory pool), four vendor
keys with a 429 / 5xx / SSE `response.failed` replay proxy, a geographic
routing table, a versioned price ledger with dollar costs, a per-key weight
UI, a request->response full-chain corpus, a thin `ModelGateway` facade,
`openrouter` / `xai` inheriting a compat adapter, and a shared integrity /
revocation component. Real vendor key replay, a Redis multi-process health
table, a desktop LLM gateway, a cloud model catalog service, an OAuth
token pool (board 12), a PRoot guest proxy, a resident Node/Python provider
server and default-on active capability probing are explicitly **not**
implemented and have no stub interfaces.
