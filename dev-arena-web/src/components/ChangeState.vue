<script setup lang="ts">
import { CircleCheck, Clock3, CircleX } from '@lucide/vue'
import { requestStates, type RequestStatus } from '../changes'
defineProps<{ status: RequestStatus }>()
</script>
<template>
  <span class="state" :class="status"
    ><CircleCheck v-if="status === 'APPROVED'" :size="13" /><CircleX
      v-else-if="status === 'REJECTED'"
      :size="13"
    /><Clock3 v-else :size="13" />{{ requestStates[status] }}</span
  >
</template>
<style scoped>
.state {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  white-space: nowrap;
  border-radius: 7px;
  padding: 3px 8px;
  background: var(--hover);
  color: var(--text);
  font-weight: 550;
  font-size: 12px;
  line-height: 1.5;
}
.APPROVED {
  color: var(--success);
  background: var(--success-soft);
}
.PENDING {
  color: var(--warning);
  background: var(--warning-soft);
}
</style>
