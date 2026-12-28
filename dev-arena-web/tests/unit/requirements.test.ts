import { describe, it, expect } from 'vitest'
import { ApiError } from '../../src/api/http'
import {
  parseRequirement,
  parseExtraction,
  originalExchange,
  requirementSummary,
} from '../../src/api/requirements'
import { batchFor, requirementCode, reviewBody, type Requirement } from '../../src/requirements'

const draft: Requirement = {
  id: 31,
  projectId: 7,
  title: '可提前预约的日期范围',
  description: '今天到第 7 天可预约。',
  kind: 'CONSTRAINT',
  status: 'DRAFT',
  version: 1,
  sourceSessionId: 'booking',
  sourceSequenceNo: 4,
  sourceMessageId: 84,
  sourceQuote: '含首尾两天。',
  createdAt: '2026-12-28T02:00:00Z',
  updatedAt: '2026-12-28T02:00:00Z',
}
const batch = {
  sessionId: 'booking',
  created: [draft],
  createdCount: 1,
  duplicateCount: 2,
  extractedThrough: 4,
  processedRounds: 1,
  hasMore: false,
}

describe('需求提取契约', () => {
  it('使用服务端批次大小，按两条消息一轮计算，空会话没有待提取问答', () => {
    const session = { sessionId: 'booking', title: null, latestSequence: 34, extractedThrough: 10 }
    expect(batchFor(session, 8)).toEqual({ total: 17, analyzed: 5, pending: 12, next: 8 })
    expect(batchFor(session, 20)?.next).toBe(12)
    expect(batchFor({ ...session, latestSequence: 0, extractedThrough: 0 }, 10)?.pending).toBe(0)
    for (const bad of [{ latestSequence: 33 }, { extractedThrough: 7 }, { extractedThrough: 36 }])
      expect(batchFor({ ...session, ...bad }, 10)).toBeUndefined()
  })
  it('只保留界面所需字段，兼容没有来源的旧需求', () => {
    expect(parseRequirement({ ...draft, internal: '隐藏' }, 7, 31)).toEqual(draft)
    const legacy = {
      ...draft,
      sourceMessageId: null,
      sourceSessionId: null,
      sourceQuote: null,
      sourceSequenceNo: null,
    }
    expect(parseRequirement(legacy, 7)).toEqual(legacy)
    expect(requirementCode(31)).toBe('REQ-031')
    expect(requirementCode(1001)).toBe('REQ-1001')
  })
  it.each([
    { projectId: 8 },
    { id: 32 },
    { version: 0 },
    { kind: '__proto__' },
    { status: 'constructor' },
    { sourceMessageId: Number.MAX_SAFE_INTEGER + 1 },
    { sourceSessionId: 'a/b' },
    { updatedAt: '无效时间' },
  ])('不显示项目、编号或格式有误的数据 %o', (change) => {
    expect(() => parseRequirement({ ...draft, ...change }, 7, 31)).toThrow()
  })
  it('允许没有新消息与只有重复候选的批次', () => {
    expect(parseExtraction(batch, 7, 'booking')).toMatchObject({
      created: [draft],
      duplicates: 2,
      through: 4,
      processed: 1,
    })
    const empty = { ...batch, created: [], createdCount: 0 }
    expect(parseExtraction(empty, 7, 'booking').duplicates).toBe(2)
    expect(
      parseExtraction({ ...empty, processedRounds: 0, duplicateCount: 0 }, 7, 'booking').processed,
    ).toBe(0)
  })
  it('拒绝错误会话、非本批的消息、数量不符或初始状态错误', () => {
    for (const invalid of [
      { sessionId: 'other' },
      { createdCount: 0 },
      { extractedThrough: 3 },
      { hasMore: 'false' },
      { created: [draft, draft], createdCount: 2 },
    ]) {
      expect(() => parseExtraction({ ...batch, ...invalid }, 7, 'booking')).toThrow()
    }
    for (const patch of [
      { sourceSessionId: 'other' },
      { sourceSequenceNo: 2 },
      { sourceSequenceNo: 3 },
      { sourceSequenceNo: 6 },
      { sourceMessageId: null },
      { sourceQuote: null },
      { version: 2 },
      { status: 'CONFIRMED' },
    ]) {
      expect(() =>
        parseExtraction({ ...batch, created: [{ ...draft, ...patch }] }, 7, 'booking'),
      ).toThrow()
    }
  })
  it('缺失证据和非法会话在请求前拦截', async () => {
    const signal = new AbortController().signal
    await expect(originalExchange({ ...draft, sourceQuote: null }, signal)).rejects.toMatchObject({
      code: 'SOURCE_MISMATCH',
    })
    await expect(requirementSummary(7, '../other', signal)).rejects.toMatchObject({
      code: 'CONVERSATION_NOT_FOUND',
    })
  })
})
describe('人工审核', () => {
  it('提交原版本、实际修改的字段和去除首尾空白的原因', () => {
    const edit = {
      ...draft,
      title: '  七天内预约 ',
      description: ' ' + draft.description,
      version: 6,
      sourceQuote: '伪造原话',
    }
    expect(reviewBody(draft, 'edit', ' 精简标题 ', edit)).toEqual({
      version: 1,
      reason: '精简标题',
      title: '七天内预约',
    })
    expect(reviewBody(draft, 'confirm', ' ', edit)).toEqual({ version: 1 })
    expect(reviewBody({ ...draft, version: 2, status: 'CONFIRMED' }, 'reopen', '二次核实')).toEqual({
      version: 2,
      reason: '二次核实',
    })
  })
  it('拒绝无效状态转换、空理由和超长字段', () => {
    const reviewed: Requirement = { ...draft, status: 'REJECTED' }
    for (const action of ['edit', 'confirm', 'reject'] as const)
      expect(() => reviewBody(reviewed, action, '原因')).toThrow(ApiError)
    expect(() => reviewBody(draft, 'reopen', '原因')).toThrow(ApiError)
    expect(() => reviewBody(reviewed, 'reopen', '　')).toThrow(ApiError)
    expect(() => reviewBody(draft, 'reject', '\n ')).toThrow(ApiError)
    expect(() => reviewBody(draft, 'confirm', '长'.repeat(501))).toThrow(ApiError)
    for (const change of [
      {},
      { title: '  ' },
      { description: ' ' },
      { title: '长'.repeat(201) },
      { description: '长'.repeat(1001) },
    ]) {
      expect(() => reviewBody(draft, 'edit', '原因', { ...draft, ...change })).toThrow(ApiError)
    }
  })
})
