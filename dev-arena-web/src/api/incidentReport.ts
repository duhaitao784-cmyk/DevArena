import { isObject, member, requiredText, validId } from './catalog'
import { cleanup, slot } from './acceptance'
import { nonNegative, positive, rows, timestamp, type Project } from './projects'
import { cleanupLabels, runKey, runLabels } from '../acceptance'
import { validApplicationVersion } from '../integration'
import {
  reservationLabels,
  type Attempt,
  type Baseline,
  type IncidentReport,
  type IncidentRun,
  type IncidentSummary,
  type NotificationEvidence,
  type Race,
  type Reservation,
} from '../incidents'

export function incidentKey(id: unknown): id is string {
  return typeof id === 'string' && id.length <= 64 && validId(id)
}
export function flag(value: unknown) {
  if (typeof value !== 'boolean') throw new Error('缺少布尔状态')
  return value
}
function optional<T>(raw: unknown, parse: (value: unknown) => T) {
  return raw === null ? null : parse(raw)
}
function header(raw: Record<string, unknown>, project: Project): IncidentRun {
  if (raw.projectId !== project.id || !runKey(raw.runId) || !incidentKey(raw.incidentId))
    throw new Error('演练项目或编号不符')
  const status = member(runLabels, raw.status),
    triggered = flag(raw.triggered)
  if (!triggered && status !== 'BLOCKED') throw new Error('演练状态与触发情况不符')
  return {
    projectId: project.id,
    runId: raw.runId,
    incidentId: raw.incidentId,
    catalogRevision: positive(raw.catalogRevision),
    startedAt: timestamp(raw.startedAt),
    durationMs: nonNegative(raw.durationMs),
    status,
    code: requiredText(raw.code),
    triggered,
  }
}
export function parseIncidentSummary(raw: unknown, project: Project): IncidentSummary {
  if (!isObject(raw) || !runKey(raw.acceptanceRunId)) throw new Error('摘要缺少验收编号')
  const info = header(raw, project),
    cleanupStatus = member(cleanupLabels, raw.cleanupStatus)
  if (info.status === 'PASSED' && cleanupStatus !== 'VERIFIED') throw new Error('未确认清理')
  return {
    ...info,
    acceptanceRunId: raw.acceptanceRunId,
    integrationVersion: positive(raw.integrationVersion),
    cleanupStatus,
  }
}
export function parseBaseline(raw: unknown, project: Project): Baseline {
  if (
    !isObject(raw) ||
    !runKey(raw.acceptanceRunId) ||
    raw.scenarioId !== project.scenarioId ||
    raw.scenarioRevision !== project.scenarioRevision
  )
    throw new Error('演练的验收依据与项目不符')
  const applicationVersion = requiredText(raw.applicationVersion)
  if (!validApplicationVersion(applicationVersion)) throw new Error('应用版本异常')
  return {
    acceptanceRunId: raw.acceptanceRunId,
    integrationVersion: positive(raw.integrationVersion),
    applicationVersion,
    scenarioId: project.scenarioId,
    scenarioRevision: project.scenarioRevision,
    suiteVersion: requiredText(raw.suiteVersion),
  }
}
function reservation(raw: unknown, project: Project): Reservation | null {
  if (raw === null) return null
  if (!isObject(raw) || raw.projectId !== project.id) throw new Error('预约不属于当前项目')
  return {
    projectId: project.id,
    reservationId: requiredText(raw.reservationId),
    requestId: requiredText(raw.requestId),
    customerId: requiredText(raw.customerId),
    seatId: requiredText(raw.seatId),
    ...slot(raw),
    status: member(reservationLabels, raw.status),
  }
}
function attempt(raw: unknown, project: Project): Attempt {
  if (!isObject(raw)) throw new Error('无效的提交记录')
  const httpStatus = optional(raw.httpStatus, positive),
    code = requiredText(raw.code)
  const receipt = reservation(raw.reservation, project)
  if (
    (httpStatus === 201) !== (code === 'CREATED') ||
    (httpStatus === 200) !== (code === 'REPLAYED') ||
    !!receipt !== (httpStatus === 201 || httpStatus === 200) ||
    (httpStatus === 201 && receipt?.status !== 'CONFIRMED') ||
    (httpStatus !== null && (httpStatus < 100 || httpStatus > 599))
  )
    throw new Error('提交结果与预约回执不一致')
  const row: Attempt = {
    number: positive(raw.number),
    httpStatus,
    code,
    reservation: receipt,
    durationMs: nonNegative(raw.durationMs),
  }
  const p = raw.participant
  if (p != null) {
    if (!isObject(p)) throw new Error('缺少并发参与者')
    const startedNanos = optional(p.startedNanos, nonNegative),
      responseNanos = optional(p.responseNanos, nonNegative)
    if (
      responseNanos === null
        ? httpStatus !== null
        : startedNanos === null || responseNanos < startedNanos
    )
      throw new Error('请求时间窗不完整')
    row.participant = {
      customerId: requiredText(p.customerId),
      requestId: requiredText(p.requestId),
      startedNanos,
      responseNanos,
    }
  }
  return row
}
function race(raw: unknown, report: IncidentReport): Race {
  if (!isObject(raw)) throw new Error('并发证据格式错误')
  const participants = positive(raw.participants),
    winnerNumber = optional(raw.winnerNumber, positive),
    overlapNanos = optional(raw.overlapNanos, nonNegative)
  const { attempts, plannedAttempts, triggered } = report
  if (
    participants !== plannedAttempts ||
    participants < 2 ||
    participants > 4 ||
    (attempts.length && attempts.length !== participants) ||
    new Set(attempts.map((a) => a.participant?.customerId)).size !== attempts.length ||
    new Set(attempts.map((a) => a.participant?.requestId)).size !== attempts.length
  )
    throw new Error('参与者与提交记录不一致')
  let latestStart = 0,
    firstResponse = Infinity
  for (const { participant, durationMs, reservation: booking } of attempts) {
    if (!participant) throw new Error('缺少参与者')
    const { startedNanos, responseNanos } = participant
    if (
      Math.floor((responseNanos ?? startedNanos ?? 0) / 1_000_000) > report.durationMs ||
      (startedNanos !== null &&
        responseNanos !== null &&
        Math.floor((responseNanos - startedNanos) / 1_000_000) > durationMs) ||
      (booking &&
        (booking.customerId !== participant.customerId || booking.requestId !== participant.requestId))
    )
      throw new Error('抢座时间窗或预约归属不一致')
    latestStart = Math.max(latestStart, participant.startedNanos ?? 0)
    firstResponse = Math.min(firstResponse, participant.responseNanos ?? Infinity)
  }
  const complete =
    attempts.length === participants && attempts.every((a) => a.participant?.responseNanos != null)
  const winners = attempts.filter((a) => a.httpStatus === 201)
  const winner =
    winners.length === 1 &&
    attempts.every((a) => a.httpStatus === 201 || (a.httpStatus === 409 && a.code === 'SEAT_CONFLICT'))
      ? winners[0]
      : undefined
  if (
    overlapNanos !== (complete ? Math.max(0, firstResponse - latestStart) : null) ||
    triggered !== (!!overlapNanos && attempts.every((a) => a.httpStatus !== null)) ||
    winnerNumber !== (winner?.number ?? null) ||
    report.customerId !== (winner?.participant?.customerId ?? null) ||
    report.requestId !== (winner?.participant?.requestId ?? null)
  )
    throw new Error('抢座结论与参与者回执不一致')
  return { participants, overlapNanos, winnerNumber }
}
function notification(raw: unknown, report: IncidentReport, project: Project): NotificationEvidence {
  if (!isObject(raw) || report.plannedAttempts !== 1) throw new Error('通知演练证据不完整')
  const delayMs = positive(raw.delayMs),
    actualDelayMs = optional(raw.actualDelayMs, nonNegative)
  const receivedNanos = optional(raw.receivedNanos, nonNegative),
    deliveredNanos = optional(raw.deliveredNanos, nonNegative),
    confirmedNanos = optional(raw.confirmedNanos, nonNegative),
    checkedNanos = optional(raw.checkedNanos, nonNegative)
  const receiptId = optional(raw.receiptId, requiredText),
    reservationId = optional(raw.reservationId, requiredText),
    reservationDuringDelay = reservation(raw.reservationDuringDelay, project)
  if (
    (report.attempts[0]?.httpStatus === 201) !== (confirmedNanos !== null) ||
    (receivedNanos !== null && !report.attempts.length) ||
    [receivedNanos, confirmedNanos, checkedNanos, deliveredNanos].some(
      (t) => t !== null && Math.floor(t / 1_000_000) > report.durationMs,
    ) ||
    (checkedNanos !== null &&
      (receivedNanos === null ||
        confirmedNanos === null ||
        checkedNanos < Math.max(receivedNanos, confirmedNanos))) ||
    (deliveredNanos !== null
      ? receivedNanos === null ||
        !receiptId ||
        !reservationId ||
        actualDelayMs !== Math.floor((deliveredNanos - receivedNanos) / 1_000_000)
      : !!receiptId || !!reservationId || actualDelayMs !== null) ||
    !!reservationDuringDelay !==
      (checkedNanos !== null && deliveredNanos !== null && checkedNanos < deliveredNanos) ||
    report.triggered !== (actualDelayMs !== null && actualDelayMs >= delayMs)
  )
    throw new Error('送达时间与延迟记录不一致')
  return {
    delayMs,
    receivedNanos,
    confirmedNanos,
    checkedNanos,
    deliveredNanos,
    actualDelayMs,
    receiptId,
    reservationId,
    reservationDuringDelay,
  }
}

// 只使用当轮的快照。当前目录、应用版本和最新验收不能补全旧报告中缺少的证据。
export function parseIncidentReport(raw: unknown, project: Project, expected?: string): IncidentReport {
  if (!isObject(raw)) throw new Error('缺少演练报告')
  const info = header(raw, project)
  if (expected !== undefined && info.runId !== expected) throw new Error('演练编号不符')
  const attempts = rows(raw.attempts, (a) => attempt(a, project), 'number'),
    plannedAttempts = positive(raw.plannedAttempts)
  if (
    attempts.length > plannedAttempts ||
    attempts.some((a, i) => a.number !== i + 1) ||
    (raw.race != null && raw.notification != null) ||
    (raw.race == null && attempts.some((a) => a.participant))
  )
    throw new Error('演练提交次数或证据类型异常')
  const report: IncidentReport = {
    ...info,
    title: requiredText(raw.title),
    baseline: parseBaseline(raw.baseline, project),
    message: requiredText(raw.message),
    slot: slot(raw.slot),
    seatId: optional(raw.seatId, requiredText),
    customerId: optional(raw.customerId, requiredText),
    requestId: optional(raw.requestId, requiredText),
    plannedAttempts,
    attempts,
    queriedReservation: reservation(raw.queriedReservation, project),
    seatOccupied: optional(raw.seatOccupied, flag),
    cleanup: cleanup(raw.cleanup),
  }
  if (raw.race != null) report.race = race(raw.race, report)
  else if (raw.notification != null)
    report.notification = notification(raw.notification, report, project)
  else if (
    plannedAttempts < 2 ||
    plannedAttempts > 3 ||
    report.triggered !== (attempts[1]?.httpStatus != null)
  )
    throw new Error('重试回执与触发结果不一致')
  if (report.status === 'PASSED') verifyPassed(report)
  return report
}
function verifyPassed(report: IncidentReport) {
  const { attempts, queriedReservation: booking, notification, race, cleanup, slot } = report
  const matches = (item?: Reservation | null) => JSON.stringify(item) === JSON.stringify(booking)
  if (
    report.code !==
      (race ? 'RACE_VERIFIED' : notification ? 'NOTIFICATION_DELAY_VERIFIED' : 'RETRY_VERIFIED') ||
    !booking ||
    booking.status !== 'CONFIRMED' ||
    booking.customerId !== report.customerId ||
    booking.requestId !== report.requestId ||
    booking.seatId !== report.seatId ||
    booking.date !== slot.date ||
    booking.startTime !== slot.startTime ||
    booking.endTime !== slot.endTime ||
    !report.seatOccupied ||
    cleanup.status !== 'VERIFIED' ||
    cleanup.verifiedCancelled !== 1 ||
    attempts.length !== report.plannedAttempts ||
    (race
      ? !race.winnerNumber || !matches(attempts[race.winnerNumber - 1]?.reservation)
      : attempts.some((a, i) => a.httpStatus !== (i ? 200 : 201) || !matches(a.reservation))) ||
    (notification &&
      (!matches(notification.reservationDuringDelay) ||
        notification.reservationId !== booking.reservationId))
  )
    throw new Error('缺少通过演练的完整回执')
}
