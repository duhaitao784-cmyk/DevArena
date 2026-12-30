import { describe, expect, it } from 'vitest'
import {
  matchesSummary,
  parseFeedback,
  parseReportPage,
  parseReviewReport,
  reportLimit,
} from '../../src/api/projectFeedback'
import { feedbackDocument, practiceLink, reportMark } from '../../src/projectFeedback'
import { room } from '../acceptance-data'
import {
  assessment,
  empty,
  warning,
  unsupported,
  withFailure,
  runId,
  anchor,
} from '../project-score-data'
import {
  reportKey,
  savedReport,
  reviewFeedback,
  skippedFeedback,
  reportPage,
  reference,
} from '../project-feedback-data'

describe('评审和评分依据', () => {
  it('保留执行时的报告、快照、证据路径和小数范围，可以原样下载再读', () => {
    const r = savedReport()
    const stored = parseReviewReport(r, room, r.reportId)
    expect(
      matchesSummary(parseReportPage(reportPage([r]), { projectId: room.id }).reports[0]!, stored),
    ).toBe(true)
    expect(feedbackDocument(stored, stored.createdAt)).toEqual(r)
    expect(reportMark(stored.feedback.assessment)).toBe('80.39 – 100')
    expect(practiceLink(stored.feedback, 'INCIDENT_RESULTS').to).toEqual({
      view: 'incidents',
      review: '1',
      asOfRunId: anchor,
    })
    expect(practiceLink(stored.feedback, 'ACCEPTANCE_CHECKS').to).toEqual({ view: 'acceptance', runId })
    expect(practiceLink(stored.feedback, 'SOURCE_TRACE').to).toEqual({
      view: 'requirements',
      preset: 'CONFIRMED',
    })
    expect(feedbackDocument(stored)).not.toHaveProperty('createdAt')
  })
  it.each(['deepseek', 'openai'])('识别真实来源 %s ，保留正式评分和原始优先级', (provider) => {
    const sample = reviewFeedback(withFailure(), true)
    const result = parseFeedback({ ...sample, provider }, room, 'LIVE')
    expect(result.provider).toBe(provider)
    expect(result.nextSteps[0]?.goal).toBe('复现失败的演练')
    expect(reportMark(result.assessment)).toBe('90.20')
  })
  it.each([empty(), warning(), unsupported(), unsupported(true)])(
    '只允许跳过 $status，不得冒充已保存的报告',
    (score) => {
      const project = { ...room, scenarioId: score.scenarioId }
      const skipped = skippedFeedback(score, true)
      expect(parseFeedback(skipped, project, 'LIVE').status).toBe('SKIPPED')
      expect(() => parseFeedback({ ...skipped, provider: 'deepseek' }, project)).toThrow()
      expect(() =>
        parseFeedback({ ...skipped, nextSteps: reviewFeedback().nextSteps }, project),
      ).toThrow()
      expect(() =>
        parseReviewReport({ ...savedReport(), feedback: skipped }, project, reportKey()),
      ).toThrow()
    },
  )
  it.each([
    ['角色', { agentId: 'client' }],
    ['来源', { provider: 'openai' }],
    ['模式', { mode: 'AUTO' }],
    ['状态', { status: 'SKIPPED' }],
    ['无建议', { nextSteps: [] }],
    ['摘要', { summary: '  ' }],
    ['假分数', { assessment: { ...assessment(), score: 100 } }],
    ['跨项目', { assessment: { ...assessment(), projectId: 8 } }],
    ['报告引用', { assessment: { ...assessment(), scenarioRevision: 999 } }],
  ])('拒绝无效字段 %s', (_, bad) => {
    expect(() => parseFeedback({ ...reviewFeedback(), ...bad }, room)).toThrow()
  })
  it('模型不能改变优先级、依据、出处、指标或补充未计分的事项', () => {
    const data = reviewFeedback()
    const first = data.nextSteps[0]!
    for (const changes of [
      { priority: 0 },
      { priority: 2 },
      { priority: 1.1 },
      { metric: 'OTHER' },
      { evidence: '已通过全部练习' },
      { source: 'https://example.invalid/' },
      { source: first.source.replace('/7/', '/42/') },
      { goal: ' ' },
      { verify: null },
      reference(data.assessment, 'CHANGE_RESOLUTION'),
    ]) {
      expect(() => parseFeedback({ ...data, nextSteps: [{ ...first, ...changes }] }, room)).toThrow()
    }
    expect(() =>
      parseFeedback({ ...data, nextSteps: [first, { ...first, priority: 2 }] }, room),
    ).toThrow()
    const items = (
      ['TURN_ANALYSIS', 'INCIDENT_RESULTS', 'REQUIREMENT_REVIEW', 'ACCEPTANCE_CHECKS'] as const
    ).map((key, i) => ({ ...first, ...reference(data.assessment, key), priority: i + 1 }))
    expect(() => parseFeedback({ ...data, nextSteps: items }, room)).toThrow()
  })
  it('优点可以为空，但不得重复同一维度或使用仍未通过的指标', () => {
    const d = reviewFeedback()
    expect(parseFeedback({ ...d, strengths: [] }, room).strengths).toEqual([])
    const strength = (metric: Parameters<typeof reference>[1]) => ({
      ...reference(d.assessment, metric),
      comment: '值得保留。',
    })
    for (const strengths of [
      [strength('INCIDENT_RESULTS')],
      [strength('TURN_ANALYSIS'), strength('SOURCE_TRACE')],
      [...d.strengths, strength('ACCEPTANCE_CHECKS')],
    ])
      expect(() => parseFeedback({ ...d, strengths }, room)).toThrow()
    expect(() => parseFeedback(d, room, 'LIVE')).toThrow()
  })
})

describe('按项目核对历史报告', () => {
  const query = { projectId: room.id }
  it('列表按编号翻页，允许同一时刻、同一分值的不同报告', () => {
    const rows = Array.from({ length: reportLimit }, (_, i) => savedReport(i + 1))
    rows[0]!.createdAt = rows[1]!.createdAt
    const page = reportPage(rows, true)
    expect(parseReportPage(page, { ...query, mode: 'DEMO', status: 'PARTIAL' })).toEqual({
      reports: page.reports,
      nextAfter: page.nextAfter,
    })
    expect(() => parseReportPage(page, { ...query, after: rows[0]!.reportId })).toThrow()
    expect(() => parseReportPage(page, { ...query, status: 'SCORED' })).toThrow()
    expect(() => parseReportPage(page, { ...query, mode: 'LIVE' })).toThrow()
    expect(() => parseReportPage({ ...page, nextAfter: rows[0]!.reportId }, query)).toThrow()
    expect(() => parseReportPage(reportPage([...rows, savedReport(44)]), query)).toThrow()
    expect(() => parseReportPage(reportPage([rows[0]!, rows[0]!]), query)).toThrow()
    expect(() => parseReportPage({ ...page, projectId: 8 }, query)).toThrow()
  })
  it('不接受伪造的游标、状态、版本和倒置区间', () => {
    const page = reportPage([savedReport()])
    expect(() => parseReportPage({ ...page, nextAfter: reportKey() }, query)).toThrow()
    for (const changes of [
      { reportId: 'latest' },
      { createdAt: 'invalid' },
      { mode: 'string' },
      { provider: 'openai' },
      { rulesVersion: 'latest' },
      { score: 87 },
      { status: 'SCORED' },
      { status: 'NO_EVIDENCE' },
      { range: { minimum: 80, maximum: 75 } },
      { range: { minimum: 5, maximum: 101 } },
      { range: { minimum: 80.999, maximum: 100 } },
    ])
      expect(() =>
        parseReportPage({ ...page, reports: [{ ...page.reports[0], ...changes }] }, query),
      ).toThrow()
  })
  it('逐个核对报告编号、项目、格式、保存时间、评分版本、模式和结果', () => {
    const r = savedReport(),
      b = parseReportPage(reportPage([r]), query).reports[0]!
    for (const patch of [
      { formatVersion: 2 },
      { reportId: reportKey(2) },
      { projectId: 9 },
      { createdAt: 'invalid' },
    ])
      expect(() => parseReviewReport({ ...r, ...patch }, room, r.reportId)).toThrow()
    for (const patch of [
      { reportId: reportKey(3) },
      { mode: 'LIVE' as const },
      { provider: 'deepseek' as const },
      { rulesVersion: '2.0.0' },
      { score: 80 },
      { range: { minimum: 20, maximum: 90 } },
      { createdAt: savedReport(2).createdAt },
    ])
      expect(matchesSummary({ ...b, ...patch }, parseReviewReport(r, room, r.reportId))).toBe(false)
  })
})
