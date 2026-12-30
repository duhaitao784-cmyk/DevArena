import { metricOf, type Feedback, type ReportSummary, type ReviewReceipt } from './api/projectFeedback'
import { displayPoints, evidenceTarget, type Metric } from './projectScore'
import type { ReviewVisit } from './projectReview'
import { downloadFile } from './download'

export function reportMark(result: Pick<ReportSummary, 'score' | 'range'>) {
  if (result.score !== null) return displayPoints(result.score)
  if (result.range)
    return displayPoints(result.range.minimum) + ' – ' + displayPoints(result.range.maximum)
  return ''
}

// 历史快照中的事实保持不变。只有可定位到具体报告的链接指向过去，其余入口标明当前范围。
export function practiceLink(
  feedback: Pick<Feedback, 'assessment'>,
  id: Metric,
): { label: string; to: ReviewVisit | { view: 'overview' } } {
  const a = feedback.assessment,
    v = a.verification
  const c = metricOf(a, id).counts
  if (id === 'REQUIREMENT_REVIEW' && c?.pending)
    return { label: '查看当前草稿', to: { view: 'requirements', preset: 'DRAFT' } }
  if (id === 'CHANGE_RESOLUTION' && c?.pending)
    return { label: '查看待审变更', to: { view: 'changes', preset: 'PENDING' } }
  if (id === 'REQUIREMENT_VERIFICATION') {
    const preset = v.coverage?.uncovered ? 'UNCOVERED' : v.coverage?.notRun ? 'NOT_RUN' : undefined
    return {
      label: '查看当前需求覆盖',
      to: { view: 'coverage', preset: c?.missed ? undefined : preset },
    }
  }
  const { label, to } = evidenceTarget(id, v)
  if (id === 'INCIDENT_RESULTS' && v.incidents?.asOfRunId) return { label: '回看当时的演练', to }
  if (id === 'ACCEPTANCE_CHECKS' && v.acceptance) return { label: '查看当时的验收报告', to }
  return { label, to }
}

export function feedbackDocument(receipt: ReviewReceipt, createdAt?: string) {
  const { id, feedback } = receipt
  const assessment = feedback.assessment
  const findings = assessment.findings.map(({ code, message, source }) => ({ code, message, source }))
  return {
    projectId: assessment.projectId,
    reportId: id,
    ...(createdAt ? { formatVersion: 1, createdAt } : {}),
    feedback: { ...feedback, assessment: { ...assessment, findings } },
  }
}
export function downloadFeedback(receipt: ReviewReceipt, createdAt?: string) {
  const saved = feedbackDocument(receipt, createdAt)
  downloadFile(
    'project-' + saved.projectId + '-review-' + saved.reportId + '.json',
    JSON.stringify(saved, null, 2),
    'application/json',
  )
}
