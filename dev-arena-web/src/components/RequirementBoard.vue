<script setup lang="ts">
import { downloadMarkdown } from '../download'
import { computed, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import {
  ChevronLeft,
  ChevronRight,
  Download,
  FileSearch,
  Files,
  LoaderCircle,
  RefreshCw,
} from '@lucide/vue'
import { ElMessage } from 'element-plus'
import { apiError, type ApiError } from '../api/http'
import { confirmedDocument, listRequirements, requirementSummary } from '../api/requirements'
import { useResource } from '../composables/useResource'
import {
  kindLabels,
  requirementCode,
  statusLabels,
  type RequirementStatus,
  type Requirement,
} from '../requirements'
import RequirementAnalyst from './RequirementAnalyst.vue'
import RequirementDetail from './RequirementDetail.vue'
import RequirementState from './RequirementState.vue'
import type { ChangeTarget } from '../changes'

const props = defineProps<{
  projectId: number
  sessionId?: string
  writable: boolean
  followUp: string
  hasDraft: boolean
  focusId?: number
  initialStatus?: RequirementStatus
  supportsCoverage: boolean
}>()
const emit = defineEmits<{
  busy: [value: boolean]
  interview: [sessionId?: string]
  refresh: []
  suggest: []
  changes: [target: ChangeTarget]
  coverage: [id: number]
  focusRequirement: [id?: number]
}>()
const size = 8
const offset = ref(0)
const filter = ref(props.initialStatus)
const selected = ref<number>()
const extracting = ref(false)
const downloading = ref(false)
const exportError = shallowRef<ApiError>()
const detail = ref<HTMLElement>()
const list = ref<HTMLElement>()
const {
  data: summary,
  problem: summaryError,
  reload: refreshSummary,
  pending: checking,
} = useResource(
  () => ({ id: props.projectId, sessionId: props.sessionId }),
  (key, signal) => requirementSummary(key.id, key.sessionId, signal),
)
const {
  data: items,
  problem: loadError,
  reload: refreshList,
  pending: loading,
} = useResource(
  () => ({ id: props.projectId, status: filter.value, offset: offset.value }),
  (key, signal) => listRequirements(key.id, key.status, key.offset, size + 1, signal),
)
const filters = computed(() => {
  const counts = summary.value?.counts
  return [
    {
      status: undefined,
      name: '全部',
      count: counts && counts.CONFIRMED + counts.DRAFT + counts.REJECTED,
    },
    ...(Object.keys(statusLabels) as RequirementStatus[]).map((status) => ({
      status,
      name: statusLabels[status],
      count: counts?.[status],
    })),
  ]
})
const rows = computed(() => items.value?.slice(0, size) ?? [])
// 从申请链接返回时，原需求可能在清单的其他分页。详情按指定编号单独查询。
const current = computed(() => {
  if (!items.value) return
  if (props.focusId)
    return (
      rows.value.find((row) => row.id === props.focusId) ?? {
        projectId: props.projectId,
        id: props.focusId,
      }
    )
  return rows.value.find((row) => row.id === selected.value) ?? rows.value[0]
})
function unpin() {
  if (props.focusId || props.initialStatus) emit('focusRequirement')
}
const suggest = computed(() => {
  const session = summary.value?.session
  return (
    props.writable &&
    !filter.value &&
    session &&
    session.latestSequence > 0 &&
    session.latestSequence % 2 === 0 &&
    session.latestSequence === session.extractedThrough
  )
})
watch(items, (results) => {
  if (results && !results.length && offset.value) offset.value = Math.max(0, offset.value - size)
})
let active = true
onBeforeUnmount(() => {
  active = false
})
function setBusy(value: boolean) {
  extracting.value = value
  emit('busy', value)
}
function reload() {
  exportError.value = undefined
  refreshSummary()
  refreshList()
}
function changeFilter(status?: RequirementStatus) {
  unpin()
  if (filter.value === status) return
  selected.value = undefined
  filter.value = status
  offset.value = 0
}
function pageBy(direction: number) {
  unpin()
  selected.value = undefined
  offset.value += size * direction
  if (list.value) list.value.scrollTop = 0
}
function select(id: number) {
  emit('focusRequirement', id)
  selected.value = id
  if (window.matchMedia('(max-width: 960px)').matches) {
    detail.value?.focus({ preventScroll: true })
    detail.value?.scrollIntoView({ block: 'start' })
  }
}
function extracted(id?: number) {
  if (id) {
    changeFilter('DRAFT')
    selected.value = id
    offset.value = 0
  }
  reload()
}
function saved(row: Requirement) {
  selected.value = row.id
  // 多条草稿可连续审核。最后一条离开筛选范围时，回到全部并保留它的新版详情。
  if (filter.value && filter.value !== row.status) {
    if (!offset.value && rows.value.length === 1 && rows.value[0]?.id === row.id) {
      filter.value = undefined
      emit('focusRequirement', row.id)
    } else unpin()
  }
  ElMessage.success(
    '已保存 ' + requirementCode(row.id) + ' · ' + statusLabels[row.status] + ' · v' + row.version,
  )
  reload()
}
async function download() {
  if (downloading.value || !summary.value?.counts.CONFIRMED) return
  downloading.value = true
  exportError.value = undefined
  try {
    const markdown = await confirmedDocument(props.projectId)
    if (!active) return
    downloadMarkdown(`project-${props.projectId}-requirements.md`, markdown)
  } catch (e) {
    if (active) exportError.value = apiError(e)
  } finally {
    downloading.value = false
  }
}
</script>
<template>
  <div class="requirements">
    <RequirementAnalyst
      :project-id="projectId"
      :summary="summary"
      :problem="summaryError"
      :writable="writable"
      @busy="setBusy"
      @extracted="extracted"
      @reload="reload"
      @refresh="$emit('refresh')"
      @interview="$emit('interview')"
    />
    <div class="columns">
      <section class="panel queue" aria-label="项目需求清单">
        <header>
          <h2>项目需求</h2>
          <button
            class="icon-btn"
            aria-label="刷新需求"
            title="刷新需求"
            :disabled="extracting || loading || checking"
            @click="reload"
          >
            <RefreshCw :size="16" :class="{ spin: loading || checking }" />
          </button>
          <button
            class="link-btn download"
            :disabled="downloading || !summary?.counts.CONFIRMED"
            title="下载本项目全部已确认需求的 Markdown 文档"
            @click="download"
          >
            <LoaderCircle v-if="downloading" class="spin" :size="15" /><Download
              v-else
              :size="15"
            />导出已确认
          </button>
        </header>
        <p v-if="exportError" class="page-message warning-text" role="alert">
          {{ exportError.message }}
        </p>
        <div class="filters" role="group" aria-label="按需求状态筛选">
          <button
            v-for="tab in filters"
            :key="tab.name"
            :aria-pressed="tab.status === filter"
            @click="changeFilter(tab.status)"
          >
            {{ tab.name }} <span v-if="tab.count !== undefined">{{ tab.count }}</span>
          </button>
        </div>
        <div v-if="loading" class="page-message" role="status">正在读取需求…</div>
        <div v-else-if="loadError" class="page-message" role="alert">
          <p>{{ loadError.message }}</p>
          <button class="link-btn" @click="reload">重新读取清单</button>
        </div>
        <div v-else-if="!rows.length" class="page-message empty">
          <Files :size="28" />
          <p>{{ filter ? '暂无' + statusLabels[filter] + '需求' : '项目还没有需求' }}</p>
          <button v-if="filter" class="link-btn" @click="changeFilter()">查看全部需求</button>
        </div>
        <div v-else ref="list" class="items" role="group" aria-label="需求列表">
          <button
            v-for="row in rows"
            :key="row.id"
            :aria-pressed="current?.id === row.id"
            @click="select(row.id)"
          >
            <span class="metadata"
              ><span class="code">{{ requirementCode(row.id) }}</span>
              <span>{{ kindLabels[row.kind] }}</span>
              <RequirementState :status="row.status" />
            </span>
            <strong>{{ row.title }}</strong>
          </button>
        </div>
        <div v-if="items && (offset || items.length > size)" class="pager">
          <button class="icon-btn" :disabled="!offset" aria-label="上一页需求" @click="pageBy(-1)">
            <ChevronLeft :size="16" />
          </button>
          第 {{ offset / size + 1 }} 页
          <button
            class="icon-btn"
            :disabled="items.length <= size"
            aria-label="下一页需求"
            @click="pageBy(1)"
          >
            <ChevronRight :size="16" />
          </button>
        </div>
      </section>
      <div ref="detail" class="panel detail" tabindex="-1">
        <RequirementDetail
          v-if="current"
          :key="current.id"
          :row="current"
          :supports-coverage="supportsCoverage"
          @coverage="$emit('coverage', $event)"
          :writable="writable"
          :busy="extracting"
          @interview="$emit('interview', $event)"
          @saved="saved"
          @changes="$emit('changes', $event)"
          @reload="reload"
          @refresh="$emit('refresh')"
        />
        <div v-else-if="!loading && !loadError" class="empty page-message">
          <FileSearch :size="32" />
          <h2>
            {{ filter ? '当前筛选下没有需求' : suggest ? '已分析，暂无明确需求' : '等待第一条需求' }}
          </h2>
          <p v-if="filter">切换状态，查看项目中其他需求的原话与审核记录。</p>
          <template v-else-if="suggest">
            <p>遇到「还没定」这样的答复，可以继续追问具体规则。</p>
            <p class="suggestion">试着问「{{ followUp }}」</p>
            <p v-if="hasDraft">访谈中有未发送的问题，点击「继续访谈」可查看。</p>
            <button v-else class="btn" @click="$emit('suggest')">将示例填入访谈</button>
          </template>
          <p v-else-if="writable">
            先和甲方聊清业务规则，再点击「提取需求」。<br />分析员会生成草稿，等你核对原话后确认。
          </p>
          <p v-else>当前项目为只读状态。</p>
        </div>
      </div>
    </div>
  </div>
</template>
<style scoped>
.requirements,
.columns {
  display: grid;
  gap: 16px;
  grid-template-columns: minmax(0, 1fr);
}
.columns {
  grid-template-columns: minmax(340px, 36%) minmax(0, 1fr);
  align-items: start;
}
.queue {
  padding: 15px 16px 16px;
}
header,
.filters,
.metadata,
.pager {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
header {
  margin: 0 3px 9px;
  gap: 3px;
}
h2 {
  font-size: 17px;
  color: var(--ink);
}
.download {
  margin-left: auto;
  font-size: 13px;
  padding: 6px 0;
}
.filters {
  border-bottom: 1px solid var(--line);
  gap: 0;
  justify-content: space-between;
}
.filters button {
  padding: 8px 4px 12px;
  color: var(--muted);
  font-size: 13px;
  border-bottom: 2px solid transparent;
  margin-bottom: -1px;
}
.filters span {
  font-variant-numeric: tabular-nums;
  font-size: 12px;
}
.filters button[aria-pressed='true'] {
  font-weight: 600;
  color: var(--primary-text);
  border-color: currentColor;
}
.filters button:hover {
  color: var(--primary-text);
}
.items {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 4px;
  padding: 5px;
  margin: 7px -5px -5px;
  max-height: clamp(352px, calc(100dvh - 480px), 686px);
  overflow: auto;
  scrollbar-width: thin;
}
.items button {
  display: block;
  text-align: left;
  padding: 12px 13px;
  border-radius: 11px;
  border: 1px solid transparent;
  overflow-wrap: anywhere;
}
.items button:hover {
  background: var(--hover);
}
.items button[aria-pressed='true'] {
  background: var(--primary-soft);
  color: var(--primary-text);
  border-color: color-mix(in srgb, var(--primary-text) 30%, var(--surface));
}
.metadata {
  font-size: 12px;
  color: var(--muted);
  gap: 7px 10px;
}
.metadata .code {
  font-variant-numeric: tabular-nums;
  font-weight: 600;
}
[aria-pressed='true'] .code {
  color: var(--primary-text);
}
.metadata .state {
  margin-left: auto;
}
strong {
  margin-top: 6px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  line-height: 1.6;
  font-size: 15px;
  font-weight: 600;
}
.pager {
  justify-content: center;
  border-top: 1px solid var(--line);
  margin-top: 15px;
  padding-top: 9px;
  color: var(--muted);
  font-size: 13px;
}
.empty {
  display: grid;
  place-items: center;
  align-content: center;
  gap: 9px;
  min-height: 238px;
}
.empty svg {
  color: var(--primary-text);
  margin-bottom: 3px;
}
.suggestion {
  color: var(--ink);
  font-weight: 550;
  margin-bottom: 5px;
}
.detail {
  min-width: 0;
  scroll-margin-top: calc(var(--bar) + 10px);
}
.detail:focus {
  outline: none;
}
.detail .empty {
  min-height: 346px;
}
@media (max-width: 960px) {
  .columns {
    grid-template-columns: minmax(0, 1fr);
  }
  .items {
    max-height: 257px;
  }
  .detail .empty,
  .empty {
    min-height: 160px;
  }
}
@media (max-width: 720px) {
  .requirements,
  .columns {
    gap: 12px;
  }
  .queue {
    padding: 12px;
  }
  .filters button {
    font-size: 12px;
    padding: 6px 2px 10px;
  }
  .metadata {
    gap: 6px;
  }
  .items button {
    padding: 10px;
  }
  header {
    margin-inline: 0;
  }
}
</style>
