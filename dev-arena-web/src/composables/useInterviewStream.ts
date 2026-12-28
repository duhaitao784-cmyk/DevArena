import { computed, onBeforeUnmount, ref, shallowRef } from 'vue'
import { ApiError, apiError } from '../api/http'
import { interview, type InterviewRequest } from '../api/interview'

export function newSessionId() {
  if (typeof crypto.randomUUID === 'function') return crypto.randomUUID()
  // 非 HTTPS 的局域网开发地址可能没有 randomUUID。
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
}

// 单轮试访和项目访谈共用流的生命周期。上层决定何时核对记录，绝不自动重发。
export function useInterviewStream() {
  const answer = ref('')
  const executionId = ref('')
  const problem = shallowRef<ApiError>()
  const active = shallowRef<AbortController>()
  const streaming = computed(() => !!active.value)
  function reset() {
    answer.value = executionId.value = ''
    problem.value = undefined
  }

  async function run(
    request: InterviewRequest,
    hasHistory: boolean,
    headers?: (value: Headers) => void,
  ) {
    if (streaming.value) return
    reset()
    const controller = new AbortController()
    active.value = controller
    const { signal } = controller
    const timeout = window.setTimeout(() => controller.abort('timeout'), 120_000)
    try {
      const reply = await interview(request, {
        signal,
        hasHistory,
        onHeaders(value) {
          executionId.value = value.get('X-Execution-Id') || ''
          headers?.(value)
        },
        onDelta(text) {
          if (!signal.aborted) answer.value += text
        },
      })
      signal.throwIfAborted()
      answer.value = reply.content
      return reply
    } catch (error) {
      const expired = signal.reason === 'timeout'
      problem.value = signal.aborted
        ? new ApiError(
            expired ? 'TIMEOUT' : 'CANCELED',
            expired ? '等待回答超时，请核对执行记录。' : '已停止接收，回答可能尚未保存。',
          )
        : apiError(error)
    } finally {
      window.clearTimeout(timeout)
      active.value = undefined
    }
  }

  function stop() {
    active.value?.abort()
  }
  onBeforeUnmount(stop)
  return { answer, executionId, problem, streaming, run, stop, reset }
}
