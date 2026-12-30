import { describe, expect, it } from 'vitest'
import { parseProjectScore, parseScoringRules } from '../../src/api/projectScore'
import { displayPoints, firstArea, evidenceTarget, nextStep } from '../../src/projectScore'
import { room } from '../acceptance-data'
import { base } from '../project-review-data'
import {
  anchor,
  assessment,
  empty,
  metric,
  policy,
  runId,
  unsupported,
  value,
  warning,
  withFailure,
} from '../project-score-data'

const parse = (raw: unknown) => parseProjectScore(raw, room)
describe('项目评分与分项依据', () => {
  it('未发生变更时排除这项权重，按 85 分折算区间', () => {
    const data = parse(assessment())
    expect(data.points).toMatchObject({ earned: 68.33, pending: 16.67, applicable: 85, excluded: 15 })
    expect(data.score).toBeNull()
    expect(data.range).toEqual({ minimum: 80.39, maximum: 100 })
    expect(firstArea(data.dimensions, data.verification)).toBe('INCIDENTS')
    expect(evidenceTarget('INCIDENT_RESULTS', data.verification).to).toEqual({
      view: 'incidents',
      review: '1',
      asOfRunId: anchor,
    })
    expect(evidenceTarget('ACCEPTANCE_CHECKS', data.verification).to).toEqual({
      view: 'acceptance',
      runId,
    })
    expect(evidenceTarget('SOURCE_TRACE', data.verification).to).toEqual({
      view: 'requirements',
      preset: 'CONFIRMED',
    })
  })
  it('明确失败可以公布正式分数，三等份按两个累计边界四舍五入', () => {
    const final = parse(withFailure()),
      mixed = parse(withFailure(true))
    expect(final.range).toBeNull()
    expect(displayPoints(final.score!)).toBe('90.20')
    expect(displayPoints(100)).toBe('100')
    expect(mixed.points).toMatchObject({ earned: 68.33, lost: 8.34, pending: 8.33 })
    expect(mixed.range).toEqual({ minimum: 80.39, maximum: 90.19 })
    const raw = withFailure(true)
    raw.points = value(100, 68.33, 8.33, 8.34, 15)
    raw.dimensions[3]!.points = value(25, 8.33, 8.33, 8.34)
    metric(raw, 'INCIDENT_RESULTS').points = value(25, 8.33, 8.33, 8.34)
    expect(() => parse(raw)).toThrow()
  })
  it('只要还有一轮待分析，即使舍入为 0 分也不能给出正式成绩', () => {
    const data = withFailure()
    Object.assign(metric(data, 'TURN_ANALYSIS'), {
      state: 'PARTIAL',
      counts: { total: 10001, met: 10000, pending: 1, missed: 0 },
    })
    expect(() => parse(data)).toThrow()
    Object.assign(data, { status: 'PARTIAL', range: { minimum: 90.2, maximum: 90.2 }, score: null })
    expect(parse(data).range).toEqual({ minimum: 90.2, maximum: 90.2 })
  })
  it('新的变更申请恢复 15 分适用分，处理前仍待评', () => {
    const data = assessment(),
      change = metric(data, 'CHANGE_RESOLUTION')
    Object.assign(change, {
      state: 'WAITING',
      counts: { total: 1, met: 0, missed: 0, pending: 1 },
      points: value(15, 0, 0, 15),
    })
    data.dimensions[1]!.points = { ...change.points }
    data.points = value(100, 68.33, 0, 31.67)
    data.range = { minimum: 68.33, maximum: 100 }
    const result = parse(data)
    expect(result.points.applicable).toBe(100)
    expect(firstArea(result.dimensions, result.verification)).toBe('CHANGES')
    expect(nextStep(change, result.verification)).toContain('审批前')
  })
  it('有清理警告时按当前基线决定是否暂缓公布成绩', () => {
    const raw = warning()
    expect(parse(raw)).toMatchObject({ status: 'REVIEW_REQUIRED', score: null, range: null })
    raw.range = assessment().range
    expect(() => parse(raw)).toThrow()
    const newer = assessment()
    newer.findings = raw.findings
    expect(parse(newer).status).toBe('PARTIAL')
  })
  it('新项目、无验收套件和原场景不可用均不展示零分或区间', () => {
    expect(parse(empty())).toMatchObject({ status: 'NO_EVIDENCE', score: null, range: null })
    expect(parseProjectScore(unsupported(), { ...room, scenarioId: 'tea-shop' })).toMatchObject({
      status: 'UNSUPPORTED',
      score: null,
      range: null,
    })
    expect(parse(unsupported(true)).verification.state).toBe('SCENARIO_UNAVAILABLE')
    expect(() => parse({ ...empty(), score: 0 })).toThrow()
  })
  it('验收已过期时只定位过期报告，不使用其中的检查结果', () => {
    const data = empty()
    Object.assign(data.verification, { state: 'STALE', latestRunId: runId })
    Object.assign(data.verification.coverage, { reason: 'INTEGRATION_CHANGED' })
    Object.assign(data, { status: 'PARTIAL', range: { minimum: 0, maximum: 100 } })
    expect(() => parse(data)).toThrow()
    metric(data, 'ACCEPTANCE_CHECKS').source = base + '/acceptance/runs/' + runId
    const result = parse(data)
    expect(evidenceTarget('ACCEPTANCE_CHECKS', result.verification)).toMatchObject({
      label: '查看已过期的报告',
      to: { runId },
    })
  })
  it('需求发生变化后整轮的验收得分仍可保留，当前版本没有验证分', () => {
    const data = assessment()
    Object.assign(data.verification.coverage, { passed: 0, notRun: 1 })
    Object.assign(metric(data, 'REQUIREMENT_VERIFICATION'), {
      state: 'WAITING',
      points: value(15, 0, 0, 15),
      counts: { total: 1, met: 0, missed: 0, pending: 1 },
    })
    data.dimensions[2]!.points = value(35, 20, 0, 15)
    data.points = value(100, 53.33, 0, 31.67, 15)
    data.range = { minimum: 62.74, maximum: 100 }
    const result = parse(data)
    expect(firstArea(result.dimensions, result.verification)).toBe('IMPLEMENTATION')
    expect(result.dimensions[2]?.points.earned).toBe(20)
  })

  it.each([
    { projectId: 8 },
    { scenarioId: 'tea-shop' },
    { scenarioRevision: 5 },
    { rulesVersion: 'latest' },
    { score: 80.39 },
    { range: { minimum: 80.38, maximum: 100 } },
    { range: { minimum: 80.39, maximum: 99.99 } },
    { status: 'NO_EVIDENCE', range: null },
    { status: 'constructor' },
    { dimensions: assessment().dimensions.slice(0, 3) },
    { points: { ...assessment().points, earned: 68.331 } },
    { points: { ...assessment().points, applicable: 100 } },
    { points: value(100, 68.32, 0, 16.68, 15) },
    {
      findings: [
        { code: 'INCIDENTS', message: '复盘', source: base.replace('/7', '/8') + '/incidents/review' },
      ],
    },
  ])('拒绝项目、分数或状态不匹配的响应 #%#', (patch) => {
    expect(() => parse({ ...assessment(), ...patch })).toThrow()
  })

  it('逐项核对维度归属、原始数量与依据地址', () => {
    for (const d of assessment().dimensions) {
      for (const item of d.items) {
        const raw = assessment()
        const row = metric(raw, item.id)
        for (const source of [
          item.source.replace(base, '/api/v1/projects/8'),
          'https://example.invalid' + item.source,
          item.source + '#test',
        ]) {
          row.source = source
          expect(() => parse(raw)).toThrow()
        }
        row.source = item.source
        if (row.counts) row.counts.total++
        else row.state = 'WAITING'
        expect(() => parse(raw)).toThrow()
      }
    }
    const reordered = assessment()
    reordered.dimensions.reverse()
    expect(parse(reordered).range?.minimum).toBe(80.39)
    const raw = assessment()
    const source = metric(raw, 'SOURCE_TRACE')
    source.id = 'REQUIREMENT_REVIEW'
    expect(() => parse(raw)).toThrow()
    source.id = 'CHANGE_RESOLUTION'
    expect(() => parse(raw)).toThrow()
  })

  it('原始数量不能只按相同比例放大或替换为其他验收、演练的证据', () => {
    for (const id of ['ACCEPTANCE_CHECKS', 'INCIDENT_RESULTS', 'REQUIREMENT_VERIFICATION'] as const) {
      const raw = assessment(),
        c = metric(raw, id).counts!
      c.total *= 2
      c.met *= 2
      c.pending *= 2
      expect(() => parse(raw)).toThrow()
    }
    const raw = assessment()
    metric(raw, 'INCIDENT_RESULTS').source = base + '/incidents/review?asOfRunId=' + runId
    expect(() => parse(raw)).toThrow()
  })
})

describe('公开评分规则', () => {
  it('规则与项目可分别读取，匹配版本、标题和权重后展示说明', () => {
    const raw = policy()
    raw.dimensions.reverse()
    expect(parseScoringRules(raw).maxScore).toBe(100)
    expect(parseScoringRules(raw, parse(assessment())).version).toBe('1.0.2')
    for (const patch of [
      { maxScore: 85 },
      { policy: [] },
      { version: '1.1' },
      { dimensions: raw.dimensions.slice(1) },
    ]) {
      expect(() => parseScoringRules({ ...raw, ...patch })).toThrow()
    }
    raw.dimensions[0]!.rules[0]!.points = 0
    expect(() => parseScoringRules(raw)).toThrow()
  })
  it('同分不同版本、同版不同权重都不能套用到当前结果上', () => {
    const result = parse(assessment())
    expect(() => parseScoringRules({ ...policy(), version: '1.0.3' }, result)).toThrow(/不一致/)
    const raw = policy()
    const rules = raw.dimensions[0]!.rules
    rules[0]!.points += 1
    rules[1]!.points -= 1
    expect(parseScoringRules(raw).dimensions[0]!.points).toBe(25)
    expect(() => parseScoringRules(raw, result)).toThrow(/不一致/)
  })
})
