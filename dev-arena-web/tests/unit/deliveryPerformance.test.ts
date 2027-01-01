import { expect, test } from 'vitest'
import { parsePerformance, parseDeliveryAdvice } from '../../src/api/deliveryPerformance'
import { parseEventPage, parseEvent } from '../../src/api/projectEvents'
import { parseProjectReview } from '../../src/api/projectReview'
import { parseFeedback } from '../../src/api/projectFeedback'
import { feedbackDocument } from '../../src/projectFeedback'
import { room } from '../acceptance-data'
import { advice, events, mail, performance, withDelivery } from '../delivery-performance-data'
import { reviewFeedback, reportKey } from '../project-feedback-data'

test('交付表现保留原始失败与修复证据，旧报告不补造交付快照', () => {
  expect(parseProjectReview(withDelivery(), room).delivery).toEqual(performance())
  expect(parseFeedback(reviewFeedback(), room).delivery).toBeUndefined()
  const snapshot = advice(false)
  const feedback = parseFeedback({ ...reviewFeedback(), delivery: snapshot }, room)
  expect(feedbackDocument({ id: reportKey(), feedback }).feedback.delivery).toEqual(snapshot)
  expect(() => parseDeliveryAdvice({ ...snapshot, taskId: 10 }, room)).toThrow()
  expect(() => parsePerformance(performance(), { ...room, id: 9 })).toThrow()
})
test('阻塞没有业务结论，首次和最终通过率都留空', () => {
  const data = performance(false)
  const task = data.tasks[0]!
  const blocked = {
    ...data,
    tasks: [
      {
        ...task,
        stage: 'BLOCKED',
        lastStatus: 'BLOCKED',
        blocker: 'NO_SEAT',
        rework: 0,
        blocked: 1,
        issues: [],
      },
    ],
    totals: {
      ...data.totals,
      evaluated: 0,
      issues: 0,
      rework: 0,
      blocked: 1,
      firstPassRate: null,
      acceptanceRate: null,
    },
  }
  expect(parsePerformance(blocked, room)).toEqual(blocked)
  expect(() =>
    parsePerformance({ ...blocked, totals: { ...blocked.totals, firstPassRate: 0 } }, room),
  ).toThrow()
})
test('不接受矛盾的次数、比率、修复顺序和回执编号', () => {
  const data = performance(),
    task = data.tasks[0]!,
    item = task.issues[0]!
  for (const field of [
    'received',
    'attempts',
    'delivered',
    'firstPassRate',
    'acceptanceRate',
    'resolved',
    'issues',
    'samplesPassed',
  ]) {
    expect(() => parsePerformance({ ...data, totals: { ...data.totals, [field]: 13 } }, room)).toThrow()
  }
  for (const change of [
    { attempts: 1 },
    { stage: 'REWORK' },
    { lastRunId: item.failed.runId },
    { issues: [item, item] },
    { issues: [{ ...item, fixed: item.failed }] },
    { issues: [{ ...item, check: 'PRIVATE' }] },
    { issues: [{ ...item, fixed: null }] },
  ]) {
    expect(() => parsePerformance({ ...data, tasks: [{ ...task, ...change }] }, room)).toThrow()
  }
})
test('时间线严格核对项目、来信和第几次交付，旧凭证不指向不存在的回执', () => {
  const input = { projectId: 7, events: [mail, ...events], nextAfter: null }
  expect(parseEventPage(input, { projectId: 7 }).events).toHaveLength(3)
  const first = events[0]!
  expect(() => parseEvent({ ...first, source: events[1]!.source }, 7)).toThrow()
  expect(() => parseEvent({ ...mail, eventId: 'CLIENT_TASK-1' }, 7)).toThrow()
  expect(() => parseEvent(first, 8)).toThrow()
  expect(
    parseEvent(
      { ...first, status: 'LEGACY', source: mail.source, details: { ...first.details, attempt: null } },
      7,
    )?.status,
  ).toBe('LEGACY')
})
