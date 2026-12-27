# 预约通知延迟演练

顾客刚点完提交，迟迟没有收到确认消息。此时刷新“我的预约”，能查到这笔预约吗？稍后收到的消息指向同一笔预约吗？

V0.6.4 的 `booking-03` 会让自习室应用把预约通知发到 DevArena 内置的本机模拟服务。**服务收到有效通知后才开始计时，默认等待 3 秒再生成送达回执。** 平台在等待期间查询预约，送达后再查一次，最后核对座位占用并清理。整个流程不调用大模型，也不会发送短信或邮件。

## 在 IDEA 中运行

1. 启动 [MySQL](database.md)，用 JDK 21 运行后端。`demo,mysql` 和已经配置好的 `deepseek,mysql` 都可以。数据库沿用 V9，无需修改 `.env`。
2. 在仓库根目录另开终端执行 `java .\dev-arena-examples\learner-app\LearnerApp.java`。自习室示例默认监听 `8081`，把通知发给本机 `8080` 上的后端。只接入可以创建和取消测试预约的训练应用。
3. 打开 [notification-delay.http](../dev-arena-server/notification-delay.http)，按顺序运行。这个文件会创建独立的项目，无需先运行其他请求文件。

| 步骤 | 预期结果 |
| --- | --- |
| 1 至 3 | 绑定学员应用并检查连接，清单中包含 `RESERVATION_NOTIFICATION` |
| 4 至 5 | 执行一轮[正常验收](acceptance.md)，预检中 `booking-03` 为 `READY` 且 `executionEnabled=true` |
| 6 | 等待约 3 秒，检查 `status=PASSED`、`code=NOTIFICATION_DELAY_VERIFIED`、`triggered=true` 和 `cleanup.status=VERIFIED` |
| 7 | 再查询本轮预约，确认已经取消 |
| 8 至 10 | 筛选演练摘要、核对送达回执、确认正常验收仍只有一轮。学员应用关停后也能查历史 |

后端如果监听 `8090`，同步修改请求文件里的 `baseUrl`，并用以下命令启动学员应用。`learner.notificationPort` 指向**后端**，与学员应用自身监听的端口不同。

```powershell
java "-Dlearner.notificationPort=8090" .\dev-arena-examples\learner-app\LearnerApp.java
```

从 V0.6.3 升级时，请重新构建并重启后端，重启自习室示例应用。新版示例的 `applicationVersion` 为 `0.3.0`。**已有项目应重新[检查连接](integration.md)，再运行正常验收和[预检](incidents.md)**，让新清单和验收基线对应同一个接入版本。旧应用和使用 `"-Dlearner.notificationPort=0"` 启动的示例仍可完成正常验收、重复提交和并发抢座。此时第三题会提示 `DEPENDENCY_UNAVAILABLE`。

## 在已有项目启动演练

先查询 `GET /api/v1/projects/{projectId}/incidents/preflight`。找到 `booking-03`，确认允许执行。把顶层的 `integrationVersion`、`catalogRevision` 和 `latestRunId` 填入下面的请求。示例中的编号和版本需要换成你实际读到的值。

```http
POST /api/v1/projects/{projectId}/incidents/booking-03/run
Content-Type: application/json

{
  "integrationVersion": 2,
  "catalogRevision": 1,
  "acceptanceRunId": "17aa335f-3463-47e1-8790-725e47ea4a67"
}
```

每次执行都会发起一笔新的测试预约。平台开始前重新核对预检结果，且同一后端进程中同一项目的验收和演练互斥。延迟时长由 [incidents.yml](../dev-arena-scenarios/study-room/incidents.yml) 中的 `plan.delayMs` 控制，允许 100 至 5000 毫秒。调整外部配置时递增目录 `revision`，重启后端并重新预检。请求体不能指定时长、通知地址或预约内容。

## 自己实现学员应用

沿用[自习室接入协议](study-room.md)的四个业务接口。第五个清单值 `RESERVATION_NOTIFICATION` 表示应用能够主动发出预约通知。实现下面的行为后再声明它。

1. 仅当本轮 `POST /dev-arena/v1/study-room/reservations` 带有 `X-DevArena-Notification-Token` 时启用模拟通知。这个头由平台生成，只发送给本轮接入的应用。正常预约、正常验收和其他演练均不携带。
2. 首次创建成功后，让预约可查询，退出占用的锁或事务，异步提交通知并及时返回 `201`。`200` 重放、座位冲突和其他失败都不应再发送通知。通知调用失败时，已确认的预约仍应可查询。
3. 把首次创建返回的完整 `CONFIRMED` 预约 JSON 原样发给**同一个后端进程**，带上相同的临时请求头。后端仅在启用 `mysql` 时开放这个接口。示例固定使用 IPv4 回环地址，端口由本地配置，禁用代理和重定向。避免记录临时标识，不要将它写入 URL、数据库或用户响应。

以下是接口形状。直接复制示例不会生成有效的演练会话。

```http
POST http://127.0.0.1:8080/dev-arena/v1/mock/notifications
Content-Type: application/json
X-DevArena-Notification-Token: <本轮创建请求中的值>

{
  "projectId": 7,
  "reservationId": "booking-67",
  "requestId": "notice-12",
  "customerId": "guest-12",
  "seatId": "S001",
  "date": "2030-06-02",
  "startTime": "09:00",
  "endTime": "10:00",
  "status": "CONFIRMED"
}
```

通知体上限为 4096 字节。模拟服务核对项目、请求号、顾客、座位、时段和预约状态。延迟结束时，返回 HTTP 200 和如下回执。`DELIVERED` 表示模拟服务生成了送达回执，无法证明真实顾客打开了消息。示例的通知请求超时为 10 秒，覆盖允许的最长延迟。

```json
{
  "receiptId": "b9472845-eea2-42c0-b57b-86943b6f8f64",
  "reservationId": "booking-67",
  "status": "DELIVERED"
}
```

会话仍有效时，相同通知共用同一个计时任务和回执，另一个预约编号会返回 `409 NOTIFICATION_CONFLICT`。缺少请求头、重复请求头、附带查询参数或 JSON 格式错误返回 400。非本机来源返回 403。未找到会话、会话过期或预约归属不符返回 404。演练结束后，临时标识失效，历史报告不会保留它。

在同一个项目下对照其他题目、查看历次结果变化或导出报告，可以使用[故障演练综合复盘](incident-review.md)。

## 读懂演练报告

`attempts[0]` 是创建预约的结果。`notification` 里的时间点以同一轮通知会话的开始为零，单位为纳秒。`receivedNanos` 和 `confirmedNanos` 谁先出现都可以。要通过，等待期间的回查必须在两者之后、送达之前完成。

| 证据 | 怎样核对 |
| --- | --- |
| `receivedNanos`、`deliveredNanos` | 模拟服务收到有效通知和生成回执的时刻。相减换算成整毫秒得到 `actualDelayMs`，应至少达到 `delayMs` |
| `confirmedNanos`、`checkedNanos` | 平台核实创建回执和第一次预约查询结果的时刻 |
| `receiptId`、`reservationId` | 模拟送达编号和通知指向的预约号。预约号必须与实际创建的记录一致 |
| `reservationDuringDelay`、顶层 `queriedReservation` | 分别为等待期间、送达后查到的预约。两者都要与创建回执一致，状态为 `CONFIRMED` |
| `seatOccupied`、`cleanup` | 送达后座位已被占用。取消并复查后，应看到 `verifiedCancelled=1` 和 `seatCheck=AVAILABLE` |

`triggered=true` 只证明平台测到了所要求的延迟。结合 `status` 和 `code` 判断结果。

| 状态与代码 | 如何排查 |
| --- | --- |
| `PASSED / NOTIFICATION_DELAY_VERIFIED` | 延迟、预约、座位和清理均已核实 |
| `BLOCKED / NOTIFICATION_NOT_OBSERVED` | 创建成功后在[接入超时](integration.md#调整本机端口和超时)内没有收到有效通知。检查后端端口、请求头和预约字段 |
| `BLOCKED / NOTIFICATION_DELAY_UNVERIFIED` | 缺少有效的延迟送达回执，无法确认故障触发 |
| `BLOCKED / NOTIFICATION_WINDOW_MISSED` | 回查完成时通知已送达。检查学员应用查询耗时，或适当增加目录中的延迟 |
| `FAILED / CONFIRMATION_AFTER_NOTIFICATION` | 平台在送达后才拿到成功回执。检查预约线程是否同步等待通知 |
| `FAILED / NOTIFICATION_MISMATCH` | 通知中的预约号与创建回执不一致 |
| `FAILED / PENDING_RESERVATION_MISMATCH` | 等待期间回查到的预约与创建回执不一致 |
| `FAILED / RESERVATION_MISMATCH` 或 `SEAT_STILL_AVAILABLE` | 送达后预约发生变化，或原座位仍可选 |

如果创建请求已经超时，平台可能根本收不到 `201`，此时按写入结果未知处理。即便收到了通知，也只允许自动取消通过创建回执确认归属的预约。遇到 `cleanup.status=REVIEW_REQUIRED`，先按 `cleanup.pending` 的顾客和请求号核对学员应用。业务检查通过但清理不完整时，结果为 `BLOCKED / CLEANUP_REQUIRED`。

用 `GET /api/v1/projects/{projectId}/incidents/runs?incidentId=booking-03` 筛选历史，再用 `GET /api/v1/projects/{projectId}/incidents/runs/{runId}` 查看当时的完整报告。若收到 `503 INCIDENT_SAVE_FAILED`，保留返回的 `report` 并按编号核实，避免重复发起。可在 [NotificationIT](../dev-arena-server/src/test/java/com/devarena/NotificationIT.java) 查看真实回环调用、延迟异常、清理和历史验证用例。
