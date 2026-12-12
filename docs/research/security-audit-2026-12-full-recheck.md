# 审计与安全边界全量重走调研（2026-12-12）

本文件是板块 4「全量重走」第 1 步产出，结论不沿用 `DELIVERY.md` 板块 4 旧简报、`evals/security-audit-acceptance.md` 前 9 节的自评分，也不沿用 `docs/research/security-audit-*` 既有调研的打分。旧文件只作对照。完整 6 章 / 20 条分级引用报告另存于本次开发工作区（《审计与安全边界全量重走深度调研.md》）。事实与工程判断分开写，未核实项明确标注。

## 1. 调研范围与方法

一手资料：Claude Code 权限规则与 hooks 文档、Codex CLI 审批策略与沙盒文档、OpenHands EventStream / SecurityAnalyzer 文档、Android Keystore 与备份排除官方文档、OWASP MCP cheat sheet、CVE-2025-54136 / CVE-2025-6514 归档、OpenTelemetry GenAI 语义约定、W3C Trace Context、Trillian / Certificate Transparency 的 inclusion / consistency proof 范式、Sigstore Rekor 文档、PRoot 官方文档。二手与社区资料：Claude Code 内部权限实现拆解、MCPTox 基准论文、Gemini CLI / Cline / Roo 的审批行为、Doze / LMK 杀前台服务的实测报告。证据按 A（官方 / 已合并 PR / 正式规范）、B（厂商源码拆解或学术基准）、C（社区实测）分级；报告中所有类名、字段、阈值均为工程建议，非既有实现。

## 2. 顶尖审计与安全架构的硬约束

| 控制面 | 已核实事实 | 对端侧的含义 |
|---|---|---|
| 授权求值 | Claude Code 规则严格按 deny → ask → allow 求值且 deny 不设例外；Hook 退出码 2 才阻止调用，hook 自身崩溃**不**阻止 [1] | 端侧必须反转默认值：策略层异常应 fail closed，而不是继承「hook 崩了就放行」 |
| 正交双轴 | Codex 把沙盒（read-only / workspace-write / danger-full-access）与审批策略（never / on-request / on-failure / untrusted）分成两个独立轴 [2] | 不要把「沙盒模式」和「是否弹窗」塞进同一个枚举 |
| 事件模型 | OpenHands EventStream 明确 `source ≠ LLM role`，且先落盘再广播 [3] | 审计事件不可从 role 推断归属；先持久化再通知 |
| 追加写 | Codex rollout 末行撕裂是真实工程事实 [2] | 写入层必须容忍 torn line，不能把半行当断链 |
| 隔离天花板 | PRoot 已占用 ptrace 并模拟 mount / pivot_root，`uid=0` 是模拟结果 | seccomp-bpf / Landlock / bwrap / gVisor / Firecracker / 实时 eBPF 在 Android 13 非 root 下全部不可行；唯一强制边界是 Android 应用沙箱 + Kotlin 宿主策略层。WASM 只适合跑策略脚本，不是工具沙箱 [4] |
| 投毒 | CVE-2025-54136（Cursor 1.3 修复，批准后描述被改）、CVE-2025-6514（mcp-remote 0.1.16 修复，连接即 RCE）、MCPTox 45 server / 1,312 用例 [5] | 描述哈希锁定 + 每次调用复校 + 变更停用，不能只在首次批准时检查 |
| 设备侧 | 未设 `dataExtractionRules` 时 D2D 迁移会带走全部数据含 token；Doze / LMK 杀前台服务导致审计半写与 tool_use/tool_result 失配 [6] | 凭据排除备份、三段式封口事件、恢复时补孤儿 |

## 3. 审计可举证的三件套

**宽事件**：建议 28 字段分四组（身份与顺序、决策与授权、执行与产物、版本与完整性）。关键取舍：时间戳只进审计不进 prompt（否则破坏前缀缓存且请求体无法逐字节重放）；`args_hash` 必须按 RFC 8785 / JCS 稳定序列化（键排序、数字规范化、`1.0` 与 `1` 同值），否则 Kotlin 与 PRoot 侧算出不同哈希、授权绑定失效；`policy_version` / `schema_digest` / `rootfs_image_id` / `path_namespace_version` / `mcp_server_digest` 五类版本锚点是「可重放」的前提，缺 `mcp_server_digest` 就无法证明批准时与执行时的工具描述是同一份（CVE-2025-54136 根因）；`exit_code` 必须与 `artifact_hash/size` 双校验，退出 0 但产物 hash 为空应触发 `INCONSISTENT_RESULT`。可证否定还需要每个 `tool_call` 在有限 seq 内有唯一终态，以及会话 Stop / onDestroy / onTerminate 时强制写 `SESSION_CLOSED` 封口——没有封口，「该会话没执行过外发工具」只是「日志里没看到」，不是证明。

**哈希链与根锚**：`hash_n = SHA256(domain_sep || seq || prev_hash || canonical(event_n))`，segment 封口由 Android Keystore 不可导出 EC 密钥签名（StrongBox 优先、回退 TEE，取 attestation 证书链）。三种根锚对应三种威胁模型，必须分开声明：仅本地文件+链能防误改与半写，不能防整体重写；Keystore 签名封口能防离线篡改与回滚，不能防设备被攻破后伪造新签名；外部 transparency log / 用户持有的 signed receipt 能防设备侧整体重写，需客户端**自存历史树头**，否则无法发现追溯性篡改。启动、恢复会话、导出前三处强制 `verifyChain`，断链标记 `TAMPER_SUSPECTED` 并降级为全 ask，不静默修复。并发追加必须单写者 Actor，跨协程直接写文件视为 bug。审计文件位于应用私有目录、不暴露给 PRoot path namespace，工具输出只经宿主反序列化后以 hash 入账。

**回放与指标**：分逻辑重放、请求体逐字节比对、环境重放三级；`ReplayReport` 产出 `matched_seq / mismatched_seq / missing_result / orphan_result / hash_mismatch / state_diff`。UNKNOWN 副作用必须标 `SIDE_EFFECT_INDETERMINATE`，走「查幂等键 → 查远端状态 → 人工确认」，不假设未执行。决策 NDJSON 是逐条事实，指标是聚合视图且不可反推事实；误报率只能来自「用户复核后改判」的样本（点了同意≠规则对，点了拒绝≠规则错），不能把 deny 数当误报。OTel GenAI 属性名仍处 Development，建议做映射表而非直接采用为本地 schema，避免规范漂移导致历史日志不可解析。

## 4. 安全边界：授权、隔离与注入

所有判断都应在执行发生之前、在 Kotlin 宿主进程内、基于规范化后的真实参数完成；PRoot 内任何「检查」都只是提示，因为 `uid=0` 是模拟的。命令风险分级需 deny > ask > allow 确定性、`ALLOW_COND`（执行 + 可折叠提示）收敛弹窗疲劳、按 `(rule_id, args_hash, session)` 去重、`assess()` 带真实 cwd 而非默认 `/root`。确认令牌要单次消费、绑定 `args_hash` / `policy_version`、原子 claim（Room `UPDATE ... WHERE status='PENDING'` 受影响行数）、TTL，并处理 UI / Hook / 规则三方竞速与 200ms 防误触。注入面覆盖直接 / 间接 / tool output / MCP description / 文件名 / 图片 OCR / 语音 ASR / 剪贴板，含零宽与 bidi 控制、同形字、`external_content` 配对数恒为 1、SSRF 的 DNS rebinding 与 169.254.169.254 等编码绕过、越权工具组合（读不可信内容后持外发权限）。

反面案例（逐条有实证）：BLOCK 误判正常清理、WARN 弹窗疲劳、确认令牌重放、hook 失败默认放行、审计日志被工具输出回灌污染、时间戳进 prompt、决策日志缺 `argsHash` 无法对账、`allowBackup` 把 OAuth token 带到新设备、MCP 批准后服务端改描述、取消后审计流与状态流不一致。完整 12 类附证据与防护模式见完整报告第 3 章。

## 5. 与 `main` 源码的逐项对照（本轮读源码核实）

基线 `main` 提交 `14094b2d96c3`（板块 3 全量重走闭环）。核实到的既有能力（170 个审计/安全相关生产文件、137 个相关测试）：`ExecutionGate` 执行前硬闸与 `AuditChain` 哈希链、`AuditIntegrity` 28 字段契约 / HeadAnchor / PendingWAL、`SecurityAcceptance` 记分卡、`GuardOrderEvidence` 可失败守卫顺序、`SecurityReplayLedger` 100 条回放 + 5 类变异、`InjectionDefenseSuite` 400 条注入、`TraceRedaction` 200 样本、`PathAccessPolicy` 2,000 路径 + 500 tar 夹具、`CommandIntent` 引号感知判定、`SecurityNoiseRollup` 规则噪声聚合、`ToolDefinitionGuard` 完整定义 FNV pin、`McpReapprovalGate` 的 STALE / REAPPROVAL_REQUIRED 状态机、`BackupExtractionPolicy` 备份排除。

**本轮核实到的三个真实断点**（不是旧简报转述）：

1. **确认令牌与登记请求脱钩**。`ApprovalCoordinator.resolve()` 丢弃 `open.remove(pending.id)` 返回的登记对象，直接用传入 `Pending.command` 去 `policy.remember()` 并返回 `Resolution.Approved(pending.command, ...)`；令牌不携带 `args_hash` 与 `policy_version`；`submit` / `resolve` / `expireOutstanding` 三个操作同一 `HashMap` 却无同步，而主循环可并发 10 个工具，`nextId++` 可碰撞、两个 resolver 可同时看到开放令牌。K 段 P0-5 登记为「未绑定 args_hash / policy_version，并发消费未做原子 claim」，本轮读源码确认还多一层「批准的不是登记的那条命令」。
2. **SHADOW 灰度与规则上线门禁完全缺失**。`SecurityNoiseRollup.falsePositiveCandidates()` 是启发式（deny≥5、allow==0、单工具），K 段明确「无误报率门禁、无只记录不拦截灰度、`fp_candidate` 真值标签缺失」。全仓无 `decision_shadow`、无 `promote`、无「用户复核改判」结构化真值；把启发式候选当真值就会把「五次拒绝」直接当作规则错了。
3. **审计字段完整率只有单行度量、无写前校验与聚合**。`AuditIntegrity.eventFieldCoverage(ndjsonLine)` 能测一行，但 `AuditChain.append` 的每条真实链事件写盘前没有任何必填校验；无缺失字段直方图、无 run 级完整率。已核实生产链 `LEGACY_CHAIN_FIELDS` 14 个字段与 28 字段契约交集仅 6 个（21%）。注意：若此时开启「缺字段即拒绝写入」，会丢掉整条链——这是必须先扩 producer 再开闸的真实约束，不能靠改开关假装达标。

## 6. 本轮取舍

| 调研建议 | 本轮动作 |
|---|---|
| 令牌绑定 `args_hash` / `policy_version` + 原子 claim + 登记对象为唯一权威 | **已落地**：`ApprovalCoordinator` 补 `argsHash`（规范化命令 SHA-256）、`tokenVersion`、全字段一致性校验、`@Synchronized`、冲突计数与 `approval-claim` NDJSON；主循环 resolve 后输出 |
| SHADOW 灰度 + 真值台账 + 可执行上线门禁（决策/指标分离） | **已落地**：新增纯 JVM `ShadowRuleGate`，逐条不可变 Observation、`decision_shadow` 不生效、独立 `review()` 真值、`evaluate()` 按样本数 / shadow 天数 / 复核数 / 误报率 / 漏放率给出可失败门禁、`promote()` 只有达标才置 ACTIVE；主循环入口输出状态行 |
| 审计字段完整率写前校验 + 缺失直方图 + 聚合 | **已落地**：新增纯 JVM `AuditFieldGate`，`AuditChain.append` 每条真实链行写盘前 `record(chained.line)`；`ENFORCED=false` 明确标注「producer 仍是 14 字段行，开闸会丢整条链」，主循环入口输出聚合行 |
| Keystore / StrongBox 签名封口、外部 transparency log、attestation 证书链 | **维持例外**：需 Android 设备与硬件信任根，本轮无真机，禁止把文件头锚写成信任根 |
| Room 事务原子 claim、三方竞速 + 200ms 防误触、`assess()` 接真实 cwd | **维持例外**：前者需数据库层改造，中者需 UI，后者需执行层真实工作目录（全仓仅 PTY / Shizuku 后端有 cwd，`shell_execute` 路径未暴露），本轮不伪造接线 |
| seccomp / Landlock / bwrap / gVisor / microVM / 实时 eBPF | **明确不做**：Android 13 非 root + PRoot 已占 ptrace 下物理不可行，理由见完整报告第 4 章 |
| 28 字段 wide event 在生产链全量落地 | **维持例外**：本轮只做度量与门禁，未扩 producer；不把「有门禁」写成「字段齐了」 |

## 7. 证据边界

- 门禁阈值（1,000 样本 / 7 天 / 200 复核 / 误报 ≤2% / 漏放 ≤0.1%）是工程建议初值，**不是真实流量校准值**；在拿到真实会话复核样本前，门禁对任何规则都正确拒绝提升，不得写成「规则已通过上线门禁」。
- `AuditFieldGate.ENFORCED=false` 是刻意状态：`would_reject` 只是「如果开闸会拒绝」的计数，不是实际拒绝。
- Roo Code 令牌实现、Android 13 内核 Landlock 编译情况、Play Integrity 离线分支、MCPTox 原始论文表格口径均标「未核实」。
- 真机 Keystore attestation、Doze / LMK 下封口事件是否写成功、ASR / 剪贴板 / OCR 三面注入语料、500+500 大规模语料、真实模型任务集 A/B 均未跑，不写通过。
- 安全内容只从「防御加固 / 授权测试 / 自有系统」口径陈述，不提供攻击性操作教程。
- 本文件不引用仓库内 DELIVERY / evals / EXCEPTIONS 的自评分作为事实。

## 来源（摘要，完整 20 条见工作区报告）

[1] Anthropic Claude Code permissions / hooks 官方文档（A）
[2] OpenAI Codex CLI sandbox & approvals 官方文档与 rollout 实现（A/B）
[3] OpenHands EventStream / SecurityAnalyzer 文档（A）
[4] PRoot 官方文档与 Android SELinux / 非 root 约束（A）
[5] OWASP MCP cheat sheet、CVE-2025-54136、CVE-2025-6514、MCPTox（A/B）
[6] Android 备份 / `dataExtractionRules` 官方文档、Doze / LMK 前台服务实测（A/C）
[7] OpenTelemetry GenAI semantic conventions、W3C Trace Context（A，Development）
[8] Android Keystore / KeyAttestation / StrongBox 官方文档（A）
[9] Trillian / Certificate Transparency inclusion & consistency proof、Sigstore Rekor / TUF（A）
