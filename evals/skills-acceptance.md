# Board 9 · 技能体系验收（2026-12-11）

评分口径沿用 `evals/tool-system-acceptance.md` 与 `evals/browser-acceptance.md`：0–10 每维，**无自动化证据封顶 7.0**（安全/注入维 6.0）；9.0+ 需可重跑测试 + 定量结果 + 失败路径覆盖；总分 ≥9.0 且无维低于 8.0 才算「顶尖」。分数只来自仓库内可复现用例与 CI 结论，不来自「代码看起来完整」。外部厂商数字（Anthropic Tool Search、Snyk / Alibaba 扫描）只作方向依据，不进基线。

## 可重跑证据

| 测试 | 用例 | 证明 |
|---|---:|---|
| `SkillManifestTest`（本轮新增） | 18 | frontmatter BOM/CRLF/引号/`|` 无关键；宿主交集与越权归约；重复 id / 别名 / stale generation / 废弃替代三类拒绝；预算与槽位**拒绝**；加载 DENY；NDJSON 不泄漏正文 |
| `SkillManifestWiringTest`（本轮新增） | 6 | 目录构建、加载拒绝、契约升级、既有 parser/guard 未改写、纯 JVM、文档 marker 六处源码级锁定 |
| `SkillSurfaceContractTest`（更新） | 18 | 18 项契约 10/4/4、`board09-1`（跨板块锚点不变）、partial/absent 名单、`requiredGates()` 派生、NDJSON 无边界声明 |
| `SkillDefinitionGuardTest` | 48 | 12 族扫描、Unicode Tag / 零宽 / bidi、FNV+SHA-256 pin、同版本 rug pull、引用路径策略、四处接线 |
| `SkillSaveGuardTest` | 10 | 保存门、随包技能干净、guest CLI 启发式与风险字段 |
| `BundledSkillsAssetTest` / `SkillMdLineEndingTest` / `WorkBuddySkillMdTest` | 15 | 随包技能 ≤4096 B、描述 ≤200 字符、4 份 playbook ≤8192 B、LF/CRLF/CR/BOM/块标量 |
| `SkillScanParityTest` / `SkillStaleMetadataTest` | 30 | 磁盘签名稳定、熔断阈值、无逐行 requery、陈旧元数据自愈 |
| `RemoteSourcePolicyTest` / `SkillRegistryTest` / `SkillArchivePolicyTest` | 22 | HTTPS/主机白名单、SHA-256、版本降级拒绝、zip 路径与炸弹 |
| `SkillRadarTest` / `SkillScoutTest` / `SkillSourceUrlTest` / `SessionSkillsSheetDetailTest` | 49 | 发现、匹配、来源 URL、会话覆盖 UI |
| `tests/web_guard_test.py` 等 Python 契约 | 108 | 出站、DNS pinning、重定向复检、有界读、审计 |

本轮新增 **24 条 JVM 用例**（18 + 6），并把契约计数从 10/2/6 更新为 10/4/4。代码提交 `30beefb` 的 `build` **#48773301164 → success**（assemble / 全量 unit-tests / evals / audit / device-smoke 全 success），独立工作流 `mcp-protocol` #48773301163、`web-toolchain` #48773301227、`secret-scan` #48773301110 全 success。构建证据分三轮：首次 `9aebe65` 的 `build` #48770270379 因 `SkillManifest.generationOf` 的 Long/Int 类型推断失败；`dd4f9ce` 修正编译后 `build` #48771027313 又因把 `SkillSurfaceContract.POLICY_VERSION` 升为 `board09-2` 触发 14 个跨板块版本守卫测试失败（该常量是全仓锚点）；`30beefb` 把契约锚点改回 `board09-1`、把新策略版本留在 `SkillManifest.POLICY_VERSION = board09-2` 后全绿。三轮均如实记录，不包装成一次通过。

## 12 维评分

| # | 维度 | 分 | 依据与限定 |
|---:|---|---:|---|
| 1 | 格式与 frontmatter | 9.0 | 官方 name/description 约束对齐；LF/CRLF/CR/BOM/块标量/`display_name`/双语描述全有单测；`name==目录名` 未做逐目录 lint |
| 2 | 渐进披露三级 | 8.5 | 20 槽目录 + 200 code points 描述 + `N more` 提示 + 4 份按需 playbook + `skill_load` 第二层；第三层由受限文件工具承载，非通用 Read/Bash |
| 3 | 目录治理与预算 | 9.2 | 本轮 `SkillManifest`：唯一 id / 别名 / generation / 废弃替代 fail-fast，code-point 预算**拒绝而非截断**；无构建期签名清单 |
| 4 | 权限交集与越权拒绝 | 8.5 | 宿主是上限、裸 shell 永久拒绝、加载前 DENY；**有效工具集未在每次工具调用时强制**，无活跃技能栈与审批 token |
| 5 | 版本 / 别名 / 废弃 | 9.0 | 版本比较、降级拒绝、替代可解析、generation 绑定；无 12 个月废弃窗口的日历治理 |
| 6 | 注入与投毒扫描 | 8.0 | 12 族 + 隐藏 Unicode + 边界通知 + 保存门，48 条 guard 用例；**启发式不是边界**，语义/ paraphrase 载荷无 marker |
| 7 | 内容钉死与 rug pull | 8.5 | 原始 SKILL.md FNV+SHA-256 pin、同版本换内容即 CONTENT_CHANGED、updateFromURL 显式重批准；pin 在内存，重启后 FIRST_SEEN |
| 8 | 来源与供应链 | 8.5 | HTTPS + 主机白名单 + SHA-256 + 归档策略 + 磁盘签名熔断；**无 detached signature / provenance**，远程 hash 来自同一未验签通道 |
| 9 | 治理与审计链 | 6.5 | 每导入/加载/目录一条脱敏 NDJSON；但走 `android.util.Log`，未接板块 4 的 `AuditChain`，无可外部锚定的批准/撤销历史 |
| 10 | 会话与隔离 | 6.5 | 会话级启用覆盖；脚本仍是普通 PRoot guest 进程，`/dev` 含 `/dev/socket/*` bind-mount，无 mount/net/pid namespace / seccomp |
| 11 | 可观测与回放 | 8.5 | `skill-definition` / `skill-surface` / `skill-metadata` / `skill-manifest-*` 四类 NDJSON，字段可解析且有源码级接线锁定；无跨进程回放链 |
| 12 | 真机与语义验证 | 6.0 | 无真机技能安装/加载、无 LLM 语义意图评审、无 ≥100 条技能攻击语料、无 2 GB / Doze 数据 |

合计 96.7 / 12 = **8.06**。**不宣称 9.0+**：第 4、9、10、12 维受「无运行时强制 / 无审计链 / 无隔离 / 无真机」限制，第 6 维受「启发式」限制。逐条登记在 `EXCEPTIONS.md` O 段。

## 与领先实现的对照

- **Agent Skills 规范**：格式与三级披露对齐；差距在 `allowed-tools` 的运行时强制、`disable-model-invocation` 的 UI / 显式调用通道、`disallowed-tools` 一类宿主收紧 [1][3]。
- **MCP 2026-07-28 / SEP-2640**：列表 TTL 与 generation 绑定的思路已用 `generationOf` 落地；但 Skills over MCP 的 MUST 校验（URI 白名单、字节大小、SHA-256、frontmatter 逐字段比对）未完整实现，标待核实 [5][9]。
- **Anthropic Tool Search / Code Mode**：本仓工具面仍以内置为主，全量注入在当前规模合理；厂商 85% / 49→74% 数字是内部评测，本轮**不移植为自有结论** [8]。
- **OWASP AST01 / AST03**：仓库把恶意技能与过度授权列为 CRITICAL/HIGH，本轮把「宿主策略 ∩ 声明」做成硬判定，但仍缺 detached signature 与 semantic intent vetting [2]。

## 例外与未覆盖

见 `EXCEPTIONS.md` O 段；研究结论与证据分级见 `docs/research/skills-2026-12-recheck.md`；六步简报见 `DELIVERY.md` 板块 9。
