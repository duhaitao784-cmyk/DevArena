import type { Check } from '../acceptance'
import { incidentLabel } from '../incidents'
import type { ReviewVisit } from '../projectReview'
import type { ScoreItem } from '../projectScore'
import { getRun } from './acceptance'
import { getCoverage } from './coverage'
import { ApiError } from './http'
import { getReview } from './incidentReview'
import type { Verification } from './projectReview'
import type { Project } from './projects'
import { listRequirements } from './requirements'

export interface LossQuery {
  project: Project
  verification: Verification
  row: ScoreItem
}
interface Loss {
  id: string
  title: string
  lines: string[]
  link?: { label: string; to: ReviewVisit }
}
function match(valid: unknown): asserts valid {
  if (!valid) throw new ApiError('EVIDENCE_CHANGED', '明细与当前评分依据不一致，请刷新评分后再核对。')
}
function observations(check: Check) {
  return [
    '预期结果为“' + check.expected + '”。',
    '实际返回“' + check.actual + '”（' + check.code + '）。',
  ]
}

// 原始出处只存在于需求清单中，按已确认条数分批读取，并防止翻页期间项目变化。
async function missingSources(id: number, total: number, signal: AbortSignal) {
  const missing: Loss[] = []
  const seen = new Set<number>()
  for (let offset = 0; offset <= total; offset += 100) {
    const page = await listRequirements(
      id,
      'CONFIRMED',
      offset,
      Math.min(100, total - offset + 1),
      signal,
    )
    match(page.length === Math.min(100, total - offset))
    for (const r of page) {
      match(!seen.has(r.id))
      seen.add(r.id)
      if (r.sourceMessageId && r.sourceQuote) continue
      const missingFields = [
        !r.sourceMessageId ? '消息编号' : '',
        !r.sourceQuote ? '访谈引文' : '',
      ].filter(Boolean)
      missing.push({
        id: String(r.id),
        title: '需求 #' + r.id + ' · ' + r.title,
        lines: ['当前第 ' + r.version + ' 版缺少' + missingFields.join('和') + '。'],
        link: { label: '查看需求', to: { view: 'requirements', requirementId: r.id } },
      })
    }
  }
  return missing
}

// 验收和演练锁定评分时的报告。需求类接口只提供当前状态，须核对数量和验收依据。
export async function getLosses({ project, verification: v, row }: LossQuery, signal: AbortSignal) {
  match(row.counts?.missed)
  const run = v.acceptance
  let losses: Loss[]
  switch (row.id) {
    case 'SOURCE_TRACE':
      losses = await missingSources(project.id, row.counts.total, signal)
      break
    case 'ACCEPTANCE_CHECKS': {
      match(run)
      const report = await getRun(project, run.runId, signal, run)
      losses = report.checks
        .filter((c) => c.status === 'FAILED')
        .map((c) => ({
          id: c.id,
          title: c.title,
          lines: observations(c),
        }))
      break
    }
    case 'REQUIREMENT_VERIFICATION': {
      const c = v.coverage
      match(run && c)
      const report = await getCoverage(project.id, undefined, signal)
      match(
        report.run?.runId === run.runId &&
          report.run.integrationVersion === run.integrationVersion &&
          report.run.applicationVersion === run.applicationVersion &&
          report.suiteVersion === run.suiteVersion &&
          report.run.status === run.status &&
          report.run.cleanupStatus === run.cleanupStatus &&
          report.total === c.total &&
          report.covered === c.covered &&
          report.counts.PASSED === c.passed &&
          report.counts.BLOCKED === c.blocked &&
          report.counts.NOT_RUN === c.notRun,
      )
      losses = report.requirements
        .filter((r) => r.status === 'FAILED')
        .map((r) => ({
          id: String(r.requirementId),
          title: '需求 #' + r.requirementId + ' · ' + r.title + ' · 第 ' + r.requirementVersion + ' 版',
          lines: r.checks
            .filter((check) => check.status === 'FAILED')
            .flatMap((check) => [check.title, ...observations(check)]),
          link: { label: '核对这条需求', to: { view: 'coverage', requirementId: r.requirementId } },
        }))
      break
    }
    case 'INCIDENT_RESULTS': {
      const d = v.incidents
      match(run && d?.asOfRunId)
      const review = await getReview(project, d.asOfRunId, signal)
      const baseline = review.baseline
      match(
        baseline?.acceptanceRunId === run.runId &&
          baseline.integrationVersion === run.integrationVersion &&
          baseline.applicationVersion === run.applicationVersion &&
          baseline.suiteVersion === run.suiteVersion &&
          review.catalogRevision === d.catalogRevision &&
          review.runCount === d.runCount &&
          review.status === d.status &&
          review.total === d.total &&
          review.passed === d.passed &&
          review.blocked === d.blocked &&
          review.triggered === d.triggered &&
          review.cleanupReviewCount === d.cleanupReviewCount,
      )
      losses = review.incidents
        .filter((r) => r.status === 'FAILED')
        .map((r) => {
          match(r.runId)
          const fix = review.recommendations.find(
            (a) => a.kind === 'FIX' && a.incidentId === r.incidentId && a.runId === r.runId,
          )
          return {
            id: r.incidentId,
            title: incidentLabel(r.incidentId) + ' · ' + r.title,
            lines: [...r.evidence, ...(fix ? [fix.advice] : [])],
            link: { label: '打开原演练报告', to: { view: 'incidents', runId: r.runId } },
          }
        })
      break
    }
    default:
      throw new ApiError('INVALID_REQUEST', '该指标没有可查询的失分明细。')
  }
  match(losses.length === row.counts.missed)
  return losses
}
