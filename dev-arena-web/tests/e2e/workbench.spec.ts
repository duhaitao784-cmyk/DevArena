import { test, expect, type Page } from '@playwright/test'
import { success } from './api'
import { projectServer, history } from './project-api'
import type { SavedMessage } from '../../src/api/projects'

function workspace(page: Page) {
  const button = (name: string) => page.getByRole('button', { name, exact: true })
  const input = page.getByRole('textbox', { name: '访谈问题' })
  const feed = page.getByRole('region', { name: '访谈消息' })
  const bubbles = feed.getByRole('article')
  const title = page.locator('.session h2')
  const nameInput = page.getByRole('textbox', { name: '会话名称' })
  const send = async (text: string) => {
    await input.fill(text)
    await button('发送问题').click()
  }
  return { button, input, feed, bubbles, title, nameInput, send }
}

test('先命名后访谈，改名不丢草稿，切换无串话，刷新只恢复服务器记录', async ({ page }) => {
  const api = await projectServer(page)
  const { button, input, nameInput, title, bubbles } = workspace(page)
  await page.goto('/projects/7')
  await input.fill('第一次提问')
  await button('命名会话').click()
  await nameInput.fill('   ')
  await expect(button('创建会话')).toBeDisabled()
  await button('取消').click()
  await expect(page.getByRole('dialog')).toHaveCount(0)
  expect(api.writes).toEqual([])
  await button('命名会话').click()
  await nameInput.fill('  营业时间  ')
  await nameInput.press('Enter')
  await expect(title).toHaveText('营业时间')
  await expect(page).toHaveURL(/session=named-0/)
  await expect(input).toHaveValue('第一次提问')
  await input.press('Control+Enter')
  await expect(page.locator('.status.confirmed')).toContainText('已保存')
  expect(api.trials[0]).toMatchObject({ firstTurnOnly: true, sessionId: 'named-0' })
  await input.fill('营业时间的未发送问题')
  await button('重命名会话').click()
  await expect(button('保存名称')).toBeDisabled()
  await nameInput.fill('  周末营业时间 ')
  await button('保存名称').click()
  await expect(title).toHaveText('周末营业时间')
  await expect(input).toHaveValue('营业时间的未发送问题')
  await button('新会话').click()
  await expect(input).toHaveValue('')
  await input.fill('另一个草稿')
  await page.locator('.sessions button').click()
  await expect(input).toHaveValue('营业时间的未发送问题')
  await expect(bubbles).toHaveCount(2)
  await button('新会话').click()
  await expect(input).toHaveValue('另一个草稿')
  await page.locator('.sessions button').click()
  await page.reload()
  await expect(title).toHaveText('周末营业时间')
  await expect(input).toHaveValue('')
  await expect(bubbles).toHaveCount(2)
  expect(api.writes).toEqual([{ title: '营业时间' }, { title: '周末营业时间' }])
  expect(api.trials).toHaveLength(1)
  expect(await page.evaluate(() => JSON.stringify([localStorage, sessionStorage]))).not.toMatch(
    /草稿|周末|第一次提问|named-0/,
  )
})

test('连续三轮在同一页发送，只核对新增行，消息可复制，编号可回查', async ({ page }) => {
  const api = await projectServer(page)
  const { input, button, title, bubbles } = workspace(page)
  await page.addInitScript(() => {
    Object.defineProperty(navigator, 'clipboard', {
      value: {
        writeText: async (text: string) => {
          document.body.dataset.copied = text
        },
      },
    })
  })
  await page.goto('/projects/7')
  for (const [i, question] of ['几点开门？', '周末呢？', '预约需要带什么？\n必须实名吗？'].entries()) {
    await input.fill(question)
    await input.press(i === 2 ? 'Meta+Enter' : 'Control+Enter')
    await expect(bubbles).toHaveCount((i + 1) * 2)
    await expect(page.locator('.status.confirmed')).toContainText('已保存')
    await expect(input).toBeFocused()
    await expect(input).toHaveValue('')
    await expect(title).toHaveText('几点开门？')
  }
  expect(api.trials.map((t) => t.firstTurnOnly)).toEqual([true, undefined, undefined])
  expect(new Set(api.trials.map((t) => t.sessionId)).size).toBe(1)
  expect(
    api.urls.filter((u) => u.pathname.endsWith('/messages')).map((u) => u.searchParams.get('after')),
  ).toEqual(['0', '2', '4'])
  await page.getByRole('button', { name: '复制提问' }).last().click()
  await expect(page.locator('body')).toHaveAttribute('data-copied', '预约需要带什么？\n必须实名吗？')
  await page.getByRole('button', { name: '复制回答' }).last().click()
  await expect(page.locator('body')).toHaveAttribute('data-copied', '每天九点开门。')
  await button('访谈编号').click()
  await expect(page.getByRole('dialog')).toContainText('执行 trace-a')
  await button('复制编号').click()
  await expect(page.locator('body')).toHaveAttribute(
    'data-copied',
    '项目 7\n会话 ' + api.trials[0]!.sessionId + '\n执行 trace-a',
  )
})

test('丢失结束事件时只读回查已提交的追问，历史和暂存内容不重复', async ({ page }) => {
  const messages = new Map([['conversation', history()]])
  const api = await projectServer(page, {
    messages,
    stream: async (route, body) => {
      const rows = history(4)
      rows[2]!.content = body.message
      messages.set(body.sessionId, rows)
      await route.fulfill({
        contentType: 'text/event-stream',
        body: 'event:delta\ndata:{"content":"半句话"}\n\n',
      })
    },
  })
  const { input, feed, bubbles, button, send } = workspace(page)
  await page.goto('/projects/7')
  await send('周末营业吗？')
  await expect(page.getByRole('alert')).toContainText('STREAM_INTERRUPTED')
  await expect(feed).toContainText('半句话')
  await expect(input).toHaveCount(0)
  await button('核对会话记录').click()
  await expect(page.getByText('已找回本轮问答')).toBeVisible()
  await expect(bubbles).toHaveCount(4)
  await expect(feed).not.toContainText('半句话')
  await expect(bubbles.last()).toContainText('已保存的回答4')
  await expect(input).toBeEditable()
  expect(api.trials).toHaveLength(1)
})

test('回答到达但核对接口暂时不可用，只重试读取，不重发聊天', async ({ page }) => {
  let failed = false
  const api = await projectServer(page, {
    intercept: async (route, url) => {
      if (failed || !url.pathname.endsWith('/messages')) return false
      failed = true
      await route.abort()
      return true
    },
  })
  const { input, button, bubbles, send } = workspace(page)
  await page.goto('/projects/7')
  await send('几点开门？')
  await expect(page.getByRole('alert')).toContainText('NETWORK')
  await expect(button('用原会话重试')).toHaveCount(0)
  await expect(page.getByText('已保存', { exact: true })).toHaveCount(0)
  await button('核对会话记录').click()
  await expect(input).toBeEditable()
  await expect(bubbles).toHaveCount(2)
  await expect(page.locator('.status.confirmed')).toHaveText('已保存')
  expect(api.trials).toHaveLength(1)
})

test('本地引导结束后仍保护首轮，下一轮只显示真实入库的消息', async ({ page }) => {
  const messages = new Map<string, SavedMessage[]>()
  const api = await projectServer(page, {
    messages,
    stream: async (route, body) => {
      const rows = history()
      rows[0]!.content = body.message
      rows[1]!.content = '每天九点开门。'
      messages.set(body.sessionId, body.message === '引导问题' ? [] : rows)
      await success(route, body)
    },
  })
  const { button, bubbles, feed, send } = workspace(page)
  await page.goto('/projects/7')
  await send('引导问题')
  await expect(page.locator('.status')).toContainText('未写入历史')
  await expect(page.locator('.status.confirmed')).toHaveCount(0)
  await expect(button('核对会话记录')).toHaveCount(0)
  await send('几点开门？')
  await expect(page.locator('.status.confirmed')).toContainText('已保存')
  await expect(bubbles).toHaveCount(2)
  await expect(feed).not.toContainText('引导问题')
  expect(api.trials.map((t) => t.firstTurnOnly)).toEqual([true, true])
  expect(api.trials[1]!.sessionId).toBe(api.trials[0]!.sessionId)
})

test('停止接收可用受保护的首轮原文重试，等待时禁止重复提交和切换', async ({ page }) => {
  let release!: () => void
  const pause = new Promise<void>((resolve) => {
    release = resolve
  })
  let first = true
  const messages = new Map<string, SavedMessage[]>()
  const api = await projectServer(page, {
    messages,
    stream: async (route, body) => {
      if (first) {
        first = false
        await pause
      } else {
        const rows = history()
        rows[0]!.content = body.message
        rows[1]!.content = '每天九点开门。'
        messages.set(body.sessionId, rows)
      }
      await success(route, body)
    },
  })
  const { button, input, bubbles, send } = workspace(page)
  await page.goto('/projects/7')
  await send('几点开门？')
  await expect.poll(() => api.trials.length).toBe(1)
  await expect(button('新会话')).toBeDisabled()
  await expect(button('归档项目')).toBeDisabled()
  await expect(input).not.toBeEditable()
  await input.press('Control+Enter')
  await button('停止接收').click()
  await expect(page.getByRole('alert')).toContainText('CANCELED')
  expect(api.trials).toHaveLength(1)
  await button('用原会话重试').click()
  await expect(page.locator('.status.confirmed')).toContainText('已保存')
  release()
  await expect(bubbles).toHaveCount(2)
  expect(api.trials[1]).toEqual(api.trials[0])
  expect(api.trials[0]?.firstTurnOnly).toBe(true)
})

test('同一会话在其他窗口已有首轮时禁止重试，核对后可追问', async ({ page }) => {
  const messages = new Map<string, SavedMessage[]>()
  const api = await projectServer(page, {
    messages,
    stream: async (route, body) => {
      messages.set(body.sessionId, history())
      await route.fulfill({
        contentType: 'text/event-stream',
        body: 'event:error\ndata:{"code":"FIRST_TURN_ALREADY_COMMITTED","message":"已保存首轮"}\n\n',
      })
    },
  })
  const { button, feed, input, send } = workspace(page)
  await page.goto('/projects/7')
  await send('第一次提问')
  await expect(page.getByRole('alert')).toContainText('FIRST_TURN_ALREADY_COMMITTED')
  await expect(button('用原会话重试')).toHaveCount(0)
  await button('核对会话记录').click()
  await expect(input).toBeEditable()
  await expect(feed).toContainText('已保存的问题1')
  await expect(feed).not.toContainText('第一次提问')
  expect(api.trials).toHaveLength(1)
})

test('命名会话提交后断线不自动重建，刷新列表可找到同一段访谈', async ({ page }) => {
  const messages = new Map<string, SavedMessage[]>()
  const titles = new Map<string, string>()
  const api = await projectServer(page, {
    messages,
    titles,
    intercept: async (route, url) => {
      if (route.request().method() !== 'POST' || !url.pathname.endsWith('/conversations')) return false
      messages.set('created', [])
      titles.set('created', '开门时间')
      await route.abort()
      return true
    },
  })
  const { button, nameInput, title } = workspace(page)
  await page.goto('/projects/7')
  await button('命名会话').click()
  await nameInput.fill('开门时间')
  await button('创建会话').click()
  await expect(page.getByRole('alert')).toContainText('核对名称')
  await expect(button('创建会话')).toHaveCount(0)
  await button('刷新会话列表').click()
  await expect(title).toHaveText('开门时间')
  expect(api.writes).toEqual([{ title: '开门时间' }])
  expect(api.trials).toHaveLength(0)
})

test('长访谈从最新记录直接追问，向前翻页时保持阅读位置、草稿与完整顺序', async ({ page }) => {
  const api = await projectServer(page, { messages: new Map([['long', history(82)]]) })
  const { feed, bubbles, button, input, send } = workspace(page)
  await page.goto('/projects/7')
  await expect(bubbles).toHaveCount(40)
  await expect(bubbles.first()).toContainText('已保存的问题43')
  await send('还有其他事项吗？')
  await expect(page.locator('.status.confirmed')).toContainText('已保存')
  expect(api.trials[0]).not.toHaveProperty('firstTurnOnly')
  expect(api.urls.find((u) => u.pathname.endsWith('/messages'))?.searchParams.get('after')).toBe('82')
  await input.fill('我还想问')
  await feed.evaluate((el) => {
    el.scrollTop = 0
  })
  await expect(button('回到最新')).toBeVisible()
  const anchor = feed.locator('[data-message="43"]')
  const before = await anchor.evaluate((el) => el.getBoundingClientRect().top)
  await button('加载更早记录').click()
  await expect(bubbles).toHaveCount(82)
  expect(
    Math.abs(before - (await anchor.evaluate((el) => el.getBoundingClientRect().top))),
  ).toBeLessThan(2)
  await button('加载更早记录').click()
  await expect(bubbles).toHaveCount(84)
  await expect(button('加载更早记录')).toHaveCount(0)
  await expect(input).toHaveValue('我还想问')
  expect(
    await bubbles.evaluateAll((items) => items.map((el) => Number(el.getAttribute('data-message')))),
  ).toEqual(Array.from({ length: 84 }, (_, i) => i + 1))
  await button('回到最新').click()
  await expect(bubbles.last()).toBeInViewport()
})

test('深链接直达分页之外的会话，手机展开列表切换，长文本按纯文本显示', async ({ page }) => {
  const messages = new Map(Array.from({ length: 10 }, (_, i) => ['item-' + i, history()] as const))
  const text = '<img src=x onerror=alert(1)> ' + '预约'.repeat(1000)
  messages.get('item-0')![0]!.content = text
  const titles = new Map([['item-0', '长'.repeat(160)]])
  await projectServer(page, { messages, titles })
  const { title, button, feed, input } = workspace(page)
  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto('/projects/7?session=item-0')
  await expect(title).toHaveText(titles.get('item-0')!)
  await expect(feed).toContainText(text)
  await expect(feed.locator('img')).toHaveCount(0)
  await expect(button('发送问题')).toBeInViewport()
  for (const width of [320, 375, 390, 700, 721, 822, 1080, 1440]) {
    await page.setViewportSize({ width, height: 844 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
    expect(await feed.evaluate((el) => el.scrollWidth - el.clientWidth)).toBeLessThanOrEqual(1)
  }
  await page.setViewportSize({ width: 375, height: 812 })
  await button('项目会话').click()
  await expect(page.locator('.sessions button')).toHaveCount(8)
  await page.locator('.sessions button').first().click()
  await expect(page.locator('.sessions')).toBeHidden()
  await expect(input).toBeEditable()
  await expect(feed).not.toContainText(text)
})

test('首轮断线后按响应头找回已绑定的会话，不把失败片段记入历史', async ({ page }) => {
  const messages = new Map<string, SavedMessage[]>()
  const api = await projectServer(page, {
    messages,
    stream: async (route, body) => {
      messages.set(body.sessionId, [])
      await route.fulfill({
        contentType: 'text/event-stream',
        headers: { 'X-Project-Id': '7', 'X-Session-Id': body.sessionId },
        body: 'event:delta\ndata:{"content":"未完整接收"}\n\n',
      })
    },
  })
  const { send, feed, input, bubbles } = workspace(page)
  await page.goto('/projects/7')
  await send('已经绑定了吗？')
  await expect(page.getByRole('alert')).toContainText('STREAM_INTERRUPTED')
  await expect(feed).toContainText('未完整接收')
  await expect(page.locator('.sessions .active')).toHaveAttribute('title', api.trials[0]!.sessionId)
  await expect(page).toHaveURL('/projects/7?session=' + api.trials[0]!.sessionId)
  await page.reload()
  await expect(input).toBeEditable()
  await expect(bubbles).toHaveCount(0)
  expect(api.trials).toHaveLength(1)
})

test('首轮连响应头都没收到时仍可另开会话，收到不匹配的响应头不展示片段', async ({ page }) => {
  let first = true
  const api = await projectServer(page, {
    stream: async (route) => {
      if (first) {
        first = false
        return route.abort()
      }
      await route.fulfill({
        contentType: 'text/event-stream',
        headers: { 'X-Project-Id': '9', 'X-Session-Id': 'other' },
        body: 'event:delta\ndata:{"content":"来自其他会话"}\n\n',
      })
    },
  })
  const { send, button, feed, input } = workspace(page)
  await page.goto('/projects/7')
  await send('未发送成功')
  await expect(page.getByRole('alert')).toContainText('STREAM_UNAVAILABLE')
  await button('新会话').click()
  await expect(input).toBeEditable()
  await send('新的问题')
  await expect(page.getByRole('alert')).toContainText('WRONG_SESSION')
  await expect(feed).not.toContainText('来自其他会话')
  expect(api.trials[0]!.sessionId).not.toEqual(api.trials[1]!.sessionId)
})

test('超出原会话范围的返回记录不能作为提问上下文', async ({ page }) => {
  const api = await projectServer(page, {
    messages: new Map([['mine', history()]]),
    intercept: async (route, url) => {
      if (!url.pathname.endsWith('/conversations/mine')) return false
      const now = '2026-12-10T00:00:00Z'
      await route.fulfill({
        json: {
          conversation: { sessionId: 'other', projectId: 7, createdAt: now, updatedAt: now },
          messages: history(),
          hasEarlier: false,
        },
      })
      return true
    },
  })
  const { input, bubbles } = workspace(page)
  await page.goto('/projects/7')
  await expect(page.getByRole('alert')).toContainText('响应格式异常')
  await expect(input).toHaveCount(0)
  await expect(bubbles).toHaveCount(0)
  expect(api.trials).toHaveLength(0)
})
