// @ts-check
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { randomUUID } from 'node:crypto'
import { fileURLToPath } from 'node:url'
import { expect } from '@playwright/test'
import { checkBrowser, exercise } from './workbench.mjs'

// 始终使用本次生成的项目名、Docker 分配的回环端口和全新卷。拒绝复用开发实例。
const name = 'devarena-check-' + randomUUID()
const cwd = fileURLToPath(new URL('../../', import.meta.url))
/** @param {string[]} args @param {boolean} [capture] */
function compose(args, capture = false) {
  return execFileSync('docker', ['compose', '-p', name, '-f', 'compose.yaml', ...args], {
    cwd,
    env: { ...process.env, COMPOSE_DISABLE_ENV_FILE: '1', DEVARENA_DEMO_PORT: '0' },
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
  await expect(page.getByText('本地演示 · 无需模型密钥')).toBeVisible()
  await link('自习室五步练习').click()
  await expect(page.locator('.walkthrough')).toContainText('保留预填地址，点「绑定应用」')
  await link('打开自习室场景').click()
  await expect(link('新建项目')).toBeVisible()
  const pair = await exercise(page)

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
  await expect(button('更换地址')).toHaveCount(0)
  await expect(page.getByText('该场景暂未提供自动验收用例')).toBeVisible()
  return new URL(pair)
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
  const pair = await checkBrowser(url, checkDemo)
  console.log('8. 保留数据卷，重建容器后从深链打开两份评审')
  compose(['down'])
  await checkBrowser(start(), async (page) => {
    await page.goto(pair.pathname + pair.search)
    await expect(page.getByRole('button', { name: '有进步 2' })).toBeVisible()
    assert.equal(new URL(page.url()).search, pair.search)
    const projects = await page.request.get('/api/v1/projects?limit=3')
    assert.equal((await projects.json()).length, 2)
  })
  console.log('本地演示通过。两项练习均保留，容器重建后仍可回看评审。')
} finally {
  cleanup()
}
