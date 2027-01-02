# DevArena 本地数据库

V1.3.5 使用 V15 保存[回归批次](regression-batches.md)，每次实际复测仍使用一份[单题回执](regression-practice.md)。错题从已有交付记录推导，升级不改写历史，不自动复测。升级前备份开发库，保留数据卷。使用 JDK 21 重新构建并启用 `mysql` 启动后端，Flyway 会按顺序执行缺少的迁移。使用 Docker 请按[演示和实战升级步骤](local-demo.md#停止恢复与升级)操作。无需手动执行 SQL。

V1.0.4 新增 `project_review_report`，按项目保存每次成功生成的[评审报告](project-reports.md)。[项目评审员](project-feedback.md)生成的建议和当时的评分可以一起回看。`agent_execution` 仍只记录本次执行的指标。单独的[项目评分](project-scoring.md)、[项目复盘与事件时间线](project-review.md)和[故障演练复盘](incident-review.md)都是只读查询。

V13 新增 `client_delivery`，保存每次专项检查、清理和业务反馈。升级前已交付的任务保留原验收凭证，不回填试订或模型记录。

V12 新增 `client_change_task`，并为 `requirement_change_request` 增加可空的 `client_task_id`。历史变更保留，旧验收不会自动补发来信。

V11 在 `requirement_change_request` 保存申请时的规则来源、原上限和新上限，在 `acceptance_run` 保存当轮的 `max_days_ahead` 和 `rule_change_id`。场景默认值的来源为 0。旧报告的两个字段均为 `NULL`，旧申请的文字不会自动转换为规则。

[自习室预约](study-room.md)的座位、预约和请求编号由学员应用管理。DevArena 保存接入信息、验收回执和演练报告。重启示例应用会清空其中的内存预约，已保存的两类报告仍能查询。升级前未留存的报告无法自动补录。

## 首次启动

1. 启动 Docker，在仓库根目录执行以下 PowerShell 命令。已有 `.env` 时保留原文件。

```powershell
if (-not (Test-Path -LiteralPath .\dev-arena-server\.env)) {
    Copy-Item -LiteralPath .\dev-arena-server\.env.example -Destination .\dev-arena-server\.env
}
```

2. 编辑 `dev-arena-server/.env`。为 `DEVARENA_DB_PASSWORD` 和 `DEVARENA_DB_ROOT_PASSWORD` 分别填写不同的随机密码，建议使用密码管理器生成至少 32 位的随机字母和数字，避免两种配置文件解析器对特殊字符的处理差异。只在本机文件中填写密码。
3. 在同一个文件里设置 `spring.profiles.active=demo,mysql`。使用真实模型时改为 `deepseek,mysql` 或 `openai,mysql`，并配置对应的 API Key。保留一个模型 Profile 即可。
4. 在仓库根目录启动 [Compose 中的 MySQL 服务](../deploy/compose.yaml)。默认复用本机的 `mysql:8.4` 镜像，缺失时 Docker 会拉取它。

```powershell
docker compose --env-file dev-arena-server/.env -f deploy/compose.yaml up -d --wait mysql
docker compose --env-file dev-arena-server/.env -f deploy/compose.yaml ps
```

5. 确认状态为 `healthy`。在 IDEA 里重新加载 [Maven 项目](../dev-arena-server/pom.xml)，选择 JDK 21，运行 [DevArenaApplication](../dev-arena-server/src/main/java/com/devarena/DevArenaApplication.java)。工作目录可选仓库根目录或 `dev-arena-server`。如果希望由 `.env` 选择 Profile，将 IDEA 的 **Active profiles** 留空，并检查是否有启动参数或环境变量覆盖它。

## 连接与验收

在 IDEA 的 Database 工具窗口中添加 MySQL 数据源，或在其他数据库客户端中填写以下参数。

| 参数 | 默认值 |
| --- | --- |
| Host | `127.0.0.1`，只监听本机回环地址 |
| Port | `13306`，映射到容器的 `3306` |
| Database | `devarena` |
| User | `devarena_app` |
| Password | 本机 `.env` 中的 `DEVARENA_DB_PASSWORD` |
| JDBC 加密连接 | `sslMode=REQUIRED` |

后端使用[数据源配置](../dev-arena-server/src/main/resources/application-mysql.yml)中的应用账号。容器首次初始化时使用 root 密码，后端连接无需 root。若端口已被占用，修改 `DEVARENA_DB_PORT`，重新执行上面的 `up` 命令，再重启后端。

首次启动后，在 SQL 控制台执行以下查询。

```sql
SHOW TABLES;
SELECT version, script, success FROM flyway_schema_history ORDER BY installed_rank;
```

也可以直接在仓库根目录用 PowerShell 7 调用容器内的客户端。

```powershell
docker compose --env-file dev-arena-server/.env -f deploy/compose.yaml exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql --protocol=TCP -h 127.0.0.1 --ssl-mode=REQUIRED -u "$MYSQL_USER" -D "$MYSQL_DATABASE" -e "SHOW TABLES; SELECT version, script, success FROM flyway_schema_history;"'
```

可看到十六张业务表和 `flyway_schema_history`。十五条迁移记录的 `success` 都应为 `1`，分别对应 [V1 建表脚本](../dev-arena-server/src/main/resources/db/migration/V1__create_training_tables.sql)、[V2 需求提取脚本](../dev-arena-server/src/main/resources/db/migration/V2__track_requirement_extraction.sql)、[V3 变更申请脚本](../dev-arena-server/src/main/resources/db/migration/V3__add_requirement_change_requests.sql)、[V4 执行记录脚本](../dev-arena-server/src/main/resources/db/migration/V4__record_agent_executions.sql)、[V5 预算快照脚本](../dev-arena-server/src/main/resources/db/migration/V5__snapshot_execution_budget.sql)、[V6 学员应用接入脚本](../dev-arena-server/src/main/resources/db/migration/V6__bind_learner_applications.sql)、[V7 验收报告脚本](../dev-arena-server/src/main/resources/db/migration/V7__store_acceptance_runs.sql)、[V8 需求与用例关联脚本](../dev-arena-server/src/main/resources/db/migration/V8__link_requirements_to_acceptance.sql)、[V9 演练报告脚本](../dev-arena-server/src/main/resources/db/migration/V9__record_incident_runs.sql)、[V10 项目评审报告脚本](../dev-arena-server/src/main/resources/db/migration/V10__store_project_review_reports.sql)、[V11 预约上限与验收快照脚本](../dev-arena-server/src/main/resources/db/migration/V11__apply_booking_window_changes.sql)、[V12 甲方来信脚本](../dev-arena-server/src/main/resources/db/migration/V12__add_client_change_tasks.sql)、[V13 交付回执脚本](../dev-arena-server/src/main/resources/db/migration/V13__add_client_delivery_receipts.sql)、[V14 回归练习脚本](../dev-arena-server/src/main/resources/db/migration/V14__store_regression_runs.sql) 和 [V15 批量复测脚本](../dev-arena-server/src/main/resources/db/migration/V15__store_regression_batches.sql)。重启后端时 Flyway 会校验已应用的迁移，当前版本不变时不会重复建表。

按顺序执行 [projects.http](../dev-arena-server/projects.http) 的第 1 至 6 个请求后，可用以下只读查询核对项目、会话和完整消息数。一次成功问答产生两条消息，流式分片不单独计数。

```sql
SELECT p.id AS project_id, p.name, p.scenario_id, c.session_id,
       COUNT(m.id) AS message_count, MAX(m.sequence_no) AS last_sequence
FROM project p
JOIN conversation c ON c.project_id = p.id
LEFT JOIN message m ON m.conversation_id = c.id
GROUP BY p.id, p.name, p.scenario_id, c.id, c.session_id
ORDER BY c.id DESC
LIMIT 20;
```

## 如何从一段采访追溯到一条需求

例如，学员在自习室预约项目中问王经理怎样处理重复预约。一条回复可以作为多条需求的来源，每条需求单独维护版本。

| 表 | Java 类型 | 记录的内容与约束 |
| --- | --- | --- |
| `project` | `Project` | 一次练习。保存项目名、场景 ID、场景版本和状态。场景内容仍由 YAML 管理。 |
| `conversation` | `Conversation` | 一个项目可以有多段会话。外部 `session_id` 区分大小写且全局唯一。`extracted_through` 记录已分析的最后一条消息序号，初始为 0。 |
| `message` | `ChatMessage` | 学员或甲方的一条完整消息。读取时按会话内的 `sequence_no` 排序，同一会话内序号不能重复。 |
| `requirement` | `Requirement` | 需求的类型、内容、状态和版本。`source_message_id` 指向来源消息，`source_quote` 是甲方的连续原话。同一项目的非空引文唯一，旧记录可为空。 |
| `requirement_change` | `RequirementChange` | 每次变更后的 JSON 对象快照、变更类型和可选原因。同一需求的同一版本只能有一条记录。 |
| `requirement_change_request` | `RequirementChangeRequest` | 已确认需求的变更申请，记录依据版本、完整方案、原因、影响、可选引文、决定和生效版本。 |
| `agent_execution` | `ExecutionDetail` | 一次执行一行。项目必填，会话可空。摘要列用于筛选和统计，`steps` 保存按顺序排列的角色、模型与工具调用指标，`budget` 保存当时的执行预算。 |
| `project_integration` | `IntegrationRecord` | 每个项目至多一条接入记录。保存端口、接入版本和最近检查结果。检查失败清空旧清单，解除绑定只保留项目、版本和未绑定状态。 |
| `acceptance_run` | `AcceptanceReport` | 一次完成的验收对应一行，`run_id` 唯一。摘要列保存版本、状态和用例计数，`evidence` 保存所选座位、时段、逐项结果和清理回执。`requirement_snapshot` 保存开始时的需求和关联，旧报告为 `NULL`，当时无已确认需求则为 `[]`。 |
| `requirement_acceptance` | `RequirementCases` | 按项目、需求编号、需求版本和套件版本保存整组 `case_ids`。清空时保留空数组和递增的 `mapping_version`。两个复合外键分别校验项目归属与需求历史版本。 |
| `incident_run` | `IncidentReport` | 每次完成的演练保存一行。摘要记录题号、目录版本、触发情况、结论和清理状态。`report` 保留当时的逐次回执、预约回查和座位检查结果。抢座还保留每位顾客的请求编号、时间窗口、共同在途时间和获胜者序号。通知演练的 `notification` 保存实测时长、各观察时刻、送达回执编号、预约编号和等待期间的预约状态，不保存临时通知标识。`(project_id, acceptance_run_id)` 引用同一项目下的正常验收。 |
| `client_change_task` | [ClientTask](../dev-arena-server/src/main/java/com/devarena/clienttask/ClientTask.java) | 来信、原规则、基准验收、专属会话和最终交付凭证。当前任务进度按关联申请、用例和最新报告读取。 |
| `client_delivery` | [DeliveryReceipt](../dev-arena-server/src/main/java/com/devarena/clienttask/DeliveryReceipt.java) | 项目、任务、交付次数为主键。项目与平台报告编号唯一。`receipt` 为当次业务检查、清理、反馈与时段的 JSON 快照。 |
| `regression_run` | [RegressionRun](../dev-arena-server/src/main/java/com/devarena/clienttask/RegressionRun.java) | 项目、任务、检查项、练习次数为主键，`run_id` 唯一。外键关联当时失败的交付，`receipt` 保存规则、接入、检查与清理结果。独立练习的 `batch_attempt` 为空。 |
| `regression_batch` | [RegressionBatch](../dev-arena-server/src/main/java/com/devarena/clienttask/RegressionBatch.java) | 项目和批次序号为主键，批次编号在项目内唯一。`plan` 保存选题顺序、当时条件和上次比较依据。通过项目和 `batch_attempt` 关联实际练习，跳过的题不生成练习回执。 |
| `project_review_report` | [ProjectReport](../dev-arena-server/src/main/java/com/devarena/review/ProjectReport.java) | 每份报告一行。`project_id` 引用训练项目，`report_id` 与本次评审的执行编号相同且唯一。`feedback` 保存完整评分、经过校验的评语以及可选的 `delivery` 交付表现和建议。`format_version` 标识快照格式，`rules_version` 标识评分规则。 |

复合外键把项目 ID 一并纳入会话和消息的关联，防止跨项目引用。已有子记录时，数据库会拒绝直接删除父记录。业务文本使用 `utf8mb4`，时间按 UTC 保存。

不同的版本号各有用途。`acceptance_run.suite_version` 标识验收标准，`application_version` 和 `integration_version` 分别标识学员应用和接入快照。`project.scenario_revision` 记录练习采用的场景版本，`requirement.version` 标识当前需求版本，`requirement_acceptance.mapping_version` 只在关联集合变化时递增，Flyway 版本只跟踪数据库结构。需求服务在同一个事务内保存草稿、第一版 `CREATED` 快照和提取进度。

执行 [requirements.http](../dev-arena-server/requirements.http) 中的第 1 至 5 个请求后，可用以下 SQL 核对每条草稿的来源和初始状态。

```sql
SELECT r.id AS requirement_id, r.kind, r.status, r.version,
       c.session_id, m.sequence_no, r.source_quote,
       rc.change_type, rc.snapshot ->> '$.status' AS initial_status
FROM requirement r
JOIN message m ON m.project_id = r.project_id AND m.id = r.source_message_id
JOIN conversation c ON c.id = m.conversation_id
JOIN requirement_change rc ON rc.requirement_id = r.id AND rc.version = 1
ORDER BY r.id DESC
LIMIT 20;
```

执行 [review.http](../dev-arena-server/review.http) 后，可用以下只读查询核对版本、审核原因和每一版的需求状态。每次成功操作会同时更新 `requirement` 并追加一条 `requirement_change` 记录。示例中最新一版为 5，状态为 `CONFIRMED`。

```sql
SELECT r.project_id, r.id AS requirement_id, r.version AS current_version,
       rc.version, rc.change_type, rc.reason,
       rc.snapshot ->> '$.status' AS status_at_version,
       rc.snapshot ->> '$.description' AS description_at_version
FROM requirement r
JOIN requirement_change rc ON rc.requirement_id = r.id
ORDER BY r.id DESC, rc.version DESC
LIMIT 20;
```

## 核对变更申请与生效版本

执行 [change-requests.http](../dev-arena-server/change-requests.http) 后，以下查询可对照提案前的描述、拟议描述和批准后的描述。示例中两份申请都基于第 2 版，只有获批的申请关联到第 3 版。

```sql
SELECT cr.id, cr.project_id, cr.requirement_id, cr.status,
       cr.base_version, cr.applied_version,
       cr.window_base_change_id, cr.window_from_days, cr.window_to_days,
       base.snapshot ->> '$.description' AS before_description,
       cr.proposed_description,
       applied.snapshot ->> '$.description' AS applied_description,
       cr.reason, cr.impact, cr.decision_reason
FROM requirement_change_request cr
JOIN requirement_change base
  ON base.requirement_id = cr.requirement_id AND base.version = cr.base_version
LEFT JOIN requirement_change applied
  ON applied.requirement_id = cr.requirement_id AND applied.version = cr.applied_version
ORDER BY cr.id DESC
LIMIT 20;
```

`pending_slot` 是生成列，仅当申请待审时为 1。它与需求 ID 组成唯一索引，同一条需求最多存在一份待审申请。申请结束后该列为 `NULL`，可以保留多次协商记录。外键将依据版本和生效版本关联到同一条需求的快照，另用复合外键限制引用的消息和需求必须属于本项目。

`pending_window` 与项目 ID 组成另一个唯一索引，同一项目最多有一份调整上限的待审申请。下面的只读查询可以追溯验收当时的规则及审批来源。

```sql
SELECT a.project_id, a.run_id, a.max_days_ahead, a.rule_change_id,
       cr.requirement_id, cr.applied_version, cr.window_from_days, cr.window_to_days
FROM acceptance_run a
LEFT JOIN requirement_change_request cr
  ON cr.project_id = a.project_id AND cr.id = a.rule_change_id
ORDER BY a.id DESC
LIMIT 20;
```

## 核对甲方来信与交付

只读查询不会生成来信。项目与事件种类、项目与规则来源分别有唯一约束。会话、两份验收和关联申请均使用包含项目编号的外键。专属会话在学员首次联系时创建，来信原文单独保存，不作为一轮访谈写入消息表。

```sql
SELECT t.id, t.kind, t.base_change_id, t.from_days, t.to_days,
       t.baseline_run_id, t.conversation_id, r.id AS request_id, r.status,
       t.delivered_run_id, t.delivered_at
FROM client_change_task t
LEFT JOIN requirement_change_request r ON r.project_id = t.project_id AND r.client_task_id = t.id
WHERE t.project_id = 1
ORDER BY t.id DESC, r.id DESC;
```

将 1 换成自己的项目编号。驳回再提交后，一封来信可有多份申请。工作台按最近一份计算进度，交付前还会核对新版需求的两项边界关联与最新报告。查询结果中的 `delivered_run_id` 只在学员完成交付后写入。

```sql
SELECT task_id, attempt, run_id, status,
       receipt->>'$.feedback.focus' AS focus,
       receipt->>'$.feedback.source' AS feedback_source,
       receipt->>'$.inspection.cleanup.status' AS cleanup_status
FROM client_delivery
WHERE project_id = 1
ORDER BY task_id DESC, attempt DESC;
```

开始试订前以短事务写入 `REVIEWING`，执行应用请求和可选的模型调用期间不持有项目行锁。结束时再次核对交付依据，在同一个事务中保存回执，并在通过时写入交付凭证、检查下一封来信。返工和待核实的记录保留原编号。DevArena 按本机单实例运行，启动时将上次未完成的交付标为 `BLOCKED`，不重发下单或取消请求。遇到中断请按[清理提示](client-delivery.md#读懂结果和清理提示)核对。

## 核对 Agent 调用次数与用量

执行 [executions.http](../dev-arena-server/executions.http) 后，把下面的项目 ID 换成采访响应里的 `chat.projectId`。对照执行记录接口的 `summary`，如果整个项目都没有上报用量，`total_tokens` 应为 `NULL`。

```sql
SELECT COUNT(*) AS execution_count,
       COALESCE(SUM(model_calls), 0) AS model_calls,
       COALESCE(SUM(tool_calls), 0) AS tool_calls,
       COALESCE(SUM(reported_calls), 0) AS reported_calls,
       SUM(total_tokens) AS total_tokens
FROM agent_execution
WHERE project_id = 1;
```

[ExecutionMapper](../dev-arena-server/src/main/java/com/devarena/execution/mapper/ExecutionMapper.java) 在写入时把摘要、步骤与预算快照保存到同一行。列表和汇总只查询摘要列。执行 ID 对应响应头 `X-Execution-Id`，按项目和执行 ID 查详情时才读取 `steps` 和 `budget`。V4 之前的聊天历史没有执行记录。V4 的执行仍可查阅，`budget` 为 `NULL`，不会用当前配置补填。

## 核对评审报告和执行记录

运行 [project-reports.http](../dev-arena-server/project-reports.http) 后，将 `@project_id` 换成第 1 步返回的项目编号。这次练习会产生三条评审执行记录，其中一次跳过，两次生成报告。

```sql
SET @project_id = 1;
SELECT e.execution_id, e.status, e.model_calls, r.report_id, r.created_at,
       r.mode, r.provider, r.rules_version, r.score_status, r.score, r.minimum, r.maximum
FROM agent_execution e
LEFT JOIN project_review_report r
  ON r.project_id = e.project_id AND r.report_id = e.execution_id
WHERE e.project_id = @project_id AND e.operation = 'REVIEW_PROJECT'
ORDER BY e.id;
```

[报告写入与查询](../dev-arena-server/src/main/java/com/devarena/review/ProjectReportMapper.java)使用单条 INSERT 保存已生成的 JSON 文本，保持分值的小数精度。MySQL 从快照生成摘要列，约束项目归属、评审模式和分数范围。列表按 `(project_id, id)` 倒序翻页，只取摘要。详情读取时核对报告编号和正文的 SHA-256 校验值，用于发现意外损坏。

执行监控独立写入，指标写入失败不影响已保存的报告。核对所有报告请直接查询 `project_review_report` 或访问[报告列表](project-reports.md)。评语会随数据库备份保留。

对比时，[ProjectReportMapper.pair](../dev-arena-server/src/main/java/com/devarena/review/ProjectReportMapper.java)用一条查询按项目和两个报告编号读取快照，复用报告详情的正文校验，按 `id` 升序确定先后。同一毫秒保存的两份报告也有确定的顺序。生成 JSON 或 Markdown 时不会更新业务表或增加执行记录。

## 核对演练和正常验收

运行 [incident-review.http](../dev-arena-server/incident-review.http)、[incident-run.http](../dev-arena-server/incident-run.http)、[seat-race.http](../dev-arena-server/seat-race.http) 或 [notification-delay.http](../dev-arena-server/notification-delay.http) 后，可用以下只读查询核对每次演练的结论、清理状态和当时参考的验收编号。多次演练可以参考同一轮验收。V9 为 `acceptance_run` 增加项目和验收编号的联合唯一索引，原有验收结果保留。

```sql
SELECT i.project_id, i.incident_id, i.run_id, i.triggered,
       i.status, i.code, i.cleanup_status,
       JSON_LENGTH(i.report, '$.attempts') AS attempts,
       i.report ->> '$.race.overlapNanos' AS overlap_ns,
       i.report ->> '$.race.winnerNumber' AS winner_number,
       i.report ->> '$.notification.actualDelayMs' AS notification_delay_ms,
       a.run_id AS acceptance_run_id, a.status AS acceptance_status
FROM incident_run i
JOIN acceptance_run a ON a.project_id = i.project_id AND a.run_id = i.acceptance_run_id
ORDER BY i.id DESC
LIMIT 20;
```

复盘使用[只读事务](../dev-arena-server/src/main/java/com/devarena/incident/IncidentReviewService.java)，不会写入汇总表或更新原始报告。[复盘查询](../dev-arena-server/src/main/java/com/devarena/incident/IncidentRunMapper.java)按项目、正常验收编号和演练目录版本限定范围，再按题号分组。指定截止编号时先按 `incident_run.id` 限定上界。窗口函数定位每题的最近一次、前一次及清理警告，只有最近一次读取完整报告并校验证据。列表的分页参数不影响复盘。

## 核对项目复盘

[项目概览](../dev-arena-server/src/main/java/com/devarena/review/ProjectReviewService.java)在同一个只读事务中读取会话、需求、变更申请、执行摘要、最近一次验收和对应的演练结果。使用 `REPEATABLE_READ`，从读取项目开始固定这次请求的数据库快照。[时间线](../dev-arena-server/src/main/java/com/devarena/review/ProjectEventMapper.java)按来源分别限制候选条数，再合并排序，不需要迁移或补建事件表。两份响应都只在查询时生成。

运行 [project-review.http](../dev-arena-server/project-review.http) 后，可以用下面的查询核对时间线中的三个需求版本。把项目编号换成本次实际值。第 3 版会同时指向最初的回答和变更申请，`applied_version` 应等于版本号。

```sql
SET @project_id = 1;
SELECT r.id AS requirement_id, r.source_message_id, v.version, v.change_type,
       v.snapshot->>'$.status' AS version_status, v.created_at,
       cr.id AS change_request_id, cr.applied_version, cr.decided_at
FROM requirement r
JOIN requirement_change v ON v.requirement_id = r.id
LEFT JOIN requirement_change_request cr
  ON cr.project_id = r.project_id AND cr.requirement_id = r.id AND cr.applied_version = v.version
WHERE r.project_id = @project_id
ORDER BY r.id, v.version;
```

## 代码与测试

项目、会话和需求等业务表使用实体和继承 `BaseMapper` 的接口，例如 [Project](../dev-arena-server/src/main/java/com/devarena/project/entity/Project.java) 和 [ProjectMapper](../dev-arena-server/src/main/java/com/devarena/project/mapper/ProjectMapper.java)。MySQL 生成自增主键和时间戳。插入后可从实体获取主键，需读取数据库默认值时可按主键重新查询。

[需求问答工具](tools.md)使用单独的 [RequirementLookupMapper](../dev-arena-server/src/main/java/com/devarena/requirement/mapper/RequirementLookupMapper.java)。两个查询都带项目 ID 条件。查历史时通过 `requirement` 关联 `requirement_change`，只读取标题、描述、状态等业务字段。问答只新增执行记录，不修改会话、提取进度或需求版本。

项目使用 MyBatis-Plus 的 Spring Boot 4 Starter，以及 Spring Boot 的 Flyway Starter 和 `flyway-mysql` 模块。[MyBatis-Plus 安装说明](https://baomidou.com/getting-started/install/) · [Spring Boot 数据库初始化说明](https://docs.spring.io/spring-boot/how-to/data-initialization.html)

已经应用的迁移应保留原样。表结构变化时，在 [db/migration](../dev-arena-server/src/main/resources/db/migration/) 下新增 `V16__简短描述.sql` 等后续脚本，由 Flyway 按版本执行。

在 `dev-arena-server` 目录运行以下命令。使用本机 Maven 时可将 `.\mvnw.cmd` 换成 `mvn`。

| 命令 | 覆盖范围 |
| --- | --- |
| `.\mvnw.cmd clean verify` | 常规测试和打包，无需启动 Docker。 |
| `.\mvnw.cmd "-Pmysql-it" clean verify` | 额外运行 [DatabaseIT](../dev-arena-server/src/test/java/com/devarena/DatabaseIT.java)、[ProjectChatIT](../dev-arena-server/src/test/java/com/devarena/ProjectChatIT.java)、[RequirementExtractionIT](../dev-arena-server/src/test/java/com/devarena/RequirementExtractionIT.java)、[RequirementReviewIT](../dev-arena-server/src/test/java/com/devarena/RequirementReviewIT.java)、[ChangeRequestIT](../dev-arena-server/src/test/java/com/devarena/ChangeRequestIT.java)、[InterviewWorkflowIT](../dev-arena-server/src/test/java/com/devarena/InterviewWorkflowIT.java)、[RequirementToolsIT](../dev-arena-server/src/test/java/com/devarena/RequirementToolsIT.java)、[ExecutionIT](../dev-arena-server/src/test/java/com/devarena/ExecutionIT.java)、[ExecutionBudgetIT](../dev-arena-server/src/test/java/com/devarena/ExecutionBudgetIT.java)、[ProjectIntegrationIT](../dev-arena-server/src/test/java/com/devarena/ProjectIntegrationIT.java)、[StudyRoomIT](../dev-arena-server/src/test/java/com/devarena/StudyRoomIT.java)、[AcceptanceIT](../dev-arena-server/src/test/java/com/devarena/AcceptanceIT.java)、[CoverageIT](../dev-arena-server/src/test/java/com/devarena/CoverageIT.java)、[IncidentRunIT](../dev-arena-server/src/test/java/com/devarena/IncidentRunIT.java)、[SeatRaceIT](../dev-arena-server/src/test/java/com/devarena/SeatRaceIT.java)、[NotificationIT](../dev-arena-server/src/test/java/com/devarena/NotificationIT.java)、[IncidentReviewIT](../dev-arena-server/src/test/java/com/devarena/IncidentReviewIT.java)、[ProjectReviewIT](../dev-arena-server/src/test/java/com/devarena/ProjectReviewIT.java)、[ProjectScoreIT](../dev-arena-server/src/test/java/com/devarena/ProjectScoreIT.java)、[ProjectFeedbackIT](../dev-arena-server/src/test/java/com/devarena/ProjectFeedbackIT.java)、[ProjectFeedbackLiveIT](../dev-arena-server/src/test/java/com/devarena/ProjectFeedbackLiveIT.java)、[ProjectReportIT](../dev-arena-server/src/test/java/com/devarena/ProjectReportIT.java) 和 [ProjectReportComparisonIT](../dev-arena-server/src/test/java/com/devarena/ProjectReportComparisonIT.java)，要求 Docker 可用。 |

`mysql-it` 是 Maven 的集成测试开关，`mysql` 是应用运行时的 Spring Profile。集成测试用 Testcontainers 启动独立的 MySQL 容器，使用随机端口和临时密码，结束后清理。无需提前启动开发库或配置模型密钥。

## 停止与恢复

停止后端后，可以从仓库根目录暂停数据库。

```powershell
docker compose --env-file dev-arena-server/.env -f deploy/compose.yaml stop mysql
```

再次执行首次启动的 `up -d --wait mysql` 命令即可恢复。数据保存在 Docker 命名卷 `devarena_mysql-data` 中。请保留该卷和对应密码。已有数据卷时，仅修改 `.env` 无法重设库内账号密码，轮换密码时需同步更新 MySQL 账号、`.env` 和容器配置。

如需脱离 Docker 运行，移除 `spring.profiles.active` 中的 `,mysql` 并重启后端。例如 `demo` 可完全离线演示，`deepseek` 使用真实模型且无需数据库。此时只读写进程内会话。重新启用 `mysql` 后可以继续使用原来的数据库记录，两种模式的历史不会相互合并。
