import type { WindowResult } from './practice'

export const connectionLabels = {
  UNBOUND: '未绑定',
  UNCHECKED: '待检查',
  CONNECTED: '已连接',
  FAILED: '检查失败',
}
export type ConnectionStatus = keyof typeof connectionLabels
export type IntegrationAction = 'bind' | 'unbind' | 'check'
export interface Contract {
  protocolVersion: number
  manifestPath: string
  scenarioId: string
  scenarioRevision: number
  supportedCapabilities: string[]
}
export interface Manifest {
  bookingWindow?: WindowResult
  protocolVersion: number
  scenarioId: string
  scenarioRevision: number
  applicationVersion: string
  status: 'UP'
  capabilities: string[]
}
export interface Connection {
  projectId: number
  version: number
  baseUrl: string | null
  status: ConnectionStatus
  errorCode: string | null
  message: string | null
  checkedAt: string | null
  durationMs: number | null
  manifest: Manifest | null
}
const labels: Record<string, string> = {
  QUERY_AVAILABLE_SEATS: '查询空位',
  CREATE_RESERVATION: '创建预约',
  QUERY_RESERVATION: '查询预约',
  CANCEL_RESERVATION: '取消预约',
  RESERVATION_NOTIFICATION: '预约通知',
  QUERY_MENU: '查询菜单',
  CREATE_ORDER: '创建订单',
  QUERY_ORDER: '查询订单',
  CANCEL_ORDER: '取消订单',
}
export function capabilityLabel(action: string) {
  return Object.hasOwn(labels, action) ? labels[action] : action
}
export function connectionHint(code: string) {
  switch (code) {
    case 'CONNECTION_FAILED':
    case 'CHECK_TIMEOUT':
      return '确认示例或自己的应用正在运行，核对端口后再检查。'
    case 'SCENARIO_MISMATCH':
    case 'REVISION_MISMATCH':
    case 'PROTOCOL_MISMATCH':
      return '请对照接入说明，核对清单中的场景编号、修订和协议版本。'
    case 'APPLICATION_NOT_READY':
      return '等待应用就绪，清单中的状态应为 UP。'
    case 'INVALID_CAPABILITIES':
      return '清单只能声明当前场景支持的动作，名称不能重复。'
    default:
      return '确认清单路径直接返回 HTTP 200 和规定的 JSON 字段。'
  }
}
// 与后端的回环地址规则一致。端口是否获准由后端配置决定。
export function learnerAddress(input: string) {
  const match = /^http:\/\/(?:localhost|127\.0\.0\.1):([1-9][0-9]{0,4})\/?$/i.exec(input.trim())
  const port = Number(match?.[1])
  return port >= 1024 && port <= 65535 ? 'http://127.0.0.1:' + port : undefined
}
export function validApplicationVersion(value: string) {
  return /^[a-zA-Z0-9][A-Za-z0-9._+-]{0,63}$/.test(value)
}
export function missingCapabilities(required: string[], manifest?: Manifest | null) {
  return required.filter((name) => !manifest?.capabilities.includes(name))
}
export function fitsContract(contract: Contract, manifest: Manifest) {
  return (
    contract.protocolVersion === manifest.protocolVersion &&
    contract.scenarioId === manifest.scenarioId &&
    contract.scenarioRevision === manifest.scenarioRevision &&
    manifest.capabilities.every((action) => contract.supportedCapabilities.includes(action))
  )
}
