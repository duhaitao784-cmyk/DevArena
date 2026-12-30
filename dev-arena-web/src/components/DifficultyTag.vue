<script setup lang="ts">
import { difficulties, type Difficulty } from '../api/catalog'
defineProps<{ level: Difficulty }>()
</script>

<template>
  <span class="level-tag" :data-difficulty="level">
    <span class="level-icon" aria-hidden="true"><i></i><i></i><i></i></span>
    {{ difficulties[level] }}
  </span>
</template>

<style scoped>
.level-tag {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 3px 8px;
  background: var(--success-soft);
  color: var(--success);
  border-radius: 6px;
  font-size: 12px;
  line-height: 16px;
  font-weight: 500;
}
.level-icon {
  height: 11px;
  display: inline-flex;
  gap: 2px;
  align-items: flex-end;
}
.level-icon i {
  display: block;
  width: 2.5px;
  background: currentColor;
  height: 40%;
  border-radius: 1px;
}
.level-icon i:nth-child(2) {
  height: 70%;
}
.level-icon i:nth-child(3) {
  height: 100%;
}
[data-difficulty='BEGINNER'] .level-icon i:not(:first-child),
[data-difficulty='INTERMEDIATE'] .level-icon i:last-child {
  opacity: 0.36;
}
[data-difficulty='INTERMEDIATE'] {
  color: var(--warning);
  background: var(--warning-soft);
}
[data-difficulty='ADVANCED'] {
  color: var(--primary-text);
  background: var(--primary-soft);
}
</style>
