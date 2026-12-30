<script setup lang="ts">
import { computed, defineAsyncComponent, ref, watch } from 'vue'
import { History, LayoutDashboard, RefreshCw } from '@lucide/vue'
import { getProjectReview } from '../api/projectReview'
import type { Project } from '../api/projects'
import { eventLabels, type EventType, type ReviewRoute, type ReviewVisit } from '../projectReview'
import { useResource } from '../composables/useResource'
import ProjectOverview from './ProjectOverview.vue'
import '../styles/acceptance.css'
const ProjectTimeline = defineAsyncComponent(() => import('./ProjectTimeline.vue'))

const props = defineProps<{ project: Project; timeline: boolean; eventType?: unknown }>()
const emit = defineEmits<{ target: [route: ReviewRoute]; visit: [target: ReviewVisit]; refresh: [] }>()
const board = ref<HTMLElement>()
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
} = useResource(() => (props.timeline ? undefined : props.project), getProjectReview)
const timelineKey = ref(0)
function events(type?: EventType) {
  emit('target', { timeline: '1', type })
}
function reset() {
  if (props.timeline) timelineKey.value++
  else reload()
}
watch(
  () => props.timeline,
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
        <button :aria-pressed="!timeline" @click="emit('target', {})">
          <LayoutDashboard :size="16" />项目概览
        </button>
        <button :aria-pressed="timeline" @click="!timeline && events()">
          <History :size="16" />事件时间线
        </button>
      </div>
      <button class="btn refresh" :disabled="pending" @click="reset">
        <RefreshCw :size="15" :class="{ spin: pending }" />{{ timeline ? '刷新时间线' : '刷新概览' }}
      </button>
    </div>
    <template v-if="timeline">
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
@media (max-width: 400px) {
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
@media (max-width: 345px) {
  .refresh svg {
    display: none;
  }
}
</style>
