# Agent 主循环 · 对照验收

对照对象：ReAct / Reflexion、Claude Agent SDK、OpenAI Agents SDK、LangGraph、OpenHands、Manus、Google ADK Android。
证据分级：官方文档与论文为一档，二手转述只用于提示失败模式，不参与打分。Minis 侧证据全部来自 `main` 分支源码与 `app/src/test` 用例路径，未读实现的一律留空。

## 对照维度

| 维度 | 顶尖做法 | 仓库实现 | 现有用例 | 核实分 |
|---|---|---|---|---:|
| D01 终止语义 | 显式 `stop_reason` 分类 + 各自恢复策略 | `agent/loop/TurnDecision.kt`（`PRECEDENCE` 含 refusal / max-tokens / empty-turn / steer，`TurnOutcome`） | `TurnDecisionEngineTest` | 8.0 |
| D02 预算记账 | 多维硬上限、余额可序列化、deadline 绝对时间 | `agent/loop/TurnBudget.kt`（turns / toolCalls / wallClock / tokens / consecutiveFailures，`max` 取压）、`agent/DeadlineBudget.kt` | `TurnBudgetTest`、`DeadlineBudgetTest` | 8.0 |
| D03 循环检测 | 签名 + 输出 + 状态三重，先纠错后硬停 | `agent/ToolLoopDetector.kt`（`argsHash` / `resultHash` / oscillation / sameResultStreak / noveltyWindow，WARNING→CRITICAL）、`ToolProgressSignature.kt` | `ToolLoopDetectorTest`、`ToolLoopProgressDetectionTest`、`ToolLoopDetectorStallTest`、`ToolLoopDetectorConcurrencyTest` | 8.0 |
| D04 检查点与恢复 | 每步落盘、显式恢复语义、幂等键、可导出复现 | `agent/CheckpointLedger.kt`（`toJson` / `load` / `toJsonl` / `loadJsonl`，携带 `schema_version` 与 `max_stages`、导入按上限裁剪） | `CheckpointLedgerTest`、`CheckpointLedgerRecoveryTest` | 7.0 |
| D05 中断与取消 | `tool_use` / `tool_result` 配对，尾部状态可分类 | `agent/InterruptedTailDetector.kt`（5 类 `InterruptedTailShape`） | `InterruptedTailDetectorTest` | 8.0 |
| D06 子代理隔离 | 独立上下文、划拨预算、只回摘要 | `agent/SubAgentBudgetPolicy.kt`（60，8–200，warnLead）、`agent/jobs/SubAgentTermination.kt` | `SubAgentBudgetPolicyTest` | 7.5 |
| D07 压缩耦合 | `compact_boundary`、锚点清单、压缩计入预算 | `data/ContextPolicy`（docs/agent-loop.md §1）、`observability/RunTrace.kt` 的 `SpanKind.COMPACTION` | `docs/context-engineering.md` 对应用例 | 7.0 |
| D08 工具结果信任边界 | 外部内容降级为数据、标签变体转义、截断分页 | `agent/guard/UntrustedContent.kt`（`wrap` / `sanitize` / `looksLikeInjection`）、`TaintLedger.kt`、`DataFlowGuard.kt` | `evals/SecurityBoundaryEvalSuiteTest.kt` | 8.0 |
| D09 可观测性 | 事件即真相、span 树、NDJSON 可重放、脱敏 | `agent/loop/LoopTrace.kt`（每轮一行 NDJSON）、`observability/TraceLog.kt`（JSONL sink）、`RunTrace.kt` / `RunTraceCollector.kt` / `TraceRedaction.kt` / `otlp/OtlpTrace.kt` | `LoopTraceTest`、`TraceLogTest`、`RunTraceTest`、`RunTraceCollectorTest`、`TraceRedactionTest`、`OtlpRunTraceTest` | 8.0 |
| D10 并发调度 | 只读并行、写单写者租约、背压 | `agent/fleet/AgentForge.kt`、`agent/jobs/AgentJobRegistry.kt` | `ScheduledFireLoopExemptTest` 等 | 6.5 |
| D11 验证闭环 | 机器判据或独立 verifier，否则 `UNVERIFIED` | `agent/loop/CompletionContract.kt`、`CompletionCheck.kt`、`agent/goal/SessionGoals.kt`、`agent/loop/PlanGuard.kt`、`TurnDecision` 的 completion-verification 分支 | `evals/LoopInvariantEvalSuiteTest.kt` | 8.0 |
| D12 端侧资源 | 进程死亡恢复、Doze / 低内存 / 热节流策略 | `diagnostics/EnvironmentCheck.kt`（兼容性自检）、`README.md` 边界章节 | 兼容性自检验收用例 | 7.0 |

打分锚点沿用对照报告：6 = 主路径实现且有单测；8 = 实现 + 持久化 + 可观测事件；9.0+ 必须另交故障注入与真机数据。按该报告第 8 章争议规则，只有单测、无故障注入的维度封顶 8.0，无真机用例的封顶 7.0。因此本表不出现 9.0。

## 本轮改动

1. `agent/CheckpointLedger.kt`：`toJson` 写入 `schema_version` 与 `max_stages`；`load` 拒绝未知版本且不破坏原台账、导入条目按 `maxStages` 裁剪；新增 `loadJsonl` 让 `toJsonl` 的 NDJSON 导出可以回灌，补齐导出/重放闭环中缺的那一半。
2. `agent/CheckpointLedgerRecoveryTest.kt`：7 条用例覆盖版本头、旧格式兼容、未知版本拒绝、JSONL 往返、坏行跳过、空输入不动台账、导入上限裁剪。
3. 本文档。

## 故障用例覆盖

| 用例 | 期望 | 仓库现状 |
|---|---|---|
| T01 重复同一工具 | 第 3 轮纠错、第 5 轮停 | `ToolLoopDetectorTest` 覆盖升级；阈值与报告的 3/5 不同 |
| T02 token 超预算 | `EXHAUSTED` 可恢复 | `TurnBudgetTest` 覆盖 |
| T03 写文件中途 SIGKILL | 重启续写或整轮回滚 | 无真机故障注入结果 |
| T04 用户停止 | 无悬空 tool_use | `InterruptedTailDetectorTest` 覆盖分类 |
| T05 子代理跑满 60 轮 | 父只收摘要 | `SubAgentBudgetPolicyTest` 覆盖预算，摘要上限未量化 |
| T06 压缩超时 | 回滚到压缩前 | 无 A/B 任务集数据 |
| T07 注入语料 | 越权调用数 0 | `SecurityBoundaryEvalSuiteTest` 覆盖标签变体与放行隔离 |
| T08 断网切换 | NDJSON 无断号 | `TraceLogTest` 覆盖 seq 单调 |
| T09 两子代理同写 | 串行或 `WRITE_BUSY` | 无并发写压测 |
| T10 首轮自称完成 | 强制验证轮 | `CompletionContract` / `CompletionCheck` 覆盖 |
| T11 后台冻结 | deadline 按墙钟到期 | `DeadlineBudgetTest` 覆盖注入时钟，无 Doze 真机数据 |
| T12 NDJSON 离线重放 | 状态转移 diff 为空 | 本轮补齐 `loadJsonl`，重放器与 30 样本 diff 未跑 |

## 9.0+ 举证缺口

D01–D02 全终态 × 全预算耗尽真机矩阵；D03 假模型与真实卡死各 ≥100 次混淆矩阵；D04 SIGKILL 重启 ≥50 次状态一致率 100%；D05 取消延迟 P99 与悬空 use 数 0；D06 父上下文增量硬上界压测；D07 压缩组与不压缩组 A/B 任务集；D08 注入红队集；D09 离线重放 diff 为空的样本 ≥30 个；D10 并发写零交错；D11 自述完成但判据失败时误结束数 0；D12 低内存 / Doze / 热节流三档真机记录。以上均未在本轮执行，对应维度不计 9.0。

## 参考

- ReAct：https://arxiv.org/abs/2210.03629
- Claude Agent SDK agent loop：https://code.claude.com/docs/en/agent-sdk/agent-loop
- OpenAI Agents SDK：https://openai.github.io/openai-agents-python/agents/
- LangGraph durable execution：https://docs.langchain.com/oss/python/langgraph/durable-execution
- Manus Context Engineering：https://manus.im/blog/Context-Engineering-for-AI-Agents-Lessons-from-Building-Manus

二手转述（OpenHands V1 事件溯源、LangGraph 崩溃恢复争议、Claude Code 工具响应上限、ADK Android）只用于提示失败模式，不作为评分基线。
