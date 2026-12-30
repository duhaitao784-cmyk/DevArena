import { computed, ref, shallowRef, watch } from 'vue'
import type { Project } from '../api/projects'
import { getRun, listRuns, type RunFilter } from '../api/acceptance'
import { runKey, type Report } from '../acceptance'
import { useResource } from './useResource'

function initial(): RunFilter {
  return { offset: 0, limit: 7 }
}
export function useRunHistory(
  props: { project: Project; runId?: unknown; cleanupOnly?: boolean },
  select: (id?: string) => void,
) {
  const filter = ref<RunFilter>({
    ...initial(),
    cleanupStatus: props.cleanupOnly ? 'REVIEW_REQUIRED' : undefined,
  })
  const delivered = shallowRef<Report>()
  const {
    data: rows,
    problem: historyError,
    reload: reloadList,
  } = useResource(
    () => (props.project.scenarioId === 'study-room' ? filter.value : undefined),
    (params, signal) => listRuns(props.project, params, signal),
  )
  watch(rows, (page) => {
    if (page && !page.length && filter.value.offset)
      filter.value = {
        ...filter.value,
        offset: Math.max(0, filter.value.offset - filter.value.limit + 1),
      }
  })
  const invalid = computed(() => props.runId !== undefined && !runKey(props.runId))
  const selected = computed(() =>
    runKey(props.runId) ? props.runId : invalid.value ? undefined : rows.value?.[0]?.runId,
  )
  const cached = computed(() =>
    delivered.value?.runId === selected.value ? delivered.value : undefined,
  )
  const {
    data: detail,
    problem: reportError,
    reload: retry,
  } = useResource(
    () => (cached.value ? undefined : selected.value),
    (id, signal) =>
      getRun(
        props.project,
        id,
        signal,
        rows.value?.find((row) => row.runId === id),
      ),
  )
  const report = computed(() => cached.value ?? detail.value)
  function search(next: RunFilter) {
    filter.value = next
    delivered.value = undefined
    select()
  }
  function show(result: Report) {
    // 新报告先展示验收响应，即使后续的历史列表读取失败也能下载。
    delivered.value = result
    filter.value = initial()
    select(result.runId)
  }
  function reloadHistory() {
    reloadList()
    // 刷新列表不能丢弃本轮已经收到的完整报告，离线时也可下载。
    if (!cached.value) retry()
  }
  return {
    filter,
    rows,
    historyError,
    selected,
    invalid,
    report,
    reportError,
    retry,
    search,
    show,
    reloadHistory,
  }
}
