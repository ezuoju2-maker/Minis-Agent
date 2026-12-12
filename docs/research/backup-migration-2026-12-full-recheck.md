# 备份与迁移全量重走调研（板块 18，2026-12-13）

板块 18 六步闭环第一步「深度调研」的仓库内精简版。完整七章报告与 A/B/C 分级引用清单见交付物 `备份与迁移全量重走深度调研.md`，机器可读评分见 `data_board18_score.csv`。结论只用于本板块，不沿用板块 1–17 的评分数值。

## 一、范围与结构判断

范围：Auto Backup 与 `dataExtractionRules` 策略、自定义 `minisbak/1` 包格式与版本协商、加密与密钥边界、导出内容完整性与敏感数据排除、导入侧完整性与路径安全、恢复事务原子性、Room schema 与破坏性回退、产出侧 verify-by-reopen、恢复后设备态重建、遥测与契约一致性。

**结构判断：不做大拆，做接缝补装 + 契约校准。** `allowBackup="false"` + 两份 res/xml 各 18 条 sharedpref 排除 + 3 条 database 排除、600k PBKDF2 + 独立 salt + HKDF 四密钥 + 分段 GCM + AAD 绑段号 + manifest MAC、consumer `verifyIntegrity` + containment、四类别事务 + 取消清理 + WAL checkpoint、v14 与 16 条 Migration（含 3 条降级）全部源码级落地，属高于常见自制备份基线的实现。真实缺口集中在三处：产出侧 `verify-by-reopen` 零实现（8s handoff 类比的 8 权重硬顶）、备份恢复遥测无分母、三项审计常量漂移。

**所有权已写死**：导出格式与恢复一致性归 18；Room schema 版本与 Migration 链归 13；凭据加密存储与 Keystore 策略归 12；恢复后闹钟重挂只调 16 的 `ScheduledTaskManager.rescheduleAll()`；四条时钟广播判定、FGS 与通知渠道归 17；更新残留清理归 19（与本板块的「迁移」不是同一件事）；遥测落盘与看板归 20；配置默认值归 21。19 清理残留时须以 `board18-1` 与 `RULE_FILES=2` 为白名单依据。

**接线属实**：`ScheduledTaskManager.rescheduleAll()` 确实接在 `BackupViewModel.startRestore()` 成功路径（606–621 行）；主循环板块 18 段五条 NDJSON 位于板块 17 之后、19 之前，与 19 完全隔离。

**契约实测属实（可复算）**：`Gap` 枚举 27 项与 `GAPS` 27 行同名同序，19 PROVIDED / 2 PARTIAL / 6 ABSENT，`requiredGates()` 实测 49 条无重复，`board18-1` 四处一致。计数按 `GapFact(` 切段。

**三类偏差（均非功能缺陷）**：① 审计常量漂移——`BACKUP_PRODUCTION_FILES=48` 实测 30（宽口径 45）、`EXISTING_BACKUP_TESTS=544` / `EXISTING_BACKUP_TEST_FILES=70` 实测为 backup 包 559@60、+db 566@62、+share 728@78，且被 `WiringTest` 反向固化；② `verify-by-reopen` 仍是真缺口（实现零命中，只有消费侧 `verifyIntegrity`）；③ `AppDatabase` 实际 16 条 Migration（含 3 条降级），契约描述漏写。按板块 17 惯例并列记录、不改写 shipped 契约。

## 二、官方与标准对标

- **Auto Backup / dataExtractionRules**（A/A-，developer.android.google.cn 官方镜像）：API 23 `fullBackupContent`、API 31 `dataExtractionRules` 分 cloud-backup / device-transfer 两域，25 MB 云端配额、D2D 2GB 上限、`disableIfNoEncryptionCapabilities`。本仓 `allowBackup=false` + 两份规则文件是**防御纵深而非生效配置**：系统通道保持关闭，改用显式导出/导入；代价是失去系统自动备份，换来对凭据与 64 MiB 级会话包的可控加密与版本协商。
- **加密与密钥边界**（A-/B）：600k PBKDF2 + 独立 salt + HKDF 四密钥 + 分段 GCM + AAD 绑路径段号 + manifest MAC 高于常见自制备份基线；Keystore 私钥不进包。扣的是 PBKDF2 对专用硬件弱于 Argon2id、弱口令无熵策略。
- **Room / WAL**（A-/B）：v14、16 条 Migration、零 `fallbackToDestructiveMigration`、新版库 guidance 屏；JSONL 结构化导出从结构上消除撕裂 WAL，`PRAGMA wal_checkpoint(TRUNCATE)` 在恢复后执行。
- **导入侧与自证**（A/B）：consumer verify-before-write + MAC + AAD + containment 四层俱在，但产出侧缺少「导出后重开校验」，只有 `CONSISTENT_WITH_GAPS` verdict 与四条 producer gap 建模；这是官方「备份必须在发布前自证」与仓库现状的唯一结构性差距。
- **SAF / Scoped Storage**（A-）：`ACTION_OPEN_DOCUMENT` + `CATEGORY_OPENABLE` 是单文件导入的标准入口；本仓 `ACTION_OPEN_DOCUMENT_IMPORT` 为契约 ABSENT 行，本轮只给纯 JVM 白名单策略、不建第二入口（需产品确认）。
- **反面案例**：`allowBackup=true` 账号被克隆、token 上传云端、D2D 带凭据到新机后静默失效、`fallbackToDestructiveMigration` 静默丢数据、manifest 未签名被改片序、zip-slip、恢复后闹钟全丢、`verifyIntegrity` 只校验清单不校验内容、备份里落下用户 prompt——逐条对账见完整报告第二/八章，真正命中的只有 D8/D10/D11 三类。

## 三、评分与双口径

沿用板块 8–17 约定：11 维权重合计 100，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**；辅口径为 27 行契约达成率；证据纪律封顶复用板块 5 `RuntimeScorecard` 常量。下表「现状」是调研盘点时、本轮补齐证据前的口径；`evals/backup-migration-acceptance.md` 第 2 节给闭环后口径。

| 维度 | 权重 | 现状 | 全证据上限（无设备） | 保守折算 | ceiling_type |
|---|---:|---:|---:|---:|---|
| D1 平台提取策略与 allowBackup 决策 | 12 | 10.0 | 10.0 | 8.0 | HARD_FULL |
| D2 自定义包格式与版本协商 | 12 | 9.5 | 9.5 | 4.0 | HARD_FULL |
| D3 包加密与密钥边界 | 12 | 9.5 | 9.5 | 3.0 | SOFT |
| D4 导出完整性与敏感数据排除 | 10 | 9.0 | 9.0 | 3.5 | SOFT |
| D5 导入侧完整性与路径安全 | 12 | 9.5 | 9.5 | 4.0 | SOFT |
| D6 恢复事务原子性与取消回滚 | 10 | 9.5 | 9.5 | 3.0 | SOFT |
| D7 Room schema 与破坏性回退防护 | 8 | 9.5 | 9.5 | 3.0 | HARD_FULL |
| D8 产出侧 verify-by-reopen 自证 | 8 | 1.0 | 4.0 | 1.0 | **HARD_NO_MODEL** |
| D9 恢复后设备态重建 | 8 | 8.5 | 9.0 | 4.0 | SOFT |
| D10 备份恢复遥测与 SLO | 4 | 3.0 | 7.5 | 1.0 | SOFT |
| D11 测试覆盖与契约审计一致性 | 4 | 6.0 | 9.0 | 2.0 | SOFT |

仅声明 **8.35**；全证据（无设备）原始 **8.93**；保守折算 **3.69**；有设备基线推演 **9.42**（未实测、不采信）；归一化对照（/92）9.36 标 `renormalised_not_claimed=true`。辅口径 20.0/27 = 0.741。D1–D7 主体分 723/76 = 9.51，是板块 13–18 中最高的主体分。

**口径裁定**：用户要求「自评可达 9.0+」且「无法举证不算达标」。本板块 `MEASURED@DEVICE=0`，`CAP_NO_EVIDENCE=8.9` 已触发（8.93 > 8.9），**对外可声明分 8.90**，仍不足 9.0；是**继板块 13、14、15、16、17 之后第六个同类板块**，`claim_9_pass=false`、`strict_claim_9_pass=false`、`platform_hard_ceiling=true`、`no_device_ceiling=true`，登记例外；不采用归一化补救。与 13–17 的关键区别：**主体实现是 13–18 里最完整的一个**，失分集中在 D8（产出侧自证，8 权重）、D10（SLO，4 权重）、D11（常量漂移，4 权重）；把 D8 建成（纯 JVM 策略 + 64 MiB 级真机回放）后全证据可达 9.42 量级，但拿到 `MEASURED@DEVICE` 前对外可声明分固定为 8.90，8.93 只作内部诊断值。与板块 17 的差别也要写清：17 的原始分 8.95 > 本板块 8.93，封顶后同为 8.90，但 17 失在 D8（6 权重）+ D9（6 权重），本板块失在 D8（8 权重）+ D10（4 权重）+ D11（4 权重）。

## 四、落地清单与证据分级

P0（产出侧 verify-by-reopen）/ P1（跨类别原子与续接、遥测分母、allowBackup 防回归断言）/ P2（敏感内容分级与重放控制、SAF 单文件导入）/ P3（契约与注释精度）逐条实现与未做项见 `evals/backup-migration-acceptance.md` 第 4 节。

引用分三级：A 为官方规范与标准原文（Auto Backup / `dataExtractionRules` / Room / SAF / Keystore 条款，主站不可达时取 developer.android.google.cn 官方镜像），只判定「什么才算做完」；B 为仓库内一手源码、XML 规则、Manifest 与测试（唯一评分依据）；C 为行业实践、竞品与反面案例转述，只解释动机。厂商自报百分比与博客 benchmark 未进评分基线。

**举证状态四分**：源码级确认可逐行复核；测试覆盖指 backup 包 559 个 `@Test`（60 文件）与 79 个新增用例的纯 JVM 状态机语义（本轮未在本地实跑 Gradle）；需设备验证包括 `bmgr backupnow` / D2D 真机迁移、64 MiB×4 包重开耗时与峰值堆、OEM SAF 行为、弱口令 KDF 耗时分布、真实账号跨机回放；未做/不虚报包括 `MEASURED@DEVICE` 为 0、无设备指纹、所有新对象均未安装进生产路径。

## 五、相邻板块接线关系

板块 17 的十四行证据在前，本板块五条 shipped 证据与十行新证据紧跟其后、板块 19 之前，顺序即审计顺序；18 通过 `schemaDecision()` 消费 13 的 v14、通过 `CredentialPolicy` 消费 12 的槽位、恢复后只调 16 的 `rescheduleAll()`、不新建 17 的 FGS/渠道；19 清残留须以本契约 `board18-1` 与 `RULE_FILES=2` 为白名单；20 负责落盘聚合与看板；21 若开放配置默认值必须仍为 `false` / `FULL` / 本地。本板块不越界实现。
