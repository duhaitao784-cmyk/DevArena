import { readFile } from 'node:fs/promises'
import { test, expect, type Page, type Route } from '@playwright/test'
import { chooseOption } from './chooseOption'
import { room } from '../acceptance-data'
import { drill } from '../incident-data'
import { base, executionId, overview, timeline, trace } from '../project-review-data'
import { assessment, withFailure, anchor, runId, warning } from '../project-score-data'
import {
  reportKey,
  reportPage,
  reviewFeedback,
  savedReport,
  skippedFeedback,
  type Document,
} from '../project-feedback-data'
import { incidentServer } from './incident-api'
const review = '/projects/7?view=review'
const url = review + '&feedback=1'
const feedback = base + '/review/feedback'
const reports = base + '/review/reports'
const path = (id: string) => reports + '/' + id
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const region = (page: Page, name: string) => page.getByRole('region', { name, exact: true })
const report = (page: Page) => page.getByRole('article', { name: '评审报告' })
const dialog = (page: Page) => page.getByRole('dialog', { name: '发起项目评审' })
const panel = (page: Page) => region(page, '评审历史')
const rows = (page: Page) => panel(page).locator('li button')
const submit = (page: Page, live = false) => button(page, live ? '确认调用真实模型' : '生成本地评审')
const link = (id: string) => url + '&reportId=' + id
const liveReport = (n = 1) => savedReport(n, reviewFeedback(withFailure(), true))
const mark = (doc: Document) => ({
  'X-Execution-Id': doc.reportId,
  'X-Report-Id': doc.reportId,
  Location: path(doc.reportId),
})
async function open(page: Page, live = false) {
  await button(page, '发起评审').click()
  const modal = dialog(page)
  await expect(modal).toContainText(room.name)
  await expect(modal.getByRole('radio', { name: '本地评审' })).toBeChecked()
  if (live) await modal.getByRole('radio', { name: '真实模型' }).check()
}
async function save(page: Page, temporary = false) {
  const [download] = await Promise.all([
    page.waitForEvent('download'),
    button(page, (temporary ? '下载临时回执' : '下载报告') + ' · JSON').click(),
  ])
  const data = JSON.parse(await readFile(await download.path(), 'utf8'))
  expect(download.suggestedFilename()).toBe('project-7-review-' + data.reportId + '.json')
  return data
}
function delayed() {
  let release!: () => void
  const wait = new Promise<void>((resolve) => {
    release = resolve
  })
  return { release, wait }
}
async function server(page: Page, stored: Document[] = [], archived = false) {
  await incidentServer(page, {
    project: { ...room, status: archived ? 'ARCHIVED' : 'ACTIVE' },
    history: [drill()],
  })
  const reads: URL[] = [],
    writes: Array<{ path: string; body: unknown }> = []
  page.on('request', (r) => {
    const u = new URL(r.url())
    if (!u.pathname.startsWith('/api/v1/')) return
    if (r.method() === 'GET') reads.push(u)
    else writes.push({ path: u.pathname + u.search, body: r.postDataJSON() })
  })
  const state: { stored: Document[]; generate?: (route: Route) => Promise<void> } = { stored }
  await page.route(/\/api\/v1\/projects\/7\/review(?:[/?]|$)/, async (route) => {
    const u = new URL(route.request().url()),
      p = u.searchParams
    if (u.pathname === base + '/review') return route.fulfill({ json: overview() })
    if (u.pathname === base + '/review/score') return route.fulfill({ json: assessment() })
    if (u.pathname === feedback && route.request().method() === 'POST') {
      if (state.generate) return state.generate(route)
      const next = stored.length + 10
      const doc = route.request().postDataJSON().mode === 'LIVE' ? liveReport(next) : savedReport(next)
      stored.unshift(doc)
      return route.fulfill({ json: doc.feedback, headers: mark(doc) })
    }
    if (u.pathname === reports) {
      const limit = Number(p.get('limit'))
      const all = stored.filter(
        (r) =>
          (!p.has('mode') || r.feedback.mode === p.get('mode')) &&
          (!p.has('status') || r.feedback.assessment.status === p.get('status')),
      )
      const first = all.findIndex((r) => r.reportId === p.get('after')) + 1
      return route.fulfill({
        json: reportPage(all.slice(first, first + limit), all.length > first + limit),
      })
    }
    const doc = stored.find((r) => path(r.reportId) === u.pathname)
    if (doc) return route.fulfill({ json: doc })
    return route.fulfill({
      status: 404,
      json: { code: 'PROJECT_REPORT_NOT_FOUND', message: '当前项目中未找到该评审报告' },
    })
  })
  return { state, writes, reads, get: (path: string) => reads.filter((q) => q.pathname === path) }
}

test('从评分进入历史只读列表，第一次本地评审仅提交模式并保留可下载快照', async ({ page }) => {
  const { get, writes, state } = await server(page)
  await page.goto(review + '&score=1')
  await expect(region(page, '项目评分结果')).toContainText('80.39')
  expect(get(reports)).toHaveLength(0)
  await button(page, '打开 AI 评审').click()
  await expect(button(page, 'AI 评审')).toHaveAttribute('aria-pressed', 'true')
  await expect(panel(page)).toContainText('还没有保存')
  await button(page, '生成第一份评审').click()
  await expect(dialog(page)).toContainText('不调用模型')
  expect(writes).toEqual([])
  await submit(page).click()
  await expect(report(page)).toContainText('核对演练前置条件和异常回执')
  await expect(page.locator('.feedback-board .result')).toBeFocused()
  const doc = state.stored[0]!
  await expect(page).toHaveURL(link(doc.reportId))
  await expect(rows(page)).toHaveCount(1)
  await expect(report(page)).toContainText('评审时的分数区间')
  await expect(report(page)).toContainText('当前版本有通过记录')
  await expect(report(page)).toContainText('每道题都有结论')
  await report(page).locator('summary').click()
  await expect(report(page).locator('.metric')).toHaveCount(7)
  await expect(report(page)).toContainText('未计入 15')
  expect(await save(page)).toEqual(doc)
  expect(get(path(doc.reportId))).toHaveLength(0)
  await page.reload()
  await expect(report(page)).toContainText(doc.feedback.summary)
  expect(get(path(doc.reportId))).toHaveLength(1)
  expect(writes).toEqual([{ path: feedback, body: { mode: 'DEMO' } }])
})

test('生成后历史不可用，保留评语并按编号补齐保存时间再下载完整快照', async ({ page }) => {
  const { get, writes, state } = await server(page)
  await page.goto(url)
  await expect(panel(page)).toContainText('还没有保存')
  const gate = delayed()
  await page.route(
    /\/review\/reports\?/,
    async (route) => {
      await gate.wait
      await route.fulfill({ status: 503, json: { code: 'UNAVAILABLE', message: '暂不可用' } })
    },
    { times: 1 },
  )
  await open(page)
  await submit(page).click()
  try {
    await expect(report(page)).toContainText('核对演练前置条件和异常回执')
    await expect(button(page, '下载报告 · JSON')).toHaveCount(0)
  } finally {
    gate.release()
  }
  await expect(panel(page)).toContainText('UNAVAILABLE')
  const doc = state.stored[0]!
  await expect(report(page)).toContainText(doc.feedback.summary)
  await button(page, '按编号读取完整报告').click()
  expect(await save(page)).toEqual(doc)
  expect(get(path(doc.reportId))).toHaveLength(1)
  expect(writes).toEqual([{ path: feedback, body: { mode: 'DEMO' } }])
})

test('真实评审单独确认，取消后默认回到本地，执行中禁止重复提交和切换工作台', async ({ page }) => {
  const { state, writes } = await server(page)
  const gate = delayed(),
    doc = liveReport()
  state.generate = async (route) => {
    await gate.wait
    state.stored.unshift(doc)
    await route.fulfill({ json: doc.feedback, headers: mark(doc) })
  }
  await page.goto(url)
  await open(page, true)
  await expect(dialog(page)).toContainText('可能计费')
  await expect(dialog(page)).toContainText('不发送项目名')
  await expect(dialog(page)).toContainText('交付汇总与备选复盘问题')
  await button(page, '取消').click()
  await expect(dialog(page)).toHaveCount(0)
  expect(writes).toHaveLength(0)
  await open(page, true)
  await submit(page, true).dblclick()
  await expect(dialog(page)).toContainText('正在生成评审')
  await expect(button(page, '项目评分')).toBeDisabled()
  await expect(button(page, '需求管理')).toBeDisabled()
  await page.keyboard.press('Escape')
  await expect(dialog(page)).toBeVisible()
  gate.release()
  await expect(report(page)).toContainText('DeepSeek')
  await expect(report(page)).toContainText('90.20')
  await expect(button(page, '项目评分')).toBeEnabled()
  await open(page)
  await button(page, '取消').click()
  await button(page, '刷新评审历史').click()
  await expect(report(page)).toContainText(doc.feedback.summary)
  expect(writes).toEqual([{ path: feedback, body: { mode: 'LIVE' } }])
})

test('跳过不生成报告，清理待核对时保留执行编号以及原有历史', async ({ page }) => {
  const doc = savedReport()
  const { state, get, writes } = await server(page, [doc])
  state.generate = (route) =>
    route.fulfill({ headers: { 'X-Execution-Id': executionId }, json: skippedFeedback(warning(), true) })
  await page.goto(url)
  await expect(report(page)).toContainText(doc.reportId)
  await open(page, true)
  await submit(page, true).click()
  await expect(page.getByText('本次评审已跳过')).toBeVisible()
  await expect(page.getByText(executionId, { exact: true })).toBeVisible()
  await expect(region(page, '待核对项')).toContainText('核对演练清理')
  await expect(rows(page)).toHaveCount(1)
  await expect(report(page)).toContainText(doc.reportId)
  expect(get(path(executionId))).toHaveLength(0)
  await button(page, '关闭提示').click()
  await expect(page.getByText('本次评审已跳过')).toHaveCount(0)
  expect(writes).toHaveLength(1)
})

test('历史按保存顺序和服务端游标翻页，条件变化清除旧游标和旧报告', async ({ page }) => {
  const data = Array.from({ length: 9 }, (_, i) => (i === 1 ? liveReport(9 - i) : savedReport(9 - i)))
  const { writes, get } = await server(page, data)
  await page.goto(url)
  await expect(rows(page)).toHaveCount(6)
  await expect(report(page)).toContainText(reportKey(9))
  await rows(page).nth(1).click()
  await expect(report(page)).toContainText('复现失败的演练')
  await expect(report(page)).toContainText('DeepSeek')
  await button(page, '下一页').click()
  await expect(rows(page)).toHaveCount(3)
  await expect(report(page)).toContainText(reportKey(3))
  expect(get(reports).at(-1)?.searchParams.get('after')).toBe(reportKey(4))
  await button(page, '上一页').click()
  await expect(rows(page)).toHaveCount(6)
  await button(page, '下一页').click()
  await expect(rows(page)).toHaveCount(3)
  await chooseOption(page.getByLabel('评审方式'), '真实模型')
  await expect(rows(page)).toHaveCount(1)
  await expect(report(page)).toContainText(reportKey(8))
  expect(Object.fromEntries(get(reports).at(-1)!.searchParams)).toEqual({ limit: '6', mode: 'LIVE' })
  await chooseOption(page.getByLabel('评分状态'), '分数区间')
  await expect(panel(page)).toContainText('没有符合条件')
  await expect(report(page)).toHaveCount(0)
  await button(page, '查看全部报告').click()
  await expect(rows(page)).toHaveCount(6)
  await chooseOption(page.getByLabel('评分状态'), '正式得分')
  await expect(rows(page)).toHaveCount(1)
  await expect(report(page)).toContainText('90.20')
  expect(writes).toEqual([])
})

test('归档项目可打开早期报告，查看快照不查当前评分，查看当前成绩才重新读取', async ({ page }) => {
  const data = Array.from({ length: 7 }, (_, i) => (i === 6 ? liveReport() : savedReport(7 - i)))
  const { writes, get } = await server(page, data, true)
  await page.goto(link(reportKey()))
  await expect(button(page, '恢复项目')).toBeVisible()
  await expect(report(page)).toContainText('90.20')
  await report(page).locator('summary').click()
  await expect(report(page)).toContainText('失分 8.33')
  expect(get(base + '/review/score')).toHaveLength(0)
  expect(get(base + '/incidents/review')).toHaveLength(0)
  await button(page, '查看当前评分').click()
  await expect(region(page, '项目评分结果')).toContainText('80.39')
  expect(get(base + '/review/score')).toHaveLength(1)
  expect(writes).toEqual([])
})

test('沿历史建议回到指定演练截止点与验收编号', async ({ page }) => {
  const d = liveReport()
  const { writes } = await server(page, [d])
  await page.goto(url)
  await button(page, '回看当时的演练').click()
  await expect(page).toHaveURL(new RegExp('asOfRunId=' + anchor))
  d.feedback.strengths[0] = {
    metric: 'ACCEPTANCE_CHECKS',
    evidence: '通过 3 项，失败 0 项。',
    source: base + '/acceptance/runs/' + runId,
    comment: '保留通过记录。',
  }
  await page.goto(link(d.reportId))
  await button(page, '查看当时的验收报告').click()
  await expect(page).toHaveURL(new RegExp('runId=' + runId))
  await expect(page.getByRole('article', { name: '验收报告' })).toBeVisible()
  expect(writes).toEqual([])
})

test('从时间线的评审执行记录跳至完整快照，不需要先加载摘要', async ({ page }) => {
  const doc = { ...savedReport(), reportId: executionId }
  const { get, writes } = await server(page, [doc])
  const event = timeline()[1]!
  const saved = trace(),
    operation = 'REVIEW_PROJECT'
  event.details = { executionId, operation, reportSource: path(executionId) }
  saved.execution.operation = operation
  saved.steps[0]!.operation = operation
  await page.route('**/executions/' + executionId, (route) => route.fulfill({ json: saved }))
  await page.route(/\/review\/events\?/, (route) =>
    route.fulfill({ json: { projectId: 7, events: [event], nextAfter: null } }),
  )
  await page.goto(review + '&timeline=1')
  await expect(button(page, '查看完整评审报告')).toBeVisible()
  expect(get(path(executionId))).toHaveLength(0)
  await button(page, '查看完整评审报告').click()
  await expect(page).toHaveURL(link(executionId))
  await expect(report(page)).toContainText(doc.feedback.summary)
  expect(get(path(executionId))).toHaveLength(1)
  expect(writes).toEqual([])
})

test('保存待核对时保留临时回执，仅用 GET 找回相同内容，核对期间不能再评审', async ({ page }) => {
  const { get, writes, state } = await server(page)
  const doc = liveReport(36)
  state.generate = (route) =>
    route.fulfill({
      status: 503,
      headers: { 'X-Execution-Id': doc.reportId },
      json: {
        code: 'PROJECT_REPORT_SAVE_FAILED',
        message: '未确认保存',
        reportId: doc.reportId,
        feedback: doc.feedback,
      },
    })
  await page.goto(url)
  await open(page, true)
  await submit(page, true).click()
  await expect(report(page)).toContainText('临时评审结果')
  await expect(report(page)).toContainText(doc.reportId)
  await expect(button(page, '项目评分')).toBeDisabled()
  await expect(button(page, '发起评审')).toBeDisabled()
  await expect(button(page, '查看当前评分')).toHaveCount(0)
  expect(await save(page, true)).toEqual({
    projectId: 7,
    reportId: doc.reportId,
    feedback: doc.feedback,
  })
  await button(page, '关闭临时回执').click()
  const warning = page.getByRole('dialog', { name: '关闭临时回执？' })
  await expect(warning).toContainText('评审报告')
  await expect(button(page, '保留回执')).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(warning).toBeHidden()
  await expect(report(page)).toContainText('临时评审结果')
  await button(page, '按编号回查').click()
  await expect(page.getByRole('alert')).toContainText('尚未找到这份报告')
  state.stored.push({ ...doc, feedback: { ...doc.feedback, summary: '同号但内容不同' } })
  await button(page, '按编号回查').click()
  await expect(page.getByRole('alert')).toContainText('历史报告与临时回执不一致')
  await expect(report(page)).not.toContainText('同号但内容不同')
  state.stored[0] = doc
  await button(page, '按编号回查').click()
  await expect(report(page)).toContainText('项目评审报告')
  await expect(button(page, '发起评审')).toBeEnabled()
  await expect(page).toHaveURL(link(doc.reportId))
  expect(get(path(doc.reportId))).toHaveLength(3)
  expect(writes).toEqual([{ path: feedback, body: { mode: 'LIVE' } }])
})

test('网络断开提示先回查，找到已完成的报告不自动重新提交', async ({ page }) => {
  const { state, writes, get } = await server(page)
  const doc = liveReport()
  state.generate = async (route) => {
    state.stored.push(doc)
    await route.abort('failed')
  }
  await page.goto(url)
  await open(page, true)
  await submit(page, true).click()
  await expect(page.getByRole('alert')).toContainText('NETWORK')
  await expect(page.locator('.feedback-board')).toBeFocused()
  await expect(button(page, '发起评审')).toBeDisabled()
  await button(page, '回查评审历史').click()
  await expect(report(page)).toContainText(doc.reportId)
  await expect(button(page, '发起评审')).toBeEnabled()
  expect(writes).toHaveLength(1)
  expect(get(reports)).toHaveLength(2)
})

test('未启用模型时提示本地入口，必须重新确认才会用本地模板', async ({ page }) => {
  const { state, writes } = await server(page)
  state.generate = (route) =>
    route.fulfill({ status: 409, json: { code: 'LIVE_REVIEW_DISABLED', message: '需要启用模型。' } })
  await page.goto(url)
  await open(page, true)
  await submit(page, true).click()
  await expect(page.getByRole('alert')).toContainText('可改用本地评审')
  expect(writes).toHaveLength(1)
  state.generate = undefined
  await open(page)
  await submit(page).click()
  await expect(report(page)).toContainText('本地评审')
  await expect(page.getByRole('alert')).toHaveCount(0)
  expect(writes.map((r) => r.body)).toEqual([{ mode: 'LIVE' }, { mode: 'DEMO' }])
})

test('报告编号、跳转地址或实际模式不符均不显示回执，也不访问响应给出的地址', async ({ page }) => {
  const { writes, state } = await server(page)
  const doc = liveReport(3)
  const other = 'https://example.invalid/fake'
  let external = 0
  await page.route(other, async (route) => {
    external++
    await route.abort()
  })
  for (const [i, headers] of [
    { 'X-Execution-Id': doc.reportId },
    { ...mark(doc), 'X-Report-Id': reportKey(5) },
    { ...mark(doc), Location: other },
    mark(doc),
  ].entries()) {
    state.generate = (route) =>
      route.fulfill({ headers, json: i === 3 ? reviewFeedback() : doc.feedback })
    await page.goto(url)
    await open(page, true)
    await submit(page, true).click()
    await expect(page.getByRole('alert')).toContainText('INVALID_RESPONSE')
    await expect(report(page)).toHaveCount(0)
    await expect(page).toHaveURL(url)
  }
  expect(external).toBe(0)
  expect(writes).toHaveLength(4)
})

test('切换报告取消旧请求，迟到的评语不会覆盖新选择', async ({ page }) => {
  const first = liveReport(2),
    second = savedReport()
  const { writes } = await server(page, [first, second])
  const gate = delayed()
  await page.route('**' + path(first.reportId), async (route) => {
    await gate.wait
    await route.fallback()
  })
  const started = page.waitForRequest('**' + path(first.reportId))
  const aborted = page.waitForEvent('requestfailed', (req) => req.url().endsWith(path(first.reportId)))
  await page.goto(url)
  await started
  await rows(page).nth(1).click()
  await expect(report(page)).toContainText(second.feedback.summary)
  gate.release()
  await aborted
  await expect(report(page)).not.toContainText(first.feedback.summary)
  await expect(report(page)).toContainText(second.reportId)
  expect(writes).toHaveLength(0)
})

test('跨项目、缺失或列表分值不符时不展示错误快照，允许按编号重读', async ({ page }) => {
  const doc = liveReport()
  const { writes } = await server(page, [doc])
  let step = 0
  await page.route('**' + path(doc.reportId), async (route) => {
    if (++step === 1) return route.fulfill({ json: { ...doc, projectId: 8 } })
    if (step === 2) return route.fulfill({ json: savedReport() })
    return route.fallback()
  })
  await page.goto(url)
  await expect(page.getByRole('alert')).toContainText('INVALID_RESPONSE')
  await expect(report(page)).toHaveCount(0)
  await button(page, '重新读取报告').click()
  await expect(page.getByRole('alert')).toContainText('列表和快照不一致')
  await expect(report(page)).toHaveCount(0)
  await button(page, '重新读取报告').click()
  await expect(report(page)).toContainText(doc.feedback.summary)
  await page.goto(link(reportKey(87)))
  await expect(page.getByRole('alert')).toContainText('PROJECT_REPORT_NOT_FOUND')
  await expect(report(page)).toHaveCount(0)
  await button(page, '返回全部报告').click()
  await expect(report(page)).toContainText(doc.feedback.summary)
  expect(writes).toEqual([])
})

test('历史列表出错仍能单独查阅指定报告，列表重试不触发评审', async ({ page }) => {
  const doc = liveReport()
  const { get, writes } = await server(page, [doc])
  await page.route(
    /\/review\/reports\?/,
    (route) =>
      route.fulfill({ status: 500, json: { code: 'PROJECT_REPORT_INVALID', message: '快照错误' } }),
    { times: 1 },
  )
  await page.goto(link(doc.reportId))
  await expect(panel(page)).toContainText('PROJECT_REPORT_INVALID')
  await expect(report(page)).toContainText(doc.feedback.summary)
  await button(page, '重新读取本页').click()
  await expect(rows(page)).toHaveCount(1)
  expect(get(path(doc.reportId))).toHaveLength(1)
  expect(writes).toHaveLength(0)
})

test('不接受不同页面之间的重复记录，重读恢复仍沿用同一游标', async ({ page }) => {
  const data = Array.from({ length: 8 }, (_, i) => savedReport(i + 1))
  const { get, writes } = await server(page, data)
  await page.route(
    /\/review\/reports\?.*after=/,
    (route) => route.fulfill({ json: reportPage([data[0]!]) }),
    { times: 1 },
  )
  await page.goto(url)
  await button(page, '下一页').click()
  await expect(panel(page)).toContainText('INVALID_RESPONSE')
  await expect(report(page)).toHaveCount(0)
  await button(page, '重新读取本页').click()
  await expect(rows(page)).toHaveCount(2)
  expect(
    get(reports)
      .slice(-2)
      .map((q) => q.searchParams.get('after')),
  ).toEqual([reportKey(6), reportKey(6)])
  expect(writes).toHaveLength(0)
})

test('错误或冲突评审地址会阻止取数，恢复后只打开历史', async ({ page }) => {
  const { get, writes } = await server(page)
  for (const bad of [
    review + '&reportId=' + reportKey(),
    url + '&feedback=1',
    url + '&score=1',
    url + '&timeline',
    url + '&type=AGENT_EXECUTION',
    link('latest'),
    link(reportKey()) + '&reportId=' + reportKey(2),
  ]) {
    await page.goto(bad)
    await expect(page.getByRole('alert')).toContainText('评审地址无效')
  }
  expect(get(reports)).toHaveLength(0)
  expect(get(path(reportKey()))).toHaveLength(0)
  await button(page, '打开评审历史').click()
  await expect(button(page, '生成第一份评审')).toBeVisible()
  expect(writes).toHaveLength(0)
})

test('手机深色模式先展示报告，展开历史换选，长评语按原文显示，键盘可取消', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 760 })
  const d = liveReport()
  d.feedback.summary = '<b>原文</b>' + '需要核实'.repeat(60)
  const { writes } = await server(page, [savedReport(2), d])
  await page.goto(url)
  await button(page, '切换深色').click()
  await expect(report(page)).toBeVisible()
  await expect(rows(page).first()).toBeHidden()
  await button(page, '选择报告').click()
  await rows(page).nth(1).click()
  await expect(report(page)).toContainText('<b>原文</b>')
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(360)
  await expect(report(page).locator('.lead b')).toHaveCount(0)
  await expect(button(page, '选择报告')).toBeVisible()
  await open(page, true)
  await page.keyboard.press('Escape')
  await expect(dialog(page)).toHaveCount(0)
  await expect(button(page, '发起评审')).toBeFocused()
  expect(writes).toEqual([])
})
