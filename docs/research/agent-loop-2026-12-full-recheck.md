# Agent 主循环全量重走调研（2026-12-11）

本文件是板块 1「从板块 1 全部重走」的第 1 步产出。结论不沿用 `DELIVERY.md` 板块 1 的旧简报，也不沿用 `agent-loop-top-tier-research.md` / `agent-loop-2026-12-recheck.md` 的打分；旧文件只作对照。事实与工程判断分开写，来源见文末，未核实项明确标注。

完整的 26 来源报告另存于本次开发工作区（`Agent主循环架构深度调研.md`），本文件是它的仓库内摘要与落地对照。

## 1. 调研范围与方法

覆盖三类资料：一手官方文档与开源仓库（LangGraph、OpenAI Agents SDK、Claude Agent SDK、OpenHands、Android Developers、Anthropic/OpenAI 错误文档）、带 pinned commit 的源码解析（Gemini CLI v0.63.0、Cline、Codex CLI、Aider）、论文与编号 PR/issue（ReAct、Reflexion、LATS、arXiv:2611.06924、OpenClaw PR #62775）。另对 Android 13 无 root + PRoot 的进程存活约束做了针对性检索。反面案例按「故障表现 → 真实证据 → 防护模式」整理，不写泛泛而谈的注意事项。

## 2. 顶尖主循环的骨架已经收敛

| 控制面 | 一手结论 | 对端侧的含义 |
|---|---|---|
| 状态与恢复 | LangGraph 配 checkpointer 即启用持久执行，但要求节点确定性、副作用封装成独立 task，否则恢复时重复执行 [1] | 幂等是恢复的前提，不是可选项 |
| 一轮的边界 | OpenAI Agents SDK：模型 → 工具 → 回灌 → 再调用；审批是「预期暂停」，必须从同一状态恢复，不能新开一轮 [2] | 审批态要数据化，不能挂 suspend |
| 权限链 | Claude Agent SDK：Hooks → Deny → Ask → Allow，deny 不可被 allow 覆盖；hook 回调崩溃默认放行，需显式 `on_failure: "block"` [3][4] | 端侧涉及支付/对外动作，默认应反过来收紧 |
| 预算 | SDK 子代理 `maxTurns` 到顶返回 partial，可恢复继续 [5]；Gemini CLI `MAX_TURNS=100` [6]；AI SDK 默认 20 步 [7] | 预算是树级总量，子代理只继承不放大 |
| 事件与故障 | OpenHands 无状态 Agent + 事件流，stuck detection 是一等开关 [8][9]；Goose 把 Agent 错误变成 ToolResult 回灌模型 [10] | 错误是数据，不是异常吞掉 |
| 取消 | Continue：关闭流不等于取消，须发 `agent.session.input.cancel`；已发生的外部动作不回滚 [11] | 取消是协作式、安全点检查 |
| 配对 | Anthropic 头号请求期错误 `tool_use ids were found without tool_result blocks immediately after` [12] | 未决调用必须在请求前补齐 |
| 前缀 | Codex CLI 早期因工具枚举顺序不一致导致缓存未命中 [13] | 工具数组只追加、不重排 |

反向分析出的 12 个必备组件与契约见完整报告第 3 章；终止判定优先级为「取消 > 致命 > 预算 > 硬循环 > 最终答复 > 等待确认 > 继续」，工具结果永远不能覆盖更高优先级的决定。

## 3. 反面案例与证据

- **重复工具调用烧穿上下文**：OpenClaw PR #62775 记录某量化模型对同一 `exec` 以完全相同参数调用 65 次，每次返回「Approval required」，直到上下文溢出；成因是循环检测默认关闭、只告警不阻断 [14]。Cline 用「工具名 + 参数 SHA-256 + 连续计数」的软 3 / 硬 5 两级阈值 [15]；OpenHands 官方示例就是连续 5 次 `ls` 被内建检测捕获 [9]。防护：三元组（工具名 + 参数哈希 + 结果哈希）全等才计重复，轮询工具单独走进展检测，阻断必须写证据事件。
- **审批恢复被误当新开一轮**：一线复盘记录恢复时忘记传 `Command(resume=...)` 而再次 `invoke({}, cfg)`，框架不报错，而是重跑节点并产生新的中断 id [16]。防护：恢复键绑定 taskId + stepSeq，终态 sealed 后不可改写。
- **跨副作用边界的 fork 不安全**：arXiv:2611.06924 在 5,540 份 runtime 日志上发现 36,251 个切点把模型请求劈开因而不能续跑，121 次 fork 中没有一次能安全跨越外部副作用边界 [17]。防护：事件区分「已发生事实」与「待执行请求」，重放只用于投影与离线校验，不重跑副作用。
- **端侧进程随时会死**：Android 官方说明即使前台服务在运行，只要没有可见界面，系统也会施加更小的「不可见内存限制」；`onTrimMemory(TRIM_MEMORY_BACKGROUND)` 是最后释放窗口 [18][19]。PRoot 子进程与 App 进程是两条独立生命周期，App 被杀后可能留下孤儿或半写文件。防护：刷盘点固定在「模型请求发出前」与「写动作执行前」，恢复时先重新观测，OUTCOME_UNKNOWN 的动作不自动续跑。

其余故障（结果淹没上下文、流式半截消息、错误被吞后假装成功、循环检测误杀、stop/abort 顺序错、并发串味、子代理预算失控）逐条见完整报告第 4 章，均可映射到可注入的负向测试。

## 4. 与 `main` 源码的逐项对照（本轮读源码核实，不沿用旧简报）

| 层 | 文件 | 本轮核实到的实际行为 |
|---|---|---|
| 循环体 | `ui/chat/ChatViewModel.kt`（14,923 行）`runAgentLoopBody` | `for (turn in 0 until turnCap)`，`MAX_AGENT_TURNS=500`；`try` + `CancellationException` 显式重抛，不吞取消 |
| 状态机 | `agent/loop/LoopStateMachine.kt` | 10 相位、`ALLOWED` 迁移白名单、8 级 `StopPriority`、sealed 终态不可改写、`stopPriorityFor()` 覆盖退出原因 |
| 预算 | `agent/loop/TurnBudget.kt` | 五维（轮次/工具/墙钟/token/连续失败）取最大利用率；单调钟 `System.nanoTime()/1e6`；主 60min / 子代理 20min |
| 退出阶梯 | `agent/loop/TurnDecision.kt` | 12 条 `PRECEDENCE`、四类 `TurnOutcome`、完成契约 |
| 循环检测 | `agent/ToolLoopDetector.kt` | argsHash / resultHash / 2 周期震荡 / 4 次同结果 / 5 次失败游程，WARNING / CRITICAL 两级 |
| 审批 | `agent/approval/ApprovalCoordinator.kt` | `Pending` / `Resolution` / `expireOutstanding`，状态而非 suspend |
| 取消收尾 | `emitAbortedArtifacts()` | `NonCancellable` 下封存终态、排空 `LoopEffectLog`、输出 `loop-effect` / `loop-replay` / 工具审计回放 |
| 可观测 | `agent/loop/LoopTrace.kt` | 每轮 11 列 NDJSON，含 `phase` / `stop_reason` |
| 回放 | `agent/loop/LoopReplayVerifier.kt` | 校验序号单调、迁移合法、终态唯一且 sealed、终态后无事件 |
| 并发 | `ChatViewModel.kt` | `Semaphore(MAX_CONCURRENT_TOOLS=10)` + `TargetWriteLease` 整批前驱映射 + 写串行 |

**本轮核实到的真实缺口**（不是旧文档转述）：

1. `agent/CheckpointLedger.kt` 与 `agent/DeadlineBudget.kt` 在全部生产源码中引用数为 0，只被 `app/src/test` 引用。旧简报 2026-12-10 已撤回过把它们当运行时证据的表述，但此后并未接线，属于「组件存在、生产未用」。
2. `data/context/ToolPairIntegrity.inspect(agentHistory)` 只在 `inLoopContextCheck()` 里告警，不改消息；取消/异常路径的 `emitAbortedArtifacts()` 只写日志，不在 `agentHistory` 为未决 tool_use 合成 tool_result。`stoppedBeforeStart()` 仅覆盖「未启动」的工具。配对修复不闭环。
3. 状态行、effect 行、回放报告、轨迹行是四条独立流，没有一处把它们折叠成运行级一致性判定；单条流健康时，运行级缺陷（例如终态未封存但 effect 已排空）不会被发现。
4. `MAX_CONCURRENT_TOOLS = 10` 高于端侧常见的 2–4；无真机压测数据前不宜直接调小，登记为观察项。
5. 真机 LMK / Doze / 热节流、真实模型任务集、token 节省 A/B、30 样本状态转移 diff 仍未覆盖，沿用 `EXCEPTIONS.md` A/B 类。

## 5. 可集成清单与本轮取舍

成熟且已落地（对照后确认，不重复造）：显式状态机、8 级停止优先级、五维预算、四类循环检测、审批态数据化、读并发写串行、取消封存终态、回放校验、前缀稳定（板块 2）、工具配对检查（板块 2/3）。

本轮补齐（均为纯 JVM 或插入式接线）：阶段台账 `CheckpointLedger` 生产接线、时间预算 `DeadlineBudget` 生产接线、运行证据投影 `LoopRunDigest`（把四条流折叠成一份一致性判定，只告警阻断任务）。

明确不做：LangGraph / AG2 图执行器（端侧 Python/JVM 依赖与内存不划算）、LATS / ToT 树搜索（GUI 与 shell 动作不可逆）、多 Agent 自由编排框架（token 放大）、运行时重放副作用（[17] 已证明跨边界不安全）。

## 6. 证据边界

- Minis-Agent 的结论全部以本轮读到的 `main` 源码与 Actions 运行记录为准，不引用旧简报的自评分作为事实。
- Gemini CLI、Cline、Codex CLI 的部分细节来自带 pinned commit 的二手源码解析，未逐行核对上游最新 main；OpenAI / Anthropic / LangGraph 官方文档页未固定版本号。
- 完整报告里标注「未核实」的项（如 Minis-Agent 公开资料中的架构描述）不进本文件的结论。
- 真机、真实 provider、弱网、长时间墙钟行为均未验证，见 `EXCEPTIONS.md`。

## 来源

[1] LangGraph 持久执行 <https://langgraph.com.cn/concepts/durable_execution/index.html>
[2] OpenAI Agents SDK《运行智能体》<https://openai.github.io/openai-agents-python/running_agents/>
[3] Claude Agent SDK hooks <https://platform.claude.com/docs/en/api/agent-sdk/hooks>
[4] Claude Agent SDK 权限 <https://code.claude.com/docs/zh-CN/agent-sdk/permissions>
[5] Claude Agent SDK 子代理 <https://code.claude.com/docs/zh-CN/agent-sdk/subagents>
[6] Agent Harness Anatomy #10: Gemini CLI（pinned v0.63.0 / 5738466）
[7] AI SDK Loop Control <https://ai-sdk.dev/docs/agents/loop-control>
[8] OpenHands Agent 架构 <https://docs.openhands.org.cn/sdk/arch/agent>
[9] OpenHands 卡住检测器 <https://docs.openhands.org.cn/sdk/guides/agent-stuck-detector>
[10] Goose 错误处理 <https://goose.ac.cn/goose/docs/goose-architecture/error-handling>
[11] Agent Protocol《Streaming and cancellation》
[12] Anthropic 工具使用疑难排解 <https://platform.claude.com/docs/zh-TW/agents-and-tools/tool-use/troubleshooting-tool-use>
[13] InfoQ《OpenAI 开始发布关于 Codex CLI 内部机制的系列文章》<https://www.infoq.cn/article/dVeyXWMrWl7E6wbWEm57>
[14] OpenClaw PR #62775 <https://github.com/openclaw/openclaw/pull/62775>
[15] Cline `loop-detection.ts` / `task/index.ts` 源码解析（二手）
[16] 《LangGraph 人工审批接入踩的四个坑》<https://cloud.tencent.com/developer/article/2801336>
[17] arXiv:2611.06924《Replay Is a Family of Assertions》<https://export.arxiv.org/abs/2611.06924v1>
[18] Android Developers《通过精简进程让后台工作保持运行》
[19] Android Developers《管理应用内存》<https://developer.android.google.cn/topic/performance/memory/manage-app-memory>
