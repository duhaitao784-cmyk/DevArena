import { expect, test, type Page } from '@playwright/test'
import { connected, receipt } from '../acceptance-data'
import { assigned, coverage, passed, preference } from '../coverage-data'
import { acceptanceServer } from './acceptance-api'
import { changeServer, changeRequest, base } from './change-api'
import { requirementServer, draft } from './requirement-api'
import { history, project } from './project-api'

const button = (p: Page, name: string) => p.getByRole('button', { name, exact: true })
const report = (p: Page) => p.getByRole('article', { name: '验收报告' })
const hint = (p: Page) => p.getByRole('region', { name: '当前需求验证' })
const board = '/projects/7?view=acceptance'
const path = '/acceptance/coverage'
const latest = receipt(3)
const earlier = receipt(2)
const pending = { ...assigned(), requirementVersion: 3, reason: 'REQUIREMENT_CHANGED' as const }
const current = coverage([preference, pending], latest)

test('指南能用键盘展开自习室全流程，进入场景前不创建任何项目', async ({ page }) => {
  const api = await requirementServer(page)
  await page.setViewportSize({ width: 320, height: 740 })
  await page.goto('/guide')
  const summary = page.getByText('跑通一次自习室训练')
  const link = page.getByRole('link', { name: '打开自习室场景' })
  await expect(link).toBeHidden()
  await summary.press('Enter')
  await expect(link).toBeVisible()
  await expect(page.locator('.walkthrough li')).toHaveCount(5)
  await summary.press('Enter')
  await expect(link).toBeHidden()
  await page.goto('/guide#study-room')
  await expect(link).toBeVisible()
  await page.reload()
  await expect(link).toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  await link.click()
  await expect(page).toHaveURL('/scenarios/study-room')
  await expect(page.getByRole('link', { name: '新建项目' })).toBeVisible()
  expect(api.writes).toEqual([])
  expect(api.trials).toEqual([])
})

test('从已定位的需求继续提取时，准确显示本次新增的草稿', async ({ page }) => {
  const api = await requirementServer(page, {
    through: 0,
    handle: async (route, suffix) => {
      if (suffix !== '/extract') return false
      const row = draft({ id: 18, title: '新提取的日期边界' })
      api.items.push(row)
      api.state.through = 2
      await route.fulfill({
        json: {
          sessionId: 'alpha',
          created: [row],
          createdCount: 1,
          duplicateCount: 0,
          processedRounds: 1,
          extractedThrough: 2,
          hasMore: false,
        },
      })
      return true
    },
  })
  await page.goto('/projects/7?view=requirements&requirementId=12&session=alpha')
  const detail = page.getByRole('article', { name: '需求详情' })
  await expect(detail).toContainText('预约时间范围')
  await button(page, '提取需求').click()
  await expect(detail).toContainText('新提取的日期边界')
  await expect(page).not.toHaveURL(/requirementId=12/)
  expect(api.writes).toEqual([{ sessionId: 'alpha' }])
})
const approved = changeRequest({ status: 'APPROVED', appliedVersion: 3, decidedAt: base.createdAt })

test('连续确认草稿，最后一条在清单第二页也能继续核对新版并回到这条需求', async ({ page }) => {
  const drafts = [draft({ id: 21, title: '限制提前天数' }), draft({ id: 22, title: '核对最后一天' })]
  const items = [
    ...Array.from({ length: 9 }, (_, i) => draft({ id: i + 1, status: 'CONFIRMED', version: 2 })),
    ...drafts,
  ]
  const api = await requirementServer(page, {
    items,
    handle: async (route, suffix) => {
      const item = drafts.find((item) => suffix === '/' + item.id + '/confirm')
      if (!item) return false
      Object.assign(item, { version: 2, status: 'CONFIRMED' })
      await route.fulfill({ json: item })
      return true
    },
  })
  await page.goto('/projects/7?view=requirements')
  await button(page, '草稿 2').click()
  const detail = page.getByRole('article', { name: '需求详情' })
  await expect(detail).toContainText('限制提前天数')
  await button(page, '确认需求').click()
  await button(page, '确认通过').click()
  await expect(button(page, '草稿 1')).toHaveAttribute('aria-pressed', 'true')
  await expect(detail).toContainText('核对最后一天')
  await button(page, '确认需求').click()
  await button(page, '确认通过').click()
  await expect(button(page, '全部 11')).toHaveAttribute('aria-pressed', 'true')
  await expect(page).toHaveURL(/requirementId=22/)
  await expect(detail).toContainText('核对最后一天')
  await button(page, '打开来源会话').click()
  await expect(page.locator('#question')).toBeVisible()
  await page.goBack()
  await expect(detail).toContainText('核对最后一天')
  await expect(button(page, '查看需求覆盖')).toBeEnabled()
  expect(api.writes).toEqual([{ version: 1 }, { version: 1 }])
})

test('从草稿列表确认唯一一条后，可直接进入覆盖，刷新也保留版本', async ({ page }) => {
  const item = draft()
  const api = await requirementServer(page, {
    items: [item],
    handle: async (route, suffix) => {
      if (suffix !== '/12/confirm') return false
      Object.assign(item, { status: 'CONFIRMED', version: 2 })
      await route.fulfill({ json: item })
      return true
    },
  })
  await page.goto('/projects/7?view=requirements&preset=DRAFT')
  await expect(button(page, '草稿 1')).toHaveAttribute('aria-pressed', 'true')
  await button(page, '确认需求').click()
  await button(page, '确认通过').click()
  await expect(button(page, '查看需求覆盖')).toBeEnabled()
  await expect(page).not.toHaveURL(/preset=/)
  await page.reload()
  await expect(button(page, '查看需求覆盖')).toBeEnabled()
  expect(api.writes).toEqual([{ version: 1 }])
})

test('验收报告通过时单独核对当前版本，从待验收提示定位目标后可返回同一份历史报告', async ({ page }) => {
  const api = await acceptanceServer(page, { connection: connected(), reports: [latest, earlier] })
  await page.route('**/acceptance/coverage', (route) => route.fulfill({ json: current }))
  await page.route('**/requirements/12', (route) =>
    route.fulfill({ json: draft({ version: 3, status: 'CONFIRMED', title: pending.title }) }),
  )
  const old = board + '&runId=' + earlier.runId
  await page.goto(old)
  await expect(report(page)).toContainText('验收通过')
  await expect(hint(page)).toContainText('1 条待验收')
  await expect(hint(page)).toContainText('1 条未覆盖')
  await expect(hint(page)).toContainText('REQ-012 · v3')
  await expect(hint(page)).toContainText(latest.runId.slice(0, 8))
  await button(page, '核对当前覆盖').click()
  await expect(page).toHaveURL(/view=coverage&requirementId=12/)
  await expect(page.getByRole('article', { name: '需求覆盖详情' })).toContainText('需求版本已变化')
  await page.goBack()
  await expect(page).toHaveURL(old)
  await expect(report(page)).toContainText(earlier.runId)
  await button(page, '本轮覆盖').click()
  await expect(page).toHaveURL(new RegExp('view=coverage&runId=' + earlier.runId))
  expect(api.writes).toEqual([])
})

test('覆盖暂不可用或与报告冲突时，只刷新覆盖，不影响已选报告和下载', async ({ page }) => {
  let tries = 0
  const api = await acceptanceServer(page, {
    connection: connected(),
    reports: [latest],
    intercept: async (route, suffix) => {
      if (suffix !== path) return false
      tries++
      if (tries === 1) await route.abort()
      else {
        const data = coverage([passed(latest)], latest)
        if (tries === 2) data.projectId = 8
        if (tries === 3) data.applicationVersion = '0.6.0'
        if (tries === 4) data.runIntegrationVersion = latest.integrationVersion + 1
        await route.fulfill({ json: data })
      }
      return true
    },
  })
  await page.goto(board)
  await expect(report(page)).toContainText(latest.runId)
  for (let attempt = 1; attempt <= 4; attempt++) {
    await expect(hint(page)).toContainText('暂时无法核对')
    await expect(button(page, '核对当前覆盖')).toHaveCount(0)
    await expect(button(page, '下载报告')).toBeEnabled()
    await button(page, '刷新当前覆盖').click()
    await expect.poll(() => tries).toBe(attempt + 1)
  }
  await expect(hint(page)).toContainText('1 / 1 条通过')
  await expect(hint(page)).not.toContainText('另一轮')
  expect(api.urls.filter((url) => url.pathname.endsWith('/runs/' + latest.runId))).toHaveLength(1)
  expect(api.writes).toEqual([])
})

test('快速切换验收历史，旧请求迟到不能覆盖新报告旁的验证状态', async ({ page }) => {
  let release!: () => void,
    started = false
  const wait = new Promise<void>((done) => (release = done))
  const api = await acceptanceServer(page, {
    connection: connected(),
    reports: [latest, earlier],
    intercept: async (route, suffix) => {
      if (suffix !== path) return false
      if (!started) {
        started = true
        await wait
        await route.fulfill({ json: current })
      } else await route.fulfill({ json: coverage([passed(latest)], latest) })
      return true
    },
  })
  await page.goto(board)
  try {
    await expect.poll(() => started).toBe(true)
    await page.getByRole('group', { name: '历史报告列表' }).getByRole('button').nth(1).click()
    await expect(report(page)).toContainText(earlier.runId)
    await expect(hint(page)).toContainText('1 / 1 条通过')
  } finally {
    release()
  }
  await expect(hint(page)).toContainText('另一轮')
  await expect(hint(page)).not.toContainText('待验收')
  expect(api.writes).toEqual([])
})

test('验收丢失回包，取消后退仍锁定执行，只读核对后再离开', async ({ page }) => {
  const api = await acceptanceServer(page, {
    connection: connected(),
    intercept: async (route, suffix) => {
      if (suffix !== '/acceptance/run') return false
      api.state.reports.unshift(latest)
      await route.abort()
      return true
    },
  })
  await page.goto('/projects/7')
  await button(page, '接入验收').click()
  await button(page, '开始验收').click()
  await button(page, '确认验收').click()
  await expect(page.getByRole('alert')).toContainText('结果尚未确认')
  const messages: string[] = []
  page.once('dialog', async (dialog) => {
    messages.push(dialog.message())
    await dialog.dismiss()
  })
  await page.goBack()
  await expect.poll(() => messages).toHaveLength(1)
  expect(messages[0]).toContain('先回查验收历史')
  await expect(page).toHaveURL(board)
  await expect(button(page, '开始验收')).toBeDisabled()
  await button(page, '回查验收历史').click()
  await expect(report(page)).toContainText(latest.runId)
  await button(page, '我已核对').click()
  await expect(button(page, '开始验收')).toBeEnabled()
  await page.goBack()
  await expect(page.locator('#question')).toBeVisible()
  expect(api.writes).toEqual([{ version: 2 }])
})

test('只从当前生效版本定位确认需求，旧申请和茶饮场景不提供覆盖入口', async ({ page }) => {
  const item = { ...base, ...approved.proposed, version: 3 }
  const api = await changeServer(page, { items: [item], requests: [approved] })
  const url = '/projects/7?view=changes&requestId=35'
  await page.goto(url)
  await button(page, '核对新版覆盖').click()
  await expect(page).toHaveURL(/view=coverage&requirementId=12/)
  item.version = 4
  await page.goBack()
  await expect(page).toHaveURL(url)
  await expect(page.getByText(/当前需求已更新至 v4/)).toBeVisible()
  await expect(button(page, '核对新版覆盖')).toHaveCount(0)
  item.version = 3
  api.rows[0] = project({ scenarioId: 'tea-shop', scenarioRevision: 5 })
  await page.reload()
  await expect(page.locator('.application')).toContainText('本次变更已生成 v3')
  await expect(button(page, '需求覆盖')).toHaveCount(0)
  await expect(button(page, '核对新版覆盖')).toHaveCount(0)
  expect(api.writes).toEqual([])
})

test('多会话访谈回查另一段引文，前进后退不串用草稿或会话', async ({ page }) => {
  const api = await requirementServer(page, {
    messages: new Map([
      ['alpha', history()],
      ['beta', history(4)],
    ]),
  })
  await page.goto('/projects/7?session=beta')
  const input = page.locator('#question')
  await input.fill('第二次访谈的草稿')
  await button(page, '需求管理').click()
  await button(page, '打开来源会话').click()
  await expect(page).toHaveURL(/session=alpha/)
  await expect(input).toHaveValue('')
  await input.fill('原始访谈里的草稿')
  await page.goBack()
  await expect(page).toHaveURL(/session=beta&view=requirements/)
  await expect(page.locator('.analyst')).toContainText('待分析 1 轮')
  await page.goBack()
  await expect(input).toHaveValue('第二次访谈的草稿')
  await expect(page.locator('.transcript article')).toHaveCount(4)
  await page.goForward()
  await expect(button(page, '打开来源会话')).toBeVisible()
  await page.goForward()
  await expect(input).toHaveValue('原始访谈里的草稿')
  await expect(page.locator('.transcript article')).toHaveCount(2)
  expect(api.trials).toHaveLength(0)
  expect(api.writes).toEqual([])
})

test('回查原会话后，空白新会话的草稿仍可后退找回', async ({ page }) => {
  const api = await requirementServer(page)
  await page.goto('/projects/7')
  await button(page, '新会话').click()
  const input = page.locator('#question')
  await input.fill('独立话题的第一句')
  await button(page, '需求管理').click()
  await button(page, '打开来源会话').click()
  await expect(page).toHaveURL(/session=alpha/)
  await expect(input).toHaveValue('')
  await page.goBack()
  await expect(button(page, '打开来源会话')).toBeVisible()
  await page.goBack()
  await expect(input).toHaveValue('独立话题的第一句')
  await expect(page.locator('.transcript article')).toHaveCount(0)
  expect(api.trials).toHaveLength(0)
  expect(api.writes).toEqual([])
})

test('提取中取消后退保留进度，确认离开不让旧面板锁住访谈', async ({ page }) => {
  let release!: () => void
  const pending = new Promise<void>((done) => (release = done))
  const api = await requirementServer(page, {
    through: 0,
    handle: async (route, suffix) => {
      if (suffix !== '/extract') return false
      await pending
      await route.abort()
      return true
    },
  })
  await page.goto('/projects/7?session=alpha')
  await page.locator('#question').fill('准备追问')
  await button(page, '需求管理').click()
  await button(page, '提取需求').click()
  try {
    await expect(button(page, '访谈')).toBeDisabled()
    const prompts: string[] = []
    page.once('dialog', async (d) => {
      prompts.push(d.message())
      await d.dismiss()
    })
    await page.goBack()
    await expect.poll(() => prompts).toHaveLength(1)
    expect(prompts[0]).toContain('需求提取')
    await expect(page).toHaveURL(/view=requirements/)
    await expect(button(page, '访谈')).toBeDisabled()
    page.once('dialog', (d) => d.accept())
    await page.goBack()
    await expect(page.locator('#question')).toHaveValue('准备追问')
    await expect(button(page, '需求管理')).toBeEnabled()
  } finally {
    release()
  }
  expect(api.writes).toEqual([{ sessionId: 'alpha' }])
})
