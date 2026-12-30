# DevArena 后端功能验收

2026-12-27 · V1.0.5 基线 [9a76a9b](https://github.com/duhaitao784-cmyk/DevArena/tree/9a76a9b74c8f33ce2890cef6d9d61539e7013832) · 2026-12-28 V1.0.8 复核 · [架构复盘](backend-architecture.md) · [接口索引与前端约定](backend-api.md)

**V1.0.8 已通过[浏览器联调](web-integration.md)专项。** 受信任的本机网页能直接读取 API 错误、流式回答和下载信息。

V1.0.8 在独立副本中用 `mysql-it` 执行 `clean verify`。473 项常规测试和 209 项 MySQL 集成测试全部通过，合计 682 项，无失败、错误或跳过。另行回放了 26 份示例中的 322 个请求及 4 个补充读取。6 组首轮重试、10 项流式异常和 6 项客户端解析测试全部通过。两个运行模式下的路由保持不变。

**V1.0.7 已通过[首轮重试专项](#first-turn)。** 绑定后的模型错误会带回原会话和项目标识。使用固定 `sessionId` 和 `firstTurnOnly: true` 可以防止把首轮重试当成追问。未提供会话 ID 的独立请求仍会分别建会话。多实例并发可能重复调用模型。

V1.0.7 在独立副本中用 `mysql-it` 执行 `clean verify`。443 项常规测试和 208 项 MySQL 集成测试全部通过，共 651 项，无失败、错误或跳过。另行回放 26 份示例的 322 个请求及 4 个补充读取，6 组首轮重试和 10 项流式异常检查全部符合预期。两个运行模式下的路由均未改变。

V1.0.6 已通过[流式回答完整性专项复测](#sse)。DeepSeek、OpenAI 两个适配器均会拒绝缺少有效结束原因的模型流。

V1.0.6 在干净副本中执行 `clean verify` 并启用 `mysql-it`。435 项常规测试和 203 项 MySQL 集成测试全部通过，合计 638 项，无失败、错误或跳过。另行回放了 25 份示例的 314 个请求和 4 个补充读取，全部符合预期。启动后的 79 条路由与基线一致。

## V1.0.5 验收基线

V1.0.5 有条件通过。下表及功能矩阵保留当时的实测结果。该版本可用于本机单用户 `demo,mysql` 前端联调。仍在使用 V1.0.5 的项目，建议在升级前通过同步接口采集需求。

| 验证层次 | 实测结果 | 结论 |
| --- | --- | --- |
| Maven 全量回归 | Surefire 33 组 422 项，Failsafe 23 组 202 项。合计 624 项，失败、错误、跳过均为 0，构建耗时 6 分 52 秒 | 通过 |
| 打包和数据库 | 可执行 JAR 包含内置场景、模型提示词、规则、用例、协议和 10 个迁移，不含 `.env`。新库、带数据升级、重启回查通过 | 通过 |
| 客户端路由 | 25 份 `.http` 共 314 个请求，另加 4 个只读请求。78 条客户端路由均至少成功调用一次，另 1 条通知回调由学员应用触发 | 通过 |
| 流式异常专项 | DeepSeek 和 OpenAI 各测两种缺少结束原因的上游响应。4 个用例均保存了残缺回答 | **未通过** |
| 外部服务和部署 | 两个 Spring AI 适配器使用本机 HTTP 模拟服务。未调用付费模型，未验证真实回答质量、线上限流、真实计费、生产容量或多人权限 | 未覆盖 |

各层统计口径不同。回放包含预期的 4xx，按业务断言判断成败。路由命中数不能代表分支覆盖率。4 个专项用例独立于 Maven 测试与示例回放。

## 功能验收矩阵

| 范围 | 示例数 / 请求数 | 实际核对的结果 |
| --- | ---: | --- |
| V0.1–V0.2 场景与对话 | 1 / 20 | 自习室、茶饮店分别绑定会话。同步和流式追问保持原场景，未知场景 404，切换已绑定场景 409。内存模式第 101 次执行后仅保留最近 100 条执行记录，重启后归零。 |
| V0.3 项目、需求、审核与变更 | 4 / 47 | 重启后增量消息序号为 3、4。归档后写入被拒，旧记录可读。重复提取处理 0 轮，草稿能定位原话。旧版本修改返回 409，驳回变更不升版，批准后可查第 3 版与清单。 |
| V0.4 协作、工具、追踪与预算 | 5 / 53 | 启用 MySQL 后有 3 个角色。甲方无工具，分析员有 3 个只读工具。查询没有插入采访消息。内置 DEMO 评测 25/25，茶饮场景 9/9。另把模型调用上限调为 2，三次调用的问答返回 429，下一次直接按编号查询成功。 |
| V0.5 应用接入与功能验收 | 4 / 47 | 真实示例应用完成绑定、连接检查、预约、同编号重放、冲突拒绝、取消和解除绑定。核对 15 项用例、清理回执、历史对比和需求版本关联。 |
| V0.6 故障演练 | 5 / 59 | 预检后执行重复提交、并发抢座、通知延迟。核对并发重叠、胜者、通知回执和清理结果。按第二次演练截止点复盘，第三题仍显示未执行。 |
| V1.0 复盘、计分和评审 | 6 / 88 | 查看事件来源、评分区间、正式成绩、评语、历史报告、JSON 对比和 Markdown 导出。切换模型配置后可回查原报告。茶饮店无对应验收套件时评分为 `UNSUPPORTED`，评语为 `SKIPPED`，没有生成报告。 |

### 三个容易误判的业务结果

- **覆盖率达到 100% 后仍可能要复测。** [项目复盘第 17 步](../dev-arena-server/project-review.http)中，变更后已重新关联用例，仍有 1 条新版需求未执行，返回 `RETEST_REQUIREMENTS`。
- **已得 85 分也可显示 100 分。** [评分练习](../dev-arena-server/project-score.http)没有变更时适用分为 85，验收和三题演练通过后为 85/85。提出申请时有 15 分待评，正式成绩暂为空。驳回申请也是有效处理，随后为 100/100。
- **评语变化不等于成绩变化。** [评审练习](../dev-arena-server/project-feedback.http)在同一份证据上分别生成 DEMO 和本机模拟的 LIVE 评语，两份报告的分项没有变化。生成 LIVE 评语只访问模拟模型一次，反复读取、比较、导出没有追加执行记录或报告。

## 明确复现的问题与处理顺序

<a id="sse"></a>

### P1　上游缺少完成信号时，残缺回答进入历史（V1.0.6 已修复）

**V1.0.5 复现**　历史里会出现用户看似已获完整回答的问答对。下一轮模型上下文会带上这段记录，分析员也可能据此生成草稿。

先向真实 JAR 提交一轮完整流式问答，确认 MySQL 有 2 条消息。再由[本机模拟服务](../scripts/backend-audit/provider.mjs)向相同会话返回一个仅含“前半段”的分片。两个适配器结果一致。

| 上游行为 | 客户端观察 | 执行状态 | 最终消息数 |
| --- | --- | --- | ---: |
| 正常内容和 `finish_reason=stop` | `delta … done` | `SUCCEEDED` | 首轮 2 |
| 明确返回 `finish_reason=length` | `delta … error`，`OUTPUT_TOKEN_LIMIT` | `FAILED` | 2 |
| 连接异常中断或分片 JSON 损坏 | `delta … error`，`MODEL_ERROR` | `FAILED` | 2 |
| 发完半句，未给结束原因，正常结束 HTTP 响应 | `delta → done` | `SUCCEEDED` | **4** |
| 发完半句，仅再给 `[DONE]`，未给结束原因 | `delta → done` | `SUCCEEDED` | **4** |

后四行分别从已有 2 条消息的新会话开始。另测客户端主动取消，执行状态为 `CANCELLED`，历史仍为 2 条，重试成功。

V1.0.5 中，[AgentActivity](../dev-arena-server/src/main/java/com/devarena/execution/model/AgentActivity.java) 的 `observe` 记录了明确的截断状态，流正常完成就执行 `complete`。[ChatService](../dev-arena-server/src/main/java/com/devarena/conversation/service/ChatService.java) 只要收到非空内容、预算检查通过且流正常完成，就会提交回答。[ChatController](../dev-arena-server/src/main/java/com/devarena/conversation/controller/ChatController.java) 随后发出 `done`。这里缺少对提供商明确完成状态的检查。

#### V1.0.6 复测

[原专项](https://github.com/duhaitao784-cmyk/DevArena/tree/e5a0e46c6e437dd673dde3fec2bd5461737439dc/scripts/backend-audit)的 4 个失败用例全部转为通过。扩展后的[回放脚本](../scripts/backend-audit/provider.mjs)在两个适配器上各跑 5 种异常，共 10 项通过。使用打包后的 JAR、临时 MySQL 和本机模拟服务，没有调用付费模型。

| 发出半句后的上游行为 | SSE 结束事件和错误码 | 提交结果 |
| --- | --- | --- |
| HTTP 正常结束、仅收到 `[DONE]`、仅补发用量，均无结束原因 | `error` · `MODEL_STREAM_INCOMPLETE` | 原 2 条消息不变 |
| `finish_reason=content_filter` | `error` · `MODEL_STREAM_INCOMPLETE` | 原 2 条消息不变 |
| `finish_reason=length` | `error` · `OUTPUT_TOKEN_LIMIT` | 原 2 条消息不变 |

- 每次只收到一个 `error`，没有 `done`。执行、步骤和模型调用均为 `FAILED`。有用量的保留最后一次有效累计值，未上报的显示 `null`。
- 每次失败后都在同一会话重试。正常回答以独立的空正文 `stop` 分片结束，再补发用量。客户端收到 `delta → delta → done`，总用量为 10，历史从 2 条增至 4 条。
- [MySQL 集成测试](../dev-arena-server/src/test/java/com/devarena/ProjectChatIT.java)验证失败后提取进度 `extractedThrough` 仍为 2，再次提取处理 0 轮，没有新模型调用。重试上下文不含残缺回答。
- 两种适配器另各做了 15 项边界检查。有效 `stop` 后正常关闭连接，即使未发送 `[DONE]` 也能成功。`stop` 后追加正文、重复结束或过滤后再发 `stop` 均拒绝。只有 `stop` 却没有正文的回答仍返回 `MODEL_ERROR`。
- 上游 500、连接中断和损坏分片均保留 `MODEL_ERROR`。客户端主动取消时记录为 `CANCELLED`，可在原会话重试。

<a id="first-turn"></a>

### P2　首轮失败重试或 ID 拼错时，可能意外创建新练习（V1.0.7 已提供保护）

**旧版本复现一**　在 `deepseek,mysql` 下让本机模型对同一条消息连续返回两次 HTTP 500。请求省略 `projectId` 和 `sessionId`，后端两次均返回 502 `MODEL_ERROR`，错误体仅有 `code` 和 `message`。数据库新增 2 个项目、2 个会话、0 条消息和 2 条执行记录。换成固定 `sessionId` 连试两次，只增加 1 个项目和 1 个会话，模型恢复后可在原会话写入完整问答。

**旧版本复现二**　已有项目时，把 `sessionId`、`projectId` 拼成 `sessionID`、`projectID`。[ChatRequest](../dev-arena-server/src/main/java/com/devarena/conversation/dto/ChatRequest.java) 接受了消息并按缺省值新建练习，返回 HTTP 200。在该轮测试中响应的项目编号从预期的 3 变成了 4。

#### V1.0.7 复测

[首轮重试专项](../scripts/backend-audit/provider.mjs)对 DeepSeek、OpenAI 两套适配器各测同步聊天、SSE 和联合采访，共 6 组。每组从一条无 ID 的模型失败请求开始，用返回的 `sessionId` 和 `firstTurnOnly: true` 重试。第二次仍失败，第三次经流式接口成功。再从原入口重复提交，核对执行记录和历史。模拟服务运行于本机，无须使用真实模型密钥。

| 验证项 | 实测结果 |
| --- | --- |
| 误传 `sessionID`、`projectID` 等字段或 URL 查询参数 | 400 `INVALID_REQUEST`，未建立 SSE。项目、会话、消息和执行记录数量不变，模型调用数为 0 |
| 首轮失败后连续重试 | 每组只创建 1 个项目、1 个会话。两次失败后仍无消息。成功时保存 2 条消息 |
| 主动取消、同步超时、流式超时和长度截断 | 两种适配器分别额外测试 4 种情况。未提交时消息数为 0，恢复重试后为 2，重复提交后仍为 2 |
| 成功响应丢失后重发 | 同步和联合采访返回 409，已建立的 SSE 仅发送 `error`。错误码为 `FIRST_TURN_ALREADY_COMMITTED`。没有重复调用模型、追加消息或重复提取 |
| 同一会话并发提交首轮 | 单实例中只有 1 次模型调用。另一请求得到 `SESSION_BUSY`。首轮完成后仍可正常追问 |
| 项目或场景不匹配 | 绑定前拒绝，不返回原会话、项目或执行标识。绑定后生成期间项目被归档时，返回 `PROJECT_ARCHIVED` 和恢复标识，消息没有写入 |
| 重启与跨实例恢复 | 在一个实例失败后换另一个实例重试，仍只有 1 个项目。后端重启并连接原数据库后能识别已提交的首轮 |

**带数据升级**　用 [V1.0.6](https://github.com/duhaitao784-cmyk/DevArena/tree/9a06b6a48c5d0392511d9d502e1714a3fb4bb594) 的 JAR 分别生成一段已有完整问答的会话和一段模型失败的空会话，再用 V1.0.7 连接原临时库。Flyway 保持 V10，启动后项目、会话、消息和执行数量不变。已有首轮被保护，空会话可重试。两段会话分别追加完整问答后，原有消息未被改写。

额外在共享 MySQL 的两个进程上同时发送受保护的首轮请求。模拟模型收到 2 次请求，最终一次成功、一次 409 `SESSION_BUSY`，只保存了一轮。单实例运行可以避免这次额外模型调用。详见[重试与使用边界](projects.md#first-turn)。

用 [chat-retry.http](../dev-arena-server/chat-retry.http) 可离线演练成功响应丢失、字段拼错和后续正常追问。

### V1.0.8 浏览器联调复测

在 [V1.0.7](https://github.com/duhaitao784-cmyk/DevArena/tree/4d3ae8ea6069293f9f27115e9fd073f3f46c51be) 上，浏览器的跨域预检返回 200 却没有允许来源。未知接口有时返回 HTML，流式接口方法错误时响应体可能为空。同步聊天要求 `Accept: application/xml` 时还复现了先保存回答、再返回 406 的情况。

- **来源和错误。** 在独立端口验证默认来源、清空列表与自定义来源。项目根目录和后端目录启动时均能读取临时 `.env` 中的来源。允许的网页能读到常见 HTTP 错误的 JSON，405 保留 `Allow`，415 提供 `Accept`。回调不返回跨域许可。`--check-web` 覆盖预检、10 条错误用例、真实 HTTP 流、消息回查与下载响应头。
- **逐条检查路由。** 在启用 MySQL 的临时实例上，对 `/api/v1` 下的 78 条路由分别验证允许的预检、未授权来源和错误方法。25 个写接口各用 XML、UTF-16、零权重和纯文本进行测试，100 次均返回 406 `NOT_ACCEPTABLE`。检查结束时，项目、会话、消息和执行记录仍为零。
- **网页实际读取。** 用独立的 Edge 159 测试配置，在同一台机器的不同回环端口运行网页和后端，完成 19 项检查。允许的页面读到分段回答、会话和执行标识、重复提交错误、报告位置与下载文件名。另一个端口上的页面无法读取列表、提交聊天或开流。测试没有使用外部模型或代理。
- **带数据升级。** 先在 V1.0.7 临时 MySQL 库中保存一轮问答，再启动 V1.0.8。Flyway 保持 V10。向建项、同步聊天、流式聊天和联合采访分别发送来源不允许、只接受 XML、只接受 UTF-16 的请求，12 次均未增加项目、会话、消息或执行记录。集成测试另行确认模拟模型请求次数不变。受保护的首轮重发返回 409，流式追问后原有两条消息保持不变，共有四条消息。

### 联调与部署边界

| 实测条件 | 观察 | 处理建议 |
| --- | --- | --- |
| 从 `http://localhost:5173` 对 `/api/v1/chat` 发起跨域预检 | V1.0.8 返回 200 和匹配的 `Access-Control-Allow-Origin` | 页面换端口后更新 `DEVARENA_CORS_ALLOWED_ORIGINS`，或用同源代理。 |
| 不启用 MySQL 时读项目，以及 GET 访问聊天接口 | V1.0.8 分别返回 404 `ENDPOINT_NOT_FOUND`、405 `METHOD_NOT_ALLOWED`。非法 JSON 仍返回 400 `INVALID_REQUEST` | 读取 `code` 与 `message`，网络异常和代理错误另行处理。 |
| 同一实例、同会话仍在生成 | 并发同步请求 409 `SESSION_BUSY`，流式收到 `error`。仅 1 次模型调用。取消后可继续 | 同一会话在途时禁用重复提交，异常后保留草稿。 |
| 两个实例共用 MySQL，同时对同一会话提问 | 模拟模型收到 2 次请求。最终 1 次成功、1 次 409，只增加 2 条消息。生成中归档时，迟到的写入被拒 | 目前保持单实例。多实例前补齐跨进程并发控制。 |
| 同一实例、同项目同时执行两次验收 | 1 次通过、1 次 409 `ACCEPTANCE_IN_PROGRESS`。两项目共用示例端口时，5 对并行验收均通过并清理 | 示例应用按项目隔离。新接入应用也要验证同样的隔离能力。 |
| 连接检查成功后关闭学员进程，再执行验收 | HTTP 200，`status=BLOCKED` | 显示阻塞与具体检查结果，待应用恢复后再执行。 |

## 持久化与规模检查

- **升级。** 在隔离库使用当前 JAR 的 Flyway 目标版本依次停在 V1、V9，最后恢复默认 V10。V1 直接写入互相关联的项目、会话、问答、需求和版本。V9 执行通知演练及变更审批。升至 V10 后，已有 11 张业务表的 `CHECKSUM TABLE` 结果一致，原始消息、需求、版本、演练和清单可回查。生成评审再重启，12 张业务表的校验值保持一致。该检查覆盖迁移脚本和代表性数据，未逐一运行每个旧版二进制。
- **示例应用和后端生命周期。** 一轮完整的接入、验收、演练与项目复盘回放共产生 10 份验收和 10 份演练报告。每轮 15 项验收全部通过，清理均为 `VERIFIED`。关闭学员应用、重启后端后，原评分一致，抽查同一项目事件中的 10 个不同来源链接均能读取。回查和生成评语未改写已有训练事实。
- **长记录。** 用聊天接口建立第一轮，在隔离库内批量追加同会话的成对消息，连续编号并让同批记录共享毫秒时间。1 万轮问答加 1 个建项和 1 个执行事件，按每页 100 条读取 101 页，得到 10,002 个不同事件 ID。切换类型沿用不匹配游标返回 400。提取首批处理 10 轮，游标到 20 且 `hasMore=true`。

| 本机 HTTP 读请求中位耗时 | 1 轮问答 | 1,000 轮 | 10,000 轮 |
| --- | ---: | ---: | ---: |
| 项目概览 | 18.2 ms | 20.7 ms | 52.5 ms |
| 项目评分 | 18.5 ms | 22.0 ms | 52.8 ms |
| 时间线首屏，最多 100 条 | 11.5 ms | 14.6 ms | 30.8 ms |

每种条件预热 1 次后串行测量 11 次，包含 HTTP、数据库及响应解析。造数只增加消息，未按相同比例增加模型执行、需求和报告。这些数值用于本机回归比较，不能外推并发吞吐量。

## 如何复测

如需从工作台验证项目访谈、需求变更、验收、演练和评审的衔接，可另跑 [V1.1.13 自习室全流程验收](workbench-acceptance.md#自动跑一遍)。以下命令用于复测后端基线。

本次从基线提交导出干净副本，在 Windows 11 使用 JDK 21.0.13.1、Maven 3.10.3、Docker、MySQL 8.4.13 和 Node.js 26.15.1。实际构建使用了已缓存依赖和本机 Maven，参数为 `-o -ntp -B "-Pmysql-it" clean verify`。以下提供从仓库根目录使用 Maven Wrapper 的等效步骤。若要保留本机 `target` 下的其他输出，请在独立检出中执行。

```powershell
# 先启动 Docker，JAVA_HOME 指向 JDK 21
Push-Location .\dev-arena-server
try {
    .\mvnw.cmd "-Pmysql-it" clean verify
    if ($LASTEXITCODE -ne 0) { throw "Maven 验证未通过" }
} finally {
    Pop-Location
}

# 可选的端到端验收使用 Node.js 22.16+，无须 npm install
node .\scripts\backend-audit\run.mjs

# V1.0.6 流式异常专项，预期 10 项通过，退出码为 0
node .\scripts\backend-audit\run.mjs --check-stream-end

# V1.0.7 首轮重试专项，预期 6 组通过，退出码为 0
node .\scripts\backend-audit\run.mjs --check-first-turn

# V1.0.8 跨域、HTTP 错误和浏览器示例解析
node .\scripts\backend-audit\run.mjs --check-web
node --test .\dev-arena-examples\web-client\chat.test.mjs
```

- 常规与集成结果分别在 `dev-arena-server/target/surefire-reports` 和 `failsafe-reports`。首次构建可能需要下载依赖或镜像。回放脚本只使用本机 `mysql:8.4`，若缺少可先执行 `docker pull mysql:8.4`。
- [回放入口](../scripts/backend-audit/run.mjs)会单独启动临时 MySQL、回环地址上的 JAR 和模拟服务。默认回放还会启动仓库学员应用。自动选择端口，正常退出时关闭这些进程并移除临时容器。不读取项目 `.env`，不连接开发库，不需要模型密钥。请仅在可信检出上运行，脚本会执行仓库内的 HTTP Client 响应断言。
- 26 份示例中有 244 个请求带响应脚本，其余由[回放器](../scripts/backend-audit/examples.mjs)检查状态、预期错误和关键业务结果。`project-feedback-live.http` 在回放中指向本机模拟模型，直接在 IDEA 执行该文件可能产生费用。
- 迁移分段、并发双实例、故障注入、长记录读数、带数据升级、逐条检查路由和 Edge 浏览器检查为额外实验。默认脚本只重跑示例和 4 个补充读取。`--check-web` 使用 Node.js 显式发送来源和预检头，真实浏览器仍需单独验证。
