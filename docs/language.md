# 语言

软件支持 23 种界面语言标签，回复语言由 SOUL.md 的 `lang` 字段控制，语音朗读与识别按语言标签路由。

## 能做什么

- **界面语言**：`AppLocale` 维护 23 个 BCP-47 标签（`en` / `zh` / `zh-Hant` / `ja` / … / `fa`），用 `app_language_explicit` 区分「系统推断」与「用户显式选择」；Android 13 走 `LocaleManager`，更早版本由 `LocaleWrap` 回退并保留 density / fontScale。
- **回复语言**：`SoulStore.identitySection()` 读取 `SoulMetadata.lang` 并注入 `ReplyLanguageGuard.directive()`。`auto` 模式以最新用户消息的语言为准，不受引用文档、粘贴片段与更早轮次影响；指令中英双语，避免自身成为最长外语块。
- **脚本与方向判定**：`ScriptLanguageDetector` 识别脚本与 RTL 存在性；`BidiLanguageGuard` 列出方向策略、五类冲突与图标镜像规则。
- **TTS / ASR**：TTS 用 9 组脚本正则选候选标签并逐级降级，检查 `setLanguage` 返回码；ASR 用 17 个内置 BCP-47 标签经 `RecognizerLocales.recognizerTag()` 传递。
- **契约与审计**：`LanguageSurfaceContract` 记录 24 项能力（16 已具备 / 2 部分 / 6 缺失）、46 条门禁；所有语言相关 NDJSON 均标 `security_boundary:false`，不落消息原文。

## 决策与举证层（board15-2）

`i18n/contract/` 下另有一组纯 JVM 对象，只做判定与可复跑举证，**不改既有 guard、不改渲染与配置、不安装进生产路径**：

| 对象 | 作用 |
|---|---|
| `ReplyLanguageVerifier` | 给 `verify()` / `settle()` 提供 `LanguageIdProvider` 缝与重试一次状态机；首/中/尾三段采样，20 例离线回放注入 5 次漂移恰好触发 5 次重试 |
| `ReplyLanguagePolicyGuard` | 静态判定语言结论不得出现在权限 / 沙箱 / 工具门禁 / 配置写入的同文件内，投毒 fixture 必被检出 |
| `BidiDirectionPolicy` | 按标签决定是否允许 RTL、隔离 span、镜像图标；23 标签中恰 1 个 RTL（`fa`），`degraded_forced_ltr` 显式而非静默 |
| `ReplyLanguageCatalog` | 23 标签自称与指令渲染、旧 `auto/zh/en` 值前向兼容 |
| `ScriptProfileSampler` | 首/中/尾分段采样，检出「中文首窗 + 阿语长尾」的首窗盲点 |
| `LanguageContractCalibration` | 并列记录 4 项文案校准，不改写 `board15-1` 契约 |
| `LanguageAuditBridge` | 给新证据行补 6 个链关联字段（委托板块 14 的桥，不新建链），1,000 行双向唯一反查 |
| `LanguageCapabilityProbe` | 24 项三态事实、默认关闭零副作用举证 |
| `LanguageScorecard` | 11 维可机算评分，一行输出严格加权、归一化对照、能力达成率与封顶原因 |

主循环每次请求输出上述对象的审计行；这些行不含答案文本、用户文本、SOUL 正文或语言检测载荷。

## 当前边界

以下能力尚未落到生产路径，详见 `EXCEPTIONS.md` FF 段：输出侧语言校验的安装、RTL / bidi 接线与 `ar-XB` 伪语言截图基线、23 标签目录接进配置、分段采样接进 shipped detector，以及 `BidiSpanIsolator`、TTS 回退提示、ASR 对账、Unicode 脚本全表、60 条漂移语料与真机验证清单。

`LanguageScorecard` 的严格全维加权 **8.36**、有设备基线推演 9.36（未实测）、归一化对照 9.45，均不作为 9.0+ 达标依据：D7 / D8 共 20 权重在无设备条件下只能取 4.0。本板块是第三个连全证据上限都不足 9.0 的板块，不宣称达标。
