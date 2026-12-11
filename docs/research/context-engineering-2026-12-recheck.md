# 上下文工程复核调研（2026-12-11）

本轮复核 2025–2026 年主流实现的上下文压缩、缓存与 token 账本。仓库此前已有三份调研（`context-engineering-top-tier-research.md`、`context-engineering-token-research.md`、`context-engineering-2026-12-research.md`），本文补的是近两年的实现差异、反面案例，以及逐文件读 `main` 源码后的对照结论。事实与工程判断分列，来源编号见文末；无法确认处标注「未找到公开资料」。

## 1. 证据分级

A 级：厂商官方文档、官方仓库 PR 或官方评测（Anthropic Platform 文档、gemini-cli PR #23946、Apache maka PR #5504、Factory 压缩评测）。B 级：官方仓库的第三方源码解读与横向拆解——Claude Code 不开源，本文涉及的 autocompact / applyToolResultBudget / 九段摘要全部来自对 2026-03-31 泄露源码快照的解读，Anthropic 官方并不使用「microcompact」一词，其表述是 "clearing old tool results from context"。C 级：社区单工单实测与转述，只用于提出假设，不单独支撑结论。

阈值表里的数字是各自实现的默认值，不是推荐值，也不是对 Minis-Agent 的断言。

## 2. 压缩：分层、门控、熔断

| 实现 | 触发条件 | 保留策略 | 防自激 | 级别 |
|---|---|---|---|---|
| Claude Code autocompact | 有效窗口 − 20K 输出预留 − 13K 缓冲（200K 模型约 167K） | 九段摘要 + 最近 5 文件×5K | 连续失败 3 次熔断 | B[1][2] |
| Claude Code tool budget | 20 万字符/消息、单工具 5 万 | 留约 2KB 预览 + 全文落盘 | frozen 分区不改写 | B[1] |
| Gemini CLI / Qwen Code | sessionTokenLimit 的 50% | 留最近 3 轮工具响应 | 每用户轮仅压一次 + 压后复测，膨胀即判失败 | A/B[3][4] |
| Codex CLI | min(配置, 90% 窗口) | 最近用户消息≤20K + 交接摘要 | 原文留 JSONL，scope=body_after_prefix | B[5] |
| OpenHands condenser | 事件数 >240（预设 80）或 token 触顶 | keep_first 2/4 + 尾部压到一半 | 遗忘事件留痕，hard reset 重试 5 次 | A[6] |
| Roo Code | 100% 触发、预留 30% | 结构化摘要 + tree-sitter 骨架 | 溢出截 25%，最多重试 3 次 | A[7] |
| LangGraph 中间件 | tokens 4000 或 messages 20 | 保留最近 20 条，摘要作 system 消息 | ModelCallLimitMiddleware | A[9] |

共同点不是某个百分比，而是四件事同时成立：便宜的本地层先跑、上一层成功就让下一层短路；每用户轮最多压一次；压后复测拒绝「压完反而更大」；失败有界退出。Claude Code 源码注释记录 1,279 个会话曾出现 50 次以上连续压缩失败（最高 3,272 次），每日浪费约 25 万次 API 调用[2]。Gemini CLI PR #23946 修的是一条用户消息内多次 `processTurn` 反复触发压缩的 Ralph loop[4]。

【判断】移动端压缩调用本身要花用户流量与等待，溢出代价又是进程被 LMK 杀掉，因此更接近 Gemini 的「早压、廉价层为主」，而不是 Codex 的「晚压、一次大摘要」。仓库已有 `ContextTrimPlanner → ToolFoldPlanner → 观察掩码 → LLM 摘要` 的成本递增顺序，方向与之一致。

## 3. Prompt caching：断点与漂移

Anthropic 官方规则：前缀按 `tools → system → messages` 层级生效，改工具定义会使该层及其后全部失效；`ephemeral` 默认 TTL 5 分钟，低于模型最小可缓存长度的请求静默不缓存；断点上限 4 个，应放在「最后一个跨请求完全不变的块」之前，其后若有时间戳或新消息就不要再放[11][12]。Claude Code 用工具池按 name 排序、frozen 分区永不改写、替换串字节一致来防漂移，并让摘要子代理复用主对话前缀[1]。

断点漂移的五类高频来源：工具顺序或 schema 变化；系统块注入时间戳、requestId、「剩余 token：N」；多模型路由共用同一 system prompt；每轮动态拼接 few-shot；clone 消息数组时改变 JSON 序列化顺序或字段缺省[12]。

各家最小可缓存长度、TTL 与读写倍率的公开二手数据互相矛盾（Claude 有 1,024 / 2,048 / 4,096 多种说法，Gemini 显式有 2,048 与 4,096 两种），**本文不采信具体数值**，落地以所用模型当时的官方文档为准。

【判断】仅有逐轮命中率不足以定位问题，应把 `prefixHash` 与 `prefixHashChangedReason`（工具集、系统模板、模型档位、断点移动、TTL 过期、压缩）写进 NDJSON；模型档位切换是预期 miss，不应与异常告警混在一起。

## 4. token 节省的证据强度

| 手段 | 公开数字 | 证据类型 |
|---|---|---|
| 清工具结果 / context editing | 100 轮搜索约 −84% token，准确率 +29%~+39% | 厂商宣称[10] |
| 按需工具检索（tool RAG） | 平均 −67.0%，最高 −74.2% | 社区实测[13] |
| LLM 摘要压缩 | 综合 3.35~3.70 / 5 分；artifact tracking 最弱 | 厂商评测[8] |
| 结果落盘 + 按需读 | 省到约 1/5，但事实可能丢 | 单工单 C 级[3] |
| 投机式上下文预取 | 未找到公开 A/B 数字 | — |

Factory 对 36,611 条真实工程会话消息、数百个压缩点的评测里，三种方案综合分 3.70 / 3.44 / 3.35（5 分制），而「改了哪些文件」是全部方案最弱的一维（2.45 / 2.33 / 2.19），结论是流畅摘要仍可能丢掉产物跟踪，应把 working tree、patch、测试输出当独立证据[8]。

口径要求：所有比例都要同时报告「单请求输入下降」与「整任务总 token 下降」。压缩降低下一次请求不等于总成本更低——Agent 因此重读文件、重复失败尝试，总成本可能反升[8][3]。

## 5. 反面案例与工程坑

- **usage 缺失错账**：Apache maka PR #5504 记录 43 次调用中 42 次记成 `usageBasis: missing`，根因是只读归一化 `finish` 帧、丢了 `finish-step` 里的 provider 原始 usage；修复后 `inputTokens=7,611`、`cacheRead=7,424`。OpenAI 兼容流式末帧 `choices` 为空但带 usage，代码若在 `choices.isEmpty()` 时提前 return 就丢掉唯一一份 usage[14][15]。核心不变量：`missing` 不得记成 0，账本必须同时存 input / cache_read / cache_creation[11]。
- **413 后无限 compact 自激**：见第 2 节各家熔断。移动端的等价要求是「整条降级链每用户轮只走一遍、每步写 NDJSON、压后 token 不降就停」。
- **缓存断点漂移**：见第 3 节。
- **截断切在代理对中间**：Kotlin `String` 索引是 UTF-16 单位，`take(n)` / `takeLast(n)` 可能留下孤立 high/low surrogate，请求体里出现替换字符或被 provider 拒绝。本轮在 `ToolResultTrim` 的 charCap 分支实证并修复。
- **移动端**：PRoot 大输出经管道回传多一次拷贝；针对「Android Agent 大上下文被 LMK」的专门 postmortem 未找到公开资料，相关结论由端侧内存实践外推[16]。

## 6. 与 `main` 源码的逐项对照（2026-12-11 读源码核实）

| 调研项 | 仓库实现 | 结论 |
|---|---|---|
| 分层水位与压缩闸门 | `ContextPolicy`、`CompactionGuard`（比例或绝对节省双判据 + 结构化回执）、`CompactionLedger` | 已具备 |
| 前缀稳定与断点 | `PrefixStability`（工具名排序、canonical、FNV 指纹、volatileSpans）、`CacheBreakpointPolicy`（按模型最小长度）、`CacheWriteCurve`、`CacheHitLedger`（无 usage 不进滚动均值） | 已具备；复核前缺漂移原因归因 |
| 冻结裁剪与观察掩码 | `ContextTrimPlanner`、`ObservationMaskPlan`（只增不减、12,000 字符批量推进）、`ObservationMasker` | 已具备 |
| 约束保留与配对完整性 | `ConstraintPin`（治理约束逐字重注）、`ToolPairIntegrity` | 已具备 |
| 结果卸载 | `ContextOffload`（全文落 filesDir + 沙箱路径占位 + `noticeWithSpill`） | 已具备 |
| 结果硬截断 | `ToolResultTrim`（240 行 / 24,000 字符、head/tail/important） | 复核前 charCap 分支按 UTF-16 切，可切坏代理对 |
| token 账本 | `ContextTokenAccount`（billed / prefill 分列、NDJSON 回放 diff） | 复核前两处生产调用把 usage 缺失记成 0 |
| 413 自愈 | `ContextOverflowGuard` + `hasAttemptedOverflowSelfHeal`（每 run 一次）+ `offloadLargestPartForOverflow` | 复核前只有「一次」门控，无压后复测 |
| 前缀漂移归因 | 复核前只有 `stable` / `first_diff_at` | 缺 |

盘点结论：主流 P0 中的主体能力已在仓库，本轮发现的四个具体缺口都在「边界处理」而非主流程——代理对截断、usage 缺失记账、压后复测、漂移归因。修复范围因此集中在纯 JVM 策略层与两处生产接线，不重写上下文流水线。

## 7. 本轮落地与未落地

已落地：P0-1 的代理对安全截断；P0-2 的 `UsageBasis` 账本与两处生产接线；P0-3 的压后复测（`OverflowRecoveryProbe`）；P1-1 的漂移归因（`DriftReason` + `classify` + `ctx-prefix-drift`）。

未落地：P0-1 的完整形态（沙箱层 1 MiB 落盘上限、内容寻址 artifact、同参折叠；仓库已有 `ContextOffload` 与 `ToolFoldPlanner`，但不是内容寻址）；P0-3 的跨 run 三次熔断（现有门控是 per-run，架构上每次运行最多一次自愈）；P1-2 三级水位与 post-compact 重注预算；P1-3 文件指纹表常驻；P1-5 `ReplayReport` 字节回放；P2 全部（tool RAG、多断点 TTL 感知、子代理深度限制、投机预取、内存反馈闭环）。逐条登记到 `EXCEPTIONS.md` I 节，不宣称通过。

## 8. 证据边界

Claude Code 细节为 B 级，行号随版本漂移，以字段名与终止枚举为准[1][2]；Codex 各模型默认压缩阈值官方未公布[5]；Aider 3 轮反思、SWE-agent 预算来自社区解读，接入前须核当前 config；Keva / DSH 的 750 MB / 300 MB 是各自项目实测，不代表所有 PRoot 方案[16]；投机预取、PRoot 在 Android 13 的上下文吞吐、以及 Android 大上下文触发 LMK 的专门 postmortem 均未找到公开 A/B 或基准。本仓库结论以 `main` 源码与 Actions 运行记录为准；真机 LMK / Doze / 热节流、真实模型任务集、token 节省 A/B 仍未覆盖。

## 来源

[1] Claude Code `src/query.ts` 源码解读（queryLoop / applyToolResultBudget / 九段摘要）
[2] Claude Agent SDK agent-loop 文档及 autocompact 失败计数注释转述 <https://code.claude.com/docs/zh-CN/agent-sdk/agent-loop>
[3] Gemini CLI / Qwen Code 压缩四阶段与社区单工单实测（博客园、cnblogs）
[4] gemini-cli PR #23946（每轮一次压缩 + 压后复测）
[5] Codex `model_auto_compact_token_limit` 配置说明 <https://codexinsider.com/config/model-auto-compact-token-limit>
[6] OpenHands condenser 文档 <https://docs.openhands.org.cn/sdk/arch/condenser>
[7] Roo Code 智能上下文压缩文档 <https://docs.roocode.org.cn/features/intelligent-context-condensing>
[8] Factory, Coding Agent Context Compaction 评测 <https://factory.com/articles/coding-agent-context-compaction>
[9] LangGraph SummarizationMiddleware / ModelCallLimitMiddleware 文档
[10] Anthropic context editing（clear_tool_uses_20250919 / compact_20260112）厂商报告
[11] Anthropic prompt caching 官方文档（断点、TTL、usage 三段定义）
[12] Anthropic 缓存失效层级表与社区漂移源整理
[13] RAG-MCP 按需工具检索实测（平均 −67.0%、最高 −74.2%）
[14] Apache maka PR #5504（usageBasis missing 修复）
[15] OpenAI 兼容流式 `stream_options.include_usage` 与空 choices 末帧
[16] Keva 公开技术说明、DSH 本地引擎说明、端侧推理内存实践
