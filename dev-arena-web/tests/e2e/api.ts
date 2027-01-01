import type { Page, Route } from '@playwright/test'
import type { Scenario } from '../../src/api/catalog'

export const scenes: Scenario[] = [
  {
    id: 'study-room',
    revision: 4,
    brief: {
      name: '线上自习室',
      difficulty: 'BEGINNER',
      summary: '自习室在线预约',
      task: '核对开放时间',
    },
  },
  {
    id: 'tea-shop',
    revision: 5,
    brief: {
      name: '茶饮店点单',
      difficulty: 'INTERMEDIATE',
      summary: '到店后快速自提',
      task: '确认流程',
    },
  },
]

export interface Trial {
  firstTurnOnly?: boolean
  projectId?: number
  sessionId: string
  scenarioId: string
  message: string
}

interface Server {
  online?: boolean
  items?: Scenario[]
  stream?: (route: Route, body: Trial) => Promise<void>
}

// 所有 API 请求由测试拦截。浏览器用例不访问开发数据库或真实模型。
export async function serve(page: Page, server: Server = {}) {
  const trials: Trial[] = []
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.slice('/api/v1'.length)
    if (server.online === false) return route.abort('failed')
    const items = server.items ?? scenes
    if (path === '/scenarios') return route.fulfill({ json: items })
    if (path.startsWith('/scenarios/')) {
      const scene = items.find((item) => item.id === path.split('/')[2])
      if (scene) return route.fulfill({ json: scene })
      return route.fulfill({ status: 404, json: { code: 'SCENARIO_NOT_FOUND', message: '场景不存在' } })
    }
    if (path === '/agents')
      return route.fulfill({
        json: [
          {
            id: 'client',
            name: 'AI 甲方',
            objective: '回答业务问题',
            capabilities: ['CHAT', 'STREAM_CHAT', 'REVIEW_DELIVERY'],
          },
          {
            id: 'requirement-analyst',
            name: '需求分析员',
            objective: '提取草稿',
            capabilities: ['EXTRACT_REQUIREMENTS'],
          },
        ],
      })
    if (path === '/chat/stream' && request.method() === 'POST') {
      const body = request.postDataJSON() as Trial
      trials.push(body)
      if (server.stream) return server.stream(route, body)
      return success(route, body)
    }
    return route.abort()
  })
  return trials
}

export function success(route: Route, body: Trial) {
  const projectId = body.projectId ?? 7
  const send = (name: string, content: string) =>
    'event:' +
    name +
    '\ndata:' +
    JSON.stringify({ sessionId: body.sessionId, scenarioId: body.scenarioId, projectId, content }) +
    '\n\n'
  return route.fulfill({
    contentType: 'text/event-stream',
    headers: {
      'X-Session-Id': body.sessionId,
      'X-Project-Id': String(projectId),
      'X-Execution-Id': 'trace-a',
    },
    body: send('delta', '每天') + send('delta', '九点开门。') + send('done', ''),
  })
}
