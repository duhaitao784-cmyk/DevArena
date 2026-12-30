<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import { ElDialog } from 'element-plus'
import { Check, ChevronLeft, ChevronRight, X } from '@lucide/vue'
import { getReportPage, providers, reportStates, type ReportSummary } from '../api/projectFeedback'
import { ApiError } from '../api/http'
import { useResource } from '../composables/useResource'
import { reportMark } from '../projectFeedback'
import { eventDay, eventTime } from '../projectReview'
import { selectedPair, type SelectedPair } from '../reportComparison'

const props = defineProps<{ projectId: number }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ select: [pair: SelectedPair] }>()
const index = ref(0)
const pages = shallowRef<Awaited<ReturnType<typeof getReportPage>>[]>([])
const picks = ref<string[]>([])
const rows = computed(() => pages.value.flatMap((p) => p.reports))
const current = computed(() => pages.value[index.value])
const pair = computed(() => selectedPair(rows.value, picks.value))
const picked = computed(() => rows.value.filter((r) => picks.value.includes(r.reportId)).reverse())

// 同一次选择沿用一条游标链。返回上一页沿用已加载的顺序，不把后来新增的记录混进来。
watch(
  visible,
  () => {
    index.value = 0
    pages.value = []
    picks.value = []
  },
  { flush: 'sync' },
)
const { data, pending, problem, reload } = useResource(
  () =>
    visible.value && !current.value
      ? { projectId: props.projectId, after: pages.value.at(-1)?.nextAfter ?? undefined }
      : undefined,
  async (query, signal) => {
    const page = await getReportPage(query, signal)
    const ids = new Set(rows.value.map((r) => r.reportId))
    if (page.reports.some((r) => ids.has(r.reportId)) || (query.after && !page.reports.length))
      throw new ApiError('INVALID_RESPONSE', '报告顺序发生变化，请重新打开选择窗口。')
    return page
  },
)
watch(data, (page) => {
  if (page && visible.value) pages.value = [...pages.value, page]
})

function toggle(id: string) {
  if (picks.value.includes(id)) picks.value = picks.value.filter((k) => k !== id)
  else if (picks.value.length < 2) picks.value.push(id)
}
function recent() {
  index.value = 0
  picks.value = rows.value.slice(0, 2).map((r) => r.reportId)
}
function label(row: ReportSummary) {
  const which = !pair.value ? '已选' : pair.value.from === row ? '前一次' : '后一次'
  return which + ' · ' + reportMark(row) + ' 分'
}
function confirm() {
  if (!pair.value || pending.value) return
  emit('select', pair.value)
  visible.value = false
}
</script>
<template>
  <ElDialog
    v-model="visible"
    title="选择两份评审报告"
    class="arena-dialog acceptance-sheet scroll-dialog"
    align-center
    destroy-on-close
    width="610px"
  >
    <div class="ac-row intro">
      <span>可跨页选择，按保存顺序自动排列。</span>
      <button class="link-btn" v-if="rows.length >= 2" :disabled="pending" @click="recent">
        选最近两份
      </button>
    </div>
    <div class="ac-alert" v-if="problem" role="alert">
      <strong>无法读取报告 · {{ problem.code }}</strong>
      <p>{{ problem.message }}</p>
      <button class="link-btn" @click="reload">重新读取本页</button>
    </div>
    <p class="muted" v-else-if="!current" role="status">正在读取评审历史…</p>
    <p class="muted" v-else-if="rows.length < 2">至少需要两份已保存的报告。请先在 AI 评审中生成报告。</p>
    <ul class="choices" v-else aria-label="可选报告">
      <li v-for="row in current.reports" :key="row.reportId">
        <button
          :aria-pressed="picks.includes(row.reportId)"
          :disabled="picks.length === 2 && !picks.includes(row.reportId)"
          @click="toggle(row.reportId)"
        >
          <span class="box"><Check v-if="picks.includes(row.reportId)" :size="15" /></span>
          <span>
            <time :datetime="row.createdAt"
              >{{ eventDay(row.createdAt) }} {{ eventTime(row.createdAt, true) }}</time
            >
            <small>{{ providers[row.provider] }} · {{ row.reportId.slice(0, 8) }}</small>
          </span>
          <span class="mark"
            ><strong>{{ reportMark(row) }} 分</strong><small>{{ reportStates[row.status] }}</small></span
          >
        </button>
      </li>
    </ul>
    <div v-if="index > 0 || current?.nextAfter" class="ac-row pager">
      <button class="link-btn" :disabled="!index" @click="index--">
        <ChevronLeft :size="14" />上一页
      </button>
      <span aria-live="polite">第 {{ index + 1 }} 页</span>
      <button class="link-btn" :disabled="!current?.nextAfter" @click="index++">
        下一页<ChevronRight :size="14" />
      </button>
    </div>
    <template #footer>
      <div class="selections" aria-live="polite">
        <span>已选 {{ picks.length }} / 2</span>
        <button
          v-for="row in picked"
          :key="row.reportId"
          class="remove"
          @click="toggle(row.reportId)"
          :title="eventDay(row.createdAt) + ' ' + eventTime(row.createdAt, true) + ' · ' + row.reportId"
          :aria-label="'移除' + label(row) + '，报告 ' + row.reportId.slice(0, 8)"
        >
          {{ label(row) }}<X :size="14" />
        </button>
      </div>
      <div class="ac-row">
        <button class="btn" @click="visible = false">取消</button>
        <button class="btn primary" :disabled="!pair || pending" @click="confirm">开始对比</button>
      </div>
    </template>
  </ElDialog>
</template>
<style scoped>
.intro,
.pager {
  justify-content: space-between;
  font-size: 13px;
  color: var(--muted);
}
.intro {
  margin-bottom: 10px;
}
.choices {
  padding: 0;
  margin: 0;
  list-style: none;
  display: grid;
  gap: 6px;
}
.choices button {
  width: 100%;
  display: grid;
  grid-template-columns: 18px 1fr auto;
  align-items: center;
  gap: 12px;
  text-align: left;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
  font-size: 14px;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 9px 13px;
}
.choices button:hover:not(:disabled) {
  border-color: var(--primary);
}
.choices button[aria-pressed='true'] {
  border-color: var(--primary);
  background: var(--primary-soft);
}
.choices button:disabled {
  opacity: 1;
  color: var(--muted);
}
small {
  display: block;
  color: var(--muted);
  font-size: 12px;
}
.mark {
  text-align: right;
}
.box {
  width: 18px;
  height: 18px;
  border-radius: 5px;
  display: grid;
  place-items: center;
  box-shadow: inset 0 0 0 1px var(--muted);
}
[aria-pressed='true'] .box {
  background: var(--primary);
  color: white;
  box-shadow: none;
}
.pager {
  margin-top: 10px;
}
.selections,
.remove {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
}
.selections {
  min-height: 30px;
  margin-bottom: 14px;
  flex-wrap: wrap;
  color: var(--muted);
  text-align: left;
}
.remove {
  padding: 5px 8px;
  border-radius: 7px;
  background: var(--primary-soft);
  color: var(--primary-text);
  font-size: 12px;
}
@media (max-width: 520px) {
  .choices button {
    grid-template-columns: 16px minmax(0, 1fr) auto;
    padding: 8px;
    gap: 8px;
    font-size: 12px;
  }
  .box {
    width: 16px;
    height: 16px;
  }
  .mark {
    max-width: 106px;
  }
  .selections span {
    width: 100%;
  }
  .remove {
    padding: 4px 5px;
    gap: 2px;
    text-align: left;
  }
}
</style>
