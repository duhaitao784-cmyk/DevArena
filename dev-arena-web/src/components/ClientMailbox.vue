<script setup lang="ts">
import { computed, defineAsyncComponent, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { ElDialog, ElMessage } from 'element-plus'
import {
  ArrowRight,
  Check,
  ChevronRight,
  Mail,
  MessageCircle,
  RefreshCw,
  LoaderCircle,
} from '@lucide/vue'
import { apiError } from '../api/http'
import { getNotebook } from '../api/regressions'
import { useResource } from '../composables/useResource'
import { parseDelivery, type Delivery } from '../api/deliveries'
import {
  closedTask,
  contactClient,
  deliverTask,
  taskStages,
  type ClientTask,
  type TaskStage,
} from '../api/clientTasks'
import { requestCode, type ChangeTarget } from '../changes'
import { bundledDemo, javaPractice, scenes } from '../content'
import { localTime } from '../projects'
import type { Requirement } from '../requirements'
import ClientRequirementPicker from './ClientRequirementPicker.vue'
import DeliveryReview from './DeliveryReview.vue'
import RegressionRisk from './RegressionRisk.vue'
import DemoBookingGuide from './DemoBookingGuide.vue'
import PixelAvatar from './PixelAvatar.vue'
const ChangeProposal = defineAsyncComponent(() => import('./ChangeProposal.vue'))

const props = defineProps<{
  letters: ClientTask[]
  writable: boolean
  busy: boolean
  pending: boolean
  error?: string
}>()
const emit = defineEmits<{
  contact: [sessionId: string]
  reload: []
  refresh: []
  changes: [target: ChangeTarget]
  requirements: []
  coverage: [requirementId: number]
  acceptance: [runId?: string]
  practice: [target: { taskId: number; checklist: boolean }]
}>()
const latest = computed(() => props.letters[0])
const selected = ref<number>()
const received = shallowRef<ClientTask>()
const unconfirmed = shallowRef<Delivery>()
const temporary = computed(() =>
  unconfirmed.value?.taskId === selected.value ? unconfirmed.value : undefined,
)
const letter = computed(() => received.value ?? props.letters.find((row) => row.id === selected.value))
const live = ref(false)
const displayedReceipt = computed(() => temporary.value ?? letter.value?.lastDelivery)
const inspecting = ref(false)
const visible = ref(false)
const polls = ref(0)
const pollingLimit = 60
const picking = ref(false)
const proposal = shallowRef<Requirement>()
const saving = ref(false)
const problem = ref('')
const locked = computed(
  () => props.busy || props.pending || saving.value || !!props.error || !!problem.value,
)
const canDraft = computed(
  () => letter.value && ['RECEIVED', 'CLARIFIED', 'REJECTED'].includes(letter.value.stage),
)
const approved = computed(() => letter.value?.requestStatus === 'APPROVED')
const ready = computed(() => !!letter.value?.deliveryRunId)
// 旧来信只带最近的回执。刷新错题本时再核实历次返工，不把一次阻塞当成错题。
const canPractice = computed(
  () =>
    letter.value &&
    ['READY', 'REWORK', 'RETEST', 'BLOCKED'].includes(letter.value.stage) &&
    props.letters.some(
      ({ lastDelivery }) =>
        lastDelivery && (lastDelivery.status === 'REWORK' || lastDelivery.attempt > 1),
    ),
)
// 只有准备交付且可能有错题时才读取。提示失败不影响已有交付资格。
const {
  data: notebook,
  problem: practiceProblem,
  pending: readingPractice,
} = useResource(
  () =>
    visible.value && canPractice.value && !temporary.value && !inspecting.value && !props.pending
      ? letter.value?.projectId
      : undefined,
  getNotebook,
)
const mapped = computed(
  () => ready.value || ['RETEST', 'REVIEWING', 'REWORK', 'BLOCKED'].includes(letter.value?.stage ?? ''),
)
const hints: Record<TaskStage, string> = {
  RECEIVED: '可以先追问王经理，也可以直接拟写变更申请。批准前现行规则不变。',
  CLARIFIED: '已保存专属会话的问答。请核对原需求，写明变更原因和影响。',
  PENDING: '请核对影响分析和新上限。批准后，本项目才会按新规则验收。',
  REJECTED: '上次申请已驳回，现行规则不变。请查看驳回理由，再修订方案。',
  MAPPING: '新规则已生效。请为新版需求同时关联「预约窗口末日」和「超出预约窗口」两项边界用例。',
  RETEST:
    '请修改预约系统，重新检查连接并验收。全部用例和应用提供的自测都要通过，还要确认测试预约已清理。',
  READY: '平台验收已通过。交付后，王经理会用新规则试订，核对最后一天、超限日期和重复提交。',
  REVIEWING: '王经理正在验收这次交付，完成后会显示结果。',
  REWORK: '请根据反馈修复应用，检查连接并复测。新的合格报告可以再次交付。',
  BLOCKED: '本轮没有确认交付。请先核实检查和清理情况，重新验收后再提交。',
  DELIVERED: '王经理已收到本次交付。以下记录保留了当时的变更申请和验收报告。',
  SUPERSEDED: '另一项预约规则已生效，这封来信保留供复盘。',
}
const steps = computed(() => {
  const stage = letter.value?.stage
  return [
    { name: '沟通（选做）', done: letter.value?.hasReply, current: stage === 'RECEIVED' },
    {
      name: '提出申请',
      done: !!letter.value?.requestId && stage !== 'REJECTED',
      current: canDraft.value && stage !== 'RECEIVED',
    },
    { name: '审批生效', done: approved.value, current: stage === 'PENDING' },
    { name: '关联边界', done: mapped.value, current: stage === 'MAPPING' },
    {
      name: '重新验收',
      done: ready.value || stage === 'REVIEWING',
      current: stage === 'RETEST' || stage === 'REWORK' || stage === 'BLOCKED',
    },
    { name: '交付', done: stage === 'DELIVERED', current: stage === 'READY' || stage === 'REVIEWING' },
  ]
})

// 保留正在查看的回执。下一封到达时只更新列表，不跳走或替学员发消息。
function open(id?: number) {
  if (!props.letters.some((row) => row.id === id)) {
    emit('reload')
    ElMessage.info('正在刷新来信，请稍后再查看')
    return
  }
  if (selected.value !== id) {
    received.value = undefined
    problem.value = ''
  }
  selected.value = id
  live.value = false
  polls.value = 0
  picking.value = false
  visible.value = true
}
defineExpose({ open })
watch(
  () => props.letters,
  () => {
    problem.value = ''
    received.value = undefined
    live.value = false
    const copy = unconfirmed.value
    if (copy) {
      const saved = props.letters.find((row) => row.id === copy.taskId)?.lastDelivery
      if (saved && saved.status !== 'REVIEWING' && saved.attempt >= copy.attempt)
        unconfirmed.value = undefined
    }
    if (!letter.value) visible.value = false
    if (!canDraft.value) picking.value = false
  },
)
// 回到进行中的交付时只轮询来信，绝不重发交付请求。断网后交由学员手动刷新。
watch(
  () => [visible.value, letter.value?.stage, props.pending, props.error, saving.value] as const,
  ([shown, stage, pending, error, working], _, onCleanup) => {
    if (!shown || stage !== 'REVIEWING' || pending || error || working) return
    if (polls.value >= pollingLimit) return
    const timer = window.setTimeout(() => {
      polls.value++
      emit('reload')
    }, 2500)
    onCleanup(() => window.clearTimeout(timer))
  },
)
function choose(item: Requirement) {
  if (locked.value || !canDraft.value || !props.writable) return
  visible.value = false
  proposal.value = item
}
function changes(target: ChangeTarget) {
  visible.value = false
  proposal.value = undefined
  emit('changes', target)
}
function requirements() {
  visible.value = false
  emit('requirements')
}
function coverage(requirementId: number) {
  visible.value = false
  emit('coverage', requirementId)
}
function acceptance(runId?: string) {
  visible.value = false
  emit('acceptance', runId)
}
function practice(taskId: number, checklist = false) {
  visible.value = false
  emit('practice', { taskId, checklist })
}
function reloadProposal() {
  proposal.value = undefined
  emit('reload')
}
let active = true
onBeforeUnmount(() => {
  active = false
})
async function act(action: 'contact' | 'deliver') {
  const task = letter.value
  if (!task || locked.value) return
  if (action === 'contact' && task.sessionId) {
    visible.value = false
    emit('contact', task.sessionId)
    return
  }
  if (!props.writable || closedTask(task)) return
  saving.value = true
  inspecting.value = action === 'deliver'
  try {
    if (action === 'contact') {
      const session = await contactClient(task)
      if (!active) return
      visible.value = false
      emit('contact', session.sessionId)
    } else {
      const result = await deliverTask(task, live.value)
      if (!active) return
      received.value = result
      if (result.stage === 'DELIVERED') ElMessage.success('王经理已验收通过，交付回执已保存')
      else if (result.stage === 'REWORK') ElMessage.warning('王经理提出了返工意见，请查看交付回执')
      else ElMessage.info('交付尚未确认，请查看来信里的最新进度')
    }
    emit('reload')
  } catch (error) {
    if (active) {
      const failure = apiError(error)
      problem.value = failure.message
      if (action === 'deliver' && failure.code === 'DELIVERY_SAVE_FAILED') {
        try {
          const data = failure.data as { receipt?: unknown }
          const copy = parseDelivery(data.receipt, task)
          if (
            copy.runId === task.deliveryRunId &&
            copy.attempt === (task.lastDelivery?.attempt ?? 0) + 1 &&
            copy.feedback
          )
            unconfirmed.value = copy
        } catch {
          /* 未核实的回执不展示 */
        }
      }
    }
  } finally {
    inspecting.value = false
    saving.value = false
  }
}
</script>

<template>
  <aside v-if="latest || error" class="panel mailbox" aria-label="王经理来信" aria-live="polite">
    <template v-if="error">
      <span>暂时无法读取王经理来信。{{ error }}</span>
      <button class="link-btn" :disabled="pending" @click="emit('reload')">刷新来信</button>
    </template>
    <template v-else-if="latest">
      <PixelAvatar kind="study-room" />
      <div class="subject">
        <div class="row">
          <strong><Mail :size="15" />王经理来信</strong>
          <span
            class="state"
            :class="{
              done: closedTask(latest),
              attention: latest.stage === 'REWORK' || latest.stage === 'BLOCKED',
            }"
            >{{ taskStages[latest.stage] }}</span
          >
        </div>
        <div class="row">
          {{ latest.title }}
          <span class="window"
            >{{ latest.fromDays }} 天 <ArrowRight :size="14" /> {{ latest.toDays }} 天</span
          >
        </div>
      </div>
      <button class="btn" :disabled="busy || saving" @click="open(latest.id)">
        {{ closedTask(latest) ? '查看记录' : '查看任务' }}<ChevronRight :size="15" />
      </button>
    </template>
  </aside>
  <ElDialog
    v-if="letter"
    v-model="visible"
    class="arena-dialog delivery-dialog"
    width="700px"
    align-center
    destroy-on-close
    :show-close="!saving"
    :close-on-click-modal="!saving"
    :close-on-press-escape="!saving"
    :title="picking ? '选择要变更的需求' : '王经理来信'"
  >
    <div class="body">
      <article v-if="!letter.lastDelivery && !temporary" class="note">
        <header class="row">
          <PixelAvatar kind="study-room" />
          <div>
            <h3>{{ letter.title }}</h3>
            <small
              >王经理 · {{ scenes['study-room'].role }} ·
              <time :datetime="letter.createdAt">{{ localTime(letter.createdAt) }}</time></small
            >
          </div>
        </header>
        <p>{{ letter.message }}</p>
      </article>
      <details v-else class="original">
        <summary>{{ letter.title }} · 查看原信</summary>
        <p>{{ letter.message }}</p>
      </details>
      <p v-if="problem || error" class="warning" role="alert">
        {{ problem || error }} 请刷新任务，核对最新进度后再操作。
        <button class="link-btn" :disabled="pending" @click="emit('reload')">刷新任务</button>
      </p>
      <ClientRequirementPicker
        v-if="picking"
        :project-id="letter.projectId"
        :disabled="locked || !writable"
        @pick="choose"
        @requirements="requirements"
      />
      <template v-else>
        <div class="row progress">
          <strong>预约上限 {{ letter.fromDays }} 天 → {{ letter.toDays }} 天</strong>
          <span class="state" :class="{ done: closedTask(letter) }">{{ taskStages[letter.stage] }}</span>
          <button
            class="icon-btn"
            title="刷新进度"
            aria-label="刷新进度"
            :disabled="saving || pending"
            @click="emit('reload')"
          >
            <RefreshCw :size="15" />
          </button>
        </div>
        <ol v-if="letter.stage !== 'SUPERSEDED'" aria-label="任务进度">
          <li
            v-for="(step, i) in steps"
            :key="step.name"
            :class="{ complete: step.done }"
            :aria-current="step.current ? 'step' : undefined"
          >
            <span :aria-label="step.done ? '已完成' : '未完成'" role="img"
              ><Check v-if="step.done" :size="14" :stroke-width="3" /><template v-else>{{
                i + 1
              }}</template></span
            >
            {{ step.name }}
          </li>
        </ol>
        <DeliveryReview
          v-if="displayedReceipt"
          :key="letter.id"
          :task="letter"
          :latest="displayedReceipt"
          :temporary="!!temporary"
          :disabled="busy || saving"
          @report="acceptance"
        />
        <p v-if="letter.stage === 'REVIEWING' && polls >= pollingLimit" role="alert" class="warning">
          等待时间较长，已暂停自动刷新。请稍后刷新进度。如果后端中断，请在恢复后核对试订记录，不要重复下单。
        </p>
        <p
          v-else-if="!inspecting && !temporary && !(letter.stage === 'DELIVERED' && letter.lastDelivery)"
        >
          {{ hints[letter.stage] }}
        </p>
        <p v-if="inspecting" role="status" class="working">
          <LoaderCircle :size="17" class="spin" />王经理正在试订并核对结果，请稍候…
        </p>
        <div v-if="canPractice && !temporary && !inspecting" class="practice">
          <RegressionRisk v-if="notebook?.summary" :summary="notebook.summary" label="交付前回归风险" />
          <p v-else-if="readingPractice" class="hint" role="status">正在核对回归清单…</p>
          <p v-else-if="practiceProblem" class="warning">暂时无法读取回归风险，请稍后刷新进度。</p>
          <p v-else class="hint">如有返工项，可按当前规则复测。</p>
          <div class="row">
            <span>练习不影响交付资格。</span>
            <button class="link-btn" :disabled="locked" @click="practice(letter.id)">
              交付前复习<ArrowRight :size="15" />
            </button>
            <button
              v-if="notebook?.summary"
              class="btn"
              :disabled="locked"
              @click="practice(letter.id, true)"
            >
              回归清单
            </button>
          </div>
        </div>
        <div v-if="!inspecting && letter.stage === 'READY' && writable && !temporary" class="trial">
          <strong>本次将创建并清理测试预约</strong>
          <p>请确认接入的是训练应用。仅使用本地反馈时不会调用模型。</p>
          <label v-if="!bundledDemo">
            <input type="checkbox" v-model="live" :disabled="locked" />
            请真实模型补充意见（可选，可能计费）
          </label>
          <p v-if="live">仅发送本轮业务结论和措辞选项。最多调用一次，失败时保留本地反馈。</p>
        </div>
        <DemoBookingGuide
          v-if="
            bundledDemo &&
            !javaPractice &&
            writable &&
            !temporary &&
            ['RETEST', 'REWORK'].includes(letter.stage)
          "
          :key="letter.id"
          :from-days="letter.fromDays"
          :to-days="letter.toDays"
          :rework="!!letter.lastDelivery"
        />
        <p v-if="!writable" class="hint">本项目当前只读，可查看已有记录。</p>
        <p v-if="letter.deliveredAt" class="receipt">
          已交付于 {{ localTime(letter.deliveredAt)
          }}<span v-if="!letter.lastDelivery"> · 旧版记录未进行专项验收</span>
        </p>
        <div class="row proof">
          <button class="link-btn" :disabled="busy || saving" @click="acceptance(letter.baselineRunId)">
            来信前的验收
          </button>
          <button
            v-if="letter.requestId"
            class="link-btn"
            :disabled="busy || saving"
            @click="changes({ requestId: letter.requestId, requirementId: letter.requirementId })"
          >
            {{ requestCode(letter.requestId) }} · 申请详情
          </button>
          <button
            v-if="letter.deliveryRunId && (!letter.deliveredAt || !letter.lastDelivery)"
            class="link-btn"
            :disabled="busy || saving"
            :title="letter.deliveryRunId"
            @click="acceptance(letter.deliveryRunId)"
          >
            交付报告 · {{ letter.deliveryRunId.slice(0, 8) }}
          </button>
        </div>
        <nav v-if="letters.length > 1" aria-label="其他来信">
          <strong>其他来信</strong>
          <template v-for="row in letters" :key="row.id">
            <button v-if="row.id !== letter.id" :disabled="saving" @click="open(row.id)">
              {{ row.title }}<span>{{ taskStages[row.stage] }}<ChevronRight :size="14" /></span>
            </button>
          </template>
        </nav>
      </template>
    </div>
    <template #footer>
      <div class="actions">
        <button v-if="picking" class="btn" :disabled="saving" @click="picking = false">返回来信</button>
        <button
          v-if="letter.sessionId || (writable && !closedTask(letter))"
          class="btn"
          :class="{ primary: letter.stage === 'RECEIVED' }"
          :disabled="locked"
          @click="act('contact')"
        >
          <MessageCircle :size="16" />{{
            closedTask(letter) || !writable
              ? '查看沟通记录'
              : letter.sessionId
                ? '继续沟通'
                : '联系王经理'
          }}
        </button>
        <template v-if="writable && !picking">
          <button
            v-if="canDraft"
            class="btn"
            :class="{ primary: letter.stage !== 'RECEIVED' }"
            :disabled="locked"
            @click="picking = true"
          >
            {{ letter.stage === 'REJECTED' ? '重新拟写' : '拟写变更' }}
          </button>
          <button
            v-else-if="letter.stage === 'PENDING'"
            class="btn primary"
            :disabled="locked"
            @click="changes({ requestId: letter.requestId, requirementId: letter.requirementId })"
          >
            查看待审申请
          </button>
          <button
            v-else-if="letter.stage === 'MAPPING' && letter.requirementId"
            class="btn primary"
            :disabled="locked"
            @click="coverage(letter.requirementId)"
          >
            关联边界用例
          </button>
          <button
            v-else-if="['RETEST', 'REWORK', 'BLOCKED'].includes(letter.stage)"
            class="btn primary"
            :disabled="locked"
            @click="acceptance()"
          >
            前往复测
          </button>
          <button
            v-else-if="letter.stage === 'READY'"
            class="btn primary"
            :disabled="locked || !!temporary"
            @click="act('deliver')"
          >
            {{ inspecting ? '甲方验收中…' : letter.lastDelivery ? '再次向王经理交付' : '向王经理交付' }}
          </button>
        </template>
      </div>
    </template>
  </ElDialog>
  <ChangeProposal
    v-if="proposal && letter"
    :item="proposal"
    :task="letter"
    :supports-coverage="true"
    @changes="changes"
    @close="proposal = undefined"
    @reload="reloadProposal"
    @refresh="emit('refresh')"
  />
</template>
<style scoped>
.mailbox,
.row,
.row strong,
.window,
.actions,
nav button,
nav span {
  display: flex;
  align-items: center;
  gap: 8px;
}
.mailbox {
  gap: 14px;
  padding: 11px 17px;
  margin-bottom: 16px;
  font-size: 14px;
  border-color: color-mix(in srgb, var(--accent) 32%, var(--line));
  background: linear-gradient(105deg, var(--primary-soft), var(--surface) 58%);
}
.mailbox button,
.progress button {
  margin-left: auto;
}
.avatar {
  width: 42px;
  height: 42px;
  border-radius: 12px;
  flex-shrink: 0;
}
.subject {
  display: grid;
  gap: 4px;
  min-width: 0;
}
.subject strong,
.window,
.state {
  color: var(--primary-text);
}
.row,
.actions {
  flex-wrap: wrap;
}
.window {
  font-size: 13px;
  white-space: nowrap;
  gap: 5px;
}
.state {
  font-size: 12px;
  font-weight: 600;
  padding: 2px 9px;
  background: var(--primary-soft);
  border: 1px solid color-mix(in srgb, currentColor 15%, transparent);
  border-radius: 20px;
}
.done,
.receipt {
  color: var(--success);
  background: var(--success-soft);
}
.attention {
  color: var(--warning);
  background: var(--warning-soft);
}
.original {
  margin-bottom: 12px;
  color: var(--muted);
}
.original summary {
  cursor: pointer;
  font-weight: 600;
  color: var(--ink);
}
.original p {
  margin-top: 6px;
}
.working,
.trial label {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--primary-text);
}
.trial {
  background: var(--canvas);
  padding: 10px 14px;
  border-radius: 10px;
  margin-top: 10px;
  font-size: 13px;
}
.trial strong {
  color: var(--ink);
}
.trial label {
  margin-top: 6px;
  cursor: pointer;
}
.trial input {
  accent-color: var(--primary);
  width: 16px;
  height: 16px;
}
.working {
  padding: 12px;
  background: var(--primary-soft);
  border-radius: 8px;
}
.spin {
  animation: turn 1s linear infinite;
}
@keyframes turn {
  to {
    transform: rotate(360deg);
  }
}
@media (prefers-reduced-motion: reduce) {
  .spin {
    animation: none;
  }
}
:global(.el-dialog.delivery-dialog) {
  display: flex;
  flex-direction: column;
  max-height: calc(100dvh - 30px);
}
:global(.delivery-dialog .el-dialog__body) {
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-gutter: stable;
}
:global(.delivery-dialog .el-dialog__footer) {
  flex-shrink: 0;
}
.body {
  color: var(--text);
  line-height: 1.7;
  overflow-wrap: anywhere;
}
.note {
  background: var(--canvas);
  padding: 16px 18px;
  border: 1px solid var(--line);
  border-radius: 12px;
  margin-bottom: 15px;
}
.note header {
  gap: 12px;
  flex-wrap: nowrap;
}
h3,
.progress strong,
nav strong {
  color: var(--ink);
}
h3 {
  font-size: 16px;
}
small,
.hint,
nav span {
  font-size: 13px;
  color: var(--muted);
}
.note p {
  margin-top: 10px;
  color: var(--ink);
  font-size: 15px;
  text-wrap: balance;
}
ol {
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 10px 2px;
  padding: 0;
  margin: 12px 0 18px;
}
li {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--muted);
}
li:not(:last-child)::after {
  content: '';
  position: absolute;
  left: calc(50% + 18px);
  top: 12px;
  width: calc(100% - 34px);
  height: 1px;
  background: var(--border);
}
li[aria-current] {
  color: var(--primary-text);
  font-weight: 600;
}
li[aria-current] > span:first-child {
  color: #fff;
  background: var(--primary);
}
li > span:first-child {
  display: grid;
  place-items: center;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: var(--sidebar);
  font-weight: 600;
}
li.complete {
  color: var(--success);
}
.complete > span:first-child {
  background: var(--success-soft);
}
.hint,
.receipt,
.warning {
  padding: 8px 12px;
  border-radius: 8px;
  margin: 8px 0;
}
.hint {
  background: var(--canvas);
}
.practice {
  font-size: 13px;
}
.practice .row > span {
  margin-right: auto;
}
.warning {
  color: var(--warning);
  background: var(--warning-soft);
}
.proof {
  font-size: 13px;
  gap: 8px 18px;
  margin-top: 12px;
}
nav {
  border-top: 1px solid var(--line);
  padding-top: 12px;
  margin-top: 16px;
}
nav button {
  width: 100%;
  justify-content: space-between;
  color: var(--primary-text);
  padding: 6px 0;
  text-align: left;
}
nav span {
  flex-shrink: 0;
}
.actions {
  justify-content: flex-end;
}
@media (max-width: 600px) {
  li:nth-child(3)::after {
    display: none;
  }
  .mailbox {
    padding: 11px 12px;
    gap: 9px;
    font-size: 13px;
  }
  .mailbox .avatar {
    display: none;
  }
  .mailbox .btn,
  .actions .btn {
    padding: 0 10px;
    font-size: 13px;
    gap: 4px;
  }
  .note {
    padding: 12px;
  }
  .note p {
    font-size: 14px;
  }
  .note small {
    font-size: 12px;
  }
  ol {
    grid-template-columns: repeat(3, 1fr);
    margin-bottom: 12px;
  }
  li {
    gap: 2px;
  }
}
</style>
