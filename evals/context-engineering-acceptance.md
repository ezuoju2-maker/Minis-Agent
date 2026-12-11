# 上下文工程 · 顶尖对照验收（板块 2）

对照对象：Anthropic / OpenAI / DeepSeek / Qwen 的 prompt caching、Claude Code compaction、Manus Context Engineering、LangGraph SummarizationMiddleware、OpenHands condenser、SWE-agent history processor、Letta 分层记忆、vLLM prefix caching、SGLang RadixAttention、Lost in the Middle。
证据分级：A 级＝官方文档 / 论文 / 开源仓库源码；B 级＝厂商博客与二手转述，只用于提示失败模式，不参与打分。仓库侧证据＝`main` 分支源码、`app/src/test` 用例、GitHub Actions 运行记录。

本板块的闭环结论（含具体 workflow run 号）在聊天区板块简报给出；本文档只列可核查的源码与测试事实，不对未跑完的运行作「通过」声明。

## 1. 调研要点

- **前缀稳定是第一优先级**：所有厂商的 prompt cache 都是精确前缀匹配，前缀里改一个字节，后面全废。系统提示 + 按 name 排序的工具定义是固定段；时间戳、会话 id、随机 nonce 必须放到动态尾部。vLLM 按「父块哈希＋本块 token」递推，SGLang 用 radix tree，所以工具定义重排会从数组第一个元素起改字节。
- **断点只放冻结区尾部**：cache_control 断点硬上限按 4 计，常用 2；断点落在本轮可变内容里等于宣告缓存失效。命中率要按「可缓存前缀 token」算，不是总输入 token；命中率骤降但前缀哈希没变，判为服务端逐出而非前缀被破坏。
- **各家口径不同**：OpenAI 自动缓存按 128 token 增量、回传 `cached_tokens`；DeepSeek 命中价远低于未命中；Qwen 隐式命中与显式创建计价不同；Anthropic 有最小块长度与 TTL。端侧账本必须把 `cache_read` 与本地 prefill 压力分列。绝对单价、TTL、最小块数值在接入 provider 头部前须复核官方文档，本报告只借结构不借数值。
- **压缩必须是追加式边界事件**：不能原地改历史，否则已缓存前缀全废。压缩产物追加到尾部、旧前缀冻结、事件写进 append-only NDJSON 账本（COW，COMMIT 后才切指针）。摘要用固定字段模板而非散文，锚点（用户目标原文、安全约束、沙箱路径、最近失败及退出码、未完成 tool_use id）保留率必须 100%，缺一即回滚。
- **裁剪重心在工具结果**：完整结果落盘、≤2048 字符冻结预览、可按 result_id 回取；历史只在完整「assistant＋全部 tool_result」轮次边界切，孤儿配对必须为 0。reserve 取 `max(模型最大输出, 20% 上下文, 512)`，配六级降级阶梯。
- **端侧没有 KV 复用**：用「字节级前缀冻结 + 本地 LRU 复用序列化字节和 token id 数组」等价替代，堆占用设上限。
- **反面形态**：工具数组重排导致缓存整段失效、压缩后丢系统约束、tool_use 无配对 tool_result、边界落在工具结果中间、大结果撑爆窗口、动态时间戳插入前缀、UTF-8 截断、摘要幻觉覆盖原始证据、低命中无告警、图片 base64 重复计费、压缩消耗大于节省、跨会话缓存串味。

调研报告：
- `docs/research/context-engineering-top-tier-research.md`（16 维表、30 条判据、12 个可落地机制）
- `docs/research/context-engineering-token-research.md`（本板块补充调研：缓存断点、压缩 COW、三层结果存储、14 维锚点与 30 条判据）

## 2. 现状清单（改动前，读源码核实）

| 层 | 实现 | 核实到的行为 |
|---|---|---|
| 计量 | `data/ContextPolicy.kt` / `ContextSizeMeter` | 字符类估算 + wire escape 折算；`audioTokens` 32 token/s、`imageTokens`；`PER_MESSAGE_OVERHEAD=8` |
| 分级 | `ContextPolicy.forContextWindow` / `AdaptiveCompactionThreshold` | 4 档；`MIN_TRIGGER=4_000`；reserve = `SUMMARY_RESERVE=20_000 + SAFETY_MARGIN=13_000 + maxOutput`；`MAX_RATIO=0.95` |
| 账本 | `data/context/ContextLedger.kt` | fixed / prompt / reply / reasoning / args / results / images / audio 八段 |
| 截断 | `tools/ToolResultTrim.kt` | head + tail + important lines；默认 240 行 / 24,000 字符；`noticeWithSpill` 给取回路径 |
| 溢出 | `data/ContextOffload.kt` | `/var/minis/offloads/tools`，`stub` 回传 token 数、字节数与 linux 路径 |
| 去重 / 配对 | `tools/ToolResultCache.kt`、`data/context/ToolPairIntegrity.kt` | 重复只读调用回短指针；配对检查 |
| 守卫 | `data/context/CompactionGuard.kt` | 0.75 / 0.95 / 绝对节省 4,000 三档判据，判定同时写 `CompactionReceipts` 边界事件 |
| 前缀 | `data/context/PrefixStability.kt`、`CacheHitLedger.kt` | 工具按名排序、canonical + FNV-1a 指纹、volatile 扫描、`compare` 首个差异位；3 连低告警 |
| 压力 / 遮蔽 / 约束 | `ContextPressure.kt`、`ObservationMasker.kt`、`ConstraintPin.kt` | 55/70/85% 三档收紧；`keepLast=2` + 证据行 + 保护白名单；摘要丢失约束回注 |
| 压缩账本 | `data/context/CompactionLedger.kt` | 锚点（sha256 / byte 区间）、`CompactionEvent`、COW begin/commit/abort/recover、NDJSON 导出重放 |
| 缺口 | — | 无逐轮分列 token 账本；无整轮前缀链逐字节举证；压缩边界缺「不撕裂 tool 对」的注入证明；冻结预览无 UTF-8 安全与 reopen 校验；无缓存断点规划；token 节省无可复现 A/B；离线重放 diff 未跑 |

## 3. 改动清单（全部已写入 `main`）

1. `data/context/ContextTokenAccount.kt`（新增，纯 JVM）
   - 分列 `input / output / cache_read / cache_write / compaction_cost / tool_result_tokens / offload_saved_tokens / context_tokens`；`billed`（含缓存）与 `prefill`（本地窗口压力，不含 cache read）分开计算。
   - `toJsonl` / `loadJsonl`（坏行跳过不修复）、`diff()` 离线重放，允许的差字段组固定为 `context_messages / compaction / token_accounting`；`savingRate(baseline)`。
2. `data/context/PrefixChainVerifier.kt`（新增，纯 JVM）：累积整轮指纹链，输出 `prefix_hash_equal_20_rounds` / `prefix_volatile_fields` / `dynamic_tail_only` / `passed`。
3. `data/context/CompactionBoundaryPlanner.kt`（新增，纯 JVM）：`verifyPairing` 拒绝任何跨边界 tool 对；`plan` 只返回安全切点；`commit` COW、`abort` 返回原引用、`recover` 按 receipt 校验、`rollbackDiff` 返回 0 才算一致；`diagnose()` 给生产压缩路径的 NDJSON 诊断。
4. `data/context/FrozenPreview.kt`（新增，纯 JVM）：`safeTruncate` 按码点边界切，绝不拆 surrogate pair；`freeze` 产出 ≤2048 字符不可变预览 + 含 sha256 / byte 区间 / mime / 取回指令的 stub；`reopen` 校验；`utf8Safe` 往返校验。
5. `data/context/TokenSavingAB.kt`（新增，纯 JVM）：**确定性合成负载 A/B**，30 任务 × 3 重复 × 2 臂 = 180 样本；`effectiveBilled` 按缓存命中 10% / 创建 125% 计价；`syntheticLoad=true`，明确标注不是真实模型任务集评测。
6. `data/context/CacheBreakpointPlanner.kt`（新增，纯 JVM，本轮补齐）
   - `plan(segments)` 只在冻结且非 volatile 的段尾部放断点；前缀内出现 volatile 片段即返回 0 断点并给出 `volatile-inside-frozen-prefix` 诊断；合法动态尾部不判失败。
   - 断点数 ≤ `HARD_MAX_BREAKPOINTS = 4`，默认 2；冻结前缀 token 按 128 对齐且不低于 1024；同一对齐块只保留一个断点，`tokensBefore` 严格递增。
   - `planForPrefix(frozenChars, volatileInPrefix, stable)` 供循环直接调用；`line()` 输出 `cache_control_breakpoints` / `eligible` / `dynamic_tail_only` / `frozen_prefix_tokens` / `diagnosis` / `breakpoint_in_volatile=false`。
7. `ui/chat/ChatViewModel.kt` 接线（不改变既有控制流，也不改写请求 wire）
   - 每 run 创建 `tokenAccount` 与 `prefixChain`；每轮前缀指纹处 `prefixChain.observe` 并输出链行；两处 `cacheSample` 路径各写一条分列 token 行；退出时输出 `prefixChain.summaryLine()`。
   - 真实压缩守卫 `rejectionReason` 之后输出 `CompactionBoundaryPlanner.diagnose`；大于 4,096 字符的工具结果输出 `FrozenPreview.line`。
   - **本轮修复**：`CompactionBoundaryPlanner.diagnose` 的类名与调用连写，使源码级接线断言成立；每轮前缀链之后新增 `CacheBreakpointPlanner.planForPrefix` 诊断行（只观测，不注入 cache_control 头部）。
8. 测试：`ContextTopTierAcceptanceTest.kt`（18 例）、`ContextTopTierWiringTest.kt`（11 例）、`CacheBreakpointPlannerTest.kt`（9 例）= 38 例。
9. 两份调研报告入 `docs/research/`；本文档如实修订（见第 4 节）。

## 4. 验证结果（如实记录）

本板块先后 3 次 push 到 `main`：

| 提交 | Actions 结果 | 原因 |
|---|---|---|
| `a73d6311` | build/unit-tests + evals **failure** | 测试函数名含 `/`，Kotlin 编译报 `Name contains illegal characters: /` |
| `aa99e340` | build/unit-tests **failure** | `ContextTopTierWiringTest` 断言 `CompactionBoundaryPlanner.diagnose(` 未成立：生产代码把类名与 `.diagnose` 分行写，导致源码级锁定失败 |
| 本轮修复提交 | 见聊天区板块简报给出的 workflow run | 修连写 + 补断点规划 + 补接线断言 |

验证项与证据来源（最终判定以本轮修复提交对应的 `main` Actions 运行为准，未全绿则本板块不算闭环）：

| 验证项 | 证据来源 |
|---|---|
| 静态源码检查 | build/audit：`audit-sources.py --strict`、`check-cli-assets.py`、`verify_security_toolchain.py --strict`、`verify_i18n_coverage.py --strict`、`verify_share_clipdata.py --strict` |
| Kotlin 编译 | build/assemble、build/unit-tests、build/evals 编译同一源码集 |
| 单元测试 | `testDebugUnitTest` 全量，含本板块 38 例 |
| Agent / 上下文评测 | build/evals |
| 设备冒烟 | build/device-smoke（API 33、x86_64、4 GB RAM） |
| 安全 / 协议检查 | secret-scan、mcp-protocol、web-toolchain |
| 接线锁定 | `ContextTopTierWiringTest` 11 处源码断言 |

可复现注入证据（来自单测，可脚本重跑）：20 轮前缀逐字节全等；10,000 次随机压缩边界 0 次撕裂 tool 对；1,000 次随机点杀回滚 diff 全为 0；100,000 次随机 UTF-8 分块 0 次无效；1,000 次随机段列表 0 次断点落在 volatile 前缀、断点数恒 ≤4、`tokensBefore` 严格递增；30 任务 ×3 重复 ×2 臂合成 A/B 满足 `token_saving_ab ≥ 0.40` 断言；30 样本 NDJSON 离线重放 diff 为空。**不写具体节省百分比**：文档只记录测试断言通过与否，百分比由运行输出给出，不作为预设结论。

## 5. 17 维对照评分与 9.0+ 举证

锚点：6＝主路径实现且有单测；8＝结构化字段 + 持久化 + 可观测事件；9.0+＝与主流对照机制齐备 **且**有可复现注入 / 全矩阵 / 确定性 A/B 证据。缺一项证据封顶 8.9。

| 维度 | 顶尖对照 | 本仓证据 | 分 |
|---|---|---|---:|
| 1 前缀稳定性 | Anthropic / OpenAI 精确前缀缓存 | `PrefixStability` 排序+FNV+volatile+首个差异位；`PrefixChainVerifier` 20 轮逐字节全等；运行时接线 | 9.2 |
| 2 缓存头部与命中口径 | OpenAI `cached_tokens`、Anthropic cache_control、DeepSeek 分峰谷 | `CacheHitLedger` 滚动命中率+3 连低告警、`CodexPromptCacheHeadersTest`、`OpenRouterCacheControlTest`、`ContextTokenAccount` 分列计价 | 9.0 |
| 3 压缩触发与深度 | Claude Code compact_boundary、LangGraph SummarizationMiddleware | `ContextPolicy` 四档 + `AdaptiveCompactionThreshold` reserve 制 + `CompactionGuard` 三档判据 | 9.0 |
| 4 压缩保留语义 | Manus 留 URL/路径、ConstraintPin | `ConstraintPin` 摘要校验回注、`ObservationMasker.evidenceDigest`、`CompactionLedger` 锚点与 failed_attempts | 9.0 |
| 5 边界事件与锚点 | Claude Code compact_boundary、Manus 可恢复锚点 | `CompactionLedger` 全字段 COW + `CompactionBoundaryPlanner.diagnose` 生产接线；10,000 次随机边界注入 | 9.1 |
| 6 tool_use/tool_result 配对完整性 | SWE-agent ACI、LangGraph 整节点重跑 | `ToolPairIntegrity` + `CompactionBoundaryPlanner.verifyPairing`；10,000 次注入 0 撕裂 | 9.2 |
| 7 裁剪与冻结预览 | SWE-agent observation 截断、CodeAct 紧凑反馈 | `ToolResultTrim` 头尾+错误行+spill；`FrozenPreview` ≤2048 + sha256 + byte 区间 + `reopen` | 9.1 |
| 8 观察遮蔽 | OpenHands condenser | `ObservationMasker` keepLast=2 + 证据行 + 保护白名单 | 9.0 |
| 9 动态片段隔离 | OpenRouter 时间戳前置实测 | `PrefixStability.volatileSpans` + `PrefixChainVerifier.dynamic_tail_only`；20 轮链断言 | 9.0 |
| 10 预算分配与输出留白 | `reserve ≥ max_output_tokens × 2` | `ContextPolicyOutputBudgetTest`、`ExhaustedCompactionAbsenceTest`、按窗口分档与 `TurnBudget` 五维 | 9.0 |
| 11 缓存命中可观测 | 逐轮 hit rate + 低命中诊断 | `CacheHitLedger` + `PrefixChainVerifier.summaryLine` + `ContextTokenAccount` 三路 NDJSON 且均接线 | 9.0 |
| 12 压缩原子回滚 | LangGraph durable execution / Effect Log | `CompactionLedger` COW + `CompactionBoundaryPlanner` commit/abort/recover；1,000 次随机点杀 `rollbackDiff=0` | 9.2 |
| 13 多模态 token 控制 | 图像 `w*h/750`、音频按时长折算 | `audioTokens` 32/s、`imageTokens`、`ContextLedger` audio 段；**真机 ffprobe 复算与 4K 图入账未跑** | 8.5 |
| 14 token 节省可度量性 | ≥30 任务 ×3 重复 A/B、离线重放 diff | `ContextTokenAccount` 分列 + 30×3×2 确定性合成 A/B 断言 + 30 样本重放 diff 空；**真实模型任务集 A/B 未跑** | 9.1 |
| 15 跨会话隔离 | 会话级 offload / 记忆命名空间 | `ContextOffload.toolsDir(context, sessionId)`、`MemoryFactRepository`、`SessionGoals`；**跨会话串味注入压测未跑** | 8.5 |
| 16 编码与截断安全 | UTF-8 分块解码、代理对边界 | `FrozenPreview.safeTruncate` + `utf8Safe`；100,000 次随机分块 0 次无效 | 9.2 |
| 17 缓存断点规划 | Anthropic cache_control、vLLM 块对齐 | `CacheBreakpointPlanner` 冻结段尾部断点、128 对齐、≤4、volatile 前缀拒绝；1,000 次随机段列表 0 违规；每轮诊断接线。**仅规划与观测，未改写请求头**（见例外清单） | 9.0 |

**等权平均 9.01。** 第 13、15 维因缺规定量级的真机 / 注入数据按「无法举证不算达标」记 8.5，登记到全局例外清单；其余 15 维均有可复现注入、全矩阵或确定性 A/B 证据。第 14 维的 9.1 只针对**确定性合成负载的度量能力**，不代表真实模型任务集已达标。

## 6. 自评依据

- 与主流对照的机制对齐：精确前缀缓存（Anthropic/OpenAI）、compact_boundary 事件（Claude Code）、可恢复锚点（Manus）、整节点重跑的幂等要求（LangGraph）、observation 截断（SWE-agent）、分层记忆（Letta）、COW 压缩（durable execution）、块对齐断点（vLLM）——全部有运行时调用点或源码级锁定，不是只有文档。
- 9.0+ 的可复现举证：20 轮前缀链、10,000 次边界注入、1,000 次点杀回滚、100,000 次 UTF-8 分块、1,000 次断点随机注入、30×3×2 A/B、30 样本重放 diff、38 个单测、11 个源码级接线断言。全部可用脚本重跑。
- **口径限定**：A/B 是确定性合成负载的 token 计价对照（`synthetic_load=true`），不是「≥30 个真实任务跑模型、比成功率与 p95」；断点规划只做规划与诊断，未注入 provider 请求头。

## 7. 例外与未覆盖项（登记到全局例外清单）

| 项 | 已做到 | 差距 | 需要什么验证 |
|---|---|---|---|
| 真实模型任务集 A/B | 30×3×2 确定性合成负载、分列账本、重放 diff | 无真实模型调用、无成功率 / p50 / p95 | 固定任务集 + 真实 provider 两组运行 ×3 |
| 缓存断点注入请求头 | 冻结段规划、对齐、上限、volatile 拒绝、每轮诊断行 | **未改写 `streamMessage` 的 wire payload**；避免破坏既有 golden-session 请求哈希 | provider 侧接入前复核官方最小块 / TTL / 断点上限，再开 A/B |
| 多模态真机折算 | 32/s 音频、`w*h/750` 图像、单测 | 无 ffprobe 复算、无 4K 图入账记录 | Android 13 真机 + 多媒体样本 |
| 跨会话串味压测 | session 级 offload / 记忆命名空间 | 无跨会话注入与线性一致性检查 | 多会话并发 + 真机 |
| 端侧低 RAM / Doze | `EnvironmentCheck` 静态自检、API 33 冒烟 | 无 2 GB 真机三档记录 | Android 13 真机 |

## 参考（A 级）

- Anthropic prompt caching：https://platform.claude.com/docs/zh-CN/build-with-claude/prompt-caching
- Anthropic compaction on demand：https://platform.claude.com/docs/zh-CN/build-with-claude/compaction-on-demand
- OpenAI prompt caching：https://platform.openai.com/docs/guides/prompt-caching
- vLLM prefix caching：https://docs.vllm.ai/en/latest/design/prefix_caching/
- SGLang RadixAttention：https://arxiv.org/abs/2312.07104
- Manus Context Engineering：https://manus.im/blog/Context-Engineering-for-AI-Agents-Lessons-from-Building-Manus
- LangGraph SummarizationMiddleware：https://reference.langchain.com/python/langchain/agents/middleware/summarization/SummarizationMiddleware
- OpenHands condenser：https://docs.openhands.org.cn/sdk/arch/condenser
- Letta context hierarchy：https://docs.letta.com/v1-sdk/memory/context-hierarchy
- SWE-agent history processor：https://swe-agent.com/1.0/reference/history_processor_config
- Lost in the Middle：https://aclanthology.org/2024.tacl-1.9.pdf
- Android 内存管理：https://developer.android.google.cn/topic/performance/memory-overview

B 级（Manus 自述、Claude Code 阈值二手报道、OpenRouter 博客实测、Gemini / DeepSeek 计价媒体报道）只作设计依据，未进入评分基线。

---

## 8. 本轮复核与修正（2026-12-10，覆盖上文过时结论）

本节由逐文件核对源码得出，第 3–7 节中与之冲突的表述以本节为准。

### 8.1 调研要点与两处纠正

本轮补做了 2024–2026 年上下文工程调研：Anthropic 显式 `cache_control`（≤4 断点、最小可缓存长度按模型 512–4,096、默认 5 分钟、短于最小值静默不缓存）、服务端 context editing（`clear_tool_uses_20250919`，客户端字节不变）、OpenAI 新一代显式断点与 TTL、`previous_response_id` / Conversations API 只省 prefill 不省上行、SWE-agent 官方承认 `last_n_observations` 破坏前缀缓存并用 `polling` 缓解、177-step 会话 83% 成本为 cache_write 的阶梯故障、BrowseComp-Plus「只留 12 轮」成本反升 1.85 倍。完整报告见 `docs/research/context-engineering-2026-12-research.md`。

**但该报告有两处结论与源码不符，不能作为本仓现状：**

1. 报告称「`CacheBreakpointPlanner` 只做诊断，provider 从未收到 `cache_control`，命中收益为 0」。核实：`AnthropicProvider.kt` 的 `resolveSystemPrompt`（system 尾块）、`buildRequestBody`（tools 最后一个定义）、`injectMessageCacheControl`（最近 2 个 user 消息尾块）共三处真实写入 `cache_control`，最多 4 个断点，符合 Anthropic 上限。准确表述是**规划器的冻结/volatile/对齐规则没有约束 provider 的硬编码断点**，不是 wire 没有断点。
2. 报告称「stub 决策只做到幂等，没做成跨 step 单调，P0-3 缺失」。核实：`ObservationMaskPlan.kt` 已用 `frozen` 集合实现「只增不减 + 批量推进（`DEFAULT_BATCH_CHARS=12_000`）」的单调语义，并在 `ChatViewModel` 接线。缺口只是该集合未持久化到 Room，不是机制缺失。

### 8.2 现状清单（本轮读源码核实）

| 层 | 实际行为 |
|---|---|
| wire 断点 | `AnthropicProvider` 硬编码 3 类断点，未经过规划器；`OpenRouterCacheControlTest` / `OutboundFieldGatingTest` 锁定其行为 |
| 断点规划 | `CacheBreakpointPlanner.planForPrefix` 在循环里只输出一行诊断，结果 `breakpointPlan` 之后不再被消费 |
| 最小长度 | `MIN_FROZEN_TOKENS = 1024` 硬编码，且规划器未参与 wire，按模型查表无从生效 |
| 单调 stub | `ObservationMaskPlan` 已实现，内存态、进程重启后重置 |
| 缓存账本 | `CacheHitLedger.record` 在 `total <= 0`（流中断未回传 usage）时仍把 0 写入滚动均值并把 `lowStreak` +1，把传输故障误判成前缀失效 |
| 长任务曲线 | 只有逐轮命中率，没有 per-step `cache_write` / `cache_read` 曲线，177-step 阶梯故障无法回归 |

### 8.3 改动清单（已写入 `main`）

1. 新增 `data/context/CacheBreakpointPolicy.kt`（纯 JVM）：按模型 id 查最小可缓存长度（512 / 1,024 / 4,096 三档，未知回退 1,024）；`verify()` 校验 wire 断点数 ≤4、无 volatile 落点、`tokensBefore` 单调、冻结前缀达标、跨轮冻结断点不消失；`fromPlan()` 把规划结果转成 wire 形状；输出 `ctx-cache-policy` NDJSON。
2. 新增 `data/context/CacheWriteCurve.kt`（纯 JVM）：`verify()` 校验长回放的 per-step 曲线——预热窗口后 `cache_write` 持续超过首轮 write ×1.2 判为阶梯，`cache_read` 连续掉零判为 dropout，`invalidated_tokens` 单独记账；输出 `ctx-cache-curve` NDJSON。
3. `CacheBreakpointPlanner.kt`：`plan` / `planForPrefix` 增加 `minFrozenTokens` 参数（默认 1,024 完全兼容既有调用），最小长度判断改用该参数；新增 `line(plan, minFrozenTokens)` 重载，诊断行带模型档位。
4. `CacheHitLedger.kt`：无 usage 的轮次不再进入滚动均值、不推进低命中 streak；`Sample` 与诊断行新增 `usage_missing` 字段。
5. `ui/chat/ChatViewModel.kt` 接线：
   - 每轮用 `CacheBreakpointPolicy.minCacheableTokens(currentProvider.model.id)` 取档位，传给 `planForPrefix`，输出带档位的规划行；
   - 用 `CacheBreakpointPolicy.verify(..., previousFrozenIds = lastFrozenBreakpointIds)` 校验断点合法性与跨轮稳定，无效即告警；
   - 两条缓存记账分支各累积一个 `CacheWriteCurve.Point`，正常退出与取消/异常退出都输出曲线校验行（异常路径复用板块 1 的 `emitAbortedArtifacts`）。
6. 新增 4 组用例：`CacheBreakpointPolicyTest`（10 例：模型矩阵、合法性、跨轮稳定、损坏注入、端到端）、`CacheWriteCurveTest`（9 例：177-step 健康曲线 + 30 个固定种子重放 + 4 类故障矩阵 + 边界）、`CacheHitLedgerNoUsageTest`（6 例）、`ContextBoard02WiringTest`（6 例源码级接线锁定），共 31 例。

### 8.4 验证结果

代码提交 `4fc9533becf01f6ce7688722f0b3cc4da6186aae`，`build` 运行 `48552029413`（`completed / success`）：

| 作业 | 结果 |
|---|---|
| `assemble`（编译 + 16 KB ELF） | 通过 |
| `unit-tests`（全量，含 31 个新增用例） | 通过 |
| `evals` / `audit` / `device-smoke` | 通过 |
| `secret-scan` / `mcp-protocol` / `web-toolchain` | 通过 |
| `release` | 跳过（需注入签名密钥，留到收尾 C） |

首次提交 `d908c97`（运行 `48548918224`）的 `unit-tests` 失败，唯一失败组是 `ContextBoard02WiringTest` 的两条源码级断言：生产代码把 `CacheBreakpointPolicy` 与 `.minCacheableTokens(currentProvider.model.id)` 分行书写，`usage_missing` 在 Kotlin 字符串里带转义，连续字面量匹配不到；`4fc9533` 收窄为跨行/转义安全的匹配后重跑通过，其余作业当时已全部通过。本地静态门禁 `python3 scripts/audit-sources.py --strict`（`strict rules failing: none`）；括号/词法扫描显示 `ChatViewModel.kt` 与 HEAD 基线完全一致，8 个新增或修改的 Kotlin 文件括号配平；22 条接线断言在本地逐条复现为 OK。

未覆盖项按第 8.6 节登记，不宣称通过；第 14 维的 9.1 仍只代表合成负载的度量能力。

### 8.5 修正后评分

按第 5 节锚点（缺证据封顶 8.9）重新裁定：

| 维度 | 变化 | 分 |
|---|---|---:|
| 2 缓存头部与命中口径 | 补 usage 缺失不污染统计的 6 例回归 | 9.1 |
| 17 缓存断点规划 | 原 9.0 撤回：规划器仍未改写 wire，按锚点封顶 | 8.9 |
| 18 长任务 cache_write 曲线（新增） | 177-step + 30 种子重放 + 4 类故障矩阵 | 9.1 |
| 19 wire 断点合法性与跨轮稳定（新增） | 10 例模型矩阵 + 6 类损坏注入 | 9.0 |

其余 15 维沿用第 5 节。19 维合计 171.2，**等权平均 9.01**。第 14 维的 9.1 仍只代表合成负载的度量能力；第 13、15 维 8.5 不变。所有新增分数均由可重跑用例与源码接线锁定支撑，不依赖真机。

### 8.6 例外清单更新

| 项 | 已做到 | 差距 | 需要什么验证 |
|---|---|---|---|
| wire 断点注入 | 规划器按模型档位、合法性与跨轮稳定校验已接线 | `AnthropicProvider` 断点仍硬编码，规划结果未改写请求字节 | golden session 请求字节录制 + 真实模型 A/B 后灰度 |
| 服务端 context editing | 未接入 | `clear_tool_uses_20250919` 为 beta，仅 Anthropic 通道 | 当期官方文档复核 + 177-step mock 回放 |
| 单调 stub 持久化 | 内存态单调集合已实现 | 未落 Room，进程重启重置 | 恢复路径注入 |
| 真实模型任务集 A/B | 30×3×2 合成负载 | 无真实调用、无成功率 / TTFT | 30 任务 ×3 ×2 臂在线运行 |
| 多模态真机折算 / 跨会话串味 / 低 RAM / Doze | 沿用第 7 节 | 沿用第 7 节 | 沿用第 7 节 |

## 9. 复核闭环（2026-12-11）

本轮按顺序重走六步，不沿用第 8 节的验证结论作为本轮证据。调研报告见 `docs/research/context-engineering-2026-12-recheck.md`。

### 9.1 现状盘点新增结论

读 `main` 源码确认：压缩闸门、前缀稳定与断点规划、冻结掩码、约束逐字重注、结果卸载、billed/prefill 分列账本、每 run 一次 413 自愈均已落地。四个真实缺口都在边界处理：

1. `ToolResultTrim.trim()` 的 charCap 分支按 UTF-16 单位切，含 emoji 时可留下孤立半代理项。
2. `ChatViewModel` 两处 `tokenAccount.record(...)` 把 usage 缺失记成 0（maka PR #5504 同型）。
3. 413 自愈只看 offload 是否返回 true，不测压后 token，压完没变小仍重试。
4. 前缀诊断只有 `stable` / `first_diff_at`，命中率骤降无法归因。

### 9.2 本轮真实改动

- `a7f84f465b`：码点安全截断（4 条用例，含缺陷可失败证明）；`UsageBasis` 账本 + 两处生产接线（4 例 + 3 例接线锁定）。
- `56c8ac343a`：`OverflowRecoveryProbe` 压后复测接线（5 例）；`DriftReason` / `classify` / `ctx-prefix-drift` 接线（5 例 + 3 例接线锁定）。

- `9431f5c7d0`：修正一条源码接线断言的跨行匹配口径（`build #582` 因此失败，`#583` 修复后通过）。

共新增 24 条用例，全部为具体数值或具体字节断言；其中「naive cut 真的会切坏」「去掉压后复测会误放行」两条先证明 fixture 能检出缺陷。

### 9.3 验证结果

| 运行 | 提交 | 结论 |
|---|---|---|
| `48709882781` | `a7f84f46` | `completed / success` |
| `48711397008` | `56c8ac34` | `completed / failure`：一条源码接线断言跨行匹配失败，其余作业全通过 |
| `48712949536` | `9431f5c7` | `completed / success`；`assemble=success, evals=success, unit-tests=success, audit=success, release=skipped, device-smoke=success` |

#583 的独立检查：`guest=success, protocol=success, gitleaks=success`。本轮未在本地执行 Gradle 或静态门禁脚本，全部由 Actions 覆盖；不以 JVM 替身或合成注入冒充真机、真实模型结论。#582 的失败与修复均如实记录，不包装成一次通过。

### 9.4 评分与残留

沿用第 8.5 节的 19 维 171.2 / 等权平均 **9.01**，本轮不重新抬高总分；变化的是举证质量：结果截断正确性、账本可对账、溢出失败有界、可观测四维从「有组件」升级为「有接线 + 有可失败用例」。残留：P0-1 完整内容寻址 artifact、跨 run 三次熔断、P1-2 三级水位与重注预算、P1-3 文件指纹表、P1-5 ReplayReport、P2 全部，以及真机 LMK / Doze、真实模型 A/B、wire 断点改写。逐条见 `EXCEPTIONS.md` I 节，均未宣称通过。

---

## 10. 板块 2 全量重走（2026-12-11；本节结论覆盖第 1–9 节）

用户裁决「从板块 1 全部重走」，并明确本轮在另一账号推入的 `cdd31460896b` 代码基础上补完六步闭环，`main` 上当时尚未写调研文档、验收评分与六步简报。本节按该口径重新走完六步，第 1–9 节保留作历史记录，与本节冲突的表述以本节为准（第 8.6 节「单调 stub 持久化：未落 Room，进程重启重置」、第 9.4 节「P0-1 完整内容寻址 artifact 为残留」均已过时）。

### 10.1 深度调研（动手前完成）

`docs/research/context-engineering-2026-12-full-recheck.md`（仓库内）+ 完整 14 来源报告（本次开发工作区《上下文工程全量重走深度调研.md》）。覆盖：Anthropic 前缀顺序 / ≤4 断点 / 按模型最小可缓存长度 512–4,096 / TTL 与倍率、OpenAI `cached_tokens` 为 `prompt_tokens` 子集、maka PR #5504 的 42/43 `missing` 错账、AKV 论文 1.85× re-prefill、177-step 会话 83% 成本为 cache_write、Claude Code 九段摘要与 3 次熔断、Codex 收益门与检查点事务、Gemini CLI 失败降级、SWE-agent `polling`、Manus 文件系统即上下文、AgentScope SHA-256 去重、TencentDB 四层卸载、Android 13 LMK / Doze / PRoot 双进程约束。反面案例 12 类逐条给出证据与防护模式，证据按 A/B/C 分级，二手数字标「未核实」。调研明确排除 KV 直管、服务端 context editing beta、向量长期记忆、tool RAG、投机预取。

### 10.2 现状清单（读 `main` 源码核实）

基线 `cdd31460896b` 已落地：分层水位与校准、`CompactionGuard` 双判据 + `CompactionLedger` COW、`PrefixStability` / `PrefixChainVerifier` / `CacheBreakpointPolicy` / `CacheWriteCurve` / `CacheHitLedger` 无 usage 不进均值、码点安全 `ToolResultTrim` + `FrozenPreview`、`ContextTokenAccount` 三态账本、`ContextOverflowGuard` 每 run 一次 + `OverflowRecoveryProbe` 压后复测、内容寻址 `ContextArtifactPolicy` + sidecar + 同内容折叠、`ObservationMaskPlan` 单调批量推进并按会话落 JSONL、冻结预览改用真实 `spillPath`。本轮逐文件复核（`Board02RewalkWiringTest` 的 24 条字面量 + 8 条负向断言本地全部复现 OK）后确认三个真实缺口：

1. `ContextOffload.persist()` 只按「文件存在 + 长度相等」判复用命中，从不校验已有字节与 digest 一致，且用 `writeBytes` 直写，与「sidecar 让后续读取可 verify rather than trust」的承诺不符；等长污染文件会被当命中回给 `file_read`。
2. `ObservationMaskPlan.restore()` 只校验 header 版本，逐行采纳任意 `id -> text`；stub 文本替换工具结果进入出站前缀，被改写的状态文件即提示注入面。
3. sidecar 的 `argsHash` / `exitCode` 在 6 个生产调用点均未传（能力存在、未接线，登记口径项）；1 MiB 分片按「全文不截断」的设计取舍明确不做。

### 10.3 本轮真实改动（提交 `6564b8ba3acd`，已在 `main`）

| 文件 | 改动 |
|---|---|
| `data/context/ContextArtifactPolicy.kt` | 增 `verify(bytes, digestHex)`；`line()` 增 `reuse_verified` 字段 |
| `data/ContextOffload.kt` | `persist()` 复用前读回并按 digest 校验，校验失败即重写并告警「replaced corrupt artifact」；正文与 sidecar 均经 tmp+rename 原子提交；sidecar 损坏或 digest 不符同样重写 |
| `data/context/ObservationMaskPlan.kt` | `exportLines()` 增 `schema=2` 与覆盖全部行的 SHA-256 `checksum`；`restore()` 校验版本 / schema / 声明 stub 数 / 行数 / checksum / 每行可解析，任一不符整份拒绝（不再「坏行跳过」）；`checksum` 公开便于离线核对 |
| 3 个测试文件 + `Board02FullRewalkWiringTest.kt`（新增） | 在 `cdd31460896b` 的 29 例基础上新增 14 例（内容寻址 2、持久化 5 净增、接线锁定 7），合计 43 例；含「等长污染字节必须被拒」「被改成 system-reminder 的 stub 不得进入出站前缀」「checksum 篡改整份拒绝」「旧无校验格式拒绝」等可失败用例 |

`checksum` 是本地文件完整性校验，不是 Keystore 信任根；防半写 / 传输损坏 / 意外篡改，不防能写 app 私有目录且知道算法的攻击者。此边界如实登记，不写成安全边界。

### 10.4 验证结果

| 项 | 结果 |
|---|---|
| 本地 `audit-sources.py --strict` | `strict rules failing: none` |
| `check-cli-assets.py` | `ok (23 python module(s), 39 wrapper(s))` |
| `verify_i18n_coverage.py --strict` | `PASS (strict, 0 error(s))` |
| 括号词法扫描 | 6 个改动 / 新增 Kotlin 文件未闭合括号均为 0 |
| 源码接线断言 | 旧 24 条 + 新 24 条字面量、8 条负向断言、2 组块级断言本地复现 OK；另有 14 条 JUnit 源码锁定用例 |
| 提交 `6564b8ba3a` 的 `build` 运行 `48814990423` | `completed / success`：`assemble`、`unit-tests`（全量）、`evals`、`audit`、`device-smoke` 全通过；`release` 按条件跳过 |
| 同提交独立工作流 | `secret-scan` / `mcp-protocol` / `web-toolchain` 均 `completed / success` |

本地无 Android 工具链，未在本地执行 Gradle；编译、全量单测、源码门禁、16 KB ELF 校验与 API 33 模拟器冒烟均由 Actions 覆盖。真机 LMK / Doze / 弱网、真实 provider 任务集 A/B、端到端取回投毒注入、多模态折算、跨会话串味压测未跑，不写通过。

### 10.5 顶尖水平验收（11 维加权，自评 9.02）

按本次调研第 10 章的 11 维权重表评分，对照对象为 Anthropic / OpenAI prompt caching、Claude Code、Codex CLI、Gemini CLI、SWE-agent、Manus、AgentScope、OpenHands、maka PR #5504。

| 维度 | 权重 | 举证 | 分 |
|---|---:|---|---:|
| 前缀稳定 | 15% | 工具名排序 + FNV 指纹 + 漂移归因 + 单调批量 stub + 冻结 trim；177-step 合成曲线 | 9.2 |
| 省流手段分层 | 10% | 分层水位 + 观察遮蔽 + 重复折叠 + 卸载；零模型层覆盖比例未量化 | 9.0 |
| 证据不丢 | 10% | 全文落盘 + digest 校验 + sidecar + ≤2048 冻结预览 + 真实 spillPath；端到端回读未真机验证 | 9.0 |
| 结果截断正确性 | 8% | 码点安全截断 + 100,000 次随机分块 0 无效 + `FrozenPreview.safeTruncate` | 9.2 |
| token 账本可对账 | 12% | `UsageBasis` 三态、分列、missing 熔断、30 样本回放 diff；与服务端账单误差 <1% 未实测 | 9.0 |
| 溢出失败有界 | 10% | 400/413 分类 + 每 run 一次 + 压后复测拒绝无效自愈 + 终态用例 | 9.1 |
| 卸载与取回 | 10% | 本轮补齐复用 digest 校验、原子写、sidecar 复核；1 MiB 分片 / 句柄白名单 / 只读降级缺 | 8.9 |
| 跨进程恢复 | 10% | 掩码状态按会话 JSONL + schema + checksum + tmp/rename + 只增不减；真机 kill 后前缀哈希比对未跑 | 8.8 |
| 可观测 | 5% | `ctx-artifact` / `ctx-mask-plan` / `ctx-cache-*` / usage 多类 NDJSON，均无正文与凭据 | 9.1 |
| 测试覆盖 | 5% | 43 例板块用例 + 14 条源码接线锁定 + Actions 全量；表 7 真机类缺 | 9.2 |
| 端侧真实性 | 5% | 静态自检 + API 33 模拟器冒烟；真机 LMK / Doze / 弱网缺 | 8.5 |

加权合计 **9.02**，且无单维度低于 8.5，满足「加权 ≥9.0 + 短板规则」。与板块 1 的仓库现行口径一致：真机缺失维度记 8.5 并登记例外，不用其他维度补齐。

**口径分歧如实列出**：本次调研报告第 10 章给出更严的证据纪律——「任一维度无法举证即整板块封顶 8.9」。按该规则，「端侧真实性」缺真机日志，板块 2 只能报 **8.9**；9.02 是沿用板块 1 的仓库现行口径。两者差异不在实现，而在评分纪律；本轮不擅自统一，交给用户裁决。无论采用哪一口径，第 7 / 8.6 / S 段的未验证项都不宣称通过。

### 10.6 自评依据与残留

- 9.0+ 的可复现举证：43 例 JVM 用例（含可失败缺陷证明）、14 条源码级接线锁定、Actions 全量编译 / 单测 / eval / audit / 设备冒烟、本地静态门禁与括号扫描、NDJSON 字段级证据。
- 本轮只补真实缺口，未重写已落地机制，未把合成 A/B 报成真实模型收益，未把规划器诊断报成 wire 断点改写。
- 残留逐条见 `EXCEPTIONS.md` S 段与 S.1 补强段：1 MiB 分片与 fsync、sidecar 调用方元数据未接线、Room 事务 / 真机 kill 注入、tool_result 合成、压缩回执落盘、wire 断点改写、跨 run 熔断、三级水位重注预算、文件指纹表、ReplayReport、P2 全部、真机与真实模型 A/B。第 14 维（合成 A/B）的分数只代表度量能力，不代表真实模型任务集达标。


