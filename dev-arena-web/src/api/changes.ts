import { isObject, member, requiredText } from './catalog'
import { positive, rows, timestamp } from './projects'
import { ApiError, request } from './http'
import { parseSource, parseVersion } from './requirements'
import { kindLabels, type Requirement } from '../requirements'
import { parseRuleChange, sameRuleChange } from '../bookingRules'
import {
  decisionBody,
  differences,
  fieldNames,
  matchesProposal,
  proposalBody,
  requestStates,
  type ChangeRequest,
  type Decision,
  type Proposal,
  type RequestStatus,
} from '../changes'

function root(projectId: number) {
  return '/projects/' + positive(projectId) + '/change-requests'
}
function content(value: unknown) {
  if (!isObject(value)) throw new Error('申请缺少需求内容')
  return {
    title: requiredText(value.title),
    description: requiredText(value.description),
    kind: member(kindLabels, value.kind),
  }
}

export function parseChange(
  value: unknown,
  projectId: number,
  requirementId?: number,
  id?: number,
): ChangeRequest {
  if (
    !isObject(value) ||
    value.projectId !== projectId ||
    (requirementId !== undefined && value.requirementId !== requirementId) ||
    (id !== undefined && value.id !== id)
  )
    throw new Error('项目、需求或申请编号不匹配')
  const status = member(requestStates, value.status)
  const before = content(value.before),
    proposed = content(value.proposed)
  const baseVersion = positive(value.baseVersion)
  const bookingWindowChange =
    value.bookingWindowChange == null ? undefined : parseRuleChange(value.bookingWindowChange)
  const clientTaskId = value.clientTaskId == null ? undefined : positive(value.clientTaskId)
  const appliedVersion = value.appliedVersion == null ? null : positive(value.appliedVersion)
  const decisionReason = value.decisionReason == null ? null : requiredText(value.decisionReason)
  const decidedAt = value.decidedAt == null ? null : timestamp(value.decidedAt)
  if (
    !differences(before, proposed).length ||
    (clientTaskId && !bookingWindowChange) ||
    (bookingWindowChange &&
      (proposed.kind !== 'CONSTRAINT' || bookingWindowChange.baseChangeId >= positive(value.id))) ||
    (status === 'APPROVED' ? appliedVersion !== baseVersion + 1 : appliedVersion !== null) ||
    (status === 'PENDING' ? decidedAt !== null || decisionReason !== null : !decidedAt) ||
    (status === 'REJECTED' && !decisionReason)
  )
    throw new Error('申请状态与处理结果不符')
  const source = parseSource(value)
  if (
    Object.values(source).some((part) => part !== null) &&
    (!source.sourceMessageId ||
      !source.sourceQuote ||
      !source.sourceSessionId ||
      !source.sourceSequenceNo ||
      source.sourceSequenceNo % 2 !== 0)
  )
    throw new Error('协商依据不完整')
  return {
    id: positive(value.id),
    requirementId: positive(value.requirementId),
    projectId,
    baseVersion,
    status,
    before,
    proposed,
    ...(bookingWindowChange ? { bookingWindowChange } : {}),
    ...(clientTaskId ? { clientTaskId } : {}),
    reason: requiredText(value.reason),
    impact: requiredText(value.impact),
    ...source,
    appliedVersion,
    decisionReason,
    createdAt: timestamp(value.createdAt),
    decidedAt,
  }
}
interface ChangeFilter {
  projectId: number
  requirementId?: number
  status?: RequestStatus
  offset: number
  limit: number
}
export async function listChanges(query: ChangeFilter, signal: AbortSignal) {
  const { projectId, requirementId, status, offset, limit } = query
  const response = await request(
    { url: root(projectId), params: { requirementId, status, offset, limit }, signal },
    (raw) => {
      const items = rows(raw, (row) => parseChange(row, projectId, requirementId), 'id')
      if (status && items.some((item) => item.status !== status)) throw new Error('申请状态不匹配')
      return items
    },
  )
  return response.data
}
export async function getChange(
  projectId: number,
  id: number,
  signal: AbortSignal,
  requirementId?: number,
) {
  const response = await request({ url: root(projectId) + '/' + positive(id), signal }, (raw) =>
    parseChange(raw, projectId, requirementId, id),
  )
  return response.data
}

export async function submitChange(item: Requirement, proposal: Proposal) {
  const data = proposalBody(item, proposal)
  const response = await request({ url: root(item.projectId), method: 'POST', data }, (raw) =>
    parseChange(raw, item.projectId, item.id),
  )
  const saved = response.data
  if (response.status !== 201 || saved.status !== 'PENDING' || !matchesProposal(item, data, saved))
    throw new ApiError('INVALID_RESPONSE', '申请回执与提交内容不一致，请先回查。')
  return saved
}

export async function decideChange(item: ChangeRequest, action: Decision, reason: string) {
  const data = decisionBody(item, action, reason)
  const response = await request(
    { url: root(item.projectId) + '/' + positive(item.id) + '/' + action, method: 'POST', data },
    (raw) => parseChange(raw, item.projectId, item.requirementId, item.id),
  )
  const saved = response.data
  if (
    saved.status !== (action === 'approve' ? 'APPROVED' : 'REJECTED') ||
    saved.baseVersion !== item.baseVersion ||
    differences(saved.before, item.before).length ||
    differences(saved.proposed, item.proposed).length ||
    saved.decisionReason !== (data.reason ?? null) ||
    saved.reason !== item.reason ||
    saved.impact !== item.impact ||
    !sameRuleChange(saved.bookingWindowChange, item.bookingWindowChange) ||
    saved.clientTaskId !== item.clientTaskId ||
    saved.sourceSessionId !== item.sourceSessionId ||
    saved.sourceSequenceNo !== item.sourceSequenceNo ||
    saved.sourceMessageId !== item.sourceMessageId ||
    saved.sourceQuote !== item.sourceQuote
  )
    throw new ApiError('INVALID_RESPONSE', '审批回执与申请不一致，请重新读取处理结果。')
  return saved
}
export interface CompareQuery {
  projectId: number
  id: number
  fromVersion: number
  toVersion: number
}
export async function compareVersions(query: CompareQuery, signal: AbortSignal) {
  const { projectId, id, fromVersion, toVersion } = query
  if (
    !Number.isSafeInteger(fromVersion) ||
    !Number.isSafeInteger(toVersion) ||
    fromVersion < 1 ||
    fromVersion >= toVersion
  )
    throw new ApiError('INVALID_REQUEST', '起始版本必须小于目标版本。')
  const url = '/projects/' + positive(projectId) + '/requirements/' + positive(id) + '/changes/'
  const version = (n: number) => request({ url: url + n, signal }, (raw) => parseVersion(raw, query, n))
  const [from, to, comparison] = await Promise.all([
    version(fromVersion),
    version(toVersion),
    request({ url: url + 'compare', params: { fromVersion, toVersion }, signal }, (raw) => {
      if (
        !isObject(raw) ||
        raw.requirementId !== id ||
        raw.fromVersion !== fromVersion ||
        raw.toVersion !== toVersion
      )
        throw new Error('对比结果与所选版本不符')
      return rows(
        raw.differences,
        (diff) => {
          if (!isObject(diff)) throw new Error('无效差异')
          return {
            field: member(fieldNames, diff.field),
            before: requiredText(diff.before),
            after: requiredText(diff.after),
          }
        },
        'field',
      )
    }),
  ])
  // 版本可能来自不同请求，显示前对照两个不可变快照，防止错配字段或漏掉差异。
  const expected = differences(from.data, to.data)
  const actual = comparison.data
  if (
    actual.length !== expected.length ||
    actual.some(
      (row) =>
        from.data[row.field] !== row.before ||
        to.data[row.field] !== row.after ||
        row.before === row.after,
    )
  )
    throw new ApiError('INVALID_RESPONSE', '对比结果与版本快照不一致，请重新读取。')
  return { from: from.data, to: to.data, changes: actual }
}
