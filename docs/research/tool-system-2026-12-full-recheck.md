# 工具系统全量重走调研（2026-12-11）

本文件是板块 3「全量重走」第 1 步产出，结论不沿用 `DELIVERY.md` 板块 3 旧简报、`evals/tool-system-acceptance.md` 第 1–9 节的自评分，也不沿用 `docs/research/tool-system-*` 既有调研的打分。旧文件只作对照。完整 10 章 / 28 条分级引用报告与 60 项网安工具核查 CSV 另存于本次开发工作区（《工具系统全量重走深度调研.md》）。事实与工程判断分开写，未核实项明确标注。

## 1. 调研范围与方法

一手资料：Anthropic prompt caching 与 troubleshooting 文档、OpenAI Responses API / Codex CLI 文档、SWE-agent history processor 官方文档、AgentScope Offloader 文档、Manus 原文、PRoot 官方文档、OWASP MCP cheat sheet、CVE-2025-54136 / CVE-2025-6514 归档、Kali / Debian arm64 包索引、ProjectDiscovery / Anchore / Aqua / Google OSV 的官方 release 资产。二手与社区资料：Claude Code 内部压缩实现拆解、177-step Langfuse 账本、Playwright 在 Android 上的崩溃实测、PRoot raw socket 实测报告、MCPTox 基准。另对 Android 13 无 root、SELinux、LMK / Doze、PRoot 双进程生命周期与 aarch64 二进制供给做了针对性核查。证据按 A（官方/已合并 PR）、B（厂商源码拆解或自评测）、C（社区实测/论文自报）分级；「有 arm64 包」与「本机实测可跑」严格区分，本报告**没有任何一项**宣称本机实测。

## 2. 顶尖工具系统的硬约束

| 控制面 | 已核实事实 | 对端侧的含义 |
|---|---|---|
| 前缀顺序 | Anthropic 缓存按 `tools → system → messages` 分层；改工具定义失效整条缓存，改 `tool_choice` 只失效 messages 层；Claude Code 开启 tool search 时把会话首请求的工具列表冻结整场不变 [1][2] | 全量冻结 + name 排序 + Mask Don't Remove；动态增删 tools 数组是反模式；工具 RAG 只能以 `tool_reference` 追加在前缀之后 |
| 内置工具 | Claude Code 的 Bash/Read/Write/Edit/Glob/Grep/WebFetch/WebSearch/TodoWrite/Agent 与 hooks/skills；Codex 的 shell/apply_patch 与 Responses API 的 web_search/file_search/code_interpreter/computer_use；Gemini CLI extensions；OpenHands Action/Observation 事件流；SWE-agent ACI [1][3][4] | 区分「rootfs 内进程工具 / Kotlin 宿主内进程工具 / 远端执行工具」三类 executor，同一 schema、不同后端 |
| 配对 | Anthropic `tool_use ids were found without tool_result blocks immediately after`；tool_result 必须是紧随 user 消息的首个 content block [1] | 取消/断流要合成出站 tool_result，且不得回写已提交历史 |
| 投毒 | MCP tool poisoning / rug pull / shadowing 在工具被调用前即生效；CVE-2025-54136（Cursor，CVSS 8.8）、CVE-2025-6514（mcp-remote，CVSS 9.6）已归档；MCPTox 45 个 server / 1,312 用例显示多数组合易感 [9] | `name+description+inputSchema` 哈希锁定、变更 fail closed、按 server 命名空间、读写分离、注解不免审批 |
| 结果 | 大输出撑爆上下文、超时不回灌导致重复调用、错误输出被当成功、并行写冲突 [10][11] | 8 KiB 卸载阈值 + 分页游标 + 退出码与产物双校验 + 单写者调度 |

## 3. 网络安全工具：端侧天花板

Android app 进程无 CAP_NET_RAW / CAP_NET_ADMIN、无 AF_PACKET、无内核模块、无 GPU/DRM 节点；PRoot 自身用 ptrace 拦截系统调用，gdb / frida-server / strace 与它抢 tracee。PRoot 可以伪造 uid 让程序「看起来是 root」，但不提供任何真实提权 [12][13]。这四类能力缺失决定了「装齐 Kali」不是可实现的顶尖标准。

| 分层 | 代表工具 | 判定依据 |
|---|---|---|
| 核心层（纯用户态、有 arm64 供给） | nmap `-sT`、ffuf、httpx、nuclei、naabu connect、sqlmap、trivy、grype/syft、osv-scanner、checkov、prowler、YARA、Sigma、Semgrep、ClamAV、john、exiftool、binwalk、foremost、steghide、Volatility 3（离线 dump）、testssl.sh、openssl、sslscan | 官方 arm64 静态二进制 / Debian-Kali arm64 包 / 纯 Python，输出结构化 |
| 扩展层（可跑但重） | Metasploit（仅检索/生成，252 MB arm64 .deb）、OWASP ZAP（arm64 镜像约 1.09 GB）、Ghidra（官方 arm64 资产未核实）、Zeek/Suricata（仅离线 pcap）、rizin、angr、sslyze、CyberChef（WebView） | 有供给但体积、内存或场景受限 |
| 明确不可用（需内核能力或仅 x86_64） | masscan、nmap `-sS`/ARP 发现、tcpdump/tshark 实时抓包、bettercap ARP、aircrack-ng 注入、frida-server、gdb 本机调试、GPU hashcat、Falco/eBPF、Burp Community | SOCK_RAW/AF_PACKET、ptrace、内核模块、GPU、x86_64-only |
| 供给未核实 | RustScan 官方 arm64 资产、Ghidra arm64 官方包、kube-bench arm64 release、SageMath arm64 | 上游未明确发布，不得写成必装项 |

战略结论：端侧网安的「顶尖」是把 ProjectDiscovery 系 + trivy/grype/osv-scanner + YARA/Semgrep/ClamAV + 离线取证这条纯用户态、结构化输出、可断点续跑的链路做到极致，把需要内核能力的部分做成明确的「云端卸载」工具（同一 schema、远端执行、结果回灌），让覆盖度不因端侧能力缺失而下降，只是执行位置变化。Playwright 官方 Chromium 是 glibc 构建，在 Android bionic 上 SIGTRAP 且无 `aarch64-linux-android` wheel；Lightpanda 官方明确无 Android 构建 [20][21]。Kotlin 宿主 WebView + CDP 才是主路径。

非 Shell 结构化能力（duckdb、pdftotext/pandoc、tesseract、ffmpeg/imagemagick、ripgrep/ast-grep/tree-sitter、graphviz、jq/yq、grpcurl/websocat、numpy/scipy/sympy、age、tiktoken）在「纯计算 + 文件输入输出 + 有 aarch64 wheel/静态包」时几乎全部可行；依赖浏览器进程、GUI、GPU、长驻 daemon 的都需要在宿主侧或云端找对应物。

## 4. 反面案例（逐条可注入）

工具描述带时间戳破坏前缀、中途增删工具、大输出撑爆上下文、超时不回灌、错误被当成功、并行写冲突、取消后孤儿 tool_use、路径穿越与命令注入、工具描述投毒与 rug pull、依赖缺失静默失败、aarch64 二进制 `Exec format error`、apt 弱网超时留半解压 dpkg、工具名与内置命令冲突、schema 幻觉、结果缓存串会话、PRoot 路径映射失效。完整 15 条附证据与防护模式见完整报告第 6 章；共同点是「状态没有显式建模」，配对、幂等、取消、缓存键、路径版本都应是字段而不是约定。

## 5. 与 `main` 源码的逐项对照（本轮读源码核实）

基线 `main` 提交 `0413bea1f952`（板块 2 全量重走闭环）。核实到的既有能力：

| 层 | 文件 | 实际行为 |
|---|---|---|
| 内置注册 | `ToolCatalog.kt` 57 Entry / `AgentTools.kt` | 按 name 稳定排序、canonical FNV 指纹、SAFE/WARN/BLOCK |
| 预置清单 | `CliAssetManifest.kt` 69 行 / 16 域 | A_READY / B_DEGRADED / C_UNAVAILABLE 三级、PASSIVE/ACTIVE/EXPLOIT、arm64 标记、替代命令、`cli-manifest` NDJSON |
| 网安引擎 | `SecurityToolCatalog.kt` 48 工具 / 16 域 / 3 backend | 25 个纯 JVM 离线引擎、15 个沙箱包、8 个 EXTERNAL fail-closed、13 个 `authorizedOnly`、`sec_offensive_run` 三重授权 |
| 投毒防护 | `ToolDefinitionGuard.kt` | 完整定义 FNV pin、隐藏 Unicode / 跨 server 引用 / 指令形文本扫描、变更要求重新批准、高风险描述替换为中性文本 |
| 检索与路由 | `ToolSearchTool.kt` / `DomainToolIndex.kt` / `ToolRoutePlanner.kt` | 两级确定性路由、364 条合成 golden、延迟发现 |
| 生命周期 | `BatchToolOrder` / `TargetWriteLease.predecessorMap` / `ToolPairIntegrity` / `ToolAuditReplay` / `ToolResultCache.setScope` | 分波单写者、整批一次算前驱、配对检查、三路径审计回放、会话级缓存隔离 |
| 结果链 | `ToolErrorTaxonomy` 头尾窗 / `ToolResultLimits` 族预算 / `ContextOffload` 内容寻址 / `FrozenPreview` | 码点安全截断、按工具限额、全文落盘且复用按 digest 校验 |

**本轮核实到的三个真实断点**（不是旧简报转述）：

1. **预置清单没有真正发布给模型**。`ToolSearchTool.execute()` 只查 `ToolCatalog.searchRanked()` 的 57 个内置工具，从不查 `CliAssetManifest.ALL`；`ToolRoutePlanner` 的 KDoc 声称「second picks the highest-tier usable asset from [CliAssetManifest]」，实际是 18 条硬编码 `COMMANDS`，且注释仍写「17 域」（`TERMS` 有 18 域）。全仓 `CliAssetManifest` 生产引用只有 3 处：路由注释、主循环一行审计、给 `ToolAuditReplay` 填 domain。结论：69 个预置工具（含大量网安与各领域命令）在磁盘上存在，但 Agent 仍要靠 `shell_execute` 猜命令，与用户「执行任务需要时可直接调用、显著降低时间成本」的要求直接冲突。
2. **网安清单缺一整类能力，且缺「供给事实 / 内核能力 / 云端卸载」字段**。对照 60 项核查 CSV，仓库里 grype、syft、osv-scanner、checkov、kube-bench、prowler、ClamAV、Sigma 规则集、CyberChef、steghide、foremost、rizin、angr、pwntools、Ghidra、sslyze、sslscan、aircrack-ng、Zeek、Suricata、sherlock、holehe、maigret、recon-ng、Falco、msfvenom 均为 0 命中；`C_UNAVAILABLE` 只给一个本地 alternative，没有「需云端执行」的显式标记，Agent 会硬试。`CliAssetManifest.Audit` 也没有「条目数 vs 真实可用率」的区分。
3. **能力探针未落地**。全仓 `CapabilityProbe` 生产引用数为 0，`EXCEPTIONS.md` J 段登记为 P0-9 未完整落地；调研给出 14 项最小检查集（aarch64/glibc、SOCK_RAW/AF_PACKET、低端口绑定、ptrace、CapEff、/dev 节点、SELinux、DNS/出站、ELF machine、pip wheel、关键二进制 smoke、进程组 kill、磁盘/内存水位、Android Doze/FGS）。本轮无真机，不伪造探针结果，维持例外。

## 6. 本轮取舍

| 调研建议 | 本轮动作 |
|---|---|
| 完整预置目录接入 `tool_search`，返回精确命令 + 可用性 + 云端卸载 | **已落地**：新增 `PreinstalledToolDirectory`，把清单与 63 行网安矩阵合并检索；`tool_search` 命中与未命中两路径都追加目录段；路由建议引导按引擎名再查 |
| 60 项网安全面核查 + 分层标注（核心 / 扩展 / 明确不可用 / 供给未核实） | **已落地**：63 行具体矩阵（58 项研究行拆分 + Falco / sslscan 补充），逐项含 arm64 供给事实、PRoot 判定、所需内核能力、降级命令或 REMOTE-ONLY、A/B/C 证据 |
| 条目数与真实可用率分开举证 | **已落地**：`availability()` 输出 `declared_ready_rate` 与 `verified_rate`（当前 0.000）、`verification_status=unverified`、`verified_on_device=0`；`audit()` 强制「未核实不得标 verified」「不可用必须有路由」「raw socket 工具不得标 RUNNABLE」 |
| 修正不实注释 | **已落地**：`ToolRoutePlanner` KDoc 改为如实说明 COMMANDS 是人工短表、完整目录由 tool_search 发布，删除「17 域」残留 |
| CapabilityProbe 运行时探针、真机 smoke、14 项检查集 | **维持例外**：无真机，禁止写成已完成；J 段与 T 段逐条说明已做到什么、差距、需要什么条件 |
| 本地跑 Metasploit 全量、ZAP/LibreOffice/Ghidra 常驻、GPU hashcat、实时抓包、tool RAG、投机预取、sentence-transformers 本地推理 | **明确不做**：理由见完整报告第 8 章；在目录中以 `unavailable` + `REMOTE-ONLY` 显式存在，让 Agent 学会卸载而不是硬试 |

## 7. 证据边界

- 矩阵里所有「PRoot 内可跑」均为依赖与二进制属性推导的工程判断，未在目标真机实测；Ghidra、kube-bench、RustScan、SageMath、YARA 的 arm64 官方发行资产未核实；Metasploit / ZAP / Chromium 在 PRoot 内的内存与启动耗时无本机数据；原版 Manus 内部实现未公开。按证据纪律这些项不得作为满分依据。
- Android 13 与 14+ 的后台子进程限制不同，phantom process killer 阈值需按设备实测。
- 网络安全工具只从「授权测试 / 自有目标 / 防御审计 / CTF 靶场」的工程口径陈述，不提供针对第三方目标的攻击操作步骤。
- 本文件不引用仓库内 DELIVERY / evals / EXCEPTIONS 的自评分作为事实。

## 来源（摘要，完整 28 条见工作区报告）

[1] Anthropic prompt caching <https://platform.claude.com/docs/en/build-with-claude/prompt-caching>（A）
[2] Anthropic tool-use troubleshooting <https://platform.claude.com/docs/zh-CN/agents-and-tools/tool-use/troubleshooting-tool-use>（A）
[3] SWE-agent history processor 官方文档 <https://sweagent.com/1.0/reference/history_processor_config>（A）
[4] OpenHands / Gemini CLI / Codex CLI 官方文档与源码解读（A/B）
[9] OWASP MCP cheat sheet、CVE-2025-54136、CVE-2025-6514、MCPTox（A/B）
[12] PRoot 官方文档（A）
[13] PRoot raw socket / nmap unprivileged 社区实测（C）
[15] ProjectDiscovery releases（httpx / nuclei / naabu / katana linux_arm64）（A）
[16] Docker Hub `zaproxy/zap-stable` linux/arm64 镜像（A）
[17] libpcap / AF_PACKET 权限要求（A）
[18] Volatility 3 官方文档「does not provide the ability to acquire memory」（A）
[20] Playwright on Android / Termux Chromium CDP 实测（C）
[21] Lightpanda 官方构建说明（A）
[14] Kali arm64 包索引（Metasploit / hashcat / YARA / ClamAV / kube-bench）（A）
[11] AgentScope Offloader 官方文档（A）
[10] Manus《Context Engineering for AI Agents》（A）
