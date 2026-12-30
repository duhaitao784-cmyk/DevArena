import type { Verification } from './api/projectReview'
import type { ReviewVisit } from './projectReview'

export const scoreLabels = {
  SCORED: '正式得分',
  PARTIAL: '当前分数区间',
  NO_EVIDENCE: '暂无评分依据',
  REVIEW_REQUIRED: '清理待核对',
  UNSUPPORTED: '暂不支持完整评分',
}
export const itemLabels = {
  SCORED: '已评',
  PARTIAL: '部分待评',
  WAITING: '待评',
  NOT_APPLICABLE: '不适用',
  UNAVAILABLE: '无法评估',
}
export const areas = {
  REQUIREMENTS: '需求分析',
  CHANGES: '变更管理',
  IMPLEMENTATION: '功能实现',
  INCIDENTS: '故障处理',
}
export const owners = {
  TURN_ANALYSIS: 'REQUIREMENTS',
  REQUIREMENT_REVIEW: 'REQUIREMENTS',
  SOURCE_TRACE: 'REQUIREMENTS',
  CHANGE_RESOLUTION: 'CHANGES',
  ACCEPTANCE_CHECKS: 'IMPLEMENTATION',
  REQUIREMENT_VERIFICATION: 'IMPLEMENTATION',
  INCIDENT_RESULTS: 'INCIDENTS',
} as const
export type Metric = keyof typeof owners
export type Area = keyof typeof areas
export type ScoreStatus = keyof typeof scoreLabels
export type ItemState = keyof typeof itemLabels
export interface Points {
  weight: number
  applicable: number
  earned: number
  lost: number
  pending: number
  excluded: number
}
export interface Counts {
  total: number
  met: number
  missed: number
  pending: number
}
export interface ScoreItem {
  id: Metric
  title: string
  detail: string
  state: ItemState
  points: Points
  counts: Counts | null
}
export interface Dimension {
  id: Area
  title: string
  points: Points
  items: ScoreItem[]
}

export function displayPoints(value: number) {
  return Number.isInteger(value) ? String(value) : value.toFixed(2)
}

type EvidenceTarget = { path: string; label: string; to: ReviewVisit | { view: 'overview' } }
// 只接受约定的项目内来源。跳转使用工作台路由和已校验的报告编号。
export function evidenceTarget(id: Metric, v: Verification): EvidenceTarget {
  const overview = { path: '/review', label: '查看项目概览', to: { view: 'overview' } } as const
  switch (id) {
    case 'TURN_ANALYSIS':
      return overview
    case 'REQUIREMENT_REVIEW':
      return { path: '/requirements', label: '查看需求清单', to: { view: 'requirements' } }
    case 'SOURCE_TRACE':
      return {
        path: '/requirements?status=CONFIRMED',
        label: '查看已确认需求',
        to: { view: 'requirements', preset: 'CONFIRMED' },
      }
    case 'CHANGE_RESOLUTION':
      return { path: '/change-requests', label: '查看变更申请', to: { view: 'changes' } }
  }
  if (!v.coverage) return overview
  if (id === 'ACCEPTANCE_CHECKS') {
    const runId = v.latestRunId ?? undefined
    return {
      path: '/acceptance/runs' + (runId ? '/' + runId : ''),
      label: v.acceptance ? '查看验收报告' : runId ? '查看已过期的报告' : '前往接入验收',
      to: { view: 'acceptance', runId },
    }
  }
  if (id === 'REQUIREMENT_VERIFICATION')
    return { path: '/acceptance/coverage', label: '查看需求覆盖', to: { view: 'coverage' } }
  const asOfRunId = v.incidents.asOfRunId ?? undefined
  return {
    path: '/incidents/review' + (asOfRunId ? '?asOfRunId=' + asOfRunId : ''),
    label: asOfRunId ? '回看本轮演练' : '查看演练复盘',
    to: { view: 'incidents', review: '1', asOfRunId },
  }
}

// 只解释当前指标，不额外生成评审或推测未完成事项的结果。
export function nextStep(row: ScoreItem, v: Verification) {
  const c = row.counts
  if (!c) return ''
  switch (row.id) {
    case 'TURN_ANALYSIS':
      return !c.total
        ? '完成一轮甲方访谈后，再从回答提取需求。'
        : c.pending
          ? '先核对最早待分析的问答，再提取需求。'
          : ''
    case 'REQUIREMENT_REVIEW':
      return !c.total
        ? '从已保存的访谈问答中提取需求。'
        : c.pending
          ? '对照甲方原话审核草稿。确认和驳回都算完成审核。'
          : ''
    case 'SOURCE_TRACE':
      return !c.total
        ? '先确认需求，再核对访谈出处。'
        : c.missed
          ? '核对缺少出处的已确认需求。后续从原问答提取，保留消息编号和引文。'
          : ''
    case 'CHANGE_RESOLUTION':
      return c.pending ? '核对申请方案和影响范围，决定批准或驳回。审批前仍以原版本为准。' : ''
    case 'ACCEPTANCE_CHECKS':
      if (v.coverage?.reason === 'RULE_CHANGED')
        return '预约上限已变更，请核对学员应用并重新验收两个日期边界。'
      if (v.acceptance?.cleanupStatus === 'REVIEW_REQUIRED') return '先按报告中的预约编号核对清理情况。'
      if (!v.acceptance)
        return v.latestRunId
          ? '最近的验收报告已过期，请核对接入和版本后重新验收。'
          : '接入测试应用并完成一次自动验收。'
      return c.missed
        ? '对照报告中的预期和实际响应，修复失败项后重新验收。'
        : c.pending
          ? '阻塞和跳过的检查仍待评，请排查运行条件后重新验收。'
          : ''
    case 'REQUIREMENT_VERIFICATION':
      if (!c.total) return '确认需求并关联能验证它的用例。'
      if (c.missed) return '按需求核对失败的用例，修复后重新验收。'
      if (v.coverage?.uncovered) return '核对未覆盖需求，关联能验证其行为的用例，再执行验收。'
      return c.pending ? '核对需求版本和关联用例，再执行验收。只有当前版本的通过记录才得分。' : ''
    case 'INCIDENT_RESULTS':
      if (v.incidents?.cleanupReviewCount) return '先核对本轮的清理警告。重跑成功后，原警告仍需处理。'
      if (!v.acceptance) return '先取得当前版本的验收报告，再检查演练条件。'
      if (c.missed) return '回查失败题目的执行记录，修复后重跑。每题只采用本轮最近一次结果。'
      return c.pending ? '检查未执行或阻塞题目的前置条件，完成剩余演练。' : ''
  }
}

// 优先定位本轮清理问题，其次是已经失分和尚待评估的指标。
export function firstArea(dimensions: Dimension[], verification: Verification) {
  if (verification.acceptance?.cleanupStatus === 'REVIEW_REQUIRED') return 'IMPLEMENTATION'
  if (verification.incidents?.cleanupReviewCount) return 'INCIDENTS'
  return (
    dimensions.find((d) => d.items.some((i) => i.counts?.missed)) ??
    dimensions.find((d) => d.items.some((i) => i.state === 'WAITING' || i.state === 'PARTIAL')) ??
    dimensions[0]!
  ).id
}
