<script setup lang="ts">
import { MapPinned } from '@lucide/vue'
import EmptyState from '../components/EmptyState.vue'
</script>
<template>
  <EmptyState page title="页面不存在" description="请检查网址，或从场景大厅开始。">
    <template #icon><MapPinned /></template>
    <RouterLink to="/scenarios" class="btn primary">返回场景大厅</RouterLink>
  </EmptyState>
</template>
