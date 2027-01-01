import { cleanupLabels, runLabels } from '../acceptance'
import { requestStates } from '../changes'
import { incidentLabel } from '../incidents'
import { eventLabels, executionLabels, operationLabels, type EventType } from '../projectReview'
import { changeLabels, statusLabels } from '../requirements'
import { member, requiredText } from './catalog'
import { deliveryLabels } from './deliveries'
import { ApiError, request } from './http'
import { incidentKey } from './incidentReport'
import { positive, rows, timestamp, validSession } from './projects'
import { record, reviewId } from './projectReview'

export const eventLimit = 8
const optionalId = (value: unknown) => (value === null ? null : positive(value))
export function parseEvent(raw: unknown, projectId: number) {
  const e = record(raw)
  const eventId = requiredText(e.eventId),
    type = member(eventLabels, e.type)
  const occurredAt = timestamp(e.occurredAt),
    title = requiredText(e.title)
  const key = eventId.slice(type.length + 1)
  if (!eventId.startsWith(type + '-') || !/^[1-9]\d*$/.test(key)) throw new Error('事件标识无效')
  const id = positive(Number(key))
  const base = '/api/v1/projects/' + positive(projectId)
  // 接口提供原始出处。逐项核对项目、事件标识和详情，查询时仍由本地 API 构建路径。
  function event<T extends EventType, S extends string | null, D>(
    type: T,
    path: string,
    status: S,
    details: D,
    heading = title,
  ) {
    if (e.source !== base + path || e.status !== status) throw new Error('事件来源与结果不一致')
    return { projectId, eventId, type, occurredAt, title: heading, status, details }
  }
  if (type === 'PROJECT_CREATED') {
    if (id !== projectId || e.details !== null) throw new Error('项目创建记录不符')
    return event(type, '', null, null)
  }
  const d = record(e.details)
  switch (type) {
    case 'CLIENT_TASK':
      if (d.taskId !== id) throw new Error('来信编号与事件不符')
      return event(type, '/client-tasks', null, { taskId: id, baselineRunId: reviewId(d.baselineRunId) })
    case 'CLIENT_DELIVERY': {
      const taskId = positive(d.taskId),
        runId = reviewId(d.runId)
      const attempt = optionalId(d.attempt)
      const path = attempt ? `/client-tasks/${taskId}/deliveries/${attempt}` : '/client-tasks'
      return event(type, path, attempt ? member(deliveryLabels, e.status) : 'LEGACY', {
        taskId,
        attempt,
        runId,
      })
    }
    case 'AGENT_EXECUTION': {
      const executionId = reviewId(d.executionId),
        operation = member(operationLabels, d.operation)
      const hasReport = d.reportSource != null
      if (
        hasReport &&
        (operation !== 'REVIEW_PROJECT' || d.reportSource !== base + '/review/reports/' + executionId)
      )
        throw new Error('项目评审报告关联错误')
      return event(
        type,
        '/executions/' + executionId,
        member(executionLabels, e.status),
        { executionId, operation, hasReport },
        operationLabels[operation],
      )
    }
    case 'INTERVIEW_TURN': {
      const sessionId = requiredText(d.sessionId),
        answerSequence = positive(d.answerSequence)
      if (
        !validSession(sessionId) ||
        d.answerMessageId !== id ||
        answerSequence % 2 ||
        d.questionSequence !== answerSequence - 1
      )
        throw new Error('问答序号不符')
      return event(
        type,
        `/conversations/${sessionId}/messages?after=${answerSequence - 2}&limit=2`,
        null,
        { sessionId, answerSequence, answerMessageId: id },
      )
    }
    case 'REQUIREMENT_VERSION': {
      const requirementId = positive(d.requirementId),
        version = positive(d.version)
      return event(
        type,
        `/requirements/${requirementId}/changes/${version}`,
        member(statusLabels, e.status),
        {
          requirementId,
          version,
          changeType: member(changeLabels, d.changeType),
          changeRequestId: optionalId(d.changeRequestId),
          originalMessageId: optionalId(d.originalMessageId),
        },
      )
    }
    case 'CHANGE_REQUESTED':
    case 'CHANGE_DECIDED': {
      const status = member(requestStates, e.status)
      if (d.changeRequestId !== id || (status === 'PENDING') !== (type === 'CHANGE_REQUESTED'))
        throw new Error('变更申请阶段错误')
      return event(type, '/change-requests/' + id, status, {
        changeRequestId: id,
        requirementId: positive(d.requirementId),
        requirementVersion: positive(d.requirementVersion),
        sourceMessageId: optionalId(d.sourceMessageId),
      })
    }
    case 'ACCEPTANCE_RUN':
    case 'INCIDENT_RUN': {
      const runId = reviewId(d.runId),
        status = member(runLabels, e.status)
      const info = {
        runId,
        integrationVersion: positive(d.integrationVersion),
        cleanupStatus: member(cleanupLabels, d.cleanupStatus),
      }
      if (status === 'PASSED' && info.cleanupStatus !== 'VERIFIED')
        throw new Error('通过的报告未确认清理')
      if (type === 'ACCEPTANCE_RUN') return event(type, '/acceptance/runs/' + runId, status, info)
      if (!incidentKey(d.incidentId)) throw new Error('演练题号无效')
      return event(
        type,
        '/incidents/runs/' + runId,
        status,
        { ...info, incidentId: d.incidentId, acceptanceRunId: reviewId(d.acceptanceRunId) },
        incidentLabel(d.incidentId),
      )
    }
  }
}
export type ProjectEvent = ReturnType<typeof parseEvent>
export interface EventQuery {
  projectId: number
  type?: EventType
  after?: ProjectEvent
}

// 相同毫秒下沿用后端的来源顺序，再按表内编号排序。不能按接口返回的标题重排。
const order: EventType[] = [
  'PROJECT_CREATED',
  'AGENT_EXECUTION',
  'INTERVIEW_TURN',
  'CHANGE_REQUESTED',
  'REQUIREMENT_VERSION',
  'CHANGE_DECIDED',
  'ACCEPTANCE_RUN',
  'INCIDENT_RUN',
  'CLIENT_DELIVERY',
  'CLIENT_TASK',
]
function follows(prev: ProjectEvent, row: ProjectEvent) {
  const delta = Date.parse(row.occurredAt) - Date.parse(prev.occurredAt)
  if (delta !== 0) return delta > 0
  if (prev.type !== row.type) return order.indexOf(row.type) > order.indexOf(prev.type)
  return Number(row.eventId.split('-')[1]) > Number(prev.eventId.split('-')[1])
}
export function parseEventPage(raw: unknown, query: EventQuery) {
  const data = record(raw)
  if (data.projectId !== query.projectId) throw new Error('事件来自其他项目')
  const events = rows(data.events, (v) => parseEvent(v, query.projectId), 'eventId')
  let previous = query.after
  for (const item of events) {
    if ((query.type && item.type !== query.type) || (previous && !follows(previous, item)))
      throw new Error('时间线顺序或筛选结果错误')
    previous = item
  }
  const nextAfter = data.nextAfter === null ? null : requiredText(data.nextAfter)
  if (
    events.length > eventLimit ||
    (nextAfter && (events.length !== eventLimit || nextAfter !== events.at(-1)?.eventId))
  )
    throw new Error('时间线游标不匹配')
  return { events, nextAfter }
}
export async function getEventPage(query: EventQuery, signal: AbortSignal) {
  const { projectId, after, type } = query
  if (
    (type !== undefined && !Object.hasOwn(eventLabels, type)) ||
    (after && (after.projectId !== projectId || (type && after.type !== type)))
  )
    throw new ApiError('INVALID_REQUEST', '事件筛选条件已改变，请从第一页查看。')
  const params = { type, limit: eventLimit, after: after?.eventId }
  return (
    await request({ url: '/projects/' + positive(projectId) + '/review/events', params, signal }, (v) =>
      parseEventPage(v, query),
    )
  ).data
}
