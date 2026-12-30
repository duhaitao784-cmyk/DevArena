# 验收历史与对比

使用[接入验收工作台](../dev-arena-web/README.md#学员应用接入与自动验收)时，在「验收历史」里选较早的报告，点「设为基准」，再选择较晚的报告并点「与基准对比」。可按验收状态、清理状态和应用版本筛选。切换筛选或翻页时，基准保留在当前页面。

修改预约逻辑后，再对同一个训练项目执行一次[自动验收](acceptance.md)，就能对比这次改动修复了哪些问题、哪些原本通过的用例发生了退化。历史查询只读取 MySQL，学员应用停机、解绑或训练项目归档后仍可查看。

选中已保存的报告后，点击「本轮覆盖」可只读查看[当时的需求版本和关联检查](coverage.md#在浏览器里复现)。历史快照不使用最新需求正文补齐缺失内容。没有需求快照的旧报告仍可查看原始结果或参与对比。

## 在 IDEA 中体验

1. 按[数据库指南](database.md)启动 MySQL，使用 JDK 21 和 `demo,mysql` 或 `deepseek,mysql` 启动后端。在仓库根目录另开终端，运行 `java .\dev-arena-examples\learner-app\LearnerApp.java`。
2. 打开 [acceptance.http](../dev-arena-server/acceptance.http)，顺序运行第 1 至 7 步，取得第一份报告。第 5 步把这轮的 `runId` 记为 `acceptanceFrom`。
3. 在同一个项目运行第 8 步，第二轮编号保存在 `acceptanceTo`。如果中途升级了学员应用，请先重新执行第 4 步检查清单。两轮会实际在应用中创建并取消测试预约。
4. 依次运行第 9 至 12 步，查看历史列表、第一轮详情、两轮差异和需要复核的清理记录。此时可以关闭学员应用或重启后端。两轮都用正常示例时，预期 `unchanged=15` 且 `differences=[]`。

已有训练项目可以直接使用当前接入版本执行第 5、8 步对应的 `POST /acceptance/run`。若已经有两份报告，直接从历史列表取得两次编号即可，无需再次执行验收。

## 查询接口

路径前缀为 `/api/v1/projects/{projectId}/acceptance`。以下请求不需要当前接入版本，不会调用模型或学员应用。

| 方法和路径 | 返回结果 |
| --- | --- |
| `GET /runs` | 按保存顺序从新到旧的摘要数组。项目尚未验收时返回空数组 |
| `GET /runs/{runId}` | 当时的完整报告，包括座位、时段、逐项检查和清理回执，与该轮验收的成功响应一致 |
| `GET /runs/compare?fromRunId=…&toRunId=…` | 以先保存的报告为基准，对比后保存的报告。可跨应用版本和接入版本 |
| `GET /runs/{runId}/coverage` | 按本轮开始时的需求版本、关联用例和实际结果查看[需求覆盖](coverage.md)。V0.5.5 之前的报告没有需求快照，返回 409 |

列表支持组合筛选。过滤发生在分页之前，所有条件都需满足。

| 参数 | 说明 |
| --- | --- |
| `status` | 整轮状态，可选 `PASSED`、`FAILED`、`BLOCKED`。单项的 `SKIPPED` 不适用 |
| `cleanupStatus` | `NOT_NEEDED`、`VERIFIED` 或 `REVIEW_REQUIRED` |
| `applicationVersion` | 清单中的学员应用版本，区分大小写，精确匹配。版本中的加号在 URL 中写为 `%2B` |
| `offset`、`limit` | 跳过的条数和本页条数。默认 0 和 50，`offset` 不能为负，`limit` 为 1 至 100 |

例如，要查看项目 42 中最近 10 次清理未确认的验收，可以执行下面的请求。

```http
GET http://127.0.0.1:8080/api/v1/projects/42/acceptance/runs?cleanupStatus=REVIEW_REQUIRED&limit=10
```

摘要包含 `runId`、项目、场景、接入版本、学员应用版本、用例版本、开始时间、耗时、整轮状态、各项计数和清理状态。用 `runId` 打开详情后，可在 `cleanup.pending` 核对待处理的测试预约。要判断是否真正释放了座位，也要查看 `cleanup.seatCheck`。

## 为什么多通过 7 项，修复数却是 1

假设顾客 B 抢座时，学员应用错误地返回了 `409 REQUEST_ID_CONFLICT`。第 9 项 `REJECT_OVERLAP` 预期的是 `409 SEAT_CONFLICT`，因此前 8 项通过，第 9 项失败，后 6 项跳过。修复后全部通过。对比响应的部分字段如下。

```json
{
  "passedDelta": 7,
  "fixed": 1,
  "regressed": 0,
  "unchanged": 8
}
```

`differences` 中只有第 9 项为 `FIXED`，后 6 项为 `RESUMED`。它们以前没有完成检查，无法据此认定曾经有 6 个缺陷。每项差异提供 `id`、`change`、`before`、`after`，可以直接查看当时的预期和实际返回结果。

| `change` | 判断方式 |
| --- | --- |
| `FIXED` | 失败变通过 |
| `REGRESSED` | 通过变失败 |
| `NOW_BLOCKED`、`NOW_SKIPPED` | 此次变为阻塞或跳过，不计入退化 |
| `RESUMED` | 之前阻塞或跳过，此次得到了通过或失败的明确结论 |
| `CODE_CHANGED` | 单项状态相同，结果码改变 |
| `RULE_CHANGED` | 两轮预约上限或审批来源不同，窗口末日和超限第一天分别列出，不计为修复、退化或未变 |

比较时按用例 ID 对齐，忽略顺序、预约号、座位、日期、说明文本和耗时的自然变化。同一规则下，状态和结果码相同时计入 `unchanged`。仅[两项预约边界](booking-window-changes.md)能按各自快照匹配不同的预期。其余预期、用例集合、场景版本或用例版本不一致时拒绝比较。15 项检查的 `suiteVersion` 仍为 `0.5.3`。

`from` 和 `to` 是两次验收摘要。`passedDelta` 和 `durationDeltaMs` 均以目标值减去基准值。清理单独列在 `fromCleanup` 和 `toCleanup`，通过 `cleanupChanged` 标明清理状态、已确认取消数、座位回查或待核对错误码发生变化。清理问题可能导致整轮状态改变，即使用例差异为空也要检查这部分。

## 保存和异常处理

- V7 创建 `acceptance_run`，V8 为它添加 `requirement_snapshot`。本轮完成检查和清理后，摘要、逐项证据与需求快照一次写入同一行。历史对比只比较验收用例及清理结果，单独更改用例关联不会改变验收标准或旧报告。
- V11 增加当轮上限 `maxDaysAhead` 和来源申请 `ruleChangeId`，列表摘要与报告详情都返回这两个字段。0 表示未覆盖场景默认规则。升级前的报告不补填，原有通用预期仍可读取。
- 通过、失败、阻塞均会留存。参数不合法、连接尚未就绪或项目已有验收运行等启动前拒绝不会生成历史。执行中途解绑或归档时，本轮仍保留原接入版本及清理结果。
- HTTP 400 时检查筛选值、UUID 格式和时间顺序。`fromRunId` 和 `toRunId` 必须不同，且前者先保存。
- HTTP 404 `ACCEPTANCE_RUN_NOT_FOUND` 表示在当前项目下找不到对应报告。跨项目的编号也会得到相同结果。HTTP 409 `ACCEPTANCE_RUNS_INCOMPATIBLE` 时请分别打开原报告。
- 若发起验收收到 HTTP 503 `ACCEPTANCE_SAVE_FAILED`，学员应用已经被调用。先保存响应中的 `report`，检查清理回执，待数据库恢复后用 `report.runId` 查询。再次调用验收会启动新一轮业务操作，无法补存原报告。
