import { runKey } from '../acceptance'
import { reasons } from '../coverage'
import { incidentConclusion, reviewLabels } from '../incidentReview'
import { verificationLabels, type EventType, type ReviewVisit, type TurnRef } from '../projectReview'
import { parseSummary } from './acceptance'
import { isObject, member, requiredText } from './catalog'
import { parsePerformance } from './deliveryPerformance'
import { request } from './http'
import { nonNegative, parseProject, positive, rows, type Project } from './projects'

export function record(value: unknown) {
  if (!isObject(value)) throw new Error('复盘记录不完整')
  return value
}
export function reviewId(value: unknown) {
  if (!runKey(value)) throw new Error('记录编号无效')
  return value
}
function counts<K extends string>(raw: unknown, ...keys: K[]) {
  const obj = record(raw)
  return Object.fromEntries(keys.map((k) => [k, nonNegative(obj[k])])) as Record<K, number>
}
export function usage(data: Record<string, unknown>) {
  const calls = counts(data, 'modelCalls', 'toolCalls', 'reportedCalls', 'durationMs')
  if (calls.reportedCalls > calls.modelCalls) throw new Error('上报用量的模型调用数不符')
  const tokens = (n: unknown) => {
    if (calls.reportedCalls) return nonNegative(n)
    if (n !== null) throw new Error('未上报的用量必须留空')
    return null
  }
  return {
    ...calls,
    inputTokens: tokens(data.inputTokens),
    outputTokens: tokens(data.outputTokens),
    totalTokens: tokens(data.totalTokens),
  }
}
function activity(raw: unknown) {
  const data = record(raw)
  const r = counts(
    data,
    'executionCount',
    'succeededCount',
    'failedCount',
    'partialCount',
    'skippedCount',
    'cancelledCount',
  )
  if (
    r.executionCount !==
    r.succeededCount + r.failedCount + r.partialCount + r.skippedCount + r.cancelledCount
  )
    throw new Error('执行结果数量不一致')
  return { ...r, ...usage(data) }
}
function coverage(raw: unknown, confirmed: number) {
  const data = record(raw)
  const r = counts(data, 'total', 'covered', 'passed', 'failed', 'blocked', 'notRun', 'uncovered')
  const coverageRate = r.total ? Math.round((10000 * r.covered) / r.total) / 100 : null
  if (
    r.total !== confirmed ||
    r.total !== r.covered + r.uncovered ||
    r.covered !== r.passed + r.failed + r.blocked + r.notRun ||
    data.coverageRate !== coverageRate
  )
    throw new Error('覆盖统计与已确认需求数不一致')
  return { ...r, coverageRate, reason: data.reason === null ? null : member(reasons, data.reason) }
}
function incidents(raw: unknown, runId: string | null) {
  const data = record(raw)
  const r = counts(
    data,
    'runCount',
    'total',
    'passed',
    'failed',
    'blocked',
    'notRun',
    'triggered',
    'cleanupReviewCount',
  )
  const status = member(reviewLabels, data.status)
  const asOfRunId = data.asOfRunId === null ? null : reviewId(data.asOfRunId)
  const catalogRevision = data.catalogRevision === null ? null : positive(data.catalogRevision)
  const executed = r.passed + r.failed + r.blocked
  if (
    r.total !== executed + r.notRun ||
    r.runCount < executed ||
    !!r.runCount !== !!executed ||
    !!r.runCount !== !!asOfRunId ||
    !!catalogRevision !== !!r.total ||
    r.cleanupReviewCount > r.runCount ||
    r.triggered > executed ||
    r.triggered < r.passed + r.failed ||
    data.acceptanceRunId !== (r.total ? runId : null) ||
    (r.runCount && !runId) ||
    status !== incidentConclusion(r)
  )
    throw new Error('演练统计或验收依据不一致')
  return { ...r, acceptanceRunId: r.total ? runId : null, asOfRunId, catalogRevision, status }
}
export function parseVerification(raw: unknown, project: Project, confirmed: number) {
  const data = record(raw)
  const state = member(verificationLabels, data.state)
  const latestRunId = data.latestRunId === null ? null : reviewId(data.latestRunId)
  if (state === 'NO_SUITE' || state === 'SCENARIO_UNAVAILABLE') {
    if (latestRunId || data.acceptance !== null || data.coverage !== null || data.incidents !== null)
      throw new Error('没有适用套件时不能展示验证结果')
    return { state, latestRunId: null, acceptance: null, coverage: null, incidents: null }
  }
  const acceptance = data.acceptance === null ? null : parseSummary(data.acceptance, project)
  const checks = coverage(data.coverage, confirmed)
  if (
    project.scenarioId !== 'study-room' ||
    (state === 'NOT_RUN') !== !latestRunId ||
    (state === 'CURRENT') !== !!acceptance ||
    (acceptance && acceptance.runId !== latestRunId) ||
    (state === 'NOT_RUN') !== (checks.reason === 'NO_RUN') ||
    (state === 'CURRENT') !== (checks.reason === null || checks.reason === 'NO_SNAPSHOT') ||
    (state === 'STALE' &&
      !['INTEGRATION_CHANGED', 'SUITE_CHANGED', 'SCENARIO_CHANGED', 'RULE_CHANGED'].includes(
        checks.reason ?? '',
      )) ||
    (checks.reason && checks.covered !== checks.notRun)
  )
    throw new Error('验收与当前版本不匹配')
  return {
    state,
    latestRunId,
    acceptance,
    coverage: checks,
    incidents: incidents(data.incidents, acceptance?.runId ?? null),
  }
}

type Destination = ReviewVisit | { view: 'timeline'; type?: EventType } | { view: 'turn'; turn: TurnRef }
export interface Finding {
  code: string
  message: string
  source: string
  label: string
  to: Destination
}

// 来源只用于核对。按已知路径构造站内操作，不直接访问响应中提供的任意地址。
export type Verification = ReturnType<typeof parseVerification>
export function parseFindings(raw: unknown, projectId: number, checks: Verification) {
  return rows(raw, (item) => finding(item, '/api/v1/projects/' + projectId, checks), 'code')
}
function finding(raw: unknown, base: string, v: Verification): Finding {
  const data = record(raw),
    code = requiredText(data.code),
    message = requiredText(data.message),
    source = requiredText(data.source)
  function link(path: string, label: string, to: Destination) {
    if (source !== base + path) throw new Error('待核对项来源与当前项目不符')
    return { code, message, source, label, to }
  }
  switch (code) {
    case 'ACCEPTANCE_CLEANUP':
      return link('/acceptance/runs?cleanupStatus=REVIEW_REQUIRED', '核对验收清理', {
        view: 'acceptance',
        preset: 'REVIEW_REQUIRED',
      })
    case 'INCIDENT_CLEANUP':
      return link('/incidents/runs?cleanupStatus=REVIEW_REQUIRED', '核对演练清理', {
        view: 'incidents',
        history: '1',
        preset: 'REVIEW_REQUIRED',
      })
    case 'NO_INTERVIEWS':
      return link('/conversations', '查看访谈', { view: 'interview' })
    case 'PENDING_EXTRACTION': {
      const match =
        /^\/conversations\/([A-Za-z0-9_-]{1,64})\/messages\?after=(0|[1-9]\d*)&limit=2$/.exec(
          source.slice(base.length),
        )
      if (!match || Number(match[2]) % 2 !== 0) break
      const answerSequence = positive(Number(match[2]) + 2)
      return link(match[0], '核对原问答', {
        view: 'turn',
        turn: { sessionId: match[1]!, answerSequence },
      })
    }
    case 'DRAFTS':
      return link('/requirements?status=DRAFT', '查看草稿', { view: 'requirements', preset: 'DRAFT' })
    case 'NO_CONFIRMED_REQUIREMENTS':
      return link('/requirements', '查看需求', { view: 'requirements' })
    case 'PENDING_CHANGES':
      return link('/change-requests?status=PENDING', '查看待审变更', {
        view: 'changes',
        preset: 'PENDING',
      })
    case 'SCENARIO_UNAVAILABLE':
      return link('/review/events', '查阅时间线', { view: 'timeline' })
    case 'NO_SUITE':
      return link('', '查看项目信息', { view: 'timeline', type: 'PROJECT_CREATED' })
    case 'NO_ACCEPTANCE':
      return link('/integration', '核对接入', { view: 'acceptance' })
    case 'STALE_ACCEPTANCE':
    case 'ACCEPTANCE_FAILED':
    case 'ACCEPTANCE_BLOCKED':
      if (!v.latestRunId) break
      return link('/acceptance/runs/' + v.latestRunId, '查看验收报告', {
        view: 'acceptance',
        runId: v.latestRunId,
      })
    case 'UNCOVERED':
    case 'RETEST_REQUIREMENTS':
    case 'NO_SNAPSHOT':
    case 'REQUIREMENT_CHECKS':
      return link('/acceptance/coverage', '核对需求覆盖', {
        view: 'coverage',
        preset:
          code === 'UNCOVERED' ? 'UNCOVERED' : code === 'RETEST_REQUIREMENTS' ? 'NOT_RUN' : undefined,
      })
    case 'INCIDENTS':
      return link('/incidents/review', '查看演练复盘', { view: 'incidents', review: '1' })
  }
  throw new Error('无法确认待核对项来源')
}

export function parseProjectReview(raw: unknown, expected: Project) {
  const data = record(raw),
    project = parseProject(data.project)
  if (
    project.id !== expected.id ||
    project.scenarioId !== expected.scenarioId ||
    project.scenarioRevision !== expected.scenarioRevision
  )
    throw new Error('项目不符')
  const interviews = counts(data.interviews, 'conversations', 'turns', 'analyzed', 'pending')
  const requirements = counts(
    data.requirements,
    'total',
    'drafts',
    'confirmed',
    'rejected',
    'confirmedWithSource',
  )
  const changes = counts(data.changes, 'total', 'pending', 'approved', 'rejected')
  const history = counts(
    data.history,
    'acceptanceRuns',
    'incidentRuns',
    'acceptanceCleanupReviews',
    'incidentCleanupReviews',
  )
  const checks = parseVerification(data.verification, project, requirements.confirmed)
  if (
    interviews.turns !== interviews.analyzed + interviews.pending ||
    interviews.conversations > interviews.turns ||
    requirements.total !== requirements.confirmed + requirements.drafts + requirements.rejected ||
    requirements.confirmedWithSource > requirements.confirmed ||
    changes.total !== changes.pending + changes.approved + changes.rejected ||
    history.acceptanceCleanupReviews > history.acceptanceRuns ||
    history.incidentCleanupReviews > history.incidentRuns ||
    (checks.latestRunId && !history.acceptanceRuns) ||
    (checks.state === 'NOT_RUN' && history.acceptanceRuns > 0) ||
    (checks.incidents &&
      (checks.incidents.runCount > history.incidentRuns ||
        checks.incidents.cleanupReviewCount > history.incidentCleanupReviews))
  )
    throw new Error('项目复盘统计不一致')
  const findings = parseFindings(data.findings, project.id, checks)
  const delivery = parsePerformance(data.delivery, project)
  if (delivery && delivery.totals.attempts + delivery.totals.legacy > history.acceptanceRuns)
    throw new Error('试订次数超过可用验收报告数')
  return {
    project,
    interviews,
    executions: activity(data.executions),
    requirements,
    changes,
    history,
    verification: checks,
    findings,
    delivery,
  }
}
export type ProjectReview = ReturnType<typeof parseProjectReview>
export async function getProjectReview(project: Project, signal: AbortSignal) {
  return (
    await request({ url: '/projects/' + positive(project.id) + '/review', signal }, (raw) =>
      parseProjectReview(raw, project),
    )
  ).data
}
