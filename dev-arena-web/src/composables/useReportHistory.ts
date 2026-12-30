import { computed, ref, shallowRef } from 'vue'
import {
  getReportPage,
  getReviewReport,
  matchesSummary,
  type ReportQuery,
  type ReviewReceipt,
} from '../api/projectFeedback'
import { ApiError } from '../api/http'
import type { Project } from '../api/projects'
import { useResource } from './useResource'

type Page = Awaited<ReturnType<typeof getReportPage>>
const mismatch = () => new ApiError('INVALID_RESPONSE', '报告列表和快照不一致，请刷新历史后核对。')

export function useReportHistory(
  props: { project: Project; reportId?: string },
  select: (id?: string) => void,
) {
  const mode = ref<ReportQuery['mode']>()
  const status = ref<ReportQuery['status']>()
  const previous = shallowRef<{ after: string; ids: string[] }[]>([])
  const delivered = shallowRef<ReviewReceipt>()
  const list = useResource(
    () => ({
      projectId: props.project.id,
      mode: mode.value,
      status: status.value,
      previous: previous.value,
    }),
    async ({ previous, ...filter }, signal) => {
      const page = await getReportPage({ ...filter, after: previous.at(-1)?.after }, signal)
      const seen = new Set(previous.flatMap((p) => p.ids))
      if (page.reports.some((row) => seen.has(row.reportId))) throw mismatch()
      return page
    },
  )
  const activeId = computed(() => props.reportId ?? list.data.value?.reports[0]?.reportId)
  const row = computed(() => list.data.value?.reports.find((r) => r.reportId === activeId.value))
  // 直接打开历史编号时不等待列表。列表和详情单独加载，哪一份先返回都要核对。
  const detail = useResource(
    () => (activeId.value && delivered.value?.id !== activeId.value ? activeId.value : undefined),
    (id, signal) => getReviewReport(props.project, id, signal),
  )
  const current = computed(() => {
    const cached = delivered.value
    if (cached && cached.id === activeId.value) return { ...cached, createdAt: row.value?.createdAt }
    return detail.data.value?.id === activeId.value ? detail.data.value : undefined
  })
  const problem = computed(() => {
    const entry = row.value,
      report = current.value
    if (entry && report && !matchesSummary(entry, report)) return mismatch()
    return detail.problem.value
  })
  function first(id?: string) {
    previous.value = []
    select(id)
  }
  function filter(field: 'mode' | 'status', value: string) {
    if (field === 'mode') mode.value = value === 'LIVE' || value === 'DEMO' ? value : undefined
    else status.value = value === 'SCORED' || value === 'PARTIAL' ? value : undefined
    first()
  }
  function changePage(forward: boolean) {
    const page: Page | undefined = list.data.value
    if (list.pending.value) return
    if (forward) {
      if (!page?.nextAfter) return
      previous.value = [
        ...previous.value,
        { after: page.nextAfter, ids: page.reports.map((r) => r.reportId) },
      ]
    } else if (previous.value.length) previous.value = previous.value.slice(0, -1)
    else return
    select()
  }
  function accept(receipt: ReviewReceipt) {
    delivered.value = receipt
    mode.value = undefined
    status.value = undefined
    first(receipt.id)
  }
  function retryDetail() {
    delivered.value = undefined
    detail.reload()
  }
  function refresh(clear = false) {
    delivered.value = undefined
    if (clear) {
      mode.value = undefined
      status.value = undefined
      first()
    } else {
      list.reload()
      if (props.reportId) detail.reload()
    }
  }
  return {
    mode,
    status,
    previous,
    activeId,
    problem,
    current,
    filter,
    changePage,
    refresh,
    accept,
    page: list.data,
    pending: list.pending,
    listError: list.problem,
    retryList: list.reload,
    retryDetail,
  }
}
