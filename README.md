# DevArena

DevArena 是一个软件工程实战平台。第一个练习是和自习室店主沟通预约系统的需求。你扮演开发者，可以先问店主每天如何登记预约，再追问最近一次重复预约是怎么发生的。

当前 [Java 后端](dev-arena-server/) 已支持多轮对话、场景查询和根据场景生成甲方提示词（V0.2.3），使用 JDK 21、Spring Boot 4.2.1、Spring AI 2.1.1 和 Spring MVC。无需数据库或前端。

## 启动本地演示

在 IntelliJ IDEA 中打开 [pom.xml](dev-arena-server/pom.xml)，选择 JDK 21，运行 [DevArenaApplication](dev-arena-server/src/main/java/com/devarena/DevArenaApplication.java)。启动后依次执行 [requests.http](dev-arena-server/requests.http) 中的前两个请求。

也可以在项目根目录用 PowerShell 启动。若默认 Java 版本低于 21，先在当前终端把 `JAVA_HOME` 指向 JDK 21 的安装目录。

```powershell
Set-Location .\dev-arena-server
.\mvnw.cmd --version
.\mvnw.cmd spring-boot:run
```

首次构建会下载 Maven 和依赖。macOS 或 Linux 可在后端目录使用 `sh ./mvnw spring-boot:run`。服务默认只监听 `127.0.0.1:8080`，按 `Ctrl+C` 停止。

默认的 `demo` 模式返回带有“【本地演示】”标识的固定文案，方便调试接口和会话。它不需要密钥，也不会把消息发给外部服务。

## 查询项目场景

启动日志出现 `已加载 1 个项目场景 [study-room]` 后，可以在 [requests.http](dev-arena-server/requests.http) 中执行第 5 至 7 个请求。场景查询只读取内存，不调用大模型。

| GET 请求 | 结果 |
| --- | --- |
| `/api/v1/scenarios` | 按场景 ID 排序的公开简介数组 |
| `/api/v1/scenarios/study-room` | 自习室预约系统的公开简介 |
| `/api/v1/scenarios/unknown-scenario` | HTTP 404，错误码 `SCENARIO_NOT_FOUND` |

列表中的每一项和详情使用相同的公开字段。以下是 [自习室场景](dev-arena-scenarios/study-room/) 的详情响应。

```json
{
  "id": "study-room",
  "revision": 1,
  "brief": {
    "name": "自习室预约系统",
    "difficulty": "BEGINNER",
    "summary": "自习室店主想把人工登记改为线上预约。",
    "task": "采访店主，弄清现有预约流程、最棘手的问题和需要协商的规则。"
  }
}
```

### 加载与校验

[ScenarioLoader](dev-arena-server/src/main/java/com/devarena/scenario/loader/ScenarioLoader.java) 在启动时读取每个场景子目录中的三个文件。[ScenarioService](dev-arena-server/src/main/java/com/devarena/scenario/service/ScenarioService.java) 按 ID 保存只读快照。修改外部 YAML 后重启应用即可生效。

- [scenario.yml](dev-arena-scenarios/study-room/scenario.yml) 定义场景 ID、版本、公开简介和经营背景。目录名必须与 `id` 一致。目前支持 `schemaVersion: 1`，整套内容版本 `revision` 为正整数。
- [client-profile.yml](dev-arena-scenarios/study-room/client-profile.yml) 定义甲方身份、优先级和沟通风格。
- [business-rules.yml](dev-arena-scenarios/study-room/business-rules.yml) 定义业务规则。规则 ID 在同一场景内唯一，`ON_TOPIC` 规则需要提供示例问法，`statement` 中的占位符必须与 `params` 匹配。

`context` 和 `params` 是一层键值表，值可以是字符串、整数或布尔值。日期、时间以及容易被 YAML 当作布尔值的文本请加引号。没有值的可选字段可以省略。文件会按字段名严格校验，报错中的 `rules[1].kind` 指第二条规则的 `kind`。

从仓库根目录或后端目录启动时，默认读取仓库中的 `dev-arena-scenarios/`。也可在 `.env` 设置 `DEVARENA_SCENARIOS_PATH=D:/training/scenarios`，或使用启动参数 `--devarena.scenarios.path=D:/training/scenarios`。路径应指向包含多个场景子目录的父目录。新建场景时可复制整个 `study-room` 目录，修改目录名和 `id`，再调整其余字段。

指定的目录优先，应用不会把多个来源的场景混在一起。目录为空、缺少文件或配置不合法时，启动会失败并给出诊断信息。未指定目录且找不到默认外部目录时，使用构建时打包进 JAR 的场景示例。需要保密的场景请放在仓库外单独管理。

场景接口只返回公开简介。经营背景、甲方档案和业务规则供服务端生成提示词使用。

### 甲方如何使用场景

启动时，[ClientPromptBuilder](dev-arena-server/src/main/java/com/devarena/agent/client/ClientPromptBuilder.java) 把默认场景的经营背景、甲方档案和业务规则填入[甲方模板](dev-arena-server/src/main/resources/prompts/client-agent.st)。[AiConfig](dev-arena-server/src/main/java/com/devarena/config/AiConfig.java) 将结果设为 Spring AI 的系统消息。同步和流式对话共用这份消息，学员输入单独发送。

- `OPENING` 表示甲方可以在开场主动提及。例如，王经理可以讲上周两位顾客订到同一座位的经历。
- `ON_TOPIC` 提示甲方在学员问到相关话题时再回答。规则中的示例帮助模型理解不同问法。比如问“晚上最晚能坐到几点”，甲方可根据配置回答 23 点关门。
- 规则里的参数会先填入原句。甲方会收到区分经营事实、硬性约束、可协商偏好和未决问题的指引。例如，提前 30 分钟取消是可商量的偏好，迟到多久释放座位还没有定论。

V0.2.3 的所有会话共用默认场景。`sessionId` 只区分对话历史。只有一个自习室场景时无需配置。存在多个场景时，建议在 `dev-arena-server/.env` 中设置 `DEVARENA_DEFAULT_SCENARIO_ID=study-room` 来固定选择。留空时按场景 ID 排序取第一项。显式指定不存在的 ID 会导致启动失败。修改配置后重启，在日志中核对默认场景 ID 和版本。

默认的 `demo` 模式仍返回固定文案。要离线验证提示词，在后端目录执行 `./mvnw "-Dtest=ClientPromptBuilderTest,DeepSeekChatTest" test`（Windows 使用 `.\mvnw.cmd`）。要观察真实对话，可启用下方的模型配置，再依次运行 [requests.http](dev-arena-server/requests.http) 的第 1、8、9 个请求。

## 接入真实模型

一次只启用一个模型 Profile。真实模型会收到默认场景的经营背景、甲方档案、全部业务规则、相关历史和本次输入，调用可能产生费用。话题披露时机由提示词引导，模型可能提前说出细节。请勿在场景文件中填写密钥或不允许发给模型的数据。

### 本机模型与密钥

在 `dev-arena-server/.env` 统一选择模型并填写密钥。首次克隆项目后，如果文件不存在，在项目根目录用 PowerShell 复制[配置模板](dev-arena-server/.env.example)。

```powershell
if (-not (Test-Path -LiteralPath .\dev-arena-server\.env)) {
    Copy-Item -LiteralPath .\dev-arena-server\.env.example -Destination .\dev-arena-server\.env
}
```

模板默认使用 `demo`。例如，要使用 DeepSeek，在 `dev-arena-server/.env` 中将 `spring.profiles.active` 改为 `deepseek`，并在 `DEEPSEEK_API_KEY=` 后粘贴密钥，不加引号。`OPENAI_API_KEY` 可以留空。

```properties
spring.profiles.active=deepseek

DEEPSEEK_API_KEY=
OPENAI_API_KEY=
```

- [application.yml](dev-arena-server/src/main/resources/application.yml) 按 Spring Properties 格式读取文件。工作目录可以是 `DevArena` 或 `dev-arena-server`。若两个目录都存在 `.env`，后端目录的同名配置优先。
- 在 IDEA 中直接运行或调试 `DevArenaApplication` 即可。切换模型后重启服务。如果启动日志中的 Profile 与文件不一致，检查 IDEA 的 **Active profiles**、启动参数和环境变量 `SPRING_PROFILES_ACTIVE`，这些设置优先于文件。
- `.env` 是本机明文文件，已加入 Git 忽略规则，位于打包资源目录之外。请只提交不含密钥的 `.env.example`，不要把密钥写进模板、YAML 或 `src/main/resources`。

### DeepSeek

1. 按上面的示例配置 `.env`。密钥可在 [DeepSeek 开放平台](https://platform.deepseek.com/api_keys) 创建。
2. 用 JDK 21 启动 `DevArenaApplication`，确认启动日志中激活的是 `deepseek`。
3. 依次运行 [requests.http](dev-arena-server/requests.http) 的前两个请求，先获取完整答复，再用同一个会话流式追问。

[DeepSeek 配置](dev-arena-server/src/main/resources/application-deepseek.yml) 使用 Spring AI 原生适配器，默认模型为 `deepseek-flash`，关闭思考模式。可通过 `DEEPSEEK_MODEL` 指定其他可用模型。缺少密钥时，DeepSeek 模式会启动失败。将 `.env` 中的 `spring.profiles.active` 改为 `demo` 并重启即可恢复本地演示。

### OpenAI

在本机 `.env` 中设置 `spring.profiles.active=openai`，填入 `OPENAI_API_KEY` 后重启应用。

| 变量 | 用途 | 默认值 |
| --- | --- | --- |
| `OPENAI_API_KEY` | 模型服务的密钥 | 必填，缺失时启动失败 |
| `OPENAI_MODEL` | 账号可用的模型名称 | `gpt-5.4-mini` |
| `OPENAI_BASE_URL` | Chat Completions 服务的 API 根地址 | `https://api.openai.com/v1` |

在 PowerShell 7 中，也可以在后端目录运行以下命令。输入密钥时不会显示明文。

```powershell
$env:OPENAI_API_KEY = Read-Host "OPENAI_API_KEY" -MaskInput
.\mvnw.cmd "-Dspring-boot.run.profiles=openai" spring-boot:run
```

## 对话接口

两个端点均使用 `POST` 和 `Content-Type: application/json`。字段值使用 JSON 字符串。`message` 不能为空，长度上限为 4000。可省略 `sessionId` 让服务生成 UUID，也可传入 1 至 64 位英文字母、数字、短横线或下划线。

**同步对话** `/api/v1/chat`

```json
{
  "sessionId": "study-room-01",
  "message": "你好，你想做一个什么样的系统？"
}
```

演示模式首轮响应如下。

```json
{
  "sessionId": "study-room-01",
  "content": "【本地演示】我经营着一家自习室，想把手写的预约登记本换成线上预约系统。"
}
```

**流式对话** `/api/v1/chat/stream`

请求体相同，添加 `Accept: text/event-stream`。按顺序拼接每个 `delta` 的 `content`。收到 `done` 即正常完成，收到 `error` 即停止并读取 `code` 和 `message`。浏览器端可使用 `fetch` 发送 POST 并读取响应流。

| 情况 | 同步接口 | 流式接口 |
| --- | --- | --- |
| 请求体或字段无效 | 400 `INVALID_REQUEST` | 建立流之前返回相同的 JSON 错误 |
| 同一会话仍在回复 | 409 `SESSION_BUSY` | `error` 事件 |
| 模型调用失败 | 502 `MODEL_ERROR` | `error` 事件 |
| 模型响应超时 | 504 `MODEL_TIMEOUT` | `error` 事件 |

## 工程与测试

从 [ChatController](dev-arena-server/src/main/java/com/devarena/conversation/controller/ChatController.java) 进入，依次由 [ChatService](dev-arena-server/src/main/java/com/devarena/conversation/service/ChatService.java) 协调会话、[ClientAgent](dev-arena-server/src/main/java/com/devarena/agent/client/ClientAgent.java) 调用模型。[AiConfig](dev-arena-server/src/main/java/com/devarena/config/AiConfig.java) 负责配置提示词与 Spring AI Session。

在后端目录执行 `.\mvnw.cmd clean verify` 运行测试并打包。测试用本机 HTTP 服务模拟模型响应，无需真实密钥。生成的可执行文件为 `target/dev-arena-server-0.0.1-SNAPSHOT.jar`。

当前版本只供本地单用户练习。两个接口共享内存会话，按最近 20 条历史消息加载上下文，并保留完整轮次。完整会话日志保存在进程内，重启后清空。暂未引入登录、需求持久化、多 Agent 编排或故障演练。
