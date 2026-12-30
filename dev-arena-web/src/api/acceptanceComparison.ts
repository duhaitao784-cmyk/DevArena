import { isObject, member, requiredText } from './catalog'
import { ApiError, request } from './http'
import { positive, rows, type Project } from './projects'
import { parseCheck, parseSummary } from './acceptance'
import { differentWindow, windowCase } from '../bookingRules'
import {
  asSummary,
  deltaLabels,
  runKey,
  sameSummary,
  type Report,
  type Check,
  type Cleanup,
  type Comparison,
} from '../acceptance'

// 两份报告在选择时已经读到。差异必须属于所选的两轮，不能把另一轮的结果拼接进来。
function checkMatches(receipt: Check, original?: Check) {
  return (
    original &&
    receipt.id === original.id &&
    receipt.title === original.title &&
    receipt.expected === original.expected &&
    receipt.status === original.status &&
    receipt.code === original.code &&
    receipt.actual === original.actual &&
    receipt.durationMs === original.durationMs &&
    receipt.slot.date === original.slot.date &&
    receipt.slot.startTime === original.slot.startTime &&
    receipt.slot.endTime === original.slot.endTime
  )
}
function cleanupResult(raw: unknown, original: Cleanup) {
  const codes = original.pending.map((booking) => booking.code).sort()
  if (
    !isObject(raw) ||
    raw.status !== original.status ||
    raw.seatCheck !== original.seatCheck ||
    raw.verifiedCancelled !== original.verifiedCancelled ||
    !Array.isArray(raw.pendingCodes) ||
    raw.pendingCodes.length !== codes.length ||
    raw.pendingCodes.some((code, i) => code !== codes[i])
  )
    throw new Error('清理对比结果不符')
  return JSON.stringify([original.status, original.seatCheck, original.verifiedCancelled, codes])
}
function classify(before: Check, after: Check, changed: boolean) {
  if (changed && windowCase(before.id)) return 'RULE_CHANGED'
  if (before.status === after.status) return before.code === after.code ? undefined : 'CODE_CHANGED'
  if (after.status === 'SKIPPED') return 'NOW_SKIPPED'
  if (after.status === 'BLOCKED') return 'NOW_BLOCKED'
  if (before.status === 'FAILED' && after.status === 'PASSED') return 'FIXED'
  if (before.status === 'PASSED' && after.status === 'FAILED') return 'REGRESSED'
  return 'RESUMED'
}
export function parseComparison(
  raw: unknown,
  project: Project,
  first: Report,
  last: Report,
): Comparison {
  if (!isObject(raw)) throw new Error('缺少报告对比结果')
  const from = parseSummary(raw.from, project),
    to = parseSummary(raw.to, project)
  if (
    !sameSummary(asSummary(first), from) ||
    !sameSummary(asSummary(last), to) ||
    from.suiteVersion !== to.suiteVersion ||
    from.total !== to.total
  )
    throw new Error('对比来源不匹配')
  const earlier = new Map(first.checks.map((row) => [row.id, row]))
  const later = new Map(last.checks.map((row) => [row.id, row]))
  const changed = differentWindow(from, to)
  const differences = rows(
    raw.differences,
    (value) => {
      if (!isObject(value)) throw new Error('缺少对比项')
      const id = requiredText(value.id),
        change = member(deltaLabels, value.change)
      const before = parseCheck(value.before),
        after = parseCheck(value.after)
      if (
        !checkMatches(before, earlier.get(id)) ||
        !checkMatches(after, later.get(id)) ||
        classify(before, after, changed) !== change
      )
        throw new Error('差异与原报告不匹配')
      return { id, change, before, after }
    },
    'id',
  )
  let unchanged = 0
  for (const previous of first.checks) {
    const next = later.get(previous.id)
    const parameterized =
      windowCase(previous.id) &&
      (changed || (from.maxDaysAhead === undefined) !== (to.maxDaysAhead === undefined))
    if (!next || (!parameterized && next.expected !== previous.expected)) throw new Error('验收标准不同')
    if (!classify(previous, next, changed)) unchanged++
  }
  const fixed = differences.filter((item) => item.change === 'FIXED').length
  const regressed = differences.filter((item) => item.change === 'REGRESSED').length
  const passedDelta = to.passed - from.passed,
    durationDeltaMs = to.durationMs - from.durationMs
  const cleanupChanged =
    cleanupResult(raw.fromCleanup, first.cleanup) !== cleanupResult(raw.toCleanup, last.cleanup)
  if (
    unchanged + differences.length !== from.total ||
    raw.unchanged !== unchanged ||
    raw.fixed !== fixed ||
    raw.regressed !== regressed ||
    raw.passedDelta !== passedDelta ||
    raw.durationDeltaMs !== durationDeltaMs ||
    raw.cleanupChanged !== cleanupChanged
  )
    throw new Error('对比统计不一致')
  return {
    from,
    to,
    fixed,
    regressed,
    unchanged,
    passedDelta,
    durationDeltaMs,
    cleanupChanged,
    differences,
  }
}

export async function compareRuns(project: Project, first: Report, last: Report, signal: AbortSignal) {
  const fromRunId = first.runId,
    toRunId = last.runId
  if (
    !runKey(fromRunId) ||
    !runKey(toRunId) ||
    fromRunId === toRunId ||
    first.projectId !== project.id ||
    last.projectId !== project.id
  )
    throw new ApiError('INVALID_REQUEST', '请选择本项目下两次不同的验收。')
  return (
    await request(
      {
        url: '/projects/' + positive(project.id) + '/acceptance/runs/compare',
        params: { fromRunId, toRunId },
        signal,
      },
      (raw) => parseComparison(raw, project, first, last),
    )
  ).data
}
