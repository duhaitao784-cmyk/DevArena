import { delivered, inspection, letter, ready } from './client-task-data'
import { base, overview } from './project-review-data'

export const failed = inspection(false)
export const fixed = {
  ...inspection(true, 2, '26f7d094-0e1c-4c62-ac60-fbada54e8fee'),
  startedAt: '2027-01-01T03:50:09Z',
  completedAt: '2027-01-01T03:50:10Z',
}
export const closed = {
  ...delivered,
  deliveryRunId: fixed.runId,
  deliveredAt: fixed.completedAt,
  lastDelivery: fixed,
}

export function performance(passed = true) {
  const row = passed ? fixed : failed
  const task = {
    taskId: letter.id,
    title: letter.title,
    requestId: ready.requestId,
    fromDays: 7,
    toDays: 10,
    baselineRunId: letter.baselineRunId,
    stage: passed ? 'DELIVERED' : 'REWORK',
    deliveryRunId: passed ? row.runId : null,
    attempts: row.attempt,
    rework: 1,
    blocked: 0,
    cleanupReviews: 0,
    lastRunId: row.runId,
    lastStatus: row.status,
    blocker: null,
    existingOrder: 'PASSED',
    issues: [
      {
        check: 'LAST_CREATE',
        title: '最后一天订座',
        failed: { attempt: 1, runId: failed.runId },
        fixed: passed ? { attempt: 2, runId: fixed.runId } : null,
      },
    ],
  }
  return {
    projectId: 7,
    tasks: [task],
    totals: {
      received: 1,
      delivered: passed ? 1 : 0,
      legacy: 0,
      superseded: 0,
      attempts: row.attempt,
      rework: 1,
      blocked: 0,
      reviewing: 0,
      cleanupReviews: 0,
      evaluated: 1,
      firstPassed: 0,
      firstPassRate: 0,
      acceptanceRate: passed ? 100 : 0,
      issues: 1,
      resolved: passed ? 1 : 0,
      samplesPassed: passed ? 1 : 0,
    },
  }
}

export function withDelivery() {
  const review = overview()
  return { ...review, history: { ...review.history, acceptanceRuns: 3 }, delivery: performance() }
}
export function advice(passed = true) {
  return {
    performance: performance(passed),
    taskId: letter.id,
    goal: passed ? '把返工项补成回归测试' : '复现并修复返工项',
    evidence: passed ? '最后一天订座在第二次交付时通过。' : '第一次交付未通过。',
    action: '用最后一天同一空位验证查询与订座。',
    verify: '重新核对边界和清理结果。',
    question: '哪一条回归测试能在交付前发现同类问题？',
  }
}
export const mail = {
  eventId: 'CLIENT_TASK-9',
  type: 'CLIENT_TASK',
  occurredAt: letter.createdAt,
  title: '收到王经理来信 · 寒假提前订座',
  status: null,
  source: base + '/client-tasks',
  details: { taskId: letter.id, baselineRunId: letter.baselineRunId },
}
export const events = [failed, fixed].map((d) => ({
  eventId: 'CLIENT_DELIVERY-' + (100 + d.attempt),
  type: 'CLIENT_DELIVERY',
  occurredAt: d.startedAt,
  title: '寒假提前订座 · 第 ' + d.attempt + ' 次交付',
  status: d.status,
  source: base + '/client-tasks/9/deliveries/' + d.attempt,
  details: { taskId: letter.id, attempt: d.attempt, runId: d.runId },
}))
