import type { Page, Route } from '@playwright/test'
import type { ChangeRequest } from '../../src/changes'
import type { Project, SavedMessage } from '../../src/api/projects'
import type { Requirement } from '../../src/requirements'
import { requirementServer, draft } from './requirement-api'

export const base = draft({
  kind: 'PREFERENCE',
  status: 'CONFIRMED',
  version: 2,
  description: '希望提前 30 分钟取消。',
})
const time = '2026-12-28T03:00:00Z'
const content = (item: Requirement) => ({
  title: item.title,
  description: item.description,
  kind: item.kind,
})
export function changeRequest(data: Partial<ChangeRequest> = {}): ChangeRequest {
  return {
    id: 35,
    projectId: 7,
    requirementId: 12,
    baseVersion: 2,
    status: 'PENDING',
    before: content(base),
    proposed: { ...content(base), description: '至少提前 20 分钟取消。', kind: 'CONSTRAINT' },
    reason: '模拟缩短时限',
    impact: '补充边界测试',
    decisionReason: null,
    appliedVersion: null,
    sourceMessageId: null,
    sourceQuote: null,
    sourceSessionId: null,
    sourceSequenceNo: null,
    createdAt: time,
    decidedAt: null,
    ...data,
  }
}

interface Options {
  project?: Project
  items?: Requirement[]
  requests?: ChangeRequest[]
  messages?: Map<string, SavedMessage[]>
  intercept?: (route: Route, path: string) => Promise<boolean>
  versions?: (route: Route, path: string) => Promise<boolean>
}

// 工作台用例仅模拟变更相关的 API。沿用项目与访谈用例已有的会话和写入记录。
export async function changeServer(page: Page, options: Options = {}) {
  const items = options.items ?? [{ ...base }]
  const requests = options.requests ?? []
  const api = await requirementServer(page, {
    items,
    project: options.project,
    messages: options.messages,
    handle: options.versions,
    changes: async (route, path) => {
      if (await options.intercept?.(route, path)) return
      const req = route.request()
      const params = new URL(req.url()).searchParams
      const [, id, action] = path.split('/')
      const selected = requests.find((item) => item.id === Number(id))
      if (req.method() === 'GET') {
        if (!id) {
          const status = params.get('status')
          const requirement = Number(params.get('requirementId'))
          const offset = Number(params.get('offset'))
          const limit = Number(params.get('limit'))
          const filtered = requests.filter(
            (row) =>
              (!status || row.status === status) && (!requirement || row.requirementId === requirement),
          )
          await route.fulfill({ json: filtered.slice(offset, offset + limit) })
        } else if (selected) await route.fulfill({ json: selected })
        else
          await route.fulfill({
            status: 404,
            json: { code: 'CHANGE_REQUEST_NOT_FOUND', message: '项目中没有该变更申请' },
          })
        return
      }
      const body = req.postDataJSON()
      const item = items.find((row) => row.id === (selected?.requirementId ?? body.requirementId))
      if (req.method() !== 'POST' || !item) throw Error('未预期的变更写入')
      if (!id) {
        const current = content(item)
        const fields = { ...current, ...body }
        const next = changeRequest({
          id: (requests[0]?.id ?? 34) + 1,
          before: current,
          proposed: content(fields),
          baseVersion: item.version,
          requirementId: item.id,
          reason: body.reason,
          impact: body.impact,
          bookingWindowChange: body.bookingWindowChange,
          ...(body.sourceMessageId
            ? {
                sourceSessionId: 'beta',
                sourceSequenceNo: 4,
                sourceMessageId: body.sourceMessageId,
                sourceQuote: body.sourceQuote,
              }
            : {}),
        })
        requests.unshift(next)
        await route.fulfill({ status: 201, json: next })
      } else if (
        selected &&
        selected.status === 'PENDING' &&
        (action === 'approve' || action === 'reject')
      ) {
        selected.status = action === 'approve' ? 'APPROVED' : 'REJECTED'
        selected.decisionReason = body.reason ?? null
        selected.decidedAt = time
        if (action === 'approve') {
          Object.assign(item, selected.proposed)
          selected.appliedVersion = ++item.version
        }
        await route.fulfill({ json: selected })
      } else throw Error('不应重复审批')
    },
  })
  return { ...api, requests }
}

export function snapshots() {
  return [
    {
      version: 1,
      changeType: 'CREATED',
      reason: null,
      snapshot: { ...base, status: 'DRAFT', version: 1 },
      createdAt: time,
    },
    { version: 2, changeType: 'CONFIRMED', reason: '按原话确认', snapshot: base, createdAt: time },
    {
      version: 3,
      changeType: 'UPDATED',
      reason: '模拟缩短时限',
      snapshot: { ...base, ...changeRequest().proposed, version: 3 },
      createdAt: time,
      changeRequestId: 35,
    },
  ]
}
export async function versionResponses(route: Route, path: string) {
  if (!path.startsWith('/12/changes')) return false
  const versions = snapshots()
  if (path === '/12/changes') await route.fulfill({ json: versions.reverse() })
  else if (path === '/12/changes/compare') {
    const params = new URL(route.request().url()).searchParams
    const fromVersion = Number(params.get('fromVersion')),
      toVersion = Number(params.get('toVersion'))
    const diffs = []
    if (toVersion === 3)
      diffs.push(
        { field: 'description', before: base.description, after: changeRequest().proposed.description },
        { field: 'kind', before: 'PREFERENCE', after: 'CONSTRAINT' },
      )
    if (fromVersion === 1) diffs.push({ field: 'status', before: 'DRAFT', after: 'CONFIRMED' })
    await route.fulfill({ json: { requirementId: 12, fromVersion, toVersion, differences: diffs } })
  } else await route.fulfill({ json: versions[Number(path.split('/').at(-1)) - 1] })
  return true
}
