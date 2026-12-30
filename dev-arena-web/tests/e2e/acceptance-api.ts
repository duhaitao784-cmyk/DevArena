import type { Page, Route } from '@playwright/test'
import type { Project } from '../../src/api/projects'
import type { Report } from '../../src/acceptance'
import type { Connection } from '../../src/integration'
import { contract, room, connected, fresh, receipt, suite, summary, planFor } from '../acceptance-data'
import { projectServer } from './project-api'
import { coverage } from '../coverage-data'
interface Options {
  project?: Project
  connection?: Connection
  reports?: Report[]
  intercept?: (route: Route, path: string) => Promise<boolean>
}
// 模拟项目接入接口，与已有项目和访谈用例共用路由拦截和写入记录。
export async function acceptanceServer(page: Page, options: Options = {}) {
  const project = options.project ?? room
  const state = { current: options.connection ?? fresh(), reports: options.reports ?? [] }
  const root = '/api/v1/projects/' + project.id
  const api = await projectServer(page, {
    rows: [project],
    intercept: async (route, url) => {
      const path = url.pathname.slice(root.length)
      if (!path.startsWith('/integration') && !path.startsWith('/acceptance')) return false
      if (await options.intercept?.(route, path)) return true
      const req = route.request()
      const method = req.method()
      const body = req.postDataJSON()
      const params = url.searchParams
      const send = async (json: unknown) => {
        await route.fulfill({ json })
        return true
      }
      const current = state.current
      if (path === '/acceptance/plan' && method === 'GET') return send(planFor(suite, project.id))
      if (path === '/acceptance/coverage' && method === 'GET')
        return send(coverage([], state.reports[0]))
      if (path === '/integration' && method === 'GET') return send(current)
      if (
        method !== 'GET' &&
        (method === 'DELETE' ? Number(params.get('version')) : body.version) !== current.version
      ) {
        await route.fulfill({
          status: 409,
          json: { code: 'INTEGRATION_VERSION_CONFLICT', message: '接入信息已更新' },
        })
        return true
      }
      if (path === '/integration' && method === 'PUT') {
        state.current = { ...fresh(current.version + 1), baseUrl: body.baseUrl, status: 'UNCHECKED' }
        return send(state.current)
      }
      if (path === '/integration/check' && method === 'POST') {
        state.current = { ...connected(current.version + 1), baseUrl: current.baseUrl }
        return send(state.current)
      }
      if (path === '/integration' && method === 'DELETE') {
        state.current = fresh(current.version + 1)
        return send(state.current)
      }
      if (path === '/acceptance/run' && method === 'POST') {
        const report = { ...receipt(state.reports.length + 1), integrationVersion: current.version }
        state.reports.unshift(report)
        return send(report)
      }
      if (path === '/acceptance/runs' && method === 'GET') {
        const list = state.reports
          .map(summary)
          .filter(
            (row) =>
              (!params.has('status') || params.get('status') === row.status) &&
              (!params.has('cleanupStatus') || params.get('cleanupStatus') === row.cleanupStatus) &&
              (!params.has('applicationVersion') ||
                params.get('applicationVersion') === row.applicationVersion),
          )
        const start = Number(params.get('offset')),
          limit = Number(params.get('limit'))
        return send(list.slice(start, start + limit))
      }
      if (path.startsWith('/acceptance/runs/') && method === 'GET') {
        const id = path.split('/').at(-1)
        const report = state.reports.find((item) => item.runId === id)
        if (report) return send(report)
        await route.fulfill({
          status: 404,
          json: { code: 'ACCEPTANCE_RUN_NOT_FOUND', message: '项目中没有这次验收' },
        })
        return true
      }
      throw Error('未预期的接入请求 ' + method + ' ' + path)
    },
  })
  const contracts: string[] = []
  await page.route(
    /\/api\/v1\/scenarios\/[^/]+\/(integration-contract|acceptance-cases)$/,
    async (route) => {
      const path = new URL(route.request().url()).pathname.slice('/api/v1'.length)
      contracts.push(path)
      if (await options.intercept?.(route, path)) return
      if (path.endsWith('acceptance-cases')) return route.fulfill({ json: suite })
      const data =
        project.scenarioId === 'study-room'
          ? contract
          : {
              ...contract,
              scenarioId: project.scenarioId,
              scenarioRevision: project.scenarioRevision,
              supportedCapabilities: ['QUERY_MENU'],
            }
      return route.fulfill({ json: data })
    },
  )
  return { ...api, contracts, state }
}
