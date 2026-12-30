import { describe, expect, it } from 'vitest'
import { asSummary, type Report } from '../../src/acceptance'
import { parseReport } from '../../src/api/acceptance'
import { parseConnection } from '../../src/api/integration'
import {
  matchesWindow,
  parseWindow,
  practiceStep,
  windowPassed,
  type WindowResult,
} from '../../src/practice'
import {
  connected,
  failed,
  fresh,
  needsReview,
  receipt,
  room,
  suite,
  windowResult as result,
} from '../acceptance-data'

function checked(bookingWindow: WindowResult) {
  const current = connected()
  return parseConnection({ ...current, manifest: { ...current.manifest, bookingWindow } }, room)
}
const partial = result('YESTERDAY', 'PAST_TODAY')
const all = result()

describe('Java 自测快照', () => {
  it('旧清单和历史继续可读，不从当前应用补写旧成绩', () => {
    expect(parseWindow(undefined, 'study-room')).toBeUndefined()
    expect(parseReport(receipt(), room).bookingWindow).toBeUndefined()
    expect(parseConnection(connected(), room).manifest?.bookingWindow).toBeUndefined()
    expect(matchesWindow()).toBe(true)
    expect(matchesWindow(all)).toBe(false)
  })
  it('快照与当轮报告一起保留，列表不携带自测详情', () => {
    const report = parseReport({ ...receipt(), bookingWindow: partial }, room)
    expect(report.bookingWindow).toEqual(partial)
    expect(asSummary(report)).not.toHaveProperty('bookingWindow')
    const snapshot = checked(partial).manifest?.bookingWindow
    expect(matchesWindow(snapshot, report.bookingWindow)).toBe(true)
    expect(matchesWindow(all, snapshot)).toBe(false)
    expect(windowPassed(partial)).toBe(6)
  })
  it('异常不能算作通过，未校验的文字不进入结果', () => {
    const test = result()
    test.results.NOW = 'ERROR'
    expect(windowPassed(parseWindow({ ...test, extra: 'example' }, 'study-room')!)).toBe(7)
    expect(parseWindow({ ...test, extra: 'example' }, 'study-room')).not.toHaveProperty('extra')
  })
  it.each([
    { suiteVersion: '2' },
    { buildId: '<not-an-id>' },
    { results: null },
    { results: { NOW: 'PASSED' } },
    { results: { ...all.results, EXTRA: 'PASSED' } },
    { results: { ...all.results, NOW: 'toString' } },
    { results: { ...all.results, NOW: 'OK' } },
  ])('拒绝无效记录 %o', (patch) => {
    const bookingWindow = { ...all, ...patch }
    expect(() => parseReport({ ...receipt(), bookingWindow }, room)).toThrow()
    expect(() =>
      parseConnection({ ...connected(), manifest: { ...connected().manifest, bookingWindow } }, room),
    ).toThrow()
  })
  it('只用于自习室场景', () => {
    expect(() => parseWindow(all, 'tea-shop')).toThrow()
  })
})

describe('练习完成条件', () => {
  const app = checked(all)
  const report = { ...receipt(), bookingWindow: all }
  it('依次引导绑定、检查、首次验收，不给未提供自测的应用记满分', () => {
    expect(practiceStep(fresh(), suite)).toBe('bind')
    expect(practiceStep({ ...fresh(1), baseUrl: app.baseUrl, status: 'UNCHECKED' }, suite)).toBe('check')
    expect(practiceStep(connected(), suite, receipt())).toBe('missing')
    expect(practiceStep(app, suite)).toBe('run')
  })
  it('仅当同一轮两组检查全部通过并确认清理时完成', () => {
    expect(practiceStep(app, suite, report)).toBe('done')
    expect(practiceStep(checked(partial), suite, { ...receipt(), bookingWindow: partial })).toBe(
      'repair',
    )
    expect(practiceStep(app, suite, { ...failed(), bookingWindow: all })).toBe('business')
    expect(practiceStep(app, suite, needsReview())).toBe('cleanup')
    expect(
      practiceStep(app, suite, { ...report, cleanup: { ...report.cleanup, status: 'NOT_NEEDED' } }),
    ).toBe('cleanup')
  })
  it('应用变化或阻塞时提示检查，不沿用旧成绩', () => {
    const blocked: Report = { ...report, status: 'BLOCKED', checks: structuredClone(report.checks) }
    expect(practiceStep(app, suite, blocked)).toBe('blocked')
    blocked.checks[0]!.code = 'INTEGRATION_RECHECK_REQUIRED'
    expect(practiceStep(app, suite, blocked)).toBe('check')
  })
  it.each([
    { projectId: 8 },
    { integrationVersion: 1 },
    { applicationVersion: '0.2' },
    { suiteVersion: 'old' },
    { bookingWindow: undefined },
    { bookingWindow: partial },
    { bookingWindow: { ...all, buildId: 'aabbccdd00112234' } },
  ])('快照过期或不匹配时需要重新验收 %o', (patch) => {
    expect(practiceStep(app, suite, { ...report, ...patch })).toBe('retest')
  })
})
