<script setup lang="ts">
import { computed } from 'vue'
import { ArrowRight, ChartPie, RefreshCw, TriangleAlert } from '@lucide/vue'
import type { Report } from '../acceptance'
import { getCoverage } from '../api/coverage'
import { useResource } from '../composables/useResource'
import { reasons } from '../coverage'
import { requirementCode } from '../requirements'

const props = defineProps<{ report: Report; version?: number; disabled: boolean }>()
defineEmits<{ open: [id?: number] }>()

// 已保存的报告只说明当时的检查结果。当前版本的结论始终从当前覆盖读取。
const { data, problem, reload } = useResource(
  () => ({ report: props.report, version: props.version }),
  async ({ report, version }, signal) => {
    const coverage = await getCoverage(report.projectId, undefined, signal)
    const { run, counts } = coverage
    if (
      !run ||
      (run.runId === report.runId &&
        (run.status !== report.status ||
          run.integrationVersion !== report.integrationVersion ||
          run.applicationVersion !== report.applicationVersion ||
          run.cleanupStatus !== report.cleanup.status)) ||
      (version !== undefined &&
        version !== run.integrationVersion &&
        counts.PASSED + counts.FAILED + counts.BLOCKED > 0)
    )
      throw new Error('验收记录与当前覆盖依据不一致')
    return coverage
  },
)
const previous = computed(() => data.value?.run && data.value.run.runId !== props.report.runId)
const pending = computed(() => data.value?.requirements.find((row) => row.status === 'NOT_RUN'))
const attention = computed(
  () => pending.value ?? data.value?.requirements.find((row) => row.status !== 'PASSED'),
)
</script>

<template>
  <section class="current" :class="{ warning: attention || problem }" aria-label="当前需求验证">
    <div class="ac-row">
      <strong>
        <TriangleAlert v-if="attention || problem" :size="16" />
        <ChartPie v-else :size="16" />当前需求
      </strong>
      <div class="ac-row tools">
        <button
          v-if="data"
          class="link-btn"
          :disabled="disabled"
          @click="$emit('open', attention?.requirementId)"
        >
          核对当前覆盖<ArrowRight :size="15" />
        </button>
        <button
          v-if="problem || data"
          class="link-btn"
          aria-label="刷新当前覆盖"
          title="刷新当前覆盖"
          :disabled="disabled"
          @click="reload"
        >
          <RefreshCw :size="14" /><span v-if="problem">刷新当前覆盖</span>
        </button>
      </div>
    </div>
    <div role="status">
      <p v-if="problem">暂时无法核对当前覆盖。下方报告只反映验收当时的结果。</p>
      <template v-else-if="data">
        <p v-if="!data.total">暂无已确认的需求。确认需求并关联用例后，下一轮验收会记录覆盖结果。</p>
        <p v-else>
          {{ data.counts.PASSED }} / {{ data.total }} 条通过
          <span v-if="data.counts.NOT_RUN"> · {{ data.counts.NOT_RUN }} 条待验收</span>
          <span v-if="data.counts.UNCOVERED"> · {{ data.counts.UNCOVERED }} 条未覆盖</span>
          <span v-if="data.counts.FAILED"> · {{ data.counts.FAILED }} 条失败</span>
          <span v-if="data.counts.BLOCKED"> · {{ data.counts.BLOCKED }} 条阻塞</span>
        </p>
        <p v-if="attention">
          <b>{{ requirementCode(attention.requirementId) }} · v{{ attention.requirementVersion }}</b>
          {{ reasons[attention.reason] }}
        </p>
        <p v-if="previous">最近一次验收编号为 {{ data.run?.runId.slice(0, 8) }}，下方是另一轮的报告。</p>
      </template>
      <p v-else>正在核对当前覆盖…</p>
    </div>
  </section>
</template>

<style scoped>
.current {
  background: var(--hover);
  border-radius: 10px;
  padding: 8px 14px 12px;
  font-size: 13px;
}
.current.warning {
  background: var(--warning-soft);
  color: var(--warning);
}
strong {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
}
.tools {
  margin-left: auto;
}
.tools button {
  padding-inline: 4px;
}
.warning button {
  color: inherit;
}
</style>
