<script setup lang="ts">
import { computed, defineAsyncComponent, nextTick, ref, shallowRef, watch } from 'vue'
import { ElDialog } from 'element-plus'
import {
  ClipboardCheck,
  History,
  ListChecks,
  LoaderCircle,
  RefreshCw,
  ShieldAlert,
  ChartNoAxesCombined,
} from '@lucide/vue'
import type { Project } from '../api/projects'
import { getCatalog, getIncident, getPreflight, getTask, runIncident } from '../api/incidents'
import { incidentLabel, type IncidentReport, type IncidentTarget } from '../incidents'
import { projectUnavailable } from '../projects'
import { useResource } from '../composables/useResource'
import { useRunExecution } from '../composables/useRunExecution'
import TemporaryReceipt from './TemporaryReceipt.vue'
import IncidentTasks from './IncidentTasks.vue'
import IncidentHistory from './IncidentHistory.vue'
import IncidentReportView from './IncidentReportView.vue'
import '../styles/acceptance.css'
const IncidentReviewBoard = defineAsyncComponent(() => import('./IncidentReviewBoard.vue'))

const props = defineProps<{
  project: Project
  available: boolean
  incidentId?: unknown
  runId?: unknown
  history: boolean
  review: boolean
  asOfRunId?: unknown
  cleanupOnly?: boolean
}>()
const emit = defineEmits<{
  busy: [value: boolean]
  target: [target: IncidentTarget]
  acceptance: [id?: string]
  refresh: []
}>()
const study = computed(() => props.project.scenarioId === 'study-room')
const writable = computed(() => props.available && props.project.status === 'ACTIVE')
const board = ref<HTMLElement>()
const delivered = shallowRef<IncidentReport>()
const {
  data: catalog,
  problem: catalogError,
  pending: loading,
  reload,
} = useResource(
  () => (study.value && props.available && !props.review ? props.project : undefined),
  getCatalog,
)
const {
  data: snapshot,
  problem: checkError,
  pending: checkingConditions,
} = useResource(
  () => (catalog.value?.incidents.length ? catalog.value : undefined),
  (menu, signal) => getPreflight(props.project, menu, signal),
)
const chosen = computed(() => {
  const topics = catalog.value?.incidents
  return props.incidentId === undefined ? topics?.[0] : topics?.find((t) => t.id === props.incidentId)
})
const entry = computed(() => snapshot.value?.check.incidents.find((t) => t.id === chosen.value?.id))
const {
  confirming,
  running,
  checking,
  seconds,
  launchError,
  lookupError,
  unconfirmed,
  unknown,
  lookedUp,
  clearError,
  verifyStorage,
  execute,
  canDiscard,
} = useRunExecution<IncidentReport>(
  'incidents',
  (copy, signal) => getIncident(props.project, copy.runId, signal),
  (report) => {
    delivered.value = report
    emit('target', { runId: report.runId })
    focusBoard()
  },
  focusBoard,
)
const past = computed(
  () => !props.available || props.history || props.runId !== undefined || !!unconfirmed.value,
)
const { data: task, problem: taskError } = useResource(
  () =>
    !props.review && !past.value && catalog.value && chosen.value
      ? { menu: catalog.value, id: chosen.value.id }
      : undefined,
  ({ menu, id }, signal) => getTask(props.project, menu, id, signal),
)
const issue = computed(() => catalogError.value ?? checkError.value ?? taskError.value)
const locked = computed(() => running.value || checking.value || !!unconfirmed.value)
const canStart = computed(
  () =>
    writable.value &&
    !props.review &&
    !past.value &&
    !locked.value &&
    !launchError.value &&
    !issue.value &&
    chosen.value?.executionEnabled &&
    task.value?.id === chosen.value.id &&
    entry.value?.executionEnabled === true,
)
const recovered = ref(false)
const lookupKey = ref(0)
watch(locked, (flag) => emit('busy', flag), { flush: 'sync' })
watch([chosen, past], () => {
  if (!running.value) confirming.value = false
})

function focusBoard() {
  nextTick(() => {
    board.value?.focus({ preventScroll: true })
    board.value?.scrollIntoView({ block: 'start' })
  })
}
function refresh() {
  if (locked.value || unknown.value) return
  clearError()
  reload()
}
function openTask(id?: string) {
  if (locked.value || unknown.value) return
  if (past.value) refresh()
  emit('target', { incidentId: id })
  if (props.review) focusBoard()
}
function openReview(asOfRunId?: string) {
  if (locked.value || unknown.value) return
  clearError()
  emit('target', { review: '1', asOfRunId })
  focusBoard()
}
function openHistory() {
  delivered.value = undefined
  if (unknown.value) {
    lookedUp.value = true
    recovered.value = false
    lookupKey.value++
  }
  emit('target', { history: '1' })
}
function dismiss() {
  if (checking.value || !canDiscard()) return
  unconfirmed.value = undefined
  clearError()
  openHistory()
}
function start() {
  const menu = catalog.value,
    context = snapshot.value,
    topic = chosen.value
  if (!canStart.value || !menu || !context || !topic) return
  void execute(() => runIncident(props.project, menu, context, topic.id))
}
</script>

<template>
  <div v-if="!study" class="panel page-message" role="status">该场景暂未提供故障演练。</div>
  <div v-else class="acceptance drills" ref="board" tabindex="-1">
    <div class="ac-row command">
      <div class="segmented" role="group" aria-label="故障演练中心">
        <button
          :aria-pressed="!past && !review"
          :disabled="locked || !available || unknown"
          @click="openTask(chosen?.id)"
        >
          <ListChecks :size="16" />演练任务
        </button>
        <button :aria-pressed="past && !review" :disabled="locked" @click="openHistory">
          <History :size="16" />演练历史
        </button>
        <button :aria-pressed="review" :disabled="locked || unknown" @click="!review && openReview()">
          <ChartNoAxesCombined :size="16" />综合复盘
        </button>
      </div>
      <div v-if="review" id="incident-review-actions"></div>
      <div v-else-if="!unconfirmed" class="ac-row actions">
        <button class="link-btn" :disabled="locked || unknown" @click="emit('acceptance')">
          <ClipboardCheck :size="16" />管理接入
        </button>
        <button
          v-if="!past"
          class="btn"
          :disabled="locked || loading || checkingConditions || unknown"
          @click="refresh"
        >
          <RefreshCw :size="15" :class="{ spin: loading || checkingConditions }" />重新预检
        </button>
      </div>
    </div>
    <div v-if="launchError" class="ac-alert" role="alert">
      <strong>{{ unknown ? '本轮结果尚未确认' : '未能启动演练' }} · {{ launchError.code }}</strong>
      <p>{{ launchError.message }}</p>
      <template v-if="unknown">
        <p>
          后端可能仍在执行，请按题目、时间、验收编号和接入版本核对演练历史及清理回执。历史中最新的报告也可能属于此前的演练。
        </p>
        <div class="ac-row">
          <button class="link-btn" @click="openHistory">回查演练历史</button>
          <button v-if="lookedUp && recovered && past" class="link-btn" @click="clearError">
            我已核对
          </button>
        </div>
      </template>
      <button v-else-if="projectUnavailable(launchError.code)" class="link-btn" @click="emit('refresh')">
        刷新项目
      </button>
      <p v-else>请重新预检并确认最新条件后再执行。</p>
    </div>
    <template v-if="unconfirmed">
      <TemporaryReceipt
        label="演练"
        :checking="checking"
        :error="lookupError"
        @lookup="verifyStorage"
        @dismiss="dismiss"
      />
      <IncidentReportView :report="unconfirmed" temporary />
    </template>
    <IncidentReviewBoard
      v-else-if="review"
      :project="project"
      :available="available"
      :anchor="runId !== undefined || incidentId !== undefined || history ? null : asOfRunId"
      @review="openReview"
      @history="openHistory"
      @task="openTask"
      @integration="emit('acceptance')"
      @acceptance="emit('acceptance', $event)"
    />
    <IncidentHistory
      v-else-if="past"
      :cleanup-only="cleanupOnly"
      :key="lookupKey"
      :project="project"
      :topics="catalog?.incidents"
      :snapshot="snapshot"
      :run-id="runId"
      :delivered="delivered"
      :disabled="locked || unknown"
      @loaded="recovered = true"
      @review="openReview"
      @acceptance="emit('acceptance', $event)"
      @task="openTask"
      @select="emit('target', $event ? { runId: $event } : { history: '1' })"
    />
    <template v-else>
      <div v-if="issue" class="ac-alert" role="alert">
        <strong
          >{{ catalogError ? '无法读取演练目录' : checkError ? '预检未完成' : '无法核对题面' }} ·
          {{ issue.code }}</strong
        >
        <p>{{ issue.message }}</p>
        <button v-if="projectUnavailable(issue.code)" class="link-btn" @click="emit('refresh')">
          刷新项目
        </button>
      </div>
      <p v-if="loading" class="panel page-message" role="status">正在读取演练目录…</p>
      <p v-else-if="catalog && !catalog.incidents.length" class="panel page-message">
        该场景暂无演练任务，已有历史仍可查看。
      </p>
      <IncidentTasks
        v-else-if="catalog"
        :catalog="catalog"
        :chosen="chosen"
        :task="task?.task"
        :entry="entry"
        :snapshot="snapshot"
        :pending="checkingConditions"
        :disabled="locked || unknown"
        :writable="writable"
        :can-start="canStart"
        :error="!!issue"
        @choose="openTask"
        @start="confirming = true"
        @acceptance="emit('acceptance', $event)"
        @refresh="emit('refresh')"
      />
    </template>
    <ElDialog
      v-if="confirming && chosen && snapshot"
      v-model="confirming"
      class="arena-dialog acceptance-sheet"
      :title="running ? '正在演练' : '确认开始演练'"
      width="520px"
      align-center
      :show-close="!running"
      :close-on-click-modal="false"
      :close-on-press-escape="!running"
    >
      <p>
        <strong>{{ incidentLabel(chosen.id) }} · {{ chosen.title }}</strong>
      </p>
      <p>
        {{ snapshot.connection.baseUrl }} · 应用 {{ snapshot.connection.manifest?.applicationVersion }}
      </p>
      <p class="small muted">
        项目 #{{ project.id }} · 接入 v{{ snapshot.check.integrationVersion }} · 目录 v{{
          snapshot.check.catalogRevision
        }}
      </p>
      <p class="small muted">依据验收 {{ snapshot.check.latestRunId }}</p>
      <div v-if="!running" class="ac-alert notice">
        <strong class="ac-row"><ShieldAlert :size="16" /> 仅在可写入的测试环境中执行</strong>
        <p>
          平台会向该学员应用提交测试预约，查询结果并尝试取消预约。若中断或清理失败，请按回执核对原应用。
        </p>
        <p v-if="chosen.id === 'booking-03'">本轮还会通过模拟通知服务验证延迟送达。</p>
      </div>
      <p v-else class="ac-row waiting" role="status">
        <LoaderCircle :size="17" class="spin" />已等待
        {{ seconds }} 秒，正在等待演练和清理回执。请勿重复发起。
      </p>
      <template v-if="!running" #footer>
        <div class="ac-row">
          <button class="btn" @click="confirming = false">取消</button>
          <button class="btn primary" :disabled="!canStart" @click="start">确认演练</button>
        </div>
      </template>
    </ElDialog>
  </div>
</template>
<style scoped>
.drills {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 16px;
  font-size: 14px;
  scroll-margin-top: calc(var(--bar) + 12px);
}
.command {
  justify-content: space-between;
}
.command .segmented button {
  padding-inline: 15px;
  font-weight: 550;
}
.command .actions {
  gap: 16px;
}
.actions .btn {
  min-height: 36px;
  padding-inline: 12px;
  font-size: 13px;
}
.notice,
.waiting {
  margin-top: 14px;
}
.notice p {
  margin-top: 5px;
}
.drills :deep(.incident-columns) {
  display: grid;
  gap: 16px;
  grid-template-columns: minmax(314px, 31%) minmax(0, 1fr);
  align-items: start;
}
@media (max-width: 960px) {
  .drills :deep(.incident-columns) {
    grid-template-columns: minmax(0, 1fr);
  }
}
@media (max-width: 600px) {
  #incident-review-actions {
    width: 100%;
  }
  .drills,
  .drills :deep(.incident-columns) {
    gap: 12px;
  }
  .command .segmented button {
    padding-inline: 9px;
    font-size: 13px;
  }
  .actions .link-btn {
    display: none;
  }
  .actions .btn {
    padding-inline: 8px;
  }
}
@media (max-width: 450px) {
  .command .segmented button svg,
  .actions .btn svg {
    display: none;
  }
  .command .segmented {
    flex: 1;
  }
  .command .segmented button {
    flex: 1;
    white-space: nowrap;
    padding-inline: 4px;
  }
}
@media (max-width: 355px) {
  .command .segmented button,
  .actions .btn {
    font-size: 12px;
    padding-inline: 3px;
  }
}
</style>
