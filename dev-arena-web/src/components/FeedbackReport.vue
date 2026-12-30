<script setup lang="ts">
import { computed } from 'vue'
import {
  ArrowRight,
  BadgeCheck,
  Bot,
  ChevronDown,
  Download,
  FileCheck2,
  ListOrdered,
  Target,
} from '@lucide/vue'
import { metricOf, providers, type ReviewReceipt } from '../api/projectFeedback'
import { displayPoints as show, itemLabels, type Metric } from '../projectScore'
import { downloadFeedback, practiceLink, reportMark } from '../projectFeedback'
import { eventDay, eventTime, type ReviewVisit } from '../projectReview'
import CopyCode from './CopyCode.vue'

const props = defineProps<{
  report: ReviewReceipt & { createdAt?: string }
  temporary?: boolean
  loadingTime?: boolean
}>()
const emit = defineEmits<{ score: []; visit: [destination: ReviewVisit]; overview: []; retry: [] }>()
const feedback = computed(() => props.report.feedback)
const score = computed(() => feedback.value.assessment)
function reference<T extends { metric: Metric }>(entry: T) {
  return {
    ...entry,
    title: metricOf(score.value, entry.metric).title,
    link: practiceLink(feedback.value, entry.metric),
  }
}
const steps = computed(() => feedback.value.nextSteps.map(reference))
const strengths = computed(() => feedback.value.strengths.map(reference))
function open({ to }: ReturnType<typeof practiceLink>) {
  if (to.view === 'overview') emit('overview')
  else emit('visit', to)
}
</script>
<template>
  <article class="panel feedback-report" aria-label="评审报告">
    <header class="ac-row heading">
      <h2><Bot :size="21" />{{ temporary ? '临时评审结果' : '项目评审报告' }}</h2>
      <span class="origin" v-if="feedback.provider">{{ providers[feedback.provider] }}</span>
      <time v-if="report.createdAt" :datetime="report.createdAt"
        >{{ eventDay(report.createdAt) }} {{ eventTime(report.createdAt, true) }}</time
      >
      <button
        v-if="temporary || report.createdAt"
        class="link-btn"
        :aria-label="temporary ? '下载临时回执 · JSON' : '下载报告 · JSON'"
        @click="downloadFeedback(report, report.createdAt)"
      >
        <Download :size="15" /><span>{{ temporary ? '下载临时回执' : '下载报告' }} · </span>JSON
      </button>
      <button v-else-if="!loadingTime" class="link-btn" @click="emit('retry')">
        按编号读取完整报告
      </button>
    </header>
    <div class="lead">
      <div class="mark">
        <span>{{ score.status === 'SCORED' ? '评审时的得分' : '评审时的分数区间' }}</span>
        <div>
          <strong>{{ reportMark(score) }}</strong> 分
        </div>
      </div>
      <p>{{ feedback.summary }}</p>
    </div>

    <section aria-label="改进建议">
      <h3><ListOrdered :size="18" />下一步练习<span class="muted">按优先级排列</span></h3>
      <ol>
        <li v-for="step in steps" :key="step.metric">
          <span class="ordinal">{{ step.priority }}</span>
          <div>
            <div class="ac-row">
              <h4>{{ step.goal }}</h4>
              <span class="topic">{{ step.title }}</span>
            </div>
            <p class="action">{{ step.action }}</p>
            <p class="verify">
              <Target :size="15" /><span><b>如何验证</b>{{ step.verify }}</span>
            </p>
            <div class="proof">
              <span>依据 · {{ step.evidence }}</span>
              <button v-if="!temporary" class="link-btn" @click="open(step.link)">
                {{ step.link.label }}<ArrowRight :size="14" />
              </button>
            </div>
          </div>
        </li>
      </ol>
    </section>

    <section v-if="strengths.length" aria-label="值得保留的实践" class="good">
      <h3><BadgeCheck :size="18" />值得保留的实践</h3>
      <div class="cards">
        <div v-for="s in strengths" :key="s.metric">
          <h4>{{ s.title }}</h4>
          <p>{{ s.comment }}</p>
          <div class="proof">
            <span>依据 · {{ s.evidence }}</span>
            <button v-if="!temporary" class="link-btn" @click="open(s.link)">
              {{ s.link.label }}<ArrowRight :size="14" />
            </button>
          </div>
        </div>
      </div>
    </section>
    <details>
      <summary>
        <FileCheck2 :size="17" />评审时的评分依据<span>规则 v{{ score.rulesVersion }}</span
        ><ChevronDown :size="16" />
      </summary>
      <div class="totals">
        适用 {{ score.points.applicable }} 分 · 已得 {{ show(score.points.earned) }} · 失分
        {{ show(score.points.lost) }} · 待评 {{ show(score.points.pending) }} · 未计入
        {{ score.points.excluded }}
      </div>
      <section v-for="area in score.dimensions" :key="area.id">
        <h4>
          {{ area.title
          }}<span>{{
            area.points.applicable
              ? show(area.points.earned) + ' / ' + area.points.applicable + ' 分'
              : '不适用'
          }}</span>
        </h4>
        <div class="metric" v-for="row in area.items" :key="row.id">
          <strong>{{ row.title }} · {{ itemLabels[row.state] }}</strong>
          <span v-if="row.counts"
            >已得 {{ show(row.points.earned) }} · 失分 {{ show(row.points.lost) }} · 待评
            {{ show(row.points.pending) }}</span
          >
          <p>{{ row.detail }}</p>
        </div>
      </section>
    </details>
    <footer>
      <div class="ac-row">报告编号<CopyCode :value="report.id" label="复制报告编号" /></div>
      <p>评语和评分依据保留生成时的状态。需求与变更清单显示当前记录，验收和演练可按报告编号回查。</p>
      <div class="ac-row">
        <span>评语仅基于汇总记录，请结合原始证据判断。</span>
        <button v-if="!temporary" class="link-btn" @click="emit('score')">
          查看当前评分<ArrowRight :size="14" />
        </button>
      </div>
    </footer>
  </article>
</template>
<style scoped>
.feedback-report {
  font-size: 14px;
  line-height: 1.75;
}
.heading {
  gap: 9px;
}
.heading time,
footer,
.proof,
.topic,
.origin,
h3 span,
summary span {
  font-size: 12px;
  color: var(--muted);
}
.heading button {
  margin-left: auto;
}
.origin {
  color: var(--primary-text);
  background: var(--primary-soft);
  padding: 1px 9px;
  font-weight: 600;
  border-radius: 6px;
}
.lead {
  display: grid;
  grid-template-columns: auto 1fr;
  align-items: center;
  gap: 20px;
  margin: 13px 0 20px;
  padding: 18px 20px;
  border-radius: 13px;
  background: linear-gradient(
    110deg,
    var(--primary-soft),
    color-mix(in srgb, var(--primary-soft) 40%, var(--surface))
  );
  color: var(--ink);
}
.mark {
  font-size: 13px;
  color: var(--primary-text);
  line-height: 1.45;
}
.mark strong {
  color: var(--ink);
  font-size: 24px;
  letter-spacing: -0.5px;
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}
.lead p {
  border-left: 1px solid color-mix(in srgb, var(--primary) 24%, var(--border));
  padding-left: 20px;
}
h3,
summary,
.verify {
  display: flex;
  align-items: center;
  gap: 8px;
}
h3 {
  font-size: 16px;
}
h3 span,
summary span {
  font-weight: 400;
}
h3 svg,
summary svg {
  color: var(--primary-text);
}
h4 {
  margin: 0;
  font-size: 15px;
  color: var(--ink);
}
ol {
  margin: 0;
  padding: 0;
  list-style: none;
}
li {
  display: grid;
  grid-template-columns: 26px minmax(0, 1fr);
  gap: 12px;
  padding: 14px 0;
}
li + li,
details,
footer {
  border-top: 1px solid var(--line);
}
.ordinal {
  border-radius: 8px;
  height: 26px;
  display: grid;
  place-items: center;
  background: var(--primary-soft);
  color: var(--primary-text);
  font-size: 14px;
  font-weight: 700;
}
li:first-child .ordinal {
  color: white;
  background: var(--primary);
}
.topic {
  padding: 0 7px;
  border-radius: 5px;
  background: var(--canvas);
}
.action {
  margin: 5px 0;
}
.verify {
  align-items: flex-start;
  font-size: 13px;
  gap: 6px;
}
.verify svg {
  color: var(--success);
  margin-top: 4px;
  flex: none;
}
.verify b {
  color: var(--success);
  margin-right: 7px;
}
.proof {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 0 8px;
  margin-top: 7px;
}
.proof span {
  flex: 1 1 170px;
}
.good h3 svg {
  color: var(--success);
}
.good {
  margin: 5px 0 16px;
}
.cards {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 248px), 1fr));
  gap: 10px;
  margin-top: 10px;
}
.cards > div {
  display: flex;
  flex-direction: column;
  gap: 4px;
  background: var(--canvas);
  border-radius: 11px;
  padding: 12px 15px 8px;
  font-size: 13px;
}
.cards h4 {
  color: var(--success);
  font-size: 14px;
}
.cards .proof {
  margin-top: auto;
  padding-top: 4px;
}
details {
  font-size: 13px;
}
summary {
  cursor: pointer;
  padding: 13px 0;
  color: var(--ink);
  font-size: 14px;
  font-weight: 600;
  list-style: none;
}
summary span {
  margin-left: auto;
}
details[open] summary svg:last-child {
  transform: rotate(180deg);
}
.totals {
  background: var(--canvas);
  border-radius: 9px;
  padding: 9px 12px;
}
details section {
  padding: 10px 0;
}
details h4,
.metric {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 0 6px;
}
details h4 {
  font-size: 14px;
}
.metric {
  margin: 7px 0;
  font-size: 13px;
}
.metric span,
.metric p {
  color: var(--muted);
}
.metric p {
  width: 100%;
}
footer {
  padding-top: 12px;
}
footer p {
  margin: 4px 0;
}
footer > .ac-row:last-child {
  justify-content: space-between;
}
@media (max-width: 1150px) {
  .lead {
    grid-template-columns: 1fr;
    gap: 6px;
  }
  .lead p {
    border-left: none;
    padding: 0;
  }
  .mark {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 3px 12px;
  }
}
@media (max-width: 600px) {
  .lead {
    padding: 14px 15px;
    margin-bottom: 14px;
  }
  .heading time {
    order: 1;
    flex-basis: 100%;
  }
  .heading button span {
    display: none;
  }
  li {
    grid-template-columns: 22px minmax(0, 1fr);
    gap: 9px;
  }
  .ordinal {
    height: 23px;
    font-size: 13px;
  }
  li .ac-row {
    gap: 2px 6px;
  }
  .proof span {
    flex-basis: 100%;
  }
  summary {
    gap: 4px;
    font-size: 13px;
    flex-wrap: wrap;
  }
}
</style>
