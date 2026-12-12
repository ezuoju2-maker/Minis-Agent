# 模型接入全量重走调研（2026-12-12）

本文件是板块 11「全量重走」第 1 步产出。结论不沿用 `DELIVERY.md` 板块 11 旧简报、`evals/model-access-acceptance.md` 的 12 维等权 **8.68** 自评、`EXCEPTIONS.md` Q 段，也不沿用 `docs/research/model-access-2026-12-recheck.md` 既有调研的打分。旧文件只作对照与被核实对象。完整 5 章 / 分级引用报告《模型接入全量重走深度调研.md》与 `data_scorecard.csv` 另存于本次开发工作区。事实与工程判断分开写，未核实项明确标注。

## 1. 调研范围与方法

一手资料：OpenAI Chat Completions / Responses 官方错误与流语义、OpenRouter Responses 兼容层官方文档与 provider/model 两级 failover、Anthropic Messages 529 `overloaded_error` 与 thinking signature、Gemini `thoughtSignature` / `usageMetadata` / `thinkingBudget`、LiteLLM Router `allowed_fails` 与 `cooldown_time`、LLM Gateway / Hermes / Bifrost 的 credential pool、tenacity 退避、Android 13 后台网络限制与 Keystore 官方文档、OWASP LLM 2025 十条、models.dev。证据按 A（官方 / 规范 / 论文原文）、B（权威二手整理）、C（工程推演与未核实项，不作事实引用）分级。调研先于改动完成。

**四处独立核实与纠错**（不盲信调研初稿）：

1. **协议谱系的证据边界**。OpenRouter 官方文档直接给出 `response.failed` / `response.incomplete` / `incomplete_details` / `response.output_text.delta` 与 `[DONE]`，并明确「流开始前是 JSON、不是 SSE」「SSE 注释行直接送 JSON 解析会打爆流循环」——这两条是本轮 16 类畸形 SSE 样本的直接来源。OpenAI / Anthropic / Gemini 官方参考页本轮不可达，故 Responses 事件名以 OpenRouter 官方兼容层为 A 级佐证；Anthropic `signature_delta` / 529、Gemini `thoughtSignature` / `thinkingBudget` 精确取值为 **A-**（官方文档族 + 权威 SDK 交叉），逐项标注，未把草案或社区二创写成规范。`reasoning_content` / `reasoning_details` 明确标为**供应商扩展，非跨厂商标准**。
2. **可靠性工程的语义，不是银弹**。LiteLLM 证实 `allowed_fails`、默认 `cooldown_time` 5s、`retry_after`，且冷却按 deployment 隔离；OpenRouter 的 `allow_fallbacks`（provider 级）与 `sort.partition`（model 级）是**两级独立机制**；OWASP 现行版为 2025 版十条。旧简报引用的 mem0 / Zep / OpenRouter 跑分与厂商博客数字均为自报口径，本轮**全部不进评分基线**，未逐表核实的数字标「未核实」。
3. **旧 8.68 / 9.04 的算术与口径核实**。12×8.68 − 11×9.04 = 4.72，第 12 维被记 4.72 分，把均分从 9.04 拉到 8.68 算术上成立；问题在于「11 维已 9.04 却仍不宣称 9.0+」没有说明是**短板线未过**还是**证据等级不足**，且 11 维里含大量 DECLARED token（类名、文件数、`ModelAccessSurfaceContract` 20 项里 15 个「已定义」）。本轮判定为两者兼有、以证据为主。按本轮 11 维权重重算，旧逐维假定只有 **7.445**，仅声明情景 **3.24**。既有实现扎实（四适配器、`ProviderRepository` 2704 行、20 项契约 15/4/1、`ApiKeyPool` / `ProviderDegradationPlan` / `ProviderSloMonitor` / `StreamErrorMapper`、46 条既有用例），**架构层面无需换架构**。
4. **调研初稿两处口径矛盾，本轮纠正并如实并报**：
   - 初稿判「当前主口径加权 9.269，但 `claim_9_pass=false`」，理由是端侧维 8.4 < 8.5。这与板块 8/9/10 的 shipped 实现冲突：`claim_9_pass` 用的是**工程维**短板线（剔除真机维后的 10 维 min ≥ 8.5），这里 10 维 min = 9.2，应为 **true**；`strict_claim_9_pass` 才是 false（全维 min 8.4 + 无真机）。本轮按前序实现纠正为 `claim_9_pass=true`，并把分歧写进验收与评分器 `correction_note`。
   - 初稿表 3 把「全证据情景」与「当前主口径」的加权都写成 9.269，但端侧维从 8.40 升到 9.00、权重 8，差 0.048。精确复算：**当前 9.269、全证据 9.317**。评分器以可机算数值为准，不沿用 9.269。

## 2. 端侧可落地形态与「不适合」清单

| 路径 | 判定 |
|---|---|
| 纯 JVM 四方言金标语料 + 独立 HTTP/流双表 | **主路径**，1,000 例可复跑、gold label 独立于归一化路径 |
| 8 线程并发真实密钥池举证 | **主路径**，`ApiKeyPool` 的 `@Synchronized` 可直接测 |
| 三态能力矩阵 + `null + NO_DEVICE` + 默认关闭零副作用 | **主路径**，声明式能力矩阵不得按 MEASURED 计 |
| 板块 10 `MemoryAuditBridge` → 板块 6 链块 1,000 行反查 | **主路径**，补第七次零关联字段，不造第七个桥 |
| Room + 离线模型目录种子（models.dev + TTL/版本号） | 主路径，纯端侧 |
| 内置版本化价格台账（`effectiveFrom` + 过期显示「估计」） | 轻量可做，但本轮**不落地**（价格漂移风险，登记例外） |
| 真实四家 API key + 线上回放代理 | 不适合本轮：需付费额度与用户授权，缺即证据缺口非硬顶 |
| Redis / 多进程共享健康表 | 不适合：单 App 单进程，多一跳多一故障域 |
| 桌面常驻 LLM gateway | 不适合：违背「不接桌面常驻进程」，断网即不可用 |
| 常驻 Node / Python provider server / PRoot guest 代理 | 不适合：Doze 不可靠、密钥二次暴露、零收益 |
| 云端模型目录服务 / 官方记忆 Registry | 前者非 SLA 源；后者不存在跨平台标准，不臆造 |
| OAuth token 池、浏览器账号授权、连接器清理 | **归板块 12**，本轮只写 4 条接线契约、不落地、不计分 |
| 模型能力主动探测（发真实探针请求） | 默认否，消耗真实额度且需真 key，`UNKNOWN + NO_DEVICE` |

「不适合」清单写进 `ProviderCapabilityProbe.NOT_SUITABLE`，**不保留空壳接口**。

## 3. 对「9.0+ 可达性」的独立裁定

按 11 维加权（权重合计 100：D1 12、D2 8、D3 10、D4 12、D5 10、D6 10、D7 9、D8 10、D9 8、D10 7、D11 4）重建：10 个工程维可凭纯 JVM 举证件达 9.2–9.5；唯一受限维是 D9「端侧移动适配」——无 Android 13 真机轨迹按 `RuntimeScorecard.D8_NO_DEVICE_CEILING = 8.4` 封顶。

**主口径沿用板块 8/9/10 的更保守规则**：含全部 11 维严格加权、**不做任何归一化** → **9.269（≥ 9.0，达标）**；工程维最低 9.2 ≥ 8.5，`claim_9_pass=true`。辅口径按证据纪律封顶 **8.9**、`strict_claim_9_pass=false`（全维最低 8.4 < 8.5，无真机轨迹）。补一次真机轨迹（Doze SSE 重连、弱网断流、中文 UTF-8 分片、Keystore 重启清零）后 D9 → 9.00、加权 **9.317**、`minDim 9.0`、严格视图可正当转 true。仅声明 3.24、旧假定 7.445 两种对照情景都可机算。

**与板块 7 的关键差异**：板块 7 的 D9 是 OEM 碎片化**平台硬天花板**，补真机也不抬升，辅口径永久 false；板块 11 `platform_hard_ceiling=false`——D9 是 `NO_DEVICE_EVIDENCE` 证据缺口，补真机可解除，与板块 8/9/10 同类。`no_device_ceiling=true` 单独输出，避免把「有顶」误写成「永久顶」或「无顶」。调研 CSV 把 10 个工程维也标成 `NO_DEVICE_EVIDENCE` 属概念误用：工程维是**纯 JVM 可举证**（`engineering_gap`），密钥池是 `NO_REAL_KEY`（池逻辑可全举证），只有 D9 是真机缺口；本轮在实现与文档中逐维分开标注。

## 4. 与 `main` 源码的逐项对照（读源码核实，不沿用旧简报）

基线 `main` 提交 `026812ae1e90`（板块 10 文档闭环）。既有：`provider/` 根 21 文件、`provider/contract/` 5 文件、`provider/{openai,anthropic,gemini,openrouter,xai,thinking,voice,wire}/` 等、`ProviderRepository` 2704 行、`OpenAIProvider` 2579 行、`ChatViewModel` 模型调用、`ModelAccessSurfaceContract` 20 项 15/4/1、`ApiKeyPool` 297 行、`ProviderSloMonitor` 274 行、`ProviderDegradationPlan` 171 行、`StreamErrorMapper` 46 行、`ProviderWireContract` 470 行、`ProviderResilience` 254 行。

**核实出的五个真实断点**（不是旧简报转述）：

1. **第七次「零关联字段」**。全部模型接入证据行（`ModelAccessSurfaceContract.line()`、`ProviderWireContract.audit()`、`ProviderResilience.audit()`、`ProviderSloMonitor.line()`、`ApiKeyPool.line()`、`ProviderDegradationPlan.line()`）无 `trace_id / span_id / session_id / chain_seq / event_hash`，也无 `evidence_class` / `runtime_class` 正交拆分。板块 5 2/28、6 0、7 0、8 0、9 0、10 0，板块 11 **仍是 0**。
2. **主循环零接线**。板块 1–10 证据行都接进 `ChatViewModel`，模型接入一行都没有。
3. **无量化写入 / 流 / 并发报告**。四方言语料是 4 份固定 JSON 快照，`ProviderStreamErrorParityTest` 是 11 条手填映射，`ApiKeyPoolTest` 的 3:2:1 只在**单线程 60 次**窗口精确；没有 1,000 例 gold-label 独立的语料、没有独立 HTTP 决策表的畸形 SSE 双率、没有 8 线程并发报告、没有 mutation 变红。
4. **默认关闭态与评分不可举证**。能力矩阵是 DECLARED 字符串（旧第 7 维 8.0 的实质限定），20 项契约是静态清单；旧 8.68 只是文档表，短板与 8.9 封顶规则不在代码里。
5. **结构双入口**。调研初稿建议把 2704 行 `ProviderRepository` 拆出 `ModelGateway` 薄门面并让 `ChatViewModel` 只依赖它；读码核实 `thinking` / `voice` 是横切能力、`openai` / `anthropic` 是纵切协议，**交叉是设计意图、不是重复分层**——这与板块 9 误判 radar/scout、板块 10 误判 `guard/governor/retrieval` 同类。真正的断点只有「Repository 与 ChatViewModel 双入口」。

**结构处置的独立判断（不做大拆）**：本轮**保留** `provider/` 全部既有分层与两个入口不动，只新增纯 JVM 举证层与 `ProviderAuditBridge`；薄门面收口、`openrouter`/`xai` 继承兼容适配器、两套完整性组件下沉，均登记 `EXCEPTIONS.md` BB 段。理由：改 2704 行协调器与 `ChatViewModel` 调用路径会动已验证的落盘 / 注册路径与跨板块锚点，前序三轮 CI 才把策略层收敛到全绿，且本轮没有真机数据证明大改收益。「未点名的部分同样不得降标准」体现在补齐全部量化举证与桥接契约，而不是靠重写显得做了大改。

**核实为不构成断点**：四适配器、`thinking` 回传、usage 归一、`HttpErrorClassifier`、`RetryPolicy`、五维降级、SLO 窗口、`StreamErrorMapper` 均正确，未为凑改动而改，也未重写已验证的安全代码。

## 5. 本轮取舍

| 调研建议 | 本轮动作 |
|---|---|
| 1,000 例四方言 gold-label 独立语料 + 4 条 mutation | **已落地**：`ProviderWireCorpus`（五族、键名/顺序/错误码按方言不同、double-count 防护、16 类畸形、passthrough / always-same / unknown-as-success / double-count 全变红） |
| 1,000 例畸形 SSE + 独立 HTTP 决策表 + 同形举证 | **已落地**：`ProviderStreamParity`（9 故障独立双表、16 类畸形含 pre-stream JSON / 注释行 / DONE 前置、3 条 mutation、恒真式真实计算） |
| 8 线程 480 次密钥池并发 + 冷却 / 禁用 / 网络不归咎 | **已落地**：`ProviderKeyPoolEvidence`（真实 `@Synchronized` 池、3:2:1 精确、fallback 永不重试 disabled、假池 mutation 漂移 100%） |
| **第七次**零关联字段补链 + 1,000 行反查 | **已落地**：`ProviderAuditBridge` **委托**板块 10 `MemoryAuditBridge`（→ 板块 6 链块），幂等 `attach()`、`prompt_or_key_in_audit=false`、`vendor_replay=false`、重叠 0→6，**不造第七个桥** |
| 三态探针 + `null + NO_DEVICE` + 默认关闭零副作用 | **已落地**：`ProviderCapabilityProbe`（25 项 = 4 平台 + 9 声明能力 + 8 不适合 + 4 NO_DEVICE、五类不变量、1 万 tick + enabled 对照 + no-gate mutation） |
| 11 维评分可机算、与板块 5–10 同口径 | **已落地**：`ModelAccessScorecard`（权重 100 / 工程 10 维、`9.269 / 8.9 / 9.317 / 3.24 / 7.445` 可复算、复用 `RuntimeScorecard` 常量、不归一化、双口径 + 两条口径纠错 note） |
| 主循环接线 | **已落地**：`ChatViewModel` 在板块 10 六行之后输出六行新证据，既有行未改 |
| `ModelGateway` 薄门面 / `openrouter`/`xai` 继承 / 双完整性下沉 | **维持例外**：BB 段，说明已做到什么、差距在哪、需要什么条件 |
| 真实供应商回放 / 真机时序 / 版本化价格台账 / per-key 权重 UI / OAuth token 池 | **维持例外**：证据缺口，辅口径 8.9 封顶；OAuth 池归板块 12 |

## 6. 与板块 12 的边界（只写不落地）

板块 12 原文列 WorkBuddy / Qoder / MiniMax Code 三家手机浏览器 OAuth 授权、Qoder 模型不可用定位、GitHub / Cloudflare 连接器检查、九个 OAuth 历史残留清理、补充同类 OAuth 接入。**本板块一律不实现、不写入「已完成」**。`ProviderCapabilityProbe.BOARD12_CONTRACT` 只写 4 条接线契约：`CredentialProvider.provide(providerId): Flow<Credential>`（刷新归板块 12）、401 时只发 `CredentialInvalidated(ref)` 并冷却、API key 与 OAuth token 统一取 SHA-256 前 8 字节作 `credentialRef`、`CapabilityState.UNSUPPORTED + reason` 路由到 VENDOR 维降级。Qoder「模型不可用」的定位结果由板块 12 写入能力矩阵，本板块不自行判断账号权限。

## 7. 证据边界

- 所有新证据行都标注 JVM / 静态矩阵 / 契约模型，不冒充 DEVICE / MEASURED：`ProviderWireCorpus.line()` → `jvm-gold-label-independent-of-normaliser-no-vendor-replay`；`ProviderStreamParity.line()` → `jvm-independent-HTTP-table-not-a-vendor-replay`；`ProviderKeyPoolEvidence.line()` → `real-synchronized-pool-jvm-threads-no-live-vendor-key`；`ProviderCapabilityProbe.line()` → `declared-static-matrix-jvm-gate-model-no-real-vendor-key-no-device-trace`；`ProviderAuditBridge.line()` → `delegates-board10-...-no-seventh-bridge`；`ModelAccessScorecard.line()` 四条 note 并报。
- 主口径 **9.269** 是含全部 11 维的严格加权工程证据分，**不是真机实测、也不是真实供应商回放**；工程维最低 9.2、全维最低 8.4、辅口径 **8.9**。全证据情景 **9.317** 是复算，不是本轮实得。
- 未核实项：MINJA / mem0 / Zep 的精确成功率与基准分数、OpenAI / Anthropic / Gemini 官方参考页原文（A- 佐证已标注）、Android 13 真机 Doze / 弱网 / 中文 UTF-8 / Keystore 轨迹、四家真实 API key 的 429/5xx/SSE 端到端注入、版本化价格台账单价，均标「未核实」，不进承重证据。
- 安全内容只从「防御加固 / 授权测试 / 自有系统」口径陈述；密钥与用途必须用户显式授权、写明用途且可撤销，审计行零 prompt 全文 / 零 API key / 零供应商响应正文。
- 本文件不引用仓库内 DELIVERY / evals / EXCEPTIONS 的自评分作为事实。

## 来源（摘要，完整分级清单见工作区报告）

[1] OpenRouter 官方 Responses 兼容流文档与 provider/model 两级 failover（A，本轮核实）
[2] LiteLLM Router `allowed_fails` / `cooldown_time` 官方文档（A，本轮核实）
[3] OpenAI 官方 rate limits / error codes / Responses streaming（A-，本轮官方页不可达，经兼容层交叉）
[4] Anthropic Messages `overloaded_error` 529 / thinking signature（A-，官方 SDK 交叉）
[5] Gemini `thoughtSignature` / `usageMetadata` / `thinkingBudget`（A-，官方 SDK 交叉）
[6] OWASP LLM Top 10（2025 版十条）（A/B，条目名与年份已核实）
[7] LLM Gateway / Hermes / Bifrost credential pool、tenacity 退避（B，营销数字不进基线）
[8] Android 13 后台网络限制 / Doze / Keystore / app 私有目录官方文档（A）
[9] 板块 2 artifact 复用、板块 4 wide event 28 字段、板块 5 `RuntimeEvidenceLedger` / `RuntimeScorecard`、板块 6 `BrowserAuditBridge`、板块 7 `DeviceOutcomePolicy` / 三态探针、板块 8 `McpSchemaGuard` / `McpAuditBridge` / `McpScorecard`、板块 9 `SkillScorecard`、板块 10 `MemoryWriteGuard` / `MemoryAuditBridge` / `MemoryCapabilityProbe` / `MemoryScorecard`（仓库内一手实现）
