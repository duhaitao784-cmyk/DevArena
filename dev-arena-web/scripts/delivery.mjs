// @ts-check
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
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
    if (fixed) {
      await click('交付前复习')
      await runRegression(page, data, true)
      await expect(dialog).toBeVisible()
      await expect(mailbox).toContainText('待交付')
    }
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
      await page.keyboard.press('Escape')
      await expect(dialog).toHaveCount(0)
    }
    await reviewAttempt(page, data, fixed)
    if (!fixed) await expect(mailbox).toContainText('需要返工')
  }
  return new URL(page.url())
}

/**
 * @param {import('@playwright/test').Page} page
 * @param {import('../src/acceptance').Report} acceptance
 * @param {boolean} fixed
 */
async function reviewAttempt(page, acceptance, fixed) {
  const click = (/** @type {string} */ name) => page.getByRole('button', { name, exact: true }).click()
  const previous = page.url()
  await click('项目复盘')
  const stats = page.getByRole('region', { name: '甲方交付表现' })
  await expect(stats).toContainText('首次通过率0%')
  await expect(stats).toContainText(fixed ? '最终通过率100%' : '最终通过率0%')
  await expect(stats).toContainText(fixed ? '第 2 次已通过' : '尚无通过证据')
  await click('第 1 次未通过')
  const modal = page.getByRole('dialog', { name: '核对交付回执' })
  await expect(modal).toContainText('OUTSIDE_BOOKING_WINDOW')
  await page.keyboard.press('Escape')
  await expect(modal).toHaveCount(0)
  if (fixed) {
    await click('交付时间线')
    const detail = page.getByRole('region', { name: '事件详情' })
    await expect(detail).toContainText('OUTSIDE_BOOKING_WINDOW')
    await page
      .getByRole('region', { name: '事件列表' })
      .getByRole('button', { name: /第 2 次交付/ })
      .click()
    await expect(detail).toContainText('王经理 · 验收通过')
  }
  await click('AI 评审')
  await click('发起评审')
  const [response] = await Promise.all([
    page.waitForResponse((r) => r.url().endsWith('/review/feedback')),
    click('生成本地评审'),
  ])
  const report = await response.json()
  assert.equal(report.mode, 'DEMO')
  assert.equal(report.delivery.performance.totals.resolved, Number(fixed))
  assert.equal(report.delivery.practice.check, 'LAST_CREATE')
  assert.equal(report.delivery.practice.taskId, report.delivery.taskId)
  assert.equal(report.delivery.practice.state, fixed ? 'VERIFIED' : 'PENDING')
  await expect(page).toHaveURL(/reportId=/)
  const advice = page.getByRole('region', { name: '交付练习建议' })
  await expect(advice).toContainText(fixed ? '把返工项补成回归测试' : '复现并修复返工项')
  await expect(advice).toContainText('第 10 天同一空位')
  console.log('本地评审', report.delivery.evidence, report.delivery.goal)
  if (!fixed) {
    await advice.getByRole('button', { name: '开始回归练习' }).click()
    await runRegression(page, acceptance, false)
  } else {
    await click('评审对比')
    const pair = page.getByRole('region', { name: '交付表现对比' })
    await expect(pair).toContainText('复现并修复返工项')
    await expect(pair).toContainText('把返工项补成回归测试')
    const [file] = await Promise.all([page.waitForEvent('download'), click('导出 Markdown')])
    const document = await readFile(await file.path(), 'utf8')
    assert(document.includes('问题已解决 0 / 1') && document.includes('问题已解决 1 / 1'))
  }
  await page.goto(previous)
  await expect(page.getByRole('button', { name: '检查连接', exact: true })).toBeVisible()
}

/**
 * 专项复测沿用最近全量报告的规则和接入版本，使用独立执行编号，只查空位和试订。
 * @param {import('@playwright/test').Page} page
 * @param {import('../src/acceptance').Report} acceptance
 * @param {boolean} fixed
 */
async function runRegression(page, acceptance, fixed) {
  const dialog = page.getByRole('dialog', { name: '回归练习' })
  await dialog.getByRole('button', { name: '执行专项复测' }).click()
  const [response] = await Promise.all([
    page.waitForResponse((r) => /\/regressions\/\d+\/LAST_CREATE\/run$/.test(r.url())),
    dialog.getByRole('button', { name: '确认执行复测' }).click(),
  ])
  const run = await response.json()
  assert.notEqual(run.runId, acceptance.runId)
  assert.equal(run.projectId, acceptance.projectId)
  assert.equal(run.check, 'LAST_CREATE')
  assert.deepEqual(response.request().postDataJSON(), {
    runId: run.runId,
    failedAttempt: 1,
    ruleChangeId: acceptance.ruleChangeId,
    integrationVersion: acceptance.integrationVersion,
  })
  assert.equal(run.maxDaysAhead, 10)
  assert.equal(run.ruleChangeId, acceptance.ruleChangeId)
  assert.equal(run.integrationVersion, acceptance.integrationVersion)
  assert.equal(run.applicationVersion, acceptance.applicationVersion)
  assert.equal(run.attempt, fixed ? 2 : 1)
  assert.equal(run.status, fixed ? 'PASSED' : 'FAILED')
  const { checks, cleanup } = run.inspection
  assert.deepEqual(
    checks.map((/** @type {{id:string}} */ c) => c.id),
    ['LAST_QUERY', 'LAST_CREATE'],
  )
  assert.equal(checks[0].status, 'PASSED')
  assert.equal(checks[1].status, run.status)
  assert.equal(cleanup.status, fixed ? 'VERIFIED' : 'NOT_NEEDED')
  const receipt = dialog.getByRole('region', { name: '练习回执' })
  await expect(receipt).toContainText(run.runId)
  await expect(receipt).toContainText(fixed ? '清理已确认' : 'OUTSIDE_BOOKING_WINDOW')
  console.log('第', run.attempt, '次专项复测', run.status, cleanup.status)
  await page.keyboard.press('Escape')
  await expect(dialog).toHaveCount(0)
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
  await page.keyboard.press('Escape')
  await expect(dialog).toHaveCount(0)
  const click = (/** @type {string} */ name) => page.getByRole('button', { name, exact: true }).click()
  await click('项目复盘')
  await expect(page.getByRole('region', { name: '甲方交付表现' })).toContainText('第 2 次已通过')
  await click('项目错题本')
  const practice = page.getByRole('dialog', { name: '回归练习' })
  const [response] = await Promise.all([
    page.waitForResponse((r) => /\/regressions\/\d+\/LAST_CREATE\/runs(?:\?|$)/.test(r.url())),
    practice.getByRole('button', { name: '练习历史' }).click(),
  ])
  const [latest, first, extra] = await response.json()
  assert.equal(extra, undefined)
  assert.equal(latest.status, 'PASSED')
  assert.equal(latest.applicationVersion, '0.3.0-q10-c10')
  assert.equal(latest.inspection.cleanup.status, 'VERIFIED')
  assert.equal(first.status, 'FAILED')
  assert.equal(first.applicationVersion, '0.3.0-q10-c7')
  assert.equal(first.inspection.checks[1].code, 'OUTSIDE_BOOKING_WINDOW')
  const history = practice.getByRole('region', { name: '练习历史' })
  await history.getByRole('button', { name: new RegExp(first.runId) }).click()
  const practiceReceipt = practice.getByRole('region', { name: '练习回执' })
  await expect(practiceReceipt).toContainText(first.runId)
  await expect(practiceReceipt).toContainText('OUTSIDE_BOOKING_WINDOW')
  await page.keyboard.press('Escape')
  await expect(practice).toHaveCount(0)
  await click('评审对比')
  const pair = page.getByRole('region', { name: '交付表现对比' })
  await expect(pair).toContainText('把返工项补成回归测试')
  await pair.getByRole('button', { name: '回看前一次评审' }).click()
  await expect(page.getByRole('region', { name: '交付练习建议' })).toContainText('复现并修复返工项')
}
