import type { Page, Route } from '@playwright/test'
import type { Requirement } from '../../src/requirements'
import type { Project, SavedMessage } from '../../src/api/projects'
import { projectServer, project, history } from './project-api'

const stamp = '2026-12-28T01:22:33.000Z'
export function draft(change: Partial<Requirement> = {}): Requirement {
  return {
    id: 12,
    projectId: 7,
    title: '预约时间范围',
    description: '遵照门店营业时间',
    kind: 'CONSTRAINT',
    sourceMessageId: 2,
    sourceSequenceNo: 2,
    sourceSessionId: 'alpha',
    sourceQuote: '已保存的回答2',
    status: 'DRAFT',
    version: 1,
    createdAt: stamp,
    updatedAt: stamp,
    ...change,
  }
}

interface Options {
  project?: Project
  items?: Requirement[]
  messages?: Map<string, SavedMessage[]>
  through?: number
  handle?: (route: Route, path: string) => Promise<boolean>
  changes?: (route: Route, path: string) => Promise<void>
}

// 复用访谈测试的会话、分页和请求记录，只补全需求接口。每个写请求由对应场景明确处理。
export async function requirementServer(page: Page, options: Options = {}) {
  const items = options.items ?? [draft()]
  const messages = options.messages ?? new Map([['alpha', history()]])
  const state = { through: options.through ?? 2 }
  const api = await projectServer(page, {
    rows: [options.project ?? project()],
    messages,
    intercept: async (route, url) => {
      const changes = '/api/v1/projects/7/change-requests'
      if (url.pathname.startsWith(changes)) {
        if (options.changes) await options.changes(route, url.pathname.slice(changes.length))
        else if (url.pathname === changes && route.request().method() === 'GET')
          await route.fulfill({ json: [] })
        else await route.fulfill({ status: 405, json: { message: '未预期的变更请求' } })
        return true
      }
      const root = '/api/v1/projects/7/requirements'
      if (!url.pathname.startsWith(root)) return false
      const path = url.pathname.slice(root.length)
      if (await options.handle?.(route, path)) return true
      const params = url.searchParams
      const sessionId = params.get('sessionId')
      const status = params.get('status')
      const offset = Number(params.get('offset'))
      const limit = Number(params.get('limit'))
      if (route.request().method() !== 'GET') {
        await route.fulfill({ status: 405, json: { message: '未预期的写入' } })
      } else if (path === '/summary') {
        const count = (s: string) => items.filter((item) => item.status === s).length
        await route.fulfill({
          json: {
            projectId: 7,
            batchRounds: 10,
            counts: {
              DRAFT: count('DRAFT'),
              CONFIRMED: count('CONFIRMED'),
              REJECTED: count('REJECTED'),
            },
            session: sessionId
              ? {
                  sessionId,
                  title: '营业规则',
                  latestSequence: messages.get(sessionId)?.length ?? 0,
                  extractedThrough: state.through,
                }
              : null,
          },
        })
      } else if (!path) {
        await route.fulfill({
          json: items.filter((row) => !status || row.status === status).slice(offset, offset + limit),
        })
      } else if (/^\/\d+$/.test(path)) {
        const row = items.find((item) => path === '/' + item.id)
        await route.fulfill({ status: row ? 200 : 404, json: row ?? { message: '需求不存在' } })
      } else {
        await route.fulfill({ status: 404, json: { message: '未预期的接口' } })
      }
      return true
    },
  })
  return { ...api, state, items }
}
