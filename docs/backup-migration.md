# 备份与迁移

软件用显式的导出/导入代替系统自动备份，把会话、配置、提供方与 MCP 数据打包成一个可加密、可校验、可跨版本恢复的文件。

## 能做什么

- **平台通道保持关闭**：Manifest 显式 `android:allowBackup="false"`，同时挂 `fullBackupContent` 与 `dataExtractionRules` 两份规则文件，各排除 18 类凭据 sharedpref 与 3 个数据库文件（minis.db/-wal/-shm）；cloud-backup 段带 `disableIfNoEncryptionCapabilities="true"`。规则文件是防御纵深，不是生效配置。
- **自定义包格式**：`minisbak/1`，扩展名 `.minisbak`，MIME `application/x-minisbak`，分片上限 64 MiB，支持 tolerant 解析与旧版遇新包的可解释拒绝。
- **加密**：`minisbak-enc/1`，PBKDF2 600k 迭代 + 16 字节独立 salt + HKDF 四密钥 + 分段 AES-GCM，AAD 绑定路径与段号，manifest 带 MAC；Keystore 私钥不进包。
- **导出/导入**：JSONL 结构化导出从结构上避免撕裂 WAL；文件树有 containment；导入先验后写、逐片校验 MAC 与 AAD；四个类别各用事务提交，取消时清理 session，恢复后执行 WAL checkpoint。
- **版本与恢复态**：Room v14、16 条 Migration（含 3 条降级）、零 `fallbackToDestructiveMigration`；磁盘版本高于代码版本时给出用户引导而非破坏性回退。恢复成功路径调用 `ScheduledTaskManager.rescheduleAll()` 重挂定时任务。
- **契约与审计**：`BackupSurfaceContract` 记录 27 项能力（19 已具备 / 2 部分 / 6 缺失）、49 条门禁；所有备份与迁移相关 NDJSON 均标 `security_boundary:false`，不落备份内容、路径、标签、prompt、凭据或 sessionId 原文。

## 决策与举证层（board18-2）

`backup/contract/` 下另有一组纯 JVM 对象，只做判定与可复跑举证，**不改既有 guard / 契约、不改 Exporter / Importer / BackupViewModel / 两份 res/xml、不安装进生产路径、不引入 WorkManager 依赖**：

| 对象 | 作用 |
|---|---|
| `BackupProducerReopenVerifier` | 产出侧重开验证的判定层：逐片重算 digest/tag、校验 AAD 绑定的片序、行数与字节；位翻转、换序、缺尾片、行数差 1 全拒，1,000 次注入回放 750 拒绝 / 0 错索引 |
| `RestoreAtomicityPlan` | 跨类别恢复原子性：chats-last 提交顺序、journal key、续接点与回滚判定；providers 失败时 0 条 chats 提交 |
| `BackupTelemetrySchema` | 3 类事件与窗口聚合字段，100 次导出 3 次失败 → 0.97，空样本不除零，敏感串注入可检出 |
| `BackupContractCalibration` | 并列记录 4 项契约漂移（48 vs 30、544/70 vs 559@60、16 条 Migration 描述、`verify-by-reopen` 仍开口）与 allowBackup 防回归判定 |
| `BackupContentPolicy` | 4 级 × 5 类 = 20 条内容分级真值表，凭据在任一级均不入包，单一真源复用 18 条排除 |
| `ImportReplayGuard` | 同包重放去重与跨平台强制重授权，1,000 次重放无双导入 |
| `SingleFileImportPolicy` | SAF 单文件导入的扩展名 / MIME / 大小 / openable 白名单与 96 条真值表，不取持久 URI 权限 |
| `BackupAuditBridge` | 给新证据行补 6 个链关联字段（委托板块 17 的桥，不新建链），1,000 行双向唯一反查 |
| `BackupCapabilityProbe` | 24 项三态事实、默认关闭零副作用举证 |
| `BackupScorecard` | 11 维可机算评分，一行输出严格加权、封顶后声明分、主体分、归一化对照、能力达成率与封顶原因 |

主循环每次请求输出上述对象的审计行；这些行不含备份内容、用户文本、prompt、路径或凭据。

## 当前边界

以下能力尚未落到生产路径，详见 `EXCEPTIONS.md` II 段：产出侧重开的导出末尾调用、`VACUUM INTO` / `integrity_check` / `SQLITE_BACKUP_API`、跨类别 journal 落盘与续接、遥测 sink 与 7 天 SLO、Manifest merge 防回归 fixture、导出页脱敏档位、本地去重表、`pickSingleBackup()` UI、契约常量改写、`bmgr`/D2D 真机、真实账号跨机回放、弱口令 KDF 耗时分布、`enc/2` Argon2id。

`BackupScorecard` 的严格全维加权 **8.93**（原始），证据纪律封顶后**可声明 8.90**、有设备基线推演 9.42（未实测）、归一化对照 9.359，均不作为 9.0+ 达标依据：D8 的产出侧自证、D10 的 SLO 分母与 D11 的常量精度仍缺，`MEASURED@DEVICE` 为 0。D1–D7 主体分 9.513 是板块 13–18 中最高的主体分。本板块是第六个连可声明上限都不足 9.0 的板块，不宣称达标。
