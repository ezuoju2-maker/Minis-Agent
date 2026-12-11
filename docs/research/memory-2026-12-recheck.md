# 板块 10 · 记忆体系复核调研（2026-12-11）

> 面向 Minis-Agent（Kotlin Android Agent + PRoot Linux 沙盒）的「记忆」板块。结论分四级：**A 规范定稿 / 官方原文**、**B 实现已支持 / 厂商文档**、**C 论文结论或本项目沿用的既有引用**、**D 待核实**。仓库逐文件核实与落地在 `DELIVERY.md` 板块 10，评分在 `evals/memory-acceptance.md`。

## 摘要

记忆层应当是一个**写入时就能拒绝、召回时强制限额的存储子系统**，不是「模型想写就写、想读就读」的字典。这一板块在**代码层**已被前序提交补强（`MemoryWritePolicy` 写前/召回前策略层、命名空间 tuple、幂等台账、契约升级），但**交付物层整块缺失**：`DELIVERY.md` 只到板块 9、`EXCEPTIONS.md` 只到 O 段、无 `evals/memory-acceptance.md`、无板块 10 调研报告、`CHANGELOG.md` 无条目；`docs/memory.md` 已经预写了指向这三份不存在文件的引用。本轮补齐闭环并做事实勘误。

四条对标结论：

1. **常驻索引必须硬限额、正文按需展开（B）**。Claude Code 会话启动只加载 `MEMORY.md` 的前 200 行或 25KB（以先到者为准）；官方明确 CLAUDE.md 与自动记忆「是上下文，而不是强制执行的配置」[5]。Letta 的核心记忆块带 `chars_limit`，2025 年 4 月起主 agent 不再获得编辑核心记忆的工具，编辑权交给 sleep-time agent [15][16]。
2. **记忆是投毒面，不是文档（C/A）**。AgentPoison 在毒化率 < 0.1% 时取得 ≥80% 攻击成功率 [11]；MINJA 仅靠查询与输出观察即可让 Agent 自己把恶意记录写进记忆库 [10]；OWASP Top 10 for Agentic Applications 2026 把 **ASI06 Memory & Context Poisoning** 单列 [12]。不可信工具输出、网页正文、沙盒 stdout 一律不得直接写长期记忆。
3. **无状态协议不允许隐式会话记忆（A）**。MCP 2026-07-28 移除协议级会话、`Mcp-Session-Id` 与 `initialize`，并禁止把不透明状态句柄当认证；`ttlMs` / `cacheScope` 只对 list/read 类结果必填，`tools/call` 结果不含二者，且 `cacheScope` 不强制访问控制 [6][7]。session namespace 必须由应用自己生成、签名并随请求显式传递。
4. **第一跳召回决定上限，预算超限应拒绝而非截断（C）**。Generative Agents 的失败归因里最常见的是「没能检索到相关记忆」[1]；mem0 的 p95 降 91%、Zep 的 DMR 94.8% 等均为作者自报，harness 不同，**不得写成本仓验收指标** [8][9]。「预算超限拒绝还是降级」无可靠公开量化，按可举证的设计约束处理。

## 一、对标事实（核实口径）

| 结论 | 等级 | 依据 |
|---|---|---|
| 四类记忆（工作/情景/语义/程序性）应分开存储与分开授权 | B/C | [15][16][5][9] |
| MemGPT 虚拟上下文管理（分页换页）；Generative Agents 三因子 + reflection | C | [2][1] |
| A-MEM 原子笔记 + 链接；mem0 抽取—合并—检索；Zep/Graphiti 双时态图、旧事实失效而非覆盖 | C | [3][8][9] |
| Anthropic memory tool 客户端执行：工具类型 `memory_20250818`，六命令 view/create/str_replace/insert/delete/rename，必须拒绝 `/memories` 之外路径 | B | [4] |
| Claude Code `MEMORY.md` 前 200 行 / 25KB；记忆是上下文不是强制配置 | B | [5] |
| ChatGPT 关闭引用聊天记录后，从中记住的信息安排在 30 天内删除；仅删聊天不一定删已保存记忆 | B | [14] |
| MCP 2026-07-28 无状态化、`ttlMs`/`cacheScope` 范围与 `tools/call` 例外、句柄非认证 | A | [6][7] |
| 已废弃特性最早 2027-07-28 或之后首个修订版可移除，活跃安全风险 90 天，HTTP+SSE 3 个月；**「统一 12 个月硬窗口」不准确** | A- | [6]，深研口径修正 |
| ASI06 Memory & Context Poisoning；Agentic Skills AST05 / AST06 / AST03 | A | [12][13] |
| AgentPoison ≥80% / 毒化 <0.1%；MINJA 仅靠交互即可写入 | C | [11][10] |
| 记忆 schema 演进、审计哈希链、备份三元组一致恢复、记忆不得改变工具选择 | 本项目设计约束 | 本轮 CP8/CP9，无公开厂商对应实现 |
| memory tool 的 beta 头与结束 beta 日期、Claude Code 自动整理触发阈值、ChatGPT 单条长度与加密细节、mem0 2026 只增版本号、MINJA 后续 EHR 复盘原文数字、Android 端侧向量索引资源上限 | D | 待核实，不写进断言 |

**口径说明**：深研对「12 个月废弃窗口」给出的是更细的规范表述（最早 2027-07-28 / 90 天 / 3 个月），与板块 8、9 沿用的官方博客「twelve-month minimum window」表述粒度不同。本板块**不改写既有板块结论**，只把它标为 A- 且不写进本板块硬断言；落地前以固定版本的英文 schema 快照复核为准。

## 二、仓库逐文件核实（本轮）

代码层（前序提交 `32f0812` → `20bf59d` → `b9b67de`，逐文件复核均存在）：

- `memory/governor/MemoryWritePolicy.kt`（343 行，纯 JVM，`POLICY_VERSION = board10-2`）：7 级 `Source` 信任度、`normalizeNamespace()` 恰含一个冒号的 tuple、写前 `decide()`、召回前 `admit()` / `recall()`、幂等台账（`byKey` / `bodyHash` / `version` / `conflicts` / `revokedAt`）、tombstone `revoke()`、`DEFAULT_BUDGET_CP=24_000`、`MAX_ENTRY_CP=4_096`、两类 `memory-*-policy` NDJSON 且 `security_boundary:false`。
- 接线：`MemoryRepository.writeMemory()` 在落盘前调 `decide()` 且 `policy.blocked` 即返回；`getMemory()` 构造 `recall()` 决策并在排序前用 `admit()` 过滤候选；`MemoryIngressGuard.scan()` 与 `MemoryRetrieval.rank()` 均未改写。
- 契约：`MemorySurfaceContract` **20 项 / 11 provided / 3 partial / 6 absent**，`POLICY_VERSION = board10-1`（18 个跨板块接线测试锁定的全仓锚点），recheck 新增 `NAMESPACE_ISOLATION_AND_IDEMPOTENT_WRITE` 为 PARTIAL，新增 `partial()` / `partial_names`。
- 既有能力：`MemoryIngressGuard` 16 族扫描 + Unicode Tag / 零宽 / bidi + `admittedBody()` + FNV/SHA-256 全文件 pin；`MemoryRetrieval.rank()` 三因子 + 85/15 词法/短语 + `0.5^(days/30)` 衰减；`HybridMemoryIndex` BM25-ish + signed-FNV 哈希向量 + RRF(k=60)；`MemoryFactRepository.resolveConflict()` / `supersede` / `revision` / `priorValues`；`revokeEntry()` 与删除消息级联撤销。

核实到的真实问题：

1. **交付物整块缺失**：`DELIVERY.md` 无板块 10、`EXCEPTIONS.md` 无 P 段、无 `evals/memory-acceptance.md`、无 `docs/research/memory-2026-12-recheck.md`、`CHANGELOG.md` 无 board 10 条目；而 `docs/memory.md` 已写「Full research: …; scoring: …; six-step brief: DELIVERY.md board 10」，三个引用全部悬空。
2. **四处数字口径不实**（`docs/memory.md`）：Verification 段写「the 19-row contract」，契约实际 20 行；recheck 段写 `MemoryWritePolicyTest`「20 pure-JVM cases」，实际 **19** 个 `@Test`；写「36-cell N×M matrix」，实际 **7 源 × 6 namespace = 42 格**；`(20 / 11 / 3 / 6, partial_names)` 把契约计数与两个测试类的用例数混在一句里。本轮逐条勘误。
3. **store 仍是全局的**：`GLOBAL.md`、日期日志与 `facts.jsonl` 被所有会话共享；namespace 谓词由策略层执行，不是文件系统或 SQLite 约束；`sourceSessionId` 是 in-band provenance。
4. **策略层与既有截断路径并存**：`getMemory()` 仍在 30 KB / 500 行处输出「output truncated at …」提示；硬 `budget-exceeded` 拒绝只在 `MemoryWritePolicy.recall()` 里实现并测试，尚未作为 `getMemory` 的返回句柄。
5. **DUPLICATE 只记账不抑制**：`idemKey = daily:<file>:<timestamp>`，重复判定记一行 NDJSON 但仍追加磁盘（行为对齐既有契约，未改）。
6. **审计与语义缺口**（契约 6 项 ABSENT 保持原状）：无 `AuditChain` 接入、pin 在内存、无语义 embedding / 时序推理 / abstention / consolidation / 图记忆、无真机测量。

## 三、结构决策（为什么不再动源码）

深研给出 A–E 五种结构（A 文件树+索引、B 条目库+策略闸门、C +时序区间、D +后台整理、E +云同步），推荐基线是 B，并明确「写入期 / 召回期 / 分派前」三类判定不得推到运行期失败后 [报告第七、十章]。前序提交已选择**正交加一层 A+C 轻量策略**（`MemoryWritePolicy`）而非把全局 store 物理分区：物理分区会改动磁盘格式、备份/恢复形状与十余个已钉死的契约，且本轮没有真机数据证明收益更大。

本轮结论：**不重新调整整体结构，不再改源码**。理由是三轮 CI 才把策略层收敛到全绿（`32f0812` 编译失败 → `20bf59d` 断言失败 → `b9b67de` 全绿），此时再动源码会把已验证的接线与 18 个跨板块锚点重新置于风险；真正缺的是可审计的交付闭环，而不是又一层策略。把交付物补齐、把不实数字勘误，才是当前改动面最小、举证最硬的一步。

## 四、落地规则 R1–R6（已由策略层实现，本轮核实）

1. **R1 写前决策**：`decide()` 是 `(namespace, 宿主分派的 Source / trust, idempotency key, 容量, 预算, 审批)` 上的确定性函数；不可信 / web / tool-derived 来源 QUARANTINED，畸形 namespace、缺 key、超容量、超预算一律 DENY，绝不截断。等级由宿主分派，投毒正文不能自称重要。
2. **R2 幂等与冲突**：同 `(namespace, key)` 同正文 → `DUPLICATE` 返回原 id 不新增行；同 key 不同正文 → `CONFLICT` 带新版本与冲突计数；`revoke()` 是 tombstone 而非物理删除，撤销的 key 不可复用。
3. **R3 召回前谓词**：`admit()` 要求显式 namespace 谓词；`recall()` 过滤 `trust=0` 与已撤销 id，再花硬 code-point 预算；超限返回 `budget-exceeded` 且**空发布**。`user:profile` 跨会话读需显式审批。
4. **R4 注入边界**：`MemoryIngressGuard` 16 族 + 隐藏 Unicode + `BOUNDARY_NOTICE`；`admittedBody()` 在 POISONED / CONTENT_CHANGED 时扣住原文；写路径查 `TaintLedger.isTainted()` 拒绝已被污染的会话写入。
5. **R5 锚点纪律**：`MemorySurfaceContract.POLICY_VERSION` 保持 `board10-1`，新层自带 `board10-2`；`parseSkillMd` 式既有解析器、ingress guard、recall scorer、fact repository 均不改写。
6. **R6 证据可重跑**：19 条策略单测、6 条源码级接线锁定、1,000 次交替 namespace 召回 0 泄漏、7×6=42 格 N×M 矩阵、契约 20/11/3/6 与 `partial_names`、NDJSON 不泄漏正文。

## 五、反面清单（不应做的事）

1. 把不可信工具输出、网页正文、沙盒 stdout 直接写长期记忆 [12][10]
2. 把记忆里的 hint 当强制约束（「记忆说不许删」就真不删）[5]
3. 召回命中后自动切换工具或自动提权（AgentPoison 链路）[11]
4. 预算超限静默截断正文（制造假事实）[1]
5. 同名 subject 静默覆盖旧条目（丢失不可抵赖性）[9]
6. 只记成功，不记冲突 / 拒绝 / 撤销 [12]
7. 无 TTL、无撤销、无 tombstone，记忆只增不减 [12][14]
8. 跨会话共用 namespace，或 namespace 只写在提示词里不过滤查询 [12][13]
9. 记忆正文无边界标记直接拼进系统提示词 [15]
10. 把 mem0 / Zep / AgentPoison 等自报跑分写成自有达标 [8][9][11]
11. 依赖传输层 session id 或 `initialize` 维持隐式会话记忆 [6]
12. 把 `ttlMs` 当记忆过期、把 `cacheScope: private` 当访问控制 [6]
13. 审计链里写记忆明文，或导出文件含已撤销条目正文 [14]
14. 记忆 schema 变更直接改表、旧数据读不出来就丢弃 [6]
15. 让模型在召回期重算 importance 或现抽现算嵌入 [16]
16. 技能包 / MCP server 自带文档获得与用户同级的记忆写入权 [13]
17. 备份恢复后已撤销记忆「复活」、审计链与记忆库不同代际 [12]
18. 用向量相似度跨 namespace 兜底「查不到就全库搜」[12]

## 六、CP1–CP10 与本轮落点

| 检查点 | 本轮可举证落点 |
|---|---|
| CP1 唯一 id / 版本 / schema | `digestOf` 稳定 id + `version` 单调；导出 schema 契约未做（例外） |
| CP2 冲突不静默覆盖 | `CONFLICT` + `conflicts` 计数；`MemoryWritePolicyTest` |
| CP3 来源标注与必填字段 | 7 级 `Source` 由宿主分派；畸形 namespace / 缺 key 必 DENY |
| CP4 不可信来源不得写 | `QUARANTINE` 判定 + `TaintLedger` 写门；42 格矩阵 |
| CP5 预算超限拒绝、索引不含正文 | `budget-exceeded` 空发布；`line()` 只写计数 / 理由码 |
| CP6 两段式召回与可复现打分 | `MemoryRetrieval.rank()` 纯函数 + golden `evaluate()`；`EvalGoldenBehaviorTest` |
| CP7 TTL / 过期 / namespace 隔离 | `admit()` 谓词 + 1,000 次交替召回 0 泄漏；30 天衰减 |
| CP8 撤销后不可召回与恢复一致性 | tombstone `revoke()`；备份 generation 三元组未做（例外） |
| CP9 记忆不得改变工具选择与权限 | 文档级约束；工具注册仍由意图 / schema / 分派前策略决定 |
| CP10 NDJSON 不泄漏正文、审计链可重放 | 两类 `memory-*-policy` 行 19 条用例校验；`AuditChain` 未接（例外） |

## 七、证据边界

- **A 规范定稿**：MCP 2026-07-28 无状态化、句柄非认证、`ttlMs`/`cacheScope` 范围与例外 [6][7]；OWASP ASI06 / AST05 / AST06 [12][13]。「12 个月」细粒度口径标 A-，不写进硬断言。
- **B 实现已支持**：Anthropic memory tool 六命令、Claude Code 200 行 / 25KB、ChatGPT 30 天删除、Letta 核心块与 sleep-time 权限收敛 [4][5][14][15][16]。
- **C 论文结论 / 沿用引用**：三因子、分页、A-MEM、mem0、Zep、MINJA、AgentPoison、Generative Agents；仓库 `docs/memory.md` 既有 LongMemEval / MINJA EHR 例等引用未独立复核。
- **D 待核实**：beta 头与结束日期、自动整理阈值、ChatGPT 加密细节、mem0 2026 版本号、MINJA EHR 原文数字、Android 端侧向量索引资源上限、预算超限拒绝 vs 降级的行业量化。
- **未做**：物理分区、语义 embedding、时序推理、abstention、consolidation、图记忆、`AuditChain` 接入、真机与 LongMemEval 类攻击语料实测。逐条见 `EXCEPTIONS.md` P 段。

`docs/memory.md` 的 Known gaps 与本轮 P 段互为补充；契约 6 项 ABSENT 保持原状，策略层不包装成安全边界。

## 来源清单

[1] Generative Agents: Interactive Simulacra of Human Behavior（recency/relevance/importance + reflection），arXiv:2304.03442，https://arxiv.org/pdf/2304.03442.pdf
[2] MemGPT: Towards LLMs as Operating Systems（virtual context management），arXiv:2310.08560，https://arxiv.org/pdf/2310.08560.pdf
[3] A-MEM: Agentic Memory for LLM Agents，arXiv:2502.12110，https://www.alphaxiv.org/abs/2502.12110
[4] Memory tool（client-side, memory_20250818, 六命令, /memories 路径约束），Anthropic Claude Platform Docs，https://platform.claude.com/docs/en/agents-and-tools/tool-use/memory-tool
[5] Claude Code 记忆（MEMORY.md 前 200 行 / 25KB；上下文而非强制配置），Anthropic，https://code.claude.com/docs/zh-CN/memory
[6] MCP 2026-07-28 变更逐条转述（无状态、ttlMs/cacheScope、废弃窗口、句柄非认证），Microsoft MCP Azure Security Guide，https://microsoft.github.io/mcp-azure-security-guide/whats-new
[7] MCP Specification 2026-07-28 Changelog（前版 2025-11-25），Model Context Protocol，https://modelcontextprotocol.io/specification/2026-07-28/changelog
[8] Mem0: Building Production-Ready AI Agents with Scalable Long-Term Memory，arXiv:2504.19413，https://arxiv.org/pdf/2504.19413v1.pdf
[9] Zep / Graphiti: A Temporal Knowledge Graph Architecture for Agent Memory，arXiv:2501.13956，https://arxiv.org/pdf/2501.13956v1.pdf
[10] MINJA: Memory INJection Attack，arXiv:2503.03704，https://arxiv.org/pdf/2503.03704.pdf
[11] AgentPoison: Red-teaming LLM Agents via Poisoning Memory or Knowledge Bases，arXiv:2407.12784，https://arxiv.org/pdf/2407.12784
[12] OWASP Top 10 for Agentic Applications 2026 · ASI06 Memory & Context Poisoning，https://nhimg.org/owasp-agentic-top-10-asi06-guide
[13] OWASP Agentic Skills Top 10（2026 年 8 月），https://genai.owasp.org/
[14] ChatGPT Memory FAQ（关闭引用后 30 天内删除；仅删聊天不一定删已保存记忆），OpenAI Help Center，https://help.openai.com/en/articles/8590148-memory-faq
[15] Letta Memory Blocks（label/description/value/limit、read_only），https://docs.letta.com/v1-sdk/memory/memory-blocks
[16] Letta Sleep-time Agents（2025-04-21，主 agent 不再编辑核心记忆），https://www.letta.com/blog/sleep-time-agents
[17] 本轮子调研报告《2025–2026 年 Agent 记忆体系工程对标报告》（结构 A–E、18 条反面清单、CP1–CP10、证据边界）与关键事实对照表 CSV
[18] 仓库证据：`docs/memory.md`、`docs/context-engineering.md`、`memory/governor/MemoryWritePolicy.kt`、`memory/guard/MemoryIngressGuard.kt`、`memory/guard/MemorySurfaceContract.kt`、`memory/retrieval/MemoryRetrieval.kt`、`memory/retrieval/HybridMemoryIndex.kt`、`data/repository/MemoryRepository.kt`、`data/repository/MemoryFactRepository.kt`、`app/src/test/java/com/openminis/app/memory/`、`DELIVERY.md` 板块 9、`EXCEPTIONS.md` O 段

## 八、复核闭环

代码提交链 `32f0812` → `20bf59d` → `b9b67de8bd`，最终 `build` **#48781902562 → success**，同提交 `mcp-protocol` #48781902615、`web-toolchain` #48781902714、`secret-scan` #48781902509 全 success。前两次失败（编译 `val` 重赋值、命名空间 `a:b:c` 断言）逐条记录在 `DELIVERY.md` 板块 10，不包装成一次通过。本轮文档提交只补证据与勘误，不改源码。
