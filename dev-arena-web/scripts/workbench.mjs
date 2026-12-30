// @ts-check
// 由 backend-audit 提供全新的 demo,mysql 实例和学员应用。所有业务写入都由浏览器操作触发。
import assert from 'node:assert/strict'
import { mkdtemp, readFile, realpath, rm } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { chromium, expect } from '@playwright/test'
import { build, preview } from 'vite'

/** @param {string} backend @param {string} learner */
export async function checkWorkbench(backend, learner) {
  for (const origin of [backend, learner]) assert.match(origin, /^http:\/\/127\.0\.0\.1:\d+$/)
  const temp = await realpath(tmpdir())
  const outDir = await mkdtemp(join(temp, 'devarena-workbench-'))
  /** @type {import('vite').InlineConfig} */
  const config = {
    root: fileURLToPath(new URL('../', import.meta.url)),
    envFile: false,
    define: { 'import.meta.env.VITE_API_ORIGIN': '""' },
    build: { outDir, emptyOutDir: false },
    preview: {
      host: '127.0.0.1',
      port: 0,
      strictPort: true,
      proxy: { '/api/v1/': { target: backend } },
    },
    logLevel: 'error',
  }
  try {
    await build(config)
    const web = await preview(config)
    try {
      await checkBrowser(web.resolvedUrls?.local[0], (page) => exercise(page, learner))
    } finally {
      await web.close()
    }
  } finally {
    assert.equal(dirname(outDir), temp)
    assert.equal(await realpath(outDir), outDir)
    await rm(outDir, { recursive: true, maxRetries: 3 })
  }
}

/**
 * 只连接测试进程启动的同源工作台。开发机的浏览器和模型配置不参与验收。
 * @template T
 * @param {string | undefined} url
 * @param {(page: import('@playwright/test').Page) => Promise<T>} check
 */
export async function checkBrowser(url, check) {
  assert(url && /^http:\/\/127\.0\.0\.1:\d+\/$/.test(url))
  const browser = await chromium.launch({
    channel: process.platform === 'win32' ? 'msedge' : undefined,
  })
  try {
    const page = await browser.newPage({
      baseURL: url,
      locale: 'zh-CN',
      reducedMotion: 'reduce',
      serviceWorkers: 'block',
    })
    page.setDefaultTimeout(12000)
    /** @type {string[]} */
    const issues = []
    page.on('pageerror', (error) => issues.push(error.message))
    page.on('response', (response) => {
      if (response.status() >= 400)
        issues.push(response.status() + ' ' + new URL(response.url()).pathname)
    })
    // 即使开发机配置了跨域 API，也不允许测试页面访问其他服务。
    await page.context().route('**/*', (route) => {
      if (route.request().url().startsWith(url)) return route.continue()
      issues.push('工作台请求了其他来源')
      return route.abort()
    })
    let result
    try {
      result = await check(page)
    } finally {
      // 断言失败时也等收到真实回包再关闭浏览器，确保外层能清理临时数据库。
      await page.unrouteAll({ behavior: 'wait' })
    }
    assert.deepEqual(issues, [])
    return result
  } finally {
    await browser.close()
  }
}

/** @param {import('@playwright/test').Page} page @param {string} [learner] */
export async function exercise(page, learner) {
  const button = (/** @type {string} */ name) => page.getByRole('button', { name, exact: true })
  const click = async (/** @type {string[]} */ ...names) => {
    for (const name of names) await button(name).click()
  }
  const param = (/** @type {string} */ key) => {
    const id = new URL(page.url()).searchParams.get(key)
    assert(id, '缺少 ' + key)
    return id
  }
  const download = async () => {
    const [file] = await Promise.all([page.waitForEvent('download'), click('导出 Markdown')])
    const text = await readFile(await file.path(), 'utf8')
    return { name: file.suggestedFilename(), text }
  }
  /** @type {string[]} */
  const writes = []
  page.on('request', (request) => {
    if (request.method() !== 'GET') writes.push(request.method() + ' ' + new URL(request.url()).pathname)
  })
  const dialog = page.getByRole('dialog')
  const result = page.getByRole('article', { name: '验收报告' })
  const current = page.getByRole('region', { name: '当前需求验证' })
  const detail = page.getByRole('article', { name: '需求覆盖详情' })
  const score = page.getByRole('region', { name: '项目评分结果' })
  const linkCases = async () => {
    await click('关联用例', '选中推荐')
    await expect(dialog.getByRole('checkbox', { checked: true })).toHaveCount(2)
    await click('保存关联')
    await expect(dialog).toHaveCount(0)
    await expect(detail).toContainText('待验收')
  }
  const assess = async () => {
    await click('发起评审')
    if (!learner) await expect(page.getByRole('radio', { name: '真实模型' })).toHaveCount(0)
    await click('生成本地评审')
    await expect(page).toHaveURL(/reportId=/)
    return param('reportId')
  }
  console.log('1. 建立项目，访谈、提取并确认预约窗口')
  if (learner) await page.goto('/scenarios/study-room')
  else await expect(page).toHaveURL('/scenarios/study-room')
  await page.getByRole('link', { name: '新建项目' }).click()
  await page.getByRole('textbox', { name: '项目名称' }).fill('自习室 · 预约窗口复测')
  await click('创建项目')
  await expect(page).toHaveURL(/\/projects\/\d+$/)
  const id = new URL(page.url()).pathname.split('/').pop()
  const api = '/api/v1/projects/' + id
  const question = page.locator('#question')
  await question.fill('最多可以提前几天预约？')
  await click('发送问题')
  await expect(page.getByText('已保存', { exact: true })).toBeVisible()
  const draft = '门店如何处理重复提交？'
  await question.fill(draft)
  await click('分析需求', '提取需求', '核对问答')
  await expect(page.locator('.exchange mark')).toContainText('第 7 天')
  await click('打开来源会话')
  await expect(question).toHaveValue(draft)
  await page.goBack()
  await click('草稿 1', '确认需求', '确认通过', '查看需求覆盖')
  await expect(detail).toContainText('需求版本 v2')
  const requirement = param('requirementId')
  await linkCases()

  console.log('2. 绑定学员应用，执行 15 项验收并核对 v2 快照')
  await click('前往验收')
  const address = page.getByLabel('应用地址')
  if (learner) await address.fill(learner)
  else {
    await expect(address).toHaveValue('http://127.0.0.1:8081')
    await expect(address).not.toBeEditable()
  }
  await click('绑定应用', '检查连接', '开始验收', '确认验收')
  await expect(result).toContainText('15 / 15')
  await expect(result).toContainText('清理已确认')
  await expect(current).toContainText('1 / 1 条通过')
  const original = param('runId')
  await click('本轮覆盖')
  await expect(detail).toContainText('当时版本 v2')
  await expect(detail).toContainText('关联用例全部通过')
  await click('查看当前需求', '申请变更')
  await page
    .locator('#proposal-description')
    .fill('按门店当地日期计算，从今天到第 7 天都可以预约，超出第 7 天的请求应拒绝。')
  await page.locator('#proposal-reason').fill('明确预约窗口以外的处理方式')
  await page.locator('#proposal-impact').fill('客户端需提示最晚可选日期')
  await click('提交申请', '批准变更', '确认批准')
  const change = param('requestId')
  await click('核对新版覆盖')
  await expect(detail).toContainText('需求版本 v3')
  await expect(detail).toContainText('未覆盖')
  await linkCases()
  await expect(detail).toContainText('需求版本已变化')
  await click('前往验收')
  await expect(result).toContainText(original)
  await expect(current).toContainText('1 条待验收')
  await expect(current).toContainText('v3')

  console.log('3. 保存待评报告，从评审逐步回查并返回同一份报告')
  await click('项目复盘', '项目评分')
  await expect(score).toContainText('当前分数区间')
  await click('打开 AI 评审')
  const before = await assess()
  const reportAddress = page.url()
  await click('查看当前需求覆盖', '前往验收')
  await expect(current).toContainText('1 条待验收')
  await page.goBack()
  await expect(detail).toContainText('需求版本 v3')
  await page.goBack()
  await expect(page).toHaveURL(reportAddress)
  await page.goForward()
  await expect(detail).toContainText('需求版本 v3')
  await page.goForward()
  await expect(result).toContainText(original)

  console.log('4. 复测 v3，丢弃一次成功回包后仅从历史恢复')
  // 请求真实到达后端，等待完整回执后才模拟断线。核对恢复的正是丢失的那一轮。
  let recovered = ''
  let interrupted
  await page.route(
    api + '/acceptance/run',
    async (route) => {
      try {
        const response = await route.fetch({ maxRedirects: 0 })
        assert(response.ok(), '复测未成功，无法验证回包丢失后的恢复')
        recovered = (await response.json()).runId
      } catch (error) {
        interrupted = error
      }
      await route.abort()
    },
    { times: 1 },
  )
  await click('开始验收', '确认验收')
  await expect(page.getByRole('alert').filter({ hasText: '本轮结果尚未确认' })).toBeVisible({
    timeout: 12000,
  })
  if (interrupted) throw interrupted
  assert(recovered && original !== recovered)
  await expect(button('开始验收')).toBeDisabled()
  await click('回查验收历史')
  await expect(result).toContainText(recovered)
  await expect(result).toContainText('清理已确认')
  await click('我已核对')
  await expect(current).toContainText('1 / 1 条通过')
  await click('本轮覆盖')
  await expect(detail).toContainText('当时版本 v3')
  await expect(detail).toContainText('关联用例全部通过')
  await page.getByRole('button', { name: /原始报告/ }).click()
  await click('演练预检')

  console.log('5. 按新验收编号演练重复提交、并发抢座和通知延迟')
  /** @type {string[]} */
  const runs = []
  for (const [title, evidence] of Object.entries({
    重复提交: 'RETRY_VERIFIED',
    并发抢座: 'RACE_VERIFIED',
    通知延迟: 'NOTIFICATION_DELAY_VERIFIED',
  })) {
    if (runs.length) await click('演练任务')
    await page.getByRole('button', { name: new RegExp(title) }).click()
    await expect(page.getByText(recovered, { exact: true })).toBeVisible()
    await click('开始演练', '确认演练')
    await expect(page.getByText(evidence, { exact: false })).toBeVisible({ timeout: 12000 })
    await expect(page.getByText('清理已确认', { exact: true })).toBeVisible()
    runs.push(param('runId'))
  }
  assert.equal(new Set(runs).size, 3)
  await click('综合复盘')
  const summary = await download()
  assert.equal(summary.name, 'project-' + id + '-incident-review.md')
  for (const marker of [recovered, ...runs, '通过 3 题']) assert(summary.text.includes(marker))

  console.log('6. 核对时间线、正式成绩、评审对比和两份 Markdown')
  await click('项目复盘', '事件时间线')
  await page.getByRole('combobox', { name: '事件类型' }).click()
  await page.getByRole('option', { name: '自动验收', exact: true }).click()
  await expect(page.locator('.ledger .event')).toHaveCount(2)
  await click('项目评分')
  await expect(score).toContainText('正式得分')
  await click('AI 评审')
  const after = await assess()
  assert.notEqual(before, after)
  await click('评审对比')
  await expect(page).toHaveURL(/toReportId=/)
  const pair = page.url()
  assert.equal(param('fromReportId'), before)
  assert.equal(param('toReportId'), after)
  await page.reload()
  await expect(page).toHaveURL(pair)
  await expect(button('有进步 2')).toBeVisible()
  const comparison = await download()
  assert.equal(comparison.name, 'project-' + id + '-review-comparison.md')
  for (const marker of [
    before,
    after,
    '60.00 至 100.00 分',
    '正式成绩 100.00 分',
    '当前需求版本验证',
    '故障演练结果',
  ])
    assert(comparison.text.includes(marker))

  // 独立回读数据库中保存的汇总与报告，防止页面复用上次结果或多发写请求。
  const review = await page.request.get(api + '/review')
  const reports = await page.request.get(api + '/review/reports')
  assert(review.ok() && reports.ok())
  const saved = await review.json()
  assert.deepEqual(saved.interviews, { conversations: 1, turns: 1, analyzed: 1, pending: 0 })
  assert.equal(saved.requirements.confirmedWithSource, 1)
  assert.equal(saved.changes.approved, 1)
  assert.deepEqual(saved.history, {
    acceptanceRuns: 2,
    incidentRuns: 3,
    acceptanceCleanupReviews: 0,
    incidentCleanupReviews: 0,
  })
  assert.equal(saved.verification.incidents.acceptanceRunId, recovered)
  assert.equal(saved.verification.incidents.passed, 3)
  assert.equal(saved.verification.coverage.passed, 1)
  assert.deepEqual(saved.findings, [])
  expect((await reports.json()).reports).toEqual([
    expect.objectContaining({ reportId: after, mode: 'DEMO', score: 100, status: 'SCORED' }),
    expect.objectContaining({
      reportId: before,
      mode: 'DEMO',
      range: { minimum: 60, maximum: 100 },
      status: 'PARTIAL',
    }),
  ])
  const post = 'POST ' + api
  const mapping = 'PUT ' + api + '/requirements/' + requirement + '/acceptance-cases'
  assert.deepEqual(writes, [
    'POST /api/v1/projects',
    'POST /api/v1/chat/stream',
    post + '/requirements/extract',
    post + '/requirements/' + requirement + '/confirm',
    mapping,
    'PUT ' + api + '/integration',
    post + '/integration/check',
    post + '/acceptance/run',
    post + '/change-requests',
    post + '/change-requests/' + change + '/approve',
    mapping,
    post + '/review/feedback',
    post + '/acceptance/run',
    post + '/incidents/booking-01/run',
    post + '/incidents/booking-02/run',
    post + '/incidents/booking-03/run',
    post + '/review/feedback',
  ])
  console.log('已核对 17 次写请求，2 轮验收、3 项演练、2 份本地评审，无重复提交。')
  return pair
}
