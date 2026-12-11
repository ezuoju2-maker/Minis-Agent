# MCP 生态 2025–2026：规范演进、双栈客户端与端侧安全边界

> 板块 8 调研报告。证据截至 2026-12-11。本轮结论分两类：**已核实**（本轮检索到官方规范/厂商文档原文）与**沿用仓库既有证据**（`McpSurfaceContract` / `docs/mcp.md` 已引用的第三方数据，未独立复核）。后者不写进代码断言。

## 摘要

MCP 版本号是「最后一次不兼容变更日期」，不是营销标签。截至本轮，最新定稿版本是 **2026-07-28**，它把协议核心改成**无状态**：移除 `initialize` / `notifications/initialized` 握手、`Mcp-Session-Id`、独立的 GET 流与 `Last-Event-ID` 恢复、`ping`、`logging/setLevel`、`resources/subscribe`，改为每个请求在 `_meta` 里自带版本与能力、必须实现的 `server/discover`、以及 MRTR 多轮往返。现网大量服务器仍停在 2025-11-25 及更早的有状态栈，所以客户端必须**双栈** [1][2][3][4]。

对 Android 端侧 Agent 最关键的三条：其一，版本号必须作为线格式选择器做枚举比较，不能按字符串排序；其二，工具注解、描述与输出都是**不可信输入**，协议层不会替客户端做信任判断；其三，服务器已不能再「推」请求给客户端，敏感交互改走 `input_required` 结果，客户端必须自己保留人在环与失败分类 [1][5][7]。

## 一、版本时间线与双栈判据

五个定稿版本（本轮经官方版本历史页核对）[2]：

| 版本 | 时代 | 关键变更 |
|---|---|---|
| 2024-11-05 | legacy | 首个稳定版，stdio + HTTP+SSE 双端点 |
| 2025-03-26 | legacy | Streamable HTTP 取代 HTTP+SSE、OAuth 2.1、工具注解首次出现 |
| 2025-06-18 | legacy | 移除 JSON-RPC batching、`structuredContent` / `outputSchema`、`MCP-Protocol-Version` 升 MUST、RFC 8707 |
| 2025-11-25 | legacy（上一稳定版） | OIDC Discovery、图标、增量 scope、URL 模式 elicitation、实验性 Tasks、CIMD 推荐 |
| 2026-07-28 | modern（当前） | 无状态核心，见下 |

2025-03-26 是**定稿版本**，但仓库改动前的 Kotlin `McpProtocolVersions`、guest `utils/protocol.py` 与 `daemon.py` 三处版本枚举都漏了它，导致 `isSupported("2025-03-26") == false`。这是本板块第一处可举证修复。`tools` 字段的跨版本可用性（注解自 2025-03-26、`title`/`outputSchema` 自 2025-06-18、`icons` 自 2025-11-25、`execution` 仅 2025-11-25）也可由各版 schema 直接比对 [5]。

下一版规范目标日期为 2027-03-30；文件上传下载仍属实验性扩展，无参考实现 [2]。凡涉及「未来版本」的说法，本轮一律不写成已发布事实。

## 二、2026-07-28 到底删了什么（已核实原文）

官方 Key Changes 的原文要点 [1]，并由 AWS 官方架构博客独立印证 [3]：

- 移除协议级会话与 `Mcp-Session-Id`；列表端点不再随连接变化；需要跨调用状态时用服务器签发的显式句柄作为普通工具参数传递。
- 移除 `initialize` / `notifications/initialized`；每个请求在 `_meta` 携带 `io.modelcontextprotocol/protocolVersion`、`clientCapabilities`，客户端 SHOULD 每请求带 `clientInfo`，服务端 SHOULD 在结果 `_meta` 带 `serverInfo`。
- 服务端 **MUST** 实现 `server/discover`，返回支持的版本、能力与身份；客户端可先用它做版本选择或作为 stdio 的兼容探测。
- 版本不匹配返回 `UnsupportedProtocolVersionError`，错误码 **-32022**，`data.supported` 列出服务端支持的版本；客户端应从 `supported` 中选一个共同版本重试，没有共同版本则向用户报错 [4]。
- `resources/subscribe` / `unsubscribe` 与独立 GET 流被单条长连接 `subscriptions/listen` 取代；请求级通知（progress、message）仍走该请求自己的响应流。
- 移除 `ping`、`logging/setLevel`、`notifications/roots/list_changed`；日志级别改为每请求 `_meta` 的 `io.modelcontextprotocol/logLevel`。
- 移除 SSE 流恢复与消息重投（`Last-Event-ID`、SSE event id）；**断流即丢失在途请求，客户端 MUST 用新请求 ID 重发**。
- 实验性 Tasks 移出核心，成为 `io.modelcontextprotocol/tasks` 扩展：阻塞式 `tasks/result` 改为 `tasks/get` 轮询 + `tasks/update`，**移除 `tasks/list`**，服务端可不经请求选择直接返回 task 句柄。
- 引入 **MRTR**：服务端返回 `resultType: "input_required"` 与 `inputRequests`，客户端带 `inputResponses` 重试原请求；所有结果带必填 `resultType`（`complete` / `input_required`），**省略该字段的旧服务端按 `complete` 处理**；`requestState` 为不透明令牌。
- 要求 Streamable HTTP POST 带标准头 `Mcp-Method`、`Mcp-Name`（`tools/call` / `resources/read` / `prompts/get` 的值取自 params），支持 `x-mcp-header` 镜像参数；头体不一致返 400 / -32020。非 ASCII 头值用 `=?base64?{value}?=` 编码。
- `server/discover` 与各类 `list` / `read` 结果要求 `ttlMs` 与 `cacheScope`，`tools/list` 应以确定顺序返回以抬高提示缓存命中率；`tools/call` 结果不带缓存字段。

AWS 的迁移提示同样重要：**2026-07-28 保留了面向旧客户端的向后兼容通道**，服务于 2025-era 客户端的会话基础设施不能立刻拆除 [3]。因此把「GET/DELETE 一律 405」写成硬编码断言并不准确；本板块的实现只对**自己发出的 modern 请求**加标准头，不去否定服务端的兼容通道。

## 三、双栈客户端的可执行判据

一个客户端若只有「发一次 initialize、缓存 protocolVersion」的路径，最多是 2025-11-25 级。要声称支持 2026-07-28，必须能逐条举证：

1. 五个定稿版本的枚举与 `isSupported`，版本号按枚举比较而非字符串排序。
2. `server/discover` 探测、任意错误回落 `initialize`、收到 -32022 后按 `data.supported` 选共同版本重发（本仓库 `protocol.negotiate` 已有探测与回落分支 [仓库源码]）。
3. per-request `_meta` 注入；modern 请求带 `MCP-Protocol-Version`、`Mcp-Method`，特定方法带 `Mcp-Name`；发送前做头体一致性自检。
4. **按时代的方法准入表**：modern 不得再发 `ping`、`logging/setLevel`、`roots/list`、`resources/subscribe`/`unsubscribe`、`tasks/list`、`tasks/result`。改动前 `McpCapabilitySet.allows("ping")` 在 modern 下仍返回 true，`utils/protocol.py` 的 `LIFECYCLE_METHODS` 也在 era 判断之前无条件放行 ping —— 这是本板块第二处可举证修复。
5. `resultType` 解析、MRTR 人在环、`requestState` 不落日志、新请求 ID 重发。改动前两侧均无 MRTR 处理 —— 第三处修复。
6. 断流后的 `unknown_outcome` 分类：绝不自动重发非幂等 `tools/call`。

## 四、授权：OAuth 2.1 与移动端路径

2025-11-25 授权规范把 MCP 服务器定位为 OAuth 2.1 资源服务器：RFC 9728 Protected Resource Metadata 做授权服务器发现、RFC 8414 / OIDC Discovery 做元数据、公共客户端强制 PKCE、强制 RFC 8707 Resource Indicators 防令牌被挪作他用、增量 scope 授权（避免首次登录申请过宽权限）[2][沿用仓库 `MCPOAuthDiscovery` 实现与 `docs/mcp.md`]。

2026-07-28 方向是 CIMD（用 HTTPS URL 作为 client_id，返回客户端元数据文档），并配套 RFC 9207 `iss` 校验、redirect_uri 精确匹配、state 单次短时效；DCR 在官方博文中被标注为 deprecated 方向 [沿用仓库既有引用，未独立复核]。Android 上可行路径按优先级：CIMD + App Links / Custom Tab；遗留 DCR + loopback（`http://127.0.0.1:port`，需 `application_type: native`）；URL-mode elicitation 作带外逃生舱；静态 Bearer/Key 标为非 OAuth 降级模式并只存 Keystore。

三条硬红线：客户端只向 RFC 9728 声明的 resource 发令牌；回调必须校验 `state` 与（服务端声明支持时的）`iss`；MCP 服务器 MUST NOT 把客户端令牌透传给上游 API [沿用仓库既有引用]。仓库已有 `McpPkce` / `MCPOAuthDiscovery` / `MCPOAuthController` 覆盖 resource 参数与 PKCE，本轮不重写授权栈，只把未覆盖的真机路径登记为 N 段例外。

## 五、安全：客户端是最后一道可执行闸门

官方 `tools` 页明确：**除非来自可信服务器，客户端 MUST 把工具注解视为不可信**；注解只是提示，`readOnlyHint` / `destructiveHint` 不是签名事实 [5]。安全最佳实践要求客户端 SHOULD 在敏感操作前确认、调用前展示入参、把结果交给模型前校验、设置超时并记录工具使用，且始终保留可拒绝的人在环 [7，社区整理自官方页]。

工具投毒三种形态（沿用仓库 `McpSurfaceContract` 已引用的披露）：描述里藏指令（tool poisoning）、恶意服务器改写可信工具用法（shadowing）、已批准服务器事后改定义（rug pull）。可强制的控制点是：完整定义哈希 pin + 变更重审批、按服务器命名空间消歧、描述指令式扫描、结构化输出校验与裁剪、结果标记为「外部不可信数据」、写/删/外发默认审批、追加式审计。`McpSurfaceContract` 已把其中六项如实标为 ABSENT；本板块新增的重审批闸门是**策略层补偿**，不把契约里的 ABSENT 改写成 PROVIDED，因为通知订阅与完整描述审批 UI 仍未接通。

`tools/list_changed` 的特殊风险：一个已批准服务器可以在批准后静默改定义，而 pin 只在下次 `definitions()` 被调用时才比较。正确做法是把通知变成 **fail-closed 状态**：stale 期间拒绝调用，强制重新 `tools/list`；哈希变化要求显式人工重批，哈希相同才清除 stale。

## 六、客户端生态与 SDK 现实

官方 SDK 有 Tier 分级，Kotlin 属于较低层级、不承诺与新修订同步 [沿用仓库既有引用，未独立复核]。因此合理架构是：**Kotlin 主进程只做薄协议层（传输 + 状态机 + 安全闸门），复杂服务器继续跑在 PRoot 内由 Tier 1 SDK 承载，主进程与之用 stdio JSON-RPC 对接**。本仓库正是这个形态，本轮所有新增内核均放在 Kotlin 侧的 `mcp/` 包并保持纯 JVM。

官方 Registry 是元注册中心，只托管 `server.json` 元数据而非代码；条目**不是安全背书**，仍需本地哈希 pin 与审批 [沿用仓库既有引用]。主流桌面客户端对远程 HTTP / OAuth / 静态头 / 审批模型的支持差异是厂商文档级事实，随版本变化快，本轮不把它写成可复用断言；仓库 `McpSurfaceContract` 记录的「457 包研究中 96% 安装命令未 pin 版本」等数字同理，只作动机，不作评分证据。

## 七、评测边界

**目前没有公开、可比、专门给「客户端 MCP 生态成熟度」打分的排行榜**。τ-bench 测模型的多轮工具交互与策略遵循，ToolBench 测模型用真实 API 完成任务，各类投毒基准测攻击成功率或框架防御，mcpbench 测模型写出符合规范的客户端/服务器代码；它们都不直接评一个具体 Android 客户端 [沿用仓库与子调研报告引用，具体分数未独立复核，故不引用任何单一数字]。

因此 `evals/mcp-ecosystem-acceptance.md` 使用自建 12 维加权标尺，并沿用板块 1–7 的纪律：**无自动化证据的维度封顶 7.0，安全关键维缺证据时整盘封顶 6.0，JVM 契约测试不写成真机成绩**。

## 八、反面清单（写进代码评审与测试）

1. 不自动重发非幂等 `tools/call`；断流按 `unknown_outcome` 处理，重发必须用新请求 ID。
2. 不把工具输出原文、进度通知、采样请求直接拼进模型上下文或系统提示。
3. 不信任服务器自报的 `readOnlyHint`；策略取本地规则与注解中更严者。
4. 不把令牌透传给下游；不把 `Mcp-Session-Id` 放进 URL、日志或跨用户复用。
5. 不忽略版本协商；不把协议版本写死、不静默接受服务端回提、不漏带 per-request `_meta` 与标准头。
6. 不静默接受工具定义变更（rug pull）；不在没有人工批准时执行 destructive / 外发类工具。
7. 不解析或执行 JSON-RPC batch 数组（2025-06-18 起移除）；不对未知 `resultType` / 未知方法「best effort 忽略」后继续。
8. 不在 form-mode elicitation 里收集密码、API key、令牌或支付凭据；URL 模式跳转前必须显示目标域名。
9. 不把 `requestState`、用户答案或完整工具描述写进审计行与遥测。
10. 不让 LLM 现场生成协议握手代码；协议层必须是确定性状态机加单测。
11. 不把 PRoot 当安全边界；沙盒内不持有长期令牌。
12. 不把「有代码」当成「有证据」；未跑的 CI 不写通过，未测的真机项写入例外。

## 九、可移植机制清单与本轮落点

| 机制 | 本轮落点 | 证据类型 |
|---|---|---|
| 五版枚举 + 2025-03-26 补齐 | `McpProtocolVersions` / `utils/protocol.py` / `daemon.py` | JVM 单测 + Python 契约测试 |
| 按时代的已移除方法拒绝 + -32022 版本选择 | `McpMethodPolicy`（新）/ `capability_allows` | 表驱动单测 + 契约测试 |
| MRTR `resultType` / 人在环 / `requestState` 不落日志 | `McpRoundTrip`（新）/ `parse_result_type` | JVM 单测 + 契约测试 |
| 标准头 `Mcp-Method` / `Mcp-Name` 与头体一致性 | `standard_headers` / `HTTPTransport._post` | Python 契约测试 |
| `tools/list_changed` 漂移重审批 | `McpReapprovalGate`（新）/ `McpToolRegistry` 接线 | JVM 单测 + 源码级接线锁定 |
| 结构化输出 `outputSchema` 校验、缓存 `ttlMs/cacheScope`、审批 UI、真实第三方服务器互通 | **未落地**，登记 N 段 | 无 |

## 十、12 维标尺

见 `evals/mcp-ecosystem-acceptance.md`：权重向「能否安全连上并正确执行」倾斜，维度 1–6 为安全关键维；每维明确「可自动化举证」与「需真机/真实服务器测量」的分界。逐维打分只引用仓库内可重跑的测试产物。

## 十一、证据边界

- **已核实（本轮检索）**：2026-07-28 Key Changes 原文 [1]、官方版本历史五版清单 [2]、AWS 官方博客对无状态改造与兼容通道的说明 [3]、版本控制页的 -32022 与 `server/discover` MUST [4]、工具字段跨版本 schema 对比与注解不可信 [5]、URL-mode elicitation 的 MUST NOT 索取凭据 [6]、官方安全最佳实践的客户端 SHOULD 条目（经社区整理）[7]。
- **沿用仓库既有证据、未独立复核**：DCR → CIMD 的官方博文措辞、SDK Tier 分级、Registry 发布日期、CVE-2026-76097、457 包研究数字、各类投毒基准分数、`docs/mcp.md` 的 board 08/12 记录。这些不进入代码断言与评分分子。
- **未测**：真实第三方 MCP 服务器互通率、App Link 回调回填、企业 SSO、Doze / 网络切换下的重连、PRoot 进程被杀后的账本对账、审批 UI 可用性。逐条见 `EXCEPTIONS.md` N 段。
- 本报告不引用任何单一排行榜数字；没有公开可比数字的地方明确写「无」。

## 来源清单

[1] Key Changes（2026-07-28 规范变更日志），Model Context Protocol 官方规范，https://modelcontextprotocol.io/specification/2026-07-28/changelog （本轮经检索取得原文）
[2] 模型上下文协议规范 · 可用版本与版本历史，MCP 官方规范中文站，https://modelcontextprotocol.info/zh-cn/specification
[3] MCP went stateless: Is your AWS MCP server deployment well-architected?，AWS Architecture Blog，2026-07-28，https://aws.amazon.com/blogs/architecture/mcp-went-stateless-is-your-aws-mcp-server-deployment-well-architected/
[4] 版本控制与兼容性（2026-07-28），MCP 官方规范，https://modelcontextprotocol.com.cn/specification/2026-07-28/basic/versioning
[5] MCP 工具详解：定义、结果、错误与跨版本差异（由各版 schema.json 生成），MCP 中文站，https://mcpcn.com/docs/concepts/tools
[6] Elicitation（2025-11-25），MCP 官方规范中文站，https://modelcontextprotocol.info/zh-cn/specification/2025-11-25/client/elicitation
[7] MCP 安全最佳实践：威胁、修复方案与检查清单（社区整理，转述官方 tools / security_best_practices 页），https://mcp.so/zh/blog/mcp-security-best-practices
[8] `docs/mcp.md`、`McpSurfaceContract.kt`、`McpToolNamePolicy.kt`（本仓库既有证据，board 08 / board 12）
[9] `utils/protocol.py`、`transport/http.py`（本仓库 guest 侧协议层，本轮逐行核实）
[10] `.github/workflows/mcp-protocol.yml`（本仓库协议契约 CI 门禁）
[11] Key Changes（2025-06-18），MCP 官方规范，https://modelcontextprotocol.io/specification/2025-06-18/changelog （沿用既有引用）
[12] 主要变更（2025-11-25），MCP 官方规范，https://modelcontextprotocol.io/specification/2025-11-25/changelog
[13] MCP Registry Preview 公告，2025-09-08，https://blog.modelcontextprotocol.io/posts/2025-09-08-mcp-registry-preview/ （沿用既有引用，未独立复核日期）
[14] SEP-2575 / SEP-2663 / SEP-2322（2026-07-28 相关 SEP，规范变更日志中列出）
