# UI 与流式渲染

聊天界面用 Jetpack Compose。模型流式返回时，界面增量渲染文本、思考块和工具卡片，不会每个 token 重排整个列表。

## 能做什么

- **稳定列表身份**：12 组 `FlatChatItem` 各有 `key` + `contentType`，按消息 id / 块 id 定位，不用列表下标。
- **高频→低频过滤**：`derivedStateOf` + `snapshotFlow` + `collectLatest` 处理滚动状态；两条 `conflate().sample()` 分别给滚动跟随（120 ms）和冻结/活动行拆分（80 ms）做背压。
- **增量 Markdown**：`StreamingMarkdownText.stableParsePrefixEnd()` 跟踪未闭合代码围栏、显示公式与缩进围栏，增量重放与全量解析等价；字素安全分块保护 ZWJ、变体选择符与 emoji 修饰序列。
- **渐显与滚动跟随**：append-only 渐显、thinking 分块、用户上滑时主动退出自动跟随，带死区与惯性停止。
- **流式遥测**：`StreamPerfMonitor` 记录 flatten 耗时、冻结行复用、GC 与回合时长；`JankDiagStats` 算 fps / janky / 超 100ms 帧。
- **无障碍播报策略**：`StreamA11yGuard` 给出 POLITE / 700 ms 节流 / 240 字上限 / 首帧守卫 / 去重 / 双播报风险检测 / 流末强制 flush。
- **状态恢复策略**：`UiStateRecoveryGuard` 给出 8 字段保存白名单、12 字段禁用黑名单、8 KiB bundle / 4096 字上限与四种重启来源。

## 决策与举证层（board14-2）

`ui/chat/contract/` 下另有一组纯 JVM 对象，只做判定与可复跑举证，**不改渲染树、不执行平台 API**：

| 对象 | 作用 |
|---|---|
| `UiFramePacingBridge` | 把 16.6ms 帧预算判定映射到 `ChatScreen.kt:1210/2142` 两条 sample 字面量，1,000 帧序列含慢帧退避与流末 flush；`sample_literals_rewired=false` |
| `UiLiveRegionWiring` | 驱动 shipped 播报 guard 跑 1,000 chunk，给出 `semantics` 安装位点与首帧效应；`semantics_modifier_installed=false` |
| `UiSavedStatePlan` | 8 个 key 的类型契约、12 个禁用键、1,000 字段语料验证绝不持久化大对象；`saved_state_handle_installed=false` |
| `UiRecompositionEvidence` | 6 位点声明式稳定性清单与 1,000 tick 跳过预算；`compiler_report_generated=false` |
| `UiContractCalibration` | 并列记录 3 项校准：声明计数非实测、0-hits 范围收窄、调研初稿「22 vs 23」计数误判纠正 |
| `UiAuditBridge` | 给新证据行补 6 个链关联字段（委托板块 13 的桥，不新建链），1,000 行双向唯一反查 |
| `UiCapabilityProbe` | 24 项三态事实、默认关闭零副作用举证 |
| `UiScorecard` | 11 维可机算评分，一行输出严格加权、归一化对照、能力达成率与封顶原因 |

主循环每次请求输出上述对象的审计行；这些行不含 chunk 文本、草稿文本或播报正文。

## 当前边界

以下能力尚未落到生产路径，详见 `EXCEPTIONS.md` EE 段：`semantics` live region 安装、`SavedStateHandle` 接线、两处 sample 字面量改为帧对齐提交、Compose 编译器稳定性报告与 CI 解析、重组/跳过计数器、Macrobenchmark 与截图 golden、真机 120Hz 帧时间 / TalkBack 播报时序 / adb 进程死亡恢复回放。

`UiScorecard` 的严格全维加权 **8.665**、全证据上限 **8.775**，均低于 9.0；原因是 D8 进程死亡恢复为永久硬顶、D5/D6/D10 需真机轨迹。本板块不宣称达到 9.0+，也不把归一化对照视图 9.721 当作达标。既有 `UiSurfaceContract` 23 行契约、三个 shipped guard 与 `ChatScreen` 渲染路径保持字节不变。
