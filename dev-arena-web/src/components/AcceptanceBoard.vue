<script setup lang="ts">
import { computed, defineAsyncComponent, nextTick, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import { ElDialog, ElMessage } from 'element-plus'
import { ClipboardCheck, History, LoaderCircle, Play, ShieldAlert } from '@lucide/vue'
import { apiError, type ApiError } from '../api/http'
import type { Project } from '../api/projects'
import { getConnection, getContract } from '../api/integration'
import { getRun, getSuite, runAcceptance } from '../api/acceptance'
import { asSummary, beforeRun, type Report } from '../acceptance'
import type { Connection } from '../integration'
import { projectUnavailable } from '../projects'
import { useResource } from '../composables/useResource'
import { useRunHistory } from '../composables/useRunHistory'
import IntegrationPanel from './IntegrationPanel.vue'
import RunHistory from './RunHistory.vue'
import RunReport from './RunReport.vue'
import AcceptancePlan from './AcceptancePlan.vue'
import '../styles/acceptance.css'
const RunComparison = defineAsyncComponent(() => import('./RunComparison.vue'))

const props = defineProps<{ project: Project; available: boolean; runId?: unknown }>()
const emit = defineEmits<{
  busy: [value: boolean]
  report: [id?: string]
  coverage: [id: string]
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
  (_, signal) => getSuite(signal),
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
  paused = ref(false),
  confirming = ref(false),
  running = ref(false)
const comparing = ref(false),
  plan = ref(false)
const baseline = shallowRef<Report>()
const sheet = ref<HTMLElement>(),
  historyPanel = ref<HTMLElement>()
const launchError = shallowRef<ApiError>()
const unconfirmed = shallowRef<Report>()
const checking = ref(false),
  lookupError = shallowRef<ApiError>()
const unknown = ref(false),
  lookedUp = ref(false)
const result = computed(() => unconfirmed.value ?? report.value)
const busy = computed(() => changing.value || running.value || checking.value)
const blocked = computed(() => busy.value || !!unconfirmed.value)
const disabledReason = computed(() => {
  if (!writable.value) return '当前项目只读，可以查看已保存的报告。'
  if (paused.value) return '请先完成或取消接入操作。'
  return beforeRun(current.value, contract.value, suite.value)
})
const guard = computed(() => !!disabledReason.value || blocked.value || !!launchError.value)
const seconds = ref(0)
let timer: number | undefined
let active = true

watch(blocked, (value) => emit('busy', value), { flush: 'sync' })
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
  if (contractError.value) reloadContract()
  if (!unknown.value) launchError.value = undefined
}
function update(item: Connection) {
  current.value = item
  if (!unknown.value) launchError.value = undefined
}
function clearError() {
  launchError.value = undefined
  unknown.value = false
  lookedUp.value = false
}
function checkHistory() {
  search({ offset: 0, limit: filter.value.limit })
  lookedUp.value = true
  plan.value = false
}
function openResult(row: Report) {
  plan.value = false
  unconfirmed.value = undefined
  clearError()
  show(row)
  nextTick(() => goTo(sheet.value))
}
async function verifyStorage() {
  const copy = unconfirmed.value
  if (!copy || busy.value) return
  checking.value = true
  lookupError.value = undefined
  try {
    const saved = await getRun(props.project, copy.runId, new AbortController().signal, asSummary(copy))
    if (JSON.stringify(saved) !== JSON.stringify(copy)) throw new Error('回执内容不一致')
    if (active) {
      checking.value = false
      openResult(saved)
      ElMessage.success('已找到本轮报告，清理回执一致')
    }
  } catch (e) {
    if (active) lookupError.value = apiError(e)
  } finally {
    checking.value = false
  }
}
function dismiss() {
  if (!canDiscard()) return
  unconfirmed.value = undefined
  lookupError.value = undefined
  checkHistory()
  clearError()
}
async function start() {
  if (guard.value || !confirming.value || !current.value || !suite.value) return
  const connection = current.value
  const criteria = suite.value
  running.value = true
  seconds.value = 0
  const began = Date.now()
  timer = window.setInterval(() => {
    seconds.value = Math.floor((Date.now() - began) / 1000)
  }, 1000)
  try {
    const response = await runAcceptance(props.project, connection, criteria)
    if (!active) return
    running.value = false
    if (response.stored) openResult(response.report)
    else {
      plan.value = false
      lookupError.value = undefined
      unconfirmed.value = response.report
      nextTick(() => goTo(sheet.value))
    }
  } catch (e) {
    if (!active) return
    const failure = apiError(e)
    launchError.value = failure
    unknown.value = !failure.status || failure.status >= 500
    lookedUp.value = false
    nextTick(() => goTo(sheet.value))
  } finally {
    clearInterval(timer)
    running.value = false
    confirming.value = false
  }
}
// 离开页面不会终止后端正在执行的预约和清理。临时回执只放在当前页面内存中。
const atRisk = computed(() => running.value || !!unconfirmed.value)
function warn(e: BeforeUnloadEvent) {
  e.preventDefault()
  e.returnValue = true
}
watch(atRisk, (value) => {
  if (value) window.addEventListener('beforeunload', warn)
  else window.removeEventListener('beforeunload', warn)
})
function canDiscard() {
  return (
    !atRisk.value ||
    window.confirm(
      unconfirmed.value
        ? '报告保存尚未确认，关闭后会丢失临时回执。请先下载报告。确定关闭吗？'
        : '离开后验收可能仍在执行。请稍后回查验收历史。确定离开吗？',
    )
  )
}
onBeforeRouteLeave(canDiscard)
onBeforeRouteUpdate(
  (to, from) => (to.path === from.path && to.query.view === 'acceptance') || canDiscard(),
)
onBeforeUnmount(() => {
  active = false
  clearInterval(timer)
  window.removeEventListener('beforeunload', warn)
})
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
          @reload="reloadHistory"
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
          <button v-else class="link-btn" @click="refresh">回查接入信息</button>
        </div>
        <div v-if="unconfirmed" class="ac-alert" role="alert">
          <strong>已执行验收，报告保存待核对</strong>
          <p>
            下方是本次临时回执。请先下载报告、核对清理结果，再按本轮编号回查。重新验收会再次操作学员应用。
          </p>
          <p v-if="lookupError">
            {{
              lookupError.status === 404
                ? '尚未找到该编号的历史记录，请保留临时回执。'
                : lookupError.message
            }}
          </p>
          <div class="ac-row">
            <button class="link-btn" :disabled="checking" @click="verifyStorage">
              {{ checking ? '回查中…' : '按编号回查' }}
            </button>
            <button class="link-btn" :disabled="checking" @click="dismiss">关闭临时回执</button>
          </div>
        </div>
        <div v-if="suiteError" class="ac-alert" role="alert">
          无法读取验收用例。<button class="link-btn" @click="reloadSuite">重新读取用例</button>
        </div>
        <p v-else-if="disabledReason && !launchError && !unconfirmed" class="small muted">
          {{ disabledReason }}
        </p>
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
        <RunReport
          v-else-if="result && !plan"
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
