import { receipt, room, summary } from './acceptance-data'
import { drill } from './incident-data'
import type { EventType } from '../src/projectReview'

export const base = '/api/v1/projects/7'
const run = receipt(5),
  incident = drill()
export const executionId = '8b108705-f768-402e-a15a-78153285404d'
const start = room.createdAt
const submitted = '2026-12-28T02:50:00Z'
const decided = '2026-12-28T02:54:00Z'
const calls = {
  modelCalls: 1,
  toolCalls: 0,
  reportedCalls: 0,
  inputTokens: null,
  outputTokens: null,
  totalTokens: null,
  durationMs: 21,
}

export function overview() {
  return {
    project: { ...room },
    interviews: { conversations: 1, turns: 1, analyzed: 1, pending: 0 },
    requirements: { total: 1, drafts: 0, confirmed: 1, rejected: 0, confirmedWithSource: 1 },
    changes: { total: 1, pending: 0, approved: 1, rejected: 0 },
    history: {
      acceptanceRuns: 1,
      incidentRuns: 1,
      acceptanceCleanupReviews: 0,
      incidentCleanupReviews: 0,
    },
    executions: {
      ...calls,
      executionCount: 1,
      succeededCount: 1,
      failedCount: 0,
      partialCount: 0,
      skippedCount: 0,
      cancelledCount: 0,
    },
    verification: {
      state: 'CURRENT',
      latestRunId: run.runId,
      acceptance: summary(run),
      coverage: {
        total: 1,
        covered: 1,
        coverageRate: 100,
        passed: 0,
        failed: 0,
        blocked: 0,
        notRun: 1,
        uncovered: 0,
        reason: null,
      },
      incidents: {
        status: 'PARTIAL',
        acceptanceRunId: run.runId,
        catalogRevision: incident.catalogRevision,
        asOfRunId: incident.runId,
        runCount: 1,
        total: 3,
        passed: 1,
        failed: 0,
        blocked: 0,
        notRun: 2,
        triggered: 1,
        cleanupReviewCount: 0,
      },
    },
    findings: [
      {
        code: 'RETEST_REQUIREMENTS',
        message: '当前版本尚未验证。',
        source: base + '/acceptance/coverage',
      },
      { code: 'INCIDENTS', message: '还有两道演练题未完成。', source: base + '/incidents/review' },
    ],
  }
}

export function trace() {
  const result = { operation: 'INTERVIEW', status: 'SUCCEEDED', errorCode: null, durationMs: 21 }
  return {
    execution: { ...result, executionId, projectId: 7, startedAt: start, ...calls },
    steps: [
      {
        ...result,
        agentId: 'client',
        operation: 'CHAT',
        calls: [
          {
            type: 'MODEL',
            name: 'demo',
            status: 'SUCCEEDED',
            errorCode: null,
            durationMs: 19,
            usage: null,
          },
        ],
      },
    ],
  }
}
export const change = {
  id: 4,
  projectId: 7,
  requirementId: 11,
  baseVersion: 2,
  status: 'APPROVED',
  before: { title: '预约范围', description: '从今天到第七天都可以预约。', kind: 'CONSTRAINT' },
  proposed: {
    title: '按当地日期判断预约范围',
    description: '从今天到第七天都可以预约。',
    kind: 'CONSTRAINT',
  },
  reason: '明确日期口径',
  impact: '核对第七天的边界',
  sourceMessageId: null,
  sourceQuote: null,
  sourceSessionId: null,
  sourceSequenceNo: null,
  decisionReason: null,
  appliedVersion: 3,
  createdAt: submitted,
  decidedAt: decided,
}
export function snapshot(version: number) {
  const createdAt = version === 3 ? decided : start
  return {
    createdAt,
    version,
    changeType: ['CREATED', 'CONFIRMED', 'UPDATED'][version - 1],
    reason: version === 3 ? change.reason : null,
    changeRequestId: version === 3 ? 4 : null,
    snapshot: {
      ...(version === 3 ? change.proposed : change.before),
      id: 11,
      projectId: 7,
      version,
      status: version === 1 ? 'DRAFT' : 'CONFIRMED',
      sourceMessageId: 2,
      sourceSessionId: 'client',
      sourceQuote: '第七天也可以预约。',
      sourceSequenceNo: 2,
    },
  }
}

function event(
  type: EventType,
  id: number,
  title: string,
  status: string | null,
  path: string,
  details: object | null,
  occurredAt = start,
) {
  return { eventId: type + '-' + id, type, title, status, source: base + path, details, occurredAt }
}
function versionEvent(version: number) {
  const row = snapshot(version)
  return event(
    'REQUIREMENT_VERSION',
    version,
    '需求 #11 形成第 ' + version + ' 版',
    row.snapshot.status,
    '/requirements/11/changes/' + version,
    {
      requirementId: 11,
      version,
      originalMessageId: 2,
      changeType: row.changeType,
      changeRequestId: row.changeRequestId,
    },
    row.createdAt,
  )
}
export function timeline() {
  const request = { changeRequestId: 4, requirementId: 11, sourceMessageId: null }
  const common = { integrationVersion: 2, cleanupStatus: 'VERIFIED' }
  return [
    event('PROJECT_CREATED', 7, '创建项目', null, '', null),
    event('AGENT_EXECUTION', 9, '执行访谈', 'SUCCEEDED', '/executions/' + executionId, {
      executionId,
      operation: 'INTERVIEW',
    }),
    event('INTERVIEW_TURN', 2, '完成一轮访谈', null, '/conversations/client/messages?after=0&limit=2', {
      sessionId: 'client',
      answerMessageId: 2,
      questionSequence: 1,
      answerSequence: 2,
    }),
    versionEvent(1),
    versionEvent(2),
    event('ACCEPTANCE_RUN', 15, '执行自动验收', 'PASSED', '/acceptance/runs/' + run.runId, {
      ...common,
      runId: run.runId,
    }),
    event('INCIDENT_RUN', 5, '执行故障演练', 'PASSED', '/incidents/runs/' + incident.runId, {
      ...common,
      runId: incident.runId,
      incidentId: incident.incidentId,
      acceptanceRunId: run.runId,
    }),
    event(
      'CHANGE_REQUESTED',
      4,
      '提交变更申请 #4',
      'PENDING',
      '/change-requests/4',
      { ...request, requirementVersion: 2 },
      submitted,
    ),
    versionEvent(3),
    event(
      'CHANGE_DECIDED',
      4,
      '批准变更申请 #4',
      'APPROVED',
      '/change-requests/4',
      { ...request, requirementVersion: 3 },
      decided,
    ),
  ]
}
