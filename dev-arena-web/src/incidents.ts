import type { Difficulty } from './api/catalog'
import type { Cleanup, CleanupStatus, RunStatus, Slot } from './acceptance'

export type IncidentTarget =
  { incidentId?: string; runId?: string; history?: '1' } | { review: '1'; asOfRunId?: string }
export const preflightLabels = { READY: '条件满足', BLOCKED: '待处理', UNSUPPORTED: '缺少依赖' }
export const reservationLabels = { CONFIRMED: '已确认', CANCELLED: '已取消' }

export interface Topic {
  id: string
  title: string
  difficulty: Difficulty
  symptom: string
  executionEnabled: boolean
}
export interface Catalog {
  scenarioId: string
  scenarioRevision: number
  catalogRevision: number | null
  suiteVersion: string | null
  incidents: Topic[]
}
export interface Readiness {
  id: string
  title: string
  status: keyof typeof preflightLabels
  reason: string
  message: string
  executionEnabled: boolean
  missingCapabilities: string[]
  unpassedCaseIds: string[]
}
export interface Preflight {
  projectId: number
  catalogRevision: number | null
  integrationVersion: number
  latestRunId: string | null
  ready: number
  blocked: number
  unsupported: number
  incidents: Readiness[]
}
export interface Baseline {
  acceptanceRunId: string
  integrationVersion: number
  applicationVersion: string
  scenarioId: string
  scenarioRevision: number
  suiteVersion: string
}
export interface IncidentRun {
  runId: string
  projectId: number
  incidentId: string
  catalogRevision: number
  startedAt: string
  durationMs: number
  status: RunStatus
  code: string
  triggered: boolean
}
export interface IncidentSummary extends IncidentRun {
  acceptanceRunId: string
  integrationVersion: number
  cleanupStatus: CleanupStatus
}
export interface Reservation extends Slot {
  projectId: number
  reservationId: string
  requestId: string
  customerId: string
  seatId: string
  status: keyof typeof reservationLabels
}
export interface Participant {
  customerId: string
  requestId: string
  startedNanos: number | null
  responseNanos: number | null
}
export interface Attempt {
  number: number
  httpStatus: number | null
  code: string
  reservation: Reservation | null
  durationMs: number
  participant?: Participant
}
export interface Race {
  participants: number
  overlapNanos: number | null
  winnerNumber: number | null
}
export interface NotificationEvidence {
  delayMs: number
  receivedNanos: number | null
  confirmedNanos: number | null
  checkedNanos: number | null
  deliveredNanos: number | null
  actualDelayMs: number | null
  receiptId: string | null
  reservationId: string | null
  reservationDuringDelay: Reservation | null
}
export interface IncidentReport extends IncidentRun {
  title: string
  baseline: Baseline
  message: string
  slot: Slot
  seatId: string | null
  customerId: string | null
  requestId: string | null
  plannedAttempts: number
  attempts: Attempt[]
  queriedReservation: Reservation | null
  seatOccupied: boolean | null
  cleanup: Cleanup
  race?: Race
  notification?: NotificationEvidence
}
export interface IncidentFilter {
  incidentId?: string
  status?: RunStatus
  cleanupStatus?: CleanupStatus
  offset: number
  limit: number
}

export function incidentLabel(id: string) {
  switch (id) {
    case 'booking-01':
      return '重复提交'
    case 'booking-02':
      return '并发抢座'
    case 'booking-03':
      return '通知延迟'
    default:
      return id
  }
}

export function nanoTime(value: number | null) {
  if (value === null) return '未记录'
  if (value > 0 && value < 1000) return '< 0.001 ms'
  return Number((value / 1_000_000).toFixed(3)) + ' ms'
}
export function matchesSummary(summary: IncidentSummary, report: IncidentReport) {
  const { acceptanceRunId, integrationVersion, cleanupStatus, ...fields } = summary
  return (
    acceptanceRunId === report.baseline.acceptanceRunId &&
    integrationVersion === report.baseline.integrationVersion &&
    cleanupStatus === report.cleanup.status &&
    (Object.keys(fields) as (keyof IncidentRun)[]).every((key) => fields[key] === report[key])
  )
}
