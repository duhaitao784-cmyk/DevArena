# 接入学员应用

使用浏览器时，进入训练项目的「接入验收」，按[工作台指南](../dev-arena-web/README.md#学员应用接入与自动验收)绑定本机应用。展开「接入说明」可复制示例命令，自习室项目还可以下载 OpenAPI 文件。

训练项目是你在 DevArena 中创建的一次练习。学员应用是你自己实现、单独启动的软件。例如，你在 `8080` 端口采访王经理，在 `8081` 端口运行自习室预约系统。把应用绑定到练习后，DevArena 就能读取它的能力清单。

**连接检查只读取清单。** 从 V0.5.2 起，还可以显式请求[自习室查询和预约](study-room.md)。你可以自由选择框架、数据库和内部接口，在应用边界提供约定的路径和字段即可。无需上传源码、提供数据库账号或填写模型密钥。

要查看[故障演练的准备情况](incidents.md)，请在连接检查后运行一次[正常验收](acceptance.md)。重新检查连接会递增接入版本，旧报告仍可回查，预检会提示重新验收。

## 先试一次完整流程

1. 按[数据库指南](database.md)启动 MySQL。使用 `demo,mysql` 或已有的 `deepseek,mysql` 配置，在 IDEA 中选择 JDK 21 启动 `DevArenaApplication`。本指南的所有请求都不会调用模型。
2. 另开终端，在仓库根目录用 JDK 17 或 21 启动[示例学员应用](../dev-arena-examples/learner-app/LearnerApp.java)。保持终端运行。

   ```powershell
   java .\dev-arena-examples\learner-app\LearnerApp.java
   ```

3. 在 IDEA 顺序运行 [integration.http](../dev-arena-server/integration.http) 第 1 至 6 步。第 2 步会新建一个训练项目。第 5 步的 `status` 应为 `CONNECTED`，`manifest.capabilities` 应包含四项自习室动作。新版示例还会声明一项可选的预约通知能力。要体验实际预约，可直接从 [study-room.http](../dev-arena-server/study-room.http) 第 1 步开始，它会独立创建、绑定并检查另一个训练项目。
4. 可以按 `Ctrl+C` 停掉示例应用，先运行第 6 步，再运行第 5 步。第 6 步仍读到上次的快照，第 5 步重新检查后会得到 `FAILED` 和 `CONNECTION_FAILED`。重启示例应用并重试第 5 步即可恢复。
5. 需要解除绑定时运行第 7 步。原项目、采访和需求都保留。

茶饮店示例只提供清单，`capabilities` 为空数组。要体验茶饮店，先关闭自习室示例，运行 `java .\dev-arena-examples\learner-app\LearnerApp.java tea-shop`。在 IDEA 请求中将 `study-room` 改为 `tea-shop`，从第 1 步开始创建另一条练习。若用自习室项目连接茶饮店示例，检查会返回 `SCENARIO_MISMATCH`。

## 在自己的应用中提供清单

先从 DevArena 获取 `GET /api/v1/scenarios/{scenarioId}/integration-contract`。该接口无需 MySQL。返回的 `manifestPath` 是应用需要提供的路径，`supportedCapabilities` 是本场景可声明的动作名称。

以自习室为例，在学员应用中实现 `GET /dev-arena/v1/manifest`。返回 HTTP 200、`Content-Type: application/json` 和一个 JSON 对象。下面是新版自习室示例应用的默认清单。

```json
{
  "protocolVersion": 1,
  "scenarioId": "study-room",
  "scenarioRevision": 2,
  "applicationVersion": "0.3.0",
  "status": "UP",
  "capabilities": [
    "QUERY_AVAILABLE_SEATS",
    "CREATE_RESERVATION",
    "QUERY_RESERVATION",
    "CANCEL_RESERVATION",
    "RESERVATION_NOTIFICATION"
  ]
}
```

清单必须包含这六个字段。自习室还可以提供下文的 `bookingWindow`，其余字段会被拒绝。使用 UTF-8 编码，响应体最多 16 KiB。请不要在清单里放密钥、用户信息或错误堆栈。

| 字段 | 约定 |
| --- | --- |
| `protocolVersion` | 接入协议的整数版本，当前为 `1` |
| `scenarioId`、`scenarioRevision` | 与训练项目保存的场景 ID 和整数版本一致。内置两个场景当前均为第 2 版 |
| `applicationVersion` | 你的软件版本，1 至 64 个字符，以英文字母或数字开头，后续还可使用 `.`、`_`、`+`、`-` |
| `status` | 应用自报的运行状态。`UP` 表示就绪，`DOWN` 表示暂不可用 |
| `capabilities` | 只填写已实现的动作，不能重复，允许空数组。每个名称区分大小写 |

| 场景 | 可声明的动作 |
| --- | --- |
| `study-room` | `QUERY_AVAILABLE_SEATS`、`CREATE_RESERVATION`、`QUERY_RESERVATION`、`CANCEL_RESERVATION`，可选 `RESERVATION_NOTIFICATION` |
| `tea-shop` | `QUERY_MENU`、`CREATE_ORDER`、`QUERY_ORDER`、`CANCEL_ORDER` |

前四项预约动作足以运行正常验收。`RESERVATION_NOTIFICATION` 用于[通知延迟演练](notification-delay.md)，由学员应用在首次创建预约后主动向本机平台发送通知。实现后再声明这项能力。只实现四项动作的应用可以省略它。

动作清单只表达应用声明的能力。哪些功能属于本次练习的交付范围，仍以已确认的需求为准。没有预置动作的自定义场景可先用空数组检查连接。

### 可选的预约窗口自测

V1.3.5 的 [Java 模板](../dev-arena-starters/study-room-starter/README.md)启动时在独立日程表上自测一次，并在清单中增加 `bookingWindow` 对象。自建应用可以省略该字段，原有六字段清单仍然有效。平台不会读取学员源码或执行应用提供的命令。

| 字段 | 约定 |
| --- | --- |
| `suiteVersion` | 当前模板为字符串 `"2"` |
| `maxDaysAhead` | 应用自测的预约上限，1 至 30 的整数。平台独立按[项目批准的上限](booking-window-changes.md)验收 |
| `buildId` | 16 位小写十六进制字符串。模板根据练习相关的编译文件生成，供识别代码变化 |
| `results` | 必须且只能包含 `YESTERDAY`、`PAST_TODAY`、`NOW`、`LATER_TODAY`、`TOMORROW`、`LAST_EVENING`、`FIRST_OUTSIDE`、`BOTH_ACTIONS`。值为 `PASSED`、`FAILED` 或 `ERROR` |
| `existingOrders` | `suiteVersion: "2"` 可选。非空对象，键为不带前导零的原上限 `"1"` 至 `"30"`，值同上。例如 `{"10":"PASSED"}` 表示第 10 天的旧单可以回查和原样重放 |

V1.2.2 的自测使用 `suiteVersion: "1"`，没有 `maxDaysAhead`，上限固定为 7 天，使用 `DAY_EIGHT` 代替 `FIRST_OUTSIDE`。原有清单和历史报告仍能读取。新版中的 `LAST_EVENING` 和 `FIRST_OUTSIDE` 分别按应用上限与超限第一天计算，`BOTH_ACTIONS` 检查查询和创建是否一致。

连接检查保存整份自测。之后的业务请求会复核它，编译标识或结果改变时返回 `INTEGRATION_RECHECK_REQUIRED`。请重新检查连接再验收。自测由学员应用提供，不参与项目评分。[甲方验收](client-delivery.md#六项检查和旧预约)会读取变更前上限对应的 `existingOrders` 结果。失败需返工，异常待核实，缺少对应样本时会明确标为未验证。原有 8 项自测与 15 项平台检查单独统计。

## 绑定已有训练项目

先在 `GET /api/v1/projects` 中找到自己的 `projectId`。以下操作需要启用 `mysql`，路径前缀为 `/api/v1/projects/{projectId}/integration`。请求体使用 JSON，下面的版本号按首次绑定的顺序举例。

| 方法和路径 | 请求体 | 效果 |
| --- | --- | --- |
| `GET` 前缀本身 | 无 | 读取当前快照，不发起网络请求。初始为 `UNBOUND`、`version=0` |
| `PUT` 前缀本身 | `{"version":0,"baseUrl":"http://localhost:8081"}` | 保存地址，返回 `UNCHECKED`、`version=1` |
| `POST` 前缀加 `/check` | `{"version":1}` | 请求当前应用清单，返回 `CONNECTED` 或 `FAILED`，版本变为 2 |
| `DELETE` 前缀加 `?version=2` | 无 | 解绑并清除上次检查信息，返回 `UNBOUND`、`version=3` |

**每次写入都使用上次响应的 `version`。** 这是项目接入记录的版本，与协议、场景、应用版本分别计数。重新保存相同地址或再次解除已解除的绑定不会递增。更换地址会立即清空旧检查结果。解绑后版本不会回到 0，避免旧请求覆盖新的绑定。

检查在数据库事务外进行。保存时再次核对接入版本和项目状态。如果等待期间地址变化或项目归档，旧检查结果不会写入。归档项目和场景版本已不可用的旧项目仍可查看原快照。

## 调整本机端口和超时

默认只允许 `http://localhost:8081` 或 `http://127.0.0.1:8081`，末尾的 `/` 可省略。DevArena 总是使用 `127.0.0.1` 直连固定路径，检查清单使用 GET。用户主动发起自习室操作时，查询使用 GET，创建和取消使用 POST。请求不会转发登录凭据、使用系统代理或跟随重定向。地址中不能包含账号、密码、额外路径、查询参数或片段。

例如，需要同时支持 8081 和 9090 时，在 [后端本地配置](../dev-arena-server/.env.example) 对应的 `dev-arena-server/.env` 中加入以下两行并重启后端。

```properties
DEVARENA_INTEGRATION_ALLOWED_PORTS=8081,9090
DEVARENA_INTEGRATION_TIMEOUT_MS=3000
```

端口范围为 1024 至 65535，用英文逗号分隔，只列出自己用于练习的端口。每次清单或业务请求单独计时，超时时间为 100 至 10000 毫秒，包含等待响应头和读取响应体。示例应用可通过 `java .\dev-arena-examples\learner-app\LearnerApp.java study-room 9090` 指定端口，同时修改请求文件里的 `@learnerUrl`。若学员应用在 Docker 中运行，请把它的 HTTP 端口映射到后端所在主机的回环端口。

## 排查失败

`POST /check` 返回 HTTP 200 表示检查结果已记录。查看 `status`、`checkedAt` 和 `durationMs` 确认最近的状态与耗时。成功时 `manifest` 为校验后的清单。失败时清空旧清单，返回固定的 `errorCode` 和 `message`。检查只保留最近一次快照，不会创建对话或 Agent 执行记录。

| 检查错误码 | 排查步骤 |
| --- | --- |
| `CONNECTION_FAILED`、`CHECK_TIMEOUT` | 确认学员应用仍在运行，端口正确，接口能及时返回完整响应 |
| `REDIRECT_REJECTED`、`HTTP_ERROR` | 检查固定路径是否直接返回 HTTP 200，避免跳转到登录页 |
| `INVALID_CONTENT_TYPE`、`MANIFEST_TOO_LARGE`、`INVALID_MANIFEST` | 核对内容类型、大小、字段名称和 JSON 类型，移除重复或额外字段 |
| `PROTOCOL_MISMATCH`、`SCENARIO_MISMATCH`、`REVISION_MISMATCH` | 对照场景接入协议和训练项目，检查协议号、场景和场景版本 |
| `INVALID_CAPABILITIES`、`APPLICATION_NOT_READY` | 核对可用动作、删除重复项，或待应用就绪再检查 |

若接口返回 HTTP 400，先检查地址、请求字段和接入版本格式。HTTP 404 时核对项目 ID 和 `mysql` Profile。HTTP 409 的处理方式如下。

- `INTEGRATION_NOT_BOUND` 需要先绑定应用。
- `INTEGRATION_VERSION_CONFLICT` 需要重新 GET 当前快照，确认后用最新版本重试。
- `INTEGRATION_PORT_NOT_ALLOWED` 表示已保存的端口不再被允许，可以换地址或调整本机配置后重启。
- `PROJECT_ARCHIVED`、`PROJECT_SCENARIO_UNAVAILABLE` 需要恢复项目或对应的场景版本。
