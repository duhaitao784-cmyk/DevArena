import { computed, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { apiError, type ApiError } from '../api/http'
import { getMapping, saveMapping } from '../api/coverage'
import { orderedCases, sameCases, sameSelection, type CoverageEntry, type Mapping } from '../coverage'
import type { Suite } from '../acceptance'
import { useResource } from './useResource'

// 编辑期间保留读到的三个版本。出错后只读回查，不自动重放 PUT。
export function useCaseMapping(props: { projectId: number; entry: CoverageEntry; suite: Suite }) {
  const basis = shallowRef<Mapping>()
  const selected = ref<string[]>([])
  const saving = ref(false)
  const failure = shallowRef<ApiError>()
  const requested = ref(false)
  const {
    data: remote,
    pending,
    problem,
    reload,
  } = useResource(
    () => props.entry,
    (entry, signal) => getMapping(props.projectId, entry, props.suite, signal),
  )
  const ordered = computed(() => orderedCases(props.suite, selected.value))
  const dirty = computed(() => !!basis.value && !sameCases(basis.value.caseIds, ordered.value))
  const busy = computed(() => saving.value || (requested.value && pending.value))
  const latest = computed(() => (requested.value ? remote.value : undefined))
  const consistent = computed(
    () =>
      !!latest.value &&
      !!basis.value &&
      (latest.value.mappingVersion > basis.value.mappingVersion ||
        sameSelection(latest.value, basis.value)),
  )
  const matched = computed(
    () =>
      !!latest.value &&
      !!basis.value &&
      latest.value.mappingVersion === basis.value.mappingVersion + 1 &&
      sameCases(latest.value.caseIds, ordered.value),
  )
  const stale = computed(() => remote.value && !basis.value && !sameSelection(remote.value, props.entry))
  watch(remote, (value) => {
    if (value && !basis.value && !stale.value) {
      basis.value = value
      selected.value = [...value.caseIds]
    }
  })
  function lookup() {
    if (busy.value) return
    requested.value = !!failure.value
    reload()
  }
  function editLatest() {
    const current = latest.value
    if (busy.value || !current || !consistent.value || matched.value) return
    if (!basis.value || !sameSelection(current, basis.value)) selected.value = [...current.caseIds]
    basis.value = current
    requested.value = false
    failure.value = undefined
  }
  let active = true
  onBeforeUnmount(() => {
    active = false
  })
  async function save() {
    if (!basis.value || !dirty.value || busy.value || failure.value) return false
    saving.value = true
    try {
      await saveMapping(basis.value, props.suite, ordered.value)
      return active
    } catch (error) {
      if (active) failure.value = apiError(error)
      return false
    } finally {
      saving.value = false
    }
  }
  return {
    basis,
    selected,
    ordered,
    pending,
    problem,
    stale,
    failure,
    busy,
    dirty,
    latest,
    consistent,
    matched,
    lookup,
    editLatest,
    save,
  }
}
