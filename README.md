<div align="center">

# Minis Agent

**把 Agent 装进手机：工具在本地跑，模型只负责想下一步。**<br>
*An on-device Android agent: the model decides, the phone executes.*

![platform](https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square&logo=android&logoColor=white)
![kotlin](https://img.shields.io/badge/Kotlin-2.1-7f52ff?style=flat-square&logo=kotlin&logoColor=white)
![compose](https://img.shields.io/badge/Compose-Material%203-4285f4?style=flat-square)
![abi](https://img.shields.io/badge/ABI-arm64--v8a-555?style=flat-square)

[中文](#中文) · [English](#english)

</div>

---

## 中文

### 它是什么

一个运行在 Android 上的 AI Agent。模型只负责决定下一步做什么；读写文件、执行命令、操作网页、检索记忆全部发生在手机本地。命令在 Ubuntu 24.04（PRoot，aarch64）沙箱里真实执行，不经过任何云端执行环境。

单 APK，零外部服务，包名 `com.openminis.app`。

### 能做什么

| 能力 | 行为 |
|---|---|
| 改代码 | 一次编辑拆成 hunk 逐段预览，勾掉哪段哪段不写入；摘要回写到消息记录 |
| 跑命令 | 按 `&&`、`\|\|`、`;`、`\|` 拆段，逐段取合适超时；危险命令先弹审批卡 |
| 操作浏览器 | 真实触摸事件点元素（非 JS 合成 click），点前做可见/遮挡校验，点后比对页面指纹确认真的变了；DOM 采集穿透 Shadow DOM 与同源 iframe，正文按 Markdown 抽取 |
| 无头浏览器 | 沙箱内跑 Lightpanda（CDP）：导航、取正文、点击、输入、执行 JS、截图 |
| 长期记忆 | 中文 bigram + 英文整词，BM25 与稀疏向量余弦融合，RRF 合并多路结果；每次提问按当前问题召回 |
| 控制手机 | 无障碍树可操作节点快照（带稳定 nodeId）、找可点击祖先再点、点后 1.2s 内验证界面是否变化、目标在屏外自动滑动查找、截图加编号标注（SoM）供视觉模型看 |
| 特权通道 | 首选 Shizuku：装好 Shizuku 并授权一次，所有特权命令零配对直通，不用端口、不用配对码、不用重连；未装时回退到内置 adb —— adb 客户端内置于安装包，首次使用自动解包，无需联网下载；连本机「无线调试」拿到 shell 权限：不装 Shizuku、不要 root，配对一次长期有效。配对默认只填六位码（端口由系统 DNS-SD 自动发现），取不到时才需填弹窗里的 IP:端口，再不行可固定 IP:端口长期直连；配对码也可直接在通知栏输入；`link grant-all` 一次写通运行时权限、60+ appops、无障碍与通知使用权 |
| 接 MCP | 统一网关 `mcp_call`，也可直接点名 `mcp__server__tool`；启动预热并限量 |
| 拆子任务 | 子代理默认 60 轮（8–200），临近上限自动提醒收尾 |
| 可回滚 | 写文件前留旧内容，按文件或整轮回滚 |
| 装技能 | 远程技能仅 https、主机白名单、SHA-256 校验，拒绝版本降级 |
| 人格 | 一份 `SOUL.md`：我是谁 / 怎么说话 / 怎么做事 / 边界，一屏之内，随系统提示常驻 |
| 接 GitHub | Device Flow 授权或用 PAT；仓库、Issue、PR、Release、Actions 走一个 `github` 工具，token 加密存本机 |
| 看过程 | 每次工具调用写一行 NDJSON（序号、轮次、耗时、结果），可导出 |

### 架构

```
ui/chat       会话编排 · 消息块 · 流式渲染 · 工具卡片 · 上下文裁剪
adb/          自建 adb 通道 · 配对 · 连接 · 一键授权
agent/        循环控制 · 循环检测 · 子代理预算 · 审批 · 目标 · 恢复
tools/        工具实现 · 结果裁剪 · 结果缓存 · MCP 网关 · hunk 拆分
sandbox/      PRoot 会话 · 超时策略 · 检查点 · 大结果落盘
data · provider · memory · skills · observability · speech
              Room 持久化 · 模型接入 · 检索索引 · 技能雷达 · 事件流 · 语音
```

一次工具调用的链路：模型给出调用 → 查结果缓存 → 未命中进 `executeTool` → 危险命令过审批 → 沙箱执行 → 结果裁剪 → 超限落盘 → 写事件流 → 回填消息块。

### 几条硬规则

- **循环要认得出噪声。** 先时间戳、UUID、百分比归一，再比对；同一件事重复到阈值才判定。
- **审批分三档。** `SAFE` 直接跑，`WARN` 弹卡，`BLOCK` 点多少次都不放行；指纹去引号、压空白、数字归零。
- **裁剪不砍尾巴。** 保留头尾、优先保住中文报错、折叠重复行；被折叠的部分记长度并可回取。
- **摘要写回消息。** 重选 hunk 后摘要落到 `parts_json`，重启、切会话都对得上。

### 构建

```bash
# JDK 17 · Android SDK 36 · NDK（native 桥接）
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

CI 两层：`assemble` 是硬门禁，`unit-tests` 独立跑并单独上传报告。

### 边界

- 发布包为 debug 签名，仅供自测；对外分发请用自有 keystore 重签。
- 首次解压 rootfs 需要等待；部分厂商 ROM 会限制后台进程与无障碍服务，需手动放行。
- 设备侧执行意味着耗电与发热高于纯云端方案。

---

## English

### What it is

An AI agent that runs on Android. The model only decides the next step; reading and writing files, running commands, driving pages and recalling memory all happen on the phone. Commands execute for real inside an Ubuntu 24.04 PRoot sandbox (aarch64) — no cloud execution environment.

One APK, no external service, package `com.openminis.app`.

### What it does

| Capability | Behaviour |
|---|---|
| Edit code | Each edit is split into hunks and previewed per section; unchecked hunks never land, and the summary is written back to the message record |
| Run commands | Segments split on `&&`, `\|\|`, `;`, `\|` with per-segment timeouts; risky commands raise an approval card first |
| Drive a browser | Elements are clicked with real touch events (not synthetic JS clicks), checked for visibility and occlusion first, and the page fingerprint is compared afterwards to prove the click landed; DOM collection pierces shadow roots and same-origin iframes, and text extraction returns Markdown |
| Headless browser | Lightpanda over CDP inside the sandbox: navigate, read text, click, type, run JS, screenshot |
| Remember facts | CJK bigrams plus Latin words, BM25 fused with sparse-vector cosine, lists merged with RRF — every prompt recalls against the current question |
| Control the phone | Actionable-only accessibility snapshots with stable node ids, clickable-ancestor resolution, a 1.2 s post-action check that the screen actually moved, scroll-until-found, and numbered screenshot marks (SoM) for vision models |
| Privileged channel | Shizuku first: once Shizuku runs and this app is authorised, every privileged command goes through it with no port, no pairing code and nothing to reconnect; without it the app falls back to the bundled adb client — the adb client is bundled in the APK and unpacks itself on first use, so nothing is downloaded; it connects to this phone's Wireless debugging for shell access: no Shizuku, no root, one pairing that persists. Pairing needs only the six-digit code (ports come from the platform DNS-SD resolver), falls back to the dialog's IP:port, then to a pinned host:port; the code can also be typed straight from the notification shade; `link grant-all` writes runtime permissions, 60+ appops, accessibility and notification access in one shot |
| Speak MCP | One gateway `mcp_call`, or call `mcp__server__tool` directly; prewarmed on start with caps |
| Split work | Sub-agents run 60 turns by default (8–200), warned near the cap to wrap up |
| Roll back | Prior content kept before every write; roll back one file or a whole run |
| Install skills | Remote skills need https, an allowlisted host and SHA-256; version downgrades refused |
| Persona | One `SOUL.md` — who / voice / how I work / limits — a single screen that rides in the system prompt |
| GitHub | Device-flow sign-in or a PAT; repos, issues, PRs, releases and Actions through one `github` tool, token encrypted on device |
| Watch it run | Every tool call appends an NDJSON line (seq, turn, duration, outcome), exportable |

### Architecture

```
ui/chat       session orchestration · message blocks · streaming · tool cards · context trim
adb/          own adb channel · pairing · connect · one-shot grant
agent/        loop control · loop detection · sub-agent budget · approval · goals · recovery
tools/        tool implementations · result trim · result cache · MCP gateway · hunk split
sandbox/      PRoot session · timeout policy · checkpoints · large-result offload
data · provider · memory · skills · observability · speech
              Room persistence · model access · retrieval index · skill radar · event stream · speech
```

Path of one tool call: model emits a call → result cache → miss enters `executeTool` → risky commands pass approval → run in the sandbox → trim → offload oversized parts → write the event stream → update the message block.

### Non-negotiables

- **Loop detection ignores noise.** Timestamps, UUIDs and percentages are normalized before comparison; only genuine repetition crosses the threshold.
- **Three approval tiers.** `SAFE` runs, `WARN` raises a card, `BLOCK` never proceeds. Fingerprints strip quotes, collapse whitespace and zero out digits.
- **Trimming keeps both ends.** Head and tail survive, Chinese error terms are protected, repeated lines collapse, and the omitted remainder is recorded and fetchable.
- **Summaries live in the message.** After a hunk re-selection the summary lands in `parts_json`, so it survives restarts and session switches.

### Build

```bash
# JDK 17 · Android SDK 36 · NDK for the native bridges
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

CI has two layers: `assemble` is the hard gate, `unit-tests` runs separately and uploads its report.

### Limits

- The published APK carries a debug signature for internal testing; re-sign with your own keystore before distribution.
- The first rootfs extraction takes a while; some vendor ROMs throttle background processes and accessibility services.
- On-device execution costs more battery and heat than a pure cloud agent.
