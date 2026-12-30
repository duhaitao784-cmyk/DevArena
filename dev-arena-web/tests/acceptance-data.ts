import type { Connection, Contract } from '../src/integration'
import type { Project } from '../src/api/projects'
import type { Report, Suite, RunSummary } from '../src/acceptance'
import type { WindowResult } from '../src/practice'

const time = '2026-12-28T02:45:00Z'
export const room: Project = {
  id: 7,
  name: '自习室 · 交付练习',
  scenarioId: 'study-room',
  scenarioRevision: 4,
  status: 'ACTIVE',
  createdAt: time,
  updatedAt: time,
}
export const required = [
  'QUERY_AVAILABLE_SEATS',
  'CREATE_RESERVATION',
  'QUERY_RESERVATION',
  'CANCEL_RESERVATION',
]
export const contract: Contract = {
  scenarioId: 'study-room',
  scenarioRevision: 4,
  protocolVersion: 1,
  manifestPath: '/dev-arena/v1/manifest',
  supportedCapabilities: [...required, 'RESERVATION_NOTIFICATION'],
}
// 用三项代表性检查验证页面跟随服务端套件，不在前端写死用例数量。
export const suite: Suite = {
  scenarioId: 'study-room',
  suiteVersion: '0.5.3',
  requiredCapabilities: required,
  cases: [
    { id: 'CREATE', title: '顾客 A 预约', expected: '新预约返回 201' },
    { id: 'REJECT_OVERLAP', title: '顾客 B 抢座', expected: '部分重叠返回 409 SEAT_CONFLICT' },
    { id: 'RELEASE', title: '核对空位恢复', expected: '座位已释放' },
  ],
}
export function planFor(current = suite, projectId = room.id) {
  return {
    projectId,
    suite: current,
    bookingWindowRule: {
      maxDaysAhead: 7,
      ruleChangeId: 0,
      requirementId: null,
      requirementVersion: null,
    },
  }
}
export function fresh(version = 0): Connection {
  return {
    projectId: room.id,
    version,
    baseUrl: null,
    status: 'UNBOUND',
    errorCode: null,
    message: null,
    checkedAt: null,
    durationMs: null,
    manifest: null,
  }
}
export function connected(version = 2, capabilities = required): Connection {
  return {
    ...fresh(version),
    baseUrl: 'http://127.0.0.1:8081',
    status: 'CONNECTED',
    checkedAt: time,
    durationMs: 12,
    manifest: {
      protocolVersion: 1,
      scenarioId: room.scenarioId,
      scenarioRevision: room.scenarioRevision,
      applicationVersion: '0.3.0+qa',
      status: 'UP',
      capabilities,
    },
  }
}
const slot = { date: '2026-12-29', startTime: '09:00', endTime: '10:00' }
export function receipt(seq = 1): Report {
  const runId = seq.toString().padStart(8, '0') + '-660a-4721-b517-a53f17172ded'
  return {
    runId,
    projectId: room.id,
    scenarioId: room.scenarioId,
    scenarioRevision: room.scenarioRevision,
    integrationVersion: 2,
    applicationVersion: '0.3.0+qa',
    suiteVersion: suite.suiteVersion,
    maxDaysAhead: 7,
    ruleChangeId: 0,
    startedAt: time,
    durationMs: 252,
    status: 'PASSED',
    total: 3,
    passed: 3,
    failed: 0,
    skipped: 0,
    blocked: 0,
    seatId: 'S012',
    slot,
    checks: suite.cases.map((row, i) => ({
      ...row,
      status: 'PASSED',
      slot,
      code: i === 1 ? 'SEAT_CONFLICT' : 'OK',
      actual: ['201 CONFIRMED', '409 SEAT_CONFLICT', 'S012 已可选'][i]!,
      durationMs: i + 6,
    })),
    cleanup: { status: 'VERIFIED', verifiedCancelled: 2, seatCheck: 'AVAILABLE', pending: [] },
  }
}
export function failed(seq = 1) {
  const report = receipt(seq)
  Object.assign(report, { status: 'FAILED', passed: 1, failed: 1, skipped: 1 })
  Object.assign(report.checks[1]!, {
    status: 'FAILED',
    code: 'REQUEST_ID_CONFLICT',
    actual: '409 REQUEST_ID_CONFLICT',
  })
  Object.assign(report.checks[2]!, {
    status: 'SKIPPED',
    code: 'DEPENDENCY_NOT_MET',
    actual: '依赖未完成',
  })
  report.cleanup.verifiedCancelled = 1
  return report
}
export function needsReview(seq = 1) {
  const report = receipt(seq)
  report.status = 'BLOCKED'
  report.cleanup = {
    status: 'REVIEW_REQUIRED',
    verifiedCancelled: 1,
    seatCheck: 'NOT_CHECKED',
    pending: [
      {
        customerId: 'guest-b',
        requestId: 'test-b',
        reservationId: null,
        slot,
        code: 'CANCELLATION_UNCONFIRMED',
      },
    ],
  }
  return report
}
export function summary(report: Report): RunSummary {
  const { checks: _, seatId: _seat, slot: _slot, bookingWindow: _window, cleanup, ...rest } = report
  return { ...rest, cleanupStatus: cleanup.status }
}
export function windowResult(...failures: (keyof WindowResult['results'])[]): WindowResult {
  const results: WindowResult['results'] = {
    YESTERDAY: 'PASSED',
    PAST_TODAY: 'PASSED',
    NOW: 'PASSED',
    LATER_TODAY: 'PASSED',
    TOMORROW: 'PASSED',
    LAST_EVENING: 'PASSED',
    DAY_EIGHT: 'PASSED',
    BOTH_ACTIONS: 'PASSED',
  }
  for (const id of failures) results[id] = 'FAILED'
  return { suiteVersion: '1', buildId: 'aabbccdd00112233', results }
}
export function fixedComparison(first = failed(1), last = receipt(2)) {
  const cleanup = { status: 'VERIFIED', seatCheck: 'AVAILABLE', pendingCodes: [] }
  return {
    from: summary(first),
    to: summary(last),
    passedDelta: 2,
    durationDeltaMs: 0,
    fixed: 1,
    regressed: 0,
    unchanged: 1,
    cleanupChanged: true,
    fromCleanup: { ...cleanup, verifiedCancelled: 1 },
    toCleanup: { ...cleanup, verifiedCancelled: 2 },
    differences: [1, 2].map((i) => ({
      id: first.checks[i]!.id,
      change: i === 1 ? 'FIXED' : 'RESUMED',
      before: first.checks[i],
      after: last.checks[i],
    })),
  }
}
