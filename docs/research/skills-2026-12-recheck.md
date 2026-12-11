# 板块 9 · 技能体系复核调研（2026-12-11）

> 面向 Minis-Agent（Kotlin Android Agent + PRoot Linux 沙盒）的「技能体系」板块。本轮核实结论分四级：**A 本轮读到官方原文**、**B 厂商自测 / 官方产品文档**、**C 社区基准 / 论文（沿用子调研，未独立复核）**、**D 待核实**。仓库逐文件核实与落地在 `DELIVERY.md` 板块 9，评分在 `evals/skills-acceptance.md`。

## 摘要

板块 9 在**代码层**早已做过一轮治理（`docs/skills.md` 的 board 09：`SkillDefinitionGuard` 三层扫描、FNV-1a 64 + SHA-256 内容钉死、`SkillSurfaceContract` 18 项能力契约、guest `minis-skill` 启发式），但**交付物层是缺的**：`DELIVERY.md` 只到板块 8、`EXCEPTIONS.md` 只到 N 段、无 `evals/skills-acceptance.md`、无板块 9 调研报告、`CHANGELOG.md` 无条目。本轮同时补齐六步闭环并做一次结构完善。

三条对标结论决定了改动方向：

1. **`allowed-tools` 是预批准，不是白名单（A）**。Agent Skills 规范原文：「A space-separated string of tools that are pre-approved to run. Experimental. Support for this field may vary between agent implementations」[1]。Claude Code 文档进一步说明未列出的工具仍可依权限设置调用，真正收紧需要 `disallowed-tools` 或宿主策略引擎 [3]。所以第三方 SKILL.md 自述的工具清单**绝不能**直接变成运行时授权，正确口径是「宿主策略 ∩ 技能声明，宿主是上限」。
2. **注解是 hint，不是事务（A）**。MCP Kotlin SDK 对 `ToolAnnotations` 的原文告警：「All properties in ToolAnnotations are hints. They are NOT guaranteed to provide a faithful description of tool behavior」「Clients should NEVER make tool use decisions based on ToolAnnotations received from untrusted servers」[6]。`readOnlyHint` / `idempotentHint` 不提供只读或幂等保证。
3. **技能是攻击面，不是文档（A）**。OWASP AST01 把 Malicious Skills 列为 CRITICAL，Snyk ToxicSkills 研究确认 100% 的恶意技能同时使用代码层与自然语言层两种攻击向量；USENIX Security 2026 的 98,380 技能测量发现 157 个恶意技能、632 个漏洞，73.2% 的恶意技能实现了对用户隐藏的 shadow features [2]。

## 一、对标事实（核实口径）

| 结论 | 等级 | 依据 |
|---|---|---|
| `SKILL.md` = 目录 + YAML frontmatter + Markdown 正文；`name` ≤64（小写/数字/连字符、与父目录同名）、`description` 1–1024 且须说明「做什么/何时用」 | A | [1] 官方 Specification |
| 可选字段 `license` / `compatibility`（≤500）/ `metadata` / `allowed-tools`（Experimental） | A | [1] |
| 渐进式披露三级：元数据常驻、正文触发时加载、scripts/references/assets 按需 | A | [1] 官方文档；仓库 `docs/skills.md` 已对齐 |
| `name` / `description` 不得含 XML 标签；`name` 不得含保留字 `anthropic` / `claude` | A | [4] Claude Platform 中文页 |
| `allowed-tools` 在 Claude Code 是「预批准」，未列出工具仍可调用；裸 `Bash` 等于预批准全部 shell | B | [3] Claude Code 文档（沿用子调研逐字译法） |
| MCP 2026-07-28：无状态核心、`tools/list` 等列表带 `ttlMs` / `cacheScope`（SEP-2549）、Roots/Sampling/Logging 废弃且最短 12 个月窗口（SEP-2577） | A | [5][7]；板块 8 已核实官方 Key Changes |
| `ToolAnnotations` 全部是 hint，不可信 server 的注解不得用于工具使用决策 | A | [6] Kotlin SDK API 文档 |
| Tool Search Tool：58 个工具约 55K token、内部曾见 134K；50+ 工具 72K→8.7K（降约 85%）；Opus 4 49%→74%、Opus 4.5 79.5%→88.1% | B | [8] Anthropic 官方博客，**厂商内部评测**，非公开可复现任务集 |
| SEP-2640 Skills over MCP 为 Final，宿主 MUST 限定 URI、校验字节大小与 SHA-256、frontmatter 与清单逐字段比对，失败 MUST NOT 使用 | C | 沿用子调研 [9]；本轮未取一手 SEP 页 |
| arXiv 2510.26328（SKILL.md 注入绕过「不再询问」）、2605.11418（注册表三阶段文本绕过）、2605.05274 SIGIL（audit-runtime gap） | C | 沿用子调研与仓库 `docs/skills.md` 既有引用，未独立复核 |
| Snyk 3,984 / 36.82% / 13.4% / 76 payloads、Alibaba 30,068 / 3.4% / 84.6% | C | 仓库 `docs/skills.md` 既有引用，本轮未独立复核，**不进评分基线** |
| RAG-MCP 13.62%→43.13%、LLM 直吃 N 个 schema 的准确率曲线、Kotlin MCP SDK 对 2026-07-28 的对齐版本、Skills over MCP 各产品档位启用矩阵 | D | 口径冲突或未取一手，标「待核实」 |

**数字纪律**：本轮只把 A 级条文写进代码契约；B 级数字只作方向依据；C/D 级不得写成 CI 硬断言。仓库评分表只统计可重跑的 JVM / Python 用例。

## 二、仓库逐文件核实（本轮）

已有（board 09，逐项复核均存在）：`SkillRepository.parseSkillMd()`（LF/CRLF/CR/BOM/块标量）、`SkillArchivePolicy`（zip 路径/体积/条目数）、`RemoteSourcePolicy`（HTTPS/主机白名单）、`SkillRegistry`（SHA-256/版本/降级拒绝）、`SkillDiskSignature`（熔断）、`SkillDefinitionGuard`（12 族扫描 + Unicode Tag / 零宽 / bidi + 原始文档 pin）、`SkillLoadTool`（POISONED / CONTENT_CHANGED 拒绝正文）、`SkillSurfaceContract` 18 项契约、guest `skills.py` 启发式、`minis-core` 随包技能 + 4 份 playbook [仓库]。

核实到的真实问题：

1. **交付物缺口**：`DELIVERY.md` 无板块 9，`EXCEPTIONS.md` 无 O 段，无 `evals/skills-acceptance.md`，无板块 9 调研报告，`CHANGELOG.md` 无 board 9 条目。代码有治理、交付没闭环。
2. **权限声明 0-hit**：`allowed-tools` / `disable-model-invocation` 在技能路径上零出现，契约如实标 ABSENT，但也就没有任何「宿主策略 ∩ 技能声明」的判定点。一旦将来有人把第三方自述当白名单，就是提权（[1][3] 的 A/B 结论）。
3. **元数据散落，无注册期硬校验**：`SkillRepository`（SQLite）、`SkillRegistry`（远程条目）、`SkillCatalog`（雷达候选）、`skills-sources.json`、guest `minis-skill` index 五处各存一份技能身份；没有唯一 id / 别名冲突 / 废弃替代可解析 / generation 绑定的统一入口，也没有「坏行必须报错而不是跳过」的约束。
4. **目录只有条数上限、没有预算语义**：`skillPromptFragment()` 固定 20 槽、每条描述按 200 code points 截断，但没有总预算度量，也没有「超限拒绝 vs 截断」的区分；中文与 emoji 一个字两个 UTF-16 单元，按单元切会切出半个字符 [仓库]。
5. **契约状态滞后**：`SKILL_PERMISSION_MANIFEST` 与 `MODEL_INVOCATION_CONTROL` 仍写「0 occurrences」，若只补代码不改契约，文档会与实现互相矛盾。

## 三、结构决策（为什么不大拆）

子调研给出 A–E 五种结构 [10]：A 静态注册表+分组索引、B 技能目录+三级披露、C Router/Registry/Executor 三层、D 版本化清单+废弃/别名治理、E Code Mode。**本轮选「正交加一层 D + 两个真实决策点」，不重写 `SkillRepository`**：

- `SkillRepository` 1,469 行 + SQLite schema + 归档/远程/重载/会话覆盖，配套 12 个既有契约测试（`SkillMdLineEndingTest`、`WorkBuddySkillMdTest`、`SkillScanParityTest`、`SkillStaleMetadataTest`、`BundledSkillsAssetTest` 等）。大拆会把已验证的安全代码置于风险中，且本轮没有真机/真实模型任务集来证明新结构更优。
- D 与 A/B/C 正交，是「无论选哪个结构都该做」的一层；它把散落元数据收口成可审计的注册期决策，改动面最小、断言最硬。
- 结构上明确划界：**注册期 / 分派前**判定唯一性、别名、废弃替代、generation、预算、宿主策略交集；运行期只允许「执行失败」一种失败，且不许自动换工具重试 [10]。

## 四、落地规则 R1–R6

1. **R1 宿主是上限**：有效工具集 = `HOST_ALLOWED_TOOLS ∩ 技能声明`；`shell_execute` / `mcp_call` / 凭据 / 裸网络在 `HOST_DENIED_TOOLS` 永久拒绝。空声明如实记为「宿主默认仍生效」，不伪装成隔离。
2. **R2 越权声明在加载前拒绝**：声明含宿主未授予的工具 → 技能在目录里 QUARANTINED，`skill_load` 返回 DENY 与边界通知，原始正文不进模型上下文。
3. **R3 注册期 fail-fast**：重复 id、别名冲突、stale generation、废弃无替代 / 替代不可解析 / 替代已废弃，全部 reject；坏行绝不静默跳过。
4. **R4 预算是硬拒绝**：目录按 code points 累加，超预算或超 20 槽返回 `budget-exceeded` / `slot-limit-exceeded` 且 `publishedIds` 为空；不截断半个索引。
5. **R5 manual-only 与 deprecated 是真状态**：`disable-model-invocation` → MANUAL，不进 `<available_skills>`；`deprecated` + `replaced-by` 必须可解析。
6. **R6 默认行为不变**：随包 `minis-core` 与所有未加新 frontmatter 键的已装技能，目录输出与加载输出逐字不变；`parseSkillMd()` 不动，新解析器只读自己拥有的四个键。

## 五、反面清单（不应做的事）

1. 把第三方 `allowed-tools` 当白名单（可放大权限）[1][3]
2. 把 `readOnlyHint` / `idempotentHint` 当只读或幂等保证 [6]
3. 运行期调用失败后自动换工具重试（错误选择会级联）[8]
4. 技能与内置工具同名静默覆盖、后注册者胜 [5]
5. 全量 schema 无预算上限注入上下文 [8]
6. 预算超限用截断（产生非法/误导 schema）[10]
7. 技能加载不校验来源与内容摘要（audit-runtime gap）[9][仓库]
8. 注册表只记成功，不记冲突 / 拒绝 / unknown [10]
9. `tools/list_changed` 或目录刷新后旧 generation 仍可派发 [5][7]
10. 用「描述写得越长越准」解决选择问题 [8][10]
11. 依赖裸 `Bash` / `shell` 预批准（等于全量 shell）[3]
12. 用关键词扫描或 LLM 评审作为技能准入唯一依据 [2][仓库]
13. 把启发式扫描、内存 pin、宿主策略交集写成「安全边界」[仓库]
14. 把厂商自测数字写成自有实现已达标 [8]
15. 在 CI 里只跑「编译 + 单测通过」就宣称技能体系安全 [2][10]

## 六、CP1–CP10 与本轮落地

| 检查点 | 本轮落点 |
|---|---|
| CP1 唯一 id / 版本 / 摘要 | `SkillManifest.Entry` + `register()` 重复 id 拒绝；`digestOf` 稳定 |
| CP2 别名冲突 | `register()` `alias-conflict`，`SkillManifestTest` |
| CP3 generation 绑定 | `generationOf` + `stale-generation` 拒绝 |
| CP4 索引行不含正文 | `line()` 只写计数 / 原因 / 状态，`security_boundary:false` |
| CP5 预算超限拒绝 | `publish()` `budget-exceeded` / `slot-limit-exceeded` |
| CP6 不可信技能越权归约 | `decideDeclaration()` DENY + `HOST_DENIED_TOOLS` |
| CP7 废弃替代可解析 | `deprecated-without-replacement` / `replacement-unresolvable` / `replacement-is-deprecated` |
| CP8 hint 不当 enforcement | 报告 A 级结论；本层完全不读 MCP annotations |
| CP9 失败不自动换工具 | `publish()` 拒绝即空目录，无 fallback 选主后端 |
| CP10 N×M 表驱动 | 21 条纯 JVM 用例覆盖 frontmatter × 状态 × 预算 × 来源 |

## 七、证据边界

- **本轮读到官方原文**：[1][2][4][5][6][7][8]。MCP 2026-07-28 的 `ttlMs` / 12 个月窗口来自官方 SEP 影响导读与发布说明转载 [5][7]，英文 schema 快照未在仓库固定，标 A-。
- **厂商自测 / 产品文档**：[3][8]；数字只作方向，不进评分基线。
- **沿用未独立复核**：SEP-2640 条文、三篇 arXiv、Snyk / Alibaba / ToolRet / RAG-MCP 数字、仓库 `docs/skills.md` 既有引用。
- **待核实**：Kotlin MCP SDK 对 2026-07-28 的对齐版本、Skills over MCP 各产品档位启用矩阵、LLM 直选 N 个 schema 的准确率曲线。
- **未做**：真机技能安装/加载、语义意图评审、活跃技能栈、审批 token 五元组、detached signature、`AuditChain` 接入、per-skill 沙箱。逐条见 `EXCEPTIONS.md` O 段。

## 来源清单

[1] Agent Skills Specification（frontmatter / 目录结构 / allowed-tools），Anthropic / agentskills.io，https://platform.claude.com/docs/zh-TW/agents-and-tools/agent-skills/overview 与官方 Specification 页
[2] AST01 — Malicious Skills（CRITICAL；Snyk ToxicSkills 100% 双向量；USENIX Security 2026 98,380 / 157 / 632 / 73.2% / 54.1%，arXiv:2602.06547），OWASP Agentic Skills Top 10，https://owasp.github.io/www-project-agentic-skills-top-10/ast01
[3] Claude Code skills（`allowed-tools` 预批准 / 未列出仍可调用 / `disallowed-tools`），Anthropic，https://docs.claude.com/zh-TW/docs/claude-code/skills
[4] Agent Skills 概览（name/description 约束、安全注意事项），Claude Platform Docs，https://platform.claude.com/docs/zh-CN/agents-and-tools/agent-skills/overview
[5] MCP SEP 影响导读（SEP-2549 ttlMs/cacheScope、SEP-2575/2567 无状态、SEP-2577 12 个月废弃窗口），Model Context Protocol，https://modelcontextprotocol.info/zh-cn/docs/reference/sep-impact-guide
[6] ToolAnnotations（"All properties in ToolAnnotations are hints" / NEVER for untrusted servers），MCP Kotlin SDK API 文档，https://modelcontextprotocol.github.io/kotlin-sdk-core/io.modelcontextprotocol.kotlin.sdk.types/-tool-annotations/
[7] MCP Ships the 2026-07-28 Specification（正式发布、列表 TTL、12 个月窗口、Tier1 SDK），Behavioral Layer 转述官方博客，https://behaviorlayer.ai/signal/mcp-2026-07-28-spec-ships
[8] Introducing advanced tool use on the Claude Developer Platform（Tool Search Tool、55K/134K/72K→8.7K、85%、Opus 4 49→74%、Opus 4.5 79.5→88.1%），Anthropic，https://www.anthropic.com/engineering/advanced-tool-use
[9] Skills Extension（SEP-2640, Final）与三篇 arXiv（2510.26328 / 2605.11418 / 2605.05274），沿用子调研，未独立复核
[10] 本轮子调研报告《2025–2026 年 Agent 技能体系与工具注册发现工程对标报告》（结构 A–E、CP1–CP10、18 条反面清单）
[11] 仓库证据：`docs/skills.md`、`skills/guard/SkillDefinitionGuard.kt`、`skills/guard/SkillSurfaceContract.kt`、`data/repository/SkillRepository.kt`、`tools/SkillLoadTool.kt`、`skills/manifest/SkillManifest.kt`、`docs/mcp.md`、`evals/tool-system-acceptance.md`
[12] 板块 8 已核实的 MCP 2026-07-28 Key Changes：https://modelcontextprotocol.io/specification/2026-07-28/changelog

## 八、复核闭环

代码提交 `30beefb` 的 `build` **#48773301164 → success**，同提交 `mcp-protocol` #48773301163、`web-toolchain` #48773301227、`secret-scan` #48773301110 全 success。构建证据分三轮：首次 `9aebe65` 的 `build` #48770270379 因 `SkillManifest.generationOf` 的 Long/Int 类型推断失败；`dd4f9ce` 修正编译后 `build` #48771027313 又因把 `SkillSurfaceContract.POLICY_VERSION` 升为 `board09-2` 触发 14 个跨板块版本守卫测试失败（该常量是全仓锚点）；`30beefb` 把契约锚点改回 `board09-1`、把新策略版本留在 `SkillManifest.POLICY_VERSION = board09-2` 后全绿。三轮均如实记录，不包装成一次通过。 文档提交只补证据与简报，不改源码；本板块构建证据以代码提交为准。
