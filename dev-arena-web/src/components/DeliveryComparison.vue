<script setup lang="ts">
import { computed } from 'vue'
import { ArrowRight, FileCheck2 } from '@lucide/vue'
import type { ComparedReport } from '../api/reportComparison'
import type { ReviewVisit } from '../projectReview'
import DeliveryPractice from './DeliveryPractice.vue'

const props = defineProps<{ from: ComparedReport; to: ComparedReport }>()
const emit = defineEmits<{ report: [id: string]; visit: [target: ReviewVisit] }>()
const sides = computed(() =>
  [props.from, props.to].map((report, index) => ({
    report,
    label: index === 0 ? '前一次' : '后一次',
    totals: report.delivery?.performance.totals,
  })),
)
</script>
<template>
  <section class="panel delivery-comparison" aria-label="交付表现对比">
    <header class="ac-row">
      <h2><FileCheck2 :size="19" />交付表现对比</h2>
      <span class="muted small">以两次评审快照为准 · 不计入分差</span>
    </header>
    <div class="pair">
      <section
        v-for="{ label, report, totals } in sides"
        :key="report.reportId"
        :aria-label="label + '交付表现'"
      >
        <header class="ac-row">
          <h3>{{ label }}</h3>
          <button class="link-btn" @click="emit('report', report.reportId)">
            回看{{ label }}评审<ArrowRight :size="14" />
          </button>
        </header>
        <template v-if="totals && report.delivery">
          <p>
            <strong>{{ totals.delivered }} / {{ totals.received }} 封已交付</strong> ·
            {{ totals.rework }} 次返工 · {{ totals.blocked }} 次待核实
          </p>
          <p class="muted">
            首次通过 {{ totals.firstPassRate === null ? '—' : totals.firstPassRate + '%' }} · 最终通过
            {{ totals.acceptanceRate === null ? '—' : totals.acceptanceRate + '%' }}
            <template v-if="totals.issues">
              · 已解决 {{ totals.resolved }} / {{ totals.issues }} 项</template
            >
          </p>
          <p>{{ report.delivery.evidence }}</p>
          <p class="goal">{{ report.delivery.goal }}</p>
          <DeliveryPractice :delivery="report.delivery" comparison @visit="emit('visit', $event)" />
        </template>
        <p v-else class="muted">这份评审未保存交付快照。</p>
      </section>
    </div>
    <p class="muted small">
      首次与最终通过率仅统计有明确业务结论的来信。范围变化时，请对照具体问题和回执。
    </p>
  </section>
</template>
<style scoped>
.pair {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  margin-block: 12px;
}
.pair section {
  padding: 12px 16px;
  background: var(--canvas);
  border-radius: 10px;
}
.pair header {
  justify-content: space-between;
}
h3 {
  font-size: 14px;
}
p {
  margin-top: 5px;
}
.goal {
  color: var(--primary-text);
  font-weight: 600;
}
@media (max-width: 820px) {
  .pair {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
