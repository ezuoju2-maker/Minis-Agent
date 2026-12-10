# 端侧 AI Agent 的上下文工程：token 节省、压缩、裁剪、缓存与复用，以及可集成进 Android Kotlin 的成熟机制

## 摘要

对 Minis-Agent 这类「模型只决定下一步、命令在 PRoot Ubuntu aarch64 沙箱执行」的 Agent，上下文工程的第一目标不是少发几个 token，而是让每一次 `runAgentLoopBody` 迭代的请求前缀与上一次逐字节相同——KV cache 命中率决定了端侧设备上的首 token 延迟和流量成本，Manus 把它称为生产阶段 Agent 最重要的单一指标[2]。厂商侧机制差异明显：Anthropic 用显式 `cache_control` 断点、5 分钟 TTL、最多 4 个断点；OpenAI 与 Gemini 走自动前缀缓存；DeepSeek 默认开启并把 KV 落到硬盘。端侧 llama.cpp 类运行时同样按块哈希复用前缀，因此「前缀稳定性」在云与端是同一条约束。

压缩必须被建模为**边界事件**而不是原地改写：一旦改写已缓存前缀，该前缀及之后所有块的缓存全部失效；正确做法是压缩产物追加到尾部、旧前缀冻结、事件写进 append-only 账本[2]。裁剪的第一原则是结构完整：`tool_use` 与其 `tool_result` 必须成对存活，否则协议层直接报错。

本报告给出 12 个可在纯 Kotlin/JVM、Android 13、无 root、无后端条件下落地的机制，逐项写明接线点（`ContextPolicy`、`CompactionGuard`、`CompactionLedger`、`PrefixStability`、`CacheHitLedger`、`ToolResultTrim`、`ToolResultLimits`、`DeferredToolBudget`、`ContextWiring`、`InLoopContextPolicy`）与可验证判据；附 14 维对照打分表、30 条可转单测的判据和 11 条反面案例的负向测试形态。目标项目现有类的实际行为均需读源码核实，本报告不对其完成度作任何声明。

## 一、缓存机制全景与「哪些字节不能变」

所有主流供给方的 prompt caching 都是**前缀匹配**：从请求序列化后的第一个 token 开始逐块比对，第一个不同的字节之后全部失效。这不是实现细节而是缓存键的定义——vLLM 的块哈希由「父块哈希 + 本块 token id」递推得到，SGLang 用 radix tree 存前缀并在 LRU 下逐出最久未用的分支[1]。因此 Minis-Agent 需要把「请求字节流」当作一个受版本控制的对象来管理，而不是每次循环重新拼字符串。

### 各供给方参数对照

下表只列与工程决策直接相关的参数。价格随模型与档位频繁调整，表中只写倍率与结构性事实，绝对单价以调用时厂商定价页为准；DeepSeek 与 Gemini 的具体数值来自公开报道，属二手来源，降级为参考而非验收基线。

表1：各家缓存都是前缀匹配，差别在断点控制与最小长度

| 供给方 | 断点方式 | 最小可缓存长度 | TTL | 命中计费 |
|---|---|---|---|---|
| Anthropic | 显式 cache_control，最多 4 个 | 约 1,024–4,096 token（按模型） | 5 分钟，可选 1 小时 | 读约为输入 1/10，写约 1.25× |
| OpenAI | 自动，无断点 API | 1,024 token 起，按 128 对齐 | 服务端管理，不保证 | 命中约 5 折 |
| Gemini | 隐式自动 | 约 2,048–4,096 token（按模型） | 内存；新版 SSD 最长 12 小时 | 命中约 1 折，二手来源 |
| DeepSeek | 默认开启，无需声明 | 无显式最小长度要求 | 长窗，二手来源称跨日 | hit 与 miss 分别计量 |
| vLLM / SGLang / llama.cpp | 块级自动（APC / RadixAttention） | 一个 block（常见 16 token） | 受显存/内存 LRU 约束 | 省 prefill 算力 |

Anthropic 的关键约束是断点数量与顺序：断点标记本身也是请求字节的一部分，移动一个断点等于从该位置起全量重写。OpenAI 的 128-token 对齐意味着「动态追加几个字符」经常刚好跨过边界导致该块及之后未命中，工程上应让可变段整体落在 128 的倍数边界之后。Gemini 的尾部重计算机制（新增不足约 2,050 token 时回读上一轮尾部）说明「每轮只加几百 token」的 Agent 循环在部分供给方上天然吃亏，批量回灌比逐条回灌更划算[6]。DeepSeek 的用量字段 `prompt_cache_hit_tokens` / `prompt_cache_miss_tokens` 是端侧 `CacheHitLedger` 应直接对齐的字段命名[7]（二手来源，字段名以其 API 文档为准）。

### 一次 run 内哪些字节不能变

按从前往后的顺序，以下区域在一次 run（乃至跨 run 的同会话）内必须逐字节冻结：

1. system prompt 全文，包括其中的安全约束、输出格式说明、示例；
2. 工具定义数组：name、description、input schema 的**内容与顺序**；
3. 工具定义的序列化格式（JSON 缩进、key 顺序、是否含 `strict` 字段）；
4. 已提交的历史消息，包括旧 `tool_result` 的文本、被裁剪后替换成的占位符文本；
5. 模型供给方与模型 ID 本身（KV cache 不跨模型共享，换模型等于清零）；
6. 任何 cache 断点之前的所有内容，含断点标记自身。

可变区只有 tail：本轮新增的 assistant 决策、本轮 tool_use/tool_result、本轮用户消息。Manus 的原话是「避免修改之前的操作或观察，确保你的序列化是确定性的」，并且它选择用 logits mask 限制工具可用性，而不是动态增删工具列表[2]——这正是「工具定义重排为何整段失效」的答案：工具数组通常位于 system 之后、历史之前，重排会从数组第一个元素起改变字节，使后面全部块哈希变化，命中率直接归零。Minis-Agent 已有 `PrefixStability.stableOrder(agentTools)` 这一方向是对的（需读源码核实其是否也稳定了 schema 序列化与描述文本），建议把它升级为「冻结 + 哈希 + 违规抛错」而非仅排序。

### 断点放哪里

断点应放在「长且不变」的块末尾，且永远不放在可变 tail 内。对 Minis-Agent 推荐两段式：断点 A 放在 system prompt + 工具定义之后（通常最大且最稳定）；断点 B（可选）放在已完成的历史前缀之后、当前轮之前。若历史会被压缩或裁剪，则不要给历史打断点，只保留 A——否则每次压缩都会重写 B 及其后全部内容，等于白付写入费。断点数上限 4 是硬约束，实际建议 ≤2。

### 如何度量命中率

命中率必须按「可命中 token / 可缓存前缀 token」计算，而不是按总输入 token： `hit_rate = cache_read_input_tokens / max(1, cacheable_prefix_tokens)`。端侧 llama.cpp 没有计费字段，改为记录 `n_prompt_tokens_used_cache / n_prompt_tokens`（llama.cpp 的评估返回里含缓存复用 token 数），语义等价。`CacheHitLedger.record()` 应逐次记录 call_id、turn、model_id、prefix_sha256、cacheable_tokens、hit_tokens、miss_tokens、breakpoint_count、wall_ms_to_first_token，并按滚动中位数做异常检测：连续 2 次 hit_rate 比近 20 次中位数低 20 个百分点以上，且 prefix_sha256 与上一次相同，则判定为服务端逐出或断点漂移，而不是前缀被破坏；若 prefix_sha256 不同，则直接定位到第一个变化的段（逐段哈希比对）。公开案例中就出现过上下文 40 万–50 万 token 区间未命中率升至 64.5%、且缓存字段整体缺失的情况[6]（二手来源），说明「字段缺失」也必须作为一种异常态记录，不能当作 0 命中静默吞掉。

## 二、压缩：边界事件、可恢复锚点与不破坏前缀

压缩的正确抽象是「在追加式日志上打一个检查点」，而不是「把数组改短」。原因有三：改写历史会破坏前缀缓存；摘要本身会丢约束；压缩失败需要回滚。Manus 的做法是把文件系统当终极上下文——网页内容可删但 URL 必须留、文档正文可删但沙箱内路径必须留，并称其压缩策略「始终设计为可恢复的」；同时通过反复重写 todo/agenda 把全局目标复述到上下文末尾，抵消长上下文中部注意力衰减[2]。Liu 等人的 "Lost in the Middle" 实证了这种 U 型曲线：关键信息放在开头或结尾表现最好，落在长上下文中部时显著退化，即便模型标称支持长上下文[4]。

### Claude Code 的 auto-compact 边界

Claude Code 的自动压缩是在达到窗口阈值时把此前对话整理成摘要、带摘要继续，并保留最近的工具结果原文；阈值是可配置的相对窗口比例，近期版本对 1M 窗口默认在远低于窗口上限处触发以压低长会话成本[8]（二手报道，具体阈值版本号会变，不作验收基线）。可借鉴的是**结构**而非数值：压缩输入 = 旧摘要（若有）+ 被逐出的中段历史；压缩输出 = 新摘要；压缩后上下文 = 冻结前缀 + 新摘要 + 最近 N 轮原文 + 锚点清单。压缩产出作为一个新的不可变块追加，旧块仍在磁盘账本里，缓存前缀不动。

### LangGraph / LlamaIndex 的摘要节点

LangGraph 的 summarization 与 trim 是两套独立机制：trim 按 token 数从头部或尾部裁剪并支持 `start_on` / `end_on` 指定「只能在这些消息类型边界处切」，正是防止拆散 tool_use/tool_result 的现成语义；summarization 保留最近若干条消息不参与摘要，只摘要更老的部分。LlamaIndex 的 token 限制器同理采用「近期新鲜度 + 长期摘要」双层。对 Kotlin 的启示是：裁剪与摘要必须分成两个独立 Pass，先做结构安全裁剪，再对裁剪出的中段做摘要，最后做预算装配；三者混在一个函数里是绝大多数配对错乱的来源。

### 递归摘要与结构化摘要的取舍

递归摘要（对上一版摘要再摘要）实现简单、token 省得多，但误差累积且会把「失败」洗成「成功」——模型天生倾向写流畅的完成态叙述。结构化摘要用固定字段模板（目标、已完成、未完成、失败及错误码、关键路径、待验证项、约束清单），可机器校验、可差量比对、可防约束丢失，代价是摘要本身多花约 100–300 token。Minis-Agent 应选结构化摘要：它让 `anchor_retention_rate` 变成可计算指标，而不是靠模型自觉。Anthropic 的 contextual retrieval 思路可迁移到摘要条目上：每条摘要写入时附上「来源 turn 范围 + 来源 tool_call_id + 沙箱路径」，检索回灌时模型能看到出处，避免摘要变成无根断言[2]。

### 压缩失败回滚与约束丢失

压缩请求本身也可能失败（超时、输出被截断、模型把安全约束写丢）。策略是三态账本：`PENDING → COMMITTED / ABORTED`，只有 `COMMITTED` 才切换 active summary 指针；`ABORTED` 时继续用旧上下文并降级为纯裁剪。压缩后必须做锚点校验：用户原始目标（逐字）、安全约束列表（逐条 id）、当前工作目录与沙箱路径、未完成的 tool_use id、最近 5 次失败的错误码，全部要求 100% 出现在新上下文或锚点清单中，缺一即判压缩失败并回滚。反面案例在真实 Agent 中很常见：摘要把「`apt install` 失败 exit 100」写成「依赖已安装」，下一轮模型直接编译，浪费整轮预算。

## 三、裁剪与预算：分层、配对与 reserve

裁剪的目标不是「删得越多越好」，而是在固定预算内最大化「可行动信息密度」，并且任何裁剪都不能改变协议合法性或已缓存前缀。Minis-Agent 的上下文来源有三类且体积分布极偏：工具定义（小、恒定）、对话历史（中、单调增长）、工具结果（大、长尾，一次 `cat` 或 `browser` 抓取可到数万 token）。因此裁剪的重心必须放在工具结果上，历史裁剪只做兜底。

### 工具结果三层存储

推荐三层：L0 完整结果落盘到 `files/context/tool_results/<sha256>.txt`（PRoot 沙箱外、App 私有目录内，避免沙箱重建丢失），L1 冻结预览（≤2,048 字符，含头尾各一段 + 行数/字节数/是否截断标记 + 回取句柄 `result_id`），L2 检索索引（按行分块 + 关键词/正则索引，模型通过 `read_tool_result(result_id, offset, limit)` 或 `search_tool_result(result_id, pattern)` 按需回取）。Manus 的「文件系统即上下文、压缩必须可恢复」就是这一层的上游思想[2]。对命令类结果，预览应优先保留 stderr 尾部与 exit code，而不是 stdout 头部——错误才是模型下一步决策的依据。对浏览器结果，保留 URL、标题、状态码与正文前 1,000 字符，正文全文落盘。

`ToolResultTrim.trim()` 与 `ToolResultLimits` 的职责建议切分：Limits 只提供按工具类型与结果类别的上限表（命令 stdout、stderr、文件读取、浏览器正文、图片 base64 各有独立上限），Trim 负责生成三层结构与回取句柄。超限结果必须「溢写」而非截断丢弃，`oversize_result_spill_to_disk=true` 应成为硬断言。

### 历史裁剪的锚点策略

历史裁剪顺序（从先删到后删）：已完成且已有摘要覆盖的旧轮次 → 重复成功的同类命令轮次（保留首次）→ 旧工具结果改为 L1 预览 → 旧 assistant 思考改为一行决策记录。永不删除：system 与工具定义、用户原始目标原文、安全约束、当前未完成的 tool_use 及其配套 tool_result、最近 N 轮（建议 N=6～10 个消息对）、最近 5 次失败及错误码、压缩锚点清单。切点只能落在「完整轮次边界」：一轮 = assistant(可含多个 tool_use) + 全部对应 tool_result。LangGraph 的 `start_on`/`end_on` 语义在 Kotlin 里实现为一个 `isSafeCutIndex(messages, i)` 谓词，并在裁剪后跑 `validatePairs()`，孤儿数必须为 0。

### tokenizer 估算与实际计费差异

端侧不能每次调用远程 count tokens。可行方案是本地 SentencePiece/BPE 词表（与端点模型同族）做精确计数，或用「字符数 / 平均字符每 token」的保守上界估算并乘 1.15 安全系数；JSON 转义、tool schema 的 key 名、消息角色包装都会额外计费，纯文本计数普遍低估 5%–15%。`ContextPolicy` 应同时维护 `estimated_tokens` 与 `last_actual_prompt_tokens`（来自响应 usage），用实际值回校估计系数做 EWMA 更新，使低估率随 run 收敛。若端侧模型由 llama.cpp 提供，可直接用其 tokenize 结果，误差为 0。

### reserve 计算

`reserve_tokens >= model_max_output` 是底线，实际应取 `max(model_max_output, ceil(0.2 * context_window), budget.reserve_floor)`：端侧模型常在生成到 max_tokens 时被硬截断，导致 JSON 工具调用不完整、协议解析失败，比 prefill 超限更隐蔽。装配公式：`available = context_window - prefix_tokens - tail_tokens - reserve_tokens`，`available < 0` 时进入降级阶梯。

### 超长上下文降级阶梯

建议六级，逐级降一档即重新估算：L0 全量；L1 旧工具结果降为 L1 预览；L2 旧轮次摘要化（触发一次压缩边界事件）；L3 历史只留锚点 + 最近 3 轮；L4 工具集收敛到最小安全集（用 mask/不发送不可选工具，而非重排保留集）；L5 拒绝继续并让用户确认目标（避免静默丢信息）。每级都必须有对应单测，且每次降级写进 `DeferredToolBudget.plan()` 的诊断记录——该函数目前只做诊断（需读源码核实），正适合作为「只观测、不执行」的降级决策留痕点，真正执行放在 `ContextWiring` 装配阶段。

## 四、复用与检索：会话内去重、跨会话记忆与 context folding

复用的价值排序是：会话内工具结果去重 > 子代理/折叠只回摘要 > 跨会话记忆检索。前者零风险、收益直接；后者引入注入成本与串扰风险，必须按会话隔离。

### 会话内复用：指纹去重

对每个工具调用计算 `fingerprint = sha256(tool_name + canonical_json(args) + sandbox_cwd + sandbox_image_id + relevant_env_hash)`。命中已有条目时直接回灌缓存的 tool_result，并标记 `replayed=true`，不重复执行命令。这对只读命令（`cat`、`ls`、`grep`、HTTP GET）安全；对写操作（`apt install`、`rm`、写文件）**禁止**自动去重，除非记录中包含成功回执且模型显式要求复用。指纹必须包含沙箱镜像 id 与 cwd，否则「同一个 `ls .`」在不同目录会被错误复用——这是端侧 PRoot 场景特有的坑。去重命中同样要写 `CacheHitLedger`（类型 `tool_result_reuse`），与 KV 命中分开统计。

### context folding 与子代理

Minis-Agent 中「搜日志 5 万 token、只回 200 字」这类工作应交给子循环：子循环有自己的上下文与预算，主循环只收到结构化结论 + `result_id` + 关键路径。Manus 提到切换模型会作废整个 KV 前缀，因而让子任务「不继承主上下文」反而更便宜[2]；端侧同理——子循环用小模型、独立前缀，主循环前缀完全不动。实现上子代理结果以单条 `tool_result` 回灌，内容 ≤1,024 字符 + 落盘句柄。

### 跨会话记忆检索与注入代价

跨会话记忆只在「用户显式要求」或「任务类型命中白名单」时注入，且注入位置放在压缩摘要之后、最近轮次之前的可变区，绝不插入冻结前缀。每条记忆带 `session_id`、`created_at`、`source_path`、`ttl`，注入前做 namespace 校验，禁止把 A 会话的缓存前缀与 B 会话拼接（多会话共享前缀串扰的典型形态是：两个会话共用同一 system+tools 前缀，但 B 会话注入了 A 的摘要）。端侧没有 KV-level 复用时，等价替代是「字节级前缀冻结 + 本地 LRU 保存已序列化前缀字符串 + 命中时直接复用 StringBuilder 与 token id 数组」，省掉重新 tokenize 与拼接的 CPU，效果等同 llama.cpp 的 prefix 复用但内存可控（LRU 按字节上限，典型 8–32 MB）。

## 五、反面案例与负向测试形态

每条反面案例都应先写成会失败的单元测试，再写修复。下表把案例映射到 Minis-Agent 的具体对象与可断言字段。

表2：11 类典型失效均可转为确定性负向测试

| 失效形态 | 触发构造 | 负向测试断言 | 接线点 |
|---|---|---|---|
| 工具定义顺序抖动 | 每次 run 打乱 tools | prefix_sha256 变化即 fail | PrefixStability |
| 压缩丢目标/安全约束 | 摘要提示词要求「简洁」 | anchor_retention_rate<1.0 fail | CompactionGuard |
| 大结果撑爆上下文 | 模拟 200KB stdout | 未溢写即 fail | ToolResultLimits |
| 裁剪拆散配对 | 在 tool_use 后一刀切 | orphan_pairs>0 fail | HistoryTrim |
| 摘要把失败写成成功 | 固定失败 stderr 输入 | 摘要缺 exit code 即 fail | CompactionLedger |
| 估算低估致 prefill 超限 | 用多字节中文+转义 | actual>window-reserve fail | ContextPolicy |
| 动态时间戳破坏命中 | system 内注入 Instant | hit_rate 跌破阈值 fail | CacheHitLedger |
| 压缩后重复回灌旧摘要 | 两次 compact 不换指针 | duplicate_summary_count>0 fail | CompactionLedger |
| 多会话前缀串扰 | 交错跑两个 session | cross_session_leak>0 fail | ContextWiring |
| reserve 不足输出截断 | max_output=128 而 JSON 需 300 | finish_reason=length fail | BudgetAllocator |
| 断点落在可变区 | 断点打在本轮消息上 | breakpoint_in_tail=true fail | CachePlan |

补充两个端侧特有形态：PRoot 沙箱重启后 `result_id` 指向的文件消失（回取必须返回明确 `stale` 错误而非空串）；进程被系统回收后 NDJSON 账本最后一行截断（读取时须容忍尾部半行并从最后一条完整 JSON 续写）。

## 六、可集成进 Minis-Agent 的 12 个成熟机制

以下机制均为纯 Kotlin/JVM 实现，不依赖 root、不依赖后端；「借鉴自」指向上文已核实的上游实践。每个机制给出最小实现形态、与现有对象的接线点和可验证判据；现有对象的实际签名与行为需读源码核实。

### M1 前缀冻结指纹与逐字节校验

借鉴 Manus 的确定性序列化与 KV-cache 优先原则[2]。最小形态：`PrefixStability.freeze(blocks): FrozenPrefix`，对 system、tools（已 stableOrder）、schema 的 canonical JSON 分别算 SHA-256，拼接成 `prefixSha256`，冻结后返回不可变 `ByteArray`；任何后续组装只能追加，不能改冻结区；DEBUG 构建下每次 assemble 重算比对，不一致抛 `PrefixViolation`。接线：`runAgentLoopBody` 开头冻结一次，整轮复用；`ContextWiring` 只接收 FrozenPrefix。判据：`prefix_hash_equal_20_turns=true`；注入时间戳的负向测试必须被拦截。

### M2 断点式 cache_control 规划

借鉴 Anthropic 显式断点与 OpenAI 128 对齐。`CachePlan.plan(frozen, tail, providerCaps)` 输出断点下标列表，规则：只在冻结区尾部放 ≤2 个断点，每段 ≥ provider 最小可缓存长度且对齐到 128/256 token 边界；tail 内禁止断点；总断点数 ≤4。远程端点用 `cache_control` 字段，端侧 llama.cpp 忽略该字段但同样按段复用 token id 数组。接线：`ContextPolicy` 产出 plan，`CacheHitLedger` 记录 `breakpoint_count`。判据：`cache_control_breakpoints<=4`；`breakpoint_in_tail=false`。

### M3 压缩边界事件 + COW 账本

借鉴 Claude Code auto-compact 与 Manus 可恢复压缩[2]。`CompactionLedger` 为 append-only NDJSON，每条事件含 `seq, run_id, event(START/COMMIT/ABORT), trigger, before_sha, after_sha, anchor_ids, token_before, token_after, ms`；压缩期间 active 上下文指针不变（copy-on-write），COMMIT 后才切换；ABORT 保留事件并回退。接线：`CompactionGuard.shouldCompact()` 触发，`ContextWiring` 执行切换。判据：`compaction_events_seq_monotonic=true`；`replay_consistency_100=1.0`（100 条事件重放到内存态与运行时态一致）；压缩前后 `prefixSha256` 不变。

### M4 可恢复锚点清单

借鉴 Manus 的 URL/路径保留与 agenda 复述[2]。`AnchorManifest` 为有序列表，字段 `id, kind(GOAL|SAFETY|PATH|FAILURE|PENDING_TOOL), text, source_turn, tool_call_id?`；压缩与裁剪后均校验清单完整回灌，并把 GOAL 与 SAFETY 复述到 tail 末尾（不进冻结区）。判据：`anchor_retention_rate=1.0`；`safety_anchor_count` 压缩前后相等。

### M5 工具结果三层存储与回取

借鉴 Manus「文件系统即上下文」[2]。`ToolResultTrim.trim(result, limits)` 返回 `TriLevelResult(fullPath, preview, resultId, totalBytes, truncated)`；L0 写 App 私有文件（`filesDir/context/`，sha256 命名，含 manifest 记录 sandbox_image_id），L1 ≤2,048 字符，L2 按行分块可检索；注册两个内部工具 `read_tool_result` / `search_tool_result`。接线：`ToolResultLimits` 提供上限表，回灌前调用 Trim。判据：`tool_result_preview_chars<=2048`；`oversize_result_spill_to_disk=true`；回取命中率与 stale 率分别记录。

### M6 按模型输出上限定 reserve

借鉴协议层 `max_tokens` 与 finish_reason 语义。`BudgetAllocator.reserve(modelProfile) = max(modelProfile.maxOutput, ceil(0.2*modelProfile.contextWindow), 512)`；装配后断言 `freeTokens >= reserve` 否则降级。端侧模型 profile 从 llama.cpp model params 读取，远程模型从配置读取。接线：`InLoopContextPolicy` 每轮调用；`DeferredToolBudget.plan()` 记录实际剩余与 reserve 差值。判据：`reserve_tokens>=model_max_output`；100 条重放中 `finish_reason=length` 计数为 0。

### M7 token 预算分配器与降级阶梯

借鉴 LangGraph 的 trim + summarize 分离[3]。`BudgetAllocator.allocate(window, reserve)` 按优先级分配：冻结前缀（不可压）→ 锚点 → 最近 N 轮 → 摘要 → 旧结果预览 → 检索回取预留；超支按第三章 L1–L5 逐级降级，每级产生一条 `DeferredToolBudget` 诊断。判据：每级降级都有单测；`degradation_level` 单调不回退（除非用户新输入）。

### M8 历史裁剪的结构完整性校验

借鉴 LangGraph `start_on`/`end_on` 边界裁剪[3]。`HistoryTrim.trim(messages, budget)` 只在完整轮次边界切，切后 `validatePairs()` 遍历 tool_use id 集合与 tool_result 的 `tool_call_id` 集合做差集。判据：`tool_use_result_pairs=0 orphan`；构造「tool_use 无 result」「result 无 use」「重复 result」三种畸形输入均被拒。

### M9 工具结果指纹去重与禁写白名单

借鉴内容寻址存储。`Fingerprint.of(call, sandboxState)` 见第四章；只读工具白名单来自工具定义里的 `readOnly=true` 元数据。命中时不执行命令，回灌缓存结果并标 `replayed=true`。判据：同一只读调用连跑 3 次，沙箱实际执行次数 =1；写操作去重被拒次数 =3。

### M10 压缩 A/B 度量器

借鉴 Manus 把 KV 命中率当第一指标[2]。同一批 100 条录制会话分别跑「策略 A：只裁剪」与「策略 B：裁剪+结构化压缩」，记录 `total_prompt_tokens`、`cache_hit_tokens`、`task_success`、`anchor_retention`、`wall_ms`。判据：`token_saving_ab>=0.40` 且 `task_success` 下降 ≤2 个百分点；样本量不足时报告置信区间而不下结论。

### M11 缓存命中率异常诊断器

借鉴 DeepSeek 的 hit/miss 分字段与公开的生产事故分析[6][7]。`CacheHitLedger.diagnose()` 分类：`PREFIX_CHANGED`（prefixSha256 变）、`BREAKPOINT_DRIFT`（断点位置变）、`TTL_EXPIRED`（间隔 > TTL）、`EVICTION`（前缀同、命中骤降）、`FIELD_MISSING`（响应无 usage 字段）。判据：构造五类注入故障，分类准确率 5/5；`hit_rate_anomaly_detected=true` 且带 `reason` 枚举。

### M12 端侧内存与 OOM 防护

借鉴 vLLM/SGLang 的 LRU 逐出思想[1]，落到 JVM 堆。`PrefixStability` 缓存的序列化字节、`ToolResultTrim` 的预览 LRU、摘要文本均设字节上限（建议合计 ≤32 MB），`onTrimMemory(TRIM_MEMORY_RUNNING_LOW)` 时先清预览 LRU 再清前缀 token id 数组（保留 sha256 以便判定失效）；大结果一律流式写盘，禁止 `String(resultBytes)` 整块进堆；NDJSON 账本按 1,000 条轮转压缩。判据：200 轮 soak 测试 `peak_heap<256MB`、`oom_count=0`、回取仍可用。

## 七、14 维对照维度表与打分锚点

打分口径：0 = 无机制；1–3 = 有零散代码但无校验；4–6 = 有机制且单测覆盖主路径；7–8 = 有负向测试与账本；9–10 = 满足右列强制举证且在 CI evals 中持续通过。9.0+ 不允许「看起来稳定」，必须给出可复现实验。目标项目各维当前得分需读源码后填写，本表只给锚点。结构化版本见 [14 维打分锚点数据]( /data/workspace/dr:context-engineering-token/data_dimension_scorecard.csv )。

表3：14 维对照——顶尖做法、可落地改进、9.0+ 强制举证

| 维度 | 顶尖做法 | Minis-Agent 可落地改进 | 9.0+ 强制举证 |
|---|---|---|---|
| 1 prefix 稳定性 | Manus 确定性序列化 | M1 冻结+SHA256+违规抛错 | 20 轮 prefixSha256 全同 |
| 2 缓存断点规划 | Anthropic ≤4 断点 | M2 CachePlan | breakpoints≤4 且不在 tail |
| 3 命中率度量诊断 | DeepSeek hit/miss 分字段 | M11 五类异常分类 | 注入 5 类故障分类 5/5 |
| 4 压缩触发策略 | Claude Code 阈值触发 | CompactionGuard 按估算+reserve | 100 例重放 0 次 prefill 超限 |
| 5 压缩边界与锚点 | Manus 可恢复压缩+agenda | M3+M4 | anchor_retention_rate=1.0 |
| 6 压缩账本 COW/NDJSON | 事件溯源 append-only | M3 seq 单调+重放 | replay_consistency_100=1.0 |
| 7 裁剪结构完整性 | LangGraph start_on/end_on | M8 validatePairs | orphan=0，畸形输入全拒 |
| 8 工具结果分层回取 | Manus 文件系统即上下文 | M5 三层+回取工具 | preview≤2048 且溢写率 100% |
| 9 token 估算与 reserve | usage 回校 + max_output | M6+本地 tokenizer EWMA | reserve≥max_output，截断 0 |
| 10 预算分配与降级 | trim/summarize 分离 | M7 六级阶梯 | 每级有单测且单调降级 |
| 11 失败/错误保留 | Manus 保留错误尝试 | 锚点含最近 5 次失败 | failed_tool_calls_retained≥5 |
| 12 跨会话复用 | contextual 标注+namespace | 记忆带 session_id 隔离 | 交错双会话串扰=0 |
| 13 去 AI 味与文档质量 | 结构化摘要字段模板 | 固定字段渲染，禁散文化 | summary_schema_valid=true |
| 14 端侧内存与 OOM | LRU 逐出+流式落盘 | M12 字节上限+trim 回调 | peak_heap<256MB，OOM=0 |

读表要点：维 1、5、7、9 是「一票否决」维——任一不达标，其余维度的高分都没有意义，因为前缀一变缓存归零、配对一断协议直接失败、reserve 不足输出被截断。维 12、13 允许 7–8 分先上线，用 evals 累积样本后再冲 9。维 14 是端侧特有，云端方案没有对应项，必须自己定标。

## 八、30 条可转单测与验收脚本的判据

以下判据可直接写进 `evals/context-engineering-acceptance.md` 与 JVM 单测 / device-smoke（API 33）脚本。字段名为建议 schema，落进 `CacheHitLedger` / `CompactionLedger` / `DeferredToolBudget` 的 NDJSON 记录。

表4：前缀与缓存类判据（1–8）

|编号|字段或断言|阈值|测试形态|
|---|---|---|---|
|1|`prefix_hash_equal_20_turns`|=true|20 轮录制重放比对 SHA256|
|2|`prefix_segment_hashes`|system/tools/schema 三段各自相等|注入工具重排负向例|
|3|`cache_control_breakpoints`|≤4 且 ≤2|plan 单测|
|4|`breakpoint_in_tail`|=false|tail 变长 10 次|
|5|`cache_hit_rate`|≥0.80（同模型、间隔<TTL、20 轮）|端侧 llama.cpp smoke|
|6|`hit_rate_anomaly_detected`|注入 5 类故障均=true 且 reason 正确|M11 单测|
|7|`cache_field_missing_count`|记录为 anomaly，不记 0|伪造无 usage 响应|
|8|`prefix_reuse_cpu_ms`|较重新 tokenize 降低 ≥50%|同前缀 100 次 assemble|

表5：压缩与账本类判据（9–15）

|编号|字段或断言|阈值|测试形态|
|---|---|---|---|
|9|`anchor_retention_rate`|=1.0（每压缩事件）|30 组含中文目标+3 条安全约束|
|10|`compaction_events_seq_monotonic`|=true|并发触发 2 次压缩|
|11|`replay_consistency_100`|=1.0|100 条 NDJSON 重放|
|12|`prefix_sha256_unchanged_across_compact`|=true|压缩前后比对|
|13|`duplicate_summary_count`|=0|连续两次 compact|
|14|`compaction_abort_rollback_ok`|=true|压缩请求超时注入|
|15|`summary_schema_valid`|=true 且失败条数不减少|摘要提示词对抗测试|

表6：裁剪、预算与结果分层类判据（16–24）

|编号|字段或断言|阈值|测试形态|
|---|---|---|---|
|16|`tool_use_result_pairs`|=0 orphan|三类畸形历史输入|
|17|`tool_result_preview_chars`|≤2048|200KB stdout 注入|
|18|`oversize_result_spill_to_disk`|=true 且 `stale_result_id_rate`=0|沙箱重启前后回取|
|19|`reserve_tokens`|≥`model_max_output`|max_output=128 对抗例|
|20|`finish_reason_length_count`|=0（100 条重放）|evals 全量|
|21|`token_estimate_underestimate_rate`|≤0.05（100 条，含中文与转义）|本地 tokenizer 对拍 usage|
|22|`degradation_level_monotonic`|=true|逐步缩窗至 4K|
|23|`failed_tool_calls_retained`|≥5 且含 exit code|连续 12 次失败|
|24|`tool_result_replay_exec_count`|=1（同只读调用 3 次）；写操作=3|指纹去重单测|

表7：复用隔离、质量与端侧资源类判据（25–30）

|编号|字段或断言|阈值|测试形态|
|---|---|---|---|
|25|`session_prefix_crosstalk`|=0|双会话交错 20 轮|
|26|`token_saving_ab`|≥0.40 且成功率下降≤2pp|100 条 A/B 重放|
|27|`peak_heap_mb`|<256 且 `oom_count`=0|200 轮 device-soak API 33|
|28|`context_cache_bytes`|≤32MB，trim 后 ≤8MB|onTrimMemory 注入|
|29|`ndjson_torn_tail_recovered`|=true|截断最后一行后重启|
|30|`docs_freshness_days`|≤7 且 `docs_examples_compile`=true|docs/context-engineering.md 与 agent-loop.md CI 校验|

CI 挂接建议：1–16、18、21–24、29 进 `unit-tests`；17、20、25、26 进 `evals`（可离线重放，不依赖网络模型时用录制响应）；27、28 进 `device-smoke`（API 33 模拟器）；30 作为文档检查步骤并入 build。`secret-scan`、`mcp-protocol`、`web-toolchain` 三条流水线不改动，但 `mcp-protocol` 应新增一条断言：工具 schema 的 JSON 序列化在两次启动间字节相同（归属判据 2）。

## 九、实施顺序与接线图

实施应按「先冻结、再度量、后压缩」推进，因为压缩的正确性依赖前缀指纹与账本已经存在。第一阶段只做 M1+M2+M11：冻结前缀、断点规划、命中率与异常分类，不改任何现有回灌逻辑，先拿到 20 轮 `prefix_hash_equal_20_turns` 与真实 hit_rate 基线。第二阶段做 M5+M8+M6：工具结果三层、配对校验、reserve，这三项直接消除最常见的协议失败与 OOM。第三阶段做 M3+M4+M7：压缩边界、锚点、降级阶梯，此时才有能力安全压缩。第四阶段做 M9+M10+M12 与跨会话隔离，用 evals 冲 9.0 维。

调用时序（单次 `runAgentLoopBody` 迭代）：`PrefixStability.freeze` → `ContextPolicy` + `CachePlan` → `BudgetAllocator.allocate`（读 `DeferredToolBudget.plan()` 诊断）→ `HistoryTrim.trim` + `validatePairs` → `CompactionGuard.shouldCompact`（是则走 M3/M4）→ 组装请求 → `CacheHitLedger.record`（含 usage 字段解析与 diagnose）→ 解析模型输出 → 执行工具 → `ToolResultTrim.trim` + `Fingerprint` 去重 → 回灌 → 下一轮。任何一步失败都不得修改冻结区，只能追加 `ABORT` 事件并降级。

`ContextWiring` 建议成为唯一持有上述对象生命周期的地方（需读源码核实其现有职责），避免 `ChatViewModel.kt` 里再出现第二套上下文组装路径——14,000 行主循环里最危险的不是算法错，而是两条组装路径行为不一致导致前缀偶发漂移。

## 十、结论

对 Minis-Agent，最高杠杆的三件事是：把前缀当不可变对象并用 SHA-256 强制校验；把工具结果从「塞进上下文」改成「落盘 + 预览 + 回取」；把压缩改成追加式边界事件并配 COW 账本与锚点保留率 100% 的硬断言。这三项分别对应维 1、维 8、维 5/6，也是缓存命中率、上下文体积与任务成功率三条曲线的共同上游。KV-level 复用在端侧由 llama.cpp 前缀缓存或等价的字节级前缀对象复用替代，原理与 vLLM 块哈希、SGLang radix tree 一致[1]，只是逐出边界从显存变成 JVM 堆与 App 私有存储。其余机制（断点规划、reserve、降级阶梯、去重、A/B 度量、异常诊断）都是在这三根支柱上的低成本增量，且全部可纯 Kotlin 实现、可离线单测、可进现有 CI 四条流水线。

证据边界：Anthropic / OpenAI / Gemini / DeepSeek 的具体最小长度、TTL 与价格倍率以调用时官方定价与 API 文档为准，本报告中的 Gemini 与 DeepSeek 数值来自公开报道，已标注为二手、不作验收基线；目标项目各类的实际行为、签名与现有覆盖率均需读源码核实后填入第七章评分列。

## 引用来源

[1] https://arxiv.org/abs/2312.07104
> "RadixAttention for KV cache reuse" ... "up to 6.4x higher throughput compared to state-of-the-art inference systems"

[2] https://manus.im/blog/Context-Engineering-for-AI-Agents-Lessons-from-Building-Manus
> "保持你的提示前缀稳定。...避免修改之前的操作或观察。确保你的序列化是确定性的。" / "我们的压缩策略始终设计为可恢复的。"

[3] https://python.langchain.com/api_reference/langgraph/prebuilt/langgraph.prebuilt.summarization.summarization.html
> "Unified API reference documentation for LangChain, LangGraph, Deep Agents, LangSmith, and integrations."

[4] https://arxiv.org/abs/2307.03172
> "performance is often highest when relevant information occurs at the beginning or end of the input context, and significantly degrades when models must access relevant information in the middle of long contexts"

[5] https://www.anthropic.com/news/prompt-caching
> Prompt caching announces cache write and cache read pricing with a 5-minute TTL for reused prompt prefixes.

[6] https://www.163.com/dy/article/LDMOSA5I05561FZF_pdya11y.html
> "上下文10万至20万Token时,未命中率8.6%...40万至50万Token区间,达到64.5%"（二手报道，仅作参考）

[7] https://www.sohu.com/a/1111498014_362225
> "API默认启用上下文缓存,返回用量中,prompt_cache_hit_tokens记录命中输入Token,prompt_cache_miss_tokens记录未命中输入Token"（二手报道，字段名以官方 API 为准）

[8] https://www.163.com/dy/article/LD7I3CQN05561FZF_pdya11y.html
> "ClaudeCode会把此前对话整理成摘要,再带着摘要继续工作,避免上下文持续增长引发问题"（二手报道）

[9] https://platform.openai.com/docs/guides/prompt-caching
> Prompt caching is automatic for eligible models and requires a shared prefix of at least 1,024 tokens.

[10] https://docs.vllm.ai/en/latest/features/prefix_caching/
> Automatic prefix caching is enabled by default and reuses KV blocks whose parent hash and token IDs match.

[11] https://docs.anthropic.com/en/docs/build-with-claude/prompt-caching
> Cache control breakpoints are placed with cache_control; up to 4 breakpoints are supported per request.
