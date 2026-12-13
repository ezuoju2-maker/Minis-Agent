# 更新与分发全量重走验收（板块 19 / board19-2）

本文件是用户 24 板块序列中板块 19 的首次全量重走验收正文。既有 `distribution/contract/DistributionSurfaceContract.kt`（`board19-1`，28 项能力 = 20 PROVIDED / 2 PARTIAL / 6 ABSENT，50 条派生门禁）、4 个 shipped 对象、`docs/distribution.md` 与 81 个 `@Test` 属「已做但从未按六步闭环」，本轮纳入现状盘点，不改写其版本字符串、不虚构「旧 8.xx 分」。

**用户对本板块的硬要求**：不新增功能；软件不上架应用市场，上游更新相关部分已删除；清理该部分残留代码、配置与文档，确认无引用后移除，不实现上架分发逻辑。本轮**移除清单为空、未删除任何文件**，因为十类关键词全仓扫描后没有任何命中落在「活生产代码 + 无引用」象限；新增的只有纯 JVM 判定/举证层与可失败测试，不是更新或分发能力。

## 1. 结论摘要

**两个口径并列、不擅自统一**：

| 口径 | 原始分 | 可声明分 | `CAP_NO_EVIDENCE` | 达标 |
|---|---:|---:|---|---|
| 盘点情景（调研第一步，只有契约与 shipped 对象） | 8.356 | **8.36** | 未触发（8.356 < 8.9） | 否 |
| **闭环情景（板块 8–18 同规则，11 维全有可复跑举证件）** | **9.692** | **8.90** | **已触发**（9.692 > 8.9） | **否** |

按用户「无法举证不算达标」与板块 17/18 的封顶纪律，**对外可声明分以 8.90 为准，`claim_9_pass=false`、`strict_claim_9_pass=false`**；这是**第七个**连可声明上限不足 9.0 的板块（13:8.85、14:8.775、15:8.36、16:8.57、17:8.95 原始/8.90、18:8.93 原始/8.90），登记 `EXCEPTIONS.md` JJ 段。9.692 只是内部诊断原始分，不与 `CLAIM_THRESHOLD=9.0` 比较后宣称达标；归一化对照视图 9.930（/86 权重）标 `renormalised_not_claimed=true`，有设备基线推演 9.592 未实测、不采信。

- **硬顶分布**：D8（发布产物校验，8 权重，现状 4.0 / 上限 8.4）为 `HARD_NO_MODEL`，D9（发布与清理 SLO，6 权重，3.0 / 8.0）为 `HARD_NO_METRIC`，D2（禁用面零命中，10 权重，9.4 / 9.4）是 0.6 永久不可达的平台硬顶；D11（文档与 CHANGELOG 真值，10 权重，6.8 / 10.0）是七项漂移，属证据可补。全维最低 8.0（D9 全证据视图）、现状最低 3.0。
- **主体近乎满分**：D1/D2/D3/D5/D7/D10 共 **60 权重**在盘点情景加权 9.467、全证据 9.900（调研初稿写「58 权重」，逐维复算为 60，按板块 16 教训定稿）。
- `platform_hard_ceiling=true`、`no_device_ceiling=true`，`MEASURED@DEVICE` 为 0；`RELEASE_ASSET_VERIFICATION_ABSENT`、`PUBLICATION_SLO_NO_DENOMINATOR`、`VERSION_IDENTITY_MIRROR_DRIFT` 进入 `cap_reasons`。

## 2. 十一维评分表（可复算）

权重合计 100，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**。机器可读版本见调研交付 `data_board19_score.csv`（13 列固定表头，与板块 18 同构；DIM 行贡献值 = 权重 × 维分 / 100），仓库内精简版见 `docs/research/update-distribution-2026-12-full-recheck.md`。

| 维度 | 权重 | 现状（盘点） | 全证据上限（无设备） | 保守折算 | 有设备推演 | ceiling_type |
|---|---:|---:|---:|---:|---:|---|
| D1 残留清单与逐文件命中 | 10 | 9.6 | 10.0 | 5.0 | 10.0 | EVIDENCE_FILLABLE |
| D2 禁用面零命中（更新/安装 API） | 10 | 9.4 | 9.4 | 9.4 | 9.4 | **HARD_PLATFORM** |
| D3 契约自洽（枚举/GAPS/门禁/版本串） | 10 | 9.5 | 10.0 | 9.5 | 10.0 | EVIDENCE_FILLABLE |
| D4 POLICY_VERSION 与审计常量一致性 | 8 | 9.5 | 10.0 | 5.0 | 10.0 | EVIDENCE_FILLABLE |
| D5 保留项白名单不误删 | 10 | 9.6 | 10.0 | 5.0 | 10.0 | EVIDENCE_FILLABLE |
| D6 纯 JVM 判定层与可失败测试 | 8 | 9.2 | 10.0 | 9.2 | 10.0 | EVIDENCE_FILLABLE |
| D7 构建与签名 fail-closed 边界 | 10 | 9.4 | 10.0 | 9.4 | 10.0 | EVIDENCE_FILLABLE |
| D8 发布产物校验（SHA256SUMS/签名摘要/匿名回下） | 8 | 4.0 | 8.4 | 5.0 | 8.4 | **HARD_NO_MODEL** |
| D9 发布与清理 SLO 与分母 | 6 | 3.0 | 8.0 | 5.0 | 8.0 | **HARD_NO_METRIC** |
| D10 NDJSON 证据与脱敏纪律 | 10 | 9.3 | 10.0 | 9.3 | 10.0 | EVIDENCE_FILLABLE |
| D11 文档与 CHANGELOG 真值一致 | 10 | 6.8 | 10.0 | 5.0 | 9.0 | EVIDENCE_FILLABLE |
| 合计 | 100 | **8.356** | **9.692** | **7.096** | **9.592** | — |

调研初稿的「保守折算 6.83」「有设备基线 9.228」「16 列表头」与逐维复算不一致，按板块 16 教训定稿为 7.096 / 9.592 / 13 列同构，并在 CSV 的 SCENARIO/META 行注明，不留草稿数字。

### 视图与 claim 判定

| 视图 | 数值 | 说明 |
|---|---:|---|
| 盘点原始分 | 8.356 | 调研第一步结论，cap 未触发，可声明 8.36 |
| **闭环主口径 `weighted_all_11`** | **9.692** | 11 维全有可复跑举证件，非可声明分 |
| **证据纪律封顶后可声明分** | **8.90** | **< 9.0，未达标**；`MEASURED@DEVICE=0` |
| 全证据（无设备）上限 | 9.692 原始 / 8.90 封顶 | 本轮已补齐 11 维 JVM 举证件 |
| 主体分（D1/D2/D3/D5/D7/D10，60 权重） | 9.467 现状 / 9.900 全证据 | 板块 13–19 里近满分的主体 |
| 归一化对照视图 | 9.930 | /86 口径，`renormalised_not_claimed=true` |
| 能力达成率 | 0.750 | 21.0 / 28 |
| 仅声明加权 | 8.356 | 只有契约与 shipped 对象 |
| 保守折算 | 7.096 | 压力参照，不作对外分 |
| 有设备基线推演 | 9.592 | **未实测、不采信** |

`claim_9_pass` 沿用板块 12–18 规则，并显式加一条：**cap 触发后以可声明分裁决**——本板块原始分 9.692 远超 9.0，但可声明 8.90，故两个 claim 均为 false；即使 `deviceBaseline=true`，证据纪律封顶 8.9 与 `SHORTBOARD:8.0` 仍让严格视图保持 false。`DistributionScorecard.line()` 一行输出全部视图、四条 note 与 `cap_reasons`。

## 3. 与主流同类顶尖实现的逐项对照

| 对照对象 | 顶尖做法 | 本轮位置 |
|---|---|---|
| Play In-App Updates / `AppUpdateManager` | 上架 Play 时可用 flexible/immediate 更新；未上架则该 API 无前提 | **不适用且已清零**：main kt / gradle / catalog 0 命中，无 `play-core` 依赖。不上架是本产品的既定路线，非缺陷 |
| 侧载安装边界 | `PackageInstaller`、`REQUEST_INSTALL_PACKAGES`、`INSTALL_UNKNOWN_SOURCES` 都是攻击面；零声明是最强姿态 | main kt + Manifest 0 命中，`InstallSurfaceGuard` 6 项禁用面 / 2 项合法面由测试锁定 |
| `versionCode`/`versionName` | 本地版本身份（About 展示 + 覆盖安装防降级），不是远端轮询 | gradle 254 / 2.2.23 在用，归板块 21 与 About 路径；**不删、不做版本检测** |
| 签名与 16 KB 页对齐 | apksigner v2/v3/v4、16 KB ELF 对齐、fail-closed 签名配置 | 单一 `github` flavor + `GradleException` fail-closed + CI secrets 注入 + 16 KB 校验俱在；真机覆盖安装与 `apksigner verify --verbose` 未测 |
| 分发渠道与 F-Droid / 市场元数据 | 商店元数据、fastlane、可复现构建 | `google-services.json` / fastlane / 市场发布 job 全仓 0 命中；GitHub Release 资产上传归收尾 C，与「应用内更新」不是一回事 |
| **残留清理工程方法** | 引用计数、死资源 lint、删除前后构建对比、merge 报告 diff、mutation 反证 | 十类关键词全仓扫描 + 逐文件命中清单 + `R.string` 引用计数可复算；本轮把结论固化成 `DistributionResidueScan` / `ResidueReferenceCounter` / `InstallSurfaceMutationHarness`；**删除前后 Gradle 对比与 CI 死资源门未做**（归收尾 C） |
| 发布产物可验证性 | SHA256SUMS 清单、签名证书摘要公开、匿名回下比对、真机覆盖安装 | 四行契约 ABSENT 属实；`ReleaseAssetChecklist` 只定义判定接口，`installed_in_release_flow=false`，由收尾 C 落地 |
| 反面案例 | 误删 `versionCode` 致 About 崩溃、留下 `PackageInstaller` 调用、CHANGELOG 旧更新器描述被当成活配置、locale 商店文案露出、CI 残留发布 secret、`play-core` 留着无调用、GitHub Release 与应用内更新混为一谈 | 逐条对账见调研报告第三章：命中只落在测试禁止清单、历史文档叙述、契约举证与在用配置四个保留象限；**移除清单为空** |

对照结论：**已具备**的是清零与禁用面主体（60 权重近满分）；**真实缺口**是 D8 发布产物校验、D9 无 SLO 分母、D11 七项漂移；**不可在本端修复**的是字节码/传递依赖静态穷尽、真机覆盖安装/降级/签名错配、`apksigner` 实测与 CI 死资源门。C 级竞品转述与厂商自报数字**不进评分基线**。

## 4. 调研清单逐条结论

| 项 | 本轮落地 | 未做 / 不虚报 |
|---|---|---|
| **硬要求：清理残留、确认无引用后移除** | 十类关键词（含中文）大小写不敏感扫描 20+ 路径：禁用 API / 依赖族 0 命中，七个死资源键在 31 个 XML 中 0 声明、`R.string` 0 引用，`UPDATE_CHANNEL` BuildConfig 0 命中，firebase/fastlane/市场词 0 命中；命中只落在测试禁止清单、历史文档叙述、契约举证、在用版本身份四个保留象限。**源码级判定「上游更新相关部分已删除」成立，移除清单为空，本轮不删除任何文件**，未制造删除动作 | `app/src/main/assets/` 仅文件名与文本快照抽样、非逐字节全文；字节码/依赖传递层与 git 历史回溯未验证；不宣称「历史上从未存在过」 |
| P0 残留扫描判定 | `DistributionResidueScan`：十类关键词与白名单全部数据化，六象限判定，注入 `UpdateChecker` 到伪造 main kt → `REGRESSED` + blockingHits=1，docs → `DOCUMENTED_HISTORY` 不阻断，白名单路径 → `WHITELISTED` 不阻断；1,000 次注入 334 回归注入 / 0 误杀白名单 / 0 漏判；`removal_list_size=0` | 类不读文件系统、不接 CI；注入用合成源码文本，非真实仓库文件 |
| P0 漂移校准 | `DistributionAuditCalibration`：7 项漂移（6 项快照 + 1 项语义）并列记录，`contractSelfConsistent()`、`derivedGateCount()`（34+8×2=50）、`releaseIdentityMirrorMatchesGradle()`（false）、`snapshotConstantsCurrent()`（false）可机算 | **不改写** shipped 契约常量与 `board19-1` 版本串；调研 P0-3 建议把 WiringTest 第 142 行 `assertEquals(50, gates.size)` 改为派生式，本轮以 `derivedGateCount()` + 模拟测试给出等价模型，**未改既有 shipped 测试**（如实登记取舍） |
| P1 引用计数 | `ResidueReferenceCounter`：七个死键全 `ALREADY_ABSENT`，`about_version_format` → REVIEW，`filepreview_apk_install` → KEEP（1 处 `R.string`），0 删除候选 | 删除前后 `assembleGithubDebug` 对比、`resources.arsc` 键集合差集、Manifest merge 报告 diff 需 Gradle 环境，本轮未跑 |
| P1 双向 mutation | `InstallSurfaceMutationHarness`：六个禁用标识符逐个注入必须全红、两个合法面移除必须全红、1,000 次组合 0 漏判 0 误红 | 合成源码文本上的模型，未替换既有断言式测试 |
| P2 发布产物清单 | `ReleaseAssetChecklist`：缺 SHA256SUMS → `MISSING_MANIFEST`、坏 SHA / 缺签名摘要 / 匿名回下不符 → `BLOCKED`、四项齐全 → `READY`；`shipped()` 如实 `NOOP` 而非 `READY` | `installed_in_release_flow=false`，不生成/上传/校验真实文件，不实现分发；`SHA256SUMS`、签名证书摘要、匿名回下、覆盖安装测试归收尾 C |
| P2 版本身份真源 | `VersionIdentitySourceOfTruth`：`MIRROR_DRIFT(delta=4)`、两条策略的纯函数投影、`chosenStrategy=UNDECIDED` | 不选定策略、不改 `ReleaseIdentityGuard.VERSION_CODE/NAME`；由收尾 C 决定注入或改名 |
| 第十五次「零关联字段」 | `DistributionAuditBridge` **委托**板块 18→17→16→15→14→13→12→11→10→6，不造第十五个桥；8 条新证据行实测 0 关联字段，幂等 attach 补 6 个、1,000 行双向唯一反查、mutation 变红 | 既有 distribution 证据行尚未收口到唯一桥接入口；`wide 28 → chain 6` 是显式声明，未在真实 `AuditChain` 落盘 |
| 三态探针与评分 | `DistributionCapabilityProbe` 25 项、5 项 `null + NO_DEVICE`、1 万 tick 零网络/子进程/token 读取/下载 + enabled 对照；`DistributionScorecard` 11 维可机算、双视图与 `cap_reasons` 一行输出 | 无真机指纹、无 MEASURED 字段、未在本地实跑 Gradle |
| P3 注释与文档 | `ChatViewModel` 板块 19 注释改「these six log lines (seven source lines)」；`docs/distribution.md` 补「本轮未删除任何文件」 | 四个契约 KDoc 的板号元叙述压缩交收尾 A 统一处理；契约与文档中的行数快照常量不改写 |

**共同边界**：决策层为纯 JVM 举证，**不新增任何更新/分发功能**，不改 `app/build.gradle.kts`（flavor/签名/versionCode）、`AndroidManifest.xml`、两份 res/xml、`DistributionSurfaceContract`、任何 shipped 常量、CHANGELOG 历史叙述与板块 18/20 接线，不引入任何新依赖（含 WorkManager / play-core / firebase）；所有 NDJSON 均 `security_boundary:false`，不落路径原文、keystore/密码/URL、资产名或 SHA 原文。

## 5. 质量确认

| 项 | 结果 |
|---|---|
| `audit-sources.py --strict` | `strict rules failing: none` |
| `check-cli-assets.py` | `ok (23 python module(s), 39 wrapper(s))` |
| `verify_i18n_coverage.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_security_toolchain.py` | `RESULT PASS (report only, 0 drift(s))` |
| `verify_share_clipdata.py` | `RESULT PASS (report only, 0 drift(s))` |
| 括号词法扫描 | 20 个板块 19 新增 / 既有 Kotlin 文件未闭合括号 0 |
| 本地等价复算 | CSV 13 列固定表头、11 维贡献逐行复算一致（9.692/8.356/7.096/9.592）；评分双视图、主体分、归一化视图与达成率同语义；1,000 次残留注入、1,000 次双向 mutation、9 键引用计数、1,000 行链反查与 1 万 tick 零副作用见 `DELIVERY.md` 板块 19 简报第 7 节 |
| 代码提交 `build` | `49044931039` 全绿（代码提交 `2d317d0bfd27` 的 `49043494340` 单测红，由修正轮 1 `e28b6342c7e0` 收口） |
| 文档提交 `build` | `49047437255` 全绿（文档提交 `776264b4651b`） |

本地无 Android 工具链与 kotlinc，未在本地执行 Gradle；编译、全量单测（含 59 例新增）、guest 契约套件、源码门禁、16 KB ELF 校验与 API 33 模拟器冒烟由 Actions 覆盖，不以本地静态检查冒充构建通过。

## 6. 与相邻板块的边界

板块 18：清理残留须以 `board18-1` 与 `RULE_FILES=2` 为白名单，`DistributionResidueScan.WHITELIST_MARKERS` 把 backup 契约四文件、两份 res/xml、`about_version_format`、`filepreview_apk_install` 与两条 legacy 存储 flag 全部编码为数据，禁删。板块 20：本板块只产出判定与审计行，落盘/聚合/看板归 20；D9 的 SLO 分母需 20 提供事件落盘后才可能建立。板块 21：禁用面不得做成可配置开关，若暴露配置项默认值必须保持 `github` / sideload-only / 无更新。板块 23 与 14：`file_provider_paths.xml` 与 `filepreview_apk_install` 归它们，19 只保证不误删。收尾 C：GitHub Actions 构建 + Release 资产上传是 C 的所有权，19 交付的是 `ReleaseAssetChecklist` 判定接口与 D8 缺口说明；`ReleaseIdentityGuard.VERSION_CODE` 注入或改名也由 C 决定。板块 24：本轮不代劳补漏、不新增板块编号。主循环板块 18 十行 → 板块 19 shipped 六行 → 十行新证据 → 板块 20 契约行，接线测试锚点已按真实位置锁定。

## 7. 未做、不虚报

删除前后 Gradle 对比与 merge 报告 diff、CI 死资源门禁与 `UnusedResources`、真机覆盖安装/降级/签名错配回放、`apksigner verify --verbose` 实测、SHA256SUMS 生成与匿名回下、签名证书摘要发布、`assets/` 逐字节全文扫描、既有 shipped 测试断言改造、既有 distribution 证据行收口到唯一桥接入口、`enc`-类跨板块项、板块 20/21/23/24 文件——逐条见 `EXCEPTIONS.md` JJ 段，均未宣称完成。
