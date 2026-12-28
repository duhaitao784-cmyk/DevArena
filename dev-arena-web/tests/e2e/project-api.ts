import type { Page, Route } from '@playwright/test'
import { scenes, serve, success, type Trial } from './api'
import type { Project, SavedMessage } from '../../src/api/projects'

const timestamp = '2026-12-27T03:23:00.000Z'
export function project(change: Partial<Project> = {}): Project {
  return {
    id: 7,
    name: '预约流程访谈',
    scenarioId: 'study-room',
    scenarioRevision: 4,
    status: 'ACTIVE',
    createdAt: timestamp,
    updatedAt: timestamp,
    ...change,
  }
}
export function history(count = 2): SavedMessage[] {
  return Array.from({ length: count }, (_, i) => ({
    id: i + 1,
    sequenceNo: i + 1,
    role: i % 2 ? 'ASSISTANT' : 'USER',
    content: (i % 2 ? '已保存的回答' : '已保存的问题') + String(i + 1),
    createdAt: timestamp,
  }))
}

interface Options {
  rows?: Project[]
  messages?: Map<string, SavedMessage[]>
  stream?: (route: Route, body: Trial) => Promise<void>
  intercept?: (route: Route, url: URL) => boolean | Promise<boolean>
}

// 使用本地状态验证写入后刷新、跨会话访问、服务端筛选与游标分页。
export async function projectServer(page: Page, options: Options = {}) {
  const rows = options.rows ?? [project()]
  const messages = options.messages ?? new Map<string, SavedMessage[]>()
  const writes: Record<string, unknown>[] = []
  const urls: URL[] = []
  const trials = await serve(page, {
    stream:
      options.stream ??
      (async (route, body) => {
        const transcript = messages.get(body.sessionId) ?? []
        const pair = history(transcript.length + 2).slice(-2)
        pair[0]!.content = body.message
        pair[1]!.content = '每天九点开门。'
        messages.set(body.sessionId, [...transcript, ...pair])
        await success(route, body)
      }),
  })

  await page.route(/\/api\/v1\/projects(?:[/?]|$)/, async (route) => {
    const req = route.request()
    const url = new URL(req.url())
    urls.push(url)
    const { searchParams } = url
    const offset = Number(searchParams.get('offset') || 0)
    const limit = Number(searchParams.get('limit') || 50)
    const method = req.method()
    const body = method === 'GET' ? {} : req.postDataJSON()
    if (method !== 'GET') writes.push(body)
    if (await options.intercept?.(route, url)) return
    const [, id, child, sid, leaf] = url.pathname.slice('/api/v1/'.length).split('/')
    if (!id) {
      if (method === 'POST') {
        const scene = scenes.find((item) => item.id === body.scenarioId)!
        const item = project({ id: rows.length + 31, ...body, scenarioRevision: scene.revision })
        rows.unshift(item)
        return route.fulfill({ status: 201, json: item })
      }
      const items = rows.filter(
        (item) =>
          (!searchParams.get('status') || item.status === searchParams.get('status')) &&
          (!searchParams.get('scenarioId') || item.scenarioId === searchParams.get('scenarioId')) &&
          item.name.includes(searchParams.get('q') ?? ''),
      )
      return route.fulfill({ json: items.slice(offset, offset + limit) })
    }
    const item = rows.find((entry) => entry.id === Number(id))
    if (!item)
      return route.fulfill({
        status: 404,
        json: { code: 'PROJECT_NOT_FOUND', message: '训练项目不存在' },
      })
    if (!child) {
      if (method === 'PATCH') Object.assign(item, body)
      return route.fulfill({ json: item })
    }
    if (child !== 'conversations') return route.abort()
    if (!sid) {
      const sessions = [...messages.keys()].reverse().map((sessionId) => ({
        projectId: item.id,
        sessionId,
        title: null,
        createdAt: timestamp,
        updatedAt: timestamp,
      }))
      return route.fulfill({ json: sessions.slice(offset, offset + limit) })
    }
    if (!messages.has(sid) || leaf !== 'messages')
      return route.fulfill({
        status: 404,
        json: { code: 'CONVERSATION_NOT_FOUND', message: '项目中没有该会话' },
      })
    const after = Number(searchParams.get('after') || 0)
    return route.fulfill({
      json: messages
        .get(sid)!
        .filter((row) => row.sequenceNo > after)
        .slice(0, limit),
    })
  })
  return { rows, messages, writes, urls, trials }
}
