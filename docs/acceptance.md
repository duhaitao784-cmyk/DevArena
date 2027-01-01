# 自习室自动验收

从训练项目的「接入验收」可以预览用例、确认执行和下载 JSON 报告。参见[浏览器操作指南](../dev-arena-web/README.md#学员应用接入与自动验收)、[通过报告](images/acceptance-v1.1.5.png)和[清理待复核示例](images/acceptance-mobile-v1.1.5.png)。

一次验收会在训练项目绑定的学员应用上模拟两位顾客使用同一个座位。平台调用[四个业务接口](study-room.md)，逐项比较 HTTP 状态码、业务错误码、预约字段和查询结果。验收读取项目已批准的规则，无需调用模型。可跟随[进阶练习](booking-window-changes.md)调整预约上限。

通过验收并核实清理后，项目可能收到[王经理的变更来信](client-tasks.md)。提供预约窗口自测的应用还需自测全部通过、天数一致。发信在报告保存后独立处理，失败不会让平台重跑学员应用。阅读来信不发起业务请求。主动交付会额外执行[王经理的六项专项检查](client-delivery.md#六项检查和旧预约)，独立试订和清理，原有 15 项结果不变。

接入 [Java 实战模板](../dev-arena-starters/study-room-starter/README.md)后，报告还会保留本轮接入版本的[预约窗口自测](integration.md#可选的预约窗口自测)。工作台、历史详情和下载的 JSON 使用当轮记录，旧报告不会补填新结果。平台验收、需求覆盖和项目评分的计算方式保持不变。重建学员应用后，请先点「检查连接」，再开始验收。

要按需求查看结果，请在运行前为已确认的自习室需求[关联验收用例](coverage.md)。平台总会执行整套 15 项检查。关联只决定哪些检查可以用来判断这条需求是否通过，不改变实际执行顺序和验收标准。已保存的报告可点「本轮覆盖」追溯当时的需求。项目中的「需求覆盖」展示[当前已确认版本和适用证据](../dev-arena-web/README.md#需求覆盖与验收快照)。

[故障演练预检](incidents.md)也使用这些检查结果。它只读取最新保存的一轮，结合接入版本和清理回执逐题判断前置条件。即使没有关联需求，也可以做演练预检。[重复提交](incident-run.md)、[并发抢座](seat-race.md)和[通知延迟](notification-delay.md)演练引用这一轮的编号，结果单独保存，不会替换需求覆盖记录。正常验收不发送预约通知，也不要求应用声明 `RESERVATION_NOTIFICATION`。

[故障演练复盘](incident-review.md)按同一轮验收编号和演练目录版本汇总。重新验收后，即使应用版本没变，当前复盘也会从新一轮开始。查看之前的复盘时请使用当时的演练报告编号。

**这会在学员应用中产生真实的测试预约。** 推荐用独立的训练项目和测试环境。平台只清理能确认是本轮新建的预约，不会清空学员数据库。已取消的预约和请求去重记录仍会留在学员应用中。

## 第一次运行

1. 按[数据库指南](database.md)启动 MySQL。使用 JDK 21 和 `demo,mysql` 或已配置的 `deepseek,mysql` 启动 `DevArenaApplication`。
2. 在仓库根目录另开终端，用 JDK 17 或 21 启动[示例应用](../dev-arena-examples/learner-app/LearnerApp.java)。本次验收使用门店当前日期，请保留示例应用的默认时钟。

   ```powershell
   java .\dev-arena-examples\learner-app\LearnerApp.java
   ```

3. 在 IDEA 中顺序运行 [acceptance.http](../dev-arena-server/acceptance.http)。第 1 步读取用例，第 2 至 4 步新建项目并检查连接，第 5 步取得报告，第 6、7 步核对空位和接入快照。
4. 第 8 步执行第二轮，平台会生成新的 `runId`、顾客编号和请求编号。第 9 至 12 步读取[历史与对比结果](acceptance-history.md)。如果示例应用运行正常且两次行为一致，`differences` 应为空数组。
5. 第 13 步读取项目验收计划。第 14 至 17 步核对两轮通过只收到一封来信，联系王经理，并验证旧报告不能代替新需求的交付凭证或触发试订。

正常示例应当通过 15 项检查，`cleanup.verifiedCancelled` 为 2，`cleanup.seatCheck` 为 `AVAILABLE`。两笔成功预约分别属于最先订座的顾客 A 和取消后重新预订的顾客 B。中途 B 发起的重叠预约应当被拒绝。

## 已有训练项目如何验收

- `GET /api/v1/scenarios/study-room/acceptance-cases` 返回通用的用例版本、必需能力和有序清单。只读，无需数据库。
- `GET /api/v1/projects/{projectId}/acceptance/plan` 返回项目编号、`bookingWindowRule` 和按当期天数生成的 `suite`。读计划无需绑定应用，不会发出业务请求。`maxDaysAhead` 是上限，`ruleChangeId` 为 0 表示场景默认，其他值指向某次已批准的变更。`requirementId` 和 `requirementVersion` 指向当次批准产生的需求版本。
- 从 `GET /api/v1/projects/{projectId}/integration` 取得当前接入版本。确认项目处于活动状态，已按[接入指南](integration.md)检查为 `CONNECTED`，清单包含全部四项自习室动作。
- 使用 `POST /api/v1/projects/{projectId}/acceptance/run` 启动验收。例如项目编号为 42，上次检查返回的接入版本为 2 时，可以发送以下请求。

```http
POST http://127.0.0.1:8080/api/v1/projects/42/acceptance/run
Content-Type: application/json

{"version": 2, "ruleChangeId": 0}
```

请求体接受接入版本和预览到的 `ruleChangeId`，不能指定天数。示例使用场景默认规则。预览后有人批准了新的上限时，返回 409 `ACCEPTANCE_RULE_CHANGED`，工作台提示刷新，确认后再发起。兼容只传 `version` 的旧客户端。执行前按同一份数据库快照核对接入、项目规则和需求关联，随后释放事务再访问学员应用。执行中批准的申请从下一轮生效。

每一步都复用原有的应用清单、端口、版本和响应校验。验收不递增接入版本，也不更新上次检查快照。报告在清理结束后写入当前项目的[验收历史](acceptance-history.md)，并随本次请求返回。验收不创建会话、需求或 Agent 执行记录。遇到 `503 ACCEPTANCE_SAVE_FAILED` 时，先保存响应中的 `report` 并按 `runId` 核对历史记录，避免重复执行。

## 一轮会检查什么

平台使用当前场景的门店时区、营业时间事实、座位冲突和项目的预约上限。下面以自习室默认 7 天为例。时间按上海当地日期计算。若项目批准 10 天，步骤 1、2 就分别查询第 10、11 天，其余步骤不变。

| 步骤 | 用例 | 核对内容 |
| --- | --- | --- |
| 1 | `LAST_BOOKABLE_DAY` | 第 7 天 09:00 至 10:00 可查询，即使已满座也应返回 200 |
| 2 | `OUTSIDE_WINDOW` | 第 8 天的查询返回 422 和 `OUTSIDE_BOOKING_WINDOW` |
| 3 | `OUTSIDE_HOURS` | 明天 07:00 至 08:00 查询返回 422 和 `OUTSIDE_BUSINESS_HOURS` |
| 4 | `SELECT_SEAT` | 从明天 09:00 至 11:00 连续可用的座位中选取第一个，避开已有预约 |
| 5 至 7 | `CREATE`、`REPLAY_CREATE`、`QUERY_CONFIRMED` | A 预约 09:00 至 10:00。首次返回 201，原请求重放返回 200，查询时完整记录一致 |
| 8 至 9 | `HIDE_OCCUPIED`、`REJECT_OVERLAP` | 09:30 至 10:30 已查不到这个空位。B 预约该时段得到 409 和 `SEAT_CONFLICT`。其他 409 错误不能算通过 |
| 10 | `ADJACENT` | 10:00 至 11:00 的空位列表中仍有这个座位 |
| 11 至 13 | `CANCEL`、`REPLAY_CANCEL`、`QUERY_CANCELLED` | A 取消预约，再次取消并回查，均为原预约的 `CANCELLED` 状态 |
| 14 至 15 | `RELEASE`、`REBOOK` | 原时段重新可选，B 能以新请求号订到同一座位并获得不同的预约编号 |

这套用例只覆盖自习室 v1 接口及上述场景规则。取消提前量可协商，迟到后的处置仍待确认。平台不会把固定的 30 分钟或未到店政策作为评分标准，也不会把整套通过自动转换成某条需求的批准记录。

## 如何读报告

**HTTP 200 表示已生成验收报告。是否通过请看顶层 `status`。** 报告包含接入、应用、场景和用例版本，`slot` 为 A 的原始时段，`seatId` 在选座前可能为空。每个 `checks` 条目列出编号、时间段、预期、实际结果、状态、错误码和耗时。示例中，B 收到的 409 正是平台期望的结果。

```json
{
  "id": "REJECT_OVERLAP",
  "title": "顾客 B 抢座",
  "slot": {"date": "2030-06-02", "startTime": "09:30", "endTime": "10:30"},
  "expected": "部分重叠的预约返回 409 SEAT_CONFLICT",
  "status": "PASSED",
  "code": "SEAT_CONFLICT",
  "actual": "409 SEAT_CONFLICT",
  "durationMs": 12
}
```

| 状态 | 含义和下一步 |
| --- | --- |
| `PASSED` | 全部用例满足预期，并确认测试预约已取消、座位已释放 |
| `FAILED` | 至少一个业务结果或协议响应不符合预期。先按失败项的 `id` 和 `slot` 在[手动联调文件](../dev-arena-server/study-room.http)中复现 |
| `BLOCKED` | 未发现明确的业务失败，但本轮无法完整验收。例如没有连续空位、首单被抢先、门店取消提前量过长、应用断连或清理未确认 |
| `SKIPPED` | 仅用于单项。前置操作未完成，依赖它的检查没有发出请求 |

前三项是独立的只读规则检查。某个日期边界返回错误的业务结果时，其余步骤仍可继续。接入失效、响应格式错误或预约流程中的必要步骤失败时，后续步骤会跳过，转入清理。只要有一项明确失败，最终状态优先显示 `FAILED`。即使 15 项全部通过，也要确认清理结果。

### 核对测试预约

平台只自动处理本轮以 201 创建、且通过项目、顾客、请求号、座位和时段校验的预约。异常中断后仍会尝试清理。清理会先查回原单，再决定是否取消。已经尝试过取消的预约只回查，不盲目重发。最后再次查询原选座区间，确认座位可用。

| `cleanup.status` | 含义 |
| --- | --- |
| `NOT_NEEDED` | 本轮未产生需要清理的预约 |
| `VERIFIED` | `verifiedCancelled` 笔测试预约均已回查为取消，且 `seatCheck` 为 `AVAILABLE` |
| `REVIEW_REQUIRED` | 检查 `pending` 中的顾客、请求号、预约号和错误码。若 `pending` 为空，检查 `seatCheck`。座位可能尚未释放、被其他顾客订走，或查询失败 |

创建请求发出后若未收到有效回执，`pending` 中的 `reservationId` 可能为空。请先在原学员应用按 `requestId` 核对，避免在其他应用或已丢失去重记录的示例中重放请求。平台不会为清理而切换绑定，也不会根据一个座位编号去取消未知顾客的预约。服务进程被强制终止时无法保证执行清理。

### 验收未能启动

- HTTP 400 `INVALID_REQUEST` 表示请求体或版本号不合法。HTTP 404 时核对项目编号和 `mysql` Profile。
- HTTP 409 `INTEGRATION_VERSION_CONFLICT`、`INTEGRATION_NOT_CONNECTED` 或 `CAPABILITY_NOT_DECLARED` 时，请重新确认地址、四项能力和最新检查结果。
- HTTP 409 `STUDY_ROOM_REQUIRED`、`PROJECT_ARCHIVED`、`PROJECT_SCENARIO_UNAVAILABLE` 或 `ACCEPTANCE_RULES_UNAVAILABLE` 时，请检查项目状态和场景配置。当前用例要求有效的门店时区、至少两小时的同日营业时段、可测试的非营业时段、至少提前一天的预约窗口及座位冲突约束。
- 同一后端进程中，同一项目的验收和演练互斥。已有验收时再次发起会收到 HTTP 409 `ACCEPTANCE_IN_PROGRESS`，已有演练时返回 `INCIDENT_IN_PROGRESS`。等本轮完成后即可继续，无需重新绑定。

每次 HTTP 请求使用[接入超时配置](integration.md#调整本机端口和超时)。从验收开始计时，满 30 秒后不再启动新的业务检查。已开始的请求与必要的清理仍受单次超时约束，因此整轮耗时可能超过 30 秒。
