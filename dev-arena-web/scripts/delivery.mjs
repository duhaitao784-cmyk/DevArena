// @ts-check
import assert from 'node:assert/strict'
import { expect } from '@playwright/test'

/**
 * 使用一次性演示库。查询上限先改为 10 天，创建仍是 7 天。只有修复创建入口后才能交付。
 * @param {import('@playwright/test').Page} page
 * @param {(query:number,create:number)=>void} deploy
 */
export async function exerciseDelivery(page, deploy) {
  const click = (/** @type {string} */ name) => page.getByRole('button', { name, exact: true }).click()
  const dialog = page.getByRole('dialog', { name: '王经理来信' })
  const proof = page.getByRole('region', { name: '甲方交付回执' })
  const mailbox = page.getByRole('complementary', { name: '王经理来信' })
  const report = page.getByRole('article', { name: '验收报告' })
  await page.keyboard.press('Escape')
  await expect(page.getByRole('dialog')).toHaveCount(0)
  await click('查看任务')
  await dialog.getByText('演示版如何模拟返工与重交？').click()
  const terminal = dialog.getByRole('combobox', { name: '终端' })
  await terminal.selectOption('powershell')
  await expect(dialog).toContainText("DEVARENA_SAMPLE_CREATE_DAYS = '7'")
  await expect(dialog).toContainText("DEVARENA_SAMPLE_CREATE_DAYS = '10'")
  await terminal.selectOption('sh')
  await expect(dialog).toContainText('DEVARENA_SAMPLE_QUERY_DAYS=10 DEVARENA_SAMPLE_CREATE_DAYS=7')
  await page.keyboard.press('Escape')
  await expect(dialog).toHaveCount(0)
  for (const creation of [7, 10]) {
    const fixed = creation === 10
    deploy(10, creation)
    const [connection] = await Promise.all([
      page.waitForResponse((r) => r.url().endsWith('/integration/check')),
      click('检查连接'),
    ])
    assert.equal((await connection.json()).manifest.applicationVersion, '0.3.0-q10-c' + creation)
    await click('开始验收')
    const [response] = await Promise.all([
      page.waitForResponse((r) => r.url().endsWith('/acceptance/run')),
      click('确认验收'),
    ])
    const data = await response.json()
    assert.equal(data.passed, 15)
    assert.equal(data.cleanup.status, 'VERIFIED')
    await expect(report).toContainText(data.runId)
    await expect(mailbox).toContainText('待交付')
    await click('核对交付任务')
    await expect(dialog).toContainText('创建并清理测试预约')
    await expect(dialog.getByRole('checkbox', { name: /真实模型/ })).toHaveCount(0)
    const [reply] = await Promise.all([
      page.waitForResponse((r) => r.url().endsWith('/deliver')),
      click(fixed ? '再次向王经理交付' : '向王经理交付'),
    ])
    assert.deepEqual(reply.request().postDataJSON(), { runId: data.runId })
    const result = await reply.json()
    assert.equal(result.stage, fixed ? 'DELIVERED' : 'REWORK')
    const { feedback, inspection, status, attempt, runId } = result.lastDelivery
    assert.equal(runId, data.runId)
    assert.equal(attempt, fixed ? 2 : 1)
    assert.equal(feedback.source, 'DEMO')
    assert.equal(feedback.focus, fixed ? 'ACCEPTED' : 'LAST_CREATE')
    assert.equal(inspection.cleanup.status, fixed ? 'VERIFIED' : 'NOT_NEEDED')
    assert.equal(inspection.checks.length, 6)
    await expect(proof).toContainText(feedback.message)
    await expect(proof).toContainText('未验证旧单兼容性')
    console.log('平台 15 / 15，第', attempt, '次交付', status, feedback.message)
    if (!fixed) {
      await expect(proof).toContainText('OUTSIDE_BOOKING_WINDOW')
      await expect(mailbox).toContainText('需要返工')
      await expect(dialog.getByRole('button', { name: /向王经理交付/ })).toHaveCount(0)
      await click('前往复测')
      await expect(dialog).toHaveCount(0)
    } else {
      assert(inspection.checks.every((/** @type {{status:string}} */ c) => c.status === 'PASSED'))
      await expect(mailbox).toContainText('恢复常规预约')
      await expect(proof).toContainText('王经理 · 验收通过')
      await expect(proof).toContainText('上次没通过的「最后一天订座」，这次通过了')
      await expect(proof).toContainText('清理已确认')
      await click('上一次')
      await expect(proof).toContainText('第 1 次交付')
      await expect(proof).toContainText('超出预约范围')
      await click('下一次')
      await expect(proof).toContainText('第 2 次交付')
      await page.keyboard.press('Escape')
      await expect(dialog).toHaveCount(0)
      await click('查看甲方反馈')
      await expect(proof).toContainText('第 2 次交付')
    }
  }
  return new URL(page.url())
}

/** @param {import('@playwright/test').Page} page */
export async function checkDeliveryHistory(page) {
  await page.getByRole('button', { name: '查看任务', exact: true }).click()
  const dialog = page.getByRole('dialog', { name: '王经理来信' })
  await dialog.getByRole('button', { name: /寒假提前订座/ }).click()
  const proof = page.getByRole('region', { name: '甲方交付回执' })
  await expect(proof).toContainText('王经理 · 验收通过')
  await expect(proof).toContainText('第 2 次交付')
  await proof.getByRole('button', { name: '上一次' }).click()
  await expect(proof).toContainText('第 1 次交付')
  await expect(proof).toContainText('OUTSIDE_BOOKING_WINDOW')
}
