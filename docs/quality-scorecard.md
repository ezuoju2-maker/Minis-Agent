# Minis Agent — 板块质量评分表

版本：`2.2.9-sandbox-truth`（versionCode 239） · 评分日期：2026-12-05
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
