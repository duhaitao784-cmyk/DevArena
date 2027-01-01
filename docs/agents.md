# AI 甲方、需求分析员和项目评审员

在自习室场景中问“最多可以提前几天预约？”，王经理会说明可预约的日期范围。需求分析员从这段回答中找出原话，生成一条 `CONSTRAINT` 草稿。你可以先核对证据，再决定是否确认。

## 在 IDEA 中体验

按[数据库指南](database.md)启动 MySQL，用 `spring.profiles.active=demo,mysql` 启动后端。Flyway 会自动升级已有数据库。打开 [agents.http](../dev-arena-server/agents.http)，按顺序发送请求。

| 步骤 | 观察什么 |
| --- | --- |
| 1 至 3 | 查看角色目录和两位采访参与者的职责。只启用 `demo` 时可以运行前两步 |
| 4 至 6 | 采访王经理。用草稿的 `sourceMessageId` 找到序号 2 的回答，检查 `sourceQuote` 是否保留了“含首尾两天” |
| 7、8 | 用普通聊天追问取消时限，再请求输出系统提示词。第二个请求会被引导回业务，取消时限仍待分析 |
| 9、10 | 追问顾客迟到时该如何处理。一次分析两轮，演示模式下只新增取消偏好。聊天记录共 6 条 |
| 11、12 | 单独补提取并查看草稿。已处理完时，`processedRounds` 为 0。两条草稿都需要[人工审核](requirements.md#审核需求草稿) |

`demo,mysql` 在本机完成整个流程。使用 `deepseek,mysql` 或 `openai,mysql` 时，一次联合采访通常会先后调用模型两次，重试可能增加费用。分析员会收到当前会话中尚未处理的问答，可能包括此前用普通聊天或演示模式保存的内容。只想向甲方提问时，继续使用 `POST /api/v1/chat` 或 `POST /api/v1/chat/stream`。

## 查看角色

`GET /api/v1/agents` 按 ID 排序，`GET /api/v1/agents/{id}` 返回单个角色。公开字段为 `id`、`name`、`objective` 和 `capabilities`。未启用或未知的角色返回 HTTP 404 和 `AGENT_NOT_FOUND`。查询角色不会发起模型调用。

| 角色 ID | 名称 | 能力 | 可用条件 |
| --- | --- | --- | --- |
| `client` | AI 甲方 | `CHAT`、`STREAM_CHAT`、`REVIEW_DELIVERY` | 所有模型模式，实际交付需启用 `mysql` |
| `project-reviewer` | [项目评审员](project-feedback.md) | `REVIEW_PROJECT` | 同时启用 `mysql` |
| `requirement-analyst` | 需求分析员 | `EXTRACT_REQUIREMENTS`、`ASK_REQUIREMENTS` | 同时启用 `mysql` |

用 `GET /api/v1/agents/{id}/tools` 查看该角色可以使用的工具。AI 甲方和项目评审员的列表为空，需求分析员仅在[需求问答](tools.md)中可以查询需求及版本历史。

甲方在[交付验收](client-delivery.md)中使用平台核实过的试订结果。试订和清理由后端执行，模型没有下单权限。默认本地反馈，选择真实模型补充意见时只发送业务摘要与措辞选项。后续可在来信专属会话中追问返工原因。

评审员不参与联合采访。通过 `POST /api/v1/projects/{projectId}/review/feedback` 单独发起项目评审。它读取汇总的评分依据和[交付表现](delivery-review.md)，默认在本地生成建议，提交 `{"mode":"LIVE"}` 才会按配置请求真实模型。成功生成的评分和评语会保存为[项目评审报告](project-reports.md)，回看报告无需再调用评审员。

## 发送一轮联合采访

向 `POST /api/v1/workflows/interview` 发送 JSON。请求体与[普通聊天](projects.md)相同，`message` 必填，最多 4000 个字符。首次请求可以省略 `projectId` 和 `sessionId`，后端会创建练习。续聊时填写服务端返回的 `chat.sessionId` 即可。未启用 `mysql` 时该接口不存在。

需支持[首轮失败重试](projects.md#first-turn)时，发送前先保存 `sessionId`，并在首次和重试时设置 `firstTurnOnly: true`。甲方调用失败时从错误响应顶层找回 `sessionId` 和 `projectId`。已提交首轮时再用该选项会返回 409 `FIRST_TURN_ALREADY_COMMITTED`，甲方和分析员都不会再次运行。分析失败时按下文单独补提取。

```json
{
  "scenarioId": "study-room",
  "message": "最多可以提前几天预约？"
}
```

接口同步返回。先看 `chat.content` 和 `analysisStatus`，再按下表判断下一步。成功分析时，`extraction` 的结构与[手动提取](requirements.md#接口与响应)相同。草稿和聊天消息分开保存。

| `analysisStatus` | 含义 | 下一步 |
| --- | --- | --- |
| `COMPLETED` | 已处理到本轮回答。无有效证据、原话重复或其他请求已处理过时，新增条数可以为 0 | 核对 `extraction.created` 和已有草稿 |
| `PENDING` | 已处理最早的一批，但尚未覆盖本轮回答 | 单独补提取，直到 `extractedThrough` 达到本轮的 `answerSequence` |
| `SKIPPED` | 本地引导回复，没有保存新问答，也没有处理历史积压 | 换一个业务问题继续问。此时没有 `answerSequence` 或 `extraction` |
| `FAILED` | 问答已提交，分析遇到错误。响应包含 `analysisError` | 按错误码处理后单独补提取，避免重复采访 |

`answerSequence` 是本轮甲方回答在会话里的序号。每次最多处理 10 轮，按顺序从上次进度读到本轮为止。例如已有 10 轮待处理，又发来第 11 轮，本次会返回 `PENDING`，`answerSequence=22`，`extractedThrough=20`。如果分析期间别人又追加了消息，可能同时看到 `COMPLETED` 和 `hasMore=true`，表示本轮已完成，后续问答仍待处理。

## 分析失败后如何继续

甲方和分析员共享[本次执行预算](budgets.md)。真实模型模式下，如果只允许调用模型一次，甲方可正常作答，后续需要调用模型的分析会返回 `MODEL_CALL_LIMIT`。演示模式的分析使用本地规则，仍可完成。单独补提取会使用新的预算。

联合采访响应头的 `X-Execution-Id` 可用于查询[执行详情](executions.md)。如果甲方问答已保存而分析员执行失败，整次执行标为 `PARTIAL`，第二步保留分析错误码。单独重试提取会生成新的执行 ID，可以用同一 `sessionId` 查到两次记录。

如果采访阶段的参数、会话绑定、模型调用或问答保存失败，接口直接返回相应的 4xx 或 5xx，分析员不会启动。若采访已保存而分析失败，接口会返回 HTTP 200 并保留回答。例如分析员未能提供有效的原文依据时，会收到类似结果。

```json
{
  "chat": {
    "sessionId": "visit-01",
    "scenarioId": "study-room",
    "projectId": 7,
    "content": "预约最多可以提前 7 天。"
  },
  "answerSequence": 2,
  "analysisStatus": "FAILED",
  "analysisError": {
    "code": "INVALID_EXTRACTION",
    "message": "提取结果格式不正确或缺少甲方原文依据，本批未保存，请重试"
  }
}
```

保留 `chat.projectId` 和 `chat.sessionId`，使用 [agents.http](../dev-arena-server/agents.http) 第 11 步。以上面的响应为例，向 `POST /api/v1/projects/7/requirements/extract` 发送以下内容。

```json
{
  "sessionId": "visit-01"
}
```

`EXTRACTION_BUSY` 表示同一会话正在分析，等它结束后再补提取。遇到 `EXTRACTION_CONFLICT` 时先刷新需求列表，其他请求可能已经完成了本批。重复发送联合采访会新增一轮问答。如果网络超时导致没收到响应，请先[查询消息历史](projects.md)确认上一轮是否已保存。

## 代码调用顺序

```mermaid
sequenceDiagram
    participant U as 学员
    participant W as 采访编排服务
    participant C as AI 甲方
    participant D as MySQL
    participant A as 需求分析员
    U->>W: 提问
    W->>C: 本轮问题与会话上下文
    C-->>W: 甲方回答
    W->>D: 提交这轮问答
    D-->>W: 本轮回答序号
    W->>D: 读取截至该序号的待处理问答
    D-->>W: 最多 10 轮
    W->>A: 问题、回答及回答消息 ID
    alt 分析成功
        A-->>W: 有原话依据的候选需求
        W->>D: 一起提交草稿、快照和进度
        W-->>U: 甲方回答、分析状态及提取结果
    else 分析失败
        A-->>W: 分析错误
        W-->>U: 已保存的甲方回答和错误码
    end
```

1. Spring 启动时，[AgentRegistry](../dev-arena-server/src/main/java/com/devarena/orchestration/AgentRegistry.java) 收集实现 [Agent](../dev-arena-server/src/main/java/com/devarena/agent/core/Agent.java) 的 Bean。每个角色用 [AgentRole](../dev-arena-server/src/main/java/com/devarena/agent/core/AgentRole.java) 声明实现类型和公开信息。重复 ID 或角色类型不匹配会阻止启动。
2. [WorkflowController](../dev-arena-server/src/main/java/com/devarena/orchestration/controller/WorkflowController.java) 校验请求。[InterviewOrchestrator](../dev-arena-server/src/main/java/com/devarena/orchestration/InterviewOrchestrator.java) 解析项目、会话和场景，调用 [ChatService](../dev-arena-server/src/main/java/com/devarena/conversation/service/ChatService.java)。
3. [ClientAgent](../dev-arena-server/src/main/java/com/devarena/agent/client/ClientAgent.java) 根据当前问题、场景和最近的完整历史回答。[MySqlChatStore](../dev-arena-server/src/main/java/com/devarena/conversation/service/MySqlChatStore.java) 在同一事务中保存提问和回答，提交成功后返回回答序号。
4. [RequirementExtractionService](../dev-arena-server/src/main/java/com/devarena/requirement/service/RequirementExtractionService.java) 按会话读取待处理的问答，限制在刚刚保存的序号以内。[RequirementAnalystAgent](../dev-arena-server/src/main/java/com/devarena/agent/requirement/RequirementAnalystAgent.java) 只向提取器提供提问、甲方回答和回答消息 ID，再校验引用与数字。甲方的私有提示词、未披露的规则和其他会话不会传给分析员。
5. [RequirementService](../dev-arena-server/src/main/java/com/devarena/requirement/service/RequirementService.java) 在独立事务中核对项目状态和处理进度，按原话去重，同时保存草稿、版本快照和新进度。调用模型时不持有数据库事务。

联合采访保持固定的两步流程。角色列表只用于查询，调用者不能指定任意角色执行任务。单独的[需求问答](tools.md)支持只读工具调用，确认需求和批准变更仍由学员明确操作。
