<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter, type LocationQuery } from 'vue-router'
import {
  ArrowRight,
  ChevronDown,
  History,
  LayoutGrid,
  List,
  RefreshCw,
  Search,
  SearchX,
  SlidersHorizontal,
  Star,
  X,
} from '@lucide/vue'
import { difficulties, type Difficulty } from '../api/catalog'
import { useCatalog } from '../stores/catalog'
import { usePreferences } from '../stores/preferences'
import { filterScenarios, onShelf, type Shelf } from '../library'
import { pageTitle } from '../router'
import { arenaMark, bundledDemo } from '../content'
import ScenarioCard from '../components/ScenarioCard.vue'
import EmptyState from '../components/EmptyState.vue'

const props = defineProps<{ shelf: Shelf }>()
const prefs = usePreferences()
const catalog = useCatalog()
const route = useRoute()
const router = useRouter()
const input = ref<HTMLInputElement>()
const search = ref('')
const difficulty = ref<Difficulty | ''>('')

function readFilters(query: LocationQuery) {
  if (route.name !== props.shelf) return
  search.value = typeof query.q === 'string' ? query.q : ''
  difficulty.value =
    typeof query.level === 'string' && Object.hasOwn(difficulties, query.level)
      ? (query.level as Difficulty)
      : ''
}

watch(() => route.query, readFilters, { immediate: true })
const descriptions = {
  scenarios: '选择一个业务场景，与 AI 甲方展开需求访谈。',
  favorites: '收藏感兴趣的场景，随时回来开始练习。',
  recent: '最近打开的场景，按访问时间从新到旧排列。',
}
const items = computed(() =>
  onShelf(catalog.scenarios, props.shelf === 'scenarios' ? undefined : prefs[props.shelf]),
)
const results = computed(() => filterScenarios(items.value, search.value, difficulty.value || undefined))
const filtered = computed(() => !!search.value.trim() || !!difficulty.value)

watch([search, difficulty], () => {
  if (search.value === (route.query.q ?? '') && difficulty.value === (route.query.level ?? '')) return
  void router.replace({ query: { q: search.value || undefined, level: difficulty.value || undefined } })
})

function clearSearch() {
  search.value = ''
  input.value?.focus()
}
function clearFilters() {
  difficulty.value = ''
  clearSearch()
}
function onKey(event: KeyboardEvent) {
  if (event.key !== '/' || event.altKey || event.metaKey || event.ctrlKey || event.isComposing) return
  const target = event.target
  if (
    target instanceof HTMLElement &&
    (target.closest('input, textarea, select, [role="dialog"]') || target.isContentEditable)
  )
    return
  event.preventDefault()
  input.value?.focus()
}
onMounted(() => window.addEventListener('keydown', onKey))
onUnmounted(() => window.removeEventListener('keydown', onKey))
</script>

<template>
  <section class="library" :aria-label="pageTitle(shelf)">
    <header class="library-header">
      <h1>
        <img class="arena-mark" :src="arenaMark" width="44" height="44" alt="" />
        {{ shelf === 'scenarios' ? '今天想练习什么？' : pageTitle(shelf) }}
      </h1>
      <div class="search-bar" role="search" aria-label="查找场景">
        <label class="searchbox">
          <Search :size="20" />
          <input
            ref="input"
            v-model="search"
            type="search"
            maxlength="100"
            aria-label="搜索场景"
            placeholder="搜索场景或关键词"
            aria-keyshortcuts="/"
            @keydown.esc="clearSearch"
          />
          <kbd v-if="!search" aria-hidden="true">/</kbd>
        </label>
        <button v-if="search" type="button" class="icon-btn" aria-label="清除搜索" @click="clearSearch">
          <X :size="16" />
        </button>
        <label class="level-filter" :class="{ chosen: difficulty }">
          <SlidersHorizontal :size="16" />
          <select v-model="difficulty" aria-label="按难度筛选">
            <option value="">全部难度</option>
            <option v-for="(text, key) in difficulties" :key="key" :value="key">{{ text }}</option>
          </select>
          <ChevronDown :size="15" />
        </label>
      </div>
      <div class="library-note">
        <template v-if="bundledDemo && shelf === 'scenarios'">
          <span>本地演示 · 无需模型密钥</span>
          <RouterLink class="tour" to="/guide#study-room">
            自习室五步练习<ArrowRight :size="15" />
          </RouterLink>
        </template>
        <p v-else>{{ descriptions[shelf] }}</p>
      </div>
    </header>
    <div class="library-toolbar">
      <h2>
        {{ filtered ? '筛选结果' : '全部场景' }}
        <span class="count" role="status" :aria-label="'共 ' + results.length + ' 个场景'">
          {{ results.length }}
        </span>
      </h2>
      <div class="segmented" role="group" aria-label="展示方式">
        <button
          aria-label="网格视图"
          title="网格视图"
          :aria-pressed="prefs.layout === 'grid'"
          @click="prefs.layout = 'grid'"
        >
          <LayoutGrid :size="16" />
        </button>
        <button
          aria-label="列表视图"
          title="列表视图"
          :aria-pressed="prefs.layout === 'list'"
          @click="prefs.layout = 'list'"
        >
          <List :size="18" />
        </button>
      </div>
    </div>
    <div v-if="catalog.problem" class="offline-message" role="status">
      <span>当前只展示本地场景简介，连接后端后可试访。</span>
      <button class="link-btn" :disabled="catalog.checking" @click="catalog.refresh()">
        <RefreshCw :class="{ spin: catalog.checking }" :size="14" />重新连接
      </button>
    </div>
    <div v-if="!catalog.checkedAt" class="scene-grid" role="status" aria-label="正在加载场景">
      <div v-for="i in 2" :key="i" class="panel skeleton"></div>
    </div>
    <div v-else-if="results.length" class="scene-grid" :class="{ rows: prefs.layout === 'list' }">
      <ScenarioCard
        v-for="scene in results"
        :key="scene.id"
        :scene="scene"
        :list="prefs.layout === 'list'"
      />
    </div>
    <EmptyState v-else-if="filtered" title="没有匹配的场景" description="试试其他关键词，或更换难度。">
      <template #icon><SearchX :size="26" /></template>
      <button class="btn" @click="clearFilters">清空筛选</button>
    </EmptyState>
    <EmptyState
      v-else-if="shelf === 'scenarios'"
      title="暂无训练场景"
      description="请确认后端已加载场景配置。"
    >
      <button class="btn" :disabled="catalog.checking" @click="catalog.refresh()">重新加载</button>
    </EmptyState>
    <EmptyState
      v-else
      :title="shelf === 'favorites' ? '还没有收藏场景' : '还没有访问过场景'"
      :description="
        shelf === 'favorites'
          ? '点击场景卡片上的星标，收藏想练习的场景。'
          : '打开场景详情后，会在这里保留最近的访问记录。'
      "
    >
      <template #icon
        ><Star v-if="shelf === 'favorites'" :size="26" /><History v-else :size="26"
      /></template>
      <RouterLink to="/scenarios" class="btn primary">浏览场景</RouterLink>
    </EmptyState>
  </section>
</template>

<style scoped>
.library {
  max-width: 940px;
  margin: 0 auto;
}
.library-header {
  max-width: 700px;
  margin: clamp(8px, 20vh - 144px, 68px) auto clamp(26px, 10vh - 48px, 56px);
  text-align: center;
}
.library-header h1 {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 14px;
  font: 550 clamp(32px, 3vw, 42px)/1.4 var(--serif);
  letter-spacing: -0.025em;
  text-spacing-trim: trim-both;
}
.arena-mark {
  flex: none;
  width: 1.16em;
  height: 1.16em;
}
.search-bar,
.searchbox,
.level-filter,
.library-note,
.library-toolbar,
.library-toolbar h2,
.offline-message {
  display: flex;
  align-items: center;
}
.search-bar {
  margin-top: clamp(18px, 6vh - 28px, 28px);
  padding: 0 9px 0 21px;
  height: 64px;
  border: 1px solid var(--border);
  border-radius: 18px;
  background: var(--surface);
  box-shadow: var(--elevated);
  transition:
    border-color 0.18s,
    box-shadow 0.18s;
}
.search-bar:focus-within {
  border-color: var(--accent);
  box-shadow: var(--focus-ring), var(--elevated);
}
.searchbox {
  flex: 1;
  min-width: 0;
  gap: 12px;
  color: var(--muted);
  cursor: text;
}
.searchbox input {
  outline: none;
  border: 0;
  color: var(--ink);
  flex: 1;
  min-width: 0;
  background: none;
  font-size: 16px;
  padding: 0;
  height: 48px;
}
.searchbox input::-webkit-search-cancel-button {
  display: none;
}
.searchbox input::placeholder {
  color: var(--subtle);
}
.searchbox kbd {
  display: grid;
  place-items: center;
  border: 1px solid var(--line);
  background: var(--canvas);
  border-radius: 5px;
  width: 23px;
  height: 23px;
  font:
    14px ui-monospace,
    Consolas,
    monospace;
}
.level-filter {
  position: relative;
  color: var(--text);
  margin-left: 26px;
}
.level-filter::before {
  content: '';
  position: absolute;
  left: -8px;
  height: 22px;
  border-left: 1px solid var(--line);
}
.level-filter select {
  appearance: none;
  outline: none;
  height: 42px;
  background: transparent;
  padding: 0 34px 0 37px;
  border-radius: 10px;
  border: none;
  cursor: pointer;
}
.level-filter select:hover,
.level-filter select:focus-visible {
  background: var(--hover);
}
.level-filter option {
  color: var(--ink);
  background: var(--surface);
}
.level-filter svg {
  position: absolute;
  pointer-events: none;
  left: 12px;
}
.level-filter svg:last-child {
  left: auto;
  right: 11px;
}
.level-filter.chosen {
  color: var(--primary-text);
}
.library-note {
  justify-content: center;
  flex-wrap: wrap;
  gap: 4px 16px;
  margin-top: 13px;
  min-height: 28px;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.6;
}
.tour {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--primary-text);
  font-weight: 500;
  min-height: 28px;
}
.tour:hover {
  text-decoration: underline;
  text-underline-offset: 4px;
}
.library-toolbar {
  justify-content: space-between;
  margin-bottom: 16px;
}
.library-toolbar h2 {
  gap: 9px;
  font-size: 17px;
  font-weight: 600;
}
.count {
  display: inline-grid;
  place-items: center;
  min-width: 22px;
  height: 22px;
  padding: 0 6px;
  background: var(--hover);
  color: var(--muted);
  border-radius: 7px;
  font:
    13px ui-monospace,
    Consolas,
    monospace;
}
.segmented {
  border: 0;
  background: var(--hover);
}
.segmented button {
  height: 29px;
}
.segmented button:hover {
  color: var(--ink);
}
.segmented button[aria-pressed='true'] {
  color: var(--ink);
  background: var(--surface);
  box-shadow: 0 1px 4px #231f1524;
}
.dark .segmented button[aria-pressed='true'] {
  background: var(--border);
}
.scene-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 22px;
}
.scene-grid.rows {
  grid-template-columns: minmax(0, 1fr);
  gap: 16px;
}
.skeleton {
  min-height: 320px;
  background: linear-gradient(var(--line) 48%, var(--surface) 48%);
}
.offline-message {
  background: var(--warning-soft);
  color: var(--warning);
  font-size: 13px;
  padding: 12px 16px;
  line-height: 1.6;
  gap: 14px;
  justify-content: space-between;
  border-radius: 10px;
  margin-bottom: 18px;
}
.offline-message .link-btn {
  color: inherit;
}
@media (max-width: 1100px) {
  .scene-grid {
    gap: 16px;
  }
}
@media (max-width: 689px) {
  .library-header {
    margin-block: 21px 28px;
  }
  .library-header h1 {
    gap: 9px;
    font-size: clamp(26px, 7.4vw, 32px);
  }
  .search-bar {
    margin-top: 20px;
    height: 54px;
    padding: 0 5px 0 14px;
    border-radius: 15px;
  }
  .searchbox {
    gap: 8px;
  }
  .searchbox kbd,
  .level-filter svg:first-child {
    display: none;
  }
  .level-filter {
    margin-left: 10px;
  }
  .level-filter::before {
    left: -3px;
  }
  .level-filter select {
    padding-inline: 10px 28px;
    font-size: 13px;
  }
  .library-note {
    margin-top: 9px;
    gap: 2px 10px;
    font-size: 12px;
  }
  .scene-grid {
    grid-template-columns: minmax(0, 1fr);
  }
  .library-toolbar {
    margin-bottom: 12px;
  }
  .segmented button {
    min-width: 38px;
    height: 34px;
  }
}
</style>
