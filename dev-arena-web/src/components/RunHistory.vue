<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ChevronLeft, ChevronRight, History, RefreshCw, SlidersHorizontal } from '@lucide/vue'
import type { ApiError } from '../api/http'
import type { RunFilter } from '../api/acceptance'
import {
  runLabels,
  cleanupLabels,
  type RunSummary,
  type RunStatus,
  type CleanupStatus,
} from '../acceptance'
import { validApplicationVersion } from '../integration'
import { localTime } from '../projects'
const props = defineProps<{
  rows?: RunSummary[]
  problem?: ApiError
  filter: RunFilter
  selected?: string
  baseline?: string
  disabled: boolean
}>()
const emit = defineEmits<{ search: [filter: RunFilter]; select: [id: string]; reload: []; unpin: [] }>()
const size = computed(() => props.filter.limit - 1)
const page = computed(() => Math.floor(props.filter.offset / size.value) + 1)
const filtered = computed(
  () => !!(props.filter.status || props.filter.cleanupStatus || props.filter.applicationVersion),
)
const version = ref(props.filter.applicationVersion ?? '')
watch(
  () => props.filter.applicationVersion,
  (value) => {
    version.value = value ?? ''
  },
)
const invalid = computed(() => !!version.value.trim() && !validApplicationVersion(version.value.trim()))
function search(params: Partial<RunFilter> = {}) {
  if (!props.disabled) emit('search', { ...props.filter, offset: 0, ...params })
}
function filterByVersion() {
  if (invalid.value) return
  search({ applicationVersion: version.value.trim() || undefined })
}
function clear() {
  version.value = ''
  search({ status: undefined, cleanupStatus: undefined, applicationVersion: undefined })
}
</script>
<template>
  <section class="panel history" aria-label="验收历史">
    <header class="ac-row">
      <h2><History :size="18" />验收历史</h2>
      <button
        class="icon-btn"
        title="刷新验收历史"
        aria-label="刷新验收历史"
        :disabled="disabled || (!rows && !problem)"
        @click="$emit('reload')"
      >
        <RefreshCw :size="15" :class="{ spin: !rows && !problem }" />
      </button>
    </header>
    <div class="filters">
      <select
        aria-label="按验收状态筛选"
        :value="filter.status ?? ''"
        :disabled="disabled"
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
        :disabled="disabled"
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
    <div class="extra ac-row">
      <details>
        <summary>
          <SlidersHorizontal :size="13" />
          {{ filter.applicationVersion ? '应用 ' + filter.applicationVersion : '按应用版本筛选' }}
        </summary>
        <form @submit.prevent="filterByVersion">
          <input
            v-model="version"
            aria-label="应用版本"
            placeholder="输入完整应用版本"
            maxlength="64"
            :readonly="disabled"
          />
          <button class="link-btn" :disabled="disabled || invalid">筛选</button>
        </form>
        <p v-if="invalid" class="warning-text" role="alert">请核对版本号，例如 0.3.0。</p>
      </details>
      <button v-if="filtered" class="link-btn" :disabled="disabled" @click="clear">重置筛选</button>
    </div>
    <p v-if="baseline" class="pin">
      已选 {{ baseline.slice(0, 8) }} 为基准，选择较晚的报告即可对比。
      <button class="link-btn" :disabled="disabled" @click="$emit('unpin')">取消基准</button>
    </p>
    <div v-if="problem" role="alert" class="ac-alert">
      {{ problem.message }}
      <button class="link-btn" :disabled="disabled" @click="$emit('reload')">重新读取历史</button>
    </div>
    <p v-else-if="!rows" class="page-message" role="status">正在读取历史…</p>
    <p v-else-if="!rows.length" class="page-message small">
      {{ filtered || filter.offset ? '当前条件下没有验收记录' : '首次验收完成后，报告会保存在这里。' }}
    </p>
    <div v-else role="group" aria-label="历史报告列表" class="runs">
      <button
        v-for="row in rows.slice(0, size)"
        :key="row.runId"
        :disabled="disabled"
        :aria-pressed="selected === row.runId"
        @click="$emit('select', row.runId)"
      >
        <span class="ac-row"
          ><span class="ac-tag" :class="row.status">{{ runLabels[row.status] }}</span>
          <strong>{{ row.passed }} / {{ row.total }}</strong>
          <span v-if="row.cleanupStatus === 'REVIEW_REQUIRED'" class="warning-text">清理待复核</span>
          <span v-else-if="baseline === row.runId" class="base">基准</span>
          <span class="run-code">{{ row.runId.slice(0, 8) }}</span></span
        >
        <span class="ac-row description"
          ><time :datetime="row.startedAt">{{ localTime(row.startedAt) }}</time
          ><span>应用 {{ row.applicationVersion }}</span></span
        >
      </button>
    </div>
    <div v-if="filter.offset || (rows && rows.length > size)" class="pages ac-row">
      <button
        class="icon-btn"
        aria-label="上一页验收"
        :disabled="disabled || !filter.offset"
        @click="search({ offset: filter.offset - size })"
      >
        <ChevronLeft :size="16" />
      </button>
      第 {{ page }} 页
      <button
        class="icon-btn"
        aria-label="下一页验收"
        :disabled="disabled || !rows || rows.length <= size"
        @click="search({ offset: filter.offset + size })"
      >
        <ChevronRight :size="16" />
      </button>
    </div>
  </section>
</template>
<style scoped>
header,
.description,
.pages,
.extra {
  justify-content: space-between;
}
.filters {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1.2fr);
  gap: 8px;
  margin-top: 10px;
}
.filters select,
input,
.pin,
.pages {
  font-size: 13px;
}
.extra {
  font-size: 12px;
  align-items: flex-start;
  margin-block: 4px 8px;
}
summary {
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--muted);
  min-height: 30px;
}
details[open] {
  width: 100%;
}
form {
  display: flex;
  gap: 10px;
  align-items: center;
}
input {
  flex: 1;
}
.runs {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 5px;
  margin-inline: -5px;
}
.runs button {
  text-align: left;
  min-width: 0;
  padding: 10px;
  border: 1px solid transparent;
  border-radius: 10px;
  font-size: 12px;
  overflow-wrap: anywhere;
}
.runs button:hover {
  background: var(--hover);
}
.runs button[aria-pressed='true'] {
  border-color: var(--primary);
  background: var(--primary-soft);
}
.run-code {
  margin-left: auto;
  font-family: ui-monospace, monospace;
}
.description,
.run-code,
.pages {
  color: var(--muted);
}
.description {
  gap: 2px 8px;
  margin-top: 5px;
}
strong {
  color: var(--ink);
  font-size: 14px;
  font-variant-numeric: tabular-nums;
}
.pin {
  padding: 9px 12px;
  background: var(--primary-soft);
  border-radius: 10px;
  margin-bottom: 10px;
}
.base {
  color: var(--primary-text);
  font-weight: 600;
}
.pages {
  margin-top: 10px;
}
</style>
