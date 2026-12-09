# 网络安全工具链

本文只讲**这一款软件里 agent 能直接调用的安全工具**。通用工具注册归 `docs/tools.md`，沙箱运行时归 `docs/sandbox-execution.md`，Android 应用自身的安全边界归 `docs/security.md`，桌面渗透发行版的工具评测不在本文范围。

## 编号与范围

**编号说明。** 与板块 14–23 相同，`docs/` 里**没有 `board 24` 标签**（0 命中），本轮不制造新冲突。历史编号全部保留、不改名：`docs/roadmap.md` 与 `docs/sandbox-execution.md` 的 `board 13` 指沙箱运行时审计，`docs/mcp.md` 与 `docs/security.md` 的 `board 12` 指 MCP 隔离，`docs/security.md` 有 4 个 `(board 04)` 章节，`docs/observability.md` 有「Audit chain (board 04)」，`docs/i18n.md` 自带 `board15-1` 与 `board22-1`，`docs/agent-loop.md` 用 board 16，`docs/permissions.md` 用 `board17-1`，`docs/architecture.md` 带板块 13 / 14 / 18 章节，`docs/distribution.md` 用 `board19-1`，`docs/observability.md` 用 `board20-1`，`docs/config.md` 用 `board21-1`，`docs/sharing.md` 用 `board23-1`，远端 `main` 提交信息本身写 `(board 13)`。本轮用 `board24-1`，是**第 24 个也是最后一个板块**。

**范围说明。** 板块 03「工具系统」、板块 05「沙盒与 Linux 运行时」、板块 07「设备控制」治理的是**通用工具链**；它们从未治理安全工具面。本轮之前：`ToolCatalog.BUILT_IN` 有 39 行、14 个 Category、**0 行安全条目**；`AgentTools.buildTools()` 不发布任何安全工具；PRoot 目录里其实早已声明两组 `offsec`（12 个 apt 包 + 3 个 pip 库），但标准 bootstrap **刻意排除**它们，模型想用只能自己拼 `shell_execute` 命令。`docs/security-toolchain.md` 在 HEAD 与本地都不存在。

**文档基线（第十三种方向：最终板块 = 真实工具注册层 + 24 板块全历史回顾）。** 本轮把这一整面补齐，并产出 `板块24_全历史回顾.md` 扫描 01–23 的全部简报、验证结果与回归汇总。

## 16 个域

| 域 | 干什么 | 代表工具 |
|---|---|---|
| RECON | 资产发现、IOC、端口映射 | `sec_ioc_extract`、`sec_port_service`、`nmap` |
| VULN | CVE / CVSS / 漏洞扫描 | `sec_cvss31`、`sec_cve_parse`、`nuclei` |
| WEB | HTTP 头、CSP、Web 扫描、钓鱼 URL | `sec_security_headers`、`sec_csp_analyse`、`zaproxy` |
| NETWORK | TLS 套件、传输配置、抓包 | `sec_tls_cipher_grade`、`sec_transport_audit`、`wireshark` |
| CRYPTO | JWT、X.509、口令恢复 | `sec_jwt_inspect`、`sec_certificate_audit`、`hashcat` |
| MALWARE | 哈希识别、YARA、静态分析 | `sec_hash_identify`、`sec_yara_match`、`yara` |
| IDENTITY | 口令强度、登录爆破 | `sec_password_entropy`、`hydra`、`john` |
| MOBILE | OWASP MASVS、权限、deep link | `sec_permission_audit`、`sec_deeplink_audit` |
| CLOUD | SBOM、容器镜像、密钥泄露 | `sec_sbom_match`、`sec_secret_scan`、`trivy` |
| SUPPLY_CHAIN | CPE、依赖、SAST | `sec_cpe_parse`、`semgrep` |
| DETECTION | Sigma、日志脱敏、SIEM | `sec_sigma_match`、`sec_log_redact` |
| FORENSICS | 时间线、编码、内存取证 | `sec_timeline_audit`、`sec_codec_identify`、`volatility3` |
| COMPLIANCE | MASVS / Top10 / NIST CSF / ATT&CK / CIS / ISO / GDPR / PCI | `sec_compliance_map` |
| THREAT_INTEL | STIX 2.1 SDO、IOC 富化 | `sec_stix_parse` |
| APPSEC | 源码密钥扫描、静态规则 | `sec_secret_scan`、`semgrep` |
| OFFENSIVE | 授权靶场编排 | `sec_offensive_run`、`impacket`、`metasploit` |

## 48 个工具，三种后端

**不假装手机能直接跑桌面渗透发行版**，所以清单按后端分层，而不是把 48 个名字都写成「可用」。

**ON_DEVICE（25 个，开箱即用）。** 全部由 `SecurityToolEngine.kt` 的**真实纯 JVM 函数**实现，离线、无 Android SDK、无网络、无外部二进制、无 org.json：IOC 抽取（10 族）、CVSS v3.1 基础分（真实 ISS / Impact / Exploitability / scope-changed / round-up 公式）、JWT 解析（`alg=none`、空签名、过期、缺失 claim）、7 个 HTTP 安全头评分、CSP 6 项弱化检测、口令熵、哈希族识别、TLS 套件分级、X.509 字段审计、5 族密钥扫描与脱敏、CVE / CPE / STIX 结构解析、钓鱼 URL 评分、常见端口映射、Sigma / YARA 风格匹配、SBOM 匹配、危险权限与 deep link 审计、合规框架映射、取证时间线、编码族识别、Android 传输配置审计。这些是「直接调用、直接可用」的准确含义。

**SANDBOX（15 个，已预声明、需显式安装）。** `app/src/main/assets/default_mount/usr/local/bin/minis-sandbox` 里两组原文：

```
apt|offsec|安全测试（授权靶场）|nmap sqlmap nikto hydra john hashcat gobuster ffuf whatweb proxychains4 netcat-openbsd dnsutils|nmap sqlmap ffuf
pip|offsec-py|渗透 Python 库|impacket mitmproxy pycryptodome|py:impacket
```

`cmd_install` 的 `standard|recommended|full` 分支用 `grep -v '^offsec'` 把两组排除——**这是既有安全设计，本轮不改**。装它们需要显式动作：

```bash
minis-sandbox install offsec offsec-py
minis-sandbox status
```

本轮做的是把这 15 个名字注册成 agent 可直接调用的一等入口，而不是让模型去猜 shell 命令。

**EXTERNAL（8 个，适配器、fail-closed）。** `nuclei`、`zaproxy`、`trivy`、`semgrep`、`yara`、`volatility3`、`metasploit`、`wireshark` 在上述 apt 目录里没有对应包，需要桌面主机、Actions runner 或单独部署。它们注册为**适配器**：`sec_offensive_run` 命中时返回结构化的 `NEEDS_BACKEND` + 部署提示，**绝不假装执行成功**。

## 18 个具名工具（模型真正看到的名字）

48 个 schema 全塞进每轮请求会把缓存前缀撑爆，所以沿用 `docs/tools.md` 的 deferred discovery：

- **16 个域工具**：`sec_recon` / `sec_vuln` / `sec_web` / `sec_network` / `sec_crypto` / `sec_malware` / `sec_identity` / `sec_mobile` / `sec_cloud` / `sec_supply_chain` / `sec_detection` / `sec_forensics` / `sec_compliance` / `sec_threat_intel` / `sec_appsec` / `sec_offensive`。每个带 `action` 枚举 + `payload`，全部 `Risk.SAFE` / `AUTO` / 离线。
- **`sec_offensive_run`**：23 个 SANDBOX / EXTERNAL 引擎的统一入口，`Risk.WARN` / `ASK`。
- **`sec_catalog`**：按需返回 48 工具清单、域覆盖、授权集与安装命令。

四处真实接线，缺一不可：`ToolCatalog.BUILT_IN` 新增 `Category.SECURITY` 与 18 行注册（39 → **57** 行、14 → **15** 类）；`AgentTools.buildTools()` 发布 18 个 `AgentToolDefinition`；`ToolCallPolicy.resolve()` 给出分级并在 `sec_offensive_run` 上标注运行时授权门；`ChatViewModel.executeTool` 的 `when(name)` 之前把它们路由到 `SecurityToolGateway`。

## 授权模型：13 个攻击性引擎默认拒绝

`nmap` / `sqlmap` / `nikto` / `gobuster` / `ffuf` / `hydra` / `john` / `hashcat` / `mitmproxy` / `impacket` / `nuclei` / `zaproxy` / `metasploit` 共 **13** 个标 `authorizedOnly`。允许一个需要**同时**满足三条：

1. `authorization` 非空且以 `AUTH-` 开头；
2. `target` 出现在**调用方显式给出**的 `allowlist` 里，**空 allowlist 不允许任何目标**；
3. `scope` 非空且不超过 256 字符。

6 个 DENY 理由（缺 token、token 前缀错、目标不在白名单、缺 scope、未知引擎、需要后端）都返回有界 NDJSON，不带 `target_logged` / `token_logged` / `payload_logged` 任何一个值。这与沙箱目录「标准集不含 offsec」的选择一致：不是限制，是设计。

## 一个具体例子

```
sec_vuln { action: "cvss31",
           payload: "CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H" }
→ {"event":"security-engine","tool":"cvss31","verdict":"info",
   "score":98,"families":"critical,scope_unchanged",
   "detail":"cvss-v3.1-base-9.8","value_logged":false,
   "security_boundary":false}
```

```
sec_offensive_run { engine:"nmap", target:"example.com", scope:"",
                    authorization:"", allowlist:"lab.internal" }
→ DENIED_MISSING_AUTHORIZATION（缺 token；且目标也不在白名单）
```

## 已知缺口（不包装成全部可用）

- **2 个 PARTIAL 仍是 PARTIAL。** SANDBOX 的 15 个包只是**已声明**，标准 bootstrap 仍排除；本工作区没有 PRoot / apt，**0 个被真正安装或执行**。8 个 EXTERNAL 引擎没有设备侧后端。
- **6 个 ABSENT 仍是全树零命中**：真实 nmap/sqlmap/metasploit 执行、Android 内核态抓包（非特权 App 无法开 `AF_PACKET`）、实时威胁情报源、恶意软件隔离引爆、硬件密钥证明接线、真机授权渗透验证。
- **2 个 PARTIAL / 6 个 ABSENT 与板块 07–23 的全部历史缺口，一个都没被本轮顺手关掉。**
- **没有 kotlinc / gradle / Android SDK，本地只有 JRE 11。** Python CI 门禁是真实运行的；25 个离线算法用**真实 JVM 编译运行**并与独立 Python 复刻逐行对齐；Kotlin 本体编译、JVM 单测套件、PRoot apt 安装与真机授权测试留给最终原子提交后的账号侧 Actions。这两类验证不混为一谈。

## 检查方式

```bash
python3 scripts/verify_security_toolchain.py            # 48 工具清单
python3 scripts/verify_security_toolchain.py --strict   # CI 门禁
python3 scripts/verify_share_clipdata.py --strict        # 板块 23 门禁
python3 scripts/verify_i18n_coverage.py --strict         # 板块 22 门禁
python3 scripts/audit-sources.py --strict
```
