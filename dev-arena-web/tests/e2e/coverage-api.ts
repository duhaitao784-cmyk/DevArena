import type { Page, Route } from '@playwright/test'
import type { Project } from '../../src/api/projects'
import type { CoverageEntry } from '../../src/coverage'
import type { Report } from '../../src/acceptance'
import { booking, preference, coverage, mapping, assigned } from '../coverage-data'
import { suite, contract, summary, fresh, room, planFor } from '../acceptance-data'
import { draft, requirementServer } from './requirement-api'

interface Options {
  project?: Project
  current?: CoverageEntry[]
  snapshot?: CoverageEntry[]
  run?: Report
  intercept?: (route: Route, path: string) => Promise<boolean>
}
export async function coverageServer(page: Page, options: Options = {}) {
  const project = options.project ?? room
  const state = {
    current: options.current ?? [booking, preference],
    snapshot: options.snapshot,
    run: options.run,
  }
  const requests: string[] = []
  function item(entry: CoverageEntry, historical = false) {
    return draft({
      id: entry.requirementId,
      title: entry.title,
      kind: entry.kind,
      status: 'CONFIRMED',
      version: entry.requirementVersion,
      description: (historical ? '当时约定' : '当前约定') + ' · ' + entry.title,
    })
  }
  const api = await requirementServer(page, {
    project,
    items: state.current.map((r) => item(r)),
    handle: async (route, path) => {
      requests.push('/requirements' + path)
      if (await options.intercept?.(route, '/requirements' + path)) return true
      const match = /^\/(\d+)\/(changes\/(\d+)|acceptance-cases)$/.exec(path)
      if (!match) return false
      const id = Number(match[1])
      if (match[3]) {
        const row = state.snapshot?.find(
          (r) => r.requirementId === id && r.requirementVersion === Number(match[3]),
        )
        if (!row) await route.fulfill({ status: 404, json: { message: '没有对应的版本' } })
        else
          await route.fulfill({
            json: {
              version: row.requirementVersion,
              changeType: 'CONFIRMED',
              snapshot: item(row, true),
              createdAt: project.createdAt,
            },
          })
        return true
      }
      const index = state.current.findIndex((row) => row.requirementId === id)
      const current = state.current[index]!
      if (route.request().method() === 'PUT') {
        const data = route.request().postDataJSON()
        if (
          data.mappingVersion !== current.mappingVersion ||
          data.requirementVersion !== current.requirementVersion ||
          data.suiteVersion !== suite.suiteVersion
        ) {
          await route.fulfill({
            status: 409,
            json: { code: 'MAPPING_VERSION_CONFLICT', message: '关联已更新' },
          })
          return true
        }
        const updated = assigned(data.caseIds, current.mappingVersion + 1)
        if (state.run && updated.caseIds.length) updated.reason = 'MAPPING_CHANGED'
        state.current[index] = {
          ...updated,
          requirementId: id,
          kind: current.kind,
          title: current.title,
          requirementVersion: current.requirementVersion,
        }
      }
      await route.fulfill({ json: mapping(state.current[index]!) })
      return true
    },
  })
  await page.route(
    /\/api\/v1\/(?:scenarios\/[^/]+\/(?:integration-contract|acceptance-cases)|projects\/7\/(?:acceptance|integration)(?:\/|\?|$))/,
    async (route) => {
      const path = new URL(route.request().url()).pathname.replace(/^\/api\/v1(?:\/projects\/7)?/, '')
      requests.push(path)
      if (await options.intercept?.(route, path)) return
      const { run, current, snapshot } = state
      if (route.request().method() !== 'GET') throw Error('未预期的操作 ' + path)
      if (path === '/scenarios/study-room/acceptance-cases') return route.fulfill({ json: suite })
      if (path === '/acceptance/plan') return route.fulfill({ json: planFor() })
      if (path === '/scenarios/study-room/integration-contract') return route.fulfill({ json: contract })
      if (path === '/acceptance/coverage') return route.fulfill({ json: coverage(current, run) })
      if (path === '/integration') return route.fulfill({ json: fresh(3) })
      if (path === '/acceptance/runs') return route.fulfill({ json: run ? [summary(run)] : [] })
      if (run && path === '/acceptance/runs/' + run.runId) return route.fulfill({ json: run })
      if (run && path === '/acceptance/runs/' + run.runId + '/coverage') {
        if (snapshot) return route.fulfill({ json: coverage(snapshot, run) })
        return route.fulfill({
          status: 409,
          json: { code: 'ACCEPTANCE_COVERAGE_UNAVAILABLE', message: '没有需求快照' },
        })
      }
      return route.fulfill({
        status: 404,
        json: { code: 'ACCEPTANCE_RUN_NOT_FOUND', message: '项目没有这轮验收' },
      })
    },
  )
  return { ...api, requests, state }
}
