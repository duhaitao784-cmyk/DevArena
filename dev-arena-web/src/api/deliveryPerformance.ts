import { runKey } from '../acceptance'
import { outcomes } from '../practice'
import { isObject, member, requiredText } from './catalog'
import { taskStages } from './clientTasks'
import { deliveryLabels } from './deliveries'
import { nonNegative, positive, rows, type Project } from './projects'

export const checks = {
  LAST_QUERY: '最后一天查空位',
  OUTSIDE_QUERY: '超限查询',
  LAST_CREATE: '最后一天订座',
  LAST_REPLAY: '重复提交',
  OUTSIDE_CREATE: '超限订座',
  CHECK_SAVED: '回查原单',
  OLD_ORDER: '旧单回查与重放',
}
export const practiceStates = {
  PENDING: '待修复',
  FIXED: '已修复',
  VERIFIED: '已验证',
  REGRESSED: '再次失败',
}
export type PracticeCheck = keyof typeof checks
export const riskLabels = {
  VERIFIED: '已验证',
  FAILED: '失败',
  BLOCKED: '阻塞',
  PENDING: '待验证',
}
export const blockers = {
  CLEANUP: '清理待核对',
  INTERRUPTED: '试订中断',
  NO_SEAT: '没有可用空位',
  STALE: '交付依据已变化',
  UNAVAILABLE: '试订条件待核实',
}
function check(ok: unknown): asserts ok {
  if (!ok) throw new Error('交付表现与来信、回执或项目不一致')
}
function run(value: unknown) {
  check(runKey(value))
  return value
}

function parseTask(raw: unknown) {
  check(isObject(raw))
  const taskId = positive(raw.taskId)
  const stage = member(taskStages, raw.stage)
  const fromDays = positive(raw.fromDays),
    toDays = positive(raw.toDays)
  const requestId = raw.requestId === null ? null : positive(raw.requestId)
  const attempts = nonNegative(raw.attempts),
    rework = nonNegative(raw.rework)
  const blocked = nonNegative(raw.blocked),
    cleanupReviews = nonNegative(raw.cleanupReviews)
  const baselineRunId = run(raw.baselineRunId)
  const lastRunId = raw.lastRunId === null ? null : run(raw.lastRunId)
  const deliveryRunId = raw.deliveryRunId === null ? null : run(raw.deliveryRunId)
  const lastStatus = raw.lastStatus === null ? null : member(deliveryLabels, raw.lastStatus)
  const blocker = raw.blocker === null ? null : member(blockers, raw.blocker)
  const existingOrder = raw.existingOrder === null ? null : member(outcomes, raw.existingOrder)
  const passed = lastStatus === 'PASSED',
    pending = lastStatus === 'REVIEWING'
  check(fromDays <= 30 && toDays <= 30 && fromDays !== toDays)
  check(!!attempts === !!lastStatus && !!attempts === !!lastRunId && (!attempts || requestId))
  check(!!deliveryRunId === (stage === 'DELIVERED' || stage === 'READY'))
  check(!deliveryRunId || (requestId && deliveryRunId !== baselineRunId))
  check(!lastRunId || (lastRunId !== baselineRunId && passed === (lastRunId === deliveryRunId)))
  check(
    !attempts ||
      [
        'DELIVERED',
        'SUPERSEDED',
        'MAPPING',
        'RETEST',
        'READY',
        'REWORK',
        'REVIEWING',
        'BLOCKED',
      ].includes(stage),
  )
  check(
    passed === (stage === 'DELIVERED' && !!attempts) &&
      (!passed || !existingOrder || existingOrder === 'PASSED'),
  )
  check(attempts === rework + blocked + Number(passed || pending) && cleanupReviews <= blocked)
  check(!!blocker === (lastStatus === 'BLOCKED') && (!blocker || blocked > 0))
  check(blocker !== 'CLEANUP' || cleanupReviews > 0)
  check(!pending || stage === 'REVIEWING' || stage === 'SUPERSEDED')
  check(!['REVIEWING', 'REWORK', 'BLOCKED'].includes(stage) || lastStatus === stage)
  check(!existingOrder || (attempts && !pending))
  const ids = new Map<number, string>()
  function proof(value: unknown) {
    check(isObject(value))
    const attempt = positive(value.attempt),
      runId = run(value.runId)
    check(
      attempt <= attempts && runId !== baselineRunId && (attempt === attempts) === (lastRunId === runId),
    )
    check(!ids.has(attempt) || ids.get(attempt) === runId)
    check(attempt < attempts || lastStatus === 'REWORK' || passed)
    ids.set(attempt, runId)
    return { attempt, runId }
  }
  const issues = rows(
    raw.issues,
    (value) => {
      check(isObject(value))
      const item = member(checks, value.check)
      const failed = proof(value.failed),
        fixed = value.fixed === null ? null : proof(value.fixed)
      check(value.title === checks[item] && (!fixed || fixed.attempt > failed.attempt))
      check(failed.attempt < attempts || lastStatus === 'REWORK')
      check(!passed || fixed || (item === 'OLD_ORDER' && !existingOrder))
      return { check: item, title: checks[item], failed, fixed }
    },
    'check',
  )
  check(ids.size === new Set(ids.values()).size && !!issues.length === !!rework)
  check(lastStatus !== 'REWORK' || issues.some((i) => i.failed.attempt === attempts))
  return {
    taskId,
    title: requiredText(raw.title),
    fromDays,
    toDays,
    stage,
    requestId,
    baselineRunId,
    deliveryRunId,
    attempts,
    rework,
    blocked,
    cleanupReviews,
    lastRunId,
    lastStatus,
    blocker,
    existingOrder,
    issues,
  }
}

export function parsePerformance(raw: unknown, project: Project) {
  if (raw == null) return undefined
  check(isObject(raw) && project.scenarioId === 'study-room' && raw.projectId === project.id)
  const tasks = rows(raw.tasks, parseTask, 'taskId')
  check(
    tasks.every(
      (task, i) =>
        !i || (task.taskId < tasks[i - 1]!.taskId && ['DELIVERED', 'SUPERSEDED'].includes(task.stage)),
    ),
  )
  const accepted = tasks.filter((t) => t.lastStatus === 'PASSED')
  const evaluated = tasks.filter((t) => t.rework || t.lastStatus === 'PASSED').length
  const firstPassed = accepted.filter((t) => !t.rework).length
  const delivered = tasks.filter((t) => t.stage === 'DELIVERED').length
  const rate = (n: number) => (evaluated ? Math.round((10000 * n) / evaluated) / 100 : null)
  const allIssues = tasks.flatMap((t) => t.issues)
  const sum = (k: 'attempts' | 'rework' | 'blocked' | 'cleanupReviews') =>
    tasks.reduce((total, t) => total + t[k], 0)
  const totals = {
    received: tasks.length,
    delivered,
    legacy: delivered - accepted.length,
    superseded: tasks.filter((t) => t.stage === 'SUPERSEDED').length,
    attempts: sum('attempts'),
    rework: sum('rework'),
    blocked: sum('blocked'),
    reviewing: tasks.filter((t) => t.lastStatus === 'REVIEWING').length,
    cleanupReviews: sum('cleanupReviews'),
    evaluated,
    firstPassed,
    firstPassRate: rate(firstPassed),
    acceptanceRate: rate(accepted.length),
    issues: allIssues.length,
    resolved: allIssues.filter((i) => i.fixed).length,
    samplesPassed: accepted.filter((t) => t.existingOrder === 'PASSED').length,
  }
  const reported = raw.totals
  check(isObject(reported) && Object.entries(totals).every(([key, n]) => reported[key] === n))
  return { projectId: project.id, totals, tasks }
}
export type DeliveryPerformance = NonNullable<ReturnType<typeof parsePerformance>>
export type TaskPerformance = DeliveryPerformance['tasks'][number]

export function parseRegressionSummary(raw: unknown, expected: number) {
  check(isObject(raw))
  const total = nonNegative(raw.total)
  const verified = nonNegative(raw.verified),
    failed = nonNegative(raw.failed)
  const blocked = nonNegative(raw.blocked),
    pending = nonNegative(raw.pending)
  const stale = nonNegative(raw.stale),
    repeated = nonNegative(raw.repeated)
  const cleanupReviews = nonNegative(raw.cleanupReviews)
  check(total === expected && verified + failed + blocked + pending === total)
  check(stale <= pending && repeated <= total && cleanupReviews <= blocked + stale)
  return {
    total,
    verified,
    failed,
    blocked,
    pending,
    stale,
    repeated,
    cleanupReviews,
    advice: requiredText(raw.advice),
  }
}
export type RegressionSummary = ReturnType<typeof parseRegressionSummary>

function parsePractice(raw: unknown, performance: DeliveryPerformance) {
  if (raw == null) return undefined
  check(isObject(raw))
  const taskId = positive(raw.taskId)
  const item = member(checks, raw.check)
  const issue = performance.tasks.find((t) => t.taskId === taskId)?.issues.find((i) => i.check === item)
  const state = member(practiceStates, raw.state)
  check(issue && (state !== 'PENDING' || !issue.fixed) && (state !== 'FIXED' || issue.fixed))
  return {
    taskId,
    check: item,
    state,
    action: requiredText(raw.action),
    verify: requiredText(raw.verify),
  }
}

export function parseDeliveryAdvice(raw: unknown, project: Project) {
  if (raw == null) return undefined
  check(isObject(raw))
  const performance = parsePerformance(raw.performance, project)
  const taskId = positive(raw.taskId)
  check(performance && performance.tasks.some((t) => t.taskId === taskId))
  const regression =
    raw.regression == null
      ? undefined
      : parseRegressionSummary(raw.regression, performance.totals.issues)
  check(!regression || regression.total > 0)
  return {
    performance,
    taskId,
    practice: parsePractice(raw.practice, performance),
    regression,
    goal: requiredText(raw.goal),
    evidence: requiredText(raw.evidence),
    action: requiredText(raw.action),
    verify: requiredText(raw.verify),
    question: requiredText(raw.question),
  }
}
export type DeliveryAdvice = NonNullable<ReturnType<typeof parseDeliveryAdvice>>
