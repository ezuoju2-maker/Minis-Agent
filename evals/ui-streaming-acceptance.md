# UI 与流式渲染全量重走验收（板块 14 / board14-2）

本文件是用户 24 板块序列中板块 14 的首次全量重走验收正文。既有 `ui/chat/contract/UiSurfaceContract.kt`（`board14-1`，23 项能力 = 15 PROVIDED / 2 PARTIAL / 6 ABSENT，45 门禁）、三个 shipped guard 与 96 个既有 `@Test` 属「已做但从未按六步闭环」，本轮纳入现状盘点，不改写其版本字符串。

## 1. 结论摘要

**主口径（含全部 11 维严格加权、不归一化，与板块 8–13 同规则）= 8.665，`claim_9_pass=false`**；**辅口径 `capped_score=8.665`、`strict_claim_9_pass=false`**（8.9 证据封顶未触发，约束来自硬顶而非证据纪律）。**全证据情景上限 8.775 < 9.0**，这是前 14 个板块中**第二个**连上限都不足 9.0 的板块（板块 13 为 8.85）。按用户「无法举证不算达标」的硬要求，本板块**不宣称 9.0+ 达标**，登记 `EXCEPTIONS.md` EE 段。

- **D8 = 4.0 永久硬顶**：无 `SavedStateHandle` 接线、`ChatViewModelStore` 是进程死亡即清零的内存 `LinkedHashMap`、用户主动解除天生不恢复。这是架构边界，不是证据缺口。
- **D5 / D6 / D10 设备依赖**：本轮有可复跑 JVM 举证，但最后 0.5 分各需真机轨迹（120Hz 帧时间、TalkBack 播报时序、Macrobenchmark/JankStats 实测）。
- **工程维最低 7.0**（设备折损后），低于 8.5 短板线；全维最低 4.0。
- `platform_hard_ceiling=true`、`no_device_ceiling=true`。补真机只能把主口径从 8.665 抬到 8.775，**不能**让严格视图转正（与板块 13 同类，与板块 8–12 相反）。

归一化对照视图（剔除 3 个设备依赖维与 D8，分母 70）= **9.721**，`renormalised_not_claimed=true`，不作达标依据。

## 2. 十一维评分表（可复算）

权重合计 100，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**。机器可读版本见调研交付 `data_board14_score.csv`，仓库内精简版见 `docs/research/ui-streaming-2026-12-full-recheck.md`。

| 维度 | 权重 | 现状 | 可达成上限 | ceiling_type | 依据 |
|---|---:|---:|---:|---|---|
| D1 稳定 key / contentType | 15 | 10.0 | 10.0 | HARD_FULL | `ChatFlatItems.kt` 12 组 id-keyed pairs |
| D2 LazyListState / snapshotFlow | 12 | 10.0 | 10.0 | HARD_FULL | `derivedStateOf` + `snapshotFlow` + `collectLatest` |
| D3 背压与帧节奏 | 12 | 9.0 | 9.0 | SOFT | 两条 `conflate().sample(120L/80L)`；`UiFramePacingBridge` 1,000 帧 |
| D4 增量 Markdown / 代码围栏 | 10 | 10.0 | 10.0 | HARD_FULL | `stableParsePrefixEnd()` + 全量等价测试 |
| D5 渐显 / thinking / 滚动跟随 | 10 | 7.0 | 7.5 | MIXED | 需真机感知流畅度轨迹 |
| D6 流遥测与 jank | 8 | 7.0 | 7.5 | MIXED | `StreamPerfMonitor` / `JankDiagStats`；需真机帧轨迹 |
| D7 ViewModelStore / 大内容 | 10 | 10.0 | 10.0 | SOFT | NORMAL(8)/CHILD(6) 双池 |
| D8 saved state / 进程死亡恢复 | 8 | 4.0 | 4.0 | **HARD_CEILING** | 无 SavedStateHandle，内存池不跨进程死亡 |
| D9 工具卡 / composer / 搜索 | 8 | 10.0 | 10.0 | HARD_FULL | 15 项 PROVIDED 实物 |
| D10 live region / 无障碍播报 | 4 | 7.0 | 7.5 | SOFT | `UiLiveRegionWiring` 1,000 例；TalkBack 需真机 |
| D11 可观测性与审计桥 | 3 | 7.5 | 7.5 | SOFT | `UiAuditBridge` 1,000 行反查 |
| 合计 | 100 | **8.665** | **8.775** | — | 0–10 制 |

### 三情景与视图

| 视图 | 数值 | 说明 |
|---|---:|---|
| 主口径 `weighted_all_11` | **8.665** | 11 维全有可复跑 JVM 举证件，3 维设备折损各 0.5 |
| 全证据情景 | **8.775** | 补真机轨迹后仍 < 9.0 |
| 仅声明情景 | 6.105 | 只有契约声明与纯 JVM guard |
| 保守折算情景 | 6.4775 | 同口径逐维保守列 |
| 归一化对照视图 | 9.721 | /70 口径，`renormalised_not_claimed=true` |
| 能力达成率 | 0.696 | 16.0 / 23 |
| 辅口径封顶 | 8.665 | 未触发 8.9 上限 |

`claim_9_pass` 沿用板块 12 规则：加权 ≥ 9.0 且工程维最低 ≥ 8.5 且工程维证据齐。本板块三项均不满足（加权 8.665、工程维最低 7.0），两个 claim 均为 false。`UiScorecard.line()` 一行输出全部视图、四条 note 与 `cap_reasons`。

## 3. 与主流同类顶尖实现的逐项对照

| 对照对象 | 顶尖做法 | 本轮位置 |
|---|---|---|
| Compose 官方性能/稳定性实践 | stable 类型、`derivedStateOf` 高频→低频、`rememberSaveable`、LazyColumn `key`、避免重组风暴 | 12 组稳定 key/contentType、`derivedStateOf`+`snapshotFlow` 源码级确认；**无编译器稳定性报告**（`composables.txt` / `classes.txt` 0 命中） |
| Android 帧预算 / JankStats / Choreographer | 16.6ms / 60Hz、120Hz 更严、按帧提交 token、慢帧自适应退避 | `StreamFrameBudget` 16.6/100ms 策略；本轮 `UiFramePacingBridge` 把判定映射到 `ChatScreen.kt:1210/2142` 两条字面量；**字面量未改**，与帧预算仍无数据通路 |
| 官方 saved state 指南 | `SavedStateHandle` / `rememberSaveable` 只存小 ID，复杂对象落数据层，进程死亡后从 data layer 重建 | `UiStateRecoveryGuard` 8 字段白名单 + 12 黑名单 + 8 KiB / 4096 字上限；`UiSavedStatePlan` 给出 key/类型契约；**SavedStateHandle 未安装** |
| Compose 无障碍 live region | `semantics { liveRegion = LiveRegionMode.Polite }`，首帧后生效，Assertive 仅紧急打断，避免与手动播报双读 | `StreamA11yGuard` POLITE/700ms/240 字/首帧守卫/DOUBLE_RISK；`UiLiveRegionWiring` 给出安装位点与 1,000 例；**modifier 未安装** |
| 流式 Markdown 增量解析 | 增量前缀解析、未闭合围栏状态机、与全量解析等价 | `StreamingMarkdownText.stableParsePrefixEnd()` + 等价测试，本仓强项 |
| 竞品与反面案例 | token 批处理、帧对齐提交、避免每 token 全列表重组、无 key 的 LazyColumn、未节流播报、大对象进 Bundle | 前四项对照成立；反面案例逐条判定见调研报告第二章；C 级竞品转述**不进评分基线** |

对照结论：**已具备**的是渲染结构与增量解析底座；**真实缺口**是平台 API 接线（semantics / SavedStateHandle / sample 字面量）与度量（编译器报告、重组计数、Macrobenchmark）；**不可在本端修复**是 D8 进程死亡恢复的架构边界与真机轨迹。没有为凑 9 分把「不适合」项包装成已实现。

## 4. 调研清单逐条结论

| 项 | 本轮落地 | 未做 / 不虚报 |
|---|---|---|
| P0「契约自洽」 | **独立纠错**：调研初稿称「Gap 枚举 22 项 vs GAPS 23 行、3 条断言必然失败」是计数错误；实测枚举 23、GAPS 23、顺序完全一致，`UiSurfaceWiringTest` 三条断言有效。`UiContractCalibration` 并列记录该纠正 | **不修**一个本来就自洽的契约；既有 `board14-1` 版本字符串与 23 行字节不变 |
| P1 帧节奏回写 | `UiFramePacingBridge`：命名两个真实 sample 位点，驱动 shipped `StreamFrameBudget` 跑 1,000 帧（160 次改期 / 130 次退化 / 20 次 flush / 1,918 次 DROP_OLDEST 计数 / 0 越界） | `ChatScreen.kt:1210/2142` 字面量未改，`sample_literals_rewired=false` |
| P1 live-region 接线 | `UiLiveRegionWiring`：1,000 chunk（159 emit / 799 throttle / 9 flush / 33 suppress / 4 次 DOUBLE_RISK 检出 / 77 例超长截断 / 0 越界） | `semantics { liveRegion = ... }` 未安装，`semantics_modifier_installed=false` |
| P1 SavedStateHandle 最小方案 | `UiSavedStatePlan`：8 key 类型契约 + 12 黑名单，1,000 字段语料 0 例 FORBIDDEN 被持久化、25 例超 bundle、19 例超文本 | `SavedStateHandle` / `getStateFlow(` 未安装，`saved_state_handle_installed=false` |
| P2 可度量举证 | `UiRecompositionEvidence`：6 位点声明式清单，1,000 tick，`compiler_report_generated=false`、`recomposition_counter_measured=false` 为头等输出 | 无 Compose 编译器报告、无真实重组/跳过计数器；`StreamPerfMonitor` 只测自研 flatten 代码 |
| P2 契约校准 | `UiContractCalibration`：3 项（声明计数非实测、0-hits 范围收窄到 5 个 render 文件、初稿计数误判纠正） | 声明值 137/233 与实测 136 main .kt / 171 测试文件并列记录，不改契约 |
| 第十次「零关联字段」 | `UiAuditBridge` **委托**板块 13（→12→11→10→6），不造第十个桥；7 条新证据行实测 0 关联字段，幂等 attach 后补 6 个、1,000 行双向唯一反查、去 `chain_seq` mutation 变红 | **既有 UI 证据行尚未收口到唯一桥接入口**；`wide 28 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘 |
| 三态探针与评分 | `UiCapabilityProbe` 24 项、1 万 tick 零网络/零子进程/零 token 读取/零 Compose 提交；`UiScorecard` 11 维可机算 | 无真机帧轨迹、TalkBack 实测、Macrobenchmark、截图 golden |

## 5. 质量确认

| 项 | 结果 |
|---|---|
| `audit-sources.py --strict` | `strict rules failing: none` |
| `check-cli-assets.py` | `ok (23 python module(s), 39 wrapper(s))` |
| `verify_i18n_coverage.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_security_toolchain.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_share_clipdata.py` | `RESULT PASS (report only, 0 drift(s))` |
| 括号词法扫描 | 18 个板块 14 新增 / 既有 Kotlin 文件未闭合括号 0 |
| 本地等价复算 | 4 个语料与 4 个评分视图逐项复算通过（见 `DELIVERY.md` 板块 14 简报第 7 节） |
| 代码提交 `759dd7cbf0c6` 的 `build` | `48970652919` failure：1 处测试断言口径错误（pending>1 应为 BURST），仅 unit-tests |
| 修正轮 1 `d42e70eb940a` 的 `build` | `48971745566` **success**：assemble / 全量 unit-tests（含 57 例新增）/ evals / audit / device-smoke 全绿，guest / protocol / gitleaks 全绿 |
| 文档提交 `f8f9ef03da1f` 的 `build` | `48972979477` **success**（纯文档提交，六个作业全绿） |

本地无 Android 工具链与 kotlinc，未在本地执行 Gradle；编译、全量单测（含 57 例新增）、guest 契约套件、源码门禁、16 KB ELF 校验与 API 33 模拟器冒烟由 Actions 覆盖，不以本地静态检查冒充构建通过。

## 6. 与相邻板块的边界

板块 13（会话持久化）是 `SavedStateHandle` 重建的数据层；15（语言）的 `TtsLocaleResolver` / `LocaleWrap` 在 render path；17（后台服务与通知）、20（诊断与可观测性）、21（配置系统）只写接线关系；2（上下文工程）与渲染的 token 解耦不越界。板块 14 不改上述任何板块代码。

## 7. 未做、不虚报

`semantics` live region 安装、`SavedStateHandle` 接线、两处 sample 字面量改为帧对齐提交、Compose 编译器稳定性报告与 CI 解析、重组/跳过计数器、Macrobenchmark 与截图 golden、真机 120Hz 帧时间 / TalkBack 断句 / adb 杀进程恢复回放、既有 UI 证据行收口到唯一桥接入口——逐条见 `EXCEPTIONS.md` EE 段，均未宣称完成。
