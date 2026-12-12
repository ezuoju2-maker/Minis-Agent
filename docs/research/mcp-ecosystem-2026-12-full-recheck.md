# MCP 生态全量重走调研（2026-12-12）

本文件是板块 8「全量重走」第 1 步产出。结论不沿用 `DELIVERY.md` 板块 8 旧简报、`evals/mcp-ecosystem-acceptance.md` 的 12 维 **7.435** 自评、`EXCEPTIONS.md` N 段，也不沿用 `docs/research/mcp-ecosystem-top-tier-research.md` / `mcp-ecosystem-benchmarks.csv` 既有调研的打分。旧文件只作对照与被核实对象。完整 5 章 / 分级引用报告《MCP生态全量重走深度调研.md》与 `data_scorecard.csv` 另存于本次开发工作区。事实与工程判断分开写，未核实项明确标注。

## 1. 调研范围与方法

一手资料：MCP specification 各版本原文与 Key Changes（官方规范站、官方博客、SEP 变更清单）、`modelcontextprotocol` 各语言 SDK 与 Inspector、RFC 8414 / 8707 / 9728 / 7591、OAuth 2.1 draft、Android Network Security Config / Keystore / Cleartext 官方文档、OWASP 与 GHSA、AndroidWorld / DroidRun / FastMCP / Docker MCP Gateway / 官方 Registry。证据按 A（官方 / 规范 / 论文原文）、B（权威二手整理）、C（工程推演与未核实项，不作事实）分级。调研先于改动完成。

**版本谱系二次核实**（不臆造）：官方规范站与官方 2026-07-28 发布博客确认五个定稿版本：`2024-11-05`、`2025-03-26`、`2025-06-18`、`2025-11-25`、`2026-07-28`。关键事实：`2026-07-28` 把协议核心改为**无状态**，移除 `initialize` / `initialized` 握手、`Mcp-Session-Id`、GET 恢复流与 `ping`，改为每请求 `_meta` 携带版本 / 身份 / 能力；`server/discover` 规定服务端 **MUST** 实现，但**客户端调用是可选的**；`Mcp-Method` / `Mcp-Name` 头用于网关路由；Tasks 移入官方扩展。`Mcp-Session-Id` 在握手时代是「分配 MAY / 一旦分配后续请求 MUST 携带」的条件式强制，不能写成无条件 MUST。旧简报对版本谱系的描述与本轮核实一致，未发现臆造；本轮不把这条包装成改动。

## 2. 端侧可落地形态与「不适合」清单

| 路径 | 判定 |
|---|---|
| 本机 loopback Streamable HTTP（OkHttp）+ NSC 仅 localhost cleartext | **主路径**，Android 13 非 root 可行；需 Host / Origin 校验、随机 bearer、空闲回收 |
| PRoot guest 内 stdio + AF_UNIX 绑定目录 socket 桥 | 次路径、默认关闭；`PRoot -b` 绑定目录的 AF_UNIX 回环有公开工程先例，**不是物理不可达**；不可达的是直接继承子进程 stdin/stdout 与信号。OEM 后台策略 / Doze 是平台硬天花板 |
| 远端 OAuth AS（用户显式配置） | 默认关闭；token 入 Keystore；需真实 AS 联调证据 |
| Docker MCP Gateway | 不适合：依赖容器运行时，Android 不可得 |
| mcp-remote / 桌面 Node stdio server | 不适合：依赖主机 Node 进程 |
| 官方 MCP Registry 在线发现 | 不适合：preview 服务，不是 host runtime；改离线签名目录 |
| 桌面 Claude Desktop 配置运行时导入 | 只导入描述，stdio command 在 Android 无意义 |
| 默认无障碍式自动授权 / 默认 sampling / 默认 URL elicitation | 显式拒绝，需用户单独同意 |

「不适合」清单写进代码常量（`McpSchemaGuard.NOT_SUITABLE`、`McpCapabilityProbe.NOT_SUITABLE`），**不保留空壳接口**——空壳 schema 是 DECLARED 冒充 MEASURED 的温床。

## 3. 对旧结论「7.435 / 不宣称 9.0」的独立裁定

旧表是 **12 维加权** + 自加「无自动化证据封顶 7.0」+「六个安全关键维缺证据整盘封顶 6.0」，把传输健壮、授权完整、令牌安全、输出校验、资源订阅、发现懒加载、审计回放、互操作压在 6.0–7.0，另四维平均 8.50。重审结论：这些维度**把「真机 / 真实第三方服务器 / 审批 UI 测量」与「已有可复跑工程证据」混在同一维里**，与板块 6 的 7.62、板块 7 的 7.948 是同一类压分。既有实现扎实：33 个 MCP 相关生产文件、五版枚举、双时代协商、MRTR、`McpReapprovalGate`、RFC 8707 / 9728 / PKCE OAuth 栈、23 条 JVM 用例 + 108 条 guest 契约用例。**架构层面无需换架构**。

按 11 维加权（权重合计 100）重建：9 维可凭纯 JVM 举证件达 9.2–9.6；授权维受「无真实 AS 联调」的证据缺口封顶 8.4；传输维受「无真机 loopback / PRoot socket 实测」+ guest stdio 的平台硬天花板封顶 8.4。**「默认低使用频率」不构成压分理由**——低频率只影响懒启动策略，不影响正确性举证。

**主口径刻意更保守**：板块 6 / 7 的主口径是「剔除真机维后工程维归一化」（/94）。板块 8 有两个受限维，若照搬 /80 归一化会得 9.50，属于板块 7 已明确反对的「多剔低分维抬高分数」。本轮主口径直接报**含全部 11 维的严格加权 9.22**，不做任何归一化；`claim_9_pass` 沿用板块 6/7 的「工程维最低分 ≥ 8.5」短板线。辅口径按证据纪律封顶 **8.9**、`strict_claim_9_pass=false`。

**与板块 7 的关键差异**：板块 7 的 D9 是 OEM 碎片化平台硬天花板，补真机也不抬升，辅口径永久 false；板块 8 的 `platform_hard_ceiling` 只作用于 **PRoot guest stdio 次路径**，主路径 Streamable HTTP 在 Android 13 非 root 可达。补一次自建测试 AS + 一次真机 loopback 联调后，授权 8.6 / 传输 8.8，加权 9.28、`minDim 8.6 ≥ 8.5`，严格视图可正当转 true。这是**证据缺口，不是架构缺口**。

## 4. 与 `main` 源码的逐项对照（读源码核实，不沿用旧简报）

基线 `main` 提交 `20388460cb58`（板块 7 文档闭环）。既有：`mcp/` 包 16 个文件（`McpProtocolVersions` 五版、`McpMethodPolicy` modern 移除方法、`McpRoundTrip` MRTR、`McpReapprovalGate` 三态、`McpSurfaceContract` 17 项三态、`McpCapabilitySet` / `McpFeatureGate`、`McpIsolationPolicy`、`McpTaskLedger`、`McpResourceWatcher`、`McpSamplingGuard` / `McpElicitation`、`McpToolNamePolicy`、6 个 OAuth 文件），`tools/` 下 4 个 MCP 目录 / 策略文件，`ui/settings/MCPIntegrationsScreen.kt` 1,196 行，`ui/chat/SessionMcpsSheet.kt` 419 行，guest `utils/protocol.py` 双栈协商与 `mcp-protocol.yml` 契约 CI。前序复核已修三处版本枚举漏 2025-03-26、modern 仍放行 ping、`-32022` 写死 MODERN 重试，并补齐 MRTR、标准头、通知驱动重审批策略层。

**核实出的五个真实断点**（不是旧简报转述）：

1. **第四次「零关联字段」**。`mcp-surface` / `mcp-method` / `mcp-roundtrip` / `mcp-reapproval` / `mcp-feature-gate` 五行全部无 `trace_id / span_id / session_id / chain_seq / event_hash`，也无 `evidence_class` / `runtime_class` 正交拆分。板块 5 `sandbox_exec` 重叠 2/28，板块 6 `web_fetch` 0，板块 7 `device-action` 0，板块 8 **仍是 0**。`EXCEPTIONS.md` N11 也承认「mcp-method / mcp-roundtrip / mcp-reapproval 行未进 AuditChain」。
2. **主循环零接线**。板块 1–7 的证据行都接进 `ChatViewModel`，MCP 一行都没有——配置页有、策略层有、运行期可观测性没有。
3. **无握手状态机 / 无量化 schema 报告**。`McpCapabilitySet` 只回答「这个方法能不能发」，没有 `CLOSED → … → READY` 生命周期、非法迁移报告、并发证明；`McpToolCatalog` 只有名称检查与 180 字描述上限，没有 ≥10,000 例畸形 schema 属性测试、注入语料 mutation 对照、分页 cursor 终止证明。
4. **无 `tools/call` 在途账本**。`McpTaskLedger` 管的是异步 task 的 TTL / 轮询 / 终态，不是单条 RPC 的 sent / acked / cancelled / UNKNOWN；断流无 SENT→UNKNOWN、迟到回包无报告、`isError=true` 与「新 rpcId 才能重试」两条 MCP 专属规则没有落点。
5. **默认关闭态不可举证、评分不可机算**。`McpSurfaceContract` 的 17 项 gap 是 DECLARED 字符串，无 `EvidenceClass × RuntimeClass`、无 `null + NO_DEVICE`；「后期可直接启用」没有「enabled=false 时零网络 / 零子进程 / 零 token 读取」的可复跑证明；旧 7.435 只是文档表，短板与封顶规则不在代码里。

**核实为不构成断点**：五版枚举齐、modern 已移除方法表正确、`captureScreenshot` 类问题不适用本板块，旧简报对版本谱系的描述与本轮核实一致，未为凑改动而改。

## 5. 本轮取舍

| 调研建议 | 本轮动作 |
|---|---|
| 双时代握手状态机 + 100 例非法迁移 + 8 线程单 READY + 版本回退矩阵 | **已落地**：`McpSessionStateMachine`（modern 下 `INITIALIZE` / `INITIALIZED` 判非法，避免把可选 `server/discover` 写成 MUST；复用 `McpMethodPolicy.chooseVersion`） |
| ≥10,000 畸形 schema 属性测试 + 注入 redaction + cursor 终止 | **已落地**：`McpSchemaGuard`（11 类畸形、11 条注入标记、双率防恒真、always-allow mutation 变红、重复 cursor 终止 + 无 visited-set 对照） |
| `tools/call` 四态在途 + UNKNOWN 禁重放 + 断连对账 | **已落地**：`McpInflightLedger`（复用板块 7 `DeviceOutcomePolicy.SideEffect`；`isError` 是已送达结果、重试必须新 rpcId、双率互补） |
| **第四次**零关联字段补链 + 1,000 行反查 | **已落地**：`McpAuditBridge` **复用**板块 6 `BrowserAuditBridge` 链块与 1,000 行双向唯一反查、板块 5 `RuntimeEvidenceLedger` 枚举、`hasValue()` null 键按缺失、`attach()` 给旧格式行补链且不产生重复键；显式 `wide 28 → chain 6`、`mcp` 重叠 0 → 6 |
| 三态探针 + `null + NO_DEVICE` + 默认关闭零副作用 + 「不适合」清单 | **已落地**：`McpCapabilityProbe`（22 项事实 = 5 版本 + 7 不适合 + 10 NO_DEVICE，五类不变量，1 万 tick gate 举证 + enabled 对照 + no-gate mutation） |
| 11 维评分可机算、与板块 5/6/7 同口径 | **已落地**：`McpScorecard`（权重 100 / 工程 9 维、`9.22 / 8.9 / 9.28 / 2.95` 可复算、复用 `RuntimeScorecard` 常量、双口径 + `platform_hard_ceiling` 作用域说明） |
| 主循环接线 | **已落地**：`ChatViewModel` 在板块 7 五行之后输出六行，既有行未改 |
| 真实 AS 联调 / 真机 loopback / PRoot guest socket / Doze 重连 / 第三方服务器互通率 / 审批 UI | **维持例外**：证据缺口与平台硬天花板，辅口径 8.9 封顶；逐条见 `EXCEPTIONS.md` Y 段 + 沿用 N 段 N1–N14 |
| Docker Gateway / mcp-remote / Registry 在线发现 / 桌面配置运行时 | **明确不做**，写进「不适合」清单，不保留空壳 schema |

## 6. 证据边界

- `McpSessionStateMachine.line()` 标注 `jvm-transition-table-not-live-server-handshake`；`McpSchemaGuard.line()` 标注 `jvm-schema-model-not-live-tools-list-response`；`McpInflightLedger.line()` 标注 `jvm-ledger-no-live-streamable-http-session`；`McpCapabilityProbe.line()` 标注 `declared-static-matrix-jvm-gate-model-no-device-measurement`；`McpAuditBridge.line()` 标注 `...-jvm-only`。所有新证据行都不冒充 DEVICE / MEASURED。
- 主口径 **9.22** 是含全部 11 维的严格加权工程证据分，**不是真机实测**；严格 `minDim = 8.4`、工程维最低 9.2、辅口径 **8.9**。补真实 AS + 真机证据的理论上限 **9.28** 是情景复算，不是本轮实得。
- 未核实项：Kotlin SDK 的 Android target 实机构建、PRoot Ubuntu guest 内 Node / Python server 在 API 33 各 OEM 的存活率、2026-07-28 `server/discover` 生态覆盖率、Play / 企业 SSO 条款原文页，均标「未核实」，不进承重证据。
- 安全内容只从「防御加固 / 授权测试 / 自有系统」口径陈述；OAuth 与工具调用必须用户显式授权、写明用途且可撤销。默认关闭、可随时撤销。
- 本文件不引用仓库内 DELIVERY / evals / EXCEPTIONS 的自评分作为事实。

## 来源（摘要，完整分级清单见工作区报告）

[1] MCP specification 版本历史与 2026-07-28 Key Changes / 官方发布博客（A，本轮联网二次核实）
[2] MCP 2025-06-18 / 2025-11-25 Key Changes（A）
[3] MCP authorization 章节、RFC 9728 / RFC 8707 / RFC 8414 / RFC 7591、OAuth 2.1 draft（A）
[4] modelcontextprotocol GitHub 组织、TypeScript / Python SDK、MCP Inspector、官方 Registry（A/B）
[5] Android Network Security Config / Keystore / Cleartext / Doze 官方文档（A）
[6] OWASP / GHSA：tool poisoning、rug pull、token passthrough、confused deputy（A/B，未臆造编号）
[7] 板块 4 wide event 28 字段契约、板块 5 `RuntimeEvidenceLedger` / `RuntimeScorecard`、板块 6 `BrowserAuditBridge` / `BrowserScorecard`、板块 7 `DeviceOutcomePolicy` / `DeviceGestureLedger` / `DeviceScorecard`（仓库内一手实现）
