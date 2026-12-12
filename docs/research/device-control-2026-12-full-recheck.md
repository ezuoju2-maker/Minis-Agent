# 设备控制全量重走调研（2026-12-12）

本文件是板块 7「全量重走」第 1 步产出。结论不沿用 `DELIVERY.md` 板块 7 旧简报、`evals/device-control-acceptance.md` 的 12 维等权 **7.948** 自评、`EXCEPTIONS.md` M 段，也不沿用 `docs/research/device-control-top-tier-research.md` / `device-control-benchmarks.csv` 既有调研的打分。旧文件只作对照与被核实对象。完整 5 章 / 分级引用报告《设备控制全量重走深度调研.md》与 `data_scorecard.csv` 另存于本次开发工作区。事实与工程判断分开写，未核实项明确标注。

## 1. 调研范围与方法

一手资料：Android / AOSP `AccessibilityService` / `AccessibilityNodeInfo` / `GestureDescription` API reference、Chrome DevTools Protocol 权限模型（对照板块 6）、Google Play 无障碍权限政策、AndroidWorld Accessibility Forwarder、DroidRun Portal、AutoDroid、MobileAgentBench (arXiv 2406.08184)、AndroidReality、UI-TARS / OS-Atlas / ShowUI / Ferret-UI / ScreenSpot / SeeClick / UGround / Aguvis 论文与仓库、UIAutomator2 / Appium / Maestro 官方文档、Shizuku 与 adb 无线调试说明、OWASP 与 CVE/GHSA。证据按 A（官方 / 规范 / 论文原文）、B（权威二手整理）、C（工程推演与未核实项，不作事实）分级。调研先于改动完成。

## 2. 端侧能力谱系与平台硬边界

| 控制面 | 已核实事实 | 对端侧的含义 |
|---|---|---|
| `AccessibilityService` 语义动作 | `performAction(ACTION_CLICK / LONG_CLICK / SET_TEXT / SCROLL_* / FOCUS / PASTE …)` 是「像人一样操控」的主路径；节点树带 `boundsInScreen` / `viewIdResourceName` / `contentDescription` | 唯一默认可用的结构化动作面 |
| `dispatchGesture` | API 24+，`GestureDescription` + `StrokeDescription` 支持 Path、长按、拖拽、多指、`willContinue` 续笔；`GestureResultCallback.onCompleted / onCancelled` 是唯一可靠终态 | 手势主路径；超时无回调必须记 `UNKNOWN_OUTCOME`，不得重试 |
| 全局动作 | API 33 上 `BACK / HOME / RECENTS / NOTIFICATIONS / QUICK_SETTINGS(17) / LOCK_SCREEN(28) / POWER_DIALOG(30) / ACCESSIBILITY_SHORTCUT(30)` 可用；**`GLOBAL_ACTION_TAKE_SCREENSHOT` 是 API 34+** | 截图在 33 上必须走 `takeScreenshot(int, Executor, cb)`（API 30+）。**核实：本仓 `MinisAccessibilityService.captureScreenshot` 已正确使用，未误用该常量** |
| 截图兜底 | MediaProjection 需用户每次授权；`FLAG_SECURE` 窗口不可截；`AccessibilityService.takeScreenshot` 返回 `ScreenshotResult`；VLM 坐标 grounding 在旋转 / density / 字体缩放 / 图标目标上误差系统存在 | 只作必要兜底，失败降级为「只凭树 + 人工接管」，不作主路径 |
| UIAutomator / Appium / Maestro | 依赖 adb 启动的 instrumentation 与 shell UID；普通已安装 App 拿不到 | 物理不可行 / 需电脑，不进默认链路 |
| `INJECT_EVENTS` / `sendevent` / `/dev/input` | 需厂商系统签名或 root / shell UID | 物理不可行 |
| Shizuku / adb 无线调试 | 需用户配对、重启失效、OEM 差异，adbd 回环正被平台收紧 | 仅实验开关，不默认 |
| 无障碍授权 | 需用户显式开启、Play 用途声明、重启失效；Android 13 侧载「受限设置」会静默屏蔽开关 | 三态探针 + 引导，不默认开启 |
| 语义树盲区 | Compose `semantics`、Flutter 语义树、WebView 内 accessibility tree、自定义 View / 游戏 / 画布 / 密码字段 | 树不是完整 DOM，必须显式建模而非静默成功 |
| OEM / 形态 | MIUI / EMUI / OneUI / ColorOS / OriginOS / Pixel 的保活差异；Doze / LMK / 折叠屏 / 分屏 / 字体缩放 / 高刷 | **平台硬天花板**：即使有真机也无法保证覆盖全部设备 |

主路径判定：宿主 `MinisAccessibilityService` 为唯一执行权威（PRoot 内进程拿不到 Binder 句柄），语义动作优先、坐标仅兜底；CDP / headless Chromium / 远端 VLM / 默认无障碍自动化 / UIAutomator- adb 写进「不适合」清单，**不保留空壳接口**。

## 3. 对旧结论「7.948 / 不宣称 9.0」的独立裁定

旧表是 **12 维加权** + 自加纪律「无自动化证据封顶 7.0」，把树覆盖、语义动作占比、文本输入、服务自愈、视觉兜底、兼容性能压在 6.5–7.0；另六维平均 8.98，加权 7.948。重审结论：**这六个维度把「真机测量」和「已有可复跑工程证据」混在同一维里**，与板块 6 的 7.62 是同一类压分。既有实现本身非常扎实（10 个纯 JVM 内核对象、4 个 accessibility 层文件、3 个 offload 策略、1,638 行 `AccessibilityOffloadHandler`、30+ 条测试），不是能力缺失。

按 11 维加权（权重合计 100，SSRF 类承重维同理把「节点/动作/可靠性/审计」合计 50%）重建：**10 维可凭工程举证达 9.1–9.4**，截图兜底 8.6 与 OEM×API33 静态 8.4 是平台硬天花板。

**关键差异（与板块 6 不同）**：板块 6 的 D8 是「缺真机指纹」的纯证据缺口，补一次 DEVICE 冒烟即可让严格视图过 9.0；板块 7 的 D9 是 **OEM 碎片化的平台硬天花板**（8.4 < 8.5 短板线），即使补真机也不会让严格视图过 9.0。因此板块 7 的辅口径**永久** `strict_claim_9_pass=false`，这一点必须在评分器与简报里写明，不能包装成「补真机即达标」。

主口径沿用板块 6 先例但**更保守**：调研建议剔除两个低分维（/86 = 9.31），本轮只剔除真机维 D9（/94 = **9.244**），避免多剔低分维造成人为抬高。

## 4. 与 `main` 源码的逐项对照（读源码核实，不沿用旧简报）

基线 `main` 提交 `4276d4a897d0`（板块 6 文档闭环）。代码经 `1c184d3e0205` → `b0ac7c6a1038` → `6e65124aefd7` 两轮修正后 build 全绿；以下文件清单以最终态为准。既有：`MinisAccessibilityService` 412 行、`NodeRegistry` / `ScreenTreeDiff` / `AccessibilityRecoveryManager`、`AccessibilityOffloadHandler` 1,638 行、`DeviceActionPolicy` 357 / `DeviceCapabilityContract` 209 / `DeviceIntentPolicy` 161、`devicecontrol/` 十个纯 JVM 对象（`NodeRef` / `TreeFingerprint` / `InteractiveIndex` / `A11yHealthMonitor` / `WaitPolicy` / `ObservationSanitizer` / `GoalVerifier` / `ActionJournal` / `UiActionRisk` / `ActionOutcome` / `DeviceControlRubric`）。前序复核已修 API 33 受限设置门槛、事件类型订阅、健康四态、稳定窗、脱敏、命中复核、账本与终态 DSL。

**核实出的五个真实断点**（不是旧简报转述）：

1. **第三次「零关联字段」**。`ActionJournal.line()` 与 `ActionOutcome.line()` 均无 `trace_id / span_id / session_id / chain_seq / event_hash`，`device-action` 行无法反查唯一链块；六个设备证据行也没有 `evidence_class / runtime_class` 正交拆分。板块 5 指出 `sandbox_exec` 只重叠 2/28，板块 6 指出 `web_fetch` 为 0，板块 7 仍是 0。
2. **UNKNOWN 禁重放只有「终态非 UNKNOWN」检查**。`ActionJournal.verifyTerminals()` 不管副作用类别；`dispatchSimpleGesture` / `dispatchPinch` 在 latch 超时后返回 false，但已 post 到主 looper 的手势可能仍在系统里执行——典型 `UNKNOWN_OUTCOME` 无任何在途账本、迟到回调或重连对账。
3. **无可量化 actionability / stale 报告**。`InteractiveIndex.sameNode()` 只比 `NodeRef.key()`（由归一化 label + 结构路径组成），`NodeRef` 没有 epoch；无 ≥10,000 节点前置检查属性测试、无 100 条重排 stale 检出率报告。
4. **能力探针未复用证据三分**。`DeviceCapabilityContract` 的 18 项 gap 是 DECLARED 字符串，无 `EvidenceClass × RuntimeClass`、无 `null + NO_DEVICE`、无「物理不可行 / 需用户授权」的原因码；`GLOBAL_ACTION_TAKE_SCREENSHOT` 在 API 33 不可用这一事实没有显式记录（但代码路径本身正确）。
5. **12 维评分不可双口径机算**。`DeviceControlRubric.score()` 只有单值；7.948 是文档表，短板规则、8.9 封顶、双口径都不在代码里。

**核实为不构成断点**：`GLOBAL_ACTION_TAKE_SCREENSHOT` 未在生产源码出现（handler 的 `ui screenshot` 与 `service` 走 `captureScreenshot` → `takeScreenshot` API 30+）。调研点名的这个反例本仓没有，如实记录，不为凑改动而改。

## 5. 本轮取舍

| 调研建议 | 本轮动作 |
|---|---|
| 10,000 节点 actionability 属性测试 + 100 条重排 stale 检出 + 旧实现漏检对照 | **已落地**：`DeviceActionEvidence`（双率防恒真、四格 stale/same 判定、`legacyKeyCollisions` 对照、always-allow mutation 变红） |
| UNKNOWN / DESTRUCTIVE 禁重放 + 手势在途四态账本 + 重连对账 | **已落地**：`DeviceOutcomePolicy` + `DeviceGestureLedger`（sent/acked/cancelled/UNKNOWN、disconnect、lateAck、reconcile、双率对照）；`MinisAccessibilityService` 两个手势派发点与 `onServiceConnected` / `onUnbind` / `onDestroy` 真实接线 |
| `device-action` 行反查唯一链块 + 证据三分 | **已落地**：`ActionJournal` 补 9 个可选关联字段、`replayAllowed()` / `verifyReplay()` / `exportBridged()`；`DeviceAuditBridge` **复用**板块 6 `BrowserAuditBridge` 链块与 1,000 行反查、`RuntimeEvidenceLedger` 枚举、`hasValue()` 把 null 键按缺失计、`attach()` 给旧格式裸行补链且不产生重复键 |
| 三态能力探针 + `null + NO_DEVICE` + API 33 矩阵 | **已落地**：`DeviceCapabilityProbe`（8 个可用全局动作、7 项「不适合」ABSENT 且 `defaultEnabled=false`、12 个 `NO_DEVICE` 空值、五类可失败不变量） |
| 11 维评分可机算、与板块 5/6 同口径 | **已落地**：`DeviceScorecard`（权重 100 / 工程 94、`9.193 / 9.244 / 8.9 / 3.11` 可复算、复用 `RuntimeScorecard` 常量、`claim_9_pass=true` 与 `strict_claim_9_pass=false` 双口径、平台硬天花板显式字段） |
| 主循环接线 | **已落地**：`ChatViewModel` 在板块 6 四行之后输出五行，既有行未改 |
| 真机 API 33 指纹 / OEM 保活 / FLAG_SECURE / WebView 语义树 / 折叠屏坐标 / 长任务 ANR | **维持例外**：D9 为平台硬天花板，辅口径永久 8.9 封顶 |
| UIAutomator2 / Appium / Shizuku / `INJECT_EVENTS` / 远端 VLM / 默认无障碍自动授权 | **明确不做**，写进「不适合」清单，不保留空壳 schema |

## 6. 证据边界

- `DeviceActionEvidence.line()` 启动只跑 2,000 例并标注 `startup-probe-only-full-suite-in-CI-jvm-model-not-device`；10,000 例全量由 `DeviceActionEvidenceTest` 在 CI 跑。参考蒸馏式的 JVM 属性测试**不是**真机节点树。
- `DeviceAuditBridge.line()` 标注 `reuses-BrowserAuditBridge-chain-and-RuntimeEvidenceLedger-enums`；`DeviceCapabilityProbe.line()` 标注 `declared-static-matrix-jvm-only-no-device-measurement`；`DeviceOutcomePolicy.line()` 标注 `jvm-ledger-no-device-dispatch`。所有新证据行都不冒充 DEVICE 测量。
- `DeviceScorecard` 的 **9.244** 是工程维归一化证据分，**9.193** 是含平台硬天花板的严格加权，**8.9** 是短板规则封顶；三者都不冒充真机实测。补真机指纹不会让严格视图过 9.0（OEM 碎片化），与板块 6 不同。
- 未核实项：Android 官方 reference 原文页、AOSP android13-release 源码页、Google Play 政策原文页、Shizuku 仓库页本轮不可获取可引用文本，API 级别以一手 reference 的权威转述多方交叉确认（动手时须用 API 33 `android.jar` 与真机自检二次核实）；Play 2026 年「AI 读屏代点」收紧条款、DroidRun 最新许可证与驱动矩阵、Compose / Flutter / WebView 语义映射细节均标「未核实」，不进承重证据。
- 安全内容只从「防御加固 / 授权测试 / 自有系统」口径陈述；无障碍自动化必须用户显式授权、写明用途且可撤销。
- 本文件不引用仓库内 DELIVERY / evals / EXCEPTIONS 的自评分作为事实。

## 来源（摘要，完整分级清单见工作区报告）

[1] Android `AccessibilityService` / `AccessibilityNodeInfo` / `GestureDescription` / `TakeScreenshotCallback` API reference（A）
[2] AOSP `AccessibilityServiceInfo` 与全局动作常量（A，原文页未取得，标未核实）
[3] MobileAgentBench arXiv:2406.08184、AutoDroid、DroidRun Portal、AndroidWorld Forwarder（A/B）
[4] AndroidReality 四类扰动失败信号、UI-TARS / OS-Atlas / ShowUI / Ferret-UI / ScreenSpot 论文（A）
[5] UIAutomator2 / Appium / Maestro 官方文档与 instrumentation 权限模型（A）
[6] Google Play 无障碍权限政策与 2017 清理事件（B，原文页未取得）
[7] OWASP / CVE / GHSA：无障碍点击劫持、overlay tapjacking、UI 文本 prompt injection（A/B）
[8] 板块 4 wide event 28 字段契约、板块 5 `RuntimeEvidenceLedger` / `RuntimeScorecard` / `RuntimeOutcomePolicy`、板块 6 `BrowserAuditBridge` / `BrowserScorecard`（仓库内一手实现）
