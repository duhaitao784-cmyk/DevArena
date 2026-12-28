import { afterEach, describe, expect, it, vi } from 'vitest'
import { interview } from '../../src/api/interview'
import {
  listMessages,
  parseProject,
  projectNumber,
  projectsDisabled,
  saveProject,
  validSession,
  type Project,
} from '../../src/api/projects'
import { ApiError } from '../../src/api/http'
import { projectScene } from '../../src/projects'

const record: Project = {
  id: 7,
  name: '预约练习',
  scenarioId: 'study-room',
  scenarioRevision: 2,
  status: 'ACTIVE',
  createdAt: '2026-12-21T09:00:00.000Z',
  updatedAt: '2026-12-22T13:30:00Z',
}

describe('项目契约', () => {
  it('只保留项目公开字段，原版本不可用时不展示新版任务', () => {
    expect(parseProject({ ...record, extra: { details: 'internal' } })).toEqual(record)
    const scene = __PUBLIC_SCENARIOS__.find((item) => item.id === record.scenarioId)!
    const current = { ...record, scenarioRevision: scene.revision }
    expect(projectScene(current, [scene])).toEqual(scene)
    expect(projectScene({ ...current, scenarioRevision: scene.revision + 1 }, [scene])).toBeUndefined()
    expect(projectScene(current, [])).toBeUndefined()
  })
  it.each([
    { id: 0 },
    { id: Number.MAX_SAFE_INTEGER + 1 },
    { name: '' },
    { status: 'DELETED' },
    { scenarioId: 'a/b' },
    { scenarioRevision: 1.1 },
    { createdAt: 'bad' },
  ])('拒绝损坏的项目 %o', (change) => {
    expect(() => parseProject({ ...record, ...change })).toThrow()
  })
  it('无效路由不发送请求，不把找不到的项目当作 MySQL 未启用', async () => {
    expect(projectNumber('7')).toBe(7)
    for (const id of ['0', '-2', '1.5', '0x10', '1e2', '../2', '9007199254740992']) {
      expect(() => projectNumber(id)).toThrow(ApiError)
    }
    expect(validSession('session_A-9')).toBe(true)
    expect(validSession('a'.repeat(65))).toBe(false)
    await expect(listMessages(7, '../../private', 0, 50)).rejects.toMatchObject({
      code: 'CONVERSATION_NOT_FOUND',
    })
    expect(projectsDisabled(new ApiError('ENDPOINT_NOT_FOUND', '', 404))).toBe(true)
    expect(projectsDisabled(new ApiError('MYSQL_DISABLED', '', 409))).toBe(true)
    expect(projectsDisabled(new ApiError('PROJECT_NOT_FOUND', '', 404))).toBe(false)
  })
  it('创建和重命名在发送请求前检查名称及场景', async () => {
    await expect(saveProject({ type: 'create' }, '  ', 'study-room')).rejects.toMatchObject({
      code: 'INVALID_REQUEST',
    })
    await expect(saveProject({ type: 'create' }, '练习', '')).rejects.toMatchObject({
      code: 'INVALID_REQUEST',
    })
    await expect(
      saveProject({ type: 'rename', project: record }, '长'.repeat(129), ''),
    ).rejects.toMatchObject({ code: 'INVALID_REQUEST' })
  })
})

describe('项目访谈', () => {
  const question = { message: '如何取号？', scenarioId: 'study-room', sessionId: 'visit', projectId: 7 }
  function server(projectId: number) {
    vi.stubGlobal('window', { location: { origin: 'http://localhost:5173' } })
    vi.stubEnv('VITE_API_ORIGIN', '')
    const send = vi.fn(
      async (_url: URL, _options: RequestInit) =>
        new Response(
          'event:delta\ndata:{"content":"出示预约单"}\n\nevent:done\ndata:' +
            JSON.stringify({ ...question, projectId }) +
            '\n\n',
          { headers: { 'Content-Type': 'text/event-stream' } },
        ),
    )
    vi.stubGlobal('fetch', send)
    return send
  }
  afterEach(() => {
    vi.unstubAllGlobals()
    vi.unstubAllEnvs()
  })

  it('只对当前项目已保存的会话取消首轮限制', async () => {
    const send = server(7)
    await interview(question, { hasHistory: false })
    await interview(question, { hasHistory: true })
    const trial = { message: '试访', scenarioId: 'tea-shop', sessionId: 'trial' }
    // 试访即使收到错误的历史标记，也不能发送不带首轮保护的追问。
    await expect(interview(trial, { hasHistory: true })).rejects.toMatchObject({ code: 'WRONG_SESSION' })
    expect(send.mock.calls.map(([, init]) => JSON.parse(String(init.body)))).toEqual([
      { ...question, firstTurnOnly: true },
      question,
      { ...trial, firstTurnOnly: true },
    ])
  })
  it('不把其他项目返回的 done 确认为本轮回答', async () => {
    const send = server(8)
    await expect(interview(question, { hasHistory: true })).rejects.toMatchObject({
      code: 'WRONG_SESSION',
    })
    expect(send).toHaveBeenCalledTimes(1)
  })
})
