import { runLabels } from './acceptance'
import { deliveryLabels } from './api/deliveries'
import type { PracticeCheck } from './api/deliveryPerformance'
import type { ProjectEvent } from './api/projectEvents'
import { requestStates } from './changes'
import { statusLabels } from './requirements'

export const verificationLabels = {
  CURRENT: '验收依据有效',
  NOT_RUN: '尚未验收',
  STALE: '依据已过期',
  NO_SUITE: '暂无验收套件',
  SCENARIO_UNAVAILABLE: '原场景不可用',
}
export const eventLabels = {
  PROJECT_CREATED: '项目创建',
  AGENT_EXECUTION: 'Agent 执行',
  INTERVIEW_TURN: '访谈问答',
  REQUIREMENT_VERSION: '需求版本',
  CHANGE_REQUESTED: '提交变更',
  CHANGE_DECIDED: '审批变更',
  ACCEPTANCE_RUN: '自动验收',
  INCIDENT_RUN: '故障演练',
  CLIENT_TASK: '甲方来信',
  CLIENT_DELIVERY: '甲方交付',
}
export type EventType = keyof typeof eventLabels
export const operationLabels = {
  CHAT: '角色对话',
  STREAM_CHAT: '流式对话',
  INTERVIEW: '甲方访谈',
  EXTRACT_REQUIREMENTS: '提取需求',
  ASK_REQUIREMENTS: '需求问答',
  REVIEW_PROJECT: '项目评审',
  REVIEW_DELIVERY: '甲方交付反馈',
}
export const executionLabels = {
  SUCCEEDED: '成功',
  FAILED: '失败',
  PARTIAL: '部分完成',
  SKIPPED: '已跳过',
  CANCELLED: '已取消',
}
const eventStatusLabels = {
  ...runLabels,
  ...requestStates,
  ...executionLabels,
  ...statusLabels,
}
export function eventStatusLabel(event: ProjectEvent) {
  if (event.type === 'CLIENT_DELIVERY')
    return event.status === 'LEGACY' ? '旧版已交付' : deliveryLabels[event.status]
  return event.status ? eventStatusLabels[event.status] : ''
}
export type ReviewRoute = {
  timeline?: '1'
  type?: EventType
  score?: '1'
  feedback?: '1'
  reportId?: string
  compare?: '1'
  fromReportId?: string
  toReportId?: string
}
export type ReviewPreset =
  'DRAFT' | 'CONFIRMED' | 'PENDING' | 'UNCOVERED' | 'NOT_RUN' | 'REVIEW_REQUIRED'
export type ReviewVisit =
  | { view: 'letter'; taskId: number }
  | { view: 'regression'; taskId?: number; check?: PracticeCheck; checklist?: boolean }
  | { view: 'review'; feedback: '1'; reportId: string }
  | { view: 'interview'; sessionId?: string }
  | { view: 'requirements'; requirementId?: number; preset?: 'DRAFT' | 'CONFIRMED' }
  | { view: 'changes'; requestId?: number; preset?: 'PENDING' }
  | { view: 'acceptance'; runId?: string; preset?: 'REVIEW_REQUIRED' }
  | { view: 'coverage'; runId?: string; requirementId?: number; preset?: 'UNCOVERED' | 'NOT_RUN' }
  | { view: 'incidents'; runId?: string; history?: '1'; preset?: 'REVIEW_REQUIRED' }
  | { view: 'incidents'; review: '1'; asOfRunId?: string }
export interface TurnRef {
  sessionId: string
  answerSequence: number
  answerMessageId?: number
}

const clock = new Intl.DateTimeFormat('zh-CN', {
  hour12: false,
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
})
const calendar = new Intl.DateTimeFormat('zh-CN', { year: 'numeric', month: '2-digit', day: '2-digit' })
export function eventTime(iso: string, precise = false) {
  const date = new Date(iso)
  return clock.format(date) + (precise ? '.' + String(date.getMilliseconds()).padStart(3, '0') : '')
}
export function eventDay(iso: string) {
  return calendar.format(new Date(iso))
}
