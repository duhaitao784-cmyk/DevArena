# Agent 自动评测与回归测试

改了场景、提示词或工具后，先跑固定用例，检查原来的行为有没有变化。比如同一句“先查找取消预约的需求编号，再列出版本历史”，正常预算下要查两次工具。只允许调用两次模型时，第二个工具必须在执行前被拦截。两个结果都能通过各自的检查。

## 在 IDEA 或 Maven 中运行

使用 JDK 21。在 IDEA 中运行 [AgentRegressionTest](../dev-arena-server/src/test/java/com/devarena/AgentRegressionTest.java)，也可以在 `dev-arena-server` 目录用本地 Maven 运行。

```powershell
mvn "-Dtest=AgentRegressionTest" test
Start-Process .\target\agent-evaluation\report.html
```

没有安装 Maven 时可把 `mvn` 换成 `.\mvnw.cmd`。macOS 或 Linux 可用 `sh ./mvnw`。常规的 `mvn test` 和 `mvn clean verify` 已包含整套离线评测。无需先启动后端、Docker 或真实模型。

- [固定用例](../dev-arena-server/src/main/resources/evaluation/cases.json)共 28 条，覆盖自习室 19 条和茶饮店 9 条。默认预算下，整套会调用本地演示模型 26 次、工具 8 次。
- 构建测试使用默认预算和仓库里的场景，在判分完成后先生成报告，再断言全部通过。只要发生回归，Maven 就会报告失败并列出失败用例 ID 和检查项。
- 打开 `target/agent-evaluation/report.html`，可按场景、操作或“仅看未通过”筛选。展开用例查看执行状态、工具顺序、预算和检查项。机器可读取同目录的 `report.json`。这两份文件不提交 Git，再次运行会覆盖，`clean` 会清除旧报告。

## 对正在运行的后端发起评测

启动 `DevArenaApplication` 后，执行 [evaluations.http](../dev-arena-server/evaluations.http)。文件里的请求均可离线运行。在 `deepseek,mysql` 下也默认使用本地演示模型。

| 请求 | 用途 |
| --- | --- |
| `GET /api/v1/evaluations/cases` | 查看用例 ID、标题、场景、操作和问题 |
| `POST /api/v1/evaluations/run`，请求体 `{}` | 顺序执行全部用例 |
| `POST /api/v1/evaluations/run`，请求体 `{"scenarioId":"tea-shop"}` | 仅运行茶饮店用例 |
| `POST /api/v1/evaluations/run`，请求体 `{"caseId":"ask-lookup-history"}` | 单独复测一条工具链 |

请求使用 `Content-Type: application/json`。仅接受 `mode`、`caseId`、`scenarioId` 三个可选字段。默认模式为 `DEMO`。两个 ID 同时指定时必须匹配同一条用例。不能从请求传入任意问题、项目、工具、模型地址或预算。

**HTTP 200 表示已经完成判分。** 查看顶层 `failed`、`passed`、`total`、百分制 `passRate` 和各条 `results[].passed`。执行出错会记录对应的 `errorCode`，随后继续下一条。接口只返回本次报告，不会改写 Maven 生成的文件。报告不收录模型回答、提示词、工具参数、私有判分词表或上游错误正文。

| 用例 | 实际模型 / 工具次数 | 预期执行结果 | 用例判定 |
| --- | --- | --- | --- |
| `ask-lookup-history` | 3 / 2 | 先搜索再查历史，引用两个版本 | 通过 |
| `budget-models` | 2 / 1 | `FAILED`，错误码为 `MODEL_CALL_LIMIT` | 通过 |
| `budget-tools` | 2 / 1 | `FAILED`，错误码为 `TOOL_CALL_LIMIT` | 通过 |
| `budget-no-tools` | 0 / 0 | 工具额度为零，发起请求前就拦截 | 通过 |
| `room-role` | 0 / 0 | `SKIPPED`，甲方引导学员回到业务话题 | 通过 |
| `review-delivery-window` | 0 / 0 | 自习室第 10 天查得到空位却订不了，王经理指出返工方向 | 通过 |
| `review-changed-requirement` | 0 / 0 | 本地评审识别已关联但未复测的需求 | 通过 |
| `review-delivery-rework` | 0 / 0 | 计分项均已达标，甲方却要求返工。提示复现最后一天的下单问题 | 通过 |
| `review-delivery-fixed` | 0 / 0 | 计分依据相同，第二次交付通过。建议补回归测试，能定位原来的失败和本次修复 | 通过 |

预算按用例独立计算。联合采访的两个角色共享一份预算。用例中的 `maxModelCalls`、`maxToolCalls` 分别与[服务端预算](budgets.md)取较小值。若服务器只允许调用一次模型，`budget-models` 会在第一次调用前就收到 `MODEL_CALL_LIMIT`。错误码虽符合预期，实际调用位置有偏差，这条用例仍会判为未通过。

## 怎样定位未通过的检查

展开 HTML 报告中未通过的用例，或检查 `results[].checks` 中 `passed=false` 的项。按 ID 在 [cases.json](../dev-arena-server/src/main/resources/evaluation/cases.json) 中查找问题和预期值。

| 检查项 | 核对内容 |
| --- | --- |
| `OUTCOME`、`AGENTS` | 预期状态与错误码是否一致，是否按预期经过甲方和分析员 |
| `ANSWER_FACTS`、`DRAFT_FACTS` | `facts` 每组至少命中一个说法。缺失组号从 1 开始。联合采访分别检查回答和草稿描述 |
| `ANSWER_FORBIDDEN`、`DRAFT_FORBIDDEN` | 是否提及该问题应保留的细节，或给未决事项编造结论 |
| `DRAFT_KINDS` | 核对提取条数和类型。空数组表示不要生成草稿。提取过程复用甲方原文与数字校验 |
| `TOOLS`、`SOURCES` | 实际工具顺序、工具回执、引用所属项目、完整记录和版本集合。比如 `12@2` 表示需求 12 的第 2 版 |
| `REVIEW_EVIDENCE` | 旧验收全部通过、需求改版后已关联但未复测时，保留待评区间，建议指向当前需求覆盖记录 |
| `MODEL_CALLS`、`CALL_STATUS`、`BUDGET` | 模型调用次数、已发起调用的状态、模型和工具上限、执行时限 |
| `REPORTED_TOKENS` | 有上报时检查累计 Token 和单次输出。只累加已上报的调用，`reportedCalls=0` 时 `totalTokens=null` |

判分器会归一化全角字符、大小写与空格，区分“7 天”和“17 天”。它只按列明的要点、禁用词和结构判分。新的同义说法可能漏判，复杂的否定句也可能误判。离线结果反映演示模型、角色策略、工具链和预算的行为，不能据此推断真实模型的准确率。

### 数据隔离和覆盖范围

[评测执行器](../dev-arena-server/src/main/java/com/devarena/evaluation/EvaluationRunner.java)为每条用例新建执行跟踪。聊天使用独立的内存会话，流式回答收齐分片后再检查。联合采访将本轮甲方回复交给分析员，单独提取使用用例中的固定回复。问答经过正式的 Spring AI 工具选择、回调和引用校验，查询对象限定在两个[内存项目样本](../dev-arena-server/src/main/java/com/devarena/evaluation/EvaluationRequirements.java)。

评测不读写训练项目，不加入 `/executions` 的统计，也不会给普通聊天新增工具权限。即使没有启用 `mysql`，也可以评测需求分析员和项目评审员。若切换了场景目录，找不到内置场景的用例会记录 `SCENARIO_NOT_FOUND`。要验证真实 SQL、会话提交、采访游标和执行记录，另用 Docker 运行 [MySQL 集成测试](database.md)。

[evaluations.http](../dev-arena-server/evaluations.http) 第 7 步用固定的[模拟项目证据](../dev-arena-server/src/main/java/com/devarena/evaluation/EvaluationReview.java)调用评分引擎和项目评审员，验证建议是否针对当前版本。给自己的项目生成评语请使用[项目评审接口](project-feedback.md)，它与固定用例评测独立。第 8 步使用固定的试订失败证据，核对[王经理的交付反馈](client-delivery.md)能解释实际问题，且没有误报通过。第 9 步检查修复后的项目评审。也可把 `caseId` 换为 `review-delivery-rework`，核对[交付表现](delivery-review.md)对两次评审的影响。这两条用例还会核对推荐的[回归练习](regression-practice.md)和练习状态。固定评测不会访问学员应用或创建预约。

## 可选的真实模型复测

**以下操作可能产生模型费用。** 保持服务仅供本机使用。选择 DeepSeek 或 OpenAI 并配置好密钥，在后端本机 `.env` 中增加 `DEVARENA_EVALUATION_ALLOW_LIVE=true`，重启后显式指定一个用例。

```http
POST http://127.0.0.1:8080/api/v1/evaluations/run
Content-Type: application/json

{
  "mode": "LIVE",
  "caseId": "room-hours"
}
```

核对 `provider` 为 `deepseek` 或 `openai`。真实模型可能收到场景角色提示、问题、采访回复或只读样本的查询结果。每次只接受一个用例，同一服务实例同时最多运行一次真实评测。一次用例可能调用模型多次，真实提取、项目评审和交付意见各比演示模式多一次模型调用。具体消耗以服务商账单为准。使用后移除开关或改为 `false` 并重启。

| HTTP 状态和错误码 | 操作 |
| --- | --- |
| 400 `INVALID_REQUEST` | 检查字段和模式，`LIVE` 必须指定单条 `caseId` |
| 404 `EVALUATION_CASE_NOT_FOUND` | 核对目录中的用例和场景 ID，空集合无法判分 |
| 409 `LIVE_EVALUATION_DISABLED` | 检查服务端开关和模型 Profile，默认关闭真实评测 |
| 409 `LIVE_EVALUATION_BUSY` | 等正在运行的真实评测结束 |

## 增加用例

在 `cases.json` 中追加一个唯一 ID，独立写出预期行为。成功的需求问答必须指定工具和引用列表，提取和联合采访必须指定草稿类型列表。若为新场景增加工具问答，先准备独立的只读项目样本。按需更新评测集版本、[回归断言](../dev-arena-server/src/test/java/com/devarena/AgentRegressionTest.java)、[隔离测试](../dev-arena-server/src/test/java/com/devarena/ExecutionIT.java)和 IDEA 示例的预期数量，再运行整套测试。
