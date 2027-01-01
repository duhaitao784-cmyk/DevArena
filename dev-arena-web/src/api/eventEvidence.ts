import { executionLabels, operationLabels, type TurnRef } from '../projectReview'
import { getRun } from './acceptance'
import { member, requiredText } from './catalog'
import { getChange } from './changes'
import { listClientTasks } from './clientTasks'
import { getDelivery } from './deliveries'
import { ApiError, request } from './http'
import { getIncident } from './incidents'
import type { ProjectEvent } from './projectEvents'
import { record, reviewId, usage } from './projectReview'
import { listMessages, nonNegative, positive, timestamp, validSession, type Project } from './projects'
import { parseSource, parseVersion } from './requirements'

function check(matches: boolean) {
  if (!matches) throw new ApiError('INVALID_RESPONSE', '原记录与所选事件不符，请刷新时间线后核对。')
}
function sameTime(time: string | null, event: ProjectEvent) {
  return time !== null && Date.parse(time) === Date.parse(event.occurredAt)
}

export async function getTurn(projectId: number, ref: TurnRef, signal: AbortSignal) {
  const { sessionId, answerSequence: no, answerMessageId } = ref
  check(validSession(sessionId) && Number.isSafeInteger(no) && no >= 2 && no % 2 === 0)
  const messages = await listMessages(projectId, sessionId, no - 2, 2, signal)
  const [question, answer] = messages
  if (
    messages.length !== 2 ||
    question?.role !== 'USER' ||
    question.sequenceNo !== no - 1 ||
    answer?.role !== 'ASSISTANT' ||
    answer.sequenceNo !== no ||
    (answerMessageId !== undefined && answer.id !== answerMessageId)
  )
    throw new ApiError('SOURCE_MISMATCH', '原会话中找不到对应的完整问答。')
  return { sessionId, question, answer }
}
const nullableText = (v: unknown) => (v === null ? null : requiredText(v))
function parseCall(raw: unknown) {
  const call = record(raw)
  const type = member({ MODEL: '模型', TOOL: '工具' }, call.type)
  const tokens = call.usage === null ? null : record(call.usage)
  return {
    type,
    name: requiredText(call.name),
    status: member(executionLabels, call.status),
    durationMs: nonNegative(call.durationMs),
    errorCode: nullableText(call.errorCode),
    tokens: tokens ? nonNegative(tokens.totalTokens) : null,
  }
}
function parseStep(raw: unknown) {
  const step = record(raw)
  if (!Array.isArray(step.calls)) throw new Error('缺少调用列表')
  return {
    agentId: requiredText(step.agentId),
    operation: member(operationLabels, step.operation),
    status: member(executionLabels, step.status),
    durationMs: nonNegative(step.durationMs),
    errorCode: nullableText(step.errorCode),
    calls: step.calls.map(parseCall),
  }
}

export function parseExecution(raw: unknown, event: Extract<ProjectEvent, { type: 'AGENT_EXECUTION' }>) {
  const data = record(raw),
    info = record(data.execution)
  const executionId = reviewId(info.executionId)
  check(
    executionId === event.details.executionId &&
      info.projectId === event.projectId &&
      info.operation === event.details.operation &&
      info.status === event.status &&
      sameTime(timestamp(info.startedAt), event),
  )
  if (!Array.isArray(data.steps)) throw new Error('没有执行步骤')
  const steps = data.steps.map(parseStep),
    stats = usage(info)
  const calls = steps.flatMap((s) => s.calls),
    models = calls.filter((c) => c.type === 'MODEL')
  check(
    stats.modelCalls === models.length &&
      stats.toolCalls === calls.length - models.length &&
      stats.reportedCalls === models.filter((c) => c.tokens !== null).length &&
      (stats.totalTokens === null ||
        stats.totalTokens === models.reduce((sum, call) => sum + (call.tokens ?? 0), 0)),
  )
  return {
    executionId,
    ...stats,
    steps,
    errorCode: nullableText(info.errorCode),
    hasReport: event.details.hasReport,
  }
}

// 只读取执行时已经保存的评语，不调用生成评审的 POST 接口。
export async function getSavedFeedback(projectId: number, id: string, signal: AbortSignal) {
  const url = `/projects/${positive(projectId)}/review/reports/${reviewId(id)}`
  return (
    await request({ url, signal }, (raw) => {
      const data = record(raw),
        feedback = record(data.feedback)
      check(
        data.projectId === projectId &&
          data.reportId === id &&
          record(feedback.assessment).projectId === projectId &&
          feedback.status === 'GENERATED',
      )
      return {
        createdAt: timestamp(data.createdAt),
        summary: requiredText(feedback.summary),
        provider: requiredText(feedback.provider),
      }
    })
  ).data
}

export async function eventEvidence(project: Project, event: ProjectEvent, signal: AbortSignal) {
  check(project.id === event.projectId)
  const root = '/projects/' + positive(project.id)
  switch (event.type) {
    case 'CLIENT_TASK':
    case 'CLIENT_DELIVERY': {
      const letters = await listClientTasks(project.id, signal)
      const task = letters.find((t) => t.id === event.details.taskId)
      if (!task) throw new ApiError('SOURCE_MISMATCH', '当前项目中找不到这封来信。')
      if (event.type === 'CLIENT_TASK') {
        check(sameTime(task.createdAt, event) && task.baselineRunId === event.details.baselineRunId)
        return { type: event.type, task }
      }
      const { attempt, runId } = event.details
      if (!attempt) {
        check(
          !task.lastDelivery &&
            task.stage === 'DELIVERED' &&
            task.deliveryRunId === runId &&
            sameTime(task.deliveredAt ?? null, event),
        )
        return { type: event.type, task, receipt: null, runId }
      }
      const receipt = await getDelivery(task, attempt, runId, signal)
      // 事件列表加载后，同一次试订可能刚好完成。已有结论的回执仍须严格一致。
      check(
        (event.status === 'REVIEWING' || receipt.status === event.status) &&
          sameTime(receipt.startedAt, event),
      )
      return { type: event.type, task, receipt, runId }
    }
    case 'PROJECT_CREATED':
      check(sameTime(project.createdAt, event))
      return { type: event.type, project }
    case 'INTERVIEW_TURN': {
      const turn = await getTurn(project.id, event.details, signal)
      check(sameTime(turn.answer.createdAt, event))
      return { type: event.type, turn }
    }
    case 'AGENT_EXECUTION': {
      const url = root + '/executions/' + reviewId(event.details.executionId)
      const result = await request({ url, signal }, (raw) => parseExecution(raw, event))
      return { type: event.type, execution: result.data }
    }
    case 'REQUIREMENT_VERSION': {
      const {
        requirementId: id,
        version,
        changeType,
        changeRequestId,
        originalMessageId,
      } = event.details
      const url = `${root}/requirements/${positive(id)}/changes/${positive(version)}`
      const result = await request({ url, signal }, (raw) => {
        const item = parseVersion(raw, { projectId: project.id, id }, version)
        const source = parseSource(record(record(raw).snapshot))
        check(
          sameTime(item.createdAt, event) &&
            item.type === changeType &&
            item.status === event.status &&
            (item.changeRequestId ?? null) === changeRequestId &&
            source.sourceMessageId === originalMessageId,
        )
        return { ...item, ...source, id }
      })
      return { type: event.type, version: result.data }
    }
    case 'CHANGE_REQUESTED':
    case 'CHANGE_DECIDED': {
      const d = event.details
      const change = await getChange(project.id, d.changeRequestId, signal, d.requirementId)
      // 申请在两次读取之间可能已获处理。提交事件始终显示提交时的基础版。
      check(d.sourceMessageId === change.sourceMessageId)
      check(
        event.type === 'CHANGE_REQUESTED'
          ? change.baseVersion === d.requirementVersion && sameTime(change.createdAt, event)
          : change.status === event.status &&
              (change.appliedVersion ?? change.baseVersion) === d.requirementVersion &&
              sameTime(change.decidedAt, event),
      )
      return { type: event.type, change }
    }
    case 'ACCEPTANCE_RUN': {
      const d = event.details
      const run = await getRun(project, d.runId, signal)
      check(
        sameTime(run.startedAt, event) &&
          run.integrationVersion === d.integrationVersion &&
          run.cleanup.status === d.cleanupStatus &&
          run.status === event.status,
      )
      return { type: event.type, run }
    }
    case 'INCIDENT_RUN': {
      const d = event.details
      const incident = await getIncident(project, d.runId, signal)
      check(
        sameTime(incident.startedAt, event) &&
          incident.incidentId === d.incidentId &&
          incident.baseline.acceptanceRunId === d.acceptanceRunId &&
          incident.baseline.integrationVersion === d.integrationVersion &&
          incident.cleanup.status === d.cleanupStatus &&
          incident.status === event.status,
      )
      return { type: event.type, incident }
    }
  }
}
export type Evidence = Awaited<ReturnType<typeof eventEvidence>>
