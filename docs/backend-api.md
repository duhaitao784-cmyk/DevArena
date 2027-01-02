# DevArena V1.3.5 后端接口索引

供本机 [Web 工作台](../dev-arena-web/README.md)联调使用。V1.3.5 支持从[交付复盘和评审](delivery-review.md#接口与模型边界)进入[项目错题本](regression-practice.md#接口与断线回查)，在当前审批规则下执行单题或[批量复测](regression-batches.md#接口示例)。另见[跨域访问和流式聊天](web-integration.md)、[功能验收与已知问题](backend-acceptance.md)和[架构复盘](backend-architecture.md)。

按 HTTP 方法和路径模板去重，共 26 个控制器、95 条路由，含 64 个 GET、25 个 POST、2 个 PUT、3 个 PATCH 和 1 个 DELETE。客户端使用 `/api/v1` 下的 94 条。最后一条由学员应用回调，浏览器不应直接调用。

- **通用** 支持内存和 MySQL。可用角色、场景能力、演练执行权限随配置变化，以响应为准。
- **内存** 仅用于未启用 `mysql` 时的本地执行记录。启动 `mysql` 后查询要带项目路径，否则返回 400。
- **MySQL** 启用 `mysql` 后使用。纯 `demo` 注册 22 条路由，其中 3 条带项目路径的执行查询返回 409 `MYSQL_DISABLED`，其余 19 条已验证可用。未注册的项目接口返回 404。
- **示例列** 链接到请求行，数字为文件内步骤号。先从该文件第 1 步获取变量。回查时使用同一后端的 `source` 或 `Location` 相对路径。将 `nextAfter` 原值作为下一页的 `after` 参数。`/integration-contract/openapi` 描述学员应用协议，平台接口以下表为准。

## 联调时先约定的行为

| 场景 | 客户端处理 |
| --- | --- |
| 本机双端口 | 默认允许 `http://localhost:5173` 与 `http://127.0.0.1:5173` 直接访问 `http://127.0.0.1:8080/api/v1`。在后端 `.env` 用 `DEVARENA_CORS_ALLOWED_ORIGINS` 替换来源列表，留空关闭跨域。也可使用同源代理并保留状态、响应头和流式正文。 |
| 创建练习 | 优先新建项目和会话并保存数字 `projectId` 和字符串 `sessionId`。直接聊天时先在客户端生成并保存会话 ID。请求字段只放在 JSON 正文中。字段名拼错或携带查询参数均返回 400 `INVALID_REQUEST`。 |
| 首轮提交及重试 | 首次和重试都传同一 `sessionId`、`firstTurnOnly: true`。`SESSION_BUSY` 表示仍有竞争，`FIRST_TURN_ALREADY_COMMITTED` 表示会话已有完整问答。先回查历史。主动追问时移除首轮选项。 |
| 找回绑定 | 绑定后从 `X-Session-Id` 和 MySQL 模式下的 `X-Project-Id` 取回标识。同步错误和 SSE `error` 中也有 `sessionId`、`scenarioId` 及可用的 `projectId`。绑定前失败不带这些信息。 |
| 通过 POST 接收 SSE | 用 [`fetch` 示例](../dev-arena-examples/web-client/chat.mjs) 发送 JSON 和 `Accept: text/event-stream`。先判断状态和 Content-Type，再跨网络分块拼完整事件。`delta` 只更新临时文本，收到 `done` 后确认完成。收到 `error` 或断连时回查历史。 |
| 流式回答未完成 | `MODEL_STREAM_INCOMPLETE` 表示生成结束原因缺失、异常或冲突。`OUTPUT_TOKEN_LIMIT` 表示输出被截断。这两种情况都不提交本轮问答，不会再发 `done`。重试时沿用原 `sessionId`。 |
| 采访和需求提取 | 一次提交选 `chat`、`chat/stream`、`workflows/interview` 之一。联合采访返回 200 后仍需判断 `analysisStatus`。`FAILED` 时保留已提交的回答，按会话补提取。`PENDING` 或 `hasMore=true` 时可继续分批处理，`SKIPPED` 时无须重发问题。 |
| 分页 | 项目等列表使用 `offset/limit`。消息使用 `after=sequenceNo`。时间线和报告列表使用各自的 `nextAfter`，前者从旧到新，后者从新到旧。切换筛选清空游标。 |
| 冲突 | 编辑和审批使用刚读取的版本。用例关联还要保留 `mappingVersion` 和 `suiteVersion`。演练前读预检，提交接入版本、目录版本和验收编号。收到 409 时按 `code` 刷新对应资源。 |
| 执行结果 | HTTP 200 仍可能表示 `BLOCKED`、`FAILED` 或 `SKIPPED`。验收和演练须同时查看 `cleanup.status`。`REVIEW_REQUIRED` 时先核对待清理项。 |
| 甲方交付 | 用 `READY` 的 `deliveryRunId` 提交。`lastDelivery.status` 为 `PASSED` 才表示本次验收通过。`REVIEWING` 只读刷新，`REWORK` 和 `BLOCKED` 按反馈核实后复测。`LIVE` 补充意见可能计费。 |
| 评分和评语 | 仅 `SCORED` 显示正式分数。`PARTIAL` 用 `range.minimum` 至 `range.maximum`。保留无证据、待核查和不支持三种状态。`feedback` 用 `{}` 生成本地评语，`LIVE` 可能计费。读取报告和导出使用 GET。 |
| 保存结果不明 | 对 `ACCEPTANCE_SAVE_FAILED`、`INCIDENT_SAVE_FAILED` 保留 `report.runId` 和报告，对 `DELIVERY_SAVE_FAILED`、`REGRESSION_SAVE_FAILED` 和 `REGRESSION_BATCH_SAVE_FAILED` 保留 `receipt` 清理副本，对 `PROJECT_REPORT_SAVE_FAILED` 保留 `reportId` 和 `feedback`。按编号查询后再决定是否重做，禁止自动重复提交。 |
| 错误处理 | 常见 HTTP 错误和业务错误都提供 `code` 和 `message`，另有会话或报告信息时需保留。404 `ENDPOINT_NOT_FOUND` 表示路由不存在或未启用，业务资源缺失仍用各自的错误码。405 查看 `Allow`，406 检查 `Accept`，415 检查 `Content-Type`。网络拦截和代理异常时可能没有可读的 JSON。 |

## 场景与对话（7）

[ScenarioController](../dev-arena-server/src/main/java/com/devarena/scenario/controller/ScenarioController.java) · [ChatController](../dev-arena-server/src/main/java/com/devarena/conversation/controller/ChatController.java)

| 方法与路径 | 用途 | 模式 | 已验证示例 |
| --- | --- | --- | --- |
| `GET /api/v1/scenarios` | 场景列表 | 通用 | [requests · 5](../dev-arena-server/requests.http#L43) |
| `GET /api/v1/scenarios/{id}` | 场景公开简介 | 通用 | [requests · 6](../dev-arena-server/requests.http#L47) |
| `GET /api/v1/scenarios/{id}/integration-contract` | 学员应用接入协议 | 通用 | [integration · 1](../dev-arena-server/integration.http#L8) |
| `GET /api/v1/scenarios/study-room/integration-contract/openapi` | 学员应用 OpenAPI（YAML） | 通用 | [补充读取](../scripts/backend-audit/examples.mjs#L137) |
| `GET /api/v1/scenarios/study-room/acceptance-cases` | 自习室验收用例 | 通用 | [acceptance · 1](../dev-arena-server/acceptance.http#L7) |
| `POST /api/v1/chat` | 同步采访 | 通用 | [requests · 1](../dev-arena-server/requests.http#L7) |
| `POST /api/v1/chat/stream` | 流式采访（SSE） | 通用 | [requests · 2](../dev-arena-server/requests.http#L17) |

## 项目、会话与采访工作流（10）

[ProjectController](../dev-arena-server/src/main/java/com/devarena/project/controller/ProjectController.java) · [ConversationController](../dev-arena-server/src/main/java/com/devarena/conversation/controller/ConversationController.java) · [WorkflowController](../dev-arena-server/src/main/java/com/devarena/orchestration/controller/WorkflowController.java)

| 方法与路径 | 用途 | 模式 | 已验证示例 |
| --- | --- | --- | --- |
| `GET /api/v1/projects` | 按 `status`、`q` 和 `scenarioId` 分页查练习 | MySQL | [projects · 7](../dev-arena-server/projects.http#L59) |
| `GET /api/v1/projects/{projectId}` | 项目详情 | MySQL | [projects · 8](../dev-arena-server/projects.http#L62) |
| `PATCH /api/v1/projects/{projectId}` | 改名、归档或恢复 | MySQL | [projects · 10](../dev-arena-server/projects.http#L68) |
| `POST /api/v1/projects` | 新建练习 | MySQL | [projects · 1](../dev-arena-server/projects.http#L6) |
| `GET /api/v1/projects/{projectId}/conversations` | 会话列表 | MySQL | [projects · 9](../dev-arena-server/projects.http#L65) |
| `GET /api/v1/projects/{projectId}/conversations/{sessionId}` | 会话详情、最近消息和更早记录 | MySQL | [projects · 16](../dev-arena-server/projects.http#L109)、[17](../dev-arena-server/projects.http#L117) |
| `PATCH /api/v1/projects/{projectId}/conversations/{sessionId}` | 重命名会话 | MySQL | [projects · 15](../dev-arena-server/projects.http#L101) |
| `GET /api/v1/projects/{projectId}/conversations/{sessionId}/messages` | 按序号增量查消息 | MySQL | [projects · 4](../dev-arena-server/projects.http#L43) |
| `POST /api/v1/projects/{projectId}/conversations` | 新建会话 | MySQL | [projects · 2](../dev-arena-server/projects.http#L20) |
| `POST /api/v1/workflows/interview` | 联合采访与需求提取 | MySQL | [agents · 4](../dev-arena-server/agents.http#L15) |

## 需求与变更（18）

[RequirementController](../dev-arena-server/src/main/java/com/devarena/requirement/controller/RequirementController.java) · [ChangeRequestController](../dev-arena-server/src/main/java/com/devarena/requirement/controller/ChangeRequestController.java)

| 方法与路径 | 用途 | 模式 | 已验证示例 |
| --- | --- | --- | --- |
| `POST /api/v1/projects/{projectId}/requirements/ask` | 带来源的需求问答 | MySQL | [tools · 4](../dev-arena-server/tools.http#L31) |
| `POST /api/v1/projects/{projectId}/requirements/extract` | 按会话增量提取 | MySQL | [requirements · 5](../dev-arena-server/requirements.http#L44) |
| `GET /api/v1/projects/{projectId}/requirements` | 按状态查需求 | MySQL | [requirements · 6](../dev-arena-server/requirements.http#L52) |
| `GET /api/v1/projects/{projectId}/requirements/summary` | 统计需求与当前会话的提取进度 | MySQL | [requirements · 11](../dev-arena-server/requirements.http#L89) |
| `GET /api/v1/projects/{projectId}/requirements/{id}` | 需求及来源 | MySQL | [requirements · 7](../dev-arena-server/requirements.http#L61) |
| `GET /api/v1/projects/{projectId}/requirements/document` | 生效需求清单（Markdown） | MySQL | [change-requests · 4](../dev-arena-server/change-requests.http#L52) |
| `GET /api/v1/projects/{projectId}/requirements/{id}/changes` | 版本历史 | MySQL | [review · 9](../dev-arena-server/review.http#L112) |
| `GET /api/v1/projects/{projectId}/requirements/{id}/changes/{version}` | 版本快照 | MySQL | [change-requests · 12](../dev-arena-server/change-requests.http#L138) |
| `GET /api/v1/projects/{projectId}/requirements/{id}/changes/compare` | 比较两版 | MySQL | [change-requests · 11](../dev-arena-server/change-requests.http#L131) |
| `PATCH /api/v1/projects/{projectId}/requirements/{id}` | 改草稿 | MySQL | [review · 5](../dev-arena-server/review.http#L66) |
| `POST /api/v1/projects/{projectId}/requirements/{id}/confirm` | 确认 | MySQL | [review · 7](../dev-arena-server/review.http#L95) |
| `POST /api/v1/projects/{projectId}/requirements/{id}/reject` | 驳回 | MySQL | [review · 3](../dev-arena-server/review.http#L37) |
| `POST /api/v1/projects/{projectId}/requirements/{id}/reopen` | 重新打开 | MySQL | [review · 4](../dev-arena-server/review.http#L51) |
| `GET /api/v1/projects/{projectId}/change-requests` | 变更列表 | MySQL | [change-requests · 6](../dev-arena-server/change-requests.http#L74) |
| `GET /api/v1/projects/{projectId}/change-requests/{id}` | 变更依据和决定 | MySQL | [change-requests · 13](../dev-arena-server/change-requests.http#L146) |
| `POST /api/v1/projects/{projectId}/change-requests` | 为已确认需求申请变更 | MySQL | [change-requests · 5](../dev-arena-server/change-requests.http#L56) |
| `POST /api/v1/projects/{projectId}/change-requests/{id}/approve` | 批准并生成新版 | MySQL | [change-requests · 10](../dev-arena-server/change-requests.http#L117) |
| `POST /api/v1/projects/{projectId}/change-requests/{id}/reject` | 驳回申请 | MySQL | [change-requests · 7](../dev-arena-server/change-requests.http#L77) |

## 甲方来信（5）

[ClientTaskController](../dev-arena-server/src/main/java/com/devarena/clienttask/ClientTaskController.java) · [接口与状态](client-tasks.md#接口与状态)

| 方法与路径 | 用途 | 模式 | 已验证示例 |
| --- | --- | --- | --- |
| `GET /api/v1/projects/{projectId}/client-tasks` | 按新到旧列出项目来信和任务进度 | MySQL | [acceptance · 14](../dev-arena-server/acceptance.http#L154) |
| `POST /api/v1/projects/{projectId}/client-tasks/{taskId}/conversation` | 创建或复用专属会话 | MySQL | [acceptance · 15](../dev-arena-server/acceptance.http#L165) |
| `POST /api/v1/projects/{projectId}/client-tasks/{taskId}/deliver` | 提交合格报告 `runId` 并试订，`mode` 默认为 `DEMO` | MySQL | [acceptance · 16](../dev-arena-server/acceptance.http#L174) · [返工与重交](../dev-arena-server/src/test/java/com/devarena/ClientTaskIT.java) |
| `GET /api/v1/projects/{projectId}/client-tasks/{taskId}/deliveries` | 按交付次数倒序返回回执，支持 `before`、`limit` | MySQL | [acceptance · 17](../dev-arena-server/acceptance.http#L184) |
| `GET /api/v1/projects/{projectId}/client-tasks/{taskId}/deliveries/{attempt}` | 按项目、来信和交付次数回查一份专项回执 | MySQL | [交付复盘](delivery-review.md#接口与模型边界) |

<a id="回归练习4"></a>

## 回归练习（7）

[RegressionController](../dev-arena-server/src/main/java/com/devarena/clienttask/RegressionController.java) · [执行范围与断线回查](regression-practice.md#接口与断线回查)

| 方法与路径 | 用途 | 模式 | 已验证示例 |
| --- | --- | --- | --- |
| `GET /api/v1/projects/{projectId}/regressions` | 当前规则、接入、返工项、最近练习、风险汇总与执行中的批次编号 | MySQL | [acceptance · 18](../dev-arena-server/acceptance.http#L191) |
| `POST /api/v1/projects/{projectId}/regressions/{taskId}/{check}/run` | 提交练习编号、接入版本、规则来源和返工次数，执行专项检查 | MySQL | [交付与练习](../dev-arena-web/scripts/delivery.mjs) |
| `GET /api/v1/projects/{projectId}/regressions/{taskId}/{check}/runs` | 练习历史，支持 `before`、`limit` | MySQL | [项目集成测试](../dev-arena-server/src/test/java/com/devarena/ClientTaskIT.java) |
| `GET /api/v1/projects/{projectId}/regressions/{taskId}/{check}/runs/{runId}` | 按原练习编号回查，避免重复试订 | MySQL | [断线回查](../dev-arena-web/tests/e2e/regressions.spec.ts) |
| `POST /api/v1/projects/{projectId}/regressions/batches` | 核对整批选题和练习次数，按确认顺序复测 1 至 21 项 | MySQL | [请求格式](regression-batches.md#接口示例) |
| `GET /api/v1/projects/{projectId}/regressions/batches` | 按批次倒序分页，支持 `before`、`limit` | MySQL | [acceptance · 19](../dev-arena-server/acceptance.http#L200) |
| `GET /api/v1/projects/{projectId}/regressions/batches/{batchId}` | 按编号回查进度、已执行题目的清理回执和上次批次结果 | MySQL | [批次回查与对比](../dev-arena-web/tests/e2e/regression-batches.spec.ts) |

## Agent、执行记录与评测（12）

[AgentController](../dev-arena-server/src/main/java/com/devarena/agent/controller/AgentController.java) · [ExecutionController](../dev-arena-server/src/main/java/com/devarena/execution/controller/ExecutionController.java) · [EvaluationController](../dev-arena-server/src/main/java/com/devarena/evaluation/EvaluationController.java)

| 方法与路径 | 用途 | 模式 | 已验证示例 |
| --- | --- | --- | --- |
| `GET /api/v1/agents` | 可用角色 | 通用 | [agents · 1](../dev-arena-server/agents.http#L6) |
| `GET /api/v1/agents/{id}` | 角色能力 | 通用 | [agents · 2](../dev-arena-server/agents.http#L9) |
| `GET /api/v1/agents/{id}/tools` | 只读工具清单 | 通用 | [tools · 1](../dev-arena-server/tools.http#L6) |
| `GET /api/v1/executions` | 执行记录 | 内存 | [补充读取](../scripts/backend-audit/examples.mjs#L137) |
| `GET /api/v1/projects/{projectId}/executions` | 执行记录 | MySQL | [executions · 7](../dev-arena-server/executions.http#L67) |
| `GET /api/v1/executions/{executionId}` | 执行步骤和调用 | 内存 | [补充读取](../scripts/backend-audit/examples.mjs#L137) |
| `GET /api/v1/projects/{projectId}/executions/{executionId}` | 执行步骤和调用 | MySQL | [executions · 2](../dev-arena-server/executions.http#L24) |
| `GET /api/v1/executions/summary` | 执行统计 | 内存 | [补充读取](../scripts/backend-audit/examples.mjs#L137) |
| `GET /api/v1/projects/{projectId}/executions/summary` | 执行统计 | MySQL | [executions · 9](../dev-arena-server/executions.http#L73) |
| `GET /api/v1/executions/limits` | 服务端执行预算 | 通用 | [budgets · 1](../dev-arena-server/budgets.http#L6) |
| `GET /api/v1/evaluations/cases` | 评测目录 | 通用 | [evaluations · 1](../dev-arena-server/evaluations.http#L6) |
| `POST /api/v1/evaluations/run` | 执行 Agent 评测 | 通用 | [evaluations · 2](../dev-arena-server/evaluations.http#L14) |

## 学员应用与验收（17）

[IntegrationController](../dev-arena-server/src/main/java/com/devarena/integration/controller/IntegrationController.java) · [StudyRoomController](../dev-arena-server/src/main/java/com/devarena/integration/controller/StudyRoomController.java) · [AcceptanceController](../dev-arena-server/src/main/java/com/devarena/acceptance/AcceptanceController.java) · [CoverageController](../dev-arena-server/src/main/java/com/devarena/acceptance/CoverageController.java)

| 方法与路径 | 用途 | 模式 | 已验证示例 |
| --- | --- | --- | --- |
| `GET /api/v1/projects/{projectId}/integration` | 接入快照 | MySQL | [integration · 3](../dev-arena-server/integration.http#L31) |
| `PUT /api/v1/projects/{projectId}/integration` | 绑定或更新地址 | MySQL | [integration · 4](../dev-arena-server/integration.http#L39) |
| `POST /api/v1/projects/{projectId}/integration/check` | 检查清单 | MySQL | [integration · 5](../dev-arena-server/integration.http#L53) |
| `DELETE /api/v1/projects/{projectId}/integration` | 解除绑定 | MySQL | [integration · 7](../dev-arena-server/integration.http#L77) |
| `GET /api/v1/projects/{projectId}/integration/study-room/seats/available` | 可用座位 | MySQL | [study-room · 4](../dev-arena-server/study-room.http#L50) |
| `POST /api/v1/projects/{projectId}/integration/study-room/reservations` | 预约及幂等重放 | MySQL | [study-room · 6](../dev-arena-server/study-room.http#L77) |
| `GET /api/v1/projects/{projectId}/integration/study-room/reservations/{reservationId}` | 查预约 | MySQL | [study-room · 7](../dev-arena-server/study-room.http#L94) |
| `POST /api/v1/projects/{projectId}/integration/study-room/reservations/{reservationId}/cancel` | 取消预约 | MySQL | [study-room · 10](../dev-arena-server/study-room.http#L126) |
| `GET /api/v1/projects/{projectId}/acceptance/plan` | 读取当前项目的预约上限、审批来源和用例预期 | MySQL | [acceptance · 13](../dev-arena-server/acceptance.http#L142) |
| `POST /api/v1/projects/{projectId}/acceptance/run` | 执行验收，可用 `ruleChangeId` 核对预览时的规则 | MySQL | [acceptance · 5](../dev-arena-server/acceptance.http#L55) |
| `GET /api/v1/projects/{projectId}/acceptance/runs` | 验收历史 | MySQL | [acceptance · 9](../dev-arena-server/acceptance.http#L104) |
| `GET /api/v1/projects/{projectId}/acceptance/runs/{runId}` | 验收报告 | MySQL | [acceptance · 10](../dev-arena-server/acceptance.http#L113) |
| `GET /api/v1/projects/{projectId}/acceptance/runs/compare` | 比较验收结果 | MySQL | [acceptance · 11](../dev-arena-server/acceptance.http#L121) |
| `GET /api/v1/projects/{projectId}/acceptance/coverage` | 当前需求覆盖 | MySQL | [coverage · 8](../dev-arena-server/coverage.http#L94) |
| `GET /api/v1/projects/{projectId}/acceptance/runs/{runId}/coverage` | 验收当时的覆盖快照 | MySQL | [coverage · 15](../dev-arena-server/coverage.http#L171) |
| `GET /api/v1/projects/{projectId}/requirements/{requirementId}/acceptance-cases` | 用例关联与建议 | MySQL | [coverage · 6](../dev-arena-server/coverage.http#L68) |
| `PUT /api/v1/projects/{projectId}/requirements/{requirementId}/acceptance-cases` | 替换用例关联 | MySQL | [coverage · 7](../dev-arena-server/coverage.http#L78) |

## 故障演练（8）

[IncidentController](../dev-arena-server/src/main/java/com/devarena/incident/IncidentController.java) · [IncidentPreflightController](../dev-arena-server/src/main/java/com/devarena/incident/IncidentPreflightController.java) · [IncidentRunController](../dev-arena-server/src/main/java/com/devarena/incident/IncidentRunController.java) · [IncidentReviewController](../dev-arena-server/src/main/java/com/devarena/incident/IncidentReviewController.java)

| 方法与路径 | 用途 | 模式 | 已验证示例 |
| --- | --- | --- | --- |
| `GET /api/v1/scenarios/{scenarioId}/incidents` | 演练题目 | 通用 | [incidents · 1](../dev-arena-server/incidents.http#L8) |
| `GET /api/v1/scenarios/{scenarioId}/incidents/{incidentId}` | 学员题面 | 通用 | [incidents · 2](../dev-arena-server/incidents.http#L22) |
| `GET /api/v1/projects/{projectId}/incidents/preflight` | 检查演练前置条件 | MySQL | [incident-run · 5](../dev-arena-server/incident-run.http#L53) |
| `POST /api/v1/projects/{projectId}/incidents/{incidentId}/run` | 按基线执行一题 | MySQL | [incident-run · 6](../dev-arena-server/incident-run.http#L66) |
| `GET /api/v1/projects/{projectId}/incidents/runs` | 演练历史 | MySQL | [incident-run · 8](../dev-arena-server/incident-run.http#L101) |
| `GET /api/v1/projects/{projectId}/incidents/runs/{runId}` | 单题报告 | MySQL | [incident-run · 9](../dev-arena-server/incident-run.http#L109) |
| `GET /api/v1/projects/{projectId}/incidents/review` | 当前复盘，或用 `asOfRunId` 指定截止演练编号 | MySQL | [incident-review · 11](../dev-arena-server/incident-review.http#L137) |
| `GET /api/v1/projects/{projectId}/incidents/review/document` | 导出 UTF-8 Markdown，同样支持 `asOfRunId` | MySQL | [incident-review · 15](../dev-arena-server/incident-review.http#L177) |

## 复盘、评分与评审报告（10）

[ProjectReviewController](../dev-arena-server/src/main/java/com/devarena/review/ProjectReviewController.java) · [ScoringRulesController](../dev-arena-server/src/main/java/com/devarena/scoring/ScoringRulesController.java) · [ProjectScoreController](../dev-arena-server/src/main/java/com/devarena/scoring/ProjectScoreController.java) · [ProjectFeedbackController](../dev-arena-server/src/main/java/com/devarena/review/ProjectFeedbackController.java) · [ProjectReportController](../dev-arena-server/src/main/java/com/devarena/review/ProjectReportController.java)

| 方法与路径 | 用途 | 模式 | 已验证示例 |
| --- | --- | --- | --- |
| `GET /api/v1/projects/{projectId}/review` | 项目概览与自习室交付表现 | MySQL | [project-review · 2](../dev-arena-server/project-review.http#L24) |
| `GET /api/v1/projects/{projectId}/review/events` | 事件时间线，含来信与甲方交付 | MySQL | [project-review · 18](../dev-arena-server/project-review.http#L196) |
| `GET /api/v1/scoring/rules` | 评分规则 | 通用 | [project-score · 1](../dev-arena-server/project-score.http#L10) |
| `GET /api/v1/projects/{projectId}/review/score` | 当前得分或待评区间 | MySQL | [project-score · 3](../dev-arena-server/project-score.http#L35) |
| `POST /api/v1/projects/{projectId}/review/feedback` | 生成评语及交付练习，成功时保存报告 | MySQL | [project-feedback · 7](../dev-arena-server/project-feedback.http#L70) |
| `GET /api/v1/projects/{projectId}/review/reports` | 评审历史 | MySQL | [project-reports · 8](../dev-arena-server/project-reports.http#L94) |
| `GET /api/v1/projects/{projectId}/review/reports/{reportId}` | 指定评审报告 | MySQL | [project-reports · 12](../dev-arena-server/project-reports.http#L136) |
| `GET /api/v1/projects/{projectId}/review/reports/latest` | 最近一份评审报告 | MySQL | [project-reports · 10](../dev-arena-server/project-reports.http#L116) |
| `GET /api/v1/projects/{projectId}/review/reports/compare` | 比较两次评审 | MySQL | [project-report-comparison · 5](../dev-arena-server/project-report-comparison.http#L62) |
| `GET /api/v1/projects/{projectId}/review/reports/compare/document` | 导出进步分析（Markdown） | MySQL | [project-report-comparison · 13](../dev-arena-server/project-report-comparison.http#L165) |

## 学员应用专用回调（1）

[MockNotificationController](../dev-arena-server/src/main/java/com/devarena/integration/controller/MockNotificationController.java)

| 方法与路径 | 用途 | 模式 | 已验证示例 |
| --- | --- | --- | --- |
| `POST /dev-arena/v1/mock/notifications` | 接收学员应用模拟通知（间接） | MySQL | [notification-delay · 6](../dev-arena-server/notification-delay.http#L68) |
