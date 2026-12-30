import { test, expect, type Page } from '@playwright/test'
import { chooseOption } from './chooseOption'
import { changeServer, changeRequest, base, versionResponses } from './change-api'
import { history, project } from './project-api'
import { draft } from './requirement-api'
import { planFor } from '../acceptance-data'
import { windowDescription } from '../../src/bookingRules'

const requirements = '/projects/7?view=requirements'
const changes = '/projects/7?view=changes'
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const rows = (page: Page) => page.getByRole('group', { name: '申请列表' }).getByRole('button')
const approved = () =>
  changeRequest({
    status: 'APPROVED',
    appliedVersion: 3,
    decidedAt: base.createdAt,
    decisionReason: '同意试点',
  })
const applied = () => ({ ...base, ...approved().proposed, version: 3 })
async function propose(page: Page) {
  await button(page, '申请变更').click()
  await page.locator('#proposal-description').fill('至少提前 20 分钟取消。')
  await chooseOption(page.locator('#proposal-kind'), '硬性约束')
  await page.locator('#proposal-reason').fill(' 模拟缩短时限 ')
  await page.locator('#proposal-impact').fill(' 补充边界测试 ')
}

test('窄屏核对预约上限，送审和批准使用同一份参数，旧天数或非法天数不可提交', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 812 })
  const api = await changeServer(page, {
    items: [{ ...base, title: '预约窗口', kind: 'CONSTRAINT', description: windowDescription(7) }],
  })
  await page.route('**/projects/7/acceptance/plan', (route) => route.fulfill({ json: planFor() }))
  await page.goto(requirements)
  await button(page, '申请变更').click()
  await page.locator('#proposal-reason').fill('假期预约')
  await page.locator('#proposal-impact').fill('需要复测')
  await page.getByRole('checkbox', { name: '同步调整预约上限' }).check()
  const days = page.getByRole('spinbutton', { name: '新上限（天）' })
  const submit = button(page, '提交申请')
  await page.locator('#proposal-title').fill('假期座位预订')
  for (const invalid of ['0', '7', '10.5', '31', '']) {
    await days.fill(invalid)
    await expect(submit).toBeDisabled()
  }
  const description = page.locator('#proposal-description')
  const toggle = page.getByRole('checkbox', { name: '同步调整预约上限' })
  await description.fill('节假日仍按门店所在地日期计算。')
  await days.fill('8')
  await button(page, '用新规则填写拟议描述').click()
  await days.clear()
  await days.fill('12')
  await expect(description).toHaveValue(windowDescription(12))
  await toggle.uncheck()
  await expect(description).toHaveValue('节假日仍按门店所在地日期计算。')
  await toggle.check()
  await button(page, '用新规则填写拟议描述').click()
  await description.fill('今天仍然是第 0 天。')
  await days.fill('10')
  await expect(description).toHaveValue('今天仍然是第 0 天。')
  await button(page, '用新规则填写拟议描述').click()
  await expect(page.locator('#proposal-description')).toHaveValue(windowDescription(10))
  await expect(page.locator('#rule-effect')).toContainText('第 11 天返回 422')
  await page.getByText(/预览 .*及验收规则/).click()
  await expect(page.locator('#change-proposal details')).toContainText('第 11 天返回 422')
  expect(
    await page.locator('#change-proposal').evaluate((el) => el.scrollWidth <= el.clientWidth + 1),
  ).toBe(true)
  await submit.click()
  const delta = page.getByRole('region', { name: '预约上限变化' })
  await expect(delta).toContainText('第 10 天仍可查询')
  await expect(delta).toContainText('第 11 天返回 422')
  await button(page, '批准变更').click()
  await expect(page.getByRole('dialog')).toContainText('第 11 天返回 422')
  await button(page, '确认批准').click()
  await expect(button(page, '核对新版覆盖')).toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  expect(api.writes).toEqual([
    {
      requirementId: 12,
      version: 2,
      title: '假期座位预订',
      description: windowDescription(10),
      reason: '假期预约',
      impact: '需要复测',
      bookingWindowChange: { baseChangeId: 0, fromDays: 7, toDays: 10 },
    },
    { version: 2 },
  ])
})

test('两份方案先驳回后批准，只生成一个新版本并能回查处理依据', async ({ page }) => {
  const api = await changeServer(page)
  await page.goto(requirements)
  await button(page, '申请变更').click()
  const submit = button(page, '提交申请')
  await expect(submit).toBeDisabled()
  await page.locator('#proposal-reason').fill('为门店预留时间')
  await page.locator('#proposal-impact').fill('影响顾客')
  await expect(submit).toBeDisabled()
  await page.locator('#proposal-description').fill(' 提前 60 分钟取消。 ')
  await page.locator('#change-proposal summary').click()
  await expect(page.locator('#change-proposal .diff .field')).toHaveCount(1)
  await submit.click()
  await expect(page).toHaveURL(/view=changes.*requirementId=12.*requestId=35/)
  await expect(button(page, '批准变更')).toBeEnabled()
  expect(api.items[0]).toEqual(base)
  await button(page, '查看需求').click()
  await expect(button(page, '查看待审申请')).toBeEnabled()
  for (const name of ['申请变更', '重新打开']) await expect(button(page, name)).toHaveCount(0)
  await button(page, '查看待审申请').click()
  await button(page, '驳回变更').click()
  await page.locator('#decision-note').fill('　')
  await expect(button(page, '确认驳回')).toBeDisabled()
  await page.locator('#decision-note').fill(' 对顾客的限制过严 ')
  await button(page, '确认驳回').click()
  await expect(page.locator('.result')).toContainText('对顾客的限制过严')
  expect(api.items[0]).toEqual(base)
  await button(page, '查看需求').click()
  await propose(page)
  await submit.click()
  await expect(rows(page)).toHaveCount(2)
  await expect(page.locator('.application .diff .field')).toHaveCount(2)
  await button(page, '批准变更').click()
  await expect(page.getByRole('dialog')).toContainText('重新关联验收用例')
  await button(page, '确认批准').click()
  await expect(page.locator('.application')).toContainText('本次变更已生成 v3')
  await expect(button(page, '批准变更')).toHaveCount(0)
  await button(page, '已驳回').click()
  await expect(rows(page)).toHaveCount(1)
  await expect(page.locator('.application')).toContainText('对顾客的限制过严')
  await expect(page.locator('.application')).toContainText('当前需求已更新至 v3')
  await button(page, '查看需求').click()
  await expect(page.locator('.requirement .description')).toHaveText('至少提前 20 分钟取消。')
  await expect(page.locator('.requirement .quote')).toHaveText(base.sourceQuote!)
  expect(api.writes).toEqual([
    {
      version: 2,
      requirementId: 12,
      description: '提前 60 分钟取消。',
      reason: '为门店预留时间',
      impact: '影响顾客',
    },
    { version: 2, reason: '对顾客的限制过严' },
    {
      version: 2,
      requirementId: 12,
      description: '至少提前 20 分钟取消。',
      kind: 'CONSTRAINT',
      reason: '模拟缩短时限',
      impact: '补充边界测试',
    },
    { version: 2 },
  ])
  expect(api.trials).toHaveLength(0)
})

test('从另一会话选择原文，校验连续片段，切换来源时清除旧引用', async ({ page }) => {
  const messages = history(4)
  Object.assign(messages[3]!, { id: 54, content: '最多七天。具体时长能商量。' })
  const api = await changeServer(page, {
    messages: new Map([
      ['beta', messages],
      ['alpha', history()],
    ]),
  })
  await page.goto(requirements + '&session=alpha')
  await propose(page)
  await page.getByLabel('引用甲方回答（选填）').check()
  const source = page.locator('#change-session'),
    quote = page.locator('#change-quote')
  await expect(quote).toHaveValue('已保存的回答2')
  await chooseOption(source, /· beta$/)
  await expect(quote).toHaveValue('最多七天。具体时长能商量。')
  await quote.fill('最多七天能商量')
  await expect(button(page, '提交申请')).toBeDisabled()
  await chooseOption(page.locator('#change-answer'), /^第 1 轮 · 已保存的回答2/)
  await expect(quote).toHaveValue('已保存的回答2')
  await chooseOption(page.locator('#change-answer'), /^第 2 轮 · 最多七天/)
  await page
    .getByLabel('甲方回答原文')
    .evaluate((el: HTMLTextAreaElement) => el.setSelectionRange(5, el.value.length))
  await button(page, '引用选中文字').click()
  await expect(quote).toHaveValue('具体时长能商量。')
  await button(page, '提交申请').click()
  await button(page, '核对问答').click()
  await expect(page.locator('.exchange mark')).toHaveText('具体时长能商量。')
  expect(api.writes[0]).toEqual({
    requirementId: 12,
    version: 2,
    description: '至少提前 20 分钟取消。',
    kind: 'CONSTRAINT',
    reason: '模拟缩短时限',
    impact: '补充边界测试',
    sourceMessageId: 54,
    sourceQuote: '具体时长能商量。',
  })
  await button(page, '打开来源会话').click()
  await expect(page).toHaveURL(/session=beta$/)
  await expect(page.locator('.transcript article')).toHaveCount(4)
  expect(await page.evaluate(() => JSON.stringify([localStorage, sessionStorage]))).not.toMatch(
    /时长能商量|模拟缩短|补充边界/,
  )
})

test('对比任意两版，检查数字和状态差异，从历史快照和对比页定位申请', async ({ page }) => {
  const api = await changeServer(page, {
    items: [applied()],
    requests: [approved()],
    versions: versionResponses,
  })
  await page.goto(requirements)
  await button(page, '版本对比').click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.locator('.field')).toHaveCount(2)
  await expect(dialog).toContainText('v2 与 v3')
  await expect(dialog.locator('.before del').filter({ hasText: '30' })).toBeVisible()
  await expect(dialog.locator('.after ins').filter({ hasText: '20' })).toBeVisible()
  await page.getByLabel('起始版本').fill('3')
  await expect(dialog.getByRole('alert')).toBeVisible()
  await expect(button(page, '对比版本')).toBeDisabled()
  await expect(dialog.locator('.diff')).toHaveCount(0)
  await page.getByLabel('起始版本').fill('1')
  await button(page, '对比版本').click()
  await expect(dialog.locator('.field')).toHaveCount(3)
  await expect(dialog.locator('.field').last()).toContainText('草稿')
  await expect(dialog.locator('.field').last()).toContainText('已确认')
  await button(page, '查看申请 CR-035').click()
  await expect(page.getByRole('dialog')).toHaveCount(0)
  await expect(page.locator('.application')).toContainText('同意试点')
  await page.reload()
  await expect(page.locator('.application')).toContainText('模拟缩短时限')
  await button(page, '查看需求').click()
  await page.getByRole('button', { name: /版本记录/ }).click()
  await page.locator('.history summary').first().click()
  await button(page, '查看申请 CR-035').click()
  await button(page, '对比生效版本').click()
  await expect(dialog).toContainText('v2 与 v3')
  expect(api.writes).toHaveLength(0)
})

test('另一页先改了项目上限，刷新保留草稿且不自动按新基准提交', async ({ page }) => {
  let changed = false
  const api = await changeServer(page, {
    items: [{ ...base, title: '预约窗口', kind: 'CONSTRAINT', description: windowDescription(7) }],
    intercept: async (route, path) => {
      if (path || route.request().method() !== 'POST' || changed) return false
      changed = true
      await route.fulfill({
        status: 409,
        json: { code: 'ACCEPTANCE_RULE_CHANGED', message: '项目的预约上限已变化' },
      })
      return true
    },
  })
  await page.route('**/projects/7/acceptance/plan', (route) => {
    const plan = planFor()
    const bookingWindowRule = {
      maxDaysAhead: 8,
      ruleChangeId: 20,
      requirementId: 9,
      requirementVersion: 3,
    }
    return route.fulfill({ json: changed ? { ...plan, bookingWindowRule } : plan })
  })
  await page.goto(requirements)
  await button(page, '申请变更').click()
  await page.getByRole('checkbox', { name: '同步调整预约上限' }).check()
  await page.locator('#proposal-days').fill('10')
  await button(page, '用新规则填写拟议描述').click()
  await page.locator('#proposal-reason').fill('假期延长')
  await page.locator('#proposal-impact').fill('更新日期控件')
  await button(page, '提交申请').click()
  await expect(page.getByRole('alert')).toContainText('本次未提交')
  await button(page, '刷新验收规则').click()
  await expect(page.getByRole('region', { name: '验收规则变更' })).toContainText('8 天 · CR-020')
  await expect(page.locator('#proposal-description')).toHaveValue(windowDescription(10))
  await expect(page.locator('#proposal-reason')).toHaveValue('假期延长')
  await expect(page.locator('#proposal-impact')).toHaveValue('更新日期控件')
  expect(api.writes).toHaveLength(1)
  await button(page, '提交申请').click()
  await expect(button(page, '批准变更')).toBeVisible()
  expect(api.writes).toHaveLength(2)
  expect(api.writes[1]).toMatchObject({
    bookingWindowChange: { baseChangeId: 20, fromDays: 8, toDays: 10 },
  })
})

test('申请成功后断线，只回查最新记录并保留输入，不重复申请', async ({ page }) => {
  const api = await changeServer(page, {
    intercept: async (route, path) => {
      if (path || route.request().method() !== 'POST') return false
      api.requests.push(changeRequest())
      await route.abort()
      return true
    },
  })
  await page.goto(requirements)
  await propose(page)
  await button(page, '提交申请').click()
  await expect(button(page, '提交申请')).toHaveCount(0)
  await button(page, '回查最新申请').click()
  await expect(page.locator('#proposal-description')).toHaveValue('至少提前 20 分钟取消。')
  await expect(page.getByRole('dialog')).toContainText('CR-035')
  await button(page, '查看申请详情').click()
  await expect(button(page, '批准变更')).toBeVisible()
  expect(api.writes).toHaveLength(1)
})

for (const conflict of [true, false]) {
  test((conflict ? '另一页已经批准' : '审批回执丢失') + '时保留意见并回查，不重试', async ({ page }) => {
    const api = await changeServer(page, {
      requests: [changeRequest()],
      intercept: async (route, path) => {
        if (!path.endsWith(conflict ? '/reject' : '/approve')) return false
        api.requests[0] = approved()
        api.items[0] = applied()
        if (conflict)
          await route.fulfill({
            status: 409,
            json: { code: 'CHANGE_REQUEST_DECIDED', message: '申请已经处理' },
          })
        else await route.abort()
        return true
      },
    })
    await page.goto(changes)
    await button(page, conflict ? '驳回变更' : '批准变更').click()
    await page.locator('#decision-note').fill('我的意见')
    await button(page, conflict ? '确认驳回' : '确认批准').click()
    await button(page, '回查处理结果').click()
    await expect(page.locator('.el-dialog .result')).toContainText('同意试点')
    await expect(page.locator('#decision-note')).toHaveValue('我的意见')
    await expect(page.locator('#decision-note')).not.toBeEditable()
    await button(page, '关闭并刷新').click()
    await expect(button(page, '对比生效版本')).toBeVisible()
    expect(api.writes).toEqual([{ version: 2, reason: '我的意见' }])
  })
}

test('按项目、需求和状态分页，深链到不在首页的申请及原需求', async ({ page }) => {
  const other = Array.from({ length: 9 }, (_, idx) => draft({ id: 30 - idx, title: '无关草稿 ' + idx }))
  const records = Array.from({ length: 9 }, (_, idx) =>
    changeRequest({
      id: 45 - idx,
      status: 'REJECTED',
      decisionReason: '第 ' + (idx + 1) + ' 次记录',
      decidedAt: base.createdAt,
    }),
  )
  const api = await changeServer(page, {
    items: [...other, base],
    requests: [...records, changeRequest()],
  })
  await page.goto(changes + '&requirementId=12&requestId=35')
  await expect(rows(page)).toHaveCount(8)
  await expect(button(page, '批准变更')).toBeEnabled()
  await button(page, '已驳回').click()
  await expect(page.locator('.result')).toContainText('第 1 次记录')
  await button(page, '下一页申请').click()
  await expect(rows(page)).toHaveCount(1)
  await expect(page.locator('.result')).toContainText('第 9 次记录')
  expect(
    api.urls.some(
      (u) =>
        u.searchParams.get('requirementId') === '12' &&
        u.searchParams.get('status') === 'REJECTED' &&
        u.searchParams.get('limit') === '9' &&
        u.searchParams.get('offset') === '8',
    ),
  ).toBe(true)
  await button(page, '查看需求').click()
  await expect(page.locator('.requirement h2')).toHaveText(base.title)
  await expect(button(page, '查看待审申请')).toBeVisible()
  await page.locator('.items button').nth(1).click()
  await expect(page.locator('.requirement h2')).toHaveText('无关草稿 1')
  await expect(page).toHaveURL(/requirementId=29\b/)
  await page.reload()
  await expect(page.locator('.requirement h2')).toHaveText('无关草稿 1')
  await button(page, '变更申请').click()
  await expect(page).not.toHaveURL(/requirementId=/)
  await expect(page.getByRole('button', { name: /清除需求筛选/ })).toHaveCount(0)
  await button(page, '待审核').click()
  await expect(rows(page)).toHaveCount(1)
  expect(api.writes).toHaveLength(0)
})

test('原需求已变或接口返回其他项目内容，禁止对旧申请作决定', async ({ page }) => {
  const req = changeRequest()
  const api = await changeServer(page, { items: [applied()], requests: [req] })
  await page.goto(changes + '&requestId=35')
  await expect(page.getByRole('alert')).toContainText('申请与当前需求不一致')
  await expect(button(page, '批准变更')).toHaveCount(0)
  req.projectId = 88
  req.reason = '不属于本项目的申请'
  await button(page, '刷新后核对').click()
  await expect(page.locator('.detail [role=alert]')).toContainText('响应格式异常')
  await expect(page.locator('body')).not.toContainText(req.reason)
  await expect(button(page, '驳回变更')).toHaveCount(0)
  expect(api.writes).toHaveLength(0)
})

test('版本差异与快照不符时不展示错误内容，允许重新读取', async ({ page }) => {
  let bad = true
  const api = await changeServer(page, {
    items: [applied()],
    requests: [approved()],
    versions: async (route, path) => {
      if (path.endsWith('/compare') && bad) {
        await route.fulfill({
          json: {
            requirementId: 12,
            fromVersion: 2,
            toVersion: 3,
            differences: [{ field: 'title', before: '伪造的旧值', after: '错误的新值' }],
          },
        })
        return true
      }
      return versionResponses(route, path)
    },
  })
  await page.goto(changes)
  await button(page, '对比生效版本').click()
  const dialog = page.getByRole('dialog')
  await expect(dialog).toContainText('对比结果与版本快照不一致')
  await expect(dialog).not.toContainText('伪造的旧值')
  bad = false
  await button(page, '重新读取').click()
  await expect(dialog.locator('.field')).toHaveCount(2)
  expect(api.writes).toHaveLength(0)
})

for (const archived of [true, false]) {
  test(
    (archived ? '已归档的项目' : '场景修订已不可用') + '仍可查看待审申请和版本，只允许阅读',
    async ({ page }) => {
      await page.setViewportSize({ width: 360, height: 770 })
      const api = await changeServer(page, {
        project: project(archived ? { status: 'ARCHIVED' } : { scenarioRevision: 1 }),
        requests: [changeRequest()],
        versions: versionResponses,
      })
      await page.goto(requirements)
      await expect(button(page, '查看待审申请')).toBeVisible()
      for (const name of ['申请变更', '重新打开']) await expect(button(page, name)).toHaveCount(0)
      await button(page, '版本对比').click()
      await expect(page.getByRole('dialog').locator('.field')).toHaveCount(1)
      await page.keyboard.press('Escape')
      await expect(page.getByRole('dialog')).toHaveCount(0)
      await button(page, '查看待审申请').click()
      await expect(page.locator('.application')).toContainText('模拟缩短时限')
      await expect(button(page, '查看需求')).toBeEnabled()
      for (const name of ['驳回变更', '批准变更']) await expect(button(page, name)).toHaveCount(0)
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(
        true,
      )
      expect(api.writes).toHaveLength(0)
    },
  )
}

test('跨页查找历史回答，过长引用阻止提交，取消引用后不携带旧引文', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 820 })
  const messages = new Map([
    ['oldest', history(2)],
    ['beta', history(44)],
  ])
  messages.get('beta')![43]!.content = '长'.repeat(601)
  for (let index = 0; index < 12; index++) messages.set('short-' + index, history())
  const api = await changeServer(page, { messages })
  await page.goto(requirements)
  await propose(page)
  const cite = page.getByLabel('引用甲方回答（选填）')
  await cite.check()
  const answer = page.locator('#change-answer')
  const quote = page.locator('#change-quote')
  await expect(quote).toHaveValue('已保存的回答2')
  await button(page, '下一页来源会话').click()
  await expect(answer).toHaveAttribute('value', '44')
  await expect(quote).toHaveValue('')
  await quote.fill('长'.repeat(601))
  await expect(button(page, '提交申请')).toBeDisabled()
  await answer.click()
  const menu = page.getByRole('listbox')
  await expect(menu.getByRole('option')).toHaveCount(20)
  await expect(menu).toBeInViewport({ ratio: 1 })
  await page.keyboard.press('End')
  await expect(menu.getByRole('option').last()).toBeInViewport({ ratio: 1 })
  await page.keyboard.press('Escape')
  await expect(menu).toBeHidden()
  await expect(answer).toBeFocused()
  await expect(answer).toHaveAttribute('value', '44')
  await expect(quote).toHaveValue('长'.repeat(601))
  await button(page, '更早回答').click()
  await expect(answer).toHaveAttribute('value', '4')
  await expect(quote).toHaveValue('已保存的回答4')
  await button(page, '较新回答').click()
  await expect(answer).toHaveAttribute('value', '44')
  const source = page.locator('#change-session')
  await chooseOption(source, /· oldest$/)
  await expect(quote).toHaveValue('已保存的回答2')
  await chooseOption(source, /· beta$/)
  await expect(answer).toHaveAttribute('value', '44')
  await button(page, '上一页来源会话').click()
  await expect(source).toHaveAttribute('value', 'short-11')
  await expect(quote).toHaveValue('已保存的回答2')
  await cite.uncheck()
  await button(page, '提交申请').click()
  await expect(button(page, '批准变更')).toBeEnabled()
  expect(api.writes).toHaveLength(1)
  expect(api.writes[0]).not.toHaveProperty('sourceMessageId')
  expect(api.writes[0]).not.toHaveProperty('sourceQuote')
})

test('非法申请编号不自动选中其他申请，清除条件后回到列表', async ({ page }) => {
  const api = await changeServer(page, { requests: [changeRequest()] })
  for (const suffix of [
    '&requestId=0',
    '&requirementId=-1',
    '&requestId=35&requestId=36',
    '&requestId=9007199254740992',
  ]) {
    await page.goto(changes + suffix)
    await expect(page.getByRole('alert')).toContainText('需求或申请编号无效')
    await expect(button(page, '批准变更')).toHaveCount(0)
  }
  expect(api.urls.some((url) => url.pathname.includes('/change-requests'))).toBe(false)
  await button(page, '返回列表').click()
  await expect(button(page, '批准变更')).toBeEnabled()
  expect(api.writes).toHaveLength(0)
})

test('写入结果延迟可见时能留在弹窗再次回查，区分旧申请和本次方案', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 740 })
  const old = changeRequest({
    id: 34,
    baseVersion: 1,
    status: 'REJECTED',
    decisionReason: '先保留原时限',
    decidedAt: base.createdAt,
  })
  const api = await changeServer(page, {
    requests: [old],
    intercept: async (route) => {
      if (route.request().method() !== 'POST') return false
      await route.abort()
      return true
    },
  })
  await page.goto(requirements)
  await propose(page)
  const dialog = page.getByRole('dialog')
  await button(page, '提交申请').click()
  await button(page, '回查最新申请').click()
  await expect(dialog).toContainText('CR-034')
  await expect(dialog).toContainText('已驳回')
  await expect(dialog).toContainText('与本次提交的内容不一致')
  for (const label of ['再次回查', '查看申请详情'])
    expect((await button(page, label).boundingBox())?.height).toBeGreaterThanOrEqual(24)
  api.requests.unshift(changeRequest())
  await button(page, '再次回查').click()
  await expect(dialog).toContainText('CR-035')
  await expect(dialog).toContainText('与本次提交的内容一致')
  await button(page, '查看申请详情').click()
  await button(page, '批准变更').click()
  await page.locator('#decision-note').fill('我同意')
  await button(page, '确认批准').click()
  await button(page, '回查处理结果').click()
  await expect(dialog).toContainText('尚未查到最终结果')
  api.requests[0] = approved()
  api.items[0] = applied()
  await button(page, '再次回查').click()
  await expect(dialog).toContainText('同意试点')
  await expect(page.locator('#decision-note')).toHaveValue('我同意')
  await expect(button(page, '再次回查')).toHaveCount(0)
  expect(api.writes).toHaveLength(2)
})
