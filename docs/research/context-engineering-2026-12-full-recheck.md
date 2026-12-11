# 上下文工程全量重走调研（2026-12-11）

本文件是板块 2「全量重走」的第 1 步产出，结论不沿用 `DELIVERY.md` 板块 2 旧简报、`evals/context-engineering-acceptance.md` 的自评分，也不沿用 `docs/research/context-engineering-*` 既有调研的打分。旧文件只作对照。完整 14 来源报告与关键数值 CSV 另存于本次开发工作区（`上下文工程全量重走深度调研.md`）。事实与工程判断分开写，来源见文末，未核实项明确标注。

## 1. 调研范围与方法

覆盖三类资料：一手厂商文档与合并 PR（Anthropic prompt caching / troubleshooting、OpenAI cookbook、Apache maka PR #5504、SWE-agent 官方 history processor、AgentScope Offloader 文档、Manus 原文、OpenHands 官方博客与 condenser 文档）、带 pinned commit 的源码解读（Codex CLI `compact.rs` commit 4389a526、Gemini CLI `packages/core`、Claude Code 社区拆解）、论文报道与社区实测（AKV / BrowseComp-Plus、177-step Langfuse 账本、TencentDB Agent Memory 厂商评测）。另对 Android 13 无 root、LMK / Doze、PRoot 双进程生命周期的上下文恢复约束做了针对性检索。反面案例按「故障表现 → 真实证据 → 防护模式」整理。

## 2. 顶尖方案的硬约束

| 控制面 | 已核实事实 | 对端侧的含义 |
|---|---|---|
| 前缀顺序 | Anthropic：`Cache prefixes are created in the following order: tools, system, then messages`；每请求 ≤4 断点，5 分钟 TTL 写入 1.25×、1 小时 2×、读取约 0.1×；最小可缓存长度按模型 512 / 1,024 / 2,048 / 4,096 四档 [1] | 短系统提示 + 小模型可能永远达不到阈值，不得伪造命中率 |
| usage 口径 | Anthropic `input_tokens / cache_creation_input_tokens / cache_read_input_tokens` 三字段互斥且相加才是总输入；OpenAI `cached_tokens` 是 `prompt_tokens` 子集、不可相加 [1][13] | 账本必须分列，估计值不得进账单 |
| 删历史的代价 | AKV 论文在 BrowseComp-Plus 测得「只留最近 12 轮」为全上下文 1.85× 成本，KV 读取占 82.4% [3]；SWE-agent 官方承认 `last_n_observations` 会破坏 prompt caching，用 `polling` 摊薄 [5] | 裁剪必须单调、批量，不能每 step 滑窗 |
| stub 单调 | 177-step 长任务花 77.3 美元、83%（64.8）为 cache_write；step 7 起 stub 每 step +1 → cacheWrite 从 ~300 涨到 ~12 万/step [4] | stub 决策只增不减、一次批量推进 |
| 压缩 | Claude Code 九段摘要 + 连续失败 3 次熔断 + 压缩后重注最近 5 文件/skills/plan [8]；Codex 默认 75%、只按完整工具批次推进覆盖边界、无收益（<10% 或 32 token）不提交 [7]；Gemini CLI 0.5 阈值、失败后降级为纯截断 [6] | 压缩是事务，先算收益门再提交 |
| 卸载 | Manus 把文件系统视为终极上下文，保留 URL / 路径即可移出正文 [9]；AgentScope 的 `data/{sha256}.png` 按内容哈希去重、按 session_id 隔离 [11]；TencentDB 四层卸载为厂商自报 [10] | 内容寻址 + sidecar + 取回校验 |
| 错账 | maka PR #5504：只读归一化 `finish` 信封、丢弃 `finish-step` 的 provider raw，43 次调用 42 次记为 `usageBasis: missing`，仪表盘全程不动 [2] | usage_basis 三态，missing 不记 0 |
| 配对 | Anthropic 头号请求期错误 `tool_use ids were found without tool_result blocks immediately after` [1] | 取消/中断需合成出站 tool_result，且不得回写已提交历史 |

## 3. 反面案例与防护（逐条可注入）

滑窗致 cache_write 阶梯抬升 [4]、删旧上下文反更贵 [3]、截断切断 UTF-16 代理对（Kotlin `substring` 按 code unit）[11]、usage missing 记成 0 [2]、压缩丢硬约束后被全量重注入吃回收益 [8]、落盘内容混入系统自生成元文本（loop warning / recovery addendum）造成策略漂移、跨会话缓存串味（厂商文档只说明前缀键为模型 + token 序列，**服务端是否按租户隔离未核实**，按最坏情况设计）、wire 断点超 4 个 [1]、压缩后 outbound 未变小仍重试 [7]、并行 tool_calls 被裁掉一半 [1]、中途增删工具打碎前缀 [1]、系统提示插时间戳 [9]。

每条都有对应的防护模式与可失败用例形态，完整表见完整报告第 7 章。证据强度分级：A＝官方文档 / 已合并 PR；B＝厂商源码拆解或自评测；C＝社区实测 / 论文自报 / 单一博客；「未核实」不进评分基线。

## 4. 端侧取舍

成熟可集成：append-only 渲染 + 断点预算、三态 token 账本、单调 stub + 配对校验、内容寻址 artifact（sha256 + sidecar + 原子写 + 取回校验）、每 run 一次溢出门控、增量压缩 + 收益门、检查点事务 + 完整性校验、单子代理隔离。

明确不做：AKV 式 KV 直管（需改推理引擎）、服务端 context editing beta（经网关行为不确定、端侧短会话不划算）、向量长期记忆 / tool RAG（工具定义位于前缀最前端，检索结果变化即整条失效）、Gemini 式三级图式上下文（为 1M 窗口设计）、多子代理并行、投机摘要预取（无公开端侧实证，Doze 下必被杀）。压缩必须发生在前台、在一批工具刚返回且下一次请求未发出的安全点 [7]。

## 5. 与 `main` 源码的逐项对照（本轮读源码核实，不沿用旧简报）

本轮基线：`main` 提交 `cdd31460896b`（另一账号推入的板块 2 代码），本轮在此基础上补完。

| 层 | 文件 | 本轮核实到的实际行为 |
|---|---|---|
| 计量 / 水位 | `ContextPolicy.kt` / `ContextSizeMeter` / `AdaptiveCompactionThreshold` | 分层水位、按模型校准、多模态折算 |
| 压缩 | `CompactionGuard` / `CompactionLedger` / `CompactionBoundaryPlanner` | 比例或绝对节省双判据、COW 边界事件、配对不撕裂 |
| 前缀 | `PrefixStability` / `PrefixChainVerifier` / `CacheBreakpointPolicy` / `CacheWriteCurve` / `CacheHitLedger` | 工具名排序 + FNV 指纹、漂移归因、按模型最小长度校验、177-step 写入曲线、无 usage 不进均值 |
| 截断 | `ToolResultTrim` / `FrozenPreview` / `ToolFoldPlanner` | 码点安全截断、≤2048 冻结预览、重复结果折叠 |
| 账本 | `ContextTokenAccount` | `UsageBasis` 三态、missing 熔断、NDJSON 回放 diff |
| 溢出 | `ContextOverflowGuard` / `OverflowRecoveryProbe` | 400/413 分类、每 run 一次自愈、压后复测拒绝无效自愈 |
| 卸载 | `data/ContextOffload.kt` + `ContextArtifactPolicy.kt` | `cdd31460896b` 已改为内容寻址命名（sha256 前 12 hex）+ sidecar（完整 sha256 / bytes / args_hash / exit_code / created_at）+ 同内容去重；落盘传的是 `result.output` 原始输出，不含模型指令 |
| 单调 stub | `ObservationMaskPlan.kt` + `ChatViewModel.maskStateFile()/persistMaskPlan()/maskPlanForSession()` | `cdd31460896b` 已实现只增不减 + 12,000 字符批量推进，并落 `minis-sessions/<sid>/ctx/observation-mask.jsonl`，进程重启后 `restore()` 恢复 |
| 冻结预览 | `ChatViewModel` 9084 附近 | `cdd31460896b` 改为用真实 `spillPath` 调 `FrozenPreview.freeze()`，不再猜路径 |

**本轮核实到的真实缺口**（不是旧文档转述）：

1. `ContextArtifactPolicy` 的注释承诺「sidecar 让后续读取可以 verify rather than trust」，但 `ContextOffload.persist()` 只按「文件存在 + 长度相等」判复用命中，从不校验已有文件字节与 digest 一致；写入是 `file.writeBytes()` 非原子，sidecar 只在不存在时写。一个被截断 / 污染的等长文件会被当成命中并回给 `file_read`，与调研第 3 节「读取时校验不符即视为损坏」直接冲突。
2. `ObservationMaskPlan.restore()` 只校验 header 的 `policy_version`，逐行采纳任意 `id -> text`。stub 文本会替换掉工具结果进入出站前缀，因此一个被改写的状态文件就是提示注入面；缺 schema、行数与整份完整性校验。
3. `ContextArtifactPolicy.decide()` 的 `argsHash` / `exitCode` 参数在生产调用点均未传，sidecar 两字段恒为空 / null——能力存在、未接线，登记为口径项而非缺陷。
4. 调研建议的 1 MiB 分片：仓库明确选择「不截断内容」（`ContextArtifactPolicyTest.large content is not truncated` 锁定），理由是截断会破坏 `file_read` 取回原始证据的承诺。这是合理的端侧取舍，登记为设计取舍。
5. 旧 `EXCEPTIONS.md` I 段列出的跨 run 三次压缩熔断、三级水位与重注硬预算、文件指纹表、ReplayReport 字节回放、P2 全部、真机 / 真实模型 A/B、wire 断点改写仍未落地，本轮逐项复核后维持例外，不包装成已具备。

## 6. 可集成清单与本轮取舍

| 调研建议 | 本轮动作 |
|---|---|
| 内容寻址 + sidecar + 原子写 + 复用按 digest 校验 | **本轮补齐**：`ContextArtifactPolicy.verify()`；`ContextOffload.persist()` 复用前读回校验、坏文件重写并告警、正文与 sidecar 均 tmp+rename 原子提交、诊断行增 `reuse_verified` |
| 检查点事务 + 完整性校验 / 句柄白名单 | **本轮补齐（掩码状态侧）**：`exportLines()` 增 `schema=2` + 覆盖全部行的 sha256 `checksum`；`restore()` 校验版本 / schema / 声明 stub 数 / 行数 / checksum / 每行可解析，任一不符整份拒绝，杜绝把篡改后的 stub 注入出站前缀 |
| append-only 渲染、三态账本、每 run 一次溢出门控、码点安全截断、配对校验 | 读源码确认已落地且有生产接线与可失败用例，不重复造 |
| 1 MiB 分片、服务端 context editing、tool RAG、KV 直管、投机预取 | 明确不做或登记例外，理由见第 4 节 |
| sidecar 的 args_hash / exit_code、跨 run 熔断、三级水位、文件指纹表、ReplayReport、真机 / 真实模型 A/B | 登记例外，逐条写明已做到什么、差距、需要什么条件验证 |

`checksum` 是本地文件完整性校验，不是 Keystore / 签名信任根：它防的是半写、传输损坏与意外篡改，不防「能写 app 私有目录且知道算法」的攻击者。这一边界如实登记，不写成安全边界。

## 7. 证据边界

- Minis-Agent 的结论全部以本轮读到的 `main` 源码与 Actions 运行记录为准，不引用旧简报自评分作为事实。
- Claude Code 内部细节来自社区拆解（B-），Codex `compact.rs` 上游原始文件未逐行核实，Gemini CLI 数值来自源码解读而非官方；AKV 1.85×、TencentDB 61.38%、OpenHands 2× 分别为论文自报 / 厂商自报 / 厂商评测，均无第三方复现，不进评分基线。
- Anthropic / OpenAI 官方文档页未固定版本号；最小可缓存长度、断点上限、TTL、context editing 行为须带「截至日期 + provider + model」三元组，跨版本复用需重测。
- 「跨会话缓存是否按租户隔离」公开资料未写明，标为未核实并按最坏情况设计。
- 真机 LMK / Doze / 弱网、真实 provider 任务集、端到端取回投毒注入均未验证，见 `EXCEPTIONS.md`。

## 来源

[1] Anthropic prompt caching <https://platform.claude.com/docs/en/build-with-claude/prompt-caching>；troubleshooting <https://platform.claude.com/docs/zh-CN/agents-and-tools/tool-use/troubleshooting-tool-use>（A）
[2] Apache maka PR #5504 邮件归档 <https://lists.apache.org/thread/hmgh65st3d58mods3zlz1hfr4o8nnfsn>（A）
[3] 《Cache Engineering for Agents》论文报道（BrowseComp-Plus 1.85×、82.4%）<https://www.163.com/dy/article/LBV5P8300511AQHO.html>（C+）
[4] 177-step 会话 step 级 Langfuse 账本复盘 <https://news.qq.com/rain/a/20260608A07HSX00>（C+）
[5] SWE-agent history processor 官方文档 <https://sweagent.com/1.0/reference/history_processor_config>（A）
[6] Gemini CLI `packages/core` 源码解读 <https://lin-guanguo.github.io/llm-memory-research/gemini-cli.research/>（B）
[7] Codex CLI `compact.rs` 移植说明（上游 commit 4389a526）<https://www.saturn.pub/insights/34/article-1711.html>（B，上游原始文件未逐行核实）
[8] Claude Code 压缩实现社区拆解 <https://cloud.tencent.com/developer/article/2784371>（B-）
[9] Manus《Context Engineering for AI Agents》<https://manus.im/zh-cn/blog/Context-Engineering-for-AI-Agents-Lessons-from-Building-Manus>（A）
[10] TencentDB Agent Memory 四层卸载（厂商自报）<https://cloud.tencent.com/developer/article/2734855>（C）
[11] AgentScope Offloader 官方文档 <https://docs.agentscope.io/en/versions/2.0.8/building-blocks/context/offload-context>（A）
[12] OpenHands《Context Condensation》官方博客 <https://www.openhands.dev/blog/openhands-context-condensensation-for-more-efficient-ai-agents>（B）
[13] OpenAI prompt caching cookbook 中译 <https://developers.openai.ac.cn/cookbook/examples/prompt_caching_201>（A）
[14] re-prefill 二手解读 <https://developer.cloud.tencent.com/article/2800275>（C，仅作直觉说明）
