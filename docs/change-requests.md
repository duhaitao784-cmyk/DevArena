# 需求变更与历史追踪

开发期间，门店想调整取消预约的时限。旧规则何时失效？讨论过哪些方案，为什么采纳了其中一份？如果方案被驳回，开发清单是否也要调整？

DevArena 将**申请记录**和**需求版本**分开。提出申请时，已确认的内容继续生效。批准后，需求生成一个新的已确认版本。驳回会留下决定和原因，需求版本保持不变。

自习室支持[把预约上限从 7 天改到 10 天](booking-window-changes.md)。在变更表单勾选「同步调整预约上限」，批准后，项目的后续访谈和两项验收边界一起更新。下文的取消时限示例只修改文字，不会改变执行规则。

## 先跑一次练习

用浏览器练习时，按[工作台指南](../dev-arena-web/README.md#变更申请与版本对比)在「需求管理」选中已确认需求，点「申请变更」，然后到「变更申请」处理。可查看[审批详情](images/changes-v1.1.4.png)和[手机上的版本对比](images/version-compare-mobile-v1.1.4.png)。如果想逐个检查请求，下面用 IDEA 运行相同的练习。

1. 按[数据库指南](database.md)启动 MySQL，使用 `spring.profiles.active=demo,mysql` 启动后端。Flyway 会自动执行尚未应用的迁移，已有需求可直接使用。
2. 在 IDEA 中打开 [change-requests.http](../dev-arena-server/change-requests.http)，按顺序运行第 1 至 4 步。王经理说希望顾客至少提前 30 分钟取消，时长可以协商。把它作为偏好确认，查看第 2 版清单。
3. 第 5 至 7 步尝试把时限改为 60 分钟。考虑顾客临时调整行程的需要后驳回申请。
4. 第 8、9 步提交另一份试点方案，建议改为 20 分钟。再次读取需求，看到的仍是第 2 版。
5. 第 10 至 15 步批准试点方案，对照第 2 版和第 3 版，查找批准原因，再次下载清单。

其中的 60 分钟和 20 分钟都是模拟协商方案。原话“具体时长能商量。”能说明可以协商，无法证明甲方已经接受某一时限。当前是本地单用户练习，由学员记录方案和决定。变更接口不会替甲方作出承诺，也不会修改聊天记录、场景 YAML 或模型提示词。

## 接口速查

以下路径以 `/api/v1/projects/{projectId}` 开头，要求启用 `mysql`。写入使用 `Content-Type: application/json`。已有需求可跳过采访和提取，先用 `GET /requirements?status=CONFIRMED` 查到需求 ID 及当前版本。

| 方法及相对路径 | 用途 |
| --- | --- |
| `POST /change-requests` | 向已确认的需求提交变更申请，成功返回 HTTP 201 |
| `GET /change-requests` | 按申请 ID 倒序列出项目申请，可按 `requirementId` 和 `status` 筛选 |
| `GET /change-requests/{requestId}` | 查看变更前内容、拟议内容、影响、依据和处理结果 |
| `POST /change-requests/{requestId}/approve` | 批准，返回带有 `appliedVersion` 的申请 |
| `POST /change-requests/{requestId}/reject` | 驳回申请并说明原因，原需求继续生效 |
| `GET /requirements/{id}/changes` | 倒序列出实际生成的版本 |
| `GET /requirements/{id}/changes/{version}` | 查看某一版的快照及关联申请编号 |
| `GET /requirements/{id}/changes/compare?fromVersion=2&toVersion=3` | 比较同一需求的任意两个版本，起始版本须小于目标版本 |
| `GET /requirements/document` | 下载全项目当前已确认需求的 UTF-8 Markdown 清单 |

申请状态为 `PENDING`、`APPROVED`、`REJECTED`。申请列表和需求历史默认使用 `offset=0&limit=50`，每页 1 至 100 条。项目归档后仍可查询和导出，恢复后可以继续处理。

### 提出变更

假设项目 ID 为 7，需求 ID 为 12，已确认的版本为 2。下面的请求在原有标题上修改描述和类型。

```http
POST /api/v1/projects/7/change-requests
Content-Type: application/json

{
  "requirementId": 12,
  "version": 2,
  "description": "试点门店允许顾客至少提前 20 分钟取消预约，恰好 20 分钟也可以。",
  "kind": "CONSTRAINT",
  "reason": "试点门店协商后希望缩短取消时限。",
  "impact": "修改页面提示和服务端校验，增加恰好 20 分钟的边界测试。"
}
```

- `requirementId` 和 `version` 为 JSON 正整数。每条需求同一时间只能有一份待审申请。仍是草稿时请先按[审核指南](requirements.md#审核需求草稿)处理。
- `title`、`description`、`kind` 至少实际改变一项，未提供或为 `null` 的字段保留原值。标题最多 200 个字符，描述最多 1000 个字符。类型可选 `FEATURE`、`CONSTRAINT`、`PREFERENCE`、`FACT`。
- `reason` 说明为什么要改，最多 500 个字符。`impact` 说明对范围、工期、成本或验收的影响，最多 1000 个字符。两项都必填。
- 自习室可另加 `"bookingWindowChange":{"baseChangeId":0,"fromDays":7,"toDays":10}`，拟议类型须为 `CONSTRAINT`。按[项目验收计划](booking-window-changes.md#用-api-复现)填写当前来源和天数，新值是与当前不同的 1 至 30 的整数。每个项目只能有一份待审的上限变更，否则返回 409 `WINDOW_CHANGE_PENDING`。提交和批准时均会核对原规则，遇到 409 `ACCEPTANCE_RULE_CHANGED` 请刷新计划再核对。
- 可同时提供 `sourceMessageId` 和 `sourceQuote`，引用本项目任一会话中的甲方回答。引文最多 600 个字符，必须是该回答中的连续原文。响应中的 `sourceSessionId` 和 `sourceSequenceNo` 可用于定位原文。原需求的首次采访出处始终保留。

成功后，`id` 是申请编号，`requirementId` 是需求编号。`baseVersion` 表示本次申请所依据的版本。`before` 取自该版固定快照，`proposed` 给出合并后的完整拟议内容。以后再变更同一条需求，旧申请的对照内容也不会随之变化。

### 处理申请

先核对 `before`、`proposed` 和 `impact`。假设申请编号为 35，批准请求如下。

```http
POST /api/v1/projects/7/change-requests/35/approve
Content-Type: application/json

{
  "version": 2,
  "reason": "同意在试点门店实施，保留边界测试。"
}
```

处理时的 `version` 填申请的 `baseVersion`。审批请求只接受版本和处理原因。批准时原因选填，驳回时必填，最多 500 个字符。处理原因保存在 `decisionReason`，与最初的申请原因 `reason` 分开。

| 操作 | 申请结果 | 当前需求 | 清单 |
| --- | --- | --- | --- |
| 提交 | `PENDING` | 保持已确认的第 2 版 | 保留原内容 |
| 批准 | `APPROVED`，`appliedVersion=3` | 第 3 版，状态仍是 `CONFIRMED` | 展示新内容和申请编号 |
| 驳回 | `REJECTED`，`appliedVersion=null` | 保持已确认的第 2 版 | 保留原内容 |

批准和驳回是互斥的决定。如果希望修改正在讨论的方案，先驳回并记录理由，再按当前版本重新申请。如果只是纠正误审，可以在没有待审申请时重新打开需求。重新打开会将需求转为草稿，暂时移出已确认清单。

### 对比版本和追溯原因

比较接口返回 `requirementId`、`fromVersion`、`toVersion` 和 `differences`。每一项都带有 `field`、`before` 和 `after`。例如上面的试点方案改变了描述和类型，类型一项如下。

```json
{
  "field": "kind",
  "before": "PREFERENCE",
  "after": "CONSTRAINT"
}
```

只比较标题、描述、类型和状态。只要两版的这四项相同，`differences` 就是空数组。已批准的变更在历史中记为 `UPDATED`，其 `changeRequestId` 可以查回原申请。被驳回的方案可用 `GET /change-requests?requirementId=12&status=REJECTED` 找到。

下载文件名为 `project-7-requirements.md`。清单按需求 ID 升序展示全部已确认需求，列出稳定编号、当前版本、类型、标题、描述，以及当前版本对应的变更申请编号（如有）。草稿、已驳回需求、未生效方案、采访原文和内部审批意见均不导出。

## 错误与重试

| HTTP 和错误码 | 处理方式 |
| --- | --- |
| 400 `INVALID_REQUEST` | 检查字段、版本格式、引文及申请原因和影响。不能提交内容完全相同的申请 |
| 404 `PROJECT_NOT_FOUND`、`REQUIREMENT_NOT_FOUND`、`REQUIREMENT_VERSION_NOT_FOUND`、`CHANGE_REQUEST_NOT_FOUND` | 核对项目、需求、版本和申请 ID |
| 409 `REQUIREMENT_STATUS_CONFLICT`、`REQUIREMENT_VERSION_CONFLICT` | 重新查询当前需求和申请，核对有效版本后再决定是否提交 |
| 409 `CHANGE_REQUEST_PENDING` | 先查待审申请，处理完才能再次申请或重新打开需求 |
| 409 `CHANGE_REQUEST_DECIDED` | 申请已处理，直接查询其结果。重复提交不会再产生版本 |
| 409 `PROJECT_ARCHIVED`、`PROJECT_SCENARIO_UNAVAILABLE` | 恢复项目或原有场景版本后继续 |
| 409 `REQUIREMENT_HISTORY_INCOMPLETE` | 已确认版本的快照缺失或与当前内容不符，先核对数据和备份 |
| 503 `DATABASE_UNAVAILABLE` | 检查 MySQL，恢复后先查申请状态再决定是否重试 |

[变更申请服务](../dev-arena-server/src/main/java/com/devarena/requirement/service/ChangeRequestService.java) 与[需求服务](../dev-arena-server/src/main/java/com/devarena/requirement/service/RequirementService.java) 使用同一项目锁和事务。审批时会再次检查当前版本和申请状态，内容更新、版本快照和申请处理结果一起提交。任何一步失败都会回滚。数据库约束和核对 SQL 见[数据库指南](database.md)。
