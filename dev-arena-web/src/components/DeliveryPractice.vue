<script setup lang="ts">
import { computed } from 'vue'
import { ArrowRight } from '@lucide/vue'
import { checks, practiceStates, type DeliveryAdvice } from '../api/deliveryPerformance'
import type { ReviewVisit } from '../projectReview'
import RegressionRisk from './RegressionRisk.vue'

const props = defineProps<{ delivery: DeliveryAdvice; comparison?: boolean }>()
const emit = defineEmits<{ visit: [destination: ReviewVisit] }>()
const practice = computed(() => props.delivery.practice)
const target = computed(() => {
  if (practice.value) return practice.value
  // 旧报告只保留交付快照。锁定快照中的原题，不能改练今天列表的第一项。
  const tasks = props.delivery.performance.tasks
  const task =
    tasks.find((row) => row.taskId === props.delivery.taskId && row.issues.length) ??
    tasks.find((row) => row.issues.length)
  const issue = task?.issues.find((row) => !row.fixed) ?? task?.issues[0]
  if (task && issue) return { taskId: task.taskId, check: issue.check }
})
</script>
<template>
  <div v-if="target" class="exercise">
    <template v-if="practice">
      <div class="ac-row">
        <strong>{{ checks[practice.check] }}</strong>
        <span class="ac-tag" :class="practice.state">评审时 · {{ practiceStates[practice.state] }}</span>
      </div>
      <p v-if="comparison || practice.action !== delivery.action">{{ practice.action }}</p>
      <p v-if="comparison || practice.verify !== delivery.verify">{{ practice.verify }}</p>
    </template>
    <RegressionRisk v-if="delivery.regression" :summary="delivery.regression" label="评审时的回归清单" />
    <div class="ac-row">
      <button
        class="btn"
        @click="emit('visit', { view: 'regression', taskId: target.taskId, check: target.check })"
      >
        开始回归练习<ArrowRight :size="15" />
      </button>
      <button
        v-if="delivery.regression"
        class="btn"
        @click="emit('visit', { view: 'regression', checklist: true })"
      >
        查看回归清单
      </button>
      <span class="muted small">按当前获批规则复测，保留原评审结论。</span>
    </div>
  </div>
</template>
<style scoped>
.exercise {
  margin-block: 14px;
}
.exercise .ac-row:last-child {
  margin-top: 10px;
}
p {
  margin-top: 5px;
}
</style>
