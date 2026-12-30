<script setup lang="ts">
import type { Points } from '../projectScore'
defineProps<{ points: Points }>()
</script>
<template>
  <span class="score-meter" aria-hidden="true">
    <i :style="{ flex: points.earned }" />
    <i :style="{ flex: points.lost }" />
    <i :style="{ flex: points.pending }" />
    <i :style="{ flex: points.excluded }" />
  </span>
</template>
<style scoped>
.score-meter {
  display: flex;
  height: var(--meter-height, 6px);
  overflow: hidden;
  border-radius: 8px;
}
i:first-child {
  background: var(--score-earned);
}
i:nth-child(2) {
  background: var(--score-lost);
}
i:nth-child(3) {
  background: var(--score-pending);
}
i:last-child {
  background: var(--score-excluded);
}
</style>
