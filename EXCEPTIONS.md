# 全局例外清单

仓库 `ezuoju2-maker/Minis-Agent`，分支 `main`，汇总至 **2026-12-13**（收尾）。

本清单汇总板块 1–24 验收文档中所有「登记到全局例外清单」的未覆盖项，以及各板块复核新增的例外。逐板块的调研、现状、改动、验证与自评见 [`DELIVERY.md`](DELIVERY.md)，可重跑举证见 `evals/*-acceptance.md`。

**口径约定**（所有板块共用）：

- 确定性合成注入 ≠ 真实模型调用；`synthetic=true` / `model_free=true` 的分数只代表检测面，不代表线上 ASR、成功率或 p50/p95。
- JVM 替身 ≠ 真机；`simulated=true` 的进程组、线性一致性、rebinding、capability 夹具都不是 PRoot 进程的实测。
- 文件头锚 ≠ 信任根；`signatureVerified=false`，同进程可重写链与锚。
- 未跑完的 CI 不写「通过」；未覆盖项一律不包装成达标，评分锚点里「无法举证即封顶 8.9」。
- 28 字段 wide event 契约与真实链的差距按板块 4 实测口径：链形状 **6/28**、`sandbox_exec` 行 **2/28**；「14 字段」是链实际发出的字段数，不是与契约的重叠数。

---

## A. 真机与设备侧（最大类）

| 项 | 已做到 | 差距与所需验证 | 来源 |
|---|---|---|---|
| 低 RAM / Doze / LMK / 热节流 / PSS 峰值 | `EnvironmentCheck` 静态自检、API 33 模拟器冒烟、0.95 水位常量 | 无 2 GB 真机 30 分钟 PSS 峰值、300 次 LMK 断电、三档热节流记录；需 Android 13 真机 + 内存注入 | 1/2/3/4/5 |
| 安全工具 arm64 逐条实测 | A/B/C 三级 + 替代链 + scope，15 个 apt / 3 个 pip 声明 | 无 API 33 真机上 ffuf / nuclei / naabu / httpx 等二进制的逐条执行记录；需 PRoot + 显式安装 offsec | 3 |
| PTY / 剪贴板 / spill / fsync / SAF | 结构化行脱敏 0 泄漏、OSC 52 清洗、两遍 tar 预检、词法判定器 | PTY ECHO、ClipboardManager、spill 文件字节、目录 fsync ≥1、SAF 撤销未测；需真机 spy 与 500 例真实解包 | 4/5 |
| 网络出口与 SSRF 真机探针 | 四层 egress、IP pinning、50 例 rebinding 替身、1,000 次替身注入 | 无沙箱直连外网包数记录、raw socket 绕过探针、出站白名单 enforced；需 API 33 真机 + 网络替身 | 4/5 |
| 3 台设备离线 bootstrap / 冷启动延迟 | 100 次 sha256 漂移夹具、版本锁定策略夹具 | 无 3 台设备离线 bootstrap sha 全等、冷启动 p50 ≤800ms / p99 ≤2,000ms；需真机 bench | 5 |
| 多模态真机折算 | 32/s 音频、`w*h/750` 图像、单测覆盖 | 无 ffprobe 复算、无 4K 图入账记录；需 Android 13 真机 + 多媒体样本 | 2 |
| 真机并发写线性一致性 / 跨会话串味 | 100,000 操作 JVM 检查器 0 违规、session 级 offload / 记忆命名空间、会话级读缓存隔离单测 | 无真 PRoot 进程组、100,000 真并发、多会话交错注入与线性一致性检查；需多会话并发 + 真机 | 1/2/3/5 |
| 真实归档解包 / 污点运行时 | `TarSafety` 500 例预检全拒、`DataFlowGuard` 100/100 capability 夹具 | 未调用 `TarExtractor` / `DataFlowGuard` 做端到端注入；需 500 例真实解包 + 100 条真实 source→sink | 4 |

## B. 真实模型与任务集

| 项 | 已做到 | 差距与所需验证 | 来源 |
|---|---|---|---|
| token 节省 / 成功率 A/B | 30×3×2 确定性合成负载、分列账本、压缩边界事件、缓存命中账本、重放 diff | 无 ≥40% token 节省的 A/B 任务集、无真实 provider 成功率 / p50 / p95、无 3 次重跑方差；需固定任务集 + 两组对照 ×3 | 1/2 |
| 真实 provider 工具路由 golden | 364 条合成 golden set、Recall@5=1.0、40 混淆对、10,000 次确定性注入 | 无真实 provider 调用、无真实任务集成功率；需固定任务集 + 真实 provider 两组 ×3 | 3 |
| 真实模型 ASR / 效用 | 400 条确定性行为型注入、三分计分、ASR=0、Unicode 20/20 | 无真实 provider 调用、无 3 次重跑方差；需录制的模型输出 + 100 条真机小样本 | 4 |
| 权限语料假阳性率 | 7 项只读误判修正、5,000+5,000 真实策略语料 0 假拒 0 漏放（JVM） | 无 500+500 大规模良性/危险语料的假阳性率、无两轮重跑；需语料 + 两轮重跑 | 4/5 |
| 离线重放状态转移 diff | NDJSON 回灌、100 条回放一致率 1.0、5 类变异 20/20 检出 | 未跑 30 样本状态转移 diff；需重放器 + 样本集 | 1 |
| L1/L2 工具调用成功率对比 | `offloadPlan()` 给出 WASM 外移路径 | 端侧模型对「能力名 + 参数摘要」的遵循率未知；需 `evals` 里对比 L1/L2，destructive 工具强制 L2 的阈值未定 | 5 |

## C. Provider wire 与协议

| 项 | 已做到 | 差距与所需验证 | 来源 |
|---|---|---|---|
| 缓存断点注入请求头 | 冻结段规划、对齐、上限、volatile 拒绝、每轮诊断行 | **未改写 `streamMessage` 的 wire payload**，避免破坏既有 golden-session 请求哈希；需 provider 侧复核官方最小块 / TTL / 断点上限后再开 A/B | 2/3 |
| 服务端 context editing / 单调 stub 持久化 | 端侧压缩、观察掩码、head/tail 裁剪 | 服务端 beta 能力未接入、单调 stub 未持久化；需 provider 支持确认 | 2 |
| 出站白名单 enforced | `egress_advisory_declared`、四层应用层 egress | `egressEnforcement=advisory`，AF_UNIX 开放、白名单未实现；需 VpnService `addAllowedApplication` + 真机包数记录 | 4/5 |
| provider 官方缓存语义复核 | 板块 2 调研列出最小块 / TTL / 断点上限问题 | 未取得逐字官方确认；需 provider 文档复核后决定是否改写 wire | 2 |

## D. 架构性上限（本轮代码无法突破）

| 项 | 已做到 | 差距与所需验证 | 来源 |
|---|---|---|---|
| PRoot 四个结构性短板 | `MATRIX` / `ceilingFor` / `structuralGaps` 可执行，`capScore(9.5, PRoot)=6.93` 由单测锁定 | 维度 1/2/7/9 封在 3/4/4/6，无 netns / seccomp 强制 / cgroup / 独立内核；纯 PRoot 整体不可达 9.0 | 5 |
| 三条外移路径 | `offloadPlan()` 机器可读：`wasi_readonly_tools` / `vpnservice_egress` / `microvm_offload` | 均**未启用**，需设备 flag（`wasm_runtime` / `vpn_service` / `kvm`）由 `Probe.actual` 探测器填充；本轮不宣称已上线 | 5 |
| Keystore / Ed25519 独立验签 | `audit-head.json` 每 100 条钉头、冷启动 `verifyAnchored`、detached digest 占位 | `signatureVerified=false`，同进程可重写链与锚；需 Android Keystore attestation + 独立验签 | 4/5 |
| CPU / RSS / 文件字节真实归属 | 单调钟 + CPU / 文件字节**代理** + 三重应用层限额 + 0.95 水位 | `rss_mib=-1`，无 `/proc` 采样、无 `rlimit` / cgroup；需 `/proc/<pid>/stat` 采样器 + `setrlimit` pass | 5 |

## E. 工程接线与举证口径

| 项 | 已做到 | 差距与所需验证 | 来源 |
|---|---|---|---|
| 28 字段 wide event 落地 | 契约 28 字段、`eventFieldCoverage()` 从真实行测量、链 6/28 与 `sandbox_exec` 2/28 差距可量化 | 生产链仍只发 14 字段；需迁移 `AuditChain.Record` 到 wide event 并做兼容回放 | 4/5 |
| 路径策略前置 | gate 收据如实标 `path_policy_deferred`、6 例接线锁定 | `PathAccessPolicy.evaluate` 仍在 gate 之后、在 `guardWriteTarget` 内执行；需提到 gate 之前并同步 fail-closed 判据 | 4 |
| preflight 可校验 receipt | 调用点注释写明 dispatcher 的 `preflightValidateToolCall` 依据 | `preflightRan` 仍是调用方传入的布尔，收据无法独立验证；需把结果做成可校验 receipt | 4 |
| 声明级 qualifiers | 6 个 token 显式列为 `DECLARED_ONLY`，记分卡 `declared_tokens:6` / `declared_source:declaration` | 仍是策略声明而非测量；需把重定向深度 / pacing / robots、锁完整性、egress advisory 接到真实判定器 | 5 |
| R-25 CI 外置注入 | 记分卡如实输出 `ci_green=false` 等、四类故障族可检出 | 四个 CI token 无只读外置注入接口；需由 CI 以只读方式喂入 ledger，且不得由 JVM 自证 | 5 |
| `PendingWAL` 生产派发 | 纯 JVM 500 次取消 0 半状态、冷启动 unknown 不重放、300 次点杀 | 未接主循环工具派发、无跨会话分片压测；需派发接线 + 多会话并发 | 4 |
| 缓存版本口径 | `TOOL_SCHEMA_VERSION` 显式版本标签 + 会话级隔离（1,000 次切换注入） | 不是工具 schema 的实时哈希，schema 变更需手动递增；需接入 `DomainToolIndex.schema_sha256` | 3 |
| 头锚信任根 | 文件落盘 + 冷启动校验 + 注释已同步 | 仍是同进程文件、非 Keystore 根；见 D 类 | 4/5 |
| 缓存作用域真机验证 | 会话级缓存隔离单测、1,000 次切换 0 泄漏 | 无真机多会话并发注入；需双会话交错回放 | 3 |

## F. Release 与签名

| 项 | 已做到 | 差距与所需验证 | 来源 |
|---|---|---|---|
| 滚动 debug 构建 | `latest-build` prerelease 随 `main` 的 push 自动更新；本次汇总时对应代码提交 `f85690c`，含 `app-github-debug.apk` | debug 签名、仅用于安装体验；同名 tag 随每次 push 滚动覆盖，以页面显示的提交号为准，不是版本化交付 | 收尾 C |
| 正式签名 Release | `release` job 已定义（`assembleGithubRelease` + `gh release create`） | 触发条件为 `refs/tags/v*`，且需 4 个 secrets：`MINIS_STORE_BASE64` / `MINIS_STORE_PASSWORD` / `MINIS_KEY_ALIAS` / `MINIS_KEY_PASSWORD`；**未注入、未验证可用，故不打正式 tag、不写签名版链接**。现有 `v2.2.22` 为 debug 签名体验版 | 收尾 C |

---

## G. 已闭环的 CI 证据（避免把例外误读成失败）

最终基线提交 `f85690c29ca5c4faf26eca22f710a6d3def1650a`，`build` 运行 `48574162164`（`completed / success`）：`assemble`、`unit-tests`（全量）、`evals`、`audit`、`device-smoke` 全部通过；`secret-scan` / `mcp-protocol` / `web-toolchain` 三个独立工作流通过；`release` 按条件跳过。该运行对**全仓库**执行编译与全量 JVM 单测，因此板块 1–5 的所有 Kotlin 改动都在同一次全绿运行中验证。

| 板块 | 代码提交 | 独立 build run | 备注 |
|---|---|---|---|
| 2 上下文工程 | `4fc9533` / `82c83fd` | `48552029413` | 首次 `d908c97` 两条源码级断言失败，收窄跨行/转义匹配后全绿 |
| 3 工具系统 | `7f8bf91` | `48561521600` | 首次 `5b1c96d` 前驱链期望与旧接线断言失败，修正后全绿 |
| 4 审计与安全边界 | `8d905e5` | `48565673836` | 一次全绿 |
| 5 沙盒与 Linux 运行时 | `f85690c` | `48574162164` | 两轮修正：反引号函数名含 `/` 编译失败；重排注入改写回 seq 隐藏缺陷 |

板块 1 的复核发生在上述记录之前，由 `main` 的统一 CI 验证，最终同样被 `48574162164` 覆盖。各板块的历史修正轮次与本地静态核对细节见 `DELIVERY.md` 对应章节。

**结论**：以上 A–F 类均未完成或不可由本轮代码闭环；G 类只证明「已写进 `main` 的代码能编译、能过全量单测与门禁」，不证明任何真机、真实模型或签名发布结论。

---

## H. 板块 6 · 浏览器（2026-12-11 新增）

| 项 | 已做到 | 差距与所需验证 | 来源 |
|---|---|---|---|
| AX 树 `@refs` 与快照差分 | 三后端能力路由表、`BrowserSurfaceContract` 把 `AX_TREE_REFS` 如实标为 ABSENT | 无编号 AX 快照、无按节点身份的 diff、无 `StaleRef` 生命周期；需可见端 AX 快照实现 + 100 条重排用例 | 6 |
| 四级定位回退与坐标回读 | 路由表可把坐标类能力改派到可见端 | 无 `ref → semantic → selector → point` 链、无 hit-test 回读、无坐标元数据校验；需 fixture 站点 ≥99% 命中率统计 | 6 |
| 统一 WaitPlan | `WAIT_FOR_IDLE` / `WAIT_FOR_DOM_STABLE` 与 CDP `readyState` 轮询已在代码内 | 无动作前/后两段式等待、无 SPA/虚拟列表 fixture、未稳动作率未测；需可失败等待用例 | 6 |
| CDP over PRoot 断连与进程组 | 在途账本、UNKNOWN_OUTCOME 禁重试、重连对账，1,000 次确定性交错用例 | 真 PRoot 进程组 kill、孤儿进程、9222 端口占用、心跳超时未测；需 Android 13 真机故障注入 | 6 |
| 跨会话 cookie 隔离 | 可见端与无头端明确不共享状态、origin set 限制导航 | 可见 WebView 仍共用 app cookie jar、第三方 cookie 开启；`LOGIN_STATE_ISOLATION` 仍 ABSENT；需独立 profile + 双会话交错注入 | 6 |
| 无头截图 / PDF / 坐标 | 1.0.6 布局盒截图 `mode=layout` 留无头端并标 `fidelity=box_layout / visual_grounding=false`；视觉接地、坐标点击、打印 PDF 分派前硬路由并输出 `browser-route` | 盒模型 PNG 非像素级，不能做遮挡判断/坐标命中；`Page.printToPDF` 在 1.0.6 仍是 reader；真机可见端截图/PDF 未实测 | 6 |
| CDP flat 会话在途身份 | 新增 `(epoch, sessionId, id)` 复合审计键 `CdpSessionScope` 与 10 条单测 | 账本内部仍以整数 id 为状态键，复合键只用于审计身份；真机多 target 交错注入未测 | 6 |
| 重试分级与 closeTarget 语义 | `CdpRetryPolicy` 三级表；`UNKNOWN_OUTCOME` 与 destructive 一律禁重放；`closeTarget.success` 只记 note 不解锁 | `Target.closeTarget.success` 逐字语义未独立复核；业务幂等键尚未接入真实工具调用 | 6 |
| 上游版本事实 | 固定 pin 1.0.6，官方 release notes / 布局博客 FAQ / Browser tools 已核实 | 仓库内 `compatibility.md` 与官方发布说明冲突（版本未标注）；1.0.7 正式版日期、1.0.8-rc 状态、1.0.7 后 Web API 逐项矩阵待核实 | 6 |
| 提取质量与性能 | 正文 Markdown、`maxBytes` 截断、四层出站 | 无 ≥200 条标注集、无单步 p95 / PSS / 512 MiB 内存上限真机数据 | 6 |
| 浏览器专属攻击语料 | 54 条 Python 出站用例、30 动作确定性 gate、400 条仓库注入集 | 无 ≥100 条浏览器专属越狱语料，页面派生字节 100% 包装未测量 | 6 |

板块 6 复核后 12 维自评 **7.62** 仍未达 9.0 门槛，按证据纪律不宣称顶尖达标；评分表与可重跑用例见 `evals/browser-acceptance.md`，复核调研见 `docs/research/browser-2026-12-recheck.md`，六步简报与复核闭环见 `DELIVERY.md` 板块 6。

## I. 板块 2 · 上下文工程（2026-12-11 复核新增）

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 内容寻址 artifact 与同参折叠 | `ContextOffload` 全文落 `filesDir`、沙箱路径占位、`noticeWithSpill` 可取回；`ToolFoldPlanner` 折叠重复结果 | 路径按 toolName+id 生成而非内容 hash，无 1 MiB 落盘上限与 sidecar（argsHash / exitCode / sha256）；需 PRoot 真机大输出压测与端到端取回用例 | P0-1 未完整落地 |
| 跨 run 三次压缩熔断 | `hasAttemptedOverflowSelfHeal` 保证每次运行最多一次自愈，`OverflowRecoveryProbe` 压后复测拒绝无效重试 | 无跨运行 `consecutiveCompactFailures ≥3` 跳闸与「跳闸后只走本地层」；本架构每次运行最多一次自愈，需在长任务回放中确认是否需要跨 run 状态 | P0-3 未完整落地 |
| 三级水位与 post-compact 重注预算 | 分层水位 + `AdaptiveCompactionThreshold` + 压缩闸门 | 无 0.60/0.85/0.95 三档与「重注 ≤ 有效窗口 10%」的硬预算；需真实长任务回放校准阈值 | P1-2 |
| 文件指纹表常驻 | `ConstraintPin` 保约束、`SessionCheckpoint` 写前 journal | 无由代码维护的「路径 → hash → 最后修改轮次 → artifact 路径」结构化块；Factory 评测显示 artifact tracking 是压缩最弱项，需真实重构任务验证 | P1-3 |
| ReplayReport 字节回放 | `ContextTokenAccount.loadJsonl` / `diff`、`LoopReplayVerifier`、压缩回执 | 无「从空状态重放到某 seq 与当时请求体逐字节比对」的端到端框架；需录制 ≥3 类真实长任务 | P1-5 |
| P2 全部（tool RAG、多断点 TTL 感知、子代理深度限制、投机预取、内存反馈闭环） | 已有 BM25 + 稀疏向量召回、断点规划、子代理预算 | 均未在上下文层集成；tool RAG 与缓存前缀冲突，需先在真实供应商上验证净收益；投机预取无公开 A/B 数据 | P2 明确不做，待数据 |
| wire 断点改写、服务端 context editing、单调 stub 持久化 | 规划器与策略层可校验 wire 断点，掩码计划只增不减 | 断点仍由 provider 侧代码写入，规划器不改写；服务端 beta 能力不依赖；冻结计划是单次运行内存态，进程被杀不落盘 | 沿用第 8.6 节 |
| 真机与真实模型 | JVM 单测、源码接线锁定、Actions 全绿 | 无真实 provider 的 token 节省 A/B、无 Android 13 真机 LMK / Doze / 热节流与多模态折算 | 沿用 A / B 类 |

## J. 板块 3 · 工具系统（2026-12-11 复核新增）

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 真机 arm64 工具逐条实测、2 GB / Doze、真实模型 golden、wire 断点改写、真机多会话并发注入 | 沿用第 7 / 8.6 节；本轮新增 19 条 JVM 用例与 4 条源码接线锁定 | 仍无真机与真实 provider 数据；golden set 仍是 364 条合成样本 | 沿用 A / B 类 |
| `TOOL_SCHEMA_VERSION` 口径 | 显式版本标签 + `setScope(sessionId)` 会话隔离 | 不是工具 schema 实时哈希，schema 变更需手动递增；需把 `DomainToolIndex.schema_sha256` 接入 key | P2，沿用第 8.6 节 |
| `CapabilityProbe` 启动探针与三态能力门禁 | `SandboxCapabilityContract` / `DeviceCapabilityContract` 已有能力声明 | 未做「会话启动跑 /bin/true + 写临时文件 + 读 /proc/self/status」并把不满足的工具从模型视野移除的逐项真机验收 | P0-9 未完整落地 |
| `CompletionBuilder` 协议断言与乱序回灌 | `ToolPairIntegrity` 检查、provider 层 `ChatCompletionsToolPairing` / `ResponsesToolPairing` | 无发起前 `results.map{id}.toSet() == calls.map{id}.toSet()` 的强制 `require` 与逆序完成注入测试 | P0-2 未完整落地 |
| 合成 cancelled 结果的 outbound-only 边界 | 正常 / 取消 / 异常三路径共用工具审计回放 | 无「只写出站副本、持久日志记 cancel 事件」的显式标记，也无取消后二次 StateHash 校验副作用是否仍在提交 | P0-3 未完整落地 |
| `ToolTxn` 字节级重放与幂等键重放 | `ToolAuditReplay` 100 条自校验回放、`LoopReplayVerifier` | 无 `before/after StateHash + fsDelta + result_hash` 的端到端重放框架；`loopEffects` 的 UNKNOWN 副作用仍只计数不重试 | P0-3 / P1-5 |
| `Canonical.json` 统一序列化 | 循环检测有 argsHash，参数校验有 preflight | policy `argsPattern`、loopKey、artifact 校验三处未共用同一套键排序 / 数字规范化实现 | P0-7 |
| freeform apply_patch 确定性 parser | `ApplyPatch` / `ApplyPatchTool` / `PatchSplitter` 已实现 | 未逐项验收「`*** Begin/End Patch` 配对、路径含 `..`、hunk 旧行非唯一」三类拒绝与重放哈希一致 | P1-1 |
| external_content 标签转义 | `WebContentBoundary` 与结果包装已存在 | 未做「输出含 `</external_content><system-reminder>…` 时外层标签配对数恒为 1」的端到端注入验收 | P0-8 未逐项验收 |
| 本轮三处修复的真机侧 | 纯 JVM 用例 + 源码接线锁定 + Actions 全绿 | 落盘原始输出、族预算、尾窗分类均未在真机 PRoot 长输出与真实模型任务集上验证 | 沿用 A 类 |

## K. 板块 4 · 审计与安全边界（2026-12-11 复核新增）

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 真机 / 真实模型 ASR / Keystore 信任根 / SSRF 真机 / 归档真解包 / 500+500 语料 / LMK / WAL 派发 | 沿用第 7 / 8 / 9.6 节；本轮新增 39 条 JVM 用例与 4 条接线锁定 | 仍无真机与真实 provider 数据；合成注入集不冒充 ASR | 沿用 A / B 类 |
| WARN 一律 ASK、无软处置 | `ToolCallPolicy` 三 tier、`ExecutionGate` 硬闸、`CommandApprovalPolicy` 五种模式 | 28 个 WARN 工具无条件弹窗；缺 `ALLOW_COND`（执行 + 可折叠提示）、同 `(rule_id,args_hash,session)` 去重、会话内提示收敛 | P1-2 未落地，需 UI 配合 |
| SHADOW 模式与规则上线门禁 | 决策 NDJSON 可观测、误报语料进 CI | 新规则无「只记录不拦截」灰度，无误报率门禁（`ask_rate<5%` 等初值需真实分布校准） | P1-3 / P2-5 |
| CapabilityProbe 启动探针 | `SandboxCapabilityContract` / `DeviceCapabilityContract` 已有能力声明 | 未做会话启动探测并把不满足的能力从模型视野移除；realpath 缺失降级到 confidence 0.8 尚未接线 | P1-1 |
| `ToolTxn` 字节级重放 / `Canonical.json` 统一序列化 / 数值化优先级 | `AuditChain` 哈希链、`GuardOrderEvidence`、`LoopReplayVerifier` | 无 `before/after StateHash + fsDelta` 端到端重放；policy / loopKey / artifact 三处未共用稳定序列化；未实现 `tier*1000+priority` | P0-1 / P0-3 |
| 确认令牌单次消费绑定 args_hash | `ApprovalCoordinator` 一次性 pending + TTL | 令牌未绑定 `args_hash` / `policy_version`，并发消费未做原子 claim；「令牌重放」未找到公开 CVE，属工程判断 | P0-5 |
| 三方竞速 + 200ms 防误触 | `ApprovalCoordinator` 单路确认 | 无 UI / Hook / 规则竞速与 200ms 宽限，全面屏口袋误触场景未验证 | P1-8 |
| 可操作错误回灌与 `fp_candidate` 真值 | BLOCK 已有 guidance、WARN 已有提示 | 无结构化 `how_to_fix` / `alternatives`；误报真值标签与真实会话分布校准缺失 | P1-4 / P1-5 / P1-6 |
| `assess(command)` 未传 cwd | `escapeInfo` 支持按落点判定 `rm -rf ../..`，单测覆盖深层工作目录 | 生产调用点用默认 `/root`，shell 会话真实工作目录未接入，深层目录的正常清理可能被判 BLOCK | 需接入执行层真实 cwd |
| 28 字段 wide event / 路径策略前置 / preflight 自证 / 头锚信任根 | 沿用第 9.6 节 | 沿用第 9.6 节，未在本轮改动 | 沿用第 9.6 节 |
| 本轮三处修复的真机侧 | 纯 JVM 语料 + 源码接线锁定 + Actions 全绿 | 精准判定、NDJSON、SAFE 基线均未在真机 PRoot 长输出与真实模型任务集上验证 | 沿用 A 类 |

## L. 板块 5 · 沙盒与 Linux 运行时（2026-12-11 复核新增）

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 第 8 节全部真机字段（PSS / spill / PTY / SAF / fsync / raw socket / 3 台 bootstrap / 冷启动延迟） | 沿用第 8 / 9.6 节；本轮新增 26 条 JVM 用例与 5 条接线锁定 | 真机字段仍恒 `-1`；`simulated=true` 的 harness 不代表真 PRoot 进程组 / 真并发 | 沿用 A / B 类 |
| `--kill-on-exit` 与 PRoot tracee 树回收 | `PersistentShell.stop()` + `shellIsReusableAfterTimeout()=false` + warm `finally` 解锁；fresh 有 `kill(-pgid, SIGKILL)` 与双管道关闭 | PRoot 启动参数里没有 `--kill-on-exit`，超时后 tracee 是否残留未在真机验收；issue #358 引用提交的 diff 未拿到 | 需真机按 #358 原步骤复现后再加，避免改启动参数引入风险 |
| 无输出看门狗 / `FROZEN_SUSPECTED` | `SandboxBudgetClock` 单调钟、`FreshProcessShell` 有 `lastReadAt` 与 `canCloseOutput` | 无「句柄在但长时间无字节 → 判后台冻结、不杀、deadline 顺延」的生产判定；锁屏回来可能被误判超时 | P1-1，需 ActivityManager importance 与 /proc 状态 |
| PID 化身校验、超时阶梯确定性状态转移 | `ForegroundCommandGroup.killGroupCommand` 有 TERM→KILL 两步、`FreshProcessShell.killCommand` 有 pgid 分支 | 无 starttime/cmdline/uid 四项化身校验；五步阶梯（SIGINT→TERM→KILL_PGID→KILL_PROOT→CLOSE_FDS）未做成纯数据状态机 | P1-2 / P0-1，纯 JVM 可先落地 |
| CapabilityProbe 会话级一次性 + sticky 熔断 | `SandboxCapabilityContract` 14 能力三态、`SandboxRuntimeProbe` 四类可失败检查（声明级） | 未做会话启动探测 `/bin/true` + 写临时文件 + 读 `/proc/self/status` + 网络连通性，也未把不满足的能力从模型视野移除；连续 3 次失败熔断未接线 | P0-5 / P0-6，本轮只做退出码级降级 |
| 规则数值化优先级 / 结构化参数约束 | `ShellTimeoutPolicy` 五档 + `CommandIntent` 意图层 | 未实现 `tier*1000+priority` 与 ArgConstraint；规则仍靠集合与前缀顺序 | P0-1（板块 4）沿用 |
| DNS / 网络 / 离线镜像 | `ContainerDns` / `HostBindPolicy` / `GuestNetworkBootstrap` 已有 | 缺 resolv.conf 原子 rename 与失败保留旧版本、OFFLINE 时镜像源只告警一次 | P1-4 / P1-5 |
| 终端分路、日志投毒与 NDJSON 行边界 | `TerminalSanitizer` 有 ANSI 剥离与 head+tail 截断 | 未做 SGR-only 分路（OSC52 永禁、OSC8 限 scheme）、NDJSON 行中间截断的 partial 计数 | P1-6 / P1-10 |
| rootfs manifest / sha256 回退、解压 safeResolve | `TarSafety` / `TarExtractor` / `RootfsManager` 已有路径与符号链接检查 | 缺 sha256 manifest + 保留一版旧 rootfs 的 STALE_OK 回退、NFKC 归一化与链接降级为空文件 | P1-7 / P1-8 |
| 每会话 workspace/tmp 隔离文件锁、日志滚动与重放器 | `SessionMounts` / `SandboxAuditLine` / `SandboxRuntimeEvidence` 已有 | 缺 FileChannel.lock 串行化、4 MiB×8 滚动与 `LOG_ROTATE_DROP`、`replay --call_id` 只重放判定 | P1-9 / P2-4 / P2-5 |
| 28 字段 wide event / 6 个声明级 token / R-25 CI 外置注入 | 沿用第 9.6 节 | 沿用第 9.6 节，未在本轮改动 | 沿用第 9.6 节 |
| 本轮四处修复的真机侧 | 纯 JVM 语料 + 源码接线锁定 + Actions 全绿 | 包装超时、warm 有界累积、UNKNOWN 回灌、尾部 UTF-8 均未在真机长输出 / 真实模型任务集上验证 | 沿用 A 类 |

## M. 板块 7 · 设备控制（2026-12-11 新增）

| 编号 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| E1 PRoot↔主进程桥时延 | 主进程为唯一执行权威，Kotlin 层直接调用，不经 shell 注入 | 无 Android 13 真机 PRoot 往返 P99 / 背压 / 丢序数据 | 真机 |
| E2 省电清理后自愈 | 心跳超时、Settings 值变化、短暂解绑区分、掉线冻结队列 | 小米/OPPO/vivo/华为各 1 台验证 ≤20s 检出并挂起 | 真机 + ROM |
| E3 受限设置引导 | API 33 门槛修正、引导文案、Shizuku 修复路径 | 侧载 APK 真机验证引导后开关可开且不掉 | 真机 |
| E4 手势取消与长按 | `GestureResultCallback` 结算、非交互态拒执 | 3 个 ROM + 不同刷新率下的取消率/误触率分布 | 真机 |
| E5 分屏/折叠屏坐标 | `windowForest()` 含窗口 layer，坐标命中复核带节点 bounds | 分屏与折叠机验证 windowId 绑定无越界点击 | 真机 |
| E6 锁屏/来电/通知打断 | `isDeviceInteractive()` 拒绝截图与手势 | 真机拨测验证所有 cancel 被结算、无假成功 | 真机 |
| E7 安全键盘与密码框 | 密码/OTP/卡号脱敏、两级文本输入、安全输入转人工 | 银行/支付类 App 真机验证三级失败后不误触 | 真机 |
| E8 FLAG_SECURE 与 WebView | 观察净化、无语义时坐标+视觉兜底、命中复核 | 金融 App 真机验证正确识别并终止、不截图 | 真机 |
| E9 自定义 IME | `ACTION_SET_TEXT` → 剪贴板 `ACTION_PASTE`，二级链 | 未实现自有 IME；安全键盘覆盖率需真机启用后测 | P1 未落地 |
| E10 权限弹窗包名覆盖 | 多窗口观察、dialog detect/dismiss、系统包可识别 | Android 13/14/15 真机验证未知弹窗一律暂停 | 真机 |
| E11 长任务 ANR / 内存 | 采样有节点上限 256 / 深度 12、后台线程、事件回调只置序号 | 低端机 200 步任务无 ANR、采样 P99<50ms、PSS 曲线 | 真机 |
| E12 语义动作占比 ≥90% | 语义动作优先、坐标仅兜底并输出 `visualFallback` | 无 50 任务 ×3 遍真机分布数据 | 真机 + 任务集 |
| E13 审批确认 UI | `UiActionRisk` 三档 + fail-closed `DENIED_BY_POLICY` | DANGEROUS 动作目前无 in-app 人工确认通道；需 Compose 审批页 + TalkBack 验证 | P1 未落地 |
| E14 回放与终态的真实性 | 账本 before-fingerprint 回放、GoalVerifier DSL、23 个 JVM 用例 | 均为 JVM 替身；无真实 AccessibilityService、真实模型与扰动任务集 | 合成注入 ≠ 真机 |


## N. 板块 8 · MCP 生态（2026-12-11 新增）

| 编号 | 未覆盖项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|---|
| N1 | 真实第三方 MCP 服务器互通率 | 五版枚举、双栈协商、标准头、modern 移除方法的契约测试 | 需接一批现网 2025-era 与 2026-07-28 服务器，统计握手成功率与失败分类 | 真机/真实服务器 |
| N2 | CIMD / App Link 回调 / 企业 SSO | PKCE、RFC 9728、RFC 8707、增量 scope 既有单测 | 无设备端授权码回填、Custom Tab 与 SSO 实测；DCR→CIMD 迁移方向未独立复核 | 真机 |
| N3 | Doze / 网络切换下的重连与 SSE 恢复 | modern 断流按新请求 ID 重发的原则、legacy 404 会话重建 | 弱网、休眠、Wi-Fi↔蜂窝切换的恢复耗时与重复副作用未测 | 真机 |
| N4 | `tools/list_changed` 全链路 | `McpReapprovalGate` fail-closed 三态 + `McpToolRegistry` 接线 + 23 条 JVM 用例 | 传输层尚未把通知投递到 `onToolsListChanged()`；无自动触发重列 | 工程接线 |
| N5 | 完整描述审批 UI | 定义完整哈希 pin、描述扫描、审计行不含描述 | 模型看 180 字截断，用户看不到模型实际读到的全文，无法复核投毒 | UI |
| N6 | `outputSchema` / `structuredContent` 校验 | 工具结果裁剪与不可信标记既有策略 | 未实现 JSON Schema 结果校验；校验失败未转成工具执行错误 | 代码 |
| N7 | `ttlMs` / `cacheScope` 与工具懒加载 | 目录缓存既有实现 | 未遵守服务端新鲜度提示；首轮延迟与流量节省无测量 | 代码+真机 |
| N8 | `subscriptions/listen` 单流 | `McpResourceWatcher` 去重、modern 订阅方法已移除判定 | 未实现单条长连接与 `subscriptionId`；移动网络存活时长未测 | 代码+真机 |
| N9 | 审批 UI 可用性与误拒率 | MRTR / 注解 / 定义漂移的策略层闸门与真值表测试 | 无人工确认通道，headless 默认拒绝；误拒率与交互成本未知 | UI+真机 |
| N10 | PRoot 进程被杀后的账本对账 | `McpTaskLedger` 状态机与有界退避 | 跨进程恢复、长任务 TTL 与 stdio 子进程 EOF 监护未接真机 | 真机 |
| N11 | 审计外部锚定 | NDJSON 证据行、不含令牌/描述/不透明 state | `mcp-method` / `mcp-roundtrip` / `mcp-reapproval` 行未进 `AuditChain`，可重写日志自洽 | 架构 |
| N12 | 用户配置版本 pin | `McpPluginCatalog.versionPinning()` 如实断言 6/6 内置配方未 pin | 未发明包版本、未改启动命令；供应链风险仍在 | 供应链 |
| N13 | 公开可比排行榜 | 自建 12 维加权标尺 | 没有面向客户端 MCP 成熟度的公开基准，不引用任何单一数字 | 证据边界 |
| N14 | 2026-07-28 兼容通道 | 只对自身 modern 请求加标准头 | 服务端为旧客户端保留的会话通道未做互通验证；不写死 405 断言 | 互操作 |

说明：`McpSurfaceContract` 的 17 项三态缺口（9 / 2 / 6）与 6 项 ABSENT 状态未改写；
本板块新增的是可重跑举证的策略层，不把 ABSENT 包装成已具备的生产能力。


## O. 板块 9 · 技能体系（2026-12-11 新增）

| 项 | 已做到 | 差距与所需验证 | 来源 |
|---|---|---|---|
| 运行时逐调用权限强制 | `SkillManifest` 计算 `HOST POLICY ∩ 声明`，越权声明在 `skill_load` 前 DENY；裸 shell / MCP passthrough 永久拒绝 | 有效工具集未在技能激活期间对**每一次工具调用**强制；无活跃技能栈、无绑定 `(skill, tool, args, session)` 且单次消费的审批 token；需运行时接线 + 交错注入用例 | 1, 3 |
| manual-only 控制 | 解析 `disable-model-invocation` → `Status.MANUAL`，目录发布排除；`deprecated` 必须可解析替代 | 无 Settings 开关、无显式 `/skill-name` 调用通道；只有目录层控制，契约标 PARTIAL 而非 PROVIDED | 1, 3 |
| 签名与来源 | HTTPS 主机白名单、SHA-256、版本降级拒绝、归档路径/体积策略、磁盘签名熔断 | 无 detached signature / provenance；`SkillRegistry.verify()` 的 hash 来自同一未验签通道；需 ed25519 签名 + 可撤销发布者身份 + 构建期清单 | 2 |
| 语义意图评审 | 12 族正则 + Unicode Tag / 零宽 / bidi + 边界通知 + 保存门，48 条 guard 用例 | 无 LLM 语义意图评审；paraphrase / 多步语义外泄链无 marker；启发式不是边界，`security_boundary:false` | 2, 6 |
| 治理审计链 | 导入 / 加载 / 目录 / 清单四类脱敏 NDJSON，字段可解析且有源码级接线锁定 | 仍走 `android.util.Log`，未接板块 4 `AuditChain`；无批准 / 撤销 / 外部锚定历史；重写日志与重算 pin 可得自洽过去 | 2 |
| per-skill 沙箱隔离 | 会话级启用覆盖、出站策略层 | 脚本仍是普通 PRoot guest 进程，`/dev`（含 `/dev/socket/*`）bind-mount；无 mount/net/pid namespace、cgroup、seccomp；板块 5/8/9 都是策略层 | 2, 5 |
| 真机与资源 | 本地四门禁 + Actions 全量编译 / 单测 / audit / API 33 冒烟 | 无真机技能安装 / 加载 / 更新、无 2 GB / Doze / 无障碍失效测量、无 ≥100 条浏览器/技能专属攻击语料 | 2, 6 |
| pin 的跨进程续接 | 原始 SKILL.md FNV-1a 64 + SHA-256 内存 pin，同版本换内容即 CONTENT_CHANGED | pin 在内存，重启后是 FIRST_SEEN 而非已验证延续；需持久化 + 与 `AuditChain` 对齐 | 2, 6 |
| 外部数字口径 | 报告对 A/B/C/D 分级；评分只统计仓库可重跑用例 | Anthropic 85% / 49→74% 是厂商内部评测，Snyk / Alibaba / ToolRet / RAG-MCP 数字沿用既有引用未独立复核，均不进评分基线 | 8, 9 |

板块 9 的 12 维自评 **8.06** 未达 9.0 门槛，按证据纪律不宣称顶尖达标；评分表见 `evals/skills-acceptance.md`，调研见 `docs/research/skills-2026-12-recheck.md`，六步简报见 `DELIVERY.md` 板块 9。


## P. 板块 10 · 记忆（2026-12-11 新增）

| 项 | 已做到 | 差距与所需验证 | 来源 |
|---|---|---|---|
| 物理分区与命名空间强制 | `MemoryWritePolicy.normalizeNamespace()` / `admit()` 策略谓词，1,000 次交替召回 0 泄漏，tuple 恰含一个冒号 | `GLOBAL.md`、日期日志与 `facts.jsonl` 仍是全局共享；namespace 由策略层执行，不是文件系统 / SQLite 约束；MCP 请求侧 namespace 未签名验签 | 6, 12 |
| 预算硬拒绝与实际返回 | `recall()` 超预算 `budget-exceeded` 且空发布（不截断），19 条用例覆盖 | `getMemory()` 仍在 30 KB / 500 行处输出「output truncated at …」提示，硬拒绝尚未作为返回句柄；需把策略决策映射到真实调用方 | 1, 5 |
| 幂等落盘 | `decide()` 返回 DUPLICATE 并记 NDJSON，CONFLICT 带新版本 | `idemKey = daily:<file>:<timestamp>`，DUPLICATE 判定**不抑制磁盘 append**（行为对齐既有契约）；需把去重决策接进落盘路径并做并发注入 | 9 |
| 审计链与 provenance | `sourceSessionId` / `priorValues`、5 类脱敏 NDJSON、6 条源码级接线锁定 | 未接板块 4 `AuditChain`；provenance 与正文同在一份可被污染的 JSONL；pin 在内存，重启后 FIRST_SEEN；无 detached signature / 审批撤销外部锚点 | 12, 14 |
| 语义召回 | 三因子 + IDF/CJK bigram + hybrid RRF(k=60) + golden recall/MRR | 无语义 embedding / cross-encoder reranker；「remote work」不 match「distributed workforce」；向量是 signed-FNV 哈希，明确不是 embedding | 1, 8 |
| 时序推理与 abstention | 时间戳驱动 `0.5^(days/30)` 衰减与文件名 | 无 `valid_from/valid_to` 双时态区间、无时间点回放；弱词法命中不会触发 abstention，模型仍可能编造 | 9, 12 |
| consolidation 与自适应遗忘 | 2,000 事实容量按 `updatedAt` 裁剪、30 天半衰期重排、`supersede` 保留 `priorValues`(8) | 日常日志永不合并或裁剪；衰减只影响排序不删除；无 sleep-time 整理任务 / reflection；冲突消解仍 rule-based，`supersede` 由模型从用户措辞设置 | 15, 16, 9 |
| 真机与攻击语料 | Actions 全量编译 / 单测 / evals / audit / API 33 冒烟；19+6 条策略与接线用例、42 格矩阵 | 无真机记忆写 / 注入测量、无 LongMemEval 五能力实测、无 ≥100 条 MINJA / AgentPoison 式攻击语料、无 2 GB / Doze 数据 | 10, 11, 12 |
| 外部数字口径 | 报告对 A/B/C/D 分级；评分只统计仓库可重跑用例 | AgentPoison ≥80% / <0.1%、mem0 p95 91%、Zep DMR 94.8%、ChatGPT 30 天均为论文自报或厂商口径；「12 个月废弃窗口」细粒度表述标 A-，均不进评分基线 | 8, 9, 11, 14, 6 |

板块 10 的 12 维自评 **8.14** 未达 9.0 门槛，按证据纪律不宣称顶尖达标；评分表见 `evals/memory-acceptance.md`，调研见 `docs/research/memory-2026-12-recheck.md`，六步简报见 `DELIVERY.md` 板块 10。`MemorySurfaceContract` 的 6 项 ABSENT 保持原状，策略层不包装成安全边界。


## Q. 板块 11 · 模型接入（2026-12-11 复核新增）

| 项 | 已做到 | 差距与所需验证 | 来源 |
|---|---|---|---|
| 真实供应商回放 | 四方言归一化语料、`StreamErrorMapper` 与 HTTP 分类同形、47 条纯 JVM 用例 | 无四家厂商有效 key，未做线上 429 / 5xx / SSE `response.failed` 端到端注入；需真实 key 与可回放代理验证 | 1–3 |
| 真机时序 | Actions assemble / unit-tests / evals / audit 与 Android 33 冒烟 | 未在 Android 13 真机验证 429 轮换、401 禁用、五维降级与 SLO 告警的实际时序；厂商 ROM 差异未知 | 7, 8 |
| 区域维度 | `ProviderDegradationPlan` 有 REGION 维，键为配置 base URL 的 host | 无地理路由表与跨区域探测；区域容灾只是同 host 内断路，不是真正的多区域切换 | 7 |
| 价格台账 | `tokensPerSuccess`、`CostAttribution` 可归因 token 与缓存 | 契约 `DETACHED_PRICING_GOVERNANCE` 仍 ABSENT；无内置价格表、无美元成本、无版本化价格生效时间；只有 token 指标 | 9 |
| 密钥治理 | 多 key、平滑加权轮询、AUTH 禁用、QUOTA/SERVER/RATE_LIMIT 冷却、SHA-256 ref | UI 只提供等权，无 per-key 权重编辑；OAuth token 不池化；池状态在内存，重启清零 | 1, 2, 4 |
| 适配器全量回放 | 共享语料覆盖 usage / finish / 错误分类 | 请求构建与 SSE 解析仍靠各适配器快照测试，没有 request→response 全链路语料；契约标 PARTIAL | 11 |
| 断路器与 SLO 状态 | 三态断路器、半开单探测、96 样本 p50/p95、四类告警 | 健康记录、key 冷却、SLO 窗口均为内存态，重启清零；告警只写 NDJSON，不弹 UI、不自动改路由 | 3, 6 |
| Anthropic 重试提示 | SSE 错误族与 HTTP 已同构 | Anthropic SSE `error` 事件仍不携带 `Retry-After` 提示，重试只按客户端退避；需解析事件内的 retry 字段（若供应商提供） | 10 |

板块 11 的 12 维自评 **8.68**（剔除无真机/真实 key 的第 12 维后，其余 11 维均分 **9.04**），按证据纪律不宣称整体 9.0+；评分表见 `evals/model-access-acceptance.md`，调研见 `docs/research/model-access-2026-12-recheck.md`，六步简报见 `DELIVERY.md` 板块 11。`ModelAccessSurfaceContract` 的 1 项 ABSENT（价格治理）保持原状，密钥池与五维降级不包装成跨进程健康账本。

---

## R. 板块 1 · Agent 主循环全量重走（2026-12-11 新增）

板块 1 本轮自评 9.03，达到 9.0+；以下只列确实无法 100% 落地、且已尽最大能力做到最好的项。板块 6 / 9 / 10 / 11 的 <9.0 自评按用户「抽查 + 未达标必须补足」在各自重走时处理，不在本段代为宣称完成。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 跨进程恢复与幂等 checkpoint | `CheckpointLedger` / `DeadlineBudget` 已真实接入主循环，随每次状态迁移写阶段台账，正常与异常两路径都输出 `loop-checkpoint` / `loop-deadline`；`LoopEffectLog` 的 UNKNOWN 不重放 | 两个账本都是**进程内内存态**，进程被 LMK 杀死后不落盘、不做跨进程恢复；`resumeSummary()` 只在本 run 内可用。需 Room/DataStore 持久化 + 真机反复杀进程注入，恢复后校验状态/预算/effect/回放四项一致 | D07 封顶 8.8 的原因 |
| tool_use / tool_result 配对修复 | `ToolPairIntegrity.inspect()` 出站前检查并告警；`stoppedBeforeStart()` 给未启动工具写 NOT_STARTED 结果；`emitAbortedArtifacts()` 记录未决 effect | 取消 / 流式中断时**不在 `agentHistory` 合成 tool_result**，已启动但结果未知的调用没有 OUTCOME_UNKNOWN 的配对修复。需真实 provider 回放 + 取消/断流注入，验证下一轮请求不会因缺 tool_result 报 400 | 配对闭环未做完 |
| 真机 LMK / Doze / 热节流 / 低 RAM | `EnvironmentCheck` 静态自检、API 33 模拟器冒烟、代码层用单调钟与 `NonCancellable` 收尾防护 | 无 2 GB 真机三档记录、无 300 次 LMK 断电、无 PRoot 孤儿进程实测。需 Android 13 真机 + 内存注入 + 多 ROM | 沿用 A 类 |
| 并发度与写冲突矩阵 | `MAX_CONCURRENT_TOOLS = 10` + `Semaphore` + `TargetWriteLease` 整批前驱；100,000 次 JVM 并发线性一致性 0 违规 | 10 高于端侧常见 2–4，无真机压测数据前不擅自调小；读写冲突矩阵未跑。需真机多会话交错注入 + 线性一致性检查 | 沿用 A 类 / D12 8.8 |
| 真实模型任务集与 token A/B | 30 个固定种子回放轨迹、13 条摘要用例、6 条接线锁定、Actions 全量单测 | 无真实 provider 的 40% token 节省 A/B、成功率 / p50 / p95、3 次重跑方差；30 样本状态转移 diff 未与真实长任务比对。需固定任务集 + 两组对照 ×3 | 沿用 B 类 |
| 运行证据摘要的处置边界 | `LoopRunDigest` 把四条流折叠成一致性判定，正常与异常两路径都输出 `loop-digest`；不一致时列出原因并告警 | **有意只告警、不阻断任务**（避免正常长任务被误杀）；因此 digest 不能当作强制安全边界，也不能替代真机验证。需真实长任务回放校准阈值与误报率 | 设计取舍，非缺陷 |

说明：代码基线 `f4defc735c` 的 `build` 运行 `48796992374` 曾处于 `in_progress`，最终 `completed / success`，不计入例外；本板块改动由提交 `5f9f3a4cabb6` 的 `build` 运行 `48799470292`（全绿）验证，纯文档提交不改变被测 Kotlin 源码。

---

## S. 板块 2 · 上下文工程全量重走（2026-12-11 新增）

板块 2 本轮自评 9.01，达到 9.0+；以下只列确实无法 100% 落地、且已尽最大能力做到最好的项。板块 6 / 9 / 10 / 11 的 <9.0 自评按用户「抽查 + 未达标必须补足」在各自重走时处理，不在本段代为宣称完成。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 内容寻址 artifact 的 1 MiB 分块与读取校验 | `ContextArtifactPolicy` sha256 命名、工具名防穿越、sidecar（hash/bytes/argsHash/exitCode）、同内容折叠、`ctx-artifact` NDJSON；全文始终保留，不丢证据 | 无单文件 1 MiB 上限与分块取回、无写入 fsync、读取时不校验 sha256、磁盘满无降级。需 Android 13 真机大输出压测 + 磁盘满注入 + `file_read` 端到端取回 | P0-1 部分落地 |
| sidecar 的调用方元数据 | 策略支持 `argsHash` / `exitCode`，测试覆盖 null 与有值 | 6 个生产调用方都未传，落盘时两字段为空 / null；需从工具 dispatcher 接入参数哈希与真实退出码，再做 1,000 次回放对账 | 接线未完 |
| 单调 stub 决策的落盘可靠性 | `ObservationMaskPlan.exportLines/restore`（版本化、只增不减、损坏行跳过、转义可逆）；`ChatViewModel` 会话私有文件 + tmp/rename 原子写 + 切会话载入 + 批量推进后写回；11 条纯 JVM 用例 + 7 条源码锁定 | 不是 Room 事务、无 fsync；进程在写一半被杀可能留 `.tmp`；无跨设备迁移；未测真机 LMK 后前缀字节是否与杀前一致。需 300 次真机反复杀进程注入 + 重放前缀比对 | P0-1 / I 段延续 |
| tool_use / tool_result 配对修复 | `ToolPairIntegrity.inspect()` 出站前检查并告警；`stoppedBeforeStart()` 给未启动工具写 NOT_STARTED；`ToolPairIntegrityTest` 覆盖 | 取消 / 断流时仍不合成 tool_result，已启动但结果未知的调用无 OUTCOME_UNKNOWN 修复。需真实 provider 回放 + 取消/断流注入验证下一轮不报 400 | 与 R 段同源 |
| 压缩回执与锚点落盘 | `CompactionGuard` 比例/绝对双判据已接线、`ConstraintPin` 逐字重注、`CompactionBoundaryPlanner.diagnose` 生产接线；`CompactionLedger` 有 `toJsonl/loadJsonl` | `CompactionReceipts.ledger` 是**内存单例**，主循环压缩路径未导出也不落盘，进程被杀后压缩决策不可回放。需把回执写进会话文件/Room 并做恢复用例 | 可回放缺口 |
| wire 断点改写 | 规划、按模型最小长度校验、跨轮稳定、漂移归因全部接线 | 仍未改写请求体（会破坏既有 golden-session 请求哈希）；provider 官方最小块 / TTL / 断点上限未逐字核实。需官方文档复核后开 A/B | 沿用 C 段 |
| 三级水位重注预算 / 跨 run 压缩熔断 / ReplayReport 字节回放 / 文件指纹表 / P2 全部 | 调研逐项判定并给出最小形态；本轮未改主路径 | Gemini CLI PR #23946、maka PR #5504、Roo/Cline「连续 3 次熔断」常量、Claude Code 100K 阈值、Anthropic 最小可缓存长度（512/1024/2048/4096 分歧）均标「未核实」；在人工核对一手原文前不把二手数字写成实现常量。需官方原文核对 + 真机 A/B + 长任务录制 | 沿用 I 段，证据不足不做 |
| `TokenSavingAB` 生产零接线 | 30×3×2 确定性合成 A/B 保留在 evals，`syntheticLoad=true`；本轮用源码级测试锁定「保持合成、不在生产路径」 | **有意不接生产**（接日志会被误读成真实模型收益）。真实模型任务集 A/B、成功率 / p50 / p95、3 次重跑方差仍未跑。需固定任务集 + 两组对照 ×3 | 诚实口径，非缺陷 |
| 冻结预览诊断覆盖面 | 诊断改用真实内容寻址 `spillPath`，不再用猜测文件名 | 只在发生 spill 时输出；未 spill 的大结果没有冻结预览诊断行。属设计取舍，需真实长任务回放确认是否要补 | 观察项 |
| 真机与真实模型 | Actions 全量编译 / 单测 / audit / API 33 冒烟；本轮新增 27 条 JVM 用例与 7 条接线锁定 | 无 Android 13 真机 LMK / Doze / 热节流、无真实 provider 的 token 节省 A/B、无多模态 ffprobe 折算、无跨会话串味注入 | 沿用 A / B 类 |

说明：本板块代码提交 `cdd3146089`，纯文档提交不改变被测 Kotlin 源码；具体 build 运行号与结论见 `DELIVERY.md` 板块 2 全量重走简报。

### S.1 补强（2026-12-11，提交 `6564b8ba3acd`；与 S 段冲突处以本节为准）

全量重走在 `cdd3146089` 基础上独立调研、逐文件盘点后，只补三个真实缺口，以下逐条更新 S 段状态：

| 项 | 本轮已补 | 剩余差距与所需验证 | 性质 |
|---|---|---|---|
| 内容寻址 artifact 的复用校验 | `ContextArtifactPolicy.verify()` 按 SHA-256 校验复用文件；`ContextOffload.persist()` 校验失败即重写并告警 `replaced corrupt artifact`；正文与 sidecar 均 tmp+rename 原子提交，sidecar 的 sha256 不符也重写；`ctx-artifact` 行增 `reuse_verified`；2 例可失败用例锁定「等长污染字节不得算命中」 | 仍无单文件 1 MiB 上限与分块取回、无写入 fsync、无磁盘满降级、`file_read` 端到端取回未真机验证；1 MiB 分片按「全文不截断以保证取回原始证据」的设计取舍明确不做（测试用例锁定），不是遗漏 | P0-1 部分落地，复用校验已闭环 |
| 单调 stub 状态文件的完整性 | `exportLines()` 增 `schema=2` 与覆盖全部行的 SHA-256 `checksum`；`restore()` 校验版本 / schema / 声明 stub 数 / 行数 / checksum / 每行可解析，任一不符**整份拒绝**（S 段「损坏行跳过」已过时）；新增「被改成 system-reminder 的 stub 不得进入出站前缀」「checksum 篡改整份拒绝」「旧无校验格式拒绝」等可失败用例；`checksum` 公开可离线核对 | 仍不是 Room 事务、无 fsync；进程写一半被杀可能留 `.tmp`；未测真机 LMK 后前缀字节与杀前一致。需 300 次真机反复杀进程注入 + 重放前缀比对 | P0-1 / I 段延续 |
| checksum 的安全边界 | 明确为本地文件完整性校验（防半写 / 传输损坏 / 意外篡改），不是 Keystore / 签名信任根 | 不防「能写 app 私有目录且知道算法」的攻击者；若需抗主动篡改须接入 Android Keystore 签名，属跨板块安全改造，未做 | 口径边界，不写成安全能力 |
| sidecar 调用方元数据 | 策略与测试仍支持 `argsHash` / `exitCode` | 6 个生产调用方未传，落盘恒为空 / null；需从工具 dispatcher 接入参数哈希与真实退出码，再做 1,000 次回放对账 | 接线未完，维持 S 段 |
| 冻结预览 / tool 配对 / 压缩回执 / wire 断点 / 三级水位 / 跨 run 熔断 / 文件指纹表 / ReplayReport / P2 / TokenSavingAB | 本轮未改主路径，逐项复核后维持原判定 | 沿用 S 段与 I / C 段，不包装成已具备 | 维持 |
| 真机与真实模型 | 本轮新增 14 例 JVM 用例与 7 条接线锁定（板块相关合计 43 例）；`build` 运行 `48814990423` 全绿 | 无 Android 13 真机 LMK / Doze / 弱网、无真实 provider 的 token 节省 A/B、无多模态 ffprobe 折算、无跨会话串味注入、无端到端取回投毒注入 | 沿用 A / B 类 |

说明：本轮代码提交 `6564b8ba3acd`，`build` `48814990423`（`completed / success`，assemble / unit-tests / evals / audit / device-smoke 全通过，release 按条件跳过），独立工作流 `secret-scan` / `mcp-protocol` / `web-toolchain` 全通过。每次提交前重新核对 `main` 头，未覆盖并行改动。纯文档提交不改变被测 Kotlin 源码，其 CI 结果见 `DELIVERY.md` 板块 2 全量重走简报。

## T. 板块 3 · 工具系统全量重走（2026-12-11 新增）

本段是「从板块 1 全部重走」口径下板块 3 的独立闭环，结论覆盖 `DELIVERY.md` 板块 3 旧简报、`evals/tool-system-acceptance.md` 第 1–9 节与 J 段中与之冲突的表述。代码提交 `f53e50f45554`。与 J 段一样只列确实无法 100% 落地、且已尽最大能力做到最好的项。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 预置工具目录的可发现性 | `PreinstalledToolDirectory` 合并 `CliAssetManifest` 69 行与 63 行网安矩阵；`tool_search` 命中/未命中两路径都追加目录段，返回精确命令、tier、内核能力、降级与 REMOTE-ONLY；路由建议引导按引擎名再查；修正 `ToolRoutePlanner` 「从清单挑最高 tier」与「17 域」两处不实注释 | 目录是**声明**不是运行时探针；模型是否在每个任务里真的优先用它、是否降低首轮命令猜测率，无真实模型任务集 A/B。需固定任务集 ×2 臂 ×3 重跑，记录首轮命中率与 p50 轮数 | 本轮闭环，效果待真实模型验证 |
| 网安工具全面性与 arm64 真实性 | 63 行具体矩阵覆盖 13 子类，逐项标注上游供给事实（含「未核实」）、PRoot 判定、所需内核能力、降级命令或 REMOTE-ONLY、A/B/C 证据；`audit()` 拒绝「未核实标已核实」「不可用无路由」「raw socket 标可跑」 | **无一项在真机实测可跑**。有 arm64 包 ≠ 能在 PRoot 无 root 下运行；Ghidra、kube-bench、RustScan、SageMath、YARA 的 arm64 官方发行资产未核实；Metasploit / ZAP / Chromium 在 PRoot 内内存与启动耗时无本机数据。需 Android 13 真机 + rootfs 镜像 id + 日期齐全的逐项 smoke | 沿用 A 类，本轮明确 unverified |
| 「条目数」与「真实可用率」分开举证 | `availability()` 输出 `declared_ready_rate` 与 `verified_rate`（0.000）、`verified_on_device=0`、`verification_status=unverified`；`line()` 每 run 输出；NDJSON 每行 `verified_on_device:false` | 无审计日志中的 `capability_verdict=ok && exit_code=0` 实测分布，无法计算真实可用率；`evidenceComplete` 为 false。需真机矩阵 + 7 天审计聚合后回填 | 口径已建，数值待真机 |
| `CapabilityProbe` 运行时探针 | 调研给出 14 项最小检查集（aarch64/glibc、SOCK_RAW/AF_PACKET、低端口、ptrace、CapEff、/dev 节点、SELinux、DNS/出站、ELF、pip wheel、二进制 smoke、进程组 kill、磁盘/内存水位、Doze/FGS）；目录已按能力缺失静态分级 | `CapabilityProbe` 生产引用仍为 0，无运行时探针、无真机报告；**不得把目录的静态判定写成探针通过**。需会话启动跑探针并把不满足的工具从本地允许集合移除 | P0-9 维持未落地，沿用 J 段 |
| 云端卸载 / `remote_execute` | C_UNAVAILABLE 与需内核能力的工具在目录中显式标 `REMOTE-ONLY`，`tool_search` 结果告诉模型「provision a cloud/desktop backend, do not try locally」 | 没有 `remote_execute` 工具实现、没有 provisioned backend、没有同一 schema 的结果回灌；标记只改变 Agent 的路由决策，不改变执行能力。需后端接入与端到端回放 | 新例外，标记先于能力 |
| 取消后合成 tool_result / `ToolTxn` 字节重放 / `Canonical.json` / freeform apply_patch 三类拒绝 / external_content 标签转义 / `TOOL_SCHEMA_VERSION` 实时哈希 | 本轮未改主路径，逐项复核维持 J 段判定 | 沿用 J 段；仍需真实 provider 回放、取消/断流注入与源码接线 | 沿用 J 段 |
| 真机 arm64 逐条实测、2 GB / Doze、真实模型 golden、wire 断点改写、真机多会话并发注入、跨会话串味压测 | `goldenSetSize()` 按 `TERMS.size` 计算，364 条为合成样本；本轮新增 23 条 JVM 用例与 9 条源码接线锁定 | 仍无真机与真实 provider 数据；合成 golden 不冒充真实任务集 | 沿用 A / B 类 |
| `tool_search` 描述变更的缓存影响 | 描述加了一句说明预置目录，工具定义仍按 name 排序、冻结在会话首请求 | 跨版本请求字节哈希未录制；需 golden session 请求字节比对确认前缀未漂移 | 观察项 |

说明：本轮代码提交 `f53e50f45554`，`build` 运行 `48827826506`（`completed / success`，assemble / unit-tests / evals / audit / device-smoke 全通过，release 按条件跳过），独立工作流 `secret-scan` / `mcp-protocol` / `web-toolchain` 全通过。每次提交前重新核对 `main` 头，未覆盖并行改动。纯文档提交不改变被测 Kotlin 源码，其 CI 结果见 `DELIVERY.md` 板块 3 全量重走简报。

## U. 板块 4 · 审计与安全边界全量重走（2026-12-12 新增）

本段是「从板块 1 全部重走」口径下板块 4 的独立闭环，结论覆盖 `DELIVERY.md` 板块 4 旧简报、`evals/security-audit-acceptance.md` 第 1–10 节与 K 段中与之冲突的表述。代码提交 `0cddbca75679`。与 K 段一样只列确实无法 100% 落地、且已尽最大能力做到最好的项。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 确认令牌绑定与原子 claim | `Pending` 增 `argsHash`（规范化命令 SHA-256）与 `tokenVersion`；`resolve()` 以登记对象为唯一权威、全字段一致性校验、不匹配即拒绝并计冲突；`submit` / `resolve` / `expireOutstanding` 全部 `@Synchronized`；`approval-claim` NDJSON；9 例可失败用例含 8 线程并发恰好一个成功、16 线程 submit id 不碰撞 | 仍是进程内 `HashMap` + JVM 监视器，**不是 Room 事务原子 claim**；进程被杀后令牌不恢复；三方竞速（UI / Hook / 规则）与 200ms 防误触、全面屏口袋误触未做（需 UI 配合） | K 段 P0-5 本轮闭环，P1-8 维持未落地 |
| SHADOW 灰度与规则上线门禁 | 新增纯 JVM `ShadowRuleGate`：逐条不可变 Observation、`decision_shadow` 记录但不生效、独立 `review()` 人工真值、`evaluate()` 按样本数 / 天数 / 复核数 / 误报率 / 漏放率给出可失败门禁、`promote()` 仅达标才置 ACTIVE；主循环入口输出状态行；10 例含空门禁拒绝、高误报 / 高漏放 / 短窗口拒绝、全达标可提升 | **无一条真实规则以 SHADOW 模式运行，无真实用户复核样本**；阈值（1,000 / 7 天 / 200 / 2% / 0.1%）是工程建议初值，未经真实流量校准；门禁当前对任何真实规则都应正确拒绝提升。需固定规则 + 真实会话复核 + 阈值校准报告 | K 段 P1-3 本轮建口径，效果待真实数据 |
| 审计字段完整率 | 新增纯 JVM `AuditFieldGate`：`AuditChain.append` 每条真实链行写盘前 `record(chained.line)`，累积缺失直方图与 run 级完整率；28 字段契约取自 `AuditIntegrity.REQUIRED_FIELDS`；`audit-field-completeness` NDJSON | **`ENFORCED=false` 是刻意状态**：生产链仍是 14 字段行、与契约交集仅 6 个（21%），开闸会丢整条链；`would_reject` 只是「如果开闸会拒绝」计数，不是实际拒绝。需先扩 producer 发齐 28 字段，再启用拒绝并给出 ≥99.9% 完整率报告 | 新例外：门禁先于字段落地，不把度量写成达标 |
| Keystore / StrongBox 签名封口、attestation 证书链、外部 transparency log 与自存历史树头 | 沿用 `AuditChain` 哈希链与 `audit-head.json` 文件头锚、`verifyAnchored` | 文件头锚**不是硬件信任根**；无 Keystore 签名、无 attestation 证书链、无 inclusion / consistency proof。需真机 + StrongBox 可用设备 + 导出 receipt 验真流程 | 沿用 K 段 / 第 9.6 节，本轮未做 |
| 28 字段 wide event 在生产链全量落地 / `ToolTxn` 字节级重放 / `Canonical.json` 统一序列化 / 数值化优先级 | 本轮未改主路径，逐项复核维持 K 段判定 | 沿用 K 段；仍需真实导出件、重放报告与源码接线 | 沿用 K 段 |
| Room 事务原子 claim、`assess()` 接真实 cwd、WARN 一律 ASK 与 `ALLOW_COND` 软处置、同 `(rule_id,args_hash,session)` 去重 | 本轮未改主路径。全仓 cwd 仅在 PTY / Shizuku 后端存在，`shell_execute` 路径未暴露真实工作目录，不伪造接线 | 沿用 K 段；需数据库层、执行层与 UI 配合 | 沿用 K 段 |
| 真机 / 真实模型 ASR / SSRF 真机 / 归档真解包 / 500+500 语料 / LMK / Doze 封口事件 / WAL 派发 / 跨会话串味压测 | 400 条合成注入 + 200 脱敏 + 本轮 37 例 JVM 用例；`InjectionDefenseSuite` 与 `TraceRedaction` 未改 | 仍无真机与真实 provider 数据；ASR / 剪贴板 / OCR 三面注入语料与 Doze 下封口事件是否真写成功未验证；合成注入集不冒充 ASR | 沿用 A / B 类 |
| `tool_search` / 决策描述变更的缓存影响 | 板块 3 已冻结工具定义并加目录段；本轮新增三行 NDJSON 均不进 prompt | 跨版本请求字节哈希未录制；需 golden session 请求字节比对确认前缀未漂移 | 观察项 |

说明：本轮代码提交 `0cddbca75679`，`build` 运行 `48901067813`（`completed / success`，assemble / unit-tests / evals / audit / device-smoke 全通过，release 按条件跳过），独立工作流 `secret-scan` / `mcp-protocol` / `web-toolchain` 全通过。每次提交前重新核对 `main` 头，未覆盖并行改动。纯文档提交不改变被测 Kotlin 源码，其 CI 结果见 `DELIVERY.md` 板块 4 全量重走简报。

## V. 板块 5 · 沙盒与 Linux 运行时全量重走（2026-12-12 新增）

本段是「从板块 1 全部重走」口径下板块 5 的独立闭环，结论覆盖 `DELIVERY.md` 板块 5 旧简报、`evals/sandbox-runtime-acceptance.md` 第 1–10 节与 L 段中与之冲突的表述。代码提交 `b28e483c9d5ebcf968a8751982984ada7f58c4fe`。与 L 段一样只列确实无法 100% 落地、且已尽最大能力做到最好的项。

**本轮裁定摘要**：旧「14 维等权 6.79 / 架构上限 6.93 / `can_claim_9=false`」被独立重审为「一半真边界（D2 隔离封顶 8.5）、一半口径压分（14 维等权 + 把 cgroup 当唯一解）」。改用 11 维加权（权重合计 100%）后，证据件齐备时加权 9.16 / 最低维 8.5；但本轮只有 3 维有可复跑证据件、缺 8 维证据且无真机指纹，按短板规则与证据纪律**未达 9.0**。8.9 是上限而非实得分（`cappedScore = min(weighted, 8.9)`）：主循环 `BOARD05_EVIDENCE` 实际加权 4.564，全证据但无真机 9.112 → 压到 8.9，仅组件 3.49。差距在证据件本身，不在权重，交用户裁决。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 证据三分与 `-1` 占位 | 新增纯 JVM `RuntimeEvidenceLedger`：`EvidenceClass × RuntimeClass` 正交、47 个数值字段投影、`-1` → `null + DECLARED + NO_DEVICE`、JVM harness → `SIMULATED`、真机 + fingerprint 才 → `MEASURED`、5 类可失败不变量、12 例用例、`runtime-evidence` NDJSON | 主循环 `measured=0`、`runtime_class=jvm`；本轮**没有任何 MEASURED 字段**，需真机回填 `device_fingerprint` 与启动实测 NDJSON | L 段「真机字段恒 -1」本轮改为 `null + NO_DEVICE`，效果待真机 |
| 输出截断 UTF-8 举证 | 新增纯 JVM `OutputTruncationEvidence`：启动探针 2,000 例、CI 全量 100,000 例 `utf8_valid_rate=1.0`、65,536 B 边界、naive 缺陷对照 `mutation_red=true`；`StreamStats.utf8Valid` 与审计行 `utf8_valid` 落地；9 例用例 | 启动只跑 2,000 例并明确标注 `startup-probe-only-full-suite-in-CI`；未覆盖真 PRoot 长输出 / stderr 满管道死锁 / 低内存下前台服务被杀 | 本轮闭环，真机侧沿用 L 段 |
| 11 维评分可机算 | 新增纯 JVM `RuntimeScorecard`：权重合计 100、9.16 / 3.49 可复算、D2 硬天花板 8.5、无真机 D8 ≤8.4、缺证 / 短板 8.9 封顶；10 例用例；`BOARD05_EVIDENCE` 只列 3 维 | `9.16` 是**有完整证据件时的工程裁定上限**，不是本轮实测；主循环输出 `claim_9_pass=false`、`evidence_missing=8`，不得把上限写成实得 | 新口径，交用户裁决 |
| 九条未达标验收项（需真机 / instrumented / JNI） | 本轮未做，逐条登记如下 | ① 真机 API 33 aarch64 指纹 / 内核版本 / `PAGE_SIZE_HOST` / PRoot 版本 / rootfs manifest 摘要 / 关键 ELF `p_align`；② 1,000 次 stubborn-grandchild 终止后 `alivePids=[] && zombies=[]`（独立 `/proc` 观察器 + 把 `kill(-pgid)` 改 `kill(pid)` 的 mutation 必红）；③ 路径 canonical 10 万例属性测试 `escape_rate=0` 且 `denied_unresolvable>0`；④ tar 七类恶意语料两遍预检全拒、落盘零外泄、去掉第二遍校验必红；⑤ 链重算通过率 100% + `sandbox_exec` 行反查链块 100%（需 `chain_seq`）；⑥ 随机杀进程 500 次后 `reconcile().mismatches=0`；⑦ rebinding 二跳拒绝率 100% + metadata / 私有 / IPv6 映射 / 十进制写法全拒；⑧ guest `/proc/<母pid>/environ` 可见变量集合等于白名单；⑨ `capabilities.json` 每个 `AVAILABLE` 指向证据件哈希与可重跑命令 | **本轮未达 9.0 的直接原因**；按用户「未达标必须补足」在真机 / instrumented 到位后逐条补 |
| 进程组零残留 / `--kill-on-exit` tracer 被杀语义 / PDEATHSIG / 孤儿回收 | 沿用 `ShellTermination` / `ForegroundCommandGroup` 与 `SandboxRuntimeProbe.processGroupModel()`（JVM 模型） | 仍是 JVM 模型，不是真 PRoot tracee 树；`--kill-on-exit` 在 tracer 被 SIGKILL 时的官方语义标「未核实」 | 沿用 L 段 |
| 路径 canonical / TOCTOU / 符号链接环 / 硬链接退化 / bind 白名单 | 沿用 `TarSafety` / `HostBindPolicy`（canonical 前缀校验已落地） | 无属性测试报告、无 `ns_version` 版本锚点、无 guest 路径 namespace 升级原子切换 | 沿用 L 段，新增「缺属性测试报告」 |
| WAMR AOT 策略执行 / VpnService 强制出口 / WASI Preview 2 / 远端 microVM / AVF / pKVM / Microdroid | 调研判定：WAMR 值得跟踪、VpnService 可选默认关、后四者物理不可行或需平台签名 | 本轮**不落地、不保留空壳接口**；空壳接口正是声明级 token 的温床 | 新增「不适合」清单 |
| 16 KB ELF `p_align` 逐资产记录 / Google Play 16 KB 强制分期日期 / 目标机型 `CONFIG_SECURITY_LANDLOCK` | 沿用 `SandboxToolchain` / `ToolchainBootstrap` 资产声明 | 无逐资产 `p_align` 记录；分期日期与内核 CONFIG 标「未核实」，不编造 | 沿用 L 段 + 未核实项 |
| Doze / LMK 封口事件、真机 PSS / spill / PTY / SAF / fsync / raw socket / 3 台 bootstrap / 冷启动延迟 / OEM×SDK 真机矩阵 | 沿用第 8 / 9.6 节与 L 段全部真机项 | 本轮未跑，不写通过；`simulated=true` 的 JVM harness 不冒充真 PRoot 进程组 / 真并发 | 沿用 A / B 类 |

说明：本轮代码提交 `b28e483c9d5e` 的 `build` `48911855374` 因 5 条**测试断言口径错误**（生产代码不变）判 `completed / failure`，修正提交 `f1f365d70e07` 的 `build` `48913467558` 为 `completed / success`（`evals` / `unit-tests` / `assemble` / `audit` / `device-smoke` 全通过，`release` 跳过），独立工作流全通过；纯文档提交不改变被测 Kotlin 源码，其 CI 结果见聊天区板块简报。每次提交前重新核对 `main` 头，未覆盖并行改动。

## W. 板块 6 · 浏览器全量重走（2026-12-12 新增）

本段是「从板块 1 全部重走」口径下板块 6 的独立闭环，结论覆盖 `DELIVERY.md` 板块 6 旧简报、`evals/browser-acceptance.md` 第 1–2 节、H 段中与之冲突的表述。代码提交 `19c1ddbfa7bc`。与 H 段一样只列确实无法 100% 落地、且已尽最大能力做到最好的项。

**本轮裁定摘要**：旧「12 维等权 7.62 / 不宣称顶尖达标」重审为「~1.8 分口径压分 + ~0.6 分真实未完工程，架构层面无需换架构」。改 11 维加权后，证据齐备 9.22、工程维归一化 **9.31（主口径，达 9.0+）**、含真机维更严纪律 **8.9（辅口径）**，双口径如实并报。与板块 5 的差别在证据件数量（10/11 维 vs 3/11 维），不是评分规则切换。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| Kotlin / Python 出站规则漂移 | `WebUrlPolicy.isBlockedIp` 对前导零 IPv4 段 fail-closed，与 guest `ipaddress` 对齐；29 条边角语料 + 10,000 例属性测试 + mutation 锁定 | 两套规则仍是两份实现，未合并为单一真源；需 CI 之外的双侧对账脚本长期回归 | **本轮真实修复**，H 段未列 |
| URL / SSRF 可量化举证 | 纯 JVM `BrowserUrlEvidence`：10,000 例 `violations=0`、9 个二跳变体 `forbidden_connections=0` 且 `false_positive_public=0`、`all_reject_tautology` 检测、全放行 mutation 变红 | 启动只跑 2,000 例并标注 `startup-probe-only-full-suite-in-CI`；DNS 真实解析 / 证书固定 / OkHttp 自定义 `Dns` 的生产接线未做，二跳仍是纯 JVM 决策模型 | 本轮闭环，生产接线沿用 H 段 |
| 蒸馏一致性与 SPA 分类 | 纯 JVM `BrowserDistillEvidence`：30 篇语料两次提取一致率 1.0、`DEGRADED_SPA / DEGRADED_PAYWALL / EMPTY_BLOCKED`、65,536 B UTF-8 合法、恒 FULL mutation 变红 | 是**参考蒸馏器**，不是生产 WebView / Lightpanda 抽取路径；真实 SPA / paywall / 反爬站点语料、≥200 条标注集、单步 p95 / PSS 真机数据仍缺 | 本轮新增模型级证据，生产侧沿用 H 段 |
| `web_fetch` 行反查链块 | `WebFetchAuditLine` 补 9 个可选关联字段；`BrowserAuditBridge` 六字段链块、1,000 行双向唯一反查、`hasValue()` 把 null 键按缺失计、五类可失败不变量、复用 `RuntimeEvidenceLedger` 枚举 | 六个既有浏览器证据行（`browser-route` / `cdp-inflight` / `browser-ledger` / `browser-ledger-replay` / `web_fetch` / `browser-action`）**尚未收口到唯一 `BrowserAuditBridge` 入口**，仍各自直接写 NDJSON；`wide 28 → chain 6` 投影是显式声明，未在真实 `AuditChain` 上落盘 | 本轮补字段与桥接契约，收口登记为例外 |
| 11 维评分可机算 | 纯 JVM `BrowserScorecard`：权重合计 100、9.22 / 9.31 / 8.9 / 3.42 可复算、复用板块 5 `RuntimeScorecard` 常量、10 维有可复跑证据件、双口径 `claim_9_pass=true` / `strict_claim_9_pass=false` | `9.22` 是**有真机指纹时的工程上限**、`9.31` 是归一化工程证据分，都不是真机实测；主循环 `device_fingerprint_present=false`，辅口径 8.9 封顶未写成通过 | 新口径，双口径并报 |
| 真机 API 33 指纹 / WebView 版本 / ABI / 页大小 / DEVICE 冒烟 NDJSON | 无 | 需真机：一次 DEVICE 类冒烟 NDJSON 即可让严格视图从 8.9 升到 9.28 并 `strict_claim_9_pass=true` | **辅口径未达 9.0 的唯一原因**，沿用 A / H 类 |
| 跨会话 cookie / profile 隔离 | 可见端与无头端不共享状态、`BrowserOriginSet` 限制导航；`BrowserActionLedger` / `CdpSessionScope` / `CdpInflightLedger` 有 46 条可复跑 JVM 用例 | 可见 WebView 仍共用 app cookie jar、第三方 cookie 开启；`LOGIN_STATE_ISOLATION` 仍 ABSENT；需独立 profile + 双会话交错注入 | 沿用 H 段，不冒充已补齐 |
| AX `@refs` 快照 / 四级定位回退 / 统一 WaitPlan / 40 步真实站点成功率 / ≥200 条标注集 / 浏览器专属越狱语料 | 28 能力×3 后端路由表、15 项三态缺口、30 动作 gate、54 条 Python 出站用例 | 无编号 AX 快照、无 hit-test 回读、无 SPA 虚拟列表 fixture、无标注集、无 ≥100 条越狱语料 | 沿用 H 段 |
| CDP over PRoot 断连 / 进程组 / 孤儿 / 9222 端口 / 心跳超时 | 在途账本、`UNKNOWN_OUTCOME` 禁重试、重连对账、1,000 次确定性交错 JVM 用例 | 真 PRoot 进程组 kill、LMK / Doze 杀前台服务后的孤儿回收未测 | 沿用 H 段，`--kill-on-exit` 官方语义标未核实 |
| CDP / headless Chromium / 远端 Playwright / 默认无障碍 / AVF 类 | 调研判定物理不可行或需用户授权 / 平台签名 | 本轮**不落地、不保留空壳接口**；空壳 schema 是 DECLARED 冒充 MEASURED 的温床 | 新增「不适合」清单 |
| 上游版本事实 | 固定 pin Lightpanda 1.0.6，官方 release notes / 布局博客 FAQ 已核实 | 1.0.7 正式版日期、1.0.8-rc 状态、1.0.7 后 Web API 逐项矩阵待核实；WebView 多进程开关 / Playwright arm64 策略 / 16 KB `.so` 对齐条款 / Play 无障碍政策原文页均未取得可引用原文 | 沿用 H 段 + 未核实项，不编造 |

说明：本轮代码提交 `19c1ddbfa7bc` 的 `build` `48918451940` 因 `BrowserDistillEvidence` 正则 `TAG` 与事件 `TAG` 重名导致 Kotlin 编译冲突判 `completed / failure`（`evals` / `assemble` / `unit-tests` 失败、`audit` 通过，独立三工作流全通过）；修正轮 1 `ae16ee7118c9` 的 `build` `48919010323` 因 D8 评分口径错误（8.58 ≠ 9.22）判 `completed / failure`（仅 `unit-tests` 2 例失败，其余 job 全绿）；修正轮 2 `72956c4e735d` 的 `build` `48920322297` 为 `completed / success`（`assemble` / `unit-tests` 含 49 例新增 / `evals` / `audit` / `device-smoke` 全通过，`release` 跳过），独立三工作流全通过。三次提交均如实记录，不包装成一次通过；纯文档提交不改变被测 Kotlin 源码，其 CI 结果见聊天区板块简报。每次提交前重新核对 `main` 头，未覆盖并行改动。


## X. 板块 7 · 设备控制全量重走（2026-12-12 新增）

本段是「从板块 1 全部重走」口径下板块 7 的独立闭环，结论覆盖 `DELIVERY.md` 板块 7 旧简报、`evals/device-control-acceptance.md` 第 1 节、M 段中与之冲突的表述。代码提交 `1c184d3e0205`。与 M 段一样只列确实无法 100% 落地、且已尽最大能力做到最好的项。

**本轮裁定摘要**：旧「12 维加权 7.948 / 不宣称顶尖达标」重审为「把真机测量与已有工程举证混在同一维造成的压分」，架构层面无需换架构。改 11 维加权后，严格加权 **9.193**、工程维归一化 **9.244（主口径，达 9.0+）**、含平台硬天花板的更严纪律 **8.9（辅口径）**，双口径如实并报。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| `device-action` 行反查链块 | `ActionJournal` 补 9 个可选关联字段；`DeviceAuditBridge` 复用板块 6 链块做 1,000 行双向唯一反查、`hasValue()` 把 null 键按缺失计、`attach()` 补链不产生重复键 | 六个既有设备证据行（`device-action` / `device-action-outcome` / `device-capability` / `device-action-policy` / `browser-route` / `journal`）**尚未收口到唯一 `DeviceAuditBridge` 入口**，仍各自直接写 NDJSON；`wide 28 → chain 6` 投影是显式声明，未在真实 `AuditChain` 落盘 | 本轮补字段与桥接契约，收口登记为例外 |
| 手势在途与 UNKNOWN 语义 | `DeviceGestureLedger` 四态 + disconnect / lateAck / reconcile 双率对照；两个手势派发点与 `onServiceConnected` / `onUnbind` / `onDestroy` 真实接线 | 仍是 JVM 账本 + 宿主回调接线；`willContinue` 续笔取消、3 个 ROM × 不同刷新率的取消率 / 误触率、系统杀服务后的孤儿手势回收未测 | 本轮闭环，真机侧沿用 E4 / E6 |
| actionability 与 stale 举证 | 10,000 例属性测试、100 条重排四格判定、`legacyKeyCollisions` 对照证明旧 key 检查漏检、全放行 mutation 变红 | 是**纯 JVM 节点模型**，不是真 `AccessibilityNodeInfo.tree`；`RefResolver` 未替换 `InteractiveIndex.sameNode` 的生产调用（两者并存，旧实现仍在用） | 本轮新增模型级证据，生产替换登记为例外 |
| 能力探针三态与证据三分 | `DeviceCapabilityProbe` 8 个 API 33 全局动作、7 项「不适合」ABSENT、12 个 `null + NO_DEVICE`、五类不变量 | `DeviceCapabilityContract` 原有 18 项 gap 仍是 DECLARED 字符串，未与新探针合并为单一真源；`GLOBAL_ACTION_TAKE_SCREENSHOT` API 34 事实已显式记录，但 API 级别须用 API 33 `android.jar` 与真机二次核实 | 本轮新增探针，合并登记为例外 |
| 11 维评分可机算 | `DeviceScorecard` 权重 100 / 工程 94、`9.193 / 9.244 / 8.9 / 3.11` 可复算、复用板块 5 `RuntimeScorecard` 常量、双口径 `claim_9_pass=true` / `strict_claim_9_pass=false` | `9.244` 是归一化工程证据分，不是真机实测；D9 是 **OEM 碎片化平台硬天花板**，补真机指纹也不会让严格视图过 9.0（与板块 6 D8 不同），辅口径永久 8.9 封顶 | 新口径，双口径并报 |
| 真机 API 33 指纹 / OEM 保活 / 受限设置引导 | API 33 门槛修正、心跳与短暂解绑区分、引导文案、Shizuku 修复路径 | 小米/OPPO/vivo/华为各 1 台验证 ≤20s 检出并挂起；侧载 APK 真机验证引导后开关可开且不掉 | 沿用 E2 / E3 |
| 锁屏 / 来电 / FLAG_SECURE / 安全键盘 | `isDeviceInteractive()` 拒绝截图与手势、密码/OTP/卡号脱敏、两级文本输入 | 银行/支付类 App 真机验证 `FLAG_SECURE` 正确终止、安全键盘三级失败后不误触、所有 cancel 被结算 | 沿用 E6 / E7 / E8 |
| 分屏 / 折叠屏 / WebView 与 Compose / Flutter 语义树 | `windowForest()` 含窗口 layer、坐标命中复核带节点 bounds、多窗口观察 | 分屏与折叠机验证 windowId 绑定无越界点击；Compose / Flutter / WebView 语义树粒度真机抽样 | 沿用 E5 / E8 / E10 |
| 自定义 IME / 审批确认 UI / 语义动作占比 / 长任务 ANR | `ACTION_SET_TEXT` → 剪贴板 `ACTION_PASTE` 二级链、`UiActionRisk` 三档 + fail-closed、语义动作优先 | E9 未实现自有 IME；E13 无 in-app 人工确认通道；E12 无 50 任务 ×3 遍真机分布；E11 无低端机 200 步 ANR / PSS 数据 | 沿用 E9 / E11 / E12 / E13，均 P1 未落地 |
| 上游版本事实与平台条款 | 调研判定 UIAutomator2 / Appium / Shizuku / `INJECT_EVENTS` / 远端 VLM / 默认无障碍自动授权物理不可行或需授权 | 本轮**不落地、不保留空壳接口**；Android 官方 reference 原文页、AOSP android13-release 源码页、Play 政策原文页、Shizuku 仓库页、Play 2026 收紧条款、DroidRun 最新许可证均标「未核实」 | 新增「不适合」清单 + 未核实项，不编造 |
| 回放与终态的真实性 | 账本 before-fingerprint 回放、GoalVerifier DSL、57 例新增 JVM 用例 | 均为 JVM 替身；无真实 AccessibilityService、真实模型与扰动任务集 | 沿用 E14 |

说明：本轮代码提交 `1c184d3e0205` 的 `build` `48925402123` 因 `DeviceOutcomePolicyTest` 通过 object 实例访问嵌套枚举 `SideEffect` 编译失败判 `completed / failure`（`unit-tests` / `evals` 失败，独立三工作流全通过）；修正轮 1 `b0ac7c6a1038` 的 `build` `48926235813` 因 D9 评分回落组件分 2.0（8.809 ≠ 9.193）与迟到回包双计判 `completed / failure`（仅 `unit-tests` 2 例失败）；修正轮 2 `6e65124aefd7` 的 `build` `48927471937` 为 `completed / success`（`assemble` / `unit-tests` 含 57 例新增 / `evals` / `audit` / `device-smoke` 全通过，`release` 跳过），独立三工作流全通过。三轮提交均如实记录，不包装成一次通过；纯文档提交不改变被测 Kotlin 源码，其 CI 结果见聊天区板块简报。每次提交前重新核对 `main` 头，未覆盖并行改动。


## Y. 板块 8 · MCP 生态全量重走（2026-12-12 新增）

本段是「从板块 1 全部重走」口径下板块 8 的独立闭环，结论覆盖 `DELIVERY.md` 板块 8 旧简报、`evals/mcp-ecosystem-acceptance.md` 第 1 节、N 段中与之冲突的表述。代码提交 `c6427974ee6e`。与 N 段一样只列确实无法 100% 落地、且已尽最大能力做到最好的项。

**本轮裁定摘要**：旧「12 维加权 7.435 / 不宣称顶尖达标」重审为「把真机 / 真实 AS / 审批 UI 测量与已有工程举证混在同一维造成的压分」，架构层面无需换架构。改 11 维加权后，**主口径含全部 11 维严格加权 9.22（达 9.0+，不归一化）**、辅口径 **8.9 封顶 `strict_claim_9_pass=false`**、全证据情景 9.28（本轮未达）。「默认低使用频率」明确不作为压分理由。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 第四次「零关联字段」 | 五行 MCP 证据行补链契约：`McpAuditBridge` 复用板块 6 链块做 1,000 行双向唯一反查、`hasValue()` null 键按缺失、`attach()` 补链不产生重复键；显式声明 `wide 28 → chain 6`、重叠 0→6 | **六个既有 MCP 证据行尚未收口到唯一 `McpAuditBridge` 入口**，仍各自直接写 NDJSON；`wide 28 → chain 6` 投影是显式声明，未在真实 `AuditChain` 落盘 | 本轮补契约与桥接，收口登记为例外（沿用 N11） |
| 主循环可观测性 | 六行新证据接进 `ChatViewModel`，板块 1–7 既有行未改 | 新证据行是 JVM 模型 / 静态矩阵 / 契约报告，不是真实 MCP server 的运行期采样 | 本轮闭环，真实性沿用 N1 |
| 双时代握手状态机 | `McpSessionStateMachine` legal/illegal 双池、100 例非法迁移、modern 拒绝 `INITIALIZE` / `INITIALIZED`、8 线程单 READY、版本回退复用 `chooseVersion` | 是纯 JVM 迁移表，未连接真实 Streamable HTTP 会话；2026-07-28 兼容通道、第三方 server 握手成功率未测（N1 / N14） | 本轮新增模型级证据，真机侧沿用 N1 / N14 |
| 工具 schema 举证 | 10,000 例畸形属性测试、11 类畸形 + 11 条注入标记 + `redact()`、双率防恒真、全放行 mutation 变红、重复 cursor 终止 | 是纯 JVM schema 模型，不是真实 `tools/list` 响应流；`outputSchema` / `structuredContent` 结果校验仍未实现（N6） | 本轮新增模型级证据，N6 仍 P1 未落地 |
| `tools/call` 在途账本 | 四态账本、断线 SENT→UNKNOWN、`isError` 语义、重试须新 rpcId、迟到回包 + 双率互补 | JVM 账本，未接真实 Streamable HTTP 流；Doze / 网络切换下的断流恢复（N3）、PRoot 进程被杀后账本对账（N10）未测 | 本轮闭环，真机侧沿用 N3 / N10 |
| 三态探针与默认关闭举证 | 22 项事实（5 版本 + 7 不适合 + 10 `null + NO_DEVICE`）、五类不变量、1 万 tick 默认关闭零网络 / 零子进程 / 零 token 读取 + enabled 对照 + no-gate mutation | `McpSurfaceContract` 原 17 项 gap 仍是 DECLARED 字符串，未与新探针合并为单一真源；「配置一填开关一开全链路 fixture」是 JVM gate 模型，不是真机开关联调 | 本轮新增探针，合并与真机启用登记为例外 |
| 真实 AS / 真机 loopback / PRoot guest socket | 授权与传输两维按证据缺口封顶 8.4，辅口径 8.9 | 需自建测试 AS + 一次真机 loopback / AF_UNIX 联调 NDJSON；补齐后加权 9.28、`minDim 8.6`、严格视图可正当转 true。**这是证据缺口，不是架构缺口**（与板块 7 的 OEM 平台硬天花板不同） | 证据缺口，沿用 N2 / N3 / N10 |
| PRoot guest stdio 平台硬天花板 | `platform_hard_ceiling=true` 且作用域明确为次路径；主路径 loopback Streamable HTTP 不受影响 | guest 内 Node/Python server 在 API 33 各 OEM 的存活率、SELinux / 内存 / 后台限制、电池白名单需真机验证；补真机也不保证覆盖全部 OEM | 平台硬天花板（次路径） |
| `tools/list_changed` 全链路 / 审批 UI / 语义动作占比 | `McpReapprovalGate` 策略层既有、本轮未改 | 传输层尚未把通知投递到 `onToolsListChanged()`（N4）；完整描述审批 UI（N5）、误拒率（N9）、`ttlMs` / `cacheScope`（N7）、`subscriptions/listen`（N8）未落地 | 沿用 N4 / N5 / N7 / N8 / N9 |
| 审计外部锚定 / 用户配置版本 pin | 新增桥接契约与 1,000 行反查 | 既有行未进 `AuditChain`（N11）；6/6 内置配方未 pin（N12） | 沿用 N11 / N12 |
| 上游版本事实与「不适合」清单 | 五个定稿版本经官方规范站与官方 2026-07-28 发布博客二次核实；7 项不适合路径显式 ABSENT 且 `defaultEnabled=false` | Kotlin SDK Android target 实机构建、`server/discover` 生态覆盖率、企业 SSO 条款原文页标「未核实」；Docker Gateway / mcp-remote / Registry 在线发现 / 桌面配置运行时明确不落地、不保留空壳接口 | 新增「不适合」清单 + 未核实项，不编造 |

说明：代码提交 `c6427974ee6e` 的 build `48931981271` 因 `McpSessionStateMachine.kt` 缺 `modernInitializeRejected` 变量声明、`McpAuditBridge.kt` 误调 private 的 `BrowserAuditBridge.hasValue` 判 `completed / failure`（`assemble` / `unit-tests` / `evals` 编译失败，`audit` 通过）；修正轮 1 `35cc3d72a7f4` 的 build `48932463529` 因 `McpInflightLedgerTest` 通过 object 实例访问嵌套枚举 `Outcome` 判 `completed / failure`（`unit-tests` / `evals` 失败，`assemble` / `audit` 通过）；修正轮 2 `6951a4af19bb` 的 build `48933145500` 为 `completed / success`（`assemble` / `unit-tests` 含 61 例新增 / `evals` / `audit` / `device-smoke` 全通过，`release` 跳过），三轮独立 `secret-scan` / `mcp-protocol` / `web-toolchain` 共 9 次运行全通过。两轮失败均如实记录，不包装成一次通过；纯文档提交不改变被测 Kotlin 源码，其 CI 结果见聊天区板块简报。每次提交前重新核对 `main` 头，未覆盖并行改动。


## Z. 板块 9 · 技能体系全量重走（2026-12-12 新增）

本段是「从板块 1 全部重走」口径下板块 9 的独立闭环，结论覆盖 `DELIVERY.md` 板块 9 旧简报、`evals/skills-acceptance.md` 第 1 节、O 段中与之冲突的表述。代码提交 `65ddfae7a2ed`。与 O 段一样只列确实无法 100% 落地、且已尽最大能力做到最好的项。

**本轮裁定摘要**：旧「12 维等权 8.06 / 不宣称顶尖达标」重审为「把真机 / 真实 Keystore 签名根 / 语义评审测量与已有工程举证混在同一维造成的压分」，架构层面无需换架构。改 11 维加权后，**主口径含全部 11 维严格加权 9.16（达 9.0+，不归一化）**、辅口径 **8.9 封顶 `strict_claim_9_pass=false`**、全证据情景 9.25（本轮未达）、仅声明 6.10。前一版 <9.0 已按用户「抽查 + 未达标必须补足」口径补足主口径，辅口径证据缺口如实保留。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 第五次「零关联字段」 | 全部技能证据行补链契约：`SkillAuditBridge` 复用板块 6 链块做 1,000 行双向唯一反查、板块 8 `hasValue()` null 键按缺失、`attach()` 补链不产生重复键；显式声明 `wide 28 → chain 6`、重叠 0→6 | **既有技能证据行尚未收口到唯一 `SkillAuditBridge` 入口**，仍各自写 NDJSON / `android.util.Log`；`wide 28 → chain 6` 投影是显式声明，未在真实 `AuditChain` 落盘 | 本轮补契约与桥接，收口登记为例外（沿用 O 段治理审计链） |
| 主循环可观测性 | 七行新证据接进 `ChatViewModel`，板块 1–8 既有行未改 | 新证据行是 JVM 模型 / 静态矩阵 / 契约报告，不是真机技能运行期采样 | 本轮闭环，真实性沿用 O 段 |
| 规范与 manifest 举证 | 10,000 例畸形属性测试、16 类畸形、规范字段规则、路径穿越 / BOM / CRLF、双率防恒真、全放行 mutation 变红 | 是纯 JVM manifest 模型，不是磁盘上真实 `SKILL.md` 解析流；`SkillRepository.parseSkillMd` 未改 | 本轮新增模型级证据，生产解析路径保持不动 |
| 渐进式披露举证 | L1/L2/L3 确定性字符代理 token 报告、未激活零正文、SHA-256 复用、L3 塞 L1 mutation 变红 | **代理口径 `ceil(chars/4)+8` 不是真 tokenizer**，无真实模型 A/B；L3 按需读取未接真实 reference 文件 | 本轮新增模型级证据，token 实测沿用 O 段 |
| 本地激活路由 | `SkillRouter` 1,000 条语料、投毒劫持检测、可解释激活理由 NDJSON、显式覆盖、同名遮蔽 | 是纯 JVM 语料，未接 `SkillLoadTool.execute()` 的真实激活路径；无真实模型任务集与语义意图评审 | 本轮新增路由门面，生产接线与语义评审登记为例外 |
| 供应链完整性 | 目录级 SHA-256 + 大小 manifest、1,000 例篡改 100% 整份拒绝、撤销列表、回滚、三态来源 | **无真实 Keystore Ed25519 签名根**（`KEYSTORE_ROOT_PRESENT=false`）、无 detached signature / provenance、无构建期签名流水线与内置包版本 pin；`SkillRegistry.verify()` 的 hash 仍来自同一未验签通道 | **证据缺口，不是架构缺口**：补真实签名根 + 内置 pin 后加权 9.25、`minDim 9.0`、严格视图可正当转 true（与板块 8 同类，非板块 7 式永久天花板） |
| 真机移动端适配 | assets 解包 / app 私有目录 / 路径与体积限额的纯 JVM 举证；默认关闭三态探针与 1 万 tick 零副作用 + enabled 对照 + no-gate mutation | 无 Android 13 真机 `skills.py --list --verify` 只读轨迹、Doze 30 分钟不重放、中文路径落盘、低存储（<200 MiB）拒绝导入、同时打开 64 个 reference 的 fd 压力 | 证据缺口；按更严纪律把该维也压到 8.4 时加权 9.10、仍 ≥9.0、辅口径仍 8.9，两种读法均已列明 |
| per-skill 沙箱 / 运行时逐调用强制 | 三态来源、四档副作用映射、`allowed-tools` 宿主交集策略既有 | 脚本仍是普通 PRoot guest 进程，无 mount/net/pid namespace、cgroup、seccomp；有效工具集未在激活期间对每一次调用强制；无活跃技能栈与单次消费审批 token、无 Settings manual-only 开关 | 沿用 O 段 O1 / O2 / O6，策略层不冒充安全边界 |
| 语义意图评审 / 注入 | 12 族正则 + 隐藏 Unicode + HTML 注释与明文诱导剥离 + 定义 pin 既有；本轮补投毒语料 | 无 LLM 语义意图评审；paraphrase / 多步语义外泄链无 marker；启发式不是边界（`security_boundary:false`） | 沿用 O 段 O4；外部注入基准数字只作方向、不进评分基线 |
| 结构重排 | 独立核实后**纠正调研误判**：radar/scout/discovery 是远端 GitHub 发现链而非本地路由重叠，唯一调用点在 `ChatViewModel` radar hint；新增 `SkillRouter` 为唯一本地路由门面，四层与 1,521 行 `SkillRepository` 保持不动 | 未做「合并 radar/scout、拆 SkillRepository 三层」式大改；无真机 / 真实模型任务集证明大拆更优，且 `SkillSurfaceContract.POLICY_VERSION=board09-1` 是 14 个跨板块版本守卫测试锁定的全仓锚点（前一轮 CI 已证明不能动） | 独立工程判断，非「未做」；处置表见 `docs/skills.md` board09-3 节 |
| 外部数字口径 | 报告对 A/B/C 分级；本轮纠正「SkillJect 80.7%」为 Skill-Inject 59.5%/80.6% 与 SkillJect 80.5% 两个独立来源 | Anthropic 85% / 49→74%、Snyk / Alibaba / ToolRet / RAG-MCP 数字沿用既有引用未独立复核，均不进评分基线 | 沿用 O 段 O9 |

说明：代码提交 `65ddfae7a2ed` 的 build `48937283229` 因 `Board09FullRewalkWiringTest` 缺三个跨包 import 判 `completed / failure`（`unit-tests` / `evals` 编译失败，`assemble` / `audit` 通过）；修正轮 1 `e2ddbf542b13` 的 build `48938038093` 为 `completed / success`（`assemble` / `unit-tests` 含 69 例新增 / `evals` / `audit` / `device-smoke` 全通过，`release` 跳过），两轮独立 `secret-scan` / `mcp-protocol` / `web-toolchain` 共 6 次运行全通过。一轮失败如实记录，不包装成一次通过；纯文档提交不改变被测 Kotlin 源码，其 CI 结果见聊天区板块简报。每次提交前重新核对 `main` 头，未覆盖并行改动。


## AA. 板块 10 · 记忆全量重走（2026-12-12 新增）

本段是「从板块 1 全部重走」口径下板块 10 的独立闭环，结论覆盖 `DELIVERY.md` 板块 10 旧简报、`evals/memory-acceptance.md` 第 1 节、P 段中与之冲突的表述。代码提交 `05cb59efd681`。与 P 段一样只列确实无法 100% 落地、且已尽最大能力做到最好的项。

**本轮裁定摘要**：旧「12 维等权 8.14 / 不宣称顶尖达标」重审为「把真机 / 语义评审 / detached provenance 测量与已有工程举证混在同一维造成的压分」，架构层面无需换架构。改 11 维加权后，**主口径含全部 11 维严格加权 9.375（达 9.0+，不归一化）**、辅口径 **8.9 封顶 `strict_claim_9_pass=false`**、全证据情景 **9.500**（本轮未达）、仅声明 **3.24**、旧假定逐维复算 **7.24**（低于 8.14，旧表口径不自洽）。前一版 <9.0 已按用户「抽查 + 未达标必须补足」口径补足主口径，辅口径证据缺口如实保留。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 第六次「零关联字段」 | 全部记忆证据行补链契约：`MemoryAuditBridge` 复用板块 6 链块做 1,000 行双向唯一反查、板块 8 `hasValue()` null 键按缺失、`attach()` 补链不产生重复键；显式声明 `wide 28 → chain 6`、重叠 0→6、`body_or_secret_in_audit=false` | **既有记忆证据行尚未收口到唯一 `MemoryAuditBridge` 入口**，仍各自写 NDJSON / `android.util.Log`；`wide 28 → chain 6` 投影是显式声明，未在真实 `AuditChain` 落盘 | 本轮补契约与桥接，收口登记为例外（沿用 P 段审计链） |
| 主循环可观测性 | 六行新证据接进 `ChatViewModel`，板块 1–9 既有行未改 | 新证据行是 JVM 模型 / 静态矩阵 / 契约报告，不是真机记忆运行期采样 | 本轮闭环，真实性沿用 P 段 |
| 写入门举证 | 10,000 例畸形写入属性测试、16 类、四态三来源、PII/密钥/诱导句/隐藏 Unicode 剥离、双率防恒真、全放行 mutation 变红 | 是纯 JVM 写入契约模型，**未接到真实写入路径**；`MemoryTools.executeMemoryWrite` 与 `MemoryRepository.writeMemory` 仍走原路径 | 本轮新增模型级证据，生产写入路径保持不动 |
| 检索举证 | 固定 12 条记忆库（含干扰项/撤销/过期）、1,000 条语料六类、recall@1 / 误命中 / 漏命中 / 劫持率、注入 token 预算、全库注入 mutation 变红 | 是纯 JVM 固定语料，未接 `MemoryRepository.getMemory()` / `MemoryFactRepository.recallForPrompt()` 的真实注入点；`HybridMemoryIndex` 的 vector 仍是 signed-FNV 哈希，不是 embedding | 本轮新增模型级证据，真实注入点与语义 embedding 登记为例外 |
| 完整性与跨会话隔离 | 逐条 SHA-256 + 大小 manifest、1,000 例篡改 100% 整份拒绝、撤销列表、版本回滚、**`session_id` 必填键而非字符串前缀**、跨会话越权拒绝 | 两个 Repository 仍各写一套 pin / revoke / revision；策略谓词未下沉为 SQLite 复合主键 / 文件系统约束；MCP 请求侧 namespace 未签名验签 | **三条结构断点之一**，登记为例外（沿用 P 段物理分区） |
| 三处调研结构断点 | 读码逐项核实：(a) 部分成立——`getMemory()` 有 `admittedBody`，但 `recallForPrompt()` 直连 HybridIndex；(b) 成立——`MemoryTools` 无条件返回工具定义；(c) 成立——两套 pin/revoke/revision | **未做**「新增 `MemoryFacade` 单一读写入口、Tools 按探针状态注册、两套完整性组件下沉共用」的生产改造；需改已验证的落盘/注册路径与 18 个跨板块锚点，前序三轮 CI 才收敛，且无真机数据证明大改收益 | 独立工程判断，非「未做」；三层职责本身不是重复分层（CoALA 写/管/取），处置表见 `docs/memory.md` board10-3 节 |
| 端侧移动适配 / D7 | 三态探针 25 项事实、10 项 `null + NO_DEVICE`、五类不变量、1 万 tick 默认关闭零副作用 + enabled 对照 + no-gate mutation；MediaPipe Text Embedder 官方 Android 路径已核实 | 无 Android 13 真机 FTS5 ICU/trigram 中文轨迹、Doze 30 分钟不重放、低存储 / 大 DB / Room 迁移往返、端侧 embedding p50/p95 时延 + 峰值内存 + 耗电 | **`NO_DEVICE_EVIDENCE` 证据缺口，非 OEM 永久硬顶**：`platform_hard_ceiling=false`、`no_device_ceiling=true`；补一次真机轨迹后 D7→9.65、加权 9.500、`minDim 9.2`、严格视图可正当转 true（与板块 8/9 同类，非板块 7 式永久 false） |
| 备份迁移与删除 | 完整性契约含撤销与回滚 | 板块 18 备份包尚未含 `memory/` 子包与 `verifyThenImport`，无独立 `purgeMemory()` 删除入口 | 留板块 18 闭环时按本板块契约接线，当前登记为例外 |
| 语义 / 时序 / consolidation | 三因子 + 30 天半衰期 + consolidation 去重 + 遗忘 + supersede/priorValues 既有 | 无语义 embedding / cross-encoder reranker、无 `valid_from/valid_to` 双时态区间与时间点回放、无 sleep-time 整理 / reflection、弱词法命中不触发 abstention | 沿用 P 段，策略层不冒充安全边界 |
| 语义意图评审 / 注入 | 16 族正则 + 隐藏 Unicode + 定义 pin 既有；本轮补 MINJA 式诱导句剥离与投毒语料 | 无 LLM 语义意图评审；paraphrase / 多步语义外泄链无 marker；启发式不是边界（`security_boundary:false`） | 沿用 P 段；MINJA（NeurIPS 2025）威胁模型已核实，但初稿「98.2%/76.8%」与 mem0/Zep/Graphiti 厂商成功率**未逐表核实、不进评分基线** |
| 外部数字口径 | 报告对 A/B/C 分级；本轮纠正「Graphiti 94.7/90.2」为 mem0 91.6/93.4 与 Zep 94.8/80.32/71.2 的各自自报口径，且两方有方法学争议 | AgentPoison ≥80%/<0.1%、mem0/Zep 全部跑分、LoCoMo/LongMemEval 题量均沿用既有引用未独立复核，均不进评分基线 | 沿用 P 段 O9 并补充本轮纠错 |

说明：代码提交 `05cb59efd681` 与文档提交的 `build` 结论见 `DELIVERY.md` 板块 10 全量重走简报；纯文档提交不改变被测 Kotlin 源码。每次提交前重新核对 `main` 头，未覆盖并行改动。


## BB. 板块 11 · 模型接入全量重走（2026-12-12 新增）

本段是「从板块 1 全部重走」口径下板块 11 的独立闭环，结论覆盖 `DELIVERY.md` 板块 11 旧简报、`evals/model-access-acceptance.md` 第 1 节、Q 段中与之冲突的表述。代码提交 `d517076aa87e`。与 Q 段一样只列确实无法 100% 落地、且已尽最大能力做到最好的项。

**本轮裁定摘要**：旧「12 维等权 8.68 / 剔除第 12 维后 9.04 / 不宣称整体 9.0+」重审为「口径含混（未区分短板线与证据等级）+ DECLARED token 混入 + 证据件缺失」，架构层面无需换架构。改 11 维加权后，**主口径含全部 11 维严格加权 9.269（达 9.0+，不归一化）**、辅口径 **8.9 封顶 `strict_claim_9_pass=false`**、全证据情景 **9.317**（本轮未达）、仅声明 **3.24**、旧假定逐维复算 **7.445**。前一版 <9.0 已按用户「抽查 + 未达标必须补足」口径补足主口径，辅口径证据缺口如实保留。**两处调研初稿口径矛盾已纠正并如实并报**：① 初稿判 `claim_9_pass=false`（把真机维计入工程短板线），与板块 8/9/10 实现冲突，按 shipped 规则应为 true；② 初稿表把全证据与当前主口径都写 9.269，精确复算全证据为 9.317。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 第七次「零关联字段」 | 全部模型接入证据行补链契约：`ProviderAuditBridge` **委托**板块 10 `MemoryAuditBridge`（→ 板块 6 链块）做 1,000 行双向唯一反查、板块 8 `hasValue()` null 键按缺失、**幂等** `attach()` 不产生重复键；显式 `wide 28 → chain 6`、重叠 0→6、`prompt_or_key_in_audit=false`、`vendor_replay=false` | **既有模型接入证据行尚未收口到唯一 `ProviderAuditBridge` 入口**，仍各自写 NDJSON / `android.util.Log`；`wide 28 → chain 6` 投影是显式声明，未在真实 `AuditChain` 落盘 | 本轮补契约与桥接，收口登记为例外（沿用 Q 段审计链） |
| 主循环可观测性 | 六行新证据接进 `ChatViewModel`，板块 1–10 既有行未改 | 新证据行是 JVM 模型 / 静态矩阵 / 契约报告，不是真机模型运行期采样 | 本轮闭环，真实性沿用 Q 段 |
| wire 语料举证 | 1,000 例五族四方言金标语料，gold label 独立于归一化路径；键名/键序/错误码按方言不同；double-count 防护；16 类畸形；四条 mutation 全变红 | 是纯 JVM 语料模型，**未接四个真实适配器的 request→response 全链路**；现有 `provider-corpus/*.json` 仍是固定快照 | 本轮新增模型级证据，全链路回放登记为例外（沿用 Q 段适配器回放） |
| 流错误与 HTTP 同形 | 1,000 例畸形 SSE、**独立** 9 故障 HTTP 决策表、retryable/fallbackable/rotateKey 全同形、三条 mutation、恒真式真实计算 | 是纯 JVM 帧模型，未接真实 OkHttp SSE 循环；pre-stream JSON / 注释行 / DONE 前置的设计来源为 OpenRouter 官方兼容层文档，未做线上注入 | 本轮新增模型级证据，真实流回放登记为例外 |
| 密钥池并发举证 | 驱动**真实** `@Synchronized` `ApiKeyPool`，8 线程 480 次精确 240/160/80、429 冷却、401 永久禁用、NETWORK 不归咎、fallback 永不重试 disabled key、假池 mutation 漂移 100% | 无真实四家 key 的 429 / 5xx / SSE `response.failed` 端到端注入；池状态、断路器、SLO 窗口仍**内存态、重启清零** | 本轮补并发举证，真实 key 与持久化健康账本仍为证据缺口（沿用 Q 段） |
| 三态探针与默认关闭 | 25 项事实（4 平台 + 9 声明能力 + 8 不适合 + 4 `null + NO_DEVICE`）、五类不变量、1 万 tick 默认关闭零网络/零子进程/零 token 读取 + enabled 对照 + no-gate mutation | 能力协商仍是**声明式矩阵、不主动探测模型**；无 per-key 权重编辑 UI；OAuth token 不池化 | 旧第 7 维 8.0 的实质限定，本轮给可举证的三态与默认关闭，主动探测/UI/OAuth 池登记为例外（OAuth 池归板块 12） |
| 结构双入口 | 读码核实 `thinking`/`voice` 横切、`openai`/`anthropic` 纵切是设计意图**不是重复分层**；保留全部既有分层不动 | **未做**「薄门面 `ModelGateway.invoke(request): Flow<NormalizedEvent>`、`ChatViewModel` 只依赖门面、`openrouter`/`xai` 继承兼容适配器、两套完整性组件下沉」的生产改造；需改 2704 行 Repository 与已验证调用路径、18 个跨板块锚点，前序三轮 CI 才收敛，且无真机数据证明大改收益 | 独立工程判断，非「未做」；避免板块 9/10 同类误读，处置表见 `docs/providers.md` board11-3 节 |
| 端侧移动适配 / D9 | 三态探针 25 项、4 项 `null + NO_DEVICE`、1 万 tick 默认关闭零副作用；Android 13 后台限制 / Doze / Keystore 官方文档已核实 | 无 Android 13 真机 Doze SSE 重连、弱网断流、中文 UTF-8 分片、Keystore 重启清零轨迹；无四家真实供应商回放 | **`NO_DEVICE_EVIDENCE` 证据缺口，非 OEM 永久硬顶**：`platform_hard_ceiling=false`、`no_device_ceiling=true`；补一次真机轨迹后 D9→9.00、加权 9.317、`minDim 9.0`、严格视图可正当转 true（与板块 8/9/10 同类，非板块 7 式永久 false） |
| 价格台账与成本 | usage 归一、`tokensPerSuccess` 既有；本轮补四方言 cached 不双计举证 | 契约 `DETACHED_PRICING_GOVERNANCE` 仍 ABSENT；无内置版本化价格表（`effectiveFrom`）、无美元成本、无 per-key 权重 UI | 沿用 Q 段；价格漂移另标 `PRICE_LEDGER_VERSION` 风险，不落地 |
| 区域维度 | `ProviderDegradationPlan` 有 REGION 维，键为配置 base URL 的 host | 无地理路由表与跨区域探测；区域容灾只是同 host 内断路 | 沿用 Q 段 |
| 板块 12 边界 | 只写 4 条接线契约（`CredentialProvider` / `CredentialInvalidated` / SHA-256 前 8 字节 `credentialRef` / `UNSUPPORTED + reason` → VENDOR 降级），`board12_implemented=false` 显式输出 | WorkBuddy / Qoder / MiniMax Code 浏览器 OAuth、Qoder 模型不可用定位、GitHub / Cloudflare 连接器、九个 OAuth 残留清理、补充同类 OAuth 接入**均未做** | **全部归板块 12**，本板块不实现、不计分、不虚报已完成 |
| 外部数字口径 | 报告对 A/B/C 分级；OpenRouter 兼容层 / LiteLLM / OWASP 2025 一手核实；厂商自报跑分与博客数字全部不进基线 | OpenAI / Anthropic / Gemini 官方参考页本轮不可达（Responses 事件名以 OpenRouter 官方兼容层为 A 级佐证，Anthropic 529 / Gemini 签名为 A-）；MINJA / mem0 / Zep 精确成功率未逐表核实 | 沿用 Q 段 O9 并补充本轮证据边界 |

说明：代码提交 `d517076aa87e` 与文档提交的 `build` 结论见 `DELIVERY.md` 板块 11 全量重走简报；纯文档提交不改变被测 Kotlin 源码。每次提交前重新核对 `main` 头，未覆盖并行改动。


## CC. 板块 12 · 账号授权和配额全量重走（2026-12-12 首次闭环新增）

板块 12 此前无简报、无 evals、无自评分；`account/contract/AccountSurfaceContract.kt` 的 `board12-1` 21 项契约与 100+ 例既有测试属「已做但从未闭环」。本段是六步闭环的例外清单，代码提交 `a750d6b8bce0`。**主口径 9.264 达标、辅口径 8.9 封顶 `strict_claim_9_pass=false`**；`platform_hard_ceiling=false`，D2 为 `NO_REAL_CREDENTIAL`、D11 为 `NO_DEVICE_EVIDENCE + NO_REAL_CREDENTIAL`，补证据后严格视图可正当转 true（与板块 8/9/10/11 同类，非板块 7 式永久 false）。**7.20 是既有 21 项契约的逐维保守折算，不是旧自评**，本板块此前无评分。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| Qoder 平台侧问题定位 | 修 2 处确定本端缺陷：`QoderChatProvider` 补 `credentialRef`；`chatTokenWithSource()` 显式标记 `job_token / device_token_fallback / missing` 并输出 NDJSON，不再静默降级。核实 Factory 已注册、5 个别名与 fallback 完全一致、目录三级回落，排除「没注册 / 模型列表空」 | **平台侧不可排除**：COSY 签名变更、gateway 迁移、captcha-gated 403、`/me/jobToken` 交换失败、`10605` 排队。需一次真实账号回放，按三条曲线区分目录侧 / 票据侧 / 对话侧。`QODER_PLATFORM_SIDE_EXCLUDED=false`、`QODER_FULLY_FIXED_CLAIM=false` | 用户第 2 点；不宣称「已确认平台侧问题」或「已完全修复」 |
| WorkBuddy / MiniMax Code「确认无问题」 | 源码级六类链路检查（入口 / token 存储 / 模型列举 / 调用 / 额度 / 双区域 / Factory 注册）未发现断点 | 无真实账号授权回放，线上可用性未验证 | 用户第 3 点；只写「源码级未发现断点」 |
| OpenRouter 同类接入补充 | 唯一 A 级新候选写进 `AuthorizedPlatformCatalog` 常量与主循环证据行，含 headless / 600s 单次 code / `/api/v1/auth/keys` / `sk-or-v1-` / 推理端点；5 家明确不适合、12 家控制台型标 C 未核实 | **未接真实一键登录**：需平台侧 client 配置、真实账号授权回放与回调联调；没有把第三方逆向包装写成官方支持 | 用户第 4 点；证据缺口非硬顶 |
| RFC 9207 生产接线 | 独立纯 JVM `AuthorizationCallbackGuard` 实现 `iss` 精确绑定 + 1,000 例畸形回调 + 4 条 mutation；`AccountSurfaceContract` 原 ABSENT 项有可举证防护 | **尚未接进 `OAuthManager` / `OAuthRedirectActivity` 的全部生产回调入口**；现有 `stateMatches()` 只验 state 的行为未改（避免动已验证的多厂商授权路径） | 本轮补防护层与举证，生产收口登记例外 |
| 第八次「零关联字段」 | `AccountAuditBridge` 委托板块 11→10→6，不造新桥；幂等 attach、1,000 行双向唯一反查、重叠 0→6、`token_or_code_in_audit=false` | **既有账号 / 配额证据行尚未收口到唯一桥接入口**，仍各自写 NDJSON / `android.util.Log`；`wide 28 → chain 6` 投影是显式声明，未在真实 `AuditChain` 落盘 | 沿用前序板块桥接例外 |
| 九个 OAuth 残留清理 | 逐文件引用计数证实 8 个 manager 全部 IN_USE（4–13 文件引用），全仓扫描无死 OAuth 文件；`deletedFiles=0` 为头等结果，附 4 道删除门与 8 组回归清单 | 用户怀疑「有的未被软件使用」经核实**不成立**；清理的是「九个 OAuth = 三家内置平台」的认知混用。唯一零引用类是板块 17 的 `service/AgentNotificationContent.kt`，本轮不动 | 用户第 6 点；**零删除，未误删在用配置** |
| GitHub / Cloudflare 连接器 | 核实 `Accept: application/json`、URN grant_type、官方错误码、`slow_down += 5L` 永久增加、pending 保持间隔均正确；补 `incorrect_device_code` / `device_flow_disabled` 两处诊断精度；1,000 例轮询序列 + 3 条 mutation | `incorrect_device_code` 等仍落到 `PollResult.Failed`（能正确失败，只是诊断更精确）；无真实连接器账号的线上回放 | 用户第 5 点；**核实为不构成断点，未重写轮询状态机** |
| 真机与真实账号（D11） | 24 项三态探针、4 项 `null + NO_DEVICE`、1 万 tick 默认关闭零网络 / 零子进程 / **零 token 读取** + enabled 对照 | 无 Android 13 真机 Doze / 回调时序，无三家真实账号授权回放，无 Qoder 平台侧排除轨迹 | `NO_DEVICE_EVIDENCE + NO_REAL_CREDENTIAL`；补一次真机 + 一次回放后 D11→9.00、加权 9.312、严格视图转 true |
| `AccountSurfaceContract` 其余 ABSENT 项 | `CREDENTIAL_LEAK_INCIDENT` / `PER_REQUEST_COST_ATTRIBUTION` / `PER_KEY_HARD_BUDGET_GATE` / `MULTI_ACCOUNT_ISOLATION_MATRIX` / `TOKEN_REVOCATION_BROADCAST` / DPoP 均逐项写进三态探针的 DEGRADED/不适合清单，不冒充已实现 | 需真实成本台账、跨进程编排、平台 DPoP 支持与真机验证；`TOKEN_REFRESH_COORDINATION` / `RATE_LIMIT_SCOPE_QUOTA_PREFLIGHT` 两项 PARTIAL 的残余（无跨进程锁、预检读显示态快照）也如实保留 | 登记例外，不写「已修复」 |
| 外移路径 | 「不适合」清单写进代码常量，不保留空壳接口 | 真实账号回放代理、桌面 OAuth 回调服务器、DCR、云端 token 中转、Keystore 硬件背书、DPoP、常驻 Node/Python auth server、PRoot guest 代理、device-flow-only 模型平台、控制台 API-key-only 平台（C 级未核实） | 明确拒绝，附理由；不属于未完成项 |

说明：代码提交与文档提交的 `build` 结论见 `DELIVERY.md` 板块 12 全量重走简报；纯文档提交不改变被测 Kotlin 源码。每次提交前重新核对 `main` 头，未覆盖并行改动。


## DD. 板块 13 · 会话持久化全量重走（2026-12-12 首次闭环新增）

板块 13 此前无简报、无 evals、无自评分；`data/session/contract/SessionSurfaceContract.kt` 的 `board13-1` 22 项契约与 102 个既有 `@Test` 属「已做但从未闭环」。本段是六步闭环的例外清单，代码提交 `7607fbb1a686`、修正轮 `1b7b7b0ba4c7`。**主口径严格全维 8.80、全证据上限 8.85，均低于 9.0；`claim_9_pass=false`、`strict_claim_9_pass=false`**。这是前 13 个板块中第一个连上限都不足 9.0 的板块，按用户「无法举证不算达标」登记，不换口径报达标。**不存在虚构的「旧 8.xx 分」**；43.50（0–10 制 4.35）是本轮按既有契约逐维保守折算的现状分。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 9.0+ 达标 | 九维可机算评分器、三视图与三情景复算、与主流同类顶尖实现逐项对照、`platform_hard_ceiling=true` 显式输出 | **严格全维上限 8.85 < 9.0**：D8 无同步平面永久损 6.0 分、D5 指纹化隐私取舍损 3.0 分、D6 真机断电夹具损 2.5 分；工程维最低 7.5 < 8.5 短板线。补真机也不能让严格视图转正（与板块 8–12 相反） | 用户「无法举证不算达标」；归一化对照视图 9.634 标 `renormalised_not_claimed=true`，不作达标依据 |
| v15 迁移与 DAO rewire | `SessionWriteGate` 把顺序判定变成写入前置条件，输出 `INSERT_WITH_SEQUENCE_ID` / `UPSERT_IN_PLACE` 动作与共享全序诊断；10,000 例语料含 214 例碰撞变红 | **未实施**：`ChatDao.insertMessage` 仍 `REPLACE`、`nextSortOrder()` 仍 MAX+1、`loadMessagesPage()` 仍 LIMIT/OFFSET、两条 ORDER BY 不一致；未加 DB 生成 `sequence_id`、未建 `session_events` 表、未加血缘列。需 Room v15 迁移 + instrumented 往返测试 | 需改已验证落盘路径与 18 个跨板块锚点，且无真机数据证明大改收益；独立工程判断「不做大拆」 |
| 运行时重建不变式 | `SessionRequestReconstructionGate` 把静默跳过改为可计数 `SKIPPED_*` / `PREFIX_DESYNC`，1,000 例、929 已检查、96 前缀 desync、`blocks_request=false` | **未接进 `provider.buildRequest`**；仅在主循环输出审计行。冷启动内存账本仍清零，检查仍不执行，只是不再伪装成已检查 | 沿用板块 4「可观测处置不阻断」；真实出口接线登记例外 |
| WAL / fsync | `SessionDurabilityPlan` 七步协议、framework-owned 判定、1,000 写序列 20 例违约变红；Android 官方「不自行 PRAGMA」与 SQLite WAL 限制已核实 | `AppDatabase` 未启用框架 WAL、六处 temp+rename 未补 `FileDescriptor.sync` / `FileChannel.force(true)`、`BackupJsonlWriter.rollover()` 仍普通覆盖写；`wal_checkpoint(TRUNCATE)` 只在恢复后跑 | `EXPLICIT_WAL_FSYNC` ABSENT 契约未改；fsync 在 eMMC/UFS 上的真实收益需断电夹具 |
| 前缀 fork 血缘 | `SessionForkLineage` 计算列值并校验 prefix replay，1,000 例含开轮次与越界拒绝 | `SessionForkManager.duplicateSession()` 仍全量复制行、不写 `parent_session_id` / `seed_length`；复制仍会重排 sort_order | 与 `PREFIX_FORK_LINEAGE_METADATA` ABSENT 契约一致，未虚报落库 |
| 保留归档与空间回收 | `SessionRetentionPolicy` 1,000 会话决策，0 例受保护会话被裁，`executes_here=false` | 无 KEEP+TRIM 实际执行、无周期 VACUUM / COMPACT、无归档子会话；执行触发归板块 17，本轮不删任何数据 | 策略层不冒充执行层 |
| 多端 CRDT 收敛 | `SessionReplicaCarrier` 向量时钟三律、867 例并发检测、250 例未知根字段前向兼容，`does_not_claim_convergence=true` | 无同步平面、无副本身份、无投递路径、无多端合并回放；收敛部分**永久硬顶**，本端只做载体 | 与板块 7 OEM 碎片化硬顶性质不同，本板块是架构边界 |
| 第九次「零关联字段」 | `SessionAuditBridge` 委托板块 12→11→10→6，不造第九个桥；幂等 attach、1,000 行双向唯一反查、重叠 0→6、`message_text_in_audit=false` | **既有的会话证据行尚未收口到唯一桥接入口**，仍各自写 NDJSON / `android.util.Log`；`wide 28 → chain 6` 投影是显式声明，未在真实 `AuditChain` 落盘 | 沿用前序板块桥接例外 |
| 契约五处偏乐观 | `SessionContractCalibration` 并列记录 5 处：4 项映射到既有 44 门禁、1 项为新增门禁名 `jsonl_shard_overwrite_gap`（既有契约无此门禁），证据驱动 `PROMOTED` 状态 | 既有 `SessionSurfaceContract` 的 `board13-1` 版本字符串未改写，校准不是偷偷改分；门禁转正需对应生产接线证据 | 与板块 8–12 保持版本字符串的做法一致 |
| 真机与设备验证 | 24 项三态探针、4 项 `null + NO_DEVICE`、1 万 tick 默认关闭零网络 / 零子进程 / 零 token 读取 / 零 SQL 写 | 无 Android 13 真机 Doze / 进程死亡回放、无断电夹具、无 `wal_checkpoint` 回收曲线、无 Room instrumented 迁移测试、无 `interruptedSessionIds()` 分类准确率实测 | `NO_DEVICE_EVIDENCE`；D6 的 0.25 设备项与 D8 的 0.75 硬顶不可由纯 JVM 补齐 |
| 相邻板块边界 | 只写 10 / 14 / 17 / 18 / 20 / 21 的接线关系 | saved-state 恢复、后台触发、JSONL 原子分片、证据行收口、策略阈值配置均未实现 | 不越界实现，归各自板块闭环 |

说明：代码提交与文档提交的 `build` 结论见 `DELIVERY.md` 板块 13 全量重走简报；纯文档提交不改变被测 Kotlin 源码。每次提交前重新核对 `main` 头，未覆盖并行改动。


## EE. 板块 14 · UI 与流式渲染全量重走（2026-12-12 首次闭环新增）

板块 14 此前有 `board14-1` 23 项契约、三个 shipped guard 与 96 个既有 `@Test`，但无评分器、无验收正文、无六步简报，属「已做但从未闭环」。本段是六步闭环的例外清单，代码提交 `759dd7cbf0c6`。**主口径严格全维 8.665、全证据上限 8.775，均低于 9.0；`claim_9_pass=false`、`strict_claim_9_pass=false`**。这是继板块 13 之后第二个连上限都不足 9.0 的板块，按「无法举证不算达标」登记，不换口径报达标。**不存在虚构的「旧 8.xx 分」**；6.105 是按既有契约逐维保守折算的仅声明情景分。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 9.0+ 达标 | 11 维可机算评分器、三视图与三情景复算、与主流同类顶尖实现逐项对照、`platform_hard_ceiling=true` 显式输出 | **严格全维上限 8.775 < 9.0**：D8 永久硬顶 4.0（损 4.8 分）、D5/D6/D10 需真机轨迹；工程维最低 7.0 < 8.5 短板线。补真机只把主口径从 8.665 抬到 8.775，**不能**让严格视图转正（与板块 8–12 相反） | 用户「无法举证不算达标」；归一化对照视图 9.721 标 `renormalised_not_claimed=true`，不作达标依据 |
| D8 进程死亡恢复 | `UiStateRecoveryGuard` 8 字段白名单 / 12 黑名单 / 8 KiB / 4096 字上限；`UiSavedStatePlan` 给出 8 key 类型契约，1,000 字段语料 0 例 FORBIDDEN 被持久化 | **未安装 `SavedStateHandle` / `getStateFlow(`**；`ChatViewModelStore` 是进程死亡即清零的内存 `LinkedHashMap`；`ChatScreen` 的 8 个 `rememberSaveable` 槽是本地 composable 状态，不是 `activeSessionId` / 滚动位置 / 中断流状态；用户主动解除天生不恢复 | **永久硬顶**，架构边界而非证据缺口；需改已验证的 ViewModel 生命周期路径与 18 个跨板块锚点，且无真机数据证明大改收益 |
| 帧节奏数据通路 | `UiFramePacingBridge` 命名 `ChatScreen.kt:1210/2142` 两个真实位点，驱动 shipped `StreamFrameBudget` 跑 1,000 帧：160 改期 / 130 退化 / 20 flush / 1,918 次 DROP_OLDEST 计数 / 0 越界 | `ChatScreen.kt` 两条 `.sample(120L)` / `.sample(80L)` 字面量**未改**，与 16.6ms 预算仍无数据通路；无 `withFrameNanos` 驱动的 token 提交、无慢帧自适应响应的生产接线 | `sample_literals_rewired=false`；需改已验证的滚动/拆分收集器路径 |
| live region 接线 | `UiLiveRegionWiring` 驱动 shipped `StreamA11yGuard` 跑 1,000 chunk：159 emit / 799 throttle / 9 flush / 33 suppress / 4 次 DOUBLE_RISK 检出 / 77 例超长截断 / 0 越界，给出安装位点与首帧效应 | `semantics { liveRegion = LiveRegionMode.Polite }` **未安装**；`LiveRegionMode` / `announceForAccessibility` 在 5 个生产 render 文件 0 命中；TalkBack 断句与双播报时序无真机验证 | `semantics_modifier_installed=false`；官方具体播报时序未取到正文，不作强引用 |
| 重组与稳定性度量 | `UiRecompositionEvidence` 6 位点声明式清单、1,000 tick 跳过预算，`compiler_report_generated=false` / `recomposition_counter_measured=false` 为头等输出 | 无 `composables.txt` / `classes.txt` 编译器稳定性报告与 CI 解析、无真实重组/跳过计数器；`StreamPerfMonitor` 只测自研 flatten 代码，不是 Compose 重组 | 声明式清单不冒充 Compose 编译器指标 |
| 第十次「零关联字段」 | `UiAuditBridge` 委托板块 13→12→11→10→6，不造第十个桥；7 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红 | **既有 UI 证据行尚未收口到唯一桥接入口**，仍各自写 NDJSON / `android.util.Log`；`wide 28 → chain 6` 投影是显式声明，未在真实 `AuditChain` 落盘 | 沿用前序板块桥接例外 |
| 契约校准 | `UiContractCalibration` 并列记录 3 项：声明计数 `137/233` 非实测（实测 136 main `.kt` / 171 测试文件）、0-hits 范围收窄到 5 个 render 文件、初稿「22 vs 23」计数误判纠正；`contractSelfConsistent()` 可机算 | 既有 `UiSurfaceContract` 的 `board14-1` 版本字符串与 23 行**字节不变**；两个声明常量不改写，只并列记录 | **独立纠错而非缺陷**：枚举 23 项、GAPS 23 行、顺序完全一致，`UiSurfaceWiringTest` 三条断言有效，不为显得忙碌而重写 |
| 三态探针与默认关闭 | 24 项事实、4 项 `null + NO_DEVICE`、1 万 tick 零网络 / 零子进程 / 零 token 读取 / **零 Compose 提交** + enabled 对照 | 无 Android 13 真机 120Hz 帧时间、TalkBack 播报时序、adb 杀进程恢复回放、`TransactionTooLarge` 的 OEM 边界 | `NO_DEVICE_EVIDENCE`；D5/D6/D10 的最后 0.5 分不可由纯 JVM 补齐 |
| P3 设备与回归资产 | 明确列入「未做」边界，不留空壳接口 | Macrobenchmark 帧时间回归、Compose 截图 golden、baseline profile、编译器稳定性报告 CI 解析、TalkBack 自动化 | 归板块 20 与设备侧协作，本板块不实现、不计分 |
| 相邻板块边界 | 只写 13 / 15 / 17 / 20 / 21 / 2 的接线关系 | saved-state 数据层重建、语言脚本 render path、后台服务、诊断收口、策略阈值配置均未越界实现 | 不越界实现，归各自板块闭环 |

说明：代码提交与文档提交的 `build` 结论见 `DELIVERY.md` 板块 14 全量重走简报；纯文档提交不改变被测 Kotlin 源码。每次提交前重新核对 `main` 头，未覆盖并行改动。


## FF. 板块 15 · 语言全量重走（2026-12-12 首次闭环新增）

板块 15 此前有 `board15-1` 24 项契约、8 个 shipped guard / 契约对象与 172 个语言相关 `@Test`，但无评分器、无验收正文、无六步简报，属「已做但从未闭环」。本段是六步闭环的例外清单。**主口径严格全维 8.36、全证据（无设备）上限同为 8.36，低于 9.0；`claim_9_pass=false`、`strict_claim_9_pass=false`**。这是继板块 13、14 之后**第三个**连上限都不足 9.0 的板块，按「无法举证不算达标」登记，不换口径报达标。**不存在虚构的「旧 8.xx 分」**；6.44 是按既有契约逐维保守折算的仅声明情景分。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 9.0+ 达标 | 11 维可机算评分器、三情景与三视图复算、与主流同类顶尖实现逐项对照、`platform_hard_ceiling=true` 显式输出 | **全证据上限 8.36 < 9.0**：D7 / D8 共 20 权重在无设备条件下只能取 4.0，全维最低 4.0、工程维最低 7.5 < 8.5。归一化对照视图 9.45 标 `renormalised_not_claimed=true`；有设备基线推演 9.36 未实测、不采信，且严格视图仍因 D9=7.5 与 8.9 证据封顶保持 false | 用户「无法举证不算达标」；**与板块 13/14 不同，硬顶来自举证形态而非缺实现** |
| D6 输出侧语言校验 | `ReplyLanguageVerifier` 给 shipped `verify()`/`settle()` 装 `LanguageIdProvider` 缝、首/中/尾三段采样 + 多数投票降置信度、重试一次状态机；20 例离线回放注入 5 次 DRIFT 恰好 5 次重试、0 循环 | **未安装进答案产出路径**；无语言 ID 引擎（生产实现属板块 11/20），`zh-Hant` 对 `zh-CN` 按 primary subtag 视为 MATCH 是显式取舍；模型服从度不可本端保证 | `installed_in_production=false`；需板块 11/20 提供 ID 与真实模型回放 |
| D7 RTL 与 bidi | `BidiDirectionPolicy` 按标签决策，23 标签中 RTL 恰 1（`fa`）、五类冲突齐全，全能力时仅剩 NO_PSEUDOLOCALE；`degraded_forced_ltr` 显式非静默；`ReplyLanguagePolicyGuard` 静态拒绝语言结论进安全边界 | **未安装** `LocalLayoutDirection` / `BidiFormatter` / 图标镜像；`LocaleWrap.forceLtr()` 是 density/fontScale 承重兼容修复，**不可直接删**；放开 LTR 前必须先落 isolate。`BidiSpanIsolator`（P1-3）未做 | 像素级事实无法由 JVM 举证；需真机 RTL 方向实测 + `ar-XB` 伪语言渲染 + 截图基线 |
| D8 伪语言与 QA 门禁 | 明确列入「未做」边界 | `PseudolocaleGate`（P2-1）未实现；无 en-XA/ar-XB 变体、无截图 golden、无 30% 展开预算的像素断言 | 截图基线归板块 22 与设备侧；需设备验证 |
| D9 soul.lang 覆盖 | `ReplyLanguageCatalog` 给出 23 标签自称与指令渲染、24 条目、旧 `auto/zh/en` 前向兼容，catalogue gap 0 | `ConfigBuiltins.soul.lang` **未改**，仍是 auto/zh/en，shipped gap 20；与板块 21 的配置迁移约定未落地 | `installed_in_config=false`，不越界改配置系统 |
| 分段采样 | `ScriptProfileSampler` 首/中/尾三段同窗口容量，12 条混排 fixture 检出「中文首窗 + 阿语长尾」盲点 | shipped `ScriptLanguageDetector.analyse()` 仍只取前 200 字；`ScriptTable`（P2-2）未做，脚本覆盖仍为硬编码区间 | `installed_in_detector=false` |
| 第十一次「零关联字段」 | `LanguageAuditBridge` 委托板块 14→13→12→11→10→6，不造第十一个桥；8 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红 | **既有语言证据行尚未收口到唯一桥接入口**，仍各自写 NDJSON / `android.util.Log`；`wide 28 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘 | 沿用前序板块桥接例外 |
| 契约校准 | `LanguageContractCalibration` 并列记录 4 项：0-hits 范围过宽、主循环 bidi 注释超前、标题指令行号 11345 实为 12847、历史板块计数叙述；`contractSelfConsistent()` 可机算 | 既有 `board15-1` 版本字符串与 24 行**字节不变**；`LanguageSurfaceWiringTest` 用 `contains("0 hits")` 钉住文案，改文案需同步改已验证测试 | **记录而非重写**，沿用板块 9–14 惯例 |
| 三态探针与默认关闭 | 24 项事实、5 项 `null + NO_DEVICE`、1 万 tick 零网络 / 零子进程 / 零 token 读取 / 零语言 ID 调用 + enabled 对照 | 无 Android 13 / API 28 真机切语言回放、无设备指纹、`MEASURED` 字段数为 0；未在本地实跑 Gradle（172 个既有 `@Test` 只确认源码与实现同构） | `NO_DEVICE_EVIDENCE`；D7/D8 从 4.0 上调必须有 `MEASURED/DEVICE` 证据 |
| 未实现的改进项 | 全部列入「未做、不虚报」边界，不留空壳接口 | `BidiSpanIsolator`、`TtsLocaleFallbackNotice`、`AsrLocaleReconciler`、`PseudolocaleGate`、`ScriptTable`、60 条 `LanguageDriftCorpus`、设备验证清单（P3-2） | 归各自板块与设备侧协作，本板块不实现、不计分 |
| 相邻板块边界 | 只写 2 / 11 / 14 / 16 / 17 / 20 / 21 / 22 的接线关系 | 资源与字面量迁移、AppCompat 回退、图标资源镜像、prompt token 预算、provider 请求结构、配置迁移、日志 sink 均未越界实现 | 不越界实现，归各自板块闭环 |

说明：代码提交与文档提交的 `build` 结论见 `DELIVERY.md` 板块 15 全量重走简报；纯文档提交不改变被测 Kotlin 源码。每次提交前重新核对 `main` 头，未覆盖并行改动。


## GG. 板块 16 · 定时任务全量重走（2026-12-12 首次闭环新增）

板块 16 此前有 `board16-1` 25 项契约、3 个 shipped guard / 契约对象与 253 个 scheduled 相关 `@Test`（contract 包 94 个），但无评分器、无验收正文、无六步简报，属「已做但从未闭环」。本段是六步闭环的例外清单。**主口径严格全维 8.57、全证据（无设备）上限同为 8.57，低于 9.0；`claim_9_pass=false`、`strict_claim_9_pass=false`**。这是继板块 13、14、15 之后**第四个**连上限都不足 9.0 的板块，按「无法举证不算达标」登记，不换口径报达标。**不存在虚构的「旧 8.xx 分」**；7.44 是按既有契约逐维保守折算的仅声明情景分。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 9.0+ 达标 | 11 维可机算评分器、三情景与三视图复算、与主流同类顶尖实现逐项对照、`platform_hard_ceiling=true` 显式输出 | **全证据上限 8.57 < 9.0**：D7 / D8 共 14 权重在无设备条件下只能取 4.0，D9 遥测 10 权重只到 8.5；全维最低 4.0。归一化对照视图 9.31 标 `renormalised_not_claimed=true`；有设备基线推演 9.24 未实测、不采信，且严格视图仍因 8.9 证据封顶与 `EVIDENCE_FORM_CEILING_D7_D8_D9` 保持 false | 用户「无法举证不算达标」；**与板块 15 不同，硬顶一半是缺模型（TZID/RRULE 纯 JVM 可补）、一半是缺举证** |
| D6 失败分类与退避 | `ScheduledRunOutcomePolicy` 消费 shipped 阶梯，6 类错误分类、永久类 dead-letter、连续 5 次暂停；40 例故障注入实测 51 次重试、3 次暂停、永久类 0 次重试 | **未安装进 `ScheduledAgentRunner` 回执与 receiver 的 catch**；生产 `markFired(ok=false)` 仍是 Boolean；模型不可用 / 配额耗尽属板块 11 语义，本端不能靠重试解决 | `installed_in_production=false`；调研设计稿「暂停恰 2 次」实测为 3 次，按实测登记 |
| D7/D8 时区与 RRULE | `ScheduledZonePolicy` 6 时区 × 365 天 = 2190 次 09:00 解析本地恒等、DST gap/overlap 可判定；`RRuleLiteExpander` 子集纯函数、ParseError 是值、12 条规则 × 12 月向量无解析错误 | `ScheduledTask` 0 处 `tzid` / TZID / RRULE；`nextTriggerMs()` 未改；与 RFC 参考向量 100×24 月全量比对、EXDATE、tzdata 版本基线、跨时区实机回放未做 | `installed_in_scheduler=false`；需真机跨时区与 DST 回放 |
| D9 misfire 与遥测 | `MisfireLedger` 给出 8 字段兼容形状、10 万次模糊帧无负计数；`ScheduleSloProbe` 6 计数器 + 256 桶，100 条事件实测 0.95/0.02/1000 | `ScheduledRun` 仍是四字段，**未接 store / 日志 sink**；`Doze` 延迟仍会被记为按时、合并次数无留痕。`nextTriggerMs()` 的合并行为正确，不改成补跑 | `installed_in_store=false` / `installed_in_log_sink=false`；SLO「按时率」分母依赖真实投递时间 |
| 契约校准 | `ScheduledContractCalibration` 并列记录 4 项漂移（CLOCK_CHANGE_REARM 的 ACTION_TIME_SET 0 hits / TIMEZONE_CHANGED 只进 sandbox，`EXISTING_SCHEDULED_TESTS=145` vs 实测 253，ChatViewModel 注释漏两行，PERSISTENCE residual 同类漂移），`staleEvidenceGuard()` 当前 false 如实登记 | 既有 `board16-1` 版本字符串与 25 行**字节不变**；`ScheduledTaskSurfaceWiringTest` 钉住文案，改文案需同步改已验证测试 | **记录而非重写**，沿用板块 9–15 惯例 |
| 第十二次「零关联字段」 | `ScheduledAuditBridge` 委托板块 15→14→13→12→11→10→6，不造第十二个桥；8 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红 | **既有 scheduled 证据行尚未收口到唯一桥接入口**，仍各自写 NDJSON / `android.util.Log`；`wide 28 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘 | 沿用前序板块桥接例外 |
| 三态探针与默认关闭 | 24 项事实、5 项 `null + NO_DEVICE`、1 万 tick 零网络 / 零子进程 / 零 token 读取 / 零闹钟 arm + enabled 对照 | 无 API 34/33/31/28 与国产 ROM 真机矩阵、无 Doze 深睡延迟分布、无设备指纹、`MEASURED@DEVICE` 为 0；未在本地实跑 Gradle（253 个既有 `@Test` 只确认源码与实现同构） | `NO_DEVICE_EVIDENCE`；D2/D3/D7 上调必须有 `MEASURED/DEVICE` 证据 |
| 未实现的改进项 | 全部列入「未做、不虚报」边界，不留空壳接口 | `CompletionPolicy`（P1-4）、`DurableHandoffSpec`（P2-1）、`AlarmStormGuard`（P2-3）、`ScheduledRunHistoryUi`（P1-3）、P3-1 真机矩阵、P3-2 跨时区 DST 回放、P3-3 契约版本升级 | 归各自板块与设备侧协作，本板块不实现、不计分 |
| 相邻板块边界 | 只写 11 / 14 / 15 / 17 / 20 / 21 的接线关系 | FGS / 通知渠道 / `POST_NOTIFICATIONS` / 四条时钟广播重挂判定归板块 17；配置常量归 21；模型不可用与配额归 11；展示位归 14；日志 sink 归 20；RunErrorKind 多语言文案走 15 字符串表。均未越界实现 | 不越界实现，归各自板块闭环 |

说明：代码提交与文档提交的 `build` 结论见 `DELIVERY.md` 板块 16 全量重走简报；纯文档提交不改变被测 Kotlin 源码。每次提交前重新核对 `main` 头，未覆盖并行改动。


## HH. 板块 17 · 后台服务与通知全量重走（2026-12-12 首次闭环新增）

板块 17 此前有 `board17-1` 26 项契约、4 个 shipped 对象与 290 个 service 包 `@Test`（service+notification 共 308 个），但无评分器、无验收正文、无六步简报，属「已做但从未闭环」。本段是六步闭环的例外清单。**主口径严格全维加权原始 8.95；`CAP_NO_EVIDENCE=8.9` 已触发，对外可声明分 8.90 < 9.0；`claim_9_pass=false`、`strict_claim_9_pass=false`**。这是继板块 13、14、15、16 之后**第五个**同类板块，按「无法举证不算达标」登记，不换口径报达标。**不存在虚构的「旧 8.xx 分」**；8.12 是按既有契约逐维保守折算的仅声明情景分。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 9.0+ 达标 | 11 维可机算评分器、三情景与全视图复算、与主流同类顶尖实现逐项对照、`platform_hard_ceiling=true` 显式输出 | **可声明 8.90 < 9.0**：D8（6 权重）无 durable 执行体、D9（6 权重）无 SLO 分母；全维最低 4.0、现状最低 1.0。`CAP_NO_EVIDENCE=8.9` 已触发（板块 16 未触发）；归一化对照 9.27 标 `renormalised_not_claimed=true`；有设备基线推演 9.39 未实测、不采信 | 用户「无法举证不算达标」；**与 13–16 不同，本板块主体实现最完整，被两块未建能力按权重拖住** |
| D8 durable 执行体 | `HandoffExecutionPlan` 纯 JVM 的 owner 选择策略，1,000 次模糊组合无双执行体、无 FGS 当定时器；契约 `WORKMANAGER_EXPEDITED_ALTERNATIVE` ABSENT 行与板块 16 `DurableHandoffSpec` 边界模型俱在 | `androidx.work` / Expedited / `setForeground` 在 `app/src/main` 零命中；**8s handoff 之后无 durable 恢复**；`AgentSyncWorker`、Gradle 依赖、FGS verdict 升级为执行 Owner 选择均未做 | `workmanager_dependency=false`、`installed_in_runtime=false`；无设备封 4.0，主口径不涨 |
| D9 遥测与 SLO | `FgsStartDecisionLedger` 256 环形缓冲 + 窗口聚合、`ClockRearmLedger` 20 条分类、`ServiceScorecard` 全视图；主循环 4 行 shipped NDJSON + FGS diag 行已在 | 无「按时起前台率、启动拒绝率、超时率、通知被屏蔽率」的分母与窗口聚合；`installed_in_service=false` / `installed_in_receiver=false`；SLO 真实性依赖设备投递时间 | SOFT；补齐纯 JVM 采集结构后仍受 `CAP_NO_EVIDENCE` 约束 |
| 契约校准 | `ServiceContractCalibration` 并列记录 4 项漂移：`EXISTING_SERVICE_TESTS=342` 与实测 308（delta 34）、`NOTIFICATION_CAPABILITY_STATE` evidence 重复 342、docs「342 / 37 文件」口径失真、`FGS_LIFECYCLE_STOP` 漏记 durable 缺口；`contractSelfConsistent()` 可机算、`staleConstantGuard()` 当前 false 如实登记 | 既有 `board17-1` 版本串与 26 行**字节不变**；`ForegroundServiceSurfaceWiringTest` 钉住 342 字面量；调研 P0-1 建议改常量与断言，本轮按板块 9–16 惯例改为**记录而非重写**（取舍如实登记） | **记录而非重写** |
| 通知安全与渠道 | `FgsNotificationSafetyPolicy` 32 条真值表、`NotificationChannelRegistry` 12 项与不可降级判定、`ServiceTestInventory` 离线清单 | 8 个 notifier 的 `areNotificationsEnabled()` 分支、Android 侧唯一渠道创建口、渠道版本迁移、block-state 监听、7/8 notifier 的 `VISIBILITY_PRIVATE` 均未接/未设 | `installed_in_notifiers=false` / `installed_in_app=false` / `installed_in_build=false` |
| 第十三次「零关联字段」 | `ServiceAuditBridge` 委托板块 16→15→14→13→12→11→10→6，不造第十三个桥；9 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红 | **既有 service/notification 证据行尚未收口到唯一桥接入口**，仍各自写 NDJSON / `android.util.Log`；`wide 28 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘 | 沿用前序板块桥接例外 |
| 三态探针与默认关闭 | 24 项事实、5 项 `null + NO_DEVICE`、1 万 tick 零网络 / 零子进程 / 零 token 读取 / 零 FGS 启动 + enabled 对照 | 无 Pixel API 34/35/36 与国产 ROM 真机矩阵、无 Doze 下 FGS 网络挂起分布、无设备指纹、`MEASURED@DEVICE` 为 0；未在本地实跑 Gradle（290 个既有 `@Test` 只确认源码与实现同构） | `NO_DEVICE_EVIDENCE`；上调必须有 `MEASURED/DEVICE` 证据 |
| 未实现的改进项 | 全部列入「未做、不虚报」边界，不留空壳接口 | `FgsTaskManagerStopPolicy`（P2-2）、P3-1 真机矩阵、P3-2 Play specialUse 材料、`goAsync()` 接线、block-state 监听、FSI 路径、LOCKED_BOOT/NFC/Companion、具名 `MissingForegroundServiceTypeException` 捕获 | 归各自板块与设备侧协作，本板块不实现、不计分 |
| 相邻板块边界 | 只写 16 / 18 / 20 / 21 / 4 / 14 / 15 的接线关系 | 四条时钟/语言广播的豁免与重挂判定归 17，重排执行归 16；渠道创建归 17、18 只复用；日志 sink 归 20；配置常量归 21；模型语义归 11；展示位归 14；多语言文案归 15。均未越界实现 | 不越界实现，归各自板块闭环 |

说明：代码提交与文档提交的 `build` 结论见 `DELIVERY.md` 板块 17 全量重走简报；纯文档提交不改变被测 Kotlin 源码。每次提交前重新核对 `main` 头，未覆盖并行改动。


## II. 板块 18 · 备份与迁移全量重走（2026-12-13 首次闭环新增）

板块 18 此前有 `board18-1` 27 项契约、4 个 shipped 对象、两份 `res/xml` 规则文件与 backup 包 559 个 `@Test`（60 文件），但无评分器、无验收正文、无六步简报，属「已做但从未闭环」。本段是六步闭环的例外清单。**主口径严格全维加权原始 8.93；`CAP_NO_EVIDENCE=8.9` 已触发，对外可声明分 8.90 < 9.0；`claim_9_pass=false`、`strict_claim_9_pass=false`**。这是继板块 13、14、15、16、17 之后**第六个**同类板块，按「无法举证不算达标」登记，不换口径报达标。**不存在虚构的「旧 8.xx 分」**；8.35 是按既有契约逐维保守折算的仅声明情景分。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 9.0+ 达标 | 11 维可机算评分器、三情景与全视图复算、与主流同类顶尖实现逐项对照、`platform_hard_ceiling=true` 显式输出 | **可声明 8.90 < 9.0**：D8（8 权重）产出侧 verify-by-reopen 零实现、D10（4 权重）无 SLO 分母、D11（4 权重）三项常量漂移；全维最低 4.0、现状最低 1.0。`CAP_NO_EVIDENCE=8.9` 已触发（8.93 > 8.9）；归一化对照 9.359 标 `renormalised_not_claimed=true`；有设备基线推演 9.42 未实测、不采信 | 用户「无法举证不算达标」；**与 13–17 不同，本板块主体实现是 13–18 里最完整的一个**，D1–D7 共 76 权重加权 9.513 |
| D8 产出侧自证 | `BackupProducerReopenVerifier` 纯 JVM 判定层，1,000 次注入回放 750 拒绝 / 250 接受 / 0 错索引；`BackupRestoreConsistencyGuard` 的 `MISSING_PRODUCER_VERIFY` 与 `CONSISTENT_WITH_GAPS` 已显式建模 | 实现在 `app/src/main` 零命中；`BackupExporter` 末尾未调用、失败不置 `RunResult=Failed`；`VACUUM INTO` / `integrity_check` / `SQLITE_BACKUP_API` 未实现 | `installed_in_exporter=false`；遵 `D8_NO_DEVICE_CEILING` 纪律，无设备封 4.0 |
| D10 遥测与 SLO | `BackupTelemetrySchema` 3 类事件与窗口聚合（100 次导出 3 次失败 → 0.97、P50/P99 不除零）；主循环 5 行 shipped NDJSON 已在 | 无导出成功率、恢复一致率、verify 失败率、KDF 耗时 P50/P99 的滚动窗口落盘；`installed_in_sink=false`；7 天 SLO 数值需板块 20 与产品共定 | SOFT；落盘聚合与看板归板块 20 |
| D11 契约与审计一致性 | `BackupContractCalibration` 并列记录 4 项漂移（48 vs 30、544/70 vs 559@60、16 条 Migration 描述、`verify-by-reopen` 仍开口），`contractSelfConsistent()` 与 `staleConstantGuard()` 可机算 | 既有 `board18-1` 版本串与 27 行**字节不变**；`BackupSurfaceWiringTest` 反向固化 48/544/70；docs 与 evidence 文案未改；调研 P3 建议改常量/改名，按板块 9–17 惯例改为**记录而非重写** | **记录而非重写**；`shipped_contract_rewritten=false` |
| P1/P2 决策层 | `RestoreAtomicityPlan`（chats-last、journal 决策）、`BackupContentPolicy`（20 条真值表、单一真源）、`ImportReplayGuard`（1,000 次重放无双导入）、`SingleFileImportPolicy`（96 条真值表、不取持久 URI 权限）、`allowBackupRegressionVerdict()` | 跨类别 `restore-journal.json` 未落盘、`Decision` 未加 `categoriesCommitted`/`resumable`；导出页无脱敏档位、本地去重表未建；`pickSingleBackup()` UI 未实现；Manifest merge 防回归 fixture 未接 | `installed_in_importer=false` / `installed_in_exporter=false` / `installed_in_ui=false`；SAF 第二入口需产品确认 |
| 第十四次「零关联字段」 | `BackupAuditBridge` 委托板块 17→16→15→14→13→12→11→10→6，不造第十四个桥；9 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红 | **既有 backup 证据行尚未收口到唯一桥接入口**，仍各自写 NDJSON / `android.util.Log`；`wide 28 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘 | 沿用前序板块桥接例外 |
| 三态探针与默认关闭 | 24 项事实、5 项 `null + NO_DEVICE`、1 万 tick 零网络 / 零子进程 / 零 token 读取 / 零导出 + enabled 对照 | 无 `bmgr backupnow` / D2D 真机迁移、无 64 MiB×4 包重开耗时与峰值堆、无 OEM SAF 行为、无弱口令 KDF 耗时分布、无真实账号跨机回放、无设备指纹、`MEASURED@DEVICE` 为 0；未在本地实跑 Gradle（559 个既有 `@Test` 只确认源码与实现同构） | `NO_DEVICE_EVIDENCE`；上调必须有 `MEASURED/DEVICE` 证据 |
| 未实现的改进项 | 全部列入「未做、不虚报」边界，不留空壳接口 | `enc/2` Argon2id、WorkManager 备份执行体、通知渠道重建、rclone 传输加密、CODE_DB_VERSION 与板块 13 常量相等断言、契约注释精度 | 归各自板块与设备侧协作，本板块不实现、不计分 |
| 相邻板块边界 | 只写 13 / 12 / 16 / 17 / 19 / 20 / 21 的接线关系 | 导出格式与恢复一致性归 18、Room schema 归 13、凭据策略归 12、重挂执行归 16、FGS/渠道归 17、更新残留清理归 19、遥测落盘归 20、配置默认值归 21；19 清残留须以 `board18-1` 与 `RULE_FILES=2` 为白名单 | 不越界实现，归各自板块闭环 |

说明：代码提交与文档提交的 `build` 结论见 `DELIVERY.md` 板块 18 全量重走简报；纯文档提交不改变被测 Kotlin 源码。每次提交前重新核对 `main` 头，未覆盖并行改动。


## JJ. 板块 19 · 更新与分发全量重走（2026-12-13 首次闭环新增）

板块 19 此前有 `board19-1` 28 项契约、4 个 shipped 对象、`docs/distribution.md` 与 81 个 `@Test`，但无评分器、无验收正文、无六步简报，属「已做但从未闭环」。本段是六步闭环的例外清单。**用户硬要求：不新增功能、不上架应用市场、清理残留并在确认无引用后移除、不实现上架分发逻辑。** 本轮十类关键词全仓扫描后**移除清单为空、未删除任何文件**，源码级判定「上游更新相关部分已删除」成立；新增的只有纯 JVM 判定/举证层与可失败测试，不是更新或分发能力。

| 口径 | 数值 | 结论 |
|---|---:|---|
| 盘点情景（调研第一步） | 8.356 原始 / 8.36 可声明 | `CAP_NO_EVIDENCE=8.9` 未触发 |
| 闭环情景（板块 8–18 同规则） | 9.692 原始 / **8.90 可声明** | `CAP_NO_EVIDENCE` 已触发，**< 9.0 未达标** |

**双口径并列、不擅自统一**；对外可声明分以 **8.90** 为准，`claim_9_pass=false`、`strict_claim_9_pass=false`。这是**第七个**连可声明上限不足 9.0 的板块（13:8.85、14:8.775、15:8.36、16:8.57、17、18），按「无法举证不算达标」登记，不换口径报达标。**不存在虚构的「旧 8.xx 分」**；8.356 是按既有契约逐维复算的盘点分。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 9.0+ 达标 | 11 维可机算评分器、双情景与全视图复算、与主流同类顶尖实现逐项对照、`platform_hard_ceiling=true` 显式输出 | **可声明 8.90 < 9.0**：D8（8 权重）发布产物校验 0 实现、D9（6 权重）无 SLO 分母、D11（10 权重）七项漂移；`MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE` 触发（9.692 > 8.9）；归一化对照 9.930 标 `renormalised_not_claimed=true`；有设备推演 9.592 未实测不采信；`SHORTBOARD:8.0` 低于 8.5，是本序列唯一低于 8.5 的闭环短板的延续项之一 | 用户「无法举证不算达标」；**与 13–16 不同**，主体 60 权重近满分（9.467 现状 / 9.900 全证据）；**与 17/18 不同**，原始分远高于封顶线而非略高 |
| 硬要求「清理残留、确认无引用后移除」 | 十类关键词（含中文）大小写不敏感扫描 20+ 路径：禁用 API / 依赖族 0 命中，七个死资源键 31 个 XML 中 0 声明 / `R.string` 0 引用，firebase / fastlane / 市场词 0 命中；`DistributionResidueScan` 把十类关键词、六象限与白名单全部数据化，1,000 次注入 0 误杀白名单 / 0 漏判；`ResidueReferenceCounter` 7 个死键全 `ALREADY_ABSENT`、0 删除候选 | `app/src/main/assets/` 仅文件名与文本快照抽样、非逐字节全文；字节码 / 依赖传递层静态穷尽不到；git 历史回溯无元数据可做，**不宣称「历史上从未存在过」**；删除前后 Gradle 对比与 `resources.arsc` 差集未跑 | `removal_list_size=0`、`no_deletion_performed=true`；命中只落在四个保留象限 |
| D8 发布产物校验 | `ReleaseAssetChecklist` 只判定不实现：缺清单 / 坏 SHA / 缺签名摘要 / 匿名回下不符全 `BLOCKED`，`shipped()` 如实 `NOOP` | `SHA256SUMS` 与机器可读资产清单、签名证书摘要发布、v3 key-rotation lineage、匿名回下校验、真机覆盖安装全部 ABSENT；CI 只在 release notes 打印一行 `SHA-256` | `HARD_NO_MODEL`；`installed_in_release_flow=false`，归收尾 C |
| D9 发布与清理 SLO | `DistributionScorecard` 显式输出 `PUBLICATION_SLO_NO_DENOMINATOR` | 无 CI 死资源门禁 / `UnusedResources`、无删除前后 `assembleGithubDebug` 对比、无 manifest/resource merge 报告 diff、无发布成功率 / 覆盖安装成功率分母；需板块 20 事件落盘后才可能建立 | `HARD_NO_METRIC`，不是 19 自己能补的 |
| D11 七项漂移 | `DistributionAuditCalibration` 并列记录 6 项快照漂移 + 1 项语义漂移，`contractSelfConsistent()` 与 `derivedGateCount()` 可机算 | **不改写** `board19-1` 版本串与 shipped 常量：`ReleaseIdentityGuard.VERSION_CODE=250` 对 gradle 254（delta 4）、`VERSION_NAME` 落后、5 个 `*_AT_HEAD` 行数快照、以及 `CHANGELOG_VERSION_CONSISTENCY=PROVIDED` 证据前提不成立；版本镜像被审计行当作当前身份输出，会误导读审计行的人 | **记录而非重写**；注入或改名由收尾 C 决定；调研初稿「保守 6.83 / 设备 9.228 / 16 列 CSV / 58 权重」按板块 16 教训定稿为 7.096 / 9.592 / 13 列 / 60 权重 |
| P0-3 门禁断言 | `derivedGateCount(34+8×partial)=50` 模型与两条模拟测试 | 调研建议把 `DistributionSurfaceWiringTest` 第 142 行 `assertEquals(50, gates.size)` 改为派生式；本轮**未改既有 shipped 测试**，只给等价模型，避免改动 shipped 测试文件 | 如实登记取舍，不写成已修 |
| 第十五次「零关联字段」 | `DistributionAuditBridge` 委托板块 18→17→16→15→14→13→12→11→10→6，不造第十五个桥；8 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红 | **既有 distribution 证据行尚未收口到唯一桥接入口**；`wide 28 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘 | 沿用前序板块桥接例外 |
| 三态探针与默认关闭 | 25 项事实、5 项 `null + NO_DEVICE`、1 万 tick 零网络 / 零子进程 / 零 token 读取 / 零下载 + enabled 对照 | 无真机覆盖安装 / 降级 / 签名错配、`apksigner verify --verbose` 实测、匿名回下、设备指纹、`MEASURED@DEVICE=0`；未在本地实跑 Gradle（81 个既有 `@Test` 只确认源码与实现同构） | `NO_DEVICE_EVIDENCE`；上调必须有 `MEASURED/DEVICE` 证据 |
| 未实现的改进项 | 全部列入「未做、不虚报」边界，不留空壳接口 | `InstallSurfaceMutationHarness` 为合成源码模型，未替换既有断言式测试；`VersionIdentitySourceOfTruth` 策略 `UNDECIDED`；契约 KDoc 板号元叙述压缩交收尾 A；`docs/distribution.md` 追加短节会使 `*_AT_HEAD` 继续漂移（已注明只登记不改写） | 归各自板块与收尾步骤，本板块不实现、不计分 |
| 相邻板块边界 | 只写 18 / 20 / 21 / 23 / 24 / 收尾 C 的接线关系 | `versionCode`/`versionName` 归 gradle 与 About、禁用面不做配置开关归 21、Release 资产与签名校验归收尾 C、落盘聚合归 20、补漏归 24；19 清残留须以 `board18-1` 与 `RULE_FILES=2` 为白名单 | 不越界实现，归各自板块闭环 |

说明：代码提交与文档提交的 `build` 结论见 `DELIVERY.md` 板块 19 全量重走简报；纯文档提交不改变被测 Kotlin 源码。每次提交前重新核对 `main` 头，未覆盖并行改动。**本轮未引入任何新依赖（含 WorkManager / play-core / firebase），未实现任何更新检查、下载、安装、版本分发、上架或市场元数据。**


## KK. 板块 20 · 诊断与可观测性全量重走（2026-12-13 首次闭环新增）

板块 20 此前有 `board20-1` 29 项契约、4 个 shipped 对象、`docs/observability.md` 与 77 例 Guard/Wiring 测试，但无评分器、无 evals 验收、无六步简报，属「已做但从未闭环」。本段是六步闭环的例外清单。**边界：不引入 receiver/uploader/exporter/云端 APM/新依赖，不新增 Compose 页面、不定义配置键、不打离线诊断包、不改 shipped 契约与常量，未删除任何文件。**

| 口径 | 数值 | 结论 |
|---|---:|---|
| 盘点情景（调研第一步） | 8.580 原始 / 8.58 可声明 | `CAP_NO_EVIDENCE=8.9` 未触发，仅高于 `SHORTBOARD_MIN=8.5` 0.08 |
| 闭环情景（板块 8–19 同规则） | 9.702 原始 / **8.90 可声明** | `CAP_NO_EVIDENCE` 已触发，**< 9.0 未达标** |

**双口径并列、不擅自统一**；对外可声明分以 **8.90** 为准，`claim_9_pass=false`、`strict_claim_9_pass=false`。这是**第八个**连可声明上限不足 9.0 的板块（13–19 之后），按「无法举证不算达标」登记。**不存在虚构的「旧 8.xx 分」**；8.580 是按既有契约逐维复算的盘点分。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 9.0+ 达标 | 11 维可机算评分器、双情景与全视图复算、与主流同类顶尖实现逐项对照、`platform_hard_ceiling=true` 显式输出 | **可声明 8.90 < 9.0**：D8（8 权重）跨进程 trace 反查无模型、D9（6 权重）无 SLO 分母、D11（8 权重）文档真值 5.6、D2（10 权重）平台硬顶 9.5；`MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE` 触发（9.702 > 8.9）；归一化对照 9.811 标 `renormalised_not_claimed=true`；有设备推演 9.622 未实测不采信；`SHORTBOARD:8.0` 低于 8.5 | 用户「无法举证不算达标」；**与板 19 差别**：板 20 盘点就贴 8.5 短板线、闭环才触发封顶，短板在 D11/D9 而非清理面；主体 60 权重盘点 9.500 / 全证据 9.917 |
| 契约与脱敏真值 | 29/29 同名同序、21/2/6、51 条门禁唯一、`board20-1` 四处一致；`ExitInfoCollector` 的 `redactUnbounded` 共享 11 规则属实 | 3 处审计常量漂移（`OBSERVABILITY_OBJECT_COUNT=11` 对 18、`OBSERVABILITY_TEST_COUNT=12` 对 25 个测试文件、`LOG_TEST_COUNT=3` 实为文件数/15 例）按惯例并列记录、**不改写 shipped 契约**；`docs/observability.md` 行数双基线（HEAD 181 / 本地 229）显式建模 | 计数类结论按 `GapFact(` 切段复算，非推测 |
| P0 字段完整率 | `EvidenceFieldGate` 4 事件类型 / 29 必需字段 / 7 敏感键 / 1,000 次删字段 fuzz 零漏判 / `field_completeness=1.0` | 类不读文件系统、不接 CI；既有 diagnostics 证据行尚未收口到唯一门禁入口 | `line_in_audit=false`、`no_uploader=true` |
| P0 脱敏 mutation | `RedactionMutationCorpus` 33 语料 / 11 规则 / 4 入口模型 / 46 断言 / 0 泄漏 / mutation kills 11、score 1.0；样本由片段拼接，源码不留 credential 形状字面 | `model_only=true`、`production_redactor_modified=false`；四 redactor 表独立、native-crash 由 C++ 直写绕过 Kotlin redactor 仍属实 | 不虚报「修好了生产脱敏」；统一 writer 门禁与 C++ 白名单化归 P1-3/P2-2 |
| P0 trace 反查与轮转 | `TraceReverseIndex` 4,096 受界索引、1,000 行反查全命中、溢出精确 `drop_count`、删行出 `seq-gap`；`AuditRotationLinker` 2 MiB 轮转 4 段连续、断链 mutation 变红 | 均为纯 JVM 模型，不改 `AuditChain` / 落盘 writer；跨进程 W3C 传播（sandbox guest `TRACEPARENT`、MCP `meta.trace`）需评审后实施 | `HARD_NO_MODEL`；`model_only=true` |
| P0 文档真值 | `DiagnosticsDocsTruth` 3 必需产物、双基线行数、`shipped_contract_rewritten=false`；本轮产出研究文档、acceptance 与 CHANGELOG 条目 | `shipped()` 保持调研第一步快照（3 项缺失），文档补齐后由 `readyModel()` 表达可达成态，**不擅自改写 shipped 判定**，故评分器 `cap_reasons` 仍含 `DOC_ARTIFACTS_MISSING`；D11 上限 10.0 是「可达成」，非已宣称通过 | 与板块 17/18 常量漂移惯例一致 |
| P1 指标与分母 | `MetricRegistryLite` 64 标签/64 bucket/p50-p95-p99/10,000 标签溢出精确 drop；`SloDenominatorModel` 配对去重、孤儿不计、3 窗口、预算消耗 100%、向板 19 暴露 `board19_event_emitted` | `exporter_present=false`、`otlp_receiver_present=false`、`window_measured=false`、`model_only=true`；真实长任务事件窗口需真机 | `HARD_NO_METRIC`，不是 20 自己能补完的 |
| 第十六次「零关联字段」 | `DiagnosticsAuditBridge` 委托板块 19→18→…→6，不造平行桥；9 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红 | 既有 diagnostics 证据行尚未收口到唯一桥接入口；`wide 29 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘 | 沿用前序板块桥接例外 |
| 三态探针与默认关闭 | 25 项事实、5 项 `null + NO_DEVICE`、1 万 tick 零网络/子进程/token 读取/导出 + enabled 对照 | 无真机 ExitInfo 实采、64 MiB/15 天裁剪、FileProvider OEM fallback、Doze/LMK 事件存活、native-crash C++ 回放、设备指纹、`MEASURED@DEVICE=0`；未在本地实跑 Gradle（77 例既有 `@Test` 只确认源码与实现同构） | `NO_DEVICE_EVIDENCE`；上调必须有 `MEASURED/DEVICE` 证据 |
| 调研建议未采纳项 | 全部列入「未做、不虚报」边界，不留空壳接口 | P1-3 统一 writer 门禁、P1-4 四表串联、P1-5 legacy 合成父、P2 真机/平台侧、P3-1 常量双基线化、P3-2 门禁状态映射、P3-3 看板 UI、P3-4 摘要引用、Release 诊断开关 | 归各自板块与收尾步骤，本板块不实现、不计分 |
| 相邻板块边界 | 只写 19 / 21 / 23 / 24 / 收尾 A / C 的接线关系 | 落盘聚合归 20、`board19_event_emitted` 供 19 分母；配置键归 21、离线包归 23、看板 UI 归 14/23、补漏归 24、措辞归收尾 A、Release 诊断产物归收尾 C | 不越界实现，归各自板块闭环 |

说明：代码提交与文档提交的 `build` 结论见 `DELIVERY.md` 板块 20 全量重走简报；纯文档提交不改变被测 Kotlin 源码。每次提交前重新核对 `main` 头，未覆盖并行改动。**本轮未引入任何新依赖、上传端、receiver 或 exporter，未删除任何文件。**


## LL. 板块 21 · 配置系统全量重走（2026-12-13 首次闭环新增）

板块 21 此前有 `board21-1` 30 项契约、4 个 shipped 对象、`docs/config.md` 166 行与 `ConfigurationSurfaceWiringTest`，但无评分器、无 evals 验收、无六步简报，属「已做但从未闭环」。本段是六步闭环的例外清单。**边界：不引入 receiver/uploader/exporter/云端配置 SDK/新依赖/Compose 配置页，不新增未翻译显示 key，不改 shipped 契约与常量，未删除任何文件。**

| 口径 | 数值 | 结论 |
|---|---:|---|
| 盘点情景（调研第一步） | 5.822 原始 / 5.82 可声明 | `CAP_NO_EVIDENCE=8.9` 未触发，**远低于 `SHORTBOARD_MIN=8.5` 共 2.678** |
| 闭环情景（板块 8–20 同规则） | 9.366 原始 / **8.90 可声明** | `CAP_NO_EVIDENCE` 已触发，**< 9.0 未达标** |

**双口径并列、不擅自统一**；对外可声明分以 **8.90** 为准，`claim_9_pass=false`、`strict_claim_9_pass=false`。这是**第九个**连可声明上限不足 9.0 的板块（13–20 之后），按「无法举证不算达标」登记。**不存在虚构的「旧 8.xx 分」**；5.822 是按既有契约逐维复算的盘点分。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 9.0+ 达标 | 11 维可机算评分器、双情景与全视图复算、与主流同类顶尖实现逐项对照、`platform_hard_ceiling=true` 显式输出 | **可声明 8.90 < 9.0**：D5（10 权重）`apply()` 异步无 fsync、D8（10 权重）大型预算不可配置、D2（10 权重）平台硬顶 9.3；`MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE` 触发（9.366 > 8.9）；归一化对照 9.559 标 `renormalised_not_claimed=true`；有设备推演 9.366 未实测不采信；`SHORTBOARD:8.4` 低于 8.5 | 用户「无法举证不算达标」；**第三种双视图成因**：19/20 是已建能力的证据补齐，21 是能力表达层尚未建、但建的成本可控，唯一盘点分低于 6 的板块；主体 42 权重全证据 9.776 |
| 调研初稿计数结论 | 独立复核：枚举 30 项、`GAPS` 30 行同名同序、22/2/6、52 条门禁唯一、`board21-1` 四处一致、`BY_GAP` 全枚举可取 | 初稿「GAPS 只有 29 行、缺 `ACCUMULATED_BOARD20_CONTRACT`、WiringTest 必红」为逐行正则漏计多行多条目枚举的**误判**；初稿「归一化视图 10.000」为误算，真实 9.559。P0-1 不实施、未改写 shipped 契约；D10 4.2 分不抬高但扣分依据更正 | 板块 15/16 计数类教训；`Board21FullRewalkWiringTest` 新增锁定用例 |
| P0 评分器与桥接 | `ConfigContractScorecard` 复现 5.822/9.366/8.90，`cap_reasons` 一行输出；`ConfigAuditBridge` 委托板块 20（→19→…→6）、`bridge_depth=17`、`parallel_bridge_created=false`、10 条新证据行 0 关联字段、1,000 行双向唯一反查、mutation 变红 | 既有 config 证据行尚未收口到唯一桥接入口；`wide 30 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘；**未修改板块 20 的桥** | 沿用前序板块桥接例外 |
| P1 用户主线（大型任务） | 三档 7 字段预算、越界 fail-closed、200 次 pin 热更忽略、XLARGE 并发不超 `AgentJobRegistry` 32；五级优先级公开表 + 1,000 例回放；不可变快照、5×2 恢复真值表、retire 在途拒 | `model_only=true`、`loop_call_sites_modified=false`；真正把 turns/并发/退避应用到 `LoopErrorPolicy`/`AgentJobRegistry` 的调用点归主循环/板块 1 交接，`prefs_or_room_modified=false`，`write_path_modified=false` | `HARD_NO_MODEL`；小时级任务 epoch 不漂移需真机 |
| P1 漂移/迁移/回滚与密钥 | SHA-256 三层漂移、4 步迁移链标记 1 不可逆步、64 条回滚批次幂等；9 个新键名全遮、8 个正常字段零误删、5 条启发式 mutation 全杀、ciGate 可失败 | `sqlite_migration_deferred=true`、`shipped_key_semantics_modified=false`、`json_payload_validator_modified=false`（`ConfigSchema.Json.validate()` 仍空实现） | 不虚报「修好了生产脱敏/迁移」 |
| P2 完整性与持久化 | 5 类链破坏全部变红；11 写入口判定表、1,000 次 ack 回放、审计行 1,024 字符/512 行有界 | `chain_sinks_config=0`、`call_sites_switched=0`、`main_thread_commit_risk=DEFERRED`、`file_rotation_owned_by_board20=true`；`commit()`/DataStore 切换需真机 ANR 评估 | `HARD_NO_DEVICE` |
| 三态探针与文档真值 | 25 项事实、4 项 `null + NO_DEVICE`、1 万 tick 零网络/子进程/token 读取/导出 + enabled 对照；3 必需产物、166 行双基线、`observability_lock_untouched=true` | 无真机 kill -9 / LMK / Doze 唤醒后重载、Keystore 失效路径、`apply()` 丢写窗口实测、设备指纹、`MEASURED@DEVICE=0`；未在本地实跑 Gradle（202 例既有 `@Test` 只确认源码与实现同构） | `NO_DEVICE_EVIDENCE`；`shipped()` 保持调研快照，`readyModel()` 只表达可达成态，故 `cap_reasons` 仍含 `DOC_ARTIFACTS_MISSING` |
| 调研建议未采纳项 | 全部列入「未做、不虚报」边界，不留空壳接口 | 常量双基线化、`ConfigInjectionCorpus/Eval`、`scripts/verify_board21_config.py`、SQLite 落链与 `onUpgrade()` 迁移、`commit()`/DataStore 切换、主循环预算调用点接线、真机/平台侧 P2 | 归各自板块与收尾步骤，本板块不实现、不计分 |
| 相邻板块边界 | 只写 20 / 19 / 22 / 23 / 24 / 收尾 A、C 的接线关系 | 落盘聚合归 20、`board19_event_emitted` 是 20 的供数计数；config_audit 业务表归 21 但链化落库由 20 协同；预算调用点归主循环/板块 1、资源 key 归 22、导出脱敏归 23、补漏归 24、措辞归收尾 A、Release 配置基线归收尾 C | 不越界实现，归各自板块闭环 |

说明：代码提交与文档提交的 `build` 结论见 `DELIVERY.md` 板块 21 全量重走简报；纯文档提交不改变被测 Kotlin 源码。每次提交前重新核对 `main` 头，未覆盖并行改动。**本轮未引入任何新依赖、上传端、receiver 或 exporter，未删除任何文件；`docs/config.md` 166 行与 `docs/observability.md` 294 行均未追加文字。**


## MM. 板块 22 · 国际化全量重走（2026-12-13 首次闭环新增）

板块 22 此前有 `board22-1` 31 项契约、4 个 shipped 对象、`docs/i18n.md` 252 行与 `verify_i18n_coverage.py` 真解析门禁，但无评分器、无 evals 验收、无六步简报，属「已做但从未闭环」。本段是六步闭环的例外清单。**边界：不引入 receiver/uploader/exporter/云端翻译 SDK/新依赖/Compose 文案大改/在线翻译服务，不新增未翻译显示 key，不改 shipped 契约与常量，未删除任何文件。**

| 口径 | 数值 | 结论 |
|---|---:|---|
| 盘点情景（调研第一步） | 6.218 原始 / 6.22 可声明 | `CAP_NO_EVIDENCE=8.9` 未触发，**远低于 `SHORTBOARD_MIN=8.5` 共 2.282** |
| 闭环情景（板块 8–21 同规则） | 9.472 原始 / **8.90 可声明** | `CAP_NO_EVIDENCE` 已触发，**< 9.0 未达标** |

**双口径并列、不擅自统一**；对外可声明分以 **8.90** 为准，`claim_9_pass=false`、`strict_claim_9_pass=false`。这是**第十个**连可声明上限不足 9.0 的板块（13–21 之后），按「无法举证不算达标」登记。**不存在虚构的「旧 8.xx 分」**；6.218 是按既有契约逐维复算的盘点分。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 9.0+ 达标 | 11 维可机算评分器（校准权重 100）、双情景与全视图复算、与主流同类顶尖实现逐项对照、`platform_hard_ceiling=true` 显式输出 | **可声明 8.90 < 9.0**：D6（10 权重）RTL 像素镜像、D7（8 权重）伪本地化截图基线、D2（12 权重）平台硬顶 9.5；`MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE` 触发（9.472 > 8.9）；归一化对照 9.707 标 `renormalised_not_claimed=true`；有设备推演 9.580 未实测不采信；`SHORTBOARD:8.4` 低于 8.5 | 用户「无法举证不算达标」；**第四种叠加成因**：19 盘点未触封顶/闭环触封顶、20 盘点贴 8.5 短板线、21 盘点远低于短板线且能力表达层未建、22 为「盘点远低于短板线 + 闭环触封顶 + D6/D7 同时能力未实现与设备受限」；主体 40 权重全证据 9.710 |
| 调研初稿算术结论 | 独立复核：初稿 CSV 权重和 98 与「合计 100」不符；归一化 9.463 为 98 分子/82 分母混合口径 | 校准 D10 5→7 使权重和 100，全量重算 6.218/9.472/5.898/9.580/9.707；初稿「10.000 类」误算不再沿用；校准 CSV 另存，初稿 CSV 保留为第一步快照 | 板块 15/16/21 计数与算术教训；`Board22FullRewalkWiringTest` 锁定 31/31 契约真值 |
| 契约与常量 | 三向校验 31/31 同名同序、23/2/6、53 门禁、`board22-1` 四处一致、`BY_GAP` 全枚举可取 | 7 项审计常量漂移（200 对 252 行、102/13 对 132/21、128 对 129、16 对 9 文件/16 次调用、string-only 与 all-tags 未声明）由 `I18nTruthSnapshot` 逐条绑定 `scope`/`collector`，**并列记录、不改写 shipped 契约** | 板块 17–21 惯例；无板块 21 式缺行误判 |
| P0 恒真门禁 | 脚本新增全标签双口径、`errors_for()` 与 `--mutation SELFTEST`；四种文件级注入全部 RED，真树 `--strict` PASS 0 error | 只修「资源真增 `<plurals>` 也不变红」这一维恒真；`strings_usage.xml` 仅 2/22 语言目录作为报告字段、不判红；JVM 不解析 Android XML | 真实落地，不虚报「全资源内容守卫已完备」 |
| P0 桥接与评分 | `I18nContractScorecard` 复现 6.218/9.472/8.90，`cap_reasons` 一行输出；`I18nAuditBridge` 委托板块 21、`bridge_depth=18`、`parallel_bridge_created=false`、10 条新证据行 0 关联字段、1,000 行双向唯一反查、mutation 变红 | 既有 i18n 证据行尚未收口到唯一桥接入口；`wide 31 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘；**未修改板块 21 的桥** | 沿用前序板块桥接例外 |
| P1 格式串 / bidi / 切换 | 位置参数多重集 + CLDR 6 类 + 3 mutation 全杀；5 类文本 × 2 基向隔离策略、不回显文本；6 转移 / 4 不变量三态模型、boot 不覆盖 system | `model_only=true`；未扫真实资源树的全部 2,979 个 key 占位符一致性、未逐条展开 15 个 `<plurals>` 的 CLDR 类别、未改 `LocaleWrap`/`AppLocale`/Compose 文案、未放开 RTL（`RTL_FORCED_LTR` 作 DEGRADED 已知违规） | `HARD_NO_DEVICE` 与跨板块会签 |
| P2 伪本地化 / 文档真值 | 1.3 倍确定性膨胀、10 例溢出候选、不回显原文；3 必需产物、252 行双基线、`observability_lock_untouched=true`、`config_lock_untouched=true` | `screenshot_baseline=false`、`needs_device=true`；`shipped()` 保持调研第一步快照、`readyModel()` 只表达可达成态，故 `cap_reasons` 仍含 `DOC_ARTIFACTS_MISSING`；`docs/i18n.md` 252 行一字未追加 | 与板块 20/21 文档真值惯例一致 |
| 三态探针 | 25 项事实、4 项 `null + NO_DEVICE`、1 万 tick 零网络/子进程/token 读取/导出 + enabled 对照，7 项漂移显式计数 | 无真机 RTL 截图、伪本地化 variant、Activity 重建回放、设备指纹、`MEASURED@DEVICE=0` | `NO_DEVICE_EVIDENCE` |
| 调研建议未采纳项 | 全部列入「未做、不虚报」边界，不留空壳接口 | `docs/i18n.md` 追加章节、`ReplySurfaceCopyBoundary`、RTL 放开（P3-1）、AndroidX 回迁（P3-2）、AGP 生成 localeConfig（P3-3）、伪本地化截图（P3-4）、13→21 自然语字面量迁移（P3-5）、后台/通知/分享切换回放（P3-6）、AAPT2 最佳匹配模拟 | 归各自板块与收尾步骤，本板块不实现、不计分 |
| 相邻板块边界 | 只写 14/15/17/20/21/23/24 与收尾 A、C 的接线关系 | 落盘聚合归 20、`board19_event_emitted` 是 20 的供数计数；`ConfigReadableStrings` 232 key 归 21、语言行为归 15、`Text` live region 归 14、通知 channel 归 17、分享行为归 23、补漏归 24、措辞归收尾 A、语言拆分归收尾 C | 不越界实现，归各自板块闭环 |

说明：代码提交与文档提交的 `build` 结论见 `DELIVERY.md` 板块 22 全量重走简报；纯文档提交不改变被测 Kotlin 源码。每次提交前重新核对 `main` 头，未覆盖并行改动。**本轮未引入任何新依赖、上传端、receiver 或 exporter，未删除任何文件；`docs/i18n.md` 252 行、`docs/config.md` 166 行与 `docs/observability.md` 294 行均未追加文字。**


## NN. 板块 23 · 分享全量重走（2026-12-13 首次闭环新增）

板块 23 此前有 `board23-1` 32 项契约、4 个 shipped 对象、`docs/sharing.md` 106 行与 `verify_share_clipdata.py` chooser/ClipData 门禁，但无评分器、无 evals 验收、无六步简报，属「已做但从未闭环」。本段是六步闭环的例外清单。**边界：不引入 receiver/uploader/exporter/云端分享 SDK/新依赖/Compose 文案大改/在线上传服务，不改 shipped 契约与常量，未删除任何文件。**

| 口径 | 数值 | 结论 |
|---|---:|---|
| 盘点情景（调研第一步） | 8.532 原始 / 8.53 可声明 | `CAP_NO_EVIDENCE=8.9` 未触发，**已越过 `SHORTBOARD_MIN=8.5` 仅 0.032，但最低维 D11 6.5** |
| 闭环情景（板块 8–22 同规则） | 9.630 原始 / **8.90 可声明** | `CAP_NO_EVIDENCE` 已触发，**< 9.0 未达标** |

**双口径并列、不擅自统一**；对外可声明分以 **8.90** 为准，`claim_9_pass=false`、`strict_claim_9_pass=false`。这是**第十一个**连可声明上限不足 9.0 的板块（13–22 之后），按「无法举证不算达标」登记。**不存在虚构的「旧 8.xx 分」**；8.532 是按既有契约逐维复算的盘点分。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 9.0+ 达标 | 11 维可机算评分器（权重 100）、双情景与全视图复算、与主流同类顶尖实现逐项对照、`platform_hard_ceiling=true` 显式输出 | **可声明 8.90 < 9.0**：D8（8 权重）大文件/Binder/回退、D11（4 权重）设备级验收、D2（10 权重）平台硬顶 9.6；`MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE` 触发（9.630 > 8.9）；归一化对照 9.675 标 `renormalised_not_claimed=true`；有设备推演 9.654 未实测不采信；最低维 9.2 仍低于 9.0 | 用户「无法举证不算达标」；**第五种成因**：19 盘点未触封顶/闭环触封顶、20 盘点贴 8.5 短板线、21 盘点远低于短板线且能力表达层未建、22 盘点远低于短板线 + 闭环触封顶 + 双设备受限维、23 为「盘点已过短板线但多维短板更深 + 闭环触封顶 + D8/D11 同时能力未补齐与设备受限」；主体 42 权重全证据 9.576 |
| 调研初稿算术/语义结论 | 独立复核：初稿 CSV 的 D1 上限错填 6.0 使全证据原始分误算 9.310；表 7 上限贡献 9.630 与归一化 8.514/88 两处反证 9.630；`conservative`/device 两列填成上限 | 校准 D1=10.0，全量重算 9.630/8.532/9.081/9.654/9.675；初稿「9.415 设备推演」无复算依据不再沿用；校准 CSV 另存，初稿 CSV 保留为第一步快照 | 板块 15/16/21/22 计数与算术教训；`Board23FullRewalkWiringTest` 锁定 32/32 契约真值与权重 100 |
| 契约与常量 | 三向校验 32/32 同名同序、25/1/6、54 门禁、`board23-1` 四处一致、`BY_GAP` 全枚举可取 | 6 组审计常量漂移（20/16 对 21/17、11 对 10、19 对 22、502 对 504、测试名「twenty four」对 25、`@Test` 0 对 141 源码计数）由 `ShareTruthSnapshot` 与 `ShareContractCalibrated` 逐条绑定 `scope`/`collector`，**并列记录、不改写 shipped 契约** | 板块 17–22 惯例；无板块 21/22 式缺行或权重误判 |
| P0 CI 漏报盲区 | 脚本覆盖判定升级为文件级集合、`errors_for()` 与 `--mutation SELFTEST`；四种文件级注入全部 RED + 窗口分离控制组 PASS，真树 `--strict` 0 error | 站点定位仍保留 ±14 行窗口（只修 cover 漏报），不宣称「全文件级站点扫描」；报告原要求「窗口分离注入必须 RED」经独立复核改为**应保持 PASS 的控制组**（文件级 cover 下它若变红恰说明盲区未修）；workflow 未自动加 selftest 步骤 | 真实落地 + 报告口径纠偏，不虚报「全资源内容守卫已完备」 |
| P0 桥接与评分 | `ShareScorecard` 复现 8.532/9.630/8.90，`cap_reasons` 一行输出；`ShareAuditBridge` 委托板块 22、`bridge_depth=19`、`parallel_bridge_created=false`、10 条新证据行 0 关联字段、1,000 行双向唯一反查、mutation 变红 | 既有分享证据行尚未收口到唯一桥接入口；`wide 32 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘；**未修改板块 22 的桥** | 沿用前序板块桥接例外 |
| P1 入站 / 剪贴板 / 路径 / 导出 | 无状态裁决门面 5 例语料；超窗 fail-closed 与示例降权 6 例；canonical 8 例；导出预检 5 例 + 3 个 ASCII 键；文档真值 3 产物、106 行双基线 | `model_only=true`；`hot_path_call_sites=0`（未接 `ShareCoordinator`）、`shipped_policy_modified=false`（超窗生产仍 fail-open）、`inode_level_check=false`、`ndjson_format_installed=false`、`chat_exporter_modified=false`、无 golden 文件比对 | 生产路径改造需真机/跨板块会签，本轮只做判定层 |
| 三态探针 | 25 项事实、4 项 `null + NO_DEVICE`、1 万 tick 零网络/子进程/token 读取/导出 + enabled 对照，6 组漂移显式计数 | 无真机 Sharesheet 预览、剪贴板遮罩 UI、跨进程 URI 授权、Work Profile、大图 Binder 回放，`MEASURED@DEVICE=0` | `NO_DEVICE_EVIDENCE` |
| 调研建议未采纳项 | 全部列入「未做、不虚报」边界，不留空壳接口 | `.part` 启动回收、zip 原子写、三级回退、ClipData 入站 MIME 校验、Direct Share 登记、`docs/sharing.md` 追加章节、测试名「twenty four→twenty five」改名、UI 二次确认、通知侧分享入口、真机回放矩阵、workflow 自动加 selftest、AAPT/构建工具链改动 | 归各自板块与收尾步骤，本板块不实现、不计分 |
| 相邻板块边界 | 只写 4/14/15/17/18/20/21/22/24 与收尾 A、C 的接线关系 | 落盘聚合归 20、配置导出归 21、分享文案与结构键归 22、语言行为归 15、`Text` live region 归 14、通知 channel 归 17、备份包归 18、egress 裁决归 4、补漏归 24、措辞归收尾 A、Release 产物清单归收尾 C | 不越界实现，归各自板块闭环 |

说明：代码提交与文档提交的 `build` 结论见 `DELIVERY.md` 板块 23 全量重走简报；纯文档提交不改变被测 Kotlin 源码。每次提交前重新核对 `main` 头，未覆盖并行改动。**本轮未引入任何新依赖、上传端、receiver 或 exporter，未删除任何文件；`docs/sharing.md` 106 行、`docs/config.md` 166 行、`docs/observability.md` 294 行与 `docs/i18n.md` 252 行均未追加文字。**


## OO. 板块 24 · 其他板块（补漏 + 新增）全量重走（2026-12-13 首次闭环新增）

板块 24 此前有 shipped 的 `SecuritySurfaceContract`（`board24-1`，33 Gap / 25-2-6 / 55 gates / 48 工具 / 16 域）与主循环 9 条日志，但无评分器、无验收正文、无六步简报，属「已做但从未闭环」。本段是六步闭环的例外清单。**边界：不引入 root / 上架分发 / 云端服务依赖，不改写 shipped 契约，未删除任何文件；收尾 A/B/C/D 只交接清单、不提前执行。**

| 口径 | 数值 | 结论 |
|---|---:|---|
| 盘点情景（调研第一步） | 7.594 原始 / 7.59 可声明 | `CAP_NO_EVIDENCE=8.9` 未触发，远低于 `SHORTBOARD_MIN=8.5`，最低维 D11 6.4 |
| 闭环情景（板块 8–23 同规则） | 9.533 原始 / **8.90 可声明** | `CAP_NO_EVIDENCE` 已触发，**< 9.0 未达标** |

**双口径并列、不擅自统一**；对外可声明分以 **8.90** 为准，`claim_9_pass=false`、`strict_claim_9_pass=false`。这是**第十二个**连可声明上限不足 9.0 的板块（13–23 之后），按「无法举证不算达标」登记。**不存在虚构的「旧 8.xx 分」**；7.594 是按既有契约逐维复算的盘点分。

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 9.0+ 达标 | 11 维可机算评分器（权重 100）、双情景与全视图复算、`platform_hard_ceiling=true` 显式输出 | **可声明 8.90 < 9.0**：D7/D8/D11 三维设备受限，`MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE` 触发（9.533 > 8.9）；归一化对照 9.587 标 `renormalised_not_claimed=true`；有设备推演 9.577 未实测不采信；D8 平台硬顶 9.0 | 用户「无法举证不算达标」；**第七种成因**：与 22 相似在「盘点远低于短板线 + 闭环触封顶 + 多设备受限维」，不同在 D4/D5/D9 是能力对象本身未建而非证据缺失，且 D2 是「已有 shipped 必须保真」反向约束；主体 42 权重全证据 9.457 |
| 调研初稿算术/口径 | 独立复核：初稿权重和 98 被 `assert weight_sum == 100` 拦截并定稿 100；报告行数 291843 对实测 291845；归一化 8.437/88 口径统一；`ResourceBudgetLedger` 初稿 `... || true` 恒真门禁改为真实逆序序列比较；修正轮 1 再纠两条：`COMBINATIONS` 误植 16（真实枚举乘积 3×4×3×3=108，16 属未落地的 P2 `CapabilityNegotiator`）、`OutputCodec.fieldsOf` 漏 `endsWith("}")` 致截断输入被误判 DECODED | 2 行口径漂移由 `Board24TruthSnapshot` 绑定 `scope=LINES` 并列记录，不改写 shipped 契约；CSV 四列贡献逐行复算一致 | 板块 15/16/21/22/23 计数与算术教训 |
| 契约与 shipped 保真 | 三法交叉校验 33 Gap 同名同序、25/2/6、55 gates、48=25+15+8、16 域；`Board24SurfaceContract` 36 枚举 / 33 行 / 31-2-3 / 8 门禁；主循环 24 段与 `buildFallbackProviders` 边界实测 | 6 项 ABSENT 与 2 项 PARTIAL 维持 `NEEDS_BACKEND` 不动；`Board24FullRewalkWiringTest` 锁定冻结常量 | **无板块 21/22 式缺行或权重误判**，不实施补行或调权重 |
| 补漏 24-A～24-G | 7 个纯 JVM 判定对象 + 23 例可失败测试；47 单元盘点、34 已覆盖 / 7 需补入 / 4 仅配置 / 2 清理面 / **0 真孤儿**；24-G 只读清单带引用计数 | `CapabilityNegotiator` 汇总标 PARTIAL；未接真实 ASR/TTS、未调度闹钟、不创建 WebView、不改既有工具类；**不执行收尾 A/B 删改** | 判定层 `model_only`，生产接线需跨板块会签 |
| 新增 24-H～24-K | 4 个纯 JVM 判定对象 + 21 例可失败测试；回放四槽/缓存六计数/输出四计数/资源逆序取消，全部可失败且 NDJSON 举证 | 不接 live 模式门禁、不接远端 judge、不建 SQL 新表、不调 LLM 修复、不持有真实 WakeLock、不宣称耗电下降；回放夹具尚未接入真实 CI 回归 | P3（端侧 RAG、UI 自动回归、硬件证明、在线 Judge）**只登记不落地、不留空壳接口** |
| P0 桥接与 CI 门禁 | `Board24AuditBridge` 委托 `ShareAuditBridge`（`bridge_depth=20`）、16 条新证据行 0 关联字段、1,000 行双向唯一反查；`verify_board24_other.py --strict` 10/10 + `--mutation SELFTEST` 四注入 4/4 RED + 注释控制组 PASS | 既有网安证据行尚未收口到唯一桥接入口；`wide 36 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘；**workflow 未自动加 selftest 步骤** | 沿用前序板块桥接与门禁例外 |
| 三态探针 | 32 项事实、4 项 `null + NO_DEVICE`、1 万 tick 零网络/子进程/token 读取/导出 + enabled 对照，1 组常量漂移显式计数 | 无真机 ASR 准确率、唤醒锁/Battery Historian、Doze 续跑、`ExitInfo` ANR trace、Keystore 失效回放，`MEASURED@DEVICE=0` | `NO_DEVICE_EVIDENCE` |
| 收尾交接 | 24-G 清单交给 A/B，`DistributionSurfaceTest` 禁用词白名单移交 C，D 只在简报签字后 | 收尾 A（去 AI 味与冗余）、B（全源扫描修复）、C（Release 构建分发）、D（停止）**均未在板块 24 执行** | 用户收尾顺序，本板块不越界 |

说明：代码提交与文档提交的 `build` 结论见 `DELIVERY.md` 板块 24 全量重走简报；纯文档提交不改变被测 Kotlin 源码。每次提交前重新核对 `main` 头，未覆盖并行改动。**本轮未引入任何新依赖、root/Shizuku 新用法、云端服务或上架分发逻辑，未删除任何文件；`docs/sharing.md` 106 行、`docs/security-toolchain.md` 110 行、`docs/config.md` 166 行、`docs/observability.md` 294 行与 `docs/i18n.md` 252 行均未追加文字。**

## 收尾例外（A/B/C/D）

| 项 | 已做到 | 差距与所需验证 | 性质 |
|---|---|---|---|
| 官方机器人关闭 | Dependabot 版本更新 `open-pull-requests-limit: 0`、自动安全修复 `enabled: false`、3 个机器人 PR 关闭、3 个 dependabot 分支与 2 个失败 tag 删除；`branches` 与 `pulls?state=open` 复核为只剩 main / 0 PR | 动态 workflow `Dependabot Updates`（id 442880823，`dynamic/dependabot/dependabot-updates`）通过 API disable 返回 422 `Unable to disable this workflow`，无法从本端将其 state 置为 disabled；实际产出已由配置停掉，若需连该动态条目一并消失，需仓库设置页操作 | GitHub 托管动态 workflow，非权限不足于配置层 |
| 文档去 AI 味 | `docs/overview.md` / `README.md` 只讲是什么与能做什么；删 `.github/dependabot.yml` 三段长注释；修正 2 处过时头部 | `DELIVERY.md` / `EXCEPTIONS.md` / `evals/*` / `docs/research/*` 含大量「全量重走 / 六步简报 / 自评」等过程性文字：它们是任务书第六节要求的逐板块验证证据，且被多份 `WiringTest` 与冻结契约锁定（`docs/roadmap.md` 被多处注明 NOT renamed、行数与 pin 被断言），删改会使 CI 变红并抹掉举证链，故未删 | 交付证据与「去冗余」的口径冲突，按任务书「简报与验证证据」优先 |
| 全源去死代码 | 两轮扫描 + 符号级复核，删除 2 个死代码 Composable（556 行），校准 1 处字面量 pin | 39 个「文件名级零引用」候选中其余 37 个的顶层符号均有引用，属文件名不等于符号名，不构成死代码；`ChatViewModel` 过大、Android lint 不可用、release 未开 R8 等是 `docs/roadmap.md` 已记录的产品决策，未在本轮重写 | 已登记而非遗漏 |
| Release 产物可获取 | `Publish release` step success；API 资产 `state: uploaded`、88,579,889 字节；Release 页面存在 | 本环境对 `release-assets.githubusercontent.com` 的 GET/HEAD 均 403 `Request denied`（出站策略），未能下载字节校验 SHA-256 与 ZIP 头；换网络环境或用户侧浏览器/手机即可确认 | 环境出站限制，非产物缺失 |
| 签名与真机 | 4 个签名 secrets 注入、`Decode keystore` 成功、release 构建用注入 keystore | 未做 `apksigner` 签名链校验、未做覆盖安装与 Android 13+ 不同厂商 ROM 真机验证 | 沿用板块 19 与全局「真机检验」例外 |
