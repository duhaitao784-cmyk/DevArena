<script setup lang="ts">
import { computed } from 'vue'
import { CheckCircle2, ChevronRight, CircleX, TriangleAlert } from '@lucide/vue'
import {
  caseIds,
  windowCases,
  outcomes,
  outcome,
  windowDays,
  windowPassed,
  type WindowResult,
} from '../practice'

const props = defineProps<{ result: WindowResult }>()
const passed = computed(() => windowPassed(props.result))
const cases = computed(() => windowCases(windowDays(props.result)))
</script>

<template>
  <details class="self-tests" :open="passed < caseIds.length">
    <summary>
      <ChevronRight :size="16" />
      <strong>Java 边界自测 · {{ windowDays(result) }} 天</strong>
      <span :class="{ complete: passed === caseIds.length }">{{ passed }} / {{ caseIds.length }}</span>
    </summary>
    <p>学员应用启动时自测，门店时间固定为 2030-12-29 10:30。结果不计入项目评分。</p>
    <ul>
      <li v-for="id in caseIds" :key="id">
        <div>
          <strong>{{ cases[id][0] }}</strong>
          <small>{{ cases[id][1] }}</small>
        </div>
        <span :class="{ complete: outcome(result, id) === 'PASSED' }">
          <CheckCircle2 v-if="outcome(result, id) === 'PASSED'" :size="14" />
          <CircleX v-else-if="outcome(result, id) === 'FAILED'" :size="14" />
          <TriangleAlert v-else :size="14" />
          {{ outcomes[outcome(result, id)] }}
        </span>
      </li>
    </ul>
    <p v-if="caseIds.some((id) => outcome(result, id) === 'ERROR')">
      自测运行时出现异常，请在 IDEA 运行 BookingWindowExercise 查看错误位置。
    </p>
    <p>
      练习代码 <code>{{ result.buildId }}</code> · 自测 v{{ result.suiteVersion }}
    </p>
  </details>
</template>

<style scoped>
.self-tests {
  border: 1px solid var(--line);
  border-radius: 12px;
  padding: 0 14px;
  font-size: 13px;
  line-height: 1.6;
}
summary,
span,
li {
  display: flex;
  align-items: center;
  gap: 6px;
}
summary {
  padding-block: 11px;
  cursor: pointer;
  list-style: none;
  font-size: 14px;
  color: var(--ink);
}
summary::-webkit-details-marker {
  display: none;
}
details[open] summary > svg {
  transform: rotate(90deg);
}
span {
  flex-shrink: 0;
  font-weight: 600;
  color: var(--warning);
}
summary span {
  margin-left: auto;
  background: var(--warning-soft);
  border-radius: 7px;
  padding: 1px 9px;
  font-variant-numeric: tabular-nums;
}
span.complete {
  color: var(--success);
}
summary .complete {
  background: var(--success-soft);
}
p,
small {
  color: var(--muted);
}
small {
  display: block;
  font-size: 12px;
}
p {
  padding-bottom: 10px;
  overflow-wrap: anywhere;
}
ul {
  display: grid;
  list-style: none;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 232px), 1fr));
  gap: 0 22px;
  margin: 0 0 8px;
  padding: 0;
}
li {
  justify-content: space-between;
  border-top: 1px solid var(--line);
  padding-block: 8px;
}
</style>
