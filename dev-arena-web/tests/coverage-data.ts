import type { Report } from '../src/acceptance'
import type { CoverageEntry, Mapping } from '../src/coverage'
import { receipt, room, suite } from './acceptance-data'
export const booking: CoverageEntry = {
  requirementId: 12,
  requirementVersion: 2,
  title: '座位冲突',
  kind: 'CONSTRAINT',
  caseIds: [],
  mappingVersion: 0,
  status: 'UNCOVERED',
  reason: 'NO_CASES',
  checks: [],
}
export const preference: CoverageEntry = {
  ...booking,
  requirementId: 14,
  title: '取消预约的提前通知时间',
  kind: 'PREFERENCE',
}
export const suggestion = ['CREATE', 'REJECT_OVERLAP']
export function assigned(ids = suggestion, version = 1): CoverageEntry {
  return {
    ...booking,
    caseIds: ids,
    mappingVersion: version,
    ...(ids.length ? ({ status: 'NOT_RUN', reason: 'NO_RUN' } as const) : {}),
  }
}
export function mapping(entry = booking): Mapping {
  const { requirementId, requirementVersion, title, mappingVersion, caseIds } = entry
  return {
    projectId: room.id,
    requirementId,
    requirementVersion,
    title,
    mappingVersion,
    caseIds,
    suiteVersion: suite.suiteVersion,
    suggestedCaseIds: entry.kind === 'PREFERENCE' ? [] : suggestion,
  }
}
export function passed(run = receipt()): CoverageEntry {
  return { ...assigned(), status: 'PASSED', reason: 'ALL_PASSED', checks: run.checks.slice(0, 2) }
}
export function coverage(entries: CoverageEntry[], run?: Report) {
  const total = entries.length
  const count = (status: CoverageEntry['status']) =>
    entries.filter((row) => row.status === status).length
  const uncovered = count('UNCOVERED'),
    covered = total - uncovered
  return {
    projectId: room.id,
    suiteVersion: run?.suiteVersion ?? suite.suiteVersion,
    runId: run?.runId ?? null,
    runIntegrationVersion: run?.integrationVersion ?? null,
    applicationVersion: run?.applicationVersion ?? null,
    runStatus: run?.status ?? null,
    cleanupStatus: run?.cleanup.status ?? null,
    total,
    covered,
    coverageRate: total ? Number(((100 * covered) / total).toFixed(2)) : 0,
    passed: count('PASSED'),
    failed: count('FAILED'),
    blocked: count('BLOCKED'),
    notRun: count('NOT_RUN'),
    uncovered,
    requirements: entries,
  }
}
