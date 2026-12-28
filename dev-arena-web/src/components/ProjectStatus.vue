<script setup lang="ts">
import type { ProjectStatus } from '../api/projects'
defineProps<{ status: ProjectStatus }>()
</script>

<template>
  <span class="status-tag" :class="{ archived: status === 'ARCHIVED' }">
    {{ status === 'ACTIVE' ? '进行中' : '已归档' }}
  </span>
</template>

<style scoped>
.status-tag {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  white-space: nowrap;
  border-radius: 7px;
  padding: 4px 9px;
  background: var(--success-soft);
  color: var(--success);
  font-size: 12px;
  font-weight: 550;
  line-height: 1.4;
}
.status-tag::before {
  content: '';
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}
.archived {
  color: var(--muted);
  background: var(--hover);
}
</style>
