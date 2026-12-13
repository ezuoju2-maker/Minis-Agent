# 国际化全量重走调研（板块 22，2026-12-13）

板块 22 六步闭环第一步「深度调研」的仓库内精简版。完整十章报告与 A/B/C 分级引用清单见交付物 `国际化全量重走深度调研.md`，初稿评分见 `data_board22_score.csv`，**校准版**见 `data_board22_score_calibrated.csv`。结论只用于本板块，不沿用板块 1–21 的评分数值。

## 一、范围与结构判断

范围：Android 资源限定符与回退链、`localeConfig` 与 API 33 应用内语言选择器、字符串字面量拆分与硬编码扫描、XML 资源真解析验证、伪本地化、复数/性别/选择、日期数字与 RTL/双向文本、Compose 与 XML 双轨文案、动态语言切换与进程/配置变更、未翻译 key 与缺失回退、分享/备份/配置导出的文案边界。结构判断为「**不做大拆，补齐验证层与运行期一致性的表达层**」：`board22-1` 31 项契约、四对象、`docs/i18n.md` 与 `verify_i18n_coverage.py` 已构成资源与配置层主体，真实缺口集中在 D3（真解析双口径）、D6/D7（RTL/伪本地化）、D8（切换一致性）、D10（门禁恒真），均不属「上传/云端能力缺失」，本板块不新增任何 receiver/uploader。

**所有权**：资源真源、localeConfig、覆盖校验、运行时语言切换的**判定与举证**归 22；NDJSON 落盘/聚合/轮转与 trace/span 关联归 20（`DiagnosticsAuditBridge` 委托链）；SLO 分母归 20 的 `SloDenominatorModel`；配置 key 与 `ConfigAuditBridge` 归 21；语言行为（哪个 tag 被解析、回复语言）归 15；Compose 文案渲染归 14；通知文案语言归 17；分享与导出归 23；补漏归 24；去 AI 味与措辞归收尾 A；Release 语言拆分由收尾 C 决定。19 清残留须以 `board18-1` 与 `RULE_FILES=2` 为白名单，本板块不碰。

## 二、盘点逐文件命中清单

关键词大小写不敏感，覆盖 `i18n/contract/` 17 个对象、`res/values*/strings*.xml`（23 基准分片、22 语言目录）、`res/xml/locales_config.xml`、`AndroidManifest.xml`、`app/build.gradle.kts`、`scripts/verify_i18n_coverage.py`、`docs/i18n.md`（252 行）、`docs/config.md`（166 行）、`docs/observability.md`（294 行）、`evals/`、`CHANGELOG.md`；排除 build/.gradle/.git，白名单为既有契约与历史叙述。

**结论：`确属残留无引用 0 条，删除登记 0 条`**；禁用标识符全 main kt 零命中。`evals/` 无 i18n-acceptance、CHANGELOG 无 board22 全量重走条目（均属「需补」而非「需删」）。7 项审计常量漂移（`I18N_DOC_LINES=200` 对 252、字面量 102/13 对 132/21、`STRING_RESOURCE_FILES=128` 对 129、`PLURAL_RESOURCE_FILES=16` 对 9 文件 / 16 次调用、string-only 与 all-tags 口径未声明等）按板块 17–21 惯例**并列记录、不改写 shipped 契约**。可复算方法与逐类命中数见完整报告第三章。

## 三、契约复核与独立纠错

**契约自洽、无板块 21 式缺行误判**：三种切分法（`GapFact(` 切段、跨行正则、枚举体按逗号切分）交叉校验得 `Gap` 枚举 31 项、`GAPS` 31 行**同名同序**、`counts()` = 23/2/6、`requiredGates()` 53 条唯一、四文件 `POLICY_VERSION` 全为 `board22-1`，`BY_GAP.getValue()` 全枚举可取；板块 22 段 7 行与相邻段边界完好。故「补 GAPS 行」不实施，未改写 shipped 契约。

**调研初稿两处算术结论经独立复核不成立**：① 初稿 CSV 的 11 个 `weight` 实测求和 **98** 而表 8 写「合计 100」，加权仍固定除以 100，违反板块 16 的 CSV 语义一致性教训；本轮把缺的 2 权重补给真实短板 **D10（5→7）**，全量重算。② 初稿「归一化对照视图 9.463」用 98 权重分子除 82 分母，属混合口径；校准后为 `(947.2 − 84 − 67.2)/82 = 9.707`，评分器与校准 CSV 一致，仍标 `renormalised_not_claimed=true`。这是板块 15/16/21 计数与算术教训的直接应用。

**用户未给括号重点，全范围深调研读出的真实短板**：其一，`verify_i18n_coverage.py` 真用 `ET.parse` 但 `iter("string")` 丢弃 15 个 `<plurals>`，基线由被检资源自算后与脚本内写死值比对，资源真增 `<plurals>` 也不会变红——门禁在「资源漂移」维度恒真；且只反向查「标签无目录」，不查「目录无标签」，`strings_usage.xml` 仅 2/22 语言目录存在完全不报告。其二，`LocaleWrap.forceLtr()` 在 API 33+ 与旧版一律钉 LTR，`supportsRtl=true` 但 `values-fa`（2,710 条译文）永不右向；`en-XA`/`ar-XB`、AndroidX `setApplicationLocales`、`generateLocaleConfig` 生产零命中。其三，API 33 `LocaleManager` 真相源语义与「`configChanges` 不吞 locale」正确，但无三态一致性模型、无后台 context 来源断言、无进程重启回放。其四，无跨语言占位符一致性校验、无 CLDR 类别完整性、`formatted="false"` 与裸 `%` 无门禁。

## 四、官方与行业对标

- **存储与回退**（A）：资源限定符最佳匹配、默认集完整、`allowBackup=false` + `dataExtractionRules`。本仓 22 语言回退覆盖率全表可见、最低 68.3%（fil/in/ms/pl/ro/tr）、zh 与 zh-rTW 99.9%，孤儿 0；AAPT2 级最佳匹配模拟未做。
- **语言选择**（A）：API 33 `LocaleManager.applicationLocales`、`android:localeConfig`、`AppCompatDelegate.setApplicationLocales` 回迁、`configChanges` 不拦 locale。本仓前者正确、后者（API ≤ 32）缺失且需新依赖，归板块 24 / 收尾决策；系统设置页显示项需真机。
- **格式化与复数**（A/C）：位置参数 `%1$s`、CLDR 六类别、强制 `other`、顺序参数与裸 `%` 风险。本仓 15 个 `<plurals>`、16 处 `pluralStringResource(`，但无跨语言 parity 门禁。
- **RTL 与伪本地化**（A/C）：`start/end`、Unicode 隔离符、`en-XA`/`ar-XB` 膨胀与截图基线。本仓 `forceLtr` 钉死 LTR、伪本地化未做，均需设备像素与截图验证。
- **门禁工程**（B/板块 4）：真 XML 解析器（非正则）、mutation 变红、双基线、口径声明、防恒真。本轮把结构守卫升级为内容守卫；C 级厂商自述数字不进评分基线。

## 五、评分与双口径（校准后）

沿用板块 8–21 约定：11 维权重 100，加权分 = `Σ(权重 × 维分)/100`，**不归一化**；辅口径 `CAP_NO_EVIDENCE=8.9`；常量复用板块 5 `RuntimeScorecard`。权重按本板块重心重排（D2/D3 各 12，D1/D4/D5/D6/D8/D10 各 10/7，D7/D9 各 8，D11 3；**D10 由初稿 5 校准为 7**）。

| 维度 | 权重 | 现状 | 全证据上限（无设备） | ceiling_type |
|---|---:|---:|---:|---|
| D1 资源树与限定符回退链盘点 | 10 | 9.2 | 10.0 | EVIDENCE_FILLABLE |
| D2 localeConfig 与 API33 语言选择 | 12 | 9.5 | 9.5 | **HARD_PLATFORM** |
| D3 资源全覆盖真解析与双基线 | 12 | 6.0 | 9.8 | EVIDENCE_FILLABLE |
| D4 硬编码字面量拆分与扫描 | 10 | 6.5 | 9.6 | EVIDENCE_FILLABLE |
| D5 复数/占位符/性别与格式化安全 | 10 | 7.5 | 9.6 | EVIDENCE_FILLABLE |
| D6 RTL 与双向文本 | 10 | 2.0 | 8.4 | **HARD_NO_DEVICE** |
| D7 伪本地化与长文本溢出 QA | 8 | 1.5 | 8.4 | **HARD_NO_DEVICE** |
| D8 动态切换/配置变更一致性 | 10 | 6.0 | 9.4 | EVIDENCE_FILLABLE |
| D9 未翻译 key 与缺失回退可举证 | 8 | 8.6 | 9.8 | EVIDENCE_FILLABLE |
| D10 契约真值与门禁防恒真 | 7 | 4.0 | 10.0 | EVIDENCE_FILLABLE |
| D11 i18n 文档真值与验收举证件 | 3 | 5.0 | 10.0 | EVIDENCE_FILLABLE |

盘点原始 **6.218**（cap 未触发、可声明 6.22，**远低于 `SHORTBOARD_MIN=8.5` 共 2.282**）；闭环全证据原始 **9.472**（cap 已触发、**对外可声明 8.90 < 9.0**）；保守折算 5.898、有设备基线推演 9.580（未实测不采信）、归一化对照 9.707（剔除 D6+D7 后 82 权重）标 `renormalised_not_claimed=true`。能力达成率 0.774（24/31）。主体 D1/D2/D5/D9 共 40 权重全证据 9.710。

**双口径并列、不擅自统一**：调研第一步的 6.218 是盘点情景；闭环后按板块 8–21 同规则补齐 11 维可复跑举证件，原始分升到 9.472，但 `MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE` 触发，对外可声明分固定 8.90。故 `claim_9_pass=false`、`strict_claim_9_pass=false`，**第十个可声明上限不足 9.0 的板块**，`platform_hard_ceiling=true`（D2 9.5 永久不可达 10）、`no_device_ceiling=true`（D6/D7）。**第四种叠加成因**：19 是「盘点未触封顶/闭环触封顶」，20 是「盘点贴 8.5 短板线」，21 是「盘点远低于短板线且能力表达层未建」，22 是「盘点远低于短板线 + 闭环触封顶 + D6/D7 同时是能力未实现与设备受限」；比 19 更重，不通过归一化剔除 D6/D7 掩盖低分。

初稿 CSV 保留为第一步快照；校准 CSV 为 13 列固定表头（与板 19/20/21 同构），`D*` 行贡献可用 `权重 × 维分 / 100` 复算，设备情景仅一个定稿值 9.580，无草稿数字。

## 六、落地与举证状态

P0（校准评分器、13 项常量双基线、资源树双口径、CI 恒真门禁修复 + 四种 mutation 自测、第十八次零关联字段桥接）、P1（格式串/CLDR 复数、bidi 策略、语言切换三态）、P2（伪本地化膨胀、文档真值）、三态探针的逐条实现与未做项见 `evals/i18n-acceptance.md` 第 5 节。**调研建议未采纳项**（`docs/i18n.md` 追加章节、`ReplySurfaceCopyBoundary`、RTL 放开、AndroidX 回迁、AGP 生成 localeConfig、伪本地化截图、自然语字面量迁移、后台/通知/分享切换回放）全部如实登记，不写通过。

引用分三级：A 为官方规范与标准原文，B 为仓库内一手源码、XML、Manifest、gradle、脚本与测试（唯一评分依据），C 为行业实践与反面案例转述（只解释动机）。厂商自报百分比与博客 benchmark 未进评分基线。

**举证状态四分**：源码级确认可逐行复核（含 31/31 契约、七行接线、17 个对象归属）；测试覆盖指 51 例新增与既有 i18n 测试的纯 JVM 状态机语义（第一步未在本地实跑 Gradle）；需设备验证包括真机 RTL 像素镜像、`en-XA`/`ar-XB` 截图基线、API 33 切换后 Activity/通知/后台 locale 回放、AAPT2 最佳匹配；未做/不虚报包括 `MEASURED@DEVICE=0`、无设备指纹、所有新对象均未安装进发布流程、未引入任何新依赖或上传端。

## 七、相邻板块接线关系

板块 21 的十一行新证据在前，本板块 shipped 七行 + 十一行新证据紧跟其后、板块 23 注释之前，顺序即审计顺序；`I18nAuditBridge` 委托 `ConfigAuditBridge`（→20→19→…→6），不造平行桥。22 只产出判定与审计行，落盘聚合归 20、`board19_event_emitted` 是 20 的供数计数、配置回滚业务表与 `ConfigReadableStrings` 232 key 归 21、语言行为与 `BidiLanguageGuard` 归 15、`Text` live region 归 14、通知 channel 归 17、分享行为归 23、补漏归 24、措辞归收尾 A、语言拆分归收尾 C。本板块不越界实现，不改 `app/build.gradle.kts`、Manifest、`board22-1` 契约与任何 shipped 常量，未追加 `docs/i18n.md`（252 行）、`docs/config.md`（166 行）与 `docs/observability.md`（294 行）任何文字。
