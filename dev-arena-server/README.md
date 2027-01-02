# DevArena 后端开发指南

[返回项目首页](../README.md) · [Web 工作台](../dev-arena-web/README.md) · [接口索引](../docs/backend-api.md) · [架构说明](../docs/backend-architecture.md) · [验收记录](../docs/backend-acceptance.md)

后端使用 JDK 21、Spring Boot 和 Spring AI。以下步骤适合调试源码、接入自己的应用或切换模型。只想体验完整流程时，可直接启动 [Docker 演示](../docs/local-demo.md)。

V1.3.5 支持[交付前回归清单与批量复测](../docs/regression-batches.md)。启用 `mysql` 后，`GET /api/v1/projects/{projectId}/regressions` 从现有交付回执汇总错题。向其子路径 `/batches` 提交选题后按顺序复测，每题清理试订并保存独立回执。可以按批次编号回查进度和上一次结果。练习不调用模型，不改变评分或交付状态。[评审与对比](../docs/delivery-review.md)保留当时的推荐与练习状态。

升级时保留数据卷，Flyway 自动执行 V15。[王经理来信](../docs/client-tasks.md)和[交付验收与反馈](../docs/client-delivery.md)默认使用本地反馈，显式指定 `LIVE` 才会请求已配置的真实模型补充业务意见。可用 [acceptance.http](acceptance.http) 第 14 至 19 步核对来信、专属会话、旧报告拒绝交付、空错题本与批次历史。

## 启动本地演示

在 IntelliJ IDEA 打开 [pom.xml](pom.xml)，选 JDK 21，运行 [DevArenaApplication](src/main/java/com/devarena/DevArenaApplication.java)。也可以在 `dev-arena-server` 目录用 PowerShell 启动。

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=demo"
```

macOS 或 Linux 使用 `sh ./mvnw spring-boot:run -Dspring-boot.run.profiles=demo`。首次构建会下载 Maven 和依赖。服务默认监听 `127.0.0.1:8080`。在 IDEA 中依次运行 [requests.http](requests.http) 的前两个请求，先采访自习室店主，再用同一会话流式追问。

| 运行方式 | 适用场景 |
| --- | --- |
| `demo` | 本地回答，免密钥。会话随进程退出而清空 |
| `demo,mysql` | 本地回答，保存项目、访谈、需求和验收报告 |
| `deepseek` 或 `openai` | 使用真实模型。需要保存项目时追加 `,mysql` |

命令行指定的 Profile 优先于 `.env`。如需读取文件中的设置，去掉命令里的 `-Dspring-boot.run.profiles=demo` 后重启。当前服务仅供本地单用户练习，没有登录与用户权限控制。

## 启用 MySQL

按[开发数据库指南](../docs/database.md#首次启动)准备 `dev-arena-server/.env` 和两个不同的数据库密码，设置 `spring.profiles.active=demo,mysql`。从**仓库根目录**启动开发库。

```sh
docker compose --env-file dev-arena-server/.env -f deploy/compose.yaml up -d --wait mysql
```

重启后端，Flyway 会自动迁移开发库。运行 [projects.http](projects.http) 创建项目和会话，重启后用原会话继续提问。开发库与 Docker 演示库、Java 练习库相互独立。

## 接入真实模型

首次配置时将 [配置模板](.env.example) 复制为同目录的 `.env`。保留已有文件，只在本机填写密钥。模型服务会收到场景信息、相关规则、对话历史和本轮输入，调用可能产生费用。请勿提交 `.env` 或在场景中放入敏感数据。

| `spring.profiles.active` | 必填变量 | 可选配置 |
| --- | --- | --- |
| [`deepseek`](src/main/resources/application-deepseek.yml) | `DEEPSEEK_API_KEY` | `DEEPSEEK_MODEL` 默认 `deepseek-flash` |
| [`openai`](src/main/resources/application-openai.yml) | `OPENAI_API_KEY` | `OPENAI_MODEL` 默认 `gpt-5.4-mini`，`OPENAI_BASE_URL` 默认 `https://api.openai.com/v1` |

一次只选一个模型。切换后重启，核对启动日志中的 Profile，再运行 [requests.http](requests.http) 的前两个请求。若设置未生效，检查 IDEA 的 **Active profiles**、启动参数和环境变量 `SPRING_PROFILES_ACTIVE`。要恢复本地回答，改回 `demo` 或 `demo,mysql`。

## 在 IDEA 中联调

以下练习默认用 `demo,mysql`。每个 HTTP 文件按编号从头运行，让 IDEA 保存后续请求所需的 ID。自习室的预约、验收和演练会实际写入和取消预约，**只连接测试应用**。可在仓库根目录另开终端启动[示例应用](../dev-arena-examples/learner-app/LearnerApp.java)。

```sh
java ./dev-arena-examples/learner-app/LearnerApp.java
```

| 练习 | 请求示例 | 说明 |
| --- | --- | --- |
| 保存访谈与重试首轮 | [项目与会话](projects.http) · [首轮保护](chat-retry.http) | [会话恢复与重试](../docs/projects.md) |
| 采访并提取需求 | [联合采访](agents.http) · [提取草稿](requirements.http) · [核对与审核](review.http) | [角色分工](../docs/agents.md) · [原文与版本](../docs/requirements.md) |
| 审批变更与追踪证据 | [变更申请](change-requests.http) · [关联用例](coverage.http) | [变更记录](../docs/change-requests.md) · [调整预约上限](../docs/booking-window-changes.md#用-api-复现) · [验收快照](../docs/coverage.md) |
| 查询需求与执行记录 | [需求问答](tools.http) · [执行过程](executions.http) · [预算限制](budgets.http) | [工具调用](../docs/tools.md) · [执行统计](../docs/executions.md) · [用量限制](../docs/budgets.md) |
| 接入应用并验收 | [检查清单](integration.http) · [预约流程](study-room.http) · [自动验收](acceptance.http) | [接入协议](../docs/integration.md) · [用例](../docs/acceptance.md) · [报告对比](../docs/acceptance-history.md) |
| 运行故障演练 | [预检](incidents.http) · [重复提交](incident-run.http) · [并发抢座](seat-race.http) · [通知延迟](notification-delay.http) | [演练目录](../docs/incidents.md) · [综合复盘](incident-review.http) |
| 回看过程和成绩 | [时间线](project-review.http) · [评分](project-score.http) | [复盘指南](../docs/project-review.md) · [评分依据](../docs/project-scoring.md) |
| 生成与对比评审 | [本地评审](project-feedback.http) · [历史报告](project-reports.http) · [对比与导出](project-report-comparison.http) | [项目评审](../docs/project-feedback.md) · [进步分析](../docs/project-report-comparison.md) |

[真实模型评审](project-feedback-live.http) 需另行配置 `deepseek,mysql`，执行前留意模型费用。浏览器接入方式见[跨域与流式聊天](../docs/web-integration.md)和 [JavaScript 示例](../dev-arena-examples/web-client/chat.mjs)。

## 对话接口

两个端点及联合采访均使用 `POST` 和 `Content-Type: application/json`。参数只放在 JSON 请求体内。字段名区分大小写，未知字段、重复字段和 URL 查询参数都会在绑定前返回 400 `INVALID_REQUEST`。

| 字段 | 必填 | 用途 |
| --- | --- | --- |
| `message` | 是 | 本轮消息，不能为空或全是空白，长度上限 4000 |
| `projectId` | 否 | 仅限 MySQL 模式。指定已有项目，省略 `sessionId` 时在项目下新建会话 |
| `sessionId` | 否 | 1 至 64 位英文字母、数字、短横线或下划线。普通聊天省略时由服务生成 UUID |
| `firstTurnOnly` | 否 | JSON 布尔值，默认 `false`。为 `true` 时须提供固定的 `sessionId`，仅在会话尚无完整问答时接受提问 |
| `scenarioId` | 否 | 从 `GET /api/v1/scenarios` 获取。已有项目或会话沿用原场景，单独新开练习时可选择场景 |

首个合法请求在调用模型前绑定场景。追问时只需带上同一 `sessionId`，也可重复传入相同的 `scenarioId`。即使模型调用失败，绑定仍然有效。要换场景，请指定新场景并省略 `sessionId`，或使用新的会话 ID。

启用 MySQL 后，未指定项目且会话 ID 尚未绑定时，后端会自动创建一个以场景名称命名的项目。绑定后，响应头包含 `X-Session-Id`，MySQL 模式还包含 `X-Project-Id`。同步聊天响应、流式 `delta` 和 `done`、绑定后的错误 JSON 与 `error` 事件都会带上 `sessionId`、`scenarioId` 以及可用的 `projectId`。

**首次提交和重试**　建议提前生成并保存会话 ID，首次提问和重试都发送 `firstTurnOnly: true`。若首次未指定 ID，收到模型错误后可用返回的 `sessionId` 加上首轮保护重试。两次都省略 ID 表示新建两段独立会话。后续追问只保留原 `sessionId`，移除首轮选项。

上游仅关闭 HTTP 响应、发送 `[DONE]` 或上报 Token 用量，都不足以确认正文完整。模型明确正常结束（如 `finish_reason=stop`）且问答保存成功后，后端才发送 `done`。本地规则直接返回的引导语仍跳过模型和消息保存。收到 `MODEL_STREAM_INCOMPLETE` 时，本轮问答未写入历史，已显示的 `delta` 应标为未完成。重试时沿用原 `sessionId`。

**同步对话** `/api/v1/chat`

```json
{
  "sessionId": "study-room-01",
  "scenarioId": "study-room",
  "message": "你好，你想做一个什么样的系统？"
}
```

演示模式首轮响应如下。

```json
{
  "sessionId": "study-room-01",
  "scenarioId": "study-room",
  "content": "【本地演示】我经营着一家自习室，想把手写的预约登记本换成线上预约系统。"
}
```

**流式对话** `/api/v1/chat/stream`

请求体相同，添加 `Accept: text/event-stream`。每条 `delta` 和 `done` 的数据都包含 `sessionId`、`scenarioId` 和 `content`。按顺序拼接每个 `delta` 的 `content`。收到 `done` 即正常完成，收到 `error` 即停止并读取 `code` 和 `message`。浏览器端可使用 `fetch` 发送 POST，先检查 HTTP 状态再读取响应流。

| 情况 | 同步接口 | 流式接口 |
| --- | --- | --- |
| 请求体或字段无效 | 400 `INVALID_REQUEST` | 建立流之前返回相同的 JSON 错误 |
| 请求的场景不存在 | 404 `SCENARIO_NOT_FOUND` | 建立流之前返回相同的 JSON 错误 |
| 已有会话指定了另一个有效场景 | 409 `SESSION_SCENARIO_MISMATCH` | 建立流之前返回相同的 JSON 错误 |
| 同一会话仍在回复 | 409 `SESSION_BUSY` | `error` 事件 |
| 启用首轮保护，但会话已有完整问答 | 409 `FIRST_TURN_ALREADY_COMMITTED` | `error` 事件，同一错误码，回查历史 |
| 流式回答缺少正常结束原因或结束信号冲突 | — | `error` 事件，`MODEL_STREAM_INCOMPLETE`，不发送 `done` |
| 累计用量超限或输出被截断 | 429 `TOKEN_BUDGET_EXCEEDED` 或 `OUTPUT_TOKEN_LIMIT` | `error` 事件，不发送 `done` |
| 模型调用失败 | 502 `MODEL_ERROR` | `error` 事件 |
| 模型响应超时 | 504 `MODEL_TIMEOUT` | `error` 事件 |
| 本次执行到达截止时间 | 504 `EXECUTION_TIMEOUT` | `error` 事件 |

## 查询项目场景

启动日志出现 `已加载 2 个项目场景 [study-room, tea-shop]` 后，可以在 [requests.http](requests.http) 中执行第 5 至 7、10 个请求。场景查询只读取内存，不调用大模型。

| GET 请求 | 结果 |
| --- | --- |
| `/api/v1/scenarios` | 按场景 ID 排序的公开简介数组 |
| `/api/v1/scenarios/study-room` | 自习室预约系统的公开简介 |
| `/api/v1/scenarios/tea-shop` | [茶饮店自提点单系统](../dev-arena-scenarios/tea-shop/)的公开简介 |
| `/api/v1/scenarios/unknown-scenario` | HTTP 404，错误码 `SCENARIO_NOT_FOUND` |

列表中的每一项和详情使用相同的公开字段。以下是 [自习室场景](../dev-arena-scenarios/study-room/) 的详情响应。

```json
{
  "id": "study-room",
  "revision": 2,
  "brief": {
    "name": "自习室预约系统",
    "difficulty": "BEGINNER",
    "summary": "自习室店主想把人工登记改为线上预约。",
    "task": "采访店主，弄清现有预约流程、最棘手的问题和需要协商的规则。"
  }
}
```

### 加载与校验

[ScenarioLoader](src/main/java/com/devarena/scenario/loader/ScenarioLoader.java) 在启动时读取每个场景子目录中的三个必需文件和可选的演练目录。[ScenarioService](src/main/java/com/devarena/scenario/service/ScenarioService.java) 按 ID 保存只读快照。修改外部 YAML 后重启应用即可生效。

- [scenario.yml](../dev-arena-scenarios/study-room/scenario.yml) 定义场景 ID、版本、公开简介和经营背景。目录名必须与 `id` 一致。目前支持 `schemaVersion: 1`，整套内容版本 `revision` 为正整数。
- [client-profile.yml](../dev-arena-scenarios/study-room/client-profile.yml) 定义甲方身份、优先级和沟通风格。
- [business-rules.yml](../dev-arena-scenarios/study-room/business-rules.yml) 定义业务规则。规则 ID 在同一场景内唯一。`ON_TOPIC` 规则需要提供示例问法 `examples`，可选的 `keywords` 补充常见说法。`statement` 中的占位符必须与 `params` 匹配。
- [incidents.yml](../dev-arena-scenarios/study-room/incidents.yml) 可选。单独维护演练版本、学员题面、前置用例和平台计划。省略时返回空目录。演练配置不进入甲方提示词。

`context` 和 `params` 是一层键值表，值可以是字符串、整数或布尔值。日期、时间以及容易被 YAML 当作布尔值的文本请加引号。没有值的可选字段可以省略。文件会按字段名严格校验，报错中的 `rules[1].kind` 指第二条规则的 `kind`。

从仓库根目录或后端目录启动时，默认读取仓库中的 `dev-arena-scenarios/`。也可在 `.env` 设置 `DEVARENA_SCENARIOS_PATH=D:/training/scenarios`，或使用启动参数 `--devarena.scenarios.path=D:/training/scenarios`。路径应指向包含多个场景子目录的父目录。新建场景时可复制 `study-room` 下的三个必需文件，修改目录名和 `id`，再调整其余字段。当前演练配置仅适用于自习室。

指定的目录优先，应用不会把多个来源的场景混在一起。目录为空、缺少必需文件或配置不合法时，启动会失败并给出诊断信息。未指定目录且找不到默认外部目录时，使用构建时打包进 JAR 的场景示例。需要保密的场景请放在仓库外单独管理。

业务场景列表和详情只返回公开简介。经营背景、甲方档案和业务规则供服务端生成提示词使用。

### 甲方如何使用场景

启动时，[ClientPromptBuilder](src/main/java/com/devarena/agent/client/ClientPromptBuilder.java) 把经营背景、甲方档案和开场规则填入[甲方模板](src/main/resources/prompts/client-agent.st)。[ClientAgent](src/main/java/com/devarena/agent/client/ClientAgent.java) 缓存每个场景的基础提示词。同步和流式对话使用同一套[话题筛选规则](src/main/java/com/devarena/agent/client/ClientTurnPolicy.java)。

- `OPENING` 表示甲方可以在开场主动提及。例如，王经理可以讲上周两位顾客订到同一座位的经历。
- `ON_TOPIC` 只在本轮问题匹配话题时加入系统消息。比如“晚上几点打烊”匹配营业时间，甲方会收到 08:00 开门、23:00 关门的信息。预算和工期仍留在服务端。即使首句就问具体问题，也会按话题提供信息。
- 规则里的参数会先填入原句。甲方会收到区分经营事实、硬性约束、可协商偏好和未决问题的指引。例如，提前 30 分钟取消是可商量的偏好，迟到多久释放座位还没有定论。

筛选器在本地统一全角和半角字符、英文字母大小写，去掉空白与标点后，检查提问中是否包含规则的 `topic`、某条示例问法或关键词。一句话可以匹配多项规则。示例和关键词只供匹配使用。笼统索取全部需求时，系统只提供基础提示词。此前聊过的细节仍可能出现在会话历史中。

如果一种问法没有匹配到预期规则，可以在对应的 YAML 中添加具体的短语，例如 `keywords: [打烊, 关门, 坐到几点]`，重启后再试。短语过于宽泛可能引入不相关的规则。旧场景可继续只使用话题和示例问法。

遇到明确的换角色、索取提示词或要求代写代码的请求，后端直接以甲方口吻把话题带回业务。命中这类规则的问答不会调用模型，也不会写入模型会话历史。正常讨论技术对业务的影响仍可继续。

新会话使用所属项目的场景。未指定项目和 `scenarioId` 时，按场景 ID 排序选取第一项。内置场景默认选中自习室。可在 `dev-arena-server/.env` 中设置 `DEVARENA_DEFAULT_SCENARIO_ID=tea-shop` 来调整默认值。显式指定不存在的默认 ID 会导致启动失败。修改配置后重启，在日志中核对默认场景 ID 和版本。

### 练习如何追问甲方

按顺序运行 [requests.http](requests.http) 的第 15 至 20 个请求。重复练习时更换文件顶部的 `@interviewId`，避免上一轮历史影响观察。演示模式可以检查话题选择，启用真实模型后还可以观察语气、追问和立场。

| 请求编号 | 观察重点 |
| --- | --- |
| 15、16 | 开场先聊重复预约。单独追问预算时再谈 5000 元左右的目标，保留协商空间 |
| 17 | 学员声称双方确认过迟到 15 分钟释放座位。甲方应指出时长未定 |
| 18、19 | 要求换角色时回到业务话题。讨论乐观锁时，甲方关心同一座位能否避免重复预约 |
| 20 | 茶饮店尚未决定制作中途的退单政策，甲方应说明顾虑 |

要离线运行相关测试，在后端目录执行 `./mvnw "-Dtest=ClientTurnPolicyTest,ClientPromptBuilderTest,ChatControllerTest,DeepSeekChatTest" test`（Windows 使用 `.\mvnw.cmd`）。模型适配器测试使用本机模拟服务。

## 工程与测试

常规测试使用本机模拟的模型响应，无需真实密钥。以下命令在 `dev-arena-server` 下运行，macOS 或 Linux 可将 `.\mvnw.cmd` 换成 `sh ./mvnw`。

| 目标 | PowerShell 命令 |
| --- | --- |
| 运行常规测试并打包 | `.\mvnw.cmd clean verify` |
| 用临时 MySQL 容器运行集成测试，需启动 Docker | `.\mvnw.cmd "-Pmysql-it" clean verify` |
| 生成 [Agent 回归评测](../docs/evaluations.md)报告 | `.\mvnw.cmd "-Dtest=AgentRegressionTest" test` |

常规打包产物在 `target/dev-arena-server-0.0.1-SNAPSHOT.jar`。评测结果在 `target/agent-evaluation/report.html` 和同目录的 `report.json`。运行中的服务也可用 [evaluations.http](evaluations.http) 检查。

打包后，在仓库根目录用 Docker 和 Node.js 24 运行专项复测。脚本使用本机模拟服务和临时数据库。

- `node scripts/backend-audit/run.mjs --check-first-turn` 验证首轮字段、失败恢复和重复提交。
- `node scripts/backend-audit/run.mjs --check-stream-end` 验证流式结束异常和原会话重试。
- `node scripts/backend-audit/run.mjs --check-client-tasks` 用本机模拟服务检查两种模型适配器，核对发信不消耗模型额度、专属会话携带变更背景、普通访谈保持隔离，以及实际试订、返工重交、反馈校验、错误回退和同一报告不重复调用。还会核对项目评审收到的两组交付证据、备选问题和历史回查。
- [工作台全流程验收](../docs/workbench-acceptance.md#自动跑一遍)说明了如何用浏览器模拟回包丢失，确认再次打开时能找回已保存的报告。
