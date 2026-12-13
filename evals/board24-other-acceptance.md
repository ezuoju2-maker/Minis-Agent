# 其他板块（补漏 + 新增）全量重走验收（板块 24 / board24-2）

**首行限定**：本板块的「9.0+」只能是**全证据原始分**意义上的内部诊断，对外可声明分受 `CAP_NO_EVIDENCE=8.9` 封顶为 **8.90 < 9.0**，不得对外写「达到 9.0」。这是用户「无法举证不算达标」与板块 17–23 证据纪律的直接应用。板块 24 是最后一个板块，同时承担两类任务：补入 1–23 板块表遗漏的板块（24-A～24-G），以及经全球深度调研主动新增可集成板块（24-H～24-K）；两类均按六步闭环，组织为「板块 24 一次六步、11 子项逐条举证」。

**本板块边界**：`SecuritySurfaceContract`（`board24-1`，33 Gap / 25-2-6 / 55 gates / 48 工具 / 16 域）是 shipped 面，本轮只登记保真、**一字未改**；落盘/聚合/SLO 归 20，配置归 21，国际化归 22，分享归 23；收尾 A（去 AI 味与冗余）、B（全源扫描修复）、C（Release 构建分发）、D（停止）**只做清单交接、不提前执行**。全程不引入 root / 上架分发 / 云端服务依赖，未删除任何文件。

## 1. 结论摘要

| 口径 | 原始分 | 可声明分 | `CAP_NO_EVIDENCE` | 达标 |
|---|---:|---:|---|---|
| 盘点情景（调研第一步） | 7.594 | **7.59** | 未触发 | 否 |
| **闭环情景（板块 8–23 同规则，11 维全有可复跑举证件）** | **9.533** | **8.90** | **已触发**（9.533 > 8.9） | **否** |

按「无法举证不算达标」，**对外可声明分以 8.90 为准**，`claim_9_pass=false`、`strict_claim_9_pass=false`；这是**第十二个**连可声明上限不足 9.0 的板块（13–23 之后），登记 `EXCEPTIONS.md` OO 段。归一化对照 9.587（剔除 D8+D11 后 88 权重）标 `renormalised_not_claimed=true`，有设备基线推演 9.577 未实测、不采信，保守折算 8.563 仅推演。

- **第七种、同类但成因不同**：19 盘点未触封顶/闭环触封顶；20 盘点贴 8.5 短板线；21 盘点远低于短板线且能力表达层未建；22 盘点远低于短板线 + 闭环触封顶 + 双设备受限维；23 盘点已过短板线但多维短板更深 + 双设备受限；24 是「盘点远低于短板线（7.594）+ 闭环触封顶 + D4/D5/D9 是**能力对象本身未建**（非仅缺证据）+ D2 独有『不许改 shipped 契约』反向约束」。提分路径不是补证据而是先建 24-H～24-K 与 `Board24AuditBridge` 的表达层，再补 mutation 与设备举证件。
- 硬顶：D7（10 权重，资源预算/全局取消，真实耗电需 Battery Historian）、D8（8 权重，能力协商，Doze 白名单/精确闹钟/AF_PACKET 平台硬顶）、D11（4 权重，设备级验收证据）为设备受限；`platform_hard_ceiling=true`、`no_device_ceiling=true`、`MEASURED@DEVICE=0`。
- `cap_reasons` 含 `NO_DEVICE_BASELINE`、`NEW_SURFACES_REQUIRE_BUILD_NOT_EVIDENCE_ONLY`、`SHIPPED_CONTRACT_FREEZE_CONSTRAINT`、`NO_WORKFLOW_AUTO_MUTATION_STEP`、`NO_DEVICE_ASR_WAKELOCK_DOZE_ANR`、`HOT_PATH_INSTALLATION_ABSENT`、`DOC_ARTIFACTS_MISSING`。

## 2. 十一维评分表（可复算）

权重合计 100，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**。第一步调研 CSV 见 `data_board24_score.csv`（13 列固定表头，与板块 19–23 同构；DIM 行贡献 = 权重 × 维分 / 100），仓库内精简版见 `docs/research/board24-other-2026-12-full-recheck.md`。

| 维度 | 权重 | 现状（盘点） | 全证据上限（无设备） | 中值推演 | 有设备推演 | ceiling_type |
|---|---:|---:|---:|---:|---:|---|
| D1 补漏全仓逐包盘点与三切分交叉校验 | 9 | 8.9 | 9.9 | 9.40 | 9.9 | EVIDENCE_FILLABLE |
| D2 shipped 网安工具链契约保真与不改写 | 11 | 9.3 | 9.8 | 9.55 | 9.8 | EVIDENCE_FILLABLE |
| D3 新增板块选型与不重复/不越界论证 | 11 | 8.2 | 9.6 | 8.90 | 9.6 | EVIDENCE_FILLABLE |
| D4 Replay/GoldenTrace 评测回放判定面 | 12 | 6.8 | 9.6 | 8.20 | 9.6 | EVIDENCE_FILLABLE |
| D5 Response 缓存复用与投毒/失效治理 | 10 | 6.5 | 9.5 | 8.00 | 9.5 | EVIDENCE_FILLABLE |
| D6 结构化输出校验与有界自修复 | 10 | 7.4 | 9.5 | 8.45 | 9.5 | EVIDENCE_FILLABLE |
| D7 能耗/唤醒/磁盘预算与全局取消回收 | 10 | 7.2 | 9.2 | 8.20 | 9.4 | **HARD_NO_DEVICE** |
| D8 能力协商与降级（非root/Doze/FGS） | 8 | 8.4 | 9.0 | 8.70 | 9.3 | **HARD_PLATFORM_AND_NO_DEVICE** |
| D9 第二十次零关联字段桥接（委托 23） | 8 | 6.9 | 9.6 | 8.25 | 9.6 | EVIDENCE_FILLABLE |
| D10 契约真值、门禁可失败性与 mutation | 7 | 6.6 | 9.6 | 8.10 | 9.6 | EVIDENCE_FILLABLE |
| D11 板块24文档真值与设备级验收举证件 | 4 | 6.4 | 9.4 | 7.90 | 9.4 | **HARD_NO_DEVICE** |
| 合计 | 100 | **7.594** | **9.533** | **8.563** | **9.577** | — |

| 视图 | 数值 | 说明 |
|---|---:|---|
| 盘点原始分 | 7.594 | 调研第一步结论，cap 未触发，可声明 7.59，最低维 D11 6.4 |
| **闭环主口径 `weighted_all_11`** | **9.533** | 11 维全有可复跑举证件，非可声明分 |
| **证据纪律封顶后可声明分** | **8.90** | **< 9.0，未达标** |
| 主体分（D4/D5/D6/D7，42 权重） | 9.457 | 四个新增面 |
| 归一化对照视图 | 9.587 | /88 口径，`renormalised_not_claimed=true` |
| 能力达成率 | 0.889 | 32 / 36 |
| 有设备基线推演 | 9.577 | **未实测、不采信**；封顶后仍只能声明 8.90 |

`Board24Scorecard.line()` 一行输出全部视图、四条 note 与 `cap_reasons`；即使 `deviceBaseline=true` 的推演视图 9.577，封顶 8.9 与其余 cap reasons 仍让严格视图保持 false。

## 3. 独立复核纠错（不沿用调研初稿）

1. **初稿权重和 98 被断言拦截**：调研第一步记录「初稿曾为 8/10/10/12/10/10/10/8/8/8/4 = 98 却写合计 100，被写 CSV 前的 `assert weight_sum == 100` 拦截并改为上表（D1 +1、D2 +1、D10 −1）」，与板块 22 教训同源。第二步独立复算 CSV：11 维权重和恰为 100，四个 contribution 列逐行 `权重×维分/100` 全部一致（9.533 / 7.594 / 8.5635 / 9.577），归一化 9.5875 与分母 88 口径一致。
2. **行数口径漂移 2 行**：报告 `MAIN_KT_LINES_REPORTED=291843`，本轮用 `sum(splitlines)` 实测 **291845**（同为 1192 个 `.kt`、44 个顶层包、47 个单元）。按板块 17–23 惯例并列记录在 `Board24TruthSnapshot`（`scope=LINES`，`291843/291845`），**不改写 shipped 契约**。
3. **`ResourceBudgetLedger` 初稿恒真门禁已修**：第一版 `lastReverseOrder = ... || true` 是恒真式；改为先取 `expected = order.reversed().filter { it != failOn }`，再与实际成功释放序列 `done` 比较，注入「释放失败」用例可真变红。
4. **契约与 shipped 面复核成立**：三法交叉校验 `SecuritySurfaceContract` 33 Gap 同名同序、25/2/6、55 gates、48=25+15+8、16 域，主循环板块 24 段 9 条 `AppLogger.info` 与 5377 行 `buildFallbackProviders` 边界完好；`Board24SurfaceContract` 自定义 36 项 `Gap` 枚举、33 行 `GAPS` 前 33 项同名同序、3 项「未登记 = ABSENT」，`counts()` 得 31/2/3。**无板块 21/22 式缺行或权重误判**，不实施补行/调权重。

## 4. 补漏类 24-A～24-G 逐项结论

全仓逐包盘点：44 顶层包 + 3 根文件 = 47 单元，1192 个 `.kt`；34 个已被 1–23 覆盖（有契约三件套 + `Board NN` 测试 + acceptance），7 个需补入，4 个仅配置，2 个属收尾清理面，**0 个真孤儿**。`evals/` 实有 24 份 acceptance + README，缺口正落在 11 个子项。

| 子项 | 覆盖包 | 本轮落地（纯 JVM 判定对象） | 可失败测试 | 未做 / 不虚报 |
|---|---|---|---|---|
| 24-A 语音与能力协商 | speech(42) | `SpeechCapabilityNegotiator`（**108 组合降级真值表（3×4×3×3）**、四态含 NEEDS_EVIDENCE）、`ReleaseLedger`（onError 归零） | 离线包缺失+网络受限必 BLOCK；UNKNOWN 不得 ALLOWED；重入释放归零 | 未接真实 `SpeechRecognizer`/TTS；`CapabilityNegotiator` 汇总标 PARTIAL |
| 24-B 数据面非会话资产 | data 非 session + util | `DataAssetRetentionPolicy`（明文 env 拒存、挂载白名单、256KB 预算、`..` DENY、前缀形近 COPY_TO_CACHE） | 明文 env 不得落盘；遍历 DENY；预算越界 | 无磁盘写入；Keystore 失效回放标设备项 |
| 24-C 卸载与闹钟续跑 | offload(14) | `OffloadDegradePolicy`（无 Shizuku 必 DEGRADE、UNKNOWN 为 NEEDS_EVIDENCE）、`AlarmRearmLedger`（幂等） | 重复重设不增计数 | 未调度真实闹钟、未引入 Shizuku 新用法 |
| 24-D 调试入口与工具结果呈现 | debug(16) + 路由尾部 | `DebugSurfaceGate`（release 全 DENY、零字段）、`redactFailedResult`（只输出计数/verdict） | release 态 5 种 RPC 全拒；失败结果不回显 payload | 未安装 debug RPC 到生产 |
| 24-E 入站与本地信任 | webapp/deeplink/preview | `TrustOriginPolicy`（https/asset 信任、custom scheme BLOCK、UNKNOWN NEEDS_EVIDENCE）、shortcut 目标校验 | 非 https 且非 asset 必 BLOCK；原始 URL 不得作 shortcut | 不创建 WebView 实例 |
| 24-F 弱引用微工具 | terminal/shared/power/usage | `UrlMarkerPolicy`（scheme 白名单、分段边界、计量单位） | 未知 scheme 拒绝；单位漂移即红 | 不改既有工具类 |
| 24-G 收尾 A/B 候选登记 | util 等 | `CleanupCandidateLedger`（5 项带引用计数、只读、0 真孤儿） | 0 引用且 WRAPUP_B 候选触发 invariant | **不执行收尾 A/B 的删改**，只交清单 |

## 5. 新增类 24-H～24-K 逐项结论

全球调研依据：agent harness 与 eval harness 分离、黄金轨迹含跨多次调用的推理链与带参工具调用、回放只在 REPLAY 模式挂门禁（C 级只释动机）；缓存键须含系统提示/工具定义/温度、投毒与陈旧策略失效、至多一次有界修复、结构化并发的取消级联（A 级官方协程文档）。厂商自报数字不进评分基线。

| 提案 | 本轮落地 | 可失败测试 | 量化举证件 | 未做 / 不虚报 |
|---|---|---|---|---|
| **24-H P0 可验证回放/黄金轨迹** | `ReplayVerifier`（四槽逐项首个差异索引）、`load()` NDJSON 语料、`ReplayBudget` 有界 | 工具顺序交换/档位/指纹/终态/入参各给自己的 slot；预算越界 BUDGET_EXCEEDED；LIVE 拒绝；空语料不得静默 PASS；重放确定性 | `cases=1, passed=1, failed=5, skipped=0, determinism=identical`，8 例突变 | 不接 live 模式门禁、不接远端 judge、夹具不录用户原文 |
| **24-I P1 响应缓存治理** | `CacheGovernanceGate`（键规范化、digest 完整性、策略版本/TTL 失效、敏感性与 256KB 上限） | 字段顺序稳定、系统提示变一字符即换键、digest 不符 EVICT 并计毒、TTL 边界含等于、凭据形状不落盘 | `cache_hit/miss/poison_rejected/evicted_by_policy/evicted_by_ttl/sensitive_skipped` 六计数和为 8 | 不建 SQL 新表、不缓存带副作用结果、无磁盘写入 |
| **24-J P1 结构化输出与有界自修复** | `OutputCodec`（一层 schema、围栏修复至多 1 次）、`RepairBudget`、`ToolSchema` | 合法 JSON 零修复；围栏修 1 次；缺必填不臆造；二次失败 ASK_USER 不循环；超字节拒绝；未知 tool 名拒绝 | `decode_total/repaired/rejected/ask_user` 四计数 + `max_repair_attempts=1` | 不调 LLM 修复、不做任意深度 schema |
| **24-K P2 资源预算与全局取消** | `ResourceBudgetLedger`（acquire/release/cancelAll、`LeakReport`）、取消逆序传播 | 漏释放 unbalanced=1；重复 release 计数；超并发拒绝；某句柄释放失败其余仍释放且逆序 | `handles_unbalanced/duplicate_releases/over_budget/release_failures` | 不持有真实 WakeLock、不宣称耗电下降（需 Battery Historian） |

**P3 只登记不落地**：端侧 RAG/embedding（模型体积/内存/16KB 对齐需真机且与板块 10 重叠）、UI 自动回归（需稳定 test-id 与真机）、硬件密钥证明/Play Integrity（需云端签名）、在线 LLM-as-Judge（云端依赖）、root/Shizuku 新用法、上架分发逻辑——**不留空壳接口**，与 shipped 网安契约六项 ABSENT 的「fail closed 而非假装可用」姿态一致。

## 6. 质量确认

| 项 | 结果 |
|---|---|
| `audit-sources.py --strict` | `strict rules failing: none` |
| `check-cli-assets.py` | `ok` |
| `verify_board24_other.py --strict` | `RESULT PASS (strict, 0 error(s))`（10/10） |
| `verify_board24_other.py --mutation SELFTEST` | 四注入（删判定对象 / 篡改冻结契约 / 删主循环证据行 / 删验收文档）全 RED，`mutation_red=4/4`，`COMMENT_ONLY_CONTROL` = `CONTROL_PASS` |
| `verify_share_clipdata.py --strict` | `PASS (strict, 0 error(s))`（板块 23 门禁未回归） |
| `verify_i18n_coverage.py --strict` | `PASS (strict, 0 error(s))` |
| 括号禁用串扫描 | 21 个板块 24 新增 Kotlin 文件（17 生产 + 4 测试）未闭合括号 0；**全部 main kt 禁用标识符 0 命中** |
| 本地等价复算 | CSV 13 列固定表头、11 维贡献逐行复算一致（9.533/7.594/8.5635/9.577），权重和 100；归一化 9.587、主体 9.457、达成率 32/36；1,000 行反查、108 组合降级真值表、8 例回放突变、8 例缓存、8 例 codec、6 例资源、1 万 tick 零副作用见 `DELIVERY.md` 板块 24 简报第 7 节 |
| 代码提交 `build` | `49080626573` 全绿（最终代码提交 `beda33f9632f`；首轮 `24745a9a8df` 编译红，修正轮 1 `886037140420` 4 条断言红，修正轮 2 全绿） |
| 文档提交 `build` | `49081562207` 全绿（文档提交 `afdaa54431cf`） |

本地无 Android 工具链与 kotlinc，未在本地执行 Gradle；编译、全量单测（含约 83 例新增）、guest 契约套件、源码门禁、16 KB ELF 校验与 API 33 模拟器冒烟由 Actions 覆盖，不以本地静态检查冒充构建通过。

## 7. 与相邻板块及收尾步骤的边界

主循环只在板块 24 段 5376/5377 之间追加 17 行；工具路由只复用 10508 的 `AGENT_TOOLS` 分档，新增能力若需 agent 可调用须先经 `ToolCallPolicy` 给 ASK。审计只走 `Board24AuditBridge → ShareAuditBridge → … → 6`（`bridge_depth=20`），`CHAIN_FIELD_NAMES` 复用上游、只追加板块 24 字段。日志只走 `AppLogger.info` + 脱敏 NDJSON，`security_boundary:false`。与收尾步骤是「清单交接」而非提前执行：24-G 输出给 A/B，`DistributionSurfaceTest` 禁用词白名单移交 C，D 只在简报签字后。既有 29 份 docs、24 份 acceptance 与 4 个 shipped 网安工具链测试文件只读。

## 8. 未做、不虚报

真机 ASR 准确率/TTS 延迟、Doze 下续跑、唤醒锁与 Battery Historian、`ExitInfo` ANR trace、Keystore 失效行为、跨进程 W3C 传播、回放夹具接入真实 CI 回归、workflow 自动加 selftest 步骤、`CapabilityNegotiator` 汇总上线、11 个判定对象安装进生产热路径、`docs/board24-other.md` 独立文档、`SecuritySurfaceContract` 六项 ABSENT 的平台侧能力、收尾 A/B/C/D——逐条见 `EXCEPTIONS.md` OO 段，均未宣称完成。
