> 本文件是板块 7 改动前的深度调研记录，写于 2026-12-11。
> 证据等级（事实 / 推断 / 未证实）与基准口径以正文标注为准；
> 仓库现状盘点、改动与验收结论见 `DELIVERY.md` 板块 7 与 `evals/device-control-acceptance.md`。

# Android 端 AI Agent 设备控制能力深度调研与 Minis Agent 集成方案

## 摘要

结论一：顶尖实现「像人一样操控」的本质不是截图更准，而是把 AccessibilityService 的输出当成**可执行的结构化动作面**——节点级 `performAction(ACTION_CLICK / ACTION_SET_TEXT / ACTION_SCROLL_FORWARD)` 优先，`dispatchGesture` 只兜手势，`takeScreenshot` 只兜无语义界面。Android 官方 API 自 API 21 起即提供 `ACTION_SET_TEXT`（值 2097152）与全套滚动/选择动作，且 `AccessibilityNodeInfo` 明确「可能与 View 层级不一一对应」，这正是语义控制能绕过像素的依据 [1][2]。

结论二：可直接借鉴的开源实现按可落地性排序为：AndroidWorld Accessibility Forwarder（多窗口 Forest + 跨帧稳定 ID + 100ms 周期采样）→ DroidRun Portal（索引化可交互元素 + ContentProvider/本地 HTTP 双通道 + 自定义 IME）→ AutoDroid（功能感知 UI 表示 + 探索式记忆）→ MobileAgentBench（Accessibility 事件级成功判定）→ uiautomator2 的等待/重试/会话监控范式 [3][4]。

结论三：行业数据表明语义树路线并不弱于视觉路线——MobileAgentBench 中基于视图层级的 AutoDroid（GPT-3.5）成功率 27%，高于 GPT-4V 的 MobileAgent（26%）与 AndroidArena（22%）；主要失分点是「不知道何时结束」与「静默失败」[5]。扰动基准 AndroidReality 显示真实界面波动会让 8 个 agent 掉 13–36 个百分点 [6]。

结论四：对 Minis Agent 最关键的一条架构判断是：PRoot 内的 Ubuntu 进程**不能**直接拿 Binder 调 AccessibilityService，必须以宿主线程（Kotlin 层）为唯一执行权威，PRoot 侧只发意图、收结果；否则免 root 与稳定性都无从谈起（推断，见第四章）。

结论五：Android 13 侧载应用默认「受限设置」会静默屏蔽无障碍开关，是端侧 Agent 开箱失败率最高的单一来源，必须做引导页而非报错 [7]。所有涉及真机 ROM、锁屏、安全键盘、分屏的项均须进例外清单（第十章）。

## 一、调研边界与判读口径

本章先固定证据等级与适用边界，避免后文把「论文结论」「项目实现」「工程推断」混为一谈。全文对每条判断标注三类来源属性：事实（官方文档、论文、可核查仓库源码或 README 原文），推断（基于事实的架构推论，面向 Minis Agent 的具体建议），以及未证实（公开资料未披露或需真机验证）。凡标「建议」者均为推断，不是任何现有项目的既成事实。

目标仓库约束决定了本次调研的筛选标准比通用手机 Agent 更苛刻。Minis Agent 是 Kotlin/Android 端侧 Agent，命令在 PRoot 沙箱内 Ubuntu 执行，Android 13（API 33）为基线，需覆盖大部分安卓设备，全部功能免 root，且不依赖云端执行环境。这四条约束直接排除了大量主流方案：AutoDroid 官方 README 自述「requires connecting to a host machine via adb, instead of a standalone on-device solution」，并注明仅供研究、可能执行非预期操作 [8]；DroidRun 主框架默认经 ADB 与 Portal 通信（`adb shell content query --uri content://com.droidrun.portal/a11y_tree`）[9]；Open-AutoGLM、OpenGUI 一类「手机装客户端 + 电脑跑规划」的架构同样不满足「不依赖云端/主机执行环境」。因此本报告对这类项目只取**端侧那一部分机制**（Portal 的元素索引与 IME、AutoDroid 的 UI 表示与记忆），不取它们的控制通道。

基线选 Android 13 是有利条件而非限制。API 33 已具备 `takeScreenshot`（API 34 更完整，但 33 有无障碍截图相关能力需按具体 API 核对）、`dispatchGesture`（API 24+）、全量节点动作、以及 `FLAG_REPORT_VIEW_IDS` 等能力；真正卡住的是 Android 13 引入的「受限设置」策略与各家 ROM 的省电清理，而不是 API 缺失 [2][7]。

评分与对照部分（第八章）刻意不给出「 Minis Agent 当前得分」，因为仓库当前实现细节（是否已建节点注册表、是否有动作日志、是否已有风险闸门）不在本次可核查材料内；报告给的是**可逐项打分的标尺与满分条件**，供后续自评 9.0+ 时逐条对齐。所有基准数字均来自公开论文或榜单页面，口径不同处已注明，不做跨口径平均。结构化数据另存为 [基准数据表](device-control-benchmarks.csv)。

## 二、语义控制为什么能替代截图

本章核心论点：无障碍树之所以能支撑「像人一样直接操控」，是因为它同时提供了三样截图给不了的东西——可寻址的动作目标、动作执行结果的系统级回执、以及跨帧可比对的界面身份。截图只能提供第三者的近似（像素位置），且位置会随字体、密度、主题、动画漂移。

### 节点动作是「意图级」而非「坐标级」

`AccessibilityNodeInfo.performAction()` 最终经 `AccessibilityInteractionClient.performAccessibilityAction(mConnectionId, mWindowId, mSourceNodeId, action, null)` 送到系统，由 View 的 `performAccessibilityAction` 或 `AccessibilityDelegate` 处理；节点对服务是不可变的（immutable），状态变更调用会报错 [1]。这意味着一次 `ACTION_CLICK` 命中的是**应用语义上的那个按钮**，而不是屏幕上的某个点：按钮被 TouchDelegate 放大了可触摸区、被父容器拦截了点击、甚至完全没有可见像素（TalkBack 专用节点），语义点击依然生效。MobileAgentBench 论文专门用一张图论证了这一点：开发者常把 touchable area 做得比 view border 大，坐标 hit-test 在边界外会误判，而「finding the correct view to respond to a clicking event is called a hit test, and it's only accurate if performed by the Android UI system」，所以该基准直接用 AccessibilityService 捕获真实点击事件做判定 [5]。这是对「坐标路线上限」最有力的反方证据。

动作面比多数 Agent 实际用到的宽得多。API 23 起有 `ACTION_SCROLL_LEFT/RIGHT/UP/DOWN`、`ACTION_SCROLL_TO_POSITION`（配 `ACTION_ARGUMENT_ROW_INT/COLUMN_INT`，依赖 `getCollectionInfo()`）；API 24 有 `ACTION_SET_PROGRESS`（滑块、进度条）；API 21 有 `ACTION_SET_TEXT`（空串即清空，光标置于末尾）、`ACTION_SET_SELECTION`、`ACTION_PASTE`、`ACTION_COPY`；还有 `ACTION_EXPAND/COLLAPSE`、`ACTION_DISMISS`（可关闭的 snackbar/提示条）、`ACTION_ACCESSIBILITY_FOCUS` [1]。API 34 新增 `ACTION_SCROLL_IN_DIRECTION`，官方说明它应用于「widget does not have clear row and column semantics」，且实现方需发 `TYPE_VIEW_TARGETED_BY_SCROLL` 事件 [1]——Minis Agent 基线是 33，这条只能做 `Build.VERSION.SDK_INT >= 34` 的分支增强，不能当基线能力。API 37 的 `EXTRA_DATA_REQUEST_LAYOUT_BASED_ACTIONS_KEY` 可让目标 View 重算「是否真的可点」（解决被遮挡却报 clickable 的误报），同样只能远期跟进 [1]。

由此得出第一条设计原则（建议）：动作原语应当按「语义动作 → 焦点+按键 → 手势路径 → 坐标点击」四级降级，而不是「截图找点 → 点」。大多数 Agent 的失败不是模型看不准，而是明明有 `ACTION_CLICK` 可用却去算像素。

### 多窗口 Forest 才是真实屏幕

单看 `getRootInActiveWindow()` 会系统性漏掉弹窗、输入法、分屏与系统 surface。AndroidWorld 的 Accessibility Forwarder 明确把 `AccessibilityService.windows`（多窗口）整体序列化为 Forest，默认每 100ms（`LogFlags.a11yTreePeriodMs`）在后台线程采样一次，用 BFS 逐层遍历并以协程 `async/awaitAll` 并行处理各层节点，每个节点带 `text`、`className`、`boundsInScreen`、`isClickable`、`isEnabled`、`viewIdResourceName`，并由 `UniqueIdsGenerator` 分配线程安全递增 `uniqueId` 以支持跨帧追踪同一元素 [3]。DroidRun Portal 同样声明「Supports multi-window environments」，并为可交互元素（clickable / checkable / editable / scrollable / focusable）自动分配唯一 index，处理嵌套元素与可滚动容器 [9]。

这两处实现共同说明一件事：**「像人一样」的前提是先获得与人眼等价的完整视野**，包括悬浮层、IME、权限弹窗、分屏第二窗；只取 active window 的 Agent 在权限弹窗出现时会「看不见」对话框而继续点击底层，这正是误触的主要来源之一（推断）。

### 稳定标识的三条现实路径

节点跨帧稳定标识是动作原子性与回放的基础，但没有任何一条是银弹。

表1：节点稳定标识三条路径的适用面与失效条件

| 路径 | 来源实例 | 稳定条件 | 典型失效 |
|---|---|---|---|
| resource-id + 文本 + 类 + 序号 | uiautomator2 selector、AutoDroid | 同一版本 UI、id 不复用 | 列表复用、id 为空 |
| 递增 uniqueId（帧内索引） | AndroidWorld Forwarder [3] | 单帧内有效 | 树重排即失效 |
| 结构路径（窗口类型+类路径+兄弟序号） | 建议自研 | 结构不变 | Compose 合并节点、Flutter 虚拟树 |

`viewIdResourceName` 在原生 View 上是最稳的，但 Compose 默认不产生资源 id，Flutter 返回的是 `virtualViewId`（Flutter 的 `AccessibilityBridge` 用 `AccessibilityNodeProvider` 把 SemanticsNode 伪装成 EditText/Button/ImageView，id 是虚拟的）[10][11]。因此建议的复合键为：`windowType + package + className + resourceId(可空) + 归一化text/contentDesc + 结构路径 + 同类兄弟序号`，并对「仅时钟/角标变化」做归一化，避免整树指纹抖动（DroidPath 一类实现用 64 位 FNV-1a 指纹过滤时钟、价格、角标、系统浮层噪声，属社区项目、未经本报告独立验证，仅作思路参考）。

## 三、顶尖开源实现的源码级机制

本章逐一拆解可核查实现的关键机制，并标注哪些能整体搬进 Minis Agent、哪些只能搬思想。结论先行：最贴近 Minis Agent 形态的是「端内 AccessibilityService + 本地结构化 API」这一层，AndroidWorld Forwarder 与 DroidRun Portal 是这一层的两个最佳参照。

### AndroidWorld Accessibility Forwarder：端内树服务范本

Forwarder 位于 `android_world/android_world/google/apps/java/com/google/androidenv/accessibilityforwarder/`，含 `AccessibilityForwarder.kt`（主服务，监听事件并定时发树）、`AccessibilityTreeCreator.kt`（buildForest）、`UniqueIdsGenerator.kt`、`LogFlags.kt`、`FlagsBroadcastReceiver.kt` [3]。其设计要点有三：一是「默认安静、按需开启」，Python 端经 ADB 广播唤醒，适合端侧改为由本地 binder/本地 socket 唤醒；二是把多窗口当 Forest 而非单树；三是节点序列化直接落 Protobuf，字段覆盖动作判定所需全集 [3]。对 Minis Agent 的启示（建议）：在 Kotlin 层做一个 `UiTreeSnapshot`（含 `windows: List<UiWindow>`、`nodes: List<UiNode>`、`treeFingerprint`、`capturedAt`），由前台服务按需采样而非事件洪水式回调——`onAccessibilityEvent` 高频触发时同步遍历整树是 ANR 的经典来源。

### DroidRun Portal：索引化可交互元素 + 自定义 IME

Portal 是装在手机上的普通 App（minSdk 30，Kotlin，无需 root），核心为 `DroidrunAccessibilityService`（实时扫描树、为交互元素分配唯一索引、状态聚合、覆盖层管理）、`DroidrunContentProvider`（`content://com.droidrun.portal/a11y_tree`、`/phone_state`、`/state`、`/ping`，以及 `content://com.droidrun.portal/keyboard/input` 传 base64 文本、`/keyboard/key` 发 keycode）、`OverlayManager`（WindowManager 自绘高亮）、`DroidrunKeyboardIME`（Base64 文本输入、直接按键、Unicode 多语言）[9]。框架侧 `Tools` 类维护全局 `CLICKABLE_ELEMENTS_CACHE`，Agent 用 index 而非坐标调用 `tap(index)`；`input_text` 走自定义键盘广播而非逐字符 keyevent [12]。

这套机制对 Minis Agent 的价值在于两点。其一，**索引即契约**：给模型看的是「编号 + 语义 + 可交互标志」，模型输出 index，执行层再解析回节点并二次校验，天然把「幻觉坐标」变成「可校验的引用」。其二，**IME 是免 root 下唯一稳的文本通道**：`ACTION_SET_TEXT` 在大量 EditText（尤其自定义/安全输入框）上被拒绝或无效，自定义 IME 的 `commitText` 走的是标准 InputConnection，覆盖率显著更高；剪贴板 + `ACTION_PASTE` 是第三档兜底。需注意 Portal 的高亮 Overlay 会触发 `TYPE_WINDOW_STATE_CHANGED` 自反馈，社区实现普遍要用计数抑制或改由 Activity 生命周期驱动，否则会出现「悬浮层自己消失」与树里混入自身节点的问题（反例，见第六章）。

### AutoDroid：功能感知表示与探索式记忆

AutoDroid 在离线阶段探索 UI 关系、合成模拟任务，在线阶段用「memory-augmented LLM」持续取下一步动作；其核心是 functionality-aware UI representation（把树压成对 LLM 友好的文本）与 exploration-based memory injection；论文在 158 个任务的 DroidTask 上动作准确率 90.9%、任务成功率 71.3%，比 GPT-4 基线高 36.4 / 39.7 个百分点 [8]。README 同时坦承「not good at determining task completion」[8]。对端侧 Agent 的启示（建议）：把「当前屏可交互元素摘要 + 应用记忆（页面→可达动作图）」常驻本地存储，模型每次只看增量；完成判定不要交给模型自由发挥，要用第六章的终态校验器。

### Mobile-Agent-v3 / GUI-Owl 与 UI-TARS：模型侧标杆，执行侧参考价值有限

Mobile-Agent-v3（X-PLUG/MobileAgent，arXiv 2508.15144）的多智能体分工为 Planner / Executor / Reflector / Notetaker，并明确用 accessibility tree 提取 bbox 与功能语义来合成 grounding 数据、用「Step-Level Critic（GOOD / NEUTRAL / HARMFUL）+ Trajectory-Level Critic 共识」过滤轨迹 [13]。UI-TARS 输出 Thought + Action（click / long press / drag / type / scroll / launch / finish 等）由外部程序执行，本质仍是坐标+截图闭环 [14]。二者对 Minis Agent 的可迁移部分是**动作语义与反思结构**（把每步标成 GOOD/NEUTRAL/HARMFUL 并落盘），不可迁移的是模型本身（违背端侧/无云约束，除非接本地小模型）。AndroidWorld 榜单显示模型侧 best reported 已达 85.3%（榜单快照，非设备控制层指标），而原论文 M3A 为 30.6% [15]——这说明「设备控制层」不是当前瓶颈，**可靠性工程**才是。

### uiautomator2 / Appium：等待与恢复的成熟范式

uiautomator2 的做法值得原样搬到 Kotlin：全局隐式等待 `d.settings['wait_timeout']`；对 `dump_hierarchy` 这类瞬时失败用 `@retry(tries=3, delay=1, exceptions=(HierarchyEmptyError, RPCError))` 包裹；`Session` 监控目标进程 PID，进程意外退出抛 `SessionBrokenError`；选择器失败时回退 ImageX 模板匹配取中心点再 `d.click(x, y)` [16]。Appium 体系（UiAutomator2 driver）同理依赖 UiAutomation，需 adb/主机，不适合端内，但其「selector 首选、坐标兜底、隐式等待 + 显式等待共存」的分层是行业共识。注意 uiautomator2 的 UiAutomation 通道与 AccessibilityService 通道在**同一个进程内不可同时作为主通道**（UiAutomation 连接会独占部分能力），Minis Agent 应只保留 AccessibilityService 为主、UiAutomator 仅用于测试机上的离线校验。

表2：候选方案对 Minis Agent 约束的符合度（事实判定）

| 项目 | 免 root | 无需主机/云 | 端内 Kotlin 可直接用 | 主要取用部分 |
|---|---|---|---|---|
| AndroidWorld Forwarder | 是 | 是 | 是（本就是 Kotlin） | Forest、稳定 ID、按需采样 |
| DroidRun Portal | 是 | 是（Portal 自带本地 API） | 是（APK 级参照） | 索引缓存、自定义 IME |
| AutoDroid | 是 | 否（需 adb+主机） | 否（思想可移植） | UI 表示、探索记忆 |
| Mobile-Agent-v3 / UI-TARS | 是 | 否（模型在云/主机） | 否 | 动作语义、反思标注 |
| uiautomator2 / Appium | 是 | 否 | 否 | 等待/重试/会话监控 |
| MobileAgentBench | 是 | 否 | 事件监听部分可 | 事件级成功判定 |

## 四、PRoot 约束下的执行权威与通道设计

本章核心论点（推断）：在 Minis Agent 架构里，**AccessibilityService 所在的主进程必须是唯一设备执行权威**，PRoot 内 Ubuntu 只能提交「动作意图」并等待结构化回执；任何让沙箱内进程直接碰 Binder / `input` 命令的设计都会同时破坏免 root、可审计与幂等性。

理由是机制性的。AccessibilityService 的连接句柄（`mConnectionId`）、窗口 id、source node id 都是 Binder 句柄，只在注册该服务的进程内有意义 [1]；PRoot 只是 syscall 层 ptrace 重定向的文件系统/系统调用沙箱，沙箱内进程没有 Android 的 Context、拿不到已注册服务的 `AccessibilityService` 实例，也不应被授予 `INPUT_INJECT` 类权限（那需要签名或 root）。即便退而求其次在 PRoot 里调 `input tap`（需 shell 权限经 adb shell，端侧无 adb 时不可用），得到的也是无回执、无归因的盲注入，与「动作原子性 + 回放」目标直接冲突。

建议的通道形态（四条，按优先级）：

第一，同进程直接调用。`DeviceController` 作为 `AccessibilityService` 的单例门面，PRoot 侧命令经仓库已有的本地桥（本地 Unix socket / Loopback TCP / ContentProvider `call()` 三选一）转成 `ActionRequest(action, targetRef, args, riskClass, idempotencyKey)`，由主进程在绑定线程的 `HandlerThread`/协程里执行并返回 `ActionResult(ok, code, beforeFingerprint, afterFingerprint, elapsedMs, screenshot?)`。DroidRun Portal 用 ContentProvider 做 `content query/insert` 的 RPC 端点已被验证可行 [9]，且 ContentProvider 是系统级跨进程接口、调用方无需任何特权；若 Minis Agent 已有本地 HTTP/WS 层（Portal 生态已有 HTTP 8080 / WS 8081 + Bearer token 的实践），可直接复用。

第二，单一执行队列。所有动作串行进入一个 `Actor`（协程 `Channel(Channel.UNLIMITED)` 或单线程 `HandlerThread`），杜绝并发 `dispatchGesture` 与 `performAction` 交错——并发注入是乱点的高发原因。每个动作带超时（语义动作 2s、手势按 duration + 1s、应用启动 10s）与取消令牌。

第三，结果必须带「前后指纹」。执行前取 `treeFingerprint + topPackage + activity`，执行后等待稳定（见第六章），再取一次；`ok` 不等于 `performAction` 返回 true，而等于「返回值真 且 状态确实变化 或 达到预期终态」。MobileAgentBench 只查终态不够、要叠加 Accessibility 事件正是同一道理 [5]。

第四，PRoot 侧只保留「计划」与「解释」，不保留「执行」。这样沙箱被攻破时最坏情况是提交恶意意图，仍会被第七章的风险闸门拦截。

这条架构判断无法在无真机条件下做端到端压测，只能做 JVM 单测（伪 DeviceController）与模拟器连通性验证，须进例外清单 E1。

## 五、动作原语、幂等与等待重试

本章核心论点：设备控制层的工程质量几乎全部体现在「一个动作怎样才算完成」这件事上；顶尖与业余实现的差距不在能调多少 API，而在状态机、等待策略与幂等键。

### 四级降级原语

建议的动作分派顺序（推断，基于 [1][2][16]）：

1. 语义级：目标节点存在且 `isEnabled`，直接 `performAction(ACTION_CLICK / ACTION_LONG_CLICK / ACTION_SET_TEXT / ACTION_SCROLL_FORWARD / ACTION_EXPAND …)`；文本优先 `ACTION_SET_TEXT`，失败降级「`ACTION_FOCUS` + 自定义 IME `commitText`」，再降级「长按 → `ACTION_PASTE`」。
2. 焦点级：节点不可点但 `isFocusable`，先 `ACTION_FOCUS` 再 `performGlobalAction(GLOBAL_ACTION_KEYCODE? 无此 API)`——正确做法是 `dispatchKeyEvent` 不可由普通 App 直接发，应改用 `ACTION_ACCESSIBILITY_FOCUS` + `GLOBAL_ACTION_*` 或 IME 的 `sendKeyEvent`（KeyEvent.KEYCODE_ENTER / KEYCODE_DPAD_CENTER），不可虚构 API。
3. 手势级：`GestureDescription.Builder` + `StrokeDescription(path, startDelay, duration)`，`dispatchGesture(gesture, GestureResultCallback, Handler)`，监听 `onCompleted` / `onCancelled`；长按用 `willContinue=true` 串联零位移笔划，注意部分 ROM 对纯 `moveTo` 零长度路径判为无效手势，需给 0.5–1px 微位移（社区实机经验，需真机确认）。
4. 坐标级：仅在节点缺失（Canvas / 自绘游戏 / 无 semantics 的 Compose `pointerInput` / Flutter 关闭 semantics）时，用归一化坐标（相对当前 `wm` 尺寸）+ 截图模板匹配兜底，并在执行前做一次「坐标命中节点复核」：取 `boundsInScreen` 包含该点的顶层可交互节点，若与模型意图的语义不符则拒绝或降置信度执行。

`dispatchGesture` 是异步且**可被系统取消**（来电、通知下拉、锁屏都会 cancel），回调必须在唯一执行队列里结算，不能 fire-and-forget [2]。另外 `canPerformGestures="true"` 必须在 `accessibility-service` 元数据里声明，否则调用直接失败 [2]。

### 等待：别用固定 sleep

建议用「事件驱动 + 有界轮询」：动作后先等 `onAccessibilityEvent` 中 `TYPE_WINDOW_CONTENT_CHANGED / TYPE_WINDOW_STATE_CHANGED / TYPE_VIEW_SCROLLED / TYPE_VIEW_TEXT_CHANGED` 之一到达；随后进入稳定窗口——连续 2 帧（间隔 100–150ms）`treeFingerprint` 相同即判稳；总上限按动作类型分级（语义点击 1.5s、页面跳转 5s、冷启动应用 10s），超时不算失败而算 `UNSTABLE`，触发一次重采样再决策。固定 `Thread.sleep(2000)` 在慢机上仍不够、在快机上白等 1.8s，是长任务耗时的主要浪费（推断）。uiautomator2 的隐式等待 + 3 次瞬时错误重试是这一策略的成熟简化版 [16]。

### 幂等与重复提交

每个动作带 `idempotencyKey`（`taskId + stepIndex + actionHash`），执行队列维护最近 N 个 key 的滑动窗口；同一 key 在「结果未结算」期间重复到达直接返回进行中的 `Deferred`，结算后短时间内重放返回缓存结果。对非幂等动作（支付、发送、删除、提交表单）**禁止自动重试**，只能「重新观测 → 判定是否已生效 → 未生效才人工确认后重试」。这是把「重试 3 次」从稳定性特性变成事故源的关键分界（建议）。

### 失败分类必须结构化

建议 `ActionResult.code` 至少含：`OK`、`NODE_STALE`（节点已失效）、`NOT_ACTIONABLE`（无对应 action）、`OCCLUDED`（被更高层窗口遮挡）、`GESTURE_CANCELLED`、`TIMEOUT_UNSTABLE`、`A11Y_DISCONNECTED`、`SECURE_SURFACE`（FLAG_SECURE，树与截图都拿不到）、`DENIED_BY_POLICY`。AndroidReality 把真实失败归为四类：stale-coordinate stuck loop、silent action failure、被干扰内容带偏、干扰消除后目标记忆漂移；其免训练的自省恢复（每步检查这四种信号再定向纠正）在扰动任务上把失败数降 17%、干净任务降 20% [6]。这四类信号应当直接成为 Minis Agent 的失败码与恢复策略表（建议）。

## 六、失败模式与反例清单

本章核心论点：绝大多数「Agent 像人一样操作」的演示失败，不是模型不够聪明，而是撞上了六类系统性边界；每一类都有确定的工程对策，且多数必须在真机上才能验完。

### 无障碍服务掉线、被回收、被关闭

三方实机记录显示：进程被强杀后系统会把已启用的无障碍服务标记为 `Crashed services` 且不再自动重绑，需重启设备或把 `accessibility_enabled` 切 0→1；MIUI / EMUI / ColorOS / OriginOS 会在后台清理无障碍服务，需加白名单与自启动 [17]。另一份端侧 Agent 文档记录 OnePlus 13T / ColorOS 16 上「设置里仍显示已开启、服务实际未连接」的残留 crashed 标记问题，并给出四层防护：主进程内 5s 周期自检 + ContentObserver + `onUnbind/onDestroy` 回调、独立 guard 进程互拉、JobScheduler 周期任务、以及引导用户关闭省电限制 [17]。Android 13 还有前置门槛：侧载（adb install / 直接下载 APK）应用默认被标「受限设置」，无障碍开关点了没反应，需在应用信息页 ⋮ →「允许受限制的设置」手动放开，这是端侧 Agent 开箱失败率最高的单一来源 [7]。

建议（推断）：Minis Agent 应有 `A11yHealthMonitor`，状态机为 `ENABLED / DISCONNECTED / RESTRICTED / UNKNOWN`，`DISCONNECTED` 时冻结执行队列并展示一键跳转设置页；`RESTRICTED` 时给分步图文引导而非异常栈；前台服务常驻通知是免 root 下唯一合法的提权保活手段，不要承诺「永不掉线」，要承诺「掉线可被检测且任务可安全挂起」。另需注意 `onUnbind` 返回值与配置变更重绑定语义，避免把短暂解绑误判为永久掉线。

### ANR 与主线程树遍历

`AccessibilityService` 回调运行在主线程；在 `onAccessibilityEvent` 里同步 BFS 整棵大树（电商首页常数千节点）会直接触发 ANR。Forwarder 用后台线程 + 定时采样而非事件触发全量遍历，正是规避这一点 [3]。建议：事件回调只做「置脏 + 记录事件类型」，采样在 `DefaultDispatcher` 单线程上下文进行，单次遍历设节点上限（如 2,000）与深度上限（如 40），超限返回截断树并标记 `truncated=true`，绝不阻塞主线程。

### 权限弹窗、系统对话框与多窗口/分屏

运行期权限弹窗、USB/投屏确认、无障碍确认框往往是系统进程窗口，不在 active window 里；分屏/自由窗口下 `boundsInScreen` 与「当前应操作窗口」的判定会错。对策（建议）：始终从 Forest 中按「窗口类型 + layer + 是否可交互 + 与上一帧焦点窗口的关系」选目标窗口，出现 `TYPE_WINDOW_STATE_CHANGED` 且包名属于 `com.android.*` / `com.miui.*` / 权限控制器时进入 `DIALOG_INTERRUPT` 状态，先让模型或规则处理弹窗（允许 / 拒绝 / 返回）再恢复原任务；分屏下所有坐标必须带 windowId，禁止全局坐标裸用。Portal 声明支持多窗口 [9]，是这一点的现成参照。

### WebView、Flutter、Compose 无文本控件

WebView：多数情况下 WebContents 会向无障碍树暴露 DOM 语义节点（这是 TalkBack 能读网页的原因），但高安全等级 App（金融类）的 WebView 常禁用调试与部分无障碍桥，树里只剩外层 WebView 容器，此时必须坐标 + 截图兜底 [18]。Flutter：`AccessibilityBridge` 通过 `AccessibilityNodeProvider` 把 SemanticsNode 映射成虚拟 `virtualViewId`，并返回「伪装成 EditText / Button / ImageView」的 `AccessibilityNodeInfo`，`performAction` 会转给 Flutter 侧 SemanticsNode；但 id 是虚拟的、无 `resource-id`，且应用未开启 semantics（如自绘 Canvas 游戏）时整棵树近乎空 [10]。Compose：Material/Foundation 组件自带 semantics，`Modifier.clickable` 有 onClick 语义；但 `Modifier.pointerInput { detectTapGestures }` 与 Canvas **不产生任何语义**，自定义组件不写 `contentDescription` / `role` / `stateDescription` 时节点无文本、无角色，模型只能靠 bounds 猜 [11]。这对 Minis Agent 自身 UI 也是硬要求：设置页、审批弹窗、动作回放列表必须给 Compose 控件补 semantics 与 `customActions`，否则 Agent 连自己的审批界面都点不动（建议）。

### 输入法与安全键盘

第三方安全键盘（银行、支付、部分 IM）常自绘按键、`importantForAccessibility=no` 或只暴露容器，`ACTION_SET_TEXT` 与 IME commitText 都可能无效。三级策略（建议）：`ACTION_SET_TEXT` → 自有 IME `commitText`（Base64 传文本，避免逐字符 keyevent 丢字与中文失败，参照 Portal IME [9]）→ 写入剪贴板后聚焦输入框 `ACTION_PASTE`；三级都失败则判定为 `SECURE_INPUT`，转人工，不猜坐标连点。密码框在树里通常只有空 text 与 `isPassword`，应主动脱敏后再送模型。

### 锁屏、通知栏、息屏与 FLAG_SECURE

锁屏下 `dispatchGesture` 无效但调度链可能仍在跑，会累计一堆「成功」的假动作；`FLAG_SECURE` 窗口（银行、部分支付、DRM）既拿不到截图也常拿不到完整树。建议：执行前查 `KEYGUARD` / `PowerManager.isInteractive` / `DevicePolicyManager` 锁屏状态，非解锁态直接拒绝并挂起；`FLAG_SECURE` 检测走 `window` 标志与「树为空但截图也为空」的双信号，命中即 `SECURE_SURFACE` 终止该任务并告知用户。通知栏下拉用 `GLOBAL_ACTION_EXPAND_NOTIFICATION_SHADE`，返回键/主页/最近任务/锁屏用 `GLOBAL_ACTION_BACK / HOME / RECENTS / LOCK_SCREEN`，这些都是系统全局动作，比坐标稳 [2]。

### 模型层失败：误触、过早结束与过度执行

MobileAgentBench 的核心发现是：AutoDroid 与 CogAgent 有很高的 False Finish Rate（目标未达就停），AppAgent 的 Over Execution Rate 达 0.40（已达成仍继续动作）[5]；AndroidReality 的「目标记忆漂移」同属此类 [6]。对策（建议）：完成判定改为「任务级终止条件 DSL」（如 `expect text contains "已保存"`、`expect package=X && activity=Y`、`expect node(resourceId=...) isChecked`），由设备层判定而非模型自报；每步写入 HARMFUL 检测（是否离开目标包、是否触发支付/发送类节点、是否连续 3 步指纹不变），命中即回滚到最近安全锚点或交人工。

表3：失败模式 → 检测信号 → 对策 → 可否模拟器验证

| 失败模式 | 检测信号 | 首选对策 | 模拟器可验 |
|---|---|---|---|
| 服务掉线/受限设置 | 心跳超时、Settings.Secure 值 | 健康监控+引导页 | 部分 |
| ANR | 采样耗时 > 50ms | 后台采样+节点上限 | 是 |
| 权限弹窗 | 系统包窗口出现 | DIALOG_INTERRUPT | 部分 |
| Compose/Flutter 无语义 | 节点无 text/role | bounds+截图+人工 | 是 |
| WebView 容器化 | 仅 WebView 节点 | 坐标+OCR 兜底 | 否 |
| 安全键盘 | 三级输入均失败 | SECURE_INPUT 转人工 | 否 |
| 锁屏/FLAG_SECURE | 非 interactive、空树空图 | 拒绝执行 | 部分 |
| 过早结束/过度执行 | 终态条件未满足 | 终态 DSL 判定 | 是 |

## 七、安全边界、审批与可观测性

本章核心论点：设备控制能力越强，「谁能批准一次动作」就越是产品的第一性问题；Google Play 政策与近期安全研究都把这条从「最佳实践」抬到了「准入条件」。

政策面是硬约束。Google Play 的 AccessibilityService API 政策明确：出于自动化目的使用该 API 的应用「必须确保代表用户执行的所有操作都具有清楚明了的限定目的」，「严禁以任何方式利用此无障碍功能 API 让应用自主发起、规划和执行操作或决策」；基于规则的确定性自动化（if X then Y）不在禁止之列；`isAccessibilityTool=true` 仅适用于以协助残障人士为主要用途的工具 [19]。Minis Agent 是面向普通用户的通用 Agent，不能靠 `isAccessibilityTool` 绕过；合规路径是：所有动作都可由用户预览、限定在用户当前明确授权的任务内、高风险动作必须人工确认、并提供一键关闭与完整审计日志。这一条直接影响分发方式（侧载 / 自有渠道 vs Play），应提前决策。

攻击面已被实证。2026 年公开研究（"Not an A11y" 一类工作）显示，把未净化的无障碍元数据与截图直接喂给模型会导致目标劫持、上下文漂移与越权动作；恶意 App 可用与背景同色、字号为 0、移出可视区但仍留在无障碍树里的文字注入指令，进而借 ADB 桥在主控 PC 上执行命令；不同框架攻击成功率差异极大（有报告称某框架 0.822、另一框架 0.150），但「可见性不是安全边界」——隐藏节点同样能攻击 [20]。DroidRun、ScreenAgent 等被点名于此类报道 [20]。

建议的防护栈（推断，按实现顺序）：

第一，来源隔离。送模型的节点文本与 contentDescription 包在明确标记的非信任字段里（如 `<ui-observation>` 区块），系统提示与任务目标在另一区块；对零尺寸、同色、`importantForAccessibility` 异常、超出屏幕 bounds 的节点直接丢弃，不进模型上下文。

第二，策略闸门在动作执行前、在模型之外。规则引擎（确定性、不调用 LLM）判定 `riskClass`：`SAFE`（导航、滚动、读状态）、`WRITE`（输入文本、收藏、非敏感设置）、`DANGEROUS`（支付、转账、发送外发消息、删除、安装/卸载、改无障碍或设备管理员设置、拨号）。`DANGEROUS` 一律弹 Minis Agent 自己的审批界面（Compose，带目标应用、节点文本、参数脱敏预览、允许本次/允许本任务/拒绝），审批结果签名后随动作入队，不可由模型自批。商业手机 Agent 普遍在支付、登录保留人工确认，这是行业共识 [20]。

第三，执行通道可独立切断。`DeviceController` 有 `suspend All` 开关，关闭后感知与规划可继续（便于回放与调试）但执行队列拒收——把「能看」与「能动」解耦，是降级到安全模式的最快手段。

第四，可观测与回放。每个动作落一条不可变事件：`seq、taskId、timestamp、beforeFingerprint、targetRef（复合键）、action、args（脱敏）、riskClass、approvalId、result.code、elapsedMs、screenshotHash`；本地环形缓冲 + 可导出 JSONL；回放器按 seq 重放并在每个 beforeFingerprint 处校验，不匹配即停（可复现的 bug 才有得修）。Mobile-Agent-v3 的 Step-Level Critic（GOOD/NEUTRAL/HARMFUL）与轨迹级共识判定可直接作为离线标注器 [13]，MobileAgentBench 的「Accessibility 事件 + 终态视图层级」双信号可直接作为自测判定器 [5]。

第五，隐私最小化。默认只送「可交互节点 + 必要上下文节点」，长列表截断；密码、验证码、卡号（可作 Luhn 校验）在设备端掩码；截图默认压缩后再送（Portal 生态常见做法是 JPEG 降质降分辨率、仅在 `include_vision` 时附带），安全界面永不截图。

## 八、行业顶尖水平对照评分标尺

本章给出 12 个维度、每维 0–10 的可操作评分标准与「顶尖依据」，供 Minis Agent 自评 9.0+ 时逐条打勾。评分标尺本身是建议（推断）；每个维度的「顶尖依据」是可核查事实。综合分建议取加权平均，权重列即优先级。

表4：设备控制能力 12 维评分标尺（满分条件即 10 分）

| 维度 | 权重 | 10 分满分条件 | 顶尖依据 |
|---|---|---|---|
| D1 树覆盖完整性 | 10% | 多窗口 Forest 含 IME/弹窗/分屏 | Forwarder Forest [3]、Portal 多窗口 [9] |
| D2 节点标识稳定性 | 8% | 复合键跨帧命中率可测且 ≥99% | uniqueId + resource-id [3] |
| D3 语义动作占比 | 10% | ≥90% 动作走 performAction | 官方全量动作集 [1] |
| D4 文本输入鲁棒性 | 8% | 三级降级+安全键盘识别 | Portal IME [9] |
| D5 等待与幂等 | 10% | 事件驱动+指纹稳定窗+幂等键 | uiautomator2 重试范式 [16] |
| D6 失败检测与恢复 | 10% | 四类失败信号全覆盖并自恢复 | AndroidReality TTIR [6] |
| D7 终态判定 | 8% | DSL 判定，FFR/OER 可测 | MobileAgentBench [5] |
| D8 服务存活与自愈 | 8% | 掉线 ≤20s 检测、任务挂起不误动 | 四层保活实践 [17] |
| D9 坐标/视觉兜底 | 6% | 命中复核+模板匹配+降置信策略 | ImageX 回退 [16] |
| D10 安全与审批 | 10% | 策略闸门+人工审批+通道可切断 | Play 政策与注入研究 [19][20] |
| D11 可观测与回放 | 6% | 全量事件可导出可重放校验 | Step/Trace Critic [13] |
| D12 兼容覆盖与性能 | 6% | 采样 P99<50ms、RAM<50MB、ROM 矩阵 | 端侧实现实测口径 [17] |

关键基准数据（事实，口径不同不可横比）：

表5：公开基准中的代表成绩

| 基准 / 系统 | 指标 | 数值 | 说明 |
|---|---|---:|---|
| MobileAgentBench | AppAgent 成功率 | 40% | 探索式文档记忆最强 |
| MobileAgentBench | AutoDroid(GPT-3.5) | 27% | 视图层级，胜 GPT-4V |
| MobileAgentBench | MobileAgent(GPT-4V) | 26% | 纯视觉 |
| MobileAgentBench | CogAgent | 8% | 实现简单非模型弱 |
| DroidTask | AutoDroid 动作准确率 | 90.9% | 论文自报 |
| DroidTask | AutoDroid 任务成功率 | 71.3% | 需主机 adb |
| AndroidWorld | M3A（原论文） | 30.6% | 116 任务/20 应用 |
| AndroidWorld | 榜单最佳（快照） | 85.3% | 模型侧，非设备层 |
| AndroidReality | 扰动下成功率降幅 | 13–36pp | 8 个 agent |

数据来源为 MobileAgentBench 论文 [5]、AutoDroid 论文与仓库 [8]、AndroidWorld 官方页与榜单页 [15]、AndroidReality 论文摘要 [6]。读法（推断）：D3、D5、D6、D10 是「设备控制层」能自己拿到 9+ 的四个维度，与模型强弱无关；D1、D2、D8、D12 决定下限，任一为 0 都会让其余维度分数失效（服务一掉线，动作成功率直接归零）。因此自评 9.0+ 的充分条件不是「模型更聪明」，而是 D1/D3/D5/D6/D8/D10 六项均 ≥9 且无单项低于 7。

需要主动对抗的两个「看起来很顶尖」的陷阱：其一，用 AndroidWorld 85.3% 之类的模型榜单分数为设备层背书——那是模型+主机 adb 的成绩，与端侧免 root 通道无关 [15]；其二，用「演示视频里点中了」证明稳定性——演示通常在 Pixel 模拟器、无弹窗、无省电策略下录制，而扰动基准显示真实波动会让成功率掉 13–36 个百分点 [6]。自评材料应改为「100 次重复同任务 + 注入弹窗/延迟/掉帧」的分布数据。

## 九、按优先级排序的落地改动清单

本章把前述结论压成可直接排期的改动项。P0 是不做就无法称为「设备控制」的地基，P1 决定稳定性与安全性上限，P2 决定体验与可维护性，P3 为前沿增强。每项给出 Kotlin / AccessibilityService / Compose 的具体落点。以下全部为建议（推断）。

### P0 地基（建议 2–3 周）

P0-1 建立 `DeviceController` 单一执行权威与串行队列。新增 `device/DeviceController.kt`（单例，`Channel<ActionRequest>` + 单协程消费者），`DeviceAction.kt` 密封接口（Click / LongClick / SetText / Scroll / Swipe / KeyEvent / GlobalAction / Launch / StartActivity / Screenshot / ReadTree），`ActionResult.kt` 含 code 枚举与前后指纹。AccessibilityService 只暴露 `snapshot()`、`perform()`、`dispatchGesture()` 三个内部方法，禁止业务层直接持有 `AccessibilityNodeInfo`（节点不可变且易失效 [1]）。PRoot 桥接层只依赖 `DeviceController` 接口，便于 JVM 单测注入 Fake。

P0-2 把树从「active window」升级为 Forest。`UiTreeSnapshot.kt` + `UiTreeSampler.kt`：后台单线程按 100ms（可配 100–250ms）遍历 `windows`，BFS + 深度/节点上限，字段含 `windowId, windowType, package, className, resourceId, text, contentDesc, bounds, checkable/clickable/enabled/scrollable/focusable/password, actions, childCount, indexInParent`；计算 `treeFingerprint`（对 text 做时钟/数字归一化）[3]。`onAccessibilityEvent` 只置脏。

P0-3 节点复合键 + 索引契约。`NodeRef.kt`（复合键生成与解析）+ `InteractiveIndex.kt`（每帧给可交互节点分配小整数 index，附 `frameId`）；模型侧只看 `frameId + index + 语义 + bounds`，输出 index，执行前用复合键复核「同一节点是否仍在」，失配返回 `NODE_STALE` 重取树，绝不按旧 bounds 硬点。参照 DroidRun 的 index 缓存与 Forwarder 的 uniqueId [9][3]。

P0-4 四级动作降级与真实回执。`ActionExecutor.kt` 实现第二/五章的降级链；`performAction` 返回值只作前提，成功判定一律看 after-fingerprint / 事件 / 终态；`dispatchGesture` 必须挂 `GestureResultCallback` 并在队列内结算 `onCancelled` [2]。`accessibility-service.xml` 补 `canPerformGestures="true"`、`canRetrieveWindowContent="true"`、`flagReportViewIds`、`flagRetrieveInteractiveWindows`（按需要）、`notificationTimeout` 合理值。

P0-5 Android 13 受限设置与健康监控。`A11yHealthMonitor.kt`：前台服务常驻通知 + 5s 心跳 + `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` ContentObserver + `onUnbind/onDestroy` 回调 + `JobScheduler` 兜底；状态机 `ENABLED/DISCONNECTED/RESTRICTED/UNKNOWN`，`DISCONNECTED` 冻结队列。Compose 增加 `SetupGuardScreen`：检测受限设置后给出「应用信息 → ⋮ → 允许受限制的设置 → 无障碍开启 → 关闭电池优化/自启动白名单」的分步引导与一键跳转 [7][17]。

### P1 稳定性与安全（建议 3–4 周）

P1-1 等待策略与失败码。`WaitStrategy.kt`：事件驱动 + 连续 2 帧指纹一致 + 分级超时；失败码按表3 落地；实现 AndroidReality 四类自省（stuck loop / silent failure / interference / goal drift）与定向恢复（回退最近安全锚点、关闭干扰窗、重取树、重新确认目标）[6]。

P1-2 终态判定 DSL 替代模型自报。`GoalVerifier.kt`：支持 `expectText`、`expectNode(ref, predicate)`、`expectPackageActivity`、`expectChecked`、`expectAbsent`、`maxSteps`；每步由设备层判定 `DONE / CONTINUE / FAILED`，从根上压 FFR 与 OER [5]。

P1-3 文本输入三级链与自有 IME。`TextInputStrategy.kt`：`ACTION_SET_TEXT` → 仓库内置 `MinisKeyboardIME`（`commitText(Base64.decode(...))`，支持 `clear`、`keyCode`，参照 Portal IME [9]）→ 剪贴板 `ACTION_PASTE`；检测 `isPassword` 与安全键盘特征后标 `SECURE_INPUT` 转人工，不猜坐标。

P1-4 风险闸门与审批 UI（Compose）。`RiskPolicy.kt` 纯规则、不调 LLM，输出 `SAFE/WRITE/DANGEROUS`；DANGEROUS 走 `ApprovalScreen`（Compose，控件补 `Modifier.clickable(role=Role.Button, onClickLabel=...)`、`semantics { paneTitle }`、`customActions`，保证 Agent 自身也能无障碍操作 [11]），审批令牌签名入队、单次/单任务有效期；`DeviceController.setExecutionEnabled(false)` 可独立切断执行 [19]。

P1-5 观测与回放。`ActionJournal.kt` 写 JSONL（脱敏），`ReplayPlayer.kt` 按 seq 校验 beforeFingerprint 后重放；Compose 增加「动作时间线」页展示每步 GOOD/NEUTRAL/HARMFUL 标注与截图缩略图 [13]。

P1-6 注入防护。`ObservationSanitizer.kt`：丢弃零尺寸/不可见/越界节点，UI 观察包在独立非信任字段，卡号 Luhn 掩码、验证码与密码端侧遮蔽，FLAG_SECURE 与锁屏态拒执 [20]。

### P2 体验与兼容（建议 2–3 周）

P2-1 应用生命周期与跨应用跳转。`AppLifecycle.kt`：`packageManager` + `UsageStatsManager`（需用户授权「使用情况访问」）或 `ActivityLifecycle` 回调 + `AccessibilityEvent` 的 `packageName/className` 跟踪前台应用；启动用 `launchIntentForPackage`，冷启动等待窗口出现而非 sleep；目标进程崩溃检测（参照 uiautomator2 Session 的 PID 监控 [16]），崩溃后回最近安全锚点。

P2-2 权限弹窗与通知栏处理规则集。`DialogInterpreter.kt`：系统包白名单 + 按钮文本规则（允许/仅本次/拒绝/返回）+ 对未知弹窗一律暂停交人工；下拉通知栏/快捷设置走 `GLOBAL_ACTION_EXPAND_NOTIFICATION_SHADE / EXPAND_QUICK_SETTINGS`，锁屏 `GLOBAL_ACTION_LOCK_SCREEN` [2]。

P2-3 坐标与像素兜底升级。归一化坐标 + 命中节点复核；模板匹配（可先用 OpenCV Kotlin/Android 或轻量 Native 库，注意 PRoot 内不要重复造轮子，放宿主层）；OCR 仅在无语义屏启用；截图默认降质降分辨率、按需开启。

P2-4 ROM 适配层。`RomProfile`（按 `Build.MANUFACTURER` / ROM 特征字串）只调标准 API，不引私有 SDK；差异集中在「保活引导文案、手势时长、树刷新周期、权弹窗包名」四个参数上，避免散落 if-else。

P2-5 本地桥接口稳定化。给 PRoot 侧定义版本化 schema（`ActionRequest.v1` / `ActionResult.v1`），带 schema 协商与向后兼容，避免沙箱内脚本与主进程升级脱节。

### P3 前沿增强（评估后再排）

P3-1 屏幕图与确定性路由：把「页面指纹→动作→下一页」存成持久图，命中已知边时不调模型、直接执行，失败边用连续失败计数衰减（DroidPath 一类思路，社区项目未经独立验证）。P3-2 端侧小模型做 grounding：仅在本机 NPU 可用时启用，模型只输出 index，执行仍走同一闸门。P3-3 `ACTION_SCROLL_IN_DIRECTION`（API 34+）与 layout-based action 校验（API 37+）的能力探测分支 [1]。P3-4 把 AutoDroid 式「应用页面→可达动作」记忆落本地 SQLite，跨会话复用 [8]。

### 不建议做（反面清单）

不建议在 PRoot 内跑 `input tap` / `uiautomator dump` 作为主通道（无回执、需 shell、不可审计）；不建议用 `adb` 作为运行时依赖（违背免主机约束，AutoDroid 的这一限制是其官方自述短板 [8]）；不建议在 `onAccessibilityEvent` 里同步遍历整树；不建议对非幂等动作自动重试；不建议靠 `isAccessibilityTool=true` 规避 Play 政策 [19]；不建议把 UI 树原文不加隔离地拼进模型提示 [20]。

## 十、真机例外清单与验证条件

本章列出无真机条件下无法 100% 验证的项。判定原则：凡涉及系统策略、厂商 ROM、输入法、安全芯片、多显示与物理输入路径的，模拟器只能证明「API 调用不崩」，不能证明「行为正确」。每项给出所需设备/条件与通过标准。

表6：真机例外清单（E 项须在真机矩阵上关闭）

| 编号 | 待验项 | 必需条件 | 通过标准 |
|---|---|---|---|
| E1 | PRoot↔主进程桥端到端时延与背压 | Android 13 真机 + PRoot 镜像 | P99 往返 <150ms，无丢序 |
| E2 | 无障碍服务被省电策略清理后自愈 | 小米/OPPO/vivo/华为各 1 台 | ≤20s 检出并挂起任务 |
| E3 | Android 13 受限设置引导有效性 | 侧载安装的非 Play 版本 | 引导后开关可开且不掉 |
| E4 | dispatchGesture 长按/拖拽/零位移 | 至少 3 个 ROM + 不同刷新率 | 取消率与误触率有分布数据 |
| E5 | 分屏/自由窗口/折叠屏坐标 | 分屏 + 大屏或折叠机 | windowId 绑定无越界点击 |
| E6 | 锁屏、来电、通知下拉打断 | 真机 + 可拨测 SIM | 全部 cancel 被结算、无假成功 |
| E7 | 第三方安全键盘与密码框 | 银行/支付类 App 真机 | 三级失败后转人工不误触 |
| E8 | 金融 App WebView 与 FLAG_SECURE | 支付宝/银行类 App | 正确识别并终止，不截图 |
| E9 | Flutter/Compose 无语义控件兜底 | 含 Flutter 与纯 Compose App | 坐标+视觉兜底命中率可测 |
| E10 | 权限弹窗包名覆盖 | Android 13/14/15 各 1 台 | 未知弹窗一律暂停不误点 |
| E11 | 长任务 ANR 与内存 | 低端机（≤4GB RAM）跑 200 步 | 无 ANR，采样 P99<50ms |
| E12 | 多用户/工作资料/设备管理员 | 有工作资料的设备 | 拒绝越界操作并审计 |
| E13 | 无障碍自触发循环（Overlay/自身 UI） | 真机开高亮覆盖层 | 自身窗口被过滤，无抖动 |
| E14 | 审批 UI 自身可被无障碍操作 | TalkBack 开启真机 | 审批按钮可 TalkBack 激活 |

验证方法建议（推断）：用 AndroidWorld 的任务集做功能正确性基线（116 任务/20 应用，reward 取自系统状态，可复现）[15]；用 MobileAgentBench 的双信号判定做「终态 + 事件」自测，集成成本官方称 <10 行 [5]；用 AndroidReality 式扰动层（主题/字号/横竖屏/密度、弹窗与通知、延迟与丢触摸）做鲁棒性分数，报告应给「干净分 / 扰动分 / 差值」三元组而非单一成功率 [6]。真机矩阵最低配置建议：Pixel（Android 13 或 14，参考机）+ 小米（MIUI/HyperOS）+ OPPO 或一加（ColorOS）+ vivo（OriginOS）+ 华为（HarmonyOS 的 Android 兼容模式，若不可得则明确标注为未覆盖）+ 一台 ≤4GB RAM 低端机；每机型跑同一 50 任务集 ×3 遍。

无真机阶段可完成且应完成的验证：`DeviceController` 与采样器的 JVM 单测（Fake AccessibilityService）、复合键与指纹归一化的属性测试、风险策略表的真值表测试、回放器的确定性测试、Compose 审批页的 `semantics` 断言与 Espresso AccessibilityChecks、以及模拟器上的 API 冒烟（确认不崩、不 ANR）。这些能把 E 项收敛到「只看行为正确性」，显著降低真机阶段成本。

## 十一、综合判断与路线图建议

本章给出整体判断：Minis Agent 在「端侧、免 root、无云、PRoot 内执行」这条约束带上，具备做出设备控制层 9.0+ 的全部必要条件，且比主流开源方案更接近产品形态——因为主流方案的端侧部分（Portal、Forwarder）恰恰是**为主机服务的传感器**，而 Minis Agent 需要的是**自带决策与闸门的完整执行栈**。

第一，技术路线没有分歧：无障碍树为主、坐标与截图为辅，这是 MobileAgentBench 的实测结论（视图层级 GPT-3.5 胜纯视觉 GPT-4V）与 AutoDroid 90.9% 动作准确率共同支撑的 [5][8]；分歧只在「树怎么取、动作怎么结算、失败怎么恢复」，而这三点的答案已经在上述开源实现里被写清楚 [3][9]。Minis Agent 不需要重新发明，需要的是把它做成端内闭环。

第二，真正的差异化不在成功率数字，而在三件主流项目普遍缺的东西：动作级幂等与审计回放、模型之外的确定性风险闸门、以及服务掉线时的「安全挂起」而非「继续盲点」。这三点同时满足 Play 政策对「限定目的、不自主发起决策」的要求 [19]，也是面对注入攻击时唯一在语言通道之外生效的防线 [20]。

第三，排期上建议 P0（4 项）先合入并配 JVM 单测与模拟器冒烟，再以「50 任务 ×3 遍」的模拟器自测集建立回归基线；P1 与真机矩阵并行推进，E2/E3/E7/E8 四项未关闭前不应对外宣称「全设备可用」；P3 在有了真实失败分布数据后再决定是否值得做，避免过早优化屏幕图与端侧模型。

第四，需要明确对外表述的边界：无障碍服务可读取屏幕几乎所有内容且是Android最敏感权限之一，任何分发都应默认最小采集、可一键关闭、审批不可被模型绕过；对 FLAG_SECURE、安全键盘、部分 WebView 与自绘游戏，诚实的做法是「识别并交还用户」，而不是用坐标乱点碰运气。这一取舍会让某些演示不如纯视觉方案「炫」，但正是 9.0+ 与 7.0 的分水岭。

## 引用来源

[1] https://developer.android.com/reference/android/view/accessibility/AccessibilityNodeInfo.AccessibilityAction
> ACTION_SET_TEXT Added in API level 21 ... Action that sets the text of the node. Performing the action without argument, using null or empty CharSequence will clear the text.

[2] https://developer.android.com/develop/ui/views/a11y/accessibility-services
> 您的服务可以向屏幕调度自定义手势...请在配置中声明 android:canPerformGestures="true",以便您可以使用该 dispatchGesture() API

[3] https://cloud.tsinghua.edu.cn/d/48ff830c185742b38c52?mode=grid&p=%2Fcode%2Fandroid_world%2Fandroid_world%2Fgoogle%2Fapps%2Fjava%2Fcom%2Fgoogle%2Fandroidenv%2Faccessibilityforwarder
> AccessibilityForwarder.kt AccessibilityTreeCreator.kt ... FlagsBroadcastReceiver.kt LogFlags.kt ParentChildNodePair.kt UniqueIdsGenerator.kt

[4] https://zread.ai/droidrun/droidrun/tools/docs/concepts/pyproject.toml
> 此应用程序提供无障碍服务,用于公开 UI 无障碍树,使 Agent 能够查看并与 UI 元素进行交互。

[5] https://arxiv.org/pdf/2406.08184v1
> finding the correct view to respond to a clicking event is called a hit test, and it's only accurate if performed by the Android UI system.

[6] https://pith.science/paper/4BBFRPON
> all eight tested agents lose 13 to 36 percentage points in overall success rate, with state-level visual changes causing the most uniform damage.

[7] https://cuihairu.github.io/wingman/zh/guides/android-restricted-settings.html
> Android 13(API 33)起,侧载安装...的 App 默认被系统标记为「受限设置」——其受管控的敏感权限与服务(无障碍服务是其中之一)会被静默屏蔽

[8] https://github.com/MobileLLM/AutoDroid
> It requires connecting to a host machine via adb, instead of a standalone on-device solution.

[9] https://github.com/droidrun/droidrun-portal
> adb shell content query --uri content://com.droidrun.portal/a11y_tree ... Minimum Android API level: 30 (Android 11.0) ... Supports multi-window environments

[10] https://api.flutter.dev/javadoc/io/flutter/view/AccessibilityBridge.html
> Flutter does not have an Android View hierarchy, therefore the given view ID is a virtualViewId that refers to a SemanticsNode within a Flutter app.

[11] https://developer.android.com/develop/ui/compose/accessibility
> 对于无法映射到标准点按的复杂互动,请使用 customActions。

[12] https://deepwiki.com/rejigtian/droidrun-gui/4-android-device-control
> The system uses a global cache CLICKABLE_ELEMENTS_CACHE to store UI elements with assigned indices, enabling agents to interact with elements by referencing their index numbers

[13] https://arxiv.org/pdf/2508.15144?trk=article-ssr-frontend-pulse_little-text-block
> producing an analysis, summary, and categorical annotation (GOOD, NEUTRAL, HARMFUL) for each step.

[14] https://hotrepo.ai/zh/bytedance/UI-TARS
> 先输出一段 Thought 推理当前界面状态,再给出 Action(单击、双击、右键、拖拽、输入、滚动、长按、打开应用、返回桌面等),由外部程序执行

[15] https://google-research.github.io/android_world/
> We present AndroidWorld, a fully functional Android environment that provides reward signals for 116 programmatic tasks across 20 real-world Android apps.

[16] https://deepwiki.com/openatx/uiautomator2/10.2-common-automation-patterns
> @retry(tries=3, delay=1, exceptions=(HierarchyEmptyError, RPCError)) def robust_get_hierarchy(d): return d.dump_hierarchy()

[17] https://cuihairu.github.io/wingman/zh/guides/android-restricted-settings.html
> 部分定制 ROM(MIUI / EMUI / ColorOS / OriginOS)会在后台清理无障碍服务,建议在系统设置里给本应用加白名单、允许自启动。

[18] https://wenku.csdn.net/doc/2pjqcqj8ykfi
> AccessibilityNodeInfo 仅能获取到最外层 WebView 容器节点,而无法穿透渲染引擎获取其内部 HTML 元素

[19] https://support.google.com/googleplay/android-developer/answer/9848633
> 严禁以任何方式利用此无障碍功能 API 让应用自主发起、规划和执行操作或决策。

[20] https://www.dreamjtech.com/31900/
> 恶意應用程式將指令文字隱藏(字型顏色與背景相同、字體大小設為零或移出可視區但仍保留在 Accessibility 樹),代理會誤將這些隱藏文字視為可執行指令
