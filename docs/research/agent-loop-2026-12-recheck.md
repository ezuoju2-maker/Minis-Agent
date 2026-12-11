# Agent 主循环架构复核调研（2026-12-11）

本轮复核的范围是 2024–2026 年主流编码 Agent 的主循环骨架、终止裁决、防卡死、续跑与端侧裁剪。仓库此前已有 `agent-loop-top-tier-research.md`（14 维对照、26 条判据），本文补的是近两年的实现差异与反面案例，并给出与本仓库 `main` 源码的逐项对照。文中「事实」与「工程判断」分开写，来源见文末。

## 1. 四类循环骨架

| 流派 | 代表 | 循环载体 | 终止裁决者 | 安全落盘点 |
|---|---|---|---|---|
| 薄循环厚外壳 | Claude Code、Codex CLI、Gemini CLI / Qwen Code | while + 不可变 State | 模型 + 硬上限 + hook | 每轮消息落 transcript / rollout |
| 状态机 + 审批队列 | Cline / Roo Code、Cursor Agent | 显式状态枚举 | 状态转移表 | ask 时刻 |
| 事件溯源 | OpenHands | 事件流消费 | StuckDetector + 预算 | 每个事件 |
| 图 + 检查点 | LangGraph、AG2、Devin Workflows | 回边 / super-step | 条件边 + max_round | super-step 边界 |

Claude Code 的 `queryLoop()` 是 `while(true)` 异步生成器，靠不可变 `State`（`messages`、`turnCount`、`transition`、`maxOutputTokensRecoveryCount`、`hasAttemptedReactiveCompact` 等）显式化终止与恢复路径，公开可确认 7 种终止原因：`completed`、`blocking_limit`、`aborted_streaming`、`model_error`、`prompt_too_long`、`image_error`、`stop_hook_prevented`，另有 `max_turns` 与预算类终止 [1][2]。Codex CLI 的 `run_turn` 用 `FuturesOrdered` 边流边派工具，Session 注释明确「一次最多一个活跃任务，可被用户输入打断」[5]。Gemini CLI / Qwen Code 用 `MAX_TURNS = 100` 硬顶 + AsyncGenerator，流中重试 `maxAttempts = 4`（1 首发 + 3 重试）[3][4]。

## 2. 预算与终止的公开口径

| 系统 | 参数 | 公开值 |
|---|---|---|
| Claude Agent SDK | `max_turns` / `max_budget_usd` | 默认无限制，预算覆盖子代理 |
| Claude Code 记忆子代理 | `maxTurns` | 5 |
| Gemini CLI / Qwen Code | `MAX_TURNS` | 100 |
| Claude Code | 输出截断恢复 | 最多 3 次 |
| Cline | 重复调用硬阈值 | 连续 5 次 |
| Roo Code | 失误后 guidance 上限 | 3 次 |
| OpenHands | 重复动作-观察 / ABAB 震荡 | >4 次 / >6 周期 |

SDK 的「无限制」是默认值，不是产品内部值；超出上限的那一轮响应仍会完成并计费 [1]。LangGraph 的 `recursion_limit` 按 super-step 计数而非 LLM 调用次数，并行节点共享一步 [10]。AG2 用 `max_turns` / `max_round` / `is_termination_msg` 三种终止并存 [11]。

## 3. 防卡死：指纹、双阈值与震荡窗口

Cline 用「工具名完全匹配 + 参数 SHA-256 + 连续计数」两级阈值：软阈值 3 次注入警告，硬阈值 5 次 `abortTask()`；注释说明单级阈值会误杀网络超时后的合理重试 [9]。OpenHands StuckDetector 默认开启，识别 5 类卡死，其中 A→B→A→B 的 2 周期震荡用单次哈希抓不到，必须保留最近 N 个指纹的窗口 [7]。Roo Code issue #8148「roo stops working and burns tokens」的修复是 PR #8150：新增 `consecutiveMistakeGuidanceCount` 与上限 3，成功执行工具时清零 [8]。

其它可复用的反面案例：审批做成主循环里的 `suspend` 等 UI 回调，Activity 重建后回调丢失、循环永久挂起（LangGraph 的 `interrupt()` 在快照落地之后才暂停，Cline 把等待做成 `WAITING_FOR_INPUT` 状态）[12]；工具失败用 `throw` 会被 Cline 计为 mistake 并累积触发误停，应把错误当结构化数据返回；取消时不为未完成的 tool_use 合成 tool_result，下一轮请求会因 assistant/tool 配对不完整被 API 拒绝 [2]。

## 4. 编排、续跑与端侧裁剪

2025 年后的共识是不做一次性大计划：Claude Code 把规划降级为 `update_plan` 工具与 plan mode，Codex 用 `turn_diff_tracker` 每轮汇总 diff，Aider 把反思内嵌为「改动后跑检查、失败带错误回模型，默认 3 轮」[2][5]。子代理的主流语义是独立上下文、只回摘要、预算计入父级。并行工具调用普遍是「读并发、写串行」[2]。

续跑三条路线：transcript/rollout 全量落盘后 resume（Claude Code / Codex）、checkpointer 快照 + `Command(resume=...)`（LangGraph）、按提示哈希确定性重放（Devin Workflows）[13]。

Android 侧真正的坑多在循环之外：Keva 公开记录 PRoot 的 ptrace 与 Bun JIT 冲突，改用 rootfs 的 `ld-linux-aarch64.so.1` 桥接直启；同类方案把 npm/pnpm 缓存 bind 到应用缓存区，否则缓存落进 guest 层本体历史上膨胀过几百 MB；公开实测运行时解压约 750 MB、引擎峰值约 300 MB [14][15]。对单 APK、单用户、单任务，图执行器、事件树分叉与并发子代理都属于过度设计 [10][13]。

## 5. 可集成清单（按优先级）

P0：不可变 LoopState + 显式 StopReason；四重预算每轮预检且重试共用剩余预算；指纹窗口去重 + ABAB 震荡检测；工具错误当数据返回；审批态落盘而非 suspend；取消时合成 tool_result；工具结果硬截断 + 全文落盘；每轮检查点含回滚锚点。

P1：一次式 compact（最多 2 次）；输出截断「提额 → 续写 → 停」三段；收尾 `verifyCommand` 仲裁；读并发写串行且并发度封顶；plan 存本地、每轮只回当前 step；同步子任务限轮次、只回摘要；guidance 计数上限 3；NDJSON 单写者 + 分片轮转；PRoot 缓存与 user-data 分离；linker/supervisor 前置校验。

P2 明确不做：LangGraph / AG2 图执行器、状态树分叉、多子代理并发扇出、远程 Brain + Devbox。理由见第 4 节。

## 6. 与本仓库 `main` 的逐项对照（2026-12-11 读源码核实）

| 调研项 | 仓库实现 | 结论 |
|---|---|---|
| 不可变 State + 显式终止 | `agent/loop/LoopStateMachine.kt`：10 相位、8 级 `StopPriority`、`ALLOWED` 迁移白名单、sealed `Terminal` | 已具备，优于纯 while |
| 退出阶梯 | `agent/loop/TurnDecision.kt`：12 条 `PRECEDENCE` + 完成契约 | 已具备 |
| 多维预算 | `agent/loop/TurnBudget.kt`：轮次 / 工具 / 墙钟 / token / 连续失败，取最大利用率，`WRAP_UP → CRITICAL → EXHAUSTED` | 已具备 |
| 指纹 + 震荡 + 失败游程 | `agent/ToolLoopDetector.kt`：`argsHash` / `resultHash` / `oscillation`(2 周期) / `sameResult`(4) / `failureStreak`(5) / novelty drained | 已具备，覆盖 OpenHands 5 类中的主要 3 类 |
| 审批不阻塞 | `agent/approval/ApprovalCoordinator.kt`：`Pending` / `Resolution` / `expireOutstanding`，非 suspend | 已具备 |
| 读并发写串行 | `ChatViewModel.kt`：`Semaphore(10)` + `TargetWriteLease` 前驱链 + `BatchToolOrder.WRITERS` | 已具备，并发度高于建议的 2 |
| 取消与终态封存 | `emitAbortedArtifacts()` 在 `NonCancellable` 下封存终态、排空 `LoopEffectLog`、输出 `loop-replay` | 已具备 |
| 可恢复与幂等 | `LoopEffectLog` / `CheckpointLedger` / `LoopReplayVerifier` / `SessionCheckpoint` 写前 journal | 已具备；`CheckpointLedger` 生产接线仍只在测试中，2026-12-10 已撤回不实证据 |
| 每轮 NDJSON 含相位与终止原因 | 复核前 `LoopTrace` 只有 9 列，缺 `phase` 与 `stopReason` | **本轮补齐** |

对照结论：主流 P0 项在本仓库均已落地，唯一明确缺口是每轮轨迹缺少状态机相位与封存后的停止原因；本轮已补 `phase` / `stop_reason` 两列并接入两处调用点。并发度 10 高于端侧建议值 2，属配置取舍，登记为观察项而非缺陷（无真机压测数据前不擅自调小）。

## 7. 证据边界

Claude Code 主循环细节来自官方文档与第三方 `src/query.ts` 源码导读交叉，仓库不开源完整实现，行号随版本漂移，以字段名与终止枚举为准 [1][2]。Codex `turn.rs` / `parallel.rs` 结构来自官方文章与源码解析，未逐行核对最新 main [5]。Devin 内部主循环状态字段、步数上限、反思轮次均未公开，标注「未找到公开资料」[13]。Aider 3 轮反思、SWE-agent 预算来自社区解读，接入前须核当前 config。Keva / DSH 的 750 MB / 300 MB 是各自项目实测，不代表所有 PRoot 方案。本仓库结论均以 `main` 源码与 Actions 运行记录为准；真机 LMK、Doze、热节流、真实模型任务集仍未覆盖，见 `EXCEPTIONS.md`。

## 来源

[1] Claude Agent SDK 官方 agent-loop 文档 <https://code.claude.com/docs/zh-CN/agent-sdk/agent-loop>
[2] Claude Code `src/query.ts` 源码导读（queryLoop / State / 终止条件）
[3] Gemini CLI / Qwen Code `MAX_TURNS = 100` 与会话预算检查（阿里云开发者社区）
[4] Gemini CLI `MID_STREAM_RETRY_OPTIONS`（1 + 3 次）
[5] OpenAI, Unrolling the Codex agent loop；`codex-rs/core/src/session/turn.rs`、`tools/parallel.rs`
[7] OpenHands StuckDetector 文档 <https://docs.openhands.org.cn/sdk/guides/agent-stuck-detector>
[8] Roo Code PR #8150（Fixes #8148）
[9] Cline `loop-detection.ts` / `task/index.ts`
[10] LangGraph checkpointers 文档
[11] AG2 Ending a chat / Nested Chats 文档
[12] LangGraph interrupts 文档
[13] Devin Dynamic Workflows 文档
[14] Keva 公开技术说明 <https://keva.chat/paper/zh>
[15] DSH / DSHBox 本地引擎公开实现说明
[16] Kotlin `supervisorScope` 官方文档
