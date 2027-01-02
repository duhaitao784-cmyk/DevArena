<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import { Files, RefreshCw } from '@lucide/vue'
import type { Project } from '../api/projects'
import { getReportPage } from '../api/projectFeedback'
import { getReportComparison } from '../api/reportComparison'
import { useResource } from '../composables/useResource'
import type { ReviewVisit } from '../projectReview'
import type { ReportPair, SelectedPair } from '../reportComparison'
import ComparisonSummary from './ComparisonSummary.vue'
import DeliveryComparison from './DeliveryComparison.vue'
import ComparisonMetrics from './ComparisonMetrics.vue'
import FeedbackSteps from './FeedbackSteps.vue'
import ReportPairDialog from './ReportPairDialog.vue'

const props = defineProps<{ project: Project; pair?: ReportPair }>()
const emit = defineEmits<{
  compare: [ids: ReportPair]
  report: [id?: string]
  visit: [target: ReviewVisit]
  overview: []
}>()
const picking = ref(false)
const selected = shallowRef<SelectedPair>()
const {
  data: page,
  problem: listError,
  reload: refresh,
  pending,
} = useResource(
  () => (props.pair ? undefined : props.project.id),
  (projectId, signal) => getReportPage({ projectId }, signal),
)
const {
  data: result,
  problem,
  reload,
} = useResource(
  () => props.pair,
  (ids, signal) => {
    const s = selected.value
    const expected =
      s?.from.reportId === ids.fromReportId && s.to.reportId === ids.toReportId ? s : undefined
    return getReportComparison(props.project, ids, signal, expected)
  },
)
function select(pair: SelectedPair) {
  selected.value = pair
  const fromReportId = pair.from.reportId,
    toReportId = pair.to.reportId
  if (props.pair?.fromReportId === fromReportId && props.pair.toReportId === toReportId) reload()
  else emit('compare', { fromReportId, toReportId })
}
// 第一次打开自动对比最近两份，随后刷新、回退与下载都固定到同一对编号。
watch(page, (value) => {
  const [to, from] = value?.reports ?? []
  if (!props.pair && from && to) select({ from, to })
})
const canChoose = computed(() => !!props.pair || !!listError.value)
function choose() {
  if (canChoose.value) picking.value = true
}
defineExpose({ canChoose, choose })

const advice = computed(() => {
  switch (problem.value?.code) {
    case 'PROJECT_REPORTS_INCOMPATIBLE':
      return '请分别查看原报告，选择场景、评分规则和验证版本一致的两份报告。'
    case 'INVALID_REQUEST':
      return '请从报告列表重新选择，系统会按保存顺序排列。'
    case 'PROJECT_REPORT_NOT_FOUND':
      return '请核对项目和报告编号，或从已保存的报告中重新选择。'
    default:
      return '可重试本次对比，或分别核对原报告。'
  }
})
</script>
<template>
  <section class="comparison" aria-label="评审对比">
    <ReportPairDialog v-model="picking" :project-id="project.id" @select="select" />
    <div class="ac-alert" role="alert" v-if="listError">
      <strong>无法读取评审历史 · {{ listError.code }}</strong>
      <p>{{ listError.message }}</p>
      <button class="link-btn" @click="refresh">重新读取历史</button>
    </div>
    <div class="panel empty" v-else-if="page && page.reports.length < 2">
      <Files :size="32" />
      <h2>{{ page.reports.length ? '再保存一份报告就能对比' : '先保存两份评审报告' }}</h2>
      <p>
        {{
          page.reports.length
            ? '按上一次的建议完成练习，再回到 AI 评审生成新报告。'
            : '可以在审核需求、验收或演练前后各进行一次本地评审。'
        }}
      </p>
      <div class="ac-row">
        <button
          v-if="page.reports[0]"
          class="link-btn"
          @click="emit('report', page.reports[0].reportId)"
        >
          查看已有报告
        </button>
        <button class="btn primary" @click="emit('report')">打开 AI 评审</button>
        <button class="btn" @click="refresh"><RefreshCw :size="14" />刷新历史</button>
      </div>
      <p class="muted">对比只读取已保存的报告，不会调用模型。</p>
    </div>
    <div class="ac-alert" role="alert" v-else-if="problem && pair">
      <strong>无法对比报告 · {{ problem.code }}</strong>
      <p>{{ problem.message }}</p>
      <p>{{ advice }}</p>
      <div class="ac-row">
        <button class="link-btn" @click="reload">重新读取对比</button>
        <button class="link-btn" @click="emit('report', pair.fromReportId)">查看前一次报告</button>
        <button class="link-btn" @click="emit('report', pair.toReportId)">查看后一次报告</button>
      </div>
    </div>
    <template v-else-if="result">
      <ComparisonSummary :result="result" @retry="reload" />
      <DeliveryComparison
        v-if="result.from.delivery || result.to.delivery"
        :from="result.from"
        :to="result.to"
        @report="emit('report', $event)"
        @visit="emit('visit', $event)"
      />
      <ComparisonMetrics :result="result" @visit="emit('visit', $event)" @overview="emit('overview')" />
      <div class="panel practice">
        <FeedbackSteps
          :feedback="{ assessment: result.to.assessment, nextSteps: result.nextSteps }"
          caption="来自后一次评审"
          @visit="emit('visit', $event)"
          @overview="emit('overview')"
        />
      </div>
    </template>
    <p v-else class="panel page-message" role="status">
      {{ pending ? '正在查找最近两份报告…' : '正在核对两份报告的评分依据…' }}
    </p>
  </section>
</template>
<style scoped>
.comparison {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 16px;
}
.empty {
  display: grid;
  justify-items: center;
  text-align: center;
  gap: 10px;
  color: var(--text);
}
.empty svg {
  color: var(--primary-text);
}
.empty .ac-row {
  margin: 8px 0;
  justify-content: center;
}
.empty .muted {
  font-size: 13px;
}
.practice {
  line-height: 1.75;
}
@media (max-width: 740px) {
  .comparison {
    gap: 12px;
  }
}
</style>
