import { difficulties, isObject, member, requiredText, validId } from './catalog'
import { ApiError, request } from './http'
import { nonNegative, positive, rows, type Project } from './projects'
import { capabilityList, getConnection } from './integration'
import { flag, incidentKey, parseIncidentReport, parseIncidentSummary } from './incidentReport'
import { runKey } from '../acceptance'
import {
  matchesSummary,
  preflightLabels,
  type Catalog,
  type IncidentFilter,
  type IncidentSummary,
  type Preflight,
  type Readiness,
  type Topic,
} from '../incidents'

function endpoint(project: Project) {
  return '/projects/' + positive(project.id) + '/incidents'
}
function catalogUrl(project: Project) {
  if (!validId(project.scenarioId)) throw new ApiError('INVALID_REQUEST', '场景编号无效。')
  return '/scenarios/' + project.scenarioId + '/incidents'
}
function sameScene(raw: unknown, project: Project): asserts raw is Record<string, unknown> {
  if (
    !isObject(raw) ||
    raw.scenarioId !== project.scenarioId ||
    raw.scenarioRevision !== project.scenarioRevision
  )
    throw new ApiError('PROJECT_SCENARIO_UNAVAILABLE', '场景版本已变化，请刷新项目。')
}
function topic(raw: unknown): Topic {
  if (!isObject(raw) || !incidentKey(raw.id)) throw new Error('演练题编号无效')
  return {
    id: raw.id,
    title: requiredText(raw.title),
    difficulty: member(difficulties, raw.difficulty),
    symptom: requiredText(raw.symptom),
    executionEnabled: flag(raw.executionEnabled),
  }
}
export function parseCatalog(raw: unknown, project: Project): Catalog {
  sameScene(raw, project)
  const incidents = rows(raw.incidents, topic, 'id')
  const catalogRevision = raw.catalogRevision === null ? null : positive(raw.catalogRevision)
  const suiteVersion = raw.suiteVersion === null ? null : requiredText(raw.suiteVersion)
  if (
    !!catalogRevision !== !!suiteVersion ||
    (!catalogRevision && incidents.length) ||
    incidents.some((t) => t.executionEnabled) !== raw.executionEnabled
  )
    throw new Error('演练目录版本或执行状态不符')
  return {
    scenarioId: project.scenarioId,
    scenarioRevision: project.scenarioRevision,
    catalogRevision,
    suiteVersion,
    incidents,
  }
}
export async function getCatalog(project: Project, signal: AbortSignal) {
  return (await request({ url: catalogUrl(project), signal }, (raw) => parseCatalog(raw, project))).data
}
export async function getTask(project: Project, catalog: Catalog, id: string, signal: AbortSignal) {
  const entry = catalog.incidents.find((t) => t.id === id)
  if (!entry || !incidentKey(id)) throw new ApiError('INVALID_REQUEST', '请从目录中重新选择演练。')
  return (
    await request({ url: catalogUrl(project) + '/' + id, signal }, (raw) => {
      sameScene(raw, project)
      const brief = raw.brief
      if (
        !isObject(brief) ||
        raw.id !== id ||
        raw.catalogRevision !== catalog.catalogRevision ||
        raw.executionEnabled !== entry.executionEnabled ||
        brief.title !== entry.title ||
        brief.difficulty !== entry.difficulty ||
        brief.symptom !== entry.symptom
      )
        throw new ApiError('INCIDENT_CATALOG_CHANGED', '题面与目录不一致，请重新预检。')
      return { id, task: requiredText(brief.task) }
    })
  ).data
}
function readiness(raw: unknown): Readiness {
  if (!isObject(raw) || !incidentKey(raw.id) || !Array.isArray(raw.unpassedCaseIds))
    throw new Error('无效预检记录')
  const status = member(preflightLabels, raw.status),
    reason = requiredText(raw.reason),
    executionEnabled = flag(raw.executionEnabled),
    missingCapabilities = capabilityList(raw.missingCapabilities),
    unpassedCaseIds = raw.unpassedCaseIds.map(requiredText)
  if (
    (status === 'READY') !== (reason === 'PREREQUISITES_MET') ||
    (status === 'UNSUPPORTED') !== (reason === 'DEPENDENCY_UNAVAILABLE') ||
    (status !== 'READY' && executionEnabled) ||
    (status === 'READY' && (missingCapabilities.length || unpassedCaseIds.length)) ||
    new Set(unpassedCaseIds).size !== unpassedCaseIds.length
  )
    throw new Error('演练条件与预检状态不符')
  return {
    id: raw.id,
    title: requiredText(raw.title),
    status,
    reason,
    message: requiredText(raw.message),
    executionEnabled,
    missingCapabilities,
    unpassedCaseIds,
  }
}
export function parsePreflight(raw: unknown, project: Project, catalog: Catalog): Preflight {
  sameScene(raw, project)
  if (
    raw.projectId !== project.id ||
    raw.catalogRevision !== catalog.catalogRevision ||
    (raw.latestRunId !== null && !runKey(raw.latestRunId))
  )
    throw new ApiError('INCIDENT_CATALOG_CHANGED', '项目或演练版本不一致，请重新预检。')
  const incidents = rows(raw.incidents, readiness, 'id')
  const ready = incidents.filter((r) => r.status === 'READY').length,
    blocked = incidents.filter((r) => r.status === 'BLOCKED').length,
    unsupported = incidents.length - ready - blocked
  if (
    raw.total !== incidents.length ||
    raw.ready !== ready ||
    raw.blocked !== blocked ||
    raw.unsupported !== unsupported ||
    raw.executionEnabled !== incidents.some((r) => r.executionEnabled) ||
    incidents.length !== catalog.incidents.length ||
    (ready && (!raw.latestRunId || !raw.integrationVersion)) ||
    catalog.incidents.some((t) => {
      const r = incidents.find((row) => row.id === t.id)
      return (
        !r || r.title !== t.title || r.executionEnabled !== (r.status === 'READY' && t.executionEnabled)
      )
    })
  )
    throw new Error('预检统计或目录不一致')
  return {
    projectId: project.id,
    integrationVersion: nonNegative(raw.integrationVersion),
    catalogRevision: catalog.catalogRevision,
    latestRunId: raw.latestRunId,
    ready,
    blocked,
    unsupported,
    incidents,
  }
}
// 这里只读已保存的接入信息。前置检查不向学员应用发送请求，也不会代替用户发起验收。
export async function getPreflight(project: Project, catalog: Catalog, signal: AbortSignal) {
  const [{ data: check }, connection] = await Promise.all([
    request({ url: endpoint(project) + '/preflight', signal }, (raw) =>
      parsePreflight(raw, project, catalog),
    ),
    getConnection(project, signal),
  ])
  if (
    check.integrationVersion !== connection.version ||
    (check.ready && connection.status !== 'CONNECTED')
  )
    throw new ApiError('INTEGRATION_VERSION_CONFLICT', '接入信息发生变化，请重新预检。')
  return { check, connection }
}
export async function listIncidents(project: Project, filter: IncidentFilter, signal: AbortSignal) {
  return (
    await request({ url: endpoint(project) + '/runs', params: filter, signal }, (raw) =>
      rows(
        raw,
        (value) => {
          const item = parseIncidentSummary(value, project)
          if (
            (filter.incidentId && item.incidentId !== filter.incidentId) ||
            (filter.status && item.status !== filter.status) ||
            (filter.cleanupStatus && item.cleanupStatus !== filter.cleanupStatus)
          )
            throw new Error('记录与筛选条件不符')
          return item
        },
        'runId',
      ),
    )
  ).data
}
export async function getIncident(
  project: Project,
  id: string,
  signal: AbortSignal,
  expected?: IncidentSummary,
) {
  if (!runKey(id)) throw new ApiError('INVALID_REQUEST', '演练编号无效，请从历史中选择。')
  const { data } = await request({ url: endpoint(project) + '/runs/' + id, signal }, (raw) =>
    parseIncidentReport(raw, project, id),
  )
  if (expected && !matchesSummary(expected, data))
    throw new ApiError('INVALID_RESPONSE', '演练报告与所选摘要不符，请刷新历史。')
  return data
}
export type Snapshot = Awaited<ReturnType<typeof getPreflight>>

export async function runIncident(project: Project, catalog: Catalog, snapshot: Snapshot, id: string) {
  const { check, connection } = snapshot
  const { integrationVersion, catalogRevision, latestRunId: acceptanceRunId } = check
  const chosen = catalog.incidents.find((t) => t.id === id)
  const row = check.incidents.find((t) => t.id === id)
  if (
    !incidentKey(id) ||
    project.status !== 'ACTIVE' ||
    check.projectId !== project.id ||
    connection.projectId !== project.id ||
    project.scenarioId !== catalog.scenarioId ||
    project.scenarioRevision !== catalog.scenarioRevision ||
    !catalogRevision ||
    catalogRevision !== catalog.catalogRevision ||
    !runKey(acceptanceRunId) ||
    integrationVersion !== connection.version ||
    !connection.manifest ||
    connection.status !== 'CONNECTED' ||
    !chosen?.executionEnabled ||
    !row?.executionEnabled ||
    row.status !== 'READY' ||
    row.title !== chosen.title
  )
    throw new ApiError('INVALID_REQUEST', '演练条件尚未满足，请重新预检。', 400)
  const version = connection.manifest.applicationVersion
  function read(raw: unknown) {
    const report = parseIncidentReport(raw, project)
    const baseline = report.baseline
    if (
      report.incidentId !== id ||
      report.title !== chosen?.title ||
      report.catalogRevision !== catalogRevision ||
      baseline.acceptanceRunId !== acceptanceRunId ||
      baseline.integrationVersion !== integrationVersion ||
      baseline.suiteVersion !== catalog.suiteVersion ||
      baseline.applicationVersion !== version
    )
      throw new ApiError('INVALID_RESPONSE', '回执与本轮演练或验收依据不符，请回查历史。')
    return report
  }
  try {
    const { data } = await request(
      {
        url: endpoint(project) + '/' + id + '/run',
        method: 'POST',
        timeout: 180_000,
        data: { integrationVersion, catalogRevision, acceptanceRunId },
      },
      read,
    )
    return { stored: true, report: data }
  } catch (e) {
    if (
      e instanceof ApiError &&
      e.status === 503 &&
      e.code === 'INCIDENT_SAVE_FAILED' &&
      isObject(e.data)
    )
      return { stored: false, report: read(e.data.report) }
    throw e
  }
}
