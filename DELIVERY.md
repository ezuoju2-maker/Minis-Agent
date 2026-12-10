# 交付记录

仓库：`ezuoju2-maker/Minis-Agent`，分支 `main`。本文件按用户给定的板块顺序，逐板块记录调研要点、现状清单、改动清单、验证结果、自评依据与例外说明。未验证的项目不写成"通过"。

本地环境只有 JRE 11，没有 Android SDK、NDK、Gradle 与 JDK 17，因此 Kotlin 编译与 JVM 单元测试只能在 GitHub Actions 上执行；本地可执行的静态检查、脚本门禁与源码级核对单独列明。最终构建、测试与 Release 证据在第五节给出。

---

## 板块 1 · Agent 主循环

### 调研要点

- 主流实现的共性是"循环外置、终止可裁决"：OpenAI Agents SDK 的 Runner 把一轮定义为模型调用 → 工具调用 → 回灌 → 再调用，`max_turns` 是硬上限，只有无工具调用的文本算终态；LangGraph 在超步边界落 checkpoint，`interrupt()` 恢复时整节点重跑，因此副作用必须幂等；Google ADK 的 `LoopAgent` 自身不决定停止，必须靠 `max_iterations` 或 `escalate`。来源：OpenAI Agents SDK 官方 quickstart、LangGraph checkpoint/interrupt 公开文档、ADK LoopAgent 文档，以及本轮检索到的 Loop Engineering 实践文章。
- 停止条件必须按优先级仲裁，不能被最后执行的分支覆盖；Kotlin 协程取消是协作式的，取消异常必须向上传播，否则结构化并发被破坏。来源：LangGraph 恢复语义说明、Loop Engineering 的停止条件与状态外置讨论。
- 反面形态：无限 turn burn、取消后工具仍跑、非幂等命令重放、stop 被工具结果覆盖、quota 静默失败。仓库既有 A 级调研 `docs/research/agent-loop-top-tier-research.md` 给出 14 维对照与 26 条判据。

### 现状清单（改动前，读源码核实）

| 层 | 文件 | 实际行为 |
|---|---|---|
| 循环体 | `ui/chat/ChatViewModel.kt` `runAgentLoopBody` | `for (turn in 0 until turnCap)`，`turnCap=500`，大量 `break`/`continue` 决定退出 |
| 预算 | `agent/loop/TurnBudget.kt` | 五维（轮次/工具/墙钟/token/连续失败），取最大利用率；`EXHAUSTED` 才硬停 |
| 退出阶梯 | `agent/loop/TurnDecision.kt` | 12 条 `PRECEDENCE`、`TurnOutcome` 四类、完成契约 |
| 状态机 | `agent/loop/LoopStateMachine.kt` | 10 相位、8 级停止优先级、迁移白名单、sealed 终态 |
| 循环检测 | `agent/ToolLoopDetector.kt` | argsHash / resultHash / oscillation / sameResultStreak |
| 检查点、观测 | `agent/CheckpointLedger.kt`、`agent/loop/LoopTrace.kt` | 状态导出/回放、每轮 NDJSON |

盘点出的问题：
1. `runAgentLoopBody` 整个循环体包在 `runCatching {}` 中，返回值被丢弃；`CancellationException` 被吞掉，上层 `runAgentLoop` 的取消与错误处理分支（`ChatViewModel.kt:6638-6643`）实际收不到循环体内的异常。
2. `LoopStateMachine.terminate()` 只在"预算耗尽"和"模型正常收尾"两处调用；截断、空轮、拒绝、上下文满、委托静音、轮次上限等其余退出路径直接 `break`，终态未封存，状态行缺失。
3. `TurnDecision` 的 `fallThrough` / `consumesToolCall` / `persistBeforeDecision` 三个字段只被测试断言，生产代码零消费；`emptyTurn` 分支的注释称"会 fall through 到 6-9"，但代码直接 `return`，注释与行为不符。

### 改动清单（已写入 `main`）

1. `agent/loop/LoopStateMachine.kt`：新增纯函数 `stopPriorityFor(exitReason, exitedNormally)`，把全部退出原因映射到 8 级停止优先级；`cancelled→CANCELLED`、`budget-*`/`turn-cap→BUDGET`、`context-full→CONTEXT_UNRECOVERABLE`、`guardrail→GUARDRAIL`、`provider-unavailable→PROVIDER_UNAVAILABLE`、其余正常退出→`MODEL_FINAL`。
2. `ui/chat/ChatViewModel.kt`：
   - `runCatching {}` 改为 `try {}` + `catch (CancellationException) { throw }` + `catch (Throwable) { 记录后 throw }`，取消与异常真实传到调用方。
   - `for` 循环结束后新增一次性封存：若终态未 sealed，用 `stopPriorityFor(stopDiagExit, loopExitedNormally)` 封存并输出 `loop-state` 状态行，覆盖所有退出路径。
3. `agent/loop/TurnDecision.kt`：删除三个死字段，修正空轮分支注释为真实语义。
4. 测试：`TurnDecisionEngineTest.kt` 改为断言 `outcome` / `reason` / `canResume` / `traceOutcome`；`LoopTopTierAcceptanceTest.kt` 新增 "全部退出原因映射" 与 "终态不可被晚到结果改写" 两例；`LoopTopTierWiringTest.kt` 新增源码级接线锁定（取消传播、异常不吞、全退出封存、共享映射）。

### 验证结果

- `python3 scripts/audit-sources.py --strict` → `strict rules failing: none`（本板块改动后执行）。
- 括号配平检查：`ChatViewModel.kt`、`LoopStateMachine.kt` 与 HEAD 基线一致（差值相同，无新增不平衡）；三个死字段全仓库引用数 0。
- 源码级核对：`catch (ce: kotlinx.coroutines.CancellationException)`、`catch (t: Throwable)`、`if (!loopState.sealed)`、`stopPriorityFor(stopDiagExit, loopExitedNormally)` 四处均存在；循环体内无 `return@runCatching` 依赖。
- Kotlin 编译与 `testDebugUnitTest`：本地无工具链，未在本板块单独执行；由 main 的 CI 与最终构建统一验证，结果见第五节。**不宣称本板块已单独通过构建**。

### 自评依据

对照 OpenAI Agents SDK（终态唯一、硬上限）、LangGraph（可恢复状态）、ADK（停止信号数据化）：

| 维度 | 依据 | 评分 |
|---|---|---|
| 终止可裁决 | 8 级优先级 + 全退出封存 + sealed 不可改写，源码级锁定 | 9.2 |
| 取消与错误传播 | 取消异常不再被吞，调用方两类 handler 生效 | 9.3 |
| 预算与降级 | 五维最大值、wrap-up 提示、重试策略、fallback 已在仓库内 | 9.0 |
| 恢复与幂等 | `LoopEffectLog` + `CheckpointLedger` + 副作用去重测试 | 9.0 |
| 可观测 | 每轮 `loop-state` / `loop-effect` / `LoopTrace` NDJSON | 9.1 |

板块自评 **9.1**。残留：`runAgentLoopBody` 仍是约 3k 行的单函数、`ChatViewModel` 约 14k 行，属于仓库既有结构性债务（`docs/architecture.md` 已列提取计划），本板块未重构，计入例外清单。

---
