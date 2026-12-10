# AI Agent 上下文工程深度调研：token 节省、压缩 / 裁剪 / 缓存 / 复用，与 Minis-Agent 现状差距对照

> **核实说明（2026-12-10）**：本报告关于本仓库现状的两处结论与源码不符，已在
> `evals/context-engineering-acceptance.md` 第 8.1 节逐条更正，不得作为现状依据：
> 1. 「provider 从未收到 `cache_control`、命中收益为 0」不成立——`AnthropicProvider.kt`
>    在 system 尾块、tools 末位定义、最近 2 个 user 尾块共三处真实写入断点；
> 2. 「stub 决策未做到跨 step 单调」不成立——`ObservationMaskPlan.kt` 已用只增不减的
>    冻结集合加批量推进实现单调语义。
> 本报告其余内容作为上游机制、厂商能力与失败模式的证据保留；厂商参数以调用时官方文档为准。


## 摘要

对「模型在云端、执行在 Android 手机」的 Agent，成本结构由 KV cache 决定而非 token 总量：一类 Agent 缓存工程实测中 KV cache 读取占 API 总成本 82.4%，把上下文裁到「只留最近 12 轮工具响应」在 BrowseComp-Plus 上前 100 题反而花到完整基线的 1.85 倍 [4]。因此正确顺序是「前缀字节稳定 → 只追加 → 服务端缓存编辑 → 最后才做 LLM 摘要」。厂商侧已出现改变格局的能力：Anthropic 的 context editing 可在不改客户端消息字节的前提下由服务端摘除旧 tool_use 块（`clear_tool_uses_20250919`，默认触发 100,000 input tokens、保留最近 3 对）[3]；OpenAI 新一代 Responses 支持显式 `prompt_cache_breakpoint` 与 `prompt_cache_options.ttl` [2]；`previous_response_id` / Conversations API 把历史留在服务端，但「服务端存储」不等于「自动省 token」[10][11]。

对照仓库四份材料与 `data/context/`、`ui/chat/` 生产类，Minis-Agent 已不是「缺机制」状态：`PrefixStability` + `PrefixChainVerifier`、`CacheHitLedger`、`ContextTokenAccount`、`CompactionLedger` COW、`CompactionBoundaryPlanner`、`ObservationMasker`、`ConstraintPin`、`FrozenPreview`、`ContextOffload` 均已接线且有注入测试 [R3][R4]。真正差距有五类：① `CacheBreakpointPlanner` 只做诊断，未写入 wire `cache_control` [R3]；② 未接入任何服务端会话状态 / context editing API；③ stub 决策的单调性只在 planner 层验证，未在真实多 step 回放中度量 cache_write 曲线；④ 截图 / 无障碍树的「同图去重 + 降采样 + a11y 树差分」无真机数据；⑤ A/B 是合成负载，不是真实模型任务集 [R3]。

建议 P0：把断点规划真正写进 Anthropic 通道请求头并做 golden 哈希迁移；接入 `clear_tool_uses` 服务端编辑替代客户端改写；建立 177-step 式长回放的 cache_write 曲线回归。P1：截图/a11y 差分与 image_ref 去重、Room 写放大治理、模型切换显式失效记账。P2：服务端托管会话（Responses / Conversations）通道、增量摘要、按 ROI 的批量裁剪调参。

## 一、研究范围、证据分级与阅读方式

本报告把「上下文工程」拆成五个可独立度量的子系统：前缀与缓存、压缩、裁剪与卸载、复用与记忆、端侧资源。每个子系统都给出「上游机制（可核查来源）→ 开源实现怎么做 → 本仓库做到了哪一步 → 还差什么」的闭环，避免停在「某项目用了摘要」这种转述层面。

证据分级沿用仓库验收材料的口径并稍作细化。A 级为厂商官方文档、论文原文、开源仓库官方文档或源码（如 Anthropic Platform 文档、OpenAI Cookbook、SWE-agent 官方配置参考、OpenHands SDK 文档）[1][12]；B 级为厂商博客、会议复盘与二手技术拆解（Manus 博客、177-step 实战复盘、Cache Engineering 论文的二次解读），只用于识别失败模式与方向，不作为阈值基线；仓库侧证据标注为 [R1]–[R4]，分别对应委托指定的两份调研、验收材料与设计文档，以及本人对 `app/src/main/java/com/openminis/app/data/context/` 与 `ui/chat/ChatViewModel.kt` 的源码核对。凡 A 级未能覆盖的数值（例如各家最小可缓存长度的跨模型差异），正文明确写「以调用时官方文档为准」。

需要特别说明一点：本报告不修改仓库任何文件，所有「现状」结论来自只读核对。仓库自带的验收材料已自评 17 维等权平均 9.01，并主动登记了五项未覆盖项（真实模型 A/B、断点注入请求头、多模态真机折算、跨会话串味压测、低 RAM/Doze）[R3]；本报告的差距对照以这五项为起点，向上游做法逐条比对，而不是重复打分。

时间口径：厂商能力以 2026年12月10日 前公开文档为准。OpenAI 的显式断点与 `prompt_cache_options.ttl` 属于 GPT-5.6+ / Responses API 一代行为，早期模型仍是「自动前缀缓存 + 1,024 token 起、128 token 块」[2]；接入前必须按实际调用的模型代际分支处理，不能把新参数无脑发给旧端点。

## 二、前缀缓存：严格前缀匹配与断点规划

前缀缓存的经济学只有一条硬规则：命中长度等于「与上一次请求逐 token（实际是按块哈希）相同的最长前缀」，第一个差异块之后的全部内容重新 prefill 并按 write 计价。Anthropic 文档明确写入最小可缓存长度按模型从 512 到 4,096 token 不等（Sonnet 4.6 / Opus 4.1 等为 1,024，Opus 4.5/4.6 与 Haiku 4.5 为 4,096），短于最小值的请求「不会报错，只是不缓存，两个 usage 字段都为 0」[1]；并提示「若刚好低于最小值，把缓存内容撑到阈值往往划算」[1]。这条对 Minis-Agent 有直接含义：系统提示 + 工具 schema 若本身不足最小长度，单独打断点是白打，应把稳定的能力声明、固定 few-shot 一并纳入同一缓存段。

### 各家机制对照

表1：主流前缀缓存的断点控制与计费口径差异显著

| 供给方 | 断点方式 | 最小可缓存 | TTL | 命中回传 |
|---|---|---|---|---|
| Anthropic Messages | 显式 `cache_control`，≤4 个 | 512–4,096，按模型 [1] | 默认 5 分钟，可选 1 小时 [1] | `cache_creation_input_tokens` / `cache_read_input_tokens` [1] |
| OpenAI Responses（新代际） | 隐式 + 显式 `prompt_cache_breakpoint` | 按模型，文档示例 12,000 [2] | `prompt_cache_options.ttl`，"30m" 默认，写入 1.25× [2] | `cached_tokens` / `cache_write_tokens` [2] |
| OpenAI 旧模型 / Chat | 自动，128 token 块 | 1,024 token 起 | 服务端管理 | `prompt_tokens_details.cached_tokens` |
| Anthropic context editing | 服务端删缓存内旧块 | 不适用 | 随前缀缓存 | `cache_deleted_input_tokens` [3] |

两个易踩的细节来自官方文档而非传闻。其一，Anthropic 官方 Academy 示例强调：给工具数组加 `cache_control` 时应先复制数组与最后一个工具对象再打标记，避免后续重排工具时把标记带错位置；并且「系统提示或工具里改一个字符，就会让该组件的整段缓存失效」[1]。其二，OpenAI 新文档指出：顶层 `instructions` 会被追加到 input 之后、位于所有合格断点之后，因此每轮改它不影响前缀复用，但「即使每轮完全相同也按未缓存费率计费」；想让指令可缓存必须放进 input 开头的 developer 消息 [2]。对 Kotlin 端意味着：provider 适配器要把「系统提示」「developer 消息」「每轮变动的 instructions」分成三个字段，不能统一塞进 system。

并发请求也有坑：Anthropic 文档写明缓存条目要等首个响应开始后才可用，并行请求想命中必须先等第一发返回 [1]。Minis-Agent 若有并行子 Agent / 多工具并发调用，第一发必须串行预热，否则整批 cache_write 爆炸——这是端侧「多步并发」最容易忽略的一条。

### 断点规划的正确形态

断点应只落在「长且冻结」的段尾，绝不落进可变 tail；沉淀成不变量有四条：断点前字节跨轮相同、断点数 ≤ provider 上限、每缓存段 ≥ 最小长度、断点位置本身不随轮次移动。仓库 `CacheBreakpointPlanner` 已实现「只在冻结且非 volatile 段尾放断点、前缀含 volatile 即返回 0 断点、≤4、128 对齐、≥1,024、`tokensBefore` 严格递增」，并有 1,000 次随机段列表注入 [R3]；但验收材料自陈「仅规划与观测，未改写 `streamMessage` 的 wire payload」，理由是避免破坏既有 golden-session 请求哈希 [R3]。这是当前最高杠杆的缺口：规划器再正确，不写进请求头就等于零收益。

建议的迁移方式不是一次性全局打开，而是按 provider 能力位开关：Anthropic 通道新增 `cacheControl()` 序列化分支，先用 golden session 录下开关前后的请求字节与 usage，确认「system+tools 段命中、历史段不因压缩抖动」后再默认开启；OpenAI 旧模型分支保持自动缓存、只做 `cached_tokens` 记账；GPT-5.6+ 分支才发 `prompt_cache_breakpoint`。同时把 `MIN_FROZEN_TOKENS` 从硬编码 1,024 改为按模型 profile 查表（Opus 4.5 类需 4,096），否则会在「计划说可缓存、服务端实际不缓存」上静默亏钱 [1]。

### KV cache 复用的端侧含义

服务端 prefix cache 与本地 KV 是两套账。服务端侧 vLLM 的 APC 按「父块哈希 + 本块 token id」递推块哈希，SGLang 用 RadixAttention 前缀树并 LRU 逐出 [R2]；端侧若跑 llama.cpp 类运行时同理，但进程被系统回收、模型重载、量化档切换都会整段丢失。仓库 `ContextTokenAccount` 已把 `billed`（含 cache read）与 `prefill`（不含 cache read）分列，这是正确口径 [R3]；建议再补一个 `kvNamespaceId`，模型切换 / 会话切换时强制变化并写一条 `MODEL_SWITCH` 边界事件，避免把旧 KV 误计为命中。缓存参数对照的结构化数据见 [缓存参数对照 CSV](/data/workspace/dr:context-engineering-final/data_cache_params.csv)。

## 三、压缩：触发、边界、摘要不丢约束

2024–2026 年顶尖压缩的共同结论不是「摘要写得更好」，而是把压缩做成一条成本递增的流水线，并且尽量不改写已缓存字节。Claude Code 的公开拆解显示三层：microCompact（不调模型，清旧工具结果，且有走服务端 cache_edits 的「Cached MC」分支，本地消息数组不变）、sessionMemory、full autoCompact（一次 LLM 摘要）；autoCompact 阈值是「有效窗口 − 13,000」，而有效窗口本身已减去约 20,000 摘要预留，200K 机型约在 167K（83.5%）触发，1M 机型约 96.7% [B1]。恒定的是那道减法而非百分比——这一点与仓库 `AdaptiveCompactionThreshold.suggest()` 的「窗口 − 20K − 13K − maxOutput，夹到 4K 下限 / 95% 上限」完全同构 [R4]，说明仓库触发策略已与一线实现对齐，不需要推倒重来。

### 开源实现对照

表2：主流开源 Agent 的压缩触发与保留策略

| 项目 | 触发条件 | 保留边界 | 摘要 / 落盘 | 缓存感知 |
|---|---|---|---|---|
| Claude Code | 有效窗口 −13K；micro 按条数/时间 [B1] | 最近若干工具对 + 最近文件（每文件≤5K）[B1] | 三层，仅 full 调 LLM [B1] | Cached MC 走 `cache_edits`，本地字节不变 [3][B1] |
| SWE-agent | `last_n_observations n=5` | 按 observation 计数，`polling` 批量推进 [12] | 替换为 "Old environment output: (n lines omitted)" [12] | 官方文档直言默认会破缓存，`polling` 是缓解 [12] |
| OpenHands | 事件数 > `max_size`，每步检查 | `keep_first` 头事件（系统+初始用户）常驻 [13] | `Condensation` 事件记 `forgotten_event_ids` [13] | 事件日志可重放，视图与存储分离 [13] |
| Aider | `--map-tokens` 默认 1k，动态伸缩 | 图排序选Top相关符号，按需加文件 [14] | repo map 而非历史摘要 [14] | .map 放可变区，不进冻结前缀 |
| LangGraph | `max_tokens_before_summary` / 消息数 | `messages_to_keep` 条原消息不动 [R2] | 摘要写回 checkpointer state [R2] | trim 支持 `start_on`/`end_on` 边界 [R2] |
| Letta/MemGPT | 主上下文近满发 memory warning | Memory Block 常驻 in-context [15] | Files（部分读取）+ Archival（工具检索）[15] | 分层：Block<50K字符、File≤5MB、Archival 300 token/条 [15] |
| ADK for Kotlin | token 阈值 + `EventRetentionSize` | 保留最近 N 个原始 event [17] | `EventsCompactionConfig` 滑动窗口压缩 [17] | event 为原子单位，session 可持久化 |
| AutoGen | 组聊历史增长后摘要/选择性传递 [B4] | 按 agent 视角传递相关历史 [B4] | v0.4 起支持 checkpoint 恢复 [B4] | 无统一前缀缓存抽象（未能确认有） |

从表里能读出三条对 Minis-Agent 的判断。第一，SWE-agent 官方文档自己承认 `last_n_observations`「会破坏 prompt caching，因为每次查询历史都变」，给出的缓解是 `polling`（每 N 步才推进一次省略边界，实际保留 n 到 n+polling 条）[12]——这正是「177-step 滑窗 cache_write 爆炸」的官方版本，仓库 `ObservationMasker.keepLast=2` 若每步都重新计算并前移边界，会复现同一故障；必须把「stub 决策单调推进」做成硬不变量（见第六章）。第二，OpenHands 把压缩产物建模为 `Condensation` 事件并记 `forgotten_event_ids`，agent 把事件追加进事件日志后退出本步 [13]，与仓库 `CompactionLedger` 的 COW + receipt 重放是同一范式 [R3]，可视为已对齐。第三，Aider 的 repo map 本质是「用图排序选高价值结构信息替代全文」，`--map-tokens` 默认 1k 且会随对话状态动态伸缩 [14]；对 PRoot 沙箱 Agent 的对应物是「项目符号索引 + 最近改动文件签名」，而不是把 `ls -R` 全文塞进上下文——仓库目前 offload 的是工具结果，尚未有结构化「沙箱 repo map」层。

### 摘要如何保证不丢约束

摘要失真有实证：治理衰减类研究显示软性组织策略在压缩后衰减 33–67 个百分点，硬性安全规范反而存活；Context Rot 类研究显示外置 checklist 的固定通过率 10/10，对比通用「检查一切」指令 5/10 [R4]。结论是结构性的：事实可摘要，约束必须逐字重注入。仓库 `ConstraintPin.extract()` 只从对话文本提取（工具结果被 `<external_content>` 包裹而跳过，防止网页把自己钉成约束）、`reconcile()` 缺失即原文追加且幂等 [R4]，这一设计比多数开源框架（LangGraph summarization 默认把摘要写成一条 system message，不做约束校验）更严格，应保留并补一条「摘要中每个锚点必须能在 L3 blob 索引命中」的断言。

增量摘要是下一档。全量重摘要每轮重写同一段历史，既贵又会把「失败」洗成「成功」；建议维护一份活摘要 + `coveredUpToSegmentId`，压缩时只把新增段合并进摘要，摘要自身版本化存 Room，回滚时切回上一版。Manus 公开实践同样强调「先写 notes 再删」「保留失败尝试与堆栈」「把 todo 反复重写到上下文末尾以对抗 lost-in-the-middle」[B2]；仓库已有 failed_attempts 锚点与 NDJSON 事件，缺的是增量合并与 todo 末位置换的显式实现（目前 todo 在哪一层需按实际 prompt 组装确认）。

### 服务端缓存编辑：改变游戏规则的一条

Anthropic 的 context editing（beta `context-management-2025-06-27`）提供 `clear_tool_uses_20250919` 与 `clear_thinking_20251015`：前者在输入超过 `trigger`（默认 100,000 input tokens，也可按 tool_uses 计）后，由服务端移除最旧的 tool 交互、保留最近 `keep`（默认 3）对，**客户端消息字节不变**，回传 `cache_deleted_input_tokens` [3]。这从协议层解决了「压缩即破缓存」：前缀仍然逐字节一致，删的是服务端 KV 树上的分支。对 Minis-Agent 的意义是：`ObservationMasker` 的客户端改写可以退居兜底（provider 不支持 editing、或离线重放时），主力改成「客户端只追加 + 服务端 clear_tool_uses」，从而让 177-step 长任务全程 cache_read 保持高位。需注意该能力目前是 beta、仅 Anthropic 通道可用，且 thinking 块不能被 `cache_control` 直接标记、只能随历史块一起缓存并计为输入 token [1][3]。

## 四、裁剪、工具结果卸载与按 ROI 的批量决策

裁剪的第一原则不是「删得多」，而是「删之前先问净收益是否为正，并且删的是后缀而非前缀」。Cache Engineering 类实测给出的反直觉结论是：滚动摘除工具响应（rolling-drop）若作用在文本轨迹前缀上，会让后面所有已算 KV 作废、服务重放 prefill，裁得越狠重算后缀越长；同一研究中「工具响应滚动摘除」的缓存级策略相对阈值摘要平均成本降 27.7%、平均分升 1.7 点，而纯文本层「只留 12 轮」成本升到 1.85 倍 [4][B3]。两者差别不在算法名，而在作用层：动文本前缀 vs 只动 KV。

### 工具结果三层与冻结预览

推荐形态仍是 L0 全文落盘（App 私有目录 + PRoot 沙箱镜像路径双写）、L1 ≤2,048 字符冻结预览（头 + 尾 + 错误/退出码行 + anchor + 取回指令）、L2 按行分块可检索。仓库 `ToolResultTrim` 默认 240 行 / 24,000 字符并给 spill 路径，`ContextOffload` 写 `/var/minis/offloads/tools` 回传 stub（token 数、字节数、linux 路径），`FrozenPreview` 按码点安全截断并 `reopen` 校验 sha256 与 byte 区间，`ContextPressure` 在 55/70/85% 填充时把上限收到 75/55/40% 且永不收紧错误结果 [R3][R4]。这一层已接近一线水平，剩余问题是「stub 决策单调性」和「回取经济性」：stub 一旦生成不得因窗口又长了一格而回退成全文，回取必须按 anchor 只读需要的 offset/limit，且回取本身进入可变 tail、不改写历史。

命令类结果应优先保留 stderr 尾部与 exit code 而非 stdout 头部——下一步决策依赖错误而非成功输出；浏览器结果保留 URL、标题、状态码与正文首段，正文全文落盘；空输出返回固定短句（常量，进入前缀也无害）。SWE-agent 的 ACI 经验（文件查看每次 100 行、搜索只列文件名、无输出显式说明）本质是「在工具侧减少观察体积」，比在上下文侧裁剪更便宜 [12]。对 PRoot 沙箱最划算的做法是把 `exec` 包装成「强制 head/tail 上限 + grep 先列文件 + 堆栈只留项目帧 ≤8 帧」，从源头少产生 token。

### ROI 门槛与批量裁剪

批量裁剪的正确触发不是「每步裁一点」，而是攒够一批再一次性推进边界（SWE-agent 的 `polling` 参数就是此意 [12]）。建议把 ROI 判据写成显式公式：设待改写区 token 为 T、改写后为 S、改写导致的缓存失效区为 F、写/读单价比为 r（Anthropic write≈1.25×、read≈0.1× 输入价 [1]），则仅当 `(T−S) × 预计剩余轮数 > F × r + C_summary` 时才动手；F=0（服务端编辑或纯追加 stub）时门槛大幅降低。仓库 `ObservationMasker.minSavedChars=4_000`、`CompactionGuard` 的 0.75/0.95/绝对节省 4,000 三档判据已经是这一公式的离散近似 [R3][R4]，建议把 `F` 显式纳入：`CacheHitLedger` 已知上一轮 cacheable 前缀，可直接算出本次改写会作废多少 token，写进 `ctx-mask` / `ctx-compact` 事件作为 `invalidated_tokens` 字段，让 ROI 从「字符数启发式」升级为「计费口径」。

降级阶梯建议保持六级且单调不回退：全量 → 旧结果降预览 → 旧轮次摘要（边界事件）→ 只留锚点 + 最近 3 轮 → 工具集收敛到最小安全集（用运行时拒绝而非删 schema，保前缀）→ 拒绝继续并请用户确认。第五级尤其重要：删工具数组等于从工具段起全废缓存 [1]，Manus 选择用 logits mask 限制可用动作而非改工具列表 [B2]，端侧无 mask 能力时用提示词约束 + 执行层拒绝等价替代。

## 五、服务端托管会话、结构化记忆与复用

服务端托管会话状态在「手机端侧执行、模型云端」的架构里是被低估的一层：它把「历史重放」这件事从每轮上行流量里挪走。OpenAI Responses API 的 `previous_response_id` 让客户端只发最新 input，历史由服务端保存；官方文档同时提醒 `truncation:auto` 会在模型上限处开始删旧消息，且顶层 `instructions` 不会随 `previous_response_id` 自动延续 [2][10]。Conversations API 进一步提供跨请求的 item 存储，Agents SDK 的 `OpenAIConversationsSession` 与 `MemorySession` 共用 Session 接口；官方明确建议「若已用 `conversationId` / `previousResponseId` 走服务端状态，通常不必再为同一份历史用 Session」[11]；`OpenAIResponsesCompactionSession` 可包装任意会话并用 `responses.compact` 自动压缩存储的历史 [11]。

对 Minis-Agent 的判断是：服务端会话能显著削上行流量与进程死亡后的重建成本，但与现有「本地 Room 全量 transcript + PRoot 锚点 + 多 provider 切换」架构存在三处张力。其一，历史一旦只在服务端，进程死亡后本地 UI 回放、压缩账本对账、锚点校验都需要再拉一次服务端历史，弱网下未必更优；其二，切换 provider（Anthropic↔OpenAI↔DeepSeek）时服务端会话不可迁移，本地 transcript 仍是唯一真相源；其三，`truncation:auto` 的静默删除与仓库「消息永不删除」的不变量冲突 [R4]，会破坏 `ToolPairIntegrity` 的假设。因此建议把服务端会话定位为**可选传输优化通道**：本地 Room 仍是 source of truth，服务端 id 只作为「本轮可只发 delta」的快捷方式，并在 `ContextTokenAccount` 里记 `transport=full|delta|server_session`；仅当同一 provider 连续 N 轮、且本地校验通过时才启用 delta。这一点属于工程判断，公开资料未见同类端侧 Agent 的实测对比，需自行 A/B。

### 结构化摘要与分层记忆

Letta 的上下文分层是目前最清晰的「寄存器—主存—磁盘」映射：Memory Block 常驻 in-context（建议 <50K 字符、每 agent <20 块，可读写、可标只读）、Files 只读且可 open/close + semantic_search/grep（5MB、<100 个）、Archival Memory 经工具检索（单条约 300 token、数量无限）、外部 RAG 无限 [15]。Minis-Agent 的 `ContextOffload` + `MemoryFactRepository` + `SessionGoals` 已覆盖 Files 与 Archival 的语义，缺的是「模型可自行分页」的恒定工具（`ctx_read(anchor, offset, limit)` / `ctx_pin(anchor)`）——工具定义恒定故不破前缀，且比压缩器猜「什么重要」更准，代价是多一轮往返。建议把它作为 P1 加入，并对只读命令做 fingerprint 去重（含 sandbox image id 与 cwd，写操作禁止自动复用）。

跨会话记忆注入必须放可变区并带 `session_id` namespace；仓库验收材料自陈「跨会话串味注入压测未跑」[R3]，这是端侧单进程多会话 + 共享 KV 运行时的真实风险（上一个会话的系统提示残留）。判据沿用：切换会话时 `kvNamespaceId` 变化且首轮 `cache_read_tokens=0`，交错 10,000 次串味数为 0。

LangGraph 的 checkpointer + SummarizationMiddleware 提供的是「压缩写回 state、旧 checkpoint 可回放」的 durable 语义 [R2]；ADK for Kotlin v1.0.0（2026年9月 GA）已对 Kotlin/Java/Android 提供与 ADK Core 持平的能力，并自带 on-device memory（AppSearch）、本地文件 artifacts、APK asset 打包 skills，压缩侧为 `EventsCompactionConfig`（token 阈值 + `EventRetentionSize`）[16][17]。对已自研完整栈的 Minis-Agent，整体迁移 ADK 不划算，但值得借鉴两点：event 时间戳与 id 始终序列化（ADK v1.0.0 的 bug fix 之一正是「always serialize Event timestamp and id」[16]），以及「long-running tool 返回后继续可恢复 invocation」的恢复语义——对应仓库 `AgentRunRecoveryCoordinator` 的 completed/reattach/interrupted 三态对账。

AutoGen 侧公开资料主要是「组聊历史增长 → 摘要压缩 / 选择性传递 / 终止条件优化，v0.4 增强 checkpoint 恢复」这类概述，未确认其有统一的前缀缓存或断点抽象 [B4]；SWE-agent 则有显式 `CacheControlHistoryProcessor`（对最近 n 条 user 消息打 cache_control，默认 n=2）[12]，可作为仓库断点规划「历史段断一点」的参考实现。Manus 公开实践的核心四条——前缀稳定、确定性序列化、可恢复压缩、todo 末位置换——已被仓库设计文档完整吸收 [B2][R4]。

## 六、反面案例与失败模式清单

失败模式的共同根因只有两个：「改了前缀」和「把不确定的东西写成了确定」。下面逐条给出可复现的注入形态与仓库对应状态。

表3：关键失败模式、实测证据与仓库防御状态

| 失败模式 | 证据 | 仓库现状 | 待补 |
|---|---|---|---|
| 每 step 滑窗致 cache_write 爆炸 | 4 轮 /177 step /59 分钟会话 $77.3，83%（$64.8）为 cache_write；step 7 起 #stub 每步+1、lastStubIdx 每步+2，cache_read 卡死、write 涨到约 12 万/step [B1] | `ObservationMasker` 幂等、只改文本；planner 验对 | 无 177-step 真实回放曲线；stub 单调性未在长回放度量 |
| 裁剪旧上下文反而更贵 | BrowseComp-Plus 前 100 题、只留 12 轮 = 基线 1.85×；KV read 占成本 82.4% [4][B3] | `docs` 明确「消息永不删除」[R4] | ROI 未计入 `invalidated_tokens` |
| 压缩把「未确认」写成「已完成」 | 摘要倾向流畅完成态叙述；失败 exit code 被洗掉 [R2][R4] | `ConstraintPin` + failed_attempts 锚点 + COW 回滚 | 摘要 schema 中「状态枚举」未做机器校验 |
| stub 决策非单调破坏前缀 | SWE-agent 官方承认默认破缓存，`polling` 缓解 [12] | `CompactionBoundaryPlanner.verifyPairing` 10,000 次 0 撕裂 [R3] | stub 集合需持久化为「只增不减」的 bitmask |
| 系统提示 / 工具 schema 中途重排 | 改一字符即整段失效 [1]；Claude Code 切模型（opusplan 进/出计划模式）即模型切换、缓存失效 [B5] | `PrefixStability` name 排序 + FNV + volatile 扫描 + 首个差异位 [R3] | 模型切换只记事件，未强制 `kvNamespaceId` 变化 |
| token 估算误差 | 纯文本计数普遍低估 5%–15%，JSON 转义与 role 包装额外计费 [R2] | `ContextSizeMeter` 用 usage 回校 | 无本地 tokenizer 对拍的 underestimate rate 指标 |
| 流中断 usage 缺失 | 超大上下文区间出现缓存字段整体缺失 [R2]；`finish_reason=length` 产半截 tool_use | `CacheHitLedger` 记 `cache-not-reported`，不记 0 [R4] | 中断轮次应标 `usage_missing` 而非参与滚动均值 |
| 截图 / 无障碍树撑爆 | 单图约 `w*h/750` token，超原生分辨率先降采样后封顶 [9]；a11y 树每步全量重发 | `imageTokens`、`ContextLedger` images 段 | 无同图去重、无 a11y 树差分、无真机复算 |
| 并发请求都不命中 | 缓存条目需首响应开始后才可用 [1] | 未建模 | 子 Agent / 并行工具需串行预热首发 |
| 服务端 `truncation:auto` 静默删历史 | Responses API 到上限即开始删旧消息 [10] | 未接入 | 接入时须关闭 auto 或视为硬失败 |

177-step 案例值得展开，因为它给出了「缓存失效代价」的量级直觉：cache_write 单价约为 cache_read 的 12.5 倍，一旦从 step 7 起前缀每步移动一格，后 50 余步每步都在为「窗口又挪了一格」付费，单步 write 从数百 token 涨到约 12 万 [B1]。该复盘给出的共识与本报告一致：分层渐进、成本严格递增（字符串截断 → placeholder → LLM 摘要）、增量摘要优于全量、stub 决策只大跳不滑窗，且 `cache_edits` 类服务端方案天然满足单调性 [B1]。对 Minis-Agent 的直接行动项：把 `ObservationMasker` 的「哪些 occurrence 被 stub」从每轮重算改为持久化单调 bitmask（segmentId → STUB 只增不减），并在长回放 eval 中断言 `cache_write` 曲线不出现「阶梯式抬升」。

## 七、端侧与移动端特殊约束

端侧约束把「云端省 token」的问题改写成「省上行字节 + 省电量 + 抗进程死亡」。模型在云端，KV 不在本地，因此本地真正可控的是三样东西：每轮实际上传的字节数、序列化与 tokenize 的 CPU、Room/文件 I/O 次数。

### 上行流量与弱网

每轮重发 system + tools + 全量历史是上行主体；cache_read 在计费上便宜，但**仍要上传**（Anthropic/OpenAI 的 prompt cache 是服务端按前缀比对，客户端照样发送完整 prompt）。这一点常被误解为「命中就不传」——实际命中只省 prefill 算力与费用，不省上行字节 [1][2]。真正省上行的只有三条路：服务端会话 id（`previous_response_id` / `conversationId`，只发 delta）[10][11]、服务端 context editing（字节不变但 KV 变小，仍不省上行）、以及客户端只发「冻结前缀引用 + 增量」的自定义协议（provider 不支持，需自建代理，成本高）。弱网下的务实做法：把「前台交互轮」与「后台长任务 step」分流，后台 step 用服务端会话 + delta，前台轮用完整前缀保缓存；弱网（NetworkCallback 判定 LTE/丢包高）时自动抬高 `polling` 与 stub 阈值，宁可多留一轮也别触发整段 re-prefill。

### 电量、进程死亡与 Room I/O

电量瓶颈在「每步一次 HTTPS 短连接 + 一次 JSON 序列化 + 一次 Room 写」。建议：压缩账本与 token 账本批量写（每 N 步或每次 run 结束 flush 一次），NDJSON 事件先追加内存、按 1,000 条或 2 秒轮转落盘；`onTrimMemory(TRIM_MEMORY_RUNNING_LOW)` 先清预览 LRU 与前缀 token id 数组、保留 sha256 用于判定失效；大结果一律流式写盘，禁止整块 `String(bytes)` 进堆 [R2]。进程死亡恢复的正确顺序是「快照先落盘，再替换内存上下文」，恢复时按快照边界把增量精确接回，且恢复从不自动重放工具、半截助手回复不拼进历史——仓库恢复协调器已实现这三态对账，建议把 `ContextTokenAccount` / `PrefixChainVerifier` 也纳入检查点，否则重启后命中率基线断裂、无法判定是前缀坏了还是记账断了。

Room 的隐性成本在「每轮更新 usage 行 + 每步更新 message parts_json」带来的写放大与 WAL 增长。建议 usage 走独立小表、按 run 聚合后一次写；transcript 分块写（仓库已有分块存储设计），压缩只写 marker 行不重写历史行。

### 多模态：截图与无障碍树

Claude 图像计费为约 `width × height / 750` token，多数模型原生上限长边 1,568 px（约 1,568 token），Opus 4.7 提升到长边 2,576 px（约 4,784 token，可达前者约 3 倍）；超限先等比降采样并按 28 px 补齐，坐标需按缩放比回算；API 请求体上限 32 MB，多图建议走 Files API 用 file_id 引用 [9]。

![超过原生分辨率后先降采样，单图 token 封顶约 1568](/data/workspace/dr:context-engineering-final/fig_1.png)
*图1：超过原生分辨率后先降采样，单图 token 封顶约 1568。数据来源：Anthropic Vision 文档 [9]*

从图里读出的结论是：1080×2400 的手机截图若不降采样，理论 token 约 3,456，是降采样后的 2.2 倍；而连续 20 步每步都带一张未去重截图，就等于每轮多背约 3,400 token 的可变内容——它位于前缀之后，既吃 prefill 又让后方缓存无法复用。正确形态是：截图先降采样到模型原生长边、按 UI 关注区域裁剪、同一张图全会话只序列化一次（`image_ref(anchor)` 占位，真图留 L3，需要时作为最新 tail 重发）、base64 绝不同时出现在摘要与消息体；无障碍树则做「与上一帧的差分」：只发变更节点的 `resource-id / text / bounds / clickable / checked` 元组，未变节点发 `unchanged:n` 计数，并把树的结构化字段放在截图之后的可变区。注意 a11y 差分本身会改变字节，因此差分基准帧必须冻结、且差分结果只追加不回改。仓库目前只有 `imageTokens`/`audioTokens`（32 token/s）估算，验收材料明确「真机 ffprobe 复算与 4K 图入账未跑」[R3]，这是 P1 的硬缺口。

### 长任务与模型切换

数百轮任务的历史增长是单调的，唯一可持续形态是「冻结前缀 + 服务端编辑/单调 stub + 增量摘要 + 锚点」。模型切换（用户手选、opusplan 式计划模式切档、量化档变化）必然使整个前缀缓存失效，Claude Code 官方把「进出计划模式时的 Opus↔Sonnet 切换」明确列为模型切换型缓存失效 [B5]。建议：模型切换前主动 flush 账本、写 `MODEL_SWITCH` 边界事件、重置 `kvNamespaceId`、并把「切换导致的预期 cache_write」计入 UI 提示，避免用户误以为是 bug；切换后首轮不参与命中率滚动均值。

## 七、与本仓库现状的差距对照

总体判断：仓库在「客户端侧上下文工程」上已覆盖主流开源框架的全部关键机制且多数有注入测试，差距已从「有没有」转为「是否真正生效于 wire / 是否接了服务端能力 / 是否有真实规模数据」。下表逐项对照，分「已对齐」「部分实现」「缺失」三档。

表4：与上游顶尖做法逐项差距对照（仓库证据见 [R1]–[R4] 与源码核对）

| 能力 | 上游参照 | 仓库状态 | 差距性质 |
|---|---|---|---|
| 前缀字节稳定 + 指纹 + 首个差异位 | Manus 确定性序列化 [B2] | 已对齐：`PrefixStability` + 20 轮链 | 无 |
| 工具按名排序、volatile 后置 | Claude Code 分层缓存 [B5] | 已对齐 | 无 |
| 断点规划（对齐、≤4、volatile 拒绝） | Anthropic `cache_control` [1] | 部分：仅诊断，未写 wire | 生效缺口（P0） |
| 按模型最小可缓存长度查表 | Opus 4.5 需 4,096 [1] | 缺失：硬编码 1,024 | 正确性缺口（P0） |
| 服务端缓存编辑（不清客户端字节） | `clear_tool_uses_20250919` [3] | 缺失 | 能力缺口（P0） |
| 命中率分列账本 + 低命中诊断 | DeepSeek hit/miss 分字段 | 已对齐：`ContextTokenAccount` 三路 NDJSON | 缺 usage_missing 单列（P1） |
| 压缩触发按 reserve 而非百分比 | Claude Code 有效窗口−13K [B1] | 已对齐且更细（含 maxOutput） | 无 |
| 压缩边界不撕裂 tool 对 + COW 回滚 | OpenHands Condensation [13] | 已对齐，10,000 次注入 | 无 |
| 约束逐字重注入 | Context Rot 外置 checklist [R4] | 已对齐：`ConstraintPin` | 缺摘要状态枚举校验（P1） |
| 增量摘要 | 社区共识「活摘要 + 合并增量」[B1] | 缺失：每轮全量摘要 | 成本缺口（P1） |
| 观察遮蔽幂等 + ROI 门槛 | SWE-agent `polling` [12] | 部分：幂等有，单调 bitmask 无 | 失败模式缺口（P0） |
| 工具结果落盘 + 冻结预览 + 回取 | Manus 可恢复压缩 [B2] | 已对齐（`ContextOffload`/`FrozenPreview`） | 缺回取 offset/limit 经济性度量（P1） |
| 沙箱 repo map（符号索引替代全文） | Aider `--map-tokens` [14] | 缺失 | 增量能力（P2） |
| 常量工具集 + 运行时拒绝代替删工具 | Manus logits mask [B2] | 部分：排序有，动态收敛未定义 | 设计缺口（P1） |
| 服务端托管会话 state | Responses `previous_response_id` / Conversations [10][11] | 缺失 | 通道缺口（P2） |
| 分层记忆（Block/File/Archival）+ 模型自分页 | Letta [15] | 部分：Files/Archival 语义有，分页工具无 | 能力缺口（P1） |
| Kotlin 原生框架参照 | ADK for Kotlin v1.0.0 [16][17] | 未采用（自研栈） | 仅借鉴恢复语义 |
| 多模态降采样 / 同图去重 / a11y 差分 | Claude Vision 计费 [9] | 部分：仅 token 估算 | 真机与算法缺口（P1） |
| 真实模型任务集 A/B | — | 缺失：仅 30×3×2 合成负载 | 证据缺口（P0，验收前置） |
| 跨会话串味压测、低 RAM/Doze | — | 缺失（材料已登记） | 验证缺口（P1） |
| 并发首发预热 | Anthropic 并发缓存不可用 [1] | 缺失 | 小改大收益（P1） |

三处最值得警惕的「看起来有、实际没有」：一是断点规划器有 9 个单测、每轮打诊断行，但 provider 从未收到 `cache_control`，命中率提升为 0 [R3]；二是 `ObservationMasker` 的「幂等」指不重复改写已是占位符的文本，不等于「stub 集合跨 step 单调」——后者才是 177-step 案例的杀手 [B1][12]；三是 17 维平均分 9.01 中，第 14 维 9.1 只代表「合成负载的度量能力」，材料自己也写明不代表真实任务集达标 [R3]，对外汇报时需连同这句限定一起给出。

另需修正旧调研中两处已可升级为 A 级的表述：旧报告称 Anthropic 断点数/最小块/TTL「未能直连官方核验」[R1][R2]，现已有官方文档确认「≤4 断点、最小长度按模型 512–4,096、默认 5 分钟可选 1 小时、短于最小值静默不缓存」[1]；旧报告称 OpenAI「无断点 API、自动缓存」[R2]，对旧模型成立，但 GPT-5.6+ / Responses 已支持显式 `prompt_cache_breakpoint` 与 `prompt_cache_options.ttl` [2]，接入分支需按模型代际区分。

## 八、可落地改进清单（P0 / P1 / P2）

每项给出「解决什么 → 大致实现思路 → 验证方式」。验证一律要求可复现：注入、矩阵或录制回放，不接受人工观察。

### P0：上线前必须闭环

P0-1 断点真正写入 wire 并按模型查最小长度。解决「规划器零收益」与「Opus 4.5 类 4,096 门槛静默不缓存」[1][3]。思路：`ProviderCapabilities.minCacheableTokens(model)` 表驱动；Anthropic 适配器在 system 块尾与「冻结历史段尾」各打一个 `cache_control:{type:"ephemeral"}`，tail 内禁打；OpenAI 旧模型分支只记账不打点，GPT-5.6+ 分支才发 `prompt_cache_breakpoint`；开关按 provider + 模型灰度。验证：golden session 录制开关前后请求字节与 usage，断言 `cache_control` 位置跨 20 轮不变、`breakpoint_in_tail=false`、20 轮后 `cache_read_input_tokens>0` 且 `cache_creation` 只在首轮非零；矩阵覆盖 1,024 / 2,048 / 4,096 三档最小长度与「恰好低于阈值」用例。

P0-2 接入服务端 context editing 替代客户端改写。解决「压缩即破缓存」与 177-step write 爆炸 [3][B1]。思路：Anthropic 通道在 `ObservationMasker` 判定要摘旧结果时，改为发送 `context_management.edits=[{type:"clear_tool_uses_20250919",trigger:{type:"input_tokens",value:…},keep:{type:"tool_uses",value:5}}]`，本地消息数组不动，记 `cache_deleted_input_tokens`；不支持的 provider 回落现有遮蔽路径。验证：mock provider 回放 177 step（4 轮 /59 分钟同构负载），断言 `cache_write` 曲线无阶梯抬升、`cache_read` 不掉到 0、删除数与 keep 一致；beta header 缺失时断言回落而非崩溃。

P0-3 stub 决策持久化为单调 bitmask。解决 SWE-agent 式「每步滑窗」故障 [12]。思路：Room 新增 `ctx_stub_decision(session_id, segment_id, state)`，`STUB` 只增不减；`ObservationMasker.plan()` 先读 bitmask，已 stub 的直接复用同一占位符字节（含同一 anchor 与省略计数），新 stub 批量提交（polling≥5 步推进一次）。验证：注入 177 step + 每步窗口+1，断言 `stub_set(t+1) ⊇ stub_set(t)`、`cache_write` 峰值 ≤ 首轮 write ×1.2、占位符字节 20 轮全等；并发两次 plan 断言无回退。

P0-4 真实模型任务集 A/B（替换合成 A/B 的决策地位）。解决「9.1 分只代表度量能力」[R3]。思路：固定 30 个覆盖沙箱/浏览器/多模态/长记忆的任务，臂 A=现策略（客户端遮蔽+落盘），臂 B=P0-1+P0-2+单调 stub，按 sessionId 哈希分组、每组 ×3；录制 provider 响应用于离线重放，在线跑真实调用记 `ContextTokenAccount`。验证：报告 `billed` 降幅、`prefill` 降幅、`cache_hit_rate`、成功率、p50/p95 TTFT、轮数；门槛建议 `billed` 降 ≥30% 且成功率下降 ≤2pp，样本不足时只报置信区间。

P0-5 长回放 cache_write 曲线进 CI。解决「失败模式只有文字、没有回归」[B1]。思路：`evals` 新增 `longrun-cache-curve` 回放器，注入 prefix 漂移、工具重排、模型切换、usage 缺失四类故障各一组，输出每步 `cache_read/cache_write/invalidated_tokens` JSONL。验证：CI 断言无连续 3 步 `cache_write>0.5×cacheable`、无 `prefix_changed` 未告警、usage 缺失轮不计入滚动均值。

### P1：第一个迭代内完成

P1-1 多模态三件套：降采样到模型原生长边（Claude 多数模型 1,568、Opus 4.7 可 2,576，按 profile 查表 [9]）+ 关注区裁剪 + 同图 `sha256 → image_ref` 全会话只序列化一次；无障碍树改为「冻结基准帧 + 变更节点差分 + unchanged 计数」。验证：Android 13 真机采 20 帧截图 + a11y 树，断言同图序列化次数=1、单图估算 token ≤ 可用预算 10%、差分帧 token 降幅 ≥70%、坐标回算误差 ≤1 px；用法务/中文界面样本复算 `w*h/750` 与 `imageTokens` 误差 ≤10%。

P1-2 ROI 计入缓存失效成本。思路：`CacheHitLedger` 暴露 `invalidatedTokensIfRewrite(segmentRange)`，`ObservationMasker` / `CompactionGuard` 的 ROI 判据改为 `(T−S)×R > F×r + C`，F=0 时走激进档。验证：构造 T=3K/S=0.5K/F=40K 的用例，断言旧启发式会裁、新判据拒绝并记 `skipped_reason=cache_invalidation_exceeds_saving`；10,000 组随机参数断言决策单调。

P1-3 增量摘要 + 状态枚举机器校验。思路：摘要 schema 固定字段（目标原文 / 已完成 / 未完成 / 失败含 exit code / 关键路径 / 待验证 / 约束 id 列表 / `coveredUpToSegmentId`），新摘要只合并增量段；每条目带 `status: pending|in_progress|done|failed`，禁止模型把 pending 写成 done，`ConstraintPin.reconcile` 后加 `SummarySchemaVerifier`。验证：1,000 次对抗摘要（诱导把失败写成功、把未确认写完成），断言状态回退数=0、约束 id 覆盖=100%、失败条数不减少；递归摘要两轮后锚点可解析率=1.0。

P1-4 模型 / 会话切换显式失效。思路：`kvNamespaceId = hash(provider, modelId, reasoning, sessionId)`，变化时强制首轮 `cache_read=0` 并写 `MODEL_SWITCH`/`SESSION_SWITCH` 事件，UI 提示「切换模型将重新预热上下文」。验证：交错双会话 10,000 次切换串味=0； opusplan 式同会话切档回放断言事件与账本一致。

P1-5 并发首发串行预热 + usage 缺失单列。思路：并行子 Agent / 多工具首发生效前排队等待首响应开始；`ContextTokenAccount` 增 `usage_missing` 计数与 `turn_status=interrupted`，中断轮不进滚动均值、不触发低命中告警误报。验证：8 路并发首轮断言仅 1 路 `cache_write>0`；伪造无 usage / 半截 SSE 各 100 例，分类准确率 ≥0.95。

P1-6 Room 写放大与内存治理。思路：usage 按 run 聚合一次写、transcript 分块、事件 NDJSON 1,000 条轮转；`onTrimMemory` 依次清预览 LRU→前缀 token id 数组（保留 sha256）；blob LRU 清理前检查 pinned 引用，沙箱重启后回取返回明确 `stale` 而非空串。验证：200 轮 device-soak（API 33，2 GB 档）断言 peak heap <256 MB、OOM=0、WAL 大小有上界、stale 率可观测。

P1-7 模型自分页工具与只读去重。思路：注册恒定工具 `ctx_read(anchor, offset, limit)` / `ctx_pin(anchor)`；只读命令 fingerprint 含 `tool+cwd+sandbox_image_id+env`，命中回短指针标 `replayed=true`，写操作禁止去重。验证：同只读调用 3 次沙箱实执=1、写操作去重拒绝=3、不同 cwd 不误命中；锚点解析率=1.0、孤儿锚点=0。

P1-8 跨会话串味与低 RAM/Doze 注入。验证：双会话交错 20 轮 + 10,000 次切换串味=0；Doze 与 `TRIM_MEMORY_RUNNING_LOW` 注入后检查点恢复，`rollbackDiff=0`、恢复不重放工具。

### P2：架构演进与调参

P2-1 服务端托管会话通道（Responses `previous_response_id` / Conversations API）。解决弱网上行与进程死亡重建 [10][11]。思路：新增 `ServerSessionTransport`，本地 Room 仍为 source of truth，仅当同 provider 连续 N 轮且本地校验通过时改发 delta；显式关闭 `truncation:auto`，服务端删历史视为硬失败并回落全量；`ContextTokenAccount` 记 `transport` 维度。验证：录制回放对比 full/delta/server_session 三通道的上行字节、TTFT、恢复后一致性；弱网模拟（高丢包 / 2G）下 delta 通道成功率不低于 full。未确认项：各 provider 对 delta + function_call 输出的兼容细节需实测，公开文档未覆盖端侧 Agent 的长任务场景。

P2-2 沙箱 repo map（Aider 式）。思路：tree-sitter/Kotlin PSI 抽符号签名 + 依赖图排序，按 `--map-tokens` 等价预算（默认 1k，随对话状态伸缩）注入可变区，模型按需 `read_file` [14]。验证：在仓库自身 3 个规模档（<100 / 100–1,000 / >1,000 文件）上比较「repo map vs `ls -R` 全文」的首轮 token 与任务成功率。

P2-3 按 ROI 的批量裁剪参数自动调参。思路：用 P0-4 的回放数据拟合 `keepLast`、`polling`、`minSavedChars`、压缩阈值，按「窗口档 × 任务类型」出配置表而非全局常量。验证：参数矩阵（3×4×3）在 100 条回放上选优，留出集验证不回退。

P2-4 小型压缩模型端侧化（条件项）。仅当设备内存允许 0.5B–4B 与运行时共存时，把摘要从云端请求改为端侧，使压缩成本 C 只剩本地耗时；否则维持「规则式压缩 + 主模型摘要兜底」。验证：真机测压缩延迟 P95 与主模型共存时的 OOM 率，若 P95>800 ms 或触发 trim 则否决。

P2-5 可选参照 ADK for Kotlin 的恢复与 event 序列化语义 [16][17]，不迁移主栈，只对齐「event id/timestamp 必序列化、long-running tool 返回后可恢复 invocation」两条，降低与生态工具的摩擦。

## 九、验证矩阵与验收判据汇总

把上述清单收敛成一张可进 CI 的矩阵，避免每项各自为政。所有阈值都是「建议起点」，须用 P0-4 的真实数据校准后才写死。

表5：建议验收矩阵（注入 / 矩阵 / 回放三类）

| 类别 | 用例 | 断言 | 落点 |
|---|---|---|---|
| 前缀 | 20 轮 + 进程重启重放 | `prefix_hash_equal_20_rounds`、首个差异位=-1 | unit + evals |
| 断点 | 1,000 随机段列表 × 3 种最小长度 | ≤4、不在 tail、段长达标、`tokensBefore` 递增 | unit |
| 长任务 | 177-step 回放 × 4 类故障注入 | cache_write 无阶梯抬升、stub 单调、低命中告警召回 1.0 | evals |
| 压缩 | 10,000 随机边界 + 1,000 点杀 | 配对完整=1.0、`rollbackDiff=0` | unit |
| 摘要 | 1,000 次对抗摘要 | 约束覆盖=100%、状态回退=0、失败条数不减 | evals |
| 编码 | 100,000 次随机 UTF-8 分块 | 无无效码点、无新增 U+FFFD | unit |
| 多模态 | 20 帧真机截图 + a11y 差分 | 同图序列化=1、token 误差≤10%、差分降幅≥70% | device-smoke |
| 资源 | 200 轮 soak，2 GB / API 33 | heap<256 MB、OOM=0、WAL 有界 | device-smoke |
| 隔离 | 双会话交错 10,000 次 | 串味=0、切换首轮 cache_read=0 | unit + device |
| 真实收益 | 30 任务 ×3 ×2 臂真实模型 | billed 降≥30%、成功率降≤2pp | evals（在线） |

判据设计上坚持一条：凡涉及「省钱」的结论必须同时给出 `billed`、`prefill`、成功率三个数，缺一不算达标；凡涉及「缓存」的结论必须在同一回放里给出 cache_read/write 曲线而非只给平均值——177-step 案例的教训正是平均值看起来健康、曲线从 step 7 起一路爆炸 [B1]。

## 十、结论与证据边界

对 Minis-Agent 而言，上下文工程已经过了「补机制」阶段，进入「让机制真正作用于 wire、并把服务端新能力接进来」的阶段。最高杠杆的三件事按序是：把 `CacheBreakpointPlanner` 从诊断升级为真实请求头并按模型查最小长度；用 Anthropic `clear_tool_uses` 服务端编辑 + 单调 stub bitmask 替代客户端每步改写，从根上消掉 cache_write 阶梯；用真实模型任务集 A/B 替换合成 A/B，作为所有阈值的主人。其后才是多模态差分、增量摘要、服务端会话通道与 repo map。

需要明确标注的不确定性：① Anthropic context editing 为 beta，字段与默认阈值可能调整，接入前须以 `context-management-2025-06-27` 当期文档复核 [3]；② OpenAI 显式断点与 TTL 仅适用于 GPT-5.6+ / Responses 一代，旧模型仍是自动前缀缓存 [2]；③ Claude Code 的 13K/20K 缓冲、microCompact 分支细节来自开源社区对未开源客户端的拆解（B 级），方向可信、数值不可作验收基线 [B1]；④ Cache Engineering 论文的 82.4% 与 1.85× 来自二次解读，原论文口径为特定模型与基准，不代表所有 Agent 的成本形状 [4][B3]；⑤ AutoGen 的前缀缓存能力公开资料不足以确认，报告未假设其存在 [B4]；⑥ 端侧服务端会话（delta 传输）与 a11y 差分的收益缺少公开实测，本报告给出的均为待验证的工程判断。

最后一条原则值得写进团队约定：**省 token 与省缓存是两笔账，优化目标应是「单位成功任务的总计费 + 上行字节」，而不是「上下文更短」**。BrowseComp-Plus 的 1.85× 与 177-step 的 $64.8 cache_write 是同一条规律的两个侧面 [4][B1]。

## 引用来源

[1] https://platform.claude.com/docs/it/build-with-claude/prompt-caching?_bhlid=80116cbeb7daa3ea4659c6318d053c08653cf864
> "La lunghezza minima del prompt memorizzabile nella cache è: 512 token per Claude Fable 5… 4.096 token per Claude Opus 4.6 e Claude Opus 4.5… 1.024 token per Claude Opus 4.8, Claude Sonnet 5…"

[2] https://developers.openai.ac.cn/cookbook/examples/prompt_caching_201
> "要显式指定边界,请在开发者消息的 input_text 块上添加 prompt_cache_breakpoint: { "mode": "explicit" }。……通过 prompt_cache_options.ttl 选择缓存的最短有效期。值 "30m"(默认) 30 分钟 未缓存输入 Token 费率的 1.25 倍"

[3] https://platform.claude.com/docs/zh-CN/build-with-claude/context-editing
> "trigger 100,000 个输入令牌 定义上下文编辑策略何时激活……keep 3 次工具使用 定义清除发生后要保留多少个最近的工具使用/结果对。"

[4] https://developer.cloud.tencent.com/article/2800275
> "把上下文裁剪到「只保留最近 12 轮工具响应」，总推理成本是完整上下文基线的 1.85 倍。……KV cache 的读取占了 API 总成本的 82.4%。"

[5] https://academy.claude.com/zh-CN/courses/building-with-the-claude-api/prompt-caching-in-action
> "缓存极其敏感——即使在您的工具或系统提示中更改单个字符,也会使该组件的整个缓存失效。"

[6] https://news.qq.com/rain/a/20260608A07HSX00
> "一个 4 轮、177 step、59 分钟的会话,烧了 $77.3,其中 83%($64.8)全是 cache_write……stub 决策必须单调推进——只能大跳,不能滑窗。"

[7] https://platform.openai.com/docs/guides/prompt-caching
> "Prompt caching is automatic for eligible models and requires a shared prefix of at least 1,024 tokens."

[8] https://arxiv.org/abs/2312.07104
> "RadixAttention for KV cache reuse … up to 6.4x higher throughput compared to state-of-the-art inference systems"

[9] https://platform.claude.com/docs/en/build-with-claude/vision?utm_campaign=03172026&utm_content=editorial&utm_medium=email&utm_source=aiweekly
> "An image uses approximately width * height / 750 tokens… For other models: 1568 tokens, and at most 1568 pixels on the long edge."

[10] https://platform.openai.com/docs/guides/prompt-caching
> "使用 previous_response_id 时,这些顶层指令不会自动沿用到下一次请求。……请将其放在一条 developer 消息中,并将该消息置于 input 开头。"

[11] https://openai.github.io/openai-agents-js/zh/guides/sessions
> "如果你已经通过 conversationId 或 previousResponseId 使用 OpenAI 服务器管理的状态，通常无需再为同一份对话历史记录使用会话。"

[12] https://swe-agent.com/latest/reference/history_processor_config/
> "Note that using this history processor will break prompt caching (as the history of every query will change every time due to the elided observations). … polling … How many steps to keep between updating the number of observations to keep."

[13] https://docs.openhands.org.cn/sdk/arch/condenser
> "压缩创建: 创建 Condensation 事件,其中包含 forgotten_event_ids 和摘要……历史记录更新: 代理将 Condensation 添加到事件日志并退出步骤"

[14] https://www.aider.chat/docs/repomap.html
> "The token budget is influenced by the --map-tokens switch, which defaults to 1k tokens. Aider adjusts the size of the repo map dynamically based on the state of the chat."

[15] http://docs.letta.com/v1-sdk/memory/context-hierarchy
> "Memory Blocks … Recommended <50k characters … Files … 5MB … Archival Memory … 300 tokens Unlimited"

[16] https://github.com/google/adk-kotlin/releases/tag/v1.0.0
> "ADK for Kotlin 1.0 is generally available… full feature parity with ADK 1.0 Core to Kotlin, Java, and Android developers… on-device memory with AppSearch"

[17] https://adk.wiki/context/compaction/
> "或令牌阈值和事件保留大小(TypeScript/Kotlin/Go)……EventRetentionSize: 5, // 保留的最近原始事件数量。"

[R1] /data/workspace/Minis-Agent/docs/research/context-engineering-top-tier-research.md
> "所有对 Minis-Agent 现状的描述均为「需读源码核实」，本文不声明任何对象已实现。"

[R2] /data/workspace/Minis-Agent/docs/research/context-engineering-token-research.md
> "目标项目现有类的实际行为均需读源码核实，本报告不对其完成度作任何声明。"

[R3] /data/workspace/Minis-Agent/evals/context-engineering-acceptance.md
> "**仅规划与观测，未改写 `streamMessage` 的 wire payload**；避免破坏既有 golden-session 请求哈希"

[R4] /data/workspace/Minis-Agent/docs/context-engineering.md
> "Deleting middle turns to save tokens changes the prefix at the deletion point… That is still true, and it is why no message is ever deleted."

[B1] Claude Code 上下文压缩开源拆解（社区整理，非官方源码）
> "Cached MC 不直接修改消息本身……通过 cache_edits API 告诉 API:'请在缓存中删除这些内容'……消息本身没有变化,Prompt Cache 依然有效"

[B2] https://manus.im/blog/Context-Engineering-for-AI-Agents-Lessons-from-Building-Manus
> "我们的压缩策略始终设计为可恢复的。例如，只要保留URL，网页内容就可以从上下文中移除"

[B3] https://www.saturn.pub/insights/34/article-1711.html
> "一个简单的「工具响应滚动摘除(rolling-drop)」缓存策略,相对传统的阈值触发摘要,平均成本降 27.7%、平均分数提升 1.7 个点"

[B4] https://cloud.tencent.com.cn/developer/techpedia/2683/21461
> "摘要压缩:在对话过程中对早期消息进行摘要总结,减少冗余内容……v0.4 改进:新版本增强了检查点和恢复机制"

[B5] http://code.claude.com/docs/zh-CN/prompt-caching
> "更改权限模式……不会改变系统提示词或工具定义,所以模式更改是缓存安全的。例外是使用 opusplan 模型设置的计划模式……这使得模式切换成为模型切换。"
