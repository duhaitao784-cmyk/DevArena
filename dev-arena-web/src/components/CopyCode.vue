<script setup lang="ts">
import { ref } from 'vue'
import { Copy } from '@lucide/vue'
import { ElMessage } from 'element-plus'
const props = defineProps<{ value: string; label: string }>()
const field = ref<HTMLElement>()
async function copy() {
  try {
    await navigator.clipboard.writeText(props.value)
    ElMessage.success('已' + props.label)
  } catch {
    if (field.value) window.getSelection()?.selectAllChildren(field.value)
    ElMessage.info('请手动' + props.label)
  }
}
</script>
<template>
  <div class="copyable">
    <code ref="field">{{ value }}</code>
    <button type="button" class="icon-btn" :aria-label="label" :title="label" @click="copy">
      <Copy :size="14" />
    </button>
  </div>
</template>
<style scoped>
.copyable {
  display: flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
}
code {
  overflow-wrap: anywhere;
  user-select: all;
  white-space: pre-wrap;
  font:
    12px/1.65 ui-monospace,
    monospace;
}
</style>
