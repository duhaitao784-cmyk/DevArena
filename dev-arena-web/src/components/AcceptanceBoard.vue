<script setup lang="ts">
import { computed, defineAsyncComponent, nextTick, ref, shallowRef, watch } from 'vue'
import { ElDialog } from 'element-plus'
import { Activity, ClipboardCheck, History, LoaderCircle, Play, ShieldAlert } from '@lucide/vue'
import { useRunExecution } from '../composables/useRunExecution'
import TemporaryReceipt from './TemporaryReceipt.vue'
import type { Project } from '../api/projects'
import type { ClientTask } from '../api/clientTasks'
import { getConnection, getContract } from '../api/integration'
import { getRun, getSuite, runAcceptance } from '../api/acceptance'
import { asSummary, beforeRun, type Report } from '../acceptance'
import { requestCode } from '../changes'
import { differentWindow } from '../bookingRules'
import type { Connection } from '../integration'
import { projectUnavailable } from '../projects'
import { useResource } from '../composables/useResource'
import { useRunHistory } from '../composables/useRunHistory'
import IntegrationPanel from './IntegrationPanel.vue'
import RunHistory from './RunHistory.vue'
import RunReport from './RunReport.vue'
import CurrentCoverage from './CurrentCoverage.vue'
import AcceptancePlan from './AcceptancePlan.vue'
import '../styles/acceptance.css'
const RunComparison = defineAsyncComponent(() => import('./RunComparison.vue'))

const props = defineProps<{
  letters: ClientTask[]
  project: Project
  available: boolean
  runId?: unknown
  cleanupOnly?: boolean
}>()
const emit = defineEmits<{
  letter: [id: number]
  busy: [value: boolean]
  uncertain: [value: boolean]
  refreshProgress: []
  report: [id?: string]
  coverage: [id: string]
  currentCoverage: [requirementId?: number]
  change: [requestId: number]
  incidents: []
  refresh: []
}>()
const study = computed(() => props.project.scenarioId === 'study-room')
const writable = computed(() => props.available && props.project.status === 'ACTIVE')
const {
  data: current,
  problem: readError,
  reload: reloadConnection,
} = useResource(
  () => props.project.id,
  (_, signal) => getConnection(props.project, signal),
)
const {
  data: contract,
  problem: contractError,
  reload: reloadContract,
} = useResource(
  () => (props.available ? props.project.id : undefined),
  (_, signal) => getContract(props.project, signal),
)
const {
  data: suite,
  problem: suiteError,
  reload: reloadSuite,
} = useResource(
  () => (study.value && props.available ? props.project.id : undefined),
  (id, signal) => getSuite(id, signal),
)
const {
  filter,
  rows,
  historyError,
  selected,
  invalid,
  report,
  reportError,
  retry,
  search,
  show,
  reloadHistory,
} = useRunHistory(props, (id) => emit('report', id))

const changing = ref(false),
  paused = ref(false)
const comparing = ref(false),
  plan = ref(false)
const baseline = shallowRef<Report>()
const sheet = ref<HTMLElement>(),
  historyPanel = ref<HTMLElement>()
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
  discardReceipt,
} = useRunExecution<Report>(
  'acceptance',
  (copy, signal) => getRun(props.project, copy.runId, signal, asSummary(copy)),
  (row) => {
    plan.value = false
    reloadSuite()
    show(row)
    nextTick(() => goTo(sheet.value))
  },
  () => {
    if (unconfirmed.value) plan.value = false
    nextTick(() => goTo(sheet.value))
  },
)
const result = computed(() => unconfirmed.value ?? report.value)
// 同一份报告可以触发下一封来信。回看这份报告时优先定位它自己的交付回执。
const letter = computed(() => {
  const id = result.value?.runId
  if (!id) return
  return (
    props.letters.find((row) => row.lastDelivery?.runId === id) ??
    props.letters.find((row) => row.deliveryRunId === id || row.baselineRunId === id)
  )
})
const rule = computed(() => suite.value?.bookingWindowRule)
const busy = computed(() => changing.value || running.value || checking.value)
const blocked = computed(() => busy.value || !!unconfirmed.value)
const disabledReason = computed(() => {
  if (!writable.value) return '当前项目只读，可以查看已保存的报告。'
  if (paused.value) return '请先完成或取消接入操作。'
  return beforeRun(current.value, contract.value, suite.value)
})
const guard = computed(() => !!disabledReason.value || blocked.value || !!launchError.value)
watch(blocked, (value) => emit('busy', value), { flush: 'sync' })
watch(
  () => unknown.value || !!unconfirmed.value,
  (value) => emit('uncertain', value),
)
function goTo(panel?: HTMLElement) {
  if (!panel) return
  panel.focus({ preventScroll: true })
  panel.scrollIntoView({ block: 'start' })
}
function choose(id: string) {
  if (blocked.value) return
  plan.value = false
  emit('report', id)
  if (matchMedia('(max-width:960px)').matches) goTo(sheet.value)
}
function refresh() {
  reloadConnection()
  reloadSuite()
  emit('refreshProgress')
  if (contractError.value) reloadContract()
  if (!unknown.value) launchError.value = undefined
}
function update(item: Connection) {
  current.value = item
  if (!unknown.value) launchError.value = undefined
}
function checkHistory() {
  search({ offset: 0, limit: filter.value.limit })
  lookedUp.value = true
  plan.value = false
}
function refreshHistory() {
  reloadHistory()
  reloadSuite()
  emit('refreshProgress')
}
async function dismiss() {
  if (!(await discardReceipt())) return
  checkHistory()
  clearError()
}
async function start() {
  if (guard.value || !confirming.value || !current.value || !suite.value) return
  const connection = current.value
  const criteria = suite.value
  await execute(() => runAcceptance(props.project, connection, criteria))
}
</script>
<template>
  <div class="acceptance">
    <div class="left">
      <IntegrationPanel
        :project="project"
        :writable="writable"
        :current="current"
        :contract="contract"
        :suite="suite"
        :read-error="readError"
        :contract-error="contractError"
        :disabled="running || !!unconfirmed || unknown"
        @updated="update"
        @reload="refresh"
        @working="changing = $event"
        @pause="paused = $event"
        @refresh="$emit('refresh')"
      />
      <div v-if="study" ref="historyPanel" class="past" tabindex="-1">
        <RunHistory
          :filter="filter"
          :rows="rows"
          :problem="historyError"
          :selected="selected"
          :baseline="baseline?.runId"
          :disabled="blocked"
          @unpin="baseline = undefined"
          @search="search"
          @select="choose"
          @reload="refreshHistory"
        />
      </div>
    </div>
    <section class="panel sheet" ref="sheet" tabindex="-1" aria-label="自动验收">
      <header class="ac-row">
        <h2><ClipboardCheck :size="19" />自动验收</h2>
        <div class="ac-row toolbar" v-if="study">
          <button class="link-btn mobile-history" :disabled="blocked" @click="goTo(historyPanel)">
            <History :size="15" />历史
          </button>
          <button
            v-if="result && !unconfirmed"
            class="link-btn"
            :disabled="busy || paused || unknown"
            title="按项目最近一轮验收检查演练条件"
            @click="$emit('incidents')"
          >
            <Activity :size="15" />演练预检
          </button>
          <button
            v-if="result && suite && !unconfirmed"
            class="link-btn"
            :disabled="busy"
            @click="plan = !plan"
          >
            {{ plan ? '返回报告' : '查看用例' }}
          </button>
          <button v-if="writable" class="btn primary start" :disabled="guard" @click="confirming = true">
            <Play :size="15" />开始验收
          </button>
        </div>
      </header>
      <template v-if="!study">
        <div class="unsupported">
          <h3>该场景暂未提供自动验收用例</h3>
          <p>可以绑定应用、检查连接并核对声明的动作。当前只有自习室预约系统支持自动验收。</p>
        </div>
      </template>
      <template v-else>
        <div v-if="launchError" class="ac-alert" role="alert">
          <strong>{{ unknown ? '本轮结果尚未确认' : '未能启动验收' }} · {{ launchError.code }}</strong>
          <p>{{ launchError.message }}</p>
          <template v-if="unknown">
            <p>
              后端可能仍在执行。请按时间、编号和接入版本核对历史及清理结果，下方的报告可能属于前一次验收。
            </p>
            <div class="ac-row">
              <button class="link-btn" :disabled="busy" @click="checkHistory">回查验收历史</button>
              <button v-if="lookedUp && rows" class="link-btn" @click="clearError">我已核对</button>
            </div>
          </template>
          <button
            v-else-if="projectUnavailable(launchError.code)"
            class="link-btn"
            @click="$emit('refresh')"
          >
            刷新项目
          </button>
          <button v-else class="link-btn" @click="refresh">
            {{ launchError.code === 'ACCEPTANCE_RULE_CHANGED' ? '刷新验收规则' : '回查接入信息' }}
          </button>
        </div>
        <TemporaryReceipt
          v-if="unconfirmed"
          label="验收"
          :checking="checking"
          :error="lookupError"
          @lookup="verifyStorage"
          @dismiss="dismiss"
        />
        <div v-if="suiteError" class="ac-alert" role="alert">
          无法读取验收用例。<button class="link-btn" @click="reloadSuite">重新读取用例</button>
        </div>
        <p v-else-if="disabledReason && !launchError && !unconfirmed" class="small muted">
          {{ disabledReason }}
        </p>
        <section v-if="rule" class="active-window" aria-label="当前验收规则">
          <div class="ac-row">
            <strong>预约上限 {{ rule.maxDaysAhead }} 天</strong>
            <button
              v-if="rule.ruleChangeId"
              class="link-btn"
              :disabled="blocked || paused || unknown"
              @click="emit('change', rule.ruleChangeId)"
            >
              {{ requestCode(rule.ruleChangeId) }} · 需求 v{{ rule.requirementVersion }}
            </button>
            <span v-else>场景默认</span>
            <span>今天算第 0 天，第 {{ rule.maxDaysAhead + 1 }} 天起拒绝</span>
            <button
              v-if="letter && result && !plan && !unconfirmed"
              class="link-btn"
              :disabled="blocked || paused || unknown"
              @click="emit('letter', letter.id)"
            >
              {{
                letter.stage === 'READY' && letter.deliveryRunId === result.runId
                  ? '核对交付任务'
                  : letter.lastDelivery?.runId === result.runId
                    ? '查看甲方反馈'
                    : '查看王经理来信'
              }}
            </button>
          </div>
          <p v-if="result && !plan && differentWindow(result, rule)" role="status">
            下方是旧规则的报告，请按当前上限重新验收。
          </p>
        </section>
        <div v-if="!unconfirmed && (invalid || reportError)" class="ac-alert" role="alert">
          <p>{{ invalid ? '验收编号无效，请从历史记录中选择。' : reportError?.message }}</p>
          <div class="ac-row">
            <button v-if="reportError" class="link-btn" @click="retry">重新读取报告</button>
            <button v-if="runId !== undefined" class="link-btn" @click="$emit('report', undefined)">
              返回历史列表
            </button>
          </div>
        </div>
        <p
          v-else-if="!result && (selected || (!rows && !historyError))"
          role="status"
          class="page-message"
        >
          正在读取验收记录…
        </p>
        <template v-else-if="result && !plan">
          <CurrentCoverage
            v-if="available && !unconfirmed && !unknown && !running"
            :report="result"
            :version="current?.version"
            :disabled="busy || paused"
            @open="emit('currentCoverage', $event)"
          />
          <RunReport
            :key="result.runId"
            :report="result"
            :current-version="current?.version"
            :baseline="baseline"
            :disabled="busy"
            :temporary="!!unconfirmed"
            @pin="baseline = $event"
            @compare="comparing = true"
            @coverage="$emit('coverage', result.runId)"
          />
        </template>
        <AcceptancePlan v-else-if="suite" :suite="suite" />
        <p v-else-if="!available" class="page-message">此项目还没有验收记录。</p>
        <RunComparison
          v-if="comparing && baseline && report"
          :project="project"
          :from="baseline"
          :to="report"
          @close="comparing = false"
        />
      </template>
    </section>
    <ElDialog
      v-if="confirming && suite && current"
      v-model="confirming"
      class="arena-dialog acceptance-sheet"
      :title="running ? '正在验收' : '确认开始验收'"
      width="500px"
      align-center
      :show-close="!running"
      :close-on-click-modal="false"
      :close-on-press-escape="!running"
    >
      <p>
        <strong>{{ current.baseUrl }}</strong> · 应用 {{ current.manifest?.applicationVersion }}
      </p>
      <p class="small muted">
        项目 #{{ project.id }} · 接入 v{{ current.version }} · {{ suite.cases.length }} 项检查
      </p>
      <p v-if="rule" class="small">
        预约上限 {{ rule.maxDaysAhead }} 天 ·
        {{ rule.ruleChangeId ? requestCode(rule.ruleChangeId) : '场景默认' }}。第
        {{ rule.maxDaysAhead }} 天应可查询，第 {{ rule.maxDaysAhead + 1 }} 天应拒绝。
      </p>
      <div v-if="!running" class="ac-alert notice">
        <strong><ShieldAlert :size="16" /> 请确认这是你的测试环境</strong>
        <p>
          本轮会在学员应用中创建、查询和取消预约。结束时平台会尝试清理测试预约。中断或取消失败时，需要你按报告核对原应用。
        </p>
      </div>
      <p v-else class="waiting" role="status">
        <LoaderCircle :size="18" class="spin" />已等待
        {{ seconds }} 秒，正在等待检查和清理回执。请勿重复发起。
      </p>
      <template v-if="!running" #footer>
        <div class="ac-row">
          <button class="btn" @click="confirming = false">取消</button>
          <button class="btn primary" :disabled="guard" @click="start">确认验收</button>
        </div>
      </template>
    </ElDialog>
  </div>
</template>
<style scoped>
.active-window {
  font-size: 13px;
  line-height: 1.65;
  border-radius: 9px;
  background: var(--primary-soft);
  padding: 9px 13px;
  color: var(--primary-text);
}
.active-window p {
  font-weight: 550;
  margin-top: 3px;
}
.active-window .link-btn {
  text-decoration: underline;
  text-underline-offset: 3px;
}
.acceptance {
  display: grid;
  grid-template-columns: minmax(322px, 32%) minmax(0, 1fr);
  align-items: start;
  gap: 16px;
}
.left,
.sheet {
  display: grid;
  gap: 16px;
  grid-template-columns: minmax(0, 1fr);
}
.sheet,
.past {
  scroll-margin-top: calc(var(--bar) + 14px);
}
.sheet {
  padding: 18px 24px;
}
header {
  justify-content: space-between;
}
.toolbar {
  gap: 16px;
  font-size: 13px;
}
.start {
  padding-inline: 14px;
}
.mobile-history {
  display: none;
}
.unsupported {
  display: grid;
  gap: 10px;
  max-width: 39em;
  padding-block: 12px;
  font-size: 14px;
}
.notice,
.waiting {
  margin-top: 15px;
}
.notice strong,
.waiting {
  display: flex;
  align-items: center;
  gap: 8px;
}
.notice p {
  margin-top: 4px;
}
@media (max-width: 960px) {
  .acceptance {
    grid-template-columns: minmax(0, 1fr);
  }
  .left {
    display: contents;
  }
  .past {
    order: 2;
  }
  .mobile-history {
    display: inline-flex;
  }
}
@media (max-width: 600px) {
  .sheet {
    padding: 15px;
  }
  .acceptance,
  .sheet {
    gap: 12px;
  }
  .toolbar {
    gap: 12px;
  }
  .start {
    font-size: 13px;
    min-height: 35px;
    padding-inline: 11px;
  }
}
</style>
