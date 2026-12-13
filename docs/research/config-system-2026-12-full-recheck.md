# 配置系统全量重走调研（板块 21，2026-12-13）

板块 21 六步闭环第一步「深度调研」的仓库内精简版。完整十章报告与 A/B/C 分级引用清单见交付物 `配置系统全量重走深度调研.md`，机器可读评分见 `data_board21_score.csv`。结论只用于本板块，不沿用板块 1–20 的评分数值。

## 一、范围与结构判断

范围：Android 存储原语（`apply`/`commit`、DataStore、`EncryptedSharedPreferences` 弃用路）、原子写与备份/Doze/LMK 下的配置存活、分层优先级与热更新一致性、**大型与超大型任务的分级预算**（用户主线）、配置漂移/迁移/回滚、密钥脱敏与 CI 门禁、反面案例与失败模式。结构判断为「**不做大拆，补齐运行期一致性与预算的表达层**」：`board21-1` 30 项契约、四对象、`docs/config.md` 与 `ConfigurationSurfaceWiringTest` 已构成静态配置面主体，本轮不新增 receiver/uploader/云端配置 SDK/新依赖/Compose 配置页。

**所有权**：配置真源、优先级链、完整性/回滚与大型任务预算的**判定与举证**归 21；NDJSON 落盘/聚合/轮转与 trace/span 关联归 20（`DiagnosticsAuditBridge` 委托链）；SLO 分母归 20 的 `SloDenominatorModel`；资源覆盖与 locale-config 归 22；配置导出与备份迁移归 23；补漏归 24；去 AI 味与措辞归收尾 A；Release 配置基线归收尾 C。19 清残留须以 `board18-1` 与 `RULE_FILES=2` 为白名单，本板块不碰。

## 二、盘点逐文件命中清单

关键词大小写不敏感，覆盖 config 33 文件、SharedPreferences 74 文件逐域归属、17 个 config 测试文件 / 202 个 `@Test`、`app/src/main/assets/` 抽样、`scripts/`、`.github/workflows/`、`app/build.gradle.kts`、`AndroidManifest.xml`、`docs/` 与 `evals/`、`CHANGELOG.md`；排除 build/.gradle/.git，白名单为既有契约与历史叙述。

**结论：`确属残留无引用 0 条，删除登记 0 条`**；禁用标识符全 main kt 零命中。`docs/config.md` 166 行与常量一致且被 `ConfigurationSurfaceWiringTest` 锁定，`evals/` 无 config-acceptance、CHANGELOG 无 board21 独立条目（均属「需补」而非「需删」）。`CONFIG_TEST_FILES=14` 对实测 17 个测试文件属审计常量漂移，按板块 17–20 惯例**并列记录、不改写 shipped 契约**。可复算方法与逐类命中数见完整报告第三章。

## 三、契约复核与独立纠错

**调研初稿的「`Gap` 枚举 30 项、`GAPS` 只有 29 行，缺 `ACCUMULATED_BOARD20_CONTRACT`，`counts()` 实返 21/2/6，`WiringTest` 两条断言必红」经独立复核实为误判**：初稿用逐行正则解析多行多条目的枚举块造成漏计。按 `GapFact(` 切段 + 跨行正则双向校验得 `Gap` 枚举 **30** 项、`GAPS` **30** 行**同名同序**、`counts()` = **22/2/6**、`requiredGates()` **52** 条唯一、四文件 `POLICY_VERSION` 全为 `board21-1`；板块 21 段 7 行（1+2+2+2）与相邻段边界完好，`build 49055998497` 全绿与之相符。故 P0-1「补 GAPS 行」**不实施**，未改写 shipped 契约；D10 的 4.2 分维持不抬高，扣分依据更正为审计常量漂移与门禁缺 mutation 举证。**「归一化对照视图 10.000」亦为误算**，剔除 D5+D9 后 82 权重的真实上限为 **9.559**，评分器与 CSV 一致。

**「四 writer 共享一条脱敏路径」属实**：共享边界是 `ConfigBridge.auditSafe/auditNewOf/auditOldOf`，最终委托 `ConfigValue.redactingSecrets()` + `maskScalarSecret()`，4 处 `ConfigAuditEntry(` 全走该边界；但 `SECRET_KEYS` 仅 5 个大小写敏感叶名，`Json.validate()` 空实现。

**用户主线是真正短板**：config 包 11 处 `edit().apply()`、原子写原语 0 处；`SubAgentBudgetPolicy`（60，8–200 turns）、`LoopErrorPolicy`（3 次重试，500→2000ms）、`AgentJobRegistry`（并发 3，上限 32）、`CheckpointLedger`（512 阶段）全是编译期常量，与 `ConfigRegistry` 零交叉引用——大型任务预算不可配置、不可 pin、不可分级；无 epoch/version pin、无 schema 版本与 checksum，config_audit 有 6 个可变面且无哈希链。

## 四、官方与行业对标

- **存储与原子写**（A）：`apply()` 内存先改异步落盘、`commit()` 同步；`AtomicFile`/`FileChannel.force()` 提供崩溃一致；`EncryptedSharedPreferences` 1.1.0 起弃用、`allowBackup=false` + `dataExtractionRules` 限制跨重装存活。本仓 D2 为平台硬顶 9.3。
- **分层优先级**（A）：12-factor 与主流 CLI 的 flag > file > env > local > default，严格未知键。本仓 5 源真实存在但优先级隐式，第 6 源 `ResponseIdleTimeoutSetting` 直读 SP 未收编。
- **Agent 长任务预算**（A/C）：LangGraph checkpointer 的 `recursion_limit` 经 config 传入、`thread_id`/`checkpoint_id` 恢复；行业实践用 Semaphore 限并发、LLM/工具后打 checkpoint、事件流为唯一真相源（厂商自述数字不进基线）。本仓机制实存但配置零参与。
- **热更新与漂移**（A/C）：epoch/version pin、双基线、checksum、有序迁移链含 down、整份回滚；反面案例包括优先级写反吞掉用户覆盖、schema 迁移丢字段、热更中途参数漂移、门禁恒真、归一化抬分、全仓文本扫描误伤。
- **脱敏**（B/板块 4）：后缀/正则启发式 + 显式 allow/deny，`host`/`model`/`name` 不得误删，CI 覆盖门禁可失败。

## 五、评分与双口径

沿用板块 8–20 约定：11 维权重 100，加权分 = `Σ(权重 × 维分)/100`，**不归一化**；辅口径 `CAP_NO_EVIDENCE=8.9`；常量复用板块 5 `RuntimeScorecard`。权重按本板块重心重排（优先级链 D4 与审计脱敏 D6 各 12，原子写 D5、完整性 D7、大型预算 D8 各 10）。

| 维度 | 权重 | 现状 | 全证据上限（无设备） | ceiling_type |
|---|---:|---:|---:|---|
| D1 全仓配置面盘点 | 10 | 9.4 | 10.0 | EVIDENCE_FILLABLE |
| D2 平台存储与备份硬边界 | 10 | 9.3 | 9.3 | **HARD_PLATFORM** |
| D3 配置 Schema 与类型约束 | 10 | 9.6 | 10.0 | EVIDENCE_FILLABLE |
| D4 优先级链与来源可举证 | 12 | 5.0 | 9.6 | EVIDENCE_FILLABLE |
| D5 原子写落盘与进程存活 | 10 | 2.0 | 8.4 | **HARD_NO_DEVICE** |
| D6 审计脱敏与密钥覆盖 | 12 | 8.6 | 9.8 | EVIDENCE_FILLABLE |
| D7 完整性与回滚可验证 | 10 | 3.0 | 9.4 | EVIDENCE_FILLABLE |
| D8 大型任务分级预算可配置 | 10 | 3.5 | 8.4 | **HARD_NO_MODEL** |
| D9 热更新一致性与漂移检测 | 8 | 1.5 | 8.6 | EVIDENCE_FILLABLE |
| D10 契约真值与门禁防恒真 | 5 | 4.2 | 10.0 | EVIDENCE_FILLABLE |
| D11 配置文档真值与验收举证件 | 3 | 6.0 | 10.0 | EVIDENCE_FILLABLE |

盘点原始 **5.822**（cap 未触发、可声明 5.82，**远低于 `SHORTBOARD_MIN=8.5` 共 2.678**）；闭环全证据原始 **9.366**（cap 已触发、**对外可声明 8.90 < 9.0**）；保守折算 5.382、有设备基线推演 9.366（未实测不采信）、归一化对照 9.559（剔除 D5+D9 后 82 权重）标 `renormalised_not_claimed=true`。能力达成率 0.767（23/30）。主体 D1/D2/D3/D6 共 42 权重全证据 9.776。

**双口径并列、不擅自统一**：调研第一步的「5.822 / 5.82」是盘点情景；闭环后按板块 8–20 同规则补齐 11 维可复跑举证件，原始分升到 9.366，但 `MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE` 触发，对外可声明分固定 8.90。故 `claim_9_pass=false`、`strict_claim_9_pass=false`，**第九个可声明上限不足 9.0 的板块**，`platform_hard_ceiling=true`（D2）、`no_device_ceiling=true`（D5/D8）。与前八个板块的差别：19/20 是「已建能力的证据补齐问题」，21 是「能力表达层尚未建、但建的成本可控」，盘点分首次低于 6；不通过归一化剔除 D5/D9 掩盖低分。

CSV 为 13 列固定表头（与板 19/20 同构），`D*` 行贡献可用 `权重 × 维分 / 100` 复算，设备情景仅一个定稿值 9.366，无草稿数字。

## 六、落地与举证状态

P0（11 维评分器、第十七次零关联字段桥接）、P1（五级优先级表、三档预算 + epoch pin、快照/epoch、漂移/迁移/回滚、密钥分类 + CI 门禁）、P2（完整性 verifier、写持久化与审计预算）、三态探针与文档真值的逐条实现与未做项见 `evals/config-acceptance.md` 第 5 节。**调研建议未采纳项**（常量双基线化、注入语料评测、只读 CI 脚本、SQLite 落链、调用点切换、真机 P2）全部如实登记，不写通过。

引用分三级：A 为官方规范与标准原文（主站不可达时取官方中文镜像，标 A-），B 为仓库内一手源码、XML、Manifest、gradle 与测试（唯一评分依据），C 为行业实践与反面案例转述（只解释动机）。厂商自报百分比与博客 benchmark 未进评分基线。

**举证状态四分**：源码级确认可逐行复核；测试覆盖指 202 例既有 `@Test` 与 54 例新增用例的纯 JVM 状态机语义（第一步未在本地实跑 Gradle）；需设备验证包括真机 kill -9 / LMK / Doze 唤醒后配置重载、Keystore 失效路径、小时级任务 epoch 不漂移、`apply()` 丢写窗口；未做/不虚报包括 `MEASURED@DEVICE=0`、无设备指纹、所有新对象均未安装进发布流程、未引入任何新依赖或上传端。

## 七、相邻板块接线关系

板块 20 的十行新证据在前，本板块 shipped 七行 + 十一行新证据紧跟其后、板块 22 之前，顺序即审计顺序；`ConfigAuditBridge` 委托 `DiagnosticsAuditBridge`（→19→18→…→6），不造平行桥。21 只产出判定与审计行，落盘聚合归 20、`board19_event_emitted` 是 20 的供数计数、配置回滚业务表 config_audit 归 21 但其链化落库由 20 协同、预算调用点归主循环/板块 1、资源 key 归 22、导出脱敏归 23、补漏归 24、Release 配置基线归收尾 C。本板块不越界实现，不改 `app/build.gradle.kts`、Manifest、`board21-1` 契约与任何 shipped 常量，未追加 `docs/config.md`（166 行）与 `docs/observability.md`（294 行）任何文字。
