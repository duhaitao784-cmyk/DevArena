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
