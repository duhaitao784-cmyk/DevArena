import { test, expect, type Page } from '@playwright/test'
import { chooseOption } from './chooseOption'
import { history, project } from './project-api'
import { draft, requirementServer } from './requirement-api'

const board = '/projects/7?view=requirements'
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const rows = (page: Page) => page.getByRole('group', { name: '需求列表' }).getByRole('button')

test('未提取到明确需求时只填入追问示例，不自动发送或覆盖未发的问题', async ({ page }) => {
  const api = await requirementServer(page, {
    project: project({ scenarioId: 'tea-shop', scenarioRevision: 5 }),
    items: [],
  })
  await page.goto(board)
  await expect(page.getByText('已分析，暂无明确需求')).toBeVisible()
  await button(page, '将示例填入访谈').click()
  const question = page.locator('#question')
  await expect(question).toHaveValue(/甜度和冰量/)
  await question.fill('我先自己想一想')
  await button(page, '需求管理').click()
  await expect(page.getByText(/访谈中有未发送的问题/)).toBeVisible()
  await expect(button(page, '将示例填入访谈')).toHaveCount(0)
  await button(page, '继续访谈').click()
  await expect(question).toHaveValue('我先自己想一想')
  expect(api.writes).toHaveLength(0)
  expect(api.trials).toHaveLength(0)
})

test('从第一轮新访谈手动提取，原话回到正确的会话并保留草稿', async ({ page }) => {
  const api = await requirementServer(page, {
    items: [],
    messages: new Map(),
    through: 0,
    handle: async (route, path) => {
      if (path !== '/extract') return false
      const sessionId = api.trials[0]!.sessionId
      api.items.push(draft({ sourceSessionId: sessionId, sourceQuote: '九点开门' }))
      api.state.through = 2
      await route.fulfill({
        json: {
          sessionId,
          created: api.items,
          createdCount: 1,
          duplicateCount: 0,
          processedRounds: 1,
          extractedThrough: 2,
          hasMore: false,
        },
      })
      return true
    },
  })
  await page.goto('/projects/7')
  await button(page, '需求管理').click()
  await expect(button(page, '前往访谈')).toBeVisible()
  await expect(button(page, '提取需求')).toHaveCount(0)
  await button(page, '前往访谈').click()
  const question = page.locator('#question')
  await question.fill('几点开门？')
  await button(page, '发送问题').click()
  await expect(button(page, '分析需求')).toBeVisible()
  await question.fill('尚未发出的追问')
  await button(page, '分析需求').click()
  await expect(page).toHaveURL(/view=requirements/)
  await expect(page.locator('.analyst')).toContainText('待分析 1 轮')
  await expect(page.locator('.analyst')).toContainText('使用真实模型会消耗额度')
  expect(api.writes).toEqual([])
  await button(page, '提取需求').click()
  await expect(rows(page)).toHaveCount(1)
  await expect(button(page, '提取需求')).toHaveCount(0)
  await expect(page.locator('.notice')).toContainText('新增 1 条草稿')
  expect(api.writes).toEqual([{ sessionId: api.trials[0]!.sessionId }])
  const beforeCheck = api.urls.length
  await button(page, '核对问答').click()
  await expect(page.locator('.exchange mark')).toHaveText('九点开门')
  await expect(page.locator('.exchange')).toContainText('几点开门？')
  const evidence = api.urls.slice(beforeCheck).filter((u) => u.pathname.endsWith('/messages'))
  expect(evidence).toHaveLength(1)
  const url = evidence[0]!
  expect(url.searchParams.get('after')).toBe('0')
  expect(url.searchParams.get('limit')).toBe('2')
  await button(page, '打开来源会话').click()
  await expect(question).toHaveValue('尚未发出的追问')
  await expect(page.locator('.transcript article')).toHaveCount(2)
  expect(api.trials).toHaveLength(1)
  const storage = await page.evaluate(() => JSON.stringify([localStorage, sessionStorage]))
  expect(storage).not.toMatch(/尚未发出|九点开门|几点开门|预约时间范围/)
})

test('超过十轮须手动继续，等待时阻止重复提交，无新需求也显示结果', async ({ page }) => {
  let release!: () => void
  const paused = new Promise<void>((resolve) => {
    release = resolve
  })
  const api = await requirementServer(page, {
    messages: new Map([['alpha', history(22)]]),
    through: 0,
    items: [],
    handle: async (route, path) => {
      if (path !== '/extract') return false
      const first = api.state.through === 0
      if (first) await paused
      api.state.through = first ? 20 : 22
      await route.fulfill({
        headers: { 'x-execution-id': 'batch-' + api.state.through },
        json: {
          sessionId: 'alpha',
          created: [],
          createdCount: 0,
          processedRounds: first ? 10 : 1,
          duplicateCount: first ? 2 : 0,
          extractedThrough: api.state.through,
          hasMore: first,
        },
      })
      return true
    },
  })
  await page.goto(board)
  await expect(page.locator('.progress')).toContainText('本次 10 轮')
  await button(page, '提取需求').click()
  await expect(button(page, '分析中…')).toBeDisabled()
  await expect(button(page, '访谈')).toBeDisabled()
  await expect(button(page, '归档项目')).toBeDisabled()
  release()
  await expect(button(page, '继续提取')).toBeEnabled()
  await expect(page.locator('.notice')).toContainText('跳过 2 条重复需求')
  await page.getByText('执行编号', { exact: true }).click()
  await expect(page.locator('.notice')).toContainText('batch-20')
  expect(api.writes).toEqual([{ sessionId: 'alpha' }])
  await button(page, '继续提取').click()
  await expect(page.locator('.progress')).toContainText('已分析 11 / 11 轮')
  await expect(page.locator('.notice')).toContainText('本批未发现可提取的需求')
  await page.reload()
  await expect(button(page, '继续访谈')).toBeVisible()
  expect(api.writes).toHaveLength(2)
})

test('提取响应丢失时回查进度，绝不自动补发', async ({ page }) => {
  const api = await requirementServer(page, {
    through: 0,
    items: [],
    handle: async (route, path) => {
      if (path !== '/extract') return false
      api.state.through = 2
      api.items.push(draft())
      await route.abort()
      return true
    },
  })
  await page.goto(board)
  await button(page, '提取需求').click()
  await expect(button(page, '提取需求')).toBeDisabled()
  await button(page, '刷新并核对').click()
  await expect(rows(page)).toHaveCount(1)
  await expect(page.locator('.progress')).toContainText('已全部分析')
  await expect(button(page, '提取需求')).toHaveCount(0)
  expect(api.writes).toEqual([{ sessionId: 'alpha' }])
})

test('只提交实际改动，按顺序驳回、重新打开和确认，导出服务端 Markdown', async ({ page }) => {
  const item = draft()
  const paths: string[] = []
  const api = await requirementServer(page, {
    items: [item],
    handle: async (route, path) => {
      const req = route.request()
      if (path === '/document') {
        await route.fulfill({
          contentType: 'text/markdown;charset=UTF-8',
          body: '# 规则\n\n已确认的需求',
        })
        return true
      }
      if (req.method() === 'GET') return false
      paths.push(req.method() + ' ' + path)
      if (path === '/12') Object.assign(item, { ...req.postDataJSON(), reason: undefined })
      else if (path.endsWith('/reject')) item.status = 'REJECTED'
      else if (path.endsWith('/reopen')) item.status = 'DRAFT'
      else if (path.endsWith('/confirm')) item.status = 'CONFIRMED'
      item.version++
      await route.fulfill({ json: item })
      return true
    },
  })
  await page.goto(board)
  const note = page.locator('#req-reason')
  const detail = page.locator('.requirement')
  await expect(button(page, '导出已确认')).toBeDisabled()
  await button(page, '编辑草稿').click()
  await expect(button(page, '保存修改')).toBeDisabled()
  await page.locator('#req-title').fill('  明确预约时段  ')
  await chooseOption(page.locator('#req-kind'), '功能诉求')
  await note.fill('  补充细节 ')
  await button(page, '保存修改').click()
  await expect(detail).toContainText('v2 ·')
  await expect(detail.locator('h2')).toHaveText('明确预约时段')
  await expect(detail.locator('.quote')).toHaveText('已保存的回答2')
  await button(page, '驳回需求').click()
  await note.fill('  ')
  await expect(button(page, '确定驳回')).toBeDisabled()
  await note.fill('仍有歧义')
  await button(page, '确定驳回').click()
  await expect(detail).toContainText('v3 ·')
  await expect(button(page, '编辑草稿')).toHaveCount(0)
  await button(page, '重新打开').click()
  await expect(button(page, '转为草稿')).toBeDisabled()
  await note.fill('已澄清')
  await button(page, '转为草稿').click()
  await expect(detail).toContainText('v4 ·')
  await button(page, '确认需求').click()
  await button(page, '确认通过').click()
  await expect(detail).toContainText('v5 ·')
  await expect(page.locator('.filters')).toContainText('已确认 1')
  expect(paths).toEqual(['PATCH /12', 'POST /12/reject', 'POST /12/reopen', 'POST /12/confirm'])
  expect(api.writes).toEqual([
    { title: '明确预约时段', kind: 'FEATURE', version: 1, reason: '补充细节' },
    { version: 2, reason: '仍有歧义' },
    { version: 3, reason: '已澄清' },
    { version: 4 },
  ])
  const file = page.waitForEvent('download')
  await button(page, '导出已确认').click()
  expect((await file).suggestedFilename()).toBe('project-7-requirements.md')
})

test('版本冲突保留编辑内容，比较服务器版本后关闭刷新，不能用新版本自动覆盖', async ({ page }) => {
  const item = draft()
  const api = await requirementServer(page, {
    items: [item],
    handle: async (route, path) => {
      if (path !== '/12' || route.request().method() !== 'PATCH') return false
      item.title = '另一页面已经改过'
      item.version = 2
      await route.fulfill({
        status: 409,
        json: { code: 'REQUIREMENT_VERSION_CONFLICT', message: '需求版本已变化' },
      })
      return true
    },
  })
  await page.goto(board)
  await button(page, '编辑草稿').click()
  const title = page.locator('#req-title')
  await title.fill('我的修改')
  await button(page, '保存修改').click()
  await expect(page.getByRole('alert')).toContainText('需求版本已变化')
  await button(page, '查看最新版本').click()
  await expect(page.locator('.compare')).toContainText('另一页面已经改过')
  await expect(title).toHaveValue('我的修改')
  await expect(button(page, '保存修改')).toHaveCount(0)
  await button(page, '关闭并刷新').click()
  await expect(page.locator('.requirement h2')).toHaveText('另一页面已经改过')
  expect(api.writes).toEqual([{ version: 1, title: '我的修改' }])
})

test('状态筛选使用项目范围，末页最后一条确认后自动回退', async ({ page }) => {
  const items = Array.from({ length: 9 }, (_, i) =>
    draft({ id: 20 - i, title: '第 ' + (i + 1) + ' 条需求' }),
  )
  items.push(draft({ id: 11, title: '另一次访谈的规则', sourceSessionId: 'beta', status: 'CONFIRMED' }))
  const api = await requirementServer(page, {
    items,
    handle: async (route, path) => {
      if (path !== '/12/confirm') return false
      const updated = Object.assign(items[8]!, { status: 'CONFIRMED', version: 2 })
      await route.fulfill({ json: updated })
      return true
    },
  })
  await page.goto(board)
  await button(page, '草稿 9').click()
  await expect(rows(page)).toHaveCount(8)
  await button(page, '下一页需求').click()
  await expect(rows(page)).toHaveCount(1)
  await expect(page.locator('.requirement h2')).toHaveText('第 9 条需求')
  await button(page, '确认需求').click()
  await button(page, '确认通过').click()
  await expect(rows(page)).toHaveCount(8)
  await expect(button(page, '草稿 8')).toHaveAttribute('aria-pressed', 'true')
  await expect(button(page, '上一页需求')).toHaveCount(0)
  await button(page, '已确认 2').click()
  await expect(rows(page)).toHaveCount(2)
  await expect(rows(page).last()).toContainText('另一次访谈的规则')
  expect(
    api.urls.some(
      (u) =>
        u.searchParams.get('status') === 'DRAFT' &&
        u.searchParams.get('offset') === '8' &&
        u.searchParams.get('limit') === '9',
    ),
  ).toBe(true)
})

test('用来源会话和轮次核对原话，消息 ID 或引文不同都不能展示错误回答', async ({ page }) => {
  const original = history(4)
  const item = draft({
    sourceSessionId: 'beta',
    sourceMessageId: 44,
    sourceSequenceNo: 4,
    sourceQuote: '预约上限',
  })
  original[3]!.content = '未核实的预约上限'
  const api = await requirementServer(page, {
    items: [item],
    messages: new Map([
      ['beta', original],
      ['alpha', history()],
    ]),
  })
  await page.goto(board + '&session=alpha')
  await button(page, '核对问答').click()
  const source = page.locator('.exchange')
  await expect(source).toContainText('没有找到与引文一致的完整问答')
  await expect(source).not.toContainText('未核实')
  original[3]!.id = 44
  original[3]!.content = '完全不同的回答'
  await button(page, '重新核对').click()
  await expect(source).toContainText('没有找到与引文一致的完整问答')
  await expect(source).not.toContainText('完全不同')
  original[3]!.content = '门店的预约上限为七天'
  await button(page, '重新核对').click()
  await expect(source.locator('mark')).toHaveText('预约上限')
  await expect(source).toContainText('已保存的问题3')
  expect(
    api.urls.filter((u) => u.pathname.endsWith('/beta/messages') && u.searchParams.get('after') === '2'),
  ).toHaveLength(3)
  await button(page, '打开来源会话').click()
  await expect(page).toHaveURL(/session=beta$/)
  await expect(page.locator('.transcript article')).toHaveCount(4)
  expect(api.writes).toHaveLength(0)
})

for (const archived of [true, false]) {
  test(
    (archived ? '归档' : '场景版本变化') + '后禁止写入，仍可在窄屏查看并翻页核对快照',
    async ({ page }) => {
      await page.setViewportSize({ width: 360, height: 720 })
      const item = draft({ version: 6, title: '预约'.repeat(100) })
      const api = await requirementServer(page, {
        project: project(archived ? { status: 'ARCHIVED' } : { scenarioRevision: 1 }),
        items: [item],
        through: 0,
        handle: async (route, path) => {
          if (path !== '/12/changes') return false
          const params = new URL(route.request().url()).searchParams
          const start = Number(params.get('offset')),
            limit = Number(params.get('limit'))
          const versions = Array.from({ length: 6 }, (_, index) => {
            const version = 6 - index
            return {
              version,
              changeType: version === 1 ? 'CREATED' : 'UPDATED',
              reason: version === 1 ? null : '明确口径',
              createdAt: item.createdAt,
              snapshot: { ...item, version, title: '历史版本 ' + version },
            }
          })
          await route.fulfill({ json: versions.slice(start, start + limit) })
          return true
        },
      })
      await page.goto(board)
      await expect(page.locator('.readonly')).toContainText(archived ? '项目已归档' : '当前只能查看记录')
      await rows(page).first().click()
      await expect(page.locator('.requirement')).toBeVisible()
      for (const name of ['编辑草稿', '确认需求', '驳回需求', '提取需求', '重新打开'])
        await expect(button(page, name)).toHaveCount(0)
      await page.getByRole('button', { name: /版本记录/ }).click()
      const changes = page.locator('.history details')
      await expect(changes).toHaveCount(5)
      await changes.first().locator('summary').click()
      await expect(changes.first()).toContainText('明确口径')
      await button(page, '下一页版本').click()
      await expect(changes).toHaveCount(1)
      await changes.first().locator('summary').click()
      await expect(changes.first()).toContainText('历史版本 1')
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
      expect(api.writes).toHaveLength(0)
    },
  )
}

test('导出拒绝伪装成功的 HTML 响应，不下载错误页面', async ({ page }) => {
  await requirementServer(page, {
    items: [draft({ status: 'CONFIRMED', version: 2 })],
    handle: async (route, path) => {
      if (path !== '/document') return false
      await route.fulfill({ contentType: 'text/html', body: '<html>页面不存在</html>' })
      return true
    },
  })
  let downloads = 0
  page.on('download', () => downloads++)
  await page.goto(board)
  await button(page, '导出已确认').click()
  await expect(page.getByRole('alert')).toContainText('没有收到 Markdown 清单')
  expect(downloads).toBe(0)
})

test('服务器已确认但浏览器断线，回查到已确认状态，不重放写请求', async ({ page }) => {
  const item = draft()
  const api = await requirementServer(page, {
    items: [item],
    handle: async (route, path) => {
      if (path !== '/12/confirm') return false
      item.version = 2
      item.status = 'CONFIRMED'
      await route.abort()
      return true
    },
  })
  await page.goto(board)
  await button(page, '确认需求').click()
  await button(page, '确认通过').click()
  await button(page, '查看最新版本').click()
  await expect(page.locator('.compare')).toContainText('最新版本 v2 · 已确认')
  await button(page, '关闭并刷新').click()
  await button(page, '重新打开').click()
  await expect(page.getByRole('dialog')).toContainText('重新关联验收用例')
  await button(page, '取消').click()
  expect(api.writes).toEqual([{ version: 1 }])
})

test('发现更高版本后即使收起历史也不能基于旧版本审核', async ({ page }) => {
  const item = draft()
  const api = await requirementServer(page, {
    items: [item],
    handle: async (route, path) => {
      if (path !== '/12/changes') return false
      item.version = 2
      item.status = 'CONFIRMED'
      await route.fulfill({
        json: [
          {
            snapshot: item,
            version: 2,
            changeType: 'CONFIRMED',
            reason: null,
            createdAt: item.updatedAt,
          },
        ],
      })
      return true
    },
  })
  await page.goto(board)
  const history = page.getByRole('button', { name: /版本记录/ })
  await history.click()
  await expect(button(page, '刷新清单')).toBeVisible()
  await history.click()
  await expect(button(page, '确认需求')).toHaveCount(0)
  await button(page, '刷新清单').click()
  await expect(button(page, '重新打开')).toBeVisible()
  expect(api.writes).toEqual([])
})

test('会话与返回的进度不符时不允许提取，重新读取后才恢复', async ({ page }) => {
  let stale = true
  const api = await requirementServer(page, {
    items: [],
    through: 0,
    handle: async (route, path) => {
      if (path !== '/summary' || !stale) return false
      await route.fulfill({
        json: {
          projectId: 7,
          batchRounds: 10,
          counts: { DRAFT: 0, CONFIRMED: 0, REJECTED: 0 },
          session: {
            sessionId: 'elsewhere',
            title: '其他项目标题',
            latestSequence: 2,
            extractedThrough: 0,
          },
        },
      })
      return true
    },
  })
  await page.goto(board)
  await expect(page.locator('.analyst [role=alert]')).toContainText('响应格式异常')
  await expect(page.locator('.analyst')).not.toContainText('其他项目标题')
  await expect(button(page, '提取需求')).toHaveCount(0)
  stale = false
  await button(page, '重新读取').click()
  await expect(button(page, '提取需求')).toBeEnabled()
  expect(api.writes).toHaveLength(0)
})
