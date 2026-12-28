import { connected, contract, receipt, room } from './acceptance-data'
import type { IncidentReport, IncidentSummary, Readiness, Topic } from '../src/incidents'

const base = receipt(5)
export const connection = connected(2, contract.supportedCapabilities)
export const topics: Topic[] = [
  {
    id: 'booking-01',
    title: '我到底订了几次？',
    difficulty: 'BEGINNER',
    symptom: '顾客在未看到结果时再次提交。',
    executionEnabled: true,
  },
  {
    id: 'booking-02',
    title: '最后一张靠窗座位',
    difficulty: 'INTERMEDIATE',
    symptom: '两位顾客同时想订最后的座位。',
    executionEnabled: true,
  },
  {
    id: 'booking-03',
    title: '预约结果还没到',
    difficulty: 'ADVANCED',
    symptom: '顾客在等待预约确认通知。',
    executionEnabled: true,
  },
]
export function catalog() {
  return {
    scenarioId: room.scenarioId,
    scenarioRevision: room.scenarioRevision,
    catalogRevision: 3,
    suiteVersion: base.suiteVersion,
    executionEnabled: true,
    incidents: structuredClone(topics),
  }
}
export function preflight() {
  const incidents: Readiness[] = topics.map(({ id, title }) => ({
    id,
    title,
    status: 'READY',
    reason: 'PREREQUISITES_MET',
    message: '满足前置条件，尚未执行',
    executionEnabled: true,
    missingCapabilities: [],
    unpassedCaseIds: [],
  }))
  return {
    projectId: room.id,
    scenarioId: room.scenarioId,
    scenarioRevision: room.scenarioRevision,
    catalogRevision: 3,
    integrationVersion: 2,
    latestRunId: base.runId,
    executionEnabled: true,
    total: 3,
    ready: 3,
    blocked: 0,
    unsupported: 0,
    incidents,
  }
}

export function drill(index = 1, seq = index): IncidentReport {
  const topic = topics[index - 1]!
  const b = {
    projectId: room.id,
    reservationId: 'reservation-' + seq,
    customerId: 'guest-one',
    requestId: 'request-one',
    seatId: 'S012',
    ...base.slot,
    status: 'CONFIRMED' as const,
  }
  const row = { number: 1, httpStatus: 201, code: 'CREATED', durationMs: 14, reservation: b }
  const report: IncidentReport = {
    projectId: room.id,
    runId: seq.toString().padStart(8, '0') + '-01af-4e3d-ab10-0ffd61d7c196',
    incidentId: topic.id,
    title: topic.title,
    catalogRevision: 3,
    baseline: {
      scenarioId: room.scenarioId,
      scenarioRevision: room.scenarioRevision,
      acceptanceRunId: base.runId,
      integrationVersion: 2,
      applicationVersion: base.applicationVersion,
      suiteVersion: base.suiteVersion,
    },
    startedAt: base.startedAt,
    durationMs: 144,
    status: 'PASSED',
    triggered: true,
    code: 'RETRY_VERIFIED',
    message: '回执指向同一笔预约',
    slot: base.slot,
    seatId: b.seatId,
    customerId: b.customerId,
    requestId: b.requestId,
    plannedAttempts: 2,
    attempts: [row, { ...row, number: 2, httpStatus: 200, code: 'REPLAYED' }],
    queriedReservation: b,
    seatOccupied: true,
    cleanup: { ...base.cleanup, verifiedCancelled: 1 },
  }
  if (index === 2) {
    report.code = 'RACE_VERIFIED'
    report.message = '只有一人订座成功'
    report.attempts = [
      {
        ...row,
        participant: {
          requestId: b.requestId,
          customerId: b.customerId,
          startedNanos: 0,
          responseNanos: 10_000_000,
        },
      },
      {
        number: 2,
        httpStatus: 409,
        code: 'SEAT_CONFLICT',
        durationMs: 10,
        reservation: null,
        participant: {
          customerId: 'guest-two',
          requestId: 'request-two',
          startedNanos: 4_000_000,
          responseNanos: 12_000_000,
        },
      },
    ]
    report.race = { participants: 2, overlapNanos: 6_000_000, winnerNumber: 1 }
  } else if (index === 3) {
    report.code = 'NOTIFICATION_DELAY_VERIFIED'
    report.message = '送达前已查到预约'
    report.attempts = [row]
    report.plannedAttempts = 1
    report.durationMs = 3240
    report.notification = {
      delayMs: 3000,
      receivedNanos: 19_000_000,
      confirmedNanos: 14_000_000,
      checkedNanos: 45_000_000,
      deliveredNanos: 3_022_000_000,
      actualDelayMs: 3003,
      receiptId: 'delivery-one',
      reservationId: b.reservationId,
      reservationDuringDelay: b,
    }
  }
  return structuredClone(report)
}
export function blocked(seq = 4): IncidentReport {
  const r = drill(2, seq)
  return {
    ...r,
    status: 'BLOCKED',
    code: 'NO_AVAILABLE_SEAT',
    message: '没有可用座位',
    triggered: false,
    seatId: null,
    customerId: null,
    requestId: null,
    queriedReservation: null,
    seatOccupied: null,
    attempts: [],
    race: { participants: 2, winnerNumber: null, overlapNanos: null },
    cleanup: { status: 'NOT_NEEDED', seatCheck: 'NOT_CHECKED', verifiedCancelled: 0, pending: [] },
  }
}
export function duplicate(seq = 5): IncidentReport {
  const r = drill(1, seq)
  const extra = { ...r.queriedReservation!, reservationId: 'unexpected-booking' }
  return {
    ...r,
    status: 'FAILED',
    code: 'DUPLICATE_CREATION',
    message: '重复创建了预约',
    attempts: [r.attempts[0]!, { ...r.attempts[0]!, number: 2, reservation: extra }],
    queriedReservation: null,
    seatOccupied: null,
    cleanup: {
      status: 'REVIEW_REQUIRED',
      seatCheck: 'NOT_AVAILABLE',
      verifiedCancelled: 1,
      pending: [
        {
          requestId: extra.requestId,
          customerId: extra.customerId,
          reservationId: extra.reservationId,
          slot: r.slot,
          code: 'CANCELLATION_UNCONFIRMED',
        },
      ],
    },
  }
}
export function summary(report: IncidentReport): IncidentSummary {
  const {
    projectId,
    runId,
    incidentId,
    catalogRevision,
    baseline,
    startedAt,
    durationMs,
    status,
    code,
    triggered,
    cleanup,
  } = report
  return {
    projectId,
    runId,
    incidentId,
    catalogRevision,
    acceptanceRunId: baseline.acceptanceRunId,
    integrationVersion: baseline.integrationVersion,
    startedAt,
    durationMs,
    status,
    code,
    triggered,
    cleanupStatus: cleanup.status,
  }
}
