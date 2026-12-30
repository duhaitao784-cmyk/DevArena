<script setup lang="ts">
import { computed, ref } from 'vue'
import { ChevronDown, ChevronLeft, ChevronRight, History, RefreshCw } from '@lucide/vue'
import {
  providers,
  reportStates,
  reviewModes,
  type ReportQuery,
  type ReportSummary,
} from '../api/projectFeedback'
import type { ApiError } from '../api/http'
import { reportMark } from '../projectFeedback'
import { eventDay, eventTime } from '../projectReview'
const props = defineProps<{
  rows?: ReportSummary[]
  selected?: string
  mode?: ReportQuery['mode']
  status?: ReportQuery['status']
  page: number
  more: boolean
  pending: boolean
  problem?: ApiError
}>()
const emit = defineEmits<{
  refresh: []
  retry: []
  choose: [id: string]
  filter: [field: 'mode' | 'status', value: string]
  page: [forward: boolean]
  clear: []
}>()
const expanded = ref(false)
const show = computed(() => expanded.value || !!props.problem || !props.selected)
function choose(id: string) {
  expanded.value = false
  emit('choose', id)
}
</script>
<template>
  <section class="panel history" aria-label="评审历史">
    <header class="ac-row">
      <h2><History :size="18" />评审历史</h2>
      <button
        v-if="selected && !problem"
        class="link-btn disclose"
        :aria-expanded="show"
        @click="expanded = !expanded"
      >
        {{ show ? '收起列表' : '选择报告' }}<ChevronDown :size="14" />
      </button>
      <button
        class="icon-btn"
        title="刷新评审历史"
        aria-label="刷新评审历史"
        :disabled="pending"
        @click="emit('refresh')"
      >
        <RefreshCw :size="15" :class="{ spin: pending }" />
      </button>
    </header>
    <div class="entries" :class="{ show }">
      <div class="filters">
        <select
          aria-label="评审方式"
          :value="mode ?? ''"
          @change="emit('filter', 'mode', ($event.target as HTMLSelectElement).value)"
        >
          <option value="">全部方式</option>
          <option v-for="(name, key) in reviewModes" :key="key" :value="key">{{ name }}</option>
        </select>
        <select
          aria-label="评分状态"
          :value="status ?? ''"
          @change="emit('filter', 'status', ($event.target as HTMLSelectElement).value)"
        >
          <option value="">全部状态</option>
          <option v-for="(name, key) in reportStates" :key="key" :value="key">{{ name }}</option>
        </select>
      </div>
      <div class="ac-alert" role="alert" v-if="problem">
        <strong>无法读取评审历史 · {{ problem.code }}</strong>
        <p>{{ problem.message }}</p>
        <button class="link-btn" @click="emit('retry')">重新读取本页</button>
        <button v-if="page > 1" class="link-btn" @click="emit('clear')">返回全部报告</button>
      </div>
      <p v-else-if="pending" class="muted hint" role="status">正在读取评审历史…</p>
      <div class="hint muted" v-else-if="!rows?.length">
        <p>{{ mode || status ? '没有符合条件的报告。' : '还没有保存的报告。' }}</p>
        <button class="link-btn" v-if="mode || status || page > 1" @click="emit('clear')">
          查看全部报告
        </button>
      </div>
      <ol v-else>
        <li v-for="entry in rows" :key="entry.reportId">
          <button
            class="row"
            :aria-pressed="selected === entry.reportId"
            @click="choose(entry.reportId)"
          >
            <span class="row-head"
              ><span>{{ providers[entry.provider] }}</span
              ><strong>{{ reportMark(entry) }} 分</strong></span
            >
            <span class="meta"
              ><time :datetime="entry.createdAt"
                >{{ eventDay(entry.createdAt) }} {{ eventTime(entry.createdAt, true) }}</time
              >{{ reportStates[entry.status] }}</span
            >
          </button>
        </li>
      </ol>
      <div v-if="page > 1 || more" class="ac-row pagination">
        <button class="link-btn" :disabled="page === 1 || pending" @click="emit('page', false)">
          <ChevronLeft :size="15" />上一页
        </button>
        <span aria-live="polite">第 {{ page }} 页</span>
        <button class="link-btn" :disabled="!more || pending" @click="emit('page', true)">
          下一页<ChevronRight :size="15" />
        </button>
      </div>
    </div>
  </section>
</template>
<style scoped>
.history.panel {
  padding: 14px 15px;
  font-size: 13px;
}
header,
.pagination,
.row-head,
.meta {
  justify-content: space-between;
}
h2 {
  margin-right: auto;
}
.disclose {
  display: none;
}
.filters {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
  margin: 10px 0 12px;
}
.filters select {
  min-width: 0;
  width: 100%;
  color: var(--text);
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 8px;
  padding: 7px;
  cursor: pointer;
  font-size: 13px;
}
.hint {
  padding: 22px 0;
  text-align: center;
}
ol {
  display: grid;
  gap: 6px;
  margin: 0;
  list-style: none;
  padding: 0;
  grid-template-columns: minmax(0, 1fr);
}
.row {
  display: grid;
  gap: 4px;
  width: 100%;
  padding: 10px 12px;
  border-radius: 10px;
  border: 1px solid transparent;
  font-variant-numeric: tabular-nums;
  color: var(--text);
  text-align: left;
}
.row:hover {
  background: var(--canvas);
}
.row[aria-pressed='true'] {
  background: var(--primary-soft);
  border-color: color-mix(in srgb, var(--primary) 35%, transparent);
  color: var(--primary-text);
}
.row-head,
.meta {
  display: flex;
  gap: 4px;
  align-items: center;
  flex-wrap: wrap;
}
.row-head {
  font-weight: 600;
}
.row-head strong {
  font-size: 14px;
  color: var(--ink);
}
.row[aria-pressed='true'] strong {
  color: var(--primary-text);
}
.meta,
.pagination {
  color: var(--muted);
  font-size: 12px;
}
.pagination {
  padding-top: 10px;
  margin-top: 10px;
  border-top: 1px solid var(--line);
}
@media (max-width: 880px) {
  .history.panel {
    padding: 10px 14px;
  }
  .disclose {
    display: inline-flex;
  }
  .disclose[aria-expanded='true'] svg {
    transform: rotate(180deg);
  }
  .entries:not(.show) {
    display: none;
  }
  ol {
    grid-template-columns: repeat(auto-fit, minmax(min(100%, 245px), 1fr));
  }
}
</style>
