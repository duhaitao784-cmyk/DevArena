import { ref, shallowRef, watch } from 'vue'
import { apiError, type ApiError } from '../api/http'

// 路由、筛选条件变化或组件卸载时，取消旧请求，防止迟到的结果混入当前页面。
export function useResource<K, T>(
  source: () => K | undefined,
  fetcher: (key: K, signal: AbortSignal) => Promise<T>,
) {
  const data = shallowRef<T>()
  const problem = shallowRef<ApiError>()
  const pending = ref(false)
  const counter = ref(0)
  function reload() {
    counter.value++
  }

  watch(
    [source, counter],
    async ([key], _, cleanup) => {
      data.value = undefined
      problem.value = undefined
      pending.value = key !== undefined
      if (key === undefined) return
      const controller = new AbortController()
      cleanup(() => controller.abort())
      const { signal } = controller
      try {
        const value = await fetcher(key, signal)
        if (!signal.aborted) data.value = value
      } catch (error) {
        if (!signal.aborted) problem.value = apiError(error)
      } finally {
        if (!signal.aborted) pending.value = false
      }
    },
    { immediate: true },
  )
  return { data, problem, pending, reload }
}
