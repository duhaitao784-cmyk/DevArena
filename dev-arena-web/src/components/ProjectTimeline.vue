<script setup lang="ts">
import { computed, nextTick, ref, shallowRef, watch } from 'vue'
import {
  Activity,
  ArrowUp,
  Bot,
  ChevronLeft,
  ChevronRight,
  ClipboardCheck,
  Files,
  Flag,
  GitPullRequest,
  History,
  ListFilter,
  Mail,
  FileCheck2,
  MessagesSquare,
  Stamp,
} from '@lucide/vue'
import type { Project } from '../api/projects'
import { getEventPage, type ProjectEvent } from '../api/projectEvents'
import { useResource } from '../composables/useResource'
import {
  eventLabels,
  eventDay,
  eventTime,
  eventStatusLabel,
  type EventType,
  type ReviewVisit,
} from '../projectReview'
import EventEvidence from './EventEvidence.vue'
import { filterOptions } from '../selectOptions'
import ArenaSelect from './ArenaSelect.vue'

const eventOptions = filterOptions('全部事件', eventLabels)
const props = defineProps<{ project: Project; filter?: EventType }>()
const emit = defineEmits<{ filter: [type?: EventType]; visit: [target: ReviewVisit] }>()
const icons = {
  PROJECT_CREATED: Flag,
  INTERVIEW_TURN: MessagesSquare,
  AGENT_EXECUTION: Bot,
  REQUIREMENT_VERSION: Files,
  CHANGE_REQUESTED: GitPullRequest,
  CHANGE_DECIDED: Stamp,
  ACCEPTANCE_RUN: ClipboardCheck,
  INCIDENT_RUN: Activity,
  CLIENT_TASK: Mail,
  CLIENT_DELIVERY: FileCheck2,
}
const list = ref<HTMLElement>(),
  detail = ref<HTMLElement>()
const anchors = shallowRef<ProjectEvent[]>([])
const selected = ref<string>()
watch(
  () => props.filter,
  () => {
    anchors.value = []
    selected.value = undefined
  },
  { flush: 'sync' },
)
const {
  data: page,
  problem,
  pending,
  reload,
} = useResource(
  () => ({ projectId: props.project.id, type: props.filter, after: anchors.value.at(-1) }),
  getEventPage,
)
const current = computed(
  () => page.value?.events.find((item) => item.eventId === selected.value) ?? page.value?.events[0],
)
function focus(el?: HTMLElement) {
  el?.focus({ preventScroll: true })
  el?.scrollIntoView({ block: 'start' })
}
function changePage(direction: number) {
  if (pending.value) return
  const last = page.value?.events.at(-1)
  if (direction > 0) {
    if (!last || !page.value?.nextAfter) return
    anchors.value = [...anchors.value, last]
  } else anchors.value = direction === 0 ? [] : anchors.value.slice(0, -1)
  selected.value = undefined
  focus(list.value)
}
function choose(item: ProjectEvent) {
  selected.value = item.eventId
  if (matchMedia('(max-width:960px)').matches) nextTick(() => focus(detail.value))
}
</script>
<template>
  <div class="timeline">
    <section class="panel ledger" tabindex="-1" ref="list" aria-label="事件列表">
      <header class="ac-row">
        <h2><History :size="18" />事件时间线</h2>
        <ArenaSelect
          class="event-filter"
          label="事件类型"
          align="end"
          :model-value="filter ?? ''"
          :options="eventOptions"
          @update:model-value="emit('filter', $event || undefined)"
        >
          <template #prefix><ListFilter :size="16" aria-hidden="true" /></template>
          <template #option="{ item }">
            <component :is="item.value ? icons[item.value] : ListFilter" :size="16" aria-hidden="true" />
            {{ item.label }}
          </template>
        </ArenaSelect>
      </header>
      <p class="muted note">按发生时间从早到晚排列，时间为本机时区。</p>
      <div v-if="problem" role="alert" class="ac-alert">
        <strong>读取时间线失败 · {{ problem.code }}</strong>
        <p>{{ problem.message }}</p>
        <button class="link-btn" @click="reload">重新读取本页</button>
      </div>
      <p v-else-if="pending" class="page-message" role="status">正在读取时间线…</p>
      <p v-else-if="!page?.events.length" class="page-message" role="status">
        {{ filter ? '该类型暂无事件' : '暂无事件记录' }}
        <button v-if="filter" class="link-btn" @click="emit('filter')">查看全部事件</button>
      </p>
      <ol v-else>
        <li v-for="(item, i) in page.events" :key="item.eventId">
          <strong
            v-if="!i || eventDay(item.occurredAt) !== eventDay(page.events[i - 1]!.occurredAt)"
            class="day"
            >{{ eventDay(item.occurredAt) }}</strong
          >
          <button class="event" :aria-pressed="item === current" @click="choose(item)">
            <span class="symbol"><component :is="icons[item.type]" :size="16" /></span>
            <span class="text">
              <span class="meta"
                ><time :datetime="item.occurredAt">{{ eventTime(item.occurredAt) }}</time> ·
                {{ eventLabels[item.type] }}</span
              >
              <strong>{{ item.title }}</strong>
              <span
                v-if="
                  (item.type === 'ACCEPTANCE_RUN' || item.type === 'INCIDENT_RUN') &&
                  item.details.cleanupStatus === 'REVIEW_REQUIRED'
                "
                class="warning-text"
                >清理待核对</span
              >
            </span>
            <span v-if="item.status" class="ac-tag" :class="item.status">{{
              eventStatusLabel(item)
            }}</span>
            <ChevronRight v-else :size="16" />
          </button>
        </li>
      </ol>
      <div v-if="anchors.length || page?.nextAfter" class="ac-row pages">
        <button class="btn" :disabled="pending || !anchors.length" @click="changePage(-1)">
          <ChevronLeft :size="14" />上一页
        </button>
        <span aria-live="polite">第 {{ anchors.length + 1 }} 页</span>
        <button class="btn" :disabled="pending || !page?.nextAfter" @click="changePage(1)">
          下一页<ChevronRight :size="14" />
        </button>
      </div>
      <button v-if="anchors.length" class="link-btn first" @click="changePage(0)">回到第一页</button>
      <p class="muted note">
        执行、验收与演练按开始时间排列，问答按回答保存时间排列。长任务完成后请刷新时间线。
      </p>
    </section>
    <section v-if="current" class="panel detail" tabindex="-1" ref="detail" aria-label="事件详情">
      <button class="link-btn back" @click="focus(list)"><ArrowUp :size="14" />返回事件列表</button>
      <EventEvidence
        :key="current.eventId"
        :project="project"
        :event="current"
        @visit="emit('visit', $event)"
      />
    </section>
  </div>
</template>
<style scoped>
.timeline {
  display: grid;
  grid-template-columns: minmax(354px, 37%) minmax(0, 1fr);
  gap: 16px;
  align-items: start;
}
.ledger,
.detail {
  scroll-margin-top: calc(var(--bar) + 12px);
  min-width: 0;
}
.ledger.panel {
  padding-inline: 16px;
}
header,
.pages {
  justify-content: space-between;
}
.event-filter {
  width: 144px;
  font-size: 13px;
}
.note {
  font-size: 12px;
  line-height: 1.7;
  margin: 10px 0;
}
.note:last-child {
  margin-bottom: 0;
}
ol {
  margin: 0;
  padding: 0;
  list-style: none;
}
.day {
  display: block;
  color: var(--muted);
  font-size: 12px;
  margin: 14px 0 6px 8px;
}
.event {
  position: relative;
  display: grid;
  grid-template-columns: 30px minmax(0, 1fr) auto;
  gap: 10px;
  text-align: left;
  align-items: center;
  width: 100%;
  border-radius: 11px;
  padding: 9px 10px;
  min-height: 64px;
  color: var(--muted);
}
li:not(:last-child) .event::before {
  content: '';
  position: absolute;
  border-left: 1px solid var(--border);
  top: 50%;
  left: 25px;
  height: 100%;
  pointer-events: none;
}
.event:hover {
  background: var(--hover);
}
.event[aria-pressed='true'] {
  background: var(--primary-soft);
}
.symbol {
  position: relative;
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border-radius: 50%;
  background: var(--surface);
  border: 1px solid var(--border);
  color: var(--primary-text);
}
.event[aria-pressed='true'] .symbol {
  color: white;
  background: var(--primary);
  border-color: var(--primary);
}
.text {
  display: grid;
  gap: 1px;
  font-size: 12px;
}
.meta {
  font-variant-numeric: tabular-nums;
}
.text strong {
  font-size: 14px;
  color: var(--ink);
  font-weight: 600;
}
.event[aria-pressed='true'] .text strong,
.event[aria-pressed='true'] .meta {
  color: var(--primary-text);
}
.ac-tag:is(.SUCCEEDED, .CONFIRMED, .APPROVED) {
  color: var(--success);
  background: var(--success-soft);
}
.ac-tag:is(.PENDING, .PARTIAL) {
  color: var(--warning);
  background: var(--warning-soft);
}
.ac-tag.REJECTED {
  color: var(--fail-text);
  background: var(--fail-soft);
}
.pages {
  font-size: 13px;
  border-top: 1px solid var(--line);
  margin-top: 12px;
  padding-top: 13px;
}
.pages button {
  padding-inline: 10px;
  min-height: 34px;
  font-size: 13px;
}
.first {
  display: flex;
  margin: 6px auto;
}
.back {
  display: none;
}
@media (max-width: 960px) {
  .timeline {
    grid-template-columns: minmax(0, 1fr);
    gap: 12px;
  }
  .back {
    display: inline-flex;
    margin-bottom: 8px;
  }
}
@media (max-width: 485px) {
  .ledger.panel {
    padding-inline: 12px;
  }
  .event {
    padding-inline: 6px;
    gap: 7px;
  }
  li:not(:last-child) .event::before {
    left: 21px;
  }
  .event .text strong {
    font-size: 13px;
  }
  .event-filter {
    width: 116px;
  }
  .event-filter svg {
    display: none;
  }
  .pages button {
    padding-inline: 7px;
  }
}
</style>
