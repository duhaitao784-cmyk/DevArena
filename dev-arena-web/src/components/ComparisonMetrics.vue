<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { ArrowRight, ChartColumn, ChevronDown } from '@lucide/vue'
import type { ReportComparison } from '../api/reportComparison'
import { practiceLink } from '../projectFeedback'
import { changes, progressKeys, progressLabels, signed, type ProgressKey } from '../reportComparison'
import {
  areas,
  itemLabels,
  displayPoints as show,
  type Metric,
  type Points,
  type Area,
} from '../projectScore'
import type { ReviewVisit } from '../projectReview'
import CopyCode from './CopyCode.vue'

const props = defineProps<{ result: ReportComparison }>()
const emit = defineEmits<{ visit: [target: ReviewVisit]; overview: [] }>()
const sideNames = { before: '前一次', after: '后一次' }
const sides = ['before', 'after'] as const
const all = computed(() => props.result.dimensions.flatMap((d) => d.items))
const area = ref<Area>()
const filter = ref<ProgressKey>()
const expanded = ref<Metric>()
const list = ref<HTMLElement>()
const rows = computed(() => {
  const group = props.result.dimensions.find((d) => d.id === area.value)
  const items = filter.value ? props.result.progress[filter.value] : (group?.items ?? all.value)
  return [...items].sort((a, b) => Number(a.change === 'UNCHANGED') - Number(b.change === 'UNCHANGED'))
})
watch(
  rows,
  (items) => {
    expanded.value = items[0]?.id
  },
  { immediate: true },
)
function selectArea(id: Area) {
  filter.value = undefined
  area.value = area.value === id ? undefined : id
  if (matchMedia('(max-width:740px)').matches)
    nextTick(() => {
      list.value?.focus({ preventScroll: true })
      list.value?.scrollIntoView({ block: 'start' })
    })
}
function selectGroup(key?: ProgressKey) {
  area.value = undefined
  filter.value = key
}
function earned(p: Points) {
  return p.applicable ? show(p.earned) + ' / ' + p.applicable : '不适用'
}
function linkFor(id: Metric, side: 'before' | 'after') {
  const report = side === 'before' ? props.result.from : props.result.to
  const v = report.assessment.verification
  const link = practiceLink(report, id)
  const runId =
    id === 'ACCEPTANCE_CHECKS'
      ? v.latestRunId
      : id === 'INCIDENT_RESULTS'
        ? v.incidents?.asOfRunId
        : null
  const previousBase = props.result.from.assessment.verification.incidents?.acceptanceRunId
  const nextBase = props.result.to.assessment.verification.incidents?.acceptanceRunId
  const baseline =
    id === 'INCIDENT_RESULTS' && previousBase !== nextBase ? v.incidents?.acceptanceRunId : null
  return { link: runId || side === 'after' ? link : undefined, runId, baseline }
}
function visit({ to }: ReturnType<typeof practiceLink>) {
  if (to.view === 'overview') emit('overview')
  else emit('visit', to)
}
const details = computed(() => {
  const row = rows.value.find((i) => i.id === expanded.value)
  return row ? sides.map((s) => ({ when: sideNames[s], item: row[s], ...linkFor(row.id, s) })) : []
})
</script>
<template>
  <section class="panel breakdown" aria-label="维度与指标变化">
    <header class="ac-row">
      <h2><ChartColumn :size="18" />维度变化</h2>
      <span>原始分 · 后一次减前一次</span>
      <div class="totals">
        <span>已得 {{ signed(result.delta.earned) }}</span
        ><span>失分 {{ signed(result.delta.lost) }}</span
        ><span>待评 {{ signed(result.delta.pending) }}</span>
      </div>
    </header>
    <div class="areas" role="group" aria-label="按维度查看依据">
      <button
        v-for="d in result.dimensions"
        :key="d.id"
        :aria-pressed="area === d.id"
        @click="selectArea(d.id)"
      >
        <span class="area-name"
          ><b>{{ d.title }}</b>
          <strong v-if="d.delta.applicable" class="scope">范围变化</strong>
          <strong
            v-else-if="d.after.applicable"
            :class="{
              gain: d.delta.earned > 0 && d.items.some((i) => i.change === 'IMPROVED'),
              loss: d.delta.earned < 0 && d.delta.lost > 0,
            }"
            >{{ signed(d.delta.earned) }}</strong
          >
        </span>
        <span v-for="s in sides" :key="s" class="bar">
          <span>{{ s === 'before' ? '前' : '后' }}</span>
          <span class="track" :class="s" aria-hidden="true">
            <i :style="{ width: (100 * d[s].earned) / d[s].weight + '%' }" />
          </span>
          <span>{{ earned(d[s]) }}</span>
        </span>
      </button>
    </div>
    <div class="evidence" ref="list" tabindex="-1">
      <div class="ac-row toolbar">
        <h3>{{ area ? areas[area] + ' · ' : '' }}指标依据</h3>
        <div class="filters" role="group" aria-label="按进展筛选指标">
          <button :aria-pressed="!filter && !area" @click="selectGroup()">全部 {{ all.length }}</button>
          <button
            v-for="key in progressKeys"
            :key="key"
            :aria-pressed="filter === key"
            :disabled="!result.progress[key].length"
            @click="selectGroup(key)"
          >
            {{ progressLabels[key] }} {{ result.progress[key].length }}
          </button>
        </div>
      </div>
      <p class="help">失分与待评按后一次记录统计，同一指标可能属于多组。</p>
      <div v-for="row in rows" :key="row.id" class="item">
        <button
          class="metric"
          :aria-expanded="expanded === row.id"
          @click="expanded = expanded === row.id ? undefined : row.id"
        >
          <strong>{{ row.title }}</strong>
          <span class="badge" :class="row.change">{{ changes[row.change] }}</span>
          <span class="grades"
            >{{ row.before.points.applicable ? show(row.before.points.earned) : '不适用'
            }}<ArrowRight :size="13" />{{
              row.after.points.applicable ? show(row.after.points.earned) : '不适用'
            }}</span
          >
          <ChevronDown :size="16" />
        </button>
        <div class="details" v-if="expanded === row.id">
          <section
            v-for="{ when, item, link, runId, baseline } in details"
            :key="when"
            :aria-label="when + '依据'"
          >
            <div class="line">
              <b>{{ when }}</b><span>{{ itemLabels[item.state] }}</span>
            </div>
            <p>{{ item.detail }}</p>
            <p v-if="item.counts" class="figures">
              达标 {{ item.counts.met }} · 未达标 {{ item.counts.missed }} · 待评
              {{ item.counts.pending }} · 共 {{ item.counts.total }}
            </p>
            <p class="figures" v-if="item.points.applicable">
              已得 {{ earned(item.points) }} · 失分 {{ show(item.points.lost) }} · 待评
              {{ show(item.points.pending) }}
            </p>
            <div v-if="baseline" class="source">
              验收基线 <CopyCode :value="baseline" :label="'复制' + when + '验收基线编号'" />
            </div>
            <div v-if="runId" class="source">
              {{ item.id === 'INCIDENT_RESULTS' ? '截止演练' : '验收报告' }}
              <CopyCode :value="runId" :label="'复制' + when + '记录编号'" />
            </div>
            <div v-if="link || baseline" class="ac-row">
              <button
                v-if="baseline"
                class="link-btn"
                @click="emit('visit', { view: 'acceptance', runId: baseline })"
              >
                查看验收基线<ArrowRight :size="13" />
              </button>
              <button v-if="link" class="link-btn" @click="visit(link)">
                {{ link.label }}<ArrowRight :size="13" />
              </button>
            </div>
          </section>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.breakdown {
  font-variant-numeric: tabular-nums;
}
header,
.totals,
.bar,
.help,
.figures,
.line,
.badge {
  font-size: 12px;
  color: var(--muted);
}
.totals,
.line,
.filters,
.grades,
.area-name,
.metric {
  display: flex;
  align-items: center;
  gap: 8px;
}
.totals {
  margin-left: auto;
  gap: 14px;
  color: var(--text);
  font-size: 13px;
  flex-wrap: wrap;
}
.areas {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  margin: 15px 0 21px;
}
.areas button {
  border: 1px solid var(--border);
  border-radius: 10px;
  padding: 13px 14px;
  text-align: left;
  min-width: 0;
}
.areas button:hover,
.areas button[aria-pressed='true'] {
  border-color: var(--primary);
}
.areas button[aria-pressed='true'] {
  background: color-mix(in srgb, var(--primary-soft) 50%, var(--surface));
}
.area-name {
  justify-content: space-between;
  color: var(--ink);
  padding-bottom: 5px;
  flex-wrap: wrap;
  gap: 2px;
}
.area-name strong {
  font-size: 13px;
  font-weight: 650;
  color: var(--muted);
}
.area-name .gain {
  color: var(--success);
}
.area-name .loss {
  color: var(--fail-text);
}
.area-name .scope {
  color: var(--primary-text);
  font-size: 12px;
}
.bar {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) 62px;
  align-items: center;
  gap: 7px;
  margin-top: 4px;
}
.bar span:last-child {
  text-align: right;
}
.track,
.track i {
  display: block;
  border-radius: 6px;
  height: 6px;
  background: var(--line);
}
.track i {
  background: #939bad;
}
.track.after i {
  background: var(--primary);
}
.evidence {
  scroll-margin-top: calc(var(--bar) + 12px);
}
.toolbar {
  justify-content: space-between;
}
h3 {
  font-size: 16px;
}
.filters {
  flex-wrap: wrap;
  gap: 5px;
}
.filters button {
  font-size: 13px;
  min-height: 30px;
  border-radius: 7px;
  padding: 4px 10px;
  color: var(--text);
  background: var(--canvas);
}
.filters button:hover:not(:disabled) {
  background: var(--hover);
}
.filters button[aria-pressed='true'] {
  background: var(--primary-soft);
  color: var(--primary-text);
  font-weight: 600;
}
.filters button:disabled {
  opacity: 1;
  color: var(--muted);
  background: transparent;
}
.help {
  margin: 5px 0 10px;
}
.item {
  border-top: 1px solid var(--line);
}
.metric {
  width: 100%;
  min-height: 45px;
  text-align: left;
  padding: 9px 2px;
  gap: 11px;
}
.metric strong {
  font-size: 14px;
  color: var(--ink);
  font-weight: 550;
}
.metric:hover strong,
.metric[aria-expanded='true'] strong {
  color: var(--primary-text);
}
.metric[aria-expanded='true'] > svg {
  transform: rotate(180deg);
}
.badge {
  background: var(--hover);
  border-radius: 6px;
  padding: 1px 7px;
}
.IMPROVED {
  color: var(--success);
  background: var(--success-soft);
}
.REGRESSED,
.NEW_LOSS {
  color: var(--fail-text);
  background: var(--fail-soft);
}
.MORE_PENDING,
.MIXED {
  color: var(--warning);
  background: var(--warning-soft);
}
.SCOPE_CHANGED,
.EVIDENCE_CHANGED {
  color: var(--primary-text);
  background: var(--primary-soft);
}
.grades {
  margin-left: auto;
  font-size: 13px;
  white-space: nowrap;
}
.details {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  padding-bottom: 12px;
}
.details section {
  padding: 12px 15px;
  border-radius: 10px;
  font-size: 13px;
  background: var(--canvas);
  min-width: 0;
}
.line b {
  color: var(--ink);
  font-size: 13px;
}
.details p {
  margin-top: 3px;
}
.details .link-btn {
  margin-top: 2px;
}
.source {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 0 8px;
  font-size: 12px;
  color: var(--muted);
  margin-top: 3px;
}
@media (max-width: 1120px) {
  .source {
    display: block;
  }
}
@media (max-width: 1100px) {
  .areas {
    gap: 7px;
  }
  .areas button {
    padding: 10px;
  }
}
@media (max-width: 960px) {
  .areas {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 740px) {
  .details {
    grid-template-columns: minmax(0, 1fr);
  }
  .totals {
    width: 100%;
    margin-left: 0;
    gap: 5px 11px;
  }
  .filters button {
    font-size: 12px;
    padding: 4px 7px;
  }
}
@media (max-width: 540px) {
  .bar {
    grid-template-columns: auto 1fr auto;
    gap: 4px;
  }
  .area-name {
    font-size: 13px;
  }
  .area-name strong {
    font-size: 12px;
  }
  .metric {
    display: grid;
    grid-template-columns: minmax(0, 1fr) auto auto;
    gap: 3px 7px;
  }
  .badge {
    justify-self: start;
    grid-row: 2;
  }
  .grades,
  .metric > svg {
    grid-row: 1/3;
  }
  .grades {
    grid-column: 2;
  }
  .metric > svg {
    grid-column: 3;
  }
  .grades {
    font-size: 12px;
    gap: 4px;
  }
  .details section {
    padding: 10px 12px;
  }
}
@media (max-width: 390px) {
  .areas button {
    padding: 9px 7px;
  }
  .area-name {
    font-size: 12px;
  }
  .metric .grades {
    grid-row: 2;
    grid-column: 2;
  }
  .metric strong {
    grid-column: 1/3;
  }
}
</style>
