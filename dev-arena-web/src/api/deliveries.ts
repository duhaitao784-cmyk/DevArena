import { runKey, type Slot } from '../acceptance'
import { validApplicationVersion } from '../integration'
import { outcomes } from '../practice'
import { cleanup, parseCheck, slot } from './acceptance'
import { isObject, member, requiredText } from './catalog'
import type { ClientTask } from './clientTasks'
import { request } from './http'
import { positive, rows, timestamp } from './projects'

export const deliveryLabels = {
  REVIEWING: '验收中',
  REWORK: '需要返工',
  BLOCKED: '待核实',
  PASSED: '验收通过',
}
export const feedbackLabels = {
  DEMO: '本地反馈',
  LIVE: '真实模型补充',
  FALLBACK: '已回退到本地反馈',
}
const steps = [
  'LAST_QUERY',
  'OUTSIDE_QUERY',
  'LAST_CREATE',
  'LAST_REPLAY',
  'OUTSIDE_CREATE',
  'CHECK_SAVED',
]
const sameSlot = (a: Slot, b: Slot) =>
  a.date === b.date && a.startTime === b.startTime && a.endTime === b.endTime

function inspection(raw: unknown, last: Slot, outside: Slot) {
  if (!isObject(raw)) throw new Error('缺少交付检查结果')
  const checks = rows(raw.checks, parseCheck, 'id')
  const existingOrder = raw.existingOrder == null ? undefined : member(outcomes, raw.existingOrder)
  let stopped = false
  if (checks.length !== steps.length) throw new Error('专项检查项不完整')
  for (const [i, check] of checks.entries()) {
    if (
      check.id !== steps[i] ||
      !sameSlot(check.slot, check.id.startsWith('OUTSIDE_') ? outside : last) ||
      (check.status === 'SKIPPED') !== stopped
    )
      throw new Error('专项检查顺序、时段或依赖不符')
    if (check.status !== 'PASSED') stopped = true
  }
  return { checks, cleanup: cleanup(raw.cleanup), existingOrder }
}

function feedback(raw: unknown) {
  if (!isObject(raw)) throw new Error('缺少王经理的交付反馈')
  const source = member(feedbackLabels, raw.source)
  const provider =
    raw.provider == null ? undefined : member({ openai: 'OpenAI', deepseek: 'DeepSeek' }, raw.provider)
  const comment = raw.comment == null ? undefined : requiredText(raw.comment)
  const executionId = raw.executionId == null ? undefined : requiredText(raw.executionId)
  if (
    (source === 'LIVE') !== !!comment ||
    (source !== 'DEMO') !== !!provider ||
    (executionId && !runKey(executionId)) ||
    (source === 'DEMO' && executionId) ||
    (source === 'LIVE' && !executionId)
  )
    throw new Error('反馈来源不符')
  return {
    source,
    provider,
    comment,
    executionId,
    focus: requiredText(raw.focus),
    message: requiredText(raw.message),
    nextStep: requiredText(raw.nextStep),
  }
}

export type TaskIdentity = Pick<
  ClientTask,
  'projectId' | 'id' | 'requestId' | 'baselineRunId' | 'fromDays' | 'toDays'
>
export function parseDelivery(raw: unknown, task: TaskIdentity) {
  if (
    !isObject(raw) ||
    raw.projectId !== task.projectId ||
    raw.taskId !== task.id ||
    !task.requestId ||
    raw.requestId !== task.requestId ||
    raw.fromDays !== task.fromDays ||
    raw.toDays !== task.toDays ||
    !runKey(raw.runId) ||
    raw.runId === task.baselineRunId
  )
    throw new Error('交付记录与来信或申请不符')
  const lastDay = slot(raw.lastDay)
  const outside = slot(raw.outside)
  const status = member(deliveryLabels, raw.status)
  const applicationVersion = requiredText(raw.applicationVersion)
  const startedAt = timestamp(raw.startedAt)
  const completedAt = raw.completedAt == null ? undefined : timestamp(raw.completedAt)
  const result = raw.inspection == null ? undefined : inspection(raw.inspection, lastDay, outside)
  const note = raw.feedback == null ? undefined : feedback(raw.feedback)
  const complete = status !== 'REVIEWING'
  const interrupted = note?.focus === 'INTERRUPTED'
  const requiresReview = result?.cleanup.status === 'REVIEW_REQUIRED'
  const failed = result?.checks.some((c) => c.status === 'FAILED') || result?.existingOrder === 'FAILED'
  const passed =
    result?.checks.every((c) => c.status === 'PASSED') &&
    result.cleanup.status === 'VERIFIED' &&
    (!result.existingOrder || result.existingOrder === 'PASSED')
  if (
    !validApplicationVersion(applicationVersion) ||
    Date.parse(outside.date) - Date.parse(lastDay.date) !== 86400000 ||
    lastDay.startTime !== outside.startTime ||
    lastDay.endTime !== outside.endTime ||
    complete !== !!completedAt ||
    complete !== !!note ||
    !!result !== (complete && !interrupted) ||
    (status === 'PASSED' && !passed) ||
    (status === 'PASSED') !== (note?.focus === 'ACCEPTED') ||
    (status === 'REWORK' &&
      (!failed || requiresReview || result?.checks.some((c) => c.status === 'BLOCKED'))) ||
    (status === 'BLOCKED' &&
      !interrupted &&
      !requiresReview &&
      note?.focus !== 'STALE' &&
      result?.existingOrder !== 'ERROR' &&
      !result?.checks.some((c) => c.status === 'BLOCKED'))
  )
    throw new Error('专项结论与检查项或清理状态不符')
  return {
    projectId: task.projectId,
    taskId: task.id,
    requestId: task.requestId,
    runId: raw.runId,
    attempt: positive(raw.attempt),
    integrationVersion: positive(raw.integrationVersion),
    applicationVersion,
    fromDays: task.fromDays,
    toDays: task.toDays,
    lastDay,
    outside,
    startedAt,
    completedAt,
    status,
    inspection: result,
    feedback: note,
  }
}
export type Delivery = ReturnType<typeof parseDelivery>

export async function getDelivery(
  task: TaskIdentity,
  attempt: number,
  runId: string,
  signal: AbortSignal,
) {
  const url = `/projects/${positive(task.projectId)}/client-tasks/${positive(task.id)}/deliveries/${positive(attempt)}`
  return (
    await request({ url, signal }, (data) => {
      const item = parseDelivery(data, task)
      if (item.attempt !== attempt || item.runId !== runId) throw new Error('交付回执与所选记录不符')
      return item
    })
  ).data
}

// 从当前记录向前翻页。只读，不会再次试订或触发模型。
export async function previousDeliveries(task: ClientTask, before: number, signal: AbortSignal) {
  const url =
    '/projects/' + positive(task.projectId) + '/client-tasks/' + positive(task.id) + '/deliveries'
  const limit = 8
  return (
    await request({ url, params: { before: positive(before), limit }, signal }, (data) => {
      const items = rows(data, (row) => parseDelivery(row, task), 'runId')
      if (
        items.length !== Math.min(before - 1, limit) ||
        items.some(
          (entry, i) =>
            entry.attempt !== before - 1 - i ||
            entry.status === 'REVIEWING' ||
            entry.status === 'PASSED' ||
            entry.runId === task.lastDelivery?.runId,
        )
      )
        throw new Error('交付历史不连续')
      return items
    })
  ).data
}
