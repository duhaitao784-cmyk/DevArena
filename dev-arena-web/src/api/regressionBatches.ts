import { checkLabels, runKey, runLabels } from '../acceptance'
import { validApplicationVersion } from '../integration'
import { isObject, member, requiredText } from './catalog'
import { checks } from './deliveryPerformance'
import { ApiError, request } from './http'
import { nonNegative, positive, rows, timestamp } from './projects'
import {
  parsePracticeRun,
  practiceId,
  type Notebook,
  type PracticeItem,
  type PracticeTarget,
} from './regressions'

export const batchLimit = 21
export const batchLabels = { RUNNING: '执行中', COMPLETED: '已完成', PAUSED: '已暂停' }
export const itemLabels = { ...checkLabels, RUNNING: '执行中' }
export const targetKey = (target: PracticeTarget) => target.taskId + '/' + target.check

function check(ok: unknown): asserts ok {
  if (!ok) throw new Error('复测批次与项目、选题或练习回执不符')
}

function context(raw: Record<string, unknown>) {
  const applicationVersion = requiredText(raw.applicationVersion)
  const maxDaysAhead = positive(raw.maxDaysAhead)
  check(runKey(raw.batchId) && validApplicationVersion(applicationVersion) && maxDaysAhead <= 30)
  return {
    batchId: raw.batchId,
    attempt: positive(raw.attempt),
    ruleChangeId: positive(raw.ruleChangeId),
    maxDaysAhead,
    integrationVersion: positive(raw.integrationVersion),
    applicationVersion,
  }
}
function previous(raw: unknown) {
  if (raw == null) return null
  check(isObject(raw))
  return { ...context(raw), status: member(runLabels, raw.status) }
}
function sameContext(
  first: ReturnType<typeof context>,
  second: Pick<Notebook, 'ruleChangeId' | 'maxDaysAhead' | 'integrationVersion' | 'applicationVersion'>,
) {
  return (
    first.ruleChangeId === second.ruleChangeId &&
    first.maxDaysAhead === second.maxDaysAhead &&
    first.integrationVersion === second.integrationVersion &&
    first.applicationVersion === second.applicationVersion
  )
}

export function parseBatch(raw: unknown, projectId: number) {
  check(isObject(raw) && raw.projectId === projectId)
  const info = context(raw)
  const status = member(batchLabels, raw.status)
  const startedAt = timestamp(raw.startedAt)
  const completedAt = raw.completedAt == null ? null : timestamp(raw.completedAt)
  const reason = raw.reason == null ? null : requiredText(raw.reason)
  check((status === 'RUNNING') === !completedAt && (status === 'PAUSED') === !!reason)
  const counts = { passed: 0, failed: 0, blocked: 0, skipped: 0 }
  let executing = false
  const items = rows(
    raw.items,
    (value) => {
      check(isObject(value) && runKey(value.runId) && value.runId !== info.batchId)
      const taskId = positive(value.taskId)
      const target = { taskId, check: member(checks, value.check) }
      const attempts = nonNegative(value.attempts)
      const failedAttempt = positive(value.failedAttempt)
      const state = member(itemLabels, value.status)
      const run = value.run == null ? null : parsePracticeRun(value.run, projectId, target)
      const prior = previous(value.previous)
      check(!prior || (prior.batchId !== info.batchId && prior.attempt < info.attempt && attempts > 0))
      // 已执行的题目必须是有序前缀。其余题只有预分配编号，不能误报为已试订。
      if (state === 'SKIPPED') {
        check(!run && status !== 'COMPLETED')
        counts.skipped++
      } else {
        check(!counts.skipped && !executing && run && state === run.status && value.runId === run.runId)
        check(
          run.attempt === attempts + 1 && run.failedAttempt === failedAttempt && sameContext(info, run),
        )
        if (state === 'RUNNING') {
          check(status === 'RUNNING')
          executing = true
        } else if (state === 'PASSED') counts.passed++
        else if (state === 'FAILED') counts.failed++
        else counts.blocked++
      }
      return {
        ...target,
        attempts,
        failedAttempt,
        runId: value.runId,
        status: state,
        run,
        previous: prior,
      }
    },
    'runId',
  )
  check(
    items.length > 0 &&
      items.length <= batchLimit &&
      new Set(items.map(targetKey)).size === items.length,
  )
  check(Object.entries(counts).every(([key, n]) => raw[key] === n))
  return { projectId, ...info, startedAt, completedAt, status, reason, ...counts, items }
}
export type Batch = ReturnType<typeof parseBatch>

export function prepareBatch(book: Notebook, selected: PracticeItem[]) {
  if (
    !book.summary ||
    book.unavailable ||
    book.activeBatchId ||
    book.items.some((row) => row.latest?.status === 'RUNNING') ||
    !selected.length ||
    selected.length > batchLimit ||
    new Set(selected).size !== selected.length ||
    selected.some((row) => !book.items.includes(row))
  )
    throw new ApiError('INVALID_REQUEST', '请刷新回归清单，再选择要复测的题目。', 400)
  const { projectId, integrationVersion, ruleChangeId, applicationVersion, maxDaysAhead } = book
  const items = selected.map(({ taskId, check, failed, attempts }) => ({
    taskId,
    check,
    failedAttempt: failed.attempt,
    attempts,
  }))
  return {
    projectId,
    applicationVersion,
    maxDaysAhead,
    data: { batchId: practiceId(), integrationVersion, ruleChangeId, items },
  }
}
export type BatchSubmission = ReturnType<typeof prepareBatch>

function verify(batch: Batch, submitted: BatchSubmission) {
  const { data } = submitted
  check(batch.projectId === submitted.projectId && batch.batchId === data.batchId)
  check(sameContext(batch, { ...submitted, ...data }) && batch.items.length === data.items.length)
  check(
    batch.items.every((item, index) => {
      const expected = data.items[index]!
      return (
        targetKey(item) === targetKey(expected) &&
        item.attempts === expected.attempts &&
        item.failedAttempt === expected.failedAttempt
      )
    }),
  )
  return batch
}
function endpoint(projectId: number) {
  return '/projects/' + positive(projectId) + '/regressions/batches'
}

export async function runBatch(submitted: BatchSubmission, signal: AbortSignal) {
  const { projectId, data } = submitted
  const read = (value: unknown) => verify(parseBatch(value, projectId), submitted)
  try {
    const reply = await request(
      {
        url: endpoint(projectId),
        method: 'POST',
        data,
        signal,
        timeout: 180_000 * data.items.length,
      },
      read,
    )
    return { stored: true, report: reply.data }
  } catch (error) {
    if (
      error instanceof ApiError &&
      error.status === 503 &&
      error.code === 'REGRESSION_BATCH_SAVE_FAILED' &&
      isObject(error.data)
    )
      return { stored: false, report: read(error.data.receipt) }
    throw error
  }
}

export async function getBatch(
  projectId: number,
  batchId: string,
  signal: AbortSignal,
  submitted?: BatchSubmission,
) {
  check(runKey(batchId))
  const url = endpoint(projectId) + '/' + batchId
  return (
    await request({ url, signal }, (value) => {
      const batch = parseBatch(value, projectId)
      check(batch.batchId === batchId)
      return submitted ? verify(batch, submitted) : batch
    })
  ).data
}
export async function listBatches(projectId: number, before: number | undefined, signal: AbortSignal) {
  const limit = 10
  const params = { limit, before: before === undefined ? undefined : positive(before) }
  return (
    await request({ url: endpoint(projectId), params, signal }, (raw) => {
      const page = rows(raw, (value) => parseBatch(value, projectId), 'batchId')
      const newest = before === undefined ? (page[0]?.attempt ?? 0) : before - 1
      check(
        page.length === Math.min(limit, newest) &&
          page.every((batch, i) => batch.attempt === newest - i),
      )
      return page
    })
  ).data
}
