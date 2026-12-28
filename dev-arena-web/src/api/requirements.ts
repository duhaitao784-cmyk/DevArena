import { isObject, requiredText } from './catalog'
import { ApiError, request } from './http'
import { listMessages, positive, rows, timestamp, validSession } from './projects'
import {
  changeLabels,
  kindLabels,
  reviewBody,
  statusLabels,
  targetStatus,
  type Progress,
  type Requirement,
  type RequirementAction,
  type RequirementContent,
  type RequirementStatus,
  type SourceReference,
} from '../requirements'

function base(projectId: number) {
  return `/projects/${positive(projectId)}/requirements`
}

function sessionKey(value: unknown) {
  if (typeof value !== 'string' || !validSession(value))
    throw new ApiError('CONVERSATION_NOT_FOUND', '会话编号无效，请返回访谈重新选择。')
  return value
}

function numberOf(value: unknown) {
  return value === 0 ? 0 : positive(value)
}

export function member<T extends Record<string, string>>(options: T, value: unknown) {
  if (typeof value !== 'string' || !Object.hasOwn(options, value)) throw new Error('未知类型或状态')
  return value as keyof T
}

export function parseSource(raw: Record<string, unknown>): SourceReference {
  return {
    sourceQuote: raw.sourceQuote == null ? null : requiredText(raw.sourceQuote),
    sourceMessageId: raw.sourceMessageId == null ? null : positive(raw.sourceMessageId),
    sourceSequenceNo: raw.sourceSequenceNo == null ? null : positive(raw.sourceSequenceNo),
    sourceSessionId: raw.sourceSessionId == null ? null : sessionKey(raw.sourceSessionId),
  }
}

export function parseRequirement(raw: unknown, projectId: number, id?: number): Requirement {
  if (!isObject(raw) || raw.projectId !== projectId || (id !== undefined && raw.id !== id))
    throw new Error('返回的项目或需求不匹配')
  return {
    id: positive(raw.id),
    projectId,
    title: requiredText(raw.title),
    description: requiredText(raw.description),
    status: member(statusLabels, raw.status),
    kind: member(kindLabels, raw.kind),
    version: positive(raw.version),
    ...parseSource(raw),
    createdAt: timestamp(raw.createdAt),
    updatedAt: timestamp(raw.updatedAt),
  }
}

export async function requirementSummary(
  projectId: number,
  sessionId: string | undefined,
  signal: AbortSignal,
) {
  if (sessionId !== undefined) sessionKey(sessionId)
  const result = await request(
    { url: base(projectId) + '/summary', params: { sessionId }, signal },
    (raw) => {
      if (!isObject(raw) || raw.projectId !== projectId || !isObject(raw.counts))
        throw new Error('无效的需求概览')
      let session: Progress | undefined
      if (sessionId !== undefined) {
        const info = raw.session
        if (!isObject(info) || info.sessionId !== sessionId) throw new Error('提取进度与会话不匹配')
        session = {
          sessionId,
          title: info.title == null ? null : requiredText(info.title),
          latestSequence: numberOf(info.latestSequence),
          extractedThrough: numberOf(info.extractedThrough),
        }
      }
      const counts = {
        DRAFT: numberOf(raw.counts.DRAFT),
        CONFIRMED: numberOf(raw.counts.CONFIRMED),
        REJECTED: numberOf(raw.counts.REJECTED),
      }
      return { session, counts, batchRounds: positive(raw.batchRounds) }
    },
  )
  return result.data
}

export async function listRequirements(
  projectId: number,
  status: RequirementStatus | undefined,
  offset: number,
  limit: number,
  signal: AbortSignal,
) {
  const result = await request(
    { url: base(projectId), params: { status, offset, limit }, signal },
    (data) => {
      const records = rows(data, (row) => parseRequirement(row, projectId), 'id')
      if (status && records.some((row) => row.status !== status)) throw new Error('需求状态不符')
      return records
    },
  )
  return result.data
}

export async function getRequirement(projectId: number, id: number, signal: AbortSignal) {
  const result = await request({ url: base(projectId) + '/' + positive(id), signal }, (raw) =>
    parseRequirement(raw, projectId, id),
  )
  return result.data
}

export function parseExtraction(raw: unknown, projectId: number, sessionId: string) {
  if (!isObject(raw) || raw.sessionId !== sessionId || typeof raw.hasMore !== 'boolean')
    throw new Error('提取结果与会话不匹配')
  const created = rows(raw.created, (row) => parseRequirement(row, projectId), 'id')
  const through = numberOf(raw.extractedThrough)
  const processed = numberOf(raw.processedRounds)
  if (
    through % 2 !== 0 ||
    through < processed * 2 ||
    created.length !== raw.createdCount ||
    created.some(
      (row) =>
        row.status !== 'DRAFT' ||
        row.version !== 1 ||
        !row.sourceQuote ||
        !row.sourceMessageId ||
        row.sourceSessionId !== sessionId ||
        !row.sourceSequenceNo ||
        row.sourceSequenceNo % 2 !== 0 ||
        row.sourceSequenceNo > through ||
        row.sourceSequenceNo <= through - processed * 2,
    )
  )
    throw new Error('提取结果与本批原话不匹配')
  return { processed, through, created, hasMore: raw.hasMore, duplicates: numberOf(raw.duplicateCount) }
}

export async function extractRequirements(projectId: number, sessionId: string) {
  const result = await request(
    {
      method: 'POST',
      url: base(projectId) + '/extract',
      data: { sessionId: sessionKey(sessionId) },
      timeout: 120_000,
    },
    (raw) => parseExtraction(raw, projectId, sessionId),
  )
  const executionId = result.headers['x-execution-id']
  return { ...result.data, executionId: typeof executionId === 'string' ? executionId : undefined }
}

export async function reviewRequirement(
  item: Requirement,
  action: RequirementAction,
  reason: string,
  edit?: RequirementContent,
) {
  const editing = action === 'edit'
  const result = await request(
    {
      url: base(item.projectId) + '/' + positive(item.id) + (editing ? '' : '/' + action),
      method: editing ? 'PATCH' : 'POST',
      data: reviewBody(item, action, reason, edit),
    },
    (raw) => parseRequirement(raw, item.projectId, item.id),
  )
  const updated = result.data
  if (
    updated.version !== item.version + 1 ||
    updated.status !== targetStatus(action) ||
    updated.sourceMessageId !== item.sourceMessageId ||
    updated.sourceQuote !== item.sourceQuote ||
    updated.sourceSessionId !== item.sourceSessionId ||
    updated.sourceSequenceNo !== item.sourceSequenceNo
  )
    throw new ApiError('INVALID_RESPONSE', '审核结果与原版本不匹配，请重新读取需求。')
  return updated
}

// 来源序号只在这段访谈中有意义，还要核对全局消息 ID 和引文，避免展示其他回答。
export async function originalExchange(
  item: SourceReference & { projectId: number },
  signal: AbortSignal,
) {
  const { sourceSequenceNo: no, sourceSessionId: sid, sourceMessageId: id, sourceQuote: quote } = item
  const missing = new ApiError('SOURCE_MISMATCH', '没有找到与引文一致的完整问答，请先核对原会话。')
  if (!no || no % 2 !== 0 || !sid || !id || !quote) throw missing
  const [question, answer] = await listMessages(item.projectId, sid, no - 2, 2, signal)
  if (
    question?.sequenceNo !== no - 1 ||
    question.role !== 'USER' ||
    answer?.role !== 'ASSISTANT' ||
    answer.sequenceNo !== no ||
    answer.id !== id ||
    !answer.content.includes(quote)
  )
    throw missing
  const index = answer.content.indexOf(quote)
  return {
    question: question.content,
    before: answer.content.slice(0, index),
    quote,
    after: answer.content.slice(index + quote.length),
  }
}

export function parseVersion(
  row: unknown,
  item: Pick<Requirement, 'id' | 'projectId'>,
  expected?: number,
) {
  if (!isObject(row) || !isObject(row.snapshot)) throw new Error('版本记录不完整')
  const snapshot = row.snapshot
  if (
    snapshot.id !== item.id ||
    snapshot.projectId !== item.projectId ||
    snapshot.version !== row.version ||
    (expected !== undefined && row.version !== expected)
  )
    throw new Error('版本不匹配')
  return {
    version: positive(row.version),
    changeRequestId: row.changeRequestId == null ? undefined : positive(row.changeRequestId),
    type: member(changeLabels, row.changeType),
    reason: row.reason == null ? null : requiredText(row.reason),
    createdAt: timestamp(row.createdAt),
    title: requiredText(snapshot.title),
    description: requiredText(snapshot.description),
    kind: member(kindLabels, snapshot.kind),
    status: member(statusLabels, snapshot.status),
  }
}

export async function requirementHistory(
  item: Requirement,
  offset: number,
  limit: number,
  signal: AbortSignal,
) {
  const result = await request(
    {
      url: base(item.projectId) + '/' + positive(item.id) + '/changes',
      params: { offset, limit },
      signal,
    },
    (raw) => rows(raw, (row) => parseVersion(row, item), 'version'),
  )
  return result.data
}

export async function confirmedDocument(projectId: number) {
  const result = await request(
    { url: base(projectId) + '/document', headers: { Accept: 'text/markdown, application/json' } },
    requiredText,
  )
  const type = result.headers['content-type']
  if (typeof type !== 'string' || type.split(';', 1)[0]?.trim().toLowerCase() !== 'text/markdown')
    throw new ApiError('INVALID_RESPONSE', '没有收到 Markdown 清单，请重新加载项目。')
  return result.data
}
