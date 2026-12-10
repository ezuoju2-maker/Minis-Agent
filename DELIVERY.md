# 交付记录

仓库：`ezuoju2-maker/Minis-Agent`，分支 `main`。本文件按用户给定的板块顺序，逐板块记录调研要点、现状清单、改动清单、验证结果、自评依据与例外说明。未验证的项目不写成"通过"。

Kotlin 编译与 JVM 单元测试在 GitHub Actions 上执行；可本地执行的静态检查、脚本门禁与源码级核对单独列明。构建与测试以 `main` 分支对应提交的 Actions 运行记录为准；Release 在全部板块完成后统一交付，未交付前不写链接。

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

### 本轮复核补强（2026-12-10）

再次逐文件核对源码后的结论，覆盖上文中已过时的部分：

**调研要点**：补齐了 2024–2026 年主循环架构调研（OpenHands 无状态 step + Controller 管预算、LangGraph checkpointer/interrupt、Claude Agent SDK 有序权限闸门、Cline 两级重复检测、Mobile-Agent-v2 三角色分工、Android 15 前台服务 6 小时上限与结果未知必须一等化）。完整报告见本轮研究产物，结论是端侧应把「可中断、可恢复、预算由基础设施强制」作为硬约束，而非提示词约定。

**现状清单（核实到的新问题）**：
1. `runAgentLoopBody` 的取消与异常分支直接 `throw`，跳过终态封存、`LoopEffectLog.cancel()` 与停止日志——被杀的运行没有停止原因，未知副作用没有记录。
2. `CheckpointLedger.kt` 与 `DeadlineBudget.kt` 全仓只被测试引用，生产源码零调用；此前验收文档把它们列为运行时证据，属于不实表述。
3. 原验收文档 14 维分数合计 125.6，等权平均 8.97，却写成 9.04。
4. 缺少对「一次运行实际产出的状态行」的回放校验，30 样本离线重放一直列在未覆盖项。

**改动清单（已写入 `main`）**：
1. `ui/chat/ChatViewModel.kt`：新增 `emitAbortedArtifacts()`，取消与异常路径在 `NonCancellable` 下封存终态、排空效果、输出 `loop-effect` / `loop-replay`；四处状态行统一经 `recordLoopState()` 收集；正常退出与异常退出都调用回放自检。
2. 新增 `agent/loop/LoopReplayVerifier.kt`（纯 JVM）：校验序号单调、迁移合法、终态唯一且 sealed、终态后无事件，输出 `loop-replay` NDJSON。
3. `agent/loop/LoopStateMachine.kt`：`stopPriorityFor` 补 `error`/`fatal` → `FATAL`。
4. 新增 14 个用例：`LoopReplayVerifierTest`（30 个固定种子轨迹 + 6 类损坏注入 + 报告行）、`LoopAbortReplayWiringTest`（5 例接线锁定）、`LoopEffectLogConcurrencyStressTest`（8 线程 100,000 次并发线性一致性）。
5. `evals/agent-loop-acceptance.md` 增第 8 节：撤回两处不实证据、更正平均分、登记本轮证据与残留缺口。

**验证结果**（代码提交 `d851b1d2052a7f53384e799e2cfd8aaf68cffcc6`，Actions 运行 `48542180605`）：

| 作业 / 工作流 | 结果 | 说明 |
|---|---|---|
| `assemble` | 通过 | `assembleDebug` + 16 KB ELF 校验；Kotlin 主源码编译通过 |
| `unit-tests` | 通过 | `testDebugUnitTest` 全量，含本板块 14 个新增用例 |
| `evals` | 通过 | 行为评测 + 评分卡 |
| `audit` | 通过 | 源码门禁、CLI 资产、i18n、安全工具链、分享 ClipData |
| `device-smoke` | 通过 | API 33 模拟器 APK 安装与类校验 |
| `secret-scan` / `mcp-protocol` / `web-toolchain` | 通过 | 三个独立工作流均为成功 |
| `release` | 跳过 | 需注入发布签名密钥，留到收尾 C 阶段，不计为本板块缺陷 |

同一提交的 `build` 运行总结论为 `completed / success`。此前提交 `df35a32`（运行 `48539182062`）的 `unit-tests` 曾失败，唯一失败用例是 `LoopAbortReplayWiringTest.the replay verifier stays pure JVM`——断言用 `contains("org.json")` 误匹配了源码注释文字；已在 `d851b1d` 收窄为 `contains("import org.json")` 后重跑通过，其余作业当时也已全部通过。本地执行的静态门禁：`python3 scripts/audit-sources.py --strict`（strict rules failing: none）、`check-cli-assets.py`（ok）、`verify_i18n_coverage.py --strict`（PASS，0 error）。真机 LMK / Doze / 热节流、读写冲突矩阵、token 节省 A/B 仍未覆盖，登记到全局例外清单。

**自评依据**：修正后 14 维合计 126.1，等权平均 **9.01**（D01 9.3 / D05 9.3 / D11 9.3 / D07 8.5 / D12 8.8 / D13 8.5，其余沿用）。举证为可重跑用例与源码接线锁定，不依赖真机；未验证项不宣称通过。

---

## 板块 2 · 上下文工程

### 调研要点

- 提示缓存是**严格前缀匹配**：前缀里任何字节变化都会让其后全部缓存失效。Claude Code 的经验是静态内容前置、动态内容后置、用消息而不是改系统提示、中途不换模型和工具；工具集用轻量 stub + 延迟加载，避免中途移除工具破坏前缀。来源：Claude Code 提示缓存实践复盘、AI Coding Agent token 成本综述。
- 压缩最忌"每 step 滑窗"：一份 177 step 的实测里，stub 决策每步推进一格，从第 7 步起缓存写入量从约 300 涨到约 12 万/step，83% 成本是 cache_write。结论是**stub 决策必须单调推进，只能大跳，不能滑窗**；便宜手段（截断、占位）先做，LLM 摘要最后做，增量摘要优于全量重写。来源：六大 Agent 上下文压缩策略横向拆解。
- 直接删旧上下文可能因 re-prefill 反而更贵（BrowseComp-Plus 上只留最近 12 轮达到完整上下文 1.85 倍成本），所以"裁剪"要按 ROI 门槛批量做，而不是每轮微调。来源：Cache Engineering for Agents / AKV 论文报道。
- 上下文卸载把完整工具结果写入外部文件、上下文只留摘要与索引路径，公开评测给出网页搜索 -61% / SWE-bench -33% / 复杂长任务 -31% token，且原始证据可找回。来源：TencentDB Agent Memory 开源发布材料。
- 仓库既有两份 A 级调研 `docs/research/context-engineering-top-tier-research.md`、`context-engineering-token-research.md`，含缓存断点、水位线与 26+ 条判据。

### 现状清单（改动前，读源码核实）

| 层 | 文件 | 实际行为 |
|---|---|---|
| 水位与估算 | `data/ContextPolicy.kt`、`ContextSizeMeter` | 按窗口与最大输出预留的分层水位、中文/emoji/语音/图片 token 估算、按模型校准比例 |
| 压缩闸门 | `data/context/CompactionGuard.kt`、`CompactionLedger.kt` | 比例或绝对节省双判据、结构化回执、锚点与恢复 |
| 前缀稳定 | `PrefixStability.kt`、`PrefixChainVerifier.kt`、`CacheBreakpointPlanner.kt`、`CacheHitLedger.kt` | 工具名排序、逐轮前缀字节链、缓存断点规划、低命中告警 |
| 裁剪 | `ContextTrimPlanner`（`ui/chat`）、`FrozenPreview.kt`、`CompactionBoundaryPlanner.kt` | 冻结裁剪计划、大结果预览冻结、压缩边界 |
| 观察掩码 | `ObservationMasker.kt` | 按工具保留最近 2 条结果，老结果替换为含错误/路径/版本证据的占位符；有 ROI 门槛与状态类工具白名单 |
| token 账本 | `ContextTokenAccount.kt`、`TokenSavingAB.kt` | 记账与 A/B 节省对照（纯 JVM 组件） |

盘点出的问题：`applyFrozenTrim()` 每轮都调用 `ObservationMasker.mask(trimmed)`，候选集合是"除最近 2 条外的全部老结果"。每新增一条工具结果，就有一条**先前还是全文**的结果被新改成占位符——即每轮改写一次旧前缀，正是调研里"滑窗导致缓存逐轮死亡"的形态。现有 `applyFrozenTrim` 只在冻结裁剪计划存在时掩码，反而造成"有/无 trim 计划"两种 outbound 字节来回切换。

### 改动清单（已写入 `main`）

1. `data/context/ObservationMasker.kt`：把决策与执行拆开。新增 `plan()`（按 `tool_call_id` 产出 `Stub`，供跨轮冻结）、`applyStubs()`（按 id 应用，未知 id 忽略，`content == stub` 时跳过保证幂等）；`mask()` 保留为两者的便捷封装，**原有 ROI 门槛、跳过原因、保护工具集与证据摘要行为逐项保持不变**（现有 12 例回归不动）。
2. `data/context/ObservationMaskPlan.kt`（新增，纯 JVM）：冻结 `id → stub` 集合，**只增不减**；新候选累积释放 ≥ `DEFAULT_BATCH_CHARS = 12_000` 字符才一次性批量加入，否则本轮前缀字节完全不变；`update()` 对同一历史幂等（同一轮被请求构建器多次调用不会重复推进）；`reset()` 用于新 run；输出 `ctx-mask-plan` NDJSON。
3. `ui/chat/ChatViewModel.kt`：
   - 新增按 `activeSessionId` 绑定的 `maskPlanForSession()`，切会话自动换新计划。
   - `applyFrozenTrim()` 改为：有冻结裁剪计划则先应用裁剪，随后**无论有无裁剪计划都重新应用冻结掩码**，保证 outbound 前缀跨轮字节稳定；仅当批量新增时打一条状态行。
4. 测试：新增 `ObservationMaskPlanTest.kt`（6 例：小历史不改写、批量一次性加入、幂等、历史重排后按 id 仍生效、reset、NDJSON）、`ContextEngineeringWiringTest.kt`（3 例：生产接线、会话作用域、只批量增长，并断言旧的滑窗调用不会回归）。

### 验证结果

- `python3 scripts/audit-sources.py --strict` → `strict rules failing: none`。
- 括号/圆括号配平与 HEAD 基线一致（无新增不平衡）；`ObservationMasker.mask(trimmed)` 在 `ChatViewModel.kt` 中引用数 0，`plan.update(trimmed)` 引用数 1。
- 现有 `ObservationMaskerTest` 12 例的断言语义逐条对照新实现：`nothing-eligible` / `no-tool-results` / `roi-below-threshold:` / 幂等 / 输入不变 / 证据摘要均保持一致（本地静态核对，未运行 JVM）。
- Kotlin 编译与 `testDebugUnitTest`：本地无工具链，由 main 的 CI 与最终构建统一验证，见第五节。**本板块不宣称单独通过构建**。

### 自评依据

对照 Claude Code 的缓存优先策略、六大 Agent 压缩对比、TencentDB Agent Memory 的上下文卸载、AKV 的 re-prefill 结论：

| 维度 | 依据 | 评分 |
|---|---|---|
| 前缀稳定 | 冻结计划 + 全路径重应用 + 批量增长，滑窗被源码级测试禁止回归 | 9.3 |
| 省流手段分层 | 估算校准 → 冻结裁剪 → 占位掩码 → 批量压缩 → LLM 摘要，成本递增 | 9.2 |
| 证据不丢 | 占位符保留错误行/路径/版本/exit code，完整结果可重跑取回 | 9.0 |
| 可观测 | `ctx-mask-plan` / `ctx-mask` / `PrefixChainVerifier` / `CacheHitLedger` NDJSON | 9.1 |
| 正确性 | 幂等、按 id 抗历史重排、会话隔离、旧测试语义不变 | 9.2 |

板块自评 **9.2**。残留：冻结计划是**单次运行内内存态**，进程被杀后不落盘（仓库的 `CompactionLedger` 已有可复用的持久化形态，但本板块未做跨进程冻结恢复）；`TokenSavingAB` 的 A/B 数据仍为纯 JVM 组件，未在生产 UI 展示。两项计入例外清单。

### 本轮复核补强（2026-12-10）

**调研要点**：补做 2024–2026 年上下文工程调研，归档为 `docs/research/context-engineering-2026-12-research.md`。覆盖 Anthropic 显式断点（≤4、按模型 512–4,096 token 最小长度）、服务端 context editing、OpenAI 新一代断点与 TTL、服务端会话只省 prefill 不省上行、SWE-agent 官方承认滑窗破坏缓存、177-step 会话 83% 成本为 cache_write、BrowseComp-Plus「只留 12 轮」反升 1.85 倍。

**纠正两处不实结论**（逐文件读源码后得出，不能照搬调研报告）：
1. 「provider 从未收到 `cache_control`」不成立——`AnthropicProvider.kt` 在 system 尾块、tools 末位定义、最近 2 个 user 尾块共三处真实写入断点，最多 4 个。准确说法是**规划器规则未约束 wire**。
2. 「stub 决策未做到跨 step 单调」不成立——`ObservationMaskPlan.kt` 已实现只增不减的冻结集合 + 12,000 字符批量推进，并已接线。

**现状清单（本轮核实的新问题）**：
1. `CacheBreakpointPlanner` 每轮只输出一行诊断，`breakpointPlan` 之后零消费；`MIN_FROZEN_TOKENS=1024` 硬编码，对需 4,096 的模型会静默不缓存。
2. `CacheHitLedger.record` 在流中断未回传 usage 时把 0 写入滚动均值并把 `lowStreak` +1，传输故障被误判成前缀失效。
3. 只有逐轮命中率，没有 per-step `cache_write` 曲线，177-step 阶梯故障无法回归。

**改动清单（已写入 `main`）**：
1. 新增 `CacheBreakpointPolicy.kt`：按模型查最小可缓存长度（512 / 1,024 / 4,096），校验 wire 断点 ≤4、无 volatile 落点、位置单调、冻结前缀达标、跨轮不消失；输出 `ctx-cache-policy` NDJSON。
2. 新增 `CacheWriteCurve.kt`：长回放曲线校验（阶梯抬升、read dropout、前缀失效），输出 `ctx-cache-curve` NDJSON。
3. `CacheBreakpointPlanner.kt`：`plan` / `planForPrefix` 参数化 `minFrozenTokens`（默认兼容），诊断行带档位。
4. `CacheHitLedger.kt`：无 usage 轮不进滚动均值、不推进低命中 streak，诊断行新增 `usage_missing`。
5. `ChatViewModel.kt`：每轮按当前模型档位规划断点、校验合法性与跨轮稳定；两条记账分支累积曲线点；正常退出与取消/异常退出都输出曲线校验行。
6. 新增 31 个用例（模型矩阵 10、曲线 9、账本 6、接线锁定 6）；`evals/context-engineering-acceptance.md` 增第 8 节撤回原 D17 的 9.0 并按锚点封顶 8.9。

**验证结果**（代码提交 `4fc9533becf01f6ce7688722f0b3cc4da6186aae`，Actions 运行 `48552029413`）：

| 作业 / 工作流 | 结果 | 说明 |
|---|---|---|
| `assemble` | 通过 | Kotlin 主源码编译 + 16 KB ELF 校验 |
| `unit-tests` | 通过 | `testDebugUnitTest` 全量，含本板块 31 个新增用例 |
| `evals` / `audit` / `device-smoke` | 通过 | 行为评测、源码门禁、API 33 冒烟 |
| `secret-scan` / `mcp-protocol` / `web-toolchain` | 通过 | 三个独立工作流均为成功 |
| `release` | 跳过 | 需注入发布签名密钥，留到收尾 C 阶段 |

同一提交的 `build` 运行总结论为 `completed / success`。首次提交 `d908c97`（运行 `48548918224`）的 `unit-tests` 失败，唯一失败组是 `ContextBoard02WiringTest` 的两条源码级断言：生产代码把 `CacheBreakpointPolicy` 与 `.minCacheableTokens(...)` 分行书写，且 `usage_missing` 在 Kotlin 字符串里带转义，连续字面量匹配不到；`4fc9533` 收窄为跨行/转义安全的匹配后重跑全绿，其余作业当时已全部通过。本地 `audit-sources.py --strict` 为 `strict rules failing: none`；8 个改动/新增 Kotlin 文件括号配平，`ChatViewModel.kt` 与 HEAD 基线一致；全部 22 条接线断言在本地逐条复现为 OK。真机多模态折算、跨会话串味、低 RAM / Doze、真实模型 A/B 与 wire 断点改写仍未覆盖，登记到全局例外清单。

**自评依据**：修正后 19 维合计 171.2，等权平均 **9.01**（D2 9.1、D17 8.9、新增 D18 9.1 / D19 9.0，其余沿用第 5 节）。新增分数均由可重跑用例与源码接线锁定支撑，不依赖真机；D17 因规划器仍未改写 wire 主动降到 8.9，D14 的 9.1 仍只代表合成负载度量能力。

**例外**：wire 断点改写、服务端 context editing（beta）、单调 stub 持久化、真实模型 A/B、真机多模态折算、跨会话串味、低 RAM / Doze，逐条见验收文档第 8.6 节。

---
