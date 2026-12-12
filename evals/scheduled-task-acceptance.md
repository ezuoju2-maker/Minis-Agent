# 定时任务全量重走验收（板块 16 / board16-2）

本文件是用户 24 板块序列中板块 16 的首次全量重走验收正文。既有 `scheduled/contract/ScheduledTaskSurfaceContract.kt`（`board16-1`，25 项能力 = 17 PROVIDED / 2 PARTIAL / 6 ABSENT，47 门禁）、3 个 shipped guard / 契约对象与 253 个 scheduled 相关 `@Test`（contract 包 94 个）属「已做但从未按六步闭环」，本轮纳入现状盘点，不改写其版本字符串、不虚构「旧 8.xx 分」。

## 1. 结论摘要

**主口径（含全部 11 维严格加权、不归一化，与板块 8–15 同规则）= 8.57，`claim_9_pass=false`**；**辅口径 `capped_score=8.57`、`strict_claim_9_pass=false`**（8.9 证据封顶未触发，8.57 本身更低）。**全证据（无设备）上限即 8.57 < 9.0**，这是前 16 个板块中**第四个**连上限都不足 9.0 的板块（板块 13 为 8.85、14 为 8.775、15 为 8.36）。按用户「无法举证不算达标」的硬要求，本板块**不宣称 9.0+ 达标**，登记 `EXCEPTIONS.md` GG 段。

- **硬顶分布**：D7（显式 TZID / DST，现状 2.5 / 上限 4.0）与 D8（RRULE/TZID 文法，现状 0.0 / 上限 4.0）共 14 权重需设备与跨时区基线；D9（misfire 与运行遥测，现状 4.0 / 上限 8.5）10 权重需遥测落点。全维最低 4.0、工程维最低 8.5（D9）。
- **与板块 15 不同**：本板块硬顶**一半是缺模型**（TZID 与 RRULE 是数据模型级缺失，纯 JVM 可补）、**一半是缺举证**（OEM 投递、时区切换广播、Doze 延迟必须真机）。是四者中 P0–P1 落地后提升幅度最大的一个，但跨 9.0 同样依赖真机与跨时区回放。
- 有设备基线的推演上界 9.24（**未实测、不采信**）；归一化对照视图 9.31（/86）标 `renormalised_not_claimed=true`，不作达标依据。
- `platform_hard_ceiling=true`、`no_device_ceiling=true`；`MEASURED@DEVICE` 计数为 0。
- 辅口径契约达成率 18.0/25 = **0.720**，比主口径读数（85.7%）更低：6 个 ABSENT 行里有 4 行对应 6–10 权重的高权重维度，按行等权反而放大了缺口；主口径仍为准。

## 2. 十一维评分表（可复算）

权重合计 100，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**。机器可读版本见调研交付 `data_board16_score.csv`，仓库内精简版见 `docs/research/scheduled-task-2026-12-full-recheck.md`。

| 维度 | 权重 | 现状（仅声明） | 全证据上限（无设备） | 保守折算 | ceiling_type |
|---|---:|---:|---:|---:|---|
| D1 精确闹钟权限声明与前置检查 | 12 | 10.0 | 10.0 | 4.0 | HARD_FULL |
| D2 权限恢复与降级重挂 | 14 | 9.5 | 9.5 | 4.0 | SOFT |
| D3 重启/升级重排与持久化 | 10 | 9.0 | 9.5 | 3.0 | SOFT |
| D4 触发与重复模型覆盖 | 10 | 8.5 | 9.0 | 3.0 | SOFT |
| D5 幂等去重与重入防护 | 8 | 9.0 | 9.5 | 3.0 | SOFT |
| D6 失败分类与退避重试 | 10 | 8.0 | 9.0 | 3.0 | SOFT |
| D7 时区/DST/时钟变更语义 | 8 | 2.5 | 4.0 | 2.0 | **HARD_CEILING_NO_DEVICE** |
| D8 标准重复文法 RRULE/TZID | 6 | 0.0 | 4.0 | 2.0 | MIXED |
| D9 错过窗口与运行遥测 SLO | 10 | 4.0 | 8.5 | 2.0 | SOFT |
| D10 定时相关测试与可失败断言 | 8 | 9.0 | 9.5 | 3.0 | SOFT |
| D11 契约/审计行与文档一致性 | 4 | 8.0 | 9.0 | 3.5 | SOFT |
| 合计 | 100 | **7.44** | **8.57** | **3.04** | — |

本轮为全部 11 维补齐可复跑 JVM 举证件后，主口径即取全证据上限 8.57；仅声明 7.44 与保守折算 3.04 作为对照情景留在评分器与 CSV 中。

### 视图与 claim 判定

| 视图 | 数值 | 说明 |
|---|---:|---|
| 主口径 `weighted_all_11` | **8.57** | 11 维全有可复跑举证件 |
| 有设备基线推演 | 9.24 | D7→9.0、D8→8.5 的**上界推演，未实测、不采信** |
| 归一化对照视图 | 9.31 | /86 口径，`renormalised_not_claimed=true` |
| 能力达成率 | 0.720 | 18.0 / 25 |
| `capped_score` | 8.57 | CAP_NO_EVIDENCE=8.9 未触发 |

`claim_9_pass` 沿用板块 12–15 规则：加权 ≥ 9.0 且工程维最低 ≥ 8.5 且工程维证据齐，且设备基线视图是推演不作声明。本板块加权 8.57 不满足，两个 claim 均为 false；即使 `deviceBaseline=true` 的推演视图 9.24，也因证据纪律封顶 8.9、最短维 8.5 与 `EVIDENCE_FORM_CEILING_D7_D8_D9` 让 `strict_claim_9_pass` 保持 false。`ScheduledScorecard.line()` 一行输出全部视图、四条 note 与 `cap_reasons`。

## 3. 与主流同类顶尖实现的逐项对照

| 对照对象 | 顶尖做法 | 本轮位置 |
|---|---|---|
| Android `AlarmManager` / `SCHEDULE_EXACT_ALARM` | API 31+ 先查 `canScheduleExactAlarms()`，`setExactAndAllowWhileIdle`，缺权降 `setAndAllowWhileIdle`，`SecurityException` 二次降级 | **触发前全踩官方路径**：稳定 requestCode + `FLAG_IMMUTABLE`，BOOT / MY_PACKAGE_REPLACED / 精确闹钟权限状态广播三条恢复真接进 `AlarmReceiver` + Manifest；`goAsync()` + 8s timeout 防 ANR。未用 `Handler.postDelayed`、未声明 `USE_EXACT_ALARM`、未用 `setAlarmClock`（均合理） |
| Doze / App Standby / OEM | 官方语义下精确闹钟可被延迟；国产 ROM 自启动与省电白名单影响投递 | 骨架正确（inexact 降级 + 广播重放），但 Doze 延迟、OEM 白名单、撤销后已设闹钟是否真被删除**需真机**；撤销无广播是平台事实 |
| WorkManager / FGS / 通知渠道 | 官方「后台工作」选型：非精确定时用 WorkManager、长任务用 FGS、Android 14 FGS 类型与 `POST_NOTIFICATIONS` | 不引入 WorkManager 是对的（本板块是精确定时），但缺「非精确半边」的 durable handoff；FGS / 渠道 / POST 守卫归板块 17，本板块不越界 |
| 幂等与去重 | 稳定 requestCode、`FLAG_UPDATE_CURRENT`、runKey 唯一、进程重启后不重复拉起 | `claimOneShotFire` / `claimRunNow` / `pendingRunKey` / `SessionHold` 四层齐全；扣的是原子性依赖单进程与 store 写盘时序，跨进程崩溃窗口需故障注入 |
| 失败分类与退避 | 失败按可重试/永久分类、指数退避、dead-letter、连续失败暂停、成功清零阶梯 | 三个 Guard 已把 30s→60s→120s 封顶 1h、最多 3 次、连续 5 次暂停写成可测纯函数；但生产 `markFired(ok=false)` 只记 Boolean、不分类不重试。本轮 `ScheduledRunOutcomePolicy` 给出分类与决策，未安装 |
| 时区 / DST / RRULE | 任务钉显式 IANA TZID，本地 09:00 跨 DST 不变、UTC 位移；RFC 5545 子集处理 BYSETPOS / EXDATE / COUNT / UNTIL | `ScheduledTask` 0 处 zoneId / TZID / RRULE；board 17 已接四条时钟广播重挂，但显式时钟语义未建模。本轮 `ScheduledZonePolicy`（`java.util.TimeZone` + `Calendar`，无需 java.time desugaring）与 `RRuleLiteExpander`（子集纯函数、ParseError 是值不是异常）给出可复跑证据，未安装 |
| 错过窗口与 SLO | 记录 expectedAt / errorKind / retryCount / missedCount，滚动窗口算按时率与 p95 延迟 | `ScheduledRun` 只有 `(firedAt, sessionId, preview, ok)`，`Doze` 延迟会被记为按时。`nextTriggerMs()` 的 `floor = maxOf(now, …)` 把漏跑合并成一次是**正确行为**（否则开机连发 8 个 Agent session 打爆配额），缺的是「合并了几次没有留痕」。本轮 `MisfireLedger` + `ScheduleSloProbe` 给出 8 字段兼容形状与有界聚合，未接 store / log sink |
| 反面案例 | 长周期用 `Handler.postDelayed`、精确闹钟无权限崩、广播里做网络请求 ANR、重复注册 alarm、时区切换重复/漏跑、执行结论进安全边界 | 逐条判定见调研报告第六章：真正命中的只有「Doze 延迟记为按时」（D9）与「失败只记 Boolean」（D6）两类，另有契约描述漂移；其余已防住或属跨板块待验证 |

对照结论：**已具备**的是触发前的权限、API 选择、PendingIntent 身份、广播线程与重启重排；**真实缺口**集中在「响完之后」的失败分类、misfire 留痕、SLO 与显式时区/RRULE 模型；**不可在本端修复**的是 OEM 投递、Doze 延迟分布与跨时区实机行为。C 级竞品转述与厂商自报数字**不进评分基线**。

## 4. 调研清单逐条结论

| 项 | 本轮落地 | 未做 / 不虚报 |
|---|---|---|
| P0-1 失败分类与退避 | `ScheduledRunOutcomePolicy`：消费 shipped `onFailure()` / `backoffMs()` / `onSuccess()`，6 类 `RunErrorKind`、永久类直接 DEAD_LETTER、瞬时类走 shipped 阶梯、连续 5 次暂停；40 例离线故障注入（20 瞬时 / 10 永久 / 10 成功）实测 51 次重试、无一次超过 3、3 次暂停、永久类 0 次重试 | `installed_in_production=false`；`ScheduledAgentRunner` 回执与 receiver 的 `catch` 未接线；模型不可用 / 配额耗尽属板块 11 语义 |
| P0-2 misfire 账本 | `MisfireLedger`：把 reschedule frame 转成 shipped `coalesce()` 的 `Misfire`，给出 delayMs / missedCount / coalesced / late；8 字段 `StoredRun` 兼容旧 JSON；10 万次模糊帧无负计数、无溢出 | `installed_in_store=false`；`ScheduledRun` 仍是四字段，CUSTOM 扫描最多 8 天与现有 `nextTriggerMs` 同界 |
| P0-3 契约校准 | `ScheduledContractCalibration` 并列记录 4 处漂移：CLOCK_CHANGE_REARM 的「ACTION_TIME_SET 0 hits / TIMEZONE_CHANGED 只进 sandbox」（board 17 已接重挂）、`EXISTING_SCHEDULED_TESTS=145` 与实测 253、`ChatViewModel` 注释漏记 recurrence/reliability 两行、`SCHEDULE_PERSISTENCE_AND_CLOCK` residual 同类漂移；`contractSelfConsistent()` 与 `staleEvidenceGuard()` 可机算 | **不改** `board16-1` 版本字符串与 25 行契约（`ScheduledTaskSurfaceWiringTest` 钉住文案）；`staleEvidenceGuard()` 当前为 false，如实登记漂移 |
| P1-1 时区策略 | `ScheduledZonePolicy`：6 个代表时区 × 365 天共 2190 次 09:00 解析本地时刻恒等 100%，DST gap 抬到之后、overlap 取第一次、未知 zone 回落 DEVICE_LOCAL、ELAPSED 类固定毫秒推进；`audit()` 一行输出 | `installed_in_scheduler=false`；`ScheduledTask` 未加 `tzid`，`nextTriggerMs()` 未改；跨时区实机与 tzdata 版本基线未做 |
| P1-2 RRULE 子集 | `RRuleLiteExpander`：FREQ / INTERVAL / BYDAY / BYMONTHDAY / BYSETPOS / COUNT / UNTIL / TZID / HOUR / MINUTE 子集；解析失败返回 `ParseError` 值而非抛异常；12 条规则 × 12 个月向量无解析错误；`limit` 截断可断言 | `installed_in_scheduler=false`；未与 RFC 参考向量做 100×24 月全量比对、未做 EXDATE / 微基准；TZID 只作字符串记录 |
| P2-2 SLO 聚合 | `ScheduleSloProbe`：6 计数器 + 256 桶直方图，100 条事件（95 准时 / 3 延迟 / 2 重复）实测 `on_time_rate=0.95`、`duplicate_rate=0.02`、`p95=1000ms`；空窗口输出 0 不 NaN；1 万条事件内存有界；taskId 只出 8 位哈希 | `installed_in_log_sink=false`；未接板块 20；P2-3 `AlarmStormGuard` 与 P1-3 `ScheduledRunHistoryUi` 未做 |
| 第十二次「零关联字段」 | `ScheduledAuditBridge` **委托**板块 15→14→13→12→11→10→6，不造第十二个桥；8 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红 | 既有 scheduled 证据行尚未收口到唯一桥接入口；`wide 28 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘 |
| 三态探针与评分 | `ScheduledCapabilityProbe` 24 项、5 项 `null + NO_DEVICE`、1 万 tick 零网络/子进程/token 读取/闹钟 arm + enabled 对照；`ScheduledScorecard` 11 维可机算、三情景三视图 | 无真机指纹、无 MEASURED 字段、无 `dumpsys alarm` 与跨时区回放 |
| 未实现的改进项 | 全部列入「未做」边界 | `CompletionPolicy`（P1-4）、`DurableHandoffSpec`（P2-1）、`AlarmStormGuard`（P2-3）、`ScheduledRunHistoryUi`（P1-3）、`ScriptTable` 类精度升级、P3-1 真机矩阵、P3-2 跨时区 DST 回放、P3-3 契约版本升级——逐条登记 `EXCEPTIONS.md` GG 段 |

**共同边界**：决策层为纯 JVM 举证，不改 `AlarmReceiver` / Manifest / `ScheduledTask` / `ScheduledRun` / `nextTriggerMs()`，不引入 WorkManager 或 Android 依赖，不安装进 arm / fire / reschedule / completion 路径；所有 NDJSON 均 `security_boundary:false`，不落 task 标签、prompt、preview 或 sessionId 原文。

## 5. 质量确认

| 项 | 结果 |
|---|---|
| `audit-sources.py --strict` | `strict rules failing: none` |
| `check-cli-assets.py` | `ok (23 python module(s), 39 wrapper(s))` |
| `verify_i18n_coverage.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_security_toolchain.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_share_clipdata.py` | `RESULT PASS (report only, 0 drift(s))` |
| 括号词法扫描 | 18 个板块 16 新增 / 既有 Kotlin 文件未闭合括号 0 |
| 本地等价复算 | 回放 51/3/3/0/0、评分 8.57 / 7.44 / 3.04 / 9.24 / 9.31 / 0.72、SLO 0.95/0.02/1000、CSV 11 维贡献逐行复算一致（见 `DELIVERY.md` 板块 16 简报第 7 节） |
| 代码提交 `abf8de4ebd6f` 的 `build` | `48983916972` 全绿（代码提交 `62371abdeee6`，此前 4 轮修正已收口） |
| 文档提交 `build` | `48984963942` 全绿（文档提交 `a3fddbfa0026`） |

本地无 Android 工具链与 kotlinc，未在本地执行 Gradle；编译、全量单测（含 72 例新增）、guest 契约套件、源码门禁、16 KB ELF 校验与 API 33 模拟器冒烟由 Actions 覆盖，不以本地静态检查冒充构建通过。

## 6. 与相邻板块的边界

板块 15（语言）：本板块审计行紧跟其九行之后，顺序即审计顺序，不重排、不越界硬编码中文文案。板块 17（后台服务与通知）拥有 FGS / 通知渠道 / `POST_NOTIFICATIONS` 与四条时钟广播的重挂判定归口，本板块只消费重挂结果；`ScheduledTaskAlarmReceiver` 不 `startForeground`、不建渠道。板块 20 不新增日志 sink；板块 21 的配置常量不进本板块；板块 11 负责模型不可用与配额语义；板块 14 负责展示位。上述内容均未越界实现。

## 7. 未做、不虚报

`ScheduledRunOutcomePolicy` 生产安装、`MisfireLedger` 接 store、`ScheduledZonePolicy` 与 `RRuleLiteExpander` 接 `nextTriggerMs()`、`ScheduleSloProbe` 接日志 sink、`CompletionPolicy`、`DurableHandoffSpec`、`AlarmStormGuard`、`ScheduledRunHistoryUi`、API 34/33/31/28 与国产 ROM 真机矩阵、Doze 深睡延迟分布、撤销广播实测、force-stop 冷启动补跑、跨时区与 DST 回放、通知渠道联测——逐条见 `EXCEPTIONS.md` GG 段，均未宣称完成。
