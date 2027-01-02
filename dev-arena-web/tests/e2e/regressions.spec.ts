import { readFile } from 'node:fs/promises'
import { expect, test, type Page } from '@playwright/test'
import { projectServer } from './project-api'
import { room } from '../acceptance-data'
import { ready } from '../client-task-data'
import { advice, closed, failed, fixed, withDelivery } from '../delivery-performance-data'
import { reportPage, savedReport } from '../project-feedback-data'
import { base } from '../project-review-data'
import { reports } from '../report-comparison-data'

const review = '/projects/7?view=review'
const bookPath = base + '/regressions'
const exercise = bookPath + '/9/LAST_CREATE'
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const dialog = (page: Page) => page.getByRole('dialog', { name: '回归练习' })
const receipt = (page: Page) => dialog(page).getByRole('region', { name: '练习回执' })
const target = { taskId: closed.id, check: 'LAST_CREATE' }
const current = {
  projectId: room.id,
  maxDaysAhead: 3,
  ruleChangeId: 41,
  integrationVersion: 6,
  applicationVersion: '0.3.0-q3-c3',
}

function run(runId: string, attempt: number, pass: boolean) {
  const { checks, cleanup } = (pass ? fixed : failed).inspection
  return {
    ...current,
    ...target,
    runId,
    attempt,
    failedAttempt: 1,
    startedAt: '2027-01-02T03:50:09Z',
    completedAt: '2027-01-02T03:50:10Z',
    status: pass ? 'PASSED' : 'FAILED',
    reason: null,
    inspection: {
      checks: [checks[0]!, checks[2]!].map((step) => ({
        ...step,
        slot: { ...step.slot, date: '2027-01-05' },
      })),
      cleanup,
      existingOrder: null,
    },
  }
}

async function setup(
  page: Page,
  mode?: 'offline' | 'unsaved' | 'archived' | 'mismatch' | 'ready' | 'missing',
) {
  const practice = {
    ...target,
    state: 'PENDING',
    action: '在第 10 天查找空位并试订。',
    verify: '查询与创建应使用同一预约上限。',
  }
  const first = savedReport()
  const record = {
    ...first,
    feedback: { ...first.feedback, delivery: { ...advice(false), practice } },
  }
  const archived = mode === 'archived'
  const retry = mode === 'ready'
  let task = retry ? { ...ready, deliveryRunId: fixed.runId, lastDelivery: failed } : closed
  const connection = { ...current }
  if (!mode) connection.applicationVersion = '0.3.0-q3-c2'
  const runs = archived
    ? Array.from({ length: 11 }, (_, i) => run(crypto.randomUUID(), 11 - i, i === 0))
    : []
  const { writes, urls } = await projectServer(page, {
    rows: [archived ? { ...room, status: 'ARCHIVED' } : room],
    intercept: async (route, url) => {
      const path = url.pathname
      const send = async (json: unknown, status = 200) => {
        await route.fulfill({ status, json })
        return true
      }
      if (path === base + '/client-tasks') return send([task])
      if (path === base + '/client-tasks/9/deliver') {
        task = closed
        return send(task)
      }
      if (path === base + '/review') return send(withDelivery())
      if (path === reports) return send(reportPage([record]))
      if (path === reports + '/' + record.reportId) return send(record)
      if (path === bookPath) {
        const latest = runs[0] ?? null
        const result =
          latest?.integrationVersion === connection.integrationVersion ? latest.status : null
        const item = {
          ...practice,
          title: closed.title,
          checkTitle: '最后一天订座',
          fromDays: 7,
          toDays: 10,
          action: '在第 3 天查找空位并试订。',
          state: !result ? 'FIXED' : result === 'PASSED' ? 'VERIFIED' : 'REGRESSED',
          failed: { attempt: 1, runId: failed.runId },
          fixed: { attempt: 2, runId: fixed.runId },
          attempts: runs.length,
          latest,
        }
        if (retry)
          return send({
            projectId: room.id,
            maxDaysAhead: ready.toDays,
            ruleChangeId: ready.requestId,
            integrationVersion: fixed.integrationVersion,
            applicationVersion: fixed.applicationVersion,
            unavailable: null,
            items: [{ ...item, ...practice, fixed: null }],
          })
        if (mode === 'missing')
          return send({
            ...connection,
            unavailable: null,
            items: [{ ...item, taskId: 10, title: '另一封来信' }],
          })
        return send({ ...connection, unavailable: archived ? '项目已归档' : null, items: [item] })
      }
      if (path === exercise + '/run') {
        const { runId } = route.request().postDataJSON()
        const pass = connection.applicationVersion === current.applicationVersion
        const result = { ...run(runId, runs.length + 1, pass), ...connection }
        runs.unshift(result)
        if (mode === 'offline') {
          await route.abort()
          return true
        }
        if (mode === 'unsaved') {
          return send({ code: 'REGRESSION_SAVE_FAILED', message: '保存状态未知', receipt: result }, 503)
        }
        if (mode === 'mismatch') return send({ ...result, projectId: 8 })
        return send(result)
      }
      if (path === exercise + '/runs') {
        const before = Number(url.searchParams.get('before') ?? Infinity)
        return send(runs.filter((row) => row.attempt < before).slice(0, 10))
      }
      if (path === exercise + '/runs/' + runs[0]?.runId) return send(runs[0])
      return false
    },
  })
  return { runs, writes, urls, connection, feedback: review + '&feedback=1&reportId=' + record.reportId }
}

test('旧评审按当前规则练习，失败修复后复测并回看，原评审、验收和交付记录独立', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 800 })
  const { feedback, writes, runs, urls, connection } = await setup(page)
  await page.goto(feedback)
  const snapshot = page.getByRole('region', { name: '交付练习建议' })
  await expect(snapshot).toContainText('第 10 天')
  await button(page, '开始回归练习').click()
  await expect(dialog(page)).toContainText('第 3 天')
  await button(page, '执行专项复测').click()
  await expect(dialog(page)).toContainText('清理')
  await button(page, '取消复测').click()
  expect(writes).toEqual([])
  for (const pass of [false, true]) {
    if (pass) {
      connection.integrationVersion++
      connection.applicationVersion = current.applicationVersion
      await button(page, '刷新错题本').click()
      await expect(dialog(page)).toContainText(current.applicationVersion)
    }
    await button(page, '执行专项复测').click()
    await button(page, '确认执行复测').click()
    await expect(receipt(page)).toContainText(pass ? '清理已确认' : 'OUTSIDE_BOOKING_WINDOW')
    await expect(receipt(page)).toContainText(runs[0]!.runId)
    expect(writes.at(-1)).toEqual({
      runId: expect.stringMatching(
        /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/,
      ),
      integrationVersion: connection.integrationVersion,
      ruleChangeId: current.ruleChangeId,
      failedAttempt: 1,
    })
  }
  expect(writes[0]!.runId).not.toBe(writes[1]!.runId)
  await page.keyboard.press('Escape')
  await expect(dialog(page)).toHaveCount(0)
  await expect(snapshot).toContainText('评审时 · 待修复')
  await page.goto(review)
  await button(page, '项目错题本').click()
  await expect(dialog(page)).toContainText('已验证')
  await button(page, '练习历史').click()
  const history = dialog(page).getByRole('region', { name: '练习历史' })
  await history.getByRole('button', { name: new RegExp(runs[1]!.runId) }).click()
  await expect(receipt(page)).toContainText('OUTSIDE_BOOKING_WINDOW')
  expect(await dialog(page).evaluate((el) => el.scrollWidth <= el.clientWidth + 1)).toBe(true)
  expect(urls.filter((url) => url.pathname === exercise + '/runs')).toHaveLength(1)
  expect(writes).toHaveLength(2)
})

test('旧建议中的错题已不在列表时不代选其他来信', async ({ page }) => {
  const { feedback, writes } = await setup(page, 'missing')
  await page.goto(feedback)
  await button(page, '开始回归练习').click()
  await expect(dialog(page)).toContainText('这条评审建议对应的错题已不在当前列表')
  await expect(button(page, '执行专项复测')).toHaveCount(0)
  expect(writes).toEqual([])
})

test('交付前可选复习，退出后仍确认交付原来的全量报告', async ({ page }) => {
  const { writes } = await setup(page, 'ready')
  await page.goto('/projects/7')
  await button(page, '查看任务').click()
  await button(page, '交付前复习').click()
  await expect(dialog(page)).toContainText('最后一天订座')
  await page.keyboard.press('Escape')
  await expect(dialog(page)).toHaveCount(0)
  await expect(button(page, '再次向王经理交付')).toBeEnabled()
  expect(writes).toEqual([])
  await button(page, '再次向王经理交付').click()
  await expect(page.getByRole('region', { name: '甲方交付回执' })).toContainText('第 2 次交付')
  expect(writes).toEqual([{ runId: fixed.runId }])
})

for (const mode of ['offline', 'unsaved', 'mismatch'] as const) {
  const fault = { offline: '断线', unsaved: '保存未知', mismatch: '回包项目不符' }[mode]
  test(fault + '时仅按原编号回查，禁止自动重跑', async ({ page }) => {
    const { writes, runs, urls } = await setup(page, mode)
    await page.goto(review)
    await button(page, '项目错题本').click()
    await button(page, '执行专项复测').click()
    await button(page, '确认执行复测').click()
    await expect(button(page, '回查练习记录')).toBeVisible()
    if (mode === 'unsaved') {
      await expect(dialog(page)).toContainText('未确认保存')
      await expect(receipt(page)).toContainText('清理已确认')
      const [download] = await Promise.all([
        page.waitForEvent('download'),
        receipt(page).getByRole('button', { name: '下载回执' }).click(),
      ])
      expect(download.suggestedFilename()).toBe('practice-' + runs[0]!.runId + '-unconfirmed.json')
      expect(JSON.parse(await readFile(await download.path(), 'utf8')).runId).toBe(runs[0]!.runId)
    } else await expect(receipt(page)).toHaveCount(0)
    await button(page, '回查练习记录').click()
    await expect(receipt(page)).toContainText(runs[0]!.runId)
    await expect(dialog(page)).not.toContainText('未确认保存')
    expect(urls.some((url) => url.pathname === exercise + '/runs/' + runs[0]!.runId)).toBe(true)
    expect(writes).toHaveLength(1)
  })
}

test('归档项目按页回看历史，切回最近一次，始终只读', async ({ page }) => {
  const { runs, writes, urls } = await setup(page, 'archived')
  await page.goto(review)
  await button(page, '项目错题本').click()
  await expect(dialog(page)).toContainText('归档')
  await button(page, '练习历史').click()
  const history = dialog(page).getByRole('region', { name: '练习历史' })
  await button(page, '较早记录').click()
  await history.getByRole('button', { name: new RegExp(runs.at(-1)!.runId) }).click()
  await expect(receipt(page)).toContainText('OUTSIDE_BOOKING_WINDOW')
  await button(page, '回到最近一次').click()
  await expect(receipt(page)).toContainText('清理已确认')
  expect(
    urls
      .filter((url) => url.pathname === exercise + '/runs')
      .map((url) => url.searchParams.get('before')),
  ).toEqual([null, '2'])
  await expect(button(page, '执行专项复测')).toHaveCount(0)
  expect(writes).toEqual([])
})
