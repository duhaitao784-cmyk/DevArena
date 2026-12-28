import {
  ChatError,
  streamChat,
  type ChatStreamOptions,
} from '../../../dev-arena-examples/web-client/chat.mjs'
import { apiOrigin, ApiError } from './http'

export interface TrialRequest {
  scenarioId: string
  sessionId: string
  message: string
}

interface TrialOptions extends Omit<ChatStreamOptions, 'onOpen'> {
  onHeaders?: (headers: Headers) => void
}

// 每个试访只提交首轮，结果不明时仍使用原会话编号。完整对话由后续的项目工作台管理。
export async function interview(request: TrialRequest, { signal, onHeaders, onDelta }: TrialOptions) {
  try {
    const result = await streamChat(
      apiOrigin(),
      { ...request, firstTurnOnly: true },
      {
        signal,
        onOpen: onHeaders,
        onDelta,
      },
    )
    if (result.sessionId !== request.sessionId || result.scenarioId !== request.scenarioId) {
      throw new ApiError('WRONG_SESSION', '返回的会话与当前试访不匹配，请检查执行记录。')
    }
    return result
  } catch (error) {
    if (signal?.aborted || error instanceof ApiError) throw error
    if (error instanceof ChatError) {
      // 开流前返回的 JSON 错误也可能已经绑定了项目，保留响应头供用户回查。
      if (error.status < 200 || error.status >= 300) onHeaders?.(error.headers)
      throw new ApiError(
        error.code || 'INVALID_RESPONSE',
        error.message || '未收到有效的错误详情。',
        error.status,
        error.headers.get('X-Execution-Id') ?? undefined,
      )
    }
    throw new ApiError('STREAM_UNAVAILABLE', '未收到完整回答。请核对连接和执行记录，避免重复提交。')
  }
}
