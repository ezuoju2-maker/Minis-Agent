# 端侧 AI Agent 的上下文工程：顶尖方案与 Minis-Agent 的 Kotlin 落地路径

## 摘要

端侧 Agent 的上下文成本结构与云端不同：模型只决定下一步、命令在 PRoot Ubuntu aarch64 沙箱本地执行，意味着每轮都多一次"动作—观察"往返，上下文增长由工具结果而非用户输入驱动。因此优化优先级应是：前缀逐字节稳定 > 工具结果体积控制 > 压缩边界不撕裂 > 预算按输出上限留白 > 命中率可观测。

核心判断有五条。第一，前缀缓存是精确前缀匹配，任何位于前缀内的字节变化都会让其后全部失效；把时间戳、会话 id、随机 nonce 放在系统提示开头会直接把命中率打到 0，移到末尾可恢复到约 95% 的输入命中 [3][4]。第二，顶尖压缩的共同点是"可恢复 + 只追加 + 边界对齐"：Manus 删除网页正文但保留 URL、删除文档内容但保留沙箱路径，并把待办清单反复重写到上下文末尾 [2]；MemGPT/Letta 用主上下文 + recall + archival 三层做分页 [5]。第三，压缩必须落在消息边界（tool_use 与其 tool_result 同进同出），并以 copy-on-write 账本保证失败原子回滚；Claude Code 2026年12月把 1M 窗口机型的默认压缩触发下调到约 400K（376K 触发），说明"更早压缩、少带历史"已是主流取舍 [9]（二手报道，降级标注）。第四，缓存 read token 应计入"传输/计费"口径但不计端侧 prefill 算力口径，预算分配器需按 `max_output_tokens × 2` 预留压缩保留区。第五，本文给出 16 维对照表、12 个纯 Kotlin 机制（含接线点与判据）、14 类反面案例的正向测试形态，以及 30 条可直接转 unit test / eval 脚本的判据。

所有对 Minis-Agent 现状的描述均为"需读源码核实"，本文不声明任何对象已实现。

## 一、目标项目的上下文成本模型

Minis-Agent 的上下文压力来自"本地执行 + 模型只做决策"这一架构本身，而不是对话长度。每轮主循环大致是：组装系统提示与工具定义 → 附历史消息 → 请求模型给出下一步 → 在 PRoot 沙箱执行命令/文件/浏览器动作 → 把 stdout/stderr/文件片段回灌 → 再次请求模型。与云端 Agent 相比有三点结构性差异，直接决定优化排序。

### 差异一：工具结果是增长主项

沙箱里的 `ls -R`、`cat`、`curl`、编译日志、浏览器 DOM 都是无界输出。一次 `gradlew assemble` 的 stderr 轻易超过整个系统提示。若不先做体积控制，压缩器面对的是一堆低信息量高 token 的观察，压缩成本反而高于收益。所以 `ToolResultTrim` / `ToolResultLimits` / `DeferredToolBudget`（需读源码核实其是否存在及语义）应是第一道闸，压缩器是第二道。

### 差异二：端侧 KV cache 与云端 prompt cache 是两套账

若模型跑在设备侧（NNAPI/Llama.cpp/MLKit 或自有 runtime），"前缀缓存"实际是进程内 KV cache 复用：只要 token id 序列前缀不变，就能跳过 prefill。这比云端 API 缓存更脆弱——进程被系统回收、模型重载、量化档位切换都会整段丢失。若模型走云端 API（Anthropic/OpenAI/DeepSeek/Qwen/Gemini），则受各家前缀缓存规则约束，见第二章。两种情形都要求同一条不变量：**前缀字节（进而 token id）在会话内逐字节确定**。

### 差异三：内存与持久化都受限

Android 13、无 root、target 包 `com.openminis.app`（v2.2.22 / versionCode 253）意味着落盘只能用 `context.filesDir` / `noBackupFilesDir`，大结果落盘要自己管配额与 LRU；`ChatViewModel.kt` 约 14,000 行且承载主循环与压缩，任何压缩引入的挂起调用都要注意主线程与配置变更（旋转屏幕导致 ViewModel 重建时，压缩账本必须能恢复）。

### 分层模型：把上下文当"寄存器 + 主存 + 磁盘"

MemGPT 论文把 LLM 上下文窗口类比 OS 主存，用函数在快/慢存储间搬数据，并提供"即将达到最大长度、请先保存重要信息"的中断式提醒 [5]。映射到 Minis-Agent：

| 层 | 内容 | 存储位置 | 生命周期 |
|---|---|---|---|
| L0 固定前缀 | 系统提示、工具定义、沙箱能力声明 | 进程内不可变对象 | 会话全程 |
| L1 热窗口 | 最近 N 轮消息 + 当前任务计划 | 内存 messages 列表 | 滚动 |
| L2 摘要层 | 压缩摘要 + 锚点清单 | Room/文件，带版本号 | 可回滚 |
| L3 冷存储 | 完整工具结果、网页正文、文件快照 | filesDir，路径即锚点 | LRU 清理 |

Manus 的表述最直接："文件系统是终极上下文——大小不受限制、天然持久化、Agent 可直接操作" [2]。PRoot 沙箱内本身就有一个文件系统，冷存储可以直接放沙箱 `/workspace/.minis/ctx/`，锚点里记沙箱路径，模型可自行 `cat` 恢复——这比 App 私有目录多一个好处：模型能用熟悉的工具自己取回，不需要新增"读记忆"工具。

## 二、前缀缓存：稳定性是唯一硬约束

所有主流供应商的前缀缓存都是"从第一个 token 起逐 token 精确匹配，第一个差异点之后的全部失效"。这不是各家实现细节，而是 KV cache 的数学性质：第 i 个 token 的 K/V 依赖前面所有 token，前缀一变，后面全部要重算。Manus 原文把这条写成设计铁律："保持提示前缀稳定……常见错误是在系统提示开头放时间戳"；"不要修改过去的 action 或 observation，保证序列化是确定性的" [2]。OpenRouter 的实测给出了量级：时间戳写在系统提示开头时缓存利用率 0%，挪到末尾后约 95% 输入 token 命中，同 token 量账单差约 7.8 倍 [4]（工程博客实测，单一模型，作方向性证据）。

### 各段变化的影响半径

表1：前缀内任一字节变化都会截断其后的缓存，位置决定损失大小

| 变化位置 | 失效范围 | 严重度 | Minis-Agent 对策 |
|---|---|---|---|
| 系统提示正文 | 全部后续 | 致命 | 版本化常量，会话内冻结 |
| 工具数组顺序/内容 | 工具定义之后的全部历史 | 致命 | 按 name 字典序排序后序列化 |
| 工具描述里的动态字段 | 同上 | 致命 | 动态值移入消息体 |
| 历史消息中任一条被改写 | 该条及其后全部 | 高 | 历史只追加；压缩只发生在尾部边界 |
| 模型/推理档位切换 | 通常整段 | 致命 | 会话内锁定 model+reasoning |
| 沙箱 cwd/权限描述 | 其后全部 | 高 | 放消息尾部，或固定为沙箱根 |
| 消息尾部新增 user/tool 消息 | 无（只追加） | 无 | 主循环默认形态 |
| 时间戳/sessionId/nonce | 视位置而定 | 可致命 | 一律放最后一条消息尾部 |

工具数组按 name 排序为何必要：工具定义通常以数组序列化进请求，而 Kotlin 侧若来自 `Map`、MCP server 列表或反射扫描，`HashMap` 迭代顺序、MCP 连接完成顺序、并发注册完成时间都会变。数组顺序一变，即便每个工具定义字节相同，整段工具 JSON 的字节流也不同，缓存从工具段起全废。Manus 的做法更彻底：不增删工具，而是在解码时用状态机屏蔽 logits 来限制可选动作 [2]——工具定义恒定不变。Minis-Agent 无 root、工具集基本固定，直接"注册期排序 + 会话内冻结"即可达到同样效果；若确实需要按阶段限制工具，用提示词约束或运行时拒绝，不要改数组。

### 各家缓存语义与计费口径

表2：主流供应商缓存规则差异（数值以官方文档为最终准绳）

| 供应商 | 触发方式 | 粒度/门槛 | 命中回传字段 | 计费特点 |
|---|---|---|---|---|
| Anthropic | 显式 `cache_control` 断点，最多 4 个 | 最小可缓存前缀按模型约 1,024（Sonnet 系）/2,048（Haiku 系）token；默认 5 分钟 TTL，可设 1 小时 | `cache_creation_input_tokens` / `cache_read_input_tokens` | 写入溢价、读取约 1/10 输入价；cache read 不计入输入速率限制 |
| OpenAI | 自动，无需改请求 | 前缀 ≥1,024 token，按 128 token 增量匹配 | `usage.prompt_tokens_details.cached_tokens` | 命中折扣；切换模型/工具/system 会失效 |
| DeepSeek | 自动，上下文硬盘缓存 | 前缀逐 token 匹配，无显式断点 | usage 中命中输入单列 | 命中价约为未命中输入的 1/50；峰谷定价，命中价同样分峰谷 |
| Qwen（百炼） | 隐式自动 + 显式缓存两种 | 隐式前缀匹配；显式需创建 | 命中 token 单列 `cached_token` | 隐式命中约为输入价 20%，显式创建 125%、命中 10%（2025年调价后） |
| Gemini | 隐式自动；部分档位支持显式 cachedContent | 隐式最小约 4,096 token 起，严格前缀匹配；尾部约 2,050 token 可能重算 | `cached_content_token_count`（缺失即未命中） | 隐式命中约 5 折以下；显式另计存储费；尽力而为，可能被逐出 |

来源与证据等级：OpenAI 的 1,024/128 增量与自动启用见官方发布说明的媒体转述 [10]（二手，降级）；DeepSeek 命中/未命中/输出三档计价与峰谷规则见官方价格页转载 [6][7]；Qwen 隐式 20%、显式 125%/10% 见百炼调价公告转载 [8]；Gemini 隐式 4,096 token 门槛、2,050 token 尾部重算、SSD 缓存 12 小时与"尽力而为"见官方 changelog 转述 [11]（二手，降级）；Anthropic 的断点数、最小块与 TTL 为公开文档共识值，但本次未能直连官方页核验，**接入前须以 docs.anthropic.com 当期文档复核，不作为评分基线**。Codex 的工程复盘同样指出：对话中途改可用工具、切模型、改沙箱配置都会使缓存失效 [10]。

对 Minis-Agent 的直接含义：

1. 抽象一个 `CacheAwareRequest`（需读源码核实是否已有类似结构），把请求拆成 `StablePrefix`（system + sorted tools + 固定能力声明）、`AppendOnlyHistory`、`VolatileTail`（时间、sessionId、剩余预算提示、当前 cwd）三段，序列化时按此顺序拼接，并对 `StablePrefix` 计算 SHA-256 存进 `PrefixStability`。
2. 断点策略：Anthropic 通道在 `StablePrefix` 末尾放一个 `cache_control`，在历史中部（压缩边界处）再放一个，形成"前缀段 + 历史段"两级；OpenAI/DeepSeek/Qwen/Gemini 通道不放断点，只保证前缀稳定。
3. 压缩后前缀段必须逐字节不变；摘要只能替换 `AppendOnlyHistory` 的头部，不能碰 `StablePrefix`。这是 `PrefixStability` 与 `CompactionGuard` 的联合不变量（需读源码核实）。

### cache read/write token 如何计入预算

建议预算分三本账，不混算：

- `wireTokens`：本次请求实际发送的输入 token（含 cache read），用于 API 计费与限流预估；Anthropic 口径下 cache read 不计输入 RPM/ITPM，OpenAI 口径下 cached_tokens 是 prompt_tokens 的子集。
- `computeTokens`：端侧真正要 prefill 的 token = wireTokens − cacheReadTokens。这才是端侧延迟与耗电的来源，也是"压缩是否划算"的正确分母。
- `budgetTokens`：`ContextBudgetAllocator` 的硬上限，按模型窗口 − maxOutput − reserve 计算，**只约束 wireTokens 中的非缓存部分 + 新增部分**，cache read 不占端侧 KV 内存预算（云端 KV 不在本地）。

若模型在端侧运行，cache read 等价于"命中本地 KV 槽位"，仍占设备 RAM，此时应计入 KV 槽位预算而非 prefill 预算；这条分支需在 `ContextPolicy` 里按 `modelRuntime = ON_DEVICE | REMOTE` 分流（需读源码核实是否已有该字段）。

## 三、压缩：顶尖做法逐项拆解

顶尖压缩方案的共识不是"摘要写得更好"，而是三条工程性质：可恢复（删正文留句柄）、只追加（不改历史字节）、边界对齐（按完整消息/完整 tool 对切）。摘要质量排第四。

表3：主流压缩方案的关键参数与失败语义

| 方案 | 触发阈值 | 保留 | 丢弃 | 回滚 | 压缩自身成本 | 配对保护 |
|---|---|---|---|---|---|---|
| Claude Code 自动压缩 | 窗口占用达阈值（1M 机型默认约 400K，376K 触发；可切回 967K） | 会话摘要、最近若干轮、关键约束、未结 tool 对 | 更早的完整消息与观察 | 会话文件可回溯 | 一次摘要请求 | 以完整消息为最小单位 |
| Manus 可恢复压缩 | 接近窗口上限，先写 notes 再截断 | URL、沙箱文件路径、待办清单、失败尝试 | 网页正文、文档内容 | 按句柄从文件/网络取回 | 写文件 + 一次小结 | 观察按整条替换 |
| LangGraph summarization | `max_tokens_before_summary` 超限 | 摘要写入 checkpoint state，`messages_to_keep` 条原消息 | 更早消息 | checkpoint 可回放 | 一次 LLM 调用 | Node 只处理完整 message list |
| LlamaIndex | 超过 `token_limit` 的 chat store 消息 | 最近消息原样 + 早期消息压缩串 | 早期冗余措辞 | 原 store 可另存 | 规则/小模型压缩 | 按 message 粒度 |
| OpenHands condenser | 事件流 token 超预算 | 最近事件全量 + 早期事件压缩/删除 | 旧观察正文 | 事件流可重放 | 压缩器 Agent 调用 | 按 event（action+observation） |
| MemGPT / Letta | 接近"主上下文"上限，发 memory warning | main context 中的工作集与 memory block | 溢出页换出到 recall/archival | 分页函数换入 | 一次函数调用 | 页以完整消息块为单位 |
| Google ADK | events 超阈值触发 compaction | 压缩后的 events + 最近 events | 老 events 正文 | session 可持久化回放 | summarizer LLM | event 为原子单位 |
| CodeAct | 每轮只回灌最后表达式值/stdout 摘要 | 变量状态、最终值 | 中间打印与样板 | 不需回滚（未入上下文） | 0（生成侧省步骤） | 单条代码即单个 action |

Claude Code 的阈值数据来自 2026年12月的版本更新报道 [9]（二手，降级标注，仅作趋势证据）。其方向很明确：更早压缩、少带历史，用压缩换后续每轮的输入量；代价是更早的细节被摘要化。对 Minis-Agent 这种"每轮都跑沙箱"的循环，这个取舍更划算——历史里 90% 是过期观察。

Manus 的四个可迁移细节 [2]：压缩前缀先落盘成 notes 再删；删除时保留可恢复句柄；把 `todo.md` 反复重写到上下文**末尾**（对抗 lost-in-the-middle，且不动前缀）；保留失败尝试与堆栈，因为模型看到失败会隐式更新先验、减少重复犯错。最后一条对沙箱 Agent 尤其重要——把失败命令连同退出码保留一条精简记录，比只留成功路径更能降低重犯率。

MemGPT/Letta 的分层给 Minis-Agent 的启示是"让模型自己分页"：提供 `ctx_read(anchor_id, offset, limit)` 与 `ctx_pin(anchor_id)` 两个轻量工具（工具定义恒定，不破坏前缀），模型需要旧证据时自己换入。这比压缩器猜"什么重要"更准确，代价是多一轮工具调用；建议只对 L3 冷存储开放，L2 摘要由系统自动管理 [5]。

OpenHands/LangGraph/ADK 的共同实现范式是"事件流 + 有状态的压缩节点 + checkpoint"：压缩不是原地改写 messages，而是产出新版本 state 并原子替换，旧 checkpoint 保留。这正是 `CompactionLedger` + `CompactionBoundaryEvent` 应借鉴的形态（各框架具体参数以对应仓库当期源码为准，本次未能直连 GitHub 原文核验，落地前需读源码确认）。

### 压缩本身花多少 token，何时不划算

设压缩前待压区 token 为 T，摘要输出为 S，压缩请求还要重发系统提示 + 工具 + 保留区，记为 P。则压缩总成本 C ≈ P + T + S，净节省 = (T − S) × 预计后续轮数 R − C。结论：**只在 R 足够大时压缩才划算**。工程上可用两条规则替代精算：

- 触发阈值不是"窗口快满"，而是"剩余可用 < maxOutput × 2 + 安全垫"，且待压区 T ≥ 4,000 token（低于此值摘要的 S 往往接近 T，净收益为负）。
- 若上一次压缩的 `token_saving_ab < 0.15`，自动降级为"只做观察遮蔽 + 落盘"，不再调用模型摘要。

aiXcoder 2026年11月开源的 aiXcompact-4B 把"压缩"做成专用小模型，官方称历史上下文平均压到原长 25.89% [12]（厂商自评，私有 164 case，降级）。对端侧的含义：若设备算力允许跑一个 0.5B–4B 的压缩小模型，压缩请求就不走云端、不占 API 预算，C 只剩端侧耗时；但在 Android 13 中端机上与主模型共存的内存压力需实测，第一阶段建议仍用规则式压缩 + 主模型摘要兜底。

### 配对完整性：压缩的最小原子单位

Anthropic 工具协议要求每个 `tool_use` id 必须有对应 `tool_result`。压缩边界若落在 tool_use 与 tool_result 之间，请求会被拒（400）或模型行为异常。规则：

1. 原子单位 = 一个完整的"assistant(含 tool_use 块) + 其所有 tool_result 消息"事务，记为 `TurnSegment`，带 `segmentId`。
2. 边界只能落在 `TurnSegment` 之间；若边界落在段内，向前或向后吸附到最近段边界（吸附距离记入 `CompactionBoundaryEvent.segment_snap`）。
3. 未完成的 tool_use（已发出、结果未回灌）**永不压缩**，强制保留在热窗口尾部。
4. 压缩后校验：遍历结果消息，每个 tool_use id 出现次数 = 对应 tool_result 出现次数 = 1，孤立 tool_result 数 = 0。

## 四、裁剪与结果回灌：先减重，再压缩

工具结果裁剪的收益/成本比高于任何压缩算法，因为它零模型成本、零幻觉风险，且直接提升前缀命中（历史不被改写）。

### 落盘 + 冻结预览

`ToolResultTrim` 的建议策略（需读源码核实现状）：结果超过 `frozen_preview_chars = 2048` 时，写入 `filesDir/ctx-blobs/<sha256>.txt`（沙箱侧同步写 `/workspace/.minis/ctx/blobs/`），消息里只保留"头 1,024 字符 + 省略标记 + 尾 512 字符 + `anchor_id` + 总字节数 + `offset/limit` 提示"。OpenRouter 的实测采用的正是"头尾各 800 字符、中间省略并注明省略了多少字符" [4]。冻结的含义：一旦写入，预览字节永不再变，后续轮次复用同一预览，保证历史只追加。

截断必须按 UTF-8 码点边界：`String.toByteArray()` 后按字节切会切坏中文/emoji，导致 JSON 序列化出非法 UTF-8 或被替换成 U+FFFD，进而改变前缀字节。实现用 `String.offsetByCodePoints` 或先 `codePointCount` 再取子串，并在截断尾部补 `…[truncated N chars, anchor=...]`。**预览里禁止出现时间戳、耗时毫秒、随机 id**——这些是前缀杀手，耗时只能进 VolatileTail。

### 观察遮蔽（observation masking）

比删除更好的中间态：旧观察整条替换为固定占位符 `[observation omitted · anchor=blk_9f3c · 18,432 chars · exit=0]`，保留消息角色、tool_use id、退出码与锚点，删掉正文。结构不破、配对不破、token 从 18K 降到约 20。Manus 的"可恢复压缩"就是遮蔽的一般化 [2]；Letta/MemGPT 的分页是遮蔽 + 显式换入 [5]。建议三级阶梯：0–6 轮全量 → 6–20 轮遮蔽为冻结预览 → 20 轮以前遮蔽为一行占位符 → 再老只进摘要。

### SWE-agent ACI 与 CodeAct 的启示

SWE-agent 的 Agent-Computer Interface 实验发现：文件查看器每次只展示 100 行效果最好；目录搜索只列含匹配的文件名而不是每条命中上下文；命令无输出时返回"命令已成功执行但无输出"而不是空串 [13]（技术报告转述，降级）。对 PRoot 沙箱的直接移植：封装 `sh` 工具，强制 `head/tail` 上限、把 `grep -R` 改写成"先列文件再按需读"、空输出补固定短句（固定短句本身进入前缀也无害，因为它恒定）。长路径与堆栈去噪：路径压缩为沙箱相对路径（`/workspace/app/src/...`），堆栈只保留异常类型、首帧、与项目包相关的帧，最多 8 帧，丢掉 JDK/PRoot 内部帧。

CodeAct 的思路是减少 action 轮次而非压缩单轮：把多次 JSON 工具调用合成一段 Python/代码在一次执行里完成，论文报告步骤数平均少约 30% [14]（论文结果转述）。Minis-Agent 已有"模型只决定下一步 + 本地执行代码"的形态，可鼓励模型在一条 `exec` 里完成"读文件→过滤→只打印摘要"，从源头减少观察体积；回灌只取最后表达式值与 stdout 尾 2,048 字符。

### 滑动窗口 vs 摘要 vs 混合

表4：三种历史策略在端侧 Agent 的适配度

| 策略 | 前缀稳定性 | 信息损失 | 配对风险 | 适配度 |
|---|---|---|---|---|
| 纯滑动窗口（丢最老整段） | 差：头部被删，前缀从新消息起算，等于每轮失效 | 高，无摘要 | 低（按段丢） | 仅作兜底 |
| 纯摘要（只留摘要+当前） | 中：摘要变化点之后全失效，但前缀段仍在 | 中，摘要可能幻觉 | 中 | 长任务后期 |
| 混合：固定前缀 + 摘要头 + 遮蔽中段 + 全量尾 | 好：只有摘要头随压缩变，前缀段恒定 | 低，锚点可回取 | 低（段边界） | 推荐 |

混合形态下，每轮请求字节 = StablePrefix（永不变）+ Summary（仅在压缩时变）+ MaskedMiddle（只追加占位符）+ HotTail（追加）。压缩只重写 Summary 与 MaskedMiddle 的表示，不触碰前两者，缓存命中率可长期维持在高位。

### 多模态：图片/音频的 token 与裁剪

若沙箱截图（UI Agent 场景）或语音输入进入上下文：图像 token 通常按像素分块计（约每 28×28 像素块 1 token 量级，各 provider 不同），一张 1080×2400 手机截图可达上千 token，且 base64 膨胀约 33% 传输量。规则：

- 同一张图只序列化一次；后续轮次用 `image_ref(anchor_id)` 占位，真图留在 L3，需要时按锚点重发（重发即新前缀内容，放在 VolatileTail 之前的最新位置）。
- 截图先降采样到模型推荐短边（如 768px）再编码，裁剪到关注区域而非全屏。
- 禁止把同一 base64 同时写进摘要和消息体（重复计费反面案例，见第六章）。
- 音频优先端侧转写为文本后只回灌文本；原始音频不进上下文。

## 五、复用与预算：把缓存当一级资源调度

### 命中率监控与诊断

`CacheHitLedger`（需读源码核实）应逐轮记录：`turn_id`、`model_id`、`prefix_hash`、`stable_prefix_tokens`、`input_tokens`、`cache_read_tokens`、`cache_write_tokens`、`cache_hit_ratio = cache_read / max(input-1,1)`、`miss_reason`。 miss_reason 至少区分：`prefix_changed`（本地 hash 与上一轮不同，自己的锅）、`ttl_expired`（间隔 > TTL）、`provider_evicted`（本地 hash 相同但服务端未命中，Gemini 的"尽力而为"逐出典型 [11]）、`model_or_tools_changed`、`first_turn`。

告警规则：`cache_low_streak_alert = 3`——连续 3 轮 `cache_hit_ratio < 0.5` 且 `miss_reason = prefix_changed` 时，在 logcat + `evals` 输出告警，并把 `PrefixStability.diff_first_byte` 打出来（第一个不同字节的偏移与前后 16 字节），定位是时间戳、工具顺序还是历史被改写。Anthropic 移植实践里正是用"指纹：哪一步、提示词哪一段、第一个不同的字节"把上万条不匹配收敛成少数 bug [15]，这套诊断可直接搬进 `PrefixStability`。

### KV cache 复用的端侧含义

端侧 runtime 的 KV cache 与上下文长度线性相关内存占用。建议：`ContextPolicy` 维护 `kv_slot_budget`，当 `computeTokens`（新增未命中部分）累计超过阈值或设备 `ActivityManager.getMemoryInfo()` 显示可用内存低于阈值时，主动触发压缩并释放旧 KV；压缩后第一次请求必然是 cache miss（前缀没变但历史段变了，若断点在历史段之前则前缀段仍命中——这就是为什么断点要放在 StablePrefix 末尾）。切换模型/量化档位时主动 `resetKV()` 并记一条 `CompactionBoundaryEvent(kind=MODEL_SWITCH)`，避免把旧 KV 误算成命中。

### 预算分配器：四级优先级与输出留白

`ContextBudgetAllocator`（需读源码核实）建议公式：

```
window        = model.contextWindow            // 128K 或 48K 档位，来自模型能力表
maxOut        = request.maxOutputTokens
reserve       = max(maxOut * 2, 4096)          // 压缩保留区：装得下"压缩请求自身 + 摘要"
safety        = ceil(window * 0.02)            // 序列化/分词误差垫
usableInput   = window - maxOut - reserve - safety
bucketTool    = min(usableInput * 0.35, 16_384) // 工具结果区硬上限
bucketHistory = usableInput - bucketTool - stablePrefixTokens - summaryTokens
```

优先级从高到低：① StablePrefix（不可裁，超了就报错而非静默截断）；② 未完成 tool_use 对与当前任务计划（不可裁）；③ 最近 N 轮全量（N 由剩余预算反推）；④ 摘要；⑤ 工具结果区（先冻结预览、再遮蔽、再落盘）；⑥ 最早的历史段（最后丢）。**任何一级都不允许挤占 `maxOut`**：输出被截断的 Agent 会产出半截 tool_use，比上下文溢出更糟。

档位错配是高频 bug：模型声明 128K 但服务端实际按 48K 限额（或反之），按 128K 组装的请求直接 400。对策：`ContextPolicy` 从首次响应的 usage 与错误信息里校准 `effectiveWindow`，校准前按保守档位（两者取小）运行，并记录 `window_calibrated_from` 字段。

`cache_read` 是否计入预算：计入 `wireTokens` 与 API 限流估算，不计入 `usableInput` 的裁剪压力，也不计入端侧 KV 槽位（云端情形）。一句话：**缓存命中让"同样窗口能装更多新信息"，而不是"占用更多预算"**。

## 六、反面案例与可转负向测试的形态

每条反面案例都应有一个"故意注入故障 → 断言被拦截"的负向测试。下表 14 条与第九章判据一一对应。

表5：反面案例 → 负向测试形态

| # | 反面案例 | 负向测试注入 | 期望断言 |
|---|---|---|---|
| 1 | 工具数组重排致整段失效 | 打乱 tools 顺序发两轮 | `prefix_hash_equal=false` 且 `CacheHitLedger.miss_reason=prefix_changed` 告警触发 |
| 2 | 压缩丢系统约束 | 摘要 prompt 诱导模型省略安全约束 | `system_constraints_present_after_compaction=true`，缺失则回滚 |
| 3 | tool_use 无配对 tool_result | 构造孤立 tool_use | `tool_use_tool_result_pair_integrity < 1.0` 时请求被 `CompactionGuard` 拒绝 |
| 4 | 边界落在 tool result 中间 | 随机 10,000 个边界偏移 | 全部吸附到段边界，`boundary_in_segment=0` |
| 5 | 大工具结果撑爆窗口 | 注入 1MB stdout | 落盘 + 预览 ≤2,048 字符，`wireTokens ≤ usableInput` |
| 6 | 动态时间戳入前缀 | 系统提示注入 `Instant.now()` | `prefix_volatile_fields=0`，时间只能在 VolatileTail |
| 7 | 压缩后重复重放旧结果 | 压缩后旧 tool_result 仍全量在消息里 | `duplicate_anchor_replay_count=0` |
| 8 | UTF-8 截断 | 在中文/emoji 中间切字节 | `valid_utf8=true`，100,000 次分块 |
| 9 | 摘要幻觉覆盖原始证据 | 摘要写入原文不存在的路径 | 摘要中每个锚点必须能在 L3 索引命中，`anchor_resolve_rate=1.0` |
| 10 | 低命中无告警 | 连续 3 轮命中 0 | `cache_low_streak_alert` 触发且含 diff_first_byte |
| 11 | 128K/48K 档位错配 | 声明 128K、服务端 48K | 保守档位生效，`effective_window=48K`，无 400 |
| 12 | 图片 base64 重复计费 | 同一图在摘要与消息各放一次 | `image_ref_dedup=true`，同图只序列化一次 |
| 13 | 压缩消耗 > 节省 | 对 800 token 历史触发压缩 | 闸门拒绝，`compaction_skipped_reason=below_roi` |
| 14 | 跨会话缓存串味 | 两个会话共用同一 prefix cache key | `session_id_in_prefix=0` 且 KV namespace 按 session 隔离，串味数=0 |

第 1 条值得展开：Kotlin 中工具若存在 `LinkedHashMap` 之外的容器，或 MCP 工具在后台线程注册完成顺序不定，`tools.map{...}` 的序列化顺序每次进程启动都可能不同。负向测试应故意用不同 insertion order 构造两次请求，断言 `PrefixStability.stablePrefixHash` 相同；若不同，`ContextWiringTest`（需读源码核实）应失败在 CI 的 unit-tests 阶段。

第 14 条在端侧尤其隐蔽：单进程多会话若共享同一个 ONNX/Llama 运行时实例，KV cache 可能跨会话复用导致"上一个会话的系统提示残留"。隔离判据是 session 切换时 `kvNamespaceId` 变化且强制 prefill 一次，而不是依赖内容 hash 碰撞避免。

## 七、12 个纯 Kotlin 可落地机制

以下机制全部可在 Android 13、无 root、无后端条件下实现：只用 Kotlin 标准库、`java.security.MessageDigest`、Room 或 `DataStore`、kotlinx.serialization 与文件 IO；不依赖任何 JVM 专属库或服务端组件。每项给出借鉴对象、最小形态、接线点（均为"建议接线到"，需读源码核实现有对象语义）与验证判据。

### M1 预填充前压缩闸门（Preflight Compaction Gate）

借鉴 Claude Code 的阈值压缩与 Codex 的自动压缩 [9][10]。最小形态：`ChatViewModel` 主循环在 `buildRequest()` 之后、发起模型调用之前，同步计算 `wireTokens`（用本地 tokenizer 或保守字符/token 上界估计），若 `wireTokens + maxOut > effectiveWindow - safety` 则挂起主循环、执行压缩、重算，最多重试 2 次，仍超限则降级为"只遮蔽 + 落盘"再试。接线点：`InLoopContextPolicy.shouldCompact()` → `CompactionGuard` → `CompactionLedger.begin()`。判据：`gate_no_overflow=1.0`（10,000 次随机长度输入无一次超窗请求被发出）、`gate_max_retry=2`。

### M2 copy-on-write 压缩账本

借鉴 LangGraph checkpoint 与 OpenHands 事件流可重放。最小形态：`CompactionLedger` 只追加记录 `CompactionRecord(id, sessionId, baseVersion, newVersion, boundaryEventId, beforeHash, afterHash, tokensBefore, tokensAfter, status)`；压缩在临时 state 上完成，校验通过后才以 `@Transaction` 原子写 `newVersion` 并切换 `currentVersion`；旧版本保留 N=3 代。判据：`compaction_rollback_diff=0`、`ledger_append_only=true`、`versions_retained=3`。

### M3 压缩边界事件 NDJSON

借鉴 ADK/OpenHands 的 event 流与 Manus 的"先写 notes 再删"。最小形态：每次压缩（含跳过、失败、回滚）向 `filesDir/ctx-events/<sessionId>.ndjson` 追加一行：`{"ts_epoch":…,"session_id":…,"event_id":…,"kind":"COMPACT|SKIP|ROLLBACK|MODEL_SWITCH","boundary_segment_id":…,"segment_snap":0,"tokens_before":…,"tokens_after":…,"prefix_hash":…,"anchor_ids":[…]}`。注意 ts 只进事件日志，永不进请求。判据：`ndjson_valid_lines=1.0`（100,000 行可逐行解析）、`event_before_state_swap=true`。

### M4 可恢复锚点清单

借鉴 Manus"留 URL / 留沙箱路径"与 MemGPT 分页 [2][5]。最小形态：`RecoverableAnchor(anchorId, kind=FILE|URL|BLOB|IMAGE, sandboxPath, sha256, byteSize, charCount, createdAtTurn, pinned)` 存 Room；消息里只出现 `anchor_id` 与一行摘要。提供 `ctx_read(anchor_id, offset, limit)` 工具（定义恒定）。判据：`anchor_resolve_rate=1.0`、`anchor_orphan_count=0`（无指向已清理 blob 的锚点）、LRU 清理前先确认无 pinned 引用。

### M5 前缀指纹与逐字节稳定性校验

借鉴 Manus"确定性序列化"与 Anthropic 移植的"指纹"诊断 [2][15]。最小形态：`PrefixStability.fingerprint(request): String` 对 `StablePrefix` 的**最终序列化字节**（不是对象）做 SHA-256，并与上一轮比较；不等时记录 `diff_first_byte` 与 `volatile_field_hint`。序列化必须显式排序：工具按 name、JSON 用确定字段顺序、无 `HashMap` 迭代、无 locale 依赖格式化（用 `Locale.ROOT`）。判据：`prefix_hash_equal_20_rounds=true`、`prefix_volatile_fields=0`、`serializer_locale_root=true`。

### M6 缓存命中账本与低命中告警

见第五章。最小形态：`CacheHitLedger.record(usage)` 从响应 usage 解析 `cache_read_input_tokens` / `prompt_tokens_details.cached_tokens` / `cached_content_token_count`（按 provider 适配器），计算 hit ratio 与 miss_reason，连续 3 轮低命中发 `Log.w` + UI 角标 + eval 失败。判据：`cache_low_streak_alert=3`、`miss_reason_classification_accuracy ≥ 0.95`（用 200 条标注样本）、`ledger_round_complete=1.0`。

### M7 工具结果落盘 + 冻结预览

借鉴 OpenRouter 头尾截断与 SWE-agent ACI [4][13]。最小形态：`ToolResultTrim.trim(raw, limits)`：≤`ToolResultLimits.inlineChars`(默认 512) 原样内联；≤`frozen_preview_chars`(2,048) 头 1,024 + 尾 512 + 省略标记；更大则落盘 + 同上预览 + anchor。冻结后同 anchor 复用同一预览字节。空输出返回固定短句。判据：`frozen_preview_chars ≤ 2048`、`frozen_preview_byte_stable_across_20_rounds=true`、`valid_utf8=true`。

### M8 观察遮蔽（三级阶梯）

借鉴 Manus 可恢复压缩与 Letta 分页 [2][5]。最小形态：`ObservationMask.mask(segment, ageTurns)` 按年龄返回 FULL / PREVIEW / PLACEHOLDER 三种表示，消息 role、tool_use id、exit code、anchor 永不变。判据：`mask_preserves_schema=1.0`、`mask_token_reduction ≥ 0.85`（对 >2,048 字符观察）、`pair_integrity_after_mask=1.0`。

### M9 动态片段后置（Volatile Tail）

借鉴 Manus"别把 timestamp 放系统提示开头"与 OpenRouter 实测 [2][4]。最小形态：请求组装器强制分段顺序 `StablePrefix → AppendOnlyHistory → VolatileTail`；`VolatileTail` 容纳当前时间（精确到分钟即可，减少变化频率）、sessionId（其实也不该变，放这里只为隔离）、剩余预算提示、当前 cwd、设备状态。编译期用 `@MustBeLast` 约定 + 单测断言 `StablePrefix` 中不含 `Instant|UUID|Random|currentTime|sessionId` 字样。判据：`prefix_volatile_fields=0`、`tail_only_volatile=true`。

### M10 预算分配器按输出上限留白

见第五章公式。最小形态：`ContextBudgetAllocator.allocate(window, maxOut, stableTokens, summaryTokens, toolPendingTokens): Budget`，返回各桶上限与 `reserve = max(maxOut*2, 4096)`；`DeferredToolBudget` 决定哪些工具结果延后到 L3。判据：`compaction_reserve_tokens ≥ max_output_tokens*2`、`sum(buckets)+maxOut+safety ≤ effectiveWindow`、`bucket_priority_monotonic=true`。

### M11 压缩节省 A/B 度量

最小形态：按 sessionId 哈希把会话分 A（混合压缩）/ B（仅遮蔽+落盘）两组，记录每轮 `wireTokens`、`computeTokens`、任务成功率、轮数；`evals/context-engineering-acceptance.md` 输出 `token_saving_ab`、`success_rate_delta`。判据：`token_saving_ab ≥ 0.40`（长任务 ≥20 轮样本，≥100 会话）、`success_rate_delta ≥ -0.02`、`compression_net_positive=true`（净节省 > 压缩自身 C）。

### M12 压缩失败原子回滚 + 配对校验器

最小形态：`CompactionGuard.validate(before, after)` 依次检查：system 约束 hash 相等、StablePrefix hash 相等、tool_use/result 配对、anchor 可解析、after  token ≤ before token × 0.6、无重复 anchor。任一失败 → 丢弃临时 state、`CompactionLedger.mark(ROLLBACK)`、发 M3 事件、继续使用旧 state，主循环不中断。判据：`compaction_rollback_diff=0`、`pair_integrity=1.0`、`rollback_latency_ms < 50`（纯内存切换）、`fault_injection_rollback_rate=1.0`（注入 1,000 次故障全部回滚）。

### 接线总表

表6：12 个机制与待核实对象的建议接线（现状均需读源码核实）

| 机制 | 主要接线对象 | 次要接线 | 落盘位置 |
|---|---|---|---|
| M1 闸门 | InLoopContextPolicy | ChatViewModel 主循环 | 无 |
| M2 账本 | CompactionLedger | ContextLedger | Room ctx_compaction |
| M3 事件 | CompactionBoundaryEvent | CompactionLedger | filesDir/ctx-events/*.ndjson |
| M4 锚点 | RecoverableAnchor | ToolResultTrim | Room ctx_anchor + 沙箱 blobs |
| M5 指纹 | PrefixStability | ContextWiringTest | 内存 + eval 输出 |
| M6 命中账本 | CacheHitLedger | ContextLedger | Room ctx_usage |
| M7 落盘预览 | ToolResultTrim / ToolResultLimits | DeferredToolBudget | 沙箱 /workspace/.minis/ctx |
| M8 遮蔽 | ContextPolicy | InLoopContextPolicy | 无 |
| M9 后置 | ContextPolicy（组装器） | PrefixStability | 无 |
| M10 预算 | ContextBudgetAllocator | DeferredToolBudget | DataStore 配置 |
| M11 A/B | ContextLedger | evals 脚本 | evals/context-engineering-acceptance 输出 |
| M12 回滚 | CompactionGuard | CompactionLedger | 事件 NDJSON |

`docs/context-engineering.md` 与 `docs/config.md` 应同步补上阈值字段（`compaction.reserve_multiplier=2.0`、`tool_result.frozen_preview_chars=2048`、`tool_result.inline_chars=512`、`cache.low_streak_alert=3`、`window.conservative_tier=48K`），`docs/research/context-engineering-research.md` 若存在则把本文作为新版归档（需读源码核实现有文档内容，避免字段重名）。

## 八、16 维对照维度表与打分锚点

打分口径：0 = 无机制；3 = 有硬编码启发式；5 = 有配置化策略且有单测；7 = 有账本/事件可观测 + 负向测试；9 = 满足强制举证；10 = 9 级 + 线上 A/B 持续验证且含自动调参。9.0+ 必须附可复现证据，证据由 `evals` 与 unit test 产出，不接受人工判断。

表7：16 维对照（顶尖做法 / 落地改进点 / 锚点 / 9.0+ 强制举证）

| 维度 | 顶尖做法 | Minis-Agent 落地改进点 | 0–10 锚点 | 9.0+ 强制举证 |
|---|---|---|---|---|
| 1 前缀稳定性 | Manus 确定性序列化、只追加 [2] | M5 指纹 + diff_first_byte | 0无/5哈希/7哈希+告警/9举证 | 20 轮 `prefix_hash_equal_20_rounds=true`，含进程重启后 |
| 2 缓存断点与 TTL | Anthropic 显式断点、OpenAI 128 增量 [10] | StablePrefix 末尾断一点，历史段断一点 | 0无/5单断点/7双断点+TTL计时 | 断点位置跨 20 轮不变；TTL 边界前后命中率曲线可复现 |
| 3 压缩触发与阈值 | Claude Code 窗口占比阈值 [9] | M1 按 `maxOut×2` 留白触发 | 0无/5固定比例/7动态+ROI闸门 | 10,000 次随机长度无溢窗；`compaction_skipped_reason` 可追溯 |
| 4 压缩保留语义 | Manus 留句柄、Claude 留约束 [2] | 摘要模板固定段：约束/目标/决策/失败/待办 | 0无/5自由摘要/7结构化模板+校验 | `system_constraints_present=1.0`（1,000 次对抗摘要） |
| 5 边界事件与锚点 | Manus 可恢复、ADK event 流 [2] | M3 NDJSON + M4 锚点清单 | 0无/5日志/7结构化事件+可恢复 | `anchor_resolve_rate=1.0`；10 万行 NDJSON 可回放重建状态 |
| 6 配对完整性 | 各框架以 message/event 为原子 | 段级压缩 + M12 校验器 | 0无/5按消息/7段级+校验 | 10,000 次随机边界 `tool_use_tool_result_pair_integrity=1.0` |
| 7 裁剪与冻结预览 | SWE-agent ACI、OpenRouter 头尾 [4][13] | M7 落盘 + 冻结 2,048 | 0无/5截断/7落盘+锚点+冻结 | `frozen_preview_chars ≤2048` 且 20 轮字节不变 |
| 8 观察遮蔽 | Manus 可恢复、Letta 分页 [2][5] | M8 三级阶梯 | 0无/5全删/7占位符保结构 | `mask_preserves_schema=1.0`，缩减 ≥85% |
| 9 动态片段隔离 | Manus 前缀稳定铁律 [2] | M9 三段式组装 + 静态检查 | 0混排/5约定/7编译期+单测 | `prefix_volatile_fields=0`（AST 扫描 + 运行时双检） |
| 10 预算分配与输出留白 | Codex 超阈值自动压缩 [10] | M10 四级桶 + reserve | 0无/5单上限/7分桶+留白 | `reserve ≥ maxOut*2`；档位错配 0 次 400 |
| 11 缓存命中可观测 | Gemini cached_content_token_count [11] | M6 账本 + 低命中告警 | 0无/5记 usage/7分类 miss_reason | 200 条标注样本分类准确率 ≥0.95；告警召回 1.0 |
| 12 压缩原子回滚 | LangGraph checkpoint、OpenHands 重放 | M2 COW + M12 | 0无/5备份文件/7COW版本 | 1,000 次故障注入 `compaction_rollback_diff=0` |
| 13 多模态 token 控制 | 各 provider 分块计费 | 降采样 + image_ref 去重 | 0无/5压缩图片/7引用去重 | 同图序列化次数=1；单图 token ≤ 预算 10% |
| 14 token 节省可度量性 | Anthropic harness 实测成本 [15] | M11 A/B 分组 | 0无/5记总数/7分组A/B | `token_saving_ab ≥0.40`，≥100 会话，成功率不降 >2pp |
| 15 跨会话隔离 | 供应商按 API key/项目隔离 | session KV namespace + prefix 不含 sessionId | 0共享/5分文件/7分 namespace | 并发 2 会话串味数=0（10,000 次切换） |
| 16 编码与截断安全 | 确定性序列化要求 [2] | 码点边界截断 + Locale.ROOT | 0字节切/5字符切/7码点+校验 | 100,000 次随机分块 `valid_utf8=true` |

使用方式：每项由 `ContextWiringTest` 与 `evals/context-engineering-acceptance.md` 自动产出分值与证据文件路径，写入 `docs/context-engineering.md` 的评分表；低于 7 的维度必须挂 issue，9.0+ 无举证的一律降为 7。

## 九、30 条可转 unit test / eval 的判据

以下字段名可直接作为断言键；unit test 跑在 JVM（Robolectric 或纯 JVM 模块），长稳性项跑在 `evals` 与 device-smoke API 33。

### 前缀与缓存（1–7）

1. `prefix_hash_equal_20_rounds=true`：同一会话连续 20 轮，`PrefixStability.stablePrefixHash` 全等；第 21 轮模拟进程重启后仍等。
2. `prefix_volatile_fields=0`：对 `StablePrefix` 序列化字节做正则/AST 扫描，`Instant|UUID|Random|System.currentTimeMillis|sessionId` 命中数为 0。
3. `tools_sorted_by_name=true`：工具数组 name 序列等于其字典序排列，打乱注册顺序 100 次结果一致。
4. `cache_low_streak_alert=3`：连续 3 轮 `cache_hit_ratio<0.5` 且 `miss_reason=prefix_changed` 时告警计数 ≥1，且告警含 `diff_first_byte`。
5. `miss_reason_classification_accuracy≥0.95`：200 条标注 usage 样本分类正确率。
6. `cache_read_counted_in_wire_only=true`：`cache_read_tokens` 进入 `wireTokens`、不进入 `computeTokens` 与 `usableInput` 裁剪压力。
7. `ttl_renewal_before_expiry=true`：距上次写入 <TTL×0.8 时发起下一轮，命中率 ≥0.9（可 mock provider）。

### 压缩与配对（8–15）

8. `tool_use_tool_result_pair_integrity=1.0`：压缩前后遍历消息，孤立 tool_use 与孤立 tool_result 均为 0。
9. `boundary_in_segment=0`：10,000 个随机边界偏移全部吸附到 `TurnSegment` 边界，`segment_snap` 有记录。
10. `pending_tool_use_never_compacted=true`：未完成 tool_use 始终在 HotTail，压缩前后字节相同。
11. `system_constraints_present_after_compaction=true`：对抗摘要（提示模型省略约束）1,000 次，约束 hash 不变。
12. `compaction_reserve_tokens ≥ max_output_tokens*2`：所有 allocate() 调用断言。
13. `compaction_trigger_when_remaining_lt_reserve=true`：剩余 < `reserve+safety` 时必触发 M1。
14. `compaction_skipped_reason=below_roi`：待压区 <4,000 token 时不调用模型摘要，只遮蔽。
15. `compaction_rollback_diff=0`：注入摘要超时/非法 JSON/配对破坏/锚点缺失 4 类故障各 250 次，回滚后 state 与压缩前字节一致，一致率 1.0。

### 裁剪、遮蔽与编码（16–21）

16. `frozen_preview_chars ≤ 2048`：所有落盘结果的预览长度上限，头 1,024 + 尾 512 + 标记。
17. `frozen_preview_byte_stable_across_20_rounds=true`：同一 anchor 的预览 20 轮字节相同。
18. `valid_utf8=true`：中/英/emoji/组合字符混合样本 100,000 次随机分块截断，逐块 `CharsetDecoder(REPORT)` 不抛异常且无 U+FFFD 新增。
19. `mask_preserves_schema=1.0`：遮蔽后 role、tool_use id、exit code、anchor 字段齐全。
20. `mask_token_reduction ≥ 0.85`：对 ≥2,048 字符观察遮蔽后估算 token 降幅。
21. `long_path_stack_denoise=true`：路径转沙箱相对路径，堆栈 ≤8 帧且只含项目包帧。

### 预算、多模态与隔离（22–26）

22. `sum(buckets)+maxOut+safety ≤ effective_window`：10,000 组随机 (window, maxOut, stableTokens) 全部成立。
23. `effective_window=min(declared, calibrated)`：模拟 128K 声明/48K 服务端，请求不超 48K，400 错误数=0。
24. `image_ref_dedup=true, images_serialized_per_turn ≤1`：同一图 hash 在请求中只出现一次。
25. `image_downsample_short_edge ≤768`：截图编码前短边上限，单图估算 token ≤ `usableInput*0.10`。
26. `cross_session_leak_count=0`：两会话并发切换 10,000 次，`kvNamespaceId` 每次切换变化且首轮 `cache_read_tokens=0`。

### 度量与工程化（27–30）

27. `token_saving_ab ≥ 0.40` 且 `success_rate_delta ≥ -0.02`：≥100 会话、≥20 轮长任务，A=混合压缩、B=仅遮蔽落盘，按 sessionId 哈希分组。
28. `compression_net_positive=true`：`(T−S)×R > C` 在 ≥90% 被压缩事件上成立，C 含压缩请求自身 token。
29. `ndjson_valid_lines=1.0` 且 `event_before_state_swap=true`：100,000 行事件可逐行解析，事件落盘早于 state 切换。
30. `ci_gates_green=true`：unit-tests（含上述 JVM 用例）、evals（含 A/B 与长稳项）、assemble、device-smoke（API 33，PRoot 沙箱可执行 `echo`/`cat` 一轮闭环）、secret-scan、mcp-protocol（工具注册顺序稳定）、web-toolchain 全绿；`ContextWiringTest` 覆盖 M1/M5/M10/M12 全部接线断言。

## 十、实施顺序与取舍建议

第一阶段（低风险、高收益，建议先上）：M5 前缀指纹 + M9 动态后置 + M7 工具结果落盘冻结 + M10 预算留白。这四项不调用模型、不改语义，直接把缓存命中从"看运气"变成"可断言"，且能立刻消掉反面案例 1/5/6/11/12。判据 1–7、16–18、22–23 应先进 `ContextWiringTest` 与 CI unit-tests。

第二阶段：M8 观察遮蔽三级阶梯 + M4 锚点清单 + M3 事件 NDJSON。此时压缩还没引入模型调用，但历史已经天然轻量，很多会话根本不需要摘要压缩——这是端侧最划算的状态。判据 8–10、19–20、29。

第三阶段：M2 COW 账本 + M12 原子回滚 + M1 预flight 闸门 + M11 A/B。压缩器才是真正引入复杂度的部分，必须在前两阶段的可观测性之上做，否则无法判断压缩是赚是亏。判据 11–15、27–28。

取舍上三条明确建议：其一，端侧优先"遮蔽 + 落盘"而非"模型摘要"，因为摘要要额外一次模型调用，在端侧是实打实的延迟与耗电，云端才划算；其二，工具集保持恒定，用提示约束代替增删工具，这是保住前缀的最便宜手段 [2]；其三，压缩阈值宁早勿晚，Claude Code 把 1M 机型压到 400K 触发的方向说明"少带历史"的边际收益通常大于"多留细节" [9]，但阈值必须由 M11 的 A/B 数据校准，不靠直觉。

证据边界说明：Anthropic/OpenAI/Gemini 官方文档页与 LangGraph/OpenHands/ADK 仓库源码在本次无法直连核验，相关数值（断点上限、最小块、128 增量、4,096 门槛、2,050 尾部重算、各框架参数名）均标注为需以官方文档/仓库当期源码复核，未作为打分基线；Claude Code 阈值、SWE-agent ACI、CodeAct 步骤数、aiXcompact 压缩比来自二手或厂商自评，已降级标注。Manus 与 MemGPT 的结论有原文/论文支撑，可直接作为设计依据。

## 引用来源

[1] https://manus.im/blog/Context-Engineering-for-AI-Agents-Lessons-from-Building-Manus
> 我们的压缩策略始终设计为可恢复的。例如，只要保留URL，网页内容就可以从上下文中移除；如果沙盒中仍然保留文档路径，则可以省略文档内容。

[2] https://manus.im/blog/Context-Engineering-for-AI-Agents-Lessons-from-Building-Manus
> Keep your prompt prefix stable. … A common mistake is to include a timestamp at the beginning of the system prompt … Avoid modifying previous actions or observations. Ensure your serialization is deterministic.

[3] https://manus.im/blog/Context-Engineering-for-AI-Agents-Lessons-from-Building-Manus
> 具有相同前缀的上下文可以利用KV缓存,这大大减少了首个token的生成时间(TTFT)和推理成本

[4] https://www.163.com/dy/article/LD8JNNU605561FZQ_pdya11y.html
> 把时间戳写在系统提示词开头,缓存利用率直接掉到0%;把它挪到末尾,输入token的95%都能命中缓存。token用量一模一样,账单差了约7.8倍。……长结果只保留开头和末尾各800字符,中间省略

[5] https://arxiv.org/abs/2310.08560
> propose virtual context management, a technique drawing inspiration from hierarchical memory systems in traditional operating systems that provide the appearance of large memory resources through data movement between fast and slow memory.

[6] https://stcn.com/article/detail/4103775.html
> 以旗舰模型DeepSeek-V4-Pro为例,高峰时段:每百万tokens输入(缓存未命中)9元、输出27元,缓存命中输入0.3元。低谷时段:每百万tokens输入(缓存未命中)4.5元、输出13.5元,缓存命中输入低至0.15元。

[7] http://m.ce.cn/bwzg/202608/t20260806_3132197.shtml
> deepseek-v4-flash模型百万tokens输入(缓存命中)0.02元,百万tokens输入(缓存未命中)1元,百万tokens输出2元;deepseek-v4-pro模型百万tokens输入(缓存命中)0.025元

[8] https://www.jiemian.com/article/13247431.html
> 当请求部分模型命中缓存时,命中的输入Token将按cached_token计费,单价从调价前input_token单价的40%调整到input_token单价的20%

[9] https://www.163.com/dy/article/LD7I3CQN05561FZF_pdya11y.html
> 多数原生支持1M窗口的模型,默认压缩窗口从接近1M下调到约400K,实际在内容达到376K时触发压缩。……切回后实际会在967K时触发自动压缩。

[10] https://m.thepaper.cn/newsDetail_forward_32483860
> 缓存命中仅适用于提示词内的精确前缀匹配……在对话中途更改可用工具、切换模型或修改沙盒配置都可能使缓存失效……当Token计数超过阈值时,Codex会自动压缩对话

[11] https://www.sohu.com/a/1111882317_355140
> Gemini4的隐式缓存的最低输入门槛为4096个Token……还存在一个2050Token的尾部重计算机制……cachedContentTokenCount字段缺失意味着此次请求没有使用任何隐式缓存

[12] https://www.jiemian.com/article/15320807.html
> aiXcompact-4B 可将历史上下文平均压缩至原长度的25.89%,为下一轮Agent调用腾出足量的上下文空间。

[13] https://thepaper.cn/newsDetail_forward_26912032
> 提供了一个特制的文件查看器,并为文件编辑器添加了滚动查看和文件内搜索的功能。结果显示,这个查看器在每次只展示100行代码时效果最佳。

[14] https://thepaper.cn/newsDetail_forward_30109429
> 平均而言,论文显示代码行动比JSON少30%的步骤,这意味着生成的token也相应减少。

[15] https://www.163.com/dy/article/LDARAN4L05561FZF_pdya11y.html
> 指纹:每个差异记成一条小记录——哪一步、提示词哪一段、第一个不同的字节、两边输出长度。

[16] https://thepaper.cn/newsDetail_forward_24973913
> 利用 LLM 智能体函数调用能力的最新进展,设计出了一个受 OS 启发､用于虚拟上下文管理的 LLM 系统 ——MemGPT
