<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ChevronLeft, ChevronRight } from '@lucide/vue'
import { batchLabels, listBatches, type Batch } from '../api/regressionBatches'
import { useResource } from '../composables/useResource'
import { localTime } from '../projects'

const props = defineProps<{ projectId: number; current?: string }>()
const emit = defineEmits<{ select: [batch: Batch, focus: boolean] }>()
const cursors = ref<number[]>([])
const {
  data: entries,
  problem,
  reload,
} = useResource(
  () => ({ projectId: props.projectId, before: cursors.value.at(-1) }),
  ({ projectId, before }, signal) => listBatches(projectId, before, signal),
)
const oldest = computed(() => entries.value?.at(-1)?.attempt ?? 0)
watch(entries, (page) => {
  if (page?.[0] && !props.current) emit('select', page[0], false)
})
</script>
<template>
  <section aria-label="批次历史" class="history">
    <div v-if="problem" class="ac-alert" role="alert">
      {{ problem.message }} <button class="link-btn" @click="reload">重新读取批次历史</button>
    </div>
    <p v-else-if="!entries" role="status">正在读取批次历史…</p>
    <p v-else-if="!entries.length" class="muted">暂无批量复测记录。</p>
    <template v-else>
      <div class="records">
        <button
          v-for="batch in entries"
          :key="batch.batchId"
          :aria-pressed="batch.batchId === current"
          @click="emit('select', batch, true)"
        >
          <span class="ac-row">
            <strong>第 {{ batch.attempt }} 批 · {{ batchLabels[batch.status] }}</strong>
            {{ localTime(batch.completedAt ?? batch.startedAt) }}
          </span>
          <span
            >{{ batch.passed }} / {{ batch.items.length }} 项通过 · 应用
            {{ batch.applicationVersion }}</span
          >
          <code>{{ batch.batchId }}</code>
        </button>
      </div>
      <div v-if="cursors.length || oldest > 1" class="ac-row">
        <button class="link-btn" :disabled="!cursors.length" @click="cursors.pop()">
          <ChevronLeft :size="15" />较新批次
        </button>
        <button class="link-btn" :disabled="oldest <= 1" @click="cursors.push(oldest)">
          较早批次<ChevronRight :size="15" />
        </button>
      </div>
    </template>
  </section>
</template>
<style scoped>
.history {
  margin-block: 12px;
  font-size: 13px;
}
.records {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 255px), 1fr));
  gap: 8px;
  margin-bottom: 7px;
}
.records button {
  min-width: 0;
  border-radius: 10px;
  background: var(--canvas);
  text-align: left;
  padding: 10px 12px;
}
.records button:hover {
  background: var(--hover);
}
.records button[aria-pressed='true'] {
  background: var(--primary-soft);
  color: var(--primary-text);
}
code {
  display: block;
  font-size: 12px;
}
</style>
