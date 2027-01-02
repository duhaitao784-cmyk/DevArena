// @ts-check
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { randomUUID } from 'node:crypto'
import { readFile } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'
import { expect } from '@playwright/test'
import { checkBrowser, exercise } from './workbench.mjs'
import { exerciseWindowChange } from './window-change.mjs'
import { exerciseDelivery, checkDeliveryHistory } from './delivery.mjs'

// 始终使用本次生成的项目名、Docker 分配的回环端口和全新卷。拒绝复用开发实例。
const name = 'devarena-check-' + randomUUID()
const cwd = fileURLToPath(new URL('../../', import.meta.url))
const practice = process.argv.includes('--practice')
const delivery = process.argv.includes('--client-delivery')
const clientTasks = process.argv.includes('--client-tasks') || delivery
let queryDays = 7,
  createDays = 7
const target = process.argv.find((arg) => arg.startsWith('--days='))
if (clientTasks) assert(!practice && !target, '来信示例请单独运行 npm run test:demo -- --client-tasks')
const days = clientTasks ? 10 : target ? Number(target.slice(7)) : undefined
if (days !== undefined) {
  assert(
    Number.isInteger(days) && days >= 1 && days <= 30 && days !== 7,
    '请指定与默认值 7 不同的 1 至 30 的整数天数',
  )
  assert(!process.argv.includes('--partial') && !process.argv.includes('--solved'), '--days 请单独使用')
}
const partial = practice && process.argv.includes('--partial')
const initial = practice && !days && !process.argv.includes('--solved')
const files = ['-f', 'compose.yaml']
if (practice) files.push('-f', 'compose.practice.yaml')
/** @param {string[]} args @param {boolean} [capture] */
function compose(args, capture = false) {
  return execFileSync('docker', ['compose', '-p', name, ...files, ...args], {
    cwd,
    env: {
      ...process.env,
      COMPOSE_DISABLE_ENV_FILE: '1',
      DEVARENA_DEMO_PORT: '0',
      DEVARENA_PRACTICE_PORT: '0',
      DEVARENA_SAMPLE_QUERY_DAYS: String(queryDays),
      DEVARENA_SAMPLE_CREATE_DAYS: String(createDays),
    },
    windowsHide: true,
    encoding: 'utf8',
    stdio: ['ignore', capture ? 'pipe' : 'inherit', 'inherit'],
  })
}

const config = JSON.parse(compose(['config', '--format', 'json'], true))
assert.equal(config.name, name)
for (const [key, volume] of Object.entries(config.volumes)) {
  assert(!volume.external && volume.name === name + '_' + key)
}
const { services } = config
for (const [service, settings] of Object.entries(services)) {
  if (service !== 'web') assert(!settings.ports?.length)
}
assert.equal(services.web.ports.length, 1)
assert.equal(services.web.ports[0].host_ip, '127.0.0.1')
assert.equal(services.web.ports[0].published, '0')
assert.equal(services['study-room'].build.target, practice ? 'starter' : 'learner')
assert.equal(services['tea-shop'].build.target, 'learner')
assert.equal(services.server.environment.SPRING_PROFILES_ACTIVE, 'demo,mysql')
assert.equal(services.server.environment.SPRING_AI_MODEL_CHAT, 'none')
assert.equal(services.server.environment.DEVARENA_DB_HOST, 'mysql')
assert.equal(compose(['ps', '-aq'], true).trim(), '')

function start(build = false) {
  compose(['up', build ? '--build' : '--no-build', '-d', '--wait', '--wait-timeout', '180'])
  const address = compose(['port', 'web', '8088'], true).trim()
  assert.match(address, /^127\.0\.0\.1:\d+$/)
  return 'http://' + address + '/'
}

/** @param {import('@playwright/test').Page} page */
async function checkDemo(page) {
  const button = (/** @type {string} */ name) => page.getByRole('button', { name, exact: true })
  const link = (/** @type {string} */ name) => page.getByRole('link', { name, exact: true })
  await page.goto('/')
  await expect(page).toHaveURL('/scenarios')
  // The SPA route shares its name with the static directory of scenario covers.
  const home = await page.reload()
  assert.equal(home?.status(), 200)
  await expect(page).toHaveURL('/scenarios')
  await expect(page.getByText(practice ? 'Java 实战 · 学员应用' : '本地演示 · 参考应用')).toBeVisible()
  if (!practice) {
    await link('如何开始 Java 实战').click()
    await expect(page.locator('#java-practice[open]')).toContainText(
      'compose.practice.yaml up -d --build --wait',
    )
    await expect(button('复制实战启动命令')).toBeVisible()
    await expect(link('Java 实战工作台（默认 8091）')).toHaveAttribute(
      'href',
      'http://127.0.0.1:8091/guide#study-room',
    )
    await page.goBack()
  }
  await link('自习室五步练习').click()
  const guide = page.locator('#study-room')
  await expect(guide).toContainText('保留预填地址，点「绑定应用」')
  if (practice) {
    await expect(guide).toContainText('BookingWindow.java')
    await expect(guide.getByRole('button', { name: '复制重建命令' })).toBeVisible()
  } else {
    await expect(guide).not.toContainText('BookingWindow.java')
  }
  await link('打开自习室场景').click()
  await expect(link('新建项目')).toBeVisible()
  if (days) {
    const url = await exerciseWindowChange(page, days, practice, clientTasks)
    if (!delivery) return url
    return exerciseDelivery(page, (query, create) => {
      queryDays = query
      createDays = create
      compose(['up', '-d', '--no-deps', '--no-build', '--wait', '--wait-timeout', '120', 'study-room'])
    })
  }
  const task = page.getByRole('region', { name: '预约窗口练习' })
  if (initial) {
    await link('新建项目').click()
    await page.getByRole('textbox', { name: '项目名称' }).fill('Java 实战 · 预约窗口')
    await button('创建项目').click()
    await expect(task).toContainText('绑定学员应用')
    await page.locator('#question').fill('能不能预约下个月的座位？')
    await button('发送问题').click()
    await expect(page.getByText('已保存', { exact: true })).toBeVisible()
    await expect(page.getByRole('region', { name: '项目访谈' })).toContainText('第 7 天')
    const dialog = page.getByRole('dialog')
    await button('练习步骤').click()
    await expect(dialog).toContainText('BookingWindowExercise')
    await expect(dialog).toContainText('compose.practice.yaml')
    await page.keyboard.press('Escape')
    await expect(dialog).toHaveCount(0)
    await button('分级提示').click()
    await expect(dialog).toContainText('提示 1')
    await expect(dialog).not.toContainText('提示 2')
    await button('下一条提示').click()
    await expect(dialog).toContainText('提示 2')
    await expect(dialog).not.toContainText('plusDays')
    await button('返回练习').click()
    await button('前往验收').click()
    await button('分级提示').click()
    await expect(dialog).toContainText('提示 2')
    await button('下一条提示').click()
    await expect(dialog).toContainText('plusDays')
    await expect(button('下一条提示')).toHaveCount(0)
    await button('返回练习').click()
    await button('绑定应用').click()
    await expect(task).toContainText('读取当前应用')
    await button('检查连接').click()
    await expect(task).toContainText('复现问题')
    await expect(task).toContainText(partial ? '6 / 8' : '4 / 8')
    await button('开始验收').click()
    const [reply] = await Promise.all([
      page.waitForResponse((r) => r.url().endsWith('/acceptance/run')),
      button('确认验收').click(),
    ])
    const report = await reply.json()
    assert.equal(report.status, partial ? 'PASSED' : 'FAILED')
    assert.equal(report.passed, partial ? 15 : 14)
    assert.equal(report.total, 15)
    assert.equal(report.cleanup.status, 'VERIFIED')
    assert.equal(report.applicationVersion, '1.3.5')
    assert.equal(report.maxDaysAhead, 7)
    assert.equal(report.ruleChangeId, 0)
    assert.equal(report.bookingWindow.suiteVersion, '2')
    assert.equal(report.bookingWindow.maxDaysAhead, 7)
    assert.equal(report.bookingWindow.results.PAST_TODAY, 'FAILED')
    assert.equal(report.bookingWindow.results.FIRST_OUTSIDE, partial ? 'PASSED' : 'FAILED')
    if (!partial) {
      const failed = report.checks.find((/** @type {{status: string}} */ c) => c.status === 'FAILED')
      assert.equal(failed?.id, 'OUTSIDE_WINDOW')
      assert.equal(failed.code, 'EXPECTED_REJECTION')
      await expect(page.locator('.check[open]')).toContainText('BookingWindowExercise')
    }
    await expect(task).toContainText('查看未通过的自测')
    await expect(task).not.toContainText('练习完成')
    await expect(page.getByRole('complementary', { name: '王经理来信' })).toHaveCount(0)
    await expect(page.locator('.self-tests li')).toHaveCount(8)
    const [file] = await Promise.all([page.waitForEvent('download'), button('下载报告').click()])
    const copy = JSON.parse(await readFile(await file.path(), 'utf8'))
    assert.deepEqual(copy.bookingWindow, report.bookingWindow)
    await expect(page).toHaveURL(/runId=/)
    return new URL(page.url())
  }
  const pair = await exercise(page)
  await button('接入验收').click()
  if (practice) {
    await expect(task).toContainText('练习完成')
    await expect(page.locator('.self-tests')).toContainText('8 / 8')
  } else {
    await expect(page.getByRole('heading', { name: '参考应用' })).toBeVisible()
    await expect(task).toHaveCount(0)
    await expect(page.locator('.self-tests')).toHaveCount(0)
  }

  console.log('7. 检查茶饮店示例、演示地址和只读清单')
  await page.goto('/scenarios/tea-shop')
  await link('新建项目').click()
  await page.getByRole('textbox', { name: '项目名称' }).fill('茶饮店 · 接入检查')
  await button('创建项目').click()
  await button('接入验收').click()
  const address = page.getByLabel('应用地址')
  await expect(address).toHaveValue('http://127.0.0.1:8082')
  await expect(address).not.toBeEditable()
  await button('绑定应用').click()
  await button('检查连接').click()
  await expect(page.locator('.info')).toContainText('应用 0.2.0')
  await expect(button('开始验收')).toHaveCount(0)
  await expect(task).toHaveCount(0)
  await expect(button('更换地址')).toHaveCount(0)
  await expect(page.getByText('该场景暂未提供自动验收用例')).toBeVisible()
  return new URL(pair)
}

/** @param {import('@playwright/test').Page} page @param {URL} saved */
async function checkRestart(page, saved) {
  const button = (/** @type {string} */ name) => page.getByRole('button', { name, exact: true })
  const task = page.getByRole('region', { name: '预约窗口练习' })
  if (!initial) await button('接入验收').click()
  await expect(task).toContainText(initial ? '查看未通过的自测' : '练习完成')
  await page.setViewportSize({ width: 375, height: 812 })
  await button('切换深色').click()
  await expect(page.locator('.self-tests')).toBeVisible()
  const checkWidth = async () => {
    assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth))
  }
  await checkWidth()
  await button('重新练习').click()
  const dialog = page.getByRole('dialog')
  await expect(dialog).toContainText('不会改动本机代码')
  await expect(dialog.getByRole('radio')).toHaveCount(0)
  const [starter] = await Promise.all([
    page.waitForEvent('download'),
    dialog.getByRole('link', { name: '下载初始代码' }).click(),
  ])
  assert.equal(starter.suggestedFilename(), 'BookingWindow.java')
  const content = await readFile(await starter.path(), 'utf8')
  assert.match(content, /package com\.devarena\.studyroom;/)
  assert.match(content, /TODO[\s\S]*return true;/)
  await button('取消').click()
  await expect(dialog).toHaveCount(0)
  await button('重新练习').click()
  await button('创建重练项目').click()
  await expect(page).toHaveURL(/\/projects\/\d+$/)
  assert.notEqual(new URL(page.url()).pathname, saved.pathname)
  await expect(task).toContainText('绑定学员应用')
  await expect(task).toContainText('— / 15')
  await expect(task).not.toContainText('练习完成')
  await checkWidth()
  await button('分级提示').click()
  await expect(dialog).toContainText('提示 1')
  await expect(dialog).not.toContainText('提示 2')
  await button('返回练习').click()
  await button('前往验收').click()
  await expect(button('绑定应用')).toBeVisible()
  await expect(page.locator('.self-tests')).toHaveCount(0)
  await page.goto(saved.pathname + saved.search)
  if (initial) {
    await expect(page.locator('.self-tests')).toContainText(partial ? '6 / 8' : '4 / 8')
  } else {
    await expect(button('有进步 2')).toBeVisible()
  }
}

const cleanup = () => {
  process.off('exit', cleanup)
  compose(['down', '--volumes', '--rmi', 'local'])
}
process.once('exit', cleanup)
process.once('SIGINT', () => process.exit(130))
process.once('SIGTERM', () => process.exit(143))
try {
  console.log('启动独立演示环境', name)
  const url = start(true)
  for (const path of [
    'scenarios',
    'scenarios/',
    'guide',
    'projects',
    'scenarios/study-room-ink.webp',
    'scenarios/tea-shop-ink.webp',
  ]) {
    const response = await fetch(url + path, { redirect: 'manual', method: 'HEAD' })
    assert.equal(response.status, 200, path)
    assert.match(
      response.headers.get('content-type') ?? '',
      path.endsWith('.webp') ? /^image\/webp/ : /^text\/html/,
    )
  }
  const projects = await fetch(url + 'api/v1/projects?limit=1', { redirect: 'error' })
  assert.equal(projects.status, 200)
  assert.deepEqual(await projects.json(), [], '只允许在新演示库中创建验收项目')
  for (const path of ['dev-arena/v1/manifest', 'dev-arena/v1/mock/notifications', 'assets/missing.js']) {
    const response = await fetch(url + path, { redirect: 'error', method: 'HEAD' })
    assert.equal(response.status, 404)
  }
  const saved = await checkBrowser(url, checkDemo)
  console.log('保留数据卷，重建容器后回查已保存的报告')
  compose(['down'])
  await checkBrowser(start(), async (page) => {
    await page.goto(saved.pathname + saved.search)
    if (delivery) return checkDeliveryHistory(page)
    if (days) {
      const rules = page.getByRole('region', { name: '当前验收规则' })
      await expect(rules).toContainText('预约上限 ' + days + ' 天')
      await expect(page.getByRole('article', { name: '验收报告' })).toContainText(
        practice ? '15 / 15' : '14 / 15',
      )
      await rules.getByRole('button', { name: /CR-/ }).click()
      await expect(page.getByRole('region', { name: '预约上限变化' })).toContainText(
        '第 ' + days + ' 天仍可查询',
      )
      if (clientTasks) {
        await page.getByRole('button', { name: '王经理来信', exact: true }).click()
        const letter = page.getByRole('dialog', { name: '王经理来信' })
        await expect(letter).toContainText('待复测')
        await expect(letter).toContainText('寒假提前订座')
        await letter.getByRole('button', { name: '继续沟通' }).click()
        await expect(page.getByRole('region', { name: '项目访谈' })).toContainText(
          '已经确认的预约要保留',
        )
      }
      return
    }
    if (initial) {
      const report = page.getByRole('article', { name: '验收报告' })
      await expect(report).toContainText(partial ? '15 / 15' : '14 / 15')
      await expect(report.locator('.self-tests')).toContainText(partial ? '6 / 8' : '4 / 8')
      await expect(report).toContainText('清理已确认')
      if (!partial) await expect(report.getByRole('link', { name: '查看重建与复测步骤' })).toBeVisible()
    } else {
      await expect(page.getByRole('button', { name: '有进步 2' })).toBeVisible()
    }
    assert.equal(new URL(page.url()).search, saved.search)
    const projects = await page.request.get('/api/v1/projects?limit=3')
    assert.equal((await projects.json()).length, initial ? 1 : 2)
    if (practice) await checkRestart(page, saved)
  })
  console.log(
    delivery
      ? '王经理试订、两次单题复测、两轮批量复测、返工重交、复盘、两份评审、对比导出和重启回查通过。'
      : days
        ? '预约上限变更、边界验收、历史对比和重启回查通过。'
        : initial
          ? partial
            ? '只修上限时验收通过，自测 6 / 8，仍需修复。'
            : '初始模板验证通过。仅超出预约窗口失败，重建后仍可回看 14 / 15 报告。'
          : '本地演示通过。两项练习均保留，容器重建后仍可回看评审。',
  )
} finally {
  cleanup()
}
