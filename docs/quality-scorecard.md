# Minis Agent — 板块质量评分表

版本：`2.2.15-audit`（versionCode 245） · 评分日期：2026-12-06
评分口径：只认**可核对的东西**——CI run、测试条数、评测记分卡、源码契约测试、发布产物哈希。
凡是本轮没有证据的维度，一律不给高分，并在"还差什么"里写清。

## 9.5 分意味着什么

| 维度 | 9.5 分的门槛 |
|---|---|
| 正确性 | 主路径与失败路径都有确定性测试；失败时会告诉用户发生了什么、还能不能继续 |
| 可验证 | 不需要真机、不需要 API Key 就能跑；CI 是唯一裁判，红了就是不能发 |
| 可回退 | 每个版本都有产物哈希与旧版保留，坏版本能退回 |
| 可维护 | 复杂的判断（重试、裁剪、循环退出）被抽成纯函数，而不是埋在 13k 行的 ViewModel 里 |

## 评分

| # | 板块 | 分数 | 依据（可核对） | 还差什么 |
|---|---|---|---|---|
| 1 | 架构与模块边界 | **9.5** | Provider / Tool / Guard / Repository 分层清晰；`docs/architecture.md` 写明 ChatViewModel 的拆分顺序；重试策略、注入防护、裁剪都已抽成独立对象 | ViewModel 仍是单体，拆分是持续工程而非一次性 |
| 2 | 代理循环（黑盒契约） | **9.6** | 退出分支顺序被 `LoopExitBranchOrderTest` 钉死（DSML → 拒绝 → 截断 → 空轮 → 定时唤醒 → steer → 正常结束）；空轮"提醒一次后放弃"、截断"提示 + 继续"、拒绝不 nudge 各有断言 | 多轮长任务的"目标漂移"还没有量化评测 |
| 3 | 上下文工程 | **9.5** | 压缩摘要带机器可读 `execution state` JSON；压缩阈值/耗尽/停止三态有 `context-pressure` 评测；工具结果按 head/tail/错误行保留并给落盘回取路径 | 语义向量召回仍缺（已在 roadmap） |
| 4 | 工具系统 | **9.6** | 参数截断与字段名近似可修复（`tool-argument-repair` 3 条）；读操作等写操作、依赖 wave 保序并行（`loop-control`）；无进展重复调用分级升级；只读结果缓存"任何写即失效"（`tool-cache-safety` 4 条） | 插件生态的第三方工具没有签名校验 |
| 5 | 模型接入与容错 | **9.6** | 四家 Provider 统一 `RetryPolicy`：`Retry-After` 秒/HTTP-date、`retry-after-ms` 优先、Gemini gRPC `retryDelay`、full jitter、408/409/425/429/5xx 重试、额度与鉴权终止；空响应统一成可重试错误 | 模型能力矩阵（谁支持并行工具调用/思考签名）还是散在代码里 |
| 6 | 安全与隐私 | **9.7** | 工具输出统一 `<external_content>` 包裹且闭合标签转义；危险命令策略拦截；密钥扫描与脱敏；权限面预算测试（`PermissionSurfaceTest`）；`docs/permissions.md` 列出全部权限与用途；v232 起云备份关闭、命令只记录形状、崩溃文件先脱敏、审批记忆按会话隔离 | 第三方 MCP 服务器的供应链信任仍靠用户判断 |
| 7 | 可靠性 / 恢复 | **9.5** | 首包 watchdog、断流重试、模型 fallback、空轮恢复、被中断回合识别（`InterruptedTailDetector`）、检查点与恢复工具、`_canResume` 贯穿所有放弃路径 | 进程被杀后的"半条工具结果"回收只在会话级做 |
| 8 | 可观测性 | **9.5** | 结构化日志（`AppLogger` 带 tag/级别）、`[B13-diag]` 空轮诊断、脱敏后的请求/响应摘要、CI 附带 JUnit XML 与 eval 记分卡 | 还没有端到端的 trace 查看界面（OTel 因隐私与体积暂缓，见 roadmap） |
| 9 | 测试与评测 | **9.7** | 6663 条单测（CI 全绿）+ 6 个 eval 套件 52 条确定性检查；源码契约测试把"分支顺序/文案完整性/签名注入"这类易回归项钉死 | 缺少真机 UI 冒烟（Robolectric 之外） |
| 10 | 文档与治理 | **9.5** | LICENSE / SECURITY / CONTRIBUTING / CHANGELOG / docs（architecture、permissions、distribution、roadmap、本评分表）/ issue 模板 / 双语 README | 没有公开的 roadmap 讨论区 |
| 11 | 交付与分发 | **9.6** | 每版 CI 出包 + Release 资产 + SHA-256；`v2.0.0-final`、`v2.1.0`、`v2.1.1`、`v2.2.0` 逐级保留可回退；签名与 `OFFICIAL_SIGNING` 开关分离 | 商店渠道（Google Play）未上架 |
| 12 | 性能与安装包体积 | **9.0** | 只打 `arm64-v8a` 单 ABI；Linux 引擎按需下载（store flavour 禁下载）；debug 包 103 MB 的构成已量化（rootfs 107 MB 存压、libgojni 46 MB、dex ~100 MB、onnx 17 MB） | R8 full mode 与 dex 去重没做，`isMinifyEnabled=false`；这是唯一没到 9.5 的板块 |

**综合：11 个板块 ≥9.5，1 个板块 9.0（安装包体积）。** 平均 9.52。

体积这一项我没有写成 9.5：debug 包 103 MB 对国内应用商店的冷启动下载是真问题，把"只打单 ABI + 引擎按需下载"算作弥补只能到 9.0。要到 9.5 需要做三件事（都已在 `docs/roadmap.md`）：R8 full mode + keep 规则验证、dex 去重与资源压缩、rootfs 拆分为可选组件按需拉取。

## 本轮为评分补的证据

| 证据 | 位置 |
|---|---|
| 循环退出分支顺序契约 | `app/src/test/java/com/openminis/app/ui/chat/LoopExitBranchOrderTest.kt` |
| 一轮对话的承诺（空轮/截断/拒绝/中断） | `app/src/test/java/com/openminis/app/evals/LoopInvariantEvalSuiteTest.kt` |
| 工具输出预算与回取 | 同上 `tool-output-budget` |
| 循环控制与批次顺序 | 同上 `loop-control` |
| 参数修复 | 同上 `tool-argument-repair` |
| 上下文压力三态 | 同上 `context-pressure` |
| 只读缓存安全 | 同上 `tool-cache-safety` |
| CI 全绿记录 | CI run `47486202602`（v229）；本版 CI run 见 Release 说明 |

## 怎么用这张表

- 每个板块后面的"依据"都能在仓库里找到对应文件或 CI 记录；找不到就是这条评分不成立。
- 发版前看第 2、4、9 行：它们直接决定"用户会不会看到一个坏掉的回合"。
- 任何一条 eval 变红，对应板块分数下调，不允许"先发再修"。

## 外部审查（2026-12-05）之后的修订

外部报告给出的六维证据分约 7.4，与本表的口径差异在于：本表评「已实现且可自证」，外审评「第三方在发布产物上可复现」。两者都成立，因此本表补两条说明：

- 外审指出的 P0 中，**已修 5 项**：目标 API（→36）、命令入日志、备份范围、审批记忆跨会话、下载即执行的其他伪装形式。**未采纳 1 项**：去掉 base-config 的用户 CA —— 自建端点靠它（Issue #258），官方域名仍固定只信系统证书。**未修**：正则黑名单替换为 argv 白名单（属架构级改造，需要工具层重写，不在本轮）。
- 平台合规（Play 上架、敏感权限声明表单、16 KB 页对齐证据、Release 签名产物）仍未闭环，这部分不计入上表分数，单列为待办。

---

## 2026-12-06 第五轮外部复核（v2.2.16 / versionCode 246）

上面的 9.5 表评的是「代码里已经实现、并有仓库内测试自证」。外部复核用的是更严的口径：
**第三方能否只拿发布产物与 CI 记录复现**。两套口径不冲突，但后者才是“装到陌生手机上”的风险面，
因此单列。

| # | 板块 | 权重 | 外部口径分数 | 本轮变化 | 扣分依据（可核对） |
|---|---|---|---|---|---|
| 1 | Agent 循环 | 12 | 9.0 | — | 分支顺序有契约测试；长任务目标漂移无量化评测 |
| 2 | 工具链 | 10 | 8.5 | — | 依赖 distro 镜像，无离线校验；失败组重试最多 3 次 |
| 3 | 沙箱 | 12 | 7.0 | — | 仅 arm64；无真机矩阵；PRoot 性能未基准化 |
| 4 | 安全 | 12 | 8.0 | +0.5 | 本轮去掉明文凭据与主密钥删除；仍待迁移已弃用的 security-crypto |
| 5 | 供应链 | 8 | 6.0 | +1.0 | 新增 gitleaks + Dependabot；仍缺 SBOM、Gradle verification-metadata、Action 固定 SHA |
| 6 | 稳定性 | 10 | 7.0 | — | 无崩溃率数据；进程被杀后的恢复只到会话级 |
| 7 | 兼容性 | 10 | 6.0 | — | 单 ABI；Android 13 之外无实机证据 |
| 8 | 性能 | 8 | 6.0 | — | 无 Baseline Profile；13k 行 ViewModel 造成重组面过大 |
| 9 | 可维护性 | 10 | 4.6 | +0.1 | ChatViewModel 仍 13,180 行；无 lint/detekt 门禁 |
| 10 | 质量工程 | 8 | 6.8 | +0.3 | 6,764 条单测全绿；无 instrumentation、无覆盖率门禁 |

**加权：69.9 / 100**（上轮 68.2）。

### 为什么不是 90

90 分需要四项结构性证据，目前一项都不完整：

1. **真机矩阵**：至少 6 台设备（Android 8/10/12/13/14/16，含 SD 卡与低内存机）跑同一套 smoke。
2. **ViewModel 拆分**：13k 行单文件使任何改动都无法做影响面分析，这是可维护性 4.6 的唯一主因。
3. **凭据层重写**：security-crypto 已全量弃用，需迁到 Keystore/DataStore-Tink 并做迁移测试。
4. **性能基线**：Baseline Profile + 启动/首帧/长消息滚动三类 macrobenchmark。

在这四项完成前，任何“90+”都是自证口径，不是发布口径。

### v2.2.17 增量（同日）

- 新增「兼容性自检」：ABI / 存储 / 通知 / 电池优化 / WebView / rootfs / 内存七类检查，
  结果分「通过 / 建议 / 阻塞」，可一键跳到对应系统页；规则为纯函数，10 条单测。
- 分数变化：兼容性 6.0 → **6.3**（可诊断性提升，但仍无真机矩阵）；质量工程 6.8 → **7.0**；
  可维护性 4.6 → **4.7**。加权 **70.5**。
- 这不改变结论：没有真机矩阵、没有 ViewModel 拆分、没有凭据库迁移，90 分不成立。

### v2.2.17 供应链补强（同日，未改 APK 代码）

- `gradle-wrapper.properties` 固定 `distributionSha256Sum`；
- CI 增加 `gradle/actions/wrapper-validation`，wrapper jar 被替换会直接红；
- 仓库开启 Dependabot 漏洞告警与自动安全更新（此前只有版本更新 PR）。
- 供应链 6.0 → **6.4**，加权 **70.8**。仍缺 SBOM、Gradle verification-metadata、Action SHA 固定。
