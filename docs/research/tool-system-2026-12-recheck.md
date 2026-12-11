# 工具系统复核调研（2026-12-11）

本轮复核 2025–2026 年主流 Agent 工具层的实现，用于对照 `ezuoju2-maker/Minis-Agent` 板块 3。仓库已有 `docs/research/tool-system-top-tier-research.md`（12 章、17 维、30 条判据）与 `evals/tool-system-acceptance.md`（两轮闭环）。本文补的是近两年的实现差异、反面案例，以及**逐文件读 `main` 源码后**的对照结论。事实与工程判断分列；无法确认处标注「未找到公开资料」。

## 1. 证据分级与口径

A 级：厂商官方文档、官方 API 参考、已合并的官方仓库 PR 或源码注释（Anthropic 并行工具使用文档、Gemini CLI PR #20701 / #28700、Qwen Code 稳定排序设计文档、MCP 2026-07-28 规范、OpenHands SDK Events 文档、Roo Code 工具组文档、OpenAI Function calling 文档）。B 级：第三方对官方源码的结构化解读（Claude Code 打包产物逆向、Codex `registry.rs` / `parallel.rs` 解读）。C 级：社区实测与基准演讲数据。

Claude Code 不开源，「66 个内置工具」「100K 字符落盘」「8 阶段管道」等数字均为 B 级，版本漂移快，借鉴机制而非具体数字。与板块 2 调研不同，本轮**逐文件读取了本仓库 `main` 的 `tools/` 与 `ui/chat/ChatViewModel.kt`**，因此下文「现状清单」是源码事实，不是基于架构的推演。

## 2. 主流实现的六条共识

**工具数量是崩塌式衰减**：公开基准中 10 个工具约 78% 选择准确率，100 个降到 40% 以下，741 个降到 13.6%[B/C]。Claude Code 用 `ToolSearch` + `shouldDefer`（所有 `mcp__*` 恒延迟）把常驻 schema 从约 15,000 压到约 5,000 token[B]；OpenAI 新增 `allowed_tools`，明确目的是「保持传入工具列表不变以复用 prompt cache」[A]。

**schema 顺序必须稳定**：Qwen Code 以 `schema.name` 主键、`displayName` 次键全局排序，且排序放在 Registry 生成点而非 provider 转换层，用于消除 MCP 渐进发现 / ToolSearch reveal / 重连导致的序列化顺序抖动[A]。MCP 规范同样把「列表顺序不稳定导致重启后缓存一直不命中」列为已知反模式[A]。

**并行由运行时裁决**：Codex 用 turn 级 `RwLock`（读锁并行 / 写锁串行）与 spec 上 `supports_parallel_tool_calls` 裁决[B]；Gemini CLI 把 `wait_for_previous` 暴露给模型[B]；Anthropic 只有 `tool_choice.disable_parallel_tool_use`（非顶层参数）[A]。【判断】手机端 ptrace 下并发收益有限，应默认并发度 1、由 runtime 锁裁决，不信模型声明。

**ID 配对是硬不变量**：缺 `tool_result` 直接 400（`tool_use ids were found without tool_result blocks immediately after`）；并行结果必须按模型发出的原始顺序回灌、靠 ID 而非下标配对[A]。Gemini CLI PR #28700 为防中断插入合成 model turn，结果占位被持久化进历史、模型复读卡死（issue #28927），修复改为「只在出站副本插瞬时 user 边界，不写持久历史」[A]。

**循环检测三级化**：Gemini CLI 第一层用 SHA256(工具名 + 规范化参数 JSON) 连续计数（默认 5），内容层 50 字符滑窗 ≥10 次且间距 ≤1.5×块长；LLM 语义层 2026 年 2 月 PR #20701 上调为 `LLM_CHECK_AFTER_TURNS=40`、间隔 3→10[A]。官方未找到 oscillation 或 `sameResultStreak` 的公开实现，属自设计。

**结果规约与注入隔离**：Claude Code >100K 字符落盘、Snip 替换占位、压缩后重读最近 5 个文件[B]；OpenHands 区分 `AgentErrorEvent`（单次工具错误，回灌可恢复）与致命错误[A]；外部来源内容统一 `<external_content>` 包装并转义内部标签，权限层独立于模型自觉[B]。

## 3. 反面案例与可检测判据

| 坑 | 公开佐证 | 级别 | 判据 |
|---|---|---|---|
| schema 顺序抖动致缓存全失效 | Qwen Code 稳定排序设计文档；MCP 已知反模式 | A | 同工具集两次请求 cache_read 相等 |
| 动态工具集致前缀漂移 | Anthropic「中途加工具破坏缓存」 | A | 前后两次 tools 数组字节相同 |
| 工具描述写时间戳 | 无单一公开 issue；Claude Code 把当前日期放会话级易变层 | B | 描述 SHA 跨重启恒定 |
| tool_use_id 不配对 400 | Anthropic 报错原文 | A | 发起前集合相等断言 |
| 并行结果乱序 | OpenHands 按 `llm_response_id` 合并 | A | 乱序完成注入测试 |
| 取消后工具仍在跑 | Gemini Live BLOCKING 实测 15/15 副作用已提交 | C | 取消后二次采 StateHash |
| 合成占位被持久化 | Gemini CLI #28700 → #28927 → 修复 PR | A | 续聊历史不含占位文本 |
| 结果过大撑爆上下文 | Claude Code >100K 落盘 | B | 单结果 ≤ 预算 15% |
| usage 末帧丢失 | 未找到针对工具调用的公开专论 | 未找到公开资料 | 流结束主动取最终 usage |
| 结果 JSON 序列化不确定 | Gemini policy `argsPattern` 要求稳定 JSON | A | 两种插入顺序字节相同 |

## 4. 与 `main` 源码的逐项对照（2026-12-11 读源码核实）

| 调研项 | 仓库实现 | 结论 |
|---|---|---|
| 工具注册与稳定排序 | `ToolCatalog` 57 个 Entry、`DomainToolIndex` 18 域、`PrefixStability.stableOrder` 按 name 排序 + canonical FNV | 已具备 |
| 延迟加载与检索 | `ToolSearchTool`、`DeferredToolBudget`、`ToolRoutePlanner` 364 条合成 golden | 已具备 |
| 并行与单写者 | `BatchToolOrder.waves`、`TargetWriteLease.predecessorMap` 整批一次算 | 已具备 |
| 参数与命令安全 | `ToolCallPolicy`、`CommandRiskPolicy`、`ExecutionGate`、`McpToolRegistry` / `ToolDefinitionGuard` | 已具备 |
| 错误分类与副作用契约 | `ToolErrorTaxonomy` 8 类、`ToolExecutionContract` 四类 Effect | 已具备，但分类只看前 4K 字符 |
| 结果裁剪与卸载 | `ToolResultTrim`、`ToolResultLimits`、`ContextOffload`、`FrozenPreview` | 已具备，但族名限额不生效、落盘内容被污染 |
| 循环检测 | `ToolLoopDetector`（argsHash / resultHash / oscillation / sameResultStreak）、`ToolProgressSignature` | 已具备 |
| ID 配对 | `ToolPairIntegrity` 检查、provider 层 `ChatCompletionsToolPairing` / `ResponsesToolPairing` | 已具备 |
| 审计与回放 | `ToolAuditReplay` 100 条、正常 / 取消 / 异常三路径共用 `buildToolAuditLines()` | 已具备 |
| 缓存作用域 | `ToolResultCache.setScope(sessionId)`、`TOOL_SCHEMA_VERSION` | 已具备（版本仍是手动常量） |
| 能力门禁与内容边界 | `SandboxCapabilityContract`、`DeviceCapabilityContract`、`WebContentBoundary` | 已具备，未在本轮逐项验收 |
| 观测 | `ToolHealth` per-tool rollup、`tool-audit` / `tool-error` / `tool-contract` NDJSON | 已具备，但结果预算未命中不可见 |

盘点结论：两轮前序闭环已把工具层主体做完整，本轮三个真实缺口都在「结果加工链的边界」，不是主流程缺失。修复因此集中在纯 JVM 策略层与两处生产接线，不重写工具分发。

## 5. 本轮发现的三个真实缺口

1. **错误分类只看头 4,000 字符**。`ChatViewModel.kt:8772` 把完整 `result.output` 传给 `ToolErrorTaxonomy.classify`，后者内部 `output.take(4000)` 只扫头部。构建日志、测试输出、SELinux 拒绝的决定性错误行常在尾部（`ToolResultTrim` 本身特意保留尾部 important 行），导致分类为 UNKNOWN，模型只得到「不要盲目重试」而不是 `SELF_CORRECT` / `NO_RETRY` 的可操作恢复。
2. **族名限额用精确查找，形同虚设**。`ToolResultLimits.TABLE` 的 `memory` / `sessions` / `web_search` / `browser_use` 是族标签，而 `ToolCatalog` 实际注册 `memory_write` / `memory_get` / `history_search` / `browser_headless` / `session_goal`；`grep` / `glob` / `memory` / `web_search` / `sessions` 五个 key 不在 57 个 Entry 名中。精确查找让这些工具静默落到 `DEFAULT`（300 行 / 24,000 字符），比意图的 200 行 / 8,000–14,000 字符更宽松，且没有任何日志能看出「专用预算从未生效」。
3. **截断落盘保存的是加工后文本**。8848 行把 `outputForLlmWithRecovery` 写入 offload 文件，而该变量已拼接 loop warning、tool-title reminder、`[recovery: ...]` 提示与 `ToolExecutionContract.addendum`；`noticeWithSpill` 又告诉模型可用 `file_read` 读回「完整输出」，于是模型会把我们写给它的指令当成工具原始数据。

## 6. 本轮落地与未落地

已落地：`ToolErrorTaxonomy` 有界且不相交的 head 4K + tail 4K 扫描窗口（`scanWindow`）、`Verdict.scanChars` / `tailWindowUsed` 与 NDJSON 两列；`ToolResultLimits` 的 `FAMILY` 前缀匹配（精确优先）、`match()` / `ruleFor()` / `line()` 与每轮 `tool-limits` 诊断；落盘改存 `result.output` 原始全文；19 条新增用例含 4 条源码接线锁定，其中「只看头窗真的会漏判」「族名工具确实落到 DEFAULT」先证明 fixture 可失败。

未落地（登记到 `EXCEPTIONS.md` J 节）：`CapabilityProbe` 启动探针与三态能力门禁的逐项真机验收；`CompletionBuilder` 的集合相等协议断言与乱序完成注入；合成 cancelled 结果的 outbound-only 边界与取消后二次 StateHash；`ToolTxn` 字节级重放与幂等键重放；`Canonical.json` 统一序列化；freeform apply_patch 的完整文法校验；真机 arm64 / 2 GB / Doze、真实模型 golden、wire 断点改写、真机多会话并发注入；`TOOL_SCHEMA_VERSION` 仍是手动常量而非 `schema_sha256`。

## 7. 证据边界

Claude Code 全部数字为 B 级第三方逆向；Gemini CLI 的 LLM 语义层阈值以 2026-02 PR #20701 为准，端侧不实现；工具数量衰减数据来自 BFCL / RAG-MCP / 演讲纪要，非本仓库实测；「usage 末帧丢失」未找到针对工具调用场景的权威公开专论；PRoot 在 Android 13 的 ptrace 开销与未来 `PROT_EXEC` / seccomp 收紧风险为 C 级，无权威基准。本仓库结论以 `main` 源码与 Actions 运行记录为准，不以合成 golden 冒充真实 provider 任务集。

## 来源

[1] Anthropic《并行工具使用》《工具使用故障排查》（`disable_parallel_tool_use`、ID 配对报错原文）
[2] Gemini CLI PR #20701（LLM 循环检测阈值）、#28700 与 issue #28927（合成占位持久化事故）、#4831（哈希键）
[3] Codex `tools/registry.rs` / `parallel.rs` 第三方逐文件解读（RwLock、freeform apply_patch）
[4] Qwen Code `stabilize tool schema declaration order` 设计文档（按 `schema.name` 全局排序）
[5] MCP Specification 2026-07-28 server/tools（`tools/list`、`listChanged`、`annotations`、`cacheScope`）
[6] OpenHands SDK Events 文档（Action / Observation、`source` 与 `role` 解耦、`AgentErrorEvent`）
[7] Roo Code 官方文档（工具组与 Ask / Architect / Code / Orchestrator 模式）
[8] OpenAI Function calling 文档（`strict`、`parallel_tool_calls:false`、`allowed_tools`）
[9] Claude Code 源码分析（ToolSearch / shouldDefer、100K 落盘、external_content、deny 优先）
[10] BFCL / RAG-MCP / AI Engineer 工具数量与选择准确率数据
[11] Proot-distro issue #5427 与端侧 PRoot 实践（Android 无 root 能力边界）
