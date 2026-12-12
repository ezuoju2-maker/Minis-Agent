# 备份与迁移全量重走验收（板块 18 / board18-2）

本文件是用户 24 板块序列中板块 18 的首次全量重走验收正文。既有 `backup/contract/BackupSurfaceContract.kt`（`board18-1`，27 项能力 = 19 PROVIDED / 2 PARTIAL / 6 ABSENT，49 门禁）、4 个 shipped 对象、两份 `res/xml` 规则文件与 backup 包 559 个 `@Test`（60 文件）属「已做但从未按六步闭环」，本轮纳入现状盘点，不改写其版本字符串、不虚构「旧 8.xx 分」。

## 1. 结论摘要

**主口径（含全部 11 维严格加权、不归一化，与板块 8–17 同规则）= 8.93 原始分；`CAP_NO_EVIDENCE=8.9` 已触发，对外可声明分 = 8.90 < 9.0，`claim_9_pass=false`、`strict_claim_9_pass=false`。** 辅口径 `capped_score=8.90`、契约达成率 0.741。**全证据（无设备）原始上限 8.93，封顶后上限 8.90，仍不足 9.0**，这是前 18 个板块中**第六个**连上限都不足 9.0 的板块（板块 13 为 8.85、14 为 8.775、15 为 8.36、16 为 8.57、17 为 8.95 原始 / 8.90 可声明）。按用户「无法举证不算达标」的硬要求，本板块**不宣称 9.0+ 达标**，登记 `EXCEPTIONS.md` II 段。

- **硬顶分布**：D8（产出侧 verify-by-reopen 自证，现状 1.0 / 上限 4.0）8 权重为结构性「有模型、缺实现」；D10（备份恢复遥测与 SLO，现状 3.0 / 上限 7.5）4 权重无成功率/耗时分母；D11（测试覆盖与契约审计一致性，现状 6.0 / 上限 9.0）4 权重为三项审计常量漂移。全维最低 4.0（D8 证据视图）、现状最低 1.0、工程维最低 7.5。
- **主体最完整**：D1–D7 共 76 权重的加权水平为 723/76 = **9.51**，是板块 13–18 中最高的主体分；六维（D1、D2、D3、D5、D6、D7，共 66 权重）全证据均达 9.5–10.0。也就是说，**板块 18 不是备份/迁移做错而低分，而是被「产出侧自证」这一块未建能力按权重拖住**。
- 有设备基线的推演上界 9.42（**未实测、不采信**）；归一化对照视图 9.36（/92）标 `renormalised_not_claimed=true`，不作达标依据。`MEASURED@DEVICE` 计数为 0。
- `platform_hard_ceiling=true`、`no_device_ceiling=true`；`PRODUCER_REOPEN_MISSING` 与 `EVIDENCE_FORM_CEILING_D8_D10_D11` 进入 `cap_reasons`。

## 2. 十一维评分表（可复算）

权重合计 100，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**。机器可读版本见调研交付 `data_board18_score.csv`（13 列固定表头，DIM 行贡献值 = 权重 × 维分 / 100），仓库内精简版见 `docs/research/backup-migration-2026-12-full-recheck.md`。

| 维度 | 权重 | 现状（仅声明） | 全证据上限（无设备） | 保守折算 | 有设备推演 | ceiling_type |
|---|---:|---:|---:|---:|---:|---|
| D1 平台提取策略与 allowBackup 决策 | 12 | 10.0 | 10.0 | 8.0 | 10.0 | HARD_FULL |
| D2 自定义包格式与版本协商 | 12 | 9.5 | 9.5 | 4.0 | 9.5 | HARD_FULL |
| D3 包加密与密钥边界 | 12 | 9.5 | 9.5 | 3.0 | 9.5 | SOFT |
| D4 导出完整性与敏感数据排除 | 10 | 9.0 | 9.0 | 3.5 | 9.5 | SOFT |
| D5 导入侧完整性与路径安全 | 12 | 9.5 | 9.5 | 4.0 | 9.5 | SOFT |
| D6 恢复事务原子性与取消回滚 | 10 | 9.5 | 9.5 | 3.0 | 9.5 | SOFT |
| D7 Room schema 版本与破坏性回退防护 | 8 | 9.5 | 9.5 | 3.0 | 9.5 | HARD_FULL |
| D8 产出侧 verify-by-reopen 自证 | 8 | 1.0 | 4.0 | 1.0 | 8.5 | **HARD_NO_MODEL** |
| D9 恢复后设备态重建 | 8 | 8.5 | 9.0 | 4.0 | 9.5 | SOFT |
| D10 备份恢复遥测与 SLO | 4 | 3.0 | 7.5 | 1.0 | 8.5 | SOFT |
| D11 测试覆盖与契约审计一致性 | 4 | 6.0 | 9.0 | 2.0 | 9.0 | SOFT |
| 合计 | 100 | **8.35** | **8.93** | **3.69** | **9.42** | — |

本轮为全部 11 维补齐可复跑 JVM 举证件后，主口径即取全证据原始分 8.93；8.35 与 3.69 作为对照情景留在评分器与 CSV 中。

### 视图与 claim 判定

| 视图 | 数值 | 说明 |
|---|---:|---|
| 主口径 `weighted_all_11` | **8.93** | 11 维全有可复跑举证件，非可声明分 |
| **证据纪律封顶后可声明分** | **8.90** | **< 9.0，未达标**；`MEASURED@DEVICE=0`，`CAP_NO_EVIDENCE=8.9` 已触发 |
| 全证据（无设备）上限 | 8.93 原始 / 8.90 封顶 | 本轮已补齐全部 11 维 JVM 举证件 |
| 有设备基线推演 | 9.42 | D4→9.5、D8→8.5、D9→9.5、D10→8.5、D11→9.0 的**上界推演，未实测、不采信** |
| D1–D7 主体分 | 9.513 | 723/76，板块 13–18 中最高主体分 |
| 归一化对照视图 | 9.359 | /92 口径，`renormalised_not_claimed=true`，**不作达标依据** |
| 能力达成率 | 0.741 | 20.0 / 27 |
| 仅声明加权 | 8.35 | 只有契约与 shipped 对象 |
| 保守折算 | 3.69 | 骨架下界 |

`claim_9_pass` 沿用板块 12–17 规则：加权 ≥ 9.0 且工程维最低 ≥ 8.5 且工程维证据齐，且设备基线视图是推演不作声明。本板块加权 8.93 不满足，两个 claim 均为 false；即使 `deviceBaseline=true` 的推演视图 9.42，也因证据纪律封顶 8.9 与 `EVIDENCE_FORM_CEILING_D8_D10_D11` 让 `strict_claim_9_pass` 保持 false。`BackupScorecard.line()` 一行输出全部视图、四条 note 与 `cap_reasons`。

**归一化视图口径说明**：调研正文写「剔除 D8 后 861/92 = 9.36」为两位小数写法；评分器按 `%.3f` 输出 9.359。两者均为诊断视图、均不作达标依据，以评分器输出为准。

## 3. 与主流同类顶尖实现的逐项对照

| 对照对象 | 顶尖做法 | 本轮位置 |
|---|---|---|
| Auto Backup / `dataExtractionRules` | API 23 `fullBackupContent`、API 31 `dataExtractionRules` 分 cloud-backup / device-transfer 两域；凭据与数据库文件显式排除；`disableIfNoEncryptionCapabilities` | **源码级落地**：Manifest 三属性 `allowBackup=false` + 双规则挂载，两份 XML 各 18 条 sharedpref 排除 + 3 条 database（minis.db/-wal/-shm）排除逐字一致，cloud-backup 带 `disableIfNoEncryptionCapabilities="true"`。`BackupExtractionPolicy.shipped()` 与之逐字段一致，D1 是 12 权重里唯一无保留项 |
| 自定义包格式与版本协商 | 自定义格式有版本、MIME、扩展名、分片上限、tolerant 解析、旧版遇新包给出可解释拒绝 | `minisbak/1` + `application/x-minisbak` + 64 MiB 分片 + tolerant 前向兼容测试俱在；扣 0.5 是「版本过新」与「文件损坏」的用户提示未区分 |
| 加密与密钥边界 | PBKDF2 高迭代 + 独立 salt + AEAD 分段 + AAD 绑定路径与段号 + manifest MAC；Keystore 私钥绝不出设备 | 600k PBKDF2 + 独立 salt + HKDF 四密钥 + 分段 GCM + AAD 绑段号 + manifest MAC，高于常见自制备份基线；扣 0.5 是 PBKDF2 对专用硬件弱于 Argon2id、弱口令无熵策略 |
| 导出完整性与敏感数据排除 | JSONL 结构化导出避免撕裂 WAL；文件树 containment；凭据永不入包；会话内容可配置脱敏 | JSONL + containment + 18 类凭据排除到位；扣 1.0 是「会话正文/prompt/通知内容是否可备份」无分级开关与脱敏档位。本轮 `BackupContentPolicy` 给出 4 级 × 5 类 = 20 条真值表，单一真源复用 `BackupExtractionPolicy.EXCLUDED_SHAREDPREFS` |
| 导入侧完整性与路径安全 | 先验后写、逐片 MAC、containment 防 zip-slip、manifest 投毒防护、重放去重 | consumer `verifyIntegrity` + MAC + AAD + containment 四层；扣 0.5 是同一包重复导入无去重与重放窗口。本轮 `ImportReplayGuard` 给出 1,000 次重放无双导入决策层 |
| 恢复事务原子性 | 类别内事务、取消清理、WAL checkpoint、跨类别全局原子与断点续接 | 四类别 `withTransaction` + `NonCancellable` 清理 + checkpoint 齐备；扣 0.5 是跨类别部分成功不回滚不续接。本轮 `RestoreAtomicityPlan` 给出 chats-last 提交顺序与 journal 决策 |
| Room schema 与回退 | v14 迁移链、零 `fallbackToDestructiveMigration`、新版库用户引导、禁止破坏性回退 | 实测 16 条 Migration（含 3 条降级）、`SHOW_NEWER_DB_GUIDANCE` 屏俱在；扣 0.5 是契约注释把链写成 `1_2..13_14` 漏了 3 条降级迁移（描述精度） |
| **产出侧 verify-by-reopen** | 导出落盘后重新打开逐片重算 tag/MAC、比对行数与字节，任一不符即拒绝发布该备份 | **本板块最大缺口**：`MISSING_PRODUCER_VERIFY="verify-by-reopen"` 被显式登记、消费侧补偿真实存在，但实现零命中。本轮 `BackupProducerReopenVerifier` 给出纯 JVM 判定与 1,000 次注入回放，`installed_in_exporter=false` |
| 恢复后设备态 | 恢复成功重挂闹钟、凭据重授权、通知渠道一致性 | `ScheduledTaskManager.rescheduleAll()` 确实接在 `BackupViewModel.startRestore()` 成功路径（源码级确认）；扣 1.5 是 device token 不重生成、真机重挂与渠道一致性无端到端验证 |
| 遥测与 SLO | 导出成功率、恢复一致率、verify 失败率、耗时 P50/P99 的滚动窗口 | 五条 NDJSON 已在主循环每请求发出，但无分母与窗口。本轮 `BackupTelemetrySchema` 只定义事件字段与聚合（100 次导出 3 次失败 → 0.97），落盘与看板归板块 20 |
| 反面案例 | `allowBackup=true` 账号被克隆、token 上传云端、D2D 带凭据到新机后静默失效、`fallbackToDestructiveMigration` 静默丢数据、manifest 未签名被改片序、zip-slip、PBKDF2 迭代过低、恢复后闹钟全丢、`verifyIntegrity` 只校验清单不校验内容、备份里落下用户 prompt | 逐条对账见调研报告第二/八章：真正命中的是 D8 产出侧自证、D10 无 SLO 分母、D11 常量漂移；其余已防住或属跨板块待验证。全部新证据行 `security_boundary:false`，不落备份内容、路径、标签、prompt、凭据或 sessionId |

对照结论：**已具备**的是备份/迁移主体 76 权重；**真实缺口**是产出侧自证、SLO 分母与审计常量精度；**不可在本端修复**的是 OEM SAF 行为、`bmgr`/D2D 真机迁移、弱口令 KDF 耗时分布与真实账号跨机回放。C 级竞品转述与厂商自报数字**不进评分基线**。

## 4. 调研清单逐条结论

| 项 | 本轮落地 | 未做 / 不虚报 |
|---|---|---|
| P0 产出侧 verify-by-reopen | `BackupProducerReopenVerifier`：一次完整重读内校验 digest/tag/AAD 绑段号/行数/字节；位翻转、换序、缺尾片、行数差 1 全 `REFUSE_EXPORT` 且位翻转给出精确 `failedShardIndex`；`minisbak/2` + tolerant → `REOPENED_WITH_TOLERANCE`；空包 → NOOP；1,000 次注入回放 750 拒绝 / 250 接受 / 0 错索引 | `installed_in_exporter=false`；`BackupExporter` 末尾未调用、失败不置 `RunResult=Failed`；`VACUUM INTO` / `integrity_check` / `SQLITE_BACKUP_API` 未实现；真实 64 MiB×4 包重开耗时与峰值堆待真机 |
| P1 恢复跨类别原子性 | `RestoreAtomicityPlan`：chats-last 提交顺序、4 个 journal key、resumeFrom、rollbackNeeded；providers 失败 → 0 chats 行；取消中途保留 PARTIAL journal；损坏 journal 拒绝续接；乱序提交可检出 | `installed_in_importer=false`；`restore-journal.json` 未落盘，`BackupRestoreConsistencyGuard.Decision` 未加 `categoriesCommitted` / `resumable` 字段 |
| P1 遥测分母 | `BackupTelemetrySchema`：3 类事件、窗口聚合（100 次导出 3 次失败 → 0.97、P50=149/P99=198）、空样本不除零、敏感串注入可检出 | `installed_in_sink=false`；落盘、聚合与看板归板块 20；7 天 SLO 数值未定义 |
| P1 allowBackup 防回归断言 | `BackupContractCalibration.allowBackupRegressionVerdict()`：显式 false + 双规则挂载 + cloud/device-transfer 各 21 条排除且相等才通过，flavor manifest 翻 true 即红灯 | 决策层纯 JVM，未接 AndroidManifest merge 的静态测试 fixture；`bmgr backupnow` 真机确认「不触发」未做 |
| P2 敏感内容分级与重放控制 | `BackupContentPolicy` 4 级 × 5 类 = 20 条真值表、凭据在任一级均 OMIT、单一真源复用 18 条排除；`ImportReplayGuard` 1,000 次重放无双导入、跨平台强制 `REPLACE_WITH_REAUTH` | 二者均 `installed_in_exporter=false` / `installed_in_importer=false`；导出页无脱敏档位选择、本地去重表未落盘 |
| P2 SAF 单文件导入 | `SingleFileImportPolicy`：扩展名/MIME 白名单、64 MiB×8 上限、非 openable 拒绝、96 条真值表、不取持久 URI 权限 | `installed_in_ui=false`；`BackupViewModel.pickSingleBackup()` 未实现，需产品确认是否要第二导入入口 |
| P3 契约与注释精度 | `BackupContractCalibration` 并列记录 4 项漂移（48 vs 30、544/70 vs 559@60、16 条 Migration 描述、`verify-by-reopen` 仍开口），`contractSelfConsistent()` 与 `staleConstantGuard()` 可机算（当前 false 如实登记） | 不改 `board18-1` 版本串与 27 行契约；48/544/70 不改数值、docs 注释未改 |
| 第十四次「零关联字段」 | `BackupAuditBridge` **委托**板块 17→16→15→14→13→12→11→10→6，不造第十四个桥；9 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红 | 既有 backup 证据行尚未收口到唯一桥接入口；`wide 28 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘 |
| 三态探针与评分 | `BackupCapabilityProbe` 24 项、5 项 `null + NO_DEVICE`、1 万 tick 零网络/子进程/token 读取/导出 + enabled 对照；`BackupScorecard` 11 维可机算、全视图与 `cap_reasons` 一行输出 | 无真机指纹、无 MEASURED 字段、未在本地实跑 Gradle |
| 未实现的改进项 | 全部列入「未做」边界 | `FgsTaskManagerStopPolicy` 类跨板块项、`enc/2` Argon2id、WorkManager 备份执行体、通知渠道重建、rclone 传输加密、真实账号回放、Gradle 本地实跑——逐条登记 `EXCEPTIONS.md` II 段 |

**共同边界**：决策层为纯 JVM 举证，不改 `BackupExporter` / `BackupImporter` / `BackupViewModel` / 两份 res/xml / `BackupSurfaceContract`，不引入 WorkManager 或 Android 依赖，不安装进生产路径；所有 NDJSON 均 `security_boundary:false`，不落备份内容、标签、prompt、preview、路径、凭据或 sessionId 原文。

## 5. 质量确认

| 项 | 结果 |
|---|---|
| `audit-sources.py --strict` | `strict rules failing: none` |
| `check-cli-assets.py` | `ok (23 python module(s), 39 wrapper(s))` |
| `verify_i18n_coverage.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_security_toolchain.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_share_clipdata.py` | `RESULT PASS (report only, 0 drift(s))` |
| 括号词法扫描 | 21 个板块 18 新增 / 既有 Kotlin 文件未闭合括号 0 |
| 本地等价复算 | CSV 13 列固定表头、11 维贡献逐行复算一致（8.93/8.35/3.69/9.42）；评分 8.93 原始、8.90 封顶、9.513 主体、9.359 归一化、0.741 达成率；1,000 次重开注入、96 条导入真值表、20 条内容真值表、1,000 次重放/链反查与 1 万 tick 零副作用均与实现同语义（见 `DELIVERY.md` 板块 18 简报第 7 节） |
| 代码提交 `build` | `48998267249` 全绿（代码提交 `8e1b2ca4abf8` 的 `48996809491` 编译红、修正轮 1 `5f933ba60b22` 的 `48997252246` 单测编译红，均由修正轮 2 `ff922f0bba50` 收口） |
| 文档提交 `build` | `48999394604` 全绿（文档提交 `2d7470546680`） |

本地无 Android 工具链与 kotlinc，未在本地执行 Gradle；编译、全量单测（含 79 例新增）、guest 契约套件、源码门禁、16 KB ELF 校验与 API 33 模拟器冒烟由 Actions 覆盖，不以本地静态检查冒充构建通过。

## 6. 与相邻板块的边界

板块 13（会话持久化）：18 通过 `BackupMigrationBoundaryGuard.schemaDecision(onDiskVersion, codeVersion)` 消费 13 的 `AppDatabase.VERSION=14`，不改 DDL 与 Migration 链；「CODE_DB_VERSION 与 13 常量相等」断言未建，登记为 P3 接线项。板块 12（凭据）：加密存储与 Keystore 策略归 12，18 只通过 `CredentialPolicy` 决定「包内该槽位写不写、本地已有该不该覆盖」。板块 16/17：恢复后重挂只调 `ScheduledTaskManager.rescheduleAll()`，不碰四条广播判定（归 17）、不碰重排执行（归 16）、不新建 FGS 或渠道（归 17）；进度继续走 17 的 `BackupForegroundService`。板块 19（更新与分发）：完全隔离，19 清理残留时须以 `board18-1` 与 `RULE_FILES=2` 为白名单依据，不得误删 backup 契约四文件与两份 xml。板块 20：18 产出五条主循环 NDJSON + `BackupTelemetrySchema` 事件定义，落盘/聚合/看板归 20。板块 21：若未来把 `allowBackup`、默认 `ContentLevel`、rclone 做成可改项，默认值必须仍为 `false` / `FULL` / 本地。上述内容均未越界实现。

## 7. 未做、不虚报

产出侧重开的导出末尾调用、`VACUUM INTO` / `integrity_check` / `SQLITE_BACKUP_API`、跨类别 journal 落盘与续接、遥测 sink 落盘与 7 天 SLO、Manifest merge 防回归 fixture、导出页脱敏档位、本地去重表、`pickSingleBackup()` UI、契约常量改写与注释精度、`bmgr`/D2D 真机、真实账号跨机回放、弱口令 KDF 耗时分布、OEM SAF 行为、`enc/2` Argon2id——逐条见 `EXCEPTIONS.md` II 段，均未宣称完成。
