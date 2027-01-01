# 项目评分

[甲方交付表现](delivery-review.md)单独记录。专项返工、待核实和修复不会直接增减分数。重新验收或处理新需求可能改变原有指标，核对分差时请查看各自的计分依据。

自习室的 15 项验收全部通过，一条已确认需求也已核实，但只完成了重复提交演练。这时成绩是多少？

**当前区间为 80.39 至 100 分，正式总分暂空。** 需求分析得到 25 分，功能实现得到 35 分，第一道演练得到 8.33 分。没有变更申请，适用分为 85。按 `68.33 ÷ 85 × 100` 计算下限。并发抢座和通知延迟仍有 16.67 分待评。

## 在浏览器里体验

按[工作台指南](../dev-arena-web/README.md#第一次启动)用 `demo,mysql` 启动后端就可以查项目分数。只运行 `demo` 时，在「使用指南 → 查看评分规则」也能看到四个维度和七项指标。计分规则版本仍为 `1.0.2`。保存两份评审后可以[对比评分和指标依据](project-report-comparison.md#在工作台对比两次评审)。

打开「我的项目」，选择一个自习室项目，进入「项目复盘 → 项目评分」。点「查看折算说明」核对上例的分母和上下限。选择「故障处理」后点「回看本轮演练」，可以核对截至评分所用演练编号的结果。

![自习室项目两题未完成，适用分值为 85 分，分数区间为 80.39 至 100](images/project-score-v1.1.10.png)

### 用回执查清失分原因

另一个[重复提交练习](images/project-score-loss-v1.1.10.png)三题都已执行，只有重复提交失败。该维度得到 16.67 分、失去 8.33 分。全部适用指标已有结论，最终得分为 `76.67 ÷ 85 × 100 ≈ 90.20`。

1. 选择「故障处理 → 查看失分明细」。同一请求的两次响应都是 `201 CREATED`，只有一个预约号。应先查重复请求的返回码，不能据此断定数据库里创建了两条预约。
2. 点「打开原演练报告」核对这道题的执行记录。即使最后执行的是另一道题，这里也会定位到失分的那次演练。修复后重新演练，再点「刷新评分」。
3. [还有一题待评时](images/project-score-mobile-v1.1.10.png)，通过、失败、未执行各一题，当前区间为 80.39 至 90.19。按下文的累计边界舍入后，三部分分别为 8.33、8.34 和 8.33 分。

「功能实现」分开列出失败的检查项和验证失败的需求版本。同一检查可能同时影响两项指标。点「核对这条需求」可看当前版本关联的用例。验收报告按编号回查，需求出处和当前覆盖按展开时的记录查询。如果明细与评分中的报告编号或统计不符，请先刷新评分。更多入口见[工作台使用说明](../dev-arena-web/README.md#项目评分与评分依据)。

## 查询自己的项目

从 V1.0.1 升级时，使用 JDK 21 重新构建并重启后端即可。启用 `mysql` 后 [Flyway 自动升级数据库](database.md)，无需变更 `.env`、更新学员应用或重跑已有报告。

| GET 路径 | 使用条件 | 返回内容 |
| --- | --- | --- |
| `/api/v1/scoring/rules` | 任意模式，含单独的 `demo` | 规则版本、总分、计算说明、维度、指标和权重 |
| `/api/v1/projects/{projectId}/review/score` | 启用 `mysql` | 当前项目的分数或区间、分项依据、验证摘要和待核对项 |

两个请求都只读，返回 `Cache-Control: no-store`。评分只使用已有记录，关闭学员应用后也能查询。它不调用大模型，不写入分数或事件。已归档项目同样可查。要了解平台 Agent 回答固定问题的表现，参阅[固定用例评测](evaluations.md)。

需要按优先级列出改进建议时，点「打开 AI 评审」，确认后[生成评审报告](project-feedback.md#在浏览器里体验)。评审响应中的 `assessment` 与这里的评分结构相同，模型不能修改得分或指标依据。

在 PowerShell 中把 `42` 换成[项目列表](projects.md)中的实际编号。

```powershell
$api = 'http://127.0.0.1:8080/api/v1'
$projectId = 42
$result = Invoke-RestMethod "$api/projects/$projectId/review/score"
$result | Select-Object projectId, rulesVersion, status, score, range
$result.dimensions.items | Select-Object title, state, detail, source
$result.findings | Format-Table code, message, source
```

项目编号必须是正整数。两个接口都不接受查询参数，无法通过请求覆盖权重、指定旧版本或切换项目。参数不合法返回 `400`，项目不存在返回 `404 PROJECT_NOT_FOUND`。若保存的验收摘要和明细矛盾，会沿用复盘接口的 `500 ACCEPTANCE_REPORT_INVALID`，请核对原始报告。

## 四个维度如何计分

规则 `1.0.2` 评估已记录的处理进度、需求出处和实际验证结果。确认与驳回都代表完成了一次决定，**分数无法判断提问是否深入、审批是否合理或排障思路是否正确**。

| 维度 | 指标 | 分值 | 计算依据 |
| --- | --- | ---: | --- |
| 需求分析 | `TURN_ANALYSIS` | 5 | 已分析的完整问答轮数占比。待分析的轮次保留待评分值 |
| 需求分析 | `REQUIREMENT_REVIEW` | 10 | 按当前需求条数统计，确认、驳回算已审核，草稿待评。修订多次仍算一条 |
| 需求分析 | `SOURCE_TRACE` | 10 | 已确认需求中，保留原始消息编号和引文的条数占比。缺少出处的部分失分 |
| 变更管理 | `CHANGE_RESOLUTION` | 15 | 按申请份数统计，批准、驳回算已处理，待审申请待评。没有申请时排除此项 |
| 功能实现 | `ACCEPTANCE_CHECKS` | 20 | 最新有效验收中通过的检查项占比。失败失分，阻塞、跳过待评 |
| 功能实现 | `REQUIREMENT_VERIFICATION` | 15 | 按已确认需求统计，当前版本及其用例关联均匹配时才采用相应结果。通过得分，失败失分，未关联、未执行或阻塞待评 |
| 故障处理 | `INCIDENT_RESULTS` | 25 | 同一验收基线与演练目录下，每题取最近保存的结果。通过得分，失败失分，阻塞或未执行待评 |

没有完整问答、尚无已确认需求或未验收时，对应指标保留全部待评分值。没有变更申请时，15 分变更权重从分母中移除。若之后提交第一份申请，适用分恢复为 100，审批前这 15 分都待评。

### 看懂返回结果

先看顶层 `status`。只有 `SCORED` 的 `score` 才是百分制总分。

| 项目状态 | 返回值 | 如何处理 |
| --- | --- | --- |
| `NO_EVIDENCE` | 总分、区间均为空 | 暂无可评分的问答、需求、变更或验收，可先采访甲方 |
| `PARTIAL` | `score=null`，返回 `range.minimum` 和 `range.maximum` | 查看各指标的待评份数和 `findings`，补充缺少的证据 |
| `SCORED` | 返回 `score`，`range=null` | 所有适用项均有结论。明确失败也有结论，按其份额扣分 |
| `REVIEW_REQUIRED` | 总分、区间均为空 | 当前验收或同一基线下的演练存在清理疑点，先核对回执和实际预约 |
| `UNSUPPORTED` | 总分、区间均为空 | 原场景版本不可用，或缺少验收套件或演练目录。茶饮店项目目前属于此类 |

`dimensions[].items[]` 中每项都有 `detail` 和同一项目下的 `source`。将 `source` 拼在后端地址之后即可查看依据。`counts` 中 `total` 为分母，`met` 为达到要求的份数，`missed` 为明确失分的份数，`pending` 为待评份数。没有待评事项时为 `SCORED`，全部待评或分母为零时为 `WAITING`，部分待评时为 `PARTIAL`。`NOT_APPLICABLE` 和 `UNAVAILABLE` 分别代表指标不适用和缺少场景支持，两者 `counts` 都为空。

### 分值如何折算

顶层、维度和指标都使用相同的 `points` 结构。`weight` 为原始权重，`applicable = weight - excluded`，`earned + lost + pending + excluded = weight`。下面是开头示例对应的部分返回字段。

```json
{
  "rulesVersion": "1.0.2",
  "status": "PARTIAL",
  "score": null,
  "range": { "minimum": 80.39, "maximum": 100.00 },
  "points": {
    "weight": 100, "applicable": 85,
    "earned": 68.33, "lost": 0.00, "pending": 16.67, "excluded": 15
  }
}
```

1. 每项按份数等分。已得分按 `权重 × met ÷ total` 计算，已确定分按 `权重 × (met + missed) ÷ total` 计算，均四舍五入到两位小数。两者之差为失分，剩余权重为待评分。这样，25 分的三题分别通过、失败、待评时，三部分依次为 8.33、8.34、8.33 分。
2. 逐项相加。总分或区间下限为 `earned ÷ applicable × 100`，区间上限为 `(earned + pending) ÷ applicable × 100`，最终结果也保留两位小数。上限假设所有待评事项都通过，适用于当前这批证据。新增需求、申请或重做演练后会重算。
3. 是否仍有待评事项取决于原始计数。即使某个待评份额小到舍入后显示为零，只要仍有事项未决，`score` 就为空。

### 为什么重新查询时分数会变化

- 只修改文字的申请获批后，[需求覆盖](coverage.md)按新版本和关联认定，重新分配用例后仍需实际复测。旧版验收的整轮检查可以继续计入 20 分，但不能凭旧版记录给新版需求的验证分。缺少需求快照的旧报告同理。
- 如果[同时调整预约上限](booking-window-changes.md)，整轮验收依据已经改变，原验收和基于它的演练暂时不能提供当前成绩。请按新上限验收，再以新验收编号做演练。Java 自测结果不参与计分。
- 当前实现将每条已确认需求纳入验证。对自动检查尚未涵盖的偏好等需求，保留待评并据实查看区间。请勿为了得到正式总分而分配无关用例。
- 重新检查接入、应用版本或场景发生变化时，旧报告可能失效。评分不会回退到更早的成功报告。每次新的正常验收都会形成新的[演练基线](incident-review.md)，上轮通过的题目不能带入本轮。
- 演练按题目统计。连续通过同一题不会累加，一题从通过变为失败时会按最新结果失分。有三题且其余各项全部通过、没有变更申请时，两题通过一题失败得到 `76.67 ÷ 85 × 100 = 90.20` 分。
- 同一基线下曾有一次清理待核对，之后重试通过仍需核对。更早基线的清理提示保留在 `findings`，请按原回执处理。换基线不会消除历史问题。

## 在 IDEA 复现

使用 `demo,mysql` 启动后端，在仓库根目录运行 `java dev-arena-examples/learner-app/LearnerApp.java`，按顺序执行 [project-score.http](../dev-arena-server/project-score.http)。第 2 步会创建独立练习项目，使用真实模型时采访可能产生费用且结果会变化。第 9、11、13、14 步会实际创建并清理预约，请使用[本机训练应用](study-room.md)。

| 请求 | 可验证的变化 |
| --- | --- |
| 1、2、3 | 规则满分 100。采访后有一条草稿，仅采访分析得到 5 分，区间为 5.88 至 100 |
| 4 至 12 | 确认需求、关联日期边界、完成验收和第一题。区间变为 80.39 至 100 |
| 13 至 16 | 三题通过，85 分适用分全部取得，折算为 100 分。第 16 步仍能回看只完成第一题时的证据 |
| 17、18 | 首次提交变更，15 分变为待评，区间变为 85 至 100 |
| 19、20 | 驳回改名申请，原需求仍然有效。变更已处理，按 100 分适用分计算得到 100 分 |

## 实现与验证

[规则文件](../dev-arena-server/src/main/resources/scoring/project-rules.json)与后端一起打包。[规则加载器](../dev-arena-server/src/main/java/com/devarena/scoring/ScoringRules.java)在启动时校验版本格式、维度和指标的完整性、归属、分值及总分。调整权重时同步更新规则版本、测试和示例，重新构建后生效。

[评分接口](../dev-arena-server/src/main/java/com/devarena/scoring/ProjectScoreController.java)获取同一份[项目复盘](project-review.md)，[评分依据](../dev-arena-server/src/main/java/com/devarena/scoring/ScoreEvidence.java)将已保存的计数对应到七个指标，[评分引擎](../dev-arena-server/src/main/java/com/devarena/scoring/ProjectScoreEngine.java)计算分项、总分和区间。`verification` 保留本次验证摘要和编号。可按编号查看原报告，需求列表等入口会反映查询时的最新状态。单独查询评分不会保存分数。每次成功生成[项目评审报告](project-reports.md)时，会随评语保留该次完整评分，供后续回查。

[两份报告的进步分析](project-report-comparison.md)使用各自保存的分值。当适用分值相同、两次均为 `SCORED` 时，`scoreDelta` 给出正式成绩的差值。例如适用分值为 85 分，演练得分从 16.67 增到 25，原始分增加 8.33，正式成绩从 90.20 提高到 100.00，增加 9.80 分。

[规则测试](../dev-arena-server/src/test/java/com/devarena/scoring/ScoringRulesTest.java)和[计分测试](../dev-arena-server/src/test/java/com/devarena/scoring/ProjectScoreEngineTest.java)无需 Docker。[项目评分集成测试](../dev-arena-server/src/test/java/com/devarena/ProjectScoreIT.java)使用临时 MySQL 和真实自习室示例。启动 Docker 后，在后端目录执行 `.\mvnw.cmd "-Pmysql-it" clean verify` 可运行全部测试。
