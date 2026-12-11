# 板块 11 · 模型接入复核调研（2026-12-11）

> 对象：Minis-Agent 的 Provider 层（四方言适配、用量归一、错误分类、模型组回退、配额准入）。
> 证据分级沿用前序板块：**A 规范/官方原文**、**B 厂商文档或实现说明**、**C 工程实践/论文**、**D 待核实**。
> 代码落地与逐项验证在 `DELIVERY.md` 板块 11，评分在 `evals/model-access-acceptance.md`。

## 摘要

模型接入不是一个 `sendMessage`，而是**五个各自会失败的层**：同一厂商的多个密钥、同一模型的多个厂商、同一厂商的多个区域/协议、单次请求的重试、以及把失败翻译成统一语义。仓库原有 12 项能力（四方言、思考回传、缓存计费、错误分类、抖动重试、模型组回退、流式工具累积、wire hygiene、模型目录、上下文窗口、成本归因）已经落地；本轮补的是**失败侧**：密钥池、五维降级、SLO 与流事件错误对齐。

五条对标结论：

1. **多密钥是同一厂商内的第一道限流防线（B）**。LLM Gateway 用逗号分隔多个 key，单个 key 连续 5xx 会被暂时跳过，401/403 直接拉黑到重启；Hermes 的 credential pool 在 402 计费失败时轮换到下一个 key 并冷却 24 小时，并区分 `fill_first` / `round_robin` / `least_used` / `random` 四种策略 [1][2]。Bifrost 的加权负载把 70% 流量给主 key、30% 给备份 key [4]。
2. **轮换必须带冷却与权重，不能只做随机（B）**。LiteLLM 的 `allowed_fails` 按错误类型设置阈值（认证 0 次、限流 2 次、超时 5 次），超过后 `cooldown_time` 内不再选中该 deployment；`cooldown_time` 默认 5 秒 [3][6]。Elftia 的加权轮询按权重分配固定槽位，3:2:1 在 6 次请求中精确得到 3/2/1 次 [5]。
3. **降级有维度，模型只是其中一维（B）**。OpenRouter 把故障分成 provider 级（同一模型换上游，5xx/限流自动触发，30 秒内有故障的 provider 被降权）与 model 级（换模型，额外覆盖上下文长度、内容审核）[7][8]。只换模型、不换厂商，会在整家厂商容量事件里反复撞墙。
4. **流式错误必须与 HTTP 错误同构（A/B）**。OpenAI 明确 429 `rate_limit_error` / `slow_down` 与 503 `service_unavailable_error` / `server_is_overloaded` 的区别，并要求有 `Retry-After` 时至少等待该时长 [9][10]；Responses 的失败既可能是 HTTP 状态，也可能是 `response.failed` 或 `error` 事件 [11]。若流事件只抛一个没有 `httpStatus` 的 `TransientError`，模型组回退不会触发，同一种故障走两条路。
5. **SLO 看尾部与构成，不看均值（C/项目约束）**。均值会掩盖尾延迟；重试不能算作独立请求；流式 TTFT 与非流式延迟不能共用一个指标。仓库已能拿到 `StreamPerfMonitor`、`RunTrace`、`CostAttribution` 的原始信号，缺的是按 provider 聚合的 p50/p95、成功率、缓存命中率与错误多样性。

## 一、对标事实

| 结论 | 等级 | 依据 |
|---|---|---|
| 多 key 逗号配置、5xx 暂时跳过、401/403 黑名单 | B | [1] |
| 402 计费失败轮换 key 并冷却 24h；四种轮换策略 | B | [2] |
| 加权 key 负载 0.7/0.3；失败后自动切下一个 key | B | [4] |
| `allowed_fails` 按错误类型分阈值；`cooldown_time` 默认 5s | B | [3][6] |
| 加权轮询用固定槽位保证精确比例（3:2:1） | B | [5] |
| provider 级 failover 默认开启；30 秒内故障的 provider 降权 | B | [7][8] |
| model 级 fallback 覆盖上下文长度、审核、限流、宕机 | B | [7] |
| 429 的 `slow_down` 与 503 的 `server_is_overloaded` 是不同成因；尊重 `Retry-After` | A | [9][10] |
| Responses 的失败可为 `response.failed` / `error` 事件 | A | [11] |
| p95 尾延迟、重试不计入独立请求、流式/非流式 TTFT 分开 | C | 项目可观测性约束，无单一官方原文 |
| 五维降级（模型/厂商/区域/协议/业务）需要逐维故障注入 | C | 由 [7][8] 的 provider/model 两级推广；本项目设计约束 |
| 价格台账必须带版本与生效时间，否则不写美元数字 | 项目约束 | `CostAttribution` 既有取舍 |

## 二、仓库现状（改动前逐文件核实）

- **四方言**：`OpenAIProvider`（Chat Completions + Responses）、`AnthropicProvider`、`GeminiProvider`、`QoderChatProvider` 各自实现 `streamMessageClamped`；`LLMProvider` 的默认 `streamMessage` 统一做 thinking 夹取。
- **错误分类**：`HttpErrorClassifier` 统一 401/403、429、5xx；`RetryPolicy` 统一 `408/409/425/429/5xx except 501` 与 `Retry-After` / gRPC `retryDelay`。
- **回退**：`ChatViewModel.buildFallbackProviders()` 构造模型组成员链，带 `triedEntryIds`、能力准入与配额准入；`ProviderResilience` 提供 CLOSED/OPEN/HALF_OPEN 断路器。
- **契约**：`ModelAccessSurfaceContract` 20 项（12/2/6），`POLICY_VERSION = board11-1`，被 14 个跨板块测试当作锚点。
- **明确缺口**（`docs/providers.md` Known gaps 与契约一致）：
  1. Responses `response.failed/server_error` → 无 `httpStatus` 的 `TransientError`，模型组不回退；
  2. `rate_limit_exceeded` → `TransientError`，不是 `RateLimited`；
  3. 无 key pool / 加权轮询 / key 级冷却；
  4. 只有模型级回退，无厂商/区域/协议/业务维度；
  5. 无 per-provider p95 / 成功率 / 缓存命中塌陷告警；
  6. 无四方言共用的归一化语料；
  7. `CostAttribution` 不内置价格表（有意为之）。

## 三、本轮落地

1. **`ApiKeyPool`**（纯 JVM）：同一实例多 key（换行/逗号/分号/空格分隔）、平滑加权轮询、`Retry-After` 冷却（默认 60s、上限 10min）、配额 6h 冷却、AUTH 直接禁用、`NETWORK` 不归咎 key；日志只写 SHA-256 前缀 `ref`。接线 `ProviderRepository.usableApiKey` 与 `rotateApiKeyAfterFailure`，`ChatViewModel` 在 429 时轮换、401 时禁用。
2. **`ProviderDegradationPlan`**（纯 JVM）：模型/厂商/区域/协议/业务五维，复用 `ProviderResilience` 状态机（模型维度沿用 loop 的 `provider/model` 键，其余加 `dim:` 前缀）；`buildFallbackProviders` 过滤 OPEN 候选，主厂商 OPEN 时把其他厂商排前；全被拦时 `allowOneProbe` 保留一次探测。
3. **`ProviderSloMonitor`**（纯 JVM）：96 样本窗口，p50/p95 TTFT、p95 total、成功率、缓存命中率、错误多样性、tokens/success；12s p95、80% 成功率、3 类错误、25 点缓存塌陷四条告警；接线在 `LLMProvider.streamMessage` 的默认实现，四方言自动覆盖。
4. **`StreamErrorMapper`**（纯 JVM）：把 `ProviderWireContract.classifyStreamError` 的族映射成与 HTTP 同形的 `LLMError`；`OpenAIProvider` 的 `response.failed` 与 `error` 事件改走该映射。
5. **四方言语料**：`app/src/test/resources/provider-corpus/*.json` 收录 Chat Completions / Responses / Anthropic / Gemini 各一份 usage + finish，`ProviderWireGoldenCorpusTest` 断言同一组 input/output/cache/reasoning/context 与同一套 finish/错误分类。

## 四、为什么没有做

- **价格台账**：内置价格表会在 APK 生命周期内过期，误报比不报更糟；本轮保持 `TokenPricing` 由调用方注入，契约继续标 ABSENT。
- **Key 权重 UI**：池已支持权重，但没有为“主 key 3、备份 1”做界面；默认等权，避免多一层用户配置。登记为残余。
- **区域路由**：区域键取自定义 base URL 的 host，不是地理路由表；没有可核实的区域目录，不编造。
- **完整适配器回放语料**：请求构建与 SSE 解析仍在各适配器的快照测试里；共享语料覆盖归一化层，契约标 PARTIAL 而不是 PROVIDED。

## 五、引用

1. LLM Gateway, *How We Handle LLM Provider Failover at Scale* — https://llmgateway.io/blog/how-we-handle-llm-provider-failover
2. Hermes Agent, *Credential Pools* — https://hermes-agent.nousresearch.com/docs/ko/user-guide/features/credential-pools
3. LiteLLM, *Retries, fallbacks and cooldowns* — https://docs.litellm.ai/docs/router/learn/reliability
4. Maxim, *Automatic Failover and Load Balancing for LLM Apps* — https://www.getmaxim.ai/articles/automatic-failover-and-load-balancing-for-llm-apps/
5. Elftia, *API Key 풀 / weighted round robin* — https://docs.elftia.com/ko/docs/features/llm-providers/api-key-pools/
6. LiteLLM, *Configuration and defaults* — https://docs.litellm.ai/docs/router/api_reference/configuration
7. OpenRouter, *How OpenRouter Model Routing Works* — https://openrouter.ai/blog/insights/model-routing/
8. OpenRouter, *Provider Routing* — https://openrouter.ai/docs/guides/routing/provider-selection
9. OpenAI, *Rate limits* — https://platform.openai.com/docs/guides/rate-limits
10. OpenAI, *Error codes* — https://platform.openai.com/docs/guides/error-codes
11. OpenAI, *Responses API streaming events* — https://platform.openai.com/docs/api-reference/responses-streaming
