<div align="center">

# Minis Agent

**An AI agent that runs on your phone.**<br>
The model decides the next step; files, commands, pages and memory stay on the device.

![platform](https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square&logo=android&logoColor=white)
![kotlin](https://img.shields.io/badge/Kotlin-2.1-7f52ff?style=flat-square&logo=kotlin&logoColor=white)
![compose](https://img.shields.io/badge/Compose-Material%203-4285f4?style=flat-square)
![abi](https://img.shields.io/badge/ABI-arm64--v8a-555?style=flat-square)
![license](https://img.shields.io/badge/license-Apache--2.0-2f6f4e?style=flat-square)

[中文](#中文) · [English](#english)

</div>

---

## 中文

### 这是什么

Minis 是一个 Android 应用：接上你自己的模型 API，就能让 Agent 在手机上读文件、改代码、跑命令、开网页、查记忆。命令在本地 Ubuntu 24.04（PRoot，aarch64）沙箱里真实执行，不经过云端执行环境；模型只负责决定下一步做什么。

单 APK，包名 `com.openminis.app`，许可证 [Apache-2.0](LICENSE)。

### 运行要求

- Android 8.0（API 26）及以上，arm64-v8a 设备；以 Android 13 为基线
- 首次启动需要联网下载并解压约 1.5 GB 的根文件系统，建议留 3 GB 以上空间
- 不需要 root；跨应用操作需要手动开启无障碍服务

### 安装

从 [Releases](https://github.com/ezuoju2-maker/Minis-Agent/releases) 下载 APK 安装。首次进入会话时自动准备 Linux 环境，可以先在「设置 → 兼容性自检」里检查设备条件。

### 能做什么

| 能力 | 说明 |
|---|---|
| 改代码 | 编辑拆成 hunk 逐段确认，未勾选的部分不写入 |
| 跑命令 | 按 `&&`、`\|\|`、`;`、`\|` 拆段并分别设置超时，高风险命令先弹审批 |
| 操作浏览器 | 内置 WebView 浏览器，按无障碍树或坐标点击、输入、滚动、前进后退 |
| 无头浏览器 | 沙箱内 Lightpanda（CDP）：导航、取正文、点击、输入、执行 JS、截图 |
| 长期记忆 | 中文 bigram + 英文整词，BM25 与稀疏向量融合，按当前问题召回 |
| MCP | 统一入口 `mcp_call`，也可直接调用 `mcp__server__tool` |
| 子任务 | 子代理独立预算运行，可嵌套，结果回到主会话 |
| 可回滚 | 写文件前保留旧内容，支持单文件或整轮回滚 |
| 技能 | 从 URL 或文件安装，校验 https、主机白名单与 SHA-256 |
| 人格 | `SOUL.md` 定义说话方式与做事边界，常驻系统提示 |
| GitHub | Device Flow 或 PAT 授权，仓库、Issue、PR、Release、Actions 走 `github` 工具 |
| 定时任务 | 到点自动执行，可只在本机通知 |
| 语音 | 语音输入与朗读，可接系统或第三方语音服务 |
| 过程可查 | 每次工具调用写一行 NDJSON，可导出 |

### 架构

```
ui/chat       会话编排 · 消息块 · 流式渲染 · 工具卡片 · 上下文裁剪
agent/        循环控制 · 循环检测 · 子代理预算 · 审批 · 目标 · 恢复
tools/        工具实现 · 结果裁剪 · 结果缓存 · MCP 网关 · hunk 拆分
sandbox/      PRoot 会话 · 超时策略 · 检查点 · 大结果落盘
data · provider · memory · skills · observability · speech
              Room 持久化 · 模型接入 · 检索索引 · 技能仓库 · 事件流 · 语音
```

一次工具调用的路径：模型给出调用 → 查结果缓存 → 未命中进入 `executeTool` → 风险命令过审批 → 沙箱执行 → 结果裁剪 → 超限落盘 → 写事件流 → 回填消息块。

### 构建

```bash
# JDK 17 · Android SDK 36 · NDK（native 桥接）
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

正式包需要用注入的 keystore 签名，细节见 [`docs/distribution.md`](docs/distribution.md)。CI 跑单元测试、离线评测与静态审计。

### 文档

- [`docs/architecture.md`](docs/architecture.md) — 分层与数据流
- [`docs/agent-loop.md`](docs/agent-loop.md) — 主循环、预算与退出条件
- [`docs/permissions.md`](docs/permissions.md) — 每个权限的用途
- [`docs/threat-model.md`](docs/threat-model.md) — 信任边界与威胁模型
- [`SECURITY.md`](SECURITY.md) — 漏洞上报方式

### 已知限制

- 首次解压根文件系统需要等待；部分厂商 ROM 会限制后台进程和无障碍服务，需要手动放行
- 本地执行比纯云端方案更耗电、更发热
- x86 与 32 位设备无法运行沙箱

---

## English

### What it is

Minis is an Android app. Connect your own model API and the agent can read files, edit code, run commands, browse pages and search memory on the phone. Commands execute for real inside an Ubuntu 24.04 PRoot sandbox (aarch64), with no cloud execution environment; the model only decides what to do next.

One APK, package `com.openminis.app`, licensed [Apache-2.0](LICENSE).

### Requirements

- Android 8.0 (API 26) or newer, arm64-v8a; Android 13 is the baseline
- The first launch downloads and extracts a ~1.5 GB root filesystem; keep at least 3 GB free
- No root. Cross-app control needs the accessibility service enabled by hand

### Install

Download the APK from [Releases](https://github.com/ezuoju2-maker/Minis-Agent/releases). The Linux environment is prepared on the first session; **Settings → Compatibility check** verifies the device first.

### What it does

| Capability | Behaviour |
|---|---|
| Edit code | Edits are split into hunks; unchecked hunks never land |
| Run commands | Split on `&&`, `\|\|`, `;`, `\|` with per-segment timeouts; risky commands raise an approval card |
| Drive a browser | Built-in WebView browser: click, type, scroll, go back and forward by accessibility tree or coordinates |
| Headless browser | Lightpanda over CDP in the sandbox: navigate, read text, click, type, run JS, screenshot |
| Remember facts | CJK bigrams and Latin words, BM25 fused with sparse-vector cosine, recalled per question |
| Speak MCP | One gateway `mcp_call`, or call `mcp__server__tool` directly |
| Split work | Sub-agents run with their own budget and return a summary |
| Roll back | Previous content is kept before every write; roll back a file or a whole run |
| Skills | Installed from URL or file, with https, host allowlist and SHA-256 checks |
| Persona | `SOUL.md` sets voice and boundaries and rides in the system prompt |
| GitHub | Device-flow or PAT; repos, issues, PRs, releases and Actions through one `github` tool |
| Scheduled tasks | Run on a schedule, optionally notifying only on the device |
| Speech | Voice input and read-aloud, using system or third-party services |
| Observability | Every tool call appends an NDJSON line, exportable |

### Architecture

```
ui/chat       session orchestration · message blocks · streaming · tool cards · context trim
agent/        loop control · loop detection · sub-agent budget · approval · goals · recovery
tools/        tool implementations · result trim · result cache · MCP gateway · hunk split
sandbox/      PRoot session · timeout policy · checkpoints · large-result offload
data · provider · memory · skills · observability · speech
              Room persistence · model access · retrieval index · skill store · event stream · speech
```

Path of one tool call: model emits a call → result cache → miss enters `executeTool` → risky commands pass approval → run in the sandbox → trim → offload oversized parts → write the event stream → update the message block.

### Build

```bash
# JDK 17 · Android SDK 36 · NDK for the native bridges
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Official builds need an injected keystore; see [`docs/distribution.md`](docs/distribution.md). CI runs unit tests, offline evals and the static audit.

### Docs

- [`docs/architecture.md`](docs/architecture.md) — layers and data flow
- [`docs/agent-loop.md`](docs/agent-loop.md) — loop, budget and exit conditions
- [`docs/permissions.md`](docs/permissions.md) — what every permission is for
- [`docs/threat-model.md`](docs/threat-model.md) — trust boundaries
- [`SECURITY.md`](SECURITY.md) — reporting a vulnerability

### Known limits

- The first rootfs extraction takes a while; some vendor ROMs throttle background work and accessibility services
- On-device execution costs more battery and heat than a cloud agent
- x86 and 32-bit devices cannot run the sandbox

---

## License

[Apache-2.0](LICENSE)
