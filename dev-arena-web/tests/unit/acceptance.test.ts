import { describe, expect, it } from 'vitest'
import { learnerAddress, validApplicationVersion, missingCapabilities } from '../../src/integration'
import { asSummary, beforeRun, runKey } from '../../src/acceptance'
import { parseConnection, parseContract, updateConnection } from '../../src/api/integration'
import { parseReport, parseSuite, parseSummary, runAcceptance } from '../../src/api/acceptance'
import { parseComparison } from '../../src/api/acceptanceComparison'
import {
  connected,
  contract,
  failed,
  fixedComparison,
  fresh,
  needsReview,
  receipt,
  required,
  room,
  suite,
  summary,
} from '../acceptance-data'

describe('应用绑定与清单', () => {
  it('统一回环地址，不扩大后端允许的地址格式', () => {
    expect(learnerAddress(' HTTP://LOCALHOST:1024/ ')).toBe('http://127.0.0.1:1024')
    expect(learnerAddress('http://127.0.0.1:65535')).toBe('http://127.0.0.1:65535')
    for (const input of [
      'localhost:8081',
      'https://localhost:8081',
      'http://localhost:08081',
      'http://localhost:1023',
      'http://localhost:65536',
      'http://localhost',
      'http://localhost:8081/manifest',
      'http://localhost:8081?q=x',
      'http://user@localhost:8081',
      'http://127.0.0.1:8081#other',
      'http://example.org:8081',
      'http://127.1:8081',
      'http://[::1]:8081',
    ])
      expect(learnerAddress(input)).toBeUndefined()
  })
  it('应用版本允许构建号并限制格式', () => {
    for (const value of ['1', '0.3.0+qa', 'a'.repeat(64), 'v1_2-rc'])
      expect(validApplicationVersion(value)).toBe(true)
    for (const value of ['.1', 'a b', 'a'.repeat(65), '', '/abc'])
      expect(validApplicationVersion(value)).toBe(false)
  })
  it('只在当前协议的必备能力齐全后放行，通知能力选填', () => {
    const current = parseConnection(connected(), room)
    expect(parseContract(contract, room)).toEqual(contract)
    expect(parseSuite(suite)).toEqual(suite)
    expect(beforeRun(current, contract, suite)).toBeUndefined()
    expect(beforeRun(fresh(), contract, suite)).toMatch(/绑定/)
    expect(beforeRun(current, undefined, suite)).toBeTruthy()
    expect(beforeRun(current, contract, undefined)).toBeTruthy()
    expect(beforeRun(connected(2, [...required, 'UNKNOWN']), contract, suite)).toMatch(/协议/)
    const missing = connected(2, required.slice(0, 3))
    expect(missingCapabilities(required, missing.manifest)).toEqual(['CANCEL_RESERVATION'])
    expect(beforeRun(missing, contract, suite)).toMatch(/取消预约/)
  })
  it('未启用、未就绪或已归档时写操作不发请求', async () => {
    const invalid = { code: 'INVALID_REQUEST' }
    await expect(updateConnection(room, fresh(), 'check')).rejects.toMatchObject(invalid)
    await expect(
      updateConnection(room, fresh(), 'bind', 'http://example.org:8081'),
    ).rejects.toMatchObject(invalid)
    await expect(
      updateConnection(room, connected(), 'bind', 'http://localhost:8081'),
    ).rejects.toMatchObject(invalid)
    await expect(runAcceptance(room, fresh(), suite)).rejects.toMatchObject(invalid)
    await expect(runAcceptance(room, connected(2, []), suite)).rejects.toMatchObject(invalid)
    await expect(
      runAcceptance({ ...room, status: 'ARCHIVED' }, connected(), suite),
    ).rejects.toMatchObject(invalid)
  })
  it('解绑后保留非零接入版本号，快照不透传多余字段', () => {
    expect(parseConnection({ ...fresh(7), hidden: 'extra' }, room)).toEqual(fresh(7))
    expect(parseConnection(connected(2, []), room).manifest?.capabilities).toEqual([])
    expect(
      parseConnection(
        {
          ...connected(),
          status: 'FAILED',
          errorCode: 'CONNECTION_FAILED',
          message: '连接失败',
          manifest: null,
        },
        room,
      ).manifest,
    ).toBeNull()
  })
  it.each([
    { projectId: 8 },
    { status: 'UNCHECKED' },
    { version: 0 },
    { version: -1 },
    { baseUrl: 'https://example.org' },
    { manifest: null },
    { errorCode: 'INVALID' },
    { checkedAt: null },
    { durationMs: -1 },
    { status: '__proto__' },
  ])('快照状态与内容不一致时拒绝渲染 %o', (patch) => {
    expect(() => parseConnection({ ...connected(), ...patch }, room)).toThrow()
  })
  it('拒绝过期场景、无效协议和重复能力或用例', () => {
    for (const patch of [{ protocolVersion: 2 }, { scenarioId: 'tea-shop' }, { scenarioRevision: 3 }]) {
      expect(() => parseContract({ ...contract, ...patch }, room)).toThrow()
      expect(() =>
        parseConnection({ ...connected(), manifest: { ...connected().manifest, ...patch } }, room),
      ).toThrow()
    }
    expect(() => parseContract({ ...contract, manifestPath: 'https://example.org' }, room)).toThrow()
    expect(() => parseConnection(connected(2, ['CREATE', 'CREATE']), room)).toThrow()
    expect(() => parseSuite({ ...suite, cases: [] })).toThrow()
    expect(() => parseSuite({ ...suite, cases: [...suite.cases, suite.cases[0]] })).toThrow()
  })
})
describe('验收证据与清理', () => {
  it('结果以检查状态为准，预期的 409 也能通过，清理待复核不能算通过', () => {
    for (const r of [receipt(), failed(), needsReview()]) {
      expect(parseReport(r, room, r.runId)).toEqual(r)
      expect(asSummary(r)).toEqual(parseSummary(summary(r), room))
      expect(runKey(r.runId)).toBe(true)
      expect(() => parseReport(r, room, receipt(9).runId)).toThrow()
    }
    const blocked = needsReview()
    expect(blocked.passed).toBe(blocked.total)
    expect(blocked.cleanup.pending[0]?.reservationId).toBeNull()
    expect(() => parseReport({ ...blocked, status: 'PASSED' }, room)).toThrow()
    const mixed = failed()
    mixed.cleanup = blocked.cleanup
    expect(parseReport(mixed, room).status).toBe('FAILED')
  })
  it('不接受不完整或含路径的验收编号', () => {
    for (const bad of [
      '',
      '123',
      null,
      [],
      [receipt().runId],
      receipt().runId + '/coverage',
      'compare',
      '../../',
    ])
      expect(runKey(bad)).toBe(false)
  })
  it.each([
    { projectId: 8 },
    { scenarioRevision: 5 },
    { scenarioId: 'tea-shop' },
    { runId: 'foo' },
    { total: 4 },
    { status: 'FAILED' },
    { status: 'SKIPPED' },
    { integrationVersion: -1 },
    { durationMs: '1' },
    { passed: 2, skipped: 1 },
  ])('验收摘要和详情都检查标识、状态与数量 %o', (patch) => {
    expect(() => parseReport({ ...receipt(), ...patch }, room)).toThrow()
    expect(() => parseSummary({ ...summary(receipt()), ...patch }, room)).toThrow()
  })
  it('报告中的检查项、计数和清理回执相互印证', () => {
    const r = receipt()
    for (const patch of [
      { checks: [] },
      { checks: [r.checks[0], r.checks[0], r.checks[1]] },
      { checks: failed().checks },
      { cleanup: { ...r.cleanup, seatCheck: 'NOT_AVAILABLE' } },
      { cleanup: { ...r.cleanup, pending: needsReview().cleanup.pending } },
      { cleanup: null },
    ])
      expect(() => parseReport({ ...r, ...patch }, room)).toThrow()
    const unselected = {
      ...failed(),
      seatId: null,
      cleanup: { status: 'NOT_NEEDED', seatCheck: 'NOT_CHECKED', pending: [], verifiedCancelled: 0 },
    }
    expect(parseReport(unselected, room).seatId).toBeNull()
  })
  it('只保留回执协议字段，不透传其他内容到下载文件', () => {
    const valid = receipt()
    expect(
      parseReport(
        {
          ...valid,
          privateNote: 'skip',
          checks: valid.checks.map((c) => ({ ...c, privateNote: 'skip' })),
        },
        room,
      ),
    ).toEqual(valid)
  })
  it('对照两轮原件，区分修复和恢复，校验清理差异和结果码', () => {
    const first = failed(),
      last = receipt(2)
    const change = fixedComparison()
    expect(parseComparison(change, room, first, last)).toMatchObject({
      fixed: 1,
      regressed: 0,
      unchanged: 1,
      cleanupChanged: true,
    })
    for (const patch of [
      { from: change.to },
      { passedDelta: 1 },
      { regressed: 1 },
      { cleanupChanged: false },
      { differences: [] },
      { differences: [{ ...change.differences[0], change: 'RESUMED' }, change.differences[1]] },
      {
        differences: [
          { ...change.differences[0], after: { ...last.checks[1], code: 'OTHER' } },
          change.differences[1],
        ],
      },
    ])
      expect(() => parseComparison({ ...change, ...patch }, room, first, last)).toThrow()
  })
})
