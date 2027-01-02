import { expect, test, vi } from 'vitest'
import { parseDeliveryAdvice } from '../../src/api/deliveryPerformance'
import { parseFeedback } from '../../src/api/projectFeedback'
import { feedbackDocument } from '../../src/projectFeedback'
import { parseNotebook, parsePracticeRun, practiceId, runPractice } from '../../src/api/regressions'
import { room } from '../acceptance-data'
import { advice, failed, fixed, performance } from '../delivery-performance-data'
import { reviewFeedback, reportKey } from '../project-feedback-data'

const { projectId, taskId, integrationVersion, applicationVersion, completedAt, startedAt } = fixed
const context = { projectId, integrationVersion, applicationVersion, ruleChangeId: 35, maxDaysAhead: 10 }
const target = { taskId, check: 'LAST_CREATE' as const }
const practice = { ...target, action: '试订最后一天', verify: '确认预约号和清理结果' }
const original = performance().tasks[0]!
const issue = original.issues[0]!
const latest = {
  ...context,
  ...target,
  startedAt,
  completedAt,
  runId: 'cabf994b-67b1-43a1-925e-c4aec86a1ca2',
  failedAttempt: 1,
  attempt: 1,
  status: 'PASSED',
  reason: null,
  inspection: {
    checks: [fixed.inspection.checks[0]!, fixed.inspection.checks[2]!],
    cleanup: fixed.inspection.cleanup,
    existingOrder: null,
  },
}
const item = {
  ...practice,
  title: original.title,
  fromDays: 7,
  toDays: 10,
  checkTitle: issue.title,
  state: 'VERIFIED',
  failed: issue.failed,
  fixed: issue.fixed,
  attempts: 1,
  latest,
}
const book = { ...context, unavailable: null, items: [item] }

test('历史建议不补造练习，新建议必须对应交付快照中的问题和修复证据', () => {
  expect(parseDeliveryAdvice(advice(), room)?.practice).toBeUndefined()
  const recommendation = { ...practice, state: 'FIXED' }
  const parse = (value: unknown) => parseDeliveryAdvice({ ...advice(), practice: value }, room)
  expect(parse(recommendation)?.practice).toEqual(recommendation)
  const delivery = { ...advice(), practice: recommendation }
  const feedback = parseFeedback({ ...reviewFeedback(), delivery }, room)
  expect(feedbackDocument({ id: reportKey(), feedback }).feedback.delivery).toEqual(delivery)
  for (const invalid of [{ taskId: 10 }, { check: 'OLD_ORDER' }, { action: '' }, { state: 'PENDING' }])
    expect(() => parse({ ...recommendation, ...invalid })).toThrow()
})

test('项目、来信、题目和回执都必须匹配，同一封信的同项只记一次', () => {
  expect(parseNotebook(book, projectId)).toEqual(book)
  expect(parseNotebook({ ...book, items: [] }, projectId).items).toEqual([])
  expect(() => parseNotebook(book, projectId + 1)).toThrow()
  expect(() => parseNotebook({ ...book, items: [item, item] }, projectId)).toThrow()
  for (const invalid of [
    { check: 'OLD_ORDER' },
    { attempts: 0 },
    { fixed: issue.failed },
    { state: 'REGRESSED' },
    { latest: { ...latest, taskId: taskId + 1 } },
    { latest: { ...latest, failedAttempt: 2 } },
  ])
    expect(() => parseNotebook({ ...book, items: [{ ...item, ...invalid }] }, projectId)).toThrow()
})

test('规则、接入、应用或失败记录变化，旧练习只供回看', () => {
  for (const change of [
    { ruleChangeId: 40 },
    { maxDaysAhead: 3 },
    { integrationVersion: 4 },
    { applicationVersion: '2.1' },
    { integrationVersion: 0, applicationVersion: null, unavailable: '尚未检查连接' },
  ]) {
    expect(() => parseNotebook({ ...book, ...change }, projectId)).toThrow()
    const updated = { ...book, ...change, items: [{ ...item, state: 'FIXED' }] }
    expect(parseNotebook(updated, projectId).items[0]?.latest).toEqual(latest)
  }
  const reopened = { ...item, failed: { ...issue.failed, attempt: 3 }, fixed: null }
  expect(() => parseNotebook({ ...book, items: [reopened] }, projectId)).toThrow()
  expect(
    parseNotebook({ ...book, items: [{ ...reopened, state: 'PENDING' }] }, projectId).items[0]?.latest,
  ).toEqual(latest)
})

test('复测只核对前置项和目标题，前置失败或清理待复核均无业务结论', () => {
  const parse = (inspection: unknown) => parsePracticeRun({ ...latest, inspection }, projectId, target)
  const [query, create] = latest.inspection.checks
  const skipped = [
    { ...query, status: 'FAILED' },
    { ...create, status: 'SKIPPED' },
  ]
  for (const changed of [
    { checks: [create] },
    { checks: [create, query] },
    { checks: skipped },
    { existingOrder: 'PASSED' },
    { cleanup: failed.inspection.cleanup },
    { cleanup: { ...fixed.inspection.cleanup, status: 'REVIEW_REQUIRED' } },
  ])
    expect(() => parse({ ...latest.inspection, ...changed })).toThrow()
  const blocked = {
    ...latest,
    status: 'BLOCKED',
    reason: '前置失败',
    inspection: { checks: skipped, cleanup: failed.inspection.cleanup, existingOrder: null },
  }
  expect(parsePracticeRun(blocked, projectId, target)).toEqual(blocked)
  const failedRun = {
    ...latest,
    status: 'FAILED',
    inspection: { ...blocked.inspection, checks: [query, failed.inspection.checks[2]] },
  }
  expect(
    parseNotebook({ ...book, items: [{ ...item, latest: failedRun, state: 'REGRESSED' }] }, projectId)
      .items[0]?.state,
  ).toBe('REGRESSED')
})

test('旧单题仅看隔离样本，没有样本不可判为通过', () => {
  const old = { taskId, check: 'OLD_ORDER' as const }
  const inspection = { checks: [], cleanup: failed.inspection.cleanup, existingOrder: 'PASSED' }
  const run = { ...latest, ...old, inspection }
  expect(parsePracticeRun(run, projectId, old)).toEqual(run)
  expect(() =>
    parsePracticeRun({ ...run, inspection: { ...inspection, existingOrder: null } }, projectId, old),
  ).toThrow()
})

test('练习使用规范 UUID，未就绪和执行中拒绝重发', async () => {
  const random = crypto.getRandomValues.bind(crypto)
  vi.stubGlobal('crypto', { getRandomValues: random })
  try {
    expect(practiceId()).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/)
  } finally {
    vi.unstubAllGlobals()
  }
  const running = { ...latest, status: 'RUNNING', inspection: null, completedAt: null }
  for (const changed of [
    { ...book, unavailable: '项目已归档' },
    { ...book, items: [{ ...item, latest: running, state: 'FIXED' }] },
  ]) {
    const parsed = parseNotebook(changed, projectId)
    await expect(
      runPractice(parsed, parsed.items[0]!, practiceId(), new AbortController().signal),
    ).rejects.toMatchObject({ code: 'INVALID_REQUEST' })
  }
})
