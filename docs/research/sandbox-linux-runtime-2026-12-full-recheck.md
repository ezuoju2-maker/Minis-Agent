# 沙盒与 Linux 运行时尚未全量重走调研（2026-12-12）

本文件是板块 5「全量重走」第 1 步产出，结论不沿用 `DELIVERY.md` 板块 5 旧简报、`evals/sandbox-runtime-acceptance.md` 第 1–10 节的自评分，也不沿用 `docs/research/sandbox-linux-runtime-*` 既有调研的打分。旧文件只作对照与被核实对象。完整 7 章 / 20 条分级引用报告另存于本次开发工作区《沙盒与Linux运行时全量重走深度调研.md》，11 维权重与情景加权分另有 `data_scorecard.json` 可机算复算。事实与工程判断分开写，未核实项明确标注。

## 1. 调研范围与方法

一手资料：PRoot 官方（ptrace 翻译层、guest kernel 从不参与）、Termux / proot-distro wiki（fake `uid=0` 只伪造返回值）、seccomp(2) / man-pages、kernel.org Landlock 文档、gVisor 平台文档、Wasmtime / WASI 安全模型、Android 应用沙箱 / SELinux / 16 KB 页 / VpnService 官方文档、OWASP Zip Slip 与 DNS rebinding 口径。二手与学术：发行版 runner 对照、Doze / LMK 前台服务实测、CVE / GHSA 归档。证据按 A（官方 / 已合并 PR / 正式规范）、B（源码拆解 / 学术基准）、C（社区实测）分级。报告中所有类名、字段、阈值均为工程建议，非既有实现。

## 2. 运行时谱系与平台硬边界

| 控制面 | 已核实事实 | 对端侧的含义 |
|---|---|---|
| PRoot 语义 | 依赖 ptrace 做 syscall 翻译，`mount` / `pivot_root` / `chroot` 是模拟，guest kernel 从不参与 [1] | PRoot 是**兼容与路径翻译层**，不是隔离层；真实边界是 Android UID + SELinux + zygote seccomp |
| fake root | Termux 明确 `uid=0` 只是伪造返回值，不产生任何真实提权 [2] | PRoot 内任何「检查」都不能作信任依据，策略必须在 Kotlin 宿主进程内 |
| 内核隔离 | seccomp(2) 需 CAP_SYS_ADMIN 或 no_new_privs；Landlock 在 Android common kernel 未启用（目标机型 CONFIG 未核实）；bwrap 需 user + mount ns；gVisor ptrace 平台与 PRoot 抢 tracer，KVM 平台需 `/dev/kvm`；Firecracker / AVF / Microdroid / CRIU 需特权或平台签名 [3] | 在 Android 13 非 root + PRoot 已占 ptrace 下物理不可行或需平台合作，明确不做 |
| 可落地隔离 | WASM / WASI（WAMR AOT、Wasmtime）无原始 syscall、能力显式链接 [4]；VpnService 无需 root 可在 IP 层默认 DROP | WASM 适合承载**纯计算 / 解析 / 策略脚本**；VpnService 是可选增强、默认关，需用户授权且影响全局流量 |
| 16 KB 页 | aarch64 guest ELF 的 `PT_LOAD p_align` 必须与宿主页大小兼容；Google Play 16 KB 强制的精确分期日期未核实 [5] | 资产摘要 + `p_align` 校验 + 页大小探测，不能把「预置清单」写成「已验证」 |

## 3. 对旧结论「6.93 上限 / 整体不可达 9.0」的独立裁定

旧结论由 14 维等权 + 四项短板（隔离 3、syscall 最小化 4、网络出口 4、资源限额 6）合成 97/14 ≈ 6.93，并据此写 `can_claim_9=false`。本轮逐项重查：

- **隔离硬天花板成立，但旧判 3 分口径错误**。PRoot 确实不是边界，D2 应封顶 8.5（不能到 10），但把「真实边界 = UID + SELinux + seccomp、PRoot 只作兼容层」的 8.5 写成 3，等于说边界几乎不存在，与事实不符。
- **syscall 最小化 4 分是架构误判**。非 root 确实无法在 tracee 装 seccomp，但「减少 guest 可触达 syscall 面」在 PRoot 翻译层做白名单完全可行且可举证（Wasmtime 的用户态能力导入同为纵深防御），可到 9.0+。
- **网络出口 4 分低估 VpnService**。应用层 SSRF 防护（解析后 IP 判定 + pinning + 每跳复检）不依赖 VPN 即可到 8.8；VpnService + 固定 DNS 可到 9.0，扣分应扣在「全局影响用户流量 / 需授权 / 按 UID 不可分」。
- **资源限额 6 分把 cgroup 当唯一解**。cgroup 不可得是事实，但墙钟 / CPU 采样 / 字节 / 行数 / 并发进程数 / 磁盘配额全部可在母进程强制，可到 9.3。
- **14 维等权本身有系统性偏差**：文档、可发现性、命名规范等低风险项与隔离同权，天然把承重维稀释到 8 分区间——这是 6.79 / 6.93 的主要来源，不是架构不行。

改为 11 维加权（权重合计 100%，隔离 + 治理 + 审计链合计 39%）+ 短板规则后：证据件齐备时加权 **9.16**、最低维 8.5，可合法主张 9.0；仅「有 PRoot、有类名」无报告时加权 **3.49**。

**证据纪律**：加权 ≥9.0 且任一维 ≥8.5 才通过；任一维无可复跑证据件即整体封顶 8.9；无真机指纹时 D8 ≤8.4、同样封顶 8.9；D2 永远不得记 ≥9.0，除非把不可信代码外移到 WASM + VpnService 并把 PRoot 降为可信兼容层。「有组件」与「可举证」必须分开：有 PRoot 运行时最多 4 分，满分需要进程组零残留报告、输出截断 UTF-8 合法报告、路径 canonical 属性测试、归档两遍预检报告、真机冒烟记录、链重算与回放报告。

## 4. 运行时治理的可举证设计

- **进程与生命周期**：零残留必须由独立观察器读 `/proc/<pid>/stat` 判定，1,000 次 stubborn-grandchild 迭代后 `alivePids=[] && zombies=[]`；把 `kill(-pgid)` 改成 `kill(pid)` 测试必须变红。只维护 `HashSet<Process>` 并断言为空是构造性恒真式。超时 / 取消 / 进程组消失三分类统一 `replay_allowed=false`，`UNKNOWN_EXECUTION` 写 `SIDE_EFFECT_INDETERMINATE`，不假设未执行。退出码单一来源优先 `waitpid`，`-1` 保留给「未测量」而非魔数。
- **资源与输出**：单调钟、三重限额（65,536 B / 行数 / 墙钟）各自独立报错并终止进程组；UTF-8 安全截断从尾部回退到完整码点，内容预算 = 65,536 − 后缀字节；10 万例解码零 U+FFFD 才算举证。stderr 独立 drain，否则写满管道会挂死。
- **路径与归档**：先 `realpath` 得到 `canonicalHost`，再用 `Path.startsWith`（禁止字符串 `startsWith`，防 `/root_evil`）判前缀；逐级 `readlink` + `O_NOFOLLOW`；`realpath` 缺失必须 `PATH_CANONICAL_UNAVAILABLE` 拒绝并降级，不得「放行 + 记日志」。tar 两遍预检（第一遍元数据、第二遍写入前复校），存档先落盘校验 sha256 再两遍读同一文件。
- **审计链桥接**：publish → hash → emit 单一线性化点，sink 六字段原样入链；28 字段契约与真实链 14 字段（交集 6）、`sandbox_exec` 行只重叠 2 字段的差异要显式建模为投影表，缺字段写 null + `missing_fields[]`。`simulated:true` / `simulated_evidence:false` 的根因是把「数据来源」与「证据等级」压成一个布尔，应拆成正交的 `evidence_class ∈ {MEASURED, DECLARED, SIMULATED}` 与 `runtime_class ∈ {DEVICE, EMULATOR, JVM}`。
- **能力探针**：三态 `AVAILABLE / DEGRADED / ABSENT` + 证据对象；真机字段恒 `-1` 是反模式（`实测 -1` 与「未测」不可区分），应改为 `null` + `reason=NO_DEVICE`；声明级 token 权重按 0 计。构造性恒真式的四条识别判据：被测值非经被测路径产生、断言两侧同源、注入样本上游已被过滤、实现换成 `return true` 测试仍绿。

## 5. 与 `main` 源码的逐项对照（本轮读源码核实）

基线 `main` 提交 `c81920ab52de`（板块 4 全量重走闭环）。核实到的既有能力：`PRootKernel`（821 行）、`RootfsManager`（639 行）、`ExecutionCoordinator`（590 行）、`PersistentShell`（536 行）、`FreshProcessShell`（368 行）、`TerminalSession`、`NativeOffload` 等 45+ 运行时文件；`SandboxCapabilityContract` 14 能力三态、`SandboxRuntimeAcceptance` 9 Backend × 14 Capability 矩阵与 `capScore` 截断、`SandboxRuntimeEvidence` 确定性 harness、`SandboxRuntimeProbe` 四类可失败检查、`SandboxResourceMeter` 单调钟与三重限额、`SandboxChainBridge` 单次消费、`SandboxRunAudit` publish→emit、`RuntimeOutcomePolicy` UNKNOWN 不重放与字节精确 DROP_MARK、`BoundedOutputAccumulator.text()` 尾部 UTF-8 回退、`TarSafety` / `HostBindPolicy` canonical 前缀校验、`SandboxAuditLine` 携带 `trace_id` / `span_id` / `session_id`。前两轮已修「四组恒真式」「6 个声明级 token」「两个记分卡 simulated 矛盾」「安全包装决定预算」「warm 路径无界」「124/126/127 语义」「尾部 U+FFFD」。

**本轮核实到的三个真实断点**（不是旧简报转述）：

1. **`-1` 占位与证据等级未分离**。`SandboxRuntimeAcceptance.RunEvidence` 有 40+ 个 `Int/Long = -1` 字段，`m()` 靠 `< 0` 判 `measured`；实测得到 `-1` 与「无设备」不可区分。更关键的是 `SandboxRuntimeEvidence` 是纯 JVM harness，其非负数值被记分卡当作 `measured`，按证据三分应属 `SIMULATED`，不是 `MEASURED`。同时 `SandboxRuntimeAcceptance.SIMULATED_EVIDENCE` 与 `SandboxRuntimeEvidence.SIMULATED` 都是单一布尔，没有把 evidence class 与 runtime class 正交拆开——这正是旧版两个记分卡自相矛盾的根因，前两轮只改了布尔值一致性，没拆轴。
2. **输出截断没有量化举证，`utf8_valid` 未入审计**。`BoundedOutputAccumulator.text()` 已修尾部回退，但 `StreamStats` 无 `utf8_valid` 字段、`SandboxAuditLine` 不输出它、全仓无「10 万例零 U+FFFD、65,536 B 硬上限」的可复跑报告，也没有「去掉回退逻辑测试必须变红」的 mutation 对照。「代码看起来对」与「10 万例解码干净」是两个不同的举证。
3. **11 维评分不可机算，旧 `canClaim9` 只反映 14 维等权口径**。`SandboxRuntimeAcceptance.canClaim9` 由 `compositeCeiling`（14 维等权 6.93）+ `structuralGaps` + `evidenceComplete` 合成，无法复算「9.16 / 最短板 8.5 / 无真机 8.9 封顶」这套裁定；短板规则与证据纪律只写在文档里，没有可执行判定器。

## 6. 本轮取舍

| 调研建议 | 本轮动作 |
|---|---|
| 证据三分台账、消除 `-1` 占位、五条可失败不变量 | **已落地**：新增纯 JVM `RuntimeEvidenceLedger`，把 `RunEvidence` 47 个数值字段投影为 `Field(value: Long?, evidenceClass, runtimeClass, ...)`；`-1` → `null + DECLARED + NO_DEVICE`，JVM harness 非负数值 → `SIMULATED`（不冒充 MEASURED）；真机 + fingerprint 才产生 `MEASURED`；`invariants()` 检出五类违例；主循环输出 `runtime-evidence` 行 |
| 输出截断 10 万例举证 + `utf8_valid` 入审计 + mutation 对照 | **已落地**：`StreamStats` 增 `utf8Valid`（带默认值，既有 4 处位置参数构造不破）、`stats()` 计算、`SandboxAuditLine.stream()` 输出；新增纯 JVM `OutputTruncationEvidence`，ASCII / 2 / 3 / 4 字节语料 + 故意半截 emoji，启动探针 2,000 例、CI 全量 100,000 例，配 naive 缺陷对照使 `mutation_red=true`；主循环输出 `sandbox-output-evidence` 行 |
| 11 维加权 + 短板规则可机算 | **已落地**：新增纯 JVM `RuntimeScorecard`，固化 11 维权重（合计 100）、有证据上限、仅组件分、D2 硬天花板 8.5、无真机 D8 ≤8.4、缺证 / 短板一律 8.9 封顶；`BOARD05_EVIDENCE` 只列本轮确有可复跑用例的 3 维，主循环输出 `claim_9_pass=false`、`engineering_ceiling_with_full_evidence:9.16` 并标注 `engineering-ceiling-not-measured` |
| 进程组零残留（1,000 次 stubborn-grandchild + 独立 `/proc` 观察器）、路径 canonical 属性测试、tar 两遍预检报告、链重算与 exec 行反查 | **维持例外**：需 JNI / 真机 / instrumented 测试，本轮不做也不伪造接线。既有 `SandboxRuntimeProbe.processGroupModel()` 仍是 JVM 模型，不冒充真 PRoot 进程组 |
| WAMR AOT 承载策略脚本、VpnService 强制出口、远端 microVM、AVF / pKVM / Microdroid | **明确不做**：前两者值得跟踪但需 JNI / 用户授权，本轮不引入；后三者在 Android 13 非 root 下物理不可行或需平台签名，写进「不适合」清单，不保留空壳接口 |
| 真机指纹、16 KB 页实测、Doze / LMK 封口事件、ASR / 剪贴板 / OCR 三面注入 | **维持例外**：无真机，真机字段保持 `null` / `NO_DEVICE`，不写「已验证」 |

## 7. 证据边界

- `RuntimeScorecard` 的 9.16 是**有完整证据件时的工程裁定上限**，不是本轮实测；本轮主循环输出 `claim_9_pass=false`、`capped_score=8.9`、`evidence_missing=8`、`NO_DEVICE_FINGERPRINT`，不虚报 9.0。
- `OutputTruncationEvidence.line()` 启动只跑 2,000 例并明确标注 `startup-probe-only-full-suite-in-CI`；100,000 例全量由 `OutputTruncationEvidenceTest` 在 CI 跑，不把启动探针写成全量报告。
- `RuntimeEvidenceLedgerTest` 中带 `test-fingerprint-only` 的用例只验证「DEVICE + fingerprint 会产出 MEASURED」这一分支逻辑，不代表真机数据；主循环 `measured=0`、`runtime_class=jvm`。
- 未核实项：Google Play 16 KB 强制的精确分期日期、目标机型是否启用 `CONFIG_SECURITY_LANDLOCK`、AVF / Microdroid 对三方应用的 API 权限原文、PRoot `--kill-on-exit` 在 tracer 被 SIGKILL 时的官方语义、可核验的 PRoot / Termux CVE 编号（故未编造）。Android 官方页与 PRoot 仓库页本次抓取受限，机制结论以 Termux wiki、PRoot 官网、man-pages、kernel.org、gVisor、Wasmtime 一手文档为准。
- 安全内容只从「防御加固 / 授权测试 / 自有系统」口径陈述，不提供攻击性操作教程。
- 本文件不引用仓库内 DELIVERY / evals / EXCEPTIONS 的自评分作为事实。

## 来源（摘要，完整 20 条见工作区报告）

[1] PRoot 官方：ptrace 翻译层、guest kernel 从不参与（A）
[2] Termux wiki：fake `uid=0` 只伪造返回值，不提权（A）
[3] seccomp(2) / kernel.org Landlock / gVisor 平台 / bubblewrap 文档（A）
[4] Wasmtime 安全模型与 WASI capability 模型（A）
[5] Android 16 KB page size 开发者文档（A，分期日期未核实）
[6] Android 应用沙箱 / SELinux / VpnService / Doze 官方文档（A）
[7] OWASP Zip Slip、DNS rebinding 与 SSRF 防护口径（A）
[8] WASI Preview 2 组件模型规范（A，Development）
[9] Linux `waitpid` / `PR_SET_PDEATHSIG` / `openat2` man pages（A）
