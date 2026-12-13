# 国际化全量重走验收（板块 22 / board22-2）

**首行限定**：本板块的「9.0+」只能是**全证据原始分**意义上的内部诊断，对外可声明分受 `CAP_NO_EVIDENCE=8.9` 封顶为 **8.90 < 9.0**，不得对外写「达到 9.0」。这是用户「无法举证不算达标」与板块 17–21 证据纪律的直接应用。

`i18n/contract/` 此前有 board22-1 的 4 个对象与 `I18nSurfaceContract`（31 项能力 = 23 PROVIDED / 2 PARTIAL / 6 ABSENT，53 条派生门禁）、`docs/i18n.md` 252 行、`scripts/verify_i18n_coverage.py` 的 CI 真解析门禁，但没有评分器、没有验收正文、没有六步简报，属「已做但从未闭环」。本轮纳入现状盘点，不改写其版本字符串、不虚构「旧 8.xx 分」。

**本板块边界**：20 拥有 NDJSON 落盘/聚合/轮转与 `DiagnosticsAuditBridge` 委托链；21 拥有 `ConfigAuditBridge`（第十七次零关联字段）；22 只产出判定与审计行，桥接委托 21（→20→…→6），不造平行桥。全程**不引入 receiver / uploader / exporter / 云端翻译 SDK / 新依赖 / Compose 文案大改 / 在线翻译服务**，不新增未翻译显示 key、不碰 gradle / Manifest / shipped 常量、`docs/config.md`（166 行）、`docs/observability.md`（294 行）、`docs/i18n.md`（252 行）与板块 21/23 接线。

## 1. 结论摘要

**两个口径并列、不擅自统一**：

| 口径 | 原始分 | 可声明分 | `CAP_NO_EVIDENCE` | 达标 |
|---|---:|---:|---|---|
| 盘点情景（调研第一步，只有契约与 shipped 对象） | 6.218 | **6.22** | 未触发 | 否 |
| **闭环情景（板块 8–21 同规则，11 维全有可复跑举证件）** | **9.472** | **8.90** | **已触发**（9.472 > 8.9） | **否** |

按用户「无法举证不算达标」，**对外可声明分以 8.90 为准，`claim_9_pass=false`、`strict_claim_9_pass=false`**；这是**第十个**连可声明上限不足 9.0 的板块（13–21 之后），登记 `EXCEPTIONS.md` MM 段。归一化对照视图 9.707（剔除 D6+D7 后 82 权重）标 `renormalised_not_claimed=true`，有设备基线推演 9.580 未实测、不采信。

- **双视图成因**：盘点 6.218 远低于 `SHORTBOARD_MIN=8.5`（差 2.282）、cap 未触发；闭环 9.472 触封顶，故原始分与可声明分必须分开写。与 19（盘点未触封顶/闭环触封顶）、20（盘点贴 8.5 短板线）、21（盘点远低于短板线且能力表达层未建）并列为**第四种叠加成因**：「盘点远低于短板线 + 闭环触封顶 + D6/D7 同时是能力未实现与设备受限」。评分器显式沿用板块 21 的「cap 触发后以可声明分裁决」。
- **硬顶分布**：D2（localeConfig 与 API 33 语言选择，12 权重，9.5 / 9.5）为 `HARD_PLATFORM` 永久 −0.5；D6（RTL 与双向文本，10 权重，2.0 / 8.4）、D7（伪本地化与长文本溢出 QA，8 权重，1.5 / 8.4）为 `HARD_NO_DEVICE`；其余八维为 `EVIDENCE_FILLABLE`。全维最低现状 1.5（D7）、全证据最低 8.4（D6/D7）。
- `platform_hard_ceiling=true`、`no_device_ceiling=true`，`MEASURED@DEVICE=0`；`PLURALS_DROPPED_BY_STRING_ONLY_GATE`、`RESOURCE_DRIFT_GATE_TAUTOLOGICAL`、`RTL_FORCED_LTR`、`PSEUDOLOCALE_NO_DEVICE_BASELINE`、`DOC_ARTIFACTS_MISSING` 进入 `cap_reasons`。

## 2. 十一维评分表（可复算）

权重合计 100，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**。第一步调研 CSV 保留为 `data_board22_score.csv`（权重和 98 的初稿快照），校准版见 `data_board22_score_calibrated.csv`（13 列固定表头，与板块 19/20/21 同构；DIM 行贡献值 = 权重 × 维分 / 100），仓库内精简版见 `docs/research/i18n-2026-12-full-recheck.md`。

| 维度 | 权重 | 现状（盘点） | 全证据上限（无设备） | 保守折算 | 有设备推演 | ceiling_type |
|---|---:|---:|---:|---:|---:|---|
| D1 资源树与限定符回退链盘点 | 10 | 9.2 | 10.0 | 6.0 | 10.0 | EVIDENCE_FILLABLE |
| D2 localeConfig 与 API33 语言选择 | 12 | 9.5 | 9.5 | 9.5 | 9.5 | **HARD_PLATFORM** |
| D3 资源全覆盖真解析与双基线 | 12 | 6.0 | 9.8 | 6.0 | 9.8 | EVIDENCE_FILLABLE |
| D4 硬编码字面量拆分与扫描 | 10 | 6.5 | 9.6 | 6.5 | 9.6 | EVIDENCE_FILLABLE |
| D5 复数/占位符/性别与格式化安全 | 10 | 7.5 | 9.6 | 7.5 | 9.6 | EVIDENCE_FILLABLE |
| D6 RTL 与双向文本 | 10 | 2.0 | 8.4 | 2.0 | 9.0 | **HARD_NO_DEVICE** |
| D7 伪本地化与长文本溢出 QA | 8 | 1.5 | 8.4 | 1.5 | 9.0 | **HARD_NO_DEVICE** |
| D8 动态切换/配置变更一致性 | 10 | 6.0 | 9.4 | 6.0 | 9.4 | EVIDENCE_FILLABLE |
| D9 未翻译 key 与缺失回退可举证 | 8 | 8.6 | 9.8 | 8.6 | 9.8 | EVIDENCE_FILLABLE |
| D10 契约真值与门禁防恒真 | 7 | 4.0 | 10.0 | 4.0 | 10.0 | EVIDENCE_FILLABLE |
| D11 i18n 文档真值与验收举证件 | 3 | 5.0 | 10.0 | 5.0 | 10.0 | EVIDENCE_FILLABLE |
| 合计 | 100 | **6.218** | **9.472** | **5.898** | **9.580** | — |

### 视图与 claim 判定

| 视图 | 数值 | 说明 |
|---|---:|---|
| 盘点原始分 | 6.218 | 调研第一步结论，cap 未触发，可声明 6.22 |
| **闭环主口径 `weighted_all_11`** | **9.472** | 11 维全有可复跑举证件，非可声明分 |
| **证据纪律封顶后可声明分** | **8.90** | **< 9.0，未达标**；`MEASURED@DEVICE=0` |
| 主体分（D1/D2/D5/D9，40 权重） | 9.710 | 近满分的资源与配置面 |
| 归一化对照视图 | 9.707 | /82 口径（剔除 D6+D7），`renormalised_not_claimed=true` |
| 能力达成率 | 0.774 | 24.0 / 31 |
| 仅声明加权 | 6.218 | 只有契约与 shipped 对象 |
| 保守折算 | 5.898 | 压力参照，不作对外分 |
| 有设备基线推演 | 9.580 | **未实测、不采信**；封顶后仍只能声明 8.90 |

`I18nContractScorecard.line()` 一行输出全部视图、四条 note 与 `cap_reasons`；即使 `deviceBaseline=true` 的推演视图 9.580，封顶 8.9 与其余 cap reasons 仍让严格视图保持 false。

## 3. 独立复核纠错（不沿用调研初稿）

调研第一步给出两处算术结论，第二步逐项复算后**不成立**，本轮如实纠正、不据此改 shipped 契约：

1. **「11 维权重合计 100」与 CSV 不符**：初稿 CSV 的 `weight` 列实测求和 **98**（D1 10、D2 12、D3 12、D4 10、D5 10、D6 10、D7 8、D8 10、D9 8、D10 5、D11 3），而表 8 写「合计 100」，加权仍固定除以 100，属板块 16「CSV 表头语义与数据列必须一致」教训的违反。本轮把缺的 2 权重补给真实短板 **D10（5→7，契约真值与门禁防恒真）**，使权重和 100，并全量重算所有分数（见第 2 节）。
2. **「归一化对照视图 9.463」为混合口径**：初稿用 98 权重的分子除以 82 的分母，且未计入 D10 的校准增量。正确口径为剔除 D6（10）+ D7（8）后 82 权重的 `(947.2 − 84 − 67.2)/82 = 9.707`，评分器与校准 CSV 一致，仍标 `renormalised_not_claimed=true`。

**契约复核成立、无板块 21 式缺行误判**：三种切分法（`GapFact(` 切段、跨行正则、枚举体按逗号切分）交叉校验得 `Gap` 枚举 31 项、`GAPS` 31 行**同名同序**、`counts()` = 23/2/6、`requiredGates()` 53 条唯一、四文件 `POLICY_VERSION` 全为 `board22-1`，`BY_GAP.getValue()` 全枚举可取；板块 22 段 7 行与相邻段边界完好。故本轮**不实施**任何「补 GAPS 行」动作，shipped 契约一字未改；`Board22FullRewalkWiringTest` 新增一条锁定该真值。

**审计常量漂移（并列记录、不改写 shipped 契约）**：`I18N_DOC_LINES=200` 对实测 252 行；`TEXT_LITERALS_WIDE/NATURAL=102/13` 对宽口径 132/21（规则不同）；`STRING_RESOURCE_FILES=128` 对 129；`PLURAL_RESOURCE_FILES=16` 对 9 个文件 / 16 次调用（统计单位混淆）；`SINGLE_BASELINE=2499`/`ALL_BASELINE=2979` 是 string-only 口径，全标签口径为 2512/2994，15 个 `<plurals>` 被 `iter("string")` 静默丢弃。共 7 项由 `I18nTruthSnapshot` 逐条绑定 `scope` 与 `collector`。

## 4. 与主流同类顶尖实现的逐项对照

| 对照对象 | 顶尖做法 | 本轮位置 |
|---|---|---|
| Android 资源限定符与最佳匹配 | 限定符优先级 + 默认集回退；AAPT2 级匹配 | 24 个 values 目录、23 分片、23 标签、22 目录映射、3 处特殊拼写、`values-night` 排除规则逐类实测；AAPT2 最佳匹配模拟**未做**（D1 扣 0.8） |
| `localeConfig` / API 33 `LocaleManager` | 系统为语言偏好真相源，应用内语言选择器 | Manifest 声明 + 23 标签 + API 33 真相源语义 + `configChanges` 不吞 locale 属实；API ≤ 32 官方回迁缺失、系统设置页显示项需真机（D2 9.5 硬顶） |
| 真 XML 解析覆盖门禁 | CI 解析每个资源文件、双基线、mutation 变红 | `verify_i18n_coverage.py` 真用 `ET.parse`，本轮新增 `all_tags_baseline`/`single_tags_baseline`/`plurals_base`/`shard_usage_dirs`/`dirs_without_tag` 五项双口径检查与 `errors_for()` 抽取；`--mutation SELFTEST` 四种文件级注入（新默认 string / 额外 plurals / 删语言目录 / 删 locale 标签）**全部 RED**，真树 `--strict` 仍 `PASS (strict, 0 error(s))`。修掉「资源真增 `<plurals>` 也不变红」的恒真点 |
| 格式串与 CLDR 复数 | 位置参数跨语言一致、强制 `other` 类别 | `FormatStringGuard` 提取 `%1$s`/`%2$d` 位置多重集、顺序参数 `ORDERED_FORMAT_RISK`、裸 `%` 报 `LONE_PERCENT`、6 类 CLDR 类别表与 `other` 强制；10 例语料 + 3 例 mutation 全杀；**不扫描真实资源树**（`resource_tree_scanned=false`） |
| RTL / 双向文本 | `start/end`、镜像、Unicode 隔离符、伪本地化 | `BidiTextPolicy` 给路径/URL/model id/数字/尾随标点的隔离策略（不回显文本）；`LocaleSwitchConsistencyModel` 把 `RTL_FORCED_LTR` 作为 DEGRADED 已知违规而非异常。`forceLtr()` 未放开，像素级镜像与 `en-XA`/`ar-XB` 截图基线仍 `NEEDS_DEVICE` |
| 动态语言切换一致性 | 三态快照、Activity 重建、后台 context 同源 | `LocaleSwitchConsistencyModel` 6 转移 / 4 不变量、boot 不覆盖 system、后台取 SYSTEM/ACTIVITY context 判红，7 例回放含 2 例故意 VIOLATION；**未改 `AppLocale`/`LocaleWrap`** |
| 审计预算与文档真值 | 有界 NDJSON、双基线、可失败门禁 | `I18nDocsTruth` 3 必需产物 / 252 行双基线 / `shipped_contract_rewritten=false`；`I18nCoverageGate` 四 mutation 判定；`I18nTruthSnapshot` 13 项 `scope` 绑定，`collector` 为空即红 |
| 零关联字段（板块 5–21 连续十七次） | 唯一桥接委托链，不造平行桥 | `I18nAuditBridge` **委托 `ConfigAuditBridge`**（→20→…→6），`bridge_depth=18`、`parallel_bridge_created=false`；10 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红 |
| 反面案例 | 门禁恒真、硬编码漏检、占位符错位、复数缺 other、归一化抬分、全仓文本扫描误伤、CSV 草稿值 | 逐条对账见调研报告第七章；归一化视图标 `renormalised_not_claimed=true`；全部 main kt 禁用标识符 0 命中；校准 CSV 设备情景仅一个定稿值 |

C 级竞品转述与厂商自报数字**不进评分基线**。

## 5. 调研清单逐条结论

| 项 | 本轮落地 | 未做 / 不虚报 |
|---|---|---|
| 契约与现状复核 | 31/31 同名同序、23/2/6、53 条门禁、`board22-1` 四处一致；四对象与七行接线属实；`i18n/contract/` 17 个对象（board22-1 新增 4 个，其余属板块 15 语言行为） | 7 项审计常量漂移按惯例并列记录、不改写 shipped 契约；无板块 21 式缺行误判 |
| P0 评分器与真值 | `I18nContractScorecard` 11 维可机算（校准后权重 100），复现 6.218 / 9.472 / 8.90 / 5.898 / 9.580 / 9.707，双 claim 均 false；`I18nTruthSnapshot` 13 项双基线 | 不归一化；cap 触发后以可声明分裁决，不拿 9.472 冒充达标 |
| P0 真解析门禁 | 脚本双口径 + `errors_for` + `--mutation SELFTEST` 4/4 RED，真树 strict PASS；`I18nResourceTruth` 消费解析快照、4 类 mutation 变红 | JVM 不解析 Android XML；`strings_usage.xml` 仅 2/22 语言目录存在作为报告字段、不判红；未改 `docs/i18n.md`（252 行） |
| P0 第十八次零关联字段 | `I18nAuditBridge` 委托 21，`bridge_depth=18`、`parallel_bridge_created=false`；10 条新证据行 0 关联字段，幂等 attach、1,000 行双向唯一反查、mutation 变红 | 既有 i18n 证据行尚未收口到唯一桥接入口；`wide 31 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘；**未修改板块 21 的桥** |
| P1 格式串 / bidi / 切换 | 位置参数多重集 + CLDR 6 类 + 3 mutation 全杀；5 类文本 × 2 基向的隔离策略、`text_echoed=false`；6 转移 / 4 不变量三态模型 | 全部 `model_only`；未扫真实资源树占位符一致性、未改 `LocaleWrap`/`AppLocale`/Compose 文案、未放开 RTL |
| P2 伪本地化与文档真值 | 1.3 倍确定性膨胀、10 例语料溢出候选、不回显原文；文档真值 3 产物 + 双基线 | `screenshot_baseline=false`、`needs_device=true`；`shipped()` 保持调研第一步快照，`readyModel()` 只表达可达成态，故 `cap_reasons` 仍含 `DOC_ARTIFACTS_MISSING` |
| 三态探针 | 25 项事实、4 项 `null + NO_DEVICE`、1 万 tick 零副作用 + enabled 对照，7 项漂移显式计数 | 无真机 RTL 截图、伪本地化 variant、Activity 重建回放、设备指纹，`MEASURED@DEVICE=0` |
| 调研建议未采纳项 | 如实登记 | `docs/i18n.md` 追加章节（P2-2 文档修订）、`ReplySurfaceCopyBoundary`、RTL 放开（P3-1）、AndroidX 回迁（P3-2）、AGP `generateLocaleConfig`（P3-3）、伪本地化截图（P3-4）、13→21 自然语字面量迁移（P3-5）、后台/通知/分享切换回放（P3-6）**均未实现**，不写通过 |

**共同边界**：决策层为纯 JVM 举证，**不新增任何上传或云端翻译能力**；所有 NDJSON 均 `security_boundary:false`，不落译文、key、路径、hash 或用户输入；**未删除任何文件**。

## 6. 质量确认

| 项 | 结果 |
|---|---|
| `audit-sources.py --strict` | `strict rules failing: none` |
| `check-cli-assets.py` | `ok (23 python module(s), 39 wrapper(s))` |
| `verify_i18n_coverage.py` | `RESULT PASS (report only, 0 drift(s))`；`--strict` = `PASS (strict, 0 error(s))` |
| `verify_i18n_coverage.py --mutation SELFTEST` | `NEW_DEFAULT_STRING / EXTRA_PLURALS / MISSING_LANG_DIR / MISSING_LOCALE_TAG` 四者 `RED`，`mutation_red=4/4`，`RESULT PASS (selftest, 4 mutation(s))` |
| `verify_security_toolchain.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_share_clipdata.py` | `RESULT PASS (report only, 0 drift(s))` |
| 括号词法扫描 | 16 个板块 22 新增 / 既有 Kotlin 文件未闭合括号 0；**全部 main kt 禁用标识符 0 命中** |
| 本地等价复算 | 校准 CSV 13 列固定表头、11 维贡献逐行复算一致（9.472/6.218/5.898/9.580），权重和 100；归一化 9.707、主体 9.710、达成率 24/31；1,000 行反查、10 例格式语料、10 例 bidi、7 例切换回放、10 例膨胀、1 万 tick 零副作用见 `DELIVERY.md` 板块 22 简报第 7 节 |
| 代码提交 `build` | `49065575253` 全绿（最终代码提交 `ac8dcf32c749`；修正轮 `779633ad8abe`→`d8c6bd4308aa`→`ac8dcf32c749`） |
| 文档提交 `build` | `49066922564` 全绿（文档提交 `b4d5f833aa68`） |

本地无 Android 工具链与 kotlinc，未在本地执行 Gradle；编译、全量单测（含 51 例新增）、guest 契约套件、源码门禁、16 KB ELF 校验与 API 33 模拟器冒烟由 Actions 覆盖，不以本地静态检查冒充构建通过。

## 7. 与相邻板块的边界

板块 20：21 的每条 NDJSON 经 `DiagnosticsAuditBridge` 补零关联字段后进入 20 的落盘/轮转，22 不写文件、不建 Room 表、不算 SLO 分母。板块 21：`I18nAuditBridge` 委托 `ConfigAuditBridge`；`ConfigReadableStrings` 232 key ↔ `strings_config_readable.xml` 的对齐断言**未实现**（P2-3 未采纳）；`docs/config.md` 166 行不动。板块 15：语言行为归 15，资源覆盖归 22，`BidiLanguageGuard`/`BidiDirectionPolicy` 由 22 复用不复制，`forceLtr` 放开需 15 会签。板块 14：本轮只报硬方向位点，不改 `StreamingMarkdownText.kt` 等渲染组件。板块 17：通知文案资源存在性由 22 管，通知构建与 channel 归 17。板块 23：分享/导出文案资源归 22，分享行为归 23，导出结构键名不国际化。板块 24：P3-2/P3-3 的新依赖与 AGP 配置决策只提需求。收尾 A：只交事实清单与缺文档清单，措辞由 A 统一。收尾 C：语言拆分 / `resConfigs` 取舍由 C 决定。主循环板块 21 十一行 → 板块 22 shipped 七行 → 十一行新证据 → 板块 23 注释，接线测试锚点已按真实位置锁定。

## 8. 未做、不虚报

真机 RTL 像素镜像 / bidi 渲染、`en-XA`/`ar-XB` 截图基线、伪本地化 build variant、API 33 切换后 Activity/通知/后台 locale 回放、AAPT2 最佳匹配实测、全部 2,979 个 key 的跨语言占位符一致性、15 个 `<plurals>` 的 CLDR 类别逐条展开、`strings_usage.xml` 20 个语言目录补齐、13→21 自然语字面量迁移、AndroidX 官方回迁、AGP 生成 localeConfig、既有 i18n 证据行收口、`docs/i18n.md` 追加章节——逐条见 `EXCEPTIONS.md` MM 段，均未宣称完成。
