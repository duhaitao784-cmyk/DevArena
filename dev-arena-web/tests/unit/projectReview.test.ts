import { describe, expect, it } from 'vitest'
import { eventEvidence, parseExecution } from '../../src/api/eventEvidence'
import { getEventPage, parseEvent, parseEventPage } from '../../src/api/projectEvents'
import { parseProjectReview } from '../../src/api/projectReview'
import { receipt, room } from '../acceptance-data'
import { base, executionId, overview, timeline, trace } from '../project-review-data'

const query = { projectId: room.id }
const parse = (raw: unknown) => parseProjectReview(raw, room)
const all = timeline()
const first = { ...query, events: all.slice(0, 8), nextAfter: 'CHANGE_REQUESTED-4' }

describe('复盘与当前验证', () => {
  it('全量通过只说明当时的检查结果，需求改版后仍待验收', () => {
    const data = parse(overview())
    expect(data.verification.acceptance).toMatchObject({ status: 'PASSED', passed: 3 })
    expect(data.verification.coverage).toMatchObject({ coverageRate: 100, passed: 0, notRun: 1 })
    expect(data.findings.map((f) => f.to)).toEqual([
      { view: 'coverage', preset: 'NOT_RUN' },
      { view: 'incidents', review: '1' },
    ])
    expect(data.executions.totalTokens).toBeNull()
  })
  it('区分没有分母、零覆盖以及有历史验收但没有快照', () => {
    const data = overview()
    const coverage = data.verification.coverage
    Object.assign(coverage, { uncovered: 1, covered: 0, notRun: 0, coverageRate: 0 })
    expect(parse(data).verification.coverage?.coverageRate).toBe(0)
    Object.assign(data.requirements, { total: 0, confirmed: 0, confirmedWithSource: 0 })
    Object.assign(coverage, { total: 0, uncovered: 0, coverageRate: null })
    expect(parse(data).verification.coverage?.coverageRate).toBeNull()
    const legacy = overview()
    Object.assign(legacy.verification.coverage, { reason: 'NO_SNAPSHOT' })
    expect(parse(legacy).verification.coverage?.reason).toBe('NO_SNAPSHOT')
  })
  it('过期时可定位旧报告，但不复用它的验收结论、演练和需求通过数', () => {
    const data = overview(),
      v = data.verification
    Object.assign(v, { state: 'STALE', acceptance: null })
    Object.assign(v.coverage, { reason: 'INTEGRATION_CHANGED' })
    expect(() => parse(data)).toThrow()
    Object.assign(v.incidents, {
      status: 'NOT_RUN',
      acceptanceRunId: null,
      asOfRunId: null,
      runCount: 0,
      passed: 0,
      triggered: 0,
      notRun: 3,
    })
    data.findings = [
      {
        code: 'STALE_ACCEPTANCE',
        source: base + '/acceptance/runs/' + v.latestRunId,
        message: '重新验收',
      },
    ]
    expect(parse(data).findings[0]?.to).toEqual({ view: 'acceptance', runId: v.latestRunId })
    Object.assign(v.coverage, { passed: 1, notRun: 0 })
    expect(() => parse(data)).toThrow()
  })
  it.each(['NO_SUITE', 'SCENARIO_UNAVAILABLE'])('保留历史并拒绝替 %s 补造验证结果', (state) => {
    const data = overview()
    data.verification.state = state
    expect(() => parse(data)).toThrow()
    Object.assign(data.verification, {
      coverage: null,
      acceptance: null,
      incidents: null,
      latestRunId: null,
    })
    expect(parse(data).history.incidentRuns).toBe(1)
  })
  it.each([
    { project: { ...room, id: 1 } },
    { project: { ...room, scenarioRevision: 3 } },
    { interviews: { ...overview().interviews, pending: 2 } },
    { requirements: { ...overview().requirements, confirmedWithSource: 2 } },
    { changes: { ...overview().changes, pending: 1 } },
    { history: { ...overview().history, acceptanceCleanupReviews: 2 } },
    { executions: { ...overview().executions, executionCount: 0 } },
    { executions: { ...overview().executions, totalTokens: 0 } },
    { verification: { ...overview().verification, latestRunId: receipt(2).runId } },
    {
      verification: {
        ...overview().verification,
        incidents: { ...overview().verification.incidents, status: 'PASSED' },
      },
    },
    {
      verification: {
        ...overview().verification,
        coverage: { ...overview().verification.coverage, coverageRate: 75 },
      },
    },
  ])('拒绝项目或合计不符的概览 #%#', (change) => {
    expect(() => parse({ ...overview(), ...change })).toThrow()
  })
  it('待分析只能定位项目内的两条连续问答，来源 URL 不直接用于跳转', () => {
    const f = {
      code: 'PENDING_EXTRACTION',
      message: '核对问答',
      source: base + '/conversations/client/messages?after=2&limit=2',
    }
    const data = { ...overview(), findings: [f] }
    expect(parse(data).findings[0]?.to).toEqual({
      view: 'turn',
      turn: { sessionId: 'client', answerSequence: 4 },
    })
    for (const source of [
      f.source.replace('after=2', 'after=1'),
      f.source.replace('/7/', '/8/'),
      f.source + '&limit=4',
      'https://example.invalid' + f.source,
      f.source.replace('/client/', '/../'),
    ]) {
      expect(() => parse({ ...data, findings: [{ ...f, source }] })).toThrow()
    }
    expect(() => parse({ ...data, findings: [f, f] })).toThrow()
  })
  it('清理提醒、草稿、待审变更与未覆盖需求分别打开相应筛选', () => {
    const actions = [
      [
        'ACCEPTANCE_CLEANUP',
        '/acceptance/runs?cleanupStatus=REVIEW_REQUIRED',
        'acceptance',
        'REVIEW_REQUIRED',
      ],
      [
        'INCIDENT_CLEANUP',
        '/incidents/runs?cleanupStatus=REVIEW_REQUIRED',
        'incidents',
        'REVIEW_REQUIRED',
      ],
      ['DRAFTS', '/requirements?status=DRAFT', 'requirements', 'DRAFT'],
      ['PENDING_CHANGES', '/change-requests?status=PENDING', 'changes', 'PENDING'],
      ['UNCOVERED', '/acceptance/coverage', 'coverage', 'UNCOVERED'],
    ] as const
    for (const [code, path, view, preset] of actions) {
      expect(
        parse({ ...overview(), findings: [{ code, message: '核对', source: base + path }] }).findings[0]
          ?.to,
      ).toMatchObject({ view, preset })
    }
  })
})

describe('项目事件游标与原记录', () => {
  it('按同毫秒来源、表内主键和跨页时间排序，提交、形成新版本、审批各占一行', () => {
    const page = parseEventPage(first, query)
    const second = parseEventPage(
      { ...query, events: all.slice(8), nextAfter: null },
      { ...query, after: page.events.at(-1) },
    )
    expect(page.events.at(-1)?.status).toBe('PENDING')
    expect(second.events.map((row) => row.status)).toEqual(['CONFIRMED', 'APPROVED'])
    expect(new Set([...page.events, ...second.events].map((e) => e.type)).size).toBe(8)
  })
  it('拒绝错误页、重复游标、逆序、混入其他类型和页间重复', () => {
    const earlier = all[0]!,
      later = all[1]!,
      v1 = all[3]!,
      v2 = all[4]!
    for (const events of [[earlier, earlier], [later, earlier], [v2, v1], all]) {
      expect(() => parseEventPage({ ...query, events, nextAfter: null }, query)).toThrow()
    }
    for (const invalid of [{ projectId: 8 }, { nextAfter: earlier.eventId }, { events: [earlier] }]) {
      expect(() => parseEventPage({ ...first, ...invalid }, query)).toThrow()
    }
    expect(() => parseEventPage(first, { ...query, type: 'PROJECT_CREATED' })).toThrow()
    const after = parseEvent(all[7], 7)
    expect(() =>
      parseEventPage({ ...query, events: all.slice(7), nextAfter: null }, { ...query, after }),
    ).toThrow()
  })
  it('在发请求前拒绝复用其他筛选的游标以及跨项目读取', async () => {
    const after = parseEvent(all[1], 7),
      signal = new AbortController().signal
    await expect(
      getEventPage({ ...query, type: 'PROJECT_CREATED', after }, signal),
    ).rejects.toMatchObject({ code: 'INVALID_REQUEST' })
    await expect(eventEvidence({ ...room, id: 8 }, after, signal)).rejects.toMatchObject({
      code: 'INVALID_RESPONSE',
    })
  })
  it('逐类核对来源、记录标识和详情', () => {
    for (const item of all) {
      for (const patch of [
        { source: item.source.replace(base, '/api/v1/projects/8') },
        { source: 'https://example.invalid' + item.source },
        { eventId: item.type + '-01' },
        { eventId: item.type + '-9007199254740993' },
        { type: 'constructor' },
      ]) {
        expect(() => parseEvent({ ...item, ...patch }, 7)).toThrow()
      }
    }
    for (const [index, details] of [
      [1, { reportSource: base + '/review/reports/' + executionId }],
      [2, { answerSequence: 3 }],
      [2, { answerMessageId: 4 }],
      [4, { version: 1 }],
      [5, { cleanupStatus: 'REVIEW_REQUIRED' }],
      [6, { incidentId: '../' }],
      [7, { changeRequestId: 7 }],
    ] as const) {
      const e = all[index]!
      expect(() => parseEvent({ ...e, details: { ...e.details, ...details } }, 7)).toThrow()
    }
    expect(() => parseEvent({ ...all[7], status: 'APPROVED' }, 7)).toThrow()
    expect(() => parseEvent({ ...all[9], status: 'PENDING' }, 7)).toThrow()
  })
  it('检查步骤对应的执行、状态、时间、模型调用和用量，忽略额外的内容', () => {
    const event = parseEvent(all[1], 7)
    if (event.type !== 'AGENT_EXECUTION') throw Error('执行事件缺失')
    const t = trace()
    const result = parseExecution({ ...t, prompt: '不显示提示词' }, event)
    expect(result.totalTokens).toBeNull()
    expect(result).not.toHaveProperty('prompt')
    for (const patch of [
      { executionId: receipt(1).runId },
      { startedAt: all[8]!.occurredAt },
      { status: 'FAILED' },
      { projectId: 5 },
      { modelCalls: 2 },
      { toolCalls: 1 },
    ]) {
      expect(() => parseExecution({ ...t, execution: { ...t.execution, ...patch } }, event)).toThrow()
    }
    Object.assign(t.execution, { reportedCalls: 1, inputTokens: 3, outputTokens: 2, totalTokens: 5 })
    expect(() => parseExecution(t, event)).toThrow()
    Object.assign(t.steps[0]!.calls[0]!, { usage: { inputTokens: 3, outputTokens: 2, totalTokens: 5 } })
    expect(parseExecution(t, event).totalTokens).toBe(5)
  })
})
