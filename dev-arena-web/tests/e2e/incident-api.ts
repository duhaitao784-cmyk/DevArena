import type { Page, Route } from '@playwright/test'
import type { IncidentReport } from '../../src/incidents'
import type { Project } from '../../src/api/projects'
import { catalog, connection, drill, preflight, summary } from '../incident-data'
import { receipt, room } from '../acceptance-data'
import { acceptanceServer } from './acceptance-api'

export async function incidentServer(
  page: Page,
  options: {
    project?: Project
    history?: IncidentReport[]
    intercept?: (route: Route, path: string) => Promise<boolean>
  } = {},
) {
  const project = options.project ?? { ...room }
  const api = await acceptanceServer(page, { project, connection, reports: [receipt(5), receipt(4)] })
  const state = { check: preflight(), menu: catalog(), reports: options.history ?? [] }
  const urls: URL[] = [],
    posts: { path: string; body: unknown }[] = []
  await page.route(/\/api\/v1\/(?:projects|scenarios)\/[^/]+\/incidents(?:[/?]|$)/, async (route) => {
    const req = route.request(),
      url = new URL(req.url()),
      params = url.searchParams
    const path = url.pathname.replace(/^\/api\/v1\/(projects|scenarios)\/[^/]+\/incidents/, '')
    urls.push(url)
    if (req.method() !== 'GET') posts.push({ path, body: req.postDataJSON() })
    if (await options.intercept?.(route, path)) return
    if (path === '') return route.fulfill({ json: state.menu })
    if (path === '/preflight') return route.fulfill({ json: state.check })
    if (path === '/runs') {
      const offset = Number(params.get('offset')),
        limit = Number(params.get('limit'))
      const filtered = state.reports
        .map(summary)
        .filter((row) =>
          (['status', 'cleanupStatus', 'incidentId'] as const).every(
            (key) => !params.has(key) || row[key] === params.get(key),
          ),
        )
      return route.fulfill({ json: filtered.slice(offset, offset + limit) })
    }
    if (path.startsWith('/runs/')) {
      const row = state.reports.find((item) => path === '/runs/' + item.runId)
      return row
        ? route.fulfill({ json: row })
        : route.fulfill({
            status: 404,
            json: { code: 'INCIDENT_RUN_NOT_FOUND', message: '项目中没有这次演练' },
          })
    }
    const index = state.menu.incidents.findIndex((t) => path.split('/')[1] === t.id)
    const topic = state.menu.incidents[index]
    if (!topic) throw Error('未预期的题号 ' + path)
    if (path === '/' + topic.id + '/run' && req.method() === 'POST') {
      const report = drill(index + 1, 100 + state.reports.length)
      state.reports.unshift(report)
      return route.fulfill({ json: report })
    }
    if (path === '/' + topic.id) {
      const { scenarioId, scenarioRevision, catalogRevision } = state.menu
      const { id, executionEnabled, ...brief } = topic
      return route.fulfill({
        json: {
          id,
          executionEnabled,
          scenarioId,
          scenarioRevision,
          catalogRevision,
          brief: { ...brief, task: '核对题目 ' + id + ' 的公开要求', plan: 'hidden-plan' },
        },
      })
    }
    throw Error('未预期的请求 ' + path)
  })
  return { api, state, urls, posts }
}
