# 审计与安全边界复核调研（2026-12-11）

本轮复核 2025–2026 年主流 Agent 的审计与安全边界实现，对照 `ezuoju2-maker/Minis-Agent` 板块 4。仓库已有 `docs/research/security-audit-top-tier-research.md`（13 章、16 维、30 条判据）与 `evals/security-audit-acceptance.md`（两轮闭环，19 维 9.01）。本文补的是「低误报」这一侧：用户对本板块的硬要求是**策略不要设得太死，避免正常命令被误判或触发安全拦截导致任务效率下降，做精准化判断与可观测处置，而非一刀切阻断**。事实与工程判断分列；无法确认处标注「未找到公开资料」。

## 1. 证据分级与口径

A 级：厂商官方文档、官方 API 参考、已合并的官方仓库 PR 或源码注释（Anthropic 并行工具使用文档、Gemini CLI policy engine 与 PR #17737、OpenHands「Confirm, don't block」、MCP 规范、OTel GenAI wide event）。B 级：第三方对官方源码的结构化解读（Claude Code 打包产物逆向、Codex `registry.rs` / `parallel.rs` 解读）。C 级：社区实测、issue 复现与基准纪要。

与板块 1–3 不同，本轮**逐文件读取了 `main` 的 `CommandRiskPolicy.kt`、`SandboxGuard.kt`、`ExecutionGate.kt`、`ToolCallPolicy.kt`、`CommandApprovalPolicy.kt`、`SecurityNoiseRollup.kt`、`ChatViewModel.kt` 生产接线**，因此「现状清单」是源码事实，不是架构推演。误报结论另用可重跑的语料复刻脚本量化，不靠推测。

## 2. 主流实现的决策模型

**Claude Code**：七层闸门（Trust Dialog → 权限模式 → 规则匹配 → Bash AST → 工具级校验 → 沙箱隔离 → 用户确认），规则形态为精确 / 前缀 `:*` / 通配 `*`，deny 永远优先。关键低误报设计：tree-sitter AST 对 `$( )`、变量展开、控制流等「too-complex」结构只转人工确认而非直接拒绝；**沙箱开启时沙箱内的 Bash 直接跳过 ask 规则**；权限确认用 UI / Hook / 分类器三方竞速 + 200ms 防误触[B]。

**Gemini CLI**：policy engine 五层 tier（Built-in 1 / Extension 2 / Workspace 3 / User 4 / Admin 5），`final_priority = tier_base + toml_priority/1000`，五层不串层；`argsPattern` 对**稳定 JSON 序列化后的参数**做正则，而不是整条命令串；approval mode 有 `plan < default < autoEdit < yolo` 偏序[A]。非交互模式下把 ask 无条件转 deny 曾导致正常自动化任务整体失败（issue #5382，PR #17737 修复）[A/C]。

**OpenHands**：明确写「Confirm, don't block」，UNKNOWN 默认问用户而非拦；`security_risk` 字段随 ActionEvent 落审计[A]。**Codex CLI**：`approval_policy` 与 sandbox 策略分离，never 回灌给模型可操作错误[A/B]。

## 3. 误报的真实代价（本板块重点）

有硬证据的三类：

1. **确认疲劳 → 用户关掉安全**。社区实测记录「一天第 40 次批准 `ls`」后直接切 `--dangerously-skip-permissions`[C]。误报的终点不是多一次点击，而是安全被整体绕过。
2. **ask 转 deny 导致任务归零**。Gemini CLI issue #5382 / PR #17737[A/C]；Minis-Agent 自身 issue #358 是一次 180s 超时后该会话 shell 永久挂死（是否已修复以仓库实时状态为准）。
3. **整串正则把「数据」当「动作」**。本轮用可重跑语料在 `main` 上实测：`SandboxGuard.isWriteCommand` 在 READ_ONLY 模式把 `grep -rn "rm" ./src`、`grep -rn "cp" ./src`、`echo "touch"`、`cat mv.txt`、`grep -w tee Makefile`、`which rm`、`cat a.txt 2>/dev/null` 全判成写命令并**直接阻断**；`CommandRiskPolicy` 把 `echo $(grep -rn kill ./src)` 与 `eval "$(cat build-kill-list.txt)"` 判成 WARN 弹窗。这是本轮修复的直接依据，不是假设。

量化口径：误报率需要决策日志 + 真值标签，至少记录 `ask_rate` / `deny_rate` / `repeat_deny` / `bypass_rate`[B/C]；`SecurityNoiseRollup.falsePositiveCandidates()` 的「deny≥5 且 allow=0 且单工具」判据在 SAFE 决策不进 rollup 时恒真，是口径失真，不是检测能力。

## 4. 精准化判断：十条可落成 Kotlin 纯函数的手段

调研报告给出完整十条，本轮落地其中五条：

| 手段 | 消除的误报根因 | 本轮落地 |
|---|---|---|
| 1 安全包装剥离后再匹配 | `timeout 5 ls`、`env FOO=1 git status` 被整串正则误判 | `CommandIntent.stripWrappers`，`env LD_PRELOAD/PATH/BASH_ENV` 不剥且降 confidence |
| 2 子命令规范化 | `git -C . status` 被当成 git 写；`python3 -c` 读 JSON 被当成写 | `gitSubcommand`、`hasInlineWrite` 只看脚本体写特征 |
| 3 引号感知分段 + 聚合 | `grep -rn "rm" ./src` 里 `"rm"` 是数据 | `splitSegments`、`classifySegment` 只在命令位判定 |
| 4 重定向按目标分类 | `2>/dev/null`、`echo x > /dev/null` 被当写 | `redirectTarget` + `SINKS`，`-O-` 与 `2>&1` 不算写 |
| 7 只读集合按实际执行面扩展 | `cat mv.txt`、`which rm` | 写动词只在 argv0 命中 |
| 8 置信度只降提示不降 DENY | 能力缺失被误读为危险 | `confidence` 80/95/100 三档，不参与 verdict |
| 9 同 key 会话内去重提示 | 反复弹窗 | 未落地，登记例外 |
| 10 事后状态校验纠偏只读 | 只读误判无法自纠 | 未落地，登记例外 |

**必须放弃**：tree-sitter JNI（体积 / aarch64 构建成本，且 PRoot 里跑的是 busybox ash，用 bash 文法判定反而制造文法错配型误报）、ML classifier（不可解释、与可回放冲突）[工程判断]。Android 无 root 下的硬边界实际是 app uid + SELinux，PRoot 只防误操作不防逃逸，不应对策略层提不现实的要求[C]。

## 5. 可观测处置与审计完整性

审计事件字段规格（调研报告附录 CSV）：`seq` / `prev_digest` / `digest` 哈希链、`event_id` 幂等键、`session_id` + `turn` + `tool_use_id`、`policy_version` / `tier` / `rule_id` / `final_priority` / `matched_pattern`、`decision` / `reason_code` / `confidence`、`args_hash` + `argv_redacted`、`state_hash_before/after`、`user_confirmation`、`latency_ms`。单条 ≤512B，目录 quota 8MiB、总量 32MiB，超限写 `DROP_MARK` 不静默丢；raw argv 永不落盘[工程判断初值，需真实会话分布校准]。

拒绝时必须给「可操作错误回灌」（`how_to_fix` / `alternatives`），否则模型会生成更刁钻的绕过命令[A/B]。取消 / 超时必须写终态事件且 `outcome=UNKNOWN` 而非「未执行」；WAL 冷启动对未 settle 的调用判 UNKNOWN，绝不重放不可逆调用[A]。

## 6. 反面案例与公开佐证

| 坑 | 佐证 | 级别 |
|---|---|---|
| 整串正则把搜索词当写命令 | 本轮 `main` 语料实测 | 源码事实 |
| 非交互模式 ask 无条件转 deny | Gemini CLI #5382 / PR #17737 | A/C |
| 合成占位被持久化导致复读 | Gemini CLI #28700 → #28927 | A |
| Agent 改写自己的 autoApprove 配置 | CVE-2025-53773 | A |
| MCP 规则名与实际执行面失配致 deny 失效 | CVE-2026-125271 | A |
| 超时被当成未执行、进程组未杀 | Minis-Agent #358 | C |
| 确认令牌可重放 | 未找到公开 CVE 或规范 | 未找到公开资料 |

## 7. 与 `main` 源码的逐项对照（2026-12-11 读源码核实）

| 调研项 | 仓库实现 | 结论 |
|---|---|---|
| 执行前单一强制点 | `ExecutionGate.evaluate` 在 `executeToolCached` 内、副作用之前；DENY 是硬闸 | 已具备 |
| 审计哈希链与头锚 | `AuditChain` / `AuditIntegrity` / `audit-head.json` 冷启动校验 | 已具备（头锚仍是文件） |
| 取消 / WAL | `PendingWAL` 500 次取消、`LoopErrorPolicy` | 已具备 |
| 注入与脱敏 | `InjectionDefenseSuite` 400 条、`TraceRedaction` 200 样本、`SecurityReplayLedger` 100 条 | 已具备 |
| 路径与 tar | `PathAccessPolicy` 2,000 路径、500 tar 夹具 | 已具备 |
| 命令风险分级 | `CommandRiskPolicy` 三级（SAFE/WARN/BLOCK）、稳定 `rule` id、guidance | 已具备，但 substitution/eval 用整串正则 |
| 沙箱模式 | `SandboxGuard` 三模式、`ABSOLUTE_PATH` 系统路径校验 | 已具备，但 `isWriteCommand` 整串正则 |
| 审批 | `CommandApprovalPolicy` 五种模式、会话 TTL、tainted 降级 | 已具备 |
| 噪声与误报 | `SecurityNoiseRollup` 按 rule 聚合、`falsePositiveCandidates()` | 已具备，但 SAFE 决策不进 rollup，allow 恒 0 |
| 工具分级 | `ToolCallPolicy` 三 tier、MCP 悲观默认 | 已具备（28 个 WARN 工具一律 ASK） |

盘点结论：前两轮已把审计完整性、硬闸、注入、路径、WAL、回放做完整；本轮三个真实缺口都在「判定精度与决策可观测」，不是审计链缺失。

## 8. 本轮真实落地与未落地

已落地：`tools/CommandIntent.kt` 纯 JVM 精准判定层；`SandboxGuard.isWriteCommand` 与 `CommandRiskPolicy` 的 substitution/eval 判定改走它，删除两处整串正则死代码；`ChatViewModel` 每次 shell 输出 `command-intent` NDJSON（含 `write_reason` / `stripped_wrappers` / `confidence` / `dynamic_risky_verb`，不含原始命令）；SAFE 决策进 `SecurityNoiseRollup` 形成 allow 基线。25 条误报注入语料 + 10 例意图层 + 4 条接线锁定全部可失败。

未落地（登记 `EXCEPTIONS.md` K 节）：WARN/ALLOW_COND 软策略与同 key 去重、SHADOW 模式与规则上线门禁、CapabilityProbe 启动探针、`ToolTxn` 字节级重放、`Canonical.json` 统一序列化、确认令牌单次消费绑定 args_hash、`tier*1000+priority` 数值化优先级、三方竞速 + 200ms 宽限、误报率真值标签与真实会话分布校准、`assess(command)` 未传 cwd（按落点判定 `rm -rf ../..` 的能力存在但生产用默认 `/root`）、28 个 WARN 工具一律 ASK 未做分级、真机 / 真实模型 ASR / Keystore 信任根 / 大规模语料。

## 9. 证据边界

Claude Code 全部数字为 B 级第三方逆向，版本漂移快；Gemini CLI 的 tier 公式与 argsPattern 为 A 级；误报疲劳数据为 C 级社区实测；「确认令牌重放」未找到公开 CVE；8MiB/32MiB quota、confidence 80/95/100、shadow 样本 200 条均为工程初值而非标准；PRoot 在 Android 13 的 ptrace / `PROT_EXEC` / seccomp 收紧风险为 C 级，无权威基准。本仓库结论以 `main` 源码、可重跑语料与 Actions 运行记录为准；合成注入集不冒充真实模型 ASR。

## 来源

[1] Anthropic《并行工具使用》《工具使用故障排查》；Claude Code 权限模式与 tree-sitter 分析（B 级逆向）
[2] Gemini CLI policy engine 文档、PR #17737 / issue #5382；`final_priority` 与 approval mode 偏序
[3] OpenHands SDK Events / security_risk 文档；「Confirm, don't block」
[4] Codex CLI `approval_policy` / sandbox 策略（B 级源码解读）
[5] MCP Specification 2026-07-28；OTel GenAI wide event 约定
[6] CVE-2025-53773、CVE-2026-125271
[7] Minis-Agent issue #358；BFCL / RAG-MCP 工具数量与误报数据（C 级）
[8] Claude Code 打包产物逆向：只读集合、沙箱内跳过 ask、200ms 防误触（B 级）
