# 把预约上限从 7 天改到 10 天

一套已经通过 15 项验收的应用，为什么同一份代码现在只通过了 14 项？王经理希望假期能提前 10 天订座。批准这项变更后，平台会真的向应用查询第 10 天和第 11 天的空位。

如果工作台已经显示[王经理来信](client-tasks.md)，可以直接从「查看任务 → 拟写变更」选择已确认的需求。下文的手动申请入口仍然可用。两种入口提交相同的规则来源、原上限和新上限时，后端都会关联这封来信。

| 验收时刻 | 项目上限 | 应用上限 | 预期结果 |
| --- | --- | --- | --- |
| 原需求已确认，或新申请还在待审 | 7 天 | 7 天 | 第 7 天能查，第 8 天被拒绝，15/15 |
| 批准 10 天，代码还没改 | 10 天 | 7 天 | 第 10 天被应用提前拒绝，14/15 |
| 按新需求改好实现并复测 | 10 天 | 10 天 | 第 10 天能查，第 11 天被拒绝，15/15 |

以上假定其他用例都能通过。今天算第 0 天，按上海门店的自然日计算。平台在最后一天查询 09:00 至 10:00，预期 HTTP 200，允许空列表。超限第一天应返回 HTTP 422 和 `OUTSIDE_BOOKING_WINDOW`。

## 先留下通过的报告

- [8090 本地演示](local-demo.md#第一次启动)使用默认 7 天的参考应用，无需写代码即可复现表格前两行。还可以[切换查询和下单上限](client-delivery.md#在-8090-复现返工)练习返工与重交。
- [8091 Java 实战](local-demo.md#启动-java-实战环境)使用你的代码。先完成[第一道练习](../dev-arena-starters/study-room-starter/README.md)，让应用支持 7 天。保留第一份全通过的报告，后面可以练习第三行。

新建自习室项目，问王经理「最多可以提前几天预约？」。提取并确认需求，在「需求覆盖」点「关联用例 → 选中推荐」，确认选中了「预约窗口末日」和「超出预约窗口」，保存关联。前往「接入验收」，绑定应用、检查连接并验收。确认测试预约已清理，记下这份报告的编号。

## 提交并批准

1. 在「需求管理」选中已确认的预约窗口需求，点「申请变更」。勾选「同步调整预约上限」，确认当前为 7 天，填入 10。
2. 点「用新规则填写拟议描述」，核对类型为「硬性约束」。写明原因和影响，例如「假期前需要提前安排座位」「更新日期选择器、空位查询和创建预约的校验」。展开预览，确认新边界后提交。
3. 在「变更申请」核对两项检查后批准。待审或驳回时继续执行原规则。批准会生成新版需求，后续在这个项目追问预约天数时，王经理也会按新上限回答。
4. 点「核对新版覆盖」，为新版本重新关联并保存两项用例。「接入验收」显示当前上限和生效申请，点申请编号可回查审批。即使暂时没有关联，平台也会执行全部 15 项检查。

![填写 10 天的新上限并核对第 10 天和第 11 天的预期](images/booking-window-proposal-v1.3.0.png)

**只改文字不会改验收。** 目前支持自习室的预约上限，取 1 至 30 之间与当前值不同的整数。系统不从描述、甲方回答或学员清单猜测天数。其他项目继续使用各自的规则。每个项目同时只允许一份待审的上限变更。之后重新打开需求、修改文字或清空用例关联都不会撤销已批准的上限。要恢复 7 天，请再申请并批准一次。

## 先复现失败，再修复

保持应用不变，按 10 天的计划再验收。打开原来 7 天的报告，点「设为基准」，再打开 10 天的报告，点「与基准对比」。两项边界都会标为「验收规则变化」，即使其中一项前后都通过。上限不同的两轮无法说明代码退步了。

![同一份 7 天应用在批准变更前后分别通过 15 项与 14 项，两条边界单列为规则变化](images/booking-window-comparison-v1.3.0.png)

在 Java 实战中，把 [BookingRules.java](../dev-arena-starters/study-room-starter/src/main/java/com/devarena/studyroom/BookingRules.java) 的 `MAX_DAYS_AHEAD` 调到 10，并确保 [BookingWindow.allows](../dev-arena-starters/study-room-starter/src/main/java/com/devarena/studyroom/BookingWindow.java) 使用它。运行 `BookingWindowExercise`。确认测试预约已清理后，在仓库根目录重建应用。

```sh
docker compose -f compose.yaml -f compose.practice.yaml up -d --build --wait --no-deps study-room
```

回到同一项目，重新点「检查连接」再验收。用刚才 **10 天、14/15** 的报告作基准，现在第 10 天从失败变为通过，计为一项修复。Java 自测 8/8 只说明应用符合自己的设置，还要对齐项目天数、通过平台验收并确认清理才能完成练习。实战项目共用本机学员代码，换到另一个项目时记得核对上限。

## 为什么旧报告还在，当前评分却要等复测

- 规则、接入信息和需求关联在发出第一条业务请求前一起确定。期间批准新变更也不会混用两套边界。每轮报告保留当时的规则、用例和覆盖证据。
- 改过上限后，当前覆盖、评分和演练预检等待新验收。即使改回同一个天数，新申请也是新的依据。原来的报告、评审和演练记录仍可回查。
- [升级前](database.md)的报告没有规则快照，系统不会按今天的值补写。未曾批准过上限变更的项目仍可沿用符合其他条件的旧证据。

## 用 API 复现

以下请求以 `/api/v1/projects/7` 为前缀，写请求使用 `Content-Type: application/json`。先读 `GET /acceptance/plan`，返回的 `suite.cases` 是本项目将执行的检查。新项目的 `bookingWindowRule` 如下。

```json
{"maxDaysAhead":7,"ruleChangeId":0,"requirementId":null,"requirementVersion":null}
```

假设需求 12 已确认到第 2 版。向 `POST /change-requests` 发送以下内容。将刚读到的 `ruleChangeId` 和 `maxDaysAhead` 分别作为 `baseChangeId` 和 `fromDays`。跟[文字申请](change-requests.md)一样，标题、描述或类型至少要有一项实际变化。

```json
{
  "requirementId": 12,
  "version": 2,
  "kind": "CONSTRAINT",
  "description": "今天按第 0 天算，允许预约到第 10 天，含当天，拒绝已经过去的时段。",
  "reason": "假期提前安排座位",
  "impact": "更新日期选择器、查询与创建预约的边界测试",
  "bookingWindowChange": {"baseChangeId": 0, "fromDays": 7, "toDays": 10}
}
```

假设返回申请 35，向 `POST /change-requests/35/approve` 提交 `{"version":2}`。再读计划，`bookingWindowRule` 变为以下内容。

```json
{"maxDaysAhead":10,"ruleChangeId":35,"requirementId":12,"requirementVersion":3}
```

检查连接后，向 `POST /acceptance/run` 提交 `{"version":2,"ruleChangeId":35}`。这里的 `version` 是实际的**接入版本**，与需求版本无关。验收参数只能来自服务端。旧客户端可以只提交接入版本，此时按执行开始时的项目规则验收。

| 返回结果 | 如何处理 |
| --- | --- |
| 400 `INVALID_REQUEST` | 核对拟议类型、需求内容差异和整数范围，不要向验收接口直接传天数 |
| 409 `WINDOW_CHANGE_PENDING` | 查看项目中已有的上限申请，先完成审批 |
| 409 `ACCEPTANCE_RULE_CHANGED` | 在表单点「刷新验收规则」可保留草稿。核对生效申请、天数和描述，再决定是否提交 |

查看[完整验收规则](acceptance.md)、[对比与历史](acceptance-history.md)和[独立环境自动验收](local-demo.md#自动验收)。
