# 技能体系全量重走调研（2026-12-12）

本文件是板块 9「全量重走」第 1 步产出。结论不沿用 `DELIVERY.md` 板块 9 旧简报、`evals/skills-acceptance.md` 的 12 维等权 **8.06** 自评、`EXCEPTIONS.md` O 段，也不沿用 `docs/research/skills-2026-12-recheck.md` 既有调研的打分。旧文件只作对照与被核实对象。完整 5 章 / 分级引用报告《技能体系全量重走深度调研.md》与 `data_scorecard.csv` 另存于本次开发工作区。事实与工程判断分开写，未核实项明确标注。

## 1. 调研范围与方法

一手资料：Agent Skills 开放标准与 Claude Platform 官方文档、`SKILL.md` frontmatter 规范、Anthropic 工程博客、MCP SEP-2640 Skills Extension、Skill-Inject（NeurIPS）与 SkillJect（arXiv）两份独立注入基准、OWASP / Snyk 恶意技能材料、Android Keystore / app 私有目录 / Doze 官方文档、竞品（Claude Code / Codex CLI / Gemini CLI / Cursor / Windsurf / Continue）的等价机制。证据按 A（官方 / 规范 / 论文原文）、B（权威二手整理）、C（工程推演与未核实项，不作事实引用）分级。调研先于改动完成。

**规范事实二次核实**（本轮联网，不臆造）：
- Agent Skills 于 **2025-12-18** 作为跨平台开放标准发布在 `agentskills.io`（Anthropic 工程博客更新、Claude Platform 文档、腾讯云技术百科三处交叉确认）。
- `SKILL.md` 只强制 `name` 与 `description` 两个 frontmatter 字段：`name` ≤64 字符、小写字母/数字/连字符、不含 XML 标签、不含保留字 `anthropic` / `claude`；`description` ≤1024 字符、非空、不含 XML 标签，且须同时说明「做什么」与「何时用」。其余字段可选。
- **`allowed-tools` 是 Experimental**，不是定稿的权限语义；第三方技能自述的工具清单绝不能当白名单，必须取「宿主策略 ∩ 技能声明」的交集。这一点与旧简报一致，本轮不改。
- MCP **SEP-2640「Skills Extension」状态 Final**（Extensions Track，2026-09-13 合并）：用现有 Resources 原语以 `skill://` URI 暴露技能，`skills/list` / `skills/get` 两个必需方法，扩展标识 `io.modelcontextprotocol/skills`。**它只定义传输绑定**，`resources/read` 不等于激活；格式 / frontmatter / 渐进式披露完全交给 Agent Skills 规范。
- 两份注入基准数字必须分开写，不能混成一个「80.7%」：**Skill-Inject**（NeurIPS，221 injection-task pairs）单次攻击成功率 **59.5%**、自适应 best-of-5 **80.6%**；**SkillJect**（arXiv 2602.14211）在 OpenClaw 上平均 **80.5%**，不同后端 43.0%–97.2%。本轮调研初稿写「SkillJect 对 Claude Code 平均 80.7%」是两个来源的数字混淆，**已纠正**，且两者都不进评分基线（厂商/论文外部数字只作方向）。

未核实项：Cursor / Windsurf / Continue 对 `SKILL.md` 的原生支持程度、`agentskills.io` 站点正文（抓取受限，字段以 Claude Platform 官方文档为准）、企业 SSO 条款原文页，均标「未核实」，不进承重证据。

## 2. 端侧可落地形态与「不适合」清单

| 路径 | 判定 |
|---|---|
| 纯 assets 内置包 + 构建期目录 manifest pin | **主路径**，随 APK 签名即完整性根（注意：这不是运行时 Keystore 验签） |
| 用户导入 zip（SAF + app 私有目录） | 落地，需 zip-slip / 压缩比 / 文件数与体积限额 |
| PRoot guest 内 `minis-skill` / `skills.py`（只读 + 短时脚本） | 次路径、默认关闭；需超时、输出限额、四档副作用 |
| 桌面技能目录「转译导入」 | 只取规范子集，扩展字段降 metadata，脚本默认不执行 |
| 真实 Keystore Ed25519 签名根 + 内置包 pin | **本轮未落地**：证据缺口（见第 3 节），需构建期签名流水线 |
| 远端签名服务 / 官方 Registry / 在线技能市场 | 不适合：需网络、签名链、撤销服务，违背离线优先 |
| Docker 化技能运行时 | 不适合：Android 13 非 root 无容器运行时 |
| 桌面常驻 Node / Python skill server | 不适合：依赖桌面进程与并行 fd |
| 技能自行新增可执行工具 | 显式拒绝：板块 3 冻结工具注册表不可扩展 |

「不适合」清单写进代码常量（`SkillManifestGuard.NOT_SUITABLE`、`SkillCapabilityProbe.NOT_SUITABLE`），**不保留空壳接口**。

## 3. 对旧结论「8.06 / 不宣称 9.0」的独立裁定

旧表是 **12 维等权平均 8.06**，把治理审计链 6.5、会话隔离 6.5、真机语义 6.0 三个维度与「注入扫描是启发式」一起压分；旧简报自己也说「有效工具集只在加载点强制、未接 AuditChain、无 per-skill 沙箱」。重审结论：这些维度**把「真机 / 真实 Keystore 签名根 / 语义评审」测量与「已有可复跑工程证据」混在同一维里**——与板块 6 的 7.62、板块 7 的 7.948、板块 8 的 7.435 是同一类压分。按「有组件≠可举证」重算，旧假设加权只有 **6.10**；差额几乎全部来自未被测量的项：token 数、路由双率、链反查、篡改检测、三态探针、默认关闭零副作用。**架构层面无需换架构**。

按 11 维加权（权重合计 100，前 9 维各 10 + 文档 5 + 结构 5）重建：10 维可凭纯 JVM 举证件达 9.0–9.5；唯一受限维是「供应链完整性与撤销」——无真实 Keystore 签名根封顶 **8.4**。

**主口径沿用板块 8 已确立的更保守规则**：含全部 11 维严格加权、**不做任何归一化** → **9.16**；`claim_9_pass` 用工程维短板线（最低 9.0 ≥ 8.5）→ 主口径达标。辅口径按证据纪律封顶 **8.9**、`strict_claim_9_pass=false`（D5 = 8.4 < 8.5，且无真机轨迹）。补真实签名根与内置包 pin 后 D5 → 9.3、加权 **9.25**、`minDim 9.0`、严格视图可正当转 true。

**与调研初稿的口径分歧，如实并报不擅自统一**：初稿用「无单维 <8.5 方可报主口径」，据此判「主口径不可报 9.0+，只能报辅口径 8.9」。本轮沿用板块 8 的同名实现（`claim_9_pass` 只看工程维短板，`strict_claim_9_pass` 才看全维短板），判主口径 9.16 达标、辅口径 8.9。两种读法的数值与规则都写进 `evals/skills-acceptance.md` 第 2.6 节和 `SkillScorecard` 注释，谁也不冒充谁。另有一处更严读法（把「移动端适配」维也压到 8.4）得 9.10，仍 ≥9.0、辅口径仍 8.9，不改变结论，同样列出。

**与板块 7 的关键差异**：板块 7 的 D9 是 OEM 碎片化**平台硬天花板**，补真机也不抬升，辅口径永久 false；板块 9 **没有**同类 OEM 硬天花板，`platform_hard_ceiling=false`。签名根是**证据缺口**，补证据即可转 true——与板块 8 同类，不是板块 7 式永久 false。

## 4. 与 `main` 源码的逐项对照（读源码核实，不沿用旧简报）

基线 `main` 提交 `d1f8b3c8abf6`（板块 8 文档闭环）。既有：`skills/{guard,manifest,radar,remote}` 四层 10 个文件（`SkillDefinitionGuard` 448 行 12 族扫描 + 隐藏 Unicode + SHA/FNV pin、`SkillManifest` 370 行清单注册发布与越权拒绝、`SkillSurfaceContract` 18 项三态、`SkillRadar` 343 行远端发现、`SkillDiscovery` / `SkillScout` 各 64 行、`SkillCatalog` 237 行、`SkillRegistry` / `RemoteSourcePolicy`），`data/repository/SkillRepository.kt` 1,521 行，两个管理 UI（1,145 + 359 行），内置 `minis-core/SKILL.md` + 4 份 references，guest `minis-skill` / `skills.py`，`SkillLoadTool` / `FindSkillsTool` / `SkillSaveTool`。前序复核已补 `allowed-tools` 宿主交集、manual-only 判定、20 槽 + 8,000 code-point 预算、废弃替代与 generation 校验，并明确「不重写 1,469 行 SkillRepository」。

**核实出的五个真实断点**（不是旧简报转述）：

1. **第五次「零关联字段」**。`skill-definition` / `skill-manifest` / `skill-surface` 与导入/加载/目录 NDJSON 全部无 `trace_id / span_id / session_id / chain_seq / event_hash`，也无 `evidence_class` / `runtime_class` 正交拆分。板块 5 `sandbox_exec` 2/28、板块 6 `web_fetch` 0、板块 7 `device-action` 0、板块 8 MCP 0，板块 9 **仍是 0**。`EXCEPTIONS.md` O 段亦承认「仍走 `android.util.Log`，未接板块 4 `AuditChain`」。
2. **主循环零接线**。板块 1–8 的证据行都接进 `ChatViewModel`，技能一行都没有——配置页有、治理层有、运行期可观测性没有。
3. **无量化 manifest / 披露 / 路由 / 完整性报告**。`SkillDefinitionGuard` 与 `SkillManifest` 是规则与策略，没有 ≥10,000 例畸形 manifest 属性测试、没有 L1/L2/L3 可机算 token 报告、没有 1,000 条路由语料双率、没有 1,000 例篡改检测、没有 mutation 变红与恒真式识别。
4. **本地激活没有路由与可解释性**。`SkillLoadTool.execute()` 用名字精确匹配，没有「为什么选这个技能」的理由行、误激活/漏激活/投毒劫持率，也没有用户显式覆盖与同名遮蔽规则。
5. **默认关闭态与评分不可举证**。`SkillSurfaceContract` 的 18 项 gap 是 DECLARED 字符串，无 `EvidenceClass × RuntimeClass`、无 `null + NO_DEVICE`；「远程来源 / 脚本执行默认关闭」只是注释与策略，没有「零网络 / 零子进程 / 零 token 读取」的可复跑证明；旧 8.06 只是文档表，短板与 8.9 封顶规则不在代码里。

**核实为不构成断点 / 纠正调研误判**：调研初稿建议「radar + scout + discovery 合并为 `SkillCatalog` + `SkillRouter`、`SkillRepository` 1,521 行拆三层」。读源码后确认这是**职责误判**：`SkillRadar` / `SkillDiscovery` / `SkillScout` 是**远端 GitHub 发现与安装建议链**（唯一调用点在 `ChatViewModel` 的 radar hint），不是本地激活路由的重复实现；删改会破坏已验证功能。真正的缺口是「本地激活无路由」。因此本轮**不做大拆**：新增 `SkillRouter` 作为唯一本地路由门面，保留四层与 1,521 行仓库不动，并把处置判断写进 `docs/skills.md`。「必要时可重新调整整体结构」按独立判断执行——识别出误判本身就是结构优化，不为显得大改而重写安全代码。

## 5. 本轮取舍

| 调研建议 | 本轮动作 |
|---|---|
| 10,000 例畸形 manifest + 路径穿越 + mutation 变红 | **已落地**：`SkillManifestGuard`（16 类畸形、规范字段规则、BOM/CRLF 归一、双率防恒真、8 项不适合清单） |
| L1/L2/L3 三层可机算 token 报告 | **已落地**：`SkillDisclosureLedger`（确定性字符代理 `ceil(chars/4)+8`，明确标注**不是真 tokenizer**；未激活零正文、L3 塞 L1 mutation 变红、SHA-256 复用） |
| 1,000 条路由语料 + 劫持检测 + 理由 NDJSON | **已落地**：`SkillRouter`（中英歧义/投毒/用户覆盖六类语料、HTML 注释与明文诱导剥离、同名遮蔽拒绝、显式覆盖优先） |
| 目录级 manifest + 1,000 例篡改 + 撤销回滚 | **已落地**：`SkillPackageIntegrity`（逐文件 SHA-256 + 大小、整份拒绝、来源三态、撤销列表、`KEYSTORE_ROOT_PRESENT=false` 如实声明） |
| **第五次**零关联字段补链 + 1,000 行反查 | **已落地**：`SkillAuditBridge` **复用**板块 6 `BrowserAuditBridge` 链块、板块 8 `McpAuditBridge.hasValue`、板块 7 四档副作用、板块 5 枚举；`attach()` 补链不产生重复键；显式 `wide 28 → chain 6`、重叠 0→6 |
| 三态探针 + `null + NO_DEVICE` + 默认关闭零副作用 | **已落地**：`SkillCapabilityProbe`（25 项事实 = 4 平台 + 3 来源态 + 8 不适合 + 10 NO_DEVICE，五类不变量，1 万 tick gate 举证 + enabled 对照 + no-gate mutation） |
| 11 维评分可机算、与板块 5–8 同口径 | **已落地**：`SkillScorecard`（权重 100 / 工程 10 维、`9.16 / 8.9 / 9.25 / 6.10` 可复算、复用 `RuntimeScorecard` 常量、不归一化、双口径 + `platform_hard_ceiling=false`） |
| 主循环接线 | **已落地**：`ChatViewModel` 在板块 8 六行之后输出七行，既有行未改 |
| 真实 Keystore 签名根 / 真机轨迹 / per-skill 沙箱 / 运行时逐调用强制 / 审批 UI | **维持例外**：证据缺口与平台约束，辅口径 8.9 封顶；逐条见 `EXCEPTIONS.md` Z 段 + 沿用 O 段 O1–O9 |
| Docker / Node server / 在线市场 / 远端签名服务 / 技能新增工具 | **明确不做**，写进「不适合」清单，不保留空壳接口 |

## 6. 证据边界

- 所有新证据行都标注 JVM / 静态矩阵 / 契约模型，不冒充 DEVICE / MEASURED：`SkillManifestGuard.line()` → `jvm-manifest-model-not-live-SKILL.md-parse`；`SkillDisclosureLedger.line()` → `jvm-disclosure-model-no-real-model-ab` 且 `token_metric` 明示代理口径；`SkillRouter.line()` → `jvm-routing-corpus-not-live-model-activation`；`SkillPackageIntegrity.line()` → `directory-pin-is-not-a-keystore-ed25519-signature-jvm-only`；`SkillCapabilityProbe.line()` → `declared-static-matrix-jvm-gate-model-no-device-measurement`；`SkillAuditBridge.line()` → `...-jvm-only`。
- 主口径 **9.16** 是含全部 11 维的严格加权工程证据分，**不是真机实测**；工程维最低 9.0、全维最低 8.4、辅口径 **8.9**。补真实签名根 + 真机轨迹的理论上限 **9.25** 是情景复算，不是本轮实得。
- 未核实项：Kotlin SDK 的 Android target 实机构建、PRoot guest 内 `skills.py` 在 API 33 各 OEM 的存活率、SEP-2640 生态覆盖率、Cursor / Windsurf / Continue 的 SKILL.md 原生支持、企业 SSO 条款原文页，均标「未核实」，不进承重证据。
- 安全内容只从「防御加固 / 授权测试 / 自有系统」口径陈述；技能执行必须用户显式授权、写明用途且可撤销。默认关闭、可随时撤销。
- 本文件不引用仓库内 DELIVERY / evals / EXCEPTIONS 的自评分作为事实。

## 来源（摘要，完整分级清单见工作区报告）

[1] Claude Platform《Agent Skills》官方文档、`SKILL.md` 字段与目录结构（A，本轮联网二次核实）
[2] Anthropic 工程博客《Equipping agents for real-world work with Agent Skills》及 2025-12-18 开放标准更新（A）
[3] MCP SEP-2640 Skills Extension，Final / Extensions Track，官方 SEP 页与合并说明（A，本轮联网核实）
[4] Skill-Inject: Measuring Agent Vulnerability to Skill File Attacks, NeurIPS（A）
[5] SkillJect: Effectively Automating Skill-Based Prompt Injection, arXiv 2602.14211（A）
[6] OWASP / Snyk：Malicious Skills、ToxicSkills 与不可信技能内容（A/B）
[7] Android Keystore / app 私有目录 / Network Security Config / Doze 官方文档（A）
[8] 板块 2 artifact 复用、板块 4 wide event 28 字段、板块 5 `RuntimeEvidenceLedger` / `RuntimeScorecard`、板块 6 `BrowserAuditBridge`、板块 7 `DeviceOutcomePolicy` / `DeviceCapabilityProbe`、板块 8 `McpSchemaGuard` / `McpAuditBridge` / `McpScorecard`（仓库内一手实现）
