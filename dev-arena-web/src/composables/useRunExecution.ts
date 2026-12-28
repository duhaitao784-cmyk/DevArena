import { computed, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ApiError, apiError } from '../api/http'

// 验收和演练都可能已经写入学员应用。只允许用户确认后发起一次，恢复时只读历史。
export function useRunExecution<T extends { runId: string }>(
  view: 'acceptance' | 'incidents',
  lookup: (copy: T, signal: AbortSignal) => Promise<T>,
  show: (report: T) => void,
  notify: () => void,
) {
  const confirming = ref(false),
    running = ref(false),
    checking = ref(false),
    seconds = ref(0)
  const launchError = shallowRef<ApiError>(),
    lookupError = shallowRef<ApiError>()
  const unconfirmed = shallowRef<T>()
  const unknown = computed(
    () => !!launchError.value && (!launchError.value.status || launchError.value.status >= 500),
  )
  const lookedUp = ref(false)
  const active = new AbortController()
  let timer: number | undefined
  function clearError() {
    launchError.value = undefined
    lookupError.value = undefined
    lookedUp.value = false
  }
  function openResult(report: T) {
    unconfirmed.value = undefined
    clearError()
    show(report)
  }
  async function verifyStorage() {
    const copy = unconfirmed.value
    if (!copy || checking.value) return
    checking.value = true
    lookupError.value = undefined
    try {
      const saved = await lookup(copy, active.signal)
      if (JSON.stringify(saved) !== JSON.stringify(copy))
        throw new ApiError('INVALID_RESPONSE', '历史报告与临时回执不一致，请保留下载文件并核对。')
      if (!active.signal.aborted) {
        checking.value = false
        openResult(saved)
        ElMessage.success('已找到本轮报告，清理回执一致')
      }
    } catch (e) {
      if (!active.signal.aborted) lookupError.value = apiError(e)
    } finally {
      checking.value = false
    }
  }
  async function execute(send: () => Promise<{ stored: boolean; report: T }>) {
    if (!confirming.value || running.value || unconfirmed.value || launchError.value) return
    running.value = true
    seconds.value = 0
    const began = Date.now()
    timer = window.setInterval(() => (seconds.value = Math.floor((Date.now() - began) / 1000)), 1000)
    try {
      const result = await send()
      if (active.signal.aborted) return
      running.value = false
      if (result.stored) openResult(result.report)
      else {
        lookupError.value = undefined
        unconfirmed.value = result.report
        notify()
      }
    } catch (e) {
      if (active.signal.aborted) return
      launchError.value = apiError(e)
      lookedUp.value = false
      notify()
    } finally {
      clearInterval(timer)
      running.value = false
      confirming.value = false
    }
  }

  // 离开页面不会终止后端的预约和清理。临时回执只放在页面内存中。
  const atRisk = computed(() => running.value || !!unconfirmed.value)
  function warn(e: BeforeUnloadEvent) {
    e.preventDefault()
    e.returnValue = true
  }
  watch(atRisk, (value) => {
    if (value) window.addEventListener('beforeunload', warn)
    else window.removeEventListener('beforeunload', warn)
  })
  function canDiscard() {
    const label = view === 'acceptance' ? '验收' : '演练'
    return (
      !atRisk.value ||
      window.confirm(
        unconfirmed.value
          ? '报告保存尚未确认，关闭后会丢失临时回执。请先下载报告。确定关闭吗？'
          : `离开后${label}可能仍在执行。请稍后回查${label}历史。确定离开吗？`,
      )
    )
  }
  onBeforeRouteLeave(canDiscard)
  onBeforeRouteUpdate((to, from) => (to.path === from.path && to.query.view === view) || canDiscard())
  onBeforeUnmount(() => {
    active.abort()
    clearInterval(timer)
    window.removeEventListener('beforeunload', warn)
  })
  return {
    confirming,
    running,
    checking,
    seconds,
    launchError,
    lookupError,
    unconfirmed,
    unknown,
    lookedUp,
    clearError,
    verifyStorage,
    execute,
    canDiscard,
  }
}
