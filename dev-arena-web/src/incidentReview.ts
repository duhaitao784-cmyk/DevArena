import { runLabels, type CleanupStatus, type RunStatus } from './acceptance'
import type { Baseline, IncidentReport } from './incidents'

export const scopeLabels = { CURRENT: '当前复盘', AS_OF: '历史复盘', RECORDED_ONLY: '仅有记录' }
export const entryLabels = { ...runLabels, NOT_RUN: '未执行' }
export const reviewLabels = {
  ...entryLabels,
  PARTIAL: '证据不全',
  REVIEW_REQUIRED: '清理待核对',
  NO_CATALOG: '暂无目录',
}
export const changeLabels = {
  RECOVERED: '已修复',
  REGRESSED: '发生退化',
  UNCHANGED: '结论不变',
  CHANGED: '结果变化',
}
export const adviceLabels = {
  CLEANUP: '核对清理',
  FIX: '修复问题',
  INVESTIGATE: '排查阻塞',
  PREPARE: '检查条件',
  RUN: '待演练',
}

export interface PreviousResult {
  runId: string
  status: RunStatus
  code: string
  change: keyof typeof changeLabels
}
export interface ReviewEntry {
  incidentId: string
  title: string
  status: keyof typeof entryLabels
  code: string
  runId: string | null
  startedAt: string | null
  durationMs: number | null
  runCount: number
  triggered: boolean | null
  cleanupStatus: CleanupStatus | null
  cleanupReviewCount: number
  previous: PreviousResult | null
  evidence: string[]
}
export interface Recommendation {
  kind: keyof typeof adviceLabels
  incidentId: string
  runId: string | null
  advice: string
}
export interface IncidentReview {
  projectId: number
  scenarioId: string
  scenarioRevision: number
  catalogRevision: number | null
  scope: keyof typeof scopeLabels
  baseline: Baseline | null
  asOfRunId: string | null
  status: keyof typeof reviewLabels
  summary: string
  total: number | null
  runCount: number
  triggered: number
  passed: number
  failed: number
  blocked: number
  notRun: number | null
  cleanupReviewCount: number
  incidents: ReviewEntry[]
  recommendations: Recommendation[]
}

// 综合复盘与项目概览来自同一套演练，警告和最近一份结果的优先级应当一致。
export function incidentConclusion(
  r: Pick<IncidentReview, 'runCount' | 'total' | 'cleanupReviewCount' | 'failed' | 'blocked' | 'notRun'>,
) {
  if (r.runCount === 0) return r.total === 0 ? 'NO_CATALOG' : 'NOT_RUN'
  if (r.cleanupReviewCount) return 'REVIEW_REQUIRED'
  if (r.failed) return 'FAILED'
  if (r.blocked) return 'BLOCKED'
  return r.total === null || r.notRun ? 'PARTIAL' : 'PASSED'
}

export function previousChange(
  before: Pick<PreviousResult, 'code' | 'status'>,
  after: Pick<ReviewEntry, 'code' | 'status'>,
) {
  if (before.status === 'FAILED' && after.status === 'PASSED') return 'RECOVERED'
  if (before.status === 'PASSED' && after.status === 'FAILED') return 'REGRESSED'
  return before.status === after.status && before.code === after.code ? 'UNCHANGED' : 'CHANGED'
}

// 复盘中的警告可来自同题更早的报告，不得用该题最新一次通过的结果代替。
export function matchesReviewSource(review: IncidentReview, report: IncidentReport) {
  const entry = review.incidents.find((item) => item.incidentId === report.incidentId)
  const baseline = review.baseline
  if (
    !entry ||
    !baseline ||
    review.projectId !== report.projectId ||
    report.catalogRevision !== review.catalogRevision ||
    (Object.keys(baseline) as (keyof Baseline)[]).some((k) => baseline[k] !== report.baseline[k])
  )
    return false
  const cleanup = review.recommendations.some(
    (r) => r.kind === 'CLEANUP' && r.runId === report.runId && r.incidentId === entry.incidentId,
  )
  const warning = report.cleanup.status === 'REVIEW_REQUIRED'
  if (cleanup && !warning) return false
  if (report.runId === entry.runId)
    return (
      report.title === entry.title &&
      report.status === entry.status &&
      report.code === entry.code &&
      report.durationMs === entry.durationMs &&
      report.startedAt === entry.startedAt &&
      report.triggered === entry.triggered &&
      report.cleanup.status === entry.cleanupStatus
    )
  if (report.runId === entry.previous?.runId) {
    // 上次报告也有警告，但建议指向另一份时，最新报告本身必须是第二份警告。
    if (
      warning &&
      !cleanup &&
      (entry.cleanupReviewCount < 2 || entry.cleanupStatus !== 'REVIEW_REQUIRED')
    )
      return false
    return report.status === entry.previous.status && report.code === entry.previous.code
  }
  return cleanup
}
