import { checkLabels, cleanupLabels, runKey, runLabels, type Suite } from '../acceptance'
import { kindLabels } from '../requirements'
import {
  coverageLabels,
  reasons,
  mappingBody,
  matchesCases,
  sameCases,
  type Association,
  type CoverageReport,
  type CoverageEntry,
  type CoverageRun,
  type Mapping,
} from '../coverage'
import { isObject, member, requiredText } from './catalog'
import { nonNegative, positive, rows } from './projects'
import { validApplicationVersion } from '../integration'
import { ApiError, request } from './http'
import { parseCheck } from './acceptance'
import { getRequirement, parseVersion } from './requirements'

function projectPath(id: number) {
  return '/projects/' + positive(id)
}
function ids(raw: unknown) {
  if (!Array.isArray(raw)) throw new Error('未返回关联用例')
  const values = raw.map(requiredText)
  if (new Set(values).size !== values.length) throw new Error('重复的用例编号')
  return values
}
function association(raw: Record<string, unknown>): Association {
  const mappingVersion = nonNegative(raw.mappingVersion),
    caseIds = ids(raw.caseIds)
  if (!mappingVersion && caseIds.length) throw new Error('尚未保存的关联不能计入覆盖')
  return {
    requirementId: positive(raw.requirementId),
    requirementVersion: positive(raw.requirementVersion),
    title: requiredText(raw.title),
    mappingVersion,
    caseIds,
  }
}
function reference(raw: Record<string, unknown>, runId?: string): CoverageRun | undefined {
  if (runId !== undefined && raw.runId !== runId) throw new Error('验收快照编号不匹配')
  if (raw.runId == null) {
    if (
      [raw.applicationVersion, raw.runIntegrationVersion, raw.runStatus, raw.cleanupStatus].some(
        (field) => field != null,
      )
    )
      throw new Error('缺少验收编号')
    return
  }
  if (!runKey(raw.runId)) throw new Error('验收编号格式错误')
  const applicationVersion = requiredText(raw.applicationVersion)
  if (!validApplicationVersion(applicationVersion)) throw new Error('应用版本异常')
  const status = member(runLabels, raw.runStatus),
    cleanupStatus = member(cleanupLabels, raw.cleanupStatus)
  if (status === 'PASSED' && cleanupStatus === 'REVIEW_REQUIRED') throw new Error('清理仍未确认')
  return {
    runId: raw.runId,
    status,
    cleanupStatus,
    applicationVersion,
    integrationVersion: positive(raw.runIntegrationVersion),
  }
}

// 只核对服务端返回的证据。历史视图不读取当前套件来补充当时缺失的检查。
function verifyEntry(row: CoverageEntry, run: CoverageRun | undefined, historical: boolean) {
  const { caseIds, checks, reason, status } = row
  if (!caseIds.length) return status === 'UNCOVERED' && reason === 'NO_CASES' && !checks.length
  if (!run) return status === 'NOT_RUN' && reason === 'NO_RUN' && !checks.length
  if (status === 'NOT_RUN')
    return (
      !historical &&
      !checks.length &&
      [
        'NO_SNAPSHOT',
        'SCENARIO_CHANGED',
        'SUITE_CHANGED',
        'RULE_CHANGED',
        'INTEGRATION_CHANGED',
        'NOT_IN_RUN',
        'REQUIREMENT_CHANGED',
        'MAPPING_CHANGED',
      ].includes(reason)
    )
  const got = new Set(checks.map((check) => check.id))
  if (
    !sameCases(
      caseIds.filter((id) => got.has(id)),
      checks.map((check) => check.id),
    )
  )
    return false
  const has = (status: keyof typeof checkLabels) => checks.some((check) => check.status === status)
  if (has('FAILED')) return status === 'FAILED' && reason === 'CASE_FAILED' && run.status === 'FAILED'
  if (got.size !== caseIds.length) return status === 'BLOCKED' && reason === 'CASE_MISSING'
  if (has('BLOCKED')) return status === 'BLOCKED' && reason === 'CASE_BLOCKED' && run.status !== 'PASSED'
  if (has('SKIPPED')) return status === 'BLOCKED' && reason === 'CASE_SKIPPED' && run.status !== 'PASSED'
  if (run.cleanupStatus === 'REVIEW_REQUIRED')
    return status === 'BLOCKED' && reason === 'CLEANUP_REQUIRED'
  return status === 'PASSED' && reason === 'ALL_PASSED'
}
export function parseCoverage(raw: unknown, projectId: number, runId?: string): CoverageReport {
  if (!isObject(raw) || raw.projectId !== projectId) throw new Error('覆盖报告不属于当前项目')
  const run = reference(raw, runId)
  const counts = { PASSED: 0, FAILED: 0, BLOCKED: 0, NOT_RUN: 0, UNCOVERED: 0 }
  const requirements = rows(
    raw.requirements,
    (value): CoverageEntry => {
      if (!isObject(value)) throw new Error('需求覆盖记录不完整')
      const row = {
        ...association(value),
        kind: member(kindLabels, value.kind),
        status: member(coverageLabels, value.status),
        reason: member(reasons, value.reason),
        checks: rows(value.checks, parseCheck, 'id'),
      }
      if (!verifyEntry(row, run, runId !== undefined)) throw new Error('需求结论与用例证据不符')
      counts[row.status]++
      return row
    },
    'requirementId',
  )
  const total = requirements.length,
    covered = total - counts.UNCOVERED
  const coverageRate = total ? Math.round((10000 * covered) / total) / 100 : 0
  if (
    raw.total !== total ||
    raw.covered !== covered ||
    raw.coverageRate !== coverageRate ||
    raw.passed !== counts.PASSED ||
    raw.failed !== counts.FAILED ||
    raw.blocked !== counts.BLOCKED ||
    raw.notRun !== counts.NOT_RUN ||
    raw.uncovered !== counts.UNCOVERED
  )
    throw new Error('覆盖统计与需求明细不符')
  return {
    projectId,
    run,
    suiteVersion: requiredText(raw.suiteVersion),
    requirements,
    total,
    covered,
    coverageRate,
    counts,
  }
}
export async function getCoverage(projectId: number, runId: string | undefined, signal: AbortSignal) {
  if (runId !== undefined && !runKey(runId)) throw new ApiError('INVALID_REQUEST', '验收编号无效。')
  const url = projectPath(projectId) + '/acceptance/' + (runId ? 'runs/' + runId + '/' : '') + 'coverage'
  return (await request({ url, signal }, (raw) => parseCoverage(raw, projectId, runId))).data
}

export async function coverageRequirement(
  projectId: number,
  entry: CoverageEntry,
  historical: boolean,
  signal: AbortSignal,
) {
  const id = entry.requirementId,
    version = entry.requirementVersion
  const item = historical
    ? (
        await request(
          {
            url:
              projectPath(projectId) + '/requirements/' + positive(id) + '/changes/' + positive(version),
            signal,
          },
          (raw) => parseVersion(raw, { id, projectId }, version),
        )
      ).data
    : await getRequirement(projectId, id, signal)
  if (
    item.version !== version ||
    item.title !== entry.title ||
    item.kind !== entry.kind ||
    item.status !== 'CONFIRMED'
  )
    throw new ApiError(
      'REQUIREMENT_VERSION_CONFLICT',
      historical ? '该版本的需求与快照不符。' : '需求已经变化，请刷新覆盖记录。',
    )
  return item.description
}

function mappingUrl(projectId: number, requirementId: number) {
  return projectPath(projectId) + '/requirements/' + positive(requirementId) + '/acceptance-cases'
}
export function parseMapping(
  raw: unknown,
  projectId: number,
  entry: Association,
  suite: Suite,
): Mapping {
  if (!isObject(raw) || raw.projectId !== projectId || raw.requirementId !== entry.requirementId)
    throw new Error('用例关联不属于当前项目或需求')
  const item = association(raw)
  if (
    item.requirementVersion !== entry.requirementVersion ||
    item.title !== entry.title ||
    raw.suiteVersion !== suite.suiteVersion
  )
    throw new ApiError('COVERAGE_CHANGED', '需求或验收套件已变化，请刷新后重新选择。')
  const suggestedCaseIds = ids(raw.suggestedCaseIds)
  if (!matchesCases(suite, item.caseIds) || !matchesCases(suite, suggestedCaseIds))
    throw new Error('当前套件没有该用例')
  return { ...item, projectId, suiteVersion: suite.suiteVersion, suggestedCaseIds }
}
export async function getMapping(
  projectId: number,
  entry: CoverageEntry,
  suite: Suite,
  signal: AbortSignal,
) {
  return (
    await request({ url: mappingUrl(projectId, entry.requirementId), signal }, (raw) =>
      parseMapping(raw, projectId, entry, suite),
    )
  ).data
}
export async function saveMapping(current: Mapping, suite: Suite, selection: string[]) {
  const data = mappingBody(current, suite, selection)
  if (sameCases(current.caseIds, data.caseIds)) throw new ApiError('NO_CHANGE', '关联没有改动。')
  const url = mappingUrl(current.projectId, current.requirementId)
  const { data: saved } = await request({ url, method: 'PUT', data }, (raw) =>
    parseMapping(raw, current.projectId, current, suite),
  )
  if (saved.mappingVersion !== current.mappingVersion + 1 || !sameCases(saved.caseIds, data.caseIds))
    throw new ApiError('INVALID_RESPONSE', '保存回执与提交的关联不符，请先回查。')
  return saved
}
