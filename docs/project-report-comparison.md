# 项目评审对比与进步分析

同一个自习室项目，确认需求后区间下限从 5.88 升到 29.41。随后提出一份变更申请，下限又降到 25。**第二次变化没有产生新的失分**。此时变更管理开始参与计分，适用分值从 85 增至 100，已得的 25 分仍然保留。

在自习室项目里，两次平台验收都可能通过 15/15，而王经理只有第二次订到了座位。打开[两次交付的评审对比](images/delivery-comparison-v1.3.3.png)，查看分数区间维持不变时，哪个返工问题有了修复证据。若两次评审都包含[回归清单](regression-batches.md)，还可对照当时的失败、阻塞和待验证项数。再练习时打开的是当前清单，历史统计保持原样。

你可以选两份[历史评审报告](project-reports.md)，查看各维度的得分变化、哪些指标有进步、哪些证据还没补齐，再按后一份报告里的建议继续练习。对比和导出都是只读操作，使用保存的分数、计数和建议。不会重新评分、调用模型、连接学员应用或写入项目。

两份报告有[回归练习](regression-practice.md)时，可分别查看评审当时的推荐、练习状态和验证方法。这里的「已验证」表示专项练习通过，甲方是否确认修复仍看交付表现。点击练习入口会按现行规则打开原题，确认后才复测。

## 在工作台对比两次评审

启用 `mysql` 后，打开[工作台](../dev-arena-web/README.md#第一次启动)，选择「我的项目 → 项目复盘 → 评审对比」。用 `demo,mysql` 即可完成练习。

1. 在自习室项目中，完成一轮访谈，确认一条有出处的需求。进入「AI 评审」生成本地报告。
2. 为这条需求提交变更申请，暂时不审批。再生成一份本地报告。
3. 打开「评审对比」，点「变更管理」。在[下面这组记录](images/project-comparison-scope-v1.1.12.png)中，前一次没有申请，后一次有一份待审申请。已得的 25 分不变，新增 15 分待评。适用分增加，所以百分制下限由 `25 ÷ 85 × 100 ≈ 29.41` 变为 `25 ÷ 100 × 100 = 25`。

![两份报告的原始得分相同，变更管理从不适用变为待评，页面提示计分范围变化](images/project-comparison-scope-v1.1.12.png)

如果之后又保存了报告，可以[跨页选择这两份](images/project-comparison-mobile-v1.1.12.png)。先点哪一份都可以，页面根据列表中的保存顺序区分前后。确认后可复制浏览器地址，刷新时继续查看同一对。打开「前一次」或「后一次」能阅读原报告，使用浏览器后退键即可返回对比。

有正式成绩时，可参考[修复重复提交后的对比](images/project-comparison-v1.1.12.png)。点「有进步 → 故障演练结果」，查看两次的数量、得分及截止演练编号。两次验收基线不同时，还可在同一处打开对应的验收报告。筛选只影响屏幕上的指标列表，导出的 Markdown 包含两次评审的完整分析。

## 直接对比已有报告

升级时按[数据库指南](database.md)更新后端，无需重做评审。已归档的项目也能对比。V1.0.3 及以前的执行记录缺少评语快照，不能代替评审报告。

在 IDEA 的 HTTP 客户端中，将 `42` 换成实际项目编号，依次执行以下三个请求。也可以直接使用 [project-report-comparison.http](../dev-arena-server/project-report-comparison.http) 的第 11 至 13 步。

```http
@reports = http://127.0.0.1:8080/api/v1/projects/42/review/reports

### 1. 列表按保存顺序倒排，第一条是较晚的报告
GET {{reports}}?limit=2

> {%
    const rows = response.body.reports;
    client.assert(response.status === 200 && rows.length === 2, "本项目至少需要两份报告");
    client.global.set("earlier", rows[1].reportId);
    client.global.set("later", rows[0].reportId);
%}

### 2. 查看两次评审的变化
GET {{reports}}/compare?fromReportId={{earlier}}&toReportId={{later}}

### 3. 下载同一份分析
GET {{reports}}/compare/document?fromReportId={{earlier}}&toReportId={{later}}
```

`fromReportId` 是先保存的报告，`toReportId` 是后保存的报告。也可以选择不相邻的两份，例如第一次采访后和最后一次复测后的报告。可跨 `DEMO` 和 `LIVE` 对比，评语措辞和模型来源不参与计分。并发评审时以保存顺序为准，较晚返回的评审可能使用更早取得的证据，请结合 `verification` 中的验收和演练编号判断。

## 从一个新项目开始

使用 `demo,mysql` 启动后端后，顺序运行 [14 步练习](../dev-arena-server/project-report-comparison.http)。示例第 1 步会新建练习并采访王经理，真实模型配置下这一步可能计费。四次项目评审都使用本地模式，无需学员应用。

| 步骤 | 操作 | 已得 / 适用 | 待评区间 | 可以观察到的变化 |
| --- | --- | ---: | ---: | --- |
| 1、2 | 采访并提取一条草稿 | 5 / 85 | 5.88 至 100 | 已分析问答，草稿待审核 |
| 3 至 5 | 确认需求，再对比 | 25 / 85 | 29.41 至 100 | 需求审核和原始出处各增加 10 分，下限合计增加 23.53 |
| 6 至 8 | 提交改名申请 | 25 / 100 | 25 至 100 | 新增 15 分待评权重，`basis=SCOPE_CHANGED` |
| 9、10 | 驳回改名申请 | 40 / 100 | 40 至 100 | 申请已有决定，变更管理得分增加 15 |
| 11 至 14 | 取最近两份、对比、导出并回查 | 40 / 100 | 40 至 100 | 仍然只有四份报告，回查不会新建报告 |

## 如何读对比结果

优先看 `summary` 和 `basis`，再看 `progress`。所有差值按**后一份减前一份**计算，沿用当时保存的两位小数。未提供的差值返回 `null`。`0` 表示可以比较且差值为零。

| `basis` | 本次可以比较的内容 |
| --- | --- |
| `FINAL_SCORES` | 两份均为 `SCORED`，且适用指标相同。`scoreDelta` 为两次正式百分制成绩之差 |
| `PARTIAL_RANGES` | 两份均为 `PARTIAL`，且适用指标相同。`minimumDelta` 和 `maximumDelta` 分别为下限、上限的变化，正式总分差留空 |
| `NOW_SCORED` | 前一次仍有待评项，后一次已出正式成绩。保留两个原始结果 |
| `NOW_PARTIAL` | 前一次已出正式成绩，后一次有待评项。如重新验收后，新基线下的演练还没做完 |
| `SCOPE_CHANGED` | 适用指标不同。即使两份已经正式出分，也只看各自成绩和原始分变化，不计算百分制差值 |

例如没有变更申请时，适用分为 85。三道演练由两道通过、一道失败变为全部通过，其余指标保持满分。故障处理原始分从 16.67 增至 25，`delta.earned=8.33`。正式成绩从 90.20 提高到 100.00，`scoreDelta=9.80`。两种差值的单位不同。

| 字段 | 阅读方法 |
| --- | --- |
| `from`、`to` | 各自的报告编号、保存时间、评审来源、分数或区间、分值明细、验证摘要。`source` 打开当时的完整报告 |
| `delta` | 原始分值变化。`earned` 为已得，`lost` 为已确定失分，`pending` 为待评，三者之和等于适用分值变化 `applicable` |
| `progress.improved`、`progress.regressed` | 有进步和有退步的指标编号 |
| `progress.failed`、`progress.pending` | 后一份仍有明确失分或仍待评的指标。有些指标部分通过，可能同时出现在多个列表中 |
| `dimensions[]` | 四个维度的 `before`、`after` 和 `delta`，按后一份报告的顺序返回 |
| `dimensions[].items[]` | 七项指标各自的 `change` 和前后依据。`counts` 含统计总数、达标数、未达标数、待评数。`detail` 给出文字说明，`source` 提供回查路径 |
| `notes` | 提醒核对演练基线、已关联但未验证的需求、统计数量变化等情况 |
| `from.delivery`、`to.delivery` | 每一侧独立保留[甲方交付表现](delivery-review.md)和当时的练习。缺少快照时明确标记，不当作零次返工。交付统计不计算分差 |
| `nextSteps` | 直接使用后一份报告保存的建议。优先阅读 `goal`，按 `action` 操作，再用 `verify` 核对结果 |

每个指标只给出一个变化标记。判定同时参考原始分和计数，避免把新增待测项、减少样本或单纯改写评语当成修复。`progress.failed` 和 `progress.pending` 根据实际计数或待评状态提取，即使四舍五入后分值显示为 0.00，也会保留未处理项。

| `change` | 解释 |
| --- | --- |
| `IMPROVED` | 已得分和达标数增加，失分及未达标数均未增加 |
| `REGRESSED` | 已得分和达标数减少，同时失分和未达标数增加 |
| `NEW_LOSS` | 有新增的明确失分和未达标记录，未满足退步条件。例如待评项第一次得出失败结论 |
| `MORE_PENDING` | 待评分值增加，如旧基线下的演练需要在新基线上重做 |
| `MIXED` | 已得分与明确失分都增加。例如一次补做的题目中有的通过、有的失败 |
| `SCOPE_CHANGED` | 指标开始或停止参与评分 |
| `EVIDENCE_CHANGED` | 其他计数、状态或依据变化。例如为已确认需求关联了用例，但还没有复测 |
| `UNCHANGED` | 指标状态、计数和依据说明均未改变。重复验收所得结论相同时，报告编号可能不同 |

这些指标反映汇总结果。要定位具体修复，沿两份报告的验收编号使用[验收对比](acceptance-history.md)，或按演练截止编号查看[故障演练复盘](incident-review.md)。需求清单等动态入口显示打开时的最新状态。

## 导出与错误处理

`/compare/document` 返回 UTF-8 编码的 `text/markdown` 附件，文件名为 `project-{projectId}-review-comparison.md`。文档含两份成绩、维度表、指标依据、练习建议、验证方法及报告路径。只要一侧有交付快照，还会列出两次的交付次数、通过情况和练习建议。文件中可能包含真实模型生成的建议，请在分享前确认内容。两个成功响应都带 `Cache-Control: no-store`。

| 返回结果 | 处理方式 |
| --- | --- |
| 400 `INVALID_REQUEST` | 仅传 `fromReportId` 和 `toReportId` 各一次，使用两个不同的完整 UUID，并按先后顺序填写 |
| 404 `PROJECT_NOT_FOUND` 或 `PROJECT_REPORT_NOT_FOUND` | 核对项目和报告列表。两份报告必须属于同一项目 |
| 409 `PROJECT_REPORTS_INCOMPATIBLE` | 场景、评分规则版本、指标归属或权重不一致，或两份已记录的验收套件版本、预约上限及审批来源、演练目录版本不同。可以分别查看原始报告，或用[验收对比](acceptance-history.md)单独核对边界变化 |
| 500 `PROJECT_REPORT_INVALID` | 快照格式、内容校验或评分结构异常。保留原报告核对数据，接口不会改用最新报告 |

[查询入口](../dev-arena-server/src/main/java/com/devarena/review/ProjectReportController.java)从[报告服务](../dev-arena-server/src/main/java/com/devarena/review/ProjectReportHistory.java)取得两份通过校验的快照。[进步分析](../dev-arena-server/src/main/java/com/devarena/review/ProjectProgress.java)按稳定的维度和指标编号对齐，[文档导出](../dev-arena-server/src/main/java/com/devarena/review/ProjectComparisonDocument.java)复用同一份[对比结果](../dev-arena-server/src/main/java/com/devarena/review/ProjectReportComparison.java)。可查看[判定测试](../dev-arena-server/src/test/java/com/devarena/review/ProjectProgressTest.java)与[项目接口集成测试](../dev-arena-server/src/test/java/com/devarena/ProjectReportComparisonIT.java)。
