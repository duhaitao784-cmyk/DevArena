import { isObject, member, requiredText } from './catalog'
import { ApiError, request } from './http'
import { matchesWindow, parseWindow } from '../practice'
import { parseRule, parseRuleSnapshot } from '../bookingRules'
import { nonNegative, positive, rows, timestamp, type Project } from './projects'
import { capabilityList } from './integration'
import { validApplicationVersion, type Connection } from '../integration'
import {
  checkLabels,
  runLabels,
  cleanupLabels,
  runKey,
  resultStatus,
  sameSummary,
  matchesSuite,
  asSummary,
  type RunSummary,
  type Check,
  type Cleanup,
  type PendingBooking,
  type Suite,
  type Slot,
  type Report,
  type RunStatus,
  type CleanupStatus,
} from '../acceptance'

function endpoint(project: Project) {
  return '/projects/' + positive(project.id) + '/acceptance'
}
function caseDefinition(raw: unknown) {
  if (!isObject(raw)) throw new Error('用例不完整')
  return {
    id: requiredText(raw.id),
    title: requiredText(raw.title),
    expected: requiredText(raw.expected),
  }
}
export function parseSuite(raw: unknown): Suite {
  if (!isObject(raw) || raw.scenarioId !== 'study-room') throw new Error('验收场景不符')
  const cases = rows(raw.cases, caseDefinition, 'id')
  const requiredCapabilities = capabilityList(raw.requiredCapabilities)
  if (!cases.length || !requiredCapabilities.length) throw new Error('验收用例或必需能力缺失')
  return {
    scenarioId: raw.scenarioId,
    suiteVersion: requiredText(raw.suiteVersion),
    requiredCapabilities,
    cases,
  }
}
export function parsePlan(raw: unknown, projectId: number) {
  if (!isObject(raw) || raw.projectId !== projectId) throw new Error('验收计划与项目不匹配')
  return { ...parseSuite(raw.suite), bookingWindowRule: parseRule(raw.bookingWindowRule) }
}
export async function getSuite(projectId: number, signal: AbortSignal) {
  const url = '/projects/' + positive(projectId) + '/acceptance/plan'
  return (await request({ url, signal }, (raw) => parsePlan(raw, projectId))).data
}
export function slot(raw: unknown): Slot {
  if (!isObject(raw)) throw new Error('缺少验收时段')
  const date = requiredText(raw.date),
    startTime = requiredText(raw.startTime),
    endTime = requiredText(raw.endTime)
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date) || ![startTime, endTime].every((t) => /^\d{2}:\d{2}$/.test(t)))
    throw new Error('验收时段格式错误')
  return { date, startTime, endTime }
}
export function parseCheck(raw: unknown): Check {
  if (!isObject(raw)) throw new Error('验收结果不完整')
  return {
    ...caseDefinition(raw),
    slot: slot(raw.slot),
    status: member(checkLabels, raw.status),
    code: requiredText(raw.code),
    actual: requiredText(raw.actual),
    durationMs: nonNegative(raw.durationMs),
  }
}
function booking(raw: unknown): PendingBooking {
  if (!isObject(raw)) throw new Error('待核对记录不完整')
  return {
    customerId: requiredText(raw.customerId),
    requestId: requiredText(raw.requestId),
    reservationId: raw.reservationId == null ? null : requiredText(raw.reservationId),
    slot: slot(raw.slot),
    code: requiredText(raw.code),
  }
}
export function cleanup(raw: unknown): Cleanup {
  if (!isObject(raw) || !Array.isArray(raw.pending)) throw new Error('缺少清理结果')
  const status = member(cleanupLabels, raw.status),
    seatCheck = requiredText(raw.seatCheck)
  const verifiedCancelled = nonNegative(raw.verifiedCancelled),
    pending = raw.pending.map(booking)
  if (
    (status === 'VERIFIED' && (!verifiedCancelled || seatCheck !== 'AVAILABLE' || pending.length)) ||
    (status === 'NOT_NEEDED' && (verifiedCancelled || seatCheck !== 'NOT_CHECKED' || pending.length))
  )
    throw new Error('清理状态与回执不符')
  return { status, verifiedCancelled, seatCheck, pending }
}
function header(raw: unknown, project: Project) {
  if (
    !isObject(raw) ||
    raw.projectId !== project.id ||
    raw.scenarioId !== project.scenarioId ||
    raw.scenarioRevision !== project.scenarioRevision ||
    !runKey(raw.runId)
  )
    throw new Error('验收项目或编号不匹配')
  const applicationVersion = requiredText(raw.applicationVersion)
  if (!validApplicationVersion(applicationVersion)) throw new Error('应用版本异常')
  const total = positive(raw.total),
    passed = nonNegative(raw.passed),
    failed = nonNegative(raw.failed),
    blocked = nonNegative(raw.blocked),
    skipped = nonNegative(raw.skipped)
  if (total !== passed + failed + blocked + skipped) throw new Error('验收数量不符')
  return {
    projectId: project.id,
    scenarioId: project.scenarioId,
    scenarioRevision: project.scenarioRevision,
    runId: raw.runId,
    ...parseRuleSnapshot(raw),
    integrationVersion: positive(raw.integrationVersion),
    applicationVersion,
    suiteVersion: requiredText(raw.suiteVersion),
    startedAt: timestamp(raw.startedAt),
    durationMs: nonNegative(raw.durationMs),
    status: member(runLabels, raw.status),
    total,
    passed,
    failed,
    blocked,
    skipped,
  }
}
export function parseSummary(raw: unknown, project: Project): RunSummary {
  if (!isObject(raw)) throw new Error('验收摘要不完整')
  const summary = { ...header(raw, project), cleanupStatus: member(cleanupLabels, raw.cleanupStatus) }
  if (resultStatus(summary) !== summary.status) throw new Error('验收结论与摘要不符')
  return summary
}
export function parseReport(raw: unknown, project: Project, expected?: string): Report {
  if (!isObject(raw)) throw new Error('没有验收结果')
  const info = header(raw, project)
  if (expected !== undefined && info.runId !== expected) throw new Error('验收编号不符')
  const checks = rows(raw.checks, parseCheck, 'id')
  const receipt = cleanup(raw.cleanup)
  const counts = { PASSED: 0, FAILED: 0, BLOCKED: 0, SKIPPED: 0 }
  for (const check of checks) counts[check.status]++
  if (
    counts.PASSED !== info.passed ||
    counts.FAILED !== info.failed ||
    counts.BLOCKED !== info.blocked ||
    counts.SKIPPED !== info.skipped ||
    resultStatus({ ...info, cleanupStatus: receipt.status }) !== info.status
  )
    throw new Error('验收结论与逐项结果或清理记录不一致')
  return {
    ...info,
    bookingWindow: parseWindow(raw.bookingWindow, project.scenarioId),
    seatId: raw.seatId == null ? null : requiredText(raw.seatId),
    slot: slot(raw.slot),
    checks,
    cleanup: receipt,
  }
}
export interface RunFilter {
  status?: RunStatus
  cleanupStatus?: CleanupStatus
  applicationVersion?: string
  offset: number
  limit: number
}
export async function listRuns(project: Project, filter: RunFilter, signal: AbortSignal) {
  return (
    await request({ url: endpoint(project) + '/runs', params: filter, signal }, (raw) =>
      rows(
        raw,
        (value) => {
          const entry = parseSummary(value, project)
          if (
            (filter.status && filter.status !== entry.status) ||
            (filter.cleanupStatus && filter.cleanupStatus !== entry.cleanupStatus) ||
            (filter.applicationVersion && entry.applicationVersion !== filter.applicationVersion)
          )
            throw new Error('报告与筛选条件不符')
          return entry
        },
        'runId',
      ),
    )
  ).data
}
export async function getRun(project: Project, id: string, signal: AbortSignal, expected?: RunSummary) {
  if (!runKey(id)) throw new ApiError('INVALID_REQUEST', '验收编号无效，请从历史列表选择。')
  const result = await request({ url: endpoint(project) + '/runs/' + id, signal }, (raw) =>
    parseReport(raw, project, id),
  )
  if (expected && !sameSummary(expected, asSummary(result.data)))
    throw new ApiError('INVALID_RESPONSE', '报告与所选摘要不符，请刷新验收历史。')
  return result.data
}

// 业务调用只发一次。清理可能超过 30 秒。保存失败的回执也要校验并交给操作者留存。
export async function runAcceptance(project: Project, connection: Connection, suite: Suite) {
  if (
    project.status !== 'ACTIVE' ||
    project.id !== connection.projectId ||
    project.scenarioId !== suite.scenarioId ||
    connection.status !== 'CONNECTED' ||
    !connection.manifest ||
    suite.requiredCapabilities.some((c) => !connection.manifest?.capabilities.includes(c))
  )
    throw new ApiError('INVALID_REQUEST', '项目、应用清单或验收用例尚未就绪。', 400)
  const version = positive(connection.version),
    app = connection.manifest.applicationVersion
  function read(raw: unknown) {
    const report = parseReport(raw, project)
    if (
      report.integrationVersion !== version ||
      (suite.bookingWindowRule &&
        (report.ruleChangeId !== suite.bookingWindowRule.ruleChangeId ||
          report.maxDaysAhead !== suite.bookingWindowRule.maxDaysAhead)) ||
      !matchesWindow(report.bookingWindow, connection.manifest?.bookingWindow) ||
      report.applicationVersion !== app ||
      !matchesSuite(report, suite)
    )
      throw new ApiError('INVALID_RESPONSE', '回执与本次接入或验收标准不符，请回查历史。')
    return report
  }
  try {
    const result = await request(
      {
        url: endpoint(project) + '/run',
        method: 'POST',
        data: { version, ruleChangeId: suite.bookingWindowRule?.ruleChangeId },
        timeout: 180_000,
      },
      read,
    )
    return { stored: true, report: result.data }
  } catch (e) {
    if (
      e instanceof ApiError &&
      e.status === 503 &&
      e.code === 'ACCEPTANCE_SAVE_FAILED' &&
      isObject(e.data)
    ) {
      return { stored: false, report: read(e.data.report) }
    }
    throw e
  }
}
