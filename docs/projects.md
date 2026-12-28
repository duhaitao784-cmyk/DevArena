# 训练项目与会话

一次训练项目对应一个场景版本。你可以在同一项目下分别采访甲方的预约流程和取消规则。两段会话共用场景，各自保留上下文。

在[我的项目](../dev-arena-web/README.md#管理训练项目)中创建和查找练习、改名、归档或恢复。打开项目可以在[访谈工作台](../dev-arena-web/README.md#连续访谈)里连续提问、切换会话和回看记录。需要通过 API 操作时，使用下方的参数。

打开[项目复盘与事件时间线](project-review.md)可跨会话查看完整问答、待分析内容、需求版本、变更决定和两类报告。通过[项目评分](project-scoring.md)查看各项得分、待评分值和依据。归档后仍可回查原记录和分数。

准备好学员应用后，可以将它[绑定到训练项目](integration.md)。同一项目下的会话共用一份接入信息，其他项目独立保存各自的绑定和最近检查结果。归档后仍能查看接入快照，恢复项目后才能修改或重新检查。

本功能需要启用 `mysql`，启动方法见[数据库指南](database.md)。首次尝试建议使用 `spring.profiles.active=demo,mysql`，依次运行 [projects.http](../dev-arena-server/projects.http) 的第 1 至 6 个请求。切换到真实模型后，继续旧会话会把之前的相关问答也发给模型服务。

## 三个 ID 怎么用

| 字段 | 含义 | 示例 |
| --- | --- | --- |
| `scenarioId` | YAML 中的场景标识，同一个场景可用于多次练习 | `study-room` |
| `projectId` | 一次练习的数字主键。创建项目响应中的 `id` 即此值 | `7` |
| `sessionId` | 一段采访的唯一标识。区分大小写，重启后保持不变 | `visit-01` |

会话一经绑定就不能改换项目或场景。项目、会话与消息的创建时间和更新时间统一以 UTC 返回。

[双角色采访](agents.md)与普通聊天共用这些标识。首次使用 `POST /api/v1/workflows/interview` 时，从响应的 `chat.projectId` 和 `chat.sessionId` 取回 ID。两种接口可在同一段会话中交替使用，分析员生成的草稿不会进入聊天历史。

## 两种开始方式

**直接聊天。** 在 `POST /api/v1/chat` 中发送以下请求。如果 `visit-01` 从未使用过，后端会自动建立一个名为“自习室预约系统”的项目和第一段会话，并返回 `projectId`。省略 `sessionId` 时生成新的 UUID。

```json
{
  "sessionId": "visit-01",
  "scenarioId": "study-room",
  "message": "现在的预约是怎么登记的？"
}
```

**先建项目。** 在 `POST /api/v1/projects` 中指定项目名和场景。以下示例假设响应中的 `id` 是 `7`。

```json
{
  "name": "第一次需求采访",
  "scenarioId": "study-room"
}
```

向 `POST /api/v1/chat` 发送以下请求会在项目 7 下新建会话。若希望先给会话起名，也可以先调用 `POST /api/v1/projects/7/conversations`，再把响应中的 `sessionId` 一并传给聊天接口。

```json
{
  "projectId": 7,
  "message": "最近有发生过重复预约吗？"
}
```

<a id="first-turn"></a>

## 首轮失败后怎样安全重试

用 `demo,mysql` 启动后端，依次运行 [chat-retry.http](../dev-arena-server/chat-retry.http) 的 8 个请求。第 3 步模拟成功响应丢失，预期返回 409。第 5 步故意把 `sessionId` 拼错，预期返回 400。第 8 步应看到 4 条消息，分别属于首次提问和正常追问。

**发送前保存会话 ID。** 可以用客户端生成的 UUID，也可以用新建会话接口返回的 `sessionId`。发送首轮请求时加上 `firstTurnOnly: true`。普通聊天、流式聊天、联合采访共用这项规则。

```json
{
  "sessionId": "visit-retry-01",
  "firstTurnOnly": true,
  "scenarioId": "study-room",
  "message": "现在的预约是怎么登记的？"
}
```

**收到错误后先判断是否已绑定。** 绑定成功时响应头有 `X-Session-Id`，MySQL 模式还有 `X-Project-Id`。模型失败时，同步接口的错误 JSON 和流式 `error` 的数据会带回这些标识，即使没有收到过 `delta` 也能恢复。下面是一个示例。

```json
{
  "code": "MODEL_ERROR",
  "message": "模型调用失败，请检查模型配置或稍后再试",
  "sessionId": "visit-retry-01",
  "scenarioId": "study-room",
  "projectId": 7
}
```

| 观察到的结果 | 接下来怎么做 |
| --- | --- |
| 首轮模型失败，确认没有提交问答 | 沿用原 `sessionId`，带 `firstTurnOnly: true` 重试。若第一次由后端分配 ID，使用错误响应中的值 |
| 断连或未收到完整响应 | 有项目和会话 ID 时先回查消息。只保留了会话 ID 时，可以带首轮保护重试。没有任何 ID 时先查项目、会话列表，避免盲目重发 |
| `SESSION_BUSY` | 之前的请求可能仍在处理。等待后回查历史 |
| `FIRST_TURN_ALREADY_COMMITTED` | 该会话已有完整问答。读取 `GET /api/v1/projects/{projectId}/conversations/{sessionId}/messages` 核对原文。后端不会重放旧回答，也不会再次调用模型 |
| 联合采访返回 200 且 `analysisStatus=FAILED` 或 `PENDING` | 采访已经成功。按[联合采访指南](agents.md)单独补提取 |
| 本地引导回复，执行为 `SKIPPED` | 没有写入消息。可换一个业务问题，继续使用首轮保护 |

**后续追问**　保留同一 `sessionId`，省略 `firstTurnOnly` 或传 `false`。即使问题相同，也可以主动再问一轮。只有首轮受此选项保护。服务器不会按消息内容去重，两次都省略会话 ID 仍会新建两段会话。

**输入要求**　参数只放在 JSON 正文中，字段名区分大小写。`firstTurnOnly` 只能是布尔值，启用时必须明确给出 `sessionId`。未知字段、重复字段和 URL 查询参数均在绑定前拒绝。普通聊天的可选 ID 值为 `null` 时仍按省略处理。校验未通过或存在项目、场景冲突时，不返回原会话标识。

MySQL 模式从持久化消息判断首轮是否已提交，重启后仍生效。内存模式仅在本次运行期间生效。单实例中同一会话同时只允许一次生成。多实例并发时数据库阻止重复写入，但可能发生多次模型调用，重试也可能产生费用。

## 重启后如何继续

1. 在项目列表中找到本次练习，查看它的会话列表，从中取出原来的 `sessionId`。保留了 ID 时可直接跳到第 3 步。
2. 按需查询消息。接口按 `sequenceNo` 升序返回，下一页把上一页末条的序号传给 `after`。例如 `?after=2&limit=10` 从第 3 条起读取，最多 10 条。
3. 将原 `sessionId` 和本次问题发送到 `POST /api/v1/chat` 或 `POST /api/v1/chat/stream`。服务端会自动恢复项目和场景。无需重复发送聊天记录。

```json
{
  "sessionId": "visit-01",
  "message": "那一次两位顾客到店后怎么处理的？"
}
```

在 IDEA 中再次执行创建会话的请求会生成新的 ID。重启后直接执行 [projects.http](../dev-arena-server/projects.http) 的第 5 步，或者用第 7 至 9 步查回原项目和会话。

## 会话详情与双向翻页

在 [projects.http](../dev-arena-server/projects.http#L100) 中，第 15 步修改会话名称，第 16 步读取最近一轮，第 17 步向前翻一页。以下示例假设项目为 `7`，会话为 `visit-01`，已保存 22 轮共 44 条消息。

1. 请求 `GET /api/v1/projects/7/conversations/visit-01`。响应中 `conversation` 与会话列表中的单项格式相同。`messages` 默认返回序号 5 至 44 的消息，按序号升序排列。`hasEarlier` 为 `true` 表示还有更早记录。
2. 取当前最早的序号 5，请求 `GET /api/v1/projects/7/conversations/visit-01?before=5&limit=40`。得到序号 1 至 4，`hasEarlier` 为 `false`。`before` 必须为正整数，结果不含该序号。翻页期间新增的回复不会挤动边界。
3. 在原会话中再问一轮，收到 `done` 后请求 `GET /api/v1/projects/7/conversations/visit-01/messages?after=44`。这个接口始终直接返回数组，新一轮成功写入时能读到序号 45、46。若浏览器中断，也可用同一请求核对记录，无需重新发起聊天。

两个读接口的 `limit` 都按消息条数计。一轮完整问答有两条消息，工作台按偶数条读取。同一会话的提问和回答一起提交，模型仍只取最近 10 轮。空会话的 `messages` 为空数组，`hasEarlier` 为 `false`。

**命名规则**　新建会话时可指定标题。未命名的会话在第一轮问答提交时取提问开头命名，连续空白折叠成一个空格，超过 28 个 Unicode 码点时保留前 28 个并追加省略号。模型失败或本地引导不会触发命名。已有历史的旧会话不回填标题，后续追问也不会覆盖手动设置的名称。会话名会显示在列表中，请勿在提问和名称中加入敏感信息。

使用 `PATCH /api/v1/projects/7/conversations/visit-01` 提交 `{"title":"预约冲突"}` 可随时改名。会话和项目的活动时间一起更新，原 ID、消息、需求提取进度不变。其他项目中的会话返回 404，归档项目或原场景版本不可用时不能改名，仍可查看详情。

## 接口速查

以下路径均以 `/api/v1` 开头。创建成功返回 HTTP 201，查询和更新成功返回 HTTP 200。列表直接返回数组。

| 方法和路径 | 请求和行为 |
| --- | --- |
| `POST /projects` | `name` 和 `scenarioId` 必填。名称不能全为空白，最多 128 个字符。保存场景当前的 `revision` |
| `GET /projects` | 按最近活动时间倒序，同一时间按 ID 倒序。可选 `status=ACTIVE` 或 `status=ARCHIVED`、项目名称片段 `q` 和场景编号 `scenarioId`。省略筛选条件时返回全部状态 |
| `GET /projects/{projectId}` | 查看项目名称、场景、创建时的场景版本和项目状态 |
| `PATCH /projects/{projectId}` | 提交 `name`、`status` 中的至少一项。例如 `{"status":"ARCHIVED"}` 归档，`{"status":"ACTIVE"}` 恢复 |
| `POST /projects/{projectId}/conversations` | 提交 `{"title":"预约流程"}` 或 `{}`。标题可省略，填写时最多 160 个字符 |
| `GET /projects/{projectId}/conversations` | 按最近活动时间倒序返回会话。使用 `sessionId` 追问或查询历史 |
| `GET /projects/{projectId}/conversations/{sessionId}` | 返回 `conversation`、`messages`、`hasEarlier`。可选 `before` 和 `limit`，默认读取最近 40 条 |
| `PATCH /projects/{projectId}/conversations/{sessionId}` | 修改 `title` 并返回会话。不能全为空白，最多 160 个字符 |
| `GET /projects/{projectId}/conversations/{sessionId}/messages` | 按会话内序号读取问答，返回消息 `id`、`sequenceNo`、`role`、`content` 和 `createdAt` |
| `POST /chat`、`POST /chat/stream` | 新建或延续采访。同步结果和每个 `delta`、`done` 事件都带有 `projectId`、`sessionId`、`scenarioId` 和 `content` |

项目和会话列表都支持 `offset`，消息列表使用 `after`，默认值均为 0。这三个列表的 `limit` 默认 50，会话详情默认 40，范围均为 1 至 100。

例如，`GET /api/v1/projects?status=ACTIVE&scenarioId=study-room&q=预约&offset=0&limit=10` 返回最近 10 个名称含“预约”的进行中自习室项目。多个条件同时生效，先筛选再分页。`q` 最多 128 个字符，去掉两端空白后为空时忽略，`%` 和 `_` 按普通字符查找。传入的场景编号必须符合格式，历史项目的原场景下架后仍可按该编号查询。

## 保存和恢复的时机

- 调用模型前绑定会话。首轮模型失败时，项目和会话仍然存在，可在原会话中重试。自动创建项目和绑定会话属于同一事务。
- [MySqlChatStore](../dev-arena-server/src/main/java/com/devarena/conversation/service/MySqlChatStore.java) 按序号取最近 20 条已提交的消息，恢复为最多 10 轮完整问答。更早的记录仍可通过历史接口查询。系统提示词按当轮问题重新生成，不写入消息表。
- [ChatService](../dev-arena-server/src/main/java/com/devarena/conversation/service/ChatService.java) 在模型正常结束后，将本次学员提问和完整甲方答复写进同一事务。模型响应期间不持有数据库行锁。模型报错、超时、返回空白或中途取消时，不保存残缺问答。角色保护产生的本地引导也不写入历史。
- 流式客户端可以即时显示 `delta`，收到 `done` 才确认成功。收到 `error` 或连接中断时，先查询历史再决定是否重发，避免重复提问。
- 项目归档后仍可查历史。项目创建时的场景缺失或版本变化时，原记录可读，恢复原 YAML 版本后可以继续。若要使用新版规则，请另建项目。

## 常见错误

| 错误码 | 处理方式 |
| --- | --- |
| `INVALID_REQUEST` | 检查 JSON 字段类型、路径 ID 和分页范围 |
| `PROJECT_NOT_FOUND`、`CONVERSATION_NOT_FOUND` | 核对项目 ID，并从该项目的会话列表找回会话 |
| `SESSION_PROJECT_MISMATCH`、`SESSION_SCENARIO_MISMATCH` | 只携带原会话 ID 续聊，或者为另一个项目创建新会话 |
| `PROJECT_ARCHIVED`、`PROJECT_SCENARIO_UNAVAILABLE` | 恢复项目或原来的场景版本 |
| `SESSION_BUSY` | 等待当前回复结束，再查历史。多个进程基于同一段历史同时生成回答时，只保留先提交的一轮 |
| `FIRST_TURN_ALREADY_COMMITTED` | 查看[首轮重试规则](#first-turn)。先核对消息，确认要继续采访时移除首轮选项 |
| `MODEL_STREAM_INCOMPLETE` | 模型没有正常结束流式回答。已收到的片段仅供临时展示，本轮问答未保存。可用原 `sessionId` 重新提问 |
| `INCOMPLETE_HISTORY` | 最近的消息序号或角色顺序不完整。检查数据库记录，避免把错误上下文发给模型 |
| `DATABASE_UNAVAILABLE` | 检查 MySQL 健康状态和连接配置 |
| `MYSQL_DISABLED` | 当前处于内存模式，启用 `mysql` 后重启后端，再使用项目 ID |

目前只支持本机单用户练习。项目 ID 和会话 ID 用于定位记录，尚未提供登录和数据访问权限控制。保留默认的本机监听地址，请勿在练习中填写密钥或真实客户资料。
