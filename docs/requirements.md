# 需求提取、原文核对与审核

在自习室采访中，王经理说最多提前 7 天预约，希望顾客提前 30 分钟取消。学员又问“迟到 15 分钟就释放座位，对吗？”王经理表示还没定。核对草稿时，第一条属于约束，第二条要保留协商余地，第三个数字只有学员提到过，不能当作甲方要求。

确认后可以[把自习室需求关联到验收用例](coverage.md)。重新打开后，该条需求暂时移出当前统计。重新确认或批准变更后，新版本需要重新选择用例。旧报告保留验收开始时的关联。

## 快速体验

使用 [Web 工作台](../dev-arena-web/README.md#提取和审核需求)时，在项目中选一段已保存的访谈，点击「需求管理」和「提取需求」。选中草稿后，点击「核对问答」可查看提问、甲方回答和高亮的依据。用 IDEA 直接调用接口时按以下顺序操作。

1. 按[数据库指南](database.md)启动 MySQL 和后端。建议先用 `spring.profiles.active=demo,mysql`，可离线完成以下练习。
2. 在 IDEA 中执行 [requirements.http](../dev-arena-server/requirements.http) 第 1 至 4 个请求，得到一段独立的采访和六条消息。
3. 执行第 5 至 7 个请求，提取草稿、查看列表和详情。根据 `sourceMessageId` 找到第 4 步的原始回答，核对 `sourceQuote`、类型和描述是否符合原意。
4. 重复提取一次，再追加预算问题，执行第 8 至 10 个请求。没有新问答时不会调用模型，下一轮只处理新增内容。
5. 执行[第 11 个请求](../dev-arena-server/requirements.http#L89)查看[需求概览](#需求概览)。在全新项目中按顺序完成演示，预期有 3 条草稿、4 轮已分析问答。
6. 选一条草稿进行[审核](#审核需求草稿)，或独立执行 [review.http](../dev-arena-server/review.http) 的 9 个请求，体验驳回、重新打开、修改、确认和回看历史。

也可以使用已有的[训练项目与会话](projects.md)。调用提取接口时填入同一项目下的会话 ID，不能直接提交一段文本让后端当作已完成的采访。

需要在收到甲方回答时一并查看草稿，可以使用[双角色采访](agents.md)。它和手动提取共用需求分析员、同一段会话的处理进度以及项目内的原话去重规则。如果采访已保存但分析未完成，使用下方的提取接口继续处理即可。

## 接口与响应

| 方法和路径 | 作用 |
| --- | --- |
| `POST /api/v1/projects/{projectId}/requirements/ask` | [向分析员提问](tools.md)，查询本项目的需求、当前生效的约定和历史版本。只新增[执行记录](executions.md)，不改变需求和采访历史 |
| `POST /api/v1/projects/{projectId}/requirements/extract` | 指定一段会话，分析其中最早尚未处理的最多 10 轮完整问答 |
| `GET /api/v1/projects/{projectId}/requirements` | 按需求 ID 倒序列出项目需求，可用 `status` 筛选 `DRAFT`、`CONFIRMED` 或 `REJECTED`。默认 `offset=0`、`limit=50`，每页 1 至 100 条 |
| `GET /api/v1/projects/{projectId}/requirements/summary` | 在同一只读事务中统计项目需求，可选传入 `sessionId` 一并查询该会话的分析进度 |
| `GET /api/v1/projects/{projectId}/requirements/{id}` | 查看指定需求及原文出处 |

提取请求使用 `Content-Type: application/json`。使用聊天接口返回的 `projectId` 填写路径，`sessionId` 放入请求体。

```json
{
  "sessionId": "visit-01"
}
```

下面的示例会话只问过一次提前预约的范围。消息表主键 `sourceMessageId` 与会话内的顺序 `sourceSequenceNo` 含义不同。

```json
{
  "sessionId": "visit-01",
  "processedRounds": 1,
  "extractedThrough": 2,
  "hasMore": false,
  "duplicateCount": 0,
  "createdCount": 1,
  "created": [
    {
      "id": 12,
      "projectId": 7,
      "title": "提前预约范围",
      "description": "顾客可在当天预约，最多提前7天。",
      "kind": "CONSTRAINT",
      "status": "DRAFT",
      "version": 1,
      "sourceMessageId": 83,
      "sourceQuote": "我们规定顾客最多提前7天预约，当天也可以订。",
      "sourceSessionId": "visit-01",
      "sourceSequenceNo": 2,
      "createdAt": "2026-12-26T03:00:00Z",
      "updatedAt": "2026-12-26T03:00:00Z"
    }
  ]
}
```

- `processedRounds` 表示本次处理的轮数，`extractedThrough` 是已处理到的会话内消息序号。若 `hasMore` 为 `true`，再次请求同一接口即可处理下一批。
- `created` 只包含本次新增的草稿。没有新消息、甲方未提出明确要求或全部重复时都可能返回空数组。提取成功但没有草稿时，仍会记录本批进度。
- `duplicateCount` 是同一项目中被跳过的重复引文数。逐字相同的引文只保留首次记录。相同意思的不同说法仍可能产生多条草稿。
- `kind` 区分 `FEATURE` 功能诉求、`CONSTRAINT` 硬性约束、`PREFERENCE` 可协商偏好和 `FACT` 相关经营事实。所有类型初始都是 `DRAFT`，仍需学员复核。

## 需求概览

例如 `GET /api/v1/projects/7/requirements/summary?sessionId=interview-1` 返回以下结构。

```json
{
  "projectId": 7,
  "counts": { "DRAFT": 3, "CONFIRMED": 0, "REJECTED": 0 },
  "batchRounds": 10,
  "session": {
    "sessionId": "interview-1",
    "title": "最多可以提前几天预约？",
    "latestSequence": 8,
    "extractedThrough": 8
  }
}
```

- `counts` 汇总项目内全部会话的当前状态，各状态没有记录时返回 0。省略 `sessionId` 时 `session` 为 `null`。非法会话编号返回 400，不存在或不属于该项目的会话返回 404。项目归档后仍可查询。
- `latestSequence` 是已保存的最新消息序号，`extractedThrough` 是已处理到的序号。空会话的两项均为 0。每轮有一问一答，待分析轮数为 `(latestSequence - extractedThrough) / 2`，本批最多处理 `batchRounds` 轮。任意序号为奇数或进度超过最新序号时，工作台暂停提取，提示核对会话。后端提取时还会检查消息是否连续、角色是否匹配。
- 查询不调用模型，不推进分析进度，也不返回消息列表。提取超时后先读概览和清单。请求仍可能在后端执行，页面不会自动重发。

## 审核需求草稿

先查详情，核对 `sourceQuote`、采访上下文和当前 `version`。假设上例的需求 ID 为 12，所属项目 ID 为 7，以下路径都以 `/api/v1/projects/7/requirements/12` 为起点。

| 操作 | 方法及相对路径 | 状态变化 | 原因 `reason` |
| --- | --- | --- | --- |
| 修改草稿 | `PATCH` 需求本身 | 保持 `DRAFT` | 选填 |
| 确认 | `POST /confirm` | `DRAFT` → `CONFIRMED` | 选填 |
| 驳回 | `POST /reject` | `DRAFT` → `REJECTED` | 必填 |
| 重新打开 | `POST /reopen` | `CONFIRMED` 或 `REJECTED` → `DRAFT` | 必填 |
| 查询变更 | `GET /changes?offset=0&limit=50` | 只读，按版本倒序，每页 1 至 100 条 | 无需请求体 |

四种写操作都要提交**刚刚核对过的版本号**，使用 JSON 正整数。每个字段只能出现一次，需求类型使用 `PREFERENCE` 等名称。成功后返回更新后的完整需求，`version` 自动加一。示例中的两个请求依次将第 1 版草稿改成第 2 版，再确认第 2 版，得到第 3 版。

```http
PATCH /api/v1/projects/7/requirements/12
Content-Type: application/json

{
  "version": 1,
  "description": "顾客可预约当天至第 7 天的座位，含首尾两天。",
  "reason": "明确起止日期是否包含在内。"
}

###
POST /api/v1/projects/7/requirements/12/confirm
Content-Type: application/json

{
  "version": 2
}
```

- 修改时至少实际改变 `title`、`description`、`kind` 中的一项。未提供或为 `null` 的字段保持原值。标题和描述不能为空，分别最多 200 和 1000 个字符。原因最多 500 个字符。
- 确认、驳回、重新打开只接受 `version` 和 `reason`。例如驳回第 1 版时提交 `{"version":1,"reason":"同一条规则在另一轮采访中已记录。"}`。纠正误审时可以写明原因重新打开，再编辑草稿。
- 已确认的需求需要调整业务规则时，可[提交变更申请](change-requests.md)。原版本在协商期间继续生效，批准后才更新。待审期间无法重新打开需求。使用 `GET /api/v1/projects/{projectId}/requirements/document` 可导出已确认清单。
- 审核只表示学员对当前表述的判断。确认一条 `PREFERENCE` 仍然保留可协商的性质。人工修改后请再次核对数字和语义，后端不会自动替你判断改写是否符合甲方原意。
- 甲方原话、来源消息和会话位置始终保留。驳回不会删除记录，重新打开会保留最近的内容。后续提取遇到逐字相同的引文会跳过，已审核的状态不会被覆盖。

### 查看每一版的内容

`GET /api/v1/projects/7/requirements/12/changes` 返回变更数组。每条记录包含 `version`、`changeType`、`reason`、`createdAt` 和对象形式的 `snapshot`。快照保存该次操作完成后的需求详情，可对照相邻两版的描述和类型。项目归档后仍可查看历史。

在同一路径后追加 `/2` 可查第 2 版，追加 `/compare?fromVersion=1&toVersion=3` 可对比第 1 版和第 3 版。通过变更申请生效的版本还会返回 `changeRequestId`，用于查询[变更原因和影响](change-requests.md)。

运行 [review.http](../dev-arena-server/review.http) 后，从最新版本往前看，依次是第 5 版 `CONFIRMED`、第 4 版 `UPDATED`、第 3 版 `REOPENED`、第 2 版 `REJECTED`、第 1 版 `CREATED`。第 6 个请求故意用第 3 版去确认已被修改的草稿，会收到 HTTP 409。它不会留下额外版本。

[需求服务](../dev-arena-server/src/main/java/com/devarena/requirement/service/RequirementService.java) 先锁定项目并检查写入条件，再按项目、需求 ID、当前状态和版本号更新。需求、变更快照和项目更新时间在同一个事务中提交。任一写入失败都会回滚。两个页面同时操作同一版本时，只有先成功提交的一次生效。

## 数据来源与费用

聊天和需求提取是两次独立的操作。使用 `deepseek,mysql` 或 `openai,mysql` 时，点击提取会把这批学员提问、甲方回答和回答的消息 ID 发送给已配置的模型服务，可能产生费用。只有已保存的问答会参与分析。修改、确认、驳回、重新打开和直接用 GET 查询历史都只使用本地数据。通过 `/ask` 提问时，模型会收到问题和工具查到的需求内容。不要在演练中写入密钥、真实客户资料或其他敏感信息。

[AI 提取器](../dev-arena-server/src/main/java/com/devarena/agent/requirement/AiRequirementExtractor.java) 使用[独立提示词](../dev-arena-server/src/main/resources/prompts/requirement-extractor.txt)，不会读取甲方隐藏规则或追加聊天消息。[演示提取器](../dev-arena-server/src/main/java/com/devarena/agent/requirement/DemoRequirementExtractor.java) 只识别内置演示的部分常见句式。两种模式共用同一份提取进度。若要比较两种模式的结果，请分别创建新的练习。

[原文校验](../dev-arena-server/src/main/java/com/devarena/agent/requirement/RequirementEvidence.java)要求引文逐字出现在这批问答对应的甲方消息中，草稿中的阿拉伯数字也须有原文依据。程序仍可能遗漏需求或误解否定、例外和协商条件。请结合前后文核对草稿，特别是金额、时间、范围和是否已达成共识。

## 失败时怎样处理

[提取服务](../dev-arena-server/src/main/java/com/devarena/requirement/service/RequirementExtractionService.java) 在调用模型前检查项目和会话。[需求服务](../dev-arena-server/src/main/java/com/devarena/requirement/service/RequirementService.java) 在模型返回后重新检查项目状态及提取进度，在同一个事务里写入草稿、第一版变更快照和进度。任何一项写入失败都会回滚。项目归档后仍可查看已有草稿。

| 错误码 | 处理方式 |
| --- | --- |
| `INVALID_REQUEST` | 检查 ID、筛选与分页参数、版本号、可编辑字段和必填原因 |
| `PROJECT_NOT_FOUND`、`CONVERSATION_NOT_FOUND`、`REQUIREMENT_NOT_FOUND` | 核对项目及其会话或需求 ID |
| `PROJECT_ARCHIVED`、`PROJECT_SCENARIO_UNAVAILABLE` | 恢复项目或原场景版本后再提取或审核 |
| `REQUIREMENT_VERSION_CONFLICT` | HTTP 409。重新读取最新详情和历史，人工核对变化后再提交，避免自动替换版本号重试 |
| `REQUIREMENT_STATUS_CONFLICT` | HTTP 409。检查当前状态，已确认或驳回的需求须先重新打开 |
| `INCOMPLETE_HISTORY` | 核对会话内的消息序号和发言角色，避免用残缺记录提取 |
| `EXTRACTION_BUSY`、`EXTRACTION_CONFLICT` | 当前会话正在提取或另一进程已保存本批。先查需求列表，再决定是否继续 |
| `INVALID_EXTRACTION` | 模型返回格式有误、引文不符或数字缺乏依据。本批未提交，可以重试 |
| `MODEL_CALL_LIMIT`、`TOKEN_BUDGET_EXCEEDED`、`OUTPUT_TOKEN_LIMIT`、`EXECUTION_TIMEOUT` | 本批未提交。先核对[执行预算](budgets.md)和调用详情，再单独提取 |
| `MODEL_ERROR`、`MODEL_TIMEOUT`、`DATABASE_UNAVAILABLE` | 检查模型或 MySQL 的可用性。重试模型请求可能再次产生费用 |

单个后端会阻止同一会话同时提取。多个后端同时处理同一批问答时，数据库只接受先提交的一份结果，模型服务仍可能收到多次请求。
