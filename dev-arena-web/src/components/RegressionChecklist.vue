<script setup lang="ts">
import { computed, nextTick, ref, shallowRef, watch } from 'vue'
import { ArrowLeft, ArrowRight, History, ListChecks, LoaderCircle, Play, RefreshCw } from '@lucide/vue'
import { riskLabels } from '../api/deliveryPerformance'
import { apiError } from '../api/http'
import { getNotebook, needsCleanup, practiceSteps, type PracticeItem } from '../api/regressions'
import {
  batchLimit,
  getBatch,
  prepareBatch,
  runBatch,
  targetKey,
  type Batch,
  type BatchSubmission,
} from '../api/regressionBatches'
import { useResource } from '../composables/useResource'
import { useRunExecution } from '../composables/useRunExecution'
import BatchHistory from './BatchHistory.vue'
import BatchReceipt from './BatchReceipt.vue'
import CopyCode from './CopyCode.vue'
import RegressionRisk from './RegressionRisk.vue'

const props = defineProps<{ projectId: number; writable: boolean }>()
const emit = defineEmits<{ single: [item?: PracticeItem] }>()
const { data: book, problem, pending, reload } = useResource(() => props.projectId, getNotebook)
const selection = ref<string[]>([])
const selectionRows = computed(() => {
  const byId = new Map(book.value?.items.map((row) => [targetKey(row), row]))
  return selection.value.map((key) => byId.get(key)!).filter(Boolean)
})
const mayBook = computed(() => selectionRows.value.some((row) => practiceSteps[row.check].length > 1))
const cleanupConfirmed = ref(false)
const history = ref(false)
const historical = shallowRef<Batch>()
const saved = shallowRef<Batch>()
const submitted = shallowRef<BatchSubmission>()
const receipt = ref<HTMLElement>()
function reveal() {
  nextTick(() => {
    receipt.value?.focus({ preventScroll: true })
    receipt.value?.scrollIntoView({ block: 'nearest' })
  })
}
function show(batch: Batch) {
  saved.value = batch
  if (batch.status !== 'RUNNING') reload()
  reveal()
}
const {
  confirming,
  running,
  checking,
  seconds,
  unconfirmed,
  launchError,
  lookupError,
  unknown,
  execute,
  recover,
  verifyStorage,
  clearError,
  canLeave,
} = useRunExecution<Batch>(
  'regression',
  (copy, signal) => getBatch(props.projectId, copy.batchId, signal),
  show,
)
const busy = computed(() => running.value || checking.value)
const locked = computed(() => busy.value || !!unconfirmed.value || unknown.value)
defineExpose({ busy, locked, canLeave })

// 发起一次 POST 后只按编号读取进度。断线和保存不确定时停下，由学员手动回查。
const observing = computed(() => {
  if (running.value) return submitted.value?.data.batchId
  if (locked.value) return
  if (saved.value?.status === 'RUNNING') return saved.value.batchId
  return book.value?.activeBatchId
})
const refreshProgress = ref(0)
const progressError = ref('')
const progress = shallowRef<Batch>()
watch([observing, refreshProgress], ([id], _, cleanup) => {
  progress.value = undefined
  progressError.value = ''
  if (!id) return
  const controller = new AbortController()
  const { signal } = controller
  let timer: number
  let remaining = 90
  async function read(batchId: string) {
    try {
      const input = submitted.value?.data.batchId === batchId ? submitted.value : undefined
      const batch = await getBatch(props.projectId, batchId, signal, input)
      if (signal.aborted) return
      progress.value = batch
      if (batch.status !== 'RUNNING') {
        if (!running.value) show(batch)
        return
      }
      if (--remaining) timer = window.setTimeout(read, 2500, batchId)
      else progressError.value = '等待时间较长，已暂停自动回查。'
    } catch (error) {
      if (!signal.aborted) progressError.value = apiError(error).message
    }
  }
  timer = window.setTimeout(read, running.value ? 2000 : 0, id)
  cleanup(() => {
    controller.abort()
    window.clearTimeout(timer)
  })
})
const current = computed(() =>
  history.value ? historical.value : (unconfirmed.value ?? progress.value ?? saved.value),
)
const open = computed(() => !locked.value && !confirming.value && !observing.value)
const available = computed(() => !!book.value?.summary && !book.value.unavailable && props.writable)
const canSelect = computed(
  () =>
    open.value &&
    available.value &&
    !launchError.value &&
    !book.value?.items.some((row) => row.latest?.status === 'RUNNING'),
)
const canConfirm = computed(
  () =>
    available.value &&
    !locked.value &&
    !observing.value &&
    selectionRows.value.length > 0 &&
    (!book.value?.summary?.cleanupReviews || cleanupConfirmed.value),
)
function choose(all = false) {
  selection.value = (book.value?.items ?? [])
    .filter((row) => all || row.risk !== 'VERIFIED')
    .slice(0, batchLimit)
    .map(targetKey)
}
watch(book, (value) => {
  if (value) {
    choose()
    if (saved.value) reveal()
  }
})
function refresh() {
  if (!open.value) return
  clearError()
  history.value = false
  saved.value = undefined
  reload()
}
function selectBatch(batch: Batch, focus: boolean) {
  historical.value = batch
  if (focus) reveal()
}
function toggleHistory() {
  history.value = !history.value
  historical.value = undefined
}
function confirmBatch() {
  cleanupConfirmed.value = false
  confirming.value = true
}
function start() {
  const source = book.value
  if (!confirming.value || !canConfirm.value || !source) return
  saved.value = undefined
  submitted.value = undefined
  void execute((signal) => {
    const input = prepareBatch(source, selectionRows.value)
    submitted.value = input
    return runBatch(input, signal)
  })
}
function lookup() {
  if (unconfirmed.value) return verifyStorage()
  const input = submitted.value
  if (unknown.value && input)
    return recover((signal) => getBatch(input.projectId, input.data.batchId, signal, input))
}
</script>
<template>
  <section class="checklist" aria-label="回归清单">
    <header class="ac-row">
      <h3><ListChecks :size="18" />回归清单</h3>
      <button class="link-btn" :disabled="locked || confirming" @click="emit('single')">
        <ArrowLeft :size="14" />单题练习
      </button>
      <button class="link-btn" :disabled="!open" :aria-expanded="history" @click="toggleHistory">
        <History :size="15" />批次历史
      </button>
      <button class="link-btn" :disabled="!open || pending" @click="refresh">
        <RefreshCw :size="15" :class="{ spin: pending }" />刷新清单
      </button>
    </header>
    <BatchHistory
      v-if="history"
      :project-id="projectId"
      :current="historical?.batchId"
      @select="selectBatch"
    />
    <p v-else-if="problem" role="alert" class="ac-alert">无法核对回归清单。{{ problem.message }}</p>
    <p v-else-if="!book" role="status">正在核对当前规则和练习进度…</p>
    <p v-else-if="!book.summary" class="ac-alert">当前服务暂不支持批量复测，可返回单题练习。</p>
    <template v-else>
      <RegressionRisk :summary="book.summary" label="当前回归风险" />
      <div class="ac-row muted">
        <strong v-if="book.maxDaysAhead">当前预约上限 {{ book.maxDaysAhead }} 天</strong>
        <span v-if="book.applicationVersion"
          >应用 {{ book.applicationVersion }} · 接入 v{{ book.integrationVersion }}</span
        >
      </div>
      <div v-if="book.items.length && !confirming && !locked && !observing">
        <div v-if="available" class="ac-row tools">
          <strong>已选 {{ selection.length }} / {{ book.items.length }} 项</strong>
          <button class="link-btn" :disabled="!canSelect" @click="choose()">选择未验证项</button>
          <button class="link-btn" :disabled="!canSelect" @click="choose(true)">
            {{ book.items.length > batchLimit ? '选择前 ' + batchLimit + ' 项' : '全选' }}
          </button>
          <button class="link-btn" :disabled="!canSelect || !selection.length" @click="selection = []">
            清空选择
          </button>
        </div>
        <p v-if="book.items.length > batchLimit" class="muted">
          每批最多 {{ batchLimit }} 项，按勾选顺序执行。
        </p>
        <ol aria-label="选择复测项目" class="tasks">
          <li
            v-for="row in book.items"
            :key="targetKey(row)"
            :class="{ chosen: available && selection.includes(targetKey(row)) }"
          >
            <label>
              <input
                v-if="available"
                type="checkbox"
                :aria-label="row.checkTitle + ' · 来信 #' + row.taskId"
                v-model="selection"
                :value="targetKey(row)"
                :disabled="
                  !canSelect || (selection.length >= batchLimit && !selection.includes(targetKey(row)))
                "
              />
              <span>
                <strong>{{ row.checkTitle }}</strong>
                <span class="muted">来信 #{{ row.taskId }} · {{ row.title }}</span>
              </span>
            </label>
            <div class="ac-row markers">
              <span v-if="row.risk" class="ac-tag" :class="row.risk">{{ riskLabels[row.risk] }}</span>
              <span v-if="row.latest && row.risk === 'PENDING'" class="warning-text">旧结论</span>
              <span v-if="row.failures" :class="{ 'warning-text': row.failures >= 2 }"
                >累计失败 {{ row.failures }} 次</span
              >
              <span v-if="needsCleanup(row.latest)" class="warning-text">清理待核实</span>
            </div>
            <button
              class="link-btn"
              :aria-label="'查看单题 · ' + row.checkTitle + ' · 来信 #' + row.taskId"
              @click="emit('single', row)"
            >
              查看单题<ArrowRight :size="13" />
            </button>
          </li>
        </ol>
      </div>
      <div v-if="running || observing" class="progress" role="status">
        <div class="ac-row">
          <LoaderCircle class="spin" :size="16" />正在批量复测<span v-if="running"
            >· {{ seconds }} 秒</span
          >，请勿重复提交。
        </div>
        <CopyCode v-if="observing" :value="observing" label="复制进行中批次编号" />
        <p v-if="progressError" class="warning-text">
          {{ progressError }} <button class="link-btn" @click="refreshProgress++">回查批次记录</button>
        </p>
      </div>
      <div v-else-if="unknown || unconfirmed" class="ac-alert" role="alert">
        <strong>{{ unconfirmed ? '批次回执未确认保存' : '本批次结果尚未确认' }}</strong>
        <p v-if="unconfirmed">请先下载临时批次回执，核对试订与清理结果。关闭后将丢失临时副本。</p>
        <p v-else>{{ launchError?.message }} 请按原编号回查，避免重复试订。</p>
        <CopyCode v-if="submitted" :value="submitted.data.batchId" label="复制待查批次编号" />
        <p v-if="lookupError">
          {{ lookupError.status === 404 ? '尚未找到批次，请稍后再查。' : lookupError.message }}
        </p>
        <button class="link-btn" :disabled="checking" @click="lookup">
          {{ checking ? '回查中…' : '回查批次记录' }}
        </button>
      </div>
      <p v-else-if="launchError" role="alert" class="ac-alert">
        {{ launchError.message }} 请刷新清单后重新选题。
      </p>
      <p v-else-if="!available" class="ac-alert">
        {{ book.unavailable || '项目当前只读，可查看批次历史。' }}
      </p>
      <div v-else-if="confirming" class="ac-alert confirmation">
        <strong>确认依次复测以下 {{ selectionRows.length }} 项？</strong>
        <ol>
          <li v-for="row in selectionRows" :key="targetKey(row)">
            {{ row.checkTitle }} · 来信 #{{ row.taskId }}
          </li>
        </ol>
        <p v-if="mayBook">将在训练应用中真实试订并尝试取消，请在结束后核对清理回执。</p>
        <p v-else>仅执行所选查询或读取旧单样本，不创建测试预约。</p>
        <p>业务失败会继续下一项。清理存疑、执行中断、审批或接入变化时会暂停，剩余项不会自动重试。</p>
        <p>不调用模型，不计分，不消耗平台验收报告，也不会自动交付。</p>
        <label v-if="book.summary.cleanupReviews">
          <input type="checkbox" v-model="cleanupConfirmed" />我已核对上次试订和清理结果
        </label>
        <div class="ac-row buttons">
          <button class="btn" @click="confirming = false">取消批量复测</button>
          <button class="btn primary" :disabled="!canConfirm" @click="start">确认批量复测</button>
        </div>
      </div>
      <div v-else-if="book.items.length" class="ac-row buttons">
        <button
          class="btn primary"
          :disabled="!canSelect || !selectionRows.length"
          @click="confirmBatch"
        >
          <Play :size="15" />批量复测
        </button>
        <span class="muted">{{
          canSelect ? '按勾选顺序执行，不影响交付资格。' : '有单题复测进行中，请稍后刷新。'
        }}</span>
      </div>
    </template>
    <div v-if="current && !confirming" ref="receipt" tabindex="-1">
      <BatchReceipt
        :key="current.batchId"
        :batch="current"
        :temporary="!!unconfirmed"
        :historical="history"
      />
    </div>
  </section>
</template>
<style scoped>
.checklist {
  font-size: 13px;
}
header {
  margin-bottom: 12px;
}
h3 {
  margin-right: auto;
}
h3 svg,
.progress {
  color: var(--primary-text);
}
.progress,
.ac-alert,
.buttons,
.tools {
  margin-block: 12px;
}
.tools strong {
  margin-right: auto;
}
.tasks {
  display: grid;
  gap: 5px;
  max-height: 37dvh;
  padding: 2px;
  margin: 5px 0;
  list-style: none;
  overflow-y: auto;
}
.tasks li,
label {
  display: flex;
  align-items: center;
  gap: 8px;
}
.tasks li {
  flex-wrap: wrap;
  border-radius: 9px;
  border: 1px solid var(--line);
  padding: 8px 12px;
}
.tasks .chosen {
  border-color: color-mix(in srgb, var(--accent) 42%, var(--line));
  background: var(--primary-soft);
}
.tasks label {
  min-width: 0;
  flex: 1 1 190px;
}
label:has(input) {
  cursor: pointer;
}
input {
  flex: none;
  accent-color: var(--primary);
  width: 16px;
  height: 16px;
}
.tasks strong {
  display: block;
  color: var(--ink);
  font-size: 14px;
}
.tasks button {
  margin-left: auto;
}
.confirmation ol {
  max-height: 19dvh;
  overflow-y: auto;
  padding-left: 22px;
  margin-block: 8px;
}
.confirmation label {
  margin-block: 10px;
  font-weight: 600;
}
[tabindex='-1'] {
  outline: none;
}
@media (max-width: 560px) {
  header {
    justify-content: space-between;
  }
  h3 {
    flex-basis: 100%;
  }
  .tasks label {
    flex-basis: 100%;
  }
  .buttons .btn {
    padding-inline: 10px;
  }
}
</style>
