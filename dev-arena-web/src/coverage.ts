import type { Check, CleanupStatus, RunStatus, Suite } from './acceptance'
import type { RequirementKind } from './requirements'

export const coverageLabels = {
  PASSED: '通过',
  FAILED: '失败',
  BLOCKED: '阻塞',
  NOT_RUN: '待验收',
  UNCOVERED: '未覆盖',
}
export const reasons = {
  NO_CASES: '还没有关联用例。请先核对用例能否验证这条需求。',
  NO_RUN: '用例已关联，等待首次验收。',
  NO_SNAPSHOT: '最近一次验收没有保存需求快照，请重新验收。',
  SCENARIO_CHANGED: '场景版本已变化，请按当前场景重新验收。',
  SUITE_CHANGED: '验收套件已变化，请核对用例并重新验收。',
  RULE_CHANGED: '项目预约上限已变更，请按新规则重新验收。',
  INTEGRATION_CHANGED: '应用连接、接入版本或应用版本已变化，请核对接入信息并重新验收。',
  NOT_IN_RUN: '最近一次验收没有记录这条需求，请重新验收。',
  REQUIREMENT_CHANGED: '需求版本已变化，请按新版本重新验收。',
  MAPPING_CHANGED: '用例关联已变化，请重新验收。旧证据仍可在当时的快照查看。',
  CASE_FAILED: '至少一项关联用例失败，请核对预期与实际结果。',
  CASE_MISSING: '报告缺少部分关联用例的结果，请核对原始报告。',
  CASE_BLOCKED: '关联用例执行受阻，请先排查应用或运行环境。',
  CASE_SKIPPED: '部分检查被跳过，请在报告中排查前置步骤。',
  CLEANUP_REQUIRED: '关联用例已通过，但本轮测试预约的清理仍需复核。',
  ALL_PASSED: '关联用例全部通过。结论仅限下方用例验证的行为。',
}
export type CoverageStatus = keyof typeof coverageLabels
export type CoverageReason = keyof typeof reasons
export interface Association {
  requirementId: number
  requirementVersion: number
  title: string
  mappingVersion: number
  caseIds: string[]
}
export interface Mapping extends Association {
  projectId: number
  suiteVersion: string
  suggestedCaseIds: string[]
}
export interface CoverageEntry extends Association {
  kind: RequirementKind
  status: CoverageStatus
  reason: CoverageReason
  checks: Check[]
}
export interface CoverageRun {
  runId: string
  integrationVersion: number
  applicationVersion: string
  status: RunStatus
  cleanupStatus: CleanupStatus
}
export interface CoverageReport {
  projectId: number
  suiteVersion: string
  run?: CoverageRun
  total: number
  covered: number
  coverageRate: number
  counts: Record<CoverageStatus, number>
  requirements: CoverageEntry[]
}
export interface CoverageTarget {
  requirementId?: number
  runId?: string
}

export function sameSelection(a: Association, b: Association) {
  return a.mappingVersion === b.mappingVersion && sameCases(a.caseIds, b.caseIds)
}
export function sameCases(a: string[], b: string[]) {
  return a.length === b.length && a.every((id, i) => id === b[i])
}
// 保存按套件顺序排列，勾选的先后顺序不产生新版本。
export function orderedCases(suite: Suite, ids: string[]) {
  const chosen = new Set(ids)
  const ordered = suite.cases.map((item) => item.id).filter((id) => chosen.has(id))
  if (ordered.length !== ids.length) throw new Error('选择含重复或未知用例')
  return ordered
}
export function matchesCases(suite: Suite, ids: string[]) {
  const allowed = new Set(suite.cases.map((item) => item.id))
  return ids.every((id) => allowed.has(id))
}
export function mappingBody(current: Mapping, suite: Suite, ids: string[]) {
  if (current.suiteVersion !== suite.suiteVersion) throw new Error('用例套件已变化')
  return {
    requirementVersion: current.requirementVersion,
    suiteVersion: current.suiteVersion,
    mappingVersion: current.mappingVersion,
    caseIds: orderedCases(suite, ids),
  }
}
