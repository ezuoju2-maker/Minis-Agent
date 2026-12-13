# 诊断与可观测性全量重走验收（板块 20 / board20-2）

本文件是用户 24 板块序列中板块 20 的首次全量重走验收正文。既有 `diagnostics/contract/` 四对象与 `DiagnosticsSurfaceContract`（`board20-1`，29 项能力 = 21 PROVIDED / 2 PARTIAL / 6 ABSENT，51 条派生门禁）、`docs/observability.md` 与 77 例 Guard/Wiring 测试属「已做但从未按六步闭环」，本轮纳入现状盘点，不改写其版本字符串、不虚构「旧 8.xx 分」。

**本板块边界**：19 只产出判定与审计行，落盘/聚合/看板归 20；19 的 D9「发布与清理 SLO 分母」需要 20 提供事件落盘后才可能建立。本轮全程**不引入 receiver / uploader / exporter / 云端 APM / 新依赖**，不新增 Compose 页面、不定义配置键、不打离线诊断包、不改 shipped 契约与 `ChatViewModel` 板块 19/21 段。

## 1. 结论摘要

**两个口径并列、不擅自统一**：

| 口径 | 原始分 | 可声明分 | `CAP_NO_EVIDENCE` | 达标 |
|---|---:|---:|---|---|
| 盘点情景（调研第一步，只有契约与 shipped 对象） | 8.580 | **8.58** | 未触发（8.580 < 8.9） | 否 |
| **闭环情景（板块 8–19 同规则，11 维全有可复跑举证件）** | **9.702** | **8.90** | **已触发**（9.702 > 8.9） | **否** |

按用户「无法举证不算达标」与板块 17/18/19 的封顶纪律，**对外可声明分以 8.90 为准，`claim_9_pass=false`、`strict_claim_9_pass=false`**；这是**第八个**连可声明上限不足 9.0 的板块（13、14、15、16、17、18、19 之后），登记 `EXCEPTIONS.md` KK 段。9.702 只是内部诊断原始分，不与 `CLAIM_THRESHOLD=9.0` 比较后宣称达标；归一化对照视图 9.811（剔除 D9 后 94 权重）标 `renormalised_not_claimed=true`，有设备基线推演 9.622 未实测、不采信。

- **与板块 19 的成因差异**：19 盘点 8.356 低于封顶线，缺口在清理面与文档漂移；20 盘点 **8.580 只比 `SHORTBOARD_MIN=8.5` 高 0.08**，短板在 D11 文档真值（5.6）与 D9 分母（3.2），闭环原始分 9.702 略高于 19 的 9.692、超封顶 0.802，主体反而更接近满分。20 是唯一「盘点情景就贴着 8.5 短板线、闭环情景才触发封顶」的板块，双视图成因从「封顶触发与否」变成「短板线是否守住」。
- **硬顶分布**：D2（平台诊断接口不可达，10 权重，9.5 / 9.5）为 `HARD_PLATFORM` 永久 −0.5；D8（跨进程 trace 反查，8 权重，7.6 / 8.4）为 `HARD_NO_MODEL`；D9（SLO 分母，6 权重，3.2 / 8.0）为 `HARD_NO_METRIC`；D11（8 权重，5.6 / 10.0）与其余七维为 `EVIDENCE_FILLABLE`。全维最低 8.0（D9 全证据视图）、现状最低 3.2。
- **主体近乎满分**：D2/D3/D5/D6/D7/D10 共 **60 权重**在盘点情景加权 9.500、全证据 9.917。
- `platform_hard_ceiling=true`、`no_device_ceiling=true`，`MEASURED@DEVICE` 为 0；`TRACE_CROSS_PROCESS_ABSENT`、`SLO_NO_DENOMINATOR`、`DOC_ARTIFACTS_MISSING` 进入 `cap_reasons`。

## 2. 十一维评分表（可复算）

权重合计 100，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**。机器可读版本见调研交付 `data_board20_score.csv`（13 列固定表头，与板块 19 同构；DIM 行贡献值 = 权重 × 维分 / 100），仓库内精简版见 `docs/research/diagnostics-observability-2026-12-full-recheck.md`。

| 维度 | 权重 | 现状（盘点） | 全证据上限（无设备） | 保守折算 | 有设备推演 | ceiling_type |
|---|---:|---:|---:|---:|---:|---|
| D1 全仓诊断面盘点与逐文件命中 | 10 | 9.6 | 10.0 | 5.0 | 10.0 | EVIDENCE_FILLABLE |
| D2 平台诊断权限与接口硬边界 | 10 | 9.5 | 9.5 | 9.5 | 9.5 | **HARD_PLATFORM** |
| D3 契约自洽（枚举/GAPS/门禁/版本串） | 10 | 9.8 | 10.0 | 9.8 | 10.0 | EVIDENCE_FILLABLE |
| D4 POLICY_VERSION 与审计常量一致性 | 8 | 8.4 | 10.0 | 5.0 | 10.0 | EVIDENCE_FILLABLE |
| D5 脱敏共享规则与 mutation | 12 | 9.4 | 10.0 | 5.0 | 10.0 | EVIDENCE_FILLABLE |
| D6 纯 JVM 判定层与可失败测试 | 8 | 9.4 | 10.0 | 9.4 | 10.0 | EVIDENCE_FILLABLE |
| D7 保留边界三重界（TTL/条数/体积） | 10 | 9.5 | 10.0 | 9.5 | 10.0 | EVIDENCE_FILLABLE |
| D8 trace/span 关联与跨进程反查 | 8 | 7.6 | 8.4 | 5.0 | 8.4 | **HARD_NO_MODEL** |
| D9 SLO/SLI 与分母（事件落盘聚合） | 6 | 3.2 | 8.0 | 4.0 | 8.0 | **HARD_NO_METRIC** |
| D10 NDJSON 证据纪律与默认关闭态 | 10 | 9.4 | 10.0 | 9.4 | 10.0 | EVIDENCE_FILLABLE |
| D11 文档/evals/CHANGELOG 真值一致 | 8 | 5.6 | 10.0 | 4.0 | 9.0 | EVIDENCE_FILLABLE |
| 合计 | 100 | **8.580** | **9.702** | **7.032** | **9.622** | — |

### 视图与 claim 判定

| 视图 | 数值 | 说明 |
|---|---:|---|
| 盘点原始分 | 8.580 | 调研第一步结论，cap 未触发，可声明 8.58 |
| **闭环主口径 `weighted_all_11`** | **9.702** | 11 维全有可复跑举证件，非可声明分 |
| **证据纪律封顶后可声明分** | **8.90** | **< 9.0，未达标**；`MEASURED@DEVICE=0` |
| 主体分（D2/D3/D5/D6/D7/D10，60 权重） | 9.500 现状 / 9.917 全证据 | 板块 13–20 里近满分的主体 |
| 归一化对照视图 | 9.811 | /94 口径（只剔除 D9），`renormalised_not_claimed=true` |
| 能力达成率 | 0.759 | 22.0 / 29 |
| 仅声明加权 | 8.580 | 只有契约与 shipped 对象 |
| 保守折算 | 7.032 | 压力参照，不作对外分 |
| 有设备基线推演 | 9.622 | **未实测、不采信** |

`claim_9_pass` 沿用板块 12–19 规则，并显式加一条：**cap 触发后以可声明分裁决**——本板块原始分 9.702 远超 9.0，但可声明 8.90，故两个 claim 均为 false；即使 `deviceBaseline=true`，证据纪律封顶 8.9 与 `SHORTBOARD:8.0` 仍让严格视图保持 false。`DiagnosticsScorecard.line()` 一行输出全部视图、四条 note 与 `cap_reasons`。

## 3. 与主流同类顶尖实现的逐项对照

| 对照对象 | 顶尖做法 | 本轮位置 |
|---|---|---|
| W3C Trace Context | `traceparent` / `tracestate` 跨进程传播、span 关联 | 进程内 `RunTrace` 真 traceId；`TraceReverseIndex` 给出受界反查模型；**跨进程传播 ABSENT**，无落盘反查索引，legacy 合成父仍在 |
| OpenTelemetry 三支柱 | logs / metrics / traces 与 OTLP 语义约定 | logs/traces 实装、metrics 只有信号无聚合；`MetricRegistryLite` 只建模定容直方图，`exporter_present=false`、`otlp_receiver_present=false` |
| SLO / SLI / error budget | 事件分母、窗口聚合、good/valid 双率、燃烧率 | `SloDenominatorModel` 配对去重 + 3 窗口 + 预算 100% 消耗可复算；**无真实窗口数据**，`window_measured=false` |
| Android 平台诊断边界 | `ApplicationExitInfo`（API 30+）、`DropBoxManager`、bugreport、`StrictMode` | 第三方 App 读不到他人 logcat，`READ_LOGS` 仅 1 处 KDoc、DropBox/HealthStats/Chopper 全 0；**平台不给数据**，D2 永久 −0.5 |
| 崩溃脱敏工程 | PII/token/keystore/URL 语料 + mutation score + 四入口统一 | `ExitInfoCollector` 已用 `redactUnbounded` 走同一 11 规则；`RedactionMutationCorpus` 33 语料 / 11 规则 / 完整 mutation score；**四表独立、native-crash 由 C++ 直写绕过 Kotlin redactor**仍属实 |
| 本地可观测性 vs 云端 APM | Crashlytics / Sentry / Datadog RUM / OTel Collector | 本仓选择本地、不上传；`no_uploader=true`，无新依赖。不上云端是产品决策，不是能力缺失 |
| 字段完整率门禁 | 逐事件字段校验、缺失直方图、敏感字段拒收 | `EvidenceFieldGate` 4 事件类型 / 29 必需字段 / 1,000 次 fuzz 零漏判；**既有证据行尚未收口到唯一门禁入口** |
| 保留与轮转 | TTL/条数/体积三重界、轮转后 `prev_hash/chain_seq` 续接 | `LogRetentionGuard` 17 边界 + 复合最坏 4.06 MiB；`AuditRotationLinker` 建模 2 MiB 轮转续链与断链变红；**真机 64 MiB/15 天裁剪未验** |
| 反面案例 | 脱敏漏 token/URL、把 `traceparent` 当安全边界、无分母却报 SLO、归一化剔维抬分、日志无限增长、`READ_LOGS` 升级失效、ExitInfo 旧设备无原因、redaction 过宽误删正常命令、观测 SDK 偷偷上传 | 逐条对账见调研报告第十章；归一化视图标 `renormalised_not_claimed=true`，D4「精准判断而非一刀切」与板块 4 呼应 |

C 级竞品转述与厂商自报数字**不进评分基线**。

## 4. 调研清单逐条结论

| 项 | 本轮落地 | 未做 / 不虚报 |
|---|---|---|
| 契约与现状复核 | 29/29 同名同序、21/2/6、51 条门禁（50 继承 + 1 派生）、`board20-1` 四处一致；`ExitInfoCollector` 的 `redactUnbounded` 共享 11 规则属实；板 20 段在板块 19 十行之后、板块 21 之前 | 3 处审计常量漂移（`OBSERVABILITY_OBJECT_COUNT=11` 对 18、`OBSERVABILITY_TEST_COUNT=12` 对 25 个测试文件、`LOG_TEST_COUNT=3` 实为文件数/15 例）按惯例**并列记录、不改写 shipped 契约** |
| P0-1 `EvidenceFieldGate` | 4 事件类型、29 必需字段、7 敏感键、1,000 次删字段 fuzz 零漏判、`field_completeness=1.0` | 类不读文件系统、不接 CI；既有证据行尚未全部通过真实生产路径的门禁 |
| P0-2 `RedactionMutationCorpus` | 33 语料 / 11 规则 / 4 入口模型 / 46 断言 / 0 泄漏 / mutation kills 11、score 1.0；敏感样本由片段拼接，源码不留 credential 形状字面 | `model_only=true`、`production_redactor_modified=false`；四表独立与 native-crash 绕过未修，归 P1-3/P2-2 |
| P0-3 `TraceReverseIndex` + `AuditRotationLinker` | 4,096 受界索引、1,000 行反查全命中、溢出精确记 `drop_count`、删行出 `seq-gap`；2 MiB 轮转 4 段连续、断链 mutation 变红 | 均为纯 JVM 模型，不改 `AuditChain` / 落盘 writer；跨进程 W3C 传播归 P2-3 |
| P0-4 `DiagnosticsDocsTruth` + 三份文档 | 3 必需产物、双基线行数（HEAD 181 / 本地 229）、`shipped_contract_rewritten=false`；本轮产出 `docs/research/diagnostics-observability-2026-12-full-recheck.md`、`evals/observability-acceptance.md`、`CHANGELOG.md` board20 条目 | `shipped()` 保持调研第一步快照（3 项缺失），文档补齐后由 `readyModel()` 表达可达成态，**不擅自改写 shipped 判定**（与板块 17/18 常量漂移惯例一致），故评分器 `cap_reasons` 仍含 `DOC_ARTIFACTS_MISSING` |
| P1-1 `MetricRegistryLite` | 64 标签上限 / 64 bucket 直方图 / p50-p95-p99 / 10,000 标签溢出精确 drop | `exporter_present=false`、`otlp_receiver_present=false`，不接 OTLP 接收端 |
| P1-2 `SloDenominatorModel` | 配对去重、孤儿 finished 不计分母、3 窗口、good/valid 双率、SLO 0.99 时 10,000 事件 100 bad → 预算消耗 100%，向板 19 暴露 `board19_event_emitted` | `window_measured=false`、`model_only=true`，真实长任务事件窗口需真机 |
| 第十六次「零关联字段」 | `DiagnosticsAuditBridge` **委托**板块 19→18→17→16→15→14→13→12→11→10→6，不造平行桥；9 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红 | 既有 diagnostics 证据行尚未收口到唯一桥接入口；`wide 29 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘 |
| 三态探针与评分 | `DiagnosticsCapabilityProbe` 25 项、5 项 `null + NO_DEVICE`、1 万 tick 零网络/子进程/token 读取/导出 + enabled 对照；`DiagnosticsScorecard` 11 维可机算、双视图与 `cap_reasons` 一行输出 | 无真机指纹、无 MEASURED 字段、未在本地实跑 Gradle |
| 调研建议未采纳项 | 如实登记：P1-3 统一 writer 门禁、P1-4 四表串联、P1-5 legacy 合成父、P2 真机/平台侧、P3-1 常量双基线化、P3-2 门禁状态映射、P3-3 看板 UI、P3-4 摘要引用 | 均**未实现**，不写通过；其中看板 UI 归板块 14/23、离线包归 23、配置键归 21、Release 诊断开关归收尾 C |

**共同边界**：决策层为纯 JVM 举证，**不新增 receiver/uploader/exporter/云端 APM/新依赖**，不改 `app/build.gradle.kts`、`AndroidManifest.xml`、`DiagnosticsSurfaceContract`、任何 shipped 常量、CHANGELOG 历史叙述与板块 19/21 接线；所有 NDJSON 均 `security_boundary:false`，不落路径原文、credential、样本、hash 或用户内容。

## 5. 质量确认

| 项 | 结果 |
|---|---|
| `audit-sources.py --strict` | `strict rules failing: none` |
| `check-cli-assets.py` | `ok (23 python module(s), 39 wrapper(s))` |
| `verify_i18n_coverage.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_security_toolchain.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_share_clipdata.py` | `RESULT PASS (report only, 0 drift(s))` |
| 括号词法扫描 | 21 个板块 20 新增 / 既有 Kotlin 文件未闭合括号 0；全部 main kt 禁用标识符 0 命中 |
| 本地等价复算 | CSV 13 列固定表头、11 维贡献逐行复算一致（9.702/8.580/7.032/9.622）；评分双视图、主体 9.917、归一化 9.811、达成率 22/29；1,000 次字段 fuzz、33 语料 mutation、1,000 行 trace 反查、800 行轮转链、10,000 标签溢出、20,000 事件分母与 1 万 tick 零副作用见 `DELIVERY.md` 板块 20 简报第 7 节 |
| 代码提交 `build` | `49053913580` 全绿（代码提交 `2f3a398b80f4` 的 `49051635144` 测试编译红、修正轮 1 `1c32ce2439f8` 的 `49052470665` 编译红、修正轮 2 `64b95eff2002` 的 `49052967238` 两条断言红，均由修正轮 3 `39e888416c27` 收口） |
| 文档提交 `build` | `49055070403` 全绿（文档提交 `b0b65a52bd7e`） |

本地无 Android 工具链与 kotlinc，未在本地执行 Gradle；编译、全量单测（含 51 例新增）、guest 契约套件、源码门禁、16 KB ELF 校验与 API 33 模拟器冒烟由 Actions 覆盖，不以本地静态检查冒充构建通过。

## 6. 与相邻板块的边界

板块 19：19 只产出判定与审计行，落盘/聚合/看板归 20；本轮桥接委托 19 现有链，不碰禁用词表、`board18-1` 白名单与 backup/distribution 契约文件；`SloDenominatorModel` 的 `board19_event_emitted` 是给 19 发布 SLO 分母的供数口。板块 21：20 只声明「配置变更会产出有界审计行」，不读写配置源、不定义配置键，两边通过 `trace_id + turn` 对齐。板块 23：`LogManagementScreen` 的列出/打开/清空归 20、分享/导出归 23；离线诊断包判给 23，20 只提供 `BundleManifestInput` 式纯 JVM 入参，不打 zip。板块 24：不替 24 决定补哪些板块，两个「有名无实」项只作建议。收尾 A：只交事实清单与缺文档清单，措辞由 A 统一，本轮不改 `docs/observability.md` 既有句子与 KDoc。收尾 C：诊断产物是否进 Release、是否启用 `redactUnbounded` 路径由 C 决定，20 只保证落盘内容已脱敏有界。板块 14/17：`JankDiag`/`HangDetector`/`ServiceObservabilityTest`/`UiObservabilityTest` 是既有资产，20 只读汇总、不改探针。主循环板块 19 十行 → 板块 20 shipped 七行 → 十行新证据 → 板块 21 契约行，接线测试锚点已按真实位置锁定。

## 7. 未做、不虚报

真机 ExitInfo 实采、64 MiB/15 天裁剪、FileProvider OEM fallback、Doze/LMK 事件存活、native-crash C++ 脱敏回放、跨进程 W3C 传播、统一 writer 门禁、四表串联、legacy 合成父修正、审计常量双基线化、门禁状态映射、看板 UI、Release 诊断开关、既有 diagnostics 证据行收口、CI 常驻字段门禁——逐条见 `EXCEPTIONS.md` KK 段，均未宣称完成。
