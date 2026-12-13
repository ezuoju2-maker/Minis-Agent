# 配置系统全量重走验收（板块 21 / board21-2）

**首行限定**：本板块的「9.0+」只能是**全证据原始分**意义上的内部诊断，对外可声明分受 `CAP_NO_EVIDENCE=8.9` 封顶为 **8.90 < 9.0**，不得对外写「达到 9.0」。这是用户「无法举证不算达标」与板块 17–20 证据纪律的直接应用。

既有 `config/contract/` 四对象与 `ConfigurationSurfaceContract`（`board21-1`，30 项能力 = 22 PROVIDED / 2 PARTIAL / 6 ABSENT，52 条派生门禁）、`docs/config.md` 166 行与 `ConfigurationSurfaceWiringTest` 属「已做但从未按六步闭环」，本轮纳入现状盘点，不改写其版本字符串、不虚构「旧 8.xx 分」。

**本板块边界**：20 拥有 NDJSON 落盘/聚合/轮转与 `DiagnosticsAuditBridge` 委托链；21 只产出判定与审计行，桥接委托 20（→19→…→6），不造平行桥。全程**不引入 receiver / uploader / exporter / 云端配置 SDK / 新依赖 / Compose 配置页**，不新增未翻译显示 key、不碰 gradle / Manifest / shipped 常量、`docs/observability.md` 294 行锁与板块 20/22 接线。

## 1. 结论摘要

**两个口径并列、不擅自统一**：

| 口径 | 原始分 | 可声明分 | `CAP_NO_EVIDENCE` | 达标 |
|---|---:|---:|---|---|
| 盘点情景（调研第一步，只有契约与 shipped 对象） | 5.822 | **5.82** | 未触发 | 否 |
| **闭环情景（板块 8–20 同规则，11 维全有可复跑举证件）** | **9.366** | **8.90** | **已触发**（9.366 > 8.9） | **否** |

按用户「无法举证不算达标」，**对外可声明分以 8.90 为准，`claim_9_pass=false`、`strict_claim_9_pass=false`**；这是**第九个**连可声明上限不足 9.0 的板块（13–20 之后），登记 `EXCEPTIONS.md` LL 段。归一化对照视图 9.559（剔除 D5+D9 后 82 权重）标 `renormalised_not_claimed=true`，有设备基线推演 9.366 未实测、不采信。

- **第三种双视图成因**：板块 19 是「盘点 8.356 未触封顶、闭环 9.692 触封顶」，缺口在两块未建能力；板块 20 是「盘点 8.580 贴着 8.5 短板线、闭环 9.702 触封顶」，短板在 SLO 分母与文档真值；**板块 21 是「盘点 5.822 远低于短板线 2.678 分、闭环 9.366 触封顶」**——用户主线（大型/超大型任务预算、热更新一致性、原子写）在 shipped 契约里被登记为 ABSENT/PARTIAL，评分如实计入；闭环上限仍能过 9.0 是因为运行期四维的缺口几乎全部可由纯 JVM 判定层补齐（只有 D5/D8 的最后 1.6 分需设备）。这是唯一盘点分低于 6 的板块，低分是真实状态，不靠归一化掩盖。
- **硬顶分布**：D2（平台存储/备份边界，10 权重，9.3 / 9.3）为 `HARD_PLATFORM` 永久 −0.7；D5（原子写与进程存活，10 权重，2.0 / 8.4）为 `HARD_NO_DEVICE`；D8（大型任务分级预算，10 权重，3.5 / 8.4）为 `HARD_NO_MODEL`；其余八维为 `EVIDENCE_FILLABLE`。全维最低现状 1.5（D9）、全证据最低 8.4（D5/D8）。
- `platform_hard_ceiling=true`、`no_device_ceiling=true`，`MEASURED@DEVICE` 为 0；`PRECEDENCE_IMPLICIT`、`APPLY_ASYNC_NO_FSYNC`、`BUDGET_NOT_CONFIGURABLE`、`HOT_SWAP_NO_EPOCH_PIN`、`DOC_ARTIFACTS_MISSING` 进入 `cap_reasons`。

## 2. 十一维评分表（可复算）

权重合计 100，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**。机器可读版本见调研交付 `data_board21_score.csv`（13 列固定表头，与板块 19/20 同构；DIM 行贡献值 = 权重 × 维分 / 100），仓库内精简版见 `docs/research/config-system-2026-12-full-recheck.md`。

| 维度 | 权重 | 现状（盘点） | 全证据上限（无设备） | 保守折算 | 有设备推演 | ceiling_type |
|---|---:|---:|---:|---:|---:|---|
| D1 全仓配置面盘点与逐文件命中 | 10 | 9.4 | 10.0 | 5.0 | 10.0 | EVIDENCE_FILLABLE |
| D2 平台存储与备份硬边界 | 10 | 9.3 | 9.3 | 9.3 | 9.3 | **HARD_PLATFORM** |
| D3 配置 Schema 与类型约束 | 10 | 9.6 | 10.0 | 9.6 | 10.0 | EVIDENCE_FILLABLE |
| D4 优先级链与来源可举证 | 12 | 5.0 | 9.6 | 5.0 | 9.6 | EVIDENCE_FILLABLE |
| D5 原子写落盘与进程存活 | 10 | 2.0 | 8.4 | 2.0 | 8.4 | **HARD_NO_DEVICE** |
| D6 审计脱敏与密钥覆盖 | 12 | 8.6 | 9.8 | 8.6 | 9.8 | EVIDENCE_FILLABLE |
| D7 完整性与回滚可验证 | 10 | 3.0 | 9.4 | 3.0 | 9.4 | EVIDENCE_FILLABLE |
| D8 大型任务分级预算可配置 | 10 | 3.5 | 8.4 | 3.5 | 8.4 | **HARD_NO_MODEL** |
| D9 热更新一致性与漂移检测 | 8 | 1.5 | 8.6 | 1.5 | 8.6 | EVIDENCE_FILLABLE |
| D10 契约真值与门禁防恒真 | 5 | 4.2 | 10.0 | 4.2 | 10.0 | EVIDENCE_FILLABLE |
| D11 配置文档真值与验收举证件 | 3 | 6.0 | 10.0 | 6.0 | 10.0 | EVIDENCE_FILLABLE |
| 合计 | 100 | **5.822** | **9.366** | **5.382** | **9.366** | — |

### 视图与 claim 判定

| 视图 | 数值 | 说明 |
|---|---:|---|
| 盘点原始分 | 5.822 | 调研第一步结论，cap 未触发，可声明 5.82 |
| **闭环主口径 `weighted_all_11`** | **9.366** | 11 维全有可复跑举证件，非可声明分 |
| **证据纪律封顶后可声明分** | **8.90** | **< 9.0，未达标**；`MEASURED@DEVICE=0` |
| 主体分（D1/D2/D3/D6，42 权重） | 9.776 | 近满分的静态配置面 |
| 归一化对照视图 | 9.559 | /82 口径（剔除 D5+D9），`renormalised_not_claimed=true` |
| 能力达成率 | 0.767 | 23.0 / 30 |
| 仅声明加权 | 5.822 | 只有契约与 shipped 对象 |
| 保守折算 | 5.382 | 压力参照，不作对外分 |
| 有设备基线推演 | 9.366 | **未实测、不采信**；设备只解锁验证不解锁能力 |

`claim_9_pass` 沿用板块 12–20 规则并显式加一条：**cap 触发后以可声明分裁决**——本板块原始分 9.366 远超 9.0，但可声明 8.90，故两个 claim 均为 false；即使 `deviceBaseline=true`，封顶 8.9 与 `SHORTBOARD:8.4` 仍让严格视图保持 false。`ConfigContractScorecard.line()` 一行输出全部视图、四条 note 与 `cap_reasons`。

## 3. 独立复核纠错（不沿用调研初稿）

调研初稿给出两处计数/算术结论，经现状盘点逐项复算后**不成立**，本轮如实纠正、不据此改 shipped 契约：

1. **「`Gap` 枚举 30 项、`GAPS` 只有 29 行，缺 `ACCUMULATED_BOARD20_CONTRACT`；`counts()` 实返 21/2/6；`WiringTest` 两条断言必红」为误判**。初稿用逐行正则解析多行多条目的枚举块造成漏计；按 `GapFact(` 切段并用跨行正则双向校验：`Gap` 枚举 30 项、`GAPS` 30 行**同名同序**、`counts()` = 22/2/6、`requiredGates()` 52 条唯一、四文件 `POLICY_VERSION` 全为 `board21-1`，`ConfigurationSurfaceWiringTest` 第 20/24/32/142 行断言与板块 20 收口时 `build 49055998497` 全绿一致。`Board21FullRewalkWiringTest` 新增一条锁定该真值，并遍历 `BY_GAP.getValue()` 证明不抛。**P0-1「补 GAPS 行」因此不实施**——这是修真值误判，不是改 shipped 策略；D10 的 4.2 分维持不抬高，但扣分依据更正为「`CONFIG_TEST_FILES=14` 与 17 的审计常量漂移 + 门禁缺 mutation 变红举证」，不再引用不存在的必红断言。
2. **「归一化对照视图 10.000」为误算**。剔除 D5（10 权重）+ D9（8 权重）后 82 权重的实际上限加权 = (936.6 − 84 − 68.8)/82 = **9.559**，并非 10.000（初稿把其余 9 维上限都当成 10）。评分器与 CSV 复算一致，验收以 9.559 为准，仍标 `renormalised_not_claimed=true`。

这是板块 15「计数类断言必须逐项复核实测」与板块 16「CSV 表头语义与数据列一致」教训的直接应用：调研第一步可给出候选结论，第二步必须独立复核后才进入改动清单。

## 4. 与主流同类顶尖实现的逐项对照

| 对照对象 | 顶尖做法 | 本轮位置 |
|---|---|---|
| Android `SharedPreferences` / DataStore | `apply()` 异步落盘、`commit()` 同步、DataStore 事务与迁移 | config 包实测 11 处 `edit().apply()`、原子写原语 0；`ConfigWriteDurabilityPolicy` 给 11 个写入口的判定表 + 写后回读决策，**未切换任何调用点**（主线程 ANR 需真机） |
| `AtomicFile` / fsync | rename + `FileChannel.force()` 崩溃一致 | `ConfigIntegrityVerifier` 只做纯算法链校验；SQLite 落链与 `onUpgrade()` 迁移**未实现**，需板块 20 落盘协同 |
| 分层优先级（12-factor / CLI 约定） | flag > file > env > local > default，严格未知键 | `ConfigSourcePrecedenceTable` 公开五级优先级（CLI_WRITE 50 > ENV_VAR_REFERENCE 40 > ROOM_DB 30 > SHARED_PREFS 20 > BUILTIN_DEFAULT 10）+ 解析轨迹，登记第 6 隐式源 `response_idle_timeout` **只登记不接管写路径**；1,000 例回放证明用户覆盖不被默认值吞 |
| LangGraph checkpointer / Agent 长任务预算 | `recursion_limit` 经 config 传入、`thread_id`/`checkpoint_id` 恢复 | `TaskBudgetPolicy` 三档 SMALL/LARGE/XLARGE、7 字段、复用 `SubAgentBudgetPolicy` 8–200 与 `AgentJobRegistry` 1–32 的夹取，`EpochPin` 保证在途任务不吃热更；**调用点仍在编译期常量**，接线归主循环/板块 1 交接 |
| 配置热更新一致性 | epoch / version pin / 双基线 / 退役引用计数 | `ConfigEpochStore` 不可变快照、5×2 真值表、旧 epoch 有在途任务时拒 retire、5 源对齐判定；`model_only=true`，不动 prefs/Room |
| 漂移/迁移/回滚 | checksum、schema 版本、有序迁移链含 down、整份回滚 | `ConfigDriftVerifier` 三层漂移（结构/值/策略版本，SHA-256 JDK）、4 步迁移链标记 1 个不可逆步、64 条回滚批次幂等重放；`sqlite_migration_deferred=true` |
| 密钥脱敏与 DLP | 后缀/正则启发式 + 显式 allow/deny + CI 覆盖门禁 | `SecretKeyClassifier` 不改 shipped 5 键语义，新增 9 个键名全遮、8 个正常字段（`host`/`model`/`name` 等）**零误删**、5 条启发式各被 mutation 杀死、`ciGate` 可失败；呼应板块 4「精准化判断而非一刀切」 |
| SLO / 审计预算 | 有界行、同 key 合并、drop 计数 | `ConfigWriteDurabilityPolicy.AuditBudget` 1,024 字符单行上限、512 行上限、8 窗口合并；文件轮转仍归板块 20 `LogRetentionGuard` |
| 反面案例 | 优先级写反吞掉用户覆盖、`apply()` 丢写、schema 迁移丢字段、redaction 过宽误删、热更中途参数漂移、门禁恒真、归一化抬分、全仓文本扫描误伤 | 逐条对账见调研报告第十章；归一化视图标 `renormalised_not_claimed=true`；全部新增 main 源码禁用标识符 0 命中 |

C 级竞品转述与厂商自报数字**不进评分基线**。

## 5. 调研清单逐条结论

| 项 | 本轮落地 | 未做 / 不虚报 |
|---|---|---|
| 契约与现状复核 | 30/30 同名同序、22/2/6、52 条门禁、`board21-1` 四处一致；四审计 writer 共享 `ConfigBridge.auditSafe` → `ConfigValue.redactingSecrets()` 属实；板块 21 段 7 行与相邻段边界完好 | `CONFIG_TEST_FILES=14` 对 17 个测试文件、`PREFS_BOOL_FIELDS=17` 待运行期确认，按惯例**并列记录、不改写 shipped 契约**；调研初稿「GAPS 缺行」经复核为误判（第 3 节） |
| P0 评分器 | `ConfigContractScorecard` 11 维可机算，复现 5.822 / 9.366 / 8.90 / 5.382，双 claim 均 false，`cap_reasons` 一行输出 | 不归一化；cap 触发后以可声明分裁决，不拿 9.366 冒充达标 |
| P0 第十七次零关联字段 | `ConfigAuditBridge` **委托** `DiagnosticsAuditBridge`（→19→18→…→6），`bridge_depth=17`、`parallel_bridge_created=false`；10 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红 | 既有 config 证据行尚未收口到唯一桥接入口；`wide 30 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘；**未修改板块 20 的桥** |
| P1 优先级链 | 五级公开表、1,000 例回放、轨迹只含源名与原因不含值、未知路径 fail-closed | `write_path_modified=false`，第 6 源只登记 |
| P1 大型任务预算（用户主线） | 三档 7 字段、硬上限不可被用户覆盖突破、越界 fail-closed、pin 后 200 次热更被忽略、未 pin 回落 100 次、XLARGE 并发不超 `AgentJobRegistry` 32 | `model_only=true`、`loop_call_sites_modified=false`；真正把 turns/并发/退避应用到 `LoopErrorPolicy`/`AgentJobRegistry` 的调用点归主循环/板块 1 交接 |
| P1 快照/epoch | 不可变快照、两次 publish 仍在途任务读原 epoch、retire 拒绝/接受各 1、5×2 真值表全覆盖 | `prefs_or_room_modified=false`，无真机小时级 epoch 稳定性数据 |
| P1 漂移/迁移/回滚 | 三层漂移、断链拒绝、不可逆步标记、回滚幂等 | `sqlite_migration_deferred=true`，不接 SQLite / `onUpgrade()` |
| P1 密钥覆盖 | 9 个新键名全遮、8 个正常字段零误删、5 条启发式 mutation 全杀、ciGate 可失败 | `shipped_key_semantics_modified=false`、`json_payload_validator_modified=false`（`ConfigSchema.Json.validate()` 仍空实现） |
| P2 完整性/持久化/预算 | 5 类链破坏全部变红；11 写入口判定表、1,000 次 ack 回放、审计行有界 | `chain_sinks_config=0`、`call_sites_switched=0`、`main_thread_commit_risk=DEFERRED`、`file_rotation_owned_by_board20=true` |
| 三态探针与文档真值 | 25 项事实、4 项 `null + NO_DEVICE`、1 万 tick 零副作用 + enabled 对照；`ConfigDocsTruth` 三必需产物 + 166 行双基线、`shipped_contract_rewritten=false`、`observability_lock_untouched=true` | `shipped()` 保持调研第一步快照，`readyModel()` 只表达可达成态，不擅自改写判定，故评分器仍含 `DOC_ARTIFACTS_MISSING`；`docs/config.md` 166 行与 `docs/observability.md` 294 行均未追加文字 |
| 调研建议未采纳项 | 如实登记 | P2-3 之外的 P3 `ConfigInjectionCorpus/Eval`、`scripts/verify_board21_config.py`、P0-2 常量双基线化、P3-1 注入语料、P3-3 CI 脚本**均未实现**，不写通过 |

**共同边界**：决策层为纯 JVM 举证，**不新增 receiver/uploader/exporter/云端配置 SDK/新依赖/Compose 配置页**，不改 `app/build.gradle.kts`、`AndroidManifest.xml`、`ConfigurationSurfaceContract`、任何 shipped 常量、CHANGELOG 历史叙述与板块 20/22 接线；所有 NDJSON 均 `security_boundary:false`，不落路径原文、credential、样本、hash 或用户内容；**未删除任何文件**。

## 6. 质量确认

| 项 | 结果 |
|---|---|
| `audit-sources.py --strict` | `strict rules failing: none` |
| `check-cli-assets.py` | `ok (23 python module(s), 39 wrapper(s))` |
| `verify_i18n_coverage.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_security_toolchain.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_share_clipdata.py` | `RESULT PASS (report only, 0 drift(s))` |
| 括号词法扫描 | 22 个板块 21 新增 / 既有 Kotlin 文件未闭合括号 0；全部 main kt 禁用标识符 0 命中 |
| 本地等价复算 | CSV 13 列固定表头、11 维贡献逐行复算一致（9.366/5.822/5.382/9.366）；评分双视图、主体 9.776、归一化 9.559、达成率 23/30；1,000 例优先级回放、200 次 pin 忽略、5×2 epoch 真值表、4 步迁移链、22 例密钥语料、200 行审计链五类破坏、1,000 次 ack 与审计预算、1 万 tick 零副作用见 `DELIVERY.md` 板块 21 简报第 7 节 |
| 代码提交 `build` | `49058997844` 全绿（代码提交 `f3dd455e034a` 一次通过，无修正轮） |
| 文档提交 `build` | `49060172287` 全绿（文档提交 `0b7b0a6540b8`） |

本地无 Android 工具链与 kotlinc，未在本地执行 Gradle；编译、全量单测（含 54 例新增）、guest 契约套件、源码门禁、16 KB ELF 校验与 API 33 模拟器冒烟由 Actions 覆盖，不以本地静态检查冒充构建通过。

## 7. 与相邻板块的边界

板块 20：21 的每条 NDJSON 经 `DiagnosticsAuditBridge` 补零关联字段后进入 20 的落盘/轮转/`AuditRotationLinker`，21 不写文件、不建 Room 表、不算 SLO 分母；`SloDenominatorModel.board19_event_emitted` 是供数计数，21 的「有界审计行」是被计数的事件之一，二者不是同一分母。板块 19：不碰禁用词表、`board18-1` 白名单与 backup/distribution 契约文件。板块 22：消费 `ConfigReadableStrings` 的 key，21 不新增未翻译显示 key。板块 23：导出配置前须过 `ConfigAuditRedactionGuard` / `SecretKeyClassifier`，23 不自建第二套脱敏规则。板块 24：不接手补漏与新增板块事项。收尾 A：只交事实清单与缺文档清单，措辞由 A 统一。收尾 C：Release 是否携带 `CONFIG_SCHEMA_VERSION` / 基线指纹作为 `buildConfigField` 由 C 决定，21 只提供指纹算法与真值，不碰 gradle。config_audit 表本身归 21（配置回滚业务表），但其链化落库与 SQLite 迁移由 20 协同评审，落库时机不早于第四步。主循环板块 20 十行 → 板块 21 shipped 七行 → 十一行新证据 → 板块 22 `I18nSurfaceContract.line(...)`，接线测试锚点已按真实位置锁定。

## 8. 未做、不虚报

真机 kill -9 / LMK / Doze 唤醒后配置重载、Keystore 失效路径、小时级任务 epoch 不漂移、`apply()` 丢写窗口实测、SQLite 哈希链落库与 `onUpgrade()` 迁移、`commit()`/DataStore 切换、主循环预算调用点接线、既有 config 证据行收口、常量双基线化、注入语料评测、只读 CI 脚本、远端配置/云端 SDK、Compose 配置页——逐条见 `EXCEPTIONS.md` LL 段，均未宣称完成。
