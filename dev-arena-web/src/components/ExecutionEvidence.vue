<script setup lang="ts">
import { ref } from 'vue'
import { ChevronRight } from '@lucide/vue'
import { getSavedFeedback, type Evidence } from '../api/eventEvidence'
import { useResource } from '../composables/useResource'
import { duration } from '../acceptance'
import { executionLabels, operationLabels } from '../projectReview'
import { localTime } from '../projects'
import CopyCode from './CopyCode.vue'
const props = defineProps<{
  projectId: number
  item: Extract<Evidence, { type: 'AGENT_EXECUTION' }>['execution']
}>()
const show = ref(false)
defineEmits<{ report: [id: string] }>()
const {
  data: summary,
  problem,
  reload,
} = useResource(
  () => (show.value && props.item.hasReport ? props.item.executionId : undefined),
  (id, signal) => getSavedFeedback(props.projectId, id, signal),
)
</script>
<template>
  <div class="execution">
    <div class="ac-row muted">执行编号<CopyCode :value="item.executionId" label="复制执行编号" /></div>
    <p v-if="item.errorCode" class="ac-alert">{{ item.errorCode }}</p>
    <div class="usage">
      <strong
        >耗时 {{ duration(item.durationMs) }} · 模型 {{ item.modelCalls }} 次 · 工具
        {{ item.toolCalls }} 次</strong
      >
      <p v-if="item.totalTokens !== null">
        {{ item.reportedCalls }} / {{ item.modelCalls }} 次调用上报用量，输入
        {{ item.inputTokens }}、输出 {{ item.outputTokens }}，共 {{ item.totalTokens }} Token。
      </p>
      <p v-else>{{ item.modelCalls ? '模型未上报用量。' : '本次没有模型调用。' }}</p>
    </div>
    <h3>执行步骤</h3>
    <p v-if="!item.steps.length" class="muted">本次没有保存执行步骤。</p>
    <ol>
      <li v-for="(step, i) in item.steps" :key="i">
        <div class="ac-row step">
          <strong>{{ i + 1 }}. {{ operationLabels[step.operation] }}</strong>
          <span>{{ executionLabels[step.status] }} · {{ duration(step.durationMs) }}</span>
        </div>
        <p class="muted">
          {{ step.agentId }} <span v-if="step.errorCode">· {{ step.errorCode }}</span>
        </p>
        <details v-if="step.calls.length">
          <summary class="ac-row"><ChevronRight :size="15" />调用记录 · {{ step.calls.length }}</summary>
          <p v-for="(call, j) in step.calls" :key="j">
            {{ call.type === 'MODEL' ? '模型' : '工具' }} · {{ call.name }} ·
            {{ executionLabels[call.status] }} · {{ duration(call.durationMs) }}
            <template v-if="call.tokens !== null"> · {{ call.tokens }} Token</template
            ><template v-if="call.errorCode"> · {{ call.errorCode }}</template>
          </p>
        </details>
      </li>
    </ol>
    <template v-if="item.hasReport">
      <button class="link-btn" @click="$emit('report', item.executionId)">查看完整评审报告</button>
      <button v-if="!show" class="link-btn" @click="show = true">查看已保存的评审摘要</button>
      <div v-else-if="problem" class="ac-alert" role="alert">
        {{ problem.message }} <button class="link-btn" @click="reload">重试</button>
      </div>
      <div class="usage" v-else-if="summary">
        <strong>评审摘要 · {{ summary.provider }} · {{ localTime(summary.createdAt) }}</strong>
        <p>{{ summary.summary }}</p>
      </div>
      <p v-else role="status">正在读取评审摘要…</p>
    </template>
  </div>
</template>
<style scoped>
.execution {
  display: grid;
  gap: 12px;
  grid-template-columns: minmax(0, 1fr);
}
.usage,
li {
  padding: 12px 14px;
  border-radius: 11px;
  background: var(--canvas);
}
.usage p,
details p {
  margin-top: 5px;
}
.step {
  justify-content: space-between;
}
strong {
  color: var(--ink);
}
ol {
  display: grid;
  gap: 8px;
  padding: 0;
  margin: 0;
  list-style: none;
}
.muted,
.step span,
details {
  font-size: 13px;
}
summary {
  cursor: pointer;
  min-height: 32px;
  list-style: none;
  color: var(--primary-text);
}
details[open] svg {
  transform: rotate(90deg);
}
.link-btn {
  justify-self: start;
}
</style>
