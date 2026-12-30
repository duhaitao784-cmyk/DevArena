import { downloadFile } from './download'
import { differentWindow, windowCase, type BookingWindowRule, type RuleSnapshot } from './bookingRules'
import type { WindowResult } from './practice'
import { filterOptions } from './selectOptions'
import {
  capabilityLabel,
  fitsContract,
  missingCapabilities,
  type Contract,
  type Connection,
} from './integration'

export const runLabels = { PASSED: '通过', FAILED: '失败', BLOCKED: '阻塞' }
export const checkLabels = { ...runLabels, SKIPPED: '跳过' }
export const cleanupLabels = { NOT_NEEDED: '无需清理', VERIFIED: '已清理', REVIEW_REQUIRED: '待复核' }
export const runOptions = filterOptions('全部状态', runLabels)
export const cleanupOptions = filterOptions('全部清理结果', cleanupLabels)
export const deltaLabels = {
  RULE_CHANGED: '验收规则变化',
  FIXED: '已修复',
  REGRESSED: '发生退化',
  NOW_BLOCKED: '本次阻塞',
  NOW_SKIPPED: '本次跳过',
  RESUMED: '恢复检查',
  CODE_CHANGED: '结果码变化',
}
export type RunStatus = keyof typeof runLabels
export type CheckStatus = keyof typeof checkLabels
export type CleanupStatus = keyof typeof cleanupLabels
export interface CaseDefinition {
  id: string
  title: string
  expected: string
}
export interface Suite {
  bookingWindowRule?: BookingWindowRule
  scenarioId: string
  suiteVersion: string
  requiredCapabilities: string[]
  cases: CaseDefinition[]
}
export interface Slot {
  date: string
  startTime: string
  endTime: string
}
export interface Check extends CaseDefinition {
  slot: Slot
  status: CheckStatus
  code: string
  actual: string
  durationMs: number
}
export interface PendingBooking {
  customerId: string
  requestId: string
  reservationId: string | null
  slot: Slot
  code: string
}
export interface Cleanup {
  status: CleanupStatus
  verifiedCancelled: number
  seatCheck: string
  pending: PendingBooking[]
}
export interface RunSummary extends RuleSnapshot {
  runId: string
  projectId: number
  integrationVersion: number
  applicationVersion: string
  scenarioId: string
  scenarioRevision: number
  suiteVersion: string
  startedAt: string
  durationMs: number
  status: RunStatus
  total: number
  passed: number
  failed: number
  blocked: number
  skipped: number
  cleanupStatus: CleanupStatus
}
export interface Report extends Omit<RunSummary, 'cleanupStatus'> {
  bookingWindow?: WindowResult
  seatId: string | null
  slot: Slot
  checks: Check[]
  cleanup: Cleanup
}
export function matchesSuite(report: Report, suite: Suite) {
  return (
    (!suite.bookingWindowRule || !differentWindow(report, suite.bookingWindowRule)) &&
    report.suiteVersion === suite.suiteVersion &&
    report.total === suite.cases.length &&
    suite.cases.every(
      (row, i) =>
        row.id === report.checks[i]?.id &&
        (row.expected === report.checks[i]?.expected ||
          (report.maxDaysAhead === undefined &&
            suite.bookingWindowRule?.ruleChangeId === 0 &&
            windowCase(row.id))) &&
        row.title === report.checks[i]?.title,
    )
  )
}
export interface Difference {
  id: string
  change: keyof typeof deltaLabels
  before: Check
  after: Check
}
export interface Comparison {
  from: RunSummary
  to: RunSummary
  passedDelta: number
  durationDeltaMs: number
  fixed: number
  regressed: number
  unchanged: number
  differences: Difference[]
  cleanupChanged: boolean
}
export function runKey(value: unknown): value is string {
  return (
    typeof value === 'string' &&
    /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value)
  )
}
export function duration(ms: number) {
  return ms < 1000 ? ms + ' ms' : Number((ms / 1000).toFixed(2)) + ' 秒'
}
export function slotText(slot: Slot) {
  return slot.date + ' ' + slot.startTime + ' – ' + slot.endTime
}
export function beforeRun(
  current: Connection | undefined,
  contract: Contract | undefined,
  suite: Suite | undefined,
) {
  if (!current || !contract || !suite) return '请先核对接入信息和验收用例。'
  if (!current.baseUrl) return '先绑定学员应用，再检查连接。'
  if (!current.manifest || current.status !== 'CONNECTED') return '连接检查通过后可开始验收。'
  if (
    !fitsContract(contract, current.manifest) ||
    suite.scenarioId !== contract.scenarioId ||
    suite.requiredCapabilities.some((cap) => !contract.supportedCapabilities.includes(cap))
  )
    return '应用清单与接入协议不符，请核对后重新检查。'
  const missing = missingCapabilities(suite.requiredCapabilities, current.manifest)
  if (missing.length) return '应用还需声明' + missing.map(capabilityLabel).join('、') + '。'
  return undefined
}
export function asSummary(report: Report): RunSummary {
  const { checks: _, seatId: _seat, slot: _slot, bookingWindow: _window, cleanup, ...summary } = report
  return { ...summary, cleanupStatus: cleanup.status }
}
export function sameSummary(a: RunSummary, b: RunSummary) {
  return (
    a.maxDaysAhead === b.maxDaysAhead &&
    a.ruleChangeId === b.ruleChangeId &&
    (Object.keys(a) as (keyof RunSummary)[]).every((key) => a[key] === b[key])
  )
}
export function resultStatus(
  counts: Pick<RunSummary, 'failed' | 'skipped' | 'blocked' | 'cleanupStatus'>,
): RunStatus {
  if (counts.failed) return 'FAILED'
  if (counts.blocked || counts.skipped || counts.cleanupStatus === 'REVIEW_REQUIRED') return 'BLOCKED'
  return 'PASSED'
}
export function downloadReport(report: Report) {
  downloadReceipt('acceptance', report)
}
export function downloadReceipt(prefix: string, report: { runId: string }) {
  downloadFile(
    prefix + '-' + report.runId + '.json',
    JSON.stringify(report, null, 2) + '\n',
    'application/json',
  )
}
