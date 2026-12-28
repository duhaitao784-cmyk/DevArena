import { describe, expect, it } from 'vitest'
import { compareVersions, parseChange } from '../../src/api/changes'
import { parseVersion } from '../../src/api/requirements'
import { ApiError } from '../../src/api/http'
import {
  decisionBody,
  differences,
  highlightChange,
  matchesProposal,
  proposalBody,
  requestCode,
  type ChangeRequest,
  type Proposal,
} from '../../src/changes'
import type { Requirement } from '../../src/requirements'

const time = '2026-12-28T02:31:00Z'
const before = { title: '取消时限', description: '提前 30 分钟', kind: 'PREFERENCE' as const }
const item: Requirement = {
  ...before,
  projectId: 7,
  id: 12,
  version: 2,
  status: 'CONFIRMED',
  sourceQuote: '原始采访',
  sourceMessageId: 2,
  sourceSessionId: 'first',
  sourceSequenceNo: 2,
  createdAt: time,
  updatedAt: time,
}
const form: Proposal = {
  content: { ...before, description: ' 提前 20 分钟 ' },
  reason: ' 试点 ',
  impact: ' 重测边界 ',
}
const application: ChangeRequest = {
  id: 31,
  projectId: 7,
  requirementId: 12,
  baseVersion: 2,
  before,
  proposed: { ...before, description: '提前 20 分钟' },
  reason: '试点',
  impact: '重测边界',
  createdAt: time,
  decidedAt: null,
  appliedVersion: null,
  status: 'PENDING',
  decisionReason: null,
  sourceSessionId: null,
  sourceMessageId: null,
  sourceQuote: null,
  sourceSequenceNo: null,
}

describe('申请与审批', () => {
  it('只发送基准版本及实际改动，原始访谈不会代替协商依据', () => {
    const minimal = {
      version: 2,
      requirementId: 12,
      description: '提前 20 分钟',
      reason: '试点',
      impact: '重测边界',
    }
    expect(proposalBody(item, form)).toEqual(minimal)
    expect(
      proposalBody(item, { ...form, evidence: { id: 65, answer: '可以商量。', quote: '可以商量' } }),
    ).toEqual({ ...minimal, sourceMessageId: 65, sourceQuote: '可以商量' })
    expect(item).toMatchObject({ description: '提前 30 分钟', version: 2 })
    expect(requestCode(31)).toBe('CR-031')
  })
  it('回查核对原版本、提案、影响和协商依据，不靠标题或申请编号判断一致', () => {
    const data = proposalBody(item, form)
    expect(matchesProposal(item, data, application)).toBe(true)
    for (const identity of [
      { projectId: 8 },
      { requirementId: 99 },
      { baseVersion: 1 },
      { before: { ...before, description: '提前 45 分钟' } },
      { proposed: { ...before, description: '提前 25 分钟' } },
      { reason: '其他理由' },
      { impact: '无需重测' },
    ])
      expect(matchesProposal(item, data, { ...application, ...identity })).toBe(false)
    const cited = proposalBody(item, {
      ...form,
      evidence: { id: 51, answer: '可以商量', quote: '可以商量' },
    })
    const record = {
      ...application,
      sourceMessageId: 51,
      sourceQuote: '可以商量',
      sourceSessionId: 'beta',
      sourceSequenceNo: 4,
    }
    expect(matchesProposal(item, cited, record)).toBe(true)
    expect(matchesProposal(item, cited, { ...record, sourceMessageId: 53 })).toBe(false)
    expect(matchesProposal(item, cited, { ...record, sourceQuote: '商量' })).toBe(false)
  })
  it('拒绝未确认需求、未改变内容、空白或超长的原因和影响', () => {
    expect(() => proposalBody({ ...item, status: 'DRAFT' }, form)).toThrow(ApiError)
    expect(() => proposalBody({ ...item, status: 'REJECTED' }, form)).toThrow(ApiError)
    for (const bad of [
      { content: before },
      { reason: '  ' },
      { impact: '\n' },
      { reason: '长'.repeat(501) },
      { impact: '长'.repeat(1001) },
    ])
      expect(() => proposalBody(item, { ...form, ...bad })).toThrow(ApiError)
  })
  it('拒绝拼接引文、未选择回答、空白片段及超长原文', () => {
    const evidence = { id: 4, answer: '只能引用连续原文。', quote: '连续原文' }
    for (const bad of [
      { id: 0 },
      { id: Infinity },
      { quote: '　' },
      { quote: '引用原文' },
      { answer: '长'.repeat(620), quote: '长'.repeat(601) },
    ])
      expect(() => proposalBody(item, { ...form, evidence: { ...evidence, ...bad } })).toThrow(ApiError)
  })
  it('审批绑定申请的基准版本，禁止传入申请正文、借用变更原因或处理已结束申请', () => {
    expect(decisionBody(application, 'approve', ' ')).toEqual({ version: 2 })
    expect(decisionBody(application, 'reject', ' 影响客流 ')).toEqual({ version: 2, reason: '影响客流' })
    expect(() => decisionBody(application, 'reject', '  ')).toThrow(ApiError)
    expect(() => decisionBody(application, 'approve', '长'.repeat(501))).toThrow(ApiError)
    expect(() => decisionBody({ ...application, status: 'APPROVED' }, 'reject', '重复处理')).toThrow(
      ApiError,
    )
  })
  it('检查申请记录的关联编号及状态，过滤未公开的扩展字段', () => {
    expect(
      parseChange({ ...application, extra: '隐藏', before: { ...before, internal: true } }, 7, 12, 31),
    ).toEqual(application)
    const approved = { ...application, status: 'APPROVED', decidedAt: time, appliedVersion: 3 }
    expect(parseChange(approved, 7)).toEqual(approved)
    const rejected = { ...application, status: 'REJECTED', decidedAt: time, decisionReason: '暂缓' }
    expect(parseChange(rejected, 7)).toEqual(rejected)
    for (const invalid of [
      { ...approved, appliedVersion: 4 },
      { ...rejected, decisionReason: null },
      { ...rejected, appliedVersion: 3 },
      { ...approved, decidedAt: null },
    ])
      expect(() => parseChange(invalid, 7)).toThrow()
  })
  it.each([
    { projectId: 8 },
    { id: 32 },
    { requirementId: 13 },
    { baseVersion: -1 },
    { status: '__proto__' },
    { before: null },
    { proposed: before },
    { sourceMessageId: 2 },
    { sourceQuote: '孤立的引文' },
    { appliedVersion: 3 },
    { decisionReason: '尚未批准' },
    { decidedAt: time },
  ])('拒绝损坏或错配的待审申请 %o', (override) => {
    expect(() => parseChange({ ...application, ...override }, 7, 12, 31)).toThrow()
  })
})
describe('历史追溯与版本对比', () => {
  it('旧快照没有申请编号也可读，拒绝其他项目或其他需求的快照', () => {
    const version = {
      version: 2,
      changeType: 'CONFIRMED',
      reason: null,
      snapshot: item,
      createdAt: time,
    }
    expect(parseVersion(version, item, 2).changeRequestId).toBeUndefined()
    expect(parseVersion({ ...version, changeRequestId: 31 }, item, 2).changeRequestId).toBe(31)
    expect(() => parseVersion(version, item, 3)).toThrow()
    expect(() => parseVersion({ ...version, changeRequestId: -1 }, item)).toThrow()
    for (const change of [{ projectId: 8 }, { id: 42 }, { version: 3 }])
      expect(() => parseVersion({ ...version, snapshot: { ...item, ...change } }, item)).toThrow()
  })
  it('无效区间在发送请求前拦截', async () => {
    for (const [fromVersion, toVersion] of [
      [2, 2],
      [3, 1],
      [-1, 3],
      [1.1, 2],
      [1, Infinity],
    ] as const)
      await expect(
        compareVersions({ projectId: 7, id: 12, fromVersion, toVersion }, new AbortController().signal),
      ).rejects.toMatchObject({ code: 'INVALID_REQUEST' })
  })
  it('只对照四个业务字段，版本号、更新时间和无关字段不制造差异', () => {
    const next = { ...item, updatedAt: '2026-12-29T00:00:00Z', version: 7 }
    expect(differences(item, next)).toEqual([])
    expect(differences(item, { ...next, status: 'DRAFT', kind: 'FACT' })).toEqual([
      { field: 'kind', before: 'PREFERENCE', after: 'FACT' },
      { field: 'status', before: 'CONFIRMED', after: 'DRAFT' },
    ])
  })
  it('多处改动只高亮实际变化的数字，保留中间完全相同的文字', () => {
    const diff = highlightChange('提前 30 分钟，限 15 人', '提前 20 分钟，限 10 人')
    expect(diff.left.filter((p) => p.changed).map((p) => p.text)).toEqual(['30', '15'])
    expect(diff.right.filter((p) => p.changed).map((p) => p.text)).toEqual(['20', '10'])
  })
  it.each([
    ['', '新增'],
    ['删除', ''],
    ['保持不变', '保持不变'],
    ['晚间☕️ 20:00', '中午🧋 12:00'],
    ['同词同词同词', '同词同词'],
    ['<b>标题</b>\\n描述', '<b>名称</b>\\n描述'],
    ['时'.repeat(1001), '新规则'],
  ])('高亮后可以逐字还原左右原文（第 %# 组）', (a, b) => {
    const result = highlightChange(a, b)
    expect(result.left.map((row) => row.text).join('')).toBe(a)
    expect(result.right.map((row) => row.text).join('')).toBe(b)
  })
})
