<script setup lang="ts">
import { ref } from 'vue'
import { ElDialog } from 'element-plus'
import { TriangleAlert } from '@lucide/vue'
import type { Confirmation } from '../composables/useConfirmation'

defineProps<{ question: Confirmation }>()
const emit = defineEmits<{ answer: [accepted: boolean] }>()
const open = ref(true)
const cancel = ref<HTMLButtonElement>()
let accepted = false

function approve() {
  if (!open.value) return
  accepted = true
  open.value = false
}
</script>

<template>
  <ElDialog
    v-model="open"
    class="arena-dialog arena-confirm"
    width="428px"
    align-center
    append-to-body
    :show-close="false"
    @opened="cancel?.focus({ preventScroll: true })"
    @close="open = false"
    @closed="emit('answer', accepted)"
  >
    <template #header="{ titleId }">
      <div class="heading">
        <span class="mark"><TriangleAlert :size="20" aria-hidden="true" /></span>
        <h2 :id="titleId">{{ question.title }}</h2>
      </div>
    </template>
    <p>{{ question.message }}</p>
    <template #footer>
      <div class="actions">
        <button ref="cancel" type="button" class="btn" @click="open = false">
          {{ question.cancelText ?? '留在此页' }}
        </button>
        <button type="button" class="btn primary" @click="approve">
          {{ question.action === 'close' ? '仍然关闭' : '仍然离开' }}
        </button>
      </div>
    </template>
  </ElDialog>
</template>

<style scoped>
.heading,
.actions {
  display: flex;
  align-items: center;
  gap: 10px;
}
.mark {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  border-radius: 11px;
  color: var(--primary-text);
  background: var(--primary-soft);
}
h2 {
  font-size: 18px;
  line-height: 1.4;
  color: var(--ink);
}
p {
  color: var(--text);
  font-size: 14px;
  line-height: 1.75;
  word-break: keep-all;
  overflow-wrap: anywhere;
  text-wrap: balance;
}
.actions {
  justify-content: flex-end;
}
.btn:focus-visible {
  outline: none;
  border-color: var(--accent);
  box-shadow: var(--focus-ring);
}
@media (max-width: 450px) {
  .actions .btn {
    flex: 1;
    min-height: 42px;
    padding-inline: 8px;
  }
}
</style>
