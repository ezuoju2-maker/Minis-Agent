# 分享全量重走调研（板块 23，2026-12-13）

板块 23 六步闭环第一步「深度调研」的仓库内精简版。完整十章报告与 A/B/C 分级引用清单见交付物 `分享全量重走深度调研.md`，初稿评分见 `data_board23_score.csv`（含错填单元格，保留为第一步快照），**校准版**见 `data_board23_score_calibrated.csv`。结论只用于本板块，不沿用板块 1–22 的评分数值。

## 一、范围与结构判断

范围：Android `ACTION_SEND` / `ACTION_SEND_MULTIPLE` 与 Chooser/ShareSheet、`ClipData` 与剪贴板精度策略、`FileProvider` 与 `content://` URI、`FLAG_GRANT_READ_URI_PERMISSION` 与授权范围、分区存储 / 照片选择器、入站裁决、provider-path 策略、文本/图片/文件/会话导出、导出格式与脱敏、URI/路径/用户输入审计、intent 劫持与 ClipData 注入、备份/配置/诊断导出边界。结构判断为「**不做大拆，补齐验证层与运行期一致性的表达层**」：`board23-1` 32 项契约、四对象、`docs/sharing.md` 与 `verify_share_clipdata.py` 已构成分享面主体，真实缺口集中在 D3（入站裁决未接热路径）、D7/D9（导出预检与审计桥接）、D10（门禁无 mutation 自证）、D8/D11（设备级回放），均不属「上传/云端能力缺失」，本板块不新增任何 receiver/uploader。

**所有权**：入站唯一入口 `ShareReceiverActivity`、出站唯一入口 `FileSharing.uriFor()` + `attachStream()`、剪贴板唯一入口 `MarkdownClipboard.setClip()`；入口/ClipData 精度/provider-path/导出格式的**判定与举证**归 23；NDJSON 落盘/聚合/轮转、trace/span 关联与 SLO 分母归 20；配置导出与 `ConfigAuditBridge` 归 21；分享文案资源化、结构键不国际化与 `I18nAuditBridge` 归 22；语言行为归 15；Compose 文案渲染归 14；通知侧入口归 17；备份包归 18；补漏与新增板块归 24；去 AI 味与措辞归收尾 A；Release 产物清单由收尾 C 决定。19 清残留须以 `board18-1` 与 `RULE_FILES=2` 为白名单，本板块不碰。

## 二、盘点逐文件命中清单

关键词大小写不敏感，覆盖 `share/contract/` 4 个 shipped 对象、`share/*.kt`、`ui/chat/share/*.kt`、`res/xml/file_provider_paths.xml`、`AndroidManifest.xml`、`scripts/verify_share_clipdata.py`、`docs/sharing.md`（106 行）、`evals/`、`CHANGELOG.md`；排除 build/.gradle/.git，白名单为既有契约与历史叙述。三法交叉校验：枚举体按逗号切分、`GapFact(` 切段、全局正则；`requiredGates()` 字面量去重。

**结论：`确属残留无引用 0 条，删除登记 0 条`**；禁用标识符全 main kt 零命中。`evals/` 无 share-acceptance、CHANGELOG 无 board23 全量重走条目（均属「需补」而非「需删」）。6 组审计常量漂移（`ClipData.newPlainText` 20/16 对 21/17、`CHAT_SHARE_UI_FILES=11` 对 10、`SHARE_MODULE_FILES=19` 对 22、`LogManagementScreen` 行号 502 对 504、测试名「twenty four」对实为 25、`@Test` 0 对 141 源码计数）按板块 17–22 惯例**并列记录、不改写 shipped 契约**。可复算方法与逐类命中数见完整报告第三章。

## 三、契约复核与独立纠错

**契约自洽、无板块 21/22 式缺行或权重误判**：三种切分法交叉校验得 `Gap` 枚举 32 项、`GAPS` 32 行**同名同序**、`counts()` = 25/1/6、`requiredGates()` 54 条唯一、四文件 `POLICY_VERSION` 全为 `board23-1`，`BY_GAP.getValue()` 全枚举可取；初稿 CSV 权重和恰为 100。板块 23 段 7 行与板块 24 段边界完好。故「补 GAPS 行 / 调权重」不实施，未改写 shipped 契约。

**调研初稿三处算术/语义结论经独立复核不成立**：① 初稿 CSV 的 D1 `ceiling_no_device` 错填 **6.0**（应为 10.0，且其现状是 9.6），使 `contribution_full` 从 0.800 变 0.480、全证据原始分算成 **9.310**；正文表 7 上限贡献合计 **9.630**、表 8 归一化视图 `8.514/88×100=9.675` 两处独立反证 9.630 才是真值。② `conservative` 与 `ceiling_with_device_baseline` 两列都填成了各维上限，导致「保守折算」「有设备推演」与全证据同为 9.630，而表 8 另写 9.415 无复算依据；按中值口径重算 9.081、按 D8/D11 提至 9.5 重算 9.654。③ 报告表 7 TOTAL 与表 8「全证据 9.310」随之上行纠错为 9.630。校准 CSV 权重和 100、13 列同构、设备情景只留一个定稿值。

**用户未给括号重点，全范围深调研读出的真实短板**：其一，`ShareIngressPolicy.inspect()` 未接真实入站热路径，主循环只打 `shipped()` 样例；`ShareClipboardPolicy.decide()` 超 200,000 字符仍 `maskPreview=false`（fail-open），且赋值正则在示例代码块会误报。其二，`verify_share_clipdata.py` 非恒真、`--strict` fail-closed，但 cover 判定用 ±14 行文本窗有漏报型盲区且**无 mutation 变红自测**。其三，板块 23 **无 AuditBridge**，若无桥接将成为第十九次零关联字段断点。其四，`<root-path storage/>` 仍在、mounted 分支无调用来源约束、inode 级判定与符号链接回放缺失。其五，导出缺 NDJSON 与凭据预检、zip 落盘非 `.part` 原子、无 golden 文件比对；D8/D11 的设备级回放证据为 0。

## 四、官方与行业对标

- **出站与授权**（A）：`ACTION_SEND` / `ACTION_SEND_MULTIPLE` / `EXTRA_STREAM`、`Intent.createChooser`、Android 12+ ShareSheet 需要 ClipData grant 否则 `SecurityException`、`FLAG_GRANT_READ_URI_PERMISSION` 最小化。本仓 13/13 站点 READ-only + clipData，脚本 strict 与 WiringTest 双锁。
- **provider-path**（A）：`FileProvider` 不 exported、`file_paths.xml` 限定符、canonical 化与路径遍历防护。本仓 `uriFor()` 唯一入口 + 七敏感目录 copy-on-grant 属实；`<root-path>` 与 inode 级校验未闭环。
- **入站**（A/B）：`android:exported` + intent-filter 的不可信内容、提示注入与凭据识别、`<queries>` 包可见性。本仓四态 verdict / 11 家族 / 有界 NDJSON 属实，热路径未接。
- **剪贴板**（A）：API 33 `EXTRA_IS_SENSITIVE`、只标命中项、键盘预览遮罩。本仓打标正确，超窗 fail-open 与示例上下文误报未修生产路径。
- **导出与反面案例**（A/C）：结构键 ASCII 稳定、导出前凭据预检、NDJSON、原子写、URI 权限逐个授予、Binder 事务上限、路径遍历、导出带 token、门禁恒真、CSV 列错位、归一化抬分。本轮把结构守卫升级为「内容守卫 + mutation 自证」。C 级厂商自述数字不进评分基线。

## 五、评分与双口径（校准后）

沿用板块 8–22 约定：11 维权重 100，加权分 = `Σ(权重 × 维分)/100`，**不归一化**；辅口径 `CAP_NO_EVIDENCE=8.9`；常量复用板块 5 `RuntimeScorecard`。权重按本板块重心重排（D3/D5 各 12，D2/D4/D6/D7 各 10，D1/D8/D9/D10 各 8，D11 4，合计 100）。

| 维度 | 权重 | 现状 | 全证据上限（无设备） | ceiling_type |
|---|---:|---:|---:|---|
| D1 分享面全量盘点与多切分交叉校验 | 8 | 9.6 | 10.0 | EVIDENCE_FILLABLE |
| D2 入站 SEND/SEND_MULTIPLE/VIEW 与暂存 | 10 | 9.4 | 9.6 | **HARD_PLATFORM** |
| D3 入站裁决与注入/凭据识别 | 12 | 8.8 | 9.8 | EVIDENCE_FILLABLE |
| D4 ClipData 精度与剪贴板敏感标记 | 10 | 9.3 | 9.8 | EVIDENCE_FILLABLE |
| D5 FileProvider 与 provider-path 范围 | 12 | 8.6 | 9.6 | EVIDENCE_FILLABLE |
| D6 出站 chooser 授权完整性与劫持防护 | 10 | 9.5 | 9.7 | EVIDENCE_FILLABLE |
| D7 导出格式与导出内容脱敏 | 10 | 7.8 | 9.4 | EVIDENCE_FILLABLE |
| D8 大文件/Binder/主线程 IO 与回退 | 8 | 8.4 | 9.2 | **HARD_NO_DEVICE** |
| D9 分享日志脱敏与零关联字段桥接 | 8 | 7.5 | 9.6 | EVIDENCE_FILLABLE |
| D10 契约真值、门禁可失败性与 mutation | 8 | 6.8 | 9.6 | EVIDENCE_FILLABLE |
| D11 文档真值与设备级验收举证件 | 4 | 6.5 | 9.5 | **HARD_NO_DEVICE** |

盘点原始 **8.532**（cap 未触发、可声明 8.53，**已越过 `SHORTBOARD_MIN=8.5` 仅 0.032，但最低维 D11 6.5**）；闭环全证据原始 **9.630**（cap 已触发、**对外可声明 8.90 < 9.0**）；中值推演 9.081、有设备基线推演 9.654（未实测不采信）、归一化对照 9.675（剔除 D8+D11 后 88 权重）标 `renormalised_not_claimed=true`。能力达成率 0.797（25.5/32），主体 D2/D5/D6/D7 共 42 权重全证据 9.576。

**双口径并列、不擅自统一**：调研第一步的 8.532 是盘点情景；闭环后按板块 8–22 同规则补齐 11 维可复跑举证件，原始分升到 9.630，但 `MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE` 触发，对外可声明分固定 8.90。故 `claim_9_pass=false`、`strict_claim_9_pass=false`，**第十一个可声明上限不足 9.0 的板块**，`platform_hard_ceiling=true`（D2 9.6 永久不可达 10）、`no_device_ceiling=true`（D8/D11）。**第五种成因**：19 盘点未触封顶/闭环触封顶，20 盘点贴 8.5 短板线，21 盘点远低于短板线且能力表达层未建，22 盘点远低于短板线 + 闭环触封顶 + 双设备受限维，23 是「盘点已过短板线但多维短板更深 + 闭环触封顶 + D8/D11 同时能力未补齐与设备受限」，且能力表达层四对象齐备、主循环已接 7 行。不通过归一化剔除 D8/D11 掩盖低分。

初稿 CSV 保留为第一步快照；校准 CSV 为 13 列固定表头（与板 19–22 同构），`D*` 行贡献可用 `权重 × 维分 / 100` 复算，设备情景仅一个定稿值 9.654，无草稿数字。

## 六、落地与举证状态

P0（校准评分器、13 项常量双基线、CI 覆盖判定文件级化 + 四种 mutation 自测、第十九次零关联字段桥接）、P1（入站门面、剪贴板判定、canonical 语料、导出预检、calibrated 常量、文档真值）、三态探针的逐条实现与未做项见 `evals/share-acceptance.md` 第 5 节。**与调研建议的取舍如实登记**：报告要求「把 createChooser 与 EXTRA_STREAM 拉开 20 行的注入必须 RED」，独立复核后改为**应保持 PASS 的控制组**——文件级 cover 判定下它若变红恰说明盲区未修；站点定位仍保留 ±14 行窗口（只修 cover 漏报），不宣称「全文件级站点扫描」。调研建议未采纳项（`.part` 启动回收、zip 原子写、三级回退、ClipData 入站 MIME 校验、Direct Share、真机回放矩阵、通知侧入口、UI 二次确认、测试名改名、`docs/sharing.md` 追加章节、workflow 自动加 selftest 步骤）全部如实登记，不写通过。

引用分三级：A 为官方规范与标准原文（developer.android.com 整域不可抓取时改用 developer.android.google.cn 官方中文镜像），B 为仓库内一手源码、Manifest、XML、gradle、脚本与测试（唯一评分依据），C 为行业实践与反面案例转述（只解释动机）。厂商自报百分比与博客 benchmark 未进评分基线。

**举证状态四分**：源码级确认可逐行复核（含 32/32 契约、七行接线、四对象归属、13/13 站点）；测试覆盖指 51 例新增与既有 share 测试的纯 JVM 状态机语义（第一步未在本地实跑 Gradle）；需设备验证包括真机 Sharesheet 预览、剪贴板遮罩 UI、跨进程 URI 授权、Work Profile、大图 Binder 回放；未做/不虚报包括 `MEASURED@DEVICE=0`、无设备指纹、所有新对象均未安装进发布流程、未引入任何新依赖或上传端。

## 七、相邻板块接线关系

板块 22 的十一行新证据在前，本板块 shipped 七行 + 十一行新证据紧跟其后、板块 24 注释之前，顺序即审计顺序；`ShareAuditBridge` 委托 `I18nAuditBridge`（→21→20→…→6），不造平行桥。23 只产出判定与审计行，落盘聚合归 20、配置导出归 21、分享文案与结构键归 22、语言行为归 15、`Text` live region 归 14、通知 channel 归 17、备份包归 18、安全边界裁决归 4、补漏归 24、措辞归收尾 A、Release 产物清单归收尾 C。本板块不越界实现，不改 `app/build.gradle.kts`、Manifest、`board23-1` 契约与任何 shipped 常量，未追加 `docs/sharing.md`（106 行）、`docs/config.md`（166 行）、`docs/observability.md`（294 行）与 `docs/i18n.md`（252 行）任何文字。
