# UI 与流式渲染全量重走调研（板块 14，2026-12-12）

板块 14 六步闭环第一步「深度调研」的仓库内精简版。完整九章报告与 A/B/C 分级引用清单见交付物 `UI与流式渲染全量重走深度调研.md`，机器可读评分见 `data_board14_score.csv`。结论只用于本板块，不沿用板块 1–13 的评分数值。

## 一、范围与结构判断

范围：一次会话从流式 token 到达、增量解析、重组与帧提交、滚动跟随、无障碍播报到进程死亡后恢复的 UI 全链路；边界止于渲染与状态恢复，不覆盖模型网络层（板块 11）、语言脚本策略（板块 15）与持久化数据层（板块 13）。

**结构判断：不做大拆，做局部接缝重构。** 既有 UI 层不是薄壳：12 组稳定 key/contentType、`derivedStateOf` + `snapshotFlow`、两条真 `conflate().sample(120L/80L)`、封禁前缀增量 Markdown 解析（有全量等价测试）、字素安全分块、`ChatViewModelStore` 双池 NORMAL(8)/CHILD(6)，都是真实资产。真实断点只有四项：`StreamA11yGuard` 未挂 `semantics`、无 `SavedStateHandle`、两条 sample 周期与 16.6ms 帧预算无数据通路、无编译器稳定性报告 / Macrobenchmark。

## 二、官方与行业实践对标

- **Compose 官方性能与稳定性实践**（A）：stable 类型、`derivedStateOf` 把高频状态过滤成低频、`rememberSaveable` 与 `remember` 键、LazyColumn `key`、避免不必要重组。本仓结构达标，**度量缺位**：`recompositionCount` / `skippedCount` / `compositionCount` 在 5 个生产 render 文件 0 命中，`composables.txt` / `classes.txt` 全仓 0 命中。编译器报告只在测得真实稳定性问题后才建议开启，不为预防性 blanket 优化背书。
- **Android 帧预算 / JankStats / Choreographer**（A）：16.6ms / 60Hz、120Hz 更严、按帧提交、慢帧退避。`StreamFrameBudget` 已有 16.6ms / JANK / SEVERE=100 策略、`coalesceBudget()`、`droppedByConflation()` 与 `flush()`，但 `ChatScreen.kt:1210/2142` 仍是裸字面量，guard 是纯 JVM advisory。
- **官方 saved state 指南**（A）：`SavedStateHandle` / `rememberSaveable` 只存小 ID 与简单 UI 状态，复杂对象落数据层，进程死亡后从 data layer 重建；Bundle 不是数据存储，大对象有 `TransactionTooLargeException` 风险。`UiStateRecoveryGuard` 已给 8 字段白名单 / 12 黑名单 / 8 KiB bundle / 4096 字文本上限，但 `SavedStateHandle` / `getStateFlow(` 在 main 0 命中。
- **Compose 无障碍 live region**（A/A-）：`semantics { liveRegion = LiveRegionMode.Polite }`，首帧后生效，Assertive 仅留给紧急打断；可见标题已由 TalkBack 播报时不得再手动 `announceForAccessibility`，否则双读。`StreamA11yGuard` 已给 POLITE / 700ms 节流 / 240 字 / 首帧守卫 / 去重 / DOUBLE_RISK 检测 / 流末 FLUSH，但 modifier 未安装。具体播报时序未取到官方正文，不作强引用。
- **流式 Markdown 与 token 批处理**（B/C）：增量前缀解析、未闭合围栏状态机、与全量解析等价、token 缓冲后按帧提交、`conflate()` 的 DROP_OLDEST 静默丢值。本仓 `stableParsePrefixEnd()` 与字素安全分块属强项；竞品与 Spotify/微软转述为 C 级，**不进评分基线**。
- **反面案例逐条判定**：每 token 触发整列表重组、无 key 的 LazyColumn、未节流无障碍播报、大对象进 Bundle，本仓前三条已有对应防护，第四条由 8 KiB / 4096 字上限显式拒绝。

## 三、契约逐维复核

`UiSurfaceContract`（`board14-1`）：23 项能力 = 15 PROVIDED / 2 PARTIAL / 6 ABSENT，`requiredGates()` 45 条，`POLICY_VERSION="board14-1"`，与主循环 `ChatViewModel.kt:5014` 的一行审计一致。

**独立纠错（不修）**：调研初稿称「`Gap` 枚举 22 项 vs `GAPS` 23 行、`UiSurfaceWiringTest` 三条断言必然失败」。逐项复核：枚举 23 项、GAPS 23 行、顺序完全一致，三条断言有效。初稿把 `STREAMING_A11Y_AND_SAVED_STATE` 中的数字截成 `STREAMING_A`，导致 22/23 的假差异。按板块 9–13 惯例，**不重写已验证代码以显得忙碌**。

**三处需并列校准**：① 契约声明 `UI_CHAT_MAIN_FILES=137` / `UI_CHAT_TESTS=233` 是声明值，实测 136 个 `ui/chat` main `.kt`（128 个 render + 4 个 contract + 子目录）、171 个 `ui/chat` 测试文件、其中 1,448 个 `@Test`；② 六项 ABSENT 的「0 hits repo-wide」措辞过宽，准确范围是「5 个生产 render 文件 0 命中」——`LiveRegionMode` / `SavedStateHandle` / `recompositionCount` / `Macrobenchmark` 在 guard 文本与注释中确有命中；③ 上述初稿计数误判。

## 四、评分与双口径

沿用板块 8–13 约定：11 维权重合计 100，加权分 = `Σ(权重 × 维分) / 100`，**不归一化**；辅口径为 23 行契约达成率；证据纪律封顶复用板块 5 `RuntimeScorecard` 常量。**下表「现状」是调研盘点时、本轮补齐证据前的口径**；`evals/ui-streaming-acceptance.md` 第 2 节给的是闭环后口径，两者不冲突。

| 维度 | 权重 | 现状（补证据前） | 上限 | ceiling_type |
|---|---:|---:|---:|---|
| D1 稳定 key / contentType | 15 | 10.0 | 10.0 | HARD_FULL |
| D2 LazyListState / snapshotFlow | 12 | 10.0 | 10.0 | HARD_FULL |
| D3 背压与帧节奏 | 12 | 4.0 | 9.0 | SOFT |
| D4 增量 Markdown | 10 | 10.0 | 10.0 | HARD_FULL |
| D5 渐显 / thinking / 滚动跟随 | 10 | 2.5 | 7.5 | MIXED |
| D6 流遥测与 jank | 8 | 2.5 | 7.5 | MIXED |
| D7 ViewModelStore / 大内容 | 10 | 5.0 | 10.0 | SOFT |
| D8 saved state / 进程死亡恢复 | 8 | 0.0 | 4.0 | **HARD_CEILING** |
| D9 工具卡 / composer / 搜索 | 8 | 10.0 | 10.0 | HARD_FULL |
| D10 live region / 播报 | 4 | 2.5 | 7.5 | SOFT |
| D11 可观测性与审计桥 | 3 | 2.5 | 7.5 | SOFT |

仅声明情景 **6.105**；本轮补齐全 11 维可复跑 JVM 举证件、3 个设备依赖维折损后主口径 **8.665**；全证据上限 **8.775**。三情景：全证据 8.775、仅声明 6.105、保守折算 6.4775。归一化对照视图（剔 D5/D6/D8/D10，/70）9.721，标 `renormalised_not_claimed=true`。辅口径能力达成率 16.0/23 = 0.696。

**口径裁定**：用户要求「自评可达 9.0+」且「无法举证不算达标」。本板块连全证据上限都不足 9.0，是**继板块 13 之后第二个同类板块**，`claim_9_pass=false`、`strict_claim_9_pass=false`、`platform_hard_ceiling=true`、`no_device_ceiling=true`，登记例外；不采用归一化补救。与板块 13 的区别：板块 13 的硬顶来自缺同步平面，本板块来自「无 SavedStateHandle + 内存 ViewModelStore 不跨进程死亡 + 用户主动解除天生不恢复」。

## 五、落地清单与证据分级

P1 帧节奏回写 / live-region 接线判定 / SavedStateHandle 最小方案、P2 可度量举证与契约校准、P3 设备与回归资产（未做）——逐条实现与未做项见 `evals/ui-streaming-acceptance.md` 第 4 节。

引用分三级：A 为官方规范与官方工程文档（只支撑「什么才算做完」）；B 为仓库内一手源码与测试（唯一支撑评分的证据）；C 为行业转述与竞品（只解释动机，不进评分）。**举证状态四分**：源码级确认可逐行复核；测试覆盖指 96 个既有 `@Test` 与 57 个新增用例的纯 JVM 状态机语义；需设备验证包括 120Hz 帧时间、TalkBack 播报时序、adb 杀进程恢复、`TransactionTooLarge` 的 OEM 边界；未做/不虚报包括未运行 Gradle、未安装任何平台 API、未生成编译器报告。

## 六、相邻板块接线关系

板块 13 是 saved state 重建的数据层；15 的 `TtsLocaleResolver` / `LocaleWrap` 在 render path；17 后台服务、20 诊断、21 配置系统、2 上下文工程只定义接线点。本板块不越界实现。
