import type { ClientTask } from '../src/api/clientTasks'

export const letter: ClientTask = {
  id: 9,
  projectId: 7,
  kind: 'HOLIDAY',
  title: '寒假提前订座',
  message: '快放寒假了，能不能把提前预约的上限从 7 天改成 10 天？已经订好的座位会受影响吗？',
  baseChangeId: 0,
  fromDays: 7,
  toDays: 10,
  baselineRunId: 'b296751b-8c99-4435-b3b1-99d755d798cd',
  createdAt: '2027-01-01T03:10:10Z',
  hasReply: false,
  stage: 'RECEIVED',
}

export const ready: ClientTask = {
  ...letter,
  requestId: 35,
  requestStatus: 'APPROVED',
  requirementId: 12,
  stage: 'READY',
  deliveryRunId: '9253ab1b-7f10-4584-8e62-9f5ed5dc6cee',
}
export const delivered: ClientTask = {
  ...ready,
  stage: 'DELIVERED',
  deliveredAt: '2027-01-01T03:30:10Z',
}

export function inspection(pass = true, attempt = 1, runId = ready.deliveryRunId!) {
  const lastDay = { date: '2027-01-11', startTime: '09:00', endTime: '10:00' }
  const outside = { ...lastDay, date: '2027-01-12' }
  const ids = [
    'LAST_QUERY',
    'OUTSIDE_QUERY',
    'LAST_CREATE',
    'LAST_REPLAY',
    'OUTSIDE_CREATE',
    'CHECK_SAVED',
  ]
  const titles = ['最后一天查空位', '超限查询', '最后一天订座', '重复提交', '超限订座', '回查原单']
  return {
    projectId: 7,
    taskId: 9,
    requestId: 35,
    runId,
    fromDays: 7,
    toDays: 10,
    attempt,
    applicationVersion: '1.3.5',
    integrationVersion: 2,
    lastDay,
    outside,
    startedAt: '2027-01-01T03:30:09Z',
    completedAt: delivered.deliveredAt,
    status: pass ? 'PASSED' : 'REWORK',
    feedback: {
      source: 'DEMO',
      focus: pass ? 'ACCEPTED' : 'LAST_CREATE',
      message: pass
        ? '第 10 天能查也能订，重复提交拿到的是同一笔预约。'
        : '第 10 天能查到空位，提交时却提示超出预约范围。',
      nextStep: pass ? '可以回看交付记录。' : '请检查最后一天的下单。',
    },
    inspection: {
      checks: ids.map((id, i) => ({
        id,
        title: titles[i]!,
        slot: id.startsWith('OUTSIDE_') ? outside : lastDay,
        expected: '按约定响应',
        status: pass || i < 2 ? 'PASSED' : i === 2 ? 'FAILED' : 'SKIPPED',
        code: !pass && i === 2 ? 'OUTSIDE_BOOKING_WINDOW' : 'OK',
        actual:
          pass || i < 2 ? '符合预期' : i === 2 ? '422，所选时段不在可预约范围内' : '前置步骤未完成',
        durationMs: 5,
      })),
      cleanup: {
        status: pass ? 'VERIFIED' : 'NOT_NEEDED',
        verifiedCancelled: pass ? 1 : 0,
        seatCheck: pass ? 'AVAILABLE' : 'NOT_CHECKED',
        pending: [],
      },
      existingOrder: 'PASSED',
    },
  }
}
