import { expect, test, type Page, type Route } from '@playwright/test'
import { receipt, room } from '../acceptance-data'
import { assigned, coverage, preference } from '../coverage-data'
import { drill } from '../incident-data'
import { base, change, executionId, overview, snapshot, timeline, trace } from '../project-review-data'
import { incidentServer } from './incident-api'
import { history } from './project-api'

const center = '/projects/7?view=review'
const list = center + '&timeline=1'
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const region = (page: Page, name: string) => page.getByRole('region', { name, exact: true })
const ledger = (page: Page) => region(page, '事件列表')
const detail = (page: Page) => region(page, '事件详情')
const filter = (page: Page) => page.getByLabel('事件类型')
const find = (page: Page, title: string) => ledger(page).getByRole('button', { name: new RegExp(title) })
const typeUrl = (type: string) => center + '&type=' + type
async function server(page: Page, data = overview(), events = timeline()) {
  const { api } = await incidentServer(page, { project: data.project, history: [drill()] })
  api.messages.set(
    'client',
    history().map((m) => ({ ...m, createdAt: room.createdAt })),
  )
  const writes: string[] = [],
    reads: URL[] = []
  page.on('request', (req) => {
    const url = new URL(req.url())
    if (!url.pathname.startsWith('/api/v1/')) return
    if (req.method() !== 'GET') writes.push(url.pathname)
    else reads.push(url)
  })
  const pages = () => reads.filter((url) => url.pathname === base + '/review/events')
  await page.route(/\/api\/v1\/projects\/7\//, async (route) => {
    const url = new URL(route.request().url()),
      params = url.searchParams
    const path = url.pathname.slice(base.length)
    if (path === '/review') return route.fulfill({ json: data })
    if (path === '/review/events') {
      const filtered = events.filter((e) => !params.has('type') || e.type === params.get('type'))
      const from = filtered.findIndex((e) => e.eventId === params.get('after')) + 1
      const limit = Number(params.get('limit'))
      const rows = filtered.slice(from, from + limit)
      return route.fulfill({
        json: {
          projectId: 7,
          events: rows,
          nextAfter: from + limit < filtered.length ? rows.at(-1)?.eventId : null,
        },
      })
    }
    if (path === '/executions/' + executionId) return route.fulfill({ json: trace() })
    if (path.startsWith('/requirements/11/changes/'))
      return route.fulfill({ json: snapshot(Number(path.split('/').at(-1))) })
    if (path === '/change-requests/4') return route.fulfill({ json: change })
    if (path === '/acceptance/coverage')
      return route.fulfill({
        json: coverage([{ ...assigned(), reason: 'REQUIREMENT_CHANGED' }, preference], receipt(5)),
      })
    return route.fallback()
  })
  return { api, writes, reads, pages }
}

test('工作台概览解释整轮通过、当前版本待验收，按待核对项进入筛选且只预选一次', async ({ page }) => {
  const { writes, reads } = await server(page)
  await page.goto('/projects/7')
  await button(page, '项目复盘').click()
  await expect(page).toHaveTitle(/项目复盘/)
  await expect(region(page, '项目累计记录')).toContainText('1 个会话')
  const verification = region(page, '当前验证')
  await expect(verification).toContainText('3 / 3 项通过')
  await expect(verification).toContainText('100% 覆盖率')
  await expect(verification).toContainText('待验收 1')
  await expect(verification).toContainText('1 / 3 题通过')
  await page.getByText('执行结果与用量').click()
  await expect(region(page, 'Agent 执行概况')).toContainText('模型未上报用量')
  expect(reads.filter((q) => q.pathname.startsWith(base + '/review')).map((q) => q.pathname)).toEqual([
    base + '/review',
  ])
  await button(page, '核对需求覆盖').click()
  await expect(button(page, '取消筛选待验收')).toBeVisible()
  await expect(page).toHaveURL(/preset=NOT_RUN/)
  await page.goBack()
  await expect(region(page, '当前验证')).toBeVisible()
  await page.goForward()
  await expect(button(page, '取消筛选待验收')).toBeVisible()
  await button(page, '取消筛选待验收').click()
  await expect(page).not.toHaveURL(/preset=/)
  await expect(page.getByText(preference.title).first()).toBeVisible()
  await button(page, '项目复盘').click()
  await button(page, '查看需求覆盖').click()
  await expect(page.getByText(preference.title).first()).toBeVisible()
  await expect(button(page, '取消筛选待验收')).toHaveCount(0)
  expect(writes).toEqual([])
})

test('统计卡片仅取对应类型，原问答按两条消息回查，并能返回原会话', async ({ page }) => {
  const { reads, pages, writes } = await server(page)
  await page.goto(center)
  await page.getByRole('button', { name: /访谈轮次/ }).click()
  await expect(filter(page)).toHaveValue('INTERVIEW_TURN')
  await expect(detail(page)).toContainText('已保存的问题1')
  await expect(detail(page)).toContainText('已保存的回答2')
  expect(pages().map((q) => q.searchParams.get('type'))).toEqual(['INTERVIEW_TURN'])
  expect(reads.filter((q) => q.pathname.endsWith('/messages')).map((q) => q.search)).toEqual([
    '?after=0&limit=2',
  ])
  await page.reload()
  await expect(filter(page)).toHaveValue('INTERVIEW_TURN')
  await button(page, '打开原会话').click()
  await expect(page).toHaveURL(/session=client/)
  await expect(region(page, '项目复盘')).toHaveCount(0)
  await expect(page.getByText('已保存的回答2')).toBeVisible()
  expect(writes).toEqual([])
})

test('同一申请按提交和审批时点展示，翻页使用末条游标，历史快照保留原引文', async ({ page }) => {
  const { pages, writes } = await server(page)
  await page.goto(list)
  await expect(detail(page)).toContainText('创建时场景')
  await find(page, '提交变更').click()
  await expect(detail(page)).toContainText('提交时申请待审核')
  await expect(detail(page)).not.toContainText('已批准')
  await expect(detail(page)).toContainText('申请方案')
  await button(page, '下一页').click()
  await expect(detail(page)).toContainText('第 3 版快照')
  await expect(detail(page)).toContainText('第七天也可以预约')
  await expect(detail(page)).toContainText('此版由变更申请 #4 批准生效')
  expect(pages()[1]?.searchParams.get('after')).toBe('CHANGE_REQUESTED-4')
  await find(page, '批准变更').click()
  await expect(detail(page)).toContainText('已批准，第 3 版生效')
  await expect(detail(page)).toContainText('批准后')
  await button(page, '上一页').click()
  await expect(detail(page)).toContainText('创建时场景')
  await button(page, '下一页').click()
  await expect(button(page, '下一页')).toBeDisabled()
  await button(page, '回到第一页').click()
  await expect(detail(page)).toContainText('项目编号')
  expect(pages().every((q) => q.searchParams.get('limit') === '8')).toBe(true)
  expect(writes).toEqual([])
})

test('从第二页切换类型会清空游标，保留键盘焦点，重刷从当前类型首页开始', async ({ page }) => {
  const { pages } = await server(page)
  await page.goto(list)
  await button(page, '下一页').click()
  await expect(detail(page)).toContainText('第 3 版快照')
  await filter(page).focus()
  await filter(page).selectOption('REQUIREMENT_VERSION')
  await expect(detail(page)).toContainText('第 1 版快照')
  await expect(filter(page)).toBeFocused()
  await find(page, '第 2 版').click()
  await expect(detail(page)).toContainText('第 2 版快照')
  await button(page, '刷新时间线').click()
  await expect(detail(page)).toContainText('第 1 版快照')
  expect(pages().map((url) => url.searchParams.get('after'))).toEqual([
    null,
    'CHANGE_REQUESTED-4',
    null,
    null,
  ])
  expect(pages().at(-1)?.searchParams.get('type')).toBe('REQUIREMENT_VERSION')
})

test('归档项目可查两种原报告并跳到历史，时间线中不提供执行或对比操作', async ({ page }) => {
  const data = overview()
  data.project.status = 'ARCHIVED'
  const { writes } = await server(page, data)
  await page.goto(typeUrl('ACCEPTANCE_RUN'))
  await expect(detail(page).getByRole('article', { name: '验收报告' })).toContainText('顾客 B 抢座')
  await expect(detail(page).getByRole('button', { name: /对比|执行验收|重新验收/ })).toHaveCount(0)
  await filter(page).selectOption('INCIDENT_RUN')
  await expect(detail(page).getByRole('article', { name: '演练报告' })).toContainText(
    '回执指向同一笔预约',
  )
  await button(page, '前往演练历史').click()
  await expect(page).toHaveURL(new RegExp('runId=' + drill().runId))
  await expect(page.getByRole('article', { name: '演练报告' })).toBeVisible()
  expect(writes).toEqual([])
})

test('执行记录只按需读取已保存的摘要，拒绝其他项目的评语，绝不生成新评审', async ({ page }) => {
  const events = timeline(),
    op = 'REVIEW_PROJECT'
  const reportSource = base + '/review/reports/' + executionId
  events[1]!.details = { executionId, operation: op, reportSource }
  const { reads, writes } = await server(page, overview(), events)
  const saved = trace()
  saved.execution.operation = op
  saved.steps[0]!.operation = op
  await page.route('**/executions/' + executionId, (route) => route.fulfill({ json: saved }))
  let attempts = 0
  await page.route('**' + reportSource, (route) => {
    const invalid = ++attempts === 1
    return route.fulfill({
      json: {
        projectId: 7,
        reportId: executionId,
        createdAt: room.createdAt,
        feedback: {
          assessment: { projectId: invalid ? 8 : 7 },
          provider: 'demo',
          status: 'GENERATED',
          summary: invalid ? '其他项目的摘要' : '检查待验收的需求',
        },
      },
    })
  })
  await page.goto(center)
  await button(page, '查看执行记录').click()
  await expect(detail(page)).toContainText('模型未上报用量')
  await detail(page).getByText('调用记录', { exact: false }).click()
  await expect(detail(page)).toContainText('模型 · demo')
  expect(attempts).toBe(0)
  await button(page, '查看已保存的评审摘要').click()
  await expect(detail(page).getByRole('alert')).toBeVisible()
  await expect(detail(page)).not.toContainText('其他项目的摘要')
  await button(page, '重试').click()
  await expect(detail(page)).toContainText('检查待验收的需求')
  expect(reads.some((url) => url.pathname.includes('/review/feedback'))).toBe(false)
  expect(writes).toEqual([])
})

test('待分析项定位最早未处理的一轮，先核对消息序号和角色再展示', async ({ page }) => {
  const data = overview()
  Object.assign(data.interviews, { pending: 1, turns: 2 })
  data.findings.unshift({
    code: 'PENDING_EXTRACTION',
    message: '还有一轮未分析。',
    source: base + '/conversations/client/messages?after=2&limit=2',
  })
  const { api, reads, writes } = await server(page, data)
  const messages = history(4)
  api.messages.set('client', messages)
  messages[3]!.role = 'USER'
  await page.goto(center)
  await button(page, '核对原问答').click()
  const dialog = page.getByRole('dialog', { name: '最早待分析的问答' })
  await expect(dialog.getByRole('alert')).toContainText('完整问答')
  await expect(button(page, '打开原会话')).toHaveCount(0)
  messages[3]!.role = 'ASSISTANT'
  await button(page, '重新读取问答').click()
  await expect(dialog).toContainText('已保存的回答4')
  await expect(dialog).not.toContainText('已保存的回答2')
  expect(reads.filter((q) => q.pathname.endsWith('/messages')).map((q) => q.search)).toEqual([
    '?after=2&limit=2',
    '?after=2&limit=2',
  ])
  await button(page, '返回概览').click()
  await expect(dialog).toHaveCount(0)
  expect(writes).toEqual([])
})

test('历史清理提醒不会因后一次成功消失，可进入两种历史并重置筛选', async ({ page }) => {
  const data = overview()
  Object.assign(data.history, {
    acceptanceRuns: 2,
    incidentRuns: 2,
    acceptanceCleanupReviews: 1,
    incidentCleanupReviews: 1,
  })
  data.findings.unshift(
    {
      code: 'ACCEPTANCE_CLEANUP',
      message: '验收有一条清理警告。',
      source: base + '/acceptance/runs?cleanupStatus=REVIEW_REQUIRED',
    },
    {
      code: 'INCIDENT_CLEANUP',
      message: '演练有一条清理警告。',
      source: base + '/incidents/runs?cleanupStatus=REVIEW_REQUIRED',
    },
  )
  const { reads, writes } = await server(page, data)
  for (const [area, label] of [
    ['acceptance', '核对验收清理'],
    ['incidents', '核对演练清理'],
  ] as const) {
    await page.goto(center)
    await button(page, label).click()
    const requests = () => reads.filter((q) => q.pathname.endsWith('/' + area + '/runs'))
    await expect(page.getByLabel('按清理状态筛选')).toHaveValue('REVIEW_REQUIRED')
    await expect.poll(() => requests()[0]?.searchParams.get('cleanupStatus')).toBe('REVIEW_REQUIRED')
    await button(page, '重置筛选').click()
    await expect.poll(() => requests().at(-1)?.searchParams.has('cleanupStatus')).toBe(false)
  }
  expect(writes).toEqual([])
})

test('概览统计不完整时，仍能独立读取事件，并可恢复概览', async ({ page }) => {
  const data = overview()
  data.interviews.pending = 9
  const { pages } = await server(page, data)
  await page.goto(center)
  await expect(region(page, '项目复盘').getByRole('alert')).toContainText('无法读取项目概览')
  expect(pages()).toHaveLength(0)
  await button(page, '从时间线核对原记录').click()
  await expect(detail(page)).toContainText('项目编号')
  data.interviews.pending = 0
  await button(page, '项目概览').click()
  await expect(region(page, '项目累计记录')).toBeVisible()
})

test('未知和重复类型不发事件请求，查看全部与空筛选均能恢复', async ({ page }) => {
  const { pages } = await server(page, overview(), timeline().slice(0, 1))
  for (const key of ['constructor', 'BAD', 'INTERVIEW_TURN&type=INCIDENT_RUN']) {
    await page.goto(typeUrl(key))
    await expect(region(page, '项目复盘').getByRole('alert')).toContainText('事件类型无效')
  }
  expect(pages()).toHaveLength(0)
  await button(page, '查看全部事件').click()
  await expect(detail(page)).toContainText('创建时场景')
  await filter(page).selectOption('INCIDENT_RUN')
  await expect(ledger(page)).toContainText('该类型暂无事件')
  await expect(detail(page)).toHaveCount(0)
  await button(page, '查看全部事件').click()
  await expect(detail(page)).toContainText('创建时场景')
  await expect(page).not.toHaveURL(/type=/)
})

test('源记录串号时不显示错误快照，重试只重读该版本', async ({ page }) => {
  const { pages } = await server(page)
  const sendWrong = async (route: Route) => {
    const row = snapshot(1)
    row.snapshot.sourceMessageId = 999
    row.snapshot.title = '其他来源的快照'
    await route.fulfill({ json: row })
  }
  await page.route('**/requirements/11/changes/1', sendWrong, { times: 1 })
  await page.goto(typeUrl('REQUIREMENT_VERSION'))
  await expect(detail(page).getByRole('alert')).toContainText('无法读取原记录')
  await expect(detail(page)).not.toContainText('其他来源的快照')
  await button(page, '重新读取原记录').click()
  await expect(detail(page)).toContainText('第 1 版快照')
  expect(pages()).toHaveLength(1)
})

test('翻页失败清空详情，重试复用上一页游标，错误响应中的地址不会被访问', async ({ page }) => {
  const { pages } = await server(page)
  const outside: string[] = []
  const url = 'https://example.invalid/record'
  await page.route(url, (route) => {
    outside.push(route.request().url())
    return route.abort()
  })
  await page.goto(list)
  await expect(detail(page)).toContainText('项目编号')
  await page.route(
    /\/review\/events\?/,
    (route) =>
      route.fulfill({
        json: { projectId: 7, events: [{ ...timeline()[8], source: url }], nextAfter: null },
      }),
    { times: 1 },
  )
  await button(page, '下一页').click()
  await expect(ledger(page).getByRole('alert')).toContainText('读取时间线失败')
  await expect(detail(page)).toHaveCount(0)
  await button(page, '重新读取本页').click()
  await expect(detail(page)).toContainText('第 3 版快照')
  expect(
    pages()
      .slice(1)
      .map((q) => q.searchParams.get('after')),
  ).toEqual(['CHANGE_REQUESTED-4', 'CHANGE_REQUESTED-4'])
  expect(outside).toEqual([])
})

test('切换类型时取消在途消息，迟到的回答不覆盖当前详情', async ({ page }) => {
  await server(page)
  let release!: () => void
  const gate = new Promise<void>((resolve) => {
    release = resolve
  })
  const request = /\/conversations\/client\/messages\?/
  await page.route(request, async (route) => {
    await gate
    await route.fallback()
  })
  const waiting = page.waitForRequest(request)
  const cancelled = page.waitForEvent('requestfailed', (req) => request.test(req.url()))
  await page.goto(typeUrl('INTERVIEW_TURN'))
  await waiting
  await expect(detail(page)).toContainText('正在读取原记录')
  await filter(page).selectOption('CHANGE_DECIDED')
  await expect(detail(page)).toContainText('第 3 版生效')
  release()
  await cancelled
  await expect(detail(page)).not.toContainText('已保存的回答')
  await expect(detail(page)).toContainText('批准后')
})

test('没有套件时仍可看项目创建信息，历史版本不可用时保留问答入口', async ({ page }) => {
  const data = overview()
  data.project.scenarioId = 'tea-shop'
  Object.assign(data.verification, {
    state: 'NO_SUITE',
    latestRunId: null,
    acceptance: null,
    incidents: null,
    coverage: null,
  })
  data.findings = [{ code: 'NO_SUITE', source: base, message: '当前场景只有访谈。' }]
  const { writes } = await server(page, data)
  await page.goto(center)
  await expect(region(page, '当前验证')).toContainText('此场景暂无自动验收套件')
  await expect(button(page, '故障演练')).toHaveCount(0)
  await button(page, '查看项目信息').click()
  await expect(detail(page)).toContainText('tea-shop')
  data.verification.state = 'SCENARIO_UNAVAILABLE'
  data.findings = [
    { code: 'SCENARIO_UNAVAILABLE', source: base + '/review/events', message: '原场景不可用。' },
  ]
  await button(page, '项目概览').click()
  await expect(region(page, '当前验证')).toContainText('项目原场景版本不可用')
  await button(page, '查阅时间线').click()
  await find(page, '一轮访谈').click()
  await expect(detail(page)).toContainText('已保存的回答2')
  expect(writes).toEqual([])
})

test('手机深色模式下，长文本按原文展示，选择事件和返回列表均转移焦点', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 760 })
  await page.emulateMedia({ colorScheme: 'dark' })
  const { api, writes } = await server(page)
  const text = '<b>这是原话</b>' + 'A'.repeat(680)
  api.messages.get('client')![1]!.content = text
  await page.goto(list)
  await find(page, '一轮访谈').click()
  await expect(detail(page)).toBeFocused()
  await expect(detail(page)).toContainText(text)
  await expect(detail(page).locator('b')).toHaveCount(0)
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBe(0)
  await button(page, '返回事件列表').click()
  await expect(ledger(page)).toBeFocused()
  expect(writes).toEqual([])
})
