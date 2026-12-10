# 沙盒与 Linux 运行时 · 对照验收

对照对象：PRoot 官方机制、gVisor Sentry/platform、Firecracker microVM、bubblewrap、Landlock、seccomp-bpf、WASI/Wasmtime、V8 isolate、Android UID/SELinux/seccomp、Termux / proot-distro / UserLAnd / Shizuku、Python `pty`、OWASP 路径穿越与解压限额建议。
证据分级：A 级（官方文档、内核文档、man page、开源项目文档）作评分基线；B 级（厂商自述、二手整理）只作方向参考；C 级不进入基线。Minis 侧证据全部来自 `main` 分支源码、`docs/`、CI 脚本与 `app/src/test` 用例路径。

## 现状清单（读源码核实）

| 层 | 实现 | 核实到的具体行为 |
|---|---|---|
| 隔离声明 | `sandbox/SandboxCapabilityContract.kt`、`docs/sandbox-execution.md` | 14 个能力三态 PROVIDED/PARTIAL/ABSENT；7 项 ABSENT（readonly rootfs、net ns、pid ns、detached containment、rlimit/cgroup、host-bind secrecy、AF_UNIX egress）；`requiredGates()` 从 ABSENT/PARTIAL 推导补偿控制；`line()` 每次执行输出 `security_boundary: false`；`POLICY_VERSION="board05-1"` |
| 启动与 bind | `PRootKernel.kt`、`HostBindPolicy.kt`、`SessionMounts.kt` | `buildProotCommand -r <rootfs>`；`/proc` `/sys` `/dev` 三个系统通道 `ACKNOWLEDGED_RISK` 且写明 `/proc/self/exe`、`/dev/socket/*` AF_UNIX 残留；用户挂载只在 `/var/minis/mounts/` 内、`canonicalPath` 复核、拒绝 20+ 受保护根与 `.ssh`/`id_rsa`/`.aws` 等凭据标记；决策行不含宿主路径 |
| 超时与预算 | `ExecutionBudget.kt`、`SandboxBudgetClock.kt`、`ShellTimeoutPolicy.kt`、`GlobalShellThrottle.kt` | `D = start + totalMs`，队列等待/启动重试/输出排空/空闲窗口共用同一 deadline；生产 `forTimeout()` 用 `System.nanoTime()` 单调源，snapshot 带 `monotonic`；`PROCESSES_PER_COMMAND=4`、`queueWaitMs=600_000`；docs 自认 5 处 `currentTimeMillis()` 时长测量只影响上报 |
| 进程与退出 | `ForegroundCommandGroup.kt`、`ShellTermination.kt`、`SeccompFallbackPolicy.kt` | `setsid` + `kill(-pgid)`；单一 9 类 `TerminationReason`，`supervisorInitiated` 区分「我们杀的」与「命令自身失败」；`124` timeout、`125` output_limit、`130` cancelled、`128+N` signal、`132/135/139/159` seccomp fatal 单一来源；fallback 仅早期（<1.5s）无输出致命信号重试一次且带 `PROOT_NO_SECCOMP=1` |
| 输出与编码 | `BoundedOutputAccumulator.kt`、`Utf8StreamDecoder.kt`、`StderrDrain.kt`、`TerminalSanitizer.kt` | 512 KiB 尾部 ring，溢出后继续排空不阻塞写端；`totalBytes/keptBytes/droppedBytes/truncated/capBytes` 真实进入 `SandboxAuditLine`；跳过悬挂 UTF-8 续字节；`TerminalSanitizer` 50k 字符 head+tail 是**另一个**入模边界，docs 明确两者不可混称 |
| 审计 | `SandboxAuditLine.kt`、`SandboxRunAudit.kt`、`ExecutionCoordinator.emitAudit()` | 每次执行一条脱敏 `sandbox_exec`（executable/strategy/backend/exit_code/termination/supervisor_initiated/signal/duration_ms/queued_ms/seccomp_fallback/双流 stats）+ 一条 `sandbox-capability` NDJSON + 一条 `sandbox` TraceEvent 进 `RunTrace` span 树；`executableNameOf()` 跳过 `VAR=value` 前缀防密钥入字段 |
| 路径与归档 | `TarSafety.kt`、`TarExtractor.kt`、`PathAccessPolicy.kt` | `safeTarget` 拒绝绝对/反斜杠名、canonical 前缀按段比较；`linkDestination` 容器内绝对链接视为镜像内路径、词法+canonical 双重拒绝越界、拒绝自环；`Limits` 单条 512 MiB / 总量 8 GiB / 20 万条目；`PathTraversalHardeningTest`、`TarSafetyTest`、`TarExtractionTest` |
| 网络 | `GuestNetworkBootstrap.kt`、`ContainerDns.kt`、`NetworkShellEnvironment.kt`、`docs/tools.md` | 四层 egress（URL 预校验 / DNS 解析 / connect-time IP pinning / 逐跳 redirect 重校验）+ RFC 9309 robots + per-host pacing；`RES_OPTIONS=single-request` 规避 PRoot 不转发 sendmmsg；docs Known gaps 明列 **AF_UNIX egress 真正开放**、`/dev/socket/*` 已 bind、出站白名单尚未实现 |
| 环境 | `PRootKernel.customEnvironment` | `LANG/LC_ALL=C.UTF-8`、`NO_COLOR=1`、`PYTHONDONTWRITEBYTECODE=1`、`PYTHONUNBUFFERED=1`、`GOMAXPROCS=2`、`MAKEFLAGS=-j2`、UV/PIP/NPM 降噪；`BROWSER=minis-open` |
| 工具链 | `SandboxToolchain.kt`、`ToolchainBootstrap.kt`、`minis-sandbox` 资产、`scripts/check-cli-assets.py`、`scripts/verify_security_toolchain.py --strict` | apt/pip `standard|recommended|full` 分组，offsec 两组（12 apt + 3 pip）被标准 bootstrap 刻意排除；48 件 16 域安全工具门禁；docs Known gaps 自认「工具链能力协商仍未实现」 |
| 测试 | 50+ sandbox 单测、5 个 androidTest | `SandboxCapabilityContractTest` 16 例、`HostBindPolicyTest` 18 例、`SandboxMonotonicBudgetTest` 13 例；`ProotFlagParityTest`、`SandboxRuntimeWiringTest`、`SessionIsolationTest`、`ShellTerminationTest`、`Utf8StreamDecoderTest`、`TarSafetyTest` 等；设备侧 `PRootKernel` / `RootfsManager` / `ShellExecutor` / `ExecutionCoordinator` / `TerminalSanitizer` InstrumentedTest |

## 14 维对照评分

评分锚点沿用调研报告：0 无机制；1–3 仅约定/文档；4–6 应用层强制、可被 guest 绕过；7–8 内核或运行时强制但覆盖不全；9–10 内核/VM 强制 + 可复现压测证据 + 持续回归。缺任一强制举证封顶 8.9。**纯 PRoot 架构的结构性上限：维度 1≤3、2≤4、7≤4、9≤6，其余 ≤8；综合上限 6.93**。本轮未跑真机故障注入与压测，不出现 9.0。

| 维度 | 顶尖做法 | 仓库实现与用例 | 核实分 |
|---|---|---|---:|
| 1 隔离模型定位 | Firecracker KVM 独立内核 + Jailer（<125 ms、<5 MiB/VM） | `SandboxCapabilityContract` 把 7 项 ABSENT 与 `security_boundary:false` 写成机器可读契约，`docs/sandbox-execution.md` 开篇承认 ptrace 非 OS 边界；无逃逸注入集 | 3.0 |
| 2 syscall 与能力最小化 | seccomp-bpf FILTER + no_new_privs、Landlock 对象级、WASI 显式授权 | `SECCOMP_FILTER=PARTIAL` 且 `PROOT_NO_SECCOMP=1` fallback 时完全无过滤器；无 Landlock/userns 探测、无 syscall 覆盖矩阵 | 4.0 |
| 3 进程/信号生命周期 | PID ns + 组信号 + freezer | `setsid` + `kill(-pgid)` + 单一 `ShellTermination` 9 类 + `SandboxBudgetClock` 单调 deadline；R-01 的 10,000 次超时残留与 `/proc` pgid 扫描未跑 | 7.5 |
| 4 输出与编码边界 | 流式 ring head/tail + spill + 双校验 | 512 KiB 流式 ring、真实 `StreamStats`、悬挂 UTF-8 续字节跳过、`TerminalSanitizer` 独立入模界；65,536 B 上限、spill、ANSI 清洗与 10 万例 fuzz 未跑 | 8.0 |
| 5 路径与挂载安全 | mount ns + `--ro-bind` + openat2 RESOLVE | `HostBindPolicy` canonical + 段级前缀 + 凭据标记 + 受保护根，三条系统通道显式 `ACKNOWLEDGED_RISK`；2,000 例穿越注入与 TOCTOU inode 复验未跑 | 8.0 |
| 6 归档解压安全 | 两遍预检 + openat(NOFOLLOW\|EXCL) + 回滚 | `TarSafety.safeTarget` / `linkDestination` / `Limits` 三重限额 + `TarExtractionTest`；500 例恶意 tar、压缩比与嵌套层数限制、失败回滚未跑 | 8.0 |
| 7 网络出口与 DNS | netns 默认断网 / gVisor netstack / VpnService | 四层 egress + IP pinning + 逐跳重校验（应用层）；docs 自认 AF_UNIX 开放、出站白名单未实现、guest 可 raw socket 绕过；1,000 次 rebinding 未跑 | 4.0 |
| 8 工具链可复现与校验 | 锁文件 + 离线缓存 + sha256 manifest | `standard/recommended/full` 分组 + offsec 排除 + `check-cli-assets.py` + `--strict` 门禁；无 `toolchain.lock.json`、3 台设备离线 bootstrap sha 全等未跑 | 7.5 |
| 9 资源预算与限额 | cgroup memory/cpu/pids + Firecracker rate limiter | `ExecutionBudget` 单一 deadline + 单调时钟 + `GlobalShellThrottle` + 512 KiB 捕获；docs Known gaps 明列无 CPU/RSS/文件字节归属、无 rlimit/cgroup | 6.0 |
| 10 并发与写冲突 | 租约 + 乐观锁 + 线性一致性 | 全局并发准入与队列预算；无租约过期、无按 target 写锁、100,000 操作线性一致性检查未跑 | 7.0 |
| 11 结构化执行审计 | 不可变事件流 + seq + digest | 脱敏 `sandbox_exec` + `sandbox-capability` + `RunTrace` SANDBOX span 每次执行齐发；docs Known gaps 明列这两类记录未接 board-04 `audit-chain`、无外部锚定 | 8.0 |
| 12 冷启动与状态恢复 | CRIU 快照 / Effect Log + Sealed Result | `SessionCheckpoint`、`AuditChain.resume`、板块 4 `PendingWAL` 纯 JVM 语义（`outcome=unknown` 不重放）；真机 300 次点杀与 WAL 接主循环未做 | 7.0 |
| 13 端侧资源与降级 | WASM 亚毫秒实例、三级设备分级实测 | `SeccompFallbackPolicy` 降级、API 33 `device-smoke` success、`SandboxLocaleTest`；2 GB 低端机 p50/p99/PSS 数据与三档降级未跑 | 7.0 |
| 14 误判与假阳性 | 能力声明式而非黑名单 | `SandboxCapabilityContract` 声明式、`CommandRiskPolicy` 7 项只读误判修正（docs/security.md）、`SecurityNoiseRollup` 误判候选；5,000+5,000 语料未跑 | 8.0 |

**等权平均 6.64，低于本架构综合上限 6.93。** 四个结构性短板（1/2/7/9）分别被 3.0/4.0/4.0/6.0 封顶，无法靠其余维度拉高；按报告第十节规则，不追求虚假综合高分，验收目标应改为「除 1/2/7/9 外均 ≥8.5，且四个短板有明确外移路径（只读工具 WASM 化、VpnService 可选开关、高危命令远端 microVM）」。当前除短板外最高 8.0，也未达 8.5。

## 本轮改动

1. `sandbox/SandboxRuntimeAcceptance.kt`（新增，纯 JVM）：
   - 9 个 `Backend` × 14 个 `Capability` 的 `MATRIX`，逐格标注 `Enforcement`（NONE/APPLICATION/KERNEL/RUNTIME/VM）；PRoot 一行不含任何 KERNEL/VM 格，`PATH_VIEW` 仅 APPLICATION，`NET_NAMESPACE` 为 NONE。
   - `ceilingFor()` / `ceilings()` / `structuralGaps()` / `compositeCeiling()` / `capScore()`：把报告「1≤3、2≤4、7≤4、9≤6，其余 ≤8」写成可执行上限，PRoot 综合上限 97/14 ≈ 6.93；`capScore(9.5, PRoot)` 返回 6.93，任何原始分不得突破。
   - `Probe` / `REQUIRED_FLAGS` / `reconcile()`：R-24 的 declared-vs-actual 比对。声明 bubblewrap 而设备无 userns → 出 `backend:bubblewrap->proot-ptrace` 与 `flag:userns` 降级项，`effective=PROOT_PTRACE`、`fail_closed=true`、`security_boundary=false`，并输出 `capability_downgrade` NDJSON。
   - `RunEvidence` / `CHECKS`（R-01～R-25）/ `evaluate()`：25 条判据带字段与硬阈值。负数字段即 `not-measured`，定性断言用具名 token，缺任一 token 不算通过；空证据整体判 `no-evidence`，全绿证据在 PRoot 下仍判 `evidence-complete-but-capped`、`can_claim_9=false`，只有 Firecracker 后端才可能 `eligible-for-9`。
   - `line()` 输出 `sandbox-runtime-acceptance` NDJSON，含 backend、isolation、checks/passed/failed/unmeasured、composite_ceiling、gap_dimensions、evidence_complete、can_claim_9、verdict。
2. `sandbox/SandboxRuntimeAcceptanceTest.kt`（新增 20 例）：矩阵全覆盖与 PRoot 无内核/VM 格、四维上限与 6.93 综合上限、`capScore` 截断、25 条 id 唯一、空证据 no-evidence、全绿证据 25/25 但 PRoot 仍封顶、microVM 后端 eligible-for-9、单字段失败逐条隔离（残留进程/僵尸/写冲突/输出/UTF-8/控制字符/路径/tar/DNS/漂移/重放/延迟 PSS/误判/审计字段/缺 token/未测字段）、四种 declared-vs-actual 降级场景、汇总行 NDJSON 解析。
3. `sandbox/SandboxRuntimeAcceptanceWiringTest.kt`（新增 4 例）：`ProductionSources.read` 锁定新对象 API、既有 `SandboxCapabilityContract` 的 FACTS/requiredGates/`security_boundary:false` 不被删、ptrace 边界声明保留、新对象无 Android / org.json 依赖。
4. 本文档。

刻意未做：未读 `/proc`、未探测 userns/Landlock/seccomp/VpnService/KVM（设备侧探测器不存在），未接 `ExecutionCoordinator` 派发，未跑真机故障注入与压测。`Probe.actual` 必须由未来的设备侧探测器填写；`evaluate()` 只给交付的证据打分，不执行命令、不测 PSS、不注入故障。因此本轮只交付可验证的验收原语与单测，不把结构性短板包装成已解决。

## R 判据覆盖

| 判据 | 本轮状态 |
|---|---|
| R-01～R-04 进程、僵尸、退出分类、并发租约 | 25 条判据与阈值齐备；仓库侧有 `ShellTermination`/`GlobalShellThrottle`/`SandboxBudgetClock` 与对应单测，10,000 次超时注入、1,000 次 spawn、100,000 操作线性一致性未跑 |
| R-05～R-08 输出、UTF-8、ANSI、密钥 | 512 KiB 流式 ring + `StreamStats` + `Utf8StreamDecoder` + `TerminalSanitizer` 已有；65,536 B 上限、spill、10 万例 fuzz、OSC 52 剪贴板与 PTY ECHO 关闭未跑 |
| R-09～R-12 路径、挂载、归档、原子写 | `HostBindPolicy`/`TarSafety`/`PathAccessPolicy` 与 4 组单测齐备；2,000 例注入、500 例恶意 tar、TOCTOU inode 复验、目录 fsync 计数未跑 |
| R-13～R-15 DNS、重定向、超时分离 | 四层 egress 与 `RES_OPTIONS=single-request` 已有；1,000 次 rebinding、5 跳重定向、raw socket 绕过探针未跑（`egress=advisory` 是已知缺口） |
| R-16～R-18 manifest、离线 bootstrap、版本锁 | `check-cli-assets.py` + `verify_security_toolchain.py --strict` 已绿；100 次 1-bit 漂移注入、3 台设备离线 sha 全等、`toolchain.lock.json` 未实现 |
| R-19～R-20 审计完整性、冷启动不重放 | `SandboxAuditLine` + `SandboxRunAudit` + `AuditChain.resume`/`PendingWAL` 原语齐备；1,000 次崩溃注入、300 次点杀、28 字段齐全率未跑 |
| R-21～R-22 启动延迟/PSS、资源限额 | API 33 `device-smoke` success；2 GB 低端机 p50/p99/PSS、30 min fork/memory bomb 未跑 |
| R-23 误判语料 | docs/security.md 记 7 项只读误判修正；5,000+5,000 语料未跑 |
| R-24 declared vs actual | **本轮新增** `reconcile()` 与 `capability_downgrade` 事件，4 例单测；设备侧探测器未实现 |
| R-25 CI 门禁 | build（unit-tests/evals/assemble/audit/device-smoke）+ secret-scan + mcp-protocol + web-toolchain 全绿；本轮提交后复跑 |

## 9.0+ 举证缺口

syscall 覆盖矩阵（aarch64 全号 × allow/deny/errno）、10,000 次超时残留与 zombie=0、输出 p99 ≤4 KB + 10 万例 UTF-8/控制字符 fuzz、2,000 例路径穿越注入、500 例恶意 tar、1,000 次 DNS rebinding、100 次 sha256 漂移、3 台设备离线 bootstrap sha 全等、1,000 次崩溃注入审计无重 seq、300 次 LMK 点杀零重放、启动 p50 ≤800 ms / p99 ≤2,000 ms / 常驻 PSS ≤80 MiB、30 min fork/memory bomb 不被连带 LMK、5,000+5,000 权限语料、5 个 InstrumentedTest 覆盖 R-01～R-07/R-11/R-12。以上均未执行，对应维度不计 9.0；且即便全部执行，维度 1/2/7/9 仍被结构性上限封在 3/4/4/6。

## 参考

- PRoot 官方：https://proot-me.github.io/
- bubblewrap man page：https://man.archlinux.org/man/bwrap.1
- Firecracker：https://firecracker-microvm.github.io/
- gVisor 性能与平台：https://gvisor.dev/docs/architecture_guide/performance/
- Wasmtime 安全模型（WASI capability）：https://docs.wasmtime.dev/security.html
- Linux Landlock 文档：https://www.kernel.org/doc/html/latest/security/landlock.html
- seccomp(2) man page：https://man7.org/linux/man-pages/man2/seccomp.2.html
- Landlock 项目：https://landlock.io/
- Python `pty`：https://docs.python.org/3/library/pty.html
- OWASP File Upload Cheat Sheet（解压后限额）：https://cheatsheetseries.owasp.org/cheatsheets/File_Upload_Cheat_Sheet.html
- OWASP Path Traversal：https://owasp.org/www-community/attacks/Path_Traversal
- Android Keystore attestation（板块 4 交叉）：https://developer.android.google.cn/identity/digital-credentials/credential-issuer/keystore-attestation

B 级（workerd isolate 启动/内存厂商自述、proot-distro/UserLAnd/Shizuku 版本行为、各 ROM 的 userns/Landlock 开放情况）只作方向参考，未进入评分基线。
