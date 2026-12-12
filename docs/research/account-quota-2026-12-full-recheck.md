# 账号授权和配额全量重走调研（2026-12-12）

本文件是板块 12「全量重走」第 1 步产出。板块 12 此前**没有 `DELIVERY.md` 章节、没有 evals 验收文件、没有自评分**（任务书台账第 12 行仍为「未开始」），但仓库里已有 `account/contract/AccountSurfaceContract.kt` 的 `board12-1` 21 项契约、`TokenRefreshCoordinator`、`QuotaScopeGuard`、`AccountWiringTest`(25 例) / `QuotaScopeGuardTest`(40 例) / `TokenRefreshCoordinatorTest`(35 例) 等前序工作——这些属于「已做但从未闭环」的实现，本轮纳入现状盘点，不重复造轮子，也不虚构一个「旧 8.xx 分」。完整 5 章 / 分级引用报告与 `data_scorecard.csv` 另存于本次开发工作区。

## 1. 协议与「全程无需电脑」的一手核实

| 规范 | 状态 | 与本板块的关系 |
|---|---|---|
| RFC 7636 PKCE | Standards Track 2015 | 公共客户端 S256 强制；`BASE64URL(SHA256(ASCII(verifier))) == challenge`，`plain` 仅兼容 |
| RFC 8252 Native Apps | BCP 2017 | 手机这类有能力设备**必须**浏览器授权码 + PKCE；redirect URI 精确匹配（loopback 仅端口例外）；`127.0.0.1` IP literal，`localhost` **NOT RECOMMENDED** |
| RFC 8628 Device Grant | Standards Track 2019 | 原文明确需 **secondary device** 且「not intended to replace browser-based OAuth in native apps on capable devices like smartphones」——判定 device-flow-only 平台不符合用户第 4 点的硬依据 |
| RFC 9207 | Standards Track 2022 | 回调 `iss` 必须与原 issuer 精确比对防 mix-up；PKCE 不能替代。仓库 `AccountSurfaceContract` 已把 `RFC9207_ISS_MIXUP` 标 **ABSENT** |
| RFC 9700 | BCP 2025-01 | §4.5 授权码注入：PKCE 与 OIDC nonce 是两类对策 |
| RFC 9449 DPoP / 8414 AS Metadata / 9728 PRM / 9126 PAR | Proposed Standard | 已核实状态，本轮不落地；不把草案写成正式规范 |
| RFC 10017 / 10027 | BCP 2026-08（据 cited-by，B 级） | 只作方向参考 |

判据（可证伪）：必须同时满足 (a) 官方浏览器账号授权、(b) 凭据可直接发往该平台公开模型推理端点、(c) 全程无需电脑或第二设备。

**逐家核实结果**：
- **OpenRouter**（A，唯一可补充新候选）：官方 OAuth PKCE 文档给出 localhost 任意端口 / public URL / **headless（不填 callback_url，页面直接显示一次性 code，10 分钟有效）**；换 `/api/v1/auth/keys` 得用户级 `sk-or-v1-` API key，可再调 `/api/v1/chat/completions`。headless 形态无需起 loopback server，最适合 Android 13 非 root。
- **Claude / Claude Code**（A）：官方帮助中心说明订阅 OAuth 用量「旨在支持 Anthropic 原生应用」，`ANTHROPIC_API_KEY` 才是 Console API → **不适合**。
- **OpenAI / Codex CLI**（A/B）：PKCE `127.0.0.1:43127` 回环、无 device code 回退，token 用于 Codex 后端 / 企业网关 → **不适合**通用接入。
- **Gemini CLI**（A-）：需「能与终端通信的机器上的浏览器」，本地缓存凭据走 Cloud Code / Code Assist 私有端点 → 不作官方通用接入。
- **GitHub Copilot**（A 官方 device flow + B 第三方 dossier）：device flow 需第二设备，且需二次换取 session token 与 IDE 指纹头 → **不适合**。
- **Cloudflare Wrangler**（A，2026-08-04 changelog）：`--device` 是 RFC 8628，属运维登录不是模型平台 → 不属于候选。
- **国内平台（Qwen / GLM / DeepSeek / Kimi / MiniMax / 硅基流动 / 火山 / 千帆）与 Groq / Cerebras / Together / Fireworks**：本轮**未核实到**官方「浏览器账号授权直接颁发可调用推理端点 token」的路径，标 **C（未核实）**，一律不写成「支持」。
- **三家内置**（WorkBuddy / Qoder / MiniMax Code）：源码链路与官方文档见第 3 节。

## 2. 现状盘点（读 `main` 源码，不沿用任何简报）

约 68 文件 / 19,713 行。`builtInPlatforms` 恰为 workbuddy / qoder / minimax，各带国内/国际双区域。`ProviderFactory` 已注册 `ProviderType.qoder → QoderChatProvider`、`workbuddy`、`minimaxCode`。`AccountSurfaceContract` 21 项：多数 PROVIDED，`TOKEN_REFRESH_COORDINATION` / `RATE_LIMIT_SCOPE_QUOTA_PREFLIGHT` PARTIAL，6 项 ABSENT。

**六个真实断点**（本轮核实，不是旧简报转述）：
1. **板块 11 的四条接线契约 `board12_implemented=false`，从未落地**。
2. **RFC 9207 issuer 绑定 ABSENT**（`stateMatches()` 只验 state）。
3. **主循环零接线**：板块 1–11 证据行都在 `ChatViewModel`，账号侧一行没有。
4. **第八次「零关联字段」**：所有新账号 / 配额证据行无 `trace_id / span_id / session_id / chain_seq / event_hash`（板块 5 2/28、6 0、7 0、8 0、9 0、10 0、11 0）。
5. **Qoder 两处本端缺陷**：`QoderChatProvider` 未 override `credentialRef`（401 无法精确归因）；`QoderApi.chatToken()` 在 job token 交换失败时**静默**退回 deviceToken 且无任何来源标记，掩盖「登录成功但模型不可用」。
6. **无量化举证、无三态探针、无可机算评分**：21 项契约是静态清单，8 线程刷新「恰好一次」只在文档里声明。

**核实为不构成断点 / 重要纠错**（不为凑改动而改）：
- Qoder 的 `MODELS_ALIAS` 5 个 key 与 `FALLBACK_MODELS` 5 个 id **完全一致**，`fetchModels` 有 v2→v3→fallback 三级回落 → 不是「模型不可用」的原因。
- GitHub / Cloudflare 的 `post()` **已带** `Accept: application/json`；`classify()` 已覆盖官方错误码；`slow_down → interval += 5L` **永久增加**正确；`authorization_pending → Unit` 保持间隔正确；`+2L/+1L` 只在网络失败 / 不可读响应分支，是退避不是 bug。**不重写已验证的轮询状态机**，只补 `incorrect_device_code` / `device_flow_disabled` 两处诊断精度。
- **九个 OAuth 全部在用**：8 个 manager 分别被 `ProviderRepository` / `ProviderFactory` / `AddProviderScreen` / `QuotaStore` / `TokenRefreshCoordinator` / `ChatViewModel` / `AnthropicProvider` 引用（4–13 文件不等），全仓 `auth/` / `github/` / `cloudflare/` / `account/` 零引用扫描**无死 OAuth 文件**（唯一零引用是板块 17 的 `service/AgentNotificationContent.kt`，本轮不动）。用户第 6 点「核实后清理无用残留，不误删在用的配置」的正确落地是**零删除 + 逐文件引用计数证据 + 把「九个 OAuth」与「三家内置浏览器登录平台」拆成两层**。

## 3. Qoder「模型不可用」的定位（用户第 2 点）

源码核实：Factory 已注册、别名表一致、目录三级回落、队列 `10605` 已处理 → 不是「没注册 / 模型列表空」。

**本端可修缺陷（已修 2 处）**：① 补 `QoderChatProvider.credentialRef`（SHA-256 前 8 字节，落板块 11 契约）；② `chatTokenWithSource()` 显式标记 `job_token / device_token_fallback / missing` 并输出 NDJSON，**不改变成功路径语义**，只让诊断可见。

**平台侧不可排除**（无真实账号）：COSY 签名变更、gateway 迁移、captcha-gated 403、`/api/v1/me/jobToken` 交换失败、`10605` 排队。可证伪区分方法（三条回放曲线）：登录成功但 catalog 403 → 目录侧；catalog 成功但 jobToken 404/403 → 票据侧；jobToken 成功但 chat 401 → 对话侧。**本轮不宣称「已确认平台侧问题」，也不宣称「已完全修复」**（`QODER_PLATFORM_SIDE_EXCLUDED=false`、`QODER_FULLY_FIXED_CLAIM=false`）。

**用户第 3 点的诚实口径**：WorkBuddy / MiniMax Code 的**源码级链路检查**已完成（入口、token 存储、模型列举、调用、额度、双区域、Factory 注册均存在），但「确认无问题」需要真实账号回放；本轮只写「源码级未发现断点，线上可用性未验证」。

## 4. 端侧形态与「不适合」清单

- 主路径（纯 JVM 可举证）：回调防护、并发刷新、设备流策略、引用计数审计、平台候选目录、评分器。
- 既有主路径（不改）：`EncryptedPrefsFactory` 加密存储、`OAuthLogRedaction` 掩码、备份凭据恢复、Custom Tabs / App Links、`OAuthWaitService` 保活。
- **不适合（写进常量、不保留空壳接口）**：真实账号回放代理（需付费额度与授权）、桌面 OAuth 回调服务器（违背「全程无需电脑」）、DCR、云端 token 中转、常驻 Node/Python auth server、PRoot guest 代理、DPoP / Keystore 硬件背书 / 跨进程刷新锁（需真机与平台支持）、device-flow-only 模型平台（RFC 8628 需第二设备）、控制台 API-key-only 平台（C 级未核实）。

## 5. 独立裁定：9.0+ 可达性

11 维加权（合计 100，不归一化，与板块 8–11 同规则）：**主口径 9.264（≥9.0 达标）**，工程 10 维 min 9.2 ≥ 8.5 → `claim_9_pass=true`；**辅口径 8.9 封顶 `strict_claim_9_pass=false`**（D11 真机 + 真实账号 = 8.4 < 8.5）。全证据情景 **9.312**（本轮未达）、仅声明 **3.24**、既有 21 项契约逐维保守折算 **7.20**（**非旧自评**，本板块此前无评分）。

天花板逐维判定：D1/D3/D4/D5/D6/D7/D8/D9/D10 纯 JVM 可全举证；D2 是 `NO_REAL_CREDENTIAL`（平台侧不可排除，但本端缺陷已修）；D11 是 `NO_DEVICE_EVIDENCE` + `NO_REAL_CREDENTIAL`。**没有一维是板块 7 那种补真机也抬不动的 OEM 平台硬天花板**，故 `platform_hard_ceiling=false`、`no_device_ceiling=true`、`no_real_credential_ceiling=true`，补一次三家真实账号回放 + 一次 Android 13 真机时序后严格视图可正当转 true。

**结构处置（不做大拆）**：8 个 manager 是按 ProviderType 分派的纵切实现，`TokenRefreshCoordinator` / `QuotaScopeGuard` 是横切策略，`github/` / `cloudflare/` 是连接器，`account/contract/` 是契约——**不是重复分层**（与板块 9 误判 radar/scout、10 误判 guard/governor、11 误判 thinking/voice 同类风险）。本轮只新增薄防护层 + 契约实现，不动已验证的多厂商分派、加密、日志、备份路径。

## 6. 资料与证据边界

A：RFC 7636 / 8252 / 8628 / 9700 / 9207 原文与 RFC Editor cited-by；OpenRouter `/docs/oauth` 与 `/docs/api_reference/authentication`；Anthropic 帮助中心与 Claude Code 验证文档；GitHub Docs device flow；Cloudflare Developers Wrangler changelog 2026-08-04；WorkBuddy 官方模型配置文档。A-：OpenAI/Codex 网关文档、Gemini CLI 官方验证设置（官方页本轮部分不可达，经文档族与 SDK 交叉）。B：AppAuth-Android README（RFC 8252 / Custom Tabs / 明确不支持 WebView）、Copilot 第三方 dossier（仅作「不适合」反例，不作承重事实）。C：国内平台与 Groq/Cerebras/Together/Fireworks 的浏览器 OAuth 路径（未核实，不作事实引用）。

所有新证据行标 JVM / 静态矩阵 / 契约模型，不冒充 DEVICE / MEASURED；主口径 9.264 是含全部 11 维的严格加权工程证据分，**不是真机实测、不是真实账号回放**；无厂商自报数字进评分。安全内容只从防御加固 / 授权测试 / 自有系统口径陈述，token 使用要求用户显式授权、用途声明、可撤销，审计行零 token / code / cookie。
