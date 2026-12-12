# 记忆系统全量重走调研（2026-12-12）

本文件是板块 10「全量重走」第 1 步产出。结论不沿用 `DELIVERY.md` 板块 10 旧简报、`evals/memory-acceptance.md` 的 12 维等权 **8.14** 自评、`EXCEPTIONS.md` P 段，也不沿用 `docs/research/memory-2026-12-recheck.md` 既有调研的打分。旧文件只作对照与被核实对象。完整 5 章 / 分级引用报告《记忆系统全量重走深度调研.md》与 `data_scorecard.csv` 另存于本次开发工作区。事实与工程判断分开写，未核实项明确标注。

## 1. 调研范围与方法

一手资料：CoALA（Sumers et al., TMLR 2024 / arXiv 2309.02427）、Generative Agents 的 Memory Stream 三因子、MINJA（NeurIPS 2025, "Memory Injection Attacks on LLM Agents via Query-Only Interaction"）、mem0 / Zep / Graphiti / Letta（MemGPT）/ LangMem 官方资料、MediaPipe Text Embedder 官方 Android 指南、LoCoMo / LongMemEval 基准说明、OWASP 记忆投毒材料、Android Room / FTS5 / Doze / app 私有目录官方文档。证据按 A（官方 / 规范 / 论文原文）、B（权威二手整理）、C（工程推演与未核实项，不作事实引用）分级。调研先于改动完成。

**四处独立核实与纠错**（不盲信调研初稿）：

1. **CoALA 真实存在且是分类法而非实现**：TMLR 2024，arXiv 2309.02427，把长期记忆分为 episodic / semantic / procedural，加 working memory，动作分 internal（reasoning / retrieval / learning）与 external（grounding）。仓库 `memory/{guard,governor,retrieval}` 恰好对应「写什么 / 何时管 / 怎么取」，**不是重复分层**——这与板块 9 曾把 radar/scout/discovery 误判为重复分层是同一类教训，本轮先读职责再下结论。
2. **MINJA 论文真实，但初稿的两个数字未核实**。NeurIPS 官方摘要页描述的是「仅靠查询与输出观察、bridging steps + indication prompt + progressive shortening」即可让 Agent 自己写入恶意记录；**未给出「注入成功率 98.2% / 攻击成功率 76.8%」**。中文二手材料给的是另一组口径（RAP 上 ISR 100%、ASR 97.8%→95.6%）。本轮**不把 98.2 / 76.8 写成事实**，也不进评分基线，只保留已核实的威胁模型。
3. **厂商基准数字口径纠正**。初稿写「Graphiti 官网 LoCoMo 94.7% / LongMemEval 90.2%」；核实为 **mem0 自报** LoCoMo 91.6 / LongMemEval 93.4 / BEAM 1M 64.1，**Zep 自报** DMR 94.8 / LoCoMo 80.32%（189ms）/ LongMemEval 71.2，且两方对 LoCoMo 方法学有公开争议。均为厂商自测口径、未逐表核实，**均不进本板块评分基线**。
4. **端侧 embedding 事实**：MediaPipe Text Embedder 确有官方 Android（Kotlin/Java）指南与 Gradle 依赖 `com.google.mediapipe:tasks-text`，支持 Universal Sentence Encoder 与 EmbeddingGemma 300M、标量量化、余弦相似度。但本仓库**没有**任何真机时延 / 峰值内存 / 耗电轨迹，故端侧 embedding 定为「可选升级、默认关、探针门控」，默认检索只用纯稀疏（Room + FTS5 / BM25 + 实体提权 + MMR）。`HybridMemoryIndex` 的 "vector" 是 signed-FNV 哈希，旧简报已承认「明确不是 embedding」，本轮不改写为已支持语义向量。

未核实项：Cursor / Windsurf / Continue 的记忆实现细节、sqlite-vec / hnswlib 在 Android aarch64 的实测、Voyager 逐行实现、企业条款原文页，均标「未核实」，不进承重证据。

## 2. 端侧可落地形态与「不适合」清单

| 路径 | 判定 |
|---|---|
| 纯 Room + FTS5（trigram / ICU 探针）+ BM25 | **主路径**，官方支持、零网络、纯 JVM 可测 |
| 用户显式授权 + 用途声明 + 可撤销的写入 | **主路径**，默认关闭写 / 全局开关，四态写入门 |
| 逐条 SHA-256 + 目录级 manifest + 撤销列表 + 版本 pin | **主路径**，整份拒绝与回滚 |
| 板块 6 链块 1,000 行双向唯一反查 | **主路径**，补第六次零关联字段 |
| 端侧 embedding（MediaPipe TextEmbedder） | 可选升级，**默认关**，需真机 p50/p95 / 内存 / 耗电轨迹 |
| 桌面 / 服务器向量库 | 不适合：需常驻外部进程，破单 APK |
| 在线 embedding API | 不适合：破无网络默认与隐私声明 |
| Graphiti / Zep 服务 | 不适合：需图库与 Python 服务；仅借 bi-temporal 字段思路 |
| 常驻 Node / Python memory server | 不适合：PRoot 内常驻耗电、Doze 不可靠 |
| 云端记忆同步 | 不适合：与「数据仅存本机」声明冲突，最多手动导出 JSON |
| 官方记忆 Registry | **不存在**跨平台官方标准（MCP 不定义记忆协议），不臆造 |
| PRoot guest 内 SQLite / FTS5 | 不适合：与宿主同 UID，无隔离收益；记忆留宿主 Room 更稳 |
| 技能 / 工具输出自行新增记忆写入口 | 显式拒绝：必须经唯一写入门 |

「不适合」清单写进 `MemoryWriteGuard.NOT_SUITABLE` 与 `MemoryCapabilityProbe.NOT_SUITABLE`，**不保留空壳接口**。

## 3. 对旧结论「8.14 / 不宣称 9.0」的独立裁定

旧表是 **12 维等权平均 8.14**，把 provenance 审计 6.5、隐私生命周期 7.5、真机语义 6.0 与「启发式扫描」一起压分；这些维度**把「真机 / 语义评审 / detached provenance」测量与「已有可复跑工程证据」混在同一维里**——与板块 6 的 7.62、7 的 7.948、8 的 7.435、9 的 8.06 是同一类压分。按「有组件≠可举证」重算，旧声明级加权只有 **3.24**；按旧表逐维保守值复算只有 **7.24**（已低于 8.14，说明旧表内部有抬升、口径不自洽）。既有实现扎实：`MemoryWritePolicy` 343 行 / 7 源 × 6 namespace = 42 格、`MemoryIngressGuard` 16 族 + SHA/FNV pin、`MemoryRetrieval` 三因子 + IDF/CJK bigram + golden recall/MRR、`HybridMemoryIndex` RRF(k=60)、`MemoryFactRepository` supersede/revision/priorValues、20 项契约、12 个测试类。**架构层面无需换架构**，差额几乎全部来自未被测量的证据件。

按 11 维加权（权重合计 100，D1/D2 各 14、D3 8、D4/D5/D6/D7 各 10、D8 8、D9/D10 各 5、D11 6）重建：10 维可凭纯 JVM 举证件达 9.2–9.7；唯一受限维是 D7「端侧移动适配」——无 Android 13 真机轨迹按 `RuntimeScorecard.D8_NO_DEVICE_CEILING = 8.4` 封顶。

**主口径沿用板块 8/9 的更保守规则**：含全部 11 维严格加权、**不做任何归一化** → **9.375（约 9.38）**；`claim_9_pass` 用工程维短板线（10 个非真机维最低 9.2 ≥ 8.5）→ 主口径达标。辅口径按证据纪律封顶 **8.9**、`strict_claim_9_pass=false`（D7 = 8.4 < 8.5，无真机轨迹）。补一次真机轨迹后 D7 → 9.65、加权 **9.500**、`minDim 9.2`、严格视图可正当转 true。仅声明 3.24、旧假定 7.24 两种对照情景都可机算。

**与调研初稿的口径分歧，如实并报不擅自统一**：初稿正文有一句「真机后仍受 CAP_NO_EVIDENCE 约束保持 false」，与其自身表 5「全证据情景 9.50 / shortboard_pass=true」自相矛盾。本轮按板块 8/9 的同类实现纠正：`platform_hard_ceiling=false`，D7 是 **`NO_DEVICE_EVIDENCE`（当前平台证据硬顶、补真机可解除）**，不是板块 7 的 OEM 碎片化永久顶；因此严格视图在补真机后可正当转 true。`no_device_ceiling=true` 单独输出，避免把「有顶」误写成「永久顶」或「无顶」。

## 4. 与 `main` 源码的逐项对照（读源码核实，不沿用旧简报）

基线 `main` 提交 `a768f1f7d823`（板块 9 文档闭环）。既有：`memory/{governor,guard,retrieval}` 三层 7 个文件、`MemoryRepository` 551 行、`MemoryFactRepository` 340 行、`MemoryTools` 152 行、`MemoryGlobalPrefs` / `MemoryPrefs`、管理页 319 行与会话页 462 行。

**核实出的五个真实断点**（不是旧简报转述）：

1. **第六次「零关联字段」**。`MemoryWritePolicy.line()` / `MemoryIngressGuard.line()` / `MemoryIngressGuard.audit()` / `MemorySurfaceContract.line()` 全部无 `trace_id / span_id / session_id / chain_seq / event_hash`，也无 `evidence_class` / `runtime_class` 正交拆分。板块 5 `sandbox_exec` 2/28、6 `web_fetch` 0、7 `device-action` 0、8 MCP 0、9 skills 0，板块 10 **仍是 0**；P 段亦承认 provenance 与正文同在一份可被污染的 JSONL、未进 `AuditChain`。
2. **主循环零接线**。板块 1–9 证据行都接进 `ChatViewModel`，记忆一行都没有。
3. **无量化写入 / 检索 / 完整性报告**。策略层与三层检索是规则，没有 1 万例畸形写入属性测试、没有 1,000 条查询-记忆语料双率、没有 1,000 例篡改与跨会话越权报告、没有 mutation 变红与恒真式识别。
4. **默认关闭态与评分不可举证**。20 项契约是 DECLARED 字符串，无 `EvidenceClass × RuntimeClass`、无 `null + NO_DEVICE`；旧 8.14 只是文档表，短板与 8.9 封顶规则不在代码里。
5. **三处调研指出的结构断点，读码核实结果**：
   - ①「Retriever 直连 DAO 绕过 guard」**部分成立**：`MemoryRepository.getMemory()` 确实调用了 `MemoryIngressGuard.admittedBody`，但 `MemoryFactRepository.recallForPrompt()` 直接走 `HybridMemoryIndex.search()`，未经写入门与撤销过滤。
   - ②「Tools 在探针 ABSENT 时仍注册 schema」**成立**：`MemoryTools.memoryWriteToolDefinition()` / `memoryGetToolDefinition()` 无条件返回工具定义。
   - ③「两个 Repository 各写一套 hash / 撤销 / 审计」**成立**：`MemoryRepository` 有 `pin()` / `revokeEntry()`，`MemoryFactRepository` 有 `revision` / `priorValues` / `supersededAt`，两套独立实现。

**结构处置的独立判断（不做大拆）**：三层对应 CoALA 的写 / 管 / 取，**不是重复分层**；调研初稿建议的合并会破坏已验证职责。本轮**保留三层与两个 Repository 全部不动**，只新增一个纯 JVM 举证层与 `MemoryAuditBridge`，并把 ①②③ 三条**真实断点登记为例外**（`EXCEPTIONS.md` AA 段）：生产写入路径收口到单一门面、Tools 按探针状态注册、两套完整性组件下沉共用，都需要改已验证的落盘 / 注册路径与 18 个跨板块锚点，前序三轮 CI 才把策略层收敛到全绿，且本轮没有真机数据证明大改收益。「未点名的部分同样不得降标准」体现在补齐全部量化举证与桥接契约，而不是靠重写显得做了大改。

## 5. 本轮取舍

| 调研建议 | 本轮动作 |
|---|---|
| 1 万例畸形写入 + 四态三来源 + mutation 变红 | **已落地**：`MemoryWriteGuard`（16 类畸形、PII/密钥/隐藏 Unicode/诱导句剥离、双率防恒真、全放行 mutation、8 项不适合清单） |
| 1,000 条检索语料 + 双率 + 全库注入 mutation | **已落地**：`MemoryRetrievalEvidence`（固定 12 条记忆库含干扰项 / 撤销 / 过期；六类语料；recall@1 / 误命中 / 漏命中 / 劫持率；注入 token 预算；不把「刚注入的那条」当唯一候选） |
| 三因子 / 衰减 / consolidation / 遗忘 / 撤销 / 回滚 + 1,000 例篡改 | **已落地**：`MemoryLifecycle`（逐条 SHA-256 + 大小、`session_id` 必填键而非字符串前缀、整份拒绝、撤销列表、版本回滚、1,000 例篡改与跨会话越权、mutation 变红） |
| **第六次**零关联字段补链 + 1,000 行反查 | **已落地**：`MemoryAuditBridge` **复用**板块 6 `BrowserAuditBridge` 链块、板块 8 `McpAuditBridge.hasValue`、板块 7 四档副作用、板块 5 枚举；`attach()` 补链不产生重复键；显式 `wide 28 → chain 6`、重叠 0→6；`body_or_secret_in_audit=false` |
| 三态探针 + `null + NO_DEVICE` + 默认关闭零副作用 | **已落地**：`MemoryCapabilityProbe`（25 项事实 = 4 平台 + 3 来源态 + 8 不适合 + 10 NO_DEVICE、五类不变量、1 万 tick 零网络/零子进程/零 token 读取 + enabled 对照 + no-gate mutation） |
| 11 维评分可机算、与板块 5–9 同口径 | **已落地**：`MemoryScorecard`（权重 100 / 工程 10 维、`9.375 / 8.9 / 9.500 / 3.24 / 7.24` 可复算、复用 `RuntimeScorecard` 常量、不归一化、双口径 + `platform_hard_ceiling=false` + `no_device_ceiling=true`） |
| 主循环接线 | **已落地**：`ChatViewModel` 在板块 9 七行之后输出六行新证据，既有行未改 |
| 生产写入路径收口 / Tools 按探针注册 / 两套完整性下沉 | **维持例外**：见 AA 段，说明已做到什么、差距在哪、需要什么条件 |
| 真机轨迹 / 端侧 embedding 实测 / 语义评审 / detached provenance | **维持例外**：证据缺口，辅口径 8.9 封顶 |
| 桌面向量库 / 在线 embedding / Graphiti 服务 / 常驻 memory server / 云端同步 / 官方 Registry | **明确不做**，写进「不适合」清单，不保留空壳接口 |

## 6. 证据边界

- 所有新证据行都标注 JVM / 静态矩阵 / 契约模型，不冒充 DEVICE / MEASURED：`MemoryWriteGuard.line()` → `jvm-write-gate-model-not-the-production-DAO-path`；`MemoryRetrievalEvidence.line()` → `jvm-fixed-bank-sparse-corpus-not-a-real-embedding-not-live-injection`；`MemoryLifecycle.line()` → `directory-pin-is-not-a-keystore-signature-jvm-only`；`MemoryCapabilityProbe.line()` → `declared-static-matrix-jvm-gate-model-no-device-measurement-no-vendor-rates`；`MemoryAuditBridge.line()` → `...-jvm-only`；`MemoryScorecard.line()` 三条 note 并报。
- 主口径 **9.375** 是含全部 11 维的严格加权工程证据分，**不是真机实测**；工程维最低 9.2、全维最低 8.4、辅口径 **8.9**。全证据情景 **9.500** 是复算，不是本轮实得。
- 未核实项：MINJA / mem0 / Zep / Graphiti 的精确成功率与基准分数（不进评分基线）、Android 13 真机 FTS5 ICU/trigram 中文表现、Doze 与低存储、端侧 embedding 时延、Room 迁移往返、备份迁移含记忆的端到端，均标「未核实」，不进承重证据。
- 安全内容只从「防御加固 / 授权测试 / 自有系统」口径陈述；记忆写入必须用户显式授权、写明用途且可撤销。默认关闭、可随时撤销。
- 本文件不引用仓库内 DELIVERY / evals / EXCEPTIONS 的自评分作为事实。

## 来源（摘要，完整分级清单见工作区报告）

[1] Sumers et al., *Cognitive Architectures for Language Agents (CoALA)*, TMLR 2024 / arXiv 2309.02427（A，本轮联网核实）
[2] Park et al., *Generative Agents* Memory Stream 三因子与 reflection（A）
[3] MINJA: *Memory Injection Attacks on LLM Agents via Query-Only Interaction*, NeurIPS 2025 官方摘要页（A，数字未核实）
[4] mem0 / Zep / Graphiti 官方资料与厂商基准对比页（A/B，数字为自报、方法学有争议）
[5] Google MediaPipe Text Embedder 官方 Android (Kotlin/Java) 指南（A，本轮联网核实）
[6] Android Room / FTS5 / Doze / app 私有目录官方文档（A）
[7] LoCoMo / LongMemEval 基准说明（B，题量与类别口径来自二手整理，未逐表核实）
[8] 板块 2 artifact 复用、板块 4 wide event 28 字段、板块 5 `RuntimeEvidenceLedger` / `RuntimeScorecard`、板块 6 `BrowserAuditBridge`、板块 7 `DeviceOutcomePolicy` / `DeviceCapabilityProbe`、板块 8 `McpSchemaGuard` / `McpAuditBridge` / `McpScorecard`、板块 9 `SkillAuditBridge` / `SkillScorecard`（仓库内一手实现）
