import { isObject, requiredText, validId } from './catalog'
import { ApiError, request } from './http'

export type ProjectStatus = 'ACTIVE' | 'ARCHIVED'
export interface Project {
  id: number
  name: string
  scenarioId: string
  scenarioRevision: number
  status: ProjectStatus
  createdAt: string
  updatedAt: string
}

export interface Conversation {
  sessionId: string
  projectId: number
  title: string | null
  createdAt: string
  updatedAt: string
}

export interface SavedMessage {
  id: number
  sequenceNo: number
  role: 'USER' | 'ASSISTANT'
  content: string
  createdAt: string
}

export interface ProjectFilter {
  status?: ProjectStatus
  q?: string
  scenarioId?: string
  offset: number
  limit: number
}

export type ProjectEdit =
  { type: 'create'; scenarioId?: string } | { type: 'rename' | 'archive' | 'restore'; project: Project }

function positive(raw: unknown) {
  if (typeof raw !== 'number' || !Number.isSafeInteger(raw) || raw <= 0) throw new Error('无效编号')
  return raw
}

export function projectNumber(raw: string) {
  const id = Number(raw)
  if (!/^[1-9]\d*$/.test(raw) || !Number.isSafeInteger(id)) {
    throw new ApiError('PROJECT_NOT_FOUND', '项目编号无效，请从项目列表重新选择。', 404)
  }
  return id
}

export function validSession(id: string) {
  return /^[A-Za-z0-9_-]{1,64}$/.test(id)
}

function timestamp(raw: unknown) {
  const value = requiredText(raw)
  if (!Number.isFinite(Date.parse(value))) throw new Error('时间格式不正确')
  return value
}

export function parseProject(raw: unknown): Project {
  if (!isObject(raw) || (raw.status !== 'ACTIVE' && raw.status !== 'ARCHIVED'))
    throw new Error('项目状态异常')
  const scenarioId = requiredText(raw.scenarioId)
  if (!validId(scenarioId)) throw new Error('场景编号无效')
  return {
    id: positive(raw.id),
    name: requiredText(raw.name),
    scenarioId,
    scenarioRevision: positive(raw.scenarioRevision),
    status: raw.status,
    createdAt: timestamp(raw.createdAt),
    updatedAt: timestamp(raw.updatedAt),
  }
}

function conversation(raw: unknown, projectId: number): Conversation {
  if (!isObject(raw) || raw.projectId !== projectId) throw new Error('会话不属于当前项目')
  const sessionId = requiredText(raw.sessionId)
  if (!validSession(sessionId)) throw new Error('会话编号无效')
  return {
    sessionId,
    projectId,
    title: raw.title == null ? null : requiredText(raw.title),
    createdAt: timestamp(raw.createdAt),
    updatedAt: timestamp(raw.updatedAt),
  }
}

function message(raw: unknown): SavedMessage {
  if (!isObject(raw) || (raw.role !== 'USER' && raw.role !== 'ASSISTANT'))
    throw new Error('未知消息角色')
  return {
    id: positive(raw.id),
    sequenceNo: positive(raw.sequenceNo),
    role: raw.role,
    content: requiredText(raw.content),
    createdAt: timestamp(raw.createdAt),
  }
}

function rows<T>(raw: unknown, parse: (item: unknown) => T, key: keyof T) {
  if (!Array.isArray(raw)) throw new Error('未返回列表')
  const data = raw.map(parse)
  if (new Set(data.map((item) => item[key])).size !== data.length) throw new Error('列表编号重复')
  return data
}

export function projectsDisabled(error?: ApiError) {
  return error?.code === 'ENDPOINT_NOT_FOUND' || error?.code === 'MYSQL_DISABLED'
}

export async function listProjects(filter: ProjectFilter, signal?: AbortSignal) {
  const result = await request({ url: '/projects', params: filter, signal }, (data) =>
    rows(data, parseProject, 'id'),
  )
  return result.data
}

export async function getProject(id: number, signal?: AbortSignal) {
  const result = await request({ url: `/projects/${positive(id)}`, signal }, parseProject)
  if (result.data.id !== id) throw new ApiError('INVALID_RESPONSE', '返回的项目编号不匹配。')
  return result.data
}

export async function saveProject(edit: ProjectEdit, name: string, scenarioId: string) {
  const trimmed = name.trim()
  if ((edit.type === 'create' || edit.type === 'rename') && (!trimmed || trimmed.length > 128)) {
    throw new ApiError('INVALID_REQUEST', '项目名称需填写 1 至 128 个字符。')
  }
  if (edit.type === 'create') {
    if (!validId(scenarioId)) throw new ApiError('INVALID_REQUEST', '请选择项目场景。')
    const response = await request(
      { method: 'POST', url: '/projects', data: { name: trimmed, scenarioId } },
      parseProject,
    )
    if (response.data.scenarioId !== scenarioId)
      throw new ApiError('INVALID_RESPONSE', '返回的场景与选择的场景不匹配。')
    return response.data
  }
  // PATCH 只提交本次明确修改的字段，不覆盖其他页面刚更改的状态或名称。
  const patch =
    edit.type === 'rename'
      ? { name: trimmed }
      : { status: edit.type === 'archive' ? 'ARCHIVED' : 'ACTIVE' }
  const response = await request(
    { method: 'PATCH', url: `/projects/${positive(edit.project.id)}`, data: patch },
    parseProject,
  )
  if (
    response.data.id !== edit.project.id ||
    response.data.scenarioId !== edit.project.scenarioId ||
    response.data.scenarioRevision !== edit.project.scenarioRevision ||
    (patch.status && response.data.status !== patch.status)
  )
    throw new ApiError('INVALID_RESPONSE', '项目更新结果不匹配，请重新读取项目。')
  return response.data
}

export async function listConversations(
  projectId: number,
  offset: number,
  limit: number,
  signal?: AbortSignal,
) {
  const response = await request(
    { url: `/projects/${positive(projectId)}/conversations`, params: { offset, limit }, signal },
    (data) => rows(data, (item) => conversation(item, projectId), 'sessionId'),
  )
  return response.data
}

export async function listMessages(
  projectId: number,
  sessionId: string,
  after: number,
  limit: number,
  signal?: AbortSignal,
) {
  if (!validSession(sessionId))
    throw new ApiError('CONVERSATION_NOT_FOUND', '会话编号无效，请重新选择会话。', 404)
  const response = await request(
    {
      url: `/projects/${positive(projectId)}/conversations/${sessionId}/messages`,
      params: { after, limit },
      signal,
    },
    (data) => rows(data, message, 'id'),
  )
  let previous = after
  for (const row of response.data) {
    if (row.sequenceNo <= previous)
      throw new ApiError('INVALID_RESPONSE', '消息顺序异常，请重新读取记录。')
    previous = row.sequenceNo
  }
  return response.data
}
