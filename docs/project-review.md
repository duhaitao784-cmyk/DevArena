# 项目复盘与事件时间线

王经理确认了可预约的日期范围，学员应用的 15 项检查全部通过。后来，双方把需求标题改成“按门店当地日期计算可提前预约的范围”。这时应该如何回答“现在的需求验证过了吗”？

**第 2 版有验收证据。批准变更后，第 3 版需要重新关联用例，再次执行验收。** 两次检查边界相同，版本仍需要分开核对。为第 3 版关联用例后，需求覆盖率可以达到 100%，此时实际通过的需求仍是 0 条。

## 在浏览器里体验

从 V1.1.9 起，打开[项目工作台](../dev-arena-web/README.md#项目复盘与事件时间线)，进入「项目复盘」。先看[项目概览](images/project-review-v1.1.9.png)里的整轮验收和待验收需求，再沿时间线回查。

1. 选「访谈问答」，打开王经理关于预约范围的回答。选择「需求版本」可以看到草稿和确认后的版本。
2. 切回「全部事件」，选中当时的自动验收，点「本轮覆盖」核对验收时使用的需求版本。演练事件可以打开原报告和对应验收。
3. 查看变更申请时，提交事件展示当时的方案和原版本。审批事件给出批准后生效的版本或驳回意见。打开[第 3 版快照](images/project-review-mobile-v1.1.9.png)能看到初次访谈引文和关联变更。

![事件列表和已保存的第 1 轮问答](images/project-timeline-v1.1.9.png)

概览、事件列表和选中事件的原记录分开读取。事件详情只在对应项目内回查。保存过评审的执行可以再读摘要，整个查阅过程只使用 GET 请求。

收到王经理来信后，项目概览还会显示[甲方交付表现](delivery-review.md)。按来信展开，分别点击未通过和已通过的次数，回到当时的专项回执。时间线可以查看每一次尝试，包括待核实的试订。

## 查看自己的项目

启用 `mysql` 后，从 [项目列表](projects.md) 取得项目编号，把下面的 `{projectId}` 换成实际数值。已归档的项目也可以查看。

| GET 路径 | 用途 |
| --- | --- |
| `/api/v1/projects/{projectId}/review` | 查看项目概览和待核对项 |
| `/api/v1/projects/{projectId}/review/events` | 按时间顺序浏览已保存的事件 |
| `/api/v1/projects/{projectId}/review/events?type=REQUIREMENT_VERSION&limit=10` | 只看各条需求的版本和原始出处 |

两个接口只读。不会重新调用模型、连接学员应用、创建预约、重新发起验收或写入项目。响应使用 `Cache-Control: no-store`。要查看分数及计算依据，使用独立的[项目评分接口](project-scoring.md)。[项目评审](project-feedback.md)会增加一条 `REVIEW_PROJECT` 执行记录，时间线可回查用量和状态。`/api/v1/evaluations` 下的[固定用例评测](evaluations.md)用于检查平台 Agent 行为，统计范围独立。

### 在 IDEA 中复现

从 V0.6.5 升级时，使用 JDK 21 重新构建并重启后端即可。启用 `mysql` 后 [Flyway 自动升级数据库](database.md)，无需改动 `.env`、升级学员应用或重跑已有报告。

要从零开始体验，请使用 `demo,mysql` 和[本机自习室示例](study-room.md)，顺序运行 [project-review.http](../dev-arena-server/project-review.http)。第 1 步会新建独立项目，在真实模型模式下可能产生费用。第 8、10 步分别执行验收和重复提交演练，会产生测试预约与清理请求。请只接入训练应用。第 10 步结束后可以关停学员应用。

| 示例步骤 | 发生的事 | 概览或事件中能查到的证据 |
| --- | --- | --- |
| 1 至 2 | 采访并提取草稿 | 一轮完整问答，一条草稿，没有已确认需求，覆盖率为空 |
| 3 至 11 | 确认第 2 版，分配用例，执行验收和一题演练 | 15 项检查通过，1 条需求通过，1 题演练通过，2 题未执行 |
| 12 至 13 | 提交变更 | 1 份待审申请，第 2 版的通过结果仍有效 |
| 14 至 15 | 批准变更 | 第 3 版未分配用例，`coverage.uncovered=1` |
| 16 至 17 | 为第 3 版关联相同的用例 | `coverage.coverageRate=100`，`notRun=1`，`passed=0` |
| 18 至 21 | 连续读两页，再按类型筛选 | 11 个事件，包含一封甲方来信和 3 份需求版本。第 3 版关联本次申请，可回查快照 |

## 如何阅读项目概览

先看 `findings`。每项包含稳定的 `code`、中文提示 `message` 和当前项目内的 `source`。给后端地址拼上 `source` 即可通过 GET 核对依据。`source` 已从 `/api/v1` 开始。提示按清理警告、采访与需求、验收和演练等情况展示。没有提示只说明这些检查没有发现待核对项。

| 字段 | 统计范围 |
| --- | --- |
| `project` | 项目编号、当前名称和状态、创建时的场景版本 |
| `interviews` | 有完整问答的会话数 `conversations`、问答轮数 `turns`、已分析轮数 `analyzed` 和待分析轮数 `pending`。仅统计同一会话内相邻成对的提问与回答 |
| `executions` | 本项目全部已保存的 [Agent 执行摘要](executions.md)。重试、跳过和单独提取按各自状态统计，不会增加问答轮数 |
| `requirements` | 每条需求只统计当前版本。`confirmedWithSource` 表示保留原消息编号及引文的已确认需求数，后续修改仍须核对变更依据 |
| `changes` | 按申请单统计待审、批准和驳回的数量。同一份申请的提交与处理在时间线上分别出现 |
| `history` | 全程的验收与演练报告数，以及原始回执为 `REVIEW_REQUIRED` 的报告数。后续通过不会抹去警告，请通过原报告核对实际处置情况 |
| `delivery` | 自习室的[交付统计](delivery-review.md#统计口径)和逐封来信的失败、修复依据。没有来信时列表为空，其他场景不提供该统计 |
| `verification` | 当前可采用的验证结果。使用最近保存的一轮验收，不会跳过新的失败去找旧的通过记录 |

### 区分整轮结果、需求和演练

`verification.state` 说明验收报告是否适用于当前项目。

| 状态 | 如何解读 |
| --- | --- |
| `CURRENT` | 接入、应用、场景、套件和项目预约规则一致。查看 `acceptance.status` 才能确定通过、失败或阻塞 |
| `NOT_RUN` | 有适用套件，尚未保存验收报告 |
| `STALE` | 接入失效、版本不匹配或[项目已批准新的预约上限](booking-window-changes.md)。仅保留 `latestRunId` 供核对，`acceptance` 为空 |
| `NO_SUITE` | 如茶饮店项目，当前没有适用的验收套件 |
| `SCENARIO_UNAVAILABLE` | 项目创建时的场景版本不可用。仍可查阅已保存的事件和原报告 |

- `verification.acceptance` 中的通过数按检查项计算。当前版本会核对逐项结果与摘要，数据矛盾时停止生成概览。
- `verification.coverage` 按已确认的需求计算。分配用例后才计入 `covered`。关联版本或需求版本变化会使旧证据失效。没有已确认需求时，概览的覆盖率为 `null`，原[覆盖接口](coverage.md)仍沿用 0。V7 的报告缺少需求快照时会提示 `NO_SNAPSHOT`，整轮结果仍可核对。
- `verification.incidents` 按匹配的验收编号和演练目录版本汇总，每道题只取最后一次结果。`runCount` 是这轮保存的报告数，`total` 是题数。重新验收后，新一轮演练从未执行开始。用 `asOfRunId` 查看对应的[故障复盘](incident-review.md)。
- 不支持的场景或原场景版本不可用时，三个验证对象均为空。一次概览内的记录取自同一个数据库快照，调用结束后新提交的操作在下次查询中可见。

## 沿事件找到原记录

每个事件都带有 `eventId`、`type`、`occurredAt`、`title`、`status`、`source` 和 `details`。没有独立结果的事件允许 `status` 为空。列表只给出定位信息，消息正文、变更说明和预约回执留在原接口。

| `type` | `source` 指向的记录 |
| --- | --- |
| `PROJECT_CREATED` | 项目详情。事件时间是创建时间，详情中的名称和归档状态以当前值为准 |
| `AGENT_EXECUTION` | 执行详情，包括操作、步骤、用量与结果。有已保存的[项目评审报告](project-reports.md)时，`details.reportSource` 给出报告地址。回看报告不会新增事件 |
| `INTERVIEW_TURN` | 对应的两条问答。`details.answerMessageId` 用于核对需求和变更引用 |
| `REQUIREMENT_VERSION` | 变更后的版本快照。`originalMessageId` 保留初次采访出处，`changeRequestId` 标记批准该版的申请 |
| `CHANGE_REQUESTED` | 提交时所依据的需求版本，事件状态始终为 `PENDING` |
| `CHANGE_DECIDED` | 同一申请的审批结果，批准显示生效版本，驳回保留原版本。申请的 `sourceMessageId` 可指向另一次采访 |
| `ACCEPTANCE_RUN` | 当时的验收报告和清理结果 |
| `INCIDENT_RUN` | 当时的演练报告。`details.acceptanceRunId` 可关联到对应验收 |
| `CLIENT_TASK` | 来信列表。按 `details.taskId` 找到对应来信，`baselineRunId` 标识触发来信的验收报告 |
| `CLIENT_DELIVERY` | 对应尝试的专项回执。`details` 提供 `taskId`、`attempt` 和 `runId`。旧版凭证状态为 `LEGACY`，`attempt` 为空，回查来信列表 |

### 翻页和时间语义

1. `limit` 默认 50，范围 1 至 100。可用单个 `type` 筛选。每个参数只能出现一次。
2. `nextAfter` 非空时，把原值传入下一页的 `after`，保留原筛选条件。切换类型时从第一页开始。`nextAfter=null` 表示已到末页。
3. 时间为 UTC。执行、验收、专项试订和演练采用开始时间，只有旧版凭证的交付采用原交付时间，问答采用甲方回答的保存时间，其余事件使用创建或决定时间。首次采访可能在系统自动建项前就已启动。相同毫秒内按来源固定顺序和表内编号排序，无法由此断言跨表操作的真实因果顺序。
4. 每次读取只包含已提交记录。翻页期间刚写入的长任务可能开始得更早，待它结束后请从第一页刷新。项目改名、归档、接入和用例关联没有完整的操作流水，时间线不会用最后更新时间补造这些事件。需要核对旧关联时，使用 `GET /api/v1/projects/{projectId}/acceptance/runs/{runId}/coverage`。

### 常见返回

- `400 INVALID_REQUEST` 表示编号、类型、分页参数有误，或向概览传了不支持的参数。
- `404 PROJECT_NOT_FOUND` 表示项目不存在，`404 PROJECT_EVENT_NOT_FOUND` 表示当前项目内找不到游标对应的事件。
- `500 ACCEPTANCE_REPORT_INVALID`、`500 INCIDENT_REPORT_INVALID` 或 `500 DELIVERY_RECEIPT_INVALID` 表示报告缺少必要证据或字段相互矛盾。请保留原记录，先核对时间线和报告编号，避免盲目重发写请求。
