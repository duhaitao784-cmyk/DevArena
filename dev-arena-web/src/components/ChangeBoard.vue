<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ChevronLeft, ChevronRight, GitPullRequest, ListChecks, RefreshCw, X } from '@lucide/vue'
import { ElMessage } from 'element-plus'
import { useResource } from '../composables/useResource'
import { listChanges } from '../api/changes'
import {
  requestCode,
  requestStates,
  type ChangeRequest,
  type ChangeTarget,
  type RequestStatus,
} from '../changes'
import { requirementCode } from '../requirements'
import { localTime } from '../projects'
import ChangeDetail from './ChangeDetail.vue'
import ChangeState from './ChangeState.vue'

const props = defineProps<{
  projectId: number
  writable: boolean
  supportsCoverage: boolean
  requirementId?: number
  requestId?: number
  initialStatus?: RequestStatus
}>()
const emit = defineEmits<{
  letter: [id: number]
  changed: []
  target: [target: ChangeTarget]
  requirement: [id?: number]
  coverage: [id: number]
  interview: [id: string]
  refresh: []
}>()
const size = 8
const offset = ref(0)
const filter = ref(props.initialStatus)
const detail = ref<HTMLElement>()
const revision = ref(0)
const {
  data: items,
  pending,
  problem,
  reload,
} = useResource(
  () => ({
    projectId: props.projectId,
    requirementId: props.requirementId,
    status: filter.value,
    offset: offset.value,
    limit: size + 1,
  }),
  listChanges,
)
const rows = computed(() => items.value?.slice(0, size) ?? [])
const activeId = computed(() => props.requestId ?? rows.value[0]?.id)
watch(items, (page) => {
  if (page && !page.length && offset.value) offset.value = Math.max(0, offset.value - size)
})
function refresh() {
  revision.value++
  reload()
}
function select(id?: number) {
  emit('target', { requirementId: props.requirementId, requestId: id })
  if (id && window.matchMedia('(max-width:960px)').matches) {
    detail.value?.focus({ preventScroll: true })
    detail.value?.scrollIntoView({ block: 'start' })
  }
}
function changeFilter(status?: RequestStatus) {
  filter.value = status
  offset.value = 0
  select()
}
function page(direction: number) {
  offset.value += direction * size
  select()
}
function saved(row: ChangeRequest) {
  if (row.bookingWindowChange) emit('changed')
  ElMessage.success(
    row.status === 'APPROVED'
      ? requestCode(row.id) + ' 已批准，v' + row.appliedVersion + ' 已生效'
      : requestCode(row.id) + ' 已驳回，需求版本保持不变',
  )
  filter.value = undefined
  offset.value = 0
  select(row.id)
  refresh()
}
function trace(target: ChangeTarget) {
  filter.value = undefined
  offset.value = 0
  revision.value++
  emit('target', target)
}
</script>
<template>
  <div class="changes">
    <section class="panel queue" aria-label="项目变更申请">
      <header>
        <h2>变更申请</h2>
        <button
          class="icon-btn"
          title="刷新申请"
          aria-label="刷新申请"
          :disabled="pending"
          @click="refresh"
        >
          <RefreshCw :class="{ spin: pending }" :size="16" />
        </button>
        <button class="link-btn" @click="$emit('requirement', requirementId)">
          <ListChecks :size="16" />{{ requirementId ? '查看需求' : '前往需求管理' }}
        </button>
      </header>
      <button
        v-if="requirementId"
        class="scope"
        title="清除需求筛选"
        :aria-label="'仅看 ' + requirementCode(requirementId) + '，清除需求筛选'"
        @click="$emit('target', {})"
      >
        仅看 {{ requirementCode(requirementId) }}<X :size="14" />
      </button>
      <div class="filters" role="group" aria-label="按申请状态筛选">
        <button :aria-pressed="!filter" @click="changeFilter()">全部</button>
        <button
          v-for="(label, status) in requestStates"
          :key="status"
          :aria-pressed="filter === status"
          @click="changeFilter(status)"
        >
          {{ label }}
        </button>
      </div>
      <p v-if="pending" class="page-message" role="status">正在读取申请…</p>
      <div v-else-if="problem" class="page-message" role="alert">
        {{ problem.message }} <button class="link-btn" @click="refresh">重新读取申请</button>
      </div>
      <div v-else-if="!rows.length" class="page-message empty">
        <GitPullRequest :size="25" />
        <p>{{ filter ? '暂无' + requestStates[filter] + '的申请' : '还没有变更申请' }}</p>
        <button v-if="filter" class="link-btn" @click="changeFilter()">查看所有状态</button>
      </div>
      <div v-else class="entries" role="group" aria-label="申请列表">
        <button
          v-for="item in rows"
          :key="item.id"
          :aria-pressed="activeId === item.id"
          @click="select(item.id)"
        >
          <span class="line"
            ><b>{{ requestCode(item.id) }}</b
            ><span>{{ requirementCode(item.requirementId) }}</span
            ><ChangeState :status="item.status"
          /></span>
          <strong>{{ item.proposed.title }}</strong>
          <span v-if="item.bookingWindowChange" class="rule"
            >预约上限 · {{ item.bookingWindowChange.fromDays }} 天 →
            {{ item.bookingWindowChange.toDays }} 天</span
          >
          <span class="reason">{{ item.reason }}</span>
          <span class="date"
            >基于 v{{ item.baseVersion }} ·
            <time :datetime="item.createdAt">{{ localTime(item.createdAt) }}</time></span
          >
        </button>
      </div>
      <div v-if="items && (offset || items.length > size)" class="pages">
        <button class="icon-btn" :disabled="!offset" aria-label="上一页申请" @click="page(-1)">
          <ChevronLeft :size="16" />
        </button>
        第 {{ offset / size + 1 }} 页
        <button
          class="icon-btn"
          :disabled="items.length <= size"
          aria-label="下一页申请"
          @click="page(1)"
        >
          <ChevronRight :size="16" />
        </button>
      </div>
    </section>
    <section ref="detail" class="panel detail" aria-label="申请详情" tabindex="-1">
      <ChangeDetail
        v-if="activeId"
        :key="activeId + '-' + revision"
        :id="activeId"
        :project-id="projectId"
        :supports-coverage="supportsCoverage"
        :requirement-id="requirementId"
        :writable="writable"
        @interview="$emit('interview', $event)"
        @letter="$emit('letter', $event)"
        @requirement="$emit('requirement', $event)"
        @coverage="$emit('coverage', $event)"
        @trace="trace"
        @saved="saved"
        @reload="refresh"
        @refresh="$emit('refresh')"
        @clear="select()"
      />
      <div v-else-if="!problem && !pending" class="empty page-message">
        <GitPullRequest :size="32" />
        <h2>{{ filter ? '没有符合筛选条件的申请' : '从一条已确认的需求开始' }}</h2>
        <p v-if="filter">可切换状态查看其他申请的处理结果。</p>
        <p v-else-if="writable">
          在需求管理中选择已确认的需求，点击「申请变更」。<br />记录新方案、原因和影响，审核通过后新版本才会生效。
        </p>
        <p v-else>当前项目仅可查看。</p>
        <button v-if="!filter" class="btn" @click="$emit('requirement', requirementId)">
          返回需求管理
        </button>
      </div>
    </section>
  </div>
</template>
<style scoped>
.changes {
  display: grid;
  grid-template-columns: minmax(325px, 34%) minmax(0, 1fr);
  align-items: start;
  gap: 16px;
}
.queue {
  padding: 16px;
}
header,
.line,
.pages,
.scope,
.filters {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
h2 {
  font-size: 17px;
  color: var(--ink);
}
header {
  margin: 0 3px 9px;
  gap: 3px;
}
header .link-btn {
  margin-left: auto;
  font-size: 13px;
}
.scope {
  font-size: 12px;
  padding: 6px 9px;
  background: var(--primary-soft);
  color: var(--primary-text);
  font-weight: 550;
  border-radius: 7px;
  margin: 0 0 8px 3px;
}
.filters {
  justify-content: space-between;
  border-bottom: 1px solid var(--line);
}
.filters button {
  color: var(--muted);
  font-size: 13px;
  padding: 7px 5px 12px;
  border-bottom: 2px solid transparent;
  margin-bottom: -1px;
}
.filters button[aria-pressed='true'] {
  border-color: currentColor;
  color: var(--primary-text);
  font-weight: 600;
}
.filters button:hover {
  color: var(--primary-text);
}
.entries {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 5px;
  margin: 6px -5px -5px;
  padding: 5px;
  max-height: clamp(365px, calc(100dvh - 440px), 800px);
  overflow: auto;
  scrollbar-width: thin;
}
.entries button {
  border: 1px solid transparent;
  border-radius: 11px;
  padding: 13px;
  text-align: left;
  line-height: 1.6;
  overflow-wrap: anywhere;
}
.entries button:hover {
  background: var(--hover);
}
.entries button[aria-pressed='true'] {
  color: var(--primary-text);
  background: var(--primary-soft);
  border-color: color-mix(in srgb, var(--primary-text) 30%, var(--surface));
}
.line,
.date,
.pages {
  font-size: 12px;
  color: var(--muted);
}
.line b {
  font-weight: 600;
  letter-spacing: 0.3px;
}
[aria-pressed='true'] b {
  color: var(--primary-text);
}
.line .state {
  margin-left: auto;
}
.entries strong,
.reason {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}
.entries strong {
  margin: 7px 0 3px;
  font-size: 15px;
  font-weight: 600;
}
.reason {
  color: var(--text);
  font-size: 13px;
}
.rule {
  color: var(--primary-text);
  font-size: 13px;
  font-weight: 550;
}
.date {
  display: block;
  margin-top: 7px;
}
.pages {
  justify-content: center;
  margin-top: 10px;
  border-top: 1px solid var(--line);
  padding: 9px 0 0;
}
.detail {
  scroll-margin-top: calc(var(--bar) + 12px);
  outline: 0;
}
.empty {
  display: grid;
  place-items: center;
  align-content: center;
  min-height: 280px;
  gap: 10px;
}
.empty svg {
  color: var(--primary-text);
}
.detail .empty {
  min-height: 410px;
}
@media (max-width: 960px) {
  .changes {
    grid-template-columns: minmax(0, 1fr);
  }
  .entries {
    max-height: 288px;
  }
  .empty,
  .detail .empty {
    min-height: 158px;
  }
}
@media (max-width: 620px) {
  .changes {
    gap: 12px;
  }
  .queue {
    padding: 12px;
  }
  header {
    margin-inline: 0;
  }
  .entries button {
    padding: 10px;
  }
  .reason {
    -webkit-line-clamp: 1;
  }
}
</style>
