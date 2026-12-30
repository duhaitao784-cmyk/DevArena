import { room } from './acceptance-data'
import { blocked, drill, duplicate, topics } from './incident-data'
import type { IncidentReport, Topic } from '../src/incidents'
import type { IncidentReview, ReviewEntry } from '../src/incidentReview'

function pending(topic: Topic, past: boolean): ReviewEntry {
  return {
    incidentId: topic.id,
    title: topic.title,
    status: 'NOT_RUN',
    code: past ? 'NO_RECORD_AS_OF' : 'PREREQUISITES_MET',
    runId: null,
    startedAt: null,
    durationMs: null,
    runCount: 0,
    triggered: null,
    cleanupStatus: null,
    cleanupReviewCount: 0,
    previous: null,
    evidence: [],
  }
}
export function reviewed(report: IncidentReport): ReviewEntry {
  const { incidentId, title, code, status, runId, startedAt, durationMs, triggered, cleanup } = report
  return {
    incidentId,
    title,
    code,
    status,
    runId,
    startedAt,
    durationMs,
    triggered,
    cleanupStatus: cleanup.status,
    cleanupReviewCount: Number(cleanup.status === 'REVIEW_REQUIRED'),
    runCount: 1,
    previous: null,
    evidence: [report.message],
  }
}

export function partial(scope: IncidentReview['scope'] = 'CURRENT'): IncidentReview {
  const first = drill(),
    past = scope !== 'CURRENT',
    limited = scope === 'RECORDED_ONLY'
  const missing = limited ? [] : topics.slice(1)
  return {
    projectId: room.id,
    scenarioId: room.scenarioId,
    scenarioRevision: room.scenarioRevision,
    catalogRevision: first.catalogRevision,
    baseline: first.baseline,
    asOfRunId: first.runId,
    scope,
    total: limited ? null : 3,
    notRun: limited ? null : 2,
    runCount: 1,
    triggered: 1,
    passed: 1,
    failed: 0,
    blocked: 0,
    cleanupReviewCount: 0,
    status: 'PARTIAL',
    summary: limited
      ? '通过 1 题，失败 0 题，阻塞 0 题。原目录不可用，仅统计有记录的题目。'
      : '通过 1 题，失败 0 题，阻塞 0 题，未执行 2 题。',
    incidents: [reviewed(first), ...missing.map((t) => pending(t, past))],
    recommendations: missing.map((t) => ({
      kind: past ? 'PREPARE' : 'RUN',
      incidentId: t.id,
      runId: null,
      advice: past
        ? '截至所选演练尚无记录。补测前请查看当前项目预检。'
        : '前置检查已通过，可执行这道演练并核对回执。',
    })),
  }
}

export function freshReview(): IncidentReview {
  return {
    ...partial(),
    status: 'NOT_RUN',
    summary: '通过 0 题，失败 0 题，阻塞 0 题，未执行 3 题。',
    passed: 0,
    notRun: 3,
    runCount: 0,
    triggered: 0,
    baseline: null,
    asOfRunId: null,
    incidents: topics.map((t) => ({ ...pending(t, false), code: 'NOT_BOUND' })),
    recommendations: topics.map((t) => ({
      kind: 'PREPARE',
      incidentId: t.id,
      runId: null,
      advice: '请先绑定学员应用。',
    })),
  }
}

export function recovery(): IncidentReview {
  const latest = drill(1, 6),
    warning = duplicate(),
    second = blocked()
  return {
    ...partial(),
    asOfRunId: latest.runId,
    status: 'REVIEW_REQUIRED',
    summary: '通过 2 题，失败 0 题，阻塞 1 题，未执行 0 题。有 1 份报告留下清理警告，请先按原记录核对。',
    passed: 2,
    blocked: 1,
    notRun: 0,
    runCount: 4,
    triggered: 2,
    cleanupReviewCount: 1,
    incidents: [
      {
        ...reviewed(latest),
        runCount: 2,
        cleanupReviewCount: 1,
        previous: {
          runId: warning.runId,
          status: warning.status,
          code: warning.code,
          change: 'RECOVERED',
        },
      },
      reviewed(second),
      reviewed(drill(3)),
    ],
    recommendations: [
      {
        kind: 'CLEANUP',
        incidentId: warning.incidentId,
        runId: warning.runId,
        advice: '请核对原报告的清理回执。',
      },
      {
        kind: 'INVESTIGATE',
        incidentId: second.incidentId,
        runId: second.runId,
        advice: '请排查座位情况。',
      },
    ],
  }
}

// 一次演练后的固定截止点。历史文档中的未执行项与 CURRENT 的实时预检建议不同。
export const markdown = `# 项目 7 · 故障演练复盘

场景 study-room v4 · 演练目录 v3 · 应用 0.3.0+qa · 接入版本 2 · 验收套件 0.5.3

正常验收编号 ${drill().baseline.acceptanceRunId}

截至演练 ${drill().runId}

## 结论

**证据不全**　通过 1 题，失败 0 题，阻塞 0 题，未执行 2 题。

本次范围包含 1 份报告。按各题最后一次结果统计，1 题确认了故障触发。

## 建议处理顺序

1. **booking-02**　截至所选演练尚无记录。补测前请查看当前项目预检。
2. **booking-03**　截至所选演练尚无记录。补测前请查看当前项目预检。

## booking-01 · 我到底订了几次？

**通过**　RETRY\\_VERIFIED

共 1 次 · 最近一次耗时 144 毫秒 · 已核实触发

开始时间 ${drill().startedAt} · 报告 ${drill().runId}

- 回执指向同一笔预约

## booking-02 · 最后一张靠窗座位

**未执行**　NO\\_RECORD\\_AS\\_OF

## booking-03 · 预约结果还没到

**未执行**　NO\\_RECORD\\_AS\\_OF
`
