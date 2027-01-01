// @ts-check
import assert from 'node:assert/strict'
import { expect } from '@playwright/test'

/**
 * 只通过工作台写入独立演示库。参考应用维持 7 天，实战模式使用学员自己调整到目标天数的代码。
 * @param {import('@playwright/test').Page} page
 * @param {number} days
 * @param {boolean} practice
 * @param {boolean} [clientTasks] 从主动来信发起，覆盖专属会话和关联申请
 */
export async function exerciseWindowChange(page, days, practice, clientTasks = false) {
  const click = async (/** @type {string[]} */ ...names) => {
    for (const name of names) await page.getByRole('button', { name, exact: true }).click()
  }
  const report = page.getByRole('article', { name: '验收报告' })
  const rules = page.getByRole('region', { name: '当前验收规则' })
  const detail = page.getByRole('article', { name: '需求覆盖详情' })
  const task = page.getByRole('region', { name: '预约窗口练习' })
  const dialog = page.getByRole('dialog')
  const link = async () => {
    await click('关联用例', '选中推荐')
    await expect(dialog.getByRole('checkbox', { checked: true })).toHaveCount(2)
    await click('保存关联')
    await expect(dialog).toHaveCount(0)
    await expect(detail).toContainText('待验收')
  }
  const verify = async (/** @type {number} */ limit, /** @type {number} */ source) => {
    await expect(rules).toContainText('预约上限 ' + limit + ' 天')
    await click('开始验收')
    await expect(dialog).toContainText('第 ' + (limit + 1) + ' 天应拒绝')
    const [response] = await Promise.all([
      page.waitForResponse((r) => r.url().endsWith('/acceptance/run')),
      click('确认验收'),
    ])
    assert.equal(response.status(), 200)
    assert.equal(response.request().postDataJSON().ruleChangeId, source)
    const data = await response.json()
    assert.equal(data.ruleChangeId, source)
    assert.equal(data.maxDaysAhead, limit)
    assert.equal(data.total, 15)
    assert.equal(data.cleanup.status, 'VERIFIED')
    assert.match(data.checks[0].expected, new RegExp('第 ' + limit + ' 天'))
    assert.match(data.checks[1].expected, new RegExp('第 ' + (limit + 1) + ' 天'))
    const implemented = practice ? days : 7
    if (practice) {
      assert.equal(data.bookingWindow.maxDaysAhead, days, '请同步 BookingRules.java 的预约上限')
      assert.deepEqual(Object.values(data.bookingWindow.results), Array(8).fill('PASSED'))
    }
    if (implemented === limit) assert.equal(data.passed, 15)
    else {
      assert.equal(data.passed, 14)
      assert.equal(data.checks[implemented < limit ? 0 : 1].status, 'FAILED')
    }
    await expect(report).toContainText(data.runId)
    await expect(report).toContainText('本轮预约上限 ' + limit + ' 天')
    await expect(report).toContainText('清理已确认')
    console.log('项目规则', limit, '天，应用', implemented, '天，平台通过', data.passed, '/ 15')
    return data
  }

  await page.getByRole('link', { name: '新建项目' }).click()
  await page.getByRole('textbox', { name: '项目名称' }).fill('自习室 · 假期预约')
  await click('创建项目')
  await page.locator('#question').fill('最多可以提前几天预约？')
  await click('发送问题')
  await expect(page.getByText('已保存', { exact: true })).toBeVisible()
  await click('分析需求', '提取需求', '草稿 1', '确认需求', '确认通过', '查看需求覆盖')
  await link()
  await click('前往验收', '绑定应用', '检查连接')
  const first = await verify(7, 0)
  if (practice) await expect(task).toContainText('应用自测 ' + days + ' 天')

  const mailbox = page.getByRole('complementary', { name: '王经理来信' })
  if (clientTasks) {
    await expect(mailbox).toContainText('寒假提前订座')
    await click('查看王经理来信')
    await expect(dialog).toContainText('批准前现行规则不变')
    await click('联系王经理')
    await expect(page.locator('#question')).toHaveValue('')
    await page.getByRole('button', { name: /目前最多可以提前几天预约/ }).click()
    await click('发送问题')
    await expect(page.getByText('已保存', { exact: true })).toBeVisible()
    const chat = page.getByRole('region', { name: '项目访谈' })
    await expect(chat).toContainText('批准前仍按 7 天执行')
    await expect(chat).toContainText('已经确认的预约要保留')
    await expect(mailbox).toContainText('已沟通')
    await click('查看任务', '拟写变更')
    await dialog.getByRole('button', { name: /v2/ }).click()
    await expect(page.locator('#proposal-days')).not.toBeEditable()
  } else {
    await click('本轮覆盖', '查看当前需求', '申请变更')
    await dialog.getByRole('checkbox', { name: '同步调整预约上限' }).check()
    await dialog.locator('#proposal-days').fill(String(days))
    await click('用新规则填写拟议描述')
  }
  await expect(dialog.locator('#proposal-description')).toHaveValue(new RegExp('第 ' + days + ' 天'))
  await dialog.locator('#proposal-title').fill('假期座位预订范围')
  await dialog.locator('#proposal-reason').fill('假期调整座位预订周期')
  await dialog.locator('#proposal-impact').fill('调整日期选择器和查询、创建预约的两条边界。')
  await click('提交申请')
  const delta = page.getByRole('region', { name: '预约上限变化' })
  await expect(delta).toContainText('第 ' + days + ' 天仍可查询')
  await expect(delta).toContainText('第 ' + (days + 1) + ' 天返回 422')
  const change = Number(new URL(page.url()).searchParams.get('requestId'))
  assert(change > 0)
  if (clientTasks) {
    await expect(mailbox).toContainText('待审批')
    await click('王经理来信', '查看待审申请')
  }
  await click('批准变更')
  await expect(dialog).toContainText('第 ' + days + ' 天仍可查询')
  await click('确认批准')
  if (clientTasks) {
    await expect(mailbox).toContainText('待关联')
    await click('查看任务', '关联边界用例')
  } else await click('核对新版覆盖')
  await expect(detail).toContainText('需求版本 v3')
  await expect(detail).toContainText('未覆盖')
  await link()
  await expect(detail).toContainText('预约上限已变更')
  if (clientTasks) {
    await expect(mailbox).toContainText('待复测')
    await click('查看任务', '前往复测')
  } else await click('前往验收')
  await expect(report).toContainText(first.runId)
  await expect(rules).toContainText('旧规则')
  await click('查看用例')
  await expect(page.getByRole('region', { name: '验收用例' })).toContainText(
    '第 ' + days + ' 天仍可查询',
  )
  await click('返回报告', '设为基准')
  const last = await verify(days, change)
  assert.notEqual(first.runId, last.runId)
  if (clientTasks) {
    await expect(mailbox).toContainText('待复测')
    await click('查看任务')
    await expect(dialog.getByRole('button', { name: '向王经理交付' })).toHaveCount(0)
    await page.keyboard.press('Escape')
    await expect(dialog).toHaveCount(0)
  }
  if (practice) await expect(task).toContainText('练习完成')
  await click('与基准对比')
  await expect(dialog).toContainText('修复 0 项')
  await expect(dialog).toContainText('退化 0 项')
  await expect(dialog.getByText('验收规则变化', { exact: true })).toHaveCount(2)
  await expect(dialog).toContainText(first.checks[0].expected)
  await expect(dialog).toContainText(last.checks[1].expected)
  return new URL(page.url())
}
