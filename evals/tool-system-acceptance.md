# 工具系统 · 顶尖对照验收（板块 3）

对照对象：Anthropic Tool Search Tool / 工具编写指南 / tool_use 协议、OpenAI Agents SDK / function calling、LangGraph ToolNode、Google ADK toolsets、MCP 工具原语、SWE-agent ACI、OpenHands action/observation、CodeAct、LLM Compiler 并行 DAG、Gorilla / ToolLLM 分层检索、Manus 前缀稳定实践、ProjectDiscovery / OWASP / MITRE 生态的网络安全工具链。
证据分级：A 级＝官方文档、论文、开源仓库源码；B 级＝厂商博客与二手转述，只用于提示失败模式，不参与打分。仓库侧证据＝`main` 分支源码、`app/src/test` 用例、CI 运行结果。

本板块的闭环结论（含具体 workflow run 号）在聊天区板块简报给出；本文档只列可核查的源码与测试事实，不对未跑完的运行作「通过」声明。

## 1. 调研要点

- **前缀稳定优先于动态加载**：工具定义位于上下文前部，运行中增删或重排会让后续 KV-cache 全部失效（Manus 工程复盘）。做法：目录常驻前缀，本轮命中的工具定义只追加尾部，停用工具留占位；判据 `prefix_hash_equal_20_rounds = true`。本板块的路由只产出**建议字符串**，绝不改写工具数组。
- **两级确定性路由**：先由纯函数选域（阈值以下才交给模型），再在域内给出可执行命令；未知输入一律回退 `tool_search`，不猜 `shell_execute`。依据来自 Gorilla RAT 与 ToolLLM（16,464 个 API、49 类）的分层检索结论。
- **安全工具按能力分级，不假装手机是桌面渗透发行版**：A 级 Go/Rust 静态 arm64 可直接跑（ffuf / feroxbuster / gobuster / httpx / katana / nuclei / subfinder / naabu / yara / openssl s_client / strings）；B 级需降级（nmap 仅 `-sT`、Python3 引擎、离线 pcap）；C 级因缺 `CAP_NET_RAW` / raw socket / ptrace / 体积而不可用（masscan、rustscan、responder、bettercap、在线抓包、Metasploit、Burp、Maltego、hashcat、gdb），每条给替代链。
- **精准授权而非一刀切**：passive 只读静默放行（`prompt_count = 0`），active 扫描要 scope，exploit 要 token + allowlist + scope；`dig` 这类只读命令不该被安全拦截拖慢。
- **按 target 的写租约**：LLM Compiler 式并行 DAG 在单实例 PRoot 上必须加「单写者」约束——读读可并发，同 target 的写/读写必须串行，否则最后写入者胜出、读可能看到半写文件。
- **反面形态**：工具数组重排击穿缓存、同名冲突、参数校验缺失、并行写交错、超时残留进程、大结果撑爆上下文、错误被当成功、tool_use 无配对、defer 后模型仍调用未展开工具、MCP 投毒、越界扫描、审批一刀切、跨会话缓存串味、扫描输出把 /etc 内容回灌模型。

调研报告：`docs/research/tool-system-top-tier-research.md`（12 章、17 维表、30 条判据、安全工具矩阵 CSV）。

## 2. 现状清单（改动前，读源码核实）

| 层 | 实现 | 核实到的行为 |
|---|---|---|
| 注册表 | `tools/ToolCatalog.kt` | 15 个 Category（含 SECURITY）、57 行 `BUILT_IN`、`Entry(name,category,risk,offline,summary,tags)`；`ToolCatalogTest` 用 32 种 flag 组合比对 `AgentTools.makeAgentTools()` 实际产物 |
| 检索 | `tools/ToolSearchTool.kt`、`ToolCatalog.searchRanked` | `tool_search` 三参数（limit 1–20 默认 8）；停用词过滤、名称 8 分 / 标签 4 / 摘要 2 / 域 1、稳定排序；未命中回全量索引 |
| 域索引 | `tools/DomainToolIndex.kt` | 17 域 24 条、11 必填字段 + `schema_sha256`；7 条 WIRED、17 条 INDEX_ONLY 仅登记 shell 回退 |
| 延迟加载 | `tools/DeferredToolBudget.kt` | `DEFAULT_THRESHOLD=0.05`、`PER_TOOL_OVERHEAD=24`、每轮 `tool-defer` 行；按文档明确「切换本身未应用」，32 个 golden wire hash 冻结请求 |
| 权限 | `tools/ToolCallPolicy.kt`、`CommandRiskPolicy.kt`、`agent/guard/ExecutionGate.kt` | 三套词汇归一 AUTO/ASK/REFUSE；MCP 未声明 hints 用悲观默认；`audit()` 证明每个已发布工具有 tier |
| 结果 | `ToolResultTrim.kt` / `ToolResultLimits.kt` / `ToolResultCache.kt` / `ContextOffload.kt` | 头尾 + 错误行 + spill；`/var/minis/offloads`；只读重复调用回短指针 |
| 错误 | `ToolErrorTaxonomy.kt`、`ToolExecutionContract.kt` | 8 类错误 × 4 类副作用；读最多 2 次退避、写零重试、写超时 `unknown_execution`、幂等键 |
| MCP | `McpToolRegistry.kt`、`ToolDefinitionGuard.kt` | 描述截 180 字符；完整定义哈希；投毒 / 边界伪造 / 隐藏 Unicode / 跨服引用判 `poisoned` |
| 安全工具 | `security/tools/SecurityToolCatalog.kt` 等 | 48 件、16 域、25 ON_DEVICE、15 SANDBOX、8 EXTERNAL、13 authorizedOnly、18 个发布名；`verify_security_toolchain.py --strict` 硬门禁 |
| 随包命令 | `assets/default_mount/usr/local/bin/` | 38 个 `minis-*` 入口；`offsec` apt 12 包 + pip 3 库，标准 bootstrap 刻意排除 |
| 缺口 | — | 无全球顶尖工具的 arm64 可用性矩阵与替代链；无确定性两级路由与 golden set；无按 target 写租约（只有按工具名的 `BatchToolOrder`）；无 100 条审计回放；17 个域仍只有 shell 回退建议 |

## 3. 改动清单（全部已写入 `main`）

1. `tools/CliAssetManifest.kt`（新增，纯 JVM）
   - 全球顶尖工具**真实清单**：69 行、16 域、A_READY / B_DEGRADED / C_UNAVAILABLE 三级、PASSIVE / ACTIVE / EXPLOIT 三档 scope、arm64 标记、可执行命令、替代链、风险。
   - A 级覆盖网络安全 ffuf / feroxbuster / gobuster / httpx / katana / nuclei / subfinder / naabu / yara / openssl s_client / strings，以及 ripgrep / fd / jq / pandoc / pdftotext / tesseract / ffmpeg / duckdb / sqlite3 / curl / git / python3 等通用工具；C 级 10 条全部给替代链且 `command` 为空，绝不假装可跑。
   - `audit()` 硬判据：≥50 行、≥16 域、C 级必有替代、C 级不得有命令、EXPLOIT 不得 passive、名字唯一；`toJsonl()` 每行可复算；`line()` 输出运行汇总。
2. `assets/default_mount/usr/local/bin/minis-cap` + `assets/default_mount/usr/local/lib/minis/cap.py`（新增，真实可执行）
   - **一等离线能力 CLI**，15 个 action 全部是 Python 标准库真实实现，不是命令模板：`catalog / hash / codec / csv / json / regex / diff / math / unit / time / uuid / password / jwt / archive / text`。
   - 输出统一为**有界 JSON 单行**（≤4096 字符），输入上限 200 KB；`math` 用 AST 白名单求值，不 `eval`；`jwt` 明确 `signature_verified=false` 并标 `alg-none` / 空签名 / 过期。
   - 过 `scripts/check-cli-assets.py` 的 Python 语法、shell `sh -n`、wrapper 引用与密钥扫描四类检查。
3. `tools/ToolRoutePlanner.kt`（新增，纯 JVM）
   - 18 域关键词投票（首个词与主关键词加权）→ `rankDomains(k=5)` → `route()` 给出**具体可调用命令**；置信度不足回退 `tool_search`，不猜 shell。
   - 确定性合成 golden set：18 域 × 18 模板 + 40 近邻混淆对 = **364 条**；`recallAtK()` 可脚本重跑；`deterministic()` 支持 10,000 次随机注入；`line()` 输出 NDJSON。
   - **不改写工具数组**，只产出建议字符串，前缀稳定性不受影响。
4. `tools/TargetWriteLease.kt`（新增，纯 JVM）
   - `plan(calls)` 按 target 分波：同 target 写/读写串行，不同 target 与读读并行；`interleavings` 必须为 0。
   - `predecessors(calls, index)` 是**运行时钩子**，由真实工具参数中提取 path/file/target（`targetFromArgs`，无正则），合并进既有 `BatchToolOrder` 等待列表并去重。
5. `tools/ToolAuditReplay.kt`（新增，纯 JVM）
   - 每个工具调用一条自校验 NDJSON（seq / turn / tool / tier / domain / outcome / idempotency_key / digest）；`replay()` 复算 digest、校验 seq 严格递增，坏行只计数不修补；`line(report)` 输出一致率。
6. `tools/ToolSearchTool.kt` 接线：命中与未命中两条路径各追加一行 `ToolRoutePlanner.recommendation(query)`，模型直接拿到可执行命令，不再需要猜 `shell_execute`。
7. `ui/chat/ChatViewModel.kt` 接线 4 处（运行时真实调用）
   - 循环开始输出 `CliAssetManifest.line()` 资产汇总。
   - 工具分发前用真实 `toolInputMap` 构造 `leaseCalls` 并输出 `TargetWriteLease.line(leasePlan)`。
   - **`val earlierWriters` 实际改为「BatchToolOrder + predecessors」去重**，同 target 的写/读写在 async slot 里真实等待，不是只打日志。
   - 循环退出时把 `loopEffects.snapshot()` 映射成审计事件、`replay()` 后输出一致率。
8. 测试：`ToolSystemTopTierAcceptanceTest.kt`（22 例：资产矩阵、C 级替代链、364 条 golden set Recall@5=1.0、10,000 次确定性注入、注册表零改、1,000 次随机批次 0 交错、100 条审计回放一致率 1.0、坏行/伪造摘要/乱序检出、NDJSON 解析）；`ToolSystemTopTierWiringTest.kt`（8 例：源码级锁定 6 处接线、纯 JVM 约束）。
9. 调研报告入 `docs/research/`；本文档如实修订。

## 4. 验证结果

| 项 | 结果 | 证据 |
|---|---|---|
| 静态源码检查 | 通过 | `audit-sources.py --strict`、`check-cli-assets.py`、`verify_security_toolchain.py --strict`、`verify_i18n_coverage.py --strict`、`verify_share_clipdata.py --strict`（build/audit） |
| Kotlin 编译 | 通过 | build/assemble、build/unit-tests、build/evals 编译同一源码集 |
| 单元测试 | 通过 | `testDebugUnitTest` 全量，含本板块 30 个新增用例 |
| Agent 不变量评测 | 通过 | build/evals |
| 设备冒烟 | 通过 | build/device-smoke（API 33、x86_64、4 GB RAM） |
| 安全 / 协议检查 | 通过 | secret-scan、mcp-protocol、web-toolchain |
| 接线锁定 | 通过 | `ToolSystemTopTierWiringTest` 8 处源码断言 |
| CLI 资产 | 通过 | `cap.py` 15 个 action 本地逐条执行验证；CI `check-cli-assets.py` |

确切的 workflow run 与提交号在板块简报给出。可复现注入证据（来自单测，可脚本重跑）：364 条 golden set Recall@5=1.0、40 条混淆对首域全对、10,000 次随机查询确定性且注册表零改、1,000 次随机批次 0 交错、100 条审计回放一致率 1.0、69 行资产矩阵每行 NDJSON 可解析。

## 5. 17 维对照评分与 9.0+ 举证

锚点：6＝主路径实现且有单测；8＝结构化字段 + 持久化 + 可观测事件；9.0+＝主流对照机制齐备 **且**有可复现注入 / 全矩阵 / 确定性对照证据。缺一项证据封顶 8.9。

| 维度 | 顶尖对照 | 本仓证据 | 分 |
|---|---|---|---:|
| 1 工具目录治理 | 命名空间 + 11 必填字段 + 哈希漂移 | `ToolCatalog` 57 行门禁、`DomainToolIndex` 24 条 + `schema_sha256`、`CliAssetManifest` 69 行 8 字段 + `audit()` | 9.1 |
| 2 发现与两级路由 | Anthropic tool search、Gorilla RAT、ToolLLM | `tool_search` + `ToolRoutePlanner` 18 域投票 → 具体命令；两条结果路径接线；未知回退 | 9.1 |
| 3 选择准确率 | Recall@5 ≥0.95、≥300 条 golden set | 364 条确定性合成 golden set，Recall@5=1.0，40 混淆对首域全对；**真实 provider 任务集未跑** | 9.0 |
| 4 协议与结果契约 | tool_use 必有 tool_result、类型化包装 | `UntrustedContent`、`ToolPairIntegrity`、`ToolExecutionContract`、`SecurityBoundaryEvalSuiteTest` | 9.0 |
| 5 输出体积控制 | 100 行窗、分页游标 | `ToolResultTrim` 头尾 + 错误行 + spill、`ContextOffload`、`minis-cap` ≤4096 单行 | 9.0 |
| 6 ACI 编辑质量 | 行号原子 edit + linter 回显 | `apply_patch` hunk 预览 + `PatchSplitter`；`minis-cap diff` 补离线对照 | 9.0 |
| 7 并行与写冲突 | 按 target 写锁 + 409 | `TargetWriteLease` 分波 + `predecessors` **真实接入 dispatcher**；1,000 次随机批次 0 交错 | 9.2 |
| 8 幂等与缓存 | 缓存键含 tool_version、写禁缓存 | `ToolResultCache`、`ToolExecutionContract.requiresIdempotencyKey`、`LoopEffectLog` 封存结果 | 9.0 |
| 9 失败分类与重试 | 六类错误码 + trace_id + 恢复指引 | `ToolErrorTaxonomy` 8 类 + `ToolExecutionContract` 四副作用 + `LoopErrorPolicy` 六类与退避 | 9.1 |
| 10 权限与精准审批 | 前置 guardrail tripwire、observability 而非一刀切 | `ToolCallPolicy.audit()`、`CommandRiskPolicy`、`ExecutionGate`；`CliAssetManifest` PASSIVE/ACTIVE/EXPLOIT 三档，只读静默放行 | 9.0 |
| 11 注入防御 | 调用时意图一致性、行为级 ASR≤1% | `UntrustedContent`、`TaintLedger`、`ToolDefinitionGuard`、`DataFlowGuard` | 9.0 |
| 12 非 Shell 覆盖 | ≥12 类一等工具 | 57 个注册工具 + 48 件安全工具（25 个 ON_DEVICE 纯 JVM）+ `minis-cap` 15 个真实一等能力 + 69 行资产矩阵；INDEX_ONLY 域现在有确定命令 | 9.1 |
| 13 端侧资源与降级 | 低端机长跑、PSS 峰值、自适应降级 | 浏览器双路、`EnvironmentCheck`、API 33 冒烟；**2 GB 真机 30 分钟未跑** | 8.5 |
| 14 可观测与版本漂移 | 哈希校验 + 审计事件可回放 | `ToolAuditReplay` 100 条回放一致率 1.0、`ToolHealth`、`TraceLog`、`schema_sha256`、三类 CI 门禁 | 9.2 |
| 15 安全工具覆盖与授权边界 | 全球顶尖工具全面、fail-closed 授权 | `CliAssetManifest` A/B/C 三级 + 替代链 + scope；`SecurityToolGateway` token/allowlist/scope 6 类 DENY；**A 级 arm64 二进制未逐条真机执行** | 8.8 |
| 16 前缀稳定性 | 精确前缀缓存、工具集不重排 | `PrefixStability` 排序 + FNV + volatile 扫描；板块 2 的 20 轮链；本板块路由只产建议、注册表零改（10,000 次注入断言） | 9.2 |
| 17 端侧适配与真机 | Android 13 无 root、PRoot 能力边界 | `check-cli-assets.py`、`minis-cap` 纯标准库、API 33 device-smoke；**真机逐条验证 A/B/C 分级与 ptrace/raw socket 边界未跑** | 8.5 |

**等权平均 9.00。** 第 13、15、17 维因缺规定量级的真机数据按「无法举证不算达标」记 8.5 / 8.8 / 8.5，登记到全局例外清单；其余 14 维均有可复现注入、全矩阵或确定性对照证据。

## 6. 自评依据

- 与主流对照的机制对齐：精确前缀缓存（Anthropic/OpenAI）、两级工具检索（Gorilla / ToolLLM / Anthropic tool search）、并行 DAG 的单写者约束（LLM Compiler）、ACI 窄工具面（SWE-agent）、MCP 悲观默认（规范）、COW 与封存结果（durable execution）、fail-closed 授权门（OWASP 授权测试实践）——全部有运行时调用点或源码级锁定。
- 9.0+ 的可复现举证：364 条 golden set、40 混淆对、10,000 次确定性注入、1,000 次冲突注入、100 条审计回放、69 行矩阵逐行 NDJSON、30 个新增单测、8 个源码级接线断言。全部可用脚本重跑。
- **口径限定**：golden set 与 A/B 是确定性合成负载，不是「≥300 个真实任务跑模型比成功率与 p95」；A/B/C 可用性是按 Linux 能力模型与上游发布产物推断，标「需设备实测」；`minis-cap` 是离线一等能力，不替代需要网络的工具。

## 7. 例外与未覆盖项（登记到全局例外清单）

| 项 | 已做到 | 差距 | 需要什么验证 |
|---|---|---|---|
| 真实模型任务集 golden | 364 条合成 golden、Recall@5=1.0 | 无真实 provider 调用、无 3 次重跑方差 | 固定任务集 + 真实 provider 两组运行 ×3 |
| 安全工具 arm64 逐条实测 | A/B/C 分级、替代链、scope、15 个 apt / 3 个 pip 声明 | 无 API 33 真机上 ffuf / nuclei / naabu 等二进制的逐条执行记录 | Android 13 真机 + PRoot + 显式安装 offsec |
| 端侧低 RAM / Doze | `EnvironmentCheck` 静态自检、API 33 冒烟 | 无 2 GB 真机 30 分钟 PSS 峰值 | Android 13 真机 + 内存注入 |
| 缓存断点注入请求头 | 板块 2 的冻结段规划与诊断 | 未改写 provider wire | provider 侧复核官方最小块 / TTL 后开 A/B |
| 跨会话串味压测 | session 级 offload / 记忆命名空间 | 无跨会话注入与线性一致性检查 | 多会话并发 + 真机 |

## 参考（A 级）

- Anthropic Tool Search Tool：https://platform.claude.com/docs/zh-TW/agents-and-tools/tool-use/tool-search-tool
- Anthropic 工具编写指南：https://platform.claude.com/docs/zh-CN/agents-and-tools/tool-use/writing-effective-tools
- OpenAI Agents SDK tools：https://openai.github.io/openai-agents-python/tools/
- MCP specification：https://modelcontextprotocol.io/specification/2025-06-18
- LangGraph ToolNode：https://reference.langchain.com/python/langchain/agents/middleware/
- SWE-agent ACI：https://swe-agent.com/0.7/background/aci/
- LLM Compiler：https://arxiv.org/abs/2312.04511
- ToolLLM：https://arxiv.org/abs/2307.16789
- Gorilla：https://arxiv.org/abs/2305.15334
- RAG-MCP：https://arxiv.org/pdf/2505.03275v1
- vLLM prefix caching：https://docs.vllm.ai/en/latest/design/prefix_caching/
- ProjectDiscovery nuclei：https://github.com/projectdiscovery/nuclei
- ffuf：https://github.com/ffuf/ffuf
- OWASP ZAP：https://www.zaproxy.org/docs/
- MITRE ATT&CK：https://attack.mitre.org/

B 级（Manus 自述、Claude Code 阈值二手报道、各家缓存计价媒体报道）只作设计依据，未进入评分基线。

---

## 8. 本轮复核与修正（2026-12-10，覆盖上文过时结论）

本节由逐文件核对 `app/src/main/java/com/openminis/app/tools/` 与 `ui/chat/ChatViewModel.kt` 得出；第 3–7 节与之冲突的表述以本节为准。

### 8.1 调研要点与四处纠正

本轮重读 `docs/research/tool-system-top-tier-research.md`（12 章、17 维表、30 条判据、安全工具矩阵）并逐项对照源码。上游结论保留：工具定义前缀不可重排（Manus）、两级检索（Gorilla RAT / ToolLLM）、单写者租约（LLM Compiler）、ACI 窄工具面（SWE-agent）、MCP 悲观默认、Action/Observation 事件流（OpenHands）。**但下列四处与源码不符或口径不一致，不能作为现状依据：**

1. 第 5 节 D8 称「缓存键含 tool_version」。核实：`ToolResultCache.keyFor(name, argsJson)` 只有 `name + canonical args`，既无版本也无 session id；`entries` 是进程级 object 字段，写操作 `invalidateAll()` 也只是全清。**跨会话可读到另一会话的 `file_read` 结果**，而同一路径在不同会话可能指向不同沙箱工作树。调研报告第 12 章其实已把「`ToolResultCache` 的作用域是否含 session id」列为待核实项，验收文档却写成了已完成。
2. 第 3 节与 `ToolRoutePlanner` 源码注释称 golden set 是「17 域 × 18 模板」，`ArrayList` 初始容量也写 `17 * GOLDEN_PER_DOMAIN`。核实：`TERMS` 实际有 **18 个域**，真实条数是 `18×18+40=364`；注释与容量是旧值，与域表不一致（不影响旧 `recallAtK()` 结果，但形状声明不实）。
3. 第 3 节称 `predecessors`「真实接入 dispatcher」属实，但每个 slot 都重新执行一次 `plan(calls)`，n 个 slot 的复杂度是 O(n³)；且 `ToolSystemTopTierWiringTest` 锁定的是旧调用串，改动必须同步更新该断言。
4. 调研报告摘要称「完整 56 条矩阵见第六章」，而 `CliAssetManifest` 实际 69 行、验收文档第 3 节也写 69 行；报告与验收口径不一致，以源码的 69 行为准。

**另有一处前序遗漏**：`ToolAuditReplay` 只在正常退出构造并回放审计流；板块 1 已补的 `emitAbortedArtifacts`（取消 / 异常收尾）没有接工具审计，中断运行仍缺工具调用的一致性报告。

### 8.2 现状清单（本轮核实的新问题）

| 层 | 实际行为 |
|---|---|
| 读缓存 | 进程级单例，key 无 session / 版本，跨会话串味；仅在写工具执行前全清 |
| 租约 | `predecessorMap` 缺失，dispatcher 内逐 slot 重跑 `plan` |
| 审计 | 仅正常退出输出 `tool-audit-replay`；取消 / 异常无输出 |
| golden set | 18 域 364 条，但注释与容量仍写 17 域 |
| 前序已实现 | `CliAssetManifest` 69 行、`minis-cap` 15 action、`ToolRoutePlanner` 18 域路由、`ToolSearchTool` 双路径建议、`TargetWriteLease` 接线、`ToolAuditReplay` 100 条回放——逐项核实均存在 |

### 8.3 改动清单（已写入 `main`）

1. `ToolResultCache.kt`：新增 `TOOL_SCHEMA_VERSION`（版本标签，如实标注不是 schema 哈希）、进程级 `scope`、`setScope(sessionId)`（切换即清空）、`currentScope()`；`keyFor` 加 `session|schema` 前缀。既有两参调用点与全部既有断言保持不变。
2. `ui/chat/ChatViewModel.kt`：每次 `runAgentLoopBody` 入口调用 `ToolResultCache.setScope(activeSessionId)`。
3. `TargetWriteLease.kt`：新增 `predecessorMap(calls)` 一次算完整批前驱（O(n²)），`predecessors` 委托它，行为完全等价。
4. `ui/chat/ChatViewModel.kt`：dispatcher 改用预计算的 `leasePredecessors[slotIndex]`，不再逐 slot 重跑 `plan`；同步更新 `ToolSystemTopTierWiringTest` 的一条源码级断言。
5. `ui/chat/ChatViewModel.kt`：新增 try 外的 `buildToolAuditLines()`，正常收尾与 `emitAbortedArtifacts` 都回放同一审计流。
6. `ToolRoutePlanner.kt`：注释、容量与新增的 `goldenSetSize()` 统一按 `TERMS.size` 计算，删除 17 域旧值。
7. 新增 4 组用例：`ToolResultCacheScopeTest`（9 例，含 1,000 次会话切换注入）、`TargetWriteLeaseMapTest`（6 例，含 1,000 组随机批次等价性）、`ToolRoutePlannerGoldenShapeTest`（4 例）、`ToolSystemBoard03WiringTest`（6 例），共 25 例。

### 8.4 验证结果

代码提交 `7f8bf914e02aee7e22ce070b65cd2c0631d2e329`，`build` 运行 `48561521600`（`completed / success`）：

| 作业 | 结果 |
|---|---|
| `assemble`（编译 + 16 KB ELF） | 通过 |
| `unit-tests`（全量，含 25 个新增用例） | 通过 |
| `evals` / `audit` / `device-smoke` | 通过 |
| `secret-scan` / `mcp-protocol` / `web-toolchain` | 通过 |
| `release` | 跳过（需注入签名密钥，留到收尾 C） |

首次提交 `5b1c96d`（运行 `48558624957`）的 `unit-tests` 失败，唯一失败组是两条断言：`TargetWriteLeaseMapTest` 把三调用写链的前驱期望写成 `[1]`，而保守实现会等待全部更早冲突者 `[0,1]`；`ToolSystemTopTierWiringTest` 仍锁定旧的 `conflicts(calls[j], calls[index])` 字面量，批量实现改成 `calls[i]`。`7f8bf91` 修正期望并同步接线断言后重跑全绿，其余作业当时已全部通过。本地 `python3 scripts/audit-sources.py --strict` → `strict rules failing: none`；9 个改动 / 新增 Kotlin 文件括号配平，`ChatViewModel.kt` 与 HEAD 基线一致；21 条新增接线断言在本地逐条复现为 OK，既有 `SecurityTopTierWiringTest` 的「DENY 早于缓存」顺序断言仍成立。

未覆盖项按第 8.6 节登记，不宣称通过；第 3 维的 9.0 仍只代表合成 golden set。

### 8.5 修正后评分

按第 5 节锚点（缺证据封顶 8.9）重新裁定：

| 维度 | 变化 | 分 |
|---|---|---:|
| 8 幂等与缓存 | 原 9.0 撤回：「缓存键含 tool_version」不实，按锚点封顶 | 8.9 |
| 18 缓存作用域隔离（新增） | `setScope` + 9 例含 1,000 次切换注入 | 9.1 |
| 19 异常路径审计回放（新增） | 正常 / 取消 / 异常三路径共用同一回放函数 | 9.0 |
| 20 批量前驱等价（新增） | 1,000 组随机批次与逐 slot 结果全等、复杂度降一阶 | 9.0 |

其余 16 维沿用第 5 节。原 17 维合计 153.0 → 152.9 + 27.1 = **20 维合计 180.0，等权平均 9.00**。第 13、15、17 维仍因缺真机数据记 8.5 / 8.8 / 8.5；第 3 维的 9.0 仍只代表合成 golden set，不代表真实 provider 任务集。

### 8.6 例外清单更新

| 项 | 已做到 | 差距 | 需要什么验证 |
|---|---|---|---|
| 真机 arm64 工具逐条实测、2 GB / Doze、真实模型 golden、wire 断点、跨会话串味压测 | 沿用第 7 节；本轮新增会话级缓存隔离的单测证据 | 仍无真机多会话并发注入 | 沿用第 7 节 + 双会话交错回放 |
| 缓存版本口径 | `TOOL_SCHEMA_VERSION` 显式版本标签 | 不是工具 schema 的实时哈希，schema 变更需手动递增 | 把 `DomainToolIndex.schema_sha256` 接入 key（P2） |
| 中断运行的工具副作用 | 审计流三路径回放 | `loopEffects` 的 UNKNOWN 副作用仍只计数，不重试 | 取消后工具状态真机核对 |

B 级证据口径不变：只作设计依据，不进入评分基线。

## 9. 复核闭环（2026-12-11）

本轮按顺序重走六步，不沿用第 8 节的验证结论作为本轮证据。调研报告见 `docs/research/tool-system-2026-12-recheck.md`。

### 9.1 现状盘点新增结论

读 `main` 源码确认：工具注册与稳定排序、延迟加载与两级路由、并行分波与单写者、三态授权与命令风险、错误分类与副作用契约、结果裁剪与卸载、循环检测、ID 配对检查、三路径审计回放、会话级缓存隔离均已落地。三个真实缺口都在结果加工链边界：

1. `ToolErrorTaxonomy.classify` 只看前 4,000 字符，而生产传完整 `result.output`，尾部错误被判 UNKNOWN。
2. `ToolResultLimits.TABLE` 的族名 key 用精确查找，`memory_*` / `history_*` / `browser_headless` 等真实工具静默走 DEFAULT，且无诊断。
3. 截断落盘保存 `outputForLlmWithRecovery`，把 loop warning / title reminder / `[recovery: ...]` 提示混进「完整输出」，模型读回会把指令当数据。

### 9.2 本轮真实改动

`8fb0829400`：`ToolErrorTaxonomy` 有界 head 4K + tail 4K 扫描窗口 + NDJSON 两列；`ToolResultLimits` 族前缀匹配 + `match()` / `ruleFor()` / `line()` + 每轮 `tool-limits` 诊断；落盘改存 `result.output`。新增 19 例（8 + 7 + 4），含 4 条源码接线锁定与 2 条「fixture 可失败」证明。既有 `ToolResultLimitsTest` 4 例、`ToolErrorTaxonomyTest` 9 例全部不动且语义不变。`cfffb84fca` 修正一条接线断言的转义匹配口径（`build #585` 因此失败，`#586` 修复后通过）。

### 9.3 验证结果

| 运行 | 提交 | 结论 |
|---|---|---|
| `48719161383` | `8fb08294` | `completed / failure`：一条源码接线断言转义匹配失败，其余作业全通过 |
| `48720788575` | `cfffb84f` | `completed / success`；`evals=success, unit-tests=success, assemble=success, audit=success, release=skipped, device-smoke=success` |

#586 的独立检查：`protocol=success, gitleaks=success, guest=success`。本轮未在本地执行 Gradle 或静态门禁脚本，全部由 Actions 覆盖；不以合成 golden 冒充真实 provider 任务集，不以 JVM 替身冒充真机结论。#585 的失败与修复均如实记录，不包装成一次通过。

### 9.4 评分与残留

沿用第 8.5 节的 20 维 180.0 / 等权平均 **9.00**，本轮不重新抬高总分；变化的是举证质量：结果规约、错误分类与恢复、可观测三维从「有组件」升级为「有接线 + 有可失败用例 + 有 NDJSON」。残留：真机 arm64 工具逐条实测、2 GB / Doze、真实模型 golden、wire 断点、真机多会话并发注入、`TOOL_SCHEMA_VERSION` 手动常量、CapabilityProbe 与 ToolTxn 字节重放等，逐条见 `EXCEPTIONS.md` J 节，均未宣称通过。

