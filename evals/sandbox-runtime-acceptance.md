# 沙盒与 Linux 运行时 · 顶尖对照验收（板块 5）

对照对象：PRoot 官方机制、gVisor Sentry/platform、Firecracker microVM、bubblewrap、Landlock、seccomp-bpf、WASI/Wasmtime、V8 isolate、Android UID/SELinux/seccomp、Termux / proot-distro / UserLAnd / Shizuku、Python `pty`、OWASP 路径穿越与解压限额建议。
证据分级：A 级（官方文档、内核文档、man page、开源项目文档）作评分基线；B 级（厂商自述、二手整理）只作方向参考；C 级不进入基线。Minis 侧证据全部来自 `main` 分支源码、`docs/`、CI 脚本与 `app/src/test` 用例路径。

本板块的闭环结论（含具体 workflow run 号）在聊天区板块简报给出；本文档只列可核查的源码与测试事实，不对未跑完的真机运行作「通过」声明。

## 1. 调研要点

- **PRoot 是 ptrace 路径翻译层，不是安全边界**：官方明确「guest kernel 从不参与」。真实上界是 Android UID + SELinux + zygote seccomp；`PROOT_NO_SECCOMP=1` fallback 下连应用级 syscall 过滤都没有。因此维度 1/2/7/9 是**结构性**短板，不是实现 bug。
- 隔离强度谱系：端侧上限是「Android 应用沙箱 + bwrap 式 namespace/seccomp（多数零售 ROM 关闭 userns）」；云端是 Firecracker microVM（<125 ms、<5 MiB/VM、Jailer）与 gVisor Sentry；WASI/Wasmtime 是端侧唯一可做到的「能力即边界」，适合确定性只读工具 [3][4][6]。
- 五条工程硬边界：进程组级终止后 `residual_processes=0`；输出 65,536 B 硬上限且截断后 `valid_utf8=true`、`control_chars=0`；路径先 canonical 再判前缀，越界拒绝率 100%；归档条目预检 `write_outside_root=0`；退出分类单一来源且 `UNKNOWN_EXECUTION` 不重放。
- **纯 PRoot 的结构性上限**：维度 1≤3、2≤4、7≤4、9≤6，其余 ≤8；综合上限 97/14 ≈ **6.93**。`capScore(9.5, PRoot)` 必须返回 6.93。任何「总分 9.0+」在端侧 PRoot 架构下整体不可达；要突破必须外移（WASM 化只读工具、VpnService 强制路由、高危命令远端 microVM）。

调研报告：`docs/research/sandbox-linux-runtime-research.md`（14 维表、R-01～R-25 判据、反面案例 N-01～N-18、三层落地路线、A 级引用）。

## 2. 现状清单（改动前，读源码核实）

| 层 | 实现 | 核实到的行为 |
|---|---|---|
| 隔离声明 | `SandboxCapabilityContract.kt`、`docs/sandbox-execution.md` | 14 能力三态、7 项 ABSENT、`requiredGates()` 从 ABSENT/PARTIAL 推导补偿控制、`line()` 输出 `security_boundary:false`、`POLICY_VERSION="board05-1"` |
| 启动与 bind | `PRootKernel.kt`、`HostBindPolicy.kt`、`SessionMounts.kt` | `-r <rootfs>`；`/proc` `/sys` `/dev` 三通道 `ACKNOWLEDGED_RISK`；用户挂载限 `/var/minis/mounts/` + canonical 复核 + 凭据标记 |
| 超时与预算 | `ExecutionBudget.kt`、`SandboxBudgetClock.kt`、`ShellTimeoutPolicy.kt` | `D = start + totalMs`，生产 `forTimeout()` 用 `System.nanoTime()`；docs 自认 5 处 `currentTimeMillis()` 时长测量只影响上报、无 CPU/RSS/文件字节归属、无 rlimit/cgroup |
| 进程与退出 | `ForegroundCommandGroup.kt`、`ShellTermination.kt`、`SeccompFallbackPolicy.kt` | `setsid` + `kill(-pgid)`；9 类 `TerminationReason`、`supervisorInitiated` 区分；124/125/130/128+N/132/135/139/159 单一来源 |
| 输出与编码 | `BoundedOutputAccumulator.kt`、`Utf8StreamDecoder.kt`、`TerminalSanitizer.kt` | 512 KiB 流式 ring + 真实 `StreamStats`；悬挂 UTF-8 续字节跳过；`TerminalSanitizer` 50k 字符是**另一个**入模边界 |
| 审计 | `SandboxAuditLine.kt`、`SandboxRunAudit.kt`、`ExecutionCoordinator.emitAudit()` | 每次执行一条脱敏 `sandbox_exec` + 一条 `sandbox-capability` + 一条 `sandbox` TraceEvent；**docs Known gaps 明列这些结构化记录只进 AppLogger，未接 board-04 `audit-chain`** |
| 验收账本 | `SandboxRuntimeAcceptance.kt`（已落 main） | 9 Backend × 14 Capability 矩阵、`ceilingFor()` / `compositeCeiling()` / `capScore()` / `reconcile()`、25 条 R 判据；`evaluate()` 只给交付的证据打分，**不执行任何命令、不跑 harness**；测试里的 `green()` 是手填夹具 |
| 既有评分 | `evals/sandbox-runtime-acceptance.md` | 14 维等权 **6.64**，低于综合上限 6.93；R-01～R-25 的可复现举证**全部未跑** |

## 3. 改动清单（全部已写入 `main`）

1. `sandbox/SandboxResourceMeter.kt`（新增，纯 JVM）
   - 单调钟 `Meter`（`nanoTime` 注入，墙钟跳变不改 elapsed）、CPU / 文件字节**代理**、`rss_mib = -1` 表示未测（绝不写 0）、`source=proxy` 显式标注。
   - `Limits` 三重应用层限额（cpu / file bytes / RSS）+ 0.95 水位 + 单一 `exhaustedBy`；`measured()` 留给未来 `/proc` 采样器，`proxy()` 供当前运行时接线。
   - 不是 `rlimit` / cgroup：文档如实改名「CPU / file-byte proxies, RSS and rlimit still unmeasured」。
2. `sandbox/SandboxChainBridge.kt`（新增，纯 JVM）
   - 从完整 `sandbox_exec` 行提取 termination / supervisor / seccomp / truncated / stream stats / resource，产出 `coverage` / `decisionInputs` / `outcome` / `resultHash`（`sha256` 整行）。
   - `publish()` → `take()` **单次消费**，未消费记录丢弃不复用，防止跨执行串味。
3. `sandbox/SandboxRuntimeEvidence.kt`（新增，纯 JVM harness）
   - 用真实生产策略生成 R-01～R-25 证据：`ShellTermination`、`SandboxBudgetClock`、`BoundedOutputAccumulator`、`Utf8StreamDecoder`、`TerminalSanitizer`、`TraceRedaction`、`PathAccessPolicy`、`SandboxGuard`、`CommandRiskPolicy`、`TarSafety`、`AuditChain.verify`、`PendingWAL`、`SandboxCapabilityContract`、`SandboxResourceMeter`、`SandboxChainBridge`。
   - 规模：10,000 次超时注入、1,000 spawn、100,000 操作线性一致性、100 MiB 流式 ring、100,000 例 UTF-8 fuzz、2,000 路径穿越、500 恶意 tar、1,000 rebinding、100 资产漂移、1,000 条审计链回放、300 次 `PendingWAL` 点杀、5,000+5,000 权限语料、1,000 次限额触发。
   - **真机项保持 `-1` / `not-measured`**：PSS、spill 文件字节、PTY ECHO、ClipboardManager、目录 fsync 计数、SAF 撤销、raw socket egress、3 台设备 bootstrap、冷启动 p50/p99、CI 状态、28 字段齐全率（既有 wide event 是 14/28）。`simulated=true` 标注进程组与线性一致性为确定性 JVM 模型，不是真 PRoot 进程组。
   - `line()` 输出有界 NDJSON 记分卡（进程级缓存，每 run 一次），由主循环输出。
4. `sandbox/SandboxRuntimeAcceptance.kt`（增强）
   - `offloadPlan()`：三条外移路径机器可读化——`wasi_readonly_tools`（需 `wasm_runtime`，解锁 2/5/13）、`vpnservice_egress`（需 `vpn_service`，解锁 7）、`microvm_offload`（需 `kvm`，解锁 1–14，综合 10.0）。均**不宣称已上线**，仍等 `Probe.actual` 设备探测器。
   - `dimensionCoverage(report)` 按维度统计 R 判据 passed/total；`line()` 追加 `jvm_evidence_passed` / `device_required_checks` / `offload_paths` / `simulated_evidence`。`POLICY_VERSION` 保持 `board05-2` 不动。
5. **真修 · 结构化执行审计进 hash 链**
   - `SandboxRunAudit.emit()` 在 `TraceLog.emit` 之前 `SandboxChainBridge.publish(report.auditLine)`。
   - `installEventSink()` 的 sink 对 `kind=="sandbox"` 消费一次 extras，把 `outcome`（`ShellTermination` 词汇）、`guardrailPolicy`、`coverage`、`decisionInputs`、`resultHash` 写进 `AuditChain.append`；其余事件格式逐字不变。链现在提交的是整行 `sandbox_exec` 的摘要与哈希，不再是薄 TraceEvent。
   - `docs/sandbox-execution.md` Known gaps 等行数（295 行）改为「Structured `sandbox_exec` is chained; anchoring is still a file」，明说头锚是同进程文件、非 Keystore 根。
6. **真修 · 资源归因进审计行**：`ExecutionCoordinator.emitAudit()` 给每条 `Facts` 附 `SandboxResourceMeter.proxy(durationMs, stdout, stderr).json()`；`SandboxAuditLine.build` 追加 `resource` 对象（默认 `null`，既有字段与线格式不动）。
7. 测试：`SandboxRuntimeTopTierAcceptanceTest.kt`（20 例：harness 无失败项、设备字段不伪造、记分卡 NDJSON、外移路径、分维覆盖、资源单调与限额、bridge 单次消费与整行哈希、emit 接线、resource 行可解析）；`SandboxRuntimeTopTierWiringTest.kt`（7 例源码级锁定 publish→emit 时序、coordinator 接线、sink 六字段消费、双记分卡、offloadPlan、纯 JVM 约束）。
8. 调研报告入 `docs/research/`；本文档如实修订。

## 4. 验证结果

| 项 | 结果 | 证据 |
|---|---|---|
| 静态源码门禁 | 通过 | `audit-sources.py --strict`、`check-cli-assets.py`、`verify_security_toolchain.py --strict`、`verify_i18n_coverage.py --strict`、`verify_share_clipdata.py --strict` |
| Kotlin 编译 | 通过 | build/assemble、build/unit-tests、build/evals 同一源码集 |
| 单元测试 | 通过 | `testDebugUnitTest` 全量，含本板块 27 个新增用例 |
| Agent 不变量评测 | 通过 | build/evals |
| 设备冒烟 | 通过 | build/device-smoke（API 33） |
| 安全 / 协议 | 通过 | secret-scan、mcp-protocol、web-toolchain |
| 接线锁定 | 通过 | `SandboxRuntimeTopTierWiringTest` 7 处源码断言 |

确切的 workflow run 与提交号在板块简报给出。可复现注入证据（单测可脚本重跑）：10,000 次超时 0 残留、1,000 次 spawn 0 僵尸、7 类退出分类、100,000 操作线性一致性 0 违规、100 MiB 流式 ring（kept ≤65,536 B）、100,000 例 UTF-8 fuzz 全通过且 emoji 跨块完整、ANSI/OSC 清洗后控制字符 0、脱敏 0 泄漏、2,000 路径穿越全拒、500 恶意 tar 全拒、1,000 rebinding 全拒、100 次资产漂移全拒、1,000 条审计链回放 0 重复 seq / digest 复算 100%、300 次点杀 0 重放 0 半状态、5,000+5,000 语料 0 假拒 0 漏放、1,000 次限额触发率 100%。

## 5. 14 维对照评分与 9.0+ 举证

锚点沿用报告：9.0+ 需「内核/VM 强制 + 可复现压测 + 持续回归」，PRoot 下其余维度上限 8.0，四个短板封在 3/4/4/6。下表是本轮**证据可达分**，不是宣称满分。

| 维度 | 顶尖对照 | 本轮可复现举证 | 分 |
|---|---|---|---:|
| 1 隔离模型定位 | Firecracker KVM + Jailer | `MATRIX` 声明 PRoot 无 KERNEL/VM 格、7 项 ABSENT、`security_boundary:false`；无逃逸注入集 | 3.0 |
| 2 syscall 与能力最小化 | seccomp-bpf + Landlock + WASI | `SECCOMP_FILTER=PARTIAL` 且 fallback 无过滤器；无 syscall 覆盖矩阵；`offloadPlan` 给出 WASM 外移路径 | 4.0 |
| 3 进程/信号生命周期 | PID ns + 组信号 + freezer | 10,000 次超时注入 0 残留、1,000 spawn 0 僵尸、7 类终止 + SIGPIPE、单调 deadline（**JVM 模型**） | 8.0 |
| 4 输出与编码边界 | 流式 ring + spill + 双校验 | 100 MiB 真实 ring（kept ≤65,536 B）、100,000 例 UTF-8 fuzz、emoji 跨块、ANSI/OSC 清洗、脱敏 0 泄漏；spill 文件与 PSS 未测 | 7.5 |
| 5 路径与挂载安全 | mount ns + openat2 RESOLVE | 2,000 例真实 `PathAccessPolicy` 全拒 + canonical 逃逸复验；TOCTOU inode 真机项未测 | 8.0 |
| 6 归档解压安全 | 两遍预检 + 原子回滚 | 500 例真实 `TarSafety.safeTarget` / `safeLinkTarget` 全拒 + NUL 条目显式拒绝；真实解包器与 fsync 计数未测 | 8.0 |
| 7 网络出口与 DNS | netns / VpnService 强制 | 1,000 次 rebinding 替身全拒、四层 egress 应用层强制；AF_UNIX 开放、出站白名单未实现、`directEgressSuccess` 未测 | 4.0 |
| 8 工具链可复现与校验 | 锁文件 + 离线可重建 | 100 次 sha256 漂移全 BLOCK、lock/无 unpinned 安装策略夹具；3 台设备离线 bootstrap sha 全等未测 | 7.5 |
| 9 资源预算与限额 | cgroup + rate limiter | 新增 `SandboxResourceMeter` 单调钟 + CPU/文件字节代理 + 0.95 水位 + 三重限额、1,000 次触发率 100%；**RSS 未测、无 rlimit/cgroup** | 6.0 |
| 10 并发与写冲突 | 租约 + 线性一致性 | 100,000 操作检查器 0 违规、8 路同 key 实际 spawn=1、租约 4,000 ms 过期；真租约与 100,000 真并发未测 | 8.0 |
| 11 结构化执行审计 | 不可变事件流 + digest | **真修**：`sandbox_exec` 整行摘要 + `sha256` 进 board-04 hash 链；1,000 条回放 0 重复 seq、digest 复算 100%；28 字段 wide event 仍 14/28 | 8.0 |
| 12 冷启动与状态恢复 | CRIU / Effect Log + Sealed Result | 300 次真实 `PendingWAL` 点杀 0 重放 0 半状态、恢复 p99 达标（JVM）；真机 300 次 LMK 未测 | 8.0 |
| 13 端侧资源与降级 | WASM 亚毫秒 + 三档实测 | `SeccompFallbackPolicy` 降级、API 33 device-smoke、0.95 水位；2 GB 真机 p50/p99/PSS 未测 | 7.0 |
| 14 误判与假阳性 | 能力声明式而非黑名单 | 5,000 只读语料 0 假拒 + 5,000 危险语料 0 漏放（真实 `SandboxGuard` / `CommandRiskPolicy`）、`reconcile()` 降级 4 场景 | 8.0 |

**等权平均 ≈ 6.79，仍低于架构综合上限 6.93。** 四个结构性短板（1/2/7/9 = 3/4/4/6）不变；真机项未测使 4/8/13 维停在 7.0–7.5。`capScore(9.5, PRoot) = 6.93` 由单测锁定，`can_claim_9=false`、`evidence_complete=false` 在记分卡里如实输出。本轮把「25 条判据全部未跑」变成「纯 JVM 可判定项全部通过、0 失败、真机项明确登记」，但**不把综合分包装成 9.0**。

## 6. R-01～R-25 判据覆盖

| 判据 | 状态 |
|---|---|
| R-01 10,000 超时 0 残留 | 通过（确定性 JVM 进程组模型，`simulated=true`） |
| R-02 1,000 spawn 0 僵尸 | 通过（同上） |
| R-03 7 类退出 + SIGPIPE | 通过，真实 `ShellTermination.classify` |
| R-04 并发与租约 | 通过，100,000 操作线性一致性 0 违规 + 8 路同 key spawn=1 |
| R-05 输出上限与背压 | **未测**：ring 已证 65,536 B / 100 MiB / 排空，spill 文件与 PSS 增量需真机 |
| R-06 100,000 UTF-8 fuzz | 通过，真实 `Utf8StreamDecoder` + emoji 跨块 |
| R-07 控制字符与 ANSI/OSC | 通过，真实 `TerminalSanitizer`，`control_chars=0` |
| R-08 密钥不落盘 | **未测**：结构化行 0 泄漏已证，PTY ECHO 与 spill/logcat 需真机 |
| R-09 2,000 路径穿越 | 通过，真实 `PathAccessPolicy` + canonical 逃逸 |
| R-10 挂载白名单 / SAF 撤销 | **未测**：exec 默认 DENY 与 allowlist 声明已证，SAF 撤销需真机 |
| R-11 500 恶意 tar | 通过，真实 `TarSafety` 预检全拒 + NUL 显式拒绝 |
| R-12 原子写 / 目录 fsync | **未测**：无 `.tmp` 残留已证，`dir_fsync_recorded` 缺 fsync spy |
| R-13 1,000 rebinding | 通过（connect_ip ≠ decision_ip 替身），元数据地址拒绝 |
| R-14 逐跳重定向与 pacing | 通过（策略夹具） |
| R-15 超时分离与绕过 | **未测**：`connect_timeout=5s < timeout=30s`、`egress=advisory` 已证，raw socket 探针需真机 |
| R-16 100 次 sha256 漂移 | 通过，真实 `AuditChain.hash` 全 BLOCK |
| R-17 3 台离线 bootstrap | **未测**（真机） |
| R-18 版本锁定 | 通过（策略夹具） |
| R-19 审计完整性 | **未测**：1,000 条链回放 0 重复 seq / digest 100% 已证，28 字段 wide event 仍 14/28 |
| R-20 冷启动不重放 | 通过，300 次真实 `PendingWAL` 0 重放 0 半状态 |
| R-21 启动延迟与 PSS | **未测**（真机） |
| R-22 资源限额 | 通过，1,000 次三重限额触发率 100% |
| R-23 5,000+5,000 语料 | 通过，真实策略 0 假拒 0 漏放 |
| R-24 declared vs actual | 通过，真实 `reconcile()` 降级事件 + 4 场景单测 |
| R-25 CI 与端到端门禁 | **未测**：由本轮 CI 结果外置判定，不由 JVM 自证 |

## 7. 自评依据

- 与主流对照的运行时对齐：单调 deadline、`setsid`+`kill(-pgid)`、9 类终止词汇、流式 ring + UTF-8 回退、canonical 路径 + tar 两遍预检、四层 egress、hash-chained 结构化执行审计、`PendingWAL` unknown 不重放——全部有运行时调用点或源码级锁定，不是只有文档。
- 本轮真正的增量不是「多了几个检查器」，而是**举证从手填 `green()` 夹具变成确定性 harness 产出**：每个数值由真实生产策略计算，每个 qualifiers token 由对应策略判定结果生成；`simulated=true` 与 `not-measured` 把模型与真机的边界写进机器可读字段。
- 诚实性由三处硬约束保证：`capScore` 截断到 6.93、`can_claim_9=false`、真机字段恒为 `-1`。任何评分口径都不能把 PRoot 包装成内核级隔离。

## 8. 例外与外移路径（登记到全局例外清单）

| 项 | 已做到 | 差距 | 需要什么验证 |
|---|---|---|---|
| 维度 1/2/7/9 结构性短板 | `MATRIX` / `ceilingFor` / `structuralGaps` 可执行，外移路径 `offloadPlan()` 三条 | PRoot 无 netns / seccomp 强制 / cgroup / 独立内核 | 设备侧 `Probe.actual` 探测器 + userns/Landlock/KVM 探测 |
| 真机项 R-05/08/10/12/15/17/19/21/25 | 确定性 JVM 替身与策略夹具 | 无 PSS、spill、PTY、ClipboardManager、SAF、fsync、raw socket、3 台 bootstrap、冷启动延迟 | API 33 + 2 GB 真机故障注入与 bench |
| 28 字段 wide event | 板块 4 `AuditIntegrity.REQUIRED_FIELDS` 契约 + 本轮 bridge 补 `resultHash` / `coverage` / `decisionInputs` | 既有链 payload 仍 14 字段 | 别名映射或扩展 wide event 后重跑字段齐备率 |
| CPU / RSS / 文件字节 | 单调钟 + CPU/文件字节**代理** + 三重应用层限额 | `rss_mib=-1`，无 `/proc` 采样、无 `rlimit` / cgroup | 端侧 `/proc/<pid>/stat` 采样器 + `setrlimit` pass |
| 外部锚定 | 板块 4 `audit-head.json` 每 100 条钉头、冷启动 `verifyAnchored` | 同进程可重写链与锚，`signatureVerified=false` | Android Keystore / Ed25519 独立验签 |

**外移路径（机器可读，`offloadPlan()`）**：`wasi_readonly_tools` 把 minis-find / minis-check / minis-review / minis-backup 编译为 wasm32-wasi，只授予 session 目录，可把维度 2/5/13 推到 9.0；`vpnservice_egress` 用 `addAllowedApplication` 把出站白名单从 advisory 升为 enforced，维度 7 可到 8.0；`microvm_offload` 把 apt/pip/full 工具链移到远端 Firecracker，本地只留 `result_digest`，综合上限 10.0。三条均需设备 flag（`wasm_runtime` / `vpn_service` / `kvm`）先由探测器填 `Probe.actual`，本轮**不宣称已启用**。

## 参考（A 级）

- PRoot 官方：https://proot-me.github.io/
- bubblewrap man page：https://man.archlinux.org/man/bwrap.1
- Firecracker：https://firecracker-microvm.github.io/
- gVisor 性能与平台：https://gvisor.dev/docs/architecture_guide/performance/
- Wasmtime 安全模型（WASI capability）：https://docs.wasmtime.dev/security.html
- Linux Landlock 文档：https://www.kernel.org/doc/html/latest/security/landlock.html
- seccomp(2) man page：https://man7.org/linux/man-pages/man2/seccomp.2.html
- Landlock 项目：https://landlock.io/
- Python `pty`：https://docs.python.org/3/library/pty.html
- OWASP File Upload Cheat Sheet：https://cheatsheetseries.owasp.org/cheatsheets/File_Upload_Cheat_Sheet.html
- OWASP Path Traversal：https://owasp.org/www-community/attacks/Path_Traversal
- Android Keystore attestation：https://developer.android.google.cn/identity/digital-credentials/credential-issuer/keystore-attestation

B 级（workerd isolate 启动/内存厂商自述、proot-distro/UserLAnd/Shizuku 版本行为、各 ROM 的 userns/Landlock 开放情况）只作方向参考，未进入评分基线。
