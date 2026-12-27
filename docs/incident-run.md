# 重复提交演练与报告

顾客第一次点预约后没有看到结果，又点了一次。学员应用收到两次一模一样的请求，会怎样处理第二次？`booking-01` 会实际调用本项目绑定的自习室应用。平台保存第一次回执供核实和清理，模拟顾客在看不到结果时直接重试。

## 在 IDEA 中跑一次

1. 用 JDK 21 启动后端，启用 [MySQL](database.md)。`demo,mysql` 或已配置的 `deepseek,mysql` 均可，演练不会调用模型。已有 V8 数据库会自动升级到 V9。
2. 在仓库根目录另开终端，执行 `java .\dev-arena-examples\learner-app\LearnerApp.java`。默认使用本机端口 `8081`。请只接入可创建和取消测试预约的训练应用。
3. 打开 [incident-run.http](../dev-arena-server/incident-run.http)，按顺序运行 10 个请求。这份脚本会新建独立项目，无需提前运行其他请求文件。

| 步骤 | 观察什么 |
| --- | --- |
| 1 至 3 | 创建项目、绑定示例应用、检查连接，取得最新接入版本 |
| 4 至 5 | [正常验收](acceptance.md)完成后，预检应显示 `booking-01` 满足前置条件且可执行 |
| 6 | 真实运行演练，核对两次回执、回查到的有效预约、座位占用和结束后的清理结果 |
| 7 | 向学员应用再查一次原预约，此时应为 `CANCELLED` |
| 8 至 10 | 筛选演练摘要、读取当时的完整报告，并核实正常验收仍只有原来的一轮 |

正常示例的第一条回执是 HTTP `201`，记录为 `CREATED`，第二条是 HTTP `200`，记录为 `REPLAYED`。两次的 `reservation.reservationId` 相同。`queriedReservation.status=CONFIRMED` 是**清理前**的回查结果，`seatOccupied=true` 表示原座位已从该时段的空位列表中消失。`cleanup.verifiedCancelled=1`、`cleanup.seatCheck=AVAILABLE` 和 `cleanup.status=VERIFIED` 则表明**清理后**已核实取消且座位恢复。

## 在已有项目执行

先调 `GET /api/v1/projects/{projectId}/incidents/preflight`，在 `incidents` 数组中按 `id` 找到目标题。检查该题的 `executionEnabled`。只有题目满足[前置条件](incidents.md)且平台已支持执行，才会返回 `true`。要模拟不同顾客同时选座，请看[并发抢座指南](seat-race.md)。要确认顾客等待消息时预约是否已生效，请看[通知延迟指南](notification-delay.md)。

从同一次预检复制 `integrationVersion`、`catalogRevision` 和 `latestRunId`，最后一个值传给 `acceptanceRunId`。以下为示例，实际编号和版本以自己的项目为准。

```http
POST /api/v1/projects/12/incidents/booking-01/run
Content-Type: application/json

{
  "integrationVersion": 2,
  "catalogRevision": 1,
  "acceptanceRunId": "e199090c-0602-46b3-827b-c7379f8e90dc"
}
```

请求中的三个字段用于核对预检时的版本和验收依据。通过检查后，平台为每一轮生成新的 `runId`、`customerId` 和 `requestId`。同一轮内的所有提交复用同一请求号。调用者不能指定请求次数、顾客、座位、目标地址或任意动作。

一次正常验收已经包含基础重试检查。演练会用新请求独立重现顾客操作。它只引用正常验收的编号，不会改变[验收历史](acceptance-history.md)、需求覆盖情况或下次预检采用的验收报告。

## 实际执行顺序

1. [IncidentRunService](../dev-arena-server/src/main/java/com/devarena/incident/IncidentRunService.java) 取得本项目的执行权，重新预检并比对版本和最近验收编号。读事务结束后再访问学员应用。同一个后端进程内，同一项目一次只能运行一轮正常验收或演练。这项保护只在单实例生效。
2. [StudyRoomIncidentRun](../dev-arena-server/src/main/java/com/devarena/incident/StudyRoomIncidentRun.java) 按门店时区选择明天的一个营业时段，取学员应用返回的第一个空座。业务请求沿用[自习室接口](study-room.md)和接入版本校验。应用清单或绑定变化时停止操作。
3. [RetryCreateExecutor](../dev-arena-server/src/main/java/com/devarena/incident/RetryCreateExecutor.java) 首次创建取得有效的 `201` 后，直接用原请求号、顾客、座位和时段再次创建。两次创建之间不查询预约，也不更换请求号。[目录](../dev-arena-scenarios/study-room/incidents.yml)中的 `attempts` 包含首次提交，默认 2 次，可设为 3 次。发现重复创建、回执冲突或不确定的写入结果时提前停止。
4. 所有回执一致后，回查预约全部字段并检查座位占用。报告只能证明学员应用经由这些接口展现的行为。平台不会访问学员数据库，无法排除被接口完全隐藏的额外记录。
5. [TrialBookings](../dev-arena-server/src/main/java/com/devarena/acceptance/TrialBookings.java) 只清理由本轮有效 `201` 确认创建的预约。取消前先比对回查结果，取消后复查状态，最后验证座位释放。只有 `200` 回执的未知预约留给人工核对。演练开始 30 秒后停止发起新的测试步骤，已经发出的请求和必要的清理仍可能耗时。
6. 清理结束后将完整报告写入 `incident_run`。报告保留当时的版本、题目、每次提交的回执和用时、回查结果及清理证据。平台不保存原始 HTTP 正文、外部异常详情或内部演练计划。

## 怎样读结果

以下判定适用于重复提交。完成并成功保存时返回 HTTP 200。先看 `status` 和 `code`，再核对 `triggered`、`attempts` 和 `cleanup`。

| `status` | 含义 | 常见 `code` |
| --- | --- | --- |
| `PASSED` | 首次创建、全部重试、回查、占座和清理都有一致的证据 | `RETRY_VERIFIED` |
| `FAILED` | 已触发重复提交，学员应用的行为与契约冲突 | 再次返回 201 的 `DUPLICATE_CREATION`、重试预约不一致的 `REPLAY_MISMATCH`、座位仍可选的 `SEAT_STILL_AVAILABLE` |
| `BLOCKED` | 缺少触发条件、写入无法确认，或原本可通过但清理仍需核实 | `NO_AVAILABLE_SEAT`、`UNEXPECTED_REPLAY`、`APPLICATION_TIMEOUT`、`CLEANUP_REQUIRED` |

- `triggered=true` 表示第二次提交收到了可核实的业务回执，包括明确的业务拒绝。例如第一次就收到 `409 SEAT_CONFLICT` 时还没有形成重试，结果为 `BLOCKED`。若第一次已创建，第二次返回同一错误，则判为 `FAILED`。
- `attempts[].httpStatus` 只记录有效业务回执。写入超时、回执损坏或绑定变化导致结果未知时可能为 `null`。模拟顾客没看到第一次结果时，平台实际保留了首份有效回执。真实写入结果未知时，平台会停止继续提交。
- `cleanup.status=REVIEW_REQUIRED` 时，先按 `cleanup.pending` 中的顾客、请求号和预约号核对原应用，再检查 `seatCheck`。待核对清单为空时，仍可能有座位未恢复。不要取消其他顾客的预约。若已有明确的业务失败，报告同时保留 `FAILED` 和未解决的清理状态。`NOT_NEEDED` 表示本轮没有需要清理或复核的写入。

## 拒绝执行和保存异常

- HTTP 400 表示参数缺失、格式不对或带有额外字段。不存在的项目或题目返回 404。
- HTTP 409 且为 `INCIDENT_CATALOG_CHANGED`、`INTEGRATION_VERSION_CONFLICT` 或 `ACCEPTANCE_BASELINE_CHANGED` 时，重新预检并核对变化。`INCIDENT_EXECUTION_UNAVAILABLE` 表示当前没有该动作的执行逻辑。若返回预检中的阻塞原因，请按[预检指南](incidents.md)处理。
- `ACCEPTANCE_IN_PROGRESS` 或 `INCIDENT_IN_PROGRESS` 表示同一项目已有任务运行，等待完成后重新预检。启动前拒绝的请求不会创建演练报告。
- HTTP 503 且为 `INCIDENT_SAVE_FAILED` 时，演练已执行，平台无法确认保存结果。保留响应中的 `report`，按 `report.runId` 查询历史并核对清理情况。切勿直接重发 POST。若客户端在执行期间断开，先查看历史和学员应用记录。进程意外退出时可能来不及保存报告或清理。

## 查看历史

以下接口都在 `mysql` 下可用。查询只读取本项目保存的报告。学员应用关停、项目归档、解除绑定或调整目录后，仍可查询当时的结果。

| GET 路径 | 返回 |
| --- | --- |
| `/api/v1/projects/{projectId}/incidents/runs` | 按保存顺序从新到旧返回摘要。可组合 `incidentId`、`status`、`cleanupStatus` 筛选。清理状态可选 `VERIFIED`、`NOT_NEEDED`、`REVIEW_REQUIRED`。`offset` 从 0 开始，`limit` 默认 50，可取 1 至 100 |
| `/api/v1/projects/{projectId}/incidents/runs/{runId}` | 查询完整报告。来自其他项目的编号按未找到处理。历史报告证据不完整时返回 `INCIDENT_REPORT_INVALID` |

报告中的 `baseline.acceptanceRunId` 可用于回查[正常验收报告](acceptance-history.md)。数据库中的关联关系和查询示例见[数据库指南](database.md)。

用 `GET /api/v1/projects/{projectId}/incidents/review?asOfRunId={runId}` 可以回看本次演练结束时其他题目的结果。省略参数查看当前复盘。如何定位回归、导出 Markdown 和核对早期清理警告，见[综合复盘指南](incident-review.md)。

## 运行自动化测试

在 `dev-arena-server` 目录下执行 `mvn "-Dtest=RetryCreateExecutorTest" test`，无需启动数据库即可检查三次提交、检测到重复创建时提前停止，以及第三次提交前接入版本变化的情况。

[IncidentRunIT](../dev-arena-server/src/test/java/com/devarena/IncidentRunIT.java) 使用独立 MySQL 容器和示例应用进程，覆盖正常回执、请求超时、错误重放、清理失败、执行互斥及报告保存。启动 Docker 后执行 `mvn "-Pmysql-it" clean verify` 可运行完整测试。
