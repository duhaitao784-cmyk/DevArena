# 用浏览器调用 DevArena 后端

要直接体验单轮试访或[管理项目、继续访谈](../dev-arena-web/README.md#管理训练项目)，请用 [Web 工作台](../dev-arena-web/README.md)。工作台默认将同源的 `/api/v1/` 请求代理到本机后端，并复用下方的流式聊天模块。自建页面或需要跨域直连时，可按本文检查接口。

V1.0.8 支持本机网页直接访问 `http://127.0.0.1:8080/api/v1`。前端开发服务器运行在 `http://localhost:5173` 或 `http://127.0.0.1:5173` 时，后端按默认配置启动即可。已有的同源部署也能继续使用。

先用 `demo` 体验聊天。要回查项目、消息或报告，按 [MySQL 启动步骤](database.md)启用 `demo,mysql`。这两个模式都不消耗模型额度。网页只访问 DevArena，模型密钥留在后端。

## 先发一条流式消息

将 [chat.mjs](../dev-arena-examples/web-client/chat.mjs) 放到前端入口文件旁，按 ES 模块导入。下面的代码可在页面有 `<pre id="answer"></pre>` 时运行。每次新练习生成一次 `sessionId`，同一次首轮重试沿用同一个 `request`。

```js
import { streamChat } from './chat.mjs'

const origin = 'http://127.0.0.1:8080'
const request = {
    sessionId: crypto.randomUUID(),
    scenarioId: 'study-room',
    firstTurnOnly: true,
    message: '最多可以提前几天预约？'
}
const output = document.querySelector('#answer')
const controller = new AbortController()

try {
    const reply = await streamChat(origin, request, {
        signal: controller.signal,
        onOpen(headers) {
            console.log('项目', headers.get('X-Project-Id'), '执行', headers.get('X-Execution-Id'))
        },
        onDelta(text) {
            output.append(document.createTextNode(text))
        }
    })
    output.textContent = reply.content
    console.log('已完成', reply.sessionId, reply.executionId)
} catch (error) {
    output.textContent = error.name === 'AbortError' ? '已取消，请核对消息记录' : '未确认完成，请核对消息记录'
    console.warn(error.status, error.code, error.message, error.headers?.get('X-Execution-Id'))
}
```

- `streamChat` 用 `POST /api/v1/chat/stream` 发送 JSON，请求 `Accept: text/event-stream`。按 UTF-8 解码后再按事件间的空行切分，一次网络读取可能只含半个字符，也可能含多条事件。
- `delta` 是暂时显示的文字，`done` 才表示回答完成。开流前的错误按 HTTP 状态和 JSON 处理。开流后即使 HTTP 为 200，`error` 也表示本轮失败。示例把这两类错误都交给 `catch`，可读取 `error.code` 和 `error.headers`。
- 停止按钮可以调用 `controller.abort()`。连接正常关闭却未收到完整结束事件时，示例抛出 `STREAM_INTERRUPTED`。网络异常或主动取消也可能发生在问答已经保存之后。示例不会自动重发。
- 实际页面应在发送前保存会话 ID。在 `onOpen` 中保存可用的项目和执行编号。收到 `FIRST_TURN_ALREADY_COMMITTED` 或提交结果不明时，使用 `GET /api/v1/projects/{projectId}/conversations/{sessionId}/messages` 回查。确认需要重试首轮时保留 `firstTurnOnly: true`。正常追问传原 `sessionId` 并去掉首轮选项。详见[首轮重试](projects.md#first-turn)。

## 更换前端地址

浏览器按协议、主机和端口区分来源。要把页面移到 3000 端口，在 `dev-arena-server/.env` 中增加或修改下面一行，然后重启后端。值应与网页的 `location.origin` 一致。

```properties
DEVARENA_CORS_ALLOWED_ORIGINS=http://localhost:3000,http://127.0.0.1:3000
```

配置会替换默认列表。多个来源用英文逗号分隔，只填明确的 HTTP 或 HTTPS 来源。通配符、用户信息、非根路径、查询参数或片段会导致启动失败。设为 `DEVARENA_CORS_ALLOWED_ORIGINS=` 可关闭跨域访问。同源请求和没有 `Origin` 的本地工具请求仍然可用。使用同源代理时，保留原请求的主机信息或将页面来源列入允许列表。

只有 `/api/v1/**` 应用这项配置。学员应用的通知回调 `/dev-arena/v1/mock/notifications` 不开放跨域。默认只监听本机，当前后端没有用户登录和项目成员授权。只允许自己信任的页面，尤其在启用真实模型或接入学员应用时。

| 浏览器行为 | 后端约定 |
| --- | --- |
| 预检 | 浏览器在跨域发送 JSON 等请求前自动发送 `OPTIONS`。预检成功只说明跨域策略允许，实际请求仍需通过路径、方法和参数校验。预检可缓存 600 秒。 |
| 方法和请求头 | 允许 `GET`、`HEAD`、`POST`、`PUT`、`PATCH`、`DELETE`、`OPTIONS`。预检允许 `Content-Type`、`Accept`。示例使用 `credentials: 'omit'`，后端不允许跨域携带凭据。 |
| 会话和执行 | 绑定后读 `X-Session-Id`、`X-Project-Id`（MySQL 模式）。有执行记录时读 `X-Execution-Id`。尚未绑定时这些头可能为空。 |
| 评审和下载 | 生成报告后读 `X-Report-Id` 和 `Location`。使用后端地址解析相对路径。导出 Markdown 时可从 `Content-Disposition` 读取文件名。 |
| HTTP 提示 | 浏览器可读取 `Allow`、`Accept` 和 `Accept-Patch`。实际是否有值取决于响应。 |

使用反向代理时，保留状态码、上述响应头和流式正文。后端为 SSE 设置 `Cache-Control: no-store, no-transform` 和 `X-Accel-Buffering: no`。若页面最后一次性显示全部文字，先直连后端，再检查代理缓存和缓冲设置。

## 遇到错误时

例如用 GET 访问聊天接口，会得到 HTTP 405 和 `Allow: POST`。

```json
{"code":"METHOD_NOT_ALLOWED","message":"该接口不支持此请求方法"}
```

| 状态 | 常见错误码 | 处理 |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | 检查请求体和参数。聊天字段只放在 JSON 中。 |
| 403 | `CORS_REJECTED` | 在浏览器网络面板检查来源、预检方法和请求头。浏览器会阻止网页读取这次响应，`fetch` 通常只报告网络错误。 |
| 404 | `ENDPOINT_NOT_FOUND` | 检查路径和运行模式。例如 `demo` 未启用项目列表。已有接口查不到指定场景时仍返回 `SCENARIO_NOT_FOUND` 等业务码。 |
| 405 | `METHOD_NOT_ALLOWED` | 按 `Allow` 选择方法。聊天和流式聊天都用 POST。 |
| 406 | `NOT_ACCEPTABLE` | 检查 `Accept`。普通聊天用 `application/json`，流式聊天用 `text/event-stream`，需求清单下载用 `text/markdown`。响应使用 UTF-8。 |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | 检查请求体的 `Content-Type`。发送 JSON 时用 `application/json`。 |

上述错误的 JSON 正文至少提供 `code` 和 `message`。业务接口还可能返回会话、报告等恢复信息，应予保留。若请求在到达 Spring MVC 前失败，或由代理返回 HTML，先按 HTTP 状态和实际响应类型处理。网络错误时可能没有可读的响应。

## 复测

需要从浏览器验证完整训练流程时，见[工作台全流程验收](workbench-acceptance.md)。其中第二轮验收会模拟回包丢失，再从历史取回已保存的报告。

在仓库根目录用 Node.js 22.16+ 执行。第一条只测事件解析。第二条需要已构建的后端 JAR、JDK 21、Docker 和本机 `mysql:8.4` 镜像，自动启动隔离环境。详见[后端验收](backend-acceptance.md)。

```powershell
node --test .\dev-arena-examples\web-client\chat.test.mjs
node .\scripts\backend-audit\run.mjs --check-web
```

在已启动的后端上也可以直接检查预检响应，预期 HTTP 200 且 `Access-Control-Allow-Origin` 与请求来源一致。

```powershell
curl.exe -i -X OPTIONS http://127.0.0.1:8080/api/v1/chat/stream -H "Origin: http://localhost:5173" -H "Access-Control-Request-Method: POST" -H "Access-Control-Request-Headers: content-type"
```
