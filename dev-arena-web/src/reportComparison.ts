import { runKey } from './acceptance'
import type { ReportSummary } from './api/projectFeedback'
import { displayPoints } from './projectScore'

export interface ReportPair {
  fromReportId: string
  toReportId: string
}

export const comparisonBases = {
  FINAL_SCORES: '正式成绩',
  PARTIAL_RANGES: '分数区间',
  NOW_SCORED: '已出正式成绩',
  NOW_PARTIAL: '重新出现待评项',
  SCOPE_CHANGED: '计分范围变化',
}

export const changes = {
  IMPROVED: '有进步',
  REGRESSED: '有退步',
  NEW_LOSS: '新增失分',
  MORE_PENDING: '待评分值增加',
  MIXED: '得分与失分均增加',
  SCOPE_CHANGED: '适用范围变化',
  EVIDENCE_CHANGED: '依据变化',
  UNCHANGED: '无变化',
}
export const progressLabels = {
  improved: '有进步',
  regressed: '有退步',
  failed: '有失分',
  pending: '仍待评',
}
export type ProgressKey = keyof typeof progressLabels
export const progressKeys = Object.keys(progressLabels) as ProgressKey[]
export function reportPair(from: unknown, to: unknown): ReportPair | undefined {
  if (!runKey(from) || !runKey(to) || from === to) return
  return { fromReportId: from, toReportId: to }
}
export function signed(value: number) {
  return (value > 0 ? '+' : '') + displayPoints(value)
}

// 列表按保存顺序倒排。同一毫秒保存的报告仍然可以按位置区分。
export interface SelectedPair {
  from: ReportSummary
  to: ReportSummary
}
export function selectedPair(rows: ReportSummary[], picks: string[]): SelectedPair | undefined {
  if (picks.length !== 2) return
  const [to, from] = rows.filter((r) => picks.includes(r.reportId))
  if (from && to && from.reportId !== to.reportId) return { from, to }
}
