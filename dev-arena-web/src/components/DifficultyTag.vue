<script setup lang="ts">
import { difficulties, type Difficulty } from '../api/catalog'
defineProps<{ level: Difficulty; plain?: boolean }>()
</script>

<template>
  <span class="level-tag" :class="{ plain }" :data-difficulty="level">
    <span class="level-icon" aria-hidden="true"><i></i><i></i><i></i></span>
    {{ difficulties[level] }}
  </span>
</template>

<style scoped>
.level-tag {
  --level-color: var(--success);
  --level-bg: var(--success-soft);
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.level-tag:not(.plain) {
  padding: 3px 8px;
  background: var(--level-bg);
  color: var(--level-color);
  border-radius: 6px;
  font-size: 12px;
  line-height: 16px;
  font-weight: 500;
}
.level-icon {
  color: var(--level-color);
  height: 11px;
  display: inline-flex;
  gap: 2px;
  align-items: flex-end;
}
.plain {
  gap: 10px;
}
.plain .level-icon {
  width: 16px;
  height: 14px;
  justify-content: center;
}
.plain .level-icon i {
  width: 3px;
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
  --level-color: var(--warning);
  --level-bg: var(--warning-soft);
}
[data-difficulty='ADVANCED'] {
  --level-color: var(--primary-text);
  --level-bg: var(--primary-soft);
}
</style>
