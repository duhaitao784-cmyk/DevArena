<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Archive,
  ArchiveRestore,
  ArrowRight,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  Clock3,
  Plus,
  RefreshCw,
  Search,
  SearchX,
  SlidersHorizontal,
  X,
} from '@lucide/vue'
import { ElMessage } from 'element-plus'
import { listProjects, type Project, type ProjectEdit, type ProjectStatus } from '../api/projects'
import { validId } from '../api/catalog'
import { scenePresentation } from '../content'
import { localTime, projectScene } from '../projects'
import { useCatalog } from '../stores/catalog'
import { useResource } from '../composables/useResource'
import ProjectDialog from '../components/ProjectDialog.vue'
import ProjectProblem from '../components/ProjectProblem.vue'
import ProjectStatusTag from '../components/ProjectStatus.vue'
import EmptyState from '../components/EmptyState.vue'

const catalog = useCatalog()
const route = useRoute()
const router = useRouter()
const size = 10
const tabs = [
  { label: '进行中', value: 'ACTIVE' },
  { label: '已归档', value: 'ARCHIVED' },
  { label: '全部', value: 'ALL' },
] as const
type Tab = ProjectStatus | 'ALL'
const status = ref<Tab>('ACTIVE')
const scene = ref('')
const q = ref('')
const search = ref('')
const page = ref(1)
// 同页导航和浏览器后退也要同步筛选条件，不在 URL 里保留待提交的输入。
watch(
  () => route.query,
  (query) => {
    if (route.name !== 'projects') return
    status.value = query.status === 'ARCHIVED' || query.status === 'ALL' ? query.status : 'ACTIVE'
    scene.value =
      typeof query.scenarioId === 'string' && validId(query.scenarioId) ? query.scenarioId : ''
    const value = typeof query.q === 'string' ? query.q.slice(0, 128) : ''
    if (q.value !== value) search.value = q.value = value
    const target = Number(query.page)
    page.value = Number.isInteger(target) && target > 0 && target <= 2147483647 / size ? target : 1
  },
  { immediate: true },
)
const edit = shallowRef<ProjectEdit>()
const preselected = typeof route.query.create === 'string' ? route.query.create : undefined
const { data, problem, pending, reload } = useResource(
  () =>
    catalog.online
      ? {
          checked: catalog.checkedAt,
          filter: {
            q: q.value.trim() || undefined,
            scenarioId: scene.value || undefined,
            status: status.value === 'ALL' ? undefined : status.value,
            offset: (page.value - 1) * size,
            limit: size + 1,
          },
        }
      : undefined,
  ({ filter }, signal) => listProjects(filter, signal),
)
const items = computed(() => data.value?.slice(0, size) ?? [])
const filtered = computed(() => !!q.value.trim() || !!scene.value)
const canCreate = computed(
  () => catalog.online && catalog.scenarios.length > 0 && !problem.value && !!data.value,
)
const archived = computed(() => status.value === 'ARCHIVED')
let createPending = preselected !== undefined
watch(data, (rows) => {
  if (!rows) return
  if (!rows.length && page.value > 1) {
    page.value = 1
    return
  }
  if (createPending) {
    createPending = false
    if (catalog.scenarios.some((item) => item.id === preselected)) {
      edit.value = { type: 'create', scenarioId: preselected }
    } else ElMessage.warning('场景已不可用，请重新选择。')
    writeQuery()
  }
})

function writeQuery() {
  if (route.name !== 'projects') return
  void router.replace({
    query: {
      status: status.value === 'ACTIVE' ? undefined : status.value,
      q: q.value || undefined,
      scenarioId: scene.value || undefined,
      page: page.value === 1 ? undefined : String(page.value),
    },
  })
}
watch(search, (term, _, cleanup) => {
  const timer = window.setTimeout(() => {
    q.value = term.trim()
  }, 250)
  cleanup(() => window.clearTimeout(timer))
})
watch(
  [q, status, scene],
  () => {
    page.value = 1
  },
  { flush: 'sync' },
)
watch([q, status, scene, page], writeQuery)
function clearFilters() {
  search.value = q.value = scene.value = ''
}
function refresh() {
  edit.value = undefined
  void catalog.refresh()
}
function saved(project: Project) {
  const created = edit.value?.type === 'create'
  edit.value = undefined
  if (created) {
    void router.push({ name: 'project', params: { id: project.id } })
  } else {
    ElMessage.success(project.status === 'ARCHIVED' ? '已归档，可在「已归档」中恢复' : '项目已恢复')
    reload()
  }
}
function changeStatus(project: Project) {
  edit.value = { type: project.status === 'ACTIVE' ? 'archive' : 'restore', project }
}
</script>

<template>
  <div class="project-page">
    <header class="page-title">
      <div>
        <h1>我的项目</h1>
        <p>从上次的访谈继续，或选择一个新场景开始练习。</p>
      </div>
      <button
        v-if="catalog.online && !problem"
        class="btn primary add-project"
        :disabled="!canCreate"
        @click="edit = { type: 'create' }"
      >
        <Plus :size="18" />新建项目
      </button>
    </header>
    <div v-if="!catalog.checkedAt" class="panel page-message" role="status">正在连接服务…</div>
    <ProjectProblem v-else-if="!catalog.online || problem" :error="problem" @retry="refresh" />
    <template v-else>
      <div class="filters">
        <div class="segmented" role="group" aria-label="项目状态">
          <button
            v-for="tab in tabs"
            :key="tab.value"
            :aria-pressed="status === tab.value"
            @click="status = tab.value"
          >
            {{ tab.label }}
          </button>
        </div>
        <label class="search">
          <Search :size="17" />
          <input
            v-model="search"
            type="search"
            aria-label="搜索项目名称"
            maxlength="128"
            placeholder="搜索项目名称"
            @keydown.enter="q = search.trim()"
            @keydown.esc="search = q = ''"
          />
          <button v-if="search" aria-label="清除项目搜索" @click.prevent="search = q = ''">
            <X :size="15" />
          </button>
        </label>
        <label class="filter">
          <SlidersHorizontal :size="16" />
          <select v-model="scene" aria-label="按场景筛选项目">
            <option value="">全部场景</option>
            <option v-if="scene && !catalog.scenarios.some((item) => item.id === scene)" :value="scene">
              {{ scene }}
            </option>
            <option v-for="item in catalog.scenarios" :value="item.id" :key="item.id">
              {{ item.brief.name }}
            </option>
          </select>
          <ChevronDown :size="14" />
        </label>
        <button
          class="icon-btn reload"
          aria-label="刷新项目"
          title="刷新项目"
          :disabled="pending || catalog.checking"
          @click="refresh"
        >
          <RefreshCw :size="17" :class="{ spin: catalog.checking }" />
        </button>
      </div>
      <div v-if="pending" class="panel page-message" role="status">正在读取项目…</div>
      <div v-else-if="items.length" class="panel project-list">
        <article v-for="item in items" :key="item.id">
          <RouterLink class="record" :to="{ name: 'project', params: { id: item.id } }">
            <img :src="scenePresentation(item.scenarioId).cover" alt="" />
            <div class="info">
              <div class="line">
                <h2>{{ item.name }}</h2>
                <ProjectStatusTag :status="item.status" />
              </div>
              <p class="muted">
                #{{ item.id }} ·
                {{ projectScene(item, catalog.scenarios)?.brief.name || item.scenarioId }} · 第
                {{ item.scenarioRevision }} 版
                <span v-if="!projectScene(item, catalog.scenarios)" class="warning-text">
                  · 原版本不可用</span
                >
              </p>
            </div>
            <time class="muted" :datetime="item.updatedAt"
              ><Clock3 :size="14" />{{ localTime(item.updatedAt) }}</time
            >
            <span class="link-btn enter"
              >{{ item.status === 'ARCHIVED' ? '查看记录' : '继续练习' }}<ArrowRight :size="16"
            /></span>
          </RouterLink>
          <button
            class="icon-btn archive"
            @click="changeStatus(item)"
            :title="item.status === 'ACTIVE' ? '归档项目' : '恢复项目'"
            :aria-label="(item.status === 'ACTIVE' ? '归档' : '恢复') + ' · ' + item.name"
          >
            <Archive v-if="item.status === 'ACTIVE'" :size="17" /><ArchiveRestore v-else :size="17" />
          </button>
        </article>
      </div>
      <EmptyState
        v-else-if="filtered"
        title="没有匹配的项目"
        description="可换个项目名称、场景或状态再试。"
      >
        <template #icon><SearchX :size="26" /></template>
        <button class="btn" @click="clearFilters">清空筛选</button>
      </EmptyState>
      <EmptyState
        v-else-if="archived"
        title="还没有归档项目"
        description="归档的项目会保留访谈记录，可以随时恢复。"
      >
        <template #icon><Archive /></template>
        <button class="btn" @click="status = 'ACTIVE'">查看进行中的项目</button>
      </EmptyState>
      <section v-else class="panel first-project">
        <div class="covers" aria-hidden="true">
          <img :src="scenePresentation('study-room').cover" alt="" />
          <img :src="scenePresentation('tea-shop').cover" alt="" />
        </div>
        <h2>{{ status === 'ACTIVE' ? '还没有进行中的项目' : '还没有项目' }}</h2>
        <p v-if="canCreate">给练习起个名字，在同一项目里保存每次访谈。</p>
        <p v-else>请先在后端配置可用的场景。</p>
        <RouterLink class="btn" to="/scenarios">去场景大厅<ArrowRight :size="16" /></RouterLink>
      </section>
      <footer v-if="items.length" class="page-footer">
        <span>按最近更新排序</span>
        <div v-if="page > 1 || (data && data.length > size)">
          <button class="icon-btn" aria-label="上一页" :disabled="page === 1" @click="page--">
            <ChevronLeft :size="17" />
          </button>
          第 {{ page }} 页
          <button
            class="icon-btn"
            aria-label="下一页"
            :disabled="!data || data.length <= size"
            @click="page++"
          >
            <ChevronRight :size="17" />
          </button>
        </div>
      </footer>
    </template>
    <ProjectDialog
      v-if="edit"
      :edit="edit"
      @close="edit = undefined"
      @saved="saved"
      @refresh="refresh"
    />
  </div>
</template>

<style scoped>
.page-title,
.filters,
.record,
.line,
time,
.page-footer,
.page-footer div {
  display: flex;
  align-items: center;
}
.page-title,
.page-footer {
  justify-content: space-between;
  gap: 14px;
}
.add-project {
  min-height: 42px;
  padding: 0 19px;
}
.filters {
  gap: 12px;
  margin-bottom: 18px;
  flex-wrap: wrap;
}
.segmented button {
  padding: 0 16px;
}
.search,
.filter {
  display: flex;
  align-items: center;
  gap: 8px;
  border-radius: 10px;
  border: 1px solid var(--border);
  color: var(--text);
  background: var(--surface);
  position: relative;
  height: 40px;
}
.search {
  width: min(260px, 32%);
  margin-left: auto;
  padding: 0 12px;
  color: var(--muted);
}
.search input,
.filter select {
  background: none;
  border: 0;
  outline: none;
  width: 100%;
  min-width: 0;
  color: var(--ink);
}
.search input::placeholder {
  color: var(--subtle);
}
.search input::-webkit-search-cancel-button {
  display: none;
}
.search button {
  display: flex;
}
.filter select {
  appearance: none;
  padding: 0 32px 0 37px;
  height: 100%;
  color: var(--text);
  cursor: pointer;
}
.filter select option {
  background: var(--surface);
}
.filter {
  width: 171px;
}
.filter svg {
  pointer-events: none;
  position: absolute;
  left: 12px;
}
.filter svg:last-child {
  left: auto;
  right: 10px;
}
.filter:focus-within,
.search:focus-within {
  outline: 2px solid var(--primary);
  outline-offset: 1px;
}
.project-list article {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 0 18px 0 22px;
}
.project-list article + article {
  border-top: 1px solid var(--line);
}
.record {
  flex: 1;
  min-width: 0;
  gap: 20px;
  padding: 20px 0;
}
.record:focus-visible {
  outline-offset: -2px;
  border-radius: 8px;
}
.record:hover h2,
.archive:hover {
  color: var(--primary-text);
}
.record img {
  width: 115px;
  height: 74px;
  object-fit: cover;
  border-radius: 10px;
}
.info {
  min-width: 0;
  flex: 1;
}
.line {
  gap: 10px;
  flex-wrap: wrap;
}
h2 {
  font-size: 17px;
  line-height: 1.5;
  overflow-wrap: anywhere;
}
.info p {
  font-size: 13px;
  margin-top: 7px;
  line-height: 1.6;
  overflow-wrap: anywhere;
}
time {
  font-size: 13px;
  gap: 6px;
  white-space: nowrap;
}
.enter {
  padding-left: 10px;
}
.archive {
  color: var(--muted);
}
.page-footer,
.page-footer div {
  gap: 12px;
  font-size: 13px;
  color: var(--muted);
}
.page-footer {
  margin: 14px 3px;
}
.first-project {
  text-align: center;
  padding: 76px 15px 60px;
}
.first-project p {
  color: var(--muted);
  margin: 10px 0 23px;
  line-height: 1.8;
}
.covers {
  display: flex;
  justify-content: center;
  margin: 0 auto 28px;
  max-width: 240px;
  height: 100px;
}
.covers img {
  width: 56%;
  height: 92px;
  object-fit: cover;
  border: 4px solid var(--surface);
  border-radius: 12px;
  box-shadow: var(--elevated);
  transform: rotate(-9deg);
}
.covers img + img {
  margin: 4px 0 0 -35px;
  transform: rotate(8deg);
}
@media (max-width: 1120px) {
  .record {
    gap: 15px;
  }
  .record img {
    width: 96px;
    height: 68px;
  }
  .project-list article {
    gap: 10px;
    padding-inline: 16px;
  }
  .segmented button {
    padding: 0 11px;
  }
  .filters {
    gap: 8px;
  }
  .enter {
    padding: 0;
  }
}
@media (max-width: 990px) {
  .record {
    display: grid;
    grid-template-columns: auto minmax(0, 1fr);
    gap: 5px 14px;
  }
  .record img {
    grid-row: span 2;
  }
  .enter {
    display: none;
  }
  time {
    grid-column: 2;
  }
  .segmented button {
    padding: 0 9px;
  }
  .filter {
    width: 156px;
  }
}
@media (max-width: 680px) {
  .page-title {
    align-items: flex-start;
  }
  .page-title p {
    font-size: 13px;
    line-height: 1.6;
  }
  .add-project {
    min-height: 36px;
    padding: 0 12px;
    font-size: 13px;
  }
  .filters {
    display: grid;
    grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  }
  .segmented {
    grid-column: 1/-1;
    grid-row: 1;
    justify-self: start;
  }
  .reload {
    grid-column: 2;
    grid-row: 1;
    justify-self: end;
  }
  .filter,
  .search {
    margin: 0;
    width: 100%;
    font-size: 13px;
  }
  .project-list article {
    padding: 0 10px 0 14px;
    gap: 6px;
  }
  .record {
    padding: 17px 0;
    gap: 6px 12px;
  }
  .record img {
    width: 74px;
    height: 70px;
  }
  .line {
    gap: 5px;
  }
  .line h2 {
    font-size: 15px;
  }
  .info p,
  time {
    font-size: 12px;
  }
  .info p {
    margin-top: 5px;
  }
  .enter {
    display: none;
  }
  .page-footer,
  .page-footer div {
    gap: 5px;
    font-size: 12px;
  }
}
@media (max-width: 440px) {
  .record img {
    width: 58px;
    height: 58px;
    align-self: start;
    grid-row: 1;
  }
  .record {
    gap: 6px 10px;
  }
  time {
    grid-column: 1/-1;
    padding-left: 68px;
  }
  .page-title p {
    display: none;
  }
  .page-title {
    align-items: center;
  }
  .filter select {
    padding-inline: 10px 24px;
  }
  .filter svg:first-child {
    display: none;
  }
}
@media (max-width: 350px) {
  .record img {
    display: none;
  }
  .record {
    grid-template-columns: minmax(0, 1fr);
  }
  time {
    padding: 0;
  }
  .line {
    row-gap: 7px;
  }
}
</style>
