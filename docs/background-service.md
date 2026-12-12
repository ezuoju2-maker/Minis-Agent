# 后台服务与通知

软件用三个前台服务承载 Agent 会话、备份与 OAuth 等待，配合通知渠道向用户展示正在运行的任务与结果。

## 能做什么

- **前台服务**：Agent 会话用 `specialUse`（带 subtype），备份与 OAuth 等待用 `dataSync`；Android 14（API 34）起按类型调用 `startForeground`，Android 12（API 31）后台启动被拒时有捕获与降级，Android 15（API 35）`onTimeout(Int,Int)` 处理 dataSync 的 6 小时上限。停服用 `STOP_FOREGROUND_REMOVE` 移除通知，wakelock 带 deadline。
- **通知**：8 个 notifier 各自建渠道并检查 `POST_NOTIFICATIONS`；`PendingIntent` 全量 `FLAG_IMMUTABLE` 直启 Activity，不用 trampoline；FGS 通知 `ongoing`，点击回栈由显式 Intent 承担。
- **系统广播**：`TIME_SET` / `DATE_CHANGED` / `TIMEZONE_CHANGED` / `LOCALE_CHANGED` 四条广播接在 Manifest、`AlarmReceiver` 与 `SystemBroadcastRecoveryGuard`，触发闹钟重挂并提前返回，避免伪 "Minis Alarm" 通知。
- **契约与审计**：`ForegroundServiceSurfaceContract` 记录 26 项能力（18 已具备 / 2 部分 / 6 缺失）、48 条门禁；所有服务与通知相关 NDJSON 均标 `security_boundary:false`，不落通知内容、任务标签、prompt 或 sessionId 原文。

## 决策与举证层（board17-2）

`service/contract/` 下另有一组纯 JVM 对象，只做判定与可复跑举证，**不改既有 guard / 契约、不改 AlarmReceiver / Manifest / FGS 运行时 / 8 个 notifier、不安装进生产路径、不引入 WorkManager 依赖**：

| 对象 | 作用 |
|---|---|
| `ServiceTestInventory` | 离线测试清单与 MATCH/DRIFT/UNVERIFIABLE 判定；实测 `EXISTING_SERVICE_TESTS=342` 与 service+notification 308 个 `@Test` 相差 34，并列记录而不改写 shipped 契约 |
| `FgsNotificationSafetyPolicy` | 通知隐私与卫生降级策略，8 notifier × 4 风险态 = 32 条真值表，BLOCKED 不发、DEGRADED 只发私密占位、未知渠道不静默失败 |
| `ServiceContractCalibration` | 并列记录 4 处契约/文档漂移，`contractSelfConsistent()` 可机算 |
| `FgsStartDecisionLedger` | 256 环形缓冲 + 60s 窗口聚合启动决策，拒绝/超时/平台拒绝分类，8 线程并发无负数 |
| `ClockRearmLedger` | 四条广播重挂的五档耗时分类（ON_TIME/SLOW/OVER_BUDGET/FAILED/DROPPED），8s `goAsync()` 预算建议，1,000 次重挂无重复 alarmId |
| `NotificationChannelRegistry` | 12 项渠道注册表与 CREATE/KEEP/DELETE_OBSOLETE/CANNOT_DOWNGRADE_IMPORTANCE 计划，重要性不可代码降时跳设置页 |
| `HandoffExecutionPlan` | 8s handoff 之后执行 Owner 选择（FGS / Worker / 重排），短任务加急、长任务 foreground Worker；仅策略，无 WorkManager 依赖 |
| `ServiceAuditBridge` | 给新证据行补 6 个链关联字段（委托板块 16 的桥，不新建链），1,000 行双向唯一反查 |
| `ServiceCapabilityProbe` | 24 项三态事实、默认关闭零副作用举证 |
| `ServiceScorecard` | 11 维可机算评分，一行输出严格加权、封顶后声明分、归一化对照、能力达成率与封顶原因 |

主循环每次请求输出上述对象的审计行；这些行不含通知内容、用户文本、prompt 或语言检测载荷。

## 当前边界

以下能力尚未落到生产路径，详见 `EXCEPTIONS.md` HH 段：durable 执行体与 `AgentSyncWorker`、`goAsync()` 接线、渠道注册表 Android 侧创建口、通知安全策略接 notifier、启动决策账本接 service catch、`FgsTaskManagerStopPolicy`、block-state 监听、FSI 路径、API 34/35/36 与国产 ROM 真机矩阵、Doze 下 FGS 网络挂起分布与 Play specialUse 审核材料。

`ServiceScorecard` 的严格全维加权 **8.95**（原始），证据纪律封顶后**可声明 8.90**、有设备基线推演 9.39（未实测）、归一化对照 9.27，均不作为 9.0+ 达标依据：D8 的 durable 执行体与 D9 的 SLO 分母仍缺，`MEASURED@DEVICE` 为 0。本板块是第五个连全证据上限都不足 9.0 的板块，不宣称达标。
