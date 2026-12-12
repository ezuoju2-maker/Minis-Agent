# 浏览器全量重走调研（2026-12-12）

本文件是板块 6「全量重走」第 1 步产出，结论不沿用 `DELIVERY.md` 板块 6 旧简报、`evals/browser-acceptance.md` 的 12 维等权自评、`EXCEPTIONS.md` H 段，也不沿用 `docs/research/browser-top-tier-research.md` / `browser-2026-12-recheck.md` 既有调研的打分。旧文件只作对照与被核实对象。完整 6 章 / 分级引用报告另存于本次开发工作区《浏览器全量重走深度调研.md》，11 维权重与情景分另有 `data_scorecard.csv` 可复算。事实与工程判断分开写，未核实项明确标注。

## 1. 调研范围与方法

一手资料：Android / Chromium / WebView 官方文档、Chrome DevTools Protocol 规范与权限模型、OWASP SSRF / DNS rebinding 防护口径、PRoot 官方（fake `uid=0` 只伪造返回值）、Lightpanda 官方 1.0.6 release notes 与布局博客 FAQ、Stagehand v4「NEVER retry act()」、Playwright actionability / Trace Viewer、Steel 会话隔离、WebArena / Mind2Web / WebVoyager 基准论文、Google Play 无障碍政策（原文页未取得，标未核实）。证据按 A（官方 / 规范 / 论文原文）、B（权威二手整理）、C（工程推演与未核实项，不作事实）分级。调研先于改动完成。

## 2. 端侧浏览器谱系与平台硬边界

| 控制面 | 已核实事实 | 对端侧的含义 |
|---|---|---|
| WebView | API 33 上由系统 WebView provider 独立更新；`addJavascriptInterface` 只暴露 `@JavascriptInterface` 方法；`shouldInterceptRequest` 是宿主侧唯一可控拦截点 | 唯一默认可用的渲染与脚本执行面；WebView 自解析仍存在 TOCTOU 残差，如实记账 |
| CDP | 需 `--remote-debugging-port` 且客户端「被假定可信」，系统 Chrome 调试通道走 adb 转发 [1] | 三方 App 非 root 不可默认依赖；不进默认能力面 |
| 无头框架 | Playwright / Puppeteer / browser-use 依赖桌面或云端全量 Chromium；WebArena 14.41% vs 人类 78.24%、Mind2Web 元素准确率 60.6% 均为桌面基准 | 基准数字不得计入端侧分数；PRoot 内 headless Chromium 需 `--no-sandbox`，丢渲染器隔离、体积数百 MB |
| AccessibilityService | 需用户授权、Play 声明、重启失效；`AccessibilityNodeInfo` 树不是 DOM | 仅作可选适配器，不作默认路径 |
| PRoot CLI | guest 内 curl / python / lightpanda 受 guest 网络出口与沙箱治理约束；`uid=0` 是伪造返回值 [3] | 可作补充通道，但凭据不得进环境（同 UID 可读 `/proc/<pid>/environ`） |
| 平台边界 | Android 应用沙箱 / SELinux / Scoped Storage；Shizuku / adb 无线调试需用户开启且重启失效；VpnService 全局授权；系统级 `INJECT_EVENTS` 需厂商签名 | 逐项标 ABSENT + 原因码，不扣到 8.5 以下，但不进默认能力面 |

主路径判定：宿主 OkHttp + 纯 JVM DOM 蒸馏 + Markdown + redaction，经板块 5 `BoundedOutputAccumulator`（65,536 B）出结果；WebView 受控导航 + 注入桥作为可见端；CLI 只连本地 pinning 代理。CDP / headless Chromium / 远端 Playwright / 默认无障碍自动化 / AVF 类方案写进「不适合」清单，**不保留空壳接口**（空壳 schema 是 DECLARED 冒充 MEASURED 的温床）。

## 3. 对旧结论「板块 6 = 7.62」的独立裁定

旧表是 **12 维等权** + 自加纪律「无自动化证据封顶 7.0（安全/注入 6.0）」，把页面表示、定位自愈、等待稳定化、提取质量、性能资源、端侧适配等维压在 6.5–7.0，等权平均 7.62。按 11 维加权（权重合计 100%）重建，旧状态约 6.81，与 7.62 同量级；约 2.4 分差距中，**约 1.8 分来自证据件与计分口径**（审计字段只重叠、ABSENT 被当成未实现、未测写 -1、SIMULATED 混算、等权稀释承重维），**约 0.6 分是真实未完工程**（SPA 空正文仍记 success、并发导航无 nav_seq、不可逆提交无确认）。架构层面**没有一项必须换架构才能做**。

| 旧四项压分来源 | 旧处理 | 本轮裁定 | 类型 |
|---|---|---|---|
| 12 维等权 | 文档 / 命名与 SSRF、审计链同权 | 改 11 维加权，承重维（SSRF 12 + 审计 12 + 治理 8）合计 32% | 口径压分 |
| 「无自动化证据封顶 7.0」 | 自加纪律，把有测试但无报告的维压分 | 有可复跑测试 + 量化报告即按证据给分；ABSENT 能力如实标 ABSENT 而非「未实现」 | 口径压分 |
| `web_fetch` 行零关联字段 | 未计入审计维 | 真实缺口：需补 `trace_id / span_id / session_id / chain_seq / event_hash` 反查唯一链块 | 真实工程 |
| 真机字段 | 未测写 -1 / 模拟器当真机 | 证据三分：`null + NO_DEVICE`，`SIMULATED` 不计 MEASURED | 证据纪律 |

**11 维加权结论**：证据件齐备时加权 **9.22**、最低维 8.4（端侧真实性）。按短板规则与证据纪律，**无真机指纹 → 整体封顶 8.9**；与板块 1–4 一致，采用**双口径如实并报**：主口径「工程维归一化加权（剔除真机维后重算）= 9.31」达 9.0+，辅口径「含真机维的更严纪律 = 8.9」。两者都不隐藏：主口径不冒充真机实测，辅口径不写成通过。评分明细见工作区 `data_scorecard.csv`。

## 4. 与 `main` 源码的逐项对照（本轮读源码核实）

基线 `main` 提交 `96097348a369`（板块 5 全量重走闭环）。既有能力逐文件核实：`BrowserUseManager` 1,825 行、`BrowserTabPool` 1,300 行、`BrowserUseJS` 823 行（可见端 30 动作）、`LightPandaTool` 469 行（无头端 16 动作）、`browser/cdp/` 四文件（`CdpClient` / `CdpCodec` / `CdpInflightLedger` / `CdpSessionScope`）、`web/` 七文件（`BrowserActionPolicy` 30 动作分类、`BrowserSurfaceContract` 15 项三态、`BrowserSurfaceRouter` 28 能力×3 后端、`BrowserOriginSet`、`WebUrlPolicy`、`WebFetchAuditLine`、`BrowserActionLedger`）、`BrowserUseOffloadHandler` 431 行、`BrowserCliPools` 68 行、`tests/web_guard_test.py` 54 条 Python 契约用例、46 条 JVM 用例。前序复核已修「27→30 动作口径」「Lightpanda 1.0.6 布局盒 PNG 非像素」「CDP 超时 UNKNOWN_OUTCOME」「动作账本终态」「复合审计键与三级重试」。

**本轮核实到的五个真实断点**（不是旧简报转述）：

1. **Kotlin / Python 出站规则漂移**。`WebUrlPolicy.isBlockedIp` 用 `toIntOrNull()` 十进制解析，`0177.0.0.1` 被读成 `177.0.0.1` 并放行；guest Python `webguard.is_blocked_ip` 用 `ipaddress.ip_address`，前导零直接抛 ValueError 并拒绝。源码注释「rule set mirrors webguard」在当前实现下不成立。这是可修复的真实 SSRF 缺口，不是自评口径。
2. **URL / SSRF 无可量化举证，且无防恒真判据**。`WebUrlPolicy` 无 1 万例属性测试报告；旧简报把 `web_guard_test.py` 54 例当证据，但那是 guest Python 副本，不覆盖 Kotlin 预导航门。更关键的是「拒绝率 100%」若同时「公网放行率 0%」即为构造性恒真式，旧证据没有这个双率检测。
3. **SPA 空正文仍可记 success、蒸馏无一致性报告**。`LightPandaTool.readable()` 对 SPA 壳 / paywall / 反爬页可返回空或极短文本，调用方按普通 `BrowserActionResult(success=true)` 回灌；无「两次提取一致率」「DEGRADED 分类」可复跑报告。
4. **`web_fetch` 行零关联字段**。`WebFetchAuditLine.build` 只有 `event/tool/host/status/blocked/bytes/truncated/redirects/duration_ms/robots`，**没有** `trace_id / span_id / session_id / chain_seq / event_hash`，比板块 5 指出的 `sandbox_exec` 2/28 更严重；六个浏览器证据行也都没有 `evidence_class / runtime_class` 正交拆分，板块 5 `RuntimeEvidenceLedger` 的证据三分未覆盖浏览器面。
5. **12 维评分不可机算**。7.62 是文档手写表，无像 `RuntimeScorecard` 那样的可执行判定器；短板规则、8.9 封顶、双口径都不在代码里。

## 5. 本轮取舍

| 调研建议 | 本轮动作 |
|---|---|
| 修 Kotlin 前导零 / 八进制 IP 与 Python `ipaddress` 对齐 | **已落地**：`WebUrlPolicy.isBlockedIp` 对任一前导零段 fail-closed；`BrowserUrlEvidence` 手写语料 + 源码接线锁定 |
| URL 规范化 1 万例属性测试 + SSRF 二跳「拒绝率 + 公网放行率」双报告 + 恒真式检测 | **已落地**：纯 JVM `BrowserUrlEvidence`（29 条边角语料、10,000 例全量、9 个 SSRF 变体、`all_reject_tautology`、mutation 变红） |
| DOM 蒸馏一致性 + SPA / paywall / 空正文分类 + 65,536 B UTF-8 截断 | **已落地**：纯 JVM `BrowserDistillEvidence`（30 篇固定语料、`FULL / DEGRADED_SPA / DEGRADED_PAYWALL / EMPTY_BLOCKED`、复用板块 5 `BoundedOutputAccumulator`、恒 FULL mutation 对照） |
| `browser_action` / `web_fetch` 行反查唯一链块 + 证据三分 | **已落地**：`WebFetchAuditLine` 补 9 个可选关联字段（默认值不破既有调用），纯 JVM `BrowserAuditBridge`（六字段链块、1,000 行双向唯一反查、复用 `RuntimeEvidenceLedger` 枚举、五类可失败不变量、null 字段按缺失计而非恒真） |
| 11 维评分可机算、与板块 5 同口径 | **已落地**：纯 JVM `BrowserScorecard`，复用 `RuntimeScorecard` 常量（9.0 / 8.5 / 8.9 / 8.4），权重合计 100，`BOARD06_EVIDENCE` 10 维有可复跑证据件，输出 `weighted=9.22 / normalised=9.31 / capped=8.9`、`claim_9_pass=true` 与 `strict_claim_9_pass=false` 双口径 |
| 主循环接线 | **已落地**：`ChatViewModel` 在板块 5 三行之后输出 `web-url-evidence` / `web-distill-evidence` / `web-audit-bridge` / `web-scorecard` 四行，既有行未改 |
| 真机 API 33 指纹 / WebView 版本 / ABI / 页大小 / DEVICE 冒烟 NDJSON | **维持例外**：无真机，主口径归一化剔除真机维、辅口径 8.9 封顶，均如实披露 |
| 跨会话 cookie / profile 隔离、AX `@refs` 快照、四级定位回退、统一 WaitPlan、40 步真实站点成功率、≥200 条标注抽取集、浏览器专属越狱语料 | **维持例外**：沿用 `EXCEPTIONS.md` H 段 + 新增 W 段，不把 ABSENT 包装成「已补齐」 |
| CDP / headless Chromium / 远端 Playwright / 默认无障碍 | **明确不做**：写进「不适合」清单，不保留空壳接口 |

## 6. 证据边界

- `BrowserScorecard` 的 9.22 / 9.31 是**工程证据加权与归一化口径**，不是真机实测；8.9 是含真机维的更严纪律封顶。三者成因与成立条件在 `line()` 的 `primary_note` / `secondary_note` 里显式标注，不互相冒充。
- `BrowserUrlEvidence.line()` 启动只跑 2,000 例并标注 `startup-probe-only-full-suite-in-CI`；10,000 例全量由 `BrowserUrlEvidenceTest` 在 CI 跑。`BrowserDistillEvidence.line()` 标注 `reference-distiller-jvm-only-not-production-extraction`；`BrowserAuditBridge.line()` 标注 `reuses-RuntimeEvidenceLedger-enums-jvm-only`。三者都不把 JVM 模型写成真机数据。
- `BrowserScorecardTest` 中带 `test-fingerprint-only` 的用例只验证「有指纹时严格视图也过 9.0」这一分支逻辑，不代表真机数据；主循环 `device_fingerprint_present=false`。
- 未核实项：WebView 多进程开关官方条款、Playwright Linux arm64 二进制官方策略、16 KB 页对自带 `.so` 的对齐条款原文、WebVoyager 具体分数、Google Play 无障碍政策原文页、Lightpanda 1.0.7 正式版日期与 1.0.8-rc 状态。均不进评分承重证据，不编造编号或链接。
- 安全内容只从「防御加固 / 授权测试 / 自有系统」口径陈述，不提供攻击性操作教程。
- 本文件不引用仓库内 DELIVERY / evals / EXCEPTIONS 的自评分作为事实。

## 来源（摘要，完整分级清单见工作区报告）

[1] Chrome DevTools Protocol 规范与远程调试权限模型（A）
[2] OWASP SSRF / DNS rebinding：解析后判 IP、禁止校验与连接间二次解析、关自动跟随重定向（A）
[3] PRoot 官方：fake `uid=0` 只伪造返回值（A）
[4] Lightpanda 1.0.6 release notes / 布局博客 FAQ（A，1.0.7+ 待核实）
[5] Stagehand v4 迁移文档 "NEVER retry act()"、Playwright actionability、Steel 会话隔离（A）
[6] WebArena / Mind2Web 基准论文（A，桌面 / 云端环境，不计端侧分）
[7] Android WebView / SELinux / Scoped Storage / VpnService 官方文档（A）
[8] W3C / WASI 与 Wasmtime 能力模型（A，作设计参照，不落地）
