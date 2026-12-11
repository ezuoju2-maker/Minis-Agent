# 板块 6 · 浏览器复核调研（2026-12-11）

> 对 `docs/research/browser-top-tier-research.md` 既有结论的再核查。证据分两类：**本轮核实**（本轮检索到官方原文）与**沿用既有证据**（前一份报告 / 子调研引用，未独立复核）。后者不写进代码断言。逐文件核实、改动、用例与 CI 回填在主流程完成后写入 `DELIVERY.md` 板块 6。

## 摘要

既有三条结论中，**结论 1 需要实质修正**，结论 2、3 成立但要补边界：

- **Lightpanda 1.0.6 起 `Page.captureScreenshot` 可用**——但产出的是布局盒模型 PNG，**不是像素级渲染**。官方原话：截图「draw each element as a box at the position and size the layout computed」「never turns them into pixels」「Not a pixel-accurate browser rendering (no images, fonts or CSS colours)」；`PDF is always reader` [1][2][3]。因此正确口径是「有近似布局、无真实像素渲染」：结构核验可以留在无头端（标 PARTIAL / `BOX_LAYOUT`），视觉断言、遮挡/坐标命中、WebAuthn、系统剪贴板、打印保真 PDF 仍必须**分派前**硬路由到可见端。旧结论「`Page.captureScreenshot` 不可用」对应的是 1.0.5 及更早，或仓库内未标版本的第三方兼容表，已过时 [4]。
- **Stagehand v4 的「绝不重试 act」是官方逐字条款**，不是设计推导：官方迁移文档写明 "NEVER retry act(): a failed act() may already have clicked or submitted. Retry observe() instead, then pass its Action to act() once." [5]。本轮核实的这条原文纠正了子调研报告里「找不到逐字条款」的说法。v4 把状态与 CDP 分派搬进浏览器扩展，浏览器是唯一事实源 [6]。
- **CDP 无序 JSON-RPC 与断连歧义成立且被新规范加强**：MCP 2026-07-28 修订明确「断连不应被解释成客户端取消请求」，并移除 GET 恢复流与协议级会话；CDP 层本身没有任何事务、幂等键或回放机制 [7][8]。`UNKNOWN_OUTCOME`、在途账本、重连对账、跨步骤动作账本只能由客户端实现。

## 一、能力事实的版本口径（本轮核实）

| 事实 | 1.0.5 及更早 | 1.0.6（本仓库固定版本） | 依据 |
|---|---|---|---|
| `Page.captureScreenshot` | 不可用 | **可用**，`--png-mode layout` 画布局盒；`reader` 为一栏文本 | [1][2][3] |
| `getBoundingClientRect` / `DOM.getBoxModel` / `Page.getLayoutMetrics` | 无布局 | 返回更真实的盒模型值，仍非像素 | [1][2] |
| `Page.printToPDF` | 不可用 | **仍为 reader 文本版式**，无打印保真 | [2] |
| Emulation / viewport | 无渲染 | 部分：`Emulation.setTimezoneOverride` 需显式 flag；无像素视口 | [2] |
| `LP.getSemanticTree` / `LP.dump` / `LP.clickNode` | 有 | 有 | [9] |
| WebAuthn / 系统剪贴板 / 真实权限弹窗 | 无 | 1.0.6 的 `navigator.clipboard` 是**每会话缓冲区，不是系统剪贴板** | [2] |

**冲突处理**：GitHub `lightpanda-io/browser` 仓库内的 `compatibility.md` 仍把 `Page.captureScreenshot` / `Page.printToPDF` 列为 "No visual rendering / No CSS layout engine" 的 Not Supported [4]。该文件未标注适用版本，且与官方 1.0.6 发布说明直接冲突；本板块以**官方 1.0.6 release notes 与官方博客 FAQ** 为准，第三方兼容表标为「版本未标注、待核实」，不进代码断言。

**版本时间线**：1.0.6 发布于 **2026-11-27**（GitHub Releases 页面带签名）[2]；检索到 1.0.7-rc1 为 2026-12-02、1.0.8-rc1/rc2 为预发布 [2]。**1.0.7 正式版日期、1.0.8-rc 的最终状态、1.0.7 之后 Service Worker / IndexedDB / WebSocket 的逐项矩阵均标「待核实」**，路由按不支持保守处理。本仓库固定版本仍是 `1.0.6`，不因上游预发布而改 pin。

## 二、分派前判定规则（R1–R6）

1. **R1 视觉接地硬路由**：需要遮挡判断、像素比对、坐标命中、截图 SoM、OCR、视觉回归的任务，一律在分派前选可见端；布局盒 PNG 不得用于坐标点击。
2. **R2 结构核验留无头端**：只需确认「盒在哪、文字在哪个块」的任务，可用 `mode=layout` 的无头截图，证据行必须带 `fidelity=box_layout` 与 `visual_grounding=false`。
3. **R3 PDF / 打印 / 下载 / 文件上传 / WebAuthn / 系统剪贴板 / 真实权限弹窗**：无头端无对应能力，分派前硬路由；PDF 在 1.0.6 仍是 reader，不算打印保真。
4. **R4 登录态与可见性**：强制可见端；无可用后端时返回 `UNSUPPORTED` 并给原因，不静默选主后端。
5. **R5 版本索引**：能力事实必须带 `engineVersion` 与 `source`（`PROBED` / `VENDOR_DECLARED` / `INFERRED_FROM_VERSION`）。`VENDOR_DECLARED` 只表示「厂商声明、待探测」，不是派发许可；`probedAt == null` 的设备必须在运行期失败时降级，而不是把声明当保证。
6. **R6 运行期失败降级只适用于读操作**：`mode=layout` 截图失败是能力缺口，可降级到可见端，不得循环重试；任何写动作失败后都不自动换后端重放。

## 三、断连、在途与重试（本轮核实到的边界）

- **复合键**：CDP flat 模式下每个 `sessionId` 有独立 id 空间，`Target.attachToTarget(flatten=true)` 之后用 `sessionId` 路由；`Target.sendMessageToTarget` 已废弃 [10]。重连还会产生新 epoch 并复用旧 id。因此审计级的在途身份是 `(epoch, sessionId, id)`，单靠整数 id 会把两条不同命令合成一条。
- **`Target.closeTarget.success` 恒为 true** 只表示关闭请求被接受，不表示在途动作已终止 [10，沿用复核报告引用，未独立复核逐字原文]。不得据此解锁重发。
- **超时 ≠ 未执行**：`call()` 超时、发送被拒、WebSocket 断连都必须记为 `UNKNOWN_OUTCOME`；迟到回包记为 divergence，孤儿 id 由重连对账报告。
- **三级重试表**：`READ_ONLY` 在账本允许时可重发；`IDEMPOTENT` 需业务幂等键；`DESTRUCTIVE`（点击、提交、导航、付款）一律不重发，即使已 ack 也不重放。`idempotentHint` 一类注解只是不可强制的 hint。
- **MCP 2026-07-28**：断流即丢失在途请求，客户端 MUST 用**新请求 ID** 重发；「断连 ≠ 取消」[7][8]。这与本仓库板块 8 已落地的 MRTR / 标准头策略同向。

## 四、动作账本与反面清单

账本最小字段集：序号、动作、目标/参数摘要、决策、前后状态或指纹、结果码、是否副作用、是否可重放。既有 `BrowserActionLedger` 已覆盖 200 步环形、序号/字段/终态校验、`UNKNOWN` 副作用不可重放、gate 终态落地。本轮补的是 **CDP 层**的复合身份与分级许可，两层不互相替代。

不应做的事（逐条对应本仓库单测或源码级锁定）：

1. 不把「能返回 PNG」等同于「能做视觉接地」。
2. 不运行期失败后再降级写动作；不自动重放 act / 点击 / 提交 / 付款。
3. 不把超时当「没执行」，不把 `closeTarget.success` 当动作终止。
4. 不在 flat 模式下用整数 id 作为唯一在途身份；不在重连后复用旧 epoch。
5. 不把 `VENDOR_DECLARED` 当探测结果，不把第三方兼容表当版本事实。
6. 不静默接受「后端全死」以外的路由：无能力后端必须 `UNSUPPORTED` 带原因。
7. 不把工具输出/页面文本原文拼进模型上下文或系统提示。
8. 不把审计行写成可还原 sessionId / 业务幂等键的明文。
9. 不把未完成的上游预发布版本写进固定 pin。
10. 不把 JVM 契约测试写成真机视觉测量；盒模型截图在真机上的可用性仍需实测。

## 五、可自动化举证检查点（CP1–CP8）

| # | 检查点 | 落点 |
|---|---|---|
| CP1 | 后端全死返回 `UNSUPPORTED`，不静默派发 | `BrowserSurfaceRouterTest` |
| CP2 | 能力事实区分 `BOX_LAYOUT` / `PIXEL`，误标即失败 | `BrowserCapabilityFactsTest` |
| CP3 | `routeScreenshot` 按视觉需求分派，布局后端死则降级 | `BrowserCapabilityFactsTest` |
| CP4 | 断连后迟到回包落 divergence，孤儿 id 可检出 | `CdpInflightLedgerTest` |
| CP5 | 超时/发送被拒记 `UNKNOWN_OUTCOME` 而非丢弃 | `BrowserBoard06RecheckWiringTest` |
| CP6 | 账本序号跳跃 / 字段漂移 / 终态重复被回放检出 | `BrowserActionLedgerTest` |
| CP7 | `(epoch, sessionId, id)` 复合键不冲突且不泄漏 sessionId | **本轮新增** `CdpSessionScopeTest` |
| CP8 | 三级重试表 + `closeTarget.success` 不解锁 + unknown 一律拒绝 | **本轮新增** `CdpSessionScopeTest` |

## 六、证据边界

- **本轮核实的原文**：Lightpanda 官方布局博客 FAQ [1]、官方 1.0.6 release notes 与 Releases 时间线 [2]、官方 Browser tools 的 screenshot 说明 [3]、Stagehand v4 迁移文档逐字条款 [5]、v4 act 文档 [6]、MCP 2026-07-28 Key Changes（板块 8 已核实）[7]、AWS 官方无状态说明 [8]。
- **沿用既有证据、未独立复核**：CDP `Target` 域 flat session / `sendMessageToTarget` 废弃 / `closeTarget.success` 语义 [10]、Playwright actionability 与 Trace Viewer、Steel 会话隔离、Lightpanda LP 域与 glibc 约束、DroidRun / browser-use 基准数字、Stagehand v4 扩展架构的第三方逆向整理。
- **冲突或待核实**：仓库内 `compatibility.md` 与官方 1.0.6 发布说明冲突 [4]；1.0.7 正式版日期、1.0.8-rc 状态、1.0.7 后 Web API 逐项矩阵待核实；本 PRoot + Android 组合上的盒模型截图可用性、真机可见端截图/PDF 未测量。
- **没有做的事**：本轮未连接真实站点做 40 步成功率测量，未跑 ROM / Doze / 无障碍失效注入，未做标注抽取集与浏览器专属攻击语料；逐条见 `EXCEPTIONS.md` H 段。

## 来源清单

[1] What does Lightpanda see?（官方布局引擎博客，含 "Can Lightpanda take screenshots? Yes." FAQ），Lightpanda，https://lightpanda.io/blog/posts/what-does-lightpanda-see
[2] lightpanda-io/browser Releases（1.0.6 于 2026-11-27 发布；"Screenshots now use the layout engine"；"PDF is always reader"；1.0.7-rc1 2026-12-02），GitHub，https://github.com/lightpanda-io/browser/releases
[3] Browser tools（screenshot: "Not a pixel-accurate browser rendering (no images, fonts or CSS colours)"，`mode=reader|layout`），Lightpanda 官方文档，https://lightpanda.io/docs/reference/browser-tools
[4] Lightpanda CDP & Web API Compatibility（仓库内 `compatibility.md`，未标版本，把截图/PDF 列为 Not Supported），lightpanda-io/browser，https://github.com/lightpanda-io/browser
[5] Migrate Playwright to v4（"NEVER retry act(): a failed act() may already have clicked or submitted"），Stagehand 官方文档，https://docs.stagehand.dev/v4/migrations/playwright
[6] Act（v4 act 与重试示例），Stagehand 官方文档，https://docs.stagehand.dev/v4/basics/act
[7] Key Changes（2026-07-28，断流即用新请求 ID 重发），MCP 官方规范，https://modelcontextprotocol.io/specification/2026-07-28/changelog
[8] MCP went stateless（无状态与兼容通道），AWS Architecture Blog，2026-07-28，https://aws.amazon.com/blogs/architecture/mcp-went-stateless-is-your-aws-mcp-server-deployment-well-architected/
[9] CDP / LP domain（LP 私有域），Lightpanda 官方文档，https://lightpanda.io/docs/reference/cdp-lp-domain
[10] Chrome DevTools Protocol · Target 域（`attachToTarget` flatten、`closeTarget`、`sendMessageToTarget` deprecated），Chrome DevTools Protocol 官方，https://chromedevtools.github.io/devtools-protocol/tot/Target/
[11] Migrate to v4（v3→v4），Stagehand 官方文档，https://docs.stagehand.dev/v4/migrations/v3
[12] Actionability，Playwright 官方文档，https://playwright.dev/docs/actionability
[13] Trace Viewer，Playwright 官方文档，https://playwright.dev/docs/trace-viewer
[14] About Steel（每会话隔离 VM），Steel 官方文档，https://steel.dev/docs/get-started/about-steel
[15] Benchmarking AI-native headless browsers（WPT / 940 页抓取基准，数字仅作背景，不引用作本板块评分），Lightpanda，https://lightpanda.io/blog/posts/benchmarking-ai-native-headless-browsers
[16] `docs/research/browser-top-tier-research.md`、`evals/browser-acceptance.md`、`web/BrowserSurfaceRouter.kt`（本仓库既有证据，board 06 初版与第一次复核）
