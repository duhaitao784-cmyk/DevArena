<script setup lang="ts">
import { computed, defineAsyncComponent, ref, watch } from 'vue'
import {
  Bot,
  Gauge,
  History,
  LayoutDashboard,
  RefreshCw,
  Sparkles,
  GitCompareArrows,
  ListChecks,
} from '@lucide/vue'
import { reportPair, type ReportPair } from '../reportComparison'
import { runKey } from '../acceptance'
import { getProjectReview } from '../api/projectReview'
import { getProjectScore } from '../api/projectScore'
import type { Project } from '../api/projects'
import { eventLabels, type EventType, type ReviewRoute, type ReviewVisit } from '../projectReview'
import { useResource } from '../composables/useResource'
import ProjectOverview from './ProjectOverview.vue'
import '../styles/acceptance.css'
const ProjectTimeline = defineAsyncComponent(() => import('./ProjectTimeline.vue'))
const ProjectScoreBoard = defineAsyncComponent(() => import('./ProjectScoreBoard.vue'))
const ProjectFeedbackBoard = defineAsyncComponent(() => import('./ProjectFeedbackBoard.vue'))
const ProjectComparisonBoard = defineAsyncComponent(() => import('./ProjectComparisonBoard.vue'))

const props = defineProps<{
  project: Project
  timeline?: unknown
  eventType?: unknown
  score?: unknown
  feedback?: unknown
  reportId?: unknown
  compare?: unknown
  fromReportId?: unknown
  toReportId?: unknown
}>()
const emit = defineEmits<{
  target: [route: ReviewRoute]
  visit: [target: ReviewVisit]
  refresh: []
  busy: [value: boolean]
}>()
const board = ref<HTMLElement>()
const reviewer = ref<InstanceType<typeof ProjectFeedbackBoard>>()
const comparison = ref<InstanceType<typeof ProjectComparisonBoard>>()
const pair = computed(() => reportPair(props.fromReportId, props.toReportId))
const hasPair = computed(() => props.fromReportId !== undefined || props.toReportId !== undefined)
const hasComparison = computed(() => props.compare !== undefined || hasPair.value)
function compareReports(ids?: ReportPair) {
  emit('target', { compare: '1', ...ids })
}
const locked = ref(false)
const hasFeedback = computed(() => props.feedback !== undefined || props.reportId !== undefined)
function lock(value: boolean) {
  locked.value = value
  emit('busy', value)
}
function report(reportId?: string) {
  emit('target', { feedback: '1', reportId })
}
const mode = computed(() => {
  if (hasComparison.value)
    return props.compare === '1' &&
      !hasFeedback.value &&
      props.timeline === undefined &&
      props.eventType === undefined &&
      props.score === undefined &&
      (!hasPair.value || pair.value)
      ? 'comparison'
      : 'invalid'
  if (hasFeedback.value)
    return props.feedback === '1' &&
      (props.reportId === undefined || runKey(props.reportId)) &&
      props.timeline === undefined &&
      props.eventType === undefined &&
      props.score === undefined
      ? 'feedback'
      : 'invalid'
  if (props.score !== undefined)
    return props.score === '1' && props.timeline === undefined && props.eventType === undefined
      ? 'score'
      : 'invalid'
  return props.timeline === '1' || props.eventType !== undefined ? 'timeline' : 'overview'
})
const refreshLabel = computed(() =>
  mode.value === 'score' ? '刷新评分' : mode.value === 'timeline' ? '刷新时间线' : '刷新概览',
)
const filter = computed(() =>
  typeof props.eventType === 'string' && Object.hasOwn(eventLabels, props.eventType)
    ? (props.eventType as EventType)
    : undefined,
)
const {
  data: review,
  problem,
  pending,
  reload,
} = useResource(() => (mode.value === 'overview' ? props.project : undefined), getProjectReview)
const {
  data: result,
  problem: scoreProblem,
  pending: scoring,
  reload: refreshScore,
} = useResource(() => (mode.value === 'score' ? props.project : undefined), getProjectScore)
const timelineKey = ref(0)
function events(type?: EventType) {
  emit('target', { timeline: '1', type })
}
function reset() {
  if (mode.value === 'score') refreshScore()
  else if (mode.value === 'timeline') timelineKey.value++
  else reload()
}
watch(
  mode,
  () => {
    board.value?.focus({ preventScroll: true })
    board.value?.scrollIntoView({ block: 'start' })
  },
  { flush: 'post' },
)
</script>
<template>
  <section class="acceptance project-review" ref="board" tabindex="-1" aria-label="项目复盘">
    <div class="ac-row command">
      <div class="segmented" role="group" aria-label="复盘视图">
        <button :disabled="locked" :aria-pressed="mode === 'overview'" @click="emit('target', {})">
          <LayoutDashboard :size="16" />项目概览
        </button>
        <button
          :disabled="locked"
          :aria-pressed="mode === 'timeline'"
          @click="mode !== 'timeline' && events()"
        >
          <History :size="16" />事件时间线
        </button>
        <button
          :disabled="locked"
          :aria-pressed="mode === 'score'"
          @click="emit('target', { score: '1' })"
        >
          <Gauge :size="16" />项目评分
        </button>
        <button
          :disabled="locked"
          :aria-pressed="mode === 'feedback'"
          @click="mode !== 'feedback' && report()"
        >
          <Bot :size="16" />AI 评审
        </button>
        <button
          :disabled="locked"
          :aria-pressed="mode === 'comparison'"
          @click="mode !== 'comparison' && compareReports()"
        >
          <GitCompareArrows :size="16" />评审对比
        </button>
      </div>
      <button
        v-if="mode === 'feedback'"
        class="btn primary launch"
        :disabled="!reviewer?.canBegin"
        aria-haspopup="dialog"
        @click="reviewer?.begin()"
      >
        <Sparkles :size="16" />发起评审
      </button>
      <button
        v-else-if="mode === 'comparison'"
        class="btn primary launch"
        aria-haspopup="dialog"
        :disabled="!comparison?.canChoose"
        @click="comparison?.choose()"
      >
        <ListChecks :size="16" />选择报告
      </button>
      <button
        v-else-if="mode !== 'invalid'"
        class="btn refresh"
        :aria-label="refreshLabel"
        :title="refreshLabel"
        :disabled="pending || scoring"
        @click="reset"
      >
        <RefreshCw :size="15" :class="{ spin: pending || scoring }" /><span>{{ refreshLabel }}</span>
      </button>
    </div>
    <div v-if="mode === 'invalid'" role="alert" class="ac-alert">
      <template v-if="hasComparison">
        对比地址无效，请选择同一项目的两份不同报告。
        <button class="link-btn" @click="compareReports()">查看最近两份</button>
        <button class="link-btn" @click="report()">打开评审历史</button>
      </template>
      <template v-else-if="hasFeedback">
        评审地址无效，请从历史列表重新选择报告。
        <button class="link-btn" @click="report()">打开评审历史</button>
      </template>
      <template v-else>
        评分地址无效，请选择一个复盘视图。
        <button class="link-btn" @click="emit('target', { score: '1' })">打开项目评分</button>
      </template>
    </div>
    <ProjectComparisonBoard
      v-else-if="mode === 'comparison'"
      :key="project.id"
      ref="comparison"
      :project="project"
      :pair="pair"
      @compare="compareReports"
      @report="report"
      @visit="emit('visit', $event)"
      @overview="emit('target', {})"
    />
    <ProjectFeedbackBoard
      v-else-if="mode === 'feedback'"
      ref="reviewer"
      :key="project.id"
      :project="project"
      :report-id="runKey(reportId) ? reportId : undefined"
      @busy="lock"
      @report="report"
      @score="emit('target', { score: '1' })"
      @events="events"
      @visit="emit('visit', $event)"
      @overview="emit('target', {})"
    />
    <template v-else-if="mode === 'score'">
      <div v-if="scoreProblem" class="ac-alert" role="alert">
        <strong>无法读取项目评分 · {{ scoreProblem.code }}</strong>
        <p>{{ scoreProblem.message }}</p>
        <button class="link-btn" @click="refreshScore">重新读取评分</button>
      </div>
      <p v-else-if="scoring" class="panel page-message" role="status">正在核对分数和评分依据…</p>
      <ProjectScoreBoard
        v-else-if="result"
        :result="result"
        :project="project"
        @visit="emit('visit', $event)"
        @events="events"
        @overview="emit('target', {})"
        @feedback="report()"
      />
    </template>
    <template v-else-if="mode === 'timeline'">
      <div v-if="eventType !== undefined && !filter" role="alert" class="ac-alert">
        事件类型无效，请重新选择。
        <button class="link-btn" @click="events()">查看全部事件</button>
      </div>
      <ProjectTimeline
        v-else
        :key="[project.id, timelineKey].join(':')"
        :project="project"
        :filter="filter"
        @filter="events"
        @visit="emit('visit', $event)"
      />
    </template>
    <div v-else-if="problem" class="ac-alert" role="alert">
      <strong>无法读取项目概览 · {{ problem.code }}</strong>
      <p>{{ problem.message }}</p>
      <button class="link-btn" @click="events()">从时间线核对原记录</button>
    </div>
    <p v-else-if="pending" class="panel page-message" role="status">正在核对项目记录…</p>
    <template v-else-if="review">
      <div
        v-if="review.project.name !== project.name || review.project.status !== project.status"
        class="ac-alert"
        role="alert"
      >
        项目名称或状态已变化，请同步项目信息。<button class="link-btn" @click="emit('refresh')">
          刷新项目
        </button>
      </div>
      <ProjectOverview :review="review" @visit="emit('visit', $event)" @events="events" />
    </template>
  </section>
</template>
<style scoped>
.project-review {
  display: grid;
  gap: 16px;
  grid-template-columns: minmax(0, 1fr);
  font-size: 14px;
  scroll-margin-top: calc(var(--bar) + 12px);
}
.command {
  justify-content: space-between;
}
.command .segmented button {
  font-weight: 550;
  padding-inline: 16px;
}
.refresh,
.launch {
  min-height: 36px;
  padding-inline: 13px;
  font-size: 13px;
}
.project-review :deep(.link-btn) {
  font-size: 13px;
}
@media (max-width: 880px) {
  .project-review {
    gap: 12px;
  }
  .command .segmented button {
    font-size: 13px;
    padding-inline: 10px;
  }
  .refresh,
  .launch {
    padding-inline: 9px;
  }
}
@media (max-width: 720px) {
  .command .segmented button svg {
    display: none;
  }
  .command .segmented button {
    padding-inline: 7px;
  }
  .refresh {
    font-size: 12px;
    padding-inline: 8px;
  }
}
@media (max-width: 560px) {
  .refresh span {
    display: none;
  }
  .refresh {
    min-width: 36px;
    padding: 0;
  }
  .command .segmented {
    flex: 1;
    min-width: 0;
  }
  .command .segmented button {
    flex: 1 1 auto;
    padding-inline: 0;
    white-space: nowrap;
    min-height: 32px;
    font-size: 12px;
  }
  .command .launch {
    flex-basis: 100%;
    min-height: 36px;
  }
}
@media (max-width: 350px) {
  .command .refresh {
    flex-basis: 100%;
  }
  .command .refresh span {
    display: inline;
  }
}
</style>
