import { expect, test } from 'vitest'
import { parseDeliveryAdvice } from '../../src/api/deliveryPerformance'
import { parseFeedback } from '../../src/api/projectFeedback'
import { parseBatch, prepareBatch } from '../../src/api/regressionBatches'
import { parseNotebook, runPractice } from '../../src/api/regressions'
import { feedbackDocument } from '../../src/projectFeedback'
import { room } from '../acceptance-data'
import { advice, failed, fixed, performance } from '../delivery-performance-data'
import { reportKey, reviewFeedback } from '../project-feedback-data'

const { projectId, taskId, integrationVersion, applicationVersion, completedAt, startedAt } = fixed
const context = { projectId, integrationVersion, applicationVersion, ruleChangeId: 35, maxDaysAhead: 10 }
const batchId = 'eaeb3cb0-9a5e-48bd-91d2-40e760093846'
const previous = {
  batchId: 'bd973dd9-46b0-4836-b76e-8b13b92961af',
  attempt: 1,
  status: 'FAILED',
  ruleChangeId: 21,
  maxDaysAhead: 7,
  integrationVersion: 1,
  applicationVersion: '1.3.2',
}
const run = {
  ...context,
  startedAt,
  completedAt,
  taskId,
  check: 'LAST_CREATE',
  runId: '8b2d9e2d-160b-4751-a38c-9e86933c9489',
  failedAttempt: 1,
  attempt: 3,
  status: 'PASSED',
  reason: null,
  inspection: {
    checks: [fixed.inspection.checks[0]!, fixed.inspection.checks[2]!],
    cleanup: fixed.inspection.cleanup,
    existingOrder: null,
  },
}
const item = {
  taskId,
  check: run.check,
  runId: run.runId,
  failedAttempt: 1,
  attempts: 2,
  status: run.status,
  run,
  previous,
}
const batch = {
  ...context,
  startedAt,
  completedAt,
  batchId,
  attempt: 2,
  status: 'COMPLETED',
  passed: 1,
  failed: 0,
  blocked: 0,
  skipped: 0,
  reason: null,
  items: [item],
}
const original = performance().tasks[0]!
const issue = original.issues[0]!
const row = {
  taskId,
  title: original.title,
  fromDays: 7,
  toDays: 10,
  checkTitle: issue.title,
  check: issue.check,
  failed: issue.failed,
  fixed: issue.fixed,
  attempts: 3,
  latest: run,
  state: 'VERIFIED',
  failures: 2,
  risk: 'VERIFIED',
  action: '核对最后一天',
  verify: '确认预约号',
}
const summary = {
  total: 1,
  verified: 1,
  failed: 0,
  blocked: 0,
  pending: 0,
  stale: 0,
  repeated: 1,
  cleanupReviews: 0,
  advice: '保留反复失败的回归题。',
}
const notebook = { ...context, unavailable: null, items: [row], summary }

test('保留反复失败的历史风险，规则变化后待验证，旧回执不能算作当前成功', () => {
  expect(parseNotebook(notebook, projectId).summary).toEqual(summary)
  const older = {
    ...notebook,
    ruleChangeId: 37,
    items: [{ ...row, state: 'FIXED', risk: 'PENDING' }],
    summary: { ...summary, verified: 0, pending: 1, stale: 1 },
  }
  expect(parseNotebook(older, projectId).summary?.stale).toBe(1)
  for (const patch of [
    { stale: 0 },
    { repeated: 0 },
    { pending: 2 },
    { verified: 1 },
    { failed: 2 },
    { cleanupReviews: 1 },
  ])
    expect(() =>
      parseNotebook({ ...older, summary: { ...older.summary, ...patch } }, projectId),
    ).toThrow()
  for (const patch of [{ risk: 'FAILED' }, { failures: 4 }, { failures: -1 }, { risk: undefined }])
    expect(() => parseNotebook({ ...notebook, items: [{ ...row, ...patch }] }, projectId)).toThrow()
})

test('保留旧报告的交付练习，新评审和 JSON 导出冻结清单风险', () => {
  expect(parseDeliveryAdvice(advice(), room)?.regression).toBeUndefined()
  const practice = { taskId, check: row.check, state: row.state, action: row.action, verify: row.verify }
  const delivery = { ...advice(), practice, regression: summary }
  const feedback = parseFeedback({ ...reviewFeedback(), delivery }, room)
  expect(feedbackDocument({ id: reportKey(), feedback }).feedback.delivery).toEqual(delivery)
  for (const patch of [
    { total: 2 },
    { repeated: 2 },
    { cleanupReviews: 1 },
    { advice: '' },
    { stale: 1 },
    { pending: -1 },
  ])
    expect(() =>
      parseDeliveryAdvice({ ...delivery, regression: { ...summary, ...patch } }, room),
    ).toThrow()
})

test('选题顺序、历史交付次数和练习次数组成提交依据，拒绝重复与非当前清单的题', () => {
  const other = {
    ...row,
    check: 'LAST_QUERY',
    checkTitle: '最后一天查空位',
    state: 'FIXED',
    latest: null,
    attempts: 0,
    risk: 'PENDING',
    failures: 0,
  }
  const book = parseNotebook(
    { ...notebook, items: [row, other], summary: { ...summary, total: 2, pending: 1 } },
    projectId,
  )
  const [first, second] = book.items
  const payload = prepareBatch(book, [second!, first!]).data
  expect(payload).toEqual({
    batchId: expect.any(String),
    integrationVersion,
    ruleChangeId: 35,
    items: [
      { taskId, check: 'LAST_QUERY', failedAttempt: 1, attempts: 0 },
      { taskId, check: 'LAST_CREATE', failedAttempt: 1, attempts: 3 },
    ],
  })
  for (const selected of [[], [first!, first!], [{ ...second! }]])
    expect(() => prepareBatch(book, selected)).toThrow()
  expect(() => prepareBatch({ ...book, unavailable: '归档' }, book.items)).toThrow()
  expect(() => prepareBatch({ ...book, summary: undefined }, book.items)).toThrow()
})

test('活跃批次同时阻止单题和另一批次，旧版清单仍可读', async () => {
  const book = parseNotebook({ ...notebook, activeBatchId: batchId }, projectId)
  expect(() => prepareBatch(book, book.items)).toThrow()
  await expect(
    runPractice(book, book.items[0]!, batchId, new AbortController().signal),
  ).rejects.toMatchObject({ code: 'INVALID_REQUEST' })
  expect(() => parseNotebook({ ...notebook, activeBatchId: '../7' }, projectId)).toThrow()
  const old = parseNotebook(
    { ...notebook, summary: undefined, items: [{ ...row, risk: undefined, failures: undefined }] },
    projectId,
  )
  expect(old.items[0]?.latest).toEqual(run)
})

test('批次回执校验原任务、检查项、次数、执行依据、汇总和上批次编号', () => {
  expect(parseBatch(batch, projectId)).toEqual(batch)
  for (const patch of [
    { projectId: 8 },
    { passed: 0 },
    { failed: 1 },
    { attempt: 1 },
    { items: [] },
    { items: [item, item] },
    { integrationVersion: 4 },
    { maxDaysAhead: 3 },
    { applicationVersion: '1.3.3' },
    { completedAt: null },
  ])
    expect(() => parseBatch({ ...batch, ...patch }, projectId)).toThrow()
  for (const patch of [
    { runId: failed.runId },
    { attempts: 1 },
    { taskId: 10 },
    { check: 'OLD_ORDER' },
    { run: null },
    { failedAttempt: 2 },
    { previous: { ...previous, batchId } },
    { previous: { ...previous, status: 'RUNNING' } },
  ])
    expect(() => parseBatch({ ...batch, items: [{ ...item, ...patch }] }, projectId)).toThrow()
})

test('执行中或清理存疑后允许尾部未执行项，不能跳过中间题继续写入', () => {
  const skipped = {
    taskId,
    check: 'LAST_QUERY',
    runId: '69035fd0-c96f-4e88-aa8f-fbeb40e2e5da',
    attempts: 0,
    failedAttempt: 1,
    status: 'SKIPPED',
    run: null,
    previous: null,
  }
  const blocked = { ...run, status: 'BLOCKED', reason: '执行中断', inspection: null }
  const stopped = { ...item, status: 'BLOCKED', run: blocked }
  const paused = {
    ...batch,
    items: [stopped, skipped],
    passed: 0,
    blocked: 1,
    skipped: 1,
    status: 'PAUSED',
    reason: '清理待核实',
  }
  expect(parseBatch(paused, projectId)).toEqual(paused)
  const running = {
    ...stopped,
    status: 'RUNNING',
    run: { ...blocked, status: 'RUNNING', reason: null, completedAt: null },
  }
  const active = {
    ...paused,
    items: [running, skipped],
    blocked: 0,
    reason: null,
    completedAt: null,
    status: 'RUNNING',
  }
  expect(parseBatch(active, projectId)).toEqual(active)
  expect(() => parseBatch({ ...paused, items: [skipped, stopped] }, projectId)).toThrow()
  expect(() => parseBatch({ ...paused, status: 'COMPLETED', reason: null }, projectId)).toThrow()
  expect(() => parseBatch({ ...paused, items: [stopped, { ...skipped, run }] }, projectId)).toThrow()
  const review = {
    ...notebook,
    items: [{ ...row, state: 'FIXED', risk: 'BLOCKED', latest: blocked }],
    summary: { ...summary, verified: 0, blocked: 1, cleanupReviews: 1 },
  }
  expect(parseNotebook(review, projectId).summary?.cleanupReviews).toBe(1)
})
