import type { Page } from '@playwright/test'
import { room } from '../acceptance-data'
import { ready } from '../client-task-data'
import { closed, failed, fixed, withDelivery } from '../delivery-performance-data'
import { base } from '../project-review-data'
import { projectServer } from './project-api'

const root = base + '/regressions'
export const batchesPath = root + '/batches'
const tasks = [
  { taskId: 9, check: 'LAST_CREATE', checkTitle: '最后一天订座', failedAttempt: 1 },
  { taskId: 8, check: 'LAST_QUERY', checkTitle: '最后一天查空位', failedAttempt: 2 },
  { taskId: 8, check: 'OLD_ORDER', checkTitle: '旧单回查与重放', failedAttempt: 2 },
]
const context = {
  projectId: room.id,
  integrationVersion: 3,
  applicationVersion: '0.3.0-q10-c7',
  ruleChangeId: 35,
  maxDaysAhead: 10,
}
type Selection = { taskId: number; check: string; failedAttempt: number; attempts: number }
type Outcome = 'PASSED' | 'FAILED' | 'BLOCKED' | 'SKIPPED'
type Mode = 'normal' | 'paused' | 'offline' | 'unsaved' | 'mismatch' | 'archived' | 'active'
const same = (a: Selection, b: Selection) => a.taskId === b.taskId && a.check === b.check

function evidence(check: string, status: Outcome, id: string) {
  const { checks, cleanup } = (status === 'FAILED' ? failed : fixed).inspection
  const trial = check === 'LAST_CREATE'
  const steps = trial ? [checks[0], checks[2]] : check === 'LAST_QUERY' ? [checks[0]] : []
  const pending = {
    customerId: 'practice-' + id,
    requestId: 'practice-' + id + '-last',
    reservationId: null,
    slot: failed.lastDay,
    code: 'CANCEL_UNCONFIRMED',
  }
  return {
    checks: steps,
    cleanup:
      status === 'BLOCKED'
        ? { ...failed.inspection.cleanup, status: 'REVIEW_REQUIRED', pending: [pending] }
        : trial
          ? cleanup
          : failed.inspection.cleanup,
    existingOrder: check === 'OLD_ORDER' ? 'PASSED' : null,
  }
}

function batch(
  batchId: string,
  version: typeof context,
  selected: Selection[],
  attempt: number,
  outcome: 'fail' | 'pause' | 'pass',
  previous?: ReturnType<typeof baseline>,
) {
  const startedAt = new Date(Date.UTC(2027, 0, 1, 3, 40 + attempt)).toISOString()
  const completedAt = new Date(Date.parse(startedAt) + 5000).toISOString()
  const pause = outcome === 'pause'
  const items = selected.map((item, i) => {
    const status: Outcome = pause
      ? i === 0
        ? 'BLOCKED'
        : 'SKIPPED'
      : item.check === 'LAST_CREATE' && outcome === 'fail'
        ? 'FAILED'
        : 'PASSED'
    const runId = crypto.randomUUID()
    const prior = previous?.items.find((row) => same(row, item))
    const run =
      status === 'SKIPPED'
        ? null
        : {
            ...version,
            taskId: item.taskId,
            check: item.check,
            runId,
            attempt: item.attempts + 1,
            failedAttempt: item.failedAttempt,
            startedAt,
            completedAt,
            status,
            reason: pause ? '试订清理未确认，请先核对原请求。' : null,
            inspection: evidence(item.check, status, runId),
          }
    return {
      ...item,
      runId,
      status,
      run,
      previous: previous && prior ? { ...previous.info, status: prior.status } : null,
    }
  })
  return {
    ...version,
    batchId,
    attempt,
    startedAt,
    completedAt,
    items,
    status: pause ? 'PAUSED' : 'COMPLETED',
    reason: pause ? '试订清理未确认，后续题目已跳过。' : null,
    passed: items.filter((row) => row.status === 'PASSED').length,
    failed: items.filter((row) => row.status === 'FAILED').length,
    blocked: items.filter((row) => row.status === 'BLOCKED').length,
    skipped: items.filter((row) => row.status === 'SKIPPED').length,
  }
}

function baseline(
  data: typeof context & {
    batchId: string
    attempt: number
    items: Array<Selection & { status: Outcome }>
  },
) {
  const { batchId, attempt, integrationVersion, applicationVersion, ruleChangeId, maxDaysAhead } = data
  return {
    info: { batchId, attempt, integrationVersion, applicationVersion, ruleChangeId, maxDaysAhead },
    items: data.items,
  }
}

export async function batchServer(page: Page, mode: Mode = 'normal') {
  const version = { ...context }
  const batches: ReturnType<typeof batch>[] = []
  const archived = mode === 'archived'
  const oldReport = crypto.randomUUID()
  let task = { ...ready, deliveryRunId: fixed.runId, lastDelivery: failed }
  let active = mode === 'active'
  let checks = 0
  if (active) {
    const selected = tasks.map(({ taskId, check, failedAttempt }) => ({
      taskId,
      check,
      failedAttempt,
      attempts: 0,
    }))
    batches.push(batch(crypto.randomUUID(), version, selected, 1, 'fail'))
  }
  function notebook() {
    const items = tasks.map(({ failedAttempt, ...topic }) => {
      const runs = (active ? [] : batches)
        .flatMap((b) => b.items)
        .filter((row) => row.run && row.taskId === topic.taskId && row.check === topic.check)
      const latest = runs[0]?.run ?? null
      const current =
        latest?.integrationVersion === version.integrationVersion &&
        latest.ruleChangeId === version.ruleChangeId
      const outcome = current ? latest.status : null
      const earlier = topic.taskId === 8
      return {
        ...topic,
        title: earlier ? '恢复常规预约' : closed.title,
        fromDays: earlier ? 10 : 7,
        toDays: earlier ? 7 : 10,
        action: '按当前预约上限复测。',
        verify: '核对目标和清理结果。',
        failed: { attempt: failedAttempt, runId: earlier ? oldReport : failed.runId },
        fixed: null,
        latest,
        attempts: runs.length,
        failures: runs.filter((row) => row.status === 'FAILED').length,
        state: outcome === 'PASSED' ? 'VERIFIED' : outcome === 'FAILED' ? 'REGRESSED' : 'PENDING',
        risk: outcome === 'PASSED' ? 'VERIFIED' : (outcome ?? 'PENDING'),
      }
    })
    const count = (risk: string) => items.filter((i) => i.risk === risk).length
    const summary = {
      total: items.length,
      verified: count('VERIFIED'),
      failed: count('FAILED'),
      pending: count('PENDING'),
      blocked: count('BLOCKED'),
      stale: items.filter((i) => i.latest && i.risk === 'PENDING').length,
      repeated: items.filter((i) => i.failures >= 2).length,
      cleanupReviews: items.filter((i) => i.latest?.inspection.cleanup.status === 'REVIEW_REQUIRED')
        .length,
      advice: count('BLOCKED') ? '先核对遗留试订。' : '交付前请核对清单。',
    }
    return {
      ...version,
      unavailable: archived ? '项目已归档' : null,
      activeBatchId: active ? batches[0]!.batchId : null,
      items,
      summary,
    }
  }
  if (archived) {
    const old = { ...context, ruleChangeId: 23, maxDaysAhead: 7 }
    for (let attempts = 0; attempts <= 10; attempts++) {
      const latest = attempts === 10
      const target = { taskId: 9, check: 'LAST_CREATE', failedAttempt: 1, attempts }
      batches.unshift(
        batch(
          crypto.randomUUID(),
          latest ? version : old,
          [target],
          attempts + 1,
          latest ? 'pass' : 'fail',
          batches[0] && baseline(batches[0]),
        ),
      )
    }
  }
  const { writes, urls } = await projectServer(page, {
    rows: [archived ? { ...room, status: 'ARCHIVED' } : room],
    intercept: async (route, url) => {
      const path = url.pathname
      const send = async (json: unknown, status = 200) => {
        await route.fulfill({ status, json })
        return true
      }
      if (path === base + '/review') return send(withDelivery())
      if (path === base + '/client-tasks') return send([archived ? closed : task])
      if (path === base + '/client-tasks/9/deliver') {
        task = closed
        return send(task)
      }
      if (path === root) return send(notebook())
      if (path === batchesPath && route.request().method() === 'POST') {
        const { batchId, items } = route.request().postDataJSON()
        const result = mode === 'paused' ? 'pause' : batches.length ? 'pass' : 'fail'
        const receipt = batch(
          batchId,
          version,
          items,
          batches.length + 1,
          result,
          batches[0] && baseline(batches[0]),
        )
        batches.unshift(receipt)
        if (mode === 'offline') {
          await route.abort()
          return true
        }
        if (mode === 'unsaved')
          return send({ code: 'REGRESSION_BATCH_SAVE_FAILED', message: '保存状态未知', receipt }, 503)
        if (mode === 'mismatch') return send({ ...receipt, projectId: 8 })
        return send(receipt)
      }
      if (path === batchesPath) {
        const before = Number(url.searchParams.get('before') ?? Infinity)
        return send(batches.filter((row) => row.attempt < before).slice(0, 10))
      }
      const saved = batches.find((row) => path === batchesPath + '/' + row.batchId)
      if (saved && active) {
        if (++checks === 1)
          return send({
            ...saved,
            status: 'RUNNING',
            completedAt: null,
            passed: 0,
            failed: 0,
            skipped: saved.items.length - 1,
            items: saved.items.map((row, index) =>
              index
                ? { ...row, status: 'SKIPPED', run: null }
                : {
                    ...row,
                    status: 'RUNNING',
                    run: { ...row.run, status: 'RUNNING', inspection: null, completedAt: null },
                  },
            ),
          })
        active = false
      }
      if (saved) return send(saved)
      return false
    },
  })
  return { writes, urls, batches, version }
}
