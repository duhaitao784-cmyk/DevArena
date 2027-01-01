import { test, expect, type Page } from '@playwright/test'
import { project, projectServer } from './project-api'
import { ready, delivered, inspection } from '../client-task-data'

const root = '**/projects/7/client-tasks'
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const dialog = (page: Page) => page.getByRole('dialog', { name: '王经理来信' })
const check = (page: Page) => page.getByRole('region', { name: '甲方交付回执' })
const failed = { ...ready, stage: 'REWORK', deliveryRunId: null, lastDelivery: inspection(false) }

test('仅显式勾选时发送 LIVE，返工展示失败依据和复测入口，下载不会重发', async ({ page }) => {
  await projectServer(page)
  const writes: unknown[] = []
  const result = {
    ...failed,
    lastDelivery: {
      ...failed.lastDelivery,
      feedback: {
        ...failed.lastDelivery.feedback,
        source: 'FALLBACK',
        provider: 'openai',
        executionId: '04809259-bf71-4ac3-81da-7c76b82bad21',
      },
    },
  }
  await page.route(root, (r) => r.fulfill({ json: [writes.length ? result : ready] }))
  await page.route(root + '/9/deliver', (r) => {
    writes.push(r.request().postDataJSON())
    return r.fulfill({ json: result })
  })
  await page.goto('/projects/7')
  await button(page, '查看任务').click()
  await expect(dialog(page)).toContainText('本次将创建并清理测试预约')
  const consent = page.getByRole('checkbox', { name: /真实模型补充/ })
  await expect(consent).not.toBeChecked()
  await consent.check()
  await expect(dialog(page)).toContainText('最多调用一次')
  await button(page, '向王经理交付').click()
  await expect(check(page)).toContainText('需要返工')
  await expect(check(page)).toContainText('已回退到本地反馈')
  await expect(check(page)).toContainText('第 10 天能查到空位')
  await expect(check(page)).toContainText('OUTSIDE_BOOKING_WINDOW')
  await expect(button(page, '前往复测')).toBeVisible()
  await expect(button(page, '向王经理交付')).toHaveCount(0)
  await check(page).locator('summary').click()
  await expect(check(page).getByRole('listitem')).toHaveCount(6)
  const [file] = await Promise.all([page.waitForEvent('download'), button(page, '下载回执').click()])
  expect(file.suggestedFilename()).toBe('delivery-9-1.json')
  expect(writes).toEqual([{ runId: ready.deliveryRunId, mode: 'LIVE' }])
})

test('窄屏用新报告再次交付，可以回看前次证据并返回本次通过回执', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 750 })
  await projectServer(page)
  const id = '26f7d094-0e1c-4c62-ac60-fbada54e8fee'
  const retry = { ...ready, deliveryRunId: id, lastDelivery: failed.lastDelivery }
  const success = { ...delivered, deliveryRunId: id, lastDelivery: inspection(true, 2, id) }
  const writes: unknown[] = []
  await page.route(root, (r) => r.fulfill({ json: [writes.length ? success : retry] }))
  await page.route(root + '/9/deliver', (r) => {
    writes.push(r.request().postDataJSON())
    return r.fulfill({ json: success })
  })
  await page.route(root + '/9/deliveries?*', (r) => {
    expect(new URL(r.request().url()).searchParams.get('before')).toBe('2')
    return r.fulfill({ json: [failed.lastDelivery] })
  })
  await page.goto('/projects/7')
  await button(page, '查看任务').click()
  await expect(check(page)).toContainText('需要返工')
  await button(page, '再次向王经理交付').click()
  await expect(check(page)).toContainText('第 2 次交付')
  await expect(check(page)).toContainText('王经理 · 验收通过')
  await expect(check(page)).toContainText('清理已确认')
  await expect(button(page, '再次向王经理交付')).toHaveCount(0)
  await button(page, '上一次').click()
  await expect(check(page)).toContainText('第 1 次交付')
  await expect(check(page)).toContainText('最后一天订座')
  const refresh = page.waitForResponse((r) => r.url().endsWith('/projects/7/client-tasks'))
  await button(page, '刷新进度').click()
  await refresh
  await expect(check(page)).toContainText('第 1 次交付')
  await check(page).locator('summary').click()
  expect(
    await dialog(page).evaluate(
      (el) =>
        el.scrollWidth <= el.clientWidth + 1 && el.getBoundingClientRect().bottom <= innerHeight + 1,
    ),
  ).toBe(true)
  await button(page, '下一次').click()
  await expect(check(page)).toContainText('第 2 次交付')
  expect(writes).toEqual([{ runId: id }])
})

test('交付回包丢失时手动刷新读取进行中的记录，轮询只发 GET', async ({ page }) => {
  await projectServer(page)
  const inFlight = {
    ...ready,
    stage: 'REVIEWING',
    deliveryRunId: null,
    lastDelivery: {
      ...inspection(),
      status: 'REVIEWING',
      completedAt: null,
      inspection: null,
      feedback: null,
    },
  }
  let sent = 0
  let checks = 0
  await page.route(root, (r) =>
    r.fulfill({ json: [!sent ? ready : ++checks === 1 ? inFlight : failed] }),
  )
  await page.route(root + '/9/deliver', (r) => {
    sent++
    return r.abort()
  })
  await page.goto('/projects/7')
  await button(page, '查看任务').click()
  await button(page, '向王经理交付').click()
  await expect(button(page, '向王经理交付')).toBeDisabled()
  await button(page, '刷新任务').click()
  await expect(check(page)).toContainText('正在试订')
  await expect(check(page)).toContainText('需要返工', { timeout: 8000 })
  expect(sent).toBe(1)
})

test('保存结果未知时保留可下载的清理副本，关闭再打开不能把副本当成交付成功', async ({ page }) => {
  await projectServer(page)
  const receipt = inspection()
  let sent = 0
  let confirmed = false
  await page.route(root, (r) =>
    r.fulfill({ json: [confirmed ? { ...delivered, lastDelivery: receipt } : ready] }),
  )
  await page.route(root + '/9/deliver', (r) => {
    sent++
    return r.fulfill({
      status: 503,
      json: { code: 'DELIVERY_SAVE_FAILED', message: '无法确认交付已保存', receipt },
    })
  })
  await page.goto('/projects/7')
  await button(page, '查看任务').click()
  await button(page, '向王经理交付').click()
  await expect(check(page)).toContainText('未确认保存')
  await expect(check(page)).toContainText('清理已确认')
  await expect(check(page)).not.toContainText('验收通过')
  await page.keyboard.press('Escape')
  await expect(dialog(page)).toHaveCount(0)
  await button(page, '查看任务').click()
  await expect(button(page, '向王经理交付')).toBeDisabled()
  const [file] = await Promise.all([page.waitForEvent('download'), button(page, '下载回执').click()])
  expect(file.suggestedFilename()).toBe('delivery-9-1-unconfirmed.json')
  confirmed = true
  await button(page, '刷新进度').click()
  await expect(check(page)).toContainText('王经理 · 验收通过')
  await expect(check(page)).not.toContainText('未确认保存')
  expect(sent).toBe(1)
})

test('归档后可以核对中断的请求编号，无法执行新交付', async ({ page }) => {
  await projectServer(page, { rows: [project({ status: 'ARCHIVED' })] })
  const item = inspection(false)
  const blocked = {
    ...failed,
    stage: 'BLOCKED',
    lastDelivery: {
      ...item,
      status: 'BLOCKED',
      inspection: null,
      feedback: {
        ...item.feedback,
        focus: 'INTERRUPTED',
        message: '本轮试订中断',
        nextStep: '请核对测试预约。',
      },
    },
  }
  await page.route(root, (r) => r.fulfill({ json: [blocked] }))
  await page.goto('/projects/7')
  await button(page, '查看任务').click()
  await expect(check(page)).toContainText('client-' + ready.deliveryRunId + '-last')
  await expect(check(page)).toContainText('client-' + ready.deliveryRunId + '-outside')
  await expect(button(page, '前往复测')).toHaveCount(0)
  await expect(button(page, '再次向王经理交付')).toHaveCount(0)
})
