import { describe, it, expect } from 'vitest'
import { parseReportComparison, verifyComparisonDocument } from '../../src/api/reportComparison'
import { parseReportSummary } from '../../src/api/projectFeedback'
import { reportPair, selectedPair, signed } from '../../src/reportComparison'
import { room } from '../acceptance-data'
import { advice } from '../delivery-performance-data'
import { reportKey, reportBrief } from '../project-feedback-data'
import { assessment, metric, withFailure } from '../project-score-data'
import {
  comparison,
  completed,
  doc,
  documentText,
  formal,
  pairOf,
  scopeChange,
  type Analysis,
} from '../report-comparison-data'

const parse = (c: Analysis) => parseReportComparison(c, room, pairOf(c))

describe('先后顺序和分值口径', () => {
  it('只允许两个不同的完整编号', () => {
    const a = reportKey(2),
      b = reportKey(1)
    expect(reportPair(a, b)).toEqual({ fromReportId: a, toReportId: b })
    for (const id of [a, '', b.toUpperCase(), [b], null, undefined, ' ' + b, '../' + b])
      expect(reportPair(a, id)).toBeUndefined()
  })
  it('同一毫秒保存的报告按分页位置排序，选择顺序和编号大小不参与排序', () => {
    const { a, b } = formal()
    const newest = parseReportSummary({
      ...reportBrief(b),
      reportId: reportKey(1),
      createdAt: a.createdAt,
    })
    const old = parseReportSummary(reportBrief(a))
    const all = [newest, old]
    for (const picks of [
      [old.reportId, newest.reportId],
      [newest.reportId, old.reportId],
    ])
      expect(selectedPair(all, picks)).toEqual({ from: old, to: newest })
    expect(selectedPair(all, [old.reportId, old.reportId])).toBeUndefined()
    expect(selectedPair(all, [old.reportId, reportKey(25)])).toBeUndefined()
  })
  it('百分制 +9.80 与原始分 +8.33 分开核对，跨评审方式不影响评分', () => {
    const { result } = formal()
    const c = parse(result)
    expect(c.scoreDelta).toBe(9.8)
    expect(c.minimumDelta).toBeNull()
    expect(c.delta).toEqual({ earned: 8.33, lost: -8.33, pending: 0, applicable: 0 })
    expect(c.progress.improved[0]?.id).toBe('INCIDENT_RESULTS')
    expect(c.from.provider).toBe('demo')
    expect(c.to.provider).toBe('deepseek')
    expect([9.8, -8.33, 0].map(signed)).toEqual(['+9.80', '-8.33', '0'])
  })
  it('正式成绩相同时保留零，其他差值留空', () => {
    const c = parse(comparison(doc(1, completed()), doc(2, completed(), true)))
    expect(c.scoreDelta).toBe(0)
    expect(c.maximumDelta).toBeNull()
    expect(c.progress.improved).toEqual([])
  })
  it('两次都是待评时区分上下限，失分和待评可以指向同一项', () => {
    const c = parse(
      comparison(doc(1, assessment()), doc(2, withFailure(true)), 'PARTIAL_RANGES', {
        INCIDENT_RESULTS: 'NEW_LOSS',
      }),
    )
    expect(c.scoreDelta).toBeNull()
    expect([c.minimumDelta, c.maximumDelta]).toEqual([0, -9.81])
    expect(c.progress.regressed).toHaveLength(0)
    expect(c.progress.failed).toHaveLength(1)
    expect(c.progress.pending).toEqual(c.progress.failed)
  })
  it('评分范围扩大时不能把下限降低当成明确退步', () => {
    const c = parse(
      comparison(doc(1, assessment()), doc(2, scopeChange()), 'SCOPE_CHANGED', {
        CHANGE_RESOLUTION: 'SCOPE_CHANGED',
      }),
    )
    expect(c.delta).toEqual({ earned: 0, lost: 0, pending: 15, applicable: 15 })
    expect([c.scoreDelta, c.minimumDelta, c.maximumDelta]).toEqual([null, null, null])
    expect(c.progress.pending).toHaveLength(2)
    expect(c.progress.regressed).toHaveLength(0)
  })
  it('正式分转为待评、待评转正式分都没有可比总分差', () => {
    const a = doc(1, assessment()),
      b = doc(2, completed()),
      c = doc(3, assessment())
    const done = parse(comparison(a, b, 'NOW_SCORED', { INCIDENT_RESULTS: 'IMPROVED' }))
    const reopened = parse(comparison(b, c, 'NOW_PARTIAL', { INCIDENT_RESULTS: 'MORE_PENDING' }))
    expect(done.to.score).toBe(100)
    expect(reopened.to.range?.minimum).toBe(80.39)
    for (const r of [done, reopened])
      expect([r.scoreDelta, r.minimumDelta, r.maximumDelta]).toEqual([null, null, null])
    expect(reopened.progress.regressed).toHaveLength(0)
  })
  it('区分退步、部分通过和单纯依据变化，允许维度及指标重排', () => {
    const regressed = parse(
      comparison(doc(1, completed()), doc(2, withFailure()), 'FINAL_SCORES', {
        INCIDENT_RESULTS: 'REGRESSED',
      }),
    )
    expect(regressed.scoreDelta).toBe(-9.8)
    expect(regressed.progress.regressed).toEqual(regressed.progress.failed)
    const sample = withFailure()
    metric(sample, 'REQUIREMENT_REVIEW').detail = '原有需求已完成审核。'
    sample.dimensions.reverse().forEach((d) => d.items.reverse())
    const c = parse(
      comparison(doc(3, assessment()), doc(4, sample), 'NOW_SCORED', {
        INCIDENT_RESULTS: 'MIXED',
        REQUIREMENT_REVIEW: 'EVIDENCE_CHANGED',
      }),
    )
    expect(c.dimensions[0]?.items[0]?.change).toBe('MIXED')
    expect(c.progress.improved).toHaveLength(0)
    expect(c.progress.failed).toHaveLength(1)
  })
})

describe('拒绝与快照冲突的对比', () => {
  const corruptions: Record<string, (c: Analysis) => void> = {
    项目编号: (c) => {
      c.projectId++
    },
    场景版本: (c) => {
      c.scenarioRevision++
    },
    冒用另一份报告: (c) => {
      c.from.reportId = reportKey(1)
    },
    报告来源路径: (c) => {
      c.to.source = 'https://example.invalid/'
    },
    评审来源: (c) => {
      c.to.mode = 'DEMO'
    },
    适用分值: (c) => {
      c.from.points.applicable++
    },
    正式成绩: (c) => {
      c.to.score = 99
    },
    错误评分范围: (c) => {
      c.basis = 'SCOPE_CHANGED'
    },
    伪造进步: (c) => {
      c.progress.improved = ['SOURCE_TRACE']
    },
    重复进步: (c) => {
      c.progress.improved.push('INCIDENT_RESULTS')
    },
    遗漏失分: (c) => {
      c.progress.failed.push('SOURCE_TRACE')
    },
    缺少维度: (c) => {
      c.dimensions.pop()
    },
    总变化: (c) => {
      c.delta.lost = 0
    },
    正式成绩差: (c) => {
      c.scoreDelta = 8.33
    },
    待评差值: (c) => {
      c.minimumDelta = 0
    },
    维度变化: (c) => {
      c.dimensions[3]!.delta.earned = 0
    },
    指标变化: (c) => {
      c.dimensions[3]!.items[0]!.delta.pending = 1
    },
    方向和计数: (c) => {
      c.dimensions[3]!.items[0]!.change = 'UNCHANGED'
      c.progress.improved = []
    },
    来源和证据: (c) => {
      c.dimensions[0]!.items[0]!.before.source = 'https://example.invalid/'
    },
    验收编号: (c) => {
      c.to.verification.latestRunId = reportKey(91)
    },
    演练目录: (c) => {
      c.to.verification.incidents.catalogRevision++
    },
    建议顺序: (c) => {
      c.nextSteps[0]!.priority = 2
    },
    引用另一份的证据: (c) => {
      c.nextSteps[0]!.evidence = '其他评审'
    },
    空建议: (c) => {
      c.nextSteps = []
    },
  }
  it.each(Object.keys(corruptions))('检查%s', (key) => {
    const { result } = formal()
    const pair = pairOf(result)
    corruptions[key]!(result)
    expect(() => parseReportComparison(result, room, pair)).toThrow()
  })
  it('按列表所选快照核对保存时间和分数', () => {
    const { a, b, result } = formal()
    const expected = { from: parseReportSummary(reportBrief(a)), to: parseReportSummary(reportBrief(b)) }
    const pair = pairOf(result)
    expect(parseReportComparison(result, room, pair, expected).scoreDelta).toBe(9.8)
    expected.to.score = 99
    expect(() => parseReportComparison(result, room, pair, expected)).toThrow()
    expected.to.score = 100
    result.to.createdAt = result.from.createdAt
    expect(() => parseReportComparison(result, room, pair, expected)).toThrow()
  })
})

describe('Markdown 附件', () => {
  const { result } = formal()
  const check = parse(result)
  const raw = documentText(result)
  const verify = (text: string, type = 'text/markdown;charset=UTF-8') =>
    verifyComparisonDocument(text, type, check)
  it('原始响应和 Windows 换行可用', () => {
    expect(() => verify(raw)).not.toThrow()
    expect(() => verify(raw.replaceAll('\n', '\r\n'))).not.toThrow()
  })
  it('对比新旧评审时核对交付快照归属、返工数与建议，旧的一侧保持空白', () => {
    const sample = advice(true)
    const current = parse({ ...result, to: Object.assign({}, result.to, { delivery: sample }) })
    const section = [
      '## 甲方交付表现',
      '',
      '仅对照两次评审时保存的记录。',
      '',
      '### 前一份',
      '',
      '这份评审未保存交付快照。',
      '',
      '### 后一份',
      '',
      '收到 1 封来信，已交付 1 封，其中旧版凭证 0 封。专项试订 2 次，返工 1 次，待核实 0 次，验收中 0 次。',
      '',
      '首次通过 0 / 1，最终通过 1 / 1，问题已解决 1 / 1。',
      '',
      '- ' + sample.evidence,
      '- **' + sample.goal + '**　' + sample.action,
      '- ' + sample.verify,
      '- ' + sample.question,
      '',
      '## 维度分值',
    ].join('\n')
    const text = raw.replace('## 维度分值', section)
    const download = (content: string) => verifyComparisonDocument(content, 'text/markdown', current)
    expect(() => download(text)).not.toThrow()
    expect(() => download(raw)).toThrow()
    expect(() => verify(text)).toThrow()
    for (const part of ['### 前一份', '未保存', '返工 1', '已解决 1', sample.goal, sample.question]) {
      expect(() => download(text.replace(part, '其他'))).toThrow()
    }
    const practice = {
      taskId: sample.taskId,
      check: 'LAST_CREATE',
      state: 'FIXED',
      action: '试订最后一天，核对 HTTP 201。',
      verify: '确认预约号和清理结果。',
    }
    const newer = parse({
      ...result,
      to: Object.assign({}, result.to, { delivery: { ...sample, practice } }),
    })
    const withPractice = text.replace(
      sample.question,
      [
        sample.question,
        '- **回归练习**　最后一天订座 · 已修复',
        '- ' + practice.action,
        '- ' + practice.verify,
      ].join('\n'),
    )
    const verifyExercise = (content: string) => verifyComparisonDocument(content, 'text/markdown', newer)
    expect(() => verifyExercise(withPractice)).not.toThrow()
    expect(() => verifyExercise(text)).toThrow()
    expect(() => download(withPractice)).toThrow()
    for (const part of ['最后一天订座 · 已修复', practice.action, practice.verify]) {
      expect(() => verifyExercise(withPractice.replace(part, '其他'))).toThrow()
    }
    const regression = {
      total: 1,
      verified: 0,
      failed: 0,
      blocked: 0,
      pending: 1,
      stale: 1,
      repeated: 1,
      cleanupReviews: 0,
      advice: '请按新规则重新验证。',
    }
    const summary = parse({
      ...result,
      to: Object.assign({}, result.to, { delivery: { ...sample, practice, regression } }),
    })
    const full = withPractice.replace(
      practice.verify,
      [
        practice.verify,
        '- **回归清单**　共 1 项，已验证 0 项，失败 0 项，阻塞 0 项，待验证 1 项',
        '- 旧结论 1 项，反复失败 1 项，清理待核实 0 项',
        '- ' + regression.advice,
      ].join('\n'),
    )
    const verifyList = (content: string) => verifyComparisonDocument(content, 'text/markdown', summary)
    expect(() => verifyList(full)).not.toThrow()
    expect(() => verifyExercise(full)).toThrow()
    expect(() => verifyList(withPractice)).toThrow()
    for (const part of ['已验证 0 项', '旧结论 1 项', '反复失败 1 项', regression.advice])
      expect(() => verifyList(full.replace(part, '其他'))).toThrow()
  })
  it('只接受 Markdown，核对项目、版本、两份来源和评审正文', () => {
    expect(() => verify(raw, 'text/html')).toThrow()
    for (const [a, b] of [
      ['# 项目 7', '# 项目 8'],
      ['规则 1.0.2', '规则 1.0.3'],
      ['demo | 90.20 分', 'demo | 100.00 分'],
      ['76.67 / 85', '76.67 / 100'],
      ['00.007Z', '00.008Z'],
      ['| deepseek |', '| demo |'],
      [result.summary, '另一份对比'],
      ['## 指标变化与依据', '新的标题'],
      ['复查同一业务行为', '其他建议'],
      ['通过 3 题', '通过 2 题'],
      ['有进步', '有退步'],
      [result.from.source, result.to.source],
      [result.to.source, result.from.source],
    ] as const)
      expect(() => verify(raw.replace(a, b))).toThrow()
    expect(() => verify(raw + '\n另一个文档')).toThrow()
  })
  it('按后端行内转义规则核对文本', () => {
    const c = parse(formal().result)
    c.nextSteps[0]!.goal = '  记录 [ A | B ]\n与 <条件>  '
    const escaped = raw.replace('保留回归验证依据', '记录 \\[ A \\| B \\] 与 \\<条件\\>')
    expect(() => verifyComparisonDocument(escaped, 'text/markdown', c)).not.toThrow()
    expect(() => verifyComparisonDocument(raw, 'text/markdown', c)).toThrow()
  })
})
