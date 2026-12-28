import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { apiError, resolveOrigin } from '../../src/api/http'
import { getScenario } from '../../src/api'
import { interview } from '../../src/api/interview'

const origin = 'http://127.0.0.1:5173'

describe('服务地址和错误处理', () => {
  it('默认使用当前来源，显式提供的后端地址保留端口', () => {
    expect(resolveOrigin(' ', origin)).toBe(origin)
    expect(resolveOrigin('http://127.0.0.1:8080/', origin)).toBe('http://127.0.0.1:8080')
  })

  it.each([
    'file:///a',
    '/api',
    'https://name@host',
    'https://host/api',
    'https://host?q=x',
    'https://host#id',
  ])('拒绝无效来源 %s', (address) => {
    expect(() => resolveOrigin(address, origin)).toThrow()
  })

  it('错误保留业务码、状态、执行编号和恢复信息，忽略非 JSON 代理正文', () => {
    const data = { code: 'SESSION_BUSY', message: '会话正忙', sessionId: 'existing' }
    expect(
      apiError({
        isAxiosError: true,
        response: { status: 409, data, headers: { 'x-execution-id': 'trace' } },
      }),
    ).toMatchObject({
      code: 'SESSION_BUSY',
      message: '会话正忙',
      status: 409,
      data,
      executionId: 'trace',
    })
    const html = apiError({
      isAxiosError: true,
      response: { status: 502, data: '<html>proxy</html>', headers: {} },
    })
    expect(html.code).toBe('HTTP_502')
    expect(html.message).not.toContain('html')
    expect(apiError({ isAxiosError: true, code: 'ECONNABORTED' }).code).toBe('TIMEOUT')
    expect(apiError({ isAxiosError: true }).code).toBe('NETWORK')
  })

  it('非法路由参数在发请求前被拒绝', async () => {
    await expect(getScenario('../outside')).rejects.toMatchObject({
      status: 404,
      code: 'SCENARIO_NOT_FOUND',
    })
  })
})

describe('首轮试访', () => {
  const message = { sessionId: 'session', scenarioId: 'study-room', message: '您好' }
  const data = { sessionId: 'session', scenarioId: 'study-room', content: '' }
  const reply = (sessionId: string) =>
    new Response(
      'event:delta\ndata:{"content":"座位"}\n\nevent:done\ndata:' +
        JSON.stringify({ ...data, sessionId }) +
        '\n\n',
      { headers: { 'Content-Type': 'text/event-stream', 'X-Execution-Id': 'trace' } },
    )

  beforeEach(() => {
    vi.stubGlobal('window', { location: { origin } })
    vi.stubEnv('VITE_API_ORIGIN', '')
  })
  afterEach(() => {
    vi.unstubAllGlobals()
    vi.unstubAllEnvs()
  })

  it('用 POST 发送受保护的首轮，不发送凭据，逐段读取至 done', async () => {
    const send = vi.fn().mockResolvedValue(reply('session'))
    vi.stubGlobal('fetch', send)
    const onDelta = vi.fn()
    const response = await interview(message, { onDelta })
    const [url, options] = send.mock.calls[0]!
    expect(url.href).toBe(origin + '/api/v1/chat/stream')
    expect(options).toMatchObject({ method: 'POST', credentials: 'omit' })
    expect(JSON.parse(options.body)).toEqual({ ...message, firstTurnOnly: true })
    expect(response).toMatchObject({ content: '座位', executionId: 'trace' })
    expect(onDelta).toHaveBeenCalledWith('座位')
  })

  it('不接受其他会话的完成事件', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(reply('other')))
    await expect(interview(message, {})).rejects.toMatchObject({ code: 'WRONG_SESSION' })
  })

  it('流式业务错误保留编号并且不自动重试', async () => {
    const send = vi
      .fn()
      .mockResolvedValue(
        new Response(
          'event:error\ndata:{"code":"FIRST_TURN_ALREADY_COMMITTED","message":"已有回答"}\n\n',
          { headers: { 'Content-Type': 'text/event-stream', 'X-Execution-Id': 'trace' } },
        ),
      )
    vi.stubGlobal('fetch', send)
    await expect(interview(message, {})).rejects.toMatchObject({
      code: 'FIRST_TURN_ALREADY_COMMITTED',
      status: 200,
      executionId: 'trace',
    })
    expect(send).toHaveBeenCalledTimes(1)
  })
})
