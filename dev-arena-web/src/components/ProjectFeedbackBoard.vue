<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { Bot, ClipboardCheck, History, ShieldCheck } from '@lucide/vue'
import { ElMessage } from 'element-plus'
import { runKey } from '../acceptance'
import {
  generateFeedback,
  getReviewReport,
  type ReviewMode,
  type ReviewReceipt,
} from '../api/projectFeedback'
import type { Project } from '../api/projects'
import { useReportHistory } from '../composables/useReportHistory'
import { useRunExecution } from '../composables/useRunExecution'
import type { EventType, ReviewVisit } from '../projectReview'
import CopyCode from './CopyCode.vue'
import FeedbackDialog from './FeedbackDialog.vue'
import FeedbackHistory from './FeedbackHistory.vue'
import FeedbackReport from './FeedbackReport.vue'
import ReviewFindings from './ReviewFindings.vue'

const props = defineProps<{ project: Project; reportId?: string }>()
const emit = defineEmits<{
  busy: [value: boolean]
  report: [id?: string]
  visit: [target: ReviewVisit]
  score: []
  overview: []
  events: [type?: EventType]
}>()
const {
  mode,
  status,
  previous,
  page,
  pending,
  listError,
  activeId,
  current,
  problem,
  filter,
  changePage,
  refresh,
  accept,
  retryList,
  retryDetail,
} = useReportHistory(props, (id) => emit('report', id))
const panel = ref<HTMLElement>(),
  result = ref<HTMLElement>()
const skipped = shallowRef<ReviewReceipt>()
function focus(detail = false) {
  nextTick(() => {
    const el = detail ? result.value : panel.value
    el?.focus({ preventScroll: true })
    el?.scrollIntoView({ block: 'start' })
  })
}
function finish(receipt: ReviewReceipt) {
  if (receipt.feedback.status === 'SKIPPED') {
    skipped.value = receipt
  } else {
    accept(receipt)
    if (confirming.value) ElMessage.success('已保存评审报告')
    else focus(true)
  }
}
const {
  confirming,
  running,
  seconds,
  checking,
  unconfirmed,
  launchError,
  lookupError,
  unknown,
  execute,
  verifyStorage,
  clearError,
  canDiscard,
} = useRunExecution<ReviewReceipt>(
  'review',
  async (copy, signal) => {
    const { id, feedback } = await getReviewReport(props.project, copy.id, signal)
    return { id, feedback }
  },
  finish,
)
const locked = computed(() => running.value || checking.value || !!unconfirmed.value)
const canBegin = computed(() => !locked.value && !unknown.value)
watch(locked, (value) => emit('busy', value), { flush: 'sync' })
onBeforeUnmount(() => {
  if (locked.value) emit('busy', false)
})
let submitted = false
function begin() {
  if (!canBegin.value || confirming.value) return
  submitted = false
  confirming.value = true
}
function afterDialog() {
  if (submitted) focus(!launchError.value && !unconfirmed.value && !skipped.value)
}
defineExpose({ begin, canBegin })
function generate(choice: ReviewMode) {
  if (locked.value || !confirming.value || unknown.value) return
  submitted = true
  clearError()
  skipped.value = undefined
  void execute((signal) => generateFeedback(props.project, choice, signal))
}
function recover() {
  if (locked.value) return
  clearError()
  skipped.value = undefined
  refresh(true)
  focus()
}
function dismiss() {
  if (checking.value || !canDiscard()) return
  unconfirmed.value = undefined
  recover()
}
function choose(id: string) {
  if (locked.value) return
  skipped.value = undefined
  emit('report', id)
  focus(true)
}
const failureTip = computed(() => {
  switch (launchError.value?.code) {
    case 'LIVE_REVIEW_DISABLED':
      return '可改用本地评审。使用真实模型需由后端启用 DeepSeek 或 OpenAI。'
    case 'PROJECT_REVIEW_BUSY':
      return '该项目正在评审，请等本次结束后再回查报告。'
    default:
      return '请先回查报告和执行记录。系统没有自动重发，重新发起真实评审可能再次计费。'
  }
})
</script>
<template>
  <div class="feedback-board" tabindex="-1" ref="panel">
    <FeedbackDialog
      v-model="confirming"
      :project-name="project.name"
      :running="running"
      :seconds="seconds"
      @generate="generate"
      @closed="afterDialog"
    />
    <template v-if="unconfirmed">
      <div class="ac-alert" role="alert">
        <strong>评审已生成，报告保存待核对</strong>
        <p>请先下载下方的临时回执，再按编号回查。页面关闭后将丢失临时内容，重新提交可能再次计费。</p>
        <p v-if="lookupError">
          {{ lookupError.status === 404 ? '尚未找到这份报告，请保留临时回执。' : lookupError.message }}
        </p>
        <div class="ac-row">
          <button class="link-btn" @click="verifyStorage" :disabled="checking">
            {{ checking ? '回查中…' : '按编号回查' }}
          </button>
          <button class="link-btn" @click="dismiss" :disabled="checking">关闭临时回执</button>
        </div>
      </div>
      <FeedbackReport :report="unconfirmed" temporary />
    </template>
    <template v-else>
      <div class="ac-alert" role="alert" v-if="launchError">
        <strong>本次评审未能确认 · {{ launchError.code }}</strong>
        <p>{{ launchError.message }}</p>
        <p>{{ failureTip }}</p>
        <div class="ac-row" v-if="runKey(launchError.executionId)">
          执行编号<CopyCode :value="launchError.executionId" label="复制执行编号" />
        </div>
        <div class="ac-row">
          <button class="link-btn" @click="recover">回查评审历史</button>
          <button class="link-btn" @click="emit('events', 'AGENT_EXECUTION')">查看执行记录</button>
        </div>
      </div>
      <template v-if="skipped">
        <section class="panel skipped" role="status">
          <h2><ShieldCheck :size="18" />本次评审已跳过</h2>
          <p>{{ skipped.feedback.summary }}</p>
          <p class="muted">没有调用模型，也没有保存新报告。下方历史保留之前的结果。</p>
          <div class="ac-row">
            执行编号<CopyCode :value="skipped.id" label="复制执行编号" />
            <button class="link-btn" @click="emit('score')">查看当前评分</button>
            <button class="link-btn" @click="skipped = undefined">关闭提示</button>
          </div>
        </section>
        <ReviewFindings
          v-if="skipped.feedback.assessment.findings.length"
          :project-id="project.id"
          :findings="skipped.feedback.assessment.findings"
          back-label="返回评审"
          wide
          @events="emit('events', $event)"
          @visit="emit('visit', $event)"
        />
      </template>
      <div class="report-layout" :inert="running">
        <FeedbackHistory
          :rows="page?.reports"
          :page="previous.length + 1"
          :selected="activeId"
          :mode="mode"
          :status="status"
          :more="!!page?.nextAfter"
          :pending="pending"
          :problem="listError"
          @refresh="refresh()"
          @filter="filter"
          @page="changePage"
          @clear="refresh(true)"
          @retry="retryList"
          @choose="choose"
        />
        <div tabindex="-1" class="result" ref="result">
          <template v-if="activeId">
            <div v-if="problem" class="ac-alert" role="alert">
              <strong>无法读取评审报告 · {{ problem.code }}</strong>
              <p>{{ problem.message }}</p>
              <div class="ac-row">
                <button class="link-btn" @click="retryDetail">重新读取报告</button>
                <button class="link-btn" @click="refresh(true)">返回全部报告</button>
              </div>
            </div>
            <FeedbackReport
              :key="current.id"
              v-else-if="current"
              :report="current"
              :loading-time="pending"
              @retry="retryDetail"
              @score="emit('score')"
              @overview="emit('overview')"
              @visit="emit('visit', $event)"
            />
            <p v-else role="status" class="panel page-message">正在读取评审报告…</p>
          </template>
          <p v-else-if="pending" class="panel page-message" role="status">正在核对已保存的报告…</p>
          <div class="panel empty" v-else-if="mode || status || listError">
            <History :size="28" />
            <h2>{{ listError ? '评审历史暂不可用' : '没有匹配的评审报告' }}</h2>
            <p class="muted">
              {{ listError ? '请在评审历史中重新读取本页。' : '试试其他评审方式或评分状态。' }}
            </p>
          </div>
          <div class="panel empty" v-else-if="skipped || launchError">
            <ClipboardCheck :size="28" />
            <h2>暂无已保存的评审报告</h2>
            <button class="link-btn" @click="emit('score')">查看项目评分</button>
          </div>
          <div class="panel empty" v-else>
            <span class="portrait"><Bot :size="31" /></span>
            <h2>AI 项目评审员</h2>
            <p>
              根据已保存的访谈、需求和验证结果，找出值得保留的实践，按优先级列出下一步练习和验证方法。
            </p>
            <div class="ac-row">
              <button class="btn primary" @click="begin">生成第一份评审</button>
              <button class="btn" @click="emit('score')">先看项目评分</button>
            </div>
            <p class="muted">默认使用本地评审，不消耗模型额度。</p>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>
<style scoped>
.feedback-board,
.report-layout {
  display: grid;
  gap: 16px;
  min-width: 0;
  grid-template-columns: minmax(0, 1fr);
}
.feedback-board,
.result {
  scroll-margin-top: calc(var(--bar) + 12px);
}
.report-layout {
  align-items: start;
  grid-template-columns: minmax(294px, 29%) minmax(0, 1fr);
}
.result {
  min-width: 0;
}
.skipped {
  display: grid;
  gap: 6px;
  font-size: 13px;
}
.skipped h2,
.skipped h2 svg {
  color: var(--warning);
}
.empty {
  display: flex;
  flex-direction: column;
  gap: 12px;
  align-items: center;
  justify-content: center;
  text-align: center;
  min-height: 300px;
}
.empty > svg {
  color: var(--muted);
}
.empty .portrait {
  display: grid;
  place-items: center;
  width: 57px;
  height: 57px;
  background: var(--primary-soft);
  color: var(--primary-text);
  border-radius: 18px;
}
.empty p {
  max-width: 425px;
}
.empty .ac-row {
  justify-content: center;
  gap: 10px;
  margin: 5px 0;
}
.empty .muted {
  font-size: 12px;
}
@media (max-width: 880px) {
  .report-layout {
    grid-template-columns: minmax(0, 1fr);
    gap: 12px;
  }
}
</style>
