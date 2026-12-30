<script setup lang="ts">
import { ref } from 'vue'
import { ArrowRight, ChevronDown } from '@lucide/vue'
import { getLosses, type LossQuery } from '../api/scoreLosses'
import { useResource } from '../composables/useResource'
import type { ReviewVisit } from '../projectReview'
const props = defineProps<LossQuery>()
defineEmits<{ visit: [to: ReviewVisit] }>()
const expanded = ref(false)
const { data, problem, reload } = useResource(
  () =>
    expanded.value
      ? { project: props.project, verification: props.verification, row: props.row }
      : undefined,
  getLosses,
)
</script>
<template>
  <div class="losses">
    <button class="link-btn toggle" :aria-expanded="expanded" @click="expanded = !expanded">
      {{ expanded ? '收起' : '查看' }}失分明细（{{ row.counts?.missed }}）<ChevronDown :size="15" />
    </button>
    <template v-if="expanded">
      <div class="ac-alert" role="alert" v-if="problem">
        <strong>无法核对失分明细 · {{ problem.code }}</strong>
        <p>{{ problem.message }}</p>
        <button class="link-btn" @click="reload">重试</button>
      </div>
      <p v-else-if="!data" role="status">正在读取失分依据…</p>
      <ol v-else>
        <li v-for="loss in data" :key="loss.id">
          <strong>{{ loss.title }}</strong>
          <p v-for="(line, index) in loss.lines" :key="index">{{ line }}</p>
          <button v-if="loss.link" class="link-btn" @click="$emit('visit', loss.link.to)">
            {{ loss.link.label }}<ArrowRight :size="14" />
          </button>
        </li>
      </ol>
    </template>
  </div>
</template>
<style scoped>
.losses {
  margin-top: 8px;
  font-size: 13px;
}
.toggle {
  color: var(--fail-text);
}
.toggle[aria-expanded='true'] svg {
  transform: rotate(180deg);
}
ol {
  list-style: none;
  margin: 5px 0;
  padding: 0;
  display: grid;
  gap: 9px;
}
li {
  padding: 12px 14px 8px;
  border-radius: 10px;
  background: var(--canvas);
  line-height: 1.7;
}
li strong {
  color: var(--ink);
}
li p {
  margin-top: 4px;
}
li button {
  margin-top: 6px;
}
</style>
