import { isObject, member } from './api/catalog'
import type { Connection } from './integration'
import { matchesSuite, type Report, type Suite } from './acceptance'

// 旧清单的 DAY_EIGHT 固定为第八天。新清单用 FIRST_OUTSIDE，原始编号在历史和下载中保留。
export const outcomes = { PASSED: '通过', FAILED: '失败', ERROR: '异常' }
type Outcome = keyof typeof outcomes
export const caseIds = [
  'YESTERDAY',
  'PAST_TODAY',
  'NOW',
  'LATER_TODAY',
  'TOMORROW',
  'LAST_EVENING',
  'FIRST_OUTSIDE',
  'BOTH_ACTIONS',
] as const
type WindowCase = (typeof caseIds)[number]
const commonCases = caseIds.filter((key) => key !== 'FIRST_OUTSIDE')
type Results = Record<(typeof commonCases)[number], Outcome>
export type WindowResult = { buildId: string; existingOrders?: Record<string, Outcome> } & (
  | { suiteVersion: '1'; maxDaysAhead?: never; results: Results & { DAY_EIGHT: Outcome } }
  | { suiteVersion: '2'; maxDaysAhead: number; results: Results & { FIRST_OUTSIDE: Outcome } }
)

export function parseWindow(raw: unknown, scenario: string): WindowResult | undefined {
  if (raw == null) return
  if (
    scenario !== 'study-room' ||
    !isObject(raw) ||
    typeof raw.buildId !== 'string' ||
    !/^[a-f0-9]{16}$/.test(raw.buildId) ||
    !isObject(raw.results) ||
    Object.keys(raw.results).length !== caseIds.length
  )
    throw new Error('预约窗口自测记录不完整')
  const base = {} as Results
  for (const key of commonCases) base[key] = member(outcomes, raw.results[key])
  const buildId = raw.buildId
  if (raw.suiteVersion === '1' && raw.maxDaysAhead == null && raw.existingOrders == null)
    return {
      suiteVersion: '1',
      buildId,
      results: { ...base, DAY_EIGHT: member(outcomes, raw.results.DAY_EIGHT) },
    }
  const days = raw.maxDaysAhead
  if (
    raw.suiteVersion !== '2' ||
    typeof days !== 'number' ||
    !Number.isInteger(days) ||
    days < 1 ||
    days > 30
  )
    throw new Error('预约窗口自测版本或上限不符')
  const existingOrders: Record<string, Outcome> = {}
  if (raw.existingOrders != null) {
    if (!isObject(raw.existingOrders) || !Object.keys(raw.existingOrders).length)
      throw new Error('旧单样本记录不完整')
    for (const [day, result] of Object.entries(raw.existingOrders)) {
      if (!/^([1-9]|[12][0-9]|30)$/.test(day)) throw new Error('旧单样本天数不合法')
      existingOrders[day] = member(outcomes, result)
    }
  }
  return {
    suiteVersion: '2',
    buildId,
    maxDaysAhead: days,
    ...(raw.existingOrders == null ? {} : { existingOrders }),
    results: { ...base, FIRST_OUTSIDE: member(outcomes, raw.results.FIRST_OUTSIDE) },
  }
}

export function windowDays(record: WindowResult) {
  return record.maxDaysAhead ?? 7
}
export function outcome(record: WindowResult, key: WindowCase) {
  if (key !== 'FIRST_OUTSIDE') return record.results[key]
  return record.suiteVersion === '1' ? record.results.DAY_EIGHT : record.results.FIRST_OUTSIDE
}

export function exampleDate(days: number) {
  const date = new Date(Date.UTC(2030, 11, 29 + days))
  return (
    (date.getUTCFullYear() === 2030 ? '' : '次年 ') +
    (date.getUTCMonth() + 1) +
    ' 月 ' +
    date.getUTCDate() +
    ' 日'
  )
}
export function windowCases(days: number) {
  return {
    YESTERDAY: ['昨天', '拒绝 12 月 28 日 11:00'],
    PAST_TODAY: ['今天已经过去', '拒绝今天 10:29'],
    NOW: ['正好现在', '允许今天 10:30'],
    LATER_TODAY: ['今天晚些时候', '允许今天 11:00'],
    TOMORROW: ['明天', '允许 12 月 30 日 08:00'],
    LAST_EVENING: [`第 ${days} 天晚间`, `允许${exampleDate(days)} 21:00`],
    FIRST_OUTSIDE: [`第 ${days + 1} 天一早`, `拒绝${exampleDate(days + 1)} 08:00`],
    BOTH_ACTIONS: ['查询与创建', `两个入口都应拒绝第 ${days + 1} 天`],
  } as const
}
export function matchesWindow(a?: WindowResult, b?: WindowResult) {
  if (!a || !b) return a === b
  return (
    a.suiteVersion === b.suiteVersion &&
    a.buildId === b.buildId &&
    a.maxDaysAhead === b.maxDaysAhead &&
    JSON.stringify(a.existingOrders) === JSON.stringify(b.existingOrders) &&
    caseIds.every((key) => outcome(a, key) === outcome(b, key))
  )
}

export function windowPassed(record: WindowResult) {
  return caseIds.filter((key) => outcome(record, key) === 'PASSED').length
}

// 始终依据该项目最近保存的整轮验收。筛选、浏览历史或刷新不会改变练习进度。
export function practiceStep(connection: Connection, suite: Suite, latest?: Report) {
  if (latest?.cleanup.status === 'REVIEW_REQUIRED') return 'cleanup'
  if (!connection.baseUrl) return 'bind'
  if (connection.status !== 'CONNECTED' || !connection.manifest) return 'check'
  const { bookingWindow, applicationVersion } = connection.manifest
  if (!bookingWindow) return 'missing'
  if (suite.bookingWindowRule && windowDays(bookingWindow) !== suite.bookingWindowRule.maxDaysAhead)
    return 'target'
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
