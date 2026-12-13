# 诊断与可观测性全量重走调研（板块 20，2026-12-13）

板块 20 六步闭环第一步「深度调研」的仓库内精简版。完整十一章报告与 A/B/C 分级引用清单见交付物 `诊断与可观测性全量重走深度调研.md`，机器可读评分见 `data_board20_score.csv`。结论只用于本板块，不沿用板块 1–19 的评分数值。

## 一、范围与结构判断

范围界定：W3C Trace Context、OpenTelemetry 三支柱、SLO/SLI/error budget、Android 平台诊断接口边界、崩溃脱敏工程、本地可观测性 vs 云端 APM、字段完整率门禁、保留与轮转、反面案例与失败模式。结构判断为「**不做大拆，把已有观测面的可举证性补齐**」：`board20-1` 29 项契约、四对象、`docs/observability.md` 与 77 例 Guard/Wiring 测试已构成主体，本轮不新增 receiver/uploader/exporter/云端 APM/新依赖。

**所有权已写死**：NDJSON 落盘与聚合、trace/span 关联、SLO 分母、redaction 规则的举证归 20；板块 19 只产出判定与审计行，19 的发布 SLO 分母需 20 提供事件落盘；配置源与配置键归 21；离线诊断包与分享导出归 23；看板 UI 归 14/23 复用组件；补漏与新增板块归 24；去 AI 味与措辞统一归收尾 A；诊断产物是否进 Release 归收尾 C。19 清残留须以 `board18-1` 与 `RULE_FILES=2` 为白名单，本板块不碰。

## 二、盘点逐文件命中清单

关键词大小写不敏感，覆盖 crash/logging/observability/diagnostics/cpp、Manifest、scripts、CI、docs/evals/CHANGELOG、assets 抽样；排除 build/.gradle/.git，白名单为既有契约与历史叙述。

**结论：`READ_LOGS` 仅 1 处 KDoc，DropBoxManager / HealthStats / Chopper / BATTERY_STATS / Crashlytics 全 0 命中；确属残留且无引用需删为 0 项。** 缺口是反方向：无 board20 研究文档、无 observability acceptance、CHANGELOG 无 board20 条目；native-crash 日志由 C++ 直写绕过 Kotlin redactor（单列登记，不假装覆盖）。四类命中分类结果：保留（在用能力）、仅记录（历史快照常量）、需补（缺文档/分母/门禁）、契约自身证据描述（不能删）。可复算方法与逐类命中数见完整报告第三章。

## 三、契约复核与漂移

结构全部属实（可复算）：`diagnostics/contract/` 4 个纯 JVM 对象，`POLICY_VERSION` 四处均 `board20-1`；按 `GapFact(` 切段复算得 `Gap` 枚举 29 项与 `GAPS` 29 行同名同序、21 PROVIDED / 2 PARTIAL / 6 ABSENT、`requiredGates()` 51 条（50 继承 + 1 派生 `shared_crash_redaction_rules`）且无重复。**ExitInfo 共享脱敏是真**：`ExitInfoCollector` 写盘为 `out.writeText(CrashLogRedactor.redactUnbounded(body))`，`CrashFileReporter` 仍走 `redact(stack)`；板 20 段在 `ChatViewModel:5201–5220`，1 注释 + 6 调用，注释写「seven lines」属小偏差，板 19/21 段未动。

**3 处审计常量漂移并列记录、不改写 shipped 契约**（板块 17/18/19 惯例）：`OBSERVABILITY_OBJECT_COUNT=11` 对实测 18、`OBSERVABILITY_TEST_COUNT=12` 对本地 25 个测试文件、`LOG_TEST_COUNT=3` 实为文件数（15 例）；`docs/observability.md` 行数双基线（HEAD 181 / 本地 229）显式建模。`requiredGates()` 的 51 是派生条件量，既有 WiringTest 第 150 行写死 51，本轮只登记「能力变好反而 CI 红」的同类问题、不改 shipped 测试。

## 四、官方与行业对标

- **W3C Trace Context**（A）：格式合规、语义合规，跨进程传播缺位；进程内 `RunTrace` 真 traceId，legacy 合成父与 `turn=0` 仍在。
- **OpenTelemetry 三支柱**（A/B）：logs/traces 实装，metrics 只有信号没有聚合；P1-1 用定容直方图建模，不接 OTLP 接收端。
- **SLO / SLI / error budget**（A/B）：分母不存在即无 SLO；P1-2 配对去重 + 3 窗口 + 预算消耗模型，但 `window_measured=false`。
- **Android 平台边界**（A/A-）：`ApplicationExitInfo` 仅 API 30+、第三方 App 读不到他人 logcat、DropBox/bugreport/HealthStats 不可达；D2 永久 −0.5，非本端可修。
- **脱敏工程**（A/B）：共享 11 规则是真进展，四 redactor 表独立是真残留；P0-2 用 33 语料 + mutation score 把「规则被杀」变成可举证事实，样本由片段拼接、源码不留 credential 形状字面。
- **本地可观测性 vs 云端 APM**（A-/C）：本仓选择不上传，`no_uploader=true`、无新依赖，选择正确而非能力缺失。
- **反面案例**（C）：脱敏漏 token/URL、把 `traceparent` 当安全边界、无分母却报 SLO、归一化剔维抬分、日志无限增长、`READ_LOGS` 升级失效、redaction 过宽误删正常命令（与板块 4 精准化判断呼应）、trace 反查缺 `chain_seq` 导致 0 关联字段（板块 5–19 连续十五次同类断点）——逐条对账见完整报告第十章。

## 五、评分与双口径

沿用板块 8–19 约定：11 维权重 100，加权分 = `Σ(权重 × 维分)/100`，**不归一化**；辅口径 `CAP_NO_EVIDENCE=8.9`；常量复用板块 5 `RuntimeScorecard`。权重按本板块真实重心重排（脱敏 12 为最高，因板 20 的唯一行为变更在脱敏；SLO 6 与板 19 D9 对齐），维数、加权方式与封顶规则同构。

| 维度 | 权重 | 现状 | 全证据上限（无设备） | ceiling_type |
|---|---:|---:|---:|---|
| D1 全仓诊断面盘点 | 10 | 9.6 | 10.0 | EVIDENCE_FILLABLE |
| D2 平台诊断硬边界 | 10 | 9.5 | 9.5 | **HARD_PLATFORM** |
| D3 契约自洽 | 10 | 9.8 | 10.0 | EVIDENCE_FILLABLE |
| D4 版本串与审计常量 | 8 | 8.4 | 10.0 | EVIDENCE_FILLABLE |
| D5 脱敏共享与 mutation | 12 | 9.4 | 10.0 | EVIDENCE_FILLABLE |
| D6 纯 JVM 判定与测试 | 8 | 9.4 | 10.0 | EVIDENCE_FILLABLE |
| D7 保留三重界 | 10 | 9.5 | 10.0 | EVIDENCE_FILLABLE |
| D8 trace/span 反查 | 8 | 7.6 | 8.4 | **HARD_NO_MODEL** |
| D9 SLO 分母 | 6 | 3.2 | 8.0 | **HARD_NO_METRIC** |
| D10 NDJSON 证据纪律 | 10 | 9.4 | 10.0 | EVIDENCE_FILLABLE |
| D11 文档/evals/CHANGELOG 真值 | 8 | 5.6 | 10.0 | EVIDENCE_FILLABLE |

盘点原始 **8.580**（cap 未触发、可声明 8.58，仅高于 `SHORTBOARD_MIN=8.5` 0.08）；闭环全证据原始 **9.702**（cap 已触发、**对外可声明 8.90 < 9.0**）；保守折算 7.032、有设备基线推演 9.622（未实测不采信）、归一化对照 9.811（剔除 D9 后 94 权重）标 `renormalised_not_claimed=true`。能力达成率 0.759（22.0/29）。主体 D2/D3/D5/D6/D7/D10 共 60 权重，盘点 9.500 / 全证据 9.917。

**双口径并列、不擅自统一**：调研第一步的「8.580 / 8.58」是盘点情景；闭环后按板块 8–19 同规则补齐 11 维可复跑举证件，原始分升到 9.702，但 `MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE=8.9` 触发，对外可声明分固定 8.90。故 `claim_9_pass=false`、`strict_claim_9_pass=false`，**第八个可声明上限不足 9.0 的板块**，`platform_hard_ceiling=true`（D2）、`no_device_ceiling=true`（D8/D9/D11）。与板块 19 的差别：19 盘点 8.356、短板在清理面与文档漂移；20 盘点就贴短板线，短板在 D11 文档真值（5.6）与 D9 分母（3.2），闭环原始分略高、超封顶 0.802。**D11 与 D9 合计占增量 57%**，是「补文档与补分母比补代码更值分」的量化依据。

CSV 为 13 列固定表头（与板 19 同构），`D*` 行贡献可用 `权重 × 维分 / 100` 复算，设备情景仅一个定稿值 9.622，无草稿数字。

## 六、落地与举证状态

P0（`EvidenceFieldGate` 字段完整率、`RedactionMutationCorpus` 语料与 mutation、`TraceReverseIndex` + `AuditRotationLinker` 受界反查与轮转续链、`DiagnosticsDocsTruth` 文档真值）、P1（`MetricRegistryLite` 定容直方图、`SloDenominatorModel` 分母模型）、第十六次零关联字段桥接、三态探针与 11 维评分器逐条实现与未做项见 `evals/observability-acceptance.md` 第 4 节。**调研建议未采纳项**（统一 writer 门禁、四表串联、legacy 合成父、常量双基线化、门禁状态映射、看板 UI、Release 诊断开关、真机/平台侧 P2）全部如实登记，不写通过。

引用分三级：A 为官方规范与标准原文（主站不可达时取官方中文镜像，标 A-），只判定「什么才算做完」；B 为仓库内一手源码、XML、Manifest、gradle 与测试（唯一评分依据）；C 为行业实践与反面案例转述，只解释动机。厂商自报百分比与博客 benchmark 未进评分基线。

**举证状态四分**：源码级确认可逐行复核；测试覆盖指 77 例既有 `@Test` 与 51 例新增用例的纯 JVM 状态机语义（第一步未在本地实跑 Gradle）；需设备验证包括真机 ExitInfo 实采、64 MiB/15 天裁剪、FileProvider OEM fallback、Doze/LMK 事件存活、native-crash C++ 回放、跨进程 W3C 传播；未做/不虚报包括 `MEASURED@DEVICE=0`、无设备指纹、所有新对象均未安装进发布流程、未引入任何新依赖或上传端。

## 七、相邻板块接线关系

板块 19 的十行证据在前，本板块 shipped 七行 + 十行新证据紧跟其后、板块 21 之前，顺序即审计顺序；`DiagnosticsAuditBridge` 委托板块 19（→18→17→16→15→14→13→12→11→10→6），不造平行桥。20 只产出判定与审计行，落盘聚合归自身、配置默认值归 21、离线包与导出归 23、Release 诊断开关归收尾 C、补漏归 24。本板块不越界实现，不改 `app/build.gradle.kts`、Manifest、`board20-1` 契约与任何 shipped 常量。
