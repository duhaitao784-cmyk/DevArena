# AI 项目评审员

拿到[项目评分](project-scoring.md)后，先看最值得保留的实践，再决定下一步练什么。假设自习室的自动验收全部通过，之后批准了一次变更，为新版本重新关联了用例。评审时应当**保留现有用例关联，重新验收并核对新版本的结果**。再次关联用例无法代替复测。

评审员 `project-reviewer` 可以解释进展、指出优先处理的事项，并说明如何验证结果。成绩始终使用规则引擎的计算结果。评语依赖汇总证据，无法据此判断沟通技巧、审批理由、代码内部实现或故障根因。

有来信的自习室项目可以做一次[返工前后评审练习](delivery-review.md)。即使两次平台验收均通过，评审也能根据王经理的真实试订，从提示复现失败转为建议补回归测试。

有明确返工项时，点「开始回归练习」即可打开[项目错题本](regression-practice.md)。生成评审只保存推荐题目与当时的状态。确认复测后才执行检查，过程无需模型。后续评审会根据最近的专项结果调整练习与追问。

## 在浏览器里体验

用 `demo,mysql` 启动后端，打开[工作台](../dev-arena-web/README.md#第一次启动)。在自习室项目完成一轮访谈并提取一条有原文出处的需求。进入「项目复盘 → AI 评审」，点「发起评审 → 生成本地评审」。每次确认只针对本次评审，成功后会自动保存一份报告。

同一条需求在三个阶段有不同的练习目标。下表来自一个没有变更申请、还没开始验收的项目。

| 评审时的记录 | 分数区间 | 优先练习 | 练习后核对 |
|---|---|---|---|
| 一轮问答分析完毕，有 1 条待审核草稿 | 5.88 至 100 | 审核需求草稿 | 对照原话确认条件和例外，记录审核决定 |
| 已确认需求并保留原文出处，用例尚未关联 | 29.41 至 100 | 核对当前版本的用例关联 | 在需求覆盖中核对关联的用例和需求版本 |
| 当前版本已经关联用例，尚未执行验收 | 29.41 至 100 | 建立验收基线 | 执行正常验收，核对逐项回执和清理结果 |

![第二次评审建议先核对当前版本的用例关联，再建立验收基线](images/project-feedback-v1.1.11.png)

后两次分数区间相同。关联用例后，系统能判断下一步该执行哪些验证，仍需通过验收才能得到相应分值。可以从[评审历史](project-reports.md#在工作台回查报告)打开任意一次报告，核对当时的建议。

首次练习可始终使用本地评审。需要模型撰写评语时，先按下文启用 DeepSeek 或 OpenAI，再选「真实模型」并确认。页面会说明发给模型的信息和费用风险。仅打开评审页不会提交请求生成评语。

## 从已有项目开始

使用 JDK 21 重新构建后端，启用 `mysql` 重启。[Flyway 自动升级数据库](database.md)。可以从[项目清单](projects.md)取得编号，已归档的项目也可以评审。如果项目刚刚[调整预约上限](booking-window-changes.md)，请按新规则验收后再评估实现情况。

以项目 `42` 为例，在 IDEA 的 HTTP 客户端执行下面的请求。即使当前已启用 DeepSeek，空对象也只在本地生成建议。

```http
POST http://127.0.0.1:8080/api/v1/projects/42/review/feedback
Content-Type: application/json

{}
```

仅接受一个 JSON 对象，可留空或只提供 `mode` 字段。评审依据始终由后端从路径指定的项目读取，不能提交自定义成绩、提示词、工具、模型地址或项目编号。请求不接受查询参数。

成功生成时会自动保存一份[评审报告](project-reports.md)。HTTP 200 响应体保持原有结构。`X-Report-Id` 是报告编号，`Location` 是可直接 GET 的报告路径。跳过时这两个响应头都不会出现。用[评审对比](project-report-comparison.md)查看两次评审的分值和依据变化。两份评语措辞不同不会影响分数或进步判定。

| 请求体 | 行为 | 模型调用 |
| --- | --- | --- |
| `{}` 或 `{"mode":"DEMO"}` | 使用内置规则和中文模板，输出可复现的建议 | 0 次 |
| `{"mode":"LIVE"}` | 使用当前启用的 DeepSeek 或 OpenAI，基于同一组事实撰写评语 | 可评审时 1 次，可能计费 |

### 在 IDEA 体验本地练习

用 `demo,mysql` 启动后端，按顺序运行 [project-feedback.http](../dev-arena-server/project-feedback.http)。全程无需启动学员应用或配置模型密钥。**第 5 步是联合采访**，如果用真实模型运行，采访和需求提取可能收费，回答也可能与演示结果不同。

| 请求 | 应观察到的现象 |
| --- | --- |
| 1 至 4 | 评审员已注册，工具列表为空。新建的空项目会跳过评审 |
| 5 至 7 | 采访产生一条草稿。第一条建议是审核草稿，`assessment` 与单独查询的评分一致 |
| 8、9 | 通过执行编号核对零模型调用，再沿建议的 `source` 找到该项目的草稿 |
| 10、11 | 确认需求后，评审员提示核对当前版本的用例关联 |
| 12 至 14 | 关联两个预约日期边界用例后，下一步转为建立验收基线。关联完成仍需实际验收 |
| 15 | 按操作筛选执行记录。正常运行一次有四条记录，包含最早跳过的那次 |

### 用 DeepSeek 评审一次

1. 保持 MySQL 运行。在 IDEA 切换到已有的 `deepseek,mysql` 配置并重启后端。已配置 `DEEPSEEK_API_KEY` 时无需再填密钥。也可以使用已配置的 `openai,mysql`。
2. 打开 [project-feedback-live.http](../dev-arena-server/project-feedback-live.http)。它沿用本地练习创建的 `fbProject`，也可以把 `@projectId` 的值改成实际项目编号。先执行第 1 步查看当前成绩和待核对项。
3. **第 2 步会请求真实模型。** 检查 `status=GENERATED`、`mode=LIVE`、`provider=deepseek` 以及响应头 `X-Execution-Id`。第 3 步核对本次实际调用次数、耗时和 Token。未上报用量时统计为 `null`。第 4 步按相同编号 GET 已保存的评语，重复查看不调用模型。
4. 只想回查评分、评语或执行记录时使用 GET。重复提交评审会重新计算，真实模式可能再次计费。请求超时后先查报告列表和执行记录，再决定是否重试。

`DEVARENA_EVALUATION_ALLOW_LIVE` 控制[固定用例评测](evaluations.md)能否连接真实模型。项目评审以当前模型配置和本次显式的 `LIVE` 请求为准，无需开启该开关。平台目前供单用户本地练习，请保持仅监听本机。

## 如何阅读评语

`status` 表示此次评审是否生成，`assessment.status` 表示当前证据能否给出正式成绩。即使仍有草稿、未验证的需求或未做的演练，`PARTIAL` 项目也可以得到下一步建议。

| 字段 | 含义 |
| --- | --- |
| `agentId`、`mode`、`provider` | 角色、请求模式和实际来源。跳过评审时 `provider=null` |
| `assessment` | 本次评审使用的完整评分，含规则版本、分数或区间、七项指标、验证摘要和 `findings` |
| `summary` | 概括进展和当前重点。跳过时说明原因 |
| `delivery` | 生成成功且有来信时提供。`performance` 保留当时的交付表现。`evidence`、`goal`、`action`、`verify` 和 `question` 分别说明证据、目标、练习、验证和复盘问题。有错题时，`practice` 定位单题，`regression` 保存[清单统计和建议](regression-batches.md)。交付练习单独展示，不占计分建议的名额 |
| `strengths[]` | 最多两项，来自不同维度且已有完整达标依据。`comment` 说明这项实践的价值，缺乏正面依据时可以为空 |
| `nextSteps[]` | 按 `priority` 从 1 开始排序，最多三项。`goal` 为目标，`action` 为具体做法，`verify` 为验证方法 |
| 两类条目的 `metric`、`evidence`、`source` | 指标、已记录的事实和项目内查询路径。把 `source` 接在后端地址后即可查看原始依据 |

以下是确认需求但尚未关联用例时，本地返回的第一条建议摘录。

```json
{
  "priority": 1,
  "metric": "REQUIREMENT_VERIFICATION",
  "evidence": "通过 0 条，失败 0 条，阻塞 0 条，未验证 0 条，未关联 1 条。",
  "source": "/api/v1/projects/42/acceptance/coverage",
  "goal": "核对当前版本的用例关联",
  "action": "为可自动验证的需求选择真正匹配的边界用例。无法自动验证的部分保留待评。",
  "verify": "可验证项已关联到当前版本，重新验收后能够回查对应结果。"
}
```

### 如何挑选练习重点

- 优先考虑已经证实的业务失败，再看需求出处、待分析问答、审核、变更和验证条件。同一指标只选一个当前动作。没有变更申请时，不会为了增加适用分而建议编造申请。
- 分开处理未关联、已关联但未验证、受阻和明确失败。所有适用指标都达标时，建议保留验收和演练编号，方便下次核对退化。
- `NO_EVIDENCE`、`UNSUPPORTED` 和 `REVIEW_REQUIRED` 均返回 HTTP 200、`status=SKIPPED`、空的优点及建议列表。此时无论请求哪种模式都不调用模型，请查看 `summary` 和 `assessment.findings`。
- 评语对应发起请求时读取的那份证据。若生成过程中项目已发生变化，请以本次 `assessment` 理解评语，另查当前评分。动态列表可能包含后续操作，验收和演练编号可用于回查当时的报告。

## 后端调用流程

1. [评审接口](../dev-arena-server/src/main/java/com/devarena/review/ProjectFeedbackController.java)校验参数，调用[复盘服务](../dev-arena-server/src/main/java/com/devarena/review/ProjectReviewService.java)在同一个只读事务中取得证据。事务结束后调用[评分引擎](../dev-arena-server/src/main/java/com/devarena/scoring/ProjectScoreEngine.java)，不在模型等待期间占用数据库连接。
2. [项目评审员](../dev-arena-server/src/main/java/com/devarena/agent/reviewer/ProjectReviewerAgent.java)通过现有角色注册表调用。[评审计划](../dev-arena-server/src/main/java/com/devarena/agent/reviewer/ReviewPlan.java)选定证据、优先级和目标，生成本地评语或跳过原因。
3. 在真实模式下，Spring AI 只发送[评审提示词](../dev-arena-server/src/main/resources/prompts/project-reviewer.txt)和限定字段的 JSON。内容包括规则版本、评分状态、分数或区间、汇总分值、各指标的计数说明、覆盖情况和选定目标。有专项尝试时，另含交付汇总、后端整理的业务证据、目标和两个备选复盘问题。项目名称、项目和会话编号、原始问答、需求正文、引文、接入地址、原始来信、预约回执、反馈原文以及报告编号均不随评审发送。评审员不继承甲方聊天记忆，也不能使用查询工具。
4. [模型输入和输出校验](../dev-arena-server/src/main/java/com/devarena/agent/reviewer/ReviewerExchange.java)核对 JSON 结构、字段、指标及其顺序。模型提供计分部分的中文概述、优点说明、操作和验证方法。有交付摘要时还必须返回 `deliveryQuestion`，从本轮备选问题中原样选择一句。交付练习和结论由服务端生成，模型不能替换。分值、依据、优先级、目标和查询路径均由后端给出。校验能发现格式或引用错误，仍需对照证据核实自然语言建议。
5. [报告服务](../dev-arena-server/src/main/java/com/devarena/review/ProjectReportHistory.java)将 `GENERATED` 响应一次写入 `project_review_report`，包括当时的 `assessment`、评语、建议和可选的 `delivery`。历史查询直接读取快照。跳过、生成失败和固定用例评测不会生成项目报告。
6. [执行监控](executions.md)独立记录 `REVIEW_PROJECT` 的角色、耗时、调用、用量、状态和错误码。成功为 `SUCCEEDED`，跳过为 `SKIPPED`。通过 `GET /api/v1/projects/{projectId}/executions?operation=REVIEW_PROJECT` 或[事件时间线](project-review.md)核对。执行记录里不复制评语、提示词或模型原始响应。

## 排查问题

| 现象 | 检查方法 |
| --- | --- |
| 400 `INVALID_REQUEST` | 使用正整数项目编号和 `application/json` 对象，检查未知字段、重复键、模式大小写或多余参数 |
| 404 | 确认当前启用了 `mysql`，再核对项目编号。项目不存在时为 `PROJECT_NOT_FOUND` |
| 409 `LIVE_REVIEW_DISABLED` | 当前没有配置受支持的真实模型。可以先发送 `{}` 查看本地建议 |
| 409 `PROJECT_REVIEW_BUSY` | 同一服务实例已有该项目的真实评审正在进行，等本次请求结束后再操作 |
| 429 或 504 | 核对[执行预算](budgets.md)、截断信号及模型超时。服务端不会自动追加请求 |
| 500 `ACCEPTANCE_REPORT_INVALID` | 保存的验收证据不一致，先核对原报告。不会把有问题的证据交给模型 |
| 502 `MODEL_ERROR` 或 `INVALID_REVIEW_RESPONSE` | 上游请求失败、输出结构或引用有误。查执行记录及原始评分，系统不会把本地模板冒充真实评审 |
| 503 `PROJECT_REPORT_SAVE_FAILED` | 已生成评语但保存结果不确定。先保留响应中的 `feedback`，按 `reportId` 查报告，避免再次请求真实模型 |

后端目录中执行 `.\mvnw.cmd test` 可运行[规则测试](../dev-arena-server/src/test/java/com/devarena/agent/reviewer/ReviewPlanTest.java)、[输出校验](../dev-arena-server/src/test/java/com/devarena/agent/reviewer/ReviewerExchangeTest.java)及[模型协议测试](../dev-arena-server/src/test/java/com/devarena/ChatProviderTest.java)。启动 Docker 后执行 `.\mvnw.cmd "-Pmysql-it" clean verify`，还会运行[项目流程测试](../dev-arena-server/src/test/java/com/devarena/ProjectFeedbackIT.java)、[报告回查测试](../dev-arena-server/src/test/java/com/devarena/ProjectReportIT.java)及[真实模式集成测试](../dev-arena-server/src/test/java/com/devarena/ProjectFeedbackLiveIT.java)。自动化测试用本机模拟服务，不需要付费密钥。
