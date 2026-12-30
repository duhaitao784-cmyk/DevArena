import { isObject } from './api/catalog'
import { nonNegative, positive } from './api/projects'

// 报告中的两项都缺失时表示 V1.3 以前的历史，不能用今天的参数补填。
export interface RuleSnapshot {
  maxDaysAhead?: number
  ruleChangeId?: number
}
export interface BookingWindowRule {
  maxDaysAhead: number
  ruleChangeId: number
  requirementId: number | null
  requirementVersion: number | null
}
export interface BookingWindowChange {
  baseChangeId: number
  fromDays: number
  toDays: number
}

export function parseRuleSnapshot(raw: Record<string, unknown>) {
  if (raw.maxDaysAhead === undefined && raw.ruleChangeId === undefined) return {}
  const maxDaysAhead = positive(raw.maxDaysAhead)
  const ruleChangeId = nonNegative(raw.ruleChangeId)
  if (ruleChangeId && maxDaysAhead > 30) throw new Error('验收参数超出范围')
  return { maxDaysAhead, ruleChangeId }
}
export function parseRule(raw: unknown): BookingWindowRule {
  if (!isObject(raw)) throw new Error('缺少项目预约上限')
  const { maxDaysAhead, ruleChangeId } = parseRuleSnapshot(raw)
  if (maxDaysAhead === undefined || ruleChangeId === undefined) throw new Error('缺少项目预约上限')
  const requirementId = raw.requirementId == null ? null : positive(raw.requirementId)
  const requirementVersion = raw.requirementVersion == null ? null : positive(raw.requirementVersion)
  if (
    ruleChangeId
      ? !requirementId || !requirementVersion || requirementVersion < 2
      : requirementId || requirementVersion
  )
    throw new Error('项目规则的来源不完整')
  return { maxDaysAhead, ruleChangeId, requirementId, requirementVersion }
}
export function parseRuleChange(raw: unknown): BookingWindowChange {
  if (!isObject(raw)) throw new Error('缺少预约上限变更')
  const baseChangeId = nonNegative(raw.baseChangeId)
  const fromDays = positive(raw.fromDays)
  const toDays = positive(raw.toDays)
  if (toDays > 30 || fromDays === toDays || (baseChangeId && fromDays > 30))
    throw new Error('预约上限必须设为与当前上限不同的 1 至 30 天')
  return { baseChangeId, fromDays, toDays }
}

export function sameRuleChange(a?: BookingWindowChange, b?: BookingWindowChange) {
  return a?.baseChangeId === b?.baseChangeId && a?.fromDays === b?.fromDays && a?.toDays === b?.toDays
}

export function differentWindow(a: RuleSnapshot, b: RuleSnapshot) {
  return (
    (a.ruleChangeId ?? 0) !== (b.ruleChangeId ?? 0) ||
    (a.maxDaysAhead !== undefined && b.maxDaysAhead !== undefined && a.maxDaysAhead !== b.maxDaysAhead)
  )
}

export function windowCase(id: string) {
  return id === 'LAST_BOOKABLE_DAY' || id === 'OUTSIDE_WINDOW'
}
export function windowDescription(days: number) {
  return `按门店当地日期计算，今天算第 0 天，从今天到第 ${days} 天都可以预约，含首尾两天。开始时间正好是现在可以订，已经过去的时段不能订。`
}
