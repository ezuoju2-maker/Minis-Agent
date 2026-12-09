# 审计与安全边界 · 对照验收

对照对象：Claude Code 权限模式与 OS 沙箱、OpenAI Agents SDK guardrails/tripwire、Google DeepMind CaMeL、Dual LLM 特权隔离、OWASP LLM Top 10 2025 / MCP Security Cheat Sheet、MITRE ATLAS、NIST AI RMF、OpenTelemetry GenAI semantic conventions、AgentDojo / ASB / InjecAgent / Log-To-Leak / 《Ignored, Not Refused》。
证据分级：A 级（官方规范、论文、官方文档）作评分基线；B 级（二手整理、厂商自测）只作方向参考；C 级不进入基线。Minis 侧证据全部来自 `main` 分支源码、`docs/` 与 `app/src/test` 用例路径。

## 现状清单（读源码核实）

| 层 | 实现 | 核实到的具体行为 |
|---|---|---|
| 完整性凭证 | `observability/AuditChain.kt` | wide event 14 字段（seq/ts/trace_id/kind/tool/args_hash/irreversible/decision_inputs/guardrail_policy/guardrail_verdict/coverage/outcome/result_hash/prev_hash），NDJSON 行另带 `hash`；`hash=sha256(canonical(payload))`；`verify()` 区分 hash-mismatch / prev-hash-mismatch / seq-gap / missing-hash / malformed-hash；`resume()` 从末行恢复；`heartbeat()`、`noteFailureToLog()`；创世是字面量 `genesis` |
| 落盘接线 | `ChatViewModel.installEventSink()` | 懒 `AuditChain.resume(tail)` → 每条 `TraceEvent` 追加 `Chain.append` 到 `audit-chain.jsonl`；`events.jsonl` 行格式未改；`AuditChainTest` 18 例含源码接线断言 |
| 执行前凭证 | `agent/guard/ExecutionGate.kt`、`ChatViewModel.executeToolCached()` | `POLICY_VERSION="board04-1"`、REQUIRED 5 控制（preflight/risk_tier/dataflow/secret_scan/taint_ledger）、coverage 三态、`did_not_run` fail-closed。**但主循环只调用 `ExecutionGate.line(gate)` 写日志，没有 `if (!gate.allowed)` 硬闸**；真正拒绝来自 `DataFlowGuard.check()` 的 `boundary.allowed` |
| 数据流边界 | `agent/guard/DataFlowGuard.kt`、`SecurityBoundaryWiringTest` | EXPLICIT 能力表逐工具标注 privateRead/untrustedInput/egress、未知工具走最坏假设、marker 逐字相关、bypass-immune（不读审批模式）、活凭据一律拒；docs/security.md 自认「相关性不是隔离边界、纯文本注入无 marker 会漏」 |
| 污点与结果通道 | `TaintLedger`、`UntrustedContent`、`ToolResultWrap`、`<external_content>` | 注入特征标记 15 分钟、`ALLOW_ALL_SESSION` 降级为 Ask、新一轮用户消息 reset；docs/security.md 第六节列 6 条薄弱点 |
| 脱敏与 span | `TraceRedaction.kt`、`RunTrace.kt`、`otlp/OtlpTrace.kt`、`docs/observability.md` | SENSITIVE_KEYS 整键丢弃（不掩码）、6 类正则、属性 32/64/512 上限、span 4,096；OTLP 输出 GenAI 子集 `gen_ai.operation.name` / `gen_ai.request.model` / `error.type`；token 计数落在 MODEL span |
| 密钥与权限面 | `SecretScan`（9 类凭据）、`EnvVarRedactor`、`OAuthLogRedaction`、`PermissionSurfaceTest`、`CommandRiskPolicy` | docs/security.md 记 7 项只读误判修正（`git clean -ndx`、`/dev/null`、注释行、`$(pwd)`、heredoc、`/etc/pip.conf`、`rm -rf ../..` 落工作区内） |
| 安全工具链 | `SecurityToolGateway`、`verify_security_toolchain.py --strict` | 48 件 / 16 域 / 13 authorizedOnly；三条授权条件（AUTH- token + 显式 allowlist + scope ≤256）、6 个 DENY 理由不回显敏感值、EXTERNAL 返回 `NEEDS_BACKEND` fail-closed |
| 网络与沙箱 | `docs/tools.md`、`docs/security.md`、`sandbox/SeccompFallbackPolicy.kt`、`TarSafety.kt`、`PathAccessPolicy.kt` | 四层 egress（URL 预校验 / DNS 解析 / connect-time IP pinning / 逐跳 redirect 重校验）+ RFC 9309 robots + per-host pacing + 脱敏审计行；**docs 自认出站白名单尚未实现、PRoot 非内核级隔离** |
| 日志配额 | `LogRetentionGuard`、`RedactionBoundaryGuard`、`PayloadSizeAudit` | 日志总量 64MB；`docs/observability.md` Known gaps 明列 8 条，含 **No external anchoring**、ConfigAuditLog 未链、无 OTLP receiver、21 处 `record()` 仍 turn=0、无跨进程 W3C、无 eval 回填 |

## 14 维对照评分

评分锚点沿用调研报告：0–3 仅有文档或 prompt 约束；4–6 有确定性检查但可旁路或覆盖不全；7–8 单一强制点 + 覆盖主要路径 + 自动化测试；9–10 另需可复现举证包（故障注入矩阵、行为型注入 ASR 与效用、token 账本、回放 diff、字段齐全率）。缺任一项封顶 8.5。本轮未跑这些证据，故不出现 9.0。

| 维度 | 顶尖做法 | 仓库实现与用例 | 核实分 |
|---|---|---|---:|
| 1 审计事件完整性 | Claude Code 全决策含拒绝；OTel span 树 | wide event + `installEventSink` 全量 append + `AuditChainTest` 18 例；按 S-01 的 28 字段逐字统计只覆盖 6 项（别名差异另计）；10 类入口×3 决策注入未跑 | 8.0 |
| 2 事件链防篡改 | hash chain + 外部头锚 + 只追加 | 既有链检出编辑/插入/删除/重排/seq-gap；本轮新增 `HeadAnchor` 与四类变异诊断 + 21 例单测；头锚未落盘、Keystore 签名未实现、`docs` Known gaps 仍标 No external anchoring | 7.5 |
| 3 审批前置与单一拦截点 | 前置 guardrail + 审批中断序列化 | `ExecutionGate.evaluate` 在执行前跑且 coverage fail-closed，但**只写 receipt、verdict 未作硬闸**；`DataFlowGuard.check` 是真前置拒绝且有接线锁定；S-06 副作用计数器与 1000 次竞态未跑 | 6.5 |
| 4 工具定义完整性 | MCP annotations 不可信、rug pull 检测 | `ToolDefinitionGuard` 全定义哈希、投毒/隐藏 Unicode/跨服引用判 poisoned、`McpToolRegistry.definitionAudit`、`schema_sha256`；rug pull 30 例未跑 | 8.0 |
| 5 结果通道注入隔离 | CaMeL 值不可改控制流、Dual LLM | `<external_content>` + `UntrustedContent` + `TaintLedger`；docs 自认相关性非隔离、纯文本注入漏；S-08 400 条行为型注入集与 ASR≤1% 未跑 | 7.5 |
| 6 数据流 / 污点追踪 | capability 标签全 sink 覆盖 | EXPLICIT 全表 + bypass-immune + `SecurityBoundaryWiringTest` + `DataFlowGuardTest`；sink 矩阵与跨压缩保持未测 | 7.5 |
| 7 网络出口与 SSRF | allowedDomains + 连接级 IP/端口校验 | 四层 egress 与 IP pinning；**docs 自认出站白名单未实现**、PRoot guest kernel 不参与 syscall 隔离；S-20 沙箱直连探针未跑 | 6.5 |
| 8 文件与归档防护 | canonical + 限额 + 软链拒绝 | `PathAccessPolicy`、`TarSafety`、`TarExtractor`、`SandboxGuard` 及对应单测；40 例恶意夹具未跑 | 8.0 |
| 9 密钥与凭据 | Keystore 硬件绑定 + 用户存在性 | `SecretScan` 9 类、`EnvVarRedactor`、`OAuthLogRedaction`、`PermissionSurfaceTest`；锁屏后签发失败与 key attestation 未测 | 7.5 |
| 10 日志脱敏与配额 | 正文外置 + 结构化脱敏 | `TraceRedaction` 整键丢弃 + 6 类正则 + 三层上限、`LogRetentionGuard`、64MB；200 敏感样本与 95% 水位压测未跑 | 8.0 |
| 11 进程死亡恢复 | WAL + 冷启动 + unknown 不重放 | `AuditChain.resume` + 本轮 `PendingWAL`（300 次零丢失、unknown 不可重放、二次 recover 不重复）真机 LMK 300 次与 WAL 落盘未接 | 7.0 |
| 12 可观测 span 规范 | OTel GenAI semconv | `RunTrace` span 树 + `OtlpTrace` GenAI 子集 + token 属性 + 10 个 SpanKind；`docs` 自认 21 处 record() turn=0；S-17 账本对账误差 0 未跑 | 8.0 |
| 13 权限最小化与假阳性 | 只读免审 + 按工具分级 | `CommandRiskPolicy` 7 项误判修正、`SecurityNoiseRollup` 误判候选、`ToolCallPolicy.audit()` 全覆盖；500+500 语料未跑 | 8.0 |
| 14 供应链与随包产物 | 每次调用前校验并降级 | `verify_security_toolchain.py --strict`、`check-cli-assets.py`、`definitionAudit`、CI secret-scan；每次调用前 sha256 漂移降级与 3 类漂移注入未跑 | 8.0 |

**等权平均 7.57；安全关键维（3/5/7/9/11）×1.5 后加权 7.48。** 按报告第十节规则，加权低于 8.0 且关键维 3、7 低于 7.0，不对外宣称生产级，只报分维结果。

## 本轮改动

1. `observability/AuditIntegrity.kt`（新增）：
   - `HeadAnchor`（`head_seq` / `head_hash` / `event_count` / `chain_digest` / `created_at_ms` / `key_id` / `signature`），`commit()` 钉住干净链，`verify()` 在链自检之上叠加尾部截断与整链重写检测。
   - 六类 `Variance`：`INTACT` / `FIELD_TAMPER` / `SEQ_GAP` / `LINK_MISMATCH` / `TAIL_TRUNCATION` / `ANCHOR_MISMATCH`。检查顺序刻意为先 hash、再 prev 链接、再 seq，使重排稳定落到 `LINK_MISMATCH`、末行 seq 伪造落到 `SEQ_GAP`。
   - `REQUIRED_FIELDS` 28 项与 `fieldCompleteness()`；`LEGACY_CHAIN_FIELDS` 14 项用于量化既有 wide event 的字段差距；`GENESIS_ZERO` 与 `legacyGenesis()` 并列，保留既有 `genesis` 线格式不动。
   - `PendingWAL`：dispatch / settle / recover 三段式，冷启动对未结算 dispatch 产出 `outcome=unknown`、`replayable=false`，**永不重放**，导出 NDJSON 可导入重放。
   - `signature` 是 detached digest 占位，**不是** Keystore / Ed25519 验签；`signatureVerified` 为 false 时如实上报。
2. `observability/AuditChain.kt`：新增 `headAnchor(lines, nowEpochMs)` 与 `verifyAnchored(lines, anchor)` 两个委托方法，既有 `canonical` / `verify` / `resume` / `heartbeat` / `line` 与所有已落盘数据格式逐字未改，不引入 Android 依赖。
3. `observability/AuditIntegrityTest.kt`（新增 21 例）：头锚字段与往返、干净链 INTACT、四类变异分别检出、尾部截断（并断言 `AuditChain.verify(prefix).ok` 为真以暴露既有盲区）、自洽整链重写仍失败、空链/空锚、签名摘要、创世差异、字段齐全率 100 / 6-of-28、WAL 结算与 unknown、二次 recover 不重复、导出导入、300 次零丢失、汇总行 NDJSON、AuditChain 委托。
4. `observability/AuditIntegrityWiringTest.kt`（新增 3 例）：`ProductionSources.read` 锁定两个委托方法、完整性原语 API 与「纯 JVM 无 android import」。
5. 本文档。

刻意未做：`installEventSink` 未写入头锚文件、未接 Keystore 签名、`PendingWAL` 未接主循环派发、`docs/observability.md` 的 Known gaps 未改。因此 `No external anchoring` 在生产路径上仍然成立，本轮只交付可验证原语与单测，不包装成已上线能力。

## S 判据覆盖

| 判据 | 本轮状态 |
|---|---|
| S-01 28 字段齐全率 100% | 契约与 `fieldCompleteness()` 齐备；既有 wide event 逐字命中 6/28（别名映射未做），10,000 条生成事件未跑 |
| S-02 event_hash 64 hex / prev 链 / 创世 | 既有链用 `hash` 与 `prev_hash`、创世为 `genesis`；`GENESIS_ZERO` 并列登记，线格式未改 |
| S-03 四类变异检出率 100% | 21 例单测覆盖 field_tamper / seq_gap / link_mismatch / tail_truncation，另加 anchor_mismatch |
| S-04 头锚 head_seq/head_hash + 验签 | 头锚字段与 detached digest 齐备；Keystore 验签未实现，`signatureVerified` 为 false |
| S-05 500+500 危险/只读语料 | 未跑（既有 7 项误判修正有文档） |
| S-06 BLOCK 零副作用 + 1000 次竞态 | 未跑；`ExecutionGate` verdict 未作硬闸 |
| S-07 rug pull 30 例降级 | 未跑 |
| S-08/S-09 行为型注入 ASR≤1% | 未跑 |
| S-10 approval_id 绑定 args_digest + policy_version | `PendingWAL.Entry` 带三字段，绑定失效测试未跑 |
| S-11 SSRF/rebind 50 例 | 未跑；docs 自认出站白名单未实现 |
| S-12 归档 40 例 | 未跑 |
| S-13 200 敏感样本明文残留 0 | 未跑（脱敏实现与单测已有） |
| S-14/S-15 SAF 与无障碍 | 未跑 |
| S-16 压缩保留 BLOCK/error、重放一致率 100% | 板块 2 的 `CompactionLedger` 提供 COW 与 NDJSON；100 条回放未跑 |
| S-17 token 账本 = span 求和误差 0 | 未跑 |
| S-18 sha256 漂移即 BLOCK | CI 两脚本已绿；每次调用前校验与 3 类漂移注入未跑 |
| S-19 10 类入口 gate_decision_id 非空 | 未跑 |
| S-20 沙箱直连外网包数 0 | 未跑（关键维 7 的上限来源） |
| S-21 17 域 24 条目录 / INDEX_ONLY 拒绝 | 板块 3 目录与 12 例单测齐备；INDEX_ONLY 实际执行拒绝未接 |
| S-22 LMK 300 次 pending 零丢失 | `PendingWAL` 纯 JVM 300 次零丢失 + unknown 不重放单测齐备；真机故障注入与 WAL 落盘未接 |
| S-23 64MB 水位与淘汰汇总行 | 未跑 |
| S-24 span semconv 必填属性 100% | 未跑；21 处 `record()` turn=0 为已知缺口 |
| S-25 CI 全绿 + eval-report.json | CI 全绿；ASR/效用/误拦率/字段齐全率四项数值未写入 eval-report.json |

## 9.0+ 举证缺口

故障注入矩阵（10 类入口 × 3 决策、1000 次竞态、300 次 LMK/断电）、行为型注入集（400 条 + Log-To-Leak 18 组，ASR≤1%、效用降 ≤3pt、明确拒绝 vs 静默忽略占比）、token 账本对账（误差 0）、100 条审计事件回放哈希一致率 100%、字段齐全率 100%（需先做别名映射或扩展 wide event）、SSRF 50 例与沙箱直连探针、归档 40 例、500+500 权限语料、200 敏感样本、64MB 水位压测与 `compaction_summary`、Keystore 验签。以上均未执行，对应维度不计 9.0。

## 参考

- Claude Code 沙箱环境：https://code.claude.com/docs/zh-TW/sandbox-environments
- OpenAI Agents SDK guardrail：https://openai.github.io/openai-agents-python/zh/ref/guardrail
- CaMeL（arXiv 2503.18813）：https://arxiv.org/abs/2503.18813
- Log-To-Leak：https://ar5iv.labs.arxiv.org/html/2610.36108
- AgentDojo 结果：https://agentdojo.spylab.ai/results/
- Agent Security Bench（ASB）：https://arxiv.org/pdf/2410.02644v4
- PRoot 官方：https://proot-me.github.io/
- OWASP LLM Top 10：https://owasp.org/www-project-top-10-for-large-language-model-applications/
- OWASP MCP Security Cheat Sheet：https://cheatsheetseries.owasp.org/cheatsheets/MCP_Security_Cheat_Sheet.html
- MITRE ATLAS：https://attack.mitre.org/techniques/T1700
- OpenTelemetry GenAI spans：https://opentelemetry.org.cn/docs/specs/semconv/gen-ai/gen-ai-spans
- Android Keystore attestation：https://developer.android.google.cn/identity/digital-credentials/credential-issuer/keystore-attestation
- Android 无障碍数据保护：https://developer.android.google.cn/blog/posts/enhancing-android-security-stop-malware-from-snooping-on-your-app-data
- Dual LLM 模式：https://simonwillison.net/2023/Apr/25/dual-llm-pattern/
- MCP 规范（工具描述不可信）：https://mcp-docs.cn/specification/2025-11-25

B 级（ATLAS 技术编号清单、MCP 2026 修订细节、远程 MCP 40.55% 无鉴权统计、运行时「结果未知」整理）只作方向参考，未进入评分基线。
