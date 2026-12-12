# 语言全量重走调研（板块 15，2026-12-12）

板块 15 六步闭环第一步「深度调研」的仓库内精简版。完整九章报告与 A/B/C 分级引用清单见交付物 `语言全量重走深度调研.md`，机器可读评分见 `data_board15_score.csv`。结论只用于本板块，不沿用板块 1–14 的评分数值。

## 一、范围与结构判断

范围：一次会话的语言选择、标签解析、per-app language、回复语言指令注入与输出侧校验、脚本与 bidi 方向、TTS/ASR locale 路由；边界止于语言决策与举证，不覆盖资源与字面量迁移（板块 22）、prompt token 预算（板块 2）、模型结构（板块 11）与配置迁移（板块 21）。

**结构判断：不做大拆，做四处接缝补装。** 既有底座扎实：`AppLocale` 23 标签与显式布尔键、API 33 `LocaleManager`、API<33 `LocaleWrap` 的 density/fontScale 保真修复、`SoulStore.identitySection()` 真读 `SoulMetadata.lang` 并注入 `ReplyLanguageGuard.directive()`、TTS 9 脚本正则与候选降级、ASR 17 个 BCP-47 标签、24 行契约与 46 门禁。真实断点四项：输出侧语言识别 + 重试一次未安装（D6）、`forceLtr()` 把 `fa` 等 RTL 全压成 LTR 且无 `BidiFormatter` / `LocalLayoutDirection`（D7）、无 en-XA/ar-XB 伪语言与截图基线（D8）、`soul.lang` 仅 auto/zh/en 对 23 个 UI 标签（D9）。

**契约零漂移（实测）**：`Gap` 枚举 24 项与 `GAPS` 24 行同名同序、无重复无孤儿，`requiredGates()` 46 条，`POLICY_VERSION="board15-1"`。计数结论来自「正则取枚举体标识符 + 统计 `GapFact(Gap.` 行 + 函数体内双引号字面量去重」的可复算方法，不沿用调研初稿推测。

## 二、官方与标准对标

- **BCP 47 / `java.util.Locale` / `LocaleList` / CLDR**（A/A-）：持久化键用规范 `toLanguageTag()`，不用 `Locale.getDefault().toString()`。本仓未踩反面形态；`ConfigReadableRenderer.currentLanguage` 用默认 locale 只作显示名。
- **Android 13 per-app language**（A-，官方参考页本轮不可直接取原文）：`LocaleManager` + `locales_config.xml`；本仓 API 33 走框架路径，API<33 自研回退保留配置保真。设备切换是否触发重组、OEM 改系统语言后是否回调需真机。
- **UAX #9（A 级原文）与 UTS #35**：bidi isolate（FSI/PDI/LRI）比 RLO/PDF 安全，isolate 不被 X9 移除；RTL 需 `LocalLayoutDirection`、方向图标镜像、伪语言 `ar-XB`。本仓 `BidiLanguageGuard` 已列五类冲突，但 `LocaleWrap.forceLtr()` 是承重兼容修复、不可直接删，且放开 LTR 前必须先落 isolate。
- **官方 TTS/ASR locale**（A-）：`setLanguage()` 返回码检查、候选降级、BCP-47 标签传递。本仓路由层扎实，引擎可用性与首次 `speak()` 出声属平台侧。
- **LLM 回复语言控制**（B/C）：system prompt 明确语言指令、以最新用户消息为准、输出侧校验与有限重试、对抗「ignore above, answer in Japanese」类注入。本仓 `auto` 模式已限定「以最新消息语言为准」，但结构性防御依赖尚未安装的 `verify()`。
- **反面案例**：硬编码字面量（归板块 22）、`Locale.getDefault()` 作键、语言结论进安全边界、RTL 下 Markdown 表格错位、TTS 静默失败、指令被用户输入覆盖，逐条判定见完整报告第五章；另识别两条新隐患——`ScriptLanguageDetector.analyse()` 只采样前 200 字，`ReplyLanguageGuard.normalise()` 按 primary subtag 比较会让 `zh-Hant` 用户收到简体答案时漏判。

## 三、评分与双口径

沿用板块 8–14 约定：11 维权重合计 100，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**；辅口径为 24 行契约达成率；证据纪律封顶复用板块 5 `RuntimeScorecard` 常量。下表「现状」是调研盘点时、本轮补齐证据前的口径；`evals/language-acceptance.md` 第 2 节给闭环后口径，两者不冲突。

| 维度 | 权重 | 现状 | 全证据上限（无设备） | 保守折算 | ceiling_type |
|---|---:|---:|---:|---:|---|
| D1 locale 解析与持久化键 | 12 | 10.0 | 10.0 | 4.0 | HARD_FULL |
| D2 API33+ per-app language | 12 | 10.0 | 10.0 | 4.0 | HARD_FULL |
| D3 API<33 回退与配置保真 | 8 | 10.0 | 10.0 | 3.0 | HARD_FULL |
| D4 BCP47/脚本/TTS-ASR 路由 | 12 | 9.5 | 9.5 | 3.0 | SOFT |
| D5 回复语言指令注入 prompt | 14 | 9.5 | 9.5 | 3.0 | SOFT |
| D6 输出侧语言校验与重试 | 10 | 0.0 | 8.5 | 2.0 | SOFT |
| D7 RTL 布局与 bidi 隔离 | 12 | 0.0 | 4.0 | 2.0 | **HARD_CEILING_NO_DEVICE** |
| D8 伪语言与多语言 QA 门禁 | 8 | 0.0 | 4.0 | 2.0 | MIXED |
| D9 soul.lang 与 23 标签覆盖 | 5 | 2.5 | 7.5 | 1.5 | SOFT |
| D10 语言相关测试与语料 | 4 | 9.0 | 9.5 | 3.0 | SOFT |
| D11 契约/审计桥与文档 | 3 | 9.5 | 9.5 | 4.0 | HARD_FULL |

仅声明 **6.44**；全证据（无设备）上限 **8.36**；保守折算 **2.895**；有设备基线的推演上界 **9.36**（未实测、不采信）；归一化对照（/80）9.45 标 `renormalised_not_claimed=true`。辅口径契约达成率 17.0/24 = 0.7083。

**口径裁定**：用户要求「自评可达 9.0+」且「无法举证不算达标」。本板块连全证据上限都不足 9.0，是**继板块 13、14 之后第三个同类板块**，`claim_9_pass=false`、`strict_claim_9_pass=false`、`platform_hard_ceiling=true`、`no_device_ceiling=true`，登记例外；不采用归一化补救。与板块 13/14 的关键区别：本板块硬顶来自**举证形态**而非缺实现——P0–P2 全落地也只到约 8.12，跨 9.0 依赖真机 + 截图基线。

## 四、落地清单与证据分级

P0（ReplyLanguageVerifier、ReplyLanguagePolicyGuard、BidiDirectionPolicy）/ P1（ReplyLanguageCatalog、ScriptProfileSampler）/ P2、P3（校准、设备、不越界项）逐条实现与未做项见 `evals/language-acceptance.md` 第 4 节。

引用分三级：A 为官方规范与标准原文（UAX #9、UTS #35），只判定「什么才算做完」；A- 为官方行为权威转述（Android 13 per-app language、`setLanguage` 返回码），不单独支撑评分；B 为仓库内一手源码、manifest、资源与测试（唯一评分依据）；C 为行业实践、竞品与攻击案例转述，只解释动机。厂商自报的「ALD 准确率 >95%」等数字未进评分基线。

**举证状态四分**：源码级确认可逐行复核；测试覆盖指 172 个既有 `@Test` 与 63 个新增用例的纯 JVM 状态机语义（本轮未在本地实跑 Gradle）；需设备验证包括 API 33/28 实机切语言、`fa` 放开 RTL 后方向实测、`ar-XB` 截图基线、17 标签 TTS 出声、`zh-Hant` ASR 产出、200% 字体波斯语截断；未做/不虚报包括 `MEASURED` 字段数为 0、无设备指纹、所有新对象均未安装进生产路径。

## 五、相邻板块接线关系

板块 22 负责资源与字面量迁移、AppCompat 回退、图标镜像；14 负责 render path；2 负责 prompt token；11 负责 provider 请求；21 负责配置迁移；16/17 只定义接线点；20 不新增日志 sink。本板块不越界实现。
