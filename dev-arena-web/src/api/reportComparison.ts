import {
  changes,
  comparisonBases,
  progressKeys,
  reportPair,
  type ReportPair,
  type SelectedPair,
} from '../reportComparison'
import type { Points, ScoreItem } from '../projectScore'
import { differentWindow } from '../bookingRules'
import { member, requiredText } from './catalog'
import { checks, parseDeliveryAdvice, practiceStates } from './deliveryPerformance'
import { ApiError, request } from './http'
import { parseNextSteps, parseReportSummary, type ReportSummary } from './projectFeedback'
import { record } from './projectReview'
import { parseProjectScore } from './projectScore'
import { positive, type Project } from './projects'

function check(ok: unknown): asserts ok {
  if (!ok) throw new Error('对比与所选报告的评分或证据不符')
}

function reportsUrl(projectId: number) {
  return '/projects/' + positive(projectId) + '/review/reports'
}

const hundredths = (n: number) => Math.round(n * 100)
function difference(before: number, after: number) {
  return (hundredths(after) - hundredths(before)) / 100
}
function delta(raw: unknown, before: Points, after: Points) {
  const data = record(raw)
  check(before.weight === after.weight)
  function field(k: 'earned' | 'lost' | 'pending' | 'applicable') {
    const value = difference(before[k], after[k])
    check(data[k] === value)
    return value
  }
  return {
    earned: field('earned'),
    lost: field('lost'),
    pending: field('pending'),
    applicable: field('applicable'),
  }
}

function parts(value: unknown) {
  check(Array.isArray(value))
  return value.map(record)
}

function sameReport(actual: ReportSummary, expected: ReportSummary) {
  return (
    actual.reportId === expected.reportId &&
    Date.parse(actual.createdAt) === Date.parse(expected.createdAt) &&
    actual.mode === expected.mode &&
    actual.provider === expected.provider &&
    actual.rulesVersion === expected.rulesVersion &&
    actual.status === expected.status &&
    actual.score === expected.score &&
    actual.range?.minimum === expected.range?.minimum &&
    actual.range?.maximum === expected.range?.maximum
  )
}

// 对比响应按维度给出两列依据。分列交给已有的评分快照解析器，沿用各自的权重与验证编号。
function snapshot(
  data: Record<string, unknown>,
  project: Project,
  side: 'from' | 'to',
  id: string,
  expected?: ReportSummary,
) {
  const raw = record(data[side])
  const info = parseReportSummary({ ...raw, rulesVersion: data.rulesVersion })
  const source = '/api/v1' + reportsUrl(project.id) + '/' + id
  check(info.reportId === id && raw.source === source && (!expected || sameReport(info, expected)))
  const key = side === 'from' ? 'before' : 'after'
  const dimensions = parts(data.dimensions).map((d) => ({
    id: d.id,
    title: d.title,
    points: d[key],
    items: parts(d.items).map((i) => ({ ...record(i[key]), id: i.id, title: i.title })),
  }))
  const assessment = parseProjectScore(
    {
      projectId: data.projectId,
      scenarioId: data.scenarioId,
      scenarioRevision: data.scenarioRevision,
      rulesVersion: data.rulesVersion,
      status: info.status,
      score: info.score,
      range: info.range,
      verification: raw.verification,
      points: raw.points,
      dimensions,
      findings: [],
    },
    project,
  )
  return { ...info, source, assessment, delivery: parseDeliveryAdvice(raw.delivery, project) }
}
export type ComparedReport = ReturnType<typeof snapshot>

function metric(raw: Record<string, unknown>, before: ScoreItem, after: ScoreItem) {
  const change = member(changes, raw.change)
  const diff = delta(raw.delta, before.points, after.points)
  const a = before.counts,
    b = after.counts
  check((change === 'SCOPE_CHANGED') === (diff.applicable !== 0))
  if (!a || !b) check(a !== b || change === 'UNCHANGED')
  else {
    // 核对标记的方向，尤其不能将分母改变或新增待评误报为进步、退步。
    const gain = diff.earned,
      loss = diff.lost
    const mixed = gain > 0 && loss > 0
    const failed = !mixed && loss > 0 && b.missed > a.missed
    const regressed = failed && gain < 0 && b.met < a.met
    const improved = !mixed && gain > 0 && b.met > a.met && b.missed <= a.missed
    check(
      (change === 'MIXED') === mixed &&
        (change === 'REGRESSED') === regressed &&
        (change === 'NEW_LOSS') === (failed && !regressed) &&
        (change === 'IMPROVED') === improved,
    )
    if (!mixed && !failed && !improved) {
      const unchanged =
        before.state === after.state &&
        before.detail === after.detail &&
        a.met === b.met &&
        a.missed === b.missed &&
        a.pending === b.pending
      check(
        change === (diff.pending > 0 ? 'MORE_PENDING' : unchanged ? 'UNCHANGED' : 'EVIDENCE_CHANGED'),
      )
    }
  }
  return { id: after.id, title: after.title, before, after, change, delta: diff }
}

export function parseReportComparison(
  raw: unknown,
  project: Project,
  pair: ReportPair,
  expected?: SelectedPair,
) {
  check(reportPair(pair.fromReportId, pair.toReportId))
  const data = record(raw)
  const from = snapshot(data, project, 'from', pair.fromReportId, expected?.from)
  const to = snapshot(data, project, 'to', pair.toReportId, expected?.to)
  const a = from.assessment,
    b = to.assessment
  const av = a.verification,
    bv = b.verification
  check(
    !av.acceptance ||
      !bv.acceptance ||
      (av.acceptance.suiteVersion === bv.acceptance.suiteVersion &&
        !differentWindow(av.acceptance, bv.acceptance)),
  )
  check(av.incidents && bv.incidents && av.incidents.catalogRevision === bv.incidents.catalogRevision)
  const dimensions = parts(data.dimensions).map((d, index) => {
    const old = a.dimensions[index]!,
      now = b.dimensions[index]!
    return {
      id: now.id,
      title: now.title,
      before: old.points,
      after: now.points,
      delta: delta(d.delta, old.points, now.points),
      items: parts(d.items).map((i, j) => metric(i, old.items[j]!, now.items[j]!)),
    }
  })
  const all = dimensions.flatMap((d) => d.items)
  const flags = record(data.progress)
  const progress = {
    improved: all.filter((i) => i.change === 'IMPROVED'),
    regressed: all.filter((i) => i.change === 'REGRESSED'),
    failed: all.filter((i) => i.after.counts?.missed),
    pending: all.filter((i) => i.after.state === 'WAITING' || i.after.state === 'PARTIAL'),
  }
  for (const key of progressKeys) {
    const fields = flags[key]
    check(
      Array.isArray(fields) &&
        fields.length === progress[key].length &&
        progress[key].every((i) => fields.includes(i.id)),
    )
  }
  const basis = member(comparisonBases, data.basis)
  const scope = all.some((i) => i.change === 'SCOPE_CHANGED')
  check(
    basis ===
      (scope
        ? 'SCOPE_CHANGED'
        : from.range
          ? to.range
            ? 'PARTIAL_RANGES'
            : 'NOW_SCORED'
          : to.range
            ? 'NOW_PARTIAL'
            : 'FINAL_SCORES'),
  )
  const scoreDelta = basis === 'FINAL_SCORES' ? difference(from.score!, to.score!) : null
  const minimumDelta =
    basis === 'PARTIAL_RANGES' ? difference(from.range!.minimum, to.range!.minimum) : null
  const maximumDelta =
    basis === 'PARTIAL_RANGES' ? difference(from.range!.maximum, to.range!.maximum) : null
  check(
    data.scoreDelta === scoreDelta &&
      data.minimumDelta === minimumDelta &&
      data.maximumDelta === maximumDelta,
  )
  check(Array.isArray(data.notes))
  return {
    projectId: project.id,
    from,
    to,
    basis,
    scoreDelta,
    minimumDelta,
    maximumDelta,
    delta: delta(data.delta, a.points, b.points),
    summary: requiredText(data.summary),
    notes: data.notes.map(requiredText),
    progress,
    dimensions,
    nextSteps: parseNextSteps(data.nextSteps, b),
  }
}
export type ReportComparison = ReturnType<typeof parseReportComparison>

function options(projectId: number, pair: ReportPair, signal: AbortSignal) {
  const params = reportPair(pair.fromReportId, pair.toReportId)
  if (!params) throw new ApiError('INVALID_REQUEST', '请选择两份不同的评审报告。')
  return { url: reportsUrl(projectId) + '/compare', params, signal }
}

export async function getReportComparison(
  project: Project,
  pair: ReportPair,
  signal: AbortSignal,
  expected?: SelectedPair,
) {
  return (
    await request(options(project.id, pair, signal), (raw) =>
      parseReportComparison(raw, project, pair, expected),
    )
  ).data
}

// 复用服务端的 Markdown 附件，只校验身份、方向和正文，浏览器不渲染模型文本。
function plain(value: string) {
  return value
    .replace(/[\p{Cc}\p{Z}]+/gu, ' ')
    .trim()
    .replace(/[\\`*_\[\]()<>!#|~&$]/g, '\\$&')
}
function gradeMatches(row: string, report: ComparedReport) {
  const [, time, provider, grade, earned, lost, pending] = row.slice(2, -2).split(' | ')
  const p = report.assessment.points
  const marks = report.range ? [report.range.minimum, report.range.maximum] : [report.score!]
  const numbers = grade
    ?.match(/^(\d+(?:\.\d{1,2})?)(?: 至 (\d+(?:\.\d{1,2})?))? 分$/)
    ?.slice(1)
    .filter((v) => v !== undefined)
  return (
    time &&
    Date.parse(time) === Date.parse(report.createdAt) &&
    provider === report.provider &&
    numbers?.length === marks.length &&
    numbers.every((v, index) => Number(v) === marks[index]) &&
    earned === p.earned + ' / ' + p.applicable &&
    lost === String(p.lost) &&
    pending === String(p.pending)
  )
}

function deliveryMatches(section: string, report: ComparedReport) {
  const advice = report.delivery
  if (!advice) return section === '这份评审未保存交付快照。'
  const t = advice.performance.totals
  const practice = advice.practice
  const list = advice.regression
  const exercise = practice
    ? [
        '- **回归练习**　' + checks[practice.check] + ' · ' + practiceStates[practice.state],
        '- ' + plain(practice.action),
        '- ' + plain(practice.verify),
      ]
    : []
  if (list)
    exercise.push(
      `- **回归清单**　共 ${list.total} 项，已验证 ${list.verified} 项，失败 ${list.failed} 项，阻塞 ${list.blocked} 项，待验证 ${list.pending} 项`,
      `- 旧结论 ${list.stale} 项，反复失败 ${list.repeated} 项，清理待核实 ${list.cleanupReviews} 项`,
      '- ' + plain(list.advice),
    )
  const counts =
    `收到 ${t.received} 封来信，已交付 ${t.delivered} 封，其中旧版凭证 ${t.legacy} 封。` +
    `专项试订 ${t.attempts} 次，返工 ${t.rework} 次，待核实 ${t.blocked} 次，验收中 ${t.reviewing} 次。`
  const issues = t.issues ? `，问题已解决 ${t.resolved} / ${t.issues}` : ''
  const rates = t.evaluated
    ? `首次通过 ${t.firstPassed} / ${t.evaluated}，最终通过 ${t.delivered - t.legacy} / ${t.evaluated}${issues}。\n\n`
    : ''
  return (
    section ===
    counts +
      '\n\n' +
      rates +
      [
        '- ' + plain(advice.evidence),
        '- **' + plain(advice.goal) + '**　' + plain(advice.action),
        '- ' + plain(advice.verify),
        '- ' + plain(advice.question),
        ...exercise,
      ].join('\n')
  )
}

export function verifyComparisonDocument(content: string, type: unknown, result: ReportComparison) {
  if (typeof type !== 'string' || !/^text\/markdown(?:\s*;|$)/i.test(type))
    throw new ApiError('INVALID_RESPONSE', '没有收到 Markdown 成长报告，请检查后端连接。')
  const { projectId, from, to, summary, nextSteps } = result
  const a = to.assessment
  const body = content.replaceAll('\r\n', '\n').trimEnd()
  const lines = body.split('\n')
  const headings = lines.filter((l) => l.startsWith('## '))
  const grades = lines.filter((l) => /^\| [前后] \| /.test(l))
  const hasDelivery = !!(from.delivery || to.delivery)
  const delivery = body.match(
    /\n## 甲方交付表现\n[^#]*\n### 前一份\n\n([\s\S]*?)\n+### 后一份\n\n([\s\S]*?)\n+## 维度分值\n/,
  )
  if (
    grades.length !== 2 ||
    !grades[0]?.startsWith('| 前 | ') ||
    !grades[1]?.startsWith('| 后 | ') ||
    !gradeMatches(grades[0], from) ||
    !gradeMatches(grades[1], to) ||
    !body.startsWith(
      '# 项目 ' +
        projectId +
        ' · 评审进步分析\n\n场景 ' +
        plain(a.scenarioId) +
        ' v' +
        a.scenarioRevision +
        ' · 评分规则 ' +
        plain(a.rulesVersion) +
        '\n\n**' +
        summary +
        '**\n',
    ) ||
    (hasDelivery &&
      (headings.shift() !== '## 甲方交付表现' ||
        !delivery ||
        !deliveryMatches(delivery[1]!, from) ||
        !deliveryMatches(delivery[2]!, to))) ||
    headings.join('|') !== '## 维度分值|## 指标变化与依据|## 后一份报告的练习建议|## 原始报告' ||
    !body.endsWith(
      '\n## 原始报告\n\n- 前一份　' + plain(from.source) + '\n- 后一份　' + plain(to.source),
    ) ||
    result.notes.some((note) => !lines.includes('- ' + plain(note))) ||
    nextSteps.some(
      (s) =>
        !body.includes(
          s.priority +
            '. **' +
            plain(s.goal) +
            '**　' +
            plain(s.action) +
            '\n   - **如何验证**　' +
            plain(s.verify) +
            '\n',
        ),
    ) ||
    result.dimensions.some((d) =>
      d.items.some(
        (i) =>
          !body.includes(
            '| ' +
              plain(i.title) +
              ' | ' +
              changes[i.change] +
              ' | ' +
              plain(i.before.detail) +
              ' | ' +
              plain(i.after.detail) +
              ' |',
          ),
      ),
    )
  )
    throw new ApiError('COMPARISON_CHANGED', '文件与所选报告或对比内容不符，请重新读取对比。')
}

export async function comparisonDocument(result: ReportComparison, signal: AbortSignal) {
  const config = options(
    result.projectId,
    { fromReportId: result.from.reportId, toReportId: result.to.reportId },
    signal,
  )
  const file = await request(
    { ...config, url: config.url + '/document', headers: { Accept: 'text/markdown, application/json' } },
    requiredText,
  )
  verifyComparisonDocument(file.data, file.headers['content-type'], result)
  return file.data
}
