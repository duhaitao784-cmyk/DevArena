<script setup lang="ts">
import { computed, defineAsyncComponent, nextTick, ref } from 'vue'
import {
  Activity,
  ArrowRight,
  ChartNoAxesColumn,
  ChevronRight,
  ClipboardCheck,
  FileSearch,
  GitPullRequest,
  Lightbulb,
  ListChecks,
} from '@lucide/vue'
import type { ProjectScore } from '../api/projectScore'
import type { Project } from '../api/projects'
import { javaPractice } from '../content'
import type { EventType, ReviewVisit } from '../projectReview'
import {
  type Area,
  displayPoints as show,
  evidenceTarget,
  firstArea,
  itemLabels,
  nextStep,
} from '../projectScore'
import ScoreSummary from './ScoreSummary.vue'
import ReviewFindings from './ReviewFindings.vue'
import ScoreMeter from './ScoreMeter.vue'

const ScoreLosses = defineAsyncComponent(() => import('./ScoreLosses.vue'))
const props = defineProps<{ project: Project; result: ProjectScore }>()
const emit = defineEmits<{
  visit: [target: ReviewVisit]
  overview: []
  events: [type?: EventType]
  feedback: []
}>()
const icons = {
  REQUIREMENTS: ListChecks,
  CHANGES: GitPullRequest,
  IMPLEMENTATION: ClipboardCheck,
  INCIDENTS: Activity,
}
const selected = ref<Area>()
const evidence = ref<HTMLElement>()
const dimension = computed(() => {
  const { dimensions, verification } = props.result
  const current = selected.value ?? firstArea(dimensions, verification)
  return dimensions.find((area) => area.id === current)!
})
const items = computed(() =>
  dimension.value.items.map((row) => ({
    ...row,
    next: nextStep(row, props.result.verification),
    link: evidenceTarget(row.id, props.result.verification),
  })),
)
const run = computed(() => props.result.verification.acceptance)
const incidents = computed(() => props.result.verification.incidents)
function choose(id: Area) {
  selected.value = id
  if (matchMedia('(max-width: 880px)').matches)
    nextTick(() => {
      evidence.value?.focus({ preventScroll: true })
      evidence.value?.scrollIntoView({ block: 'nearest' })
    })
}
function open({ to }: ReturnType<typeof evidenceTarget>) {
  if (to.view === 'overview') emit('overview')
  else emit('visit', to)
}
</script>

<template>
  <div class="score-board">
    <ScoreSummary :result="result" />
    <p v-if="javaPractice && project.scenarioId === 'study-room'" class="muted">
      Java 边界自测不计入项目评分。请在「接入验收」查看练习进度。
    </p>
    <div class="assessment">
      <section class="panel dimensions" aria-label="评分维度">
        <h2><ChartNoAxesColumn :size="19" />评分维度</h2>
        <div role="group" aria-label="选择评分维度">
          <button
            v-for="area in result.dimensions"
            :key="area.id"
            :aria-pressed="area.id === dimension.id"
            @click="choose(area.id)"
          >
            <span class="row">
              <component :is="icons[area.id]" :size="17" />
              <strong>{{ area.title }}</strong>
              <span class="fraction" v-if="area.points.applicable"
                >{{ show(area.points.earned) }} / {{ area.points.applicable }}</span
              >
              <span class="fraction muted" v-else>{{ itemLabels[area.items[0]!.state] }}</span>
              <ChevronRight :size="15" />
            </span>
            <ScoreMeter :points="area.points" />
            <span class="meta">
              <template v-if="area.points.excluded">{{ area.points.excluded }} 分未计入</template>
              <template v-else>
                <span :class="{ lost: area.points.lost }">失分 {{ show(area.points.lost) }}</span>
                <span :class="{ pending: area.points.pending }"
                  >待评 {{ show(area.points.pending) }}</span
                >
              </template>
            </span>
          </button>
        </div>
      </section>

      <section class="panel evidence" aria-label="评分依据" ref="evidence" tabindex="-1">
        <header class="ac-row">
          <h2><FileSearch :size="19" />{{ dimension.title }} · 评分依据</h2>
          <span class="muted small">权重 {{ dimension.points.weight }} 分</span>
        </header>
        <article v-for="row in items" :key="row.id" :aria-label="row.title">
          <div class="ac-row">
            <h3>{{ row.title }}</h3>
            <span class="ac-tag" :class="row.state">{{ itemLabels[row.state] }}</span>
          </div>
          <div class="parts" v-if="row.counts">
            <span
              >已得 <b>{{ show(row.points.earned) }}</b> / {{ row.points.weight }} 分</span
            >
            <span :class="{ lost: row.counts.missed }"
              >失分 <b>{{ show(row.points.lost) }}</b></span
            >
            <span :class="{ pending: row.state !== 'SCORED' }"
              >待评 <b>{{ show(row.points.pending) }}</b></span
            >
          </div>
          <p v-else class="muted small">{{ row.points.excluded }} 分未计入</p>
          <p>{{ row.detail }}</p>
          <p v-if="row.id === 'ACCEPTANCE_CHECKS' && run" class="muted small">
            接入 v{{ run.integrationVersion }} · 应用 {{ run.applicationVersion }} · 用例 v{{
              run.suiteVersion
            }}
          </p>
          <p v-if="row.id === 'INCIDENT_RESULTS' && incidents?.catalogRevision" class="muted small">
            目录 v{{ incidents.catalogRevision }} · 本轮 {{ incidents.runCount }} 份报告 ·
            {{ incidents.cleanupReviewCount }} 份清理警告
          </p>
          <div class="tip" v-if="row.next">
            <Lightbulb :size="16" /><span>{{ row.next }}</span>
          </div>
          <ScoreLosses
            v-if="row.counts?.missed"
            :row="row"
            :verification="result.verification"
            :project="project"
            @visit="emit('visit', $event)"
          />
          <div class="ac-row actions">
            <button class="link-btn" @click="open(row.link)">
              {{ row.link.label }}<ArrowRight :size="14" />
            </button>
            <button
              v-if="row.id === 'TURN_ANALYSIS' && row.counts?.total"
              class="link-btn"
              @click="emit('events', 'INTERVIEW_TURN')"
            >
              回看访谈问答<ArrowRight :size="14" />
            </button>
          </div>
        </article>
      </section>
    </div>

    <ReviewFindings
      v-if="result.findings.length"
      :project-id="result.projectId"
      :findings="result.findings"
      wide
      @visit="emit('visit', $event)"
      @events="emit('events', $event)"
    />
    <p class="muted small scope">
      评分使用已保存的项目记录。想了解先改哪一项、如何验证，可以单独发起评审或查阅历史报告。
      <button class="link-btn" @click="emit('feedback')">打开 AI 评审<ArrowRight :size="14" /></button>
    </p>
  </div>
</template>

<style scoped>
.score-board {
  --score-earned: var(--primary);
  --score-lost: #dd526b;
  --score-pending: #e5a340;
  --score-excluded: var(--border);
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 16px;
  font-variant-numeric: tabular-nums;
}
.assessment {
  display: grid;
  grid-template-columns: minmax(322px, 35%) minmax(0, 1fr);
  gap: 16px;
  align-items: start;
}
.dimensions [role='group'] {
  display: grid;
  gap: 5px;
  margin-top: 10px;
}
.dimensions button {
  display: grid;
  gap: 9px;
  text-align: left;
  border: 1px solid transparent;
  border-radius: 11px;
  padding: 10px 12px;
  min-width: 0;
  color: var(--ink);
  overflow-wrap: anywhere;
}
.dimensions button:hover {
  background: var(--canvas);
}
.dimensions button[aria-pressed='true'] {
  background: var(--primary-soft);
  border-color: color-mix(in srgb, var(--primary) 25%, transparent);
  color: var(--primary-text);
}
.row {
  display: flex;
  align-items: center;
  gap: 7px;
}
.row svg,
.tip svg {
  flex-shrink: 0;
}
.fraction {
  margin-left: auto;
  white-space: nowrap;
  font-weight: 600;
}
.meta {
  display: flex;
  gap: 14px;
  font-size: 12px;
  color: var(--muted);
}
.lost {
  color: var(--fail-text);
}
.pending {
  color: var(--warning);
}
.evidence {
  min-width: 0;
  scroll-margin-top: calc(var(--bar) + 10px);
}
header {
  justify-content: space-between;
  padding-bottom: 12px;
}
article {
  border-top: 1px solid var(--line);
  padding: 16px 0 12px;
  overflow-wrap: anywhere;
}
article:last-child {
  padding-bottom: 0;
}
article h3 {
  font-size: 15px;
}
article p {
  margin-top: 9px;
}
.ac-tag.WAITING,
.ac-tag.PARTIAL {
  color: var(--warning);
  background: var(--warning-soft);
}
.parts {
  display: flex;
  gap: 10px 22px;
  flex-wrap: wrap;
  padding: 12px 14px;
  margin: 12px 0;
  border-radius: 10px;
  background: var(--canvas);
  font-size: 13px;
}
.parts b {
  font-size: 16px;
  margin-left: 3px;
}
.parts span:first-child b {
  color: var(--primary-text);
}
.tip {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-top: 13px;
  line-height: 1.7;
  font-size: 13px;
}
.tip svg {
  color: var(--primary-text);
  margin-top: 3px;
}
.actions {
  margin-top: 10px;
  column-gap: 18px;
}
.scope {
  padding: 0 4px;
  line-height: 1.7;
}
@media (max-width: 880px) {
  .assessment {
    grid-template-columns: minmax(0, 1fr);
  }
  .dimensions [role='group'] {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 600px) {
  .assessment,
  .score-board {
    gap: 12px;
  }
  .row svg:last-child {
    display: none;
  }
  .row {
    gap: 6px;
    flex-wrap: wrap;
  }
  .fraction {
    width: 100%;
    margin-left: 0;
  }
  .dimensions button {
    padding: 8px;
    gap: 6px;
  }
  .meta {
    gap: 5px;
    flex-wrap: wrap;
  }
  .parts {
    gap: 7px 15px;
    padding: 10px 12px;
  }
}
@media (max-width: 419px) {
  .dimensions button {
    font-size: 13px;
  }
  .meta {
    display: none;
  }
  .row svg {
    width: 15px;
  }
}
</style>
