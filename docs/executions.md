# 追踪一次 Agent 执行

向需求分析员提问后，想知道为什么一次问答调用了三次模型，可以从响应头复制 `X-Execution-Id`。用这个 ID 查详情，就能按顺序看到模型何时选择工具、工具查了多久、模型是否又发起了查询。联合采访的两个角色共用一个 ID。

## 在 IDEA 中核对一次问答

1. 按[数据库指南](database.md)启动 MySQL。运行 `DevArenaApplication` 时可以临时添加程序参数 `--spring.profiles.active=demo,mysql`。Flyway 会自动升级已有数据库，无需修改 `.env`。本示例使用默认预算。
2. 打开 [executions.http](../dev-arena-server/executions.http)，顺序运行第 1 至 4 步。第 1 步新建练习，后续请求会自动读取项目、会话和执行 ID。第 2 步的 `steps` 先是甲方 `client`，再是分析员 `requirement-analyst`。
3. 第 3 步问“请查‘预约’的版本历史”。展开第 4 步响应中的 `steps[0].calls`，按表核对本地演示的结果。

| 顺序 | type | name | 这一步做了什么 |
| --- | --- | --- | --- |
| 1 | MODEL | demo | 选择需求搜索工具 |
| 2 | TOOL | searchRequirements | 查找关键词匹配的需求 |
| 3 | MODEL | demo | 根据匹配结果选择历史查询工具 |
| 4 | TOOL | getRequirementHistory | 查询这条需求的版本 |
| 5 | MODEL | demo | 根据已查到的版本生成回答 |

第 5 至 10 步验证跳过、分页和汇总。此时项目里有 4 次执行，其中 2 次跳过。按会话查会得到 3 次，因为需求问答面向整个项目。第 11 至 13 步用 SSE 追加一轮问答，多段文本只增加 1 次模型调用。使用真实模型时工具选择、调用次数和草稿数量会变化，也可能产生费用。

## 查询执行记录

在两种存储模式下都可以用 `GET /api/v1/executions/limits` 查询当前[执行预算](budgets.md)。单次详情中的 `limits` 是那次执行开始时的快照，修改配置后也会保留原值。V0.4.3 的历史记录没有快照，返回 `null`。

启用 `mysql` 时，以下路径的前缀为 `/api/v1/projects/{projectId}/executions`。关闭 `mysql` 时用 `/api/v1/executions`，可配合普通聊天和流式聊天使用。把后缀拼在前缀后发送 GET 请求。

| 后缀 | 返回内容 |
| --- | --- |
| 无 | 按记录写入顺序从新到旧返回摘要数组，包含 `executionId`、`startedAt`、状态、耗时和调用统计 |
| `/{executionId}` | `execution` 是本次摘要，`limits` 是预算快照，`steps` 是各角色的步骤，每个步骤的 `calls` 按实际顺序列出模型和工具调用 |
| `/summary` | `executionCount`、各状态的数量、累计耗时、模型和工具调用次数、已报告的 Token 用量 |

列表和汇总可以组合使用 `sessionId`、`operation`、`status`，条件之间取交集。列表还支持 `offset` 和 `limit`，默认从 0 开始取 50 条，每次可取 1 至 100 条。汇总计算符合筛选条件的全部记录。下面两条请求分别用于查最近的部分失败和统计一个项目的需求问答。

```http
GET /api/v1/projects/1/executions?operation=INTERVIEW&status=PARTIAL&limit=5
GET /api/v1/projects/1/executions/summary?operation=ASK_REQUIREMENTS
```

| 发起执行的 POST 接口 | operation | 范围 |
| --- | --- | --- |
| `/api/v1/chat` | `CHAT` | 会话 |
| `/api/v1/chat/stream` | `STREAM_CHAT` | 会话 |
| `/api/v1/workflows/interview` | `INTERVIEW` | 会话，最多包含甲方回复与草稿提取两个步骤 |
| `/api/v1/projects/{projectId}/requirements/extract` | `EXTRACT_REQUIREMENTS` | 会话 |
| `/api/v1/projects/{projectId}/requirements/ask` | `ASK_REQUIREMENTS` | 项目，`sessionId` 为空 |
| `/api/v1/projects/{projectId}/client-tasks/{taskId}/deliver` | `REVIEW_DELIVERY` | [甲方补充意见](client-delivery.md)，仅请求真实模型时记录，`sessionId` 为空，无工具调用 |
| `/api/v1/projects/{projectId}/review/feedback` | `REVIEW_PROJECT` | [项目评审](project-feedback.md)，`sessionId` 为空。评审员不调用工具，实际模型调用最多一次 |

查询其他项目的执行 ID 与查询不存在的记录都会得到 `404 EXECUTION_NOT_FOUND`。归档项目仍可查阅。启用 MySQL 后通过无项目路径查询会返回 `400 INVALID_REQUEST`，内存模式访问项目路径会返回 `409 MYSQL_DISABLED`。

## 定位一次失败

先读 `execution.status` 和 `errorCode`，再找到失败的角色步骤。模型正常返回后，后端还要校验草稿、工具参数或引用，所以一个失败步骤也可能包含成功的模型调用。

| 状态 | 含义与处理 |
| --- | --- |
| `SUCCEEDED` | 本次操作成功。联合采访若返回 `analysisStatus=PENDING`，代表本批已处理，仍有积压问答待提取。 |
| `SKIPPED` | 本地规则直接引导回业务话题、没有新的问答可供提取，或项目缺少可评审证据、场景能力或清理确认。 |
| `PARTIAL` | 甲方回答已提交，分析失败。可按[采访指南](agents.md)单独重试提取，不用再次采访。 |
| `FAILED` | 操作失败。检查步骤或调用上的 `MODEL_TIMEOUT`、`TOOL_NOT_ALLOWED` 等错误码。流式失败会收到 SSE 的 `error` 事件。若为 `MODEL_STREAM_INCOMPLETE`，执行、步骤和模型调用均记为失败，已提交的问答保持不变。 |
| `CANCELLED` | 服务端收到流式订阅取消信号。此时可能已经产生模型用量。 |

例如，分析员拿到格式错误的回复时，模型调用本身会显示 `SUCCEEDED`，分析步骤会显示 `FAILED` 和 `INVALID_EXTRACTION`，联合采访整体是 `PARTIAL`。与错误码不同，具体的模型错误正文不写入执行记录。

筛选 `operation=REVIEW_DELIVERY` 可核对模型调用。交付回执中的 `feedback.executionId` 指向本次调用。模型不可用或返回不符合依据的内容时，执行可为 `FAILED`，反馈来源为 `FALLBACK`。最终交付结果请看 `lastDelivery.status`。本地反馈和回查历史不产生模型执行。

查询 `GET /api/v1/projects/{projectId}/executions?operation=REVIEW_PROJECT` 可查看评审记录。`DEMO` 评审成功也标为 `SUCCEEDED`，模型调用次数为零。真实模式下，即使模型正常返回，引用指标或格式有误也会记录 `INVALID_REVIEW_RESPONSE`。评审正文不进入执行记录。它与[评审报告](project-reports.md)分开保存。评审成功保存时，可用同一编号访问 `GET /api/v1/projects/{projectId}/review/reports/{executionId}`。V1.0.3 及以前的执行与跳过的评审没有报告。若错误码为 `PROJECT_REPORT_SAVE_FAILED`，请先保留响应中的 `feedback` 并核对报告编号，避免重复计费。

## 正确理解指标

- `durationMs` 用单调时钟按毫秒计时，短调用可能为 0。执行时间包含步骤、业务校验和读写等开销，步骤时间包含内部调用。请勿把三层耗时相加。汇总是各次执行耗时之和，并发时可能超过实际经过的时间。
- `modelCalls` 统计应用发起的 Spring AI 调用，包括本地演示、失败和取消时已经发起的调用。一次流式生成计一次。两个适配器默认关闭自动重试，如自行启用，SDK 内部重试不会单独计数。演示模式的草稿提取使用本地规则，该步骤为零次模型调用。
- `toolCalls` 统计进入工具回调的次数，包含实际执行后失败的工具。权限、参数或调用次数校验未通过时，工具没有执行，次数不会增加。
- `reportedCalls` 是带有效用量的模型调用数。`inputTokens`、`outputTokens` 和 `totalTokens` 分别累计已上报的输入、输出和总量。流式响应取最后一次有效累计值。没有任何用量时，这三个字段为 `null`，演示模式就是这种情况。若 `reportedCalls < modelCalls`，只能看到部分用量。实际费用请以服务商账单为准。
- 流式回答是否完整和用量是否已上报分别判断。失败时仍保留已上报的有效用量。Spring AI 的 OpenAI 适配器可能在用量缺失时补三个零，流式对话将这种值视为未上报，并保留此前的有效累计值。

## 保存范围和实现位置

[ExecutionMonitor](../dev-arena-server/src/main/java/com/devarena/execution/ExecutionMonitor.java) 在入口生成执行 ID。[ExecutionTrace](../dev-arena-server/src/main/java/com/devarena/execution/model/ExecutionTrace.java) 负责组织角色步骤，[AgentActivity](../dev-arena-server/src/main/java/com/devarena/execution/model/AgentActivity.java) 读取 Spring AI 返回的用量，并给本次请求已授权的工具回调计时。响应正文沿用原协议。

- 执行结束后才写入记录。请求校验失败或尚未确认所属项目和会话时，不生成可查记录。SSE 在响应头中提前返回 ID，收到 `done` 或 `error` 后可查询，取消时由后台完成保存。
- MySQL 模式将摘要和步骤一起写入 `agent_execution`，重启后仍可查阅。旧版本的历史消息不会自动补生成执行记录。内存模式只保留本进程最近 100 次执行，重启清空。
- 执行记录保存标识、受控的角色与调用名称、指标和错误码。问题、回复、提示词、工具参数与返回值不会复制到执行表。正常的聊天历史仍按[会话规则](projects.md)保存。
- 记录写入独立于业务提交。若记录写入失败，日志会打印执行 ID 和异常类型，已生成的业务结果仍会返回。进程中断或写入失败可能使记录缺失。当前系统面向本地单用户，项目范围过滤不能替代登录鉴权。
