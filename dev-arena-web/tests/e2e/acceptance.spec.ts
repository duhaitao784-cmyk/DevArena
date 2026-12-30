import { test, expect, type Page } from '@playwright/test'
import { chooseOption } from './chooseOption'
import { readFile } from 'node:fs/promises'
import { acceptanceServer } from './acceptance-api'
import {
  connected,
  contract,
  failed,
  fixedComparison,
  fresh,
  needsReview,
  planFor,
  receipt,
  required,
  room,
  windowResult,
} from '../acceptance-data'

const board = '/projects/7?view=acceptance'
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const history = (page: Page) => page.getByRole('group', { name: '历史报告列表' }).getByRole('button')
const app = (page: Page) => page.getByRole('region', { name: '学员应用' })
const report = (page: Page) => page.getByRole('article', { name: '验收报告' })
async function start(page: Page) {
  await button(page, '开始验收').click()
  await button(page, '确认验收').click()
}

test('从访谈绑定应用、核对能力、手动验收、下载报告，解绑保留历史', async ({ page }) => {
  const api = await acceptanceServer(page)
  await page.addInitScript(() => {
    Object.defineProperty(navigator, 'clipboard', {
      value: {
        writeText: async (value: string) => {
          document.body.dataset.copied = value
        },
      },
    })
  })
  const otherOrigins: string[] = []
  page.on('request', (r) => {
    if (new URL(r.url()).port === '8081') otherOrigins.push(r.url())
  })
  await page.goto('/projects/7')
  await page.locator('#question').fill('暂未发送')
  await button(page, '接入验收').click()
  await expect(page).toHaveURL(/view=acceptance/)
  await expect(page).toHaveTitle(/接入与验收/)
  await expect(page.locator('.plan li')).toHaveCount(3)
  await button(page, '复制示例命令').click()
  await expect(page.locator('body')).toHaveAttribute(
    'data-copied',
    'java ./dev-arena-examples/learner-app/LearnerApp.java',
  )
  await expect(page.getByRole('link', { name: 'OpenAPI 文件' })).toHaveAttribute(
    'href',
    /\/api\/v1\/scenarios\/study-room\/integration-contract\/openapi$/,
  )
  await expect(button(page, '开始验收')).toBeDisabled()
  const address = page.getByLabel('应用地址')
  await expect(address).toHaveValue('http://127.0.0.1:8081')
  await address.fill('http://example.org:8081')
  await expect(button(page, '绑定应用')).toBeDisabled()
  expect(api.writes).toHaveLength(0)
  await address.fill('http://localhost:8081/')
  await button(page, '绑定应用').click()
  await expect(app(page)).toContainText('待检查')
  await expect(button(page, '开始验收')).toBeDisabled()
  await button(page, '检查连接').click()
  await expect(app(page)).toContainText('已连接')
  await expect(app(page)).toContainText('取消预约')
  await expect(app(page)).toContainText('选填')
  await button(page, '开始验收').click()
  const dialog = page.getByRole('dialog')
  await expect(dialog).toContainText('http://127.0.0.1:8081')
  await expect(dialog).toContainText('取消预约')
  await button(page, '取消').click()
  await expect(dialog).toHaveCount(0)
  expect(api.writes).toEqual([{ baseUrl: 'http://127.0.0.1:8081', version: 0 }, { version: 1 }])
  await start(page)
  await expect(report(page)).toContainText('验收通过')
  await expect(report(page)).toContainText('2 笔测试预约已取消')
  await expect(page).toHaveURL(new RegExp('runId=' + receipt().runId))
  await report(page).locator('summary').nth(1).click()
  await expect(report(page).locator('details[open]')).toContainText('409 SEAT_CONFLICT')
  await expect(report(page).locator('details[open]')).toContainText('通过')
  const download = page.waitForEvent('download')
  await button(page, '下载报告').click()
  const file = await download
  expect(file.suggestedFilename()).toBe('acceptance-' + receipt().runId + '.json')
  expect(JSON.parse(await readFile(await file.path(), 'utf8'))).toEqual(receipt())
  await button(page, '解除绑定').click()
  await expect(dialog).toContainText('会保留')
  await button(page, '确认解绑').click()
  await expect(app(page)).toContainText('未绑定')
  await expect(report(page)).toContainText('历史报告')
  await expect(button(page, '开始验收')).toBeDisabled()
  await button(page, '访谈').click()
  await expect(page.locator('#question')).toHaveValue('暂未发送')
  await page.goto(board)
  await expect(report(page)).toContainText(receipt().runId)
  expect(api.writes.slice(2)).toEqual([{ version: 2, ruleChangeId: 0 }, null])
  expect(
    api.urls.some((url) => url.pathname.endsWith('/integration') && url.search === '?version=2'),
  ).toBe(true)
  expect(otherOrigins).toHaveLength(0)
  expect(api.trials).toHaveLength(0)
})

test('检查响应为 HTTP 200 但状态失败，修复后缺少必需能力也不能开始', async ({ page }) => {
  let checked = 0
  const api = await acceptanceServer(page, {
    connection: { ...fresh(1), baseUrl: 'http://127.0.0.1:8081', status: 'UNCHECKED' },
    intercept: async (route, path) => {
      if (path !== '/integration/check') return false
      const json =
        ++checked === 1
          ? {
              ...connected(2),
              status: 'FAILED',
              errorCode: 'SCENARIO_MISMATCH',
              message: '场景不匹配',
              manifest: null,
            }
          : connected(3, required.slice(0, 3))
      await route.fulfill({ json })
      return true
    },
  })
  await page.goto(board)
  await button(page, '检查连接').click()
  await expect(app(page)).toContainText('检查失败')
  await expect(app(page)).toContainText('SCENARIO_MISMATCH')
  await expect(button(page, '开始验收')).toBeDisabled()
  await button(page, '检查连接').click()
  await expect(app(page)).toContainText('已连接')
  await expect(page.locator('.sheet')).toContainText('应用还需声明取消预约')
  await expect(button(page, '开始验收')).toBeDisabled()
  expect(api.writes).toEqual([{ version: 1 }, { version: 2 }])
})

test('更换地址遇到并发修改保留输入，回查后仅按新版本显式保存', async ({ page }) => {
  const api = await acceptanceServer(page, { connection: connected() })
  await page.goto(board)
  await button(page, '更换地址').click()
  const input = page.getByLabel('应用地址')
  await expect(button(page, '保存地址')).toBeDisabled()
  await expect(button(page, '开始验收')).toBeDisabled()
  await input.fill('http://localhost:9090')
  api.state.current = connected(3)
  await button(page, '保存地址').click()
  await expect(app(page)).toContainText('INTEGRATION_VERSION_CONFLICT')
  await expect(button(page, '保存地址')).toBeDisabled()
  await button(page, '回查接入信息').click()
  await expect(app(page)).toContainText('接入 v3')
  await expect(input).toHaveValue('http://localhost:9090')
  expect(api.writes).toHaveLength(1)
  await button(page, '保存地址').click()
  await expect(app(page)).toContainText('待检查')
  await expect(app(page)).not.toContainText('应用 0.3.0')
  await expect(button(page, '开始验收')).toBeDisabled()
  expect(api.writes).toEqual([
    { baseUrl: 'http://127.0.0.1:9090', version: 2 },
    { baseUrl: 'http://127.0.0.1:9090', version: 3 },
  ])
})

test('绑定已写入但响应丢失时只读回查，不重复保存', async ({ page }) => {
  const api = await acceptanceServer(page, {
    intercept: async (route, path) => {
      if (path !== '/integration' || route.request().method() !== 'PUT') return false
      api.state.current = { ...fresh(1), baseUrl: 'http://127.0.0.1:8081', status: 'UNCHECKED' }
      await route.abort()
      return true
    },
  })
  await page.goto(board)
  await button(page, '绑定应用').click()
  await expect(button(page, '绑定应用')).toBeDisabled()
  await button(page, '回查接入信息').click()
  await expect(app(page)).toContainText('待检查')
  await expect(button(page, '检查连接')).toBeEnabled()
  await expect(button(page, '开始验收')).toBeDisabled()
  expect(api.writes).toEqual([{ baseUrl: 'http://127.0.0.1:8081', version: 0 }])
})

test('确认时遇到另一页面批准新预约上限，刷新规则后才可按新来源启动', async ({ page }) => {
  let changed = false
  const old = receipt()
  const api = await acceptanceServer(page, {
    connection: connected(),
    reports: [old],
    intercept: async (route, path) => {
      if (path === '/acceptance/plan' && changed) {
        await route.fulfill({
          json: {
            ...planFor(),
            bookingWindowRule: {
              maxDaysAhead: 10,
              ruleChangeId: 42,
              requirementId: 12,
              requirementVersion: 3,
            },
          },
        })
        return true
      }
      if (path !== '/acceptance/run') return false
      if (!changed) {
        changed = true
        await route.fulfill({
          status: 409,
          json: { code: 'ACCEPTANCE_RULE_CHANGED', message: '预约上限已变化' },
        })
      } else {
        const report = { ...receipt(2), maxDaysAhead: 10, ruleChangeId: 42 }
        api.state.reports.unshift(report)
        await route.fulfill({ json: report })
      }
      return true
    },
  })
  await page.goto(board)
  const rules = page.getByRole('region', { name: '当前验收规则' })
  await expect(rules).toContainText('预约上限 7 天')
  await start(page)
  await expect(button(page, '开始验收')).toBeDisabled()
  await button(page, '刷新验收规则').click()
  await expect(rules).toContainText('CR-042')
  await expect(rules).toContainText('下方是旧规则')
  await expect(report(page)).toContainText('本轮预约上限 7 天')
  expect(api.writes).toEqual([{ version: 2, ruleChangeId: 0 }])
  await start(page)
  await expect(report(page)).toContainText('本轮预约上限 10 天')
  await expect(rules).not.toContainText('下方是旧规则')
  expect(api.writes).toEqual([
    { version: 2, ruleChangeId: 0 },
    { version: 2, ruleChangeId: 42 },
  ])
})

test('验收版本冲突要求回查，不自动重试', async ({ page }) => {
  const api = await acceptanceServer(page, { connection: connected() })
  await page.goto(board)
  await button(page, '开始验收').click()
  api.state.current = connected(3)
  await button(page, '确认验收').click()
  await expect(page.locator('.sheet')).toContainText('INTEGRATION_VERSION_CONFLICT')
  await expect(button(page, '开始验收')).toBeDisabled()
  await button(page, '回查接入信息').click()
  await expect(app(page)).toContainText('接入 v3')
  expect(api.writes).toEqual([{ version: 2, ruleChangeId: 0 }])
  await start(page)
  await expect(report(page)).toContainText('接入 v3')
  expect(api.writes).toEqual([
    { version: 2, ruleChangeId: 0 },
    { version: 3, ruleChangeId: 0 },
  ])
})

test('执行中锁定工作台，连续后退确认期间验收完成时保留报告地址和原访谈', async ({ page }) => {
  let release!: () => void
  const pending = new Promise<void>((resolve) => (release = resolve))
  const api = await acceptanceServer(page, {
    connection: connected(),
    intercept: async (_route, path) => {
      if (path === '/acceptance/run') await pending
      return false
    },
  })
  await page.goto('/projects')
  await page.locator('.record').click()
  await button(page, '接入验收').click()
  await start(page)
  try {
    await expect(page.getByRole('dialog')).toContainText('正在等待检查和清理回执')
    await page.keyboard.press('Escape')
    await expect(page.getByRole('dialog')).toBeVisible()
    await expect(button(page, '确认验收')).toHaveCount(0)
    await expect(page.locator('.views button').first()).toBeDisabled()
    await expect(page.locator('.overview button[aria-label="归档项目"]')).toBeDisabled()
    await expect(page.locator('.integration .actions .btn')).toBeDisabled()
    await page.goBack()
    await expect(page.getByRole('dialog', { name: '离开验收页面？' })).toBeVisible()
    await page.goBack()
    await expect(page).toHaveURL('/projects')
  } finally {
    release()
  }
  await expect(report(page)).toContainText('验收通过')
  await expect(page.getByRole('dialog')).toHaveCount(0)
  await expect(page).toHaveURL(new RegExp('view=acceptance.*runId=' + receipt(1).runId))
  await page.reload()
  await expect(report(page)).toContainText(receipt(1).runId)
  await page.goBack()
  await expect(page.locator('#question')).toBeVisible()
  expect(api.writes).toEqual([{ version: 2, ruleChangeId: 0 }])
})

test('报告已返回但历史列表离线，多次刷新仍能下载，恢复后不发起新验收', async ({ page }) => {
  let offline = false
  const api = await acceptanceServer(page, {
    connection: connected(),
    intercept: async (route, path) => {
      if (path === '/acceptance/run') offline = true
      if (!offline || !path.startsWith('/acceptance/runs')) return false
      await route.abort()
      return true
    },
  })
  await page.goto(board)
  await expect(page.locator('.plan li')).toHaveCount(3)
  await start(page)
  await expect(report(page)).toContainText('验收通过')
  const reload = button(page, '重新读取历史')
  await reload.click()
  await expect(reload).toBeEnabled()
  const downloading = page.waitForEvent('download')
  await button(page, '下载报告').click()
  expect(JSON.parse(await readFile(await (await downloading).path(), 'utf8'))).toEqual(receipt())
  offline = false
  await reload.click()
  await expect(history(page)).toHaveCount(1)
  await expect(report(page)).toContainText(receipt().runId)
  expect(api.writes).toEqual([{ version: 2, ruleChangeId: 0 }])
})

test('验收已执行却收到 503，保留原回执，可下载并按编号多次只读核对', async ({ page }) => {
  const receiptCopy = needsReview()
  const api = await acceptanceServer(page, {
    connection: connected(),
    intercept: async (route, path) => {
      if (path !== '/acceptance/run') return false
      await route.fulfill({
        status: 503,
        json: { code: 'ACCEPTANCE_SAVE_FAILED', message: '无法确认保存', report: receiptCopy },
      })
      return true
    },
  })
  await page.goto(board)
  await start(page)
  await expect(report(page)).toContainText('验收阻塞')
  await expect(report(page)).toContainText('清理待复核')
  await expect(report(page)).toContainText('test-b')
  await expect(report(page)).toContainText('未收到有效回执')
  await expect(button(page, '开始验收')).toBeDisabled()
  await expect(button(page, '访谈')).toBeDisabled()
  await expect(button(page, '设为基准')).toHaveCount(0)
  const closeReceipt = button(page, '关闭临时回执')
  await closeReceipt.click()
  const warning = page.getByRole('dialog', { name: '关闭临时回执？' })
  await expect(warning).toContainText('请先下载报告')
  await expect(button(page, '保留回执')).toBeFocused()
  await page.keyboard.press('Escape')
  await expect(warning).toBeHidden()
  await expect(closeReceipt).toBeFocused()
  await expect(report(page)).toContainText('test-b')
  const downloading = page.waitForEvent('download')
  await button(page, '下载报告').click()
  expect(JSON.parse(await readFile(await (await downloading).path(), 'utf8'))).toEqual(receiptCopy)
  await button(page, '按编号回查').click()
  await expect(page.locator('.sheet')).toContainText('尚未找到该编号')
  api.state.reports.push({ ...receiptCopy, seatId: 'S099' })
  await button(page, '按编号回查').click()
  await expect(page.locator('.sheet')).toContainText('历史报告与临时回执不一致')
  await expect(report(page)).not.toContainText('S099')
  api.state.reports[0] = receiptCopy
  await button(page, '按编号回查').click()
  await expect(button(page, '按编号回查')).toHaveCount(0)
  await expect(page).toHaveURL(new RegExp(receiptCopy.runId))
  await expect(button(page, '访谈')).toBeEnabled()
  await expect(history(page)).toHaveCount(1)
  expect(api.writes).toEqual([{ version: 2, ruleChangeId: 0 }])
  expect(await page.evaluate(() => JSON.stringify([localStorage, sessionStorage]))).not.toMatch(
    /guest-b|test-b|S012/,
  )
})

test('等待离开确认时收到临时回执，旧确认失效，明确关闭后才解除保护', async ({ page }) => {
  let finish!: () => void
  const pending = new Promise<void>((resolve) => (finish = resolve))
  const api = await acceptanceServer(page, {
    connection: connected(),
    intercept: async (route, path) => {
      if (path !== '/acceptance/run') return false
      await pending
      await route.fulfill({
        status: 503,
        json: { code: 'ACCEPTANCE_SAVE_FAILED', message: '无法确认保存', report: needsReview() },
      })
      return true
    },
  })
  await page.goto('/projects/7')
  await button(page, '接入验收').click()
  await start(page)
  const leaving = page.getByRole('dialog', { name: '离开验收页面？' })
  try {
    await page.goBack()
    await expect(leaving).toContainText('验收可能仍在执行')
  } finally {
    finish()
  }
  await expect(leaving).toBeHidden()
  await expect(page).toHaveURL(board)
  await expect(report(page)).toContainText('test-b')
  await page.goBack()
  await expect(leaving).toContainText('离开后会丢失临时回执')
  await button(page, '保留回执').click()
  await expect(page).toHaveURL(board)
  await button(page, '关闭临时回执').click()
  await button(page, '仍然关闭').click()
  await expect(button(page, '关闭临时回执')).toHaveCount(0)
  await expect(button(page, '访谈')).toBeEnabled()
  expect(
    await page.evaluate(() => window.dispatchEvent(new Event('beforeunload', { cancelable: true }))),
  ).toBe(true)
  expect(api.writes).toEqual([{ version: 2, ruleChangeId: 0 }])
})

test('响应丢失后清除旧筛选，回查最新报告与清理状态，不自动再次验收', async ({ page }) => {
  const api = await acceptanceServer(page, {
    connection: connected(),
    reports: [failed()],
    intercept: async (route, path) => {
      if (path !== '/acceptance/run') return false
      api.state.reports.unshift(receipt(2))
      await route.abort()
      return true
    },
  })
  await page.goto(board)
  const filter = page.getByLabel('按验收状态筛选')
  await chooseOption(filter, '失败')
  await expect(report(page)).toContainText('验收失败')
  await start(page)
  await button(page, '回查验收历史').click()
  await expect(filter).toHaveText('全部状态')
  await expect(history(page)).toHaveCount(2)
  await expect(report(page)).toContainText(receipt(2).runId)
  await expect(button(page, '开始验收')).toBeDisabled()
  await button(page, '我已核对').click()
  await expect(button(page, '开始验收')).toBeEnabled()
  expect(api.writes).toEqual([{ version: 2, ruleChangeId: 0 }])
})

test('按状态、清理结果和版本组合筛选，翻页并定位不在首页的报告', async ({ page }) => {
  const reports = Array.from({ length: 7 }, (_, i) => needsReview(10 - i))
  reports.unshift(receipt(12), failed(11))
  const api = await acceptanceServer(page, { connection: connected(), reports })
  await page.goto(board + '&runId=' + receipt(4).runId)
  await expect(history(page)).toHaveCount(6)
  await expect(report(page)).toContainText(receipt(4).runId)
  await page.reload()
  await expect(report(page)).toContainText(receipt(4).runId)
  await chooseOption(page.getByLabel('按验收状态筛选'), '阻塞')
  await expect(page).not.toHaveURL(/runId=/)
  await chooseOption(page.getByLabel('按清理状态筛选'), '待复核')
  await page.locator('.history summary').click()
  await page.getByLabel('应用版本', { exact: true }).fill('0.3.0+qa')
  await button(page, '筛选').click()
  await button(page, '下一页验收').click()
  await expect(history(page)).toHaveCount(1)
  await expect(report(page)).toContainText(receipt(4).runId)
  expect(
    api.urls.some(
      (u) =>
        u.searchParams.get('status') === 'BLOCKED' &&
        u.searchParams.get('cleanupStatus') === 'REVIEW_REQUIRED' &&
        u.searchParams.get('offset') === '6' &&
        u.searchParams.get('limit') === '7' &&
        u.searchParams.get('applicationVersion') === '0.3.0+qa',
    ),
  ).toBe(true)
  await button(page, '重置筛选').click()
  await expect(report(page)).toContainText(receipt(12).runId)
  await history(page).nth(1).click()
  await button(page, '失败 1').click()
  await expect(report(page).locator('.check')).toHaveCount(1)
  await expect(report(page).locator('.check[open]')).toContainText('409 REQUEST_ID_CONFLICT')
  await button(page, '跳过 1').click()
  await expect(report(page).locator('summary')).toContainText('核对空位恢复')
  await button(page, '查看用例').click()
  await expect(page.locator('.plan')).toBeVisible()
  await button(page, '返回报告').click()
  await expect(report(page)).toContainText('验收失败')
  expect(api.writes).toHaveLength(0)
})

test('历史只展示各自保存的 Java 自测，单独对比变化且不影响平台修复数', async ({ page }) => {
  const first = failed()
  first.bookingWindow = windowResult('PAST_TODAY', 'YESTERDAY')
  first.bookingWindow.results.NOW = 'ERROR'
  const last = receipt(2)
  last.bookingWindow = windowResult()
  const api = await acceptanceServer(page, {
    reports: [last, first, receipt(3)],
    intercept: async (route, path) => {
      if (path !== '/acceptance/runs/compare') return false
      await route.fulfill({ json: fixedComparison(first, last) })
      return true
    },
  })
  await page.goto(board)
  const details = report(page).locator('.self-tests')
  await expect(details).toContainText('8 / 8')
  await history(page).last().click()
  await expect(report(page)).toContainText(receipt(3).runId)
  await expect(details).toHaveCount(0)
  await history(page).nth(1).click()
  await expect(details).toContainText('5 / 8')
  await expect(details).toContainText('自测运行时出现异常')
  await button(page, '设为基准').click()
  await history(page).first().click()
  await button(page, '与基准对比').click()
  const dialog = page.getByRole('dialog')
  await expect(dialog).toContainText('修复 1 项')
  await dialog.getByText('Java 自测变化 · 3 项').click()
  await expect(dialog.locator('.test-diff p')).toHaveCount(3)
  await expect(dialog.locator('.test-diff')).toContainText('异常 → 通过')
  expect(api.writes).toHaveLength(0)
})

test('以较早轮次为基准对比，拒绝错配差异，修复数和恢复数分开呈现', async ({ page }) => {
  const first = failed(),
    last = receipt(2)
  let wrong = true
  const api = await acceptanceServer(page, {
    reports: [last, first],
    intercept: async (route, path) => {
      if (path !== '/acceptance/runs/compare') return false
      const comparison = fixedComparison()
      if (wrong) comparison.differences[0]!.after!.actual = '不属于本次验收的内容'
      await route.fulfill({ json: comparison })
      return true
    },
  })
  await page.goto(board)
  await history(page).last().click()
  await button(page, '设为基准').click()
  await history(page).first().click()
  await button(page, '与基准对比').click()
  const dialog = page.getByRole('dialog')
  await expect(dialog).toContainText('响应格式异常')
  await expect(dialog).not.toContainText('不属于本次验收的内容')
  wrong = false
  await button(page, '重新读取对比').click()
  await expect(dialog).toContainText('修复 1 项')
  await expect(dialog).toContainText('恢复检查')
  await expect(dialog).toContainText('清理结果有变化')
  expect(
    api.urls.some(
      (u) =>
        u.searchParams.get('fromRunId') === first.runId && u.searchParams.get('toRunId') === last.runId,
    ),
  ).toBe(true)
  await page.keyboard.press('Escape')
  await button(page, '取消基准').click()
  await expect(button(page, '设为基准')).toBeEnabled()
  expect(api.writes).toHaveLength(0)
})

for (const archived of [true, false]) {
  test(
    (archived ? '归档项目' : '场景旧版本') + '在手机只读查看已保存清单与报告，不开放接入操作',
    async ({ page }) => {
      await page.setViewportSize({ width: 320, height: 780 })
      const project = archived
        ? { ...room, status: 'ARCHIVED' as const }
        : { ...room, scenarioRevision: 1 }
      const current = connected()
      current.manifest!.scenarioRevision = project.scenarioRevision
      const received = { ...needsReview(), scenarioRevision: project.scenarioRevision }
      const api = await acceptanceServer(page, { project, reports: [received], connection: current })
      await page.goto(board)
      await expect(report(page)).toContainText('清理待复核')
      await expect(app(page)).toContainText('已连接')
      for (const name of ['检查连接', '更换地址', '解除绑定', '绑定应用', '开始验收'])
        await expect(button(page, name)).toHaveCount(0)
      await expect(button(page, '下载报告')).toBeVisible()
      if (!archived) expect(api.contracts).toEqual([])
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(
        true,
      )
      expect(api.writes).toHaveLength(0)
    },
  )
}
test('茶饮店只提供清单核对，不请求自习室套件或验收历史', async ({ page }) => {
  const project = { ...room, scenarioId: 'tea-shop', scenarioRevision: 5 }
  const current = connected(2, [])
  Object.assign(current.manifest!, {
    scenarioId: project.scenarioId,
    scenarioRevision: project.scenarioRevision,
  })
  const api = await acceptanceServer(page, { project, connection: current })
  await page.goto(board)
  await expect(app(page)).toContainText('已连接')
  await expect(app(page)).toContainText('查询菜单')
  await expect(app(page).locator('.example-command')).toHaveText(/LearnerApp\.java tea-shop/)
  await expect(app(page).locator('[download]')).toHaveCount(0)
  await expect(page.locator('.sheet')).toContainText('暂未提供自动验收用例')
  await expect(button(page, '开始验收')).toHaveCount(0)
  expect(api.contracts).toEqual(['/scenarios/tea-shop/integration-contract'])
  expect(api.urls.some((u) => u.pathname.includes('/acceptance'))).toBe(false)
  expect(api.writes).toHaveLength(0)
})
test('非法链接和跨项目报告不能混入当前项目，异常清单不会启用验收', async ({ page }) => {
  const api = await acceptanceServer(page, {
    connection: connected(),
    reports: [receipt()],
    intercept: async (route, path) => {
      if (path.endsWith('/integration-contract')) {
        await route.fulfill({ json: { ...contract, scenarioRevision: 3 } })
        return true
      }
      if (path.endsWith(receipt(99).runId)) {
        await route.fulfill({ json: { ...receipt(99), projectId: 8, seatId: 'OTHER_SEAT' } })
        return true
      }
      return false
    },
  })
  await page.goto(board + '&runId=..%2Fother')
  await expect(page.locator('.sheet')).toContainText('验收编号无效')
  await expect(report(page)).toHaveCount(0)
  expect(api.urls.some((u) => u.pathname.includes('other'))).toBe(false)
  await page.goto(board + '&runId=' + receipt(99).runId)
  await expect(page.locator('.sheet')).toContainText('响应格式异常')
  await expect(page.locator('body')).not.toContainText('OTHER_SEAT')
  await button(page, '返回历史列表').click()
  await expect(report(page)).toContainText(receipt().runId)
  await expect(app(page)).toContainText('无法核对本场景的接入协议')
  await expect(button(page, '开始验收')).toBeDisabled()
  expect(api.writes).toHaveLength(0)
})
