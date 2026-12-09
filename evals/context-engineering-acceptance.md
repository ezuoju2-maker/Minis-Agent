# 上下文工程 · 对照验收

对照对象：Claude Agent SDK / Claude Code、Manus、OpenHands、SWE-agent、LangGraph、Letta、Anthropic / OpenAI / Gemini prompt caching、UT Austin 压缩策略实测、Lost in the Middle、Android 内存管理文档。
证据分级：A 级（官方文档 / 论文 / 开源仓库）可作评分基线；B 级（Manus 作者自述、PreCompact 第三方整理）只作设计依据；C 级不进入基线。Minis 侧证据全部来自 `main` 分支源码与 `app/src/test` 用例路径。

## 现状清单（读源码核实）

| 层 | 实现 | 核实到的具体行为 |
|---|---|---|
| 计量 | `data/ContextPolicy.kt` / `ContextSizeMeter` | 按字符类估算、wire escape 折算、`audioTokens` 按容器码率折时长 ×32 token/s、`imageTokens`；`PER_MESSAGE_OVERHEAD=8` |
| 分级 | `ContextPolicy.forContextWindow` / `AdaptiveCompactionThreshold` | 按窗口分 4 档；`MIN_TRIGGER=4_000`；reserve = `SUMMARY_RESERVE=20_000 + SAFETY_MARGIN=13_000 + maxOutput`；`MAX_RATIO=0.95`；`inLoopStep` 五分支 |
| 账本 | `data/context/ContextLedger.kt` | fixed / prompt / reply / reasoning / args / results / images / audio 八段 |
| 截断 | `tools/ToolResultTrim.kt` | head + tail + important lines；默认 240 行 / 24,000 字符；错误行匹配中英模式；`noticeWithSpill` 给取回路径 |
| 溢出 | `data/ContextOffload.kt` | `/var/minis/offloads/tools`，`stub` 回传 token 数、字节数与 linux 路径 |
| 去重 | `tools/ToolResultCache.kt`、`data/context/ToolPairIntegrity.kt` | 重复只读调用回短指针；工具调用与结果配对 |
| 守卫 | `data/context/CompactionGuard.kt` | 比例 0.75 / 硬线 0.95 / 绝对节省 4,000 三档判据 |
| 前缀 | `data/context/PrefixStability.kt`、`CacheHitLedger.kt` | 工具按名排序、canonical + FNV-1a 指纹、volatile 扫描、`compare` 首个差异位；`hit_rate = cache_read/(input+read+write)`，3 连低告警 |
| 压力 | `data/context/ContextPressure.kt` | 55% / 70% / 85% 三档收紧到 75% / 55% / 40%，错误结果不收紧 |
| 遮蔽 | `data/context/ObservationMasker.kt` | `keepLast=2`、`minSavedChars=4,000`、`evidenceDigest` 六条证据行、受保护工具白名单 |
| 约束 | `data/context/ConstraintPin.kt` | 只从对话文本提取约束、校验摘要、回注丢失项，幂等 |
| 记忆 | `memory/retrieval/MemoryRetrieval.kt`、`HybridMemoryIndex.kt` | recency（30 天半衰期）× relevance（IDF 覆盖 + 短语）× importance；RRF `k=60`；golden set 评 recall@k / MRR |
| 可观测 | `agent/loop/LoopTrace.kt`、`observability/TraceLog.kt`、`RunTrace.kt` | 每轮 NDJSON、JSONL sink、span 树含 `COMPACTION` |

既有单测（部分）：`CompactBudgetTest`、`CompactDividerPlacementTest`、`CompactFallbackDecisionTest`、`CompactSplitPredicateTest`、`CompactToolPairingTest`、`CompactionDecisionTest`、`ContextMeasureOutboundTest`、`ContextOverflowGuardTest`、`ContextPolicyOutputBudgetTest`、`ContextPolicyUserCapTest`、`ContextWireFramingTest`、`DynamicMaxTokensTest`、`ExhaustedCompactionAbsenceTest`、`InLoopContextPolicyTest`、`AdaptiveCompactionThresholdTest`、`CacheHitLedgerTest`、`CompactionGuardTest`、`ConstraintPinTest`、`ContextLedgerTest`、`ContextPressureTest`、`ContextWiringTest`、`ObservationMaskerTest`、`PrefixStabilityTest`、`ToolPairIntegrityTest`、`MemoryRetrievalTest`、`MemoryHybridRrfTest`。

## 14 维对照评分

评分锚点沿用调研报告：0–3 无机制或破坏正确性；4–6 有机制但不可观测；7–8 有结构化字段且有单测；9–10 必须同时交 token 账本、≥30 任务 ×3 重复的 A/B 任务集、离线重放 diff。缺任一项封顶 8.0。本轮未跑这三项，故不出现 9.0。

| 维度 | 顶尖做法 | 仓库实现与用例 | 核实分 |
|---|---|---|---:|
| 1 压缩可恢复性 | URL/路径锚点 + full/compact 双表示 | `ContextOffload.stub` 给路径，缺 sha256 / byte 区间 / reopen 校验；本轮新增 `CompactionAnchor` 契约与 7 例校验，尚未接入 `stub` 与 `<external_content>` | 6.5 |
| 2 压缩触发与深度 | 阈值触发 + 先清后摘 | `ContextPolicy` 四档 + `AdaptiveCompactionThreshold` reserve 制；`InLoopContextPolicyTest`、`AdaptiveCompactionThresholdTest` | 8.0 |
| 3 压缩事件可观测 | `compact_boundary` + pre/post/trigger/status/raw_event_ref | 本轮 `CompactionEvent` 全字段 + `CompactionGuard` 接线 + `CompactionWiringTest` 锁定；`started` 阶段与落盘 `raw_event_ref` 未接主循环 | 7.0 |
| 4 前缀与 KV 稳定 | 确定性序列化、掩码不删工具 | `PrefixStability` 排序/指纹/volatile、`CacheHitLedger` 诊断、`ContextWiringTest` 逐行锁定 | 8.0 |
| 5 工具结果溢出 | 成功 30k 内联给路径 / 失败 10k 头尾不给路径 | `ToolResultTrim` 头尾 + 错误行 + `noticeWithSpill`；成功/失败分级与 64 MiB 截断未核实 | 7.5 |
| 6 历史去重与增量回灌 | 只回增量、AI/Tool 成对 | `ToolResultCache`、`ToolPairIntegrity`、`CompactToolPairingTest` | 7.0 |
| 7 分层记忆 | Block / File / Archival 三级 | `MemoryRetrieval`、`HybridMemoryIndex`、`MemoryFactRepository`、golden 用例 | 8.0 |
| 8 目标复述抗漂移 | todo.md 复述到末端 ≤200 token | `SessionGoals`、`PlanGuard`、nudge 注入；固定位置与长度上限未核实、无 40 轮 A/B | 6.5 |
| 9 失败证据保留 | 保留失败命令、退出码、stderr 尾 | `ObservationMasker.evidenceDigest`、`CompletionCheck`、本轮 `failedAttempts` 契约 | 7.5 |
| 10 压缩失败安全 | COW：先落盘后提交，失败不伪造摘要 | 本轮 `begin`/`commit`/`abort`/`recover` + 4 例；主循环 `started` 接线与 kill -9 恢复未跑 | 7.0 |
| 11 多模态折算入账 | 图像 `w*h/750`、音频按 token 计 | `audioTokens`（32/s 按容器码率）、`imageTokens`、`ContextLedger` audio 段、`VoiceModalityInferenceGuardTest` | 8.0 |
| 12 子代理隔离 | 独立窗口只回 ≤512 token 摘要 | `SubAgentBudgetPolicy`（60，8–200），回传体上限未量化、无 A/B 净收益 | 6.5 |
| 13 预算与退出 | 五维预算 + 结构化终态 | `TurnBudget` 五维、`TurnDecision` 12 分支（板块 1 已核） | 8.0 |
| 14 端侧资源与恢复 | KV 字节上限、日志定额、进程死亡恢复 | `EnvironmentCheck` 兼容性自检、日志 64 MB、API 33 模拟器冒烟；单 RUN 8 MB / KV 上限 / 低 RAM 压测未核实 | 6.5 |

## 本轮改动

1. `data/context/CompactionLedger.kt`（新增）：`CompactionAnchorKind` / `CompactionAnchor`（sha256、byte 区间、mime、token 估算与导入校验）、`CompactionStatus` / `CompactionTrigger` / `CompactionStrategy`、`CompactionEvent`（pre/post tokens、trigger、strategy、status、duration、raw_event_ref、summary_sha256、anchors、failed_attempts、schema_version）、`CompactionLedger`（begin / commit / abort / recover 的 copy-on-write 语义、reopenSummary、account、toJsonl / loadJsonl 导出重放）、`CompactionReceipts` 进程级落账入口。
2. `data/context/CompactionGuard.kt`：判据与 `judge` / `rejectionReason` 公共 API 不变；`judge` 委托 `judgeWithReceipt`，每次真实判定写一条边界事件（accept → committed，reject → aborted），新增可选摘要摘要指纹。生产路径 `ChatViewModel.kt` 的 `rejectionReason(summaryTokens, replacedTokens)` 因此自动落账。
3. `data/context/CompactionLedgerTest.kt`（新增 14 例）：JSON 往返、未知版本拒绝、AC-01 压缩率区间、锚点校验与导入、COW 提交/拒绝重复提交、abort 不释放旧历史、冷启动 recover、reopenSummary 锚点与失败证据、JSONL 坏行跳过与上限裁剪、account 汇总、guard 接线、摘要指纹。
4. `data/context/CompactionWiringTest.kt`（新增 2 例）：用 `ProductionSources.read` 锁定主循环调用点、守卫接线与账本 API 不被删。
5. 本文档。

## AC 判据覆盖

| 判据 | 本轮状态 |
|---|---|
| AC-01 pre/post/trigger/strategy/status/duration/raw_event_ref | 字段与 3 例断言齐备；`started` 状态与落盘 ref 未接主循环 |
| AC-02 压缩率下限 50% / 30% | `inExpectedBand` 覆盖 [0.30,0.85]；未与 `CompactionGuard` 阈值统一 |
| AC-03 锚点 artifact_ref / byte 区间 / sha256 / reopen | 契约与导入校验齐备；`stub` 与 `<external_content>` 未产出该对象，reopen 未跑 |
| AC-04 摘要五段位、failed_attempts 计数 | `failedAttempts` 字段与 reopenSummary 齐备；摘要模板未改 |
| AC-05 摘要 ≤1,500 token、标签配对 | 未实现 |
| AC-06/AC-07/AC-08 前缀稳定 | 既有 `PrefixStability` / `CacheHitLedger` / `ContextWiringTest` 覆盖；20 轮 hash 全等与命中率 ≥90% 未跑 |
| AC-09/AC-10/AC-11 截断分级 | 既有 `ToolResultTrim` 头尾与错误行；30k/10k 分级、10k 头尾、offset/limit 默认 100 行未核实 |
| AC-12/AC-13/AC-14 去重、召回、目标复述 | 既有实现与 golden 用例；50 条标准问 Recall@5 ≥0.90、40 轮偏离率未跑 |
| AC-15/AC-16/AC-17 预算与多模态 | 五维与 32/s 折算已实现；五维超限注入、ffprobe 复算、4K 图入账未跑 |
| AC-18/AC-19/AC-20 子代理收益、KV 上限、日志定额 | 未跑 |
| AC-21/AC-22 进程死亡与低 RAM | `recover()` 纯 JVM API 与单测齐备；kill -9 ×20、Android Go 压测未跑 |
| AC-23/AC-24/AC-25 A/B、重放、阈值敏感性 | 未跑 |

## 9.0+ 举证缺口

全部 14 维缺同一组三样东西：逐轮 token 账本（input / output / cache_read / cache_creation / 压缩自身开销分列）、≥30 任务 ×3 重复的 A/B 任务集（成功率、p50/p95、累计 token、压缩次数、模型切换次数）、离线重放 diff（只允许 context_messages / compaction / token_accounting 三类字段变化）。维度 1、3、10 另缺 `stub` 锚点 reopen 成功率 100%、COMPACTION span started→committed/aborted 全程、kill -9 恢复 20 次记录。以上均未执行，对应维度不计 9.0。

## 参考

- Manus Context Engineering：https://manus.im/blog/Context-Engineering-for-AI-Agents-Lessons-from-Building-Manus
- Claude Code SDK slash commands / compact_boundary：https://docs.claude.com/en/docs/claude-code/sdk/sdk-slash-commands
- Anthropic prompt caching：https://platform.claude.com/docs/zh-CN/build-with-claude/prompt-caching
- Anthropic compaction on demand：https://platform.claude.com/docs/zh-CN/build-with-claude/compaction-on-demand
- OpenHands condenser：https://docs.openhands.org.cn/sdk/arch/condenser
- LangGraph SummarizationMiddleware：https://reference.langchain.com/python/langchain/agents/middleware/summarization/SummarizationMiddleware
- Letta context hierarchy：https://docs.letta.com/v1-sdk/memory/context-hierarchy
- SWE-agent history processor：https://swe-agent.com/1.0/reference/history_processor_config
- Claude Code 输出截断口径：https://changelogs.core-directive.com/docs/change/5279
- UT Austin 压缩策略实测：https://arxiv.org/pdf/2609.32961
- Lost in the Middle：https://aclanthology.org/2024.tacl-1.9.pdf
- Android 内存管理：https://developer.android.google.cn/topic/performance/memory-overview

B 级（Manus 自述、PreCompact 第三方整理）只作设计依据，未进入评分基线。
