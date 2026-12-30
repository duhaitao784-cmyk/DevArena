import {
  areas,
  evidenceTarget,
  itemLabels,
  owners,
  scoreLabels,
  type Area,
  type Counts,
  type Dimension,
  type Metric,
  type Points,
  type ScoreItem,
  type ScoreStatus,
} from '../projectScore'
import { member, requiredText } from './catalog'
import { ApiError, request } from './http'
import { parseFindings, parseVerification, record, type Verification } from './projectReview'
import { nonNegative, positive, rows, type Project } from './projects'

function check(ok: unknown): asserts ok {
  if (!ok) throw new Error('评分与分项依据不一致')
}
export function rulesVersion(raw: unknown) {
  const value = requiredText(raw)
  check(/^\d+\.\d+\.\d+$/.test(value))
  return value
}
function weight(n: unknown) {
  const value = positive(n)
  check(value <= 100)
  return value
}
function amount(n: unknown) {
  check(typeof n === 'number' && n >= 0 && n <= 100 && Math.round(n * 100) / 100 === n)
  return n
}
function points(raw: unknown): Points {
  const data = record(raw)
  const w = weight(data.weight),
    applicable = nonNegative(data.applicable),
    excluded = nonNegative(data.excluded)
  const earned = amount(data.earned),
    lost = amount(data.lost),
    pending = amount(data.pending)
  check(w === applicable + excluded && cents(earned) + cents(lost) + cents(pending) === applicable * 100)
  return { weight: w, applicable, earned, lost, pending, excluded }
}
const cents = (n: number) => Math.round(n * 100)
function checkSum(p: Points, children: { points: Points }[]) {
  for (const k of ['weight', 'excluded', 'earned', 'lost', 'pending'] as const)
    check(cents(p[k]) === children.reduce((s, row) => s + cents(row.points[k]), 0))
}
function counts(raw: unknown): Counts {
  const data = record(raw)
  const met = nonNegative(data.met),
    missed = nonNegative(data.missed),
    pending = nonNegative(data.pending),
    total = nonNegative(data.total)
  check(total === met + missed + pending)
  return { total, met, missed, pending }
}

// 仅校验服务端分值。按整数百分之一分比对两个累计边界，避免把三等份失分误判为 8.33。
function rounded(n: number, d: number, scale: number) {
  return Number((BigInt(n) * BigInt(scale) + BigInt(d) / 2n) / BigInt(d))
}
function item(raw: unknown, area: Area) {
  const data = record(raw)
  const id = member(owners, data.id)
  const title = requiredText(data.title),
    detail = requiredText(data.detail),
    source = requiredText(data.source)
  const state = member(itemLabels, data.state),
    p = points(data.points)
  check(owners[id] === area)
  const result = { id, title, state, detail, source, points: p }
  if (state === 'NOT_APPLICABLE' || state === 'UNAVAILABLE') {
    check(data.counts === null && p.applicable === 0)
    return { ...result, counts: null }
  }
  const c = counts(data.counts)
  check(
    p.excluded === 0 && state === (c.pending === c.total ? 'WAITING' : c.pending ? 'PARTIAL' : 'SCORED'),
  )
  const scale = p.weight * 100
  check(cents(p.earned) === (c.total ? rounded(c.met, c.total, scale) : 0))
  check(cents(p.earned) + cents(p.lost) === (c.total ? rounded(c.met + c.missed, c.total, scale) : 0))
  return { ...result, counts: c }
}
function dimension(raw: unknown) {
  const data = record(raw),
    id = member(areas, data.id)
  const items = rows(data.items, (raw) => item(raw, id), 'id')
  const p = points(data.points)
  checkSum(p, items)
  return { id, title: requiredText(data.title), points: p, items }
}
function requireCounts(row: ScoreItem) {
  check(row.counts)
  return row.counts
}
function verifyCounts(row: ScoreItem, total: number, met: number, missed: number) {
  const c = requireCounts(row)
  check(c.total === total && c.met === met && c.missed === missed)
}
type Items = Record<Metric, ScoreItem>

function verifyEvidence(items: Items, v: Verification) {
  const analysis = requireCounts(items.TURN_ANALYSIS)
  const review = requireCounts(items.REQUIREMENT_REVIEW)
  const trace = requireCounts(items.SOURCE_TRACE)
  check(!analysis.missed && !review.missed && !trace.pending && trace.total <= review.met)
  const change = items.CHANGE_RESOLUTION
  check(change.state === 'NOT_APPLICABLE' || (requireCounts(change).total > 0 && !change.counts?.missed))
  const accept = items.ACCEPTANCE_CHECKS,
    coverage = items.REQUIREMENT_VERIFICATION,
    drills = items.INCIDENT_RESULTS
  if (!v.coverage) {
    check([accept, coverage, drills].every((row) => row.state === 'UNAVAILABLE'))
    return
  }
  const run = v.acceptance
  verifyCounts(accept, run?.total ?? 0, run?.passed ?? 0, run?.failed ?? 0)
  verifyCounts(coverage, v.coverage.total, v.coverage.passed, v.coverage.failed)
  if (v.incidents.status === 'NO_CATALOG') check(drills.state === 'UNAVAILABLE')
  else verifyCounts(drills, v.incidents.total, v.incidents.passed, v.incidents.failed)
}
function expectedStatus(items: Items, v: Verification): ScoreStatus {
  if (v.acceptance?.cleanupStatus === 'REVIEW_REQUIRED' || v.incidents?.cleanupReviewCount)
    return 'REVIEW_REQUIRED'
  if (Object.values(items).some((row) => row.state === 'UNAVAILABLE')) return 'UNSUPPORTED'
  if (
    !items.TURN_ANALYSIS.counts?.total &&
    !items.REQUIREMENT_REVIEW.counts?.total &&
    !items.CHANGE_RESOLUTION.counts?.total &&
    !v.latestRunId
  )
    return 'NO_EVIDENCE'
  return Object.values(items).some((row) => row.state === 'WAITING' || row.state === 'PARTIAL')
    ? 'PARTIAL'
    : 'SCORED'
}

function result(data: Record<string, unknown>, status: ScoreStatus, p: Points) {
  const pct = (value: number) => rounded(value, p.applicable, 100) / 100
  if (status === 'SCORED') {
    const score = amount(data.score)
    check(data.range === null && score === pct(cents(p.earned)))
    return { status, score, range: null }
  }
  check(data.score === null)
  if (status === 'PARTIAL') {
    const range = record(data.range),
      minimum = amount(range.minimum),
      maximum = amount(range.maximum)
    check(minimum === pct(cents(p.earned)) && maximum === pct(cents(p.earned) + cents(p.pending)))
    return { status, score: null, range: { minimum, maximum } }
  }
  check(data.range === null)
  return { status, score: null, range: null }
}

export function parseProjectScore(raw: unknown, project: Project) {
  const data = record(raw)
  check(
    data.projectId === project.id &&
      data.scenarioId === project.scenarioId &&
      data.scenarioRevision === project.scenarioRevision,
  )
  const version = rulesVersion(data.rulesVersion)
  const p = points(data.points)
  const groups = rows(data.dimensions, dimension, 'id')
  const all = groups.flatMap((d) => d.items)
  check(
    groups.length === Object.keys(areas).length &&
      all.length === Object.keys(owners).length &&
      p.weight === 100 &&
      p.applicable > 0,
  )
  checkSum(p, groups)
  // 指标已核对归属、唯一性及数量，可以按标识定位，无需依赖返回顺序。
  const items = Object.fromEntries<ScoreItem>(all.map((item) => [item.id, item])) as Items
  const verification = parseVerification(
    data.verification,
    project,
    requireCounts(items.SOURCE_TRACE).total,
  )
  verifyEvidence(items, verification)
  for (const item of all)
    check(item.source === '/api/v1/projects/' + project.id + evidenceTarget(item.id, verification).path)
  const status = member(scoreLabels, data.status)
  check(status === expectedStatus(items, verification))
  const dimensions: Dimension[] = groups
  return {
    projectId: project.id,
    scenarioId: project.scenarioId,
    scenarioRevision: project.scenarioRevision,
    rulesVersion: version,
    points: p,
    dimensions,
    verification,
    findings: parseFindings(data.findings, project.id, verification),
    ...result(data, status, p),
  }
}
export type ProjectScore = ReturnType<typeof parseProjectScore>
export async function getProjectScore(project: Project, signal: AbortSignal) {
  return (
    await request({ url: '/projects/' + positive(project.id) + '/review/score', signal }, (raw) =>
      parseProjectScore(raw, project),
    )
  ).data
}

function ruleDimension(raw: unknown) {
  const data = record(raw),
    id = member(areas, data.id),
    w = weight(data.points)
  const rules = rows(
    data.rules,
    (raw) => {
      const r = record(raw),
        metric = member(owners, r.id)
      check(owners[metric] === id)
      return {
        id: metric,
        title: requiredText(r.title),
        points: weight(r.points),
        description: requiredText(r.description),
      }
    },
    'id',
  )
  check(rules.reduce((sum, r) => sum + r.points, 0) === w)
  return { id, title: requiredText(data.title), points: w, rules }
}
export function parseScoringRules(raw: unknown, score?: ProjectScore) {
  const data = record(raw),
    v = rulesVersion(data.version)
  const dimensions = rows(data.dimensions, ruleDimension, 'id')
  check(Array.isArray(data.policy) && data.policy.length > 0)
  const policy = data.policy.map((t) => requiredText(t))
  check(
    data.maxScore === 100 &&
      dimensions.length === Object.keys(areas).length &&
      dimensions.reduce((sum, d) => sum + d.points, 0) === 100 &&
      dimensions.flatMap((d) => d.rules).length === Object.keys(owners).length,
  )
  if (
    score &&
    (score.rulesVersion !== v ||
      dimensions.some((d) => {
        const area = score.dimensions.find((group) => group.id === d.id)
        return (
          !area ||
          d.title !== area.title ||
          d.rules.some((rule) => {
            const item = area.items.find((row) => row.id === rule.id)
            return !item || item.title !== rule.title || item.points.weight !== rule.points
          })
        )
      }))
  )
    throw new ApiError('RULES_MISMATCH', '当前规则与这份评分不一致，请关闭说明并刷新评分。')
  return { version: v, maxScore: data.maxScore, policy, dimensions }
}
export async function getScoringRules(score: ProjectScore | undefined, signal: AbortSignal) {
  return (await request({ url: '/scoring/rules', signal }, (raw) => parseScoringRules(raw, score))).data
}
