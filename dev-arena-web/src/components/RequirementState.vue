<script setup lang="ts">
import { CircleCheck, CircleDashed, CircleX } from '@lucide/vue'
import { statusLabels, type RequirementStatus } from '../requirements'
defineProps<{ status: RequirementStatus }>()
</script>
<template>
  <span class="state" :class="status">
    <CircleCheck v-if="status === 'CONFIRMED'" :size="13" />
    <CircleX v-else-if="status === 'REJECTED'" :size="13" />
    <CircleDashed v-else :size="13" />
    {{ statusLabels[status] }}
  </span>
</template>
<style scoped>
.state {
  display: inline-flex;
  gap: 4px;
  align-items: center;
  padding: 3px 8px;
  border-radius: 7px;
  font-size: 12px;
  font-weight: 550;
  color: var(--muted);
  background: var(--hover);
  line-height: 1.45;
  white-space: nowrap;
}
.DRAFT {
  color: var(--warning);
  background: var(--warning-soft);
}
.CONFIRMED {
  color: var(--success);
  background: var(--success-soft);
}
</style>
