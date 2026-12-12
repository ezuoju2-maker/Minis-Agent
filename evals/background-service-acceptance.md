# 后台服务与通知全量重走验收（板块 17 / board17-2）

本文件是用户 24 板块序列中板块 17 的首次全量重走验收正文。既有 `service/contract/ForegroundServiceSurfaceContract.kt`（`board17-1`，26 项能力 = 18 PROVIDED / 2 PARTIAL / 6 ABSENT，48 门禁）、4 个 shipped 对象与 290 个 service 包 `@Test`（service+notification 共 308 个）属「已做但从未按六步闭环」，本轮纳入现状盘点，不改写其版本字符串、不虚构「旧 8.xx 分」。

## 1. 结论摘要

**主口径（含全部 11 维严格加权、不归一化，与板块 8–16 同规则）= 8.95 原始分；`CAP_NO_EVIDENCE=8.9` 已触发，对外可声明分 = 8.90 < 9.0，`claim_9_pass=false`、`strict_claim_9_pass=false`。** 辅口径 `capped_score=8.90`、契约达成率 0.731。**全证据（无设备）原始上限 8.95，封顶后上限 8.90，仍不足 9.0**，这是前 17 个板块中**第五个**连上限都不足 9.0 的板块（板块 13 为 8.85、14 为 8.775、15 为 8.36、16 为 8.57）。按用户「无法举证不算达标」的硬要求，本板块**不宣称 9.0+ 达标**，登记 `EXCEPTIONS.md` HH 段。

- **硬顶分布**：D8（WorkManager/加急工作替代与 durable 执行体，现状 1.0 / 上限 4.0）6 权重为结构性「有模型、缺实现」；D9（FGS/通知运行时遥测与 SLO，现状 3.0 / 上限 8.0）6 权重无按时率/启动拒绝率分母。全维最低 4.0（D8 证据视图）、现状最低 1.0、工程维最低 8.0。
- **与 13–16 不同**：板块 17 是五个低分板块里「主体实现最完整、但被两块未建能力按权重拖住」的一个。FGS 与通知主体 D1–D7 共 78 权重源码级落地：3 个 FGS 类型声明、API 34 typed `startForeground`、API 31 启动拒绝捕获、API 35 `onTimeout(Int,Int)` 与 6 小时 dataSync 上限、`STOP_FOREGROUND_REMOVE`、通知渠道与 `POST_NOTIFICATIONS` 前置检查、`FLAG_IMMUTABLE` 直启 Activity、四条时钟/语言广播重挂判定，均有源码与 JVM 断言。**不是因为 FGS/通知做错而低分**。
- 有设备基线的推演上界 9.39（**未实测、不采信**）；归一化对照视图 9.27（/94）标 `renormalised_not_claimed=true`，不作达标依据。`MEASURED@DEVICE` 计数为 0。
- `platform_hard_ceiling=true`、`no_device_ceiling=true`；`DURABLE_EXECUTION_BODY_MISSING` 与 `EVIDENCE_FORM_CEILING_D8_D9` 进入 `cap_reasons`。

## 2. 十一维评分表（可复算）

权重合计 100，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**。机器可读版本见调研交付 `data_board17_score.csv`（13 列固定表头，DIM 行贡献值 = 权重 × 维分 / 100），仓库内精简版见 `docs/research/background-service-2026-12-full-recheck.md`。

| 维度 | 权重 | 现状（仅声明） | 全证据上限（无设备） | 保守折算 | 有设备推演 | ceiling_type |
|---|---:|---:|---:|---:|---:|---|
| D1 FGS 类型/权限与类型化启动 | 12 | 10.0 | 10.0 | 8.0 | 10.0 | HARD_FULL |
| D2 后台启动限制与豁免判定 | 14 | 9.5 | 9.5 | 4.0 | 9.5 | SOFT |
| D3 拒绝/超时/死亡降级恢复 | 12 | 9.0 | 9.5 | 3.0 | 9.5 | SOFT |
| D4 渠道/权限/卫生/锁屏隐私 | 12 | 8.5 | 9.0 | 3.5 | 9.5 | SOFT |
| D5 PendingIntent 安全与回栈 | 8 | 9.5 | 9.5 | 3.0 | 9.5 | HARD_FULL |
| D6 停服/通知残留/wakelock | 10 | 9.0 | 9.5 | 3.0 | 9.5 | SOFT |
| D7 时钟广播重挂判定归口 | 10 | 8.5 | 9.0 | 4.0 | 9.5 | SOFT |
| D8 WorkManager/加急/durable 执行体 | 6 | 1.0 | 4.0 | 1.0 | 8.5 | **HARD_NO_MODEL** |
| D9 FGS/通知遥测与 SLO | 6 | 3.0 | 8.0 | 1.5 | 8.5 | SOFT |
| D10 服务与通知测试覆盖 | 6 | 8.0 | 8.5 | 3.0 | 9.0 | SOFT |
| D11 契约/审计行/文档一致性 | 4 | 6.5 | 9.0 | 2.5 | 9.0 | SOFT |
| 合计 | 100 | **8.12** | **8.95** | **3.67** | **9.39** | — |

本轮为全部 11 维补齐可复跑 JVM 举证件后，主口径即取全证据原始分 8.95；8.12 与 3.67 作为对照情景留在评分器与 CSV 中。

### 视图与 claim 判定

| 视图 | 数值 | 说明 |
|---|---:|---|
| 主口径 `weighted_all_11` | **8.95** | 11 维全有可复跑举证件，非可声明分 |
| **证据纪律封顶后可声明分** | **8.90** | `MEASURED@DEVICE=0`，`CAP_NO_EVIDENCE=8.9` 已触发 |
| 有设备基线推演 | 9.39 | D4/D6/D7→9.5、D8/D9→8.5、D10/D11→9.0 的**上界推演，未实测、不采信** |
| 归一化对照视图 | 9.27 | /94 口径，`renormalised_not_claimed=true` |
| 能力达成率 | 0.731 | 19.0 / 26 |
| 仅声明加权 | 8.12 | 只有契约与 shipped 对象 |
| 保守折算 | 3.67 | 骨架下界 |

`claim_9_pass` 沿用板块 12–16 规则：加权 ≥ 9.0 且工程维最低 ≥ 8.5 且工程维证据齐，且设备基线视图是推演不作声明。本板块加权 8.95 不满足，两个 claim 均为 false；即使 `deviceBaseline=true` 的推演视图 9.39，也因证据纪律封顶 8.9、最短维 8.5 与 `EVIDENCE_FORM_CEILING_D8_D9` 让 `strict_claim_9_pass` 保持 false。`ServiceScorecard.line()` 一行输出全部视图、四条 note 与 `cap_reasons`。

**归一化视图口径说明**：调研正文写「剔除 D8 后 871/94 = 9.26」为截断写法；评分器按 `%.3f` 输出 9.266、四舍五入展示为 9.27。两者均为诊断视图、均不作达标依据，以评分器输出为准。

## 3. 与主流同类顶尖实现的逐项对照

| 对照对象 | 顶尖做法 | 本轮位置 |
|---|---|---|
| Android FGS 启动与类型（API 26→35） | API 31 后台启动限制与豁免、API 34 `foregroundServiceType` 与类型化 `startForeground`、API 35 dataSync 6 小时 `onTimeout`、5 秒内 `startForeground()` | **源码级落地**：3 个 FGS（Agent=specialUse 带 subtype、Backup/OAuthWait=dataSync）类型声明、typed 三分支与回落、API 31 拒绝捕获、API 35 `onTimeout(Int,Int)` 与未捕获异常兜底；`ForegroundServiceStartPolicy` 建模 14 类豁免与 31/34/35 边界，但 verdict 仅 ADVISORY、不是第二道门 |
| 通知渠道与 `POST_NOTIFICATIONS` | Android 8 渠道重要性不可代码降、Android 13 运行时权限与拒绝后降级、锁屏隐私 `VISIBILITY_PRIVATE` | 渠道前置检查、`areNotificationsEnabled()`、8 个 notifier 到位；扣的是无 block-state 监听、7/8 notifier 未设 `VISIBILITY_PRIVATE`、无渠道版本迁移表。本轮 `FgsNotificationSafetyPolicy` 给出 32 条真值表与 `POST_PRIVATE_ONLY` 占位策略，`NotificationChannelRegistry` 给出 12 项注册表与不可降级判定，均未安装 |
| PendingIntent 与点击回栈 | `FLAG_IMMUTABLE`、稳定 requestCode、直接 `getActivity` 无 trampoline | 全量直启 Activity + `FLAG_IMMUTABLE`，D5 可满分举证；真机点击回栈与任务栈重建未做 |
| 停服与通知残留 | `stopForeground(STOP_FOREGROUND_REMOVE)`、`stopSelfResult`、wakelock 带 deadline | 源码级齐备；通知残留与 wakelock 泄漏只能真机证伪 |
| 四条时钟/语言广播 | `TIME_SET`/`DATE_CHANGED`/`TIMEZONE_CHANGED`/`LOCALE_CHANGED` 重挂 RTC 闹钟、提前 return 防伪通知 | **归口在本板块**：Manifest + `AlarmReceiver` + `SystemBroadcastRecoveryGuard` 三处闭环，板块 16 的 `clock_change_rearm_gap` 源码级关闭；扣的是 `onReceive()` 无 `goAsync()`、重排成败无计数。本轮 `ClockRearmLedger` 给出 20 条分类与 8s 预算建议，未接 receiver |
| WorkManager / 加急工作 / durable 执行体 | 官方推荐持久后台工作用 WorkManager，短任务 `setExpedited`，长任务 foreground Worker；不把 FGS 当定时器 | **本板块最大缺口**：`androidx.work`/Expedited/`setForeground` 在 `app/src/main` 零命中，8s handoff 之后无 durable 恢复。所谓「FGS + OneTimeWorkRequest 承载 handoff 后状态」是板块 16 `DurableHandoffSpec` 的接口设想，本轮核为**未实现**，不写成已实现。本轮 `HandoffExecutionPlan` 只给纯 JVM 的 owner 选择策略，明确 `workmanager_dependency=false` |
| Doze / OEM / Play specialUse | 真机验证国产 ROM 自启动白名单、Doze 下网络挂起、Play 对 specialUse subtype 的审核 | **需设备/平台侧**：无设备指纹、无 `MEASURED@DEVICE`、无 Play 审核结论，不进评分基线 |
| 反面案例 | 后台直接 `startService`、5 秒未调 `startForeground` 被杀、渠道未建静默失败、通知落下 prompt/token、可变 PendingIntent、FGS 当定时器、广播里做网络请求 ANR、执行结论进安全边界 | 逐条对账见调研报告第二/八章：真正命中的是「无 durable 执行体」（D8）与「无 SLO 分母」（D9），另有契约常量漂移；其余已防住或属跨板块待验证。全部新证据行 `security_boundary:false`，不落通知内容、任务标签、prompt 或 sessionId |

对照结论：**已具备**的是 FGS/通知主体 78 权重；**真实缺口**是两块未建能力（durable 执行体、SLO 观测）与举证/契约漂移；**不可在本端修复**的是 OEM 放行行为、Doze 延迟分布与 Play 审核结论。C 级竞品转述与厂商自报数字**不进评分基线**。

## 4. 调研清单逐条结论

| 项 | 本轮落地 | 未做 / 不虚报 |
|---|---|---|
| P0-1 测试清单 | `ServiceTestInventory`：离线清单（5 项）、`verify()` 返回 MATCH/DRIFT/UNVERIFIABLE，实测 `verify(342,308)=DRIFT(34)`、`verify(308,308)=MATCH`、清单不完整返回 UNVERIFIABLE；三档口径 290/308/337 全在，`manifestTotal()=308` | **取记录而非重写**：调研建议把 `EXISTING_SERVICE_TESTS` 改为 `expectedServiceTests()` 并改 WiringTest 断言，但 `ForegroundServiceSurfaceWiringTest` 钉住 342 字面量，按板块 9–16 一贯惯例不改 `board17-1` 契约（与调研建议的取舍如实登记）；`shipped_contract_rewritten=false`、`installed_in_build=false` |
| P0-2 通知安全降级 | `FgsNotificationSafetyPolicy`：BLOCKED→SKIP、DEGRADED+用户内容→`POST_PRIVATE_ONLY`、READY+FGS→ongoing、未知渠道→`unknown-channel`；8 notifier × 4 风险态 = 32 条真值表全覆盖、0 条内容泄漏 | `installed_in_notifiers=false`；8 个 notifier 的 `areNotificationsEnabled()` 分支未接线，7/8 的 `VISIBILITY_PRIVATE` 未设 |
| P0-3 契约校准 | `ServiceContractCalibration` 并列记录 4 项漂移：`EXISTING_SERVICE_TESTS=342` 与实测 308（delta 34）、`NOTIFICATION_CAPABILITY_STATE` evidence 重复 342、docs 的「342 / 37 文件」口径失真、`FGS_LIFECYCLE_STOP` 漏记 durable 缺口；`contractSelfConsistent()` 可机算、`staleConstantGuard()` 当前为 false 如实登记 | 不改 `board17-1` 版本串与 26 行契约；docs 注释与 evidence 文案未改 |
| P1-1 启动决策账本 | `FgsStartDecisionLedger`：256 环形缓冲 + 60s 窗口聚合，拒绝/超时/平台拒绝/BLOCKED_BY_TYPE 分类；300 次记录保持 256、startId 去重、8 线程 × 1000 次并发无负数；12 事件参考窗口 deferRatio 0.833 | `installed_in_service=false`；`AgentForegroundService.startService()` 的 catch 分支未接 |
| P1-2 时钟重挂账本 | `ClockRearmLedger`：ON_TIME/SLOW/OVER_BUDGET/FAILED/DROPPED 五档，verdict 与执行结果分离；4 广播 × 5 耗时档 = 20 条真值表、1,000 次重挂无重复 alarmId、8s `goAsync()` 预算建议 | `installed_in_receiver=false`；`AlarmReceiver.onReceive()` 未加 `goAsync()`，OEM 投递延迟未知 |
| P1-3 渠道注册表 | `NotificationChannelRegistry`：12 条注册项 ID 唯一、8 notifier + 3 FGS + 1 诊断；`plan()` 产出 CREATE/KEEP/DELETE_OBSOLETE/CANNOT_DOWNGRADE_IMPORTANCE，重要性只能升高或跳设置页；`data_sync` 复用而非各建一条 | `installed_in_app=false`；Android 侧唯一创建口、渠道版本迁移、block-state 监听未做 |
| P2-1 执行体切换 | `HandoffExecutionPlan`：`ExecutionOwner{FGS,WORKER,NONE}` 与 CONTINUE_FGS/ENQUEUE_ONETIME/DEFER_TO_ALARM，短任务加急、长任务 foreground Worker、dataSync 预算低交板块 16 重排；1,000 次模糊组合无双执行体、无 FGS 当定时器 | `installed_in_runtime=false`、**未引入任何 WorkManager 依赖**；`AgentSyncWorker`、Gradle 依赖、FGS verdict 升级为执行 Owner 选择均未做 |
| 第十三次「零关联字段」 | `ServiceAuditBridge` **委托**板块 16→15→14→13→12→11→10→6，不造第十三个桥；9 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红 | 既有 service/notification 证据行尚未收口到唯一桥接入口；`wide 28 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘 |
| 三态探针与评分 | `ServiceCapabilityProbe` 24 项、5 项 `null + NO_DEVICE`、1 万 tick 零网络/子进程/token 读取/FGS 启动 + enabled 对照；`ServiceScorecard` 11 维可机算、全视图与 `cap_reasons` 一行输出 | 无真机指纹、无 MEASURED 字段、无 `dumpsys`/logcat 回放；未在本地实跑 Gradle |
| 未实现的改进项 | 全部列入「未做」边界 | `FgsTaskManagerStopPolicy`（P2-2）、P3-1 Pixel API 34/35/36 + 小米/OPPO/华为真机矩阵、P3-2 Play specialUse 材料、block-state 监听、FSI 路径、LOCKED_BOOT/NFC/Companion、具名 `MissingForegroundServiceTypeException` 捕获、Gradle 本地实跑——逐条登记 `EXCEPTIONS.md` HH 段 |

**共同边界**：决策层为纯 JVM 举证，不改 `AlarmReceiver` / Manifest / FGS 运行时 / 8 个 notifier / `ForegroundServiceSurfaceContract`，不引入 WorkManager 或 Android 依赖，不安装进生产路径；所有 NDJSON 均 `security_boundary:false`，不落通知内容、任务标签、prompt、preview 或 sessionId 原文。

## 5. 质量确认

| 项 | 结果 |
|---|---|
| `audit-sources.py --strict` | `strict rules failing: none` |
| `check-cli-assets.py` | `ok (23 python module(s), 39 wrapper(s))` |
| `verify_i18n_coverage.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_security_toolchain.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_share_clipdata.py` | `RESULT PASS (report only, 0 drift(s))` |
| 括号词法扫描 | 21 个板块 17 新增 / 既有 Kotlin 文件未闭合括号 0 |
| 本地等价复算 | CSV 11 维贡献逐行复算一致（8.95 / 8.12 / 3.67 / 9.39）；评分 8.95 原始、8.90 封顶、9.266 归一化、0.731 达成率；32 条通知真值表、20 条重挂真值表、12 事件启动窗口、1,000 次重挂/模糊回放与 1 万 tick 零副作用均与实现同语义（见 `DELIVERY.md` 板块 17 简报第 7 节） |
| 代码提交 `build` | `48991092474` 全绿（代码提交 `ae2eecc9c045` 的 `48989104171` 单测编译红、修正轮 1 `30d4d549ed22` 的 `48990002463` 单条断言红，均由修正轮 2 `9f13c24be8c9` 收口） |
| 文档提交 `build` | `48992472911` 全绿（文档提交 `275c35406f3f`） |

本地无 Android 工具链与 kotlinc，未在本地执行 Gradle；编译、全量单测（含 75 例新增）、guest 契约套件、源码门禁、16 KB ELF 校验与 API 33 模拟器冒烟由 Actions 覆盖，不以本地静态检查冒充构建通过。

## 6. 与相邻板块的边界

板块 16（定时任务）：四条时钟/语言广播的「是否豁免、是否重挂、是否提前 return」判定归本板块（Manifest + `AlarmReceiver` + `SystemBroadcastRecoveryGuard` 已真接），重排执行归 16，板块 16 只消费重挂结果；8s handoff 之后的执行体状态归本板块的 FGS +（未来）WorkManager，本轮只定策略不实现。板块 18（备份与迁移）复用渠道、不新建；板块 20（诊断与可观测性）不新增日志 sink；板块 21（配置）不进配置常量；板块 4 的 `security_boundary:false` 纪律沿用；板块 14 负责展示位；RunErrorKind 类多语言文案走板块 15 字符串表。上述内容均未越界实现。

## 7. 未做、不虚报

WorkManager 依赖与 `AgentSyncWorker`、durable 执行体生产安装、`goAsync()` 接线、渠道注册表 Android 侧创建口、通知安全策略接 8 个 notifier、启动决策账本接 service catch、`FgsTaskManagerStopPolicy`、block-state 监听、FSI 路径、LOCKED_BOOT/NFC/Companion、具名 MissingType 捕获、API 34/35/36 与国产 ROM 真机矩阵、Doze 下 FGS 网络挂起分布、dataSync 6 小时超时回调、`adb stop-app` 回放、Play specialUse 审核材料——逐条见 `EXCEPTIONS.md` HH 段，均未宣称完成。
