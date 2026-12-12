# 定时任务

软件用精确闹钟在指定时间拉起一次 Agent 会话，支持一次性、每天、工作日、自定义日与间隔重复，任务持久化并在重启后重新排程。

## 能做什么

- **精确闹钟**：Android 12（API 31）以上先查 `canScheduleExactAlarms()`，再 `setExactAndAllowWhileIdle`；无权限时降级 `setAndAllowWhileIdle`，抛 `SecurityException` 再降一次。PendingIntent 用稳定 requestCode 与 `FLAG_IMMUTABLE`，避免重复注册与多次触发。
- **重启与恢复**：`AlarmReceiver` 与 Manifest 接了 `BOOT_COMPLETED`、`MY_PACKAGE_REPLACED`、精确闹钟权限状态变化三条广播；广播里用 `goAsync()` + 8s 超时，只做 handoff，不做耗时网络请求。
- **重复模型**：一次性、每天、工作日、自定义日、相对时间、固定间隔、完成链七类，含起止日期与最多触发次数；`nextTriggerMs()` 用 8 天有界游走计算下一次。
- **幂等**：`claimOneShotFire` / `claimRunNow` / `pendingRunKey` / `SessionHold` 四层防护；错过的多次 occurrence 合并成一次再触发，避免开机瞬间连发多个 Agent 会话打爆配额。
- **契约与审计**：`ScheduledTaskSurfaceContract` 记录 25 项能力（17 已具备 / 2 部分 / 6 缺失）、47 条门禁；所有定时相关 NDJSON 均标 `security_boundary:false`，不落任务标签、prompt、preview 或 sessionId 原文。

## 决策与举证层（board16-2）

`scheduled/contract/` 下另有一组纯 JVM 对象，只做判定与可复跑举证，**不改既有 guard、不改 AlarmReceiver / Manifest / ScheduledTask / ScheduledRun、不安装进生产路径**：

| 对象 | 作用 |
|---|---|
| `ScheduledRunOutcomePolicy` | 6 类失败原因分类，永久类直接 dead-letter、瞬时类走 shipped 30s→60s→120s 退避、连续 5 次暂停；40 例故障注入实测 51 次重试、3 次暂停、永久类 0 次重试 |
| `MisfireLedger` | 把重排帧转成延迟、被合并次数与 late 判定，给出兼容旧 JSON 的 8 字段运行记录；10 万次模糊帧无负计数 |
| `ScheduledZonePolicy` | 用 `java.util.TimeZone` + `Calendar` 处理 DST gap / overlap，6 时区 × 365 天共 2190 次 09:00 解析本地时刻恒等；未知时区回落设备本地 |
| `RRuleLiteExpander` | RFC 5545 子集的纯函数展开器（BYDAY / BYMONTHDAY / BYSETPOS / COUNT / UNTIL 等），解析失败返回值而不是抛异常 |
| `ScheduleSloProbe` | 6 计数器 + 256 桶直方图的按时率、成功率、重复率与 p95 延迟聚合，taskId 只出 8 位哈希 |
| `ScheduledContractCalibration` | 并列记录 4 处契约描述漂移，不改写 `board16-1` 契约 |
| `ScheduledAuditBridge` | 给新证据行补 6 个链关联字段（委托板块 15 的桥，不新建链），1,000 行双向唯一反查 |
| `ScheduledCapabilityProbe` | 24 项三态事实、默认关闭零副作用举证 |
| `ScheduledScorecard` | 11 维可机算评分，一行输出严格加权、归一化对照、能力达成率与封顶原因 |

主循环每次请求输出上述对象的审计行；这些行不含任务标签、用户文本、prompt 或语言检测载荷。

## 当前边界

以下能力尚未落到生产路径，详见 `EXCEPTIONS.md` GG 段：失败分类与重试的安装、misfire 账本接 store、显式 `tzid` 字段与 RRULE 接 `nextTriggerMs()`、SLO 接日志 sink、`CompletionPolicy`、`DurableHandoffSpec`、`AlarmStormGuard`、运行历史 UI，以及 API 34/33/31/28 与国产 ROM 真机矩阵、Doze 延迟分布、跨时区与 DST 回放。

`ScheduledScorecard` 的严格全维加权 **8.57**、有设备基线推演 9.24（未实测）、归一化对照 9.31，均不作为 9.0+ 达标依据：D7 / D8 共 14 权重在无设备条件下只能取 4.0，D9 遥测还需真实落点。本板块是第四个连全证据上限都不足 9.0 的板块，不宣称达标。
