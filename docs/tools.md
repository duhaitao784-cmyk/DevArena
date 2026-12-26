# 需求问答与 Spring AI 工具调用

“取消预约需要提前多久？”和“提前 30 分钟这条偏好已经确认了吗？”是两个不同的问题。前一个适合采访甲方，后一个可以问需求分析员。分析员会查询本项目中已保存的需求和版本记录，附上核对答案所需的依据。

## 在 IDEA 中体验

按[数据库指南](database.md)启动 MySQL 和后端。Flyway 会自动升级已有数据库。首次建议使用 `spring.profiles.active=demo,mysql`，打开 [tools.http](../dev-arena-server/tools.http) 顺序执行。下面是本地演示的预期结果。

| 步骤 | 操作 | 预期结果 |
| --- | --- | --- |
| 1、2 | 查看两个角色的工具清单 | AI 甲方没有工具，需求分析员有三个只读工具 |
| 3、4 | 新建练习并问王经理取消预约的时限，再问分析员相关需求的状态 | 查到一条第 1 版草稿，甲方希望提前 30 分钟取消，具体时间可协商 |
| 5、6 | 先问有哪些已确认的需求，核对原话后由学员确认草稿 | 查询时没有生效的约定。确认后形成第 2 版，类型仍为偏好 |
| 7、8 | 继续采访预约日期范围，再问一次有哪些已确认需求 | 只查到已确认的取消偏好。预约日期范围仍处于草稿状态 |
| 9、10 | 分别按需求编号和关键词追溯历史 | 按编号直接查历史，按关键词先找唯一匹配的需求，再查历史 |
| 11 至 13 | 核对版本、会话和项目需求 | 两版取消偏好、两轮采访、一条已确认需求和一条待审草稿 |

演练中的第 3、6、7 步是显式写操作。只想查询已有项目时，可以直接用下面的问答接口。

## 提问和核对答案

向 `POST /api/v1/projects/{projectId}/requirements/ask` 发送 JSON。将路径中的 `{projectId}` 换成实际项目编号。请求体仅接受 `question`，须为 1 至 1000 个字符的非空白文本。每次提问独立处理，项目归档后也可以查询。

```json
{
  "question": "当前有哪些已确认的需求？"
}
```

例如，项目 1 只有需求 1 已被确认时，演示模式会返回类似结果。实际编号和版本随项目而变化。

```json
{
  "projectId": 1,
  "answer": "【本地演示】需求 1「取消预约的提前通知时间」 第 2 版（当前，已确认）我倾向于让顾客至少提前 30 分钟取消，正好到这个时间也可以。具体时长能商量。",
  "sources": [
    {
      "id": 1,
      "version": 2,
      "status": "CONFIRMED",
      "kind": "PREFERENCE",
      "title": "取消预约的提前通知时间",
      "description": "我倾向于让顾客至少提前 30 分钟取消，正好到这个时间也可以。具体时长能商量。",
      "currentVersion": true
    }
  ],
  "toolCalls": [
    {"name": "listConfirmedRequirements", "resultCount": 1, "hasMore": false}
  ]
}
```

- `answer` 是分析员的回答。所有查询都没有结果时，后端会返回固定的未找到提示和空的 `sources`。
- `sources` 包含这次回答引用的需求版本。只有 `currentVersion=true` 且 `status=CONFIRMED` 才表示查询时仍生效。确认一条偏好不会将其改成硬性约束。
- `toolCalls` 按执行顺序列出工具名、返回条数和是否还有下一页。`hasMore=true` 表示该次查询还有记录，不能据此断言结果已覆盖全部需求。

例如，可以用 `GET /api/v1/projects/1/requirements/1/changes/2` 对照第 2 版快照。后端校验引用是否确实来自本次查询，回答对业务含义的理解仍可能有误。重要决定请对照[原文和版本历史](requirements.md#查看每一版的内容)核实。

## 工具和权限

通过 `GET /api/v1/agents/{id}/tools` 查看当前角色的工具名称与说明。未启用 `mysql` 时只有 `client`，其工具清单是空数组。未启用或不存在的角色返回 HTTP 404 和 `AGENT_NOT_FOUND`。

| 需求分析员的工具 | 用途 | 模型可以提供的参数 |
| --- | --- | --- |
| `searchRequirements` | 在标题和描述中查找连续文本，返回各需求的当前版本，包含草稿和已驳回项 | 可选 `keyword`、`offset` |
| `listConfirmedRequirements` | 仅返回当前已确认的需求。未获批的变更申请不改变当前约定 | 可选 `keyword`、`offset` |
| `getRequirementHistory` | 按版本倒序读取一条需求的历史，标明哪些是旧版本 | 必填正整数 `requirementId`，可选 `offset` |

关键词最长 50 个字符，省略时不筛选。前两个工具按需求 ID 倒序返回，`%` 和 `_` 按普通字符查找。每次最多 5 条，`offset` 是跳过的条数，范围为 0 至 1000。项目 ID 来自请求路径，由后端放进 Spring AI 的 `ToolContext`。模型指定其他项目、额外字段或工具名都会被拒绝。查询其他项目的需求编号与查询不存在的编号一样，都不会返回记录。

训练项目只在 `/ask` 入口向分析员提供工具。[自动评测](evaluations.md)中的问答使用相同的只读工具，查询范围限定在内存样本。普通聊天、SSE、采访和草稿提取沿用各自的提示和输入。分析员无法通过这些工具修改需求、确认草稿或批准变更。问答不追加会话消息，也不更新项目时间或提取进度。当前平台用于本地单用户练习，项目过滤不能替代用户身份鉴权。

响应中的 `toolCalls` 给出查询结果条数和是否还有下一页。要核对每个工具的耗时和前后的模型调用，请用响应头 `X-Execution-Id` 查询[执行记录](executions.md)。记录中包含工具名、耗时、状态和错误码，省去问题、参数、回答和工具查询结果。

## 模型、费用和数据范围

按[执行预算指南](budgets.md)查询当前限制。默认一次问答最多调用 5 次模型、4 次工具。如果剩余额度不足以让模型读取工具结果，后端会在查询前停止。按编号查版本可以省去一次模型调用和一次工具查询。

- **本地演示**使用固定规则选择工具。用双引号标出关键词，例如 `帮我查一下“取消”的版本历史。` 匹配多条需求时，请改用 `需求 12 的版本历史` 这样的明确编号。离线模式同样经过 Spring AI 工具执行和真实数据库查询。
- **DeepSeek 和 OpenAI** 使用已配置的模型。一次成功的问答通常需要 2 至 5 次模型请求，包括选择工具、读取结果和生成最终回答。两个适配器默认关闭自动重试。工具查询本身在本机执行。
- **发给模型的内容**包括问答提示词、当前问题、允许的工具定义和本次工具查到的需求业务字段，可能涉及未确认草稿、已驳回内容或历史版本。后端不会附加采访消息、甲方隐藏规则、审核备注或数据库连接信息。请勿在问题或需求中填写敏感信息。

## 从问题到答案

```mermaid
sequenceDiagram
    participant U as 学员
    participant A as 需求分析员
    participant M as 模型
    participant T as Spring AI 工具
    participant D as MySQL
    U->>A: 查询“取消”的版本历史
    A->>M: 当前问题与允许的工具定义
    M-->>A: 搜索需求，关键词为“取消”
    A->>T: 校验参数，绑定当前项目
    T->>D: 按项目和关键词查询
    D-->>T: 匹配的需求
    T-->>A: 查询结果
    A->>M: 回传工具结果
    M-->>A: 按匹配到的需求编号查历史
    A->>T: 校验编号，沿用当前项目
    T->>D: 按项目和需求编号查历史
    D-->>T: 各版业务字段
    T-->>A: 版本列表
    A->>M: 回传工具结果
    M-->>A: 回答与引用的编号和版本
    A-->>U: 校验后返回回答、依据和工具调用记录
```

1. [RequirementController](../dev-arena-server/src/main/java/com/devarena/requirement/controller/RequirementController.java) 校验输入，[RequirementService](../dev-arena-server/src/main/java/com/devarena/requirement/service/RequirementService.java) 确认项目存在，再交给[需求分析员](../dev-arena-server/src/main/java/com/devarena/agent/requirement/RequirementAnalystAgent.java)。
2. [ToolRegistry](../dev-arena-server/src/main/java/com/devarena/tool/core/ToolRegistry.java) 按角色收集带 `@Tool` 注解的方法。[RequirementQuestionAnswerer](../dev-arena-server/src/main/java/com/devarena/agent/requirement/RequirementQuestionAnswerer.java) 使用[独立提示词](../dev-arena-server/src/main/resources/prompts/requirement-question.txt)和模型原有配置，逐轮校验并调用 Spring AI 的 `ToolCallingManager`。每次提问最多执行 4 个工具调用，一个响应中请求的多个工具分别计数。
3. [RequirementTools](../dev-arena-server/src/main/java/com/devarena/tool/requirement/RequirementTools.java) 调用[只读查询](../dev-arena-server/src/main/java/com/devarena/requirement/mapper/RequirementLookupMapper.java)，由后端限定项目和返回字段。调用模型时不持有数据库事务。
4. [RequirementAnswerBuilder](../dev-arena-server/src/main/java/com/devarena/agent/requirement/RequirementAnswerBuilder.java) 从实际工具响应中取回被引用的版本。模型不能直接填入响应里的需求状态、正文和执行记录。

## 失败时怎样处理

| 错误码 | 含义和处理 |
| --- | --- |
| `INVALID_REQUEST` / `PROJECT_NOT_FOUND` | HTTP 400 或 404。检查项目编号、问题长度及字段名。未启用 `mysql` 时整个问答接口不可用 |
| `TOOL_NOT_ALLOWED` / `INVALID_TOOL_ARGUMENTS` | HTTP 502。模型选择了未授权的工具，或给出了错误的参数或调用标识。尝试用更明确的业务问题重新提问 |
| `TOOL_CALL_LIMIT` | HTTP 502。工具额度为 0、已用完或本轮请求的工具过多。整组工具都不会执行 |
| `MODEL_CALL_LIMIT` | HTTP 429。模型调用额度不足。查版本时直接给出需求编号可以省去搜索步骤 |
| `TOKEN_BUDGET_EXCEEDED` / `OUTPUT_TOKEN_LIMIT` | HTTP 429。累计用量超限或模型输出不完整，缩小问题范围后重试 |
| `EXECUTION_TIMEOUT` | HTTP 504。本次执行超时。检查最慢的模型或工具调用 |
| `INVALID_TOOL_ANSWER` | HTTP 502。模型没有查询、回答格式错误或引用了未查到的版本。可重试或直接查阅需求列表和快照 |
| `MODEL_ERROR` / `MODEL_TIMEOUT` | HTTP 502 或 504。检查模型配置、工具调用支持和网络连接 |
| `DATABASE_UNAVAILABLE` / `TOOL_EXECUTION_FAILED` | HTTP 503 或 500。检查 MySQL 和后端状态，恢复后可以直接重试问题 |
