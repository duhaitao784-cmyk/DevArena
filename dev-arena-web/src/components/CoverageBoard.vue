<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { ArrowRight, ChevronRight, Link2, ListChecks, Search, X } from '@lucide/vue'
import { getCoverage } from '../api/coverage'
import { getSuite } from '../api/acceptance'
import type { Project } from '../api/projects'
import { runKey } from '../acceptance'
import { coverageLabels, matchesCases, type CoverageStatus, type CoverageTarget } from '../coverage'
import { requirementCode, kindLabels } from '../requirements'
import { useResource } from '../composables/useResource'
import CoverageSummary from './CoverageSummary.vue'
import CoverageDetail from './CoverageDetail.vue'
import '../styles/acceptance.css'

const props = defineProps<{
  project: Project
  writable: boolean
  runId?: unknown
  requirementId?: number
  initialStatus?: CoverageStatus
}>()
const emit = defineEmits<{
  target: [target: CoverageTarget]
  requirement: [id?: number]
  acceptance: [id?: string]
  busy: [value: boolean]
  refresh: []
}>()
const study = computed(() => props.project.scenarioId === 'study-room')
const historical = computed(() => props.runId !== undefined)
const invalid = computed(() => historical.value && !runKey(props.runId))
const scope = computed(() => (runKey(props.runId) ? props.runId : undefined))
const {
  data: report,
  problem,
  reload,
} = useResource(
  () =>
    study.value && !invalid.value ? { projectId: props.project.id, runId: scope.value } : undefined,
  (key, signal) => getCoverage(key.projectId, key.runId, signal),
)
const {
  data: suite,
  problem: suiteError,
  reload: retrySuite,
} = useResource(
  () => (!historical.value && report.value?.total ? report.value.suiteVersion : undefined),
  (_, signal) => getSuite(props.project.id, signal),
)
const incompatible = computed(
  () =>
    suite.value &&
    report.value &&
    (suite.value.suiteVersion !== report.value.suiteVersion ||
      report.value.requirements.some((row) => !matchesCases(suite.value!, row.caseIds))),
)
const filter = ref(props.initialStatus)
const query = ref('')
const panel = ref<HTMLElement>()
const list = ref<HTMLElement>()
const entries = ref<HTMLElement>()
const filtered = computed(() => {
  const q = query.value.trim().toLowerCase()
  return (
    report.value?.requirements.filter(
      (row) =>
        (!filter.value || row.status === filter.value) &&
        (!q ||
          [row.title, requirementCode(row.requirementId), String(row.requirementId)].some((t) =>
            t.toLowerCase().includes(q),
          )),
    ) ?? []
  )
})
const missing = computed(
  () =>
    props.requirementId !== undefined &&
    !report.value?.requirements.some((row) => row.requirementId === props.requirementId),
)
const current = computed(() =>
  missing.value
    ? undefined
    : (filtered.value.find((row) => row.requirementId === props.requirementId) ?? filtered.value[0]),
)

function reset() {
  query.value = ''
  filter.value = undefined
}
watch(() => props.runId, reset)
// 从需求详情或历史链接返回时，只在列表内部滚动到所选项。
watch(
  current,
  () => {
    const container = entries.value
    const selected = container?.querySelector('[aria-pressed="true"]')
    if (!container || !selected) return
    const bounds = container.getBoundingClientRect()
    const row = selected.getBoundingClientRect()
    if (row.top < bounds.top) container.scrollTop += row.top - bounds.top
    else if (row.bottom > bounds.bottom) container.scrollTop += row.bottom - bounds.bottom
  },
  { flush: 'post' },
)
function changeScope(id?: string) {
  const focusId =
    props.requirementId ?? (filter.value || query.value ? current.value?.requirementId : undefined)
  emit('target', { runId: id, requirementId: focusId })
  window.scrollTo(0, 0)
}
function focus(el?: HTMLElement) {
  el?.focus({ preventScroll: true })
  el?.scrollIntoView({ block: 'start' })
}
function choose(id?: number) {
  emit('target', { requirementId: id, runId: scope.value })
  if (id && matchMedia('(max-width: 900px)').matches) nextTick(() => focus(panel.value))
}
function selectFilter(status?: CoverageStatus) {
  filter.value = status
  if (props.requirementId !== undefined || props.initialStatus) choose()
}
function search() {
  if (props.requirementId !== undefined) choose()
}
function refresh() {
  reload()
  if (suiteError.value || incompatible.value) retrySuite()
}
function afterSave(id: number) {
  reset()
  emit('target', { requirementId: id })
  refresh()
}
</script>

<template>
  <div class="acceptance coverage">
    <div v-if="!study" class="panel page-message">
      当前仅自习室预约系统提供需求覆盖。
      <button class="link-btn" @click="emit('requirement')">查看需求管理</button>
    </div>
    <div v-else-if="invalid || problem" class="panel page-message" role="alert">
      <p v-if="invalid">验收编号无效，请在验收历史中选择已保存的报告。</p>
      <p v-else-if="problem?.code === 'ACCEPTANCE_COVERAGE_UNAVAILABLE'">
        这次验收未保存需求快照。仍可查看当时的原始报告。
      </p>
      <p v-else>{{ problem?.message }}</p>
      <div class="ac-row recovery">
        <button v-if="historical" class="link-btn" @click="changeScope()">返回当前覆盖</button>
        <button v-if="scope" class="link-btn" @click="emit('acceptance', scope)">查看原始报告</button>
        <button v-if="problem" class="link-btn" @click="refresh">重新读取覆盖</button>
      </div>
    </div>
    <p v-else-if="!report" class="panel page-message" role="status">正在核对已确认需求和用例证据…</p>
    <template v-else>
      <CoverageSummary
        :report="report"
        :historical="historical"
        :writable="writable"
        :filter="filter"
        @filter="selectFilter"
        @reload="refresh"
        @scope="changeScope"
        @report="emit('acceptance', $event)"
      />
      <div v-if="suiteError || incompatible" class="ac-alert" role="alert">
        {{ incompatible ? '当前套件和覆盖记录不一致。' : '未能读取验收用例。' }}暂时无法编辑关联。
        <button class="link-btn" @click="refresh">重新核对</button>
      </div>
      <div v-if="missing" class="ac-alert" role="alert">
        {{ historical ? '本轮快照没有记录该需求。' : '当前已确认需求中没有这条记录。' }}
        <button class="link-btn" @click="choose()">查看全部需求</button>
      </div>
      <div v-if="!report.total" class="panel page-message empty">
        <ListChecks :size="30" />
        <h2>{{ historical ? '验收开始时没有已确认需求' : '还没有已确认需求' }}</h2>
        <p>覆盖率只统计已确认的需求，包含可协商偏好。草稿和已驳回的需求不计入。</p>
        <button v-if="!historical" class="btn" @click="emit('requirement')">
          前往需求管理<ArrowRight :size="15" />
        </button>
      </div>
      <div v-else class="coverage-main">
        <section ref="list" tabindex="-1" class="panel requirements" aria-label="已确认需求">
          <header class="ac-row">
            <h2><ListChecks :size="18" />已确认需求</h2>
            <span class="muted small">{{ filtered.length }} / {{ report.total }}</span>
          </header>
          <div class="search">
            <Search :size="16" /><input
              type="search"
              aria-label="搜索已确认需求"
              placeholder="搜索需求标题或编号"
              v-model="query"
              @input="search"
            />
          </div>
          <button
            v-if="filter"
            class="ac-tag active-filter"
            @click="selectFilter()"
            :aria-label="'取消筛选' + coverageLabels[filter]"
          >
            {{ coverageLabels[filter] }} <X :size="14" />
          </button>
          <div ref="entries" class="entries">
            <button
              v-for="row in filtered"
              :key="row.requirementId"
              class="entry"
              :aria-pressed="row.requirementId === current?.requirementId"
              @click="choose(row.requirementId)"
            >
              <span class="ac-row">
                <span>{{ requirementCode(row.requirementId) }} · v{{ row.requirementVersion }}</span>
                <span class="ac-tag" :class="row.status">{{ coverageLabels[row.status] }}</span>
              </span>
              <strong>{{ row.title }}</strong>
              <span class="ac-row">
                {{ kindLabels[row.kind] }}
                <span class="linked"><Link2 :size="14" />{{ row.caseIds.length }} 项用例</span>
              </span>
            </button>
          </div>
        </section>
        <div class="panel detail" ref="panel" tabindex="-1">
          <button class="link-btn to-list" @click="focus(list)">
            返回需求列表<ChevronRight :size="15" />
          </button>
          <CoverageDetail
            v-if="current"
            :key="current.requirementId"
            :entry="current"
            :project-id="project.id"
            :historical="historical"
            :writable="writable && !historical"
            :suite="incompatible ? undefined : suite"
            @requirement="emit('requirement', current.requirementId)"
            @busy="emit('busy', $event)"
            @saved="afterSave"
            @reload="refresh"
            @refresh="emit('refresh')"
          />
          <div v-else class="page-message">
            <p v-if="missing">请重新选择一条需求。</p>
            <template v-else
              >没有符合条件的需求。<button class="link-btn" @click="reset">清除筛选</button></template
            >
          </div>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.coverage,
.requirements,
.entries,
.entry {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
}
.coverage {
  gap: 16px;
}
.coverage-main {
  display: grid;
  grid-template-columns: minmax(280px, 31%) minmax(0, 1fr);
  gap: 16px;
  align-items: start;
}
.recovery,
.empty {
  justify-content: center;
}
.empty {
  display: grid;
  justify-items: center;
  gap: 12px;
  font-size: 14px;
}
.empty > svg {
  color: var(--primary-text);
  margin-top: 16px;
}
.empty .btn {
  margin-bottom: 16px;
}
.detail,
.requirements {
  scroll-margin-top: calc(var(--bar) + 12px);
}
.requirements {
  gap: 12px;
}
.requirements header,
.entry .ac-row {
  justify-content: space-between;
}
.search {
  display: flex;
  position: relative;
  align-items: center;
}
.search svg {
  position: absolute;
  left: 11px;
  color: var(--muted);
  pointer-events: none;
}
.search input {
  padding: 7px 10px 7px 34px;
  width: 100%;
  font-size: 13px;
}
.coverage .active-filter,
.coverage :deep(.ac-tag.NOT_RUN) {
  color: var(--primary-text);
  background: var(--primary-soft);
}
.active-filter {
  justify-self: start;
}
.entries {
  gap: 4px;
  max-height: clamp(305px, 54vh, 650px);
  overflow: auto;
  margin-inline: -6px;
  padding: 4px;
  align-content: start;
}
.entry {
  gap: 4px;
  padding: 11px 13px;
  text-align: left;
  align-content: start;
  border: 1px solid transparent;
  border-radius: 11px;
  color: var(--muted);
  font-size: 12px;
}
.entry strong {
  font-size: 14px;
  line-height: 1.6;
  color: var(--ink);
}
.entry:hover {
  background: var(--hover);
}
.entry[aria-pressed='true'] {
  border-color: var(--primary);
  background: var(--primary-soft);
}
.entry[aria-pressed='true'] strong,
.entry[aria-pressed='true'] .linked {
  color: var(--primary-text);
}
.linked {
  display: flex;
  align-items: center;
  gap: 5px;
}
.to-list {
  display: none;
}
@media (max-width: 900px) {
  .coverage-main {
    grid-template-columns: minmax(0, 1fr);
    gap: 12px;
  }
  .entries {
    max-height: 248px;
  }
  .to-list {
    display: inline-flex;
    margin-bottom: 10px;
    font-size: 13px;
  }
  .coverage {
    gap: 12px;
  }
}
</style>
