<script setup lang="ts">
import { computed, ref } from 'vue'
import { ArrowLeftRight, ChartPie, ChevronRight, Download, Flag, Pin, PinOff } from '@lucide/vue'
import CopyCode from './CopyCode.vue'
import {
  checkLabels,
  downloadReport,
  duration,
  slotText,
  type Report,
  type CheckStatus,
} from '../acceptance'
import { localTime } from '../projects'
import { requestCode } from '../changes'
import { windowDays } from '../practice'
import { javaPractice } from '../content'
import CleanupReceipt from './CleanupReceipt.vue'
import WindowResults from './WindowResults.vue'
const props = defineProps<{
  report: Report
  currentVersion?: number
  baseline?: Report
  temporary: boolean
  disabled: boolean
  inTimeline?: boolean
}>()
defineEmits<{ pin: [value?: Report]; compare: []; coverage: [] }>()
const selected = ref<CheckStatus>()
const filters = computed(
  () =>
    [
      { status: 'PASSED', count: props.report.passed },
      { status: 'FAILED', count: props.report.failed },
      { status: 'BLOCKED', count: props.report.blocked },
      { status: 'SKIPPED', count: props.report.skipped },
    ] as const,
)
const visible = computed(() =>
  props.report.checks
    .map((row, i) => ({ ...row, order: i + 1 }))
    .filter((item) => !selected.value || item.status === selected.value),
)
const metrics = computed(() => {
  const { passed, failed, blocked, total } = props.report
  return {
    '--ok': (passed * 100) / total + '%',
    '--fail': ((passed + failed) * 100) / total + '%',
    '--block': ((passed + failed + blocked) * 100) / total + '%',
  }
})
const conclusion = { PASSED: '本轮验收通过', FAILED: '本轮验收失败', BLOCKED: '本轮验收阻塞' }
const stale = computed(
  () => props.currentVersion !== undefined && props.currentVersion !== props.report.integrationVersion,
)
</script>
<template>
  <article class="report" aria-label="验收报告">
    <div v-if="stale" class="ac-alert">
      这是接入 v{{ report.integrationVersion }} 的历史报告，当前接入已更新至 v{{ currentVersion }}。
    </div>
    <div class="summary">
      <div class="donut" :style="metrics">
        <div>
          <strong
            >{{ report.passed }}<small> / {{ report.total }}</small></strong
          ><span>{{ report.bookingWindow ? '平台验收' : '用例通过' }}</span>
        </div>
      </div>
      <div class="detail">
        <div class="ac-row">
          <h3 :class="report.status">{{ conclusion[report.status] }}</h3>
          <span class="muted">{{ duration(report.durationMs) }}</span>
          <time class="muted" :datetime="report.startedAt">{{ localTime(report.startedAt) }}</time>
        </div>
        <p>
          应用 {{ report.applicationVersion }} · 接入 v{{ report.integrationVersion }} · 用例 v{{
            report.suiteVersion
          }}
        </p>
        <p v-if="report.maxDaysAhead">
          本轮预约上限 {{ report.maxDaysAhead }} 天 ·
          {{ report.ruleChangeId ? requestCode(report.ruleChangeId) : '场景默认' }}
        </p>
        <p v-else>本轮未记录预约上限</p>
        <p>{{ report.seatId ? '座位 ' + report.seatId : '尚未选座' }} · {{ slotText(report.slot) }}</p>
      </div>
    </div>
    <CleanupReceipt :receipt="report.cleanup" />
    <p v-if="report.checks.some((row) => row.code === 'INTEGRATION_RECHECK_REQUIRED')" class="ac-alert">
      学员应用已变化。请先点「检查连接」，再用新应用验收。下方如有自测，来自上次连接检查。
    </p>
    <p
      v-if="
        report.bookingWindow &&
        report.maxDaysAhead &&
        windowDays(report.bookingWindow) !== report.maxDaysAhead
      "
      class="ac-alert"
    >
      应用自测目标为 {{ windowDays(report.bookingWindow) }} 天。本轮平台按
      {{ report.maxDaysAhead }} 天验收，请同步 BookingRules.java 和预约判断。
    </p>
    <WindowResults v-if="report.bookingWindow" :key="report.runId" :result="report.bookingWindow" />
    <p v-else-if="javaPractice" class="muted">本轮没有 Java 自测记录。</p>
    <div class="report-actions ac-row">
      <div class="identifier">
        <span>编号</span><CopyCode label="复制验收编号" :value="report.runId" />
      </div>
      <div class="ac-row controls">
        <button class="link-btn" @click="downloadReport(report)"><Download :size="14" />下载报告</button>
        <template v-if="!temporary">
          <button class="link-btn" :disabled="disabled" @click="$emit('coverage')">
            <ChartPie :size="14" />本轮覆盖
          </button>
          <template v-if="!inTimeline">
            <button
              v-if="!baseline"
              class="link-btn"
              title="先选较早的一轮，再打开后续报告对比"
              :disabled="disabled"
              @click="$emit('pin', report)"
            >
              <Pin :size="14" />设为基准
            </button>
            <button
              v-else-if="baseline.runId === report.runId"
              class="link-btn"
              :disabled="disabled"
              @click="$emit('pin')"
            >
              <PinOff :size="14" />取消对比
            </button>
            <button v-else class="link-btn" :disabled="disabled" @click="$emit('compare')">
              <ArrowLeftRight :size="14" />与基准对比
            </button>
          </template>
        </template>
      </div>
    </div>
    <p v-if="baseline && !temporary" class="baseline small">
      <Flag :size="14" />基准 {{ baseline.runId.slice(0, 8) }} · 应用 {{ baseline.applicationVersion }} ·
      {{ localTime(baseline.startedAt)
      }}<span v-if="baseline.runId === report.runId">请在历史中选择较晚的一轮。</span>
    </p>
    <div class="checks">
      <div role="group" aria-label="按检查结果筛选" class="ac-row checks-filter">
        <button :aria-pressed="!selected" @click="selected = undefined">全部 {{ report.total }}</button>
        <button
          v-for="item in filters"
          :key="item.status"
          :aria-pressed="selected === item.status"
          @click="selected = item.status"
        >
          <i :class="item.status"></i>{{ checkLabels[item.status] }} {{ item.count }}
        </button>
      </div>
      <p v-if="!visible.length" class="page-message">没有符合该状态的检查项</p>
      <details
        v-for="row in visible"
        :key="row.id"
        class="check"
        :open="row.status === 'FAILED' || row.status === 'BLOCKED'"
      >
        <summary>
          <span class="index">{{ String(row.order).padStart(2, '0') }}</span>
          <strong>{{ row.title }}</strong>
          <span class="check-time">{{ duration(row.durationMs) }}</span>
          <span class="ac-tag" :class="row.status">{{ checkLabels[row.status] }}</span>
          <ChevronRight :size="15" />
        </summary>
        <dl>
          <dt>用例</dt>
          <dd>
            <code>{{ row.id }}</code>
          </dd>
          <dt>时段</dt>
          <dd>{{ slotText(row.slot) }}</dd>
          <dt>预期</dt>
          <dd>{{ row.expected }}</dd>
          <dt>实际</dt>
          <dd>{{ row.actual }}</dd>
          <dt>结果码</dt>
          <dd>
            <code>{{ row.code }}</code>
          </dd>
          <template
            v-if="
              javaPractice &&
              row.status === 'FAILED' &&
              (row.id === 'OUTSIDE_WINDOW' || row.id === 'LAST_BOOKABLE_DAY')
            "
          >
            <dt>练习</dt>
            <dd>
              检查 BookingWindow.java 中的 allows 方法，运行 BookingWindowExercise 自测。
              <RouterLink class="link-btn" to="/guide#study-room">查看重建与复测步骤</RouterLink>
            </dd>
          </template>
          <dt class="mobile">耗时</dt>
          <dd class="mobile">{{ duration(row.durationMs) }}</dd>
        </dl>
      </details>
    </div>
  </article>
</template>
<style scoped>
.report {
  container-type: inline-size;
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 14px;
  --ok-line: #15aa80;
  --fail-line: #df5164;
  --block-line: #e6a030;
  --skip-line: var(--border);
}
.summary {
  display: flex;
  gap: 21px;
  align-items: center;
  margin: 4px 0;
}
.donut {
  width: 94px;
  aspect-ratio: 1;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 50%;
  background: conic-gradient(
    var(--ok-line) var(--ok),
    var(--fail-line) var(--ok) var(--fail),
    var(--block-line) var(--fail) var(--block),
    var(--skip-line) var(--block)
  );
}
.donut div {
  width: 84%;
  height: 84%;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-direction: column;
  background: var(--surface);
  font-size: 12px;
  color: var(--muted);
  line-height: 1.35;
}
.donut strong {
  font-size: 24px;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}
.donut small {
  font-size: 13px;
  color: var(--text);
}
.detail {
  font-size: 13px;
  min-width: 0;
}
.detail p {
  margin-top: 4px;
}
.detail .ac-row {
  gap: 3px 14px;
}
.detail h3 {
  font-size: 21px;
  line-height: 1.4;
}
.detail .PASSED {
  color: var(--success);
}
.detail .FAILED {
  color: var(--fail-text);
}
.detail .BLOCKED {
  color: var(--warning);
}
.identifier {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  font-size: 12px;
  color: var(--muted);
}
.identifier span {
  white-space: nowrap;
}
code {
  font-family: ui-monospace, monospace;
  user-select: all;
}
.report-actions {
  font-size: 13px;
  justify-content: space-between;
  gap: 0 10px;
  margin-block: -5px;
}
.controls {
  gap: 16px;
}
.baseline {
  color: var(--primary-text);
  background: var(--primary-soft);
  border-radius: 8px;
  padding: 8px 12px;
}
.baseline svg,
.baseline span {
  vertical-align: middle;
  margin-inline: 4px;
}
.checks-filter {
  gap: 5px;
  margin-bottom: 10px;
}
.checks-filter button {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  border-radius: 8px;
  min-height: 32px;
  padding: 3px 10px;
  font-size: 13px;
  white-space: nowrap;
}
.checks-filter button:hover {
  background: var(--hover);
}
.checks-filter button[aria-pressed='true'] {
  color: var(--primary-text);
  background: var(--primary-soft);
  font-weight: 600;
}
i {
  width: 7px;
  height: 7px;
  background: var(--subtle);
  border-radius: 50%;
}
i.PASSED {
  background: var(--ok-line);
}
i.FAILED {
  background: var(--fail-line);
}
i.BLOCKED {
  background: var(--block-line);
}
.check {
  border-top: 1px solid var(--line);
}
summary {
  display: grid;
  grid-template-columns: 24px minmax(0, 1fr) auto auto 17px;
  align-items: center;
  gap: 13px;
  cursor: pointer;
  padding: 11px 4px;
  line-height: 1.5;
}
summary:hover {
  color: var(--primary-text);
  background: var(--canvas);
}
.index,
.check-time,
dt {
  font-size: 12px;
  color: var(--muted);
  font-variant-numeric: tabular-nums;
}
.check-time {
  min-width: 52px;
  text-align: right;
}
summary strong {
  font-weight: 550;
}
details[open] summary svg {
  transform: rotate(90deg);
}
dl {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 6px 16px;
  border-radius: 10px;
  background: var(--canvas);
  font-size: 13px;
  padding: 14px 16px;
  margin-bottom: 10px;
}
.mobile {
  display: none;
}
@container (max-width: 460px) {
  .summary {
    gap: 12px;
  }
  .donut {
    width: 79px;
  }
  .donut strong {
    font-size: 20px;
  }
  .donut small {
    font-size: 12px;
  }
  .detail h3 {
    font-size: 18px;
  }
  .detail {
    font-size: 12px;
  }
  .detail .ac-row {
    column-gap: 10px;
  }
  .checks-filter {
    display: grid;
    grid-template-columns: repeat(5, minmax(0, 1fr));
    gap: 3px;
  }
  .checks-filter button {
    font-size: 12px;
    padding-inline: 0;
    justify-content: center;
    gap: 4px;
  }
  .check-time {
    display: none;
  }
  .mobile {
    display: block;
  }
  summary {
    gap: 6px;
    grid-template-columns: 20px minmax(0, 1fr) auto 15px;
    font-size: 13px;
    padding-inline: 0;
  }
  dl {
    padding: 10px 12px;
    gap: 5px 10px;
  }
}
@container (max-width: 310px) {
  .checks-filter i {
    display: none;
  }
}
</style>
