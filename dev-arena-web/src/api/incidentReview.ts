import { cleanupLabels, runKey, runLabels } from '../acceptance'
import {
  adviceLabels,
  changeLabels,
  entryLabels,
  previousChange,
  reviewLabels,
  scopeLabels,
  type IncidentReview,
  type PreviousResult,
  type Recommendation,
  type ReviewEntry,
} from '../incidentReview'
import { isObject, member, requiredText } from './catalog'
import { ApiError, request } from './http'
import { flag, incidentKey, parseBaseline } from './incidentReport'
import { nonNegative, positive, rows, timestamp, type Project } from './projects'

function id(value: unknown) {
  if (!runKey(value)) throw new Error('复盘中的报告编号不完整')
  return value
}
function previous(value: unknown): PreviousResult {
  if (!isObject(value)) throw new Error('缺少上次演练结论')
  return {
    runId: id(value.runId),
    status: member(runLabels, value.status),
    code: requiredText(value.code),
    change: member(changeLabels, value.change),
  }
}
function parseEntry(raw: unknown): ReviewEntry {
  if (!isObject(raw) || !incidentKey(raw.incidentId) || !Array.isArray(raw.evidence))
    throw new Error('复盘题目不完整')
  const row: ReviewEntry = {
    incidentId: raw.incidentId,
    title: requiredText(raw.title),
    status: member(entryLabels, raw.status),
    code: requiredText(raw.code),
    runCount: nonNegative(raw.runCount),
    cleanupReviewCount: nonNegative(raw.cleanupReviewCount),
    runId: raw.runId === null ? null : id(raw.runId),
    startedAt: raw.startedAt === null ? null : timestamp(raw.startedAt),
    durationMs: raw.durationMs === null ? null : nonNegative(raw.durationMs),
    triggered: raw.triggered === null ? null : flag(raw.triggered),
    cleanupStatus: raw.cleanupStatus === null ? null : member(cleanupLabels, raw.cleanupStatus),
    previous: raw.previous === null ? null : previous(raw.previous),
    evidence: raw.evidence.map(requiredText),
  }
  const missing = row.status === 'NOT_RUN'
  if (
    [row.runId, row.startedAt, row.durationMs, row.triggered, row.cleanupStatus].some(
      (v) => (v === null) !== missing,
    ) ||
    (row.runCount === 0) !== missing ||
    (row.evidence.length === 0) !== missing ||
    row.runCount > 1 !== !!row.previous ||
    (row.previous &&
      (row.previous.runId === row.runId || row.previous.change !== previousChange(row.previous, row))) ||
    row.cleanupReviewCount > row.runCount ||
    (row.cleanupStatus === 'REVIEW_REQUIRED'
      ? !row.cleanupReviewCount
      : !missing && row.cleanupReviewCount === row.runCount) ||
    (row.status === 'PASSED' && (row.cleanupStatus !== 'VERIFIED' || !row.triggered)) ||
    (row.status === 'FAILED' && !row.triggered)
  )
    throw new Error('演练结果与触发、清理或历史记录不一致')
  return row
}

function parseAdvice(raw: unknown, entries: ReviewEntry[], current: boolean): Recommendation[] {
  if (!Array.isArray(raw)) throw new Error('缺少复盘建议')
  const seen = new Set<string>()
  const warningIds = new Set<string>()
  const advice = raw.map((item): Recommendation => {
    if (!isObject(item)) throw new Error('复盘建议不完整')
    const kind = member(adviceLabels, item.kind),
      runId = item.runId === null ? null : id(item.runId)
    const entry = entries.find((e) => e.incidentId === item.incidentId)
    if (!entry) throw new Error('建议中的题目不存在')
    const key = (kind === 'CLEANUP' ? 'warning-' : 'step-') + entry.incidentId
    if (seen.has(key)) throw new Error('复盘建议重复')
    seen.add(key)
    if (kind === 'CLEANUP') {
      if (
        !runId ||
        warningIds.has(runId) ||
        !entry.cleanupReviewCount ||
        (entry.cleanupStatus === 'REVIEW_REQUIRED') !== (runId === entry.runId) ||
        (runId !== entry.runId && entry.runCount === 2 && runId !== entry.previous?.runId) ||
        (runId === entry.previous?.runId && entry.previous.status === 'PASSED') ||
        entries.some((e) => e !== entry && (e.runId === runId || e.previous?.runId === runId))
      )
        throw new Error('清理警告没有对应的原报告')
      warningIds.add(runId)
    } else if (
      runId !== entry.runId ||
      (kind === 'FIX' && entry.status !== 'FAILED') ||
      (kind === 'INVESTIGATE' && entry.status !== 'BLOCKED') ||
      ((kind === 'RUN' || kind === 'PREPARE') && entry.status !== 'NOT_RUN') ||
      (kind === 'RUN' && (!current || entry.code !== 'PREREQUISITES_MET'))
    )
      throw new Error('建议与演练状态不符')
    return { kind, incidentId: entry.incidentId, runId, advice: requiredText(item.advice) }
  })
  for (const entry of entries) {
    if (entry.cleanupReviewCount && !seen.has('warning-' + entry.incidentId))
      throw new Error('缺少清理警告来源')
    if (
      entry.status !== 'PASSED' &&
      entry.code !== 'CLEANUP_REQUIRED' &&
      !seen.has('step-' + entry.incidentId)
    )
      throw new Error('缺少该题的处理建议')
  }
  return advice
}

// 按题核对当前结论，全部执行次数和历次清理警告另计。不能以历史列表的某一页推导范围。
function validateCounts(r: IncidentReview) {
  const rows = r.incidents
  const count = (status: ReviewEntry['status']) => rows.filter((t) => t.status === status).length
  const recorded = r.scope === 'RECORDED_ONLY'
  const ids = rows.flatMap((t) => [t.runId, t.previous?.runId].filter(Boolean))
  if (
    new Set(ids).size !== ids.length ||
    r.passed !== count('PASSED') ||
    r.failed !== count('FAILED') ||
    r.blocked !== count('BLOCKED') ||
    r.total !== (recorded ? null : rows.length) ||
    r.notRun !== (recorded ? null : count('NOT_RUN')) ||
    (recorded && count('NOT_RUN') > 0) ||
    r.triggered !== rows.filter((t) => t.triggered).length ||
    r.runCount !== rows.reduce((sum, t) => sum + t.runCount, 0) ||
    r.cleanupReviewCount !== rows.reduce((sum, t) => sum + t.cleanupReviewCount, 0)
  )
    throw new Error('复盘统计与逐题记录不一致')
  if (r.runCount === 0) return r.total === 0 ? 'NO_CATALOG' : 'NOT_RUN'
  if (r.cleanupReviewCount) return 'REVIEW_REQUIRED'
  if (r.failed) return 'FAILED'
  if (r.blocked) return 'BLOCKED'
  return recorded || r.notRun ? 'PARTIAL' : 'PASSED'
}

export function parseReview(raw: unknown, project: Project, anchor?: string): IncidentReview {
  if (
    !isObject(raw) ||
    raw.projectId !== project.id ||
    raw.scenarioId !== project.scenarioId ||
    raw.scenarioRevision !== project.scenarioRevision
  )
    throw new Error('复盘项目或场景版本不匹配')
  const scope = member(scopeLabels, raw.scope),
    asOfRunId = raw.asOfRunId === null ? null : id(raw.asOfRunId)
  const current = scope === 'CURRENT'
  const incidents = rows(raw.incidents, parseEntry, 'incidentId')
  const review: IncidentReview = {
    projectId: project.id,
    scenarioId: project.scenarioId,
    scenarioRevision: project.scenarioRevision,
    scope,
    asOfRunId,
    catalogRevision: raw.catalogRevision === null ? null : positive(raw.catalogRevision),
    baseline: raw.baseline === null ? null : parseBaseline(raw.baseline, project),
    status: member(reviewLabels, raw.status),
    summary: requiredText(raw.summary),
    total: raw.total === null ? null : nonNegative(raw.total),
    notRun: raw.notRun === null ? null : nonNegative(raw.notRun),
    passed: nonNegative(raw.passed),
    failed: nonNegative(raw.failed),
    blocked: nonNegative(raw.blocked),
    runCount: nonNegative(raw.runCount),
    triggered: nonNegative(raw.triggered),
    cleanupReviewCount: nonNegative(raw.cleanupReviewCount),
    incidents,
    recommendations: parseAdvice(raw.recommendations, incidents, current),
  }
  if (
    current !== (anchor === undefined) ||
    (!current && (!asOfRunId || anchor !== asOfRunId)) ||
    !!review.runCount !== !!asOfRunId ||
    (asOfRunId && (!review.baseline || !incidents.some((t) => t.runId === asOfRunId))) ||
    (!review.catalogRevision && (incidents.length || review.baseline)) ||
    incidents.some((t) => t.status === 'NOT_RUN' && (t.code === 'NO_RECORD_AS_OF') === current) ||
    validateCounts(review) !== review.status
  )
    throw new Error('复盘范围或结论不匹配')
  return review
}
function endpoint(project: Project) {
  return '/projects/' + positive(project.id) + '/incidents/review'
}
export async function getReview(project: Project, asOfRunId: unknown, signal: AbortSignal) {
  if (asOfRunId !== undefined && !runKey(asOfRunId))
    throw new ApiError('INVALID_REQUEST', '截止演练编号无效，请从演练历史选择一份报告。')
  const params = asOfRunId === undefined ? undefined : { asOfRunId }
  return (
    await request({ url: endpoint(project), params, signal }, (raw) =>
      parseReview(raw, project, asOfRunId),
    )
  ).data
}

// 即使用户正在看当前复盘，下载时也锁定屏幕上的最后一份演练。没有演练可定位时，
// 还要核对预检建议，避免另一个窗口改变接入状态后悄悄导出不同的内容。
export function verifyDocument(markdown: string, contentType: unknown, review: IncidentReview) {
  if (
    typeof contentType !== 'string' ||
    contentType.split(';', 1)[0]?.trim().toLowerCase() !== 'text/markdown'
  )
    throw new ApiError('INVALID_RESPONSE', '没有收到 Markdown 复盘，请检查后端连接。')
  const body = markdown.replace(/\r\n/g, '\n').replace(/\\(.)/g, '$1')
  const [header, conclusion, ...sections] = body.split('\n## ')
  const { projectId, scenarioId, scenarioRevision, catalogRevision, asOfRunId, baseline } = review
  const lines = header?.split('\n') ?? []
  const scene =
    '场景 ' +
    scenarioId +
    ' v' +
    scenarioRevision +
    (catalogRevision ? ' · 演练目录 v' + catalogRevision : '') +
    (baseline
      ? ` · 应用 ${baseline.applicationVersion} · 接入版本 ${baseline.integrationVersion} · 验收套件 ${baseline.suiteVersion}`
      : '')
  const topics = sections.filter((part) => !part.startsWith('建议处理顺序\n'))
  if (
    lines[0] !== '# 项目 ' + projectId + ' · 故障演练复盘' ||
    lines[2] !== scene ||
    (lines.find((l) => l.startsWith('正常验收编号 ')) ?? null) !==
      (baseline ? '正常验收编号 ' + baseline.acceptanceRunId : null) ||
    (lines.find((l) => l.startsWith('截至演练 ')) ?? null) !==
      (asOfRunId ? '截至演练 ' + asOfRunId : null) ||
    !conclusion?.startsWith('结论\n') ||
    !conclusion.includes(review.summary) ||
    topics.length !== review.incidents.length ||
    review.incidents.some((t, index) => {
      const section = topics[index]
      if (!section?.startsWith(t.incidentId + ' · ')) return true
      if (!t.runId) return !section.includes(asOfRunId ? 'NO_RECORD_AS_OF' : t.code)
      return (
        !section.includes(' · 报告 ' + t.runId + '\n') ||
        (t.previous && !section.includes('（报告 ' + t.previous.runId + '）'))
      )
    }) ||
    review.recommendations.some((r) => r.runId && !sections[0]?.includes('（报告 ' + r.runId + '）')) ||
    (!asOfRunId &&
      review.recommendations.some((r) => !body.includes(r.advice.replace(/\s+/g, ' ').trim())))
  )
    throw new ApiError('REVIEW_CHANGED', '导出内容与当前复盘范围不一致，请刷新复盘后再试。')
}
export async function reviewDocument(project: Project, review: IncidentReview, signal: AbortSignal) {
  if (
    review.projectId !== project.id ||
    review.scenarioId !== project.scenarioId ||
    review.scenarioRevision !== project.scenarioRevision ||
    (review.asOfRunId !== null && !runKey(review.asOfRunId))
  )
    throw new ApiError('INVALID_REQUEST', '请核对项目和演练编号。')
  const result = await request(
    {
      url: endpoint(project) + '/document',
      signal,
      params: review.asOfRunId ? { asOfRunId: review.asOfRunId } : undefined,
      headers: { Accept: 'text/markdown, application/json' },
    },
    requiredText,
  )
  verifyDocument(result.data, result.headers['content-type'], review)
  return result.data
}
