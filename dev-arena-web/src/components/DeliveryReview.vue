<script setup lang="ts">
import { computed, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import {
  BadgeCheck,
  ChevronLeft,
  ChevronRight,
  Download,
  MessageCircle,
  TriangleAlert,
} from '@lucide/vue'
import { checkLabels, slotText } from '../acceptance'
import { deliveryLabels, feedbackLabels, previousDeliveries, type Delivery } from '../api/deliveries'
import { apiError } from '../api/http'
import type { ClientTask } from '../api/clientTasks'
import { downloadFile } from '../download'
import { outcomes } from '../practice'
import { localTime } from '../projects'
import CleanupReceipt from './CleanupReceipt.vue'

const props = defineProps<{
  task?: ClientTask
  latest: Delivery
  disabled: boolean
  temporary?: boolean
}>()
const emit = defineEmits<{ report: [id: string] }>()
const older = shallowRef<Delivery[]>([])
const index = ref(0)
const current = computed(() => older.value[index.value - 1] ?? props.latest)
const feedback = computed(() => current.value.feedback)
const inspection = computed(() => current.value.inspection)
const passed = computed(() => inspection.value?.checks.filter((c) => c.status === 'PASSED').length ?? 0)
const issue = computed(() =>
  inspection.value?.checks.find((c) => c.status === 'FAILED' || c.status === 'BLOCKED'),
)
const loading = ref(false)
const error = ref('')
let controller: AbortController | undefined

watch(
  () => props.latest.runId,
  () => {
    controller?.abort()
    index.value = 0
    older.value = []
    loading.value = false
    error.value = ''
  },
)
onBeforeUnmount(() => controller?.abort())

async function previous() {
  if (!props.task || loading.value || current.value.attempt <= 1) return
  error.value = ''
  if (index.value === older.value.length) {
    const next = new AbortController()
    controller = next
    loading.value = true
    try {
      const page = await previousDeliveries(props.task, current.value.attempt, next.signal)
      if (next.signal.aborted) return
      older.value = [...older.value, ...page]
    } catch (problem) {
      if (!next.signal.aborted) error.value = apiError(problem).message
      return
    } finally {
      if (!next.signal.aborted) loading.value = false
    }
  }
  index.value++
}
function next() {
  index.value--
  error.value = ''
}
function download() {
  const item = current.value
  downloadFile(
    'delivery-' + item.taskId + '-' + item.attempt + (props.temporary ? '-unconfirmed' : '') + '.json',
    JSON.stringify(item, null, 2),
    'application/json',
  )
}
</script>

<template>
  <section class="review" :class="temporary ? 'BLOCKED' : current.status" aria-label="甲方交付回执">
    <header>
      <strong>第 {{ current.attempt }} 次交付</strong>
      <time :datetime="current.completedAt ?? current.startedAt">{{
        localTime(current.completedAt ?? current.startedAt)
      }}</time>
      <div v-if="task && latest.attempt > 1 && !temporary" class="pager">
        <button
          class="link-btn"
          :disabled="loading || disabled || current.attempt <= 1"
          @click="previous"
        >
          <ChevronLeft :size="15" />上一次
        </button>
        <button class="link-btn" :disabled="loading || disabled || !index" @click="next">
          下一次<ChevronRight :size="15" />
        </button>
      </div>
    </header>
    <p v-if="error" role="alert">{{ error }} 请重新查看上一次交付。</p>
    <div :key="current.attempt" class="record" aria-live="polite">
      <div class="words">
        <div class="line">
          <strong>
            <TriangleAlert v-if="temporary || current.status === 'BLOCKED'" :size="17" />
            <BadgeCheck v-else-if="current.status === 'PASSED'" :size="18" />
            <MessageCircle v-else :size="16" />
            {{ temporary ? '未确认保存 · 检查副本' : '王经理 · ' + deliveryLabels[current.status] }}
          </strong>
          <small v-if="feedback">{{ feedbackLabels[feedback.source] }}</small>
        </div>
        <p v-if="temporary">请先下载副本，核对测试预约。刷新来信后以保存的回执为准。</p>
        <template v-else-if="feedback">
          <p>{{ feedback.message }}{{ feedback.comment }}</p>
          <p v-if="current.status !== 'PASSED'" class="next">{{ feedback.nextStep }}</p>
        </template>
        <p v-else>正在试订并核对清理结果，请稍候，无需重新提交。</p>
      </div>
      <template v-if="inspection">
        <div v-if="issue" class="issue">
          <strong>{{ issue.title }} · {{ checkLabels[issue.status] }}</strong>
          <span>{{ slotText(issue.slot) }}</span>
          <p>
            {{ issue.actual }} · <code>{{ issue.code }}</code>
          </p>
        </div>
        <details>
          <summary>专项检查 · {{ passed }} / {{ inspection.checks.length }} 通过</summary>
          <ol>
            <li v-for="item in inspection.checks" :key="item.id" :class="item.status">
              <div class="line">
                <strong>{{ item.title }}</strong><span>{{ checkLabels[item.status] }}</span>
              </div>
              <small>{{ slotText(item.slot) }} · {{ item.durationMs }} ms</small>
              <p>预期　{{ item.expected }}</p>
              <p>实际　{{ item.actual }}</p>
            </li>
          </ol>
        </details>
        <p class="sample">
          旧单样本 ·
          <template v-if="inspection.existingOrder"
            >第 {{ current.fromDays }} 天，回查与重放{{
              outcomes[inspection.existingOrder]
            }}。来自应用的独立自测。</template
          >
          <template v-else>应用未提供，未验证旧单兼容性。</template>
        </p>
        <CleanupReceipt :receipt="inspection.cleanup" label="专项试订清理回执" />
      </template>
      <div v-else-if="feedback?.focus === 'INTERRUPTED'" class="issue">
        <strong>待核对的试订请求</strong>
        <p>顾客　guest-{{ current.runId }}</p>
        <p>{{ slotText(current.lastDay) }} · client-{{ current.runId }}-last</p>
        <p>{{ slotText(current.outside) }} · client-{{ current.runId }}-outside</p>
      </div>
      <div class="links">
        <button class="link-btn" :disabled="disabled" @click="emit('report', current.runId)">
          平台报告 · {{ current.runId.slice(0, 8) }}
        </button>
        <small>应用 {{ current.applicationVersion }} · 接入 v{{ current.integrationVersion }}</small>
        <button v-if="feedback" class="link-btn" @click="download">
          <Download :size="14" />下载回执
        </button>
      </div>
    </div>
  </section>
</template>

<style scoped>
.review {
  --mark: var(--primary-text);
  --wash: var(--primary-soft);
  display: grid;
  gap: 10px;
  margin: 14px 0;
  min-width: 0;
  color: var(--text);
  font-size: 14px;
  line-height: 1.6;
  overflow-wrap: anywhere;
}
.review.PASSED {
  --mark: var(--success);
  --wash: var(--success-soft);
}
.review.BLOCKED {
  --mark: var(--warning);
  --wash: var(--warning-soft);
}
header,
.line,
.pager,
.line strong,
.link-btn,
.links,
:deep(.ac-row) {
  display: flex;
  align-items: center;
  gap: 5px 10px;
  flex-wrap: wrap;
}
header > strong {
  color: var(--ink);
  font-size: 15px;
}
.pager,
.links button:last-child {
  margin-left: auto;
}
.link-btn,
.line strong {
  gap: 5px;
}
time,
small,
.sample,
.links,
.pager {
  color: var(--muted);
  font-size: 13px;
}
.record {
  display: grid;
  gap: 9px;
  min-width: 0;
}
.words {
  background: var(--wash);
  border: 1px solid color-mix(in srgb, var(--mark) 18%, transparent);
  padding: 12px 16px;
  border-radius: 12px;
}
.words .line strong {
  color: var(--mark);
}
.line {
  justify-content: space-between;
}
.words p {
  color: var(--ink);
  font-size: 15px;
  margin-top: 5px;
}
.words .next {
  font-size: 14px;
  color: var(--text);
}
.issue {
  padding: 0 12px;
  border-left: 3px solid var(--mark);
  font-size: 13px;
}
.issue span {
  color: var(--muted);
  margin-left: 8px;
}
[role='alert'],
.issue strong,
.issue code {
  color: var(--warning);
}
details {
  border-radius: 10px;
  border: 1px solid var(--line);
}
summary {
  padding: 8px 12px;
  cursor: pointer;
  color: var(--ink);
  font-weight: 600;
}
ol {
  list-style: none;
  padding: 0 12px;
  margin: 0;
}
li {
  padding: 8px 0;
  border-top: 1px solid var(--line);
  font-size: 13px;
}
li strong {
  color: var(--ink);
}
li.PASSED span {
  color: var(--success);
}
li.SKIPPED span {
  color: var(--muted);
}
li.FAILED span,
li.BLOCKED span {
  color: var(--warning);
}
@media (max-width: 540px) {
  .pager {
    width: 100%;
    justify-content: space-between;
  }
  .words {
    padding: 10px 12px;
  }
  .words p {
    font-size: 14px;
  }
  .issue span {
    display: block;
    margin: 0;
  }
  .links button:last-child {
    margin-left: 0;
  }
}
</style>
