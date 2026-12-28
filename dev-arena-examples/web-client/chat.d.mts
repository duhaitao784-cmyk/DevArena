export interface ChatRequest {
  message: string
  sessionId?: string
  scenarioId?: string
  projectId?: number
  firstTurnOnly?: boolean
}

export interface ChatResponse {
  content: string
  sessionId: string
  scenarioId: string
  projectId?: number
  executionId: string | null
}

export interface ChatStreamOptions {
  signal?: AbortSignal
  onOpen?: (headers: Headers) => void
  onDelta?: (fragment: string) => void
}

export class ChatError extends Error {
  constructor(response: Response, code: string, message: string)
  status: number
  code: string
  headers: Headers
}

export function readChatStream(
  response: Response,
  options?: Omit<ChatStreamOptions, 'signal'>,
): Promise<ChatResponse>
export function streamChat(
  origin: string,
  request: ChatRequest,
  options?: ChatStreamOptions,
): Promise<ChatResponse>
