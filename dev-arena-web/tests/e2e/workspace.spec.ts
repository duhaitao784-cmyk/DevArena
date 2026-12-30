import { expect, test } from '@playwright/test'
import { serve } from './api'

test('按公开字段搜索与筛选，收藏和视图在刷新后保留', async ({ page }) => {
  await serve(page)
  await page.goto('/')
  await expect(page).toHaveURL(/\/scenarios$/)
  await expect(page.getByRole('article')).toHaveCount(2)
  const input = page.getByRole('searchbox')
  await page.keyboard.press('/')
  await expect(input).toBeFocused()
  await input.fill('开放时间')
  await expect(page.getByRole('article')).toHaveCount(1)
  await page.getByRole('combobox').selectOption('INTERMEDIATE')
  await expect(page.getByText('没有匹配的场景')).toBeVisible()
  await page.getByRole('button', { name: '清空筛选' }).click()
  await expect(page.getByRole('article')).toHaveCount(2)
  await page.getByRole('button', { name: '收藏茶饮店点单' }).click()
  await page.getByRole('button', { name: '列表视图' }).click()
  await page.getByRole('button', { name: '切换深色' }).click()
  await page.reload()
  await expect(page.getByRole('button', { name: '列表视图' })).toHaveAttribute('aria-pressed', 'true')
  await expect(page.getByRole('button', { name: '切换浅色' })).toBeVisible()
  await page.getByRole('link', { name: '我的收藏' }).click()
  await expect(page.getByRole('article')).toHaveCount(1)
  await page.getByRole('button', { name: '取消收藏茶饮店点单' }).click()
  await expect(page.getByText('还没有收藏场景')).toBeVisible()
})

test('带条件的链接可直接打开，返回大厅和浏览器后退时条件同步', async ({ page }) => {
  await serve(page)
  await page.goto('/scenarios?q=自习&level=BEGINNER')
  const input = page.getByRole('searchbox')
  await expect(input).toHaveValue('自习')
  await expect(page.getByRole('article')).toHaveCount(1)
  await page.getByRole('link', { name: '场景大厅', exact: true }).click()
  await expect(input).toHaveValue('')
  await expect(page.getByRole('combobox')).toHaveValue('')
  await expect(page.getByRole('article')).toHaveCount(2)
  await page.goBack()
  await expect(input).toHaveValue('自习')
  await expect(page.getByRole('combobox')).toHaveValue('BEGINNER')
  await expect(page.getByRole('article')).toHaveCount(1)
})

test('通过服务获取角色，导航支持收起、错误页和恢复', async ({ page }) => {
  await serve(page)
  await page.goto('/agents')
  await expect(page.getByRole('heading', { name: '需求分析员' })).toBeVisible()
  await expect(page.getByText('流式访谈')).toBeVisible()
  await page.getByRole('button', { name: '收起侧栏' }).click()
  await page.getByRole('link', { name: '使用指南' }).click()
  await page.getByRole('link', { name: '前往场景大厅' }).click()
  await expect(page.getByRole('button', { name: '展开侧栏' })).toBeVisible()
  await page.goto('/scenarios/missing')
  await expect(page.getByText('SCENARIO_NOT_FOUND')).toBeVisible()
  await page.goto('/bad-route')
  await expect(page.getByRole('heading', { name: '页面不存在' })).toBeVisible()
  await page.getByRole('link', { name: '返回场景大厅' }).click()
  await expect(page.getByRole('article')).toHaveCount(2)
})

test('大厅与导航共用站点图标，折叠和手机布局都能通过标志返回大厅', async ({ page }) => {
  await serve(page)
  await page.goto('/scenarios')
  const icon = await page.locator('link[rel="icon"]').evaluate((link: HTMLLinkElement) => link.href)
  const home = page.getByRole('link', { name: 'DevArena 场景大厅', exact: true })
  const mark = page.locator('main h1 img')
  await mark.evaluate((image: HTMLImageElement) => image.decode())
  await expect(mark).toHaveJSProperty('src', icon)
  await expect(home.locator('img')).toHaveJSProperty('src', icon)
  await page.getByRole('button', { name: '收起侧栏' }).click()
  for (const width of [1280, 320]) {
    await page.setViewportSize({ width, height: 800 })
    await page.goto('/favorites')
    await expect(home.locator('img')).toBeVisible()
    await home.click()
    await expect(page).toHaveURL('/scenarios')
  }
})

test('离线简介不提交试访，可重连，正常空响应不回退到本地', async ({ page }) => {
  const server = { online: false, items: [] }
  const calls = await serve(page, server)
  await page.goto('/scenarios')
  await expect(page.getByText('离线预览', { exact: true })).toBeVisible()
  await page.getByRole('link', { name: '进入场景 · 自习室预约系统' }).click()
  await expect(page.getByText('当前为离线预览')).toBeVisible()
  await expect(page.getByRole('textbox')).toHaveCount(0)
  await page.getByRole('link', { name: '返回场景大厅' }).click()
  server.online = true
  await page.getByRole('button', { name: '重新连接' }).click()
  await expect(page.getByText('服务已连接')).toBeVisible()
  await expect(page.getByText('暂无训练场景')).toBeVisible()
  expect(calls).toHaveLength(0)
})

test('窄屏可用抽屉切换页面，最近访问按时间排序并可清除', async ({ page }) => {
  await serve(page)
  await page.setViewportSize({ width: 375, height: 812 })
  await page.goto('/scenarios/study-room')
  await expect(page.getByText('核对开放时间')).toBeVisible()
  await page.getByRole('link', { name: '返回场景大厅' }).click()
  await page.getByRole('link', { name: '进入场景 · 茶饮店点单' }).click()
  await expect(page.getByText('确认流程')).toBeVisible()
  await page.getByRole('button', { name: '打开导航' }).click()
  await page.getByRole('link', { name: '最近访问' }).click()
  await expect(page.getByRole('article').first()).toContainText('茶饮店点单')
  await expect(page.getByRole('article')).toHaveCount(2)
  await page.getByRole('button', { name: '打开导航' }).click()
  await page.getByRole('button', { name: /工作台设置/ }).click()
  await page.getByRole('button', { name: '清除最近访问' }).click()
  await page.getByRole('button', { name: '完成' }).click()
  await expect(page.getByText('还没有访问过场景')).toBeVisible()
  await expect(page.getByRole('dialog')).toHaveCount(0)
})

test('手机列表可搜索、收藏并打开场景，切回网格后保留筛选和收藏', async ({ page }) => {
  await serve(page)
  await page.setViewportSize({ width: 320, height: 740 })
  await page.goto('/scenarios')
  const input = page.getByRole('searchbox')
  const article = page.getByRole('article')
  await page.getByRole('button', { name: '列表视图' }).click()
  await input.fill('林店长')
  await expect(article).toHaveCount(1)
  await expect(article.locator('img')).toBeHidden()
  await article.getByRole('button', { name: '收藏茶饮店点单' }).click()
  await page.getByRole('button', { name: '网格视图' }).click()
  await expect(input).toHaveValue('林店长')
  await expect(article.getByRole('button', { name: '取消收藏茶饮店点单' })).toHaveAttribute(
    'aria-pressed',
    'true',
  )
  await expect(article.locator('img')).toBeVisible()
  await page.getByRole('button', { name: '清除搜索' }).click()
  await expect(input).toBeFocused()
  await expect(article).toHaveCount(2)
  await page.getByRole('button', { name: '列表视图' }).click()
  await page.getByRole('link', { name: '进入场景 · 茶饮店点单' }).click()
  await expect(page).toHaveURL('/scenarios/tea-shop')
})

test('320 到 1440 像素宽度下场景大厅和详情页没有水平滚动', async ({ page }) => {
  await serve(page)
  for (const path of ['/scenarios', '/scenarios/study-room']) {
    await page.goto(path)
    await expect(page.getByRole('article').first()).toBeVisible()
    for (const width of [320, 375, 600, 690, 820, 821, 1024, 1440]) {
      await page.setViewportSize({ width, height: 800 })
      expect(
        await page.evaluate(() => document.documentElement.scrollWidth),
        path + ' ' + width,
      ).toBeLessThanOrEqual(width)
    }
  }
})
