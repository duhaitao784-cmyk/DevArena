import { describe, expect, it } from 'vitest'
import { getReview, parseReview, reviewDocument, verifyDocument } from '../../src/api/incidentReview'
import { matchesReviewSource, previousChange, type IncidentReview } from '../../src/incidentReview'
import { receipt, room } from '../acceptance-data'
import { blocked, drill, duplicate } from '../incident-data'
import { freshReview, markdown, partial, recovery, reviewed } from '../incident-review-data'

const signal = new AbortController().signal
const anchor = drill().runId
const mime = 'text/markdown;charset=UTF-8'

describe('综合复盘范围', () => {
  it('当前复盘只保留摘要、建议和公开证据，执行次数与题数独立', () => {
    const data = recovery()
    const raw = {
      ...data,
      plan: 'private',
      incidents: data.incidents.map((t) => ({ ...t, attempts: ['private'] })),
      recommendations: data.recommendations.map((r) => ({ ...r, callbackToken: 'private' })),
    }
    expect(parseReview(raw, room)).toEqual(data)
  })
  it('没有基准验收与没有目录是两个状态', () => {
    const fresh = freshReview()
    expect(parseReview(fresh, room)).toEqual(fresh)
    const empty = {
      ...fresh,
      status: 'NO_CATALOG',
      catalogRevision: null,
      total: 0,
      notRun: 0,
      incidents: [],
      recommendations: [],
    }
    expect(parseReview(empty, room)).toEqual(empty)
    expect(() => parseReview({ ...empty, status: 'PASSED' }, room)).toThrow()
  })
  it('历史只接受请求的截止点，不能被当前结果、异项目或异场景替换', () => {
    const old = partial('AS_OF')
    expect(parseReview(old, room, anchor)).toEqual(old)
    for (const raw of [
      partial(),
      { ...old, projectId: 42 },
      { ...old, scenarioRevision: 1 },
      { ...old, baseline: { ...old.baseline, scenarioId: 'other' } },
      { ...old, asOfRunId: drill(2).runId },
      { ...old, incidents: partial().incidents },
    ])
      expect(() => parseReview(raw, room, anchor)).toThrow()
    expect(() => parseReview(old, room)).toThrow()
    expect(() => parseReview({ ...old, asOfRunId: drill(2).runId }, room, drill(2).runId)).toThrow()
  })
  it('原目录缺失时没有分母，禁止虚构未执行题或整套通过', () => {
    const old = partial('RECORDED_ONLY')
    expect(parseReview(old, room, anchor)).toEqual(old)
    for (const changes of [
      { status: 'PASSED' },
      { total: 1 },
      { notRun: 0 },
      { incidents: partial('AS_OF').incidents },
    ])
      expect(() => parseReview({ ...old, ...changes }, room, anchor)).toThrow()
  })
  it('没有警告时正确接收通过、失败、已触发但阻塞和仅部分完成', () => {
    const full: IncidentReview = {
      ...partial(),
      status: 'PASSED',
      runCount: 3,
      passed: 3,
      notRun: 0,
      triggered: 3,
      incidents: [1, 2, 3].map((i) => reviewed(drill(i))),
      recommendations: [],
    }
    expect(parseReview(full, room)).toEqual(full)
    const failure = {
      ...full,
      passed: 2,
      failed: 1,
      status: 'FAILED',
      incidents: [
        { ...reviewed(duplicate(1)), cleanupStatus: 'VERIFIED', cleanupReviewCount: 0 },
        ...full.incidents.slice(1),
      ],
      recommendations: [{ kind: 'FIX', incidentId: 'booking-01', runId: anchor, advice: '检查重放。' }],
    }
    expect(parseReview(failure, room)).toEqual(failure)
    const waiting = {
      ...failure,
      status: 'BLOCKED',
      failed: 0,
      blocked: 1,
      incidents: [
        { ...reviewed(drill()), status: 'BLOCKED', code: 'QUERY_UNAVAILABLE' },
        ...full.incidents.slice(1),
      ],
      recommendations: [{ ...failure.recommendations[0], kind: 'INVESTIGATE' }],
    }
    expect(parseReview(waiting, room)).toEqual(waiting)
    expect(parseReview(partial(), room).status).toBe('PARTIAL')
  })
  it('清理警告是唯一阻塞原因时无需重复生成排查建议', () => {
    const data = recovery()
    const second = data.incidents[1]!
    Object.assign(second, {
      code: 'CLEANUP_REQUIRED',
      cleanupStatus: 'REVIEW_REQUIRED',
      cleanupReviewCount: 1,
    })
    data.cleanupReviewCount++
    data.recommendations[1]!.kind = 'CLEANUP'
    expect(parseReview(data, room)).toEqual(data)
  })
  it.each([
    'passed',
    'failed',
    'blocked',
    'total',
    'notRun',
    'runCount',
    'triggered',
    'cleanupReviewCount',
  ] as const)('拒绝与逐题证据不符的 %s', (key) => {
    const data = recovery()
    expect(() => parseReview({ ...data, [key]: data[key]! + 1 }, room)).toThrow()
  })
  it('保护历史警告和上一份结论，拒绝给其他题目、错误报告或缺少证据的建议', () => {
    const data = recovery(),
      [first, second, third] = data.incidents
    const [warning, issue] = data.recommendations
    for (const changes of [
      { status: 'BLOCKED' },
      { incidents: [first, first, third] },
      { incidents: [{ ...first, previous: null }, second, third] },
      {
        incidents: [{ ...first, previous: { ...first!.previous, change: 'UNCHANGED' } }, second, third],
      },
      { incidents: [{ ...first, evidence: [] }, second, third] },
      { incidents: [first, second, { ...third, runId: anchor.replace('00000001', '00000005') }] },
      { recommendations: [issue] },
      { recommendations: [warning, warning, issue] },
      { recommendations: [{ ...warning, runId: first!.runId }, issue] },
      { recommendations: [{ ...warning, runId: second!.runId }, issue] },
      { recommendations: [{ ...warning, runId: anchor }, issue] },
      { recommendations: [warning, { ...issue, kind: 'FIX' }] },
      { recommendations: [warning, { ...issue, incidentId: 'missing' }] },
    ])
      expect(() => parseReview({ ...data, ...changes }, room)).toThrow()
  })
  it('不把无效地址参数送往服务端', async () => {
    for (const invalid of ['', null, '../runs', [anchor, anchor], anchor + '?view=other'])
      await expect(getReview(room, invalid, signal)).rejects.toMatchObject({ code: 'INVALID_REQUEST' })
    await expect(reviewDocument({ ...room, id: 8 }, partial(), signal)).rejects.toMatchObject({
      code: 'INVALID_REQUEST',
    })
  })
})

describe('原报告核对', () => {
  it('区分修复、退化、状态或原因变化和结论相同', () => {
    expect(previousChange(duplicate(), drill())).toBe('RECOVERED')
    expect(previousChange(drill(), duplicate())).toBe('REGRESSED')
    expect(previousChange(drill(), blocked())).toBe('CHANGED')
    expect(previousChange(blocked(), { ...blocked(), code: 'TIMEOUT' })).toBe('CHANGED')
    expect(previousChange(drill(), drill(1, 6))).toBe('UNCHANGED')
  })
  it('只认同一基准下的最新、上次或指定清理报告', () => {
    const data = recovery(),
      latest = drill(1, 6),
      warning = duplicate()
    for (const report of [latest, warning, blocked(), drill(3)])
      expect(matchesReviewSource(data, report)).toBe(true)
    for (const report of [
      drill(),
      { ...latest, projectId: 8 },
      { ...latest, catalogRevision: 1 },
      { ...latest, triggered: false },
      { ...latest, startedAt: 'other' },
      { ...latest, baseline: { ...latest.baseline, acceptanceRunId: receipt(4).runId } },
      { ...warning, cleanup: latest.cleanup },
      { ...warning, code: 'other' },
    ])
      expect(matchesReviewSource(data, report)).toBe(false)
  })
  it('即便警告早于前一次重跑，仍需打开对应的原始记录', () => {
    const data = recovery(),
      latest = data.incidents[0]!
    latest.runCount++
    data.runCount++
    latest.previous = { runId: anchor, status: 'PASSED', code: 'RETRY_VERIFIED', change: 'UNCHANGED' }
    expect(parseReview(data, room)).toEqual(data)
    expect(matchesReviewSource(data, duplicate())).toBe(true)
    expect(matchesReviewSource(data, drill(1, 5))).toBe(false)
    expect(matchesReviewSource(data, drill())).toBe(true)
  })
})

describe('服务端 Markdown', () => {
  it('允许当前复盘按截止点导出历史口径，兼容 CRLF 和 Markdown 转义', () => {
    verifyDocument(markdown, mime, partial())
    verifyDocument(markdown.replaceAll('\n', '\r\n'), 'Text/Markdown; charset=UTF-8', partial('AS_OF'))
  })
  it('拒绝伪装的 HTML、异项目、错误基准、错误截止点、缺题或原报告错位', () => {
    expect(() => verifyDocument(markdown, 'text/html', partial())).toThrow()
    for (const body of [
      '<html>SPA</html>',
      markdown.replace('项目 7', '项目 70'),
      markdown.replace('v3', 'v4'),
      markdown.replace('接入版本 2', '接入版本 3'),
      markdown.replace(receipt(5).runId, receipt(4).runId),
      markdown.replace(anchor, blocked().runId),
      markdown.replace('报告 ' + anchor, '报告 ' + blocked().runId),
      markdown.split('## booking-03')[0]!,
      markdown.replace('未执行 2', '未执行 0'),
    ])
      expect(() => verifyDocument(body, mime, partial())).toThrow(/范围不一致/)
  })
  it('首份演练之前预检变化也阻止静默导出', () => {
    const data = freshReview()
    const body = [
      '# 项目 7 · 故障演练复盘',
      '场景 study-room v4 · 演练目录 v3',
      '## 结论',
      data.summary,
      '## 建议处理顺序',
      '请先绑定学员应用。',
      ...data.incidents.map(
        (t) => '## ' + t.incidentId + ' · ' + t.title + '\n\n**未执行**　NOT\\_BOUND',
      ),
    ].join('\n\n')
    verifyDocument(body, mime, data)
    expect(() =>
      verifyDocument(body.replace('请先绑定学员应用。', '应用已连接。'), mime, data),
    ).toThrow()
  })
})
