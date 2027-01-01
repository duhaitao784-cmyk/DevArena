import { describe, expect, it } from 'vitest'
import { closedTask, deliverTask, parseTask } from '../../src/api/clientTasks'
import { delivered, letter, ready } from '../client-task-data'

describe('王经理来信', () => {
  it('允许未沟通直接提交，区分合格报告和已交付凭证', () => {
    expect(parseTask({ ...letter, sessionId: null, requestId: null }, 7)).toMatchObject(letter)
    expect(
      parseTask({ ...letter, sessionId: 'chat-42', hasReply: true, stage: 'CLARIFIED' }, 7).hasReply,
    ).toBe(true)
    expect(closedTask(parseTask(ready, 7))).toBe(false)
    expect(closedTask(parseTask(delivered, 7))).toBe(true)
    expect(closedTask(parseTask({ ...letter, stage: 'SUPERSEDED' }, 7))).toBe(true)
  })
  it('拒绝错项目、错会话、无效目标和未获批准的交付', () => {
    for (const change of [
      { projectId: 8 },
      { stage: 'IGNORED' },
      { title: '' },
      { message: ' ' },
      { id: 0 },
      { baselineRunId: '?' },
      { fromDays: 10 },
      { toDays: 31 },
      { baseChangeId: -1 },
      { hasReply: true },
      { sessionId: '../other' },
      { stage: 'CLARIFIED', sessionId: 'empty' },
      { stage: 'MAPPING' },
      { stage: 'PENDING' },
      { stage: 'REJECTED' },
      { stage: 'RETEST' },
      { stage: 'DELIVERED' },
      { requestId: 5 },
    ])
      expect(() => parseTask({ ...letter, ...change }, 7)).toThrow()
    for (const change of [
      { deliveryRunId: null },
      { deliveryRunId: letter.baselineRunId },
      { deliveryRunId: 'invalid' },
      { requestStatus: 'PENDING' },
      { requestStatus: 'REJECTED' },
      { requirementId: null },
      { requestId: null },
      { baseChangeId: 35 },
      { deliveredAt: delivered.deliveredAt },
      { stage: 'RETEST' },
    ])
      expect(() => parseTask({ ...ready, ...change }, 7)).toThrow()
    expect(() => parseTask({ ...delivered, deliveredAt: null }, 7)).toThrow()
  })
  it('未到交付阶段时不发请求', async () => {
    for (const task of [letter, delivered])
      await expect(deliverTask(task)).rejects.toMatchObject({ code: 'INVALID_REQUEST' })
  })
})
