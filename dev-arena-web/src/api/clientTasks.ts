import { runKey } from '../acceptance'
import { requestStates } from '../changes'
import { parseRuleChange } from '../bookingRules'
import { isObject, member, requiredText } from './catalog'
import { ApiError, request } from './http'
import { parseDelivery, type Delivery } from './deliveries'
import { conversation, positive, rows, timestamp, validSession } from './projects'

export const taskStages = {
  RECEIVED: '待沟通',
  CLARIFIED: '已沟通',
  PENDING: '待审批',
  REJECTED: '待修订',
  MAPPING: '待关联',
  RETEST: '待复测',
  READY: '待交付',
  REVIEWING: '甲方验收中',
  REWORK: '需要返工',
  BLOCKED: '待核实',
  DELIVERED: '已交付',
  SUPERSEDED: '已被替代',
}
export type TaskStage = keyof typeof taskStages
export interface ClientTask {
  id: number
  projectId: number
  kind: string
  title: string
  message: string
  baseChangeId: number
  fromDays: number
  toDays: number
  baselineRunId: string
  createdAt: string
  sessionId?: string
  hasReply: boolean
  requestId?: number
  requestStatus?: keyof typeof requestStates
  requirementId?: number
  stage: TaskStage
  deliveryRunId?: string
  deliveredAt?: string
  lastDelivery?: Delivery
}

export function closedTask(task: ClientTask) {
  return task.stage === 'DELIVERED' || task.stage === 'SUPERSEDED'
}

export function parseTask(raw: unknown, projectId: number): ClientTask {
  if (!isObject(raw) || raw.projectId !== projectId || !runKey(raw.baselineRunId))
    throw new Error('来信与项目或基准验收不符')
  const stage = member(taskStages, raw.stage)
  const sessionId = raw.sessionId == null ? undefined : requiredText(raw.sessionId)
  const requestId = raw.requestId == null ? undefined : positive(raw.requestId)
  const requirementId = raw.requirementId == null ? undefined : positive(raw.requirementId)
  const requestStatus = raw.requestStatus == null ? undefined : member(requestStates, raw.requestStatus)
  const deliveryRunId = raw.deliveryRunId == null ? undefined : requiredText(raw.deliveryRunId)
  const deliveredAt = raw.deliveredAt == null ? undefined : timestamp(raw.deliveredAt)
  const rule = parseRuleChange(raw)
  const id = positive(raw.id)
  const lastDelivery =
    raw.lastDelivery == null
      ? undefined
      : parseDelivery(raw.lastDelivery, {
          id,
          projectId,
          requestId,
          baselineRunId: raw.baselineRunId,
          ...rule,
        })
  if (
    typeof raw.hasReply !== 'boolean' ||
    (raw.hasReply && !sessionId) ||
    (sessionId && !validSession(sessionId)) ||
    !!requestId !== !!requirementId ||
    !!requestId !== !!requestStatus ||
    (requestId && requestId <= rule.baseChangeId) ||
    (stage === 'RECEIVED' && (raw.hasReply || requestId)) ||
    (stage === 'CLARIFIED' && (!raw.hasReply || requestId)) ||
    (stage === 'PENDING' && requestStatus !== 'PENDING') ||
    (stage === 'REJECTED' && requestStatus !== 'REJECTED') ||
    (['MAPPING', 'RETEST', 'READY', 'REVIEWING', 'REWORK', 'BLOCKED', 'DELIVERED'].includes(stage) &&
      requestStatus !== 'APPROVED') ||
    (['REVIEWING', 'REWORK', 'BLOCKED'].includes(stage) && lastDelivery?.status !== stage) ||
    (lastDelivery &&
      (requestStatus !== 'APPROVED' ||
        ![
          'MAPPING',
          'RETEST',
          'READY',
          'REVIEWING',
          'REWORK',
          'BLOCKED',
          'DELIVERED',
          'SUPERSEDED',
        ].includes(stage) ||
        (lastDelivery.status === 'PASSED') !== (stage === 'DELIVERED') ||
        (lastDelivery.status === 'REVIEWING' && stage !== 'REVIEWING' && stage !== 'SUPERSEDED') ||
        (stage === 'DELIVERED' && lastDelivery.runId !== deliveryRunId) ||
        (stage === 'READY' && lastDelivery.runId === deliveryRunId))) ||
    (stage === 'READY' || stage === 'DELIVERED') !== !!deliveryRunId ||
    (deliveryRunId && (!runKey(deliveryRunId) || deliveryRunId === raw.baselineRunId)) ||
    (stage === 'DELIVERED') !== !!deliveredAt
  )
    throw new Error('甲方变更任务与会话、申请或验收凭证不一致')
  return {
    id,
    projectId,
    kind: requiredText(raw.kind),
    title: requiredText(raw.title),
    message: requiredText(raw.message),
    ...rule,
    baselineRunId: raw.baselineRunId,
    createdAt: timestamp(raw.createdAt),
    sessionId,
    hasReply: raw.hasReply,
    requestId,
    requestStatus,
    requirementId,
    stage,
    deliveryRunId,
    deliveredAt,
    lastDelivery,
  }
}

function root(projectId: number) {
  return '/projects/' + positive(projectId) + '/client-tasks'
}

export async function listClientTasks(projectId: number, signal: AbortSignal) {
  return (
    await request({ url: root(projectId), signal }, (data) => {
      const letters = rows(data, (item) => parseTask(item, projectId), 'id')
      if (letters.some((row, i) => i > 0 && (!closedTask(row) || row.id >= letters[i - 1]!.id)))
        throw new Error('来信顺序或当前任务不一致')
      return letters
    })
  ).data
}

export async function contactClient(task: ClientTask) {
  const url = root(task.projectId) + '/' + positive(task.id) + '/conversation'
  return (await request({ url, method: 'POST' }, (data) => conversation(data, task.projectId))).data
}

export async function deliverTask(task: ClientTask, live = false) {
  if (task.stage !== 'READY' || !runKey(task.deliveryRunId))
    throw new ApiError('INVALID_REQUEST', '请先核对最新的验收结果。')
  const url = root(task.projectId) + '/' + positive(task.id) + '/deliver'
  return (
    await request(
      {
        url,
        method: 'POST',
        timeout: 150_000,
        data: { runId: task.deliveryRunId, ...(live ? { mode: 'LIVE' } : {}) },
      },
      (raw) => {
        const result = parseTask(raw, task.projectId)
        if (
          result.id !== task.id ||
          !result.lastDelivery ||
          result.lastDelivery.attempt !== (task.lastDelivery?.attempt ?? 0) + 1 ||
          result.lastDelivery.runId !== task.deliveryRunId ||
          result.requestId !== task.requestId ||
          result.requirementId !== task.requirementId ||
          result.baselineRunId !== task.baselineRunId ||
          result.fromDays !== task.fromDays ||
          result.toDays !== task.toDays ||
          result.baseChangeId !== task.baseChangeId
        )
          throw new Error('交付回执与所选任务不符')
        return result
      },
    )
  ).data
}
