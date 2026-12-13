# 其他板块（补漏 + 新增）全量重走调研（板块 24，2026-12-13）

板块 24 六步闭环第一步「深度调研」的仓库内精简版。完整九章报告与 A/B/C 分级引用清单见交付物 `其他板块全量重走深度调研.md`，评分见 `data_board24_score.csv`。结论只用于本板块，不沿用板块 1–23 的评分数值。

## 一、范围与结构判断

任务书原文：「补入仓库中已有但最初板块表遗漏的板块；并经过全球深度调研与深度思考，新增有价值的新板块集成进软件。两类均严格按第二节闭环执行」。结构判断为「**补漏不做大拆，新增只建纯 JVM 判定层**」：板块 24 已有 shipped 的 `SecuritySurfaceContract`（`board24-1`，33 Gap / 25-2-6 / 55 gates / 48 工具 / 16 域），本轮职责是登记真值、证明未被破坏，而不是重做或改写；补漏的真实缺口是「验收与举证面未建」，不是「实现缺失」，因此每子项只新增对应 `contract/` 判定对象与可失败测试，不动既有实现。新增面只选「纯 JVM 可判定、可在 CI 上可失败、不需要真机就能证明门禁有效」的能力。

**所有权**：补漏判定与新增板块的举证归 24；NDJSON 落盘/聚合/SLO 分母归 20；配置导出归 21；国际化归 22；分享归 23；网络安全工具链 shipped 面归板块 24 但**冻结不改**；收尾 A（去 AI 味与冗余）、B（全源扫描修复）、C（Release 构建分发）、D（停止）只做清单交接，不提前执行。19 清残留须以 `board18-1` 与 `RULE_FILES=2` 为白名单，本板块不碰。

## 二、盘点逐包命中清单

扫描口径：关键词大小写不敏感，覆盖 `app/src/main/java/com/openminis/app/**/*.kt`、`docs/`、`evals/`、`scripts/`、Manifest 与 gradle；排除 build/.gradle/.git；三切分法（目录枚举、文件 glob、逐行计数）交叉校验。

**实测**：44 个顶层包 + 3 个根文件 = **47 单元**、**1192 个 `.kt`**；报告行数 291843、本轮复核实测 **291845**（口径差 2，已并列记录）；`evals/` 24 份 acceptance + README；`docs/` 29 份。判定结果：**34 已覆盖**（有契约三件套 + `Board NN` 测试 + acceptance，如 account/quota/auth→12、data/session→06、crash/diagnostics/observability→20、github/cloudflare→12 点名连接器）、**7 需补入**（24-A 语音与能力协商、24-B 数据面非会话资产、24-C 卸载与闹钟续跑、24-D 调试入口与工具结果、24-E 入站与本地信任、24-F 弱引用微工具、24-G 收尾 A/B 候选登记）、4 仅配置、2 属收尾清理面、**0 个真孤儿文件**（判定标准：除自身外全仓 0 引用且无 manifest 声明）。因此「补漏」不包含删文件，收尾 B 的全源扫描预期主要产出 keep rule、依赖与注释类候选。

24-G 不是执行收尾 A/B，而是把「哪些东西该留给收尾 A/B」变成可举证清单（每项含路径、引用计数、理由），真正删改由收尾步骤执行。逐包 verdict、实测文件数/行数与处置建议见完整报告第三章。

## 三、shipped 面保真与独立纠错

`ChatViewModel.kt` 板块 24 段实测为注释 3 行 + 9 条 `AppLogger.info`（`SecuritySurfaceContract.line()`、`SecurityToolCatalog.audit()`、`SecurityToolGateway.deniedSample().line`、`secGateway.audit()`、`engineSample().line`、`secEngine.audit()`、`secDefinitions` 内联 NDJSON），下一条语句 5377 行是 `val fallbackProviders = buildFallbackProviders(...)`；工具路由在 10508 行优先分档。契约三切分对账：33 Gap 同名同序、25/2/6、55 gates 去重一致、48=25+15+8、16 域、13 authorizedOnly。六项 ABSENT（`REAL_NMAP_SQLMAP_EXECUTION`、`ANDROID_KERNEL_PACKET_CAPTURE`、`LIVE_THREAT_INTEL_FEED`、`MALWARE_SANDBOX_DETONATION`、`HARDWARE_BACKED_KEY_ATTESTATION`、`REAL_DEVICE_PENTEST_VALIDATION`）与两项 PARTIAL 维持不动——统一返回 `NEEDS_BACKEND` 而非假成功，是新增提案必须继承的姿态。

**独立复核纠正初稿四处**：① 权重初稿 98 却写「合计 100」，被 `assert weight_sum == 100` 拦截，定稿 9/11/11/12/10/10/10/8/8/7/4 = 100；② 行数 291843 对实测 291845，按惯例并列记录、不改写 shipped 契约；③ `ResourceBudgetLedger` 初稿 `... || true` 是恒真门禁，改为真实逆序序列比较；④ 归一化视图分母/分子口径统一为 8.437/88，避免板块 22 的错口径。**契约复核成立、无板块 21/22 式缺行或权重误判**，故不实施补行或调权重。

## 四、官方与行业对标

- **后台与能力协商**（A）：WorkManager/AlarmManager/FGS/Doze/App Standby、精确闹钟权限、结构化并发的取消级联与 `NonCancellable` 只包挂起式释放；本仓 `AgentJobRegistry`（06）、`PowerOptimizationManager` 与 `ProviderDegradationPlan` 局部正确，缺统一 `CapabilityNegotiator` 与跨资源账本。
- **语音**（A）：`SpeechRecognizer`/`TextToSpeech`/`RecognitionService` 在非 root Android 13 可用，但离线包缺失时不得静默走云；本仓 speech 42 文件 7194 行，缺 108 组合降级真值表（3×4×3×3）与重入释放账本；P2 `CapabilityNegotiator` 的 16 组合汇总表仍标 PARTIAL 未落地。
- **数据层**（A）：Room/SQLite WAL 与迁移、`EncryptedSharedPreferences`/Keystore；本仓 data 109 文件 18615 行，明文 env 凭据落盘、挂载白名单与尺寸上限未统一判定。
- **网络/入站**（A）：`NetworkCallback`/ConnectivityManager、`WebViewAssetLoader`、App Links/Deep Links、`<queries>` 包可见性；本仓 webapp/deeplink/preview 缺统一 origin 信任判定。
- **评测与缓存**（C 只释动机）：agent harness 与 eval harness 分离、黄金轨迹含工具名与入参顺序、回放只在 REPLAY 模式挂门禁；缓存键须含系统提示/工具定义/温度，投毒与陈旧策略是主流失败模式；结构化输出至多一次有界修复，禁止无限自修复。C 级与厂商自报数字不进评分基线。
- **反面案例**：磁盘缓存投毒、Room 迁移丢数据、Deep Link 劫持、唤醒锁泄漏、崩溃循环、日志带 PII、keep rule 过宽、16KB 对齐失败、门禁恒真、CSV 列错位或权重和不为 100、归一化剔除低分维抬分、审计行缺 `chain_seq`（板块 5–23 连续十九次）、全仓文本扫描误伤新增类、「补入板块」被当成已覆盖而漏做六步、「新增板块」被做成空壳接口。

## 五、新增四提案与不适合清单

| 优先级 | 提案 | 与本仓 gap | 落地形态 |
|---|---|---|---|
| P0 | 24-H 可验证回放与回归门禁 | `RunTrace`/`SecurityReplayLedger` 是底座，无跨板块 `ReplayVerifier` 与轨迹指纹 | 纯 JVM 四槽比对 + NDJSON 语料 + 有界预算 |
| P1 | 24-I 响应缓存与失效/投毒治理 | `EnhancedCachePrefs`/`CacheBreakpointPlanner` 已有命中语义，缺键规范化/完整性/策略失效/敏感性四门禁 | 单对象六计数 NDJSON |
| P1 | 24-J 结构化输出与有界自修复 | `BoundedOutputAccumulator`/ToolPairing 底座齐备，缺统一 codec 与 `maxAttempts=1` | 一层 schema、至多一次围栏修复 |
| P2 | 24-K 资源预算与全局取消回收 | `AgentJobRegistry` 管任务不管资源，缺跨资源 `LeakReport` | 句柄账本 + 逆序取消传播 |

**P3 明确不落地**：端侧 RAG/embedding（模型体积/内存/16KB 对齐需真机，与板块 10 重叠）、UI 自动化回归（需稳定 test-id 与真机）、硬件密钥证明/Play Integrity（需云端签名）、在线 LLM-as-Judge（云端依赖）、root/Shizuku 新用法、上架分发逻辑（板块 19 已删上游）。任何「先留个 interface 以后接」的空壳一律不做。

## 六、评分与双口径

沿用板块 8–23 约定：11 维权重 100，加权分 = `Σ(权重 × 维分)/100`，**不归一化**；辅口径 `CAP_NO_EVIDENCE=8.9`；常量复用板块 5 `RuntimeScorecard`。

| 维度 | 权重 | 现状 | 全证据上限（无设备） | ceiling_type |
|---|---:|---:|---:|---|
| D1 补漏全仓逐包盘点与三切分 | 9 | 8.9 | 9.9 | EVIDENCE_FILLABLE |
| D2 shipped 网安契约保真与不改写 | 11 | 9.3 | 9.8 | EVIDENCE_FILLABLE |
| D3 新增板块选型与不重复/不越界 | 11 | 8.2 | 9.6 | EVIDENCE_FILLABLE |
| D4 Replay/GoldenTrace 判定面 | 12 | 6.8 | 9.6 | EVIDENCE_FILLABLE |
| D5 Response 缓存治理 | 10 | 6.5 | 9.5 | EVIDENCE_FILLABLE |
| D6 结构化输出与有界自修复 | 10 | 7.4 | 9.5 | EVIDENCE_FILLABLE |
| D7 资源预算与全局取消 | 10 | 7.2 | 9.2 | **HARD_NO_DEVICE** |
| D8 能力协商与降级 | 8 | 8.4 | 9.0 | **HARD_PLATFORM_AND_NO_DEVICE** |
| D9 第二十次零关联字段桥接 | 8 | 6.9 | 9.6 | EVIDENCE_FILLABLE |
| D10 契约真值与 CI mutation | 7 | 6.6 | 9.6 | EVIDENCE_FILLABLE |
| D11 文档真值与设备级验收 | 4 | 6.4 | 9.4 | **HARD_NO_DEVICE** |

盘点原始 **7.594**（cap 未触发、可声明 7.59，远低于 `SHORTBOARD_MIN=8.5`，最低维 D11 6.4）；闭环全证据原始 **9.533**（cap 已触发、**对外可声明 8.90 < 9.0**）；中值推演 8.563、有设备推演 9.577（未实测不采信）、归一化对照 9.587（剔除 D8+D11 后 88 权重）标 `renormalised_not_claimed=true`。能力达成率 0.889（32/36），主体 D4/D5/D6/D7 共 42 权重全证据 9.457。

**双口径并列、不擅自统一**：调研第一步的 7.594 是盘点情景；闭环后按板块 8–23 同规则补齐 11 维可复跑举证件，原始分升到 9.533，但 `MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE` 触发，对外可声明分固定 8.90。故 `claim_9_pass=false`、`strict_claim_9_pass=false`，**第十二个可声明上限不足 9.0 的板块**，`platform_hard_ceiling=true`、`no_device_ceiling=true`。**第七种成因**：与 22 相似在「盘点远低于短板线 + 闭环触封顶 + 多设备受限维」，不同在 24 的 D4/D5/D9 是**能力对象本身尚不存在**而非证据缺失，且 D2 是「已有 shipped 必须保真」的反向约束。不通过归一化剔除 D8/D11 掩盖低分；若第三步只写文档不建判定对象，全证据上限会回落到 8.6 一带，连封顶都触发不了。

CSV 为 13 列固定表头（与板 19–23 同构），`D*` 行贡献可用 `权重 × 维分 / 100` 复算，设备情景仅一个定稿值 9.577，SCENARIO 无草稿数字。

## 七、六步映射与接线关系

两类任务共用同一套六步，组织为「板块 24 一次六步、11 子项逐条举证」：第一步本报告逐包 verdict 与全球实践；第二步复核计数 + 锁定 shipped 快照 + 建 `Board24SurfaceContract` Gap 表；第三步只新增 `board24/contract/*.kt`、测试文件、两份文档与一个 CI 脚本；第四步 11 维同评分器逐维写依据；第五步可失败测试 + mutation 自证 + 确定性重放；第六步合并为板块 24 总简报，含 P3 决策记录。任何子项若只有「源码级确认」而无可失败测试，对应维按上限 8.4 以下计，不进 9.0 举证。

接线原则是「只追加、不移动、不平行」：主循环只在 5376/5377 之间追加 17 行；工具路由只复用 10508 分档；审计只走 `Board24AuditBridge → ShareAuditBridge → … → 6`（`bridge_depth=20`），不造平行桥；日志 `security_boundary:false` 且不落文本/URI/路径/key。引用分三级：A 为官方规范与标准原文，B 为仓库内一手源码/测试/脚本（唯一评分依据），C 为行业实践与反面案例转述（只释动机）。**举证状态四分**：源码级确认（47 单元、契约三件套、9 行接线）；测试覆盖（约 83 例新增，第一步未跑 Gradle）；需设备验证（ASR/唤醒锁/Doze/ANR/Keystore）；未做/不虚报（`MEASURED@DEVICE=0`、无设备指纹、判定对象未安装进生产、收尾 A/B/C/D 未执行）。第一步未改仓库任何文件。
