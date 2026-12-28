<script setup lang="ts">
import { computed } from 'vue'
import { nanoTime, reservationLabels, type IncidentReport } from '../incidents'
import { duration } from '../acceptance'

const props = defineProps<{ report: IncidentReport }>()
const attempts = computed(() => props.report.attempts)
const metrics = computed(() => {
  const { race, notification, plannedAttempts } = props.report
  if (race)
    return [
      ['参与顾客', race.participants + ' 位'],
      ['请求重叠', nanoTime(race.overlapNanos)],
      ['成功订座', race.winnerNumber ? '顾客 ' + race.winnerNumber : '无法确定'],
    ]
  if (notification)
    return [
      ['设定延迟', duration(notification.delayMs)],
      ['实际延迟', notification.actualDelayMs === null ? '未确认' : notification.actualDelayMs + ' ms'],
      [
        '送达前预约',
        notification.reservationDuringDelay
          ? reservationLabels[notification.reservationDuringDelay.status]
          : '未确认',
      ],
    ]
  const ids = attempts.value.flatMap((a) => (a.reservation ? [a.reservation.reservationId] : []))
  return [
    ['提交记录', attempts.value.length + ' / ' + plannedAttempts],
    ['创建回执', attempts.value.filter((a) => a.httpStatus === 201).length + ' 条'],
    ['不同预约号', new Set(ids).size + ' 个'],
  ]
})
// 只按同一批次相对时间绘制平台观测到的 HTTP 窗口。缺少端点时保留空白。
const windows = computed(() => {
  const rows = attempts.value.map((a) => ({
    number: a.number,
    start: a.participant?.startedNanos,
    end: a.participant?.responseNanos,
  }))
  const total = Math.max(1, ...rows.map((r) => r.end ?? 0))
  return rows.map((r) => ({
    ...r,
    style:
      r.start != null && r.end != null
        ? { left: (r.start / total) * 100 + '%', width: ((r.end - r.start) / total) * 100 + '%' }
        : undefined,
  }))
})
const events = computed(() => {
  const n = props.report.notification
  if (!n) return []
  return [
    { label: '预约确认', time: n.confirmedNanos },
    { label: '收到通知', time: n.receivedNanos },
    { label: '预约回查', time: n.checkedNanos },
    { label: '模拟送达', time: n.deliveredNanos },
  ].sort((a, b) => (a.time ?? Infinity) - (b.time ?? Infinity))
})
</script>
<template>
  <section class="evidence" aria-label="演练证据">
    <dl class="metrics">
      <div v-for="[label, value] in metrics" :key="label">
        <dt>{{ label }}</dt>
        <dd>{{ value }}</dd>
      </div>
    </dl>
    <template v-if="report.race">
      <div v-for="row in windows" :key="row.number" class="window">
        <span>顾客 {{ row.number }}</span>
        <span class="track" aria-hidden="true"
          ><span
            v-if="row.style"
            :style="row.style"
            :class="{ winner: report.race.winnerNumber === row.number }"
          ></span
        ></span>
        <span>{{
          row.style ? nanoTime(row.start ?? null) + ' – ' + nanoTime(row.end ?? null) : '时间窗不完整'
        }}</span>
      </div>
      <p class="muted">重叠时间只反映平台发出的 HTTP 请求，无法推断学员应用内部的事务顺序。</p>
    </template>
    <template v-else-if="report.notification">
      <ol class="events">
        <li v-for="event in events" :key="event.label" :class="{ missing: event.time === null }">
          {{ event.label }}<span>{{ nanoTime(event.time) }}</span>
        </li>
      </ol>
      <p class="muted">时间从模拟通知会话开启算起，实际延迟从接收到模拟送达计算。</p>
      <dl class="identifiers">
        <dt>通知回执号</dt>
        <dd>{{ report.notification.receiptId ?? '未确认送达' }}</dd>
        <dt>通知预约号</dt>
        <dd>{{ report.notification.reservationId ?? '未确认' }}</dd>
        <dt>等待时查到</dt>
        <dd>{{ report.notification.reservationDuringDelay?.reservationId ?? '未取得送达前记录' }}</dd>
      </dl>
    </template>
    <p v-else class="muted">按有效回执统计预约号。展开每次提交，对照请求编号和预约编号。</p>
  </section>
</template>
<style scoped>
.evidence {
  display: grid;
  gap: 10px;
  min-width: 0;
  grid-template-columns: minmax(0, 1fr);
  font-size: 13px;
}
.metrics {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  background: var(--canvas);
  border-radius: 11px;
  padding: 15px 0;
}
.metrics div {
  padding-inline: 16px;
}
.metrics div + div {
  border-left: 1px solid var(--border);
}
dt {
  color: var(--muted);
}
.metrics dd {
  font-size: clamp(16px, 1.3vw, 20px);
  font-weight: 650;
  color: var(--ink);
  line-height: 1.5;
  margin-top: 2px;
}
.window {
  display: grid;
  grid-template-columns: auto minmax(40px, 1fr) 12em;
  align-items: center;
  gap: 14px;
  font-variant-numeric: tabular-nums;
}
.window > span:last-child {
  text-align: right;
  font-size: 12px;
}
.track {
  display: block;
  position: relative;
  border-radius: 4px;
  background: var(--canvas);
  height: 10px;
  overflow: hidden;
}
.track span {
  position: absolute;
  inset-block: 0;
  border-radius: 4px;
  background: var(--primary-text);
}
.track .winner {
  background: var(--success);
}
.events {
  list-style: none;
  display: flex;
  gap: 0;
  padding: 0;
  margin: 0;
}
.events li {
  flex: 1;
  display: grid;
  position: relative;
  padding-top: 19px;
  color: var(--ink);
}
.events li::before {
  position: absolute;
  top: 6px;
  left: 0;
  right: 0;
  content: '';
  height: 2px;
  background: var(--line);
}
.events li:last-child::before {
  display: none;
}
.events li::after {
  position: absolute;
  top: 2px;
  left: 0;
  content: '';
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: var(--primary-text);
  box-shadow: 0 0 0 3px var(--primary-soft);
}
.events .missing::after {
  background: var(--muted);
  box-shadow: none;
}
.events span {
  font-size: 12px;
  color: var(--muted);
  font-variant-numeric: tabular-nums;
}
.identifiers {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 4px 12px;
}
.identifiers dd {
  user-select: all;
}
@media (max-width: 600px) {
  .metrics div {
    padding-inline: 8px;
  }
  .metrics {
    font-size: 12px;
    padding: 11px 0;
  }
  .metrics dd {
    font-size: 14px;
  }
  .window {
    grid-template-columns: auto minmax(0, 1fr);
    gap: 3px 8px;
  }
  .track {
    grid-column: 1/-1;
    grid-row: 2;
  }
  .events {
    display: grid;
    gap: 7px;
  }
  .events li {
    display: flex;
    justify-content: space-between;
    padding: 0 0 0 21px;
    align-items: center;
  }
  .events li::before {
    left: 4px;
    right: auto;
    width: 2px;
    height: calc(100% + 7px);
  }
  .events li::after {
    top: 6px;
  }
  .metrics dt {
    line-height: 1.5;
  }
}
</style>
