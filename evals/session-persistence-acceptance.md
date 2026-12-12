# 会话持久化全量重走验收（板块 13 / board13-2）

本文件是用户 24 板块序列中板块 13 的首次闭环验收正文。此前该板块没有评分器、没有验收文件、没有自评分；`data/session/contract/SessionSurfaceContract.kt` 的 `board13-1` 22 项契约（14 PROVIDED / 2 PARTIAL / 6 ABSENT）与 102 个既有 `@Test` 属「已做但从未闭环」。本轮不改写既有 22 行契约版本字符串。

## 1. 结论摘要

**主口径（与板块 8–12 同规则：含全部九维严格加权、不归一化）= 8.80，`claim_9_pass=false`**；**辅口径 8.8 封顶、`strict_claim_9_pass=false`**。**这是前 13 个板块中第一个连「全证据情景」上限都不到 9.0 的板块**：把所有可补工程缺口补齐、把真机轨迹补上，加权上限仍只有 **8.85**。按用户「无法举证不算达标」的硬要求，本板块**不宣称 9.0+ 达标**，登记 `EXCEPTIONS.md` DD 段。

三个低于 8.5 短板线的维度是结构性的，不是证据不足：
- **D5 = 7.5**：指纹可校验但不可正文重建，是与 `CompactMarkerEntity` 有损压缩语义一致的主动隐私取舍；
- **D6 = 7.5**：其中 0.25 需要真机断电夹具证明 fsync 在 eMMC/UFS 上真实生效；
- **D8 = 2.5**：永久硬顶，无同步平面、无副本身份、无投递路径，本端只能做向量时钟载体与未知根字段前向兼容。

`platform_hard_ceiling=true` 与板块 7 的 OEM 碎片化硬顶性质不同：板块 7 是设备碎片化，本板块是**缺少同步平面的架构边界**。

## 2. 九维评分表（可复算）

沿用板块 8–12 约定：权重合计 100，命中比例只允许 0 / 0.25 / 0.5 / 0.75 / 1.00 五档，换算 0–10 制为 `10 × 比例`，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**。机器可读版本见 `docs/research/session-persistence-2026-12-full-recheck.md` 附表与本地调研 `data_board13_score.csv`。

| 维度 | 权重 | 现状 | 可达成上限 | 上限分 | ceiling_type | 依据 |
|---|---:|---:|---:|---:|---|---|
| D1 单一账本与迁移安全 | 15 | 10.0 | 1.00 | 15.00 | HARD（已满） | `AppDatabase.kt` v14 / 16 迁移 / 3 降级；`DatabaseVersionGuard` |
| D2 增量追加与崩溃恢复 | 15 | 10.0 | 1.00 | 15.00 | HARD（已满） | `ChatRepository` append / interrupted / persistTurnError / Blob 回退 |
| D3 顺序全序与幂等 | 12 | 5.0 | 1.00 | 12.00 | SOFT | `SessionWriteGate` 10,000 例；DAO 仍 REPLACE + MAX+1 |
| D4 分页稳定性 | 10 | 0.0 | 1.00 | 10.00 | SOFT | `ChatDao.loadMessagesPage()` 仍 LIMIT/OFFSET |
| D5 日志溯源与重建不变式 | 12 | 2.5 | 0.75 | 9.00 | SOFT | `SessionRequestReconstructionGate` 1,000 例；指纹化取舍 |
| D6 WAL / fsync 持久化 | 10 | 2.5 | 0.75 | 7.50 | MIXED | `SessionDurabilityPlan` 1,000 写序列；设备项需断电夹具 |
| D7 前缀 fork 血缘 | 8 | 2.5 | 1.00 | 8.00 | SOFT | `SessionForkLineage` 1,000 例；`parent_session_id` 未落库 |
| D8 多端收敛与前向兼容 | 8 | 0.0 | 0.25 | 2.00 | HARD（永久） | `SessionReplicaCarrier` 1,000 例；无同步平面 |
| D9 保留归档与空间回收 | 10 | 0.0 | 1.00 | 10.00 | SOFT | `SessionRetentionPolicy` 1,000 例；执行归板块 17 |
| 合计 | 100 | 43.50 | — | 88.50 | — | 换算 0–10 制：现状 4.35、上限 8.85 |

### 三视图与三情景

| 视图 | 数值 | 说明 |
|---|---:|---|
| 主口径 `weighted_all_9` | **8.80** | 实际证据集（D6 无真机折损 0.5×10/100=0.05），不归一化 |
| 全证据情景 | **8.85** | 全部 SOFT 补齐 + D6 设备项通过；**仍 < 9.0** |
| 工程归一化对照视图 | 9.634 | 板块 6/7 遗留口径（剔除 D6 整维与 D8 整维，分母 82），`renormalised_not_claimed=true`，**不作为达标依据** |
| 能力达成率辅口径 | 0.682 | 15.0 / 22（PROVIDED=1、PARTIAL=0.5） |
| 辅口径封顶 | 8.9 | 实际 `capped_score=8.80`，`strict_claim_9_pass=false` |
| 仅声明情景 | 4.35 | 只有契约声明与纯 JVM 决策层 |
| 保守折算情景 | 2.175 | 仅声明再折半，给出失败模式下界 |

`claim_9_pass` 规则沿用板块 12：加权 ≥ 9.0 且工程维最低 ≥ 8.5 且工程维证据齐。本板块工程维最低 = **7.5**（D5），即便证据齐也不达标，两个 claim 均为 false。`SessionScorecard.line()` 一行同时输出上述全部视图、四条 note 与 `cap_reasons`，不把归一化视图冒充达标、不把 8.85 冒充 9.0。

## 3. 与主流同类顶尖实现的逐项对照

| 对照对象 | 顶尖做法 | 本轮位置 |
|---|---|---|
| Android SQLite 性能最佳实践（官方） | 通过框架启用 WAL，不自行 `PRAGMA journal_mode=WAL`；可放宽 synchronous | `SessionDurabilityPlan.plan()` 把 `FRAMEWORK_WAL` / `SYNC_MODE` 标为 framework-owned，`raw_pragma_forbidden` 入审计；**AppDatabase 未改** |
| SQLite 官方 WAL 文档 | 读写并发、fsync 更少、禁网络 FS、大事务用回滚日志、自动 checkpoint | 探针事实 `wal_fewer_fsync`、`LARGE_TRANSACTION_MB=100`；`CHECKPOINT_TRUNCATE` 列为可选步 |
| Room 官方迁移文档 | 显式 Migration / AutoMigrationSpec、exportSchema | 既有 v14 + 16 迁移 + 3 降级 + `DatabaseVersionGuard` 源码级确认，D1 满分 |
| Event Sourcing（Fowler / Eventuate / Cloudparts） | append-only 不可变日志、replay 重建、投影至少一次投递需幂等、snapshot 仅缓存、per-stream 乐观并发 | `SessionLineageLedger` 既有；本轮 `SessionRequestReconstructionGate` 修「条数不等静默跳过」，`SessionForkLineage` 校验 prefix replay 干净 |
| 存储分页工程实践 | DB 生成 `sequence_id`、(created_at, sequence_id) 共享全序、opaque cursor、`has_more` | `SessionWriteGate` 把 `INSERT_WITH_SEQUENCE_ID` 列为写入前置；`SessionOrderGuard.cursorPage()` 既有但仅进日志 |
| CRDT（Shapiro 等 / crdt.tech） | 乐观复制、离线可改、无需中心仲裁自动收敛、前向兼容未知根字段 | `SessionReplicaCarrier` 只做向量时钟三律（交换/结合/幂等）与未知根字段容忍，`does_not_claim_convergence=true` |
| 进程死亡状态恢复（Android SavedState / 官方） | 进程重建后状态可恢复且可判定 | Room 已覆盖消息；内存账本冷启动清零，本轮把「不检查」改为显式 `SKIPPED_EMPTY_LEDGER` 计数 |

对照结论：**已具备**的是持久化底座（14 项 PROVIDED）；**真实缺口**是决策层到 SQL / 请求出口的接线；**不可在本端修复**是多端收敛同步平面与真机断电夹具。没有为凑 9 分而把「不适合」项包装成已实现。

## 4. 调研七项落地清单逐条结论

| 项 | 本轮落地 | 未做 / 不虚报 |
|---|---|---|
| P0-1 顺序判定写入前置 | `SessionWriteGate`：10,000 例写入语料、碰撞 214 例变红、`INSERT_WITH_SEQUENCE_ID` / `UPSERT_IN_PLACE` 动作、共享全序诊断 | **DAO 未 rewired**：`ChatDao.insertMessage` 仍 REPLACE、`nextSortOrder()` 仍 MAX+1；v15 `sequence_id` 未加 |
| P0-2 出口重建门 | `SessionRequestReconstructionGate`：1,000 例、96 例前缀 desync、33 例空账本显式跳过、38 例 size gate 显式跳过、`blocks_request=false` | **未接 `provider.buildRequest`**；仅在主循环输出审计行，不阻断请求 |
| P1-3 WAL / fsync 协议 | `SessionDurabilityPlan`：7 步协议、temp→force→rename 顺序、1,000 写序列 20 例故意违约变红、framework-owned 判定 | `AppDatabase` 未启用框架 WAL、六处 temp+rename 未补 force、`BackupJsonlWriter.rollover()` 仍普通覆盖写 |
| P1-4 前缀 fork 血缘 | `SessionForkLineage`：1,000 例、274 例接受、140 越界、576 开轮次拒绝、10 父缺失、`seed_length` 与投影尺寸关系校验 | `SessionForkManager.duplicateSession()` 仍全量复制、不写 `parent_session_id` / `seed_length` |
| P2-5 保留归档 | `SessionRetentionPolicy`：1,000 会话、251 保护 / 263 保留 / 429 归档 / 57 裁剪候选、0 例受保护会话被裁、`VACUUM` 周期 | 纯决策层，`executes_here=false`；执行挂板块 17 后台服务，**本轮未删任何数据** |
| P3-6 多端载体 | `SessionReplicaCarrier`：1,000 例三律全成立、867 例并发检测、250 例未知根字段前向兼容 | 无同步平面、无副本身份、无投递路径；`does_not_claim_convergence=true` |
| P3-7 契约校准 | `SessionContractCalibration`：5 处偏乐观描述逐条登记；其中 4 项映射到既有 44 门禁，JSONL 分片普通覆盖写是既有契约无门禁名的新发现（`jsonl_shard_overwrite_gap`），显式证据驱动 `PROMOTED` 状态 | 既有 `SessionSurfaceContract` 的 `board13-1` 未改写，校准是并列记录而非偷偷改分 |

## 5. 第九次「零关联字段」

板块 5 的 `sandbox_exec` 重叠 2/28，板块 6–12 依次为 0，板块 13 的九条新证据行仍是 0。`SessionAuditBridge` **委托**板块 12 `AccountAuditBridge`（→ 11 → 10 → 6），不造第九个桥；幂等 `attach()` 一次补齐 6 个链字段，1,000 行双向唯一反查、去掉 `chain_seq` 的 mutation 变红、重叠 0→6、`message_text_in_audit=false`、`session_sql_executed=false`。

## 6. 质量确认

| 项 | 结果 |
|---|---|
| `audit-sources.py --strict` | `strict rules failing: none` |
| `check-cli-assets.py` | `ok (23 python module(s), 39 wrapper(s))` |
| `verify_i18n_coverage.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_security_toolchain.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_share_clipdata.py` | `RESULT PASS (report only, 0 drift(s))` |
| 括号词法扫描 | 14 个新增 / 改动 Kotlin 文件未闭合括号 0 |
| 本地等价复算 | 六个语料与三情景数值逐项复算通过（写入门禁 8,382 插入 / 214 碰撞 / 1 例不一致诊断；重建 929 已检查 / 96 前缀 desync；持久化 980/20；fork 274/140/576/10；保留 251/263/429/57；载体 1000/250；评分 8.85 / 4.35 / 8.80 / 9.634 / 0.682） |
| 代码提交 `7607fbb1a686` 的 `build` | `48962406597` failure：8 个测试文件嵌套枚举实例访问编译红（仅 unit-tests / evals） |
| 修正轮 1 `1b7b7b0ba4c7` 的 `build` | `48963075784` failure：残留 `O.State` / `O.VectorClock` 两处编译红 |
| 修正轮 2 `0ae906b1b9b2` 的 `build` | `48963802155` failure：编译过，5 处测试断言口径错误 |
| 修正轮 3 `e2170e598926` 的 `build` | `48965113842` failure：仅剩 1 处板块 12 位置假设错误的接线断言 |
| 修正轮 4 `a1fa6181a602` 的 `build` | `48966006946` **success**：assemble / 全量 unit-tests（含 98 例新增）/ evals / audit / device-smoke 全绿，guest / protocol / gitleaks 全绿 |
| 文档回填提交 `4e2036c90bff` 的 `build` | `48967183600` **success**（纯文档提交，六个作业全绿） |

本地无 Android 工具链与 kotlinc，未在本地执行 Gradle；编译、全量单测（含 98 例新增）、guest 契约套件、源码门禁、16 KB ELF 校验与 API 33 模拟器冒烟由 Actions 覆盖，不以本地静态检查冒充构建通过。

## 7. 与相邻板块的边界

板块 10（记忆）只共用审计桥接约定；板块 14（UI 与流式渲染）的 saved-state 恢复、板块 17（后台服务与通知）的保留策略执行触发、板块 18（备份与迁移）的 JSONL 分片写与 WAL checkpoint、板块 20（诊断）的证据行收口、板块 21（配置系统）的策略阈值配置，本板块**只写接线关系，不越界实现**。板块 12 的八条证据行与 `board12-1` 契约未改。

## 8. 未做、不虚报

v15 Room 迁移（加 `sequence_id` / `session_events` / 血缘列）、DAO 从 REPLACE 改 `@Upsert`、`provider.buildRequest` 运行时断言接线、框架级 WAL 启用、六处 temp+rename 补 force、JSONL 分片原子 rollover、`SessionForkManager` 前缀复制、保留策略的后台执行、真机断电 / Doze / 进程死亡回放、Room instrumented 迁移测试、多端同步平面——逐条见 `EXCEPTIONS.md` DD 段，均未宣称完成。
