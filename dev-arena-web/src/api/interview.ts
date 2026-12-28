import {
  ChatError,
  streamChat,
  type ChatStreamOptions,
} from '../../../dev-arena-examples/web-client/chat.mjs'
import { apiOrigin, ApiError } from './http'

export interface InterviewRequest {
  scenarioId: string
  sessionId: string
  message: string
  projectId?: number
}

interface InterviewOptions extends Omit<ChatStreamOptions, 'onOpen'> {
  onHeaders?: (headers: Headers) => void
  hasHistory?: boolean
}

// 只在项目内读到已提交的历史后，才允许把本轮作为追问。试访和空会话始终启用首轮保护。
export async function interview(
  request: InterviewRequest,
  { signal, onHeaders, onDelta, hasHistory }: InterviewOptions,
) {
  try {
    const result = await streamChat(
      apiOrigin(),
      request.projectId && hasHistory ? request : { ...request, firstTurnOnly: true },
      {
        signal,
        onOpen(headers) {
          // 在显示首个分片前先检查可见的绑定信息，结束事件仍需独立校验。
          const session = headers.get('X-Session-Id')
          const project = headers.get('X-Project-Id')
          if (
            (session !== null && session !== request.sessionId) ||
            (project !== null &&
              request.projectId !== undefined &&
              project !== String(request.projectId))
          )
            throw new ApiError('WRONG_SESSION', '响应头中的会话或项目不匹配，请检查执行记录。')
          onHeaders?.(headers)
        },
        onDelta,
      },
    )
    if (
      result.sessionId !== request.sessionId ||
      result.scenarioId !== request.scenarioId ||
      (request.projectId !== undefined && result.projectId !== request.projectId)
    ) {
      throw new ApiError('WRONG_SESSION', '返回的会话、场景或项目不匹配，请检查执行记录。')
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
