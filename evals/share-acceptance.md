# 分享全量重走验收（板块 23 / board23-2）

**首行限定**：本板块的「9.0+」只能是**全证据原始分**意义上的内部诊断，对外可声明分受 `CAP_NO_EVIDENCE=8.9` 封顶为 **8.90 < 9.0**，不得对外写「达到 9.0」。这是用户「无法举证不算达标」与板块 17–22 证据纪律的直接应用。

`share/contract/` 此前有 board23-1 的 4 个对象与 `ShareSurfaceContract`（32 项能力 = 25 PROVIDED / 1 PARTIAL / 6 ABSENT，54 条门禁）、`docs/sharing.md` 106 行、`scripts/verify_share_clipdata.py` 的 CI 门禁，但没有评分器、没有验收正文、没有六步简报，属「已做但从未闭环」。本轮纳入现状盘点，不改写其版本字符串、不虚构「旧 8.xx 分」。

**本板块边界**：20 拥有 NDJSON 落盘/聚合/轮转与 `DiagnosticsAuditBridge` 委托链；21 拥有 `ConfigAuditBridge`；22 拥有 `I18nAuditBridge`（第十八次零关联字段）；23 只产出判定与审计行，桥接委托 22（→21→…→6），不造平行桥。全程**不引入 receiver / uploader / exporter / 云端分享 SDK / 新依赖 / Compose 文案大改 / 在线上传服务**，不改 `AndroidManifest.xml`、`file_provider_paths.xml`、shipped 常量、`docs/sharing.md`（106 行）、`docs/config.md`（166 行）、`docs/observability.md`（294 行）、`docs/i18n.md`（252 行）与板块 22/24 接线。

## 1. 结论摘要

**两个口径并列、不擅自统一**：

| 口径 | 原始分 | 可声明分 | `CAP_NO_EVIDENCE` | 达标 |
|---|---:|---:|---|---|
| 盘点情景（调研第一步，只有契约与 shipped 对象） | 8.532 | **8.53** | 未触发 | 否 |
| **闭环情景（板块 8–22 同规则，11 维全有可复跑举证件）** | **9.630** | **8.90** | **已触发**（9.630 > 8.9） | **否** |

按用户「无法举证不算达标」，**对外可声明分以 8.90 为准，`claim_9_pass=false`、`strict_claim_9_pass=false`**；这是**第十一个**连可声明上限不足 9.0 的板块（13–22 之后），登记 `EXCEPTIONS.md` NN 段。归一化对照视图 9.675（剔除 D8+D11 后 88 权重）标 `renormalised_not_claimed=true`，有设备基线推演 9.654 未实测、不采信。

- **第五种双视图成因**：盘点 8.532 已越过 `SHORTBOARD_MIN=8.5`（仅高 0.032），但最低维 D11 6.5、D10 6.8、D9 7.5、D7 7.8 均远低于短板线；闭环 9.630 触封顶，故原始分与可声明分必须分开写。与 19（盘点未触封顶/闭环触封顶）同属触发类，但比 19 更接近达标线；与 20（盘点贴 8.5 短板线）、21/22（盘点远低于短板线且能力表达层未建）不同——本板块能力表达层四对象齐备、主循环已接 7 行。评分器显式沿用板块 21 的「cap 触发后以可声明分裁决」。
- **硬顶分布**：D2（入站接收与暂存，10 权重，9.4 / 9.6）为 `HARD_PLATFORM` 永久 −0.4；D8（大文件/Binder/主线程 IO 与回退，8 权重，8.4 / 9.2）、D11（文档真值与设备级验收，4 权重，6.5 / 9.5）为 `HARD_NO_DEVICE`；其余八维为 `EVIDENCE_FILLABLE`。全维最低现状 6.5（D11）、全证据最低 9.2（D8）。
- `platform_hard_ceiling=true`、`no_device_ceiling=true`，`MEASURED@DEVICE=0`；`INGRESS_VERDICT_NOT_ON_HOT_PATH`、`CLIPBOARD_OVERSIZE_FAIL_OPEN`、`CLIPDATA_WINDOW_BLINDSpot_BEFORE_FIX`、`NO_AUDIT_BRIDGE_BEFORE_FIX`、`GATE_NOT_MUTATION_SELFTEST`、`SHARE_SHEET_NO_DEVICE_BASELINE`、`DOC_ARTIFACTS_MISSING` 进入 `cap_reasons`。

## 2. 十一维评分表（可复算）

权重合计 100，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**。第一步调研 CSV 保留为 `data_board23_score.csv`（含错填单元格的初稿快照），校准版见 `data_board23_score_calibrated.csv`（13 列固定表头，与板块 19–22 同构；DIM 行贡献值 = 权重 × 维分 / 100），仓库内精简版见 `docs/research/share-2026-12-full-recheck.md`。

| 维度 | 权重 | 现状（盘点） | 全证据上限（无设备） | 中值推演 | 有设备推演 | ceiling_type |
|---|---:|---:|---:|---:|---:|---|
| D1 分享面全量盘点与多切分交叉校验 | 8 | 9.6 | 10.0 | 9.8 | 10.0 | EVIDENCE_FILLABLE |
| D2 入站 SEND/SEND_MULTIPLE/VIEW 与暂存 | 10 | 9.4 | 9.6 | 9.5 | 9.6 | **HARD_PLATFORM** |
| D3 入站裁决与注入/凭据识别 | 12 | 8.8 | 9.8 | 9.3 | 9.8 | EVIDENCE_FILLABLE |
| D4 ClipData 精度与剪贴板敏感标记 | 10 | 9.3 | 9.8 | 9.55 | 9.8 | EVIDENCE_FILLABLE |
| D5 FileProvider 与 provider-path 范围 | 12 | 8.6 | 9.6 | 9.1 | 9.6 | EVIDENCE_FILLABLE |
| D6 出站 chooser 授权完整性与劫持防护 | 10 | 9.5 | 9.7 | 9.6 | 9.7 | EVIDENCE_FILLABLE |
| D7 导出格式与导出内容脱敏 | 10 | 7.8 | 9.4 | 8.6 | 9.4 | EVIDENCE_FILLABLE |
| D8 大文件/Binder/主线程 IO 与回退 | 8 | 8.4 | 9.2 | 8.8 | 9.5 | **HARD_NO_DEVICE** |
| D9 分享日志脱敏与零关联字段桥接 | 8 | 7.5 | 9.6 | 8.55 | 9.6 | EVIDENCE_FILLABLE |
| D10 契约真值、门禁可失败性与 mutation | 8 | 6.8 | 9.6 | 8.2 | 9.6 | EVIDENCE_FILLABLE |
| D11 文档真值与设备级验收举证件 | 4 | 6.5 | 9.5 | 8.0 | 9.5 | **HARD_NO_DEVICE** |
| 合计 | 100 | **8.532** | **9.630** | **9.081** | **9.654** | — |

### 视图与 claim 判定

| 视图 | 数值 | 说明 |
|---|---:|---|
| 盘点原始分 | 8.532 | 调研第一步结论，cap 未触发，可声明 8.53 |
| **闭环主口径 `weighted_all_11`** | **9.630** | 11 维全有可复跑举证件，非可声明分 |
| **证据纪律封顶后可声明分** | **8.90** | **< 9.0，未达标**；`MEASURED@DEVICE=0` |
| 主体分（D2/D5/D6/D7，42 权重） | 9.576 | 出站与 provider 面 |
| 归一化对照视图 | 9.675 | /88 口径（剔除 D8+D11），`renormalised_not_claimed=true` |
| 能力达成率 | 0.797 | 25.5 / 32 |
| 仅声明加权 | 8.532 | 只有契约与 shipped 对象 |
| 中值推演（保守） | 9.081 | 各维取现状与上限中值，仅推演不采信 |
| 有设备基线推演 | 9.654 | **未实测、不采信**；封顶后仍只能声明 8.90 |

`ShareScorecard.line()` 一行输出全部视图、四条 note 与 `cap_reasons`；即使 `deviceBaseline=true` 的推演视图 9.654，封顶 8.9 与其余 cap reasons 仍让严格视图保持 false。

## 3. 独立复核纠错（不沿用调研初稿）

调研第一步给出若干算术结论，第二步逐项复算后**不成立**，本轮如实纠正、不据此改 shipped 契约：

1. **CSV 的 D1 `ceiling_no_device` 错填 6.0（应为 10.0）**：该列的其余十维都是表 7 的「无设备上限」，只有 D1 是 6.0（甚至低于其现状 9.6）。它让 `contribution_full` 从 0.800 变 0.480，把全证据原始分算成 **9.310**。正文表 7 的「上限贡献」合计其实是 **9.630**，表 8 的归一化视图 `8.514 / 88 × 100 = 9.675` 也由 9.630 减 D8(0.736) 与 D11(0.380) 得出——两处独立反证 9.630 才是真值。本轮按表 7 校准 D1 并全量重算，**对外可声明分仍为 8.90**（cap 触发更明显：9.630 > 8.9）。
2. **`conservative` 与 `ceiling_with_device_baseline` 两列语义错位**：初稿两列都填成了各维上限，于是「保守折算」与「全证据」同为 9.630、「有设备推演」也等于 9.630，而表 8 另写 9.415 却无复算依据。按报告自称的「各维取现状与上限中值」重算得 **9.081**；按「D8/D11 提至 9.5，其余同上限」重算得 **9.654**（仅比 9.630 多 D8 的 0.024）。校准 CSV 保留一个定稿设备列、不留草稿值，两情景均标未实测/不采信。
3. **报告表 7 的 TOTAL 行与表 8 的「全证据无设备 9.310」随之上行纠错**为 9.630；初稿 CSV 保留为第一步快照，`data_board23_score_calibrated.csv` 为交付版。

**契约与权重复核成立、无板块 21/22 式缺行或权重误判**：三种切分法（`GapFact(` 切段、跨行正则、枚举体按逗号切分）交叉校验得 `Gap` 枚举 32 项、`GAPS` 32 行**同名同序**、`counts()` = 25/1/6、`requiredGates()` 54 条唯一、四文件 `POLICY_VERSION` 全为 `board23-1`，`BY_GAP.getValue()` 全枚举可取；初稿 CSV 权重和恰为 100 且与正文一致。板块 23 段 7 行与板块 24 段边界完好。故本轮**不实施**任何「补 GAPS 行 / 调权重」动作，shipped 契约一字未改；`Board23FullRewalkWiringTest` 新增一条锁定该真值。

**审计常量漂移 6 组（并列记录、不改写 shipped 契约）**：`ClipData.newPlainText` 实测 21 行/17 文件（契约 20/16）；`CHAT_SHARE_UI_FILES=11` 对实测 10；`SHARE_MODULE_FILES=19` 对实测 22；`LogManagementScreen` clipData 行号实测 504（文档写 502）；WiringTest 测试名仍写「twenty four provided」（实为 25）；`test_source_count` 0 对 141 个 `@Test`（源码计数，不是「已通过」）。共 6 组由 `ShareTruthSnapshot` / `ShareContractCalibrated` 逐条绑定 `scope` 与 `collector`。

## 4. 与主流同类顶尖实现的逐项对照

| 对照对象 | 顶尖做法 | 本轮位置 |
|---|---|---|
| `ACTION_SEND` / ShareSheet / `ClipData` 授权 | 每个 `EXTRA_STREAM` chooser 必须带 clipData 且仅 READ 授权 | 13/13 站点源码级确认；`verify_share_clipdata.py` 真树 `--strict` = `PASS (strict, 0 error(s))`。本轮把 **cover 判定升级为文件级集合**（站点定位仍用 ±14 行窗口），消除「grant 距 chooser 超过 14 行被漏报」的盲区；新增 `--mutation SELFTEST`：四种文件级注入全 RED + 窗口分离控制组 PASS，`window_control_pass=true` |
| `FileProvider` 与 provider-path | 不 exported、`content://` 授权最小化、canonical 化、七敏感目录 copy-on-grant | `uriFor()` 唯一入口 + `..`/相对路径 DENY + 文件名白名单属实；`SharePathGuard` 8 例语料覆盖 filesDir 前缀形近、遍历、相对路径、canonical 前提；`<root-path storage/>` 仍在、inode 级与符号链接回放**未做**（`inode_level_check=false`） |
| 入站裁决与提示注入 | `exported` receiver 对不可信内容做 verdict，注入态二次确认 | 四态 verdict、11 家族、有界 NDJSON、`logTextAllowed=false` 属实，但 `inspect()` **未接真实入站热路径**；`ShareIngressBridge` 是无状态门面，`hot_path_call_sites=0` 如实记录，不改 `ShareCoordinator` |
| 剪贴板敏感标记 | API 33 `EXTRA_IS_SENSITIVE`、命中项打标、超窗 fail-closed | `setPrimaryClip` 前打标、只标命中项属实；超 200,000 字符仍 `maskPreview=false`（fail-open）。`ShareClipboardGuard` 给出 fail-closed 判定与示例上下文降权，`shipped_policy_modified=false`，生产行为改造列入例外 |
| 导出格式与脱敏 | 结构键 ASCII 稳定、导出前凭据预检、NDJSON/原子写 | JSON/TXT/PNG/PDF、结构键全 ASCII、PNG 零元数据属实；`ShareExportGuard` 给 `confirmRequired` 与三键 NDJSON 常量，`ndjson_format_installed=false`、`chat_exporter_modified=false`；无 golden 文件比对 |
| 审计链（板块 5–22 连续十八次零关联字段） | 唯一桥接委托链，不造平行桥 | `ShareAuditBridge` **委托 `I18nAuditBridge`**（→22→…→6），`bridge_depth=19`、`parallel_bridge_created=false`；10 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红 |
| 评分与证据纪律 | 11 维可机算、双口径、cap 后以可声明分裁决、不归一化抬分 | `ShareScorecard` 复现 8.532/9.630/8.90/9.081/9.654/9.675，纠正初稿 9.310；归一化视图标 `renormalised_not_claimed=true` |
| 反面案例 | 门禁恒真/漏报、URI 权限泄漏、ClipData 注入、导出带 token、归一化抬分、CSV 列错位、全仓文本扫描误伤 | 逐条对账见调研报告第二/六章；CSV 权重和 100 且列语义对齐；全部 main kt 禁用标识符 0 命中；初稿 CSV 保留为快照不作交付版 |

C 级竞品转述与厂商自报数字**不进评分基线**。

## 5. 调研清单逐条结论

| 项 | 本轮落地 | 未做 / 不虚报 |
|---|---|---|
| 契约与现状复核 | 32/32 同名同序、25/1/6、54 门禁、`board23-1` 四处一致；四对象与七行接线属实；板块 24 段字节未动 | 6 组审计常量漂移按惯例并列记录、不改写 shipped 契约；无板块 21/22 式缺行误判 |
| P0 评分器与真值 | `ShareScorecard` 11 维可机算（权重 100），复现 8.532 / 9.630 / 8.90 / 9.081 / 9.654 / 9.675，双 claim 均 false；`ShareTruthSnapshot` 13 项双基线、`ShareContractCalibrated` 6 组漂移 | 不归一化；cap 触发后以可声明分裁决，不拿 9.630 冒充达标 |
| P0 CI 门禁 | 脚本覆盖判定文件级化 + `errors_for` + `--mutation SELFTEST` 4/4 RED + 窗口控制组 PASS，真树 strict 0 error；`ShareClipdataGate` 四 mutation 判定 | 站点定位仍保留 ±14 行窗口（只修 cover 漏报）；`WINDOW_SEPARATION` 由报告要求的「必须 RED」**独立复核后改为应保持 PASS 的控制组**——文件级 cover 下它若变红恰说明盲区未修；未改 workflow 自动步骤 |
| P0 第十九次零关联字段 | `ShareAuditBridge` 委托 22，`bridge_depth=19`、`parallel_bridge_created=false`；10 条新证据行 0 关联字段，幂等 attach、1,000 行双向唯一反查、mutation 变红 | 既有分享证据行尚未收口到唯一桥接入口；`wide 32 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘；**未修改板块 22 的桥** |
| P1 入站 / 剪贴板 / 路径 / 导出 | 无状态裁决门面 5 例语料；超窗 fail-closed 与示例降权 6 例；canonical 8 例；导出预检 5 例 + 3 个 ASCII 键；文档真值 3 产物 | 全部 `model_only`；未接 `ShareCoordinator` 热路径、未改 `ShareClipboardPolicy.decide()`、未改 `SharePathPolicy`、未给 `ChatExporter` 加 NDJSON、未启用 Direct Share |
| 三态探针 | 25 项事实、4 项 `null + NO_DEVICE`、1 万 tick 零副作用 + enabled 对照，6 组漂移显式计数 | 无真机 Sharesheet 预览、剪贴板遮罩 UI、跨进程 URI 授权、Work Profile、大图 Binder 回放，`MEASURED@DEVICE=0` |
| 调研建议未采纳项 | 如实登记 | `.part` 启动回收、zip 原子写、三级回退、ClipData 入站 MIME 校验、Direct Share 登记、`docs/sharing.md` 追加章节、测试名「twenty four→twenty five」改名、UI 二次确认、通知侧分享入口、真机回放矩阵**均未实现**，不写通过 |

**共同边界**：决策层为纯 JVM 举证，**不新增任何上传或云端分享能力**；所有 NDJSON 均 `security_boundary:false`，不落文本、URI、路径、key、hash 或用户输入；**未删除任何文件**。

## 6. 质量确认

| 项 | 结果 |
|---|---|
| `audit-sources.py --strict` | `strict rules failing: none` |
| `check-cli-assets.py` | `ok` |
| `verify_share_clipdata.py` | `RESULT PASS (report only, 0 drift(s))`；`--strict` = `PASS (strict, 0 error(s))` |
| `verify_share_clipdata.py --mutation SELFTEST` | 四注入 `RED`、`mutation_red=4/4`，`WINDOW_SEPARATION_CONTROL` = `CONTROL_PASS`，`window_control_pass=true`，`RESULT PASS (selftest, 4 mutation(s) + 1 control)` |
| `verify_i18n_coverage.py --strict` | `PASS (strict, 0 error(s))`（板块 22 门禁未回归） |
| `verify_security_toolchain.py` | `RESULT PASS (report only, 0 drift(s))` |
| 括号禁用串扫描 | 16 个板块 23 新增 / 既有 Kotlin 文件未闭合括号 0；**全部 main kt 禁用标识符 0 命中** |
| 本地等价复算 | 校准 CSV 13 列固定表头、11 维贡献逐行复算一致（9.630/8.532/9.081/9.654），权重和 100；归一化 9.675、主体 9.576、达成率 25.5/32；1,000 行反查、5 例入站语料、6 例剪贴板、8 例路径、5 例导出、1 万 tick 零副作用见 `DELIVERY.md` 板块 23 简报第 7 节 |
| 代码提交 `build` | `49072784607` 全绿（最终代码提交 `2fd93db54f53`；首轮 `ce8f1bfdad8f` 编译红，修正轮 `a591bcc7dd56`→`2fd93db54f53`） |
| 文档提交 `build` | `49073856507` 全绿（文档提交 `6f29d56bb6ff`） |

本地无 Android 工具链与 kotlinc，未在本地执行 Gradle；编译、全量单测（含 51 例新增）、guest 契约套件、源码门禁、16 KB ELF 校验与 API 33 模拟器冒烟由 Actions 覆盖，不以本地静态检查冒充构建通过。

## 7. 与相邻板块的边界

板块 20：23 的每条 NDJSON 经 `I18nAuditBridge` → `ConfigAuditBridge` → `DiagnosticsAuditBridge` 补零关联字段后进入 20 的落盘/轮转，23 不写文件、不建 Room 表、不算 SLO 分母。板块 21：`ConfigAuditBridge` 与 `ConfigReadableStrings` 不动。板块 22：`ShareAuditBridge` 委托 `I18nAuditBridge`；分享文案资源化与导出结构键不国际化由 22 拥有，23 的 NDJSON 键恒 ASCII。板块 4：egress 账本与白名单裁决不实现。板块 17：通知里的分享入口归 17，23 只提供 helper。板块 18：备份包经 `FileSharing` 出站只做路径裁决，不重新序列化。板块 24：安全工具链结果分享走同一入口，不另开 chooser 封装；板块 24 段字节不变。收尾 A：只交事实清单与缺文档清单，措辞由 A 统一。收尾 C：只确认 `share-clipdata.txt` 与 mutation selftest 日志进入 Release 审计产物清单，不参与签名与分发。主循环板块 22 十一行 → 板块 23 shipped 七行 + 十一行新证据 → 板块 24 注释，接线测试锚点已按真实位置锁定。

## 8. 未做、不虚报

真机 Sharesheet 预览与截图基线、剪贴板遮罩 UI、跨进程 URI 授权、Work Profile、大图 Binder 回放、入站 verdict 接 `ShareCoordinator` 热路径、剪贴板超窗生产 fail-closed、provider-path inode 级与符号链接回放、NDJSON 导出格式与 zip 原子写、`.part` 启动回收、三级空间回退、ClipData 入站 MIME 校验、Direct Share、既有分享证据行收口、workflow 自动加 selftest 步骤、`docs/sharing.md` 追加章节与测试名改名——逐条见 `EXCEPTIONS.md` NN 段，均未宣称完成。
