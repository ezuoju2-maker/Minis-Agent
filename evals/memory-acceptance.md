# Board 10 · 记忆体系验收（2026-12-11）

评分口径沿用 `evals/skills-acceptance.md` 与 `evals/tool-system-acceptance.md`：0–10 每维，**无自动化证据封顶 7.0**（安全/注入维 6.0）；9.0+ 需可重跑测试 + 定量结果 + 失败路径覆盖；总分 ≥9.0 且无维低于 8.0 才算「顶尖」。分数只来自仓库内可复现用例与 CI 结论，不来自「代码看起来完整」。外部论文 / 厂商自报数字（AgentPoison ≥80%、mem0 91%、Zep 94.8%）只作方向依据，不进基线。

## 可重跑证据

| 测试 | 用例 | 证明 |
|---|---:|---|
| `MemoryWritePolicyTest`（前序新增） | 19 | namespace tuple、宿主分派 trust、clean admit、不可信 QUARANTINE、四类 DENY、审批、幂等 DUPLICATE、CONFLICT 新版本、tombstone、namespace 召回、跨会话审批、trust=0 可见性、预算拒绝、**1,000 次**交替召回 0 泄漏、**7×6=42 格** N×M 矩阵、NDJSON 卫生、纯 JVM |
| `MemoryWritePolicyWiringTest`（前序新增） | 6 | 写前 `decide()`、召回前 `admit()` 谓词、契约锚点 `board10-1`、新层 `board10-2`、ingress / recall / fact 未改写、文档 marker |
| `MemorySurfaceContractTest` | 20 | 20 项契约 11/3/6、`board10-1` 锚点、`partial()` / `partial_names`、`requiredGates()` 派生、NDJSON 无边界声明 |
| `MemoryEvolutionWiringTest` | 20 | `supersede` / `revision` / `priorValues` / `resolveConflict` 与接线锁定 |
| `MemoryIngressGuardTest` | 42 | 16 族扫描、Unicode Tag / 零宽 / bidi、FNV+SHA-256 pin、四状态机、`admittedBody()`、引用路径策略 |
| `MemoryFactRepositoryTest` / `MemoryRecallTest` / `MemoryRepositoryRetrievalTest` | 7 / 9 / 7 | 事实容量、衰减、置信度地板、重复加强到 0.80、撤销级联、注入片段预算 |
| `MemoryRetrievalTest` / `MemoryHybridRrfTest` / `HybridMemoryIndexTest` / `MemoryRetrievalWiringTest` | 14 / 5 / 9 / 5 | 三因子可解释分量、IDF/CJK bigram、RRF(k=60)、纯词法门槛、确定性打分、接线 |
| `EvalGoldenBehaviorTest` / `GlobalMemoryWritableWordingTest` | 6 / 2 | golden-set recall/MRR 顶部命中、GLOBAL.md 措辞边界 |
| `tests/*_test.py` 等 Python 契约 | 108 | 出站、DNS pinning、重定向复检、有界读、审计（板块 9 同口径） |

**前序新增 25 条 JVM 用例**（19 + 6），契约由 19/11/2/6 升为 **20/11/3/6**；本轮不改源码，只核实、勘误并补齐交付。

CI：代码提交 `32f0812c68` 的 `build` **#48779256543 → failure**（`bodyHash` 声明为 `val` 无法重赋值，编译失败）；`20bf59d` 的 `build` **#48779907417 → failure**（`a:b:c` 未按预期拒绝，一条断言失败）；最终 `b9b67de8bd` 的 `build` **#48781902562 → success**（assemble / 全量 unit-tests / evals / audit / device-smoke 全 success，`release` tag-only 跳过），同提交 `mcp-protocol` #48781902615、`web-toolchain` #48781902714、`secret-scan` #48781902509 全 success，`gitleaks` / `protocol` / `guest` 全绿。两次失败逐条如实记录，不包装成一次通过。

## 12 维评分

| # | 维度 | 分 | 依据与限定 |
|---:|---|---:|---|
| 1 | 记忆分层与模型 | 9.0 | 工作/情景/语义/程序性四层落到具体文件；程序性由板块 9 的 SKILL.md 闭合；日常日志仍是时间戳 Markdown 栈而非结构化事件记录 |
| 2 | 注入与投毒防御 | 8.5 | 16 族 + MINJA 形三族 + 隐藏 Unicode + 边界通知 + `TaintLedger` 写门 + `admittedBody`；**启发式不是边界**，42 例 guard 用例覆盖不了 paraphrase / 语义链 |
| 3 | 写入策略与幂等 | 9.0 | `decide()` 纯函数、7 级宿主分派 trust、42 格矩阵、DUPLICATE / CONFLICT / tombstone、DENY 不截断；**DUPLICATE 仍不抑制磁盘 append** |
| 4 | 召回质量与可复现 | 9.2 | recency×relevance×importance + 85/15 词法短语 + 指数衰减 + 稳定排序 + hybrid RRF + golden recall/MRR；无语义 embedding |
| 5 | 预算与索引纪律 | 8.5 | 策略层 `budget-exceeded` 空发布（拒绝而非截断）、索引行不含正文；**`getMemory()` 仍输出「output truncated at …」提示，硬拒绝未作为返回句柄** |
| 6 | 命名空间与隔离 | 8.0 | tuple 恰含一个冒号、`admit()` 谓词、1,000 次交替召回 0 泄漏；**store 仍全局**，隔离靠策略层而非文件系统 / SQLite 约束 |
| 7 | 知识更新与冲突消解 | 8.5 | `supersede` / `revision` / `priorValues`(8) / `resolveConflict()` / 置信度继承 `[0.5,0.8]`；**rule-based，flag 由模型从用户措辞设置**，无语义矛盾检测 |
| 8 | 撤销、TTL 与遗忘 | 8.0 | tombstone、30 天半衰期、2,000 事实容量、0.45 置信度地板、删除消息级联撤销；无 TTL 一等字段、无 consolidation / 自适应遗忘（只重排不删除） |
| 9 | provenance 与审计链 | 6.5 | `sourceSessionId` / `priorValues` 为 **in-band**，四类 NDJSON 走 `android.util.Log`，未接板块 4 `AuditChain`，pin 在内存重启即 FIRST_SEEN |
| 10 | 隐私、生命周期与备份 | 7.5 | 会话覆盖、撤销级联、管理界面、导出形状沿用备份契约；无细粒度加密口径、无 `(memory_db_hash, audit_tail_hash, generation)` 三元组恢复校验 |
| 11 | 可观测与接线证据 | 9.0 | `memory-origin` / `memory-definition` / `memory-surface` / 两类 `memory-*-policy` 共 5 类 NDJSON；6 条源码级接线锁定 + 18 个跨板块锚点测试 |
| 12 | 真机与语义验证 | 6.0 | 无真机记忆写/注入测量、无 LLM 语义意图评审、无 LongMemEval 五能力实测、无 ≥100 条记忆投毒语料、无 2 GB / Doze 数据 |

合计 97.7 / 12 = **8.14**。**不宣称 9.0+**：第 6 维受「未物理分区」限制，第 9 维受「无审计链」限制，第 12 维受「无真机与语义评测」限制，第 2 维是启发式扫描。契约 6 项 ABSENT 保持原状，策略层不包装成安全边界。

## 与领先实现的对照

- **Claude Code / Anthropic memory tool**：「索引 + 主题文件 + 200 行 / 25KB 硬上限」与「客户端执行、拒绝越界路径」均已对齐到注入片段与 `/var/minis/memory/` 路径策略；差距是 `GLOBAL.md` 的 `file_edit` 旁路只被检测、未被阻止（注入时扣住正文）[4][5]。
- **Letta / MemGPT**：三因子与延迟衰减已落地，但无 sleep-time 整理任务、无常驻块的 read_only 权限分离 [15][16][2]。
- **Zep / mem0 / A-MEM**：`supersede` + `priorValues` 给出轻量「失效而非覆盖」语义；无双时态区间、无图/实体边、无原子笔记链接与演化 [9][8][3]。
- **OWASP ASI06 / MINJA / AgentPoison**：写入期 `TaintLedger` 门 + 16 族扫描 + 召回期 namespace 谓词，覆盖「不可信来源拒写 / 隔离区 / per-tenant namespace / 到期失效」缓解口径的主要条目；仍无 detached provenance 与语义意图评审 [12][10][11]。
- **MCP 2026-07-28**：无状态化后不依赖传输层 session，`ttlMs` 不当记忆过期使用；namespace 由应用层显式传递，但尚未做签名与验签 [6][7]。

## 例外与未覆盖

见 `EXCEPTIONS.md` P 段；研究结论与证据分级见 `docs/research/memory-2026-12-recheck.md`；六步简报见 `DELIVERY.md` 板块 10。
