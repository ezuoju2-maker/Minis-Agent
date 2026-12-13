# 更新与分发全量重走调研（板块 19，2026-12-13）

板块 19 六步闭环第一步「深度调研」的仓库内精简版。完整八章报告与 A/B/C 分级引用清单见交付物 `更新与分发全量重走深度调研.md`，机器可读评分见 `data_board19_score.csv`。结论只用于本板块，不沿用板块 1–18 的评分数值。

## 一、范围与硬约束

用户对本板块的要求是：**不新增功能；软件不上架应用市场，上游更新相关部分已删除；清理该部分残留代码、配置与文档，确认无引用后移除，不实现上架分发逻辑。**

范围界定：Auto Backup 之外的应用内更新前提、`PackageInstaller` / 未知来源权限的安装面、本地版本身份、签名与 16 KB 页对齐、分发渠道与应用市场元数据、**残留清理的工程方法**、发布产物可验证性、契约能力一致性。结构判断为「**不做大拆，把一次性的 `rg` 结论固化成可复跑判定**」：`board19-1` 28 项契约、4 个 shipped 对象、`docs/distribution.md` 与 81 个 `@Test` 已构成主体，本轮不新增任何更新/分发能力。

**所有权已写死**：`versionCode`/`versionName` 归 gradle 与 About 展示、禁用面不做配置开关归板块 21；GitHub Release 构建与资产上传归收尾 C；残留扫描门禁的 CI 常态化归收尾 C；落盘聚合与看板归板块 20；`file_provider_paths.xml` 与 `filepreview_apk_install` 归板块 14/23；补漏与新增板块编号归板块 24。19 清理残留时须以 `board18-1` 与 `RULE_FILES=2` 为白名单，不得误删 backup 契约四文件与两份 res/xml。

## 二、残留扫描逐文件命中清单

十类关键词（Play 应用内更新 API、更新器类族、渠道 BuildConfig、安装 API 与权限、`DownloadManager`、中英文市场词、七个死资源键、WorkManager 更新任务、firebase/fastlane、版本身份），大小写不敏感，覆盖 main `.kt`、Manifest、两根 gradle、version catalog、CI、proguard、签名配置、31 个资源 XML、23 个 locale 目录、CHANGELOG/README/docs/evals/scripts；排除 `**/build/**`、`.gradle/**`、`.git/**`，`app/src/main/assets/` 单独抽样。

**结果：没有任何一类命中落在「活生产代码 + 无引用」这一应删除象限。** `AppUpdateManager`/`app-update`/`play-core`/`PackageInstaller`/`REQUEST_INSTALL_PACKAGES`/`DownloadManager`/`UPDATE_CHANNEL`/`updates.channel` 在 main 源码、gradle、catalog 全部 0 命中；七个死资源键在 31 个 XML 中 0 声明、`R.string` 0 引用；firebase / App Distribution / fastlane / `google-services.json` 全仓 0 命中。命中只落在四个**保留象限**：测试禁止清单（`DistributionSurfaceTest.kt`、`DistributionSurfaceWiringTest.kt`）、历史文档叙述（CHANGELOG / docs / roadmap 已改写为「手动安装 APK、不上架、无应用内更新器」）、契约自身证据描述、在用配置（单一 `github` flavor `isDefault=true`、`versionCode=254`/`versionName="2.2.23"`、`usesCleartextTraffic` 属全局网络栈）。

**因此「上游更新相关部分已删除」在源码级成立，本轮移除清单为空、不删除任何文件**，未制造删除动作。四层判定：活代码层成立、构建配置层成立（剩余 3 个 `buildConfigField` 均与更新无关）、资源与 locale 层成立、文档与 CI 层成立且有小幅真值漂移；字节码/依赖传递层与真实设备覆盖安装层**未验证**，不宣称已确认。

## 三、契约复核与漂移

结构全部属实（可复算）：`Gap` 枚举 28 项与 `GAPS` 28 行同名同序、20 PROVIDED / 2 PARTIAL / 6 ABSENT、`requiredGates()` 50 条无重复（常驻 34 + 两处条件各 8）、`board19-1` 四处一致；主循环板块 19 段实际是 **6 条 `AppLogger.info`（7 行源码）**，非注释所称「four lines」。

七项漂移（**并列记录、不改写 shipped 契约**，板块 17/18 惯例）：`ReleaseIdentityGuard.VERSION_CODE=250` 对 gradle `254`（delta 4）、`VERSION_NAME=2.2.19-security-2026-12-07` 对 `2.2.23`；`SURFACE_TEST_LINES_AT_HEAD=64` 对 143；`CHANGELOG_LINES_AT_HEAD=459` 对 811；`DISTRIBUTION_DOC_LINES_AT_HEAD=42` 对 114；`ROADMAP_DOC_LINES_AT_HEAD=91` 对 60；以及 `Gap.CHANGELOG_VERSION_CONSISTENCY=PROVIDED` 的证据前提已不成立（语义漂移）。其中版本镜像被 `shipped()`/`audit()` 当作当前发布身份输出，**会误导读审计行的人**，优先级最高，但归收尾 C 决定注入或改名，本板块不擅自改数值。`requiredGates()` 的 50 是派生条件常量，WiringTest 第 142 行写死 50 属「能力变好反而 CI 红」的同类问题，本轮给出 `derivedGateCount(34+8×partial)` 模型与模拟测试，未改既有 shipped 测试。

## 四、官方与行业对标

- **应用内更新**（A-，官方中文镜像）：Play In-App Updates 以「上架 Play」为前提；不上架时该 API 无平台基础，故本仓路线正确、零命中是结果不是缺陷。
- **安装面**（A-/B）：`PackageInstaller` API、`ACTION_INSTALL_PACKAGE` 废弃、Android 8+ 未知来源按来源授权、`REQUEST_INSTALL_PACKAGES` 权限——零声明即最小攻击面，`InstallSurfaceGuard` 6 项禁用面 / 2 项合法面由测试锁定。
- **版本身份**（A-/B）：`versionCode`/`versionName` 是本地身份（About + 覆盖安装防降级），不是远端轮询；`gradle` 254 / 2.2.23 在用，不删、不做版本检测。
- **签名与 16 KB**（A-/B）：单一 `github` flavor + `GradleException` fail-closed + CI secrets 注入 + 16 KB ELF 校验齐备；`apksigner verify --verbose` 与真机覆盖安装未测。
- **残留清理方法**（A/B/C）：引用计数、Android Lint `UnusedResources`、Gradle 依赖分析、删除前后构建对比、manifest/resource merge 报告 diff、mutation 反证。本轮把前者的可复跑部分做成纯 JVM 判定层；CI 常态化与删除前后 Gradle 对比归收尾 C。
- **发布产物可验证性**（B）：对「不上架、用户自己下 APK 安装」的产品，`SHA256SUMS` 清单、签名证书摘要公开、匿名回下比对、真机覆盖安装是最该补的一环；契约四行 ABSENT 属实，本板块只定义判定接口、不实现。
- **反面案例**：误删 `versionCode` 致 About 崩溃、留下 `PackageInstaller` 调用、CHANGELOG 旧更新器描述被当成活配置、locale 商店文案露出、CI 残留发布 secret、`play-core` 留着无调用、GitHub Release 与应用内更新混为一谈——逐条对账见完整报告第三章。

## 五、评分与双口径

沿用板块 8–18 约定：11 维权重 100，加权分 = `Σ(权重 × 维分)/100`，**不归一化**；辅口径 `CAP_NO_EVIDENCE=8.9`；常量复用板块 5 `RuntimeScorecard`。

| 维度 | 权重 | 现状 | 全证据上限（无设备） | ceiling_type |
|---|---:|---:|---:|---|
| D1 残留清单与逐文件命中 | 10 | 9.6 | 10.0 | EVIDENCE_FILLABLE |
| D2 禁用面零命中 | 10 | 9.4 | 9.4 | **HARD_PLATFORM** |
| D3 契约自洽 | 10 | 9.5 | 10.0 | EVIDENCE_FILLABLE |
| D4 版本串与审计常量一致 | 8 | 9.5 | 10.0 | EVIDENCE_FILLABLE |
| D5 保留项白名单 | 10 | 9.6 | 10.0 | EVIDENCE_FILLABLE |
| D6 纯 JVM 判定与测试 | 8 | 9.2 | 10.0 | EVIDENCE_FILLABLE |
| D7 构建签名 fail-closed | 10 | 9.4 | 10.0 | EVIDENCE_FILLABLE |
| D8 发布产物校验 | 8 | 4.0 | 8.4 | **HARD_NO_MODEL** |
| D9 发布与清理 SLO | 6 | 3.0 | 8.0 | **HARD_NO_METRIC** |
| D10 NDJSON 证据与脱敏 | 10 | 9.3 | 10.0 | EVIDENCE_FILLABLE |
| D11 文档与 CHANGELOG 真值 | 10 | 6.8 | 10.0 | EVIDENCE_FILLABLE |

盘点原始 **8.356**（cap 未触发、可声明 8.36）；闭环全证据原始 **9.692**（cap 已触发、**对外可声明 8.90 < 9.0**）；保守折算 7.096、有设备基线推演 9.592（未实测不采信）、归一化对照 9.930 标 `renormalised_not_claimed=true`。能力达成率 0.750。主体 D1/D2/D3/D5/D7/D10 共 60 权重，盘点 9.467 / 全证据 9.900。

**双口径并列、不擅自统一**：调研第一步的「8.356 / 8.36」是盘点情景；闭环后按板块 8–18 同规则补齐 11 维可复跑举证件，原始分升到 9.692，但 `MEASURED@DEVICE=0` 让 `CAP_NO_EVIDENCE=8.9` 触发，对外可声明分固定 8.90。故 `claim_9_pass=false`、`strict_claim_9_pass=false`，**第七个可声明上限不足 9.0 的板块**，`platform_hard_ceiling=true`、`no_device_ceiling=true`。成因是 D8（8 权重，发布产物校验 0 实现）、D9（6 权重，无分母）、D11（10 权重，七项漂移）三块拖累，不是主体缺陷；与板块 17/18 的区别是本板块原始分远高于封顶线，问题不在「证据太硬」而在「三块能力根本没建 + 无设备证据」。

调研初稿的「保守折算 6.83」「有设备基线 9.228」「16 列 CSV」「58 权重主体」与逐维复算不一致，按板块 16 教训定稿为 7.096 / 9.592 / 13 列同构 / 60 权重，CSV 不留草稿数字。

## 六、落地与举证状态

P0（`DistributionResidueScan` 十类扫描回归门、`DistributionAuditCalibration` 七项漂移、派生门禁模型）、P1（`ResidueReferenceCounter` 引用计数、`InstallSurfaceMutationHarness` 双向 mutation）、P2（`ReleaseAssetChecklist` 只判定不实现、`VersionIdentitySourceOfTruth` 策略不选）、P3（注释精度与文档同步）逐条实现与未做项见 `evals/update-distribution-acceptance.md` 第 4 节。

引用分三级：A 为官方规范与标准原文（主站不可达时取 developer.android.google.cn 官方镜像，标 A-），只判定「什么才算做完」；B 为仓库内一手源码、XML、Manifest、gradle 与测试（唯一评分依据）；C 为行业实践与反面案例转述，只解释动机。厂商自报百分比与博客 benchmark 未进评分基线。

**举证状态四分**：源码级确认可逐行复核；测试覆盖指 81 个既有 `@Test` 与 59 个新增用例的纯 JVM 状态机语义（本轮未在本地实跑 Gradle）；需设备验证包括真机覆盖安装/降级/签名错配、`apksigner` 实测、匿名回下、删除前后 APK 对比；未做/不虚报包括 `MEASURED@DEVICE` 为 0、无设备指纹、所有新对象均未安装进发布流程、未删除任何文件、未实现任何更新或分发能力。

## 七、相邻板块接线关系

板块 18 的十行证据在前，本板块 shipped 六行 + 十行新证据紧跟其后、板块 20 之前，顺序即审计顺序；`DistributionAuditBridge` 委托板块 18（→17→16→15→14→13→12→11→10→6），不造第十五个桥。19 只产出判定与审计行，落盘归 20、配置默认值归 21、Release 资产与签名校验归收尾 C、补漏归 24。本板块不越界实现，不改 `app/build.gradle.kts`、Manifest、两份 res/xml、`board19-1` 契约与任何 shipped 常量。
