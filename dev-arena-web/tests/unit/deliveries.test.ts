import { describe, expect, it } from 'vitest'
import { parseTask } from '../../src/api/clientTasks'
import { parseDelivery } from '../../src/api/deliveries'
import { parseWindow, matchesWindow } from '../../src/practice'
import { delivered, inspection, ready } from '../client-task-data'

describe('交付回执的证据核对', () => {
  it('保留旧交付，区分重交、返工、处理中与未确认的清理', () => {
    expect(parseTask(delivered, 7).lastDelivery).toBeUndefined()
    const failed = inspection(false)
    const request = { ...ready, deliveryRunId: null }
    expect(
      parseTask({ ...request, stage: 'REWORK', lastDelivery: failed }, 7).lastDelivery?.feedback?.focus,
    ).toBe('LAST_CREATE')
    const waiting = {
      ...failed,
      status: 'REVIEWING',
      inspection: null,
      completedAt: null,
      feedback: null,
    }
    expect(
      parseTask({ ...request, stage: 'REVIEWING', lastDelivery: waiting }, 7).lastDelivery?.status,
    ).toBe('REVIEWING')
    const stopped = {
      ...failed,
      status: 'BLOCKED',
      inspection: null,
      feedback: { ...failed.feedback, focus: 'INTERRUPTED' },
    }
    expect(parseTask({ ...request, stage: 'BLOCKED', lastDelivery: stopped }, 7).stage).toBe('BLOCKED')
    const fixed = {
      ...ready,
      deliveryRunId: '12fbb39e-f5a3-4eca-a56b-57e22371a682',
      lastDelivery: failed,
    }
    expect(parseTask(fixed, 7).stage).toBe('READY')
    expect(parseTask({ ...delivered, lastDelivery: inspection() }, 7).lastDelivery?.status).toBe(
      'PASSED',
    )
    const caution = {
      ...failed,
      status: 'BLOCKED',
      feedback: { ...failed.feedback, focus: 'CLEANUP' },
      inspection: {
        ...failed.inspection,
        cleanup: { ...failed.inspection.cleanup, status: 'REVIEW_REQUIRED' },
      },
    }
    expect(parseDelivery(caution, ready).inspection?.cleanup.status).toBe('REVIEW_REQUIRED')
  })
  it('拒绝错项目、错来信、错审批和被改写的通过结论', () => {
    const item = inspection()
    for (const change of [
      { projectId: 2 },
      { taskId: 8 },
      { requestId: 34 },
      { toDays: 9 },
      { fromDays: 8 },
      { runId: ready.baselineRunId },
      { attempt: 0 },
      { status: 'REWORK' },
      { status: 'BLOCKED' },
      { completedAt: null },
      { inspection: null },
      { feedback: null },
      { feedback: { ...item.feedback, source: 'LIVE' } },
      { feedback: { ...item.feedback, comment: '注入' } },
      { outside: item.lastDay },
      { inspection: inspection(false).inspection },
      { inspection: { ...item.inspection, existingOrder: 'FAILED' } },
      { inspection: { ...item.inspection, checks: item.inspection.checks.slice(1) } },
      {
        inspection: {
          ...item.inspection,
          cleanup: { ...item.inspection.cleanup, status: 'REVIEW_REQUIRED' },
        },
      },
    ]) {
      expect(() => parseDelivery({ ...item, ...change }, ready)).toThrow()
    }
    for (const task of [
      { ...ready, lastDelivery: item },
      { ...ready, lastDelivery: inspection(false) },
      { ...delivered, lastDelivery: inspection(false) },
      { ...ready, stage: 'BLOCKED', deliveryRunId: null },
    ]) {
      expect(() => parseTask(task, 7)).toThrow()
    }
  })
  it('单独核对旧单样本，旧八项自测仍可读取', () => {
    const raw = {
      suiteVersion: '2',
      buildId: 'a1234567890bcdef',
      maxDaysAhead: 10,
      results: {
        YESTERDAY: 'PASSED',
        PAST_TODAY: 'PASSED',
        NOW: 'PASSED',
        LATER_TODAY: 'PASSED',
        TOMORROW: 'PASSED',
        LAST_EVENING: 'PASSED',
        FIRST_OUTSIDE: 'PASSED',
        BOTH_ACTIONS: 'PASSED',
      },
    }
    const old = parseWindow(raw, 'study-room')
    const current = parseWindow({ ...raw, existingOrders: { 7: 'PASSED', 10: 'ERROR' } }, 'study-room')
    expect(current?.existingOrders?.['7']).toBe('PASSED')
    expect(matchesWindow(old, current)).toBe(false)
    for (const existingOrders of [
      {},
      { 0: 'PASSED' },
      { 31: 'PASSED' },
      { 7: 'MISSING' },
      { '01': 'FAILED' },
      [],
    ])
      expect(() => parseWindow({ ...raw, existingOrders }, 'study-room')).toThrow()
  })
})
