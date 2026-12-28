import { describe, expect, it } from 'vitest'
import { parseCatalog, parsePreflight, runIncident } from '../../src/api/incidents'
import { parseIncidentReport, parseIncidentSummary } from '../../src/api/incidentReport'
import { matchesSummary, nanoTime, type IncidentReport } from '../../src/incidents'
import { room } from '../acceptance-data'
import { blocked, catalog, connection, drill, duplicate, preflight, summary } from '../incident-data'

describe('公开题面和预检', () => {
  it('只保留学员可见的字段，允许空目录', () => {
    const menu = catalog()
    const raw = {
      ...menu,
      plan: 'private',
      incidents: menu.incidents.map((t) => ({ ...t, baselineCaseIds: ['private'] })),
    }
    expect(parseCatalog(raw, room).incidents).toEqual(menu.incidents)
    expect(JSON.stringify(parseCatalog(raw, room))).not.toContain('private')
    const empty = {
      ...menu,
      incidents: [],
      executionEnabled: false,
      catalogRevision: null,
      suiteVersion: null,
    }
    expect(parseCatalog(empty, room).incidents).toEqual([])
    expect(
      parsePreflight(
        {
          ...preflight(),
          catalogRevision: null,
          total: 0,
          ready: 0,
          incidents: [],
          latestRunId: null,
          executionEnabled: false,
        },
        room,
        empty,
      ).ready,
    ).toBe(0)
  })
  it('目录和预检按题号匹配，满足业务条件的题目也可能尚未开放执行', () => {
    const menu = catalog(),
      check = preflight()
    menu.incidents[1]!.executionEnabled = false
    check.incidents[1]!.executionEnabled = false
    check.incidents.reverse()
    expect(parsePreflight(check, room, menu).ready).toBe(3)
    check.incidents[1]!.executionEnabled = true
    expect(() => parsePreflight(check, room, menu)).toThrow()
  })
  it('拒绝不同场景、越界题号、重复题号和异常状态', () => {
    const menu = catalog()
    for (const change of [
      { scenarioRevision: room.scenarioRevision + 1 },
      { scenarioId: 'tea-shop' },
      { executionEnabled: false },
      { incidents: [...menu.incidents, menu.incidents[0]] },
      { incidents: [{ ...menu.incidents[0], id: '../run' }] },
      { incidents: [{ ...menu.incidents[0], executionEnabled: 'true' }] },
    ])
      expect(() => parseCatalog({ ...menu, ...change }, room)).toThrow()
  })
  it('拒绝缺少验收、状态冲突和跨项目预检', () => {
    const check = preflight(),
      menu = catalog()
    for (const change of [
      { latestRunId: null },
      { latestRunId: 'invalid' },
      { projectId: 8 },
      { catalogRevision: 9 },
      { total: 2 },
      { blocked: 1 },
      { ready: 2 },
      { unsupported: 1 },
      { integrationVersion: 0 },
      { executionEnabled: false },
    ])
      expect(() => parsePreflight({ ...check, ...change }, room, menu)).toThrow()
    for (const change of [
      { status: 'BLOCKED' },
      { title: '另一题' },
      { id: 'unlisted' },
      { missingCapabilities: ['RESERVATION_NOTIFICATION'] },
      { reason: 'PROJECT_ARCHIVED' },
      { unpassedCaseIds: ['CREATE'] },
    ]) {
      const other = preflight()
      Object.assign(other.incidents[0]!, change)
      expect(() => parsePreflight(other, room, menu)).toThrow()
    }
  })
  it('归档、错题、不可执行或接入版本不符时在发送前中止', async () => {
    const check = preflight(),
      menu = catalog(),
      snapshot = { check, connection }
    const calls = [
      runIncident({ ...room, status: 'ARCHIVED' }, menu, snapshot, 'booking-01'),
      runIncident(room, menu, snapshot, 'unknown'),
      runIncident(room, menu, { check, connection: { ...connection, version: 3 } }, 'booking-01'),
      runIncident(room, menu, { connection, check: { ...check, latestRunId: null } }, 'booking-01'),
    ]
    check.incidents[0]!.executionEnabled = false
    calls.push(runIncident(room, menu, snapshot, 'booking-01'))
    await Promise.all(
      calls.map((call) => expect(call).rejects.toMatchObject({ code: 'INVALID_REQUEST' })),
    )
  })
})

describe('演练历史只读证据', () => {
  it.each([drill(1), drill(2), drill(3), blocked(), duplicate()])('还原 $code 与摘要', (r) => {
    const parsed = parseIncidentReport({ ...r, plan: {}, callbackToken: 'secret' }, room, r.runId)
    expect(parsed).toEqual(r)
    const item = parseIncidentSummary(summary(r), room)
    expect(matchesSummary(item, parsed)).toBe(true)
    expect(matchesSummary({ ...item, integrationVersion: 9 }, parsed)).toBe(false)
    expect(matchesSummary({ ...item, code: 'OTHER' }, parsed)).toBe(false)
    expect(matchesSummary({ ...item, acceptanceRunId: drill().runId }, parsed)).toBe(false)
  })
  it('不能用本轮题面补齐另一项目、验收版本或演练编号', () => {
    const r = drill()
    expect(() => parseIncidentReport(r, { ...room, id: 8 })).toThrow()
    expect(() => parseIncidentReport(r, { ...room, scenarioRevision: 6 })).toThrow()
    expect(() => parseIncidentReport(r, room, drill(2).runId)).toThrow()
    expect(() =>
      parseIncidentSummary({ ...summary(r), cleanupStatus: 'REVIEW_REQUIRED' }, room),
    ).toThrow()
    expect(() => parseIncidentSummary({ ...summary(r), triggered: false }, room)).toThrow()
    expect(() =>
      parseIncidentReport({ ...r, baseline: { ...r.baseline, acceptanceRunId: 'bad' } }, room),
    ).toThrow()
  })
  it('写入未确认时不补 HTTP 成功、预约或占座结论', () => {
    const r = drill()
    r.status = 'BLOCKED'
    r.code = 'APPLICATION_TIMEOUT'
    r.triggered = false
    r.attempts = [
      { number: 1, httpStatus: null, reservation: null, code: 'APPLICATION_TIMEOUT', durationMs: 1500 },
    ]
    r.queriedReservation = null
    r.seatOccupied = null
    r.cleanup = duplicate().cleanup
    expect(parseIncidentReport(r, room).attempts[0]?.httpStatus).toBeNull()
  })
  it('未重叠、时间证据缺失、正数时长分别显示', () => {
    const r = drill(2)
    r.status = 'BLOCKED'
    r.triggered = false
    r.code = 'NO_OVERLAP'
    r.attempts[1]!.participant!.startedNanos = 11_000_000
    r.race!.overlapNanos = 0
    expect(parseIncidentReport(r, room).race?.overlapNanos).toBe(0)
    expect(nanoTime(0)).toBe('0 ms')
    expect(nanoTime(null)).toBe('未记录')
    expect(nanoTime(100)).toBe('< 0.001 ms')
    expect(nanoTime(2_100_000)).toBe('2.1 ms')
  })
  it('通知未送达时，保留已确认的预约和缺失的回执', () => {
    const r = drill(3)
    r.status = 'BLOCKED'
    r.code = 'NOTIFICATION_NOT_DELIVERED'
    r.triggered = false
    Object.assign(r.notification!, {
      receiptId: null,
      reservationId: null,
      actualDelayMs: null,
      reservationDuringDelay: null,
      deliveredNanos: null,
    })
    expect(parseIncidentReport(r, room).notification?.actualDelayMs).toBeNull()
  })
  const changes: [string, number, (r: IncidentReport) => void][] = [
    ['结论与结果码不符', 1, (r) => (r.code = 'DUPLICATE_CREATION')],
    ['通知时间超出本轮', 3, (r) => (r.durationMs = 2000)],
    ['窗口长于提交耗时', 2, (r) => (r.attempts[0]!.durationMs = 1)],
    ['缺少第二次提交', 1, (r) => r.attempts.pop()],
    ['序号重复', 1, (r) => (r.attempts[1]!.number = 1)],
    [
      '重试预约不同',
      1,
      (r) => (r.attempts[1]!.reservation = { ...r.queriedReservation!, reservationId: 'different' }),
    ],
    ['回执与状态码冲突', 1, (r) => (r.attempts[0]!.httpStatus = null)],
    ['预约属于另一项目', 1, (r) => (r.queriedReservation!.projectId = 42)],
    ['清理状态错误', 1, (r) => (r.cleanup.seatCheck = 'NOT_AVAILABLE')],
    ['座位未占用', 1, (r) => (r.seatOccupied = false)],
    ['重复顾客', 2, (r) => (r.attempts[1]!.participant!.customerId = r.customerId!)],
    ['倒置时间窗', 2, (r) => (r.attempts[1]!.participant!.responseNanos = 1)],
    ['无重叠证据', 2, (r) => (r.race!.overlapNanos = null)],
    ['重叠时长冲突', 2, (r) => (r.race!.overlapNanos = 3)],
    ['胜者错误', 2, (r) => (r.race!.winnerNumber = 2)],
    ['证据混合', 2, (r) => (r.notification = drill(3).notification)],
    ['通知回执缺失', 3, (r) => (r.notification!.receiptId = null)],
    ['延迟过短', 3, (r) => (r.notification!.delayMs = 4000)],
    ['实测延迟不符', 3, (r) => (r.notification!.actualDelayMs = 3100)],
    ['送达前没有查到预约', 3, (r) => (r.notification!.reservationDuringDelay = null)],
    ['通知预约错误', 3, (r) => (r.notification!.reservationId = 'different')],
  ]
  it.each(changes)('拒绝证据不完整的通过结果 · %s', (_, index, change) => {
    const r = drill(index)
    change(r)
    expect(() => parseIncidentReport(r, room)).toThrow()
  })
})
