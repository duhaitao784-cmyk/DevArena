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
import { bundledDemo } from '../content'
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
    <header class="scene-banner">
      <div class="banner-copy">
        <h1>{{ pageTitle(shelf) }}</h1>
        <template v-if="bundledDemo && shelf === 'scenarios'">
          <p>本地演示 · 无需模型密钥</p>
          <RouterLink class="tour" to="/guide#study-room"
            >自习室五步练习<ArrowRight :size="16"
          /></RouterLink>
        </template>
        <p v-else>{{ descriptions[shelf] }}</p>
      </div>
    </header>
    <div class="library-toolbar">
      <label class="searchbox">
        <Search :size="18" />
        <input
          ref="input"
          v-model="search"
          type="search"
          maxlength="100"
          aria-label="搜索场景"
          placeholder="搜索场景或关键词"
          @keydown.esc="clearSearch"
        />
        <button v-if="search" aria-label="清除搜索" @click.prevent="clearSearch">
          <X :size="16" />
        </button>
        <kbd v-else aria-hidden="true">/</kbd>
      </label>
      <label class="level-filter" :class="{ chosen: difficulty }">
        <SlidersHorizontal :size="16" />
        <select v-model="difficulty" aria-label="按难度筛选">
          <option value="">全部难度</option>
          <option v-for="(text, key) in difficulties" :key="key" :value="key">{{ text }}</option>
        </select>
        <ChevronDown :size="15" />
      </label>
      <div class="toolbar-right">
        <span class="count" aria-live="polite">共 {{ results.length }} 个场景</span>
        <div class="segmented" role="group" aria-label="展示方式">
          <button
            aria-label="网格视图"
            title="网格视图"
            :aria-pressed="prefs.layout === 'grid'"
            @click="prefs.layout = 'grid'"
          >
            <LayoutGrid :size="17" />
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
          ? '点击场景封面上的星标，收藏想练习的场景。'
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
.scene-banner {
  min-height: clamp(142px, 11.4vw, 172px);
  display: flex;
  align-items: center;
  position: relative;
  overflow: hidden;
  padding: 24px clamp(25px, 2.6vw, 42px);
  border-radius: var(--radius);
  background: linear-gradient(100deg, #efedff 2%, #e7e8ff 45%, #d5d9fe 92%);
}
.scene-banner::before {
  content: '';
  position: absolute;
  right: 0;
  bottom: 0;
  height: 100%;
  aspect-ratio: 3;
  max-width: 55%;
  background: #d3d9fc url('/arena.webp') right bottom / auto var(--art-height, 100%) no-repeat;
  mask-image: linear-gradient(to right, transparent 0%, #000 35%);
}
.banner-copy {
  position: relative;
  z-index: 1;
}
.banner-copy h1 {
  font-size: clamp(28px, 2.2vw, 34px);
  color: #1a1e3c;
  font-weight: 700;
  line-height: 1.4;
  letter-spacing: -0.8px;
}
.banner-copy p {
  color: #575e7d;
  font-size: 15px;
  line-height: 1.75;
  margin-top: 8px;
}
.dark .scene-banner {
  background: linear-gradient(110deg, #2b2a49, #424478);
}
.dark .scene-banner::before {
  filter: brightness(0.78) saturate(1.15);
  mask-image: linear-gradient(to right, transparent, #000 50%);
}
@media (min-width: 1230px) {
  .scene-banner::after {
    content: '';
    position: absolute;
    right: 38%;
    bottom: 0;
    width: 27%;
    height: 100%;
    background: url('/clouds.svg') center / contain no-repeat;
    opacity: 0.67;
  }
  .dark .scene-banner::after {
    opacity: 0.28;
  }
}
.dark .banner-copy h1 {
  color: #fff;
}
.dark .banner-copy p {
  color: #cccde8;
}
.tour {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  min-height: 36px;
  margin-top: 6px;
  color: #4936c5;
  font-size: 14px;
  font-weight: 600;
}
.tour:hover {
  text-decoration: underline;
  text-underline-offset: 4px;
}
.dark .tour {
  color: #d3cdff;
}
.library-toolbar,
.searchbox,
.level-filter,
.toolbar-right,
.offline-message {
  display: flex;
  align-items: center;
}
.library-toolbar {
  margin: 26px 0 20px;
  gap: 12px;
}
.searchbox,
.level-filter {
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 10px;
  height: 42px;
  color: var(--muted);
  box-shadow: 0 1px 2px #25396303;
}
.searchbox {
  gap: 10px;
  padding: 0 11px 0 14px;
  width: min(310px, 40%);
}
.searchbox:focus-within,
.level-filter:focus-within {
  border-color: var(--primary);
  box-shadow: 0 0 0 3px #7965f51c;
}
.searchbox input {
  outline: none;
  border: 0;
  color: var(--ink);
  width: 100%;
  min-width: 0;
  background: none;
  font-size: 14px;
  padding: 0;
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
  padding: 0 6px;
  height: 22px;
  font:
    12px ui-monospace,
    monospace;
}
.searchbox button {
  display: grid;
  place-items: center;
}
.level-filter {
  position: relative;
  color: var(--text);
}
.level-filter select {
  appearance: none;
  outline: none;
  width: 132px;
  height: 100%;
  background: transparent;
  padding: 0 28px 0 38px;
  border: none;
  cursor: pointer;
}
.level-filter option {
  color: var(--ink);
  background: var(--surface);
}
.level-filter svg {
  position: absolute;
  pointer-events: none;
  left: 13px;
}
.level-filter svg:last-child {
  left: auto;
  right: 12px;
}
.level-filter.chosen {
  color: var(--primary-text);
  border-color: var(--primary);
}
.toolbar-right {
  gap: 19px;
  margin-left: auto;
}
.count {
  color: var(--muted);
  font-size: 13px;
}
.scene-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 24px;
}
.scene-grid.rows {
  grid-template-columns: minmax(0, 1fr);
  gap: 16px;
}
.skeleton {
  min-height: 330px;
  background: linear-gradient(var(--line) 53%, var(--surface) 53%);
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
    gap: 17px;
  }
  .banner-copy p {
    font-size: 14px;
    max-width: 355px;
  }
  .library-toolbar {
    margin: 22px 0 17px;
  }
}
@media (max-width: 820px) {
  .scene-banner::before {
    right: -26px;
  }
}
@media (max-width: 689px) {
  .scene-banner {
    min-height: 128px;
    padding: 20px;
  }
  .scene-banner::before {
    right: -20px;
    --art-height: 92%;
    max-width: 52%;
  }
  .banner-copy {
    width: 57%;
  }
  .banner-copy h1 {
    font-size: 25px;
  }
  .banner-copy p {
    font-size: 13px;
    line-height: 1.65;
    margin-top: 5px;
  }
  .scene-grid {
    grid-template-columns: minmax(0, 1fr);
    gap: 18px;
  }
  .library-toolbar {
    flex-wrap: wrap;
    gap: 12px 9px;
    margin: 18px 0 14px;
  }
  .searchbox {
    width: calc(100% - 128px);
    height: 40px;
    gap: 7px;
    padding-inline: 11px;
  }
  .level-filter {
    height: 40px;
  }
  .level-filter select {
    width: 117px;
    font-size: 13px;
    padding-left: 35px;
  }
  .searchbox input {
    font-size: 13px;
  }
  .searchbox kbd {
    display: none;
  }
  .toolbar-right {
    width: 100%;
    justify-content: space-between;
  }
  .toolbar-right .segmented {
    display: none;
  }
  .count {
    font-size: 12px;
  }
}
@media (max-width: 490px) {
  .scene-banner {
    padding: 17px;
  }
  .banner-copy {
    width: 60%;
  }
  .scene-banner::before {
    right: -28px;
    --art-height: 82%;
    max-width: 54%;
  }
  .dark .scene-banner::before {
    mask-image: linear-gradient(to right, transparent, #000 32%);
  }
}
@media (max-width: 375px) {
  .scene-banner::before {
    right: -38px;
    --art-height: 70%;
  }
  .searchbox input {
    font-size: 12px;
  }
}
</style>
