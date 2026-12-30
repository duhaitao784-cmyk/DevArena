<script setup lang="ts">
import { computed } from 'vue'
import { ChartPie, ClipboardCheck, History, LockKeyhole, ScanSearch } from '@lucide/vue'
import { reviewLabels, scopeLabels, type IncidentReview } from '../incidentReview'
import { localTime } from '../projects'
import CopyCode from './CopyCode.vue'

const props = defineProps<{ review: IncidentReview }>()
defineEmits<{ review: [id: string]; acceptance: [id: string]; source: [id: string] }>()
const chart = computed(() => {
  const { total, passed, failed, blocked } = props.review
  if (!total) return undefined
  return {
    '--ok': (passed / total) * 100 + '%',
    '--fail': ((passed + failed) / total) * 100 + '%',
    '--blocked': ((passed + failed + blocked) / total) * 100 + '%',
  }
})
const last = computed(() =>
  props.review.asOfRunId
    ? props.review.incidents.find((t) => t.runId === props.review.asOfRunId)
    : undefined,
)
</script>
<template>
  <div class="review-summary">
    <section class="panel results" aria-label="复盘结论">
      <div class="ac-row spread">
        <h2><ChartPie :size="18" />{{ scopeLabels[review.scope] }}</h2>
        <span class="ac-tag" :class="review.status">{{ reviewLabels[review.status] }}</span>
      </div>
      <p class="sr-only">{{ review.summary }}</p>
      <div class="distribution">
        <div v-if="chart" class="donut" :style="chart" aria-hidden="true">
          <div>
            <strong
              >{{ review.passed }}<small> / {{ review.total }}</small></strong
            >题目通过
          </div>
        </div>
        <div v-else class="limited">
          <strong>{{ review.incidents.length }}</strong>题有记录
        </div>
        <dl class="legend">
          <div>
            <dt>通过</dt>
            <dd>{{ review.passed }}</dd>
          </div>
          <div>
            <dt>失败</dt>
            <dd>{{ review.failed }}</dd>
          </div>
          <div>
            <dt>阻塞</dt>
            <dd>{{ review.blocked }}</dd>
          </div>
          <div>
            <dt>未执行</dt>
            <dd>{{ review.notRun ?? '未知' }}</dd>
          </div>
        </dl>
      </div>
      <dl class="metrics">
        <div>
          <dt>演练报告</dt>
          <dd>{{ review.runCount }}<small> 份</small></dd>
        </div>
        <div>
          <dt>确认触发</dt>
          <dd>{{ review.triggered }}<small> 题</small></dd>
        </div>
        <div :class="{ warning: review.cleanupReviewCount }">
          <dt>清理警告</dt>
          <dd>{{ review.cleanupReviewCount }}<small> 份</small></dd>
        </div>
      </dl>
      <p class="muted small">每题只计最近一次结果。清理警告统计本范围内所有报告。</p>
    </section>
    <section class="panel basis" aria-label="复盘依据">
      <h2><ScanSearch :size="18" />复盘依据</h2>
      <p>场景 v{{ review.scenarioRevision }} · 演练目录 v{{ review.catalogRevision }}</p>
      <template v-if="review.baseline">
        <p>
          应用 {{ review.baseline.applicationVersion }} · 接入 v{{
            review.baseline.integrationVersion
          }}
          · 用例 v{{ review.baseline.suiteVersion }}
        </p>
        <div class="ac-row spread divider">
          <strong>验收编号</strong>
          <button class="link-btn" @click="$emit('acceptance', review.baseline.acceptanceRunId)">
            <ClipboardCheck :size="14" />查看基准验收
          </button>
        </div>
        <CopyCode label="复制复盘验收编号" :value="review.baseline.acceptanceRunId" />
      </template>
      <p v-else class="muted divider">暂无与当前接入匹配的验收。完成接入和验收后再查看当前复盘。</p>
      <template v-if="review.asOfRunId">
        <div class="ac-row spread divider">
          <strong>截止演练</strong>
          <button class="link-btn" @click="$emit('source', review.asOfRunId)">
            <History :size="14" />查看截止报告
          </button>
        </div>
        <CopyCode label="复制截止演练编号" :value="review.asOfRunId" />
        <p v-if="last?.startedAt" class="muted">开始于 {{ localTime(last.startedAt) }}</p>
        <button
          v-if="review.scope === 'CURRENT'"
          class="link-btn freeze"
          @click="$emit('review', review.asOfRunId)"
        >
          <LockKeyhole :size="14" />固定到这次演练
        </button>
        <p class="muted note" v-if="review.scope !== 'CURRENT'">
          包含截止演练及此前同一验收和目录版本下的记录。后续重跑不计入。
        </p>
        <p class="muted note" v-else>
          导出以此编号为截止点。<template v-if="review.notRun">未执行项只说明当时没有记录。</template>
        </p>
      </template>
      <p class="muted divider" v-else>当前范围还没有演练记录，导出内容包含本次预检建议。</p>
    </section>
  </div>
</template>
<style scoped>
.review-summary {
  display: grid;
  gap: 16px;
  grid-template-columns: minmax(0, 1fr);
  font-size: 13px;
}
.spread {
  justify-content: space-between;
}
.ac-tag.PARTIAL {
  background: var(--primary-soft);
  color: var(--primary-text);
}
.distribution {
  display: flex;
  align-items: center;
  justify-content: space-around;
  gap: 18px;
  margin: 20px 4px;
}
.donut,
.limited,
.donut div {
  display: grid;
  place-items: center;
  border-radius: 50%;
  line-height: 1.4;
  color: var(--muted);
  font-size: 12px;
}
.donut,
.limited {
  width: 112px;
  aspect-ratio: 1;
  flex: none;
}
.donut {
  background: conic-gradient(
    var(--success) var(--ok),
    var(--fail-text) var(--ok) var(--fail),
    var(--warning) var(--fail) var(--blocked),
    var(--border) var(--blocked)
  );
}
.donut div {
  width: calc(100% - 20px);
  aspect-ratio: 1;
  background: var(--surface);
  align-content: center;
}
.limited {
  background: var(--canvas);
  align-content: center;
}
.distribution strong {
  font-size: 25px;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}
.distribution small {
  color: var(--muted);
  font-size: 14px;
  font-weight: 500;
}
.legend {
  display: grid;
  gap: 6px;
  flex: 1;
  max-width: 146px;
}
.legend div {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.legend dt {
  display: flex;
  align-items: center;
  gap: 8px;
}
.legend dt::before {
  content: '';
  width: 8px;
  height: 8px;
  border-radius: 3px;
  background: var(--bullet, var(--border));
}
.legend div:nth-child(1) {
  --bullet: var(--success);
}
.legend div:nth-child(2) {
  --bullet: var(--fail-text);
}
.legend div:nth-child(3) {
  --bullet: var(--warning);
}
dd {
  font-weight: 650;
  color: var(--ink);
}
.metrics {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  background: var(--canvas);
  border-radius: 10px;
  padding-block: 11px;
  text-align: center;
  margin-bottom: 12px;
  color: var(--muted);
  font-size: 12px;
}
.metrics div + div {
  border-left: 1px solid var(--border);
}
.metrics dd {
  font-size: 18px;
  line-height: 1.5;
}
.metrics small {
  font-size: 12px;
  font-weight: 500;
}
.warning,
.warning dd {
  color: var(--warning);
}
.basis h2 {
  margin-bottom: 11px;
}
.basis .divider {
  border-top: 1px solid var(--line);
  margin-top: 12px;
  padding-top: 10px;
}
.basis strong {
  color: var(--ink);
}
.note,
.freeze {
  margin-top: 7px;
}
@media (max-width: 960px) and (min-width: 680px) {
  .review-summary {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 679px) {
  .review-summary {
    display: contents;
  }
  .basis {
    order: 2;
  }
  .distribution {
    margin: 13px 6px;
  }
  .donut,
  .limited {
    width: 98px;
  }
}
</style>
