import type { Metric, Points } from '../src/projectScore'
import type { comparisonBases, changes } from '../src/reportComparison'
import {
  reportBrief,
  reportKey,
  reviewFeedback,
  savedReport,
  type Document,
} from './project-feedback-data'
import { assessment, metric, value, withFailure, type Sample } from './project-score-data'
import { base } from './project-review-data'

type Basis = keyof typeof comparisonBases
type Movement = keyof typeof changes
export const reports = base + '/review/reports'
export function completed() {
  const sample = withFailure()
  const item = metric(sample, 'INCIDENT_RESULTS')
  Object.assign(sample.verification.incidents, {
    passed: 3,
    failed: 0,
    status: 'PASSED',
    asOfRunId: reportKey(990),
    runCount: 4,
  })
  Object.assign(item, {
    points: value(25),
    counts: { met: 3, missed: 0, pending: 0, total: 3 },
    detail: '通过 3 题，失败 0 题。',
    source: base + '/incidents/review?asOfRunId=' + reportKey(990),
  })
  sample.dimensions[3]!.points = value(25)
  sample.points = value(100, 85, 0, 0, 15)
  sample.score = 100
  sample.findings = []
  return sample
}
export function scopeChange() {
  const sample = assessment()
  sample.points = value(100, 68.33, 0, 31.67)
  sample.range = { minimum: 68.33, maximum: 100 }
  const points = value(15, 0, 0, 15)
  sample.dimensions[1]!.points = points
  Object.assign(metric(sample, 'CHANGE_RESOLUTION'), {
    state: 'WAITING',
    points,
    counts: { total: 1, pending: 1, missed: 0, met: 0 },
    detail: '有一份待审变更。',
  })
  return sample
}

export function doc(n: number, score: Sample, live = false) {
  const feedback = reviewFeedback(score, live)
  if (score.score === 100) {
    Object.assign(feedback.nextSteps[0]!, {
      goal: '保留回归验证依据',
      action: '保存报告编号，复查同一业务行为。',
      verify: '能找到对应的演练回执。',
    })
  }
  return savedReport(n, feedback)
}
function snapshot(d: Document) {
  const { rulesVersion, ...brief } = reportBrief(d)
  const { points, verification } = d.feedback.assessment
  return { ...brief, source: reports + '/' + d.reportId, points, verification }
}
const sub = (a: number, b: number) => Number((b - a).toFixed(2))
function delta(a: Points, b: Points) {
  return {
    earned: sub(a.earned, b.earned),
    lost: sub(a.lost, b.lost),
    pending: sub(a.pending, b.pending),
    applicable: b.applicable - a.applicable,
  }
}
function evidence({ id, title, ...item }: Sample['dimensions'][number]['items'][number]) {
  return item
}
export function comparison(
  first: Document,
  second: Document,
  basis: Basis = 'FINAL_SCORES',
  marks: Partial<Record<Metric, Movement>> = {},
  summary = '核对两次评审的原始记录。',
) {
  const from = snapshot(first),
    to = snapshot(second),
    a = first.feedback.assessment,
    b = second.feedback.assessment
  const dimensions = b.dimensions.map((d) => {
    const before = a.dimensions.find((x) => x.id === d.id)!.points
    return {
      id: d.id,
      title: d.title,
      before,
      after: d.points,
      delta: delta(before, d.points),
      items: d.items.map((i) => {
        const prev = metric(a, i.id)
        return {
          id: i.id,
          title: i.title,
          change: marks[i.id] ?? 'UNCHANGED',
          before: evidence(prev),
          after: evidence(i),
          delta: delta(prev.points, i.points),
        }
      }),
    }
  })
  const items = dimensions.flatMap((d) => d.items)
  const progress = {
    improved: items.filter((i) => i.change === 'IMPROVED').map((i) => i.id),
    regressed: items.filter((i) => i.change === 'REGRESSED').map((i) => i.id),
    failed: items.filter((i) => i.after.counts?.missed).map((i) => i.id),
    pending: items
      .filter((i) => i.after.state === 'WAITING' || i.after.state === 'PARTIAL')
      .map((i) => i.id),
  }
  return {
    projectId: a.projectId,
    scenarioId: a.scenarioId,
    scenarioRevision: a.scenarioRevision,
    rulesVersion: a.rulesVersion,
    from,
    to,
    basis,
    summary,
    progress,
    notes: [] as string[],
    dimensions,
    delta: delta(a.points, b.points),
    nextSteps: second.feedback.nextSteps,
    scoreDelta: basis === 'FINAL_SCORES' ? sub(a.score!, b.score!) : null,
    minimumDelta: basis === 'PARTIAL_RANGES' ? sub(a.range!.minimum, b.range!.minimum) : null,
    maximumDelta: basis === 'PARTIAL_RANGES' ? sub(a.range!.maximum, b.range!.maximum) : null,
  }
}
export function formal() {
  const a = doc(7, withFailure()),
    b = doc(8, completed(), true)
  const result = comparison(
    a,
    b,
    'FINAL_SCORES',
    { INCIDENT_RESULTS: 'IMPROVED' },
    '正式成绩从 90.20 分提高到 100.00 分，增加 9.80 分。',
  )
  return { a, b, result }
}
export type Analysis = ReturnType<typeof comparison>
export function pairOf(c: Analysis) {
  return { fromReportId: c.from.reportId, toReportId: c.to.reportId }
}

// 后端项目评审进步分析文档样例。固定两次演练的来源、分值和结论。
export function documentText(r: Analysis) {
  return [
    '# 项目 7 · 评审进步分析',
    '',
    '场景 study-room v' + r.scenarioRevision + ' · 评分规则 1.0.2',
    '',
    '**' + r.summary + '**',
    '',
    '| 前 | 2026-11-08T09:30:00.007Z | demo | 90.20 分 | 76.67 / 85 | 8.33 | 0 |',
    '| 后 | 2026-11-08T09:30:00.008Z | deepseek | 100.00 分 | 85 / 85 | 0 | 0 |',
    '',
    '## 维度分值',
    '',
    '| 故障处理 | 16.67 / 25 | 25 / 25 | +8.33 | -8.33 | 0 |',
    '',
    '## 指标变化与依据',
    '',
    ...r.dimensions.flatMap((d) =>
      d.items.map(
        (i) =>
          '| ' +
          i.title +
          ' | ' +
          (i.id === 'INCIDENT_RESULTS' ? '有进步' : '无变化') +
          ' | ' +
          i.before.detail +
          ' | ' +
          i.after.detail +
          ' |',
      ),
    ),
    '',
    '## 后一份报告的练习建议',
    '',
    '1. **保留回归验证依据**　保存报告编号，复查同一业务行为。',
    '   - **如何验证**　能找到对应的演练回执。',
    '',
    '## 原始报告',
    '',
    '- 前一份　' + r.from.source,
    '- 后一份　' + r.to.source,
    '',
  ].join('\n')
}
