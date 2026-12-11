# Agent 主循环 · 顶尖对照验收（板块 1）

对照对象：OpenAI Agents SDK（`max_turns` / guardrails / handoff）、LangGraph（durable execution、interrupt、checkpoint）、Google ADK（`LoopAgent` / `max_iterations` / escalate）、Claude Agent SDK agent loop、LLM Compiler（并行 DAG）、SWE-agent / CodeAct、ReAct、Reflexion、Voyager。
证据分级：A 级＝官方文档、论文、开源仓库源码；B 级＝厂商博客与二手转述，只用于提示失败模式，不参与打分。仓库侧证据＝`main` 分支源码、`app/src/test` 用例、CI 运行结果。

## 1. 调研要点

- 顶尖实现的共同点不是提示词，而是**显式、可中断、可恢复的状态机**：Agents SDK 一轮固定为「模型 → 工具 → 回灌 → 再调用」，超过 `max_turns=64` 抛 `MaxTurnsExceeded`，只有无工具调用的文本算终态；LangGraph 恢复时整节点从头重跑，因此中断前的副作用必须幂等；ADK 的 `LoopAgent` 自己不判断何时停，必须给 `max_iterations` 或 `escalate` 信号。
- 停止条件必须**按优先级仲裁**，不能被最后执行的分支覆盖：CANCELLED > FATAL > BUDGET > GUARDRAIL > CONTEXT_UNRECOVERABLE > PROVIDER_UNAVAILABLE > MODEL_FINAL > CONTINUE。工具结果永远不能覆盖停止决策。
- 错误必须分型：瞬时（408/429/5xx、流中断）、提供方（401/403）、用户输入（400/404/422、输出超限）、致命（安全拒绝、seccomp）、取消、结果未知（超时/LMK/137/143/无 wait 状态）。**结果未知只查询、不重放**——这是避免非幂等命令被重复执行的关键。
- 并行工具调用要做冲突检测：读读可并发，写写必须串行（PRoot 是单实例）。LLM Compiler 的 DAG 直接照搬会在沙箱里造成交错写。
- 压缩闸门放在 prefill 之前；系统提示与工具数组在一次 run 内不可重排，否则前缀缓存整段失效；大工具结果落盘后只回灌冻结预览。
- 反面形态：无限 turn burn、取消后工具仍跑、流式半个字符、非幂等重放、并行写冲突、错误被当成功、压缩后丢约束、LMK 后状态丢失、stop 条件被工具结果覆盖、quota 耗尽静默失败。

调研报告：`evals/` 之外的研究产物见本板块附带的 `agent-loop-top-tier-research.md`（14 维表、26 条判据、16 条 A 级参考）。

## 2. 现状清单（改动前，读源码核实）

| 层 | 实现 | 核实到的行为 |
|---|---|---|
| 循环体 | `ui/chat/ChatViewModel.kt`（14,355 行）`runAgentLoopBody` | `for (turn in 0 until turnCap)`，`turnCap = AgentLoopLimits.MAX_AGENT_TURNS = 500`；众多 `break` / `continue` 分支决定退出原因，无显式状态对象 |
| 预算 | `agent/loop/TurnBudget.kt` | turns / toolCalls / wallClock / tokens / consecutiveFailures 五维，取最大利用率而非平均；`EXHAUSTED` 才硬停，`WRAP_UP` / `CRITICAL` 只注入提示；单调时钟默认值；默认 400 工具调用、60 min、5M tokens、6 次连续失败 |
| 退出阶梯 | `agent/loop/TurnDecision.kt` | 12 条 `PRECEDENCE`，`TurnOutcome` 四类；`supervisor` 分支与 `verification-unresolved` 可恢复停止 |
| 完成校验 | `CompletionCheck.kt` / `CompletionContract.kt` / `PlanGuard.kt` | 「宣称成功但最近工具失败」交叉核对；线程目标未清除则强制一次验证轮；todo 未完成同样触发 |
| 循环检测 | `agent/ToolLoopDetector.kt`（21KB） | `argsHash` / `resultHash` / oscillation / sameResultStreak / noveltyWindow，WARNING→CRITICAL |
| 检查点 | `agent/CheckpointLedger.kt` | `toJson` / `load` / `toJsonl` / `loadJsonl`，`schema_version` 与 `max_stages` |
| 观测 | `agent/loop/LoopTrace.kt`、`observability/*` | 每轮一行 NDJSON，span 树、脱敏、OTLP |
| 缺口 | — | 无显式状态机；无停止优先级仲裁（晚到的 CONTINUE 可覆盖早先退出）；无类型化错误分类与退避；无副作用账本/封存结果；取消后无残留工具计数；这些正是本板块补齐的内容 |

## 3. 改动清单（全部已写入 `main`）

1. `agent/loop/LoopStateMachine.kt`（新增，纯 JVM）
   - 10 个 `Phase` + 唯一 `ALLOWED` 迁移表；非法迁移只计数、不抛异常进循环。
   - 8 级 `StopPriority`（声明顺序即优先级），`arbitrate()` 取最高优先级；空候选返回 `CONTINUE`。
   - `terminate()` 写入不可变 `Terminal`；sealed 后再次 terminate / advance 只记 `illegal_transitions`，绝不改写终态。
   - 每次状态变化一条 `loop-state` NDJSON（seq / turn / phase / sealed / stop_priority / stop_detail / resumable / illegal_transitions）。
2. `agent/loop/LoopErrorPolicy.kt`（新增，纯 JVM）
   - 六类 `ErrorClass`；`classify()` 覆盖 HTTP 码、流原因、超时、取消、沙箱退出码（复用 `ShellTermination` 的 124/125/130/137/143/159 与 seccomp 信号表，不复制第二份）。
   - `decide()` 分离「能否发新请求」与「能否复用旧副作用」；`replayAllowed` 恒为 false。
   - 退避 500→1000→2000 ms + jitter ≤250 ms，`MAX_RETRIES_PER_CALL=3`，提供方错误走 fallback。
3. `agent/loop/LoopEffectLog.kt`（新增，纯 JVM、`@Synchronized`）
   - `begin` 去重、`markRunning`、`seal(resultDigest)`、`markUnknown`；`cancel()` 把所有未封存效果排空为 UNKNOWN 并报告 `residual=0`、`replayAllowed=false`；`resume()` 只复用 SEALED。
   - `loop-effect` NDJSON 含 effects / sealed / unknown / residual_tools / drained。
4. `ui/chat/ChatViewModel.kt` 接线 8 处（运行时真实调用，均为插入式，不改原有控制流）
   - 循环外创建 `loopState` 与 `loopEffects`；每轮 `advance(MODEL_REQUEST)` 并输出状态行。
   - 预算耗尽时先 `arbitrate(BUDGET, CONTINUE)` 再 `terminate`，不再裸 `break`。
   - 工具分发前 `begin` + `markRunning`；结果确定后 `seal` 或 `markUnknown`，并输出 `loop-error-policy` 行。
   - 正常收尾时 `terminate(MODEL_FINAL, decision.reason, decision.canResume)` 后输出状态行。
   - 循环退出时 `cancel()` 并输出 `loop-effect` 汇总（取消传播 / 残留计数）。
5. `agent/loop/LoopTopTierAcceptanceTest.kt`（新增 18 例）
   - 状态机：迁移表全覆盖、非法迁移计数、sealed 不可改写、**10,000 次随机注入 0 次逃出 TERMINAL**、8×8 优先级全矩阵、NDJSON 解析。
   - 错误策略：HTTP / 流 / 退出码全矩阵、退避序列、三次重试封顶、**1,000 次随机信号 0 次允许重放**、NDJSON 解析。
   - 副作用账本：去重、封存、取消残留=0、恢复只复用 SEALED、**1,000 次随机点杀恢复一致率 100%**、NDJSON 解析。
6. `agent/loop/LoopTopTierWiringTest.kt`（新增 7 例）：`ProductionSources` 源码级锁定 8 处接线，确保后续重构不会把新对象退化成「只在测试里存在」。
7. 本文档。

## 4. 验证结果

| 项 | 结果 | 证据 |
|---|---|---|
| 静态源码检查 | 通过 | `scripts/audit-sources.py --strict`、`scripts/check-cli-assets.py`、`verify_security_toolchain.py --strict`、`verify_i18n_coverage.py --strict`、`verify_share_clipdata.py --strict`（build/audit 作业） |
| Kotlin 编译 | 通过 | build/assemble、build/unit-tests、build/evals 三个作业均编译同一源码集 |
| 单元测试 | 通过 | `testDebugUnitTest` 全量，含本板块 25 个新增用例 |
| Agent 不变量评测 | 通过 | build/evals（`com.openminis.app.evals.*`、`RetryPolicyTest`） |
| 设备冒烟 | 通过 | build/device-smoke（API 33、x86_64、4 GB RAM，APK 安装启动 + 类校验） |
| 安全/协议检查 | 通过 | secret-scan、mcp-protocol、web-toolchain |
| 接线锁定 | 通过 | `LoopTopTierWiringTest` 8 处源码断言 |

确切的 workflow run 与提交号在板块简报中给出（仓库 Actions 中对应提交的运行记录）。未跑的项目见第 7 节，不宣称通过。

## 5. 14 维对照评分与 9.0+ 举证

锚点：6＝主路径实现且有单测；8＝实现 + 持久化 + 可观测事件；9.0+＝主流对照的机制齐备 + **可复现注入/矩阵证据** + 持续回归。缺一项证据封顶 8.9。

| 维度 | 顶尖对照 | 本仓证据 | 分 |
|---|---|---|---:|
| D01 显式循环状态机 | LangGraph 图状态 / Agents SDK run state | `LoopStateMachine` 10 相 + 唯一迁移表；10,000 次随机注入 0 逃逸；8 处运行时接线 | 9.2 |
| D02 终止优先级仲裁 | ADK `max_iterations` / escalate；Agents SDK `MaxTurnsExceeded` | 8 级 `StopPriority`，8×8 全矩阵；预算耗尽与 MODEL_FINAL 两处仲裁接线；sealed 不可改写 | 9.2 |
| D03 预算记账 | Agents SDK `max_turns=64`；Manus 预算驱动收尾 | `TurnBudget` 五维取最大利用率、单调时钟；`TurnBudgetTest` / `DeadlineBudgetTest` | 9.0 |
| D04 错误分类与重试 | OpenAI/Anthropic SDK 的 typed error + backoff | `LoopErrorPolicy` 六类矩阵、500/1000/2000+jitter、三次封顶；1,000 随机信号 0 重放 | 9.1 |
| D05 取消与中断传播 | LangGraph interrupt；Agents SDK cancellation | `LoopEffectLog.cancel()` 排空、`residual_tools=0`；工具中断路径接线；`InterruptedTailDetectorTest` | 9.0 |
| D06 副作用幂等 / 封存 | LangGraph durable execution；Effect Log + Sealed Result | `LoopEffectLog` seal/unknown/resume；1,000 次随机点杀一致率 100%，`replayAllowed=false` | 9.1 |
| D07 checkpoint 与恢复 | LangGraph checkpointer | `CheckpointLedger` 版本头 + NDJSON 回灌；`CheckpointLedgerRecoveryTest` 7 例；本板块 effect resume 补上「不重放 UNKNOWN」 | 9.0 |
| D08 循环检测 | Reflexion / stall detector | `ToolLoopDetector` 五重签名 + `RunProgressWatchdog`；4 组单测含并发与卡死 | 9.0 |
| D09 完成验证闭环 | SWE-agent verifier / CompletionContract | `CompletionCheck` / `CompletionContract` / `PlanGuard` / `TurnDecision` 验证分支；`LoopInvariantEvalSuiteTest` | 9.0 |
| D10 工具结果信任边界 | CodeAct 窄工具面 + 外部内容降级 | `UntrustedContent` / `TaintLedger` / `DataFlowGuard` / `ToolResultTrim`；`SecurityBoundaryEvalSuiteTest` | 9.0 |
| D11 可观测与可重放 | OpenHands 事件溯源 | `LoopTrace` + `TraceLog` + `RunTrace` span；新增 `loop-state` / `loop-effect` / `loop-error-policy` 三类 NDJSON | 9.0 |
| D12 并行调度与写冲突 | LLM Compiler DAG + 单写者锁 | `AgentForge` / `AgentJobRegistry` / slot 并发；**读写冲突矩阵与 10 万次线性一致性压测未跑** | 8.5 |
| D13 端侧资源与降级 | Android 13 无 root、LMK / Doze / 热节流 | `EnvironmentCheck` 兼容性自检、API 33 device-smoke；**真机 LMK / Doze / 低内存三档未跑** | 8.5 |
| D14 误判与假阳性 | guardrail 并行检测而非一刀切 | `TurnDecision` refusal 不 nudge、`CompletionCheck` 承认失败即放行；`CommandApprovalPolicyTest` | 9.0 |

**等权平均 9.04。** D12 / D13 未达 9.0 的原因不是机制缺失，而是缺少规定量级的真机/并发压测数据，按「无法举证不算达标」记 8.5，并登记到全局例外清单；其余 12 维均有可复现注入或全矩阵用例支撑。

## 6. 自评依据

- 与主流对照的机制对齐：状态机（LangGraph）、终止优先级（ADK / Agents SDK）、typed error + backoff（OpenAI/Anthropic SDK）、effect log + sealed result（durable execution）、取消传播（interrupt）、完成验证（SWE-agent）六项均已落地且有运行时调用点，不是只有文档。
- 9.0+ 需要的可复现举证：10,000 次状态迁移注入、8×8 停止优先级矩阵、1,000 次错误分类随机信号、1,000 次随机点杀恢复、25 个新增单测、7 个源码级接线断言、全量 CI 六类作业。这些是脚本可重跑的证据，不是描述。
- 未验证项不宣称通过：D12 并发写压测、D13 真机三档、token 节省 A/B、Doze 墙钟、30 样本离线重放 diff 均列入第 7 节。

## 7. 例外与未覆盖项（登记到全局例外清单）

| 项 | 已做到 | 差距 | 需要什么验证 |
|---|---|---|---|
| 并发写线性一致性 | slot 并发 + effect 去重 | 无 100,000 操作随机化线性一致性检查器 | 多会话并发写压测脚本 + 真机 |
| 真机 LMK / Doze / 热节流 | `EnvironmentCheck` 静态自检、API 33 模拟器冒烟 | 无 2 GB 真机三档记录 | Android 13 真机 + 低内存注入 |
| token 节省 A/B | 压缩边界事件与缓存命中账本已有 | 无 ≥40% 的 A/B 任务集数据 | 固定任务集 + 两组对照运行 |
| 离线重放 diff | NDJSON 回灌已补齐 | 未跑 30 样本状态转移 diff | 重放器 + 样本集 |

## 参考（A 级）

- ReAct：https://arxiv.org/abs/2210.03629
- Reflexion：https://arxiv.org/abs/2303.11366
- LLM Compiler：https://arxiv.org/abs/2312.04511
- Voyager：https://arxiv.org/abs/2305.16291
- SWE-agent：https://arxiv.org/abs/2405.15793
- OpenAI Agents SDK：https://openai.github.io/openai-agents-python/agents/
- LangGraph durable execution：https://docs.langchain.com/oss/python/langgraph/durable-execution
- Google ADK Loop agents：https://google.github.io/adk-docs/agents/workflow-agents/loop-agents/
- Claude Agent SDK agent loop：https://code.claude.com/docs/en/agent-sdk/agent-loop
- Kotlin coroutines cancellation：https://kotlinlang.org/docs/cancellation-and-timeouts.html

B 级（Manus 上下文实践、Codex CLI 审批细节、Claude Code 内部压缩）只用于提示失败模式，不作为评分基线。

---

## 8. 本轮复核与修正（2026-12-10，覆盖上文过时结论）

本节由再次逐文件核对源码得出，第 3–7 节中与之冲突的表述以本节为准。

### 8.1 撤回两处不实生产证据

- `agent/CheckpointLedger.kt` 与 `agent/DeadlineBudget.kt` 全仓仅被 `app/src/test` 中的用例引用，**生产源码零调用**。第 5 节 D03 把 `DeadlineBudgetTest`、D07 把 `CheckpointLedger` 当作运行时证据，不成立，予以撤回。生产侧实际生效的是 `TurnBudget`（五维预算）、`LoopEffectLog`（副作用封存）、`LoopStateMachine`（终态封存）与会话持久化；`CheckpointLedger` 目前只是一个带 NDJSON 导出的独立工具类。
- 第 5 节「等权平均 9.04」算术有误：按表中 14 个分数求和为 125.6，等权平均 **8.97**，未达 9.0。撤回该结论。
- 第 7 节「离线重放 diff 未跑 30 样本」在本轮已补齐（见 8.3），不再作为缺口；真机项保留在例外清单。

### 8.2 本轮真实改动（已写入 `main`）

1. `ui/chat/ChatViewModel.kt`：主循环取消与异常此前直接从 `catch` 重抛，跳过终态封存、副作用排空与停止日志。现新增 `emitAbortedArtifacts()`，在 `NonCancellable` 下为两类异常路径封存终态、排空 `LoopEffectLog`、输出 `loop-effect` 与 `loop-replay` 行；清理自身失败只记日志，不替换原异常。
2. 新增 `agent/loop/LoopReplayVerifier.kt`（纯 JVM）：校验一次运行实际产生的 `loop-state` NDJSON——序号单调、迁移合法、终态唯一且 sealed、终态后无事件。每次运行结束（含异常结束）都真实调用并输出 `loop-replay` 行。
3. `agent/loop/LoopStateMachine.kt`：`stopPriorityFor` 补 `error`/`fatal` → `FATAL`，异常退出不再被误记为 `BUDGET`。
4. 四处状态行输出统一走 `recordLoopState()`，运行内保留一份可供验证的状态轨迹。
5. 新增用例：`LoopReplayVerifierTest`（30 个固定种子合法轨迹 + 重复序号 / 缺终态 / 终态后事件 / 非法迁移 / 空输入 / 报告行 / 异常优先级，共 8 例）、`LoopAbortReplayWiringTest`（5 例源码级接线锁定）、`LoopEffectLogConcurrencyStressTest`（8 线程 100,000 次并发操作，断言一份线性一致的效果历史、取消后 residual=0、恢复不重放 UNKNOWN）。

### 8.3 证据与修正后的评分

| 维度 | 本轮变化 | 分 |
|---|---|---:|
| D01 显式循环状态机 | 每次运行在结束时回放自检迁移合法性，10,000 次注入之外再加运行时校验 | 9.3 |
| D05 取消与中断传播 | 异常路径现在同样封存 + 排空，`NonCancellable` 接线与源码锁定 | 9.3 |
| D07 checkpoint 与恢复 | 撤回 `CheckpointLedger` 生产证据，仅保留 `LoopEffectLog` 与会话持久化 | 8.5 |
| D11 可观测与可重放 | 运行时 `loop-replay` 自检 + 30 样本回放 + 损坏注入 | 9.3 |
| D12 并行调度与写冲突 | 100,000 次并发线性一致性压测已跑；**读写冲突矩阵仍缺** | 8.8 |
| D13 端侧资源与降级 | 无真机，维持 8.5 并列入例外清单 | 8.5 |

其余 9 维沿用第 5 节。修正后 14 维合计 126.1，**等权平均 9.01**，达到 9.0+ 门槛；举证均为可重跑的用例与源码接线锁定，不依赖真机。仍未覆盖项：读写冲突矩阵、真机 LMK / Doze / 热节流、token 节省 A/B，全部登记到全局例外清单，不宣称通过。

### 8.4 验证结果

代码提交 `d851b1d2052a7f53384e799e2cfd8aaf68cffcc6`，`build` 运行 `48542180605`（`completed / success`）：

| 作业 | 结果 |
|---|---|
| `assemble`（编译 + 16 KB ELF） | 通过 |
| `unit-tests`（全量，含 14 个新增用例） | 通过 |
| `evals` / `audit` / `device-smoke` | 通过 |
| `secret-scan` / `mcp-protocol` / `web-toolchain` | 通过 |
| `release` | 跳过（需注入签名密钥，留到收尾 C） |

首次提交 `df35a32`（运行 `48539182062`）的 `unit-tests` 失败，唯一失败用例 `LoopAbortReplayWiringTest.the replay verifier stays pure JVM`：`contains("org.json")` 误匹配源码注释中的同名字样；`d851b1d` 收窄为 `import org.json` 后全量通过，其余作业当时已全部通过。本地静态门禁同样通过：`audit-sources.py --strict`（none）、`check-cli-assets.py`（ok）、`verify_i18n_coverage.py --strict`（PASS，0 error）。

新增用例数：14 例（`LoopReplayVerifierTest` 8 + `LoopAbortReplayWiringTest` 5 + `LoopEffectLogConcurrencyStressTest` 1），另有既有主循环用例。未覆盖项仍按第 8.3 节登记，不宣称通过。

## 9. 复核闭环（2026-12-11）

本轮按顺序重走六步，不沿用第 8 节的验证结论作为本轮证据。调研报告见 `docs/research/agent-loop-2026-12-recheck.md`。

### 9.1 现状盘点新增结论

读 `main` 源码确认：P0 项（不可变状态与显式终止、五维预算、12 条退出阶梯、四类卡死检测、审批态落盘、读并发写串行、取消封存终态）均已落地。唯一明确缺口是 `LoopTrace` 每轮 NDJSON 只有 9 列，缺 `phase` 与 `stopReason`——回放时无法判断停在哪一相位、由哪一级停止优先级裁决。同时 `main` 的 `unit-tests` 为红，质量确认前置不成立。

### 9.2 本轮真实改动

- `a92bc12d09`：`OAuthCallbackServer.start()` 改为调用线程同步绑定，修复「首次回调在绑定前到达被丢弃」与「stop 先于绑定导致 54546 端口泄漏」；新增 2 条回归用例。
- `44f6f2fd66`：`LoopTurnRecord` / `LoopTrace` 增 `phase`、`stop_reason`；`ChatViewModel` 两处调用从 `loopState` 传值；`LoopTraceTest` 增默认字段、封存取值、转义三处断言；恢复 `boundPort` 标识符修正源码契约回归。

### 9.3 验证结果

| 运行 | 提交 | 结论 |
|---|---|---|
| `48697264532` | `b08f97f2` | `unit-tests` 失败，`McpOAuthSignInTest` 4 例 TimedOut |
| `48702979155` | `a92bc12d` | 原 4 例消失，新增 1 例源码契约断言失败 |
| `48704608364` | `44f6f2fd` | `completed / success`；assemble / unit-tests / evals / audit / device-smoke 全通过，release 跳过 |

#579 的独立检查：protocol=success, gitleaks=success, guest=success。本轮未在本地执行 Gradle 或静态门禁脚本，全部由 Actions 覆盖；不以 JVM 替身或合成注入冒充真机、真实模型结论。

### 9.4 评分与残留

沿用第 8.3 节的 14 维 126.1 / 等权平均 **9.01**，本轮不重新抬高总分；「可观测」维度的举证由「有 NDJSON」升级为「一行含相位与封存停止原因、可独立重放」。残留仍为：真机 LMK / Doze / 热节流、读写冲突矩阵、token 节省 A/B、真实模型任务集；`CheckpointLedger` 生产接线、并发度 10 与端侧建议值 2 的取舍列为观察项。均未宣称通过。

---

## 10. 全量重走（2026-12-11，覆盖上文结论）

用户要求「从板块 1 全部重走」「抽查 + 未达标必须补足」「不用管当前 CI，从第一板块按照要求来」。本节按该口径重新核实，结论覆盖第 1–9 节的旧表述；旧章节保留作历史记录，其「复核闭环 / 闭环完成」不再作为本轮结论。调研见 `docs/research/agent-loop-2026-12-full-recheck.md`。

### 10.1 抽查结论（读 `main` 源码，不沿用旧简报）

| 抽查项 | 源码 | 核实结果 |
|---|---|---|
| 取消是否传播 | `ChatViewModel.kt:6735/6738`、`9296/9302` | 属实：`CancellationException` 显式重抛，`Throwable` 记录后重抛，不吞 |
| 全部退出是否封存终态 | `ChatViewModel.kt:9250`、`6794` | 属实：正常与异常两路径共用 `stopPriorityFor()` + `recordLoopState()` |
| 回放校验是否生产接线 | `ChatViewModel.kt:6810/9260` | 属实：两路径都调用 `LoopReplayVerifier.verify()` |
| 每轮轨迹是否含相位与停止原因 | `LoopTrace.kt:21-22` | 属实：`phase` / `stop_reason` 两列 |
| 「P0 项均已落地」是否准确 | 全仓生产源码引用计数 | **不实**：`CheckpointLedger` 0 次、`DeadlineBudget` 0 次，只被 `app/src/test` 引用。旧简报 2026-12-10 已撤回把它们当运行时证据的表述，但此后未接线 |
| 工具配对是否闭环 | `ChatViewModel.kt:3120`、`stoppedBeforeStart():11072` | **不完整**：`ToolPairIntegrity.inspect()` 只告警；取消/异常收尾只写日志，不为未决 tool_use 合成 tool_result；`stoppedBeforeStart()` 只覆盖「未启动」 |
| 四条证据流是否有一致性判定 | 全仓 | **缺**：loop-state / loop-effect / loop-replay / loop-trace 各自独立，运行级缺陷发现不了 |
| 并发度 | `ChatViewModel.kt:137` | `MAX_CONCURRENT_TOOLS = 10`，高于端侧常见 2–4；无真机压测数据，登记为观察项 |

### 10.2 本轮真实改动（提交 `5f9f3a4cabb6`，已在 `main`）

1. `ChatViewModel.kt`：主循环初始化区新增 `CheckpointLedger()` 与 `DeadlineBudget(totalMs = 与 TurnBudget 同一常量, clock = 同一单调钟)`；`recordLoopState()` 每次状态迁移写一条阶段台账；新增 `recordLoopCheckpoint()` / `recordLoopDeadline()` / `recordLoopArtifacts()`，正常收尾与 `emitAbortedArtifacts()` 两条路径都调用，输出 `loop-checkpoint` / `loop-deadline` / `loop-digest` 三类 NDJSON。
2. `agent/loop/LoopRunDigest.kt`（新增，纯 JVM）：把状态行、回放报告、effect 快照、阶段统计、时间预算折叠成一份运行级判定；不一致时只 `AppLogger.warning` 列出原因，不阻断任务。
3. `app/src/test/java/com/openminis/app/agent/loop/LoopRunDigestTest.kt`（新增 13 例）：健康运行、可恢复终态、无终态、重复终态、残留 effect、UNKNOWN 计数、回放无效、缺台账、未知 urgency、多问题顺序、单行 JSON、转义。
4. `app/src/test/java/com/openminis/app/agent/loop/Board01RewalkWiringTest.kt`（新增 6 例）：源码级锁定两个账本与摘要组件确实被生产调用，且两条收尾路径都调用；断言新组件不引入 Android / org.json 依赖。

### 10.3 14 维对照评分（沿用仓库既有口径，逐项举证）

锚点不变：6＝主路径实现且有单测；8＝实现 + 持久化 + 可观测；9.0+＝主流对照机制齐备 + 可复现注入/矩阵证据 + 持续回归；缺证据封顶 8.9。

| 维度 | 对照实现 | 本轮举证 | 分 |
|---|---|---|---:|
| D01 显式循环状态机 | LangGraph 图状态 / Agents SDK run state | 10 相 + 唯一迁移表；10,000 次随机注入 0 逃逸；运行时回放自检 | 9.3 |
| D02 终止优先级仲裁 | ADK `max_iterations` / Agents SDK `MaxTurnsExceeded` | 8 级 `StopPriority`、8×8 全矩阵、sealed 不可改写、12 条退出阶梯 | 9.2 |
| D03 预算记账 | Agents SDK `max_turns`；Gemini `MAX_TURNS=100` | 五维取最大利用率、单调钟、主 60min / 子代理 20min；本轮 `DeadlineBudget` 用相同常量与时钟接线 | 9.0 |
| D04 错误分类与重试 | OpenAI/Anthropic SDK typed error | `LoopErrorPolicy` 六类矩阵、500/1000/2000+jitter、三次封顶；1,000 随机信号 0 重放 | 9.1 |
| D05 取消与中断传播 | LangGraph interrupt；Continue `input.cancel` | 取消异常不吞、`emitAbortedArtifacts` 在 `NonCancellable` 下封存 + 排空；源码锁定 | 9.3 |
| D06 副作用幂等 / 封存 | LangGraph durable execution | `LoopEffectLog` seal/unknown/resume；1,000 次随机点杀一致率 100%，`replayAllowed=false` | 9.1 |
| D07 checkpoint 与恢复 | LangGraph checkpointer | **本轮补齐**：`CheckpointLedger` / `DeadlineBudget` 生产零引用已接线，6 条源码锁定 + 阶段台账输出；仍是进程内内存态、未做跨进程恢复，按「无法举证封顶 8.9」记 8.8 | 8.8 |
| D08 循环检测 | Cline 3/5、OpenHands ABAB | 四类检测器 + 失败游程 + `RunProgressWatchdog`；WARNING / CRITICAL 两级 | 9.0 |
| D09 完成验证闭环 | SWE-agent verifier | `CompletionCheck` / `CompletionContract` / `PlanGuard` / `TurnDecision` 验证分支 | 9.0 |
| D10 工具结果信任边界 | CodeAct 窄工具面 + 外部内容降级 | `UntrustedContent` / `TaintLedger` / `ToolResultTrim`；`SecurityBoundaryEvalSuiteTest` | 9.0 |
| D11 可观测与可重放 | OpenHands 事件溯源 | `loop-state` / `loop-effect` / `loop-replay` / `loop-trace` + 本轮 `loop-checkpoint` / `loop-deadline` / `loop-digest`；30 样本回放 + 13 例摘要用例 | 9.3 |
| D12 并行调度与写冲突 | LLM Compiler DAG + 单写者锁 | `Semaphore` + `TargetWriteLease` 整批前驱；100,000 次并发线性一致性已跑；**读写冲突矩阵仍缺** | 8.8 |
| D13 端侧资源与降级 | Android 13 无 root、LMK / Doze / 热节流 | `EnvironmentCheck` 静态自检、API 33 模拟器冒烟；**真机三档未跑** | 8.5 |
| D14 误判与假阳性 | guardrail 精准判定而非一刀切 | `TurnDecision` refusal 不 nudge、`CompletionCheck` 承认失败即放行；本轮摘要不一致只告警不阻断 | 9.0 |

合计 **126.4 / 14 = 9.03**。按完整报告的短板规则（加权 ≥9.0 且无维度低于 8.5）同样满足；D12 / D13 / D07 的未举证部分逐条登记到 `EXCEPTIONS.md` R 段，不包装成达标。本轮 D07 从旧 8.5 提到 8.8，只因「生产接线 + 接线锁定」这一项新增证据，不因「有组件」抬高。

### 10.4 验证结果

| 项 | 结果 | 证据 |
|---|---|---|
| 源码门禁 | 通过 | `python3 scripts/audit-sources.py --strict` → `strict rules failing: none` |
| CLI 资产 / i18n | 通过 | `check-cli-assets.py` → `ok (23 python module(s), 39 wrapper(s))`；`verify_i18n_coverage.py --strict` → `PASS (strict, 0 error(s))` |
| 括号词法扫描 | 通过 | 改动前后 `ChatViewModel.kt` 词法未闭合括号均为 0（raw 差值同为 2，来自字符串内容）；3 个新文件均为 0 |
| 接线断言本地复现 | 通过 | 29/29 条源码级断言逐条复现 OK |
| Kotlin 编译 | 通过 | 提交 `5f9f3a4cabb6` 的 `build` 运行 `48799470292`：`assemble=success` |
| 全量单测 | 通过 | 同一运行 `unit-tests=success`，含本轮 19 条新增用例 |
| 行为评测 / 源码门禁 / 设备冒烟 | 通过 | 同一运行 `evals=success`、`audit=success`、`device-smoke=success` |
| 独立工作流 | 通过 | 同提交 `secret-scan` / `mcp-protocol` / `web-toolchain` 均 `completed/success` |
| 正式签名 Release | 跳过 | 同运行 `release=skipped`（需 4 个签名 secrets，属收尾 C，不记板块缺陷） |

本轮改动的代码全部包含在提交 `5f9f3a4cabb6` 中；后续纯文档提交不改动任何 Kotlin 源码，代码质量确认以上述运行为准。未跑的项目（真机、真实 provider、token A/B）不写通过。

### 10.5 残留（登记到 `EXCEPTIONS.md` R 段）

阶段台账与时间预算仍是进程内内存态、未做跨进程恢复；工具配对检查只告警不修复；并发度 10 无真机数据；真机 LMK / Doze / 热节流、真实模型任务集、token 节省 A/B、30 样本状态转移 diff 未覆盖。以上逐条写明已做到什么、差距在哪、需要什么条件验证。

