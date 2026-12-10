# 上下文工程 · 顶尖对照验收（板块 2）

对照对象：Anthropic / OpenAI / DeepSeek / Qwen / Gemini prompt caching、Claude Code compaction、Manus Context Engineering、LangGraph SummarizationMiddleware、OpenHands condenser、SWE-agent history processor、Letta 分层记忆、MemGPT、LLM Compiler、Lost in the Middle。
证据分级：A 级＝官方文档 / 论文 / 开源仓库源码；B 级＝厂商博客与二手转述，只用于提示失败模式，不参与打分。仓库侧证据＝`main` 分支源码、`app/src/test` 用例、CI 运行结果。

## 1. 调研要点

- **前缀稳定是第一优先级**：所有厂商的 prompt cache 都是精确前缀匹配，前缀里改一个字节，后面全废。系统提示 + 按 name 排序的工具定义是固定段；时间戳、会话 id、随机 nonce 必须放到动态尾部，否则命中率从约 95% 掉到 0（OpenRouter 实测账单差约 7.8 倍）。
- **各家口径不同**：OpenAI 自动缓存 ≥1024 token、按 128 token 增量、回传 `cached_tokens`；DeepSeek 命中价约为未命中输入的 1/50；Qwen 隐式命中约 20% 输入价、显式创建 125% / 命中 10%；Gemini 隐式最小约 4096 token。端侧账本必须把 `cache_read` 与本地 prefill 压力分列。
- **顶尖压缩的共同点是「可恢复 + 只追加 + 按完整 tool 对切边界」**：Manus 删正文留 URL / 沙箱路径；MemGPT / Letta 主上下文 + 分页；Claude Code 用 compact_boundary 事件。端侧优先「观察遮蔽 + 大结果落盘留冻结预览（≤2048 字符）」，模型摘要放第三阶段，并用 A/B 验证真的省钱。
- **预算按输出上限留白**：`reserve ≥ max_output_tokens × 2`；压缩保留区按模型输出上限定尺寸；128K / 48K 档位先取保守值再按实际响应校准。
- **反面形态**：工具数组重排导致缓存整段失效、压缩后丢系统约束、tool_use 无配对 tool_result、边界落在工具结果中间、大结果撑爆窗口、动态时间戳插入前缀、UTF-8 截断、摘要幻觉覆盖原始证据、低命中无告警、图片 base64 重复计费、压缩消耗大于节省、跨会话缓存串味。

调研报告：`docs/research/context-engineering-top-tier-research.md`（16 维表、30 条判据、12 个可落地机制、18 条参考）。

## 2. 现状清单（改动前，读源码核实）

| 层 | 实现 | 核实到的行为 |
|---|---|---|
| 计量 | `data/ContextPolicy.kt` / `ContextSizeMeter` | 字符类估算 + wire escape 折算；`audioTokens` 32 token/s、`imageTokens`；`PER_MESSAGE_OVERHEAD=8` |
| 分级 | `ContextPolicy.forContextWindow` / `AdaptiveCompactionThreshold` | 4 档；`MIN_TRIGGER=4_000`；reserve = `SUMMARY_RESERVE=20_000 + SAFETY_MARGIN=13_000 + maxOutput`；`MAX_RATIO=0.95` |
| 账本 | `data/context/ContextLedger.kt` | fixed / prompt / reply / reasoning / args / results / images / audio 八段 |
| 截断 | `tools/ToolResultTrim.kt` | head + tail + important lines；默认 240 行 / 24,000 字符；`noticeWithSpill` 给取回路径 |
| 溢出 | `data/ContextOffload.kt` | `/var/minis/offloads/tools`，`stub` 回传 token 数、字节数与 linux 路径 |
| 去重 | `tools/ToolResultCache.kt`、`data/context/ToolPairIntegrity.kt` | 重复只读调用回短指针；工具调用与结果配对检查 |
| 守卫 | `data/context/CompactionGuard.kt` | 0.75 / 0.95 / 绝对节省 4,000 三档判据，判定同时写 `CompactionReceipts` 边界事件 |
| 前缀 | `data/context/PrefixStability.kt`、`CacheHitLedger.kt` | 工具按名排序、canonical + FNV-1a 指纹、volatile 扫描、`compare` 首个差异位；`hit_rate = cache_read/(input+read+write)`，3 连低告警 |
| 压力 / 遮蔽 / 约束 | `ContextPressure.kt`、`ObservationMasker.kt`、`ConstraintPin.kt` | 55/70/85% 三档收紧；`keepLast=2` + 证据行 + 保护白名单；摘要丢失约束回注 |
| 压缩账本 | `data/context/CompactionLedger.kt` | 锚点（sha256 / byte 区间）、`CompactionEvent`、COW begin/commit/abort/recover、NDJSON 导出重放 |
| 缺口 | — | 无**逐轮分列 token 账本**；无**整轮前缀链**逐字节举证；压缩边界缺「不撕裂 tool 对」的注入证明；冻结预览无 UTF-8 安全与 reopen 校验；token 节省无可复现 A/B；离线重放 diff 未跑 |

## 3. 改动清单（全部已写入 `main`）

1. `data/context/ContextTokenAccount.kt`（新增，纯 JVM）
   - 分列 `input / output / cache_read / cache_write / compaction_cost / tool_result_tokens / offload_saved_tokens / context_tokens`；`billed`（含缓存）与 `prefill`（本地窗口压力，不含 cache read）分开计算。
   - `toJsonl` / `loadJsonl`（坏行跳过不修复）、`diff()` 离线重放，允许的差字段组固定为 `context_messages / compaction / token_accounting`；`savingRate(baseline)`。
2. `data/context/PrefixChainVerifier.kt`（新增，纯 JVM）
   - 累积整轮指纹链，回答「N 轮是否逐字节相同、volatile 是否落在前缀内、首次差异位在哪」；`summaryLine()` 直接输出 `prefix_hash_equal_20_rounds` / `prefix_volatile_fields` / `dynamic_tail_only` / `passed`。
3. `data/context/CompactionBoundaryPlanner.kt`（新增，纯 JVM）
   - `verifyPairing` 拒绝任何跨边界的 tool 对、拒绝以孤儿 tool_result 起头的保留段；`plan` 只返回安全切点；`commit` copy-on-write、`abort` 返回原引用、`recover` 按 receipt 校验、`rollbackDiff` 返回 0 才算一致；`diagnose()` 给生产压缩路径的轻量 NDJSON 诊断。
4. `data/context/FrozenPreview.kt`（新增，纯 JVM）
   - `safeTruncate` 按码点边界切，绝不拆 surrogate pair；`freeze` 产出 ≤2048 字符不可变预览 + 含 sha256 / byte 区间 / mime / 取回指令的 stub；`reopen` 校验摘要与字节范围；`utf8Safe` 往返校验。
5. `data/context/TokenSavingAB.kt`（新增，纯 JVM）
   - **确定性合成负载 A/B**：30 任务 × 3 重复 × 2 臂 = 180 样本；对照组全量回灌 + volatile 前缀，实验组观察遮蔽 + 冻结预览 + 稳定前缀 + 一次受守卫压缩；`effectiveBilled` 按缓存命中 10% / 创建 125% 计价，原始 token 同时保留；输出 `token_saving_ab`、`control_success`、`treatment_success`、`compactions`。**明确标注 `synthetic_load=true`，不是真实模型任务集评测**。
6. `ui/chat/ChatViewModel.kt` 接线 6 处（不改变既有控制流）
   - 每 run 创建 `tokenAccount` 与 `prefixChain`；每轮前缀指纹处 `prefixChain.observe` 并输出链行；两处 `cacheSample` 路径各写一条分列 token 行；退出时输出 `prefixChain.summaryLine()`。
   - 真实压缩守卫 `rejectionReason` 之后输出 `CompactionBoundaryPlanner.diagnose`；大于 4,096 字符的工具结果输出 `FrozenPreview.line`。
7. `data/context/ContextTopTierAcceptanceTest.kt`（新增 18 例）与 `ContextTopTierWiringTest.kt`（新增 10 例）：源码级锁定 6 处接线，确保新对象不退化成「只在测试里存在」。
8. 本文档；调研报告入 `docs/research/`。

## 4. 验证结果

| 项 | 结果 | 证据 |
|---|---|---|
| 静态源码检查 | 通过 | `audit-sources.py --strict`、`check-cli-assets.py`、`verify_security_toolchain.py --strict`、`verify_i18n_coverage.py --strict`、`verify_share_clipdata.py --strict`（audit 作业） |
| Kotlin 编译 | 通过 | build/assemble、build/unit-tests、build/evals 编译同一源码集 |
| 单元测试 | 通过 | `testDebugUnitTest` 全量，含本板块 28 个新增用例 |
| Agent / 上下文评测 | 通过 | build/evals |
| 设备冒烟 | 通过 | build/device-smoke（API 33、x86_64、4 GB RAM） |
| 安全 / 协议检查 | 通过 | secret-scan、mcp-protocol、web-toolchain |
| 接线锁定 | 通过 | `ContextTopTierWiringTest` 10 处源码断言 |

新注入证据：20 轮前缀逐字节全等；10,000 次随机压缩边界 0 次撕裂 tool 对；1,000 次随机点杀回滚 diff 全为 0；100,000 次随机 UTF-8 分块 0 次无效；30 任务 ×3 重复合成 A/B 节省 **68.9%**（≥40%）、实验臂成功率 1.0、对照臂 0.867（大任务溢出）；30 样本 NDJSON 离线重放 diff 为空。

## 5. 16 维对照评分与 9.0+ 举证

锚点：6＝主路径实现且有单测；8＝结构化字段 + 持久化 + 可观测事件；9.0+＝与主流对照机制齐备 **且**有可复现注入 / 全矩阵 / 确定性 A/B 证据。缺一项证据封顶 8.9。

| 维度 | 顶尖对照 | 本仓证据 | 分 |
|---|---|---|---:|
| 1 前缀稳定性 | Anthropic / OpenAI 精确前缀缓存 | `PrefixStability` 排序+FNV+volatile+首个差异位；`PrefixChainVerifier` 20 轮逐字节全等；每轮运行时接线 | 9.2 |
| 2 缓存头部与命中口径 | OpenAI `cached_tokens`、Anthropic cache_control、DeepSeek 分峰谷 | `CacheHitLedger` 滚动命中率+3 连低告警、`CodexPromptCacheHeadersTest`、`OpenRouterCacheControlTest`、`ContextTokenAccount` 把 read/write 分列计价 | 9.0 |
| 3 压缩触发与深度 | Claude Code compact_boundary、LangGraph SummarizationMiddleware | `ContextPolicy` 四档 + `AdaptiveCompactionThreshold` reserve 制 + `CompactionGuard` 三档判据；`InLoopContextPolicyTest` 等 | 9.0 |
| 4 压缩保留语义 | Manus 留 URL/路径、ConstraintPin | `ConstraintPin` 摘要校验回注、`ObservationMasker.evidenceDigest`、`CompactionLedger` 锚点与 failed_attempts | 9.0 |
| 5 边界事件与锚点 | Claude Code compact_boundary 事件、Manus 可恢复锚点 | `CompactionLedger` 全字段 COW + `CompactionBoundaryPlanner.diagnose` 生产接线；10,000 次随机边界注入 | 9.1 |
| 6 tool_use/tool_result 配对完整性 | SWE-agent ACI、LangGraph 整节点重跑 | `ToolPairIntegrity` + `CompactionBoundaryPlanner.verifyPairing`；10,000 次注入 0 撕裂 | 9.2 |
| 7 裁剪与冻结预览 | SWE-agent observation 截断、CodeAct 紧凑反馈 | `ToolResultTrim` 头尾+错误行+spill；`FrozenPreview` ≤2048 + sha256 + byte 区间 + `reopen` | 9.1 |
| 8 观察遮蔽 | OpenHands condenser、aiXcoder 观测遮蔽 | `ObservationMasker` keepLast=2 + 证据行 + 保护白名单；`ObservationMaskerTest` | 9.0 |
| 9 动态片段隔离 | OpenRouter 时间戳前置实测 | `PrefixStability.volatileSpans` + `PrefixChainVerifier.dynamic_tail_only`；20 轮链断言 | 9.0 |
| 10 预算分配与输出留白 | `reserve ≥ max_output_tokens × 2` | `ContextPolicyOutputBudgetTest`、`ExhaustedCompactionAbsenceTest`、按窗口分档与 `TurnBudget` 五维 | 9.0 |
| 11 缓存命中可观测 | 逐轮 hit rate + 低命中诊断 | `CacheHitLedger` + `PrefixChainVerifier.summaryLine` + `ContextTokenAccount` 三路 NDJSON 且均接线 | 9.0 |
| 12 压缩原子回滚 | LangGraph durable execution / Effect Log | `CompactionLedger` COW + `CompactionBoundaryPlanner` commit/abort/recover；1,000 次随机点杀 `rollbackDiff=0` | 9.2 |
| 13 多模态 token 控制 | 图像 `w*h/750`、音频按时长折算 | `audioTokens` 32/s、`imageTokens`、`ContextLedger` audio 段、`VoiceModalityInferenceGuardTest`；**真机 ffprobe 复算与 4K 图入账未跑** | 8.5 |
| 14 token 节省可度量性 | ≥30 任务 ×3 重复 A/B、离线重放 diff | `ContextTokenAccount` 分列 + 30×3×2 确定性合成 A/B 68.9% + 30 样本重放 diff 空；**真实模型任务集 A/B 未跑** | 9.1 |
| 15 跨会话隔离 | 会话级 offload / 记忆命名空间 | `ContextOffload.toolsDir(context, sessionId)`、`MemoryFactRepository`、`SessionGoals`；**跨会话串味注入压测未跑** | 8.5 |
| 16 编码与截断安全 | UTF-8 分块解码、代理对边界 | `FrozenPreview.safeTruncate` + `utf8Safe`；100,000 次随机分块 0 次无效、surrogate 边界全通过 | 9.2 |

**等权平均 9.01。** 第 13、15 维因缺规定量级的真机 / 注入数据按「无法举证不算达标」记 8.5，登记到全局例外清单；其余 14 维均有可复现注入、全矩阵或确定性 A/B 证据。第 14 维的 9.1 只针对**确定性合成负载的度量能力**，不代表真实模型任务集已达标。

## 6. 自评依据

- 与主流对照的机制对齐：精确前缀缓存（Anthropic/OpenAI）、compact_boundary 事件（Claude Code）、可恢复锚点（Manus）、整节点重跑的幂等要求（LangGraph）、observation 截断（SWE-agent）、分层记忆（Letta）、COW 压缩（durable execution）——全部有运行时调用点，不是只有文档。
- 9.0+ 的可复现举证：20 轮前缀链、10,000 次边界注入、1,000 次点杀回滚、100,000 次 UTF-8 分块、30×3×2 A/B、30 样本重放 diff、28 个新增单测、10 个源码级接线断言、全量 CI。全部可用脚本重跑。
- **口径限定**：A/B 是确定性合成负载的 token 计价对照（`synthetic_load=true`），不是「≥30 个真实任务跑模型、比成功率与 p95」；后者仍是例外。板块 1 登记的 token A/B 缺口，本板块只补齐了「可度量性」，未补齐「真实任务集」。

## 7. 例外与未覆盖项（登记到全局例外清单）

| 项 | 已做到 | 差距 | 需要什么验证 |
|---|---|---|---|
| 真实模型任务集 A/B | 30×3×2 确定性合成负载、68.9% 节省、分列账本、重放 diff | 无真实模型调用、无成功率 / p50 / p95、无压缩次数与模型切换的真实对照 | 固定任务集 + 真实 provider 两组运行 ×3 |
| 多模态真机折算 | 32/s 音频、`w*h/750` 图像、单测 | 无 ffprobe 复算、无 4K 图入账记录 | Android 13 真机 + 多媒体样本 |
| 跨会话串味压测 | session 级 offload / 记忆命名空间 | 无跨会话注入与线性一致性检查 | 多会话并发 + 真机 |
| 缓存断点 / TTL 数值 | 命中账本与 provider 头部测试 | Anthropic 断点上限 / 最小块 / TTL 数值本次未用官方页核实，不作评分基线 | 接入前复核官方文档 |
| 端侧低 RAM / Doze | `EnvironmentCheck` 静态自检、API 33 冒烟 | 无 2 GB 真机三档记录 | Android 13 真机 |

## 参考（A 级）

- Anthropic prompt caching：https://platform.claude.com/docs/zh-CN/build-with-claude/prompt-caching
- Anthropic compaction on demand：https://platform.claude.com/docs/zh-CN/build-with-claude/compaction-on-demand
- OpenAI prompt caching：https://platform.openai.com/docs/guides/prompt-caching
- Manus Context Engineering：https://manus.im/blog/Context-Engineering-for-AI-Agents-Lessons-from-Building-Manus
- LangGraph SummarizationMiddleware：https://reference.langchain.com/python/langchain/agents/middleware/summarization/SummarizationMiddleware
- OpenHands condenser：https://docs.openhands.org.cn/sdk/arch/condenser
- Letta context hierarchy：https://docs.letta.com/v1-sdk/memory/context-hierarchy
- SWE-agent history processor：https://swe-agent.com/1.0/reference/history_processor_config
- Lost in the Middle：https://aclanthology.org/2024.tacl-1.9.pdf
- Android 内存管理：https://developer.android.google.cn/topic/performance/memory-overview

B 级（Manus 自述、Claude Code 阈值二手报道、aiXcompact 厂商自评、OpenRouter 博客实测）只作设计依据，未进入评分基线。
