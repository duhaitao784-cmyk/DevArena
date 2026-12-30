<script setup lang="ts">
import { computed } from 'vue'
import {
  ArrowRight,
  ArrowRightLeft,
  BadgeCheck,
  ChevronRight,
  FileSearch,
  ListChecks,
  ListOrdered,
} from '@lucide/vue'
import { duration, runLabels, cleanupLabels } from '../acceptance'
import { incidentLabel } from '../incidents'
import { adviceLabels, changeLabels, entryLabels, type IncidentReview } from '../incidentReview'
import { localTime } from '../projects'

const props = defineProps<{ review: IncidentReview; available: boolean }>()
defineEmits<{ task: [id: string]; source: [id: string]; integration: [] }>()
// 新项目常常三题都在等待同一个前置条件，只提示一次。每题仍保留独立的任务入口。
const preparation = computed(() => {
  const { status, recommendations: steps } = props.review
  const first = steps[0]
  if (status !== 'NOT_RUN' || !first || steps.length < 2) return
  if (steps.every((step) => step.kind === first.kind && step.advice === first.advice)) return first
})
const prioritised = computed(() => {
  const rows = props.review.incidents
  return (
    rows.find((t) => t.status === 'FAILED' || t.status === 'BLOCKED')?.incidentId ??
    rows.find((t) => t.runId)?.incidentId
  )
})
</script>
<template>
  <div class="review-details">
    <section v-if="review.recommendations.length" class="panel advice" aria-label="建议处理顺序">
      <h2><ListOrdered :size="19" />{{ preparation ? '开始演练前' : '建议处理顺序' }}</h2>
      <div v-if="preparation" class="ac-row preparation">
        <p>{{ preparation.advice }}</p>
        <button v-if="available && !review.baseline" class="link-btn" @click="$emit('integration')">
          前往接入验收<ArrowRight :size="14" />
        </button>
      </div>
      <ol v-else>
        <li
          v-for="(item, i) in review.recommendations"
          :key="item.kind + item.incidentId"
          :class="item.kind"
        >
          <span class="number" aria-hidden="true">{{ i + 1 }}</span>
          <div>
            <strong>{{ incidentLabel(item.incidentId) }} · {{ adviceLabels[item.kind] }}</strong>
            <p>{{ item.advice }}</p>
          </div>
          <button v-if="item.runId" class="link-btn" @click="$emit('source', item.runId)">
            {{ item.kind === 'CLEANUP' ? '查看警告报告' : '查看问题报告' }}<ArrowRight :size="14" />
          </button>
          <button v-else-if="available" class="link-btn" @click="$emit('task', item.incidentId)">
            {{ review.scope === 'CURRENT' ? '查看任务' : '查看当前预检' }}<ArrowRight :size="14" />
          </button>
        </li>
      </ol>
    </section>
    <section class="panel subjects" aria-label="逐题复盘">
      <h2><ListChecks :size="19" />逐题复盘</h2>
      <div v-if="review.status === 'PASSED'" class="success-note">
        <BadgeCheck :size="17" />各题最近一次均已验证故障触发、业务结果和清理。
      </div>
      <p v-if="review.cleanupReviewCount" class="ac-alert">
        同题重跑通过后，早期的清理警告仍会保留。请按原报告核对，警告份数不代表当前未取消的预约数。
      </p>
      <article
        v-for="entry in review.incidents"
        :key="entry.incidentId"
        :aria-label="incidentLabel(entry.incidentId) + '复盘'"
      >
        <header class="ac-row">
          <h3>{{ incidentLabel(entry.incidentId) }}</h3>
          <span class="ac-tag" :class="entry.status">{{ entryLabels[entry.status] }}</span>
          <span v-if="entry.previous" class="ac-tag" :class="entry.previous.change">
            <ArrowRightLeft :size="12" />{{ changeLabels[entry.previous.change] }}
          </span>
          <span v-if="entry.cleanupReviewCount" class="ac-tag REVIEW_REQUIRED"
            >{{ entry.cleanupReviewCount }} 份清理警告</span
          >
          <button v-if="entry.runId" class="link-btn" @click="$emit('source', entry.runId)">
            <FileSearch :size="15" />查看原报告
          </button>
          <button
            v-else-if="available && preparation"
            class="link-btn"
            @click="$emit('task', entry.incidentId)"
          >
            查看任务<ArrowRight :size="14" />
          </button>
        </header>
        <p class="caption">
          {{ entry.title }} <span class="muted"> · {{ entry.incidentId }}</span>
        </p>
        <template
          v-if="entry.runId && entry.startedAt && entry.durationMs !== null && entry.cleanupStatus"
        >
          <p class="muted small">
            共 {{ entry.runCount }} 次 · 最近一次
            <time :datetime="entry.startedAt">{{ localTime(entry.startedAt) }}</time> ·
            {{ duration(entry.durationMs) }} · {{ entry.triggered ? '已触发' : '未核实触发' }} ·
            {{ cleanupLabels[entry.cleanupStatus] }}
          </p>
          <div v-if="entry.previous" class="ac-row comparison">
            <span>上次 {{ runLabels[entry.previous.status] }} · {{ entry.previous.code }}</span>
            <ArrowRight :size="14" /><span>本次 {{ entryLabels[entry.status] }} · {{ entry.code }}</span>
            <button class="link-btn" @click="$emit('source', entry.previous.runId)">上次报告</button>
          </div>
          <details :open="entry.incidentId === prioritised">
            <summary>
              <ChevronRight :size="15" />
              <strong>演练证据</strong>
              <code>{{ entry.code }}</code>
            </summary>
            <ul>
              <li v-for="(fact, i) in entry.evidence" :key="i">{{ fact }}</li>
            </ul>
          </details>
        </template>
        <p v-else class="muted small">
          {{ review.scope === 'CURRENT' ? '当前验收范围内尚无演练记录' : '截至所选演练尚无记录' }}
          <template v-if="review.scope === 'CURRENT'">
            · {{ entry.code === 'PREREQUISITES_MET' ? '前置检查已通过' : entry.code }}</template
          >
        </p>
      </article>
    </section>
  </div>
</template>
<style scoped>
.review-details {
  display: grid;
  gap: 16px;
  grid-template-columns: minmax(0, 1fr);
}
h2 {
  margin-bottom: 13px;
}
.advice ol {
  padding: 0;
  margin: 0;
  list-style: none;
  display: grid;
  gap: 9px;
}
.preparation,
.advice li {
  padding: 12px 14px;
  background: var(--canvas);
  border-radius: 10px;
  font-size: 13px;
}
.preparation {
  justify-content: space-between;
}
.advice li {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px 12px;
}
.advice strong {
  color: var(--ink);
  font-size: 14px;
}
.number {
  background: var(--primary-soft);
  color: var(--primary-text);
  border-radius: 7px;
  align-self: start;
  font-weight: 650;
  display: grid;
  place-items: center;
  width: 23px;
  height: 23px;
}
.advice .CLEANUP {
  background: var(--warning-soft);
  color: var(--warning);
}
.CLEANUP strong,
.CLEANUP .link-btn {
  color: inherit;
}
.CLEANUP .number,
.INVESTIGATE .number {
  background: var(--warning-soft);
  color: var(--warning);
}
.CLEANUP .number {
  background: var(--surface);
}
.FIX .number {
  color: var(--fail-text);
  background: var(--fail-soft);
}
.link-btn {
  font-size: 13px;
}
.success-note {
  background: var(--success-soft);
  color: var(--success);
  padding: 11px 13px;
  border-radius: 10px;
  display: flex;
  gap: 8px;
  align-items: center;
  font-size: 13px;
}
article {
  padding-block: 14px;
  min-width: 0;
}
article:first-of-type {
  padding-top: 0;
}
.success-note + article,
.ac-alert + article {
  padding-top: 13px;
}
article:last-child {
  padding-bottom: 0;
}
article + article {
  border-top: 1px solid var(--line);
}
h3 {
  font-size: 16px;
}
header .link-btn {
  margin-left: auto;
}
.ac-tag.RECOVERED {
  background: var(--success-soft);
  color: var(--success);
}
.ac-tag.CHANGED {
  background: var(--primary-soft);
  color: var(--primary-text);
}
.caption {
  margin: 2px 0;
}
.caption span {
  font-size: 12px;
}
.comparison {
  font-size: 12px;
  color: var(--text);
  margin-top: 5px;
}
.comparison .link-btn {
  font-size: 12px;
}
details {
  margin-top: 9px;
  background: var(--canvas);
  border-radius: 10px;
  font-size: 13px;
}
summary {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 10px 13px;
  list-style: none;
  cursor: pointer;
}
summary strong {
  color: var(--ink);
  flex: none;
}
summary svg {
  color: var(--primary-text);
}
summary code {
  font:
    12px/1.5 ui-monospace,
    monospace;
  color: var(--muted);
}
details[open] svg {
  transform: rotate(90deg);
}
ul {
  padding: 0 15px 12px 37px;
  margin: 0;
  display: grid;
  gap: 4px;
}
ul li::marker {
  color: var(--primary-text);
}
@media (max-width: 650px) {
  .advice li {
    grid-template-columns: auto minmax(0, 1fr);
    gap: 4px 9px;
    padding: 10px;
  }
  .advice .link-btn {
    grid-column: 2;
    justify-self: start;
  }
  .review-details {
    gap: 12px;
  }
  .comparison {
    display: grid;
    justify-items: start;
    gap: 3px;
  }
  .comparison svg {
    display: none;
  }
  summary {
    padding: 9px;
  }
  ul {
    padding: 0 12px 12px 28px;
  }
}
</style>
