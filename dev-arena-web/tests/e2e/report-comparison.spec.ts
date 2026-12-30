import { readFile } from 'node:fs/promises'
import { test, expect, type Page, type Route } from '@playwright/test'
import { acceptanceServer } from './acceptance-api'
import { receipt, room, summary } from '../acceptance-data'
import { reportPage, reportKey, type Document } from '../project-feedback-data'
import { assessment, metric, withFailure } from '../project-score-data'
import {
  comparison,
  doc,
  formal,
  scopeChange,
  reports,
  pairOf,
  documentText,
  type Analysis,
} from '../report-comparison-data'

const base = '/projects/7?view=review&compare=1'
const endpoint = reports + '/compare'
const markdown = endpoint + '/document'
const url = (result: Analysis) => base + '&' + new URLSearchParams(pairOf(result))
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const board = (page: Page) => page.getByRole('region', { name: '评审对比', exact: true })
const overview = (page: Page) => board(page).getByRole('article', { name: '评审进步分析' })
const picker = (page: Page) => page.getByRole('dialog', { name: '选择两份评审报告' })
const rows = (page: Page) => picker(page).getByRole('list', { name: '可选报告' }).getByRole('button')
const metrics = (page: Page) => board(page).locator('button.metric')
function pause() {
  let resume!: () => void
  const gate = new Promise<void>((resolve) => {
    resume = resolve
  })
  return { resume, gate }
}
async function server(page: Page, entries?: Document[], results?: Analysis[], archived = false) {
  const { a, b, result } = formal()
  const data = entries ?? [b, a]
  const snapshots = results ?? [result]
  const traffic: URL[] = [],
    writes: string[] = []
  const list = (path: string) => traffic.filter((u) => u.pathname === path)
  await acceptanceServer(page, {
    project: { ...room, status: archived ? 'ARCHIVED' : 'ACTIVE' },
    reports: [receipt(6), receipt(5)],
  })
  page.on('request', (r) => {
    const u = new URL(r.url())
    if (u.pathname.startsWith('/api/v1/')) traffic.push(u)
    if (r.method() !== 'GET') writes.push(r.method() + ' ' + u.pathname)
  })
  await page.route(/\/api\/v1\/projects\/7\/review\/reports(?:[/?]|$)/, async (route) => {
    const u = new URL(route.request().url()),
      p = u.searchParams
    if (u.pathname === reports) {
      const index = data.findIndex((d) => d.reportId === p.get('after')) + 1
      const end = index + Number(p.get('limit'))
      return route.fulfill({ json: reportPage(data.slice(index, end), end < data.length) })
    }
    const r = snapshots.find(
      (c) => c.from.reportId === p.get('fromReportId') && c.to.reportId === p.get('toReportId'),
    )
    if (u.pathname === endpoint && r) return route.fulfill({ json: r })
    if (u.pathname === markdown && r) return file(route, documentText(r))
    const report = data.find((d) => u.pathname === reports + '/' + d.reportId)
    if (report) return route.fulfill({ json: report })
    return route.fulfill({
      status: 404,
      json: { code: 'PROJECT_REPORT_NOT_FOUND', message: '未找到此项目的报告。' },
    })
  })
  return { data, traffic, writes, list }
}
function file(route: Route, body: string) {
  return route.fulfill({ body, contentType: 'text/markdown; charset=UTF-8' })
}
async function save(page: Page) {
  const [d] = await Promise.all([page.waitForEvent('download'), button(page, '导出 Markdown').click()])
  expect(d.suggestedFilename()).toBe('project-7-review-comparison.md')
  return readFile(await d.path(), 'utf8')
}

test('默认对比最近两份，固定报告地址，正式成绩与原始分分别呈现并只读导出', async ({ page }) => {
  const { result } = formal()
  const { writes, list, data, traffic } = await server(page)
  await page.goto('/projects/7?view=review&feedback=1')
  await expect(page.getByRole('article', { name: '评审报告' })).toBeVisible()
  expect(list(endpoint)).toHaveLength(0)
  await button(page, '评审对比').click()
  await expect(overview(page)).toContainText('+9.80 分')
  await expect(page).toHaveURL(url(result))
  await expect(board(page)).toContainText('已得 +8.33')
  await expect(board(page)).toContainText('失分 -8.33')
  await expect(board(page)).toContainText('保留回归验证依据')
  await expect(overview(page)).toContainText('DeepSeek')
  await expect(metrics(page)).toHaveCount(7)
  await expect(board(page).locator('.areas button')).toHaveCount(4)
  await expect(button(page, '评审对比')).toHaveAttribute('aria-pressed', 'true')
  expect(list(markdown)).toHaveLength(0)
  const times = list(reports).length
  data.unshift(doc(10, assessment()))
  await page.reload()
  await expect(overview(page)).toContainText(result.summary)
  expect(list(reports)).toHaveLength(times)
  expect(await save(page)).toEqual(documentText(result))
  expect(list(markdown)).toHaveLength(1)
  for (const u of [...list(endpoint), ...list(markdown)])
    expect(u.searchParams.toString()).toBe(new URLSearchParams(pairOf(result)).toString())
  expect(traffic.some((u) => /\/feedback$|\/score$/.test(u.pathname))).toBe(false)
  expect(writes).toEqual([])
})

test('跨页先选新报告后选旧报告，按保存顺序提交，返回前页保留选择', async ({ page }) => {
  const { a, b, result } = formal()
  const old = doc(1, assessment())
  old.createdAt = b.createdAt
  const other = comparison(
    old,
    b,
    'NOW_SCORED',
    { INCIDENT_RESULTS: 'IMPROVED' },
    '后一次已得到正式成绩。',
  )
  const data = [b, a, ...[6, 5, 4, 3, 2].map((i) => doc(i, assessment())), old]
  const { list, writes } = await server(page, data, [result, other])
  await page.goto(url(result))
  await expect(overview(page)).toBeVisible()
  expect(list(reports)).toHaveLength(0)
  await button(page, '选择报告').click()
  await expect(rows(page)).toHaveCount(6)
  await rows(page).first().click()
  await expect(button(page, '开始对比')).toBeDisabled()
  await button(page, '下一页').click()
  await expect(rows(page)).toHaveCount(2)
  expect(list(reports)[1]!.searchParams.get('after')).toBe(data[5]!.reportId)
  await rows(page).last().click()
  await expect(rows(page).first()).toBeDisabled()
  await expect(picker(page)).toContainText('前一次 · 80.39')
  await button(page, '上一页').click()
  await expect(rows(page).first()).toHaveAttribute('aria-pressed', 'true')
  await picker(page)
    .getByRole('button', { name: /移除前一次/ })
    .click()
  await expect(button(page, '开始对比')).toBeDisabled()
  await button(page, '下一页').click()
  await rows(page).last().click()
  expect(list(reports)).toHaveLength(2)
  await button(page, '开始对比').click()
  await expect(page).toHaveURL(url(other))
  await expect(overview(page)).toContainText('已出正式成绩')
  await expect(overview(page)).not.toContainText('正式成绩变化')
  await button(page, '选择报告').click()
  await button(page, '选最近两份').click()
  await button(page, '开始对比').click()
  await expect(page).toHaveURL(url(result))
  await expect(overview(page)).toContainText(result.summary)
  expect(list(endpoint)).toHaveLength(3)
  expect(writes).toEqual([])
})

test('按进展和维度筛选，待评及失分允许重叠，展示两次计数', async ({ page }) => {
  const a = doc(5, assessment()),
    b = doc(6, withFailure(true))
  const result = comparison(
    a,
    b,
    'PARTIAL_RANGES',
    { INCIDENT_RESULTS: 'NEW_LOSS' },
    '上限降低，仍有待评项。',
  )
  const { writes, list } = await server(page, [b, a], [result])
  await page.goto(base)
  await expect(overview(page)).toContainText('下限 0')
  await expect(overview(page)).toContainText('上限 -9.81')
  await expect(button(page, '有退步 0')).toBeDisabled()
  await button(page, '有失分 1').click()
  await expect(metrics(page)).toHaveCount(1)
  await expect(metrics(page)).toContainText('新增失分')
  await expect(board(page).getByRole('region', { name: '前一次依据' })).toContainText('未达标 0')
  await expect(board(page).getByRole('region', { name: '后一次依据' })).toContainText('未达标 1')
  await button(page, '仍待评 1').click()
  await expect(metrics(page)).toContainText('故障演练结果')
  await board(page)
    .getByRole('button', { name: /需求分析/ })
    .click()
  await expect(metrics(page)).toHaveCount(3)
  await expect(button(page, '仍待评 1')).toHaveAttribute('aria-pressed', 'false')
  await metrics(page).nth(1).click()
  await expect(metrics(page).nth(1)).toHaveAttribute('aria-expanded', 'true')
  await expect(metrics(page).first()).toHaveAttribute('aria-expanded', 'false')
  await button(page, '全部 7').click()
  await expect(metrics(page)).toHaveCount(7)
  expect(list(endpoint)).toHaveLength(1)
  expect(writes).toEqual([])
})

test('适用分由 85 增加到 100 时不展示下限差值或误报退步', async ({ page }) => {
  const a = doc(1, assessment()),
    b = doc(2, scopeChange())
  const result = comparison(
    a,
    b,
    'SCOPE_CHANGED',
    { CHANGE_RESOLUTION: 'SCOPE_CHANGED' },
    '计分范围已变化。',
  )
  result.notes = ['增加了变更管理的权重。']
  await server(page, [b, a], [result])
  await page.goto(base)
  await expect(overview(page)).toContainText('适用分 85 → 100')
  await expect(overview(page)).toContainText('增加了变更管理的权重。')
  await expect(overview(page)).not.toContainText('下限')
  await expect(board(page)).toContainText('待评 +15')
  await expect(metrics(page).first()).toContainText('适用范围变化')
  await expect(button(page, '有退步 0')).toBeDisabled()
})

test('归档项目可打开两次原报告，浏览器返回时仍是指定对比', async ({ page }) => {
  const { a, b, result } = formal()
  const { writes, list } = await server(page, [b, a], [result], true)
  await page.goto(url(result))
  for (const [name, report] of [
    ['前一次', a],
    ['后一次', b],
  ] as const) {
    await overview(page)
      .getByRole('link', { name: '查看' + name + '报告' })
      .click()
    await expect(page.getByRole('article', { name: '评审报告' })).toContainText(report.reportId)
    await expect(page).toHaveURL('/projects/7?view=review&feedback=1&reportId=' + report.reportId)
    await page.goBack()
    await expect(page).toHaveURL(url(result))
    await expect(overview(page)).toContainText(result.summary)
  }
  expect(writes).toEqual([])
  expect(list(endpoint)).toHaveLength(3)
})

test('没有或仅有一份报告时解释下一步，刷新和打开历史不会生成评审', async ({ page }) => {
  const { a } = formal()
  const { data, list, writes } = await server(page, [])
  await page.goto(base)
  await expect(board(page)).toContainText('先保存两份评审报告')
  await expect(button(page, '选择报告')).toBeDisabled()
  data.push(a)
  await button(page, '刷新历史').click()
  await expect(board(page)).toContainText('再保存一份报告就能对比')
  await button(page, '查看已有报告').click()
  await expect(page.getByRole('article', { name: '评审报告' })).toContainText(a.reportId)
  await button(page, '评审对比').click()
  await button(page, '打开 AI 评审').click()
  await expect(page.getByRole('article', { name: '评审报告' })).toBeVisible()
  expect(list(endpoint)).toHaveLength(0)
  expect(writes).toEqual([])
})

test('拒绝不完整、冲突、重复或注入路径的地址，不向后端发送不合法的编号', async ({ page }) => {
  const { a, b } = formal()
  const { traffic } = await server(page)
  for (const path of [
    base + '&fromReportId=' + a.reportId,
    base + '&toReportId=' + b.reportId,
    base + '&score=1',
    base + '&feedback=1',
    base + '&timeline=1',
    base + '&fromReportId=' + a.reportId + '&toReportId=' + a.reportId,
    base + '&fromReportId=..%2Fscore&toReportId=' + b.reportId,
    base + '&compare=1',
    url(formal().result) + '&toReportId=' + b.reportId,
    '/projects/7?view=review&fromReportId=' + a.reportId + '&toReportId=' + b.reportId,
  ]) {
    await page.goto(path)
    await expect(page.getByRole('alert')).toContainText('对比地址无效')
  }
  expect(traffic.some((u) => u.pathname.includes('/review'))).toBe(false)
  await button(page, '查看最近两份').click()
  await expect(overview(page)).toContainText('正式成绩变化')
})

for (const [status, code] of [
  [400, 'INVALID_REQUEST'],
  [404, 'PROJECT_REPORT_NOT_FOUND'],
  [409, 'PROJECT_REPORTS_INCOMPATIBLE'],
  [500, 'PROJECT_REPORT_INVALID'],
] as const) {
  test('对比异常 ' + code + ' 保留原编号和重试入口，不回落到最新报告', async ({ page }) => {
    const { result } = formal()
    const { list, writes } = await server(page)
    await page.route(
      /\/reports\/compare\?/,
      (r) => r.fulfill({ status, json: { code, message: '请重新核对报告。' } }),
      { times: 1 },
    )
    await page.goto(url(result))
    await expect(board(page).getByRole('alert')).toContainText(code)
    await expect(button(page, '查看前一次报告')).toBeVisible()
    await expect(button(page, '查看后一次报告')).toBeVisible()
    await expect(button(page, '导出 Markdown')).toHaveCount(0)
    expect(list(reports)).toHaveLength(0)
    await button(page, '重新读取对比').click()
    await expect(overview(page)).toContainText(result.summary)
    expect(list(endpoint).map((u) => u.searchParams.toString())).toEqual(
      Array(2).fill(new URLSearchParams(pairOf(result)).toString()),
    )
    expect(writes).toEqual([])
  })
}

test('列表与对比分数冲突时不展示结果，可重新选择并核对', async ({ page }) => {
  const { a, b, result } = formal()
  const { list } = await server(page)
  const bad = reportPage([b, a])
  bad.reports[0]!.score = 95
  await page.route(/\/review\/reports\?/, (r) => r.fulfill({ json: bad }), { times: 1 })
  await page.goto(base)
  await expect(board(page).getByRole('alert')).toContainText('INVALID_RESPONSE')
  await expect(overview(page)).toHaveCount(0)
  await button(page, '选择报告').click()
  await button(page, '选最近两份').click()
  await button(page, '开始对比').click()
  await expect(overview(page)).toContainText(result.summary)
  expect(list(endpoint)).toHaveLength(2)
})

test('历史读失败允许重试，重复页不能改变选择或混入新的报告', async ({ page }) => {
  const { a, b, result } = formal()
  const data = [b, a, ...[6, 5, 4, 3, 2, 1].map((n) => doc(n, assessment()))]
  const { list } = await server(page, data)
  await page.route(
    /\/review\/reports\?/,
    (r) => r.fulfill({ status: 503, json: { code: 'UNAVAILABLE', message: '暂时不可用' } }),
    { times: 1 },
  )
  await page.goto(base)
  await expect(board(page).getByRole('alert')).toContainText('UNAVAILABLE')
  await button(page, '重新读取历史').click()
  await expect(overview(page)).toContainText(result.summary)
  await page.route(/\/reports\?.*after=/, (r) => r.fulfill({ json: reportPage([b]) }), { times: 1 })
  await button(page, '选择报告').click()
  await rows(page).first().click()
  await button(page, '下一页').click()
  await expect(picker(page)).toContainText('INVALID_RESPONSE')
  await expect(button(page, '开始对比')).toBeDisabled()
  await button(page, '重新读取本页').click()
  await expect(rows(page)).toHaveCount(2)
  await expect(picker(page)).toContainText('已选 1 / 2')
  await button(page, '取消').click()
  await expect(overview(page)).toContainText(result.summary)
  expect(list(endpoint)).toHaveLength(1)
})

test('拒绝错误类型、报告不符的附件和接口异常，重试只下载本次对比', async ({ page }) => {
  const { result } = formal()
  const { list, writes } = await server(page)
  const errors = [
    { contentType: 'text/html', body: '<!doctype html>', code: 'INVALID_RESPONSE' },
    {
      contentType: 'text/markdown',
      body: documentText(result).replace(result.from.reportId, reportKey(100)),
      code: 'COMPARISON_CHANGED',
    },
    {
      contentType: 'application/json',
      body: JSON.stringify({ code: 'PROJECT_REPORT_INVALID', message: '报告暂不可读。' }),
      code: 'PROJECT_REPORT_INVALID',
      status: 500,
    },
  ]
  const files: string[] = []
  page.on('download', (d) => files.push(d.suggestedFilename()))
  await page.goto(url(result))
  for (const { code, ...response } of errors) {
    await page.route(/\/compare\/document\?/, (r) => r.fulfill(response), { times: 1 })
    await button(page, '导出 Markdown').click()
    await expect(overview(page).getByRole('alert')).toContainText(code)
    await expect(overview(page)).toContainText(result.summary)
  }
  expect(files).toHaveLength(0)
  expect(await save(page)).toEqual(documentText(result))
  expect(list(markdown)).toHaveLength(4)
  expect(list(endpoint)).toHaveLength(1)
  expect(writes).toEqual([])
})

test('更换对比时中止旧文档下载，不会收到另一对报告的附件', async ({ page }) => {
  const { a, b, result } = formal()
  const c = doc(2, assessment())
  const next = comparison(c, b, 'NOW_SCORED', { INCIDENT_RESULTS: 'IMPROVED' }, '刚刚完成演练。')
  const { list } = await server(page, [b, a, c], [result, next])
  const hold = pause()
  const files: string[] = []
  page.on('download', (d) => files.push(d.suggestedFilename()))
  await page.route(/\/compare\/document\?/, async (r) => {
    await hold.gate
    await file(r, documentText(result))
  })
  await page.goto(url(result))
  await button(page, '导出 Markdown').click()
  try {
    await expect(button(page, '正在导出…')).toBeDisabled()
    await button(page, '选择报告').click()
    await rows(page).last().click()
    await rows(page).first().click()
    await button(page, '开始对比').click()
    await expect(overview(page)).toContainText(next.summary)
  } finally {
    hold.resume()
  }
  await expect(button(page, '导出 Markdown')).toBeEnabled()
  expect(list(markdown)).toHaveLength(1)
  expect(files).toEqual([])
})

test('基线变化时区分待评和退步，能按原编号打开后一轮验收报告', async ({ page }) => {
  const old = doc(7, withFailure())
  const sample = assessment(),
    v = sample.verification
  const current = receipt(6)
  v.latestRunId = current.runId
  v.acceptance = summary(current)
  v.incidents.acceptanceRunId = current.runId
  metric(sample, 'ACCEPTANCE_CHECKS').source = '/api/v1/projects/7/acceptance/runs/' + current.runId
  const newer = doc(8, sample)
  const result = comparison(
    old,
    newer,
    'NOW_PARTIAL',
    { INCIDENT_RESULTS: 'MORE_PENDING' },
    '暂不计算总分差。',
  )
  result.notes = ['演练基线已变化。']
  const { writes } = await server(page, [newer, old], [result])
  await page.goto(base)
  await expect(overview(page)).toContainText('重新出现待评项')
  await expect(overview(page)).toContainText(result.notes[0]!)
  await expect(button(page, '有退步 0')).toBeDisabled()
  await expect(board(page).getByRole('region', { name: '前一次依据' })).toContainText(receipt(5).runId)
  const after = board(page).getByRole('region', { name: '后一次依据' })
  await expect(after).toContainText(current.runId)
  await after.getByRole('button', { name: '查看验收基线' }).click()
  await expect(page.getByRole('article', { name: '验收报告' })).toBeVisible()
  expect(new URL(page.url()).searchParams.get('runId')).toBe(current.runId)
  expect(writes).toHaveLength(0)
})

test('手机深色模式可键盘取消和折叠，长文本不解析为 HTML', async ({ page }) => {
  const { result } = formal()
  result.nextSteps[0]!.action = '<img src=x onerror=alert(1)>' + '例外约束'.repeat(40)
  await server(page, undefined, [result])
  await page.setViewportSize({ width: 320, height: 640 })
  await page.goto(url(result))
  await expect(board(page)).toContainText('<img src=x')
  await expect(board(page).locator('img')).toHaveCount(0)
  await button(page, '切换深色').click()
  await expect(page.locator('html')).toHaveClass(/dark/)
  await button(page, '选择报告').focus()
  await page.keyboard.press('Enter')
  await button(page, '选最近两份').click()
  await expect(picker(page)).toContainText('已选 2 / 2')
  await page.keyboard.press('Escape')
  await expect(picker(page)).toHaveCount(0)
  await expect(button(page, '选择报告')).toBeFocused()
  await board(page)
    .getByRole('button', { name: /故障处理/ })
    .click()
  await expect(metrics(page)).toHaveCount(1)
  await metrics(page).first().click()
  await expect(metrics(page).first()).toHaveAttribute('aria-expanded', 'false')
  await expect(page).toHaveURL(url(result))
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
})
