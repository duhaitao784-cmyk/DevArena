<script setup lang="ts">
import { computed, nextTick, ref, shallowRef, watch } from 'vue'
import { ElDialog } from 'element-plus'
import { BookOpenCheck, ChevronRight, ListChecks, LoaderCircle, Play, RefreshCw } from '@lucide/vue'
import { checks, practiceStates } from '../api/deliveryPerformance'
import {
  currentPractice,
  getNotebook,
  getPracticeRun,
  practiceId,
  practiceSteps,
  runPractice,
  type PracticeItem,
  type PracticeRun,
  type PracticeTarget,
} from '../api/regressions'
import { useResource } from '../composables/useResource'
import { useRunExecution } from '../composables/useRunExecution'
import CopyCode from './CopyCode.vue'
import RegressionReceipt from './RegressionReceipt.vue'
import RegressionChecklist from './RegressionChecklist.vue'
import '../styles/acceptance.css'

const props = defineProps<{
  projectId: number
  initial: Partial<PracticeTarget> & { checklist?: boolean }
  writable: boolean
}>()
const emit = defineEmits<{ close: [] }>()
const visible = ref(true)
const list = ref<HTMLElement>()
const choice = shallowRef<Partial<PracticeTarget>>(props.initial)
const checklist = ref(!!props.initial.checklist)
const sheet = ref<InstanceType<typeof RegressionChecklist>>()
const runId = ref('')
const completed = shallowRef<PracticeRun>()
const {
  data: book,
  problem,
  pending,
  reload,
} = useResource(() => (checklist.value ? undefined : props.projectId), getNotebook)
const items = computed(() => book.value?.items ?? [])
const item = computed(() => {
  const { taskId, check } = choice.value
  if (check) return items.value.find((row) => row.taskId === taskId && row.check === check)
  return items.value.find((row) => row.taskId === taskId) ?? items.value[0]
})
const steps = computed(() => (item.value ? practiceSteps[item.value.check] : []))
const multiple = computed(() => items.value.length > 1 || (items.value.length === 1 && !item.value))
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
} = useRunExecution<PracticeRun>(
  'regression',
  (copy, signal) => getPracticeRun(props.projectId, copy, copy.runId, signal),
  (saved) => {
    completed.value = saved
    reload()
  },
)
const locked = computed(() => running.value || checking.value || !!unconfirmed.value || unknown.value)
const canRun = computed(
  () =>
    !!item.value &&
    !book.value?.unavailable &&
    !book.value?.activeBatchId &&
    props.writable &&
    !locked.value &&
    !launchError.value &&
    !items.value.some((row) => row.latest?.status === 'RUNNING'),
)
const receipt = computed(
  () => unconfirmed.value ?? (unknown.value || running.value ? null : item.value?.latest),
)
const stale = computed(
  () => book.value && item.value?.latest && !currentPractice(book.value, item.value),
)

watch(book, async (value) => {
  if (!value || !item.value) return
  choice.value = { taskId: item.value.taskId, check: item.value.check }
  const showResult = !!completed.value
  completed.value = undefined
  await nextTick()
  if (showResult) result.value?.scrollIntoView({ block: 'nearest' })
  else list.value?.querySelector('[aria-pressed="true"]')?.scrollIntoView({ block: 'nearest' })
})
const result = ref<HTMLElement>()
function single(row?: PracticeItem) {
  if (row) choice.value = { taskId: row.taskId, check: row.check }
  completed.value = undefined
  clearError()
  checklist.value = false
}
function select(row: PracticeItem) {
  if (locked.value || confirming.value) return
  choice.value = { taskId: row.taskId, check: row.check }
  clearError()
}
function refresh() {
  if (locked.value) return
  confirming.value = false
  clearError()
  reload()
}
function start() {
  const current = book.value,
    target = item.value
  if (!confirming.value || !current || !target || !canRun.value) return
  runId.value = practiceId()
  void execute((signal) => runPractice(current, target, runId.value, signal))
}
function lookup() {
  const target = item.value,
    current = book.value
  if (!target || !runId.value || !current) return
  if (unconfirmed.value) return verifyStorage()
  if (unknown.value)
    return recover(async (signal) => {
      const saved = await getPracticeRun(props.projectId, target, runId.value, signal)
      if (!currentPractice(current, target, saved)) throw new Error('回查记录与所选练习不符')
      return saved
    })
}
async function beforeClose(done: () => void) {
  if (sheet.value) {
    if (!sheet.value.busy && (await sheet.value.canLeave())) done()
    return
  }
  if (!running.value && !checking.value && (await canLeave())) done()
}
</script>

<template>
  <ElDialog
    v-model="visible"
    class="arena-dialog acceptance-sheet scroll-dialog"
    :width="checklist || multiple ? '820px' : '640px'"
    title="回归练习"
    align-center
    append-to-body
    :show-close="!running && !checking && !sheet?.busy"
    :close-on-click-modal="!locked && !sheet?.locked"
    :before-close="beforeClose"
    @closed="emit('close')"
  >
    <RegressionChecklist
      v-if="checklist"
      ref="sheet"
      :project-id="projectId"
      :writable="writable"
      @single="single"
    />
    <header v-else class="ac-row toolbar">
      <h3><BookOpenCheck :size="18" />项目错题本</h3>
      <span v-if="book" class="muted small">共 {{ items.length }} 项</span>
      <button
        v-if="book?.summary"
        class="link-btn"
        :disabled="locked || confirming"
        @click="checklist = true"
      >
        <ListChecks :size="15" />回归清单
      </button>
      <button class="link-btn" :disabled="pending || locked || confirming" @click="refresh">
        <RefreshCw :size="15" :class="{ spin: pending }" />刷新错题本
      </button>
    </header>
    <div v-if="!checklist && problem" class="ac-alert" role="alert">
      无法读取错题本。{{ problem.message }}
    </div>
    <p v-else-if="!checklist && pending" role="status">正在核对当前规则和练习进度…</p>
    <RegressionReceipt v-if="!checklist && !book && completed" :latest="completed" />
    <div
      v-if="book?.summary && book.summary.total"
      class="summary"
      :class="{ attention: book.summary.cleanupReviews || book.summary.failed }"
    >
      <strong>已验证 {{ book.summary.verified }} / {{ book.summary.total }} 项</strong>　{{
        book.summary.advice
      }}
    </div>
    <div v-if="book" class="notebook">
      <nav v-if="multiple" aria-label="返工问题" ref="list">
        <button
          v-for="row in items"
          :key="row.taskId + '/' + row.check"
          :aria-pressed="row === item"
          :disabled="locked || confirming"
          @click="select(row)"
        >
          <span class="ac-row">
            <strong>{{ row.checkTitle }}</strong>
            <span class="ac-tag" :class="row.state">{{ practiceStates[row.state] }}</span>
          </span>
          <span>来信 #{{ row.taskId }} · {{ row.fromDays }} → {{ row.toDays }} 天</span>
        </button>
      </nav>
      <article v-if="item">
        <h3>
          {{ item.checkTitle
          }}<span class="ac-tag" :class="item.state">{{ practiceStates[item.state] }}</span>
        </h3>
        <p class="small muted">
          来信 #{{ item.taskId }} · {{ item.title }} · 原上限 {{ item.fromDays }} → {{ item.toDays }} 天
          <span v-if="item.failures"> · 累计失败 {{ item.failures }} 次</span>
        </p>
        <details :key="item.failed.runId" class="proof">
          <summary>
            第 {{ item.failed.attempt }} 次交付未通过
            <template v-if="item.fixed"> · 第 {{ item.fixed.attempt }} 次交付已修复</template>
            <template v-else> · 尚无交付通过记录</template>
          </summary>
          <p>失败报告　{{ item.failed.runId }}</p>
          <p v-if="item.fixed">修复报告　{{ item.fixed.runId }}</p>
        </details>
        <div class="rule">
          <div class="ac-row">
            <strong v-if="book.maxDaysAhead">当前预约上限 {{ book.maxDaysAhead }} 天</strong>
            <span v-if="book.applicationVersion"
              >应用 {{ book.applicationVersion }} · 接入 v{{ book.integrationVersion }}</span
            >
          </div>
          <p v-if="book.maxDaysAhead && book.maxDaysAhead !== item.toDays">
            上限已调整。本次按当前获批规则复测。
          </p>
        </div>
        <div class="ac-row steps" v-if="steps.length" aria-label="复测步骤">
          <template v-for="(step, i) in steps" :key="step">
            <ChevronRight v-if="i" :size="13" />
            <span :class="{ target: step === item.check }">{{ checks[step] }}</span>
          </template>
        </div>
        <p><strong>练习方法</strong>　{{ item.action }}</p>
        <p><strong>核对结果</strong>　{{ item.verify }}</p>
        <div class="execution">
          <p v-if="book.unavailable || !writable" class="ac-alert">
            {{ book.unavailable || '项目当前只读，可查看已保存的练习记录。' }}
          </p>
          <div v-else-if="running" role="status" class="ac-row">
            <LoaderCircle :size="16" class="spin" />正在执行专项复测 · {{ seconds }} 秒，请勿重复提交。
          </div>
          <div v-else-if="unconfirmed || unknown" role="alert" class="ac-alert">
            <strong>{{ unconfirmed ? '练习回执未确认保存' : '本轮复测结果尚未确认' }}</strong>
            <p v-if="unconfirmed">请先下载下方回执。关闭后将丢失临时副本。</p>
            <p v-else>{{ launchError?.message }} 请按原编号回查，避免重复执行。</p>
            <CopyCode :value="runId" label="复制待查编号" />
            <p v-if="lookupError">
              {{ lookupError.status === 404 ? '尚未找到记录，请稍后再查。' : lookupError.message }}
            </p>
            <button class="link-btn" :disabled="checking" @click="lookup">
              {{ checking ? '正在回查…' : '回查练习记录' }}
            </button>
          </div>
          <p v-else-if="launchError" role="alert" class="ac-alert">
            {{ launchError.message }} 请刷新错题本后重试。
          </p>
          <div v-else-if="confirming" class="ac-alert">
            <strong>确认复测「{{ item.checkTitle }}」？</strong>
            <p v-if="item.check === 'OLD_ORDER'">仅读取上次检查连接时的旧单样本，不创建新预约。</p>
            <p v-else-if="steps.length === 1">将向接入的训练应用发送真实查询，不创建新预约。</p>
            <p v-else>
              将向接入的训练应用真实试订，并尝试取消测试预约。请确认应用地址，并在复测后核对清理回执。
            </p>
            <p>练习不调用模型，不计入评分，也不代替平台验收或甲方交付。</p>
            <div class="ac-row buttons">
              <button class="btn" @click="confirming = false">取消复测</button>
              <button class="btn primary" :disabled="!canRun" @click="start">确认执行复测</button>
            </div>
          </div>
          <div v-else class="ac-row">
            <button class="btn primary" :disabled="!canRun" @click="confirming = true">
              <Play :size="15" />执行专项复测
            </button>
            <span class="small muted">{{
              canRun ? '不调用模型，不代替甲方交付。' : '项目有复测进行中，请稍后刷新。'
            }}</span>
          </div>
        </div>
        <div v-if="receipt" ref="result">
          <p v-if="stale && !unconfirmed" class="small warning-text">
            以下是旧回执。交付、规则或接入已变化，请按当前条件重新验证。
          </p>
          <RegressionReceipt :key="receipt.runId" :latest="receipt" :temporary="!!unconfirmed" />
        </div>
      </article>
      <p v-else-if="choice.check" class="ac-alert">这条评审建议对应的错题已不在当前列表，请重新选题。</p>
      <p v-else class="muted">暂无错题。甲方交付中明确失败的检查项会在这里汇总。</p>
    </div>
  </ElDialog>
</template>

<style scoped>
.toolbar {
  margin-bottom: 14px;
}
.toolbar svg,
.target {
  color: var(--primary-text);
}
.toolbar button:first-of-type {
  margin-left: auto;
}
.toolbar button {
  font-size: 13px;
}
.summary {
  margin-bottom: 12px;
  color: var(--muted);
  font-size: 13px;
}
.summary.attention {
  color: var(--warning);
}
.notebook {
  display: flex;
  align-items: flex-start;
  gap: 22px;
}
nav {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 6px;
  flex: 0 0 230px;
  max-height: 55dvh;
  overflow: auto;
  overscroll-behavior: contain;
  position: sticky;
  top: 0;
}
nav button {
  display: grid;
  gap: 5px;
  text-align: left;
  font-size: 12px;
  color: var(--muted);
  background: var(--canvas);
  border: 1px solid transparent;
  border-radius: 10px;
  padding: 10px 12px;
}
nav button:focus-visible {
  outline-offset: -3px;
}
nav strong {
  font-size: 14px;
  color: var(--ink);
}
nav button:hover {
  background: var(--hover);
}
nav button[aria-pressed='true'] {
  background: var(--primary-soft);
  border-color: var(--accent);
}
nav .ac-row {
  justify-content: space-between;
}
article {
  min-width: 0;
  flex: 1;
  font-size: 14px;
}
article p + p {
  margin-top: 5px;
}
.proof {
  font-size: 13px;
  margin-top: 6px;
}
.proof summary {
  cursor: pointer;
  color: var(--primary-text);
}
.proof p {
  user-select: all;
}
.rule {
  padding: 10px 12px;
  border-radius: 9px;
  background: var(--canvas);
  margin: 14px 0 10px;
  font-size: 13px;
}
.rule strong {
  color: var(--ink);
  font-size: 14px;
}
.steps.ac-row {
  font-size: 13px;
  color: var(--muted);
  gap: 4px;
  margin-bottom: 8px;
}
.target {
  font-weight: 600;
}
.execution {
  margin: 16px 0 10px;
}
.buttons {
  margin-top: 10px;
}
@media (max-width: 700px) {
  .notebook {
    display: grid;
    gap: 16px;
    grid-template-columns: minmax(0, 1fr);
  }
  nav {
    position: static;
    max-height: 150px;
  }
  .buttons .btn {
    padding-inline: 11px;
  }
}
</style>
