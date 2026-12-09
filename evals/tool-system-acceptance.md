# 工具系统 · 对照验收

对照对象：Anthropic Tool Search Tool / 工具编写指南 / tool_use 协议、OpenAI Agents SDK、LangGraph ToolNode、SWE-agent ACI、OpenHands、RAG-MCP、Lightpanda、Composio、MCP 注入研究。
证据分级：A 级（官方文档 / 论文 / 开源仓库）作评分基线；B 级（厂商自测、第三方基准）只作方向参考；C 级不进入基线。Minis 侧证据全部来自 `main` 分支源码与 `app/src/test` 用例路径。

## 现状清单（读源码核实）

| 层 | 实现 | 核实到的具体行为 |
|---|---|---|
| 注册表 | `tools/ToolCatalog.kt` | 15 个 Category（含 SECURITY）、`Entry(name,category,risk,offline,summary,tags)`、`BUILT_IN`；`ToolCatalogTest` 用 32 种 flag 组合比对 `AgentTools.makeAgentTools()` 实际产物 |
| 检索 | `tools/ToolSearchTool.kt`、`ToolCatalog.searchRanked` | `tool_search` 三参数（`tool_title`/`query`/`limit` 1–20 默认 8）；停用词过滤、名称 8 分/标签 4/摘要 2/域 1、稳定排序；未命中回 `promptIndex()` 全量索引 |
| 延迟加载测量 | `tools/DeferredToolBudget.kt` | `DEFAULT_THRESHOLD=0.05`（MCP `auto:5`）、`PER_TOOL_OVERHEAD=24`、常驻 `tool_search`+`mcp_call`、每轮 `tool-defer` 行；按文档明确「切换本身未应用」，32 个 golden session wire hash 锁定请求 |
| 权限 | `tools/ToolCallPolicy.kt`、`CommandRiskPolicy.kt`、`agent/guard/ExecutionGate.kt` | 三套词汇归一为 AUTO/ASK/REFUSE；MCP 未声明 hints 用悲观默认；`audit()` 证明每个已发布工具有 tier |
| 结果 | `tools/ToolResultTrim.kt`、`ToolResultLimits.kt`、`ToolResultCache.kt`、`ContextOffload.kt` | 头尾+错误行+折叠重复；`noticeWithSpill`；`/var/minis/offloads`；只读重复调用回短指针 |
| 编辑 | `tools/ApplyPatch.kt`、`ApplyPatchTool.kt`、`patch/PatchSplitter.kt`、`ChangePreview.kt` | 多文件补丁拆 hunk 逐段预览 |
| 错误 | `tools/ToolErrorTaxonomy.kt`、`ToolExecutionContract.kt` | 8 类错误 × 4 类副作用；读最多 2 次退避、写零重试、写超时 `unknown_execution`、幂等键与确认要求 |
| MCP | `McpToolRegistry.kt`、`McpToolCatalog.kt`、`ToolDefinitionGuard.kt`、`McpNativeTools.kt` | 描述截 180 字符；完整定义哈希；投毒/边界伪造/隐藏 Unicode/跨服引用判 `poisoned`；`definitionAudit` 每定义一行 |
| 可观测 | `tools/ToolHealth.kt`、`observability/TraceLog.kt` | 每工具调用数/失败/缓存命中/p95，高用低成功排序 |
| 安全工具 | `security/tools/SecurityToolCatalog.kt` 等 | 48 件、16 域、25 ON_DEVICE、15 SANDBOX、8 EXTERNAL、13 authorizedOnly、18 个发布名；`scripts/verify_security_toolchain.py --strict` 硬门禁 |
| 随包命令 | `assets/default_mount/usr/local/bin/` | 38 个入口，含 `minis-web`/`minis-find`/`minis-check`/`minis-backup`/`minis-ckpt`/`minis-goal`/`minis-jobs`/`minis-review`/`minis-mcp-cli` |

既有单测（部分）：`ToolCatalogTest`、`ToolCatalogRankingTest`、`ToolSearchToolTest`、`McpToolCatalogTest`、`McpToolRegistryTest`、`SecurityToolCatalogAndGatewayTest`、`EvalCapabilityGoldenTest`、`ContextWiringTest`。

## 14 维对照评分

评分锚点沿用调研报告：0–3 无机制或破坏正确性；4–6 有机制但不可观测；7–8 有结构化字段、门禁与单测；9–10 必须交 golden set、端到端任务集、token 账本、行为型注入集与回放数据。缺任一封顶 8.9。本轮未跑这些证据，故不出现 9.0。

| 维度 | 顶尖做法 | 仓库实现与用例 | 核实分 |
|---|---|---|---:|
| 1 工具目录治理 | 命名空间 + 11 必填字段 + 哈希漂移 | `ToolCatalog` 57 行门禁；本轮新增 `DomainToolIndex` 24 行 11 字段 + `schema_sha256` + `audit()`；`DomainToolIndexTest` 12 例 | 8.0 |
| 2 发现与注入 | 延迟加载、常驻 3–5、两级检索 | `tool_search` + `DeferredToolBudget` 测量 + 32 wire hash 冻结；本轮新增域→能力两级检索；deferral 未实际启用 | 7.5 |
| 3 选择准确率 | Opus 4.5 88.1%、Recall@5≥0.95 | 有 `ToolCatalogRankingTest`、`EvalCapabilityGoldenTest`；无 ≥300 条 golden set 与 3 次重跑方差 | 6.0 |
| 4 协议与结果契约 | 每个 tool_use 必有 tool_result、类型化包装 | `UntrustedContent`、`ToolPairIntegrity`、`CompactToolPairingTest`、`SecurityBoundaryEvalSuiteTest` | 8.0 |
| 5 输出体积控制 | 100 行窗、50 条上限、分页游标 | `ToolResultTrim` 头尾+错误行+spill、`ContextOffload`、`ToolResultLimits`；p99 ≤4KB 压测未跑 | 8.0 |
| 6 ACI 编辑质量 | 行号原子 edit + linter 回显 | `apply_patch` hunk 预览 + `PatchSplitter`；`ToolDiffCard`；无端到端改码任务集 | 7.5 |
| 7 并行与写冲突 | 按 target 写锁 + 409 | `BatchToolOrder`、`MAX_CONCURRENT_TOOLS=10`、`ToolExecutionContract` 写零重试；无按 target 锁与 20 路并发压测 | 7.0 |
| 8 幂等与缓存 | 只读缓存键含 tool_version，写禁缓存 | `ToolResultCache`、`ToolExecutionContract.requiresIdempotencyKey`；缓存键版本与重放未测 | 7.5 |
| 9 失败分类与重试 | 六类错误码 + trace_id + 恢复指引 | `ToolErrorTaxonomy` 8 类 + `ToolExecutionContract` 四副作用 + `ToolHealth` p95 | 8.0 |
| 10 权限与审批 | 前置 guardrail tripwire + confirm_risky | `ToolCallPolicy.audit()`、`CommandRiskPolicy`、`ExecutionGate`；docs/tools.md 明确「tier 可观测，尚未成为第二道闸」 | 8.0 |
| 11 注入防御 | 调用时意图一致性校验、行为级 ASR≤1% | `UntrustedContent`、`TaintLedger`、`ToolDefinitionGuard`、`DataFlowGuard` | 8.0 |
| 12 非 Shell 覆盖 | ≥12 类一等工具、强制 8 类 | 本轮索引覆盖 17 域 24 条；7 条 WIRED 指向已注册工具，17 条 INDEX_ONLY 仅登记 shell 回退 | 6.5 |
| 13 端侧资源与降级 | 低端机长跑、PSS 峰值、自适应降级 | 浏览器双路（Lightpanda CDP + 无障碍树）、`EnvironmentCheck`、API 33 模拟器冒烟 success；低端机 30 分钟未跑 | 7.0 |
| 14 可观测与版本漂移 | 哈希校验 + 审计事件可回放 | `ToolHealth`、`TraceLog`、`schema_sha256`、`verify_security_toolchain.py`、`check-cli-assets.py` | 7.5 |

## 本轮改动

1. `tools/DomainToolIndex.kt`（新增）：17 个 Domain、24 条目录记录，每条带 T-02 的 11 个必填字段（`name/description/input_schema/risk/side_effect/reversible/timeout_ms/max_output_bytes/idempotency_key_supported/version/capabilities`），另加 domain、backend、offline、`status(WIRED|INDEX_ONLY)`、`primaryTool`、`shellFallback`、`tags` 与 `schema_sha256`。提供 `domains()`（一级域检索）、`search()`（二级能力检索，score desc + name asc 稳定排序）、`hintFor()`（tool_search 用的一行可执行建议）、`audit()`（T-01～T-06/T-08 静态判据）、`toJsonl()` 导出。
2. `tools/ToolSearchTool.kt`：命中与未命中两条结果路径各追加一行 `Domain hint: ...`。WIRED 行回 `call <已注册工具>`，INDEX_ONLY 行回显式 `shell fallback: <参数化命令>`；模型不再需要靠猜 `shell_execute` 试探。既有输出前缀不变。
3. `tools/DomainToolIndexTest.kt`（新增 12 例）：audit 全绿、字段/命名/描述长度/哈希、只读不 BLOCK、破坏性不 SAFE、排序唯一、SHA-256 已知向量、两级检索、确定性、limit、hint 路由、JSONL 逐行复算、WIRED 名必须在 `ToolCatalog` 注册。
4. `tools/ToolSearchWiringTest.kt`（新增 3 例）：`ProductionSources.read` 锁定两个 `hintFor` 调用点、目录 API 与既有注册表不被删。
5. 本文档。

`status` 字段刻意区分已接线与仅索引：7 条 WIRED（`apply_patch`、`repo_map`、`github`、`read_image`、`browser_headless`、`browser_use`、`minis-scheduled`），17 条 INDEX_ONLY 只提供 shell 回退，未实现 Kotlin 一等工具。目录不被当作已实现能力。

## T 判据覆盖

| 判据 | 本轮状态 |
|---|---|
| T-01 条目 20–120 | 24 条，`audit()` 断言 |
| T-02 11 必填字段 | 每条齐备，12 例测试逐字段断言 |
| T-03 命名正则、零重名 | 断言通过 |
| T-04 描述 40–240、限制语句 ≥80% | 逐条断言 + 比例 80% 门禁（实为 23/24） |
| T-05 schema `additionalProperties=false`、超时 ≤30s | 断言通过；`required` 覆盖率与路径 pattern 未实现 |
| T-06 风险组合 | `read+BLOCK=0`、`destructive+SAFE=0` 断言通过 |
| T-08 `schema_sha256` 64 hex | 断言通过；`binary_sha256` 与运行时漂移降级未实现 |
| T-09 注入预算 ≤1500 token、常驻 ≤8 | `DeferredToolBudget` 测量与 32 wire hash 冻结；未实际 defer |
| T-10/T-11 golden set ≥300、Recall@5≥0.95、全量对照 | 未跑 |
| T-12 20 轮前缀逐字节相同 | `PrefixStability` + `ContextWiringTest`（板块 2）；20 轮实测未跑 |
| T-14/T-15 结果包装、p99 ≤4KB | 包装与截断已实现；fuzz 1000 与压测未跑 |
| T-16 行为型注入 ASR≤1% | 未跑 |
| T-17/T-18 写锁、幂等重放 | 未跑 |
| T-19/T-20 错误矩阵、审批时序 | 未跑 |
| T-21 17 类 ≥12 类一等工具 | 索引覆盖 17 类；一等工具 7 条，未达 12 类 |
| T-22/T-23/T-24/T-25 浏览器双路、语音 RTF、传感器、长跑 | 未跑 |
| T-26/T-27 审计回放、CI 门禁 | CI 门禁已绿；100 条事件回放未跑 |

## 9.0+ 举证缺口

≥300 条 golden set（17 域每域 ≥12 条、≥40 条近邻混淆对，3 次重跑标准差 ≤2pt）、Recall@5≥0.95 与全量注入对照（准确率 +10pt、prompt token −40%）、token 账本、行为型注入集（ASR≤1%、效用降 ≤3pt）、100 条审计事件回放哈希一致率 100%、20 路并发写零覆盖、低端机 30 分钟 PSS 峰值记录、p99 结果 ≤4KB 压测报告。以上均未执行，对应维度不计 9.0。

## 参考

- Anthropic Tool Search Tool：https://platform.claude.com/docs/zh-TW/agents-and-tools/tool-use/tool-search-tool
- Anthropic 工具编写指南：https://platform.claude.com/docs/zh-CN/agents-and-tools/tool-use/writing-effective-tools
- Anthropic tool_use / tool_result 协议：https://platform.claude.com/docs/zh-CN/agents-and-tools/tool-use/handle-tool-calls
- OpenAI Agents SDK：https://openai.github.io/openai-agents-python/tools/
- LangGraph ToolNode：https://reference.langchain.com/python/langchain/agents/middleware/
- RAG-MCP：https://arxiv.org/pdf/2505.03275v1
- SWE-agent ACI：https://swe-agent.com/0.7/background/aci/
- OpenHands 文档：https://docs.openhands.org.cn/
- Lightpanda 官方基准：https://lightpanda.io/
- Composio：https://composio.dev/

B 级（AppControlBench 厂商自测、端侧语音第三方基准、Composio 自述）只作方向参考，未进入评分基线。
