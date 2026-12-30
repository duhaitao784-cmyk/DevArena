import { readFile } from 'node:fs/promises'
import { test, expect } from '@playwright/test'
import { chooseOption } from './chooseOption'

test('离线回归报告中，场景和操作菜单可以与未通过筛选组合使用', async ({ page, context }) => {
  const template = await readFile(
    new URL('../../../dev-arena-server/src/test/resources/evaluation-report.html', import.meta.url),
    'utf8',
  )
  const row = {
    scenarioId: 'study-room',
    operation: 'CHAT',
    passed: true,
    tools: [],
    checks: [],
    limits: {},
  }
  const results = [
    { ...row, title: '自习室问答' },
    { ...row, title: '茶饮店问答', scenarioId: 'tea-shop' },
    { ...row, title: '项目评审失败', operation: 'REVIEW_PROJECT', passed: false },
  ]
  await context.setOffline(true)
  await page.setViewportSize({ width: 320, height: 560 })
  await page.setContent(template.replace('{{report}}', JSON.stringify({ results })))
  const scenario = page.getByRole('combobox', { name: '筛选场景' })
  const operation = page.getByRole('combobox', { name: '筛选操作' })
  const count = page.locator('#count')
  await expect(count).toHaveText('显示 3 条')
  await chooseOption(scenario, '自习室')
  await expect(count).toHaveText('显示 2 条')
  await operation.press('Enter')
  const menu = page.getByRole('listbox')
  await expect(menu).toBeInViewport({ ratio: 1 })
  await operation.press('End')
  await operation.press('Escape')
  await expect(menu).toBeHidden()
  await expect(operation).toHaveText('全部操作')
  await operation.press('ArrowDown')
  await operation.press('ArrowDown')
  await operation.press('Enter')
  await expect(page.locator('details:visible')).toContainText('自习室问答')
  await page.getByRole('checkbox').check()
  await expect(count).toHaveText('没有符合条件的用例')
  await chooseOption(operation, '全部操作')
  await expect(page.locator('details:visible')).toContainText('项目评审失败')
})
