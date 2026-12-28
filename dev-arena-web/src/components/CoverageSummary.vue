<script setup lang="ts">
import { computed } from 'vue'
import {
  ArrowLeft,
  ArrowUpRight,
  CheckCircle2,
  CircleDashed,
  CirclePause,
  CircleX,
  ClipboardCheck,
  Clock3,
  History,
  RefreshCw,
} from '@lucide/vue'
import { cleanupLabels, runLabels } from '../acceptance'
import { coverageLabels, type CoverageReport, type CoverageStatus } from '../coverage'
const props = defineProps<{
  report: CoverageReport
  historical: boolean
  filter?: CoverageStatus
  writable: boolean
}>()
defineEmits<{
  filter: [value?: CoverageStatus]
  reload: []
  report: [id?: string]
  scope: [runId?: string]
}>()
const icons = {
  PASSED: CheckCircle2,
  FAILED: CircleX,
  BLOCKED: CirclePause,
  NOT_RUN: Clock3,
  UNCOVERED: CircleDashed,
}
const run = computed(() => props.report.run)
</script>
<template>
  <section class="panel metrics" aria-label="需求覆盖概览">
    <div class="stats">
      <div class="ratio">
        <div class="ring" :style="{ '--rate': report.coverageRate + '%' }">
          <b>{{ report.coverageRate }}<small>%</small></b>
        </div>
        <div>
          <h2>
            需求覆盖率
            <button
              aria-label="刷新覆盖记录"
              title="刷新覆盖记录"
              class="icon-btn"
              @click="$emit('reload')"
            >
              <RefreshCw :size="15" />
            </button>
          </h2>
          <p>
            已关联 <strong>{{ report.covered }} / {{ report.total }}</strong> 条已确认需求
          </p>
        </div>
      </div>
      <div class="counts" role="group" aria-label="按需求验收状态筛选">
        <button
          v-for="(label, key) in coverageLabels"
          :key="key"
          :class="key"
          :aria-pressed="filter === key"
          :title="filter === key ? '取消状态筛选' : '筛选' + label + '的需求'"
          @click="$emit('filter', filter === key ? undefined : key)"
        >
          <span><component :is="icons[key]" :size="15" />{{ label }}</span>
          <strong>{{ report.counts[key] }}</strong>
        </button>
      </div>
    </div>
    <div class="context ac-row">
      <div class="ac-row info">
        <strong v-if="historical" class="ac-tag snapshot"><History :size="14" />历史快照 · 只读</strong>
        <strong v-else>当前覆盖</strong>
        <template v-if="run">
          <button class="link-btn" :title="run.runId" @click="$emit('report', run.runId)">
            {{ historical ? '原始报告' : '最近验收' }} {{ run.runId.slice(0, 8)
            }}<ArrowUpRight :size="14" />
          </button>
          <span class="ac-tag" :class="run.status">整轮{{ runLabels[run.status] }}</span>
          <span>应用 {{ run.applicationVersion }} · 接入 v{{ run.integrationVersion }}</span>
        </template>
        <span v-else>尚无验收记录</span>
        <span>用例 v{{ report.suiteVersion }}</span>
      </div>
      <div class="ac-row">
        <button v-if="historical" class="btn" @click="$emit('scope')">
          <ArrowLeft :size="15" />返回当前覆盖
        </button>
        <template v-else>
          <button v-if="run" class="link-btn" @click="$emit('scope', run.runId)">
            <History :size="15" />查看本轮快照
          </button>
          <button v-if="writable" class="btn" @click="$emit('report')">
            <ClipboardCheck :size="15" />前往验收
          </button>
        </template>
      </div>
    </div>
    <div v-if="run?.cleanupStatus === 'REVIEW_REQUIRED'" class="ac-alert">
      本轮清理{{ cleanupLabels[run.cleanupStatus] }}，请在学员应用核对测试预约。
      <button class="link-btn" @click="$emit('report', run.runId)">查看清理回执</button>
    </div>
  </section>
</template>
<style scoped>
.metrics {
  container-type: inline-size;
}
.stats,
.ratio,
.counts button span {
  display: flex;
  align-items: center;
}
.stats {
  gap: clamp(18px, 4cqw, 52px);
}
.ratio {
  gap: 16px;
}
.ratio p {
  font-size: 13px;
  color: var(--muted);
}
.ratio p strong {
  color: var(--ink);
  font-size: 15px;
  margin-inline: 2px;
}
.ratio .icon-btn {
  width: 27px;
  height: 27px;
  color: var(--muted);
}
.ratio .icon-btn svg {
  color: currentColor;
}
.ring {
  height: 82px;
  width: 82px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  background: conic-gradient(var(--primary) var(--rate), var(--line) 0);
  color: var(--ink);
}
.ring b {
  display: grid;
  grid-auto-flow: column;
  align-items: baseline;
  align-content: center;
  justify-content: center;
  width: 68px;
  height: 68px;
  border-radius: 50%;
  background: var(--surface);
  font-size: 20px;
  letter-spacing: -0.55px;
  font-variant-numeric: tabular-nums;
}
.ring small {
  font-size: 12px;
}
.counts {
  flex: 1;
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 6px;
  border-left: 1px solid var(--line);
  padding-left: clamp(12px, 3cqw, 40px);
}
.counts button {
  border: 1px solid transparent;
  display: grid;
  justify-items: center;
  gap: 3px;
  padding: 8px 2px;
  border-radius: 11px;
}
.counts button:hover {
  background: var(--hover);
}
.counts button[aria-pressed='true'] {
  border-color: var(--primary);
  background: var(--primary-soft);
}
.counts button span {
  font-size: 13px;
  gap: 6px;
  color: var(--muted);
}
.counts strong {
  color: var(--ink);
  font-size: 23px;
  line-height: 1.25;
  font-variant-numeric: tabular-nums;
}
.PASSED svg {
  color: var(--success);
}
.FAILED svg {
  color: var(--fail-text);
}
.BLOCKED svg {
  color: var(--warning);
}
.NOT_RUN svg {
  color: var(--primary-text);
}
.context {
  margin-top: 16px;
  border-top: 1px solid var(--line);
  padding-top: 12px;
  font-size: 13px;
  justify-content: space-between;
  column-gap: 18px;
}
.info {
  color: var(--muted);
  column-gap: 12px;
}
.info > strong {
  color: var(--ink);
}
.snapshot.ac-tag {
  color: var(--primary-text);
  background: var(--primary-soft);
}
.context .btn {
  font-size: 13px;
  min-height: 34px;
  padding-inline: 12px;
}
.ac-alert {
  margin-top: 10px;
}
@container (max-width:720px) {
  .stats {
    flex-direction: column;
    gap: 12px;
    align-items: stretch;
  }
  .ratio {
    justify-content: center;
  }
  .counts {
    padding: 0;
    border: 0;
    gap: 3px;
  }
  .counts button {
    padding: 5px 1px;
  }
  .counts button span {
    gap: 4px;
    font-size: 12px;
  }
  .counts strong {
    font-size: 19px;
  }
  .context {
    margin-top: 12px;
  }
}
@container (max-width:345px) {
  .counts button span {
    flex-direction: column;
  }
  .ratio {
    gap: 9px;
  }
  .ratio p {
    font-size: 12px;
  }
  .ratio p strong {
    font-size: 13px;
  }
  .ring {
    height: 73px;
    width: 73px;
  }
  .ring b {
    width: 62px;
    height: 62px;
    font-size: 18px;
  }
}
</style>
