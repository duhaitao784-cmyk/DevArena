<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { ChevronLeft, ChevronRight, History, RefreshCw } from '@lucide/vue'
import type { Project } from '../api/projects'
import { getIncident, listIncidents, type Snapshot } from '../api/incidents'
import { runKey, runLabels, cleanupLabels, type RunStatus, type CleanupStatus } from '../acceptance'
import {
  incidentLabel,
  matchesSummary,
  type IncidentReport,
  type Topic,
  type IncidentFilter,
} from '../incidents'
import { localTime } from '../projects'
import { useResource } from '../composables/useResource'
import IncidentReportView from './IncidentReportView.vue'

const props = defineProps<{
  project: Project
  topics?: Topic[]
  snapshot?: Snapshot
  runId?: unknown
  delivered?: IncidentReport
  cleanupOnly?: boolean
  disabled: boolean
}>()
const emit = defineEmits<{
  select: [id?: string]
  acceptance: [id: string]
  review: [id: string]
  task: [id: string]
  loaded: []
}>()
const size = 6
const filter = ref<IncidentFilter>({
  offset: 0,
  limit: size + 1,
  cleanupStatus: props.cleanupOnly ? 'REVIEW_REQUIRED' : undefined,
})
const filtered = computed(
  () => !!(filter.value.incidentId || filter.value.status || filter.value.cleanupStatus),
)
const sheet = ref<HTMLElement>(),
  list = ref<HTMLElement>()
const {
  data: rows,
  problem: historyError,
  reload,
  pending,
} = useResource(
  () => filter.value,
  (params, signal) => listIncidents(props.project, params, signal),
)
watch(rows, (page) => {
  if (!page) return
  if (page.length === 0 && filter.value.offset)
    search({ offset: Math.max(0, filter.value.offset - size) })
  else if (!filtered.value && !filter.value.offset) emit('loaded')
})
const ids = computed(() => [
  ...new Set([
    ...(props.topics?.map((t) => t.id) ?? []),
    ...(rows.value?.map((row) => row.incidentId) ?? []),
    ...(filter.value.incidentId ? [filter.value.incidentId] : []),
  ]),
])
const invalid = computed(() => props.runId !== undefined && !runKey(props.runId))
const selected = computed(() =>
  runKey(props.runId) ? props.runId : invalid.value ? undefined : rows.value?.[0]?.runId,
)
const entry = computed(() => rows.value?.find((row) => row.runId === selected.value))
const cached = computed(() => (props.delivered?.runId === selected.value ? props.delivered : undefined))
const {
  data: detail,
  problem: reportError,
  reload: retry,
} = useResource(
  () => (cached.value ? undefined : selected.value),
  (id, signal) => getIncident(props.project, id, signal, entry.value),
)
const report = computed(() => cached.value ?? detail.value)
const mismatch = computed(
  () => entry.value && report.value && !matchesSummary(entry.value, report.value),
)
const stale = computed(() => {
  const current = props.snapshot?.check,
    run = report.value
  return (
    current &&
    run &&
    (current.integrationVersion !== run.baseline.integrationVersion ||
      current.catalogRevision !== run.catalogRevision ||
      current.latestRunId !== run.baseline.acceptanceRunId)
  )
})
function search(next: Partial<IncidentFilter>) {
  filter.value = { ...filter.value, offset: 0, ...next }
  emit('select')
}
function goTo(node?: HTMLElement) {
  node?.focus({ preventScroll: true })
  node?.scrollIntoView({ block: 'start' })
}
function choose(id: string) {
  emit('select', id)
  if (props.runId === id && matchMedia('(max-width:960px)').matches) goTo(sheet.value)
}
watch(
  () => props.runId,
  (id) => {
    if (matchMedia('(max-width:960px)').matches)
      nextTick(() => goTo(id === undefined ? list.value : sheet.value))
  },
)
function refresh() {
  reload()
  if (!cached.value) retry()
}
</script>
<template>
  <div class="incident-columns">
    <section
      class="panel past"
      :class="{ after: runId !== undefined }"
      aria-label="演练历史"
      ref="list"
      tabindex="-1"
    >
      <div class="ac-row bar">
        <h2><History :size="18" />演练历史</h2>
        <button
          class="icon-btn"
          aria-label="刷新演练历史"
          title="刷新演练历史"
          :disabled="pending"
          @click="refresh"
        >
          <RefreshCw :size="15" :class="{ spin: pending }" />
        </button>
      </div>
      <div class="filters small">
        <select
          aria-label="按演练题目筛选"
          :value="filter.incidentId ?? ''"
          @change="search({ incidentId: ($event.target as HTMLSelectElement).value || undefined })"
        >
          <option value="">全部题目</option>
          <option v-for="id in ids" :key="id" :value="id">
            {{ incidentLabel(id) }}{{ incidentLabel(id) !== id ? ' · ' + id : '' }}
          </option>
        </select>
        <select
          aria-label="按演练状态筛选"
          :value="filter.status ?? ''"
          @change="
            search({
              status: (($event.target as HTMLSelectElement).value || undefined) as RunStatus | undefined,
            })
          "
        >
          <option value="">全部状态</option>
          <option v-for="(label, key) in runLabels" :key="key" :value="key">{{ label }}</option>
        </select>
        <select
          aria-label="按清理状态筛选"
          :value="filter.cleanupStatus ?? ''"
          @change="
            search({
              cleanupStatus: (($event.target as HTMLSelectElement).value || undefined) as
                CleanupStatus | undefined,
            })
          "
        >
          <option value="">全部清理结果</option>
          <option v-for="(label, key) in cleanupLabels" :key="key" :value="key">{{ label }}</option>
        </select>
      </div>
      <button
        v-if="filtered"
        class="link-btn small reset"
        @click="search({ incidentId: undefined, status: undefined, cleanupStatus: undefined })"
      >
        重置筛选
      </button>
      <p v-if="historyError" class="ac-alert" role="alert">
        {{ historyError.message }} <button class="link-btn" @click="refresh">重读列表</button>
      </p>
      <p v-else-if="pending" role="status" class="page-message">正在读取演练历史…</p>
      <p v-else-if="!rows?.length" class="page-message">
        {{ filtered ? '没有符合筛选条件的演练。' : '项目还没有演练记录。' }}
      </p>
      <div v-else class="records" role="group" aria-label="选择演练报告">
        <button
          v-for="item in rows.slice(0, size)"
          :key="item.runId"
          :aria-pressed="item.runId === selected"
          :title="item.runId"
          @click="choose(item.runId)"
        >
          <span class="ac-row"
            ><strong>{{ incidentLabel(item.incidentId) }}</strong>
            <span class="ac-tag" :class="item.status">{{ runLabels[item.status] }}</span>
            <span class="ac-tag" :class="item.cleanupStatus">{{
              cleanupLabels[item.cleanupStatus]
            }}</span>
          </span>
          <span class="meta"
            ><time :datetime="item.startedAt">{{ localTime(item.startedAt) }}</time> · v{{
              item.integrationVersion
            }}
            · {{ item.runId.slice(0, 8) }}</span
          >
        </button>
      </div>
      <div v-if="rows && (filter.offset > 0 || rows.length > size)" class="ac-row pages small">
        <button
          class="icon-btn"
          :disabled="filter.offset === 0"
          aria-label="上一页演练"
          @click="search({ offset: filter.offset - size })"
        >
          <ChevronLeft :size="16" />
        </button>
        第 {{ filter.offset / size + 1 }} 页
        <button
          class="icon-btn"
          :disabled="rows.length <= size"
          aria-label="下一页演练"
          @click="search({ offset: filter.offset + size })"
        >
          <ChevronRight :size="16" />
        </button>
      </div>
    </section>
    <div ref="sheet" tabindex="-1" class="sheet">
      <div v-if="invalid || reportError || (mismatch && !cached)" class="ac-alert" role="alert">
        <p>
          {{
            invalid
              ? '演练编号无效，请从历史记录中选择。'
              : (reportError?.message ?? '演练报告与摘要不一致，请刷新历史。')
          }}
        </p>
        <div class="ac-row">
          <button v-if="reportError" class="link-btn" @click="retry">重新读取报告</button>
          <button v-if="runId !== undefined" class="link-btn" @click="emit('select')">
            返回演练列表
          </button>
        </div>
      </div>
      <template v-else-if="report">
        <p v-if="mismatch" class="ac-alert" role="alert">
          历史摘要与本次回执不一致，请保留下载文件。下方展示本次回执。
        </p>
        <p v-else-if="stale" class="ac-alert">
          这是历史快照，接入、目录或最近验收已变化。下方保留演练当时的结果。
        </p>
        <IncidentReportView
          :key="report.runId"
          :report="report"
          :disabled="disabled"
          :has-task="!!topics?.some((t) => t.id === report?.incidentId)"
          @acceptance="emit('acceptance', $event)"
          @review="emit('review', $event)"
          @task="emit('task', $event)"
        />
        <button class="link-btn back" @click="goTo(list)">回到演练历史</button>
      </template>
      <p v-else-if="pending || selected" class="panel page-message" role="status">正在读取演练报告…</p>
      <p v-else class="panel page-message">选择历史记录，查看触发情况、提交回执和清理结果。</p>
    </div>
  </div>
</template>
<style scoped>
.bar {
  justify-content: space-between;
}
.filters,
.records,
.sheet {
  display: grid;
  gap: 8px;
  grid-template-columns: minmax(0, 1fr);
}
.filters {
  grid-template-columns: repeat(2, minmax(0, 1fr));
  margin: 12px 0;
}
.filters select:first-child {
  grid-column: 1/-1;
}
.reset {
  margin-bottom: 9px;
}
.records button {
  display: grid;
  gap: 6px;
  border-radius: 10px;
  border: 1px solid var(--line);
  padding: 11px;
  text-align: left;
  min-width: 0;
  color: var(--ink);
}
.records button:hover {
  background: var(--hover);
}
.records button[aria-pressed='true'] {
  background: var(--primary-soft);
  border-color: var(--primary-text);
}
.records strong {
  margin-right: auto;
}
.meta {
  color: var(--muted);
  font-size: 12px;
}
.sheet,
.past {
  scroll-margin-top: calc(var(--bar) + 14px);
}
.pages {
  justify-content: space-between;
  margin-top: 10px;
}
.back {
  display: none;
}
@media (max-width: 960px) {
  .past.after {
    order: 2;
  }
  .back {
    display: inline-flex;
    justify-self: center;
  }
}
</style>
