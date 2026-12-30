import { test, expect, type Page, type Route } from '@playwright/test'
import { readFile } from 'node:fs/promises'
import { receipt, room } from '../acceptance-data'
import { blocked, drill, duplicate } from '../incident-data'
import { freshReview, markdown, partial, recovery } from '../incident-review-data'
import { incidentServer } from './incident-api'

const center = '/projects/7?view=incidents'
const current = center + '&review=1'
const anchor = drill().runId
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const board = (page: Page) => page.getByRole('region', { name: '故障演练综合复盘' })
const report = (page: Page) => page.getByRole('article', { name: '演练报告' })
const dialog = (page: Page) => page.getByRole('dialog', { name: '演练原报告' })
const exportName = '导出 Markdown'
async function send(route: Route, json: unknown, status = 200) {
  await route.fulfill({ json, status })
  return true
}
async function documentResponse(
  route: Route,
  body = markdown,
  contentType = 'text/markdown; charset=UTF-8',
) {
  await route.fulfill({ contentType, body })
  return true
}
async function download(page: Page) {
  const pending = page.waitForEvent('download')
  await button(page, exportName).click()
  const file = await pending
  expect(file.suggestedFilename()).toBe('project-7-incident-review.md')
  expect(await readFile(await file.path(), 'utf8')).toBe(markdown)
}

test('综合复盘只读取汇总，旧警告可定位，最新、上次和阻塞报告均可回查', async ({ page }) => {
  const data = recovery()
  const { posts, urls, api } = await incidentServer(page, {
    history: [drill(1, 6), duplicate(), blocked(), drill(3)],
    intercept: async (route, path) =>
      path === '/review' && send(route, { ...data, token: 'private-token' }),
  })
  await page.goto(current)
  await expect(button(page, '综合复盘')).toHaveAttribute('aria-pressed', 'true')
  await expect(board(page)).toContainText('清理待核对')
  await expect(board(page)).toContainText('已修复')
  await expect(board(page)).toContainText('4 份')
  expect(urls.map((u) => u.pathname + u.search)).toEqual(['/api/v1/projects/7/incidents/review'])
  await expect(page.locator('body')).not.toContainText('private-token')
  await button(page, '查看警告报告').click()
  await expect(dialog(page)).toContainText(duplicate().runId)
  await expect(report(page)).toContainText('unexpected-booking')
  await page.keyboard.press('Escape')
  await expect(button(page, '查看警告报告')).toBeFocused()
  await button(page, '上次报告').click()
  await expect(report(page)).toContainText('演练失败')
  await button(page, '返回复盘').click()
  await button(page, '查看问题报告').click()
  await expect(report(page)).toContainText('NO_AVAILABLE_SEAT')
  await button(page, '返回复盘').click()
  await page.getByRole('article', { name: '重复提交复盘' }).getByText('查看原报告').click()
  await expect(report(page)).toContainText('RETRY_VERIFIED')
  await expect(report(page)).not.toContainText('unexpected-booking')
  await dialog(page).getByText('查看基准验收').click()
  await expect(page.locator('.report')).toContainText(receipt(5).runId)
  expect(posts).toEqual([])
  expect(api.writes).toEqual([])
  expect(await page.evaluate(() => JSON.stringify([localStorage, sessionStorage]))).not.toMatch(
    /private-token|unexpected-booking|guest-one/,
  )
})

test('从任务进入，导出固定在页面最后一份报告，返回当前页可刷新和选择待演练题目', async ({ page }) => {
  const { posts, urls } = await incidentServer(page, {
    history: [drill()],
    intercept: async (route, path) => {
      const q = new URL(route.request().url()).searchParams
      if (path === '/review') return send(route, partial(q.has('asOfRunId') ? 'AS_OF' : 'CURRENT'))
      if (path === '/review/document') return documentResponse(route)
      return false
    },
  })
  await page.goto(center)
  await expect(button(page, '开始演练')).toBeEnabled()
  await button(page, '综合复盘').click()
  await expect(board(page)).toContainText('前置检查已通过')
  await expect(page).toHaveURL(new RegExp('review=1'))
  await download(page)
  await button(page, '固定到这次演练').click()
  await expect(page).toHaveURL(new RegExp('asOfRunId=' + anchor))
  await expect(board(page)).toContainText('历史复盘')
  await expect(board(page)).not.toContainText('前置检查已通过')
  await download(page)
  expect(urls.filter((u) => u.pathname.endsWith('/document')).map((u) => u.search)).toEqual([
    '?asOfRunId=' + anchor,
    '?asOfRunId=' + anchor,
  ])
  await button(page, '查看截止报告').click()
  await expect(report(page)).toContainText(anchor)
  await expect(button(page, '复盘至此')).toHaveCount(0)
  await button(page, '返回复盘').click()
  await button(page, '返回当前复盘').click()
  await expect(board(page)).toContainText('当前复盘')
  await button(page, '刷新复盘').click()
  await expect(board(page)).toContainText('证据不全')
  await button(page, '查看任务').last().click()
  await expect(page).toHaveURL(/incidentId=booking-03/)
  await expect(page.getByRole('region', { name: '演练任务详情' })).toContainText('核对题目 booking-03')
  expect(posts).toEqual([])
})

test('归档项目从单份历史报告复盘至此，直达链接不加载当前预检', async ({ page }) => {
  const { urls, posts } = await incidentServer(page, {
    project: { ...room, status: 'ARCHIVED' },
    history: [drill(3), drill()],
    intercept: async (route, path) => path === '/review' && send(route, partial('AS_OF')),
  })
  await page.goto(center + '&runId=' + anchor)
  await expect(report(page)).toContainText(anchor)
  await button(page, '复盘至此').click()
  await expect(board(page)).toContainText('历史复盘')
  await expect(page).toHaveURL(new RegExp('asOfRunId=' + anchor))
  await expect(page).not.toHaveURL(/[?&]runId=/)
  const count = urls.length
  await page.reload()
  await expect(board(page)).toContainText('截至所选演练尚无记录')
  await expect(button(page, exportName)).toBeEnabled()
  expect(urls.slice(count).map((u) => u.search)).toEqual(['?asOfRunId=' + anchor])
  await button(page, '查看当前预检').first().click()
  await expect(page.getByRole('region', { name: '演练前置检查' })).toBeVisible()
  await expect(button(page, '开始演练')).toHaveCount(0)
  expect(posts).toEqual([])
})

test('原场景版本下架后只用历史编号，未知总题数不生成通过率', async ({ page }) => {
  const data = partial('RECORDED_ONLY'),
    first = drill()
  data.scenarioRevision = data.baseline!.scenarioRevision = first.baseline.scenarioRevision = 1
  const { urls } = await incidentServer(page, {
    project: { ...room, scenarioRevision: 1 },
    history: [first],
    intercept: async (route, path) => path === '/review' && send(route, data),
  })
  await page.goto(current)
  await expect(board(page)).toContainText('原场景版本不可用')
  expect(urls).toHaveLength(0)
  await button(page, '查看演练历史').click()
  await button(page, '复盘至此').click()
  await expect(board(page)).toContainText('无法确定总题数')
  await expect(board(page)).toContainText('题有记录')
  await expect(board(page)).toContainText('未知')
  await expect(board(page).locator('.donut')).toHaveCount(0)
  await expect(button(page, '返回当前复盘')).toHaveCount(0)
  await button(page, '查看原报告').click()
  await expect(report(page)).toContainText(first.runId)
  expect(
    urls.every((u) => u.pathname.includes('/incidents/runs') || u.search === '?asOfRunId=' + anchor),
  ).toBe(true)
})

test('未开始时合并相同建议，导出时出现第一份报告会要求刷新', async ({ page }) => {
  const docs: string[] = []
  const { urls } = await incidentServer(page, {
    intercept: async (route, path) => {
      if (path === '/review') return send(route, freshReview())
      if (path === '/review/document') return documentResponse(route)
      return false
    },
  })
  page.on('download', (d) => docs.push(d.suggestedFilename()))
  await page.goto(current)
  await expect(page.getByText('请先绑定学员应用。', { exact: true })).toHaveCount(1)
  await button(page, exportName).click()
  await expect(board(page)).toContainText('导出内容与当前复盘范围不一致')
  expect(urls.at(-1)?.search).toBe('')
  await button(page, '前往接入验收').click()
  await expect(page).toHaveURL(/view=acceptance/)
  expect(docs).toEqual([])
})

test('空值、重复、歧义和非法截止点均不回退到当前汇总', async ({ page }) => {
  const { urls } = await incidentServer(page)
  for (const query of [
    '&asOfRunId=',
    '&asOfRunId=..%2Fruns',
    '&asOfRunId=' + anchor + '&asOfRunId=' + anchor,
    '&asOfRunId=' + anchor + '&history=1',
    '&runId=' + anchor,
    '&incidentId=booking-01',
  ]) {
    await page.goto(current + query)
    await expect(board(page)).toContainText('截止演练编号无效')
    await expect(button(page, exportName)).toHaveCount(0)
  }
  expect(urls).toEqual([])
})

test('历史不存在或查询结果错位时必须显式重读，不拿当前结论替代', async ({ page }) => {
  let reads = 0
  const { urls } = await incidentServer(page, {
    intercept: async (route, path) => {
      if (path !== '/review') return false
      if (++reads === 1)
        return send(route, { code: 'INCIDENT_RUN_NOT_FOUND', message: '项目中没有这次演练' }, 404)
      return send(route, reads === 2 ? partial() : partial('AS_OF'))
    },
  })
  await page.goto(center + '&asOfRunId=' + anchor)
  await expect(board(page)).toContainText('项目中没有这次演练')
  await button(page, '刷新复盘').click()
  await expect(board(page)).toContainText('INVALID_RESPONSE')
  await expect(button(page, exportName)).toHaveCount(0)
  await button(page, '刷新复盘').click()
  await expect(board(page)).toContainText('历史复盘')
  expect(urls).toHaveLength(3)
  expect(urls.every((u) => u.search === '?asOfRunId=' + anchor)).toBe(true)
})

test('原报告需与复盘同一验收基准，读取失败能单独重试', async ({ page }) => {
  const wrong = drill()
  wrong.baseline.acceptanceRunId = receipt(4).runId
  const { state } = await incidentServer(page, {
    history: [wrong],
    intercept: async (route, path) => path === '/review' && send(route, partial()),
  })
  await page.goto(current)
  await button(page, '查看原报告').click()
  await expect(dialog(page)).toContainText('原报告与当前复盘范围不符')
  await expect(button(page, '下载报告')).toHaveCount(0)
  state.reports[0] = drill()
  await button(page, '重新读取原报告').click()
  await expect(report(page)).toContainText(receipt(5).runId)
  await button(page, '复盘至此').click()
  await expect(page).toHaveURL(new RegExp('asOfRunId=' + anchor))
  await expect(dialog(page)).toHaveCount(0)
})

test('导出失败保留当前复盘，不下载 HTML 和业务错误，重试可正常下载', async ({ page }) => {
  const files: string[] = []
  let docs = 0
  const { posts } = await incidentServer(page, {
    intercept: async (route, path) => {
      if (path === '/review') return send(route, partial())
      if (path !== '/review/document') return false
      docs++
      if (docs === 1) return documentResponse(route, '<html>index</html>', 'text/html')
      if (docs === 2) return send(route, { code: 'INCIDENT_REPORT_INVALID', message: '报告已损坏' }, 409)
      return documentResponse(route)
    },
  })
  page.on('download', (d) => files.push(d.suggestedFilename()))
  await page.goto(current)
  await button(page, exportName).click()
  await expect(board(page)).toContainText('没有收到 Markdown')
  await button(page, exportName).click()
  await expect(board(page)).toContainText('报告已损坏')
  await expect(board(page)).toContainText('证据不全')
  expect(files).toEqual([])
  await download(page)
  await expect(board(page)).not.toContainText('未能导出')
  expect(files).toHaveLength(1)
  expect(posts).toEqual([])
})

test('导出中不能重复下载，切离复盘会取消请求并忽略迟到文档', async ({ page }) => {
  let release!: () => void
  const gate = new Promise<void>((resolve) => {
    release = resolve
  })
  const files: string[] = []
  const { urls } = await incidentServer(page, {
    history: [drill()],
    intercept: async (route, path) => {
      if (path === '/review') return send(route, partial())
      if (path !== '/review/document') return false
      await gate
      return documentResponse(route)
    },
  })
  page.on('download', (d) => files.push(d.suggestedFilename()))
  await page.goto(current)
  const aborted = page.waitForEvent('requestfailed', (req) => req.url().includes('/review/document'))
  await button(page, exportName).click()
  await expect(button(page, '正在导出…')).toBeDisabled()
  await expect(button(page, '刷新复盘')).toBeDisabled()
  await button(page, '演练历史').click()
  await aborted
  release()
  await expect(report(page)).toContainText(anchor)
  await button(page, '综合复盘').click()
  await expect(button(page, exportName)).toBeEnabled()
  expect(urls.filter((u) => u.pathname.endsWith('/document'))).toHaveLength(1)
  expect(files).toEqual([])
})

test('手机深色模式可滚动查看完整原报告并返回，页面和对话框不横向溢出', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 568 })
  await incidentServer(page, {
    history: [duplicate()],
    intercept: async (route, path) => path === '/review' && send(route, recovery()),
  })
  await page.goto(current)
  await button(page, '切换深色').click()
  await expect(page.locator('html')).toHaveClass(/dark/)
  await expect(board(page)).toContainText('1 份清理警告')
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(320)
  await button(page, '查看警告报告').click()
  await expect(report(page)).toContainText('unexpected-booking')
  const body = dialog(page).locator('.el-dialog__body')
  await expect.poll(() => body.evaluate((el) => el.scrollHeight > el.clientHeight)).toBe(true)
  expect(await body.evaluate((el) => el.scrollWidth - el.clientWidth)).toBeLessThanOrEqual(1)
  await report(page).getByText(duplicate().runId, { exact: true }).scrollIntoViewIfNeeded()
  await expect(button(page, '返回复盘')).toBeInViewport()
  await button(page, '返回复盘').click()
  await expect(dialog(page)).toHaveCount(0)
  await expect(button(page, exportName)).toBeEnabled()
})
