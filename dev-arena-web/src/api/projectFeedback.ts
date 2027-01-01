import { runKey } from '../acceptance'
import { evidenceTarget, owners, type Metric } from '../projectScore'
import { member, requiredText } from './catalog'
import { parseDeliveryAdvice } from './deliveryPerformance'
import { ApiError, request } from './http'
import { record, reviewId } from './projectReview'
import { parseProjectScore, rulesVersion, type ProjectScore } from './projectScore'
import { positive, rows, timestamp, type Project } from './projects'

export const reviewModes = { DEMO: '本地评审', LIVE: '真实模型' }
export type ReviewMode = keyof typeof reviewModes
export const reportStates = { PARTIAL: '分数区间', SCORED: '正式得分' }
export const providers = { demo: '本地评审', deepseek: 'DeepSeek', openai: 'OpenAI' }
export const reportLimit = 6
export interface ReportQuery {
  projectId: number
  mode?: ReviewMode
  status?: keyof typeof reportStates
  after?: string
}

function check(ok: unknown): asserts ok {
  if (!ok) throw new Error('评审内容与项目、评分依据或报告编号不一致')
}
function origin(mode: ReviewMode, raw: unknown) {
  const provider = member(providers, raw)
  check((mode === 'DEMO') === (provider === 'demo'))
  return provider
}
function points(n: unknown) {
  check(typeof n === 'number' && n >= 0 && n <= 100 && Math.round(n * 100) / 100 === n)
  return n
}
export function parseReportSummary(raw: unknown) {
  const d = record(raw),
    mode = member(reviewModes, d.mode),
    status = member(reportStates, d.status)
  const score = d.score === null ? null : points(d.score)
  const range = d.range === null ? null : record(d.range)
  check(status === 'SCORED' ? score !== null && !range : score === null && range)
  const limits = range ? { minimum: points(range.minimum), maximum: points(range.maximum) } : null
  if (limits) check(limits.minimum <= limits.maximum)
  return {
    reportId: reviewId(d.reportId),
    createdAt: timestamp(d.createdAt),
    mode,
    provider: origin(mode, d.provider),
    rulesVersion: rulesVersion(d.rulesVersion),
    status,
    score,
    range: limits,
  }
}
export type ReportSummary = ReturnType<typeof parseReportSummary>
export function parseReportPage(raw: unknown, query: ReportQuery) {
  const d = record(raw)
  check(d.projectId === query.projectId)
  const reports = rows(d.reports, parseReportSummary, 'reportId')
  check(reports.length <= reportLimit)
  for (const entry of reports) {
    check(
      entry.reportId !== query.after &&
        (!query.mode || entry.mode === query.mode) &&
        (!query.status || entry.status === query.status),
    )
  }
  const nextAfter = d.nextAfter === null ? null : reviewId(d.nextAfter)
  check(!nextAfter || (reports.length === reportLimit && reports.at(-1)?.reportId === nextAfter))
  return { reports, nextAfter }
}
function base(projectId: number) {
  return '/projects/' + positive(projectId) + '/review'
}
export async function getReportPage(query: ReportQuery, signal: AbortSignal) {
  const { mode, status, after } = query
  const params = {
    mode,
    status,
    after: after === undefined ? undefined : reviewId(after),
    limit: reportLimit,
  }
  return (
    await request({ url: base(query.projectId) + '/reports', params, signal }, (raw) =>
      parseReportPage(raw, query),
    )
  ).data
}

export function metricOf(score: ProjectScore, id: Metric) {
  return score.dimensions.find((d) => d.id === owners[id])!.items.find((i) => i.id === id)!
}

function reference(assessment: ProjectScore, item: Record<string, unknown>) {
  const metric = member(owners, item.metric),
    row = metricOf(assessment, metric)
  const source =
    '/api/v1/projects/' + assessment.projectId + evidenceTarget(metric, assessment.verification).path
  check(row.counts && item.source === source && item.evidence === row.detail)
  return { metric, source, evidence: row.detail }
}

export function parseNextSteps(raw: unknown, assessment: ProjectScore) {
  const nextSteps = rows(
    raw,
    (raw) => {
      const value = record(raw)
      return {
        ...reference(assessment, value),
        priority: positive(value.priority),
        goal: requiredText(value.goal),
        action: requiredText(value.action),
        verify: requiredText(value.verify),
      }
    },
    'metric',
  )
  check(nextSteps.length <= 3 && nextSteps.every((s, i) => s.priority === i + 1))
  const expected = assessment.status === 'SCORED' || assessment.status === 'PARTIAL'
  check(nextSteps.length > 0 === expected)
  return nextSteps
}

export function parseFeedback(raw: unknown, project: Project, expectedMode?: ReviewMode) {
  const d = record(raw)
  const assessment = parseProjectScore(d.assessment, project)
  const mode = member(reviewModes, d.mode)
  check(d.agentId === 'project-reviewer' && (!expectedMode || expectedMode === mode))
  const generated = assessment.status === 'PARTIAL' || assessment.status === 'SCORED'
  const status = generated ? ('GENERATED' as const) : ('SKIPPED' as const)
  check(d.status === status && (generated || d.provider === null))
  const provider = generated ? origin(mode, d.provider) : null
  const strengths = rows(
    d.strengths,
    (raw) => {
      const value = record(raw),
        ref = reference(assessment, value)
      const counts = metricOf(assessment, ref.metric).counts!
      check(counts.met > 0 && counts.met === counts.total)
      return { ...ref, comment: requiredText(value.comment) }
    },
    'metric',
  )
  const nextSteps = parseNextSteps(d.nextSteps, assessment)
  check(
    strengths.length <= 2 && new Set(strengths.map((s) => owners[s.metric])).size === strengths.length,
  )
  check(generated || !strengths.length)
  const delivery = parseDeliveryAdvice(d.delivery, project)
  check(generated || !delivery)
  return {
    agentId: d.agentId,
    mode,
    provider,
    status,
    assessment,
    summary: requiredText(d.summary),
    delivery,
    strengths,
    nextSteps,
  }
}
export type Feedback = ReturnType<typeof parseFeedback>
export interface ReviewReceipt {
  id: string
  feedback: Feedback
}
export function matchesSummary(
  entry: ReportSummary,
  { id, feedback, createdAt }: ReviewReceipt & { createdAt?: string },
) {
  const a = feedback.assessment
  return (
    entry.reportId === id &&
    (createdAt === undefined || Date.parse(entry.createdAt) === Date.parse(createdAt)) &&
    entry.mode === feedback.mode &&
    entry.provider === feedback.provider &&
    entry.status === a.status &&
    entry.rulesVersion === a.rulesVersion &&
    entry.score === a.score &&
    entry.range?.minimum === a.range?.minimum &&
    entry.range?.maximum === a.range?.maximum
  )
}
export function parseReviewReport(raw: unknown, project: Project, id: string) {
  const d = record(raw)
  check(d.projectId === project.id && d.reportId === reviewId(id) && d.formatVersion === 1)
  const feedback = parseFeedback(d.feedback, project)
  const createdAt = timestamp(d.createdAt)
  check(feedback.status === 'GENERATED')
  return { id, createdAt, feedback }
}
export async function getReviewReport(project: Project, id: string, signal: AbortSignal) {
  const url = base(project.id) + '/reports/' + reviewId(id)
  return (await request({ url, signal }, (raw) => parseReviewReport(raw, project, id))).data
}

// 保存异常可能发生在模型已经返回后。保留一次性回执，核对时只 GET 原编号。
export async function generateFeedback(project: Project, mode: ReviewMode, signal: AbortSignal) {
  const url = base(project.id)
  let response
  try {
    response = await request(
      { url: url + '/feedback', method: 'POST', data: { mode }, timeout: 120_000, signal },
      (raw) => parseFeedback(raw, project, mode),
    )
  } catch (error) {
    if (!(
      error instanceof ApiError &&
      error.status === 503 &&
      error.code === 'PROJECT_REPORT_SAVE_FAILED'
    ))
      throw error
    const d = record(error.data),
      id = reviewId(d.reportId)
    const feedback = parseFeedback(d.feedback, project, mode)
    check(
      feedback.status === 'GENERATED' && (error.executionId === undefined || id === error.executionId),
    )
    return { stored: false, report: { id, feedback } }
  }
  const { data: feedback, headers } = response
  const execution = headers['x-execution-id'],
    report = headers['x-report-id'],
    location = headers.location
  const saved = feedback.status === 'GENERATED'
  if (
    !runKey(execution) ||
    (saved
      ? report !== execution || location !== '/api/v1' + url + '/reports/' + execution
      : report !== undefined || location !== undefined)
  )
    throw new ApiError('INVALID_RESPONSE', '评审回执编号不一致，请先回查历史报告。')
  return { stored: true, report: { id: execution, feedback } }
}
