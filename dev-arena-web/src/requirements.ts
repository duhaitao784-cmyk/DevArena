import { ApiError } from './api/http'

export const statusLabels = { DRAFT: '草稿', CONFIRMED: '已确认', REJECTED: '已驳回' }
export const kindLabels = {
  FEATURE: '功能诉求',
  CONSTRAINT: '硬性约束',
  PREFERENCE: '可协商偏好',
  FACT: '经营事实',
}
export const changeLabels = {
  CREATED: '提取草稿',
  UPDATED: '修改内容',
  CONFIRMED: '确认需求',
  REJECTED: '驳回需求',
  REOPENED: '重新打开',
}
export const actions = { edit: '编辑草稿', confirm: '确认需求', reject: '驳回需求', reopen: '重新打开' }

export type RequirementStatus = keyof typeof statusLabels
export type RequirementKind = keyof typeof kindLabels
export type RequirementAction = keyof typeof actions

export interface RequirementContent {
  title: string
  description: string
  kind: RequirementKind
}
export interface SourceReference {
  sourceQuote: string | null
  sourceMessageId: number | null
  sourceSessionId: string | null
  sourceSequenceNo: number | null
}
export interface Requirement extends RequirementContent, SourceReference {
  id: number
  projectId: number
  status: RequirementStatus
  version: number
  createdAt: string
  updatedAt: string
}

export interface Progress {
  sessionId: string
  title: string | null
  latestSequence: number
  extractedThrough: number
}

export function batchFor(session: Progress, batchRounds: number) {
  const { latestSequence: last, extractedThrough: through } = session
  if (last % 2 || through % 2 || through > last) return
  const pending = (last - through) / 2
  return { total: last / 2, analyzed: through / 2, pending, next: Math.min(pending, batchRounds) }
}

export function requirementCode(id: number) {
  return 'REQ-' + String(id).padStart(3, '0')
}

export function needsReason(action: RequirementAction) {
  return action === 'reject' || action === 'reopen'
}

export function targetStatus(action: RequirementAction): RequirementStatus {
  if (action === 'confirm') return 'CONFIRMED'
  if (action === 'reject') return 'REJECTED'
  return 'DRAFT'
}

// 始终以打开审核弹窗时的版本为准，不能将原话、状态或未修改的字段一同写回。
export function reviewBody(
  item: Requirement,
  action: RequirementAction,
  reason: string,
  edit?: RequirementContent,
) {
  const allowed = action === 'reopen' ? item.status !== 'DRAFT' : item.status === 'DRAFT'
  if (!allowed)
    throw new ApiError('REQUIREMENT_STATUS_CONFLICT', '当前需求状态不允许这项操作，请重新核对。')
  const note = reason.trim()
  if ((needsReason(action) && !note) || note.length > 500)
    throw new ApiError('INVALID_REQUEST', '请填写 1 至 500 个字符的原因。')
  const body = { version: item.version, ...(note ? { reason: note } : {}) }
  if (action !== 'edit') return body
  return { ...body, ...contentPatch(item, edit) }
}

// 草稿直接编辑、已确认需求发起申请时遵循相同的字段规则。
export function contentPatch(item: RequirementContent, edit?: RequirementContent) {
  if (!edit || !Object.hasOwn(kindLabels, edit.kind))
    throw new ApiError('INVALID_REQUEST', '请选择需求类型。')
  const title = edit.title.trim(),
    description = edit.description.trim()
  if (!title || !description || title.length > 200 || description.length > 1000)
    throw new ApiError('INVALID_REQUEST', '标题和描述不能为空，分别最多 200 和 1000 个字符。')
  const changed: Partial<RequirementContent> = {}
  if (title !== item.title) changed.title = title
  if (description !== item.description) changed.description = description
  if (edit.kind !== item.kind) changed.kind = edit.kind
  if (!Object.keys(changed).length)
    throw new ApiError('INVALID_REQUEST', '请至少修改标题、描述或类型中的一项。')
  return changed
}
