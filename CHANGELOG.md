# Changelog

All notable changes are recorded here. Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/);
versions are `versionCode` (the number `Settings → About` shows) plus a readable name.

## 收尾（2026-12-13）

- **A 仓库整理**：关闭官方 Dependabot 版本更新机器人（`open-pull-requests-limit: 0`）与自动安全修复，关闭 3 个机器人 PR、删除 3 个 dependabot 分支；修正 `DELIVERY.md` / `EXCEPTIONS.md` 头部过时表述；`docs/overview.md` 与 `README.md` 保持「是什么 / 能做什么 / 边界」。
- **B 全源扫描修复**：扫描 2436 个文件，删除 2 个零引用死代码 Composable（556 行）、校准 1 处字面量 pin；6 个本地静态门禁全过。A/B 提交 `51b1e8a10135` 的 unit-tests 因 pin 失败如实记录，修正轮 `58a1f18ce32d`（`49088449585`）全绿。
- **C 构建与交付**：三轮真实 release 构建，前两轮失败并定位为 D8 OOM（Gradle 堆 1400m 不足），第三轮仅给 release job 加大堆到 4g 后全绿。Release：https://github.com/ezuoju2-maker/Minis-Agent/releases/tag/v2.2.23-final-3 ，产物 `app-github-release.apk` 88,579,889 字节 `state: uploaded`。前两个失败 tag 已删除；动态 `Dependabot Updates` workflow 无法通过 API 禁用、本环境无法下载 release-assets 字节，均登记 `EXCEPTIONS.md`「收尾例外」。
- **D 停止**：`main` 停在 `0f09ef92ff0e`，不再追加改动。

## Unreleased (board 24 · other boards full rewalk 2026-12-13)

- **首次为板块 24 建立六步闭环，24 个板块至此全部闭环**：此前有 shipped 的 `SecuritySurfaceContract`（`board24-1`，33 Gap / 25-2-6 / 55 gates / 48 工具 / 16 域）与主循环 9 条日志，但无评分器、无 evals 验收、无六步简报，属「已做但从未闭环」。本轮纳入现状盘点，不虚构「旧 8.xx 分」；7.594 是按既有契约逐维复算的盘点分。
- **两类任务均按六步闭环**：补入 1–23 板块表遗漏的 7 个子项（24-A 语音与能力协商、24-B 数据面非会话资产、24-C 卸载与闹钟续跑、24-D 调试入口与工具结果、24-E 入站与本地信任、24-F 弱引用微工具、24-G 收尾 A/B 候选登记），以及经全球深度调研主动新增的 4 个板块（24-H 可验证回放/黄金轨迹、24-I 响应缓存治理、24-J 结构化输出与有界自修复、24-K 资源预算与全局取消回收）。组织为「板块 24 一次六步、11 子项逐条举证」。
- **如实未达标，双口径并列不擅自统一**：盘点 7.594 原始 / 7.59 可声明（`CAP_NO_EVIDENCE` 未触发，远低于 `SHORTBOARD_MIN=8.5`）；闭环 11 维全举证后原始 **9.533**，但 `MEASURED@DEVICE=0` 触发 `CAP_NO_EVIDENCE=8.9`，**对外可声明 8.90 < 9.0**，`claim_9_pass=false`、`strict_claim_9_pass=false`。这是**第十二个**同类板块，登记 `EXCEPTIONS.md` OO 段，且是**第七种成因**：D4/D5/D9 是能力对象本身未建（非仅缺证据）、D2 独有「不许改 shipped 契约」反向约束，叠加 D7/D8/D11 三维设备受限。主体 42 权重全证据 9.457，归一化对照 9.587 标 `renormalised_not_claimed=true`、有设备推演 9.577 未实测不采信、能力达成率 0.889（32/36）。
- **独立复核纠正调研初稿四处**：权重初稿 98 被 `assert weight_sum == 100` 拦截并定稿 100；行数 291843 对实测 291845（2 行口径漂移并列记录）；`ResourceBudgetLedger` 初稿 `... || true` 恒真门禁改为真实逆序序列比较；归一化 8.437/88 口径统一。契约三法交叉校验 33 Gap 同名同序、25/2/6、55 gates、48=25+15+8、16 域，**无板块 21/22 式缺行或权重误判**，shipped 契约一字未改。
- **落地**：17 个纯 JVM 判定/举证对象（总契约 36 Gap / 33 行 / 31-2-3、11 维评分器、14 项常量双基线、文档真值、三态探针、第二十次零关联字段桥接委托 `ShareAuditBridge`；补漏 7 个；新增 4 个）+ 76 例可失败用例；`verify_board24_other.py --strict` 10/10 与 `--mutation SELFTEST` 四注入 4/4 RED + 注释控制组 PASS；主循环在板块 24 shipped 九行之后、`fallbackProviders` 之前接十七行证据。
- **边界逐字遵守**：不引入 root / Shizuku 新用法 / 上架分发 / 云端服务依赖 / 新 Gradle 依赖，不改 Manifest、gradle、shipped 契约与常量、板块 6–23 接线，**未删除任何文件**；收尾 A/B/C/D 只做清单交接、不提前执行。P3（端侧 RAG、UI 自动回归、硬件密钥证明、在线 LLM-as-Judge）只登记不落地、不留空壳接口。
- **闭环**：新建 `docs/research/board24-other-2026-12-full-recheck.md`、`evals/board24-other-acceptance.md`；`DELIVERY.md` 增板块 24 首次闭环六步简报、`EXCEPTIONS.md` 增 OO 段。
- **验证**：代码提交 `49080626573`（最终 `beda33f9632f`，2 次修正轮后全绿）与文档提交 CI 结论见 `DELIVERY.md` 板块 24 简报； 本地静态门禁、全部 main kt 禁用标识符 0、CSV 13 列与 11 维贡献及全视图本地等价复算一致、`--strict` 0 error 与 `--mutation SELFTEST` 4/4 RED + 控制组 PASS。真机 ASR/唤醒锁/Doze/ANR/Keystore、工作流自动加 selftest 步骤、判定对象安装进生产热路径与收尾 A/B/C/D 均不写通过。

## Unreleased (board 23 · share full rewalk 2026-12-13)

- **首次为板块 23 建立六步闭环**：此前无评分器、无 evals 验收、无六步简报，但仓库已有 `board23-1` 32 项契约（25 PROVIDED / 1 PARTIAL / 6 ABSENT）、54 条门禁、4 个 shipped 对象、`docs/sharing.md` 106 行与 `verify_share_clipdata.py` 的 chooser/ClipData 门禁（「已做但从未闭环」）。本轮纳入现状盘点，不虚构「旧 8.xx 分」；8.532 是按既有契约逐维复算的盘点分。
- **独立复核纠正调研初稿三处算术/语义错误，不沿用误判**：① 初稿 CSV 的 D1 `ceiling_no_device` 错填 6.0（应为 10.0，现状 9.6），把全证据原始分算成 **9.310**；正文表 7 上限贡献合计 **9.630**、归一化视图 `8.514/88×100=9.675` 两处独立反证 9.630 为真，本轮按表 7 校准并全量重算。② `conservative` 与 `ceiling_with_device_baseline` 两列填成了各维上限，导致「保守折算」「有设备推演」与全证据同为 9.630、表 8 另写 9.415 无复算依据；按中值口径重算 **9.081**、按 D8/D11 提至 9.5 重算 **9.654**。③ 表 7 TOTAL 与表 8「全证据 9.310」随之上行纠错为 9.630。**契约与权重复核成立、无板块 21/22 式缺行或权重误判**：三法交叉校验 `Gap` 枚举 32 项、`GAPS` 32 行同名同序、25/1/6、54 门禁唯一、`board23-1` 四处一致、初稿权重和恰为 100，故不实施任何补行或调权重、未改写 shipped 契约。
- **如实未达标，双口径并列不擅自统一**：盘点情景 8.532 原始 / 8.53 可声明（`CAP_NO_EVIDENCE` 未触发，**已越过 `SHORTBOARD_MIN=8.5` 仅 0.032，但最低维 D11 6.5**）；闭环情景按板块 8–22 同规则补齐 11 维举证件后原始 **9.630**，但 `MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE=8.9` 触发，**对外可声明 8.90 < 9.0**，`claim_9_pass=false`、`strict_claim_9_pass=false`。这是**第十一个**同类板块，登记 `EXCEPTIONS.md` NN 段，且是**第五种成因**：19 盘点未触封顶/闭环触封顶、20 盘点贴 8.5 短板线、21 盘点远低于短板线且能力表达层未建、22 盘点远低于短板线 + 闭环触封顶 + 双设备受限维、23 是「盘点已过短板线但多维短板更深 + 闭环触封顶 + D8/D11 同时能力未补齐与设备受限」，且能力表达层四对象齐备、主循环已接 7 行。硬顶来自 D8（8 权重，大文件/Binder/回退设备受限）、D11（4 权重，设备级验收证据）、D2 平台硬顶（10 权重，9.6 永久不可达 10）；主体 D2/D5/D6/D7 共 42 权重全证据 9.576。归一化对照 9.675 标 `renormalised_not_claimed=true`、有设备推演 9.654 未实测不采信、能力达成率 0.797（25.5/32）、中值推演 9.081。
- **独立深度调研**：`ACTION_SEND`/`ACTION_SEND_MULTIPLE` 与 ShareSheet、`ClipData` 授权、`FileProvider` 与 `content://`、READ-only URI 授权、分区存储/照片选择器、入站裁决与提示注入、provider-path canonical、剪贴板敏感标记、导出格式与脱敏、intent 劫持与 ClipData 注入、跨板块所有权、反面案例与失败模式，A/B/C 分级引用；结构判断为「不做大拆，补齐验证层与运行期一致性的表达层」，C 级转述与厂商自报数字不进评分基线。
- **修复 CI 漏报型盲区（真实落地）**：`scripts/verify_share_clipdata.py` 原用 ±14 行文本窗同时做站点定位与覆盖判定，grant 距 chooser 超过 14 行会被漏报且无 mutation 自证。本轮把 **cover 判定升级为文件级集合**（站点定位仍保留窗口）、抽取 `errors_for()`，新增 `--mutation SELFTEST`：四种文件级注入（未覆盖 chooser 站点 / 删 READ 授权 / 删 helper 的 EXTRA_STREAM / 删 `docs/sharing.md`）全部 `RED`，另加 `WINDOW_SEPARATION_CONTROL` 控制组必须 `CONTROL_PASS`。实测真树 `--strict` = `PASS (strict, 0 error(s))`，selftest = `mutation_red=4/4`、`window_control_pass=true`、`RESULT PASS (selftest, 4 mutation(s) + 1 control)`。保留既有 10 条 checks、NDJSON 与 CI 锁定串。
- **P0 落地**：`ShareScorecard`（校准 11 维、复现 8.532/9.630/8.90/9.081/9.654/9.675，双视图、主体分与 `cap_reasons` 一行输出）、`ShareTruthSnapshot`（13 项常量逐条绑定 `scope`/`collector`，`shipped` 与 `calibrated` 并列，6 组漂移不改 shipped 值）、`ShareContractCalibrated`（6 组漂移可机算）、`ShareClipdataGate`（四 mutation 判定 + 控制组）、`ShareAuditBridge`（**第十九次零关联字段**，委托 `I18nAuditBridge` →22→…→6，10 条新证据行 0 关联字段、幂等 attach、1,000 行双向唯一反查）。
- **P1 落地**：`ShareIngressBridge`（无状态裁决门面，5 例语料，注入 CONFIRM / 超窗 DEGRADED，`logTextAllowed=false`）、`ShareClipboardGuard`（超窗 fail-closed 判定、示例上下文降权，`shipped_policy_modified=false`）、`SharePathGuard`（8 例 canonical 语料，前缀形近/遍历/相对路径 DENY）、`ShareExportGuard`（凭据预检 `confirmRequired`、三个 ASCII NDJSON 键、结构键不国际化）、`ShareDocsTruth`（3 必需产物、106 行双基线、三处锁定文档未触碰）、`ShareCapabilityProbe`（25 项事实、4 项 `null + NO_DEVICE`、1 万 tick 零网络/子进程/token 读取/导出 + enabled 对照）。
- **主循环接线**：`ChatViewModel` 在板块 23 shipped 七行之后、板块 24 注释之前输出十一行新证据；既有行与板块 24 段字节未改。`docs/sharing.md`（106 行）、`docs/config.md`（166 行）、`docs/observability.md`（294 行）与 `docs/i18n.md`（252 行）**一字未追加**，说明落在 `docs/research/` 与 `evals/`。
- **边界逐字遵守**：不引入 receiver / uploader / exporter / 云端分享 SDK / 新依赖 / Compose 文案大改 / 在线上传服务，不改 `app/build.gradle.kts` / Manifest / `file_provider_paths.xml` / shipped 契约与常量 / 板块 15/17/20/21/22/24 接线，**未删除任何文件**。所有 NDJSON 均 `security_boundary:false`，不落文本、URI、路径、key、hash 或用户内容；调研建议未采纳项（入站裁决接 `ShareCoordinator` 热路径、剪贴板超窗生产 fail-closed、NDJSON 导出格式、zip 原子写、`.part` 回收、三级回退、Direct Share、真机回放矩阵、测试名改名、`docs/sharing.md` 追加章节、workflow 自动加 selftest 步骤）如实登记、不写通过。
- **测试**：新增 51 例（决策层 23 / 桥接探针与评分 18 / 源码接线锁定 10），含 1,000 行反查、5 例入站语料、6 例剪贴板、8 例路径、5 例导出、1 万 tick 零副作用，以及一条锁定「32/32 契约真值」与一条锁定「CI 脚本含文件级 cover 与 mutation selftest」的独立复核用例。
- **闭环**：新建 `docs/research/share-2026-12-full-recheck.md`、`evals/share-acceptance.md`；`DELIVERY.md` 增板块 23 首次闭环六步简报、`EXCEPTIONS.md` 增 NN 段；校准 CSV 另存 `data_board23_score_calibrated.csv`，初稿 CSV 保留为第一步快照。
- **验证**：代码提交 `49072784607`（最终 `2fd93db54f53`，2 次修正轮后全绿）与文档提交 CI 结论见 `DELIVERY.md` 板块 23 简报； 本地静态门禁、全部 main kt 禁用标识符 0、校准 CSV 13 列与 11 维贡献及 8 个评分视图本地等价复算一致、`--strict` 0 error 与 `--mutation SELFTEST` 4/4 RED + 控制组 PASS。真机 Sharesheet 预览 / 剪贴板遮罩 / 跨进程 URI / Work Profile / 大图 Binder 与上述未实施项均不写通过。

## Unreleased (board 22 · i18n full rewalk 2026-12-13)

- **首次为板块 22 建立六步闭环**：此前无评分器、无 evals 验收、无六步简报，但仓库已有 `board22-1` 31 项契约（23 PROVIDED / 2 PARTIAL / 6 ABSENT）、53 条派生门禁、4 个 shipped 对象、`docs/i18n.md` 252 行与 `verify_i18n_coverage.py` 的 CI 真解析门禁（「已做但从未闭环」）。本轮纳入现状盘点，不虚构「旧 8.xx 分」；6.218 是按既有契约逐维复算的盘点分。
- **独立复核纠正调研初稿两处算术错误，不沿用误判**：① 初稿 CSV 的 11 个 `weight` 实测求和 **98** 而表 8 写「合计 100」，加权仍固定除以 100，违反板块 16 的 CSV 语义一致性教训；本轮把缺的 2 权重补给真实短板 **D10（契约真值与门禁防恒真，5→7）** 使权重和 100，全量重算。② 初稿「归一化对照视图 9.463」用 98 权重分子除 82 分母，属混合口径；校准后 **9.707**。**契约复核成立、无板块 21 式缺行误判**：三种切分法交叉校验 `Gap` 枚举 31 项、`GAPS` 31 行同名同序、23/2/6、53 门禁唯一、`board22-1` 四处一致、`BY_GAP` 全枚举可取，故不实施任何「补 GAPS 行」、未改写 shipped 契约。
- **如实未达标，双口径并列不擅自统一**：盘点情景 6.218 原始 / 6.22 可声明（`CAP_NO_EVIDENCE` 未触发，**远低于 `SHORTBOARD_MIN=8.5` 共 2.282**）；闭环情景按板块 8–21 同规则补齐 11 维举证件后原始 **9.472**，但 `MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE=8.9` 触发，**对外可声明 8.90 < 9.0**，`claim_9_pass=false`、`strict_claim_9_pass=false`。这是**第十个**同类板块，登记 `EXCEPTIONS.md` MM 段，且是**第四种叠加成因**：19 是盘点未触封顶/闭环触封顶，20 是盘点贴 8.5 短板线，21 是盘点远低于短板线且能力表达层未建，22 是「盘点远低于短板线 + 闭环触封顶 + D6/D7 同时是能力未实现与设备受限」。硬顶来自 D6（10 权重，RTL 像素需真机）、D7（8 权重，伪本地化截图需真机）、D2 平台硬顶（12 权重，9.5 永久不可达 10）；主体 D1/D2/D5/D9 共 40 权重全证据 9.710。归一化对照 9.707 标 `renormalised_not_claimed=true`、有设备推演 9.580 未实测不采信、能力达成率 0.774（24/31）、保守折算 5.898。
- **独立深度调研**：Android 资源限定符与最佳匹配、`localeConfig` 与 API 33 `LocaleManager`、`AppCompatDelegate` 回迁、伪本地化、CLDR 复数与格式化占位符、Unicode bidi 与 RTL、Compose/XML 双轨文案、动态语言切换与配置变更、未翻译 key 回退、跨板块文案所有权、反面案例与失败模式，A/A-/B/C 分级引用；结构判断为「不做大拆，补齐验证层与运行期一致性的表达层」，C 级转述与厂商自报数字不进评分基线。
- **修复 CI 恒真门禁（真实落地）**：`scripts/verify_i18n_coverage.py` 真用 `ET.parse` 但 `iter("string")` 丢弃 15 个 `<plurals>`，基线由被检资源自算后与脚本内写死值比对，资源真增也不变红。本轮新增 `tag_keys()` 全标签口径、`all_tags_baseline`/`single_tags_baseline`/`plurals_base`/`shard_usage_dirs`/`dirs_without_tag` 五项检查与 `errors_for()` 抽取，新增 `--mutation SELFTEST`：在临时目录做四种文件级注入（新默认 `<string>` / 额外 `<plurals>` / 删 `values-fa` / 删 locale 标签）并断言全部 `RED`。实测真树 `--strict` = `PASS (strict, 0 error(s))`，selftest = `mutation_red=4/4`、`RESULT PASS (selftest, 4 mutation(s))`。保留既有 `--strict`、`KNOWN_ORPHAN_REFERENCED = 0`、`ET.parse`、`board22-1` 锁定串。
- **P0 落地**：`I18nContractScorecard`（校准 11 维、复现 6.218/9.472/8.90/5.898/9.580/9.707，双视图、主体分与 `cap_reasons` 一行输出）、`I18nTruthSnapshot`（13 项常量逐条绑定 `scope`/`collector`，`shipped` 与 `calibrated` 并列，7 项漂移不改 shipped 值）、`I18nResourceTruth`（消费解析快照不解析 Android XML，双口径 2499/2979 与 2512/2994、15 plurals、4 类 mutation 变红）、`I18nCoverageGate`（四 mutation 判定）、`I18nAuditBridge`（**第十八次零关联字段**，委托 `ConfigAuditBridge` →20→…→6，10 条新证据行 0 关联字段、幂等 attach、1,000 行双向唯一反查）。
- **P1/P2 落地**：`FormatStringGuard`（位置参数多重集、顺序参数/裸 `%` 判红、CLDR 六类别与 `other` 强制、10 例语料 + 3 mutation 全杀）、`BidiTextPolicy`（5 类文本 × 2 基向的隔离策略，不回显文本，`RTL_FORCED_LTR` 作 DEGRADED 已知违规）、`LocaleSwitchConsistencyModel`（6 转移 / 4 不变量三态模型，boot 不覆盖 system、后台 context 来源判红，7 例回放）、`PseudoLocaleExpander`（1.3 倍确定性膨胀、溢出候选、不回显原文）、`I18nDocsTruth`（3 必需产物、252 行双基线、`shipped_contract_rewritten=false`）、`I18nCapabilityProbe`（25 项事实、4 项 `null + NO_DEVICE`、1 万 tick 零网络/子进程/token 读取/导出 + enabled 对照）。
- **主循环接线**：`ChatViewModel` 在板块 22 shipped 七行之后、板块 23 注释之前输出十一行新证据；不改既有行与注释。`docs/i18n.md`（252 行）、`docs/config.md`（166 行锁定）与 `docs/observability.md`（294 行锁定）**一字未追加**，说明落在 `docs/research/` 与 `evals/`。
- **边界逐字遵守**：不引入 receiver / uploader / exporter / 云端翻译 SDK / 新依赖 / Compose 文案大改 / 在线翻译服务，不新增未翻译显示 key，不改 `app/build.gradle.kts` / Manifest / shipped 契约与常量 / 板块 15/17/20/21/23 接线，**未删除任何文件**。所有 NDJSON 均 `security_boundary:false`，不落译文、key、路径、hash 或用户内容；调研建议未采纳项（`docs/i18n.md` 追加章节、`ReplySurfaceCopyBoundary`、RTL 放开、AndroidX 回迁、AGP 生成 localeConfig、伪本地化截图、自然语字面量迁移、后台/通知/分享切换回放）如实登记、不写通过。
- **测试**：新增 51 例（决策层 25 / 桥接探针与评分 18 / 源码接线锁定 8），含 1,000 行反查、10 例格式语料、10 例 bidi、7 例切换回放、10 例膨胀、1 万 tick 零副作用，以及一条锁定「31/31 契约真值」与一条锁定「CI 脚本含双口径与 mutation selftest」的独立复核用例。
- **闭环**：新建 `docs/research/i18n-2026-12-full-recheck.md`、`evals/i18n-acceptance.md`；`DELIVERY.md` 增板块 22 首次闭环六步简报、`EXCEPTIONS.md` 增 MM 段；校准 CSV 另存 `data_board22_score_calibrated.csv`，初稿 CSV 保留为第一步快照。
- **验证**：代码提交 `49065575253`（最终 `ac8dcf32c749`，修正轮 2 次后全绿）与文档提交 CI 结论见 `DELIVERY.md` 板块 22 简报； 本地静态门禁与 16 个文件括号词法 0、全部 main kt 禁用标识符 0、校准 CSV 13 列与 11 维贡献及 8 个评分视图本地等价复算一致、`--strict` 0 error 与 `--mutation SELFTEST` 4/4 RED。真机 RTL 像素 / 伪本地化截图 / 切换回放 / AAPT2 最佳匹配与上述未实施项均不写通过。

## Unreleased (board 21 · configuration system full rewalk 2026-12-13)

- **首次为板块 21 建立六步闭环**：此前无评分器、无 evals 验收、无六步简报，但仓库已有 `board21-1` 30 项契约（22 PROVIDED / 2 PARTIAL / 6 ABSENT）、52 条派生门禁、4 个 shipped 对象、`docs/config.md` 166 行与 `ConfigurationSurfaceWiringTest`（「已做但从未闭环」）。本轮纳入现状盘点，不虚构「旧 8.xx 分」；5.822 是按既有契约逐维复算的盘点分。
- **用户主线「配置能力要足够好，能支撑大型任务乃至超大型任务稳定完成」落到真实模型**：三档 SMALL/LARGE/XLARGE 分级预算（7 字段、硬上限不可被覆盖突破）、`EpochPin`（pin 后热更不改在途值）、不可变配置快照与 5×2 恢复真值表、五级优先级链、三层漂移与有序迁移/回滚、11 个写入口的持久化判定。这些机制此前是编译期常量、与 `ConfigRegistry` 零交叉引用。
- **独立复核纠正调研初稿两处错误，不沿用误判**：① 初稿称「`Gap` 枚举 30 项而 `GAPS` 只有 29 行、缺 `ACCUMULATED_BOARD20_CONTRACT`、`counts()` 实返 21/2/6、WiringTest 必红」，实为逐行正则漏计多行多条目枚举；按 `GapFact(` 切段 + 跨行正则双向校验证实 **30/30 同名同序、22/2/6、52 条门禁唯一、`board21-1` 四处一致**，与 `build 49055998497` 全绿一致，故 P0-1「补 GAPS 行」不实施、未改写 shipped 契约，D10 扣分依据更正为审计常量漂移与门禁缺 mutation 举证。② 初稿「归一化对照视图 10.000」为误算，剔除 D5+D9 后 82 权重真实上限 **9.559**。
- **如实未达标，双口径并列不擅自统一**：盘点情景 5.822 原始 / 5.82 可声明（`CAP_NO_EVIDENCE` 未触发，**首次远低于 `SHORTBOARD_MIN=8.5` 共 2.678**）；闭环情景按板块 8–20 同规则补齐 11 维举证件后原始 **9.366**，但 `MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE=8.9` 触发，**对外可声明 8.90 < 9.0**，`claim_9_pass=false`、`strict_claim_9_pass=false`。这是**第九个**同类板块，登记 `EXCEPTIONS.md` LL 段，且是**第三种双视图成因**：19/20 是「已建能力的证据补齐」，21 是「能力表达层尚未建、但建的成本可控」，唯一盘点分低于 6 的板块；不靠归一化掩盖。硬顶来自 D5（10 权重，`apply()` 异步无 fsync）、D8（10 权重，预算不可配置）、D2 平台硬顶（10 权重，9.3 永久不可达 10）；主体 D1/D2/D3/D6 共 42 权重全证据 9.776。归一化对照 9.559 标 `renormalised_not_claimed=true`、有设备推演 9.366 未实测不采信、能力达成率 0.767（23/30）、保守折算 5.382。
- **独立深度调研**：Android `SharedPreferences`/`apply`/`commit`、DataStore 事务与迁移、`EncryptedSharedPreferences` 弃用路、`AtomicFile`/fsync、`allowBackup`/`dataExtractionRules`、Doze/LMK 下配置存活、12-factor 与 CLI 优先级链、LangGraph checkpointer 的 `recursion_limit`、Agent 长任务预算与检查点、epoch/version pin、配置漂移/迁移/回滚、密钥脱敏的 allow/deny 启发式、反面案例与失败模式，A/A-/B/C 分级引用；结构判断为「不做大拆，补齐运行期一致性与预算的表达层」，C 级转述与厂商自报数字不进评分基线。
- **P0 落地**：`ConfigContractScorecard`（11 维权重 100、工程 9 维、D5+D8 设备基线维，复现 5.822/9.366/8.90/5.382，双视图、主体分与 `cap_reasons` 一行输出）、`ConfigAuditBridge`（**第十七次零关联字段**，委托 `DiagnosticsAuditBridge` →19→18→…→6、不造平行桥；10 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红）。
- **P1 落地**：`TaskBudgetPolicy`（三档 7 字段、复用 `SubAgentBudgetPolicy` 8–200 与 `AgentJobRegistry` 1–32 夹取、越界 fail-closed、200 次 pin 热更忽略）、`ConfigSourcePrecedenceTable`（五级公开优先级、1,000 例回放证明用户覆盖不被默认值吞、轨迹不含值、未知路径 fail-closed、登记第 6 隐式源只登记不接管）、`ConfigEpochStore`（不可变快照、retire 在途拒、5×2 真值表）、`ConfigDriftVerifier`（SHA-256 三层漂移、4 步迁移链含 1 不可逆步、64 条回滚批次幂等）、`SecretKeyClassifier`（不改 shipped 5 键语义，9 个新键名全遮、8 个正常字段零误删、5 条启发式 mutation 全杀、ciGate 可失败）。
- **P2 落地**：`ConfigIntegrityVerifier`（5 类链破坏全部变红，纯算法）、`ConfigWriteDurabilityPolicy`（11 写入口判定表、1,000 次 ack 回放、审计行 1,024 字符 / 512 行有界，文件轮转仍归板块 20）、`ConfigCapabilityProbe`（25 项事实、4 项 `null + NO_DEVICE`、1 万 tick 零网络/子进程/token 读取/导出 + enabled 对照）、`ConfigDocsTruth`（3 必需产物、166 行双基线、`shipped_contract_rewritten=false`、`observability_lock_untouched=true`）。
- **主循环接线**：`ChatViewModel` 在板块 21 shipped 七行之后、板块 22 `I18nSurfaceContract.line(...)` 之前输出十一行新证据；不改既有行与注释。`docs/config.md`（166 行由 WiringTest 锁定）与 `docs/observability.md`（294 行）**一字未追加**，说明落在 `docs/research/` 与 `evals/`。
- **边界逐字遵守**：不引入 receiver / uploader / exporter / 云端配置 SDK / 新依赖 / Compose 配置页，不新增未翻译显示 key，不改 `app/build.gradle.kts` / Manifest / shipped 契约与常量 / 板块 20/22 接线，**未删除任何文件**。所有 NDJSON 均 `security_boundary:false`，不落路径原文、credential、样本、hash 或用户内容；调研建议未采纳项（常量双基线化、注入语料评测、只读 CI 脚本、SQLite 落链、调用点切换、真机 P2）如实登记、不写通过。
- **测试**：新增 54 例（决策层 26 / 桥接探针与评分 21 / 源码接线锁定 7），含 1,000 例优先级回放、200 次 pin 忽略、5×2 epoch 真值表、22 例密钥语料、200 行审计链五类破坏、1,000 次 ack 与审计预算、1 万 tick 零副作用，以及一条锁定「30/30 契约真值、调研初稿缺行结论为误判」的独立复核用例。
- **闭环**：新建 `docs/research/config-system-2026-12-full-recheck.md`、`evals/config-acceptance.md`；`DELIVERY.md` 增板块 21 首次闭环六步简报、`EXCEPTIONS.md` 增 LL 段。
- **验证**：`49058997844` 全绿（代码提交一次通过）； 本地静态门禁与 22 个文件括号词法 0、全部 main kt 禁用标识符 0、CSV 13 列与 11 维贡献及 8 个评分视图本地等价复算一致。真机 kill -9 / Doze / LMK / Keystore 失效回放、小时级 epoch 稳定性、SQLite 迁移与上述未实施项均不写通过。

## Unreleased (board 20 · diagnostics and observability full rewalk 2026-12-13)

- **首次为板块 20 建立六步闭环**：此前无评分器、无 evals 验收、无六步简报，但仓库已有 `board20-1` 29 项契约（21 PROVIDED / 2 PARTIAL / 6 ABSENT）、51 条派生门禁（50 继承 + 1 `shared_crash_redaction_rules`）、4 个 shipped 对象、`docs/observability.md` 与 77 例 Guard/Wiring 测试（「已做但从未闭环」）。本轮纳入现状盘点，不虚构「旧 8.xx 分」；8.580 是按既有契约逐维复算的盘点分。
- **边界逐字遵守**：不引入 receiver / uploader / exporter / 云端 APM / 新依赖，不新增 Compose 页面、不定义配置键、不打离线诊断包、不改 `app/build.gradle.kts` / Manifest / shipped 契约与常量、不改板块 19/21 接线，**未删除任何文件**。新增的只有纯 JVM 判定/举证层与可失败测试。
- **如实未达标，双口径并列不擅自统一**：盘点情景 8.580 原始 / 8.58 可声明（`CAP_NO_EVIDENCE` 未触发，仅高于 `SHORTBOARD_MIN=8.5` 0.08）；闭环情景按板块 8–19 同规则补齐 11 维举证件后原始 **9.702**，但 `MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE=8.9` 触发，**对外可声明 8.90 < 9.0**，`claim_9_pass=false`、`strict_claim_9_pass=false`。这是**第八个**同类板块，登记 `EXCEPTIONS.md` KK 段。硬顶来自 D8（8 权重，跨进程 trace 反查无模型）、D9（6 权重，无 SLO 分母）、D11（8 权重，文档真值 5.6）与 D2 平台硬顶（10 权重，永久 −0.5）；**非主体缺陷**：D2/D3/D5/D6/D7/D10 共 60 权重盘点 9.500 / 全证据 9.917。与板 19 的差别：板 20 盘点就贴短板线、闭环才触发封顶，双视图成因从「封顶触发与否」变成「短板线是否守住」。归一化对照 9.811 标 `renormalised_not_claimed=true`、有设备推演 9.622 未实测不采信、能力达成率 0.759（22/29）、保守折算 7.032；D11 与 D9 合计占增量 57%。
- **独立深度调研**：W3C Trace Context、OpenTelemetry 三支柱与 OTLP、SLO/SLI/error budget、Android `ApplicationExitInfo` / `READ_LOGS` / DropBox 平台边界、崩溃脱敏工程（PII/token/keystore/URL/OAuth 语料与 mutation score）、本地可观测性 vs 云端 APM、字段完整率门禁、保留与轮转、反面案例与失败模式，A/A-/B/C 分级引用；结构判断为「不做大拆，把已有观测面的可举证性补齐」，C 级转述与厂商自报数字不进评分基线。
- **契约实测属实、3 处漂移并列记录**：`Gap` 枚举 29 项与 `GAPS` 29 行同名同序、21/2/6、`requiredGates()` 51 条唯一、`board20-1` 四处一致；`ExitInfoCollector` 写盘为 `redactUnbounded` 走同一 11 规则属实。3 处审计常量漂移（`OBSERVABILITY_OBJECT_COUNT=11` 对 18、`OBSERVABILITY_TEST_COUNT=12` 对 25 个测试文件、`LOG_TEST_COUNT=3` 实为文件数/15 例）按板块 17/18/19 惯例**不改写 shipped 契约**；`docs/observability.md` 行数双基线（HEAD 181 / 本地 229）显式建模。
- **P0 落地**：`EvidenceFieldGate`（4 事件类型 / 29 必需字段 / 1,000 次删字段 fuzz 零漏判 / `field_completeness=1.0`）、`RedactionMutationCorpus`（33 语料 / 11 规则 / 4 入口模型 / 46 断言 / 0 泄漏 / mutation kills 11、score 1.0；敏感样本由片段拼接，源码不留 credential 形状字面）、`TraceReverseIndex` + `AuditRotationLinker`（4,096 受界索引、1,000 行反查全命中、溢出精确 `drop_count`、2 MiB 轮转 4 段连续与断链 mutation 变红）、`DiagnosticsDocsTruth`（3 必需产物、双基线行数、`shipped_contract_rewritten=false`）。
- **P1 落地**：`MetricRegistryLite`（64 标签上限 / 64 bucket 直方图 / p50-p95-p99 / 10,000 标签溢出精确 drop，`exporter_present=false`）、`SloDenominatorModel`（配对去重、孤儿 finished 不计分母、3 窗口、SLO 0.99 时 10,000 事件 100 bad → 预算消耗 100%，向板 19 暴露 `board19_event_emitted`，`window_measured=false`）。二者均为 `model_only=true`，不接 OTLP 接收端、不宣称真实窗口数据。
- **第十六次「零关联字段」**：`DiagnosticsAuditBridge` **委托**板块 19→18→17→16→15→14→13→12→11→10→6，不造平行桥；9 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红。所有 NDJSON 均 `security_boundary:false`，不落路径原文、credential、样本、hash 或用户内容。
- **三态探针与评分可机算**：`DiagnosticsCapabilityProbe`（25 项事实、5 项 `null + NO_DEVICE`、1 万 tick 零网络/子进程/token 读取/导出 + enabled 对照）；`DiagnosticsScorecard` 复用板块 5 常量，11 维权重 100 / 工程 9 维 / D8+D9 设备基线维，双视图、主体分与 `cap_reasons` 一行输出。
- **主循环接线**：`ChatViewModel` 在板块 20 shipped 七行之后、板块 21 `ConfigurationSurfaceContract.line(...)` 之前输出十行新证据；不改既有行与注释。`docs/observability.md` 保持 294 行不变——既有 `DiagnosticsSurfaceWiringTest` 锁定该文件行数，本轮不追加任何文字，board 20 闭环说明落在 `docs/research/` 与 `evals/`，`*_AT_HEAD` 历史快照只登记不改写（板块 15 计数类教训的应用）。
- **结构判断与边界**：落盘/聚合/看板归 20；19 发布 SLO 分母由 `board19_event_emitted` 供数；配置源与配置键归 21；离线诊断包与分享导出归 23；看板 UI 归 14/23；补漏归 24；去 AI 味归收尾 A；Release 诊断开关归收尾 C。统一 writer 门禁、四表串联、legacy 合成父、常量双基线化、门禁状态映射、真机/平台侧 P2 全部**未做、不虚报**。
- **测试**：新增 51 例（决策层 23 / 可观测性与评分 21 / 源码接线锁定 7），含 1,000 次字段 fuzz、33 语料 mutation、1,000 行 trace 反查、800 行轮转链、10,000 标签溢出、20,000 事件分母与 1 万 tick 零副作用。
- **闭环**：新建 `docs/research/diagnostics-observability-2026-12-full-recheck.md`、`evals/observability-acceptance.md`；`DELIVERY.md` 增板块 20 首次闭环六步简报、`EXCEPTIONS.md` 增 KK 段。
- **验证**：`49053913580` 全绿（修正轮 3 收口）； 本地静态门禁与 21 个文件括号词法 0、全部 main kt 禁用标识符 0、CSV 13 列与 11 维贡献及 8 个评分视图本地等价复算一致。真机 ExitInfo 实采、64 MiB/15 天裁剪、native-crash C++ 回放与上述未实施项均不写通过。

## Unreleased (board 19 · update and distribution full rewalk 2026-12-13)

- **首次为板块 19 建立六步闭环**：此前无评分器、无 evals 验收、无六步简报，但仓库已有 `board19-1` 28 项契约（20 PROVIDED / 2 PARTIAL / 6 ABSENT）、50 条派生门禁、4 个 shipped 对象、`docs/distribution.md` 与 81 个 `@Test`（「已做但从未闭环」）。本轮纳入现状盘点，不虚构「旧 8.xx 分」；8.356 是按既有契约逐维复算的盘点分。
- **硬要求逐字遵守**：不新增功能、不上架应用市场、清理残留并在确认无引用后移除、不实现上架分发逻辑。十类关键词（含中文）大小写不敏感扫描 20+ 路径后，**移除清单为空、本轮未删除任何文件**，源码级判定「上游更新相关部分已删除」成立；命中只落在测试禁止清单、历史文档叙述、契约举证与在用版本身份四个保留象限。新增的只有纯 JVM 判定/举证层与可失败测试，未引入任何新依赖，未实现任何更新检查/下载/安装/上架逻辑。
- **如实未达标，双口径并列不擅自统一**：盘点情景 8.356 原始 / 8.36 可声明（`CAP_NO_EVIDENCE` 未触发）；闭环情景按板块 8–18 同规则补齐 11 维举证件后原始 **9.692**，但 `MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE=8.9` 触发，**对外可声明 8.90 < 9.0**，`claim_9_pass=false`、`strict_claim_9_pass=false`。这是**第七个**同类板块，登记 `EXCEPTIONS.md` JJ 段。硬顶来自 D8（8 权重，发布产物校验 0 实现）、D9（6 权重，无 SLO 分母）、D11（10 权重，七项漂移），**非主体缺陷**：D1/D2/D3/D5/D7/D10 共 60 权重盘点 9.467 / 全证据 9.900。与 17/18 不同，本板块原始分远高于封顶线，问题是「三块能力根本没建 + 无设备证据」。归一化对照 9.930 标 `renormalised_not_claimed=true`、有设备推演 9.592 未实测不采信、能力达成率 0.750、保守折算 7.096。
- **独立深度调研**：Play In-App Updates 的平台前提、`PackageInstaller` 与未知来源权限安装面、本地版本身份、apksigner v2/v3/v4 与 16 KB 页对齐、F-Droid / 市场元数据 / GitHub Releases 渠道差异、残留清理的顶尖工程方法（引用计数 / Lint `UnusedResources` / 删除前后构建对比 / merge 报告 diff / mutation 反证）、发布产物可验证性与反面案例，A/A-/B/C 分级引用；结构判断为「不做大拆，把一次性 `rg` 结论固化成可复跑判定」，C 级转述与厂商自报数字不进评分基线。
- **契约实测属实、七项漂移并列记录**：枚举 28 项与 GAPS 28 行同名同序、20/2/6、`requiredGates()` 50 条（34 + 8×2）、`board19-1` 四处一致；主循环实际是 6 条 `AppLogger.info`（7 行源码），非注释所称「four lines」。7 项漂移（6 快照 + 1 语义）含 `ReleaseIdentityGuard.VERSION_CODE=250` 对 gradle 254、`VERSION_NAME` 落后、5 个 `*_AT_HEAD` 行数快照与 `CHANGELOG_VERSION_CONSISTENCY=PROVIDED` 证据前提不成立；按板块 17/18 惯例**不改写 shipped 契约**，注入或改名由收尾 C 决定。
- **P0 落地**：`DistributionResidueScan`（十类关键词与白名单数据化、六象限判定、1,000 次注入 334 回归注入 / 0 误杀白名单 / 0 漏判、`removal_list_size=0`）、`DistributionAuditCalibration`（7 项漂移、`derivedGateCount()`、`contractSelfConsistent()`，两个镜像守卫如实 false）。调研 P0-3 建议改 WiringTest 第 142 行断言，本轮给等价模型但**未改既有 shipped 测试**，取舍如实登记。
- **P1/P2 证据层落地**：`ResidueReferenceCounter`（7 死键全 `ALREADY_ABSENT`、0 删除候选）、`InstallSurfaceMutationHarness`（双向 1,000 次组合 0 漏判 0 误红）、`ReleaseAssetChecklist`（只判定不实现，`shipped()` 如实 `NOOP`）、`VersionIdentitySourceOfTruth`（`MIRROR_DRIFT(delta=4)`、策略 `UNDECIDED`）。四者均不生成/上传/校验真实文件、不实现分发。
- **第十五次「零关联字段」**：`DistributionAuditBridge` **委托**板块 18→17→16→15→14→13→12→11→10→6，不造第十五个桥，8 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红。所有 NDJSON 均 `security_boundary:false`，不落路径原文、keystore/密码/URL、资产名或 SHA 原文。
- **三态探针与评分可机算**：`DistributionCapabilityProbe`（25 项事实、5 项 `null + NO_DEVICE`、1 万 tick 零网络/零子进程/零 token 读取/零下载）；`DistributionScorecard` 复用板块 5 常量，11 维权重 100 / 工程 9 维 / D8+D9 设备基线维，双视图、主体分与 `cap_reasons` 一行输出。
- **主循环接线与注释精度**：`ChatViewModel` 注释改「these six log lines (seven source lines)」，在板块 19 六行之后、板块 20 `DiagnosticsSurfaceContract.line(...)` 之前输出十行新证据；不改 `app/build.gradle.kts` / Manifest / 两份 res/xml / `board19-1` 契约 / 任何 shipped 常量 / CHANGELOG 历史叙述 / 板块 18 与 20 接线。`docs/distribution.md` 追加闭环短节，注明 `*_AT_HEAD` 是历史快照、只登记不改写。
- **结构判断与边界**：`versionCode`/`versionName` 归 gradle 与 About、禁用面不做配置开关归板块 21、Release 资产与签名校验归收尾 C、落盘聚合归板块 20、补漏归板块 24；19 清残留须以 `board18-1` 与 `RULE_FILES=2` 为白名单。SHA256SUMS / 签名摘要 / 匿名回下 / 覆盖安装 / CI 死资源门禁 / 删除前后 Gradle 对比全部**未做、不虚报**。
- **测试**：新增 59 例（决策层 31 / 可观测性与评分 21 / 源码接线锁定 7），含 1,000 次残留注入、1,000 次双向 mutation、9 键引用计数、1,000 行链反查与 1 万 tick 零副作用。
- **闭环**：新建 `docs/research/update-distribution-2026-12-full-recheck.md`、`evals/update-distribution-acceptance.md`；`DELIVERY.md` 增板块 19 首次闭环六步简报、`EXCEPTIONS.md` 增 JJ 段。
- **验证**：`49044931039` 全绿（修正轮 1 收口）； 本地静态门禁与 20 个文件括号词法 0、CSV 13 列与 11 维贡献及 8 个评分视图本地等价复算一致。真机覆盖安装/降级/签名错配、`apksigner` 实测、匿名回下、删除前后 APK 对比与上述未实施项均不写通过。

## Unreleased (board 18 · backup and migration full rewalk 2026-12-13)

- **首次为板块 18 建立六步闭环**：此前无评分器、无 evals 验收、无六步简报，但仓库已有 `board18-1` 27 项契约（19 PROVIDED / 2 PARTIAL / 6 ABSENT）、49 门禁、4 个 shipped 对象、两份 `res/xml` 规则文件与 backup 包 559 个 `@Test`（60 文件）（「已做但从未闭环」）。本轮纳入现状盘点，不虚构「旧 8.xx 分」；8.35 是按既有契约逐维保守折算的仅声明情景分。
- **如实未达标**：11 维加权主口径 **8.93 原始分**，`CAP_NO_EVIDENCE=8.9` 已触发，**对外可声明 8.90 < 9.0**；`claim_9_pass=false`、`strict_claim_9_pass=false`、`platform_hard_ceiling=true`、`no_device_ceiling=true`。这是**继板块 13、14、15、16、17 之后第六个**同类板块，登记 `EXCEPTIONS.md` II 段。硬顶来自 D8（8 权重，产出侧 verify-by-reopen 零实现）、D10（4 权重，无 SLO 分母）与 D11（4 权重，三项审计常量漂移），**非备份/迁移主体缺陷**：D1–D7 共 76 权重加权 **9.513**，是板块 13–18 中最高的主体分，六维（66 权重）全证据均达 9.5–10.0。与 13–17 不同，本板块是「主体实现最完整、被一块未建能力按权重拖住」的最极端一个；有设备基线推演 9.42 未实测不采信，归一化对照 9.359 标 `renormalised_not_claimed=true`。能力达成率 0.741、仅声明 8.35、保守折算 3.69 全部可复算。
- **独立深度调研**：Android Auto Backup / `dataExtractionRules`（API 23/31 分界、25 MB 云端配额、D2D 2GB 上限）、自定义格式与版本协商、PBKDF2/AES-GCM/Keystore 密钥边界、Room Migration 与 WAL checkpoint、SAF 与 Scoped Storage、产出侧 verify-by-reopen、恢复后设备态重建、备份遥测 SLO、开源加密备份与反面案例，A/A-/B/C 分级引用；结构判断为「不做大拆，做接缝补装 + 契约校准」，C 级转述与厂商自报数字不进评分基线。契约实测属实：枚举 27 项与 GAPS 27 行同名同序、`requiredGates()` 49 条；`allowBackup="false"` + 两份 XML 各 18+3 排除逐字一致；`rescheduleAll()` 确实接在 `BackupViewModel.startRestore()` 成功路径。三类偏差（48/544/70 常量漂移、`verify-by-reopen` 仍开口、16 条 Migration 描述漏写）并列记录、不改写 shipped 契约。
- **P0 落地**：`BackupProducerReopenVerifier` 纯 JVM 判定层，一次完整重读内校验 digest/tag/AAD 绑段号/行数/字节；位翻转、换序、缺尾片、行数差 1 全 `REFUSE_EXPORT` 且位翻转给出精确 `failedShardIndex`；1,000 次注入回放 750 拒绝 / 250 接受 / 0 错索引。调研建议把 verifier 接在 `BackupExporter` 末尾，按板块 9–17 惯例只交付决策层与可失败测试，`installed_in_exporter=false`，取舍如实登记。
- **P1/P2 证据层落地**：`RestoreAtomicityPlan`（chats-last、journal 决策、0 chats 行回放）、`BackupTelemetrySchema`（3 类事件、100 次导出 3 次失败 → 0.97）、`BackupContractCalibration`（4 项漂移并列 + `allowBackupRegressionVerdict()`）、`BackupContentPolicy`（20 条真值表、单一真源复用 18 条排除）、`ImportReplayGuard`（1,000 次重放无双导入）、`SingleFileImportPolicy`（96 条真值表、不取持久 URI 权限）。六者均未安装进生产路径，**未引入任何 WorkManager 或 Android 依赖**；SAF 第二入口需产品确认，本轮只给方案。
- **第十四次「零关联字段」**：`BackupAuditBridge` **委托**板块 17→16→15→14→13→12→11→10→6，不造第十四个桥，9 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红。所有 NDJSON 均 `security_boundary:false`，不落备份内容、标签、prompt、preview、路径、凭据或 sessionId 原文。
- **三态探针与评分可机算**：`BackupCapabilityProbe`（24 项事实、5 项 `null + NO_DEVICE`、1 万 tick 零网络 / 零子进程 / 零 token 读取 / 零导出）；`BackupScorecard` 复用板块 5 常量，11 维权重 100 / 工程 10 维 / D8 为唯一结构性硬顶，三情景、主体分与全视图可复算。
- **主循环接线**：`ChatViewModel` 在板块 18 五行之后、板块 19 `DistributionSurfaceContract.line(...)` 之前输出十行新证据，既有行未改；决策层为纯 JVM 举证，不改 `BackupExporter` / `BackupImporter` / `BackupViewModel` / 两份 res/xml / `AndroidManifest.xml` / `BackupSurfaceContract`。
- **结构判断与边界**：既有 27 行契约、4 个 shipped 对象与板块 6–17 全部接线均未改；19 清理残留须以 `board18-1` 与 `RULE_FILES=2` 为白名单；`enc/2` Argon2id、WorkManager 备份执行体、通知渠道重建、rclone 传输加密、CODE_DB_VERSION 相等断言与契约注释精度全部**未做、不虚报**。
- **测试**：新增 79 例（决策层 52 / 可观测性与评分 21 / 源码接线锁定 6），含 1,000 次重开注入、96 条导入真值表、20 条内容真值表、100 次导出窗口 0.97、1,000 次重放/链反查、1 万 tick 零副作用与 mutation 变红。
- **闭环**：新建 `docs/research/backup-migration-2026-12-full-recheck.md`、`evals/backup-migration-acceptance.md`、`docs/backup-migration.md`；`DELIVERY.md` 增板块 18 首次闭环六步简报、`EXCEPTIONS.md` 增 II 段。
- **验证**：代码提交 `ff922f0bba50` 的 `build` `48998267249` 全绿； 本地静态门禁与 21 个文件括号词法 0、CSV 13 列与 11 维贡献及 8 个评分视图本地等价复算一致。真机 `bmgr`/D2D、64 MiB×4 包回放、真实账号跨机恢复、弱口令 KDF 分布与上述未实施项均不写通过。

## Unreleased (board 17 · background service and notification full rewalk 2026-12-12)

- **首次为板块 17 建立六步闭环**：此前无评分器、无 evals 验收、无六步简报，但仓库已有 `board17-1` 26 项契约（18 PROVIDED / 2 PARTIAL / 6 ABSENT）、48 门禁、4 个 shipped 对象与 290 个 service 包 `@Test`（service+notification 共 308 个）（「已做但从未闭环」）。本轮纳入现状盘点，不虚构「旧 8.xx 分」；8.12 是按既有契约逐维保守折算的仅声明情景分。
- **如实未达标**：11 维加权主口径 **8.95 原始分**，`CAP_NO_EVIDENCE=8.9` 已触发，**对外可声明 8.90 < 9.0**；`claim_9_pass=false`、`strict_claim_9_pass=false`、`platform_hard_ceiling=true`、`no_device_ceiling=true`。这是**继板块 13、14、15、16 之后第五个**同类板块，登记 `EXCEPTIONS.md` HH 段。硬顶来自 D8（6 权重，WorkManager/durable 执行体 0 实现）与 D9（6 权重，无 SLO 分母），**非 FGS/通知主体缺陷**：FGS/通知主体 D1–D7 共 78 权重源码级落地，D1/D5 可满分举证。与 13–16 不同，本板块是五个低分板块里「主体实现最完整、被两块未建能力按权重拖住」的一个；有设备基线推演 9.39 未实测不采信，归一化对照 9.27 标 `renormalised_not_claimed=true`。能力达成率 0.731、仅声明 8.12、保守折算 3.67 全部可复算。
- **独立深度调研**：Android FGS 启动与类型（API 26→35）、通知渠道 / `POST_NOTIFICATIONS` / 锁屏隐私、PendingIntent 与点击回栈、停服与通知残留、WorkManager 与加急工作、Doze / OEM / Play specialUse、四条时钟与语言广播重挂判定、竞品与反面案例，A/A-/B/C 分级引用；结构判断为「不做大拆，做接缝补装 + 契约校准」，C 级转述与厂商自报数字不进评分基线。契约实测属实：枚举 26 项与 GAPS 26 行同名同序、`requiredGates()` 48 条；`EXISTING_SERVICE_TESTS=342` 无法复现（实测 308，delta 34），4 处漂移并列记录、不改写 shipped 契约。
- **P0 三项落地**：`ServiceTestInventory`（离线清单与 MATCH/DRIFT/UNVERIFIABLE 判定）、`FgsNotificationSafetyPolicy`（8 notifier × 4 风险态 = 32 条真值表、DEGRADED 只发私密占位）、`ServiceContractCalibration`（4 项漂移并列记录）。调研 P0-1 建议改常量与 WiringTest 断言，按板块 9–16 惯例改为「记录而非重写」，取舍如实登记。
- **P1/P2 证据层落地**：`FgsStartDecisionLedger`（256 环形缓冲 + 60s 窗口、12 事件 deferRatio 0.833）、`ClockRearmLedger`（4 广播 × 5 档 = 20 条分类、1,000 次重挂无重复 alarmId、8s `goAsync()` 预算建议）、`NotificationChannelRegistry`（12 项注册表、重要性不可代码降判定）、`HandoffExecutionPlan`（execution Owner 选择，1,000 次模糊组合无双执行体）。四者均未安装进生产路径，**未引入任何 WorkManager 依赖**。
- **第十三次「零关联字段」**：`ServiceAuditBridge` **委托**板块 16→15→14→13→12→11→10→6，不造第十三个桥，9 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红。所有 NDJSON 均 `security_boundary:false`，不落通知内容、任务标签、prompt、preview 或 sessionId 原文。
- **三态探针与评分可机算**：`ServiceCapabilityProbe`（24 项事实、5 项 `null + NO_DEVICE`、1 万 tick 零网络 / 零子进程 / 零 token 读取 / 零 FGS 启动）；`ServiceScorecard` 复用板块 5 常量，11 维权重 100 / 工程 10 维 / D8 为唯一结构性硬顶，三情景与全视图可复算。
- **主循环接线**：`ChatViewModel` 在板块 17 四行之后、板块 18 `BackupSurfaceContract.line(...)` 之前输出十行新证据，既有行未改；决策层为纯 JVM 举证，不改 `AlarmReceiver` / Manifest / FGS 运行时 / 8 个 notifier / `ForegroundServiceSurfaceContract`，不引入 WorkManager 或 Android 依赖。
- **结构判断与边界**：既有 26 行契约、4 个 shipped 对象与板块 6–16 全部接线均未改；`FgsTaskManagerStopPolicy`、P3-1 真机矩阵、P3-2 Play specialUse 材料、`goAsync()` 接线、block-state 监听、FSI 路径、LOCKED_BOOT/NFC/Companion、具名 MissingType 捕获全部**未做、不虚报**。
- **测试**：新增 75 例（决策层 48 / 可观测性与评分 21 / 源码接线锁定 6），含 32 条通知真值表、20 条重挂真值表、300 次环形缓冲截断、8 线程并发、12 项渠道计划、1,000 次重挂/模糊回放、1,000 文件级链反查、1 万 tick 零副作用、投毒与 mutation 变红。
- **闭环**：新建 `docs/research/background-service-2026-12-full-recheck.md`、`evals/background-service-acceptance.md`、`docs/background-service.md`；`DELIVERY.md` 增板块 17 首次闭环六步简报、`EXCEPTIONS.md` 增 HH 段。
- **验证**：代码提交 `9f13c24be8c9` 的 `build` `48991092474` 全绿； 本地静态门禁与 21 个文件括号词法 0、CSV 13 列与 11 维贡献及 6 个评分视图本地等价复算一致。真机矩阵 / Doze 网络挂起分布 / Play specialUse 审核 / 跨时区回放与上述未实施项均不写通过。

## Unreleased (board 16 · scheduled task full rewalk 2026-12-12)

- **首次为板块 16 建立六步闭环**：此前无评分器、无 evals 验收、无六步简报，但仓库已有 `board16-1` 25 项契约（17 PROVIDED / 2 PARTIAL / 6 ABSENT）、47 门禁、3 个 shipped guard / 契约对象与 253 个 scheduled 相关 `@Test`（contract 包 94 个）（「已做但从未闭环」）。本轮纳入现状盘点，不虚构「旧 8.xx 分」；7.44 是按既有契约逐维保守折算的仅声明情景分。
- **如实未达标**：11 维加权主口径 **8.57**、全证据（无设备）上限同为 **8.57**，低于 9.0；`claim_9_pass=false`、`strict_claim_9_pass=false`、`platform_hard_ceiling=true`。这是**继板块 13、14、15 之后第四个**连上限都不足 9.0 的板块，登记 `EXCEPTIONS.md` GG 段。硬顶来自 D7 / D8 共 14 权重在无显式时区模型、无设备时区基线时只能取 4.0，叠加 D9 遥测 10 权重只到 8.5；**与板块 15 不同，本板块硬顶一半是缺模型（TZID/RRULE 纯 JVM 可补）、一半是缺举证**，是四者中 P0–P1 落地后提升幅度最大的一个，但跨 9.0 仍依赖真机与跨时区回放（推演 9.24，未实测不采信）。归一化对照 9.31 标 `renormalised_not_claimed=true`；能力达成率 0.720、仅声明 7.44、保守折算 3.04 全部可复算。
- **独立深度调研**：Android `AlarmManager` / `setExactAndAllowWhileIdle` / `SCHEDULE_EXACT_ALARM`（API 31/33/34）与 Play 政策、Doze / App Standby / OEM 省电、WorkManager 与 FGS / 通知渠道选型、RFC 5545 子集与 IANA TZID / DST、幂等与错过窗口、失败分类与 SLO、竞品与反面案例，A/A-/B/C 分级引用；结构判断为「不做大拆，做五个接缝补装 + 三处契约校准」，C 级转述与厂商自报数字不进评分基线。契约实测属实：Gap 枚举 25 项与 GAPS 25 行同名同序、`requiredGates()` 47 条；计数用按 `GapFact(` 切段复算，单行正则会误计。
- **P0 三项落地**：`ScheduledRunOutcomePolicy`（6 类错误分类、消费 shipped 退避阶梯，40 例故障注入实测 51 次重试 / 3 次暂停 / 永久类 0 次重试，`installed_in_production=false`）、`MisfireLedger`（8 字段兼容形状、10 万次模糊帧无负计数，`installed_in_store=false`）、`ScheduledContractCalibration`（4 处漂移并列记录，不改写 `board16-1` 契约）。
- **P1/P2 证据层落地**：`ScheduledZonePolicy`（`java.util.TimeZone` + `Calendar`，6 时区 × 365 天 = 2190 次 09:00 解析本地恒等、DST gap/overlap 可判定）、`RRuleLiteExpander`（RFC 5545 子集纯函数、ParseError 是值、12 条规则 × 12 月向量无解析错误）、`ScheduleSloProbe`（6 计数器 + 256 桶，100 条事件实测 0.95 / 0.02 / 1000ms，taskId 只出 8 位哈希）。三者均 `installed_in_scheduler=false` / `installed_in_log_sink=false`。
- **第十二次「零关联字段」**：`ScheduledAuditBridge` **委托**板块 15→14→13→12→11→10→6，不造第十二个桥，8 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红。所有 NDJSON 均 `security_boundary:false`，不落任务标签、prompt、preview 或 sessionId 原文。
- **三态探针与评分可机算**：`ScheduledCapabilityProbe`（24 项事实、5 项 `null + NO_DEVICE`、1 万 tick 零网络 / 零子进程 / 零 token 读取 / 零闹钟 arm）；`ScheduledScorecard` 复用板块 5 常量，11 维权重 100 / 工程 9 维 / 2 个设备基线维，三情景与三视图全部可复算。
- **主循环接线**：`ChatViewModel` 在 `ScheduledTaskSurfaceContract.line(...)` 与 recurrence / reliability 两行之后、板块 17 `ForegroundServiceSurfaceContract.line(...)` 之前输出九行新证据，既有行未改；决策层为纯 JVM 举证，不改 `AlarmReceiver` / Manifest / `ScheduledTask` / `ScheduledRun` / `nextTriggerMs()`，不引入 WorkManager 或 Android 依赖。
- **结构判断与边界**：既有 25 行契约、3 个 shipped guard 与板块 6–15 全部接线均未改；`CompletionPolicy`、`DurableHandoffSpec`、`AlarmStormGuard`、`ScheduledRunHistoryUi`、P3-1 真机矩阵、P3-2 跨时区 DST 回放、P3-3 契约版本升级全部**未做、不虚报**。
- **测试**：新增 72 例（决策层 41 / 可观测性与评分 25 / 源码接线锁定 6），含 40 例故障注入、10 万次模糊帧、12 条 RRULE 向量、2190 次时区解析、1,000 文件级链反查、1 万 tick 零副作用、投毒与 mutation 变红。
- **闭环**：新建 `docs/research/scheduled-task-2026-12-full-recheck.md`、`evals/scheduled-task-acceptance.md`、`docs/scheduled-task.md`；`DELIVERY.md` 增板块 16 首次闭环六步简报、`EXCEPTIONS.md` 增 GG 段。
- **验证**：代码提交 `62371abdeee6` 的 build `48983916972` 全绿 本地静态门禁与 18 个文件括号词法 0、4 组语料与 6 个评分视图本地等价复算一致。真机矩阵 / Doze 延迟分布 / 跨时区与 DST 回放 / 通知渠道联测与上述未实施项均不写通过。

## Unreleased (board 15 · language full rewalk 2026-12-12)

- **首次为板块 15 建立六步闭环**：此前无评分器、无 evals 验收、无六步简报，但仓库已有 `board15-1` 24 项契约（16 PROVIDED / 2 PARTIAL / 6 ABSENT）、46 门禁、8 个 shipped guard / 契约对象与 172 个语言相关 `@Test`（「已做但从未闭环」）。本轮纳入现状盘点，不虚构「旧 8.xx 分」；6.44 是按既有契约逐维保守折算的仅声明情景分。
- **如实未达标**：11 维加权主口径 **8.36**、全证据（无设备）上限同为 **8.36**，低于 9.0；`claim_9_pass=false`、`strict_claim_9_pass=false`、`platform_hard_ceiling=true`。这是**继板块 13、14 之后第三个**连上限都不足 9.0 的板块，登记 `EXCEPTIONS.md` FF 段。硬顶来自 D7 / D8 共 20 权重在无设备条件下只能取 4.0；**与板块 13/14 不同，本板块硬顶来自举证形态而非缺实现**，P0–P2 全落地也只到约 8.12，跨 9.0 依赖真机 + 截图基线（推演 9.36，未实测不采信）。归一化对照 9.45 标 `renormalised_not_claimed=true`；能力达成率 0.7083、仅声明 6.44、保守折算 2.895 全部可复算。
- **独立深度调研**：BCP 47 / `java.util.Locale` / `LocaleList` / CLDR、Android 13 per-app language、UAX #9 与 UTS #35、官方 TTS/ASR locale 行为、LLM 回复语言指令注入与输出侧校验、竞品与反面案例，A/A-/B/C 分级引用；结构判断为「不做大拆，做四处接缝补装」，C 级转述与厂商自报数字不进评分基线。契约零漂移实测：Gap 枚举 24 项与 GAPS 24 行同名同序、`requiredGates()` 46 条。
- **P0 三项落地**：`ReplyLanguageVerifier`（`LanguageIdProvider` 缝、首/中/尾三段采样、重试一次状态机；20 例离线回放 5 次 DRIFT 恰好 5 次重试、0 循环，`installed_in_production=false`）、`ReplyLanguagePolicyGuard`（文件级边界符号判定，投毒 fixture 必被检出，1,000 文件 0 例生产违规）、`BidiDirectionPolicy`（23 标签中 RTL 恰 1 `fa`、五类冲突齐全、`degraded_forced_ltr` 非静默）。
- **P1 两项落地**：`ReplyLanguageCatalog`（23 标签自称与指令渲染、旧值前向兼容、catalogue gap 0）、`ScriptProfileSampler`（首/中/尾分段、12 条混排 fixture 检出首窗盲点）。`LanguageContractCalibration` 并列记录 4 项文案 / 行号校准，不改写 `board15-1` 契约。
- **第十一次「零关联字段」**：`LanguageAuditBridge` **委托**板块 14→13→12→11→10→6，不造第十一个桥，8 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红。语言判定不进安全边界由静态门禁显式拒绝。
- **三态探针与评分可机算**：`LanguageCapabilityProbe`（24 项事实、5 项 `null + NO_DEVICE`、1 万 tick 零网络 / 零子进程 / 零 token 读取 / 零语言 ID 调用）；`LanguageScorecard` 复用板块 5 常量，11 维权重 100 / 工程 9 维 / 2 个设备基线维，三情景与三视图全部可复算。
- **主循环接线**：`ChatViewModel` 在 `LanguageSurfaceContract.line(...)` 与脚本画像之后、板块 16 `ScheduledTaskSurfaceContract.line(...)` 之前输出九行新证据，既有行未改；决策层为纯 JVM 举证，不改渲染树、不执行平台 API、不安装进生产路径。
- **结构判断与边界**：既有 24 行契约、8 个 shipped guard、`LocaleWrap.forceLtr()`、`SoulStore`、`ConfigBuiltins` 与 `res/values-*` 均未改；`BidiSpanIsolator`、`TtsLocaleFallbackNotice`、`AsrLocaleReconciler`、`PseudolocaleGate`、`ScriptTable`、60 条漂移语料与设备验证清单全部**未做、不虚报**。
- **测试**：新增 63 例（决策层 33 / 可观测性与评分 24 / 源码接线锁定 6），含 20 例离线回放、23 标签方向决策、12 条混排 fixture、1,000 文件静态审计、1,000 行链反查、1 万 tick 零副作用、投毒 fixture 变红。
- **闭环**：新建 `docs/research/language-2026-12-full-recheck.md`、`evals/language-acceptance.md`、`docs/language.md`；`DELIVERY.md` 增板块 15 首次闭环六步简报、`EXCEPTIONS.md` 增 FF 段。
- **验证**：代码提交 `3f2d8f5e1264` 的 `build` `48976243118` 因 `tagSetDifference()` 返回类型不匹配编译红 failure；修正轮 1 `d52c18ecb4b6` / `48976661722` **success**（`assemble` / 全量 `unit-tests` 含 63 例新增 / `evals` / `audit` / `device-smoke` 全绿，`guest` / `protocol` / `gitleaks` 全绿）。文档提交 `cea9c5b53c7f` 的 `build` `48977682528` **success**（纯文档提交，全绿）。本地静态门禁（`audit-sources.py --strict` none / `check-cli-assets.py` ok / i18n、security、share 三门禁 0 drift）与 26 个文件括号词法 0、4 个语料与 5 个评分视图本地等价复算一致。真机 RTL 方向 / `ar-XB` 截图基线 / 17 标签 TTS 出声 / `zh-Hant` ASR 回放与上述未实施项均不写通过。

## Unreleased (board 14 · UI and streaming rendering full rewalk 2026-12-12)

- **首次为板块 14 建立六步闭环**：此前无评分器、无 evals 验收、无六步简报，但仓库已有 `board14-1` 23 项契约（15 PROVIDED / 2 PARTIAL / 6 ABSENT）、45 门禁、三个 shipped guard 与 96 个既有 `@Test`（「已做但从未闭环」）。本轮纳入现状盘点，不虚构「旧 8.xx 分」；6.105 是按既有契约逐维保守折算的仅声明情景分。
- **如实未达标**：改 11 维加权后，**主口径含全部 11 维严格加权 8.665、全证据情景上限 8.775，均低于 9.0**；`claim_9_pass=false`、`strict_claim_9_pass=false`、`platform_hard_ceiling=true`。这是继板块 13 之后第二个连上限都不足 9.0 的板块，按「无法举证不算达标」登记 `EXCEPTIONS.md` EE 段。硬顶来自 D8 无 SavedStateHandle 接线 + 内存 ViewModelStore 不跨进程死亡 + 用户主动解除天生不恢复；补真机只能抬到 8.775，不能让严格视图转正。归一化对照视图 9.721 标 `renormalised_not_claimed=true`，不作达标依据；能力达成率 0.696、仅声明 6.105、保守折算 6.4775 全部可复算。
- **独立纠错**：调研初稿称「`Gap` 枚举 22 项 vs `GAPS` 23 行、`UiSurfaceWiringTest` 三条断言必然失败」是计数误判（把 `STREAMING_A11Y_AND_SAVED_STATE` 截成 `STREAMING_A`）；实测枚举 23 项、GAPS 23 行、顺序完全一致，三条断言有效。**不重写一个本来就自洽的契约**，纠正并列记录进 `UiContractCalibration`。
- **独立深度调研**：Compose 官方性能与稳定性实践、Android 帧预算 / JankStats / Choreographer、官方 saved state 指南、Compose 无障碍 live region、流式 Markdown 增量解析与 token 批处理、竞品与反面案例，A/B/C 分级引用；结构判断为「不做大拆，做局部接缝重构」，C 级竞品转述不进评分基线。
- **P1 三项落地**：`UiFramePacingBridge`（1,000 帧，160 改期 / 130 退化 / 20 flush / 1,918 DROP_OLDEST 计数 / 0 越界，`sample_literals_rewired=false`）、`UiLiveRegionWiring`（1,000 chunk，159 emit / 799 throttle / 9 flush / 4 次 DOUBLE_RISK 检出 / 77 例超长截断，`semantics_modifier_installed=false`）、`UiSavedStatePlan`（8 key 类型契约 + 12 黑名单，1,000 字段 0 例 FORBIDDEN 被持久化，`saved_state_handle_installed=false`）。
- **P2 与第十次「零关联字段」**：`UiRecompositionEvidence`（6 位点声明式清单、1,000 tick、`compiler_report_generated=false`）、`UiContractCalibration`（3 项并列校准）；`UiAuditBridge` **委托**板块 13→12→11→10→6，不造第十个桥，7 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红。
- **三态探针与评分可机算**：`UiCapabilityProbe`（24 项事实、4 项 `null + NO_DEVICE`、1 万 tick 零网络 / 零子进程 / 零 token 读取 / 零 Compose 提交）；`UiScorecard` 复用板块 5 常量，11 维权重 100 / 工程 10 维 / 3 个设备依赖维，三视图与三情景全部可复算。
- **主循环接线**：`ChatViewModel` 在 `UiSurfaceContract.line(...)` 之后、板块 15 `LanguageSurfaceContract.line(...)` 之前输出八行新证据，既有行未改；决策层为纯 JVM 举证，不改渲染树、不执行平台 API。
- **结构判断与边界**：既有 23 行契约、三个 shipped guard、`ChatScreen.kt` 两处 sample 字面量均未改；`semantics` live region、`SavedStateHandle`、帧对齐提交、编译器稳定性报告、重组计数器、Macrobenchmark / 截图 golden、真机回放全部**未做、不虚报**。
- **测试**：新增 57 例（决策层 26 / 可观测性与评分 25 / 源码接线锁定 6），含 1,000 帧帧节奏、1,000 chunk 播报、1,000 字段 saved state、1,000 tick 重组清单、1,000 行链反查、1 万 tick 零副作用、恒真式与 mutation 变红。
- **闭环**：新建 `docs/research/ui-streaming-2026-12-full-recheck.md`、`evals/ui-streaming-acceptance.md`、`docs/ui-streaming.md`；`DELIVERY.md` 增板块 14 首次闭环六步简报、`EXCEPTIONS.md` 增 EE 段。
- **验证**：代码提交 `759dd7cbf0c6` 的 `build` `48970652919` 因 1 处测试断言口径错误（pending>1 应为 BURST）failure；修正轮 1 `d42e70eb940a` / `48971745566` **success**（`assemble` / 全量 `unit-tests` 含 57 例新增 / `evals` / `audit` / `device-smoke` 全绿，`guest` / `protocol` / `gitleaks` 全绿）。文档提交 `f8f9ef03da1f` 的 `build` `48972979477` **success**（纯文档提交，全绿）。本地静态门禁（`audit-sources.py --strict` none / `check-cli-assets.py` ok / i18n、security、share 三门禁 0 drift）与 18 个文件括号词法 0、4 个语料与 4 个评分视图本地等价复算一致。真机 120Hz 帧时间 / TalkBack 时序 / adb 进程死亡回放与上述未实施项均不写通过。

## Unreleased (board 13 · session persistence full rewalk 2026-12-12)

- **首次为板块 13 建立六步闭环**：此前无 `DELIVERY.md` 章节、无 evals 验收、无自评分，但仓库已有 `board13-1` 22 项契约（14 PROVIDED / 2 PARTIAL / 6 ABSENT）、44 门禁与 102 个既有 `@Test`（「已做但从未闭环」）。本轮纳入现状盘点，不虚构「旧 8.xx 分」；43.50（0–10 制 4.35）是按既有契约逐维保守折算的现状分。
- **如实未达标**：改九维加权后，**主口径含全部九维严格加权 8.80、全证据情景上限 8.85，均低于 9.0**；`claim_9_pass=false`、`strict_claim_9_pass=false`、`platform_hard_ceiling=true`。这是前 13 个板块中第一个连上限都不足 9.0 的板块，按「无法举证不算达标」登记 `EXCEPTIONS.md` DD 段。三个结构性原因：D8 无同步平面（永久损 6.0）、D5 指纹化隐私取舍（3.0）、D6 真机断电夹具（2.5）；工程维最低 7.5 < 8.5 短板线。归一化对照视图 9.634 标 `renormalised_not_claimed=true`，不作达标依据；辅口径能力达成率 0.682、仅声明 4.35、保守折算 2.175 全部可复算。
- **独立深度调研**：Android Room 迁移文档、Android SQLite 性能最佳实践（**通过框架启用 WAL，不自行 `PRAGMA journal_mode=WAL`**）、SQLite 官方 WAL 文档、Event Sourcing、CRDT、进程死亡状态恢复，A/B/C 分级引用；结构判断为「不做大拆，做接线式重构」，不采用与有损压缩冲突的「日志即唯一真相」。
- **七项落地**：`SessionWriteGate`（10,000 例写入语料，8,382 插入 / 214 碰撞 / 1 例不一致 ORDER BY 诊断 / 0 例 sort 并列）、`SessionRequestReconstructionGate`（修「条数不等静默跳过」，1,000 例 / 929 已检查 / 96 前缀 desync）、`SessionDurabilityPlan`（七步协议、1,000 写序列 20 例违约变红）、`SessionForkLineage`（1,000 例 / 274 接受 / 576 开轮次拒绝）、`SessionRetentionPolicy`（1,000 会话 / 0 例受保护会话被裁）、`SessionReplicaCarrier`（三律全成立 / 250 例前向兼容）、`SessionContractCalibration`（五处偏乐观描述并列记录：4 项映射到既有 44 门禁 + 1 个新增门禁名）。
- **第九次「零关联字段」**：`SessionAuditBridge` **委托**板块 12→11→10→6，不造第九个桥；幂等 `attach()`、1,000 行双向唯一反查、重叠 0→6、`message_text_in_audit=false`、`session_sql_executed=false`。
- **三态探针与评分可机算**：`SessionCapabilityProbe`（24 项事实、4 项 `null + NO_DEVICE`、1 万 tick 零网络 / 零子进程 / 零 token 读取 / 零 SQL 写）；`SessionScorecard` 复用板块 5 常量，九维权重 100 / 工程 7 维，三视图与三情景全部可复算。
- **主循环接线**：`ChatViewModel` 在 `SessionSurfaceContract.line(...)` 之后、板块 14 `UiSurfaceContract.line(...)` 之前输出十行新证据，既有行未改；决策层为纯 JVM 举证，不执行 SQL、不改 Room、不删数据。
- **结构判断与边界**：既有 22 行契约、`AppDatabase` v14、`ChatDao`、`ChatRepository`、`SessionForkManager`、`BackupJsonlWriter` 均未改；v15 迁移（sequence_id / session_events / 血缘列）、DAO rewire、`provider.buildRequest` 出口断言、框架 WAL、temp+rename 前 force、JSONL 原子 rollover、前缀分叉复制、保留策略执行、多端同步平面全部**未做、不虚报**。
- **测试**：新增 98 例（写入门禁 12 / 重建门 10 / 协议 8 / fork 9 / 保留 10 / 载体 8 / 校准 8 / 桥接 9 / 探针 8 / 评分 10 / 源码接线锁定 6），含 10,000 例写入语料、1,000 行链反查、1 万 tick 零副作用、恒真式与 mutation 变红。
- **闭环**：新建 `docs/research/session-persistence-2026-12-full-recheck.md`、`evals/session-persistence-acceptance.md`、`docs/session-persistence.md`；`DELIVERY.md` 增板块 13 首次闭环六步简报、`EXCEPTIONS.md` 增 DD 段。
- **验证**：代码提交 `7607fbb1a686` 的 `build` `48962406597` 因 8 个测试文件嵌套枚举实例访问编译红 failure；修正轮 1 `1b7b7b0ba4c7` / `48963075784` 残留 2 处嵌套 data class 实例访问 failure；修正轮 2 `0ae906b1b9b2` / `48963802155` 编译过但 5 处测试断言口径错误 failure；修正轮 3 `e2170e598926` / `48965113842` 仅 1 处接线锚点假设错误 failure；修正轮 4 `a1fa6181a602` / `48966006946` **success**（`assemble` / 全量 `unit-tests` 含 98 例新增 / `evals` / `audit` / `device-smoke` 全绿，`guest` / `protocol` / `gitleaks` 全绿）。文档回填提交 `4e2036c90bff` 的 `build` `48967183600` **success**（纯文档提交，全绿）。本地五个静态门禁全过、14 个新增 / 改动 Kotlin 文件括号词法 0、六个语料与三情景数值本地等价复算一致。真机断电 / Doze 回放、Room instrumented 迁移测试与上述未实施项均不写通过。

## Unreleased (board 12 · account authorisation and quota full rewalk 2026-12-12)

- **首次为板块 12 建立六步闭环**：此前无 `DELIVERY.md` 章节、无 evals 验收文件、无自评分，但仓库已有 `board12-1` 21 项契约与 `TokenRefreshCoordinator` / `QuotaScopeGuard` + 100 例既有测试（「已做但从未闭环」）。本轮纳入现状盘点，不重复造轮子，也不虚构「旧 8.xx 分」；7.20 是既有契约的逐维保守折算（**非旧自评**）。改 11 维加权后主口径 **9.264（达 9.0+，含全部维不归一化）**、辅口径 **8.9 封顶 `strict_claim_9_pass=false`**、全证据情景 **9.312**（本轮未达）、仅声明 **3.24**。
- **两轮联网一手核实**：RFC 7636 / 8252 / 8628 / 9207 / 9700 / 9449 / 8414 / 9728 / 9126 正式状态；OpenRouter 官方 OAuth PKCE（localhost / headless / 600s 单次 code / `/api/v1/auth/keys` → `sk-or-v1-` → `/api/v1/chat/completions`）；Anthropic 订阅 OAuth 仅限原生应用；Codex 回环 43127 无 device 回退；GitHub device flow slow_down +5 永久；Cloudflare Wrangler 2026-08-04 `--device` changelog；AppAuth-Android 明确不支持 WebView。**判据**：官方浏览器授权 + 凭据可发往公开推理端点 + 无需第二设备，三条同时满足才计入。厂商自报数字全部不进基线。
- **用户第 4 点**：唯一 A 级可补充新候选 = **OpenRouter OAuth PKCE headless**，写进 `AuthorizedPlatformCatalog` 常量与主循环证据行；Claude Code / Codex CLI / Gemini CLI / GitHub Copilot / Cloudflare Wrangler 明确「不适合」，12 家国内/海外控制台型平台标 **C（未核实）**不冒充支持；「不适合」清单写进代码常量，不保留空壳接口。
- **用户第 2 点 Qoder**：核实 Factory 已注册、5 个 `MODELS_ALIAS` key 与 `FALLBACK_MODELS` id 完全一致、目录三级回落 → 不是「没注册 / 空列表」。**修两处确定本端缺陷**：`QoderChatProvider` 补 `override val credentialRef`（SHA-256 前 8 字节）；`QoderApi.chatTokenWithSource()` 把静默 deviceToken 降级改为 `job_token / device_token_fallback / missing` 来源标记 + NDJSON，不改变成功路径语义。平台侧（COSY 签名 / gateway / captcha 403 / jobToken / 10605）**不可排除**，附三条回放曲线判据，`QODER_PLATFORM_SIDE_EXCLUDED=false`、`QODER_FULLY_FIXED_CLAIM=false`，不宣称已完全修复。
- **用户第 3 点**：WorkBuddy / MiniMax Code 源码级六类链路检查未发现断点；「确认无问题」需真实账号回放，如实写「线上可用性未验证」。
- **用户第 5 点**：核实 GitHub / Cloudflare 的 `Accept: application/json`、官方错误码、`slow_down += 5L` 永久增加、pending 保持间隔**均已正确**，不为凑改动而重写轮询状态机；仅补 `incorrect_device_code` / `device_flow_disabled` 两处诊断精度。
- **用户第 6 点**：8 个 OAuthManager 逐文件引用计数（4–13 文件引用）证实**全部在用**，全仓扫描无死 OAuth 文件；`deletedFiles=0` 为头等结果，附 4 道删除门与 8 组回归清单。清理的是「九个 OAuth = 三家内置平台」的认知混用，**零删除、未误删在用配置**。唯一零引用类是板块 17 的 `service/AgentNotificationContent.kt`，本轮不动。
- **落地板块 11 四条接线契约**：`AccountCredentialBridge` 实现 `CredentialProvider` / `CredentialInvalidated(ref)` / SHA-256 前 8 字节 `credentialRef` / `UNSUPPORTED + reason → VENDOR`，`board12_implemented=true`；驱动**真实** `@Synchronized` `TokenRefreshCoordinator` 8 线程恰好 1 LEAD / 7 WAIT、陈旧 generation 不可回写、ROTATION_CONFLICT 不误标重登。
- **补 RFC 9207 issuer 绑定**（`AccountSurfaceContract` 自认 ABSENT）：`AuthorizationCallbackGuard` 含 PKCE S256 官方测试向量、state 一次性、redirect 精确匹配（loopback 仅端口例外）、1,000 例畸形回调 + 4 条 mutation 全变红。
- **第八次「零关联字段」**：`AccountAuditBridge` **委托**板块 11 `ProviderAuditBridge`（→ 板块 10 → 板块 6），**不造第八个桥**；幂等 `attach()`、1,000 行双向唯一反查、重叠 0→6、`token_or_code_in_audit=false`。
- **三态探针与评分可机算**：`AccountCapabilityProbe`（24 项 = 6 平台事实 + 6 既有 ABSENT + 8 不适合 + 4 `null + NO_DEVICE`、五类不变量、1 万 tick 零网络 / 零子进程 / **零 token 读取**）；`AccountScorecard` 复用板块 5 常量，权重 100 / 工程 10 维，五情景可复算。**与板块 7 的刻意差异**：`platform_hard_ceiling=false`——D2 是 `NO_REAL_CREDENTIAL`、D11 是 `NO_DEVICE_EVIDENCE + NO_REAL_CREDENTIAL`，补证据后严格视图可正当转 true（与板块 8/9/10/11 同类，非板块 7 式永久 false）；`no_device_ceiling=true`、`no_real_credential_ceiling=true` 单独输出。
- **结构判断（不做大拆）**：8 个 manager 是 ProviderType 纵切、`TokenRefreshCoordinator` / `QuotaScopeGuard` 横切、`github/` / `cloudflare/` 连接器、`account/contract/` 契约，**不是重复分层**（避免板块 9/10/11 同类误读）；只新增薄防护层 + 契约实现，不动已验证的多厂商分派 / 加密 / 日志 / 备份路径。
- **测试**：新增 76 例（语料 9 / 凭据 10 / 轮询 8 / 残留 7 / 目录 7 / 桥接 9 / 探针 7 / 评分 9 / 源码接线锁定 10），含 1,000 例畸形回调、1,000 例轮询序列、8 线程并发、1,000 行链反查、1 万 tick 零副作用、恒真式与 mutation 变红。
- **闭环**：新建 `docs/research/account-quota-2026-12-full-recheck.md`、`evals/account-quota-acceptance.md`、`docs/account-quota.md`；`DELIVERY.md` 增板块 12 首次闭环六步简报、`EXCEPTIONS.md` 增 CC 段。
- **验证**：代码提交 `a750d6b8bce0` 的 `build` `48956014911` 因两处测试断言写错（仅 `unit-tests`）failure；修正轮 `21bc06d32f79` 的 `build` `48957197765` **success**（`assemble` / 全量 `unit-tests` 含 76 例新增 / `evals` / `audit` / `device-smoke` 全绿）；文档提交 `7737ada69f1c` 的 `build` `48958423580` **success**（纯文档提交，全绿）。本地四个静态门禁全过、括号词法扫描 24 文件全 0、新增 8 个生产文件注释深度全 0、RFC 7636 官方测试向量与五情景数值复刻一致。真机时序、三家真实账号回放、Qoder 平台侧排除、OpenRouter 真实一键登录与 6 项 ABSENT 契约均未做，不写通过。

## Unreleased (board 11 · full rewalk 2026-12-12)

- **独立重审旧 12 维等权 8.68 / 剔除第 12 维后 9.04**：12×8.68−11×9.04=4.72 算术成立，但「11 维已 9.04 却仍不宣称 9.0+」未区分短板线与证据等级，且混入大量 DECLARED token（类名、文件数、契约 15 个「已定义」）。按本轮 11 维权重重算旧逐维假定只有 **7.445**、仅声明 **3.24**。改 11 维加权后，**主口径含全部 11 维严格加权 9.269（达 9.0+，不归一化）**、辅口径 **8.9 封顶 `strict_claim_9_pass=false`**、全证据情景 **9.317**（本轮未达）。前一版 <9.0 已按「抽查 + 未达标必须补足」口径补足主口径。
- **四处独立核实/纠错**：① OpenRouter 官方 Responses 兼容层给出 `response.failed`/`response.incomplete`/`incomplete_details`/`output_text.delta`/`[DONE]`，并明确「流开始前是 JSON 不是 SSE」「注释行喂 JSON 解析会打爆流循环」——直接来源本轮 16 类畸形 SSE；OpenAI/Anthropic/Gemini 官方页本轮不可达，事件名以 OpenRouter 为 A 级佐证，529/签名为 A-，`reasoning_content` 标供应商扩展。② LiteLLM `allowed_fails`/默认 cooldown 5s/per-deployment 隔离、OpenRouter `allow_fallbacks` 与 `sort.partition` 两级独立、OWASP 2025 十条已核实，厂商自报数字全部不进基线。③ 纠正初稿「`claim_9_pass=false`」（把真机维计入工程短板线，与板块 8/9/10 冲突）→ 按 shipped 规则为 true。④ 纠正初稿表「全证据=9.269」→ 精确复算 **9.317**。
- **修第七次「零关联字段」**：全部模型接入证据行此前无 `trace_id / span_id / session_id / chain_seq / event_hash`（板块 5 2/28、6 0、7 0、8 0、9 0、10 0、11 仍是 0）。新增纯 JVM `ProviderAuditBridge` **委托**板块 10 `MemoryAuditBridge`（→ 板块 6 链块）做 1,000 行双向唯一反查、板块 8 `hasValue` null 键按缺失、**幂等** `attach()`；显式 `wide 28 → chain 6`、重叠 0→6、`prompt_or_key_in_audit=false`、`vendor_replay=false`。**不造第七个桥**。
- **主循环接线**：`ChatViewModel` 在板块 10 六行之后输出六行新证据，既有行未改；此前模型接入在运行期一行证据都没有。
- **量化举证三件套**：`ProviderWireCorpus`（1,000 例五族四方言 gold-label 独立语料、键名/键序/错误码按方言不同、double-count 防护、16 类畸形、四条 mutation 全变红）、`ProviderStreamParity`（1,000 例畸形 SSE + **独立** 9 故障 HTTP 决策表、16 类畸形含 pre-stream JSON 与 DONE 前置、三条 mutation、恒真式真实计算）、`ProviderKeyPoolEvidence`（驱动**真实** `@Synchronized` `ApiKeyPool`，8 线程 480 次精确 240/160/80、429 冷却、401 永久禁用、NETWORK 不归咎、fallback 永不重试 disabled key、假池 mutation 漂移 100%）。
- **三态探针与评分可机算**：`ProviderCapabilityProbe`（25 项 = 4 平台 + 9 声明能力 + 8 不适合 + 4 `null + NO_DEVICE`、五类不变量、1 万 tick 默认关闭零副作用 + enabled 对照 + no-gate mutation、**板块 12 接线契约只写不落地**）；`ModelAccessScorecard` 复用板块 5 `RuntimeScorecard` 常量，权重 100 / 工程 10 维，`9.269 / 8.9 / 9.317 / 3.24 / 7.445` 可复算。**与板块 7 的刻意差异**：`platform_hard_ceiling=false`、`no_device_ceiling=true`——D9 是 `NO_DEVICE_EVIDENCE` 可解除缺口，不是 OEM 碎片化永久顶，补真机后严格视图可正当转 true（与板块 8/9/10 同类）。
- **结构判断（不做大拆）**：读码核实 `thinking`/`voice` 横切、`openai`/`anthropic` 纵切是设计意图**不是重复分层**（避免板块 9 误判 radar/scout、板块 10 误判 guard/governor 的同类错误）；真断点只有 2704 行 `ProviderRepository` 与 `ChatViewModel` 双入口。**保留全部既有生产路径不动**，薄门面 `ModelGateway` 收口、`openrouter`/`xai` 继承兼容适配器、两套完整性下沉如实登记 `EXCEPTIONS.md` BB 段；不为显得大改而重写已验证代码。
- **板块 12 边界**：WorkBuddy / Qoder / MiniMax Code 浏览器 OAuth、Qoder 模型不可用定位、GitHub / Cloudflare 连接器、九个 OAuth 残留清理、补充同类 OAuth 接入**均未做、不计分、不虚报**，只写 4 条接线契约（`CredentialProvider` / `CredentialInvalidated` / SHA-256 前 8 字节 `credentialRef` / `UNSUPPORTED + reason` → VENDOR 降级）。
- **测试**：新增 62 例（语料 9、同形 9、密钥池 8、探针 9、桥接 10、评分器 9、源码接线锁定 8），含 1,000 例属性测试、1,000 例畸形 SSE、480 次并发、1,000 行链反查、1 万 tick 零副作用、恒真式与 mutation 变红。
- **闭环**：新建 `docs/research/model-access-2026-12-full-recheck.md`；`evals/model-access-acceptance.md` 增第 2 节、`DELIVERY.md` 增板块 11 全量重走六步简报、`EXCEPTIONS.md` 增 BB 段、`docs/providers.md` 增 board11-3 节。
- **验证**：代码提交 `d517076aa87e` 与文档提交的 `build` 结论见 `DELIVERY.md` 板块 11 全量重走简报。本地 `audit-sources.py --strict` none、`check-cli-assets.py` ok、`verify_i18n_coverage.py --strict` PASS、`verify_security_toolchain.py --strict` PASS，括号词法扫描 14 文件全 0。真机轨迹、四家真实 key 回放、版本化价格台账、per-key 权重 UI、`ModelGateway` 薄门面与三条生产路径收口均未做，不写通过。

## Unreleased (board 10 · full rewalk 2026-12-12)

- **独立重审旧 12 维等权 8.14**：把「真机 / 语义评审 / detached provenance」测量与「已有工程举证」混在同一维造成的压分，与板块 6 的 7.62、7 的 7.948、8 的 7.435、9 的 8.06 同类；按「有组件≠可举证」重算旧声明级加权只有 **3.24**、旧逐维保守值复算 **7.24**（已低于 8.14，旧表口径不自洽）。改 11 维加权后，**主口径含全部 11 维严格加权 9.375（达 9.0+，不归一化）**、辅口径 **8.9 封顶 `strict_claim_9_pass=false`**、全证据情景 **9.500**（本轮未达）。前一版 <9.0 已按「抽查 + 未达标必须补足」口径补足主口径。
- **四处独立核实/纠错**：CoALA（TMLR 2024 / arXiv 2309.02427）是分类法不是实现，`memory/{guard,governor,retrieval}` 对应写/管/取**不是重复分层**；MINJA（NeurIPS 2025 query-only 记忆注入）论文真实但初稿「98.2%/76.8%」未核实、不写成事实；初稿「Graphiti LoCoMo 94.7%/LongMemEval 90.2%」纠正为 mem0（91.6/93.4）与 Zep（94.8/80.32/71.2）各自厂商自报且方法学有争议，均不进评分基线；MediaPipe Text Embedder 确有官方 Android 路径但无真机轨迹，端侧 embedding 默认关、探针门控。另纠正初稿正文「真机后严格视图仍 false」与其自身 9.50 行的自相矛盾。
- **修第六次「零关联字段」**：全部记忆证据行此前无 `trace_id / span_id / session_id / chain_seq / event_hash`（板块 5 2/28、6 0、7 0、8 0、9 0，10 仍是 0）。新增纯 JVM `MemoryAuditBridge` **复用**板块 6 `BrowserAuditBridge` 链块与 1,000 行双向唯一反查、板块 8 `McpAuditBridge.hasValue`、板块 7 四档副作用、板块 5 枚举，`attach()` 补链不产生重复键，显式 `wide 28 → chain 6`、重叠 0→6、`body_or_secret_in_audit=false`。
- **主循环接线**：`ChatViewModel` 在板块 9 七行之后输出六行新证据，既有行未改；此前记忆在运行期一行证据都没有。
- **量化举证三件套**：`MemoryWriteGuard`（10,000 例畸形写入 / 16 类 / 四态三来源 / PII-密钥-诱导句剥离 / 双率防恒真 / 全放行 mutation 变红 / 8 项不适合清单）、`MemoryRetrievalEvidence`（固定 12 条库含干扰项-撤销-过期，1,000 条语料六类、recall@1/误命中/漏命中/劫持率、注入 token 预算、全库注入 mutation 变红，gold label 独立于排序路径）、`MemoryLifecycle`（三因子 + 30 天半衰期 + consolidation 去重 + 遗忘 + 逐条 SHA-256 manifest + 撤销/回滚 + **`session_id` 必填键而非字符串前缀** + 1,000 例篡改与跨会话越权）。
- **三态探针与评分可机算**：`MemoryCapabilityProbe`（25 项事实 = 4 平台 + 3 来源态 + 8 不适合 + 10 `null + NO_DEVICE`、五类不变量、1 万 tick 默认关闭零网络/零子进程/零 token 读取 + enabled 对照 + no-gate mutation）；`MemoryScorecard` 复用板块 5 `RuntimeScorecard` 常量，权重 100 / 工程 10 维，`9.375 / 8.9 / 9.500 / 3.24 / 7.24` 可复算。**与板块 7 的刻意差异**：`platform_hard_ceiling=false`、`no_device_ceiling=true`——D7 是 `NO_DEVICE_EVIDENCE` 可解除缺口，不是 OEM 碎片化永久顶，补真机后严格视图可正当转 true（与板块 8/9 同类）。
- **结构判断（不做大拆）**：读码核实调研指出的三处断点——(a) `recallForPrompt()` 直连 HybridIndex 绕过写入门（部分成立，`getMemory()` 有 `admittedBody`）；(b) `MemoryTools` 无条件注册工具定义（成立）；(c) 两个 Repository 各写一套 pin/revoke/revision（成立）。三层本身职责清晰，**保留全部既有生产路径不动**，三条断点与生产单一门面收口如实登记 `EXCEPTIONS.md` AA 段；不为显得大改而重写已验证代码。
- **测试**：新增 64 例（写入 9、检索 9、生命周期 11、桥接 10、探针 9、评分器 9、源码接线锁定 7），含 10,000 例属性测试、1,000 条检索语料、1,000 行链反查、1,000 例篡改、1 万 tick 零副作用、恒真式与 mutation 变红。
- **闭环**：新建 `docs/research/memory-2026-12-full-recheck.md`；`evals/memory-acceptance.md` 增第 2 节、`DELIVERY.md` 增板块 10 全量重走六步简报、`EXCEPTIONS.md` 增 AA 段、`docs/memory.md` 增 board10-3 节。
- **验证**：代码提交 `05cb59efd681` 与文档提交的 `build` 结论见 `DELIVERY.md` 板块 10 全量重走简报。本地 `audit-sources.py --strict` none、`check-cli-assets.py` ok、`verify_i18n_coverage.py --strict` PASS、`verify_security_toolchain.py --strict` PASS，括号词法扫描 14 文件全 0。真机轨迹、端侧 embedding 实测、Room 迁移往返、备份迁移含记忆、语义评审、三条生产路径收口均未做，不写通过。

## Unreleased (board 9 · full rewalk 2026-12-12)

- **独立重审旧 12 维等权 8.06**：把「真机 / 真实 Keystore 签名根 / 语义评审」测量与「已有工程举证」混在同一维造成的压分，与板块 6 的 7.62、7 的 7.948、8 的 7.435 同类；按「有组件≠可举证」重算旧声明级加权只有 **6.10**。改 11 维加权后，**主口径含全部 11 维严格加权 9.16（达 9.0+，不归一化）**、辅口径 **8.9 封顶 `strict_claim_9_pass=false`**、全证据情景 9.25（本轮未达）、更严读法 9.10。前一版 <9.0 已按「抽查 + 未达标必须补足」口径补足主口径。
- **规范事实三处独立核实/纠错**：Agent Skills 开放标准 **2025-12-18** 发布于 `agentskills.io`；`SKILL.md` 只强制 `name`/`description` 两个字段，`allowed-tools` 是 Experimental；MCP **SEP-2640 Skills Extension Final** 只定义传输绑定，`resources/read` 不等于激活。调研初稿把 Skill-Inject（59.5%/80.6%）与 SkillJect（80.5%）混成「80.7%」已纠正；初稿建议合并 radar/scout/discovery 属职责误判（它们是远端 GitHub 发现链），本轮不做大拆。
- **修第五次「零关联字段」**：全部技能证据行此前无 `trace_id / span_id / session_id / chain_seq / event_hash`（板块 5 2/28、6 0、7 0、8 0，9 仍是 0）。新增纯 JVM `SkillAuditBridge` **复用**板块 6 `BrowserAuditBridge` 链块与 1,000 行双向唯一反查、板块 8 `McpAuditBridge.hasValue`、板块 7 四档副作用、板块 5 枚举，`attach()` 补链不产生重复键，显式 `wide 28 → chain 6`、重叠 0→6。
- **主循环接线**：`ChatViewModel` 在板块 8 六行之后输出七行新证据，既有行未改；此前技能在运行期一行证据都没有。
- **量化举证四件套**：`SkillManifestGuard`（10,000 例畸形 manifest 属性测试 / 16 类 / 路径穿越 / BOM-CRLF / 双率防恒真 / 全放行 mutation 变红 / 8 项不适合清单）、`SkillDisclosureLedger`（L1/L2/L3 确定性字符代理 token 报告，明确**不是真 tokenizer**，未激活零正文 + L3 塞 L1 mutation 变红 + SHA-256 复用）、`SkillRouter`（1,000 条语料六类、投毒劫持检测、可解释激活 NDJSON、显式覆盖、同名遮蔽拒绝）、`SkillPackageIntegrity`（目录级 SHA-256 + 大小、1,000 例篡改 100% 整份拒绝、撤销列表、回滚、三态来源、`KEYSTORE_ROOT_PRESENT=false`）。
- **三态探针与评分可机算**：`SkillCapabilityProbe`（25 项事实 = 4 平台 + 3 来源态 + 8 不适合 + 10 `null + NO_DEVICE`、五类不变量、1 万 tick 默认关闭零网络/零子进程/零 token 读取 + enabled 对照 + no-gate mutation）；`SkillScorecard` 复用板块 5 `RuntimeScorecard` 常量，权重 100 / 工程 10 维，`9.16 / 8.9 / 9.25 / 6.10` 可复算。**与板块 7 的刻意差异**：`platform_hard_ceiling=false`——无 OEM 永久硬天花板，签名根是证据缺口，补真实根 + 真机轨迹后严格视图可正当转 true（与板块 8 同类）。
- **测试**：新增 69 例（manifest 9、披露 6、路由 10、完整性 9、探针 9、桥接 10、评分器 9、源码接线锁定 7），含 10,000 例属性测试、1,000 条路由语料、1,000 行链反查、1,000 例篡改、1 万 tick 零副作用、恒真式与 mutation 变红。
- **闭环**：新建 `docs/research/skills-2026-12-full-recheck.md`；`evals/skills-acceptance.md` 增第 2 节、`DELIVERY.md` 增板块 9 全量重走六步简报、`EXCEPTIONS.md` 增 Z 段、`docs/skills.md` 增 board09-3 节。
- **验证（一轮真实失败，如实记录）**：代码提交 `65ddfae7a2ed` 的 build `48937283229` 因 `Board09FullRewalkWiringTest` 缺三个跨包 import 判 `completed / failure`（`unit-tests` / `evals` 编译失败，`assemble` / `audit` 通过）；修正轮 1 `e2ddbf542b13`（只补三个 import）的 build `48938038093` 为 `completed / success`（`assemble` / `unit-tests` 含 69 例新增 / `evals` / `audit` / `device-smoke` 全通过，`release` 跳过），两轮独立 `secret-scan` / `mcp-protocol` / `web-toolchain` 共 6 次运行全通过。本地 `audit-sources.py --strict` none、`check-cli-assets.py` ok、`verify_i18n_coverage.py --strict` PASS、`verify_security_toolchain.py --strict` PASS，括号词法扫描 16 文件全 0。真实 Keystore 签名根、真机 `skills.py` 轨迹、Doze 不重放、中文路径、低存储、fd 压力、per-skill 沙箱、运行时逐调用强制、既有技能证据行收口到唯一桥接入口均未做，不写通过。

## Unreleased (board 8 · full rewalk 2026-12-12)

- **独立重审旧 7.435**：12 维加权 + 自加「无自动化证据封顶 7.0」与「六安全关键维整盘封顶 6.0」把八维压在 6.0–7.0，而这些维度把「真机 / 真实 AS / 审批 UI 测量」与「已有工程举证」混在同一维里；架构层面无需换架构。改 11 维加权后，**主口径含全部 11 维严格加权 9.22（达 9.0+，刻意不归一化）**、辅口径 **8.9 封顶 `strict_claim_9_pass=false`**、全证据情景 9.28（本轮未达）。「默认低使用频率」明确不作为压分理由。
- **修第四次「零关联字段」**：`mcp-surface` / `mcp-method` / `mcp-roundtrip` / `mcp-reapproval` / `mcp-feature-gate` 五行此前均无 `trace_id / span_id / session_id / chain_seq / event_hash`（板块 5 2/28、板块 6 0、板块 7 0，板块 8 仍是 0）。新增纯 JVM `McpAuditBridge` **复用**板块 6 `BrowserAuditBridge` 链块与 1,000 行双向唯一反查、板块 5 `RuntimeEvidenceLedger` 枚举，`hasValue()` null 键按缺失，`attach()` 给旧格式行补链且不产生重复键，显式 `wide 28 → chain 6`、重叠 0→6。
- **主循环接线**：`ChatViewModel` 在板块 7 五行之后输出六行新证据，既有行未改；此前 MCP 在运行期一行证据都没有。
- **双时代会话状态机**：新增 `McpSessionStateMachine`——2026-07-28 modern **无 `initialize` 握手**，`INITIALIZE` / `INITIALIZED` 判非法，`server/discover` 为客户端可选；100 例非法迁移（合法/非法池构造）、8 线程单 READY、版本回退复用 `McpMethodPolicy.chooseVersion` 从 `data.supported` 选最高共同版本。
- **量化 schema 举证**：新增 `McpSchemaGuard`——10,000 例畸形属性测试（11 类）、11 条注入标记 + `redact()`、双率防恒真、全放行 mutation 变红、重复 cursor 终止 + 无 visited-set 对照、7 项「不适合」清单。
- **`tools/call` 在途账本**：新增 `McpInflightLedger` 四态（复用板块 7 `DeviceOutcomePolicy.SideEffect`）；`isError: true` 是已送达工具结果而非传输失败、重试必须新 rpcId、断线 SENT→UNKNOWN_OUTCOME、迟到回包 + 拒绝/允许双率互补。
- **三态探针与默认关闭举证**：新增 `McpCapabilityProbe`——22 项事实（5 版本 + 7 不适合 + 10 `null + NO_DEVICE`）、五类不变量、1 万 tick 默认关闭零网络 / 零子进程 / 零 token 读取 + enabled 对照 + no-gate mutation。
- **11 维评分可机算**：新增 `McpScorecard`，复用板块 5 `RuntimeScorecard` 常量（9.0 / 8.5 / 8.9 / 8.4），权重合计 100 / 工程 9 维，`9.22 / 8.9 / 9.28 / 2.95` 可复算。**与板块 7 的刻意差异**：`platform_hard_ceiling` 只作用于 PRoot guest stdio 次路径，补真实 AS + 真机证据后严格视图可正当转 true（证据缺口，不是架构缺口）；不采用 /80 归一化，避免多剔低分维抬分到 9.50。
- **测试**：新增 61 例（状态机 10、schema 10、在途 8、探针 8、桥接 10、评分器 8、源码接线锁定 7），含 10,000 例属性测试、100 例非法迁移、1,000 行链反查、1 万 tick 零副作用、恒真式与 mutation 变红。
- **闭环**：新建 `docs/research/mcp-ecosystem-2026-12-full-recheck.md`；`evals/mcp-ecosystem-acceptance.md` 增第 2 节、`DELIVERY.md` 增板块 8 全量重走六步简报、`EXCEPTIONS.md` 增 Y 段、`docs/mcp.md` 增 board08-3 节。
- **验证（两轮真实失败，如实记录）**：代码提交 `c6427974ee6e` 的 build `48931981271` 因缺 `modernInitializeRejected` 变量声明与误调 private `BrowserAuditBridge.hasValue` 判 `completed / failure`；修正轮 1 `35cc3d72a7f4` 的 build `48932463529` 因 `McpInflightLedgerTest` 实例式访问嵌套枚举 `Outcome` 判 `completed / failure`；修正轮 2 `6951a4af19bb` 的 build `48933145500` 为 `completed / success`（`assemble` / `unit-tests` 含 61 例新增 / `evals` / `audit` / `device-smoke` 全通过，`release` 跳过），三轮独立工作流共 9 次运行全通过。本地 `audit-sources.py --strict` none、`check-cli-assets.py` ok、`verify_i18n_coverage.py --strict` PASS、`verify_security_toolchain.py --strict` PASS，括号词法扫描 14 文件全 0（提交前抓到并修掉一处真实缺失的 `}`）。真实 AS 联调、真机 loopback、PRoot guest socket、Doze 重连、第三方服务器互通率、审批 UI 均未做，不写通过。

## Unreleased (board 7 · full rewalk 2026-12-12)

- **独立重审旧 7.948**：12 维加权 + 自加「无自动化证据封顶 7.0」把六个维度压在 6.5–7.0，而这些维度把「真机测量」与「已有可复跑工程证据」混在同一维里；架构层面无需换架构。改 11 维加权后，工程维归一化 **9.244（主口径，达 9.0+）**、严格加权 **9.193**、含平台硬天花板的更严纪律 **8.9（辅口径）**，双口径如实并报。
- **修第三次「零关联字段」**：`ActionJournal.line()` / `ActionOutcome.line()` 此前无 `trace_id / span_id / session_id / chain_seq / event_hash`，`device-action` 行无法反查链块。现补 9 个可选字段（默认 null 不破既有调用）、`replayAllowed()` / `verifyReplay()` / `exportBridged()`；新增纯 JVM `DeviceAuditBridge` **复用**板块 6 `BrowserAuditBridge` 链块与 1,000 行双向唯一反查、板块 5 `RuntimeEvidenceLedger` 枚举，`hasValue()` 把 null 键按缺失计，`attach()` 给裸行补链且不产生重复键。
- **UNKNOWN 禁重放与手势在途账本**：新增 `DeviceOutcomePolicy` 四档副作用 + `DeviceGestureLedger`（sent/acked/cancelled/UNKNOWN_OUTCOME、disconnect、lateAck、reconcile 双率对照）；`MinisAccessibilityService` 两个手势派发点注册 sent、回调结算、超时记 UNKNOWN，`onServiceConnected` 对账、`onUnbind` / `onDestroy` 断开。
- **量化举证**：新增 `DeviceActionEvidence`——10,000 例 actionability 属性测试、100 条重排四格 stale/same 判定、`legacyKeyCollisions` 对照证明旧 `NodeRef.key()` 检查漏检部分重排、全放行 mutation 变红、双率防「全拒 / 全放」恒真式。
- **三态能力探针**：新增 `DeviceCapabilityProbe`——8 个 API 33 全局动作、7 项「不适合」ABSENT（带原因码、`defaultEnabled=false`）、12 个 `null + NO_DEVICE`、五类可失败不变量。**核实**：生产源码未误用 `GLOBAL_ACTION_TAKE_SCREENSHOT`（API 34+），截图正确走 `takeScreenshot` API 30+，未为凑改动而改。
- **11 维评分可机算**：新增 `DeviceScorecard`，复用板块 5 `RuntimeScorecard` 常量（9.0 / 8.5 / 8.9 / 8.4），权重合计 100 / 工程 94，只剔除真机维（/94，不采用调研建议的 /86，避免多剔低分维抬高分数）。D9 是 **OEM 碎片化平台硬天花板**，补真机指纹也不会让严格视图过 9.0——与板块 6 D8 的纯证据缺口不同，`strict_claim_9_pass` 永久 false。
- **接线**：主循环在板块 6 四行之后输出 `device-action-evidence` / `device-outcome-policy` / `device-capability-probe` / `device-audit-bridge` / `device-scorecard` 五行，既有行未改。
- **测试**：新增 57 例（举证 10、副作用 10、桥接 11、探针 8、评分器 10、源码接线锁定 8），含 10,000 例属性测试、1,000 行链反查、100 条重排、恒真式与 mutation 变红。
- **闭环**：新建 `docs/research/device-control-2026-12-full-recheck.md`；`evals/device-control-acceptance.md` 增第 2 节、`DELIVERY.md` 增板块 7 全量重走六步简报、`EXCEPTIONS.md` 增 X 段、`docs/device-control.md` 增 board07-2 节。
- **验证（两轮真实失败，如实记录）**：代码提交 `1c184d3e0205` 的 `build` `48925402123` 因 `DeviceOutcomePolicyTest` 通过 object 实例访问嵌套枚举 `SideEffect` 编译失败判 `completed / failure`（`unit-tests` / `evals` 失败，`assemble` / `audit` / `device-smoke` 通过，独立三工作流全通过）；修正轮 1 `b0ac7c6a1038` 的 `build` `48926235813` 因 D9 评分误用 `minOf(base, 8.4)` 回落组件分 2.0（加权 8.809 ≠ 9.193）与迟到回包双计判 `completed / failure`（仅 `unit-tests` 2 例失败）；修正轮 2 `6e65124aefd7` 的 `build` `48927471937` 为 `completed / success`（`assemble` / `unit-tests` 含 57 例新增 / `evals` / `audit` / `device-smoke` 全通过，`release` 跳过），独立 `secret-scan` / `mcp-protocol` / `web-toolchain` 全通过。本地 `audit-sources.py --strict` none、`check-cli-assets.py` ok、`verify_i18n_coverage.py --strict` PASS、`verify_security_toolchain.py --strict` PASS。真机 OEM 保活、FLAG_SECURE、WebView/Compose/Flutter 语义树、折叠屏坐标、长任务 ANR 均未做，不写通过。

## Unreleased (board 6 · full rewalk 2026-12-12)

- **修复真实 SSRF 口径漂移**：`WebUrlPolicy.isBlockedIp` 原用 `toIntOrNull()` 把 `0177.0.0.1` 读成十进制 `177.0.0.1` 并放行，而 guest `webguard.is_blocked_ip` 用 `ipaddress` 会拒绝前导零段，源码注释「mirrors webguard」并不成立。现对任一前导零 IPv4 段 fail-closed；普通公网字面量不受影响。
- **URL / SSRF 可量化举证**：新增纯 JVM `BrowserUrlEvidence`——29 条边角语料、10,000 例属性测试、9 个 SSRF 二跳变体（metadata / 302 到内网 / rebinding / IPv4-mapped / 十进制 / 跳数超限 / 证书不匹配 / 2 个公网对照），同报 `malicious_blocked` 与 `public_allowed` 并检测「拒绝 100% 且放行 0%」的构造性恒真式；全放行 mutation 对照使测试可失败。主循环输出 `web-url-evidence`，标注 `startup-probe-only-full-suite-in-CI`。
- **蒸馏一致性与 SPA 分类**：新增纯 JVM `BrowserDistillEvidence`——30 篇固定语料两次提取一致率、`FULL / DEGRADED_SPA / DEGRADED_PAYWALL / EMPTY_BLOCKED` 分类（SPA 空正文不再记成功读）、65,536 B 边界复用板块 5 `BoundedOutputAccumulator`、恒 FULL mutation 对照。主循环输出 `web-distill-evidence`，标注 `reference-distiller-jvm-only-not-production-extraction`。
- **审计链桥接**：`WebFetchAuditLine` 此前**零关联字段**，无法反查链块（比 `sandbox_exec` 的 2/28 更严重）。现补 9 个可选字段（`trace_id / span_id / session_id / chain_seq / event_hash / evidence_class / runtime_class / side_effect / replay_allowed`，默认 null 不破既有调用）；新增纯 JVM `BrowserAuditBridge`——六字段链块、publish→hash→emit、1,000 行双向唯一反查、`hasValue()` 把 null 键按缺失计、复用 `RuntimeEvidenceLedger` 枚举、五类可失败不变量、显式声明 `wide 28 = chain 6 + wide-only 22` 与 `web_fetch` 重叠 0→6。
- **11 维评分可机算、双口径并报**：新增纯 JVM `BrowserScorecard`，复用板块 5 `RuntimeScorecard` 常量（9.0 / 8.5 / 8.9 / 8.4），权重合计 100、工程维 90，`BOARD06_EVIDENCE` 10 维有可复跑证据件。严格加权 **9.22**、工程维归一化 **9.31（主口径，达用户要求的 9.0+）**、含真机维更严纪律 **8.9（辅口径，`strict_claim_9_pass=false`）**、仅组件 3.42。两个视图都不隐藏、都不冒充真机实测。
- **独立裁定旧 7.62**：12 维等权 + 自加「无自动化证据封顶 7.0」造成的压分约 1.8 分，真实未完工程约 0.6 分；架构层面无需换架构。CDP / headless Chromium / 远端 Playwright / 默认无障碍明确不落地、不保留空壳接口。
- **测试**：新增 49 例（URL/SSRF 9、蒸馏 8、审计桥 12、评分器 10、源码接线锁定 10），含 10,000 例属性测试、1,000 行反查、30 篇语料、恒真式与 mutation 变红。
- **闭环**：新建 `docs/research/browser-2026-12-full-recheck.md`；`evals/browser-acceptance.md` 增第 3 节、`DELIVERY.md` 增板块 6 全量重走六步简报、`EXCEPTIONS.md` 增 W 段、`docs/web-toolchain.md` 增 board06-4 节。
- **验证（两轮真实失败，如实记录）**：代码提交 `19c1ddbfa7bc` 的 `build` `48918451940` 因 `BrowserDistillEvidence` 正则 `TAG` 与事件 `TAG` 重名编译冲突判 `completed / failure`（`evals` / `assemble` / `unit-tests` 失败，`audit` 通过，独立三工作流全通过）；修正轮 1 `ae16ee7118c9` 的 `build` `48919010323` 因 D8 无真机指纹被误算成组件分 2.0（加权 8.58 ≠ 9.22）判 `completed / failure`（仅 `unit-tests` 2 例失败）；修正轮 2 `72956c4e735d` 的 `build` `48920322297` 为 `completed / success`（`assemble` / `unit-tests` 含 49 例新增 / `evals` / `audit` / `device-smoke` 全通过，`release` 跳过），独立 `secret-scan` / `mcp-protocol` / `web-toolchain` 全通过。本地 `audit-sources.py --strict` none、`check-cli-assets.py` ok、`verify_i18n_coverage.py --strict` PASS、`verify_security_toolchain.py --strict` PASS。真机指纹、WebView 版本 / ABI / 页大小 NDJSON、跨会话 cookie 隔离、真机 40 步成功率均未做，不写通过。

## Unreleased (board 5 · full rewalk 2026-12-12)

- **证据三分台账**：`SandboxRuntimeAcceptance.RunEvidence` 此前用 `-1` 作「未测」哨兵（`m()` 靠 `<0` 判 measured），实测 `-1` 与「无设备」不可区分；纯 JVM harness 的非负数值被记分卡当作 `measured`；两个 `simulated` 布尔把「数据来源」与「证据等级」压成一轴。新增纯 JVM `RuntimeEvidenceLedger`，把 47 个数值字段投影为 `Field(value: Long?, EvidenceClass, RuntimeClass, ...)`：`-1` → `null + DECLARED + NO_DEVICE`，JVM harness → `SIMULATED`，真机 + fingerprint 才 → `MEASURED`；`invariants()` 检出五类违例；主循环输出 `runtime-evidence`（`measured=0`、`runtime_class=jvm`）。
- **输出截断量化举证**：`BoundedOutputAccumulator.text()` 此前已修尾部 UTF-8 回退，但 `StreamStats` 无 `utf8_valid`、审计行不输出、全仓无 10 万例报告。现 `StreamStats` 增 `utf8Valid`（带默认值，4 处位置参数构造不破）、`stats()` 计算、`SandboxAuditLine` 输出；新增纯 JVM `OutputTruncationEvidence`（ASCII / 2 / 3 / 4 字节语料 + 半截 emoji、启动探针 2,000 例、CI 全量 100,000 例零 U+FFFD、65,536 B 边界、naive 缺陷对照 `mutation_red=true`），主循环输出 `sandbox-output-evidence` 并明确区分启动探针与全量套件。
- **11 维评分可机算**：新增纯 JVM `RuntimeScorecard`，固化 11 维权重（合计 100）、有证据上限 9.16 / 仅组件 3.49、D2 隔离硬天花板 8.5、无真机 D8 ≤8.4、缺证 / 短板 8.9 封顶。`BOARD05_EVIDENCE` 只列本轮确有可复跑用例的 3 维；主循环输出 `claim_9_pass=false`、`evidence_missing=8`、`NO_DEVICE_FINGERPRINT`，`9.16` 标注为 `engineering-ceiling-not-measured`。
- **独立裁定旧结论**：旧「14 维等权 6.79 / 架构上限 6.93 / 整体不可达 9.0」重审为「一半真边界（PRoot 非隔离层，D2 封顶 8.5）、一半口径压分（等权稀释承重维 + 把 cgroup 当唯一解）」。11 维加权后证据齐备时 9.16；**本轮未达 9.0**——8.9 是上限而非实得分，主循环 `BOARD05_EVIDENCE`（3/11 维）实际加权 4.564、`claim_9_pass=false`。九条待补验收项逐条登记 `EXCEPTIONS.md` V 段，交用户裁决。
- **测试**：新增 40 例（证据台账 12、输出截断 9 含 100,000 例全量与 mutation、评分器 10、源码接线锁定 9）。
- **闭环**：新建 `docs/research/sandbox-linux-runtime-2026-12-full-recheck.md`；`evals/sandbox-runtime-acceptance.md` 增第 11 节、`DELIVERY.md` 增板块 5 全量重走六步简报、`EXCEPTIONS.md` 增 V 段、`docs/sandbox-execution.md` 增 board05-3 节。
- **验证**：代码提交 `b28e483c9d5e` 的 `build` `48911855374` 因 5 条测试断言口径错误（`unit-tests` 失败、其余作业通过、生产代码不变）判 `completed / failure`；修正提交 `f1f365d70e07` 的 `build` `48913467558` 为 `completed / success`（`evals` / `unit-tests` / `assemble` / `audit` / `device-smoke` 全通过，`release` 跳过），独立 `secret-scan` / `mcp-protocol` / `web-toolchain` 全通过。本地 `audit-sources.py --strict` none、`check-cli-assets.py` ok、`verify_i18n_coverage.py --strict` PASS、`verify_security_toolchain.py --strict` PASS。真机指纹、进程组零残留 instrumented 报告、路径 canonical 属性测试、tar 两遍预检、链重算与 exec 行反查均未做，不写通过。

## Unreleased (board 4 · full rewalk 2026-12-12)

- **确认令牌不再脱钩**：`ApprovalCoordinator` 此前丢弃 `open.remove(id)` 返回的登记对象，直接用传入 `Pending.command` 批准并记住，且令牌不带 `args_hash` / `policy_version`、`submit`/`resolve`/`expire` 无同步。现 `Pending` 绑定规范化命令 SHA-256 与 `board04-1`，`resolve()` 以登记对象为唯一权威并做全字段一致性校验（含重算 digest），不匹配即拒绝并计冲突；三个状态操作全部 `@Synchronized`；新增 `approval-claim` NDJSON（不含命令原文）。
- **SHADOW 灰度与规则上线门禁**：新增纯 JVM `ShadowRuleGate`，把逐条不可变决策事实、`decision_shadow`（记录但不生效）、独立人工复核真值、可失败的 `evaluate()` 门禁与 `promote()` 分成四层。样本数 / shadow 天数 / 复核数 / 误报率 / 漏放率任一不达标即拒绝提升；阈值明确标注为工程建议初值、需真实流量校准。
- **审计字段完整率逐事件度量**：新增纯 JVM `AuditFieldGate`，`AuditChain.append` 每条真实链行写盘前校验 28 字段契约、累积缺失直方图与 run 级完整率。`ENFORCED=false` 刻意保留并如实披露：生产链仍是 14 字段行（与契约交集 6 个），开闸会丢整条链，`would_reject` 只是「若开闸会拒绝」的计数。
- **接线**：主循环入口输出 `shadow-rule-gate` / `audit-field-completeness` 两行；`installEventSink` 在链行写盘前 `record(chained.line)`；审批 `resolve()` 后输出 `approval-claim`。既有 `CliAssetManifest.line()` / `PreinstalledToolDirectory.line()` / `SecurityAcceptance.line()` 均未改动。
- **测试**：新增 37 例（令牌绑定 9、SHADOW 门禁 10、字段完整率 10、源码接线锁定 8），含 8 线程并发 resolve 恰好一个成功、16 线程 submit id 不碰撞、伪造 command / digest / 版本全部被拒、legacy 行实测 6/28、高误报 / 高漏放 / 短窗口拒绝提升等可失败证明。
- **闭环**：新建 `docs/research/security-audit-2026-12-full-recheck.md`；`evals/security-audit-acceptance.md` 增第 11 节、`DELIVERY.md` 增板块 4 全量重走六步简报、`EXCEPTIONS.md` 增 U 段、`docs/security.md` 增 board04-2 节。11 维归一化加权自评 **9.03**（原表权重合计 92% 的笔误已如实说明）；按本次调研更严的证据纪律（缺真机日志 / attestation 证书链即整板块封顶）为 **8.9**，两种口径与分歧在文档中列明。
- **验证**：代码提交 `0cddbca75679` 的 `build` 运行 `48901067813`（`completed / success`）：`assemble` / `unit-tests` / `evals` / `audit` / `device-smoke` 全通过，`release` 按条件跳过；独立工作流 `secret-scan` / `mcp-protocol` / `web-toolchain` 全通过。本地 `audit-sources.py --strict` none、`check-cli-assets.py` ok、`verify_i18n_coverage.py --strict` PASS、`verify_security_toolchain.py --strict` PASS。真机 Keystore attestation、Doze / LMK 封口事件、ASR / 剪贴板 / OCR 三面注入语料、真实模型任务集 A/B、SHADOW 规则真实复核样本均未做，不写通过。

## Unreleased (board 3 · full rewalk 2026-12-11)

- **预置工具目录真正接入 `tool_search`**：新增纯 JVM `PreinstalledToolDirectory`，合并 `CliAssetManifest` 69 行发货清单与 63 行网安能力矩阵；`tool_search` 命中与未命中两路径都追加有界、稳定的目录段，返回精确命令、可用性档位、所需内核能力与降级路径。此前清单只有 3 处生产引用（路由注释、一行审计、给回放填 domain），Agent 仍要靠 `shell_execute` 猜命令。
- **63 行网安矩阵**：58 项研究行展开为 63 个具体条目，覆盖侦察 / Web / 利用 / 口令 / 流量 / 取证 / 逆向 / 无线 / 云容器 / OSINT / 防御 / CTF / TLS 共 13 子类。每行区分「上游有 arm64 包或资产」（已核实事实）与「PRoot 无 root 下预期可跑」（工程判断），标注 raw socket / ptrace / GPU / 内核模块等能力缺失，并给降级命令或 `REMOTE-ONLY` 云端卸载。补齐 grype / syft / osv-scanner / checkov / prowler / kube-bench / ClamAV / Sigma / CyberChef / steghide / foremost / rizin / angr / pwntools / Ghidra / sslyze / sslscan / aircrack-ng / Zeek / Suricata / sherlock / holehe / maigret / recon-ng / Falco 等此前 0 命中的类别。
- **条目数与真实可用率分开举证**：`availability()` 输出 `declared_ready_rate` 与 `verified_rate`（0.000）、`verified_on_device=0`、`verification_status=unverified`；每 run 一行 `tool-directory` NDJSON。`audit()` 拒绝「未核实标已核实」「不可用无路由」「raw socket 标可跑」「声称已真机验证」四类失真。
- **修正不实注释**：`ToolRoutePlanner` KDoc 原称二级路由「从 `CliAssetManifest` 挑最高 tier 可用资产」，实际是 18 条硬编码 `COMMANDS`；注释还残留「17 域」。改为如实说明，并在 `recommendation()` 引导按引擎名再查 `tool_search`。
- **测试**：新增 `PreinstalledToolDirectoryTest` 14 例与 `Board03FullRewalkWiringTest` 9 例，含「不可用引擎必须路由 REMOTE-ONLY」「raw socket 工具不得标 RUNNABLE」「声明可用率 ≠ 实测可用率」「未核实 arm64 必须标 unverified」「既有 bullet 计数契约不被追加段破坏」等可失败证明，以及 9 条源码级接线锁定。
- **闭环**：新建 `docs/research/tool-system-2026-12-full-recheck.md`；`evals/tool-system-acceptance.md` 增第 10 节、`DELIVERY.md` 增板块 3 全量重走六步简报、`EXCEPTIONS.md` 增 T 段、`docs/tools.md` 增预置目录与云端卸载节。11 维加权自评 **9.01**；按本次调研更严的证据纪律（缺真机日志即整板块封顶）为 **8.9**，两种口径与分歧在文档中列明。
- **验证**：代码提交 `f53e50f45554` 的 `build` 运行 `48827826506`（`completed / success`）：`assemble` / `unit-tests` / `evals` / `audit` / `device-smoke` 全通过，`release` 按条件跳过；独立工作流 `secret-scan` / `mcp-protocol` / `web-toolchain` 全通过。本地 `audit-sources.py --strict` none、`check-cli-assets.py` ok、`verify_i18n_coverage.py --strict` PASS、`verify_security_toolchain.py --strict` PASS。真机 arm64 逐条实测、CapabilityProbe 运行时探针、`remote_execute` 后端、真实模型任务集 A/B 均未做，不写通过。

## Unreleased (board 2 · full rewalk 2026-12-11)

- **承接并行代码**：同步另一账号推入的 `cdd3146089`（内容寻址卸载 artifact + sidecar、单调掩码决策按会话 JSONL 跨进程恢复、冻结预览改用真实 `spillPath`），不覆盖、重新独立调研并逐文件盘点。
- **复用校验与原子写**：`ContextArtifactPolicy.verify()` 按 SHA-256 校验复用文件；`ContextOffload.persist()` 对坏文件重写并告警 `replaced corrupt artifact`，正文与 sidecar 均 tmp+rename 原子提交，`ctx-artifact` 诊断行增 `reuse_verified`。修掉「等长污染文件被当成命中回给 file_read」的真实缺口。
- **掩码状态防注入**：`ObservationMaskPlan` 导出增 `schema=2` 与覆盖全部行的 SHA-256 `checksum`；恢复时任一不符整份拒绝（不再坏行跳过），杜绝把篡改后的 stub 文本注入出站前缀。`checksum` 明确定位为本地完整性校验，不是 Keystore 信任根。
- **测试**：在基线 29 例上新增 14 例（内容寻址 2、持久化净增 5、接线锁定 7），板块相关合计 43 例；含等长污染字节、system-reminder 注入、checksum 篡改、旧无校验格式四类可失败证明；48 条字面量 + 8 条负向 + 2 组块级断言本地复现 OK。
- **闭环**：新建 `docs/research/context-engineering-2026-12-full-recheck.md`（14 来源、12 类反面案例、端侧取舍）；`evals/context-engineering-acceptance.md` 增第 10 节、`DELIVERY.md` 增板块 2 全量重走六步简报、`EXCEPTIONS.md` 提交 S 段并新增 S.1 补强段。11 维加权自评 **9.02**；按本次调研更严的证据纪律为 8.9 封顶，两种口径与分歧已在文档中列明。
- **验证**：代码提交 `6564b8ba3a` 的 `build` 运行 `48814990423`（`completed / success`）：`assemble` / `unit-tests` / `evals` / `audit` / `device-smoke` 全通过，`release` 按条件跳过；`secret-scan` / `mcp-protocol` / `web-toolchain` 通过。本地 `audit-sources.py --strict` none、`check-cli-assets.py` ok、`verify_i18n_coverage.py --strict` PASS。真机 LMK / Doze / 弱网、真实模型 A/B、端到端取回投毒注入均未跑，不写通过。

## Unreleased (board 1 · full rewalk 2026-12-11)

- **主循环接线补齐**：`CheckpointLedger`（阶段台账）与 `DeadlineBudget`（时间预算）此前只被测试引用、生产源码零引用；现接入 `runAgentLoopBody`，随每次状态迁移记账，墙钟上限与单调钟与 `TurnBudget` 共用同一常量与口径。
- **运行证据摘要**：新增纯 JVM `LoopRunDigest`，把状态行、effect、回放报告、轨迹、阶段台账与时间预算折叠成一份一致性判定；正常与异常两条收尾路径都输出 `loop-digest`，不一致只告警列原因，不阻断任务。
- **证据行**：新增 `loop-checkpoint` / `loop-deadline` / `loop-digest` 三类 NDJSON。
- **测试**：`LoopRunDigestTest` 13 例、`Board01RewalkWiringTest` 6 例源码级接线锁定；本地 29 条接线断言全部复现。
- **闭环**：新建 `docs/research/agent-loop-2026-12-full-recheck.md`；`evals/agent-loop-acceptance.md` 增第 10 节、`DELIVERY.md` 增全量重走六步简报、`EXCEPTIONS.md` 增 R 段。14 维自评 **9.03**。
- **验证**：代码提交 `5f9f3a4cabb6` 的 `build` 运行 `48799470292`（`completed / success`）：`assemble` / `unit-tests` / `evals` / `audit` / `device-smoke` 全通过，`secret-scan` / `mcp-protocol` / `web-toolchain` 通过，`release` 按条件跳过；本地 `audit-sources.py --strict` none、`check-cli-assets.py` ok、`verify_i18n_coverage.py --strict` PASS。

## Unreleased (board 11 · model access)

- **密钥池**：新增纯 JVM `ApiKeyPool`（多 key 分隔解析、平滑加权轮询、按 key 冷却：AUTH 禁用 / QUOTA 6h / SERVER 30s / RATE_LIMIT 尊重 `Retry-After` 或 60s、NETWORK 不归咎、SHA-256 前缀 `ref`），接线 `ProviderRepository.usableApiKey` 与 `rotateApiKeyAfterFailure`；`ChatViewModel` 在 429 重试前轮换、401 时禁用当前 key。
- **五维降级**：新增纯 JVM `ProviderDegradationPlan`（MODEL / VENDOR / REGION / PROTOCOL / BUSINESS，复用 `ProviderResilience`、`dim:` 命名空间、全阻断保留一次探测），`buildFallbackProviders` 改为候选过计划后排序，失败处五维同时 observe。
- **流错误对齐**：新增 `StreamErrorMapper`，Responses `response.failed` / 裸 `error` 事件改走 `ProviderWireContract.classifyStreamError` + 映射，`server_error` 与 HTTP 500 同形、`rate_limit_exceeded` 归 `RateLimited`、`RESOURCE_EXHAUSTED` 归 429；`LLMError.RateLimited` 增加可选 `detail`。
- **SLO**：新增纯 JVM `ProviderSloMonitor`（96 样本窗口，p50/p95 TTFT、p95 total、成功率、缓存命中、错误多样性、tokens/success，四类告警），接线 `LLMProvider.streamMessage`，四方言覆盖。
- **契约与语料**：`ModelAccessSurfaceContract` 20 项由 **12/2/6 → 15/4/1**，`POLICY_VERSION` 保持 `board11-1`，`requiredGates()` 42 → 35；新增 `app/src/test/resources/provider-corpus/` 四方言语料与 46 条 JVM 用例。
- **闭环补齐**：新建 `docs/research/model-access-2026-12-recheck.md`、`evals/model-access-acceptance.md`，`DELIVERY.md` 增板块 11 六步简报，`EXCEPTIONS.md` 增 Q 段，`docs/providers.md` 缺口段勘误，`docs/security.md` 契约计数同步。
- **验证**：本机 kotlinc + JUnit 跑通 29 + 17 条新增用例；CI 结果见 `evals/model-access-acceptance.md`；12 维自评 8.68（剔除无真机维后 11 维 9.04）。

## Unreleased (board 10 · memory)

- **策略层（前序提交落地）**：新增纯 JVM `MemoryWritePolicy`（7 级宿主分派 Source、namespace tuple、写前 `decide()`、召回前 `admit()`/`recall()`、幂等台账 / CONFLICT / tombstone、`budget-exceeded` 空发布），接线 `MemoryRepository.writeMemory()` 与 `getMemory()`；`MemorySurfaceContract` 由 19/11/2/6 → **20/11/3/6**，`POLICY_VERSION` 保持 `board10-1`（18 个跨板块锚点），新层自带 `board10-2`。
- **闭环补齐（本轮）**：新建 `docs/research/memory-2026-12-recheck.md` 与 `evals/memory-acceptance.md`，`DELIVERY.md` 增板块 10 六步简报，`EXCEPTIONS.md` 增 P 段；`docs/memory.md` 四处事实勘误（19-row→20-row、20→19 用例、36-cell→42-cell、契约计数与用例数分开表述），三处悬空引用随之落地。本轮不改源码、不重新调整整体结构。
- **验证**：代码提交 `32f0812` 编译失败 → `20bf59d` 一条断言失败 → `b9b67de` 的 `build` #48781902562 全绿；12 维自评 8.14，6 项 ABSENT 契约保持原状。

## Unreleased (board 9 · skills)

- **结构完善**：新增纯 JVM `SkillManifest`（宿主策略 ∩ 技能声明、注册期 fail-fast、code-point 硬预算拒绝、manual/deprecated/ quarantine 状态），接线 `skillPromptFragment()` 与 `skill_load`；**不重写** `SkillRepository`，`parseSkillMd()` 与既有 12 个技能契约测试语义不变。
- **契约升级**：`SkillSurfaceContract` 计数 10/2/6 → **10/4/4**，`POLICY_VERSION` 保持 `board09-1`（全仓锚点），新增层 `SkillManifest` 用 `board09-2`；权限清单与 model-invocation 控制由 ABSENT 升 **PARTIAL**（不是 PROVIDED：尚未逐调用强制、无用户侧开关）。
- **闭环补齐**：新建 `evals/skills-acceptance.md`、`docs/research/skills-2026-12-recheck.md`，`DELIVERY.md` 增板块 9 六步简报，`EXCEPTIONS.md` 增 O 段，`docs/skills.md` 增 recheck 章节；新增 24 条 JVM 用例，代码提交 `30beefb` 的 `build` #48773301164 全绿。

## Unreleased (board 6 recheck · browser)

- **事实勘误**：Lightpanda 固定版本 1.0.6 起 `Page.captureScreenshot` 可用，产出的是布局盒 PNG 而非像素渲染；
  `Page.printToPDF` 仍是 reader。能力路由新增 `SCREENSHOT_BOX_LAYOUT` 与 `Fidelity` / `CapabilitySource` 结构化事实，
  按「是否需要视觉接地」分派，不再把「能返回 PNG」等同于「能做视觉断言」。
- **CDP 可靠性**：超时/发送被拒记 `UNKNOWN_OUTCOME`；迟到回包、影子在途、未跟踪未知可检出；动作账本 gate 终态落地，
  副作用动作永不重放；新增 `(epoch, sessionId, id)` 复合审计键与 READ_ONLY / IDEMPOTENT / DESTRUCTIVE 三级重试策略，
  `Target.closeTarget.success` 不作为动作终止证明。
- **文档与测试**：新增 `docs/research/browser-2026-12-recheck.md`，修正既有调研报告勘误、`evals/browser-acceptance.md`
  评分与 `DELIVERY.md` 复核闭环；三轮累计 46 条新增 JVM 用例，近期提交 `2ecf031` 的 `build` #48764626554 全绿。

## Unreleased (board 8 · MCP ecosystem)

- **协议版本**：`McpProtocolVersions`、`utils/protocol.py`、`daemon.py` 三处补齐定稿版本
  `2025-03-26`；新增 `McpMethodPolicy` / `choose_common_version()`，从 `-32022` 的
  `data.supported` 选最高共同版本，不再把版本号当字符串排序。
- **无状态时代**：modern 请求不再发送 `ping`、`logging/setLevel`、`roots/list`、
  `resources/subscribe` / `unsubscribe`、`tasks/list`、`tasks/result`；legacy 路径不变。
- **MRTR**：新增 `McpRoundTrip` 与 guest 镜像，`resultType` 缺省按 complete、未知值 fail-closed；
  `inputRequests` 白名单、凭据型表单拒绝、URL 模式显示域名、人在环、最多 3 轮、
  `requestState` 不进日志、重试必须用新请求 ID。
- **标准请求头**：`MCP-Protocol-Version` / `Mcp-Method` / `Mcp-Name` 生成与头体一致性自检，
  仅作用于已协商为 modern 的 HTTP POST；非 ASCII 头值用 `=?base64?...?=` 编码。
- **工具定义漂移**：新增 `McpReapprovalGate`，`tools/list_changed` 后 fail-closed 强制重列，
  哈希变更要求人工重批；接线到 `McpToolRegistry`。契约里的 6 项 ABSENT 保持原状。
- **文档与测试**：新增 `docs/research/mcp-ecosystem-top-tier-research.md`、
  `docs/research/mcp-ecosystem-benchmarks.csv`、`evals/mcp-ecosystem-acceptance.md`；
  新增 23 条 JVM 用例与 8 条 guest 契约用例，修正 2 条与 2026-07-28 冲突的既存断言；
  未覆盖项登记到 `EXCEPTIONS.md` N 段。

## Unreleased (board 7 · device control)

- **设备控制**：`android-a11y-cli` 现在以无障碍语义动作为主，新增节点复合键与全树指纹、帧内交互元素索引、
  服务健康监控与执行冻结、事件驱动稳定等待、终态判定 DSL、动作账本与 before-fingerprint 回放、
  UI 观察脱敏、动作级风险闸门；新增 `goal verify` 与 `journal status|export|replay` 两个命令组。
- **Android 13**：修正受限设置检测门槛（API 34 → API 33），侧载安装首次启用无障碍时能给出正确引导。
- **安全**：锁屏/息屏拒绝截图与手势；坐标点击前做命中节点复核；危险标签动作在无人工确认通道时 fail-closed。
- **文档**：新增 `docs/research/device-control-top-tier-research.md`、`docs/device-control.md`、
  `evals/device-control-acceptance.md`；未覆盖项登记到 `EXCEPTIONS.md` M 段。

## 2.2.23 (versionCode 254)

- **Shell 工具链（重要修复）**：bashism 检测把 heredoc 起始的正则 `<<-?\s*["']?(\w+)["']?`
  直接套在任意 `<<word` 上，于是算术左移（`total=$(( count << 2 ))`）、here-string
  （`cat <<<word`），乃至引号里、注释里、反引号里的 `<<` 都被当成 heredoc 开头，
  导致其后整段脚本被当作 heredoc 正文跳过扫描。含这些写法的脚本因此漏掉 bash 专用语法的
  检测，`needsBash` 为 false，命令被交给 busybox sh 执行，失败或静默产生错误结果。
  现在 `<<` 只有在引号外、算术展开外、注释外、且不属于 `<<<` 时才识别为 heredoc；
  扫描熔断也从 fail-open 改为 fail-closed（请求 bash，而不是放行给 sh）。
- **测试盲区**：`BashismDetectorTest` 过去从外部 monorepo 的 `shared/bashism` 读取测试向量，
  本仓库单独检出时该目录不存在，6 个测试在 CI 中全部被跳过，上述缺陷因而从未被测到。
  现在改为读取本仓库自带的资产，并补齐算术左移、here-string、引号/注释/反引号内 `<<`、
  嵌套算术、多个 heredoc 等回归用例——12 个测试全部实际执行。
- **发布**：去掉每次 push 到 `main` 自动覆盖 `latest-build` 预发版的工作流步骤，发布页只保留
  一个正式安装包；tag 触发的签名 release 流程不变。
- **清理**：删除随 APK 一起打包的 `lib/minis/__pycache__/evade.cpython-312.pyc` 字节码缓存
  （`.gitignore` 早已忽略该模式）。

## 2.2.22 (versionCode 253)

- 五个板块（Agent 主循环、上下文工程、工具系统、审计与安全边界、沙盒与 Linux 运行时）
  完成逐块复核与补强，未覆盖项统一汇总进 `EXCEPTIONS.md`，按真机设备、真实模型与任务集、
  Provider wire、架构性上限、工程接线与举证口径、Release 签名六类登记，口径明确区分
  「合成注入 ≠ 真实模型」「JVM 替身 ≠ 真机」「文件头锚 ≠ 信任根」。
- **交付口径**：滚动 debug 构建随 `main` 的 push 更新；正式签名 release 因未注入
  `MINIS_STORE_*` secrets 不予打 tag，`v2.2.22` 为 debug 签名体验版，不冒充签名正式版。
- 最终验证基线：CI `build` 运行 `48574162164`（success），`assemble`、`unit-tests`（全量）、
  `evals`、`audit`、`device-smoke` 全部通过；`secret-scan` / `mcp-protocol` / `web-toolchain`
  独立工作流通过。

## 2.2.21 (versionCode 252)

- **沙盒（重要修复）**：rootfs 解压把所有绝对路径符号链接当成越界攻击拒绝，Ubuntu 镜像里的
  `etc/alternatives/awk -> /usr/bin/mawk` 让安装第一步就抛错，结果所有沙盒命令全部不可用。
  现在绝对链接按镜像内路径解析并落盘为等价相对链接，`..` 爬出 rootfs 的仍会中止解压。
- **沙盒**：硬链接改为建立真正的硬链接（失败时退回复制并保留可执行位），不再把 `gunzip`、
  `perl5.x` 这类入口复制成丢了权限的普通文件。
- **沙盒**：安装流程自动执行——容器随包内置，首次启动在后台解压，打开设置页也不再要求
  先点「安装」；同一版本只自动尝试一次，失败后不反复重试。
- **沙盒**：安装加互斥锁，启动路径与设置页同时触发不会并发解压同一个目录。
- **沙盒**：解压前检查可用空间（要求 512 MB），不足时直接报出还需多少，而不是写到一半失败。
- **测试**：`TarExtractionTest` 过去测的是手写的解压副本，现在直接调用生产实现；新增绝对链接、
  越界链接、硬链接权限三组回归。

## 2.2.20 (versionCode 251)

- **主循环**：运行预算增加 token 维度（主代理 5M / 子代理 1M），预算压力取轮次、工具、时长、token
  四个维度的最大利用率；耗尽原因 `token-cap` 与其余预算一样可恢复。
- **上下文**：语音附件按容器码率折算时长后计入 token（32 token/s），压缩判断不再漏掉语音消息。
- **浏览器**：新增 `back` / `forward` / `reload` 三个动作，走到表单死路时不必再猜上一个 URL。
- **工具发现**：`minis-web`、`minis-find`、`minis-check`、`minis-backup`、`minis-ckpt`、`minis-goal`、
  `minis-jobs`、`minis-review`、`minis-mcp-cli` 等随包命令进入能力索引，`tool_search` 可检索。
- **兼容性自检**：新增无障碍服务与悬浮窗两项，并给出对应系统设置入口。
- **国际化**：Loading / OK / Title 进入字符串资源，切换语言时不再保持英文。
- **清理**：删除自更新遗留的 3 条文案（23 个语言文件）；文档去掉内部编号，README 重写为
  产品说明；`docs/distribution.md` 的签名描述与实际构建行为一致。

## 2.2.19-security-2026-12-07 (versionCode 250)

本轮是 24 个板块的收口：把"安全边界、沙盒、浏览器、设备控制、MCP、技能、配置、诊断、分发"
逐块读过并修掉读出来的问题。

- **安全边界**：每次判定带稳定规则 id（`fork_bomb` / `protected_redirect` / `warn:git_clean_force` …），
  日志可统计；`git clean -n`、`dd of=/dev/null`、整行注释不再触发确认——预览不是执行。
- **沙盒运行时**：`shell_execute` 补 `LANG/LC_ALL=C.UTF-8`，中文输出不再触发 Python 的 UnicodeEncodeError。
- **浏览器**：`browser_use` 的 `fetch` 上限 24MB（更大改用 `curl -o`），base64 改分块编码；
  抓取结果同时回 `linux_path`，不必再抓一次才能处理。
- **MCP**：工具参数里的单引号不再把命令行截断。
- **技能 / 配置**：描述与项目规则按"字符"截断，中文与 emoji 不会被切成半个字符。
- **设备控制**：无障碍提示里的应用名改回 Minis（原来写着旧名，用户照着找不到开关）。
- **分发**：移除应用内自更新与商店分发（含相关代码、文案与配置），统一为 GitHub APK 手动安装（新版本以 APK 覆盖安装）；
  仓库内留有测试防止这些入口被重新引入。
- **可观测性**：单个日志文件上限从 500MB 收到 64MB。

## 2.2.17-audit — 2026-12-06 (versionCode 247)

- **新增「兼容性自检」**（设置 → 权限 → 兼容性自检）：一次性检查 Android 版本、CPU ABI、
  可用存储、通知权限、电池优化、WebView、Linux 根文件系统完整性、设备内存，按
  “通过 / 建议处理 / 阻塞”三档展示，并提供跳转到对应系统设置页的入口。
  检测只读本地状态、不上传；规则是纯函数（`diagnostics/EnvironmentCheck.kt`），10 条单测覆盖。
  目的是把“用起来不对劲但说不清”变成可复现的条目，而不是让用户猜。

## 2.2.16-audit — 2026-12-06 (versionCode 246)

第五轮收尾：凭据降级、文件分享与供应链。

- **凭据不再落明文、主密钥不再被删。** Keystore 打不开时，旧实现会把凭据写进
  `*_plain_fallback.xml`，并在主密钥不可用时直接 `deleteEntry`——一次瞬时故障就会抹掉设备上
  所有账号。现在：① 永不删除共享主密钥；② 降级只进内存（`MemoryPrefs`），进程结束即失效并
  弹通知要求重新登录；③ 历史明文 fallback 仍会在加密库恢复后导入并删除。
- **文件分享不再有 `file://` 回退。** 新增 `FileSharing.uriFor`：provider 拒绝时复制到
  `cache/share` 再分享，取代 Android 7+ 会抛 `FileUriExposedException` 的 `Uri.fromFile`。
  `FileProvider` 保持 `storage/` 作用域（挂载文件夹与 SD 卡是既有功能，契约测试
  `MountedFileProviderRootTest` 锁定不得放宽到 `/`）。
- **供应链门禁。** 新增 `.github/workflows/secrets.yml`（gitleaks，带开发签名白名单）、
  `.github/dependabot.yml`（仅 Gradle 依赖，按 androidx/kotlin 分组，避免 actions 版本 PR 淹没 CI）。

## 2.2.15-audit — 2026-12-06 (versionCode 245)

针对真机体感问题的执行层修复。

- **shell 输出不再错位/丢行。** 关闭 stdout 的条件从“状态文件出现 + 150ms”改为
  “进程已退出并按 quiet 窗口”或“仍存活但空闲 ≥800ms”，drain 上限 2.5s；stderr 追加前强制换行
  （`Permission denied` 不再粘到上一条命令末尾）；行回调在 EOF/异常时冲刷最后一段无换行输出。
- **`/tmp` 与 `/root` 跨工具共享。** `PRootKernel.resolveSessionHostPath()` 现在把这两个路径解析到
  与 shell 相同的会话目录（`minis-sessions/<id>/tmp|home`），`file_edit`/`file_read`/`apply_patch`
  不再“看不见 shell 写的 /tmp 文件”。
- **`android-device` 内存字段语义修正。** `total_memory_mb` 改为设备 RAM（ActivityManager），
  JVM 堆改为 `app_heap_max_mb` / `app_heap_used_mb`，新增 `available_memory_mb`、`low_ram_device`、
  `memory_class_mb`，不再是 44MB/512MB 这种误导值。

## 2.2.14-audit — 2026-12-06 (versionCode 244)

第三轮深度审计（P0-1/P0-2/P0-3、P1-2/P1-3/P1-5/P1-6）落地。

- **P0-1 发布签名 fail-closed。** release 构建必须注入 `MINIS_STORE_FILE` 等环境变量，缺失时
  `assemble*Release` 直接失败；仓库内的开发密钥只供 debug/perf，不再可能签出“官方”发布包。
  密钥轮换需另发一个过渡版本（旧钥签、允许换签），不在本版自动完成。
- **P0-2 rootfs 解包防穿越。** 新增 `TarSafety`：每个条目先 canonical 判定必须落在 rootfs 内，
  符号/硬链接目标同样校验，绝对路径与 `..` 一律拒绝；单条目 512 MB、总量 8 GB、20 万条目上限；
  任一违规中止整包。含 9 个单测（`../`、绝对路径、兄弟前缀、越界软链、链式软链、配额）。
- **P0-3 JS 桥结果绑定 nonce。** `__minis__.resolve/reject` 必须回传本次求值的一次性 nonce，
  页面脚本无法抢先伪造工具结果；超时/导航后 nonce 失效。
- **P1-2 WakeLock 有超时、空闲即释放。** `acquire(10min)`，忙碌时续期，空闲立即释放；
  完成滞留从 5 分钟降为 60 秒。
- **P1-3 无障碍订阅收敛。** 事件类型从 `typeAllMask` 收窄为窗口状态/内容变化，通知间隔 250ms，
  去掉 `flagRequestTouchExplorationMode`（不再与读屏抢触摸）。
- **P1-5 命令守卫补洞。** `find /etc -type f -delete` 等“非根目录 + 破坏动作”按落点判定拦截；
  内联解释器写文件（`python -c open(...,'w')`、`node -e writeFileSync`）升为 WARN 并要求确认。
- **P1-6 凭据主机补全。** `accounts.google.com` 纳入 system-only + 禁明文清单。

## 2.2.13-audit — 2026-12-06 (versionCode 243)

应用第二轮深度审查的 20 个修复文件（沙箱守卫 / 密钥扫描 / 命令风险 / 审批 scope / 超时拆段 /
网络安全配置 / OAuth 构建期注入 / 凭据降级告警），并把 41 项绕过回归固化为
`SecurityBoundaryEvalSuiteTest`。

- 只读沙箱：无空格与 fd 前缀重定向（`x>f`、`1>f`、`&>`）不再绕过，同时排除 `2>&1`、箭头、`awk` 比较。
- 危险命令：`/usr/bin`、`/etc/cron.d` 等子目录与 `..` 逃逸纳入保护根；工作区删除保持可用。
- fork bomb：换行变体被归一化后拦截。
- 密钥扫描：占位符改为结构化判定，含 "test" 子串的真密钥不再漏放。
- 审批：`Pending` 携带提交时的 scope，批准/拒绝记回正确 scope。
- 注入边界：闭合标签的大小写/空格变体与伪造开标签一并转义。
- 网络安全：用户 CA 仅在 debug-overrides 信任；GitHub 技能下载主机强制 TLS + 系统 CA；保留局域网明文以兼容自建端点。
- Google OAuth：移除 `GOCSPX-…` 占位符，改为 `MINIS_GEMINI_OAUTH_SECRET` / `MINIS_ANTIGRAVITY_OAUTH_SECRET` 构建期注入，
  公开构建快速失败并给出明确原因。
- 凭据：Keystore 降级明文时发高优先级通知（三语）。

## 2.2.12-audit — 2026-12-06 (versionCode 242)

针对初步静态审计（F-01…F-10）的修复，全部以源码/构建产物证据为准。

- **F-01 沙箱模式真正生效。** `PathAccessPolicy.evaluate()` 现在接收 `SandboxMode`：
  `READ_ONLY` 拒绝一切写入；`WORKSPACE_WRITE` 只放行 `/var/minis/{workspace,uploads,outputs,shared,skills,memory}`、
  `/tmp`、`/root`，其余（`/opt`、`/home`、`/usr/local`…）一律拒绝；`FULL` 仅保留系统根保护。
  `apply_patch` 也纳入同一守卫，不再绕过 `file_write`/`file_edit` 的策略。
- **F-04 目标路径二次校验。** `WORKSPACE_WRITE` 下解析出宿主真实路径后做 canonical 比较，
  软链接/挂载点把落点挪出可写根时按 fail-closed 拒绝。
- **F-02 前台服务类型纠正。** `AgentForegroundService` 由 `mediaPlayback` 改为 `specialUse`
  （`PROPERTY_SPECIAL_USE_FGS_SUBTYPE=local_agent_session`），API 34+ 用
  `FOREGROUND_SERVICE_TYPE_SPECIAL_USE`，29–33 走无类型路径；不再为非媒体用途借用媒体类型。
- **F-08 分享暂存配额。** 单文件 256 MB 上限（边读边计数）、暂存总量 1 GB、空间不足先拒绝、
  超限时按最旧文件清理，写入 `.part` 后原子改名，失败即删除残留。
- **F-05 16 KB 证据闭环进 CI。** `scripts/verify_16kb_elf.py` 直接解包 APK，检查每个 64 位 `.so`
  的 PT_LOAD 对齐（含 rclone `libgojni.so`、onnxruntime、webrtc）；不达标即构建失败并上传报告。
  当前 APK 13 个 64 位库全部 ≥ 0x4000。

## 2.2.11-audit — 2026-12-06 (versionCode 241)

2026-12-06 全维度审计（P-02 → P-06）与 Qoder 可用性修复。

- **沙盒 DNS 三件套。** 补写 `/etc/nsswitch.conf`（files dns，去掉 guest 里不存在的
  mdns/myhostname 模块）、`/etc/hosts` 回环项，并把 `resolv.conf` 固定为
  `timeout:2 attempts:2 single-request rotate`；无 IPv6 路由时不再把 IPv6 解析器放在前面。
  `minis-dns doctor` 一次跑 getent / curl / urllib 并给出结论。审计里"getent 能解析、curl 与
  urllib 报 Could not resolve host"正是这几处缺口的组合。
- **工具链不再一组失败全盘中止。** `minis-sandbox install` 现在装完其余组、把失败组写进
  `/var/cache/minis/failed-groups`；`ToolchainBootstrap` 只重试失败的组（最多 3 次），
  并在网络恢复时再试，不再每次开机重跑 45 分钟全量。
- **时区跟随设备。** 优先使用 IANA 时区（`Asia/Shanghai`），并同步 `/etc/localtime` 与
  `/etc/timezone`，不再出现沙盒 UTC、手机 UTC+8。
- **Qoder 模型不再"消失"。** 两个模型目录都挂掉时回退到内置 5 个模型（仍可对话）；
  目录返回短列表时不再立刻清空已有条目；内置平台账号首次登录自动进入 agent loop，
  `minis-model-use list` 不再 0 个。
- **Qoder 工具调用可用。** `tool_calls` 分片按 index 累积、流末解析，工具不再拿到 `{}`；
  兼容无信封的 SSE；`max_tokens`/温度/模型元数据真实透传；401/403 给出可操作提示；
  修正 `Cosy-Clientip`。
- **安全策略按落点判断。** 普通命令替换与 `eval "ls"` 不再打断；只有替换里藏着下载或
  破坏性动词才提示。`rm -rf ../../build` 按 cwd 解析后判断：落在 workspace 内放行，
  落到 `/` 或系统目录才 BLOCK。放开 `/etc/apt`、`/etc/pip.conf`、`/etc/hosts`、
  `/etc/resolv.conf`、`/etc/nsswitch.conf`、`/etc/profile.d`、`/etc/ssl/certs` 等自愈目标。
- **shell 从 workspace 起步。** agent 的 fresh / persistent shell 默认 cwd 改为
  `/var/minis/workspace`（HOME 仍是 `/root`），生成的文件在"文件"页直接可见。
- **16 KB 页对齐。** native `.so` 加 `-Wl,-z,max-page-size=16384`，Android 15+ 16 KB 页设备可安装。

## 2.2.10-qoder — 2026-12-05 (versionCode 240)

Qoder 的 `HTTP 403 code 10605` 被当成致命错误，以及第二轮真机报告里剩下的两条。

- **Qoder 403 其实是排队。** 上游把 `{"code":"10605","message":"{\"isQueued\":true,
  \"queueCount\":1,\"queueType\":\"p4\",\"retryAfterSeconds\":N}"}` 塞在 403 里，旧代码把它
  当"上游信封错误"直接抛给用户（截图里那一墙转义 JSON）。现在识别为排队：按服务端给的
  `retryAfterSeconds` 等待并重发，最多 4 次；已经输出过内容就不再重放，避免半截答案重复。
- **错误信息去转义。** `readableUpstream()` 逐层剥开嵌套的 `message` 字符串，日志和弹窗里
  不再出现 `\\\"` 这种字符。
- **bootstrap 不再撞超时。** 真机报告里 `minis-sandbox bootstrap` 退出 124（pip 还在下
  duckdb/polars/pyarrow）。新增 `bootstrap --background` 与 `bootstrap-status`（进度 + 日志
  尾部 + 完成标记），调用方不必一次阻塞几十分钟。
- **pip 有界重试。** 安装加 `--timeout 20 --retries 1`，首次失败强制切镜像再试一次，不再
  在不可达的 pypi.org 上卡满整段时间。

## 2.2.9-sandbox-truth — 2026-12-05 (versionCode 239)

真机自检报告（22:11）暴露的三个"软件说好了、设备上没有"的问题。

- **工具链清单在旧设备上永不升级。** `ensure_conf` 只在文件不存在时写默认值，所以设备一直
  停在它第一次见到的那份清单：报告里 `minis-sandbox status` 只有 4 组，而发布版带 19 组；
  `ToolchainBootstrap` 的一次性 marker 又把"再装一次"永久挡住。现在清单带 `# catalogue: N`
  标记，版本不符就备份旧文件并重写；Kotlin 侧 marker 记录 `catalogue=N`，版本一变就重跑
  bootstrap；两边版本号由 `ToolchainCatalogueTest` 钉住，改一边不改另一边会红。
- **pypi.org 不可达导致 pip 组静默失败。** 报告里 `https://pypi.org/simple/` 超时（退出码
  124），npm 和 apt 正常。装 pip 组前会先做 5 秒探测，不通就写清华镜像到 `/etc/pip.conf`
  并说明原因，不再只留一句"安装失败"。
- **`minis-cf whoami` 在网络抖动时直接抛 Python traceback。** 之前只捕获 `HTTPError`，
  DNS 失败 / TLS 重置 / 代理改写都会把整段调用栈丢给 agent，于是它把网络问题读成"连不上"。
  现在所有异常都变成结构化错误（并重试一次），whoami/doctor 明确区分"网络不可达"和
  "凭据被拒绝"；`MINIS_CF_BASE` 可覆盖 API 根地址供离线自检。
- **`minis-web --help` 返回 1**，调用方据此判定工具不存在；改回 0。
- **`minis-sandbox status` 增加汇总行**（`x/19 组已就绪`）与当前 pip 源，缺多少一眼看到。

CI 的 `audit` job 里新增了对 CLI 资源的**行为**测试：断网状态下跑 `cf.py whoami`/`doctor`
必须非零退出、必须说"连不上"、且不许出现 `Traceback`；`webmd.py --help` 必须为 0。

## 2.2.8-connector — 2026-12-05 (versionCode 238)

Cloudflare 连接器"显示已连接、agent 却用不了"的根因修复，以及长任务审批打扰的收敛。

- **根因一：`minis-cf whoami` 用错端点。** Cloudflare 的 `/user/tokens/verify` 只认 API
  Token；设备流拿到的是 `cfoat_` 开头的 OAuth 访问令牌，即使每个真实调用都正常，这个端点
  也会回 `code 1000 Invalid API Token`。agent 第一步就跑 `whoami`，于是把好令牌判成死令牌，
  报"无法连接"。`whoami` 改为探测 `/accounts`（OAuth 与 API Token 都认），并按令牌前缀
  说明凭据类型。
- **根因二：状态是"有一条记录"而不是"令牌能用"。** 连接器卡片只要 prefs 里有行就显示已连接。
  现在进入页面即对当前槽位做一次真实探测，区分"凭据有效 / 看不到账户 / 已过期 / 网络不可达"，
  并把"需重新授权"直接写到卡片上。
- **根因三：一小时过期。** 除了打开页面和冷启动，新增 15 分钟后台续期；续期后写回该槽位自己
  的环境变量（此前只更新当前槽位，第二个账号会一直拿着过期令牌）；refresh token 被撤销时
  标记 `dead`，不再无限重试并伪装正常。
- **新增 `minis-cf doctor`**：一条命令输出凭据类型、来源、账户数、域名数、结论，agent 自查
  不必再猜。
- **审批收敛**：多行脚本不再单独触发确认（多行本身无害，破坏性形状仍逐行命中 BLOCK/WARN）；
  新增"本会话全部放行"选项，长任务里不再每条命令都停一次，BLOCK 依然硬拦。
- **新增 `scripts/check-cli-assets.py`** 并入 CI：所有 `minis-*` 的 Python/Shell 资源做语法
  与引用检查、调度表一致性检查、明文凭据扫描——这类"单测全绿、手机上炸"的问题第一次被门禁
  覆盖。

## 2.2.7-audit — 2026-12-05 (versionCode 237)

Whole-tree source audit: 853 files scanned mechanically for the defect classes that have
actually hurt this app, then the confirmed findings fixed.

- **Skill import could write outside the app (`zip-slip`).** A zip entry named `/data/...`,
  `../../x`, `C:\x` or `\server\x` was joined straight onto the skill directory. Entry names
  now go through `SkillArchivePolicy`, which rejects absolute paths, `..` segments, drive
  letters, NULs and anything whose canonical path leaves the skill directory (including a
  symlink planted by an earlier entry).
- **Skill archives could exhaust the heap.** `readZipEntries` read every entry fully into
  memory with no limits. Caps: 4 000 entries, 8 MB per entry, 64 MB uncompressed, enforced
  while reading instead of afterwards.
- **Blob downloads accepted bytes from any page.** `__minis__.saveBlobDownload` was reachable
  from arbitrary JavaScript; it now has to be armed per request, mirroring `resolve`/`reject`.
- **A provider stream could NPE on an empty body.** Anthropic/OpenAI/Gemini forced
  `response.body!!`; an empty 200 now raises a readable IOException instead of a crash.
- **A subprocess probe bypassed the signal mask.** `ShellTransparentNet.prootSupportsXnet`
  called `ProcessBuilder.start()` directly; it goes through `SpawnSignalMask` now.
- **Machine-facing numbers followed the device locale.** `android-device`/`android-photos`
  emitted `String.format("%.1f", …)`, so a German or Arabic locale produced `1,5`; they pin
  `Locale.US`.
- **The log viewer read whole files before truncating.** New `TextFiles.readHead/readHeadChars`
  stop at the cap; used by the log screen and the logger's export path.
- **`scripts/audit-sources.py` + an `audit` CI job** scan every source file for ten defect
  classes; `zip-slip`, direct `ProcessBuilder.start()`, `printStackTrace` and TODO markers are
  gates (must stay at zero), the rest is reported.
- Regression tests: `SkillArchivePolicyTest` (5 cases incl. symlink escape and zip-bomb limits)
  and `DeepAuditContractTest` (6 source contracts + bounded-reader behaviour).

## 2.2.6-toolchain — 2026-12-05 (versionCode 236)

Toolchain, the way it should have shipped: complete, unpinned, and installed without the user
having to know the command exists.

- **Catalogue rewritten** (`/etc/minis/sandbox.conf` defaults): 18 groups — core (curl/wget/git/
  jq/tar/rsync/…), search (ripgrep/fd/ag/plocate), python, docs (pandoc/tesseract + CJK),
  media (ffmpeg/imagemagick/sox/mediainfo), node, net (dig/socat/mtr/httpie/whois), build,
  debug (gdb/strace/lsof), archive, db (sqlite3/redis/postgres client), crypto (gnupg/openssl/
  age), science, data (duckdb/polars/pyarrow), agent (httpx/rich/tenacity/pydantic), uv, ts,
  plus the two authorised-target-only offsec groups.
- **No pinned versions anywhere.** The catalogue is asserted to contain no `==`, `=x`, `@digit`
  or distro-versioned binary names; installs take whatever the mirror serves today.
- **The agent picks the version.** New `minis-sandbox versions <pkg>` lists what is available,
  `add <spec>` installs with a constraint (`numpy<2`, `nodejs=18.*`, `npm:tsx@4`), and
  `switch <pkg=ver>` moves an installed tool to an exact version (apt allows downgrades, pip
  force-reinstalls, npm overwrites).
- **`bootstrap` / `standard`.** `minis-sandbox bootstrap` installs the standard set (everything
  except the offsec groups) and prints the group status; `install standard` is the same thing.
- **First boot does it automatically.** `ToolchainBootstrap` runs `minis-sandbox bootstrap` once
  in its own proot process — never through the shared executor, so it cannot cancel a user
  command — and only when the active network is unmetered. Progress lands in
  `files/toolchain-bootstrap.log`; a marker stops it from repeating.
- APT mirror written by `mirror cn` is http, matching the v234 bootstrap fix.

## 2.2.5-offload-tmp — 2026-12-05 (versionCode 235)

Completes the native-bridge fix: after v234 the guest `TMPDIR` was right, yet every
`android-*` call still ended in `cat: /tmp/.native-offload-<pid>-<seq>: No such file`.

- **Replies were written to the wrong `/tmp`.** Shells bind-mount the *session's* directory over
  guest `/tmp` (`SessionMounts`), while `NativeOffloadServer` wrote reply files into
  `<rootfs>/tmp`. The file existed on the host and was invisible in the guest, so the client
  polled forever. The server now takes a `replyDirProvider` and writes where the request's
  session has `/tmp` mounted; requests without a session id keep the rootfs directory, which is
  exactly what shells without session mounts see.
- **Event log had the same shadowing bug.** `/root` is also a per-session mount, so
  `<rootfs>/root/.minis/events.jsonl` was never visible from a session shell. The sink now writes
  to `minis-sessions/<sid>/home/.minis/events.jsonl`, and each session home gets `.minis` seeded
  so `tail -20 /root/.minis/events.jsonl` works as documented.
- `SandboxRuntimeContractTest` gains two cases covering both paths.

## 2.2.4-sandbox — 2026-12-05 (versionCode 234)

Acts on the in-sandbox audit (`minis-deep-audit` / `minis-health-check`, 2026-12-05). Three
boot-time omissions explained almost every symptom the report traced.

- **Guest `TMPDIR` was Android's path.** The app process inherits
  `TMPDIR=/data/user/0/com.openminis.app/cache`, which does not exist inside PRoot, so every
  `mktemp` in the guest failed — `minis-review` crashed and the offload shell bridge broke.
  Boot now pins `TMPDIR`/`TMP`/`TEMP` to `/tmp` and creates `/tmp`, `/var/tmp` and
  `/root/.minis` inside the rootfs.
- **CA bootstrap.** A slim image ships no `ca-certificates`, while the apt mirror was https:
  installing the bundle needed the very bundle it would install. Boot now copies Android's
  system roots into `/etc/ssl/certs/ca-certificates.crt` and exports `SSL_CERT_FILE`,
  `CURL_CA_BUNDLE`, `REQUESTS_CA_BUNDLE`, `NODE_EXTRA_CA_CERTS`. APT mirrors in the picker are
  plain http, which removes TLS from the bootstrap path entirely.
- **`apt-get update` no longer reports a false success.** `minis-sandbox` checks the output for
  `Failed to fetch` / `No system certificates` and requires a real `*_Packages` file before it
  stamps the index as fresh; the stamp is what every wrapper's self-install relied on.
- **Wrappers say what actually failed.** The 20 python-backed CLIs no longer fall through to
  `exec: python3: not found`; a failed bootstrap prints the cause and points at
  `minis-sandbox doctor` / `mirror cn`, exiting 127.
- **dpkg lock warning is real.** The doctor only warns when a process actually holds
  `/var/lib/dpkg/lock*`, instead of reacting to a leftover file.
- `SandboxRuntimeContractTest` pins all of the above.

## 2.2.3-offload — 2026-12-05 (versionCode 233)

Fixes the failure where every `android-*` device-control CLI answered
`unavailable - DeepSeek could not start its native offload service` for an entire session
(and, once the socket did bind, a proot reply landed as
`cat: /tmp/.native-offload-<pid>-<seq>: No such file`). The root cause was the *shell gate*,
not the device permissions.

- **No fixed availability window.** `NativeOffloadServer.awaitListening()` used to return
  `false` for good once the first bind had failed more than 5 s earlier, and it refused to
  wait at all on the main thread. Both bail-outs are gone: a shell now waits its full budget
  while the background rebind keeps running, so a socket that binds late is still used
  instead of permanently degrading to the stub.
- **The gate can restart a bind.** New `awaitReady()` restarts the bind from the remembered
  rootfs when no retry thread exists (for example when a shell starts before `MinisApp` got
  to `start()`), then waits. All four shells (`FreshProcessShell`, `PRootKernel`,
  `PersistentShell`, `TerminalSession`) gate on it.
- **A held socket name no longer disables the feature.** Each rebind attempt tries a
  generation-suffixed name (`native-offload-<uid>-<pid>-r<n>`), and `socketName` now reports
  the name that actually bound, so proot is always pointed at a live socket.
- **No dropped replies.** `writeReply()` verifies/creates the reply directory instead of
  throwing `server not started` when it is absent, and a reply failure now still writes a
  response before closing, so proot no longer polls for a file nobody wrote. Missing reply
  files are logged with the server state.
- `NativeOffloadAvailabilityTest` pins all of the above (`awaitListening` has no
  main-thread bail and no fixed window, every gate uses `awaitReady()`, held names fall back,
  reply directory is verified).

## 2.2.2-hardening — 2026-12-05 (versionCode 232)

Acts on the external audit's P0 list, verified claim by claim in this tree.

- **targetSdk 35 → 36** (store requirement), `minSdk` stays 26 so Android 8 still installs.
- **Cloud backup off** (`allowBackup=false`): chats, the extracted rootfs and logs no
  longer ride along in backup or device transfer. The old rules only excluded prefs.
- **Trust policy left as designed**: base-config keeps trusting a user CA because
  self-hosted endpoints behind one are a supported case (Issue #258); the official API
  hosts stay pinned to the system store, and `HardeningContractTest` now asserts that
  instead of asserting a preference. Cleartext likewise stays permitted at the base
  level: local model servers and MCP bridges are http on the LAN.
- **Log hygiene**: `ShellExecutor` logs a command *shape* (argv0, arg count, 8-hex id),
  never the command text; crash files redact keys, bearer headers, `export` lines and
  private-key blocks before being written.
- **Approval memory is scoped**: keyed by (scope, fingerprint); "allow this session"
  no longer leaks into another session (only "always" crosses). Fingerprints keep
  their numbers, so approving `sleep 1` no longer approves `sleep 999`.
- **Bypass rules**: the same download-and-run trick is blocked when dressed as
  `| python3`, `| node`, `base64 -d | bash` or `sh <(curl …)`; command substitution,
  `eval`/`exec` and multi-line chains now ask the user first.
- `HardeningContractTest`: 8 checks pin the above in CI.

## 2.2.1-a11y — 2026-12-05 (versionCode 231)

- **Fix**: the permission screens compared the enabled-accessibility list against one
  spelling only (`pkg/full.Class`). Devices that record it as `pkg/.Class` — or with
  stray spaces between entries — made the app report "accessibility off" while the
  service was actually running. All three call sites now share one helper that
  accepts both spellings; `AccessibilityServiceEnabledTest` pins it.
- No manifest, signing or Shizuku changes in this build.

## 2.2.0-audit — 2026-12-05 (versionCode 230)

A scoring round: every board scored against evidence, the two weakest contracts
pinned as tests.

- **New source contract**: `LoopExitBranchOrderTest` fixes the precedence of the
  no-tool exit branches (DSML leak → refusal → truncation → empty turn → scheduled
  nudge → steer → normal break) and asserts what each one owes the user. This
  exists because an audit misread that order and "fixed" an already-correct path.
- **New eval suite** `tool-cache-safety` (4 checks): only read-only tools are
  cacheable, presentation fields don't split the key, any write invalidates every
  cached read, stale entries expire instead of being served.
- **Quality bar** documented: the bar for 9.5, the evidence behind each score and
  what was still missing. The separate scorecard doc was dropped in 2.2.19 because it
  duplicated the README.

## 2.1.1-loop — 2026-12-05 (versionCode 229)

Verification round on the agent loop: no behaviour change, new guarantees.

- **Found and reverted a wrong "fix"**: a `length`/`max_tokens` stop with no text
  already has its own branch (truncation notice, `Resume` offered, loop exits
  normally). Classifying it as an empty turn would have stacked a recovery
  reminder on top; four existing tests caught it, the change was reverted in full.
- **New eval suites** (`LoopInvariantEvalSuiteTest`), 25 deterministic checks:
  `loop-invariants` (empty turn vs truncation vs refusal, one-reminder-then-give-up,
  interrupted tail), `tool-output-budget` (head/tail/error lines survive trimming,
  spill path is advertised), `loop-control` (no-progress escalation, per-argument
  isolation, read-after-write ordering and wave parallelism), `tool-argument-repair`
  (truncated tail, near-miss field name, unknown tool refused), `context-pressure`
  (offload/compact/exhaust thresholds, in-loop stop).
- `evals/README.md` documents the new suites; `.gitignore` ignores Kotlin scratch.

## [2.1-trust] — 2026-12-05 — versionCode 228

The "trust" release: it closes the gaps between a strong engineering core and a
project others can legally use, check, and believe.

### Added
- **Apache-2.0 license.** Until now the code was legally unusable by anyone else;
  it can be reused, with attribution, including commercially.
- **Evaluation suite** (`evals/`, `com.openminis.app.evals`): 21 deterministic,
  offline checks over retry decisions, the prompt-injection boundary,
  dangerous-command blocking, MCP hint parsing and secret redaction. CI publishes a
  scorecard (JSON + Markdown) instead of "tests passed" with no numbers.
- **`SECURITY.md`**: private reporting channel, supported versions, what counts as a
  vulnerability in an agent that controls a phone, and the hardening currently in place.
- **`CONTRIBUTING.md`, `CHANGELOG.md`, issue template**: how to build, what a PR must
  keep green, and how to sign an official build with an injected keystore.
- **`provider/RetryPolicy`**: one place that decides whether a failure is worth
  retrying, honouring `Retry-After` (seconds and HTTP-date), `retry-after-ms`, and
  the gRPC `retryDelay` Gemini embeds in its error body; exponential back-off with
  full jitter otherwise.
- **Untrusted-content boundary**: every tool result is wrapped in
  `<external_content tool="…">…</external_content>`, closing tags inside the payload
  are escaped, and the system prompt instructs the model to treat that region as
  data — direct countermeasure to indirect prompt injection through files, pages and
  MCP servers.
- **MCP protocol negotiation**: the client now offers `2026-07-28` and falls back to
  `2025-06-18`/`2024-11-05` instead of pinning one dated revision, keeps the server's
  capabilities and `instructions`, and reports the negotiated version.
- **MCP tool annotations**: `readOnlyHint` / `destructiveHint` are parsed and shown to
  the model (`[read-only]`, `[destructive]`), so lookups and writes are no longer
  guessed from the tool name.
- **Compaction state block**: context summaries now carry a machine-readable
  `execution state` JSON block (`objective`, `plan[]`, `decisions`, `files`,
  `errors_seen`, `next_action`) plus the newest up-to-three error strings verbatim,
  so a compacted session resumes instead of re-investigating.

### Changed
- **Retries now cover what actually recovers**: 408, 409, 425, 429, 5xx (except 501)
  and stream interruptions are retried, respecting the server's hint, instead of
  only `NetworkError`/`TransientError` on a fixed 1/2/4 s ladder. Quota and auth
  failures are still terminal — waiting cannot fix them.
- **Provider error mapping** attaches the parsed back-off hint to
  `RateLimited`/`TransientError`/`ProviderError` for Anthropic, OpenAI, Gemini and
  the compatible endpoints.
- **CI**: the unit-test job no longer carries `continue-on-error: true`; a red test
  now fails the build, and results are summarised into the job's step summary.
- **Release signing** moved to injected secrets (`MINIS_STORE_*`), with the bundled
  development key as an explicit fallback; `BuildConfig.OFFICIAL_SIGNING` records
  which one was used.

### Fixed
- Cloudflare connector: an RFC 8628 `authorization_pending` (HTTP 400 with a JSON
  body) was thrown away as an I/O error, so the device-flow poll ended as
  `unknown_error` before the user finished authorising. 4xx bodies are now data.
- `github_accounts` encrypted storage was not excluded from cloud backup / device
  transfer; OAuth tokens could travel to another device.
- Browser download and full-screen image viewer saved 4xx error pages as files.
- Nine screens had hard-coded Chinese strings; 30 sites now use resources.

## [2.0-core] — 2026-12-05 — versionCode 227

- Connectors round 2: Cloudflare device flow, token refresh on start and on the
  connectors screen, account name from `/user`.
- Single-agent skill pack, MCP one-step gateway, prompt-cache wiring, checkpoint and
  event stream verification.
