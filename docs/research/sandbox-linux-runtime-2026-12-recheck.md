# 沙盒与 Linux 运行时复核调研（2026-12-11）

本轮复核 2025–2026 年移动端 Agent 沙盒/Linux 运行时实现，对照 `ezuoju2-maker/Minis-Agent` 板块 5。仓库已有 `docs/research/sandbox-linux-runtime-research.md`（14 维表、R-01～R-25、反面案例 N-01～N-18）与 `evals/sandbox-runtime-acceptance.md`（两轮闭环，14 维等权平均 6.79、`can_claim_9=false`）。本文补的是**运行时不空转、不挂死、不丢结果**这一侧：用户对本项目的总体硬要求是策略不要设得太死、避免正常命令被误判或误拦导致任务效率下降、做精准化判断与降级而非一刀切阻断；能力缺失要降级而不是把工具判成危险。事实与工程判断分列；无法确认处标注「未找到公开资料」。

## 1. 证据分级与口径

A 级：官方文档、官方仓库源码、已合并的 PR 与规范（PRoot 手册、Android W^X / SELinux 文档、bubblewrap / gVisor / Landlock 官方文档、OTel GenAI wide event、MCP 规范）。B 级：第三方对官方源码的结构化解读（Termux / proot-distro 实践、托管运行时超时状态机、社区打包产物逆向）。C 级：社区实测、issue 复现与基准纪要（含本仓库 issue #358 的报告摘要）。

与板块 1–4 一致，本轮**逐文件读取了 `main` 的 `ShellTimeoutPolicy.kt`、`ExecutionCoordinator.kt`、`PersistentShell.kt`、`FreshProcessShell.kt`、`BoundedOutputAccumulator.kt`、`TerminalSanitizer.kt`、`ShellTermination.kt`、`SandboxCapabilityContract.kt`、`SandboxBudgetClock.kt`、`SandboxRuntimeProbe.kt` 与生产接线**，因此「现状清单」是源码事实。误判结论另用可重跑的 Python 复刻脚本量化，不靠推测。

## 2. PRoot 与 Android 13 的硬边界（A/B/C）

PRoot 是 ptrace 路径翻译层，`-0` 只是假装成 root（`chown` 直接返回成功），**只防误操作，不防逃逸**；真实上界是 Android app UID + SELinux + zygote seccomp。Android 13 特有约束：W^X 不允许从 `filesDir` 直接执行二进制，必须把 loader 放 `nativeLibraryDir`；应用数据分区不支持硬链接，需 `--link2symlink`；`/proc` 部分伪文件读不到；Android 12+ Phantom Process Killer 在某 UID 后台子进程超过约 32 个时直接 SIGKILL。这些失败都应归为「能力不可用」，不能判成「命令危险」——与本板块硬要求直接对应[B/C]。

隔离方案对照：bubblewrap 需非特权 user namespace，gVisor systrap 需 `SECCOMP_RET_TRAP` + `CAP_SYS_PTRACE`，Firecracker 需 `/dev/kvm`，containerd/Docker 需 namespace + cgroup + overlayfs；Android 13 无 root 单 APK 下全部放弃，也不做 gVisor JNI。Landlock / seccomp-bpf 只能做「探测成功才叠加」的可选层，不能作为正确性依赖[A/B][工程判断]。结论：本板块 14 维评分 6.79、架构上限 6.93、`can_claim_9=false` 的结构性判断不因本轮改动而改变。

## 3. 运行时不空转：#358 与进程回收

issue #358（2026-09-15）现象：180s 超时后该会话后续每条 `shell_execute` 都挂死，只有新建会话能恢复；报告者判断是进程组没杀或输出管道没关闭，导致每会话队列锁不释放。页面显示 2026-11-12 有提交引用该 issue，**是否彻底修复未能核实**，需真机按原步骤复现[C]。建议修法：每条命令独立进程组（`setsid`），超时按 SIGINT → SIGTERM → `kill(-pgid, SIGKILL)` → 杀 PRoot 主进程触发 `--kill-on-exit` → 关 fd → `waitpid` → `finally` 释放锁。

逐文件核实 `main`：`PersistentShell.executeCommand` 超时后写 `killGroupCommand(pgid)`，`ForegroundCommandGroup.shellIsReusableAfterTimeout()` 恒为 `false`，随后 `stop()`；`ExecutionCoordinator.executeWarm` 用 `try/finally` 解锁；`FreshProcessShell.killCommand` 有 `kill(-pgid, SIGKILL)` + 双管道关闭 + `waitFor` 宽限；`SandboxBudgetClock` 用 `System.nanoTime()` 单调钟，`ExecutionBudget` 一个 deadline 覆盖排队/重试。**结论：锁与进程组回收在现有实现里已有兜底，本轮不改 PRoot 启动参数**（`--kill-on-exit` 未出现在 `PRootKernel.buildProotCommand` 与 `PersistentShell.startProcess`，登记为例外，需真机验证后再加）。

## 4. 长输出、背压与截断不丢证据

`BoundedOutputAccumulator` 已在读取时有界（512 KiB 尾窗/流）、超限继续读不阻塞、`StreamStats` 记 `totalBytes/keptBytes/truncated/droppedBytes`；`Utf8StreamDecoder` 用 `CodingErrorAction.REPLACE` + pending 字节处理流式边界；`FreshProcessShell` 双管道排空并给审计行 byte stats；`TerminalSanitizer.truncateIfNeeded` 保 head+tail 并插省略标记。

逐文件核实发现两处真实缺口：
1. **warm 路径无界**：`PersistentShell.CommandCallback.output` 是 `StringBuilder`，`cb.output.append(visible)` 没有任何上限；`executeWarm` 的 `emitAudit` 也不传 `stdout`，所以长输出既可能 OOM，也没有字节统计可查。
2. **尾部 UTF-8 未修**：`BoundedOutputAccumulator.text()` 只跳过窗口**开头**的悬空 continuation 字节；窗口**结尾**若停在多字节序列中间，解码器产出 U+FFFD，可能吃掉紧邻错误行的可读性。

调研建议的保尾策略（头 25% + 尾 50% + 中间 DROP_MARK）、双管道并发排空、NDJSON 行边界截断均已纳入验收口径；本轮落地的是「warm 接有界累积 + 字节精确 DROP_MARK + 尾部 UTF-8 回退」，head 保留沿用既有 `TerminalSanitizer`。

## 5. 结果语义与能力降级

`ShellTermination.classify` 已有单一退出码词汇表（124 timeout、125 output limit、130 cancelled、126/127 普通非零、132/135/139/159 seccomp），`SeccompFallbackPolicy` 只对四个早死信号重试一次。**但 124 / 126 / 127 / seccomp 崩溃此前都按普通非零退出回灌给模型**：超时被表述为「命令超时」，模型可能重放一条已经产生副作用的命令；能力缺失被表述为「命令失败」，模型会反复改写同一个未安装的工具。调研要求 `outcome=UNKNOWN` + `replay_allowed=false`、126/127/EACCES 映射到 `CAPABILITY_UNAVAILABLE` 并给出可操作替代建议（先看已安装工具、用等价命令），而不是 deny 或弹窗[A/B][工程判断]。

## 6. 反面案例与公开佐证

| 坑 | 佐证 | 级别 |
|---|---|---|
| 进程组未杀 / 管道未关导致会话永久挂死 | Minis-Agent #358 | C |
| 超时被当「未执行」后重放不可逆命令 | 托管运行时 WAL 状态机 | B |
| 长输出占满 pipe 死锁 | `BoundedOutputAccumulator` 源码注释 | A（本仓库） |
| 截断丢尾部编译/SELinux 错误 | 板块 3 复核结论 | A（本仓库） |
| 126/127 被当命令逻辑错误反复重试 | 本轮 `RuntimeOutcomePolicy` 落地依据 | 源码事实 |
| W^X / 硬链接 / Phantom 被误读为危险 | PRoot / Android 实践 | B/C |
| 确认令牌重放 | 未找到公开 CVE 或规范 | 未找到公开资料 |

## 7. 与 `main` 源码的逐项对照（2026-12-11 读源码核实）

| 调研项 | 仓库实现 | 结论 |
|---|---|---|
| 单调截止期 / 一个 deadline | `SandboxBudgetClock` + `ExecutionBudget` | 已具备 |
| 进程组超时回收 / finally 解锁 | `ForegroundCommandGroup` + `PersistentShell.stop()` + `executeWarm` finally | 已具备（`--kill-on-exit` 未落地，登记例外） |
| 退出码单一分类 | `ShellTermination` / `SeccompFallbackPolicy` | 已具备 |
| 双管道排空 + fresh 有界累积 | `FreshProcessShell` + `StderrDrain` + `BoundedOutputAccumulator` | 已具备 |
| warm 有界累积 + byte stats | 无 | 本轮补齐 |
| 结果 UNKNOWN / 能力降级回灌 | 无 | 本轮补齐 |
| 分级超时 | `ShellTimeoutPolicy` 五档 + 扫描长预算 | 已具备，但包装命令误分类 |
| 能力契约与三态 | `SandboxCapabilityContract` 14 能力 | 已具备（声明级，非测量） |
| 证据 harness 可失败检查 | `SandboxRuntimeProbe` 四类故障族 | 已具备（`simulated=true`） |

盘点结论：前两轮已把隔离边界、预算钟、退出分类、审计链、可失败探针做完整；本轮四个真实缺口都在「判定精度、结果语义、长输出可观测」，不是隔离能力缺失。

## 8. 本轮真实落地与未落地

已落地：`sandbox/RuntimeOutcomePolicy.kt` 纯 JVM 判定层（UNKNOWN 不重放、126/127/seccomp 能力降级、字节精确 DROP_MARK、每调用一条 NDJSON、六条不变量可失败自检）；`ShellTimeoutPolicy` 复用板块 4 的 `CommandIntent` 剥安全包装 + basename 归一；`PersistentShell` warm 路径接 `BoundedOutputAccumulator` 并暴露 `stdoutStats()`；`ExecutionCoordinator` 两条执行路径统一 `decorateOutput` / `emitOutcome`，warm 审计补 stdout 字节统计；`BoundedOutputAccumulator.text()` 修尾部 UTF-8。26 条新增用例 + 4 条源码接线锁定，全部可失败。

未落地（登记 `EXCEPTIONS.md` L 节）：`--kill-on-exit` 与 PRoot tracee 树真机回收验收、无输出看门狗 + `FROZEN_SUSPECTED`、PID 化身校验再杀、超时阶梯确定性状态转移生产接线、CapabilityProbe 会话级一次性 + sticky 熔断、`tier*1000+priority` 式规则优先级、受控 resolv.conf 原子改写、离线镜像源、TerminalSanitizer SGR-only 分路、rootfs manifest + sha256 回退旧版、解压 safeResolve + NFKC、每会话文件锁、NDJSON 行边界截断、审计日志滚动 + DROP、重放器、真机 OEM×SDK 矩阵、以及板块 5 第 8 / 9.6 节全部真机字段（PSS / spill / PTY / SAF / fsync / raw socket / 3 台 bootstrap / 冷启动延迟）。

## 9. 证据边界

Claude Code / Gemini CLI / Codex 的运行时细节多为 B 级第三方解读，版本漂移快；#358 只拿到 issue 页面摘要，未拿到引用提交的 diff；阈值（256 KiB 输出上限、180s、审计 32 MiB、guest 并发 4、探测熔断 3 次）均为工程建议值，需在 Android 13 真机用 P99 数据回调；Landlock 在各 OEM Android 13 内核的可用性、PRoot 跑多线程二进制（JVM / Go）的完整性，未找到官方逐机型资料。本仓库结论以 `main` 源码、可重跑语料与 Actions 运行记录为准；`simulated=true` 的 JVM harness 不冒充真 PRoot 进程组 / 真并发。

## 来源

[1] PRoot 官方手册（`-0` / `--link2symlink` / `--kill-on-exit` / ptrace 路径翻译）
[2] Termux / proot-distro 实践与社区实测（W^X、硬链接、Phantom、DNS）
[3] bubblewrap / gVisor / Firecracker / Landlock / seccomp-bpf 官方文档
[4] Android 13 W^X、SELinux、Phantom Process Killer 相关文档与 AOSP 源码解读
[5] Minis-Agent issue #358（180s 超时后会话挂死）
[6] OTel GenAI wide event、MCP Specification、LangGraph effect log / WAL 状态机（B 级解读）
[7] 本仓库 `docs/sandbox-execution.md` / `evals/sandbox-runtime-acceptance.md` / 源码注释（A 级，一手）
