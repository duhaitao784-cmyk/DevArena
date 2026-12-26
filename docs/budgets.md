# Agent 执行预算

一次需求问答可能要反复调用模型。比如“请查‘预约’的版本历史”需要先搜索匹配的需求，再查版本，最后整理回答。若已知需求编号，直接问“请查需求 12 的版本历史”可以省下一次搜索和一次模型调用。

DevArena 给每个发起 Agent 执行的训练请求分配独立预算。联合采访的甲方和分析员共用这份预算，需求问答中的所有轮次也共用一份。下一次请求会重新分配额度，同一会话也一样。[自动评测](evaluations.md)按用例分配独立预算，每条用例只能收紧服务端限制。当前没有按账号、项目或日期累计扣减的额度。

## 先在 IDEA 试一次

1. 按[数据库指南](database.md)启动 MySQL，重新加载 Maven 工程。运行 `DevArenaApplication`，临时在 **Program arguments** 中填写 `--spring.profiles.active=demo,mysql --devarena.execution.max-model-calls=2`。这样可以离线验证，不会改动本机 `.env`。
2. 按顺序执行 [budgets.http](../dev-arena-server/budgets.http)。第 1 步确认 `maxModelCalls` 为 2，第 2 步创建自习室项目并生成一条草稿。
3. 第 3 步按关键词查版本历史，预期收到 HTTP 429 和 `MODEL_CALL_LIMIT`。第 4 步查看详情，第一轮模型选择搜索工具，第二轮模型要求查版本。再做一次查询后，将没有额度让模型读取结果，所以第二个工具没有执行。
4. 第 5 步改用草稿编号，直接查询版本。第 6 步会看到 `SUCCEEDED`、`modelCalls=2` 和 `toolCalls=1`。第 7 步查看汇总，第 8 步核对采访历史仍只有一问一答。
5. 移除 `--devarena.execution.max-model-calls=2` 后重启，保留 `demo,mysql` 再运行整组示例。使用默认预算时，第 3 步也会成功。每轮示例都会创建一个新练习。

| 演示问题 | 模型调用上限 | 实际模型调用 | 实际工具调用 | 结果 |
| --- | ---: | ---: | ---: | --- |
| 按关键词查历史 | 2 | 2 | 1 | `MODEL_CALL_LIMIT` |
| 按编号查历史 | 2 | 2 | 1 | 成功 |
| 按关键词查历史 | 5 | 3 | 2 | 成功 |

真实模型会自行选择工具，执行次数可能不同。本地演示也经过 Spring AI，按调用次数计数。演示模式的草稿提取使用本地规则，不消耗模型调用次数。

## 查看和调整限制

`GET /api/v1/executions/limits` 只返回当前服务端的五个配置值，内存模式和 MySQL 模式都可用。查询不会调用模型，也不会新增执行记录。下面是默认响应。

```json
{
  "maxModelCalls": 5,
  "maxToolCalls": 4,
  "maxTotalTokens": 32768,
  "maxOutputTokens": 4096,
  "timeoutMs": 90000
}
```

按需从 [.env.example](../dev-arena-server/.env.example) 复制要调整的行到 `dev-arena-server/.env`，重启后查询接口确认。已有密钥和数据库配置可以保留。请求体不能修改服务端预算。

| .env 变量 | 默认值 | 有效值和适用范围 |
| --- | ---: | --- |
| `DEVARENA_MAX_MODEL_CALLS` | 5 | 正整数。按本次执行发起的 Spring AI 调用计数，流式回复计一次 |
| `DEVARENA_MAX_TOOL_CALLS` | 4 | 0 到 4。设为 0 时需求问答不会把问题发给模型。聊天和提取无需查询工具 |
| `DEVARENA_MAX_TOTAL_TOKENS` | 32768 | 正整数。累计本次执行中模型已报告的输入和输出总量 |
| `DEVARENA_MAX_OUTPUT_TOKENS` | 4096 | 正整数。每轮生成的输出上限，还会受剩余总量限制 |
| `DEVARENA_EXECUTION_TIMEOUT_MS` | 90000 | 1 到 119999 毫秒。小于默认 120 秒的 MVC 异步请求超时 |

无效配置会阻止启动。若修改后数值未变化，检查 IDEA 的程序参数、环境变量和活动 Profile 是否覆盖了 `.env`。本地配置的读取顺序见 [application.yml](../dev-arena-server/src/main/resources/application.yml)。

## 什么时候会停止

- 需求问答要求给出工具查询依据，完成一次问答至少需要**两次模型调用和一次工具调用**。额度低于这个最低要求时，后端直接拒绝。模型同时请求多个工具时，先检查整组数量以及下一轮模型调用额度，超限则整组都不执行。此前已执行的调用照常计数。
- 每次请求的**输出上限**取单次输出上限和已知剩余额度中的较小值。DeepSeek 使用 `max_tokens`，OpenAI 使用 `max_completion_tokens`。例如总量限制为 32、单次输出限制为 20，第一轮上报 15 个 Token 后，第二轮允许的输出上限为 17。
- 同一次执行的所有步骤共用一个**截止时间**。到期后，后端停止等待阻塞中的模型和只读工具并请求中断，SSE 则取消订阅，持续收到分片也不会重置时间。模型自身的网络超时或 SSE 的 60 秒无内容超时可能更早触发。写入问答和提取结果前再次检查时间，已经开始的数据库提交和执行记录保存可能使 HTTP 总耗时超过配置值。

**累计 Token 预算无法精确限制服务商账单。** 本轮输入和工具结果的实际 Token 数通常要等模型返回后才能知道。若累计值刚好达到上限，当前完整回答仍可使用，不能再开始下一轮模型调用。若累计值已超过上限，执行详情保留真实已报告的数量，超限的结果会被拒绝。流式分片只取最后一次有效累计值。未报告用量的调用仍受调用次数、输出上限和执行时限约束，可比较 `reportedCalls` 和 `modelCalls` 识别缺报。

默认配置关闭了 DeepSeek 和 OpenAI 适配器的自动重试。应用超时、取消或拒绝结果后，服务商仍可能处理已收到的请求并计费。手动重复提交也可能产生新费用。

## 代码如何检查预算

1. [ExecutionMonitor](../dev-arena-server/src/main/java/com/devarena/execution/ExecutionMonitor.java) 为请求创建 [ExecutionTrace](../dev-arena-server/src/main/java/com/devarena/execution/model/ExecutionTrace.java)，其中持有本次执行的 [ExecutionBudget](../dev-arena-server/src/main/java/com/devarena/execution/model/ExecutionBudget.java)。新建角色步骤时传递同一份预算。
2. [AgentActivity](../dev-arena-server/src/main/java/com/devarena/execution/model/AgentActivity.java) 在模型调用前计算本轮的输出限制，检查返回用量及截断信号。[RequirementQuestionAnswerer](../dev-arena-server/src/main/java/com/devarena/agent/requirement/RequirementQuestionAnswerer.java) 在问答开始前检查最低调用次数，在每轮工具查询前核对整组所需的额度。
3. [ChatService](../dev-arena-server/src/main/java/com/devarena/conversation/service/ChatService.java) 和[需求提取服务](../dev-arena-server/src/main/java/com/devarena/requirement/service/RequirementExtractionService.java) 在提交业务结果前再次检查时限。内存模式由 [InMemoryChatStore](../dev-arena-server/src/main/java/com/devarena/conversation/service/InMemoryChatStore.java) 通过 Spring AI 的会话服务一次追加完整问答。

## 对照执行详情排查问题

使用响应头 `X-Execution-Id` 按[执行记录指南](executions.md)查询详情。`limits` 是执行开始时的预算快照，`execution` 是实际统计，`steps` 可定位出错的角色和调用。旧版记录没有快照，显示为 `null`。被提前拦下的调用没有实际发生，不会增加调用次数。

| 错误码 | 同步请求状态 | 建议 |
| --- | --- | --- |
| `MODEL_CALL_LIMIT` | 429 | 缩小查询范围，查版本时直接提供需求编号 |
| `TOOL_CALL_LIMIT` | 502 | 沿用工具调用接口的错误码。检查是否关闭了工具，或本轮要求的工具数超过剩余额度 |
| `TOKEN_BUDGET_EXCEEDED` | 429 | 缩短问题、减少上下文或缩小查询范围，核对各轮已上报用量 |
| `OUTPUT_TOKEN_LIMIT` | 429 | 模型上报截断或输出超过上限。请缩小任务、缩短上下文，必要时调整输出上限 |
| `EXECUTION_TIMEOUT` | 504 | 检查最慢的模型或工具调用，核对有效时限。模型自身超时使用 `MODEL_TIMEOUT` |

流式请求建立连接后，失败通过 `error` 事件返回，不再发送 `done`。收到错误后应将之前的文本视为不完整。超时、超限或被截断的回答不会进入后续会话。

若联合采访已经保存甲方问答，分析阶段才超限，接口仍会返回 HTTP 200，`analysisStatus` 为 `FAILED`，错误码在 `analysisError.code` 中。整次执行标为 `PARTIAL`，提取进度不前移。可按[采访指南](agents.md)单独重试需求提取，避免重复提交采访。
