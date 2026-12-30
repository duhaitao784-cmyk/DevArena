import { test, expect, type Page } from '@playwright/test'
import { coverageServer } from './coverage-api'
import { assigned, booking, coverage, mapping, passed, preference, suggestion } from '../coverage-data'
import { receipt, failed, needsReview, room, suite, planFor } from '../acceptance-data'
import { draft } from './requirement-api'

const board = '/projects/7?view=coverage'
const run = receipt()
const snapshot = board + '&runId=' + run.runId
const resource = '/requirements/12/acceptance-cases'
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const checkbox = (page: Page, name: string) => page.getByRole('checkbox', { name, exact: true })
const detail = (page: Page) => page.getByRole('article', { name: '需求覆盖详情' })
const ratio = (page: Page) => page.locator('.ratio b')
const modal = (page: Page) => page.getByRole('dialog', { name: '关联验收用例' })
const choices = (page: Page) => modal(page).getByRole('checkbox')
async function select(page: Page) {
  await button(page, '关联用例').click()
  await button(page, '选中推荐').click()
}
async function save(page: Page) {
  await select(page)
  await button(page, '保存关联').click()
}
test('连续后退只显示一次确认，取消后保留用例选择，再次确认后才能离开', async ({ page }) => {
  const api = await coverageServer(page)
  await page.goto('/projects/7')
  await button(page, '需求管理').click()
  await button(page, '需求覆盖').click()
  await button(page, '关联用例').click()
  const choice = checkbox(page, '顾客 A 预约')
  await choice.check()
  const warning = page.getByRole('dialog', { name: '离开用例编辑？' })
  await page.goBack()
  await expect(warning).toContainText('还未保存')
  await page.goBack()
  await expect(warning).toHaveCount(1)
  await expect(button(page, '继续编辑')).toBeFocused()
  await page.keyboard.press('Escape')
  await expect(page).toHaveURL(/view=coverage/)
  await expect(warning).toBeHidden()
  await expect(modal(page)).toBeVisible()
  await expect(choice).toBeChecked()
  await expect(choice).toBeFocused()
  await expect(button(page, '保存关联')).toBeEnabled()
  await page.goBack()
  await button(page, '仍然离开').click()
  await expect(page).toHaveURL(/view=requirements/)
  await expect(page.getByRole('dialog')).toHaveCount(0)
  expect(api.writes).toEqual([])
})

test('从已确认需求核对推荐，搜索和预览不写入，只提交三个版本和套件顺序的编号', async ({ page }) => {
  const api = await coverageServer(page)
  await page.goto('/projects/7?view=requirements&requirementId=12')
  await button(page, '查看需求覆盖').click()
  await expect(page).toHaveTitle(/需求覆盖/)
  await expect(page).toHaveURL(/view=coverage.*requirementId=12/)
  await expect(ratio(page)).toHaveText('0%')
  await button(page, '关联用例').click()
  await expect(checkbox(page, '顾客 A 预约')).not.toBeChecked()
  await expect(button(page, '保存关联')).toBeDisabled()
  const field = page.getByRole('searchbox', { name: '搜索验收用例' })
  await field.fill('overlap')
  await expect(choices(page)).toHaveCount(1)
  await checkbox(page, '顾客 B 抢座').check()
  await button(page, '选中推荐').click()
  await button(page, '只看已选').click()
  await expect(choices(page)).toHaveCount(2)
  await expect(checkbox(page, '顾客 A 预约')).toBeChecked()
  expect(api.writes).toHaveLength(0)
  await button(page, '保存关联').click()
  await expect(ratio(page)).toHaveText('50%')
  await expect(detail(page)).toContainText('等待首次验收')
  await expect(detail(page)).toContainText('部分重叠返回 409')
  await expect(button(page, '待验收 1')).toBeVisible()
  await button(page, '编辑关联').click()
  await checkbox(page, '顾客 A 预约').uncheck()
  await checkbox(page, '顾客 A 预约').check()
  await expect(button(page, '保存关联')).toBeDisabled()
  await button(page, '取消').click()
  expect(api.writes).toEqual([
    { mappingVersion: 0, requirementVersion: 2, suiteVersion: suite.suiteVersion, caseIds: suggestion },
  ])
  await button(page, '需求详情').click()
  await expect(page.getByRole('article', { name: '需求详情' })).toContainText('座位冲突')
})
test('筛选不改变覆盖率，偏好可以手动关联，保留访谈草稿', async ({ page }) => {
  const api = await coverageServer(page, { current: [passed(), preference], run })
  await page.goto('/projects/7')
  await page.locator('#question').fill('待发送的采访')
  await button(page, '需求覆盖').click()
  await expect(ratio(page)).toHaveText('50%')
  await button(page, '未覆盖 1').click()
  await expect(detail(page)).toContainText('可协商偏好')
  await expect(page.locator('.entry')).toHaveCount(1)
  const field = page.getByRole('searchbox', { name: '搜索已确认需求' })
  await field.fill('req-012')
  await expect(button(page, '清除筛选')).toBeVisible()
  await button(page, '清除筛选').click()
  await field.fill('通知时间')
  await expect(ratio(page)).toHaveText('50%')
  await button(page, '关联用例').click()
  await expect(modal(page)).toContainText('暂无推荐')
  await expect(button(page, '选中推荐')).toHaveCount(0)
  await checkbox(page, '核对空位恢复').check()
  await button(page, '保存关联').click()
  await expect(ratio(page)).toHaveText('100%')
  await expect(detail(page)).toContainText('用例关联已变化')
  await expect(detail(page)).toContainText('REQ-014')
  await expect(field).toHaveValue('')
  expect(api.writes).toEqual([
    { mappingVersion: 0, requirementVersion: 2, suiteVersion: suite.suiteVersion, caseIds: ['RELEASE'] },
  ])
  await button(page, '访谈').click()
  await expect(page.locator('#question')).toHaveValue('待发送的采访')
})
test('清空需要明确确认，当前统计归零，原验收快照与当时版本仍可访问', async ({ page }) => {
  const api = await coverageServer(page, {
    current: [passed(), preference],
    snapshot: [passed(), preference],
    run,
  })
  await page.goto(board)
  await button(page, '编辑关联').click()
  await button(page, '清空选择').click()
  await expect(modal(page)).toContainText('历史快照不受影响')
  expect(api.writes).toHaveLength(0)
  await button(page, '确认清空关联').click()
  await expect(ratio(page)).toHaveText('0%')
  await expect(detail(page)).toContainText('未覆盖')
  await button(page, '查看本轮快照').click()
  await expect(page).toHaveURL(new RegExp('runId=' + run.runId))
  await expect(ratio(page)).toHaveText('50%')
  await expect(detail(page)).toContainText('当时约定')
  await expect(detail(page)).toContainText('409 SEAT_CONFLICT')
  await expect(button(page, '编辑关联')).toHaveCount(0)
  await button(page, '返回当前覆盖').click()
  await expect(ratio(page)).toHaveText('0%')
  await save(page)
  await expect(detail(page)).toContainText('用例关联已变化')
  await expect(detail(page).getByText('实际', { exact: true })).toHaveCount(0)
  await expect(detail(page).getByText('预期', { exact: true })).toHaveCount(2)
  expect(api.writes).toEqual([
    { mappingVersion: 1, requirementVersion: 2, suiteVersion: suite.suiteVersion, caseIds: [] },
    { mappingVersion: 2, requirementVersion: 2, suiteVersion: suite.suiteVersion, caseIds: suggestion },
  ])
})
test('从接入验收进入本轮覆盖，只读取当时的正文和证据，返回原报告', async ({ page }) => {
  const v3 = { ...booking, requirementVersion: 3, title: '调整后的预约规则' }
  const api = await coverageServer(page, { current: [v3], snapshot: [passed()], run })
  await page.goto('/projects/7?view=acceptance&runId=' + run.runId)
  await button(page, '本轮覆盖').click()
  await expect(ratio(page)).toHaveText('100%')
  await expect(detail(page)).toContainText('当时约定 · 座位冲突')
  await expect(detail(page)).not.toContainText(v3.title)
  expect(api.requests).toContain('/requirements/12/changes/2')
  expect(api.requests).not.toContain('/requirements/12')
  await page.getByRole('button', { name: /原始报告/ }).click()
  await expect(page.getByRole('article', { name: '验收报告' })).toContainText(run.runId)
  await button(page, '需求覆盖').click()
  await expect(detail(page)).toContainText(v3.title)
  await expect(ratio(page)).toHaveText('0%')
  expect(api.writes).toHaveLength(0)
})
test('另一页更新了关联时保留选择，核对最新版本后才可以再次编辑', async ({ page }) => {
  const api = await coverageServer(page)
  await page.goto(board)
  await select(page)
  api.state.current[0] = assigned(['RELEASE'], 4)
  await button(page, '保存关联').click()
  await expect(modal(page)).toContainText('MAPPING_VERSION_CONFLICT')
  await expect(modal(page)).toContainText('本次选择 · 顾客 A 预约、顾客 B 抢座')
  await button(page, '回查最新关联').click()
  await expect(modal(page)).toContainText('后端关联 v4 · 核对空位恢复')
  await button(page, '按最新记录重新编辑').click()
  await expect(checkbox(page, '核对空位恢复')).toBeChecked()
  await expect(checkbox(page, '顾客 A 预约')).not.toBeChecked()
  await expect(button(page, '保存关联')).toBeDisabled()
  expect(api.writes).toHaveLength(1)
  await checkbox(page, '顾客 B 抢座').check()
  await button(page, '保存关联').click()
  await expect(detail(page)).toContainText('关联 v5')
  expect(api.writes.map((row) => row.mappingVersion)).toEqual([0, 4])
  expect(api.writes[1]?.caseIds).toEqual(['REJECT_OVERLAP', 'RELEASE'])
})
test('关联已落库但响应丢失，可重复只读回查，不自动重放 PUT', async ({ page }) => {
  let lost = false,
    firstRead = true
  const api = await coverageServer(page, {
    intercept: async (route, path) => {
      if (path !== resource) return false
      if (route.request().method() === 'PUT') {
        lost = true
        api.state.current[0] = assigned()
        await route.abort()
        return true
      }
      if (lost && firstRead) {
        firstRead = false
        await route.abort()
        return true
      }
      return false
    },
  })
  await page.goto(board)
  await save(page)
  await expect(modal(page)).toContainText('NETWORK')
  await button(page, '回查最新关联').click()
  await expect(modal(page)).toContainText('回查失败')
  await button(page, '回查最新关联').click()
  await expect(modal(page)).toContainText('最新版本与本次选择一致')
  await button(page, '查看最新覆盖').click()
  await expect(ratio(page)).toHaveText('50%')
  await expect(detail(page)).toContainText('关联 v1')
  expect(api.writes).toHaveLength(1)
})
test('保存进行中锁定操作，返回错误的集合时要求回查，不能提示保存成功', async ({ page }) => {
  let resume!: () => void
  const gate = new Promise<void>((resolve) => {
    resume = resolve
  })
  const api = await coverageServer(page, {
    intercept: async (route, path) => {
      if (path !== resource || route.request().method() !== 'PUT') return false
      await gate
      await route.fulfill({ json: mapping(assigned(['RELEASE'])) })
      return true
    },
  })
  await page.goto(board)
  await save(page)
  try {
    await expect(button(page, '正在保存…')).toBeDisabled()
    await expect(button(page, '接入验收')).toBeDisabled()
    await expect(button(page, '归档项目')).toBeDisabled()
    await page.keyboard.press('Escape')
    await expect(modal(page)).toBeVisible()
  } finally {
    resume()
  }
  await expect(modal(page)).toContainText('回执与提交的关联不符')
  await button(page, '回查最新关联').click()
  await button(page, '返回编辑').click()
  await expect(checkbox(page, '顾客 B 抢座')).toBeChecked()
  await button(page, '取消').click()
  await expect(ratio(page)).toHaveText('0%')
  expect(api.writes).toHaveLength(1)
})

test('旧轮次没有需求快照时提示并可返回原始报告，不借用当前覆盖', async ({ page }) => {
  const api = await coverageServer(page, { current: [passed()], run })
  await page.goto(snapshot)
  await expect(page.getByRole('alert')).toContainText('未保存需求快照')
  await expect(ratio(page)).toHaveCount(0)
  expect(api.requests).not.toContain('/acceptance/coverage')
  await button(page, '查看原始报告').click()
  await expect(page.getByRole('article', { name: '验收报告' })).toContainText('验收通过')
  expect(api.writes).toHaveLength(0)
})
test('拒绝非法地址、其他项目和其他轮次的报告，未知需求不替选第一条', async ({ page }) => {
  const api = await coverageServer(page, {
    run,
    current: [passed()],
    intercept: async (route, path) => {
      if (path === '/acceptance/runs/' + run.runId + '/coverage') {
        await route.fulfill({ json: coverage([passed()], receipt(2)) })
        return true
      }
      if (path === '/acceptance/runs/' + receipt(2).runId + '/coverage') {
        await route.fulfill({ json: { ...coverage([passed()], receipt(2)), projectId: 9 } })
        return true
      }
      return false
    },
  })
  for (const bad of [
    '&runId=wrong',
    '&runId=',
    '&runId=' + run.runId + '&runId=' + run.runId,
    '&requirementId=-2',
  ]) {
    await page.goto(board + bad)
    await expect(page.getByRole('alert')).toContainText('编号无效')
  }
  expect(api.requests).toHaveLength(0)
  for (const seq of [1, 2]) {
    await page.goto(board + '&runId=' + receipt(seq).runId)
    await expect(page.getByRole('alert')).toContainText('响应格式异常')
    await expect(ratio(page)).toHaveCount(0)
  }
  await page.goto(board + '&requirementId=2000')
  await expect(page.getByRole('alert')).toContainText('没有这条记录')
  await expect(detail(page)).toHaveCount(0)
  await button(page, '查看全部需求').click()
  await expect(detail(page)).toContainText('座位冲突')
  expect(api.writes).toHaveLength(0)
})
test('需求版本变化，回查到新版本后禁用原记录编辑', async ({ page }) => {
  let changed = false
  const api = await coverageServer(page, {
    intercept: async (route, path) => {
      if (changed && path === '/requirements/12') {
        await route.fulfill({ json: draft({ status: 'CONFIRMED', title: '新标题', version: 3 }) })
        return true
      }
      return false
    },
  })
  await page.goto(board)
  await expect(button(page, '关联用例')).toBeEnabled()
  changed = true
  await button(page, '刷新覆盖记录').click()
  await expect(detail(page)).toContainText('需求已经变化')
  await expect(button(page, '关联用例')).toBeDisabled()
  expect(api.writes).toHaveLength(0)
})
test('打开编辑器时若关联已变化要求刷新，不沿用过期版本', async ({ page }) => {
  const api = await coverageServer(page)
  await page.goto(board)
  await expect(button(page, '关联用例')).toBeEnabled()
  api.state.current[0] = assigned(['CREATE'], 5)
  await button(page, '关联用例').click()
  await expect(modal(page)).toContainText('已在别处修改')
  await expect(button(page, '保存关联')).toHaveCount(0)
  await button(page, '关闭并刷新').click()
  await expect(detail(page)).toContainText('关联 v5')
  expect(api.writes).toHaveLength(0)
})
test('套件版本不同仍可看当前证据，只能在版本匹配后编辑', async ({ page }) => {
  let version = '0.2'
  const api = await coverageServer(page, {
    run,
    current: [passed()],
    intercept: async (route, path) => {
      if (path !== '/acceptance/plan') return false
      await route.fulfill({ json: planFor({ ...suite, suiteVersion: version }) })
      return true
    },
  })
  await page.goto(board)
  await expect(page.getByRole('alert')).toContainText('套件和覆盖记录不一致')
  await expect(detail(page)).toContainText('201 CONFIRMED')
  await expect(button(page, '编辑关联')).toBeDisabled()
  version = suite.suiteVersion
  await button(page, '重新核对').click()
  await expect(button(page, '编辑关联')).toBeEnabled()
  expect(api.writes).toHaveLength(0)
})
test('没有已确认项时指向需求管理，不提供关联操作', async ({ page }) => {
  const api = await coverageServer(page, { current: [] })
  await page.goto(board)
  await expect(ratio(page)).toHaveText('0%')
  await expect(page.getByRole('heading', { name: '还没有已确认需求' })).toBeVisible()
  await expect(button(page, '关联用例')).toHaveCount(0)
  await button(page, '前往需求管理').click()
  await expect(page).toHaveURL(/view=requirements/)
  expect(api.writes).toHaveLength(0)
})
test('手机窄屏能保存最后一项，筛选和详情键盘可操作', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 568 })
  const api = await coverageServer(page)
  await page.goto(board)
  await page.locator('.entry').first().press('Enter')
  await button(page, '关联用例').click()
  await checkbox(page, '核对空位恢复').check()
  await expect(button(page, '保存关联')).toBeInViewport()
  await button(page, '保存关联').click()
  await expect(detail(page)).toContainText('核对空位恢复')
  await expect(ratio(page)).toHaveText('50%')
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  expect(api.writes).toHaveLength(1)
})
for (const [name, project] of [
  ['已归档', { ...room, status: 'ARCHIVED' }],
  ['原场景不可用', { ...room, scenarioRevision: 2 }],
] as const) {
  test(name + '项目允许回看可追溯的历史，不提供关联或执行入口', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 820 })
    const data = needsReview()
    const state = { ...passed(data), status: 'BLOCKED', reason: 'CLEANUP_REQUIRED' } as const
    const api = await coverageServer(page, { project, current: [state], snapshot: [state], run: data })
    await page.goto(board)
    await expect(detail(page)).toContainText('清理仍需复核')
    await expect(button(page, '编辑关联')).toHaveCount(0)
    await expect(button(page, '前往验收')).toHaveCount(0)
    await button(page, '查看本轮快照').click()
    await expect(detail(page)).toContainText('当时约定')
    await expect(button(page, '查看清理回执')).toBeVisible()
    await expect(button(page, '编辑关联')).toHaveCount(0)
    expect(api.writes).toHaveLength(0)
  })
}
test('验收失败展示关联检查的实际错误和原因，单项通过仍保留', async ({ page }) => {
  const bad = failed()
  const state = { ...passed(bad), status: 'FAILED', reason: 'CASE_FAILED' } as const
  const api = await coverageServer(page, { current: [state], run: bad })
  await page.goto(board)
  await expect(button(page, '失败 1')).toBeVisible()
  await expect(ratio(page)).toHaveText('100%')
  await expect(detail(page)).toContainText('至少一项关联用例失败')
  await expect(detail(page)).toContainText('REQUEST_ID_CONFLICT')
  await expect(detail(page)).toContainText('201 CONFIRMED')
  expect(api.writes).toHaveLength(0)
})
test('茶饮店不显示覆盖入口，手写地址也不会请求自习室套件和覆盖报告', async ({ page }) => {
  const api = await coverageServer(page, {
    project: { ...room, scenarioId: 'tea-shop', scenarioRevision: 5 },
  })
  await page.goto(board)
  await expect(button(page, '需求覆盖')).toHaveCount(0)
  await expect(page.locator('.coverage')).toContainText('当前仅自习室预约系统')
  expect(api.requests).toHaveLength(0)
  expect(api.writes).toHaveLength(0)
})
test('当前和历史之间保留所选需求。已有的旧版正文不能被更新版本替代', async ({ page }) => {
  const newRule = { ...preference, title: '调整后的取消时限', requirementVersion: 3 }
  const api = await coverageServer(page, {
    run,
    current: [passed(), newRule],
    snapshot: [passed(), preference],
  })
  await page.goto(board)
  await page.locator('.entry').last().click()
  await expect(detail(page)).toContainText('当前约定 · 调整后的取消时限')
  await button(page, '查看本轮快照').click()
  await expect(page).toHaveURL(/requirementId=14/)
  await expect(detail(page)).toContainText('当时约定 · 取消预约的提前通知时间')
  await expect(detail(page)).not.toContainText(newRule.title)
  await expect(button(page, '关联用例')).toHaveCount(0)
  await button(page, '返回当前覆盖').click()
  await expect(detail(page)).toContainText('当前约定 · 调整后的取消时限')
  expect(api.requests).toContain('/requirements/14/changes/2')
  expect(api.writes).toHaveLength(0)
})

test('另一页面已归档项目，保存冲突后只允许刷新项目并只读查看', async ({ page }) => {
  const project = { ...room }
  const api = await coverageServer(page, {
    project,
    intercept: async (route, path) => {
      if (path !== resource || route.request().method() !== 'PUT') return false
      project.status = 'ARCHIVED'
      await route.fulfill({ status: 409, json: { code: 'PROJECT_ARCHIVED', message: '该项目已归档' } })
      return true
    },
  })
  await page.goto(board)
  await save(page)
  await expect(modal(page)).toContainText('该项目已归档')
  await button(page, '刷新项目').click()
  await expect(button(page, '恢复项目')).toBeVisible()
  await expect(detail(page)).toContainText('座位冲突')
  await expect(button(page, '关联用例')).toHaveCount(0)
  expect(api.writes).toHaveLength(1)
})

test('读取慢的旧需求不得覆盖后选的详情，旧请求取消后仍可编辑最新选择', async ({ page }) => {
  let start!: () => void, finish!: () => void
  const started = new Promise<void>((r) => {
    start = r
  })
  const delayed = new Promise<void>((r) => {
    finish = r
  })
  const api = await coverageServer(page, {
    intercept: async (route, path) => {
      if (path !== '/requirements/12') return false
      start()
      await delayed
      await route.fulfill({
        json: draft({
          id: 12,
          title: booking.title,
          description: '先前的慢请求',
          version: 2,
          status: 'CONFIRMED',
        }),
      })
      return true
    },
  })
  await page.goto(board)
  await started
  try {
    await page.locator('.entry').last().click()
    await expect(detail(page)).toContainText('当前约定 · 取消预约的提前通知时间')
  } finally {
    finish()
  }
  await button(page, '关联用例').click()
  await expect(modal(page)).toContainText('暂无推荐')
  await expect(modal(page)).not.toContainText('先前的慢请求')
  await button(page, '取消').click()
  expect(api.writes).toHaveLength(0)
})
