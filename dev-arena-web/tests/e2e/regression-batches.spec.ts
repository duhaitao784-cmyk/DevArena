import { readFile } from 'node:fs/promises'
import { expect, test, type Page } from '@playwright/test'
import { advice, fixed } from '../delivery-performance-data'
import { reportPage, savedReport } from '../project-feedback-data'
import { reports } from '../report-comparison-data'
import { batchServer, batchesPath } from './regression-batch-api'

const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const dialog = (page: Page) => page.getByRole('dialog', { name: '回归练习' })
const receipt = (page: Page) => dialog(page).getByRole('region', { name: '批次回执' })
const comparison = (page: Page) => dialog(page).getByRole('region', { name: '批次对比' })
const list = (page: Page) => dialog(page).getByRole('region', { name: '回归清单' })
const last = { taskId: 9, check: 'LAST_CREATE', failedAttempt: 1, attempts: 0 }
const query = { taskId: 8, check: 'LAST_QUERY', failedAttempt: 2, attempts: 0 }
const prior = { taskId: 8, check: 'OLD_ORDER', failedAttempt: 2, attempts: 0 }
const id = expect.stringMatching(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/)

async function openChecklist(page: Page) {
  await page.goto('/projects/7?view=review')
  await button(page, '项目错题本').click()
  await button(page, '回归清单').click()
  await expect(list(page)).toBeVisible()
}

async function runSelected(page: Page) {
  await button(page, '批量复测').click()
  await button(page, '确认批量复测').click()
}

async function history(page: Page, batchId: string) {
  const entries = dialog(page).getByRole('region', { name: '批次历史' })
  await entries.getByRole('button', { name: new RegExp(batchId) }).click()
  await expect(receipt(page)).toContainText(batchId)
}

test('从旧评审的风险快照打开当前清单，扩展后的题目不回写原报告', async ({ page }) => {
  const { writes } = await batchServer(page)
  const original = savedReport()
  const delivery = {
    ...advice(false),
    practice: {
      taskId: 9,
      check: 'LAST_CREATE',
      state: 'PENDING',
      action: '核对最后一天订座。',
      verify: '首次订座通过。',
    },
    regression: {
      total: 1,
      verified: 0,
      failed: 0,
      blocked: 0,
      pending: 1,
      stale: 0,
      repeated: 0,
      cleanupReviews: 0,
      advice: '评审时有一项待验证。',
    },
  }
  const report = { ...original, feedback: { ...original.feedback, delivery } }
  await page.route('**' + reports + '*', (route) => route.fulfill({ json: reportPage([report]) }))
  await page.route('**' + reports + '/' + report.reportId, (route) => route.fulfill({ json: report }))
  await page.goto('/projects/7?view=review&feedback=1&reportId=' + report.reportId)
  const snapshot = page.getByRole('region', { name: '评审时的回归清单' })
  await expect(snapshot).toContainText('待验证 1 项')
  await button(page, '查看回归清单').click()
  await expect(list(page)).toContainText('待验证 3 项')
  await page.keyboard.press('Escape')
  await expect(dialog(page)).toHaveCount(0)
  await expect(snapshot).toContainText(delivery.regression.advice)
  expect(writes).toEqual([])
})

test('窄屏清单先选两题，再按新连接全选，逐项核对结果和跨批次变化', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 800 })
  const { writes, batches, version } = await batchServer(page)
  await openChecklist(page)
  await expect(list(page)).toContainText('待验证 3 项')
  await button(page, '清空选择').click()
  await expect(button(page, '批量复测')).toBeDisabled()
  await list(page)
    .getByRole('checkbox', { name: /最后一天查空位/ })
    .check()
  await list(page)
    .getByRole('checkbox', { name: /最后一天订座/ })
    .check()
  await expect(list(page).getByRole('checkbox', { name: /旧单回查与重放/ })).not.toBeChecked()
  await button(page, '批量复测').click()
  await button(page, '取消批量复测').click()
  expect(writes).toEqual([])
  await runSelected(page)
  await expect(receipt(page)).toContainText('已完成')
  await expect(receipt(page)).toContainText('通过 1 项')
  await expect(receipt(page)).toContainText('失败 1 项')
  expect(writes).toEqual([
    { batchId: id, integrationVersion: 3, ruleChangeId: 35, items: [query, last] },
  ])
  const first = batches[0]!
  await receipt(page).locator('summary').filter({ hasText: '最后一天订座' }).click()
  const proof = receipt(page).getByRole('region', { name: '练习回执' })
  await expect(proof).toContainText(first.items[1]!.runId)
  await expect(proof).toContainText('OUTSIDE_BOOKING_WINDOW')
  await expect(receipt(page)).not.toContainText('旧单回查与重放')
  expect(await dialog(page).evaluate((el) => el.scrollWidth <= el.clientWidth + 1)).toBe(true)
  version.integrationVersion++
  version.applicationVersion = '0.3.0-q10-c10'
  await openChecklist(page)
  await expect(list(page)).toContainText('旧结论 2 项')
  await button(page, '全选').click()
  await runSelected(page)
  await expect(receipt(page)).toContainText('通过 3 项')
  expect(writes[1]).toEqual({
    batchId: id,
    integrationVersion: 4,
    ruleChangeId: 35,
    items: [{ ...last, attempts: 1 }, { ...query, attempts: 1 }, prior],
  })
  expect(writes[1]!.batchId).not.toBe(writes[0]!.batchId)
  await button(page, '对比上次批次').click()
  await expect(comparison(page)).toContainText('失败 → 通过')
  await expect(comparison(page)).toContainText('通过 → 通过')
  await button(page, '批次历史').click()
  await history(page, first.batchId)
  await expect(receipt(page)).toContainText('失败 1 项')
  expect(writes).toHaveLength(2)
})

test('清理待核实会暂停批次，余题跳过，来信显示风险且交付仍使用原全量报告', async ({ page }) => {
  const { batches, writes } = await batchServer(page, 'paused')
  await page.goto('/projects/7')
  await button(page, '查看任务').click()
  const letter = page.getByRole('dialog', { name: '王经理来信' })
  await expect(letter).toContainText('待验证 3 项')
  await button(page, '回归清单').click()
  await button(page, '全选').click()
  await runSelected(page)
  await expect(receipt(page)).toContainText('已暂停')
  await expect(receipt(page)).toContainText('阻塞 1 项')
  await expect(receipt(page)).toContainText('跳过 2 项')
  const cleanup = receipt(page).getByRole('region', { name: '练习清理回执' })
  await expect(cleanup).toBeVisible()
  await expect(cleanup).toContainText('practice-' + batches[0]!.items[0]!.runId + '-last')
  await expect(cleanup).toContainText('清理待复核')
  await page.keyboard.press('Escape')
  await expect(dialog(page)).toHaveCount(0)
  await expect(letter).toContainText('清理待核实 1 项')
  await expect(letter).toContainText('先核对遗留试订。')
  await expect(letter).toContainText('待验证 2 项')
  await button(page, '回归清单').click()
  await button(page, '全选').click()
  await button(page, '批量复测').click()
  await expect(button(page, '确认批量复测')).toBeDisabled()
  await dialog(page)
    .getByRole('checkbox', { name: /我已核对上次试订和清理结果/ })
    .check()
  await expect(button(page, '确认批量复测')).toBeEnabled()
  await button(page, '取消批量复测').click()
  await page.keyboard.press('Escape')
  await expect(dialog(page)).toHaveCount(0)
  expect(writes).toHaveLength(1)
  await button(page, '再次向王经理交付').click()
  await expect(letter).toContainText('第 2 次交付')
  expect(writes.slice(1)).toEqual([{ runId: fixed.runId }])
})

test('归档项目只读翻页回看历史，审批规则变化时提示结果不可直接比较', async ({ page }) => {
  const { batches, writes, urls } = await batchServer(page, 'archived')
  await openChecklist(page)
  await expect(list(page)).toContainText('反复失败 1 项')
  await button(page, '批次历史').click()
  await history(page, batches[0]!.batchId)
  await button(page, '对比上次批次').click()
  await expect(comparison(page)).toContainText('规则已变化，不可直接比较')
  await expect(comparison(page)).toContainText('预约上限 7 → 10 天')
  await button(page, '较早批次').click()
  await history(page, batches.at(-1)!.batchId)
  await expect(receipt(page)).toContainText('第 1 批')
  expect(
    urls.filter((url) => url.pathname === batchesPath).map((url) => url.searchParams.get('before')),
  ).toEqual([null, '2'])
  await expect(button(page, '批量复测')).toHaveCount(0)
  expect(writes).toEqual([])
})

test('重进项目时按已有批次编号轮询，完成之前禁止重复执行，未开始的题不算失败', async ({ page }) => {
  const { batches, writes, urls } = await batchServer(page, 'active')
  await page.goto('/projects/7?view=review')
  await button(page, '项目错题本').click()
  await expect(button(page, '执行专项复测')).toBeDisabled()
  await button(page, '回归清单').click()
  await expect(receipt(page)).toContainText('未开始 2 项')
  await expect(button(page, '批量复测')).toHaveCount(0)
  await expect(receipt(page)).toContainText('已完成', { timeout: 8000 })
  await expect(list(page)).toContainText('已验证 2 项')
  await expect(receipt(page)).toContainText('失败 1 项')
  const path = batchesPath + '/' + batches[0]!.batchId
  expect(urls.filter((url) => url.pathname === path)).toHaveLength(2)
  expect(writes).toEqual([])
})

for (const mode of ['offline', 'unsaved', 'mismatch'] as const) {
  const fault = { offline: '断线', unsaved: '保存状态未知', mismatch: '回执项目不符' }[mode]
  test('批量复测' + fault + '时按原编号回查，不自动补跑', async ({ page }) => {
    const { batches, writes } = await batchServer(page, mode)
    await openChecklist(page)
    await button(page, '全选').click()
    await runSelected(page)
    await expect(button(page, '回查批次记录')).toBeVisible()
    const stored = batches[0]!
    if (mode === 'unsaved') {
      await expect(dialog(page)).toContainText('未确认保存')
      const [download] = await Promise.all([
        page.waitForEvent('download'),
        button(page, '下载批次回执').click(),
      ])
      expect(download.suggestedFilename()).toBe(
        'regression-batch-' + stored.batchId + '-unconfirmed.json',
      )
      const copy = JSON.parse(await readFile(await download.path(), 'utf8'))
      expect(copy.batchId).toBe(stored.batchId)
      expect(copy.items[0].run.runId).toBe(stored.items[0]!.runId)
    } else await expect(receipt(page)).toHaveCount(0)
    await Promise.all([
      page.waitForResponse(
        (r) => r.request().method() === 'GET' && r.url().endsWith(batchesPath + '/' + stored.batchId),
      ),
      button(page, '回查批次记录').click(),
    ])
    await expect(receipt(page)).toContainText(stored.batchId)
    await expect(dialog(page)).not.toContainText('未确认保存')
    await expect(list(page)).toContainText('已验证 2 项')
    expect(writes).toHaveLength(1)
  })
}
