<script setup lang="ts">
import { ref, watch } from 'vue'
import { Bot, Cloud, MonitorCheck, LoaderCircle } from '@lucide/vue'
import { ElDialog } from 'element-plus'
import type { ReviewMode } from '../api/projectFeedback'
import { bundledDemo } from '../content'
const visible = defineModel<boolean>({ required: true })
defineProps<{ projectName: string; running: boolean; seconds: number }>()
const emit = defineEmits<{ generate: [mode: ReviewMode]; closed: [] }>()
const mode = ref<ReviewMode>('DEMO')
watch(visible, (open) => {
  if (open) mode.value = 'DEMO'
})
</script>
<template>
  <ElDialog
    v-model="visible"
    class="arena-dialog acceptance-sheet scroll-dialog"
    width="540px"
    title="发起项目评审"
    align-center
    destroy-on-close
    :show-close="!running"
    :close-on-click-modal="!running"
    :close-on-press-escape="!running"
    @closed="emit('closed')"
  >
    <p class="project">
      <Bot :size="18" /><strong>{{ projectName }}</strong>
    </p>
    <p>评审员根据当前项目记录总结已有进展，给出下一步做法和验证方法。成绩由评分规则决定。</p>
    <fieldset :disabled="running">
      <legend>选择评审方式</legend>
      <label :class="{ chosen: mode === 'DEMO' }">
        <input type="radio" name="review-mode" v-model="mode" value="DEMO" aria-label="本地评审" />
        <span
          ><strong><MonitorCheck :size="17" />本地评审</strong>使用内置规则生成建议，不调用模型。</span
        >
      </label>
      <label v-if="!bundledDemo" :class="{ chosen: mode === 'LIVE' }">
        <input type="radio" name="review-mode" v-model="mode" value="LIVE" aria-label="真实模型" />
        <span
          ><strong><Cloud :size="17" />真实模型</strong>使用后端配置的 DeepSeek 或
          OpenAI，可能计费。</span
        >
      </label>
    </fieldset>
    <div v-if="mode === 'LIVE'" class="notice">
      <strong>可评审时会请求一次真实模型。</strong>
      发送评分、指标统计和练习目标。有专项试订时，还会发送交付汇总与备选复盘问题。不发送项目名、访谈和来信原文、预约明细或应用地址。每次提交都可能产生费用。
    </div>
    <p class="muted">成功后自动保存新报告。证据不足、场景不支持或有清理疑点时会跳过，不调用模型。</p>
    <template #footer>
      <div v-if="running" role="status" class="progress">
        <LoaderCircle class="spin" :size="17" />正在生成评审 · {{ seconds }} 秒，请勿重复提交。
      </div>
      <div v-else class="ac-row">
        <button class="btn" @click="visible = false">取消</button>
        <button class="btn primary" @click="emit('generate', mode)">
          {{ mode === 'LIVE' ? '确认调用真实模型' : '生成本地评审' }}
        </button>
      </div>
    </template>
  </ElDialog>
</template>
<style scoped>
.project,
.progress,
label strong {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--ink);
}
.project,
.progress {
  color: var(--primary-text);
}
.project {
  margin-bottom: 6px;
}
fieldset {
  margin: 16px 0 10px;
  border: 0;
  padding: 0;
  min-width: 0;
}
legend {
  font-weight: 650;
  color: var(--ink);
}
label {
  display: flex;
  align-items: flex-start;
  gap: 11px;
  margin: 8px 0 0;
  padding: 12px 14px;
  border: 1px solid var(--border);
  border-radius: 12px;
  cursor: pointer;
}
label.chosen {
  background: var(--primary-soft);
  border-color: var(--primary);
}
.chosen strong {
  color: var(--primary-text);
}
label input[type='radio'] {
  margin-top: 4px;
  min-height: 0;
  padding: 0;
  width: 16px;
  height: 16px;
  accent-color: var(--primary);
  flex-shrink: 0;
}
.notice,
.muted {
  font-size: 13px;
}
.notice {
  background: var(--warning-soft);
  color: var(--warning);
  padding: 10px 14px;
  margin-bottom: 10px;
  border-radius: 10px;
}
</style>
