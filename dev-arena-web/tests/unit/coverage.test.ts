import { describe, expect, it } from 'vitest'
import { parseCoverage, parseMapping } from '../../src/api/coverage'
import { mappingBody, sameSelection, type CoverageEntry } from '../../src/coverage'
import { assigned, booking, coverage, mapping, passed, preference, suggestion } from '../coverage-data'
import { failed, needsReview, receipt, room, suite } from '../acceptance-data'

const project = room.id
describe('需求覆盖与通过证据', () => {
  it('没有确认项时为零，没有关联的偏好仍占分母，一条需求关联两个用例只计一次', () => {
    expect(parseCoverage(coverage([]), project).coverageRate).toBe(0)
    const initial = parseCoverage(coverage([assigned(), preference]), project)
    expect(initial).toMatchObject({
      total: 2,
      covered: 1,
      coverageRate: 50,
      counts: { NOT_RUN: 1, UNCOVERED: 1, PASSED: 0 },
    })
    expect(initial.run).toBeUndefined()
    const done = parseCoverage(coverage([passed(), preference], receipt()), project)
    expect(done).toMatchObject({
      total: 2,
      covered: 1,
      coverageRate: 50,
      counts: { NOT_RUN: 0, UNCOVERED: 1, PASSED: 1 },
    })
  })
  it('两个需求可共享同一用例，百分比四舍五入到两位', () => {
    const two = coverage([assigned(), { ...assigned(), requirementId: 99 }, preference])
    expect(parseCoverage(two, project).coverageRate).toBe(66.67)
    expect(() => parseCoverage({ ...two, coverageRate: 66.66 }, project)).toThrow()
  })
  it.each([
    'NO_SNAPSHOT',
    'SCENARIO_CHANGED',
    'SUITE_CHANGED',
    'INTEGRATION_CHANGED',
    'NOT_IN_RUN',
    'REQUIREMENT_CHANGED',
    'MAPPING_CHANGED',
  ] as const)('没有可用证据时保留原因 %s，禁止把此状态伪装成历史快照或套用旧结果', (reason) => {
    const data = coverage([{ ...assigned(), reason }], receipt())
    expect(parseCoverage(data, project).requirements[0]?.reason).toBe(reason)
    expect(() => parseCoverage(data, project, receipt().runId)).toThrow()
    expect(() =>
      parseCoverage(coverage([{ ...assigned(), reason, checks: receipt().checks }], receipt()), project),
    ).toThrow()
  })
  it('整轮失败仍可有单条通过，失败优先于跳过和未完成的清理', () => {
    const run = failed()
    run.cleanup = needsReview().cleanup
    const row: CoverageEntry = {
      ...passed(run),
      caseIds: suite.cases.map((item) => item.id),
      checks: run.checks,
      status: 'FAILED',
      reason: 'CASE_FAILED',
    }
    expect(parseCoverage(coverage([row], run), project).counts.FAILED).toBe(1)
    const clean = failed()
    const ok = { ...passed(clean), caseIds: ['CREATE'], checks: clean.checks.slice(0, 1) }
    expect(parseCoverage(coverage([ok], clean), project).counts.PASSED).toBe(1)
  })
  it('区分清理待复核、跳过、结果缺失和实际阻塞，不得误报通过', () => {
    const run = needsReview()
    const blocked: CoverageEntry = { ...passed(run), status: 'BLOCKED', reason: 'CLEANUP_REQUIRED' }
    expect(parseCoverage(coverage([blocked], run), project).counts.BLOCKED).toBe(1)
    expect(() => parseCoverage(coverage([passed(run)], run), project)).toThrow()
    const row = { ...blocked, checks: blocked.checks.slice(0, 1) }
    expect(
      parseCoverage(coverage([{ ...row, reason: 'CASE_MISSING' }], run), project).counts.BLOCKED,
    ).toBe(1)
    for (const state of ['BLOCKED', 'SKIPPED'] as const) {
      const checks = blocked.checks.map((item) => ({ ...item, status: state }))
      expect(
        parseCoverage(
          coverage(
            [{ ...blocked, reason: state === 'BLOCKED' ? 'CASE_BLOCKED' : 'CASE_SKIPPED', checks }],
            run,
          ),
          project,
        ).counts.BLOCKED,
      ).toBe(1)
      expect(() => parseCoverage(coverage([{ ...blocked, checks }], run), project)).toThrow()
    }
  })
  it('历史报告可有旧版用例编号，不能用当前套件重写', () => {
    const run = receipt()
    run.suiteVersion = '0.4.8'
    const old = {
      ...passed(),
      caseIds: ['OLD_CREATE'],
      checks: [{ ...run.checks[0]!, id: 'OLD_CREATE' }],
    }
    expect(parseCoverage(coverage([old], run), project, run.runId).requirements[0]?.checks[0]?.id).toBe(
      'OLD_CREATE',
    )
  })
  it('拒绝其他项目或其他轮次、缺少快照编号、重复需求与错配检查', () => {
    const data = coverage([passed()], receipt())
    expect(() => parseCoverage(data, project + 1)).toThrow()
    expect(() => parseCoverage(data, project, receipt(2).runId)).toThrow()
    expect(() => parseCoverage({ ...data, runId: null }, project)).toThrow()
    expect(() => parseCoverage(coverage([booking, booking]), project)).toThrow()
    expect(() => parseCoverage(coverage([passed()]), project)).toThrow()
    expect(() =>
      parseCoverage(coverage([{ ...passed(), checks: receipt().checks.slice(1) }], receipt()), project),
    ).toThrow()
  })
  it.each(['uncovered', 'total', 'covered', 'passed', 'failed', 'blocked', 'notRun', 'coverageRate'])(
    '核对汇总字段 %s',
    (field) => {
      expect(() => parseCoverage({ ...coverage([passed()], receipt()), [field]: 42 }, project)).toThrow()
    },
  )
  it.each([
    { caseIds: ['CREATE', 'CREATE'] },
    { caseIds: [] },
    { mappingVersion: 0 },
    { requirementVersion: -1 },
    { kind: 'toString' },
    { status: 'PENDING' },
    { reason: 'NO_RUN' },
    { checks: [] },
    { checks: receipt().checks.slice(0, 1) },
    { checks: failed().checks.slice(0, 2) },
  ])('不信任无效或矛盾的覆盖记录 %#', (bad) => {
    const data = coverage([passed()], receipt())
    expect(() => parseCoverage({ ...data, requirements: [{ ...passed(), ...bad }] }, project)).toThrow()
  })
})
describe('关联用例', () => {
  it('推荐不会自动选中，提交严格只含三个版本及排序后的用例编号', () => {
    const base = parseMapping(mapping(), project, booking, suite)
    expect(base.caseIds).toEqual([])
    expect(base.suggestedCaseIds).toEqual(suggestion)
    expect(mappingBody(base, suite, [...suggestion].reverse())).toEqual({
      requirementVersion: 2,
      mappingVersion: 0,
      suiteVersion: suite.suiteVersion,
      caseIds: suggestion,
    })
    expect(mappingBody(mapping(assigned()), suite, []).caseIds).toEqual([])
    expect(sameSelection(assigned(), assigned(suggestion, 2))).toBe(false)
  })
  it('拒绝重复、未知、套件已变化的选择', () => {
    expect(() => mappingBody(mapping(), suite, ['CREATE', 'CREATE'])).toThrow()
    expect(() => mappingBody(mapping(), suite, ['OTHER'])).toThrow()
    expect(() => mappingBody(mapping(), { ...suite, suiteVersion: '1.3' }, [])).toThrow()
  })
  it.each([
    { projectId: 5 },
    { requirementId: 2 },
    { requirementVersion: 3 },
    { title: '其他需求' },
    { suiteVersion: 'old' },
    { mappingVersion: -1 },
    { caseIds: ['CREATE'] },
    { mappingVersion: 3, caseIds: ['XXX'] },
    { suggestedCaseIds: ['CREATE', 'CREATE'] },
    { suggestedCaseIds: ['UNKNOWN'] },
  ])('拒绝关联回执与当前项目、需求或套件不匹配 %#', (bad) => {
    expect(() => parseMapping({ ...mapping(), ...bad }, project, booking, suite)).toThrow()
  })
})
