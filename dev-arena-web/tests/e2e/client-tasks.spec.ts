import { test, expect, type Page } from '@playwright/test'
import { windowDescription } from '../../src/bookingRules'
import { delivered, letter, ready, inspection } from '../client-task-data'
import { connected, planFor, receipt } from '../acceptance-data'
import { acceptanceServer } from './acceptance-api'
import { changeServer, base } from './change-api'
import { history, project, projectServer } from './project-api'

const root = '**/projects/7/client-tasks'
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const mailbox = (page: Page) => page.getByRole('complementary', { name: '王经理来信' })
const dialog = (page: Page) => page.getByRole('dialog', { name: '王经理来信' })

test('没有已确认需求时可直接联系，建会话回包丢失后先刷新再进入，不重复写入', async ({ page }) => {
  const api = await changeServer(page, { items: [], messages: new Map() })
  const sessionId = 'missed-contact'
  let attempts = 0
  await page.route(root, (route) =>
    route.fulfill({ json: [attempts ? { ...letter, sessionId } : letter] }),
  )
  await page.route(root + '/9/conversation', (route) => {
    attempts++
    api.messages.set(sessionId, [])
    api.titles.set(sessionId, '王经理 · 寒假提前订座')
    return route.abort()
  })
  await page.goto('/projects/7')
  await button(page, '查看任务').click()
  await button(page, '拟写变更').click()
  await expect(page.getByRole('dialog')).toContainText('还没有已确认需求')
  await button(page, '联系王经理').click()
  await expect(button(page, '联系王经理')).toBeDisabled()
  await button(page, '刷新任务').click()
  await button(page, '继续沟通').click()
  await expect(page).toHaveURL(/session=missed-contact/)
  await expect(page.getByRole('button', { name: /目前最多可以提前几天预约/ })).toBeVisible()
  expect(attempts).toBe(1)
  expect(api.trials).toHaveLength(0)
})

test('已交付或被其他规则替代的历史来信不再提供写入入口', async ({ page }) => {
  const api = await projectServer(page)
  await page.route(root, (route) =>
    route.fulfill({
      json: [
        {
          ...letter,
          id: 10,
          kind: 'RESTORE',
          title: '恢复常规',
          stage: 'SUPERSEDED',
          baseChangeId: 35,
          fromDays: 10,
          toDays: 7,
          baselineRunId: ready.deliveryRunId,
        },
        delivered,
      ],
    }),
  )
  await page.goto('/projects/7')
  await button(page, '查看记录').click()
  await expect(dialog(page)).toContainText('已被替代')
  await expect(button(page, '联系王经理')).toHaveCount(0)
  await expect(button(page, '拟写变更')).toHaveCount(0)
  await dialog(page)
    .getByRole('button', { name: /寒假提前订座/ })
    .click()
  await expect(dialog(page)).toContainText('已交付于')
  await expect(button(page, '向王经理交付')).toHaveCount(0)
  await expect(dialog(page).getByRole('button', { name: /交付报告/ })).toBeVisible()
  expect(api.writes).toHaveLength(0)
})

test('在验收报告看到主动来信，联系才创建专属会话，不自动发送问题', async ({ page }) => {
  const report = receipt()
  const api = await acceptanceServer(page, { connection: connected(), reports: [report] })
  let contacts = 0
  const sessionId = 'manager-9'
  await page.route(root, (route) =>
    route.fulfill({
      json: [{ ...letter, baselineRunId: report.runId, sessionId: contacts ? sessionId : null }],
    }),
  )
  await page.route(root + '/9/conversation', async (route) => {
    expect(route.request().method()).toBe('POST')
    contacts++
    api.messages.set(sessionId, [])
    api.titles.set(sessionId, '王经理 · 寒假提前订座')
    await route.fulfill({
      json: {
        sessionId,
        projectId: 7,
        title: '王经理 · 寒假提前订座',
        createdAt: letter.createdAt,
        updatedAt: letter.createdAt,
      },
    })
  })
  await page.goto('/projects/7?view=acceptance&runId=' + report.runId)
  await button(page, '查看王经理来信').click()
  await expect(dialog(page)).toContainText(letter.message)
  expect(contacts).toBe(0)
  await button(page, '联系王经理').click()
  await expect(page).toHaveURL(/session=manager-9/)
  await expect(page.locator('#question')).toHaveValue('')
  await page.getByRole('button', { name: /目前最多可以提前几天预约/ }).click()
  await expect(page.locator('#question')).toHaveValue(/之前订好的座位/)
  await button(page, '查看任务').click()
  await button(page, '继续沟通').click()
  await expect(page.locator('#question')).toHaveValue(/之前订好的座位/)
  expect(contacts).toBe(1)
  expect(api.trials).toHaveLength(0)
  expect(api.writes).toHaveLength(0)
})

test('窄屏从来信选择已确认需求，核对固定规则，手填原因和影响后才可提交', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 812 })
  const api = await changeServer(page, {
    items: [{ ...base, title: '预约窗口', kind: 'CONSTRAINT', description: windowDescription(7) }],
  })
  await page.route('**/projects/7/acceptance/plan', (route) => route.fulfill({ json: planFor() }))
  await page.route(root, (route) =>
    route.fulfill({
      json: [
        api.requests.length
          ? { ...letter, stage: 'PENDING', requestStatus: 'PENDING', requestId: 35, requirementId: 12 }
          : letter,
      ],
    }),
  )
  await page.goto('/projects/7')
  await expect(mailbox(page)).toContainText('待沟通')
  await button(page, '查看任务').click()
  await expect(dialog(page)).toContainText('批准前现行规则不变')
  expect(await dialog(page).evaluate((el) => el.scrollWidth <= el.clientWidth + 1)).toBe(true)
  await button(page, '拟写变更').click()
  await page.getByRole('button', { name: /预约窗口/ }).click()
  await expect(page.locator('#proposal-days')).toHaveValue('10')
  await expect(page.locator('#proposal-days')).not.toBeEditable()
  await expect(page.locator('#proposal-description')).toHaveValue(windowDescription(10))
  await expect(page.getByRole('checkbox', { name: '同步调整预约上限' })).toBeDisabled()
  await page.locator('#proposal-reason').fill('寒假有提前规划的需要')
  await expect(button(page, '提交申请')).toBeDisabled()
  await page.locator('#proposal-impact').fill('同步修改两项边界，保留已有预约')
  await button(page, '提交申请').click()
  await expect(page).toHaveURL(/requestId=35/)
  await expect(mailbox(page)).toContainText('待审批')
  expect(api.writes).toHaveLength(1)
  expect(api.writes[0]).toMatchObject({
    requirementId: 12,
    bookingWindowChange: { baseChangeId: 0, fromDays: 7, toDays: 10 },
  })
  expect(api.writes[0]).not.toHaveProperty('clientTaskId')
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
})

test('规则来源已变化时不可套用过期来信，即使天数相同', async ({ page }) => {
  const api = await changeServer(page)
  await page.route(root, (route) => route.fulfill({ json: [letter] }))
  await page.route('**/projects/7/acceptance/plan', (route) =>
    route.fulfill({
      json: {
        ...planFor(),
        bookingWindowRule: {
          maxDaysAhead: 7,
          ruleChangeId: 31,
          requirementId: 12,
          requirementVersion: 3,
        },
      },
    }),
  )
  await page.goto('/projects/7')
  await button(page, '查看任务').click()
  await button(page, '拟写变更').click()
  await page.locator('.choice').click()
  await expect(page.getByText(/这封来信的方案已失效/)).toBeVisible()
  await page.locator('#proposal-reason').fill('假期')
  await page.locator('#proposal-impact').fill('复测')
  await expect(button(page, '提交申请')).toBeDisabled()
  expect(api.writes).toHaveLength(0)
})

test('交付时最新报告变化需刷新后再确认，成功后保留回执并列出下一封', async ({ page }) => {
  await projectServer(page)
  const sent: unknown[] = []
  const replacement = '9983ab1b-7f10-4584-8e62-9f5ed5dc6cee'
  const next = {
    ...letter,
    id: 12,
    baseChangeId: 35,
    fromDays: 10,
    toDays: 7,
    kind: 'RESTORE',
    title: '假期结束，恢复常规预约',
    baselineRunId: replacement,
  }
  const saved = {
    ...delivered,
    deliveryRunId: replacement,
    lastDelivery: inspection(true, 1, replacement),
  }
  await page.route(root, (route) =>
    route.fulfill({
      json:
        sent.length === 2
          ? [next, saved]
          : [sent.length ? { ...ready, deliveryRunId: replacement } : ready],
    }),
  )
  await page.route(root + '/9/deliver', async (route) => {
    sent.push(route.request().postDataJSON())
    if (sent.length === 1)
      return route.fulfill({
        status: 409,
        json: { code: 'CLIENT_TASK_CHANGED', message: '任务或验收依据已变化' },
      })
    await route.fulfill({ json: saved })
  })
  await page.goto('/projects/7')
  await button(page, '查看任务').click()
  await button(page, '向王经理交付').click()
  await expect(dialog(page)).toContainText('请刷新任务')
  await expect(button(page, '向王经理交付')).toBeDisabled()
  await button(page, '刷新任务').click()
  await expect(dialog(page)).toContainText(replacement.slice(0, 8))
  await button(page, '向王经理交付').click()
  await expect(dialog(page)).toContainText('已交付于')
  await expect(mailbox(page)).toContainText(next.title)
  await dialog(page)
    .getByRole('button', { name: /假期结束/ })
    .click()
  await expect(dialog(page)).toContainText('10 天 → 7 天')
  expect(sent).toEqual([{ runId: ready.deliveryRunId }, { runId: replacement }])
})

test('只读项目能查历史，跨项目和两封同时进行的异常数据均不可操作', async ({ page }) => {
  const api = await projectServer(page, {
    rows: [project({ status: 'ARCHIVED' })],
    messages: new Map([['alpha', history()]]),
  })
  let calls = 0
  await page.route(root, (route) => {
    calls++
    return route.fulfill({
      json:
        calls === 1
          ? [{ ...ready, projectId: 8 }]
          : calls === 2
            ? [{ ...letter, id: 10 }, ready]
            : [ready],
    })
  })
  await page.goto('/projects/7')
  await button(page, '刷新来信').click()
  await expect.poll(() => calls).toBe(2)
  await button(page, '刷新来信').click()
  await button(page, '查看任务').click()
  await expect(dialog(page)).toContainText('本项目当前只读')
  await expect(button(page, '向王经理交付')).toHaveCount(0)
  await expect(button(page, '联系王经理')).toHaveCount(0)
  await expect(button(page, '来信前的验收')).toBeEnabled()
  expect(api.writes).toHaveLength(0)
})
