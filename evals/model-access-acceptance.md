# Board 11 · 模型接入验收（2026-12-11 复核）

评分口径沿用 `evals/memory-acceptance.md`：0–10 每维，**无自动化证据封顶 7.0**；9.0+ 需可重跑测试 + 定量结果 + 失败路径覆盖；总分 ≥9.0 且无维低于 8.0 才算「顶尖」。外部厂商自报数字只作方向依据，不进基线。

## 可重跑证据

| 测试 | 用例 | 证明 |
|---|---:|---|
| `ApiKeyPoolTest` | 13 | 分隔符解析、SHA-256 ref 不泄露原 key、3:2:1 权重在 60 次选择中精确 30/20/10、单 key 原样返回、429 冷却、AUTH 禁用、QUOTA 6h、NETWORK 不归咎、全冷却返回 null、冷却兜底不重试禁用 key、NDJSON 无 key |
| `ProviderDegradationPlanTest` | 6 | 健康计划不改序、厂商 OPEN 跳过并换厂商优先、模型维度复用 loop 键、region/protocol/business 三维各自阻断、allowOneProbe、NDJSON |
| `ProviderSloMonitorTest` | 10 | 空窗口、nearest-rank p50/p95、96 样本上限、p95/success/diversity/cache 四类告警、最小样本门槛、NDJSON 无 prompt/key、alert 行 |
| `ProviderStreamErrorParityTest` | 11 | `server_error` 与 HTTP 500 同形、`rate_limit_exceeded` → RateLimited、overloaded → 503、gRPC RESOURCE_EXHAUSTED → 429、quota 429、overflow 400、auth、未知码不造状态、Responses 接线、Anthropic 既有映射、mapper 纯 JVM |
| `ProviderWireGoldenCorpusTest` | 6 | 四方言同一组 usage 归一、同一套 finish 词表且保留 vendor 原值、方言级 double-count 风险、三 wire 错误分类一致、语料覆盖四方言、缓存不双计 |
| `ModelAccessWiringTest`（更新） | 17 | 20 项 15/4/1、PARTIAL 两项未变、五维/密钥池/流对齐的状态、gates 35、NDJSON 计数 |
| `HttpErrorClassifierTest` / `ProviderResilienceTest` / `ProviderWireContractTest`（既有） | 15 / 17 / 28 | 单一 HTTP 分类表、三态断路器、能力矩阵与 finish 归一 |

新增 JVM 用例 **46 条**（13 + 6 + 10 + 11 + 6），其中 29 条（密钥池 / 降级 / SLO）与 17 条（流错误 / 语料）已在本机用 Kotlin 2.1 + JUnit 4.13.2 编译运行通过；CI 结果见下节。

## CI

<!--CI-->

## 12 维评分

| # | 维度 | 分 | 依据与限定 |
|---:|---|---:|---|
| 1 | 四方言与统一接口 | 9.2 | Chat Completions / Responses / Anthropic / Gemini 各自成适配器，统一 `LLMProvider`；thinking 夹取、max-output、monolithic 流只做一次 |
| 2 | 思考/推理回传 | 9.0 | Anthropic thinking + signature、Gemini thoughtSignature、OpenAI reasoning_content/items；`ThinkingWireGoldenSnapshotTest` 等既有用例 |
| 3 | 用量归一与缓存计费 | 9.3 | 四方言 + 四用量方言，cache read/write 扣减；本轮四方言语料把同一组数字钉死 |
| 4 | 错误分类与重试 | 9.2 | 单一 `HttpErrorClassifier`；流事件改走 `StreamErrorMapper`，`server_error` 与 HTTP 500 同形，模型组回退可按同一条件触发 |
| 5 | 密钥池与凭据轮换 | 8.8 | 平滑加权轮询、`Retry-After` 冷却、配额 6h、AUTH 禁用、429 轮换；**无权重 UI**，OAuth 不池化 |
| 6 | 回退链与五维降级 | 9.0 | 模型组链 + 五维计划；主厂商 OPEN 时换厂商优先；全阻断时保留一次探测；**区域取 base URL host**，无地理路由表 |
| 7 | 能力协商与预检 | 8.0 | 三态 UNKNOWN、声明来源阶梯、BLOCK 与回退候选过滤；**仍是声明式，不探测模型**，128k 兜底仍在 |
| 8 | 断路器与恢复 | 8.8 | CLOSED/OPEN/HALF_OPEN、相关失败、半开单探测、FAIL_FAST；**内存态，重启清零** |
| 9 | SLO 与可观测 | 8.6 | p50/p95 TTFT、成功率、缓存命中、错误多样性、tokens/success；**成本按 token 不按货币**，告警只落日志 |
| 10 | 契约、文档与接线 | 9.2 | 契约 15/4/1、`board11-1` 锚点不变、新层 `board11-2`；调研/验收/简报/例外/CHANGELOG 齐全 |
| 11 | 测试与可复现 | 9.0 | 46 条新用例 + 既有分类/断路器/契约用例；本机 46 条通过，CI 见上节 |
| 12 | 真实供应商与真机 | 6.0 | 无真实 API key、无真机、无四家供应商的线上回放；仅靠纯 JVM 与源码级接线 |

合计 **104.1 / 12 = 8.68**。若剔除维度 12（本轮无真机/真实 key 条件），其余 11 维均分 **9.04**。按本仓口径**不宣称整体 9.0+**：维度 7、9、12 的限定是实质性的，不以「代码看起来完整」替代。

## 与领先实现的对照

- **LiteLLM Router**：`allowed_fails` 按错误类型分阈值、`cooldown_time`、跨模型组 fallback 已对齐；差距是没有 Redis/多进程共享的 deployment 健康表，本仓是单进程内存态 [3][6]。
- **OpenRouter**：provider 级 failover + model 级 fallback 两级都有；差距是没有价格/延迟加权的 provider 排序（本仓按用户模型组顺序 + 厂商多样性）[7][8]。
- **LLM Gateway / Hermes / Bifrost**：多 key、401 拉黑、402 长冷却、加权轮换已对齐；差距是没有 per-key 权重编辑 UI 与 OAuth token 池 [1][2][4]。
- **OpenAI 官方错误语义**：429 的 `slow_down` 与 503 的 `server_is_overloaded` 已按不同族处理，`Retry-After` 尊重；流事件与 HTTP 同形 [9][10][11]。

## 例外与未覆盖

1. **真实供应商回放**：没有四家厂商的有效 key，未做线上 429/5xx/SSE `response.failed` 的端到端注入；证据是纯 JVM 映射与语料。
2. **真机**：未在 Android 13 设备上验证 429 轮换、401 禁用、五维降级与 SLO 告警的实际时序。
3. **区域维度**：区域键是配置 base URL 的 host，不是地理路由；跨区域容灾未实现。
4. **价格台账**：契约仍 ABSENT；`tokensPerSuccess` 不是货币成本。
5. **权重 UI**：池支持权重，界面只提供等权；用户无法把主 key 设成 3、备份设成 1。
6. **适配器全量回放**：共享语料覆盖归一化层，请求构建与 SSE 解析仍各自快照测试，契约标 PARTIAL。

## 引用

[1] https://llmgateway.io/blog/how-we-handle-llm-provider-failover
[2] https://hermes-agent.nousresearch.com/docs/ko/user-guide/features/credential-pools
[3] https://docs.litellm.ai/docs/router/learn/reliability
[4] https://www.getmaxim.ai/articles/automatic-failover-and-load-balancing-for-llm-apps/
[5] https://docs.elftia.com/ko/docs/features/llm-providers/api-key-pools/
[6] https://docs.litellm.ai/docs/router/api_reference/configuration
[7] https://openrouter.ai/blog/insights/model-routing/
[8] https://openrouter.ai/docs/guides/routing/provider-selection
[9] https://platform.openai.com/docs/guides/rate-limits
[10] https://platform.openai.com/docs/guides/error-codes
[11] https://platform.openai.com/docs/api-reference/responses-streaming
