# 项目评审报告

自习室项目只有一条待确认的需求时，评审员会建议先核对草稿。确认需求后，下一步会变成关联验收用例。想知道第一次评审为什么给出那条建议，可以打开**当时保存的报告**，同时看当时的分数区间、证据和原始评语。回看不请求模型，也不访问学员应用。

## 在工作台回查报告

打开「项目复盘 → AI 评审」。有报告时默认显示最近保存的一份。列表每页最多 6 份，按保存顺序倒排，时间以浏览器本地时区显示。可以组合筛选本地或真实评审、正式得分或分数区间。[手机上点「选择报告」](images/project-feedback-mobile-v1.1.11.png)可展开历史。

保存两份报告后，打开[评审对比](project-report-comparison.md#在工作台对比两次评审)核对成绩、失分和待评项的变化。可分别打开原报告，也可下载包含两次结果的 Markdown 成长报告。

- **找回同一次评审。** 从列表点选报告后，可复制浏览器地址或报告编号。也能在「事件时间线 → Agent 执行」中点「查看完整评审报告」。已归档项目同样可以回查。
- **区分当时和现在。** [这份 90.20 分的报告](images/project-report-v1.1.11.png)保留了评审时三次演练的结果。点「回看当时的演练」可查当轮记录。「查看当前评分」和需求、变更清单则反映当前进度。
- **保存副本。** 点「下载报告 · JSON」保存含编号、保存时间、格式版本、评分依据和评语的快照。浏览器在本地生成文件，不会重新执行评审。如果生成成功后历史列表暂时不可用，点「按编号读取完整报告」补齐保存时间后再下载。

如果后端返回评语但未确认保存结果，页面会提示下载**临时回执**。它包含报告编号和评审内容，未标注保存时间及格式版本。先下载，再点「按编号回查」。回查只读，找到同一份内容后恢复完整报告。未查到或内容不一致时，请保留临时回执，关闭页面后内存中的副本将丢失。

## 在 IDEA 里试一次

使用 JDK 21 构建后端，启用 `mysql` 启动。[Flyway](database.md) 自动升级数据库，保留已有项目、会话、执行记录、验收、演练历史和评审快照。V1.0.3 及以前的版本没有保存评语正文，旧评审无法补录。

已有报告时，把下面的 `42` 换成实际项目编号，直接运行两个 GET 请求。`demo,mysql` 和已配置的 `deepseek,mysql` 或 `openai,mysql` 都可以回看，无需切换到生成时的提供方。

```http
### 列出最近保存的 5 份报告
GET http://127.0.0.1:8080/api/v1/projects/42/review/reports?limit=5

### 打开最近保存的一份报告
GET http://127.0.0.1:8080/api/v1/projects/42/review/reports/latest
```

首次运行建议启用 `demo,mysql`，按顺序执行 [project-reports.http](../dev-arena-server/project-reports.http)。示例会新建并归档一个练习，不需要学员应用或模型密钥。**第 4 步会采访甲方，启用真实模型时这一步可能计费。**

| 步骤 | 操作 | 可以核对的结果 |
| --- | --- | --- |
| 1 至 3 | 在空项目上发起评审 | `SKIPPED` 有执行记录，报告列表为空 |
| 4、5 | 采访并在草稿阶段评审 | 已得 5 分，按适用的 85 分折算，下限为 5.88。优先审核草稿 |
| 6、7 | 确认需求后再次评审 | 已得 25 分，下限为 29.41。优先核对用例关联 |
| 8 至 10 | 分页查看摘要，再看最新一份 | 先显示第二份，往后翻一页可以找到第一份 |
| 11、12 | 归档，可先重启后端再按原地址查询 | 第一份的 `feedback` 与第 5 步响应一致 |
| 13、14 | 查执行详情和时间线 | 三次评审中两次有报告链接，历史查询不会产生新执行 |

## 生成和保存

向已有证据的项目发起一次[项目评审](project-feedback.md)。即使配置了真实模型，空对象也会在本地生成建议。

```http
POST http://127.0.0.1:8080/api/v1/projects/42/review/feedback
Content-Type: application/json

{}
```

当响应为 HTTP 200 且 `status=GENERATED` 时，响应体保持原有格式。下面是保存成功时的响应头示例。

```http
X-Execution-Id: 6af0e31d-a4bc-4d61-bec0-4283187f76be
X-Report-Id: 6af0e31d-a4bc-4d61-bec0-4283187f76be
Location: /api/v1/projects/42/review/reports/6af0e31d-a4bc-4d61-bec0-4283187f76be
Cache-Control: no-store
```

- 保存成功时，按 `Location` 读取报告。用相同编号查询 `GET /api/v1/projects/42/executions/{executionId}` 可以核对[执行用量](executions.md)。[时间线](project-review.md)的 `AGENT_EXECUTION` 事件用 `details.reportSource` 指向已保存的报告。
- `PARTIAL` 和 `SCORED` 都可以生成报告。提交两次会产生两个新编号，即使内容完全一致。`LIVE` 每次提交都可能计费。跳过、生成失败和平台的[固定用例评测](evaluations.md)不创建项目报告。
- `GET /review/score` 按当前证据[重新计算分数](project-scoring.md)，不保存报告。`GET /review/reports/latest` 返回最后保存的一份，后续需求变更不会改写它。模型等待期间项目发生变化时，本次保存的仍是发起评审时取得的评分。

## 查询接口

以下路径均接在 `/api/v1/projects/{projectId}/review` 之后。所有查询都限定项目，允许查看已归档项目。成功响应带 `Cache-Control: no-store`。

| 请求 | 用途 |
| --- | --- |
| `GET /reports` | 返回 `projectId`、摘要数组 `reports` 和翻页游标 `nextAfter`。没有历史时数组为空 |
| `GET /reports/latest` | 最近保存的一份完整报告，不接受查询参数 |
| `GET /reports/{reportId}` | 按完整 UUID 读取一份报告，不接受查询参数 |
| `GET /reports/compare` | [对比两次评审](project-report-comparison.md)。`fromReportId` 为先保存的报告，`toReportId` 为后保存的报告 |
| `GET /reports/compare/document` | 使用相同的两个参数下载 Markdown 对比文档 |

列表按写入时分配的自增编号倒序排列，时间相同也有固定顺序。只读取摘要，包含报告编号、保存时间、模式、提供方、评分规则版本、评分状态、分数或区间。`status` 取自评分状态，`PARTIAL` 只有 `range`，`SCORED` 只有 `score`。

| 列表参数 | 取值 |
| --- | --- |
| `mode` | `DEMO` 或 `LIVE`，省略时包含两种 |
| `status` | `PARTIAL` 或 `SCORED` |
| `limit` | 每页 1 至 100 条，默认 20 条 |
| `after` | 上一页的 `nextAfter`。保持筛选条件不变，`null` 表示已到末页 |

例如 `GET /api/v1/projects/42/review/reports?mode=LIVE&status=PARTIAL&limit=1` 可找最近一份真实模型生成的待评报告。翻页时追加 `&after={nextAfter}`。切换筛选条件时从第一页开始，已翻过的页面不会因为新生成的报告而重复出现。

要对比最近两份报告，取第一页的 `reports[1].reportId` 作为起点、`reports[0].reportId` 作为终点。[IDEA 示例](../dev-arena-server/project-report-comparison.http)第 11 至 13 步会取出两个编号、查看对比并导出。两份报告无需相邻，也可以分别来自本地评审和真实模型。

## 读懂快照

| 详情字段 | 含义 |
| --- | --- |
| `reportId`、`projectId`、`createdAt` | 报告编号、所属项目、保存时间。并发评审按保存顺序查询 |
| `formatVersion` | 存储格式版本，当前为 `1`。评分规则版本保存在 `feedback.assessment.rulesVersion` |
| `feedback` | 生成时返回的完整评审，含模式、提供方、评语、优点和下一步建议 |
| `feedback.delivery` | 可选的[交付快照与练习](delivery-review.md)。仍使用快照格式 1。旧报告没有该字段时按原样读取，后续返工、通过或收到新来信都不会改变它 |
| `feedback.assessment` | 当时的场景版本、四个维度、七项指标、分数或区间、核验摘要、问题及来源 |

评语和汇总依据保存在本机 MySQL 中，数据库备份也会包含这些内容。没有额外复制访谈全文、需求原文、模型提示词、上游原始响应或 API Key。报告中的 `source` 保留原路径，带具体编号的验收和演练仍可回查，需求清单等动态页面显示打开时的最新状态。

## 常见问题

| 响应 | 处理方式 |
| --- | --- |
| 400 `INVALID_REQUEST` | 核对项目编号、完整 UUID、筛选条件和页大小。每个参数只传一个非空值 |
| 404 `PROJECT_NOT_FOUND` | 核对项目编号 |
| 404 `PROJECT_REPORT_NOT_FOUND` | 本项目还没有报告，或报告、游标不属于本项目。先查列表 |
| 500 `PROJECT_REPORT_INVALID` | 校验失败或快照格式不受支持。保留原记录核对数据库和后端版本，接口不会重算覆盖 |
| 503 `PROJECT_REPORT_SAVE_FAILED` | 评审已经生成，暂时无法确认是否保存成功。先保留响应中的 `feedback` 和 `reportId`，恢复后按编号查询。不要自动重发 `LIVE`，以免重复计费 |

[报告服务](../dev-arena-server/src/main/java/com/devarena/review/ProjectReportHistory.java)在评审完成后保存快照。执行监控独立写入，指标写入异常时仍可从报告列表找到已保存的内容。具体查询与校验见[数据库指南](database.md)、[历史报告集成测试](../dev-arena-server/src/test/java/com/devarena/ProjectReportIT.java)和[真实模式模拟测试](../dev-arena-server/src/test/java/com/devarena/ProjectFeedbackLiveIT.java)。
