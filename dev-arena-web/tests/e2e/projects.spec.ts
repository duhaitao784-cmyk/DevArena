import { test, expect, type Page } from '@playwright/test'
import { chooseOption } from './chooseOption'
import { projectServer, project, history } from './project-api'

const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const send = async (page: Page, message: string) => {
  await page.locator('#question').fill(message)
  await button(page, '发送问题').click()
}

test('从场景预选创建，名称去空格，改名只提交名称并保留未发的问题', async ({ page }) => {
  const api = await projectServer(page, { rows: [] })
  await page.goto('/scenarios/tea-shop')
  await page.getByRole('link', { name: '新建项目' }).click()
  await expect(page.getByRole('radio', { name: '茶饮店点单' })).toBeChecked()
  const input = page.getByRole('textbox', { name: '项目名称' })
  await input.fill('    ')
  await expect(button(page, '创建项目')).toBeDisabled()
  await input.fill('  点单与取餐  ')
  await input.press('Enter')
  await expect(page).toHaveURL(/\/projects\/31$/)
  await expect(page.getByRole('heading', { name: '点单与取餐' })).toBeVisible()
  await expect(page.getByText('确认流程')).toBeVisible()
  await page.locator('#question').fill('还没有提交的问题')
  await button(page, '重命名').click()
  await expect(button(page, '保存名称')).toBeDisabled()
  await input.fill('  取餐练习  ')
  await button(page, '保存名称').click()
  await expect(page.getByRole('heading', { name: '取餐练习' })).toBeVisible()
  await expect(page.locator('#question')).toHaveValue('还没有提交的问题')
  expect(api.writes).toEqual([{ name: '点单与取餐', scenarioId: 'tea-shop' }, { name: '取餐练习' }])
  expect(api.trials).toHaveLength(0)
  await page.goBack()
  await expect(page.locator('.record')).toContainText('取餐练习')
  await expect(page.getByRole('dialog')).toHaveCount(0)
})

test('创建响应丢失时不自动重发，回查可找到原项目', async ({ page }) => {
  const rows = [project()]
  const api = await projectServer(page, {
    rows,
    intercept: async (route) => {
      if (route.request().method() !== 'POST') return false
      rows.unshift(project({ id: 10, name: '新练习' }))
      await route.abort()
      return true
    },
  })
  await page.goto('/projects')
  await button(page, '新建项目').click()
  await page.getByRole('textbox', { name: '项目名称' }).fill('新练习')
  await button(page, '创建项目').click()
  await expect(page.getByRole('alert')).toContainText('核对操作结果')
  await expect(button(page, '创建项目')).toHaveCount(0)
  await button(page, '重新读取项目').click()
  await expect(page.locator('.record').first()).toContainText('新练习')
  expect(api.writes).toHaveLength(1)
})

test('进行中与归档分开分页，名称与场景筛选作用于全部项目', async ({ page }) => {
  const rows = Array.from({ length: 12 }, (_, i) => project({ id: i + 1, name: '练习' + (i + 1) }))
  rows.push(project({ id: 60, name: '退单 50%_记录', scenarioId: 'tea-shop', scenarioRevision: 5 }))
  rows.push(project({ id: 61, name: '往期访谈', status: 'ARCHIVED' }))
  const api = await projectServer(page, { rows })
  await page.goto('/projects')
  await expect(page.getByRole('article')).toHaveCount(10)
  await button(page, '下一页').click()
  await expect(page.getByRole('article')).toHaveCount(3)
  await expect(button(page, '下一页')).toBeDisabled()
  await page.getByRole('searchbox').fill('50%_')
  await expect(page.getByRole('article')).toHaveCount(1)
  expect(api.urls.at(-1)?.searchParams.get('offset')).toBe('0')
  expect(api.urls.at(-1)?.searchParams.get('q')).toBe('50%_')
  await chooseOption(page.getByRole('combobox'), '线上自习室')
  await expect(page.getByText('没有匹配的项目')).toBeVisible()
  await button(page, '清空筛选').click()
  await button(page, '已归档').click()
  await expect(page.locator('.record')).toContainText('往期访谈')
  await page.reload()
  await expect(button(page, '已归档')).toHaveAttribute('aria-pressed', 'true')
  await button(page, '全部').click()
  await expect(page.getByRole('article')).toHaveCount(10)
  expect(api.urls.at(-1)?.searchParams.has('status')).toBe(false)
  await page.getByRole('link', { name: '我的项目', exact: true }).click()
  await expect(button(page, '进行中')).toHaveAttribute('aria-pressed', 'true')
})

test('旧链接中已下架的场景保留编号，点外部取消，切回全部场景时清除筛选', async ({ page }) => {
  const api = await projectServer(page)
  await page.goto('/projects?scenarioId=retired-scene')
  const scene = page.getByRole('combobox', { name: '按场景筛选项目' })
  await expect(scene).toHaveText('retired-scene')
  await scene.click()
  await expect(page.getByRole('option', { selected: true })).toHaveText('retired-scene')
  await page.getByRole('searchbox').click()
  await expect(page.getByRole('listbox')).toBeHidden()
  await expect(page).toHaveURL('/projects?scenarioId=retired-scene')
  await chooseOption(scene, '全部场景')
  await expect(page).toHaveURL('/projects')
  await expect(page.getByRole('article')).toHaveCount(1)
  expect(api.urls.at(-1)?.searchParams.has('scenarioId')).toBe(false)
})

test('窄屏深色模式下访谈未完成，点遮罩留在原页，明确确认后才返回项目列表', async ({ page }) => {
  let release!: () => void
  const pending = new Promise<void>((resolve) => (release = resolve))
  const api = await projectServer(page, {
    stream: async (route) => {
      await pending
      await route.abort()
    },
  })
  await page.setViewportSize({ width: 320, height: 568 })
  await page.goto('/projects/7')
  await button(page, '切换深色').click()
  await send(page, '什么时候开放预约？')
  const back = page.getByRole('link', { name: '返回我的项目' })
  const warning = page.getByRole('dialog', { name: '离开当前访谈？' })
  try {
    await expect(button(page, '需求管理')).toBeDisabled()
    await back.click()
    await expect(warning).toContainText('避免重复提问')
    await expect(button(page, '仍然离开')).toBeInViewport({ ratio: 1 })
    await warning.click({ position: { x: 4, y: 4 } })
    await expect(warning).toBeHidden()
    await expect(page).toHaveURL('/projects/7')
    await expect(button(page, '需求管理')).toBeDisabled()
    await back.click()
    await expect(button(page, '留在此页')).toBeFocused()
    await page.keyboard.press('Tab')
    await expect(button(page, '仍然离开')).toBeFocused()
    await page.keyboard.press('Enter')
    await expect(page).toHaveURL('/projects')
  } finally {
    release()
  }
  expect(api.trials).toHaveLength(1)
})

test('从单轮试访打开服务器绑定的会话，直接读取历史且不重发', async ({ page }) => {
  const api = await projectServer(page)
  await page.goto('/scenarios/study-room')
  await send(page, '几点开门？')
  await page.getByRole('link', { name: '进入项目' }).click()
  await expect(page.locator('.transcript article')).toHaveCount(2)
  expect(new URL(page.url()).searchParams.get('session')).toBe(api.trials[0]!.sessionId)
  await expect(page.locator('.transcript')).toContainText('每天九点开门。')
  expect(api.trials).toHaveLength(1)
  expect(api.writes).toHaveLength(0)
})

test('切换会话后，先前的慢响应不会覆盖当前记录', async ({ page }) => {
  let release!: () => void
  const wait = new Promise<void>((resolve) => {
    release = resolve
  })
  let started = false
  const newer = history()
  newer[0]!.content = '新的访谈'
  await projectServer(page, {
    messages: new Map([
      ['newer', newer],
      ['older', history()],
    ]),
    intercept: async (_route, url) => {
      if (!url.pathname.endsWith('/conversations/older')) return false
      started = true
      await wait
      return false
    },
  })
  await page.goto('/projects/7')
  await expect.poll(() => started).toBe(true)
  await page.locator('.sessions [title=newer]').click()
  await expect(page.locator('.transcript')).toContainText('新的访谈')
  release()
  await expect(page.locator('.transcript article')).toHaveCount(2)
  await expect(page.getByText('新的访谈')).toBeVisible()
  await expect(page.locator('.sessions .active')).toHaveAttribute('title', 'newer')
})

test('创建请求尚未返回时，重复提交不会再发送 POST', async ({ page }) => {
  let release!: () => void
  const wait = new Promise<void>((resolve) => {
    release = resolve
  })
  const api = await projectServer(page, {
    intercept: async (route) => {
      if (route.request().method() === 'POST') await wait
      return false
    },
  })
  await page.goto('/projects')
  await button(page, '新建项目').click()
  await page.getByRole('textbox', { name: '项目名称' }).fill('一次创建')
  await button(page, '创建项目').click()
  await expect.poll(() => api.writes.length).toBe(1)
  await expect(button(page, '提交中…')).toBeDisabled()
  await page.locator('#edit-project').evaluate((form: HTMLFormElement) => form.requestSubmit())
  release()
  await expect(page.getByRole('heading', { name: '一次创建' })).toBeVisible()
  expect(api.writes).toHaveLength(1)
})

test('项目首轮复用保护，完成后立即更新会话，刷新追问沿用原项目和会话', async ({ page }) => {
  const api = await projectServer(page)
  await page.goto('/projects/7')
  await send(page, '几点营业？')
  await expect(page.getByText('已保存', { exact: true })).toBeVisible()
  await expect(page.locator('.sessions button')).toHaveCount(1)
  const first = api.trials[0]!
  expect(first).toMatchObject({ projectId: 7, scenarioId: 'study-room', firstTurnOnly: true })
  await page.reload()
  await expect(page.locator('.transcript article')).toHaveCount(2)
  await send(page, '周六也一样吗？')
  await expect(page.getByText('已保存', { exact: true })).toBeVisible()
  expect(api.trials[1]).toEqual({
    projectId: 7,
    scenarioId: 'study-room',
    sessionId: first.sessionId,
    message: '周六也一样吗？',
  })
  await expect(page.locator('.transcript article')).toHaveCount(4)
  await expect(page.locator('#question')).toBeFocused()
  await button(page, '新会话').click()
  await send(page, '有几张桌子？')
  await expect(page.locator('.sessions button')).toHaveCount(2)
  expect(api.trials[2]?.sessionId).not.toBe(first.sessionId)
  expect(api.trials[2]?.firstTurnOnly).toBe(true)
  await button(page, '新会话').click()
  await expect(page.locator('#question')).toHaveValue('')
  await expect(page.locator('.transcript article')).toHaveCount(0)
  const saved = await page.evaluate(() => JSON.stringify(localStorage))
  expect(saved).not.toContain(first.sessionId)
  expect(saved).not.toContain('周六')
  expect(api.writes).toHaveLength(0)
})

test('取消归档不写入，归档后只读，恢复后在原项目继续', async ({ page }) => {
  const api = await projectServer(page, { messages: new Map([['old', history()]]) })
  await page.goto('/projects')
  await button(page, '归档 · 预约流程访谈').click()
  await button(page, '取消').click()
  await expect(page.getByRole('dialog')).toHaveCount(0)
  expect(api.writes).toEqual([])
  await button(page, '归档 · 预约流程访谈').click()
  await button(page, '确认归档').click()
  await expect(page.getByText('还没有进行中的项目')).toBeVisible()
  await button(page, '已归档').click()
  await page.locator('.record').click()
  await expect(page.getByText('已保存的回答2')).toBeVisible()
  await expect(button(page, '新会话')).toHaveCount(0)
  await expect(page.locator('#question')).toHaveCount(0)
  await button(page, '恢复项目').click()
  await button(page, '确认恢复').click()
  await expect(page.locator('#question')).toBeVisible()
  expect(api.writes).toEqual([{ status: 'ARCHIVED' }, { status: 'ACTIVE' }])
  expect(api.trials).toHaveLength(0)
})

test('追问中断时须回查，不能直接重复发送，旧版本只展示历史', async ({ page }) => {
  const api = await projectServer(page, {
    messages: new Map([['old', history()]]),
    stream: (route) =>
      route.fulfill({
        contentType: 'text/event-stream',
        body: 'event:delta\ndata:{"content":"半句"}\n\n',
      }),
  })
  await page.goto('/projects/7')
  await send(page, '还有别的条件吗？')
  await expect(page.getByRole('alert')).toContainText('STREAM_INTERRUPTED')
  await expect(button(page, '用原会话重试')).toHaveCount(0)
  await button(page, '核对会话记录').click()
  await expect(page.locator('#question')).toHaveValue('')
  await button(page, '取回问题').click()
  await expect(page.locator('#question')).toHaveValue('还有别的条件吗？')
  expect(api.trials).toHaveLength(1)
  api.rows[0]!.scenarioRevision = 1
  await page.reload()
  await expect(page.getByText(/版不可用/)).toBeVisible()
  await expect(page.getByText('已保存的回答2')).toBeVisible()
  await expect(page.getByText('核对开放时间')).toHaveCount(0)
  await expect(page.locator('#question')).toHaveCount(0)
  await expect(button(page, '新会话')).toHaveCount(0)
  await expect(button(page, '重命名会话')).toHaveCount(0)
})

test('优先打开最近 20 轮，向前翻页，缺失或不完整的会话不可追问', async ({ page }) => {
  const messages = new Map(
    Array.from(
      { length: 9 },
      (_, i) => ['session-' + i, history(i === 8 ? 42 : i === 0 ? 1 : 2)] as const,
    ),
  )
  const api = await projectServer(page, { messages })
  await page.goto('/projects/7')
  await expect(page.locator('.sessions button')).toHaveCount(8)
  await expect(page.locator('.transcript article')).toHaveCount(40)
  await expect(page.locator('.transcript article').first()).toContainText('已保存的问题3')
  await expect(page.locator('.transcript article').last()).toBeInViewport()
  await expect(page.locator('#question')).toBeEditable()
  await button(page, '加载更早记录').click()
  await expect(page.locator('.transcript article')).toHaveCount(42)
  await expect(page.locator('#question')).toBeVisible()
  expect(api.urls.at(-1)?.searchParams.get('before')).toBe('3')
  await button(page, '回到最新').click()
  await expect(page.locator('.transcript article').last()).toBeInViewport()
  await button(page, '下一页会话').click()
  await expect(page.getByText(/历史问答不完整/)).toBeVisible()
  await expect(page.locator('#question')).toHaveCount(0)
  await page.goto('/projects/7?session=unknown')
  await expect(page.getByRole('alert')).toContainText('没有该会话')
  await button(page, '回到最近会话').click()
  await expect(page.locator('.transcript article').first()).toContainText('已保存的问题3')
  await page.goto('/projects/999')
  await expect(page.getByText('未找到项目')).toBeVisible()
})

test('内存模式与服务故障分别提示，服务恢复后可重试', async ({ page }) => {
  let status = 404
  await projectServer(page, {
    intercept: async (route) => {
      if (!status) return false
      await route.fulfill({
        status,
        json:
          status === 404
            ? { code: 'ENDPOINT_NOT_FOUND', message: '未启用' }
            : { code: 'DATABASE_UNAVAILABLE', message: '数据库连接暂时不可用' },
      })
      return true
    },
  })
  await page.goto('/projects')
  await expect(page.getByText('项目管理需要 MySQL')).toBeVisible()
  await expect(button(page, '新建项目')).toHaveCount(0)
  status = 503
  await button(page, '重新检测').click()
  await expect(page.getByText('数据库连接暂时不可用')).toBeVisible()
  status = 0
  await button(page, '重新加载').click()
  await expect(page.locator('.record')).toContainText('预约流程访谈')
})

test('长项目名在 320 到 1440 像素宽度下能查看、创建并回查历史', async ({ page }) => {
  const name = 'A'.repeat(128)
  await projectServer(page, { rows: [project({ name })], messages: new Map([['stale', history()]]) })
  await page.goto('/projects')
  await expect(page.getByRole('heading', { name })).toBeVisible()
  const widths = async (screen: string) => {
    for (const width of [320, 375, 425, 600, 680, 720, 802, 821, 980, 991, 1024, 1440]) {
      await page.setViewportSize({ width, height: 800 })
      expect(
        await page.evaluate(() => document.documentElement.scrollWidth),
        screen + ' ' + width,
      ).toBeLessThanOrEqual(width)
    }
  }
  await widths('列表')
  await button(page, '新建项目').click()
  await expect(page.getByRole('dialog')).toBeVisible()
  await widths('弹窗')
  await button(page, '取消').click()
  await page.locator('.record').click()
  await expect(page.locator('.transcript article')).toHaveCount(2)
  await widths('详情')
})
