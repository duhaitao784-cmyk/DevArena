# 并发抢座演练

两位顾客都想订同一天、同一时段的同一个座位。顾客 A 说自己先点了提交，顾客 B 却先拿到预约号。怎样判断是否超卖？

V0.6.3 的 `booking-02` 会向本机训练应用并发发送独立的预约请求。平台核对请求时间、每位顾客收到的业务回执、实际预约归属和座位占用，最后取消本轮确认创建的测试预约。**只有一人创建成功、其他人都收到座位冲突，而且并发、回查、清理证据都齐全，演练才能通过。**

## 在 IDEA 中体验

1. 启动 [MySQL](database.md) 和后端，用 JDK 21 和 `demo,mysql` 即可。已配置的 `deepseek,mysql` 也能运行。演练不调用模型。从 V0.6.2 升级只需重新构建并重启后端，数据库保持 V9。
2. 在仓库根目录另开终端，执行 `java .\dev-arena-examples\learner-app\LearnerApp.java`。示例默认监听本机 `8081`。请只接入允许创建和取消测试预约的训练应用。
3. 在 IDEA 中按顺序运行 [seat-race.http](../dev-arena-server/seat-race.http)。脚本可以独立使用，无需先运行其他请求文件。

| 步骤 | 要检查的结果 |
| --- | --- |
| 1 至 3 | 创建独立训练项目、绑定学员应用、检查连接 |
| 4 至 5 | [正常验收](acceptance.md)完成后，`booking-02` 的 `status` 为 `READY` 且 `executionEnabled` 为 `true` |
| 6 | 发起并发抢座。查看 `race`、`attempts`、`queriedReservation`、`seatOccupied` 和 `cleanup` |
| 7 至 8 | 再向应用查询获胜者的预约和原时段空位。预约应为 `CANCELLED`，座位应恢复可选 |
| 9 至 11 | 查询本项目的演练摘要和完整报告，确认正常验收仍只有一轮。学员应用关停后也能读历史 |

在同一个项目下对照其他题目、查看历次结果变化或导出报告，可以使用[故障演练综合复盘](incident-review.md)。

## 在已有项目执行

先调用 `GET /api/v1/projects/{projectId}/incidents/preflight`。检查该题的前置条件和执行开关，按[预检指南](incidents.md)处理缺少的能力或未通过的检查。把同一次预检中的 `integrationVersion`、`catalogRevision` 和 `latestRunId` 填入下方请求。最后一项填写在 `acceptanceRunId` 字段中。

```http
POST /api/v1/projects/12/incidents/booking-02/run
Content-Type: application/json

{
  "integrationVersion": 2,
  "catalogRevision": 1,
  "acceptanceRunId": "e199090c-0602-46b3-827b-c7379f8e90dc"
}
```

以上为示例值。每次调用都会产生一轮新演练。客户端不能指定人数、座位、目标地址或顾客身份。默认两人参加。维护者可在外部 [incidents.yml](../dev-arena-scenarios/study-room/incidents.yml) 设置 `booking-02` 的 `plan.participants` 为 2 至 4，递增目录 `revision` 后重启后端并重新预检。仅修改演练目录时，原来符合条件的验收记录仍可使用。

## 读懂一份报告

假设 `race.winnerNumber=2`，两次请求的时间如下。序号按顾客排列，和请求完成的先后无关。时间来自 `attempts[].participant`，以这一批请求共用的起点为零，单位为纳秒。

| 顾客序号 | `startedNanos` | `responseNanos` | `httpStatus` | `code` |
| --- | ---: | ---: | ---: | --- |
| 1 | 100000 | 2400000 | 409 | `SEAT_CONFLICT` |
| 2 | 300000 | 1800000 | 201 | `CREATED` |

两次请求最晚在 300000 纳秒时开始，最早在 1800000 纳秒时收到响应头。共同在途时间为 1500000 纳秒，即 1.5 毫秒。

```text
overlapNanos = max(0, 最早收到响应头的时间 - 最晚开始发送的时间)
```

- `race.participants` 是计划人数。`race.overlapNanos` 为 `null` 表示时间记录不全，等于 0 表示没有共同在途时间。三人场景中，即使 A 和 B 有交集，B 和 C 也有交集，仍需要三个人的请求曾同时在途。
- `triggered=true` 要求所有请求都有可验证的业务回执且共同在途时间大于 0。收到两个 `201` 时，演练可以已经触发并且判定失败。只有顺序请求的 `201` 和 `409` 不能证明并发正确。
- `attempts[].participant` 还包含各自的 `customerId` 和 `requestId`。在一条 `201` 且其余均为 `409 SEAT_CONFLICT` 时，`race.winnerNumber` 给出成功者序号，顶层顾客号和请求号也来自该参与者。其他组合下这三个字段为空。
- `queriedReservation` 和 `seatOccupied` 记录清理前的情况。检查获胜顾客、请求编号、座位、时段以及 `CONFIRMED` 状态，并确认原座位已从空位列表消失。`cleanup` 记录清理后的情况，正常应为 `VERIFIED`、`verifiedCancelled=1`、`seatCheck=AVAILABLE`。

[HTTP 客户端](../dev-arena-server/src/main/java/com/devarena/integration/service/LearnerHttpClient.java) 只测量调用发送到收到响应头的时间，排除连接清单检查、等待其他参与者、读取正文和回查。它能验证平台发出的请求是否在时间上重叠。学员应用可以用锁或数据库约束保护座位写入，平台无法从外部观测其事务的实际执行顺序。

## 如何处理异常结果

执行完成且成功保存报告时返回 HTTP 200。报告的 `status` 表示业务结论。

| 结果 | 典型 `code` | 建议核对 |
| --- | --- | --- |
| 通过 `PASSED` | `RACE_VERIFIED` | 仅一笔创建成功，其他顾客都收到座位冲突，预约回查、座位占用和清理均已验证 |
| 失败 `FAILED` | `MULTIPLE_CREATIONS` | 至少两人收到创建成功回执。核对预约写入是否能保证同一座位时段只有一笔生效，再检查每条清理记录 |
| 失败 `FAILED` | `EXPECTED_SEAT_CONFLICT`、`UNEXPECTED_REPLAY` | 新顾客应使用独立请求号。核对是否误用请求号冲突、重放或其他业务拒绝代替座位冲突 |
| 失败 `FAILED` | `NO_WINNER`、`RESERVATION_MISMATCH`、`SEAT_STILL_AVAILABLE` | 检查是否所有人都收到了冲突但座位仍空闲，或成功回执与回查、空位状态不一致 |
| 阻塞 `BLOCKED` | `NO_AVAILABLE_SEAT`、`SEAT_TAKEN` | 开始前就没有座位，或全员冲突且原座位已不可选。后者可能有其他顾客先订走，平台不会尝试取消对方的预约 |
| 阻塞 `BLOCKED` | `NO_CONCURRENT_WINDOW` | 缺少共同在途时间。先检查清理回执，再按需发起新一轮 |
| 阻塞 `BLOCKED` | `APPLICATION_TIMEOUT`、`INVALID_APPLICATION_RESPONSE`、`INTEGRATION_VERSION_CONFLICT` | 本轮存在未确认结果。对照每位顾客的原请求号核查学员应用，平台不会自动重发 |
| 阻塞 `BLOCKED` | `CLEANUP_REQUIRED` | 业务检查符合预期，但取消或座位恢复仍需核实。已有明确业务失败时保留 `FAILED`，也需检查清理结果 |

取消操作只针对本轮经校验的 `201` 回执，并且要先按原顾客回查字段。出现超卖时会分别核实每一条记录。`cleanup.status=REVIEW_REQUIRED` 时，检查 `cleanup.pending` 和 `seatCheck`。收到 HTTP 503 `INCIDENT_SAVE_FAILED` 时，请保留 `report`，先按 `report.runId` 查历史，不要直接重发执行请求。

## 历史与验证

- `GET /api/v1/projects/{projectId}/incidents/runs?incidentId=booking-02` 返回抢座摘要，可按 `status` 筛选。`GET /api/v1/projects/{projectId}/incidents/runs/{runId}` 返回完整报告。详情会根据当时的参与者和时间记录复核胜者及并发证据。
- 每轮只引用正常验收的编号。演练报告保存在 [incident_run 表](database.md)，不会替换正常验收或需求覆盖结果。同一后端实例中，同一项目一次只能进行一轮验收或演练。
- [RaceSeatExecutor](../dev-arena-server/src/main/java/com/devarena/incident/RaceSeatExecutor.java) 构造独立顾客请求，[SeatRaceEvidence](../dev-arena-server/src/main/java/com/devarena/incident/SeatRaceEvidence.java) 计算时间交集，[StudyRoomIncidentRun](../dev-arena-server/src/main/java/com/devarena/incident/StudyRoomIncidentRun.java) 负责与重复提交共用的选座、回查和清理流程。
- 在 `dev-arena-server` 下执行 `mvn "-Dtest=RaceSeatExecutorTest" test` 可验证不同人数、相接和交错的时间段。启动 Docker 后执行 `mvn "-Pmysql-it" clean verify`，其中 [SeatRaceIT](../dev-arena-server/src/test/java/com/devarena/SeatRaceIT.java) 使用真实示例进程、回环代理和临时 MySQL，验证响应顺序、超卖、超时、解绑、清理和历史证据异常。
