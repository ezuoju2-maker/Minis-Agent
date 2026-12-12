# 定时任务全量重走调研（板块 16，2026-12-12）

板块 16 六步闭环第一步「深度调研」的仓库内精简版。完整十章报告与 A/B/C 分级引用清单见交付物 `定时任务全量重走深度调研.md`，机器可读评分见 `data_board16_score.csv`。结论只用于本板块，不沿用板块 1–15 的评分数值。

## 一、范围与结构判断

范围：精确闹钟的权限、触发、重启重排、幂等去重、失败分类与退避、错过窗口、时区/DST/RRULE 语义与运行遥测；边界止于定时决策与举证，不覆盖 FGS / 通知渠道 / `POST_NOTIFICATIONS` / 四条时钟广播的重挂判定归口（板块 17）、配置常量（板块 21）、模型不可用与配额语义（板块 11）、展示位（板块 14）与日志 sink（板块 20）。

**结构判断：不做大拆，做五个接缝补装 + 三处契约校准。** 触发前的每一步都踩在官方推荐路径上且都有 JVM 断言：API 31+ 先查 `canScheduleExactAlarms()` → `setExactAndAllowWhileIdle` → 缺权降 `setAndAllowWhileIdle` → `SecurityException` 二次降级；稳定 requestCode + `FLAG_IMMUTABLE`；BOOT / MY_PACKAGE_REPLACED / 精确闹钟权限状态广播三条恢复真接进 `AlarmReceiver` + Manifest；`goAsync()` + 8s timeout 防 ANR。真实缺口集中在「响完之后」：`ScheduledRun` 只有 `(firedAt, sessionId, preview, ok)`，无 expectedAt / errorKind / retryCount / missedCount——Doze 延迟会被记为按时、失败只记 Boolean 无分类无退避；`ScheduledTask` 0 处 zoneId / TZID / RRULE；三个 Guard 的退避、暂停与合并语义只是纯函数，未接进生产管线。

**契约实测属实（可复算）**：`Gap` 枚举 25 项 = `GAPS` 25 行、同名同序无重复，17 PROVIDED / 2 PARTIAL / 6 ABSENT，`requiredGates()` 恰 47 条，`POLICY_VERSION="board16-1"`，`ChatViewModel.kt:5070` 的「25-capability」注释成立。计数用「按 `GapFact(` 切段」复算（单行正则会误计成 24 行 / 16 PROVIDED，与板块 15 的计数教训同型）。另发现三处描述漂移：`CLOCK_CHANGE_REARM` 仍写「ACTION_TIME_SET 0 hits、TIMEZONE_CHANGED 只进 sandbox」（board 17 已用 `SystemBroadcastRecoveryGuard` 接上四条广播并重挂）、`EXISTING_SCHEDULED_TESTS=145` 与实测 253 个 `@Test`（contract 包 94）不符、`ChatViewModel` 注释漏记同段还发 recurrence / reliability 两行。

## 二、官方与标准对标

- **Android `AlarmManager` / `SCHEDULE_EXACT_ALARM`**（A/A-，developer.android.google.cn 文档镜像）：API 31+ 前置检查与 `setExactAndAllowWhileIdle`、缺权 inexact 降级、API 33/34 的权限与 Play 政策变化。本仓 `setAlarmClock` 与 `USE_EXACT_ALARM` 0 命中属合理选择；撤销无广播是平台事实，只能等冷启动/重授/手动重挂。
- **Doze / App Standby / OEM**（A-）：官方允许精确闹钟在低电耗下延迟，国产 ROM 自启动与省电白名单影响投递。骨架正确但延迟分布、白名单行为、撤销后已设闹钟是否真被删除需真机 `dumpsys alarm` 与设备指纹。
- **WorkManager / FGS / 通知渠道**（A-）：官方后台工作选型指南把「非精确定时」交给 WorkManager、长任务交给 FGS，Android 14 要求 FGS 类型权限、`POST_NOTIFICATIONS` 由 API 33 引入。本仓不引入 WorkManager 是对的，但缺 8s handoff 之后的 durable 执行体；该接口归板块 17，本板块只定签名与状态机。
- **幂等与错过窗口**（B/C）：稳定 requestCode、`FLAG_UPDATE_CURRENT`、runKey 唯一、进程重启后不重复拉起。`nextTriggerMs()` 的 `floor = maxOf(now, …)` 把错过的多次 occurrence 合并成一次是**期望行为**（否则开机连发 8 个 Agent session 打爆配额），`MISFIRE_COALESCE_LIMIT=1` 与之一致。缺口不是「合并策略错了」，而是「合并了几次没有留痕、用户看不到昨天那次没跑」。
- **时区 / DST / RFC 5545**（A/C）：任务钉显式 IANA TZID 时本地 09:00 跨 DST 不变而 UTC 位移；RRULE 子集支持 BYSETPOS / EXDATE / COUNT / UNTIL。本仓 scheduler 内 0 处 RRULE/TZID，board 17 的时钟广播重挂压缩了漂移窗口但没有显式时钟模型。
- **反面案例**：长周期用 `Handler.postDelayed`、精确闹钟无权限崩、广播里做网络请求 ANR、重复注册 alarm、时区切换重复/漏跑、执行结论进安全边界、通知渠道未建静默失败，逐条对账见完整报告第六章；真正命中的只有两类（Doze 延迟记为按时、失败只记 Boolean）。

## 三、评分与双口径

沿用板块 8–15 约定：11 维权重合计 100，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**；辅口径为 25 行契约达成率；证据纪律封顶复用板块 5 `RuntimeScorecard` 常量。下表「现状」是调研盘点时、本轮补齐证据前的口径；`evals/scheduled-task-acceptance.md` 第 2 节给闭环后口径，两者不冲突。

| 维度 | 权重 | 现状 | 全证据上限（无设备） | 保守折算 | ceiling_type |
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

仅声明 **7.44**；全证据（无设备）上限 **8.57**；保守折算 **3.04**；有设备基线的推演上界 **9.24**（未实测、不采信）；归一化对照（/86）9.31 标 `renormalised_not_claimed=true`。辅口径契约达成率 18.0/25 = 0.720。

**口径裁定**：用户要求「自评可达 9.0+」且「无法举证不算达标」。本板块连全证据上限都不足 9.0，是**继板块 13、14、15 之后第四个同类板块**，`claim_9_pass=false`、`strict_claim_9_pass=false`、`platform_hard_ceiling=true`、`no_device_ceiling=true`，登记例外；不采用归一化补救。与板块 15 的关键区别：本板块硬顶**一半是缺模型**（TZID 与 RRULE 纯 JVM 可补）、**一半是缺举证**（OEM 投递、时区切换广播、Doze 延迟必须真机），是四者中 P0–P1 落地后提升幅度最大的一个，但跨 9.0 仍依赖真机与跨时区回放。

## 四、落地清单与证据分级

P0（失败策略接线、misfire 账本、契约校准）/ P1（显式时区、RRULE 子集、run history UI、completion 超时）/ P2（durable handoff 规格、SLO 聚合、闹钟风暴护栏）/ P3（真机与跨时区回放）逐条实现与未做项见 `evals/scheduled-task-acceptance.md` 第 4 节。

引用分三级：A 为官方规范与标准原文（AlarmManager / 精确闹钟权限 / Doze / WorkManager / 通知渠道 / RFC 5545），只判定「什么才算做完」；A- 为官方行为权威转述（developer.android.google.cn 文档镜像，原站不可抓取），不单独支撑评分；B 为仓库内一手源码、manifest、资源与测试（唯一评分依据）；C 为行业实践、竞品与攻击案例转述，只解释动机。厂商自报百分比与博客 benchmark 未进评分基线。

**举证状态四分**：源码级确认可逐行复核；测试覆盖指 253 个既有 `@Test` 与 72 个新增用例的纯 JVM 状态机语义（本轮未在本地实跑 Gradle）；需设备验证包括 API 34/33/31/28 与国产 ROM 真机矩阵、Doze 深睡延迟分布、撤销广播、force-stop 冷启动补跑、跨时区与 DST 回放、通知渠道联测；未做/不虚报包括 `MEASURED@DEVICE` 为 0、无设备指纹、所有新对象均未安装进生产路径。

## 五、相邻板块接线关系

板块 15 的语言审计行在前，本板块审计行紧跟其后，顺序即审计顺序；板块 17 拥有 FGS / 渠道 / POST 守卫与四条时钟广播的重挂判定归口，本板块只消费重挂结果；板块 20 不新增日志 sink；板块 21 不进配置常量；板块 11 负责模型不可用与配额语义；板块 14 负责展示位。本板块不越界实现。
