<script setup lang="ts">
import { computed, defineAsyncComponent, ref, watch } from 'vue'
import { Gauge, History, LayoutDashboard, RefreshCw } from '@lucide/vue'
import { getProjectReview } from '../api/projectReview'
import { getProjectScore } from '../api/projectScore'
import type { Project } from '../api/projects'
import { eventLabels, type EventType, type ReviewRoute, type ReviewVisit } from '../projectReview'
import { useResource } from '../composables/useResource'
import ProjectOverview from './ProjectOverview.vue'
import '../styles/acceptance.css'
const ProjectTimeline = defineAsyncComponent(() => import('./ProjectTimeline.vue'))
const ProjectScoreBoard = defineAsyncComponent(() => import('./ProjectScoreBoard.vue'))

const props = defineProps<{
  project: Project
  timeline?: unknown
  eventType?: unknown
  score?: unknown
}>()
const emit = defineEmits<{ target: [route: ReviewRoute]; visit: [target: ReviewVisit]; refresh: [] }>()
const board = ref<HTMLElement>()
const mode = computed(() => {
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
        <button :aria-pressed="mode === 'overview'" @click="emit('target', {})">
          <LayoutDashboard :size="16" />项目概览
        </button>
        <button :aria-pressed="mode === 'timeline'" @click="mode !== 'timeline' && events()">
          <History :size="16" />事件时间线
        </button>
        <button :aria-pressed="mode === 'score'" @click="emit('target', { score: '1' })">
          <Gauge :size="16" />项目评分
        </button>
      </div>
      <button
        v-if="mode !== 'invalid'"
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
      评分地址无效，请选择一个复盘视图。
      <button class="link-btn" @click="emit('target', { score: '1' })">打开项目评分</button>
    </div>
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
.refresh {
  min-height: 36px;
  padding-inline: 13px;
  font-size: 13px;
}
.project-review :deep(.link-btn) {
  font-size: 13px;
}
@media (max-width: 600px) {
  .project-review {
    gap: 12px;
  }
  .command .segmented button {
    font-size: 13px;
    padding-inline: 10px;
  }
  .refresh {
    padding-inline: 9px;
  }
}
@media (max-width: 530px) {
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
@media (max-width: 418px) {
  .refresh span {
    display: none;
  }
  .refresh {
    min-width: 36px;
    padding: 0;
  }
}
@media (max-width: 350px) {
  .command .segmented button {
    font-size: 12px;
    padding-inline: 5px;
  }
}
</style>
