---
name: cn-skill-hub
description: 中文技能总库：把需求拆解、方案质询、实现与测试、排障评审、研究写作、工程基建、协作交接七类工作流合并到一个入口。用户提到写规格、拆工单、TDD、代码评审、诊断 bug、复盘、调研、写文档、搭工程规范、交接会话、做原型、教学、生成向导时使用；不确定该用哪个流程时也先用它。
---

# 中文技能总库

这是本仓库全部工作流的统一入口。原先分散的四十个英文技能已归并为七类，中文说明在这里，英文原文收在 `references/<技能名>/SKILL.md`，需要逐条细节时再查阅。

## 使用总则

1. 先判断用户要的是**产出物**（规格、工单、代码、报告、文档、向导）还是**判断**（方案是否站得住、哪里有问题）。产出物走对应流程，判断走质询流程。
2. 一次只推进一个可验证的小步：先定输入与验收，再动手，最后留下可交接的记录。
3. 需要仓库上下文时先读 `AGENTS.md`、`CLAUDE.md`、`GLOSSARY.md` 与 issue tracker 配置，不要凭空假设项目约定。
4. 不确定该走哪条流程，用下面的快速路由表；仍不确定就按“质询 → 规格 → 工单 → 实现 → 评审”这条默认链路。

## 快速路由表

| 用户这样说 | 走这条流程 |
| --- | --- |
| “帮我把这个需求写成规格” | `to-spec` |
| “拆成能开工的工单” | `to-tickets` |
| “这个方案靠谱吗 / 帮我挑毛病” | `grilling`（需要留文档用 `grill-with-docs`） |
| “先做个小样看看” | `prototype` |
| “按规格实现 / 开工” | `implement` 或 `implement-spec` |
| “先写测试再改” | `tdd` |
| “这个 bug 查不出来 / 越来越慢” | `diagnosing-bugs` |
| “评审这段改动 / 看这个 PR” | `code-review` |
| “写 PR 描述” | `pr` |
| “处理一堆 issue 和外部 PR” | `triage` |
| “复盘这次会话” | `retro` |
| “调研这个主题” | `research` |
| “帮我把文章写出来” | `writing-fragments` → `writing-shape` → `writing-beats` |
| “给 agent 写文档 / 写技能” | `writing-for-agents` |
| “教我这件事” | `teach` |
| “配仓库规范 / 加提交钩子” | `setup-matt-pocock-skills`、`setup-pre-commit` |
| “约束模块边界” | `setup-ts-deep-modules`、`codebase-design` |
| “防止误操作 git” | `git-guardrails-claude-code` |
| “会话交接给下一个 agent” | `handoff` 或 `claude-handoff` |
| “这条消息我没听懂” | `wait-what` |
| “整块大工程，一个会话装不下” | `wayfinder` |

## 一、需求与规划

- **to-spec**：不追问，直接把已经聊过的内容综合成规格并发布到项目跟踪器。适合“聊得差不多了，落成文档”。
- **to-tickets**：把计划或规格切成能独立交付的曳光弹工单，每张写明阻塞边；本地一个文件一张，接真实跟踪器时用原生阻塞关系。
- **wayfinder**：工作量超过单个 agent 会话时，先把决策铺成一张地图工单，逐条解决到路径清晰再开工。
- **loop-me**：围绕想建的工作流反复质询，逼出规格细节。
- **software-factory**：设计“软件工厂”的共享语言——它跑哪些任务、接哪些服务。
- **to-questionnaire**：把你自己答不了的决策做成问卷，交给能拍板的人填。
- **ask-matt**：拿不准用哪个技能时，先让它做路由判断。

## 二、设计方案与质询

- **grilling / grill-me / grill-with-docs**：连续追问把方案压到实处。要顺手留下 ADR 和术语表就用 `grill-with-docs`。质询要具体到边界条件、失败路径、验收标准，不要停在“你觉得呢”。
- **wait-what**：上一段没让人听懂时，停下来重讲，换比喻、换粒度，不复述原话。
- **prototype**：做一次性原型回答设计问题，验证完就丢，别把原型当产品代码。

## 三、实现与测试

- **implement**、**implement-spec**：按规格或工单落代码。开工前确认验收条件与影响面，过程中小步提交。
- **tdd**：红—绿—重构。先写能复现问题的失败测试，再让实现变绿；测试放 `tests.md` 约定的位置。
- **codebase-design**：深模块词汇——接口对外、实现藏在子目录、在接缝处可替换、可测试、对 agent 可读。
- **improve-codebase-architecture**：扫描代码库找可深化点，产出可视化 HTML 报告，再逐条质询后动手。
- **migrate-to-shoehorn**：把测试里的 `as` 断言迁到 shoehorn 的构造器写法。

## 四、排障、评审与复盘

- **diagnosing-bugs**：诊断循环——稳定复现、二分定位、最小化、验证假设、补回归测试。禁止“猜一个改一个”。
- **code-review**：从固定基点（commit/branch/tag/merge-base）起双轴评审：**规范**（是否符合本仓库既有约定）与**规格**（是否实现原始 issue 的要求）。两路并行、并排汇报。
- **pr**：写清楚动机、改了什么、怎么验证、有什么风险。
- **triage**：把 issue 与外部 PR 走分诊状态机：归类、复核、必要时质询、产出 agent 可执行的简报。
- **retro**：复盘这次会话——哪些判断错了、哪些步骤白跑、下次怎么省。

## 五、研究、写作与教学

- **research**：对高可信一手资料做调研，结论写成仓库里的 Markdown，标明来源与不确定处。
- **writing-fragments**：先采矿，攒原始碎片，不做结构。
- **writing-shape**：把碎片按段落顺序成形，一段一个意思。
- **writing-beats**：把材料编成有节拍的推进，术语先落地再用。
- **writing-for-agents**：写给 agent 读的文档（技能、AGENTS.md、CLAUDE.md）：触发条件、步骤、边界要明确。
- **teach**：在工作区内教学，先摸底再讲，配可运行的小练习。

## 六、工程基建

- **setup-matt-pocock-skills**：一次性配置仓库：issue tracker、分诊标签、领域文档目录。
- **setup-pre-commit**：Husky + lint-staged + 类型检查 + 测试的提交钩子。
- **setup-ts-deep-modules**：用 dependency-cruiser 约束每个包只能从入口文件被引用。
- **git-guardrails-claude-code**：用钩子拦截 `push`、`reset --hard`、`clean -f` 这类破坏性命令。
- **scaffold-exercises**：生成练习目录（章节、题目、答案、讲解），保证能过 lint。

## 七、协作与交接

- **handoff**：把当前会话压成一页交接文档：目标、已完成、未完成、关键路径、下一步。
- **claude-handoff**：把工作直接交给一个后台新 agent，立刻继续跑。
- **chief-of-staff**：把活派给新子代理，并把这次的经验记进带日期的 wiki，下次接着用。
- **domain-modeling**：维护领域模型——术语表 `GLOSSARY.md` 与 ADR。
- **wizard**：生成交互式 bash 向导，带人完成只有本人能做的步骤（配密钥、点后台、跑一次性迁移）。

## 常用组合

1. **从想法到可交付**：`grilling` → `to-spec` → `to-tickets` → `implement` → `code-review` → `handoff`。
2. **修疑难 bug**：`diagnosing-bugs` → `tdd`（补回归测试）→ `retro`。
3. **大改造**：`wayfinder` → `improve-codebase-architecture` → `implement-spec` → `code-review`。
4. **写一篇东西**：`writing-fragments` → `writing-shape` → `writing-beats`。
5. **跨会话接力**：`handoff` 或 `chief-of-staff`，交接文档必须包含可复现的命令与文件路径。
6. **新仓库上手**：`setup-matt-pocock-skills` → `setup-pre-commit` → `domain-modeling`。

## 原文索引

`references/` 下按技能名保留了英文原文与配套文件（脚本、模板、格式说明）。中文步骤与原文冲突时，以本文件的流程为准；需要具体模板或脚本时读原文。
