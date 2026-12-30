import { computed, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ApiError, apiError } from '../api/http'

// 验收和演练可能已写入学员应用，真实评审可能已计费。确认后只提交一次，恢复时只读历史。
export function useRunExecution<T>(
  view: 'acceptance' | 'incidents' | 'review',
  lookup: (copy: T, signal: AbortSignal) => Promise<T>,
  show: (report: T) => void,
  notify?: () => void,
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
        ElMessage.success(view === 'review' ? '已确认评审报告保存成功' : '已找到本轮报告，清理回执一致')
      }
    } catch (e) {
      if (!active.signal.aborted) lookupError.value = apiError(e)
    } finally {
      checking.value = false
    }
  }
  async function execute(send: (signal: AbortSignal) => Promise<{ stored: boolean; report: T }>) {
    if (!confirming.value || running.value || unconfirmed.value || launchError.value) return
    running.value = true
    seconds.value = 0
    const began = Date.now()
    timer = window.setInterval(() => (seconds.value = Math.floor((Date.now() - began) / 1000)), 1000)
    try {
      const result = await send(active.signal)
      if (active.signal.aborted) return
      running.value = false
      if (result.stored) openResult(result.report)
      else {
        lookupError.value = undefined
        unconfirmed.value = result.report
        notify?.()
      }
    } catch (e) {
      if (active.signal.aborted) return
      launchError.value = apiError(e)
      lookedUp.value = false
      notify?.()
    } finally {
      clearInterval(timer)
      running.value = false
      confirming.value = false
    }
  }

  // 离开页面不会终止后端任务。临时回执只放在页面内存中。
  const atRisk = computed(() => running.value || !!unconfirmed.value || unknown.value)
  function warn(e: BeforeUnloadEvent) {
    e.preventDefault()
    e.returnValue = true
  }
  watch(atRisk, (value) => {
    if (value) window.addEventListener('beforeunload', warn)
    else window.removeEventListener('beforeunload', warn)
  })
  function canDiscard() {
    const label = { acceptance: '验收', incidents: '演练', review: '评审' }[view]
    if (unknown.value)
      return window.confirm(`本次${label}结果尚未确认。请先回查${label}历史，避免重复提交。确定离开吗？`)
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
  onBeforeRouteUpdate((to, from) => {
    if (to.path === from.path && to.query.view === view) {
      if (view !== 'review') return true
      if (to.query.feedback === '1') return !running.value && !unconfirmed.value
      if (unknown.value && to.query.timeline === '1' && to.query.type === 'AGENT_EXECUTION') return true
    }
    return canDiscard()
  })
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
