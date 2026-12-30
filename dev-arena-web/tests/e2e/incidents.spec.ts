import { test, expect, type Page } from '@playwright/test'
import { chooseOption } from './chooseOption'
import { readFile } from 'node:fs/promises'
import { receipt, room } from '../acceptance-data'
import { blocked, drill, duplicate, preflight } from '../incident-data'
import { incidentServer } from './incident-api'

const root = '/projects/7?view=incidents'
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const tasks = (page: Page) => page.getByRole('group', { name: '选择演练任务' }).getByRole('button')
const rows = (page: Page) => page.getByRole('group', { name: '选择演练报告' }).getByRole('button')
const report = (page: Page) => page.getByRole('article', { name: '演练报告' })
const check = (page: Page) => page.getByRole('region', { name: '演练前置检查' })
async function launch(page: Page) {
  await button(page, '开始演练').click()
  await button(page, '确认演练').click()
}
async function download(page: Page) {
  const waiting = page.waitForEvent('download')
  await button(page, '下载报告').click()
  const item = await waiting
  return { name: item.suggestedFilename(), data: JSON.parse(await readFile(await item.path(), 'utf8')) }
}

test('从访谈进入故障演练，预检和取消不写入，确认只发一次，下载后按编号回看', async ({ page }) => {
  const { api, state, posts } = await incidentServer(page)
  const external: string[] = []
  page.on('request', (req) => {
    if (new URL(req.url()).port === '8081') external.push(req.url())
  })
  await page.goto('/projects/7')
  await page.locator('#question').fill('留一份访谈草稿')
  await button(page, '故障演练').click()
  await expect(page).toHaveTitle(/故障演练中心/)
  await expect(tasks(page)).toHaveCount(3)
  await expect(check(page)).toContainText(receipt(5).runId)
  await expect(page.locator('body')).not.toContainText('hidden-plan')
  await button(page, '重新预检').click()
  await button(page, '开始演练').click()
  const dialog = page.getByRole('dialog')
  await expect(dialog).toContainText('127.0.0.1:8081')
  await expect(dialog).toContainText('尝试取消预约')
  await expect(dialog).toContainText(receipt(5).runId)
  await button(page, '取消').click()
  await expect(dialog).toHaveCount(0)
  expect(posts).toEqual([])
  await launch(page)
  const result = report(page)
  await expect(result).toContainText('演练通过')
  await expect(result).toContainText('清理已确认')
  await expect(result).toContainText('HTTP 200 · REPLAYED')
  await result.locator('summary').last().click()
  await expect(result).toContainText('request-one')
  const saved = state.reports[0]!
  expect(await download(page)).toEqual({ name: 'incident-' + saved.runId + '.json', data: saved })
  await expect(page).toHaveURL(new RegExp('runId=' + saved.runId))
  await button(page, '访谈').click()
  await expect(page.locator('#question')).toHaveValue('留一份访谈草稿')
  await page.goto(root + '&runId=' + saved.runId)
  await expect(result).toContainText('RETRY_VERIFIED')
  await button(page, '查看基准验收').click()
  await expect(page.locator('.report')).toContainText(receipt(5).runId)
  await page.goto('/projects/7?view=acceptance&runId=' + receipt(4).runId)
  await expect(page.locator('.report')).toContainText(receipt(4).runId)
  await button(page, '演练预检').click()
  await expect(check(page)).toContainText(receipt(5).runId)
  expect(posts).toEqual([
    {
      path: '/booking-01/run',
      body: { integrationVersion: 2, catalogRevision: 3, acceptanceRunId: receipt(5).runId },
    },
  ])
  expect(api.writes).toEqual([])
  expect(external).toEqual([])
})

test('预检逐项定位未通过的前置用例和缺少的能力，只有可执行项能启动', async ({ page }) => {
  const { state, posts } = await incidentServer(page)
  Object.assign(state.check, { ready: 1, blocked: 1, unsupported: 1 })
  Object.assign(state.check.incidents[1]!, {
    status: 'BLOCKED',
    executionEnabled: false,
    reason: 'CASES_NOT_PASSED',
    message: '请核对前置用例',
    unpassedCaseIds: ['REJECT_OVERLAP'],
  })
  Object.assign(state.check.incidents[2]!, {
    status: 'UNSUPPORTED',
    executionEnabled: false,
    reason: 'DEPENDENCY_UNAVAILABLE',
    message: '请接入模拟通知服务',
    missingCapabilities: ['RESERVATION_NOTIFICATION'],
  })
  state.check.incidents.reverse()
  await page.goto(root + '&incidentId=booking-03')
  await expect(check(page)).toContainText('缺少能力 · 预约通知')
  await expect(button(page, '开始演练')).toHaveCount(0)
  await tasks(page).nth(1).click()
  await expect(check(page)).toContainText('REJECT_OVERLAP')
  await expect(button(page, '去重新验收')).toBeVisible()
  await expect(button(page, '开始演练')).toHaveCount(0)
  await tasks(page).first().click()
  await expect(button(page, '开始演练')).toBeEnabled()
  state.menu.incidents[0]!.executionEnabled = false
  Object.assign(state.check, { executionEnabled: false })
  state.check.incidents[2]!.executionEnabled = false
  await button(page, '重新预检').click()
  await expect(check(page)).toContainText('暂未开放')
  await expect(button(page, '开始演练')).toHaveCount(0)
  expect(posts).toEqual([])
})

test('并发抢座和延迟通知显示不同证据，移动端能返回历史与重选任务', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 736 })
  const { posts } = await incidentServer(page)
  await page.goto(root + '&incidentId=booking-02')
  await launch(page)
  await expect(report(page)).toContainText('6 ms')
  await expect(report(page)).toContainText('顾客 1')
  await expect(report(page)).toContainText('HTTP 409 · SEAT_CONFLICT')
  await report(page).locator('summary').last().click()
  await expect(report(page)).toContainText('guest-two')
  await button(page, '查看任务').click()
  await expect(tasks(page).nth(1)).toHaveAttribute('aria-pressed', 'true')
  await tasks(page).last().click()
  await launch(page)
  await expect(report(page)).toContainText('3003 ms')
  await expect(report(page)).toContainText('delivery-one')
  await expect(report(page).getByRole('listitem')).toHaveText([
    /预约确认/,
    /收到通知/,
    /预约回查/,
    /模拟送达/,
  ])
  await button(page, '回到演练历史').click()
  await rows(page).last().click()
  await expect(report(page)).toContainText('RACE_VERIFIED')
  expect(posts.map((t) => t.path)).toEqual(['/booking-02/run', '/booking-03/run'])
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
})

test('演练中不能关闭确认框、重复提交或切换，离开提醒可取消', async ({ page }) => {
  let finish!: () => void
  const pending = new Promise<void>((resolve) => (finish = resolve))
  const { posts } = await incidentServer(page, {
    intercept: async (_, path) => {
      if (path.endsWith('/run')) await pending
      return false
    },
  })
  await page.goto(root)
  await launch(page)
  await expect(page.getByRole('dialog')).toContainText('请勿重复发起')
  await page.keyboard.press('Escape')
  await expect(page.getByRole('dialog')).toBeVisible()
  await expect(button(page, '访谈')).toBeDisabled()
  await expect(button(page, '确认演练')).toHaveCount(0)
  expect(
    await page.evaluate(() => window.dispatchEvent(new Event('beforeunload', { cancelable: true }))),
  ).toBe(false)
  finish()
  await expect(report(page)).toContainText('演练通过')
  await expect(button(page, '访谈')).toBeEnabled()
  expect(posts).toHaveLength(1)
})

test('演练历史按题目、状态和清理结果组合筛选，分页不漏项，独立显示阻塞和清理待复核', async ({
  page,
}) => {
  const history = [blocked(), duplicate(), ...Array.from({ length: 6 }, (_, i) => drill(3, 10 + i))]
  const { urls, posts } = await incidentServer(page, { history })
  await page.goto(root + '&history=1')
  await expect(rows(page)).toHaveCount(6)
  await expect(report(page)).toContainText('演练阻塞')
  await expect(report(page)).toContainText('未触发')
  await expect(report(page)).toContainText('未记录')
  await button(page, '下一页演练').click()
  await expect(rows(page)).toHaveCount(2)
  await expect(report(page)).toContainText(history[6]!.runId)
  await button(page, '上一页演练').click()
  await expect(rows(page)).toHaveCount(6)
  await chooseOption(page.getByLabel('按演练题目筛选'), '重复提交 · booking-01')
  await chooseOption(page.getByLabel('按演练状态筛选'), '失败')
  await chooseOption(page.getByLabel('按清理状态筛选'), '待复核')
  await expect(rows(page)).toHaveCount(1)
  await expect(report(page)).toContainText('演练失败')
  await expect(report(page)).toContainText('清理待复核')
  await expect(report(page)).toContainText('unexpected-booking')
  expect(
    urls.some((u) => u.searchParams.get('offset') === '6' && u.searchParams.get('limit') === '7'),
  ).toBe(true)
  expect(
    urls.some(
      (u) =>
        u.searchParams.get('status') === 'FAILED' &&
        u.searchParams.get('incidentId') === 'booking-01' &&
        u.searchParams.get('cleanupStatus') === 'REVIEW_REQUIRED',
    ),
  ).toBe(true)
  await chooseOption(page.getByLabel('按演练状态筛选'), '通过')
  await expect(page.getByText('没有符合筛选条件的演练。')).toBeVisible()
  await expect(report(page)).toHaveCount(0)
  await button(page, '重置筛选').click()
  await expect(rows(page)).toHaveCount(6)
  expect(posts).toEqual([])
})

test('基准验收变化后拒绝沿用旧条件，重新预检后由用户再次确认', async ({ page }) => {
  let refuse = true
  const { posts, state } = await incidentServer(page, {
    intercept: async (route, path) => {
      if (!path.endsWith('/run') || !refuse) return false
      refuse = false
      await route.fulfill({
        status: 409,
        json: { code: 'ACCEPTANCE_BASELINE_CHANGED', message: '最近验收已变化' },
      })
      return true
    },
  })
  await page.goto(root)
  await launch(page)
  await expect(page.getByRole('alert')).toContainText('ACCEPTANCE_BASELINE_CHANGED')
  await expect(button(page, '开始演练')).toBeDisabled()
  state.check.latestRunId = receipt(6).runId
  await button(page, '重新预检').click()
  await expect(check(page)).toContainText(receipt(6).runId)
  await expect(button(page, '开始演练')).toBeEnabled()
  await button(page, '开始演练').click()
  await expect(page.getByRole('dialog')).toContainText(receipt(6).runId)
  expect(posts).toHaveLength(1)
})

test('503 的临时回执可下载，未找到或不一致时保留原件，只读回查匹配后恢复', async ({ page }) => {
  const copy = duplicate()
  const { state, posts } = await incidentServer(page, {
    intercept: async (route, path) => {
      if (!path.endsWith('/run')) return false
      await route.fulfill({
        status: 503,
        json: { code: 'INCIDENT_SAVE_FAILED', report: { ...copy, callbackToken: 'not-public' } },
      })
      return true
    },
  })
  await page.goto(root)
  await launch(page)
  await expect(page.getByRole('alert')).toContainText('报告保存待核对')
  await expect(report(page)).toContainText('unexpected-booking')
  await expect(button(page, '访谈')).toBeDisabled()
  await expect(button(page, '演练历史')).toBeDisabled()
  await expect(button(page, '综合复盘')).toBeDisabled()
  await expect(button(page, '复盘至此')).toHaveCount(0)
  await button(page, '关闭临时回执').click()
  const warning = page.getByRole('dialog', { name: '关闭临时回执？' })
  await expect(warning).toContainText('演练报告')
  await button(page, '保留回执').click()
  await expect(warning).toBeHidden()
  expect((await download(page)).data).toEqual(copy)
  await button(page, '按编号回查').click()
  await expect(page.getByRole('alert')).toContainText('尚未找到该编号')
  state.reports.push({ ...copy, message: '其他结果' })
  await button(page, '按编号回查').click()
  await expect(page.getByRole('alert')).toContainText('历史报告与临时回执不一致')
  await expect(report(page)).not.toContainText('其他结果')
  state.reports[0] = copy
  await button(page, '按编号回查').click()
  await expect(page).toHaveURL(new RegExp(copy.runId))
  await expect(button(page, '访谈')).toBeEnabled()
  await expect(rows(page)).toHaveCount(1)
  await expect(button(page, '按编号回查')).toHaveCount(0)
  expect(posts).toHaveLength(1)
  expect(await page.evaluate(() => JSON.stringify([localStorage, sessionStorage]))).not.toMatch(
    /unexpected-booking|guest-one|request-one/,
  )
})

for (const fault of ['响应丢失', '回执基准错位', '保存异常且回执损坏']) {
  test(fault + '时只读回查历史，核对前禁止再次执行', async ({ page }) => {
    const { posts } = await incidentServer(page, {
      history: [drill()],
      intercept: async (route, path) => {
        if (!path.endsWith('/run')) return false
        const other = drill()
        other.baseline.acceptanceRunId = receipt(4).runId
        if (fault === '响应丢失') await route.abort()
        else if (fault === '回执基准错位') await route.fulfill({ json: other })
        else
          await route.fulfill({
            status: 503,
            json: { code: 'INCIDENT_SAVE_FAILED', report: { runId: other.runId } },
          })
        return true
      },
    })
    await page.goto(root)
    await launch(page)
    await expect(page.getByRole('alert')).toContainText('本轮结果尚未确认')
    await expect(button(page, '开始演练')).toBeDisabled()
    await expect(button(page, '重新预检')).toBeDisabled()
    await expect(button(page, '我已核对')).toHaveCount(0)
    await expect(button(page, '综合复盘')).toBeDisabled()
    await button(page, '回查演练历史').click()
    await expect(report(page)).toContainText('清理已确认')
    await expect(button(page, '查看任务')).toBeDisabled()
    await expect(button(page, '复盘至此')).toBeDisabled()
    await button(page, '我已核对').click()
    await expect(button(page, '综合复盘')).toBeEnabled()
    await button(page, '查看任务').click()
    await expect(button(page, '开始演练')).toBeEnabled()
    expect(posts).toHaveLength(1)
  })
}

test('归档项目只读，脱离原场景后仍按历史快照显示报告', async ({ page }) => {
  const { posts, api, urls, state } = await incidentServer(page, {
    history: [drill(3)],
    project: { ...room, status: 'ARCHIVED' },
  })
  state.check.latestRunId = receipt(6).runId
  await page.goto(root)
  await expect(check(page)).toBeVisible()
  await expect(button(page, '开始演练')).toHaveCount(0)
  await button(page, '演练历史').click()
  await expect(report(page)).toContainText('delivery-one')
  await expect(page.getByText(/这是历史快照/)).toBeVisible()
  api.rows[0]!.scenarioRevision = 1
  state.reports[0]!.baseline.scenarioRevision = 1
  const start = urls.length
  await page.goto(root + '&runId=' + drill(3).runId)
  await expect(report(page)).toContainText('delivery-one')
  await expect(button(page, '演练任务')).toBeDisabled()
  await expect(button(page, '查看任务')).toHaveCount(0)
  expect(urls.slice(start).every((u) => u.pathname.includes('/incidents/runs'))).toBe(true)
  expect(posts).toHaveLength(0)
})

test('题号、报告深链无效时不回退首条，不拼接未知路径', async ({ page }) => {
  const { urls, posts } = await incidentServer(page, { history: [drill()] })
  await page.goto(root + '&incidentId=..%2Frun')
  await expect(page.getByRole('alert')).toContainText('题编号无效')
  await expect(button(page, '开始演练')).toHaveCount(0)
  await tasks(page).nth(1).click()
  await expect(button(page, '开始演练')).toBeEnabled()
  await page.goto(root + '&runId=bad&runId=' + drill().runId)
  await expect(page.getByRole('alert')).toContainText('演练编号无效')
  await expect(report(page)).toHaveCount(0)
  expect(urls.some((u) => u.pathname.includes('/runs/') || u.pathname.includes('..'))).toBe(false)
  await button(page, '返回演练列表').click()
  await expect(report(page)).toContainText('RETRY_VERIFIED')
  await page.goto(root + '&runId=' + drill(2).runId)
  await expect(page.getByRole('alert')).toContainText('没有这次演练')
  await expect(report(page)).toHaveCount(0)
  expect(posts).toEqual([])
})

test('题面、目录、接入或预检不一致会阻止发起，重新读取后恢复，历史不依赖目录', async ({ page }) => {
  let issue = 'task'
  const { state, posts } = await incidentServer(page, {
    history: [drill()],
    intercept: async (route, path) => {
      if (path === '/booking-01' && issue === 'task') {
        await route.fulfill({
          json: {
            scenarioId: room.scenarioId,
            scenarioRevision: room.scenarioRevision,
            catalogRevision: 4,
            brief: {},
          },
        })
        return true
      }
      if (path === '' && issue === 'catalog') {
        await route.fulfill({ status: 503, json: { message: '演练目录尚未就绪' } })
        return true
      }
      return false
    },
  })
  await page.goto(root)
  await expect(page.getByRole('alert')).toContainText('题面与目录不一致')
  await expect(button(page, '开始演练')).toBeDisabled()
  issue = ''
  state.check.integrationVersion = 12
  await button(page, '重新预检').click()
  await expect(page.getByRole('alert')).toContainText('接入信息发生变化')
  await expect(button(page, '开始演练')).toHaveCount(0)
  state.check = preflight()
  await button(page, '重新预检').click()
  await expect(button(page, '开始演练')).toBeEnabled()
  issue = 'catalog'
  await button(page, '重新预检').click()
  await expect(page.getByRole('alert')).toContainText('演练目录尚未就绪')
  await button(page, '演练历史').click()
  await expect(report(page)).toContainText('RETRY_VERIFIED')
  expect(posts).toEqual([])
})

test('已收到的完整回执不因历史加载失败丢失', async ({ page }) => {
  const { state, posts } = await incidentServer(page, {
    intercept: async (route, path) => {
      if (path !== '/runs') return false
      await route.fulfill({ status: 503, json: { message: '暂时无法读取演练历史' } })
      return true
    },
  })
  await page.goto(root)
  await launch(page)
  await expect(page.getByRole('alert')).toContainText('暂时无法读取演练历史')
  await button(page, '重读列表').click()
  await expect(report(page)).toContainText('演练通过')
  expect((await download(page)).data).toEqual(state.reports[0])
  expect(posts).toHaveLength(1)
})

test('奶茶店没有故障演练入口，直接打开工作台链接只显示说明', async ({ page }) => {
  const { urls, posts } = await incidentServer(page, { project: { ...room, scenarioId: 'tea-shop' } })
  await page.goto(root)
  await expect(page.getByText('该场景暂未提供故障演练。')).toBeVisible()
  await expect(button(page, '故障演练')).toHaveCount(0)
  expect(urls).toEqual([])
  expect(posts).toEqual([])
})
