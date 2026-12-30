import { isObject, member, requiredText, validId } from './catalog'
import { ApiError, request } from './http'
import { parseWindow } from '../practice'
import { nonNegative, positive, timestamp, type Project } from './projects'
import {
  connectionLabels,
  learnerAddress,
  validApplicationVersion,
  type Contract,
  type Connection,
  type IntegrationAction,
  type Manifest,
} from '../integration'

export function capabilityList(value: unknown) {
  if (!Array.isArray(value)) throw new Error('缺少应用能力')
  const list = value.map(requiredText)
  if (new Set(list).size !== list.length || list.some((key) => !/^[A-Z][A-Z0-9_]*$/.test(key)))
    throw new Error('动作清单异常')
  return list
}
function identity(raw: unknown, project: Project) {
  if (
    !isObject(raw) ||
    raw.scenarioId !== project.scenarioId ||
    raw.scenarioRevision !== project.scenarioRevision
  )
    throw new Error('接入协议与训练项目不匹配')
  return {
    protocolVersion: positive(raw.protocolVersion),
    scenarioId: project.scenarioId,
    scenarioRevision: project.scenarioRevision,
  }
}
export function parseContract(raw: unknown, project: Project): Contract {
  if (!isObject(raw) || raw.manifestPath !== '/dev-arena/v1/manifest' || raw.protocolVersion !== 1)
    throw new Error('不支持的清单协议')
  return {
    ...identity(raw, project),
    manifestPath: raw.manifestPath,
    supportedCapabilities: capabilityList(raw.supportedCapabilities),
  }
}
function parseManifest(raw: unknown, project: Project): Manifest {
  if (!isObject(raw) || raw.status !== 'UP' || raw.protocolVersion !== 1) throw new Error('应用状态异常')
  const applicationVersion = requiredText(raw.applicationVersion)
  if (!validApplicationVersion(applicationVersion)) throw new Error('应用版本异常')
  return {
    ...identity(raw, project),
    applicationVersion,
    bookingWindow: parseWindow(raw.bookingWindow, project.scenarioId),
    status: 'UP',
    capabilities: capabilityList(raw.capabilities),
  }
}
export function parseConnection(raw: unknown, project: Project): Connection {
  if (!isObject(raw) || raw.projectId !== project.id) throw new Error('接入项目不匹配')
  const status = member(connectionLabels, raw.status)
  const version = nonNegative(raw.version)
  const baseUrl = raw.baseUrl == null ? null : requiredText(raw.baseUrl)
  const checkedAt = raw.checkedAt == null ? null : timestamp(raw.checkedAt)
  const durationMs = raw.durationMs == null ? null : nonNegative(raw.durationMs)
  const errorCode = raw.errorCode == null ? null : requiredText(raw.errorCode)
  const message = raw.message == null ? null : requiredText(raw.message)
  const manifest = raw.manifest == null ? null : parseManifest(raw.manifest, project)
  const checked = status === 'CONNECTED' || status === 'FAILED'
  if (
    (status === 'UNBOUND') !== (baseUrl === null) ||
    (baseUrl !== null && (learnerAddress(baseUrl) !== baseUrl || version === 0)) ||
    checked !== (checkedAt !== null) ||
    checked !== (durationMs !== null) ||
    (status === 'CONNECTED') !== !!manifest ||
    (status === 'FAILED') !== !!errorCode ||
    (status === 'FAILED') !== !!message
  )
    throw new Error('接入状态与检查结果不符')
  return {
    projectId: project.id,
    version,
    baseUrl,
    status,
    errorCode,
    message,
    checkedAt,
    durationMs,
    manifest,
  }
}
export async function getContract(project: Project, signal: AbortSignal) {
  if (!validId(project.scenarioId)) throw new ApiError('INVALID_REQUEST', '无效场景编号。')
  return (
    await request({ url: '/scenarios/' + project.scenarioId + '/integration-contract', signal }, (raw) =>
      parseContract(raw, project),
    )
  ).data
}
function endpoint(project: Project) {
  return '/projects/' + positive(project.id) + '/integration'
}
export async function getConnection(project: Project, signal: AbortSignal) {
  return (await request({ url: endpoint(project), signal }, (raw) => parseConnection(raw, project))).data
}
export async function updateConnection(
  project: Project,
  current: Connection,
  action: IntegrationAction,
  input = '',
) {
  const baseUrl = action === 'bind' ? learnerAddress(input) : current.baseUrl
  if (
    current.projectId !== project.id ||
    project.status !== 'ACTIVE' ||
    !baseUrl ||
    (action === 'bind' && baseUrl === current.baseUrl)
  )
    throw new ApiError('INVALID_REQUEST', '请核对当前项目和学员应用地址。')
  const url = endpoint(project)
  const version = nonNegative(current.version)
  const options =
    action === 'check'
      ? { url: url + '/check', method: 'POST', data: { version }, timeout: 20_000 }
      : action === 'unbind'
        ? { url, method: 'DELETE', params: { version } }
        : { url, method: 'PUT', data: { version, baseUrl } }
  const { data: saved } = await request(options, (raw) => parseConnection(raw, project))
  if (
    saved.version !== version + 1 ||
    saved.baseUrl !== (action === 'unbind' ? null : baseUrl) ||
    (action === 'check'
      ? !saved.checkedAt
      : saved.status !== (action === 'bind' ? 'UNCHECKED' : 'UNBOUND'))
  )
    throw new ApiError('INVALID_RESPONSE', '接入回执与操作不符，请先回查接入信息。')
  return saved
}
