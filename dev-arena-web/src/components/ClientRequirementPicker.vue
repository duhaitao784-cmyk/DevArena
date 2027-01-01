<script setup lang="ts">
import { ref } from 'vue'
import { ChevronRight } from '@lucide/vue'
import { listRequirements } from '../api/requirements'
import { useResource } from '../composables/useResource'
import { kindLabels, requirementCode, type Requirement } from '../requirements'

const props = defineProps<{ projectId: number; disabled: boolean }>()
defineEmits<{ pick: [item: Requirement]; requirements: [] }>()
const offset = ref(0)
const size = 6
const { data, problem, pending, reload } = useResource(
  () => ({ projectId: props.projectId, offset: offset.value }),
  (query, signal) => listRequirements(query.projectId, 'CONFIRMED', query.offset, size + 1, signal),
)
</script>
<template>
  <div class="picker">
    <p>选择一条已确认的预约上限需求作为变更基础。请先核对原文，避免改错需求。</p>
    <p v-if="pending" role="status">正在读取已确认需求…</p>
    <p v-else-if="problem" role="alert">
      {{ problem.message }} <button class="link-btn" @click="reload">重新读取需求</button>
    </p>
    <p v-else-if="!data?.length">
      {{
        offset
          ? '本页没有更多需求。'
          : '还没有已确认需求。先向王经理了解现行预约规则，再提取并确认这条需求。'
      }}
    </p>
    <button
      v-for="item in data?.slice(0, size)"
      :key="item.id"
      class="choice"
      :disabled="disabled"
      @click="$emit('pick', item)"
    >
      <span
        ><small
          >{{ requirementCode(item.id) }} · v{{ item.version }} · {{ kindLabels[item.kind] }}</small
        >
        <strong>{{ item.title }}</strong>{{ item.description }}</span
      ><ChevronRight :size="18" />
    </button>
    <div class="pages">
      <button class="link-btn" @click="$emit('requirements')">前往需求管理</button>
      <template v-if="offset || (data && data.length > size)">
        <button class="link-btn" :disabled="!offset || pending" @click="offset -= size">上一页</button>
        <button
          class="link-btn"
          :disabled="pending || !data || data.length <= size"
          @click="offset += size"
        >
          下一页
        </button>
      </template>
    </div>
  </div>
</template>
<style scoped>
.picker {
  display: grid;
  gap: 12px;
  line-height: 1.7;
  overflow-wrap: anywhere;
}
.choice,
.pages {
  display: flex;
  align-items: center;
  gap: 12px;
}
.choice {
  justify-content: space-between;
  width: 100%;
  padding: 12px 16px;
  border: 1px solid var(--border);
  border-radius: 10px;
  text-align: left;
  font-size: 13px;
  color: var(--text);
}
.choice:hover:not(:disabled) {
  background: var(--primary-soft);
  border-color: var(--primary);
}
.choice svg {
  flex-shrink: 0;
}
strong,
small {
  display: block;
}
strong {
  font-size: 15px;
  color: var(--ink);
}
small {
  font-size: 12px;
  color: var(--muted);
}
.pages button:first-child {
  margin-right: auto;
}
</style>
