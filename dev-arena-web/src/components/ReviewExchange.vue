<script setup lang="ts">
import type { getTurn } from '../api/eventEvidence'
import { localTime } from '../projects'
import CopyCode from './CopyCode.vue'

defineProps<{ turn: Awaited<ReturnType<typeof getTurn>> }>()
</script>
<template>
  <div class="exchange">
    <div class="question">
      <h3>
        我的提问
        <time :datetime="turn.question.createdAt">{{ localTime(turn.question.createdAt) }}</time>
      </h3>
      <p>{{ turn.question.content }}</p>
    </div>
    <div class="answer">
      <h3>
        甲方回答 <time :datetime="turn.answer.createdAt">{{ localTime(turn.answer.createdAt) }}</time>
      </h3>
      <p>{{ turn.answer.content }}</p>
    </div>
    <div class="muted">
      第 {{ turn.answer.sequenceNo / 2 }} 轮问答 · 提问 #{{ turn.question.id }} · 回答 #{{
        turn.answer.id
      }}
    </div>
    <div class="ac-row muted">会话编号 <CopyCode :value="turn.sessionId" label="复制原会话编号" /></div>
  </div>
</template>
<style scoped>
.exchange {
  display: grid;
  gap: 12px;
  grid-template-columns: minmax(0, 1fr);
  font-size: 14px;
}
.question,
.answer {
  padding: 13px 15px;
  border-radius: 12px;
  background: var(--canvas);
}
.question {
  background: var(--primary-soft);
}
h3 {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 7px;
  flex-wrap: wrap;
  margin-bottom: 6px;
  color: var(--ink);
  font-size: 14px;
}
p {
  white-space: pre-wrap;
  line-height: 1.85;
}
time,
.muted {
  font-size: 12px;
  color: var(--muted);
  font-weight: 400;
}
</style>
