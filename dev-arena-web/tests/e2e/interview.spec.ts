import { expect, test, type Page } from '@playwright/test'
import { serve, success } from './api'

async function open(page: Page) {
  await page.goto('/scenarios/study-room')
  await expect(page.getByRole('heading', { name: '线上自习室' })).toBeVisible()
  await expect(page.getByRole('button', { name: '发送问题' })).toBeDisabled()
  await page.getByRole('textbox').fill('几点开门？')
}

test('点击发送后才发出一轮试访，完成时可核对三个编号', async ({ page }) => {
  const trials = await serve(page)
  await open(page)
  expect(trials).toHaveLength(0)
  await page.getByRole('button', { name: '发送问题' }).click()
  await expect(page.getByText('已完成', { exact: true })).toBeVisible()
  await expect(page.getByText('每天九点开门。')).toBeVisible()
  expect(trials).toHaveLength(1)
  const trial = trials[0]!
  expect(trial).toEqual({
    scenarioId: 'study-room',
    sessionId: expect.any(String),
    firstTurnOnly: true,
    message: '几点开门？',
  })
  await page.getByText('试访编号').click()
  await expect(page.getByText('会话 ' + trial.sessionId)).toBeVisible()
  await expect(page.getByText('项目 7')).toBeVisible()
  await expect(page.getByText('执行 trace-a')).toBeVisible()
  const saved = await page.evaluate(() => JSON.stringify(localStorage))
  expect(saved).not.toContain(trial.sessionId)
  expect(saved).not.toContain('几点开门')
  expect(saved).not.toContain('每天九点开门')
  await page.getByRole('button', { name: '重新试访' }).click()
  await expect(page.getByRole('textbox')).toHaveValue('')
  await page.getByRole('button', { name: '平时顾客是怎么预约座位的？' }).click()
  await page.getByRole('textbox').press('Control+Enter')
  await expect(page.getByText('已完成', { exact: true })).toBeVisible()
  expect(trials[1]?.sessionId).not.toBe(trial.sessionId)
})

test('只收到半句不确认完成，手动重试复用首次会话与问题', async ({ page }) => {
  let incomplete = true
  const calls = await serve(page, {
    stream: async (route, request) => {
      if (!incomplete) return success(route, request)
      incomplete = false
      return route.fulfill({
        contentType: 'text/event-stream',
        body: 'event:delta\ndata:{"content":"半句"}\n\n',
      })
    },
  })
  await open(page)
  await page.getByRole('button', { name: '发送问题' }).click()
  await expect(page.getByRole('alert')).toContainText('STREAM_INTERRUPTED')
  await expect(page.getByText('已完成', { exact: true })).toHaveCount(0)
  expect(calls).toHaveLength(1)
  await page.getByRole('button', { name: '用原会话重试' }).click()
  await expect(page.getByText('每天九点开门。')).toBeVisible()
  await expect(page.getByText('半句', { exact: true })).toHaveCount(0)
  expect(calls).toHaveLength(2)
  expect(calls[1]).toEqual(calls[0])
})

test('开流前 JSON 错误和开流后 error 都不当作成功，已提交时禁止重复生成', async ({ page }) => {
  let first = true
  const calls = await serve(page, {
    stream: async (route) => {
      if (first) {
        first = false
        return route.fulfill({
          status: 409,
          headers: { 'X-Project-Id': '322', 'X-Execution-Id': 'early-error' },
          json: { code: 'SESSION_BUSY', message: '会话仍在生成' },
        })
      }
      return route.fulfill({
        contentType: 'text/event-stream',
        body: 'event:error\ndata:{"code":"FIRST_TURN_ALREADY_COMMITTED","message":"已经有回答"}\n\n',
      })
    },
  })
  await open(page)
  await page.getByRole('button', { name: '发送问题' }).click()
  await expect(page.getByRole('alert')).toContainText('SESSION_BUSY')
  await page.getByText('试访编号').click()
  await expect(page.getByText('项目 322')).toBeVisible()
  await expect(page.getByText('执行 early-error')).toBeVisible()
  await page.getByRole('button', { name: '用原会话重试' }).click()
  await expect(page.getByRole('alert')).toContainText('FIRST_TURN_ALREADY_COMMITTED')
  await expect(page.getByRole('button', { name: '用原会话重试' })).toHaveCount(0)
  await expect(page.getByText('已完成', { exact: true })).toHaveCount(0)
  expect(calls[0]).toEqual(calls[1])
})

test('停止接收后不会把迟到的响应覆盖到下次试访', async ({ page }) => {
  let release!: () => void
  const paused = new Promise<void>((resolve) => {
    release = resolve
  })
  const calls = await serve(page, {
    stream: async (route, request) => {
      if (request.message === '几点开门？') await paused
      await success(route, request)
    },
  })
  await open(page)
  await page.getByRole('button', { name: '发送问题' }).click()
  await expect.poll(() => calls.length).toBe(1)
  await page.getByRole('button', { name: '停止接收' }).click()
  await expect(page.getByRole('alert')).toContainText('CANCELED')
  await page.getByRole('button', { name: '重新试访' }).click()
  release()
  await expect(page.getByRole('textbox')).toHaveValue('')
  await page.getByRole('textbox').fill('明天呢？')
  await page.getByRole('button', { name: '发送问题' }).click()
  await expect(page.getByText('已完成', { exact: true })).toBeVisible()
  expect(calls[1]?.sessionId).not.toEqual(calls[0]?.sessionId)
})
