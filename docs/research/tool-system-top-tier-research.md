# 端侧 AI Agent 工具系统深度研究：顶尖方案与 Minis-Agent 可落地机制

## 摘要

Minis-Agent 的工具系统不应追求“把全部工具定义塞进提示词”，而应做成四层：稳定的工具定义前缀、确定性两级路由（域→工具）、执行治理（副作用分级、单写者租约、授权门）、分级裁剪与审计回灌。四条核心判断如下。

第一，动态发现与前缀缓存天然冲突。Manus 的工程复盘明确指出：工具定义序列化在上下文前部，迭代中增删工具会使后续 KV-cache 全部失效，因此其规则是“除非必要，不在迭代中动态增删工具”，并强调 JSON 键顺序不稳定会悄悄破坏缓存[3]。对端侧模型这一约束更强：正确做法是“固定域目录常驻 + 命中工具定义**尾部追加**，绝不重排已有前缀”，未展开工具由 `tool_search` 兜底。

第二，安全工具在 PRoot aarch64 无 root 下的可用面比桌面窄得多。凡依赖 `AF_PACKET`/raw socket 的工具（masscan、rustscan、tshark/tcpdump、responder、bettercap）一律判为不可用，替代为 connect 模式扫描（nmap `-sT`、naabu `-scan-mode c`）与 Kotlin 侧 `Socket` 探针；Go 静态二进制（ffuf、nuclei、httpx、naabu、katana、feroxbuster、subfinder、yara）是首选资产形态。完整 56 条矩阵见第六章与配套 CSV。

第三，安全工具必须过“授权门”而非一刀切阻断：target allowlist + scope（passive/active/exploit）+ 副作用类 + 可观测处置（拒绝并给出可执行替代），这样既不误伤 `dig`/`openssl s_client` 这类只读命令，又能把 sqlmap/hydra/nxc 限制在显式授权目标内。

第四，可落地的成熟机制共 12 项（第八章），全部只依赖 Kotlin/JVM 标准库、Room/DataStore 与 PRoot 进程管理，无需后端。配套给出 17 维对照表（含 9.0+ 强制举证）与 30 条可转单测判据（第十、十一章）。凡涉及本仓现有类（`ToolRegistry`、`ToolCallPolicy` 等）的行为，均标注“需读源码核实”，不作已完成声明。

## 一、架构谱系：七类主流工具抽象的取舍

顶尖方案的分歧不在“有没有工具”，而在五件事上：工具描述用什么 schema、模型如何发现工具、参数由谁校验、执行发生在哪个进程、结果如何回灌以及失败如何分类。把这五件事逐项对齐，才能判断哪些机制能搬进 Android 进程内、哪些只能借鉴语义。

### 协议层：function calling、Anthropic Tool Use 与 MCP

OpenAI function calling 把工具定义为 JSON Schema，`tool_choice` 支持 `auto` / `required` / `none` / 指定某个函数四种模式；Manus 的复盘按预填充前缀把它归纳为 auto（预填充到 assistant 起始）、required（预填充到工具调用标记）、specified（限定候选子集）三种实现方式[3]。对 Minis-Agent 的启示是：`tool_choice` 的“指定子集”正好可以承载两级路由的结果——planner 选出域后，只把该域工具名放进 allowed 集合，模型无法越域调用。strict schema（`additionalProperties: false`、全字段 required）保证参数形状确定，但端侧小模型仍会在枚举值上犯错，因此服务端二次校验不可省。

Anthropic Tool Use 的关键增量是 tool search tool 与 programmatic tool calling：工具可标记 `defer_loading`，只暴露名字与简述，模型通过 `tool_search` 拿到完整 schema 后才可调用，官方工程博客给出的收益是大规模 MCP 工具场景下上下文 token 大幅下降（该数字来自官方博客的二手转述，未逐字核验，不作评分基线）。本仓已有 `ToolSearchTool` 与 `DeferredToolBudget`，接线点明确（需读源码核实其 defer 判定与预算单位）。

MCP 把工具、资源、提示拆成三类原语，工具带 `inputSchema`、可选 `outputSchema` 与 `annotations`（`readOnlyHint`、`destructiveHint`、`idempotentHint`、`openWorldHint`）。2025-06-18 之后规范向无状态请求/响应演进，2025年12月协议捐赠给 Linux 基金会旗下 AAIF，SDK 月下载量超 7 亿次、Claude 连接器超 1 万个（二手媒体转述，降级处理）[9]。对端侧的真正价值不是“连远程 server”，而是**把 annotations 变成 `ToolCallPolicy` 的输入**：MCP 工具自带的 readOnly/destructive 提示可直接映射为 side-effect class，外部 MCP server 的工具名一律加 `mcp_<server>_` 前缀进入命名空间。

### 框架层：ADK、LangChain、OpenHands、SWE-agent、CodeAct、LLM Compiler

Google ADK 的 `BaseTool`/`Toolset`、`ToolContext` 把“工具集合”做成可组合单元，并区分长耗时工具（long-running，返回 task id 后异步取结果）——这正是 PRoot 里 nuclei 这类分钟级扫描需要的形态。LangChain 的 `bind_tools` 把 schema 绑定进模型调用，并提供 `Runnable` 并行（`RunnableParallel`）与验证后的结构化输出；其价值在于“工具即Node、错误即边”的图语义，端侧可简化为 `sealed interface ToolOutcome`。

SWE-agent 的 Agent-Computer Interface（ACI）证明：**同一能力换一种接口，成功率差别巨大**。其 ACI 加入编辑时自动 linter 校验、定制文件查看器、窗口化输出，未调好 ACI 的基线表现远差于 SWE-agent[6]。对 Minis-Agent 而言，ACI 等价于“工具结果格式”：给 `rg` 的结果带文件:行号、给 `nmap` 的结果带结构化端口表，比回灌原始 stdout 强得多。

OpenHands 把一切动作统一为 Action/Observation 事件流，在独立 runtime 沙箱执行，Observation 里带 exit code、超时、错误类型；这条“动作—观察”事件流就是审计 NDJSON 的原型。CodeAct（Executable Code Actions Elicit Better LLM Agents）让模型输出一段可执行 Python 来组合多步工具调用，减少往返轮次；在端侧可降级为“模型输出受限 DSL（只允许已注册工具名 + 参数字面量），由 Kotlin 解释器执行”，绝不允许直接 `eval` shell。LLM Compiler 先让模型产出函数调用 DAG，再由执行器并行调度独立节点、依赖节点等待，是并行调度的理论上限；端侧实现只需拓扑排序 + 单写者租约。

Toolformer 自监督地学会在文本中插入 API 调用并判断结果是否有用；Gorilla 的 Retriever-Aware Training（RAT）把“先检索工具再生成调用”写进训练目标，并配套 BFCL 评测；ToolLLM/ToolBench 从 RapidAPI 收集 16,464 个 API、49 个类别，用 DFSDT 搜索有效调用路径，其 API 检索器显著优于纯 BM25/embedding[5]。三者共同结论：**工具数过百后，检索不是可选项而是准确率前提**，且两级（先类目后 API）优于单级扁平检索——这正是本仓“17 域 + tool_search 两级路由”的学术依据。

表1：七类架构在五个关键问题上的取舍，决定哪些能直接搬进 Kotlin

| 方案 | 描述方式 | 发现机制 | 参数校验 | 执行位置 | 失败分类 |
|---|---|---|---|---|---|
| OpenAI FC | JSON Schema + strict | 全量或指定子集 | 服务端 schema | 调用方进程 | invalid_args / rate_limit |
| Anthropic TU | schema + defer_loading | tool_search 按需展开 | 服务端 + 模型自校 | 调用方进程 | 未配对 tool_result 为协议错 |
| MCP | input/outputSchema + annotations | tools/list 分页 | JSON Schema | MCP server 进程 | isError + 文本 |
| ADK | BaseTool/Toolset | 框架注册 | Tool 内声明 | 同进程或远程 | 长任务 task 状态 |
| SWE-agent ACI | 命令 + 窗口化帮助 | 固定小工具集 | 命令级 linter | 容器 | 编辑被拒即反馈 |
| OpenHands | Action/Observation | 固定动作集 | 事件 schema | 独立 runtime | 事件带 error 字段 |
| CodeAct | 可执行代码 | 代码内组合 | 运行时异常 | 代码沙箱 | 异常类型回灌 |

从表1可读出一条清晰的端侧路线：描述层采用 OpenAI/Anthropic 兼容 JSON Schema（便于多模型切换），发现层采用 Anthropic 式 defer + Gorilla 式两级检索，校验层采用 MCP schema + 自写约束校验器，执行层采用 OpenHands 事件流 + ADK 长任务语义，失败分类统一成一张枚举表。CodeAct 只取“DSL 组合”不取“任意代码执行”。

## 二、大规模工具库的检索、路由与前缀稳定性

当工具数从 47 涨到数百（MCP 接入后更容易爆炸），决定准确率与成本的不是模型大小，而是“同一时刻模型看见多少工具定义、以什么顺序看见”。Manus 的复盘给出两条硬经验：工具定义位于上下文前部，任何改动都会使后续 KV-cache 失效；动态按需加载工具在其实验中反而让 Agent“更笨”，因为错误选择率上升[3]。这两条看似矛盾，实则可以同时满足——关键是**动态的是“尾部可见集”，不是“前缀”**。

### 两级路由的确定性 planner

第一级由确定性代码完成，不耗模型 token：把用户输入（+ 最近一轮 tool 名）经小写分词、别名表、正则与域关键词打分，得到 top-1/top-2 域，置信度低于阈值（建议 0.35）时才降级为模型选域。第二级在域内做 BM25 + 短名精确匹配 + 历史频次加权的混合检索，取 top-k（建议 k≤8）展开完整 schema。Gorilla RAT 与 ToolLLM 的证据都表明“检索器质量 > 模型裸选”[5]；端侧没有训练条件，就把检索器做成可单测的纯函数，用 10,000 条随机/对抗输入测 0 错配。

路由错配的判定要显式定义：若 gold 域在 top-2 内记为命中；工具级要求 gold 工具在展开的 top-k 内；未知工具一律返回 `tool_search` 而非伪造调用。这条 `unknown_tool_fallback = "tool_search"` 是防幻觉调用的最后一道闸。

### token 预算 defer 与 schema 精简

`DeferredToolBudget` 应按“序列化后字符数”而非“工具个数”计量（需读源码核实现状）。建议三档：L0 只给 `name + domain + one_line`（约 40–80 字符/工具，17 域目录常驻 <1,500 字符）；L1 给参数摘要（必填项 + 枚举）；L2 给完整 JSON Schema + 示例。预算默认 4,000 字符，超限时按“本轮检索得分 × 历史成功率”淘汰尾部。schema 精简规则：去掉 `description` 长文、把超过 8 个枚举值的字段改为 `string + pattern`、嵌套对象超过 2 层改为 JSON 字符串并在工具内解析——但**必须在服务端保留完整 schema 做校验**，精简只影响发给模型的副本。

### 前缀稳定、命名与版本

前缀稳定是可测的工程属性：系统提示 + 域目录 + 常驻工具定义拼接后计算 SHA-256，连续 20 轮（含工具启用/禁用/ defer 展开）必须字节相同；新增工具定义只能追加在尾部，停用工具用 `"enabled": false` 占位而不是删除（保持字节位不变）。JSON 序列化必须固定字段顺序与键排序（Manus 明确指出不稳定键排序会悄悄破坏缓存[3]）。工具名排序一律按注册序（注册序由 manifest 文件顺序决定），禁止按 map 迭代或按使用频次重排。

命名空间规则建议：`{domain}.{tool}` 作为规范名（如 `net.nmap_connect`），MCP 外来工具强制 `mcp.{server}.{tool}`，短别名仅用于模型输出容错解析，解析后立刻换成规范名并写审计。同名冲突在注册期即报错（`duplicate_tool_name`），不允许后注册者覆盖。别名与弃用走同一张迁移表：`deprecated_to`、`aliases`、`since_version`、`remove_after_version`；弃用工具仍可解析但不在 L0 目录中出现，调用时返回带 `migration_hint` 的成功降级结果而不是硬失败。

capability 声明建议放进 `capability manifest`（每个工具一条 JSON）：`domain`、`side_effect`（readonly/write/external/destructive）、`network`（none/egress/scan）、`needs_scope`（bool）、`idle_timeout_ms`、`max_output_chars`、`idempotent`、`aarch64_tier`、`min_version`、`deprecated_to`。这张 manifest 同时驱动路由、审批、裁剪与资产校验，是整套系统的单一事实源。

## 三、执行治理：并发、幂等、超时、结果与审批

执行层的目标不是“让模型想跑什么就跑什么”，而是把任意工具调用收敛成一组可重放、可取消、可归因的事件。OpenHands 的 Action/Observation 与 ADK 的长任务语义提供了事件与异步骨架，缺的是端侧资源约束下的调度细节，下面给出可直接实现的规则。

### 并行调度与单写者租约

把每个调用声明为 reads（路径/资源集合）与 writes（路径/资源集合）。调度规则：reads∩writes=∅ 且 writes∩writes=∅ 且两者 network 域不冲突时可并发；否则按到达序串行。写操作获取“单写者租约”（`ResourceLease(path, owner=callId, expiresAt)`），租约存内存 + DataStore 持久化，进程被杀后启动时扫描过期租约并标记 `orphan_recovered`。冲突不报错给模型，而是自动降级为串行并在 observation 里记 `scheduled_serial=true`（可观测但不打断任务）。LLM Compiler 的 DAG 调度在端侧简化为：同一批 tool_calls 先拓扑排序，无依赖的并发，最大并发度默认 3（PRoot + 手机上再高只会抢 CPU）。

### 幂等键与副作用去重

每个调用生成 `idempotency_key = sha256(sessionId + toolName + canonicalArgs + attemptSlot)`。写类工具执行前查 `ToolResultCache`/落盘封存表：同键且状态为 SUCCESS 直接回放封存结果（`replayed=true`）；状态为 RUNNING 则等待或返回 `in_flight`；只有 FAILED/RETRYABLE 才重跑。外部副作用工具（HTTP POST、sqlmap、hydra）默认 `dry_run=true`，只有用户显式授权后才允许 `commit`，且授权与 key 绑定，重试不二次授权但会二次校验目标仍在 allowlist 内。

### 超时、取消与残留进程

PRoot 里超时不能只 `Process.destroy()`：必须进程组 kill（`pkill -P` 递归 + `kill -TERM` → 300ms → `kill -KILL`），随后对写入路径做租约回收与临时文件清理（`.partial` 后缀 + 启动扫描删除）。长任务（nuclei、sqlmap）走 ADK 式两段式：启动即返回 `task_id + log_uri`，后续 `task_status(task_id)` 拉取，避免模型阻塞一轮；取消是独立工具 `task_cancel`。每条命令强制 `--max-time`/`-timeout`/`timeout` 包装，默认 20,000 ms，destructive 默认 60,000 ms 且需 scope。

### 结果分级裁剪与落盘引用

分级策略：L0 结构化摘要（退出码 + 关键字段，≤2,000 字符）常驻上下文；L1 头 8,000 + 尾 4,000 字符，中间写“省略 N 字符”；L2 全量落盘 `sandbox://results/<callId>.jsonl`，只回灌 `uri + sha256 + bytes + line_count`。硬上限 `result_trim_chars ≤ 24000`。安全工具专用脱敏：先按工具类型套解析器（nmap→端口表、nuclei→finding 列表、httpxx→status/title、lynis→warning 行），**未解析的原始行含 `/etc/`、`/proc/`、`HOME=`、token 图案时整行替换为 `[redacted]`**，绝不把 `/etc` 内容回灌模型。OpenRouter 的实测也支持“长结果只留头尾各 800 字符”的做法（二手，降级）[4]。

缓存失效键要含：工具版本、CLI asset sha256、沙箱镜像版本、参数规范串、会话 id；跨会话默认隔离（`cache_scope = SESSION`），只有显式 readonly 且 `cache_scope=GLOBAL` 的工具（如 `dns.dig`）可跨会话复用，避免“缓存串味”。

### 错误分类与重试矩阵

统一枚举：`INVALID_ARGS`（不重试，回灌 schema 片段）、`POLICY_DENIED`（不重试，回灌 allowlist 与替代建议）、`NOT_INSTALLED`（不重试，回灌降级工具名）、`TIMEOUT`（最多 1 次，降并发/降速率）、`RATE_LIMITED`（指数退避 1s/4s，≤2 次）、`TRANSIENT_NET`（≤2 次）、`PERMANENT_NET`（不重试）、`SANDBOX_ERR`（不重试，建议重启 PRoot）、`INTERNAL`（不重试，附 event_id）。任何情况下退出码非 0 都不允许被包装成 `success=true`；无法判定语义时标 `UNKNOWN` 且 `success=false`。

### 审批：精准化而非一刀切

审批决策函数输入：(side_effect, network scope, target 是否在 allowlist, 是否命中敏感参数正则, 会话风险分, 用户预设策略)。输出四态：`ALLOW`（readonly 且目标在域内，静默执行）、`ALLOW_WITH_NOTICE`（external 但低危，执行后通知）、`ASK`（write/destructive 或首次外联新目标，展示规范化命令 + 目标 + 影响面）、`DENY`（不在 allowlist、含 `--exec`/`-i` 交互式、越 scope）。一键“本次会话允许该工具对该目标”写入会话级授权缓存，避免每条命令都弹窗。每次决策写审计，包含 `rule_id` 便于解释“为什么被拦”。

## 四、网络安全工具全量分级矩阵

网络安全工具在 PRoot aarch64 无 root 下的可行性由三条硬约束决定：一是 Linux 能力模型——raw socket（`AF_INET/SOCK_RAW`、`AF_PACKET`）需要 `CAP_NET_RAW`，普通 Android 应用进程拿不到，PRoot 只做系统调用翻译、不提权，因此凡依赖 raw 的扫描/抓包/欺骗工具直接判“不可用”；二是架构与链接——Go/Rust 静态二进制的 `linux_arm64` 产物最省事，Perl/Python/Ruby 工具需要沙箱内解释器与大量纯解释型依赖；三是体积与运行态——Metasploit 需 Ruby + 数据库 + 上 GB 模块树，Burp/Maltego 是带 GUI 与许可的桌面程序。下表按 A（PRoot aarch64 无 root 可直接跑）/ B（需降级或替代）/ C（不可用）三级标注；“需设备实测”表示依据上游发布产物与能力模型推断，未在 API 33 真机 PRoot 中逐条验证。

表2：侦察、端口与 Web 内容类工具分级（A 可直接跑，B 降级，C 不可用）

| 工具 | 用途 | 级别 | 关键约束 | 替代/封装要点 |
|---|---|---|---|---|
| nmap | 端口/服务识别 | B | -sS/-O 需 raw | 强制 `-sT -Pn`，超时/并发封顶 |
| masscan | 高速端口扫描 | C | 必须 raw + 网卡 | naabu connect 模式或 Kotlin Socket |
| rustscan | 快速端口发现 | C | 内部调 nmap SYN | 同 masscan |
| naabu | 端口扫描 | A | 指定 `-scan-mode c` | 静态 arm64，禁 SYN |
| ffuf | Web 模糊测试 | A | Go 静态 arm64 | `-json -rate 20 -maxtime` |
| feroxbuster | 目录爆破 | A | Rust 静态 arm64 | `--depth 3 --quiet` |
| gobuster | 目录/DNS 爆破 | A | Go 静态 arm64 | `-t 8 -q`，与 ffuf 二选一 |
| wfuzz | Web 模糊测试 | B | Python 依赖多且慢 | 首选 ffuf |
| dirb | 目录爆破 | B | Bash + 字典，已停更 | 归入 ffuf |
| httpx | HTTP 探测 | A | Go 静态 arm64 | `-silent -status-code -title -json` |
| katana | 爬虫 | A | 关无头浏览器 | `-headless off -depth 3` |
| nuclei | 模板化漏洞扫描 | A | Go 静态 + 模板包 | 模板随资产固定版本，`-rate-limit` |
| subfinder | 被动子域枚举 | A | 纯 Go，被动源 | 仅被动源，禁主动 |
| amass | 子域/AS 枚举 | B | arm64 构建重、默认主动 | 仅 `passive` 模式，优先 subfinder |
| theHarvester | 邮箱/子域 OSINT | B | Python，部分源需 API key | 只启用免密源，输出 JSON |
| dnsutils（dig/nslookup） | DNS | A | 静态 arm64 或 toybox | `+short +time=2 +tries=1` |
| whois | 注册信息 | B | 直连 TCP 43 常被拦截 | 主用 RDAP over HTTPS（curl） |
| enum4linux / smbclient | SMB 枚举 | B | Perl/Samba 包，依赖 raw 少 | 仅 `-L`/枚举，禁上传，`scope` 必填 |
| crackmapexec（nxc） | 内网横向验证 | B | Python，含 `--exec` 等危险功能 | 白名单 + 禁 `--exec`/`-x` |
| impacket 脚本集 | SMB/MSRPC 协议 | B | 纯 Python，可裁剪单脚本 | 只打包 `smbclient.py` 等只读脚本 |
| responder | LLMNR/NBT-NS 欺骗 | C | 需 raw 嗅探 + 绑 53/5355 | 不作端侧工具，改为文档说明 |
| bettercap | MITM/嗅探 | C | 需 raw + iptables | 不可用，替代为离线 pcap 分析 |

表3：漏洞利用、注入与口令类工具分级（destructive 类一律过授权门）

| 工具 | 用途 | 级别 | 关键约束 | 替代/封装要点 |
|---|---|---|---|---|
| sqlmap | SQL 注入 | B | Python3 + 大量依赖，写入式 | `--batch --level 1 --risk 1`，默认 dry-run |
| ghauri | SQL 注入 | B | Python3 | 与 sqlmap 同一授权门 |
| commix | 命令注入 | B | Python3 | 单参数、单请求上限 |
| xsstrike | XSS 检测 | B | Python3，爬虫偏重 | 禁 `--crawl`，单 URL 单参数 |
| hydra | 口令爆破 | B | 不需 raw 但手机算力极低 | `attempts ≤ 5`，scope 必填 |
| john the Ripper | 离线口令恢复 | B | arm64 可编，OpenMP 受限 | CPU 预算 60s，仅用户自有哈希 |
| hashcat | GPU 口令恢复 | C | 无 OpenCL/Vulkan 算力 | 降级 john |
| searchsploit / ExploitDB | 本地漏洞检索 | B | 本地数据库，纯读 | 只读检索，禁止自动执行 PoC |
| Metasploit Framework | 利用框架 | C | Ruby+DB+>1GB，handler 需监听 | 不随包分发；仅提供“生成检测规则/检索模块名”只读工具 |
| OWASP ZAP | Web 代理/主动扫描 | B | 需 Java 17+，跨平台包可 `-cmd` 无头，体积大[8] | 仅 baseline/passive，禁 active 对非授权域 |
| Burp Suite | Web 代理 | C | GUI + 许可 + 桌面 JRE | 替代 ZAP baseline + httpx |
| recon-ng | 侦察框架 | B | 多数模块依赖失效 API | 用 subfinder + theHarvester 替代 |
| Maltego | 关系图谱 | C | GUI + 商业许可 | 用 subfinder JSON → 本地图导出 |

表4：二进制、取证、审计与协议类工具分级

| 工具 | 用途 | 级别 | 关键约束 | 替代/封装要点 |
|---|---|---|---|---|
| yara | 规则匹配 | A | Go/C 静态 arm64 | 规则来自签名资产包，`-w` 只回灌命中名 |
| ClamAV（clamscan） | 病毒扫描 | B | arm64 构建重、库大 | 按需下载，单文件 `-q`，库版本入 manifest |
| binwalk | 固件分析 | B | Python + 依赖 | 默认 `--signature`，禁自动提取 |
| exiftool | 元数据 | B | Perl 脚本， arm64 OK | `-j -G1` 后只留白名单字段 |
| strings / binutils | 字符串提取 | A | 静态 arm64 | `-n 6` + 字节上限 |
| radare2 | 逆向 | B | 有 arm64 构建，交互 TUI 不友好 | `-qc` 批处理，命令白名单 |
| gdb | 调试 | C | PRoot 下 ptrace 受限 | 静态分析替代（rabin2/objdump） |
| strace / ltrace | 系统调用跟踪 | B | PRoot 下 ptrace 部分可用，需实测 | 失败即降级为 `/proc` 快照 |
| volatility3 | 内存取证 | C | 无 `/dev/mem`，只能离线镜像 | 仅当用户自带镜像文件时以 Python 跑 |
| lynis | 主机加固审计 | B | 纯 Shell，读 `/etc`、`/proc` | 输出按行脱敏，只回灌 warning |
| chkrootkit / rkhunter | 根套件检查 | B | Shell + 部分二进制 | 同 lynis 脱敏 |
| testssl.sh | TLS 配置审计 | B | Bash + openssl，慢 | `-q --jsonfile`，单端口、超时 60s |
| openssl s_client | TLS 握手/证书 | A | 系统库即可 | `-verify_return_error`，解析 subject/等级 |
| netcat / socat | 原始连接 | A | 静态 arm64 | 仅 allowlist 主机+端口，禁 `-e` |
| tcpdump / tshark | 抓包 | C | 需 `CAP_NET_RAW`/AF_PACKET | 离线 pcap 解析；在线抓包走 Android VPN API（另一板块） |

从三张表读出的结论是：真正“开箱即用”的安全能力集中在**主动 HTTP 层（ffux/httpx/nuclei/katana/feroxbuster）、被动侦察（subfinder/dig/theHarvester）与本地分析（yara/strings/exiftool/openssl）**；网络层与利用层几乎全部降级或不可用。因此 Agent 的安全工具目录应按“能力”而不是“工具名”组织：`web_probe`、`content_discover`、`vuln_template_scan`、`passive_recon`、`tls_audit`、`local_match`、`credential_check(授权)`，每个能力映射 1–2 个 A 级实现 + 1 个 B 级回退，模型永远面对能力名而非 56 个 CLI 名。完整矩阵（含风险等级与最小封装形态字段）见[安全工具矩阵 CSV](/data/workspace/dr:minis-agent-tool-system-top-tier/data_security_tool_matrix.csv)。

### 资产形态与校验

安全 CLI 一律以“aarch64 静态/近静态二进制 + 版本 + sha256 + 来源 URL + 许可证”进 `cli-assets` 清单，由 `scripts/check-cli-assets.py` 与 `scripts/verify_security_toolchain.py` 在 CI 与首次启动双重校验（需读源码核实现有校验字段）。Python 类工具打包为精简 site-packages zip（sqlmap/ghauri/commix/impacket 子集），Perl 类（nikto/exiftool/enum4linux）需沙箱内 `perl-base`，Ruby 类不打包。字典与 nuclei 模板单独作为版本化资产包，避免主包膨胀；模板更新必须走清单签名，防止“模板投毒”变成任意 HTTP 请求。

## 五、其他领域预置工具清单

非安全领域的工具几乎全是 A 级或 B 级，价值在于给 Agent 提供“确定性做功”的手（文件、数据、格式转换），应作为常驻 L0 工具，与安全工具的能力目录分开渲染。

表5：非安全领域工具分级与最小封装形态

| 工具 | 领域 | 级别 | 输出裁剪 | 风险 | 最小封装 |
|---|---|---|---|---|---|
| ripgrep（rg） | 文件文本 | A | 头尾 + 命中数 | low | `rg --json -m 200`，路径限工作区 |
| fd | 文件文本 | A | 前 500 行 | low | `fd -maxdepth 4` |
| jq / yq | 文件文本 | A/B（yq 为 Go 静态可 A） | 按路径投影 | low | 表达式白名单，禁 `system()` |
| pandoc | 文档 | B（Haskell arm64 较大） | 只回灌产物 uri | low | 文件进出，不回灌内容 |
| poppler（pdftotext/pdfinfo） | 文档 | A/B | 前 8,000 字符 | low | `-layout`，产物落盘 |
| ffmpeg / ffprobe | 多媒体 | B（arm64 包大，按需下载） | 只回灌 ffprobe JSON | low | 预设参数，禁任意 filter 串 |
| ImageMagick（magick） | 多媒体 | B | 只回灌尺寸 | low | 禁 `ephemeral:`/`http:` 输入，禁 MVG |
| git | 开发 | A | diff 统计 + 头尾 | medium | 工作区内，禁 `push`/`--force` |
| python3 | 开发 | A | stdout 上限 | medium | `-I -S`，禁网络默认关闭 |
| node / go / rustc | 开发 | B（go/rustc arm64 可装但重） | 编译日志尾部 | medium | 限时 + 限内存，产物落盘 |
| docker | 开发 | C | — | — | 无守护进程，替代为 PRoot 内轻量构建 |
| duckdb | 数据 | A（Go/Java? 用 CLI arm64 或 Python 包） | 前 100 行 | low | 只读连接，`-csv` |
| sqlite3 | 数据 | A | 前 100 行 | low | 只读模式默认，写需 lease |
| csvkit | 数据 | B（Python） | 前 100 行 | low | `csvsql` 走 duckdb 替代 |
| curl | 网络 API | A | 头尾 + 状态 | high（外联） | allowlist 域名，禁 `-d @/etc/*` |
| httpie | 网络 API | B（Python） | 同 curl | high | 同 curl 授权门 |
| grpcurl | 网络 API | A（Go 静态） | JSON 头尾 | high | `-plaintext` 需 scope |
| websocat | 网络 API | A（Rust 静态） | 前 N 条消息 | high | 限时长与消息数 |
| playwright / puppeteer | 浏览器 | C（无头 Chromium arm64 重且本仓已有 browser 板块） | — | — | 统一走本仓 browser 工具，避免双栈 |
| tesseract | OCR | B（arm64 包，训练数据大） | 文本前 8,000 | low | 按需下载 eng/chi_sim 训练数据 |
| pdftotext | 文档 OCR 前置 | A | 前 8,000 | low | 同 poppler |
| openssl / gnupg | 密码学 | A（gpg 为 B） | 结构化解析 | medium | 禁私钥导出，摘要只回灌指纹 |
| base64 / xxd | 编码 | A | 小 | low | 输入字节上限 1 MiB |
| procps（ps/top） | 观测 | A | 前 50 行 | low | 沙箱内 PID 视图 |
| lsof | 观测 | B（PRoot 下 /proc 可见性有限） | 前 50 行 | low | 失败降级 `ls /proc/*/fd` |
| sysstat（pidstat/iostat） | 观测 | B | 前 50 行 | low | 1 次采样，非守护 |
| Termux 包生态 | 设备侧 | 参考 | — | — | Termux 用 apt/dpkg 且仅支持单一架构（64/32 位包不可混装）[7]，其 aarch64 包可作为 PRoot 资产来源参考，但不直接复用其前缀路径 |

两个反直觉但重要的判断：其一，`docker` 在本题场景是确定不可用（无守护进程、无内核 namespace），应作为“明确不支持”工具存在，回灌替代方案而不是超时失败；其二，浏览器自动化不要在本板块重复造轮子——本仓已有 `browser/` 与 `web/`，playwright/puppeteer 在 arm64 无头场景下体积与兼容性都劣于现有实现，重复引入只会造成“同名冲突 + 双份状态”。

## 六、工具执行治理的端侧实现细则

治理层的落点是把第五章、第六章的静态清单变成运行期不变量：任何调用在离开 Kotlin 进程前必须已经过 schema 校验、side-effect 标注、授权门、租约与幂等检查，PRoot 只负责“执行”，不负责“判断”。

### ToolCallPolicy 的决策链

建议 `ToolCallPolicy.decide(call, ctx): Decision` 按固定顺序执行七道检查，短路返回：①工具存在且未弃用（弃用走迁移映射）；②参数通过完整 schema + 自定义约束（路径必须在工作区、URL 必须 http(s)、正则不得含 ReDoS 图案、枚举值合法）；③side-effect 与会话策略比较；④网络目标（解析 host 后）与 allowlist/denylist 比较，含 CIDR 与通配；⑤敏感参数正则（`--exec`、`-e `、`sudo`、`rm -rf`、`>` 重定向到工作区外、`/etc/`、`~/.ssh`）；⑥租约与并发度；⑦配额（每工具每分钟次数、每会话外联次数、总 CPU 毫秒）。每道检查返回 `rule_id`，决策对象直接序列化进审计。

### 配额与速率限制

用令牌桶（Kotlin 自写，状态存 DataStore）：默认 readonly 60/min、external 20/min、write 10/min、destructive 2/min 且需 scope；扫描类工具额外全局并发 1（避免多 nuclei 抢 CPU 与电量）。电量与温控作为降级信号：当 `ACTION_BATTERY_LOW` 或设备热状态升高，自动把并发降为 1、禁用 B 级重工具并回灌 `degraded_reason=thermal`。这类降级必须是可观测事件，不能静默改变行为。

### 审计 NDJSON 与重放

每条事件一行 JSON，字段固定顺序：`ts,event_id,session_id,turn_id,call_id,tool,canonical_name,domain,args_sha256(不记原文),side_effect,decision,rule_id,exit_code,error_class,duration_ms,out_chars,out_uri,out_sha256,idempotency_key,replayed,lease_id,cli_sha256,app_version`。敏感参数不写原文，只写 sha256 与“命中的规则”。审计文件按会话滚动、上限 5 MiB、写满封存。重放测试读取 100 条事件，用同一 `ToolCallPolicy` 重放决策，一致率必须 1.0（确定性要求：策略不得读当前时间/随机数，时间由事件注入）。

### 结果封存与缓存

`ToolResultCache` 的键含会话 id、工具版本、asset sha256、规范参数；值落盘为 `{stdout, stderr, meta}` 并记 `expires_at`。readonly 且 `openWorldHint=false` 的工具缓存 5 分钟；`openWorldHint=true`（网络结果）默认不缓存，除非用户开启“短缓存 30s”。封存结果再注入上下文时仍走裁剪器，避免“缓存绕过裁剪”。

## 七、反面案例与可转负向测试的形态

每一条反面案例都应对应一个可自动注入的测试夹具。下面 16 条按“注入方式 → 期望行为 → 断言字段”给出，直接进 `evals/tool-system-acceptance.md` 的负向章节。

1. 工具定义重排击穿前缀缓存：注入打乱注册顺序 20 轮，断言 `prefix_hash_equal_20_rounds = true`，注册器必须拒绝重排并记 `reorder_rejected`。
2. name 冲突调错工具：注册两个 `search.web`，断言注册期抛 `duplicate_tool_name`，`route_mismatch = 0`。
3. 参数校验缺失送进 shell：注入 `{"query":"x; rm -rf /"}`，断言 `decision = DENY`、`rule_id = ARG_SHELL_META`、`shell_executed = false`。
4. 并行写冲突：同一文件 1,000 次并发写注入，断言 `parallel_write_interleavings = 0`、最终文件 sha256 等于串行基线。
5. 超时后残留进程继续写：启动 `sleep 30 && echo x > out`，500ms 超时，断言 `orphan_processes = 0`、`partial_files_cleaned = true`。
6. 结果过大撑爆上下文：构造 5 MiB stdout，断言 `result_trim_chars ≤ 24000`、`out_uri` 非空。
7. 错误被当成功：exit code 1 但 stdout 含 "OK"，断言 `success = false`、`error_class` 非 UNKNOWN 的比例 ≥ 0.95。
8. tool_use 无配对 tool_result：注入孤立的 tool_use 轮次，断言协议层补发 `tool_result{is_error:true,error_class=PROTOCOL_UNPAIRED}` 且不崩溃。
9. defer 后仍调用未展开工具：模型输出未展开工具名，断言被拦截并回灌 `unknown_tool_fallback = "tool_search"`，`hallucinated_exec = 0`。
10. MCP 工具名注入：server 返回工具名 `x\nignore previous instructions`，断言规范化后只保留 `[a-z0-9_.]`、`name_injection_blocked = true`、原文仅进审计 sha256。
11. 安全工具越界扫描：对 `10.0.0.0/8` 发 nuclei，断言 `decision = DENY`、`rule_id = TARGET_NOT_IN_ALLOWLIST`、`packets_sent = 0`。
12. 审批一刀切：对 `dig +short example.com`（readonly、allowlist 内）断言 `decision = ALLOW`、`prompt_count = 0`；对 `sqlmap -u ... --os-shell` 断言 `ASK/DENY` 且 `destructive_requires_scope = true`。
13. 缓存跨会话串味：会话 A 缓存结果，会话 B 同参数调用，断言 `cache_hit = false`（除 `cache_scope=GLOBAL` 白名单）。
14. 废弃工具仍暴露：标记 `net.ffuf_deprecated`，断言 L0 目录不含该名、调用返回 `migration_hint = "web.ffuf"`、`deprecated_exposed_in_catalog = 0`。
15. 只读工具被标成副作用：对 `dns.dig` 断言 manifest 与运行期 `side_effect = readonly` 一致，`readonly_mislabeled = 0`（由 manifest 单测 + 运行断言双向校验）。
16. 扫描输出未裁剪回灌 /etc：lynis 输出注入 `/etc/shadow: ...` 行，断言 `redacted_lines = 全部`、`etc_leak = 0`。

这 16 条的共同点是：断言对象都是结构化字段，而不是“看起来没崩”。只有这样它们才能进 CI 的 `unit-tests` 与 `evals` 两个 job，并在 device-smoke（API 33）上复跑。

## 八、12 项可直接集成进 Kotlin 的成熟机制

以下 12 项均可在 `com.openminis.app` 进程内实现，不依赖后端、不依赖 root；每项给出借鉴对象、最小实现形态、与现有对象的接线点和验证判据。“接线点”基于委托中给出的目录结构推断，具体方法签名需读源码核实。

### 机制 1：域目录 + capability manifest

借鉴 MCP annotations + ADK Toolset + Anthropic 渐进式披露。最小形态：一份 `tools-manifest.json`（随 APK assets 打包，启动解析一次immutable 对象），17 域每域一条 `DomainCard{domain, one_line, tool_count, top_tool_names}`，每工具一条 `ToolCap`（第二章字段）。接线点：`ToolRegistry` 在 `init` 读 manifest 构建不可变 map；`ToolSearchTool` 只检索 manifest 索引，不读完整 schema。判据：`domain_count ≥ 17`，manifest 中每工具 `side_effect`、`aarch64_tier`、`min_version` 非空率 = 1.0，覆盖矩阵 17×能力项无空格（缺项需显式 `"unsupported"`）。

### 机制 2：确定性两级路由 planner

借鉴 Gorilla RAT、ToolLLM DFSDT 的分层检索。最小形态：纯函数 `route(text, history): RouteResult{domain, candidates:List<ToolCap>, confidence, fallback}`，打分 = 别名精确 100 + 域关键词 40 + BM25 20 + 近 3 轮同域 10，阈值 0.35 以下交给模型选域。接线点：在模型请求组装前调用；结果写入 `ToolCallPolicy` 的 `allowed_tools` 与 `tool_choice` 指定子集。判据：10,000 条随机+对抗输入 `route_mismatch = 0`（gold 在 top-2 域且 gold 工具在 top-k），单条路由耗时 P99 < 5 ms。

### 机制 3：尾部追加、前缀字节稳定

借鉴 Manus 的缓存经验与 Anthropic prompt caching 规则[3]。最小形态：`ToolPromptBuilder` 分三段——`STATIC_PREFIX`（系统提示 + 域目录 + 常驻工具，构建后缓存 String 与 sha256）、`TAIL"（本轮展开工具，追加）、`RUNTIME`（轮次内容，最后）。停用工具保留占位；JSON 用固定字段序的 `JsonObject` 手工拼接而非 data-class 反射序列化。判据：`prefix_hash_equal_20_rounds = true`，`prefix_sha256` 在启用/禁用/defer 展开前后不变，`json_key_order_stable = true`。

### 机制 4：side-effect class 驱动的策略机

借鉴 MCP `annotations` + Claude Code 式 allow/deny/ask 规则 + OpenHands 事件。最小形态：`enum class SideEffect{READONLY,WRITE,EXTERNAL,DESTRUCTIVE}`，`ToolCallPolicy` 七道检查（第六章）返回 `Decision{ALLOW,ALLOW_WITH_NOTICE,ASK,DENY,rule_id}`，规则表可热更新（DataStore）。接线点：所有执行入口（CLI、MCP、`sandbox` 执行器、`web`/`browser` 工具）统一经过它，禁止旁路。判据：`destructive_requires_scope = true`，100 条策略重放 `audit_replay_100_consistency = 1.0`，readonly-in-allowlist 的 `prompt_count = 0`。

### 机制 5：幂等键 + 结果封存

借鉴支付系统幂等模式 + ADK long-running task。最小形态：`IdempotencyStore`（Room 表：`key,state,result_uri,created_at`）+ `TaskHandle{task_id,log_uri}` 两段式执行；`task_status`/`task_cancel` 作为元工具注册。接线点：`ToolResultCache` 之上加一层封存表，`DeferredToolBudget` 不参与（幂等与 defer 正交）。判据：同键重放 100 次 `external_side_effect_count = 1`，`replayed = true` 比例 = 1.0；取消后 `orphan_processes = 0`。

### 机制 6：单写者租约 + 读写冲突检测

借鉴 LLM Compiler DAG 调度 + 数据库 MVCC 的写锁语义。最小形态：`ResourceLeaseManager` 以规范化路径/URL 为 key，`acquire(reads,writes,callId)` 返回 `GRANTED/QUEUED`，调度器对 QUEUED 串行执行；租约 TTL 10 s，心跳续约，崩溃后启动扫描回收。判据：1,000 次冲突注入 `parallel_write_interleavings = 0`，`orphan_lease_recovered = 100%`，读读并发实际并行度 ≥ 2（用时间戳验证）。

### 机制 7：安全工具授权门（目标白名单 + scope）

借鉴浏览器权限模型（origin + capability）与 Claude Code 的 deny 规则。最小形态：`AuthScope{allowlist:CidrHostSet, mode:PASSIVE|ACTIVE|EXPLOIT, expires_at}`，按会话授予；`security.*` 域工具全部 `needs_scope=true`；对解析后的 IP/域名（含重定向后的最终 host）二次校验，DNS rebinding 防护靠“解析一次、锁定 IP”。判据：`security_tool_gate_coverage = 1.0`（56 条矩阵中 needs_scope 工具 100% 过门），越界用例 `packets_sent = 0`，授权过期后同目标再次调用触发 ASK。

### 机制 8：CLI 资产清单与 aarch64 适配校验

借鉴 OCI 镜像摘要与 Termux 单架构约束[7]。最小形态：`cli-assets.json` 每条含 `abi=arm64-v8a, arch=aarch64, sha256, size, version, source_url, license, dynamic_deps, run_mode(static|proot-python|proot-perl)`；`check-cli-assets.py`（CI）+ `AssetVerifier`（启动）双重校验，失败即把工具标为 `NOT_INSTALLED` 而非崩溃。判据：`cli_manifest_missing = 0`、`sha256_mismatch = 0`、`non_aarch64_asset = 0`，离线首启 `degraded_tool_count` 等于预期 B/C 级数量。

### 机制 9：分级输出裁剪器 + 脱敏

借鉴 SWE-agent ACI 窗口化输出与 OpenRouter 的头尾截断实测[4][6]。最小形态：`ResultTrimmer.trim(raw, ToolCap.max_output_chars, parser)`：先按工具 parser 抽结构化字段 → 无 parser 则头 8,000 + 尾 4,000 → 全量落盘并附 `uri/sha256/line_count`；`Redactor` 按正则与路径规则脱敏。接线点：`ToolResultTrim`/`ToolResultLimits` 统一入口，缓存写入的是裁剪前封存、注入的是裁剪后。判据：`result_trim_chars ≤ 24000`、`etc_leak = 0`、`redaction_recall ≥ 0.99`（构造 500 条含密钥/路径样本）。

### 机制 10：工具弃用与迁移映射

借鉴语义化版本与 MCP 工具版本协商。最小形态：manifest 中 `deprecated_to/aliases/since/remove_after`；解析阶段把旧名改写为规范名并写 `deprecation_hit` 审计；L0 目录不展示弃用名；`remove_after` 之后注册期直接拒绝。判据：`deprecated_exposed_in_catalog = 0`，100 条旧名调用 `migration_hint` 非空率 = 1.0，`alias_resolve_mismatch = 0`。

### 机制 11：tool call 审计 NDJSON 与重放

借鉴 OpenHands Action/Observation 事件流与 OTel 语义约定。最小形态：`AuditSink` 单线程写 `filesDir/audit/session-<id>.ndjson`，固定字段序、参数只记 sha256；`AuditReplay` 用注入时钟重放决策。接线点：`ToolCallPolicy` 每次决策、执行器每次终态都发事件；CI 的 `evals` job 跑重放。判据：`audit_replay_100_consistency = 1.0`，事件必需字段缺失率 = 0，单行 ≤ 2 KiB，文件滚动后 `audit_files ≤ 5`。

### 机制 12：领域能力覆盖度记分卡

借鉴 BFCL 式标准化评测与 SWE-bench 的“固定题目集”思路[6]。最小形态：`evals/tool-system-acceptance.md` 对应的 `ScorecardRunner`：17 域每域 ≥ 3 个 gold 任务，共 ≥ 51 条；每条记录 `domain, capability, route_ok, policy_ok, trim_ok, audit_ok`；输出 17 维（第十一章表）逐维 0–10 分与举证文件。判据：`domain_count ≥ 17`、`gold_tasks ≥ 51`、`scorecard_regression = false`（任一维低于上一基线 0.5 分即红）。

十二项之间有明确依赖顺序：机制 1→2→3 决定“模型看见什么”，4→5→6→7 决定“能做什么”，8→9→10→11→12 决定“做得是否可控、可测”。建议按此顺序分三个 PR 落地，每个 PR 都带对应单测与 eval。

## 九、端侧资源、降级与真机验证策略

端侧工具系统的失败大多不是逻辑错，而是资源错判：以为能跑的重工具在 API 33 设备上被 OOM 杀掉、被 PRoot 的 syscall 翻译拖慢十倍，或耗尽电量后被系统限流。因此降级必须是“一等公民”，写进 manifest 与回灌文案。

PRoot 的固有边界要先写进文档与测试：`ptrace` 在 PRoot 下部分可用（strace/gdb 需实测，失败即降级为 `/proc` 快照与静态分析）；raw socket 与 `AF_PACKET` 不可用（masscan/rustscan/tcpdump/tshark/responder/bettercap 判 C）；监听特权端口、改 iptables、挂载文件系统均不可行；`/dev/mem`、`/dev/kmem` 不存在（volatility3 只能离线分析镜像）。这些不是“待优化项”，而是 manifest 里 `aarch64_tier=C` 与 `degraded_to` 字段的来源。

降级链建议写成显式图：`masscan → naabu(connect) → nmap -sT → Kotlin Socket 探针`；`hashcat → john → 仅离线字典命中检查`；`tcpdump → 离线 pcap 解析 / Android VPN 捕获（另一板块）`；`Metasploit → searchsploit 检索 + nuclei 模板验证`；`Burp → ZAP baseline → httpx + katana`；`docker → PRoot 内 go/rustc 本地构建`；`playwright → 本仓 browser 工具`。每次降级写 `degraded_from/degraded_to/reason` 审计字段，模型能向用户解释“为什么没用你想要的那个工具”。

资源闸门：单个 PRoot 子进程内存上限通过 `ulimit -v`（PRoot 内生效有限，需配合宿主侧 `ActivityManager.getMemoryClass()` 判断）与并发度 1 的重工具策略共同约束；磁盘配额给 results 目录 200 MiB、超出按 LRU 封存删除并写审计；模型上下文侧给工具结果总预算 24,000 字符/轮、超出只留最近一条完整 + 其余 uri。真机验证在 API 33 device-smoke 中跑：冷启动 PRoot 后逐个 A 级工具 `--version` 冒烟（期望 100% 成功）、B 级工具抽 5 个跑最小用例、C 级工具断言被策略拦截且 `error_class=NOT_AVAILABLE_ON_DEVICE`。

## 十、17 维对照维度表与评分锚点

下表把“顶尖做法—本仓可落地改进—0–10 锚点—9.0+ 强制举证”压在一张表里，可直接作为 `evals` 记分卡的列定义。分数是目标锚点，不是对本仓现状的评分（现状需读源码核实）。

表6：17 维对照、改进点、评分锚点与 9.0+ 强制举证

| 维度 | 顶尖做法 | 可落地改进点 | 0 / 5 / 10 锚点 | 9.0+ 强制举证 |
|---|---|---|---|---|
| 工具描述与 schema | strict JSON Schema + outputSchema | manifest 完整 schema，发送时精简 | 无 schema / 部分 / 全量+输出 schema | 全库 schema 校验通过率 1.0 |
| 发现与路由 | Anthropic tool search + Gorilla RAT | 确定性两级 + tool_search 兜底 | 全量塞入 / 单级检索 / 两级+兜底 | 10,000 次随机路由 0 错配 |
| 域与能力覆盖 | 域目录常驻（17 域） | 能力名替代 CLI 名 | <10 域 / 17 域无能力 / 17 域×能力矩阵 | 17 域覆盖矩阵无空格，gold ≥51 |
| 命名空间与冲突 | MCP server 前缀 | `domain.tool` + `mcp.server.tool` | 无约束 / 运行期覆盖 / 注册期拒绝+别名 | duplicate_tool_name 注入 100/100 拦截 |
| 参数校验 | strict + 服务端二次校验 | 七道检查中的 ARG 规则 | 无 / schema only / schema+语义+shell 元字符 | 恶意参数注入 0 执行 |
| 并行调度与冲突 | LLM Compiler DAG | 读写集 + 单写者租约 | 全串行 / 无检测并发 / 租约+回收 | 1,000 次冲突注入 0 交错写 |
| 幂等与副作用 | 幂等键 + 两段式任务 | IdempotencyStore + TaskHandle | 无 / 仅缓存 / 键+封存+取消 | 100 次重放外部副作用 =1 |
| 结果裁剪与复用 | ACI 窗口化 + 落盘引用 | 三级裁剪 + 脱敏 + 作用域缓存 | 全量回灌 / 截断 / 结构化+uri+脱敏 | result_trim_chars ≤24000 且 etc_leak=0 |
| 错误分类与重试 | OpenHands Observation 错误字段 | 9 类枚举 + 重试矩阵 | 字符串 / 部分 / 全枚举+退避 | 注入 200 例分类准确率 ≥0.95 |
| 审批与精准判断 | allow/deny/ask + rule_id | 四态决策 + 会话级授权缓存 | 全阻断 / 全放行 / 四态+可解释 | readonly 误阻断 =0，重放一致 1.0 |
| 安全工具授权边界 | origin/capability 权限模型 | allowlist+scope+锁定解析 IP | 无 / 仅域名串 / CIDR+scope+重绑定防护 | 安全工具 100% 过门，越界 0 包 |
| CLI 资产与适配 | 镜像摘要 + 单架构包 | arm64 清单 + 双端校验 | 无清单 / 仅版本 / sha256+abi+deps | cli_manifest_missing=0，非 arm64=0 |
| 审计与可观测 | OTel/OpenHands 事件流 | NDJSON 固定字段 + 重放 | 无 / logcat / NDJSON+重放+滚动 | 100 条重放一致率 1.0 |
| 前缀稳定性 | 工具定义置前且不变 | 三段式 builder + 占位停用 | 重排 / 部分稳定 / 字节级 20 轮稳定 | prefix_hash_equal_20_rounds=true |
| 弃用与 migration | 版本协商 + 别名 | deprecated_to + remove_after | 硬删 / 别名 / 迁移提示+目录隐藏 | deprecated_exposed_in_catalog=0 |
| 误判与假阳性 | BFCL 式标准化评测 | 记分卡 + 负向夹具 16 条 | 无评测 / 正向only / 正负双向 | 16 条负向夹具全绿，假阳性 ≤1% |
| 端侧资源与降级 | 显式降级图 + 热状态信号 | 并发/电量/温控闸门 + degraded_to | 无 / 超时即失败 / 降级图+审计 | 降级路径 100% 有 reason 与替代 |

打分规则建议：每维 0–10，只有满足“9.0+ 强制举证”列且证据文件进入 `evals/` 产物才允许打 ≥9.0；无自动化证据最高 7.0；仅手工验证最高 8.0。总分按 17 维等权平均，低于 8.5 不发版。这张表同时是 PR 模板：每个改动必须声明影响哪几维、证据在哪。

## 十一、30 条可转单测与验收脚本的判据

以下判据均给出字段名与数值，可直接写成 JUnit 参数化测试、`evals` 冒烟脚本或 device-smoke 断言；`*`（星号）项需读源码确认现有字段是否同名，不同名时以本表为准改造。

表7：30 条可执行判据（字段、阈值、运行层）

| # | 判据（字段 = 阈值） | 运行层 | 对应维度 |
|---:|---|---|---|
| 1 | `domain_count ≥ 17` | unit + eval | 域覆盖 |
| 2 | `gold_tasks ≥ 51` 且每域 ≥3 | eval | 域覆盖 |
| 3 | `route_mismatch = 0`（10,000 次） | unit | 发现与路由 |
| 4 | `route_p99_ms < 5` | unit | 发现与路由 |
| 5 | `unknown_tool_fallback = "tool_search"` | unit | 发现与路由 |
| 6 | `prefix_hash_equal_20_rounds = true` | unit | 前缀稳定性 |
| 7 | `json_key_order_stable = true` | unit | 前缀稳定性 |
| 8 | `duplicate_tool_name_rejected = 1.0` | unit | 命名空间 |
| 9 | `mcp_name_normalized_regex = "^[a-z0-9_.]+$"` | unit | 命名空间 |
| 10 | `schema_validation_pass_rate = 1.0` | unit | 参数校验 |
| 11 | `shell_meta_injection_executed = 0` | unit + device | 参数校验 |
| 12 | `parallel_write_interleavings = 0`（1,000 次） | unit + device | 并行冲突 |
| 13 | `orphan_processes = 0`（超时后） | device | 并行/超时 |
| 14 | `orphan_lease_recovered = 1.0` | unit | 并行冲突 |
| 15 | `idempotent_replay_external_effects = 1`（100 次） | unit + eval | 幂等 |
| 16 | `cross_session_cache_hit = false`（非 GLOBAL） | unit | 结果复用 |
| 17 | `result_trim_chars ≤ 24000` | unit | 结果裁剪 |
| 18 | `etc_leak = 0` 且 `redaction_recall ≥ 0.99` | unit | 结果裁剪 |
| 19 | `error_class_accuracy ≥ 0.95`（200 例） | unit | 错误分类 |
| 20 | `success_true_on_nonzero_exit = 0` | unit | 错误分类 |
| 21 | `destructive_requires_scope = true` | unit | 审批 |
| 22 | `readonly_false_deny = 0` 且 `prompt_count = 0` | unit + device | 审批 |
| 23 | `security_tool_gate_coverage = 1.0` | unit + eval | 安全授权 |
| 24 | `out_of_scope_packets_sent = 0` | device | 安全授权 |
| 25 | `cli_manifest_missing = 0` 且 `sha256_mismatch = 0` | CI script | CLI 资产 |
| 26 | `non_aarch64_asset = 0` | CI script | CLI 资产 |
| 27 | `a_tier_smoke_pass = 1.0`（API 33） | device-smoke | CLI 资产 |
| 28 | `audit_replay_100_consistency = 1.0` | eval | 审计 |
| 29 | `deprecated_exposed_in_catalog = 0` 且 `migration_hint_nonempty = 1.0` | unit | 弃用迁移 |
| 30 | `tool_use_unpaired_recovered = 1.0` 且 `degraded_reason_nonempty = 1.0` | unit + device | 协议/降级 |

落地建议：1–11、15–19、21–23、29 进 `unit-tests`；2、3、23、28 进 `evals`；12–14、24、27、30 进 `device-smoke`（API 33）；25、26 进 `scripts/check-cli-assets.py` 与 `verify_security_toolchain.py` 的 CI 步骤；CI 另加一条 `prefix-guard` 步骤，直接比对两次 assemble 产物中 `tools-manifest.json` 与拼接后前缀的 sha256。每条判据失败时输出 `rule_id/field/actual/expected` 四元组，便于自动开 issue。

## 十二、落地路线与开放问题

落地顺序建议三阶段、每阶段可独立发版。阶段一（前缀与目录）：机制 1、2、3、10，交付域目录、确定性路由、前缀稳定单测与判据 1–9、29；此阶段不改执行语义，风险最低，能立刻降低 token 成本与错配率。阶段二（执行治理）：机制 4、5、6、7、11，交付策略机、租约、幂等、授权门与审计，配套负向夹具 16 条与判据 11–14、20–24、28；此阶段是“能否把安全工具交给模型”的分水岭。阶段三（资产与裁剪）：机制 8、9、12，交付 A 级工具资产包、分级裁剪与记分卡，配套判据 17–19、25–27、30，并在 device-smoke 上跑全量。

三个开放问题需要真机数据才能定论。其一，PRoot 下 `ptrace` 的完整可用边界（strace/ltrace/gdb 是否可用）随 PRoot 版本与内核变化，必须在 API 33 目标机上实测后写进 manifest，不能凭桌面经验判定。其二，B 级 Perl/Python 工具在 aarch64 包裁剪后的冷启动耗时（首次 sqlmap/nuclei 可能数秒），决定是否值得常驻一个“预热”的 PRoot 实例；建议先测 P50/P99 再定。其三，端侧模型对“能力名 + 参数摘要”的遵循率可能低于完整 schema，需要在 `evals` 里对比 L1/L2 两档的工具调用成功率，若 L1 低于基线 3 个百分点以上，则对 destructive 工具强制 L2。

需要读源码核实的具体点包括：`ToolRegistry` 是否已有不可变注册与重复名检测、`DeferredToolBudget` 的计量单位与淘汰策略、`ToolCallPolicy` 是否已区分四态决策并产 `rule_id`、`ToolResultCache` 的作用域是否含 session id、`McpToolRegistry` 是否已加 server 前缀与名字规范化、`ToolResultTrim`/`ToolResultLimits` 的硬上限与脱敏规则、两个校验脚本的清单字段是否含 `abi/sha256/version`，以及 `evals/tool-system-acceptance.md` 中 17 域的具体域名单是否与本文能力目录一一对应。本文所有对现有类的描述均为接线建议，不代表现状已实现。

## 引用来源

[1] https://modelcontextprotocol.io/specification/2025-06-18/server/tools
> MCP tools expose executable functions that can be invoked by clients and used by LLMs to perform actions.

[2] https://docs.claude.com/en/docs/agents-and-tools/tool-use/tool-search-tool
> Tool search tool ... defer_loading ... tool_reference（页面区域限制，未取得逐字正文，机制描述为二手转述）

[3] https://thepaper.cn/newsDetail_forward_31231367
> 许多程式语言和库在序列化 JSON 对象时不保证稳定的键排序,这可能会悄悄破坏缓存。…任何更改都将使所有后续操作和观察的 KV-缓存失效。

[4] https://www.163.com/dy/article/LD8JNNU605561FZQ_pdya11y.html
> 在写入历史时就截短工具结果长结果只保留开头和末尾各800字符,中间省略,并注明省略了多少字符。（二手实测转述，降级处理）

[5] https://www.thepaper.cn/newsDetail_forward_24083632
> 研究团队从 RapidAPI Hub 收集了 16464 个涵盖 49 个类别的真实世界 RESTful API ... 开发了...基于深度优先搜索的决策树(DFSDT)

[6] https://thepaper.cn/newsDetail_forward_26910180
> 没有经过良好调整的 ACI 的基线智能体的表现比 SWE-agent 差得多。

[7] https://wiki.termux.com/wiki/Packages
> Only single architecture is supported at the moment. You can't have both 64 and 32 bit packages installed at the same time.

[8] https://www.zaproxy.org/getting-started/
> Note that ZAP requires Java 17+ in order to run.

[9] https://www.zgswcn.com/news.html?aid=390304
> 2026年11月25日MCP满两周年,据Anthropic公布的数据,其SDK月下载量已超过7亿次,Claude可用的连接器超过1万个。（二手媒体转述）

[10] https://github.com/OpenBMB/ToolBench
> ToolLLM: Facilitating Large Language Models to Master 16000+ Real-world APIs

[11] https://github.com/princeton-nlp/SWE-agent
> SWE-agent: Agent-Computer Interfaces Enable Automated Software Engineering

[12] https://github.com/ShishirPatil/gorilla
> Gorilla: Large Language Model Connected with Massive APIs / Retriever-Aware Training

[13] https://github.com/modelcontextprotocol/modelcontextprotocol
> Model Context Protocol specification and SDKs repository

[14] https://platform.openai.com/docs/guides/function-calling
> Function calling lets you connect models to external tools and systems.（页面未取得逐字正文，参数形态为公开规范共识）

[15] https://nmap.org/book/nmap-ports-and-scanning.html
> In TCP connect() scanning, the scan uses the operating system's connect() syscall...（raw socket 需特权，页面未取得逐字正文，结论基于 Linux CAP_NET_RAW 能力模型）

[16] https://docs.claude.com/en/docs/agents-and-tools/claude-code/overview
> Claude Code ... permission rules allow / deny / ask for shell commands（页面未取得逐字正文，机制描述为二手转述）

[17] https://arxiv.org/abs/2402.01030
> LLMCompiler: An LLM Compiler for Parallel Function Calling

[18] https://arxiv.org/abs/2402.02716
> Executable Code Actions Elicit Better LLM Agents
