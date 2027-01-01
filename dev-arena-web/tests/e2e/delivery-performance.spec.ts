import { readFile } from 'node:fs/promises'
import { expect, test, type Page } from '@playwright/test'
import { projectServer } from './project-api'
import { room } from '../acceptance-data'
import {
  advice,
  closed,
  events,
  failed,
  fixed,
  mail,
  performance as stats,
  withDelivery,
} from '../delivery-performance-data'
import { base } from '../project-review-data'
import { reportPage, savedReport } from '../project-feedback-data'
import { formal, pairOf, reports } from '../report-comparison-data'

const review = '/projects/7?view=review'
const btn = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const performance = (page: Page) => page.getByRole('region', { name: '甲方交付表现' })
const modal = (page: Page) => page.getByRole('dialog', { name: '核对交付回执' })
async function setup(page: Page, state: 'done' | 'mismatch' | 'pending' | 'ready' = 'done') {
  const first = savedReport()
  const record = { ...first, feedback: { ...first.feedback, delivery: advice() } }
  const { result } = formal()
  const writes: string[] = []
  page.on('request', (req) => {
    if (req.url().includes('/api/v1/') && req.method() !== 'GET') writes.push(req.url())
  })
  await projectServer(page, {
    rows: [room],
    intercept: async (route, url) => {
      const path = url.pathname
      const send = async (json: unknown) => {
        await route.fulfill({ json })
        return true
      }
      if (path === base + '/client-tasks') return send([closed])
      if (path === base + '/client-tasks/9/deliveries/1')
        return send(state === 'mismatch' ? fixed : failed)
      if (path === base + '/client-tasks/9/deliveries/2') return send(fixed)
      if (path === base + '/review') {
        if (state !== 'ready') return send(withDelivery())
        const delivery = stats(false)
        Object.assign(delivery.tasks[0]!, { stage: 'READY', deliveryRunId: fixed.runId })
        return send({ ...withDelivery(), delivery })
      }
      if (path === base + '/review/events') {
        const filter = url.searchParams.get('type')
        return send({
          projectId: 7,
          events: [mail, ...events]
            .filter((e) => !filter || e.type === filter)
            .map((e) => (state === 'pending' && e === events[0] ? { ...e, status: 'REVIEWING' } : e)),
          nextAfter: null,
        })
      }
      if (path === reports) return send(reportPage([record]))
      if (path === reports + '/' + record.reportId) return send(record)
      if (path === reports + '/compare')
        return send({
          ...result,
          from: { ...result.from, delivery: advice(false) },
          to: { ...result.to, delivery: advice() },
        })
      return false
    },
  })
  return { writes, record, result }
}

test('项目概览直接核对同一项的失败与修复回执，回看不重做试订', async ({ page }) => {
  const { writes } = await setup(page)
  await page.goto(review)
  await expect(performance(page)).toContainText('最终通过率100%')
  await expect(performance(page)).toContainText('首次通过率0%')
  await btn(page, '第 1 次未通过').click()
  await expect(modal(page)).toContainText('OUTSIDE_BOOKING_WINDOW')
  await page.keyboard.press('Escape')
  await expect(modal(page)).toHaveCount(0)
  await btn(page, '第 2 次已通过').click()
  await expect(modal(page)).toContainText('王经理 · 验收通过')
  await expect(btn(page, '上一次')).toHaveCount(0)
  await page.keyboard.press('Escape')
  await expect(modal(page)).toHaveCount(0)
  await btn(page, '查看来信当前进度').click()
  await expect(page.getByRole('dialog', { name: '王经理来信' })).toContainText('第 2 次交付')
  expect(writes).toEqual([])
})

test('按来信、交付筛选时间线，第一次回执与当前已通过记录分开查看', async ({ page }) => {
  const { writes } = await setup(page)
  await page.goto(review)
  await btn(page, '来信记录').click()
  const detail = page.getByRole('region', { name: '事件详情' })
  await expect(detail).toContainText(closed.message)
  await page.goBack()
  await btn(page, '交付时间线').click()
  await expect(detail).toContainText('OUTSIDE_BOOKING_WINDOW')
  await page
    .getByRole('region', { name: '事件列表' })
    .getByRole('button', { name: /第 2 次交付/ })
    .click()
  await expect(detail).toContainText('王经理 · 验收通过')
  expect(writes).toEqual([])
})

test('复测通过后能核对待交付报告，原返工仍待甲方确认', async ({ page }) => {
  const { writes } = await setup(page, 'ready')
  await page.goto(review)
  await expect(performance(page)).toContainText('尚无通过证据')
  await expect(btn(page, '核对待交付报告')).toBeVisible()
  await btn(page, '第 1 次未通过').click()
  await expect(modal(page)).toContainText('OUTSIDE_BOOKING_WINDOW')
  expect(writes).toEqual([])
})

test('时间线加载时正在验收，点开同一次已完成的回执可核对最新结论', async ({ page }) => {
  const { writes } = await setup(page, 'pending')
  await page.goto(review)
  await btn(page, '交付时间线').click()
  const detail = page.getByRole('region', { name: '事件详情' })
  await expect(detail).toContainText('加载时间线时还在验收')
  await expect(detail).toContainText('OUTSIDE_BOOKING_WINDOW')
  await expect(detail).not.toContainText('无法读取原记录')
  expect(writes).toEqual([])
})

test('服务端给出其他轮次的证据时不展示，也不自动重试', async ({ page }) => {
  const { writes } = await setup(page, 'mismatch')
  await page.goto(review)
  await btn(page, '第 1 次未通过').click()
  await expect(modal(page)).toContainText('无法核对原回执')
  await expect(modal(page)).not.toContainText('王经理 · 验收通过')
  expect(writes).toEqual([])
})

test('窄屏评审快照、下载和对比保留两次交付证据', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 800 })
  const { writes, record, result } = await setup(page)
  await page.goto(review + '&feedback=1&reportId=' + record.reportId)
  const coaching = page.getByRole('region', { name: '交付练习建议' })
  await expect(coaching).toContainText('把返工项补成回归测试')
  await expect(coaching).toContainText('哪一条回归测试能在交付前发现同类问题？')
  await coaching.getByText(closed.title, { exact: true }).click()
  await btn(page, '第 2 次已通过').click()
  await expect(modal(page)).toContainText('清理已确认')
  await page.keyboard.press('Escape')
  await expect(modal(page)).toHaveCount(0)
  const [file] = await Promise.all([page.waitForEvent('download'), btn(page, '下载报告 · JSON').click()])
  expect(JSON.parse(await readFile(await file.path(), 'utf8')).feedback.delivery).toEqual(
    record.feedback.delivery,
  )
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
  await page.goto(review + '&compare=1&' + new URLSearchParams(pairOf(result)))
  const pair = page.getByRole('region', { name: '交付表现对比' })
  await expect(pair).toContainText('复现并修复返工项')
  await expect(pair).toContainText('把返工项补成回归测试')
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
  expect(writes).toEqual([])
})
