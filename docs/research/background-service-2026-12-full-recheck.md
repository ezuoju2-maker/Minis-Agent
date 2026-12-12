# 后台服务与通知全量重走调研（板块 17，2026-12-12）

板块 17 六步闭环第一步「深度调研」的仓库内精简版。完整八章报告与 A/B/C 分级引用清单见交付物 `后台服务与通知全量重走深度调研.md`，机器可读评分见 `data_board17_score.csv`。结论只用于本板块，不沿用板块 1–16 的评分数值。

## 一、范围与结构判断

范围：FGS 启动限制与类型、通知渠道与 `POST_NOTIFICATIONS`、PendingIntent 与点击回栈、停服与通知残留、四条时钟/语言广播重挂判定、WorkManager/durable 执行体边界、FGS/通知运行时遥测、测试与契约一致性。

**结构判断：不做大拆，做接缝补装 + 契约校准。** 3 个 FGS（Agent=specialUse 带 subtype、Backup/OAuthWait=dataSync）的类型声明、API 34 typed `startForeground`、API 31 启动拒绝捕获、API 35 `onTimeout(Int,Int)` 6 小时上限与未捕获异常兜底、`STOP_FOREGROUND_REMOVE` 全部源码级落地并有 FGS 竞态测试钉住，属官方推荐路径。真实缺口集中在两块未建能力：8s handoff 之后无 durable 执行体（`androidx.work`/Expedited/`setForeground` 在 `app/src/main` 零命中），以及 FGS/通知无按时率、启动拒绝率、通知被屏蔽率的分母与窗口聚合。

**所有权已写死**：四条时钟/语言广播的「是否豁免、是否重挂、是否提前 return」判定归板块 17（Manifest + `AlarmReceiver` + `SystemBroadcastRecoveryGuard` 已真接，板块 16 的 `clock_change_rearm_gap` 源码级关闭）；重排执行归 16；执行体状态归 17 的 FGS +（未来）WorkManager；渠道创建归 17，18 只复用。所谓「FGS + OneTimeWorkRequest 承载 8s handoff 后状态」经核为**接口设想**，报告未写成已实现。板块 20 不新增日志 sink，板块 21 不进配置常量。

**契约实测属实（可复算）**：`POLICY_VERSION="board17-1"`、枚举 26 项与 GAPS 26 行同名同序、18 PROVIDED / 2 PARTIAL / 6 ABSENT、48 门禁无重复，主循环「26-capability」注释成立。计数按 `GapFact(` 切段，正则用 `[A-Z0-9_]+` 避免 ANDROID15 假错位。唯一失真：`EXISTING_SERVICE_TESTS=342` 无法复现——service 包 26 文件 290 个 `@Test`，service+notification 29 文件 308 个，再加 userask(24)+config(5) 也仅 337，属审计常量漂移，非功能缺陷。另有三处文档/evidence 口径漂移，见 `ServiceContractCalibration`。

## 二、官方与标准对标

- **FGS 启动与类型（API 26→35）**（A/A-，developer.android.google.cn FGS 概览、Android 15 行为变更页原文）：API 31 后台启动限制与豁免、API 34 `foregroundServiceType` 与类型化 `startForeground`、API 35 dataSync 6 小时 `onTimeout`、5 秒 `startForeground()` 超时。本仓 14 类豁免与 31/34/35 边界建模完整、真实捕获拒绝，但 verdict 仅 ADVISORY、不落门不落计数。
- **通知渠道与 POST_NOTIFICATIONS**（A-）：Android 8 渠道重要性不可代码降、Android 13 运行时权限与拒绝后降级、锁屏隐私 `VISIBILITY_PRIVATE`。本仓渠道前置检查到位，扣的是无 block-state 监听、7/8 notifier 未设 `VISIBILITY_PRIVATE`、无渠道版本迁移表。
- **PendingIntent 与 FGS 通知卫生**（A/B）：全量 `getActivity` + `FLAG_IMMUTABLE` + 稳定 requestCode，无 trampoline；FGS 通知 `ongoing` 与 `STOP_FOREGROUND_REMOVE` 都在。真机点击回栈与通知残留待验证。
- **WorkManager / Doze / OEM**（A-，官方 WorkManager 页与后台工作选型）：官方推荐持久后台工作用 WorkManager，短任务 `setExpedited`，长任务 foreground Worker，周期任务最小 15 分钟。本仓手搓 3 FGS + JSON store + BOOT_COMPLETED，不引入第二调度器是对的（无迁移计划会更差），但 durable 执行体确实缺失；OEM 自启动白名单、Doze 下网络挂起、dataSync 超时回调需真机。
- **Play 与 FGS 类型政策**（A-/C）：specialUse 需用途说明与 subtype；本仓 `local_agent_session` 已声明，审核结论属平台侧，不进评分基线。
- **反面案例**：后台直接 `startService`、5 秒未调 `startForeground` 被杀、渠道未建静默失败、Android 13 未申请 POST_NOTIFICATIONS、通知落下 prompt/token、可变 PendingIntent、FGS 当长周期定时器、广播里做网络请求 ANR、执行结论进安全边界——逐条对账见完整报告第二/八章，真正命中的只有 D8/D9 两类。

## 三、评分与双口径

沿用板块 8–16 约定：11 维权重合计 100，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**；辅口径为 26 行契约达成率；证据纪律封顶复用板块 5 `RuntimeScorecard` 常量。下表「现状」是调研盘点时、本轮补齐证据前的口径；`evals/background-service-acceptance.md` 第 2 节给闭环后口径，两者不冲突。

| 维度 | 权重 | 现状 | 全证据上限（无设备） | 保守折算 | ceiling_type |
|---|---:|---:|---:|---:|---|
| D1 FGS 类型/权限与类型化启动 | 12 | 10.0 | 10.0 | 8.0 | HARD_FULL |
| D2 后台启动限制与豁免判定 | 14 | 9.5 | 9.5 | 4.0 | SOFT |
| D3 拒绝/超时/死亡降级恢复 | 12 | 9.0 | 9.5 | 3.0 | SOFT |
| D4 渠道/权限/卫生/锁屏隐私 | 12 | 8.5 | 9.0 | 3.5 | SOFT |
| D5 PendingIntent 安全与回栈 | 8 | 9.5 | 9.5 | 3.0 | HARD_FULL |
| D6 停服/通知残留/wakelock | 10 | 9.0 | 9.5 | 3.0 | SOFT |
| D7 时钟广播重挂判定归口 | 10 | 8.5 | 9.0 | 4.0 | SOFT |
| D8 WorkManager/加急/durable | 6 | 1.0 | 4.0 | 1.0 | **HARD_NO_MODEL** |
| D9 FGS/通知遥测与 SLO | 6 | 3.0 | 8.0 | 1.5 | SOFT |
| D10 服务与通知测试覆盖 | 6 | 8.0 | 8.5 | 3.0 | SOFT |
| D11 契约/审计行/文档一致性 | 4 | 6.5 | 9.0 | 2.5 | SOFT |

仅声明 **8.12**；全证据（无设备）原始 **8.95**；保守折算 **3.67**；有设备基线的推演上界 **9.39**（未实测、不采信）；归一化对照（/94）9.27 标 `renormalised_not_claimed=true`。辅口径契约达成率 19.0/26 = 0.731。

**口径裁定**：用户要求「自评可达 9.0+」且「无法举证不算达标」。本板块 `MEASURED@DEVICE=0`，`CAP_NO_EVIDENCE=8.9` 已触发，8.95 原始分被封顶为**可声明 8.90**，仍不足 9.0；是**继板块 13、14、15、16 之后第五个同类板块**，`claim_9_pass=false`、`strict_claim_9_pass=false`、`platform_hard_ceiling=true`、`no_device_ceiling=true`，登记例外；不采用归一化补救。与 13–16 的关键区别：本板块主体实现最完整（D1–D7 共 78 权重），失分集中在 D8/D9 两块未建能力，把二者建成（纯 JVM 策略 + 设备长时回放）后可达 9.39 量级，但那需要真实设备与长时任务回放，本轮不预设达标。

## 四、落地清单与证据分级

P0（计数清单+审计常量校准、通知安全降级策略、文档同步）/ P1（启动决策账本、重挂账本含 goAsync 预算、渠道注册表）/ P2（HandoffExecutionPlan 的 WorkManager 替代、Task Manager stop-app 策略）/ P3（真机矩阵与 Play specialUse 材料）逐条实现与未做项见 `evals/background-service-acceptance.md` 第 4 节。

引用分三级：A 为官方规范与标准原文（FGS 概览、Android 15 行为变更、WorkManager 页、通知渠道/POST_NOTIFICATIONS 口径），只判定「什么才算做完」；A- 为官方行为权威转述（developer.android.google.cn 可访问页，原站多个子页不可达），不单独支撑评分；B 为仓库内一手源码、manifest、资源与测试（唯一评分依据）；C 为行业实践、竞品与反面案例转述，只解释动机。厂商自报百分比与博客 benchmark 未进评分基线。

**举证状态四分**：源码级确认可逐行复核；测试覆盖指 290 个 service 包 `@Test`（service+notification 308 个）与 75 个新增用例的纯 JVM 状态机语义（本轮未在本地实跑 Gradle）；需设备验证包括 Pixel API 34/35/36 与国产 ROM、`adb stop-app` 回放、Doze 下 FGS 网络挂起、dataSync 6 小时超时回调、Play specialUse 审核；未做/不虚报包括 `MEASURED@DEVICE` 为 0、无设备指纹、所有新对象均未安装进生产路径。

## 五、相邻板块接线关系

板块 16 的九行证据在前，本板块四行 shipped 证据与十行新证据紧跟其后、板块 18 之前，顺序即审计顺序；板块 16 拥有重排执行、本板块拥有四条广播重挂判定与渠道创建、板块 18 只复用渠道；板块 20 不新增日志 sink；板块 21 不进配置常量；板块 4 的安全边界纪律沿用；板块 14 负责展示位。本板块不越界实现。
