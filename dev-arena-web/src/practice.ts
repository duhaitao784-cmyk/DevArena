import { isObject, member } from './api/catalog'
import type { Connection } from './integration'
import { matchesSuite, type Report, type Suite } from './acceptance'

// 展示文案由工作台控制。清单只携带编译标识和固定的枚举值。
export const windowCases = {
  YESTERDAY: ['昨天', '拒绝 12 月 28 日 11:00'],
  PAST_TODAY: ['今天已经过去', '拒绝今天 10:29'],
  NOW: ['正好现在', '允许今天 10:30'],
  LATER_TODAY: ['今天晚些时候', '允许今天 11:00'],
  TOMORROW: ['明天', '允许 12 月 30 日 08:00'],
  LAST_EVENING: ['跨年后的第 7 天', '允许次年 1 月 5 日 21:00'],
  DAY_EIGHT: ['第 8 天一早', '拒绝次年 1 月 6 日 08:00'],
  BOTH_ACTIONS: ['查询与创建', '两个入口都应拒绝第 8 天'],
} as const
export const outcomes = { PASSED: '通过', FAILED: '失败', ERROR: '异常' }
type WindowCase = keyof typeof windowCases
export const caseIds = Object.keys(windowCases) as WindowCase[]
export interface WindowResult {
  suiteVersion: '1'
  buildId: string
  results: Record<WindowCase, keyof typeof outcomes>
}

export function parseWindow(raw: unknown, scenario: string): WindowResult | undefined {
  if (raw == null) return
  if (
    scenario !== 'study-room' ||
    !isObject(raw) ||
    raw.suiteVersion !== '1' ||
    typeof raw.buildId !== 'string' ||
    !/^[a-f0-9]{16}$/.test(raw.buildId) ||
    !isObject(raw.results) ||
    Object.keys(raw.results).length !== caseIds.length
  )
    throw new Error('预约窗口自测记录不完整')
  const results = {} as WindowResult['results']
  for (const key of caseIds) results[key] = member(outcomes, raw.results[key])
  return { suiteVersion: '1', buildId: raw.buildId, results }
}

export function matchesWindow(a?: WindowResult, b?: WindowResult) {
  if (!a || !b) return a === b
  return (
    a.suiteVersion === b.suiteVersion &&
    a.buildId === b.buildId &&
    caseIds.every((key) => a.results[key] === b.results[key])
  )
}

export function windowPassed(record: WindowResult) {
  return caseIds.filter((key) => record.results[key] === 'PASSED').length
}

// 始终依据该项目最近保存的整轮验收。筛选、浏览历史或刷新不会改变练习进度。
export function practiceStep(connection: Connection, suite: Suite, latest?: Report) {
  if (latest?.cleanup.status === 'REVIEW_REQUIRED') return 'cleanup'
  if (!connection.baseUrl) return 'bind'
  if (connection.status !== 'CONNECTED' || !connection.manifest) return 'check'
  const { bookingWindow, applicationVersion } = connection.manifest
  if (!bookingWindow) return 'missing'
  if (!latest) return 'run'
  if (
    latest.projectId !== connection.projectId ||
    latest.integrationVersion !== connection.version ||
    latest.applicationVersion !== applicationVersion ||
    !matchesWindow(bookingWindow, latest.bookingWindow) ||
    !matchesSuite(latest, suite)
  )
    return 'retest'
  if (latest.checks.some((c) => c.code === 'INTEGRATION_RECHECK_REQUIRED')) return 'check'
  if (latest.status === 'BLOCKED') return 'blocked'
  if (windowPassed(bookingWindow) !== caseIds.length) return 'repair'
  if (latest.status !== 'PASSED') return 'business'
  if (latest.cleanup.status !== 'VERIFIED') return 'cleanup'
  return 'done'
}
