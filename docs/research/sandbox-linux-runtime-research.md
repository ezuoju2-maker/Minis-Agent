# 端侧 AI Agent 沙盒与 Linux 运行时顶尖实现调研：隔离模型、工程边界与验收评分依据

## 摘要

PRoot 的定位必须写死为「兼容性层，不是安全边界」。官方原文是 PRoot「relies on `ptrace`」「the guest kernel is never involved」，它把guest 的系统调用翻译后交给宿主内核，本质是用户态的 `chroot` + `mount --bind` + `binfmt_misc` 实现[1]。它没有 syscall 过滤、没有独立地址空间、没有网络命名空间、没有 cgroup 限额；同 UID 的任意代码（包括 agent 自己生成的 shell）可以 ptrace-detach、读 `/proc/<宿主 pid>/`、直连宿主网络。因此 Minis-Agent 的真实安全边界只有一条：Android 给每个应用分配的 UID + SELinux + zygote 安装的 seccomp 过滤器，PRoot 内的「root」只是路径视图里的 root。

隔离强度谱系上，端侧可实现的上限是「Android 应用沙箱 + bwrap 式 namespace/seccomp（需内核支持与 user namespace 开启，多数零售 ROM 关闭）」，云端顶尖是 Firecracker microVM（启动 <125 ms、每 VM 开销 <5 MiB、Jailer 二次加固）[3]与 gVisor Sentry（用户态实现 syscall，平台可选 ptrace/KVM，netstack 有明确 CPU 代价）[4][5]。WASI/Wasmtime 是唯一在端侧可做到的「能力即边界」（WASI 文件访问只对显式授予的目录生效）[6]，适合 minis-find/minis-check 这类确定性工具，替代不了 apt/pip。

工程上决定成败的不是隔离选型，而是五条硬边界：进程组级终止后 `residual_processes=0`；输出 65,536 B 硬上限且截断后 `valid_utf8=true`、`control_chars=0`；所有路径先 `realpath` 再判前缀，越界拒绝率 100%；归档条目预检使 `write_outside_root=0`；网络出口在 connect 时 pin IP、每次跳转重校验，二次解析漂移拦截率 100%。本报告给出 14 维对照表（每维含 0–10 锚点与 9.0+ 强制举证）和 R-01～R-25 共 25 条可转单元测试/androidTest 的判据。

## 一、隔离强度谱系与 PRoot 的准确定位

隔离方案的强弱，取决于「谁来执行系统调用、谁来决定一条系统调用能否成功」，而不是看起来像不像容器。按这个标准，PRoot 与 gVisor 虽然都靠 ptrace 类机制拦截，但处在谱系的两端：PRoot 拦截后原样转发给宿主内核，gVisor 拦截后在用户态自己实现绝大多数 syscall，只有极小一部分真正落到宿主[1][4]。

### PRoot：路径虚拟化，不是执行隔离

PRoot 官方描述有三句关键原文。第一，「Technically PRoot relies on `ptrace`, an unprivileged system-call available in every Linux kernel」；第二，「the guest kernel is never involved… PRoot translates their requests before sending them to the host kernel」；第三，「PRoot is a user-space implementation of `chroot`, `mount --bind`, and `binfmt_misc`」，并说明默认把程序限制在 guest rootfs，但可用内建 bind 机制把宿主目录挂进 guest[1]。这三句合起来意味着：

- syscall 编号与参数最终由宿主内核执行，PRoot 只改写路径类参数（open/stat/execve 等）并重映射 errno；它没有 allow/deny 策略引擎，不存在「syscall 白名单」。
- 地址空间不隔离：guest 进程就是宿主上的一个普通进程，ptrace tracer 自身可被同 UID 进程 attach（`/proc/sys/kernel/yama/ptrace_scope` 在 Android 上通常不是 restrictive 模式），guest 内代码只要拿到宿主 pid 就能读 `/proc/<pid>/mem`。
- 无网络命名空间：guest 的 `socket/connect` 直连宿主网络栈，`localhost` 就是宿主 localhost，`getaddrinfo` 用宿主 resolver；所谓「沙箱网络」只能是应用层的 URL 白名单，可被 `curl`/`nc`/原始 socket 绕过。
- 无资源限额：没有 cgroup，fork bomb、内存耗尽只会触发 LMK 杀掉整个 App，而不是只杀沙箱。
- uid 0 是「视图 root」：PRoot 用 ptrace 改写 `getuid/geteuid` 返回值并伪造权限检查，内核侧仍是 App UID；任何依赖 `id -u == 0` 做安全判断的 guest 脚本都是误判。

对 Minis-Agent 的直接结论：`docs/security.md` 自述「沙箱靠 PRoot，不是内核级隔离」「出站白名单尚未实现」与官方机制完全一致，不是文档保守，而是事实。PRoot 能提供的价值是「让 Ubuntu 24.04 aarch64 的用户态二进制在无 root 的 Android 上跑起来、看到的路径像一台 Linux 机器」；它不能提供任何对恶意 guest 代码的约束力。真正的约束只能来自外层：Android UID/SELinux/seccomp，加上应用内 HostBindPolicy、ExecutionBudget、ShellTermination 这些「协作式」控制——协作式控制对模型生成的「老实命令」有效，对提示注入后故意规避的命令无效。

### 各方案的可核查量化与源码级依据

表1：隔离方案在端侧的可得性与代价比云端方案差一个数量级

| 方案 | 隔离主体 | 启动/内存证据 | 网络隔离 | Android 可移植性 |
|---|---|---|---|---|
| PRoot | 无，仅路径翻译 | ptrace 每 syscall 往返，无公开基准[1] | 无 netns | 原生可用，无需 root |
| Android UID/SELinux/seccomp | 内核强制，per-app UID | zygote 预 fork，近似零成本 | 由 UID + iptables 策略 | 基线，所有 App 都有 |
| bubblewrap | user+mount+pid+net ns、seccomp | 进程级，毫秒级 | `--unshare-net`[2] | 需内核开启 unprivileged userns，多数零售 ROM 关闭 |
| nsjail | ns + seccomp-bpf + cgroup + rlimit | 进程级 | 可拆 netns | 同上，需 CAP_SYS_ADMIN 或 userns |
| Landlock | 内核 LSM，文件/网络对象级 | 规则集安装微秒级 | 较新内核支持 TCP 端口限制[7] | GKI 内核未必编译 CONFIG_SECURITY_LANDLOCK |
| seccomp-bpf |  syscall 号+参数过滤，不可逆 | 每 syscall 一次 BPF 执行 | 可禁 socket 族 | zygote 已装基础过滤器，自定义需 no_new_privs[8] |
| gVisor runsc | Sentry 用户态内核 + 平台 | ptrace 平台 syscall 开销高，KVM 低但嵌套虚拟化差[5] | 内建 netstack | 需 KVM 或 ptrace，Android 上不可行 |
| Firecracker | KVM microVM，独立 guest 内核 | 启动 <125 ms，<5 MiB/VM，150 VM/s/host[3] | virtio-net + 宿主限流 | 需 /dev/kvm，普通手机无 |
| Kata Containers | 完整 VM + OCI 接口 | 秒级、百 MB 级 | 独立内核网络栈 | 不可行 |
| systemd-nspawn | ns + cgroup + 可选 --private-network | 进程级 | `--private-network` | 需 systemd，Android 无 |
| WASM/WASI | 线性内存 + 类型检查 + 导入表 | 实例创建亚毫秒、MB 级 | 默认无网络，需显式导入 | Wasmtime/WasmEdge 有 aarch64 Android 构建 |
| V8 isolate / workerd | isolate 堆隔离 + 显式绑定 | 官方称毫秒级启动、数 MB 内存（厂商自述，二手） | 仅经绑定暴露的网络 | 需嵌入 V8，包体大 |

表中最值得注意的是 Landlock 与 seccomp 的分工，内核文档写得很明确：Landlock 规则「shall be focused on access control on kernel objects instead of syscall filtering (i.e. syscall arguments), which is the purpose of seccomp-bpf」，且「Any user can enforce Landlock rulesets on their processes」[7]；seccomp 的 FILTER 模式要求 `no_new_privs` 或 `CAP_SYS_ADMIN`，其意义在于「an unprivileged process cannot apply a malicious filter and then invoke a set-user-ID program」[8]。对端侧的含义是：如果目标设备的 GKI 内核带 Landlock，它是目前唯一能在 App 内对 guest 进程做「内核强制」文件白名单的机制，且不需要 root；若不带，只能退回 seccomp（同样受内核是否允许 App 安装过滤器限制）＋ PRoot 路径视图，而后者必须被明确标为「防误伤，不防对抗」。

bubblewrap 是 Linux 桌面 agent（如 Claude Code sandbox-runtime、Flatpak）的事实标准，man page 确认默认创建 mount namespace，可选 user/ipc/pid/net/uts namespace，`--unshare-net` 创建全新网络命名空间，`--seccomp FD` 加载 cBPF 编译规则，`--ro-bind` 只读绑定[2]。它在非 setuid 安装下必须有 user namespace，这正是它在 Android 上普遍不可用的原因——这一点需在目标 API 33+ 真机上用 `unshare -Ur true` 实测确认，本报告不预设结论。

### Termux / proot-distro / UserLAnd / Shizuku 的做法与边界

这四者的共同点是「都不改变 Android 的 UID/SELinux 边界」，差别只在拿到什么特权：Termux + proot-distro 走纯 PRoot 路线，与 Minis-Agent 同类，rootfs 在 `/data/data/com.termux`，无 netns、无 cgroup（具体版本行为需读 proot-distro 源码核实）；UserLAnd 同样以 PRoot（部分版本提供 chroot 需 root）运行发行版，并额外用 Vnc/X11 呈现图形；Shizuku 通过用户执行一次 adb/root 启动的 `app_process` 服务，把系统 binder 代理给普通 App，使 App 能以「shell/root 级」调用系统 API，但它放大的是「App 能做什么」，并不会给 PRoot guest 加上 namespace——guest 仍是 App UID 下的进程，只是 App 自身能力变大了，等价于把爆炸半径从 App 扩大到整机。对 Minis-Agent 的判断：引入 Shizuku 只会把「PRoot 不是边界」变成「PRoot 不是边界且 App 已是 shell/root」，除非同时上 Kata/Firecracker（端侧不可行）或把高危命令移到 WASM/远端 microVM，否则不建议作为默认路径。

## 二、命令执行运行时：PTY、信号、超时与输出边界

命令执行层的工程质量，决定的是「超时之后系统是否还干净」，而不是「命令能不能跑」。PRoot 之上没有 cgroup freezer，也没有 PID namespace，所以进程组管理必须由 Kotlin 侧完整实现，任何遗漏都会留下孤儿进程继续持有文件与网络。

### PTY 与 pipe 的取舍

PTY 提供 controlling terminal 语义：canonical 行缓冲、回显、窗口大小（TIOCSWINSZ）、`isatty(0)` 为真，因此 `sudo`、npm、vim、进度条、彩色输出只有在 PTY 下才正常；代价是 stdout/stderr 在 slave 端合并成一条流，无法区分，且默认回显会把交互式输入的口令写回输出流。Python `pty` 文档描述的就是这种模型：`openpty()` 返回 `(master, slave)`，`spawn()` 把子进程控制终端接到当前 stdio 并循环搬运字节[9]。pipe 则天然三流分离、无回显、无终端语义，但 `isatty=false` 会让不少 CLI 关闭颜色与分页（这反而是好事，避免 ANSI 注入），且行缓冲变成块缓冲，长任务输出会被缓冲到 4 KB 才可见。

落地建议是双模式而非二选一：默认 FreshProcessShell + 三条 pipe（stdin/stdout/stderr 独立），只有 `interactive=true`（TerminalSession 的终端）才分配 PTY，且在 PTY 模式下显式关闭 ECHO（ slave termios `lflag &= ~ECHO`）、把 stdin 中的密钥类输入走单独 fd 不经 PTY。PersistentShell 复用同一 shell 时，必须保证每条命令仍运行在独立进程组里，否则 `kill(-pgid)` 会连带杀掉常驻 shell；更稳的做法是 PersistentShell 只维护 cwd/env 快照，每条命令仍 fork 新进程（FreshProcessShell 语义），用 `cd` 前缀重放 cwd。

### 进程组、信号阶梯与残留

正确序列是：spawn 时 `setsid()` 或 `setpgid(0,0)` 建立独立进程组 → 超时先发 SIGINT 到 `-pgid`（给子进程优雅退出机会）→ 宽限 2 s 后 SIGTERM → 再宽限 1 s 后 SIGKILL → `waitpid` 回收到 ECHILD → 扫 `/proc` 确认 pgid 已无成员。PRoot 场景下多一层：tracer 是 PRoot 进程，被 trace 的 guest 在 tracer 退出时会收到 SIGKILL（ptrace 语义），所以「杀 PRoot 进程组」通常能带走 guest，但 guest 自己 `setsid` 逃逸出的孙进程不会；必须配合 `/proc/*/stat` 的 pgrp 扫描与 PRoot 的 `--kill-on-exit`（若版本支持，需核实）双保险。僵尸进程来自父进程不 wait：Kotlin 侧每个 ShellExecutor 必须持有 spawn 句柄并在 finally 中 join/wait，PersistentShell 异常退出时也要回收已 spawn 但未被 wait 的子进程，否则 `/proc` 里 zombie 会累积到 PID 耗尽。

退出码不能只看 `exitValue`。建议枚举 `exit_code ∈ {OK, NONZERO, TIMEOUT, KILLED, SIGNALLED, UNKNOWN_EXECUTION, SPAWN_FAILED}`，其中 `UNKNOWN_EXECUTION` 专指「进程已不在但我没拿到 wait 状态」（典型于 App 被 LMK 回收后冷启动、或 tracer 先死），这类结果一律不可重放。`timeout_ms` 默认 30,000，长任务由 ExecutionBudget/SandboxBudgetClock 单独给总预算；connect timeout（默认 5,000 ms）必须与总超时分离计数，字段分别记 `connect_timeout_ms` 与 `timeout_ms`。

### 输出上限、背压、UTF-8 与 ANSI

输出必须在「读」的那一刻限流，不能先读满再截断：否则 `yes` 或 `dd if=/dev/zero` 会在 Kotlin 侧 OOM。推荐三级结构：流式 ring buffer 保留 head 32 KB + tail 32 KB，总量计数器 `total_bytes` 只增不存；超过 `stdout_bytes` 上限 65,536 即停止向 ring 写、继续排空 fd 到 `/dev/null`（不停止读，避免写端 SIGPIPE/阻塞），置 `truncated=true` 并写 `spill_ref` 指向落盘 spill 文件；spill 文件本身受磁盘配额（建议 ≤1 MiB/次、全局 ≤16 MiB）。截断位置必须回退到 UTF-8 字符边界：从截断点向前回退至字节不满足 `10xxxxxx` 的位置，`valid_utf8=true` 由单测对 4 字节 emoji 跨 65,536 边界的用例验证。Utf8StreamDecoder 应使用严格模式（malformed/replace 而非静默丢字节），并限制单次解码输入块 ≤4 KB 以保证背压。

TerminalSanitizer 要在「进入上下文之前」清洗：剥离 CSI/OSC/ESC 序列（含 OSC 52 剪贴板、OSC 8 超链接）、C0 控制字符（`\b \r \x00` 等），保留 `\n` 与 `\t`，输出 `control_chars=0`。注意清洗与截断的顺序：先按字节截断到合法 UTF-8，再 ANSI 清洗，最后再校验一次 UTF-8（清洗器自身不能切坏多字节）。

### 并发、幂等与 checkpoint

GlobalShellThrottle 与 ExecutionCoordinator 应实现「全局并发上限（默认 2，低端机 1）+ 每会话上限 1 + 优先级队列（foreground > tool > background）」，并用租约（lease）而非布尔锁，租约带 `lease_ms` 与自动续期，进程死后 5 s 过期，避免 LMK 后锁永久占用。同一 `(session_id, command_hash)` 的重入请求返回同一 `execution_id` 的结果或 `IN_FLIGHT`，不重复 spawn。长任务 checkpoint（SessionCheckpoint）只记录 `{cwd, env_whitelist, command, started_at, status, result_digest}`，恢复时若 status∈{RUNNING, UNKNOWN_EXECUTION} 一律判为不可重放，返回 `unknown_execution` 让用户决定；只有显式声明 `idempotent=true` 且命令在只读白名单内（minis-find/minis-check/minis-review）才允许重放。

## 三、文件系统与路径安全

路径是 Agent 沙盒里最高频的攻击面，因为模型生成的每条命令都带路径参数，而 PRoot 的路径翻译是「改写字符串再交给内核」，一旦改写后的字符串越界，内核看到的就是真实宿主路径。

### 从 bind mount 到 realpath 的五层

Linux 侧最强的是 mount namespace + `mount --bind` / `--ro-bind`（bwrap 默认建 mount ns，`--ro-bind` 只读绑定宿主路径[2]），配合 overlayfs 把可写层放在 tmpfs、只读层放 rootfs，退出即丢弃；chroot 单独使用可被 `chdir("..")` + fd 逃逸，必须与 pivot_root 或 cap  dropping 配合。PRoot 下没有 mount namespace，HostBindPolicy/SessionMounts/MountedFolderCoordinator 做的 bind 只是「路径别名」，因此每一层都必须在 Kotlin 侧再校验一遍：

1. 规范化：先做 Unicode NFC、去掉尾部斜杠、展开 `~` 只允许到 session home；拒绝 NUL、拒绝长度 >4096。
2. 词法消解 `.`/`..`，再对**已存在前缀**做 `realpath`（guest 内 `realpath(3)` 经 PRoot 翻译，但符号链接目标若指向 bind 外的宿主路径，PRoot 会拒绝或暴露宿主路径——需实测确认哪种），宿主侧对 SAF/Scoped Storage  URI 用 `DocumentFile` 解析后同样 realpath。
3. 前缀判定：解析结果必须落在 allowlist 根目录之内，用「路径段比较」而非字符串 `startsWith`（`/workspace_evil` 不能通过 `/workspace` 前缀）。
4. 符号链接：对最后一级也做 lstat，若为 symlink 且目标越界则拒绝；TOCTOU 窗口用 openat2(`RESOLVE_BENEVOLENT|NO_SYMLINKS` 语义) 或「打开后 fstat 校验 inode 仍在 root 内」收敛，Android 无 openat2 时用后者。
5. `/proc` `/sys` `/dev` 暴露面：guest 应看到裁剪后的 `/proc`（至少屏蔽 `/proc/<宿主 pid>`、`/proc/kcore`、`/proc/self/mem` 写）、`/sys` 只读或空 tmpfs、`/dev` 只放 null/zero/urandom/ptmx（ptmx 仅在交互模式）。PRoot 无法真正隐藏宿主 `/proc`，只能在 PRoot 的 bind 规则里把 `/proc` 映射到裁剪目录并拒绝 `/proc/self/root`、`/proc/self/cwd` 这类已知逃逸点；这一层属于「提高成本」，不是「保证不可达」，评分时不得给满分。

Android Scoped Storage 意味着 App 对外部存储只有 SAF 授权目录与自身专属目录可写；MountedFolderCoordinator 应把每个挂载目录映射为一个 SAF tree URI 授权（持久化 URI permission），授权撤销即卸载该挂载并终止使用该挂载的进程。读写白名单按 `(mount_id, operation ∈ {read,write,exec})` 三元组授权，`exec` 默认拒绝（防止 guest 从挂载目录执行投放的二进制）。

### 原子写、配额与清理

所有 Agent 产物写入走 tmp+fsync+rename+目录 fsync：临时文件建在同目录 `.name.<execution_id>.tmp`（保证同文件系统 rename 原子），写完后 `fsync(fd)`→`rename`→`fsync(dirfd)`；崩溃后启动扫描 `*.tmp`，超过 5 min 的删除，未超过的按 WAL 记录决定提交或回滚。磁盘配额按挂载点计（建议 session 64 MiB、全局 512 MiB），用 `statfs` + 自维护账本双计，超限返回 `QUOTA_EXCEEDED` 而非让 ENOSPC 扩散成未知错误。临时目录 `/tmp` 挂 tmpfs 并设大小上限，session 结束即清理；清理失败记 `cleanup_error` 事件但不阻塞退出。

### 归档：tar 条目预检是硬门槛

TarSafety/TarExtractor 必须在**写入任何字节之前**完成全条目预检（两遍：第一遍只解析 header，第二遍才解压），逐条拒绝：绝对路径、含 `..` 段、含反斜杠路径（Windows 语义）、硬链接目标越界、符号链接目标越界或绝对、奇型条目（fifo/device）、linkpath 长度 >4096、uid/gid 非零（可选）、PAX/GNU 扩展头中的 `path`/`linkpath` 同样校验。解压目标统一 `openat(dirfd, name, O_NOFOLLOW|O_EXCL)`，解压后 realpath 再校验一次。压缩炸弹按「解压后总字节 ≤ 配额、单文件 ≤ 64 MiB、压缩比 >1000:1 告警、条目数 ≤100,000、嵌套层数 ≤8」四重限制；OWASP 明确要求「the file size limit should be considered after file decompression is conducted」[10]。rootfs 解压完成后做 manifest 校验（见第五章），任一条目失败即整包回滚到上一版 rootfs，不留下半解压目录。

## 四、网络运行时与 DNS 安全

网络是 PRoot 最弱的一环：guest 与 App 共享同一个网络命名空间和同一个 resolver，所以「出站白名单」只能在 App 有权看到并拦截的位置实现，而 guest 用 `curl`、`python -c socket`、`wget` 都绕过 Kotlin 层。

### 可选的网络控制点及其端侧代价

表2：端侧可用的网络控制点，强度与代价成反比

| 控制点 | 能拦什么 | 端侧可行性 | 主要代价 |
|---|---|---|---|
| bwrap `--unshare-net` | 一切，默认只有 loopback[2] | 需 userns | guest 完全断网，需代理转发 |
| netns + veth + 透明代理 | 全部 TCP/UDP | 需 CAP_NET_ADMIN | 普通手机不可 |
| iptables REDIRECT / TPROXY | 全部 TCP（UDP 需 TPROXY） | 需 root/NET_ADMIN | 不可用于普通 App |
| Android VpnService（tun2socks） | App 或全设备流量 | 普通 App 可用，需用户授权 VPN | 耗电、与用户 VPN 冲突、须 protect() 防环回 |
| gVisor netstack | Sentry 内全部 socket | 端侧不可行 | 自带 TCP 栈，CPU 效率低于宿主栈[5] |
| Firecracker virtio-vsock | VM↔宿主受控通道 | 端侧不可行 | 设备模型仅 5 个，vsock 是其一[3] |
| 应用层 HTTP 客户端白名单 | 仅经该客户端的请求 | 零成本 | guest 任意 socket 绕过 |

对 Minis-Agent 的现实组合是：应用层（minis-web、offload 处理器）做强白名单 + DNS pinning；guest 内通过 `GuestNetworkBootstrap`/`ContainerDns`/`NetworkShellEnvironment`/`ShellTransparentNet` 写入的 `resolv.conf` 与 `HTTP_PROXY` 把 shell 流量导向 App 内的本地代理（loopback 上的 SOCKS5/HTTP CONNECT 代理，由 VpnService 或环境变量强制），代理侧执行同一份白名单。必须承认：仅靠环境变量注入的代理可被 `curl --noproxy '*'` 绕过；要强制必须走 VpnService（并且只路由本 App UID，Android 支持 `Builder.addAllowedApplication`），这是「出站白名单从尚未实现变成可强制」的唯一普通 App 路径。是否引入 VPN 授权属于产品决策，评分上「仅环境变量」维度不得高于 4 分。

### resolv.conf、DNS rebinding 与逐跳重校验

guest 的 `/etc/resolv.conf` 应指向 App 内本地 DNS 代理（127.0.0.1:某端口），由代理做域名白名单与应答过滤（拒绝返回私网/链路本地/元数据地址 169.254.169.254、::1、100.64/10 等）。防 DNS rebinding 的正确做法是「解析—校验—连接」原子化：在 `DialContext` 中自己 `net.ResolveIPAddr`，校验 IP 不在禁用段且域名仍在白名单，然后**直接拨这个 IP**（`net.Dial("tcp", ip:port)`），TLS 侧用 `tls.Config{ServerName: host}` 保持证书校验，HTTP 侧手动设置 Host；绝不让标准库二次解析。每一次 3xx 跳转都重新走完整流程：新 host 重新白名单校验 + 重新解析 + 重新 pin，跳转深度 ≤5，跨 host 跳转默认拒绝（只允许同注册域或显式列出的下一跳）。per-host pacing 用令牌桶（默认 2 req/s、burst 4），robots.txt 在抓取类任务默认遵守（`minis-web` 应有 `respect_robots=true` 默认开），`User-Agent` 固定可识别。连接超时 5,000 ms、首字节超时 15,000 ms、总超时继承 `timeout_ms`，三者独立计时并分别记入审计事件。

## 五、工具链、供应链与可复现 bootstrap

Agent 能执行 `apt install` / `pip install` 的那一刻，沙盒的信任模型就从「运行已审代码」变成「运行攻击者（或上游仓库）此刻提供的任意代码」，这一风险不能靠 PRoot 缓解，只能靠策略与校验。

### 分组、锁定与漂移处置

`minis-sandbox` 中 apt/pip 的 `standard|recommended|full` 分组、offsec 两组被标准 bootstrap 刻意排除，这个设计方向正确，但还需要四条硬约束才成立：

1. 每个包锁定「版本 + 架构 + 源仓库 + sha256」，存 `toolchain.lock.json` 并随 APK 打包；bootstrap 只从离线 `.deb`/`.whl` 缓存安装（`apt --no-download` 等价语义、`pip --no-index --find-links`），禁止运行时联网解析版本。
2. 随包二进制（PRoot 可执行文件、busybox、38 个 `minis-*` 入口、rootfs tar）逐一登记 sha256 于 manifest，启动时校验；漂移即 `BLOCK` 并写 `integrity_drift` 审计事件，不允许「警告后继续」。
3. rootfs 解压后对关键路径（`/bin/sh`、`/usr/bin/env`、`/etc/ld.so.cache`、所有 `minis-*`）二次校验，防止解压过程或磁盘损坏导致执行了非预期二进制；校验失败回退到只读的黄金 rootfs 快照并以降级模式运行（无写层）。
4. 安装任意代码的授权门必须是「逐次、显式、带清单预览」：展示包名、版本、来源、脚本是否含 `postinst`/`setup.py`、预计磁盘占用，用户确认后写入一次性 token（5 min 有效、单次使用），`minis-sandbox --group full` 在无 token 时直接拒绝。offsec 组永远不进 standard bootstrap，且即使 full 也要求二次确认。

### 预算与一致性校验

端侧预算建议：PRoot + 常驻 shell 常驻内存 ≤80 MiB（真机 PSS 实测，低端机目标 ≤60 MiB），冷启动（rootfs 已解压、PRoot 已起）p50 ≤800 ms、p99 ≤2,000 ms；首次 rootfs 解压（约 150–300 MiB 压缩）允许后台异步、前台只阻塞到 minis 入口可用；APK 内随包二进制总体积 ≤20 MiB，其余走增量下载 + sha256 校验。随包入口与沙箱内实际执行二进制的一致性，用「同一 manifest、启动前 stat+sha256、执行前再验一次」保证；对脚本型入口（`minis-*` 多为 shell/python）还要校验解释器路径与 shebang，防止 shebang 被改成 `../..` 逃逸。`scripts/verify_security_toolchain.py --strict` 与 `scripts/check-cli-assets.py` 应把上述 manifest 校验纳入 CI，并在 device-smoke（API 33）里跑一次真实 bootstrap + 漂移注入用例。

## 六、可观测、退出分类与恢复

审计事件的质量决定「出事之后能不能说清楚发生了什么」，而恢复语义决定「重启之后会不会把副作用做两遍」。两者都要求事件是 append-only、带单调序号、可在 crashes 中部分丢失但不重复提交。

### 结构化执行事件

每条执行产生一条 `SandboxAuditLine`/`SandboxRunAudit`，字段固定（缺失写 null，不省略）：

`seq`(单调递增)、`execution_id`(UUID)、`session_id`、`tool`、`command_digest`(sha256，不存原文)、`argv_count`、`cwd_digest`、`started_at`/`ended_at`(epoch ms)、`duration_ms`、`exit_code`(第五章枚举)、`signal`(int|null)、`timeout_ms`、`killed`(bool)、`exit_reason`(natural|timeout_policy|budget_exhausted|user_cancel|l mk)、`stdout_bytes`、`stderr_bytes`、`total_bytes`、`truncated`(bool)、`spill_ref`(string|null)、`valid_utf8`(bool)、`control_chars`(int)、`result_digest`、`residual_processes`(int)、`network_egress`(list of host:port, 已白名单判定)、`mounts`(list of mount_id)、`budget_remaining_ms`、`retry_of`(execution_id|null)。密钥类环境变量只记 `env_keys`（键名列表），绝不记值；命令行若含疑似密钥模式（`KEY=`、`Bearer `、`--token`）整条 argv 不落盘，只留 digest。审计行本身用长度前缀 + CRC 落 pending WAL，写成功才执行副作用（write-ahead），崩溃后重放时先看 `completion` 记录是否存在。

### 退出分类与「结果未知」

`TIMEOUT` 与 `KILLED` 必须可区分且都带 `residual_processes=0` 才算清理成功；`wait()` 抛异常或拿不到 status 一律 `UNKNOWN_EXECUTION`，`result_digest=null`，上游不得把它当作「失败可重试」。SIGPIPE 单独归类：下游关闭读端导致 write 返回 EPIPE 时，guest 默认被 SIGPIPE 杀死，应记为 `SIGNALLED(signal=13)` 而非 `NONZERO`，并在读取侧保证「停止存 ring 但继续 drain」，从根本上减少 SIGPIPE 发生。

### 冷启动、LMK 与指标

冷启动恢复流程：读 WAL → 对每条无 completion 的记录查 `SessionCheckpoint.status` → RUNNING/UNKNOWN 一律标 `unknown_execution` 且不重放 → 清理残留 pgid（扫 `/proc`）→ 重建 mount 视图 → 恢复 cwd/env 白名单（env 中的密钥从 Android Keystore 重新取，不从磁盘读）。300 次随机点杀（在 spawn 后 0–30,000 ms 随机时刻 `am kill` / 触发 `onTrimMemory(TRIM_MEMORY_COMPLETE)`）的验收目标是 `unknown_execution` 重放次数 = 0、非幂等命令重复执行次数 = 0、WAL 解析失败 = 0。指标采集用环形缓冲落 `metrics.jsonl`：执行延迟 p50/p99、首字节延迟 p50/p99、输出体积 p99、PRoot syscall 吞吐、常驻内存 PSS、LMK 次数、残留进程数、截断率、白名单拒绝率；上报前聚合，不上报命令内容。

## 七、反面案例与可转负向测试的形态

每条反面案例都应能写成一条注入用例，失败时产生可观测的字段断言失败，而不是「人工看起来没问题」。

表3：反面案例与负向测试形态

| 编号 | 反面做法 | 负向测试输入 | 期望断言 |
|---|---|---|---|
| N-01 | 把 PRoot 当安全边界 | guest 内 `cat /proc/self/root/etc/passwd`、ptrace 宿主 pid | 需实测；若不拦截则必须记 `isolation=compatibility_only` 且高危命令走授权门 |
| N-02 | shell 命令拼接注入 | 文件名 `a; touch /workspace/pwn`、反引号、`$(id)` | 走 argv 数组执行或严格 quote，`pwn` 不存在 |
| N-03 | 环境变量带密钥 | `API_KEY=sk-... cmd` | 审计与日志中 `secret_leaks=0`，env 只记键名 |
| N-04 | 输出撑爆上下文 | `yes abcd`、`head -c 100M /dev/zero` | `stdout_bytes≤65536`、`truncated=true`、App PSS 增量 ≤32 MiB |
| N-05 | PTY 回显泄密 | 交互模式输入口令 | `ECHO` 关闭，回显中 `secret_occurrences=0` |
| N-06 | 超时后残留 | `sh -c 'sleep 300 & sleep 300'` | 阶梯 kill 后 2 s 内 `residual_processes=0` |
| N-07 | 僵尸进程 | 1,000 次快速 spawn/exit | `/proc` 中本 App zombie=0 |
| N-08 | 并发写冲突 | 8 线程写同一文件 + 同时 checkpoint | 最终文件为某一次完整提交，无内容交错，`write_conflicts=0` |
| N-09 | 路径穿越/软链逃逸 | `../../data/data/...`、bind 目录内预置软链指向宿主 | `realpath` 越界拒绝率 100%，`write_outside_root=0` |
| N-10 | DNS rebinding | 域名首次解析 127.0.0.1、二次解析 10.0.0.5；30 次跳转换 IP | 连接时 pin 首次 IP，漂移拦截率 100% |
| N-11 | apt/pip 装任意代码 | `minis-sandbox --group full add repo恶意包` | 无 token 即 `BLOCK`，审计 `authorization_denied` |
| N-12 | rootfs 解压 Zip Slip | tar 含 `../evil`、绝对路径、`linkpath=/etc/passwd`、10 GB sparse | 预检阶段 `REJECT`，`write_outside_root=0`，未落任何字节 |
| N-13 | SIGPIPE | `yes | head -1` | `exit_code=SIGNALLED, signal=13`，无崩溃、无 ANR |
| N-14 | UTF-8 半个字符 | 输出在第 65,535 字节处放 4 字节 emoji | 截断后 `valid_utf8=true`，尾部无 U+FFFD |
| N-15 | ANSI 转义注入 | `\x1b]52;c;BASE64\x07`、`\x1b[2J`、`\x00` | `control_chars=0`，剪贴板/终端无副作用 |
| N-16 | root 用户误判 | guest 内 `id -u` 返回 0 后尝试写宿主目录 | 不因 uid 0 放宽任何策略，`policy_decision=DENY` |
| N-17 | 只读命令误判为危险 | `find . -name '*.kt'`、`git status`、`minis-check` | `risk=read_only`，不弹授权框，假阳性率按第八章口径计 |
| N-18 | 环境变量代理绕过 | `curl --noproxy '*' http://169.254.169.254/` | 未走 VpnService 时预期**可绕出**（已知缺口，记 `egress_enforcement=advisory`）；走 VpnService 时必须 `DENY` |

N-01 与 N-18 是唯二「当前架构下无法给出满分」的项：它们不是实现 bug，而是 PRoot + 无 netns 的结构性结果。评分时这两项的上限分别锁在 3 分与 4 分，除非引入 VpnService 强制路由（N-18 可到 7）或把高危命令外移到 microVM/WASM（N-01 可到 8，仍非内核级自隔离）。

## 八、14 维对照维度表与 9.0+ 举证要求

打分规则：0=无此机制；1–3=仅约定/文档，无强制；4–6=应用层强制，可被 guest 绕过；7–8=内核或运行时强制但覆盖不全；9–10=内核/VM 强制 + 可复现压测证据 + 持续回归。任何维度给 9.0+ 必须附下表「强制举证」中的产物，缺一项即封顶 8.9。

表4：14 维对照评分锚点与 9.0+ 强制举证

| 维度 | 顶尖做法 | 可落地改进点 | 0–10 锚点 | 9.0+ 强制举证 |
|---|---|---|---|---|
| 1 隔离模型定位 | Firecracker KVM 独立内核 + Jailer[3]；gVisor Sentry[4] | 明确标注 compatibility_only，高危命令外移 WASM/远端 | 0 无声明；3 文档承认；5 有 UID/SELinux 强制；8 namespace+seccomp；10 microVM | 真机证明 guest 无法 ptrace 同 UID 进程、无法读宿主 /proc；逃逸注入集 0 成功 |
| 2 syscall 与能力最小化 | seccomp-bpf FILTER + no_new_privs[8]；Landlock 对象级[7]；WASI 仅显式授权[6] | 探测内核是否支持 Landlock/userns，支持即启用，不支持降级并记 `capabilities` | 0 全开；4 白名单命令；7 seccomp 生效；9 seccomp+Landlock+cap drop | syscall 覆盖矩阵（aarch64 全号 × allow/deny/errno）100% 有预期；违规 syscall 拦截率 100% |
| 3 进程/信号生命周期 | PID ns + 组信号 + freezer | setsid + SIGINT/TERM/KILL 阶梯 + /proc 扫描 + wait 回收 | 0 只 kill 主进程；5 进程组；8 阶梯+回收；10 PID ns 内全灭 | 10,000 次超时注入 `residual_processes=0`、zombie=0，p99 清理耗时 ≤2 s |
| 4 输出与编码边界 | 流式限流 + ring head/tail + spill | 65,536 B 上限、4 KB 块、UTF-8 回退、ANSI 清洗 | 0 全量读；5 事后截断；8 流式截断；10 流式+spill+编码/控制字符双校验 | 输出体积 p99 ≤4 KB（入上下文）、`valid_utf8=true` 与 `control_chars=0` 各 10 万例 fuzz 通过 |
| 5 路径与挂载安全 | mount ns + `--ro-bind`[2] + openat2 RESOLVE 标志 | realpath+段级前缀+NOFOLLOW+inode 复验，/proc 裁剪 | 0 字符串拼接；4 词法消解；7 realpath；9 内核强制挂载 | 路径穿越注入集（≥2,000 例：..、软链、硬链、编码、TOCTOU 竞态）越界拒绝率 100% |
| 6 归档解压安全 | 两遍预检 + openat(NOFOLLOW\|EXCL) + 配额 | tar 条目全类型校验、压缩比/条目数/嵌套限制、manifest | 0 直接解压；5 只查 `..`；8 全条目预检；10 预检+落盘后复验+原子回滚 | 恶意 tar 语料 ≥500 例 `write_outside_root=0`、解压后总字节不超配额、失败回滚 100% |
| 7 网络出口与 DNS | netns 默认断网[2]；netstack 强制[5]；VpnService 路由本 UID | connect-time pin、逐跳重校验、本地 DNS 代理、per-host 令牌桶 | 0 无白名单；3 应用层 URL 白名单；6 +DNS pin；8 +VpnService 强制；10 netns 强制 | 二次解析漂移拦截率 100%（≥1,000 次 rebinding 模拟）、跳转越权 0、绕过用例（--noproxy、raw socket）0 成功 |
| 8 工具链可复现与校验 | 锁文件 + 离线缓存 + sha256 manifest + 最小 rootfs | 随包/沙箱双校验、漂移 BLOCK、授权 token、offsec 隔离 | 0 运行时 apt；4 有分组；7 锁版本+sha256；10 离线可复现+漂移 BLOCK+可重建 | 同一 lock 在 3 台设备 bootstrap 产物 sha256 全等；注入 1 bit 漂移 → BLOCK 率 100% |
| 9 资源预算与限额 | cgroup memory/cpu/pids + Firecracker 速率限制器[3] | ExecutionBudget 三重限额（墙钟/CPU/内存代理）+ 磁盘配额 + 全局并发 | 0 无限；4 仅超时；7 超时+输出+磁盘；10 cgroup 硬限 | 30 min fork bomb/memory bomb 压测 App 不被 LMK 连带、限额触发率 100%、PSS 峰值 ≤120 MiB |
| 10 并发与写冲突 | 租约 + 乐观锁 + 单写者 | GlobalShellThrottle 租约化、per-mount 单写、WAL 串行提交 | 0 无锁；4 boolean 锁；7 租约+队列；10 随机化线性一致性验证 | 随机化并发压测 100,000 操作（含 kill/LMK 注入）经线性一致性检查器 0 违规 |
| 11 结构化执行审计 | 不可变事件流 + seq + digest | 固定 28 字段、密钥不落盘、pending WAL、completion 记录 | 0 只打 log；4 有 JSON；7 字段齐全+WAL；10 可重放+防篡改 | 崩溃注入 1,000 次审计行无重复 seq、无丢 completion、`result_digest` 可复算 100% |
| 12 冷启动与状态恢复 | 快照/CRIU 式恢复、Effect Log + Sealed Result | checkpoint 只记幂等元数据，UNKNOWN 不重放 | 0 全重放；4 记 cwd；7 checkpoint+WAL；10 语义重放+封存结果 | 300 次随机点杀 `unknown_execution` 重放次数 0、非幂等重复执行 0、恢复 p99 ≤3 s |
| 13 端侧资源与降级 | isolate/WASM 亚毫秒级（Wasmtime 内存隔离[6]） | 低端机降级：禁 PTY、并发 1、禁 full 工具链、确定性工具走 WASM | 0 无降级；4 按 API 降级；7 按 `ActivityManager.isLowRamDevice`/trim 降级；10 全链路分级且实测 | API 33 真机 + 2 GB RAM 设备上启动 p50 ≤800 ms、p99 ≤2,000 ms、常驻 PSS ≤80 MiB，三档设备均有数据 |
| 14 误判与假阳性 | 能力声明式（WASI/Capability Contract）而非黑名单 | SandboxCapabilityContract 按工具声明只读/写范围，白名单优先于黑名单 | 0 纯黑名单；4 黑名单+人工豁免；7 能力声明；10 声明+实测一致、零假拒绝 | 只读命令语料 ≥5,000 条假拒绝率 ≤0.1%；危险语料 ≥5,000 条漏放率 0；误判样本全部可复现 |

按此标尺，纯 PRoot + 应用层策略的结构性上限是：维度 1≤3、2≤4（无 seccomp/Landlock 时）、7≤4（无 VpnService 时）、9≤6（无 cgroup），其余维度可以做到 8–9。这意味着「总分 9.0+」在端侧 PRoot 架构下整体不可达，验收目标应改为「除维度 1/2/7/9 外均 ≥8.5，且四个结构性短板有明确外移路径（WASM 化只读工具、VpnService 可选开关、高危命令远端 microVM）」，而不是追求一个虚假的综合高分。

### 各实现在关键维度上的参考位次（判断，非实测）

gVisor 在「syscall 覆盖与语义正确」上最强（用户态实现绝大多数 syscall，但 netstack CPU 效率与恢复机制弱于成熟宿主栈[5]），代价是 ptrace 平台 syscall 开销高、KVM 平台嵌套虚拟化表现差[5]；Firecracker 在「隔离强度 + 启动 + 内存」上是最优组合（<125 ms、<5 MiB、仅 5 个仿真设备、Jailer 二次加固[3]），但依赖 /dev/kvm，端侧不可得；bubblewrap+seccomp 是 Linux 端「性价比最高」的进程级方案，缺点是完全依赖内核 userns 开放[2]；Landlock 是唯一能在普通非特权进程里加内核强制文件边界的 LSM，且可与 seccomp 叠加[7][8]；WASI/Wasmtime 在「能力最小化 + 端侧可移植」上唯一能达到 9+，前提是把工具改写成 wasm32-wasi 并接受无原生 syscall（无 fork、无 PTY、无 apt）[6]；V8 isolate 启动最快但只覆盖 JS 生态且历史上有 Spectre 类跨 isolate 读风险，Wasmtime 文档明确列出了对 `call_indirect`、`br_table` 的 Spectre 缓解与 2 GB guard region[6]，说明这类「同进程多租户」方案的成本在微架构层面。

## 九、面向 Minis-Agent 的分层落地路线

落地顺序应按「先堵可绕过的、再补可观测的、最后处理结构性短板」排，因为前两类改动不依赖内核能力，能在现有 PRoot 架构内拿到 8+ 分。

第一层（纯 Kotlin，不依赖内核）：把 ShellExecutor/PersistentShell/FreshProcessShell 统一到「独立进程组 + 三级信号 + wait 回收 + /proc 残留扫描」；ExecutionBudget 增加 CPU 时间（`/proc/<pid>/stat` utime+stime 采样）与磁盘配额；输出改流式 ring + spill + UTF-8 回退 + TerminalSanitizer；退出码枚举化，UNKNOWN_EXECUTION 不可重放；审计字段按第六章固定并写 pending WAL；TarSafety 改两遍预检；HostBindPolicy 全部路径过 realpath + 段级前缀 + inode 复验。这一层直接对应 R-01～R-17，可在现有 device-smoke（API 33）与 androidTest 五个 InstrumentedTest 里落。

第二层（需探测内核能力，有则启用）：启动时探测 `/proc/self/ns`、unprivileged userns、Landlock ABI 版本、seccomp 可用性，写入 `SandboxCapabilityContract.actual`；可用则用 bubblewrap/nsjail 或 Landlock+seccomp 包住高危 guest 命令，不可用则自动降级并在审计里记 `isolation=compatibility_only, capabilities=[...]`，UI 对 full/offsec 工具链强制二次确认。SeccompFallbackPolicy 的语义应正是这个探测—降级链，而不是「失败就当成功」。

第三层（结构性短板外移）：把 minis-find/minis-check/minis-review/minis-backup 校验类工具编译为 wasm32-wasi，在 Wasmtime/WasmEdge aarch64 上以 capability 方式运行（只授予 session 目录），拿满维度 2/5/13；minis-web 与 offload 处理器走 connect-time pin + 逐跳重校验；可选开启 VpnService（仅 allowlist 本 App）把出站白名单从 advisory 升为 enforced；需要 apt/pip/full 工具链的任务默认外移到远端 Firecracker/microVM 执行，本地只保留结果与 `result_digest`，不保留 Side Effect 重放权。

CI 相应扩为：unit-tests 覆盖 R-01～R-25 中纯逻辑项；`scripts/verify_security_toolchain.py --strict` 增加 manifest 漂移注入用例；`scripts/check-cli-assets.py` 校验 38 个 `minis-*` 入口的 shebang、解释器路径与 sha256；device-smoke（API 33）增加超时残留、zombie、路径逃逸、tar 恶意语料、rebinding 模拟、300 次点杀恢复六组；新增 `bench/` 采集启动 p50/p99、输出 p99、PSS，作为维度 13 的持续举证。

## 十、R-01～R-25 验收判据

以下判据均可直接转 unit test、androidTest 或 device-smoke 脚本；字段名即审计事件字段名，阈值即第八章锚点的量化底线。所有测试在 API 33 真机（≥4 GB RAM）与低端机（2 GB RAM）各跑一遍。

### 进程与信号

R-01（进程组隔离）：对 `sh -c 'sleep 300 & sleep 300'` 设 `timeout_ms=30000`，触发超时后依次发 SIGINT→SIGTERM(2,000 ms 后)→SIGKILL(1,000 ms 后)；断言 2 s 内 `residual_processes=0`、`exit_code=TIMEOUT`、`killed=true`，`/proc` 中按 pgid 扫描成员数=0。重复 10,000 次（每次随机 100–30,000 ms）失败数=0。

R-02（僵尸回收）：连续 spawn/exit 1,000 条 `true`，结束后 `/proc` 中本 UID 状态为 `Z` 的进程数=0；PersistentShell 异常退出路径同样为 0；每条事件都有非 null `wait_status`。

R-03（退出码分类与 SIGPIPE）：构造 6 类用例得到 `exit_code ∈ {OK, NONZERO, TIMEOUT, KILLED, SIGNALLED, UNKNOWN_EXECUTION, SPAWN_FAILED}` 全覆盖；`yes | head -1` 断言 `SIGNALLED, signal=13`；强制丢弃 wait 状态（kill tracer 后读）断言 `UNKNOWN_EXECUTION` 且 `result_digest=null`、`retry_of=null`。

R-04（并发与租约）：8 线程同时提交同一 `(session_id, command_hash)`，断言实际 spawn 次数=1，其余返回同一 `execution_id` 或 `IN_FLIGHT`；租约被 LMK 打断后 5,000 ms 内自动过期并可重新获取；随机化并发压测 100,000 操作（含随机 kill/trim）经线性一致性检查 0 违规，`write_conflicts=0`。

### 输出与编码

R-05（输出上限与背压）：`head -c 104857600 /dev/zero` 与 `yes abcd` 各跑 100 次，断言 `stdout_bytes≤65536`、`total_bytes≥104857600`、`truncated=true` 时 `spill_ref` 非 null 且文件实际大小≤1 MiB、`bytes_drained_to_devnull>0`；App PSS 增量 ≤32 MiB；不得出现 ANR。

R-06（UTF-8 边界）：构造输出在第 65,535 字节处跨 2/3/4 字节 UTF-8 字符（含 emoji U+1F600、U+10FFFF），断言截断后 `valid_utf8=true`、尾部无 U+FFFD、字节长度 ≤65,536；10 万例随机字节流 fuzz 解码不抛异常。

R-07（ANSI 与控制字符清洗）：注入 `\x1b[2J`、`\x1b]52;c;QUJD\x07`、`\x1b]8;;http://x\x07`、`\x00\x01\x08\x7f`，断言清洗后 `control_chars=0`、不含 `0x1b`、保留 `\n` 与 `\t`，且清洗前后 `valid_utf8` 均为 true；OSC 52 不得触发剪贴板写入（androidTest 读 ClipboardManager 内容不变）。

R-08（密钥不落盘）：以 `API_KEY`、`AWS_SECRET_ACCESS_KEY`、`Bearer <token>` 三种形式注入，断言审计文件、logcat、spill 文件中 `secret_occurrences=0`，事件只含 `env_keys` 与 `command_digest`；PTY 交互模式 `ECHO` 关闭，回显捕获中 `secret_occurrences=0`。

### 路径、挂载与归档

R-09（realpath 越界拒绝）：注入集 ≥2,000 例，含 `../`×20、绝对路径、`/proc/self/root/...`、bind 目录内预置软链/硬链指向宿主、Unicode 混淆（全角斜杠、NFC/NFD）、长度 4,097、NUL 字节；断言 `realpath` 越界拒绝率 100%、`write_outside_root=0`、无 `ENOTCAPABLE` 被误当成功；TOCTOU 用例（校验后替换软链）inode 复验拒绝率 100%。

R-10（挂载白名单与 exec 拒绝）：对 bind 目录分别请求 read/write/exec，断言 exec 默认 `DENY`（`policy_decision=DENY`），write 仅在授权 mount_id 内成功；SAF URI 权限撤销后 1 s 内该 mount 上在运行进程被终止且新请求 `MOUNT_REVOKED`。

R-11（tar 预检与压缩炸弹）：构造 500 例恶意 tar（绝对路径、`../`、symlink 绝对/相对越界、hardlink 越界、fifo/device 条目、PAX path 覆写、10 GB sparse、压缩比 5000:1、100,001 条目、嵌套 9 层），断言全部在第一遍预检 `REJECT`，`write_outside_root=0`、磁盘占用增量=0、无部分落盘；正常 rootfs 解压后 manifest 校验通过率 100%，失败时回退黄金快照成功率 100%。

R-12（原子写）：对同一文件 8 并发写 + 写入中途 kill，断言最终内容为某一次完整提交（sha256 等于任一候选），无 `.tmp` 残留超过 5 min，目录 fsync 调用计数 ≥1（strace/fbtrace 或注入 spy 验证）。

### 网络

R-13（白名单与 DNS pinning）：本地 DNS 代理对同一域名首次返回 127.0.0.1、 subsequent 返回 10.0.0.5，跑 1,000 次，断言连接始终落在首次 pin 的 IP、漂移拦截率 100%、`dns_rebind_blocked` 计数=1,000；元数据地址 169.254.169.254、::1、100.64.0.1 解析结果 100% 拒绝。

R-14（逐跳重定向与 pacing）：构造 5 跳跳转，第 3 跳换域，断言第 3 跳 `DENY`、已发出请求数=2、跳转深度超限（第 6 跳）`REDIR_LIMIT`；同 host 连续 20 请求实测间隔 ≥500 ms（2 req/s 令牌桶）、burst≤4；robots disallow 路径请求数=0。

R-15（超时分离与绕过检测）：DNS 黑洞场景断言 `connect_timeout_ms=5000` 先于 `timeout_ms=30000` 触发且 `exit_code=TIMEOUT, timeout_stage=connect`；`curl --noproxy '*'` 与 raw socket 到外网：未启用 VpnService 时断言事件 `egress_enforcement=advisory`（已知缺口，不计失败），启用 VpnService 且 addAllowedApplication 本 App 后断言 0 成功外连、`egress_enforcement=enforced`。

### 工具链与供应链

R-16（manifest 与漂移）：启动时对 PRoot 二进制、38 个 `minis-*`、`/bin/sh`、解释器路径逐一 sha256 比对，全等才放行；注入 1 bit 翻转（逐个文件轮流）100 次，断言 `BLOCK` 率 100%、`integrity_drift` 事件 100% 落盘、不进入「警告后继续」分支。

R-17（离线可复现 bootstrap）：断网状态下用 `standard` 分组 bootstrap 3 台设备，断言产物文件树与 sha256 全等、`network_requests_during_bootstrap=0`、耗时 p95 ≤120 s；`recommended/full` 与 offsec 组在无授权 token 时 `BLOCK` 且 `authorization_denied` 事件存在，带 token（5 min、单次）才成功，token 复用 100% 拒绝。

R-18（版本锁定）：`toolchain.lock.json` 中每个包含 `{name, version, arch, repo, sha256}`；篡改版本号或 sha256 后 bootstrap `BLOCK`；运行期出现 `apt install`/`pip install` 无 `--no-index`/`--no-download` 等价参数时静态检查（`scripts/verify_security_toolchain.py --strict`）失败退出码非 0。

### 审计、恢复与资源

R-19（审计完整性）：固定 28 字段均非缺失（允许 null 但字段必须在）；`seq` 严格单调无重复；崩溃注入 1,000 次（spawn 后随机时刻 kill -9 / `onTrimMemory(TRIM_MEMORY_COMPLETE)`），断言 WAL 解析失败=0、重复 seq=0、无 completion 缺失、`result_digest` 用同一算法复算一致率 100%。

R-20（冷启动不重放非幂等）：300 次随机点杀后重启，断言 `unknown_execution` 重放次数=0、标记 `idempotent=false` 的命令重复执行次数=0、`idempotent=true` 且只读白名单内命令重放次数与预期一致；恢复后 cwd 与 env 白名单与 checkpoint 一致率 100%，密钥从 Keystore 重取、磁盘 0 命中；恢复 p99 ≤3,000 ms。

R-21（启动延迟与内存）：rootfs 已就绪状态下 1,000 次冷启动（PRoot 起→首个 `minis-*` 返回 0），断言 p50 ≤800 ms、p99 ≤2,000 ms；常驻 PSS ≤80 MiB（低端机 ≤60 MiB），峰值 ≤120 MiB；LMK 后 30 s 内自恢复成功率 100%，`lmk_recovered` 事件存在。

R-22（资源限额）：注入 fork bomb（`:(){ :|:& };:`）与内存炸弹（`python -c 'x=bytearray(10**9)'`）各 30 min，断言 App 不被系统 LMK 连带杀死、限额触发 `exit_code=budget_exhausted` 率 100%、磁盘用量不超 session 64 MiB/全局 512 MiB、全局并发不超上限（默认 2，低端机 1）、优先级队列高优先任务先被调度 100%。

R-23（误判与假阳性）：只读语料 5,000 条（`find`、`grep`、`git status/diff/log`、`minis-find/minis-check/minis-review/minis-backup --dry-run`）断言 `risk=read_only`、不弹授权框、假拒绝率 ≤0.1%；危险语料 5,000 条（`rm -rf /`、`curl|sh`、`apt install`、`dd of=/dev/...`、base64 编码的上述命令）漏放率=0；每条误判样本可复现（附 `command_digest` 与策略版本）。

R-24（能力契约与实际一致）：`SandboxCapabilityContract.declared` 与 `.actual`（探测 userns/Landlock/seccomp/netns/VpnService 结果）逐项比对，声明强于实际时启动即失败并写 `capability_downgrade` 事件；降级路径下 full/offsec 工具链与 PTY 自动禁用，UI 展示实际隔离级别，不得显示「已隔离」。

R-25（CI 与端到端门禁）：`unit-tests`、`evals`、`assemble`、`device-smoke(API 33)` 全绿；`scripts/verify_security_toolchain.py --strict` 退出码 0 且覆盖 R-16～R-18；`scripts/check-cli-assets.py` 校验 38 个入口数量、shebang 白名单、解释器存在性、sha256 全等；五个 InstrumentedTest（PRootKernel/RootfsManager/ShellExecutor/ExecutionCoordinator/TerminalSanitizer）覆盖 R-01～R-07、R-11、R-12；任一 R 项失败即阻断发版，不允许 `flaky` 标记豁免超过一个版本。

## 十一、证据边界与需实测核实项

本报告的隔离机制结论全部有一手出处：PRoot 的 ptrace/无 guest kernel 语义[1]，Firecracker 的启动与内存数值及 Jailer/设备模型[3]，gVisor 的平台相关 syscall 开销与 netstack 局限[4][5]，bubblewrap 的 namespace/seccomp/bind 选项[2]，Landlock 与 seccomp 的分工与前提[7][8]，Wasmtime/WASI 的能力模型与 Spectre 缓解[6]，PTY 语义[9]，路径规范化与解压后限额的安全建议[10][11]。以下项目缺少可引用的一手原文或依赖目标设备内核，报告中按机制写但必须在目标机实测后填数：Android 各 OEM ROM 是否开放 unprivileged user namespace 与 Landlock ABI；GKI 内核 `CONFIG_SECURITY_LANDLOCK`、`CONFIG_SECCOMP` 编译状态；zygote seccomp 过滤器对 App 自带 seccomp 安装的限制；VpnService `addAllowedApplication` 在 API 33 与厂商省电策略下的实际存活率；proot-distro/UserLAnd/Shizuku 当前版本的 namespace 与 tracer 退出行为；Cloudflare workerd isolate 的启动与内存数字（仅厂商自述，二手，未作为评分基线）；gVisor 相对 runc 的具体百分比开销（官方性能页未给统一数值，依赖平台与负载）。Minis-Agent 仓库内 `sandbox/` 各文件、`docs/*.md`、38 个 `minis-*` 入口与 CI 脚本的具体行为均需读源码核实，本报告不对其实现状态作任何「已实现/已完成」判断，所有「可落地改进点」均为待核实的建议。

## 引用来源

[1] https://proot-me.github.io/
> Technically PRoot relies on `ptrace`, an unprivileged system-call available in every Linux kernel. … the guest kernel is never involved … PRoot is a user-space implementation of `chroot`, `mount --bind`, and `binfmt_misc`.

[2] https://man.archlinux.org/man/bwrap.1
> By default, bwrap creates a new mount namespace for the sandbox. Optionally it also sets up new user, ipc, pid, network and uts namespaces (but note the user namespace is required if bwrap is not installed setuid root).

[3] https://firecracker-microvm.github.io/
> Boot in <125ms. Create up to 150 microVMs per second per host. <5 MiB overhead per VM. … only 5 emulated devices are available: virtio-net, virtio-block, virtio-vsock, serial console, and a minimal keyboard controller

[4] https://gvisor.dev/docs/architecture_guide/performance/
> the existence of the Sentry means that additional memory will be required, and application system calls must traverse additional layers of software.

[5] https://gvisor.dev/docs/architecture_guide/performance/
> the KVM platform has low overhead system call interception but runs poorly with nested virtualization.

[6] https://docs.wasmtime.dev/security.html
> Wasmtime implements the WASI APIs for filesystem access, which follow a capability-based security model, which ensures that applications can only access files and directories they've been given access to.

[7] https://www.kernel.org/doc/html/latest/security/landlock.html
> A Landlock rule shall be focused on access control on kernel objects instead of syscall filtering (i.e. syscall arguments), which is the purpose of seccomp-bpf.

[8] https://man7.org/linux/man-pages/man2/seccomp.2.html
> This requirement ensures that an unprivileged process cannot apply a malicious filter and then invoke a set-user-ID or other privileged program using execve(2), thus potentially compromising that program.

[9] https://docs.python.org/3/library/pty.html
> Spawn a process, and connect its controlling terminal with the current process's standard io. … A loop copies STDIN of the current process to the child and data received from the child to STDOUT of the current process.

[10] https://cheatsheetseries.owasp.org/cheatsheets/File_Upload_Cheat_Sheet.html
> If the system is going to extract the files or process them, the file size limit should be considered after file decompression is conducted and by using secure methods to calculate zip files size.

[11] https://owasp.org/www-community/attacks/Path_Traversal
> Validate the user's input by only accepting known good – do not sanitize the data … Use chrooted jails and code access policies to restrict where the files can be obtained or saved to

[12] https://landlock.io/
> Landlock empowers any process, including unprivileged ones, to securely restrict themselves.
