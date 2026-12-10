# 端侧 AI Agent 主循环顶尖架构与 Minis-Agent 落地方案

## 摘要

顶尖 Agent 主循环的共同点不是“更聪明的提示词”，而是把循环做成显式、可中断、可恢复的状态机：OpenAI Agents SDK 把一轮定义为“模型调用→工具调用→回灌→再调用”，超过 `max_turns` 抛 `MaxTurnsExceeded`，最终输出必须是无工具调用的文本 [3]；LangGraph 在每个超步落检查点，`interrupt()` 恢复时**整节点重跑**，因此中断前的副作用必须幂等 [1][2]；ADK 的 `LoopAgent` 自身不决定何时停，必须由 `max_iterations` 或子代理 `escalate` 提供终止信号 [4]。

对 Minis-Agent 这类“模型只决定下一步、执行在 PRoot Ubuntu aarch64 沙箱内”的形态，最合适的组合是：ReAct 单步循环为骨架 + CodeAct/ACI 式紧凑工具契约 + LLMCompiler 式小 DAG 并行（受沙箱单写者约束）+ LangGraph 式 checkpoint/WAL 恢复 + Manus 式前缀稳定与只追加上下文 [5][9]。端侧特有硬约束是：Kotlin 协程取消是协作式的，不检查取消点的 shell 会继续跑 [15]；进程被 LMK 杀死后，只有落盘的 effect log 能证明“这条命令到底执行过没有”。

本文给出 10 个可纯 Kotlin/JVM 落地的机制、14 维对照表（含 9.0+ 强制举证）、15 类反面案例的可转负向测试形态，以及 26 条带字段名和数值的验收判据。所有对 Minis-Agent 现有对象的描述均为“需读源码核实”，不构成已实现声明。

## 一、主循环范式谱系与每轮调用账本

主循环范式的差异可以归结为五个可测量量：一轮里几次模型调用、工具是否并行、失败如何回灌、谁决定终止、状态存在哪。下表按这五维拆开各主流范式，后面逐项说明对 Minis-Agent 的取舍。

表1：主流范式在一轮循环内的模型调用与终止语义差异明显

| 范式 | 每轮模型调用 | 工具并行 | 失败回灌方式 | 终止判定 | 状态存放 |
|---|---|---|---|---|---|
| ReAct | 1次（ thought+action 同块） | 不原生并行 | observation 文本追加 | 模型给 final answer | 消息数组 |
| Plan-and-Execute | 1次计划+每步0~1次执行 | 步骤串行 | 重规划或对执行器报错 | 计划耗尽/Replanner 判定 | 计划列表 |
| LLMCompiler | 1次 planner+1次 join | DAG 内并行 | 依赖任务标记 failed 并 replan | DAG 收敛 | 任务图 |
| Reflexion | Actor+Evaluator+Reflection 共3次 | 否 | 反思文本进 episodic memory | Evaluator 通过或 trial 用尽 | 反思记忆 |
| ToT / GoT | 每扩展节点1次+每次评估1次 | 分支可并行 | 回溯到父节点 | 搜索预算/找到解 | 搜索树 |
| Voyager | 1次决策+失败时1次技能新增 | 否 | 错误信息+技能库检索 | 任务完成或 curriculum 用尽 | 技能库文件 |
| SWE-agent ACI | 1次 | 否（单命令） | 紧凑 ACI 反馈 | 提交/测试通过 | 文件+历史 |
| CodeAct / OpenHands | 1次生成代码 | 代码内自并行 | stdout/stderr+traceback | 代码不再含 action | 事件流 |
| Claude Code loop | 1次（可含 thinking+多 tool_use） | 同块内并行 | tool_result 块逐条回灌 | stop_reason 非 tool_use | 会话记录+文件 |
| Codex CLI | 1次 | 受审批策略约束 | 执行结果回灌 | final output/审批拒绝 | rollout 文件 |
| Manus | 1次+压缩时额外1次 | 有界并行 | 保留错误原文 | todo 全完成/步数上限 | 文件系统 todo.md |
| LangGraph ReAct | 1个 LLM 节点+1个 tool 节点 | tool 节点内可并行 | ToolNode 产出 ToolMessage | 条件边路由 END | checkpoint |
| Agents SDK | 1次/turn | 工具并发执行 | 结果追加后重跑循环 | final_output/max_turns/handoff | session |
| ADK LoopAgent | 每子代理各1次 | ParallelAgent 扇出 | 子代理 event 回传 | max_iterations/escalate | session state |

### ReAct 是骨架，不是完整调度器

ReAct 的原始贡献是“推理轨迹与动作交错生成”，推理帮助模型跟踪计划和处理异常，动作从外部环境取回真实信息以降低幻觉 [6]。它的一轮只有一次模型调用，工具结果以 observation 文本追加。对端侧而言这是最省的模型调用数，但 ReAct 本身没有预算、没有终止裁决器、没有持久化语义——这三层必须由 harness 补上。Minis-Agent 应以 ReAct 为循环体，把 `TurnBudget` / `TurnDecision`（需读源码核实其字段与裁决顺序）做成循环外的唯一裁决点，而不是让模型自己决定“还要不要继续”。

### Plan-and-Execute 与 LLMCompiler 是同一条轴的两端

Plan-and-Execute 用一次调用产出完整计划，再逐步执行，代价是计划僵化、_env 变化后需重规划。LLMCompiler 把计划升级为 DAG：Function Calling Planner 产出任务图，Task Fetching Unit 派发，Executor 并行执行，论文报告最高 3.7× 延迟加速与 6.7× 成本节省 [7]。对 Minis-Agent 的关键约束是：沙箱是单个 PRoot 实例，并行“读”安全，并行“写同一路径/同一包管理器”不安全。因此可落地形态是“LLMCompiler 的 DAG + 单写者资源锁”，而不是无限制并行。模型一次给出 `tools` 数组时，`ExecutionCoordinator`（需读源码核实）应先做依赖与冲突分析，把冲突节点降级为串行，而不是拒绝执行。

### Reflexion、ToT、Voyager 在端侧只取“廉价片段”

Reflexion 每轮试验要 Actor、Evaluator、Self-Reflection 三次模型调用，并把反思写进 episodic memory；ToT 要为每个候选思考再做一次状态评估并支持回溯，Game of 24 上从 CoT 的 4% 提到 74% [8]，但调用量是 ReAct 的一个数量级以上。这两种在手机上都不适合做主循环，只适合做成“失败 3 次后的一次性反思”：把最近一次错误的 exit code、stderr 尾部、已尝试命令摘要压成 ≤512 token 的 reflection 注入下一轮，且只做一次，不进搜索。Voyager 的技能库思想则很适合端侧：把成功的复合操作（如“装包→配置→跑测试”）写成沙箱内脚本存到技能目录，由 `ToolSearch`（需读源码核实其召回方式）检索，避免每次重新生成长命令。

### ACI、CodeAct 与两个编码 CLI 的共同教训：工具面要窄、反馈要短

SWE-agent 的核心结论是接口设计本身显著影响 agent 能力，自定义 ACI 让模型更会编辑文件、浏览仓库、跑测试 [10]。CodeAct 让模型直接产出可执行 Python，用控制流与包生态替代大量原子工具，并在多轮中根据执行反馈修正动作 [11]。Claude Code 的 agentic loop 与 Codex CLI 都收敛到“一个通用 shell/代码工具 + 少量专用工具 + 紧凑反馈”，且终止由 `stop_reason`/最终输出决定，而非模型自称完成。对 Minis-Agent 的直接含义：`ToolRegistry` 不宜膨胀到几十个细粒度工具；应保留 `shell`、`file_read/write`、`browser`、`memory` 四个面，命令组合交给模型在沙箱内完成，同时用 ACI 式规则约束输出（默认只回传末 N 行、错误必带 exit code 与命令回显）。Codex CLI 的具体审批与取消实现本文未取到一手源码佐证，相关细节按二手处理，不作为评分基线。

## 二、框架级参考实现的终止、恢复与编排语义

三个最常被借鉴的框架在“谁有权停止循环”和“恢复后重跑什么”上给出了可直接抄的契约，这是 Minis-Agent 状态机设计的真正模板。

### OpenAI Agents SDK：turn 是最小的可裁决单位

Agents SDK 的 Runner 循环写得很直白：调用 LLM；若产出 `final_output`（有符合类型的文本且无工具调用）则结束；若 handoff 则切换当前 agent 并重跑循环；若产出工具调用则执行、追加结果、重跑循环；超过 `max_turns` 抛 `MaxTurnsExceeded`，传 `max_turns=None` 可关闭限制 [3]。它还能注册 `error_handlers`，键为 `"max_turns"`、`"model_refusal"`、`"invalid_final_output"`，即把“预算耗尽”和“模型拒绝”变成可降级的分支而不是异常崩溃 [3]。`tool_use_behavior` 决定工具结果是回灌模型还是直接结束 run；guardrails 分 `input_guardrails`（仅在首条用户输入跑）与 `output_guardrails`（仅在最终输出跑）[2]。

对 Minis-Agent 的启示有两点。第一，`max_turns` 是硬上限而非软提示，且超限要产出结构化终态（如 `TurnDecision.Exhausted(max_turns)`）而不是抛异常到 UI。第二，SDK 的 guardrail 只在入口和出口跑，这对端侧不够——沙箱命令的风险检查必须在**每次工具调用前**跑（见第六章 G9）。handoff 语义可映射为子代理：子 run 拿到独立预算与独立上下文，结束时只回摘要，主 run 的 turn 计数只加 1。

### LangGraph：检查点在超步边界，恢复从节点开头重跑

LangGraph 的 checkpointer 按 `thread_id` 持久化图状态，支持会话连续、human-in-the-loop、时间旅行与容错；`MemorySaver`/`InMemorySaver` 进程重启即全丢，生产必须用持久化实现（端侧对应 SQLite/Room）[1]。`interrupt()` 可在节点任意位置暂停并保存状态，恢复时用 `Command(resume=...)` 把外部输入送回原调用点；但官方文档明确写着：恢复时运行时**从节点开头重启整个节点**，不会从 `interrupt` 那一行继续，因此中断前执行过的副作用会再跑一次，要求副作用幂等、不要把 `interrupt` 包在 try/except 里、不要重排节点内 `interrupt` 顺序 [2]。

这条语义对 PRoot 沙箱是决定性的：如果“执行 shell”节点内部先写文件再 interrupt 等审批，恢复后写文件会重放。正确做法是把节点切到“准备（纯计算、可重跑）→ interrupt → 执行（单次、带 effect id）”三段，执行段入口先查 effect 表。官方文档还提示长会话中 checkpoint 会累积、需裁剪保留策略，子图状态更新对父图可能不可见，需经 Store 或显式写父检查点 [1]——对应 Minis-Agent 的 `ContextLedger` 与子代理结果归并必须显式写回主账本。

### Google ADK：循环本身不判断停止

ADK 的 `LoopAgent` 文档明确：“LoopAgent 自身不天然决定何时停止循环，必须实现终止机制”，常用 `max_iterations`（Python 默认 `None`，即只靠升级信号停），或由子代理发出 `escalate=True` 事件（内置 `exit_loop` 工具可代设该标志）[4]。ParallelAgent 负责扇出、SequentialAgent 负责流水线。对端侧的价值是把“停止”做成**数据**而非控制流：子代理产出的 `LoopSignal.Stop/Continue/Escalate` 由主循环统一裁决，与 `TurnDecision` 合并成单一优先级表，避免每个工具各自决定停不停。

### Anthropic 的 tool use + thinking 交错：一轮可以多次模型推理

交错思考（interleaved thinking）允许 Claude 在**同一个 assistant turn 内、工具调用之间**继续思考，先对上一个 tool_result 推理再决定下一个动作；旧型号需 `interleaved-thinking-2025-05-14` beta 头，部分新型号手动模式不支持、需切自适应思考，且要求回传时保留 thinking blocks [13]。这意味着“一轮=一次模型调用”只对不支持交错的模型成立；Minis-Agent 的 turn 计数应定义为“一次完整的模型响应（含其内所有 tool_use 块）”，而不是“一次 HTTP 请求”，否则provider 切换后预算口径会漂移。端侧小模型通常不支持交错，降级路径要显式把多工具块拆成多个 turn 并相应扣预算。

## 三、调度与推理组织：预算、停止优先级、并行与错误

调度层的核心不是“多聪明”，而是把每一种资源都变成可计数、可比较、可强制截断的量，并让停止裁决只有一处。

### 多维预算与停止条件优先级

单一 `max_turns` 挡不住端侧最常见的死法：模型每轮只调一个很快的 `echo`，turn 没超但墙钟和 token 已经烧穿；或单次工具输出 2MB 直接把上下文撑爆。预算必须是多维且“任一维触顶即停”。建议 `TurnBudget` 字段（需读源码核实现有字段，缺失则补齐）：`max_turns=64`、`wall_ms=1_800_000`、`total_tokens=120_000`、`output_tokens_per_turn=4_096`、`max_tool_calls=128`、`consecutive_failures=5`、`max_retries_per_call=3`、`max_result_bytes=65_536`、`max_parallel_tools=4`、`subagent_depth=2`。墙钟以 `SandboxBudgetClock`（需读源码核实）为唯一时间源，不用 `System.currentTimeMillis`（会被系统时钟调整扰动）。

停止裁决优先级必须写死并单测：CANCELLED（用户/系统取消）> FATAL（越权、secret 泄露、审计链断裂）> BUDGET_EXHAUSTED（任一维触顶）> GUARDRAIL_BLOCK > CONTEXT_UNRECOVERABLE（压缩后仍超窗）> PROVIDER_UNAVAILABLE（所有 fallback 失败）> MODEL_FINAL（无工具调用的文本）> CONTINUE。关键原则：**工具结果永远不能覆盖更高优先级的停止决定**——即工具返回“任务完成啦”文本不影响 `TurnDecision`，只有模型响应无 tool_call 且 guardrail 通过才算 MODEL_FINAL。这也是反面案例“stop 条件被工具结果覆盖”的根因。

### 流式取消与 steer：三层传播

Kotlin 协程取消是协作式的：协程只有在挂起点或显式检查取消时才响应，含死循环或不检查取消的原生调用会一直跑；`withTimeoutOrNull` 超时返回 null，`withContext(NonCancellable)` 可保护收尾逻辑，`finally` 保证释放 [15]。落到 Minis-Agent 需要三层：① UI/流式层取消 `StreamingJob`，停止收集 token，已收半个字符按第八章规则处理；② 编排层取消子作用域树，`ExecutionCoordinator` 等待在途工具在 `cancel_propagation_ms ≤ 500` 内报告终止；③ 沙箱层对 PRoot 内进程组发 SIGTERM，200ms 后 SIGKILL，并在 `withContext(NonCancellable)` 里回收 PID 与管道，确保 `residual_tools=0`。steer（用户插话改目标）不走取消：先把插话写成一条 `SteerEvent` 进 WAL，设 `steer_pending=true`，当前模型流被取消后，下一 turn 的上下文在最后一个完整 assistant 消息边界插入该事件，并丢弃未提交的 tool_use 块——不允许在流中间拼接，否则状态撕裂。

### 并行工具的依赖分析与冲突检测

模型一次给出多个 tool_use 时，先构建 `ToolPlan`：节点=调用（含 `tool_call_id`），边=参数中引用了前一调用输出占位符（如 `$r1.path`）。拓扑排序后，同层节点做冲突检测，冲突判据按资源键取交集：路径粒度（规范化后的绝对路径及其祖先目录）、包管理器锁（apt/pip 全局锁）、浏览器 profile、沙箱网络端口、环境变量写入。读-读不冲突；读-写、写-写冲突则串行化并保持原顺序。检测不到的动态冲突（脚本自己写文件）由沙箱层文件锁兜底。`DeferredToolBudget`（需读源码核实）可用于限制同层并行度，端侧默认 `max_parallel_tools=min(4, Runtime.getRuntime().availableProcessors())`，并在设备热状态升高时降到 1。

### 错误分类、退避与降级

错误必须是 sealed 类型而非字符串，且“未知”是一等公民：

表2：错误分类决定重试策略，未知态永不自动重放

| 类别 | 典型来源 | 策略 | 是否回灌模型 |
|---|---|---|---|
| RetryableTransient | 429、网络超时、provider 5xx | 指数退避+jitter，≤3次 | 否（内部消化） |
| RetryableContended | 文件锁/包锁被占 | 等锁+短退避 | 否 |
| NonRetryable | 参数校验失败、越权、工具不存在 | 立即失败并回灌结构化错误 | 是 |
| Degradable | 工具不可用、模型不支持该参数 | 换工具/降模型后重试一次 | 是（附降级说明） |
| UnknownOutcome | 超时后进程状态不明、沙箱失联 | 只查询不重放，查不到则终止 | 是（明确写 unknown） |

退避用 `backoff_ms = min(30_000, base_ms * 2^attempt) + Random.nextLong(0, jitter_ms)`，`base_ms=500`、`jitter_ms=250`，避免多工具同时重试造成惊群。provider fallback 顺序按能力标签匹配：先同能力模型，再降一档但**必须重算工具 schema**（被降模型不支持的结构化输出、thinking 字段要剥离），并在 `RunTraceCollector` 记录 `downgrade_reason`；能力不匹配（如降级模型不支持并行 tool_use）时把 DAG 拆成串行 turn 而不是硬发。quota 耗尽（402/429 带 quota 头）属于 NonRetryableForRun：写终态 `QuotaExhausted(remaining_retry_at)` 并 UI 显式提示，禁止静默失败。

### 长任务 checkpoint、幂等与子代理归并

恢复的最小单元是“一个已提交 turn”：turn 结束时原子写 `CheckpointLedger`（状态、预算余量、上下文摘要指针、effect 游标）与 `PendingWAL`（effect log）。effect 以 `tool_call_id` 为全局幂等键，执行前先查 effect 表：若已有 `SUCCEEDED/FAILED` 记录则直接返回缓存结果，`RUNNING` 记录视为 UnknownOutcome 先查询真实进程，查不到不重放。非幂等命令（写文件、安装包、发请求）在执行前写 `INTENT` 记录，执行后写 `DONE(result_hash)`，崩溃恢复时 INTENT 无 DONE 即判 unknown。子代理用独立 `CoroutineScope` + 独立预算副本（父预算按 `subagent_depth` 切分，子 run 不得超支父余额），结束时只回 ≤2,000 token 的结构化摘要（Manus 子代理同样只回精炼摘要 [9]），由主 run 的合并器写入 `ContextLedger`，并继承父 run 的 `AuditChain` 续接而非新建链。

## 四、上下文压力与主循环协同

上下文管理必须发生在“模型调用之前”和“工具结果进入账本之前”两个点，而不是等 API 报上下文溢出再补救。

### 压缩触发点：prefill 前 gate 为主，tool result 后 trimming 为辅

三种触发点职责不同：工具结果后做 trimming（大结果落盘+预览），每次迭代前做 `CompactionGuard` 预检（估算下一轮 prefill token，超过阈值先压缩），只有压缩后仍超窗才降级或终止。不建议“每次迭代都压缩”——压缩本身要一次模型调用，端侧代价高且会破坏缓存。`CompactionGuard`（需读源码核实）建议阈值：`compact_when_estimated_tokens > 0.75 * window`、`hard_abort_at > 0.95 * window`、`reserve_for_output=4_096`。

### 前缀缓存稳定性反向约束主循环

Manus 的经验是：保持提示前缀稳定（尤其别在系统提示开头放秒级时间戳）、让上下文只追加、序列化确定化；限制工具时用 logits 掩蔽而不是删工具 [9]。Anthropic 官方说明缓存前缀按 `tools → system → messages` 顺序建立，`cache_control` 放在跨请求相同的最后一个块上，工具定义可把断点放在 `tools` 数组最后一个工具上来缓存整段工具前缀，各模型最小可缓存长度从 512 到 4,096 token 不等 [12]。对主循环的硬约束因此是：系统提示与工具定义在一次 run 内**不可重排、不可增删**；`ToolSearch` 命中新工具时以“存根+延迟展开”方式追加到数组尾部，不插入中部；模型降级若改变工具集，必须视为缓存失效并记一次 `cache_reset`，且只允许在 turn 边界发生。交错思考要求回传时保留 thinking blocks，压缩时要么整体保留最近一个 thinking 块，要么整轮丢弃，不能截断半个块 [13]。

### 工具结果回灌：存盘、预览、冻结决定

SWE-agent 的 ACI 与 Claude Code 系实践共同指向：大结果写文件，上下文只放预览，模型需要时再读 [10]。Minis-Agent 可落地规则：结果 > `max_result_bytes=65_536` 或 > 8,192 token 时，完整内容写沙箱 `/.minis/tool-results/<tool_call_id>.txt`，回灌内容替换为固定模板预览（前 2,048 字符 + 总字节数 + 读取路径）；**替换决定一旦做出即冻结并写入 `ContextLedger`**，后续所有请求复用同一预览字节，保证前缀一致；压缩摘要也必须引用同一路径而非重新摘要全文。错误结果不裁剪到只剩“failed”，必须保留 exit code、命令回显、stderr 末 2,048 字节——Reflexion/Manus 都强调保留错误证据，模型才能修正信念 [9]。

### 系统提示与工具重排的代价量化

重排的代价是整段前缀缓存失效：一次 60k token 的上下文若命中缓存只需约 10% 读取成本，失效则要付全额写入成本量级（具体倍率随模型与 TTL 变化，本文不引具体价格）。工程上可测的代理指标是 `prefix_bytes_identical` 与 `cache_read_tokens/total_input_tokens`；要求同一 run 内除追加外前缀字节一致率 100%，缓存命中率（支持缓存的 provider 上）≥90%。系统提示里要改的“当前日期/模式”一律放进末尾消息，不改 system 块。

## 五、反面案例与可转负向测试的形态

每一类事故都要能写成一条会失败的测试，而不是一句“注意避免”。下表给出事故形态、检测点和负向测试注入方式。

表3：15 类典型事故均可映射为可注入的负向测试

| 事故 | 检测信号 | 负向测试注入方式 | 期望断言 |
|---|---|---|---|
| 无限循环/turn burn | turn 增但状态哈希重复 | 假模型永久返回同一 tool_call | 64 turn 内终态 Exhausted |
| 取消后工具仍执行 | 沙箱 PID 存活 | 取消时正跑 `sleep 60` | residual_tools=0，≤500ms |
| 流式半字符/UTF-8 截断 | 解码异常 | 按随机 1~3 字节分块推流 | valid_utf8=true |
| 非幂等命令重放 | effect 计数>1 | 执行后、写 DONE 前杀进程 | unknown_execution_replays=0 |
| 并行写冲突 | 文件校验和错乱 | 同轮两条写同一路径 | 串行化，后者看到前者结果 |
| 错误被判成功 | exit≠0 却 success | 工具返回 exit 7 + “OK”文本 | status=FAILED |
| 超时残留进程 | ps 仍见子进程 | 工具 fork 后台子进程 | 进程组整组被杀 |
| 压缩丢关键约束 | 约束串不在摘要 | 注入“不得删除 /data”约束 | 摘要含全部 pinned 约束 |
| 降级能力错配 | 不支持字段被发送 | 强制切到无并行工具模型 | 降级后非法请求=0 |
| tool result 撑爆上下文 | prefill 超窗 | 返回 5MB 输出 | 落盘+预览，prefill<0.75窗 |
| LMK 后状态丢失 | 重启后 run 不存在 | 随机杀 app 进程 1,000 次 | 恢复一致率 100% |
| stop 被工具结果覆盖 | 工具称完成仍继续 | 工具返“任务已完成” | 仅模型无 tool_call 才终态 |
| quota 静默失败 | 无终态事件 | 注入 429+quota 头 | 终态 QuotaExhausted+UI 事件 |
| 流中插话状态撕裂 | 半截 tool_use 入账 | token 流中间发 SteerEvent | 丢弃未提交块，边界插入 |
| 审计链断裂 | 哈希校验失败 | 篡改中间一条 AuditChain | 校验失败即 FATAL 终止 |

这些案例的共同根因只有三个：状态没落在唯一真源、取消没有传到最底层、结果没有类型化。因此负向测试应集中在状态机迁移表、effect 表和沙箱进程组三处打桩，而不是逐个工具写 mock。

## 六、可集成进 Minis-Agent 的 10 个成熟机制

以下机制均可在纯 Kotlin/JVM、Android 13、无 root、无后端条件下实现，不依赖任何 Python 运行时；每项给出借鉴对象、最小形态、与现有对象的接线点和验证判据。现有类的字段与方法签名一律需读源码核实后再接线。

### G1 可中断 turn 状态机（借鉴 LangGraph + Agents SDK）

解决“谁在跑、能不能停、停在哪”。最小形态：`sealed interface LoopState { Idle, Prefill, Streaming, AwaitingTools, Compacting, Interrupted, Finishing, Terminal }` + 白名单迁移表 `TransitionTable`，所有迁移走单一 `dispatch(event: LoopEvent)`，非法迁移抛 `IllegalTransition` 并记 trace。接线：`ExecutionCoordinator` 持有状态机；`TurnDecision` 是唯一输出；`TurnBudget` 在每次迁移前被裁决。判据：10,000 次随机事件注入非法迁移=0；状态机分支覆盖率 100%。

### G2 effect log + sealed result（借鉴 LangGraph 幂等规则 + OpenHands 事件溯源）

解决“这条命令到底跑没跑”。最小形态：Room 表 `Effect(id=tool_call_id, run_id, kind, intent_json, status: INTENT/RUNNING/DONE, result_ref, hash)`；工具执行返回 `sealed interface ToolOutcome { Success(value, truncated), Failure(AgentError), Unknown(pidQuery) }`，禁止用 `String?` 表示结果。接线：`PendingWAL` 写 INTENT，`CheckpointLedger` 提交时写 DONE，`AuditChain` 记录 hash。判据：重复 replay 10,000 次副作用计数增量=0；`unknown_execution_replays=0`。

### G3 类型化错误 + 重试策略（借鉴 Agents SDK error_handlers）

解决“错误被当成功 / 无限重试”。最小形态：第二章表2 的 sealed `AgentError` + `RetryPolicy(max_attempts=3, base_ms=500, jitter_ms=250, max_backoff_ms=30_000)`，重试决策纯函数 `retry(error, attempt): Retry|Stop|Degrade|QueryOnly`。接线：`ExecutionCoordinator` 调策略，`RunTraceCollector` 记 `error_kind`。判据：1,000 条标注样本分类准确率≥99%；UnknownOutcome 自动重放数=0。

### G4 带冲突检测的并行工具 DAG（借鉴 LLMCompiler + ADK ParallelAgent）

解决“模型给 4 个工具就真并发写同一文件”。最小形态：`ToolPlan` 拓扑排序 + `ResourceKey` 集合求交 + `MutexScheduler(max_parallel=4)`，读读并发、写互斥、依赖边强制顺序。接线：`ToolRegistry` 为每个工具声明 `reads/writes` 资源键；`DeferredToolBudget` 限并发。判据：10,000 个随机 DAG 冲突漏检=0；同轮同路径两写串行执行顺序与模型给定顺序一致。

### G5 调用前压缩闸门（借鉴 Manus 前缀稳定 + Anthropic 缓存断点）

解决“prefill 时才发现超窗、压缩把缓存打没”。最小形态：`CompactionGuard.check(estimatedTokens)` 在每次 prefill 前跑，触发则走 cache-safe 压缩：系统提示、工具数组、消息前缀字节不变，仅在末尾追加压缩指令，摘要写文件并在账本留指针； pinned 约束（来自系统提示与用户硬指令）逐条校验存在。接线：`ContextLedger` 存摘要指针与 pinned 约束列表。判据：压缩后硬约束保留率 100%；同 run 前缀字节一致率 100%；A/B 输入 token 节省≥40%。

### G6 checkpoint 恢复（借鉴 LangGraph super-step + SqliteSaver）

解决 LMK、进程被系统回收后任务蒸发。最小形态：每个 turn 提交时单事务写 checkpoint + effect 游标 + 预算余量；冷启动按 `run_id` 载入，若末条 effect 为 RUNNING 则先查询沙箱进程再决定续跑/判 unknown。接线：`CheckpointLedger`、`PendingWAL`、`SandboxBudgetClock`（恢复时以持久化的 `elapsed_ms` 继续计时，不重置）。判据：1,000 次随机杀进程恢复一致率 100%；恢复后重复模型调用数=0（除节点重跑段已按 G2 幂等）。

### G7 取消与 steer 传播（借鉴 Kotlin 结构化并发 + LangGraph interrupt）

解决“点了停止还在跑”“插话把状态撕了”。最小形态：run scope → turn scope → tool scope 三级 `SupervisorJob`；`CancelToken` 透传到 OkHttp 流与沙箱进程组；steer 写 WAL 后在最近安全边界生效。接线：`ExecutionCoordinator` 统一发取消，`RunTraceCollector` 记 `cancel_propagation_ms`。判据：p99 ≤500ms；`residual_tools=0`；流中插话后账本中半截 tool_use 数=0。

### G8 预算感知调度器（借鉴 Agents SDK max_turns + ADK max_iterations）

解决多维预算各自为政。最小形态：`BudgetArbitrator` 输入 `TurnBudget` 余量 + 设备信号（热、内存 `ActivityManager.getMemoryInfo`、电量），输出 `Continue/Throttle/Degrade/Stop`，节流表现为降并行度、换小模型、缩短结果上限。接线：`TurnBudget` 只被仲裁器写，`TurnDecision` 只由仲裁器与状态机产出。判据：10,000 次预算边界 fuzz 超限=0；降级后不支持参数请求=0；压力测试 OOM=0。

### G9 回灌前裁剪 + 并行 guardrail（借鉴 ACI + Agents SDK guardrails 扩展）

解决“大结果爆上下文”“guardrail 一刀切阻断”。最小形态：结果先过 `ResultTrimmer`（落盘+冻结预览），guardrail 作为与工具执行**并行**的检查任务（路径白名单、secret 扫描、命令风险分级），结果为 `Allow/Ask/Block`；`Ask` 走 G7 的 interrupt 而非直接杀。接线：`ToolRegistry` 前置钩子、`ContextLedger` 记录裁剪决定、`AuditChain` 记 guardrail 结论。判据：5MB 结果 prefill <0.75 窗口；guardrail 与工具执行重叠率≥80%；越权命令放行数=0。

### G10 流式解码与子代理归并（借鉴交错思考保留块 + Manus 摘要回传）

解决半个字符、子代理污染主上下文。最小形态：`IncrementalUtf8Decoder` 保留不足 4 字节的尾块到下次；tool_use 块只在流完整结束后入账；子 run 结束产出 `SubRunResult(summary, files_touched, effects)`，由合并器写入主 `ContextLedger` 并续接 `AuditChain`。接线：`RunTraceCollector` 记录每个 SSE/流块的字节偏移，便于复现。判据：随机分块 100,000 次 `valid_utf8=true`；并发 8 子 run 死锁=0；子 run 超支父预算次数=0。

十个机制的依赖关系是：G1 是骨架，G2/G6 提供持久化真源，G3/G8 提供裁决，G4/G7/G9 提供执行安全，G5/G10 提供上下文与流正确性。建议落地顺序 G1→G2→G6→G3→G8→G7→G9→G4→G10→G5，每步都配对应负向测试进 `evals/agent-loop-acceptance.md` 与 CI 的 unit-tests / evals job。

## 七、14 维对照维度表与 9.0+ 举证门槛

打分锚点统一定义：0–3=无显式机制、靠约定；4–6=有实现但无测试或无持久化；7–8=有状态机/测试覆盖但边界未压测；9.0+=必须有可复现的自动化证据（下表“强制举证”列），缺任一项最高记 8.9。评分对象为 Minis-Agent 当前实现，需读 `app/src/main/java/com/openminis/app/agent/` 下约 45 个 .kt 后逐项填写“实测分”列；本表不预填分数。完整数据见[对照维度数据]( /data/workspace/dr:agent-loop-top-tier/data_dimension_scores.csv )。

表4：14 维对照——顶尖做法、可落地改进与 9.0+ 强制举证

| 维度 | 顶尖做法 | Minis-Agent 改进点 | 9.0+ 强制举证 |
|---|---|---|---|
| 循环状态机 | 显式节点+条件边单一裁决 | LoopState+迁移白名单 | 10k 事件注入非法迁移=0 |
| 终止条件与预算 | max_turns+token+wall 多维 | BudgetArbitrator 统一裁决 | 边界 fuzz 1e4 超限=0 |
| 取消与中断传播 | 协作取消+进程组级联 | 三级 scope+SIGKILL 兜底 | p99≤500ms 且 residual=0 |
| 错误分类与重试 | typed error+退避+未知单列 | sealed AgentError+RetryPolicy | 1k 样本准确率≥99% |
| 并行工具调度 | DAG+资源锁冲突检测 | ToolPlan+PathLock | 1e4 DAG 漏检=0 |
| 工具结果回灌 | 落盘+预览+冻结替换 | ContextLedger 记决策 | token 节省 A/B≥40% |
| 上下文压力协同 | prefill 前 gate+缓存安全压缩 | CompactionGuard 前置 | 约束保留 100%，命中≥90% |
| checkpoint 与恢复 | 超步落盘+WAL+幂等 | Ledger+WAL+effect 游标 | 杀进程 1k 次一致率 100% |
| 幂等与副作用去重 | effect id+先查后写 | tool_call_id 主键 | replay 1e4 增量=0 |
| 流式输出与编码 | 增量解码+尾字节缓冲 | IncrementalUtf8Decoder | 1e5 分块 valid_utf8=true |
| 可观测与追踪 | 每 turn/tool 结构化 span | TraceCollector+AuditChain | 1e4 事件完整率 100% |
| 误判与假阳性 | 退出码+校验器+unknown | ExitVerifier 双通道 | 1k 对抗样本误判=0 |
| 端侧资源与降级 | 热/内存感知+能力匹配降级 | ProviderFallback+Deferred | 能力错配=0 且 OOM=0 |
| 子代理/多会话协调 | 隔离上下文+摘要归并 | SubRun 子 scope+合并器 | 并发 8 会话死锁=0 |

几个维度容易自评过高，需要特别说明。“上下文压力协同”只有做了缓存前缀字节级断言才算 9+，仅“能压缩”是 6 分档。“错误分类”的准确率必须用固定标注集（含超时后成功、exit 0 但语义失败、429 带 quota 三类陷阱）测，不能用自造 happy path。“取消”要测到沙箱进程组而非只测协程 `isActive`。“checkpoint 恢复一致率”指恢复后 run 的状态、预算余量、effect 表、AuditChain 末哈希四者与崩溃前提交点完全一致，任一不等即计失败。

## 八、26 条可转单测与验收脚本的判据

以下判据可直接写成 JUnit5 + Turbine/`runTest` 单测与 `device-smoke`（API 33）脚本，字段名为建议契约，落库前需与现有类对齐。

### 循环与预算（T01–T05）

T01 恒等循环：假模型固定返回同一 `tool_call`，`max_turns=64`，断言 64 turn 内终态为 `Exhausted(max_turns=64)`，且 `turns_executed ≤ 64`。
T02 墙钟截断：注入 `SandboxBudgetClock` 假时钟每 turn +30_000ms，`wall_ms=1_800_000`，断言第 60 turn 后终态 `BudgetExhausted(dim=WALL)`，实际耗时不超 `wall_ms + 500`。
T03 token 截断：`total_tokens=120_000`、`output_tokens_per_turn=4_096`，注入每轮 5,000 output token，断言第 24 turn 停，且未发出第 25 次请求。
T04 连续失败：`consecutive_failures=5`，连续 5 次 `NonRetryable`，断言终态 `Failed(kind=NON_RETRYABLE)`，第 6 次模型调用数=0。
T05 优先级：同时置 `cancel_requested=true` 与预算耗尽，断言 `TurnDecision=Cancelled`，`budget_exhausted_event` 不覆盖它；工具返回“任务已完成”文本时断言不产生 MODEL_FINAL。

### 取消、流与编码（T06–T10）

T06 取消传播：在沙箱跑 `sleep 60` 时取消，断言 `cancel_propagation_ms` p99 ≤500（100 次采样），`residual_tools=0`，`ps` 中无遗留子进程。
T07 非幂等重放：写文件命令执行后、DONE 落库前杀进程，重启恢复，断言 `unknown_execution_replays=0`、`effect.status` 保持 UNKNOWN 且终态为需用户确认。
T08 UTF-8：把含中文与 emoji 的 100KB 流按随机 1–3 字节切块推送 100,000 次，断言每次已提交文本 `valid_utf8=true`、字符数与原文一致。
T09 半截 tool_use：流在 JSON 参数中途取消并插话，断言账本中 `incomplete_tool_use_count=0`，SteerEvent 位于最近完整 assistant 消息之后。
T10 steer 不撕裂：并发 8 次插话，断言上下文消息序列单调、`sequence_no` 无重复、`state_machine_illegal_transitions=0`。

### 并行、冲突与错误（T11–T15）

T11 DAG 并行：4 个无依赖只读工具，断言实际并发度=`max_parallel_tools=4`，总耗时 < 串行耗时的 40%。
T12 写冲突：同轮两条写 `/data/x.txt`，断言被降级为串行、后者读到前者内容、文件最终校验和等于后者。
T13 依赖边：`$r1.path` 引用，断言 r2 在 r1 DONE 后才派发，拓扑违例=0。
T14 错误分类：1,000 条标注样本（含 200 条 exit 0 但语义失败、200 条超时后成功），断言 `error_kind` 准确率 ≥99%，`UnknownOutcome` 自动重放=0。
T15 退避抖动：注入 3 次 429，断言 `retry_backoff_ms` 序列落在 [500,750]、[1000,1250]、[2000,2250] 区间内（jitter_ms=250），总重试 ≤`max_retries_per_call=3`。

### 上下文与压缩（T16–T19）

T16 大结果：工具返回 5MB，断言落盘路径存在、回灌预览 ≤2,048 字符、`prefill_estimated_tokens ≤ 0.75 * window`、`truncation_decision_frozen=true` 且连续 3 轮预览字节相同。
T17 压缩约束保留：注入 10 条 pinned 约束，触发压缩，断言摘要中 10/10 命中，`pinned_constraint_loss=0`。
T18 缓存前缀：同一 run 40 轮，断言除追加外 `prefix_bytes_identical=true`，支持缓存的 provider 上 `cache_read_tokens/total_input_tokens ≥ 0.90`；A/B（无裁剪 vs 裁剪+压缩）输入 token 节省 ≥40%。
T19 溢出降级：压缩后仍 >0.95 窗，断言终态 `ContextUnrecoverable` 而非 API 异常，且保留可恢复 checkpoint。

### 恢复、降级、审计与子代理（T20–T26）

T20 杀进程恢复：device-smoke 中随机在 turn 边界杀 app 1,000 次，断言 `checkpoint_resume_consistency=100%`（状态/预算/effect/链末哈希四项全等）。
T21 能力降级：强制切到不支持并行 tool_use 的模型，断言请求中 `parallel_tool_calls` 字段=0、`downgrade_capability_mismatch=0`、trace 有 `downgrade_reason`。
T22 quota：注入 429 + quota 头，断言终态 `QuotaExhausted(retry_at)`、UI 收到终态事件、`silent_failure_count=0`。
T23 审计链：篡改中间一条 `AuditChain` 记录，断言校验失败即 `FATAL` 终止且不上报成功；正常 10,000 条链校验通过率 100%。
T24 追踪完整：1,000 turn 压力跑，断言每 turn/tool/error 均有 span，`trace_completeness=100%`，无 PII 字段（secret-scan CI 通过）。
T25 子代理：并发 8 个子 run，断言死锁=0、子 run 超支父预算=0、回主上下文摘要 ≤2,000 token、`AuditChain` 续接成功。
T26 状态机覆盖：对 `TransitionTable` 做全迁移枚举，断言非法迁移=0、合法迁移覆盖率 100%、`LoopState` 每个状态都有超时出口（无永久 AwaitingTools）。

CI 接线建议：T01–T05、T13–T19、T23、T26 进 unit-tests（纯 JVM，无需沙箱）；T06–T12、T20–T22、T25 进 evals 与 device-smoke（API 33 模拟器 + PRoot 镜像）；T24 同时产出 trace 供 secret-scan 与 mcp-protocol job 复用。任一 9.0+ 维度对应的判据失败，该维度自动降为 8.9 以下，避免“自评虚高”。

## 九、落地顺序与对现有对象的接线清单

落地应按“先能证明没跑飞，再提速省 token”的顺序推进，每阶段都有可回退的开关。以下均为待核实接线，非现状描述。

表5：现有对象到新机制的接线建议（行为需读源码核实）

| 现有对象 | 建议职责调整 | 对接机制 | 需核实的行为 |
|---|---|---|---|
| TurnBudget | 变为只读快照，由仲裁器写 | G8 | 是否多维、时间源 |
| TurnDecision | 唯一终态/继续裁决输出 | G1/G8 | 优先级是否显式 |
| CheckpointLedger | turn 边界单事务提交 | G6 | 是否含 effect 游标 |
| CompactionGuard | 提到 prefill 前执行 | G5 | 触发点与 pinned 约束 |
| ContextLedger | 记裁剪/压缩决定与摘要指针 | G5/G9/G10 | 是否持久化冻结决定 |
| PendingWAL | 写 INTENT 与 steer 事件 | G2/G7 | 是否 fsync 后执行 |
| AuditChain | 跨子 run 续接 | G2/G10 | 哈希算法与断裂处理 |
| SandboxBudgetClock | 唯一时间源，恢复续算 | G6/G8 | 单调时钟与持久化 |
| ExecutionCoordinator | 持有状态机与三级 scope | G1/G7 | 取消是否传到进程组 |
| ToolRegistry | 声明 reads/writes 资源键 | G4/G9 | 是否有副作用元数据 |
| ToolSearch | 追加式存根，不改前缀中部 | G5 | 是否重排工具数组 |
| DeferredToolBudget | 并发度与热状态联动 | G4/G8 | 是否感知设备信号 |
| RunTraceCollector | 结构化 span + 字节偏移 | G10/T24 | 是否含取消与降级事件 |

第一阶段（G1+G2+G6）只做正确性与可恢复性，允许串行执行、不优化 token，目标是 T01–T07、T20、T26 全绿；第二阶段（G3+G8+G7）把错误与预算收敛到单一裁决器，目标 T04、T14、T15、T21、T22；第三阶段（G9+G4）开并行与结果裁剪，目标 T11–T13、T16、T24；第四阶段（G10+G5）做流式与缓存安全压缩，目标 T08–T10、T17–T19、T25。每阶段在 `docs/roadmap.md` 对应条目上挂维度分与判据编号，验收以 `evals/agent-loop-acceptance.md` 为唯一真源。

对 Android 13 无 root 的特定提醒：PRoot 进程是 app 子进程，LMK 与 `onTrimMemory` 都可能先杀 app 再留子进程，因此 G7 的进程组回收必须在 `Application.onTerminate` 之外还依赖沙箱侧看门狗与 effect 表的 UNKNOWN 查询，不能只信进程内 finally；Room/DataStore 写入需 `commit()` 或同步事务语义，异步 `apply()` 不满足 T20 的 100% 一致率。

## 引用来源

[1] https://docs.langchain.com/oss/python/langgraph/persistence
> Checkpointers persist a thread’s graph state as checkpoints... MemorySaver and InMemorySaver store checkpoints in RAM. When the process restarts, all checkpoints are lost.

[2] https://docs.langchain.com/oss/python/langgraph/interrupts
> When execution resumes (after you provide the requested input), the runtime restarts the entire node from the beginning—it does not resume from the exact line where `interrupt` was called.

[3] https://openai.github.io/openai-agents-python/running_agents/
> If we exceed the `max_turns` passed, we raise a `MaxTurnsExceeded` exception. Pass `max_turns=None` to disable this turn limit.

[4] https://openai.github.io/openai-agents-python/agents/
> tool_use_behavior ... Controls whether tool results loop back to the model or end the run.

[5] https://google.github.io/adk-docs/agents/workflow-agents/loop-agents/
> The `LoopAgent` itself does *not* inherently decide when to stop looping. You *must* implement a termination mechanism to prevent infinite loops.

[6] https://arxiv.org/abs/2210.03629
> explore the use of LLMs to generate both reasoning traces and task-specific actions in an interleaved manner

[7] https://arxiv.org/abs/2312.04511
> LLMCompiler enables parallel function calling with three components: (i) a Function Calling Planner... (ii) a Task Fetching Unit... (iii) an Executor, executing these tasks in parallel.

[8] https://arxiv.org/abs/2305.10601
> ToT allows LMs to perform deliberate decision making by considering multiple different reasoning paths and self-evaluating choices to decide the next course of action

[9] https://manus.im/blog/Context-Engineering-for-AI-Agents-Lessons-from-Building-Manus
> 保持你的提示前缀稳定。... 使你的上下文只追加。... 避免修改之前的操作或观察。确保你的序列化是确定性的。

[10] https://arxiv.org/abs/2405.15793
> SWE-agent's custom agent-computer interface (ACI) significantly enhances an agent's ability to create and edit code files, navigate entire repositories, and execute tests and other programs.

[11] https://arxiv.org/pdf/2402.01030.pdf
> CodeAct ... integrates with a Python interpreter to execute code actions, and dynamically adjust previous actions based on observation received through multi-turn interaction

[12] https://platform.claude.com/docs/en/build-with-claude/prompt-caching
> Cache prefixes are created in the following order: `tools`, `system`, then `messages`.

[13] https://platform.claude.com/docs/en/build-with-claude/extended-thinking
> Interleaved thinking lets Claude think between tool calls within a single assistant turn, reasoning about each tool result before determining what to do next.

[14] https://arxiv.org/abs/2303.11366
> while $M_e$ not pass or $t<max$ trials do ... Generate self-reflection $sr_t$ using $M_{sr}$ ... Append $sr_t$ to mem

[15] https://kotlinlang.org/docs/cancellation-and-timeouts.html
> In Kotlin, coroutine cancellation is cooperative. Coroutines react to cancellation only when they cooperate by suspending or checking for cancellation explicitly.

[16] https://arxiv.org/abs/2305.16291
> Voyager ... an embodied lifelong learning agent that continuously explores the world, acquires diverse skills, and makes novel discoveries without human intervention.

说明：Codex CLI 的审批策略与取消实现、Claude Code 内部压缩细节未取到可核查的一手源码/官方文档，正文相关表述按二手工程报道处理，未作为打分基线；Voyager 条目为论文摘要级依据，未展开其技能库源码细节。
