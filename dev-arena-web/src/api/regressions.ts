import { runKey, runLabels } from '../acceptance'
import { validApplicationVersion } from '../integration'
import { outcomes } from '../practice'
import { cleanup, parseCheck } from './acceptance'
import { isObject, member, requiredText } from './catalog'
import {
  checks,
  parseRegressionSummary,
  practiceStates,
  riskLabels,
  type PracticeCheck,
} from './deliveryPerformance'
import { ApiError, request } from './http'
import { nonNegative, positive, rows, timestamp } from './projects'

export const practiceResults = { RUNNING: '复测中', ...runLabels }
export const practiceSteps: Record<PracticeCheck, PracticeCheck[]> = {
  LAST_QUERY: ['LAST_QUERY'],
  OUTSIDE_QUERY: ['OUTSIDE_QUERY'],
  LAST_CREATE: ['LAST_QUERY', 'LAST_CREATE'],
  LAST_REPLAY: ['LAST_QUERY', 'LAST_CREATE', 'LAST_REPLAY'],
  OUTSIDE_CREATE: ['LAST_QUERY', 'OUTSIDE_CREATE'],
  CHECK_SAVED: ['LAST_QUERY', 'LAST_CREATE', 'LAST_REPLAY', 'OUTSIDE_CREATE', 'CHECK_SAVED'],
  OLD_ORDER: [],
}

export interface PracticeTarget {
  taskId: number
  check: PracticeCheck
}

// 非 HTTPS 的局域网开发环境没有 randomUUID，依然生成规范的 UUID v4。
export function practiceId() {
  if (typeof crypto.randomUUID === 'function') return crypto.randomUUID()
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6]! & 15) | 64
  bytes[8] = (bytes[8]! & 63) | 128
  const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')
  return [hex.slice(0, 8), hex.slice(8, 12), hex.slice(12, 16), hex.slice(16, 20), hex.slice(20)].join(
    '-',
  )
}

function ensure(ok: unknown): asserts ok {
  if (!ok) throw new Error('练习与项目、返工项或复测结论不符')
}

function inspection(raw: unknown, check: PracticeCheck) {
  ensure(isObject(raw))
  const steps = practiceSteps[check]
  const results = rows(raw.checks, parseCheck, 'id')
  const existingOrder = raw.existingOrder == null ? null : member(outcomes, raw.existingOrder)
  ensure(!existingOrder || check === 'OLD_ORDER')
  ensure(results.length === steps.length)
  let stopped = false
  for (const [index, result] of results.entries()) {
    ensure(steps[index] === result.id && (result.status === 'SKIPPED') === stopped)
    stopped = result.status !== 'PASSED'
  }
  return { checks: results, existingOrder, cleanup: cleanup(raw.cleanup) }
}

export function parsePracticeRun(raw: unknown, projectId: number, target: PracticeTarget) {
  const { taskId, check } = target
  ensure(isObject(raw) && raw.projectId === projectId && raw.taskId === taskId && raw.check === check)
  ensure(runKey(raw.runId))
  const status = member(practiceResults, raw.status)
  const reason = raw.reason == null ? null : requiredText(raw.reason)
  ensure((status === 'BLOCKED') === !!reason)
  const applicationVersion = requiredText(raw.applicationVersion)
  const maxDaysAhead = positive(raw.maxDaysAhead)
  const startedAt = timestamp(raw.startedAt)
  const completedAt = raw.completedAt == null ? null : timestamp(raw.completedAt)
  const result = raw.inspection == null ? null : inspection(raw.inspection, check)
  ensure(validApplicationVersion(applicationVersion) && maxDaysAhead <= 30)
  ensure((status === 'RUNNING') === !completedAt && (!result || completedAt))
  // 前置检查失败、清理存疑及旧单样本缺失都不能给出目标项的业务结论。
  if (status === 'PASSED' || status === 'FAILED') {
    ensure(result && result.cleanup.status !== 'REVIEW_REQUIRED')
    if (check === 'OLD_ORDER') ensure(result.existingOrder === status)
    else {
      ensure(result.checks.at(-1)?.status === status)
      if (status === 'PASSED' && ['LAST_CREATE', 'LAST_REPLAY', 'CHECK_SAVED'].includes(check))
        ensure(result.cleanup.status === 'VERIFIED')
    }
  }
  return {
    projectId,
    taskId,
    check,
    runId: raw.runId,
    attempt: positive(raw.attempt),
    failedAttempt: positive(raw.failedAttempt),
    integrationVersion: positive(raw.integrationVersion),
    applicationVersion,
    maxDaysAhead,
    ruleChangeId: positive(raw.ruleChangeId),
    startedAt,
    completedAt,
    status,
    reason,
    inspection: result,
  }
}
export type PracticeRun = ReturnType<typeof parsePracticeRun>

export function needsCleanup(run: PracticeRun | null) {
  return (
    run?.status === 'BLOCKED' && (!run.inspection || run.inspection.cleanup.status === 'REVIEW_REQUIRED')
  )
}

function proof(raw: unknown) {
  ensure(isObject(raw) && runKey(raw.runId))
  return { runId: raw.runId, attempt: positive(raw.attempt) }
}
function parseItem(raw: unknown, projectId: number) {
  ensure(isObject(raw))
  const taskId = positive(raw.taskId)
  const check = member(checks, raw.check)
  const state = member(practiceStates, raw.state)
  const attempts = nonNegative(raw.attempts)
  const failures = raw.failures == null ? undefined : nonNegative(raw.failures)
  const risk = raw.risk == null ? undefined : member(riskLabels, raw.risk)
  const failed = proof(raw.failed)
  const fixed = raw.fixed == null ? null : proof(raw.fixed)
  const fromDays = positive(raw.fromDays)
  const toDays = positive(raw.toDays)
  const latest = raw.latest == null ? null : parsePracticeRun(raw.latest, projectId, { taskId, check })
  ensure(raw.checkTitle === checks[check] && fromDays !== toDays && fromDays <= 30 && toDays <= 30)
  ensure(!fixed || (fixed.attempt > failed.attempt && fixed.runId !== failed.runId))
  ensure((latest?.attempt ?? 0) === attempts && (!latest || latest.failedAttempt <= failed.attempt))
  return {
    taskId,
    title: requiredText(raw.title),
    fromDays,
    toDays,
    check,
    checkTitle: checks[check],
    state,
    failed,
    fixed,
    action: requiredText(raw.action),
    verify: requiredText(raw.verify),
    attempts,
    failures,
    risk,
    latest,
  }
}

interface Context {
  maxDaysAhead: number | null
  ruleChangeId: number | null
  integrationVersion: number
  applicationVersion: string | null
}

export function currentPractice(book: Context, item: ReturnType<typeof parseItem>, run = item.latest) {
  return (
    !!run &&
    run.failedAttempt === item.failed.attempt &&
    run.maxDaysAhead === book.maxDaysAhead &&
    run.ruleChangeId === book.ruleChangeId &&
    run.integrationVersion === book.integrationVersion &&
    run.applicationVersion === book.applicationVersion
  )
}

export function parseNotebook(raw: unknown, projectId: number) {
  ensure(isObject(raw) && raw.projectId === projectId && Array.isArray(raw.items))
  const unavailable = raw.unavailable == null ? null : requiredText(raw.unavailable)
  const maxDaysAhead = raw.maxDaysAhead == null ? null : positive(raw.maxDaysAhead)
  const ruleChangeId = raw.ruleChangeId == null ? null : nonNegative(raw.ruleChangeId)
  const integrationVersion = nonNegative(raw.integrationVersion)
  const applicationVersion = raw.applicationVersion == null ? null : requiredText(raw.applicationVersion)
  ensure(!applicationVersion || validApplicationVersion(applicationVersion))
  ensure(
    unavailable || (integrationVersion && applicationVersion && maxDaysAhead && ruleChangeId !== null),
  )
  const items = raw.items.map((item) => parseItem(item, projectId))
  ensure(new Set(items.map((item) => item.taskId + '/' + item.check)).size === items.length)
  const summary = raw.summary == null ? undefined : parseRegressionSummary(raw.summary, items.length)
  const activeBatchId = raw.activeBatchId ?? undefined
  ensure(activeBatchId === undefined || runKey(activeBatchId))
  const book = {
    projectId,
    unavailable,
    maxDaysAhead,
    ruleChangeId,
    integrationVersion,
    applicationVersion,
    summary,
    activeBatchId,
    items,
  }
  // 连接、审批或原返工记录变化后，旧回执仍可查，但不再是当前题目的验证依据。
  for (const item of items) {
    const status = currentPractice(book, item) && item.latest?.status
    if (status === 'PASSED') ensure(item.state === 'VERIFIED')
    else if (status === 'FAILED') ensure(item.state === 'REGRESSED')
    else ensure(item.state === (item.fixed ? 'FIXED' : 'PENDING'))
    if (summary) {
      const risk =
        status === 'PASSED'
          ? 'VERIFIED'
          : status === 'FAILED'
            ? 'FAILED'
            : status
              ? 'BLOCKED'
              : 'PENDING'
      ensure(item.risk === risk && item.failures !== undefined && item.failures <= item.attempts)
      if (item.latest?.status === 'FAILED') ensure(item.failures > 0)
    }
  }
  if (summary) {
    ensure(summary.verified === items.filter((i) => i.risk === 'VERIFIED').length)
    ensure(summary.failed === items.filter((i) => i.risk === 'FAILED').length)
    ensure(summary.blocked === items.filter((i) => i.risk === 'BLOCKED').length)
    ensure(summary.stale === items.filter((i) => i.risk === 'PENDING' && i.latest).length)
    ensure(summary.repeated === items.filter((i) => (i.failures ?? 0) >= 2).length)
    ensure(summary.cleanupReviews === items.filter((i) => needsCleanup(i.latest)).length)
  }
  return book
}
export type Notebook = ReturnType<typeof parseNotebook>
export type PracticeItem = Notebook['items'][number]

function endpoint(projectId: number, item?: PracticeTarget) {
  const root = '/projects/' + positive(projectId) + '/regressions'
  return item ? root + '/' + positive(item.taskId) + '/' + member(checks, item.check) : root
}
export async function getNotebook(projectId: number, signal: AbortSignal) {
  return (await request({ url: endpoint(projectId), signal }, (raw) => parseNotebook(raw, projectId)))
    .data
}

export async function listPracticeRuns(
  projectId: number,
  target: PracticeTarget,
  before: number | undefined,
  signal: AbortSignal,
) {
  const limit = 10
  const url = endpoint(projectId, target) + '/runs'
  const params = { limit, before: before === undefined ? undefined : positive(before) }
  return (
    await request({ url, params, signal }, (raw) => {
      const page = rows(raw, (value) => parsePracticeRun(value, projectId, target), 'runId')
      const newest = before === undefined ? (page[0]?.attempt ?? 0) : before - 1
      ensure(
        page.length === Math.min(limit, newest) && page.every((run, i) => run.attempt === newest - i),
      )
      return page
    })
  ).data
}

export async function getPracticeRun(
  projectId: number,
  target: PracticeTarget,
  runId: string,
  signal: AbortSignal,
) {
  ensure(runKey(runId))
  const url = endpoint(projectId, target) + '/runs/' + runId
  return (
    await request({ url, signal }, (raw) => {
      const run = parsePracticeRun(raw, projectId, target)
      ensure(run.runId === runId)
      return run
    })
  ).data
}

export async function runPractice(
  book: Notebook,
  item: PracticeItem,
  runId: string,
  signal: AbortSignal,
) {
  if (
    !runKey(runId) ||
    book.activeBatchId ||
    book.unavailable ||
    !book.items.includes(item) ||
    item.latest?.status === 'RUNNING'
  )
    throw new ApiError('INVALID_REQUEST', '练习尚未就绪，请刷新错题本。', 400)
  const { projectId, integrationVersion, ruleChangeId } = book
  const data = { runId, integrationVersion, ruleChangeId, failedAttempt: item.failed.attempt }
  function read(raw: unknown) {
    const run = parsePracticeRun(raw, projectId, item)
    ensure(run.runId === runId && currentPractice(book, item, run))
    return run
  }
  try {
    const url = endpoint(projectId, item) + '/run'
    const result = await request({ url, method: 'POST', data, signal, timeout: 180_000 }, read)
    return { stored: true, report: result.data }
  } catch (error) {
    if (
      error instanceof ApiError &&
      error.status === 503 &&
      error.code === 'REGRESSION_SAVE_FAILED' &&
      isObject(error.data)
    )
      return { stored: false, report: read(error.data.receipt) }
    throw error
  }
}
