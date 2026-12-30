import { failed, receipt, room, summary } from './acceptance-data'
import { drill } from './incident-data'
import { base, overview } from './project-review-data'
import type { Area, Counts, Metric, Points, ScoreItem } from '../src/projectScore'

export const runId = receipt(5).runId
export const anchor = drill().runId

export function value(weight: number, earned = weight, lost = 0, pending = 0, excluded = 0): Points {
  return { weight, applicable: weight - excluded, earned, lost, pending, excluded }
}
const exclude = (n: number) => value(n, 0, 0, 0, n)
const waiting = (n: number) => value(n, 0, 0, n)
const met = (n: number): Counts => ({ total: n, met: n, missed: 0, pending: 0 })

function item(
  id: Metric,
  title: string,
  points: Points,
  counts: Counts | null,
  detail: string,
  path: string,
  state: ScoreItem['state'] = 'SCORED',
) {
  return { id, title, state, points, counts, detail, source: base + path }
}
function dimension(id: Area, title: string, points: Points, ...items: ReturnType<typeof item>[]) {
  return { id, title, points, items }
}

export function assessment() {
  const { verification, findings } = overview()
  Object.assign(verification.coverage, { passed: 1, notRun: 0 })
  return {
    projectId: room.id,
    scenarioId: room.scenarioId,
    scenarioRevision: room.scenarioRevision,
    rulesVersion: '1.0.2',
    status: 'PARTIAL',
    score: null as number | null,
    range: { minimum: 80.39, maximum: 100 } as { minimum: number; maximum: number } | null,
    points: value(100, 68.33, 0, 16.67, 15),
    verification,
    dimensions: [
      dimension(
        'REQUIREMENTS',
        '需求分析',
        value(25),
        item('TURN_ANALYSIS', '采访分析进度', value(5), met(1), '已分析 1 轮，待分析 0 轮。', '/review'),
        item(
          'REQUIREMENT_REVIEW',
          '需求审核进度',
          value(10),
          met(1),
          '确认 1 条，待审核 0 条。',
          '/requirements',
        ),
        item(
          'SOURCE_TRACE',
          '已确认需求的原始出处',
          value(10),
          met(1),
          '有 1 条保留了原始消息编号和引文。',
          '/requirements?status=CONFIRMED',
        ),
      ),
      dimension(
        'CHANGES',
        '变更管理',
        exclude(15),
        item(
          'CHANGE_RESOLUTION',
          '变更申请处理进度',
          exclude(15),
          null,
          '项目没有变更申请，此项不参与折算。',
          '/change-requests',
          'NOT_APPLICABLE',
        ),
      ),
      dimension(
        'IMPLEMENTATION',
        '功能实现',
        value(35),
        item(
          'ACCEPTANCE_CHECKS',
          '自动验收结果',
          value(20),
          met(3),
          '通过 3 项，失败 0 项。',
          '/acceptance/runs/' + runId,
        ),
        item(
          'REQUIREMENT_VERIFICATION',
          '当前需求版本验证',
          value(15),
          met(1),
          '当前版本通过 1 条。',
          '/acceptance/coverage',
        ),
      ),
      dimension(
        'INCIDENTS',
        '故障处理',
        value(25, 8.33, 0, 16.67),
        item(
          'INCIDENT_RESULTS',
          '故障演练结果',
          value(25, 8.33, 0, 16.67),
          { total: 3, met: 1, missed: 0, pending: 2 },
          '通过 1 题，失败 0 题，阻塞 0 题，未执行 2 题。',
          '/incidents/review?asOfRunId=' + anchor,
          'PARTIAL',
        ),
      ),
    ],
    findings: findings.filter((f) => f.code === 'INCIDENTS'),
  }
}
export type Sample = ReturnType<typeof assessment>
export function metric(s: Sample, id: Metric) {
  return s.dimensions.flatMap((a) => a.items).find((i) => i.id === id)!
}
export function policy() {
  const s = assessment()
  return {
    version: s.rulesVersion,
    maxScore: 100,
    policy: ['按每项的原始计数判断是否仍有待评事项。'],
    dimensions: s.dimensions.map((area) => ({
      id: area.id,
      title: area.title,
      points: area.points.weight,
      rules: area.items.map((row) => ({
        id: row.id,
        title: row.title,
        points: row.points.weight,
        description: row.title + '的计分说明。',
      })),
    })),
  }
}
// 三种计数下手工核算的边界值，不复用应用的折算函数。
export function withFailure(pending = false) {
  const s = assessment()
  Object.assign(s.verification.incidents, {
    runCount: pending ? 2 : 3,
    passed: pending ? 1 : 2,
    failed: 1,
    notRun: pending ? 1 : 0,
    triggered: pending ? 2 : 3,
    status: 'FAILED',
  })
  const points = pending ? value(25, 8.33, 8.34, 8.33) : value(25, 16.67, 8.33)
  s.dimensions[3]!.points = { ...points }
  Object.assign(metric(s, 'INCIDENT_RESULTS'), {
    state: pending ? 'PARTIAL' : 'SCORED',
    points,
    counts: { total: 3, met: pending ? 1 : 2, missed: 1, pending: pending ? 1 : 0 },
    detail: pending ? '通过 1 题，失败 1 题，未执行 1 题。' : '通过 2 题，失败 1 题。',
  })
  s.findings[0]!.message = '本轮演练有 1 题失败。'
  s.status = pending ? 'PARTIAL' : 'SCORED'
  s.score = pending ? null : 90.2
  s.range = pending ? { minimum: 80.39, maximum: 90.19 } : null
  s.points = pending ? value(100, 68.33, 8.34, 8.33, 15) : value(100, 76.67, 8.33, 0, 15)
  return s
}

export function warning() {
  const s = assessment()
  s.status = 'REVIEW_REQUIRED'
  s.range = null
  Object.assign(s.verification.incidents, { cleanupReviewCount: 1, status: 'REVIEW_REQUIRED' })
  s.findings.unshift({
    code: 'INCIDENT_CLEANUP',
    message: '演练有一份清理回执待核对。',
    source: base + '/incidents/runs?cleanupStatus=REVIEW_REQUIRED',
  })
  return s
}
export function empty() {
  const s = assessment()
  s.status = 'NO_EVIDENCE'
  s.range = null
  s.points = value(100, 0, 0, 85, 15)
  const v = s.verification
  Object.assign(v, { state: 'NOT_RUN', latestRunId: null, acceptance: null })
  Object.assign(v.coverage, { total: 0, covered: 0, coverageRate: null, passed: 0, reason: 'NO_RUN' })
  Object.assign(v.incidents, {
    status: 'NOT_RUN',
    acceptanceRunId: null,
    asOfRunId: null,
    passed: 0,
    triggered: 0,
    notRun: 3,
    runCount: 0,
  })
  for (const a of s.dimensions) {
    if (a.id === 'CHANGES') continue
    a.points = waiting(a.points.weight)
    for (const i of a.items) {
      i.points = waiting(i.points.weight)
      i.state = 'WAITING'
      i.detail = '尚无对应记录。'
      i.counts = met(0)
    }
  }
  metric(s, 'ACCEPTANCE_CHECKS').source = base + '/acceptance/runs'
  Object.assign(metric(s, 'INCIDENT_RESULTS'), {
    source: base + '/incidents/review',
    counts: { ...met(0), total: 3, pending: 3 },
  })
  s.findings = [{ code: 'NO_INTERVIEWS', message: '尚无问答。', source: base + '/conversations' }]
  return s
}
export function unsupported(missing = false) {
  const s = empty()
  if (!missing) s.scenarioId = 'tea-shop'
  s.status = 'UNSUPPORTED'
  s.points = value(100, 0, 0, 25, 75)
  Object.assign(s.verification, {
    state: missing ? 'SCENARIO_UNAVAILABLE' : 'NO_SUITE',
    coverage: null,
    incidents: null,
  })
  for (const a of s.dimensions.slice(2)) {
    a.points = exclude(a.points.weight)
    for (const i of a.items)
      Object.assign(i, {
        state: 'UNAVAILABLE',
        points: exclude(i.points.weight),
        counts: null,
        detail: '场景不支持本指标。',
        source: base + '/review',
      })
  }
  return s
}

export function failedDelivery() {
  const report = failed(5)
  const s = assessment()
  s.verification.acceptance = summary(report)
  Object.assign(s.verification.coverage, { passed: 0, failed: 1 })
  Object.assign(metric(s, 'ACCEPTANCE_CHECKS'), {
    state: 'PARTIAL',
    points: value(20, 6.67, 6.66, 6.67),
    counts: { total: 3, met: 1, missed: 1, pending: 1 },
    detail: '通过 1 项，失败 1 项，跳过 1 项。',
  })
  Object.assign(metric(s, 'REQUIREMENT_VERIFICATION'), {
    points: value(15, 0, 15),
    counts: { total: 1, met: 0, missed: 1, pending: 0 },
    detail: '当前版本失败 1 条。',
  })
  s.dimensions[2]!.points = value(35, 6.67, 21.66, 6.67)
  const pending = empty()
  Object.assign(s.verification.incidents, pending.verification.incidents, { acceptanceRunId: runId })
  s.dimensions[3] = pending.dimensions[3]!
  s.points = value(100, 31.67, 21.66, 31.67, 15)
  s.range = { minimum: 37.26, maximum: 74.52 }
  s.findings = []
  return { sample: s, report }
}

export function missingSource() {
  const s = assessment()
  for (const id of ['REQUIREMENT_REVIEW', 'REQUIREMENT_VERIFICATION'] as const) {
    Object.assign(metric(s, id), { counts: met(101), detail: '已完成 101 条。' })
  }
  Object.assign(s.verification.coverage, { total: 101, covered: 101, passed: 101 })
  Object.assign(metric(s, 'SOURCE_TRACE'), {
    points: value(10, 9.9, 0.1),
    counts: { total: 101, met: 100, missed: 1, pending: 0 },
    detail: '有 1 条缺少出处。',
  })
  s.dimensions[0]!.points = value(25, 24.9, 0.1)
  s.points = value(100, 68.23, 0.1, 16.67, 15)
  s.range = { minimum: 80.27, maximum: 99.88 }
  return s
}
