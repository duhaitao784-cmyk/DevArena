# 按需求查看自习室验收结果

王经理确认顾客最远可预约到第 7 天，同时希望顾客提前 30 分钟取消，具体时长仍可协商。按默认上限，[自习室验收套件](acceptance.md)会检查第 7 天能否查询、第 8 天是否被拒绝，也会实际取消预约。它没有在距离开始恰好 30 分钟和不足 30 分钟时分别测试取消。

所以，**即使整轮 15 项检查全部通过，这两条需求中也只有预约窗口有直接证据**。把窗口关联到两项日期检查，保留取消时限为未覆盖，得到的需求覆盖率是 50%。

## 在浏览器里复现

按[需求覆盖与验收快照](../dev-arena-web/README.md#需求覆盖与验收快照)在自习室项目确认两条需求。在「需求覆盖」为日期范围[选中两个用例并保存](images/coverage-mobile-v1.1.6.png)，另一条暂不关联。点「前往验收」，绑定测试应用并检查连接，确认后执行。

在验收报告点「本轮覆盖」查看[这次验收的快照](images/coverage-history-v1.1.6.png)。点「返回当前覆盖」，把日期范围的关联清空并确认。此时当前覆盖率应为 0%，点「查看本轮快照」仍能看到原先的 50%。即使重新选回相同用例，也需要新一轮验收。

## 在 IDEA 里复现

1. 按[数据库指南](database.md)启动 MySQL。用 JDK 21 和 `demo,mysql` 启动后端。启动时会自动升级已有数据库。演示使用离线采访及提取，真实模型模式下这两项可能计费。
2. 在仓库根目录另开终端执行 `java .\dev-arena-examples\learner-app\LearnerApp.java`。默认端口为 8081。验收会创建并取消测试预约，请使用训练环境。
3. 按顺序运行 [coverage.http](../dev-arena-server/coverage.http)。第 1 至 5 步创建新项目、采访、核对原话并确认两条需求。第 6 步展示候选用例，第 7 步明确保存预约窗口的两项关联。第 9 至 11 步绑定应用、检查清单并运行一次验收。

| 查看结果的步骤 | 预约日期范围 | 取消提前量 | 需求覆盖率 |
| --- | --- | --- | --- |
| 第 8 步，刚保存关联 | 待验收 | 未覆盖 | 50% |
| 第 12 步，示例应用正常通过 | 通过，附两项检查结果 | 未覆盖 | 50% |
| 第 14 步，第 13 步已清空关联 | 未覆盖 | 未覆盖 | 0% |
| 第 15 步，按原 `runId` 回看 | 通过，保留原先证据 | 未覆盖 | 50% |

只想保留演示中的关联时，可以停在第 12 步。第 13 至 15 步演示当前设置和历史快照的区别。

## 为已有项目选择用例

接口需要启用 `mysql`。当前仅自习室有自动验收套件。先在 `GET /api/v1/projects/{projectId}/acceptance/plan` 的 `suite.cases` 核对每项检查的编号、标题和预期。下表中的路径都以 `/api/v1/projects/{projectId}` 开头。

| 方法和路径 | 用途 |
| --- | --- |
| `GET /requirements/{id}/acceptance-cases` | 查看已确认需求的版本、套件版本、关联版本、已选编号 `caseIds` 和候选 `suggestedCaseIds` |
| `PUT /requirements/{id}/acceptance-cases` | 用完整的编号数组替换当前关联。传 `[]` 清空 |
| `GET /acceptance/coverage` | 查看当前已确认需求与最近一次已保存验收的匹配结果 |
| `GET /acceptance/runs/{runId}/coverage` | 按该轮开始时的已确认需求和关联回看结果 |

例如，先读出三个版本，核对它们仍与手上的需求、用例和关联一致，再提交以下请求体。

```json
{
  "requirementVersion": 2,
  "suiteVersion": "0.5.3",
  "mappingVersion": 0,
  "caseIds": ["LAST_BOOKABLE_DAY", "OUTSIDE_WINDOW"]
}
```

- 一条需求可以关联多个用例，同一用例也可以用于多条需求。候选来自少量明确的标题匹配，例如预约日期范围、营业时间、选座和座位冲突。偏好类不推荐用例。候选未经保存不参与统计，标题不同也能手动选择。
- 保存前请核对需求正文与用例实际检查的规则。关联不会自动提取文字中的数字。要把 7 天改成 10 天，请[申请调整预约上限](booking-window-changes.md)。批准后为新版需求推荐两项窗口用例，需重新保存关联。平台仍运行全部 15 项检查，`suiteVersion` 沿用 `0.5.3`。
- `mappingVersion` 在没有关联记录时为 0。每次改动集合加 1，包括清空已有选择。相同集合只调整顺序不会递增，返回值按套件顺序排列。关联不改变需求的审核状态、版本或变更历史。
- 要执行验收，按[接入指南](integration.md)绑定并检查应用，读取 `GET /acceptance/plan` 核对上限，再向 `POST /acceptance/run` 传入接入版本和规则来源，例如 `{"version":2,"ruleChangeId":0}`。用例关联和覆盖查询不调用模型，不向学员应用发送需求文本。

## 怎样判读报告

`total` 为已确认需求数，包括已确认的偏好。草稿和被驳回的需求不计入。`covered` 为至少关联一个用例的需求数。百分比 `coverageRate` 为 `100 × covered ÷ total`，四舍五入到两位小数，没有已确认需求时返回 0。多个用例只计一条需求。

| `requirements[].status` | 汇总字段 | 判定和处理 |
| --- | --- | --- |
| `UNCOVERED` | `uncovered` | 没有已保存的用例关联。检查是否已有适用用例 |
| `NOT_RUN` | `notRun` | 已分配用例，尚无对应版本的验收证据。核对版本并执行验收 |
| `FAILED` | `failed` | 至少一个关联用例失败。即便另一个用例被跳过，仍优先显示失败 |
| `BLOCKED` | `blocked` | 没有明确失败，但有检查缺失、阻塞、跳过或清理待复核。先排查环境和清理回执 |
| `PASSED` | `passed` | 本条关联的所有检查都通过，清理无需复核。结论仅限这些检查所验证的行为 |

顶层的 `runId`、`runIntegrationVersion`、`applicationVersion`、`runStatus` 和 `cleanupStatus` 指向所参考的整轮报告。逐条判定请看 `requirements`。某项失败只会直接影响关联它的需求。每条需求给出 `reason` 和按关联筛出的 `checks`，可核对时段、预期、实际结果及错误码。没有适用证据时 `checks` 为空。若清理待复核，请在[原始报告](acceptance-history.md)中检查 `cleanup.pending` 和 `seatCheck`。

## 哪些变化需要重新验收

- 当前视图只参考本项目最近保存的一轮，不跳过较新的失败或阻塞去寻找旧的通过记录。刚开始练习时显示 `NO_RUN`，验收后新增并关联的需求显示 `NOT_IN_RUN`。
- 待审申请不改变生效版本。重新打开时需求退出当前统计。重新确认、批准变更或更换验收套件后，需要为新版本重新选用例。项目批准了新的预约上限时，已关联的需求显示 `RULE_CHANGED`，等待按新规则验收。未关联的需求仍显示未覆盖。
- 上限和来源未变时，选好用例后若旧结果对应另一需求版本，原因是 `REQUIREMENT_CHANGED`。清空后即使选回同一组用例，也会因 `MAPPING_CHANGED` 等待新一轮验收。
- 场景版本、套件版本不同分别显示 `SCENARIO_CHANGED`、`SUITE_CHANGED`。接入版本变化、未连接或清单中的应用版本与报告不一致时显示 `INTEGRATION_CHANGED`。重新检查连接也会更新接入版本。查询不会主动探测运行中的学员应用。更新学员代码后，应重新检查连接并执行验收。可在[项目复盘](project-review.md)同时核对整轮结果、当前需求和演练基线。
- 每轮在首次调用学员应用前读取已确认需求及其关联。完成后，快照和验收证据一次写入同一行。执行中途修改关联不会改写该轮依据。按 `runId` 回看只使用当时的快照，解绑、归档或重启后仍可查。要核对当时的完整正文，请用条目中的需求编号和版本读取 `GET /requirements/{id}/changes/{requirementVersion}`。

## 常见错误

| 响应 | 如何处理 |
| --- | --- |
| 400 `INVALID_REQUEST` | 核对三个版本及用例数组，避免重复、空白或未知编号 |
| 404 `REQUIREMENT_NOT_FOUND`、`ACCEPTANCE_RUN_NOT_FOUND` | 核对项目归属，跨项目引用也返回 404 |
| 409 `REQUIREMENT_STATUS_CONFLICT`、`PROJECT_ARCHIVED`、`STUDY_ROOM_REQUIRED` | 选择已确认的自习室需求，归档项目只能读取 |
| 409 `REQUIREMENT_VERSION_CONFLICT`、`MAPPING_VERSION_CONFLICT`、`ACCEPTANCE_SUITE_CHANGED` | 刷新需求和关联，核对他人的变更后再提交 |
| 409 `ACCEPTANCE_COVERAGE_UNAVAILABLE` | V0.5.5 之前保存的报告没有需求快照。原始报告和对比仍可用，当前已关联需求显示 `NO_SNAPSHOT`。重新执行验收即可记录新快照 |
| 500 `MAPPING_INVALID`、`ACCEPTANCE_REPORT_INVALID` | 检查关联数据或保存的快照与证据，数据异常时不会推断通过 |
