import { ApiError } from './api/http'
import { parseRuleChange, sameRuleChange, type BookingWindowChange } from './bookingRules'
import {
  contentPatch,
  kindLabels,
  statusLabels,
  type Requirement,
  type RequirementContent,
  type SourceReference,
  type RequirementStatus,
} from './requirements'

export const requestStates = { PENDING: '待审核', APPROVED: '已批准', REJECTED: '已驳回' }
export const fieldNames = { title: '标题', description: '描述', kind: '类型', status: '状态' }
export type RequestStatus = keyof typeof requestStates
export type Decision = 'approve' | 'reject'
export type Field = keyof typeof fieldNames
export interface ChangeTarget {
  requirementId?: number
  requestId?: number
}
export interface ChangeRequest extends SourceReference {
  bookingWindowChange?: BookingWindowChange
  clientTaskId?: number
  id: number
  projectId: number
  requirementId: number
  baseVersion: number
  status: RequestStatus
  before: RequirementContent
  proposed: RequirementContent
  reason: string
  impact: string
  decisionReason: string | null
  appliedVersion: number | null
  createdAt: string
  decidedAt: string | null
}
export interface Proposal {
  bookingWindowChange?: BookingWindowChange
  content: RequirementContent
  reason: string
  impact: string
  evidence?: { id: number; answer: string; quote: string }
}
export interface Difference {
  field: Field
  before: string
  after: string
}
type ComparedContent = RequirementContent & { status?: RequirementStatus }
export function differences(before: ComparedContent, after: ComparedContent): Difference[] {
  const result: Difference[] = []
  for (const field of Object.keys(fieldNames) as Field[]) {
    const from = before[field],
      to = after[field]
    if (from !== undefined && to !== undefined && from !== to)
      result.push({ field, before: from, after: to })
  }
  return result
}
export function fieldText(field: Field, value: string) {
  if (field === 'kind') return kindLabels[value as keyof typeof kindLabels]
  if (field === 'status') return statusLabels[value as RequirementStatus]
  return value
}

interface Piece {
  text: string
  changed: boolean
}
const tokenizer =
  typeof Intl.Segmenter === 'function' ? new Intl.Segmenter('zh-CN', { granularity: 'word' }) : undefined
function tokens(value: string) {
  return tokenizer
    ? Array.from(tokenizer.segment(value), (part) => part.segment)
    : (value.match(/\d+(?:\.\d+)?|[a-zA-Z]+|./gsu) ?? [])
}
// 以词为单位找最长公共子序列，保留完整数字和多个改动之间没有变化的内容。
export function highlightChange(before: string, after: string) {
  const left: Piece[] = [],
    right: Piece[] = []
  function add(parts: Piece[], text: string, changed: boolean) {
    const last = parts.at(-1)
    if (last?.changed === changed) last.text += text
    else parts.push({ text, changed })
  }
  // 标题和描述的上限分别是 200 和 1000 个字符，异常长的文本只做整段标记。
  if (before.length > 1000 || after.length > 1000) {
    return {
      left: [{ text: before, changed: before !== after }],
      right: [{ text: after, changed: before !== after }],
    }
  }
  const a = tokens(before),
    b = tokens(after)
  const width = b.length + 1
  const lengths = new Uint16Array((a.length + 1) * width)
  for (let i = a.length - 1; i >= 0; i--) {
    for (let j = b.length - 1; j >= 0; j--) {
      const k = i * width + j
      lengths[k] =
        a[i] === b[j] ? lengths[k + width + 1]! + 1 : Math.max(lengths[k + 1]!, lengths[k + width]!)
    }
  }
  let i = 0,
    j = 0
  while (i < a.length || j < b.length) {
    const pos = i * width + j
    if (a[i] === b[j]) {
      add(left, a[i++]!, false)
      add(right, b[j++]!, false)
    } else if (j === b.length || (i < a.length && lengths[pos + width]! >= lengths[pos + 1]!)) {
      add(left, a[i++]!, true)
    } else {
      add(right, b[j++]!, true)
    }
  }
  return { left, right }
}
export function requestCode(id: number) {
  return 'CR-' + String(id).padStart(3, '0')
}
export function proposalBody(item: Requirement, form: Proposal) {
  if (item.status !== 'CONFIRMED')
    throw new ApiError('REQUIREMENT_STATUS_CONFLICT', '只能为已确认的需求申请变更。')
  const changed = contentPatch(item, form.content)
  if (form.bookingWindowChange && form.content.kind !== 'CONSTRAINT')
    throw new ApiError('INVALID_REQUEST', '调整预约上限时，请将拟议类型设为约束。')
  const reason = form.reason.trim(),
    impact = form.impact.trim()
  if (!reason || reason.length > 500 || !impact || impact.length > 1000)
    throw new ApiError('INVALID_REQUEST', '请填写变更原因与影响，分别最多 500 和 1000 个字符。')
  const source = form.evidence
  if (
    source &&
    (!Number.isSafeInteger(source.id) ||
      source.id <= 0 ||
      !source.quote.trim() ||
      source.quote.length > 600 ||
      !source.answer.includes(source.quote))
  )
    throw new ApiError('INVALID_REQUEST', '引文必须是所选甲方回答中不超过 600 个字符的连续原文。')
  return {
    requirementId: item.id,
    version: item.version,
    ...changed,
    reason,
    impact,
    ...(form.bookingWindowChange
      ? { bookingWindowChange: parseRuleChange(form.bookingWindowChange) }
      : {}),
    ...(source ? { sourceMessageId: source.id, sourceQuote: source.quote } : {}),
  }
}
// 回查时可能查到之前或其他页面的申请。只核对内容，不能凭最新编号推断本次写入成功。
export function matchesProposal(
  item: Requirement,
  data: ReturnType<typeof proposalBody>,
  saved: ChangeRequest,
) {
  return (
    saved.projectId === item.projectId &&
    saved.requirementId === item.id &&
    saved.baseVersion === item.version &&
    !differences(item, saved.before).length &&
    !differences({ ...item, ...data }, saved.proposed).length &&
    saved.reason === data.reason &&
    saved.impact === data.impact &&
    sameRuleChange(saved.bookingWindowChange, data.bookingWindowChange) &&
    saved.sourceMessageId === (data.sourceMessageId ?? null) &&
    saved.sourceQuote === (data.sourceQuote ?? null)
  )
}
export function decisionBody(item: ChangeRequest, action: Decision, note: string) {
  if (item.status !== 'PENDING')
    throw new ApiError('CHANGE_REQUEST_DECIDED', '这份申请已处理，请刷新查看。')
  const reason = note.trim()
  if ((action === 'reject' && !reason) || reason.length > 500)
    throw new ApiError('INVALID_REQUEST', '驳回必须说明原因，处理意见最多 500 个字符。')
  return { version: item.baseVersion, ...(reason ? { reason } : {}) }
}
