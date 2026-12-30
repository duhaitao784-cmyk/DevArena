import type { Metric } from '../src/projectScore'
import { assessment, empty, metric, type Sample } from './project-score-data'
import { room } from './acceptance-data'

export function reference(score: Sample, id: Metric) {
  const item = metric(score, id)
  return { metric: id, evidence: item.detail, source: item.source }
}

export function reviewFeedback(score = assessment(), live = false) {
  const failed = !!metric(score, 'INCIDENT_RESULTS').counts?.missed
  const goal = failed ? '复现失败的演练' : '补齐未执行的演练'
  return {
    agentId: 'project-reviewer',
    mode: live ? 'LIVE' : 'DEMO',
    provider: live ? 'deepseek' : 'demo',
    status: 'GENERATED',
    assessment: score,
    summary: '建议先' + goal + '。',
    strengths: [
      { ...reference(score, 'REQUIREMENT_VERIFICATION'), comment: '当前版本有通过记录。' },
      { ...reference(score, 'SOURCE_TRACE'), comment: '确认时保留了原始出处。' },
    ],
    nextSteps: [
      {
        ...reference(score, 'INCIDENT_RESULTS'),
        priority: 1,
        goal,
        action: '核对演练前置条件和异常回执。',
        verify: '每道题都有结论，清理情况已确认。',
      },
    ],
  }
}
export function skippedFeedback(score = empty(), live = false) {
  return {
    ...reviewFeedback(score, live),
    status: 'SKIPPED',
    provider: null,
    summary: '暂时缺少可评审的记录。',
    strengths: [],
    nextSteps: [],
  }
}
export function reportKey(n = 1) {
  return n.toString().padStart(8, '0') + '-a17a-4242-bebb-513be5bf7a51'
}
export function savedReport(n = 1, feedback = reviewFeedback()) {
  return {
    projectId: room.id,
    formatVersion: 1,
    reportId: reportKey(n),
    createdAt: new Date(Date.UTC(2026, 10, 8, 9, 30, 0, n)).toISOString(),
    feedback,
  }
}
export type Document = ReturnType<typeof savedReport>
export function reportBrief(report: Document) {
  const {
    reportId,
    createdAt,
    feedback: { mode, provider, assessment },
  } = report
  const { status, rulesVersion, score, range } = assessment
  return { reportId, createdAt, mode, provider, status, rulesVersion, score, range }
}
export function reportPage(reports: Document[], more = false) {
  return {
    projectId: room.id,
    reports: reports.map(reportBrief),
    nextAfter: more ? reports.at(-1)!.reportId : null,
  }
}
