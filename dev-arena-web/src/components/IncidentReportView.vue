<script setup lang="ts">
import {
  ChartNoAxesCombined,
  ChevronRight,
  ClipboardCheck,
  Download,
  FileCheck2,
  ListChecks,
} from '@lucide/vue'
import { downloadReceipt, duration, runLabels, slotText } from '../acceptance'
import { incidentLabel, reservationLabels, type IncidentReport } from '../incidents'
import { localTime } from '../projects'
import CopyCode from './CopyCode.vue'
import CleanupReceipt from './CleanupReceipt.vue'
import IncidentEvidence from './IncidentEvidence.vue'

defineProps<{
  report: IncidentReport
  disabled?: boolean
  temporary?: boolean
  hasTask?: boolean
  inReview?: boolean
}>()
defineEmits<{ acceptance: [id: string]; task: [id: string]; review: [id: string] }>()
</script>
<template>
  <article class="panel incident-report" aria-label="演练报告">
    <header class="ac-row">
      <h2>
        <FileCheck2 :size="19" />{{ incidentLabel(report.incidentId)
        }}<span class="ac-tag" :class="report.status">演练{{ runLabels[report.status] }}</span>
      </h2>
      <div class="ac-row">
        <button class="link-btn" @click="downloadReceipt('incident', report)">
          <Download :size="14" />下载报告
        </button>
        <button
          v-if="!temporary && !inReview"
          class="link-btn"
          :disabled="disabled"
          @click="$emit('review', report.runId)"
        >
          <ChartNoAxesCombined :size="15" />复盘至此
        </button>
        <button
          v-if="hasTask && !temporary"
          class="link-btn"
          :disabled="disabled"
          @click="$emit('task', report.incidentId)"
        >
          <ListChecks :size="15" />查看任务
        </button>
      </div>
    </header>
    <div>
      <h3>{{ report.title }}</h3>
      <p class="muted small">
        <time :datetime="report.startedAt">{{ localTime(report.startedAt) }}</time> · 耗时
        {{ duration(report.durationMs) }} · 接入 v{{ report.baseline.integrationVersion }} · 应用
        {{ report.baseline.applicationVersion }}
      </p>
    </div>
    <div class="outcome" :class="report.status">
      <strong>{{ report.triggered ? '已触发' : '未触发' }} · {{ report.code }}</strong>
      <p>{{ report.message }}</p>
    </div>
    <CleanupReceipt :receipt="report.cleanup" />
    <IncidentEvidence :report="report" />
    <section aria-label="提交记录">
      <div class="ac-row section-heading">
        <h3>提交回执</h3>
        <span class="small muted"
          >记录 {{ report.attempts.length }} 次 · 计划 {{ report.plannedAttempts }} 次</span
        >
      </div>
      <p v-if="!report.attempts.length" class="muted small">本轮没有提交记录。</p>
      <details v-for="a in report.attempts" :key="a.number">
        <summary>
          <ChevronRight :size="15" />
          <strong>{{ a.participant ? '顾客 ' + a.number : '第 ' + a.number + ' 次' }}</strong>
          <span>{{ a.httpStatus === null ? '未确认响应' : 'HTTP ' + a.httpStatus }} · {{ a.code }}</span>
          <span class="muted">{{ duration(a.durationMs) }}</span>
        </summary>
        <dl>
          <dt>顾客编号</dt>
          <dd>{{ a.participant?.customerId ?? report.customerId ?? '未记录' }}</dd>
          <dt>请求编号</dt>
          <dd>{{ a.participant?.requestId ?? report.requestId ?? '未记录' }}</dd>
          <dt>预约编号</dt>
          <dd>{{ a.reservation?.reservationId ?? '无有效预约回执' }}</dd>
          <template v-if="a.reservation">
            <dt>预约状态</dt>
            <dd>
              {{ reservationLabels[a.reservation.status] }} · {{ a.reservation.seatId }} ·
              {{ slotText(a.reservation) }}
            </dd>
          </template>
        </dl>
      </details>
    </section>
    <section aria-label="清理前回查">
      <h3>清理前回查</h3>
      <dl>
        <dt>测试时段</dt>
        <dd>{{ slotText(report.slot) }}</dd>
        <dt>座位占用</dt>
        <dd>
          {{ report.seatId ?? '未选座' }} ·
          {{ report.seatOccupied === null ? '尚未确认' : report.seatOccupied ? '已占用' : '未占用' }}
        </dd>
        <dt>回查预约</dt>
        <dd v-if="report.queriedReservation">
          {{ reservationLabels[report.queriedReservation.status] }} ·
          {{ report.queriedReservation.reservationId }}
        </dd>
        <dd v-else>未取得有效回查结果</dd>
      </dl>
    </section>
    <footer>
      <div class="ac-row">
        <h3>本轮依据</h3>
        <button
          v-if="!temporary"
          class="link-btn"
          :disabled="disabled"
          @click="$emit('acceptance', report.baseline.acceptanceRunId)"
        >
          <ClipboardCheck :size="14" />查看基准验收
        </button>
      </div>
      <dl>
        <dt>场景版本</dt>
        <dd>
          {{ report.baseline.scenarioId }} v{{ report.baseline.scenarioRevision }} · 目录 v{{
            report.catalogRevision
          }}
          · 用例 v{{ report.baseline.suiteVersion }}
        </dd>
        <dt>验收编号</dt>
        <dd><CopyCode :value="report.baseline.acceptanceRunId" label="复制基准验收编号" /></dd>
        <dt>演练编号</dt>
        <dd><CopyCode :value="report.runId" label="复制演练编号" /></dd>
      </dl>
    </footer>
  </article>
</template>
<style scoped>
.incident-report {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 15px;
}
header,
.section-heading,
footer > div {
  justify-content: space-between;
}
h3 {
  font-size: 15px;
}
header .ac-row,
footer,
.outcome,
dl,
details {
  font-size: 13px;
}
header .ac-row {
  gap: 15px;
}
.outcome {
  color: var(--warning);
  border-left: 3px solid currentColor;
  padding-left: 11px;
}
.outcome.PASSED {
  color: var(--success);
}
.outcome.FAILED {
  color: var(--fail-text);
}
.outcome p {
  color: var(--text);
  font-size: 14px;
}
details,
footer {
  border-top: 1px solid var(--line);
}
.section-heading {
  margin-bottom: 7px;
}
summary {
  display: grid;
  align-items: center;
  grid-template-columns: auto auto minmax(0, 1fr) auto;
  gap: 10px;
  cursor: pointer;
  padding: 11px 0;
  color: var(--ink);
  list-style: none;
}
summary svg {
  color: var(--muted);
}
details[open] summary svg {
  transform: rotate(90deg);
}
dl {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  align-items: center;
  gap: 6px 16px;
  margin-top: 8px;
}
dt {
  color: var(--muted);
}
dd {
  user-select: all;
}
details dl {
  background: var(--canvas);
  border-radius: 8px;
  padding: 12px;
  margin: 0 0 10px;
}
footer {
  padding-top: 14px;
}
footer dl {
  margin-top: 3px;
  gap: 2px 16px;
}
@media (max-width: 600px) {
  .incident-report {
    gap: 13px;
  }
  summary {
    grid-template-columns: auto minmax(0, 1fr) auto;
    gap: 4px 8px;
  }
  summary span:first-of-type {
    grid-column: 2/-1;
    grid-row: 2;
  }
  dl,
  footer dl {
    align-items: start;
    gap: 7px 10px;
  }
}
</style>
