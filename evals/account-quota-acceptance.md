# Board 12 · 账号授权和配额验收（2026-12-12 全量重走）

本板块此前**没有验收文件、没有自评分**。`account/contract/AccountSurfaceContract.kt` 的 `board12-1` 21 项契约与 100+ 例既有测试属于「已做但从未闭环」的实现，本文件是第一次按六步闭环建立的验收正文。评分口径沿用板块 5–11：`RuntimeScorecard`（`CLAIM_THRESHOLD=9.0` / `SHORTBOARD_MIN=8.5` / `CAP_NO_EVIDENCE=8.9` / `D8_NO_DEVICE_CEILING=8.4`），板块 8 起主口径**不归一化**，`claim_9_pass` 只看工程维短板线，`strict_claim_9_pass` 为证据纪律严格视图。

## 可重跑证据

| 测试 | 用例 | 证明 |
|---|---:|---|
| `AuthorizationCallbackGuardTest` | 9 | RFC 7636 官方测试向量、S256 公式、`plain` 拒绝、state 一次性与精确比较、RFC 8252 loopback 端口例外、RFC 9207 `iss` 绑定、过期/拒绝/控制字符、1,000 例属性测试、4 条 mutation 全变红 |
| `AccountCredentialBridgeTest` | 10 | 驱动真实 `@Synchronized` `TokenRefreshCoordinator`：8 线程恰好 1 LEAD / 7 WAIT、陈旧 generation 不可回写、ROTATION_CONFLICT 不误标重登、SHA-256 前 8 字节 ref、`CredentialInvalidated`、`UNSUPPORTED → VENDOR`、Qoder 2 处本端修复 + 平台侧不排除、票据来源标记 |
| `DeviceFlowPollingEvidenceTest` | 8 | 1,000 例轮询序列、pending 保持间隔、slow_down 永久 +5、网络失败退避上限、fatal 终止、官方 8+10 错误码、3 条 mutation 变红、既有生产轮询未重写 |
| `OAuthResidueAuditTest` | 7 | 8 个 manager 全部 IN_USE、零删除、4 道删除门与 8 组回归清单、唯一的零引用类属板块 17、不变量可失败 |
| `AuthorizedPlatformCatalogTest` | 7 | 唯一 A 级新候选 OpenRouter PKCE headless、5 家明确不适合、12 家控制台型 C 级未核实、C 级不得标 READY、无空壳接口 |
| `AccountAuditBridgeTest` | 9 | 第八次零关联字段、委托板块 11→10→6 不造新桥、幂等 attach、1,000 行双向唯一反查、null 键按缺失、SIMULATED_ON_DEVICE 拒绝 |
| `AccountCapabilityProbeTest` | 7 | 24 项三态事实、4 项 `null + NO_DEVICE`、五类不变量、1 万 tick 零网络/零子进程/**零 token 读取** + enabled 对照 + no-gate mutation |
| `AccountScorecardTest` | 9 | 权重 100 / 工程 10 维、`9.264 / 8.9 / 9.312 / 3.24 / 7.20` 五情景可复算、双 ceiling、不归一化、复用板块 5 常量 |
| `Board12FullRewalkWiringTest` | 10 | 八行主循环接线、8 个新类纯 JVM、复用前序而非新桥、Qoder 两处真实修复与两处连接器分支的源码锁定、零 OAuth 删除、端到端双口径 |
| 既有 `AccountWiringTest` / `QuotaScopeGuardTest` / `TokenRefreshCoordinatorTest` | 25 / 40 / 35 | 前序已交付的账号/配额/刷新契约，本轮保留不动 |

新增 **76 例**（9+10+8+7+7+9+7+9+10）。本机纯 JVM 复刻验证：RFC 7636 测试向量一致、五情景数值一致、语料 200 例 accept 29 / reject 171 / mismatch 0；四个静态门禁全过，括号词法扫描 24 文件全 0，新增 8 个生产文件注释深度全 0。

## CI

| 项 | 结果 |
|---|---|
| 代码提交 `a750d6b8bce0` build | `48956014911` → failure：两处测试断言写错（`authPath` 语义、Kotlin 转义引号），仅 `unit-tests` 失败；`assemble` / `evals` / `audit` / `device-smoke` 全 success |
| 修正轮 `21bc06d32f79` build | `48957197765` → **success**：`assemble` / 全量 `unit-tests`（含 76 例新增）/ `evals` / `audit` / `device-smoke` 全绿，`release` tag-only 跳过 |
| 文档提交 `7737ada69f1c` build | `48958423580` → **success**（全量 `unit-tests` / `evals` / `assemble` / `audit` / `device-smoke` 全绿，`release` 跳过） |

## 11 维评分

| # | 维度 | 权重 | 分 | 依据与限定 |
|---:|---|---:|---:|---|
| 1 | 移动端浏览器授权协议正确性 | 12 | 9.40 | PKCE S256 / state 一次性 / redirect 精确 / RFC 9207 iss，1,000 例畸形回调 + 4 mutation |
| 2 | 三家平台与 Qoder 本端缺陷定位 | 12 | 9.30 | 六类能力矩阵 + 2 处本端修复 + 三条回放判据；**平台侧不可排除** |
| 3 | 同类型新平台补充的真实可核实性 | 9 | 9.20 | A/B/C 分级候选表，唯一 A 级新候选 OpenRouter；不以数量计分 |
| 4 | 九个 OAuth 残留核实严谨度 | 8 | 9.50 | 逐文件引用计数 + 零删除 + 8 组回归清单 |
| 5 | 连接器 device flow 正确性 | 8 | 9.40 | 1,000 例轮询序列 + 官方错误码锁定 + 2 处精度补强 |
| 6 | 配额与多区域口径 | 8 | 9.20 | 既有 `QuotaScopeGuard` / `TokenRefreshCoordinator` 契约 + 双区域断言，PARTIAL 项如实保留 |
| 7 | token 生命周期与并发刷新 | 10 | 9.40 | 真实协调器 8 线程恰好 1 LEAD + 陈旧回写拒绝 + rotation 冲突 |
| 8 | 凭证安全与撤销 | 9 | 9.20 | 加密 prefs / 日志掩码 / `CredentialInvalidated(ref)` / 用途声明与可撤销 |
| 9 | 审计链桥接与默认关闭态 | 8 | 9.30 | 1,000 行反查 + 幂等 attach + 1 万 tick 零副作用 |
| 10 | 测试覆盖与反面语料 | 8 | 9.50 | 每维 ≥1 可失败测试 + 十类恒真式反例 + CI 红灯证明 |
| 11 | 真机与真实账号证据 | 8 | **8.40** | 缺 Android 13 真机时序与三家真实账号回放，按 `D8_NO_DEVICE_CEILING` 封顶 |
| 合计 | **100** | — | — | — |

| 情景 | 数值 | 说明 |
|---|---:|---|
| **主口径（含全部 11 维严格加权）** | **9.264** | **≥9.0 达标**；不归一化，与板块 8–11 同规则 |
| 工程维最低分 | 9.2 | ≥8.5 → `claim_9_pass=true` |
| 全维最低分 | 8.4 | D11 证据缺口 |
| **辅口径：证据纪律封顶** | **8.9** | `strict_claim_9_pass=false` |
| 全证据情景（本轮未达） | 9.312 | D11 → 9.00，`minDim 9.0`，严格视图可正当转 true |
| 仅声明加权 | 3.24 | 68 文件 / 19,713 行 / 三家 UI / 8 manager 不得按 9 分计 |
| 既有 21 项契约逐维保守折算 | 7.20 | **非旧自评**；本板块此前无评分，仅作同口径对照 |

**裁定**：主口径 **9.264 ≥ 9.0**，达到「顶尖水平验收」；辅口径 **8.9 封顶、`strict_claim_9_pass=false`** 如实并报。`AccountScorecard.line()` 同时输出 `claim_9_pass=true`、`strict_claim_9_pass=false`、`real_device_evidence=false`、`real_account_replay=false`、`platform_hard_ceiling=false`、`no_device_ceiling=true`、`no_real_credential_ceiling=true` 与四条 note。

**与板块 7 的刻意差异**：板块 7 D9 是 OEM 碎片化平台硬天花板，补真机也不抬升、辅口径永久 false。板块 12 **没有任何平台硬天花板**：D2 是 `NO_REAL_CREDENTIAL`（平台侧不可排除，但两处本端缺陷已修），D11 是真机 + 真实账号证据缺口，补证据后严格视图可正当转 true（与板块 8/9/10/11 同类）。`no_real_credential_ceiling` 单独输出，避免把「有顶」写成「永久顶」或「无顶」。

## 与领先实现的对照

- **OpenRouter OAuth PKCE**（A）：headless 无回调、10 分钟单次 code、`/api/v1/auth/keys` 换 `sk-or-v1-`。本轮把它作为唯一 A 级可补充候选写进目录与举证，**不冒充已可一键登录**（真实 client 配置与账号回放属例外）。
- **AppAuth-Android / RFC 8252**（A/B）：Custom Tabs + PKCE + 精确 redirect，明确不支持 WebView。本轮 `AuthorizationCallbackGuard` 与之对齐并补 RFC 9207。
- **GitHub / Cloudflare device flow**（A）：官方 slow_down +5 永久、Accept JSON、错误码。读码核实仓库实现已正确，**不重写**，只补两处诊断精度。
- **RFC 9700 / 9207**（A）：授权码注入与 mix-up 防护，`AccountSurfaceContract` 自认的 ABSENT 项本轮补一处。

## 用户六条重点的逐条结论

1. 三家内置平台（WorkBuddy / Qoder / MiniMax Code）与「浏览器账号登录、无需电脑」：源码常量与登录路径核实一致。
2. Qoder 模型疑似不可用：**本端缺陷定位并修 2 处**（缺 `credentialRef`、静默票据降级）；**平台侧不可排除**，附三条回放曲线判据，不宣称已完全修复。
3. WorkBuddy / MiniMax Code：**源码级链路检查未发现断点**；「确认无问题」需真实账号回放，本轮不虚报。
4. 全球同类型接入补充：唯一 A 级新候选 **OpenRouter OAuth PKCE headless**；Claude Code / Codex CLI / Gemini CLI / Copilot / Wrangler 明确不适合，12 家控制台型标 C 未核实；已写进 `AuthorizedPlatformCatalog` 常量与软件证据行。
5. GitHub / Cloudflare 连接器：核实 `slow_down` / Accept 头 / 错误码均已正确，**不为凑改动而改**；补 `incorrect_device_code` / `device_flow_disabled` 两处诊断精度。
6. 九个 OAuth 残留：8 个 manager 全部在用（逐文件引用计数），**零删除**；清理的是「九个 OAuth = 三家内置平台」的认知混用，给出 8 组回归清单。

## 例外与未覆盖

`EXCEPTIONS.md` CC 段：三家真实账号授权回放、Android 13 真机 Doze / 回调时序、Qoder 平台侧排除、OpenRouter 真实 client 配置与一键登录、RFC 9207 在既有 `OAuthManager` 全部回调入口的接线（本轮为独立纯 JVM 防护层 + 举证，未改生产回调路径）、`AccountSurfaceContract` 其余 5 项 ABSENT（凭证泄漏事件编排、每请求成本归因、per-key 硬预算、多账号隔离矩阵、撤销广播、DPoP）、现有账号证据行收口到唯一 `AccountAuditBridge` 入口、真实额度与美元成本台账。

## 引用

[1] https://www.rfc-editor.org/rfc/rfc7636
[2] https://rfc-editor.org/rfc/rfc8252.html
[3] https://www.ietf.org/ietf-ftp/rfc/rfc8628.txt.pdf
[4] https://www.rfc-editor.org/info/rfc9700
[5] https://openrouter.ai/docs/oauth
[6] https://openrouter.ai/docs/api_reference/authentication
[7] https://docs.github.com/en/apps/oauth-apps/building-oauth-apps/authorizing-oauth-apps#device-flow
[8] https://developers.cloudflare.com/changelog/post/2026-08-04-wrangler-login-device-flow
[9] https://code.claude.com/docs/zh-TW/authentication
[10] https://support.claude.com/zh-CN/articles/13189465
[11] https://geminicli.org.cn/docs/get-started/authentication
[12] https://www.workbuddy.cn/docs/workbuddy/From-Beginner-to-Expert-Guide/Function-Description/Model
