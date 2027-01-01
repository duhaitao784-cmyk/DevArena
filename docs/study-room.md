# 自习室预约联调

你在 IDEA 里向 DevArena 发出请求，平台根据训练项目找到绑定的学员应用。学员应用负责查座位、处理重复请求、判断冲突并保存预约。平台核对返回结果，最后把预约或错误码交给你。

## 先按顺序模拟两位顾客选座

下面的手动请求可以检查座位冲突和重复提交。要让多个请求在同一时段发出并验证它们确实重叠，请运行[并发抢座演练](seat-race.md)。

1. 按[数据库指南](database.md)启动 MySQL，在 IDEA 中用 JDK 21 和 `demo,mysql` 或 `deepseek,mysql` 启动 `DevArenaApplication`。默认端口为 `8080`。以下请求都不会调用模型。
2. 另开终端，在仓库根目录用 JDK 17 或 21 启动[示例学员应用](../dev-arena-examples/learner-app/LearnerApp.java)。默认监听 `127.0.0.1:8081`。

   ```powershell
   java .\dev-arena-examples\learner-app\LearnerApp.java
   ```

3. 在 IDEA 中按顺序运行 [study-room.http](../dev-arena-server/study-room.http)。每次从第 1 步开始都会新建一个项目。脚本自动记录项目、接入版本、明天的日期、座位和预约编号。

| 步骤 | 预期结果 |
| --- | --- |
| 1 至 3 | 创建项目，绑定应用，检查清单。返回 `CONNECTED`，清单含四个预约动作，新版示例还声明通知能力 |
| 4 至 7 | 查询明天 09:00 至 10:00 的空位。alice 创建预约得到 201，使用相同请求重试得到 200 和相同预约号。查询状态为 `CONFIRMED` |
| 8 至 9 | 空位由 120 个降至 119 个。bob 预约相同座位和时段，预期返回 409 和 `SEAT_CONFLICT` |
| 10 至 13 | alice 取消两次，均返回 `CANCELLED`。原预约仍可查询，空位恢复到 120 个 |

重启 DevArena 后，原项目和连接快照仍在 MySQL 中。示例应用独立保存内存数据，**重启示例应用会丢失预约和去重记录**。若从 V0.5.1 升级，请重启两个应用。沿用已有项目时，读取[接入快照](integration.md#绑定已有训练项目)并重新执行 `POST /check`，再用返回的新接入版本发起操作。

## 开发自己的学员应用

从 [Spring Boot 自习室模板](../dev-arena-starters/study-room-starter/README.md) 开始可以省去接口和环境准备。模板已实现四个业务动作和可选通知，留出预约窗口判断供练习。用 [模板内的 HTTP 请求](../dev-arena-starters/study-room-starter/study-room.http) 可直接访问学员端。使用工作台时，先确认连接清单里的应用版本为 `1.3.2`，初始模板的 Java 自测应通过 4/8，平台验收只有「超出预约窗口」失败。完成首轮练习后，可按[王经理来信](client-tasks.md)修改上限，再[提交交付验收](client-delivery.md)。上面的参考应用与模板默认都监听 8081，单独启动时请选其中一个。

可将 [OpenAPI 3.1 文件](../dev-arena-server/src/main/resources/contracts/study-room-v1.yaml)导入 Apifox，也可以启动 DevArena 后访问 `GET /api/v1/scenarios/study-room/integration-contract/openapi` 下载。这份契约描述学员应用的清单和四个业务接口，读取它无需 MySQL。业务调用需要启用 `mysql` 并先完成[接入检查](integration.md)。

[预约通知延迟演练](notification-delay.md)为创建请求增加可选的 `X-DevArena-Notification-Token` 头。支持 `RESERVATION_NOTIFICATION` 的应用用它向本机模拟服务异步发送预约回执。正常预约与自动验收不带这个头，仍只需要四个业务接口。

两端的业务路径使用相同后缀。下面的前缀和数据格式决定请求发给哪一端。

| | 使用 DevArena 的人 | 实现学员应用的开发者 |
| --- | --- | --- |
| 默认端口 | 8080 | 8081 |
| 业务路径前缀 | `/api/v1/projects/{projectId}/integration/study-room` | `/dev-arena/v1/study-room` |
| 项目和版本 | 路径中传入训练项目 ID。四个请求都要带查询参数 `version`，取最近一次成功检查返回的接入版本 | 平台写入请求头 `X-DevArena-Project-Id`，值为正整数。应用按项目隔离数据，无需接收 `version` |
| GET | 业务参数放在查询串中 | 同名查询参数 |
| POST | `application/json` 请求体 | `application/x-www-form-urlencoded` 表单，字段同名，按 UTF-8 编码 |
| 错误 | 平台返回固定的 `code` 和中文 `message` | 业务错误只返回 `code`，如 `{"code":"SEAT_CONFLICT"}` |

| 能力 | 方法及路径后缀 | 业务参数 | 成功响应 |
| --- | --- | --- | --- |
| `QUERY_AVAILABLE_SEATS` | `GET /seats/available` | `date`、`startTime`、`endTime` | 200，项目编号、原时段和 `availableSeatIds`。满座返回空数组 |
| `CREATE_RESERVATION` | `POST /reservations` | `requestId`、`customerId`、`seatId` 和上述三个时段字段 | 201，新预约且状态为 `CONFIRMED`。相同请求重放返回 200 和预约当前状态 |
| `QUERY_RESERVATION` | `GET /reservations/{reservationId}` | `customerId` | 200，指定顾客的预约 |
| `CANCEL_RESERVATION` | `POST /reservations/{reservationId}/cancel` | `customerId` | 200，状态为 `CANCELLED` 的预约。再次取消返回同一结果 |

例如，第 5 步由平台将 JSON 转成表单。假设训练项目编号为 42，预约日为 2030 年 6 月 2 日，学员应用收到的请求如下，字段顺序不影响含义。

```http
POST /dev-arena/v1/study-room/reservations HTTP/1.1
Host: 127.0.0.1:8081
X-DevArena-Project-Id: 42
Content-Type: application/x-www-form-urlencoded; charset=UTF-8

requestId=alice-1&customerId=alice&seatId=S001&date=2030-06-02&startTime=09%3A00&endTime=10%3A00
```

成功时返回 HTTP 201 和下列 JSON。查询、取消与重放使用相同的九个字段。

```json
{
  "projectId": 42,
  "reservationId": "R-01",
  "requestId": "alice-1",
  "customerId": "alice",
  "seatId": "S001",
  "date": "2030-06-02",
  "startTime": "09:00",
  "endTime": "10:00",
  "status": "CONFIRMED"
}
```

### 字段与状态

- `projectId` 是正整数，其余编号均为 1 至 64 个字符的字符串。以字母或数字开头，可包含英文字母、数字、下划线和短横线，区分大小写。示例中的 `customerId` 标识模拟顾客，不提供登录认证。
- 使用门店当地日期 `yyyy-MM-dd` 和分钟级时间 `HH:mm`，同一天内开始早于结束。空位列表最多 200 个编号且不能重复。返回 JSON 须符合契约，使用 UTF-8 和 `Content-Type: application/json`，上限 16 KiB。
- 学员应用对同一项目已成功创建的 `requestId` 去重。相同参数返回原预约的当前状态，即使已取消也不能重新激活。更换顾客、座位或时段应使用新编号。示例中创建失败不会占用编号。
- 查询和取消均须匹配项目、预约编号和顾客。取消后仍保留记录，立即释放座位。

### 示例应用采用的业务约定

示例自习室有 120 个座位，编号从 `S001` 到 `S120`。按上海时间，营业时段为 08:00 至 23:00。默认可预约日期为今天到第 7 天，含首尾两天，不能预约已过去的开始时间。同一座位只要有一段时间重叠就会冲突。09:00 至 10:00 和 10:00 至 11:00 可以相邻。

[项目批准调整预约上限](booking-window-changes.md)后，平台会按新边界验收。参考应用默认执行 7 天，可[切换查询和下单上限](client-delivery.md#在-8090-复现返工)模拟两种入口执行不同规则。自己的应用需要同时调整空位查询和创建预约的校验，实战模板可以使用 `BookingRules.MAX_DAYS_AHEAD`。

默认允许至少提前 30 分钟取消，正好 30 分钟也可以。这是示例采用的可协商偏好。可用以下命令将它改为 15 分钟。未到店的处置规则待确认，示例不会自动取消迟到顾客的预约。

```powershell
java "-Dlearner.cancelNoticeMinutes=15" .\dev-arena-examples\learner-app\LearnerApp.java
```

测试时可在文件名前加上 `"-Dlearner.now=2030-06-01T07:31"` 固定示例应用的时间。此时请手动选择测试日期，IDEA 示例仍按当前真实日期计算明天。

## 如何处理失败

空位和预约查询成功时，平台返回 `Cache-Control: no-store`，避免重复使用旧数据。平台先检查项目状态、场景版本、接入版本、`CONNECTED` 状态和已声明能力。每次操作都会先重新读取清单，核对应用版本、能力集合和[可选的预约窗口自测](integration.md#可选的预约窗口自测)，再向固定业务路径发请求。复核和业务请求各自使用[接入超时](integration.md#调整本机端口和超时)，默认各 3 秒。平台在复核后、业务请求返回后都会再次检查项目和接入版本。整个过程不会更新上一次手动检查的快照或版本。

| HTTP 状态和错误码 | 处理方式 |
| --- | --- |
| 400 `INVALID_REQUEST` | 检查必填字段、编号格式、日期、起止时间和接入版本。学员端若收到错误格式也应返回这个错误 |
| 404 `SEAT_NOT_FOUND`、`RESERVATION_NOT_FOUND` | 检查座位或预约编号、训练项目和顾客。顾客不匹配时也返回预约不存在 |
| 409 `SEAT_CONFLICT`、`REQUEST_ID_CONFLICT` | 重新选择空位，或检查同一请求编号是否被用于不同参数 |
| 422 `OUTSIDE_BOOKING_WINDOW`、`OUTSIDE_BUSINESS_HOURS`、`CANCELLATION_TOO_LATE` | 核对门店时钟、可预约日期、营业时段和取消约定 |
| 409 `STUDY_ROOM_REQUIRED`、`INTEGRATION_NOT_CONNECTED`、`CAPABILITY_NOT_DECLARED` | 确认自习室项目已连接，清单已声明目标动作 |
| 409 `INTEGRATION_RECHECK_REQUIRED`、`INTEGRATION_VERSION_CONFLICT` | 先读取最新绑定，核对目标应用，必要时重新检查。业务请求本身不递增接入版本 |
| 502 `INVALID_APPLICATION_RESPONSE` | 核对状态码、业务错误码、JSON 字段和数据归属。平台只识别契约内对应动作的业务错误，不转发学员应用的内部异常或任意消息 |
| 502 `APPLICATION_UNAVAILABLE`、504 `APPLICATION_TIMEOUT` | 检查进程、连接和响应耗时，再核对实际业务结果 |

**写入超时或调用中途解绑时，学员应用可能已完成写入。** 平台不会自动重发或回滚远端操作。先核对原应用和项目，创建时用原 `requestId` 和完全相同的参数重试，取消时可先查询原预约状态。应用更换或数据清空后，原应用中的去重记录无法提供保证。

V0.5.3 支持[自动验收](acceptance.md)。它复用以上四项业务操作，在真实学员应用上运行 15 项检查。可用 [acceptance.http](../dev-arena-server/acceptance.http) 查看结果，也可继续按本文逐步手动联调。
