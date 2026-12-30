import { test, expect, type Page } from '@playwright/test'
import { receipt, room } from '../acceptance-data'
import { assigned, coverage } from '../coverage-data'
import { drill } from '../incident-data'
import { partial, reviewed } from '../incident-review-data'
import { base, overview, timeline } from '../project-review-data'
import {
  anchor,
  assessment,
  empty,
  failedDelivery,
  metric,
  missingSource,
  policy,
  runId,
  unsupported,
  warning,
  withFailure,
  type Sample,
} from '../project-score-data'
import { incidentServer } from './incident-api'
import { draft, requirementServer } from './requirement-api'
import { history } from './project-api'
import { serve } from './api'

const center = '/projects/7?view=review'
const url = center + '&score=1'
const endpoint = base + '/review/score'
const rules = '/api/v1/scoring/rules'
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const region = (page: Page, name: string) => page.getByRole('region', { name, exact: true })
const result = (page: Page) => region(page, '项目评分结果')
const detail = (page: Page) => region(page, '评分依据')
const area = (page: Page, name: string) =>
  region(page, '评分维度').getByRole('button', { name: new RegExp(name) })
const modal = (page: Page) => page.getByRole('dialog', { name: '项目评分规则' })
const book = (page: Page) => button(page, '评分规则 v1.0.2')

async function scoreRoutes(page: Page, sample: Sample) {
  const state = { sample, rules: policy() }
  const calls: URL[] = [],
    writes: string[] = []
  page.on('request', (req) => {
    const url = new URL(req.url())
    if (!url.pathname.startsWith('/api/v1/')) return
    calls.push(url)
    if (req.method() !== 'GET') writes.push(url.pathname)
  })
  const requests = (path: string) => calls.filter((q) => q.pathname === path)
  await page.route('**' + endpoint, (route) => route.fulfill({ json: state.sample }))
  await page.route('**' + rules, (route) => route.fulfill({ json: state.rules }))
  await page.route('**' + base + '/review', (route) => route.fulfill({ json: overview() }))
  return { state, requests, writes }
}

async function server(page: Page, sample = assessment(), archived = false) {
  const { api } = await incidentServer(page, {
    project: { ...room, scenarioId: sample.scenarioId, status: archived ? 'ARCHIVED' : 'ACTIVE' },
    history: [drill()],
    intercept: async (route, path) => {
      if (path !== '/review') return false
      await route.fulfill({ json: partial('AS_OF') })
      return true
    },
  })
  api.messages.set(
    'client',
    history().map((m) => ({ ...m, createdAt: room.createdAt })),
  )
  return scoreRoutes(page, sample)
}

test('从项目复盘打开评分，按需查询、不重复请求，区间展示两种折算依据', async ({ page }) => {
  const { requests, writes } = await server(page)
  await page.goto(center)
  await expect(region(page, '项目累计记录')).toBeVisible()
  expect(requests(endpoint)).toHaveLength(0)
  await button(page, '项目评分').click()
  await expect(page).toHaveURL(/score=1/)
  await expect(result(page)).toContainText('当前分数区间')
  await expect(result(page)).toContainText('适用分值 85 / 100')
  await expect(result(page)).not.toContainText('正式得分')
  await result(page).getByText('查看折算说明').click()
  await expect(result(page)).toContainText('68.33 ÷ 85 × 100')
  await expect(result(page)).toContainText('85 ÷ 85 × 100')
  await expect(result(page)).toContainText('还没有变更申请')
  await expect(area(page, '故障处理')).toHaveAttribute('aria-pressed', 'true')
  await expect(detail(page)).toContainText('待评 16.67')
  await area(page, '变更管理').click()
  await expect(detail(page)).toContainText('不参与折算')
  await area(page, '功能实现').click()
  await expect(detail(page)).toContainText('当前需求版本验证')
  await area(page, '需求分析').click()
  await expect(detail(page).getByRole('article')).toHaveCount(3)
  expect(requests(endpoint).map((q) => q.search)).toEqual([''])
  expect(requests(rules)).toHaveLength(0)
  expect(requests(base + '/review')).toHaveLength(1)
  expect(writes).toEqual([])
})

test('归档项目有正式得分仍解释失分，刷新时用新结果替换旧成绩', async ({ page }) => {
  const { state, requests, writes } = await server(page, withFailure(), true)
  await page.goto(url)
  await expect(result(page)).toContainText('正式得分')
  await expect(result(page)).toContainText('90.20')
  await expect(detail(page)).toContainText('失分 8.33')
  await expect(detail(page)).toContainText('回查失败题目')
  await expect(button(page, '恢复项目')).toBeVisible()
  state.sample = withFailure(true)
  await button(page, '刷新评分').click()
  await expect(result(page)).toContainText('当前分数区间')
  await expect(result(page)).toContainText('90.19')
  await expect(result(page)).not.toContainText('90.20')
  await expect(detail(page)).toContainText('失分 8.34')
  await expect(detail(page)).toContainText('待评 8.33')
  expect(requests(endpoint)).toHaveLength(2)
  expect(requests(base + '/review')).toHaveLength(0)
  expect(writes).toEqual([])
})

test('从评分定位本次演练截止点与验收原报告，不落到其他轮次', async ({ page }) => {
  const { requests, writes } = await server(page)
  await page.goto(url)
  await button(page, '回看本轮演练').click()
  await expect(region(page, '故障演练综合复盘')).toContainText('历史复盘')
  expect(requests(base + '/incidents/review')[0]?.searchParams.get('asOfRunId')).toBe(anchor)
  await page.goto(url)
  await area(page, '功能实现').click()
  await button(page, '查看验收报告').click()
  await expect(page).toHaveURL(new RegExp('runId=' + runId))
  await expect(page.getByRole('article', { name: '验收报告' })).toContainText('顾客 B 抢座')
  expect(requests(base + '/acceptance/runs/' + runId)).toHaveLength(1)
  expect(writes).toEqual([])
})

test('按确认状态回查需求出处，保留工作台后续筛选能力', async ({ page }) => {
  await requirementServer(page, {
    project: room,
    items: [draft({ status: 'CONFIRMED', version: 2 }), draft({ id: 15, title: '未审核条目' })],
  })
  const { requests, writes } = await scoreRoutes(page, assessment())
  await page.goto(url)
  await area(page, '需求分析').click()
  await button(page, '查看已确认需求').click()
  const list = page.getByRole('group', { name: '需求列表' })
  await expect(list).toContainText('预约时间范围')
  await expect(list).not.toContainText('未审核条目')
  expect(requests(base + '/requirements')[0]?.searchParams.get('status')).toBe('CONFIRMED')
  await page.getByRole('group', { name: '按需求状态筛选' }).getByRole('button', { name: /全部/ }).click()
  await expect(list).toContainText('未审核条目')
  expect(writes).toEqual([])
})

test('回看访谈只打开原问答类型，返回评分时清除时间线参数', async ({ page }) => {
  const { writes } = await server(page)
  await page.route(/\/review\/events\?/, (route) =>
    route.fulfill({ json: { projectId: 7, events: [timeline()[2]], nextAfter: null } }),
  )
  await page.goto(url)
  await area(page, '需求分析').click()
  await button(page, '回看访谈问答').click()
  await expect(page.getByLabel('事件类型')).toHaveValue('INTERVIEW_TURN')
  await expect(region(page, '事件详情')).toContainText('已保存的回答2')
  await button(page, '项目评分').click()
  await expect(result(page)).toHaveCount(1)
  await expect(page).not.toHaveURL(/timeline=|type=/)
  expect(writes).toEqual([])
})

test('清理警告阻止公布总分和区间，可直接核对需复查的报告', async ({ page }) => {
  const { requests, writes } = await server(page, warning())
  await page.goto(url)
  await expect(result(page)).toContainText('清理待核对')
  await expect(result(page).locator('.value')).toHaveCount(0)
  await expect(detail(page)).toContainText('先核对本轮的清理警告')
  await button(page, '核对演练清理').click()
  await expect(page.getByLabel('按清理状态筛选')).toHaveValue('REVIEW_REQUIRED')
  await expect
    .poll(() => requests(base + '/incidents/runs')[0]?.searchParams.get('cleanupStatus'))
    .toBe('REVIEW_REQUIRED')
  expect(writes).toEqual([])
})

test('新项目清楚标注暂无依据，进入需求分析和概览都不生成问答', async ({ page }) => {
  const { writes } = await server(page, empty())
  await page.goto(url)
  await expect(result(page)).toContainText('暂无评分依据')
  await expect(result(page).locator('.value')).toHaveCount(0)
  await expect(detail(page)).toContainText('完成一轮甲方访谈')
  await button(page, '查看项目概览').click()
  await expect(region(page, '项目累计记录')).toBeVisible()
  expect(writes).toEqual([])
})

test('茶饮店不显示百分制成绩，仍可核对需求和不可评原因', async ({ page }) => {
  const { writes } = await server(page, unsupported())
  await page.goto(url)
  await expect(result(page)).toContainText('暂不支持完整评分')
  await expect(result(page).locator('.value')).toHaveCount(0)
  await expect(area(page, '功能实现')).toContainText('无法评估')
  await area(page, '功能实现').click()
  await expect(detail(page)).toContainText('场景不支持本指标')
  await expect(button(page, '前往接入验收')).toHaveCount(0)
  await area(page, '需求分析').click()
  await expect(detail(page)).toContainText('采访分析进度')
  expect(writes).toEqual([])
})

test('规则只在打开时读取，可重试，版本不匹配时不混用计分说明', async ({ page }) => {
  const { state, requests, writes } = await server(page)
  await page.route(
    '**' + rules,
    (route) => route.fulfill({ status: 503, json: { code: 'RULES_OFFLINE', message: '稍后重试' } }),
    { times: 1 },
  )
  await page.goto(url)
  await expect(book(page)).toBeVisible()
  expect(requests(rules)).toHaveLength(0)
  await book(page).click()
  await expect(modal(page).getByRole('alert')).toContainText('RULES_OFFLINE')
  state.rules.version = '1.0.3'
  await button(page, '重试').click()
  await expect(modal(page)).toContainText('RULES_MISMATCH')
  await expect(modal(page)).not.toContainText('采访分析进度的计分说明')
  await button(page, '关闭规则').click()
  await expect(modal(page)).toHaveCount(0)
  await expect(result(page)).toContainText('80.39')
  state.rules.version = '1.0.2'
  await book(page).click()
  await expect(modal(page)).toContainText('采访分析进度的计分说明')
  await expect(modal(page).locator('dt')).toHaveCount(7)
  expect(requests(rules).map((q) => q.search)).toEqual(['', '', ''])
  expect(requests(endpoint)).toHaveLength(1)
  expect(writes).toEqual([])
})

test('使用指南在未选项目时也可单独读规则，支持键盘滚动和关闭后返回', async ({ page }) => {
  await serve(page)
  const { requests, writes } = await scoreRoutes(page, assessment())
  await page.goto('/guide')
  const trigger = button(page, '查看评分规则')
  await trigger.focus()
  await page.keyboard.press('Enter')
  await expect(modal(page)).toContainText('满分 100 分')
  await region(page, '评分规则明细').focus()
  await page.keyboard.press('PageDown')
  await expect
    .poll(() =>
      modal(page)
        .locator('.el-dialog__body')
        .evaluate((el) => el.scrollTop),
    )
    .toBeGreaterThan(0)
  await page.keyboard.press('Escape')
  await expect(modal(page)).toHaveCount(0)
  await expect(trigger).toBeFocused()
  expect(requests(rules)).toHaveLength(1)
  expect(requests(endpoint)).toHaveLength(0)
  expect(writes).toEqual([])
})

test('评分来源不符时清空旧成绩，重试只读取本项目，不访问返回地址', async ({ page }) => {
  const { state, requests, writes } = await server(page)
  const other = 'https://example.invalid/evidence'
  const external: string[] = []
  await page.route(other, (route) => {
    external.push(route.request().url())
    return route.abort()
  })
  await page.goto(url)
  await expect(result(page)).toContainText('80.39')
  metric(state.sample, 'INCIDENT_RESULTS').source = other
  await button(page, '刷新评分').click()
  await expect(region(page, '项目复盘').getByRole('alert')).toContainText('INVALID_RESPONSE')
  await expect(result(page)).toHaveCount(0)
  state.sample = withFailure()
  await button(page, '重新读取评分').click()
  await expect(result(page)).toContainText('90.20')
  expect(external).toEqual([])
  expect(requests(endpoint)).toHaveLength(3)
  expect(writes).toEqual([])
})

test('评分失败时概览和时间线仍能独立打开，回到评分可重新读取', async ({ page }) => {
  await server(page)
  await page.route(
    '**' + endpoint,
    (route) =>
      route.fulfill({
        status: 500,
        json: { code: 'ACCEPTANCE_REPORT_INVALID', message: '无法核实这轮验收' },
      }),
    { times: 1 },
  )
  await page.route(/\/review\/events\?/, (route) =>
    route.fulfill({ json: { projectId: 7, events: [timeline()[0]], nextAfter: null } }),
  )
  await page.goto(url)
  await expect(region(page, '项目复盘').getByRole('alert')).toContainText('ACCEPTANCE_REPORT_INVALID')
  await button(page, '事件时间线').click()
  await expect(region(page, '事件详情')).toContainText('项目编号')
  await button(page, '项目概览').click()
  await expect(region(page, '项目累计记录')).toBeVisible()
  await button(page, '项目评分').click()
  await expect(result(page)).toContainText('当前分数区间')
})

test('重复或冲突的地址不发评分请求，允许清除后恢复', async ({ page }) => {
  const { requests } = await server(page)
  for (const path of [
    url + '&score=1',
    url + '&timeline=1',
    url + '&timeline=1&timeline=1',
    url + '&timeline',
    center + '&score=BAD',
    url + '&type=PROJECT_CREATED',
  ]) {
    await page.goto(path)
    await expect(region(page, '项目复盘').getByRole('alert')).toContainText('评分地址无效')
  }
  expect(requests(endpoint)).toHaveLength(0)
  expect(requests(base + '/review/events')).toHaveLength(0)
  await button(page, '打开项目评分').click()
  await expect(result(page)).toContainText('80.39')
  await page.reload()
  await expect(button(page, '项目评分')).toHaveAttribute('aria-pressed', 'true')
})

test('切换至概览后终止评分请求，迟到数据不会覆盖当前视图', async ({ page }) => {
  await server(page)
  let release!: () => void
  const gate = new Promise<void>((resolve) => {
    release = resolve
  })
  await page.route('**' + endpoint, async (route) => {
    await gate
    await route.fallback()
  })
  const started = page.waitForRequest('**' + endpoint)
  const cancelled = page.waitForEvent('requestfailed', (r) => r.url().endsWith(endpoint))
  await page.goto(url)
  await started
  await expect(button(page, '刷新评分')).toBeDisabled()
  await button(page, '项目概览').click()
  await expect(region(page, '项目累计记录')).toBeVisible()
  release()
  await cancelled
  await expect(result(page)).toHaveCount(0)
  await expect(button(page, '项目概览')).toHaveAttribute('aria-pressed', 'true')
})

test('手机深色模式可换维度并聚焦依据，长文本按原文显示', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 760 })
  await page.emulateMedia({ colorScheme: 'dark' })
  const sample = withFailure(true)
  const msg = '<b>普通文字</b>' + 'LongTitle'.repeat(65)
  metric(sample, 'SOURCE_TRACE').detail = msg
  const { writes } = await server(page, sample)
  await page.goto(url)
  await area(page, '需求分析').click()
  await expect(detail(page)).toBeFocused()
  await expect(detail(page)).toContainText(msg)
  await expect(detail(page).locator('p b')).toHaveCount(0)
  for (const width of [320, 390, 768, 1024]) {
    await page.setViewportSize({ width, height: 800 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBe(0)
  }
  expect(writes).toEqual([])
})

test('演练失分按截止点回查，核对目录后才能查看失败证据和对应的原演练', async ({ page }) => {
  const sample = withFailure()
  const last = drill(3)
  const incident = reviewed(drill(1))
  Object.assign(incident, {
    status: 'FAILED',
    code: 'DUPLICATE_CREATION',
    evidence: ['同一请求收到两次创建回执。'],
  })
  const review = {
    ...partial('AS_OF'),
    asOfRunId: last.runId,
    status: 'FAILED',
    triggered: 3,
    runCount: 3,
    passed: 2,
    failed: 1,
    notRun: 0,
    incidents: [incident, reviewed(drill(2)), reviewed(last)],
    recommendations: [
      {
        kind: 'FIX',
        incidentId: incident.incidentId,
        runId: incident.runId,
        advice: '检查请求重放时的幂等处理。',
      },
    ],
  }
  sample.verification.incidents.asOfRunId = last.runId
  const reviewPath = base + '/incidents/review'
  metric(sample, 'INCIDENT_RESULTS').source = reviewPath + '?asOfRunId=' + last.runId
  const { requests, writes } = await server(page, sample)
  let current = false
  await page.route(/\/incidents\/review\?/, (route) =>
    route.fulfill({ json: current ? review : { ...review, catalogRevision: 99 } }),
  )
  await page.goto(url)
  await expect(detail(page)).toContainText('失分 8.33')
  expect(requests(reviewPath)).toHaveLength(0)
  await button(page, '查看失分明细（1）').click()
  await expect(detail(page)).toContainText('EVIDENCE_CHANGED')
  await expect(detail(page)).not.toContainText('两次创建回执')
  await expect(result(page)).toContainText('90.20')
  current = true
  await button(page, '重试').click()
  await expect(detail(page)).toContainText('两次创建回执')
  await expect(detail(page)).toContainText('幂等处理')
  expect(requests(reviewPath).map((q) => q.searchParams.get('asOfRunId'))).toEqual([
    last.runId,
    last.runId,
  ])
  await button(page, '打开原演练报告').click()
  await expect(page).toHaveURL(new RegExp('runId=' + incident.runId))
  expect(writes).toEqual([])
})

test('验收失分排除跳过项，需求失分核对同一份报告后定位当前需求版本', async ({ page }) => {
  const { sample, report } = failedDelivery()
  const { requests, writes } = await server(page, sample)
  const cov = coverage(
    [{ ...assigned(), status: 'FAILED', reason: 'CASE_FAILED', checks: report.checks.slice(0, 2) }],
    report,
  )
  let current = false
  await page.route('**/acceptance/runs/' + runId, (route) => route.fulfill({ json: report }))
  await page.route('**/acceptance/coverage', (route) =>
    route.fulfill({ json: current ? cov : { ...cov, runId: receipt(1).runId } }),
  )
  await page.goto(url)
  const checks = detail(page).getByRole('article', { name: '自动验收结果' })
  const linked = detail(page).getByRole('article', { name: '当前需求版本验证' })
  await checks.getByRole('button', { name: /查看失分明细/ }).click()
  await expect(checks).toContainText('预期结果')
  await expect(checks).toContainText('409 REQUEST_ID_CONFLICT')
  await expect(checks).not.toContainText('依赖未完成')
  await expect(checks.getByRole('button', { name: /验收报告/ })).toHaveCount(1)
  expect(requests(base + '/acceptance/runs/' + runId)).toHaveLength(1)
  expect(requests(base + '/acceptance/coverage')).toHaveLength(0)
  await linked.getByRole('button', { name: /查看失分明细/ }).click()
  await expect(linked).toContainText('EVIDENCE_CHANGED')
  await expect(linked).not.toContainText('座位冲突')
  current = true
  await button(page, '重试').click()
  await expect(linked).toContainText('需求 #12 · 座位冲突 · 第 2 版')
  await expect(linked).toContainText('409 REQUEST_ID_CONFLICT')
  await button(page, '核对这条需求').click()
  await expect(page).toHaveURL(/requirementId=12/)
  expect(writes).toEqual([])
})

test('已确认需求按页核对，拒绝重复条目，显示第二页缺少原始出处的那条需求', async ({ page }) => {
  const items = Array.from({ length: 101 }, (_, idx) => draft({ id: idx + 1, status: 'CONFIRMED' }))
  const source = draft({
    id: 101,
    status: 'CONFIRMED',
    sourceMessageId: null,
    sourceQuote: null,
    sourceSessionId: null,
    sourceSequenceNo: null,
    title: '缺失引文的历史需求',
  })
  items[100] = { ...source, id: 1 }
  await requirementServer(page, { project: room, items })
  const { requests, writes } = await scoreRoutes(page, missingSource())
  const path = base + '/requirements'
  await page.goto(url)
  await expect(detail(page)).toContainText('失分 0.10')
  expect(requests(path)).toHaveLength(0)
  await button(page, '查看失分明细（1）').click()
  await expect(detail(page)).toContainText('EVIDENCE_CHANGED')
  await expect(detail(page)).not.toContainText(source.title)
  items[100] = source
  await button(page, '重试').click()
  await expect(detail(page)).toContainText('需求 #101 · ' + source.title)
  await expect(detail(page)).toContainText('缺少消息编号和访谈引文')
  expect(requests(path).map((q) => q.searchParams.get('offset'))).toEqual(['0', '100', '0', '100'])
  expect(requests(path).every((q) => q.searchParams.get('status') === 'CONFIRMED')).toBe(true)
  await button(page, '查看需求').click()
  await expect(page).toHaveURL(/requirementId=101/)
  expect(writes).toEqual([])
})
