# DevArena 后端架构复盘

V1.0.5 基线 [9a76a9b](https://github.com/duhaitao784-cmyk/DevArena/tree/9a76a9b74c8f33ce2890cef6d9d61539e7013832) · V1.0.8 复核 · 2026-12-28 · [验收结论](backend-acceptance.md) · [接口索引](backend-api.md)

**建议保留模块化单体和单实例部署。** 当前最有价值的边界是让模型只解释已有事实，让业务服务决定哪些数据生效。V1.0.6 已修复[流式结束判定](backend-acceptance.md#sse)，V1.0.7 已明确[首轮重试规则](backend-acceptance.md#first-turn)。后续可以逐步收窄评分、报告和工具对实现类的依赖。V1.0.8 已支持[本机网页直连](web-integration.md)。

## 从一次采访到一份可回查的评审

下面的箭头表示业务数据流。用户分多次发起采访、审核、验收、演练和评审，单条消息不会自动触发整张图。

```mermaid
flowchart TD
    A["场景 YAML 与角色设定"] --> B["会话绑定和甲方回答"]
    B --> C["保存完整问答"]
    C --> D["分析员按游标提取草稿"]
    D --> E["学员审核和批准变更"]
    E --> F["已确认的需求版本与用例关联"]
    F --> G["保存本轮验收及需求快照"]
    L["本机学员应用"] <--> G
    G --> H["预检并按验收基线演练"]
    L <--> H
    C --> I["项目证据的只读快照"]
    E --> I
    G --> I
    H --> I
    I --> J["Java 规则计分"]
    J --> K["评审员按证据生成评语"]
    K --> M["保存评审快照"]
    M --> N["对比两份历史报告并导出"]
```

### 请求进入业务逻辑之前

[ApiCorsConfig](../dev-arena-server/src/main/java/com/devarena/config/ApiCorsConfig.java) 在 Spring MVC 匹配路由前处理 `/api/v1/**` 的跨域请求。预检到此结束。实际请求继续匹配，允许的网页即使遇到 404、405 或 406 也能读到错误。通知回调位于该路径之外。

写接口通过 `produces` 声明返回类型。[WebConfig](../dev-arena-server/src/main/java/com/devarena/config/WebConfig.java) 从客户端提供的候选格式中排除权重为零或要求非 UTF-8 编码的项。这样在绑定会话、调用模型或保存数据前就能判断是否支持所需格式。[GlobalExceptionHandler](../dev-arena-server/src/main/java/com/devarena/common/exception/GlobalExceptionHandler.java) 为常见 HTTP 错误保留状态和提示头，返回 `code` 与 `message`。已经开流的错误仍通过 SSE 事件发送。

### 1. 一轮问答在哪个时刻生效

1. 同步聊天、流式聊天和联合采访共用 [ChatRequest](../dev-arena-server/src/main/java/com/devarena/conversation/dto/ChatRequest.java) 与 [ChatEndpoint](../dev-arena-server/src/main/java/com/devarena/conversation/controller/ChatEndpoint.java)。先校验请求，再委托 [ChatSessionService](../dev-arena-server/src/main/java/com/devarena/conversation/service/ChatSessionService.java) 核对场景、项目和会话。MySQL 模式通过 [ConversationService](../dev-arena-server/src/main/java/com/devarena/conversation/service/ConversationService.java) 绑定项目与会话，提交后才调用模型。绑定成功后，响应头和错误正文带回可恢复的标识。
2. [ChatService](../dev-arena-server/src/main/java/com/devarena/conversation/service/ChatService.java) 用进程内集合阻止同一会话重入。[ClientAgent](../dev-arena-server/src/main/java/com/devarena/agent/client/ClientAgent.java) 选择身份设定与当轮话题，使用最近 10 轮完整问答。角色引导可跳过模型和消息写入。[AgentActivity](../dev-arena-server/src/main/java/com/devarena/execution/model/AgentActivity.java) 和 [ExecutionBudget](../dev-arena-server/src/main/java/com/devarena/execution/model/ExecutionBudget.java) 共同核算调用次数、工具、时间及上游报告的用量。
3. 同步返回完整回答，流式先发 `delta`。正常路径在模型返回后才进入 [MySqlChatStore](../dev-arena-server/src/main/java/com/devarena/conversation/service/MySqlChatStore.java) 的短事务，重新检查项目是否可写并成对追加两条消息。消息序号唯一约束阻止另一个进程把旧回答接到新历史之后。提交完成后再发 `done`。V1.0.6 起，`AgentActivity` 在模型流结束时先核对结束原因。缺失或异常时，`ChatService` 跳过写入，`ChatEndpoint` 发送 `error`。仅包含用量的末尾分片仍参与统计。
4. [ExecutionMonitor](../dev-arena-server/src/main/java/com/devarena/execution/ExecutionMonitor.java) 在业务结束后另存执行记录。保存失败只记告警。前端可用 `X-Execution-Id` 排查执行过程，消息和报告是否存在要查对应业务资源。

**首轮保护在哪一层生效**　`firstTurnOnly` 是单次请求的选项，不保存在会话中。`ChatService` 占用会话后，检查同一份 `ChatTurn` 快照中的最后消息序号。序号非零时停止，执行记录里模型调用数为 0。序号为零时仍须在提交时防止其他实例抢先写入。重用现有会话唯一约束和消息序号，不需要新的幂等记录表。双实例并发仍可能各自调用模型，跨实例成本控制需单独处理。

### 2. 分析员失败为何能单独重试

[InterviewOrchestrator](../dev-arena-server/src/main/java/com/devarena/orchestration/InterviewOrchestrator.java) 先提交问答，再把本轮回答序号交给 [RequirementExtractionService](../dev-arena-server/src/main/java/com/devarena/requirement/service/RequirementExtractionService.java)。后者一次处理最多 20 条消息，调用分析员期间不持有写事务。[RequirementAnalystAgent](../dev-arena-server/src/main/java/com/devarena/agent/requirement/RequirementAnalystAgent.java) 核对候选需求和原话，[RequirementService](../dev-arena-server/src/main/java/com/devarena/requirement/service/RequirementService.java) 在同一写事务内比较并推进提取游标、按原话去重、保存草稿和首版快照。

- 分析失败时，成功的采访保留。前端只重试提取，避免重复采访。`PENDING` 需继续补批，`hasMore` 还可能反映后续追加的消息。
- 需求问答走 [RequirementTools](../dev-arena-server/src/main/java/com/devarena/tool/requirement/RequirementTools.java) 的项目内只读查询。草稿审核和变更审批走独立写接口。批准变更时 [ChangeRequestService](../dev-arena-server/src/main/java/com/devarena/requirement/service/ChangeRequestService.java) 按基准版本核对，生成新版并记录处理结果。

### 3. 为什么 15 项全过仍可能需要复测

[RequirementCaseService](../dev-arena-server/src/main/java/com/devarena/acceptance/RequirementCaseService.java) 对需求版本、用例集版本和关联版本分别校验。[AcceptanceService](../dev-arena-server/src/main/java/com/devarena/acceptance/AcceptanceService.java) 在访问学员应用前取得关联快照，[StudyRoomRun](../dev-arena-server/src/main/java/com/devarena/acceptance/StudyRoomRun.java) 在 `finally` 中执行清理。[CoverageService](../dev-arena-server/src/main/java/com/devarena/acceptance/CoverageService.java) 会核对当前接入、应用版本、场景和历史快照。批准新版本后，旧报告仍能证明旧版当时的结果，当前需求需要重新建立有效证据。

[IncidentRunService](../dev-arena-server/src/main/java/com/devarena/incident/IncidentRunService.java) 与正常验收共用 [ProjectRunGuard](../dev-arena-server/src/main/java/com/devarena/acceptance/ProjectRunGuard.java)。取得项目执行权后重新核对演练目录、接入版本及最新验收编号，再调用已注册的执行器。通知延迟题还依赖本进程的 [NotificationSimulator](../dev-arena-server/src/main/java/com/devarena/integration/service/NotificationSimulator.java)。远程预约和本地报告写入分两步完成，落库不确定时须保留回执并按编号核对。

### 4. 分数、评语和历史分别由谁决定

[ProjectReviewService](../dev-arena-server/src/main/java/com/devarena/review/ProjectReviewService.java) 以 `REPEATABLE_READ` 只读事务采集本次证据。[ProjectScoreEngine](../dev-arena-server/src/main/java/com/devarena/scoring/ProjectScoreEngine.java) 对同一份输入按[规则 1.0.2](../dev-arena-server/src/main/resources/scoring/project-rules.json)计算需求分析 25、变更管理 15、功能实现 35、故障处理 25 分。未发生的变更可排除，待评项保留区间。

[ProjectFeedbackController](../dev-arena-server/src/main/java/com/devarena/review/ProjectFeedbackController.java) 在读事务结束后调用 [ProjectReviewerAgent](../dev-arena-server/src/main/java/com/devarena/agent/reviewer/ProjectReviewerAgent.java)。空请求对象选择 DEMO，显式 LIVE 才使用已配置的模型。[ProjectReportHistory](../dev-arena-server/src/main/java/com/devarena/review/ProjectReportHistory.java) 追加成功生成的快照，保存格式版本与评分规则版本分开。[ProjectProgress](../dev-arena-server/src/main/java/com/devarena/review/ProjectProgress.java) 使用已保存的两份证据做比较。历史报告本身可脱离模型和学员应用读取，来源链接仍可能指向当前业务资源。

## 编译后的依赖关系

V1.0.8 有 205 个生产 Java 源文件，共 13,824 行，另有 66 个测试 Java 源文件（含测试辅助类）。统计按 `com.devarena` 下的 16 个一级包分组，另有根包启动类。所有模块都在同一个 [Maven 工程](../dev-arena-server/pom.xml)中。

| 模块 | 生产源文件 | 主要职责 | 变更时优先检查 |
| --- | ---: | --- | --- |
| `scenario`、`project`、`conversation` | 9 + 7 + 20 | 场景版本、练习生命周期、会话绑定与问答 | 归档、旧场景、首轮重试、历史窗口、并发提交 |
| `agent`、`orchestration`、`tool` | 17 + 4 + 2 | 三种角色、联合采访、工具授权与证据 | 角色能力、引用来源、分析失败补偿 |
| `execution`、`evaluation` | 13 + 9 | 执行预算与追踪、固定用例回归 | 上游错误、取消、调用次数、评测与业务数据隔离 |
| `requirement` | 29 | 草稿、版本、审核、变更申请 | 提取游标、原话去重、审批冲突 |
| `integration`、`acceptance`、`incident` | 19 + 18 + 23 | 本机应用协议、验收、演练及清理 | 业务拒绝、结果不明、基线失效 |
| `review`、`scoring` | 16 + 6 | 复盘、时间线、评分与报告 | 快照兼容、时间边界、待评区间 |
| `common`、`config` | 7 + 5 | 跨域策略、错误、序列化、持久化基础类型、模型装配 | HTTP 错误、响应格式及 Profile 差异 |

在后端目录构建后，用 JDK 21 的 `jdeps` 读取类引用。

```powershell
& "$env:JAVA_HOME\bin\jdeps.exe" -verbose:class -filter:none --ignore-missing-deps target/classes |
    Select-String 'com\.devarena\..* -> com\.devarena\.'
```

仅保留两端都在工程内的引用，内部类按 `$` 前的外部类合并，去掉自引用和重复边。得到 910 条有向类引用，按一级包折叠后剩 85 条跨包引用。其中 13 对包直接双向引用。沿引用路径计算相互可达的分组，最大一组包括 13 个包，只有 `common`、`config`、`evaluation` 在组外。

这些数据包含字段、方法签名、枚举和 SQL 映射类型，反射及外部调用不在范围内。按包合并会放大环路。按外部类单独计算后有 6 组多类互相可达，最大一组为 8 个类。两个 Profile 均成功启动，不能据此推断存在 Spring Bean 循环注入。

### 三处值得先改的依赖

| 证据 | 改动的影响 | 建议与验证方式 |
| --- | --- | --- |
| [ProjectScore](../dev-arena-server/src/main/java/com/devarena/scoring/ProjectScore.java) 携带 `ProjectReview.Verification` 与 `ReviewFinding`。[ReviewFinding](../dev-arena-server/src/main/java/com/devarena/review/ReviewFinding.java) 借 [ProjectEvent](../dev-arena-server/src/main/java/com/devarena/review/ProjectEvent.java) 拼路径，后者又借 [ProjectReport](../dev-arena-server/src/main/java/com/devarena/review/ProjectReport.java) 拼链接。报告包含 `ProjectFeedback`，评语又包含分数。 | 评分、评语、历史读取和时间线通过嵌套类型和 URL 工具相连。调整字段可能影响旧快照。 | 先把站内路径生成从 DTO 移到独立函数，再把评分输入收窄到不可变的证据类型。保留旧 JSON 样本，逐字段比对分项、来源和历史导出。 |
| [RequirementTools](../dev-arena-server/src/main/java/com/devarena/tool/requirement/RequirementTools.java) 返回具体分析员的 `ROLE`。[RequirementQuestionAnswerer](../dev-arena-server/src/main/java/com/devarena/agent/requirement/RequirementQuestionAnswerer.java) 又引用具体工具的项目上下文键和参数校验。[RequirementAnswerBuilder](../dev-arena-server/src/main/java/com/devarena/agent/requirement/RequirementAnswerBuilder.java) 依赖问答实现里的 JSON 工具和错误工厂。 | 更换工具或增加角色时，容易同时修改工具定义、调用和答案解析。 | 将工具输入、返回页和授权描述放在角色与工具都能依赖的接口旁。先验证工具白名单、项目隔离和引用版本。 |
| [ScenarioController](../dev-arena-server/src/main/java/com/devarena/scenario/controller/ScenarioController.java) 认识具体的自习室套件。[ScenarioLoader](../dev-arena-server/src/main/java/com/devarena/scenario/loader/ScenarioLoader.java) 加载 [IncidentCatalog](../dev-arena-server/src/main/java/com/devarena/incident/IncidentCatalog.java)，目录又校验自习室用例。 | 目前茶饮店能采访和整理需求，单加场景 YAML 无法获得同等验收、演练和成绩。 | 等第二个可执行场景明确后，按场景与版本注册套件及演练执行器。用自习室完整闭环和茶饮店无套件两个用例约束能力声明。 |

其余互相引用集中在评审计划与评审员、演练报告与证据、学员 HTTP 客户端与通知模拟器、报告历史与进步比较。优先处理经常一起变动的公共类型。单纯降低引用数的收益有限。

## 部署和演进顺序

1. **前端首次接入。** 使用 `demo,mysql` 单实例，允许指定的本机页面直连，或使用同源代理。先交付“创建练习 → 采访 → 回查消息 → 提取草稿 → 核对原话”这条链路。把失败重试、SSE 中止、旧版本提交和 `200 + BLOCKED` 纳入联调验收。
2. **开放真实模型前。** 保留两套适配器共用的[流式异常回归检查](backend-acceptance.md#sse)。模型额度按请求计算，需另行定义每个用户的累计限额。
3. **多人使用前。** 当前配置只监听本机，项目按 ID 定位，模型角色的工具限制和项目关联校验不能代替用户身份与项目成员授权。先明确账户、项目归属、访问控制与日志保留策略。保持学员应用和回调在专用训练环境内。
4. **多实例前。** 实测两个 JVM 同会话并发触发两次模拟上游调用，最终一个 200、一个 409，仅一轮写入。[ChatService](../dev-arena-server/src/main/java/com/devarena/conversation/service/ChatService.java)、[RequirementExtractionService](../dev-arena-server/src/main/java/com/devarena/requirement/service/RequirementExtractionService.java)、[ProjectReviewerAgent](../dev-arena-server/src/main/java/com/devarena/agent/reviewer/ProjectReviewerAgent.java) 和 [ProjectRunGuard](../dev-arena-server/src/main/java/com/devarena/acceptance/ProjectRunGuard.java) 的互斥状态都在进程内。若需横向扩展，先为高成本请求设计可查询的操作编号及有期限的执行权，安排通知回调路由，再做双实例和进程中断复测。
5. **持续回归。** 当前仓库未配置 GitHub Actions。建议先在提交检查中运行常规测试，在提供 Docker 的环境增加 `mysql-it` 和接口回放。报告格式变化时用真实旧格式样本做恢复验证，避免只用当前序列化器生成测试输入。
