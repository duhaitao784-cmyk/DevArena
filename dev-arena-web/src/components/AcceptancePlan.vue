<script setup lang="ts">
import { ListChecks } from '@lucide/vue'
import { capabilityLabel } from '../integration'
import type { Suite } from '../acceptance'
defineProps<{ suite: Suite }>()
</script>
<template>
  <section class="plan" aria-label="验收用例">
    <div class="ac-row">
      <h3><ListChecks :size="17" />自习室预约</h3>
      <span>{{ suite.cases.length }} 项检查 · 用例 v{{ suite.suiteVersion }}</span>
    </div>
    <p>
      需要{{
        suite.requiredCapabilities.map(capabilityLabel).join('、')
      }}。验收会在学员应用中创建和取消测试预约。
    </p>
    <ol>
      <li v-for="(item, index) in suite.cases" :key="item.id">
        <span>{{ String(index + 1).padStart(2, '0') }}</span><strong>{{ item.title }}</strong>
        <p>{{ item.expected }}</p>
      </li>
    </ol>
  </section>
</template>
<style scoped>
.plan {
  font-size: 13px;
}
.ac-row {
  margin-bottom: 8px;
  color: var(--muted);
  justify-content: space-between;
}
.ac-row h3 {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 15px;
}
ol {
  margin-top: 12px;
  list-style: none;
  padding: 0;
}
li {
  display: grid;
  grid-template-columns: 24px minmax(108px, 27%) 1fr;
  align-items: baseline;
  gap: 3px 9px;
  padding: 11px 0;
  border-top: 1px solid var(--line);
}
li span {
  color: var(--muted);
  font-variant-numeric: tabular-nums;
  font-size: 12px;
}
li strong {
  color: var(--ink);
  font-weight: 550;
}
@media (max-width: 600px) {
  li {
    grid-template-columns: 22px minmax(0, 1fr);
  }
  li p {
    grid-column: 2;
  }
}
</style>
