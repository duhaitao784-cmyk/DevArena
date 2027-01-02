<script setup lang="ts">
import { computed } from 'vue'
import { ListChecks, TriangleAlert } from '@lucide/vue'
import type { RegressionSummary } from '../api/deliveryPerformance'

const props = defineProps<{ summary: RegressionSummary; label: string }>()
const metrics = computed(() => [
  { label: '已验证', count: props.summary.verified, kind: 'verified' },
  { label: '失败', count: props.summary.failed, kind: 'failed' },
  { label: '阻塞', count: props.summary.blocked, kind: 'blocked' },
  { label: '待验证', count: props.summary.pending, kind: 'pending' },
])
</script>
<template>
  <section class="risk" :aria-label="label">
    <header>
      <strong><ListChecks :size="17" />{{ label }}</strong>
      <span>共 {{ summary.total }} 项</span>
    </header>
    <div v-if="summary.total" aria-hidden="true" class="meter">
      <span
        v-for="metric in metrics"
        :key="metric.kind"
        :class="metric.kind"
        :style="{ flex: metric.count }"
      />
    </div>
    <div class="metrics">
      <span v-for="metric in metrics" :key="metric.kind" :class="metric.kind">
        {{ metric.label }} {{ metric.count }} 项
      </span>
    </div>
    <p v-if="summary.stale || summary.repeated || summary.cleanupReviews" class="alerts">
      <span v-if="summary.stale">旧结论 {{ summary.stale }} 项</span>
      <span v-if="summary.repeated">反复失败 {{ summary.repeated }} 项</span>
      <strong v-if="summary.cleanupReviews">
        <TriangleAlert :size="14" />清理待核实 {{ summary.cleanupReviews }} 项
      </strong>
    </p>
    <p>{{ summary.advice }}</p>
  </section>
</template>
<style scoped>
.risk {
  container-type: inline-size;
  padding: 12px 14px;
  margin-block: 12px;
  font-size: 13px;
  line-height: 1.65;
  background: var(--canvas);
  border-radius: 10px;
  color: var(--text);
}
header,
.metrics,
strong,
.alerts {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 2px 15px;
}
header {
  justify-content: space-between;
  color: var(--muted);
}
strong {
  gap: 6px;
}
header strong {
  color: var(--ink);
  font-size: 14px;
}
.meter {
  display: flex;
  height: 5px;
  margin: 9px 0;
  overflow: hidden;
  border-radius: 5px;
}
.meter span {
  background: currentColor;
}
.metrics {
  margin-bottom: 3px;
}
.metrics span::before {
  content: '';
  display: inline-block;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: currentColor;
  margin-right: 5px;
  vertical-align: 1px;
}
.verified {
  color: var(--success);
}
.failed {
  color: var(--fail-text, var(--primary-text));
}
.pending {
  color: var(--muted);
}
.blocked,
.alerts {
  color: var(--warning);
}
.alerts {
  margin-bottom: 4px;
}
@container (max-width: 370px) {
  .metrics {
    display: grid;
    grid-template-columns: 1fr 1fr;
  }
}
</style>
