import { computed, onBeforeUnmount, ref, shallowRef } from 'vue'
import { type ApiError, apiError } from '../api/http'
import { getConversation, listMessages, type SavedMessage, type Conversation } from '../api/projects'
import { completeHistory, containsExchange } from '../projects'
import { newSessionId, useInterviewStream } from './useInterviewStream'

interface Session {
  projectId: number
  scenarioId: string
  sessionId?: string
}

export function useProjectInterview(session: Session, onChange: (id: string) => void) {
  const { projectId, scenarioId } = session
  const sessionId = ref(session.sessionId ?? '')
  const current = shallowRef<Conversation>()
  const messages = shallowRef<SavedMessage[]>([])
  const hasEarlier = ref(false)
  const loading = ref(false)
  const historyError = shallowRef<ApiError>()
  const complete = computed(() => completeHistory(messages.value, hasEarlier.value))
  const last = computed(() => messages.value.at(-1)?.sequenceNo ?? 0)
  const controller = new AbortController()
  const { signal } = controller
  onBeforeUnmount(() => controller.abort())

  // 父组件按会话挂载。切换、离开或翻页后，迟到的响应都不能改动另一个会话。
  async function load() {
    if (!sessionId.value || loading.value || busy.value) return
    loading.value = true
    historyError.value = undefined
    try {
      const before = messages.value[0]?.sequenceNo
      const page = await getConversation(projectId, sessionId.value, signal, before)
      if (signal.aborted) return
      current.value = page.conversation
      hasEarlier.value = page.hasEarlier
      messages.value = [...page.messages, ...messages.value]
    } catch (reason) {
      if (!signal.aborted) historyError.value = apiError(reason)
    } finally {
      loading.value = false
    }
  }

  const { answer, executionId, problem, streaming, run, stop } = useInterviewStream()
  const submitted = ref('')
  const checking = ref(false)
  const checkError = shallowRef<ApiError>()
  const busy = computed(() => streaming.value || checking.value)
  const notice = ref('')
  const confirmed = ref(false)
  const recoverable = ref('')
  const error = computed(() => checkError.value ?? problem.value)
  const stale = computed(() =>
    [
      'PROJECT_ARCHIVED',
      'PROJECT_SCENARIO_UNAVAILABLE',
      'PROJECT_NOT_FOUND',
      'WRONG_SESSION',
      'SESSION_PROJECT_MISMATCH',
      'SESSION_SCENARIO_MISMATCH',
    ].includes(error.value?.code ?? ''),
  )
  const canRetry = computed(
    () =>
      !last.value &&
      !stale.value &&
      !!problem.value &&
      !['FIRST_TURN_ALREADY_COMMITTED', 'SESSION_BUSY', 'INCOMPLETE_HISTORY'].includes(
        problem.value.code,
      ),
  )
  const ready = computed(
    () => !busy.value && !loading.value && !error.value && !historyError.value && complete.value,
  )

  function named(item: Conversation) {
    current.value = item
    sessionId.value = item.sessionId
    onChange(item.sessionId)
  }

  // done 也可能只是本地角色引导。只用数据库返回的完整问答更新历史和首轮保护。
  // 核对失败时保留问题与片段，后续操作只读，不重发聊天请求。
  async function verify() {
    if (busy.value || !submitted.value || signal.aborted) return
    checking.value = true
    checkError.value = undefined
    const previous = last.value
    try {
      const added = await listMessages(projectId, sessionId.value, previous, 100, signal)
      if (signal.aborted) return
      if (added.length === 100) {
        // 其他窗口长时间使用过同一会话，直接回到最新一页，避免停在中间。
        const recent = await getConversation(projectId, sessionId.value, signal)
        if (signal.aborted) return
        current.value = recent.conversation
        messages.value = recent.messages
        hasEarlier.value = recent.hasEarlier
        notice.value = '其他窗口已更新会话，已显示最近记录，请核对。'
        submitted.value = ''
      } else {
        messages.value = [...messages.value, ...added]
        const matched = containsExchange(
          added,
          submitted.value,
          problem.value ? undefined : answer.value,
        )
        confirmed.value = matched && complete.value
        if (confirmed.value) {
          notice.value = problem.value ? '已找回本轮问答' : '已保存'
          submitted.value = ''
        } else if (problem.value || !complete.value) {
          notice.value = '未找到本轮完整问答，请核对后再发送。'
          recoverable.value = submitted.value
          submitted.value = ''
        } else {
          notice.value = '本轮未写入历史，仅在本页临时显示。'
        }
      }
      problem.value = undefined
      onChange(sessionId.value)
    } catch (reason) {
      if (!signal.aborted) checkError.value = apiError(reason)
    } finally {
      checking.value = false
    }
  }

  async function send(question: string) {
    if ((!ready.value && !canRetry.value) || busy.value || !question.trim() || question.length > 4000)
      return
    sessionId.value ||= newSessionId()
    submitted.value = question.trim()
    notice.value = ''
    confirmed.value = false
    recoverable.value = ''
    checkError.value = undefined
    let bound = false
    const reply = await run(
      { projectId, scenarioId, sessionId: sessionId.value, message: submitted.value },
      last.value > 0,
      (headers) => {
        bound =
          headers.get('X-Session-Id') === sessionId.value &&
          headers.get('X-Project-Id') === String(projectId)
      },
    )
    if (signal.aborted) return
    if (reply) await verify()
    // 绑定发生在模型调用前。即使中途断流，也要能从列表和地址找回已绑定的首轮。
    if (!signal.aborted && bound && !session.sessionId && !current.value && error.value && !stale.value)
      onChange(sessionId.value)
  }

  if (sessionId.value) void load()
  return {
    sessionId,
    current,
    messages,
    hasEarlier,
    loading,
    historyError,
    complete,
    last,
    load,
    named,
    submitted,
    answer,
    executionId,
    streaming,
    checking,
    busy,
    ready,
    error,
    stale,
    canRetry,
    notice,
    confirmed,
    recoverable,
    send,
    stop,
    verify,
  }
}
