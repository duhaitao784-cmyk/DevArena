import { describe, expect, it } from 'vitest'
import { asSummary, matchesSuite, sameSummary } from '../../src/acceptance'
import { parsePlan, parseReport } from '../../src/api/acceptance'
import { parseComparison } from '../../src/api/acceptanceComparison'
import {
  differentWindow,
  parseRuleChange,
  sameRuleChange,
  windowDescription,
} from '../../src/bookingRules'
import { exampleDate, matchesWindow, parseWindow, practiceStep, windowPassed } from '../../src/practice'
import { connected, planFor, receipt, room, suite, windowResult } from '../acceptance-data'

const rule = { maxDaysAhead: 10, ruleChangeId: 32, requirementId: 9, requirementVersion: 3 }
const changed = { ...suite, bookingWindowRule: rule }
const original = planFor()
const { DAY_EIGHT, ...common } = (
  windowResult() as Extract<ReturnType<typeof windowResult>, { suiteVersion: '1' }>
).results
const selfTest = {
  suiteVersion: '2',
  maxDaysAhead: 10,
  buildId: 'aaaabbbbccccdddd',
  results: { ...common, FIRST_OUTSIDE: DAY_EIGHT },
}

describe('项目预约上限', () => {
  it('按来源隔离默认值、获批新值和恢复原值，不把其他项目的计划拿来验收', () => {
    expect(parsePlan(original, room.id).bookingWindowRule.ruleChangeId).toBe(0)
    expect(parsePlan({ ...original, bookingWindowRule: rule }, room.id)).toEqual(changed)
    expect(() => parsePlan(original, room.id + 1)).toThrow()
    expect(() =>
      parsePlan({ ...original, bookingWindowRule: { ...rule, requirementId: null } }, room.id),
    ).toThrow()
    expect(() =>
      parsePlan({ ...original, bookingWindowRule: { ...rule, ruleChangeId: 0 } }, room.id),
    ).toThrow()
    expect(differentWindow({}, { maxDaysAhead: 7, ruleChangeId: 0 })).toBe(false)
    expect(differentWindow({}, { maxDaysAhead: 7, ruleChangeId: 34 })).toBe(true)
    expect(matchesSuite(receipt(), { ...suite, bookingWindowRule: { ...rule, maxDaysAhead: 7 } })).toBe(
      false,
    )
  })
  it('只接受完整的旧值、新值、来源组合，回查时也核对它们', () => {
    const change = { baseChangeId: 0, fromDays: 7, toDays: 10 }
    expect(parseRuleChange(change)).toEqual(change)
    expect(windowDescription(10)).toContain('第 10 天')
    expect(sameRuleChange(change, { ...change, toDays: 11 })).toBe(false)
    expect(sameRuleChange(change, { ...change, baseChangeId: 4 })).toBe(false)
    expect(sameRuleChange(change, undefined)).toBe(false)
    for (const toDays of [7, 0, -1, 31, 1.5, '10', undefined, null])
      expect(() => parseRuleChange({ ...change, toDays })).toThrow()
    for (const toDays of [1, 30]) expect(parseRuleChange({ ...change, toDays }).toDays).toBe(toDays)
  })
  it('旧报告不回填天数，缺少来源或报告与摘要错配时拒绝采用', () => {
    const old = { ...receipt(), maxDaysAhead: undefined, ruleChangeId: undefined }
    expect(parseReport(old, room)).not.toHaveProperty('maxDaysAhead')
    expect(() => parseReport({ ...old, maxDaysAhead: 10 }, room)).toThrow()
    expect(() => parseReport({ ...old, ruleChangeId: 32 }, room)).toThrow()
    expect(sameSummary(asSummary(old), asSummary(receipt()))).toBe(false)
    expect(sameSummary(asSummary(receipt()), { ...asSummary(receipt()), ruleChangeId: 44 })).toBe(false)
  })
  it('只把两个随规则变化的检查归入规则变化，其他检查照常判定', () => {
    const first = receipt(),
      last = { ...receipt(2), maxDaysAhead: 10, ruleChangeId: 32 }
    for (const [i, id] of ['LAST_BOOKABLE_DAY', 'OUTSIDE_WINDOW'].entries()) {
      Object.assign(first.checks[i]!, { id, expected: '第 ' + (7 + i) + ' 天' })
      Object.assign(last.checks[i]!, { id, expected: '第 ' + (10 + i) + ' 天' })
    }
    Object.assign(last.checks[0]!, { status: 'FAILED', code: 'OUTSIDE_BOOKING_WINDOW' })
    Object.assign(last, { status: 'FAILED', passed: 2, failed: 1 })
    const cleanup = {
      status: 'VERIFIED',
      seatCheck: 'AVAILABLE',
      pendingCodes: [],
      verifiedCancelled: 2,
    }
    const changes = first.checks
      .slice(0, 2)
      .map((before, i) => ({ id: before.id, change: 'RULE_CHANGED', before, after: last.checks[i] }))
    const diff = {
      from: asSummary(first),
      to: asSummary(last),
      passedDelta: -1,
      durationDeltaMs: 0,
      fixed: 0,
      regressed: 0,
      unchanged: 1,
      cleanupChanged: false,
      fromCleanup: cleanup,
      toCleanup: cleanup,
      differences: changes,
    }
    expect(parseComparison(diff, room, first, last).differences).toHaveLength(2)
    expect(() =>
      parseComparison(
        { ...diff, regressed: 1, differences: [{ ...changes[0], change: 'REGRESSED' }, changes[1]] },
        room,
        first,
        last,
      ),
    ).toThrow()
    last.checks[2]!.expected = '篡改了无关检查'
    expect(() => parseComparison(diff, room, first, last)).toThrow()
  })
})

describe('按练习目标自测', () => {
  it('保留旧协议，并将不同的目标与过期报告分开提示', () => {
    const app = connected()
    const tests = parseWindow(selfTest, 'study-room')!
    const report = { ...receipt(), bookingWindow: tests, maxDaysAhead: 10, ruleChangeId: 32 }
    expect(tests).toEqual(selfTest)
    expect(windowPassed(tests)).toBe(8)
    expect(
      matchesWindow(tests, { ...tests, maxDaysAhead: 9, suiteVersion: '2', results: selfTest.results }),
    ).toBe(false)
    app.manifest!.bookingWindow = windowResult()
    expect(
      practiceStep(app, changed, { ...receipt(), bookingWindow: app.manifest!.bookingWindow }),
    ).toBe('target')
    app.manifest!.bookingWindow = tests
    expect(practiceStep(app, changed, { ...report, ruleChangeId: 28 })).toBe('retest')
    expect(practiceStep(app, changed, report)).toBe('done')
    expect(exampleDate(1)).toBe('12 月 30 日')
    expect(exampleDate(10)).toBe('次年 1 月 8 日')
    expect(exampleDate(31)).toBe('次年 1 月 29 日')
  })
  it('拒绝混用旧编号、缺少天数和异常自测上限', () => {
    for (const maxDaysAhead of [0, 31, 10.5, undefined, '10'])
      expect(() => parseWindow({ ...selfTest, maxDaysAhead }, 'study-room')).toThrow()
    expect(() => parseWindow({ ...windowResult(), maxDaysAhead: 10 }, 'study-room')).toThrow()
    expect(() => parseWindow({ ...selfTest, results: windowResult().results }, 'study-room')).toThrow()
  })
})
