# 语言全量重走验收（板块 15 / board15-2）

本文件是用户 24 板块序列中板块 15 的首次全量重走验收正文。既有 `i18n/contract/LanguageSurfaceContract.kt`（`board15-1`，24 项能力 = 16 PROVIDED / 2 PARTIAL / 6 ABSENT，46 门禁）、8 个 shipped guard / 契约对象与 172 个语言相关 `@Test` 属「已做但从未按六步闭环」，本轮纳入现状盘点，不改写其版本字符串。

## 1. 结论摘要

**主口径（含全部 11 维严格加权、不归一化，与板块 8–14 同规则）= 8.36，`claim_9_pass=false`**；**辅口径 `capped_score=8.36`、`strict_claim_9_pass=false`**（8.9 证据封顶未触发，8.36 本身更低）。**全证据（无设备）上限即 8.36 < 9.0**，这是前 15 个板块中**第三个**连上限都不足 9.0 的板块（板块 13 为 8.85、板块 14 为 8.775）。按用户「无法举证不算达标」的硬要求，本板块**不宣称 9.0+ 达标**，登记 `EXCEPTIONS.md` FF 段。

- **D7 / D8 共 20 权重在无设备条件下只能取 4.0**：`fa` 等 RTL 标签被 `LocaleWrap.forceLtr()` 全局压成 LTR，无 `LocalLayoutDirection` / `BidiFormatter` / 伪语言截图基线；像素级事实无法由 JVM 举证。
- **本板块硬顶是「举证形态」而非「缺实现」**：`BidiLanguageGuard` 的策略、`ReplyLanguageGuard.verify()` 的语义已可测；若有真机 + 截图基线，推演上界 9.36（**未实测、不采信**）。P0–P2 全做只到约 8.12。
- 工程维最低 7.5（D9），全维最低 4.0；`platform_hard_ceiling=true`、`no_device_ceiling=true`。
- 归一化对照视图（剔 D7/D8，/80）= **9.45**，`renormalised_not_claimed=true`，不作达标依据。
- 与本板块辅口径（契约达成率 17.0/24 = 0.7083）相差约 12.8 个百分点：辅口径按行等权稀释了 D7/D8 两个硬项，主口径仍为准（与板块 13 同构）。

## 2. 十一维评分表（可复算）

权重合计 100，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**。机器可读版本见调研交付 `data_board15_score.csv`，仓库内精简版见 `docs/research/language-2026-12-full-recheck.md`。

| 维度 | 权重 | 现状（仅声明） | 全证据上限（无设备） | 保守折算 | ceiling_type |
|---|---:|---:|---:|---:|---|
| D1 locale 解析与持久化键 | 12 | 10.0 | 10.0 | 4.0 | HARD_FULL |
| D2 API33+ per-app language | 12 | 10.0 | 10.0 | 4.0 | HARD_FULL（设备行为另验） |
| D3 API<33 回退与配置保真 | 8 | 10.0 | 10.0 | 3.0 | HARD_FULL（OEM 另验） |
| D4 BCP47 / 脚本 / TTS-ASR 路由 | 12 | 9.5 | 9.5 | 3.0 | SOFT |
| D5 回复语言指令注入 prompt | 14 | 9.5 | 9.5 | 3.0 | SOFT |
| D6 输出侧语言校验与重试 | 10 | 0.0 | 8.5 | 2.0 | SOFT |
| D7 RTL 布局与 bidi 隔离 | 12 | 0.0 | 4.0 | 2.0 | **HARD_CEILING_NO_DEVICE** |
| D8 伪语言与多语言 QA 门禁 | 8 | 0.0 | 4.0 | 2.0 | MIXED |
| D9 soul.lang 与 23 标签覆盖 | 5 | 2.5 | 7.5 | 1.5 | SOFT |
| D10 语言相关测试与语料 | 4 | 9.0 | 9.5 | 3.0 | SOFT |
| D11 契约 / 审计桥与文档 | 3 | 9.5 | 9.5 | 4.0 | HARD_FULL（源码级） |
| 合计 | 100 | **6.44** | **8.36** | **2.895** | — |

本轮为全部 11 维补齐可复跑 JVM 举证件后，主口径即取全证据上限 8.36；仅声明 6.44 与保守折算 2.895 作为对照情景留在评分器与 CSV 中。

### 视图与 claim 判定

| 视图 | 数值 | 说明 |
|---|---:|---|
| 主口径 `weighted_all_11` | **8.36** | 11 维全有可复跑举证件 |
| 有设备基线推演 | 9.36 | D7/D8 升至 9.0 的**上界推演，未实测、不采信** |
| 归一化对照视图 | 9.45 | /80 口径，`renormalised_not_claimed=true` |
| 能力达成率 | 0.7083 | 17.0 / 24 |
| `capped_score` | 8.36 | CAP_NO_EVIDENCE=8.9 未触发 |

`claim_9_pass` 沿用板块 12–14 规则：加权 ≥ 9.0 且工程维最低 ≥ 8.5 且工程维证据齐。本板块三项均不满足（8.36、7.5），两个 claim 均为 false；即使 `deviceBaseline=true` 的推演视图 9.36，`strict_claim_9_pass` 仍为 false（D9=7.5 短板 + 证据纪律封顶 8.9 + `EVIDENCE_FORM_CEILING_D7_D8` 永存）。`LanguageScorecard.line()` 一行输出全部视图、四条 note 与 `cap_reasons`。

## 3. 与主流同类顶尖实现的逐项对照

| 对照对象 | 顶尖做法 | 本轮位置 |
|---|---|---|
| BCP 47 / `java.util.Locale` / `LocaleList` / CLDR | 规范化语言标签作持久化键，脚本子标签显式区分 | `AppLocale` 23 标签 + `app_language_explicit` 布尔，`SpeechRecognitionManager` 存 `toLanguageTag()`；未踩「`Locale.getDefault().toString()` 当键」 |
| Android 13 per-app language | `LocaleManager` 应用内语言、`locales_config.xml`、进程重启保持 | API 33 走框架路径；API<33 由 `LocaleWrap` 自研回退并保留 density/fontScale；设备切换与 OEM 行为需真机 |
| UAX #9 / UTS #35（A 级原文） | RTL 布局方向、bidi isolate（FSI/PDI/LRI）、方向图标镜像、伪语言 `ar-XB` | `BidiLanguageGuard` 列出五类冲突；本轮 `BidiDirectionPolicy` 给出按标签决策与 `degraded_forced_ltr` 非静默标记；**未安装** `LocalLayoutDirection` / `BidiFormatter` / 图标镜像 / 伪语言 |
| 官方 TTS / ASR locale | `setLanguage` 返回码检查、候选降级、BCP-47 标签传递 | 9 脚本正则 + 候选降级 + 失败日志；ASR 17 标签；引擎实际出声与 `zh-Hant→zh-TW` 需真机 |
| LLM 回复语言控制 | system prompt 明确语言指令、以最新用户消息为准、输出侧校验与有限重试 | `SoulStore.identitySection()` 真读 `SoulMetadata.lang` 并注入 `ReplyLanguageGuard.directive()`；本轮 `ReplyLanguageVerifier` 给出 `LanguageIdProvider` 缝与重试一次状态机；**未安装进答案产出路径**，模型服从度不可本端保证 |
| 反面案例 | 硬编码字面量、`Locale.getDefault()` 作键、语言结论进安全边界、RTL 混排、TTS 静默失败、指令被用户输入覆盖 | 逐条判定见调研报告第五章；语言判定进安全边界由 `ReplyLanguagePolicyGuard` 静态门禁显式拒绝；`forceLtr` 掩盖了 bidi 隔离缺失，放开前必须先 isolate |

对照结论：**已具备**的是 locale 解析、per-app language、TTS/ASR 路由与 prompt 指令注入底座；**真实缺口**是输出侧闭环、RTL/bidi 接线与伪语言 QA 基线；**不可在本端修复**是像素与引擎级举证、模型服从度。C 级竞品转述与厂商自报百分比**不进评分基线**。

## 4. 调研清单逐条结论

| 项 | 本轮落地 | 未做 / 不虚报 |
|---|---|---|
| P0-1 输出侧校验管线 | `ReplyLanguageVerifier`：驱动 shipped `verify()`/`settle()`，`LanguageIdProvider` 缝 + 首/中/尾三段采样 + 多数投票降置信度；20 例离线回放注入 5 次 DRIFT → 恰好 5 次重试、无循环 | `installed_in_production=false`；无语言 ID 引擎，`zh-Hant`→`zh-CN` 按 primary subtag 视为 MATCH 是显式取舍 |
| P0-2 安全边界守护 | `ReplyLanguagePolicyGuard`：文件级边界符号判定，投毒 fixture 必被检出；1,000 文件语料 0 例生产违规、1 例注入命中 | 静态源码审计，无运行时 hook |
| P0-3 按标签方向决策 | `BidiDirectionPolicy`：23 标签全量过一遍，RTL 标签恰 1（`fa`）、5 类冲突齐全；`forceLtrApplied=false` + 全能力时仅剩 NO_PSEUDOLOCALE | 不改 `LocaleWrap.forceLtr()`（density/fontScale 修复承重）；`rtl_installed_in_production=false` |
| P1-1 23 标签目录 | `ReplyLanguageCatalog`：23 个自称与指令渲染、24 条目、旧 `auto/zh/en` 前向兼容；catalogue gap 0、shipped gap 20 | `installed_in_config=false`，`ConfigBuiltins` 未改；与板块 21 的配置迁移约定未落地 |
| P1-2 分段采样 | `ScriptProfileSampler`：首/中/尾三段同窗口容量，12 条混排 fixture，「中文首窗 + 阿语尾」盲点被检出 | `installed_in_detector=false`，shipped detector 仍取前 200 字 |
| P1-3 / P1-4 / P1-5 | 未实现：`BidiSpanIsolator`、`TtsLocaleFallbackNotice`、`AsrLocaleReconciler` | 逐条登记 `EXCEPTIONS.md` FF 段，不写完成 |
| P2-1 / P2-2 / P2-3 | 未实现：`PseudolocaleGate`、`ScriptTable`、60 条 `LanguageDriftCorpus` | 同上；伪语言变体与截图基线归板块 22 与设备侧 |
| P3-1 契约校准 | `LanguageContractCalibration` 并列记录 4 项（0-hits 范围过宽、主循环 bidi 注释超前、标题指令行号 11345 实为 12847、历史板块计数叙述）；`contractSelfConsistent()` 可机算 | **不改** `board15-1` 版本字符串与 24 行契约（`LanguageSurfaceWiringTest` 钉住文案） |
| 第十一次「零关联字段」 | `LanguageAuditBridge` **委托**板块 14→13→12→11→10→6，不造第十一个桥；8 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红 | 既有语言证据行尚未收口到唯一桥接入口 |
| 三态探针与评分 | `LanguageCapabilityProbe` 24 项、1 万 tick 零网络/零子进程/零 token 读取/零语言 ID 调用；`LanguageScorecard` 11 维可机算 | 无真机指纹、无 MEASURED 字段、无截图基线 |

## 5. 质量确认

| 项 | 结果 |
|---|---|
| `audit-sources.py --strict` | `strict rules failing: none` |
| `check-cli-assets.py` | `ok (23 python module(s), 39 wrapper(s))` |
| `verify_i18n_coverage.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_security_toolchain.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_share_clipdata.py` | `RESULT PASS (report only, 0 drift(s))` |
| 括号词法扫描 | 26 个板块 15 新增 / 既有 Kotlin 文件未闭合括号 0 |
| 本地等价复算 | 4 个语料与 5 个评分视图逐项复算通过（见 `DELIVERY.md` 板块 15 简报第 7 节） |
| 代码提交 `3f2d8f5e1264` 的 `build` | `48976243118` failure：`tagSetDifference()` 返回类型不匹配编译红，assemble / unit-tests / evals 失败 |
| 修正轮 1 `d52c18ecb4b6` 的 `build` | `48976661722` **success**：assemble / 全量 unit-tests（含 63 例新增）/ evals / audit / device-smoke 全绿，guest / protocol / gitleaks 全绿 |
| 文档提交 `cea9c5b53c7f` 的 `build` | `48977682528` **success**（纯文档提交，六个作业全绿） |

本地无 Android 工具链与 kotlinc，未在本地执行 Gradle；编译、全量单测（含 63 例新增）、guest 契约套件、源码门禁、16 KB ELF 校验与 API 33 模拟器冒烟由 Actions 覆盖，不以本地静态检查冒充构建通过。

## 6. 与相邻板块的边界

板块 22（国际化）负责 `res/values-*/strings.xml`、硬编码字面量迁移、AppCompat 回退与图标资源镜像；板块 14 负责 render path 与 padding start/end；板块 2 负责 prompt token 预算与裁剪；板块 11 负责 provider 请求结构；21 负责配置迁移；16/17 只定义接线点；20 不新增日志 sink。本板块不越界实现，上述内容均未改。

## 7. 未做、不虚报

`ReplyLanguageVerifier` 生产安装、`semantics` 级 bidi / RTL 接线、23 标签目录接进 `ConfigBuiltins`、分段采样接进 shipped detector、`BidiSpanIsolator` / TTS 回退提示 / ASR 对账 / 伪语言门禁 / Unicode 脚本全表 / 60 条漂移语料、真机 RTL 方向、`ar-XB` 截图基线、17 标签 TTS 出声、`zh-Hant` ASR 回放、200% 字体波斯语截断——逐条见 `EXCEPTIONS.md` FF 段，均未宣称完成。
