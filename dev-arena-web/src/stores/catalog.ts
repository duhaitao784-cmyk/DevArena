import { computed, ref, shallowRef } from 'vue'
import { defineStore } from 'pinia'
import { listScenarios } from '../api'
import type { Scenario } from '../api/catalog'
import { apiError, type ApiError } from '../api/http'

export const useCatalog = defineStore('catalog', () => {
  const scenarios = shallowRef<Scenario[]>([])
  const checking = ref(false)
  const checkedAt = ref<number>()
  const problem = shallowRef<ApiError>()
  const online = computed(() => checkedAt.value !== undefined && !problem.value)
  let active: Promise<void> | undefined

  function refresh() {
    if (active) return active
    checking.value = true
    active = listScenarios()
      .then((items) => {
        scenarios.value = items
        problem.value = undefined
      })
      .catch((error: unknown) => {
        problem.value = apiError(error)
        scenarios.value = __PUBLIC_SCENARIOS__
      })
      .finally(() => {
        checkedAt.value = Date.now()
        checking.value = false
        active = undefined
      })
    return active
  }

  return { scenarios, checking, checkedAt, problem, online, refresh }
})
